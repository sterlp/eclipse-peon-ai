package org.sterl.llmpeon.test;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Optional;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.sterl.llmpeon.mock.MockLlmServer;
import org.sterl.llmpeon.shared.ChatMessageUtil;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;

/**
 * Base for pure unit tests — no Eclipse dependencies.
 * Provides assertion helpers and MockLlmServer lifecycle.
 */
public abstract class AbstractUnitTest {

    protected final MockLlmServer mockLlmServer = new MockLlmServer();

    @After
    public void after() {
        mockLlmServer.stop();
    }

    @Before
    public void before() {
        mockLlmServer.start();
    }

    // === Statische Helper ===

    public static void assertContains(String value, String expected) {
        assertNotNull("Expected to find " + expected, value);
        assertTrue("Expected:\n" + value + "\nto contain:\n" + expected, value.contains(expected));
    }

    public static void assertHasNoUserMessageWith(Collection<ChatMessage> messages, String content) {
        var textMessages = messages.stream()
                .filter(m -> m instanceof UserMessage)
                .map(m -> ChatMessageUtil.toString(m))
                .toList();
        assertHasNoMessageWith(textMessages, content);
    }

    public static void assertHasNoMessageWith(Collection<String> textMessages, String content) {
        var match = textMessages.stream().filter(m -> m.contains(content)).findAny();
        assertTrue("Found match: \n" + content + "\nin:\n" + match.orElse(null), match.isEmpty());
    }

    public static void assertIsEmpty(Optional<?> v) {
        assertTrue("Expected optional to be empty", v.isEmpty());
    }

    public static void assertIsPresent(Optional<?> v) {
        assertTrue("Expected optional to have a value", v.isPresent());
    }

    public static void assertHasUserMessageWith(Collection<? extends ChatMessage> messages, String content) {
        var textMessages = messages.stream()
                .filter(m -> m instanceof UserMessage)
                .map(m -> ChatMessageUtil.toString(m))
                .toList();
        assertHasMessageWith(textMessages, content);
    }

    public static void assertHasMessageWith(Collection<String> textMessages, String content) {
        var match = textMessages.stream().filter(m -> m.contains(content)).findAny();
        assertTrue("Could not find: \n" + content + "\nin:\n"
                + textMessages.stream().collect(Collectors.joining("\n")), match.isPresent());
    }

    /**
     * Writes a private field of a production object — for the cases where a collaborator is built
     * inside a constructor and the only honest observation point is that field (e.g. replacing a
     * panel's status line to see what a repaint pushed into it).
     */
    public static void setField(Object target, String name, Object value) {
        try {
            field(target, name).set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("field '" + name + "' not writable on " + target.getClass(), e);
        }
    }

    /**
     * Reads a private field of a production object — for the cases where a value is only reachable
     * as a field, e.g. the problem handler a panel installed on its own MCP service, which the test
     * then calls the way the service would.
     */
    @SuppressWarnings("unchecked")
    public static <T> T getField(Object target, String name) {
        try {
            return (T) field(target, name).get(target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("field '" + name + "' not readable on " + target.getClass(), e);
        }
    }

    /** The declared field of the object or any of its superclasses — a test double may subclass. */
    private static Field field(Object target, String name) throws NoSuchFieldException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                var field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException stillUpTheHierarchy) {
                // the declaring class is further up, or absent — the last one names the target
            }
        }
        throw new NoSuchFieldException(name);
    }
}
