package qupath.ext.qpcat.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import qupath.ext.qpcat.service.ApposeTaskRunner;

/** A canceled cellular-neighborhood task is a cancel, not a failure. */
class CnCancelTest {

    @Test
    void aCanceledTaskGivesNoResultInsteadOfAnError() throws IOException {
        assertNull(CellularNeighborhoodWorkflow.taskResultOrNullWhenCanceled(() -> {
            throw new ApposeTaskRunner.CanceledException("QPCAT task 'cellular_neighborhoods' was canceled", null);
        }));
    }

    @Test
    void aFailedTaskIsStillThrown() {
        IOException e = assertThrows(IOException.class,
                () -> CellularNeighborhoodWorkflow.taskResultOrNullWhenCanceled(() -> {
                    throw new IOException("QPCAT task 'cellular_neighborhoods' failed: boom");
                }));
        assertTrue(e.getMessage().contains("boom"));
        IOException wrapped = assertThrows(IOException.class,
                () -> CellularNeighborhoodWorkflow.taskResultOrNullWhenCanceled(() -> {
                    throw new IllegalStateException("bad output");
                }));
        assertTrue(wrapped.getMessage().contains("bad output"));
    }

    @Test
    void aFinishedTaskReturnsItsResults() throws IOException {
        assertEquals(Map.of("n_neighborhoods", 4),
                CellularNeighborhoodWorkflow.taskResultOrNullWhenCanceled(() -> Map.of("n_neighborhoods", 4)));
    }
}
