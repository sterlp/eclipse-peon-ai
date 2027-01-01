package org.sterl.llmpeon.shared;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;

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

    /**
     * Characterization of what {@code resolve} answers before its existence test is removed: an absolute
     * argument comes back normalized whether it exists or not — resolving a base against an absolute path
     * yields that path, so the branch could never answer differently. Green before and after the branch
     * goes; it is the proof that the branch carried nothing
     * (org.sterl.llmpeon.core/docs/shared-capabilities.md, list row "Relativen Pfad auflösen").
     */
    @Test
    void resolveHandlesAbsoluteAndRelative() throws IOException {
        Path base = Files.createDirectories(tempDir.resolve("projekt"));
        Path existing = Files.createFile(base.resolve("a.txt"));
        Path missing = base.resolve("sub/b.txt");

        assertEquals(existing, FileUtils.resolve(base, existing.toString()));
        assertEquals(missing, FileUtils.resolve(base, missing.toString()));
        assertEquals(base.resolve("x.txt"), FileUtils.resolve(base, "x.txt"));
        assertEquals(base.resolve("other"), FileUtils.resolve(base, "sub/../other"));
    }

    /**
     * The floor of R-SH-4, proven against the decision itself and never through a tool: a root contains
     * every base, so it has to be named as a root even where "cannot delete base" would also hold.
     */
    // UC-SH-3
    @Test
    void deleteRefusalRejectsThePlatformRoot() {
        Path base = tempDir.resolve("projekt");
        Path root = tempDir.getRoot(); // the root of this store, whichever platform runs the test

        assertThat(FileUtils.deleteRefusal(root, base)).contains("delete root not allowed");
        // order is the statement: with the root as base, the root is still the reason
        assertThat(FileUtils.deleteRefusal(root, root)).contains("delete root not allowed");
    }

    /** Everything outside the base is allowed on purpose (R-SH-4) - a neighbour is a decision, not an accident. */
    // UC-SH-3
    @Test
    void deleteRefusalAllowsNeighbourOutsideBase() {
        Path base = tempDir.resolve("projekt");

        assertThat(FileUtils.deleteRefusal(base.resolve("unterordner"), base)).isEmpty();
        assertThat(FileUtils.deleteRefusal(tempDir.resolve("bar"), base)).isEmpty();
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
        var run = FileUtils.deleteRecursively(root);
        // THEN every entry the walk listed is gone - the only run that may be read as "deleted"
        assertThat(run.fullyDeleted()).isTrue();
        assertThat(run.deleted()).isEqualTo(6);
        assertThat(run.found()).isEqualTo(6);
        assertThat(Files.exists(root)).isFalse();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyNamesBlockerAndCounts() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a delete");
        assertChildDeleteIsBlocked();
        // GIVEN the UC-SH-1 tree: two subfolders with a file each, under a root that refuses to lose an entry
        Path root = Files.createDirectories(tempDir.resolve("root"));
        Files.createDirectories(root.resolve("a"));
        Files.createDirectories(root.resolve("b"));
        Files.writeString(root.resolve("a/f.txt"), "fa");
        Files.writeString(root.resolve("b/f.txt"), "fb");
        readOnlyDir(root);
        try {
            // WHEN
            var run = FileUtils.deleteRecursively(root);
            // THEN the run stopped at the first entry that stayed and says what it cost
            assertThat(run.blocked()).isEqualTo(root.resolve("a"));
            assertThat(run.cause()).isNotNull();
            assertThat(run.deleted()).isEqualTo(2);
            assertThat(run.found()).isEqualTo(5);
            // both leaves went first: deepest entry before any directory, not one subtree after the other
            assertThat(Files.exists(root.resolve("a/f.txt"))).isFalse();
            assertThat(Files.exists(root.resolve("b/f.txt"))).isFalse();
        } finally {
            restore(root);
        }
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
            // GIVEN check, not decoration: if the delete is not blocked here the assertions below
            // would hold under every mutation (e.g. a run with permissions that enforce nothing)
            try {
                Files.delete(locked);
                fail("fixture does not block the delete of " + locked + " — permissions are not enforced");
            } catch (IOException expected) {
                // the entry is really not deletable
            }
            // WHEN
            var run = FileUtils.deleteRecursively(dir);
            // THEN the blocker is named with its reason and the counts of the run
            assertThat(run.blocked()).isEqualTo(locked);
            assertThat(run.cause()).isNotNull();
            assertThat(run.deleted()).isZero();
            assertThat(run.found()).isEqualTo(4);
            // the run ends at the blocker instead of clearing what it can: the sibling it never reached
            // stays - abort, not best effort (R-SH-2)
            assertThat(Files.exists(free)).isTrue();
        } finally {
            restore(lockedDir);
        }
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyMissingPathAndNullAreANoOp() {
        // GIVEN a path the caller cannot know ever existed WHEN deleting THEN nothing happened, nothing failed
        assertNoOp(FileUtils.deleteRecursively(null));
        assertNoOp(FileUtils.deleteRecursively(tempDir.resolve("never-existed")));
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyCountsAVanishedEntryAsDeleted() throws IOException {
        // GIVEN the entry-delete seam plays a process that was faster on one entry - a second actor under
        // the real walk cannot be produced legally in one test (docs/architecture.md, "Testbarkeit")
        Path root = Files.createDirectories(tempDir.resolve("vanishing"));
        Path vanished = root.resolve("gone.txt");
        Files.writeString(vanished, "x");
        var attempted = new ArrayList<Path>();
        // WHEN
        var run = FileUtils.deleteRecursively(root, entry -> {
            attempted.add(entry);
            return entry.equals(vanished) ? new NoSuchFileException(entry.toString()) : null;
        });
        // THEN the vanished entry counts as deleted and the run does not stop there
        assertThat(run.blocked()).isNull();
        assertThat(run.fullyDeleted()).isTrue();
        assertThat(run.deleted()).isEqualTo(2);
        assertThat(run.found()).isEqualTo(2);
        assertThat(attempted).containsExactly(vanished, root); // deepest first, and no abort after it
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyStopsAtTheFirstUndeletableEntry() throws IOException {
        // GIVEN three entries where only the deepest one resists - the seam names the failure, the real
        // walk, order and abort stay the subject. On disk this cannot be told apart: under a locked parent
        // every sibling fails too, so "stopped" and "kept going" would leave the same tree.
        Path root = Files.createDirectories(tempDir.resolve("stopping"));
        Path sub = root.resolve("sub");
        Files.createDirectories(sub);
        Files.writeString(sub.resolve("stuck.txt"), "x");
        var attempted = new ArrayList<Path>();
        // WHEN
        var run = FileUtils.deleteRecursively(root, entry -> {
            attempted.add(entry);
            return entry.getFileName().toString().equals("stuck.txt")
                    ? new AccessDeniedException(entry.toString())
                    : null;
        });
        // THEN that entry is the blocker, nothing after it was deleted, and the run never asked for the
        // next entry - the abort itself, which a locked parent on disk cannot show
        assertThat(run.blocked()).isEqualTo(sub.resolve("stuck.txt"));
        assertThat(run.cause()).isInstanceOf(AccessDeniedException.class);
        assertThat(run.deleted()).isZero();
        assertThat(run.found()).isEqualTo(3);
        assertThat(attempted).containsExactly(sub.resolve("stuck.txt"));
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
        var run = FileUtils.deleteRecursively(root);
        // THEN the link is deleted as a link, its target outside the tree stays untouched
        assertThat(run.fullyDeleted()).isTrue();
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
        var fileRun = FileUtils.deleteRecursively(file);
        assertThat(fileRun.deleted()).isEqualTo(1);
        assertThat(fileRun.found()).isEqualTo(1);
        assertThat(Files.exists(file)).isFalse();

        Path empty = Files.createDirectory(tempDir.resolve("empty"));
        var dirRun = FileUtils.deleteRecursively(empty);
        assertThat(dirRun.deleted()).isEqualTo(1);
        assertThat(dirRun.found()).isEqualTo(1);
        assertThat(Files.exists(empty)).isFalse();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyReportsAnUnreadableRootWithoutClaimingACount() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a read");
        Path root = Files.createDirectory(tempDir.resolve("unreadable-root"));
        Files.writeString(root.resolve("inside.txt"), "inside");
        unreadable(root);
        DeleteResult run;
        try {
            assertReadingThrows(root);
            // WHEN the tree cannot be enumerated
            run = FileUtils.deleteRecursively(root);
        } finally {
            restore(root);
        }
        // THEN the cause is named and no total is claimed - what was not listed is not counted (R-SH-2)
        assertThat(run.cause()).isNotNull();
        assertThat(run.enumerated()).isFalse();
        assertThat(run.found()).isNull();
        assertThat(run.deleted()).isZero();
        assertThat(run.blocked()).isNull();
        assertThat(Files.exists(root.resolve("inside.txt"))).isTrue();
    }

    // UC-SH-1
    @Test
    void deleteRecursivelyReportsAnUnreadableSubdirectoryTheSameWay() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a read");
        Path root = Files.createDirectory(tempDir.resolve("partly-readable"));
        Files.writeString(root.resolve("top.txt"), "top");
        Path sub = Files.createDirectory(root.resolve("closed"));
        Files.writeString(sub.resolve("deep.txt"), "deep");
        unreadable(sub);
        DeleteResult run;
        try {
            assertReadingThrows(sub);
            // WHEN only a subdirectory resists: Files.walk is lazy, so the JDK raises this at toList()
            // and as UncheckedIOException - a second catch, or the cause is reported raw and unlabelled
            run = FileUtils.deleteRecursively(root);
        } finally {
            restore(sub);
        }
        // THEN one cause for both directions, no count, and nothing deleted from the readable part
        assertThat(run.cause()).isNotNull().isNotInstanceOf(UncheckedIOException.class);
        assertThat(run.enumerated()).isFalse();
        assertThat(run.deleted()).isZero();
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
            var run = FileUtils.deleteRecursively(dir);
            // THEN the blocked entry stays the named finding, nothing deleted before it ...
            assertThat(run.blocked()).isEqualTo(locked);
            assertThat(run.deleted()).isZero();
            // ... and the directory that only stands because of it kept every bit: the read-only
            // recovery lowers a bit on the entry itself, never on a directory above it (R-SH-2)
            assertEquals(permissionsBefore, Files.getPosixFilePermissions(lockedDir),
                    "the run must not change the permissions of " + lockedDir);
        } finally {
            restore(lockedDir);
        }
    }

    /** The no-op answer of the capability: nothing deleted, nothing found, nothing failed (R-SH-2). */
    private static void assertNoOp(DeleteResult run) {
        assertThat(run.deleted()).isZero();
        assertThat(run.found()).isZero();
        assertThat(run.blocked()).isNull();
        assertThat(run.cause()).isNull();
    }

    /**
     * Given check, not decoration: this store has to refuse removing an entry of a r-x directory, otherwise
     * a blocked delete says nothing. Proven on a throwaway tree, so the delete fixture below stays exactly
     * the UC-SH-1 shape and its counts stay what the doc names.
     */
    private void assertChildDeleteIsBlocked() throws IOException {
        Path probe = Files.createDirectories(tempDir.resolve("enforce-check"));
        Path child = probe.resolve("child.txt");
        Files.writeString(child, "x");
        readOnlyDir(probe);
        IOException blocked = null;
        try {
            Files.delete(child);
        } catch (IOException expected) {
            blocked = expected;
        } finally {
            restore(probe);
        }
        Assumptions.assumeTrue(blocked != null,
                "deleting inside " + probe + " is not blocked here — permissions enforce nothing");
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
