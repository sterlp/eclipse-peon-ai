package org.sterl.llmpeon.parts.tab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * LaneStore (issue #190, R-LANE-5 — plugin-side stopgap until the core LaneRegistry lands):
 * numbering, lane scan and label persistence. Mirrored package: LaneStore is package-private.
 */
public class LaneStoreTest {

    private Path root;

    @Before
    public void setUp() throws IOException {
        root = Files.createTempDirectory("peon-lanes-test-");
    }

    @After
    public void tearDown() throws IOException {
        deleteRecursively(root);
    }

    // --- smallestFreeNumber ---

    // UC-TABS-2
    @Test
    public void firstFreeNumberIsTwoBecauseOneIsTheReservedLegacyLane() throws IOException {
        assertEquals("no lanes yet → 2 (1 is the reserved legacy lane)",
                2, LaneStore.smallestFreeNumber(lanesDir(), Set.of()));
        mkLane(2);
        assertEquals(3, LaneStore.smallestFreeNumber(lanesDir(), Set.of()));
        mkLane(3);
        assertEquals(4, LaneStore.smallestFreeNumber(lanesDir(), Set.of()));
    }

    // UC-TABS-7
    @Test
    public void closedLaneNumbersAreReused() throws IOException {
        mkLane(2);
        mkLane(4); // 3 was closed — its dir is deleted, the number is free again (UC-LANE-3)
        assertEquals(3, LaneStore.smallestFreeNumber(lanesDir(), Set.of()));
    }

    @Test
    public void openNumbersCountEvenWithoutADirYet() throws IOException {
        assertEquals(5, LaneStore.smallestFreeNumber(lanesDir(), Set.of(2, 3, 4)));
    }

    // --- existingLanes ---

    @Test
    public void existingLanesAreNumericDirsAscendingAndIgnoreTheRest() throws IOException {
        mkLane(3);
        mkLane(10);
        mkLane(2);
        Files.createFile(lanesDir().resolve("notes.txt"));
        mkLane("not-a-number");
        assertEquals(List.of(2, 3, 10), LaneStore.existingLanes(lanesDir()));
    }

    @Test
    public void missingLanesDirYieldsEmpty() {
        assertTrue(LaneStore.existingLanes(root.resolve("nope")).isEmpty());
    }

    // --- labels ---

    // UC-TABS-3
    @Test
    public void labelRoundTripsAndBlankMeansDefault() throws IOException {
        var lane = lanesDir().resolve("2");
        Files.createDirectories(lane);
        assertNull("never renamed → no label", LaneStore.readLabel(lane));
        LaneStore.writeLabel(lane, "core-refactor");
        assertEquals("core-refactor", LaneStore.readLabel(lane));
        assertFalse("the store never adds the lane number — R-TABS-9 composes it for display only",
                LaneStore.readLabel(lane).startsWith("#"));
        LaneStore.writeLabel(lane, "  ");
        assertNull("blank removes the label (back to #n)", LaneStore.readLabel(lane));
        assertFalse(Files.exists(lane.resolve("lane.properties")));
    }

    @Test
    public void nullDirIsTolerated() {
        assertNull(LaneStore.readLabel(null));
        LaneStore.writeLabel(null, "x"); // no throw, no file
    }

    // --- helpers ---

    private Path lanesDir() {
        return LaneStore.lanesDir(root);
    }

    private void mkLane(int number) throws IOException {
        mkLane(String.valueOf(number));
    }

    private void mkLane(String name) throws IOException {
        Files.createDirectories(lanesDir().resolve(name));
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // temp cleanup — best effort
                }
            });
        }
    }
}