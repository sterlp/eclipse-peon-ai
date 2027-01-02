package org.sterl.llmpeon.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.core.resources.IProject;
import org.eclipse.core.resources.IResource;
import org.eclipse.core.resources.ResourcesPlugin;
import org.eclipse.core.runtime.NullProgressMonitor;
import org.eclipse.core.runtime.Platform;
import org.eclipse.core.runtime.preferences.InstanceScope;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.osgi.service.prefs.BackingStoreException;
import org.sterl.llmpeon.StreamMock;
import org.sterl.llmpeon.agent.AiAgent;
import org.sterl.llmpeon.agent.AiDevAgent;
import org.sterl.llmpeon.agent.model.TaggedInput;
import org.sterl.llmpeon.agent.AiPlanAgent;
import org.sterl.llmpeon.agent.AiReviewAgent;
import org.sterl.llmpeon.ai.AgentModelConfig;
import org.sterl.llmpeon.ai.AiProvider;
import org.sterl.llmpeon.ai.ConfiguredChatModel;
import org.sterl.llmpeon.ai.LlmConfig;
import org.sterl.llmpeon.context.ContextItem;
import org.sterl.llmpeon.context.UserContext;
import org.sterl.llmpeon.memory.ThreadSafeMemory;
import org.sterl.llmpeon.mcp.CodegraphProbe;
import org.sterl.llmpeon.mcp.McpServerConfig;
import org.sterl.llmpeon.mcp.McpService;
import org.sterl.llmpeon.parts.PeonConstants;
import org.sterl.llmpeon.parts.ai.ChatWindowServices;
import org.sterl.llmpeon.parts.ai.CodegraphConnectionService;
import org.sterl.llmpeon.parts.ai.PeonAiService;
import org.sterl.llmpeon.parts.ai.component.AgentContextComponent;
import org.sterl.llmpeon.parts.config.McpPreferenceInitializer;
import org.sterl.llmpeon.parts.shared.JdtUtil;
import org.sterl.llmpeon.parts.tools.AskUserTool;
import org.sterl.llmpeon.parts.tools.EclipseGrepTool;
import org.sterl.llmpeon.parts.tools.EclipseWorkspaceWriteFileTool;
import org.sterl.llmpeon.plan.ProjectPlanTool;
import org.sterl.llmpeon.plan.PlanFiles;
import org.sterl.llmpeon.parts.tools.debug.JavaDebugTool;
import org.sterl.llmpeon.parts.tools.memory.WorkspaceMemoryTool;
import org.sterl.llmpeon.poagent.AiPoAgent;
import org.sterl.llmpeon.poagent.tools.PoDelegateTool;
import org.sterl.llmpeon.scaffold.AiScaffoldAgent;
import org.sterl.llmpeon.scaffold.ReloadConfigTool;
import org.sterl.llmpeon.skill.SkillService;
import org.sterl.llmpeon.shared.ChatMessageUtil;
import org.sterl.llmpeon.docslinter.DocsIdTool;
import org.sterl.llmpeon.docslinter.DocsLinterTool;
import org.sterl.llmpeon.tool.ToolLoopRequest;
import org.sterl.llmpeon.tool.ToolService;
import org.sterl.llmpeon.tool.tools.CompactSessionTool;
import org.sterl.llmpeon.tool.tools.DiskFileReadTool;
import org.sterl.llmpeon.tool.tools.DiskFileWriteTool;
import org.sterl.llmpeon.tool.tools.DiskGrepTool;
import org.sterl.llmpeon.tool.tools.SearchAgentTool;
import org.sterl.llmpeon.tool.tools.ShellTool;
import org.sterl.llmpeon.tool.tools.SkillTool;
import org.sterl.llmpeon.tool.web.WebGetTool;

import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;

public class PeonAiServiceTest extends AbstractIntegrationTest {

    private PeonAiService aiService;
    private final StreamMock streamMock = new StreamMock();

    /** Wire key of the remembered agent (R5, org.sterl.llmpeon/docs/active-agent-persistence.md). */
    private static final String REMEMBERED_AGENT_KEY = "llm.activeAgent";

    /**
     * The remembered agent is workspace state: a leftover of an earlier test would restore into the
     * next service and make the start-agent assertions depend on the method order. Only the key is
     * cleared — {@code removeNode()} on this node would wipe every plugin preference.
     */
    private static void forgetRememberedAgent() {
        var prefs = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        prefs.remove(REMEMBERED_AGENT_KEY);
        try {
            prefs.flush();
        } catch (BackingStoreException e) {
            throw new IllegalStateException("Test cannot clear the remembered agent", e);
        }
    }

    @Before
    public void beforeEach() {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test")
                .url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                .build()
        );
        forgetRememberedAgent();
        aiService = new PeonAiService(() -> {}, null, null, null, ccm);
        aiService.setProject(project);
        aiService.clearAll();
        ccm.setChatModel(streamMock.buildOkMock());
        aiService.setProject(project);
    }

    @After
    public void forgetAgentAfterEach() {
        forgetRememberedAgent();
    }
    
    @Test
    public void setProjectWiresGrepTool() throws Exception {
        var otherProject = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_other");
        if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        otherProject.create(new NullProgressMonitor());
        otherProject.open(new NullProgressMonitor());
        otherProject.getFile("Other.java").create(new ByteArrayInputStream(
                "public class Other {}".getBytes(StandardCharsets.UTF_8)), true,
                new NullProgressMonitor());
        try {
            aiService.setProject(project);
            var grepTool = aiService.getSharedToolService().getTool(EclipseGrepTool.class).orElseThrow();

            String result = grepTool.eclipseGrepFiles("class", null, ".java");
            int selected = result.indexOf("/" + PeonTestFixture.PROJECT_NAME + "/");
            int other = result.indexOf("/aaa_other/");

            assertTrue("Expected selected Fixture hits: " + result, selected >= 0);
            assertTrue("Expected foreign project hit: " + result, other >= 0);
            assertTrue("Expected selected project before foreign project: " + result, selected < other);
        } finally {
            if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        }
    }

    @Test
    public void setProjectUpdatesDocsLinterWorkingDirectory() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var otherProject = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_linter");
        if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        otherProject.create(new NullProgressMonitor());
        otherProject.open(new NullProgressMonitor());
        try {
            aiService.setProject(project);
            aiService.setProject(otherProject);

            var linter = aiService.getSharedToolService().getTool(DocsLinterTool.class).orElseThrow();
            var expected = Path.of(JdtUtil.diskPathOf(otherProject)).toAbsolutePath().normalize();
            assertEquals("DocsLinterTool workingDir must follow setProject", expected, linter.getWorkingDir());
        } finally {
            if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        }
    }

    // R3
    @Test
    public void r3ShellDefaultCwdIsActiveProject() {
        var shell = aiService.getSharedToolService().getTool(ShellTool.class).orElseThrow();
        var expectedCwd = Path.of(JdtUtil.diskPathOf(project)).toAbsolutePath().normalize();

        var lines = shell.shellRunCommand(pwdCommand(), null, null, null).lines().toList();

        assertEquals("first line must disclose the effective cwd: " + lines, "cwd=" + expectedCwd, lines.get(1));
        assertEquals("must execute in the active project dir: " + lines, expectedCwd.toString(), lines.get(2));
    }

    // R3
    @Test
    public void r3ShellCwdFollowsProjectSwitchAtCallTime() throws Exception {
        var otherProject = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_other");
        if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        otherProject.create(new NullProgressMonitor());
        otherProject.open(new NullProgressMonitor());
        try {
            var shell = aiService.getSharedToolService().getTool(ShellTool.class).orElseThrow();

            aiService.setProject(otherProject);
            var expectedOther = Path.of(JdtUtil.diskPathOf(otherProject)).toAbsolutePath().normalize();

            var lines = shell.shellRunCommand(pwdCommand(), null, null, null).lines().toList();

            assertEquals("cwd must follow setProject at call time: " + lines, "cwd=" + expectedOther, lines.get(1));
            assertEquals("must execute in the new project dir: " + lines, expectedOther.toString(), lines.get(2));
        } finally {
            aiService.setProject(project);
            if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        }
    }

    // R3
    @Test
    public void r3ShellNoProjectFallsBackToProcessCwd() {
        try {
            aiService.setProject(null);
            var shell = aiService.getSharedToolService().getTool(ShellTool.class).orElseThrow();

            var lines = shell.shellRunCommand("echo hi", null, null, null).lines().toList();

            var expectedCwd = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
            assertEquals("no project -> process CWD, disclosed: " + lines, "cwd=" + expectedCwd, lines.get(1));
            assertEquals("the command must still run: " + lines, "hi", lines.get(2));
        } finally {
            aiService.setProject(project);
        }
    }

    /** prints the current working directory */
    private static String pwdCommand() {
        return System.getProperty("os.name").toLowerCase().contains("win") ? "cd" : "pwd";
    }

    @Test(timeout = 60_000)
    public void referenceLimitIsExposedToDevAndPlan() {
        for (var agent : List.of(aiService.getAgent(AiDevAgent.NAME).orElseThrow(),
                aiService.getAgent(AiPlanAgent.NAME).orElseThrow())) {
            var executor = agent.getToolService().getExecutors().stream()
                    .filter(e -> e.getSpec().name().equals("eclipseFindReferences"))
                    .filter(agent::isToolActive).findFirst().orElseThrow();
            var schema = executor.getSpec().parameters();
            assertTrue(schema.properties().get("limit") instanceof dev.langchain4j.model.chat.request.json.JsonIntegerSchema);
            assertFalse(schema.required().contains("limit"));
            assertEquals("max references to list. Default 50, max 500.", schema.properties().get("limit").description());
        }
    }

    @Test
    public void test_compact_tool() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var compressor = aiService.getToolService().getTool(CompactSessionTool.class);
        assertIsPresent(compressor);
        
        // AND
        var comp = aiService.getToolService().toolSpecifications().stream()
            .filter(t -> t.name().equalsIgnoreCase(CompactSessionTool.NAME))
            .findAny();
        assertIsPresent(comp);
    }

    @Test
    public void poAgentToolServiceContainsAskUser() {
        // GIVEN a service built with a question presenter (R17)
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var svc = newServiceWithPresenter((question, answers, onAnswer) -> { });
        var po = svc.getAgents().stream().filter(AiPoAgent.class::isInstance)
                .map(AiPoAgent.class::cast).findFirst().orElseThrow();

        // THEN Jon's curated tool service contains askUser (same instance as the shared service)
        var askUser = svc.getSharedToolService().getTool(AskUserTool.class);
        assertIsPresent(askUser);
        assertSame(askUser.get(), po.getToolService().getTool(AskUserTool.class).orElseThrow());
    }

    @Test
    public void test_jon_gets_shared_skill_tool() {
        // GIVEN a running service (R16)
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var po = aiService.getAgents().stream().filter(AiPoAgent.class::isInstance)
                .map(AiPoAgent.class::cast).findFirst().orElseThrow();

        // THEN Jon's curated tool service contains the SAME shared SkillTool instance
        var sharedSkillTool = aiService.getSharedToolService().getTool(SkillTool.class);
        assertIsPresent(sharedSkillTool);
        assertSame(sharedSkillTool.get(), po.getToolService().getTool(SkillTool.class).orElseThrow());
    }

    @Test
    public void poAgentSlavesStillFilterAskUser() {
        // GIVEN a service built with a question presenter (R17)
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var svc = newServiceWithPresenter((question, answers, onAnswer) -> { });
        var po = svc.getAgents().stream().filter(AiPoAgent.class::isInstance)
                .map(AiPoAgent.class::cast).findFirst().orElseThrow();
        var askUser = svc.getSharedToolService().getExecutors().stream()
                .filter(e -> e.getTool() instanceof AskUserTool).findFirst().orElseThrow();

        // THEN Plan / Review / Dev still filter askUser out (R9 unchanged)
        for (var slaveName : List.of("Plan", "Review", "Dev")) {
            var slave = po.getTeam().stream().filter(n -> n.getName().equals(slaveName))
                    .findFirst().orElseThrow();
            assertFalse(slaveName + " must not get askUser (R9)", slave.isToolActive(askUser));
        }
    }

    /** Builds a test service with a no-op question presenter — tool-set checks only, never presented. */
    private PeonAiService newServiceWithPresenter(AskUserTool.QuestionPresenter presenter) {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test")
                .url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                .build());
        ccm.setChatModel(streamMock.buildOkMock());
        forgetRememberedAgent();
        var svc = new PeonAiService(() -> {}, null, null, null, ccm, presenter);
        svc.setProject(project);
        return svc;
    }

    
    @Test
    public void test_onHandoff() {
        // GIVEN
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(aiService.getAgents().stream().filter(a -> a.getName().equals(AiPlanAgent.NAME)).findFirst().orElseThrow());
        // AND
        aiService.getActiveAgent().getMemory().clear();
        // AND no plan in the workspace — setProject re-establishes the reference of an active plan
        // agent (R-PT-5), so the delete has to precede the binding for this GIVEN to hold. The base
        // helper, because a fresh fixture has no plan folder at all and R-WN-6 makes the tool refuse one.
        eclipseDeleteResource("peon-plan");
        aiService.setProject(project);

        // WHEN
        assertFalse(aiService.onHandoff());
        // AND
        aiService.getActiveAgent().getMemory().add(AiMessage.from("Very good plan"));
        assertTrue(aiService.onHandoff());
        
        // THEN
        assertEquals(AiDevAgent.NAME, aiService.getActiveAgent().getName());
        var messages = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(messages, "Very good plan");
        // AND no plan ref
        assertHasNoUserMessageWith(messages, PlanFiles.ACTIVE_PLAN);
        
    }

    @Test
    public void test_switch_disk_off() {
        // GIVEN
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.updateConfig(aiService.getConfig().toBuilder().diskToolsEnabled(true).build());
        assertIsPresent(aiService.getToolService().getTool(DiskGrepTool.class));
        assertIsPresent(aiService.getToolService().getTool(DiskFileReadTool.class));
        assertIsPresent(aiService.getToolService().getTool(DiskFileWriteTool.class));
        
        // WHEN
        aiService.updateConfig(aiService.getConfig().toBuilder().diskToolsEnabled(false).build());
        
        // THEN
        assertIsEmpty(aiService.getToolService().getTool(DiskGrepTool.class));
        assertIsEmpty(aiService.getToolService().getTool(DiskFileReadTool.class));
        assertIsEmpty(aiService.getToolService().getTool(DiskFileWriteTool.class));
        
        assertIsPresent(aiService.getToolService().getTool(CompactSessionTool.class));
    }
    
    @Test
    public void test_message_order() throws IOException {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("Pong"));
        var skills = PeonTestFixture.repoRoot().toPath().resolve(SkillService.PROJECT_SKILLS_DIR);
        assertTrue(Files.exists(skills));
        aiService.getSkillService().refresh(skills);

        // WHEN
        aiService.getActiveAgent().call("Ping", null);

        // THEN — find user message with "Ping" and AI response with "Pong"
        var msg = aiService.getActiveAgent().getMemory().getCopy();
        var userMsg = msg.stream().filter(m -> m instanceof UserMessage).map(UserMessage.class::cast).toList();
        var aiMsg = msg.stream().filter(m -> m instanceof AiMessage).map(AiMessage.class::cast).toList();
        assertTrue("Should have user message", userMsg.size() >= 1);
        assertTrue("Should have AI message", aiMsg.size() >= 1);
        assertEquals("Pong", aiMsg.get(aiMsg.size() - 1).text());
    }
    
    @Test
    public void test_has_read_skill_tool() throws IOException {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("Pong"));
        
        // WHEN
        aiService.getActiveAgent().call("Ping", null);
        
        // THEN
        assertNotNull(mockLlmServer.getCapturedTool("readSkill"));
    }
    
    @Test
    public void test_has_agents_md() throws IOException {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl())
                .build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("Pong"));
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed")); // for compact
        eclipseWriteFile("AGENTS.md", "# Test Specifics");

        // WHEN
        aiService.call("Ping", null);

        // AND — turn context is restored after compact (not injected on first call)
        aiService.getActiveAgent().compact(null, null);
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(memory, "# Test Specifics");
    }

    @Test
    public void testHandoffStandingOrderWithPlan() {
        // GIVEN: plan agent with a saved plan
        //assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var plan = """
                # Test Plan
                asdasdsad
                asdasdasd
                asdasddas
                """;
        aiService.setActiveAgent(AiPlanAgent.NAME);
        aiService.getToolService().getTool(ProjectPlanTool.class).get().planSave(plan);

        // WHEN: handoff occurs
        boolean handedOff = aiService.onHandoff();
        aiService.call(null, null);

        // THEN: handoff succeeded and agent switched
        assertTrue("handoff should succeed with a plan", handedOff);
        assertEquals(AiDevAgent.NAME, aiService.getActiveAgent().getName());

        // AND: plan path + content land in the FIRST user message of the dev agent
        // (context folded into the user message, not a separate/later one — survives truncateMiddle)
        var firstMsg = aiService.getActiveAgent().getMemory().getCopy().get(0);
        assertTrue("first message must be a UserMessage", firstMsg instanceof UserMessage);
        var firstText = ChatMessageUtil.toString(firstMsg);
        assertContains(firstText, "peon-plan/active-plan.md"); // plan path
        assertContains(firstText, "# Test Plan");           // plan content

        // AND: first get() returns the handoff standing order (rendered)
        streamMock.assertCount("Handover from " + AiPlanAgent.NAME, 1);

        // AND: second get() contains still the reference to the plan
        aiService.call("Rückfrage", null);
        streamMock.assertCount(plan, 1);
        streamMock.assertCount("Handover from", 1);
// Count messages, not path mentions: unchanged project info is deduped; the first message retains the handoff and plan.
        streamMock.assertCount("peon-plan/active-plan.md", 1);
    }

    /**
     * R-PT-4: archiving releases the in-memory plan reference, so the next handoff cannot see the
     * moved file as "plan exists" and clear the dev memory for an empty plan.
     */
    // R-PT-4
    // UC-PT-4
    @Test
    public void archivedPlanReleasesReferenceNoGhostHandoff() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN: plan agent active with a saved plan, its memory empty (no chat-plan fallback)
        aiService.setActiveAgent(AiPlanAgent.NAME);
        var planTool = aiService.getToolService().getTool(ProjectPlanTool.class).orElseThrow();
        planTool.planSave("# Test Plan\nhandoff must stay honest\n");
        var devAgent = aiService.getAgents().stream()
                .filter(a -> AiDevAgent.NAME.equals(a.getName())).findFirst().orElseThrow();
        devAgent.getMemory().add(UserMessage.from("KEEP ME"));
        try {
            // WHEN: the plan is archived and the next handoff runs
            planTool.planImplemented();

            // THEN: no handoff on an archived plan — and the dev memory survives
            assertFalse("an archived plan must not hand off", aiService.onHandoff());
            assertEquals(AiPlanAgent.NAME, aiService.getActiveAgent().getName());
            assertHasUserMessageWith(devAgent.getMemory().getCopy(), "KEEP ME");
            assertHasNoUserMessageWith(devAgent.getMemory().getCopy(), PlanFiles.ACTIVE_PLAN);
        } finally {
            eclipseDeleteResource("/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.PLAN_DIR);
        }
    }

    /**
     * R-PT-4 hardening: a plan file deleted outside planImplemented is the same ghost — empty plan
     * text counts as "no plan", so the dev memory stays and the handoff reports no success.
     */
    // R-PT-4
    // UC-PT-4
    @Test
    public void deletedPlanFileHandoffsLikeNoPlan() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN: a live plan reference whose file is then deleted without planImplemented
        aiService.setActiveAgent(AiPlanAgent.NAME);
        var planTool = aiService.getToolService().getTool(ProjectPlanTool.class).orElseThrow();
        planTool.planSave("# Test Plan\nnever delivered\n");
        var devAgent = aiService.getAgents().stream()
                .filter(a -> AiDevAgent.NAME.equals(a.getName())).findFirst().orElseThrow();
        devAgent.getMemory().add(UserMessage.from("KEEP ME"));
        eclipseDeleteResource("/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN);
        var planRef = ((AgentContextComponent) readField(aiService, "agentContext")).planRef();
        assertNotNull("the reference must still be live, otherwise the ghost is not the case under test", planRef);
        assertFalse("the plan file must be gone", planRef.exists());

        // WHEN
        boolean handedOff = aiService.onHandoff();

        // THEN: reported as "no plan" — dev memory untouched, agent unchanged
        assertFalse("an empty plan must never report a successful handoff", handedOff);
        assertEquals(AiPlanAgent.NAME, aiService.getActiveAgent().getName());
        assertHasUserMessageWith(devAgent.getMemory().getCopy(), "KEEP ME");
        assertHasNoUserMessageWith(devAgent.getMemory().getCopy(), PlanFiles.ACTIVE_PLAN);
    }

    /**
     * R-PT-4 hardening: the reference header of readPlan() must not turn an empty plan into a real
     * one — the raw file body decides, so an empty active-plan.md hands off like "no plan" too.
     */
    // R-PT-4
    // UC-PT-4
    @Test
    public void emptyPlanFileHandoffsLikeNoPlan() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN: a live plan reference whose file exists but holds nothing but whitespace
        aiService.setActiveAgent(AiPlanAgent.NAME);
        var planTool = aiService.getToolService().getTool(ProjectPlanTool.class).orElseThrow();
        planTool.planSave("# Test Plan\nnever delivered\n");
        var devAgent = aiService.getAgents().stream()
                .filter(a -> AiDevAgent.NAME.equals(a.getName())).findFirst().orElseThrow();
        devAgent.getMemory().add(UserMessage.from("KEEP ME"));
        eclipseWriteFile("/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN, "   \n");
        var planRef = ((AgentContextComponent) readField(aiService, "agentContext")).planRef();
        assertTrue("the file must exist and be blank, otherwise the header case is not the one under test",
                planRef.exists() && planRef.readString().isBlank());

        // WHEN
        boolean handedOff = aiService.onHandoff();

        // THEN: "no plan" — dev memory untouched, agent unchanged
        assertFalse("an empty plan file must never report a successful handoff", handedOff);
        assertEquals(AiPlanAgent.NAME, aiService.getActiveAgent().getName());
        assertHasUserMessageWith(devAgent.getMemory().getCopy(), "KEEP ME");
        assertHasNoUserMessageWith(devAgent.getMemory().getCopy(), PlanFiles.ACTIVE_PLAN);
    }


    
    @Test
    public void test_update_token_limit() throws IOException {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var config = aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build();
        aiService.updateConfig(config);

        // WHEN
        aiService.updateConfig(config.toBuilder().autoCompactAfter(4000).build());

        // THEN
        assertEquals(4000, aiService.getConfig().getAutoCompactAfter());
    }

    /**
     * Stale-supplier regression (plan B): the pre-delegation compact threshold must follow a live
     * {@code updateConfig} — the supplier reads the volatile {@code LlmConfig}, not the instance
     * captured when Jon's team was built. Under a bound method ref the default 80000 survived the
     * 4000 update (threshold 56000) and the 3500-token slave was never compacted.
     */
    @Test
    public void delegateCompactThresholdFollowsConfigUpdate() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        var delegate = jonDelegate();
        var slave = delegate.getPlanSlave();

        // GIVEN: the LLM points at the mock server (updateConfig rebuilds the base model)
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());

        // AND: the slave holds 3500 used tokens in 5 messages (above the 3-message compact minimum)
        seedSlaveMemoryWithCounter(slave, 3500);

        // WHEN: after the agent was built the budget drops to 4000 — 0.7 × 4000 = 2800 < 3500
        aiService.updateConfig(aiService.getConfig().toBuilder().autoCompactAfter(4000).build());
        assertEquals(4000, aiService.getConfig().getAutoCompactAfter());

        // THEN: the delegation compacts the slave BEFORE the request — the compressor's queued
        // summary is consumed into the slave's memory and the seed is gone (stale 80000 budget:
        // no compact → seed survives → red)
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed summary")); // the compressor
        mockLlmServer.queueResponse(AiMessage.aiMessage("plan done"));          // the delegation itself
        var reply = delegate.talkPlan("make a plan");

        assertTrue("the delegation must still run: " + reply, reply.contains("plan done"));
        assertFalse("seed must be gone after the pre-delegation compact",
                slave.getMemory().containsUserMessage("seed 0"));
        // THEN (R-CC-9): the summary rides in the reseed UserMessage, never as an AiMessage
        assertHasUserMessageWith(slave.getMemory().getCopy(), "compressed summary");

        // AND: autoCompactAfter = 0 (off, R-CIB-1) → no compact, even above the old threshold
        aiService.updateConfig(aiService.getConfig().toBuilder().autoCompactAfter(0).build());
        seedSlaveMemoryWithCounter(slave, 3500);
        mockLlmServer.queueResponse(AiMessage.aiMessage("plan done again"));
        var reply2 = delegate.talkPlan("make a plan");

        assertTrue("the delegation must still run: " + reply2, reply2.contains("plan done again"));
        assertTrue("0 = off: the seed must survive", slave.getMemory().containsUserMessage("seed 0"));
    }

    /** Seeds the slave's memory with 4 seed messages and sets the token counter to exactly {@code tokens}. */
    private static void seedSlaveMemoryWithCounter(AiAgent slave, int tokens) {
        var memory = slave.getMemory();
        for (int i = 0; i < 2; i++) {
            memory.add(UserMessage.from("seed " + i));
            memory.add(AiMessage.from("seed reply " + i));
        }
        // R-CC-19: addResult is forward-looking (provider input + chars/3 of the appended message),
        // so net the appended message's estimate out of the provider input to land at exactly `tokens`.
        var ai = AiMessage.from("counter seed");
        var input = tokens - ChatMessageUtil.estimateTokens(List.of(ai));
        memory.addResult(ChatResponse.builder()
                .aiMessage(ai)
                .tokenUsage(new TokenUsage(input, 0, input))
                .build(), List.of());
    }
    
    @Test
    public void test_AiScaffoldAgent_tools() {
        // GIVEN
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var config = aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build();
        aiService.updateConfig(config);
        aiService.setActiveAgent(AiScaffoldAgent.NAME);

        // WHEN — set turn context supplier and compact to restore context
        var agent = aiService.getActiveAgent();
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));
        agent.getMemory().add(UserMessage.from("pre-compact"));
        agent.getMemory().add(AiMessage.from("AI response..."));
        agent.getMemory().add(AiMessage.from("AI response 2..."));
        agent.compact(null, null);

        // THEN turn context restored after compact contains tool descriptions
        var memory = agent.getMemory().getCopy();
        assertHasUserMessageWith(memory, "- memoryAdd:");
    }
    
    @Test
    public void test_dedup_messages() {
        // GIVEN
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var config = aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build();

        aiService.updateConfig(config);
        aiService.setActiveAgent(AiDevAgent.NAME);
        // der bereits injizierte Kontext steht als gerenderter Block in der History — nur diese
        // Form findet der contains-Check wieder (Produktionsform, kein nackter Text)
        aiService.getActiveAgent().getMemory().add(UserMessage.from(renderedBlock("Text 1")));
        aiService.getActiveAgent().getMemory().add(UserMessage.from(renderedBlock("Text 2")));

        // WHEN — der call(...) ist die einzige Injektionsquelle; ein compact(...) wäre hier ein
        // SKIPPED_SMALL-No-op (2 Blocks < MIN_COMPACT_MESSAGES) und würde nur eine Wirkung vortäuschen
        aiService.getActiveAgent().setTurnContextSupplier(() -> List.of(
                new org.sterl.llmpeon.context.SimpleContextItem("Text 1"),
                new org.sterl.llmpeon.context.SimpleContextItem("Text 2"),
                new org.sterl.llmpeon.context.SimpleContextItem("Text 3"),
                new org.sterl.llmpeon.context.SimpleContextItem("Text 3"),
                new org.sterl.llmpeon.context.SimpleContextItem("Unique")));
        mockLlmServer.queueResponse(AiMessage.aiMessage("dedup reply"));
        aiService.getActiveAgent().call("Text 1", null);
        
        // THEN — verify turn context items reached memory and duplicates were handled
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        var blocks = blocksOf(memory);

        // Text 1 appears at least once (from turn context + call message)
        assertTrue("Text 1 should appear in memory", blocks.stream().anyMatch(t -> t.contains("Text 1")));

        // Text 2 steht in genau EINEM Block: der zweite Render darf ihn nicht erneut injizieren
        // (contains-Check) — mit kaputtem Check wären es zwei Blöcke.
        assertEquals("Text 2 should appear once", 1, blocks.stream().filter(t -> t.contains("Text 2")).count());

        // Text 3: Message-Granularität, weil die Doppelung aus der Supplier-Liste kommt und
        // renderTurnContext nur gegen die Memory deduppt — auf Block-Ebene wären es 2.
        // PO-Entscheidung offen (siehe Bericht), daher hier nicht neu gepinnt.
        var allTexts = memory.stream().map(ChatMessageUtil::toString).toList();
        assertEquals("Text 3 should appear once (dedupped)", 1, allTexts.stream().filter(t -> t.contains("Text 3")).count());

        // Unique appears once
        assertEquals("Unique should appear once", 1, blocks.stream().filter(t -> t.contains("Unique")).count());
    }
    
    /** Jon must be the first entry in the agent dropdown. */
    @Test
    public void test_po_is_first_agent() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        assertEquals(AiPoAgent.NAME, aiService.getAgents().get(0).getName());
    }

    /** Regression: Jon always has a model and persists selections in his own slot. */
    @Test
    public void test_po_model_uses_po_slot_and_defaults_to_base_model() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a base model, empty PO and plan slots, Jon active
        aiService.updateConfig(aiService.getConfig().toBuilder().model("dev-model").build());
        aiService.setActiveAgent(AiPoAgent.NAME);

        // THEN Jon defaults to the base model (never empty -> no "No model configured")
        assertEquals("dev-model", aiService.getActiveModel());

        // WHEN a model is selected while Jon is active
        assertTrue(aiService.getActiveAgent().setAgentModelName("po-model"));

        // THEN it lands only in the PO slot and is what Jon reports and runs on
        assertEquals("po-model", aiService.getActiveModel());
        assertEquals("po-model", aiService.getConfig().modelConfigFor(AgentModelConfig.PO).model());
        assertNull(aiService.getConfig().modelConfigFor(AgentModelConfig.PLAN).model());
    }

    /**
     * R-ML5 BDD 3 (org.sterl.llmpeon/docs/model-loading.md): the chat selector's save goes to the
     * ACTIVE agent — with PO active only the PO slot is written, never the base model.
     */
    @Test
    public void test_chat_model_selection_saves_for_active_agent() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN base "dev-model", PO active without its own model
        aiService.updateConfig(aiService.getConfig().toBuilder().model("dev-model").build());
        aiService.setActiveAgent(AiPoAgent.NAME);
        var store = new java.util.HashMap<String, String>();
        var configStore = new org.sterl.llmpeon.ai.LlmConfigStore() {
            @Override public String get(String key, String defaultValue) { return store.getOrDefault(key, defaultValue); }
            @Override public void put(String key, String value) { store.put(key, value); }
            @Override public void remove(String key) { store.remove(key); }
        };
        assertTrue(aiService.getActiveModelSelection().inherited());

        // WHEN the user chooses gpt-5 in the chat's model selector (AIChatView.onModelChange path)
        assertTrue(aiService.saveActiveAgentModel("gpt-5", configStore));

        // THEN only the PO slot is written — the base model (Dev) is untouched
        assertEquals(Map.of(org.sterl.llmpeon.ai.LlmConfigKeys.agentKey(AgentModelConfig.PO,
                org.sterl.llmpeon.ai.LlmConfigKeys.AGENT_FIELD_MODEL), "gpt-5"), store);
    }

    /**
     * "Die Info": on an empty workspace with no docs/index.md, Jon greets the user with a one-time chat
     * tutorial. It is the clean complement of the docs index (which rides in his turn context,
     * ADR-0029) — never shown once an index exists and never once Jon has state.
     * Regression for the getPoTutorial trigger.
     */
    @Test
    public void test_po_tutorial_only_without_docs_index() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        eclipseDeleteResource("docs/index.md");
        aiService.setProject(project);
        aiService.setActiveAgent(AiPoAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();

        // no index + empty memory -> the intro is offered
        var intro = aiService.getPoTutorial();
        assertNotNull(intro);
        assertContains(intro, "Jon");

        // once Jon has state, no more intro (empty-memory guard)
        aiService.getActiveAgent().getMemory().add(UserMessage.from("hi"));
        assertNull(aiService.getPoTutorial());

        // and when an index exists, Jon navigates it -> no intro even with empty memory
        aiService.getActiveAgent().getMemory().clear();
        eclipseWriteFile("docs/index.md", "# Docs Index");
        assertNull(aiService.getPoTutorial());
    }

    /** Jon carries his delegate tools (talk/plan/ask/build) plus his own search sub-agent. */
    @Test
    public void test_po_has_delegate_tools() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);

        var names = aiService.getActiveAgent().getToolService().toolSpecifications().stream()
                .map(ToolSpecification::name).toList();
        assertTrue("talkPlan expected", names.contains("talkPlan"));
        assertTrue("planWithPlanAgent expected", names.contains("planWithPlanAgent"));
        assertTrue("askDev expected", names.contains("askDev"));
        assertTrue("buildWithDev expected", names.contains("buildWithDev"));
        assertTrue("searchAgent expected", names.contains("searchAgent"));
    }

    // UC-TF-5
    @Test
    public void jonSharesTheConfirmedShellInstance() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var po = aiService.getAgents().stream().filter(AiPoAgent.class::isInstance)
                .map(AiPoAgent.class::cast).findFirst().orElseThrow();

        var sharedShell = aiService.getSharedToolService().getTool(ShellTool.class);
        assertIsPresent(sharedShell);
        var jonShell = po.getToolService().getTool(ShellTool.class);
        assertIsPresent(jonShell);

        assertSame("Jon must share the confirmed ShellTool instance", sharedShell.get(), jonShell.get());

        var names = po.getToolService().toolSpecifications().stream()
                .map(ToolSpecification::name).toList();
        assertTrue("Jon needs shellRunCommand", names.contains(ShellTool.SHELL_RUN_COMMAND));
        assertTrue("Jon needs readOperationSystemInformation", names.contains(ShellTool.OPERATION_SYSTEM_INFORMATION));

        // registration is not visibility: only the agent tool filter decides what the model is offered
        var shellExecutor = po.getToolService().getExecutor(ShellTool.SHELL_RUN_COMMAND);
        assertNotNull("shellRunCommand executor expected", shellExecutor);
        assertTrue("shellRunCommand must pass Jons agent tool filter", po.isToolActive(shellExecutor));
    }

    /**
     * Jon owns the shared memory (write) — he steers all agents through it — plus read-only plan access
     * (hasPlan/planRead). He never writes plans himself (that is delegated to his Peon-Plan slave).
     */
    @Test
    public void test_po_has_memory_write_and_readonly_plan() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);

        var names = activeToolNames(aiService.getActiveAgent());
        assertTrue("memoryAdd (write) expected", names.contains("memoryAdd"));
        assertTrue("planRead expected", names.contains("planRead"));
        assertTrue("hasPlan expected", names.contains("hasPlan"));
        assertTrue("planImplemented expected", names.contains("planImplemented"));
        assertTrue("planPark expected", names.contains("planPark"));
        // Jon delegates planning — he must not be able to write the plan himself
        assertFalse("planSave must not be Jon's tool", names.contains("planSave"));
        assertFalse("planUpdate must not be Jon's tool", names.contains("planUpdate"));
    }

    /** Slaves may READ the shared memory (injected) but must NOT be able to write it. */
    @Test
    public void test_po_slaves_cannot_write_memory() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        var jon = aiService.getActiveAgent();

        var delegate = jon.getToolService().getTool(PoDelegateTool.class).orElseThrow();
        var memoryWrite = delegate.getPlanSlave().getToolService().getExecutor("memoryAdd");
        assertNotNull("memoryAdd executor is present in the shared tool set", memoryWrite);

        assertFalse("Plan slave cannot write memory", delegate.getPlanSlave().isToolActive(memoryWrite));
        assertFalse("Dev slave cannot write memory", delegate.getDevSlave().isToolActive(memoryWrite));
    }

    /**
     * ADR-0024: Jon keeps a durable (persisted) memory, but his Plan/Dev slaves are RAM-only and are
     * distinct instances from the user-selectable Peon-Plan / Peon-Dev agents.
     */
    @Test
    public void test_po_slaves_are_ram_only_jon_is_durable() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        var jon = aiService.getActiveAgent();

        assertTrue("Jon persists his state", jon.getMemory().isPersistent());

        var delegate = jon.getToolService().getTool(PoDelegateTool.class).orElseThrow();
        assertFalse("Plan slave is RAM-only", delegate.getPlanSlave().getMemory().isPersistent());
        assertFalse("Dev slave is RAM-only", delegate.getDevSlave().getMemory().isPersistent());

        // distinct from the user-selectable standalone agents
        assertNotSame(aiService.getAgent(AiPlanAgent.NAME).get(), delegate.getPlanSlave());
        assertNotSame(aiService.getAgent(AiDevAgent.NAME).get(), delegate.getDevSlave());
    }

    /**
     * ADR-0041 R2: the persistent agents (Dev, Plan, Jon/PO) store their history in the workspace
     * metadata state — not in ~/.peon/state. The location is derived from the bundle's state location,
     * so it is workspace-scoped and survives the config-dir move.
     */
    @Test
    public void persistentAgentsLiveInWorkspaceMetadataState() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var expectedStateDir = Platform.getStateLocation(Platform.getBundle(PeonConstants.PLUGIN_ID))
                .append("state").toFile().toPath();

        // GIVEN the built service, WHEN each persistent agent's history file is read
        for (String agentName : List.of(AiDevAgent.NAME, AiPlanAgent.NAME, AiPoAgent.NAME)) {
            var agent = aiService.getAgent(agentName).orElseThrow();
            var historyFile = agent.getMemory().historyFile();

            // THEN it is backed by a store that lives under the workspace metadata state dir
            assertTrue(agentName + " must be persistent", historyFile.isPresent());
            assertTrue(agentName + " history file must live under " + expectedStateDir,
                    historyFile.get().startsWith(expectedStateDir));
        }
    }

    /**
     * Issue #190 (chat tabs): every tab owns a PeonAiService. The tab scope isolates the agents'
     * history files into the tab's own state dir and shares one workspace UserContext across the
     * tab services. Nulls keep the single-view defaults (covered by
     * {@link #persistentAgentsLiveInWorkspaceMetadataState()}).
     */
    // UC-TABS-1
    @Test
    public void test_tabScope_isolatesHistoryFiles_andSharesUserContext() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        forgetRememberedAgent();
        var tabDir = Files.createTempDirectory("peon-chat-tab-");
        try {
            var sharedContext = new UserContext();
            var ccm = new ConfiguredChatModel(LlmConfig.builder()
                    .model("test")
                    .url("http://localhost:0")
                    .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                    .build());
            var tabService = new PeonAiService(() -> {}, null, null, null, ccm, null, sharedContext, tabDir);

            // THEN the tab service uses the shared context and persists into the tab's state dir
            assertSame("tab service shares the workspace UserContext", sharedContext, tabService.getUserContext());
            var dev = tabService.getAgent(AiDevAgent.NAME).orElseThrow();
            var historyFile = dev.getMemory().historyFile().orElseThrow();
            assertTrue("history file must live in the tab dir: " + historyFile, historyFile.startsWith(tabDir));

            // AND a written message really lands in the tab dir (isolation is on disk, not only in the path)
            dev.getMemory().add(UserMessage.from("tab message"));
            assertTrue("history file is written on append", Files.isRegularFile(historyFile));

            // AND a second service on the same tab dir resolves the same history files
            var tabService2 = new PeonAiService(() -> {}, null, null, null, ccm, null, sharedContext, tabDir);
            assertEquals(historyFile, tabService2.getAgent(AiDevAgent.NAME).orElseThrow()
                    .getMemory().historyFile().orElseThrow());
        } finally {
            try (var entries = Files.list(tabDir)) {
                for (var file : entries.toList()) Files.deleteIfExists(file);
            }
            Files.deleteIfExists(tabDir);
            forgetRememberedAgent();
        }
    }

    /**
     * The single-view shape (no window carrier): a service owns its codegraph connection, so every
     * bind notifies ITS OWN connection — ungated on purpose. The shared context's flag fires once and
     * must not gate it (that gate was Paul's symptom: a second view/tab showing codegraph inactive
     * while the first connected). Repeats stay cheap: the production apply() churn-compares the
     * workDir, so a rebind of the same project keeps the one connection (R-CG-4).
     *
     * <p>No UC marker: {@code docs/tabs/chat-tabs.md} UC-TABS-11 describes the WINDOW shape (shared
     * connection) — proved by {@link #twoServicesOnOneWindowTellTheSharedConnectionOnce()}. The
     * connections here run the production apply() body through the
     * {@link PeonAiService#createCodegraphConnectionService} seam and only swap the McpService
     * factory, so they are counted instead of a codegraph server being started.</p>
     */
    @Test
    public void twoServicesWithoutWindowEachNotifyTheirOwnConnection() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        forgetRememberedAgent();
        var shared = new UserContext();
        var skillsDir = Files.createDirectories(
                Path.of(JdtUtil.diskPathOf(project)).resolve(SkillService.PROJECT_SKILLS_DIR));
        var laneRoot = Files.createTempDirectory("peon-tabs-project-");
        try {
            Files.writeString(skillsDir.resolve("tabs-project-skill.md"),
                    "---\nname: tabs-project-skill\ndescription: project skill of the fixture\n---\nFixture body.");

            // GIVEN: two chat tabs of one window — one shared workspace context, own state dir each
            var lane1 = new RecordingCodegraphService(shared, Files.createDirectories(laneRoot.resolve("1")));
            var lane2 = new RecordingCodegraphService(shared, Files.createDirectories(laneRoot.resolve("2")));

            // WHEN both bind the same project, exactly as the fanned-out selection does in the view
            assertTrue("the first bind reports a change", lane1.setProject(project));
            assertFalse("the second tab sees the shared flag as unchanged (return contract, R-SEL-5)",
                    lane2.setProject(project));

            // THEN each service was told — the flag of the shared context is not the condition of a
            // service's own effect
            assertEquals("lane 1 notifications", 1, lane1.codegraph().notifications);
            assertEquals("lane 2 must be notified although the shared flag said unchanged",
                    1, lane2.codegraph().notifications);

            // AND each lane really resolved the project for its OWN connection
            assertSame("lane 1 apply sees its bound project", project, lane1.codegraph().state().project());
            assertSame("lane 2 apply sees its bound project", project, lane2.codegraph().state().project());
            assertEquals("lane 1 must be connected", CodegraphConnectionService.Kind.CONNECTED,
                    lane1.codegraph().state().kind());
            assertEquals("Paul's symptom: a second tab showed codegraph inactive while the first connected",
                    CodegraphConnectionService.Kind.CONNECTED, lane2.codegraph().state().kind());
            assertEquals("lane 1 connections", 1, lane1.codegraph().connections.size());
            assertEquals("lane 2 connections", 1, lane2.codegraph().connections.size());

            // AND the project skill slot is filled in both lanes, not only in the one that noticed
            assertTrue("lane 1 project skill: " + skillNames(lane1),
                    skillNames(lane1).contains("tabs-project-skill"));
            assertTrue("lane 2 project skill: " + skillNames(lane2),
                    skillNames(lane2).contains("tabs-project-skill"));

            // AND the shared context holds exactly one current project
            assertSame("the shared context has one current project", project, shared.getCurrentProject());

            // WHEN the same lane binds the same project twice more
            lane1.setProject(project);
            lane1.setProject(project);

            // THEN it is notified each time and keeps its single connection (churn compare, R-CG-4)
            assertEquals(3, lane1.codegraph().notifications);
            assertEquals("a rebind of the same project must not open a second connection",
                    1, lane1.codegraph().connections.size());
            assertEquals(1, lane1.codegraph().connections.get(0).connectCalls);

            // AND a phantom handle still binds nothing and notifies nothing (R-SEL-5)
            var phantom = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_phantom_tabs");
            assertFalse("a handle that does not exist is rejected", lane2.setProject(phantom));
            assertEquals("a rejected handle must not notify its codegraph",
                    1, lane2.codegraph().notifications);
            assertSame("a rejected handle leaves the bound project in place", project, lane2.getProject());
        } finally {
            deleteOwnSkillArtifacts(skillsDir, "tabs-project-skill.md");
            deleteLaneDirs(laneRoot);
            forgetRememberedAgent();
        }
    }

    /**
     * R-TABS-11 restated with the window scope of R-SC-1
     * (org.sterl.llmpeon/docs/tabs/chat-tabs.md UC-TABS-11): two chat services of one window share the
     * workspace context AND one codegraph connection. Binding the project in the second service still
     * fills ITS project skill directory, while the window's connection hears the project change
     * EXACTLY ONCE — once per service is what opened one codegraph process per tab.
     */
    // UC-TABS-11
    @Test
    public void twoServicesOnOneWindowTellTheSharedConnectionOnce() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        forgetRememberedAgent();
        var shared = new UserContext();
        var skillsDir = Files.createDirectories(
                Path.of(JdtUtil.diskPathOf(project)).resolve(SkillService.PROJECT_SKILLS_DIR));
        var laneRoot = Files.createTempDirectory("peon-window-codegraph-");
        // The window's ONE connection, put into the carrier by the test: RecordingCodegraph runs the
        // production apply() body and counts connections instead of starting a server.
        var windowConnection = new RecordingCodegraph(shared::getCurrentProject, List.of());
        var window = new ChatWindowServices(shared, new WorkspaceMemoryTool(), windowConnection);
        try {
            Files.writeString(skillsDir.resolve("tabs-project-skill.md"),
                    "---\nname: tabs-project-skill\ndescription: project skill of the fixture\n---\nFixture body.");

            // GIVEN: two tabs of one window — same context, same connection, own state dir each
            var lane1 = new WindowedCodegraphService(window, Files.createDirectories(laneRoot.resolve("1")));
            var lane2 = new WindowedCodegraphService(window, Files.createDirectories(laneRoot.resolve("2")));
            assertSame("lane 1 must show the window's connection", windowConnection,
                    lane1.getCodegraphConnectionService());
            assertSame("lane 2 must show the window's connection", windowConnection,
                    lane2.getCodegraphConnectionService());

            // WHEN both bind the same project, exactly as the fanned-out selection does in the view
            assertTrue("the first bind reports a change", lane1.setProject(project));
            assertFalse("the second tab sees the shared flag as unchanged (return contract, R-SEL-5)",
                    lane2.setProject(project));

            // THEN: the project skill directory is set in BOTH — that effect stays per tab
            assertTrue("lane 1 project skill: " + skillNames(lane1),
                    skillNames(lane1).contains("tabs-project-skill"));
            assertTrue("lane 2 project skill: " + skillNames(lane2),
                    skillNames(lane2).contains("tabs-project-skill"));

            // AND the window heard the project change exactly once and holds one connection
            assertEquals("one project change reaches the window's connection once, not once per tab",
                    1, windowConnection.notifications);
            assertEquals("two tabs must not open a second connection on one directory",
                    1, windowConnection.connections.size());

            // AND both tabs' agents work on that one connection
            for (var lane : List.of(lane1, lane2)) {
                assertTrue("the tab's registry must serve the window's codegraph tool",
                        lane.getSharedToolService().mcpToolNames().contains("codegraph_explore"));
            }

            // AND the shared context holds exactly one current project
            assertSame("the shared context has one current project", project, shared.getCurrentProject());

            // WHEN the same lane binds the same project again (a selection inside the same project)
            lane1.setProject(project);

            // THEN the window is not told twice and stays on its one connection
            assertEquals("an unchanged project must not notify the window's connection again",
                    1, windowConnection.notifications);
            assertEquals(1, windowConnection.connections.size());

            // AND a phantom handle still binds nothing and notifies nothing (R-SEL-5)
            var phantom = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_phantom_window");
            assertFalse("a handle that does not exist is rejected", lane2.setProject(phantom));
            assertEquals("a rejected handle must not notify the window's connection",
                    1, windowConnection.notifications);
            assertSame("a rejected handle leaves the bound project in place", project, lane2.getProject());
        } finally {
            deleteOwnSkillArtifacts(skillsDir, "tabs-project-skill.md");
            deleteLaneDirs(laneRoot);
            forgetRememberedAgent();
        }
    }

    /** The lane state dirs of the two-services tests — never nested. */
    private static void deleteLaneDirs(Path laneRoot) throws IOException {
        for (var lane : List.of(laneRoot.resolve("1"), laneRoot.resolve("2"))) {
            if (!Files.isDirectory(lane)) continue;
            try (var entries = Files.list(lane)) {
                for (var file : entries.toList()) Files.deleteIfExists(file);
            }
            Files.deleteIfExists(lane);
        }
        Files.deleteIfExists(laneRoot);
    }

    /**
     * A chat-tab service whose codegraph connection is observable (R-TABS-11 seam). The lanes share
     * one {@link UserContext} and keep their own state dir, as the real tabs do.
     */
    private static class RecordingCodegraphService extends PeonAiService {
        RecordingCodegraphService(UserContext sharedContext, Path historyStateDir) {
            super(() -> {}, null, null, null, new ConfiguredChatModel(LlmConfig.builder()
                    .model("test")
                    .url("http://localhost:0")
                    .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                    .build()), null, sharedContext, historyStateDir);
        }

        @Override
        protected CodegraphConnectionService createCodegraphConnectionService(
                Supplier<IProject> projectRef, List<ToolService> registries) {
            return new RecordingCodegraph(projectRef, registries);
        }

        RecordingCodegraph codegraph() {
            return (RecordingCodegraph) getCodegraphConnectionService();
        }
    }

    /**
     * A chat-tab service of ONE window: the carrier is handed in, so the service builds no connection
     * of its own (R-SC-1) and the test observes the connection it put into the carrier itself.
     */
    private static class WindowedCodegraphService extends PeonAiService {
        WindowedCodegraphService(ChatWindowServices window, Path historyStateDir) {
            super(() -> {}, null, null, null, new ConfiguredChatModel(LlmConfig.builder()
                    .model("test")
                    .url("http://localhost:0")
                    .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                    .build()), null, window.context(), historyStateDir, window);
        }
    }

    /**
     * Counts this lane's project notifications and the connections its own apply() really opened.
     * Only the scheduler is replaced: production schedules the apply, which only coalesces
     * (CodegraphConnectionServiceTest covers that and the no-churn guarantee); calling apply() here
     * keeps the assertions synchronous without changing what the apply does.
     */
    private static class RecordingCodegraph extends CodegraphConnectionService {
        final List<CountingMcpService> connections = new ArrayList<>();
        int notifications;

        RecordingCodegraph(Supplier<IProject> projectRef, List<ToolService> registries) {
            super(projectRef, registries, new FixtureIndexedProbe());
        }

        @Override
        public void projectChanged() {
            notifications++;
            apply();
        }

        @Override
        public McpService createMcpService(McpServerConfig config) {
            var connection = new CountingMcpService(List.of(config));
            connections.add(connection);
            return connection;
        }
    }

    /** The fixture workspace has no codegraph index, so every project counts as indexed at its root. */
    private static class FixtureIndexedProbe implements CodegraphProbe {
        @Override
        public Optional<Path> findBinary() {
            return Optional.empty();
        }

        @Override
        public Optional<Path> findIndexWorkDir(Path projectDiskPath) {
            return Optional.of(projectDiskPath);
        }
    }

    /** McpService without transport: a connection is a counted instance, never a started server. */
    private static class CountingMcpService extends McpService {
        int connectCalls;

        CountingMcpService(List<McpServerConfig> servers) {
            super(servers);
        }

        @Override
        public void connect() {
            connectCalls++;
        }

        @Override
        public List<ToolSpecification> getToolSpecifications() {
            // the name the real codegraph server offers — a registry that adopted this connection
            // shows it in mcpToolNames(), which is how the window tests observe the adoption
            return List.of(ToolSpecification.builder().name("codegraph_explore").description("explore").build());
        }

        @Override
        public Optional<String> instructionsOf(String serverName) {
            return Optional.of("fixture codegraph instructions");
        }

        @Override
        public void disconnect() {
        }
    }


    /**
     * Narrow test cleanup (ADR-0042 skill tests): remove ONLY the test's own skill files, plus the
     * skills dir itself only when left empty (i.e. created by the test). The rest of the project's
     * .agents tree stays — never delete a parent the test did not create (over-delete).
     */
    private static void deleteOwnSkillArtifacts(Path skillsDir, String... ownFiles) {
        for (var name : ownFiles) {
            try {
                Files.deleteIfExists(skillsDir.resolve(name));
            } catch (IOException ignored) {
            }
        }
        if (isEmptyDirectory(skillsDir)) {
            try {
                Files.deleteIfExists(skillsDir);
            } catch (IOException ignored) {
            }
        }
    }

    private static boolean isEmptyDirectory(Path dir) {
        try (var entries = Files.list(dir)) {
            return entries.findAny().isEmpty();
        } catch (IOException e) {
            return false; // unreadable → leave it in place
        }
    }

    /**
     * Inc 2 (org.sterl.llmpeon.core/docs/sklaven-kontext-plan.md): the static context (date/OS + file-access rules) must reach
     * Jon's RAM slaves too — they are not in agentService, so setStaticContext applies it directly.
     */
    @Test
    public void test_static_context_reaches_jons_slaves() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        var delegate = aiService.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();

        assertTrue("Plan slave got the static context", !delegate.getPlanSlave().getStaticContext().isEmpty());
        assertTrue("Dev slave got the static context", !delegate.getDevSlave().getStaticContext().isEmpty());
    }

    // --- Header status widget MVP (agenten-status-im-header-mvp-plan.md, ADR-0025) -------------

    /** GIVEN Jon is active THEN getStatusAgents() is his team: Jon first, then Plan, Dev, Review. */
    @Test
    public void test_status_agents_are_jons_team_when_po_active() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);

        var agentNames = aiService.getStatusAgents().stream().map(AiAgent::getName).toList();
        assertEquals(List.of("Jon", "Plan", "Dev", "Review"), agentNames);
    }

    /** GIVEN any other agent is active THEN the status widget shows nothing (empty list). */
    @Test
    public void test_status_agents_empty_for_other_agents() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiDevAgent.NAME);
        assertTrue("only Jon shows a status team", aiService.getStatusAgents().isEmpty());
    }

    /**
     * The status list follows the active agent with no stale state: each {@code getStatusAgents()}
     * re-reads the live IST, so switching PO → Dev flips team → empty on the very next call (the old
     * roster's cache-freeness regression, now on the pull choke-point).
     */
    @Test
    public void test_status_agents_follow_switch_no_stale_state() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        assertFalse("Jon shows his team", aiService.getStatusAgents().isEmpty());

        aiService.setActiveAgent(AiDevAgent.NAME);
        assertTrue("switching away clears it immediately", aiService.getStatusAgents().isEmpty());
    }


    // --- Docs-Linter two-facade matrix (ADR-0048) ---------------------------

    /** UC-DL-48: Dev and Da Mek see the linter methods, never nextIds. */
    // UC-DL-48
    @Test
    public void docsLinterMatrixForDaMek() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var dev = aiService.getAgent(AiDevAgent.NAME).orElseThrow();
        assertDocsLinterOnly(activeToolNames(dev));

        aiService.setActiveAgent(AiPoAgent.NAME);
        var delegate = jonDelegate();
        assertDocsLinterOnly(activeToolNames(delegate.getDevSlave()));
    }

    /** UC-DL-49: Jon's curated service contains all three docs methods. */
    // UC-DL-49
    @Test
    public void docsLinterMatrixForJon() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);

        var names = activeToolNames(aiService.getActiveAgent());
        assertTrue("lintDocs expected for Jon", names.contains("lintDocs"));
        assertTrue("lintDocsAndTests expected for Jon", names.contains("lintDocsAndTests"));
        assertTrue("nextIds expected for Jon", names.contains("nextIds"));
    }

    /** UC-DL-50: Plan and Da Thinka see the linter methods, never nextIds. */
    // UC-DL-50
    @Test
    public void docsLinterMatrixForDaThinka() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var plan = aiService.getAgent(AiPlanAgent.NAME).orElseThrow();
        assertDocsLinterOnly(activeToolNames(plan));

        aiService.setActiveAgent(AiPoAgent.NAME);
        var delegate = jonDelegate();
        assertDocsLinterOnly(activeToolNames(delegate.getPlanSlave()));
    }

    /** UC-DL-51: Review and Da Dok see the linter methods, never nextIds. */
    // UC-DL-51
    @Test
    public void docsLinterMatrixForDaDok() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var review = aiService.getAgent(AiReviewAgent.NAME).orElseThrow();
        assertDocsLinterOnly(activeToolNames(review));

        aiService.setActiveAgent(AiPoAgent.NAME);
        var delegate = jonDelegate();
        assertDocsLinterOnly(activeToolNames(delegate.getReviewSlave()));
    }

    /** UC-DL-52: even with disk tools disabled, the shared linter exists and Jon gets both facades. */
    // UC-DL-52
    @Test
    public void jonDocsFacadesExistWithDiskToolsDisabled() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // default aiService has diskToolsEnabled=false
        assertTrue("shared DocsLinterTool must exist with disk tools disabled",
                aiService.getSharedToolService().getTool(DocsLinterTool.class).isPresent());
        assertTrue("DocsIdTool must not leak into shared",
                aiService.getSharedToolService().getTool(DocsIdTool.class).isEmpty());

        aiService.setActiveAgent(AiPoAgent.NAME);
        var names = activeToolNames(aiService.getActiveAgent());
        assertTrue("Jon needs lintDocs", names.contains("lintDocs"));
        assertTrue("Jon needs lintDocsAndTests", names.contains("lintDocsAndTests"));
        assertTrue("Jon needs nextIds", names.contains("nextIds"));
    }

    // --- Agent-Tool-Filter matrix (org.sterl.llmpeon.core/docs/agent-tool-filter.md) ----------------

    // UC-TF-1
    // UC-TF-4
    @Test
    public void daDokMatrixKeepsShellAndWorkTools() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var standalone = aiService.getAgent(AiReviewAgent.NAME).orElseThrow();
        aiService.setActiveAgent(AiPoAgent.NAME);
        var slave = jonDelegate().getReviewSlave();

        for (var dok : List.of(standalone, slave)) {
            var names = activeToolNames(dok);
            assertTrue("Da Dok needs " + ShellTool.OPERATION_SYSTEM_INFORMATION,
                    names.contains(ShellTool.OPERATION_SYSTEM_INFORMATION));
            assertTrue("Da Dok needs " + ShellTool.SHELL_RUN_COMMAND,
                    names.contains(ShellTool.SHELL_RUN_COMMAND));
            for (String workTool : List.of("eclipseRunJavaTests", "eclipseReadProjectProblems",
                    "eclipseBuildProject", "lintDocs", "lintDocsAndTests")) {
                assertTrue("Da Dok needs " + workTool, names.contains(workTool));
            }
            var activePlanMethods = dok.getToolService().getExecutors().stream()
                    .filter(e -> e.getTool() instanceof ProjectPlanTool)
                    .filter(dok::isToolActive)
                    .map(e -> e.getSpec().name()).collect(java.util.stream.Collectors.toSet());
            assertEquals(java.util.Set.of("planRead", "planSave", "planUpdate"), activePlanMethods);
        }

        // R-PLN-5: the team keeps read, save and update.
        for (var agent : List.of(aiService.getAgent(AiPlanAgent.NAME).orElseThrow(),
                aiService.getAgent(AiDevAgent.NAME).orElseThrow())) {
            var activePlanMethods = agent.getToolService().getExecutors().stream()
                    .filter(e -> e.getTool() instanceof ProjectPlanTool)
                    .filter(agent::isToolActive)
                    .map(e -> e.getSpec().name()).collect(java.util.stream.Collectors.toSet());
            assertEquals(java.util.Set.of("planRead", "planSave", "planUpdate"), activePlanMethods);
        }
    }

    // UC-TF-1
    @Test
    public void daDokMatrixNeverPrivileged() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var standalone = aiService.getAgent(AiReviewAgent.NAME).orElseThrow();
        aiService.setActiveAgent(AiPoAgent.NAME);
        var slave = jonDelegate().getReviewSlave();

        // RAM-Slave (noPrivilegedTools): never sees a privileged tool — memory curation stays with Jon.
        for (var exec : slave.getToolService().getExecutors()) {
            boolean privileged = exec.getTool() instanceof EclipseWorkspaceWriteFileTool
                    || exec.getTool() instanceof DiskFileWriteTool
                    || exec.getTool() instanceof JavaDebugTool
                    || exec.getTool() instanceof AskUserTool
                    || exec.getTool() instanceof WorkspaceMemoryTool
                    || exec.getTool() instanceof DocsIdTool;
            if (privileged) {
                assertFalse("Slave Da Dok must never see " + exec.getSpec().name(),
                        slave.isToolActive(exec));
            }
        }

        // Standalone-Peon-Review: keeps memory* like all standalone agents (no new mechanism);
        // still never sees write tools, debug or nextIds.
        for (var exec : standalone.getToolService().getExecutors()) {
            boolean privileged = exec.getTool() instanceof EclipseWorkspaceWriteFileTool
                    || exec.getTool() instanceof DiskFileWriteTool
                    || exec.getTool() instanceof JavaDebugTool
                    || exec.getTool() instanceof DocsIdTool;
            if (privileged) {
                assertFalse("Standalone Da Dok must never see " + exec.getSpec().name(),
                        standalone.isToolActive(exec));
            }
        }
        var standaloneNames = activeToolNames(standalone);
        for (String memoryMethod : List.of("memoryAdd", "memoryRemove", "memoryReplace", "memoryReset")) {
            assertTrue("Standalone Da Dok keeps " + memoryMethod, standaloneNames.contains(memoryMethod));
        }

        // askUser only exists in the graph when a question presenter is set (empty = unset) —
        // the standalone must keep it visible.
        var uiService = newServiceWithPresenter((question, answers, onAnswer) -> { });
        var uiStandalone = uiService.getAgent(AiReviewAgent.NAME).orElseThrow();
        assertTrue("Standalone Da Dok keeps askUser",
                activeToolNames(uiStandalone).contains("askUser"));
    }

    // UC-TF-2
    @Test
    public void searchAgentFilterHidesPlanTools() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var shared = aiService.getSharedToolService();
        var searchAgent = shared.getTool(SearchAgentTool.class).orElseThrow();

        var planExecutors = shared.getExecutors().stream()
                .filter(e -> e.getTool() instanceof ProjectPlanTool)
                .toList();
        assertEquals(java.util.Set.of("planRead", "planSave", "planUpdate", "hasPlan", "planImplemented", "planPark"),
                planExecutors.stream().map(e -> e.getSpec().name()).collect(java.util.stream.Collectors.toSet()));
        for (var exec : planExecutors) {
            assertFalse("SearchAgent must not see " + exec.getSpec().name(),
                    searchAgent.getFilter().test(exec));
        }

        var grep = shared.getExecutors().stream()
                .filter(e -> e.getSpec().name().equals("eclipseGrepFiles"))
                .findFirst()
                .orElseThrow();
        assertTrue("SearchAgent keeps read tools", searchAgent.getFilter().test(grep));
    }

    // UC-ATC-4
    @Test
    public void dokAllowlistWildcardStillClassFiltered() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var dok = aiService.getAgent(AiReviewAgent.NAME).orElseThrow();

        // GIVEN the review slot's allowlist is the full wildcard
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .agentTools(Map.of("review", "*")).build());

        // THEN the class filter still applies: shell stays (Da Dok's only exception), write tools stay hidden
        var names = activeToolNames(dok);
        assertTrue("Da Dok keeps " + ShellTool.SHELL_RUN_COMMAND, names.contains(ShellTool.SHELL_RUN_COMMAND));
        assertTrue("Da Dok keeps " + ShellTool.OPERATION_SYSTEM_INFORMATION,
                names.contains(ShellTool.OPERATION_SYSTEM_INFORMATION));
        var writeExecutors = dok.getToolService().getExecutors().stream()
                .filter(e -> e.getTool() instanceof EclipseWorkspaceWriteFileTool
                        || e.getTool() instanceof DiskFileWriteTool)
                .toList();
        assertFalse("shared service carries write tools to assert against", writeExecutors.isEmpty());
        for (var exec : writeExecutors) {
            assertFalse("Da Dok must not see " + exec.getSpec().name(), names.contains(exec.getSpec().name()));
        }

        // AND the allowlist narrows the class-filtered set (per-call read, agents are not rebuilt)
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .agentTools(Map.of("review", "*, !readOperationSystemInformation")).build());
        var narrowed = activeToolNames(dok);
        assertTrue("Da Dok keeps " + ShellTool.SHELL_RUN_COMMAND, narrowed.contains(ShellTool.SHELL_RUN_COMMAND));
        assertFalse("the negation removes " + ShellTool.OPERATION_SYSTEM_INFORMATION,
                narrowed.contains(ShellTool.OPERATION_SYSTEM_INFORMATION));
    }

    // UC-TF-2
    @Test
    public void sniffaAllowlistWildcardStillPlanFree() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var searchAgent = aiService.getSharedToolService().getTool(SearchAgentTool.class).orElseThrow();

        // GIVEN the search slot's allowlist is the full wildcard
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .agentTools(Map.of("search", "*")).build());

        // THEN the sub-loop's tool set stays plan-free and keeps the read tools
        var names = sniffaSubLoopToolNames(searchAgent);
        for (var name : names) {
            assertFalse("Search sub-loop must not offer " + name, name.startsWith("plan"));
        }
        assertTrue("Search keeps eclipseGrepFiles", names.contains("eclipseGrepFiles"));

        // AND the search slot's allowlist narrows the sub-loop (parent-independent, not inherited)
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .agentTools(Map.of("search", "eclipse")).build());
        var narrowed = sniffaSubLoopToolNames(searchAgent);
        assertFalse("sub-loop must still offer tools", narrowed.isEmpty());
        for (var name : narrowed) {
            assertTrue("Search sub-loop restricted to eclipse*: " + name, name.startsWith("eclipse"));
        }
    }

    /** Runs Search's sub-loop against the mock model and returns the tool names sent to the model. */
    private List<String> sniffaSubLoopToolNames(SearchAgentTool searchAgent) {
        var ccm = new ConfiguredChatModel(aiService.getConfig());
        ccm.setChatModel(streamMock.buildOkMock());
        searchAgent.withToolRequest(ToolLoopRequest.builder()
                .memory(new ThreadSafeMemory())
                .chatModel(ccm)
                .build());
        streamMock.reset();
        var result = searchAgent.searchAgent("find the plan file");
        assertFalse("sub-loop failed: " + result, result.startsWith("Search agent failed"));
        var specs = streamMock.getLastRequest().parameters().toolSpecifications();
        assertNotNull("sub-loop request must carry tool specs", specs);
        return specs.stream().map(ToolSpecification::name).toList();
    }

    // UC-ATC-2
    @Test
    public void devAllowlistNegationRemovesDebugFromMek() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN the dev slot's allowlist excludes the debugJava* family
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .agentTools(Map.of("dev", "*, !debugJava*")).build());

        aiService.setActiveAgent(AiPoAgent.NAME);
        var mek = jonDelegate().getDevSlave();

        // THEN Mek (a dev-slot slave) no longer sees the debug tools but keeps the read tools
        var debugExecutors = mek.getToolService().getExecutors().stream()
                .filter(e -> e.getTool() instanceof JavaDebugTool)
                .toList();
        assertFalse("shared service carries debug tools to assert against", debugExecutors.isEmpty());
        var names = activeToolNames(mek);
        for (var exec : debugExecutors) {
            assertFalse("Mek must not see " + exec.getSpec().name(), names.contains(exec.getSpec().name()));
        }
        assertTrue("Mek keeps eclipseGrepFiles", names.contains("eclipseGrepFiles"));
    }

    /**
     * Regression guard (R-TF-4): without a stored allowlist the tool matrix is unchanged —
     * dev keeps shell + the debugJava* family, review keeps shell but no write tools.
     * Green before AND after the allowlist feature (characterization, not a feature proof).
     */
    @Test
    public void absentStoreLeavesMatrixUnchanged() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var dev = aiService.getAgent(AiDevAgent.NAME).orElseThrow();
        var devNames = activeToolNames(dev);
        assertTrue("Dev keeps " + ShellTool.SHELL_RUN_COMMAND, devNames.contains(ShellTool.SHELL_RUN_COMMAND));
        assertTrue("Dev keeps the debugJava* family",
                devNames.stream().anyMatch(n -> n.startsWith("debugJava")));

        var dok = aiService.getAgent(AiReviewAgent.NAME).orElseThrow();
        var dokNames = activeToolNames(dok);
        assertTrue("Review keeps " + ShellTool.SHELL_RUN_COMMAND, dokNames.contains(ShellTool.SHELL_RUN_COMMAND));
        for (var exec : dok.getToolService().getExecutors()) {
            if (exec.getTool() instanceof EclipseWorkspaceWriteFileTool
                    || exec.getTool() instanceof DiskFileWriteTool) {
                assertFalse("Review must not see " + exec.getSpec().name(), dokNames.contains(exec.getSpec().name()));
            }
        }
    }

    /**
     * Regression guard: Jon's docs tool surface must stay independent of the disk-tools gate.
     * The same living AiPoAgent is observed before and after a live true→false toggle.
     * This is NOT the UC-DL-53 proof; see SharedToolsComponentTest.diskToggleDoesNotChangeDocsLinter.
     */
    // Regression guard, not a UC proof: Jon's ToolService is filled once at build time and
    // never mutated by the disk-tools gate. Fails only if someone couples Jon's wiring to
    // diskToolsEnabled or rebuilds his ToolService during updateConfig.
    @Test
    public void diskTogglePreservesJonsDocsFacades() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        aiService.setActiveAgent(AiPoAgent.NAME);
        var jon = aiService.getActiveAgent();

        // GIVEN disk tools enabled
        aiService.updateConfig(aiService.getConfig().toBuilder().diskToolsEnabled(true).build());
        assertTrue("disk write tool must be enabled first",
                aiService.getSharedToolService().getTool(DiskFileWriteTool.class).isPresent());

        var before = activeToolNames(jon);
        assertTrue("Jon needs lintDocs", before.contains("lintDocs"));
        assertTrue("Jon needs lintDocsAndTests", before.contains("lintDocsAndTests"));
        assertTrue("Jon needs nextIds", before.contains("nextIds"));

        // WHEN toggled to disabled on the SAME service instance
        aiService.updateConfig(aiService.getConfig().toBuilder().diskToolsEnabled(false).build());

        // THEN the same living Jon still has all three docs methods
        var after = activeToolNames(jon);
        assertTrue("Jon needs lintDocs after toggle", after.contains("lintDocs"));
        assertTrue("Jon needs lintDocsAndTests after toggle", after.contains("lintDocsAndTests"));
        assertTrue("Jon needs nextIds after toggle", after.contains("nextIds"));

        // AND the shared service lost the disk tools
        assertTrue("disk write tool must be gone after toggle",
                aiService.getSharedToolService().getTool(DiskFileWriteTool.class).isEmpty());
        assertTrue("disk read tool must be gone after toggle",
                aiService.getSharedToolService().getTool(DiskFileReadTool.class).isEmpty());
        assertTrue("disk grep tool must be gone after toggle",
                aiService.getSharedToolService().getTool(DiskGrepTool.class).isEmpty());
    }

    /**
     * ADR-0067 wiring guard (production wiring, not the component seam): the PoAgent's own registry
     * is registered with the disk gate only in PeonAiService's constructor. A regression there
     * (registry silently dropped) would stay green in every component-level test.
     */
    @Test
    public void productionWiring_poRegistryFollowsDiskGate() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var jon = aiService.getAgents().stream().filter(AiPoAgent.class::isInstance)
                .map(AiPoAgent.class::cast).findFirst().orElseThrow();

        // WHEN: disk tools enabled through the production config path
        aiService.updateConfig(aiService.getConfig().toBuilder().diskToolsEnabled(true).build());

        // THEN: Jon's own registry carries all four disk tools
        var po = jon.getToolService();
        assertTrue("po registry must carry the disk write tool", po.getTool(DiskFileWriteTool.class).isPresent());
        assertTrue("po registry must carry the disk read tool", po.getTool(DiskFileReadTool.class).isPresent());
        assertTrue("po registry must carry the disk grep tool", po.getTool(DiskGrepTool.class).isPresent());
        assertTrue("po registry must carry webGet", po.getTool(WebGetTool.class).isPresent());

        // AND: they are the SAME instances as on the shared service (one family, no copies)
        var shared = aiService.getSharedToolService();
        assertSame("disk write tool must be the shared instance",
                shared.getTool(DiskFileWriteTool.class).get(), po.getTool(DiskFileWriteTool.class).get());
        assertSame("disk read tool must be the shared instance",
                shared.getTool(DiskFileReadTool.class).get(), po.getTool(DiskFileReadTool.class).get());
        assertSame("disk grep tool must be the shared instance",
                shared.getTool(DiskGrepTool.class).get(), po.getTool(DiskGrepTool.class).get());
        assertSame("webGet must be the shared instance",
                shared.getTool(WebGetTool.class).get(), po.getTool(WebGetTool.class).get());
    }

    /**
     * ADR-0067 wiring guard (production wiring, not the component seam): the McpConnectionService is
     * constructed with BOTH agent-facing registries only in PeonAiService's constructor. Inspected
     * without a real connect — the wired list is asserted, no MCP server is started.
     */
    @Test
    public void productionWiring_mcpConnectsBothRegistries() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var jon = aiService.getAgents().stream().filter(AiPoAgent.class::isInstance)
                .map(AiPoAgent.class::cast).findFirst().orElseThrow();

        // THEN: the production service holds exactly [shared, po] — the list MCP connects
        var mcp = readField(aiService, "mcpConnectionService");
        var registries = (List<?>) readField(mcp, "toolServices");
        assertEquals(List.of(aiService.getSharedToolService(), jon.getToolService()), registries);
    }

    @Test
    public void givenMcpProblemHandlerSet_whenDelegated_thenServiceHoldsThatHandlerAndNullClears() throws Exception {
        var prefs = InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID);
        var previousServers = prefs.get(PeonConstants.PREF_MCP_SERVERS, "[]");
        var previousEnabled = prefs.getBoolean(PeonConstants.PREF_MCP_ENABLED, false);
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test")
                .url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test"))
                .build()
        );
        List<String> received = new ArrayList<>();
        Consumer<String> handler = received::add;
        PeonAiService service = null;
        try {
            // GIVEN: no server can be connected while the handler seam is inspected.
            McpPreferenceInitializer.saveServers(List.of());
            McpPreferenceInitializer.setMcpEnabled(false);
            service = new PeonAiService(() -> {}, null, null, null, ccm);

            // WHEN: PeonAiService delegates the handler without wrapping or copying it.
            setMcpProblemHandler(service, handler);

            // THEN: the service holds exactly this consumer and passes text through unchanged, once.
            var mcp = readField(service, "mcpConnectionService");
            var problemHandler = (Consumer<?>) readField(mcp, "problemHandler");
            assertSame("delegation must preserve the installed consumer identity", handler, problemHandler);
            @SuppressWarnings("unchecked")
            var installed = (Consumer<String>) problemHandler;
            installed.accept("MCP server 'docs' failed");
            assertEquals(List.of("MCP server 'docs' failed"), received);

            // WHEN: the view logs itself off.
            setMcpProblemHandler(service, null);

            // THEN: the service owns a non-null no-op and delivers nothing further.
            var cleared = (Consumer<?>) readField(mcp, "problemHandler");
            assertNotNull("null must be replaced by the service's no-op", cleared);
            assertNotSame(handler, cleared);
            @SuppressWarnings("unchecked")
            var noOp = (Consumer<String>) cleared;
            noOp.accept("late problem");
            assertEquals(1, received.size());
            assertEquals("MCP server 'docs' failed", received.get(0));
        } finally {
            prefs.put(PeonConstants.PREF_MCP_SERVERS, previousServers);
            prefs.putBoolean(PeonConstants.PREF_MCP_ENABLED, previousEnabled);
            prefs.flush();
        }
    }

    private static void setMcpProblemHandler(PeonAiService service, Consumer<String> handler) {
        try {
            var method = PeonAiService.class.getMethod("setMcpProblemHandler", Consumer.class);
            method.invoke(service, handler);
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError("PeonAiService must expose setMcpProblemHandler(Consumer<String>)", failure);
        }
    }

    /** Read-only inspection of the production wiring (PeonAiService keeps mcpConnectionService private). */
    private static Object readField(Object owner, String name) throws Exception {
        var f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }


    /** UC-DL-55: switching projects updates the single shared root; both facades observe the new project. */
    // UC-DL-55
    @Test
    public void projectSwitchUpdatesBothDocsFacadeRoots() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var projectA = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_linter_a");
        var projectB = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_linter_b");
        for (var p : List.of(projectA, projectB)) {
            if (p.exists()) p.delete(true, true, new NullProgressMonitor());
            p.create(new NullProgressMonitor());
            p.open(new NullProgressMonitor());
        }
        try {
            writeDoc(projectA, "a.md", "A", "UC-A-1");
            writeDoc(projectB, "b.md", "B", "UC-B-1");

            aiService.setActiveAgent(AiPoAgent.NAME);
            var sharedLinter = aiService.getSharedToolService().getTool(DocsLinterTool.class).orElseThrow();
            var jonIdTool = aiService.getActiveAgent().getToolService().getTool(DocsIdTool.class).orElseThrow();

            // warm-up on A
            aiService.setProject(projectA);
            var lintA = sharedLinter.lintDocs(null, null, null);
            var idsA = jonIdTool.nextIds(null, null, null);
            assertTrue("project A lint must name its doc", lintA.contains("a.md"));
            assertTrue("project A IDs must show prefix A occupied", idsA.contains("A: occupied"));

            // switch to B
            aiService.setProject(projectB);
            var lintB = sharedLinter.lintDocs(null, null, null);
            var idsB = jonIdTool.nextIds(null, null, null);

            assertTrue("project B lint must name its doc", lintB.contains("b.md"));
            assertFalse("project B lint must not mention project A's doc", lintB.contains("a.md"));
            assertTrue("project B IDs must show prefix B occupied", idsB.contains("B: occupied"));
            assertFalse("project B IDs must not show prefix A occupied", idsB.contains("A: occupied"));
        } finally {
            for (var p : List.of(projectA, projectB)) {
                if (p.exists()) p.delete(true, true, new NullProgressMonitor());
            }
        }
    }

    private static List<String> activeToolNames(AiAgent agent) {
        var svc = agent.getToolService();
        return svc.getExecutors().stream()
                .filter(agent::isToolActive)
                .map(e -> e.getSpec().name())
                .toList();
    }

    /** Der gerenderte Block eines Turn-Context-Items — die Form, die in der History steht. */
    private static String renderedBlock(String text) {
        return new org.sterl.llmpeon.context.SimpleContextItem(text).render().toString();
    }

    /**
     * Block-Granularitaet (TextContent) des Memory: seit R-CC-9 traegt EINE UserMessage mehrere
     * Bloecke, zaehlt eine Injektion pro Message nicht mehr, was pro Block injiziert wurde.
     */
    private static List<String> blocksOf(List<ChatMessage> memory) {
        return memory.stream()
                .flatMap(m -> ChatMessageUtil.extractMessages(m).stream())
                .toList();
    }

    private PoDelegateTool jonDelegate() {
        return aiService.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();
    }

    private static void assertDocsLinterOnly(List<String> names) {
        assertTrue("lintDocs expected", names.contains("lintDocs"));
        assertTrue("lintDocsAndTests expected", names.contains("lintDocsAndTests"));
        assertFalse("nextIds must NOT be visible outside Jon", names.contains("nextIds"));
    }

    private static void writeDoc(org.eclipse.core.resources.IProject p, String fileName,
            String idPrefix, String id) throws IOException {
        var dir = Files.createDirectories(Path.of(JdtUtil.diskPathOf(p)).resolve("docs"));
        Files.writeString(dir.resolve(fileName), """
                ---
                idPrefix: %s
                ---
                # %s Title
                """.formatted(idPrefix, id));
    }
    // --- Inc 3: ContextItem Integration Tests ---------------------------------

    /**
     * Revision ADR-0032 (2026-08-23): Jon's static (persistent) context is EXACTLY Env — the
     * Workspace-Memory snapshot left the system prompt, the memory lives exclusively in the
     * turn context. No file items either (docs/memory.md, docs/index.md, AGENTS.md ride in the
     * turn context, ADR-0029). Deterministic: the memory entry is persisted BEFORE the service
     * build and must NOT leak into the static context; reset in a finally.
     * R-N1 (2026-09-16, 29a341b): the slaves no longer share Jon's list object — each gets a
     * COPY of his context plus exactly one name item ("Your name is &lt;uiName&gt;" + AGENT_MODE);
     * the leak guards apply to the slave contexts as well.
     */
    @Test
    public void test_staticContext_isEnvOnly() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: a memory entry persisted BEFORE the service build
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        String memoryText = "static context memory entry";
        wmt.memoryAdd(memoryText);
        try {
            // AND: file items that must NOT land in the static context
            eclipseWriteFile("docs/memory.md", "# Memory\n- project context");
            eclipseWriteFile("docs/index.md", "# Docs Index\n- feature-x");

            // Frischer Service
            var ccm = new ConfiguredChatModel(LlmConfig.builder()
                    .model("test").url("http://localhost:0")
                    .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test")).build());
            forgetRememberedAgent();
            var svc = new PeonAiService(() -> {}, null, null, null, ccm);
            svc.setProject(project);
            svc.clearAll();
            ccm.setChatModel(streamMock.buildOkMock());
            svc.setProject(project);
            svc.setActiveAgent(AiPoAgent.NAME);

            // THEN: Jon's static context is exactly Env (1 item) — WITHOUT the memory snapshot
            var jon = svc.getActiveAgent();
            var ctx = jon.getStaticContext();
            assertEquals(1, ctx.size());
            assertContains(ctx.get(0).render().body(), "user language:"); // Env

            // AND: no memory snapshot and no file items in the static context
            var forbidden = List.of(memoryText, "docs/memory.md", "docs/index.md");
            var rendered = ctx.stream().map(ContextItem::render).filter(r -> r != null)
                    .map(TaggedInput::body).toList();
            forbidden.forEach(f -> assertHasNoMessageWith(rendered, f));

            // AND: the slaves get a COPY of Jon's context + exactly one name item (R-N1), leak-free
            var delegate = jon.getToolService().getTool(PoDelegateTool.class).orElseThrow();
            assertSlaveStaticContext(delegate.getPlanSlave(), "Plan", ctx, forbidden);
            assertSlaveStaticContext(delegate.getDevSlave(), "Dev", ctx, forbidden);
            assertSlaveStaticContext(delegate.getReviewSlave(), "Review", ctx, forbidden);
        } finally {
            wmt.memoryReset(); // isoliert: Memory nicht in andere Tests/Runs leaken
        }
    }

    /**
     * R-N1 (29a341b): a slave's static context is a COPY of Jon's (never the same list object)
     * plus exactly one name item containing the uiName and AGENT_MODE — and it stays free of
     * memory snapshots and file items.
     */
    private void assertSlaveStaticContext(AiAgent slave, String uiName, List<ContextItem> jonContext,
            List<String> forbidden) {
        var slaveContext = slave.getStaticContext();
        assertNotSame("slaves must get a copy, not Jon's list object", jonContext, slaveContext);
        assertEquals(jonContext.size() + 1, slaveContext.size());
        for (int i = 0; i < jonContext.size(); i++) {
            assertEquals(jonContext.get(i).render().body(), slaveContext.get(i).render().body());
        }
        var nameItem = slaveContext.get(jonContext.size()).render().body();
        assertContains(nameItem, "Your name is " + uiName);
        assertContains(nameItem, AiPoAgent.AGENT_MODE);
        var rendered = slaveContext.stream().map(ContextItem::render).filter(r -> r != null)
                .map(TaggedInput::body).toList();
        forbidden.forEach(f -> assertHasNoMessageWith(rendered, f));
    }
    /**
     * F2-Delta (issue-03 main scenario, ADR-0032 Rev): ReloadConfigTool.reloadConfig() calls
     * agentService.reloadAgents() directly — its callback chain never reaches updateConfig. The
     * PeonAiService constructor wraps the onAgentReload callback so that after the reload, Env is
     * re-baked into the static context of every agent (new custom agents included) and only then
     * the original UI callback fires. Memory is no longer part of the re-bake (dynamic only).
     */
    @Test
    public void test_reloadConfig_rebakesStaticContext_forNewCustomAgents() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: a memory entry persisted BEFORE the service build
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        String memoryText = "reload rebake memory entry";
        wmt.memoryAdd(memoryText);
        try {
            // AND: a unique config dir with an agent folder — AGENT.md lands only AFTER the build,
            // so the custom agent appears exclusively through the reload
            var configDir = Files.createTempDirectory("peon-reload-test");
            var agentDir = Files.createDirectories(configDir.resolve(LlmConfig.AGENT_DIRECTORY).resolve("TestAgent"));

            var ccm = new ConfiguredChatModel(LlmConfig.builder()
                    .model("test").url("http://localhost:0")
                    .configDir(configDir).build());
            var svcRef = new AtomicReference<PeonAiService>();
            var callbackState = new AtomicReference<String>();
            forgetRememberedAgent();
            var svc = new PeonAiService(() -> {}, null, null, () -> {
                // capture at the moment the original UI callback fires: is the re-bake already done?
                var custom = svcRef.get().getAgentService().get("TestAgent");
                callbackState.set(custom.isPresent() && !custom.get().getStaticContext().isEmpty()
                        ? "baked" : "not-baked");
            }, ccm);
            svcRef.set(svc);
            svc.setProject(project);
            ccm.setChatModel(streamMock.buildOkMock());
            assertFalse("custom agent must not exist before the reload",
                    svc.getAgentService().get("TestAgent").isPresent());

            // AND: the custom agent exists from here on
            Files.writeString(agentDir.resolve("AGENT.md"),
                    "---\nread-only: true\ninclude-default: true\n---\nYou are TestAgent.\n");

            // WHEN: the scaffold agent reloads the config (direct reloadAgents() path — NOT updateConfig)
            var scaffold = svc.getAgentService().get(AiScaffoldAgent.NAME).orElseThrow();
            var reloadTool = scaffold.getToolService().getTool(ReloadConfigTool.class).orElseThrow();
            reloadTool.reloadConfig();

            // THEN: the new custom agent carries Env in its static context (system prompt) — no memory
            var custom = svc.getAgentService().get("TestAgent").orElseThrow();
            var ctx = custom.getStaticContext();
            assertContains(ctx.get(0).render().body(), "user language:"); // Env

            // AND: the original callback fired AFTER the re-bake
            assertEquals("baked", callbackState.get());
        } finally {
            wmt.memoryReset(); // isoliert: Memory nicht in andere Tests/Runs leaken
        }
    }

    /** ADR-0029: the turn context carries the project info AND AGENTS.md (no longer in the system prompt). */
    @Test
    public void test_turnContextSupplier_providesProjectInfoAndAgentsMd() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();

        // GIVEN: AGENTS.md exists (write before setProject so agentsMdService.load picks it up)
        var content = "# Test Specifics";
        eclipseWriteFile("AGENTS.md", content);

        // AND mock server configured
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed summary"));

        // WHEN: compact triggers restoreTurnContext (3 seeds — R16: compact skips < 3 messages)
        aiService.getActiveAgent().getMemory().add(UserMessage.from("User Message..."));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("AI response..."));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("AI response 2..."));
        aiService.getActiveAgent().compact(null, null);

        // THEN: turn context restored — project info AND AGENTS.md
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(memory, UserContext.PROJECT_TAG);
        assertHasUserMessageWith(memory, content);
    }

    /** S2 (ADR-0029): Jon's docs/memory.md + docs/index.md ride in his turn context (history). */
    @Test
    public void test_turnContext_providesJonFiles() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN
        aiService.setActiveAgent(AiPoAgent.NAME);
        aiService.getActiveAgent().getMemory().add(UserMessage.from("User Message..."));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("AI response..."));
        
        aiService.getActiveAgent().getMemory().clear();

        // GIVEN: Jon's docs exist
        eclipseWriteFile("docs/memory.md", "# Memory\n- project context");
        eclipseWriteFile("docs/index.md", "# Docs Index\n- feature-x");
        aiService.setProject(project);

        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));

        // WHEN: compact triggers restoreTurnContext (3 seeds — R16: compact skips < 3 messages)
        aiService.getActiveAgent().getMemory().add(UserMessage.from("User Message..."));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("AI response..."));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("AI response 2..."));
        aiService.getActiveAgent().compact(null, null);

        // THEN: both files are injected as history messages (header + content)
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(memory, "docs/memory.md");
        assertHasUserMessageWith(memory, "# Memory");
        assertHasUserMessageWith(memory, "docs/index.md");
        assertHasUserMessageWith(memory, "# Docs Index");

        // AND missing files -> nothing injected, no error
        eclipseDeleteResource("docs/memory.md");
        eclipseDeleteResource("docs/index.md");
        aiService.getActiveAgent().getMemory().clear();
        aiService.getActiveAgent().compact(null, null);
        memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasNoUserMessageWith(memory, "# Memory");
        assertHasNoUserMessageWith(memory, "# Docs Index");
    }

    /** S5 (ADR-0029): the slaves get AGENTS.md in their turn context via additionalContext. */
    @Test
    public void test_slaves_getAgentsMdInTurnContext() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        eclipseWriteFile("AGENTS.md", "# Slave Test Specifics");
        aiService.setProject(project);
        aiService.setActiveAgent(AiPoAgent.NAME);

        // AND mock server configured for the slave's call
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("plan done"));

        var delegate = aiService.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();

        // WHEN: Jon delegates to his plan slave
        delegate.talkPlan("make a plan");

        // THEN: the plan slave's memory contains the AGENTS.md content (via the additionalContext function)
        assertHasUserMessageWith(delegate.getPlanSlave().getMemory().getCopy(), "# Slave Test Specifics");
    }


    /** S4/S5 (ADR-0029): the slaves get the agent-specific AGENTS-<agent>.md — plan the PLAN one, dev the DEV one. */
    @Test
    public void test_slaves_getAgentSpecificMdInTurnContext() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        eclipseWriteFile("AGENTS.md", "# Base Specifics");
        eclipseWriteFile("AGENTS-DEV.md", "# Dev Specifics");
        eclipseWriteFile("AGENTS-PLAN.md", "# Plan Specifics");
        aiService.setProject(project);
        aiService.setActiveAgent(AiPoAgent.NAME);

        // AND mock server configured for the slave's call
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());

        var delegate = aiService.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();

        // WHEN: Jon delegates to his plan slave
        mockLlmServer.queueResponse(AiMessage.aiMessage("plan done"));
        delegate.talkPlan("make a plan");

        // THEN: the plan slave gets base + AGENTS-PLAN.md — NOT the dev file
        var planMemory = delegate.getPlanSlave().getMemory().getCopy();
        assertHasUserMessageWith(planMemory, "# Base Specifics");
        assertHasUserMessageWith(planMemory, "# Plan Specifics");
        assertHasNoUserMessageWith(planMemory, "# Dev Specifics");

        // WHEN: Jon delegates to his dev slave
        mockLlmServer.queueResponse(AiMessage.aiMessage("dev done"));
        delegate.askDev("what did you build?");

        // THEN: the dev slave gets base + AGENTS-DEV.md — NOT the plan file
        var devMemory = delegate.getDevSlave().getMemory().getCopy();
        assertHasUserMessageWith(devMemory, "# Base Specifics");
        assertHasUserMessageWith(devMemory, "# Dev Specifics");
        assertHasNoUserMessageWith(devMemory, "# Plan Specifics");
    }

    /**
     * SOLL (truncateMiddle survival): a Jon-Tool dispatch that references a plan must land the plan
     * content in the slave's FIRST user message — together with the prompt, not as a
     * separate/later message — so the plan survives a truncateMiddle compaction in the kept prefix.
     */
    @Test
    public void test_jonToolWithPlan_planInFirstUserMessage() {
        // GIVEN: Jon active, a released plan exists, dev slave (Da Mek) is fresh
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiPoAgent.NAME);
        var delegate = aiService.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();
        String planContent = "# Build Plan\n- step 1\n- step 2";
        aiService.getSharedToolService().getTool(ProjectPlanTool.class).get().planSave(planContent);

        // AND: LLM mock for the slave's call
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("build done"));

        // WHEN: Jon dispatches to his dev slave with the plan referenced
        delegate.buildWithDev("implement the plan");

        // THEN: the dev slave's FIRST user message holds prompt AND plan content
        var firstMsg = delegate.getDevSlave().getMemory().getCopy().get(0);
        assertTrue("first message must be a UserMessage", firstMsg instanceof UserMessage);
        var firstText = ChatMessageUtil.toString(firstMsg);
        assertContains(firstText, "implement the plan");    // the prompt
        assertContains(firstText, "# Build Plan");          // the plan content
    }

    // --- ADR-0028: Compact-Delegation Integration Tests -------------------------

    /** ADR-0029: compact restores the turn context for Jon (project + AGENTS.md + his docs survive). */
    @Test
    public void test_compactDelegatesToPoAgent() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Jon aktiv, docs/memory.md + docs/index.md + AGENTS.md existieren
        eclipseWriteFile("docs/memory.md", "# Memory\n- project context");
        eclipseWriteFile("docs/index.md", "# Docs Index\n- feature-x");
        eclipseWriteFile("AGENTS.md", "# Test Specifics\nRule 1");
        aiService.setProject(project);
        aiService.setActiveAgent(AiPoAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();

        // Memory füllen (simuliert Konversation vor Compact)
        aiService.getActiveAgent().getMemory().add(UserMessage.from("Talk 1"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("Reply 1"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("Reply 2"));

        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("WHAT: Compressed summary of conversation"));

        // WHEN: Compact via Agent
        aiService.getActiveAgent().compact(null, null);

        // THEN: Turn-Context (Project + AGENTS.md + Jons Docs) überlebt als UserMessage in Memory
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(memory, "# Test Specifics");
        assertHasUserMessageWith(memory, "# Memory");
        assertHasUserMessageWith(memory, "# Docs Index");
        assertHasUserMessageWith(memory, "User selected project:");

        // AND: Summary ist im Memory — letzter TextContent der Reseed-UserMessage (R-CC-9)
        assertHasUserMessageWith(memory, "WHAT: Compressed summary");

        // AND: alte Konversation ist weg (check all message texts)
        var allTexts = memory.stream()
                .map(m -> org.sterl.llmpeon.shared.ChatMessageUtil.toString(m))
                .toList();
        assertHasNoMessageWith(allTexts, "Talk 1");
    }

    /** Mixed restore: setUserContextInformations survives compact (restoreUserContext). */
    @Test
    public void test_compactMixedRestore_survives() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Dev-Agent mit setUserContextInformations
        aiService.setActiveAgent(AiDevAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();

        aiService.getActiveAgent().getMemory().add(UserMessage.from("old talk"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("old reply"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("old reply 2"));

        aiService.getActiveAgent().setTurnContextSupplier(() -> List.of(
                new org.sterl.llmpeon.context.SimpleContextItem("order1: be concise"),
                new org.sterl.llmpeon.context.SimpleContextItem("order2: no filler")));

        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));

        // WHEN: Compact via Agent
        aiService.getActiveAgent().compact(null, null);

        // THEN: orders sind im Memory (gerestored via restoreUserContext)
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(memory, "order1: be concise");
        assertHasUserMessageWith(memory, "order2: no filler");

        // AND: Summary — letzter TextContent der Reseed-UserMessage (R-CC-9)
        assertHasUserMessageWith(memory, "compressed");

        // AND: alte Konversation ist weg
        var allTexts = memory.stream()
                .map(m -> org.sterl.llmpeon.shared.ChatMessageUtil.toString(m))
                .toList();
        assertHasNoMessageWith(allTexts, "old talk");
    }

    /**
     * Compact + der naechste Turn duplizieren einen bestehenden Kontext nicht (contains-Check,
     * context-architecture.md Lazy-Verhalten). Der naechste Turn ist Teil des Tests: er rendert
     * denselben Turn-Context erneut — ohne den Check stuende er in zwei Bloecken.
     */
    @Test
    public void test_compactNoDuplicates() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Kontext bereits in Memory — 3 Messages, sonst skippt der Compact (R16)
        aiService.setActiveAgent(AiDevAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();

        String existingContext = "already in memory";
        aiService.getActiveAgent().getMemory().add(UserMessage.from(existingContext));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("reply"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("reply 2"));

        aiService.getActiveAgent().setTurnContextSupplier(() -> List.of(new org.sterl.llmpeon.context.SimpleContextItem(existingContext)));

        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));

        // WHEN: compact re-seedet den Turn-Context, der naechste Turn rendert ihn erneut
        aiService.getActiveAgent().compact(null, null);
        mockLlmServer.queueResponse(AiMessage.aiMessage("ok"));
        aiService.getActiveAgent().call("next turn", null);

        // THEN: der Kontext steht in genau EINEM Block
        long count = blocksOf(aiService.getActiveAgent().getMemory().getCopy()).stream()
                .filter(t -> t.contains(existingContext))
                .count();
        assertEquals("Context should appear exactly once (no duplicate after compact)", 1, count);
    }

    /** CompactSessionTool is registered in shared tool service and delegates to agent via compact. */
    @Test
    public void test_compactViaTool_delegatesToAgent() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Jon aktiv mit Memory-Inhalt
        eclipseWriteFile("AGENTS.md", "# Delegation Test");
        aiService.setProject(project);
        aiService.setActiveAgent(AiPoAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();
        aiService.getActiveAgent().getMemory().add(UserMessage.from("pre-compact talk"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("pre-compact reply"));
        aiService.getActiveAgent().getMemory().add(AiMessage.from("pre-compact reply 2"));

        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("WHAT: Delegated summary"));

        // CompactSessionTool lives in sharedToolService (Jon's own tool service has no defaults)
        assertIsPresent(aiService.getSharedToolService().getTool(CompactSessionTool.class));

        // WHEN: Compact via agent (the tool delegates to this path via request.getAgent())
        aiService.getActiveAgent().compact(null, null);

        // THEN: Memory enthält Project-Info + AGENTS.md + Summary (ADR-0029)
        var memory = aiService.getActiveAgent().getMemory().getCopy();
        assertHasUserMessageWith(memory, UserContext.PROJECT_TAG);
        assertHasUserMessageWith(memory, "# Delegation Test");
        assertHasUserMessageWith(memory, "WHAT: Delegated summary");
    }
    // --- Replica tests: issue-01 / issue-02 / KV-cache (append-only) ------------

    /**
     * issue-01 (NPE-Pfad): ohne ausgewähltes Projekt darf der Turn-Context-Pfad
     * ({@code PeonAiService.get()}, {@code _handoffLine == null}-Zweig mit
     * {@code getProject().getFile(PlanFiles.ACTIVE_PLAN)}) nicht mit NPE abbrechen —
     * der Turn läuft einfach ohne Plan-Reference durch.
     * Erwartet RED (NPE) = Reproduktion des Issues, kein Fehler im Test.
     */
    @Test
    public void test_turnContext_withoutProject_doesNotNpe() {
        // GIVEN: Dev-Agent aktiv, kein Handoff pending, KEIN Projekt ausgewählt
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiDevAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();
        aiService.getUserContext().setCurrentProject(null); // -> getProject() == null

        // AND: LLM-Mock, damit der Turn nach dem Turn-Context-Pfad komplett laufen kann
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        mockLlmServer.queueResponse(AiMessage.aiMessage("ok"));

        // WHEN: ein Turn wird getriggert (Turn-Context-Pfad, _handoffLine == null Zweig)
        // THEN (SOLL): kein NPE — ohne Projekt läuft der Turn ohne Plan-Reference durch
        aiService.call("hello", null);
    }

    /**
     * R-CG-7 (Negativ-Guard): kein .codegraph-Index ⇒ keine Codegraph-Zeile in der Projekt-Info
     * (keine Kontext-Blähung). Die Probe wird negativ gestubbt: unter R-CG-2 würde der
     * Walk-up den Repo-Root-Index finden, weil das OSGi-Test-Workspace im Repo liegt
     * (das Fixture-Projekt selbst hat keinen Index).
     */
    // R-CG-7
    @Test
    public void givenNoCodegraphInFixture_whenTurn_thenProjectInfoHasNoCodegraphLine() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Fixture-Projekt ohne .codegraph-Index — Probe negativ gestubbt (synchron angewendet)
        var codegraph = aiService.getCodegraphConnectionService();
        codegraph.setProbe(noIndexProbe());
        codegraph.apply();
        assertEquals(CodegraphConnectionService.Kind.OFF, codegraph.state().kind());
        assertTrue("OFF reason must mention codegraph: " + codegraph.state().reason(),
                codegraph.state().reason().contains("codegraph"));

        // WHEN: der Turn-Context wird gebaut
        var projectInfo = aiService.getUserContext().get().stream()
                .filter(i -> ("Project info " + project.getName()).equals(i.label()))
                .findFirst();

        // THEN: die Projekt-Info existiert, aber ohne Codegraph-Zeile
        assertTrue("project info item expected", projectInfo.isPresent());
        assertFalse("no codegraph line without an index: " + projectInfo.get().render(),
                projectInfo.get().render().body().contains("Codegraph index active"));
    }

    /** Negative probe: neither binary nor index (R-CG-7 premise — the fixture has no index). */
    private static CodegraphProbe noIndexProbe() {
        return new CodegraphProbe() {
            @Override
            public Optional<Path> findBinary() {
                return Optional.empty();
            }

            @Override
            public Optional<Path> findIndexWorkDir(Path projectDiskPath) {
                return Optional.empty();
            }
        };
    }

    /**
     * Revision ADR-0032 (2026-08-23): the slaves' SYSTEM message carries Env only — the shared
     * memory reaches them via the delegate tool's turn orders (first user message of the slave).
     * Fixture is persisted BEFORE the service build and reset in the finally (deterministic,
     * independent of workspace rest-state).
     */
    @Test
    public void test_slave_memoryInTurnOrders_notInSystemMessage() throws Exception {
        // GIVEN: das Workspace-Memory wird VOR dem Service-Build persistiert
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        String memoryText = "Remember: always use tabs, never spaces";
        wmt.memoryAdd(memoryText);
        try {
            var ccm = new ConfiguredChatModel(LlmConfig.builder()
                    .model("test").url("http://localhost:0")
                    .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test")).build());
            forgetRememberedAgent();
            var svc = new PeonAiService(() -> {}, null, null, null, ccm);
            svc.setProject(project);
            svc.clearAll();
            ccm.setChatModel(streamMock.buildOkMock());
            svc.setProject(project);
            svc.setActiveAgent(AiPoAgent.NAME);
            var delegate = svc.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();

            // AND: LLM-Mock für den Slaven-Call
            svc.updateConfig(svc.getConfig().toBuilder()
                    .providerType(AiProvider.OPEN_AI)
                    .url(mockLlmServer.getUrl()).build());
            mockLlmServer.queueResponse(AiMessage.aiMessage("plan done"));

            // WHEN: Jon delegiert an seinen Plan-Slaven
            delegate.talkPlan("make a plan");

            // THEN (SOLL): das Memory kommt über die Turn-Orders — erste UserMessage des Slaven
            var firstMsg = delegate.getPlanSlave().getMemory().getCopy().get(0);
            assertTrue("first message must be a UserMessage", firstMsg instanceof UserMessage);
            var firstText = ChatMessageUtil.toString(firstMsg);
            assertContains(firstText, "workspace-memory");
            assertContains(firstText, memoryText);

            // AND: die System-Message trägt Env, aber KEINEN Memory-Snapshot mehr
            var systemMessage = extractSystemMessage(mockLlmServer.getLastRequestBody());
            assertContains(systemMessage, "user language:"); // Env
            assertFalse("system prompt must not carry the memory snapshot",
                    systemMessage.contains(memoryText));

            // AND: der Dev-Slave (Da Mek) hat denselben Env-only StaticContext (kein Memory)
            var devRendered = delegate.getDevSlave().getStaticContext().stream()
                    .map(ContextItem::render)
                    .filter(r -> r != null)
                    .map(TaggedInput::body)
                    .toList();
            assertHasMessageWith(devRendered, "user language:"); // Env
            assertHasNoMessageWith(devRendered, memoryText);
        } finally {
            wmt.memoryReset(); // isoliert: Memory nicht in andere Tests/Runs leaken
        }
    }

    /**
     * KV-Cache-Regression ("chat"): die Chat-History wird zwischen Turns nicht angefasst —
     * der bisherige Message-Präfix bleibt byte-stabil (append-only, keine Re-Injektion /
     * Re-Sortierung / Ersetzung vorhandener Messages). Erwartet GREEN.
     */
    @Test
    public void test_chatHistory_appendOnly_betweenTurns() {
        // GIVEN: Dev-Agent, leeres Memory, LLM-Mock, Datei für den Tool-Call
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        aiService.setActiveAgent(AiDevAgent.NAME);
        aiService.getActiveAgent().getMemory().clear();
        aiService.updateConfig(aiService.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
        eclipseWriteFile("t3-file.txt", "tool content");

        // WHEN: Turn 1 — LLM antwortet mit Tool-Call, danach finale Antwort
        mockLlmServer.queueResponse(AiMessage.from(ToolExecutionRequest.builder()
                .name("eclipseReadFile")
                .arguments("{\"filePath\": \"" + JdtUtil.pathOf(project) + "/t3-file.txt\"}")
                .build()));
        mockLlmServer.queueResponse(AiMessage.aiMessage("turn1 done"));
        aiService.call("first message", null);
        var prefixAfterTurn1 = snapshotMemory(aiService.getActiveAgent());

        // WHEN: Turn 2 — KEIN clear/compact dazwischen
        mockLlmServer.queueResponse(AiMessage.aiMessage("turn2 done"));
        aiService.call("second message", null);
        var memoryAfterTurn2 = snapshotMemory(aiService.getActiveAgent());

        // THEN: der Turn-1-Präfix ist byte-stabil (append-only)
        assertTrue("history must only grow", memoryAfterTurn2.size() >= prefixAfterTurn1.size());
        for (int i = 0; i < prefixAfterTurn1.size(); i++) {
            assertEquals("message at index " + i + " was modified between turns",
                    prefixAfterTurn1.get(i), memoryAfterTurn2.get(i));
        }
    }

    // --- ADR-0032: Workspace-Memory dynamisch im Turn-Context -------------------

    /** Baut einen Service, nachdem die Memory-Fixture persistiert wurde (deterministisch). */
    private PeonAiService buildServiceWithPersistedMemory() {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test")).build());
        forgetRememberedAgent();
        var svc = new PeonAiService(() -> {}, null, null, null, ccm);
        svc.setProject(project);
        svc.clearAll();
        ccm.setChatModel(streamMock.buildOkMock());
        svc.setProject(project);
        return svc;
    }

    private void useMockLlm(PeonAiService svc) {
        svc.updateConfig(svc.getConfig().toBuilder()
                .providerType(AiProvider.OPEN_AI)
                .url(mockLlmServer.getUrl()).build());
    }

    /**
     * BDD 1 (ADR-0032): das Workspace-Memory wird pro Turn frisch in den Turn-Context gerendert —
     * zusätzlich zum statischen Snapshot. Fixture VOR dem SUT-Build persistieren, im finally räumen.
     */
    @Test
    public void test_turnContext_containsFreshMemorySnapshot() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Memory enthält E1 (persistiert VOR dem Service-Build)
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        String entry = "fresh snapshot memory entry";
        wmt.memoryAdd(entry);
        try {
            var svc = buildServiceWithPersistedMemory();
            svc.setActiveAgent(AiDevAgent.NAME);
            useMockLlm(svc);
            mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));

            // WHEN: ein Turn beginnt (compact restored den Turn-Context) — 3 Seeds (R16: compact skippt < 3)
            svc.getActiveAgent().getMemory().add(UserMessage.from("User Message..."));
            svc.getActiveAgent().getMemory().add(AiMessage.from("AI response..."));
            svc.getActiveAgent().getMemory().add(AiMessage.from("AI response 2..."));
            svc.getActiveAgent().compact(null, null);

            // THEN: UserMessage mit dedupKey-Präfix UND E1
            var memory = svc.getActiveAgent().getMemory().getCopy();
            assertHasUserMessageWith(memory, "workspace-memory");
            assertHasUserMessageWith(memory, entry);
        } finally {
            wmt.memoryReset(); // isoliert: Memory nicht in andere Tests/Runs leaken
        }
    }

    /**
     * BDD 2 (ADR-0032, R1 in context-architecture.md): memoryAdd erhöht die Revision → der
     * dedupKey wird neu → ein neuer Snapshot wird injiziert; der alte Snapshot bleibt bis Compact in der
     * History (append-only).
     */
    @Test
    public void test_memoryChange_reinjectsNewSnapshot_keepsOld() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Snapshot S1 (E1) ist als Turn-Context injiziert
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        String e1 = "first memory entry stays until compact";
        wmt.memoryAdd(e1);
        try {
            var svc = buildServiceWithPersistedMemory();
            svc.setActiveAgent(AiDevAgent.NAME);
            useMockLlm(svc);
            mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));
            // 3 Seeds (R16: compact skippt < 3 Messages)
            svc.getActiveAgent().getMemory().add(UserMessage.from("User Message..."));
            svc.getActiveAgent().getMemory().add(AiMessage.from("AI response..."));
            svc.getActiveAgent().getMemory().add(AiMessage.from("AI response 2..."));
            svc.getActiveAgent().compact(null, null);
            assertHasUserMessageWith(svc.getActiveAgent().getMemory().getCopy(), e1);

            // WHEN: E2 kommt hinzu und der nächste Turn beginnt — über die LIVE-Instanz des
            // Service (die test-lokale teilt nur die Prefs, nicht die geladenen entries)
            String e2 = "second memory entry arrives mid session";
            svc.getSharedToolService().getTool(WorkspaceMemoryTool.class).orElseThrow().memoryAdd(e2);
            mockLlmServer.queueResponse(AiMessage.aiMessage("compressed again"));
            svc.getActiveAgent().getMemory().add(UserMessage.from("turn after change"));
            svc.getActiveAgent().call((String) null, null);

            // THEN: neue Message mit E2 (Revision gestiegen) AND alte Message mit E1 noch vorhanden
            var memory = svc.getActiveAgent().getMemory().getCopy();
            assertHasUserMessageWith(memory, e2);
            assertHasUserMessageWith(memory, e1);

            // AND: der alte Snapshot S1 bleibt unangetastet — genau EIN Block mit E1 OHNE E2.
            // Block- statt Message-Granularität (R-CC-9): die Reseed-UserMessage trägt den
            // nächsten User-Turn mit, S1 und S2 leben danach in derselben Message.
            long oldSnapshotCount = blocksOf(memory).stream()
                    .filter(t -> t.contains(e1) && !t.contains(e2))
                    .count();
            assertEquals("old snapshot must stay exactly once", 1, oldSnapshotCount);
        } finally {
            wmt.memoryReset();
        }
    }

    /**
     * BDD 4 (ADR-0032): leeres Memory → render() == null → das Item wird still übersprungen,
     * keine Message mit dem dedupKey-Präfix.
     */
    @Test
    public void test_emptyMemory_noMemoryItemInjected() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: leeres Memory
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        try {
            var svc = buildServiceWithPersistedMemory();
            svc.setActiveAgent(AiDevAgent.NAME);
            useMockLlm(svc);
            mockLlmServer.queueResponse(AiMessage.aiMessage("compressed"));

            // WHEN: ein Turn beginnt
            svc.getActiveAgent().compact(null, null);

            // THEN: keine Message mit "workspace-memory"
            assertHasNoUserMessageWith(svc.getActiveAgent().getMemory().getCopy(), "workspace-memory");
        } finally {
            wmt.memoryReset();
        }
    }

    /**
     * BDD 3 (ADR-0032, R3): Jons Delegations-Orders tragen den Memory-Snapshot — Plan-Ref +
     * AGENTS.md + Memory. Der Supplier läuft lazy pro dispatch(), also sieht eine zweite
     * Delegation nach memoryAdd(E2) den frischen Stand (E2) im Slaven-Kontext.
     */
    @Test
    public void test_slaveOrders_containMemorySnapshot() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Memory enthält E1 (persistiert VOR dem Service-Build)
        var wmt = new WorkspaceMemoryTool();
        wmt.memoryReset();
        String e1 = "slave orders memory entry";
        wmt.memoryAdd(e1);
        try {
            var svc = buildServiceWithPersistedMemory();
            svc.setActiveAgent(AiPoAgent.NAME);
            useMockLlm(svc);

            var delegate = svc.getActiveAgent().getToolService().getTool(PoDelegateTool.class).orElseThrow();

            // WHEN: Jon delegiert an seinen Plan-Slaven
            mockLlmServer.queueResponse(AiMessage.aiMessage("plan done"));
            delegate.talkPlan("make a plan");

            // THEN: erste UserMessage des Slaven enthält Plan-Ref + AGENTS.md + E1
            var firstMsg = delegate.getPlanSlave().getMemory().getCopy().get(0);
            assertTrue("first message must be a UserMessage", firstMsg instanceof UserMessage);
            var firstText = ChatMessageUtil.toString(firstMsg);
            assertContains(firstText, "workspace-memory");   // dedupKey-Präfix des Memory-Snapshots
            assertContains(firstText, e1);                   // der Snapshot selbst

            // WHEN: E2 kommt hinzu (live Instanz!) und Jon delegiert erneut
            String e2 = "second delegation sees fresh memory";
            svc.getSharedToolService().getTool(WorkspaceMemoryTool.class).orElseThrow().memoryAdd(e2);
            mockLlmServer.queueResponse(AiMessage.aiMessage("plan done again"));
            delegate.talkPlan("continue planning");

            // THEN: die zweite Delegation sieht E2 (lazy frischer Stand pro dispatch)
            assertHasUserMessageWith(delegate.getPlanSlave().getMemory().getCopy(), e2);
        } finally {
            wmt.memoryReset();
        }
    }

    // --- ADR-0042: Project Skill Slot (org.sterl.llmpeon.core/docs/project-skills.md R2a/R2b/R2c) -------

    /**
     * ADR-0042 (R2a/R2b): switching the project replaces ONLY the project skill slot — the config
     * slot is untouched (masked config skills survive), the previous project's skills are gone.
     */
    @Test
    public void setProject_replacesProjectSlotOnly() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var otherProject = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_other");
        if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        otherProject.create(new NullProgressMonitor());
        otherProject.open(new NullProgressMonitor());

        var configSkillsDir = aiService.getConfig().getConfigDir().resolve(LlmConfig.SKILL_DIRECTORY);
        var fixtureSkillsDir = Files.createDirectories(
                Path.of(JdtUtil.diskPathOf(project)).resolve(SkillService.PROJECT_SKILLS_DIR));
        var otherSkillsDir = Files.createDirectories(
                Path.of(JdtUtil.diskPathOf(otherProject)).resolve(SkillService.PROJECT_SKILLS_DIR));
        try {
            // GIVEN: one config skill + one project skill each for the fixture and aaa_other
            Files.writeString(Files.createDirectories(configSkillsDir).resolve("cfg-skill.md"),
                    "---\nname: cfg-skill\ndescription: config skill\n---\nConfig body.");
            aiService.getSkillService().refresh(configSkillsDir);
            Files.writeString(fixtureSkillsDir.resolve("fixture-skill.md"),
                    "---\nname: fixture-skill\ndescription: fixture project skill\n---\nFixture body.");
            Files.writeString(otherSkillsDir.resolve("other-skill.md"),
                    "---\nname: other-skill\ndescription: other project skill\n---\nOther body.");

            // WHEN: the fixture project is selected
            aiService.setProject(project);

            // THEN: the config skill + the fixture's project skill are visible
            var names = skillNames(aiService);
            assertTrue("expected cfg-skill: " + names, names.contains("cfg-skill"));
            assertTrue("expected fixture-skill: " + names, names.contains("fixture-skill"));

            // WHEN: switch to aaa_other
            aiService.setProject(otherProject);

            // THEN: aaa_other's project skill is present, the config skill survived (R2b),
            // the fixture's project skill is gone (R2a)
            names = skillNames(aiService);
            assertTrue("expected other-skill: " + names, names.contains("other-skill"));
            assertTrue("config slot must survive the project switch: " + names, names.contains("cfg-skill"));
            assertFalse("old project skill must be gone: " + names, names.contains("fixture-skill"));
        } finally {
            deleteOwnSkillArtifacts(fixtureSkillsDir, "fixture-skill.md");
            deleteOwnSkillArtifacts(otherSkillsDir, "other-skill.md");
            Files.deleteIfExists(configSkillsDir.resolve("cfg-skill.md"));
            if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        }
    }

    /**
     * R17 wiring guard (production wiring, not the component seam): PeonAiService as the composition
     * root injects the user skills root {@code ~/.agents/skills} and keeps the deprecated
     * {@code <configDir>/skills} plus the project root — all three, in ascending precedence.
     * Paths only: the real {@code ~/.agents/skills} is never read or written.
     */
    // R17
    @Test
    public void skillService_wiresThreeRoots() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN the deprecated root set through the config path, the project root through setProject
        aiService.updateConfig(aiService.getConfig());
        aiService.setProject(project);

        // THEN skillRoot() carries exactly the three responsible roots, ascending precedence
        var legacyRoot = aiService.getConfig().getConfigDir().resolve(LlmConfig.SKILL_DIRECTORY);
        var userRoot = Path.of(System.getProperty("user.home")).resolve(SkillService.USER_SKILLS_DIR);
        var projectRoot = Path.of(JdtUtil.diskPathOf(project)).resolve(SkillService.PROJECT_SKILLS_DIR);

        assertEquals(List.of(legacyRoot, userRoot, projectRoot), aiService.getSkillService().skillRoots());
    }

    /**
     * R10/R17 wiring proof on the production seam: the write validator the {@link AiScaffoldAgent}
     * gets from {@code PeonAiService} carries the real home dir's user skills root. Core tests inject
     * the root through the setter, so only this one fails if the composition root stops handing it
     * over. Validator calls only — no file is written, nothing under the home dir is touched.
     */
    // R10/R17
    @Test
    public void scaffoldWriteValidator_acceptsHomeUserAgentsRoot() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN the scaffold agent of the real wiring (persistent agent — not in getAgent(name))
        var validator = aiService.getAgents().stream()
                .filter(AiScaffoldAgent.class::isInstance)
                .findFirst()
                .orElseThrow()
                .getWriteValidator();
        var home = Path.of(System.getProperty("user.home"));

        // THEN the user skills root is writable — the R17 migration target, and the open project's
        // skills dir proves the additional-roots supplier is wired at all (R10)
        validator.validate(home.resolve(SkillService.USER_SKILLS_DIR).resolve("x").resolve("SKILL.md").toString());
        validator.validate(Path.of(JdtUtil.diskPathOf(project)).resolve(SkillService.PROJECT_SKILLS_DIR)
                .resolve("x").resolve("SKILL.md").toString());

        // BUT a root is a root, not the home dir: a foreign tool dir and a loose file stay denied
        try {
            validator.validate(home.resolve(".claude").resolve("skills").resolve("x.md").toString());
            fail("a foreign home dir must stay denied");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().startsWith("Write denied"));
        }
        try {
            validator.validate(home.resolve("notes.md").toString());
            fail("a loose file in the home dir must stay denied");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().startsWith("Write denied"));
        }
    }


    /**
     * ADR-0042 (R2c, pinning) — service-level contract: the project skill slot is replaced ONLY by
     * {@code setProject}. The pin action itself never calls it (AIChatView.onPinChange only flips
     * the pin flag) and a selection while pinned is guarded in the view (manual UI territory), so
     * the slot stays on the pinned project until the unpin-with-selection re-calls setProject.
     * Declared characterization for the pin-flag half (the flag alone changes nothing by design);
     * the falsifiable proof is the slot following — and only following — setProject.
     */
    @Test
    public void pinnedProject_keepsSkillComponent_untilSetProject() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var otherProject = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_other");
        if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        otherProject.create(new NullProgressMonitor());
        otherProject.open(new NullProgressMonitor());

        var fixtureSkillsDir = Files.createDirectories(
                Path.of(JdtUtil.diskPathOf(project)).resolve(SkillService.PROJECT_SKILLS_DIR));
        var otherSkillsDir = Files.createDirectories(
                Path.of(JdtUtil.diskPathOf(otherProject)).resolve(SkillService.PROJECT_SKILLS_DIR));
        try {
            // GIVEN: fixture project (A) selected — its project skill is in the slot
            Files.writeString(fixtureSkillsDir.resolve("fixture-skill.md"),
                    "---\nname: fixture-skill\ndescription: fixture project skill\n---\nFixture body.");
            Files.writeString(otherSkillsDir.resolve("other-skill.md"),
                    "---\nname: other-skill\ndescription: other project skill\n---\nOther body.");
            aiService.setProject(project);
            var names = skillNames(aiService);
            assertTrue("expected fixture-skill: " + names, names.contains("fixture-skill"));

            // WHEN: the user pins A and selects a resource in B — the view guard keeps
            // setProject away from the service (UI contract, no service call here)
            aiService.getUserContext().setProjectPinned(true);

            // THEN: the slot stays on A
            names = skillNames(aiService);
            assertTrue("pinned slot must stay on A: " + names, names.contains("fixture-skill"));
            assertFalse("B must not leak in: " + names, names.contains("other-skill"));

            // WHEN: unpin with selection in B — the view re-calls setProject(B)
            aiService.getUserContext().setProjectPinned(false);
            aiService.setProject(otherProject);

            // THEN: the slot switches to B
            names = skillNames(aiService);
            assertTrue("expected other-skill: " + names, names.contains("other-skill"));
            assertFalse("old project skill must be gone: " + names, names.contains("fixture-skill"));
        } finally {
            aiService.getUserContext().setProjectPinned(false);
            deleteOwnSkillArtifacts(fixtureSkillsDir, "fixture-skill.md");
            deleteOwnSkillArtifacts(otherSkillsDir, "other-skill.md");
            if (otherProject.exists()) otherProject.delete(true, true, new NullProgressMonitor());
        }
    }
    /**
     * Replace/Indent regression guard (Paul 2026-10-01): planUpdate delegates to the shared
     * FileUtils.applyEdit. Guard: a newString with LEADING SPACES is written verbatim — no trim,
     * no duplication, exact replace semantics as described.
     */
    @Test
    public void planUpdate_leadingSpacesInNewString_notTrimmed_noDuplication() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());
        // GIVEN a saved plan with a single target token
        var planTool = aiService.getSharedToolService().getTool(ProjectPlanTool.class).orElseThrow();
        planTool.planSave("alpha\nbeta\n");
        try {
            // WHEN the token is replaced by an indented form whose newString still contains oldString
            planTool.planUpdate("beta", "    beta");

            // THEN the plan file is EXACTLY the expected form: leading spaces kept (no trim),
            // token appears once (no duplication), old form gone
            assertEquals("alpha\n    beta\n", planTool.planRead());
        } finally {
            eclipseDeleteResource("/test_project/" + PlanFiles.ACTIVE_PLAN);
        }
    }

// UC-PT-3
    @Test
    public void diskWrittenPlanVisibleInTurnContextThroughTheService() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var planDir = PeonTestFixture.dir().toPath().resolve(PlanFiles.PLAN_DIR);
        Files.createDirectories(planDir);
        var overview = planDir.resolve("active-plan.md");
        Files.writeString(overview, "# disk written plan\n", StandardCharsets.UTF_8);
        try {
            assertFalse("fixture must leave the workspace tree stale",
                    project.getFile(PlanFiles.ACTIVE_PLAN).exists());

            aiService.call("Ping", null);

            var userMessages = streamMock.getLastUserMessagesAsString();
            var projectBlock = userMessages.stream()
                    .filter(m -> m.contains("context: Project info " + project.getName()))
                    .findFirst();
            assertTrue("project info block expected in payload: " + userMessages,
                    projectBlock.isPresent());
            var block = projectBlock.get();

            assertTrue("block must contain Plan line: " + block,
                    block.contains("Plan: "));
            assertTrue("block must contain active-plan.md path: " + block,
                    block.contains(PlanFiles.ACTIVE_PLAN));
            assertTrue("block must contain project head: " + block,
                    block.contains(UserContext.PROJECT_TAG + project.getName()));

            assertFalse("no 'context: plan' block allowed: " + userMessages,
                    userMessages.stream().anyMatch(m -> m.contains("context: plan")));
            assertFalse("no 'Existing plan found' allowed: " + userMessages,
                    userMessages.stream().anyMatch(m -> m.contains("Existing plan found")));

            var memory = aiService.getActiveAgent().getMemory().getCopy();
            var memoryText = memory.stream().map(m -> ChatMessageUtil.toString(m)).toList();
            assertHasMessageWith(memoryText, "Ok");
        } finally {
            Files.deleteIfExists(overview);
            Files.deleteIfExists(planDir);
            project.getFolder(PlanFiles.PLAN_DIR).refreshLocal(IResource.DEPTH_INFINITE, new NullProgressMonitor());
        }
    }
// R-ATC-8: the preview target prefers the PO-Team slave (stricter class filter) over the
    // standalone persistent agent, so the preview never claims a tool the agent cannot call.
    @Test
    public void agentForPreviewSlotPrefersPoSlave() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var dev = aiService.agentForPreviewSlot(AgentModelConfig.DEV);
        var plan = aiService.agentForPreviewSlot(AgentModelConfig.PLAN);
        var review = aiService.agentForPreviewSlot(AgentModelConfig.REVIEW);

        // THEN each dev/plan/review slot resolves to a slave of the matching class,
        // and it is NOT the standalone persistent agent
        assertNotNull("dev preview target", dev);
        assertTrue("dev preview target is a dev agent", dev instanceof AiDevAgent);
        assertNotSame("dev preview target is the PO slave, not standalone",
                aiService.getAgent(AiDevAgent.NAME).orElseThrow(), dev);

        assertNotNull("plan preview target", plan);
        assertTrue("plan preview target is a plan agent", plan instanceof AiPlanAgent);
        assertNotSame("plan preview target is the PO slave, not standalone",
                aiService.getAgent(AiPlanAgent.NAME).orElseThrow(), plan);

        assertNotNull("review preview target", review);
        assertTrue("review preview target is a review agent", review instanceof AiReviewAgent);
        assertNotSame("review preview target is the PO slave, not standalone",
                aiService.getAgent(AiReviewAgent.NAME).orElseThrow(), review);

        // AND the PO slot resolves to Jon himself (the persistent PO agent)
        var po = aiService.agentForPreviewSlot(AgentModelConfig.PO);
        assertNotNull("po preview target", po);
        assertSame("po preview target is the persistent PO agent",
                aiService.getAgent(AiPoAgent.NAME).orElseThrow(), po);
    }

    // R-ATC-8: search and compact have no AiAgent — search previews via SearchAgentTool,
    // compact has no tools field.
    @Test
    public void agentForPreviewSlotSearchAndCompactReturnNull() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        assertNull("search has no AiAgent preview target",
                aiService.agentForPreviewSlot(AgentModelConfig.SEARCH));
        assertNull("compact has no AiAgent preview target",
                aiService.agentForPreviewSlot(AgentModelConfig.COMPACT));
        assertFalse("searchAgentTool is resolvable for the search preview",
                aiService.searchAgentTool().isEmpty());
    }

    // The former static-handle test (currentIsTheLastConstructedService) is GONE with the static
    // handle — its semantics (registry, activation, fallback) are covered by ChatTabsTest (GR-4 / issue #190 point 4).

    /**
     * R2 (org.sterl.llmpeon/docs/active-agent-persistence.md): the remembered agent is active again in
     * the next service — that service is the restart, minus the Eclipse restart. Jon is the chosen
     * agent on purpose: as a persistent agent he is only registered under his name after the config
     * refresh, so this also pins WHERE in the constructor the restore has to run.
     */
    @Test
    public void rememberedAgentIsRestoredInANewService() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: nothing remembered (beforeEach cleared the key) -> the default agent stays active
        assertEquals("a workspace without a remembered agent starts on the default",
                AiDevAgent.NAME, aiService.getActiveAgent().getName());

        // AND: the user picks Jon, which is what the dropdown does
        aiService.setActiveAgent(AiPoAgent.NAME);
        assertEquals(AiPoAgent.NAME, aiService.getActiveAgent().getName());
        assertEquals("the choice lands on the wire key of this workspace (R5)",
                AiPoAgent.NAME, InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID)
                        .get(REMEMBERED_AGENT_KEY, null));

        // WHEN: a second service is built for the same workspace — deliberately WITHOUT clearing
        // the remembered agent, that is the whole point
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test")).build());
        ccm.setChatModel(streamMock.buildOkMock());
        var restarted = new PeonAiService(() -> {}, null, null, null, ccm);
        restarted.setProject(project);

        // THEN: Jon is active again, not the Dev default
        assertEquals("the remembered agent survives the service build",
                AiPoAgent.NAME, restarted.getActiveAgent().getName());
    }

    /**
     * R-PT-5 (org.sterl.llmpeon/docs/plan-tool.md): the project binding re-establishes the plan
     * reference of an already active plan agent. The discriminator is the source of the handoff text —
     * the plan file, never the last answer of his persisted history.
     */
    // UC-PT-5
    @Test
    public void restoredPlanAgentGetsItsPlanReferenceOnProjectBinding() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: the user picked Plan (the key is the fixture here) and the project holds a plan
        var planFile = "/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN;
        eclipseWriteFile(planFile, "# plan\nR-PT-5-DISK-MARKER\n");
        aiService.setActiveAgent(AiPlanAgent.NAME);
        assertEquals(AiPlanAgent.NAME, InstanceScope.INSTANCE.getNode(PeonConstants.PLUGIN_ID)
                .get(REMEMBERED_AGENT_KEY, null));

        var restarted = newServiceWithRememberedAgent();
        // AND: the temptation of the fallback branch — Plan's last answer of an earlier session
        restarted.getActiveAgent().getMemory().add(AiMessage.from("STALE-MEMORY"));
        assertEquals("the restart has to start on Plan, otherwise this is not the case under test",
                AiPlanAgent.NAME, restarted.getActiveAgent().getName());

        try {
            // WHEN
            restarted.setProject(project);

            // THEN
            assertTrue("a restored plan agent with a plan in the project must hand off",
                    restarted.onHandoff());
            assertEquals(AiDevAgent.NAME, restarted.getActiveAgent().getName());
            var messages = restarted.getActiveAgent().getMemory().getCopy();
            assertHasUserMessageWith(messages, PlanFiles.ACTIVE_PLAN);
            assertHasUserMessageWith(messages, "R-PT-5-DISK-MARKER");
            assertHasNoUserMessageWith(messages, "Handover from Plan:");
        } finally {
            eclipseDeleteResource(planFile);
            forgetRememberedAgent();
        }
    }

    /**
     * UC-PT-5 BDD line 2: binding a project never reads the plan for an agent that cannot hand one
     * off — the reference stays empty for every agent but the plan agent.
     */
    // UC-PT-5
    @Test
    public void projectBindingLeavesNonPlanAgentWithoutPlanReference() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: Jon remembered (not Plan) while the project does hold a plan
        var planFile = "/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN;
        eclipseWriteFile(planFile, "# plan\nnever handed off\n");
        aiService.setActiveAgent(AiPoAgent.NAME);

        var restarted = newServiceWithRememberedAgent();
        try {
            assertEquals(AiPoAgent.NAME, restarted.getActiveAgent().getName());
            restarted.setProject(project);
            assertNotNull("the plan must be there, otherwise the empty reference proves nothing",
                    restarted.visiblePlan());

            // THEN
            assertNull("only an active plan agent may hold the plan reference",
                    ((AgentContextComponent) readField(restarted, "agentContext")).planRef());
        } finally {
            eclipseDeleteResource(planFile);
            forgetRememberedAgent();
        }
    }

    /**
     * R-SEL-5 (org.sterl.llmpeon/docs/user-context.md): the phantom handle an externally opened file
     * resolves to must never become state. The planRef assertion is what pins the guard as the FIRST
     * statement of setProject: moved behind clearPlan() it would leave the reference null here, because
     * a phantom is never re-preloaded.
     */
    // UC-SEL-5
    @Test
    public void phantomProjectHandleIsRejected() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: fixture project bound, plan agent active, its plan reference live
        var planFile = "/" + PeonTestFixture.PROJECT_NAME + "/" + PlanFiles.ACTIVE_PLAN;
        eclipseWriteFile(planFile, "# plan\nmust survive the phantom\n");
        aiService.setActiveAgent(AiPlanAgent.NAME);
        var agentContext = (AgentContextComponent) readField(aiService, "agentContext");
        var planRef = agentContext.planRef();
        assertNotNull("the fixture needs a live plan reference, otherwise this is not the case under test",
                planRef);

        // AND: a handle for a project the workspace does not know
        var phantom = ResourcesPlugin.getWorkspace().getRoot().getProject("phantom_selection_project");
        assertFalse("fixture must be a phantom handle", phantom.exists());

        // WHEN
        assertFalse("a phantom handle must be rejected", aiService.setProject(phantom));

        // THEN: the previous project stays bound and its plan reference is the SAME instance —
        // no clearPlan, no tool wiring, no plan I/O for the phantom
        assertEquals("the fixture project must stay bound", project, aiService.getProject());
        assertSame("the guard has to run before clearPlan()", planRef, agentContext.planRef());
    }

    /**
     * UC-SEL-5 BDD line 2: only exists() decides. A closed but real project is bound as before —
     * isOpen() as the criterion would break the ordinary selection in a closed project.
     */
    // UC-SEL-5
    @Test
    public void closedButExistingProjectIsStillAccepted() throws Exception {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        // GIVEN: a project that exists but is closed
        var closed = ResourcesPlugin.getWorkspace().getRoot().getProject("aaa_closed");
        if (closed.exists()) closed.delete(true, true, new NullProgressMonitor());
        closed.create(new NullProgressMonitor());
        closed.open(new NullProgressMonitor());
        closed.close(new NullProgressMonitor());
        assumeTrue("fixture needs a closed but existing project", closed.exists() && !closed.isOpen());
        try {
            // WHEN
            assertTrue("exists() and not isOpen() decides", aiService.setProject(closed));

            // THEN
            assertEquals(closed, aiService.getProject());
        } finally {
            aiService.setProject(project);
            closed.open(new NullProgressMonitor());
            closed.delete(true, true, new NullProgressMonitor());
        }
    }

    /** A second service for the same workspace — the restart, built from what the wire key holds. */
    private PeonAiService newServiceWithRememberedAgent() {
        var ccm = new ConfiguredChatModel(LlmConfig.builder()
                .model("test").url("http://localhost:0")
                .configDir(Path.of(System.getProperty("java.io.tmpdir"), ".peon-test")).build());
        ccm.setChatModel(streamMock.buildOkMock());
        return new PeonAiService(() -> {}, null, null, null, ccm);
    }

    /** Lowercase skill names currently visible in the effective view (config + project slots). */
    private static List<String> skillNames(PeonAiService svc) {
        return svc.getSkillService().getAllLoadedSkills().stream()
                .map(s -> s.getName().toLowerCase(Locale.ROOT))
                .toList();
    }

    private List<String> snapshotMemory(AiAgent agent) {
        return agent.getMemory().getCopy().stream()
                .map(m -> ChatMessageUtil.toString(m))
                .toList();
    }

// UC-SEL-6
    @Test
    public void nonScaffoldAgentsStaticContextHasNoFileAccess() {
        assumeTrue("Eclipse workspace not available", isWorkspaceAvailable());

        var agents = aiService.getAgents();
        assertFalse("agent list must not be empty", agents.isEmpty());

        var jon = agents.stream().filter(a -> a instanceof AiPoAgent).findFirst();
        var dev = agents.stream().filter(a -> a instanceof AiDevAgent && !(a instanceof AiPoAgent)).findFirst();
        assertTrue("Jon (PoAgent) must be present", jon.isPresent());
        assertTrue("Dev agent must be present", dev.isPresent());

        var devSlave = aiService.agentForPreviewSlot(AgentModelConfig.DEV);
        var planSlave = aiService.agentForPreviewSlot(AgentModelConfig.PLAN);
        var reviewSlave = aiService.agentForPreviewSlot(AgentModelConfig.REVIEW);
        assertNotNull("DEV preview slave must exist", devSlave);
        assertNotNull("PLAN preview slave must exist", planSlave);
        assertNotNull("REVIEW preview slave must exist", reviewSlave);

        record RoleCheck(String name, AiAgent agent) {}
        var roles = List.of(
                new RoleCheck("Jon", jon.get()),
                new RoleCheck("Dev", dev.get()),
                new RoleCheck("DEV slave", devSlave),
                new RoleCheck("PLAN slave", planSlave),
                new RoleCheck("REVIEW slave", reviewSlave));

        for (var role : roles) {
            var ctx = role.agent().getStaticContext();
            assertNotNull("static context must exist for " + role.name(), ctx);
            assertFalse("static context must not be empty for " + role.name(), ctx.isEmpty());

            var isSlave = role.name().endsWith("slave");
            for (var item : ctx) {
                var rendered = item.render();
                assertNotNull("static item must render for " + role.name(), rendered);
                var body = rendered.body();
                assertNotNull("rendered body must not be null for " + role.name(), body);

                assertFalse("must NOT contain FILE ACCESS: " + role.name() + " — body: " + body,
                        body.contains("FILE ACCESS"));

                if (!isSlave) {
                    assertTrue("must contain Today: " + role.name() + " — body: " + body,
                            body.contains("Today:"));
                    assertTrue("must contain os name: " + role.name() + " — body: " + body,
                            body.contains("os name:"));
                    assertTrue("must contain user language: " + role.name() + " — body: " + body,
                            body.contains("user language:"));
                }
            }
        }
    }
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Extrahiert die System-Message (role=system) aus dem letzten LLM-Request-Body. */
    private String extractSystemMessage(String body) throws Exception {
        if (body == null) return null;
        var root = JSON.readTree(body);
        for (var msg : root.path("messages")) {
            if ("system".equals(msg.path("role").asText())) {
                var content = msg.path("content");
                return content.isTextual() ? content.asText() : content.toString();
            }
        }
        return null;
    }
}
