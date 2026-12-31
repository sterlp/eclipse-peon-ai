package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.eclipse.swt.SWT;
import org.eclipse.swt.widgets.Button;
import org.eclipse.swt.widgets.Control;
import org.junit.Test;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.model.CompactResult;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.parts.widget.AiAgentStatusWidget;
import org.sterl.llmpeon.parts.widget.SurfaceLabel;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.component.SmartToolExecutor;

import dev.langchain4j.data.message.ChatMessage;

/**
 * Regression guard for the FLAT roster (2026-09-14, Befund 1): each team member renders as a
 * SurfaceLabel plus (slaves only) a flat compact Button that are DIRECT children of the roster
 * composite — no per-member wrapper composite, which rendered as a gray box. A direct child
 * inherits the header background, so the button's paint fill equals the header color, like
 * the hammer.
 * <p>
 * Honesty: {@link #rosterIsFlat()} is the falsifiable regression guard (re-introducing a
 * wrapper composite turns it red) — structure only, no theme dependency, always runs. The row is
 * itself a Composite now — it paints its own surface (R-TABS-13,
 * org.sterl.llmpeon/docs/tabs/chat-tabs.md) — so the guard names the two flat kinds instead of
 * forbidding composites, and demands that a row holds no child: the wrapper hid its text exactly
 * that way. Appearance is deliberately not pinned here: an assertion on {@code getBackground()}
 * reports what a widget holds, never what is painted, so the former white/CSS assertions stayed
 * green over a grey head (Paul 2026-12-31).
 */
public class HeaderRosterStructureTest extends AbstractSwtUiTest {

    @Test
    public void rosterIsFlat() {
        ui(() -> {
            var roster = new AiAgentStatusWidget(shell, SWT.NONE,
                    HeaderRosterStructureTest::stubTeam, agent -> { }, () -> false);
            try {
                roster.layout(true, true);
                var children = roster.getChildren();
                // 2 members (boss + slave) → boss row, slave row, slave button — nothing else
                assertEquals(3, children.length);
                var rows = 0;
                var buttons = 0;
                for (var c : children) {
                    // the flat kinds are a member's own surface and its button; anything else — a plain
                    // Composite in particular — is the wrapper box that rendered as a grey block
                    assertTrue("per-member wrapper composite re-introduced: " + c.getClass().getSimpleName(),
                            c instanceof SurfaceLabel || c instanceof Button);
                    if (c instanceof SurfaceLabel row) {
                        // the row paints itself, so it holds no child — a wrapper hid its text exactly here
                        assertEquals("row must not wrap a child control: " + row, 0, row.getChildren().length);
                        ++rows;
                    }
                    if (c instanceof Button) ++buttons;
                }
                assertEquals(2, rows);
                assertEquals(1, buttons);
                var button = firstButton(children);
                // the one button is the slave's compact button, direct child of the roster
                assertEquals("Compact Probe Slave", button.getToolTipText());
            } finally {
                roster.dispose();
            }
            return null;
        });
    }

    private static Control firstButton(Control[] children) {
        for (var c : children) if (c instanceof Button b) return b;
        throw new AssertionError("no button among roster children");
    }

    private static List<AiAgent> stubTeam() {
        return List.of(stubAgent("Probe Boss"), stubAgent("Probe Slave"));
    }

    private static AiAgent stubAgent(String name) {
        return new AiAgent() {
            @Override public void addOneTimeOrder(org.sterl.llmpeon.agent.model.ContextInput order) {}
            @Override public String getName() { return name; }
            @Override public String getSystemPrompt() { return ""; }
            @Override public dev.langchain4j.model.chat.response.ChatResponse call(UserInput input, AiMonitor monitor) { return null; }
            @Override public dev.langchain4j.model.chat.response.ChatResponse call(String message, AiMonitor monitor) {
                return call(UserInput.of(message), monitor);
            }
            @Override public boolean queueMessage(UserInput input) { return false; }
            @Override public CompactResult compact(AiMonitor monitor, @org.jspecify.annotations.Nullable String handover) { return CompactResult.skippedSmall(); }
            @Override public List<ChatMessage> buildStaticMessages(AiMonitor monitor) { return List.of(); }
            @Override public ThreadSafeMemory getMemory() { return new ThreadSafeMemory(); }
            @Override public int tokenContextUsedInPercent() { return 0; }
            @Override public void clear() { }
            @Override public boolean isToolActive(SmartToolExecutor exec) { return false; }
            @Override public boolean isMcpToolActive(String toolName) { return false; }
        };
    }
}
