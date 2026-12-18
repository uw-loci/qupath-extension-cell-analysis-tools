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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * When the "remove the previous environment?" question is asked.
 *
 * <p>COPIED BETWEEN REPOS together with {@link ApposeEnvLocation}; see
 * {@code tools/check_appose_copies.py}.
 */
class ApposeEnvCleanupOfferTest {

    private final Path current = Path.of("envs", "new").toAbsolutePath();
    private final List<String> stored = new ArrayList<>();
    private final List<Runnable> prompts = new ArrayList<>();

    private void offer(String previous) {
        ApposeEnvLocation.offerPreviousCleanup(current, () -> previous, stored::add, prompts::add);
    }

    @Test
    void theFirstBuildRecordsItsLocationAndAsksNothing() {
        offer(null);
        offer("  ");
        assertEquals(List.of(current.toString(), current.toString()), stored);
        assertEquals(0, prompts.size());
    }

    @Test
    void aRebuildInTheSamePlaceAsksNothing() {
        offer(current.toString());
        assertEquals(List.of(current.toString()), stored);
        assertEquals(0, prompts.size());
    }

    @Test
    void aBuildInANewPlaceSchedulesOneQuestionAndRecordsTheNewPlace() {
        offer(Path.of("envs", "old").toAbsolutePath().toString());
        assertEquals(List.of(current.toString()), stored);
        assertEquals(1, prompts.size());
    }

    @Test
    void withNoUiTheOldEnvironmentIsLeftAloneAndTheNewPlaceIsStillRecorded() {
        ApposeEnvLocation.offerPreviousCleanup(
                current, () -> Path.of("envs", "old").toAbsolutePath().toString(), stored::add, prompt -> {
                    throw new IllegalStateException("Toolkit not initialized");
                });
        assertEquals(List.of(current.toString()), stored);
    }
}
