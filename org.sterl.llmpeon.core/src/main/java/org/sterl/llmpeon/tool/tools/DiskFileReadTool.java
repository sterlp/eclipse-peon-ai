package org.sterl.llmpeon.tool.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.FileLines;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.StringMatcher;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.tool.AiReponseBuilder;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class DiskFileReadTool extends AbstractTool {

    private Path workingDir;

    public DiskFileReadTool(Path workingDir) {
        setWorkingDir(workingDir);
    }
    
    public DiskFileReadTool(String workingDir) {
        setWorkingDir(workingDir);
    }

    @Override
    public boolean isEditTool() { return false; }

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

    @Tool("Read a file from disk (not Eclipse workspace). startLine/endLine for partial reads.")
    public String diskReadFile(
            @P(name = "filePath") String filePath,
            @P(description = "first line to read (1-based). 0 = start of file.", required = false, name = "startLine") 
            Integer startLine,
            @P(description = "last line to read (1-based). 0 = end of file.", required = false, name = "endLine") 
            Integer endLine) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        if (startLine == null) startLine = 0;
        if (endLine == null) endLine = 0;

        Path resolved = resolve(filePath);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            String missText = "File not found: " + filePath + " also not in " + workingDir;
            var suggestion = AiReponseBuilder.readMissSuggestion(
                    filePath, "diskSearchFiles", this::searchFiles, null);
            missText += suggestion.appendix();
            if (suggestion.searchFailure() != null) {
                throw new IllegalArgumentException(missText, suggestion.searchFailure());
            }
            throw new IllegalArgumentException(missText);
        }

        try {
            var lines = "";
            if (startLine > 0 && endLine > 0) lines = " from " + startLine + " to " + endLine;
            String content = Files.readString(resolved);
            String result = FileLines.extract(content, startLine, endLine);
            onTool("📄 Reading " + lines + " file " + filePath + " " + StringUtil.charsSuffix(result));
            return result;
        } catch (IOException e) {
            throw new RuntimeException("Failed to read " + filePath, e);
        }
    }

    @Tool("Load a picture from disk; you see it in the next user message. png, jpg, jpeg, gif, webp, max 4 MB.")
    public String diskReadPicture(@P(name = "filePath") String filePath) {
        ArgsUtil.requireNonBlank(filePath, "filePath");

        Path resolved = resolve(filePath);
        if (resolved == null || !Files.isRegularFile(resolved)) {
            throw new IllegalArgumentException("File not found: " + filePath + " also not in " + workingDir);
        }
        return attachPicture(resolved);
    }

    @Tool("Find files by name pattern (*, ?), recursive in working directory. limit caps results.")
    public String diskSearchFiles(
            @P(description = "file name query - only *, ? wildcard is supported.", name = "query") String query,
            @P(description = "Optional: max results to return. 0 = unlimited. Default 50.", name = "limit") Integer limit) {

        if (limit == null) limit = 50;
        ArgsUtil.requireNonBlank(query, "query");

        var matches = searchFiles(query, limit);

        String suffix = null;
        if (matches.isEmpty()) {
            suffix =  "Use " + LIST_DISK_NAME + " to explore the project structure.";
        }
        String result = AiReponseBuilder.searchComplete(matches, limit, suffix);
        onTool("Found " + matches.size() + " files in " + workingDir + " for '" + query + "'." + " " + StringUtil.charsSuffix(result));
        return result;
    }

    protected List<String> searchFiles(String query, int limit) {
        var matcher = StringMatcher.wildCardMatcher(FileUtils.normalizePath(query));
        var matches = new ArrayList<String>();
        try (var walk = Files.walk(workingDir)) {
            var stream = walk.filter(Files::isRegularFile)
                .filter(p -> matcher.match(p.getFileName().toString())
                        || matcher.match(FileUtils.normalizePath(p.toAbsolutePath().toString())));
            if (limit > 0) stream = stream.limit(limit);
            stream.forEach(p -> matches.add(p.toAbsolutePath().toString()));
        } catch (IOException e) {
            throw new RuntimeException("Failed to search in " + workingDir, e);
        }
        return matches;
    }

    public static final String LIST_DISK_NAME = "diskListDirectory";
    @Tool(name = LIST_DISK_NAME, value = "List directory contents on disk (non-recursive). Empty path = working directory root.")
    public String diskListDirectory(
            @P(description = "Empty or '/' lists working dir root.", name = "path", required = false) 
            String path) {

        Path dir;
        if (path == null || path.isBlank() || path.length() == 1) {
            dir = workingDir;
        } else {
            dir = resolve(path);
        }
        if (dir == null || !Files.isDirectory(dir)) {
            throw new IllegalArgumentException("Directory not found: " + path);
        }

        var entries = new ArrayList<String>();
        try (var stream = Files.list(dir)) {
            stream.sorted().forEach(p -> {
                String prefix = Files.isDirectory(p) ? "[DIR] " : "[FILE] ";
                String size = Files.isDirectory(p) ? "" : FileUtils.sizeSuffix(p);
                entries.add(prefix + p.toAbsolutePath() + size);
            });
        } catch (IOException e) {
            throw new RuntimeException("Failed to list " + dir, e);
        }

        String result = entries.isEmpty()
                ? "Directory is empty: " + dir
                : String.join("\n", entries);
        onTool("List directory " + dir + " with " + entries.size() + " elements" + " " + StringUtil.charsSuffix(result));
        return result;
    }

    private Path resolve(String path) {
        return FileUtils.resolve(workingDir, path);
    }
}