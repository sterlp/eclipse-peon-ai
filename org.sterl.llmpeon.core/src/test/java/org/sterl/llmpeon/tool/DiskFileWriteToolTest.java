package org.sterl.llmpeon.tool;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sterl.llmpeon.ai.AiProvider;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.model.SimpleMessage;
import org.sterl.llmpeon.tool.tools.DiskFileWriteTool;
import dev.langchain4j.agent.tool.ToolExecutionRequest;


class DiskFileWriteToolTest {

    @TempDir
    Path tempDir;

    DiskFileWriteTool tool;

    @BeforeEach
    void setUp() {
        tool = new DiskFileWriteTool(tempDir);
    }

    @Test
    void writeDiskFile_newFile() {
        tool.diskWriteFile("sub/dir/test.txt", "content");
        assertTrue(Files.exists(tempDir.resolve("sub/dir/test.txt")));
    }

    @Test
    void writeDiskFile_overwriteExisting() throws IOException {
        Files.writeString(tempDir.resolve("existing.txt"), "old");
        tool.diskWriteFile("existing.txt", "new");
        assertEquals("new", Files.readString(tempDir.resolve("existing.txt")));
    }

    @Test
    void writeDiskFile_existingFile() throws IOException {
        Files.writeString(tempDir.resolve("data.txt"), "before");
        tool.diskWriteFile("data.txt", "after");
        assertEquals("after", Files.readString(tempDir.resolve("data.txt")));
    }

    // UC-SD-1
    @Test
    void writeDiskFile_newFileFiresAFileUpdate() {
        var monitor = new CapturingMonitor();
        tool.withToolRequest(requestWith(monitor));

        // GIVEN a path that does not exist WHEN the tool creates it
        tool.diskWriteFile("sub/new.txt", "created");

        // THEN exactly one update with an empty old content — that is what makes the create a + diff
        assertEquals(1, monitor.fileUpdates.size());
        var update = monitor.fileUpdates.get(0);
        assertEquals("sub/new.txt", update.file());
        assertEquals("", update.oldContent());
        assertEquals("created", update.newContent());
    }

    @Test
    void writeDiskFile_existingFileFiresAFileUpdateWithOldContent() throws IOException {
        Files.writeString(tempDir.resolve("data.txt"), "before");
        var monitor = new CapturingMonitor();
        tool.withToolRequest(requestWith(monitor));

        // WHEN the existing file is overwritten
        tool.diskWriteFile("data.txt", "after");

        // THEN the update names the previous content — an always-empty old would diff against nothing
        assertEquals(1, monitor.fileUpdates.size());
        var update = monitor.fileUpdates.get(0);
        assertEquals("data.txt", update.file());
        assertEquals("before", update.oldContent());
        assertEquals("after", update.newContent());
    }

    @Test
    void writeDiskFile_emptyContentAllowed() throws IOException {
        Files.writeString(tempDir.resolve("truncate.txt"), "before");
        tool.diskWriteFile("truncate.txt", "");
        assertEquals("", Files.readString(tempDir.resolve("truncate.txt")));
    }

    @Test
    void deleteDiskFile_existingFile() throws IOException {
        Files.writeString(tempDir.resolve("del.txt"), "bye");
        tool.diskDeleteFile("del.txt");
        assertFalse(Files.exists(tempDir.resolve("del.txt")));
    }

    @Test
    void deleteDiskFile_missingFile() {
        assertThrows(IllegalArgumentException.class, () -> tool.diskDeleteFile("nope.txt"));
    }

    @Test
    void deleteDiskFile_recursiveDirectory() throws IOException {
        Path dir = tempDir.resolve("nested/parent/child");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("file1.txt"), "a");
        Files.writeString(dir.resolve("file2.txt"), "b");
        Files.writeString(tempDir.resolve("nested/parent/file3.txt"), "c");

        tool.diskDeleteFile("nested");
        assertFalse(Files.exists(tempDir.resolve("nested")));
    }

    // UC-SH-1
    @Test
    void deleteReportsRemainingEntries() throws IOException {
        Assumptions.assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"),
                "the fixture needs POSIX permissions to block a delete (same case as FileUtilsTest)");
        Path root = Files.createDirectories(tempDir.resolve("d"));
        Path blocked = root.resolve("a");
        Files.createDirectories(blocked);
        Files.createDirectories(root.resolve("b"));
        Files.writeString(blocked.resolve("f.txt"), "fa");
        Files.writeString(root.resolve("b/f.txt"), "fb");
        Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("r-xr-xr-x"));
        // GIVEN check, not decoration: a store that deletes would leave every assertion below true under
        // every mutation. It also names the reason such a delete carries here, so the assertion on the
        // reason is the store's own text and not a message invented in the test.
        String reason = reasonOfABlockedChildDelete();
        try {
            var ts = new ToolService(false);
            ts.addTool(tool);

            // WHEN the tool deletes the tree
            var result = ts.execute(ToolExecutionRequest.builder().id("1").name("diskDeleteFile")
                    .arguments("{\"filePath\":\"d\"}").build(), requestWith(new CapturingMonitor()));

            // THEN the model gets the blocker, its reason and both counts instead of a blanket success
            assertThat(result.text()).contains("Blocked: " + blocked);
            assertThat(result.text()).contains(reason);
            assertThat(result.text()).contains("deleted 2 of 5 entries under " + root);
            assertThat(result.text()).doesNotContain("Deleted:");
            // the leaves went before the abort, the directories that stand because of it stay
            assertFalse(Files.exists(blocked.resolve("f.txt")));
            assertFalse(Files.exists(root.resolve("b/f.txt")));
            assertTrue(Files.exists(blocked));
        } finally {
            // otherwise JUnit's own cleanup of the temp dir fails on the blocked directory
            Files.setPosixFilePermissions(root, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
    }

    /**
     * Proves this store refuses to remove an entry of a r-x directory and answers with the label such a
     * failure carries. Proven on a throwaway directory: the tree above stays the UC-SH-1 shape, so its
     * counts stay what the doc names.
     */
    private String reasonOfABlockedChildDelete() throws IOException {
        Path probe = Files.createDirectories(tempDir.resolve("enforce-check"));
        Path child = probe.resolve("child.txt");
        Files.writeString(child, "x");
        Files.setPosixFilePermissions(probe, PosixFilePermissions.fromString("r-xr-xr-x"));
        IOException blocked = null;
        try {
            Files.delete(child);
        } catch (IOException expected) {
            blocked = expected;
        } finally {
            Files.setPosixFilePermissions(probe, PosixFilePermissions.fromString("rwxr-xr-x"));
        }
        Assumptions.assumeTrue(blocked != null,
                "deleting inside " + probe + " is not blocked here — permissions enforce nothing");
        return blocked.getClass().getSimpleName();
    }

    // UC-SH-2
    @Test
    void deleteBrokenLinkIsDeleted() throws IOException {
        Path base = Files.createDirectories(tempDir.resolve("projekt"));
        DiskFileWriteTool baseTool = new DiskFileWriteTool(base);
        Path missingTarget = base.resolve("ziel.txt");
        Path link = base.resolve("broken-link");
        Files.createSymbolicLink(link, missingTarget);

        // WHEN the tool is asked for a link whose target is not there
        String answer = baseTool.diskDeleteFile("broken-link");

        // THEN no refusal: a link is an entry of the tree it stands in, not a missing file (R-SH-3)
        assertThat(answer).doesNotContain("not found");
        assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isFalse();
        // AND the answer names the entry it removed: the request was relative, so E5 discloses the path
        assertThat(answer).isEqualTo(link.toString());
    }

    // UC-SH-2
    @Test
    void deleteLinkKeepsItsTarget() throws IOException {
        Path base = Files.createDirectories(tempDir.resolve("projekt"));
        DiskFileWriteTool baseTool = new DiskFileWriteTool(base);
        Path target = base.resolve("ziel.txt");
        Files.writeString(target, "bleibt");
        Path link = base.resolve("auf-eine-datei");
        Files.createSymbolicLink(link, target);

        // WHEN the tool deletes a link that does have its target
        baseTool.diskDeleteFile("auf-eine-datei");

        // THEN the link is gone and the target stands untouched where it is
        assertThat(Files.exists(link, LinkOption.NOFOLLOW_LINKS)).isFalse();
        assertThat(Files.readString(target)).isEqualTo("bleibt");
    }

    // UC-SH-3
    @Test
    void deleteBaseAndAncestorsAreRefused() throws IOException {
        Path base = Files.createDirectories(tempDir.resolve("projekt"));
        Path inside = Files.createDirectories(base.resolve("ordner"));
        Files.writeString(inside.resolve("a.txt"), "a");
        Path neighbour = Files.createDirectories(tempDir.resolve("bar"));
        Files.writeString(neighbour.resolve("b.txt"), "b");
        DiskFileWriteTool baseTool = new DiskFileWriteTool(base);

        record Refusal(String asked, Path resolved) {}
        for (var r : List.of(new Refusal(".", base),
                new Refusal(base.toString(), base),
                new Refusal(base.resolve("..").toString(), tempDir))) {
            // WHEN the resolved path is the base or one of its ancestors
            var error = assertThrows(IllegalArgumentException.class, () -> baseTool.diskDeleteFile(r.asked()),
                    "the floor of R-SH-4 has to refuse " + r.asked());
            // THEN the refusal names the resolved path and the reason, before anything was deleted
            assertThat(error.getMessage())
                    .startsWith("Cannot delete " + r.resolved())
                    .endsWith("(cannot delete base)");
        }
        // AND nothing was deleted: neither the tree under the base nor the neighbour outside it
        assertThat(Files.readString(inside.resolve("a.txt"))).isEqualTo("a");
        assertThat(Files.readString(neighbour.resolve("b.txt"))).isEqualTo("b");
    }

    // UC-SH-3
    @Test
    void deleteNeighbourOfBaseIsDeleted() throws IOException {
        Path base = Files.createDirectories(tempDir.resolve("projekt"));
        Path neighbour = Files.createDirectories(tempDir.resolve("bar"));
        Files.writeString(neighbour.resolve("b.txt"), "b");
        DiskFileWriteTool baseTool = new DiskFileWriteTool(base);

        // WHEN a path outside the base is asked for — allowed on purpose, everything but the base is
        baseTool.diskDeleteFile(neighbour.toString());

        assertThat(Files.exists(neighbour)).isFalse();
        assertThat(Files.exists(base)).isTrue();
    }

    @Test
    void deleteMissingNamesResolvedPathAndBase() throws IOException {
        Path base = Files.createDirectories(tempDir.resolve("projekt"));
        DiskFileWriteTool baseTool = new DiskFileWriteTool(base);

        // WHEN nothing stands at the asked path
        var error = assertThrows(IllegalArgumentException.class,
                () -> baseTool.diskDeleteFile("ordner/fehlt.txt"));

        // THEN the refusal says what was looked for and in which base (disk-file-write-tool.md)
        assertThat(error.getMessage()).isEqualTo(base.resolve("ordner/fehlt.txt")
                + " not found in " + base + ", already deleted or wrong path?");
    }

    @Test
    void insertDiskLines_afterLine() throws IOException {
        Files.writeString(tempDir.resolve("ins.txt"), "a\nb\nc");
        tool.diskInsertLines("ins.txt", 2, "x\ny");
        assertEquals("a\nb\nx\ny\nc", Files.readString(tempDir.resolve("ins.txt")));
    }

    @Test
    void insertDiskLines_prepend() throws IOException {
        Files.writeString(tempDir.resolve("ins.txt"), "a\nb");
        tool.diskInsertLines("ins.txt", 0, "x");
        assertEquals("x\na\nb", Files.readString(tempDir.resolve("ins.txt")));
    }

    @Test
    void insertDiskLines_append() throws IOException {
        Files.writeString(tempDir.resolve("ins.txt"), "a\nb");
        tool.diskInsertLines("ins.txt", null, "x");
        assertEquals("a\nb\nx", Files.readString(tempDir.resolve("ins.txt")));
    }

    @Test
    void replaceDiskLines_basic() throws IOException {
        Files.writeString(tempDir.resolve("rep.txt"), "line1\nline2\nline3");
        tool.diskReplaceLines("rep.txt", 2, "replaced");
        assertEquals("line1\nreplaced\nline3", Files.readString(tempDir.resolve("rep.txt")));
    }

    @Test
    void replaceDiskLines_multiLine() throws IOException {
        Files.writeString(tempDir.resolve("rep.txt"), "a\nb\nc\nd");
        tool.diskReplaceLines("rep.txt", 2, "x\ny");
        assertEquals("a\nx\ny\nc\nd", Files.readString(tempDir.resolve("rep.txt")));
    }

    // ------------------------------------------------------------------ File guard: missing file → exact IAE message per method

    @Test
    void missingFile_editTools_throwExactGuardMessage() {
        // GIVEN a path that does not exist
        String missing = "nope.txt";

        // WHEN diskReplaceLines is called THEN the guard fires with the exact message
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskReplaceLines(missing, 1, "x"));
        assertEquals("File not found: " + missing, ex.getMessage());

        // WHEN diskEditFile is called THEN the guard fires with the message plus the search hint
        ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskEditFile(missing, "old", "new"));
        assertEquals("File not found: " + missing + ". Use searchDiskFiles to find the correct path.", ex.getMessage());

        // WHEN diskInsertLines is called THEN the guard fires with the exact message
        ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskInsertLines(missing, 0, "x"));
        assertEquals("File not found: " + missing, ex.getMessage());
    }

    private ToolLoopRequest docsRequest() {
        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        return ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .writeValidator(WriteValidator.DOCS)
                .build();
    }

    @Test
    void diskEditFile_reportsReplacementCount() throws IOException {
        Files.writeString(tempDir.resolve("edit.txt"), "top\nmid\nmid\nbot");
        var ts = new ToolService(false);
        ts.addTool(tool);

        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        var req = ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .build();

        var tr = ToolExecutionRequest.builder()
                .id("1")
                .name("diskEditFile")
                .arguments("{\"filePath\":\"edit.txt\",\"oldString\":\"mid\",\"newString\":\"new\"}")
                .build();

        var result = ts.execute(tr, req);
        assertTrue(result.text().contains("replaced 2 occurrence(s)"),
                "LLM-visible result should report the replacement count, was: " + result.text());
    }

    @Test
    void diskEditFile_nullNewStringReportsDeletedCount() throws IOException {
        Files.writeString(tempDir.resolve("edit.txt"), "top\nmid\nmid\nbot");
        var ts = new ToolService(false);
        ts.addTool(tool);

        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        var req = ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .build();

        var tr = ToolExecutionRequest.builder()
                .id("1")
                .name("diskEditFile")
                .arguments("{\"filePath\":\"edit.txt\",\"oldString\":\"mid\",\"newString\":null}")
                .build();

        var result = ts.execute(tr, req);
        assertTrue(result.text().contains("deleted 2 occurrence(s)"),
                "LLM-visible result should report the delete count, was: " + result.text());
    }

    // --- Edit-Guard (org.sterl.llmpeon.core/docs/disk-file-write-tool.md): oldString is a required anchor, min 3 non-whitespace chars ---

    @Test
    void diskEditFile_nullOldStringRejectsNamingRequirement() throws IOException {
        Files.writeString(tempDir.resolve("edit.txt"), "abc");
        var error = assertThrows(IllegalArgumentException.class,
                () -> tool.diskEditFile("edit.txt", null, "y"));
        assertThat(error.getMessage()).contains("oldString is required, min 3 non-whitespace chars");
    }

    @Test
    void write_allowedInsideDocs() {
        tool.withToolRequest(docsRequest());
        tool.diskWriteFile("proj/docs/feature.md", "hello");
        assertTrue(Files.exists(tempDir.resolve("proj/docs/feature.md")));
    }

    @Test
    void write_rejectedOutsideDocs() {
        tool.withToolRequest(docsRequest());
        assertThrows(IllegalArgumentException.class,
                () -> tool.diskWriteFile("src/main/java/Foo.java", "x"));
        assertFalse(Files.exists(tempDir.resolve("src/main/java/Foo.java")));
    }

    @Test
    void write_withoutRequest_isUnrestricted() {
        tool.diskWriteFile("anywhere/file.txt", "x"); // no withToolRequest -> request == null
        assertTrue(Files.exists(tempDir.resolve("anywhere/file.txt")));
    }

    // ------------------------------------------------------------------ E5: success messages carry absolute paths

    private ToolLoopRequest requestWith(AiMonitor monitor) {
        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        return ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .monitor(monitor)
                .build();
    }

    private void runTool(ToolService ts, String name, String args, ToolLoopRequest req) {
        var tr = ToolExecutionRequest.builder().id("1").name(name).arguments(args).build();
        ts.execute(tr, req);
    }

    /** Captures TOOL chat messages so void tools' success messages can be asserted. */
    private static final class CapturingMonitor implements AiMonitor {
        final List<String> toolMessages = new ArrayList<>();
        final List<AiFileUpdate> fileUpdates = new ArrayList<>();
        @Override
        public void onChatResponse(SimpleMessage m) {
            if (m.role() == SimpleMessage.Type.TOOL) toolMessages.add(m.message());
        }
        /** Deliberately not {@code super} — the default answers with an "Updated:" tool line. */
        @Override
        public void onFileUpdate(AiFileUpdate update) {
            fileUpdates.add(update);
        }
    }

    @Test
    void writeMessageCarriesAbsolutePath() {
        var ts = new ToolService(false);
        ts.addTool(tool);
        var monitor = new CapturingMonitor();
        var req = requestWith(monitor);
        var abs = tempDir.resolve("sub/x.txt");

        // GIVEN a configured workingDir WHEN diskWriteFile succeeds THEN the Created message carries the absolute path
        runTool(ts, "diskWriteFile", "{\"filePath\":\"sub/x.txt\",\"content\":\"c\"}", req);
        assertThat(monitor.toolMessages).contains("Created file: " + abs);

        // WHEN the same file is written again THEN the Updated message carries the absolute path
        runTool(ts, "diskWriteFile", "{\"filePath\":\"sub/x.txt\",\"content\":\"c2\"}", req);
        assertThat(monitor.toolMessages).contains("Updated file: " + abs);
    }

    @Test
    void deleteMessageCarriesAbsolutePath() throws IOException {
        Files.writeString(tempDir.resolve("gone.txt"), "x");
        var ts = new ToolService(false);
        ts.addTool(tool);
        var monitor = new CapturingMonitor();
        var req = requestWith(monitor);
        var abs = tempDir.resolve("gone.txt");

        // GIVEN workingDir tempDir WHEN diskDeleteFile succeeds THEN the message carries the absolute path
        runTool(ts, "diskDeleteFile", "{\"filePath\":\"gone.txt\"}", req);
        assertThat(monitor.toolMessages).contains("Deleted: " + abs);
    }

    /** E5 on the model answer: the path only where the resolution deviated from the request. */
    @Test
    void writeAnswersSuccessWordOnlyForExactPath() throws IOException {
        // GIVEN the model already asked with the exact absolute path
        Path exact = tempDir.resolve("sub/x.txt");

        // WHEN the write succeeds THEN the answer stays the short success word - literal on purpose: it
        // pins the value the model gets, so a renamed constant cannot pass unnoticed
        assertThat(tool.diskWriteFile(exact.toString(), "c")).isEqualTo("Success");
        assertThat(Files.readString(exact)).isEqualTo("c");
    }

    @Test
    void writeAnswersResolvedPathForRelativeRequest() {
        // GIVEN a relative request WHEN the write succeeds THEN one word says where it landed
        assertThat(tool.diskWriteFile("sub/b.txt", "c")).isEqualTo(tempDir.resolve("sub/b.txt").toString());
    }

    @Test
    void replaceAndInsertLinesFollowTheSuccessRule() throws IOException {
        Path exact = tempDir.resolve("rep.txt");
        Files.writeString(exact, "a\nb\n");

        assertThat(tool.diskReplaceLines(exact.toString(), 1, "x")).isEqualTo("Success");
        assertThat(tool.diskInsertLines(exact.toString(), 1, "y")).isEqualTo("Success");

        assertThat(tool.diskReplaceLines("rep.txt", 1, "z")).isEqualTo(exact.toString());
        assertThat(tool.diskInsertLines("rep.txt", 1, "w")).isEqualTo(exact.toString());
    }

    @Test
    void editResultCarriesAbsolutePath() throws IOException {
        Files.writeString(tempDir.resolve("edit.txt"), "top\nmid\nmid\nbot");
        var ts = new ToolService(false);
        ts.addTool(tool);
        var req = requestWith(new CapturingMonitor());
        var abs = tempDir.resolve("edit.txt");

        // GIVEN workingDir tempDir WHEN diskEditFile succeeds THEN the (String) result carries the absolute path
        var tr = ToolExecutionRequest.builder()
                .id("1").name("diskEditFile")
                .arguments("{\"filePath\":\"edit.txt\",\"oldString\":\"mid\",\"newString\":\"new\"}")
                .build();
        var result = ts.execute(tr, req);
        assertThat(result.text()).contains("replaced 2 occurrence(s) in " + abs);
    }

    @Test
    void renameResultCarriesAbsolutePaths() throws IOException {
        Files.writeString(tempDir.resolve("orig.txt"), "data");
        var ts = new ToolService(false);
        ts.addTool(tool);
        var src = tempDir.resolve("orig.txt");
        var dst = tempDir.resolve("moved/renamed.txt");

        // GIVEN workingDir tempDir WHEN diskRenameResource succeeds THEN the LLM-visible result carries both absolute paths (R6)
        var result = ts.execute(ToolExecutionRequest.builder().id("1").name("diskRenameResource")
                .arguments("{\"sourcePath\":\"" + src + "\",\"targetPath\":\"" + dst + "\"}").build(),
                requestWith(new CapturingMonitor()));
        assertThat(result.text()).contains("Renamed " + src + " -> " + dst);
    }

    // ------------------------------------------------------------------ Copy tool (file-copy-tool.md R1-R4)

    @Test
    void copyCreatesTargetAndKeepsSource() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");
        var ts = new ToolService(false);
        ts.addTool(tool);
        var src = tempDir.resolve("a.txt");
        var dst = tempDir.resolve("b.txt");

        // GIVEN existing file a.txt WHEN diskCopyFile THEN a copy exists, original kept,
        // R6 LLM-visible result "Copied <s> -> <t>" (would be the "Success" literal before)
        var result = ts.execute(ToolExecutionRequest.builder().id("1").name("diskCopyFile")
                .arguments("{\"sourcePath\":\"" + src + "\",\"targetPath\":\"" + dst + "\"}").build(),
                requestWith(new CapturingMonitor()));
        assertTrue(Files.exists(src));
        assertEquals("data", Files.readString(dst));
        assertThat(result.text()).contains("Copied " + src + " -> " + dst);
    }

    @Test
    void copyCreatesParentDirectories() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");
        var ts = new ToolService(false);
        ts.addTool(tool);

        // GIVEN existing file WHEN copy into a nested path THEN parent dirs are created (R1, like rename)
        runTool(ts, "diskCopyFile",
                "{\"sourcePath\":\"" + tempDir.resolve("a.txt") + "\",\"targetPath\":\"" + tempDir.resolve("sub/b.txt") + "\"}",
                requestWith(new CapturingMonitor()));
        assertEquals("data", Files.readString(tempDir.resolve("sub/b.txt")));
        assertTrue(Files.exists(tempDir.resolve("a.txt")));
    }

    @Test
    void copyFailsWhenTargetExists() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");
        Files.writeString(tempDir.resolve("b.txt"), "existing");

        // GIVEN target already exists WHEN copy THEN error, source + target unchanged (R3 no overwrite)
        assertThrows(IllegalArgumentException.class,
                () -> tool.diskCopyFile(tempDir.resolve("a.txt").toString(), tempDir.resolve("b.txt").toString()));
        assertEquals("data", Files.readString(tempDir.resolve("a.txt")));
        assertEquals("existing", Files.readString(tempDir.resolve("b.txt")));
    }

    @Test
    void copyFailsWhenSourceMissing() {
        // GIVEN no source file WHEN copy THEN "Not found" error
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskCopyFile(tempDir.resolve("nope.txt").toString(), tempDir.resolve("out.txt").toString()));
        assertTrue(ex.getMessage().contains("Not found"));
    }

    @Test
    void copyFailsWhenSourceIsDirectory() throws IOException {
        Files.createDirectories(tempDir.resolve("somedir"));

        // GIVEN source is a directory WHEN copy THEN "Not a file" error (no recursive dir copy in MVP)
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskCopyFile(tempDir.resolve("somedir").toString(), tempDir.resolve("out.txt").toString()));
        assertTrue(ex.getMessage().contains("Not a file"));
    }

    // ------------------------------------------------------------------ R5: fully qualified paths only

    @Test
    void copyRejectsRelativeSourcePath() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");

        // GIVEN a relative source path WHEN diskCopyFile THEN contract error, no operation
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskCopyFile("a.txt", tempDir.resolve("b.txt").toString()));
        assertThat(ex.getMessage()).contains("must be fully qualified").contains("(got: a.txt)");
        assertFalse(Files.exists(tempDir.resolve("b.txt")));
    }

    @Test
    void copyRejectsRelativeTargetPath() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");

        // GIVEN a relative target path WHEN diskCopyFile THEN contract error, no operation
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskCopyFile(tempDir.resolve("a.txt").toString(), "b.txt"));
        assertThat(ex.getMessage()).contains("must be fully qualified").contains("(got: b.txt)");
        assertFalse(Files.exists(tempDir.resolve("b.txt")));
    }

    @Test
    void renameRejectsRelativeSourcePath() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");

        // GIVEN a relative source path WHEN diskRenameResource THEN contract error, source untouched
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskRenameResource("a.txt", tempDir.resolve("b.txt").toString()));
        assertThat(ex.getMessage()).contains("must be fully qualified").contains("(got: a.txt)");
        assertTrue(Files.exists(tempDir.resolve("a.txt")));
    }

    @Test
    void renameRejectsRelativeTargetPath() throws IOException {
        Files.writeString(tempDir.resolve("a.txt"), "data");

        // GIVEN a relative target path WHEN diskRenameResource THEN contract error, source untouched
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskRenameResource(tempDir.resolve("a.txt").toString(), "b.txt"));
        assertThat(ex.getMessage()).contains("must be fully qualified").contains("(got: b.txt)");
        assertTrue(Files.exists(tempDir.resolve("a.txt")));
    }

    // ------------------------------------------------------------------ Indent regression guards (Paul 2026-10-01)
    // LLM repeatedly wants to change ONLY a line's indent (e.g. 'aaaa' -> '    aaaa'). Guard: the
    // tools must land the indent exactly once — no duplicated line, no dropped indent, count honest.

    @Test
    void diskEditFile_indentOnly_changeIsExact_noDuplication() throws IOException {
        // GIVEN a file whose target line is a bare token and whose neighbours are already indented
        Files.writeString(tempDir.resolve("indent.txt"), "    indented1\naaaa\n    indented3");

        // WHEN the token is indented to match its neighbours — newString still contains oldString
        var result = tool.diskEditFile("indent.txt", "aaaa", "    aaaa");

        // THEN the file is EXACTLY the expected form: token line indented once, neighbours untouched,
        // no line duplicated; count disclosure matches the single non-overlapping replacement
        assertEquals("    indented1\n    aaaa\n    indented3", Files.readString(tempDir.resolve("indent.txt")));
        assertTrue(result.contains("replaced 1 occurrence(s)"), "count disclosure wrong: " + result);
    }

    @Test
    void diskReplaceLines_indentOnly_exactlyOneLine_noInsertCopy() throws IOException {
        // GIVEN a file where line 2 is a bare token
        Files.writeString(tempDir.resolve("indentRep.txt"), "alpha\naaaa\ngamma");

        // WHEN line 2 is replaced by its indented form
        tool.diskReplaceLines("indentRep.txt", 2, "    aaaa");

        // THEN exactly one line changed, no insert-copy below, indent exactly as passed
        assertEquals("alpha\n    aaaa\ngamma", Files.readString(tempDir.resolve("indentRep.txt")));
    }

    // ------------------------------------------------------------------ Out-of-range line number → honest error (Paul 2026-09-30)
    // The old silent high-clamp replaced the LAST line for a stale line number; now the tool
    // reports the actual facts and leaves the file untouched.

    @Test
    void diskReplaceLines_lineBeyondEnd_errorsFileUntouched() throws IOException {
        // GIVEN a 3-line file
        Files.writeString(tempDir.resolve("range.txt"), "l1\nl2\nl3");

        // WHEN a line number beyond the end is requested
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.diskReplaceLines("range.txt", 99, "x"));

        // THEN the error carries the actual facts and the file is untouched
        assertThat(ex.getMessage()).contains("file has 3 lines").contains("99");
        assertEquals("l1\nl2\nl3", Files.readString(tempDir.resolve("range.txt")));
    }

    @Test
    void diskReplaceLines_lineBeyondEnd_errorVisibleToLlm() throws IOException {
        // GIVEN a 3-line file and a ToolService with the tool
        Files.writeString(tempDir.resolve("range.txt"), "l1\nl2\nl3");
        var ts = new ToolService(false);
        ts.addTool(tool);
        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        var req = ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .build();

        // WHEN the LLM requests a line beyond the end
        var tr = ToolExecutionRequest.builder()
                .id("1")
                .name("diskReplaceLines")
                .arguments("{\"filePath\":\"range.txt\",\"line\":99,\"newContent\":\"x\"}")
                .build();

        // THEN the IAE message is the LLM-visible tool result (no silent clamp)
        var result = ts.execute(tr, req);
        assertTrue(result.text().contains("file has 3 lines"),
                "LLM-visible result should carry the range error, was: " + result.text());
    }
}