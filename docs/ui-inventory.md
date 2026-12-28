# Bestandsaufnahme: Wo liegt was in der Oberfläche?

Stand 2026-12-09. Grundlage für die neue Ordnung der Oberfläche. Ziel: Ein neuer Nutzer bedient
die App genauso wie ein erfahrener Map Maker, weil jedes Ding **einen** naheliegenden Ort hat
und Zusammengehöriges beieinander liegt. Aus dem Code gelesen (vier Durchsicht-Agenten), nicht
am laufenden Editor geprüft. Bezeichnungen wie in der App (englisch).

Teil 1 sind die **Themen, die verstreut liegen**: die Arbeitsliste für die Entwürfe. Teil 2 ist
der **Bestand je Werkzeug**: was es dort gibt und was es ändert.

## Die Seitenleiste heute

| Gruppe | Werkzeuge (Alt+Zahl) |
|---|---|
| – | Home (1) |
| Map | Territories (2), Connections (3), Canals (4), Terrain effects (5), Map look (6) |
| Players | Nations (7), Politics (8), Objectives (9), Technology |
| Units & economy | Units, Production |
| Game flow | Turn order, Game options, Actions, Triggers |
| Texts & sound | Game notes, Texts, Sounds |
| Share | Publish |
| ▸ Advanced | Attachments, Files |
| unten | Guides & links ▸, « / » (nur Symbole) |
| Zeichenmodus | nur Draw und Map look |

Dazu: der Kopf (File ▾, Kartenname ▾, Undo/Redo, Check, Save, Play), über der Karte die
Werkzeugzeile (View ▾, Werkzeug-Knöpfe, Zoom, **Bild-Menü**), ein Rechtsklick-Menü für
Platzierungen, Toasts mit Aktionen, die Startseite.

## Teil 1: Verstreute Themen

Art: **doppelt** = dasselbe an mehreren Orten; **zerteilt** = Teile einer Aufgabe in
verschiedenen Werkzeugen; **falscher Ort** = liegt bei etwas anderem; **ungleich** = gleiche
Sache, verschiedenes Verhalten.

### Karte und Bild

| Thema | Wo heute | Art |
|---|---|---|
| Gebiete aus dem Bild machen | Bild-Menü › *Make territories again…* und *Redraw borders from a picture…*; Leerzustand der Karte *Make territories*; Home *Make territories ›*; Zeichenleiste und Draw Schritt 5 *Done: make territories*; Territories › *Draw borders* › *Make territories* | doppelt (5 Einstiege) |
| Grenzen zeichnen | Territories › *Draw borders* (Freihand, Linie, Kreis, Radierer); Draw › Border mit 8 Werkzeugen; Territories › *Split with a line…* | zerteilt, ungleich (andere Werkzeuge je Ort) |
| Bild laden | Bild-Menü *Load another picture…*; Leerzustand *Load map picture…*; Assistent Schritt Picture | doppelt |
| Karte vergrößern/verkleinern | Map look › Units › *Resize map…*; Bild-Menü › *Resize map…* | doppelt, falscher Ort (unter „Units“) |
| Relief | Map look › *Create relief…*, *Load picture…*; Bild-Menü › *Save the relief as a file…*; Draw Schritt 1 und 4 *Create relief…* und Coast-Zeile (Teilkopie der Optionen); Toasts nach Save und Make territories | zerteilt, doppelt |
| Texturen | Territories › Paint ▾ › Textures (je Gebiet); Draw › Terrain ▾ (über Grenzen hinweg, andere Speicherung); *Import texture…* in beiden; *Find textures in the map…* nur in Territories; Map look verlinkt nach Territories; sichtbar erst nach *Create relief* in Map look | zerteilt, ungleich |
| Kleine Karte und Vorschau | Map look › Small map › *Update the small map*; Toast nach Save; preview.png nur in Publish › Checkliste | zerteilt |
| Bild speichern | Bild-Menü › *Save the map's picture as a file…*; Territories ⋯ › *Export territory pictures…* | zerteilt |
| Zusammenlegen | Territories › *Merge into this…* / *Merge into…*; Neuzeichnen-Dialog *Merged area kept by* | doppelt |
| Entfernen von Gebieten | Panel *Remove territory*; Liste ⋯ › *Remove territories…* | doppelt (ok, aber verschiedene Orte) |
| „Von einer anderen Map“ | Guides & links › *Copy from another map...* und Files ⋯ › *Add a map to copy from…* (nur Ordner zum Lesen); Draw › *From another map…* (kopiert Gebiete) | gleicher Name, drei Bedeutungen |

### Gebiete

| Thema | Wo heute | Art |
|---|---|---|
| Besitzer, PUs, Einheiten, Passierbar, Geländeeffekte | je als Pinsel (Paint ▾) und als Feld im Gebiets-Panel | doppelt (gewollt? Pinsel = viele, Feld = eins) |
| Hauptstadt | Territories › Capital-Pinsel und Haken im Panel; Nations › *Has no capital*, *Mark one in Territories*, *May have no capital*; Home Schritt Capitals | zerteilt (3 Werkzeuge) |
| Platzierungen (Einheiten, Namen, Marker) | Territories › Places ▾ (zeigen, auslegen, fehlende anlegen, neu laden); Rechtsklick auf der Karte (hinzufügen, entfernen, *Units overflow* nur hier); Panel › *Move places*, *Find places again*; Files verlinkt; *Decorations* aus Places ▾ als eigener Modus | zerteilt |
| Namen auf der Karte | Territories › Panel „Show its name on the map“ (je Gebiet); Map look › *Show all* (alle wieder an); Map look › Häkchen „Territory names“ | zerteilt |
| Geländeeffekte | Terrain effects (definieren); Territories (zuweisen, Pinsel oder Haken); Places ▾ › Terrain effects (Ort der Marker); Map look › „Territory effect markers“ | zerteilt (4 Orte) |
| Unpassierbar | Territories › Rules und Paint ▾ › Passable; Connections verlinkt nur | doppelt |
| Gebiete umbenennen | Panel *Name*; Liste ⋯ › *Import names…* / *Export names…*; erster Done: Namensliste | ok |

### Nationen und Einheiten

| Thema | Wo heute | Art |
|---|---|---|
| Einheiten einfärben | Nations › *In the nation's color / All nations*, Klick auf Bild; Units › *In each nation's color*, *Color it for each nation*; Map look › Units › *A nation's units: Tint, Brightness, Facing* | zerteilt (3 Werkzeuge, 4 Stellen) |
| Einheitenbilder | Units › *Upload picture…* (alle Nationen); Nations › *Import pictures…* / *Reset* (eine Nation); Größe in Map look › Units › Size | zerteilt |
| Einheitenkosten | Units › Cost; Production › Buy, Kosten-Spalten (dieselbe Regel) | doppelt |
| Stapel-Limits | Units › Miscellaneous (je Typ); Nations › Stacking limits (Gruppen); foreach nur Attachments | zerteilt |
| Start-PUs | Nations › *PUs at the start*; Production › Resources › At the start | doppelt |
| Einheiten zu Beginn | Territories › Units at the start (auf der Karte); Nations › More options › Units it holds at the start (in der Hand) | zerteilt |
| Wer kauft was | Nations › Add nation *Buys the same as*; Production › *Choose nations…*, *Copy from…*; Trigger-Effekt | zerteilt |
| Bündnisse und Beziehungen | Nations › Alliance; Politics › Start-Matrix und Typen; Actions (politische Aktionen); Triggers (Beziehung ändern) | zerteilt |
| Spieloptionen, die andere Regeln brauchen | Game options; Nations nennt 4 Optionen nur im Text; Technology verlinkt; Objectives hat eigenes *Turn on*; Trigger-Assistent hat eigenen Haken | ungleich |

### Regeln, Texte, Ablauf

| Thema | Wo heute | Art |
|---|---|---|
| Texte | Texts (5 Reiter); Objectives › Text; Trigger-Assistent › Message text; Actions › Button and texts; Units nur Link; Sounds eigenes Werkzeug; alles roh in Files | doppelt, zerteilt |
| Bedingungen | Trigger-Assistent › If; Objectives › Pays while (gleiche Felder); Actions › When it can be used; roh in Attachments; keine eigene Liste | zerteilt |
| Zufall und Anzahl | Assistent (*Only by chance*, *How often*); Actions (*Succeeds on a roll of*, *Attempts per turn*); Objectives (*Times it pays*) | ungleich |
| Anlegen und Entfernen | Triggers, Objectives, Actions je eigenes Add/Remove; Attachments alles nochmal roh (Entfernen dort lässt den Text stehen) | ungleich |
| Variablen | nur Game options › Variables; genutzt in Nations, Attachments, Triggers | falscher Ort? |

### Fenster, Datei, Veröffentlichen

| Thema | Wo heute | Art |
|---|---|---|
| Umbenennen | File ▾ › *Rename map…* und Home › *Rename…* (Spielname + map.yml); Publish › Map name (nur map.yml map_name); Files › Games › Rename (nur Spielname in map.yml) | gleicher Name, drei Wirkungen |
| Prüfen | Kopf *Check*, F6, Home (3 Stellen), Publish-Checkliste | doppelt (ok als Abkürzungen) |
| Probleme ansehen | Pill im Kopf, Legende, Toast, Home | doppelt (ok) |
| Ordner zeigen | File ▾; Files ⋯; Publish-Checkliste | doppelt |
| Zip-Export | File ▾, F8, Publish-Checkliste | doppelt |
| Publish | File ▾ › *Publish…* und Seitenleiste › Share | doppelt |
| Version des Spiels | Publish › Game version / Raise schreibt die Spieldatei sofort, außerhalb von Undo | ungleich (alles andere erst bei Save) |
| Sofort geschrieben, ohne Undo | Flaggen, Ressourcen-Icons, Texturen, Bilder für Notes und Draw, Referenzbild, map.yml, Beschreibung | ungleich (Einheitenbilder dagegen mit Undo, beim Save) |
| Editor-Einstellungen | *Show all options*, *Tell me of new versions*, *Look for a new version* im File-Menü der Map; Startseite hat nur About | falscher Ort |
| Draw a map | nur auf der Startseite, nicht im File-Menü | fehlt |

## Teil 2: Bestand je Werkzeug

Kurzform: was man dort tun kann, was es ändert (XML = Spieldatei, props = map.properties,
Bild = Kartenbild, Disk = sofort auf die Platte, Ansicht = nichts).

### Kopf und Fenster
- **File ▾**: Open (Ctrl+O), New map (Ctrl+N), Recent maps, New game from this one, Rename
  map, Find in the map (Ctrl+K), Export as zip (F8), Publish, Play with, Show in Explorer, Close
  map (Ctrl+W), Show all options, Tell me of new versions, Look for a new version, About.
- **Kartenname ▾** (nur bei mehreren Spielen): Spiel wählen, New game from this one.
- Undo/Redo (Ctrl+Z/Y), Check (F6), Save (Ctrl+S, nur mit Änderungen), Play (F7), Problem-Pill,
  „⬆ New version“.
- Zeichenmodus: Leiste mit *Done: make territories*.
- Toasts: Undo, Show, *Create relief…*, *Update the small map*.
- Tasten: Alt+1..9 Werkzeuge der Reihe nach.

### Startseite und Assistent
- Karten *Open*, *New map*, *Draw a map* (nur hier), Recent maps (mit *Remove*), *About ›*.
- New map: Name, Bild (oder Skip), Nationen. Draw a map: Name, Start (Blatt / Raster / Bild,
  Größe, Rastermuster).

### Home
- Nächster Schritt mit einer Hauptaktion; Schritte ✓/○/!; Probleme mit *Show* und *Fine as it
  is*; „Worth a look“; *Marked as fine › Count again*; Minikarte (Klick öffnet Territories);
  Kacheln je Werkzeug; *Rename…*; Link zu Files.

### Karte (alle Kartenwerkzeuge)
- View ▾: Game, Owners, Political, Values; *Units at the start*. Zoom −/+/Fit (Ctrl+0,
  Ctrl+Rad).
- **Bild-Menü**: Show the map picture, Load another picture, Redraw borders from a picture,
  Make territories again, Resize map, Save the map's picture, Save the relief.
- Legende: Farben (Link zu Nations), Probleme.
- Rechtsklick bei gezeigten Platzierungen: Add/Remove unit place, Units overflow left/right,
  Lay out (rund / in Reihen), Put here: Marker, Back to its found place.

### Territories
- Werkzeugzeile: Select; Paint ▾ (Owner, Capital, PUs per turn, Units, Passable, Terrain
  effects, Textures mit Import/Find); Places ▾ (Arten zeigen, Decorations, Lay out unit places,
  Create missing places, Reload); Draw borders (Freihand, Linie, Kreis, Radierer, Make
  territories).
- Liste: Sortieren, ⋯ (Export/Import names, Export territory pictures, Remove territories).
- Panel: Name, Kind, Owner, PUs, Capital, Victory city, Units at the start, Rules (Impassable,
  Blockade/Kamikaze/Convoy, Factory output, Original owner), Terrain effects, On the map (Show
  name, Move places, Split with a line, Merge into this/into, Find places again), More (5),
  Neighbours → Connections, Remove territory.

### Connections, Canals, Terrain effects
- Connections: Klick verbinden/trennen; *Find neighbours again…*; Probleme und Hinweise;
  Link „Impassable… in Territories“.
- Canals: Add canal, Klick auf Seezonen/Land, Name, *Units that pass freely*, Remove.
- Terrain effects: Add effect, *Show on map* (öffnet Territories-Pinsel), Bild, Name,
  Einheitentabelle (Angriff, Verteidigung, Bewegung), wer nicht hinein/durch darf, Remove.

### Map look
- On the map: Namen, Seezonen-Namen, PUs, Hauptstadt-, Effekt-, Kommentar-Marker; *Show all*
  verborgener Namen; More (Konvoi-Flaggen, Namen von oben links).
- Units: Size, **Resize map…**, Stack up to, Bildgröße/Zahlposition, *A nation's units* (Tint,
  Brightness, Facing).
- Relief: *Create relief…*, *Load picture…*, Link zu Texturen in Territories, Show, Blending.
- Scrolling; Small map (5 Optionen, *Update the small map*); Exported map picture (Titel).
- Karten in drei Gruppen über die ganze Breite: What the game draws, The map's own pictures
  (PU look, Markers and mouse pointer, Dice in battles, Territory names as pictures; als
  Kacheln: Klick wählt ein Bild, bei Markern auch ein einfacher Macher), Beside the map.
  Namensbilder, die das Spiel nicht zeichnet (Territory names oder Sea zone names aus):
  Warnzeile mit *Draw names* / *Draw them*; eine Zeile für Bilder auf versteckten Namen.

### Draw (nur Zeichenmodus)
- Referenzbild: Load, Show, Move/scale, Take from reference (Tolerance, Gaps, Take as
  Land/Borders/Both, Clear), Fit, Remove, See-through/X/Y/Scale.
- Werkzeugzeile: Paint (Land, Sea, Border), Tool (Brush, Bucket, Line, Rectangle, Ellipse,
  Polygon, Shape, Eraser), Size; Shape-Felder.
- Schritte: 1 Land und Meer (From a picture, Borders from geodata, From another map, Coast,
  Create relief); 2 Gebiete (Grid…, Place points); 3 Seezonen (Grid…, Fill sea, Place points);
  4 Aussehen (Terrain ▾ mit Import, Labels & pictures: Text, Bild, Stempel, Fluss, Copy labels,
  Create relief); 5 Done.

### Nations
- Liste, *Add nation…* (Buys the same as), *Compare nations ›*.
- Kopf: Farbe, *Flag…* (sofort auf Platte), *Mark one in Territories*.
- Team and start: Name, Alliance, PUs at the start, Has no capital. Who plays it: Played by
  default, May have no capital, Can be switched off, Hidden.
- Unit pictures: Einfärben, *Import pictures…*, Reset. Stacking limits.
- More options: Capitals, Sharing, Units it holds at the start, Placing units, Movement, Other
  rules. Remove nation.

### Units
- Liste mit ▲▼ und Sortierung; *Add unit…*.
- Kopf: *Upload picture…*, *Use the game's picture*, Einfärben, *Draw it on the map*, Link zum
  Tool-Tip-Text in Texts, *Change for this unit only* (foreach).
- Cost je Ressource, Werte (Value, Attack, Defense, Movement, Hit points), Kind.
- Abschnitte: Combat, Gives support, Air and anti-air, Bombing, Sea, Movement, Transport and
  carrier, Production, Special, Stacking limits, Uses up units, More options. Remove unit.

### Production, Technology, Politics, Turn order, Game options
- Production: Buy (Listen, Choose nations, Copy from, Regeln, Kosten), Repair, Resources (Icon
  sofort auf Platte, Start-Mengen), Buy window tabs.
- Technology: Add technology, Forschungs-Chart je Nation, Has it at start, Given by trigger
  (öffnet Triggers), PUs per roll, What it gives, Remove.
- Politics: Start-Matrix, Beziehungstypen (Art, was erlaubt ist), Link zu Actions.
- Turn order: erste Rundennummer, Schritte (Add, ▲▼, Filter, Bänder), Schritt-Felder.
- Game options: Suche, Sortieren, Add option, Würfel, Abschnitte (Victory, Bids, Luck,
  Politics & triggers, More), Variables.

### Triggers, Objectives, Actions, Attachments
- Triggers: Liste mit Nationen-Filter und Gruppen, *Add trigger…*, *Change…*, *Duplicate*,
  Remove; Assistent: Start (Vorlagen), If (Prüfungen), Then (Effekte), When/How often, Review.
- Objectives: Spieloption *Turn on*, Liste, Add/Duplicate/Remove, Nation, PUs, Text, Pays
  while, Times it pays, More options.
- Actions: Liste, Add action (politisch/Benutzer), Texte, Bedingungen, Wirkung, Kosten,
  Chance, Versuche, wer zustimmen muss, Remove.
- Attachments (Advanced): alle Anhänge roh, Add/Remove, Optionstabelle, Links zum Assistenten
  und zu Objectives.

### Notes, Texts, Sounds, Files, Publish
- Notes: Einfügeleiste (fett, kursiv, Überschrift, Liste, Link, Bild), Text/Split/Preview,
  Vorlage.
- Texts: Reiter Objectives, Messages, Unit tool tips, Political actions, User actions; Add,
  Text, Preview, Remove; fremde Objective-Schlüssel übernehmen.
- Sounds: Liste, Default folder, Abspielen, Add file/folder, Use the game's own sound.
- Files (Advanced): Baum, Text bearbeiten und speichern, Aufbau der Map mit Links, Bilder-
  Ordner importieren, Spiele umbenennen, *Add a map to copy from*.
- Publish: Map name, Version (Raise), Game version (sofort), Checkliste mit Knöpfen,
  Beschreibung, Upload-Schritte.

## Nicht geprüft
- Alles aus dem Code gelesen, nicht im laufenden Editor; einzelne Unit- und Spieloptionen nur
  je Abschnitt; Hilfe-Blasen („?“) und Toast-Texte nur stichprobenhaft.
