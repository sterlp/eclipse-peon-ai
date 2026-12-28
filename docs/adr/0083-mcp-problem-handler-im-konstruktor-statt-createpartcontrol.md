# ADR 0083 — MCP-Problem-Handler im View-Konstruktor, nicht in createPartControl

Status: Accepted (2026-12-28, Jon)

Context: Der Zyklus-Plan sah vor, den MCP-Problem-Handler in `AIChatView.createPartControl` zu
installieren (vor `applyConfig`). Der einzige ehrliche Nachweis „die Installation liegt vor der
ersten Konfiguration" wäre ein echter `createPartControl`-Lauf — der erste Test dieser Basis, der
einen SWT `Browser` und damit WebKitGTK baut, zusätzlich mit Loopback-Preferences und einem
fetch-freien Pfad. Die CI fährt `xvfb-run` ohne WebKitGTK-Installationsschritt, das Verhalten wäre
lokal (cocoa) nie bewiesen. Der zuvor geplante Handler-Pfad hätte außerdem auf
`EclipseUtil.runInUiThread` gestanden.

Entschieden gegen den Plan, nicht gegen eine Fachregel: fachlich verlangt R-MCP6 nur genau eine
Zustellung im Chat ohne Callback nach Dispose.

Decision: Installation im argumentlosen `AIChatView`-Konstruktor — e4 ruft Konstruktor → `@Inject`-
Methoden → `@PostConstruct createPartControl`, die Reihenfolge kann nicht mehr durch Umhängen
kaputtgehen. `AIChatView.parent` wird `volatile`: der Handler liest das Feld zur Emissionszeit von
einem Job-Thread, geschrieben wird es im UI-Thread. Der Handler liest `parent` genau einmal in eine
lokale Referenz, guardet disposed vor und im Runnable und ruft direkt
`host.getDisplay().asyncExec(...)` — auch dann, wenn der Aufrufer schon UI-Thread ist.

Consequences:

* Der Nachweis braucht keinen Browser-Test; Installation, `asyncExec`, Guards und Dispose sind real,
  nur der letzte Hop ins Chat-Widget wird über einen Recording-Override beobachtet.
* `EclipseUtil.runInUiThread` scheidet aus: es läuft synchron, wenn der Aufrufer schon UI-Thread
  ist, und würde die UI-Arbeit unter `transitionLock` stellen (Deadlock-Risiko gegen die
  Lock-Reihenfolge aus `mcp-architektur.md`).
* Wer die Installation „näher an der UI" zurück in `createPartControl` verschiebt, verliert den
  strukturellen Beweis — `ChatModelComboWidgetTest.givenViewConstructedThenMcpServiceCarriesOneViewHandlerReachingChatAsyncOnce`
  wird dann rot, das ist Absicht und kein Fixture-Fehler.
