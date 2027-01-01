
package org.sterl.llmpeon.parts.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceVisitor;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.ILog;
import org.eclipse.core.runtime.IProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.jface.text.IDocument;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.texteditor.IDocumentProvider;
import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.FileLines;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.StringMatcher;
import org.sterl.llmpeon.shared.StringUtil;
import org.sterl.llmpeon.tool.AiReponseBuilder;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class EclipseWorkspaceReadFileTool extends AbstractEclipseTool {

    private static final int MAX_LIMIT = 500;

    private static final ILog LOG = Platform.getLog(EclipseWorkspaceReadFileTool.class);

    /** Seam for the workspace refresh of {@code eclipseList}, production is {@code IResource::refreshLocal}. */
    @FunctionalInterface
    public interface Refresh {
        void apply(IResource resource, int depth, IProgressMonitor monitor) throws CoreException;
    }

    private volatile IProject currentProject;
    private final Refresh refresh;

    public EclipseWorkspaceReadFileTool() {
        this(IResource::refreshLocal);
    }

    /** Test seam — the refresh failure of {@code eclipseList} is unreachable through the real API. */
    public EclipseWorkspaceReadFileTool(Refresh refresh) {
        this.refresh = refresh;
    }

    public void setCurrentProject(IProject currentProject) {
        this.currentProject = currentProject;
    }

    @Override
    public boolean isEditTool() {
        return false;
    }

    @Tool("Open a workspace file, not directory, in the Eclipse editor to show it to the user e.g. a plan or summary.")
    public String eclipseOpenFileInEditor(@P(description = "workspace-relative path", name = "filePath") String filePath) {
        ArgsUtil.requireNonBlank(filePath, "filePath");
        var resource = EclipseUtil.resolveInEclipse(filePath, Optional.ofNullable(currentProject));
        if (resource.isEmpty()) {
            onProblem("No eclipse file found for " + filePath);
            return "Cannot open: no file found at '" + filePath + "'."
                    + EclipseUtil.unresolvedHint(filePath, Optional.ofNullable(currentProject));
        }
        var r = resource.get();
        if (!(r instanceof IFile file)) {
            onProblem("Path is not a file: " + filePath);
            return "Cannot open editor: '" + filePath + "' is a directory, not a file.";
        }
        try {
            PlatformUI.getWorkbench().getDisplay().asyncExec(() -> EclipseUtil.openInEditor(file));
            var via = EclipseUtil.resolvedViaNote(filePath, file);
            String result = "Opened: " + filePath + (via.isEmpty() ? "" : " — " + via);
            onTool("Opened file in editor: " + filePath + " " + StringUtil.charsSuffix(result));
            return result;
        } catch (Exception e) {
            throw new RuntimeException("Could not open editor for " + filePath, e);
        }
    }
    
    @Tool("Reads the content of current open eclipse workspace file by the user - may be different to the file as it can contain unsaved user edits.")
    public String eclipseReadOpenFile() {
        
        final CompletableFuture<String> result = EclipseUtil.runInUiThread(() -> {
            var e = EclipseUtil.getOpenEditor();
            onTool("Reading open editor");
            if (e.isEmpty()) return "Nothing currently open.";
            var text = EclipseUtil.getTextEditor(e.get());
            IDocumentProvider provider = text.getDocumentProvider();
            IDocument document = provider.getDocument(text.getEditorInput());
            return document.get();
        });
        return EclipseUtil.await(result, EclipseUtil.UI_CALL_TIMEOUT, "reading the open editor");

    }

    public static final String READ_ECLIPSE_FILE_TOOL = "eclipseReadFile";
    @Tool(name = READ_ECLIPSE_FILE_TOOL, value = "Read a file from the Eclipse workspace (not disk). startLine/endLine for partial reads.")
    public String eclipseReadFile(
            @P(description = "workspace-relative path", name = "filePath") String filePath,
            @P(description = "first line, 1-based; 0 = file start", required = false, name = "startLine") Integer startLine,
            @P(description = "last line, 1-based; 0 = file end", required = false, name = "endLine") Integer endLine) {
        
        ArgsUtil.requireNonBlank(filePath, "filePath");
        
        if (startLine == null) startLine = 0;
        if (endLine == null) endLine = 0;

        var file = EclipseUtil.resolveInEclipse(filePath, Optional.ofNullable(currentProject));
        if (file.isPresent() && file.get() instanceof IFile f) {
            var lines = "";
            if (startLine > 0 && endLine > 0) lines = " from " + startLine + " to " + endLine;
            String content;
            try {
                content = f.readString();
            } catch (CoreException e) {
                throw new IllegalArgumentException(e.getMessage(), e);
            }
            var via = EclipseUtil.resolvedViaNote(filePath, f);
            String result = FileLines.extract(content, startLine, endLine)
                    + (via.isEmpty() ? "" : System.lineSeparator() + System.lineSeparator() + via);
            onTool("📄 Reading eclipse" + lines + " file " + filePath + " " + StringUtil.charsSuffix(result));
            return result;
        }
        onProblem("No eclipse file found for " + filePath);
        var missText = "No eclipse file found for '" + filePath + "'."
                + EclipseUtil.unresolvedHint(filePath, Optional.ofNullable(currentProject));
        var suggestion = AiReponseBuilder.readMissSuggestion(
                filePath, "eclipseSearchFiles",
                (segment, limit) -> searchFiles(segment, null, limit).paths(),
                e -> ExceptionUtil.findCause(e, org.eclipse.core.runtime.OperationCanceledException.class) != null);
        return missText + suggestion.appendix();
    }

    public static final String READ_ECLIPSE_PICTURE_TOOL = "eclipseReadPicture";
    @Tool(name = READ_ECLIPSE_PICTURE_TOOL, value = "Load a picture from the Eclipse workspace; you see it in the next user message. png, jpg, jpeg, gif, webp, max 4 MB.")
    public String eclipseReadPicture(
            @P(description = "workspace-relative path", name = "filePath") String filePath) {

        ArgsUtil.requireNonBlank(filePath, "filePath");

        var file = EclipseUtil.resolveInEclipse(filePath, Optional.ofNullable(currentProject));
        if (file.isPresent() && file.get() instanceof IFile f) {
            var location = f.getLocation();
            if (location == null) {
                onProblem("No local file for " + filePath);
                return "Cannot load picture: '" + filePath + "' has no local file.";
            }
            return attachPicture(location.toFile().toPath(), JdtUtil.pathOf(f));
        }
        onProblem("No eclipse file found for " + filePath);
        return "No eclipse file found for '" + filePath + "'."
                + EclipseUtil.unresolvedHint(filePath, Optional.ofNullable(currentProject));
    }

    protected record SearchResult(List<String> paths, String emptySuffix) {}

    protected SearchResult searchFiles(String query, String projectName, int limit) {
        final var matcher = StringMatcher.wildCardMatcher(query);
        final Map<String, EclipseUtil.ProjectPathEntry> matches = new LinkedHashMap<>();

        var project = EclipseUtil.findOpenProject(projectName);
        var scope = project.map(List::of)
                .orElseGet(() -> EclipseUtil.openProjectsPreferring(currentProject));
        var refreshTargets = new ArrayList<IProject>();
        project.ifPresentOrElse(refreshTargets::add, () -> {
            if (currentProject != null && currentProject.isOpen()) refreshTargets.add(currentProject);
        });
        searchScope(scope, matcher, limit, matches);
        if (matches.isEmpty() && !refreshTargets.isEmpty()) {
            refreshScope(refreshTargets);
            searchScope(scope, matcher, limit, matches);
        }

        String suffix = null;
        if (matches.isEmpty()) {
            var searchedScope = project.map(IProject::getName)
                    .orElse("all open projects (" + scope.size() + ")");
            suffix = "Searched: " + searchedScope + " · pattern: " + matcher.getPattern() + "\n"
                    + "Use findJavaType for Java classes or " + LIST_WORKSPACE_NAME + " to explore the project structure. Try a wildcard e.g. *folder*FileName*.java or grepWorkspaceFiles for content search.";
        }
        var paths = new ArrayList<String>(matches.size());
        for (var entry : matches.values()) paths.add(entry.path());
        return new SearchResult(paths, suffix);
    }

    @Tool("Find any files workspace-wide by name (*, ? wildcard supported). Default file-path finder.")
    public String eclipseSearchFiles(
            @P(description = "file name query - only *, ? wildcard is supported.", name = "query")
            String query,
            @P(name = "projectName", required = false) 
            String projectName,
            @P(description = "max results to return. Default 100, max 500.", required = false, name = "limit") 
            Integer inLimit) {

        ArgsUtil.requireNonBlank(query, "query");
        if (inLimit == null) inLimit = 100;
        if (inLimit == 0) inLimit = MAX_LIMIT;
        final int limit = Math.max(1, Math.min(inLimit, MAX_LIMIT));

        query = FileUtils.normalizePath(query);
        var result = searchFiles(query, projectName, limit);
        String response = AiReponseBuilder.searchComplete(result.paths(), limit, result.emptySuffix());
        onTool("Search workspace " + StringUtil.trimToEmpty(projectName) + " for " + query 
                + " returned " + result.paths().size() + " results." + " " + StringUtil.charsSuffix(response));
        return response;
    }

    private void searchScope(List<IProject> scope, StringMatcher matcher, int limit,
            Map<String, EclipseUtil.ProjectPathEntry> results) {
        for (IProject project : scope) {
            searchProjectFor(project, matcher, limit, results);
            if (results.size() >= limit) break;
        }
    }

    protected void refreshScope(List<IProject> scope) {
        try {
            for (IProject project : scope) {
                project.refreshLocal(IResource.DEPTH_INFINITE, getProgressMonitor());
            }
        } catch (CoreException e) {
            LOG.warn("Failed to refresh search scope", e);
        }
    }

    private void searchProjectFor(IProject project, StringMatcher matcher, int limit,
            Map<String, EclipseUtil.ProjectPathEntry> results) {
        try {
            project.accept(new IResourceVisitor() {
                @Override
                public boolean visit(IResource resource) {
                    if (results.size() >= limit) return false;
                    if (resource.isDerived()) return false;
                    if (resource.getType() == IResource.FILE) {
                        var file = JdtUtil.pathOf(resource);
                        var match = matcher.match(file)
                                || matcher.match(resource.getName());

                        if (match && isNotDerived(file)) {
                            var key = EclipseUtil.diskDedupKey(resource);
                            results.put(key, EclipseUtil.mostSpecificEntry(
                                    results.get(key), new EclipseUtil.ProjectPathEntry(file, project)));
                        }
                    }
                    return true;
                }
            });
        } catch (CoreException e) {
            throw new RuntimeException(e);
        }
    }

    public static final String LIST_WORKSPACE_NAME = "eclipseList";
    @Tool(name = LIST_WORKSPACE_NAME, value = "List workspace directory/projects (non-recursive). Empty path lists all projects.")
    public String eclipseList(
            @P(description = "workspace-relative path, e.g. '/MyProject/src'", required = false, name = "path") 
            String path) {

        // root: list open projects
        if (path == null || path.isBlank() || path.length() == 1) {
            var t = new EclipseBuildTool();
            t.withToolRequest(request);
            return t.eclipseListAllOpenProjects();
        }

        var resource = EclipseUtil.resolveInEclipse(path, Optional.ofNullable(currentProject));
        if (resource.isEmpty()) {
            throw new IllegalArgumentException("Directory not found: " + path
                    + EclipseUtil.unresolvedHint(path, Optional.ofNullable(currentProject)));
        }

        var res = resource.get();
        if (!(res instanceof IContainer container)) {
            onProblem("Cannot list a file " + path);
            return path + " is a file, not a directory. Use readWorkspaceFile to read it.";
        }

        try {
            var refreshNote = refreshListing(container);
            var entries = new ArrayList<String>();
            for (IResource member : container.members()) {
                if (member.isDerived()) continue;
                String pathToAdd = JdtUtil.pathOf(member);
                if (isNotDerived(pathToAdd)) {
                    String prefix = (member.getType() == IResource.FILE) ? "[FILE] " : "[DIR] ";
                    String size = member.getType() == IResource.FILE && member.getLocation() != null
                            ? FileUtils.sizeSuffix(member.getLocation().toFile().toPath()) : "";
                    entries.add(prefix + pathToAdd + size);
                }
            }
            var header = new ArrayList<String>();
            var via = EclipseUtil.resolvedViaNote(path, container);
            if (!via.isEmpty()) header.add(via);
            refreshNote.ifPresent(header::add);
            var entriesText = entries.isEmpty() ? "Directory is empty: " + path : String.join("\n", entries);
            String result = header.isEmpty()
                    ? entriesText
                    : String.join(System.lineSeparator(), header) + System.lineSeparator() + entriesText;
            onTool("List directories for " + path + " found " + entries.size() + " elements." + " " + StringUtil.charsSuffix(result));
            return result;
        } catch (CoreException e) {
            throw new RuntimeException("Failed to list " + path, e);
        }
    }

    /**
     * A file written past the workspace tree (disk tool, shell, another editor) is invisible to
     * {@code members()} until the folder is refreshed — listing without it is a false negative, the
     * most expensive tool error of this repo. DEPTH_ONE: the listing is non-recursive, so the
     * immediate children are exactly what has to be in sync.
     * <p>
     * A failed refresh never passes silently: the returned note names the limitation in the result
     * (the listing may be incomplete) and {@code onProblem} carries path and cause. A user Stop is
     * deliberately not covered here — {@code OperationCanceledException} is a RuntimeException and
     * runs through untouched.
     */
    private Optional<String> refreshListing(IContainer container) {
        try {
            refresh.apply(container, IResource.DEPTH_ONE, getProgressMonitor());
            return Optional.empty();
        } catch (CoreException e) {
            onProblem("Refresh failed for " + JdtUtil.pathOf(container) + " " + e.getMessage());
            return Optional.of(
                    "(refresh failed — files written outside Eclipse may be missing from this listing)");
        }
    }
}
