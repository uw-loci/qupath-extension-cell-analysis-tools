package qupath.ext.qpcat.model;

/**
 * How a background job ended, with the reason.
 *
 * <h2>COPIED BETWEEN REPOS -- keep the copies identical</h2>
 *
 * <p>Shared by copy with {@code ui/BackgroundJob.java}; {@code tools/check_appose_copies.py}
 * keeps the copies together and {@code claude-reports/design/appose/SHARED_COPIES.md}
 * records why each change was made.
 *
 * <p>A job never reports success by returning null or by not throwing: it returns
 * {@link #ok()}, or one of the other three with text a person can read.
 *
 * @param status how the job ended
 * @param reason text for a person; empty for {@link Status#OK}, never null
 * @param cause  what was thrown, for {@link Status#FAILED}; otherwise null
 */
public record JobOutcome(Status status, String reason, Throwable cause) {

    /** How a job ended. */
    public enum Status {
        /** The job did what was asked. */
        OK,
        /** The job did nothing, on purpose (nothing to do, input not usable); not an error. */
        SKIPPED,
        /** The job did not finish because something went wrong. */
        FAILED,
        /** The job stopped because the user asked. */
        CANCELED
    }

    /** Normalizes a null reason to the empty string. */
    public JobOutcome {
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        reason = reason == null ? "" : reason;
    }

    /** The job did what was asked. */
    public static JobOutcome ok() {
        return new JobOutcome(Status.OK, "", null);
    }

    /**
     * The job did nothing, on purpose.
     *
     * @param reason why, for a person
     */
    public static JobOutcome skipped(String reason) {
        return new JobOutcome(Status.SKIPPED, reason, null);
    }

    /**
     * The job did not finish.
     *
     * @param reason what went wrong, for a person
     * @param cause  what was thrown; may be null
     */
    public static JobOutcome failed(String reason, Throwable cause) {
        return new JobOutcome(Status.FAILED, reason, cause);
    }

    /**
     * The job stopped because the user asked.
     *
     * @param reason what was left undone, for a person; may be empty
     */
    public static JobOutcome canceled(String reason) {
        return new JobOutcome(Status.CANCELED, reason, null);
    }

    /** Whether the job did what was asked. */
    public boolean isOk() {
        return status == Status.OK;
    }
}
