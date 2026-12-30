# Chat Tabs — Theme

Several conversations in one Eclipse window, plus the connections they share. Owner of the tab UI is
the plugin `org.sterl.llmpeon`; the lane *rules* (numbering as address, lane messages) belong to core
and stay there: [lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md).

| Doc | Ziel | Status |
|---|---|---|
| [chat-tabs.md](chat-tabs.md) | Several tabs in one window, each its own conversation with its own workspace context | 🚧 repairs on `fix/chat-tabs-agent-memory-restore`, Paul's second smoke accepted them; the per-tab user context is decided and not built |
| [chat-tabs-architektur.md](chat-tabs-architektur.md) | Who owns what: tab lifecycle, the active-tab answer, the shared guideline store | 🚧 — project binding decided 2026-12-30 (per tab), the doc still describes the built window version |
| [shared-connections.md](shared-connections.md) | One codegraph connection and one MCP set per window instead of one per tab | 🚧 — R-SC-1 (codegraph) ✅ built 2026-12-30, R-SC-2 (shared MCP set) parked |

Work lists and evidence stay out of docs: `peon-plan/chat-tabs-smoke-defects.md`.
