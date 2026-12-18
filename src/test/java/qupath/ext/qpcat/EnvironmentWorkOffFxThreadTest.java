package qupath.ext.qpcat;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * Stopping the worker and deleting an environment (seconds to minutes, behind the service's
 * lock) must not run on the JavaFX thread: the calls sit inside a BackgroundJob.
 *
 * <p>Read from the source, because the methods open dialogs and cannot be called from a test.
 */
class EnvironmentWorkOffFxThreadTest {

    private static String body(String file, String signature) throws IOException {
        String src = Files.readString(Path.of(file)).replace("\r\n", "\n");
        int at = src.indexOf(signature);
        assertTrue(at >= 0, signature + " not found in " + file);
        return src.substring(at, src.indexOf("\n    }\n", at));
    }

    private static void assertInsideBackgroundJob(String file, String signature, String call) throws IOException {
        String body = body(file, signature);
        int job = body.indexOf("BackgroundJob.start(");
        int at = body.indexOf(call);
        assertTrue(at >= 0, call + " is no longer called from " + signature);
        assertTrue(job >= 0 && job < at, call + " must run inside BackgroundJob.start in " + signature);
    }

    @Test
    void rebuildDeletesTheEnvironmentOffTheFxThread() throws IOException {
        assertInsideBackgroundJob(
                "src/main/java/qupath/ext/qpcat/QpcatExtension.java",
                "private void rebuildEnvironment(",
                ".deleteEnvironment()");
    }
}
