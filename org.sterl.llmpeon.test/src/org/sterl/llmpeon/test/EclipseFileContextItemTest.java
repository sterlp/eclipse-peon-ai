package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assume.assumeTrue;

import org.junit.Test;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.context.EclipseFileContextItem;
import org.sterl.llmpeon.shared.FileLines;

/**
 * S3 (org.sterl.llmpeon.core/docs/context-message-concept.md): the file context item renders a block whose body is the
 * line-numbered content for an existing file and {@code null} (nothing to inject, no exception)
 * for a missing file or project.
 */
public class EclipseFileContextItemTest extends AbstractIntegrationTest {

    @Test
    public void render_returnsBlock_whenFileExists() {
        // GIVEN
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        eclipseWriteFile("/test_project/docs/test-memory.md", "memory content");
        var workspacePath = "/" + project.getName() + "/docs/test-memory.md";

        // WHEN
        var item = new EclipseFileContextItem("docs/test-memory.md", () -> project);

        // THEN — dedup key is the block's exact start line
        assertEquals(TaggedInput.PREFIX + "context: " + workspacePath, item.dedupKey());
        assertEquals(workspacePath, item.label());
        assertEquals("context: " + workspacePath, item.render().head());
        assertEquals(TaggedInput.PREFIX + item.render().head(), item.dedupKey());
        assertEquals("context: env", new org.sterl.llmpeon.context.StaticContextItem().render().head());
        // AND — the render body is the line-numbered content
        assertEquals(FileLines.format("memory content"), item.render().body());
    }

    @Test
    public void render_returnsNull_whenFileMissing() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var item = new EclipseFileContextItem("docs/does-not-exist.md", () -> project);

        assertNull(item.render());
    }

    @Test
    public void render_returnsNull_whenProjectNull() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var item = new EclipseFileContextItem("docs/any.md", null);

        assertNull(item.render());
        assertNull(item.label());
        assertNull(item.dedupKey());
    }
}
