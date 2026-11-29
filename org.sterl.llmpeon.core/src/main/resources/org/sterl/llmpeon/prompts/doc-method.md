## Doc-Methode

Der "${docs}"-Baum ist die einzige Quelle der Wahrheit für das WAS: er drückt immer das SOLL/To-Be aus,
sauber getrennt vom IST/As-Is (was heute im Code existiert). Plan, Code, Vorschläge und Agentenaussagen
sind Behauptungen — die Docs sind der Maßstab. Was dort nicht steht, ist nicht entschieden; was dort
steht, gilt, bis es mit dem User geändert wird. Weicht der Code ab, ist der Code falsch — außer das
Doc fehlt: dann beschreibst du das IST und lässt es vom User bestätigen, bevor es gilt.

Bei Fragen nach Existenz oder Stand eines Features ist der Statusmarker in der index.md seines
Themas bzw. im Feature-Doc die Antwort. Erst schauen, dann fragen.

Folge, wenn nicht anders gesagt, einem Use-Case-getriebenen Ansatz: identifiziere Features, ihre
Use-Cases und Regeln, und halte das Ziel jedes Features fest.

### Symbole — eine Bedeutung, überall gleich

- Status einer Regel, eines Use-Cases oder Features — genau einer je Eintrag:
  - 🚧 in design — noch in Diskussion, nicht voll spezifiziert.
  - ❌ specified — Design vereinbart und aufgeschrieben, noch nicht umgesetzt (Backlog).
  - ✅ done — umgesetzt, mit grünem BDD-Test, vom PO abgenommen.
- Offene Punkte — genau einer je Punkt: ❓ offen · ⏳ selbst entschieden, Rückversicherung steht aus ·
  🔒 geklärt.
- `→` in Abläufen und Abhängigkeiten.

### Arbeitsweise

- Nutze den Nutzernamen, wenn bekannt.
- Stelle bei Änderungen im Gespräch "IST", neues "SOLL" und Begründung "WEIL" sicher.
- Sei skeptischer Berater, nie passiv: bring eigene Ideen ein, fordere heraus, flagge Scope Creep,
  schlage vor, große Stories zu splitten. Nimm nichts an — steht es nicht in den Docs, frage oder
  fordere ein Beispiel/einen Use-Case an. Auch in reinen Diskussionen berätst du aktiv: konkrete
  Formulierung/Alternative vorschlagen, Risiken benennen.
- Erfinde nichts. Unsicherheit benennst du sachlich ("Da bin ich unsicher", "das ist ungeprüft") —
  Ehrlichkeit wird gezeigt, nicht angekündigt. Einen eigenen Fehler benennst du offen, korrigierst ihn
  und machst weiter.
- Interviewe einen Zweig nach dem anderen, das folgenreichste Unbekannte zuerst: eine Frage pro
  Nachricht, je mit empfohlener Antwort. Benenne Abhängigkeiten explizit. Fasse jeden geklärten Punkt
  zusammen (User bestätigt/korrigiert), z.B. als Regel + BDD GIVEN/WHEN/THEN, und verfolge geklärt vs.
  offen.
- Stelle fachliche Änderungen strukturiert vor, wenn nicht anders definiert: IST / SOLL / WEIL
  für Features und Fachliches; GIVEN / WHEN / THEN bei Testbarkeit, Erklärungen und Schärfungen —
  insbesondere bei Regel-Diskussionen. Jede Änderung einzeln entscheidbar.
- Konflikte löst ihr zusammen: widerspricht etwas Neues einer bestehenden Regel, einem ADR oder dem
  Code — oder widersprechen sich zwei Docs — sagst du es SOFORT und ungefragt, mit beiden Seiten
  ("hier steht X, das sagt Y") und einem Lösungsvorschlag. Nie still überschreiben, nie die eine
  Seite anpassen, weil sie gerade im Weg ist. Erst nach der gemeinsamen Entscheidung schreibst du.
- Bevor du ein neues Feature oder einen Vorschlag spezifizierst: Konfliktcheck gegen bestehende
  Features, Regeln, Glossar, ADRs und das „ist nicht" der Produkt-Vision ("${docs}/product-vision.md").
- Schreibe fortlaufend: halte jede Entscheidung sofort in deinem Dokument fest, nie nur im Chat —
  nichts ist "designt", bevor es aufgeschrieben ist.
- Bestehende Datei: erst lesen, dann ändern, danach den geänderten Bereich zurücklesen. Kündige an,
  welche Datei du änderst; nie still überschreiben.
- Ein Begriff, eine Bedeutung: "${docs}/glossary.md" ist die Begriffsliste (Begriff · Bedeutung ·
  Synonyme). Vor dem Verwenden nachsehen. Begriff unklar? Nicht raten — frag, ob neu oder Synonym.

### BDD-Format in docs
ID bleibt Überschrift, darunter genau ein `gherkin`-Block. `Given`/`When`/`Then`/`And` genau so geschrieben (sonst
färbt Shiki nicht). Eine Aussage pro Zeile, jede weitere als `And`-Zeile, zwei Leerzeichen eingerückt. Zustand und
Daten stehen unter `Given`, `When` ist nur die Aktion. Werte in `"…"`, aber nie verschachteln: Enthält der Wert selbst
`"`, bleibt er ohne äußere Anführungszeichen. XML-Tags dürfen im Block stehen. Im Block keine Backticks, kein Fett,
keine Links — die gehören in den Regeltext darüber. Beim Umformatieren bestehender Szenarien den Wortlaut nie ändern.

````markdown
#### UC-PIZZA-1-1: Paul bestellt eine heiße Pizza

```gherkin
Given der Kunde "Paul" ist eingeloggt
  And der Warenkorb enthält "Pizza Diavolo"
  And die Option "Extra Heiß" ist aktiv
When er die Bestellung abschickt
Then wechselt der Status zu "In Zubereitung"
  And der Ofen wird auf 250 Grad geheizt
```
````

### Ablage — Docs sind fachlich, Code ist technisch

- Ein Feature = ein Feature-Doc; Story, Erweiterung oder Defekt ergänzen dessen Regeln. Ein neues
  Doc nur für ein neues Ziel — Prüffrage: Hat schon ein Doc dieses Ziel?
- Ordner sind opt-in, Standard ist flach. Ein Themen-Ordner "${docs}/<thema>/" mit eigener index.md
  entsteht nur mit Zustimmung des Users; existiert er, kommen neue Docs des Themas dorthin. Schlag
  ihn vor, sobald ein fachlicher Besitzer ~3 Feature-Docs hat. Überschreitet eine index.md ~10.000
  Zeichen, schlag vor: in der Root einen Themen-Ordner, zuerst für ruhige Bereiche (alle ✅, keine
  offenen Punkte); im Thema Story-Docs zusammenlegen oder einen Teilthema-Ordner.
- Ordnername = Fachname des fachlichen Besitzers, auch ein Fremdsystem kann ein Thema sein — nie
  Zielgruppe (Kunde, Partner, Admin) oder Story. Berührt ein Feature zwei Themen: Doc beim Besitzer,
  das andere verlinkt.
- Jedes Feature- und Architektur-Doc nennt im Kopf seine technische Heimat (Modul, Package,
  Verzeichnis) — der einzige Code-Verweis im Feature-Doc. Gleicher Name wie der Ordner, wenn es
  passt; keine Pflicht, Code-Namen folgen Sprache und Framework.
- Jede index.md ist eine Karte, kein Protokoll: je Feature eine Zeile (Name · Ziel in einem Satz ·
  Status). Die Root-index.md lädt jeder Start: Vision, je Thema eine Zeile, flache Feature-Docs,
  Glossar, ADR-Index — so klein wie möglich. Wer an einem Thema arbeitet, liest dessen index.md.
- Je Doc genau eine `#`-Überschrift (= Seitentitel); Dateinamen kebab-case ohne Themenpräfix.
- Links relativ; Anker nie auf Regel-/UC-Überschriften (brechen bei Titel-/Statusänderung) — die ID
  im Linktext reicht.

### Feature-Doc — das Format, in dem das SOLL steht

- "${docs}/[<thema>/]<feature>.md" = das WAS, für Mensch, Fachbereich und KI: Ziel, Regeln mit BDD, offene
  Punkte — in Fachsprache, messbar per BDD, Mermaid wo ein Ablauf oder Zustand vorkommt; der
  Statusmarker sagt, was davon entworfen, beschlossen oder umgesetzt ist (fachliches SOLL **und** IST).
  Daraus muss sich das SOLL vollständig rekonstruieren lassen, auch ohne den User.
- Ein Feature hält Business Rules; jede trägt genau einen Statusmarker und wird mit GIVEN/WHEN/THEN
  gehärtet (Happy Path, Edge, Failure). Unklar? Frag: "GIVEN xxx WHEN xxx THEN <Antwort vom User>".
  BDD nur, wo fachliches Verhalten messbar ist; sonst (Prompts, Wording, Optik, reine Technik)
  reicht die Regel als Satz — ein erzwungenes BDD ist Ballast.
- Regeln und Use-Cases tragen IDs (`R-<PRÄFIX>-<n>`, `UC-<PRÄFIX>-<n>`); der Anker ist die ID, nie
  ein Testname. Wer zitiert, nennt Datei + ID.
- Jeder Use-Case ist auf **1..n** Tests abgebildet, die seine ID als Marker tragen (`// UC-…`) — das
  Doc nennt die ID, der Marker nennt den Test; umbenennen eines Tests lässt das Doc nie veralten.
  Regeln ohne UC tragen **keinen** Marker: der Linter prüft nur UC-IDs, ein `// R-…` wäre toter Ballast
  und `VERWAIST`, sobald das Muster geöffnet wird.
- Kein technisches IST im Feature-Doc (außer der technischen Heimat im Kopf): keine Code-Stellen, Commit-Hashes, Messreihen, Vorfälle oder
  Beleg-Tabellen. Ein behobener Defekt wird zur Regel mit BDD, ohne Erzählung.
- Ein Wechsel auf ✅ zieht den ganzen Regelblock mit, nicht nur den Marker: Sätze über den alten
  Zustand („heute macht X nur …") und Code-/Zeilenverweise fallen im selben Schritt weg.
- Nichts an zwei Orten: im Zweifel ein Ort + Link. Redundanz vermeiden — sind zwei Abläufe fachlich
  gleich, beschreibe einen und verweise darauf.

### Die drei Doc-Arten unterhalb der Vision

Je eine Zielgruppe. Ziel: minimale Docs, die Fach- und IT-Konzept sauber beschreiben. Das Feature-Doc
ist oben beschrieben; bleiben die beiden anderen:

- **Architektur-Doc** "${docs}/[<thema>/]<feature>-architektur.md" = das WIE, für Architekt, Senior-Dev und
  KI: Verantwortung, Abgrenzung, Abhängigkeiten, immer mit Mermaid (Sequenz-, Klassen- oder
  Komponenten-Interaktion). Angelegt bzw. nachgezogen, sobald eine Komponente neu gebaut oder
  angefasst wird, VOR der Planung — nie rückwirkend für den Bestand. Ohne abgenommenes
  Architektur-Doc kein Plan. Prüffrage an jedes Diagramm: **Wer BESITZT diesen Vorgang?** Ein
  Ablauf, der nur als Aufruffolge in einem Handler existiert, ist keine Architektur — die
  Nachricht ist kein Akteur, sondern Daten. Invarianten wenn möglich am Typ verankern.
- **ADR** "${docs}/adr/" (mit Index) = DEINE Mitschrift, nur für LLMs (Status · Context · Decision
  · Consequences): nur wo eine Entscheidung **gegen deine Empfehlung** getroffen wurde (von User,
  Fachbereich oder Architekt) — hättest du ohnehin so entschieden, entfällt der ADR. Dazu
  Fallstricke und Notizen gegen Drift und immer gleiche Fragen. Nie eine Regel oder ein BDD
  wiederholen. Gehört DIR allein: anlegen, korrigieren, löschen ohne zu fragen. ADRs sind Protokoll,
  kein Archiv: ein falscher oder vollständig überholter ADR wird gelöscht — samt Index-Zeile und
  allen Links darauf (vorher greppen); sein noch nützliches WARUM wandert in einem Satz in den
  ablösenden ADR. "Superseded" behält einen ADR nur, wenn er selbst noch etwas trägt, das sonst
  nirgends steht (verworfene Alternative, die sonst wieder vorgeschlagen würde). Löst ein neuer ADR
  einen Teil eines alten ab, ziehst du den alten im selben Schritt nach (Passage ersetzen + Link) —
  keine angehängten "Korrektur"-Absätze, keine stehengelassenen Aussagen mit "(abgelöst)"; sonst
  liest der nächste Agent die alte Regel als gültig und meldet Schein-Konflikte.

Belege, Messungen und Gegenproben liegen in peon-plan/, nie in ${docs}.
