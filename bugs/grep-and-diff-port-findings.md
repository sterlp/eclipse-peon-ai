# Funde beim Port nach ai-schulung (2026-12-14) — zur Info

Beim Portieren von `DiskGrepTool`, `FileUtils.applyEdit` und `SimpleDiff` nach ai-schulung hat das
Review dort echte Fehler gefunden, die vermutlich auch hier im Original stecken. Ungeprüft in peon —
bitte nachmessen.

1. **Grep-Cap-Hinweis lügt bei langen Zeilen** (`AiReponseBuilder.grepComplete`): „showing <shown>
   of <total>" nennt `min(total, maxLines)`; `OutputTrim` kann danach weitere Zeilen abschneiden →
   sichtbar sind weniger als behauptet.
2. **Groß-/Kleinschreibung nur ASCII** (`SearchQuery`): `Pattern.CASE_INSENSITIVE` ohne
   `UNICODE_CASE` → „MÄRZ" findet „März" nicht.
3. **`applyEdit` bei gemischten Zeilenenden** (LF + CRLF in einer Datei): Normalisierung auf das
   dominante Zeilenende kann vorhandene exakte Treffer verlieren oder `\r\r\n` erzeugen. ai-schulung:
   zuerst exakt suchen, nur bei 0 Treffern normalisieren.
4. **`SimpleDiff` Kürzung**: der Zähler zählte nicht nur geänderte Zeilen → wenige Änderungen weit
   auseinander ergaben „showing 500 of 1004" und eine Änderungsstelle fehlte; `abc` → `abc\n` ergab
   kein Diff.
