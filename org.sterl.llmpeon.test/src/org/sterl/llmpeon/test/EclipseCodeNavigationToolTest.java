package org.sterl.llmpeon.test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;

import org.eclipse.core.runtime.NullProgressMonitor;
import org.junit.Test;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.parts.tools.EclipseCodeNavigationTool;

public class EclipseCodeNavigationToolTest extends AbstractIntegrationTest {

    // UC-OD-14
    @Test(timeout = 120_000)
    public void findReferencesWithoutSourceLine() {
        var result = subject.eclipseFindReferences("java.lang", "String", null, PeonTestFixture.PROJECT_NAME, null);
        assertContains(result, "/test_project — ");
        assertContains(result, "references without source/line");
        org.junit.Assert.assertFalse(result, result.contains("lines: ,"));
    }

    // UC-OD-13
    @Test(timeout = 60_000)
    public void findReferencesLimitAndTotal() throws Exception {
        createReferences(312);
        var result = subject.eclipseFindReferences(FIXTURE_PACKAGE, "RefTarget312", null, PeonTestFixture.PROJECT_NAME, null);
        assertContains(result, "showing 50 of 312 references — raise limit (max 500) or narrow by projectName");
        org.junit.Assert.assertEquals(50, referenceLineCount(result));
    }

    // UC-OD-13
    @Test(timeout = 60_000)
    public void findReferencesExactlyFiftyHasNoDisclosure() throws Exception {
        createReferences(50);
        var result = subject.eclipseFindReferences(FIXTURE_PACKAGE, "RefTarget50", null, PeonTestFixture.PROJECT_NAME, null);
        org.junit.Assert.assertEquals(50, referenceLineCount(result));
        org.junit.Assert.assertFalse(result, result.contains("capped") || result.contains("showing"));
    }

    // UC-OD-13
    @Test(timeout = 60_000)
    public void findReferencesLimitAboveMaxIsNamed() throws Exception {
        createReferences(312);
        var result = subject.eclipseFindReferences(FIXTURE_PACKAGE, "RefTarget312", null, PeonTestFixture.PROJECT_NAME, 1000);
        org.junit.Assert.assertEquals(312, referenceLineCount(result));
        assertContains(result, "limit set to 500 (maximum; requested 1000)");
        org.junit.Assert.assertFalse(result, result.contains("showing"));
    }

    @Test(timeout = 60_000)
    public void matchMappingHandlesMissingLocationsAndSourceFailures() throws Exception {
        var method = EclipseCodeNavigationTool.class.getDeclaredMethod("toHit",
                org.eclipse.jdt.core.search.SearchMatch.class, java.util.function.Function.class);
        method.setAccessible(true);
        var file = project.getFile("src/org/sterl/fixture/Alpha.java");
        var javaElement = org.eclipse.jdt.core.JavaCore.create(file);
        java.util.function.Function<org.eclipse.core.resources.IFile, String> unread = f -> {
            throw new IllegalStateException("source unavailable");
        };
        var participant = org.eclipse.jdt.core.search.SearchEngine.getDefaultSearchParticipant();
        for (Object element : new Object[] {null, "external element", javaElement}) {
            for (org.eclipse.core.resources.IResource resource : new org.eclipse.core.resources.IResource[] {null, project, file}) {
                for (int offset : new int[] {-1, 0, 2}) {
                    var match = new org.eclipse.jdt.core.search.SearchMatch(null, 0, offset, 1, participant, resource);
                    match.setElement(element);
                    for (java.util.function.Function<org.eclipse.core.resources.IFile, String> sourceOf :
                            java.util.List.<java.util.function.Function<org.eclipse.core.resources.IFile, String>>of(f -> null, unread, f -> "a\nb")) {
                        var hit = (org.sterl.llmpeon.tool.AiReponseBuilder.ReferenceHit) method.invoke(null, match, sourceOf);
                        String expectedPath = resource == null
                                ? element == javaElement ? javaElement.getElementName() : "(unknown location)"
                                : resource == file ? "/test_project/src/org/sterl/fixture/Alpha.java" : "/test_project";
                        org.junit.Assert.assertEquals(expectedPath, hit.path());
                        String source = null;
                        if (resource == file && offset >= 0) {
                            try { source = sourceOf.apply(file); } catch (RuntimeException ignored) {}
                        }
                        Integer expectedLine = source == null ? null : offset == 0 ? 1 : 2;
                        org.junit.Assert.assertEquals(expectedLine, hit.line());
                    }
                }
            }
        }
    }

    private void createReferences(int count) throws Exception {
        String target = "RefTarget" + count;
        eclipseWriteFile("src/org/sterl/fixture/" + target + ".java",
                "package org.sterl.fixture; public class " + target + " {}\n");
        var source = new StringBuilder("package org.sterl.fixture;\npublic class RefUser" + count + " {\n");
        for (int i = 0; i < count; i++) source.append("    private ").append(target).append(" f").append(i).append(";\n");
        source.append("}\n");
        eclipseWriteFile("src/org/sterl/fixture/RefUser" + count + ".java", source.toString());
        project.build(org.eclipse.core.resources.IncrementalProjectBuilder.FULL_BUILD, new NullProgressMonitor());
    }

    private long referenceLineCount(String result) {
        return result.lines().filter(line -> line.contains(" @ lines: "))
                .mapToLong(line -> line.substring(line.indexOf(" @ lines: ") + 10).split(", ").length).sum();
    }

    private static final String FIXTURE_PACKAGE = "org.sterl.fixture";
    private EclipseCodeNavigationTool subject = new EclipseCodeNavigationTool();

    @Test
    public void test_JdtUtil_find_type() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var type = JdtUtil.findType(
                FIXTURE_PACKAGE, "Alpha", new NullProgressMonitor(), PeonTestFixture.PROJECT_NAME);

        assertNotNull(type.get());
    }

    @Test
    public void test_find_type() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var result = subject.eclipseFindJavaType("Alpha", null, PeonTestFixture.PROJECT_NAME);
        assertContains(result, "Alpha");
        assertContains(result, FIXTURE_PACKAGE);

        result = subject.eclipseFindJavaType("Alpha", FIXTURE_PACKAGE, PeonTestFixture.PROJECT_NAME);
        assertContains(result, "Alpha");
        assertContains(result, FIXTURE_PACKAGE);

        result = subject.eclipseFindJavaType("Alph*", null, PeonTestFixture.PROJECT_NAME);
        assertContains(result, "Alpha");
        assertContains(result, FIXTURE_PACKAGE);
    }

    @Test
    public void test_type_pattern() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var result = subject.eclipseFindJavaType(
                "Alpha*", "org.sterl.*", PeonTestFixture.PROJECT_NAME);

        assertContains(result, "Alpha");
        assertContains(result, FIXTURE_PACKAGE);
    }
}
