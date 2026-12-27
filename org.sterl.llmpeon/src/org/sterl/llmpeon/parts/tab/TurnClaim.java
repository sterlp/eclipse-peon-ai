package org.sterl.llmpeon.parts.tab;

/**
 * One owner per chat tab: « one turn or one action (clear/compact), never both » (issue #190,
 * Jon's point 6 — the factory TurnClaim pattern, plugin-side until a second product needs it in
 * core; see R-LANE-1). It replaces the ad-hoc {@code inFlightTurns} counter as the single source
 * of truth for « this tab is busy »; {@code ActionsBarWidget.working} stays a pure render mirror
 * driven by the claim transitions, and the core {@code AbstractAgent.working} turn slot is only
 * ever consulted, never modified.
 *
 * <p>The claim is EXCLUSIVE — one job per tab — which makes the old R-ST1 « stale finally /
 * newer run in flight » branch impossible by construction. The release (idempotent) IS the
 * commit: it runs inside the job's finally-runnable on the UI thread and unlocks the panel.</p>
 *
 * <p>Threading: claims happen on the UI thread (submit / compact / compress / clear); releases
 * happen in the job's finally-runnable (UI thread, R-ST1). The methods are synchronized as a
 * cheap belt-and-braces — the header roster supplier reads {@link #isBusy()} while a job runs.</p>
 */
final class TurnClaim {

    enum Kind { TURN, ACTION }

    /** null = free. */
    private Kind kind;

    /** Claims the tab for a conversation turn; false while any turn or action runs. */
    synchronized boolean tryClaimTurn() {
        if (kind != null) return false;
        kind = Kind.TURN;
        return true;
    }

    /** Claims the tab for an action (clear/compact/compress); false while any turn or action runs. */
    synchronized boolean tryClaimAction() {
        if (kind != null) return false;
        kind = Kind.ACTION;
        return true;
    }

    /** Idempotent release — safe from the job finally, a cancel path, or a double call. */
    synchronized void release() {
        kind = null;
    }

    synchronized boolean isBusy() {
        return kind != null;
    }

    /** What holds the tab right now — null when free. Drives the busy display (refusal message). */
    synchronized Kind kind() {
        return kind;
    }
}