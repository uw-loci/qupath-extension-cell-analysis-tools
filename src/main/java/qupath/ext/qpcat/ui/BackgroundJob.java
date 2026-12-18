package qupath.ext.qpcat.ui;

import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javafx.application.Platform;
import org.slf4j.Logger;
import qupath.ext.qpcat.model.JobOutcome;

/**
 * Runs work off the JavaFX thread and always tells the window how it ended.
 *
 * <h2>COPIED BETWEEN REPOS -- keep the copies identical</h2>
 *
 * <p>Shared by copy with {@code model/JobOutcome.java}; {@code tools/check_appose_copies.py}
 * keeps the copies together and {@code claude-reports/design/appose/SHARED_COPIES.md}
 * records why each change was made.
 *
 * <p>What it guarantees, so that no window is left "running":
 * <ul>
 *   <li>the thread is a named daemon thread;</li>
 *   <li>anything the work throws, an {@link Error} included, is logged at ERROR and becomes
 *       a {@link JobOutcome.Status#FAILED} outcome;</li>
 *   <li>{@code onFinished} runs exactly once, on the JavaFX thread, whatever happened, unless
 *       a {@link Generation} says a newer job has replaced this one;</li>
 *   <li>an exception inside {@code onFinished} is logged, not lost.</li>
 * </ul>
 *
 * <p>A stale job's {@code onFinished} is skipped. Do not put cleanup there that belongs to
 * one job and that the newer job does not repeat (closing what the job opened, for example);
 * do that in the body's own {@code finally}.
 *
 * <p>Depends on slf4j and JavaFX only, so it can be copied into a library.
 */
public final class BackgroundJob {

    /** The work of one job. */
    @FunctionalInterface
    public interface Body {
        /**
         * Does the work.
         *
         * @return how it ended; null is reported as a failure
         * @throws Exception anything; it becomes a FAILED outcome (CANCELED for an
         *                   {@link InterruptedException} or {@link CancellationException})
         */
        JobOutcome run() throws Exception;
    }

    /**
     * Counts the jobs started for one view, so that only the newest one updates it. Keep one
     * per window (or per control that restarts its own work).
     */
    public static final class Generation {
        private final AtomicLong current = new AtomicLong();

        /**
         * Starts a new generation and returns its token. Calling it without starting a job
         * (the selection became empty, the window closed) is how a running job is made stale.
         */
        public long next() {
            return current.incrementAndGet();
        }

        /**
         * Whether no newer generation has started since this token was taken.
         *
         * @param token a value returned by {@link #next()}
         */
        public boolean isCurrent(long token) {
            return current.get() == token;
        }
    }

    private BackgroundJob() {}

    /**
     * Starts a job.
     *
     * @param threadName name of the daemon thread, e.g. {@code "QPCAT-Run"}
     * @param log        the caller's logger, for the ERROR line of a failure
     * @param body       the work
     * @param onFinished receives the outcome on the JavaFX thread; always called
     * @return the started thread
     */
    public static Thread start(String threadName, Logger log, Body body, Consumer<JobOutcome> onFinished) {
        return start(threadName, log, null, body, onFinished, BackgroundJob::runOnFxThread);
    }

    /**
     * Starts a job whose result is dropped when a newer job of the same generation counter
     * has started by the time it ends.
     *
     * @param threadName name of the daemon thread
     * @param log        the caller's logger
     * @param generation the view's counter; this call takes the next token
     * @param body       the work
     * @param onFinished receives the outcome on the JavaFX thread, unless the job is stale
     * @return the started thread
     */
    public static Thread start(
            String threadName, Logger log, Generation generation, Body body, Consumer<JobOutcome> onFinished) {
        return start(threadName, log, generation, body, onFinished, BackgroundJob::runOnFxThread);
    }

    /**
     * Starts a job that produces a value for the window.
     *
     * @param threadName name of the daemon thread
     * @param log        the caller's logger
     * @param generation the view's counter, or null when the job can never be stale
     * @param work       computes the value; anything it throws becomes a FAILED outcome
     *                   (CANCELED for an {@link InterruptedException} or
     *                   {@link CancellationException})
     * @param onFinished receives the outcome and the value on the JavaFX thread, unless the
     *                   job is stale; the value is null unless the outcome is OK
     * @param <T>        the value's type
     * @return the started thread
     */
    public static <T> Thread startWithResult(
            String threadName,
            Logger log,
            Generation generation,
            Callable<T> work,
            BiConsumer<JobOutcome, T> onFinished) {
        return startWithResult(threadName, log, generation, work, onFinished, BackgroundJob::runOnFxThread);
    }

    /**
     * {@link #startWithResult(String, Logger, Generation, Callable, BiConsumer)} with the UI
     * executor given.
     */
    static <T> Thread startWithResult(
            String threadName,
            Logger log,
            Generation generation,
            Callable<T> work,
            BiConsumer<JobOutcome, T> onFinished,
            Consumer<Runnable> uiExecutor) {
        AtomicReference<T> value = new AtomicReference<>();
        return start(
                threadName,
                log,
                generation,
                () -> {
                    value.set(work.call());
                    return JobOutcome.ok();
                },
                outcome -> onFinished.accept(outcome, outcome.isOk() ? value.get() : null),
                uiExecutor);
    }

    /**
     * {@link #start(String, Logger, Generation, Body, Consumer)} with the UI executor given.
     *
     * @param generation may be null
     * @param uiExecutor runs {@code onFinished}; the JavaFX thread outside tests
     */
    static Thread start(
            String threadName,
            Logger log,
            Generation generation,
            Body body,
            Consumer<JobOutcome> onFinished,
            Consumer<Runnable> uiExecutor) {
        final long token = generation == null ? 0 : generation.next();
        Thread thread = new Thread(
                () -> {
                    JobOutcome outcome = runBody(threadName, log, body);
                    if (generation != null && !generation.isCurrent(token)) {
                        log.debug("{}: result dropped, a newer job has started ({})", threadName, outcome.status());
                        return;
                    }
                    try {
                        uiExecutor.accept(() -> finish(threadName, log, onFinished, outcome));
                    } catch (Throwable t) {
                        log.error("{}: could not hand its outcome to the window", threadName, t);
                    }
                },
                threadName);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static JobOutcome runBody(String threadName, Logger log, Body body) {
        try {
            JobOutcome outcome = body.run();
            if (outcome == null) {
                log.error("{} returned no outcome", threadName);
                return JobOutcome.failed("The job ended without reporting how.", null);
            }
            return outcome;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return JobOutcome.canceled(messageOf(e));
        } catch (CancellationException e) {
            return JobOutcome.canceled(messageOf(e));
        } catch (Throwable t) {
            log.error("{} failed", threadName, t);
            return JobOutcome.failed(messageOf(t), t);
        }
    }

    private static void finish(String threadName, Logger log, Consumer<JobOutcome> onFinished, JobOutcome outcome) {
        try {
            onFinished.accept(outcome);
        } catch (Throwable t) {
            log.error("{}: the window's handler for {} failed", threadName, outcome.status(), t);
        }
    }

    private static String messageOf(Throwable t) {
        String message = t.getMessage();
        return message == null || message.isBlank() ? t.getClass().getSimpleName() : message;
    }

    /** Runs on the JavaFX thread; inline when there is no JavaFX toolkit (headless script). */
    private static void runOnFxThread(Runnable action) {
        try {
            Platform.runLater(action);
        } catch (IllegalStateException noToolkit) {
            action.run();
        }
    }
}
