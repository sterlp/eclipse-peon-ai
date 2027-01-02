# MCP — Architektur der Verbindungen und des OAuth2-Logins

Technische Heimat: Core `org.sterl.llmpeon.mcp` (Verbindung) und `org.sterl.llmpeon.mcp.oauth` (Login),
Plugin `org.sterl.llmpeon.parts.config` (`McpConnectionService`, Preferences), Fabrik
`factory-backend` Package `mcp`. Fachlich: [mcp.md](mcp.md) R-MCP6, Fabrik R-MCS-5/6
(eigenes Repo `aifactory-parent`).

## Verantwortung

| Komponente | Besitzt | Nicht |
|---|---|---|
| `McpService` (Core) | **eine** Verbindungsgruppe; Fehler ⇒ ganze Gruppe zu (Vertrag bleibt) | Login, Isolation |
| `mcp.oauth` (Core, neu) | den Login-Ablauf: Erkennen (`OAuthProbe`), Discovery, Client-Registrierung, PKCE, Token holen und erneuern (`McpOAuthLogins`, `McpOAuthClient`), Rücksprung annehmen (`LoopbackReceiver`), Ablage hinter `McpTokenStore` | wo der Token liegt, wer gefragt wird |
| `McpConnectionService` (Plugin) | je Server **ein** `McpService` (Isolation), Zustand je Server, Login-Zustand im Speicher (Token, „schon gefragt"), Nutzerabsicht, Generation, Reset beim Speichern der Preferences, Fehlerbericht/Redaction | Protokoll-Details des Logins |
| `LoginPrompter` (Plugin) | die einmalige Aufforderung und den Login-Knopf (SWT) | Zustand |
| `McpConnections` / `McpLogins` (Fabrik) | dasselbe je Server; Token verschlüsselt im Config-Repo (`McpTokenStore` der Fabrik); Takt für Refresh | eigener OAuth-Code — er kommt aus dem Core |

Ein Pfad je Verantwortung: der OAuth-Ablauf existiert nur im Core; Fabrik und Plugin liefern Ablage, Takt und
UI. Jackson im Core ist Jackson 2; die öffentliche API des Pakets enthält keinen Jackson-Typ.

## Ablauf im Plugin

```mermaid
sequenceDiagram
  participant CS as McpConnectionService (Plugin)
  participant S as McpService je Server (Core)
  participant P as OAuthProbe (Core)
  participant UI as LoginPrompter (Plugin)
  participant L as McpOAuthLogins (Core)
  participant R as LoopbackReceiver (Core)
  participant AS as Login-Server

  CS->>S: connect() je Server
  S-->>CS: docs verbunden
  S-->>CS: arc1 wirft 401
  CS->>P: unauthorized? diagnose
  P-->>CS: OAuth2 login required
  CS->>UI: einmal fragen (falls arc1 noch nicht gefragt)
  UI->>L: Login gewählt
  L->>R: 127.0.0.1:<freier Port>
  L->>AS: Discovery, Registrierung, PKCE, Browser
  AS->>R: Rücksprung mit code
  L->>AS: Token
  L-->>CS: Token für arc1 (nur im Speicher)
  CS->>S: arc1 neu verbinden mit Bearer
```

## Toggle-, Save- und Fehlerpfad

- `AIChatView` bleibt für das Preference-Routing und die UI-Synchronisation zuständig; `PeonAiService`
  reicht nur den Problem-Callback durch. Der Verbindungsstatus steuert nicht den Toggle.
- `McpPreferenceView.performOk()` liefert das explizite Save-Signal an `McpConnectionService`.
- Connect, Login und Refresh tragen eine Generation. Veraltete Arbeit adoptiert nichts, meldet nichts
  und schreibt keine Preferences. Kurze Callbacks, Logs und Prompts werden unter `transitionLock` nur
  nach Generation-/Owner-Check emittiert; Empfänger blockieren nicht, machen keine Preference-I/O und
  rufen keine Methode, die `preferenceWriteLock` nimmt, synchron auf. UI-Callbacks verwenden `asyncExec`;
  Preference-Lesen und UI-Arbeit erfolgen erst im asynchronen Runnable. Service-eigene Preference-I/O läuft
  unter `preferenceWriteLock`, niemals unter `transitionLock`; Netz, HTTP und Service-/Job-Close laufen
  ausserhalb beider Locks. `preferenceWriteLock` serialisiert nur Service-eigene Transitionen und Writes;
  fremde Direktwriter werden nicht blockiert (Last-Writer-Wins, Listener-Abgleich).
- Connect-Fehler werden über den Eclipse-Job-Status geloggt, Login-Fehler über genau ein explizites
  bereinigtes Log. `onProblem` ist der gemeinsame Chat-Weg; Secrets werden vor allen Ausgaben entfernt.

## Entscheidungen

* Isolation über einen `McpService` je Server, nicht über einen zweiten Modus im `McpService` — so arbeitet die
  Fabrik schon (R-MCS-4), der Core-Vertrag bleibt.
* Rücksprung: zuerst ein freier Port; lehnt der Login-Server die Registrierung ab, derselbe feste Port wie die
  Fabrik (`33418`) — eine Konstante im Core.
* Der Loopback-Receiver kommt aus einer Fabrik des Login-Jobs (`McpLoginJob.Receivers`, Produktion
  `LoopbackReceiver::new`). Der feste Fallback-Port bleibt Produktentscheidung: im Test ist er die
  erbetene Nummer, nie eine Bindung.
* Refresh: `McpOAuthLogins.refreshDue()` im Core; den Takt gibt der Host (Plugin: Eclipse-`Job`, Fabrik:
  Scheduler). Ein neuer Token verbindet nur diesen Server neu.
* Reihenfolge: erst das Core-Paket (Fabrik unberührt), dann die Fabrik auf den Core umstellen (ihre drei
  OAuth-Klassen entfallen), dann das Plugin.
