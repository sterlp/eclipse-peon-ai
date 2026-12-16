# Read Picture Tool Architektur

> **Status:** ✅   **Fachdoc:** [read-picture-tool.md](read-picture-tool.md)   **ADRs:** —
>
> **Technische Heimat:** core `org.sterl.llmpeon.shared` (`PictureFile`), `agent/model` (`HarnessInput`),
> `org.sterl.llmpeon.tool` (`AbstractTool`, `ToolService`, `DiskFileReadTool`),
> `ThreadSafeMemory`, `ChatMessageUtil`; plugin `EclipseWorkspaceReadFileTool`.

## Verantwortung & Abgrenzung

- **Zweck:** Ein Read-Tool lädt ein Bild und der Tool-Loop hängt es als eigene User-Message nach den
  Tool-Results der Runde an — gültig für jeden Provider (R-RP-1).
- **Besitzer der Memory-Sequenz:** `ToolService.executeLoop` — er schreibt die Runde atomar über
  `ThreadSafeMemory.addResult(response, results, followUps)`:
  `AI(tool calls) → Results… → [AiMessage("ok") → UserMessage(Bild)]*`. Tools schreiben **nie** selbst
  ins Memory; sie legen das Bild nur auf dem Request ab.
- **Transport Tool → Loop:** `ToolLoopRequest.appendAfterResults(UserMessage)` (generisch benannt),
  der Loop leert die Liste mit `drainAfterResults()` je Runde. Die Liste gehört dem Request — ein
  Sub-Agent-Loop (`toBuilder()`) bekommt eine eigene, teilt sie nie mit dem Parent.
- **Geteilte Lade-/Prüflogik:** `PictureFile.load(Path)` (Endung, 4-MB-Cap vor dem Lesen, Meldungen
  aus R-RP-2/3; Fehler = Exception → Text-Result durch den bestehenden Executor, keine Bild-Sequenz).
  Die Bild-User-Message baut **ein `HarnessInput` mit Bild über `toContents()`**
  ([R-TR-10](tagged-results.md), Paul 2026-11-12); das Zurücklesen des Pfads liegt am selben Ort — ein Ort
  für Bau und Parser.
- **Tools:** `AbstractTool.attachPicture(Path)` ist der eine Weg für beide Familien;
  `diskReadPicture` / `eclipseReadPicture` lösen nur den Pfad auf (wie ihr Read-Geschwister) und
  delegieren. Keine eigenen Tool-Klassen.
- **Compact/Schätzung:** `ChatMessageUtil` (einziger Renderer) ersetzt Bilder durch
  `[picture removed for compact: <Pfad>]` und zählt je Bild pauschal 4.800 Zeichen (R-RP-4).
- **Persistenz:** unverändert — der langchain4j-Codec serialisiert die Bild-User-Message (R-RP-5).
- **Verkleinern (R-RP-9, Design 2026-12-15):** `PictureFile.load` bleibt der **eine** Lade-Weg. Über 3 MB
  ruft er eine reine Funktion `PictureShrink` (Package `shared`, Bytes → JPEG-Bytes, ImageIO/AWT headless,
  kein Dateizugriff) und prüft deren Ergebnis gegen den 4-MB-Cap. Ein `null`/Fehler beim Dekodieren
  heißt „nicht verkleinerbar" → R-RP-2-Meldung. Die Datei auf der Platte wird nie geschrieben. Das
  `Picture`-Ergebnis trägt Mime, Base64, Bytes und die Originalgröße, damit das Tool-Result die
  Verkleinerung nennen kann.
- **Out-of-Scope:** Bild im Tool-Result (Provider-abhängig), Vision-Erkennung.

## Schnittstellen & Abhängigkeiten

| Richtung | Gegenüber | Wofür |
|---|---|---|
| nutzt | `ToolLoopRequest` | Bild für die laufende Runde ablegen |
| nutzt | `ThreadSafeMemory` | Runde inkl. Follow-ups atomar anhängen + persistieren |
| genutzt von | `DiskFileReadTool`, `EclipseWorkspaceReadFileTool` | `attachPicture(Path)` |
| genutzt von | Compact (`ContextTrimComponent` über `ChatMessageUtil`) | Platzhalter statt Bild |

## Diagramm

```mermaid
sequenceDiagram
    participant L as ToolService.executeLoop
    participant T as diskReadPicture / eclipseReadPicture
    participant P as PictureFile
    participant R as ToolLoopRequest
    participant M as ThreadSafeMemory
    L->>T: execute(tool call)
    T->>P: load(path)
    alt ungültig / zu groß / fehlt
        P-->>T: Exception
        T-->>L: Text-Result (Grund), kein Bild
    else ok
        P-->>T: Picture
        T->>R: appendAfterResults(UserMessage aus HarnessInput(Bild).toContents())
        T-->>L: "📷 <pfad> (<KB>) — picture follows…"
    end
    Note over L: alle Tool-Calls der Runde ausgeführt
    L->>R: drainAfterResults()
    L->>M: addResult(response, results, followUps)
    Note over M: AI(calls) → Results… → [AiMessage("ok") → UserMessage(Bild)]*
```

## Architektur-Check

- [x] Keine Komponenten-Zyklen (Tool → Request ← Loop → Memory)
- [x] Genau ein Pfad: Sequenz nur im Loop, Laden nur in `PictureFile`, Rendern nur in `ChatMessageUtil`
- [x] Tools ohne Memory-Zugriff; Plugin nur Pfad-Auflösung
- [x] Core-Logik ohne Eclipse testbar
- [ ] Fallstrick: kein Compact-Pfad darf rohe Bild-Messages behalten — Test über den echten
      Compact-Weg, danach 0 Bilder im Memory
- [ ] Fallstrick: die Bild-User-Message ist **keine** echte User-Eingabe — die Compact-Stufenkürzung
      („letzte echte User-Message voll", R-CIB) muss sie überspringen, sonst geht die echte Frage verloren
- [ ] Fallstrick: `compactSession` in derselben Runde wie ein Bild → Bild-Sequenz hängt nach dem
      Compact an (gewollt)
