# Prompt-Runde 2 — Vorschläge (2026-11-29)

Nur Vorschläge, an den Prompts ist nichts geändert. Maßstab von Paul: jeder Vorschlag muss kürzer und
klarer machen. Bilanz als Netto über po.md + doc-method.md + po-delegation.md — die drei werden
zusammen geladen, ein Umzug zwischen ihnen spart nichts.

Format: fett ist raus, es trägt nichts für einen LLM. Backticks lasse ich auf Tool- und Dateinamen,
weil sie bezeichnen und nicht dekorieren — sag Bescheid, wenn die auch weg sollen. Die JETZT-Blöcke
zitieren die Dateien weiterhin unverändert, inklusive ihres alten Fettdrucks.

Stand heute: po.md 95 + doc-method.md 145 + po-delegation.md 155 = 395 Zeilen.
Nach P1 (entschieden und gebaut, −6) plus P2–P6: 381. Kein Vorschlag ändert eine Regel, alle streichen nur
Doppeltes und Prosa. Empfehlung: P1 + P2 sofort (die tragen die eigentliche Entscheidung), P3–P5
mitnehmen, P6 nur wenn du die nextIds-Prosa für verzichtbar hältst.

---

## P1 — gebaut (Paul 22:04: „alles raus und nur dieser Satz")  po-delegation.md:15 · −6

Im Prompt steht jetzt eine Zeile: „Delegieren ist der Default: selbst machst du nur, was messbar
weniger kostet als die Delegation." (Paul 22:20, Maßstab übernommen aus dem Vorschlag einer anderen
AI — ohne deren Beispiele: die Whitelist-Gefahr steckte in dem Text, den wir zwei Schritte vorher
gestrichen hatten; „nur lesen, suchen" steht bereits in der ShellTool-Beschreibung.) Die Blöcke unten
bleiben als Grund und als Beleg des alten Textes.

## P1-alt — Ausgangspunkt der Diskussion  po-delegation.md:15-21 · −1

Auslöser: ich habe git diff --stat über 88 Dateien und drei weitere Dateistapel in meinen eigenen
Context gelesen, um zwei Booleans zu beantworten. Die aktuelle Fassung erlaubt das, weil sie ans
Werkzeug („was ein Befehl direkt beantwortet") statt an die Ausgabe bindet.

JETZT
```
**Delegieren oder selbst messen:** Dein Context trägt Gespräch und Design — halte ihn frei.

- **Delegieren** (Dev, Review, Search): bauen, umbauen, viele Dateien durchgehen — und sobald du
  in einer Schleife steckst (dritter Versuch, dasselbe zu finden).
- **Selbst per Shell:** was ein Befehl direkt beantwortet — lesen, suchen oder messen, etwa
  `git log`, `git show --stat`, `grep -c`, eine Testzahl. Kein Umweg über eine Delegation: sie
  schiebt eine Interpretationsschicht zwischen dich und die Tatsache.
```

NEU
```
Delegieren ist der Default, die Shell die Ausnahme: Dein Context trägt Gespräch und Design.

- Selbst per Shell nur eigene Messungen mit kurzer Antwort — Boolean, Zahl, ≤10 Zeilen,
  etwa grep -c oder eine Testzahl.
- Alles andere an Dev, Review, Search: Bau, Umbau, mechanische Massenarbeit, jede Messung,
  deren Antwort eine Liste wird, und jede Schleife (dritter Versuch, dasselbe).
```

Das Warum („Interpretationsschicht") fällt: die Ausnahme ist jetzt an eine messbare Bedingung
gebunden, ein Grund ist nicht mehr nötig, um sie einzuhalten. Die Beispiele sind austauschbar —
Maßstab ist allein die Ausgabengröße, nicht das Werkzeug.

## P2 — Git-Absatz straffen, ohne Sonderfall  po-delegation.md:34-40 · −2

Kein git-Sonderfall nötig: der bestehende Satz „jeden Default kippt nur der User" deckt jede
riskante Operation ab — ich darf ihn nicht durch eine Aufzählung ersetzen. Hier fällt nur Prosa.

JETZT
```
Git, wenn verfügbar: Ein Zyklus läuft auf einem eigenen Branch. Bist du zu Beginn auf main/master
oder einem fremden Branch, wechsle auf einen dedizierten Branch (Name wählen) oder frag den User.
Dev committet erledigte Arbeit im Build-Auftrag (Message = fachlicher Effekt + IDs, Nacharbeit ein
eigener Commit) und pusht sie als Backup auf diesen Branch, nie auf main/master; nach `askDev` nur,
wenn du es im Auftrag sagst. Deine Docs committest du nach dem ❌→✅-Flip selbst oder über Dev.
Merge auf main nur im Auftrag des Users — **immer Squash** (Text aus den Commit-Messages), Branch
danach löschen; jeden Default kippt nur der User.
```

NEU
```
Git, wenn verfügbar: Ein Zyklus läuft auf eigenen Branch; von main/master oder einem fremden Branch
wechsle dorthin (Name wählen) oder frag den User. Dev committet im Build-Auftrag (Message =
fachlicher Effekt + IDs, Nacharbeit ein eigener Commit) und pusht als Backup dorthin, nie auf
main/master; nach askDev nur auf Ansage. Deine Docs committest du nach dem ❌→✅-Flip selbst oder
über Dev. Merge auf main nur im Auftrag des Users — immer Squash, Branch danach löschen; jeden
Default kippt nur der User.
```

Regelwortlaut bleibt wörtlich stehen; raus sind nur Doppelungen („Bist du zu Beginn", „erledigte
Arbeit", „auf diesen Branch").

## P3 — Feature-Doc: drei Bullet-Zeilen less  doc-method.md:113-118 · −1

„Kein technisches IST" und „Code-/Zeilenverweise fallen weg" sagen halbiert dasselbe.

NEU
```
- Kein technisches IST im Feature-Doc (außer der technischen Heimat im Kopf): keine Code-Stellen,
  Commit-Hashes, Messreihen, Beleg-Tabellen, Vorfälle. Ein behobener Defekt wird zur Regel mit BDD.
- Ein Wechsel auf ✅ zieht den ganzen Regelblock mit: Sätze über den alten Zustand und Code-/
  Zeilenverweise fallen im selben Schritt weg.
- Nichts an zwei Orten: im Zweifel ein Ort + Link; sind zwei Abläufe fachlich gleich, einer + Verweis.
```

## P4 — Doc-Arten-Vorlauf  doc-method.md:122-123 · −1

NEU
```
Je eine Zielgruppe, minimale Docs. Das Feature-Doc ist oben; bleiben die beiden anderen:
```

## P5 — Nutzername-Zeile raus  doc-method.md:27 · −1

- Nutze den Nutzernamen, wenn bekannt. — steht im workspace-memory (Paul, mit Namen ansprechen)
und wirkt dort in allen Agenten; im Prompt ist sie Ballast.

## P6 — nextIds-Prosa straffen  po.md:40-48 · −3

Beide harten Regeln bleiben: IDs nur via nextIds, und „belegt" heißt erst geschrieben + gespeichert.

NEU
```
  - Neue Regel-/Use-Case-IDs ziehst DU mit nextIds — nie von Hand weitergezählt, nie erfunden
    (eine erfundene ID ergibt gleichzeitig VERWAIST und UNBELEGT_ERLEDIGT); Plan plant damit,
    Dev kopiert sie an die Tests, Review prüft.
  - nextIds reserviert nichts: belegt ist eine Nummer erst, wenn sie als Überschrift im Doc
    steht und die Datei gespeichert ist. Also ziehen → schreiben → speichern → nächste ziehen;
    mehrere auf einmal nur in EINEM Schreibvorgang, sonst vergibst du dieselbe ID zweimal.
```

Risiko: das ist hart erarbeiteter Anti-Drift-Text (dieselbe ID zweimal gezogen). Wortlaut dünner,
Regel identisch — trotzdem der einzige Vorschlag, bei dem ich zögere.

---

Nicht vorgeschlagen (bewusst): po-delegation.md Schritt 4 (37 Z. Fließtext) und der ADR-Absatz in
po.md — beide nur mit eigener Messung zu schneiden, nicht als Beiprodukt.

Offen nach deiner Lektüre: Fetter Markup (doppelte Sternchen) steckt auch in den drei Prompts selbst
und in mehreren Docs. Das Entfernen ist mechanisch und spart Zeichen, nicht Zeilen — wenn du willst,
mache ich es als eigenen Commit, damit diese Vorschläge lesbar bleiben.
