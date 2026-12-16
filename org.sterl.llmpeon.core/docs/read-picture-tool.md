---
idPrefix: RP
---
# Read Picture Tool — `diskReadPicture` · `eclipseReadPicture`

**Technische Heimat:** core `org.sterl.llmpeon.tool` (Disk-Tool, geteilte Bild-Logik + Memory-Sequenz),
plugin `org.sterl.llmpeon` (`eclipse*`-Variante). Eine Feature-Doc für beide Familien (Parität wie
[read-tools.md](read-tools.md)). Architektur: [read-picture-tool-architektur.md](read-picture-tool-architektur.md).

**Status:** ✅ done (R-RP-1..8 2026-11-03, Paul-Smoke ✅; R-RP-9 Verkleinern 2026-12-15, Smoke offen)

**Ziel:** Ein Agent kann sich ein Bild **anschauen** — Screenshot, UI-Test-Ergebnis, Diagramm —
indem er es per Tool lädt. Das Modell bekommt das Bild selbst, nicht nur eine Beschreibung.

## Business Rules

### R-RP-1 — Das Bild kommt als User-Message nach dem Tool-Result, ein Pfad für alle Provider ✅

**SOLL:** Ein erfolgreicher Aufruf von `diskReadPicture` / `eclipseReadPicture` legt im Agent-Memory
genau diese Sequenz an:

1. **Tool-Result (nur Text):** `📷 <Pfad der Familie, R-RP-7> (<Größe in KB>) — picture follows in the next user message`.
2. **Synthetische AI-Message** — wie das bestehende `ok`-Muster des Memory, damit auf ein
   Tool-Result nie direkt eine User-Message folgt.
3. **User-Message** mit getaggtem Kopf (Absender = Tool, Pfad) und dem Bild als Bild-Content.

Mehrere Tool-Results einer Runde bleiben lückenlos hinter der Tool-Call-Anfrage; die Bild-Sequenz
(2+3) wird **nach allen** Results der Runde angehängt, bei mehreren Bildern eine User-Message je Bild
in Aufruf-Reihenfolge.

**WEIL:** Bild-Content im Tool-Result nehmen nur Anthropic, Gemini und die OpenAI-Responses-API an;
OpenAI-Chat-Completions (auch LM Studio, Copilot), Ollama und Mistral lehnen ihn ab (geprüft
langchain4j 1.22.0 und `main` 1.24-SNAPSHOT — ein Update hilft nicht). Bild-Content in einer
User-Message verstehen alle. Eine Sequenz, die für jeden Provider gültig ist, vergiftet das Memory
auch bei einem Provider-/Modellwechsel nicht und bleibt für Persistenz und Compact eine
Standard-Message. Der Provider-Weg (Bild kanonisch im Tool-Result + Umformung je Provider beim
Senden, wie im Agent *pi*) wurde als zu groß für den Nutzen verworfen.

#### UC-RP-1 — Bild auf Ollama ansehen
GIVEN Dev läuft auf Ollama WHEN er `diskReadPicture("ui/login.png")` aufruft THEN steht im Memory
Tool-Result(Text) → AI-Message → User-Message(Kopf + Bild) AND der nächste Request ist gültig.

#### UC-RP-2 — Bild in einer gemischten Runde
GIVEN eine Runde mit `diskGrepFiles`, `diskReadPicture(a.png)`, `diskReadFile` WHEN ausgeführt THEN
folgen alle drei Tool-Results lückenlos auf die Tool-Call-Anfrage AND erst danach AI-Message →
User-Message(a.png).

### R-RP-2 — Formate und Größen-Cap 4 MB: ehrlich abgelehnt, nie verkleinert ✅

- **Formate:** `png`, `jpg`, `jpeg`, `gif`, `webp` — erkannt an der Dateiendung (case-insensitive),
  MIME-Typ daraus abgeleitet.
- **Cap:** Datei-Bytes **> 4 MB** → kein Bild, nur Text-Result
  `picture too large: <x.x> MB, max 4 MB — <Pfad>`. Genau 4 MB ist erlaubt.
- Bis **3 MB** geht das Bild unverändert (base64) raus; darüber verkleinert R-RP-9 es vorher. Immer mit
  Detail-Level **HIGH** (sonst verkleinert z. B. OpenAI/Copilot auf 512 px und ein Screenshot ist unlesbar).
- Der Cap gilt für das, was ans Modell geht (nach R-RP-9).
- **WEIL:** Provider lehnen große Bilder ab (Anthropic ~5 MB je Bild); ein zu großes Bild im Memory
  würde jeden Folge-Request scheitern lassen. Ehrlich ablehnen ist billiger als ein vergiftetes Memory.

#### UC-RP-3 — Zu großes Bild
GIVEN `big.png` hat 7 MB WHEN `diskReadPicture` THEN Text-Result `picture too large: 7.0 MB, max 4 MB — <Pfad>`
AND kein Bild im Memory. GIVEN genau 4 MB THEN wird es geladen.

### R-RP-3 — Fehlerfälle: nur Text-Result, keine Bild-Sequenz ✅

Datei fehlt, Endung nicht unterstützt, zu groß (R-RP-2), Lesefehler → **ein** Text-Result mit klarem
Grund; **keine** AI-/User-Message wird angehängt. Nicht unterstützt:
`unsupported picture type: .<ext> (png, jpg, jpeg, gif, webp) — <Pfad>`. Pfad-Auflösung und -Fehler wie bei
`diskReadFile` bzw. `eclipseReadFile` (gleicher Scope, gleiche Meldungen).

#### UC-RP-4 — Falscher Typ / fehlende Datei
GIVEN `notes.txt` WHEN `diskReadPicture` THEN `unsupported picture type: .txt (png, jpg, jpeg, gif, webp) — <Pfad>`
AND keine Bild-Sequenz. GIVEN Datei fehlt THEN dieselbe Meldung wie `diskReadFile`, keine Bild-Sequenz.
(`eclipseReadPicture` löst nur den Pfad auf und delegiert an denselben Core-Weg — automatisiert wird
nur die Disk-Seite getestet, Paul 2026-11-03.)

### R-RP-4 — Compact entfernt das Bild, Platzhalter statt Bild ✅

Beim Compact wird jedes Bild durch den Text `[picture removed for compact: <Pfad>]` ersetzt; der
Compressor bekommt nie Bild-Bytes und kein Bild überlebt einen Compact. Ein Bild aus derselben Runde
wie ein `compactSession`-Aufruf wird erst **nach** dem Compact angehängt und bleibt also sichtbar.
Der Platzhalter bleibt auch erhalten, wenn der Compact stufenweise kürzen muss. Ein automatischer
Compact direkt nach der Bild-Runde entfernt das Bild ebenfalls — der Platzhalter sagt dem Agenten,
dass er es erneut laden kann. Die Kontext-Schätzung zählt
ein Bild pauschal mit **1.600 Tokens** (4.800 Zeichen bei chars/3), nicht mit 0 und nicht mit der
base64-Länge.

#### UC-RP-5 — Compact
GIVEN Memory mit Bild-User-Message WHEN Compact THEN Compressor-Input enthält
`[picture removed for compact: <Pfad>]` und kein Bild AND nach dem Compact ist kein Bild im Memory.

### R-RP-5 — History-Datei behält das Bild, Restore zeigt es wieder ✅

Die Bild-User-Message wird wie jede Message in die Agent-History angehängt (base64 inline, Codec
von langchain4j). Nach Neustart/Restore sieht der Agent das Bild wieder — bis zum nächsten Compact
(R-RP-4). Der Cap aus R-RP-2 begrenzt die Zeilengröße.

#### UC-RP-6 — Restore
GIVEN Agent-History mit Bild-User-Message WHEN Restore THEN steht die User-Message mit identischem
Bild-Content wieder im Memory.

### R-RP-6 — Beide Familien, gleiche Agenten wie die Read-Tools ✅

`diskReadPicture` hat jeder Agent, der `diskReadFile` hat; `eclipseReadPicture` jeder, der
`eclipseReadFile` hat (auch Search und Review) — lesend, kein Write-Validator. Gleiches Verhalten,
gleiche Meldungen, eine geteilte Implementierung im core.

#### UC-RP-7 — Tool-Zuordnung
GIVEN Agent hat `diskReadFile` / `eclipseReadFile` THEN hat er auch `diskReadPicture` /
`eclipseReadPicture`; GIVEN Agent ohne die Read-Familie THEN auch ohne das Picture-Tool.
(Automatisiert für die Disk-Familie; die Eclipse-Methode sitzt in derselben Klasse wie
`eclipseReadFile` und wird damit identisch zugeordnet.)

### R-RP-7 — Jede Familie nennt ihren eigenen Pfad-Dialekt ✅

`eclipseReadPicture` nennt **überall** den Workspace-Pfad (`/projekt/pfad`), `diskReadPicture` den
absoluten Disk-Pfad: im Tool-Result, im Bild-Kopf, im Compact-Platzhalter und in den Fehlermeldungen
(R-RP-2/3). **WEIL:** Eine Familie spricht einen Pfad-Dialekt
([eclipse-read-tools.md](../../org.sterl.llmpeon/docs/eclipse-read-tools.md)) — was ein Tool ausgibt,
muss der Agent unverändert in dieselbe Familie zurückgeben können (Paul, 2026-11-03).

#### UC-RP-8 — Eclipse-Pfad im Ergebnis
GIVEN `eclipseReadPicture("/llmpeon-parent/homepage/src/assets/install.png")` THEN Tool-Result
`📷 /llmpeon-parent/homepage/src/assets/install.png (36.1 KB) — …` AND Bild-Kopf und
Compact-Platzhalter nennen denselben Pfad. GIVEN dieselbe Datei ist 7 MB THEN nennt
`picture too large` ebenfalls den Workspace-Pfad. (Automatisiert im Core über den Anzeige-Pfad.)

### R-RP-8 — Nur ein echtes Bild kommt ins Gedächtnis ✅ (Paul 2026-12-04, Werkzeug-Test der Fabrik)

Vor dem Anhängen prüft das Werkzeug, ob der Inhalt zur Endung passt — an der Signatur der ersten Bytes:
PNG, JPEG, GIF oder WEBP (RIFF…WEBP). Eine leere Datei oder ein Inhalt ohne passende Signatur wird
abgelehnt wie R-RP-3: ein Text-Result `not a valid <ext> picture — <Pfad>`, **keine** Bild-Sequenz. Die
Prüfung dekodiert nicht; dekodiert wird nur zum Verkleinern (R-RP-9).

**WEIL** ein Bild, das der Provider nicht lesen kann, im Gedächtnis jeden Folge-Request mit 400 scheitern
lässt — gemessen 2026-12-04: eine 1-Byte-`.png` legte eine Fabrik-Lane bis zum Compact lahm. Ehrlich
ablehnen ist billiger als ein vergiftetes Gedächtnis (wie R-RP-2).

#### UC-RP-9 — Kaputtes Bild wird abgelehnt ✅

```gherkin
Given "pixel.png" enthält nur das Zeichen "x"
When ein Agent "diskReadPicture" damit aufruft
Then ist das Ergebnis ein Text "not a valid png picture — <Pfad>"
  And im Gedächtnis liegt kein Bild
```

```gherkin
Given "leer.png" ist 0 Bytes groß
When ein Agent "diskReadPicture" damit aufruft
Then ist das Ergebnis ein Text "not a valid png picture — <Pfad>"
  And im Gedächtnis liegt kein Bild
```

```gherkin
Given "foto.jpg" ist ein echtes PNG
When ein Agent "diskReadPicture" damit aufruft
Then ist das Ergebnis ein Text "not a valid jpg picture — <Pfad>"
```

### R-RP-9 — Großes Bild wird als JPEG verkleinert ✅ (Paul 2026-12-15, gebaut + reviewed 2026-12-15)

Ist die Datei **größer als 3 MB**, schickt das Werkzeug nicht die Datei, sondern eine verkleinerte Fassung:
**JPEG mit 85 % Qualität**, längste Kante **höchstens 4000 px** (nie vergrößert, Seitenverhältnis bleibt,
bikubisch), Transparenz auf weißem Grund. Die Datei auf der Platte bleibt unverändert. Ist das Ergebnis
noch größer als 4 MB oder lässt sich das Bild nicht dekodieren, gilt R-RP-2 (`picture too large …`).
Vorbild ist der Bild-Weg der Schulungs-Pipeline (ai-schulung `PdfImages.toJpeg`).

**WEIL** Bildschirmfotos und Fotos oft über 4 MB liegen und bisher nur abgelehnt wurden; das Modell braucht
keine größere Auflösung als 4000 px.

* Das Tool-Result nennt die Verkleinerung: `📷 <Pfad> (<Originalgröße> → <neue Größe>, JPEG 85 %) — picture follows in the next user message`.
* Gilt für beide Familien (R-RP-6), eine Implementierung im Core (`PictureFile`).

#### UC-RP-10 — großes Bildschirmfoto wird verkleinert ✅

```gherkin
Given "shot.png" ist 6 MB groß und 5000 × 3000 px
When ein Agent "diskReadPicture" damit aufruft
Then bekommt das Modell ein JPEG mit 4000 × 2400 px
  And das JPEG ist höchstens 4 MB groß
  And das Tool-Result nennt "JPEG 85 %"
  And "shot.png" ist auf der Platte unverändert
```

#### UC-RP-11 — kleines Bild bleibt, wie es ist ✅

```gherkin
Given "small.png" ist 2 MB groß
When ein Agent "diskReadPicture" damit aufruft
Then bekommt das Modell "small.png" byte-gleich als PNG
```

#### UC-RP-12 — nicht dekodierbares großes Bild wird abgelehnt ✅

```gherkin
Given "big.webp" ist 5 MB groß
When ein Agent "diskReadPicture" damit aufruft
Then ist das Ergebnis ein Text "picture too large: 5.0 MB, max 4 MB — <Pfad>"
  And im Gedächtnis liegt kein Bild
```

#### Offene Punkte R-RP-9

| Punkt | Status |
|---|---|
| Größte Datei, die noch verkleinert wird: **20 MB**, darüber `picture too large` ohne Dekodieren (Speicher im Eclipse-Prozess). *Anders ⇒ Wert ändern.* | ⏳ |
| WebP und andere Formate, die ImageIO nicht liest: über 4 MB abgelehnt, 3–4 MB unverändert (UC-RP-12). *Anders ⇒ WebP-Decoder als Abhängigkeit.* | ⏳ |
| GIF: nur das erste Bild wird verkleinert (Animation geht verloren). | ⏳ |
| Datei 3–4 MB, deren JPEG größer als 4 MB wird: die Datei geht unverändert raus statt abgelehnt (sie passt in den Cap). *Anders ⇒ ablehnen.* | ⏳ |
| Bild mit mehr als **100 Megapixel** (Kopfangabe, vor dem Dekodieren gelesen) gilt als nicht verkleinerbar ⇒ wie UC-RP-12 — schützt den Speicher (Dekompressionsbombe). *Anders ⇒ Wert ändern.* | ⏳ |
| Plugin: ImageIO/AWT läuft im Eclipse-Prozess ohne `Import-Package` (PDE-Test 2026-12-15 grün, macOS). | 🔒 |

## Abschalten für Modelle ohne Vision

Kein Automatismus: der User nimmt die Tools über die Tool Allowlist raus, z. B. `*, !*ReadPicture`
— Glob-Semantik siehe [agent-tool-config.md](agent-tool-config.md) R-ATC-11.

## Backlog / Out of Scope

- Automatisches Ausblenden je Provider/Modell-Vision — bewusst nicht, Allowlist reicht.
- **Browser-Screenshot-Tool (Eclipse-only, Idee 2026-11-03, geparkt):** Agent öffnet URL im
  SWT-Browser und macht einen Screenshot. Nicht trivial — `Browser` hat keine Screenshot-API, nur
  `print`/`copyArea` (Risiko leeres/schwarzes Bild, v. a. Windows/Linux), sichtbare Shell nötig,
  Eclipse-interner Browser nur über interne API. Erster Schritt bei Wiederaufnahme: Spike-Plugin-Test
  (rote Testseite → Bild nicht einfarbig). Alternative: headless Chrome / Playwright-MCP.

Upstream-Wunsch: [langchain4j-feature-request-image-tool-result.md](langchain4j-feature-request-image-tool-result.md).
