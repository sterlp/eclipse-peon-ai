package org.sterl.llmpeon.tool.tools;

import org.sterl.llmpeon.compact.CompactConstants;

import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;

public class CompactSessionTool extends AbstractTool {
    public static final String NAME = CompactConstants.TOOL_NAME;

    @Tool(name = CompactSessionTool.NAME,
            value = "Replace the whole conversation with your handover to free context. You continue right after it.")
    public String compactSession(
            @P(description = "Your handover — all you keep. User instructions verbatim (newest wins); goal, decisions and why; paths (plan, spec, files); done so far; open question to the user; next concrete step; hard-won facts (file:line, latest error verbatim). Content already in files: path only.", required = false, name = "handover")
            String handover) {
        if (request.getAgent() == null) {
            throw new IllegalStateException("compactSession requires an owning agent");
        }
        return request.requestCompact(handover) ? CompactConstants.COMPACT_SCHEDULED : CompactConstants.COMPACT_ALREADY_SCHEDULED;
    }
}
