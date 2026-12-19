# ADR 0082 — Antwortzeile: 33-px-Hotfix jetzt, einheitlich flache Köpfe danach

Status: Accepted (2026-12-19, Paul)

Context: Im Frage-Widget sitzen Antwortknopf (Text) und Bearbeitungskopf (Bild) in einer Zeile. Ihre
Bounds waren gleich (32/32 px), gemalt haben sie 23 pt gegen 28 pt, dazwischen 8 pt Weiß. Ursache ist
keine Layout-Zahl, sondern SWT selbst: Cocoa entscheidet bei jeder Größenänderung eines PUSH-Buttons
ohne FLAT|WRAP zwischen zwei Bezel-Arten — Höhe ≤ 32 und kein Font ⇒ `NSBezelStylePush` (Rand
6,5/4,5/7,5 pt), Höhe > 32 oder ein gesetzter Font ⇒ `NSBezelStyleFlexiblePush` (Rand 2,5 pt).
`Button.setImage` setzt intern selbst einen Font, jeder Bild-Kopf ist deshalb flexibel, jeder reine
Text-Kopf bei 32 px starr. Gleiche Bounds, unterschiedliches Kästchen.

Diskutiert und verworfen:

- `SWT.FLAT` als Randlosigkeit: Cocoa ⇒ `NSBezelStyleSmallSquare` (anderer, eigener Rand), GTK ⇒ Bit
  wird nicht ausgewertet, Win32 ⇒ `BS_FLAT`. Auf keiner Plattform unser Look.
- CSS (`swtClass`, `background-color`, `border`): Pseudoklassen greifen nur beim ersten Laden, und
  Windows erlaubt den Button-Hintergrund nicht. CSS kann die native Bezel nicht abschalten.
- Nacktes Label/Canvas + MouseListener (Muster CDT `FlatButton`): verliert Tab-Kette, Tastatur und
  Screen-Reader, wenn nicht selbst nachgebaut.
- So lassen: drei sichtbare Unterschiede (Höhe, Weißabstand, nur der Textknopf zeigt den Fokus-Ring).

Decision: Hotfix statt Architektur. Der Antwortknopf bekommt `GridData.heightHint = 33` und damit
dieselbe Bezel-Klasse wie sein Nachbar: gemessene Höhen 23/28 → 29/29 pt, Weißabstand 8 → 4 pt,
Zeilen-Pitch 37 → 38 px, Suite 531/0. Paul sieht damit besser aus und released; der saubere Schnitt —
ein flacher, selbst gemalter Kopf für Text und Bild aus einem Helfer — ist als Feature nachgelagert
([flat-action-buttons.md](../../org.sterl.llmpeon/docs/flat-action-buttons.md), 🚧).

Consequences:

- Der Hotfix hängt an einer privaten SWT-Konstanten (`REGULAR_BUTTON_HEIGHT = 32`). Ein SWT-Update oder
  ein anderer Font zeigt sich als zwei sichtbare Kästchen — niemals als Fehler oder Test-Rot. Deshalb
  steht die Bezel-Regel im Skill `peon-swt-measure-probe`; jede Höhenfrage dort künftig gegen das
  gemalte Rechteck prüfen, nie gegen Bounds.
- Bewiesen ist cocoa/aarch64. Auf GTK und Windows gibt es die 32er-Schwelle nicht, dort ist der Hint
  nur Layout; gezeigt werden kann das erst im CI- bzw. Nutzerlauf.
- Zwei native Bezel berühren sich nie: sie malen beide einen eigenen Rand. "Abstand 0" gilt in den
  Bounds, sichtbar bleiben ~4 pt. Kantenbündige Kästchen gibt es nur mit eigener Zeichnung — das ist
  genau der Nachfolgebau.
- Der 33-px-Hint muss mit dem flachen Kopf wieder raus, sonst bleibt eine Konstante ohne Erklärung.
