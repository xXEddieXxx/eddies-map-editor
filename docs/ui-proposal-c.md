# Entwurf C: Die Karte ist die Mitte

Stand 2026-12-09. Grundlage: `docs/ui-inventory.md`, AGENTS.md, `docs/guide/draw.md`. Nur
Entwurf, kein Code geändert. UI-Bezeichnungen englisch wie in der App.

## 1. Leitidee

Alles, was einen Ort auf der Karte hat, erreicht man durch einen Klick auf die Karte: rechts
steht dann alles über das Geklickte (Inspector), und ein Rechtsklick bietet dieselben Befehle.
Was für die ganze Karte gilt, steht in **einer** Werkzeugzeile über der Karte, je Thema ein
Menü, nie zweimal. Was keinen Ort auf der Karte hat (Regeln, Ablauf, Texte, Veröffentlichen),
liegt im Bereich **Game**; die Seitenleiste schrumpft von 22 Werkzeugen auf 4 Bereiche.

## 0. Zeichenmodus zuerst

Draw ist schon fast „Karte + Panel“. Die Probleme heute: das Panel mischt Anleitung (5 Schritte),
kartenweite Aktionen (geodata, another map, Grid, Relief) und Felder des Gewählten (Text, Stempel)
in einem; Schritt 5 doppelt den Done-Knopf; Relief steckt an drei Stellen; „Terrain“ und
„Labels & pictures“ sind Modi neben Paint/Tool statt Teil davon; die Seitenleiste zeigt Draw
und Map look, obwohl Map look beim Zeichnen nur *Create relief* beiträgt.

### Neue Ordnung im Zeichenmodus

**Keine Seitenleiste.** Nur Kopf, Zeichenleiste, Karte, Inspector. Map look kommt mit Done.

**Kopf-Leiste** (wie heute): „Drawing a new map“ + primär *Done: make territories*. Der einzige
Done-Knopf; Schritt 5 entfällt.

**Werkzeugzeile über der Karte, Zeile 1 – „was“ (Paint)**, fünf Symbole:
`Land · Sea · Border · Terrain · Labels`. Terrain und Labels werden Paints wie Land/Sea/Border
(heute eigene `Mode`s im Panel). Dahinter `Size`.

**Zeile 2 – „wie“ (Tool)**, abhängig vom Paint, nur erlaubte Werkzeuge sichtbar (heute
ausgegraut/umgeschaltet via `DrawEditor.fit`):

| Paint | Tools |
|---|---|
| Land, Sea | Brush, Bucket, Line, Rectangle, Ellipse, Polygon, Shape |
| Border | Brush, Line, Rectangle, Ellipse, Polygon, Shape, Points, Eraser |
| Terrain | Brush; davor *Terrain ▾* (Texturen, *No terrain*, *Import texture…*) |
| Labels | Select, Text, Stamp ▾, Picture…, River |

So verschwinden die stillen Umschaltungen („Eraser wählt Border“, „Bucket wählt Land“). **Points**
wird ein Tool von Border (heute Knopf *Place points* in Schritt 2 und 3); *Fill land*,
*Fill sea*, *Cell size* und *Draw these borders* stehen im Banner, solange Points gewählt ist.
Shape-Felder (Form, Size, Rotation, Snap) bleiben im Banner von Shape.

**Rechts in derselben Zeile, drei Menüs für die ganze Karte:**

- **Start from ▾** – alles, was Fremdes hereinholt: *Reference picture…* (Laden), *Countries from
  geodata…*, *Territories from another map…*, *Labels from another map…*. (Heute Schritt 1,
  Schritt 4 und Referenzzeile.)
- **Reference ▾** (nur mit Referenzbild aktiv): *Show* (Haken), *Move/scale*, *Take from
  reference*, *Fit to map*, *Remove*. X/Y/Scale/See-through im Banner von Move/scale,
  Tolerance/Gaps/Take as im Banner von Take. Die Referenzzeile über den Schritten entfällt.
  Dazu *Grid of territories…* (heute *Grid…* in Schritt 2 und 3): wie geodata „Grenzen für
  alles“. Where (Land/Sea/Everywhere) im Dialog, Vorgabe nach dem Paint.
- **Picture ▾** (dasselbe Menü wie nach Done, gekürzt): *Relief…*, *Resize map…*, *Save the
  map's picture as a file…*.

**Relief einmal:** *Relief…* öffnet den Create-relief-Dialog mit Waves und Strength; die
Coast-Zeile in Schritt 1 und die zwei *Create relief…*-Knöpfe in Schritt 1 und 4 entfallen.
Ohne Relief zeigt der Inspector bei Terrain und Labels eine Zeile „The game shows this only in
the relief. Relief… “ (ein Link auf dasselbe Menü). Die Live-Anpassung der Küste (heute Coast,
Pause 0,7 s) wird im Dialog Vorschau + *Apply* – ein Schritt wie heute (`takeRelief`).

**Inspector rechts – zeigt das Gewählte, sonst die Schritte:**

- Nichts gewählt: **die Schritte als Checkliste** (1 Land and sea ✓, 2 Territories ✓, 3 Sea
  zones, 4 Look), je ein Satz und *Start*, das Paint+Tool setzt. Keine Knöpfe mehr in den
  Schritten außer *Start*; alles andere ist in Zeile 1/2 und den Menüs. Unter der Liste der
  Hinweis auf Done.
- Label/Stempel/Bild/Fluss gewählt (Klick auf der Karte mit Labels): seine Felder (Text, Font,
  Size, Color / Stamp, Size, Color / Scale / Width, Color), *Remove*. Esc → Schritte.
- Move/scale und Take bleiben Banner-Modi wie alle Modi; der Inspector zeigt dann nichts Neues.

**Rechtsklick im Zeichenmodus:** auf ein Label → *Remove*, *Bring to front*; auf einen Punkt →
*Remove point*; sonst *Pan*. Nicht mehr.

**Done-Ablauf:** unverändert (`doneDrawing`, Namensliste Land/Sea zones, Cancel zeichnet weiter).
Danach Bereich **Map** mit dem ersten Gebiet ohne Besitzer gewählt statt Home (Home bleibt
erreichbar; der nächste Schritt steht ohnehin im GoalStrip).

### Was Draw mit dem Rest teilt

| Draw | Nach Done | Neu |
|---|---|---|
| Border + Brush/Line/Rectangle/Ellipse/Polygon/Shape/Eraser | Territories › *Draw borders* (Freihand, Linie, Kreis, Radierer) | **eine** Zeile: Map › *Borders* zeigt die Tool-Zeile von Border (gleiche Komponente, ohne Points); Kreis wird Ellipse |
| Done: make territories | 5 Einstiege (Bild-Menü, Leerzustand, Home, Draw borders) | Borders-Banner *Make territories* (n gezeichnete Linien); Picture ▾ *Make territories again*; Home ruft dieselbe Aktion |
| Create relief, Coast | Map look › Create relief, Bild-Menü › Save relief | Picture ▾ › *Relief…* überall |
| Terrain ▾ (über Grenzen) | Paint ▾ › Textures (je Gebiet) | bleiben zwei Dinge, aber gleicher Name „Texture“ und gleiche Kachel-Liste; Find textures nur nach Done |
| Start from ▾ › another map | Files › *Add a map to copy from…*, Guides › *Copy from another map* | Files-Eintrag heißt *Open another map's folder…*, Guide-Link *How to copy from another map* |

Draw bleibt nur im Zeichenmodus (Vorgabe des Eigentümers); Nacharbeit an Grenzen geht in Map ›
Borders, mit denselben Werkzeugen.

## 2. Die neue Struktur (nach Done)

**Seitenleiste: 4 Bereiche** (Alt+1..4): **Home · Map · Game · Publish**.

- **Home**: wie heute (Schritte, Probleme, Worth a look, Minikarte), Kacheln je Bereich bzw. je
  Game-Seite. *Rename…* entfällt (→ Publish).
- **Map**: die Karte + Inspector. Ersetzt Territories, Connections, Canals, Map look, Nations und
  die Zuweisung von Terrain effects.
- **Game**: eine zweite, schmale Liste links (wie heute die Seitenleiste, gruppiert):
  *Units & economy*: Units, Production, Technology · *Players*: Politics, Actions, Objectives ·
  *Flow*: Turn order, Triggers, Game options · *Terrain*: Terrain effects · *Texts*: Game
  notes, Texts (mit Reiter Sounds) · *▸ Advanced*: Attachments, Variables, Files.
- **Publish**: wie heute, plus Abschnitt *Names* (Map name, Game name) und *Game version* (jetzt
  beim Save, mit Undo).

**Map-Werkzeugzeile** (eine Zeile, Modi links exklusiv, Menüs rechts):

`View ▾ | Select · Paint ▾ · Borders · Connect · Places ▾ | Picture ▾ | − + Fit`

- **View ▾**: Game, Owners, Political, Values, **Connections**, *Units at the start*.
- **Select**: Klick wählt Gebiet, Nation (Legende), Kanal (Marke), Platz.
- **Paint ▾**: wie heute (Owner, Capital, PUs, Units, Passable, Terrain effects, Textures) –
  Pinsel für viele Gebiete; das Feld im Inspector für eines. Das Doppel ist gewollt.
- **Borders**: Tool-Zeile von Draw (Border) + Eraser, Split with a line, Merge; Banner *Make
  territories*.
- **Connect**: Klick verbindet/trennt (heute Connections), Banner *Find neighbours again…*,
  *Add canal…*.
- **Places ▾**: wie heute inkl. Decorations, Lay out, Create missing, Reload.
- **Picture ▾**: Show picture · Load another picture… · Make territories again · Redraw borders
  from a picture… · Resize map… · ─ · Relief… (Create/Load/Save/Show/Blending) · Find
  textures… · Import texture… · Update the small map · ─ · Save the map's picture… · Export
  territory pictures….

**Inspector** (rechts, 24 % wie heute):

- **Nichts gewählt → „Map“**: Zahlen, Legende als Nationen-Liste mit *+ Add nation…* und
  *Compare nations ›*, dann die Map-look-Einstellungen in Falten: *On the map* (Namen, Marker,
  Show all), *Units* (Size, Stack, Number), *Small map*, *Scrolling*, *Pointer*, *Exported
  picture*.
- **Gebiet**: Kopf (Name, Kind, ⋯: Split with a line, Merge into…, Remove, Export picture) ·
  *Owner & value* (Owner, PUs, Capital, Victory city) · *Units at the start* · *Neighbours*
  (Liste mit ×, Kanäle, *Connect more* = Connect-Modus) · *Rules* (Impassable, Blockade/
  Kamikaze/Convoy, Factory, Original owner) · *Terrain effects* (Haken, *Edit effects ›* nach
  Game) · *Look* (Texture, Show name, Move places, Find places again).
- **Nation** (Klick in der Legende, auf *Owner ›* oder auf die Hauptstadt-Marke): heute
  NationsEditor-Drill-in, ergänzt: *Units' look* (Tint, Brightness, Facing aus Map look,
  Einfärben, Import pictures), *Resources at the start* (alle Ressourcen, nicht nur PUs),
  *Capital* (`Berlin ›`, Has no capital), Stacking limits, More options, Remove.
- **Kanal**: Name, Seezonen, Units that pass freely, Remove.

**Rechtsklick auf der Karte, immer** (nicht nur bei gezeigten Platzierungen): dieselben
Befehle wie der ⋯-Kopf des Gewählten + Owner ▸, Make capital, Connect to…, bei gezeigten
Platzierungen die heutigen Platz-Einträge. Ein Satz `Action`s, zwei Anzeigen.

**Kopf / File ▾**: + *Draw a map…*; − *Rename map…* (→ Publish), − *Publish…* (Bereich), −
*Show all options*, *Tell me of new versions*, *Look for a new version* (→ *About & settings…*,
auch auf der Startseite). Rest bleibt. **Startseite**: unverändert, *About ›* heißt *About &
settings ›*.

## 3. Themen aus Teil 1

| Thema | Wo in C | Link / weg |
|---|---|---|
| Gebiete aus dem Bild machen | Borders-Banner *Make territories*; Picture ▾ *Make territories again*, *Redraw from a picture…*; Zeichenmodus: Kopf-Done | Home und Leerzustand rufen dieselbe Aktion; Draw-Schritt 5 weg |
| Grenzen zeichnen | Draw: Paint Border; danach Map › Borders, gleiche Tools | Territories' eigener Draw-borders-Satz weg |
| Bild laden | Picture ▾ *Load another picture…*; Leerzustand ruft es; Assistent bleibt | – |
| Resize | Picture ▾ | aus Map look › Units weg |
| Relief | Picture ▾ › *Relief…* | Draw-Coast, Draw-Knöpfe, Map-look-Abschnitt weg; Toasts verlinken |
| Texturen | Paint ▾ › Textures (je Gebiet), Draw › Terrain (Fläche); Find/Import in Picture ▾ | Map-look-Link weg |
| Kleine Karte, Vorschau | Picture ▾ *Update the small map*; preview.png in Publish | Einstellungen im Map-Inspector |
| Bild speichern | Picture ▾, beide Einträge nebeneinander | Liste ⋯ weg |
| Zusammenlegen | Gebiet ⋯ / Rechtsklick *Merge into…* | Panel-Abschnitt weg; Dialog bleibt |
| Gebiete entfernen | Gebiet ⋯ (eins); Mehrfachauswahl in der Liste → *Remove* | Listen-⋯ *Remove territories…* wird Mehrfachauswahl |
| „Another map“ | Draw › Start from ▾; Files *Open another map's folder…* | Guide-Link umbenannt |
| Pinsel vs. Feld | beides, gewollt | – |
| Hauptstadt | Gebiet › Capital; Nation › Capital (Link + Has no capital); Pinsel | Nations' *Mark one in Territories* wird Link |
| Platzierungen | Places ▾ + Rechtsklick + Gebiet › Look | Units overflow auch im Inspector |
| Namen auf der Karte | Gebiet › Look › Show name; Map-Inspector › On the map | – |
| Geländeeffekte | Game › Terrain effects (definieren), Gebiet + Pinsel (zuweisen), Places ▾ (Marker) | Map-look-Haken → Map-Inspector |
| Unpassierbar | Gebiet › Rules, Pinsel | Connections-Link bleibt im Neighbours-Abschnitt |
| Umbenennen Gebiete | Gebiet-Kopf; Import/Export names im Listen-⋯ | – |
| Einheiten einfärben | Nation › Units' look (je Nation); Units › *Keep its own colors* (je Typ) | Map look › A nation's units weg |
| Einheitenbilder | Units (je Typ), Nation › Units' look (je Nation); Größe im Map-Inspector | – |
| Einheitenkosten | Units › Cost und Production › Buy (gleiche Regel) | bleibt doppelt, Tooltip sagt es |
| Stapel-Limits | Units (je Typ), Nation (Gruppen) | – |
| Start-PUs | Nation › Resources at the start | Production › Resources zeigt nur Liste und Icons |
| Einheiten zu Beginn | Gebiet (auf der Karte), Nation (in der Hand) | – |
| Wer kauft was | Production › Buy; Nation zeigt *Buys from: list ›* | Add nation behält *Buys the same as* |
| Bündnisse | Nation › Alliance; Game › Politics (Matrix, Typen); Actions daneben in *Players* | – |
| Spieloptionen | Game options; jede Seite, die eine braucht, zeigt den Schalter selbst (wie Objectives' *Turn on*) | Nations' Fließtext wird Schalter |
| Texte | am Ding (Objective, Trigger, Action, Unit); Texts als Gesamtliste mit Reiter Sounds | Sounds-Werkzeug weg |
| Bedingungen, Zufall | unverändert; `chanceWords` überall | – |
| Anlegen/Entfernen | je Werkzeug; Attachments-Entfernen nimmt Text mit (wie Objectives) | – |
| Variablen | Advanced › Variables | aus Game options weg |
| Umbenennen Map | Publish › Names | File ▾, Home weg; Files › Games verlinkt |
| Prüfen, Probleme | wie heute | – |
| Ordner zeigen, Zip | File ▾; Publish-Checkliste verlinkt | Files ⋯ weg |
| Publish | Bereich Publish | File ▾ weg |
| Game version | Publish, bei Save, mit Undo | sofort-Schreiben weg |
| Sofort geschrieben | bleibt (Flaggen, Bilder, map.yml) | jede solche Aktion sagt „saved at once“ im Toast |
| Editor-Einstellungen | *About & settings…* | aus File ▾ weg |
| Draw a map | Startseite und File ▾ | – |

## 4. Durchgang: „Europe 1914“, 150 Gebiete, 6 Nationen, flache Farben

**Zeichnen:** Startseite › *Draw a map* (4000 × 3000). Kein Seitenleisten-Rauschen.
*Start from ▾ › Countries from geodata…* (Europe, Land + Borders + Names) → 40 Länder. Paint
*Border*, Tool *Line*: Provinzen teilen, bis ~120 Landgebiete. Paint *Border*, Tool *Points*,
Banner *Fill sea*, *Draw these borders* → ~30 Seezonen. Kopf *Done* → Namensliste, Namen aus
geodata schon da. *Gespart:* Fill sea und Points nicht mehr in Schritt 3 suchen; kein Relief
nötig (flache Farben) – und kein Knopf drängt sich auf.

**Nach Done** öffnet **Map**, Inspector „Map“ zeigt die Legende ohne Nationen.

1. **Gebiete benennen**: Klick auf ein Gebiet → Name im Kopf des Inspectors. Viele auf einmal:
   Listen-⋯ › *Import names…*. *Gespart:* kein Werkzeugwechsel.
2. **Nationen**: Esc → Inspector „Map“ → *+ Add nation…* sechsmal (Germans, French, British,
   Russians, Austrians, Italians), Farbe und Flagge gleich im Nation-Inspector. *Gespart:* Nations
   ist kein eigener Ort mehr, sondern die Legende neben der Karte, die man ohnehin sieht.
3. **Land geben**: Paint ▾ › Owner › Germans, über die Karte ziehen; je Nation wiederholen.
4. **Hauptstädte**: Paint ▾ › Capital, sechs Klicks (endet von selbst). Oder Gebiet › Capital.
   Nation-Inspector zeigt `Capital: Berlin ›`. *Gespart:* nicht mehr drei Werkzeuge.
5. **PUs**: Paint ▾ › PUs per turn, Werte malen. Start-PUs: Klick auf Nation in der Legende ›
   Resources at the start. *Gespart:* nicht Production suchen.
6. **Einheiten**: Gebiet wählen › Units at the start › Add units (Home-Schritt springt dorthin).
   Einheitentypen selbst: Game › Units.
7. **Verbindungen**: View ▾ › Connections prüfen; Done hat sie gesetzt. Fehlende: Gebiet ›
   Neighbours › *Connect more*, oder Connect › *Find neighbours again…*. *Gespart:* kein
   Connections-Werkzeug, die Nachbarn stehen beim Gebiet.
8. **Aussehen**: flache Farben – nichts tun. Einheitengröße: Inspector „Map“ › Units › Size.
   Kleine Karte: Picture ▾ › *Update the small map*.
9. **Prüfen**: Kopf *Check* (F6), Probleme in Pill/Home, *Show* wählt das Gebiet auf der Karte.
10. **Veröffentlichen**: Bereich Publish: Names, Version, Beschreibung, Checkliste, Zip.

Insgesamt: 3 Orte (Map, Game › Units, Publish) statt 8 Werkzeuge (Territories, Nations,
Production, Connections, Map look, Units, Home, Publish).

## 5. Was wegfällt / umbenannt wird

- **Weg als Werkzeug**: Territories, Connections, Canals, Map look, Nations (→ Map), Sounds (→
  Texts-Reiter). Draw-Schritt 5, Draw-Referenzzeile, Draw-Coast-Zeile, Draw-*Create relief*-Knöpfe,
  Map look › Resize, Map look › A nation's units, File ▾ › Rename map/Publish/Editor-Einträge,
  Home › Rename, Files ⋯ › Show in Explorer.
- **Umbenannt**: *Place points* → Tool *Points*; *Terrain* / *Labels & pictures* → Paints
  *Terrain* / *Labels*; *Create relief…* → *Relief…*; *Add a map to copy from…* → *Open another
  map's folder…*; *Copy from another map...* (Guides) → *How to copy from another map*; *About*
  → *About & settings*; Draw borders → *Borders*; Connections' Klick-Modus → *Connect*.
- **Neu** (klein): Inspector „Map“ (leere Auswahl), Kanal-Inspector, Rechtsklick immer, Game-Liste.

## 6. Risiken und Aufwand

| Änderung | Aufwand | Klassen |
|---|---|---|
| Draw: Terrain/Labels als Paints, Points als Tool, Tools je Paint statt `fit` | M | `DrawEditor` (Paint, Tool, Mode, fit, toStep), `MapView.ToolbarLayout` |
| Draw: Start from ▾, Reference ▾, Grid ins Menü, Schritte als Checkliste, Step 5 weg | M | `DrawEditor` (fillStep, chooseStep, Step), `MapMakerWindow.doneButton` |
| Draw: Relief nur über Dialog, Coast-Zeile weg | S | `DrawEditor`, `MapLookEditor.wholeRelief`, Relief-Dialog |
| Zeichenmodus ohne Seitenleiste | S | `MapMakerWindow.startDrawing/useSidebar`, `Sidebar` |
| Draw-Border-Tools in Map › Borders wiederverwenden | M | Tool-Zeile aus `DrawEditor` lösen; `TerritoriesEditor.drawSnapped/eraseBand` |
| Seitenleiste 4 Bereiche + Game-Liste | M | `Sidebar`, `MapMakerWindow` (Alt-Tasten, openTool), `MapSearch`, `Help.link`, `Editor` |
| Map-Bereich: ein Inspector mit Karten (Map/Gebiet/Nation/Kanal) | L | `TerritoriesEditor` als Wirt, `NationsEditor` Drill-in, `ConnectionsEditor`, `CanalsEditor`, `MapLookEditor` als Panels |
| Modi exklusiv (Select/Paint/Borders/Connect/Places) mit einem Banner | M | `MapView`, `MapCanvas`, Banner-Logik |
| Picture ▾ zusammenführen | S | `MapView`-Bildmenü, `MapLookEditor`, `TerritoriesEditor` |
| Rechtsklick immer, gleiche Actions wie ⋯ | M | `MapCanvas.placesMenu`, `TerritoriesEditor` |
| Publish › Names, Game version mit Undo | S/M | `PublishEditor`, `MapProject`, `MapXml` |
| Sounds als Texts-Reiter, Variables nach Advanced | S | `SoundsEditor`, `TextsEditor`, `RulesEditors` |
| Doku, Guide-Bilder, Tests mit Werkzeugnamen | L | AGENTS.md, README, docs/guide/*, `GuideScreenshots`, Sidebar-/Window-Tests |

**Schwer in Swing:** Inspector-Wechsel Gebiet ↔ Nation ↔ Map braucht `commit()` des alten Panels
vor dem Wechsel (sonst geht getippter Text verloren – AGENTS „No data loss“); Fokus und
Scroll-Position je Art merken. Die Werkzeugzeile mit 5 Modi + 3 Menüs bricht unter 1280 px um –
`ToolbarLayout` kann das, aber Modi müssen dann nur Symbole zeigen. Der Nation-Inspector ist
lang (Units' look, Limits, More options) – in 340–480 px nur mit Falten lesbar.

**Große Karten (700+ Gebiete, 40+ Nationen):** Die Legende als Nationen-Liste braucht dann eine
`SearchList` statt Farbkacheln. Ein Klick baut den Gebiet-Inspector; heute in Territories schon
so, aber Nation- und Kanal-Panels werden bisher nur beim Werkzeugwechsel gebaut → je Änderung
cachen (`Panels.whenShown`-Muster). Connect-Modus zeichnet alle Linien; nur im View Connections.
Rechtsklick-Menü darf nichts rechnen außer `territoryAt`.

**Risiko für Nutzer:** Erfahrene Nutzer verlieren „Territories“, „Nations“ als Namen; MapSearch
und Home-Kacheln müssen auf „Map, Gebiet X gewählt“ führen. Draw-Guide muss neu geschrieben werden.
