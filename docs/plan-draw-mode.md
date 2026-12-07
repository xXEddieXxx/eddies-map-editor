# Plan: Zeichenmodus („Draw a map“) und bessere Territory-Werkzeuge

Stand 2026-12-05. Ziel: Ein Map Maker macht aus einer leeren Fläche oder einer vorhandenen Karte
eine lebendige Karte, ohne ein Grafikprogramm, und die Territory-Werkzeuge erkennen zuverlässig,
was er zeichnet.

## Ausgangslage

- Startseite: zwei Karten, *Open a map…* und *New map…* (`StartPage.newCard`).
- Schon da: Draw borders (Stift, Kreis, Radierer), Make territories / Redraw borders
  (`MapPicture.detect`, `RedrawDialog`), Split, Merge, Relief (`ReliefMaker`), Texturen
  (`Textures`, `TextureFinder`), Resize, Zeichnen direkt ins Bild bei großen Karten.
- Issue #14 (Raster aus Territorien) ist fertig auf `origin/grid-of-territories`
  (`TerritoryGrid`, `GridDialog`, 934 Zeilen mit Tests), aus dem Release genommen.
- Verwandt: #18 Overlay (Bilder und Text auf einer Ebene über der Karte), #7 vergrößerte Karte
  unscharf.

## Phase 0 – Bugs der Territory-Werkzeuge zuerst (Voraussetzung für alles andere)

Der Zeichenmodus erzeugt nur dann Territorien, wenn die Erkennung hält. Deshalb zuerst:

1. **Fälle sammeln**: von den Usern die konkreten Karten/Bildausschnitte, wo Linien oder
   Territorien nicht erkannt werden. Jeder Fall wird ein Test mit kleinem Bild
   (`MapPictureTest`), der heute rot ist.
2. **Verdächtige Stellen in `MapPicture`**:
   - feste Dunkelgrenze `DARK = 64`: helle oder farbige Linien, Antialiasing → Linie aus der
     Bildfarbe lernen (`lineStyle` gibt es schon) statt fester Schwelle;
   - Lücken, wo Linien fast zusammenlaufen → Lücken bis n px schließen, im Dialog anzeigen;
   - kleine Inseln fallen unter die Mindestfläche oder bleiben Teil der Seezone.
3. **Inseln zusammensetzen**: eine Insel per Klick einem Land-Territorium zuordnen
   („Add island to…“ / Mehrfachauswahl), auch wenn sie bisher in der Seezone steckt; Inselgruppe
   als ein Territorium. Baut auf `mergeTerritories` und `MapFiles.withMerged` auf.
4. **Fehlende Werkzeuge**: Liste mit den Usern abstimmen (offene Frage unten).

**Befund 1911 / Schweiz (2026-12-05).** Die Schweiz und ihre Nachbarn werden richtig erkannt.
Die Linien sind sauber schwarz, `DARK = 64` ist also nicht schuld. Diese Fehler gibt es:

- **Alsace und Champagne werden ein Gebiet.** Ihre Grenzlinie hat bei (1868,934) eine
  1-px-Lücke, und die Füllung läuft hindurch (`MapPicture.keptRegions`/`fill`). Lücken werden
  nie geschlossen.
  - Fix: Ein gefundenes Gebiet mit zwei oder mehr bekannten Zentren wird noch einmal erkannt,
    diesmal mit geschlossenen Lücken bis 2 px.
  - Test: zwei Kammern, deren Trennlinie diagonal 1 px unterbrochen ist; erwartet werden zwei
    Gebiete.
- **Jede Änderung nahe der Schweiz verändert auch Alsace.** `MapFiles.withBordersFrom(image,
  region)` prüft nur Territorien nahe der Region. Champagne fehlt dort, daher meldet
  `groups()` nicht, dass Land von Champagne wandert. Nimmt man die Änderung an, überlappen sich
  Alsace und Champagne.
  - Fix: Ein Territorium, dessen alter Umriss von einem angenommenen Gebiet überdeckt wird,
    kommt in die Menge der neu gezeichneten, oder das gilt als `Move`.
- **Inseln fallen ins Meer.** Wird eine Küstenlinie radiert, werden Insel und Seezone ein
  Gebiet, denn nur schwarze Linien trennen Gebiete, der Wechsel Land/Meer nicht (`isWater`
  kommt erst danach).
  - Fix: Die Füllung stoppt am Wechsel zwischen Land und Meer.
  - Inseln zu einem Territorium verbinden bleibt Sache von *Merge into…* oder eines neuen
    „Add island to…“.

**Stand 2026-12-06:** Die 1-px-Lücke ist geschlossen. Damit verändert eine Änderung an der
Schweiz Alsace nicht mehr mit. Eine radierte Küste lässt die Insel nicht mehr ins Meer fallen
(`MapPicture.partedAtGapsAndCoasts`). Eine Insel in einer Seezone lässt sich per Klick in
*Merge into this…* einem Land zuordnen. Phase 0 ist damit fertig.

Fertig, wenn: jeder gemeldete Fall einen grünen Test hat und auf der Demo-Karte keine
Regressionen sind.

## Phase 1 – Dritter Button auf der Startseite: „Draw a map…“

Eine dritte Karte neben Open und New: *Draw a map…* – „Start from a blank sheet, a grid or a
map you have“. Der Assistent (wie `NewMapWizard`, gleicher Name-/Ordner-Schritt) bietet:

- **Leeres Blatt**: Größe (Vorlagen und eigene), Meer- und Landfarbe;
- **Raster** (#14, Branch einbauen): Quadrate, Hexagone, versetzt; danach frei weiterzeichnen;
- **Vorhandene Karte/Bild**: wird zur unteren Ebene, man zeichnet darüber.

Danach öffnet sich die Karte direkt im Zeichenmodus. Der Branch `grid-of-territories` wird
rebased und nur hier angeboten; der Eintrag im Bildmenü fällt weg.

**Stand 2026-12-07:** Gebaut sind die Startkarte *Draw a map…* und der Assistent mit leerem
Blatt, Raster (`TerritoryGrid`, `GridChoice`) oder Bild. Danach öffnet die Karte in Territories
mit gestartetem *Draw borders*.

## Phase 2 – Der Zeichenmodus (neues Werkzeug „Draw“, auf der Karte)

Ein eigenes Werkzeug neben Territories, mit Ebenen, jede eine Werkzeugleiste:

| Ebene        | Werkzeuge                                                            | Ergebnis                    |
|--------------|----------------------------------------------------------------------|-----------------------------|
| Land & Meer  | Pinsel, Füllen, Formen; Land auf Meer malen ergibt die Küste          | Grundbild                   |
| Grenzen      | vorhandener Stift/Kreis/Radierer, dazu gerade Linie, Einrasten        | Linien im Bild              |
| Gelände      | Texturen frei malen (nicht nur pro Territorium), Berge, Wald, Wüste  | Relief                      |
| Beschriftung & Bilder (#18) | Textfelder mit Schrift-Vorlagen, Bilder/Stempel ziehen | Relief oder decorations.txt |

- Bleibt bearbeitbar: die Ebenen werden als Quelle im Kartenordner gespeichert (zB `draw/`:
  eine PNG pro Ebene und eine kleine Beschreibung); daraus werden `baseTiles` und
  `reliefTiles` erzeugt. TripleA liest `draw/` nicht, stört also nicht.
- „Make territories“ verbindet Zeichnen und Spiel: nach dem Zeichnen werden nur die geänderten
  Bereiche erkannt (gibt es schon: `drawnRegion`, `RedrawDialog`).
- Undo pro Strich nur für den geänderten Ausschnitt, nicht das ganze Bild (große Karten,
  600-MB-Grenze; Muster: `changeInPlace`).
- Vergrößern sauber (#7): entschieden, nicht zu lösen (wont fix, 2026-12-07).

**Stand 2026-12-07 (Schritt B):** Das Werkzeug *Draw* mit der Ebene Land & Meer ist gebaut:
Pinsel Land/Meer mit Größe, jeder Strich ein Undo-Schritt ins Bild mit Küstenlinie, die Maske in
`MapFiles.land`, gespeichert als `draw/land.png`. Draw a map öffnet jetzt in Draw. Noch offen:
Füllen, Formen, die anderen Ebenen.

**Stand 2026-12-07 (Schritt C):** Die Ebene Gelände (*Terrain*) ist gebaut: Texturen frei mit
dem Pinsel malen, über Grenzen hinweg, je Strich ein Undo-Schritt in `MapFiles.terrain`,
gespeichert als `draw/terrain.png`, die Namen in `draw.terrain.<n>`. `ReliefMaker` legt sie über
die Texturen der Territorien; ein hier gemachtes Relief wird nach jedem Strich dort neu gemacht,
sonst bietet das Panel *Create relief…*. Noch offen: Füllen, Formen, Beschriftung & Bilder.

**Stand 2026-12-07 (Schritt D):** Die Ebene Beschriftung & Bilder (*Labels & pictures*, #18) ist
gebaut: Texte mit Schrift-Vorlagen (Territory name, Sea name, Region title, Small note; Größe,
Farbe, heller Rand) und Bilder (kopiert nach `draw/pictures/`, Maßstab), per Klick gesetzt,
gewählt, gezogen, mit Pfeiltasten verschoben, mit Entf entfernt; jede Änderung ein Undo-Schritt in
`MapFiles.labels`, gespeichert als `draw/labels.txt`. `ReliefMaker` zeichnet sie zuletzt; ein hier
gemachtes Relief wird über den geänderten Stellen neu gemacht. Noch offen: Füllen, Formen; aus #18
das Overlay einer anderen Karte laden, Drehen, Ausgabe als decorations.txt.

**Stand 2026-12-07 (Formen):** Die Ebene Grenzen (*Borders*) ist gebaut: Formen als
Grenzlinie per Klick (Kreis, Dreieck, Quadrat, Sechseck, Achteck; Größe, Drehung), Vorschau
unter der Maus, je Form ein Undo-Schritt über `MapProject.drawBorder`, so dass *Done: make
territories* sie findet. Dreieck, Quadrat und Sechseck rasten (*Snap*) am Raster der Form ein,
das an der Kartenecke beginnt. Nicht gebaut: Formen als Land füllen, Vieleck mit n Seiten.

**Stand 2026-12-07 (Punkte):** Grenzen hat ein zweites Werkzeug, *Points*: Punkte per Klick
(ziehen, Rechtsklick oder Entf entfernt), Vorschau der Zellen (Voronoi, Land und Meer getrennt
über `MapFiles.land`, `PointCells`); *Fill land* / *Fill sea* setzen Punkte auf ein verwackeltes
Raster der *Cell size* (Seezonen automatisch); *Draw these borders* zeichnet alle Zellgrenzen als
ein Undo-Schritt ins Bild (`MapProject.drawCellBorders`), im Hintergrund, etwa 0,8 s für 530
Punkte auf 4000 × 3000. Punkte werden nicht gespeichert, bleiben aber nach dem Zeichnen bis
*Clear* (Undo, Punkt verschieben, neu zeichnen). Im Zeichenmodus sind Ansichten-Knopf und Legende
ausgeblendet. Nicht gebaut: Gewichte, Lloyd-Glätten.

## Phase 3 – Lebendig machen

- Stempel-Bibliothek in Code gezeichnet (Städte, Häfen, Berge, Bäume), wie die Texturen;
  **Stand 2026-12-07:** gebaut als dritte Art der Ebene Labels & pictures (`Labels.Stamp`):
  City, Capital, Town, Port, Castle, Mountain, Hills, Forest, Battle, Compass rose, in jeder
  Größe, Füllung in der Farbe des Stempels unter dunklen Linien mit dem hellen Rand der Texte;
  *+ Add stamp ▾*, gewählt, gezogen, Größe, Farbe, je Änderung ein Undo-Schritt, gespeichert als
  `stamp;x;y;kind;size;rrggbb` (Schlüssel wie `COMPASS_ROSE`) in `draw/labels.txt`, im Relief zuletzt gezeichnet. Ohne Drehen
  und ohne eigene Stempel;
- Küsteneffekte, Wellen, Schatten als Einstellungen der Ebene (aus `ReliefMaker`);
  **Stand 2026-12-07:** gebaut als Zeile *Coast* der Ebene Land & sea: *Waves* und *Strength %*
  des `ReliefMaker.Look`; nur mit einem hier gemachten Relief: das ganze Relief wird im
  Hintergrund neu gemacht und mit dem Look als ein Undo-Schritt übernommen;
- Schrift-Vorlagen wie Global 1940, Overlay einer anderen Karte laden (#18);
  **Stand 2026-12-07:** *Copy labels from another map…* in Labels & pictures übernimmt
  `draw/labels.txt` einer anderen Karte mit ihren Bildern als einen Schritt, auf die Größe dieser
  Karte skaliert. Ohne eigene Schrift-Vorlagen.

**Phase 3 ist damit fertig.**

**Korrektur 2026-12-07:** Draw ist kein Werkzeug der fertigen Karte mehr. Es gibt Draw nur beim
Anlegen: *Draw a map…* öffnet einen Zeichenmodus (Seitenleiste nur Draw und Territories, oben
„Drawing a new map“ mit *Done: make territories*). Done macht die Territorien; sind sie
übernommen, endet der Modus und Draw ist weg. Eine Karte mit Bild, aber ohne Territorien öffnet
wieder im Zeichenmodus. Spätere Nacharbeit an Territorien geschieht in Territories.

## Reihenfolge und Lieferungen

1. Phase 0 (Bugs, Inseln) – eigene Releases, sofort spürbar für die User.
2. Startkarte + Assistent + Raster (#14).
3. Zeichenmodus Ebenen 1–2 (Land/Meer, Grenzen) mit Speichern der Ebenen.
4. Ebenen 3–4 (Gelände, Beschriftung #18).
5. Phase 3.

Jede Lieferung: Tests grün, `change-check`, AGENTS.md/README/Guide angepasst.

## Risiken

- Speicher und Tempo bei großen Bildern (Ebenen × Kartengröße) – Ebenen in Kacheln halten.
- Umfang: der Zeichenmodus kann ein eigenes Grafikprogramm werden. Grenze: nur was eine
  TripleA-Karte braucht.
- Gespeicherte Ebenen und das Bild in `baseTiles` dürfen nicht auseinanderlaufen
  (Bild von Hand geändert → fragen, welches gilt).

## Entschieden (2026-12-05)

- Das Raster (#14) kommt nur in den neuen Assistenten im Zeichenmodus, nicht ins Bildmenü.
- Der Button heißt *Draw a map…*.
- Die Ebenen werden im Kartenordner gespeichert (`draw/`), sie bleiben bearbeitbar.
- Testfall für Phase 0: die Karte 1911 Theatre Of Empires rund um die Schweiz.

## Noch offen

- Welche Werkzeuge fehlen den Usern genau?
