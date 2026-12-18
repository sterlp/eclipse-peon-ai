package org.sterl.llmpeon.agent;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.agent.AiAgentStatusModel.Entry;
import org.sterl.llmpeon.agent.AiAgentStatusModel.Row;
import org.sterl.llmpeon.agent.AiAgentStatusModel.State;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.shared.NumberUtil;

/**
 * Pure regression for the PO status-widget render model (agenten-status-im-header-mvp-plan.md,
 * ADR-0025). Da Boss is the first row; the 🟢 leaf rule keeps him calm while a slave works. No SWT —
 * runs headless.
 */
class AiAgentStatusModelTest {

    private static Row row(String uiName, long tokens, boolean working) {
        return new Row(uiName, tokens, working, false, false); // not compacting, exact counter
    }

    private static String label(String uiName, long tokens) {
        return uiName + " (" + NumberUtil.formatShort(tokens) + ")";
    }

    @Test
    void empty_team_renders_no_rows() {
        assertThat(AiAgentStatusModel.build(List.of())).isEmpty();
    }

    @Test
    void idle_team_shows_da_boss_then_orks_without_glow() {
        // GIVEN Jon just switched in — Da Boss + his two orks, all idle at 0k
        var entries = AiAgentStatusModel.build(List.of(
                row("Da Boss", 12_000, false),
                row("Da Thinka", 0, false),
                row("Da Mek", 0, false)));

        assertThat(entries).hasSize(3);
        assertThat(entries.get(0).text()).isEqualTo(label("Da Boss", 12_000));
        assertThat(entries.get(1).text()).isEqualTo(label("Da Thinka", 0));
        assertThat(entries.get(2).text()).isEqualTo(label("Da Mek", 0));
        assertThat(entries).as("all calm at rest").noneMatch(Entry::working);
    }

    @Test
    void da_boss_working_alone_glows_as_the_leaf() {
        // GIVEN Jon is thinking himself, no delegation running
        var entries = AiAgentStatusModel.build(List.of(
                row("Da Boss", 12_000, true),
                row("Da Thinka", 0, false),
                row("Da Mek", 0, false)));

        assertThat(entries.get(0).working()).as("Da Boss glows when he works alone").isTrue();
        assertThat(entries.get(1).working()).isFalse();
        assertThat(entries.get(2).working()).isFalse();
    }

    @Test
    void delegating_da_boss_stays_calm_while_the_working_slave_glows() {
        // GIVEN Jon delegated to Da Mek — Jon is technically working, but Da Mek carries the ball
        var entries = AiAgentStatusModel.build(List.of(
                row("Da Boss", 12_000, true),
                row("Da Thinka", 8_000, false),
                row("Da Mek", 45_000, true)));

        assertThat(entries.get(0).working())
                .as("leaf rule: Da Boss must NOT glow during delegation").isFalse();
        assertThat(entries.get(1).working()).as("idle slave stays calm").isFalse();
        assertThat(entries.get(2).working()).as("the busy Da Mek glows").isTrue();
    }

    // UC-CT-6
    @Test
    void compactShowsDedicatedStatusInRoster() {
        // GIVEN — Da Mek compacts (he holds `working` while he does, R-CT-1), Da Boss works on his own
        var entries = AiAgentStatusModel.build(List.of(
                new Row("Da Boss", 12_000, true, false, false),
                new Row("Da Thinka", 0, false, false, false),
                new Row("Da Mek", 45_000, true, true, false)));

        // THEN — the compacting row gets its own state instead of the generic working dot
        assertThat(entries.get(2).state()).as("Da Mek carries the Compact-Status").isEqualTo(State.COMPACTING);
        assertThat(entries.get(2).working()).as("🟡 replaces 🟢, never both").isFalse();

        // AND — leaf rule unchanged: the compacting slave keeps Da Boss dark, the idle slave stays calm
        assertThat(entries.get(0).state())
                .as("leaf rule: a compacting slave keeps Da Boss dark").isEqualTo(State.IDLE);
        assertThat(entries.get(1).state()).isEqualTo(State.IDLE);
    }

    // UC-CT-6
    @Test
    void compactingBeatsWorkingOnTheBossRow() {
        // GIVEN — Da Boss compacts himself (action bar) while idle below
        var entries = AiAgentStatusModel.build(List.of(
                new Row("Da Boss", 12_000, true, true, false),
                new Row("Da Mek", 0, false, false, false)));

        // THEN — COMPACTING wins over WORKING on every row, not just slave rows
        assertThat(entries.get(0).state()).isEqualTo(State.COMPACTING);
        assertThat(entries.get(0).working()).isFalse();
    }

    // UC-CT-6
    @Test
    void compactingWithoutWorkingStillKeepsTheBossDark() {
        // GIVEN — the leaf rule reads 🟡 as busy, not as working: a slave row flagged compacting
        // without the working flag (the prod invariant keeps both set — R-CT-1 — this row pins the
        // rule itself) must still hold Da Boss back
        var entries = AiAgentStatusModel.build(List.of(
                new Row("Da Boss", 12_000, true, false, false),
                new Row("Da Mek", 45_000, false, true, false)));

        assertThat(entries.get(1).state()).isEqualTo(State.COMPACTING);
        assertThat(entries.get(0).state()).as("🟡 counts as busy for the leaf rule").isEqualTo(State.IDLE);
    }

    @Test
    void team_of_just_da_boss_glows_on_own_work() {
        // GIVEN a headless Jon without wired slaves — team is only himself
        var entries = AiAgentStatusModel.build(List.of(row("Da Boss", 0, true)));

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).working()).isTrue();
    }

    @Test
    void entries_bossRowHasNoCompactButton_slaveRowsDo() {
        // GIVEN the full PO team — Da Boss first, his slaves below
        var entries = AiAgentStatusModel.build(List.of(
                row("Da Boss", 12_000, false),
                row("Da Thinka", 0, false),
                row("Da Mek", 0, false),
                row("Da Dok", 0, false)));

        assertThat(entries.get(0).slave()).as("Da Boss has no compact button (action bar owns his compact)").isFalse();
        assertThat(entries.get(1).slave()).as("slave rows carry a per-agent compact button").isTrue();
        assertThat(entries.get(2).slave()).isTrue();
        assertThat(entries.get(3).slave()).isTrue();
    }

    @Test
    void compactEnabled_onlyWhenIdleAndNoTurnInFlight() {
        // GIVEN the four agentWorking × turnInFlight combinations
        assertThat(AiAgentStatusModel.compactEnabled(false, false))
                .as("idle agent, no turn in flight → enabled").isTrue();
        assertThat(AiAgentStatusModel.compactEnabled(true, false))
                .as("working agent → disabled").isFalse();
        assertThat(AiAgentStatusModel.compactEnabled(false, true))
                .as("turn in flight → disabled").isFalse();
        assertThat(AiAgentStatusModel.compactEnabled(true, true))
                .as("working AND turn in flight → disabled").isFalse();
    }

    @Test
    void compactResult_successVsSkip() {
        // GIVEN the two outcomes of a slave-compact job
        assertThat(AiAgentStatusModel.compactResult(
                CompactResult.compacted(new CompactResult.Stats(4, 12_000, 4_000, CompactResult.Stage.TOOL_RESULTS, 100, 2_300, "compact-model", 1234L, null, true), null), "Da Mek"))
            .isEqualTo("Compacted Da Mek: compressed 4 messages ~12k → input ~4k, result 2k, stage: tool results 6000, request n/a (no provider value)");
        assertThat(AiAgentStatusModel.compactResult(CompactResult.skippedSmall(), "Da Mek")).isEqualTo("Nothing to compact");
    }

    @Test
    void compactResultCarriesNumbers() {
        // GIVEN — a compacted result with realistic stats (R-CIB-6: the status line carries
        // the same numbers as the log and the tool result)
        var result = CompactResult.compacted(new CompactResult.Stats(
                61, 114_000, 40_000, CompactResult.Stage.TOOL_RESULTS, 500_000, 2_300, "compact-model", 1234L, null, true), null);

        // THEN — the status line is the prefix plus the exact resultLine
        assertThat(AiAgentStatusModel.compactResult(result, "Da Mek"))
            .isEqualTo("Compacted Da Mek: " + result.resultLine());
        assertThat(AiAgentStatusModel.compactResult(result, "Da Mek"))
            .contains("compressed 61 messages ~114k → input ~40k");
    }
}
