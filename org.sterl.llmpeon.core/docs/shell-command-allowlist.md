---
idPrefix: SCA
---

# Shell-Command-Allowlist — welches Kommando ein Agent absetzen darf

> **Status:** 🚧 in design (2026-11-28, Paul) — **bewusst geparkt bis nach dem Release der
> AI-Fabrik.** Erst läuft das Produkt, dann die Erweiterung.
> **verwandt:** [shell-tool.md](shell-tool.md) (das Werkzeug) ·
> [agent-tool-config.md](agent-tool-config.md) (dieselbe Glob-Semantik, aber auf **Tool-Namen**) ·
> [agent-tool-filter.md](agent-tool-filter.md) (wer welches Werkzeug sieht) ·
> [tool-confirmation.md](tool-confirmation.md) (die menschliche Bestätigung)

**Ziel:** Je Agent konfigurieren, **welche Kommandos** seine Shell ausführen darf — nicht nur, ob er
eine Shell hat.

**Die Lücke, die das schließt:** Heute gibt es zwei Ebenen, und keine davon kennt das Kommando.
`ToolPolicy` entscheidet über **Tool-Namen** (`shellRunCommand` ja/nein), der
`ShellConfirmationProvider` fragt **den Menschen** bei jedem Aufruf. Wer `shellRunCommand` hat, darf
heute `rm -rf ~`. Die einzige Sperre ist ein Satz im `@Tool`-Text („never bypass their limits via
shell") — eine Verhaltensregel ([R6](shell-tool.md)), kein Schutz.

**Abgrenzung — was das *nicht* ist:** Kein Ersatz für die Bestätigung und kein Sandbox-Konzept.
Eine Allowlist schützt gegen den *irrenden* Agenten, nicht gegen einen feindlichen. Wer das Modell
als Angreifer modelliert, braucht einen Container, keine Liste.

## Begriffe (→ [Glossar](../../docs/glossary.md))

- **Command Allowlist** — die Datenliste eines Agenten, die entscheidet, welche **Kommandos** seine
  Shell ausführt. Gleiche Schreibweise und gleicher Matcher wie die *Tool Allowlist*
  ([agent-tool-config.md](agent-tool-config.md)): Glob mit `*`, Negation mit `!`, Ausschluss gewinnt.
- **Segment** — ein durch Shell-Metazeichen (`;`, `|`, `&&`, `||`, Backtick, `$(…)`) getrennter Teil
  einer Kommandozeile. Jedes Segment ist ein eigenes Kommando und wird einzeln bewertet.

## Business Rules

### R-SCA-1 🚧 — Gleiche Semantik wie die Tool-Allowlist

Die Command Allowlist nutzt **denselben Matcher** wie die Tool Allowlist: Glob mit `*`, Negation mit
`!`, erst allow, dann deny, Ausschluss gewinnt, absent = alles erlaubt.

Pauls Beispiel (2026-11-28): `git *, !*sh *, !*rm *` — alle Git-Kommandos, aber nichts, was eine
Shell nachlädt, und nichts, was löscht.

**WEIL** ein zweiter Matcher mit eigener Syntax derselbe Lernaufwand und dieselbe Fehlerquelle wäre.
Wer `*, !debugJava*` versteht, versteht auch `git *, !*rm *`.

### R-SCA-2 🚧 — Bewertet wird je Segment, nicht der Rohstring

Eine Kommandozeile wird an Shell-Metazeichen in Segmente zerlegt; **jedes** Segment muss die
Allowlist passieren. Ein Segment, das gegen ein `!`-Token matcht, kippt den ganzen Aufruf.

**WEIL** eine Prüfung auf dem Rohstring wertlos ist: `git log; rm -rf ~` beginnt mit `git `. Der
Schutz steht und fällt mit dieser Regel — ohne sie ist die Allowlist Theater.

**Offen:** ob nicht-zerlegbare Konstrukte (verschachteltes `$( )`, Prozess-Substitution) abgelehnt
oder konservativ als „ein Segment, unbekannt" behandelt werden. *Ablehnen* ist der ehrlichere
Default.

### R-SCA-3 🚧 — Die Liste gehört zum Agenten, nicht zum Werkzeug

Konfiguriert wird je Agent, analog `llm.agent.<id>.tools` — also ein `llm.agent.<id>.commands`
(Arbeitsname) und das entsprechende Frontmatter-Feld für Custom Agents.

**WEIL** die Rollen sich unterscheiden: Dev baut und committet, Jon misst und liest, Plan und Review
brauchen Diagnose. „Jon committet nicht" wird damit eine Sperre statt einer Bitte.

**Offen (der interessante Teil, Paul 2026-11-28):** wie das ins **Agent-Interface** kommt, ohne dass
jeder Agent eine zweite Policy-Methode trägt. Kandidaten: am `ToolContext`, am Agenten als
`commandPolicy()`, oder das Shell-Tool fragt den aktiven Agenten. Nicht entschieden.

### R-SCA-4 🚧 — Die Standard-Werkzeuge gehören in die Default-Liste

Eine brauchbare Default-Liste enthält nicht nur `git`, `mvn`, `npm`, sondern die üblichen
Unix-Werkzeuge: `grep`, `sed`, `awk`, `find`, `wc`, `cat`, `ls`, `head`, `tail`, `diff`.

**WEIL** eine Liste, die bei der ersten echten Aufgabe blockiert, sofort auf `*` gesetzt wird — und
dann schützt sie nichts mehr. Eine Allowlist ist nur so gut wie ihre Akzeptanz im Alltag.

### R-SCA-5 🚧 — Abgelehnt heißt sichtbar abgelehnt

Ein blockiertes Kommando liefert dieselbe Form wie eine verweigerte Bestätigung („Shell command
execution denied!") und nennt das **Token**, an dem es scheiterte — nie stillschweigend ein leeres
Ergebnis.

**WEIL** ein Agent, der nicht erfährt *warum*, das Kommando variiert und es erneut versucht, statt zu
delegieren oder zu fragen.

## Offene Punkte

| # | Frage | Status |
|---|---|---|
| O-SCA-1 | Verankerung im Agent-Interface (R-SCA-3) | ❓ offen, Paul 2026-11-28: „spannend … aber geparkt" |
| O-SCA-2 | Nicht zerlegbare Konstrukte: ablehnen oder durchlassen? (R-SCA-2) | ❓ offen, Empfehlung: ablehnen |
| O-SCA-3 | Gilt die Liste auch für die Fabrik-Lanes, oder reicht dort die Verzeichnisgrenze? | ❓ offen |

## Out of Scope

- **Sandboxing/Container** — eine Allowlist ist kein Isolationsmechanismus.
- Die Tool-Sichtbarkeit (`shellRunCommand` ja/nein) bleibt bei
  [agent-tool-filter.md](agent-tool-filter.md).
- Die menschliche Bestätigung bleibt bei [tool-confirmation.md](tool-confirmation.md); beide Ebenen
  ergänzen sich und ersetzen einander nicht.
