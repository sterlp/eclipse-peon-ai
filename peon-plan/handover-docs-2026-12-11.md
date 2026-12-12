# Handover an Jon: Target-Bump 2026-09 + Provider-Docs

Status: 🚧 gebaut und grün, nichts committet, keine Push-Autorisierung.
Branch: `story/target-2026-09` (von `main` @ `e49fa210`).
Pauls Reihenfolge: Docs säubern ✅, dann mit ihm "clean der docs", Commit nur auf Ansage.

## 1. Auslöser und PO-Hintergrund

- Auslöser war ein roter Test: `EclipseCodeNavigationToolTest.findReferencesWithoutSourceLine`
  (UC-OD-14, org.sterl.llmpeon.core/docs/tool-output-disclosure.md:189,226 markieren R-OD-10 /
  UC-OD-14 ✅, obwohl der Test schon im Commit `e49fa210` rot war — Doc-Behauptung ohne grünes Gate).
- Ursache ist ein Upstream-Bug, kein Peon-Bug: eclipse-jdt/eclipse.jdt.core#5188, NPE
  `FieldBinding.getAnnotations() … "field" is null` in `ProblemReporter.previewAPIUsed`. Fix PR #5212
  (merged 2026-07-22), steckt in jdt.core 3.47 = Eclipse 2026-09. Kein Maintenance-Backport
  (GitHub-Suche nach Referenzen auf #5188 liefert genau einen Treffer).
- Bewusst verworfen: ein eigener Null-Check (Zeile liegt in einer fremden p2-Binary) und ein
  `Fragment-Host: org.eclipse.jdt.core`-Fork (würde einen JDT-Interna-Fork in unser Update-Site
  bringen). JDT-Prefs/Compliance im Fixture hilft nicht: die Feature-Extraktion läuft VOR der
  Severity-Filterung.
- Pauls Entscheidung dazu: Target hoch statt JDT zu patchen.
- WIDERSPRUCH ZUR AKTUELLEN ADR-LAGE, Jon muss das entscheiden: ADR-0044, Addendum 2026-10-06,
  sagt explizit "Target-Platform 2026-09 → 2025-12" nach dem Prinzip "gegen die älteste
  unterstützte Platform bauen". Der Bump dreht genau das. Ohne Gegenstück in den ADRs wiederspricht
  sich das Repo und der nächste Agent stellt 2025-12 wieder her. Vorschlag: ADR-0081
  "Target-Platform 2026-09 (JDT #5188)", das nur die Target-Wahl des Addendums aufhebt, die
  abgesenkten Floors aber bestätigt (siehe 3).

## 2. Was geändert ist

Code / Build (1 Zeile):
- `releng/llmpeon-target/llmpeon.target:6` → `https://download.eclipse.org/releases/2026-09`.
  Einzige Stelle im Build, die einen Train nennt.

User-Docs:
- README.md: neuer Abschnitt `### Eclipse version` unter `## Installation` (2026-09 gebaut und
  getestet, 2025-12 funktioniert formal, Referenzsuche ist die eine Ausnahme, Link auf #5188 und
  Troubleshooting-Anker). Requirements-Punkt :174 verlinkt jetzt den Abschnitt statt zu duplizieren.
- README.md: `## Configuration` — LM-Studio- und Gemini-Screenshot-Blöcke raus, ein OpenAI-Beispiel
  (`homepage/src/assets/open-ai-setup.png`, neu und UNTRACKED, muss mit `git add`). Provider-Tabelle
  jetzt alle neun Provider mit Dropdown-Label und korrigierten URLs.
- homepage/src/index.md, homepage/src/setup/installation.md: je ein `::: info Eclipse 2026-09`-Callout.
- homepage/src/setup/troubleshooting.md: neuer Abschnitt `## Reference search fails on Eclipse older
  than 2026-09` (Symptom, Ursache, Fix, und dass kein Peon-Release das auf älteren IDEs umgeht).
- homepage/src/setup/configuration.md: zwei neue Provider-Abschnitte (`### OpenAI-Official (Azure
  Foundry)`, `### Anthropic Claude`), Provider-Werte auf Enum + Dropdown-Label gebracht, GitHub-Models-
  Base-URL von `models.inference.ai.azure.com` auf `https://models.github.ai/inference` korrigiert,
  Copilot-URL auf `https://api.githubcopilot.com` präzisiert, URL-Bulletpunkt :18 nennt jetzt auch
  OpenAI-Official.
- homepage/src/setup/installation.md: LM-Studio-/Gemini-Abschnitt → `## OpenAI` mit Screenshot und
  Models/Keys-Links.
- Train-Text auf 2026-09: index.md, setup/installation.md, development/building.md,
  development/architecture.md.
- Qwen-Anzeigeregeln (Paul: in Docs "Qwen 3.8"): README `qwen2.5-coder` → `qwen3.8-27b`,
  configuration.md Ollama-Zeile ebenso, index.md `qwen3-coder` gestrichen, configuration.md:215
  "Qwen 3.x" → "Qwen 3.8".

Arbeitsverzeichnis, NICHT von mir (bei einem Commit behandeln wie angesprochen):
- Paul: `homepage/src/assets/open-ai-setup.png` (neu), `example.png` ersetzt,
  `google-gemini.png` + `lm-studio-setup.png` gelöscht, `homepage/package-lock.json`
  (nur vier `"peer": true`-Zeilen), `EclipseCodeNavigationToolTest.java` Timeouts 60s/120s → 30s.
- Von mir wiederhergestellt: die Zeile `- [ ] Git Tool - Dedicated git operations …` im README war
  im Working Tree verschwunden; im Code existiert kein Git-Tool (Suche über core + Plugin findet nur
  Github*Provider), die Zeile dokumentiert also eine echte offene Lücke.

## 3. Fakten, die du nicht nochmal suchen sollst

- Dropdown-Labels und Reihenfolge: org.sterl.llmpeon/src/org/sterl/llmpeon/parts/config/widgets/
  ModelConfigWidget.java:59-68. Enum-Reihenfolge (AiProvider.java:14-22) ist eine andere — die
  README-Tabelle folgt bewusst dem Dropdown, weil Nutzer dort das Label sehen.
- URL-Pflicht (kein Built-in, Fehler *No base URL configured — open Window > Preferences > Peon AI*):
  OPEN_AI und OPEN_AI_OFFICIAL (LlmProvider.java:30-46). Built-in: Ollama
  `http://localhost:11434`, LM Studio `http://localhost:1234/v1`, GITHUB_MODELS
  `https://models.github.ai/inference`, GITHUB_COPILOT `https://api.githubcopilot.com`.
- GOOGLE_GEMINI und MISTRAL ignorieren die URL für den Chat (Vendor-Endpoint ist hart gesetzt);
  die URL wirkt bei denen nur als Voice-Fallback (VoicePreferenceView: "empty = use main provider
  URL"). Voice-Hinweis steht an einer Stelle: configuration.md Mistral-Zeile.
- Anthropic: URL wird für den Chat benutzt, wenn gesetzt (AnthropicProvider.java:33-35); die
  Modellliste kommt immer von `https://api.anthropic.com/v1/models` (:23, :68-76).
- MANIFEST-Minima sind weiterhin auf 2025-12 (org.sterl.llmpeon/META-INF/MANIFEST.MF:25 u. a.) —
  das ist der Grund, warum "2025-12 sollte funktionieren" belegbar ist und nicht nur höflich.
- Update-Site shippt bewusst keine Platform-Closure (releng/llmpeon-update-site/pom.xml:25, #142).

## 4. Gate

- `mvn -B -pl releng/llmpeon-target,org.sterl.llmpeon -am package -DskipTests` → SUCCESS.
- `mvn -B -pl releng/llmpeon-target,org.sterl.llmpeon,org.sterl.llmpeon.test -am verify` → SUCCESS:
  Core Surefire 1782/0/0/0, Plugin Tycho 500/0/0 (67 skipped), `EclipseCodeNavigationToolTest` 8/0/0
  mit `findReferencesWithoutSourceLine` grün in 10,478 s.
- Beweis der Ursache: `org.sterl.llmpeon.test/target/work/configuration/config.ini` löst jetzt
  `org.eclipse.jdt.core/3.47.0.v20260828-1141` (vorher 3.44.0.v20251118-1842).
- Seit dem grünen Lauf ist nur Markdown geändert — kein neues Gate nötig. UC-Marker sieht dieser
  Zyklus keine vor, deshalb kein lintDocsAndTests.
- ⏳ Offene Gate-Lücke: Pauls Timeouts 30s in EclipseCodeNavigationToolTest sind nicht gefahren.
  Der findReferences-Test braucht 10,5 s, die Klasse sollte einmal laufen, bevor wir committen.
- Absichtlich nicht gefahren: `npm run docs:build` (bekannter esbuild-Hang auf diesem macOS).
  Ersatz: Skriptcheck über alle md — keine Orphan-Seiten, keine toten internen Links, keine
  fehlenden Bildreferenzen, Anker gegen Überschriften geprüft.
- CHANGELOG bewusst leer gelassen (Konvention: wird beim Release-Cut geschrieben).

## 5. Entscheidungen, die bei Jon liegen

1. ADR-0081 für den Bump (siehe 1) — ich schreibe sie auf Ansage.
2. Update-Site-URL: README:81, index.md:41, installation.md:32 sagen
   `https://sterlp.github.io/eclipse-peon-ai/`; ADR-0072 führt die p2-Pfad-Verifikation auf
   peon-ai-4e.sterl.org als Open Point. Von diesem Rechner nicht messbar (curl hängt an einem Proxy,
   selbst gelieferte Assets kommen als 404 zurück). Bitte live prüfen, dann einheitlich nachziehen.
3. `.vitepress/config.ts:14` zeigt auf `/assets/logo.png` — die Datei existiert im Repo nirgends
   (kein logo.png in src/assets, kein public-Ordner). Auf der live gerenderten Seite ist das Nav-Logo
   eine 404-Bildquelle. Braucht ein Bild von Paul.
4. Vier ungenutzte Bilder in homepage/src/assets: `add-selected-text-added.png`,
   `add-selected-text-start.png`, `lm studio set token count.png`, `lm-studio-qwen3_6.png`.
5. Code-Fund außerhalb des Doc-Scopes, nichts geändert: EclipseCodeNavigationTool.java:218-220 wirft
   jeden Suchfehler als `RuntimeException("Reference search failed: " + e.getMessage())` und leakt
   damit JDT-Interna ins Modell; EclipseCodeNavigationTool.java:196-198 antwortet "No references
   found", wenn JDT nach einem verschluckten Fehler null Matches liefert — False Negative im Sinne
   der AGENTS.md-Regel "A tool must never lie about a limit". Needs Paul.
6. Pauls Eclipse-IDE: nach seinem Eclipse-Update muss die Target-Platform in PDE neu geladen werden.
   Ob die laufende IDE schon auf 2026-09 steht, ist nicht verifiziert
   (`org.eclipse.pde.core.prefs` nicht unter `/Users/sterlp/eclipse-workspace/.metadata/.settings/`).
7. Der Präferenzen-Pfad ist in Docs und Code dreifach verschieden. Ist gemäß
   org.sterl.llmpeon/plugin.xml:15-46: `Window > Preferences > AI Peon` mit den Unterseiten
   `Peon configuration`, `Peon expert configuration`, `Peon MCP configuration`,
   `Peon voice configuration`.
   - README:94 und README:150 sagen `Window > Preferences > Peon AI` — falscher Kategoriename.
   - homepage-Docs sagen `AI Peon > Peon Configuration` (5 Stellen) — Großschreibungweichung
     gegenüber `Peon configuration`; `Peon Advanced Configuration`
     (advanced-configuration.md:7) heißt registriert `Peon expert configuration`.
   - User-sichtbare Strings im Code: AIChatView.java:612 und LlmProvider.java:44
     ("… open Window > Preferences > Peon AI"), StatusLineWidget.java:100
     ("Preferences > AI Peon MCP"). ProviderBaseUrlTest.java:73,77 prüft nur
     `hasMessageContaining("No base URL configured")` — der Pfad-Suffix ist also ohne Testbruch
     korrigierbar.
   - Doku-Seite: configuration.md:18 zitiert den Laufzeit-String wörtlich; wenn der Code korrigiert
     wird, muss das Zitat im selben Zyklus mit. Vorschlag: Docs sofort auf den registrierten Pfad
     bringen, Code-Strings mit Pauls Segen (user-sichtbarer Text, kein Testzwang).

## 6. Commit-Vorschlag (nur auf explizite Ansage)

- A — target bump: `releng/llmpeon-target/llmpeon.target`, `homepage/src/index.md`,
  `homepage/src/setup/installation.md`, `homepage/src/development/building.md`,
  `homepage/src/development/architecture.md`, `homepage/src/setup/troubleshooting.md`.
  Nachricht: `Eclipse target platform 2026-09 (JDT #5188)` + Gate-Zeilen.
- B — provider docs: `README.md`, `homepage/src/setup/configuration.md`,
  `homepage/src/setup/installation.md` (Anteil Provider-Beispiele), `homepage/src/index.md`,
  `homepage/src/assets/open-ai-setup.png` (neu, `git add`), die beiden gelöschten PNGs.
  `homepage/package-lock.json` und `EclipseCodeNavigationToolTest.java` nur mit ausdrücklicher Freigabe.
- Trailer: `Assisted-by: Peon AI`, kein `Co-Authored-By`, kein Modellname.
- Da installation.md und index.md in beiden Gruppen stecken: entweder ein Commit, oder B vor A mit
  sauberer Patch-Trennung — bitte entscheiden, bevor der erste Commit fällt.
