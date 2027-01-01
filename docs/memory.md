# Open Ends / Memory — Session-Zwischenstand

> Aktueller Stand, kein Protokoll. Merge, Squash, Tag und Release sind Pauls Schritte — Jon rührt
> main nicht an (memory-Regel vom 28.12.).


## Stand 2027-01-01 (spät abends) — zweiter Slice gebaut: Lösch-Untergrenze, Link-Ehrlichkeit, Auflösungs-Hinweis

- SOLL (Paul-Entscheidungen: Symlink ja, Erfolgspfad nur bei Abweichung plus Erfolgswort-Konstante,
  Scope und Groß/Kleinschreibung angenommen, Untergrenze Variante B) steht in den Docs und ist
  umgesetzt auf `feature/shared-delete-capability`: `653ed4d6` (A · core/Disk), `81f98640`
  (B · plugin/Eclipse), Nacharbeit `649de566` und `0e22e565`. Nichts gemerged — main steht weiter auf
  `1c35772a`; Review im Sinne von Smoke und Squash sind Pauls Schritte, alle Marker dieses Slices
  bleiben ❌ bis zum Merge (auch R-SH-2/UC-SH-1 aus dem ersten Slice).
- Zahlen: core 2016 / 0 / 19 (11 neue Tests), plugin 696 / 0 / 0 (8 neue). Lint im Lauf mit
  Test-Wurzeln: 49 Findings (13 VERWAIST, 26 UNBELEGT, 6 MANUELL, 4 `UC_OHNE_REGEL`), UC-SH-2/3 und
  UC-WN-6/7 belegt. Meine „genau vier Altfindings" im Plan waren die docs-only-Sicht — Gate-Zahlen
  immer mit den Test-Wurzeln messen und die Baseline dort benennen.
- Review (Da Dok, ein Lauf): CONCERNS, 0 BUG / 0 HIGH / 0 MEDIUM, sieben LOW. Nachgearbeitet:
  `resultNote` nannte den Grund „another project" auch ohne Projektwechsel — gemessen ist das nie
  erreichbar (`IPath.fromPortableString` kollabiert `./`, `//`, `..`, `resolvedViaNote` prüft selbst
  auf Gleichheit), der dafür gesetzte Guard war ein toter Guard und ist wieder weg, der Pin bleibt
  (AGENTS „a guard that never fires is worse than none"); `deleteIgnoringGone` verschluckte jede
  Absage und fängt jetzt nur die Missing-Entry-Absage; Read und Grep lesen `currentProject` einmal
  in ein lokales `scope`; tautologische Assertion in `deleteBrokenLinkIsDeleted` ersetzt; Pin für
  `eclipseReplaceLines` ergänzt. Bewusst nicht nachgearbeitet: zwei Punkte stehen als ⏳ in
  [open-points.md](open-points.md).
- Docs nachgezogen: Liste in `shared-capabilities.md` (wirkungsloser Existenztest weg, zwei Zeilen für
  `deviatesFromRequest` und `deleteRefusal`). Offen bei Paul: ❓ Reichweite von E5 — wörtlich gelesen
  verdrängt der Satz die Änderungsmeldung von `diskEditFile`, `diskCopyFile`, `diskRenameResource`;
  Jons Vorschlag und die Begründung stehen in [open-points.md](open-points.md).
- Gemessen und gültig: langchain4j antwortet auf eine `void`-`@Tool`-Methode mit `Success`
  (`DefaultToolExecutor.java:346-347`, `null` → `"null"`, Zeile 350); Basis der `disk*`-Familie ist der
  Workspace-Root (`SharedToolsComponent.java:80`), nie ein Projekt; Review-Filter lässt die Shell
  durch (`AiReviewAgent.java:77`), Shell-Bestätigung per Default ungesetzt
  (`ShellApprovalService.java:43-58`).
- Ein Rotbeweis an einem `void`-Werkzeug braucht den echten Executor
  (`AbstractIntegrationTest.modelAnswer`): der Java-Aufruf kompiliert vor der Signaturumstellung nicht
  und zeigt sonst nichts — die beste Dev-Idee des Zyklus, gehört in skill `test-honesty`.
- Uncommittet und nicht Jon gehören: `org.sterl.llmpeon.test/ai-e2e-test/file-delete-tool-test.md`
  (Rest aus Pauls Smoke, gemeldet), `org.sterl.llmpeon/Bildschirmfoto*.heic`,
  `test_project/.classpath` (schreibt jeder PDE-Lauf um — zurücksetzen, nie committen).



## Stand 2027-01-01 — Löschen meldet seinen Blocker, Zeitgrenzen mit Grund

- Branch `feature/shared-delete-capability` (Base main `1c35772a`), Head `f446f898`. Inhalt:
  Löschfähigkeit · Zeitgrenzen · Nähte in `docs/architecture.md` und den AGENTS-Auslösern · ADR-0088/0089 ·
  Wegfall der zweiten javac-Pfade (`plugin-compile.sh`, `gate-core-factory.sh` — Kompilat gegen die
  installierte IDE statt Target-Platform, Gate lief ein nicht mehr existentes `aifactory/`-Modul).
  Pauls eigener Commit `7081098e` hängt auf dem Branch und würde mitgemerged.
  Review und Merge übernimmt Paul — R-SH-2 und UC-SH-1 bleiben bis dahin ❌.
- Löschfähigkeit: `DeleteResult(deleted, found, blocked, cause)`, Abbruch beim ersten Blocker, wirft nie,
  `NoSuchFileException` zählt als gelöscht, Reihenfolge tiefst-zuerst dann Pfad, Read-only-Wiederholung
  vor dem Abbruch. Meldung: `Blocked: <pfad> — AccessDeniedException (deleted 2 of 5 entries under …)`.
  Zwei Mutationen rot bewiesen. Core 2004/0 Fehler/19 skipped, Plugin 688/0/0.
- Zeitgrenzen: 44 Klassen ohne jede Wartezeit verlieren `@Timeout` und Import, 12 Klassen behalten 22
  Grenzen mit Grund-Kommentar im Code. Grund der Regel: der Default-Threadmode ruft nur
  `Thread.interrupt()` und wartet — nicht-unterbrechbarer Code endet nie, die Suite hängt trotzdem
  (`junit-framework#2087`, won't-fix). Echte Wächter bleiben: Latches, Worker, Backoff-Sleep, Kindprozess,
  lokaler HTTP-Server.
- Neues globales Skill `~/.peon/skills/test-seams-and-timeouts` (Zeitgrenzen + Nähte inkl. Jimfs-Grenzen
  und `@TempDir(factory = …)`). Devs zwei Kritikpunkte sind eingearbeitet.
- `docs/architecture.md` hält jetzt die Naht-Regel: ein Helfer mit Seiteneffekten bekommt ein Objekt oder
  einen Wurzel-`Path`; eine Pfad-Zeichenkette überquert die Naht nicht, `base.resolve(Path.of(text))` wirft
  `ProviderMismatchException`.
- Fehlmessung von mir, nicht wiederholen: „19 Klassen, 13 mit 1 s" kam aus einem Grep-Muster `new Thread`,
  das auch `new ThreadSafeMemory()` trifft. Richtig: 58 Klassen mit Grenze, 50 ohne Warten, 24 bei 1 s.
  Inventare brauchen ein Muster mit Klammer und die Entscheidung pro Klasse.
- Dev-Meldung erneut geprüft: seine Aussage „keine `swap-*.xml` entstanden" war falsch — vier Läufe, vier
  Dateien, alle 2004/0/19. Die swap-Datei des laufenden Laufs ist sofort lesbar; erst die benannte
  `history-<uuid>.xml` kommt mit dem nächsten Launch.
- CI-rot aus Inkrement A war ein echtes Konstruktionsproblem, kein CI-Grusel: die Read-only-Wiederholung
  saß in der Schleife und hat eine gespielte Cause der Test-Naht nachträglich geheilt — gemessen: macOS
  kennt die `dos`-Attribut-View nicht (`UnsupportedOperationException`, lokal grün), Linux schon (Datei
  wirklich gelöscht, rot). `576b3cb6` zieht die Wiederholung in den Produktions-Schritt hinein, die Naht
  vertritt jetzt den ganzen Schritt.
- Inkrement C (Jimfs als `@TempDir`-Standard) ist gemessen und verworfen: 26 s gegen 26 s, 0 Gewinn,
  117 rote Tests in 14 Klassen — `ADR-0089`. Behalten: `MemoryPathSeamTest` (Provider-Grenze). Nebenbefund,
  der zählt: eine Given-Schranke auf die `posix`-View hat zwei Rechte-Tests lautlos übersprungen, Suite
  grün, Abdeckung weg. Jeder Ersatz-Default braucht einen Zählvergleich der Skips.


## Stand 2026-12-31 — Kopf-Fläche: eigenes Component statt CSS-Hoffnung

- Ursache benannt und belegt (Details und Quellen: `peon-plan/header-surface-research.md`): ein
  `Label` malt auf cocoa seinen Hintergrund nie, egal ob die Farbe aus CSS oder vom Widget kommt —
  `setBackground` ist laut Javadoc ein Hint, upstream swt#618 und platform.ui#2829 sind offen.
  `INHERIT_FORCE` (`95f2c27d`) konnte deshalb nichts richten; meine Skill-Bulletn von 30.12. waren
  zurückzunehmen (Paul) und sind es auch. Die eigentliche Zeilen-Streichung war übrigens August,
  Commit `47dde5d7` (#118) — zwei Features älter als der Tab-Zyklus, in dem ich sie gesucht habe.
- Gebaut auf `feature/shared-delete-capability`: Codegraph-Icon als malender Button (`b3179950`),
  dann `SurfaceLabel` (`05ef0478`, `181e5573`) — Consumenten Token-Anzeige, Roster-Namen, Divider;
  `Label.…`-Regel aus beiden Sheets raus, `color:` jetzt genau einmal pro Sheet in der generischen
  Regel. Kein Farbenwert in Java, Farb-Literale auch aus dem Javadoc verbannt. Suite 688/0/0,
  Mutationen AC1 und AC4 rot bewiesen.
- **Smoke angenommen (Paul 31.12., hell und dunkel) → R-TABS-13 ✅.** R1 ist damit beantwortet:
  `color:` erreicht den Composite, N1 (Schrift über `EclipseUiUtil`) wird nicht gebaut. Nebenbefund
  von Paul, jetzt in der Regel stehen: die Schrift war in der nativen Label-Zelle zu klein und ist
  jetzt der Workbench-Font. Suite 688/0/0, Lint ohne Befund für UC-TABS.
- Meldungen des Dev gegen den Code prüfen, auch bei grüner Suite — drei falsche Angaben in einem
  Lauf: „`AiAgentStatusWidget` behält Label" (Code: `SurfaceLabel`, Zeile 131), „Push `890c45e3`"
  (existiert nicht, Kopf ist `d4ad33c2`) und „`shared-capabilities.md` liegt unter
  `org.sterl.llmpeon/docs/`" (liegt, wie die Docs sagen, in `org.sterl.llmpeon.core/docs/`).
- Neues Projekt-Skill `swt-surface-components` (Fläche gehört dem, der sie malt; tote Wege mit
  Tickets; Upstream `microsoft/copilot-for-eclipse` `UiUtils`/`swt/DropdownButton.java`).
  AGENTS.md-Punkt ist nur noch der Auslöser.


## Stand 2026-12-30 abends — ein Zweig für alles: Löschen + Kopf-Fläche + Icons

- Paul will einen Zweig pro Smoke, kein Branch-Durcheinander: `feature/shared-delete-capability` ist der
  eine (Base main `1c35772a`), die Kopf-/Icon-Arbeit aus `fix/header-surface-and-icon-themes` ist
  hineingemermt, der alte Zweig weg. `CHANGELOG.md` trägt jetzt eine Sektion `## [Unreleased]` —
  die erfundene `2.21.2`-Überschrift ist gestrichen, Versionen setzt Paul.
- Inhalt: `shared.FileUtils.deleteRecursively` als eine Fähigkeit mit Restmeldung (Commits `a14b8b25`,
  `2734c422`, `66952bdf`, Nacharbeit `2c254e3e`), dazu Kopf-Fläche, Icon-Paare und CSS-Wache.
  Gates nach dem Merge neu laufen lassen (Zahlen unten im älteren Abschnitt sind die vor dem Merge).
  R-SH-2 ✅, UC-SH-1 ✅ (beidseitig Marker), R-SH-1 bleibt ❌ — die Liste wird weiter umgangen.
- Review war REJECTED (3 BUG), alle nachgearbeitet: Wurf der Fähigkeit hätte in `closeTab` ein
  `CTabItem` hinterlassen; Walk-Fehler ohne Test und kam als `UncheckedIOException` durch die eigene
  Meldung; Read-only-Erholung hätte auf Windows die Rechte eines blockierten Verzeichnisses gesenkt.
  Lehrensatz für Pläne: ein neuer Wurf einer geteilten Fähigkeit braucht den Consumer-Pfad mit.
- #198: Reproduktion gebaut und bewiesen (`ToolServiceTruncatedCompactCallTest`, Commit `972c3417`,
  Core-Suite 2001/0/0/19): abgeschnittene Tool-Argumente scheitern vor dem Methodenaufruf, die
  Tool-Methode läuft nie, die Memory bleibt voll — Pauls grüne Zeile war die Handover-Zeile, nicht
  der Fehlschlag (Type.AI statt Type.PROBLEM). Fix-Optionen (1) Salvage und (2) ehrliche
  Fehlermeldung bleiben ❓ offen, (3) Handover-Formgrenze hat Paul selbst gesetzt. Details:
  [open-points.md](open-points.md) im #198-Punkt.
- Kopf-Grau, Irrtum von 30.12. (von Paul am 31.12. korrigiert): `INHERIT_FORCE` an den drei
  Kopf-Composites (`95f2c27d`) hat nichts gerichtet — siehe Stand 2026-12-31.

## Stand 2026-12-30 nachmittags — Tabs sind auf main, neuer Zweig: Kopf-Fläche und Icon-Themen

- PR #200 ist auf main (Squash `1c35772a`), der Zweig ist weg (lokal und remote). main enthält damit
  die Tab-Reparaturen, den Browser-Engine-Skip in den Tests und alle Docs des Zyklus. Tag `2.21.1`
  steht bei Paul; Tag `2.21.0` (`8b307b1f`) war ohne Tabs.
- Statusmarker des Zyklus auf main: R-TABS-4, -7, -8, -9, -10, -11, -12 ✅ und R-SC-1 ✅; R-TABS-2 🚧,
  weil Paul den UserContext dem Tab gibt (einer pro Tab, nur der aktive Tab reagiert auf
  Workspace-Events) — entschieden, nicht gebaut, steht als 🔒 im Open-Abschnitt von
  [chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md).
- CI steht wieder grün: `SwtUi.assumeBrowserEngineAvailable()` überspringt die Panel-Tests auf einer
  Maschine ohne Browser-Engine. Weg A („WebKitGTK in den Runner") ist nach Pauls Einwand verworfen —
  kein Test liest etwas aus dem Browser. Nachfolger in [open-points.md](open-points.md): Seam fürs
  Chat-Widget (elf Methoden, Stub statt Browser, Tests werden schneller) und die Produktregel
  „keine Engine → lesbare Meldung statt kaputter View".
- Neuer Zweig `fix/header-surface-and-icon-themes` (Base main), drei Commits `0632a9e3`, `f9f697f6`,
  `8d5adfca`, Suite 686/686 F0 E0 S0, beide Mutationen rot bewiesen:
  1. Der Tab-Composite trägt die Kopf-CSS-Class — der gemessene graue Rahmen um Kopf und Chat
     (Kontrast 22 hell / 39 dunkel) ist damit weg; `WidgetCss.applyCssClass(Control, String)` ist der
     eine Helfer (vorher 19 mal `setData(WidgetCss.CSS_CLASS_NAME_KEY, …)`).
  2. `clear_dark.svg` und `microphone_dark.svg` neu, Theme-Wahl bleibt die eine Weiche
     `ImageUtil.loadImage(Widget, Icon)`. `think.svg` (nur `fragment.e4xmi`) und die unbenutzte
     `microphone-2.svg` bleiben ohne Paar.
  3. Der Test dazu (`HeaderSurfaceAndIconThemeTest`) ist am 30.12. abends halbiert: die
     Oberflächen-Hälfte ist gelöscht — sie pinnte „die CSS-Klasse ist gesetzt", nicht die Fläche, und
     blieb grün, während der Kopf grau blieb. Die Icon-Hälfte bleibt als `IconThemePairTest`.
     UC-TABS-15 ist aus [chat-tabs.md](../org.sterl.llmpeon/docs/tabs/chat-tabs.md) genommen:
     Optik ist keine Test-Regel (Paul 30.12.).
  Abweichung vom Auftrag, von Jon geprüft und übernommen: nicht die dunkle, die helle CSS-Regel für
  das Eingabefeld war tot (Selektor mit `-styled-text`-Suffix, den kein Widget trägt) — fixed ist die
  helle Regel, beide Sheets haben jetzt dieselbe Selektor-Menge.
- Doubletten-Sweep (read-only, Paul-Auftrag): `peon-plan/shared-functions-sweep.md` (untracked).
  Die Liste in [shared-capabilities.md](../org.sterl.llmpeon.core/docs/shared-capabilities.md) ist
  nachgezogen: vier neue Fähigkeiten (Ganzen Datei-Text lesen/schreiben · Workspace-API als eigene
  Fähigkeit · atomar ersetzen · Namen-Matching) plus „Pfad vergleichbar machen" und „Zeilentrenner
  halten", MB-Zweig und Nachweis-Satz beim RAM-Cache. Commons-io kommt nicht rein —
  `FileUtils.deleteDirectory` verschluckt den ersten Fehler statt die Reste zu nennen (Auftrag von
  R-SH-2) und eine Fremd-Bundle im p2-Repo ist genau der Issue-#142-Pfad; die Randfälle aus
  Abschnitt 10 des Berichts übernimmt unsere eigene Implementierung.
- Linter-Nebenbefund, noch nicht repariert: `write-path-validator.md` meldet `UC_OHNE_REGEL` für
  UC-WPV-1..4, weil die Regeln dort `R1…R8` heißen und nicht `R-WPV-n`. Regel-IDs sind nicht gelistet
  (der Linter kennt nur UC-IDs), aber das Schema passt nicht zur Konvention — Umbenennung gehört in
  den nächsten Zyklus, der die Datei anfasst, inklusive der Querverweise auf `R6`/`R8`.
- Wartet auf Pauls Blick auf dem Zweig: Kopf-Fläche hell und dunkel (seit `95f2c27d` erben die
  Kopf-Composites, oberster Abschnitt), Clear- und Mikrofon-Icon im dunklen Theme, Chat-Eingabefeld im
  hellen Theme. Danach Flip R-TABS-13, CHANGELOG-Fassung.
- #198 analysiert (30.12., Log + Code belegt, nichts gebaut): der `compactSession`-Aufruf kam
  abgeschnitten an, der Parse-Fehler liegt vor dem Methodenaufruf — das Tool lief nie, es gab nichts
  zu leeren. Drei Fix-Optionen stehen als ❓ in [open-points.md](open-points.md); Paul entscheidet.

## Tickets zum Tab-Thema (GitHub, 30.12. — Paul hat sie angelegt, Jon aus den Docs ergänzt)

- Eltern-Feature #190 (In review, vier Sub-Issues): #205 UserContext pro Tab (= die 🔒-Entscheidung
  im Doc, noch nicht gebaut), #204 Pin mit dem Tab speichern, #202 Codegraph pro Tab-Projekt,
  #203 geteilter MCP-Satz (= R-SC-2, geparkt). Bau-Reihenfolge-Vorschlag von Jon: 205 → dann 202 und
  204 darauf, 203 unabhängig.
- README hat einen Abschnitt „Chat tabs are beta" mit den bekannten Grenzen und den Ticket-Links;
  Tabs gelten erst mit `3.0.0` als fertig. Sprache: Skills und Code englisch, docs deutsch
  (Paul 30.12., memory-Regel) — die Projekt-Skills enthalten noch deutsche Passagen, Übersetzung ist
  ein eigener kleiner Auftrag.

## Nächste Schritte

1. Paul: Squash auf main + Tag `2.21.1`, Branch danach lokal und remote löschen (#80/#82).
   `CHANGELOG.md` 2.21.1 ist englisch und gegenlesen; die Zeile „workspace context stays shared" ist
   raus, weil sie das überholte Verhalten bewirbt.
2. Paul: Smoke der neuen Werkzeug-Antworten auf dem Branch (ein Link ins Leere löscht, die Basis wird
   verweigert, eine relative Eingabe antwortet `resolved via …`) und Squash beider Slices auf main.
   Danach setzt Jon die Marker des Zyklus auf ✅ — R-SH-2/UC-SH-1, R-SH-3/UC-SH-2, R-SH-4/UC-SH-3,
   E5 und `diskDeleteFile`, R-WN-6/UC-WN-6, R-WN-7/UC-WN-7 — Lint-Gate vorher. Vorher entscheidet Paul
   die ❓ Reichweite von E5 in [open-points.md](open-points.md). C ist gemessen verworfen (`ADR-0089`),
   R-SH-1 bleibt ❌ — die Liste wird Fähigkeit für Fähigkeit gezogen. Offen auf Paul:
   `timeout-minutes` am CI-Job und der ⏳-Punkt zur ApiRetry-Zeitgrenze.
3. Story „UserContext pro Tab" (vorher drei offene Kanten klären, stehen im Doc: Startprojekt eines
   neuen Tabs, Kontext eines Tabs mit laufendem Turn, Bedeutung des Pins pro Tab) — Arch-Doc
   `chat-tabs-architektur.md` ist noch auf der Fenster-Version und muss mit.
4. `feature-after-main`: Closure-Gate statt Jar-Ausschluss und langchain4j-Bump
   (`peon-plan/dependency-gate-analysis.md`, untracked).
5. R-SC-2 / core R-LANE-4 (geteilter MCP-Satz pro Fenster) als eigener Zyklus.
6. R-PI7 in `docs/pipeline.md` bleibt ❌: Beweis braucht den PR-Lauf aus `ci/artifact-retention`.
7. O-MEM-1 (core `MemoryStore`): Dialog-Naht `read`/`forget(slot)` muss unverändert bleiben; dort gehört
   auch der geteilte `AbstractTool.monitor`-Fall hin (open-points ❓).
8. Paul will Feedback zu `docs/pull_request_template.md` — vier Punkte sind eingetragen
   (UC-Marker am Test, keine Beweise im Doc, ✅ setzt nur der PO, englisches CHANGELOG + Branch von
   main). Datei ist noch untracked; er entscheidet, ob sie ins Repo kommt.

## Fallstricke

- Der GitHub-Runner hat kein WebKitGTK: jeder Test, der einen echten `ChatSessionPanel` baut, braucht
  den Engine-Skip. Ein neuer UI-Test, der das Panel außerhalb der vier bekannten Klassen baut, läuft
  dort sonst in ERROR — `SwtUi.assumeBrowserEngineAvailable()` ist die einzige Stelle, die das weiß.
- Eine Exception aus einem SWT-`DisposeListener` läuft in den Display-Handler des WindowBuilders und
  berührt unseren Frame nie: ein `catch` an der Teardown-Stelle firet nicht, die Mutation ist ein
  äquivalenter Mutant. Guard-vs-catch ist im PDE-Harness nicht entscheidbar (gemessen 30.12., ⏳ in
  open-points) — die Regel hält dort die Codestelle.
- Zwei Text-Quellen, die dasselbe versprechen (Produzent-Wortmeldung + Matcher/Regex/Prompt-Text)
  brauchen einen Drift-Test gegeneinander; abgeschrieben Test-Text ist grün, während die Produktion
  driften kann. Restfall: `McpConnectionServiceTest:1787-1800` (⏳).
- Geteilter Zustand plus N Kopien ist derselbe Fehler in zwei Kleidern: Memory-Store (ADR-0087),
  Projektbindung, Codegraph-Verbindung. Vor jeder neuen geteilten Instanz fragen: wem gehört der
  Zustand, und wer löst ihn beim Schließen wieder?
- `ADR-0069` gilt weiter: nur der Owner schließt eine MCP-Verbindung, und zwar zuletzt. Ein Tab, der
  `disconnect()` statt `detach()` ruft, killt die Verbindung der anderen Tabs.
- Ein UI-Wait im PDE-Test muss `display.readAndDispatch()` drainieren — `Thread.sleep`-Poll sieht
  Job-Updates nie (Skill `peon-build-test`). Die JUnit-History des Volllaufs erscheint erst beim
  nächsten Launch, und der Header `ignored="0"` bleibt stehen, auch wenn `Assume`-Skips da sind —
  gezählt wird in den `<skipped>`-Nodes.
- Restore arbeitet auf Verzeichnissen, nicht auf einer Tab-Liste: ein Tab ohne Nachricht hat kein
  Verzeichnis und ist beim nächsten Start weg (absichtlich, 🔒 30.12.).
- `nextIds` reserviert nichts; IDs ziehen → sofort in EINEM Schreibvorgang schreiben. Präfix `SC` belegt
  bis R-SC-2/UC-SC-2, `TABS` bis R-TABS-12/UC-TABS-14. Überlappende `docRoots` (`tabs` plus Parent)
  melden jede ID falsch als `DOPPELT_DEFINIERT` — das ist der Aufruf, nicht die Docs. Docs-Root für
  `nextIds`/Lint ist die Repo-Wurzel, `docRoots` relativ dazu.
- `eclipse*`-Tools brauchen `/llmpeon-parent/...`; Disk-Pfade → `disk*`-Tools. Jon schreibt keine
  Nicht-Doc-Dateien (Icons/Code immer über Dev, Plan-Datei über Plan-Agent).
- Jeder PDE-/Maven-Lauf schreibt `test_project/.classpath` um — zurücksetzen, nie committen.
  `peon-plan/**` nie committen. Fremd veränderte Dateien ungeklärt lassen und melden:
  `.agents/skills/competitor-tool-audit/SKILL.md`.

## Ablagen

- [open-points.md](open-points.md) · [resolved-points.md](resolved-points.md) · [open-to-discuss.md](open-to-discuss.md)
- Modul-Indexen: [Core](../org.sterl.llmpeon.core/docs/index.md), [Plugin](../org.sterl.llmpeon/docs/index.md),
  Theme [tabs/index.md](../org.sterl.llmpeon/docs/tabs/index.md)
- Arbeitsdateien (untracked, nach dem Aufräumen am 31.12.): `peon-plan/shared-functions-sweep.md`
  (Doppeltaten-Jagd, R-SH-1 ist offen) und `peon-plan/archive/` — erledigte Pläne, Notizen und
  Research, zuletzt `2026-12-31-header-surface-research.md` mit den SWT-Quellen und den abgelehnten
  Wegen. Frühere Namen dieser Liste sind weg: `chat-tabs-smoke-defects`, `token-header-background`,
  `browser-engine-skip-task`, `old-design-multiple-tabs-paul-and-jon` (am 31.12. gelöscht oder nach
  `archive/`), `pr-195-multi-chat-tabs`, `pr-196-agent-memory`, `mcp-review`,
  `dependency-gate-analysis` (vorher schon nicht mehr im Verzeichnis).
