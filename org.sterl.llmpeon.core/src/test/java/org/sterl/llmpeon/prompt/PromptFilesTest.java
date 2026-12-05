package org.sterl.llmpeon.prompt;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

class PromptFilesTest {
    // UC-PLN-3
    @Test
    void cleanupKeepsParkedPlansUntilResumption() throws IOException {
        var text = Files.readString(Path.of("src/main/resources/org/sterl/llmpeon/prompts/po-delegation.md"));
        assertThat(text).contains("nur abgeschlossene Pläne (`*-done*.md`)",
                "Geparkte Pläne (`*-parked*.md`) bleiben bis zur Wiederaufnahme",
                "danach löscht sie nur Jon");
    }

    @Test
    void noPromptNamesTheOldPlanFile() throws IOException {
        try (var files = Files.list(Path.of("src/main/resources/org/sterl/llmpeon/prompts"))) {
            for (var file : files.filter(p -> p.toString().endsWith(".md")).toList()) {
                assertThat(Files.readString(file)).as(file.getFileName().toString())
                        .doesNotContain("overview.md", "planPath");
            }
        }
    }
}
