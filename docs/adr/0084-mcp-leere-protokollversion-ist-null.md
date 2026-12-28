# ADR 0084 — MCP: leere Protokollversion heißt der Bibliothek gegenüber null, nicht ""

Status: Accepted (2026-12-28, Jon)

Context: Ein leeres Feld `Protocol Version` soll Auto-Detect bedeuten (R-MCP2, Paul-Entscheid
2026-09-10: kein stiller Default). `McpServerConfig` normalisiert „kein Wert" auf `""` — das ist
Speicherform und durch `McpServerConfigTest.givenEmptyProtocolVersion_whenConstructed_thenStaysEmpty`
gepinnt. Diese Normalisierung wurde unverändert an `DefaultMcpClient.builder().protocolVersion(...)`
durchgereicht. Die Bibliothek behandelt `null` und `""` beim Handshake gleich, schreibt aber in
`applyMeta` den Body-Umschlag mit `protocolVersion != null ? protocolVersion : PROTOCOL_VERSION_MODERN`.
Mit `""` steht also in jedem Request nach der Sonde eine leere Revision, während der HTTP-Header die
moderne Version nennt. docs-mcp-server prüft beide gegeneinander und antwortete auf
`subscriptions/listen` und `tools/list` mit `400 / -32020` — der Server verband im Auto-Modus gar
nicht. Ein gesetzter Wert (`2025-11-25`) verband korrekt; `null` statt `""` ebenfalls.

Entschieden gegen zwei naheliegende Alternativen: ein server-spezifischer Sonderpfad oder eine
Retry-Heuristik in `McpService` (Symptombekämpfung, zwei Wahrheiten über die verhandelte Version),
und eine Leer-zu-null-Änderung in `McpServerConfig` (würde die gepinnte Speicherform und damit R-MCP2a
brechen).

Decision: An der einzigen Client-Grenze wird „kein Wert" zu `null` — `isBlank() ? null : wert`.
`McpServerConfig` bleibt bei `""`, gespeicherte Werte werden nicht migriert oder aliasiert
(„Empty means unset", „Clean break over migration"). Die Aushandlung selbst bleibt Sache der
Bibliothek: wir setzen selbst keine Header und bauen die Header-Body-Stimmigkeit nicht nach.

Consequences:

* Wer die Übersetzung „vereinfachend" auf `server.protocolVersion()` zurückbaut, bringt den 400 für
  strikte Server zurück. Die Cross-Check-Fixture in
  `McpServiceProtocolVersionWireTest` (Header-Revision gegen `params._meta`) hält genau das fest;
  ihre Negativkontrolle (Cross-Check aus ⇒ Test bleibt grün) beweist, dass sie die Leitung prüft.
* Die Invariante steht als Fachregel in `org.sterl.llmpeon.core/docs/mcp.md` R-MCP2; dieser ADR hält
  nur das WARUM der Übersetzung und die verworfenen Varianten.
* Der Bibliotheksbefund wäre ein Upstream-Report wert: `applyMeta` sollte die ausgehandelte Revision
  nehmen, nicht den konfigurierten Wert, wenn die Sonde bereits geantwortet hat.
