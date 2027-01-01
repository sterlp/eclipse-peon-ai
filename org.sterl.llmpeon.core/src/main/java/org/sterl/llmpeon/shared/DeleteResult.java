package org.sterl.llmpeon.shared;

import java.io.IOException;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;

/**
 * What one {@link FileUtils#deleteRecursively(Path)} run did — the contract is
 * {@code org.sterl.llmpeon.core/docs/shared-capabilities.md} R-SH-2. The run only holds the facts; every
 * consumer words its own report from them, so no count is claimed that was not counted.
 *
 * @param deleted entries removed before the run ended
 * @param found   entries the walk enumerated, {@code null} when the walk itself failed — what was never
 *            listed is not counted
 * @param blocked first entry that could not be deleted, {@code null} when the run went through
 * @param cause   why that entry stayed, or why the walk failed; {@code null} when nothing failed
 */
public record DeleteResult(int deleted, @Nullable Integer found, @Nullable Path blocked,
        @Nullable IOException cause) {

    static DeleteResult noOp() {
        return new DeleteResult(0, 0, null, null);
    }

    static DeleteResult complete(int deleted, int found) {
        return new DeleteResult(deleted, found, null, null);
    }

    static DeleteResult blocked(int deleted, int found, Path at, IOException cause) {
        return new DeleteResult(deleted, found, at, cause);
    }

    /** Nothing could be enumerated, so nothing is counted: {@link #found()} stays {@code null}. */
    static DeleteResult walkFailed(IOException cause) {
        return new DeleteResult(0, null, null, cause);
    }

    /** Every enumerated entry is gone — the only state that may say "deleted". */
    public boolean fullyDeleted() {
        return blocked == null && cause == null;
    }

    /** The walk made it through the tree, so {@link #found()} is a count and not a claim. */
    public boolean enumerated() {
        return found != null;
    }

    /**
     * The failure as one line: its class, plus its message where the message says more than the path. The
     * class belongs there because the JDK's {@code AccessDeniedException} carries the path alone (measured
     * 01.01. on macOS) — without it a blocked delete would report nothing but the path it already reports.
     */
    public @Nullable String reasonLabel() {
        if (cause == null) return null;
        String name = cause.getClass().getSimpleName();
        String message = cause.getMessage();
        if (message == null || message.isBlank() || message.equals(String.valueOf(blocked))) {
            return name;
        }
        return name + ": " + message;
    }
}
