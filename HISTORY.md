# Historie

## 2026-12-25: Erste Version
- App: aktuelles Wetter, 24-Stunden-Verlauf (Temperatur, Regen, Wind, gefühlt), heute + 5 Tage mit aufklappbarem Stundenverlauf
- Orte: Suche, Standort, Sortieren, Löschen; Einstellungen für Einheiten, Design und Intervall
- Widget 6×2: „Kompakt“ (A) und „Umschaltbar“ (B, Tage | Stündlich mit 8 Stundenwerten), eigener Ort pro Widget
- Daten: Open-Meteo, Zwischenspeicher als JSON-Datei, Aktualisierung über WorkManager
- Build: GitHub Actions erzeugt Debug-APK als Artefakt „Wetter-APK“

## 2026-12-25: Release-APK
- GitHub Actions auf v5 angehoben (Node-20- und setup-java-Warnung)
- Jeder Push auf main baut eine Release-APK und veröffentlicht sie als GitHub-Release `v1.0.<Build>`
- Fester Download-Link: `releases/latest/download/Wetter.apk`; gleicher Schlüssel wie bisher

## 2026-12-25: Ladefehler behoben
- Ursache: Präfix „wx“ für die temporäre Datei war zu kurz (mindestens 3 Zeichen), dadurch scheiterte jeder Abruf nach dem Laden
- Fehlermeldungen unterscheiden: keine Internetverbindung, Wetterdienst antwortet nicht, interner Fehler (auch bei der Ortssuche)
- Tests für Speichern/Laden und Fehlermeldungen ergänzt
- Offen: Test mit echter Open-Meteo-Antwort (Tageslimit der API war erreicht), bisher nachgebaute Antwort

## 2026-12-25: Fehler aus der QA behoben
- Widget zeichnet sich zu jeder halben und vollen Stunde neu, auch ohne Netz; leeres Widget mit zweizeiligem Text; Einrichtung behält die Auswahl beim Drehen
- GPS: nach Ortswechsel (über 3 km) kein altes Wetter unter neuem Namen; ohne gefundenen Standort lädt der zuletzt gewählte Ort; frische Daten werden beim Öffnen nicht neu geladen
- Diagramm: Antippen berücksichtigt den Rand und trifft die richtige Stunde
- Abruflimit (429): eigener Hinweis, letzte Daten bleiben sichtbar, 30 min keine automatischen Abrufe; abgelehnte Verbindung gilt nicht mehr als „kein Internet“
- Kleinigkeiten: zurückgestellte Uhr, fehlende Windrichtung, Zwischenspeicher wird in einem Schritt ersetzt; Tests ergänzt

## 2026-12-25: Update-Button, gebündelte Releases
- Einstellungen zeigen die installierte Version und suchen per Button nach Updates (GitHub-Releases); neue Version wird geladen, Android öffnet die Installation
- Neue Berechtigung REQUEST_INSTALL_PACKAGES, FileProvider für die geladene APK
- Push auf main testet und baut nur noch (APK als Artefakt); Release nur per workflow_dispatch nach bestandener QA und Testfällen
- Standort: Suche bricht nach der ersten Freigabe nicht mehr ab; ein laufender Hintergrundabruf speichert nach einem Ortswechsel keine Werte vom alten Ort

## 2026-12-25: Widget „Umschaltbar“ nutzt den Platz (Variante 1)
- Spalten füllen die ganze Höhe: Zeilen mit Gewichten, Schrift passt sich an (autoSize), auch wenn der Launcher das Widget skaliert
- Tage: Höchst- und Tiefstwert nebeneinander, darunter Regenwahrscheinlichkeit; Stündlich: acht Stunden mit Regenwahrscheinlichkeit (ab 110 dp Höhe)
- Kopfzeile etwas größer; Ansicht „Kompakt“ unverändert
- Kopfzeile: Uhrzeit steht vor dem Wettertext, damit sie bei langen Texten nicht abgeschnitten wird; Umschalter etwas schmaler

## 2026-12-25: Orte im Widget wechseln
- Tippen auf den Ortsnamen (bei „Kompakt“ auf das linke Feld) zeigt den nächsten Ort der Widget-Liste, Pfeil nur bei mehreren Orten; jedes Widget merkt sich seinen Ort
- Lupe im Widget „Umschaltbar“ öffnet ein Suchfenster (PlaceSearchActivity); der Ort kommt in App- und Widget-Liste und erscheint sofort
- Einstellungen › Orte im Widget: eigene Liste für alle Widgets, sortieren, entfernen, hinzufügen; Startwert sind alle gespeicherten Orte
- Hintergrundabruf lädt alle gespeicherten Orte, der Sofortabruf nur veraltete
- Umschalter heißt „Tage | Std.“
- Folgt ein Widget der App, bleibt deren gewählter Ort beim Durchtippen erreichbar, auch wenn er nicht in der Widget-Liste steht; Wiederholungen nach Fehlern laden nur Veraltetes
