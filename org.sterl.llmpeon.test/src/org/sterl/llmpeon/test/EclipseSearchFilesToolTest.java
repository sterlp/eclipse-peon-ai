package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.CoreException;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.sterl.llmpeon.parts.shared.EclipseUtil;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.parts.tools.EclipseWorkspaceReadFileTool;

public class EclipseSearchFilesToolTest extends AbstractIntegrationTest {

    private static final String OTHER_PROJECT_NAME = "aaa_other";
    private static final String EXTERNALLY_WRITTEN_FILE = "ExternallyWritten.java";
    private static final String NON_DERIVED_TARGET_FILE = "target/AlphaGenerated.java";

    private IProject otherProject;
    private Path externallyWrittenFile;
    private Boolean targetWasDerived;

    @Before
    public void createOtherProject() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        otherProject = ResourcesPlugin.getWorkspace().getRoot().getProject(OTHER_PROJECT_NAME);
        if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        otherProject.create(new NullProgressMonitor());
        otherProject.open(new NullProgressMonitor());
        otherProject.getFile("Other.java").create(new ByteArrayInputStream(
                "public class Other {}".getBytes(StandardCharsets.UTF_8)), true,
                new NullProgressMonitor());
    }

    @Override
    @After
    public void after() {
        try {
            if (otherProject != null && otherProject.exists()) {
                otherProject.delete(true, true, new NullProgressMonitor());
            }
        } catch (CoreException e) {
            throw new IllegalStateException(e);
        } finally {
            try {
                var monitor = new NullProgressMonitor();
                var capFolder = project.getFolder("cap");
                if (capFolder.exists()) capFolder.delete(true, monitor);
                var generatedResource = project.getFile(NON_DERIVED_TARGET_FILE);
                if (generatedResource.exists()) generatedResource.delete(true, monitor);
                if (targetWasDerived != null) {
                    project.getFolder("target").setDerived(targetWasDerived, monitor);
                }
                var externalResource = project.getFile(EXTERNALLY_WRITTEN_FILE);
                if (externalResource.exists()) {
                    externalResource.delete(true, monitor);
                } else if (externallyWrittenFile != null) {
                    Files.deleteIfExists(externallyWrittenFile);
                    project.refreshLocal(IProject.DEPTH_INFINITE, monitor);
                }
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            super.after();
        }
    }

    private NestedProjectFixture nested;

    @Before
    public void createNestedFixture() {
        nested = new NestedProjectFixture();
        nested.create();
    }

    @After
    public void destroyNestedFixture() {
        if (nested != null) nested.destroy();
    }

    @Test
    public void searchAndReadFixture() throws Exception {
        var tool = new EclipseWorkspaceReadFileTool();

        String searchResult = tool.eclipseSearchFiles(
                "Alpha.java", PeonTestFixture.PROJECT_NAME, 0);
        assertTrue("Expected to find Alpha.java in Fixture: " + searchResult,
                searchResult.contains("Alpha.java"));

        String content = tool.eclipseReadFile(searchResult.split("\n")[0], 0, 0);
        assertTrue("Expected to read Fixture source, got: " + content,
                content.contains("public class Alpha"));
    }

    @Test
    public void searchWorkspaceFiles_limitRestrictsResults() {
        var tool = new EclipseWorkspaceReadFileTool();

        String all = tool.eclipseSearchFiles("*.java", PeonTestFixture.PROJECT_NAME, 0);
        int allCount = all.split("\n").length;
        assertTrue("Expected more than 1 Fixture .java file", allCount > 1);

        String limited = tool.eclipseSearchFiles("*.java", PeonTestFixture.PROJECT_NAME, 1);
        assertEquals("Expected exactly 1 result with limit=1", 1, resultLines(limited).size());
        assertTrue("Expected cap disclosure for limit=1: " + limited,
                limited.contains("capped at 1 — narrow your search"));
    }

    @Test(timeout = 60_000)
    public void eclipseSearchFilesCapsWithDisclosure() throws Exception {
        // UC-OD-1
        // GIVEN - 600 matching files in the Fixture project
        var capFolder = project.getFolder("cap");
        if (!capFolder.exists()) capFolder.create(true, true, new NullProgressMonitor());
        for (int i = 0; i < 600; i++) {
            var file = capFolder.getFile("Cap" + i + ".java");
            if (!file.exists()) {
                file.create(new ByteArrayInputStream(
                        ("public class Cap" + i + " {}").getBytes(StandardCharsets.UTF_8)),
                        true, new NullProgressMonitor());
            }
        }
        var tool = new EclipseWorkspaceReadFileTool();

        // WHEN
        String result = tool.eclipseSearchFiles("Cap*.java", PeonTestFixture.PROJECT_NAME, 500);

        // THEN - exactly 500 hits and the cap is named
        assertEquals("Expected exactly 500 hits: " + resultLines(result).size(),
                500, resultLines(result).size());
        assertTrue("Expected cap disclosure: " + result,
                result.contains("capped at 500 — narrow your search"));
    }

    @Test
    public void wildcardVariantsFindSameFile() {
        var tool = new EclipseWorkspaceReadFileTool();

        String prefixWildcard = tool.eclipseSearchFiles(
                "Alpha*", PeonTestFixture.PROJECT_NAME, 0);
        String suffixWildcard = tool.eclipseSearchFiles(
                "*lpha.java", PeonTestFixture.PROJECT_NAME, 0);

        assertContains(prefixWildcard, "Alpha.java");
        assertContains(suffixWildcard, "Alpha.java");
    }

    @Test
    public void selectedProjectComesFirst() {
        var tool = selectedProjectTool();

        List<String> results = resultLines(tool.eclipseSearchFiles("*.java", null, 0));
        int lastSelected = lastIndexContaining(results, "/" + PeonTestFixture.PROJECT_NAME + "/");
        int firstOther = firstIndexContaining(results, "/" + OTHER_PROJECT_NAME + "/");

        assertTrue("Expected selected Fixture hits: " + results, lastSelected >= 0);
        assertTrue("Expected foreign project hit: " + results, firstOther >= 0);
        assertTrue("Expected every selected Fixture hit before foreign hits: " + results,
                lastSelected < firstOther);
    }

    @Test
    public void selectedProjectFirst() {
        var tool = selectedProjectTool();

        String result = tool.eclipseSearchFiles("*.java", null, null);

        assertContains(result, "/" + PeonTestFixture.PROJECT_NAME + "/");
    }

    @Test
    public void foreignProjectsStayReachable() {
        var tool = selectedProjectTool();

        String result = tool.eclipseSearchFiles("*.java", null, 0);

        assertContains(result, "/" + PeonTestFixture.PROJECT_NAME + "/");
        assertContains(result, "/" + OTHER_PROJECT_NAME + "/Other.java");
    }

    @Test
    public void limitIsGlobal() {
        var tool = selectedProjectTool();

        List<String> results = resultLines(tool.eclipseSearchFiles("*.java", null, 3));

        assertEquals("Expected one global limit across projects: " + results, 3, results.size());
    }

    /**
     * Eclipse normally rejects a second project whose location overlaps the Fixture. If the
     * runtime permits it, the duplicate remains open during the workspace-wide search; otherwise
     * this falls back to checking the scoped Fixture result for unique Disk paths.
     */
    @Test
    public void dedupesNestedProjectHits() {
        IProject duplicate = attemptDuplicateFixtureView();
        try {
            var tool = selectedProjectTool();
            String projectName = duplicate == null ? PeonTestFixture.PROJECT_NAME : null;
            List<String> results = resultLines(tool.eclipseSearchFiles("*.java", projectName, 0));
            List<String> diskPaths = results.stream()
                    .map(EclipseUtil::resolveInEclipse)
                    .filter(resource -> resource.isPresent())
                    .map(resource -> JdtUtil.diskPathOf(resource.get()))
                    .toList();

            assertEquals("Expected every Disk path once: " + results,
                    diskPaths.size(), new HashSet<>(diskPaths).size());
        } finally {
            deleteDuplicateFixtureView(duplicate);
        }
    }

    // R-WN-1
    @Test
    public void mostSpecificProjectPathWins() {
        // GIVEN - one Disk file visible under three nested projects, Fixture project selected
        var tool = selectedProjectTool();

        // WHEN - workspace-wide search
        List<String> results = resultLines(tool.eclipseSearchFiles(
                NestedProjectFixture.MARKER_FILE, null, 0));

        // THEN - delivered exactly once, under the deepest project
        assertEquals("Expected the nested marker file exactly once under the leaf project: " + results,
                List.of("/" + NestedProjectFixture.LEAF_NAME + "/" + NestedProjectFixture.MARKER_FILE),
                results);
    }

    // R-WN-1
    @Test
    public void selectedProjectChangesOrderNotWinner() {
        // GIVEN - the nesting root is the selected project, so it is scanned first
        var tool = new EclipseWorkspaceReadFileTool();
        tool.setCurrentProject(nested.root());

        // WHEN - workspace-wide search
        List<String> results = resultLines(tool.eclipseSearchFiles(
                NestedProjectFixture.MARKER_FILE, null, 0));

        // THEN - the deepest project still wins, the selection only reorders hits
        assertEquals("Expected the leaf path although the root is scanned first: " + results,
                List.of("/" + NestedProjectFixture.LEAF_NAME + "/" + NestedProjectFixture.MARKER_FILE),
                results);
    }

    // R-WN-1
    @Test
    public void explicitProjectScopeStaysAuthoritative() {
        // Regressionsschutz (D6): an explicit scope stays authoritative — green pre-fix
        var tool = new EclipseWorkspaceReadFileTool();

        // WHEN - search scoped to the nesting root
        List<String> results = resultLines(tool.eclipseSearchFiles(
                NestedProjectFixture.MARKER_FILE, NestedProjectFixture.ROOT_NAME, 0));

        // THEN - the searched scope is returned as-is, no re-translation
        assertEquals("Expected the root-scoped path without re-translation: " + results,
                List.of("/" + NestedProjectFixture.ROOT_NAME + "/" + NestedProjectFixture.MID_NAME + "/"
                        + NestedProjectFixture.LEAF_NAME + "/" + NestedProjectFixture.MARKER_FILE),
                results);
    }

    @Test
    public void neverReturnsDerivedHits() throws Exception {
        var target = project.getFolder("target");
        if (!target.exists()) target.create(true, true, new NullProgressMonitor());
        targetWasDerived = target.isDerived();
        target.setDerived(false, new NullProgressMonitor());
        var generated = project.getFile(NON_DERIVED_TARGET_FILE);
        var content = new ByteArrayInputStream(
                "public class AlphaGenerated {}".getBytes(StandardCharsets.UTF_8));
        if (generated.exists()) {
            generated.setContents(content, true, false, new NullProgressMonitor());
        } else {
            generated.create(content, true, new NullProgressMonitor());
        }
        generated.setDerived(false, new NullProgressMonitor());
        var tool = new EclipseWorkspaceReadFileTool();

        String result = tool.eclipseSearchFiles("Alpha*", PeonTestFixture.PROJECT_NAME, 0);

        assertContains(result, "Alpha.java");
        assertFalse("Must not return derived output: " + result,
                result.contains("/bin/") || result.contains("/target/") || result.contains(".git"));
    }

    @Test
    public void emptyResultNamesScopeAndPattern() {
        var tool = new EclipseWorkspaceReadFileTool();

        String result = tool.eclipseSearchFiles(
                "zzz-does-not-exist", PeonTestFixture.PROJECT_NAME, 0);

        assertContains(result, PeonTestFixture.PROJECT_NAME);
        assertContains(result, "*zzz-does-not-exist*");
    }

    @Test
    public void negativeLimitIsClamped() {
        var tool = new EclipseWorkspaceReadFileTool();

        List<String> results = resultLines(tool.eclipseSearchFiles(
                "*.java", PeonTestFixture.PROJECT_NAME, -1));

        assertEquals("Expected lower Clamp to one result", 1, results.size());
    }

    @Test(timeout = 30_000)
    public void findsFileWrittenOutsideEclipse() throws Exception {
        externallyWrittenFile = project.getLocation().toFile().toPath().resolve(EXTERNALLY_WRITTEN_FILE);
        Files.write(externallyWrittenFile,
                "public class ExternallyWritten {}".getBytes(StandardCharsets.UTF_8));
        var tool = new EclipseWorkspaceReadFileTool();

        String result = tool.eclipseSearchFiles(
                "ExternallyWritten.java", PeonTestFixture.PROJECT_NAME, 0);

        assertContains(result, "/" + PeonTestFixture.PROJECT_NAME + "/ExternallyWritten.java");
    }

    @Test
    public void refreshesOnlySelectedProject() {
        var refreshCalls = new int[1];
        var refreshed = new ArrayList<IProject>();
        var tool = new EclipseWorkspaceReadFileTool() {
            @Override
            protected void refreshScope(List<IProject> scope) {
                refreshCalls[0]++;
                refreshed.addAll(scope);
            }
        };
        tool.setCurrentProject(project);

        tool.eclipseSearchFiles("zzz-does-not-exist", null, 0);

        assertEquals("Expected exactly one refresh call", 1, refreshCalls[0]);
        assertEquals("Expected only the selected project as Refresh-Ziel", List.of(project), refreshed);
    }

    @Test
    public void noRefreshWhenResultsFound() {
        var refreshCalls = new int[1];
        var tool = new EclipseWorkspaceReadFileTool() {
            @Override
            protected void refreshScope(List<IProject> scope) {
                refreshCalls[0]++;
            }
        };

        String result = tool.eclipseSearchFiles(
                "Alpha.java", PeonTestFixture.PROJECT_NAME, 0);

        assertContains(result, "Alpha.java");
        assertEquals("Refresh must not run when the first search finds results", 0, refreshCalls[0]);
    }
// UC-RT-1
    @Test
    public void readMissInSelectedProjectSuggestsExistingForeignFile() {
        var tool = selectedProjectTool();
        var falsePath = "/" + PeonTestFixture.PROJECT_NAME + "/Other.java";
        assertFalse("Fixture must not have Other.java in selected project",
                project.getFile("Other.java").exists());
        assertTrue("aaa_other must have Other.java",
                otherProject.getFile("Other.java").exists());

        var sep = System.lineSeparator();
        var expectedMiss = "No eclipse file found for '" + falsePath + "'." + EclipseUtil.unresolvedHint(falsePath, Optional.of(project));
        assertEquals(expectedMiss + sep + "Did you mean:" + sep + "/aaa_other/Other.java",
                tool.eclipseReadFile(falsePath, null, null));
    }

    private EclipseWorkspaceReadFileTool selectedProjectTool() {
        var tool = new EclipseWorkspaceReadFileTool();
        tool.setCurrentProject(project);
        return tool;
    }

    private IProject attemptDuplicateFixtureView() {
        var duplicate = ResourcesPlugin.getWorkspace().getRoot().getProject("zzz_fixture_duplicate");
        try {
            var description = ResourcesPlugin.getWorkspace().newProjectDescription(duplicate.getName());
            description.setLocation(project.getLocation());
            duplicate.create(description, new NullProgressMonitor());
            duplicate.open(new NullProgressMonitor());
            return duplicate;
        } catch (CoreException expectedForOverlappingLocation) {
            return null;
        }
    }

    private void deleteDuplicateFixtureView(IProject duplicate) {
        if (duplicate == null) return;
        try {
            if (duplicate.exists()) duplicate.delete(false, true, new NullProgressMonitor());
        } catch (CoreException e) {
            throw new IllegalStateException(e);
        }
    }

    private static List<String> resultLines(String result) {
        return Arrays.stream(result.split("\n"))
                .filter(line -> line.startsWith("/"))
                .toList();
    }

    private static int firstIndexContaining(List<String> values, String part) {
        for (int i = 0; i < values.size(); i++) {
            if (values.get(i).contains(part)) return i;
        }
        return -1;
    }

    private static int lastIndexContaining(List<String> values, String part) {
        for (int i = values.size() - 1; i >= 0; i--) {
            if (values.get(i).contains(part)) return i;
        }
        return -1;
    }
}
