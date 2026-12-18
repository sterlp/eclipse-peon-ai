package org.sterl.llmpeon.tool.guardrail;

public interface ToolGuardrail {
    String apply(ToolView tool, String result);
}
