package org.sterl.llmpeon.parts.tools;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import org.eclipse.core.resources.IFile;
import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.IWorkspaceRoot;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.IPath;
import org.eclipse.jface.text.IDocument;
import org.eclipse.ui.PlatformUI;
import org.eclipse.ui.texteditor.IDocumentProvider;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.parts.shared.IoUtils;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.shared.AiMonitor.AiFileUpdate;
import org.sterl.llmpeon.shared.ArgsUtil;
import org.sterl.llmpeon.shared.FileLines;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.shared.QualifiedPathValidator;
import org.sterl.llmpeon.shared.StringUtil;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class EclipseWorkspaceWriteFileTool extends AbstractEclipseTool {

    private volatile IProject currentProject;

    public void setCurrentProject(IProject project) {
        this.currentProject = project;
    }

    @Override
    public boolean isEditTool() {
        return true;
    }
    
    @Tool("Updates the content of current open eclipse workspace file - using the user access e.g. to help during coding or in edge cases e.g. ABAB the only way to change/checkout and lock. oldString required, min 3 non-whitespace chars.")
    public String eclipseUpdateOpenFile(
            @P(description = "exact text to replace", name = "oldString", required = false) String inOldString,
            @P(name = "newString", required = false) String inNewString) {
        

        if (inNewString == null && inOldString == null) throw new IllegalArgumentException("Provide a now or old string!");

        CompletableFuture<String> result = EclipseUtil.runInUiThread(() -> {
            var newString = inNewString == null ? "" : inNewString;
            var oldString = inOldString;
            

            onTool("Edit in editor");
            
            var e = EclipseUtil.getOpenEditor();
            if (e.isEmpty()) return "Nothing currently open.";

            var text = EclipseUtil.getTextEditor(e.get());
            var openFile = EclipseUtil.getOpenFile();
            var path = openFile.isPresent() ? JdtUtil.pathOf(openFile.get()) : "Open in editor";
            validateWrite(path);
            
            IDocumentProvider provider = text.getDocumentProvider();
            IDocument document = provider.getDocument(text.getEditorInput());
            
            var oldDoc = document.get();
            var edit = FileUtils.applyEdit(path, document.get(), oldString, newString);
            document.set(edit.content());
            
            var success = "Saved!";
            if (!PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().saveEditor(text, false)) {
                if (!PlatformUI.getWorkbench().getActiveWorkbenchWindow().getActivePage().saveEditor(text, true)) {
                    success = "Save failed! Ask user to save editor.";
                }
            }
            monitor.onFileUpdate(new AiFileUpdate(path, oldDoc, edit.content()));
            var verb = newString.isEmpty() ? "deleted" : "replaced";
            var countMsg = " — " + verb + " " + edit.count() + " occurrence(s)";
            return openFile.isPresent() ? success + " of " + JdtUtil.pathOf(openFile.get()) + countMsg : success + countMsg;
                
        });
        
        return EclipseUtil.await(result, EclipseUtil.UI_CALL_TIMEOUT, "editing the open editor");

    }

    @Tool("Replace a single line in a workspace file by 1-based line number. newContent may span multiple lines.")
    public String eclipseReplaceLines(
            @P(description = "workspace-relative path", name = "filePath") String filePath,
            @P(description = "line to replace (1-based)", name = "line") Integer line,
            @P(description = "replacement text", name ="newContent") String newContent) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        ArgsUtil.requireNonNull(line, "line");
        ArgsUtil.requireNonNull(newContent, "newContent");
        validateWrite(filePath);

        var scope = Optional.ofNullable(currentProject);
        var inFile = EclipseUtil.resolveInEclipse(filePath, scope);
        if (inFile.isEmpty() || !(inFile.get() instanceof IFile eclipseFile)) {
            throw new IllegalArgumentException("Cannot write unknown file in eclipse " + filePath
                    + EclipseUtil.unresolvedHint(filePath, scope));
        }
        String content = readFile(eclipseFile);
        String newFullContent = FileLines.replaceLines(content, line, line, newContent);

        IoUtils.writeFile(eclipseFile, newFullContent, getProgressMonitor());
        monitor.onFileUpdate(new AiFileUpdate(JdtUtil.pathOf(eclipseFile), content, newFullContent));
        return resultNote(filePath, eclipseFile);
    }

    private String readFile(IFile eclipseFile) {
        try {
            return eclipseFile.readString();
        } catch (CoreException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
    }

    @Tool("Replace exact, whitespace-sensitive occurrences in a file. oldString must uniquely identify the target in its line context; if it matches multiple locations, all are replaced. Min 3 non-whitespace chars; reports count. newString=null deletes.")
    public String eclipseEditFile(
            @P(description = "workspace-relative path", name = "filePath") String filePath,
            @P(description = "exact text to replace", name = "oldString", required = false) String oldString,
            @P(name = "newString", required = false) String newString) {

        validateWrite(filePath);
        if (newString == null) newString = "";

        var scope = Optional.ofNullable(currentProject);
        var inFile = EclipseUtil.resolveInEclipse(filePath, scope);
        if (inFile.isEmpty() || !(inFile.get() instanceof IFile eclipseFile)) {
            throw new IllegalArgumentException("Cannot write unknown file in eclipse " + filePath
                    + EclipseUtil.unresolvedHint(filePath, scope));
        } else {
            String content = readFile(eclipseFile);
            var edit = FileUtils.applyEdit(filePath, content, oldString, newString);

            IoUtils.writeFile(eclipseFile, edit.content(), getProgressMonitor());
            monitor.onFileUpdate(new AiFileUpdate(JdtUtil.pathOf(eclipseFile), content, edit.content()));

            var verb = newString.isEmpty() ? "deleted" : "replaced";
            return verb + " " + edit.count() + " occurrence(s) in " + JdtUtil.pathOf(eclipseFile);
        }
    }

    @Tool("Write file to workspace. Creates parent dirs and overwrites if exists.")
    public String eclipseWriteFile(
            @P(description = "workspace-relative path", name = "filePath") 
            String filePath,
            @P(name = "content") 
            String content) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        ArgsUtil.requireNonNull(content, "content");
        validateWrite(filePath);

        var inFile = EclipseUtil.resolveInEclipse(filePath, Optional.ofNullable(currentProject));
        if (inFile.isPresent() && inFile.get() instanceof IFile eclipseFile) {
            String old = readFile(eclipseFile);
            IoUtils.writeFile(eclipseFile, content, getProgressMonitor());
            monitor.onFileUpdate(new AiFileUpdate(JdtUtil.pathOf(eclipseFile), old, content));
            onTool("Overwrite file " + JdtUtil.pathOf(eclipseFile));
            return resultNote(filePath, eclipseFile);
        }

        var targetProject = EclipseUtil.findOpenProject(filePath);
        String projectRelativePath = java.nio.file.Path.of(filePath).toString();

        if (targetProject.isPresent()) {
            // strip the project name prefix from the path
            var pathObj = java.nio.file.Path.of(filePath);
            if (pathObj.getNameCount() > 1) {
                projectRelativePath = pathObj.subpath(1, pathObj.getNameCount()).toString();
            }
        } else if (currentProject != null && currentProject.isOpen()) {
            targetProject = java.util.Optional.of(currentProject);
            projectRelativePath = filePath.startsWith("/") || filePath.startsWith("\\")
                    ? filePath.substring(1) : filePath;
        }

        if (targetProject.isEmpty()) {
            throw new IllegalArgumentException(
                    "Cannot determine target project for path: " + filePath
                    + EclipseUtil.projectHint(filePath));
        }

        IFile file = writeFileToProject(targetProject.get(), projectRelativePath, content);
        monitor.onFileUpdate(new AiFileUpdate(JdtUtil.pathOf(file), "", content));
        onTool("Created file " + JdtUtil.pathOf(file));
        return resultNote(filePath, file);
    }

    @Tool("precise, line-targeted updates/insert into a file at a specific position. Omit afterLine to append at end. 0 inserts before the first line (prepend). 1..n inserts after that line.")
    public String eclipseInsertLines(
            @P(description = "workspace-relative path", name = "filePath") String filePath,
            @P(description = "1-based line to insert after; omit to append, 0 to prepend",
               name = "afterLine", required = false) Integer afterLine,
            @P(description = "text to insert (may span multiple lines)", name = "newContent") String newContent) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        ArgsUtil.requireNonNull(newContent, "newContent");
        validateWrite(filePath);

        var scope = Optional.ofNullable(currentProject);
        var inFile = EclipseUtil.resolveInEclipse(filePath, scope);
        if (inFile.isEmpty() || !(inFile.get() instanceof IFile eclipseFile)) {
            throw new IllegalArgumentException("Cannot write unknown file in eclipse " + filePath
                    + EclipseUtil.unresolvedHint(filePath, scope));
        }
        String content = readFile(eclipseFile);
        String newFullContent = FileLines.insertLines(content, afterLine, newContent);
        
        IoUtils.writeFile(eclipseFile, newFullContent, getProgressMonitor());
        monitor.onFileUpdate(new AiFileUpdate(JdtUtil.pathOf(eclipseFile), content, newFullContent));
        return resultNote(filePath, eclipseFile);
    }
    @Tool("Rename or move a workspace file or directory. Creates target parent folders. Paths must be workspace-qualified: /project/path.")
    public String eclipseRenameResource(
            @P(description = "existing source path, workspace-qualified as /project/path", name = "sourcePath") String sourcePath,
            @P(description = "new target path, workspace-qualified as /project/path", name = "targetPath") String targetPath) {

        ArgsUtil.requireNonBlank(sourcePath, "sourcePath");
        ArgsUtil.requireNonBlank(targetPath, "targetPath");
        QualifiedPathValidator.requireQualifiedEclipse("Rename", sourcePath, EclipseUtil::isExistingProject);
        QualifiedPathValidator.requireQualifiedEclipse("Rename", targetPath, EclipseUtil::isExistingProject);
        validateWrite(sourcePath);
        validateWrite(targetPath);

        var source = EclipseUtil.resolveInEclipse(sourcePath, Optional.ofNullable(currentProject));
        if (source.isEmpty())
            throw new IllegalArgumentException("Not found: " + sourcePath
                    + EclipseUtil.unresolvedHint(sourcePath, Optional.ofNullable(currentProject)));

        var resource = source.get();
        if (EclipseUtil.resolveInEclipse(targetPath, Optional.ofNullable(currentProject)).isPresent()) {
            throw new IllegalArgumentException("Target already exists: " + targetPath);
        }

        var workspaceRoot = resource.getWorkspace().getRoot();
        IPath destPath = workspaceRoot.getFullPath().append(IPath.fromPortableString(targetPath.substring(1)));

        try {
            ensureParentFolders(workspaceRoot, destPath);
            resource.move(destPath, IResource.KEEP_HISTORY, getProgressMonitor());
            var result = "Renamed " + JdtUtil.pathOf(resource) + " -> " + destPath.toPortableString();
            onTool(result + " " + StringUtil.charsSuffix(result));
            return result;
        } catch (CoreException e) {
            throw new RuntimeException("Failed to rename " + sourcePath + " -> " + targetPath, e);
        }
    }
    @Tool("Copy a workspace file to a new location. Creates target parent folders. The source is kept. Paths must be workspace-qualified: /project/path.")
    public String eclipseCopyFile(
            @P(description = "existing source path, workspace-qualified as /project/path", name = "sourcePath") String sourcePath,
            @P(description = "target path, workspace-qualified as /project/path", name = "targetPath") String targetPath) {

        ArgsUtil.requireNonBlank(sourcePath, "sourcePath");
        ArgsUtil.requireNonBlank(targetPath, "targetPath");
        QualifiedPathValidator.requireQualifiedEclipse("Copy", sourcePath, EclipseUtil::isExistingProject);
        QualifiedPathValidator.requireQualifiedEclipse("Copy", targetPath, EclipseUtil::isExistingProject);
        validateWrite(sourcePath);
        validateWrite(targetPath);

        var source = EclipseUtil.resolveInEclipse(sourcePath, Optional.ofNullable(currentProject));
        if (source.isEmpty())
            throw new IllegalArgumentException("Not found: " + sourcePath
                    + EclipseUtil.unresolvedHint(sourcePath, Optional.ofNullable(currentProject)));

        var resource = source.get();
        if (!(resource instanceof IFile)) throw new IllegalArgumentException("Not a file: " + sourcePath);
        if (EclipseUtil.resolveInEclipse(targetPath, Optional.ofNullable(currentProject)).isPresent()) {
            throw new IllegalArgumentException("Target already exists: " + targetPath);
        }

        var workspaceRoot = resource.getWorkspace().getRoot();
        IPath destPath = workspaceRoot.getFullPath().append(IPath.fromPortableString(targetPath.substring(1)));

        try {
            ensureParentFolders(workspaceRoot, destPath);
            resource.copy(destPath, IResource.KEEP_HISTORY, getProgressMonitor());
            var result = "Copied " + JdtUtil.pathOf(resource) + " -> " + destPath.toPortableString();
            onTool(result + " " + StringUtil.charsSuffix(result));
            return result;
        } catch (CoreException e) {
            throw new RuntimeException("Failed to copy " + sourcePath + " -> " + targetPath, e);
        }
    }

    /**
     * Creates the target parent folders. The parent may be the project itself (single
     * segment) — nothing to create, and {@code getFolder} requires at least two segments.
     */
    private void ensureParentFolders(IWorkspaceRoot root, IPath destPath) throws CoreException {
        var parentPath = destPath.removeLastSegments(1);
        if (parentPath.segmentCount() > 1) {
            var parent = root.getFolder(parentPath);
            if (!parent.exists()) IoUtils.ensureFolders(parent, getProgressMonitor());
        }
    }

    @Tool("Delete workspace file or directory recursively.")
    public String eclipseDeleteResource(
            @P(description = "workspace-relative path", name = "filePath") String filePath) {

        ArgsUtil.requireNonBlank(filePath, "filePath");
        validateWrite(filePath);

        var scope = Optional.ofNullable(currentProject);
        var file = EclipseUtil.resolveInEclipse(filePath, scope);
        if (file.isEmpty()) {
            // a refusal of this family throws, like every writing tool of it
            // (org.sterl.llmpeon/docs/eclipse-workspace-write-file-tool.md) — a returned text would read
            // like a result the model can act on
            throw new IllegalArgumentException("Cannot delete unknown resource in eclipse " + filePath
                    + EclipseUtil.unresolvedHint(filePath, scope));
        }

        try {
            try {
                file.get().delete(IResource.KEEP_HISTORY, getProgressMonitor());
            } catch (Exception e) {
                file.get().delete(IResource.FORCE, getProgressMonitor());
            }
            onTool("Deleting " + JdtUtil.pathOf(file.get()));
            return resultNote(filePath, file.get());
        } catch (CoreException e) {
            throw new RuntimeException("Failed to delete " + filePath, e);
        }
    }

    /**
     * R-WN-6 (org.sterl.llmpeon/docs/workspace-nesting.md): what a change of this family answers — the short
     * success word when the request already was the resolved workspace path, otherwise the path the
     * resolution chose. The reason „the same file seen from another project" is only answered where the
     * request really names a project other than the one the resource was resolved in — a request that
     * merely needed normalizing gets the short form, because naming a cause that did not happen is a false
     * answer. Everything else that deviated — a relative request, another root — gets the short form too.
     * The chat line names the path either way, so this is the model's copy, not the user's.
     */
    private String resultNote(String requestedPath, IResource resolved) {
        if (namesAnotherProject(requestedPath, resolved)) {
            var via = EclipseUtil.resolvedViaNote(requestedPath, resolved);
            if (!via.isEmpty())
                return via;
        }
        var actual = JdtUtil.pathOf(resolved);
        return actual.equals(requestedPath) ? SUCCESS : "resolved via " + actual;
    }

    /**
     * Whether the first segment of the request names a project other than the one {@code resolved} stands
     * in. Segment 1 is a project name only for a workspace-absolute path; a relative request has no project
     * to name and is therefore never a project switch.
     */
    private static boolean namesAnotherProject(String requestedPath, IResource resolved) {
        if (StringUtil.hasNoValue(requestedPath) || !requestedPath.startsWith("/"))
            return false;
        var named = IPath.fromPortableString(requestedPath).segment(0);
        return named != null && !named.equals(resolved.getProject().getName());
    }

    private IFile writeFileToProject(IProject targetProject, String projectRelativePath, String content) {
        return IoUtils.writeProjectFile(targetProject, projectRelativePath, content, getProgressMonitor());
    }
}
