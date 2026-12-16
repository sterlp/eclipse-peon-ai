# Shell Tool

Diagnostik- und Arbeits-Shell (`mvn`, `git`, `npm`, `grep`, `wc`, `sed`, `tee`, …) — Dateien lesen und
schreiben aber immer über die Read-/Write-Tools (**R6**). Output-Kontrolle (Char-Cap, Filter) macht
das Tool selbst, nicht Shell-Pipes (`| tail`, `| grep` im Command sind die Umwege, die bei Timeout den
Buffer verlieren).

**Harness-Seam (2026-12-05):** `setEnvironmentCustomizer` und `setOutputFilter` verdrahtet das
Eclipse-Plugin bewusst nicht — sie sind für die Web-Fabrik (eigene Umgebung, eigener Redaktor). Kein
Agent im Plugin setzt sie; sie sind kein toter Code, den man entfernen darf.

**2026-10-17 (Output-Trim-Service Slice 1):** `tailLines` → `maxChars` (Clean Break), Kürzung
über die geteilte Komponente `OutputTrim` (core/shared) — Details:
[output-trim-service.md](output-trim-service.md).

## Business Rules

### R1 — Char-Cap via `maxChars` (✅ done, 2026-10-17; ersetzt tailLines/60/3000)

`maxChars` steuert, wie viele **Zeichen** des Outputs zurückgegeben werden — Kürzung macht
ausschließlich `OutputTrim` (Head 1/3 + Tail 2/3, Je-Zeile-Cap 500, Disclosure nennt total/shown):

- **kein Parameter oder `<= 0`** → Default **10.000** Zeichen (Context-Schutz).
- **`maxChars > 0`** → genau dieses Zeichen-Budget.
- **KEIN Hard-Cap** (Paul 2026-10-16) — ein explizites großes `maxChars` wird nicht heimlich
  gekappt; der Hard-Cap kommt mit dem [TempFileTool](temp-file-tool.md) (🚧, Slice 2).

```
GIVEN ein Command mit 100 Zeilen Output
WHEN shellRunCommand ohne maxChars
THEN max. 10.000 Zeichen werden zurückgegeben
AND Kürzung wird benannt („… (truncated: N chars total, M shown)")

GIVEN ein Command mit kleinem Output (< Cap)
WHEN shellRunCommand ohne maxChars
THEN der volle Output kommt unverändert (kein Disclosure-Noise)

GIVEN ein Command mit 100 Zeilen Output
WHEN shellRunCommand mit maxChars=20
THEN Head/Tail-Excerpt auf 20 Zeichen AND Disclosure nennt total/shown
→ maxCharsHeadTailExcerpt

GIVEN ein Command mit riesigem Output
WHEN shellRunCommand mit maxChars=500000
THEN der Output wird NICHT auf 10.000 zurückgestutzt — kein Hard-Cap
```

Tests: `maxCharsHeadTailExcerpt`, `runOsCommand_filterWithMaxChars`, `filterRunsBeforeTrim`
(ShellToolTest, core).

### R2 — Filter-Parameter (✅ done, 2026-09-04; Pipeline 2026-10-17 präzisiert)

Optionales `filter` (String) = „| grep" vom Tool selbst:

- **Regex-first mit Literal-Fallback** — dasselbe bewährte Muster wie die Grep-/Console-Tools
  ([ADR-0035](../../docs/adr/0035-grep-regex-first-literal-fallback.md)); der **Suchmodus** (regex/literal)
  wird im Output disclosed.
- Filter trifft **pro Zeile** (Zeile enthält Match).
- **Pipeline: filtern → Char-Trim auf die gefilterten Zeilen** (Filter läuft VOR dem
  `OutputTrim`-Fenster, am Reader; `eclipseReadConsoleLog` R3 analog).
- **Disclosure (Repo-Vertrag):** aktiver Filter wird immer im Output benannt:
  `filter: <pattern> (showing N of M lines)` — ein stummer Filter wäre ein Falsch-Negativ.
  Filter- **und** Trim-Vermerk stehen in derselben Ausgabe, wenn beide greifen
  (`runOsCommand_filterWithMaxChars`).

```
GIVEN ein Command mit 100 Zeilen, 10 davon enthalten „ERROR"
WHEN shellRunCommand mit filter="ERROR"
THEN nur die 10 passenden Zeilen werden zurückgegeben (unter Beachtung des Char-Caps)
AND der Output benennt Filter + Suchmodus („filter: ERROR (regex, showing 10 of 100 lines)")

GIVEN ein Command mit 100 Zeilen, keine passt zum Filter
WHEN shellRunCommand mit filter="KEINMATCH"
THEN der Output meldet „0 of 100 lines" — kein stilles Leere

GIVEN ein Filter mit Regex-Metacharakttern, die nicht compilieren
WHEN shellRunCommand mit filter="[ungültig"
THEN Literal-Fallback: exakte Zeichenfolge wird gesucht
AND der Output benennt den Modus („literal")

GIVEN gefilterte Zeilen überschreiten zusammen maxChars
WHEN shellRunCommand mit filter + maxChars
THEN Filter-Disclosure UND Trim-Vermerk erscheinen beide („showing N of M" + „truncated:")
→ runOsCommand_filterWithMaxChars
```

### R3 — workingDirectory-Default (✅ done, 2026-09-24, Paul; Review ACCEPTED)

Fehlende `workingDirectory` darf **nicht** in den Process-CWD laufen (heute `ShellTool.java:74`:
`Path.of(".")` → `/Applications/Eclipse.app/.../MacOS/.` — der Prompt zeigte genau das). Stattdessen:

- Default = **Disk-Pfad des aktiven Projekts** (`aiService.getProject()`-Semantik — der Pin
  fließt ein: gepinntes Projekt bleibt auch bei Selektionswechsel).
- Call-Zeit-Evaluation (Supplier am `ShellTool`, Wiring im Plugin) — gleiches Muster wie
  R-TC-7: kein eingefrorenes Feld, Projektwechsel wirkt ohne Refresh.
- Kein Projekt gewählt → unverändert `.`; der **effektive** Pfad wird im Output genannt
  (`cwd=...`), nie still (Repo-Vertrag: kein stilles Umfeld).
- Explizit übergebene Pfade bleiben unverändert (inkl. ehrlicher Fehler bei ungültigem Pfad).

```
GIVEN Projekt „llmpeon-parent" gewählt (gepinnt) WHEN shellRunCommand ohne workingDirectory
THEN der Command läuft im Disk-Pfad des Projekts AND der Output nennt den effektiven Pfad

GIVEN Selektion wechselt auf ein anderes Projekt WHEN neuer Shell-Call ohne workingDirectory
THEN der neue Projekt-Disk-Pfad gilt (Call-Zeit, kein Reload)

GIVEN kein Projekt gewählt WHEN shellRunCommand ohne workingDirectory
THEN Process-CWD wie heute AND der Output nennt ihn („cwd=...")

GIVEN shellRunCommand mit explizitem workingDirectory
THEN verhält sich unverändert (Default greift nicht)
```

### R4 — Timeout: Tree-Kill, ehrliche Dauer, Partial Output (❌ specified 2026-10-19)

Ein Timeout beendet den **ganzen Prozessbaum** — nicht nur die Shell. Die Meldung nennt die Zeit bis
zum **Feuern** des Timeouts, und was vorher geschrieben wurde, steht (gekürzt) im Partial Output.

- **Tree-Kill:** die Descendants werden **vor** dem Parent-Kill gesnapshotet und
  `destroyForcibly` beendet, **dann** der Parent, danach Reap (`waitFor`) und
  `reader.join(3000)` nur noch als Sicherheitsnetz. Der Snapshot **nach** dem Kill ist zu spät:
  die Kinder sind dann bereits reparentet und fehlen im Subtree — ein überlebender Writer hält
  das Pipe-Ende offen, der Reader bleibt blockiert, der Join läuft in seine 3 s und der komplette
  gepufferte Output geht verloren (2026-10-19: `Command timed out after 4s`, `Partial output:` leer).
- **Dauer:** `Command timed out after Ns` nennt die **gemessene** Zeit bis das Timeout feuert —
  **nicht** die Cleanup-/Drain-Zeit. Die Gesamtlaufzeit inkl. Cleanup steht unverändert im
  Stats-Suffix `(Ns, HH:mm)` (R-TD-2, [tool-time-disclosure.md](tool-time-disclosure.md)) — beides
  gemessen, nichts verschwiegen.
- **Partial Output:** nach dem Tree-Kill kommt EOF, damit liefert der zeilenbasierte Reader auch
  Text **ohne** abschließenden Zeilenumbruch. Die Partial-Ausgabe läuft durch dieselbe Kürzung
  (`OutputTrim`, R1) wie der Erfolgsfall.

```
GIVEN ein Command schreibt 15.000 Zeichen ohne Zeilenumbruch und schläft länger als das Timeout
WHEN shellRunCommand mit timeout=1
THEN enthält der Partial Output die gekürzte Ausgabe mit „truncated:"
AND die Meldung nennt „Command timed out after 1s"

GIVEN das Timeout feuert nach 1s und das Aufräumen braucht 3s
WHEN das Ergebnis gebaut wird
THEN nennt die Timeout-Meldung „1s" AND das Stats-Suffix die gemessene Gesamtdauer

GIVEN ein Command startet einen Enkelprozess, der das Pipe-Ende offenhält
WHEN das Timeout feuert
THEN sind Parent **und** Enkel beendet (kein verwaister Prozess)
AND die Rückkehr erfolgt ohne die vollen 3s des Join-Sicherheitsnetzes
```

Tests: `runOsCommand_timeout_partialOutputUsesSameTrim` (newline-terminierte **und** unterminierte
Variante), `shellRunCommand_timeout_reportsMeasuredDurationAndTime` (ShellToolTest, core).

### R5 — Async ist ein Flag, kein zweites Tool (❌ specified 2026-11-27, Paul; überarbeitet 2026-12-11)

Ein lang laufender Befehl darf **asynchron** starten: `shellRunCommand` bekommt dafür ein optionales
`async`-Flag (Default **aus** — ohne Flag ändert sich nichts). Es gibt **kein** zweites Shell-Tool:
Beschreibung, Arbeitsverzeichnis, `filter`, `maxChars`, Bestätigung und Timeout sind in beiden Fällen
dieselben; ein zweites Tool wäre eine zweite Beschreibung, die dieselben Parameter erklärt, und ein
zweiter Ort, an dem eine Änderung vergessen wird. Es gibt auch **kein** Warte-, Lese- oder
Abbruch-Werkzeug (Paul 2026-12-11, [R-ASY-1](async-tool-contract.md)).

- **Mit `async`** antwortet der Aufruf sofort mit der **Job-ID** (R-ASY-6) und dem **Pfad der
  Ausgabe-Datei** (R7); der Prozess läuft weiter. Die Datei ist das Ergebnis des Starts: das Modell
  liest und durchsucht sie mit seinen Datei-Werkzeugen, auch während der Job läuft.
- **Ende eines Jobs:** das Ergebnis kommt automatisch mit der nächsten Tool-Antwort (R-ASY-7) oder,
  wenn der Turn vorher endet, über R-ASY-3. Es nennt Job-ID, Exit-Code, Dauer und den Pfad der Datei;
  die Ausgabe darin ist **dieselbe Kürzung wie beim synchronen Aufruf** — `maxChars` (R1) und
  `filter` (R2) aus dem startenden Aufruf, in Zeichen, keine zweite Grenze.
- **Timeout:** `timeout` leer heißt Default. Der Default eines async Jobs ist das **Fünffache** des
  synchronen Defaults (heute 60 s ⇒ 5 min); ein gesetzter `timeout` gilt unverändert. Läuft der Job
  darüber, endet er über den bestehenden Timeout-Pfad aus R4 — Tree-Kill, ehrliche Dauer, Partial
  Output. Kein zweiter Pfad, keine neue Logik; ein Timeout macht einen synchronen Aufruf nie zum Job.
- Das Stats-Suffix (R-TD-6, [tool-time-disclosure.md](tool-time-disclosure.md)) trägt auch der
  asynchrone Ausgang; die Startmeldung nennt die Dauer bis zum Start, das Ergebnis die Laufzeit des
  Jobs.

```gherkin
Given ein Command ohne async-Flag
When shellRunCommand läuft
Then verhält sich das Tool unverändert
  And das Ergebnis steht synchron im Rückgabewert
```

```gherkin
Given ein Command mit async=true
When shellRunCommand aufgerufen wird
Then kehrt der Aufruf sofort mit der Job-ID und dem Pfad der Ausgabe-Datei zurück
  And der Prozess läuft weiter
```

```gherkin
Given ein async Job mit maxChars=2000 und filter="ERROR" ist fertig
When das Ergebnis dem Modell zugestellt wird
Then nennt es Job-ID, Exit-Code, Dauer und den Pfad der Ausgabe-Datei
  And die Ausgabe ist gefiltert und auf 2000 Zeichen gekürzt wie beim synchronen Aufruf
```

```gherkin
Given ein async Job ohne timeout läuft länger als 5 Minuten
When sein Timeout abläuft
Then wird der Prozessbaum beendet
  And das Ergebnis enthält die Partial Output und den Pfad der Ausgabe-Datei
```

### R7 — Die Ausgabe eines async Jobs liegt als Datei im Projekt (❌ specified 2026-12-11, Paul)

Ein async Job schreibt seine **volle** Ausgabe in eine Datei im Projekt, nicht in den Speicher:
`<projekt>/.tmp/shell-<yyyyMMdd>-<HHmmss>-<job-id>.log`, z. B.
`.tmp/shell-20261211-142530-shell-3.log`. **WEIL** die Datei im Plugin wie in der Fabrik mit den
Datei-Werkzeugen erreichbar ist, auch wenn die `disk*`-Werkzeuge aus sind — ein eigenes
Lese-Werkzeug entfällt.

- **Name gültig unter Windows:** nur Ziffern, Buchstaben und `-`, kein `:`. Die Job-ID macht zwei
  Jobs derselben Sekunde unterscheidbar.
- **Nie im Git:** das Tool legt beim ersten Schreiben `.tmp/.gitignore` mit dem Inhalt `*` an —
  der Ordner schließt sich selbst aus, in jedem Repo, ohne die `.gitignore` des Projekts zu ändern.
- **Aufräumen:** beim Start eines Jobs bleiben nur die **letzten 10** `shell-*.log` in `.tmp/`; ältere
  löscht das Tool. Zusätzlich ist jede Datei zum Löschen bei JVM-Ende vorgemerkt.
- **Ohne Projekt** (kein Projekt-Pfad bekannt, R3) läuft der Befehl **synchron**, auch mit
  `async=true`, und das Ergebnis sagt es. **WEIL** es dann keinen Ort für die Datei gibt; in der
  Fabrik hat jede Lane ein Projekt, der Fall entsteht nur im Plugin.
- **Eclipse:** eine außerhalb von Eclipse entstandene Datei sieht der Workspace erst nach einem
  Refresh. Bis die Fabrik-/Plugin-Ereignisse das automatisch tun, sagt die Tool-Beschreibung es dem
  Modell ausdrücklich (Refresh des Projekts, wenn die Datei fehlt).

```gherkin
Given ein Projekt ohne Ordner ".tmp"
When ein async Job startet
Then liegt seine Ausgabe in ".tmp/shell-<yyyyMMdd>-<HHmmss>-<job-id>.log"
  And ".tmp/.gitignore" enthält "*"
```

```gherkin
Given kein Projekt ist gewählt
When ein Befehl mit async=true startet
Then läuft er synchron
  And das Ergebnis nennt, dass er synchron lief
```

```gherkin
Given in ".tmp" liegen bereits 10 Dateien "shell-*.log"
When ein weiterer async Job startet
Then liegen danach wieder 10 Dateien "shell-*.log" in ".tmp"
  And die älteste ist gelöscht
```

### R8 — Mehrere Jobs laufen parallel, derselbe Befehl nur einmal (❌ specified 2026-12-11, Paul)

Ein Agent darf mehrere async Jobs gleichzeitig laufen lassen (z. B. Backend- und Frontend-Tests).
Startet er **denselben Befehl im selben Arbeitsverzeichnis**, während dieser noch läuft, wird der
Start abgelehnt; die Meldung nennt den laufenden Job und seine Datei. Kein automatischer Abbruch des
alten Jobs. Dass sich zwei verschiedene Builds im selben Checkout stören (z. B. `target/`), bleibt
Sache des Agenten.

```gherkin
Given der async Job "shell-3" mit "mvn test" läuft im Projekt
When der Agent "mvn test" im selben Verzeichnis async startet
Then wird der Start abgelehnt
  And die Meldung nennt "shell-3" und den Pfad seiner Ausgabe-Datei
```

```gherkin
Given der async Job "shell-3" mit "mvn test" läuft im Projekt
When der Agent "pnpm test" async startet
Then laufen beide Jobs
```

### R6 — Die Shell arbeitet, aber umgeht keine Datei-Grenzen (✅ done 2026-11-29, Paul)

Die Shell ist ein **Arbeitswerkzeug**, nicht nur Diagnose: Was einem `grep`, `sed`, `tee`, `find`,
`wc` oder `git` die Arbeit abnimmt, gehört in die Shell — ein Umweg über ein eigenes Werkzeug für
jede Messung erzeugt mehr Tools und mehr Stellen, die altern.

Die Grenze liegt beim **Inhalt von Dateien**: Lesen und Schreiben läuft über die Read-/Write-Tools.
Die Shell wird nicht benutzt, um deren Grenzen zu umgehen — weder den Schreib-Scope eines Agenten
noch das, was ein Read-Tool bewusst nicht zeigt. **WEIL** diese Grenzen die einzige Stelle sind, an
der das System weiß, wer was schreiben darf: was an ihr vorbei über ein Kommando geschrieben wird,
ist nirgends entschieden und taucht in keiner Doku wieder auf.

Das ist ein **Verhalten, keine Technik**: kein Filter, der `echo > file.java` blockiert. Wer eine
harte Grenze will, baut die Kommando-Allowlist
([shell-command-allowlist.md](shell-command-allowlist.md)) — die ist bewusst ein eigener,
zurückgestellter Zyklus. Der Werkzeug-Filter regelt das nicht (R-TF-5,
[agent-tool-filter.md](agent-tool-filter.md)).

```gherkin
Given ein Agent braucht eine Zahl oder eine Fundstelle
When ein Shell-Kommando sie direkt liefert
Then nutzt er die Shell
  And er delegiert die Messung nicht

Given ein Agent will den Inhalt einer Datei ändern
When ihm die Write-Tools den Pfad verwehren
Then nutzt er nicht die Shell als Umweg
  And er meldet die blockierte Stelle
```

**Die Regel sitzt beim Werkzeugtext, nicht im Werkzeug.** `shellRunCommand` sagt es in seiner eigenen
Beschreibung (Paul 2026-11-29): „Read and write files with the file tools, never bypass their limits via
shell." Auf Prompt- und Beschreibungstext steht **kein Test** — dieser Text entsteht gemeinsam mit dem
User und hält durch Absprache, nicht durch einen Automaten. Ein Test darauf bewiese nur, dass ein Satz
dasteht.

## Notes

- Das alte Zeilen-Modell (`tailLines`, Default 60, Hard-Cap 3000, `<=0 = all`) ist mit
  2026-10-17 ersatzlos entfernt — kein Alias, kein Migration-Pfad (Clean Break).
- `commandUsesShellTail`-Hint (Timeout ohne Output wegen `| tail`-Buffering) bleibt; mit dem
  `filter`-Parameter verliert `| grep` im Command zusätzlich seinen Sinn — Hint kann erweitert werden.
- **Pfad-Dialekte (2026-10-17, Paul — Alias-Path-Idee verworfen):** Tools akzeptieren bewusst
  **nur** ihren eigenen Dialekt (`disk*` → absoluter Disk-Pfad, `eclipse*` → `/projekt/pfad`) —
  kein „alias path"-Input-Mapping; der Agent nutzt den in der Projekt-Info genannten Pfad des
  jeweiligen Dialekts.
