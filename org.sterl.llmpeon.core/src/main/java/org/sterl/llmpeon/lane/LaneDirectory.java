package org.sterl.llmpeon.lane;

import java.nio.file.Path;
import java.util.List;

import org.sterl.llmpeon.agent.model.UserInput;

/**
 * The minimal port the delivery needs: fresh project metadata and admission.
 * The concrete registry implements this; delivery knows no registry, no runtime,
 * no core.
 *
 * <p>The lane status has four values (R-FM-2): BUSY, IDLE, FETCHING, ERROR.
 * FETCHING and ERROR lanes appear in the listing with their state but are not
 * open for admission — send to them is refused with
 * "lane not ready: &lt;name&gt;".</p>
 *
 * <p>Admission resolves the target by its registered project name and validates
 * the sender's stable id against the own lane and the target's readiness.</p>
 */
public interface LaneDirectory {

    enum Status {
        BUSY, IDLE, FETCHING, ERROR
    }

    /** One project's live metadata — the registrar owns it, nobody else computes it. */
    record Lane(String id, String name, Path docIndex, Status status, int queued) {
    }

    /** Fresh registered metadata — the delivery asks for this, never keeps a copy. */
    List<Lane> lanes();

    /**
     * Synchronous admission, not execution — the directory validates and forwards.
     *
     * @param senderId   the stable project id of the sender
     * @param targetName the registered project name of the target lane
     * @param input      the encoded lane message
     * @throws IllegalArgumentException unknown or not-ready lane, own lane, retired, or invalid parameters
     */
    void admit(String senderId, String targetName, UserInput input);

}
