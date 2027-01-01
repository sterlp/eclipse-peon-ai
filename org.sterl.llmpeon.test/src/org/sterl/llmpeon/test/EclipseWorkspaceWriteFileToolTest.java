package org.sterl.llmpeon.test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.eclipse.ui.PlatformUI;
import org.junit.Test;
import org.sterl.llmpeon.ai.AiProvider;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.parts.tools.EclipseWorkspaceReadFileTool;
import org.sterl.llmpeon.parts.tools.EclipseWorkspaceWriteFileTool;
import org.sterl.llmpeon.shared.AiMonitor;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.WriteValidator;
import org.sterl.llmpeon.tool.model.SimpleMessage;

public class EclipseWorkspaceWriteFileToolTest extends AbstractIntegrationTest {

    private final EclipseWorkspaceReadFileTool readTool = new EclipseWorkspaceReadFileTool();
    EclipseWorkspaceWriteFileTool tool = new EclipseWorkspaceWriteFileTool();

    @Test
    public void test_writeWorkspaceFile() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN
        var fileName = "/test_project/foo.txt";
        var message = "Hello world " + OffsetDateTime.now();
        tool.setCurrentProject(project);

        // WHEN
        eclipseWriteFile(fileName, message);
        
        // THEN
        // R9: whole-file read carries line numbers
        assertEquals("   1: " + message + "\n", readTool.eclipseReadFile(fileName, 0, 0));
    }
    
    @Test
    public void test_editWorkspaceFile() {
        // GIVEN
        tool.setCurrentProject(project);
        var fileName = "/test_project/foo.txt";
        var message = """
                    private void updateSelectedProject(IProject project) {
                        if (project != null && !projectPinned) {
                            currentProject = project;
                            agentsMdService.load(project);
                            workspaceWriteFilesTool.setCurrentProject(project);
                            workspaceReadFilesTool.setCurrentProject(project);
                            agentMode.setProject(project);
                        }
                
                        if (actionsBar != null) {
                            EclipseUtil.runInUiThread(parent, () -> {
                                actionsBar.setAgentModeAvailable(currentProject != null && currentProject.isOpen());
                                if (currentProject == null && currentMode == PeonMode.AGENT) {
                                    onModeChange(PeonMode.DEV);
                                }
                                refreshStatusLine();
                            });
                        }
                    }
                """;
        var editMessage = """
                private void updateSelectedProject(IProject project) {
                // Guard against selection injection before createPartControl() initializes fields
                if (agentMode == null || actionsBar == null) return;
        """;
        eclipseWriteFile(fileName, message);
        
        // WHEN
        tool.eclipseEditFile(fileName, 
                "    private void updateSelectedProject(IProject project) {", 
                editMessage);
        // THEN
        message = readTool.eclipseReadFile(fileName, 0, 0);
        // R9: reads carry line numbers — the inserted guard lands as line 2
        assertTrue("Missing edit text at line 2 in:\n" + message,
                message.lines().skip(1).findFirst().orElse("").contains("// Guard against selection injection"));
    }

    @Test
    public void test_editWorkspaceFile_reportsCount() {
        // GIVEN
        tool.setCurrentProject(project);
        var fileName = "/test_project/foo.txt";
        eclipseWriteFile(fileName, "top\nmid\nmid\nbot");

        // WHEN
        var result = tool.eclipseEditFile(fileName, "mid", "new");

        // THEN
        assertTrue("Expected replacement count in: " + result, result.contains("replaced 2 occurrence(s)"));
        assertEquals("   1: top\n   2: new\n   3: new\n   4: bot\n", readTool.eclipseReadFile(fileName, 0, 0));
    }


    @Test
    public void writeUtf8() throws Exception {
        // GIVEN
        // WHEN
        eclipseWriteFile("/test_project/foo.java", "äüß Ö ⚡");

        // THEN
        var c = new EclipseWorkspaceReadFileTool().eclipseReadFile(JdtUtil.pathOf(project) + "/foo.java", null, null);
        assertEquals("   1: äüß Ö ⚡\n", c);
    }

    @Test
    public void test_writeFile_usesFileCharset_iso88591() throws Exception {
        // GIVEN a file with an explicit ISO-8859-1 charset (fixture persisted before the SUT call)
        tool.setCurrentProject(project);
        var fileName = "/test_project/latin1.txt";
        eclipseWriteFile(fileName, "init");
        var iFile = project.getFile("latin1.txt");
        iFile.setCharset("ISO-8859-1", null);
        try {
            // WHEN writing umlauts via the tool
            tool.eclipseWriteFile(fileName, "äüß Ö");

            // THEN bytes on disk are ISO-8859-1 (E4 FC DF 20 D6), not UTF-8 (C3 A4 C3 BC C3 9F 20 C3 96)
            var bytes = Files.readAllBytes(project.getLocation().append("latin1.txt").toFile().toPath());
            assertArrayEquals(new byte[]{(byte) 0xE4, (byte) 0xFC, (byte) 0xDF, 0x20, (byte) 0xD6}, bytes);
        } finally {
            // drop the explicit charset — no cross-run residue in .settings/org.eclipse.core.resources.prefs
            try {
                iFile.setCharset(null, null);
            } catch (Exception ignored) {
            }
        }
    }


    @Test
    public void test_replaceWorkspaceLine_middle() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN
        tool.setCurrentProject(project);
        var fileName = "/test_project/foo.txt";
        eclipseWriteFile(fileName, "line1\nline2\nline3\nline4\nline5");

        // WHEN — replace middle line 3, expanding it to two lines
        tool.eclipseReplaceLines(fileName, 3, "replaced3a\nreplaced3b");

        // THEN — surrounding lines untouched, middle replaced
        var content = readTool.eclipseReadFile(fileName, 0, 0);
        assertTrue(content, content.contains("line1"));
        assertTrue(content, content.contains("line2"));
        assertTrue(content, content.contains("replaced3a"));
        assertTrue(content, content.contains("replaced3b"));
        assertTrue(content, content.contains("line4"));
        assertTrue(content, content.contains("line5"));
        assertTrue(content, !content.contains("line3\n"));
    }

    // ------------------------------------------------------------------ Indent regression guards (Paul 2026-10-01)
    // LLM repeatedly wants to change ONLY a line's indent. Guard: the indent lands exactly once —
    // no duplicated line, no dropped indent, count honest (one behaviour, one implementation vs disk*).

    @Test
    public void test_editWorkspaceFile_indentOnly_exactNoDuplication() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a workspace file whose target line is a bare token, neighbours already indented
        tool.setCurrentProject(project);
        var fileName = "/test_project/indentEdit.txt";
        eclipseWriteFile(fileName, "    indented1\naaaa\n    indented3");

        // WHEN the token is indented to match its neighbours — newString still contains oldString
        var result = tool.eclipseEditFile(fileName, "aaaa", "    aaaa");

        // THEN the file on disk is EXACTLY the expected form: token line indented once, neighbours
        // untouched, no duplicate line; count disclosure matches the single non-overlapping replacement
        var onDisk = Files.readString(project.getLocation().append("indentEdit.txt").toFile().toPath());
        assertEquals("    indented1\n    aaaa\n    indented3", onDisk);
        assertTrue("count disclosure wrong: " + result, result.contains("replaced 1 occurrence(s)"));
    }

    @Test
    public void test_replaceWorkspaceLine_indentOnly_exactlyOneLineNoInsertCopy() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a workspace file where line 2 is a bare token
        tool.setCurrentProject(project);
        var fileName = "/test_project/indentRep.txt";
        eclipseWriteFile(fileName, "alpha\naaaa\ngamma");

        // WHEN line 2 is replaced by its indented form
        tool.eclipseReplaceLines(fileName, 2, "    aaaa");

        // THEN exactly one line changed, no insert-copy below, indent exactly as passed
        var onDisk = Files.readString(project.getLocation().append("indentRep.txt").toFile().toPath());
        assertEquals("alpha\n    aaaa\ngamma", onDisk);
    }

    // ------------------------------------------------------------------ Out-of-range line number → honest error (Paul 2026-09-30)
    // Same behaviour as diskReplaceLines (one behaviour, one implementation): a stale line
    // number must fail with the actual facts, never silently replace the last line.

    @Test
    public void test_replaceWorkspaceLine_beyondEnd_errorsFileUntouched() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a 5-line workspace file
        tool.setCurrentProject(project);
        var fileName = "/test_project/replaceRange.txt";
        eclipseWriteFile(fileName, "l1\nl2\nl3\nl4\nl5");

        // WHEN a line number beyond the end is requested
        var ex = assertThrows(IllegalArgumentException.class,
                () -> tool.eclipseReplaceLines(fileName, 99, "x"));

        // THEN the error carries the actual facts and the file on disk is untouched
        assertTrue("expected line count + range in: " + ex.getMessage(),
                ex.getMessage().contains("file has 5 lines") && ex.getMessage().contains("99"));
        var onDisk = Files.readString(project.getLocation().append("replaceRange.txt").toFile().toPath());
        assertEquals("l1\nl2\nl3\nl4\nl5", onDisk);
    }


    @Test
    public void test_editWorkspaceFile_not_found() {
        // GIVEN
        tool.setCurrentProject(project);
        var fileName = "/test_project/foo.txt";
        var editString = "  " + OffsetDateTime.now().toString();
        var message = """
                  Hello world
                  Line to replace
                  foo
                  This should stay
                """ + editString;
        eclipseWriteFile(fileName, message);
        
        // WHEN
        try {
            tool.eclipseEditFile(fileName, "  Line to replace\n  fooooooo", editString);
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {}
        // THEN
        message = readTool.eclipseReadFile(fileName, null, null);
        assertTrue(message, message.contains(editString));
        assertTrue(message, message.contains("Line to replace"));
        assertTrue(message, message.contains("foo"));
    }

    @Test
    public void test_deleteResource_recursiveDirectory() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN
        tool.setCurrentProject(project);
        var dirName = "/test_project/testDeleteDir/nested/child";
        eclipseWriteFile(dirName + "/file1.txt", "a");
        eclipseWriteFile(dirName + "/file2.txt", "b");
        eclipseWriteFile("/test_project/testDeleteDir/parentFile.txt", "c");

        // WHEN
        tool.eclipseDeleteResource("/test_project/testDeleteDir");

        // THEN — entire directory tree gone
        var result = readTool.eclipseReadFile("/test_project/testDeleteDir/parentFile.txt", 0, 0);
        assertTrue("Directory should be deleted, but parentFile.txt still exists", result.contains("No eclipse file found"));
    }

    // ------------------------------------------------------------------ Copy tool (file-copy-tool.md R1-R4)

    @Test
    public void test_copyWorkspaceFile() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file
        tool.setCurrentProject(project);
        var src = "/test_project/copySrc.txt";
        eclipseWriteFile(src, "data");
        var dst = "/test_project/sub/copyDst_" + System.nanoTime() + ".txt";

        // WHEN copy into a nested path
        var result = tool.eclipseCopyFile(src, dst);

        // THEN copy has the same content, original is kept, R6 result is "Copied <s> -> <t>" with resolved /project paths
        assertEquals("   1: data\n", readTool.eclipseReadFile(dst, 0, 0));
        assertEquals("   1: data\n", readTool.eclipseReadFile(src, 0, 0));
        assertEquals("Copied " + src + " -> " + dst, result);

        tool.eclipseDeleteResource(dst); // the copy is not auto-tracked by eclipseWriteFile
    }

    @Test
    public void test_renameWorkspaceFile_resultCarriesResolvedPaths() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file
        tool.setCurrentProject(project);
        var src = "/test_project/renameSrc_" + System.nanoTime() + ".txt";
        eclipseWriteFile(src, "data");
        // nested target (top-level targets are covered by test_renameWorkspaceFile_intoProjectRoot)
        var dst = "/test_project/sub/renameDst_" + System.nanoTime() + ".txt";

        // WHEN rename to a nested path in the same project
        var result = tool.eclipseRenameResource(src, dst);

        // THEN R6 result is "Renamed <s> -> <t>" with resolved /project paths, file moved
        assertEquals("Renamed " + src + " -> " + dst, result);
        assertEquals("   1: data\n", readTool.eclipseReadFile(dst, 0, 0));
        assertTrue(readTool.eclipseReadFile(src, 0, 0).contains("No eclipse file found"));

        tool.eclipseDeleteResource(dst); // the rename target is not auto-tracked by eclipseWriteFile
    }

    @Test
    public void test_copyWorkspaceFile_failsWhenTargetExists() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN source + an existing target
        tool.setCurrentProject(project);
        var src = "/test_project/copySrc2.txt";
        var dst = "/test_project/copyDst2.txt";
        eclipseWriteFile(src, "a");
        eclipseWriteFile(dst, "b");

        // WHEN copy onto the existing target
        try {
            tool.eclipseCopyFile(src, dst);
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {}

        // THEN source and target unchanged (R3 no overwrite)
        assertEquals("   1: a\n", readTool.eclipseReadFile(src, 0, 0));
        assertEquals("   1: b\n", readTool.eclipseReadFile(dst, 0, 0));
    }

    @Test
    public void test_copyWorkspaceFile_failsWhenSourceMissing() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN no source file
        tool.setCurrentProject(project);

        // WHEN copy a missing source
        try {
            tool.eclipseCopyFile("/test_project/no_such_src.txt", "/test_project/no_such_dst.txt");
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {}

        // THEN no target was created
        assertTrue(readTool.eclipseReadFile("/test_project/no_such_dst.txt", 0, 0).contains("No eclipse file found"));
    }

    @Test
    public void test_copyWorkspaceFile_failsWhenSourceIsDirectory() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a directory source (the inner file is auto-registered for cleanup)
        tool.setCurrentProject(project);
        eclipseWriteFile("/test_project/copyDirSrc/inner.txt", "x");

        // WHEN copying the directory itself
        try {
            tool.eclipseCopyFile("/test_project/copyDirSrc", "/test_project/copyDirDst.txt");
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue("Expected 'Not a file', was: " + e.getMessage(), e.getMessage().contains("Not a file"));
        }

        // THEN no target was created, source unchanged (R1 parity with FileUtils.copy)
        assertTrue(readTool.eclipseReadFile("/test_project/copyDirDst.txt", 0, 0).contains("No eclipse file found"));
        assertEquals("   1: x\n", readTool.eclipseReadFile("/test_project/copyDirSrc/inner.txt", 0, 0));
    }

    // ------------------------------------------------------------------ R5: fully qualified paths only

    @Test
    public void test_copyWorkspaceFile_rejectsRelativePaths() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file
        tool.setCurrentProject(project);
        var src = "/test_project/relCopySrc_" + System.nanoTime() + ".txt";
        eclipseWriteFile(src, "data");

        // WHEN copy with a relative source or a relative target — the validator must fire BEFORE resolution
        try {
            tool.eclipseCopyFile("test_project/relCopySrc.txt", "/test_project/relCopyDst1.txt");
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue("Expected contract error, was: " + e.getMessage(), e.getMessage().contains("must be fully qualified"));
        }
        try {
            tool.eclipseCopyFile(src, "test_project/relCopyDst2.txt");
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue("Expected contract error, was: " + e.getMessage(), e.getMessage().contains("must be fully qualified"));
        }

        // THEN no operation happened
        assertTrue(readTool.eclipseReadFile("/test_project/relCopyDst1.txt", 0, 0).contains("No eclipse file found"));
        assertTrue(readTool.eclipseReadFile("/test_project/relCopyDst2.txt", 0, 0).contains("No eclipse file found"));
        assertEquals("   1: data\n", readTool.eclipseReadFile(src, 0, 0));
    }

    @Test
    public void test_renameWorkspaceFile_rejectsRelativePaths() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file
        tool.setCurrentProject(project);
        var src = "/test_project/relRenameSrc_" + System.nanoTime() + ".txt";
        eclipseWriteFile(src, "data");

        // WHEN rename with a relative source or a relative target — the validator must fire BEFORE resolution
        try {
            tool.eclipseRenameResource("test_project/relRenameSrc.txt", "/test_project/relRenameDst1.txt");
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue("Expected contract error, was: " + e.getMessage(), e.getMessage().contains("must be fully qualified"));
        }
        try {
            tool.eclipseRenameResource(src, "test_project/relRenameDst2.txt");
            fail("Should throw IllegalArgumentException");
        } catch (IllegalArgumentException e) {
            assertTrue("Expected contract error, was: " + e.getMessage(), e.getMessage().contains("must be fully qualified"));
        }

        // THEN no operation happened
        assertEquals("   1: data\n", readTool.eclipseReadFile(src, 0, 0));
        assertTrue(readTool.eclipseReadFile("/test_project/relRenameDst1.txt", 0, 0).contains("No eclipse file found"));
        assertTrue(readTool.eclipseReadFile("/test_project/relRenameDst2.txt", 0, 0).contains("No eclipse file found"));
    }

    @Test
    public void test_copyWorkspaceFile_intoProjectRoot() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file
        tool.setCurrentProject(project);
        var src = "/test_project/copyRootSrc_" + System.nanoTime() + ".txt";
        eclipseWriteFile(src, "data");
        var dst = "/test_project/copyRootDst_" + System.nanoTime() + ".txt";

        // WHEN copy directly into the project root — the parent is the project itself (1 segment),
        // which crashed the old IWorkspaceRoot.getFolder(destPath.removeLastSegments(1)) call
        var result = tool.eclipseCopyFile(src, dst);

        // THEN copy exists, original kept, R6 result
        assertEquals("Copied " + src + " -> " + dst, result);
        assertEquals("   1: data\n", readTool.eclipseReadFile(dst, 0, 0));
        assertEquals("   1: data\n", readTool.eclipseReadFile(src, 0, 0));

        tool.eclipseDeleteResource(dst);
    }

    @Test
    public void test_renameWorkspaceFile_intoProjectRoot() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file in a subfolder
        tool.setCurrentProject(project);
        var src = "/test_project/sub/renameRootSrc_" + System.nanoTime() + ".txt";
        eclipseWriteFile(src, "data");
        var dst = "/test_project/renameRootDst_" + System.nanoTime() + ".txt";

        // WHEN rename into the project root (parent = project itself)
        var result = tool.eclipseRenameResource(src, dst);

        // THEN file moved, R6 result
        assertEquals("Renamed " + src + " -> " + dst, result);
        assertEquals("   1: data\n", readTool.eclipseReadFile(dst, 0, 0));
        assertTrue(readTool.eclipseReadFile(src, 0, 0).contains("No eclipse file found"));

        tool.eclipseDeleteResource(dst); // the rename target is not auto-tracked by eclipseWriteFile
    }

    // ------------------------------------------------------------------ R5: validator denial reaches the caller verbatim

    // No @Test(timeout): the PDE suite runs on the workbench UI thread; the timeout would move the
    // body to an executor thread where runInUiThread (asyncExec) never runs (Jon, decision A, 2026-10-21).
    // Red proof (2026-10-21): old try/catch state → "Timeout or failure while editing the open editor".
    @Test
    public void test_updateOpenFile_denied_reachesCallerVerbatim() {
        // R5 (org.sterl.llmpeon.core/docs/write-path-validator.md): a WriteValidator denial on the editor path must
        // arrive as the plain IllegalArgumentException — no "Timeout", no "ExecutionException"
        // guards every SwtUi.ui call below — headless CI has no workbench (see SwtUi.assumeUiAvailable)
        SwtUi.assumeUiAvailable();
        // GIVEN a workspace file, open and ACTIVE in the editor; the tool is restricted to docs paths
        var name = "updateDenied_" + System.nanoTime() + ".java";
        var fileName = "/test_project/" + name;
        eclipseWriteFile(fileName, "alpha\nbeta");
        var file = project.getFile(name);

        // open in the editor on the UI thread, then poll (bounded) until it is the active editor
        SwtUi.ui(() -> {
            EclipseUtil.openInEditor(file);
            return null;
        });
        var deadline = System.currentTimeMillis() + 5_000;
        var active = false;
        while (System.currentTimeMillis() < deadline) {
            active = SwtUi.ui(() -> EclipseUtil.isOpenInEditor(file));
            if (active) break;
            SwtUi.sleep(100);
        }
        assertTrue("editor for " + fileName + " never became active", active);

        try {
            // WHEN the validator denies the write
            var denied = new EclipseWorkspaceWriteFileTool();
            denied.withToolRequest(docsRequest());
            var e = assertThrows(IllegalArgumentException.class,
                    () -> denied.eclipseUpdateOpenFile("alpha", "gamma"));

            // THEN the denial message reaches the caller verbatim — no timeout claim, no envelope
            assertTrue(e.getMessage(), e.getMessage().startsWith("Write denied: "));
            assertFalse(e.getMessage(), e.getMessage().contains("Timeout"));
            assertFalse(e.getMessage(), e.getMessage().contains("ExecutionException"));

            // and the file is untouched
            assertEquals("   1: alpha\n   2: beta\n", readTool.eclipseReadFile(fileName, 0, 0));
        } finally {
            // close the editor on the UI thread BEFORE the fixture cleanup deletes the file
            SwtUi.ui(() -> {
                var page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
                var editor = page.getActiveEditor();
                if (editor != null) page.closeEditor(editor, false);
                return null;
            });
        }
    }

    /** A tool request restricted to docs paths (WriteValidator.DOCS) — same shape as EclipseWriteValidatorUnitTest. */
    private ToolLoopRequest docsRequest() {
        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        return ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .writeValidator(WriteValidator.DOCS)
                .build();
    }

    /** A tool request carrying the monitor — a monitor only reaches a tool through the loop request. */
    private ToolLoopRequest requestWith(AiMonitor monitor) {
        var model = LlmConfig.newConfig(AiProvider.OLLAMA, "test-model", "http://localhost:9999").build();
        return ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(model)
                .monitor(monitor)
                .build();
    }

    /** Captures the SUT's file updates; the interface default would only echo a tool line. */
    private static final class UpdateCapturingMonitor implements AiMonitor {
        final List<AiFileUpdate> fileUpdates = new ArrayList<>();
        @Override public void onChatResponse(SimpleMessage message) {}
        @Override public void onFileUpdate(AiFileUpdate update) { fileUpdates.add(update); }
    }

    // UC-SD-1
    @Test
    public void eclipseWriteFile_newFileFiresAFileUpdate() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var fileName = "/test_project/sdCreate_" + System.nanoTime() + ".txt";
        var monitor = new UpdateCapturingMonitor();
        tool.setCurrentProject(project);
        tool.withToolRequest(requestWith(monitor));

        try {
            // GIVEN a workspace path that does not exist WHEN eclipseWriteFile creates it
            tool.eclipseWriteFile(fileName, "created content");

            // THEN exactly one update with an empty old content — the parity case of the disk tool
            assertEquals(1, monitor.fileUpdates.size());
            var update = monitor.fileUpdates.get(0);
            assertEquals(fileName, update.file());
            assertEquals("", update.oldContent());
            assertEquals("created content", update.newContent());
        } finally {
            eclipseDeleteResource(fileName);
        }
    }

    // UC-SD-1
    @Test
    public void eclipseWriteFile_overwriteFiresAFileUpdateWithTheOldContent() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var fileName = "/test_project/sdOverwrite_" + System.nanoTime() + ".txt";
        eclipseWriteFile(fileName, "the previous content");
        var monitor = new UpdateCapturingMonitor();
        tool.setCurrentProject(project);
        tool.withToolRequest(requestWith(monitor));

        // WHEN an existing workspace file is written again
        tool.eclipseWriteFile(fileName, "the new content");

        // THEN the update carries what stood there before, never an empty string
        assertEquals(1, monitor.fileUpdates.size());
        var update = monitor.fileUpdates.get(0);
        assertEquals(fileName, update.file());
        assertEquals("the previous content", update.oldContent());
        assertEquals("the new content", update.newContent());
    }

    // UC-WN-6
    @Test
    public void writeRelativePathDisclosesResolvedPath() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a file that is only resolvable by its bare name through the "src/" step of the order (R-WN-6)
        var name = "UcWn6SrcProbe.txt";
        var underSrc = "/test_project/src/" + name;
        tool.setCurrentProject(project);
        eclipseWriteFile(underSrc, "stand 1");

        try {
            // WHEN the model writes it the way its executor calls the tool - by that bare name
            var answer = modelAnswer(tool, "eclipseWriteFile",
                    "{\"filePath\": \"" + name + "\", \"content\": \"stand 2\"}");

            // THEN the answer names the path the resolution landed on; the project the write really
            // happened in is no longer something the model has to guess
            assertTrue("expected the resolved path in:\n" + answer, answer.contains("resolved via " + underSrc));
            assertEquals("   1: stand 2\n", readTool.eclipseReadFile(underSrc, 0, 0));
        } finally {
            eclipseDeleteResource(underSrc);
        }
    }

    /**
     * Contract pin without a UC marker: UC-WN-6 is proven red at {@code eclipseWriteFile}; this one pins that
     * a sibling of the family answers the same way instead of the bare success word, which nothing could have
     * shown red after the change (skill test-honesty).
     */
    @Test
    public void replaceLinesRelativePathDisclosesResolvedPath() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a file only reachable by its bare name through the "src/" step of the order (R-WN-6)
        var name = "UcWn6ReplaceProbe.txt";
        var underSrc = "/test_project/src/" + name;
        tool.setCurrentProject(project);
        eclipseWriteFile(underSrc, "stand 1");

        try {
            // WHEN replace-lines is asked the way its executor does - by that bare name
            var answer = modelAnswer(tool, "eclipseReplaceLines",
                    "{\"filePath\": \"" + name + "\", \"line\": 1, \"newContent\": \"stand 2\"}");

            // THEN the answer names the path the resolution landed on, like the write tool's
            assertTrue("expected the resolved path in:\n" + answer, answer.contains("resolved via " + underSrc));
            assertEquals("   1: stand 2\n", readTool.eclipseReadFile(underSrc, 0, 0));
        } finally {
            eclipseDeleteResource(underSrc);
        }
    }

    /**
     * Contract pin without a UC marker: a request of the same project that differs only by normalization
     * answers the short {@code resolved via <path>} and never the long „the same file seen from another
     * project" reason. Measured, not assumed: {@code IPath} parses {@code ./}, {@code //}, {@code a/../b} and a
     * trailing slash back to the workspace path, so {@code EclipseUtil.resolvedViaNote} answers empty for
     * all of them before the family words its answer. What this fixes is that wording: it goes red the
     * moment {@code resolvedViaNote} fires for a request of the same project, and nothing before this test
     * said it out loud — no UC marker, because it proves no UC scenario (skill test-honesty).
     */
    @Test
    public void writePathNeedingOnlyNormalizationIsDisclosedWithoutAProjectReason() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN an existing file of the fixture project
        tool.setCurrentProject(project);
        var fileName = "/test_project/wNormal_" + System.nanoTime() + ".txt";
        eclipseWriteFile(fileName, "stand 1");
        var unnormalized = "/test_project/./" + fileName.substring("/test_project/".length());

        try {
            // WHEN the family changes it through a request that only deviates by normalization
            var answer = modelAnswer(tool, "eclipseWriteFile",
                    "{\"filePath\": \"" + unnormalized + "\", \"content\": \"stand 2\"}");

            // THEN the short form alone: the path it moved to, and no reason that did not happen
            assertEquals("resolved via " + fileName, answer);
            assertFalse("a request of the same project is no project switch:\n" + answer,
                    answer.contains("another project"));
            assertFalse("the answer names the resolved path, not the asked one:\n" + answer,
                    answer.contains("resolved via " + unnormalized));
            assertEquals("   1: stand 2\n", readTool.eclipseReadFile(fileName, 0, 0));
        } finally {
            eclipseDeleteResource(fileName);
        }
    }

    /**
     * Contract pin without a UC marker: a void tool answered this request with the same short word, so
     * nothing here could have been red before the change — it pins only that an exact request is never
     * padded with a path (skill test-honesty). The red counterpart of UC-WN-6 is the delete tool.
     */
    @Test
    public void writeExactPathAnswersSuccessWordWithoutPath() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN the model already asked with the exact workspace path
        tool.setCurrentProject(project);
        var fileName = "/test_project/writeExact_" + System.nanoTime() + ".txt";

        // WHEN the write goes through
        var answer = tool.eclipseWriteFile(fileName, "x");

        // THEN one word, no path - the file itself is named in the chat line
        assertEquals("Success", answer);
        assertEquals("   1: x\n", readTool.eclipseReadFile(fileName, 0, 0));
        eclipseDeleteResource(fileName);
    }

    // UC-WN-6
    @Test
    public void deleteExactPathAnswersSuccessWord() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN the model already hands over the exact path the tool will use
        tool.setCurrentProject(project);
        var fileName = "/test_project/deleteExact_" + System.nanoTime() + ".txt";
        eclipseWriteFile(fileName, "x");

        // WHEN the delete goes through
        var answer = tool.eclipseDeleteResource(fileName);

        // THEN one short word, no path — the path is in the chat line. Literal on purpose: it pins the word
        // the model reads, not the constant that answers a void tool.
        assertEquals("Success", answer);
        assertFalse("the path does not belong in the answer:\n" + answer, answer.contains(fileName));
    }

    /**
     * A refusal of this family throws instead of answering a text
     * (org.sterl.llmpeon/docs/eclipse-workspace-write-file-tool.md, „Eine Absage wirft jedes
     * Schreib-Werkzeug"). No UC marker: no UC heading fixes the throw.
     */
    @Test
    public void deleteMissingResourceThrows() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        tool.setCurrentProject(project);
        var missing = "/test_project/deleteMissing_" + System.nanoTime() + ".txt";

        // WHEN nothing stands at the asked path
        var failure = assertThrows(IllegalArgumentException.class, () -> tool.eclipseDeleteResource(missing));

        // THEN the refusal says what it could not delete, and why nothing was found
        assertTrue("expected the path in:\n" + failure.getMessage(),
                failure.getMessage().contains("Cannot delete unknown resource in eclipse " + missing));
        assertTrue("expected the generic diagnosis in:\n" + failure.getMessage(),
                failure.getMessage().contains("No resource at that path"));
    }
}
