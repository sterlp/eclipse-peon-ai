package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FileUtilsTest {

    @TempDir
    Path tempDir;

    // UC-RT-4
    @ParameterizedTest
    @CsvSource({"908390, 887.1 KB", "0, 0 KB", "10485760, 10240 KB"})
    void sizeLabelUsesKilobytes(long bytes, String expected) {
        assertThat(FileUtils.sizeLabel(bytes)).isEqualTo(expected);
    }

    // UC-RT-4
    @Test
    void sizeSuffixOmitsUnreadableSize() throws IOException {
        Path file = tempDir.resolve("size.txt");
        Files.write(file, new byte[2048]);
        assertThat(FileUtils.sizeSuffix(file)).isEqualTo(" (2 KB)");
        Files.delete(file);
        assertThat(FileUtils.sizeSuffix(file)).isEmpty();
    }
    
    @ParameterizedTest
    @CsvSource({
        "\\foo\\bar    , /foo/bar",
        "**/foo        , **/foo"
    })
    void test_normalizePath(String value, String expected) {
        assertThat(FileUtils.normalizePath(value)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({
        "docs/../../x           , ../x",
        "a/b/../c               , a/c",
        "./x                    , x",
        "/abs/docs/../x.md      , /abs/x.md",
        "a/docs/../../secret.txt, secret.txt",
        "a/docs/..\\..\\secret.txt, secret.txt"
    })
    void test_normalizeSegments(String value, String expected) {
        assertThat(FileUtils.normalizeSegments(value)).isEqualTo(expected);
    }

    /** Bug 3: second write must fully replace the file content, not leave stale bytes. */
    @Test
    void writeString_overwritesShorterContent() throws IOException {
        Path file = tempDir.resolve("test.txt");
        FileUtils.writeString(file, "long original content");
        FileUtils.writeString(file, "short");
        assertEquals("short", Files.readString(file));
    }

    @Test
    void writeString_createsNewFile() throws IOException {
        Path file = tempDir.resolve("new.txt");
        FileUtils.writeString(file, "hello");
        assertEquals("hello", Files.readString(file));
    }

    @Test
    void applyEdit_lfFileWithLfOldString() {
        var result = FileUtils.applyEdit("test.txt", "one\ntwo\nthree", "two\nthree", "2\n3");

        assertEquals("one\n2\n3", result.content());
        assertThat(result.count()).isEqualTo(1);
    }

    @Test
    void applyEdit_crlfFileWithCrlfOldString() {
        var result = FileUtils.applyEdit("test.txt", "one\r\ntwo\r\nthree", "two\r\nthree", "2\r\n3");

        assertEquals("one\r\n2\r\n3", result.content());
        assertThat(result.count()).isEqualTo(1);
    }

    @Test
    void applyEdit_crlfFileWithCrlfOldStringNormalizesLfNewString() {
        var result = FileUtils.applyEdit("test.txt", "one\r\ntwo\r\nthree", "two\r\nthree", "2\n3");

        assertEquals("one\r\n2\r\n3", result.content());
        assertThat(result.count()).isEqualTo(1);
    }

    @Test
    void applyEdit_crlfFileWithLfOldStringKeepsCrlf() {
        var result = FileUtils.applyEdit("test.txt", "one\r\ntwo\r\nthree", "two\nthree", "2\n3");

        assertEquals("one\r\n2\r\n3", result.content());
        assertThat(result.count()).isEqualTo(1);
    }

    @Test
    void applyEdit_lfFileWithCrlfOldStringKeepsLf() {
        var result = FileUtils.applyEdit("test.txt", "one\ntwo\nthree", "two\r\nthree", "2\r\n3");

        assertEquals("one\n2\n3", result.content());
        assertThat(result.count()).isEqualTo(1);
    }

    @Test
    void applyEdit_replacesMultipleOccurrences() {
        // GIVEN
        String content = "one\r\ntwo\r\none\r\ntwo";
        // WHEN
        var result = FileUtils.applyEdit("test.txt", content, "one\ntwo", "1\n2");
        // THEN
        assertThat(result.content()).isEqualTo("1\r\n2\r\n1\r\n2");
        assertThat(result.count()).isEqualTo(2);
    }

    @Test
    void applyEdit_deleteReportsCount() {
        // GIVEN
        String content = "gone\nkeep\ngone\n";
        // WHEN
        var result = FileUtils.applyEdit("test.txt", content, "gone\n", "");
        // THEN
        assertThat(result.content()).isEqualTo("keep\n");
        assertThat(result.count()).isEqualTo(2);
    }

    @Test
    void applyEdit_missingOldStringStillFails() {
        // WHEN
        var error = assertThrows(IllegalArgumentException.class, () ->
                FileUtils.applyEdit("test.txt", "one\r\ntwo\r\nthree", "two\nmissing", "2\n3"));
        // THEN
        assertThat(error.getMessage()).contains("test.txt");
    }

    // --- Edit-Guard (org.sterl.llmpeon.core/docs/disk-file-write-tool.md): oldString is a required anchor, min 3 non-whitespace chars ---

    @Test
    void applyEdit_nullOldStringRejects() {
        // GIVEN any content WHEN oldString is null THEN IAE naming the requirement — no silent ""-replace
        var error = assertThrows(IllegalArgumentException.class, () ->
                FileUtils.applyEdit("test.txt", "one\ntwo\nthree", null, "x"));
        assertThat(error.getMessage()).contains("oldString is required, min 3 non-whitespace chars");
    }

    @Test
    void applyEdit_blankOldStringRejects() {
        // GIVEN a blank oldString WHEN the edit runs THEN the same IAE
        var error = assertThrows(IllegalArgumentException.class, () ->
                FileUtils.applyEdit("test.txt", "one\ntwo\nthree", "  ", "x"));
        assertThat(error.getMessage()).contains("oldString is required, min 3 non-whitespace chars");
    }

    @Test
    void applyEdit_twoCharOldStringRejects() {
        // GIVEN a 2-char anchor (micro edit) WHEN the edit runs THEN the same IAE — escape: replaceLines/insertLines/writeFile
        var error = assertThrows(IllegalArgumentException.class, () ->
                FileUtils.applyEdit("test.txt", "one\n}}\nthree", "}}", "x"));
        assertThat(error.getMessage()).contains("oldString is required, min 3 non-whitespace chars");
    }

    @Test
    void applyEdit_paddedOneCharOldStringRejects() {
        // GIVEN 4 raw chars but 1 after trim WHEN the edit runs THEN IAE — the guard counts trimmed length
        var error = assertThrows(IllegalArgumentException.class, () ->
                FileUtils.applyEdit("test.txt", "one\n x \nthree", " x ", "y"));
        assertThat(error.getMessage()).contains("oldString is required, min 3 non-whitespace chars");
    }

    @Test
    void applyEdit_threeCharOldStringApplies() {
        // GIVEN exactly 3 non-whitespace chars (the threshold) WHEN the edit runs THEN Replace-All + count as usual
        var result = FileUtils.applyEdit("test.txt", "abc mid abc", "abc", "xyz");
        assertThat(result.content()).isEqualTo("xyz mid xyz");
        assertThat(result.count()).isEqualTo(2);
    }

    // --- deleteRecursively (org.sterl.llmpeon.core/docs/shared-capabilities.md R-SH-2) ---

    // UC-SH-1
    @Test
    void deleteRecursivelyDeletesNestedTreeAndReportsNothing() throws IOException {
        // GIVEN
        Path root = tempDir.resolve("tree");
        Path deep = root.resolve("a").resolve("b").resolve("c");
        Files.createDirectories(deep);
        Files.writeString(deep.resolve("leaf.txt"), "leaf");
        Files.writeString(root.resolve("top.txt"), "top");
        // WHEN
        var remaining = FileUtils.deleteRecursively(root);
        // THEN
        assertThat(remaining).isEmpty();
        assertThat(Files.exists(root)).isFalse();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyReportsTheUndeletableEntry() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a delete");
        Path dir = tempDir.resolve("d");
        Path lockedDir = dir.resolve("locked");
        Path free = dir.resolve("free.txt");
        Path locked = lockedDir.resolve("locked.txt");
        Files.createDirectories(lockedDir);
        Files.writeString(free, "free");
        Files.writeString(locked, "locked");
        readOnlyDir(lockedDir);
        try {
            // GIVEN check, not decoration: if the delete is not blocked here the assertion below
            // would hold under every mutation (e.g. a run with permissions that enforce nothing)
            try {
                Files.delete(locked);
                fail("fixture does not block the delete of " + locked + " — permissions are not enforced");
            } catch (IOException expected) {
                // the entry is really not deletable
            }
            // WHEN
            var remaining = FileUtils.deleteRecursively(dir);
            // THEN only the deepest blocker is named; dir and lockedDir stand there because of it
            assertThat(remaining).containsExactly(locked);
            assertThat(Files.exists(free)).isFalse();
        } finally {
            restore(lockedDir);
        }
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyMissingPathAndNullAreANoOp() {
        assertThat(FileUtils.deleteRecursively(null)).isEmpty();
        assertThat(FileUtils.deleteRecursively(tempDir.resolve("never-existed"))).isEmpty();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyNeverFollowsASymlink() throws IOException {
        Path root = tempDir.resolve("root");
        Path target = tempDir.resolve("ziel");
        Path targetFile = target.resolve("content.txt");
        Files.createDirectories(root);
        Files.createDirectories(target);
        Files.writeString(targetFile, "keep me");
        Path link = root.resolve("link");
        try {
            Files.createSymbolicLink(link, target);
        } catch (IOException | UnsupportedOperationException | SecurityException notSupported) {
            // no assumeNoException in the pinned junit-jupiter — mirrors DiskFileReadToolsTest:66
            Assumptions.assumeTrue(false, "Symbolic links unavailable: " + notSupported);
        }
        // WHEN
        var remaining = FileUtils.deleteRecursively(root);
        // THEN the link is deleted as a link, its target outside the tree stays untouched
        assertThat(remaining).isEmpty();
        assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isFalse();
        assertThat(Files.exists(target)).isTrue();
        assertThat(Files.exists(targetFile)).isTrue(); // named before reading it: a mutant that followed
        assertThat(Files.readString(targetFile)).isEqualTo("keep me"); // the link reports the missing file
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyHandlesSingleFileAndEmptyDir() throws IOException {
        Path file = tempDir.resolve("single.txt");
        Files.writeString(file, "x");
        assertThat(FileUtils.deleteRecursively(file)).isEmpty();
        assertThat(Files.exists(file)).isFalse();

        Path empty = Files.createDirectory(tempDir.resolve("empty"));
        assertThat(FileUtils.deleteRecursively(empty)).isEmpty();
        assertThat(Files.exists(empty)).isFalse();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyThrowsWhenTheRootCannotBeRead() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a read");
        Path root = Files.createDirectory(tempDir.resolve("unreadable-root"));
        Files.writeString(root.resolve("inside.txt"), "inside");
        unreadable(root);
        RuntimeException failure;
        try {
            assertReadingThrows(root);
            // WHEN the tree cannot be enumerated
            failure = assertThrows(RuntimeException.class, () -> FileUtils.deleteRecursively(root));
        } finally {
            restore(root);
        }
        // THEN it is thrown and never invented as a remainder, naming the root
        assertThat(failure).hasMessage("Failed to walk " + root);
        assertThat(Files.exists(root.resolve("inside.txt"))).isTrue();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyThrowsTheSameWayWhenOnlyASubdirectoryCannotBeRead() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a read");
        Path root = Files.createDirectory(tempDir.resolve("partly-readable"));
        Files.writeString(root.resolve("top.txt"), "top");
        Path sub = Files.createDirectory(root.resolve("closed"));
        Files.writeString(sub.resolve("deep.txt"), "deep");
        unreadable(sub);
        RuntimeException failure;
        try {
            assertReadingThrows(sub);
            // WHEN only a subdirectory resists: Files.walk is lazy, so the JDK raises this at toList()
            // and as UncheckedIOException - a second catch, or the named failure is bypassed
            failure = assertThrows(RuntimeException.class, () -> FileUtils.deleteRecursively(root));
        } finally {
            restore(sub);
        }
        // THEN one named failure for both directions, and nothing deleted from the readable part
        assertThat(failure).hasMessage("Failed to walk " + root);
        assertThat(Files.exists(root.resolve("top.txt"))).isTrue();
        assertThat(Files.exists(sub.resolve("deep.txt"))).isTrue();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyLeavesThePermissionsOfABlockedDirectoryAlone() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a delete");
        Path dir = tempDir.resolve("keep-permissions");
        Path lockedDir = dir.resolve("locked");
        Path locked = lockedDir.resolve("locked.txt");
        Files.createDirectories(lockedDir);
        Files.writeString(locked, "locked");
        readOnlyDir(lockedDir);
        var permissionsBefore = Files.getPosixFilePermissions(lockedDir);
        try {
            // WHEN
            var remaining = FileUtils.deleteRecursively(dir);
            // THEN the blocked entry stays the finding ...
            assertThat(remaining).containsExactly(locked);
            // ... and the directory that only stands because of it kept every bit: the read-only
            // recovery lowers a bit on the entry itself, never on a directory above it (R-SH-2)
            assertEquals(permissionsBefore, Files.getPosixFilePermissions(lockedDir),
                    "the run must not change the permissions of " + lockedDir);
        } finally {
            restore(lockedDir);
        }
    }

    /** ----------: nothing inside it can be listed, read or removed. */
    private static void unreadable(Path dir) throws IOException {
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("---------"));
    }

    /**
     * Given check, not decoration: a process that ignores the bits (a run as root) would make every
     * walk-failure assertion below hold under each mutation.
     */
    private static void assertReadingThrows(Path dir) {
        try (var listing = Files.newDirectoryStream(dir)) {
            listing.iterator().hasNext();
            fail("fixture does not block reading " + dir + " — permissions are not enforced");
        } catch (IOException expected) {
            // unreadable, exactly as the fixture needs it
        }
    }

    /** r-xr-xr-x: still listable, but nothing inside it can be removed. */
    private static void readOnlyDir(Path dir) throws IOException {
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("r-xr-xr-x"));
    }

    /** Otherwise JUnit's own cleanup of the temp dir would fail on the blocked directory. */
    private static void restore(Path dir) throws IOException {
        Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwxr-xr-x"));
    }

}
