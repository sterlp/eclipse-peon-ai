package org.sterl.llmpeon.lane;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.sterl.llmpeon.agent.model.UserInput;
import org.sterl.llmpeon.tool.ToolService;

import dev.langchain4j.model.chat.request.json.JsonStringSchema;

class LanesToolTest {
    @Test
    void theToolCarriesTextNotFiles() {
        var directory = new LaneDirectory() {
            @Override
            public List<Lane> lanes() { return List.of(); }
            @Override
            public void admit(String senderId, String targetName, UserInput input) {
                throw new AssertionError("schema inspection must not send");
            }
        };
        ToolService tools = new ToolService(false);
        tools.addTool(new LanesTool("id", "beta", new LaneMessages(directory)));
        var specs = tools.toolSpecifications();
        assertThat(specs).hasSize(2);
        var send = specs.stream().filter(s -> s.name().equals(LanesTool.SEND)).findFirst().orElseThrow();
        var list = specs.stream().filter(s -> s.name().equals(LanesTool.LIST)).findFirst().orElseThrow();
        assertThat(send.parameters().properties()).containsOnlyKeys("lane", "text");
        assertThat(send.parameters().properties().values()).allSatisfy(value ->
                assertThat(value).isInstanceOf(JsonStringSchema.class));
        assertThat(list.parameters()).isNull();
    }

    @Test
    void toolNameConstantsAreTheSingleSource() {
        assertThat(LanesTool.LIST).isEqualTo("lanesList");
        assertThat(LanesTool.SEND).isEqualTo("lanesSend");
        assertThat(LaneMessageCodec.input("beta", "hello").text()).contains("calling " + LanesTool.SEND);
    }
}
