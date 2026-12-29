# ADR 0085 — Platform-Log in Tests: gezählt wird nur mit Zuordnung

Status: Accepted (2026-12-29, Jon)

Context: `Platform.addLogListener` kennt keine Testgrenze. Der Listener hängt am Platform-Bundle
und sieht jeden Eintrag der laufenden Workbench — den eigenen Setup-Eintrag im Zeitfenster des
Tests genauso wie den eines Fremdbundle. Dazu kommt unsere eigene slf4j→ILog-Brücke
(`EclipseSlf4jLogger`): jedes Warn eines gebündelten Bibliothek-Loggers landet im Platform-Log und
damit im Zähler. Drei Tests in `McpOAuthLoginTest` zählten roh die Einträge eines Zeitfensters und
waren damit nicht reproduzierbar; der erste Gegenversuch (Zeuge statt Zähler) machte die Fehlstelle
diagnosefähig, ließ den Flake aber leben.

Die Emittierer lassen sich nicht sauber vorab ausschalten: der Error-Status eines fehlgeschlagenen
Jobs wird vom Job-Framework unter `org.eclipse.core.runtime` geloggt, nachdem der Job-Rumpf schon
zurückgekehrt ist. Die Frames zeigen dann nur Log-Plumbing, identifizierend wirkt allein der
Thread-Name (`Worker-N: <Jobname>`). Ein sich selbst neu einplanender Job wandert außerdem über die
Testgrenze, wenn er nicht explizit beendet wird.

Entschieden und verworfen:

* Verworfen — Filter auf das eigene Bundle: der erwartete Eintrag läuft selbst unter
  `org.eclipse.core.runtime`, der Filter hätte auch den gesuchten Treffer entfernt.
* Verworfen — Toleranz im Zähler (erwarte 0..1): macht den Flake unsichtbar statt ihn zu entfernen,
  und ein echter zweiter Error wäre nicht mehr messbar.
* Verworfen — Log-Strom im Test ganz abschalten: raubt `report()` die Beweiskraft im Fehlerfall.

Decision: Eine einzige Seam (`PlatformLogCapture`) nimmt alle Platform-Log-Erwartungen der
Plugin-Tests ab. Gezählt wird ein Eintrag nur, wenn **beides** passt: Severity ERROR **und** unsere
Meldungsfamilie (`MCP server '<name>' failed to connect:` / `… failed to login:`). Die Erwartungen
bleiben exakt (1 bzw. 0). `report()` weist jeden einzelnen Eintrag mit Bundle, Severity,
Thread-Name und den Frames aus, die nicht Log-Plumbing sind; die Plumbing-Prefixe sind eine
benannte Liste, keine Heuristik im Einzelfall. Ein Test, der einen Job startet, beendet ihn selbst.

Consequences:

* Ein fremder Eintrag macht keinen Lauf mehr rot, bleibt aber in `report()` sichtbar — die
  Diagnosewürdigkeit ist also nicht bezahlt worden, indem man sie abschaltet. Wer die Skip-Liste
  pflegt, streicht nichts weg, was den Emittierer unsichtbar macht (`org.eclipse.osgi.internal.log.`,
  `org.eclipse.core.internal.runtime.` gehören dazu, sonst endet jede Spur im Plumbing).
* Ein neuer Test, der Platform-Log erwartet, zählt nie selbst: er benutzt die Seam. Eine Rohanzahl
  über den Listener ist ein Defekt, kein Stilproblem — sie ist über Testgrenzen hinweg falsch.
* Offene Flanke, bewusst nicht behoben: welcher Test einen retriable AI-Call über die Testgrenze
  laufen lässt (langchain4j `RetryUtils`, Severity 2), ist ungemessen. Die Seam macht ihn harmless,
  nicht weg; Messung läuft über die offene Notiz in `docs/open-points.md`.
