# Web-Tools Architektur

> **Status:** ✅ (webSearch 2026-10-23, Nachtzyklus)   **Fachdoc:** [web-tools.md](web-tools.md)   **ADRs:** [0074](../../docs/adr/0074-websearch-eigener-ddg-client.md) (eigener DDG-Client statt Community-Modul)

## Verantwortung & Abgrenzung

- **Zweck:** HTTP-GET-Inhalte agentenfähig machen — `webFetchAsMarkdown` (kleine Ausschnitte in den
  Kontext, paginiert über Mini-Cache), `webGet` (Dateien auf Disk, Metadaten im Kontext) und
  `webSearch` (Web-Suche, Trefferliste in den Kontext).
- **In-Scope:** GET, Media-Type-Gate + Markdown-Konvertierung (Flexmark: nur text/html & *+xml,
  sonst raw — R-WEB-13, Δ 2026-10-24), LRU-Cache (16 URLs), Zeilenfenster,
  Guard-geprüfte Disk-Downloads, DuckDuckGo-Suche über das langchain4j `WebSearchEngine`-Interface.
- **Out-of-Scope:** Auth/Custom-Header, POST/PUT, Redirect-Politik über bestehendes Verhalten hinaus,
  beliebiges Pagination-Backend.
- **Keine Überschneidung mit:** Read-Tools (lesesen lokale Dateien — `webFetch` liest nur via HTTP),
  Shell-Tool (keine Pipes), DiskFileWriteTool (webGet ist kein generischer Write — nur URL→Datei).

## Klassen & Abhängigkeiten

| Klasse (core) | Rolle | isEditTool |
|---|---|---|
| `WebFetchTool` (bestehend) | fetch→Media-Type-Gate (HTML→Markdown \| raw, Label im FetchedPage)→Cache→Zeilenfenster; Cache als Instanz-Feld (LRU 16, Value = Text + Pfad-Label) | nein |
| `WebGetTool` (bestehend) | URL→Disk-Download; `QualifiedPathValidator.requireQualifiedDisk` + `validateWrite`; Return = Status/Größe/Pfad; **gated hinter `diskToolsEnabled`** (R-WEB-8) | **ja** (Sub-Agent-Filter greift) |
| `WebSearchTool` (R-WEB-10) | Query→Engine→Trefferliste (Titel/URL/Snippet, max 8, ehrliche Disclosure) in den Kontext; **besitzt den Such-Vorgang** — der Page-Inhalt bleibt draußen, Nachlesen via WebFetchTool. Wählt die Engine **je Aufruf** aus `request.getConfig()` (R-WEB-15): SearXNG-URL gesetzt ⇒ `SearxngWebSearchEngine`, leer ⇒ DuckDuckGo; kein Rückfall zwischen beiden | nein |
| `SearxngWebSearchEngine` (R-WEB-15) | `GET <url>/search?q=…&format=json` → `WebSearchResults`; nennt Ursachen ehrlich („SearXNG not reachable: <url>", HTTP-Status, bei 403 den `search.formats`-Hinweis) wie der DDG-Client | — |

| Richtung | Gegenüber | Wofür |
|---|---|---|
| nutzt | `java.net.http.HttpClient` | GET (bestehender Code in WebFetchTool) |
| nutzt | `QualifiedPathValidator`, `AbstractTool.validateWrite` | WebGet-Guards (R-WEB-5) |
| nutzt | `Flexmark` (bestehend) | HTML→Markdown |
| nutzt | eigener dünner DDG-HTTP-Client, implementiert das langchain4j `WebSearchEngine`-Interface | DuckDuckGo-Suche (R-WEB-10) — kein Community-Modul (ADR-0074: ehrliche Fehler/Leerergebnisse dort strukturell nicht abbildbar; jsoup 1.15.4 bereits vorhanden) |
| nutzt | `LlmConfig.searxngUrl` (eigenes Feld wie die Tool-Grenze; Plugin-Preference, Fabrik-Config-Seite) | Engine-Wahl je Aufruf (R-WEB-15) |
| genutzt von | `ToolService`/`SharedToolsComponent` | Registrierung (WebSearchTool an allen Agenten, R-WEB-11) |

## Architektur-Check
- [x] Keine Komponenten-Zyklen
- [x] Klare Verantwortung (Fetch vs. Download getrennt — „one behaviour, one implementation")
- [x] Enkapsulation: Cache lebt nur im `WebFetchTool`, keine globale Sichtbarkeit
- [x] Composable: beides sind normale `@Tool`-Klassen im core
