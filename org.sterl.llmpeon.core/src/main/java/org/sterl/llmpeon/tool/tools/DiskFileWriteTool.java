package org.sterl.llmpeon.tool.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jspecify.annotations.Nullable;
import org.sterl.llmpeon.shared.AiMonitor.AiFileUpdate;
import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.FileLines;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.QualifiedPathValidator;
import org.sterl.llmpeon.shared.StringUtil;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class DiskFileWriteTool extends AbstractTool {

    private Path workingDir;

    public DiskFileWriteTool(Path workingDir) {
        setWorkingDir(workingDir);
    }
    
    public DiskFileWriteTool(String workingDir) {
        setWorkingDir(workingDir);
    }

    @Override
    public boolean isEditTool() { return true; }

    public void setWorkingDir(Path workingDir) {
        this.workingDir = workingDir.toAbsolutePath().normalize();
    }
    
    public void setWorkingDir(String workingDir) {
        if (workingDir == null) return;
        setWorkingDir(Path.of(workingDir));
    }

    public Path getWorkingDir() {
        return workingDir;
    }

    private volatile @Nullable Runnable afterWrite;

    /**
     * Callback fired after every successful mutating tool call — never on
     * failure (R15: e.g. refresh the skill view after a scaffold write).
     */
    public void setAfterWrite(@Nullable Runnable afterWrite) {
        this.afterWrite = afterWrite;
    }

    private void fireAfterWrite() {
        var hook = afterWrite;
        if (hook != null) hook.run();
    }

    @Tool("Write file. Creates parent dirs and overwrites if exists.")
    public void diskWriteFile(@P(name = "filePath") String filePath, @P(name = "content") String content) {
        ArgsUtil.requireNonBlank(filePath, "filePath");
        ArgsUtil.requireNonNull(content, "content");

        Path resolved = resolve(filePath);
        if (resolved == null) {
            throw new IllegalArgumentException("Cannot resolve path: " + filePath);
        }

        try {
            boolean existed = Files.exists(resolved);
            String oldContent = existed ? Files.readString(resolved) : "";
            Files.createDirectories(resolved.getParent());
            Files.writeString(resolved, content);

            monitor.onFileUpdate(new AiFileUpdate(workingDir.relativize(resolved).toString(), oldContent, content));

            onTool((existed ? "Updated" : "Created") + " file: " + resolved);
            fireAfterWrite();
        } catch (IOException e) {
            throw new RuntimeException("Failed to write " + filePath, e);
        }
    }

    /**
     * Returns the message instead of nothing: for a void tool langchain4j answers the model with the
     * literal "Success", which would hide every entry the run left behind (R-SH-2).
     */
    @Tool("Delete file or directory recursively.")
    public String diskDeleteFile(@P(name = "filePath") String filePath) {
        ArgsUtil.requireNonBlank(filePath, "filePath");

        Path resolved = resolve(filePath);
        if (resolved == null || !Files.exists(resolved)) {
            throw new IllegalArgumentException("File not found: `" + filePath + "` maybe already deleted?");
        }

        var run = FileUtils.deleteRecursively(resolved);
        // never the word "Deleted" while entries stand there - the model acts on this message (R-SH-2)
        String message;
        if (!run.enumerated()) {
            message = "Cannot delete " + resolved + " — " + run.reasonLabel(); // nothing listed, so nothing counted
        } else if (run.fullyDeleted()) {
            message = "Deleted: " + resolved;
        } else {
            message = "Blocked: " + run.blocked() + " — " + run.reasonLabel() // the fixable finding, with its reason
                    + " (deleted " + run.deleted() + " of " + run.found() + " entries under " + resolved + ")";
        }
        onTool(message);
        fireAfterWrite();
        return message;
    }
    
    @Tool("Replace a single line by 1-based line number. newContent may span multiple lines.")
    public void diskReplaceLines(
            @P(name = "filePath") String filePath,
            @P(name = "line", description = "line to replace (1-based)") Integer line,
            @P(name = "newContent") String newContent) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        ArgsUtil.requireNonNull(line, "line");
        ArgsUtil.requireNonNull(newContent, "newContent");

        Path resolved = requireRegularFile(filePath);
        try {
            String content = Files.readString(resolved);
            String newFullContent = FileLines.replaceLines(content, line, line, newContent);
            Files.writeString(resolved, newFullContent);
            monitor.onFileUpdate(new AiFileUpdate(workingDir.relativize(resolved).toString(), content, newFullContent));
            fireAfterWrite();
        } catch (IOException e) {
            throw new RuntimeException("Failed to edit " + filePath, e);
        }
    }

    @Tool("Replace exact, whitespace-sensitive occurrences in a file. oldString must uniquely identify the target in its line context; if it matches multiple locations, all are replaced. Min 3 non-whitespace chars; reports count. newString=null deletes.")
    public String diskEditFile(@P(name = "filePath") String filePath, 
            @P(description = "exact string to replace", name = "oldString") String oldString, 
            @P(name = "newString", required = false) String newString) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        if (newString == null) newString = "";

        Path resolved = requireRegularFile(filePath, ". Use searchDiskFiles to find the correct path.");

        try {
            String content = Files.readString(resolved);
            var edit = FileUtils.applyEdit(filePath, content, oldString, newString);
            Files.writeString(resolved, edit.content());

            var result = new AiFileUpdate(workingDir.relativize(resolved).toString(), content, edit.content());
            monitor.onFileUpdate(result);

            fireAfterWrite();
            var verb = newString.isEmpty() ? "deleted" : "replaced";
            return verb + " " + edit.count() + " occurrence(s) in " + resolved;
        } catch (IOException e) {
            throw new RuntimeException("Failed to edit " + filePath, e);
        }
    }

    @Tool("Rename or move a file or directory. Creates target parent folders. Paths must be absolute.")
    public String diskRenameResource(
            @P(name = "sourcePath", description = "absolute source path") String sourcePath,
            @P(name = "targetPath", description = "absolute target path") String targetPath) {

        ArgsUtil.requireNonBlank(sourcePath, "sourcePath");
        ArgsUtil.requireNonBlank(targetPath, "targetPath");
        QualifiedPathValidator.requireQualifiedDisk("Rename", sourcePath);
        QualifiedPathValidator.requireQualifiedDisk("Rename", targetPath);

        Path source = resolve(sourcePath);
        if (source == null || !Files.exists(source)) {
            throw new IllegalArgumentException("Not found: " + sourcePath);
        }
        Path target = resolve(targetPath);
        if (target == null) {
            throw new IllegalArgumentException("Cannot resolve path: " + targetPath);
        }
        if (Files.exists(target)) {
            throw new IllegalArgumentException("Target already exists: " + targetPath);
        }
        try {
            if (target.getParent() != null) Files.createDirectories(target.getParent());
            Files.move(source, target);
            var result = "Renamed " + source + " -> " + target;
            onTool(result + " " + StringUtil.charsSuffix(result));
            fireAfterWrite();
            return result;
        } catch (IOException e) {
            throw new RuntimeException("Failed to rename " + sourcePath + " -> " + targetPath, e);
        }
    }

    @Tool("Copy a file to a new location. Creates target parent folders. The original is kept; no overwrite. Paths must be absolute.")
    public String diskCopyFile(
            @P(name = "sourcePath", description = "absolute source path") String sourcePath,
            @P(name = "targetPath", description = "absolute target path") String targetPath) {

        ArgsUtil.requireNonBlank(sourcePath, "sourcePath");
        ArgsUtil.requireNonBlank(targetPath, "targetPath");
        QualifiedPathValidator.requireQualifiedDisk("Copy", sourcePath);
        QualifiedPathValidator.requireQualifiedDisk("Copy", targetPath);

        Path source = resolve(sourcePath);
        if (source == null) {
            throw new IllegalArgumentException("Cannot resolve path: " + sourcePath);
        }
        Path target = resolve(targetPath);
        if (target == null) {
            throw new IllegalArgumentException("Cannot resolve path: " + targetPath);
        }
        FileUtils.copy(source, target);
        var result = "Copied " + source + " -> " + target;
        onTool(result + " " + StringUtil.charsSuffix(result));
        fireAfterWrite();
        return result;
    }

    @Tool("Insert text into a file at a specific position. Omit afterLine to append at end. 0 inserts before the first line (prepend). 1..n inserts after that line.")
    public void diskInsertLines(
            @P(name = "filePath") String filePath,
            @P(description = "1-based line to insert after; omit to append, 0 to prepend",
               name = "afterLine", required = false) Integer afterLine,
            @P(description = "text to insert (may span multiple lines)", name = "newContent") String newContent) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        ArgsUtil.requireNonNull(newContent, "newContent");

        Path resolved = requireRegularFile(filePath);
        try {
            String content = Files.readString(resolved);
            String newFullContent = FileLines.insertLines(content, afterLine, newContent);
            Files.writeString(resolved, newFullContent);
            monitor.onFileUpdate(new AiFileUpdate(workingDir.relativize(resolved).toString(), content, newFullContent));
            fireAfterWrite();
        } catch (IOException e) {
            throw new RuntimeException("Failed to edit " + filePath, e);
        }
    }

    private Path requireRegularFile(String filePath) {
        return requireRegularFile(filePath, "");
    }

    private Path requireRegularFile(String filePath, String hintSuffix) {
        Path resolved = resolve(filePath);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            throw new IllegalArgumentException("File not found: " + filePath + hintSuffix);
        }
        return resolved;
    }

    private Path resolve(String path) {
        validateWrite(path);
        return FileUtils.resolve(workingDir, path);
    }
}
