# Plan: Tutorial „Your first map“

Stand 2026-12-09. Entschieden vom Owner: geführt im **echten Editor** (kein eigener Assistent),
bis zur **spielbaren Karte**. Ein Anfänger lernt dieselbe Bedienung, die Erfahrene nutzen.

## Einstieg

- Startseite: eine vierte Karte **Your first map** („A guided tour, about 15 minutes“), dazu
  File ▾ › *Tutorial: your first map…*.
- Das Tutorial legt eine Übungskarte an (Name fragen, Ordner wie bei New map) mit einer kleinen
  **Base map** (Iberia und Frankreich: Spanien, Portugal, Frankreich), damit jede Lektion
  vorhersehbar ist.

## Die Tutorial-Karte

- Eine schmale Karte unten links über der Karte (nicht modal, verschiebt nichts): Titel, zwei
  Sätze, was zu tun ist, Fortschritt „Lesson 3 of 12“, Knöpfe *Back*, *Show me* (markiert den
  Knopf noch einmal), *Do it for me* (wo das sicher geht), *Skip*, *Quit tutorial*.
- Der nächste Knopf oder das nächste Feld wird mit einem ruhigen Rahmen in der Akzentfarbe
  markiert (kein Blinken), per Accessible Name gefunden; ist er nicht sichtbar (anderes Werkzeug),
  sagt die Karte, wohin („Open Territories first“) und markiert das.
- Eine Lektion ist erledigt, wenn ihr Prüfpunkt im Projekt stimmt (zB Gebiet gemalt, Nation
  da, Besitz vergeben; nach Done die `MapGuide`-Schritte); dann ✓, kurz „Well done“ und weiter.
  Undo kann eine Lektion wieder öffnen.
- Pausierbar: Fortschritt pro Map in Java preferences; beim Öffnen der Übungskarte geht es weiter.

## Lektionen

1. **Welcome** – was eine TripleA-Map ist, was wir bauen. *Start*.
2. **Your countries** (Draw, Schritt 2): die Base map ist da; Territory wählen, Spanien anklicken.
3. **Paint a territory**: *+ New territory* „Catalonia“, ein Stück Spaniens übermalen.
4. **Sea zones** (Schritt 3): *Fill sea*, dann *Draw these borders* (oder zwei Seezonen malen).
5. **A look** (Schritt 4, optional): einen Stempel *Capital* auf Madrid setzen; Relief erklären.
6. **Done**: *Done: make territories*, die Namensliste ansehen, übernehmen.
7. **Nations** (Nations): zwei Nationen anlegen bzw. umbenennen, Farbe wählen.
8. **Give land** (Territories › Paint › Owner): jeder Nation ihr Land malen.
9. **Capitals** (Paint › Capital): je eine Hauptstadt.
10. **Units** (Territories, Units at the start): Einheiten in ein Gebiet je Nation.
11. **Neighbours** (Connections): *Find neighbours again…*, ankreuzen, übernehmen.
12. **Check, save, play**: Check (F6), Save, Play – die eigene Karte in TripleA.
Am Ende: Glückwunsch, Links zu Home-Leitfaden, Playbook und Publish.

## Technik

- `Tutorial` (Lektionen: Titel, Text, Ziel per Accessible Name, Prüfpunkt, optional „Do it for
  me“), `TutorialCard` (die Karte), Markierung über die Glass Pane des Fensters.
- Keine neuen Wege in der App: jede Lektion nutzt vorhandene Knöpfe; „Do it for me“ ruft
  dieselben Methoden wie die Knöpfe.
- Tests: Lektionen in Reihenfolge, Prüfpunkte, Fortsetzen nach Neustart, Abbrechen lässt die
  Karte stehen.
