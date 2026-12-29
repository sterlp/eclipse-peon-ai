package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.sterl.llmpeon.parts.AIChatView;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Structural wiring check of the chat view's e4 fragment (fragment.e4xmi): a Command for the
 * agent-memory action and a Handler pointing at {@code org.sterl.llmpeon.parts.toolbar.AgentMemoryHandler}
 * exist and reference each other, and the part descriptor carries NO toolbar — the toolbar is
 * built at runtime by {@code AIChatView.ensureChatToolbar} (the single mechanism: persisted
 * MParts from older versions never receive a descriptor toolbar via model merge). Pure XML
 * structure — headless, no e4 runtime; rendering the toolbar and executing the handler needs
 * the workbench and is covered by the manual check.
 */
public class FragmentModelTest {

    private static final String XI_NS = "http://www.w3.org/2001/XMLSchema-instance";
    private static final String DESCRIPTOR_TYPE = "basic:PartDescriptor";
    private static final String TOOL_ITEM_TYPE = "menu:HandledToolItem";
    private static final String COMMAND_TYPE = "commands:Command";
    private static final String HANDLER_TYPE = "commands:Handler";
    private static final String HANDLER_CLASS =
            "bundleclass://org.sterl.llmpeon/org.sterl.llmpeon.parts.toolbar.AgentMemoryHandler";

    @Test
    public void fragmentWiresCommandAndHandlerWithoutDescriptorToolbar() throws Exception {
        Document doc = fragmentModel();
        List<Element> all = descendants(doc.getDocumentElement());

        // GIVEN the chat view's part descriptor
        Element descriptor = firstOfType(all, DESCRIPTOR_TYPE, "PartDescriptor");
        assertEquals("test.partDescFragment.ASampleE4View", attr(descriptor, "elementId"));

        // THEN it carries NO toolbar — the runtime toolbar in AIChatView is the only mechanism
        assertTrue("the descriptor must not carry a toolbar — runtime toolbar is the single mechanism",
                directChildrenOfType(descriptor, "toolbar").isEmpty());
        assertTrue("no HandledToolItem may remain in the fragment — the runtime builds it",
                ofType(all, TOOL_ITEM_TYPE).isEmpty());

        // THEN a Command for the memory action exists
        Element command = firstOfType(all, COMMAND_TYPE, "Command");
        assertEquals("org.sterl.llmpeon.command.showAgentMemory", attr(command, "elementId"));

        // THEN a Handler executes that command via the thin AgentMemoryHandler class
        Element handler = firstOfType(all, HANDLER_TYPE, "Handler");
        assertEquals("org.sterl.llmpeon.handler.showAgentMemory", attr(handler, "elementId"));
        assertEquals(HANDLER_CLASS, attr(handler, "contributionURI"));

        // THEN the handler's command reference resolves to that Command element
        Element referenced = firstWithXmiId(all, attr(handler, "command"));
        assertNotNull("the handler's command reference must resolve in fragment.e4xmi", referenced);
        assertEquals("handler and command must reference the same element", command, referenced);
    }

    private Document fragmentModel() throws Exception {
        try (InputStream in = AIChatView.class.getClassLoader().getResourceAsStream("fragment.e4xmi")) {
            assertNotNull("fragment.e4xmi must be packaged in the org.sterl.llmpeon bundle", in);
            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(in);
        }
    }

    // -------------------------------------------------------------------------
    // XML helpers — XMI models carry the real type in xsi:type, ids in xmi:id
    // -------------------------------------------------------------------------

    private static List<Element> descendants(Element root) {
        var result = new ArrayList<Element>();
        collect(root, result);
        return result;
    }

    private static void collect(Element element, List<Element> out) {
        NodeList kids = element.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            if (kids.item(i) instanceof Element e) {
                out.add(e);
                collect(e, out);
            }
        }
    }

    private static List<Element> ofType(List<Element> all, String xsiType) {
        var result = new ArrayList<Element>();
        for (Element e : all) if (xsiType.equals(typeOf(e))) result.add(e);
        return result;
    }

    private static Element firstOfType(List<Element> all, String xsiType, String what) {
        var found = ofType(all, xsiType);
        assertTrue("no <" + what + "> element in fragment.e4xmi", !found.isEmpty());
        return found.get(0);
    }

    private static Element firstWithXmiId(List<Element> all, String xmiId) {
        for (Element e : all) if (!xmiId.isEmpty() && xmiId.equals(attr(e, "id"))) return e;
        return null;
    }

    private static List<Element> directChildrenOfType(Element parent, String localName) {
        var result = new ArrayList<Element>();
        NodeList kids = parent.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) {
            if (kids.item(i) instanceof Element e && localName.equals(e.getLocalName())) result.add(e);
        }
        return result;
    }

    private static String typeOf(Element e) {
        return e.getAttributeNS(XI_NS, "type");
    }

    /** Reads an attribute by local name — works with or without a namespace prefix. */
    private static String attr(Element e, String localName) {
        String plain = e.getAttribute(localName);
        if (!plain.isEmpty()) return plain;
        Attr attrs = (Attr) e.getAttributes().getNamedItemNS(null, localName);
        if (attrs != null) return attrs.getValue();
        for (int i = 0; i < e.getAttributes().getLength(); i++) {
            Attr a = (Attr) e.getAttributes().item(i);
            if (localName.equals(a.getLocalName())) return a.getValue();
        }
        return "";
    }
}
