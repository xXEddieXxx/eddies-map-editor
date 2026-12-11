# Game Plan: professioneller Look und runder Ablauf

Stand 2026-12-10. Grundlage: der Durchgang durch alle Schritte und Werkzeuge anhand von 36
Bildschirmbildern (Europa als Base map, alle fünf Schritte, Done, Territories mit Paint,
Tutorial), die drei Entwürfe P1 bis P3 in der Entwurfssammlung
(https://claude.ai/artifact/1YbMJdztqi3cEBauXDjKR6, Abschnitt „Professioneller Look“) und die
Antworten des Nutzers vom selben Tag.

## Entscheidungen

| Frage | Entscheidung |
|---|---|
| Richtung für den Look | **P2 „Eine Leiste“**: Done in der Kopfzeile, Schritt und Werkzeuge in einer neutralen Leiste, der Satz als Pille über der Karte, Zoom auf der Karte, Seitenleiste schmal |
| Inseln einer Base map | Bleiben, wie sie kommen. Der Editor entscheidet nichts. Dafür ein gut sichtbares Werkzeug **Join**, Insel für Insel; kein automatisches Zusammenlegen |
| Viele Seezonen bei Fill sea | Keine feste Vorgabe für die Zahl. Automatische Vorschläge (Fill, Grid…) zeigen **vorher eine Vorschau** auf der Karte mit der Zahl, die entsteht |
| Paint nach Done | Bleibt ein Menü wie heute. Das **Tutorial erklärt es** als zentrales Werkzeug |
| Dialog bei Done | **Kurze Zusammenfassung**, die Liste zeigt nur Unbenannte, der Rest eingeklappt |
| Tutorial | **Zwei Teile**: „Draw your map“ und „Make it playable“ |
| Dokument | Dieser Arbeitsplan. Die Guide wird je Paket mitgepflegt |

## Reihenfolge

Jedes Paket endet mit: Tests grün, Review bestanden, Bildschirmbilder neben dem Entwurf
verglichen, der Nutzer probiert es aus. Nach jedem Paket ist ein guter Punkt für einen Commit.
Vor Paket 1 den jetzigen Stand committen: der Arbeitsbaum ist sehr groß.

### Paket 1: Der Look P2 im Zeichenmodus

Was der Nutzer sieht:

- **Kopfzeile**: Kartenname, die Marke „Drawing“, Undo, Redo, Save und rechts der Hauptknopf
  *Done: make territories*. Die eigene Zeile „Drawing a new map“ entfällt, Done gibt es oben nur
  noch einmal (Schritt 5 behält seinen).
- **Eine Leiste über der Karte**: Nummernkreis und Titel des Schritts („② Territories · draw
  borders“), ein Trennstrich, die Werkzeuge mit Symbol und Name. Neutraler Grund; die Farbe des
  Schritts nur als Nummernkreis, Unterstrich und am gewählten Schritt im Panel.
- **Kurze Namen**, damit sie auch bei 1280 px bleiben: *Move* und *Names*; der volle Name und der
  Satz stehen im Tooltip.
- **Der Satz als Pille** oben über der Karte („Draws borders · Drag a line …“), statt einer
  eigenen Zeile. **Zoom** unten rechts auf der Karte.
- **Karte**: zentriert auf neutralem Grau, das Blatt mit leichtem Schatten, damit sein Rand klar
  ist.
- **Seitenleiste** im Zeichenmodus eine schmale Symbolspalte (Draw gewählt, der Rest grau mit
  Tooltip „After Done“).
- **Panel rechts**: eine linke Kante, feste Abstände (8, 12, 16, 24 px), eine Schriftskala,
  Kacheln und Liste im selben Stil, *Fill* und *Cell size* in der Kachel *Place points*.
- **Aufgeräumt**: *Stop* entfällt in Draw (ein Werkzeug bleibt gewählt, Esc bricht eine Geste
  ab); Schritt 5 ohne leere Werkzeugzeile; Hinweise werden nicht mehr mitten im Satz gekürzt,
  sondern umbrochen.

Fertig heißt: die Bildschirmbilder der Schritte 1 bis 5 bei 1440 und 1280 px, hell und dunkel,
sehen aus wie P2; nichts abgeschnitten; die Karte springt nicht, wenn die Pille wechselt.

### Paket 2: Der Ablauf in Draw

- **Join** (Schritt 2 und 3, in der Leiste): erst die Insel anklicken, dann das Gebiet, zu dem
  sie gehören soll. Beide tragen danach einen Namen und werden bei Done ein Gebiet mit zwei
  Umrissen. Ein Undo-Schritt; noch einmal auf die Insel und „own territory“ löst es. Verbundene
  Inseln zeigen keinen eigenen Namen auf der Karte.
- **Vorschau für automatische Vorschläge**: *Fill land*, *Fill sea* und *Grid…* zeigen ihr
  Ergebnis zuerst nur als Vorschau auf der Karte, mit der Zahl („about 35 sea zones“). *Cell
  size* ändert die Vorschau sofort. Erst *Apply* zeichnet; *Cancel* lässt die Karte, wie sie war.
- **Punkte**: die Werkzeuge bleiben sichtbar, wenn *Place points* an ist. Nach *Draw these
  borders* endet der Punkte-Modus, und man sieht das Ergebnis ohne Punkte und Vorschau darüber.
- **Namen auf der Karte**: keine Überlappungen mehr (der größere gewinnt, der andere erscheint
  beim Hineinzoomen).
- **Move borders**: die Vorschau dünner und ruhiger, der Kreis ein feiner Ring.
- **Schritt 4**: Terrain und Labels an einem Ort (die Knöpfe zum Hinzufügen neben der Wahl in
  der Leiste, das Panel für das gewählte Stück und das Relief).
- **Liste im Panel**: A bis Z, unbenannte zuerst, mehr Zeilen sichtbar.

Fertig heißt: die Zufallstests für Move borders bleiben ohne Verlust; Join und Vorschau mit
Tests gegen das echte Done; Bildschirmbilder der neuen Zustände.

### Paket 3: Done

- **Dialog**: oben eine Zeile („69 territories, 35 sea zones. 4 have no name yet.“), darunter nur
  die Unbenannten mit Namensfeld und Vorschaubild; *Show all names* klappt den Rest auf. Ist alles
  benannt, genügt ein Klick auf *Make territories*.
- **Direkt nach Done**: keine blauen Punkte auf allen Gebieten („185 changed“): frisch gemachte
  Gebiete gelten nicht als geändert. Gebietsnamen bei eingepasster Karte lesbar.

### Paket 4: Territories im selben Look

- Die Leiste von Territories wie in Draw: Überschrift, Werkzeuge mit Symbol und Name (*Select*,
  *Paint ▾*, *Places ▾*, *Borders ▾*, *Reshape*), der Satz als Pille. *Paint ▾* bleibt ein Menü.
- Dieselben Wörter für dasselbe: der Knopf, der einen Modus beendet, heißt überall gleich.
- Die Seitenleiste, die Kopfzeile und das Panel im Raster von Paket 1.

### Paket 5: Tutorial in zwei Teilen

- **Teil 1 „Draw your map“**: Rundgang, Land, Grenzen und Namen, ein Land teilen, Join an einer
  Insel, Seezonen mit Vorschau, Look, Done.
- **Teil 2 „Make it playable“**: Paint als zentrales Werkzeug, Nationen, Land, Hauptstädte,
  Einkommen, Fabriken, Einheiten, Nachbarn, Check und Play, „What a playable game needs“.
- Jeder Teil hat ein eigenes Ende; Teil 2 startet direkt danach oder später von der Startseite
  und aus dem File-Menü.
- Kürzere Texte (höchstens drei Zeilen je Karte), „✓ Well done“ gehört zur beendeten Lektion,
  nicht über den Titel der nächsten; die Karte verdeckt die Karte möglichst wenig.
- Der Fortschritt angefangener Tutorial-Karten bleibt erhalten.

### Paket 6: Der Rest im selben Look

- Die übrigen Werkzeuge (Leisten, Panels, Listen), die Startseite und die Dialoge im Raster und
  in der Schrift von Paket 1. Kein Umbau von Abläufen, nur das Aussehen.
- Die Bilder der Guide neu (`GuideScreenshots`, braucht einen Bildschirm), `CHANGELOG.md`.

## Später, nicht in diesem Plan

- Linien wirken bei mehr als 100 % Zoom grob (dick und treppig): eine Frage der Darstellung, die
  eigene Arbeit braucht.
- *Another TripleA map…*: vier winzige Reststücke bekommen den Namen eines Nachbarn; Seen ohne
  Gebiet werden im Hinweis nicht mitgezählt.
- Bilder über 50 Millionen Pixel (#89), der gerade Ostrand von Russland in der Vorlage Europa.

## Offene Fragen an den Nutzer

Keine, die den Start aufhalten. Beim Ausprobieren von Paket 1 zu klären: ob die Farbe je Schritt
als Akzent reicht oder die Leiste doch getönt sein soll.
