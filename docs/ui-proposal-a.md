# Entwurf A: Ein Ort pro Ding

Stand 2026-12-09. Grundlage: `docs/ui-inventory.md`, `docs/guide/draw.md`. Bezeichnungen der App
englisch.

## 1. Leitidee

Jedes Ding, an das ein Map Maker denkt – das Kartenbild, Land und Meer, die Grenzlinien, ein
Gebiet, eine Nation, ein Einheitentyp, eine Regel, ein Text –, hat **genau einen Ort**, an dem alle
seine Einstellungen stehen. Jeder andere Ort zeigt den Wert höchstens an und verlinkt dorthin
(„Edit in Nations ›“); doppelte Felder, Menüpunkte und Knöpfe fallen weg. Jeder Name hat eine
Bedeutung, und eine Einstellung über *viele* Dinge (Pinsel) liegt beim selben Ort wie die über
*eines* (Feld).

Streitfall-Regel: **Wem gehört der Wert in der Datei?** Gebiet (territoryAttachment, place.txt) →
Territories; Nation (player, playerAttachment, color.*) → Nations; Einheitentyp → Units; ganze
Karte (Bild, Relief, Anzeige-Schlüssel) → *Picture & look*; Download (map.yml, description) →
Publish; im Zeichenmodus: Land/Meer, Linien, Gelände, Beschriftung je ein Schritt von Draw.

## 2. Zeichenmodus zuerst

### Die Dinge im Zeichenmodus und ihr einer Ort

| Ding | Datei | Der eine Ort |
|---|---|---|
| Vorlage (Referenzbild, Geodaten, andere Map) | draw/reference.*, props `draw.reference` | Draw › **Start from** (oben im Panel) |
| Land und Meer | draw/land.png, Bild | Draw › Schritt **1 Land & sea** |
| Grenzlinien (Gebiete *und* Seezonen) | Bild | Draw › Schritt **2 Borders** |
| Namen der künftigen Gebiete | draw/names.txt | Draw › Schritt 2, Werkzeug **Names**; endgültig in Done's Namensliste |
| Gelände, Beschriftung, Stempel, Bilder, Flüsse | draw/terrain.png, draw/labels.txt | Draw › Schritt **3 Look** |
| Relief (Küste, Wellen, Stärke), Texturen-Bibliothek | Relief-Kacheln, props `relief.*` | **Picture & look** › Relief (auch im Zeichenmodus in der Seitenleiste) |
| Gebiete machen | polygons.txt | **Done: make territories** in der Leiste unter dem Kopf |

### Was sich ändert

**a) Schritt wählt das Ding, die Werkzeugzeile nur das Wie.** Heute steuern zwei Stellen
dasselbe: die Zeilen *Paint:* (Land, Sea, Border) und *Tool:* über der Karte und die Schritte im
Panel, die Paint und Tool setzen und umgekehrt (`fit`, `toStep`; Points, Terrain, Labels leeren die
Zeilen). Neu: **die Zeile *Paint:* fällt weg.** Der gewählte Schritt bestimmt das Ding; die
Werkzeugzeile zeigt nur, was für dieses Ding geht:

| Schritt | Werkzeugzeile über der Karte | Zweite Zeile (Optionen des Werkzeugs) |
|---|---|---|
| 1 Land & sea | **Land \| Sea**, Brush, Bucket, Line, Rectangle, Ellipse, Polygon, Shape | Width; bei Shape: Shape, Size, Rotation °, Snap |
| 2 Borders | Brush, Line, Rectangle, Ellipse, Polygon, Shape, Eraser, **Points**, **Grid…**, **Names** | Width (Eraser); Shape-Felder; bei Points: Cell size, Fill land, Fill sea, Clear, *Draw these borders* |
| 3 Look | **Terrain \| Labels**; Terrain: Texture ▾, Width; Labels: Add text, Add stamp ▾, Add picture…, Add river | – |

Damit gibt es keine erzwungenen Sprünge mehr („Bucket wählt Land“, „Border wählt Brush“), und jede
Option steht an genau einer Stelle: **Werkzeug-Optionen immer in der zweiten Zeile** (heute teils
im Panel: Fill land/sea, Cell size; teils im Banner: *Draw these borders*). Das **Banner** sagt nur
den Zustand („Edits the picture“, „Edits the terrain“, „Edits labels“) mit *Stop*. *Size* heißt nur
noch die Größe einer Form; die Breite von Pinsel und Radierer heißt **Width**.

**b) Fünf Schritte werden drei.**
- 2 *Divide into territories* und 3 *Sea zones* sind dasselbe Ding (Grenzlinien), mit denselben
  Werkzeugen; heute unterscheiden sie sich nur durch das Start-Werkzeug und *Fill sea*. Neu ein
  Schritt **2 Borders** mit dem Satz „Divide the land into territories and the sea into sea zones“;
  Points und Grid fragen *Where: Land / Sea / Everywhere* wie heute Grid.
- 5 *Done* als Schritt fällt weg: Done steht schon in der Leiste unter dem Kopf. Der eine Knopf
  bleibt dort; er wird primär, sobald 1 und 2 ihr ✓ haben. Das Panel endet mit einer Zeile
  „Ready? **Done: make territories** is in the bar above.“
- Schritte heißen **1 Land & sea**, **2 Borders**, **3 Look**; ✓ wie heute (1 bei Land, 2 bei
  gezogenen Linien).

**c) Ein Ort für „Start from“.** Heute: Referenzbild-Zeile über den Schritten, *From a picture…*
(startet *Take from reference*), *Borders from geodata…* und *From another map…* in Schritt 1.
Alle drei liefern Land, Linien und Namen zugleich, gehören also keinem einzelnen Schritt. Neu ein
Abschnitt **Start from** über den Schritten, nach Gebrauch zugeklappt:
- **Reference picture…** – laden, dann darunter (nur solange eins da ist) Show, Move/scale,
  See-through %, X/Y/Scale, Fit, Remove und **Take from it** (Tolerance, Gaps, *Take as: Land /
  Borders / Both*, Clear im Banner, da es ein Modus ist).
- **Real countries…** (heute *Borders from geodata…*).
- **Territories of another map…** (heute *From another map…*).
*From a picture…* in Schritt 1 entfällt (gleiche Sache wie *Take from it*).

**d) Namen: eine Bedeutung.** Heute benennen drei Dinge die künftigen Gebiete: Namen aus Geodaten
und anderer Map (`nameHints`), getippte Labels mit Font *Territory name* / *Sea name*, und Done's
Liste. Ein Label ist aber Aussehen (es landet im Relief), und das Spiel schreibt Gebietsnamen
selbst – doppelter Name auf der Karte ist die Folge. Neu:
- **Names** ist ein Werkzeug in Schritt 2: Klick setzt einen Namenspunkt, Klick auf einen
  vorhandenen ändert ihn, Delete entfernt ihn – dieselben Punkte, die Geodaten und andere Map
  setzen (heute nur sichtbar, nicht bearbeitbar).
- Labels benennen keine Gebiete mehr; die Font-Vorgaben heißen **Large label**, **Sea label**,
  **Region title**, **Small note**.
- Done's Namensliste bleibt der letzte, eine Ort zum Korrigieren.

**e) Relief und Texturen nur in Picture & look.** Heute: Coast-Zeile (*Waves*, *Strength %*) in
Schritt 1, *Create relief…* in Schritt 1 und 4, *Import texture…* in *Terrain ▾*, dazu Map look ›
Relief und Territories › Paint › Textures. Neu: Draw zeigt in Schritt 3 nur eine Zeile „The game
shows terrain, labels and rivers only in the relief · **Relief in Picture & look ›**“. Coast-Zeile
und *Create relief…* in Draw entfallen; *Texture ▾* endet mit „Manage textures in Picture & look ›“.
Picture & look steht im Zeichenmodus ohnehin neben Draw.

**f) Gleiche Werkzeuge vor und nach Done.** Territories › *Draw borders* nach Done bekommt
**dieselbe** Werkzeugzeile wie Draw › 2 Borders (Brush, Line, Rectangle, Ellipse, Polygon, Shape,
Eraser; gleiche Symbole, Namen, Width) statt eigener Freihand/Linie/Kreis/Radierer. Land und Meer
malen bleibt Draw allein (Draw nur beim Anlegen). Points und Grid bleiben im Zeichenmodus.

**g) Zeichenmodus-Seitenleiste:** Draw, Picture & look (umbenannt aus Map look). Im Zeichenmodus
zeigt Picture & look nur Picture (Resize, Save as a file) und Relief; *Load another picture…* und
alles, was Gebiete braucht (Namen, Marker, Einheiten), ist bis Done aus. Das Bild-Menü der Karte
gibt es nicht mehr (siehe 3): im Zeichenmodus wäre *Make territories again* ohnehin Done.

**h) Done und die Namensliste** bleiben wie heute (Land und Seezonen getrennt, *Sea Zone*-Vorsilbe,
rote Doppelnamen). Einzige Änderung: Namen kommen nur aus Namenspunkten (d), nicht aus Labels.

### Doppelt heute, ein Ort danach

| Heute doppelt | Danach |
|---|---|
| Paint-Zeile und Schritte | Schritt wählt das Ding |
| Done in Leiste und Schritt 5 | Leiste |
| *From a picture…* und Referenzbild › Take | Start from › Reference picture › *Take from it* |
| Coast-Zeile, 2× *Create relief…* in Draw, Map look › Relief | Picture & look › Relief |
| *Import texture…* in Draw, Territories, Map look-Link | Picture & look › Relief › Textures |
| Labels *Territory name* / Namen-Hinweise / Done-Liste | Names-Punkte + Done-Liste |
| Draw › Border-Werkzeuge und Territories › Draw borders (andere Werkzeuge) | ein Werkzeugsatz |
| Fill land/sea im Panel, *Draw these borders* im Banner | zweite Werkzeugzeile |
| „From another map“ (Draw, Guides, Files: drei Bedeutungen) | *Territories of another map…* (Draw), *Copy labels from another map…* (Draw 3), *Open another map's folder to read…* (Files) |

## 3. Der Rest der App, kurz

**Seitenleiste**: Home · **Map**: Territories, Connections, Canals, Terrain effects, **Picture &
look** · **Players**: Nations, **Alliances** (war Politics), Technology · **Units & economy**: Units,
Production · **Game flow**: Turn order, Game options, Triggers, **Objectives** (neben Triggers),
Actions · **Notes & sound**: Game notes, Sounds (**Texts entfällt**) · **Share**: Publish ·
▸ Advanced: Attachments (+ Variables), Files · unten **Help & settings ▸** (statt Guides & links).

**Kopf**: File ▾ = Open, New map, **Draw a map**, Recent, Find (Ctrl+K), Export as zip, Play with,
Show in Explorer, Close. Weg: Rename map, Publish, New game, Show all options, Update-Punkte, About
(→ Help & settings). Das **Spielmenü** neben dem Kartennamen ist immer sichtbar: Spiele, *New game
from this one…*, *Rename this game…*.

**Bild-Menü über der Karte fällt weg**: *Show the map picture* → View ▾; alles andere → Picture &
look › Picture. **Rechtsklick** bleibt (gehört zu Territories › Places); *Units overflow* auch im
Panel. **Startseite**: *About ›* wird *Help & settings ›*.

## 4. Verstreute Themen nach dem Zeichenmodus → ein Ort

| Thema | Der eine Ort | Wird Link / fällt weg |
|---|---|---|
| Gebiete aus dem Bild machen | Territories › *Make territories* (fester Knopf) | Bild-Menü weg; *Redraw from a picture* → Picture & look › *Load another picture…* mit Haken „Make territories from it“ |
| Bild laden, Resize, Bild speichern | Picture & look › Picture | Resize aus „Units“ weg; *Export territory pictures* wird Wahl in *Save as a file…* |
| Relief, Texturen-Bibliothek, kleine Karte, preview.png | Picture & look | Territories › Paint › Textures nur Zuweisung; Publish-Checkliste „Fix ›“ |
| Hauptstadt | Territories | Nations: *Has no capital* bleibt, *May have no capital* entfällt (setzt `whole`) |
| Namen auf der Karte | je Gebiet Territories; *Show every name again* in Territories ⋯ | Picture & look nur kartenweiter Haken |
| Geländeeffekte | Definition Terrain effects, Zuweisung Territories | Links |
| Einheiten einfärben | Nation: Nations › Unit pictures; Typ behält Farben: Units | Map look › *A nation's units* weg |
| Einheitenbilder | Units › Picture, *For: All nations / Germans / …* | Nations zeigt Vorschau + Link |
| Einheitenkosten | Units › Cost | Production zeigt an; editierbar nur Regeln mit mehreren Einheiten/Ressourcen |
| Start-PUs und -Ressourcen | Nations › *At the start* | Production › Resources nur Name und Icon |
| Bündnisse und Beziehungen | Alliances (Mitglieder, Matrix, Typen) | Nations › Alliance wird Anzeige + Link |
| Spieloption nötig | Game options | überall dieselbe Zeile „Needs the game option X · [Turn on] · Game options ›“ |
| Texte | beim Ding: Objectives, Triggers, Actions, **Units › Tool tip** | Texts entfällt; Fremd-Präfix wird Problem mit Fix in Objectives |
| Zufall und Anzahl | überall *Chance* („2 in 6, about 33 %“), *How often* | Actions/Objectives übernehmen die Assistent-Felder |
| Entfernen in Attachments | wie im Fach-Werkzeug (Text geht mit) | Kopf „Edit in Triggers ›“ |
| Variablen | Attachments | aus Game options weg |
| Umbenennen | Map-Name: Publish; Spielname: Spielmenü | File/Home/Files-Rename weg |
| Publish, Ordner, Zip | Publish (Seitenleiste); Ordner und Zip im File ▾ | Publish-Checkliste verlinkt |
| Game version | Publish, als Schritt mit Undo | – |
| Editor-Einstellungen | Help & settings | aus File ▾ weg |

Unverändert, weil schon ein Ding je Ort: Pinsel und Felder in Territories, Platzierungen,
Unpassierbar, Stapel-Limits (Typ/Nation), Einheiten zu Beginn (Karte/Hand), Check, Probleme.

## 5. Durchgang: „Europe 1914“, 150 Gebiete, 6 Nationen, flache Farben

**Im Zeichenmodus** (Draw a map, Blatt 4000 × 3000):
1. **Start from › Real countries…**: Europe, Miller, Land + Borders + Names. Ein Ort für die
   Vorlage, statt Referenzzeile oben und drei Knöpfe in Schritt 1.
2. **1 Land & sea**: Brush mit Land, Küsten nachbessern. Kein *Paint:* zu wählen.
3. **2 Borders**: Länder in Provinzen teilen (Line), **Points › Fill sea**, *Draw these borders*
   für Seezonen – alles in derselben zweiten Zeile, kein Wechsel zu Schritt 3. **Names**: fehlende
   Provinznamen setzen, wo sie liegen.
4. **3 Look** übersprungen (flache Farben). Kein Relief-Knopf lenkt ab.
5. **Done** in der Leiste: Namensliste prüfen, *Sea Zone*-Vorsilbe lassen, nehmen.

**Danach**:
6. **Nations**: drei umbenennen, drei hinzufügen, Farbe, Flagge, *At the start* 30 PUs (nur hier).
7. **Alliances**: Entente / Central Powers, Start-Matrix.
8. **Territories**: Paint › Owner über die Karte; Capital-Pinsel; Units at the start.
9. **Units**: Kosten, Bilder (*For: Germans*); Einfärbung der Nation in Nations.
10. **Connections** › *Find neighbours again…*, *Tick all*.
11. **Picture & look**: Namen/PU-Marker, Einheitengröße, *Update the small map*, *Make preview.png*.
12. **Check** im Kopf, dann **Publish**: Name, Version, Beschreibung, „Fix ›“-Links, Zip.

Jeder Schritt hat genau einen Ort; Home's „Next“ öffnet ihn.

## 6. Was wegfällt, was umbenannt wird

**Weg** – Draw: Zeile *Paint:*, Schritt 5, Schritt 3 als eigener Schritt, *From a picture…*,
Coast-Zeile, *Create relief…* (2×), *Import texture…* im Terrain-Menü, Labels als Namensgeber.
Rest: Werkzeug Texts, Bild-Menü, File ▾-Punkte (s. 3), Home › Rename, Files › Rename und Show in
Explorer, Map look › Resize / *A nation's units* / *Show all*, Nations › *May have no capital* /
*Import pictures…* / Alliance-Feld, Production › Start-Mengen, Game options › Variables.

**Umbenannt**
| Alt | Neu |
|---|---|
| Draw-Schritte 1–4 | 1 Land & sea, 2 Borders, 3 Look |
| *Borders from geodata…*, *From another map…* | *Real countries…*, *Territories of another map…* (unter Start from) |
| Size (Pinsel, Radierer) | Width |
| Font *Territory name*, *Sea name* | *Large label*, *Sea label* |
| Map look | Picture & look |
| Politics | Alliances |
| Texts & sound, Guides & links | Notes & sound, Help & settings |
| *Copy from another map*, *Add a map to copy from* | *Open another map's folder to read…* |
| *Succeeds on a roll of*, *Times it pays* | *Chance*, *How often* |

## 7. Risiken und Aufwand

| Änderung | Aufwand | Klassen | Risiko |
|---|---|---|---|
| Draw: Paint-Zeile weg, 3 Schritte, Werkzeugzeile je Schritt, Optionen in zweite Zeile | L | `DrawEditor` (`Step`, `Paint`, `fit`, `toStep`, `fillStep`), `MapView.ToolbarLayout` | größter Umbau; Guide draw.md und Bilder neu; alle Draw-Tests mit Schritt 2/3 anpassen |
| Start from (Referenz, Geodaten, andere Map) | M | `DrawEditor`, `GeoDialog`, `OtherMapDialog` | Referenz-Steuerung muss bei Platzmangel einklappen |
| Names-Werkzeug, Labels benennen nicht mehr | M | `DrawEditor` (`NamesOnMap`), `RedrawDialog.wanted`, `Labels.Preset` | bestehende Zeichnungen mit Namens-Labels: beim Öffnen einmal als Namenspunkte übernehmen, sonst gehen Namen verloren |
| Relief/Texturen aus Draw nach Picture & look | S | `DrawEditor`, `MapLookEditor` | Coast-Einstellung nur noch eine Seite weiter |
| Ein Grenz-Werkzeugsatz vor/nach Done | L | `TerritoriesEditor`, `DrawEditor` (Reihe herauslösen), `MapCanvas` | Land/Sea darf nicht nach Territories sickern |
| Bild-Menü auflösen, Picture & look | M | `MapView`, `MapLookEditor`, `ResizeDialog`, `MapMakerWindow` | gewohnte Abkürzung fehlt |
| Make territories als fester Knopf | S | `TerritoriesEditor` | ohne gezogene Linien klar fragen „whole picture?“ |
| Texts entfernen, Tool tip nach Units | M | `TextsEditor`, `UnitsEditor`, `ObjectivesEditor`, `MapChecks` | Texte ohne Besitzer nur noch in Files |
| Einfärben, Einheitenbilder, Kosten, Start-Ressourcen | M | `NationsEditor`, `UnitsEditor`, `ProductionEditor`, `MapLookEditor` | Regeln mit mehreren Einheiten in Production lassen |
| Alliances | M | `PoliticsEditor`, `NationsEditor` | – |
| Game version mit Undo | L | `PublishEditor`, `GameXmlKeeper`, `MapProject` | Modell kennt `<info version>` nicht |
| Kleinkram: Links, Umbenennungen, File ▾, Help & settings, Spielmenü, Variables, Chance-Felder, *May have no capital* | je S | `MapMakerWindow`, `Sidebar`, `StartPage`, `Help`, `AttachmentsEditor`, `RulesEditors`, `ActionsEditor`, `NationsEditor` | Alt+Zahlen verschieben sich; README/Guide-Bilder neu |

Reihenfolge: Zeichenmodus zuerst – erst e) Relief raus und c) Start from (S/M, sofort spürbar),
dann a)+b) der Draw-Umbau (L), dann d) Names, zuletzt f) gemeinsamer Werkzeugsatz. Danach der Rest,
die S-Punkte vor den M-Punkten. Gegen „Gewohntes nicht gefunden“: *Find in the map* (Ctrl+K)
findet Befehle auch unter altem Namen und öffnet den neuen Ort.
