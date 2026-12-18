package org.sterl.llmpeon.tool.guardrail;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class GuardrailServiceTest {
    @Test
    void chainKeepsOrderAndCopiesItsList() {
        var entries = new ArrayList<ToolGuardrail>(List.of((tool, result) -> result + "1", (tool, result) -> result + "2"));
        var service = new GuardrailService(entries);
        entries.clear();
        assertThat(service.apply(null, "start")).isEqualTo("start12");
    }
}
