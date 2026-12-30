package org.sterl.llmpeon.test;

import static org.junit.Assert.assertTrue;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.runtime.IPath;
import org.sterl.llmpeon.mcp.CodegraphProbe;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService;
import org.sterl.llmpeon.shared.FileUtils;
import org.sterl.llmpeon.tool.ToolService;

/**
 * The codegraph test doubles, used by every test that has to prove a CONNECTION without starting a
 * server: the connection lifecycle tests (R-CG-1/3/4, ADR-0069) and the window-ownership tests
 * (R-SC-1, org.sterl.llmpeon/docs/tabs/shared-connections.md). One implementation on purpose — a
 * second copy of these fakes could drift from the seam it is supposed to prove.
 */
public final class CodegraphTestDoubles {

    private CodegraphTestDoubles() {
    }

    /**
     * A project handle without a workspace project: the connection only ever reads the name and the
     * location, so a proxy is enough and the fixture stays independent of any real project.
     */
    public static IProject projectProxy(String name, String diskPath) {
        return (IProject) Proxy.newProxyInstance(IProject.class.getClassLoader(),
                new Class<?>[] { IProject.class }, (proxy, method, args) -> switch (method.getName()) {
                    case "getName" -> name;
                    case "getRawLocation" -> IPath.fromOSString(diskPath);
                    case "getLocation" -> IPath.fromOSString(diskPath);
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "IProject(" + name + ")";
                    default -> primitiveDefault(method.getReturnType());
                });
    }

    private static Object primitiveDefault(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) return null;
        if (type == boolean.class) return false;
        if (type == long.class) return 0L;
        if (type == double.class) return 0d;
        if (type == float.class) return 0f;
        return 0;
    }

    /**
     * The shared delete capability plus a claim: an entry the run could not delete fails the test
     * that left it, instead of quietly outliving it in the temp directory.
     */
    public static void deleteRecursively(Path dir) {
        assertTrue("cleanup left entries in " + dir, FileUtils.deleteRecursively(dir).isEmpty());
    }

    /** Canned probe: binary hint + indexed roots (R-CG-2): a project inside one of the roots
     *  resolves to the nearest such root (mimics the real probe's upward walk); no hit = no index. */
    public static class FakeProbe implements CodegraphProbe {
        public final Optional<Path> binary;
        public final List<Path> indexedRoots; // empty = no index anywhere

        public FakeProbe(Optional<Path> binary, Path... indexedRoots) {
            this.binary = binary;
            this.indexedRoots = List.of(indexedRoots);
        }

        @Override
        public Optional<Path> findBinary() {
            return binary;
        }

        @Override
        public Optional<Path> findIndexWorkDir(Path projectDiskPath) {
            for (var dir = projectDiskPath; dir != null; dir = dir.getParent()) {
                if (indexedRoots.contains(dir)) return Optional.of(dir);
            }
            return Optional.empty();
        }
    }

    /**
     * ADR-0069 seam: the createMcpService factory is swapped for canned fakes (config
     * captured, connect/disconnect counted, optional failure, canned instructions).
     */
    public static class RecordingService extends CodegraphConnectionService {
        public final List<FakeMcpService> createdFakes = new ArrayList<>();
        public RuntimeException nextConnectFailure;
        public String cannedInstructions;

        public RecordingService(Supplier<IProject> projectRef, List<ToolService> registries, CodegraphProbe probe) {
            super(projectRef, registries, probe);
        }

        @Override
        public McpService createMcpService(McpServerConfig config) {
            var fake = new FakeMcpService(List.of(config));
            fake.failure = nextConnectFailure;
            fake.instructions = cannedInstructions;
            createdFakes.add(fake);
            return fake;
        }
    }

    /** Canned McpService: no real transport, counts connect/disconnect, canned specs + instructions. */
    public static class FakeMcpService extends McpService {
        public final List<McpServerConfig> configured;
        public RuntimeException failure;
        public String instructions;
        public int connectCalls;
        public int disconnectCalls;

        public FakeMcpService(List<McpServerConfig> configured) {
            super(configured);
            this.configured = configured;
        }

        @Override
        public void connect() {
            connectCalls++;
            if (failure != null) throw failure;
        }

        @Override
        public List<dev.langchain4j.agent.tool.ToolSpecification> getToolSpecifications() {
            return List.of(dev.langchain4j.agent.tool.ToolSpecification.builder()
                    .name("codegraph_explore").description("explore").build());
        }

        @Override
        public boolean hasTool(String toolName) {
            return "codegraph_explore".equals(toolName);
        }

        @Override
        public Optional<String> instructionsOf(String serverName) {
            return Optional.ofNullable(instructions);
        }

        @Override
        public void disconnect() {
            disconnectCalls++;
        }
    }

    /**
     * Recorder registry: captures group-scoped adoptions/detaches without opening a real
     * MCP connection; the no-arg disconnectMcp() models the user MCP path (toggle off).
     */
    public static class RecordingToolService extends ToolService {
        public final Map<String, McpService> adopted = new HashMap<>();
        public final List<String> disconnectedGroups = new ArrayList<>();
        public boolean userDisconnected;

        public RecordingToolService() {
            super(false);
        }

        @Override
        public void adoptMcpGroup(String group, McpService service) {
            adopted.put(group, service);
        }

        @Override
        public void disconnectMcp(String group) {
            disconnectedGroups.add(group);
        }

        @Override
        public void disconnectMcp() {
            userDisconnected = true;
        }
    }
}
