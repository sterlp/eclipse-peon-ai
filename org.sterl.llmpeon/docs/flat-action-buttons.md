# Einheitliche Köpfe (flach, selbst gemalt) 🚧

Fachliches Ziel: Alle Bedienelemente unserer Eingabe- und Leistenzeilen aussehen wie ein System —
gleiche Höhe, gleiche Ränder, gleicher Hover — unabhängig davon, ob sie Text, ein Icon oder beides
zeigen. Heute mischen zwei Sprachen: nativ gezeichnete Button-Kästchen und flach gemalte Icon-Köpfe
(`SwtUtil.createIconButton`). Jedes Mal, wenn beide nebeneinander stehen, entsteht ein sichtbarer
Versatz, den niemand im Layout gesetzt hat.

Technische Heimat: `org.sterl.llmpeon/parts/shared/SwtUtil` (Helfer) und die Widgets, die ihn benutzen —
`parts/widget/UserQuestionResponseWidget`, `UserInputWidget`, `StatusLineWidget`, `ActionsBarWidget`.

## Warum nicht nativ mit Tricks

Der Versatz ist SWT-Interna, kein Fehler von uns: Cocoa wählt pro Größenänderung zwischen zwei
Bezel-Arten (`REGULAR_BUTTON_HEIGHT = 32`; Höhe > 32 oder ein gesetzter Font ⇒ flexibles Bezel mit
2,5 pt Rand, sonst starres mit 6,5 pt). `Button.setImage` setzt selbst einen Font — Bild-Köpfe sind
immer flexibel, Text-Köpfe bei 32 px immer starr. Der aktuelle Ausgleich ist ein Hotfix
(`GridData.heightHint = 33` in der Antwortzeile, [ADR-0082](../../docs/adr/0082-answer-row-33px-hotfix-before-flat-heads.md)),
und der hängt an genau dieser Konstanten.

Ausgeschlossen nach Recherche (2026-12-19, Cocoa-, GTK- und Win32-Implementierung von SWT gelesen):

- `SWT.FLAT` — Cocoa gibt ein anderes Bezel, GTK ignoriert das Bit, Win32 zeichnet `BS_FLAT`.
- CSS für Buttons — Pseudoklassen wie Hover greifen nur beim ersten Laden; Windows erlaubt den
  Button-Hintergrund nicht; die native Bezel bleibt davon unberührt.
- Nacktes Label/Canvas mit MouseListener — kostet Tab-Kette, Tastaturaktivierung und Screen-Reader,
  wenn nicht ausdrücklich nachgebaut.
- Interne Owner-Draw-Mechanismen — plattformgebunden.

Damit bleibt ein Weg: ein nativer, fokusierbarer Control, dessen Zeichenarbeit wir selbst übernehmen —
dasselbe Muster, das `createIconButton` schon für Go/Stop/Mic nutzt, nur eben auch für Text.

## Was das Feature tragen würde

- Ein flacher Kopf für Text, für Bild und für beides, aus einer Hand: Größenmessung über den Text,
  Hover, Disabled-Optik und ein eigener Fokus-Indikator.
- Farben aus Theme oder Systemfarben, nicht hartcodiert, damit der Dark Mode mitzieht.
- Die Stellen, die heute mischen: Antwortzeile im Frage-Widget, `btnMcp` und die weiteren Köpfe der
  Statuszeile, `Clear` und die Aktionsleiste.
- Der 33-px-Hint aus ADR-0082 fällt wieder weg.

## Offene Punkte

- Q-FAB-1: Sichtbarer Untergrund. Ein flacher Kopf zeigt Hover nur als Hintergrundwechsel — auf grauem
  Grund ist der Hover unsichtbar. Gemessen: mit CSS-Klasse #ffffff, ohne #ececec. Pauls laufende
  Instanz zeigt um die Antwortzeilen herum grau. Erst klären, welcher Grund in der laufenden Workbench
  wirklich gilt, dann die Hover-Farbe daraus ableiten.
- Q-FAB-2: Dark Mode. Woher die Farben kommen (Theme-Manager, `themeid`-Preference, Systemfarben) und
  was im Dark Theme als Rand und Hover gilt.
- Q-FAB-3: Tastatur und Barrierefreiheit. Der native Button bringt Fokus, Enter/Space und die
  Screen-Reader-Rolle mit — ein selbst gemalter Kopf muss das sichtbar ersetzen (Fokus-Ring) und darf
  es nicht verlieren.
- Q-FAB-4: Retina und Skalierung. Icon-Maße werden heute unskaliert gezeichnet; Verhalten bei
  unterschiedlichem Zoom noch nicht gemessen.
- Q-FAB-5: Rollout. Alles auf einmal oder Kopf für Kopf, und welche Sichtprüfung (CI-Lauf unter GTK)
  dafür nötig ist, bevor ein ✅ gesetzt wird.
