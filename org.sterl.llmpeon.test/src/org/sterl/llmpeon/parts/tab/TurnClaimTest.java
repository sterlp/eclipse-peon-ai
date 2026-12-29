package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * TurnClaim (issue #190, Jon's point 6 — « one turn or one action, never both »). Pure Java,
 * no SWT; mirrored package: TurnClaim is package-private.
 */
public class TurnClaimTest {

    @Test
    public void freeClaimAcceptsTurn() {
        var claim = new TurnClaim();
        assertFalse(claim.isBusy());
        assertNull("free claim has no kind", claim.kind());
        assertTrue(claim.tryClaimTurn());
        assertTrue(claim.isBusy());
        assertEquals(TurnClaim.Kind.TURN, claim.kind());
    }

    // UC-TABS-5
    @Test
    public void neverBoth_turnBlocksAction() {
        var claim = new TurnClaim();
        assertTrue(claim.tryClaimTurn());
        assertFalse("an action cannot start while a turn runs", claim.tryClaimAction());
        assertEquals("the running kind is unchanged by the refused claim",
                TurnClaim.Kind.TURN, claim.kind());
    }

    // UC-TABS-8
    @Test
    public void neverBoth_actionBlocksTurn() {
        var claim = new TurnClaim();
        assertTrue(claim.tryClaimAction());
        assertFalse("a turn cannot start while an action runs", claim.tryClaimTurn());
        assertEquals(TurnClaim.Kind.ACTION, claim.kind());
    }

    // UC-TABS-8
    @Test
    public void releaseAllowsReclaimAndIsIdempotent() {
        var claim = new TurnClaim();
        assertTrue(claim.tryClaimAction());
        claim.release();
        assertFalse(claim.isBusy());
        assertNull(claim.kind());
        claim.release(); // double release — no error, still free
        assertTrue(claim.tryClaimTurn());
    }

    @Test
    public void cancelThenReleaseThenReclaim() {
        // Guardrail: the cancel/dispose case — a job cancelled mid-flight (cancel button, tab
        // close) must not leave a ghost claim: its finally releases, the tab accepts a new turn.
        var claim = new TurnClaim();
        assertTrue(claim.tryClaimTurn());
        // ... cancel happens (monitor canceled) ... the job aborts, its finally runs:
        claim.release();
        assertFalse("no ghost claim after cancel", claim.isBusy());
        // ... and the next turn claims cleanly:
        assertTrue(claim.tryClaimTurn());
        assertEquals(TurnClaim.Kind.TURN, claim.kind());
    }
}