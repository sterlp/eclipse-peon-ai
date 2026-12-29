package org.sterl.llmpeon.parts.tab;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;

import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.Platform;

/**
 * Lane numbering and label persistence (issue #190, R-LANE-5) — pure file logic, no SWT.
 *
 * <p>Stateless statics with everything as parameters (GR-4). This is the plugin-side stopgap
 * until the core {@code LaneRegistry} lands (R-LANE-1/2/4/5 are target picture — see
 * {@code org.sterl.llmpeon.core/docs/lanes.md}, #193 branch); the tab UI stays untouched when
 * the core takes over.</p>
 *
 * <p>Layout: lane {@code n} lives in {@code <stateRoot>/lanes/<n>} (lane 1 keeps the legacy
 * state-root dir — it can never be deleted, so number 1 is permanently reserved). A lane may
 * carry its display label in {@code lane.properties} ({@code title=...}) inside its dir;
 * renaming changes the label only, never the number — the number is the lane's address for
 * future lane messages (R-LANE-3) and the key of its history.</p>
 */
final class LaneStore {

    private static final ILog LOG = Platform.getLog(LaneStore.class);

    static final String LANES_DIR_NAME = "lanes";
    private static final String LABEL_FILE = "lane.properties";
    private static final String TITLE_KEY = "title";

    private LaneStore() {
    }

    /** The lanes dir under a workspace state root. */
    static Path lanesDir(Path stateRoot) {
        return stateRoot.resolve(LANES_DIR_NAME);
    }

    /**
     * The smallest free number — 1 is the legacy lane (its dir is the state root and can never
     * be deleted), so new lanes start at 2; closed numbers become free again (R-LANE-5, UC-LANE-3).
     *
     * @param openNumbers the lane numbers currently open in tabs
     */
    static int smallestFreeNumber(Path lanesDir, Collection<Integer> openNumbers) {
        var used = new HashSet<Integer>(openNumbers);
        used.add(1); // legacy lane — permanently reserved
        used.addAll(existingLanes(lanesDir));
        for (int n = 2; ; n++) {
            if (!used.contains(n)) return n;
        }
    }

    /** The numeric lane dirs, ascending; files and non-numeric dirs are ignored (untouched). */
    static List<Integer> existingLanes(Path lanesDir) {
        var result = new ArrayList<Integer>();
        if (!Files.isDirectory(lanesDir)) return result;
        try (var entries = Files.list(lanesDir)) {
            for (var path : entries.toList()) {
                if (!Files.isDirectory(path)) continue;
                try {
                    result.add(Integer.parseInt(path.getFileName().toString()));
                } catch (NumberFormatException ignored) {
                    // not a lane dir — ignore
                }
            }
        } catch (IOException e) {
            LOG.warn("Cannot list the lanes dir " + lanesDir, e);
        }
        result.sort(Integer::compareTo);
        return result;
    }

    /** The persisted display label of a lane, or {@code null} when it never renamed (→ "#n"). */
    static String readLabel(Path laneDir) {
        if (laneDir == null) return null;
        var file = laneDir.resolve(LABEL_FILE);
        if (!Files.isRegularFile(file)) return null;
        var props = new Properties();
        try (InputStream in = Files.newInputStream(file)) {
            props.load(in);
        } catch (IOException e) {
            LOG.warn("Cannot read the lane label " + file, e);
            return null;
        }
        var title = props.getProperty(TITLE_KEY);
        return title == null || title.isBlank() ? null : title;
    }

    /** Persists the display label; a null/blank title removes the file (back to the "#n" default). */
    static void writeLabel(Path laneDir, String title) {
        if (laneDir == null) return;
        var file = laneDir.resolve(LABEL_FILE);
        if (title == null || title.isBlank()) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                LOG.warn("Cannot remove the lane label " + file, e);
            }
            return;
        }
        var props = new Properties();
        props.setProperty(TITLE_KEY, title);
        try (OutputStream out = Files.newOutputStream(file)) {
            props.store(out, "Peon AI chat lane — display label (R-LANE-5: renaming changes the label, never the number)");
        } catch (IOException e) {
            LOG.warn("Cannot write the lane label " + file, e);
        }
    }
}