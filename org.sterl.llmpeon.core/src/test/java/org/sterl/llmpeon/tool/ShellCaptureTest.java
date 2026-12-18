package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.tool.tools.ShellTool;

import dev.langchain4j.agent.tool.Tool;

class ShellCaptureTest {
    @TempDir
    Path directory;

    // UC-TG-4
    @Test
    void shellReturnsAll20000CharsAndNoMaxCharsParam() throws Exception {
        String content = "x".repeat(20_000);
        Files.writeString(directory.resolve("output.txt"), content);
        String result = new ShellTool().shellRunCommand("cat output.txt", directory.toString(), null, null);
        assertThat(result.lines()).contains(content);
        var method = ShellTool.class.getMethod("shellRunCommand", String.class, String.class, Integer.class, String.class);
        assertThat(method.getAnnotation(Tool.class).value()).noneMatch(text -> text.contains("maxChars"));
    }

    @Test
    void outputBeyondMemoryBoundKeepsHeadAndTailAndDiscloses() throws Exception {
        String content = "first\n" + ("x".repeat(999) + "\n").repeat(1_100) + "last\n";
        Files.writeString(directory.resolve("output.txt"), content);
        String result = new ShellTool().shellRunCommand("cat output.txt", directory.toString(), null, null);
        assertThat(result).startsWith("(output exceeded 1000000 chars: shown head + tail, " + content.length() + " chars total)\n");
        assertThat(result.lines()).contains("first", "last");
        assertThat(result.length()).isLessThan(1_001_000);
    }

    @Test
    void carriageReturnsAndLineFeedsPreserveLineBoundaries() throws Exception {
        Files.writeString(directory.resolve("output.txt"), "first\rsecond\r\nthird\nfourth");
        String result = new ShellTool().shellRunCommand("cat output.txt", directory.toString(), null, null);
        assertThat(result).contains("first\nsecond\nthird\nfourth");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void oversizedLineNeverReachesHooksOrResult(boolean withFilter) throws Exception {
        String secret = "capture-test-secret";
        Path input = directory.resolve("output.txt");
        Files.writeString(input, "x".repeat(1_000_001) + secret + "\nnormal\n");
        var tool = new ShellTool();
        List<String> hookInputs = new ArrayList<>();
        if (withFilter) tool.setOutputFilter(text -> {
            hookInputs.add(text);
            return text;
        });
        String result = tool.shellRunCommand("cat output.txt", directory.toString(), null, withFilter ? "normal" : null);
        assertThat(result.lines()).contains("(line with more than 1000000 chars omitted)", "normal");
        assertThat(result).doesNotContain(secret);
        assertThat(hookInputs).noneMatch(text -> text.contains(secret));
    }
}
