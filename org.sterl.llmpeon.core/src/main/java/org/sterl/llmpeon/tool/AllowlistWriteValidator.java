package org.sterl.llmpeon.tool;

import java.util.List;

import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.RegexUtils;

/**
 * A {@link WriteValidator} that allows a write only when the <b>normalized</b> path matches one of a
 * set of globs (OR). Normalization resolves {@code .}/{@code ..} segments so path traversal cannot
 * bypass the allowlist. Globs are translated to regex and compiled once + cached in {@link RegexUtils}.
 */
public class AllowlistWriteValidator implements WriteValidator {

    private final List<String> globs;

    public AllowlistWriteValidator(String... globs) {
        this.globs = List.of(globs);
    }

    @Override
    public void validate(String path) {
        if (path == null) throw new IllegalArgumentException("path must not be null");
        String normalized = FileUtils.normalizeSegments(path);
        // R8: the globs are written root-anchored, so a rootless model input needs a root first —
        // otherwise docs/modell.yml never matches */docs/* (write-path-validator.md R8).
        if (!normalized.startsWith("/")) normalized = "/" + normalized;
        for (String glob : globs) {
            if (RegexUtils.globToPattern(glob).matcher(normalized).matches()) return;
        }
        throw new IllegalArgumentException(
                "Write denied: '" + path + "' is outside this agent's allowed paths " + globs
                + ". You may only write to " + globs + ".");
    }

    /** The pattern list as given — the measure the prompt text is checked against (R6 drift test). */
    public List<String> globs() {
        return globs;
    }

    /**
     * R6 (org.sterl.llmpeon.core/docs/write-path-validator.md): whoever enforces the scope also words
     * it. The text has to name every area of {@link #globs()} — the drift test in
     * {@code WriteValidatorPathScopePromptTest} holds both sides together.
     */
    @Override
    public String pathScopePrompt() {
        return WriteValidator.JON_PATH_SCOPE_PROMPT;
    }
}
