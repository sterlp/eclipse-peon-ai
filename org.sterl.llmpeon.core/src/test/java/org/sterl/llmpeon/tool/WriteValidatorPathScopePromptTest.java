package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * R6 (docs/write-path-validator.md): every validator words its own scope and the agent prompt only
 * quotes it — one source for the permission. Core tests carry no UC ids, core docs define rules.
 */
class WriteValidatorPathScopePromptTest {

    @Test
    void allowAllSaysNothing() {
        assertThat(WriteValidator.ALLOW_ALL.pathScopePrompt()).isEmpty();
    }

    @Test
    void denyAllNamesItsReadOnlyScope() {
        String scope = WriteValidator.DENY_ALL.pathScopePrompt();

        assertThat(scope).contains("read only");
        // and no writable place to aim at
        assertThat(scope).doesNotContain("/").doesNotContain("docs");
    }

    @Test
    void docsPromptNamesEveryPatternAndNoOther() {
        var globs = ((AllowlistWriteValidator) WriteValidator.DOCS).globs();

        // the pattern list is the measure, not the wording: a pattern the prompt does not name fails
        // here, and so does an area the prompt promises without a pattern behind it (R6)
        assertThat(areasOf(quotedTokens(WriteValidator.DOCS.pathScopePrompt())))
                .containsExactlyInAnyOrderElementsOf(areasOf(globs));
    }

    /** The backtick-quoted tokens of a scope text — how its areas are named to the agent. */
    private static List<String> quotedTokens(String text) {
        var matcher = Pattern.compile("`([^`]+)`").matcher(text);
        var quoted = new ArrayList<String>();
        while (matcher.find()) quoted.add(matcher.group(1));
        return quoted;
    }

    /** Pattern or quoted token reduced to its distinguishing areas — a docs glob yields
     *  {@code docs}, {@code *.yml} yields {@code .yml}, so both sides of R6 compare on one token set. */
    private static List<String> areasOf(Collection<String> parts) {
        return parts.stream()
                .flatMap(part -> Arrays.stream(part.split("[*/]")))
                .filter(part -> !part.isBlank())
                .distinct()
                .toList();
    }

    @Test
    void dynamicRootsNamesExactlyItsOwnRoots() {
        Path configDir = Path.of("/inc4/home");
        Path tmp = Path.of("/inc4/tmp");
        Path openedLater = Path.of("/inc4/projects/petclinic");
        var additional = new ArrayList<>(List.of(tmp));
        DynamicRootsWriteValidator validator =
                new DynamicRootsWriteValidator(configDir, () -> List.copyOf(additional));

        String scope = validator.pathScopePrompt();
        assertThat(scope).contains(configDir.toString(), tmp.toString());
        assertThat(scope).doesNotContain(openedLater.toString());

        // read from validate()'s own source ⇒ a root opened later is in the prompt of the next turn
        additional.add(openedLater);
        assertThat(validator.pathScopePrompt()).contains(openedLater.toString());
    }
}
