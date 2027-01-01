package org.sterl.llmpeon.parts.shared;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.eclipse.core.resources.IContainer;
import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IResourceVisitor;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IAdaptable;
import org.eclipse.core.runtime.IPath;
import org.eclipse.jdt.core.IClassFile;
import org.eclipse.jdt.core.ICompilationUnit;
import org.eclipse.jdt.core.IJavaElement;
import org.eclipse.jdt.core.IJavaProject;
import org.eclipse.jface.text.IDocument;
import org.eclipse.jface.viewers.IStructuredSelection;
import org.eclipse.jface.viewers.ITreeSelection;
import org.eclipse.swt.widgets.Display;
import org.eclipse.swt.widgets.Widget;
import org.eclipse.ui.IEditorInput;
import org.eclipse.ui.IEditorPart;
import org.eclipse.ui.IWorkingSet;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.ide.IDE;
import org.eclipse.ui.part.MultiPageEditorPart;
import org.jspecify.annotations.Nullable;
import org.eclipse.ui.texteditor.IDocumentProvider;
import org.eclipse.ui.texteditor.ITextEditor;
import org.jspecify.annotations.NonNull;
import org.sterl.llmpeon.exception.ExceptionUtil;
import org.sterl.llmpeon.shared.AiMonitor.AiFileUpdate;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.StringUtil;

import jakarta.annotation.Nonnull;

public class EclipseUtil {
    // TODO move to EclipseUiUtil
    public static void runInUiThread(Widget parent, Runnable fn) {
        if (parent == null || parent.isDisposed())
            return;
        if (Display.getCurrent() == parent.getDisplay()) {
            fn.run();
            return;
        }
        parent.getDisplay().asyncExec(() -> {
            if (parent.isDisposed())
                return;
            fn.run();
        });
    }
    
    public static <T> CompletableFuture<T> runInUiThread(Supplier<T> fn) {
        final var result = new CompletableFuture<T>();
        var display = PlatformUI.getWorkbench().getDisplay();
        if (Display.getCurrent() == display) {
            complete(result, fn);
        } else {
            display.asyncExec(() -> complete(result, fn));
        }
        return result;
    }

    private static <T> void complete(CompletableFuture<T> result, Supplier<T> fn) {
        try {
            result.complete(fn.get());
        } catch (Exception e) {
            result.completeExceptionally(e);
        }
    }

    /** One behaviour, one implementation: the single UI-call time limit of the plugin. */
    public static final Duration UI_CALL_TIMEOUT = Duration.ofMinutes(2);

    /**
     * Waits for a UI-thread result and rethrows the real cause — a failed future yields the
     * throwable the UI runnable threw (future envelopes stripped), and "Timeout" is claimed
     * only for a genuine {@link TimeoutException}. A pure envelope chain without a bottom cause
     * yields an {@link IllegalStateException} that names the waited action — never an envelope
     * class name. A {@link java.util.concurrent.CancellationException} passes through unwrapped
     * (never swallowed).
     */
    public static <T> T await(CompletableFuture<T> future, Duration timeout, String what) {
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            var cause = ExceptionUtil.unwrap(e);
            if (cause == null || cause instanceof ExecutionException || cause instanceof CompletionException) {
                // pure envelope chain — nothing real to surface; no envelope class name may reach the caller
                throw new IllegalStateException(what + " failed: the UI call ended without a root cause", e);
            }
            if (cause instanceof Error err) throw err;
            if (cause instanceof RuntimeException re) throw re;
            throw new IllegalStateException(what + " failed: " + cause, cause);
        } catch (TimeoutException e) {
            throw new IllegalStateException("Timeout after " + format(timeout) + " while " + what, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while " + what, e);
        }
    }

    private static String format(Duration d) {
        return d.toMillis() >= 1000 ? d.toSeconds() + " s" : d.toMillis() + " ms";
    }

    public static Path workspacePath() {
        var root = ResourcesPlugin.getWorkspace().getRoot();
        IPath loc = root.getRawLocation();
        if (loc == null) {
            loc = root.getLocation();
        }
        if (loc == null) {
            throw new IllegalStateException(
                    "Workspace root has no filesystem location");
        }
        return loc.toFile().toPath();
    }
    
    /**
     * Run in UI Thread!!
     */
    public static Optional<IEditorPart> getOpenEditor() {
        if (!PlatformUI.isWorkbenchRunning()) return Optional.empty();

        var aww = PlatformUI.getWorkbench().getActiveWorkbenchWindow();
        if (aww == null) return Optional.empty();
        var ap = aww.getActivePage();
        if (ap == null) return Optional.empty();
        return Optional.ofNullable(ap.getActiveEditor());
    }
    
    @Nonnull
    public static ITextEditor getTextEditor(IEditorPart editor) {
        if (editor instanceof ITextEditor text) {
            return text;
        } else if (editor instanceof MultiPageEditorPart multiPage) {
            // getAdapter is @NonNull-annotated but may return null at runtime; Optional keeps the null path.
            var textEditor = Optional.ofNullable(multiPage.getAdapter(ITextEditor.class))
                    .orElseThrow(() -> new IllegalArgumentException(
                        "MultiPageEditor " + editor.getClass().getName() + " has no ITextEditor adapter. " +
                        "Please switch to the Source tab in the editor."));
            return textEditor;
        } else {
            throw new IllegalArgumentException(
                "Cannot read from unknown editor " 
                        + editor.getClass().getName()
                        + " (not ITextEditor or MultiPageEditorPart)"
                
            );
        }
    }

    /**
     * Opens the given workspace file in the workbench editor. Must be called
     * from the UI thread. Throws {@link RuntimeException} if the editor cannot
     * be opened. Run in UI Thread.
     * 
     * @return the open {@link IEditorPart}, <code>null</code> if failed to open
     */
    public static IEditorPart openInEditor(IFile file) {
        if (!PlatformUI.isWorkbenchRunning()) return null;
        if (PlatformUI.getWorkbench().getActiveWorkbenchWindow() == null) return null;

        var page = PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage();
        if (page == null || !file.exists()) return null;
        try {
            return IDE.openEditor(page, file, true);
        } catch (Exception e) {
            throw new RuntimeException(
                    "Could not open editor for " + file.getFullPath(), e);
        }
    }
    
    /**
     * Run in UI Thread!!
     */
    @NonNull
    public AiFileUpdate editInEditor(IFile resource, String oldContent, String newContent) {
        IEditorPart editor = openInEditor(resource);
        var path = JdtUtil.pathOf(resource);
        if (editor == null) throw new IllegalArgumentException("Could not open " + path + " no open workbench.");

        IDocumentProvider provider = ((ITextEditor) editor).getDocumentProvider();
        IDocument document = provider.getDocument(editor.getEditorInput());
        
        var oldDoc = document.get();
        var edit = FileUtils.applyEdit(path, oldDoc, oldContent, newContent);
        document.set(edit.content());

        if (!PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().saveEditor(editor, false)) {
            if (!PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().saveEditor(editor, true)) {
                throw new IllegalStateException("Failed to save " + path);
            }
        }
        return new AiFileUpdate(path, oldDoc, edit.content());
    }

    /**
     * Returns {@code true} when the given workspace file is the currently
     * active editor. Must be called from the UI thread.
     */
    public static boolean isOpenInEditor(IFile file) {
        if (file == null)
            return false;
        return getOpenFile().map(file::equals).orElse(false);
    }

    public static IProject firstOpenOrSelectedProject() {
        var openFile = getOpenFile();
        if (openFile.isPresent()) return openFile.get().getProject();
        var open = openProjects();
        return open.isEmpty() ? null : open.getFirst();
    }

    public static Optional<IFile> getOpenFile() {
        var e = getOpenEditor();

        if (e.isPresent()) {
            IEditorInput input = e.get().getEditorInput();

            // Fast path: direct IFile adapter (works for all standard workspace
            // editors)
            // getAdapter is @NonNull-annotated but may return null at runtime; Optional keeps the fallback reachable.
            var file = Optional.ofNullable(input.getAdapter(IFile.class));
            if (file.isPresent()) return file;

            // Fallback: JDT compilation unit (handles linked resources, derived
            // sources, etc.)
            var cu = Optional.ofNullable(e.get().getAdapter(ICompilationUnit.class));
            if (cu.isPresent() && cu.get().getResource() instanceof IFile f) {
                return Optional.of(f);
            }
        }
        return Optional.empty();
    }

    /**
     * Returns the selected element for common structured Eclipse selections.
     */
    public static Optional<Object> selectionElement(Object value) {
        if (value == null) return Optional.empty();
        if (value instanceof ITreeSelection selection) {
            if (selection.isEmpty()) return Optional.empty();
            return Optional.ofNullable(selection.getFirstElement());
        }
        if (value instanceof IStructuredSelection selection) {
            if (selection.isEmpty()) return Optional.empty();
            return Optional.ofNullable(selection.getFirstElement());
        }
        return Optional.of(value);
    }

    /**
     * Resolves common Eclipse selection, JDT, and adaptable objects to a
     * workspace resource.
     */
    public static Optional<IResource> resolveResource(Object value) {
        var element = selectionElement(value);
        if (element.isEmpty())
            return Optional.empty();
        value = element.get();

        if (value instanceof IWorkingSet) return Optional.empty();
        if (value instanceof IResource resource) return Optional.of(resource);
        if (value instanceof ICompilationUnit compilationUnit) {
            return Optional.ofNullable(compilationUnit.getResource());
        }
        if (value instanceof IJavaProject javaProject) {
            return Optional.ofNullable(javaProject.getResource());
        }
        if (value instanceof IClassFile classFile) {
            return Optional.ofNullable(classFile.getResource());
        }
        if (value instanceof IJavaElement javaElement) {
            return Optional.ofNullable(javaElement.getResource());
        }
        if (value instanceof IAdaptable adaptable) {
            // getAdapter is @NonNull-annotated but may return null at runtime; Optional keeps the fallback reachable.
            var resource = Optional.ofNullable(adaptable.getAdapter(IResource.class));
            if (resource.isPresent()) return resource;
            var javaElement = Optional.ofNullable(adaptable.getAdapter(IJavaElement.class));
            if (javaElement.isPresent()) return Optional.ofNullable(javaElement.get().getResource());
        }
        return Optional.empty();
    }

    /**
     * Resolves an absolute disk location back to a workspace resource when
     * Eclipse knows it.
     * <p>
     * Answers the first existing view, which is right for an OS drop — no requested workspace path has to
     * be honoured. Resolving a path the agent was given is {@link #resolveInEclipse(String)}: it owes the
     * deepest view (R-WN-4/D3) and must not reuse this method.
     */
    public static Optional<IResource> resolveResourceFromLocation(String path) {
        if (StringUtil.hasNoValue(path))
            return Optional.empty();
        var root = ResourcesPlugin.getWorkspace().getRoot();
        var uri = Path.of(path).toUri();
        for (var file : root.findFilesForLocationURI(uri)) {
            if (file.exists())
                return Optional.of(file);
        }
        for (IContainer container : root.findContainersForLocationURI(uri)) {
            if (container.exists())
                return Optional.of(container);
        }
        return Optional.empty();
    }

    /**
     * R-WN-5 (org.sterl.llmpeon/docs/workspace-nesting.md): the first segment of a path is the project
     * name and it is matched <em>exactly</em> — a substring match silently hands back the wrong project.
     */
    public static Optional<IProject> findOpenProject(String path) {
        return findProject(projectNameOf(path)).filter(project -> project.isOpen());
    }

    /**
     * R-WN-5 (org.sterl.llmpeon/docs/workspace-nesting.md): why a path could not be resolved, as a sentence
     * to append to the tool's own "not found" line. Never throws, and never empty for a real path — a
     * diagnosis must not turn an error into a crash, and a bare "not found" is a lie when the file does exist.
     * <p>
     * Only a workspace-absolute path is read as naming a project in segment 1. For a path without that
     * leading slash the scope of the call is the only project that can be named (R-WN-7): pass the project
     * the tool resolved against — every tool has one to hand — and without it the diagnosis stays generic,
     * because an invented project name is worse than no diagnosis at all.
     */
    public static String unresolvedHint(String path, Optional<IProject> scopeProject) {
        if (StringUtil.hasNoValue(path))
            return "";
        try {
            return diagnoseUnresolved(path, scopeProject);
        } catch (Exception e) {
            return GENERIC_UNRESOLVED;
        }
    }

    /**
     * R-WN-5: why a project name cannot be used — empty when the project is open, so callers may append
     * it unconditionally. A closed project is reported as closed, not as missing.
     */
    public static String projectHint(String nameOrPath) {
        var name = projectNameOf(nameOrPath);
        if (StringUtil.hasNoValue(name))
            return "";
        var project = findProject(name);
        if (project.isEmpty())
            return unknownProjectMessage(name);
        if (project.get().isOpen())
            return "";
        return "Project '" + project.get().getName() + "' exists but is closed — open it in the Project Explorer first.";
    }

    /**
     * R-WN-4 (org.sterl.llmpeon/docs/workspace-nesting.md): resolving a workspace path into another project's
     * view of the same file has to be named — R-WN-1 forbids a silent re-translation. Empty for an exact hit
     * and for project-relative requests, where another root is the normal case.
     * <p>
     * Empty here does not mean nothing worth saying to every caller: the writing family names a deviation of
     * its own too, the short {@code resolved via <path>} of a request that landed under another root
     * (R-WN-6), which this note has never carried.
     */
    public static String resolvedViaNote(String requestedPath, IResource resolved) {
        if (StringUtil.hasNoValue(requestedPath) || !requestedPath.startsWith("/"))
            return "";
        try {
            var requested = IPath.fromPortableString(requestedPath).makeAbsolute();
            var actual = resolved.getFullPath();
            if (requested.segmentCount() < 2 || requested.equals(actual))
                return "";
            return "resolved via " + actual.toPortableString() + " (the same file seen from another project — "
                    + "the requested path is not in the workspace tree).";
        } catch (Exception e) {
            return "";
        }
    }

    private static final String GENERIC_UNRESOLVED =
            " No resource at that path in the workspace tree — check the path or search for the file name with eclipseSearchFiles.";

    private static String diagnoseUnresolved(String path, Optional<IProject> scopeProject) {
        if (!path.startsWith("/"))
            // R-WN-7: the first segment is a folder of the project this call searched in, not a project
            // name — so the scope is named (it is a fact the caller can check), and only where there was no
            // scope at all does the diagnosis stay with the generic help
            return scopeProject
                    .map(scope -> " Searched in project '" + scope.getName() + "' —" + GENERIC_UNRESOLVED)
                    .orElse(GENERIC_UNRESOLVED);
        var name = projectNameOf(path);
        if (StringUtil.hasNoValue(name))
            return GENERIC_UNRESOLVED;
        var project = findProject(name);
        if (project.isEmpty())
            return " " + unknownProjectMessage(name);

        var hints = new ArrayList<String>();
        if (!project.get().isOpen()) {
            hints.add("The path is inside project '" + name
                    + "', which exists but is closed — its files are not part of the workspace tree."
                    + " Ask the user to open the project (or read the file with the disk tools).");
        } else {
            // R-WN-4: a readable view of the same Disk file is now resolved instead of being reported here,
            // so what can be left for an open project is a Disk file the tree does not know yet. For a
            // closed project refresh is not the fix — its files are only hidden.
            var disk = diskLocationOf(project.get(), IPath.fromPortableString(path));
            if (disk.isPresent() && Files.isReadable(disk.get()))
                hints.add("The path exists on disk ('" + disk.get()
                        + "') but is not in the workspace tree — run eclipseRefreshProject for '" + name
                        + "', or read it with the disk tools.");
        }
        if (hints.isEmpty())
            hints.add(GENERIC_UNRESOLVED.strip());
        return " " + String.join(" ", hints);
    }

    /** The disk file a workspace path points at, when its project has a known absolute location. */
    private static Optional<Path> diskLocationOf(IProject project, IPath workspacePath) {
        var location = projectRootLocation(project);
        if (location == null)
            return Optional.empty();
        var rest = workspacePath.removeFirstSegments(1);
        var disk = rest.segmentCount() == 0 ? location : location.append(rest);
        return Optional.of(Path.of(disk.toOSString()));
    }

    private static String unknownProjectMessage(String name) {
        return "No project named '" + name + "' exists in this workspace. Open projects: " //
                + openProjectsNames() + ".";
    }

    /** Project for an exact project name; empty when no such project exists (closed included). */
    private static Optional<IProject> findProject(String name) {
        if (StringUtil.hasNoValue(name))
            return Optional.empty();
        var project = ResourcesPlugin.getWorkspace().getRoot().getProject(name);
        return project.exists() ? Optional.of(project) : Optional.empty();
    }

    /** First path segment — the only form {@code IWorkspaceRoot.getProject(String)} accepts, null if none. */
    private static String projectNameOf(String nameOrPath) {
        if (StringUtil.hasNoValue(nameOrPath))
            return null;
        return IPath.fromPortableString(nameOrPath).segment(0);
    }

    public static List<IProject> openProjects() {
        var result = new ArrayList<IProject>();
        for (IProject p : ResourcesPlugin.getWorkspace().getRoot()
                .getProjects()) {
            if (!p.isOpen())
                continue;
            result.add(p);
        }
        return result;
    }

    public static List<IProject> openProjectsPreferring(@Nullable IProject selected) {
        var result = openProjects();
        if (selected != null && selected.isOpen() && result.remove(selected)) {
            result.add(0, selected);
        }
        return result;
    }

    public static String openProjectsNames() {
        return EclipseUtil.openProjects().stream().map(IProject::getName)
                .collect(Collectors.joining(", "));
    }

    public static String projectNatures(IProject project) {
        try {
            String[] ids = project.getDescription().getNatureIds();
            if (ids.length == 0)
                return "none";
            var sb = new StringBuilder();
            for (String id : ids) {
                if (!sb.isEmpty())
                    sb.append(", ");
                // show short name for well-known natures, full id otherwise
                sb.append(switch (id) {
                    case "org.eclipse.jdt.core.javanature" -> "java";
                    case "org.eclipse.pde.PluginNature" -> "pde-plugin";
                    case "org.eclipse.m2e.core.maven2Nature" -> "maven";
                    case "org.eclipse.buildship.core.gradleprojectnature" ->
                        "gradle";
                    default -> id;
                });
            }
            return sb.toString();
        } catch (CoreException e) {
            return "unknown";
        }
    }
    public static String projectInfo(IProject p) {
        return projectInfo(p, "Project name: ", null);
    }

    public static String projectInfo(IProject p, String projectTag, @Nullable IFile visiblePlan) {
        final var result = new StringBuilder();
        result.append(projectTag).append(p.getName()) //
            .append(System.lineSeparator()).append("Eclipse path: ").append(JdtUtil.pathOf(p))
            .append(" → eclipse* tools (all workspace files)") //
            .append(System.lineSeparator()).append("Disk path: ").append(JdtUtil.diskPathOf(p))
            .append(" → only disk* and shell workDir; /").append(p.getName())
            .append("/… is NOT a disk path") //
            .append(System.lineSeparator()).append("Natures:      ").append(projectNatures(p)); //

        var filePaths = new ArrayList<String>();
        for (var candidate : List.of("pom.xml", "package.json", "AGENTS.md", "docs/index.md")) {
            findMember(p, candidate).ifPresent(f -> filePaths.add(JdtUtil.pathOf(f)));
        }
        if (!filePaths.isEmpty()) {
            result.append(System.lineSeparator()).append("Files: ").append(String.join(", ", filePaths));
        }

        if (visiblePlan != null) {
            result.append(System.lineSeparator()).append("Plan: ").append(JdtUtil.pathOf(visiblePlan));
        }

        appendNestingLines(result, p);

        return result.toString();
    }

    /**
     * R-WN-3 (org.sterl.llmpeon/docs/workspace-nesting.md): the nesting context of a project — at most one
     * extra projectInfo line per direction, only for real nesting of open projects,
     * compared via the canonical project folders (projectFolder). Appends nothing when
     * the project is not nested.
     */
    private static void appendNestingLines(StringBuilder sb, IProject p) {
        var own = projectFolder(p);
        if (own == null) return;

        record Ancestor(IProject project, Path folder) {
        }
        Ancestor nestedIn = null;
        var contained = new ArrayList<String>();
        for (var other : openProjects()) {
            if (other.getName().equals(p.getName())) continue;
            var folder = projectFolder(other);
            if (folder == null) continue;
            if (own.startsWith(folder) && !own.equals(folder)) {
                // a strict ancestor of p — all such folders form a chain, keep the deepest
                if (nestedIn == null || folder.startsWith(nestedIn.folder())) nestedIn = new Ancestor(other, folder);
            } else if (folder.startsWith(own) && !folder.equals(own)) {
                // strictly contained in p, any depth
                contained.add(other.getName());
            }
        }
        if (nestedIn != null) {
            var subPath = nestedIn.folder().relativize(own).toString().replace(File.separatorChar, '/');
            sb.append(System.lineSeparator())
                .append("Nested in Eclipse project /").append(nestedIn.project().getName())
                .append(" — the same files are also visible under /").append(nestedIn.project().getName())
                .append('/').append(subPath).append("/…; tools return the most specific project path.");
        }
        if (!contained.isEmpty()) {
            Collections.sort(contained);
            sb.append(System.lineSeparator())
                .append("Contains Eclipse projects: ").append(String.join(", ", contained))
                .append(" — their files are also visible under this path; tools return the most specific project path.");
        }
    }

    /**
     * R-WN-1 (org.sterl.llmpeon/docs/workspace-nesting.md): the workspace path of a file visible under several
     * projects, plus the project that owns that view.
     */
    public record ProjectPathEntry(String path, IProject project) {
    }

    /**
     * R-WN-1 (org.sterl.llmpeon/docs/workspace-nesting.md): the deduplication identity of a file visible under
     * several projects — the textual Disk path; falls back to the workspace path when the
     * resource has no known filesystem location. (Symlinks are out of scope.)
     */
    public static String diskDedupKey(IResource file) {
        var diskPath = JdtUtil.diskPathOf(file);
        return diskPath == null ? JdtUtil.pathOf(file) : diskPath;
    }

    /**
     * D4 (org.sterl.llmpeon/docs/workspace-nesting.md): the canonical absolute, normalized project folder —
     * no symlink resolution. {@code null} when the project has no known location.
     */
    @Nullable
    public static Path projectFolder(IProject project) {
        var diskPath = JdtUtil.diskPathOf(project);
        if (diskPath == null) return null;
        return Path.of(diskPath).toAbsolutePath().normalize();
    }

    /**
     * R-WN-1 (org.sterl.llmpeon/docs/workspace-nesting.md): the entry representing a file visible under
     * several projects. The project with the deepest canonical folder — a strict descendant
     * of the other one — wins; equal depth or no nesting keeps the existing (first found)
     * entry. A {@code null} existing entry takes the candidate.
     *
     * <p>Cap edge (plan D3): callers stop scanning at a full cap, so an already delivered
     * entry is not replaced by a deeper view found later — a capped result may carry a
     * shallower path, but the file still counts once.
     */
    public static ProjectPathEntry mostSpecificEntry(ProjectPathEntry existing, ProjectPathEntry candidate) {
        if (existing == null) return candidate;
        var existingFolder = projectFolder(existing.project());
        var candidateFolder = projectFolder(candidate.project());
        if (existingFolder == null || candidateFolder == null) return existing;
        if (candidateFolder.startsWith(existingFolder) && !candidateFolder.equals(existingFolder)) {
            return candidate;
        }
        return existing;
    }

    /**
     * Resolves a path to a workspace resource (file or folder). Tries
     * workspace-relative first, then project-relative in each open project, and as a
     * last resort the Disk location of the project named in segment 1 (R-WN-4).
     */
    public static Optional<IResource> resolveInEclipse(String path) {
        return resolveInEclipse(path, Optional.empty());
    }
    
    public static Optional<IResource> resolveInEclipse(String path, Optional<IProject> project) {
        if (StringUtil.hasNoValue(path)) return Optional.empty();
        IPath ipath = IPath.fromPortableString(path);

        if (project.isPresent()) {
            var r = project.get().findMember(ipath);
            if (r != null && r.exists()) return Optional.of(r);
        }
        try {
            var result = ResourcesPlugin.getWorkspace().getRoot().findMember(ipath);
            if (result != null && result.exists())
                return Optional.of(result);
        } catch (Exception e) {
            // invalid workspace path, continue
        }

        for (var p : openProjects()) {
            var result = p.findMember(ipath);
            if (result != null && result.exists()) return Optional.of(result);
            // java src fallback
            result = p.findMember("src/" + ipath);
            if (result != null && result.exists()) return Optional.of(result);
        }
        return resolveByLocation(ipath);
    }

    /**
     * R-WN-4 (org.sterl.llmpeon/docs/workspace-nesting.md): the last resort for a path an {@code eclipse*}
     * tool delivered — resolve it through its Disk location, so it stays readable even when the project that
     * delivered it is closed. Segment 1 is always a project name (those tools deliver {@code /project/…}),
     * segments 2+ are the folder names of an aggregator view.
     */
    private static Optional<IResource> resolveByLocation(IPath workspacePath) {
        if (workspacePath.segmentCount() < 2)
            return Optional.empty();
        var project = findProject(workspacePath.segment(0));
        if (project.isEmpty())
            return Optional.empty();
        var projectRoot = projectRootLocation(project.get());
        if (projectRoot == null)
            return Optional.empty();
        return deepestResourceAt(projectRoot.append(workspacePath.removeFirstSegments(1)));
    }

    /** The absolute Disk folder of a project — {@code getRawLocation()} also answers while it is closed. */
    private static IPath projectRootLocation(IProject project) {
        var location = project.getRawLocation();
        if (location != null && location.isAbsolute())
            return location;
        var workspaceRoot = ResourcesPlugin.getWorkspace().getRoot().getLocation();
        return workspaceRoot == null ? null : workspaceRoot.append(project.getName());
    }

    /**
     * The workspace resource at a Disk location. Several projects can show the same file, so the deepest
     * project path wins — R-WN-1's rule — which keeps the result independent of the order Eclipse returns
     * the candidates in. Resources in closed projects do not exist and never win.
     */
    private static Optional<IResource> deepestResourceAt(IPath diskLocation) {
        var root = ResourcesPlugin.getWorkspace().getRoot();
        var uri = diskLocation.toFile().toURI();
        IResource deepest = null;
        for (var file : root.findFilesForLocationURI(uri)) {
            deepest = deeperThan(deepest, file);
        }
        for (var container : root.findContainersForLocationURI(uri)) {
            deepest = deeperThan(deepest, container);
        }
        return Optional.ofNullable(deepest);
    }

    private static IResource deeperThan(IResource current, IResource candidate) {
        // the firewall between R-WN-4 and R-WN-5: a resource in a closed project does not exist, so the
        // last resort must never hand out a view the caller cannot read
        if (!candidate.exists())
            return current;
        if (current == null || candidate.getFullPath().segmentCount() > current.getFullPath().segmentCount())
            return candidate;
        return current;
    }

    /** R5 (org.sterl.llmpeon.core/docs/file-copy-tool.md): whether {@code name} is an existing project name in this workspace (closed included). */
    public static boolean isExistingProject(String name) {
        for (IProject project : ResourcesPlugin.getWorkspace().getRoot().getProjects()) {
            if (project.getName().equals(name) && project.exists())
                return true;
        }
        return false;
    }

    public static Optional<IFile> findMember(IContainer root, String path) {
        var f = root.findMember(path);
        if (f != null && f instanceof IFile ff)
            return Optional.of(ff);
        return Optional.empty();
    }

    /** Dumb accessor (R-SEL-5, org.sterl.llmpeon/docs/user-context.md): the phantom check lives in the binding, never here. */
    public static Optional<IProject> resolveProject(IResource selection) {
        return Optional.ofNullable(selection).map(IResource::getProject);
    }

    /**
     * Recursively searches all open projects for the first file matching the
     * given name.
     */
    public static Optional<IFile> searchWorkspaceFiles(String fileName) {
        if (StringUtil.hasNoValue(fileName))
            return Optional.empty();
        for (var p : openProjects()) {
            Optional<IFile> hit = searchProject(p, fileName);
            if (hit.isPresent())
                return hit;
        }
        return Optional.empty();
    }

    private static Optional<IFile> searchProject(IProject project,
            String fileName) {
        try {
            AtomicReference<IFile> result = new AtomicReference<>();
            project.accept(new IResourceVisitor() {
                @Override
                public boolean visit(IResource resource) {
                    if (result.get() != null)
                        return false; // stop after first hit
                    if (resource.getType() == IResource.FILE
                            && resource.getName().equals(fileName)) {
                        result.set((IFile) resource);
                        return false;
                    }
                    return true;
                }
            });
            return Optional.ofNullable(result.get());
        } catch (CoreException e) {
            return Optional.empty();
        }
    }

}
