package qupath.ext.qpcat.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.qpcat.model.JobOutcome;

/**
 * A window is always told how its job ended.
 *
 * <p>COPIED BETWEEN REPOS together with {@link BackgroundJob}; see
 * {@code tools/check_appose_copies.py}. No JavaFX toolkit is needed: the UI executor is a
 * plain call.
 */
class BackgroundJobTest {

    private static final Logger logger = LoggerFactory.getLogger(BackgroundJobTest.class);
    private static final Consumer<Runnable> INLINE = Runnable::run;

    private final List<JobOutcome> finished = new ArrayList<>();

    private JobOutcome run(BackgroundJob.Body body) throws InterruptedException {
        Thread t = BackgroundJob.start("Test-Job", logger, null, body, finished::add, INLINE);
        t.join(10_000);
        assertFalse(t.isAlive());
        assertEquals(1, finished.size(), "onFinished runs exactly once");
        return finished.get(0);
    }

    @Test
    void anErrorStillReachesTheWindowAsAFailure() throws InterruptedException {
        Error boom = new NoClassDefFoundError("some/Missing");
        JobOutcome outcome = run(() -> {
            throw boom;
        });
        assertEquals(JobOutcome.Status.FAILED, outcome.status());
        assertSame(boom, outcome.cause());
        assertEquals("some/Missing", outcome.reason());
    }

    @Test
    void aRuntimeExceptionWithNoMessageIsNamedByItsType() throws InterruptedException {
        JobOutcome outcome = run(() -> {
            throw new IllegalStateException();
        });
        assertEquals(JobOutcome.Status.FAILED, outcome.status());
        assertEquals("IllegalStateException", outcome.reason());
    }

    @Test
    void theBodysOwnOutcomeIsPassedOn() throws InterruptedException {
        assertTrue(run(JobOutcome::ok).isOk());
        finished.clear();
        JobOutcome skipped = run(() -> JobOutcome.skipped("No cells in the image."));
        assertEquals(JobOutcome.Status.SKIPPED, skipped.status());
        assertEquals("No cells in the image.", skipped.reason());
        assertNull(skipped.cause());
    }

    @Test
    void noOutcomeIsAFailureNotASuccess() throws InterruptedException {
        assertEquals(JobOutcome.Status.FAILED, run(() -> null).status());
    }

    @Test
    void cancellationAndInterruptAreCanceledNotFailed() throws InterruptedException {
        assertEquals(
                JobOutcome.Status.CANCELED,
                run(() -> {
                            throw new CancellationException("Stopped by you.");
                        })
                        .status());
        finished.clear();
        assertEquals(
                JobOutcome.Status.CANCELED,
                run(() -> {
                            throw new InterruptedException();
                        })
                        .status());
    }

    @Test
    void theThreadIsANamedDaemon() throws InterruptedException {
        CountDownLatch release = new CountDownLatch(1);
        Thread t = BackgroundJob.start(
                "Test-Daemon",
                logger,
                null,
                () -> {
                    release.await();
                    return JobOutcome.ok();
                },
                finished::add,
                INLINE);
        assertTrue(t.isDaemon());
        assertEquals("Test-Daemon", t.getName());
        release.countDown();
        t.join(10_000);
    }

    @Test
    void aStaleJobDoesNotUpdateTheWindowAndTheNewestDoes() throws InterruptedException {
        BackgroundJob.Generation generation = new BackgroundJob.Generation();
        CountDownLatch releaseFirst = new CountDownLatch(1);
        List<String> shown = new ArrayList<>();
        Thread first = BackgroundJob.start(
                "Test-First",
                logger,
                generation,
                () -> {
                    releaseFirst.await(10, TimeUnit.SECONDS);
                    return JobOutcome.ok();
                },
                o -> shown.add("first"),
                INLINE);
        Thread second =
                BackgroundJob.start("Test-Second", logger, generation, JobOutcome::ok, o -> shown.add("second"), INLINE);
        second.join(10_000);
        releaseFirst.countDown();
        first.join(10_000);
        assertEquals(List.of("second"), shown);
    }

    @Test
    void aValueArrivesWithItsOutcomeAndIsNullWhenTheJobFailed() throws InterruptedException {
        List<String> seen = new ArrayList<>();
        Thread ok = BackgroundJob.startWithResult(
                "Test-Value", logger, null, () -> 42, (o, v) -> seen.add(o.status() + " " + v), INLINE);
        ok.join(10_000);
        Thread failed = BackgroundJob.<Integer>startWithResult(
                "Test-NoValue",
                logger,
                null,
                () -> {
                    throw new java.io.IOException("unreadable");
                },
                (o, v) -> seen.add(o.status() + " " + v + " " + o.reason()),
                INLINE);
        failed.join(10_000);
        assertEquals(List.of("OK 42", "FAILED null unreadable"), seen);
    }

    @Test
    void takingATokenWithoutStartingAJobMakesTheRunningJobStale() throws InterruptedException {
        BackgroundJob.Generation generation = new BackgroundJob.Generation();
        CountDownLatch release = new CountDownLatch(1);
        List<String> shown = new ArrayList<>();
        Thread t = BackgroundJob.startWithResult(
                "Test-Dropped",
                logger,
                generation,
                () -> {
                    release.await(10, TimeUnit.SECONDS);
                    return "late";
                },
                (o, v) -> shown.add(v),
                INLINE);
        generation.next();
        release.countDown();
        t.join(10_000);
        assertEquals(List.of(), shown);
    }

    @Test
    void aThrowingHandlerIsContained() throws InterruptedException {
        Thread t = BackgroundJob.start(
                "Test-Handler",
                logger,
                null,
                JobOutcome::ok,
                o -> {
                    finished.add(o);
                    throw new IllegalStateException("handler bug");
                },
                INLINE);
        t.join(10_000);
        assertFalse(t.isAlive());
        assertEquals(1, finished.size());
    }

    @Test
    void anOutcomeAlwaysHasAStatusAndAReason() {
        assertEquals("", JobOutcome.failed(null, null).reason());
        assertThrows(IllegalArgumentException.class, () -> new JobOutcome(null, "x", null));
    }
}
