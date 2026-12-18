# Output-Trim-Service

> **Status:** ✅ done · **Technische Heimat:** `org.sterl.llmpeon.shared.OutputTrim` (core) ·
> Verwandt: [Tool-Guardrails](tool-guardrails.md) · [Shell Tool](shell-tool.md) ·
> [Tool-Output-Disclosure](tool-output-disclosure.md) · [temp-file-tool.md](temp-file-tool.md)

## Ziel

Eine geteilte Kürzungs-Funktion im Core, damit kein Tool-Ergebnis den Kontext sprengt und keine Ausgabe den
Speicher — an **einer** Stelle, ohne eigenen Lebenszyklus. **WEIL** ein Agent sich mit einem einzigen
`shellRunCommand` eine minifizierte Datei mit Megabyte-Umfang in den Kontext geholt hat (us4g, 2026-10-13).

## SOLL

1. **Kürzen für das Modell:** `OutputTrim` kürzt einen Text auf Kopf (1/3) + Ende (2/3) — Ende größer, weil
   Fehler in Build-Logs hinten stehen —, auch innerhalb einer einzelnen Zeile. Wann und auf wie viel gekürzt
   wird und welcher Vermerk folgt, regelt allein [R-TG-2](tool-guardrails.md); `OutputTrim` hängt selbst
   keinen Vermerk an.
2. **Speicher schützen:** ein Fenster puffert über einer festen Grenze nur Kopf + Ende, nie alles im Heap —
   genutzt von der Shell ([R1](shell-tool.md)).
3. **Keine Zeichen-Grenze je Werkzeug, keine Zeilenkappe** (Paul 2026-12-15) — die frühere
   Je-Zeile-Kappe 500 und der Default 10.000 je Werkzeug sind entfallen.

## Offen (später)

- Read-Tools (Clamp) auf die Komponente = eigenes Inkrement, keine Eile
  ([open-points.md](../../docs/open-points.md)).
