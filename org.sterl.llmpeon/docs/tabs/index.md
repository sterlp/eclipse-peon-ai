# Chat Tabs — Theme

Several conversations in one Eclipse window, plus the connections they share. Owner of the tab UI is
the plugin `org.sterl.llmpeon`; the lane *rules* (numbering as address, lane messages) belong to core
and stay there: [lanes.md](../../../org.sterl.llmpeon.core/docs/lanes.md).

| Doc | Ziel | Status |
|---|---|---|
| [chat-tabs.md](chat-tabs.md) | Several tabs in one window, each its own conversation, the workspace context shared | 🚧 in design/verification — on `main` since PR #195, Paul's smoke test of 2026-12-29 failed with eight findings, repair running |
| [chat-tabs-architektur.md](chat-tabs-architektur.md) | Who owns what: tab lifecycle, the active-tab answer, the shared guideline store | 🚧 — ownership of the project binding still undecided |
| [shared-connections.md](shared-connections.md) | One codegraph connection and one MCP set per window instead of one per tab | ❌ specified, parked — the interim (no extra connection per tab) is built, the real shared stack is not |

Work lists and evidence stay out of docs: `peon-plan/chat-tabs-smoke-defects.md`.
