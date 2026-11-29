package org.sterl.llmpeon.tool;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedConstruction;
import org.sterl.llmpeon.ai.AiProvider;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.tools.ShellTool;

import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ShellToolTest {

    @TempDir
    Path tempDir;

    ShellTool tool;

    @BeforeEach
    void setUp() {
        tool = new ShellTool();
    }

    /** prints {@code line <from>} .. {@code line <to>} (one per line) */
    private static String seqCommand(int from, int to) {
        String os = System.getProperty("os.name").toLowerCase();
        return os.contains("win")
                ? "for /L %i in (" + from + ",1," + to + ") do @echo line %i"
                : "for i in $(seq " + from + " " + to + "); do echo line $i; done";
    }

    private static List<String> linesOf(String result) {
        return result.lines().toList();
    }

    /** R-TD-6: exactly one <code>(Ns, HH:mm)</code> suffix per answer — a second one in the body is a
     *  violation even when the last line is correct. */
    private static void assertSingleStatsSuffix(String result) {
        var found = Pattern.compile("\\(\\d+s, \\d{2}:\\d{2}\\)").matcher(result).results().count();
        assertEquals(1, found, "the stats suffix must appear exactly once, found " + found + " in: " + result);
    }

    /** prints the current working directory */
    private static String pwdCommand() {
        return System.getProperty("os.name").toLowerCase().contains("win") ? "cd" : "pwd";
    }

    /** A Clock whose millis can be moved forward via an {@link AtomicLong}. */
    private static final class MutableClock extends Clock {
        private final ZoneId zone;
        private final long startMillis;
        private final AtomicLong offsetMillis;
        private final Instant startInstant;

        MutableClock(Instant startInstant, ZoneId zone, AtomicLong offsetMillis) {
            this.zone = zone;
            this.startInstant = startInstant;
            this.startMillis = startInstant.toEpochMilli();
            this.offsetMillis = offsetMillis;
        }

        @Override
        public ZoneId getZone() { return zone; }

        @Override
        public Clock withZone(ZoneId zone) {
            return new MutableClock(startInstant, zone, offsetMillis);
        }

        @Override
        public long millis() { return startMillis + offsetMillis.get(); }

        @Override
        public Instant instant() { return startInstant.plusMillis(offsetMillis.get()); }
    }

    /**
     * A Clock that moves a fixed step on every read — so a measurement taken twice without being
     * frozen yields two different values (the R-TD-6 regression guard). Start at a full minute:
     * the few reads of one call never cross it, so the wall time stays stable.
     */
    private static final class TickingClock extends Clock {
        private final Instant start;
        private final ZoneId zone;
        private final long stepMillis;
        private final AtomicLong reads = new AtomicLong();

        TickingClock(Instant start, ZoneId zone, long stepMillis) {
            this.start = start;
            this.zone = zone;
            this.stepMillis = stepMillis;
        }

        @Override
        public ZoneId getZone() { return zone; }

        @Override
        public Clock withZone(ZoneId zone) {
            return new TickingClock(start, zone, stepMillis);
        }

        @Override
        public long millis() { return start.toEpochMilli() + reads.getAndIncrement() * stepMillis; }

        @Override
        public Instant instant() { return Instant.ofEpochMilli(millis()); }
    }

    private static ToolLoopRequest requestWith(AiMonitor monitor) {
        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        return ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .monitor(monitor)
                .build();
    }

    /** Captures TOOL chat messages for terminal line assertions. */
    private static final class CapturingMonitor implements AiMonitor {
        final List<String> toolMessages = new ArrayList<>();
        @Override
        public void onChatResponse(SimpleMessage m) {
            if (m.role() == SimpleMessage.Type.TOOL) toolMessages.add(m.message());
        }
    }

    @Test
    void runOsCommand_mvnVersion() {
        String result = tool.shellRunCommand("mvn -version", tempDir.toString(), null, null, null);
        assertTrue(result.contains("Apache Maven"), "Expected maven version output, got: " + result);
    }

    @Test
    void runOsCommand_emptyCommand_throws() {
        assertThrows(IllegalArgumentException.class, () -> tool.shellRunCommand("", tempDir.toString(), null, null, null));
        assertThrows(IllegalArgumentException.class, () -> tool.shellRunCommand(null, tempDir.toString(), null, null, null));
    }

    @Test
    void runOsCommand_nullWorkingDir_usesCurrentDir() {
        // Null working directory is allowed - defaults to current dir
        String result = tool.shellRunCommand("echo hi", null, null, null, null);
        assertTrue(result.contains("hi"));
    }

    @Test
    void runOsCommand_invalidWorkingDir_throws() {
        assertThrows(IllegalArgumentException.class, () -> tool.shellRunCommand("echo hi", "/no/such/dir/xyz", null, null, null));
    }

    // BDD-2 e2e guard (org.sterl.llmpeon.core/docs/output-trim-service.md): 100 short lines, default maxChars -> whole, no note
    @Test
    void runOsCommand_defaultMaxCharsKeepsSmallOutputWhole() {
        String result = tool.shellRunCommand(seqCommand(1, 100), tempDir.toString(), null, null, null);
        var lines = linesOf(result);
        assertTrue(lines.get(1).startsWith("line 1"), "small output must keep the first line (line 2 after cwd=), got: " + result);
        assertTrue(lines.contains("line 100"), "small output must keep the last line, got: " + result);
        assertFalse(result.contains("truncated:"), "100 short lines (< 10k) must not be trimmed, got: " + result);
    }

    // BDD-3 (org.sterl.llmpeon.core/docs/output-trim-service.md): maxChars=500, ~2400-char output -> head + tail excerpt + disclosure
    @Test
    void runOsCommand_maxCharsHeadTailExcerpt() {
        String os = System.getProperty("os.name").toLowerCase();
        String command = os.contains("win")
                ? "for /L %i in (1,1,100) do @echo line %i padding-padding"
                : "for i in $(seq 1 100); do echo line $i padding-padding; done";
        String result = tool.shellRunCommand(command, tempDir.toString(), null, 500, null);
        var lines = linesOf(result);
        assertTrue(lines.get(1).startsWith("line 1"), "head must keep the first line, got: " + result);
        assertTrue(result.contains("line 100 padding"), "tail must keep the last line, got: " + result);
        assertFalse(result.contains("line 50 padding"), "middle line 50 must be dropped, got: " + result);
        assertTrue(result.contains("truncated:"), "expected trim disclosure, got: " + result);
        assertTrue(result.contains("chars total"), "expected total chars in the disclosure, got: " + result);
        assertTrue(result.contains(" shown"), "expected shown chars in the disclosure, got: " + result);
    }

    // (Paul) no hard cap (org.sterl.llmpeon.core/docs/output-trim-service.md): maxChars=100000 >> output -> whole, no note
    @Test
    void runOsCommand_maxCharsLargerThanOutputNoTrim() {
        String result = tool.shellRunCommand(seqCommand(1, 100), tempDir.toString(), null, 100000, null);
        var lines = linesOf(result);
        assertTrue(lines.get(1).startsWith("line 1"), "maxChars=100000 must keep the first line (no hard cap), got: " + result);
        assertTrue(lines.contains("line 100"), "all lines must be present, got: " + result);
        assertFalse(result.contains("truncated:"), "output below maxChars must not be trimmed, got: " + result);
    }

    // Default total cap: 4000 lines (~28k chars) -> head + tail near the 10k default, middle dropped
    @Test
    void runOsCommand_defaultTotalCapTrimsLargeOutput() {
        String result = tool.shellRunCommand(seqCommand(1, 4000), tempDir.toString(), null, null, null);
        var lines = linesOf(result);
        assertTrue(lines.get(1).startsWith("line 1"), "head must keep line 1, got: " + result);
        assertTrue(lines.contains("line 4000"), "tail must keep line 4000, got: " + result);
        assertFalse(lines.contains("line 2000"), "middle line 2000 must be dropped, got: " + result);
        assertTrue(result.contains("truncated:"), "expected trim disclosure, got: " + result);
        long shownLineCount = lines.stream().filter(l -> l.startsWith("line ")).count();
        assertTrue(shownLineCount < 1500, "only head+tail should be shown (~1000 lines), got " + shownLineCount);
    }


    // BDD-1 (org.sterl.llmpeon.core/docs/output-trim-service.md): a 3M-char minified line -> bounded to ~10k + per-line cap marker
    @Test
    void runOsCommand_minifiedLineCapped() {
        String os = System.getProperty("os.name").toLowerCase();
        String command = os.contains("win")
                ? "powershell -NoProfile -Command \"[Console]::Out.Write(('a' * 3000000))\""
                : "head -c 3000000 /dev/zero | tr '\\0' a";
        String result = tool.shellRunCommand(command, tempDir.toString(), null, null, null);
        assertTrue(result.length() <= 10_100, "3M-char line must be bounded to ~10k, got " + result.length() + " chars");
        assertTrue(result.contains("…(+2999500 chars)"), "expected per-line cap marker with cut count, got: " + result);
        assertTrue(result.contains("a".repeat(500)), "first 500 chars must be kept, got: " + result.substring(0, Math.min(120, result.length())));
        var m = java.util.regex.Pattern.compile("truncated: (\\d+) chars total").matcher(result);
        assertTrue(m.find(), "expected 'truncated: N chars total', got: " + result);
        assertTrue(Long.parseLong(m.group(1)) >= 3_000_000, "total must be >= 3M, got " + m.group(1));
    }

    // R4 (org.sterl.llmpeon.core/docs/shell-tool.md): timeout -> tree-kill, measured "after 1s", partial output uses the
    // same trim. 15k chars WITHOUT a trailing newline = the R4 regression case: the tree-kill's
    // EOF makes readLine deliver the unterminated final line (before the fix a surviving writer
    // held the pipe end open and the partial output was empty).
    @Test
    void runOsCommand_timeout_partialOutputUsesSameTrim() {
        String os = System.getProperty("os.name").toLowerCase();
        String command = os.contains("win")
                ? "powershell -NoProfile -Command \"[Console]::Out.Write(('a' * 15000)); Start-Sleep 5\""
                : "{ head -c 15000 /dev/zero | tr '\\0' a; sleep 5; }";
        String result = tool.shellRunCommand(command, tempDir.toString(), 1, null, null);
        assertTrue(result.contains("Command timed out after 1s"), "expected timeout, got: " + result);
        assertTrue(result.contains("Partial output"), "expected partial output, got: " + result);
        assertTrue(result.contains("truncated:"), "partial output must use the same trim, got: " + result);
        assertTrue(result.length() <= 10_100, "partial output must be bounded to ~10k, got " + result.length());
    }

    // (Task) filter + maxChars: the filter runs before the trim, so all matched lines survive a small budget
    @Test
    void runOsCommand_filterRunsBeforeTrim() {
        String os = System.getProperty("os.name").toLowerCase();
        String command = os.contains("win")
                ? "for /L %i in (1,1,100) do @echo noise %i & for /L %i in (1,1,20) do @echo ERROR %i"
                : "for i in $(seq 1 100); do echo noise $i; done; for i in $(seq 1 20); do echo ERROR $i; done";
        String result = tool.shellRunCommand(command, tempDir.toString(), null, 300, "ERROR");
        assertTrue(result.contains("filter: ERROR (regex, showing 20 of 120 lines)"),
                "expected filter disclosure (20 of 120), got: " + result);
        var lines = linesOf(result);
        for (int i = 1; i <= 20; i++) {
            assertTrue(lines.contains("ERROR " + i), "ERROR line " + i + " must be present (filter before trim), got: " + result);
        }
        assertFalse(result.contains("truncated:"), "filtered 200 chars < 300 maxChars -> no trim, got: " + result);
        assertFalse(result.contains("noise "), "non-matching noise lines must be excluded, got: " + result);
    }

    @Test
    void runOsCommand_filterMatch() {
        // filter "line 4" (regex) matches line 4 and line 40..49 = 11 of 100 lines
        String result = tool.shellRunCommand(seqCommand(1, 100), tempDir.toString(), null, null, "line 4");
        assertTrue(result.contains("filter: line 4 (regex, showing 11 of 100 lines)"),
                "expected filter disclosure, got: " + result);
        var lines = linesOf(result);
        assertTrue(lines.contains("line 4"));
        assertTrue(lines.contains("line 40"));
        assertTrue(lines.contains("line 49"));
        assertFalse(lines.contains("line 5"), "non-matching line 5 must be excluded, got: " + result);
        assertFalse(lines.contains("line 14"), "line 14 does not contain 'line 4', got: " + result);
    }

    @Test
    void runOsCommand_filterNoMatch() {
        String result = tool.shellRunCommand(seqCommand(1, 100), tempDir.toString(), null, null, "KEINMATCH");
        assertTrue(result.contains("filter: KEINMATCH (regex, showing 0 of 100 lines)"),
                "expected 0-match disclosure (no silent empty), got: " + result);
    }

    @Test
    void runOsCommand_filterInvalidRegexLiteralFallback() {
        // "[ungültig" is not a valid regex -> literal fallback, exact string match
        String result = tool.shellRunCommand("echo '[ungültig'; echo other", tempDir.toString(), null, null, "[ungültig");
        assertTrue(result.contains("filter: [ungültig (literal, showing 1 of 2 lines)"),
                "expected literal fallback disclosure, got: " + result);
        var lines = linesOf(result);
        assertTrue(lines.contains("[ungültig"));
        assertFalse(lines.contains("other"), "non-matching line must be excluded, got: " + result);
    }

    // (Task) filter + maxChars both active: filter disclosure AND trim note in the same output
    @Test
    void runOsCommand_filterWithMaxChars() {
        // filter "line" matches all 100 lines; maxChars=20 -> head line 1 + tail line 100 only
        String result = tool.shellRunCommand(seqCommand(1, 100), tempDir.toString(), null, 20, "line");
        assertTrue(result.contains("filter: line (regex, showing 2 of 100 lines)"),
                "expected filter disclosure (2 of 100), got: " + result);
        assertTrue(result.contains("truncated:"), "expected trim disclosure, got: " + result);
        var lines = linesOf(result);
        assertTrue(lines.contains("line 1"), "head must keep line 1, got: " + result);
        assertTrue(lines.contains("line 100"), "tail must keep line 100, got: " + result);
        assertFalse(lines.contains("line 50"), "middle line 50 must be dropped, got: " + result);
    }

    @Test
    void runOsCommand_filterInErrorPath() {
        // non-zero exit; the filter is still applied and disclosed
        String os = System.getProperty("os.name").toLowerCase();
        String command = os.contains("win") ? "echo boom & exit 3" : "echo boom; echo done; exit 3";
        String result = tool.shellRunCommand(command, tempDir.toString(), null, null, "boom");
        assertTrue(result.contains("filter: boom (regex, showing 1 of 2 lines)"),
                "expected filter disclosure in error path, got: " + result);
        assertTrue(result.contains("Exit code: 3"), "expected exit code, got: " + result);
    }

    @Test
    void runOsCommand_nonZeroExitCode() {
        String os = System.getProperty("os.name").toLowerCase();
        String command = os.contains("win") ? "cmd /c exit 42" : "exit 42";

        String result = tool.shellRunCommand(command, tempDir.toString(), null, null, null);
        assertTrue(result.contains("Exit code: 42"), "Expected exit code 42, got: " + result);
    }

    // UC-TD-2
    @Test
    void shellRunCommand_reportsDurationAndTime() {
        String result = tool.shellRunCommand("sleep 2", tempDir.toString(), null, null, null);
        var last = linesOf(result).get(linesOf(result).size() - 1);
        assertTrue(last.matches("\\(\\d+s, \\d{2}:\\d{2}\\)"),
                "last line should be stats suffix, got: " + last);
        assertTrue(last.contains("2s"), "duration should be measured ~2s, got: " + last);
    }

    // UC-TD-2
    @Test
    void shellRunCommand_timeout_reportsMeasuredDurationAndTime() {
        String result = tool.shellRunCommand("sleep 5", tempDir.toString(), 1, null, null);
        assertTrue(result.contains("Command timed out after 1s"),
                "timeout message should carry measured duration, got: " + result);
        var last = linesOf(result).get(linesOf(result).size() - 1);
        assertTrue(last.matches("\\(\\d+s, \\d{2}:\\d{2}\\)"),
                "last line should be stats suffix, got: " + last);
    }

    // UC-TD-2
    @Test
    void shellRunCommand_nonZeroExit_endsWithStats() {
        String result = tool.shellRunCommand("exit 42", tempDir.toString(), null, null, null);
        assertTrue(result.contains("Exit code: 42"), "expected exit code, got: " + result);
        var lines = linesOf(result);
        assertTrue(lines.get(lines.size() - 1).matches("\\(\\d+s, \\d{2}:\\d{2}\\)"),
                "last line should be stats suffix, got: " + result);
    }

    // R3
    @Test
    void r3DefaultSupplier_usesSupplierDirAndDisclosesCwd() throws Exception {
        var supplierDir = Files.createDirectories(tempDir.resolve("supplier-dir")).toAbsolutePath().normalize();
        tool.setDefaultWorkingDir(() -> supplierDir);

        var lines = linesOf(tool.shellRunCommand(pwdCommand(), null, null, null, null));

        assertEquals("cwd=" + supplierDir, lines.get(0),
                "first line must disclose the effective dir: " + lines);
        // canonical path: on macOS the temp dir sits behind a /var/folders -> /private/var/folders
        // symlink, and pwd reports the physical path (known-risk R3, Plan §5 fallback)
        assertEquals(supplierDir.toFile().getCanonicalPath(), lines.get(1),
                "must execute in the supplier dir, not the process CWD: " + lines);
    }

    // R3
    @Test
    void r3SupplierCallTimeEvaluation_followsChangedReference() throws Exception {
        var dirA = Files.createDirectories(tempDir.resolve("dir-a")).toAbsolutePath().normalize();
        var dirB = Files.createDirectories(tempDir.resolve("dir-b")).toAbsolutePath().normalize();
        var ref = new AtomicReference<Path>(dirA);
        tool.setDefaultWorkingDir(ref::get);

        var first = linesOf(tool.shellRunCommand(pwdCommand(), null, null, null, null));
        assertEquals("cwd=" + dirA, first.get(0), "first call must use the supplier's value: " + first);

        ref.set(dirB);
        var second = linesOf(tool.shellRunCommand(pwdCommand(), null, null, null, null));
        assertEquals("cwd=" + dirB, second.get(0),
                "supplier must be re-read at call time (no frozen field): " + second);
        assertEquals(dirB.toFile().getCanonicalPath(), second.get(1),
                "second call must execute in the new dir (canonical: /var/folders symlink, Plan §5 fallback): " + second);
    }

    // R3
    @Test
    void r3SupplierReturnsNull_fallsBackToProcessCwdWithDisclosure() {
        tool.setDefaultWorkingDir(() -> null);

        var lines = linesOf(tool.shellRunCommand("echo hi", null, null, null, null));

        assertEquals("cwd=" + Path.of(".").toAbsolutePath().normalize(), lines.get(0),
                "null supplier result must fall back to the process CWD (disclosed): " + lines);
        assertEquals("hi", lines.get(1), "the command must still run: " + lines);
    }

    // R3
    @Test
    void r3NoSupplier_set_keepsCurrentDirAndDisclosesCwd() {
        // no setDefaultWorkingDir call at all — regression guard: "." default + disclosure
        var lines = linesOf(tool.shellRunCommand("echo hi", null, null, null, null));

        assertEquals("cwd=" + Path.of(".").toAbsolutePath().normalize(), lines.get(0),
                "without a supplier the process CWD must be used and disclosed: " + lines);
        assertEquals("hi", lines.get(1), "the command must still run: " + lines);
    }

    // R3
    @Test
    void r3ExplicitWorkingDir_ignoresSupplier() throws Exception {
        var dirA = Files.createDirectories(tempDir.resolve("dir-a")).toAbsolutePath().normalize();
        var dirB = Files.createDirectories(tempDir.resolve("dir-b")).toAbsolutePath().normalize();
        tool.setDefaultWorkingDir(() -> dirA);

        var lines = linesOf(tool.shellRunCommand(pwdCommand(), dirB.toString(), null, null, null));

        assertEquals("cwd=" + dirB, lines.get(0),
                "an explicit workingDirectory must win over the supplier: " + lines);
        assertEquals(dirB.toFile().getCanonicalPath(), lines.get(1),
                "must execute in the explicit dir (canonical: /var/folders symlink, Plan §5 fallback): " + lines);
    }

    // UC-TD-5
    @Test
    void shellRunCommand_denied_endsWithStats() {
        var offset = new AtomicLong(0);
        tool.setClock(new MutableClock(Instant.parse("2026-11-27T13:32:00Z"), ZoneId.of("UTC"), offset));
        boolean[] confirmed = {false};
        tool.setConfirmationProvider((cmd, wd) -> {
            confirmed[0] = true;
            offset.set(2400);
            return "No";
        });

        try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class)) {
            String result = tool.shellRunCommand("echo ignored", tempDir.toString(), 123, null, null);
            assertTrue(pbMock.constructed().isEmpty(), "no ProcessBuilder must be constructed");
            assertTrue(confirmed[0], "confirmation provider must have been called");
            var lines = linesOf(result);
            assertEquals(2, lines.size(), "result must have exactly 2 lines (body + suffix)");
            assertEquals("Shell command execution denied!", lines.get(0),
                    "body must be unchanged denied text: " + result);
            assertEquals("(2s, 13:32)", lines.get(1),
                    "last line must be stats suffix with measured duration, got: " + lines.get(1));
        }
    }

    // UC-TD-5
    @Test
    void shellRunCommand_ioException_endsWithStats() throws IOException {
        var offset = new AtomicLong(0);
        tool.setClock(new MutableClock(Instant.parse("2026-11-27T13:32:00Z"), ZoneId.of("UTC"), offset));

        try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                (mock, ctx) -> {
                    when(mock.environment()).thenReturn(new HashMap<>(System.getenv()));
                    when(mock.start()).thenAnswer(inv -> {
                        offset.set(2400);
                        throw new IOException("injected start failure");
                    });
                })) {

            String result = tool.shellRunCommand("echo ignored", tempDir.toString(), 123, null, null);
            assertEquals(1, pbMock.constructed().size(), "exactly one ProcessBuilder must be constructed");
            var built = pbMock.constructed().get(0);
            verify(built).start();

            var lines = linesOf(result);
            assertTrue(lines.get(0).startsWith("cwd="), "first line must start with cwd=, got: " + lines.get(0));
            assertTrue(result.contains("Error executing command: injected start failure"),
                    "body must contain the error message, got: " + result);
            assertEquals("(2s, 13:32)", lines.get(lines.size() - 1),
                    "last line must be stats suffix with measured duration, got: " + lines.get(lines.size() - 1));
            assertSingleStatsSuffix(result);
        }
    }

    // UC-TD-5
    @Test
    void shellRunCommand_interrupted_endsWithStats() throws Exception {
        var offset = new AtomicLong(0);
        tool.setClock(new MutableClock(Instant.parse("2026-11-27T13:32:00Z"), ZoneId.of("UTC"), offset));

        assertFalse(Thread.interrupted(), "interrupt flag must be clear before test");
        try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                (mock, ctx) -> {
                    when(mock.environment()).thenReturn(new HashMap<>(System.getenv()));
                    Process processMock = mock(Process.class);
                    when(mock.start()).thenReturn(processMock);
                    when(processMock.getInputStream()).thenReturn(InputStream.nullInputStream());
                    when(processMock.waitFor(anyLong(), eq(TimeUnit.SECONDS)))
                            .thenAnswer(inv -> {
                                offset.set(2400);
                                throw new InterruptedException("injected wait interruption");
                            });
                })) {

            String result = tool.shellRunCommand("echo ignored", tempDir.toString(), 123, null, null);
            assertEquals(1, pbMock.constructed().size(), "exactly one ProcessBuilder must be constructed");
            var built = pbMock.constructed().get(0);
            verify(built).start();

            var lines = linesOf(result);
            assertTrue(lines.get(0).startsWith("cwd="), "first line must start with cwd=, got: " + lines.get(0));
            assertTrue(result.contains("Command interrupted: injected wait interruption"),
                    "body must contain the interrupt message, got: " + result);
            assertTrue(result.contains("Output so far:"),
                    "body must contain the output so far section, got: " + result);
            assertEquals("(2s, 13:32)", lines.get(lines.size() - 1),
                    "last line must be stats suffix with measured duration, got: " + lines.get(lines.size() - 1));
            assertSingleStatsSuffix(result);

            assertTrue(Thread.interrupted(), "interrupt flag must be set after the call");
        } finally {
            Thread.interrupted(); // clear flag to avoid contaminating other tests
        }
    }

    // UC-TD-5
    @Test
    void shellRunCommand_timeout_pinsBothMeasuringPoints() {
        var offset = new AtomicLong(0);
        tool.setClock(new MutableClock(Instant.parse("2026-11-27T13:32:00Z"), ZoneId.of("UTC"), offset));

        // confirmation: delay by 30s, then accept
        tool.setConfirmationProvider((cmd, wd) -> {
            offset.addAndGet(30_000);
            return "Yes";
        });

        try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                (mock, ctx) -> {
                    when(mock.environment()).thenReturn(new HashMap<>(System.getenv()));
                    Process processMock = mock(Process.class);
                    when(mock.start()).thenReturn(processMock);
                    when(processMock.getInputStream()).thenReturn(InputStream.nullInputStream());
                    // timeout after 2s of execution (32s total elapsed)
                    when(processMock.waitFor(anyLong(), eq(TimeUnit.SECONDS)))
                            .thenAnswer(inv -> {
                                offset.addAndGet(2_000);
                                return false;
                            });
                })) {

            String result = tool.shellRunCommand("echo ignored", tempDir.toString(), 1, null, null);
            var lines = linesOf(result);

            // the timeout line must only count time AFTER execution start (2s), not confirmation (30s)
            assertTrue(result.contains("Command timed out after 2s"),
                    "timeout must measure only execution time (2s), not confirmation delay (30s), got: " + result);
            // the stats suffix must measure the FULL duration (30s confirmation + 2s execution)
            assertEquals("(32s, 13:32)", lines.get(lines.size() - 1),
                    "last line must be stats suffix with total duration (32s), got: " + lines.get(lines.size() - 1));
            assertSingleStatsSuffix(result);
        }
    }

    // R-TD-5
    @Test
    void shellRunCommand_emptyOutput_emitsTerminalLine() {
        // a clock that moves on every read: unfrozen, the two surfaces would show different durations
        tool.setClock(new TickingClock(Instant.parse("2026-11-27T13:32:00Z"), ZoneId.of("UTC"), 1_500));
        var monitor = new CapturingMonitor();
        tool.withToolRequest(requestWith(monitor));
        String result = tool.shellRunCommand("true", tempDir.toString(), null, null, null);
        assertTrue(result.contains("cwd="), "result must start with cwd=, got: " + result);
        var last = linesOf(result).get(linesOf(result).size() - 1);
        assertTrue(last.matches("\\(\\d+s, \\d{2}:\\d{2}\\)"),
                "last line must be stats suffix, got: " + last);
        // the Running line + the Command finished line
        assertEquals(2, monitor.toolMessages.size(), "Running + Command finished lines must be emitted");
        String terminalLine = monitor.toolMessages.get(1);
        assertTrue(terminalLine.startsWith("Command finished (exit 0) reading 0 lines ..."),
                "terminal line must start with Command finished, got: " + terminalLine);
        assertTrue(terminalLine.matches(
                "Command finished \\(exit 0\\) reading 0 lines \\.\\.\\. \\(\\d+s, \\d{2}:\\d{2}\\) \\(\\d+ chars\\)"),
                "terminal line must carry stats + chars suffix, got: " + terminalLine);
        // R-TD-6: one measurement per call — the chat line repeats exactly the models suffix
        assertTrue(terminalLine.contains(last),
                "terminal line must carry the suffix of the model answer " + last + ", got: " + terminalLine);
    }
}
