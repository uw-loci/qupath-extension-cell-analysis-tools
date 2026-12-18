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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.stream.Collectors;

/**
 * Makes an Appose worker exit when the QuPath process that started it is gone.
 *
 * <h2>COPIED BETWEEN REPOS -- keep the copies identical</h2>
 *
 * <p>Same arrangement as {@link ApposeSupport}: this file and
 * {@code appose_host_watcher.py} beside it are copied into each Appose
 * extension, {@code tools/check_appose_copies.py} keeps the copies together,
 * and {@code claude-reports/design/appose/SHARED_COPIES.md} records why each
 * change was made.
 *
 * <p>Use: pass the worker's init script through {@link #withHostWatcher} on
 * its way to {@code Service.init}. The watcher is one line after the script:
 * the script's first line and its line numbers are unchanged, and the watcher
 * starts once the script has run to its end.
 */
public final class ApposeHostWatcher {

    private static final String RESOURCE = "appose_host_watcher.py";

    private ApposeHostWatcher() {}

    /**
     * Adds the host watcher to the end of a worker init script, watching this JVM.
     *
     * @param initScript the Python init script; may be null
     * @param label      extension name for the worker's exit line, e.g. {@code "PPM"}
     * @return the script to pass to {@code Service.init}
     * @throws IOException if the bundled watcher cannot be read
     */
    public static String withHostWatcher(String initScript, String label) throws IOException {
        return withHostWatcher(initScript, label, ProcessHandle.current().pid());
    }

    /**
     * Adds the host watcher to the end of a worker init script.
     *
     * @param initScript the Python init script; may be null
     * @param label      extension name for the worker's exit line
     * @param hostPid    the process whose death ends the worker
     * @return the script to pass to {@code Service.init}
     * @throws IOException if the bundled watcher cannot be read
     */
    static String withHostWatcher(String initScript, String label, long hostPid) throws IOException {
        String watcher;
        try (InputStream is = ApposeHostWatcher.class.getResourceAsStream(RESOURCE)) {
            if (is == null) {
                throw new IOException("Resource not found: " + RESOURCE);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                watcher = reader.lines().collect(Collectors.joining("\n"));
            }
        }
        String script = initScript == null ? "" : initScript;
        if (!script.isEmpty() && !script.endsWith("\n")) {
            script += "\n";
        }
        return script + "exec(compile(" + pythonLiteral(watcher + "\n") + ", \"" + RESOURCE
                + "\", \"exec\"), {\"HOST_PID\": " + hostPid + ", \"LABEL\": "
                + pythonLiteral(label == null ? "" : label) + "})\n";
    }

    /**
     * A Python string literal for the text, on one line.
     *
     * @param text any text
     * @return the literal, with quotes
     */
    static String pythonLiteral(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20 || c > 0x7E) {
                        sb.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.append('"').toString();
    }
}
