# Open Points

Status je Punkt: ❓ offen · ⏳ selbst entschieden (Rückversicherung mit User steht aus) · 🔒 geklärt.
Geklärte Punkte ohne eigenes Feature-Doc: [resolved-points.md](resolved-points.md).

## 2027-01-02 — Memory-Key: was er abdecken muss, was nicht (Jon, #199)

- ⏳ **Am Cap trägt der Key zusätzlich den ersten Eintrag** (Jon 02.01., Rückversicherung steht aus):
  `memoryAdd` entfernt bei `MAX_ENTRIES` den ältesten Eintrag und hängt einen neuen an — die Anzahl
  bleibt gleich, alle Nummern rutschen trotzdem um eins. Ein reiner Zahlen-Key wäre in genau dem Fall
  stumm, in dem der Agent mit einer verrutschten Nummer schreibt. Herleitung: R1 in
  [context-architecture.md](../org.sterl.llmpeon.core/docs/context-architecture.md), Entscheidung:
  [ADR-0090](adr/0090-memory-block-zaehlt-nur-die-menge.md). Anders entschieden ⇒ Key nur
  `workspace-memory#` + Anzahl, und der Cap-Fall wird bewusst in Kauf genommen — dann gehört das
  stille Löschen am Cap selbst auf den Prüfstand (O-MEM-1).
- ⏳ **#199 gilt nur für das Plugin-Werkzeug, `memory-tool.md` R-MEM-4 bleibt unangetastet**
  (Jon 02.01.): R-MEM-4 gehört dem Core-Gedächtnis und verlangt die Re-Injektion bei jeder Abweichung —
  UC-MEM-3 beweist genau das und wäre mit einer reinen Mengenregel nicht erfüllbar. Wer R-MEM-4 auf das
  Plugin ziehen will (O-MEM-1), macht ADR-0090 rückgängig und braucht eine Antwort auf die Blockgröße.

## 2027-01-02 — CI-Lauf 928 rot auf dem festen Loopback-Port (Jon)

- 🔒 **Der Test hängt nicht mehr an der Hafenbelegung des Laufers** (Paul 02.01: „im Test ein fester
  Port wäre falsch, nächsten freien Port nehmen und nutzen"). Der Login-Job bezieht seinen Receiver aus
  einer Fabrik (`McpLoginJob.Receivers`, Produktion `LoopbackReceiver::new`): der Test bindet Port 0 und
  beweist die erbetene Nummer, nie eine Bindung. Steht bei den Entscheidungen in `mcp-architektur.md`.
  Ausgelöst hat es `build and deploy` auf main — erster Versuch rot auf genau den beiden
  Fallback-Tests (`Bind Address already in use`), zweiter grün. Grund ist die Portbereichs-Differenz:
  33418 liegt im Linux-Bereich für flüchtige Ports (ab 32768), auf macOS beginnt der erst bei 49152,
  darum ist der Fall lokal nie reproduzierbar. Ein grüner Retry beweist nichts.
- ❓ **Reichweite des festen Fallback-Ports im Produkt** — offen, Frage und Vorschlag stehen im Punkt
  „Zwei Fragen zum Loopback-Login" (2026-12-18) weiter unten; die Naht ändert daran nichts.

## 2027-01-01 — Smoke an den Lösch-Werkzeugen: was die Regeln jetzt sagen (Jon)

- ⏳ „Projekt ist die Basis" — von Jon so aufgeschrieben, dass es die `eclipse*`-Familie meint: deren
  Resolver probiert Scope-Projekt → Workspace-Baum → jedes offene Projekt (auch unter `src/`) →
  Disk-Lokation, Regel R-WN-6. Die `disk*`-Familie hat kein Projektwissen, ihre Basis ist der
  Workspace-Root, beim Scaffold-Agenten der eingestellte Konfigurationsordner
  ([disk-file-write-tool.md](../org.sterl.llmpeon.core/docs/disk-file-write-tool.md)). Pauls Satz galt
  dem Eclipse-Weg; die Disk-Fassung ist Jons Formulierung — bitte gegenlesen.
- ⏳ Ablage der Erfolgswort-Konstante: Jon setzt sie auf `AbstractTool` (Core), weil beide Familien von
  ihr erben. Gemessen: langchain4j antwortet auf eine `void`-`@Tool`-Methode mit dem Wort `Success`
  (`DefaultToolExecutor`, auch `null` wird zu Text). Anderer Ort?
- ❓ `eclipseDeleteResource("/projekt")` löscht ein offenes Projekt samt Inhalt auf Disk. Die
  Disk-Untergrenze R-SH-4 greift hier nicht, weil dieser Familie kein Arbeitsordner gehört. Bewusst
  nicht entschieden und im Smoke nicht geprüft (destruktiv). Wer die Workspace-Untergrenze will,
  entscheidet, ob „Projekt-Root" und „Workspace-Root" als Wurzel gelten.
- ❓ Die `src/`-Magic im Resolver bleibt, wie sie ist (⏳ in
  [workspace-nesting.md](../org.sterl.llmpeon/docs/workspace-nesting.md), nötig wäre ein Inventar der
  Abhängigen). Neu ist nur, dass eine abweichende Auflösung auch bei Schreibaktionen sichtbar werden
  muss (R-WN-6) — die Magic bleibt tragbar, solange sie das tut.
- ⏳ Zwei Review-Befunde hat Jon bewusst nicht nachgearbeitet: die Reihenfolge „Untergrenze vor dem
  Existenztest" bleibt ungetestet, weil eine Verschiebung hinter den Test dasselbe Verhalten ergibt
  (der Test „nichts ist gelöscht" deckt den einzigen schädlichen Fall), und kein Familienmitglied der
  Schreib-Werkzeuge bekommt einen eigenen R-WN-6-Test, weil einer als Pin auf `eclipseReplaceLines`
  dieselbe Regel belegt. Rückversicherung steht aus.
- ⏳ `homepage/**` zeigt diese Änderung nicht: das Erfolgswort und `resolved via` sind Modell-Antworten,
  kein Benutzertext; die Homepage beschreibt die Oberfläche. Jon entschieden, Grenze hier notiert.

## 2026-12-31 — Kopf-Grau: Ursache benannt, Scope auf ein Control begrenzt (Jon)

- 🔒 Ursache des Kopf-Graus: ein `Label` malt auf cocoa seinen Hintergrund nie — ob die Farbe aus CSS
  oder vom Widget kommt, ist gleich, sie wird gehalten, nicht gemalt (upstream führt `setBackground`
  als Hint, die Tickets sind offen). Die Zeile, die das vorher richtete, fiel im August mit
  `47dde5d7` (#118) — dort ersetzte die CSS-Klasse die explizite Widget-Farbe. Sichtbar wurde der
  Fehler mit den Tabs, weil deren eigene Composites die Vererbungskette bis zum Part abschneiden.
  `INHERIT_FORCE` (30.12.) konnte deshalb nichts richten. Regel:
  [chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) R-TABS-13; tote Wege mit ihren Upstream-
  Tickets stehen in skill `swt-surface-components`.
- 🔒 Gelöst für den ganzen Kopf, nicht nur für das Icon: `SurfaceLabel` malt Fläche und Text selbst,
  Verbraucher sind Token-Anzeige, Roster-Namen und Divider; die `Label.…`-Regel ist aus beiden Sheets
  raus, `color:` steht jetzt genau einmal pro Sheet. Smoke hell und dunkel angenommen (Paul 31.12.).
  Nebenbefund von Paul: die Schrift war in der nativen Label-Zelle kleiner und ist jetzt der
  Workbench-Font — passend.
- ❓ Verwaiste Use-Case-IDs im Test: `UC-WP-154` (`SharedHttpClientModelsTest`,
  `AiModelParserFailureTest`), `UC-WP-173` (`ThreadSafeMemoryTest`), `UC-MCS-2`
  (`McpServiceClosedTest`), `UC-TG-4b` (`EclipseGrepToolTest`) — der Linter findet zu keiner der vier
  eine UC-Überschrift in den Docs. Zu klären im nächsten Zyklus, der diese Dateien anfasst: ID
  berichtigen oder Marker löschen. Nicht dieses Slices, kein Bau jetzt.
- ❓ `compactSession` und die 100-Zeichen-Grenze — Paul 31.12., noch ungeprüft, nur notiert: im Log
  läuft ein Handover-Auftrag mit einem kurzen `diskEditFile`-Fragment direkt vor der Zeile
  „🗜 Jon compacted: 210 → 1 messages" durch. Paul dazu wörtlich: „das sind mehr als 100 zeichen,
  deswegen ist das sauber durchgelaufen und du hattest kein compact". Zu klären: erklärt
  `AgentCompaction.HANDOVER_MIN_CHARS` diese Beobachtung, oder kam die Meldung aus einem anderen
  Grund — vor jeder Entscheidung zu #198 Option (2).


## 2026-12-30 (nachmittags) — Pauls Smoke bestanden, aber PR-CI rot: kein WebKit auf dem Runner (Jon)

Pauls zweiter Smoke auf `fix/chat-tabs-agent-memory-restore` ist bestanden — bis auf den
Projektpunkt oben. Der PR-Lauf gegen main (PR #200, Job `build`) ist trotzdem rot, und zwar aus
einem Grund, der kein Produktdefekt unseres Slices ist:

- 🔒 B ist gebaut (Paul 2026-12-30, Commit `1057ddf0`): `SwtUi.assumeBrowserEngineAvailable()` prüft
  genau einmal pro JVM per `new Browser(...)` und lässt die Tests überspringen, die ein echtes
  Chat-Panel bauen, wenn die Engine fehlt; lokal laufen alle weiter. Der Skip-Pfad ist mit simulierter
  Engine-Meldung bewiesen (19 Überspringungen, exakt die Panel-Tests), der Beweis auf dem Runner bringt
  der PR-Lauf. Damit ist 2.21.1 nicht mehr blockiert. Was bleibt, ist die Frage hinter A:

## 2026-12-30 (spät) — Was testen wir eigentlich mit dem Browser? (Pauls Einwand, Jon)

- 🔒 A („WebKitGTK in den Runner") ist nicht gebaut und nach Pauls Einwand auch nicht empfohlen.
  Was diese Tests mit dem Browser tun: nichts. Sie behaupten Tab-, Pin-, MCP-Melde- und
  Modelllisten-Verhalten; der Browser entsteht nur, weil `ChatSessionPanel` im Konstruktor das
  Chat-Widget baut und dieses zwingend einen Browser erzeugt. Kein Test liest Browser-Zustand, und der
  MCP-Problem-Test ersetzt das Chat-Widget durch eine aufzeichnende Subklasse, die trotzdem einen
  Browser erzeugt. WEIL A damit nur die Umgebung bereitstellt, damit ein Nebeneffekt konstruierbar
  ist, statt Verhalten zu beweisen, lohnt der Preis nicht (Runner-Paket, Build-Zeit, GTK-Version als
  Testabhängigkeit).
- ⏳ Jons Rat für die Folgezyklen, beide noch nicht gebaut, Reihenfolge gehört Paul:
  1. Seam statt Umgebung: das Chat-Widget hinter die Schnittstelle, die `ChatSessionPanel` wirklich
     nutzt (elf Methoden: appendMessage, showDiff, clear, hideLiveStatus, onStreamingChunk,
     updateLiveResponse, updateLiveResponseInUIThread, scrollToBottom, setScrollLocked,
     setShowRealtimeAiResponse, LayoutData). Tests bauen dann einen Fake — kein Browser, kein Skip,
     keine Runner-Abhängigkeit.
  2. Die fachliche Lücke im Schatten von A: was tut das Produkt, wenn gar keine Browser-Engine da
     ist? Heute scheitert die Erzeugung der Chat-View mit `No more handles`. Eine Regel „fehlende
     Engine → lesbare Meldung anstelle einer kaputten View" hilft Linux-Nutzern tatsächlich; WebKit
     in unserem Runner hilft ihnen nicht.
- ❓ [pipeline.md](pipeline.md) R-PI5/R-PI6: Der UI-Harness läuft weiter in CI, aber die
  browser-backed Tests überspringen dort jetzt mit benanntem Grund. Vorschlag: R-PI5 bleibt, plus ein
  Satz, dass für diese Widgets bewusst kein GTK-Beweis behauptet wird — sonst liest der nächste Agent
  „GUI ist in CI bewiesen" und traut dem Skip nicht.

## 2026-12-30 — Pauls zweiter Smoke auf dem Tab-Branch: drei Punkte aufgenommen, nicht gebaut (Jon)

Paul entscheidet: aufnehmen, in diesem Zyklus nicht mehr bauen. Der erste Punkt ist kein Defekt im Code,
sondern eine offene SOLL-Frage und steht deshalb im Feature-Doc
([chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) Open „Does a tab own its project?").

- 🐞 **Projektwahl und Pin wirken pro Fenster, nicht pro Tab.** Symptom: nach dem Tab-Wechsel zeigt die
  Statuszeile das Projekt des anderen Tabs, und ein in Tab 1 gepinptes Projekt lässt sich in Tab 2 nicht
  mehr wechseln. Gemessene Ursache, keine Vermutung: `UserContext` hält genau ein `currentProject` und
  genau ein `projectPinned` (`UserContext.java:23-24`), und der Host gibt allen Tabs dasselbe Objekt
  (`ChatWindowServices.context()`); `ChatSessionPanel.updateSelectedProject():368` überspringt das Setzen,
  solange die geteilte Flag „gepinnt" meldet, und beim reinen Tab-Wechsel läuft gar kein Neubinden. Das
  ist R-TABS-2 („Project, selection and open editor belong to the window") — gebaut wie beschlossen.
  „Fixen" hieße hier: das SOLL ändern, nicht die Zeile.
- 🔒 **Graue Fläche an den Kopf-Labels — Ursache gefunden, eine Änderung gebaut, Pauls Blick steht
  aus** (Paul 30.12. abends: „das Grau ist noch da"). Nach seiner Frage, was Scroll-Lock und Tool-Button
  vom Codegraph-Icon unterscheidet: jene sind `Button`s, dieser und der Token-Text sowie die
  Roster-Labels sind `Label`s. Beide tragen die Kopf-CSS-Klasse, beide Themes malen eine Fläche für
  sie — gemalt wird sie nur bei den Buttons, ein `Label` behält den Plattform-Grund, solange seine
  Composite nicht vererbt. Der Weg über die Klasse (`WidgetCss.applyCssClass`) war für Labels ein
  toter Weg, und der Test, der „die Klasse ist gesetzt" pinnte, blieb grün, während der Kopf grau
  blieb. Gebaut (Commit `95f2c27d`): `SWT.INHERIT_FORCE` an den drei Kopf-Composites
  (`HeaderBarWidget`, `TokenHeaderWidget`, `AiAgentStatusWidget`) — die Labels erben die Fläche, es
  wird keiner gemalt (Paul: der Codegraph ist kein Button). Der Oberflächen-Klassen-Test ist
  gelöscht, die Icon-Paar-Hälfte bleibt als `IconThemePairTest`. Kein Messlauf, kein neuer Test —
  Optik prüft Paul direkt (30.12.), damit ist auch `peon-plan/token-header-background.md` überholt;
  die frühere Lesart „5-px-Rand um den Kopf" und „Label-Grund gegen Kopf messen" erübrigen sich.
  owner: Paul (Blick), Jon (Flip R-TABS-13 🚧 → ✅ nach seinem Ok).

## 2026-12-29 — Nach Pauls Smoke-Test der Chat-Tabs (Jon)

Fachliche Punkte des Features stehen in seinem Doc
([chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) Open: MCP-Verdopplung, leerer Tab und
Restore, Ctrl+T/W, Mikrofon, TurnClaim). Arbeitsliste mit Nahtstellen:
`peon-plan/chat-tabs-smoke-defects.md`. Hier nur, was das Feature-Doc nicht trägt:

- ⏳ **main bleibt compile-rot, bis der Tab-Zyklus landet** (Fund 29.12., belegt in
  `AIChatView.openAgentMemoryDialog()` auf `a561e06c`: liest `parent` und `aiService`, beide Felder
  existieren auf main nicht). Paul entscheidet 29.12.: **fix forward** auf
  `fix/chat-tabs-agent-memory-restore`, kein Revert des Merges — die Reparatur ist dort schon
  enthalten. main ist nicht getaggt (`2.21.0` sitzt auf `8b307b1f` = ohne Tabs), Nutzer sind nicht
  betroffen. Andere Lesart wäre ein Revert auf main und ein Neuaufbau von einem Wip-Branch aus.
- ⏳ **R-TABS-4 zurück auf 🚧** (Jon 29.12.): View-Teardown wirft `Widget is disposed` beim
  Fenster-Schließen (`ChatTabbedPane.dispose():244`). Die Regel war ✅, das Verhalten ist es nicht —
  Status folgt dem Verhalten, nicht dem Commit.
- 🔒 **N Codegraph-Verbindungen pro Fenster — entschieden und gebaut** (Paul 29.12.: „eine
  Codegraph-Verbindung pro Fenster und Verzeichnis"): Besitzer ist das Fenster
  ([shared-connections.md](../org.sterl.llmpeon/docs/tabs/shared-connections.md) R-SC-1, gebaut
  30.12.). Der geteilte MCP-Satz bleibt das geparkte Stück (R-SC-2 = core R-LANE-4).
- ⏳ **Statuszeile zeichnet jetzt bei jeder Auswahl neu** (Jon 29.12., Folge von R-TABS-11):
  `ChatSessionPanel` kann nicht wissen, ob sich für *dieses* Panel etwas geändert hat, weil die Werte
  im geteilten Kontext liegen. Label-Texte setzen ist billig; observed werden muss es in Pauls Smoke
  (Tippen/Auswahl darf nicht flackern oder spürbar langsamer werden).
- ⏳ **Der Teardown-Guard ist gegen ein stilles `catch` nicht messbar** (Jon 30.12., Nacharbeit N1 nach
  dem Review): `ChatTabbedPane.dispose()` schützt über `isDisposed()`, die Regel verwirft `try/catch`
  ausdrücklich. Der befürchtete Defekt ist nicht herstellbar — eine Exception aus einem
  `DisposeListener` läuft in den Display-Handler des WindowBuilders und berührt unseren Frame nie, ein
  `catch` an der Stelle firet also gar nicht (gemessen: alle Tests bleiben grün). Der neue Test hält
  deshalb die Sichtbarkeit im Error-Log (rot bei absorbierendem Display-Handler, rot wenn lebende Items
  gar nicht mehr angefasst werden), nicht die Abwesenheit eines `catch`; die Regel selbst hält die
  Codestelle. owner: Jon.
- ⏳ **Drei MCP-Meldungstexte baut `McpConnectionServiceTest:1787-1800` weiter selbst** (Jon 30.12.):
  seit N1 liegt die Form zentral in `McpConnectionService.problemMessage(...)` und die Fenster-Meldung
  testet dagegen; diese drei Helfer bleiben eine zweite Quelle derselben Wortung — gleiche Drift-Klasse,
  in diesem Zyklus bewusst nicht angefasst. Wer die Datei als Nächstes anfasst, zieht sie nach.
  owner: Jon.
- ❓ **Statuszeile schreibt `Text lines :1-1`** (gemessen 30.12., nicht angefasst):
  `UserContext.getSelectedFile():80-82` hängt den Doppelpunkt an das Literal `"Text lines "`, in der
  Statuszeile steht deshalb `Text lines :1-1`. Reiner Wortlaut, kein Verhalten; der Test von N1 hält die
  gemessene Wahrheit, ein Fix wäre eine Zeile im Produzenten. owner: Paul.
- 🔒 **Titelformat `#<n> <label>`** (Paul 29.12.: „wenn rename sauber geht passt es für mich so wie es
  ist") — Bedingung als UC-TABS-13 in [chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md):
  Dialog mit dem Label vorbefüllt, führende `#<n>` dieser Lane wird vor dem Speichern entfernt.
  Gebaut in Ink 3, Rename entfernt nur das **eigene** Präfix (`#22 lane` bleibt erhalten).
- 🔒 **MCP: Meldung entkoppeln, geteilten Stack später** (Paul 29.12., Option A; Details und
  Workaround-Kennzeichnung in seinem Doc R-TABS-12). R-LANE-4 bleibt ❌.

## 2026-12-29 — Nach dem Merge von PR #195 (Chat-Tabs) (Jon)

Fachliche offene Punkte des Features selbst stehen in seinem Doc:
[chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) (Keys, geteilte MCP-Verbindungen, Mikrofon,
TurnClaim gegen R-ST1). Hier nur, was kein eigenes Doc hat:

- ⏳ **R-AMD-1 und R-AMD-2 auf ✅ gezogen** (Jon 29.12.): der Tag `2.21.0` sitzt auf `8b307b1f`, beide
  Regeln sind gebaut, ihre BDD-Tests grün (UC-AMD-1, UC-AMD-2) — der Tag gilt als Pauls Abnahme.
  Andere Lesart: zurück auf 🚧 bis er die Textknopf-Version in seiner laufenden Workbench gesehen hat.
- ⏳ **CHANGELOG-Abschnitt `2.21.1` ist eine Setzung von Jon** (29.12.): die Überschriften folgen den
  p2-Tags, die Nummer ist Pauls Hand. Inhalt: Multi chat tabs (Added) + geteilter Agent-Memory-Store
  (Fixed).
- ❓ **Geteiltes Werkzeug, geteiltes Stadium** (Fund aus Inkrement 2, ADR-0087): der Agent-Memory-Store
  ist jetzt einmal pro Fenster und hängt in jedem Tab-`ToolService`. `AbstractTool` hält `monitor` und
  `request` pro Instanz (`core/.../tool/tools/AbstractTool.java:14,61-64`), also kann die
  „Stored: …"-Zeile eines Tabs im Turn eines anderen landen, wenn zwei Tabs gleichzeitig Tool-Runden
  fahren. Dieselbe Klasse von Problem ist für die disk-Tools schon notiert (Night-Cycle 4, 2026-10-15).
  Richtiger Ort: O-MEM-1 (Core-`MemoryStore`) plus Request-/Monitor-Reichweite im Werkzeug — nicht im
  Tab-Zyklus zu entscheiden.
- ⏳ **Ein Log-Fänger für Tests wird wieder auftauchen müssen** (29.12.): der in diesem Zyklus gebaute
  `PlatformLogWatch` wurde mit der Registry-Route wieder entfernt, die ihn brauchte (ADR-0087). Wenn
  `McpConnectionServiceTest` auf eine gemeinsame Seam umzieht (Severity UND Meldungsfamilie), führt sie
  jemand Neues ein — dann mit Emittierer-Vorspann, damit ein Störer einen Namen hat.
- ❓ **Fremd-PR ohne unsere Doc- und Testform** (Wiederfall von PR #186, jetzt zum zweiten Mal):
  PR #195 kam mit eigenem Doc-Präfix `_sh-`, mit `<!-- sh: -->`-Markern im Code, mit ✅ in der
  index-Zeile und mit Testzahlen im Doc. Von Jon in diesem Zyklus aufgeräumt. Offene Regel für uns:
  gehört in `AGENTS.md` (oder die PR-Vorlage), dass ein beigesteuerter PR Docs nur **vorschlägt**
  (🚧) und keine Marker, Zahlen oder Provenienz im Code hinterlässt?

## 2026-12-29 — Agent Memory: Funde aus Pauls Smoke-Test (Jon)

- ⏳ **Forget schreibt keine Chat-Zeile** (Jon 29.12., Regel R-AMD-1): der Dialog erhält beim Öffnen
  nur `read` und `forget(slot)` und ruft nie eine `@Tool`-Methode. `memoryRemove` emittiert in den
  Monitor des Tool-Rounds, der ihn zuletzt gesetzt hat — ein Dialog hat keinen Round und würde die
  Zeile in einen fremden oder längst beendeten Turn schreiben. Anders entschieden hieße: ein eigener
  View-seitiger Emit-Pfad mit eigener Regel.
- ⏳ **Fokus-Assertion entfällt, Produktionspfad bleibt** (Jon 29.12.): SWT-Fokus ist im PDE-Harness
  nicht beweisbar — im seriellen Vollauf braucht cocoa deutlich mehr `readAndDispatch()`-Pässe, als der
  bisherige Pump-Rahmen zulässt, und `display.getFocusControl()` ist kein Zeuge. Fokus beim Öffnen gilt
  nach Pauls Smoke-Test: Assertion raus, `asyncExec` in `AgentMemoryDialog.focusTableInitially` bleibt
  ([ADR-0080](adr/0080-chat-model-select-vs-settings-modal.md); Pump-Grenze im Skill `peon-swt-measure-probe`).
- ⏳ **Nutzerdoku-Obergrenze 200 plus Überlauf-Satz** (Jon 29.12.): `homepage/src/peon-memory.md`
  nannte 500, die Ablage grenzt bei 200 (`WorkspaceMemoryTool.MAX_ENTRIES`); der Satz „when full, the
  oldest guideline is automatically removed" bleibt stehen, weil er das gebaute Verhalten beschreibt —
  die Abweichung von R-MEM-1 (ablehnen statt still entfernen) ist O-MEM-1, nicht die Doku.
- ⏳ **Speicherfehler beim Vergessen** (Jon 29.12., neue Zeile in R-AMD-1): fehlgeschlagener Write
  vergisst nichts, Liste bleibt, Dialog bleibt offen, ein Log-Eintrag — begründet über R-AMD-2
  (kein Unhandled-Event-Loop-Exception). Eigentlich naheliegend; falls du eine Rückmeldung im Dialog
  willst (statt nur Log), kommt sie als neue Regel dazu.
- 🔒 **Dialog durch den Eclipse-JSON-Editor ersetzen** — verworfen, siehe
  [resolved-points.md](resolved-points.md): Workspace Memory ist keine Datei, die wir besitzen.

## 2026-12-28 — Platform-Log in Tests: offene Flanken (Jon)

Zählung und Seam sind gebaut und entschieden → [ADR-0085](adr/0085-platform-log-in-tests-zaehlt-nur-mit-zuordnung.md).
- ❓ Störer benannt, Quelle nicht abgestellt: der Eintrag `sev=2`
  `A retriable exception occurred. Remaining retries: 1 of 2` stammt aus langchain4j
  `RetryUtils.java:226/292` (slf4j) und landet über unsere eigene slf4j→ILog-Bridge
  `EclipseSlf4jLogger.java:70` im Platform-Log. Welcher Test einen retriable AI-Call über die Testgrenze
  offen laufen lässt, ist unklar — Plans Inkrement 2 (Messung, nicht freigegeben), Skip-Liste seit
  `ffd3c7f3` scharf genug, um ihn zu nennen.
- ❓ Zwei Nebenbefunde am Turn-Kontext, nicht gebaut: `UserMessageBuilder.java:27` baut den
  Projekt-Kontext vor der Dedup-Prüfung (`:31`), also auch dann, wenn er nicht injiziert wird; und
  `StandingOrdersBuilderTest.java:117-119` lässt einen pom.xml-Editor offen. Beides harmlos — die vielen
  pom.xml-Zugriffe im Testlauf sind nur `IContainer.findMember`-Lookups der Kontextzeile
  (`EclipseUtil.java:520`), es wird nie ein pom.xml-Inhalt gelesen und kein Editor dafür geöffnet.


## 2026-12-28 — MCP-Zyklus bug/192 (Jon)

- ⏳ **Zwei Nachweise für R-MCP6 nur im Produktionspfad:** kein Test, dass ein exception-fehlgeschlagener
  Login nichts persistiert (`runLogin` ruft keinen Preference-Writer), und kein Test, der ein
  `toString()` mit Secret setzt und dessen Abwesenheit im Logtext assertet. R-MCP6 ist trotzdem ✅.
  Andere Bewertung ⇒ je ein Test.
- ❓ **Zwei Docs über der Längenwarnung:** `docs-linter.md` (1129 Zeilen) und `po-agent-jon.md` (1007)
  melden `ZU_LANG`. Splitzen oder lassen?
- ⏳ **`Test run: null` im Test-Werkzeug:** der AI-Review zu PR #194 meldet, dass
  `TestObserver.getSessionName()` vor dem ersten `sessionStarted` null liefert und
  `formatResults` / `timeoutReport` dann „Test run: null" drucken. Pauls Test-Werkzeug-Bereich
  (Abrede: von Jon nur gelesen), deshalb nicht angefasst. Naheliegender Fix: die Referenz mit
  `launchName` initialisieren oder beim Ausgeben dorthin zurückfallen.
- ❓ **Abhängigkeitsmodell (Paul, 2026-12-28):** alle Jar-Abhängigkeiten des Core, die nicht ins
  Plugin gehen, bereits im Maven-Build ausschließen statt später die `NoClassDefFoundError` im
  Plugin zu sehen — und danach der Sprung auf langchain4j. Jons Empfehlung: nicht ausschließen,
  sondern ein Gate über die Closure (Core-Laufzeit-Closure gegen `org.sterl.llmpeon/lib`,
  `Bundle-ClassPath` und `bin.includes`, Allowlist für nachweislich unkritische Annotation-Jars) —
  es sieht beide Richtungen und ist die Voraussetzung für jeden Bump. Der Bump als eigener Zyklus
  inklusive MCP-Nachlauf (ADR-0084 ist Bibliotheksverhalten). Messung und Begründung (Arbeitsdatei,
  untracked): `peon-plan/dependency-gate-analysis.md`, dort auch die offene Frage 1.25.0 oder
  aktuelle Linie.
  Paul entscheidet, dann wird daraus ein Feature-Doc mit Regel und BDD.


## Aus memory.md übernommen (Jon, 2026-12-28) — weiterhin unbestätigt

- ❓ Plan-Datei: Schreibrollen und Sektionskonvention — wer schreibt welchen Abschnitt.
- ❓ Core: externer Compact bei fehlgeschlagenem CAS, `takeAllMessages`, `drainQueue`.
- ❓ Prompts: Kürzung nur mit Messung; Rollen und Vertauscher in [system-prompts.md](system-prompts.md).
- ❓ Built-in-Agent-Bodies und AGENT.md-Override.
- ❓ Repo-Tags `push` und `dev-challenge-MockLlmServer`.

## 2026-12-24 — Lanes: Hinweis bei zwei Lanes auf einem Projekt (Paul)

- ❓ **Eigenes Feature nach den [Lanes](../org.sterl.llmpeon.core/docs/lanes.md):** startet ein Turn, während eine
  andere Lane auf demselben Projekt arbeitet, zeigt der Tab „#2 arbeitet auch an <Projekt>". Keine Sperre
  (Paul 2026-12-24). Spezifizieren, wenn Lanes gebaut sind.

## 2026-12-19 — Frage-Widget auf gleicher Basis wie die Chat-Eingabe (Jon)

- ⏳ **Kein Mikrofon im Frage-Widget.** Gleiche Basis ja, aber das Mikrofon würde Auftragstext statt
  Antwort diktieren und seinen Sende-Pfad ins Frage-Widget holen. Paul sieht das anders → Mikrofon
  nachrüsten und den Transkriptions-Rückruf auf den Antwortpfad umbiegen.
- ⏳ **PoC ohne neue Tests** (Paul 2026-12-19): erst ansehen, dann entscheiden. Bestehende Tests bleiben
  grün (nur die Label-Suche „Answer"/„Cancel" wandert zum Tooltip), keine neuen Tests für die Optik.
  Gefällt der PoC nicht, ist der Zweig weg — Doc bleibt bis zur Abnahme auf ❌.
- ⏳ **Das Freitextfeld ist dadurch niedriger** (Reihe 84 → 58 px, sichtbar etwa 3 statt 5 Zeilen, ganzes
  Widget 249 → 223 px): die Icon-Säule ist schmaler und flacher als „Cancel"/„Answer" in Text. Pauls Satz
  vom 18.12. („Breite und Höhe von der Buttonsäule Cancel+Answer sind gewollt") gilt damit für die schlanke
  Icon-Säule — bei der Sichtprüfung ansehen.
- ⏳ **Höhenpaarung und 0-Abstand sind ungetestet**: kein bestehender Test wurde rot, als beide
  zurückgenommen wurden; der Geometrie-Dump ist der einzige Nachweis. Nimmt Paul die Optik ab, festet ein
  kleiner Geometrie-Test beide Werte dauerhaft.
- ⏳ **Hotfix vor dem Fix** (Paul 2026-12-19: „hotfix und danach fix"): Antwortknopf auf 33 px, damit er
  dasselbe Bezel malt wie der Stift (gemalt 23/28 → 29/29 pt, Weißabstand 8 → 4 pt, Pitch 37 → 38). Der Hint
  hängt an SWTs privater Konstante 32 — Details und Verworfenetes in
  [ADR-0082](adr/0082-answer-row-33px-hotfix-before-flat-heads.md). Beim einheitlichen Kopf muss er wieder raus.
- ❓ **Untergrund live grau, im Harness weiß.** Pauls laufende Instanz zeigt um die Antwortzeilen grau, die
  Messung mit CSS-Klasse ergab #ffffff. Noch nicht aufgelöst (Eigenbau-Harness vs. echte Theme-Auflösung).
  Entscheidend für den flachen Kopf: Hover auf grauem Grund ist unsichtbar → Q-FAB-1 in
  [flat-action-buttons.md](../org.sterl.llmpeon/docs/flat-action-buttons.md).
- ❓ **Placeholder im Frage-Widget sagt „Ask Peon AI…"** — in einem Antwort-Kontext fachlich falsch. Eigene
  kleine Regel im Feature-Doc? Vorschlag: „Antwort…" o. Ä., gemessen/am Wortlaut nichts getestet.


## 2026-12-18 (spät) — Frage-Widget-Optik nach dem Release (Jon)

- ❓ **Wie viele Zeilen zeigen die Antwortknöpfe?** R-UI2/R-UI3 versprechen „at most 3 lines“, gebaut und
  gemessen ist eine Zeile mit `…` (32 px; drei Zeilen wären 57 px). Empfehlung: Doc auf eine Zeile — ab
  sechs Antworten verschwindet der Gewinn ohnehin hinter dem Cap.
- ⏳ **Kurze Antworten sind jetzt breite Balken** (R-UI4, Pauls „bündig rechts"): Gleichbreite gewinnt
  gegen „Knopf so groß wie sein Text". Andere Entscheidung hieße: Stiftspalte ausrichten, Knöpfe natürlich
  breit — dann bleibt die Liste unruhiger.
- ⏳ **`ROW_ALLOWANCE_PX` bleibt 24**, obwohl die Zeilen-Chrome nur noch 8 px summiert: die Reserve hält
  den Bearbeitungskopf frei von der Scrollbar, der Test beweist sie.

## 2026-12-18 — 2.20.2-Vorbereitung: Fremd-PR #186 und der MCP-Login (Jon)

- ⏳ **MCP-Login: die Bestätigungsseite ist Best-Effort** ([`mcp.md` R-MCP6](../org.sterl.llmpeon.core/docs/mcp.md)).
  Der Login gilt, sobald `state` und `code` angekommen sind — ein Browser, der den Tab vorher
  schließt, darf ihn nicht scheitern lassen. Andere Lesart: der Fehler beim Antworten bricht ihn.
- ⏳ **SWT-Tests laufen jetzt mit in CI** ([pipeline.md](pipeline.md) R-PI5, `useUIHarness` und
  `useUIThread` = true). Gemessen ist cocoa; der GTK-Fall zeigt sich erst im CI-Lauf. Fällt er aus,
  wird nicht per `Assume` kaschiert, sondern gefixt oder hier eingetragen.
- ❓ **Zwei Fragen zum Loopback-Login** (`mcp.md` R-MCP6). Der Fallback-Port 33418 ist fest: zwei
  gleichzeitige Fallback-Logins oder eine Entwickler-Instanz auf dem Port geben "Address already in
  use" — Vorschlag: genau einer gleichzeitig, die Meldung nennt den Port. Und ein Callback mit
  fremdem `state` bleibt ohne jede Antwort (der Socket wird still geschlossen), der Browser zeigt
  "Verbindung zurückgesetzt" — bewusst so? Sonst eine knappe Hinweis-Seite.
- ❓ **Fremd-PRs und der ✅-Maßstab.** PR #186 kam mit eigenen Doc-Regeln und ✅-Markern
  ("User-Smoke") ohne Test; CHANGELOG und Homepage fehlten. Vorschlag: ein beigesteuerter PR
  **schlägt** Docs vor (🚧), ✅ erst nach PO-Abnahme plus Test. Die Marker in
  `user-question-tool-design.md` habe ich bewusst nicht angefasst — Bewertung ist Pauls Entscheidung.
- ❓ Bewusst nicht gebaut an PR #186 (Review-Befunde, blockieren 2.20.2 nicht): die Cap-Formel
  rechnet über `getParent().getParent()` an der View, während `AIChatView` die andere Hälfte hält —
  eine Formel an zwei Orten; das Doc hat kein `idPrefix`, künftige Tests bleiben für den Linter
  unsichtbar.
- ❓ Der Edit-Icon-Test prüft die sichtbare Breite mit derselben Formel, die das Widget benutzt
  (`UserQuestionResponseWidgetTest` gegen `answerViewportWidth`). Fehlt die Subtraction der
  Scrollbar, prüfen beide falsch. Unabhängigere Prüffrage: Rechteck des Icon gegen Rechteck der
  Scrollbar. Kein Release-Blocker, Beweis bleibt der Hand-Smoke.

## 2026-12-15 — Plugin-Backlog (Paul)

- ⏳ **Protokoll „Auto" ⇒ `-32022 Unsupported protocol version: ` (leer) bei `npx -y mcp-searxng`:**
  dieselbe Ursache wie der docs-mcp-Fall — das leere Feld ging als leere Revision auf die Leitung,
  der Server sah eine supported-lose Version. Seit dem Fix vom 28.12. (leer → ungesetzt, ADR-0084)
  in main; Retest auf genau diesem stdio-Server steht aus. Verbindet „Auto" dort wieder, entfällt
  der Punkt ersatzlos.
- ❓ **Eclipse-Browser als Werkzeug** — ein Agent öffnet eine URL im internen Eclipse-Browser und holt sich ein
  Bild davon (`readPicture`), um zu sehen, wo er ist (UI-Abnahme, Login-Seiten). Nur Plugin; Fabrik-Gegenstück
  offen (kein Browser im Container).

## 2026-12-15 — Zeilen eines Mitglieds unter „SEARCH" (Paul, Plugin-Screenshot)

- ❓ **Devs Text und Tool-Zeilen erscheinen nach einem Search-Lauf eine Weile unter „SEARCH"**, nach dem
  Neuaufbau aus der History richtig. Gemessen (lokale Tests, nicht committet): der sequentielle Ablauf
  Jon → `searchAgent` → `buildWithDev` stempelt korrekt „Dev". Reproduziert ist nur ein verwandter Race:
  eine geteilte Tool-Instanz hält Request/Monitor in Instanzfeldern (`AbstractTool` `monitor`/`request`,
  gesetzt in `SmartToolExecutor.run`); laufen zwei Loops gleichzeitig durch dieselbe Instanz, bekommt die
  Tool-Zeile des einen den Absender des anderen. Erklärt Devs AI-Text nicht. Nächster Schritt: Origin
  direkt vor `AIChatView.onChatResponse` gegen das Browser-Payload loggen und das tatsächlich geladene
  Core-Jar prüfen. Fabrik: gleicher Core-Pfad, `SseTurnMonitor` routet nur nach Origin.

## 2026-12-11 — Target 2026-09 und Doku-Sweep (Jon)

- ❓ **Präferenzen-Pfad in den Code-Strings.** Registriert ist `Window > Preferences > AI Peon` mit
  `Peon configuration` / `Peon expert configuration` / `Peon MCP configuration` /
  `Peon voice configuration` (`plugin.xml:15-46`). Die Docs stehen seit heute auf diesem Pfad, der
  Code sagt weiterhin „… open Window > Preferences > Peon AI" (`LlmProvider.java:44`,
  `AIChatView.java:612`) und „Preferences > AI Peon MCP" (`StatusLineWidget.java:100`). Nutzersichtbarer
  Text, kein Test prüft den Suffix (`ProviderBaseUrlTest` prüft nur „No base URL configured"). Wer den
  Code ändert, zieht im selben Zyklus die wörtlichen Zitate nach:
  `homepage/src/setup/configuration.md:18`, `org.sterl.llmpeon/docs/default-inheritance.md:54,101`.
- ❓ **Referenzsuche lügt an zwei Stellen** (`EclipseCodeNavigationTool.java`): :218-220 wirft jeden
  Suchfehler als `RuntimeException("Reference search failed: " + e.getMessage())` und gibt damit
  JDT-Interna ins Modell; :196-198 antwortet „No references found", wenn JDT nach einem verschluckten
  Fehler null Matches liefert — False Negative im Sinne der AGENTS.md-Regel „A tool must never lie
  about a limit". Eigene Story in `tool-output-disclosure.md`, kein Doc-Sweep.
- ⏳ **MANIFEST-Floors bleiben 2025-12** obwohl das Target 2026-09 ist — begründet in
  [ADR-0081](adr/0081-target-2026-09-jdt-reference-search.md); die Homepage sagt „2026-09 or newer" und
  erklärt die 2025-12-Ausnahme. Anders entscheiden heißt: Floors heben, und Nutzer auf älterem Eclipse
  installieren dann gar nicht mehr.
- ⏳ **Gate-Lücke:** Pauls Timeouts 30 s in `EclipseCodeNavigationToolTest` waren in `e40294b3` schon
  committet, aber nie gefahren — Paul läuft die Klasse am 2026-12-11 selbst.

## 2026-12-10 — Smoke-Test-Nachlese (R-OD-9/10)

- ❓ **`AgentsTool.errorText()`** schreibt den vollen Stack in das für den Agenten sichtbare `status()` und
  unterläuft damit R-OD-9 („jeder Pfad"). Die Datei ist Pauls WIP („don't touch"). Nach Pauls Commit
  auf `StringUtil.toolFailureResult` umstellen.
- ❓ **`eclipseFindResource`** meldet „capped at 50 results" auch bei genau 50 Treffern und nennt keine
  Gesamtzahl. Kandidat für eine Regel nach dem Muster R-OD-10.
- ❓ **`StreamingBridgeConcurrencyTest.partialActivityBeatsTimeout:113` rot** (2026-12-10): 5 von 5 isolierten
  Läufen rot, auch auf `8fe9499` ohne Inkrement 2, das den Pfad nicht berührt. Beim Gate von `8fe9499`
  war der Test noch grün, ebenso in den Gates von `b090fd2` und `0b85145`. Er ist also flaky,
  nicht deterministisch rot. Er arbeitet mit einem Idle-Timeout von 200 ms über `MutableClock`, Latch und
  Join warten aber 500 ms real. Eigener Bug-Zyklus.
- ❓ **Smoke-Redundanz:** `eclipseListAllOpenProjects` ≈ `eclipseList("")`; die Ausgabe von `skillList` ist zu
  groß (Name + erster Satz würden reichen). Noch nicht entschieden.


## 2026-12-05 — Nachlese Plan-Werkzeug (Jon, Review zu 42befb95)

Die drei geklärten Punkte dieses Zyklus sind erledigt und an ihrem Ort: PDE-Lauf und
Workspace-Reset im Skill `peon-build-test`, Plan-Lesefehler als R-PLN-8/UC-PLN-8, Diff-Körnigkeit als
Regel in plan-tool.md R-PLN-1 (der Befund selbst war falsch).
- ❓ **Eine Plugin-Assertion aus `PlanToolTest` ohne Nachfolger:** Archivieren refresht den Plan-Ordner
  rekursiv. War 2026-10-24 hart erkämpft (T-8/T-8b). Nachbau im nächsten Plugin-Zyklus mit Testlauf.
  (Die zweite — Move-Fehler nennt Pfad und Grund — ist jetzt R-PLN-8 und gebaut.)
- ❓ **Pfad-Format im Werkzeug-Text:** `Saved peon-plan/active-plan.md` ist projektrelativ, alle
  anderen Plugin-Werkzeuge und die Turn-Kontext-Zeile nennen `/projekt/…`. Ein Nutzer kann den Pfad
  nicht direkt öffnen. Ziel: ein Format, Ortsfrage gehört zum Harness.
- ❓ **`eclipseRunJavaTests` nennt einen Teillauf keinen Teillauf:** im kaputten Workspace-Lauf vom
  2026-12-05 meldete das Werkzeug `Tests: 239, Skipped: 0, Failures: 0`, die JUnit-History zeigte
  `tests="493" started="239"` — 254 Tests wurden nie gestartet, die Ausgabe sagt trotzdem „grün".
  Warum die Suites nicht starteten ist geklärt (toter Fixture-Link, Punkt oben); offen ist nur, ob
  der Ausgang „alles gelaufen" von „nur ein Teil gelaufen" unterscheiden muss. Das wäre die
  Root-AGENTS-Regel „a tool must never lie about a limit" — eine nicht genannte Einschränkung.
  Ziel: die Meldung nennt gestartet vs. erwartet. Heimat:
  [`tool-time-disclosure.md`](../org.sterl.llmpeon.core/docs/tool-time-disclosure.md) bei R-TD-6
  („Ein Ausgang, ein Suffix") als neuer R-TD-7. Der gesunde Lauf (22,9 s, alles grün) ist davon nicht
  betroffen — Streitpunkt ist allein der defekte Fall.


## 2026-12-04 — Plan-Werkzeug im Core (Nachtzyklus, Jon)

- ❓ **Übergröße im Plugin (Bestand):** `PeonAiService.java` 767 Z., `PeonAiServiceTest.java` 2851 Z.
  (Regel: >600 splitten, >1000 ist ein Bug). Das Plan-Werkzeug-Inkrement fasst beide nur an (Plan-Logik
  raus) und splittet nicht — der Grund ist am 2026-12-05 weggefallen: die Plugin-Suite läuft wieder
  (493/493, siehe Nachlese oben). Eigener Plugin-Zyklus damit frei schaltbar.

## 2026-11-29 — Prompt-Runde: Werkzeugvertrag in die Tool-Texte

- ❓ **Der Vertrag wirkt heute nur bei Jon** — `PoDelegateTool` ist allein an ihn verdrahtet
  (`BuildPoAgentComponent.java:109`). Der Schritt „jeder Empfänger des Tools kennt die Regel" fällt
  erst mit Custom Agents / „eigener Jon" (R-LSR-7, 🚧).

## 2026-11-16 — Befunde aus Pauls erstem Test auf main

- ❓ **Statuszeile `waiting for AI...` verschwindet manchmal bei einem File-Read-Tool** (Paul,
  nicht immer reproduzierbar). Kandidaten: `AIChatView.java:321/431/819` (Setz-Stellen) gegen den
  Tool-Render-Pfad; verwandt mit Header-State-Leak und „Live-Status im Retry-Backoff". Erst messen
  (welches Tool-Event räumt die Zeile ab), dann SOLL.
- ❓ **Preview-Slaves ohne Env-Block?** Dev hat im R-SEL-6-Zyklus gemessen, dass
  `agentForPreviewSlot(DEV/PLAN/REVIEW)` kein `Today:`/`user language:` im Static-Kontext hat.
  `sklaven-kontext-plan.md` sagt, die Sklaven bekommen dieselben Static-Context-Infos. Ungeprüft
  ist, ob das nur für Preview-Instanzen gilt oder auch für die echten RAM-Sklaven.
- ❓ **Disk-Plan-Testfixtures (Review P2, Bestand):** `AgentContextComponentTest`/`PeonAiServiceTest`
  überschreiben ein vorhandenes `active-plan.md` und löschen es im `finally`; ein nicht leerer
  `peon-plan`-Ordner lässt `Files.deleteIfExists(planDir)` werfen. Mini-Fix bei nächster Berührung.

## 2026-10-30 — Namensalignment-Nachzieh-Zyklus (Jon, Nachtzyklus)

- ❓ **P3: SSE-Client-Kopien in den Fabrik-Tests extrahieren (nächster Zyklus).** Fünf Kopien des
  Live-Test-Client (Delegation-, TeamInternals-, WritePinning-, ChatTurn-Test je eine, plus
  `eventNames()`-Duplikat in `DelegatedAnswerTest.LiveStream`) — Infrastruktur, keine doppelte Szene;
  eigener rein mechanischer Refactor über ~500 Test-Zeilen mit eigenem Gate.
- ❓ **Edit-Tool-Falle — Tool-Defekt oder Bedienungsart?** `AGENTS.md` beschreibt
  `eclipseReplaceLines`/`diskReplaceLines` als wiederholt *insert statt replace* und Teil-Match-
  Deletionen in `editFile` als stille Fragment-Reste (Fälle 2026-09-12, 2026-10-22, 2026-10-30).
  Offen für Paul: ist das ein Tool-Bug, den wir upstream melden/beheben (dann AGENTS-Passage später
  kürzen), oder bedienungsseitig (dann bleibt die Always-on-Regel stehen)?
- ❓ **Manuelle Nachweise Agenten-Namen/Origin (Paul):** Browser-Proof Fabrik auf 8099 + Plugin-Harness
  `test-chat.html` („Delegation (Jon · Dev · Jon)“, „AI without origin“) — braucht Pauls Modell-Konfig
  und Augen.
- ❓ **P1-Variante Cancel-/Fehler-Pfad (nächster Bug-Zyklus, test-first):** das Release nach
  `handleAbortAndDrain` (`finally: working.set(false)`) sieht die Queue nicht atomar — ein Input im
  Fenster strandet bis zum nächsten Send. Geringere Severity (der User bricht gerade ab), deshalb nicht
  in diesem Zyklus.


## 2026-10-29 — Neue Regel-Kandidatin: „Wir werfen keine Fehler ohne Message" (Paul)

- ❓ **Alle eigenen `throw new X(...)` sollen eine inhaltvolle Message tragen** (was, wo, warum) —
  R-AEM-3 (URL-Enrichment am Choke-Point) ist der Spezialfall für die Wrapper-Grenze. Paul
  2026-10-29: „wir werfen keine Fehler ohne message" — als TODO aufgeschrieben, **nicht jetzt
  gebaut**. Bei der Ausarbeitung: Inventar der message-losen Throws (VOLL-Grep), SOLL-Regel
  (vermutlich [ground-rules.md](../org.sterl.llmpeon.core/docs/ground-rules.md)), dann Batches.

## 2026-10-29 — Warnungs-Aufräum-Zyklus (Paul: „die Warnungen müssen aus dem Code")

- ❓ **Eclipse-Compiler-/Null-Analysis-Warnungen aus core + plugin räumen** — „das Projekt verkommt".
  Verabredeter Ablauf (Paul 2026-10-29, **nicht jetzt gestartet**): eigener Branch, **Inkrement 1 =
  VOLL-Inventar + Triage-Liste, nichts ändern** (Paul will erst sehen, was da ist), dann Batches je
  Warnklasse. Verwandt: die uncommitteten `@SuppressWarnings("null")`-IDE-Quickfixes in
  `ExceptionUtil.java`, `ToolService.java`, `ShellTool.java`, `AgentToolConfigTest.java`,
  `DefaultCodegraphProbeTest.java` (2026-10-29, 11:52) — im selben Zyklus klären (behalten als
  bewusste Suppress oder Issue fixen; `@SuppressWarnings` nie als Dämpfer gegen echten Befund).


## 2.14.0 (2026-10-19) — Jon-Entscheidungen zur Rückversicherung

- ⏳ **Codegraph-Windows-Fallback `cmd /c codegraph serve --mcp`:** von Jon entschieden und im
  Factory-Test gepinnt, aber **auf Windows ungetestet** (Maschine = macOS). Bei Pauls nächstem
  Windows-Lauf prüfen: startet der Server ohne absoluten Binary-Pfad?

## 2.14.1 (2026-10-19) — externes Review TOP 1–3: Jon-Entscheidungen

- ❓ **Test-Fixture-Duplikat (Review CONCERNS 2, 2026-10-20):** StreamMock/monitor/ProbeTool-Fixture
  in ≥3 core-Testklassen nur namentlich dupliziert (`AbstractAgentPreTurnCompactTest`,
  `AbstractAgentCompactResultTest`, `AiDeveloperAgentTest`). Bagatelle — eigener Micro-Zyklus
  (gemeinsame Test-Fixture im core) oder weiterleben? Jon-Empfehlung: erst wenn die vierte Kopie
  entsteht.


## ❓ Doc-Aufräum-Slice: Belege, Messungen, Vorfälle raus aus den Feature-Docs (Paul 2026-10-19)

Entschieden und für den Bestand umgesetzt (2026-10-23): Belege, Messungen und Vorfälle gehören nicht
in Feature-Docs, Evidenz lebt in Commit-Messages und memory-Tools, ein `nachweise/`-Ordner ist
verworfen. Volltext der Entscheidung: [resolved-points.md](resolved-points.md). Offen bleiben zwei
Drift-Flanken:

- ❓ **Testnamen und Zeilen-Anker im Fließtext:** seit der Entscheidung vom 19.10. fliegen sie bei
  jeder Berührung, der Bestand ist nie nachgezählt worden. Gleiche Drift-Klasse wie Commit-Hashes —
  sie brechen bei jedem Rename. Ein eigener Sweep war nie freigegeben.
- ❓ **Linter-Guard gegen Drift (Review 2026-10-23):** Evidenz-Muster (Commit-Hashes,
  Test-Zahlen) als Linter-FindingType oder Gate-Grep über `docs/**`, damit der Bestand nicht
  wieder schleichend wächst. Positiv nachweisen: eine Testzahl in ein teilnehmendes Doc setzen
  ⇒ neue Regel muss rot.



## Context-Overflow / ContentProvider Bug-Zyklus (Paul-Order 2026-10-14 — nächster Zyklus)

Logs nur mit searchAgent (`.metadata/.log`, GROSS). Passende offene Punkte:

- ❓ **Auto-Compact bei Context-Overflow (2026-09-29):** Request überschreitet das Fenster
  (`exceed_context_size_error`, Dev 431005 vs. n_ctx 170240 nach aufgeblähtem Tool-Ergebnis)
  → Agent soll **selbst** compacten statt hart zu sterben; aktuell stirbt der Call (bekannter
  Dreiklang aus open-to-discuss.md: Hint-Dedup, ApiRetry auf totem Payload, stille Cancellation).
  Fall 2+3 (Thinka, 811k → 954k): Clear brachte NICHTS → Flut kommt aus der per-Request-Injektion
  (Static-Context/Workspace-Memory/Standing-Orders), nicht aus dem Agent-Memory; Wachstum ~143k
  ≈ ein Tool-Result — jeder fehlgeschlagene Versuch schiebt etwas nach. Stack:
  `PeonAiService.call:523` → `ToolService.executeLoop:159` → `SmartToolExecutor.run:40`.
- ❓ **Context-Pollution-Quellen (2026-09-24):** 337461 Provider-Tokens vs. 114512 Compact-Schätzung —
  Kandidaten: (a) `eclipseReadFile`/`diskReadFile` ohne Cap (`FileLines` 0/0 = ganze Datei),
  (b) `docs/index.md` + `docs/memory.md` + AGENTS.md **pro Turn** in Jons System-Context
  (`AgentContextComponent.java:130-140`, index.md wächst ungebremst), (c) Workspace-Memory-Snapshot
  ohne Cap. Frage: Caps an der Quelle oder bewusst offen, weil der Compact-Input budgetiert ist
  ([compact-input-budget.md](../org.sterl.llmpeon.core/docs/compact-input-budget.md))?
- ❓ **Workspace-Memory-Snapshot Vollkopie je `memoryAdd` (2026-09-23):** Snapshot-Key = entries-Hash
  (ADR-0032) — jede Mutation erzeugt eine frische Vollkopie aller Einträge bis zum Compact. By
  design, skaliert aber schlecht. Eigener Design-Punkt (inkrementeller Snapshot / Dedup /
  Compact-frequenter)?
- ❓ **Der Compact zielt aufs Agent-Memory, nicht aufs Loop-Memory (Bug B, latent; 2026-12-28 gegen
  den Code geprüft):** das Tool berührt selbst kein Memory mehr — `CompactSessionTool` gibt die
  Anfrage an `ToolLoopRequest.requestCompact()` weiter, kompaktiert wird effektiv das Agent-Memory
  (`HandleToolLoopCompactComponent` → `AgentCompaction`), `req.getMemory()` dient nur Log und Größe.
  Für Haupt-Agenten sind beide dasselbe Objekt; nutzt ein SearchAgent `compactSession`, leert der
  Compact das falsche Memory: Summary unerreichbar, R-CC-4-Guard blockiert neue Hints → stuck.
  Optionen: Compact aufs Loop-Memory ziehen (berührt Compact-Ownership) oder fail-fast im Loop.
- ❓ **compactSession trotz agent == null exponiert (2026-09-27):** Hint sagt „cannot be compacted",
  Tool wirft erst beim Call — `toolSpecifications` lässt es weg bei agent == null. Mit Bug B
  zusammen behandelbar.
- ❓ **#198 „Compact by agents sometimes doesn't clear the memory" (2026-12-30, Log-belegt;
  Fix-Entscheidung steht aus):** Der `compactSession`-Aufruf wurde abgeschnitten geliefert — 11,8 KB
  in einem einzigen String-Argument, ohne schließendes `"` und `}`. Der Parse-Fehler entsteht in
  langchain4j **vor** dem Methodenaufruf, das Tool lief also nie und es gab nichts zu leeren; das
  Modell sah nur „compactSession failed: <Kette>". Der Not-Fallback von langchain4j (alle `\"` → `"`)
  macht die Meldung zusätzlich falsch („expecting comma, column 33") — ein Upgrade repariert die
  Diagnose nicht. Begünstigend: kein Output-Cap gesetzt, `finishReason` wird ignoriert, und der Hint
  lud zum unbegrenzten Text ein. Drei Optionen:
  (1) Handover aus dem rohen Argument-String retten und trotzdem compacten — der Inhalt ist
  vollständig vorhanden, nur die Hülle kaputt; (2) Argument-Fehler klassifizieren und dem Modell
  konkret sagen „abgeschnitten, kürzer senden" statt einer Exception-Kette, und den Hint erneut
  scharf stellen, wenn in der Folgerunde kein Compact lief; (3) eine Formgrenze für den
  Handover-Auftrag. owner: Jon.
  Stand 30.12. abends: Paul hat (3) selbst gesetzt — Hint und `compressor.md` sagen jetzt beide
  „max 5000 token", die old-„no limit"-Einladung ist weg. Der gemessene Fehlschlag lag bei rund
  11 800 Zeichen, also etwa 3000 token: die Zahl allein absichert den Fall nicht. Freigegeben ist von
  Jon nur die Reproduktion (Stub-Test im Core: Loop endet, Handover bleibt als letzte Meldung, Memory
  fällt nicht, plus was das Widget für einen nie ausgeführten Call zeigt); über (1) und (2) wird danach
  entschieden.
  Stand 30.12. später: die Reproduktion ist gebaut (Test ToolServiceTruncatedCompactCallTest,
  Commit 972c3417) und der Fall ist bewiesen — der Parse scheitert vor dem Methodenaufruf, die
  Tool-Methode läuft nie, die Memory bleibt vollständig, das Modell sieht „compactSession failed:
  …". Zwei Grenzen: der Test pinnt die eigene Kette, nicht den Wortlaut der Bibliotheks-Exception,
  und der Parsepfad ist am gepinnten Stand 1.23.0 verifiziert (pom.xml:14), nicht an der
  Workspace-Version 1.26. Die Assertions 1 und 2 von T1
  (pendingCompact, kein Hint) bleiben stehen: sie sind bei Budget 0 trivial wahr, halten aber einen
  künftigen Default-Wechsel. (1) und (2) sind damit offen, nicht gebaut.
  Pauls grüne Zeile erklärt: die Chat-Oberfläche malt Type.PROBLEM rot mit dem Label „Problem"
  (chat.html:87-95), der abgeschnittene Handover-Text läuft aber als Type.AI. Grün war also die
  Handover-Zeile, nicht der Fehlschlag — nach der Quelle, ein Lauf durch die echte View steht aus.
  Nicht erklärt ist die Signatur aus dem Issue-Body (Jon: Handover sichtbar, Memory trotzdem nicht
  zurückgesetzt): sichtbar wird der Aufruf beim Empfang, der Clear passiert erst am Rundenende,
  dazwischen liegen Cancel-Pfade — ungeprüft, braucht einen eigenen Logbeleg. Race-Condition über
  die Tabs ist ausgeschlossen: die History hängt pro Agent pro Tab, kein zweiter Halter.
- ❓ **Header: Jon-Context-Größe bleibt „0k estimate" (2026-09-27):** Roster-Refresh ist
  event-getrieben (`AIChatView:336-340` via onTokenUsage) — Turn ohne Provider-Usage feuert nicht.
  SOLL-Frage: Estimate-Pfad zusätzlich in den Roster-Refresh?
- ❓ **ApiRetry geteilt über toBuilder (2026-09-27, ADR-0058):** parallele Nested-Calls würden um
  das Retry-Guthaben racen; heute keinen, Revisit mit async-agent-tools-proposal.md. Die
  `StreamingBridge` ist seit R-AEM-4 je Aufruf frisch (2026-11-15).

## Tagged Results — Nachträge (Zyklus 2026-10-18)

- ❓ **R-*-Regeln haben kein Linter-Gate (2026-10-18):** `DocsLinter:241` nimmt `R-*`-Definitionen
  nicht in `defById` auf, `:254` überspringt sie im ✅-Check. Mit UC-only `idPattern` sind
  `// R-…`-Testmarker unsichtbar; mit einem Muster, das sie einschließt, werden sie `VERWAIST`.
  Folge: R-only-Docs (`tagged-results.md`, `compact-input-budget.md`, `compact.md`) haben **kein**
  maschinelles ✅-Gate — Review ist die einzige Absicherung. Optionen: (a) R-Form als
  Definition zulassen (Überschriften `#### R-<F>-<n>`, wie bei UC), (b) solche Docs zusätzlich mit
  UC-Use-Cases ausstatten. Ohne Entscheidung bleibt der Linter blind für einen Großteil der Docs.
  **Nachtrag 2026-11-29:** der Prompt verlangte `// R-…`-Marker an Tests — die Doc-Methode nennt jetzt
  nur noch `// UC-…` (`prompts/doc-method.md`, Marker-Regel). Marker-Müll ist vom Tisch; offen bleibt
  ausschließlich die Gate-Frage für R-only-Docs.
  *(Nebenbefund 2026-10-18: `codegraph.md` hat `idPrefix: CG` bereits, `mcp.md` keins — beides
  ändert an diesem Problem nichts, weil R-Definitionen im Linter grundsätzlich übersprungen werden;
  `idPrefix` allein ist also kein Fix.)*
  **Falle (2026-10-19, 2 Findings im eigenen Lauf):** eine Überschrift, die **mit einer Regel-ID
  beginnt** (`## R-CC-18 — Nachträge …`), wird als Definition geparst →
  `PRAEFIX_FEHLT` bzw. `DOPPELT_DEFINIERT`. Punkt-Überschriften neutral formulieren (ID erst nach
  dem ersten Wort), sonst „definiert" man eine Regel in einer Notizdatei.
- ❓ **`AIChatView.applyTextSelection` — geändertes Verhalten bei disposed parent (2026-10-18, mit
  Pauls WIP-Commit `fb66b8b4` im Branch):** das Refactoring (`if (parent == null ||
  parent.isDisposed()) return;`) überspringt jetzt **auch** `uc.setTextSelection(ts)`; vorher lief
  die Selektion weiter, nur der Refresh unterblieb. Wenn das bewusst ist: kein Punkt. Wenn nicht:
  der frühe Return muss hinter `setTextSelection`.

## Nachträge zum Compact-Zyklus (Tool-Loop-Compact, 2026-10-19)

- ❓ **Estimate vs. gesendetes Payload (2026-10-19, live gemessen):** `compactDev` meldete
  `~18772 (estimate)`, der nächste Delegate-Call ging mit **175555** Tokens raus und starb am
  `n_ctx` 175104 (2×). D3/`providerUsageStale` erklärt den **Zähler** (stale Provider-Wert
  überschreibt den re-derived Wert) — ob damit auch das Payload wieder zur Anzeige passt, ist
  **nicht** gemessen. Nach dem Merge reproduzieren: nach einem Compact den `memory=`/`estimate=`-
  Diagnose-Dreiklang gegen `n_prompt_tokens` des Fehlers stellen. Wenn die Divergenz bleibt, liegt
  sie außerhalb des Zählers (per-Turn-Injektion, Static, Sub-Loop) → zurück in den
  [Context-Overflow-Zyklus](#context-overflow--contentprovider-bug-zyklus-paul-order-2026-10-14--nächster-zyklus).
- ❓ **Klassen-Zyklus `compact` ↔ `tool` über die `COMPACT_HINT`-Konstante (2026-10-19):** die neue
  Komponente sitzt in `compact` (richtig) und liest `ToolService.COMPACT_HINT`; `ContextTrimComponent`
  tat das schon vorher. Bewusst nicht mit-gefixt (D6, sonst hätte ein Lösch-Inkrement eine
  Konstante verschoben) — Cleanup-Kandidat: Konstante nach `CompactConstants`, dann ist
  `compact`→`tool` nur noch `tool.model` (Datenmodell). Kein Verhaltensrisiko, reine Struktur.

## Bug-Fix-Backlog

- ❓ **Fehlerklassen-Tabelle — R-CC-7 und ApiRetry, eine Tabelle zwei Verbraucher:** transient →
  Retry; `exceed_context_size` / Invalid-Request → sofort ehrlich failen. Erledigt seit dieser
  Prüfung: `ApiRetry` klassifiziert HTTP 400/401/403/404/422 über die Cause-Kette als nicht
  wiederholbar, und ein Cancel im Backoff bricht mit Root-Cause als `CancellationException` —
  beides getestet, „AI call canceled while waiting to retry" ist damit gewolltes Verhalten, kein
  Fehler mehr. Offen: Connect-Exceptions und SSE-Reset ohne Retry (2026-09-10),
  `IOException: header parser received no bytes` (Null-Byte als Cancel klassifiziert?),
  llama.cpp-Crash 3× buildWithDev-Abbruch (2026-09-20) und Pauls Idee, mindestens einmal nach ~10 s
  auch auf Connect-Level erneut zu versuchen. R-CC-7-Seite: Compact-Fehler ans LLM plus onProblem,
  Retry 1× nach 20 s nur bei transient ([compact.md](../org.sterl.llmpeon.core/docs/compact.md)).
- ❓ **Header-State-Leak** ([header-state-leak.md](../org.sterl.llmpeon/docs/header-state-leak.md)): onProblem rendert den
  Header-State neu (🟢/Zähler/Working-Hint hängen nach Fehlerpfaden); IST-Messung vor der
  SOLL-Härtung offen (letzter gültiger Wert vs. aktiv falsch gesetzt).
- ❓ **Live-Status im Retry-Backoff-Fenster (2026-09-10):** `StreamingBridge.onError` versteckt die
  Statuszeile → 10s…5min Funkstille (User liest „hängt"); SOLL-Idee „retrying in Xs". Verwandt:
  Header-State-Leak.
- ❓ `ShellTool.confirmationProvider` non-volatile — pre-existing, harmlos, 1-Wort-Fix bei
  nächster Berührung.

## ❓ Offene Design-Fragen (Paul)

- **Per-Agent Provider Override (2026-09-28):** nur der Base besitzt einen Provider
  (`EffectiveConnection.java:13`); Custom-Agent mit URL-Override läuft gegen Base-API-Semantik
  (bricht bei inkompatiblen APIs). Eigener Zyklus beschlossen, nach ModelConfigWidget. Offen bei
  Planung: Advanced-Feld, Frontmatter-Key `provider`, oder beides. Kontext:
  [model-config-widget.md](../org.sterl.llmpeon/docs/model-config-widget.md) R-MCW-5.
- **test_project-Fixture SOLL vs. IST (2026-09-27):** [test-setup.md](../org.sterl.llmpeon/docs/test-setup.md) sagt minimal,
  IST enthält u. a. `pom.xml`/`Dockerfile` (Herkunft unklar, kein Test-Output). Dev-Empfehlung:
  behalten + Doc-SOLL anpassen, README-Zeile ergänzen (Zweck + `peon.test.project`-Override).
- **buildWithDev-Compact (2026-09-03):** Compact statt Reset bei nennenswertem Kontext (~50 %),
  nur bei neuem Plan. Eigene kleine Story, „da brauchen wir kein Test".
- **Tool-Time-Disclosure Restkandidaten (2026-09-22):** webFetch-Cache-Frische,
  memoryAdd/Replace-Datum, `JavaDebugTool.continue`, searchAgent/compactSession/lint — je
  Mini-Story; Read/Grep/Write bleibt ohne Zeitinfo (stateless, Rauschen).
- **Docs-Linter ☠️-Status (2026-09-29):** DocParser kennt nur ✅/❌/🚧 (`DocParser.java:209-216`)
  — ein `####`-UC-Heading mit ☠️ wirft STATUS_FEHLT (Fall: default-inheritance.md UC-DEF-4/5/7
  mussten zu Fließtext degradiert werden). Kandidat: ☠️ als Info-Status.
- **BDD-Test Compact-Hint-Fallback:** Regel gebaut, Paul: „wann anders" — Backlog.

## Mini-Cleanups / geparkt

- ❓ **Read-Tools-Rollout auf `OutputTrim` (2026-10-17):** `eclipseReadFile`/`diskReadFile` clampt
  Bereiche, aber nicht über die Trim-Komponente (Head/Tail-Disclosure) — Migration = eigenes
  Inkrement, kein Eile (Paul). Auch Kandidat: `LogExcerpt`/webFetch-Paging auf `OutputTrim`
  vereinheitlichen.
- ❓ **Pauls ShellTool-WIP uncommitted (2026-10-17, im Tree):** Parameter-Rename
  `workingDirectory` → `workDir` + `@P`-Text („disk path, default current project") + Error-Message
  mit Default-Ausgabe — Tool-Schema-Change über alle `shellRunCommand`-Aufrufer (Clean Break).
  Wir haben es NICHT committed/gebaut (2. Positional-Param-Rename in der Story). Paul committet
  die WIP-Änderungen selbst nach kurzem Review (2026-10-17); SOLL klären: Rename bestätigen +
  shell-tool.md R3/Docs nachziehen, oder zurückrollen.

- **Think-BDD-Lücken (a)–(g) (2026-09-27, Review-Provider-Think-Audit):** (a) Gemini
  buildModel-Thinking-Branch, (b) OpenAI-Off-Varianten `FALSE`/`No`/` Off `, (c)
  GITHUB_COPILOT/GITHUB_MODELS Request-Params, (d) Anthropic konkret-Level + unknown string,
  (e) LM Studio extra_body-Override, (f) OPEN_AI_OFFICIAL reasoningSummary=DETAILED, (g)
  custom-agent×OpenAI nur Signatur-Smoke. Plus: `ThinkModelMapping.Entry.off` geparst aber
  ungenutzt; `AiAgent.isThinkEnabled()` (deprecated Default) Sterben-Kandidat.
- **Jackson 2 → 3 beobachten (2026-09-10):** Migration erst bei voller Entfernbarkeit
  (openai-java pinnt Jackson 2; 5 eigene Dateien; Error-Path → ApiRetry-Klassifikation prüfen).
  Revisit-Trigger: langchain4j 1.21+ / openai-Jackson-3. Dann eigene Story mit ADR.
- **Edit-Tools Naming + gemeinsame Doku (geparkt 2026-09-05):** Rename auf „Edit"
  (`eclipseUpdateOpenFile`→`eclipseEditOpenFile`, `planUpdate`→`planEdit`), gemeinsame
  `edit-tools.md`, `planUpdate` Count-Disclosure nachziehen. Line-Ending-Normalisierung:
  E2E-Spec `file-edit-tools.txt`. *(Der frühere Doc-Drift „Errors if 0 or >1 matches" in
  eclipse-workspace-write-file-tool.md ist korrigiert.)*
- **Docs-SOLL-Hygiene-Sweep (2026-09-12):** Docs = reines SOLL, keine „war:"-Narrativen;
  umgesetzt für advanced-configuration + model-loading, Rest als eigener Aufwasch (Scope von
  Paul bestätigen lassen).
- **`eclipseBuildProject` build.properties-Warnung (seit #136):** „class folder 'resources/'
  not associated to any output library entry" bei grüner Kompilation; pre-existing (verifiziert
  2026-09-21), Mini-Fix-Kandidat.

## Sonstiges

- ❓ **AGENTS.md-Ambiguität „Homepage-Doku: Dev-Inkrement vs. PO-Docs-Zyklus"** → Merge-Gate
  präzisieren (Review-Empfehlung, Plan §12).

## Night-Cycle 4 (2026-10-15) — Nachbefunde

- ❓ **Cap-Test-Rest-Risiko (Review CONCERNS 2):** der Cap-Test hängt am Build-Erfolg aller 3
  Seed-CUs — liefern nur 2 von 3 CUs Marker (80 < 100), rotet er erneut in degradierten
  Recovery-States. Eskalationspfad = R6-Fallback (b) (direktes Marker-Seeding +
  `eclipseReadProjectProblems`, gleicher Cap-Pfad). Nur melden, wenn er erneut rotet — kein
  präventiver Umbau.
- ❓ **Geteilte disk-Tool-Instanzen: mutable `AbstractTool.request` (Review CONCERNS 5):** Jons
  po-Registry teilt dieselben disk-Tool-Instanzen mit dem shared-Service; `request` wird pro Call
  gesetzt und im `finally` genullt (`SmartToolExecutor.run:37-58`). Single-Active-Agent: kein
  konkretes Race; bei Pauls **Async-Interface** (parallele Turns) würde ein fremder Request Jons
  Write-Validator überschreiben/leeren → unvalidierter Write (R3 umgangen). **Merge-Check-Item**
  für den Async-Zweig: Request-Reichweite (Parameter/ThreadLocal statt Instance-Feld) **oder** dünne
  pro-Registry-Wrapper-Instanz, die dasselbe Backing teilt, aber Request-State lokal hält —
  einstimmige Empfehlung aus dem externen Review (2026-10-16): nicht auf später schieben, sondern
  einen der beiden Wege VOR dem Async-Bau festlegen, da Jons `WriteValidator.DOCS` am geteilten
  Tool hängt.

## Externes Review agent-tool-config (2026-10-16) — geparkte Punkte

- ❓ **`PeonAiService.current()` statischer Last-Constructed-Handle:** Production-Call-Sites
  `AiConfigPreferenceView:177,180` + `AgentModelConfigSection:144,155`; Risiko (Javadoc benannt):
  bei mehreren Services zeigt das Preview u. U. die MCP-Tool-Menge eines anderen Views. Umbau-Option
  (externes Review): Service via IEclipseContext/OSGi-Service/`Supplier<PeonAiService>` in die
  Preference-Pages injizieren statt globaler Handle. Aufwand: 4 Call-Sites + Test-Fixture-Umbau
  (`clearCurrent()` in 5 Methoden). Jon: reeller Nutzen erst bei mehreren Views — es gibt heute
  genau einen aktiven Chat-View. Entscheidung offen (Paul).
- ❓ **`ToolSelection` sealed interface (externes Review, Vorschlag):** `enables(List.of(), x)=false`
  vs. `nameFilter("")=alle` ist eine implizite Doppelbedeutung von „leer" (absent wird zwar im
  `parseAllowlist` zu null normalisiert, aber der Typ trägt die Unterscheidung nicht). Sealed
  `All`/`Filtered(allow, deny)` würde Sonderregel „nur Negationen" in eine testbare Resolve-Funktion
  ziehen. Gestaltungspunkt, kein Defekt — Revisit, falls ToolPolicy erneut angefasst wird.

## Codegraph-Nachtzyklus 5 (2026-10-17) — geparkt

- ❓ **S3 (🗜 in PoDelegateTool/AgentsTool) nur halb machbar:** der AgentsTool-Teil liegt in
  Pauls WIP (`agent/tools/` — seit `fb66b8b4` committet, aber ungewired/tot; 🚧 Async-Review
  offen). PoDelegateTool-Teil (🗜 auf den compact*-Delegates) wäre machbar, halber Rollout =
  Inkonsistenz zwischen beiden Delegate-Tools. Paul entscheidet: PoDelegate-Teil vorab bauen,
  oder S3 komplett nach AgentsTool-Integration. Kontext: [icons.md](../org.sterl.llmpeon/docs/icons.md).


## Codegraph-Toolset-Erweiterung (2026-10-17, Paul-Frage — ❓ Entscheidung ausstehend)

- ❓ **Mehr Codegraph-Tools registrieren (R-CG-6-Änderung, 2026-10-17):** Paul fragte nach dem
  Toolset (`node/search/callers/callees/impact/files/status` — per Default NICHT verbunden, nur
  `codegraph_explore`; Re-Enable serverseitig via `CODEGRAPH_MCP_TOOLS`). Jon-Befund: `explore`
  deckt callers/callees/impact/Source in einem Call ab; Spezialtools lohnen v. a. für billige
  Location-Lookups. **Jon-Empfehlung: `CODEGRAPH_MCP_TOOLS=explore,search,files`** (3 Schemas
  statt 7 — jedes Extra-Schema kostet Context in allen Agenten pro Turn), umgesetzt als kleiner
  Slice in `CodegraphServerFactory` (Env in der Config) + R-CG-6/R-CG-10-Text-Anpassung.
  **Nicht gebaut** — R-CG-6 ist Pauls SOLL (explore-only); Änderung erst nach Paul-Rückkehr.
  Kein rekursiver USER_HOME-Binary-Scan (Probe deckt `which` ab: `~/.local/bin` Suchort #1 +
  PATH-Scan, E2E-Beleg auf Pauls Maschine — Detail in codegraph.md Fakten).


## Codegraph-Smoke (2026-10-18, Paul) — offene Befunde

- ❓ **`codegraph` fehlt in Pauls Tool-Auswahl** (Agent-Tool-Config), obwohl verbunden
  (`Running MCP: codegraph_explore`). Kein struktureller MCP-Ausschluss (`ToolService.activeNames:111`,
  `getToolStatus:465-467` enthalten MCP) — situativ: die Preview (`PeonAiService.java:568`) zeigt die
  MCP-Menge des ToolService des jeweiligen Slot-Agenten × CSV-Filter; Codegraph ist nur auf
  shared + po verbunden. Offen: **welcher Agent/Slot** in Pauls UI, und ob die Soll-Aussage aus
  R-CG-6 („explizite CSV braucht ein `codegraph`-Token") dort überhaupt wählbar ist.
- ❓ **`McpService.connect()`-Rollback ist testlos** (Review 2026-10-18): schlägt bei User-MCP
  Server #2 fehl, schließt der Owner den neuen Service nicht — die Leak-Freiheit hängt allein an
  `McpService.connect()` (`:87-93`, all-or-nothing: alle Clients werden im catch geschlossen). Kein
  Test pinnt das, und der Seam-Test kann es nicht (Fake überschreibt `connect()`). Testbar würde es
  erst mit einem fabrizierbaren `McpClient`/Transport — dann ein Core-Test „2. Server scheitert →
  Client 1 geschlossen, kein Handle offen". Aufwand vs. Wert: niedrig, aber bisher kein Fehlerfall
  beobachtet. Prio: Backlog.




## 2026-10-24 — last-search-rolling-Zyklus (Nachbefunde)

- ❓ **CapturingMonitor 6× / RecordingToolService 2× dupliziert** (Review-B4, last-search-rolling):
  gemeinsamer Test-Support im Tool-Test-Package (`CapturingAiMonitor` mit canceled-Flag +
  `RecordingToolService`) als eigener Micro-Cleanup-Zyklus — Review-Empfehlung: extrahieren, bewusst
  NICHT als Rework des Feature-Inkrements. Verwandt: bestehender ❓ Fixture-Duplikat-Punkt (2026-10-20).

## 2026-10-28 — Bug-Kandidaten aus dem Compact-Zyklus 18.5 (Delegations-Blocker)

- ❓ **Totes MCP-Tool bleibt in der Spec-Liste:** Ist ein MCP-Server nicht erreichbar, bleiben seine
  Tools angeboten — jeder Agent-Turn verbrennt Runden am toten Tool (`Tool failed - check why and
  inform user …` statt Ergebnis). Fix-Idee: tote Gruppe → Specs raus + einmal `onProblem`. Passend
  zur Repo-Regel „A tool must never lie" — diesmal auf der Angebotsseite. Ursprung: Delegations-
  Blocker 2026-10-28 (tatsächliche Ursache war API-Down; der Befund bleibt gültig).
- ❓ **`PoDelegateTool.dispatch` fängt nur `IllegalStateException`** (`PoDelegateTool.java:267`):
  andere RuntimeExceptions schlagen als roher Stacktrace-Dump zum PO durch statt als ehrliche
  Meldung „Delegation nicht möglich: <Grund>". Beide im nächsten Bug-Zyklus triagen.

## 2026-11-09 — R18 Skill-Refresh-Hotfix (aifactory, Jon)

- ❓ **R18-Zusage „eigene Schreib-Änderung wird sofort sichtbar" gilt nur außerhalb der
  10-min-Ruhezeit** (skillRead liefert in der Ruhezeit stale Inhalte) — die gepatchte Lösung ist
  bewusst nur ein **Hotfix**. Pauls Idee (2026-11-09): „später erweitern wir die Tools, Skill-Writes
  gehen an den Scaffold, das Refresh kommt ins Tool" — Proper fix = eigenes Tool-Extension-Inkrement
  (Refresh ins Tool / Skill-Writes an den Scaffold). Kein Core-Bug-Fix jetzt.

## 2026-12-30 — Shared-Löschfähigkeit gebaut (R-SH-2), zwei Nachbefunde (Jon)

- ⏳ Die Rest-Klausel und die Read-only-Erholung sind auf POSIX bewiesen, nicht auf Windows: ein
  `dos`-View existiert in den Läufen nicht, die Gegenprobe musste den Windows-Effekt über eine
  POSIX-Chmod-Sonde simulieren. Annahme: ein Windows-Tester prüft beim nächsten Kontakt mit der
  Fähigkeit den Read-only-Fall. Wäre die Annahme falsch, bleibt die Klausel Regel ohne Nachweis.
  owner: Jon.
- ❓ Vorbefund, bewusst nicht gebaut: die Vorprüfung von `diskDeleteFile` (`Files.exists`) folgt
  Symlinks, die Fähigkeit tut es nicht. Ein kaputter Symlink als Wurzel wird deshalb als
  „File not found" abgelehnt, obwohl die Fähigkeit ihn als Link löschen würde. Entscheidung: Vorprüfung
  auf `NOFOLLOW_LINKS` ziehen (konsistent) oder absichtlich ablehnen (kein Löschen von Links).
  owner: Jon.
## 2027-01-01 — Löschfähigkeit und Zeitgrenzen (Jon)

- ❓ `RollingSearchContextTest` lässt Nicht-Daemon-Worker zurück: ein Worker, dessen Start-Latch nie
  freigegeben wird, überlebt den Test und kann den JVM-Exit blockieren — derselbe Mechanismus, weswegen
  JUnit-eigene Timeout-Threads (keine Daemon-Threads) ein Problem sind. Remedy läge in der Fixture
  (Daemon-Threads), nicht in einer Zeitgrenze. Angefasst wird das, wenn die Datei wieder drankommt.
- ⏳ `ApiRetryTest`, Grenze beim Fall „Cancel vor dem Warten": behalten, obwohl der Test nie schlafend
  wartet. Grund: geschützt wird die Reihenfolge „Cancel-Prüfung vor dem ersten Sleep" — kippt sie, wartet
  der Test für immer. Wäre nach der engeren Lesart („nur was wirklich blockiert") zu entfernen; Annahme
  steht zur Bestätigung durch Paul.
- 🔒 In-Memory-Dateisystem als Standard für `@TempDir` ist geprüft und verworfen: 26 s Suite mit echter
  Platte gegen 26 s mit Jimfs-Standard, 0 Gewinn, dafür 117 rote Tests in 14 Klassen. Nachzulesen in
  [ADR-0089](adr/0089-kein-in-memory-standard-fuer-tempdir.md); Inventar der sechs Stellen, an denen der
  Pfad als Text übergeben und intern geparst wird (`FileUtils.resolve:109`, `DiskFileWriteTool.setWorkingDir:38-41`,
  `DocsLinterTool.resolveRoot:274`, `DefaultCodegraphProbe:21/54`, `ShellTool:127`, `WebGetTool:52`) —
  Stand 01.01., Zeilennummer darf driften. Wiederaufnehmen nur mit gemessenem Gewinn.

