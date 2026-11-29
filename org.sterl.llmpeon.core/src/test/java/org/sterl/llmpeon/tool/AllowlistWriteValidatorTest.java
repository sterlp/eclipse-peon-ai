package org.sterl.llmpeon.tool;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

class AllowlistWriteValidatorTest {

    final AllowlistWriteValidator docs = (AllowlistWriteValidator) WriteValidator.DOCS;

    @Test
    void allows_markdown_in_docs() {
        assertDoesNotThrow(() -> docs.validate("MyProject/docs/feature.md"));
        assertDoesNotThrow(() -> docs.validate("docs/feature.md")); // via *.md
    }

    @Test
    void allows_any_markdown_anywhere() {
        assertDoesNotThrow(() -> docs.validate("README.md"));
    }

    @Test
    void allows_non_markdown_inside_a_docs_path() {
        assertDoesNotThrow(() -> docs.validate("proj/docs/img/logo.png"));
    }

    @Test
    void rejects_source_file() {
        var ex = assertThrows(IllegalArgumentException.class,
                () -> docs.validate("src/main/java/Foo.java"));
        assertTrue(ex.getMessage().contains("Write denied"));
    }

    @Test
    void rejectsTraversalThroughDocs() {
        // Bug-Hunt #9: raw glob match lets a/docs/../../Foo.java through (matches */docs/*);
        // the normalized path (Foo.java) is outside the scope → must throw.
        // Fixture name must stay one R8 rejects: a .txt or .md target would be allowed after
        // normalization and the test would go green without proving the normalization.
        var ex = assertThrows(IllegalArgumentException.class,
                () -> docs.validate("a/docs/../../Foo.java"));
        assertTrue(ex.getMessage().contains("Write denied"));
        // The LLM sees the original path it sent, not the normalized one.
        assertTrue(ex.getMessage().contains("a/docs/../../Foo.java"),
                "error should show the original path, was: " + ex.getMessage());
    }

    @Test
    void rejectsBackslashTraversalThroughDocs() {
        // Bug-Hunt #9f: mixed-separator traversal a/docs/..\..\Foo.java —
        // raw string contains /docs/ so the glob */docs/* matches before segment resolution;
        // after \→/ conversion the path resolves to Foo.java → outside the scope → must throw.
        var ex = assertThrows(IllegalArgumentException.class,
                () -> docs.validate("a/docs/..\\..\\Foo.java"));
        assertTrue(ex.getMessage().contains("Write denied"));
        assertTrue(ex.getMessage().contains("a/docs/..\\..\\Foo.java"),
                "error should show the original path, was: " + ex.getMessage());
    }

    @Test
    void rejectsBddTraversalExample() {
        // Regression pin for the original BDD string: docs/../../Foo.java has no /docs/ substring,
        // so it never matched */docs/* — already rejected, keep it that way.
        assertThrows(IllegalArgumentException.class,
                () -> docs.validate("docs/../../Foo.java"));
    }

    // UC-WPV-3
    @Test
    void allowsDocsAndSettings_rejectsBuildFiles() {
        for (var allowed : List.of("llmpeon-parent/docs/modell.yml",
                "homepage/src/setup/intro.mdx",
                "notizen.txt",
                "/home/x/.peon/commands/build.yml",
                "llmpeon-parent/.agents/skills/build/SKILL.md",
                "llmpeon-parent/.github/workflows/release.yml")) {
            assertDoesNotThrow(() -> docs.validate(allowed), allowed + " must be writable (R8)");
        }
        for (var denied : List.of("llmpeon-parent/build.properties",
                "llmpeon-parent/OSGI-INF/l10n/bundle.properties",
                "llmpeon-parent/.github/deploy.sh")) {
            var ex = assertThrows(IllegalArgumentException.class, () -> docs.validate(denied),
                    denied + " is a build file and must stay denied (R8)");
            var message = ex.getMessage();
            assertTrue(message.contains("Write denied"), denied);
            // the rejection names the allowed areas — measured against the pattern list itself, so
            // no pattern wording is pinned (UC-WPV-3: "die Ablehnung nennt die erlaubten Bereiche")
            for (var glob : docs.globs()) {
                assertTrue(message.contains(glob),
                        "the rejection must name the allowed area " + glob + ", was: " + message);
            }
        }
    }

    // UC-WPV-4
    @Test
    void jonWritesRootRelativeSettingsToo() {
        // R8: rootless input is the same area as the qualified one — a root is ensured before matching.
        for (var allowed : List.of("docs/modell.yml",
                ".peon/commands/build.yml",
                ".agents/skills/build/SKILL.md",
                ".github/workflows/ci.yml")) {
            assertDoesNotThrow(() -> docs.validate(allowed), allowed + " must be writable (R8)");
        }
        // rootless must not become a blanket yes: these stay outside the scope
        for (var denied : List.of("build.properties", ".github/deploy.sh", "src/main/java/Foo.java")) {
            var ex = assertThrows(IllegalArgumentException.class, () -> docs.validate(denied),
                    denied + " must stay denied (R8)");
            assertTrue(ex.getMessage().contains("Write denied"), denied);
        }
    }

    @Test
    void allowAll_allows_everything() {
        assertDoesNotThrow(() -> WriteValidator.ALLOW_ALL.validate("anything/at/all.bin"));
    }
}
