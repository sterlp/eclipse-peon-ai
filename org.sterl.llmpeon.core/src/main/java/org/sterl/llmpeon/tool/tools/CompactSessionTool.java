package org.sterl.llmpeon.tool.tools;

import org.sterl.llmpeon.compact.CompactConstants;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class CompactSessionTool extends AbstractTool {
    public static final String NAME = CompactConstants.TOOL_NAME;

    // changes to description together with the compact hint!
    @Tool(name = CompactSessionTool.NAME,
            value = "Replace the whole conversation with your handover to free context. You continue right after it.")
    public String compactSession(
            @P(description = """
                Your handover — all you keep. Include: user instructions verbatim (newest wins); goal, decisions and why; progress; 
                blockers, open questions, next concrete step; hard-won facts (file:line, latest error verbatim); mistakes and lessons; 
                proposed SKILL changes (propose only). Content already in files: path only; note what changed and is not yet written there. 
                Never invent facts.
                """, 
                required = false, name = "handover")
            String handover) {
        if (request.getAgent() == null) {
            throw new IllegalStateException("compactSession requires an owning agent");
        }
        return request.requestCompact(handover) ? CompactConstants.COMPACT_SCHEDULED : CompactConstants.COMPACT_ALREADY_SCHEDULED;
    }
}
