package org.sterl.llmpeon.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.shared.OutputTrim;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.tools.ShellTool;

@Timeout(30)
class ShellToolHooksTest {
    private static final String SECRET = "hook-secret-123";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-04T12:00:00Z"), ZoneOffset.UTC);

    @TempDir
    Path tempDir;

    private final List<SimpleMessage> messages = new ArrayList<>();
    private final ShellTool tool = new ShellTool() {{
        monitor = new AiMonitor() {
            @Override
            public void onChatResponse(SimpleMessage message) {
                messages.add(message);
            }
        };
        setClock(CLOCK);
    }};

    private String run(String command) {
        return tool.shellRunCommand(command, tempDir.toString(), 5, null, null);
    }

    @Test
    void environmentCustomizerEntersChildEnvironment() {
        tool.setEnvironmentCustomizer(env -> env.put("FOO", "bar"));
        assertEquals("cwd=" + tempDir + "\nbar\n(0s, 12:00)", run("printenv FOO"));
    }

    @Test
    void customizerCanRemoveInheritedVariable() {
        tool.setEnvironmentCustomizer(env -> {
            env.put("HOOK_INHERITED", "present");
            assertEquals("present", env.remove("HOOK_INHERITED"));
        });
        assertEquals("cwd=" + tempDir + "\n(0s, 12:00)", run("printenv HOOK_INHERITED; true"));
    }

    @Test
    void outputFilterMasksOutputCommandLineAndTerminalLine() throws Exception {
        tool.setOutputFilter(text -> text.replace(SECRET, "[REDACTED]"));
        assertEquals("cwd=" + tempDir + "\n[REDACTED]\n(0s, 12:00)", run("printf '%s\\n' '" + SECRET + "'"));
        assertEquals("Running: `printf '%s\\n' '[REDACTED]'` in " + tempDir, messages.getFirst().message());
        assertTrue(messages.getLast().message().startsWith("Command finished (exit 0)"));
        messages.forEach(message -> assertFalse(message.message().contains(SECRET)));

        messages.clear();
        Thread.currentThread().interrupt();
        try {
            assertFalse(run("printf '%s\\n' '" + SECRET + "'").contains(SECRET));
        } finally {
            Thread.interrupted();
        }
        assertTrue(messages.getLast().message().startsWith("Stopped printf '%s\\n' '[REDACTED]'"));
        messages.forEach(message -> assertFalse(message.message().contains(SECRET)));

        var missing = tempDir.resolve(SECRET);
        var error = assertThrows(IllegalArgumentException.class,
                () -> tool.shellRunCommand("true", missing.toString(), 5, null, null));
        assertTrue(error.getMessage().contains("[REDACTED]"));
        assertFalse(error.getMessage().contains(SECRET));

        var deleted = Files.createDirectory(tempDir.resolve(SECRET));
        tool.setEnvironmentCustomizer(env -> {
            try {
                Files.delete(deleted);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        messages.clear();
        String result = tool.shellRunCommand("echo '" + SECRET + "'", deleted.toString(), 5, null, null);
        assertTrue(result.contains("Error executing command:"));
        assertFalse(result.contains(SECRET));
        assertTrue(messages.stream().anyMatch(message -> message.role() == SimpleMessage.Type.PROBLEM));
        messages.forEach(message -> assertFalse(message.message().contains(SECRET)));
    }

    @Test
    void secretIsMaskedBeforeLineCut() {
        tool.setOutputFilter(text -> text.replace(SECRET, "[REDACTED]"));
        String prefix = "x".repeat(OutputTrim.MAX_LINE_CHARS - SECRET.length() / 2);
        String result = run("printf '%s\\n' '" + prefix + SECRET + "'");
        assertFalse(result.contains("hook-se"), "line trimming must not expose a secret fragment");
        String filtered = tool.shellRunCommand("printf '%s\\n' '" + SECRET + "'", tempDir.toString(), 5, null, "^hook-secret");
        assertTrue(filtered.contains("showing 0 of 1 lines"), "the search filter must see masked lines");
    }

    @Test
    void withoutHooksBehaviourIsUnchanged() {
        assertEquals("cwd=" + tempDir + "\nplain\nExit code: 7\n(0s, 12:00)", run("printf 'plain\\n'; exit 7"));
        var originalMessages = List.copyOf(messages);
        messages.clear();
        tool.setEnvironmentCustomizer(env -> {});
        tool.setOutputFilter(text -> text);
        assertEquals("cwd=" + tempDir + "\nplain\nExit code: 7\n(0s, 12:00)", run("printf 'plain\\n'; exit 7"));
        assertEquals(originalMessages, messages);
        tool.setEnvironmentCustomizer(null);
        tool.setOutputFilter(null);
        assertEquals("cwd=" + tempDir + "\nplain\nExit code: 7\n(0s, 12:00)", run("printf 'plain\\n'; exit 7"));
    }

    @Test
    void customizerFailurePreventsProcessStart() {
        Path marker = tempDir.resolve("started");
        tool.setEnvironmentCustomizer(env -> { throw new IllegalStateException(SECRET); });
        tool.setOutputFilter(text -> text.replace(SECRET, "[REDACTED]"));
        String result = run("touch '" + marker + "'");
        assertTrue(result.contains("Error executing command: [REDACTED]"));
        assertFalse(Files.exists(marker));
        messages.forEach(message -> assertFalse(message.message().contains(SECRET)));
    }
}
