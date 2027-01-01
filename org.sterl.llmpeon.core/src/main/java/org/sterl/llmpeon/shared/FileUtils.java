package org.sterl.llmpeon.shared;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.jspecify.annotations.Nullable;

import lombok.extern.slf4j.Slf4j;

@Slf4j
public class FileUtils {
    
    /**
     * Normalize given path to an OS neutral path using <code>/</code> for path separations, like Eclipse.
     */
    public static String normalizePath(String value) {
        if (value == null || value.length() == 0) return value;
        return value.replace('\\', '/');
    }

    /**
     * Resolves {@code .} and {@code ..} segments in a path string, without touching the file system.
     * Accepts both {@code /} and {@code \} separators (converted to {@code /} first, unlike
     * {@link java.nio.file.Path#normalize()} which is platform-dependent).
     * A leading {@code /} is kept; a {@code ..} beyond the root is kept (POSIX-style).
     */
    public static String normalizeSegments(String path) {
        if (path == null || path.isEmpty()) return path;
        path = normalizePath(path);
        boolean absolute = path.startsWith("/");
        var stack = new ArrayDeque<String>();
        for (String seg : path.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) {
                if (stack.isEmpty()) stack.addLast("..");
                else stack.removeLast();
            } else {
                stack.addLast(seg);
            }
        }
        String joined = String.join("/", stack);
        return absolute ? "/" + joined : joined;
    }
    
    public static String sizeLabel(long bytes) {
        return BigDecimal.valueOf(Math.round(bytes / 1024.0 * 10), 1)
                .stripTrailingZeros().toPlainString() + " KB";
    }

    public static String sizeSuffix(Path path) {
        try {
            return " (" + sizeLabel(Files.size(path)) + ")";
        } catch (IOException ignored) {
            return "";
        }
    }

    public static String makeReltive(String value) {
        value = normalizePath(value);
        value = value.replace("../", ""); // /../ -> / 
        if (value.startsWith("/")) value = value.substring(1);
        return value;
    }
    
    public static Path toPath(String value) {
        if (value == null) return null;
        return Path.of(value).normalize();
    }

    public static String readString(Path filePath) {
        try {
            return Files.readString(filePath);
        } catch (IOException e) {
            throw new RuntimeException("Failed to read " + filePath, e);
        }
    }
    
    public static Optional<Path> findFirst(Path folder, String name) {
        if (name == null) return Optional.empty();
        try {
            return Files.walk(folder)
                .filter(p -> p.toString().toLowerCase().contains(name.toLowerCase()))
                .findFirst();
        } catch (IOException e) {
            throw new RuntimeException("Failed to walk " + folder);
        }
    }

    /**
     * Resolves {@code path} against {@code base}: if {@code path} is absolute it is
     * returned normalized; otherwise it is resolved relative to {@code base}.
     * Returns {@code null} when {@code path} is {@code null}.
     */
    public static Path resolve(Path base, String path) {
        if (path == null) return null;
        Path p = Path.of(path);
        if (p.isAbsolute()) return p.normalize();
        return base.resolve(p).normalize();
    }

    /**
     * Why a delete of {@code resolved} is refused before its first step, empty when it may run: a file
     * system root, or the tool's {@code base} itself and every ancestor containing it. Pure path decision,
     * no I/O — so no state of the tree can bring the answer about or take it away. Everything outside the
     * base is allowed on purpose: the disk tools reach further than the workspace and a call at a neighbour
     * is a decision, not an accident. {@code .} and {@code ..} are resolved by the caller before this is
     * asked, never passed on. Root is checked first because a root contains every base and must be named as
     * a root, and it compares the root part of the path and not its text — {@code c:} without a slash is no
     * root, {@code c:\} and {@code d:\} are.
     * Contract: {@code org.sterl.llmpeon.core/docs/shared-capabilities.md} R-SH-4.
     */
    public static Optional<String> deleteRefusal(Path resolved, Path base) {
        if (resolved.equals(resolved.getRoot())) return Optional.of("delete root not allowed");
        if (base.startsWith(resolved)) return Optional.of("cannot delete base");
        return Optional.empty();
    }

    /**
     * Whether {@code resolved} tells the model something its own {@code request} did not say: a relative
     * request always does, an absolute one only where the base or the normalization moved it. Paths are
     * compared, never their text. Contract:
     * {@code org.sterl.llmpeon.core/docs/disk-file-write-tool.md}, „Erfolgsmeldung: der Pfad nur, wo er
     * abweicht" (E5).
     */
    public static boolean deviatesFromRequest(String request, Path resolved) {
        Path asked = Path.of(request);
        return !asked.isAbsolute() || !asked.normalize().equals(resolved);
    }

    /**
     * Copies {@code source} to {@code target} byte-for-byte, creating missing parent
     * directories (like a rename). The original is kept. No overwrite: fails when the
     * target already exists.
     *
     * @throws IllegalArgumentException when the source is missing, is a directory, or the target exists
     */
    public static void copy(Path source, Path target) {
        if (source == null || !Files.exists(source)) {
            throw new IllegalArgumentException("Not found: " + source);
        }
        if (Files.isDirectory(source)) {
            throw new IllegalArgumentException("Not a file: " + source);
        }
        if (Files.exists(target)) {
            throw new IllegalArgumentException("Target already exists: " + target);
        }
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            Files.copy(source, target);
        } catch (IOException e) {
            throw new RuntimeException("Failed to copy " + source + " -> " + target, e);
        }
    }

    /**
     * Replaces <b>all</b> occurrences of {@code oldStr} with {@code newStr} inside {@code content}.
     * Returns the new content together with the number of replaced occurrences.
     * Edit-Guard: {@code oldStr} is the mandatory anchor — null or fewer than 3 non-whitespace
     * characters is rejected (micro edits belong to replaceLines/insertLines/writeFile).
     * Throws {@link IllegalArgumentException} if the strings are identical or nothing matches.
     */
    public static EditResult applyEdit(String filePath, String content, String oldStr, String newStr) {
        if (oldStr == null || oldStr.trim().length() < 3) {
            throw new IllegalArgumentException(
                    "oldString is required, min 3 non-whitespace chars — use replaceLines/insertLines/writeFile for micro edits");
        }
        if (oldStr.equals(newStr)) throw new IllegalArgumentException("Old and new string is the same.");

        String fileLineEnding = dominantLineEnding(content);
        var oldE = dominantLineEnding(oldStr);
        if (oldE != fileLineEnding) {
            oldStr = oldStr.replace(oldE, fileLineEnding);
            log.warn("Bad file endings by LLM for old string in {} -- expected {} but got {}", filePath, ending(fileLineEnding), ending(oldE));
        }
        var newE = dominantLineEnding(newStr);
        if (newE != fileLineEnding) {
            newStr = newStr.replace(newE, fileLineEnding);
            log.warn("Bad file endings by LLM for new string in {} -- expected {} but got {}", filePath, ending(fileLineEnding), ending(newE));
        }

        if (content.contains(oldStr)) {
            return new EditResult(content.replace(oldStr, newStr), countOccurrences(content, oldStr));
        } else {
            throw new IllegalArgumentException(
                    "Bad replace in file: " + filePath + " oldStr: " + fileLineEnding
                            + oldStr + fileLineEnding + fileLineEnding
                            + "=> not found! Please check your replace. Current content of the file:" + fileLineEnding
                            + content);
        }
    }

    /** Result of {@link #applyEdit}: the new content and how many occurrences were replaced. */
    public record EditResult(String content, int count) {}

    /** 
     * Non-overlapping occurrences of {@code needle} in {@code content} (0 for an empty needle).
     * @param what to search for
     * @throws IllegalArgumentException if content is empty
     */
    private static int countOccurrences(String content, String needle) {
        if (needle == null || needle.isEmpty()) throw new IllegalArgumentException("Content is empty or null - cannot count!");
        int count = 0, idx = 0;
        while ((idx = content.indexOf(needle, idx)) >= 0) {
            count++;
            idx += needle.length();
        }
        return count;
    }

    public static String dominantLineEnding(String content) {
        int crlf = 0, lf = 0;
        for (int i = 0; i < content.length(); i++) {
            char c = content.charAt(i);
            if (c == '\r') {
                if (i + 1 < content.length() && content.charAt(i + 1) == '\n') {
                    crlf++;
                    i++;
                }
            } else if (c == '\n') {
                lf++;
            }
        }
        return crlf > lf ? "\r\n" : "\n";
    }

    public static void writeString(Path f, String content) {
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, content, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new RuntimeException("Failed to write " + f, e);
        }
    }

    /**
     * Deepest entry first, so a directory is only reached once everything below it is gone; then by path,
     * so one subtree is not worked through while the next is never attempted.
     */
    private static final Comparator<Path> DEEPEST_ENTRY_FIRST = Comparator
            .comparingInt(Path::getNameCount).reversed().thenComparing(Path::toString);

    /**
     * Deletes {@code root} and everything under it and reports the run instead of throwing: how many
     * entries were deleted, how many were found and — where the run stopped — which entry stayed and why.
     * The run ends at the first entry that cannot be deleted: a named blocker is something the caller can
     * fix and call again, a list of blockers is not.
     * <p>
     * Everything is enumerated before the first delete, so the found count is complete even for an aborted
     * run and the walk handle is closed while deleting. An entry that vanished during the run counts as
     * deleted — the caller wants the tree gone, and whoever was faster is not an error. A file that only
     * resists its own read-only bit gets one retry after that bit is lowered, on the entry itself and
     * never on a directory above it. Symbolic links are deleted as links, never followed: a link belongs to
     * the tree it stands in, following it would delete files outside it, and a link back into it would loop
     * the run. {@code null} and a path that is not there are a no-op — the caller often cannot know whether
     * the directory ever existed. A walk that cannot be read yields the cause and no found count.
     * <p>
     * Never throws, so no caller has to be written around a failure. Contract:
     * {@code org.sterl.llmpeon.core/docs/shared-capabilities.md} R-SH-2.
     */
    public static DeleteResult deleteRecursively(@Nullable Path root) {
        return deleteRecursively(root, FileUtils::deleteEntry);
    }

    /**
     * Seam for the delete of a single entry, so a test can play a process that was faster on one entry
     * ({@code docs/architecture.md}, „Testbarkeit — Nähte für echte Abhängigkeiten"): only the effect comes
     * from outside — the enumeration, the order and the abort stay real. {@code delete} answers
     * {@code null} for a deleted entry, the failure that stopped it otherwise, and it stands for the whole
     * step of {@link #deleteEntry}: a cause played here must not be healed afterwards by the real file
     * system, or the same test answers differently per platform. Package-private on purpose: production has
     * one path through the capability.
     */
    static DeleteResult deleteRecursively(@Nullable Path root, EntryDelete delete) {
        // NOFOLLOW_LINKS: a symbolic link belongs to the tree it sits in, not to the one it points at
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return DeleteResult.noOp();
        List<Path> entries;
        try (var walk = Files.walk(root)) {
            entries = walk.sorted(DEEPEST_ENTRY_FIRST).toList();
        } catch (UncheckedIOException unreadableSubdirectory) {
            // Files.walk is lazy: an unreadable SUBdirectory only surfaces at toList(), and then as
            // UncheckedIOException - both have to end in the same named cause, not one of them raw
            return DeleteResult.walkFailed(unreadableSubdirectory.getCause());
        } catch (IOException cannotWalk) {
            return DeleteResult.walkFailed(cannotWalk);
        }
        int deleted = 0;
        for (var entry : entries) {
            var failure = delete.apply(entry);
            if (failure == null || failure instanceof NoSuchFileException) {
                deleted++; // one that vanished during the run is gone, which is all the caller wanted
                continue;
            }
            return DeleteResult.blocked(deleted, entries.size(), entry, failure);
        }
        return DeleteResult.complete(deleted, entries.size());
    }

    /**
     * Production's delete of one entry: plain delete, then one more attempt with the entry's own read-only
     * bit lowered. The retry belongs to this step and not to the loop above — it reaches into the real file
     * system, so it may never run over a cause a test answered through the seam.
     */
    private static @Nullable IOException deleteEntry(Path entry) {
        var failure = deleteOne(entry);
        if (failure == null || failure instanceof NoSuchFileException) return failure;
        return retryWithoutReadOnlyBit(entry, failure);
    }

    /**
     * The delete of one entry: what {@link #deleteEntry} does in production, and what
     * {@link #deleteRecursively(Path, EntryDelete)} takes from a test instead.
     */
    @FunctionalInterface
    interface EntryDelete {
        /** {@code null} when the entry is gone, the reason it is not otherwise. */
        @Nullable IOException apply(Path entry);
    }

    /**
     * One more attempt after lowering the entry's own read-only bit — where that bit exists, and on a
     * non-directory only: a directory that stays merely because something below it is blocked must never
     * have its permissions touched (R-SH-2). Answers {@code null} when the entry came away; otherwise the
     * failure that stands after the last attempt, the later one, because it describes the entry as it is
     * now with the bit already lowered.
     */
    private static @Nullable IOException retryWithoutReadOnlyBit(Path entry, IOException failure) {
        if (Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) return failure;
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("dos")) return failure;
        try {
            Files.setAttribute(entry, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException noReadOnlyBit) {
            return failure; // this store has no read-only bit to lower - the entry stays as it is
        }
        return deleteOne(entry);
    }

    /** {@link Files#delete(Path)} as an answer instead of an exception: {@code null} when it is gone. */
    private static @Nullable IOException deleteOne(Path entry) {
        try {
            Files.delete(entry); // not deleteIfExists: an entry gone during the walk has to be seen
            return null;
        } catch (IOException failure) {
            return failure;
        }
    }

    
    private static String ending(String v) {
        if (v == "\n") return "'n'";
        if (v == "\r\n") return "'rn'";
        return "<unknown " + v + ">";
    }
}
