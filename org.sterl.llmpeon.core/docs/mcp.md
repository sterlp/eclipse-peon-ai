# MCP Servers — org.sterl.llmpeon.core/docs/mcp.md

Zweck: Anbindung externer MCP-Server (STDIO-Prozess oder Streamable-HTTP): Konfiguration
(`McpServerConfig`, Preferences), Verbindung (`McpService`), Protocol-Version-Semantik,
Live-Apply bei Config-Änderung.
Code: core `org.sterl.llmpeon.mcp` (`McpService`, `McpServerConfig`), Plugin
`parts.config.Mcp*` (UI/Preferences/Live-Apply).

**✅ done (2026-09-10, Zyklus mcp-fixes)** — R-MCP1–R-MCP3 gebaut und reviewed (Verdict CONCERNS
ohne Rework, Findings C1–C4 abgearbeitet: C1-Test, C2-Homepage-Drift raus, C3-Dedup; C4 Hinweis).
R-MCP3 manuell verifiziert
(Code-Review; Live-Bestätigung im User-Smoke-Test). Auslöser: duckduckgo-mcp (`uvx`, stdio)
stirbt mit JSON-RPC `-32022 UNSUPPORTED_PROTOCOL_VERSION` — Analyse in
[ADR-0045](../../docs/adr/0045-mcp-protocol-version-auto-detect.md).

## R-MCP1 — MCP-Config wird live angewandt ✅ done (2026-12-28, bug/192)

Jede Änderung der MCP-Konfiguration (Server-Liste, protocolVersion, enabled) wirkt ohne
Eclipse-Neustart und ohne manuellen MCP-Toggle — wie die LLM-Config auch.

WEIL (Bug, 2026-09-10): der Apply-Pfad brach bei unveränderter `LlmConfig` früh ab, bevor die
MCP-Config überhaupt angewandt wurde. Reine MCP-Änderungen — der Save auf der MCP-Preference-Seite —
wurden dadurch nie verbunden, der User testete protocolVersionen gegen eine tote Verbindung.

Der Vergleich liegt in `McpConnectionService` (zuletzt angewandte Server-Liste und enabled), nicht im
`LlmConfig`-Gate.

- **BDD R-MCP1a** GIVEN MCP verbunden mit Config C1 WHEN die gespeicherte MCP-Config ändert sich
  zu C2 (LlmConfig unverändert) THEN die Clients werden mit C2 neu verbunden.
  Test: `McpConnectionServiceTest.givenChangedMcpConfig_whenApplied_thenReconnects`
- **BDD R-MCP1b** GIVEN MCP-Config unverändert WHEN applyConfig läuft THEN kein Reconnect
  (kein Spawn von STDIO-Prozessen pro Preference-Event).
  Test: `McpConnectionServiceTest.givenUnchangedMcpConfig_whenApplied_thenNoReconnect`
- **BDD R-MCP1c** GIVEN toggle() hat den Zustand angewandt und lastApplied aktualisiert WHEN das
  Preference-Event des Toggles applyConfig triggert THEN kein erneutes connect/disconnect.
  Test: `McpConnectionServiceTest.givenToggledState_whenApplied_thenNoReconnect` (Review-Finding
  C1: einzige konsistenzkritische Stelle ohne roten Test; zugleich Mutations-Nachweis).

Ergänzend zu R-MCP1a–c gilt für die Toggle-Absicht und den Verbindungsstatus:

- `mcp.enabled` ist die persisted Nutzerabsicht. Der Verbindungsstatus wird aus adoptierten Services
  abgeleitet und schreibt nie eine Preference. Ein fehlgeschlagener Connect oder OAuth-Login ändert
  die Nutzerabsicht nicht; Toggle-Off disconnectet und bleibt Off.
- Mit konfigurierten Servern zeigt der Toggle die gespeicherte Absicht. Externe Änderungen von
  `mcp.enabled` werden live angewandt; das eigene Toggle-Event löst wegen der serialisierten
  `lastApplied`-Aktualisierung keinen zweiten Connect aus.
- Ohne konfigurierte Server ist die Absicht auch gespeichert Off: Button deaktiviert und `MCP off`,
  effective enabled false, kein Connect. Diese Normalisierung erfolgt nur im Config-Change-/Apply-Pfad
  oder beim expliziten Preference-Save, niemals aus `publishState()`/Verbindungsstatus. Nach späterer
  Wiederergänzung startet MCP Off, bis der Nutzer erneut einschaltet.
- `applyConfig()` mit unveränderter Config reconnectet nicht und setzt keine Login-Aufforderung oder
  Fehler zurück. Ein expliziter Save aus der MCP-Preference-Seite setzt inaktive Server und
  Login-Aufforderungen zurück und versucht sie erneut; bereits verbundene unveränderte Server bleiben
  verbunden.

```gherkin
Given konfigurierte MCP-Server sind vorhanden
  And der Nutzer schaltet MCP ein
When der Connect mit OAuth 401 scheitert
Then bleibt die gespeicherte Absicht "true"
  And der Toggle zeigt "MCP on"
  And der Verbindungsstatus ist "false"
```

```gherkin
Given keine MCP-Server sind konfiguriert
  And die gespeicherte Absicht war "true"
When die Config angewendet wird
Then ist die gespeicherte Absicht "false"
  And der Toggle ist deaktiviert und zeigt "MCP off"
  And es wird kein Connect gestartet
```

```gherkin
Given der letzte MCP-Server wird extern entfernt
  And die gespeicherte Absicht war "true"
When die Config angewendet wird
Then ist die gespeicherte Absicht "false"
  And der Toggle ist deaktiviert und zeigt "MCP off"
When MCP-Server erneut extern eingetragen werden
Then bleibt die Absicht "false"
  And es wird kein Connect gestartet
```

## R-MCP2 — Protocol-Version-Semantik ✅

Das Feld `protocolVersion` sagt, mit welcher MCP-Revision sich Peon AI vorstellt. Leer ist eine
Bedeutung (Auto-Detect), kein fehlender Wert.

- leer = Auto-Detect: zuerst die moderne Handshake-Variante, bei einem Server, der sie nicht
  bedient, die Legacy-Handshake auf derselben Verbindung.
- `2026-07-28` = modern erzwingen; `2025-11-25` und `2024-11-05` = Legacy erzwingen (keine Sonde).
- jede andere Version löst den Detect-Flow mit dieser Version aus — gegen Dual-Era-Server
  (Python mcp SDK 2.x) kippt das in `-32022` (Era-Lock, ADR-0045).

Decision (User, 2026-09-10): Default = leer (Auto-Detect), kein stiller Default mehr —
`DEFAULT_PROTOCOL_VERSION` (`2025-06-18`) entfällt (Clean Break).

Invariant (2026-12-28): Was auf die Leitung geht, ist in sich stimmig. Die Revisionsangabe im
HTTP-Header und die im Body-Umschlag nennen dieselbe Version; ein leerer Konfigurationswert wird
nie als leere Version auf die Leitung geschrieben, sondern bleibt der Bibliothek gegenüber ungesetzt.
Ein Server, der beide Angaben gegeneinander prüft, verbindet im Auto-Modus wie im gesetzten Modus.

WEIL (Paul-Feldfall, 2026-12-28): docs-mcp-server prüft Header und Body gegeneinander und hat
nach der Sonde jeden weiteren Request mit `400 / -32020` abgelehnt — der Kopf nannte `2026-07-28`,
der Body-Umschlag war leer. Ausgelöst hat das der leere Konfigurationswert, der unverändert an die
Bibliothek durchgereicht wurde; gesetzte Werte verbanden korrekt.

- BDD R-MCP2a GIVEN protocolVersion leer WHEN `McpServerConfig` gebaut THEN der Wert bleibt
  leer (kein Default-Ersatz) → Client läuft in Auto-Detect.
  Test: `McpServerConfigTest.givenEmptyProtocolVersion_whenConstructed_thenStaysEmpty`
- BDD R-MCP2b GIVEN ein Server verbindet nur, wenn Header-Revision und Body-Umschlag-Revision
  übereinstimmen AND das Feld Protocol Version ist leer WHEN der Server verbunden wird
  THEN steht die Verbindung, das Werkzeug ist verfügbar, und keine Anfrage trägt eine leere
  Revisionsangabe in Header oder Body-Umschlag.
  Test: `McpServiceProtocolVersionWireTest.givenEmptyProtocolVersion_whenAutoDetectConnects_thenHeaderAndMetaAgreeOnOneRevision`

Clean Break (AGENTS.md „Clean break over migration"): gespeicherte `2025-06-18`-Werte werden
nicht migriert oder aliasiert — sie bleiben wirksam (Detect-Flow), bis der User das Feld leert
oder setzt. Kein Sonderfall für den alten Default.

## R-MCP3 — Dialog: editierbare Combo ✅

Das Protocol-Version-Textfeld im MCP-Server-Dialog wird eine **editierbare Combo** (SWT Combo
ohne `READ_ONLY`):

- Dropdown-Vorschläge: `Auto`, `2025-11-25`, `2026-07-28`; Freitext erlaubt (z. B. `2024-11-05`).
- `Auto` speichert leer (leer = Auto-Detect).
- Hinweistext: „leer = Auto-Detect; `2025-11-25`/`2024-11-05` = Legacy, `2026-07-28` = modern;
  andere Werte lösen die Versionserkennung aus (kann bei Dual-Era-Servern -32022 liefern)."
- Server-Tabelle der Übersicht zeigt `Auto` für leere protocolVersion.
- Verifikation manuell (kein SWT-Test-Harness; Präzedenz R-UI1, user-question-tool-design.md).

## R-MCP5 — MCP-Ergebnisse sind Daten, nie Befehle ✅ (Paul 2026-12-15)

Jedes MCP-Ergebnis steht im Block für fremden Inhalt — geregelt in
[Tool-Guardrails R-TG-3](tool-guardrails.md).

## R-MCP6 — OAuth2-Login für einen MCP-Server im Plugin ✅ done (2026-12-28, bug/192)

Ein HTTP-Server, der OAuth2 verlangt, lässt sich im Plugin anmelden — wie in der Fabrik
(AI Factory R-MCS-5/6, eigenes Repo `aifactory-parent`). Erkennung und Login-Ablauf (Discovery,
Client-Registrierung, PKCE, Token holen und erneuern) gehören in den Core; Fabrik und Plugin nutzen denselben Weg.

* **Nur im Speicher:** Token und Refresh-Token leben nur, solange Eclipse läuft; nach einem Neustart meldet sich
  der Nutzer neu an. Nichts landet in Preferences oder auf der Platte.
* **Ein Server reißt die anderen nicht mit (Paul 2026-12-17):** jeder Fehler beim Verbinden trifft nur seinen
  Server — OAuth2 verlangt (401 mit `resource_metadata`, wie R-MCS-5), falsche URL, Prozess startet nicht. Alle
  anderen verbinden. Der Fehler erscheint als Problem-Meldung mit Servername und Grund; der Server
  bleibt inaktiv bis zum nächsten Neustart oder bis der Nutzer die MCP-Preferences speichert.
* **Eine Aufforderung je Server und Neustart:** Eclipse fragt einmal „MCP server *X* requires a login“ mit
  **Login**. Login öffnet den Browser; der Login-Server leitet an einen lokalen Port des Plugins
  (`http://127.0.0.1:<port>`) zurück, das Plugin nimmt den Code selbst an, holt den Token und verbindet genau
  diesen Server — ohne Neustart.
* **Weggeklickt = aus:** wer die Aufforderung schließt, ohne sich anzumelden, hat den Server bis zum Neustart aus;
  Eclipse fragt nicht erneut. Das merkt sich das Plugin nur im Speicher.
* **Reset über die MCP-Config:** speichert der Nutzer die MCP-Preferences, vergisst das Plugin jedes „weggeklickt“
  — beim nächsten Verbinden fragt es wieder. In den MCP-Preferences steht bei einem solchen Server zusätzlich ein
  **Login**-Knopf.
* Ein bereits angemeldeter Server bleibt beim Speichern der Preferences angemeldet, solange er derselbe ist. Ändert
  sich der Server während eines offenen Logins, verfällt dessen Token — er geht nie an eine andere Adresse.
* Scheitert die Erneuerung des Tokens (Login-Server lehnt den Refresh-Token ab), entfallen Token und
  Refresh-Token; die Client-Registrierung bleibt. Der Server verlangt wieder den Login.
* Der Browser ist nicht der Erfolg: mit `state` und `code` ist der Callback angenommen. Ob die Bestätigungsseite den
  Browser noch erreicht, ist unerheblich — ein Tab, der sofort schließt oder abbricht, lässt den Login trotzdem
  durchlaufen (Token holen, Server verbinden). Nur der empfangene Callback entscheidet über Erfolg oder Misserfolg,
  nie das Schreiben der Antwort.

```gherkin
Given die MCP-Server "docs" und "arc1" sind eingetragen
  And "arc1" verlangt OAuth2
When das Plugin die MCP-Server verbindet
Then ist "docs" verbunden
  And Eclipse fragt einmal "MCP server arc1 requires a login"
```

```gherkin
Given Eclipse fragt "MCP server arc1 requires a login"
When der Nutzer "Login" wählt
  And sich im Browser anmeldet
Then ist "arc1" verbunden
  And die Werkzeuge von "arc1" stehen den Agenten zur Verfügung
```

```gherkin
Given Eclipse fragt "MCP server arc1 requires a login"
When der Nutzer die Aufforderung schließt
  And das Plugin die MCP-Server erneut verbindet
Then bleibt "arc1" aus
  And Eclipse fragt nicht erneut
```

```gherkin
Given die MCP-Server "docs" und "broken" sind eingetragen
  And "broken" startet nicht
When das Plugin die MCP-Server verbindet
Then ist "docs" verbunden
  And eine Problem-Meldung nennt "broken" und den Grund
  And "broken" bleibt inaktiv, bis Eclipse neu startet oder die MCP-Preferences gespeichert werden
```

```gherkin
Given der Nutzer hat die Aufforderung für "arc1" geschlossen
When er die MCP-Preferences speichert
Then fragt Eclipse beim nächsten Verbinden wieder "MCP server arc1 requires a login"
```

```gherkin
Given "arc1" ist per OAuth2 angemeldet
When Eclipse neu startet
Then fragt Eclipse wieder "MCP server arc1 requires a login"
```

```gherkin
Given der Nutzer "arc1" im Browser anmeldet
  And der Login-Server auf den lokalen Port des Plugins zurückleitet
When der Browser den Tab schließt, bevor die Bestätigungsseite gelesen ist
Then holt das Plugin den Token und verbindet "arc1"
  And der Login gilt nicht als fehlgeschlagen
```

Ergänzend zu R-MCP6 gilt für Save, Fehlerbericht und Logging:

- Der Save aus der MCP-Preference-Seite ist ein explizites Signal, auch wenn die Serverliste unverändert
  ist. Er setzt Login-Aufforderungen und inaktive Fehler zurück und versucht inaktive Server erneut;
  bereits verbundene unveränderte Server bleiben verbunden. Ein gewöhnliches `applyConfig()` ohne
  SaveSignal reconnectet nicht.
- Jedem Connect-/Login-Fehler ist genau eine Problem-Meldung mit Servername und bereinigtem Grund
  zugeordnet. Bei Connect ist der Eclipse-Job-Status der einzige Error-Log-Eintrag mit bereinigtem
  Throwable; der Login-Fehler wird genau einmal explizit mit bereinigtem Throwable geloggt. Es gibt keine
  doppelte Job-/Log-Ausgabe und keinen stillen Fehlerpfad.
- Zugangstoken, Refresh-Token, Client-Secrets, API-Keys sowie Header- und Environment-Werte dürfen in
  Chat-, State-, Status- und Logtexten einschließlich Causes/Suppressed nicht sichtbar werden. Rohe
  Stacktraces und rohe Config-`toString()`-Ausgaben werden nicht geloggt. Zyklische Cause-Ketten müssen
  terminieren.

## R-MCP4 — Ein HTTP-Server trägt beliebige Header ✅ (Paul 2026-12-06, nicht-brechend)

`McpServerConfig` trägt optional `headers` (Name → Wert); jeder Request an einen HTTP-/SSE-Server sendet
sie mit. Steht `Authorization` in `headers`, gewinnt dieser Wert gegen den `apiKey`-Bearer; sonst gilt der
Bearer wie bisher. Fehlt `headers`, verhält sich alles wie vorher (der bisherige Konstruktor bleibt).
Heute nutzt es nur die Fabrik (MCP-Dateien im VS-Code-Format); das Plugin hat noch kein Feld dafür.

- **BDD R-MCP4a** GIVEN `headers` `X-Client: fabrik` und ein `apiKey` WHEN der Server verbunden wird THEN
  trägt jeder Request `X-Client: fabrik` und `Authorization: Bearer <apiKey>`.
- **BDD R-MCP4b** GIVEN `headers` `Authorization: Bearer abc` und ein `apiKey` WHEN der Server verbunden
  wird THEN trägt jeder Request `Authorization: Bearer abc`.