package org.sterl.llmpeon.tool.tools;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.function.Supplier;

import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.CallStats;
import org.sterl.llmpeon.shared.OutputTrim;
import org.sterl.llmpeon.shared.SearchQuery;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.shared.UserToolEnvironment;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

/**
 * Executes shell commands (e.g. maven, git, npm) with timeout support.
 */
public class ShellTool extends AbstractTool {

    public static final String OPERATION_SYSTEM_INFORMATION = "readOperationSystemInformation";
    public static final String SHELL_RUN_COMMAND = "shellRunCommand";

    @FunctionalInterface
    public interface ShellConfirmationProvider {
        String confirm(String command, String workDir);
    }

    private static final int DEFAULT_TIMEOUT_S = 60;
    public static final int MAX_CAPTURE_CHARS = 1_000_000;

    private ShellConfirmationProvider confirmationProvider = null;
    private Supplier<Path> defaultWorkingDir = null; // set at construction, before first use (same as confirmationProvider)
    private Clock clock = Clock.systemDefaultZone(); // test seam — CallStats takes the injected clock, no static mocking needed

    private Consumer<Map<String, String>> environmentCustomizer;
    private UnaryOperator<String> outputFilter;

    public void setEnvironmentCustomizer(Consumer<Map<String, String>> environmentCustomizer) {
        this.environmentCustomizer = environmentCustomizer;
    }

    public void setOutputFilter(UnaryOperator<String> outputFilter) {
        this.outputFilter = outputFilter;
    }

    private String filterOutput(String text) {
        return outputFilter == null ? text : outputFilter.apply(text);
    }

    @Override
    public boolean isEditTool() { return true; }

    public void setConfirmationProvider(ShellConfirmationProvider confirmationProvider) {
        this.confirmationProvider = confirmationProvider;
    }

    /** R3 (shell-tool.md): supplies the default working directory at call time (active project);
     *  null or a null result = fall back to the process CWD (".") as before. */
    public void setDefaultWorkingDir(Supplier<Path> defaultWorkingDir) {
        this.defaultWorkingDir = defaultWorkingDir;
    }

    /** Test seam: the clock the call measurement runs on (R-TD-5); production keeps the system clock. */
    public void setClock(Clock clock) {
        this.clock = clock;
    }

    @Tool(name = OPERATION_SYSTEM_INFORMATION, value = "Read OS and environment info: name, Java version, user home, PATH, temp dir.")
    public String readOperationSystemInformation() {
        return "java.version: " + System.getProperty("java.version")
            + "\nos.name: " + System.getProperty("os.name")
            + "\nos.arch: " + System.getProperty("os.arch")
            + "\nuser.home: " + System.getProperty("user.home")
            + "\nuser.dir: " + System.getProperty("user.dir")
            + "\nuser.name: " + System.getProperty("user.name")
            + "\nPATH: " + System.getenv("PATH")
            + "\ntmpdir: " + System.getProperty("java.io.tmpdir");
    }

    @Tool(name = SHELL_RUN_COMMAND, value =
            "Run a shell command (build, test, git, search/measure like grep or wc). "
            + "Read and write files with the file tools, never bypass their limits via shell.")
    public String shellRunCommand(
            @P(description = "shell command", name = "command") 
            String command,
            @P(description = "disk path, default current project", name = "workDir", required = false) 
            String workDir,
            @P(description = "timeout in seconds, default=" + DEFAULT_TIMEOUT_S, required = false, name = "timeout") 
            Integer timeout,
            @P(description = "filter output lines (regex, literal fallback) — like `| grep`", name = "filter", required = false) 
            String filter) {

        ArgsUtil.requireNonBlank(command, "command");
        var stats = new CallStats(clock);
        if (timeout == null) timeout = DEFAULT_TIMEOUT_S;
        Path defaultDir = defaultWorkingDir != null ? defaultWorkingDir.get() : null;
        if (workDir == null) {
            // R3: default = supplier (active project) at call time; no supplier/no project = process CWD
            workDir = (defaultDir != null ? defaultDir : Path.of(".")).toAbsolutePath().toString();
        }
        // the filter runs at read time, before the trim window, so it sees the whole stream
        SearchQuery query = (filter == null || filter.isBlank()) ? null : SearchQuery.of(filter);

        if (confirmationProvider != null) {
            String updatedCommand = confirmationProvider.confirm(command, workDir);

            if ("No".equalsIgnoreCase(updatedCommand)) {
                String body = "Shell command execution denied!";
                return resultWithSuffix(body, stats, null);
            }
            if (!"Yes".equalsIgnoreCase(updatedCommand)) {
                command = updatedCommand;
            }
        }

        Path effectiveDir = Path.of(workDir).toAbsolutePath().normalize();
        if (!effectiveDir.toFile().isDirectory()) {
            throw new IllegalArgumentException(filterOutput("workDir is not a valid directory: "
                    + workDir + " - set default is/was: " + defaultDir));
        }
        // R3: disclose the effective (absolute + normalized) working dir — first line of every run result
        String cwdPrefix = "cwd=" + effectiveDir + System.lineSeparator();

        var outcome = runCommand(command, effectiveDir, timeout, query, cwdPrefix, stats);
        return outcome.disclosure + resultWithSuffix(outcome.body, stats, outcome.terminalLine);
    }

    /** The one exit that appends the stats suffix and emits the optional terminal line (R-TD-6). */
    private String resultWithSuffix(String body, CallStats stats, String terminalLine) {
        // freeze first: the model answer and the terminal line must show the same measurement
        stats.stop();
        body = filterOutput(body);
        if (terminalLine != null) terminalLine = filterOutput(terminalLine);
        String result = stats.suffix() + System.lineSeparator() + body;
        if (terminalLine != null) {
            onTool(terminalLine + " " + stats.suffix() + " " + StringUtil.charsSuffix(result));
        }
        return result;
    }

    /** suffix-free body plus optional terminal monitor line; never the complete model answer (R-TD-6). */
    private record ShellOutcome(String body, String terminalLine, String disclosure) {
        private ShellOutcome(String body, String terminalLine) {
            this(body, terminalLine, "");
        }
    }

    private ShellOutcome runCommand(
            String command, Path effectiveDir, int timeout,
            SearchQuery query, String cwdPrefix, CallStats stats) {

        String[] shellCommand;
        String os = System.getProperty("os.name").toLowerCase();
        if (os.contains("win")) {
            shellCommand = new String[] { "cmd.exe", "/c", command };
        } else if (Files.isRegularFile(Path.of("/bin/zsh"))) {
            shellCommand = new String[] { "/bin/zsh", "-l", "-c", command };
        } else {
            shellCommand = new String[] { "/bin/bash", "-l", "-c", command };
        }

        // Shared with the reader thread; only read after reader.join() to
        // guarantee visibility (join() establishes a happens-before edge).
        // The reader bounds individual lines; the window bounds retained head/tail output.
        OutputTrim.Window window = OutputTrim.window(MAX_CAPTURE_CHARS);
        int[] totalLines = new int[1];
        try {
            onTool(filterOutput("Running: `" + command + "` in " + effectiveDir));

            var pb = new ProcessBuilder(shellCommand);
            pb.directory(effectiveDir.toFile());
            prepareUserToolEnvironment(pb.environment());
            // ensure we have set Xmx for mvn as it is very slow otherwise ...
            if (command.contains("mvn")) pb.environment().putIfAbsent("MAVEN_OPTS", "-Xmx4g");
            if (environmentCustomizer != null) {
                try {
                    environmentCustomizer.accept(pb.environment());
                } catch (RuntimeException e) {
                    throw new IOException(e.getMessage(), e);
                }
            }
            pb.redirectErrorStream(true); // merge stderr into stdout
            var process = pb.start();

            Thread reader = new Thread(() -> {
                try (var br = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    var line = new StringBuilder();
                    boolean oversized = false;
                    boolean previousCarriageReturn = false;
                    int character;
                    while ((character = br.read()) != -1) {
                        if (character == '\n' && previousCarriageReturn) {
                            previousCarriageReturn = false;
                            continue;
                        }
                        previousCarriageReturn = character == '\r';
                        if (character == '\n' || character == '\r') {
                            captureLine(window, query, totalLines, line, oversized);
                            line.setLength(0);
                            oversized = false;
                        } else if (!oversized) {
                            if (line.length() == MAX_CAPTURE_CHARS) {
                                oversized = true;
                                line.setLength(0);
                            } else {
                                line.append((char) character);
                            }
                        }
                    }
                    if (oversized || !line.isEmpty()) captureLine(window, query, totalLines, line, oversized);
                } catch (IOException e) {
                    // stream closed
                }
            });
            reader.setDaemon(true);
            reader.start();

            long executionStartedAt = stats.durationMs();
            boolean completed = process.waitFor(timeout, TimeUnit.SECONDS);
            if (!completed) {
                // R4 (shell-tool.md): freeze the measured time until the timeout fired — the
                // cleanup below must not inflate it; the total (incl. cleanup) stays in the suffix
                String timedOutAfter = StringUtil.humanElapsed(stats.durationMs() - executionStartedAt);
                // R4: snapshot the tree BEFORE the kill — afterwards the children are reparented
                // out of the subtree and a surviving writer holds the pipe end open
                var descendants = process.descendants().toList();
                descendants.forEach(ProcessHandle::destroyForcibly); // children first
                process.destroyForcibly(); // then the parent
                process.waitFor(); // reap
                reader.join(3000); // safety net only — the kill's EOF already unblocks the reader

                String partial;
                if (totalLines[0] == 0 && commandUsesShellTail(command)) {
                    partial = "Don't pipe through `tail`/`head` — tool results are trimmed centrally. Consider a longer timeout.";
                } else {
                    partial = buildOutput(window, query, totalLines[0]).text();
                }
                String body = cwdPrefix + "Command timed out after " + timedOutAfter
                    + ". Partial output:\n" + partial;
                String terminalLine = "Command timed out (exit killed) - " + (totalLines[0] == 0 ? "no output" : totalLines[0] + " lines captured");
                return new ShellOutcome(body, terminalLine, buildOutput(window, query, totalLines[0]).disclosure());
            }

            reader.join(2000);
            int exitCode = process.exitValue();

            var output = buildOutput(window, query, totalLines[0]);
            String resultStr = output.text();
            if (exitCode != 0) {
                resultStr = "Exit code: " + exitCode + System.lineSeparator() + resultStr;
            }
            String body;
            String terminalLine;
            if (resultStr.isEmpty()) {
                body = cwdPrefix;
            } else {
                body = cwdPrefix + resultStr;
            }
            terminalLine = "Command finished (exit " + exitCode + ") reading " 
                    + output.shownLines() + " lines ...";
            return new ShellOutcome(body, terminalLine, output.disclosure());

        } catch (IOException e) {
            onProblem(filterOutput("Failed to run: " + command + " " + e.getMessage()));
            String body = cwdPrefix + "Error executing command: " + e.getMessage()
                + System.lineSeparator() + "Output so far:" + System.lineSeparator()
                + buildOutput(window, query, totalLines[0]).text();
            return new ShellOutcome(body, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            String body = cwdPrefix + "Command interrupted: " + e.getMessage()
                + System.lineSeparator() + "Output so far:" + System.lineSeparator()
                + buildOutput(window, query, totalLines[0]).text();
            return new ShellOutcome(body, "Stopped " + command);
        }
    }

    /** crude but effective: catches `| tail`, `|tail`, `| head`, `|head` as a trailing/mid pipe stage */
    private static boolean commandUsesShellTail(String command) {
        return (command.contains("| tail") || command.contains("|tail")) 
            || (command.contains("| head") || command.contains("|head"));
    }


    private static void prepareUserToolEnvironment(java.util.Map<String, String> env) {
        var userEnv = UserToolEnvironment.current();
        if (!userEnv.pathPrefix().isEmpty()) {
            env.put("PATH", userEnv.pathPrefix() + File.pathSeparator + env.getOrDefault("PATH", ""));
        }
        if (userEnv.javaHome() != null) env.putIfAbsent("JAVA_HOME", userEnv.javaHome());
    }


    /**
     * Builds the output body: the trimmed window text, prefixed with a filter disclosure when a
     * filter is active (repo contract: every truncation/filter is named). The disclosure names
     * the pattern, the search mode and how many of the total read lines are shown in the window.
     */
    private static ShownOutput buildOutput(OutputTrim.Window window, SearchQuery query, int totalLines) {
        OutputTrim.Result result = window.build();
        String text = result.text();
        if (query != null) {
            String disclosure = "filter: " + query.query() + " (" + (query.literal() ? "literal" : "regex")
                + ", showing " + result.shownLines() + " of " + totalLines + " lines)";
            text = disclosure + System.lineSeparator() + text;
        }
        String disclosure = result.truncated()
                ? "(output exceeded " + MAX_CAPTURE_CHARS + " chars: shown head + tail, "
                        + result.totalChars() + " chars total)" + System.lineSeparator()
                : "";
        return new ShownOutput(text, result.shownLines(), disclosure);
    }

    private void captureLine(OutputTrim.Window window, SearchQuery query, int[] totalLines,
            StringBuilder raw, boolean oversized) {
        totalLines[0]++;
        if (oversized) {
            window.addLine("(line with more than " + MAX_CAPTURE_CHARS + " chars omitted)");
            return;
        }
        String line = raw.toString();
        if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
        line = filterOutput(line);
        if (query == null || query.matches(line)) window.addLine(line);
    }

    private record ShownOutput(String text, int shownLines, String disclosure) {}
}
