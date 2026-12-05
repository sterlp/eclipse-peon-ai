package org.sterl.llmpeon.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlanFilesTest {
    static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-04T22:40:00Z"), ZoneOffset.UTC);
    @TempDir Path root;

    private PlanFiles files() { return new PlanFiles(() -> root, CLOCK, PlanListener.NONE); }

    // UC-PLN-1
    @Test
    void savedPlanLandsAtTheOneFixedPlace() throws Exception {
        var tool = new ProjectPlanTool(files());
        assertThat(tool.planSave("# Plan A")).isEqualTo("Saved peon-plan/active-plan.md");
        assertThat(Files.readString(root.resolve("peon-plan/active-plan.md"))).isEqualTo("# Plan A");
        assertThat(tool.planRead()).isEqualTo("# Plan A");
        // R-PLN-8: the blank refusal is the port's — the tool answers it (ProjectPlanToolTest)
        assertThatIllegalArgumentException().isThrownBy(() -> files().save("  "));
        assertThat(Files.readString(root.resolve("peon-plan/active-plan.md"))).isEqualTo("# Plan A");
    }

    // UC-PLN-1
    @Test
    void updateReplacesExactTextAndRefusesUnknownOrMissing() throws Exception {
        var files = files();
        assertThatIllegalArgumentException().isThrownBy(() -> files.update("offen", "erledigt"))
                .withMessage("No active plan exists.");
        assertThat(root.resolve("peon-plan")).doesNotExist();
        files.save("Schritt 1 offen");
        files.update("offen", "erledigt");
        var path = root.resolve("peon-plan/active-plan.md");
        assertThat(Files.readString(path)).isEqualTo("Schritt 1 erledigt");
        var bytes = Files.readAllBytes(path);
        assertThatIllegalArgumentException().isThrownBy(() -> files.update("unknown", "new"))
                .withMessageContaining("not found");
        assertThat(Files.readAllBytes(path)).isEqualTo(bytes);
    }

    // UC-PLN-2
    @Test
    void implementedPlanMovesToArchive() throws Exception {
        var tool = new ProjectPlanTool(files());
        tool.planSave("# Plan A");
        assertThat(tool.planImplemented()).isEqualTo("Archived to peon-plan/archive/2026-12-04-22-40-done.md");
        assertThat(Files.readString(root.resolve("peon-plan/archive/2026-12-04-22-40-done.md"))).isEqualTo("# Plan A");
        assertThat(root.resolve("peon-plan/active-plan.md")).doesNotExist();
    }

    // UC-PLN-2
    @Test
    void archiveNameCollisionGetsCounterSuffix() throws Exception {
        var files = files();
        var old = root.resolve("peon-plan/archive/2026-12-04-22-40-done.md");
        Files.createDirectories(old.getParent());
        Files.writeString(old, "# old");
        for (int n = 1; n <= 2; n++) {
            files.save("# Plan " + n);
            files.archive(PlanFiles.Kind.DONE);
            assertThat(Files.readString(old)).isEqualTo("# old");
            assertThat(Files.readString(root.resolve("peon-plan/archive/2026-12-04-22-40-done-" + n + ".md")))
                    .isEqualTo("# Plan " + n);
            assertThat(root.resolve("peon-plan/active-plan.md")).doesNotExist();
        }
    }

    // UC-PLN-3
    @Test
    void parkedPlanLeavesNoActivePlan() throws Exception {
        var tool = new ProjectPlanTool(files());
        tool.planSave("# Plan A");
        assertThat(tool.planPark()).isEqualTo("Archived to peon-plan/archive/2026-12-04-22-40-parked.md");
        assertThat(Files.readString(root.resolve("peon-plan/archive/2026-12-04-22-40-parked.md"))).isEqualTo("# Plan A");
        assertThat(root.resolve("peon-plan/active-plan.md")).doesNotExist();
    }

    /**
     * R-PLN-8 splits the responsibility: the port still throws, the tool answers — so this test is
     * the port half only. The tool half is
     * {@code ProjectPlanToolTest.noProjectIsAnsweredByEveryTool}.
     */
    @Test
    void noProjectIsNamedAsTheReason() {
        var files = new PlanFiles(() -> null, CLOCK, PlanListener.NONE);
        var cwd = Path.of("peon-plan");
        boolean existed = Files.exists(cwd);
        List<Runnable> operations = List.of(files::active, files::parked);
        for (var operation : operations) {
            assertThatIllegalArgumentException().isThrownBy(operation::run).withMessage(PlanFiles.NO_PROJECT);
        }
        assertThat(Files.exists(cwd)).isEqualTo(existed);
    }

    @Test
    void listenerIsToldOnSuccessOnly() {
        class CountingListener implements PlanListener {
            int saved, archived;
            public void saved() { saved++; }
            public void archived() { archived++; }
        }
        var listener = new CountingListener();
        var files = new PlanFiles(() -> root, CLOCK, listener);
        files.save("# Plan A");
        files.update("Plan A", "Plan B");
        assertThat(listener.saved).isEqualTo(2);
        assertThatIllegalArgumentException().isThrownBy(() -> files.update("unknown", "new"));
        assertThat(listener.saved).isEqualTo(2);
        files.archive(PlanFiles.Kind.DONE);
        files.archive(PlanFiles.Kind.PARKED);
        assertThat(listener.archived).isEqualTo(1);
    }
}
