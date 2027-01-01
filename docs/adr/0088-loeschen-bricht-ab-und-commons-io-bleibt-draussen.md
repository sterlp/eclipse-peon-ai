# 0088 — Rekursiv löschen bricht ab; commons-io bleibt draußen

Status: Accepted (2027-01-01, Paul + Jon)

Context: Die Löschfähigkeit hatte zwei offene Fragen — was sie tut, wenn ein Eintrag blockiert, und ob
 wir dafür `commons-io` nehmen. Gemessen an 2.22.0: `deleteDirectory` sammelt Exceptions nur für die
 direkten Kinder und wird tiefer fail-fast, die erste Exception geht in einer `IOExceptionList` unter
 (`getCause()` = erste, `getCauseList()` = alle), `Quietly`/`Cleaner` existieren seit 2.10 in keiner
 Version mehr, und der Read-only-Zweig senkt die Rechte des **Eltern**-Verzeichnisses mitten im Walk ohne
 Restore. Eine Fremd-Bundle im p2-Repo ist genau der Pfad, der Issue #142 gemacht hat.

Decision: Keine Abhängigkeit. Eigene Implementierung mit Abbruch beim ersten Blocker statt best effort
 über den gesamten Walk, Rückgabe eines Ergebnisses (gelöscht, gefunden, Blocker, Cause) statt Wurf.
 **WEIL** (Paul wörtlich): „warum sollten wir beim Löschen nicht abbrechen nach der ersten Exception? Das
 LLM kann ein Retry machen, wenn das Problem behoben ist … welchen Nutzen haben wir, wenn wir kein Recht
 haben zu löschen und es trotzdem weiter versuchen?" Ein benannter Pfad ist eine Behebung, eine Liste von
 Blockern ist keine. Die Read-only-Wiederholung bleibt **vor** dem Abbruch — sonst wirft auf Windows eine
 einzige schreibgeschützte Datei den ganzen Baum um, obwohl wir sie selbst löschen könnten.

Consequences: Die Gesamtzahl ist nur ehrlich, weil der Walk vor dem ersten Löschen läuft; ein
 nicht möglicher Walk liefert Cause ohne Zahl. Der Verbraucher entscheidet die Meldung (Werkzeug nennt
 Grund, Tab-Teardown ignoriert und loggt, Test ignoriert). Die dafür nötige Test-Naht
 (`deleteRecursively(Path, EntryDelete)`, paketprivat) ist bewusst gesetzt: ein Seiteneffekt bekommt ein
 Objekt, nicht die echte Welt — siehe `docs/architecture.md`, „Testbarkeit — Nähte". Verworfen:
 Aggregate-Exception mit Cause-Kette (vierte Ebene, zweiter Weg nötig) und reines Ergebnis-Objekt ohne
 Cause. Fachliche Regel:
 [shared-capabilities.md](../../org.sterl.llmpeon.core/docs/shared-capabilities.md) R-SH-2.
