/*
 * Copyright 2026 Mike Nelson and contributors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 */
package qupath.ext.qpcat.service;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.apposed.appose.Service;
import org.apposed.appose.Service.ResponseType;
import org.apposed.appose.Service.Task;
import org.apposed.appose.Service.TaskStatus;
import org.apposed.appose.TaskEvent;
import org.apposed.appose.TaskException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Submits an Appose task and recovers from a stale worker the one way that is
 * correct.
 *
 * <h2>COPIED BETWEEN REPOS -- keep the copies identical</h2>
 *
 * <p>Same arrangement as {@link ApposeSupport}: the file is copied into each
 * Appose extension, {@code tools/check_appose_copies.py} keeps the copies
 * together, and {@code claude-reports/design/appose/SHARED_COPIES.md} records
 * why each change was made.
 *
 * <h2>Why a retry needs all three parts</h2>
 *
 * <p>Appose reports "thread death" for two different failures. A worker that
 * has sat idle can fail its next task <em>before any Python runs</em>; Appose
 * then drops the task from its routing table and relaunches it inside the same
 * worker, where it keeps running as a zombie nobody can see, cancel or collect.
 * A task can also die part-way through real work. Only the first is safe to
 * retry, and only if the zombie is killed first:
 * <ol>
 *   <li><b>Replace the worker before retrying.</b> Resubmitting to the same
 *       worker runs the work twice, with one copy invisible: doubled GPU memory,
 *       doubled runtime, and files written by both.</li>
 *   <li><b>Retry only when no Python ran.</b> The first UPDATE event is the
 *       proof that the script started; a failure after it is a real failure and
 *       a rerun would repeat whatever the script already did. The runner puts
 *       one statement in front of every script that sends an UPDATE carrying
 *       {@link #START_MARKER}, so a script that never reports progress still
 *       proves it started; that event is not passed to the caller's
 *       listener.</li>
 *   <li><b>Log thread death at WARN.</b> It is expected and recovered; at ERROR
 *       every user report starts with a false alarm.</li>
 * </ol>
 *
 * <h2>Cancel</h2>
 *
 * <p>A caller cancels by keeping the task from {@link Options#onCreated} and
 * calling {@code task.cancel()}; the Python side sees
 * {@code task.cancel_requested} and stops at its next check. {@link #run} then
 * throws {@link CanceledException}, never a plain failure and never a normal
 * return, so a caller cannot read outputs from a task that did not finish. A
 * cancel is logged at INFO and is never retried.
 *
 * <p>Locking is the caller's: hold whatever serializes your tasks around the
 * call, and make sure that lock is not the worker object itself, because the
 * worker is replaced mid-call.
 */
public final class ApposeTaskRunner {

    private static final Logger logger = LoggerFactory.getLogger(ApposeTaskRunner.class);

    /** Message of the UPDATE that the statement added by {@link #withStartMarker} sends. */
    static final String START_MARKER = "__appose_task_started__";

    private static final String MARKER_STATEMENT = "task.update(\"" + START_MARKER + "\")";

    private static final Pattern FUTURE_IMPORT = Pattern.compile("(?m)^[ \\t]*from[ \\t]+__future__[ \\t]+import\\b");

    /** Where tasks run and how a stale worker is replaced. */
    public interface WorkerSource {

        /**
         * The worker to submit to. May start one, or restart a dead one, on
         * the way; must not return null.
         */
        Service worker() throws IOException;

        /**
         * Replaces {@code stale} with a fresh worker, re-running whatever
         * initialization the fresh one needs. Should be a no-op when another
         * thread has already replaced it.
         */
        void replaceWorker(Service stale) throws IOException;
    }

    /** Per-call settings; the defaults retry once with no delay. */
    public static final class Options {
        int maxAttempts = 2;
        long retryDelayMs = 0;
        Consumer<TaskEvent> listener;
        Consumer<Task> onCreated;
        String queue;

        /** Total attempts, including the first; at least 1. */
        public Options maxAttempts(int attempts) {
            this.maxAttempts = Math.max(1, attempts);
            return this;
        }

        /** Delay before attempt n is {@code n - 1} times this. */
        public Options retryDelayMs(long millis) {
            this.retryDelayMs = Math.max(0, millis);
            return this;
        }

        /**
         * Receives every event of every attempt, after the runner's own
         * bookkeeping, except the UPDATE that carries {@link #START_MARKER}.
         */
        public Options listener(Consumer<TaskEvent> listener) {
            this.listener = listener;
            return this;
        }

        /** Called with each attempt's task before it starts, e.g. to keep a cancel handle. */
        public Options onCreated(Consumer<Task> onCreated) {
            this.onCreated = onCreated;
            return this;
        }

        /** Appose queue name, or null for a thread per task. */
        public Options queue(String queue) {
            this.queue = queue;
            return this;
        }
    }

    /**
     * The task ended because it was canceled. It is an {@link IOException} so
     * that a caller with no cancel of its own needs no extra handling; a caller
     * that cancels catches it first and reports a cancel, not a failure.
     */
    public static final class CanceledException extends IOException {
        private static final long serialVersionUID = 1L;

        /**
         * @param message what was canceled
         * @param cause   the Appose exception that reported it; may be null
         */
        public CanceledException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private ApposeTaskRunner() {}

    /**
     * Puts the start-marker statement in front of a task script.
     *
     * <p>The statement shares the script's first line when that line is empty,
     * a comment, a docstring or an import, so line numbers in tracebacks do not
     * change; otherwise it gets a line of its own and they grow by one. A script
     * with a {@code from __future__ import} line is returned unchanged, because
     * nothing may precede that import.
     *
     * @param script the Python task script; may be null
     * @return the script to submit
     */
    static String withStartMarker(String script) {
        String body = script == null ? "" : script;
        if (FUTURE_IMPORT.matcher(body).find()) {
            return body;
        }
        int eol = body.indexOf('\n');
        String first = eol < 0 ? body : body.substring(0, eol);
        if (first.isEmpty()) {
            return MARKER_STATEMENT + body;
        }
        boolean sameLine = first.startsWith("#")
                || first.startsWith("\"\"\"")
                || first.startsWith("'''")
                || first.startsWith("import ")
                || first.startsWith("from ");
        return MARKER_STATEMENT + (sameLine ? "; " : "\n") + body;
    }

    /**
     * Runs {@code script} on the source's worker and waits for it.
     *
     * @param label    extension name for log lines, e.g. {@code "PPM"}
     * @param source   where to get the worker and how to replace it
     * @param taskName short name for log lines, e.g. the script file stem
     * @param script   the Python to run
     * @param inputs   task inputs; may be null
     * @param options  retry and listener settings; null for the defaults
     * @return the finished task, whose status is COMPLETE
     * @throws CanceledException if the task was canceled
     * @throws IOException if the task failed, crashed, could not be submitted,
     *                     or the thread was interrupted
     */
    public static Task run(
            String label,
            WorkerSource source,
            String taskName,
            String script,
            Map<String, Object> inputs,
            Options options)
            throws IOException {
        Options opts = options != null ? options : new Options();
        String what = label + " task '" + taskName + "'";
        String submitted = withStartMarker(script);

        for (int attempt = 1; ; attempt++) {
            Service worker = source.worker();
            if (worker == null) {
                throw new IOException(what + " cannot start: no Python worker is available");
            }

            ClassLoader original = Thread.currentThread().getContextClassLoader();
            Thread.currentThread().setContextClassLoader(ApposeSupport.extensionClassLoader());
            try {
                Task task = opts.queue != null
                        ? worker.task(submitted, inputs, opts.queue)
                        : worker.task(submitted, inputs);
                final AtomicBoolean pythonStarted = new AtomicBoolean(false);
                final int attemptNo = attempt;
                task.listen(event -> {
                    if (event.responseType == ResponseType.UPDATE) {
                        pythonStarted.set(true);
                        if (START_MARKER.equals(event.message)) {
                            return;
                        }
                    } else if (event.responseType == ResponseType.CRASH) {
                        logger.error("{} CRASH (attempt {}): {}", what, attemptNo, task.error);
                    } else if (event.responseType == ResponseType.FAILURE) {
                        if (ApposeSupport.isThreadDeath(task.error) && !pythonStarted.get()) {
                            logger.warn(
                                    "{} FAILURE (attempt {}): stale worker, no Python ran: {}",
                                    what,
                                    attemptNo,
                                    task.error);
                        } else {
                            logger.error("{} FAILURE (attempt {}): {}", what, attemptNo, task.error);
                        }
                    }
                    if (opts.listener != null) {
                        try {
                            opts.listener.accept(event);
                        } catch (RuntimeException e) {
                            // The listener runs on Appose's reader thread; an exception there
                            // would stop every later event for every task.
                            logger.warn("{} listener threw on {}: {}", what, event.responseType, e.toString());
                        }
                    }
                });
                if (opts.onCreated != null) {
                    opts.onCreated.accept(task);
                }

                long started = System.nanoTime();
                try {
                    task.waitFor();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    try {
                        task.cancel();
                    } catch (RuntimeException ignored) {
                        // best effort
                    }
                    throw new IOException(what + " interrupted", e);
                } catch (TaskException te) {
                    if (task.status == TaskStatus.CANCELED) {
                        logger.info("{} was canceled after {} ms", what, ApposeSupport.elapsedMs(started));
                        throw new CanceledException(what + " was canceled", te);
                    }
                    String message = te.getMessage() == null ? "" : te.getMessage();
                    boolean threadDeath = ApposeSupport.isThreadDeath(message);
                    boolean retryable = threadDeath && !pythonStarted.get() && attempt < opts.maxAttempts;
                    if (!retryable) {
                        if (threadDeath && pythonStarted.get()) {
                            logger.error(
                                    "{} died after its Python had started; not retried, because a rerun "
                                            + "would repeat whatever the script already did",
                                    what);
                        }
                        throw new IOException(what + " failed: " + message, te);
                    }
                    logger.warn(
                            "{}: stale Python worker (attempt {}/{}); replacing the worker and retrying",
                            what,
                            attempt,
                            opts.maxAttempts);
                    long start = System.nanoTime();
                    try {
                        source.replaceWorker(worker);
                    } catch (IOException re) {
                        throw new IOException(
                                what + " failed: " + message + " (replacing the worker also failed: " + re.getMessage()
                                        + ")",
                                te);
                    }
                    logger.info("{}: replaced the Python worker in {} ms", what, ApposeSupport.elapsedMs(start));
                    long delay = opts.retryDelayMs * attempt;
                    if (delay > 0) {
                        try {
                            Thread.sleep(delay);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            throw new IOException(what + " interrupted before retry", ie);
                        }
                    }
                    continue;
                }

                if (attempt > 1) {
                    logger.info("{} succeeded on attempt {}", what, attempt);
                }
                logger.debug(
                        "{} finished with status {} in {} ms", what, task.status, ApposeSupport.elapsedMs(started));
                return task;
            } finally {
                Thread.currentThread().setContextClassLoader(original);
            }
        }
    }
}
