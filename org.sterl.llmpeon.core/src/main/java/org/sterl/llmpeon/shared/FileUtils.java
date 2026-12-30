package org.sterl.llmpeon.shared;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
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
        if (Files.exists(p) && p.isAbsolute()) return p.normalize();
        return base.resolve(p).normalize();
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
     * Deletes {@code root} and everything under it, best effort over the whole walk, and names what
     * blocked the run: the entries that could not be deleted — an empty list means everything is gone.
     * Ancestors of a reported entry are never reported again, they only stand there because of it;
     * that is what makes "empty" really mean "everything gone".
     *
     * <p>Never passes {@code FileVisitOption.FOLLOW_LINKS}: a symbolic link is deleted as a link.
     * Following it would delete files outside the named tree, and a link back into that tree would
     * turn the walk into a loop. The walk handle is always closed — the entries are collected before
     * the first delete, so deleting never races its own walk. An I/O failure of the walk itself is
     * thrown: the tree could not be enumerated, so nothing is claimed about its remainder.
     *
     * <p>{@code null} and a missing path are a no-op — the caller often cannot know whether the
     * directory ever existed. On a store with a read-only bit, that bit is lowered once on the blocked
     * entry and the delete retried once; the permissions of a parent directory are never touched.
     * Never logs: the caller decides how a remainder is reported.
     * See {@code org.sterl.llmpeon.core/docs/shared-capabilities.md} R-SH-2.
     */
    public static List<Path> deleteRecursively(@Nullable Path root) {
        // NOFOLLOW_LINKS: a symbolic link belongs to the tree it sits in, not to the one it points at
        if (root == null || !Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return List.of();
        List<Path> entries;
        try (var walk = Files.walk(root)) {
            entries = walk.sorted(Comparator.reverseOrder()).toList(); // deepest first: children before their directory
        } catch (IOException e) {
            throw new RuntimeException("Failed to walk " + root, e);
        }
        var remaining = new ArrayList<Path>();
        for (var entry : entries) {
            if (deleteEntry(entry)) continue;
            // the deepest blocker is the finding; the directory holding it only stays because of it
            if (remaining.stream().noneMatch(kept -> kept.startsWith(entry))) remaining.add(entry);
        }
        return List.copyOf(remaining);
    }

    /** Deletes one entry, retrying once after lowering its own read-only bit — only where that bit exists. */
    private static boolean deleteEntry(Path entry) {
        if (tryDelete(entry)) return true;
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("dos")) return false;
        try {
            Files.setAttribute(entry, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException noReadOnlyBit) {
            return false; // this store has no read-only bit to lower - the entry stays as it is
        }
        return tryDelete(entry);
    }

    /** {@link Files#delete(Path)} as a yes/no answer: a blocked entry is a finding, not an exception. */
    private static boolean tryDelete(Path entry) {
        try {
            Files.delete(entry); // not deleteIfExists: an entry gone during the walk is worth reporting
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    
    private static String ending(String v) {
        if (v == "\n") return "'n'";
        if (v == "\r\n") return "'rn'";
        return "<unknown " + v + ">";
    }
}
