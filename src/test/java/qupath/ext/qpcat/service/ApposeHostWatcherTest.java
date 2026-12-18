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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The host watcher run by a real {@code python3}: the worker script is started
 * by this JVM (so its parent stays alive, as pixi can) and told to watch a
 * separate process that the test then kills.
 *
 * <p>COPIED BETWEEN REPOS together with {@link ApposeHostWatcher}; see
 * {@code tools/check_appose_copies.py}. Skipped when no {@code python3} is on
 * the PATH.
 */
class ApposeHostWatcherTest {

    private static final String SLEEP = "import time\ntime.sleep(60)\n";

    @TempDir
    Path tmp;

    @BeforeAll
    static void requirePython() {
        boolean available = false;
        try {
            Process p = new ProcessBuilder("python3", "--version")
                    .redirectErrorStream(true)
                    .start();
            available = p.waitFor() == 0;
        } catch (IOException | InterruptedException e) {
            // not available
        }
        assumeTrue(available, "python3 is not on the PATH; skipping the host-watcher tests");
    }

    private Process python(String name, String script) throws IOException {
        Path file = tmp.resolve(name);
        Files.writeString(file, script, StandardCharsets.UTF_8);
        return new ProcessBuilder("python3", "-I", file.toString())
                .redirectError(tmp.resolve(name + ".err").toFile())
                .start();
    }

    @Test
    void theWorkerExitsWhenTheWatchedHostDiesAlthoughItsParentLives() throws Exception {
        Process host = python("host.py", SLEEP);
        // The watcher starts when the init script has finished; the worker then idles.
        Process worker = python("worker.py", ApposeHostWatcher.withHostWatcher("pass", "Test", host.pid()) + SLEEP);
        try {
            assertFalse(worker.waitFor(3, TimeUnit.SECONDS), "the worker must keep running while the host lives");
            host.destroyForcibly().waitFor();
            assertTrue(worker.waitFor(10, TimeUnit.SECONDS), "the worker did not exit after its host died");
            assertEquals(1, worker.exitValue());
            String err = Files.readString(tmp.resolve("worker.py.err"), StandardCharsets.UTF_8);
            assertTrue(err.contains("TEST WORKER EXIT: host process " + host.pid() + " is gone"), err);
        } finally {
            host.destroyForcibly();
            worker.destroyForcibly();
        }
    }

    @Test
    void theInitScriptKeepsItsFirstLineAndItsLineNumbers() throws Exception {
        String init = "import sys\nsys.stderr.write('init ran\\n')\nraise RuntimeError('line three')";
        String script = ApposeHostWatcher.withHostWatcher(init, "PPM");
        String[] lines = script.split("\n", -1);
        assertEquals("import sys", lines[0]);
        assertEquals(5, lines.length, "three init lines, the watcher line and the final line break");
        assertTrue(lines[3].contains("\"HOST_PID\": " + ProcessHandle.current().pid() + ","), lines[3]);
        assertTrue(lines[3].contains("\"LABEL\": \"PPM\""), lines[3]);

        Process worker = python("init.py", script);
        try {
            assertTrue(worker.waitFor(20, TimeUnit.SECONDS));
            String err = Files.readString(tmp.resolve("init.py.err"), StandardCharsets.UTF_8);
            assertTrue(err.contains("init ran"), err);
            assertTrue(err.contains("line 3"), err);
        } finally {
            worker.destroyForcibly();
        }
    }

    @Test
    void pythonLiteralEscapesQuotesBackslashesAndLineBreaks() {
        assertEquals("\"a\\\\b\\\"c\\nd\\te\\u00e9\"", ApposeHostWatcher.pythonLiteral("a\\b\"c\nd\te\u00e9"));
    }
}
