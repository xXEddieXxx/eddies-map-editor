# Entwurf B: „Der Arbeit des Map Makers folgen“

Stand 2026-12-09. Grundlage: `docs/ui-inventory.md`, `docs/guide/playbook.md`,
`docs/guide/draw.md`, AGENTS.md (DrawEditor). Nur Entwurf, kein Code geändert. Bezeichnungen
der App englisch.

## 1. Leitidee

Die Oberfläche ist der Bauplan: Schritte und Stufen in der Reihenfolge, in der eine Map
entsteht, und das Nächste liegt immer eine Stelle weiter unten. Jeder Schritt hält alles, was
er braucht, und zeigt *nur* das; Seltenes ist in ihm gefaltet statt an einem anderen Ort.
Home, Playbook, Draw-Schritte und Seitenleiste erzählen dieselbe Geschichte mit denselben
Nummern und Namen.

Drei Regeln für jedes Ding:
- **Ein Zuhause.** Jede Einstellung wird an genau einem Ort geändert; andere Orte zeigen sie
  höchstens als Zeile mit Link (`Help.link`). Gewollte Ausnahme: Pinsel (viele Gebiete) und
  Feld (ein Gebiet) in Territories.
- **Abkürzungen sind keine Orte.** Home, Toasts, Leerzustände, Rechtsklick, die Done-Leiste
  lösen nur Aktionen aus, die ein Zuhause haben, unter demselben Namen.
- **Der Schritt wählt das Werkzeug, nicht umgekehrt.** Was im gewählten Schritt keinen Sinn
  hat, wird nicht gezeigt (statt gezeigt und dann stillschweigend umgestellt).

## 2. Zeichenmodus zuerst

### Heute verstreut (Draw)

| Was | Wo heute | Problem |
|---|---|---|
| Woher die Länder kommen | Reference-Zeile über den Schritten (*Load…*, *Take from reference*); Schritt 1 *From a picture…*, *Borders from geodata…*, *From another map…*; Assistent-Start „Picture“ | eine Frage, drei Orte, zwei Namen für „aus dem Bild“ |
| Paint × Tool | 3 Paints × 8 Tools; Bucket stellt Border auf Land, Eraser stellt Land auf Border (`DrawEditor.fit`) | Kombinationen, die sich selbst umstellen |
| Grenzen ziehen | Draw › Border mit 7 Tools; Territories › *Draw borders* mit Freihand/Linie/Kreis/Radierer | gleiche Sache, andere Werkzeuge und Namen |
| Relief | Schritt 1 Coast-Zeile + *Create relief…*; Schritt 4 *Create relief…*; Map look in der Seitenleiste | drei Orte, Coast gehört zum Aussehen |
| Grid…, Place points, Fill sea | in Schritt 2 und 3, jeweils etwas anders vorbelegt | ok, aber Fill land fehlt in 2 |
| Namen für Done | Geodaten-Names, andere Map, Labels „Territory name“; erst im Done-Dialog sichtbar | man sieht nicht, welche Namen Done nehmen wird |
| Done | Leiste unter dem Kopf und Schritt 5 | doppelt (als Abkürzung ok) |
| Bild-Menü im Zeichenmodus | Load another picture, Redraw, Make territories again, Resize | Gebiets-Aktionen, bevor es Gebiete gibt |

### Neu: Draw ist eine Treppe aus fünf Schritten

Die Seitenleiste im Zeichenmodus zeigt **nur Draw**; die Stufen 1–7 stehen darunter grau mit
dem Tool-Tip „After Done“, so sieht man den ganzen Weg, kann aber nicht abbiegen. Map look
fällt dort weg: alles, was Draw davon brauchte (Relief), liegt in Schritt 4.

Oben im Panel bleibt die **Reference**-Zeile, aber eingeklappt zu einer Statuszeile:
`Reference: europe1914.png · Show · 40 % · ▸` (aufgeklappt: Move/scale, X, Y, Scale %, Fit,
Remove). Sie gilt für die Schritte 1–3 (nachzeichnen) und steht deshalb über allen.

| Schritt | Paint/Tool-Leiste über der Karte | Panel (nur dieser Schritt) |
|---|---|---|
| **1 Land and sea** | *Land · Sea*, dann Brush, Bucket, Line, Rectangle, Ellipse, Polygon, Shape, Size | **„Where do your countries come from?“** als eine Kachelreihe: *Trace a picture…* (lädt die Reference, falls keine da ist, und startet Take; Banner *Take as: Land · Borders · Both*), *Countries from geodata…*, *Territories from another map…*, *By hand* (wählt nur den Brush). Darunter gefaltet `▸ Sheet`: *Resize sheet…* (heute nur im Bild-Menü). |
| **2 Territories** | Brush, Line, Rectangle, Ellipse, Polygon, Shape, Eraser, Size (Border ist implizit, kein Paint-Knopf) | *Grid…* (Where: Land), *Place points* mit *Fill land*, Shape-Felder nur bei Shape. Zeile **Names for Done: 64 · Show on map** (Geodaten, andere Map, Labels). |
| **3 Sea zones** | wie 2 | *Grid…* (Where: Sea), *Place points* mit *Fill sea*. Dieselbe Names-Zeile. |
| **4 Look** | *Terrain ▾* oder die Labels-Leiste (Add text, Add stamp ▾, Add picture…, Add river) | Umschalter *Terrain · Labels & pictures*; gefaltet *Copy labels from another map…*; Karte **Relief**: *Create relief…*, darunter *Waves*, *Strength %* (heute Coast-Zeile in Schritt 1). Einziger Relief-Ort im Zeichenmodus. |
| **5 Done** | keine | Checkliste: *Land ✓*, *Borders ✓*, *Sea zones* (✓ sobald eine Seefläche geteilt ist, sonst „one sea zone“ als Hinweis), *Names: 64 from geodata, 3 from labels*, dann der Knopf **Done: make territories**. Die Leiste unter dem Kopf behält denselben Knopf als Abkürzung. |

Folgen für die Werkzeugleiste:
- Die **Paint-Reihe** schrumpft auf *Land · Sea* in Schritt 1. Border ist Schritt 2/3, Terrain
  und Labels sind Schritt 4: der Schritt *ist* der Paint. `DrawEditor.fit` und die
  stillschweigenden Umstellungen fallen weg; Bucket gibt es nur in 1, Eraser nur in 2/3.
- Wählt man eine Tool-Taste, die zu einem anderen Schritt gehört (gibt es nicht mehr), entfällt
  auch `toStep`. Die Leiste wird eine Zeile, `ToolbarLayout` muss nur noch Shape-/Points-Felder
  umbrechen.
- **Banner** bleiben, wie sie sind (Edits the picture / terrain / labels, *Stop*, Take as,
  Draw these borders); sie sind das Zuhause der laufenden Aktion.

### Was Draw mit dem Rest der App teilt

| Draw-Ding | Gibt es auch | Entscheidung |
|---|---|---|
| Border-Tools (Line, Brush, Rectangle, Ellipse, Polygon, Shape, Eraser) | Territories › *Draw borders* (Freihand, Line, Circle, Eraser) | **Eine Werkzeugreihe, ein Code**: Territories › *Borders ▾* zeigt genau die Draw-Reihe von Schritt 2 plus *Split*. Gleiche Symbole, gleiche Namen. |
| Make territories | Bild-Menü *Make territories again…*, *Redraw borders from a picture…*, Territories | Im Zeichenmodus nur Done. Nach Done: Territories › *Borders ▾*. |
| Relief, Coast | Map look › Relief | **Eine Relief-Karte** (`Create relief…`, Waves, Strength, Show, Blending), in Draw Schritt 4 und in Map look dieselbe Komponente. |
| Terrain (Draw) | Texturen je Gebiet (Territories › Paint › Textures) | Draw sagt *Terrain* (über Grenzen), Map look sagt *Textures* (je Gebiet); beide in der Aussehen-Stufe, nicht mehr in Territories. |
| Labels & pictures | – (nach Done nicht mehr erreichbar) | Bleibt Draw-only (Entscheidung des Owners). Map look zeigt „Labels from drawing: 12 · in the relief“ als Zeile. |
| Bild laden | Assistent, Bild-Menü, Leerzustand | Im Zeichenmodus nur Schritt 1 *Trace a picture…*; ein Bild *als* Map ist ein Wizard-Start. |
| Resize | Map look, Bild-Menü | Im Zeichenmodus Schritt 1 › Sheet; danach Map look › Size & picture. |
| „From another map“ | Files *Add a map to copy from…*, Guides & links *Copy from another map* | Draw heißt *Territories from another map…*; Files *Open another map's folder to read…*; Guides-Eintrag weg. |

### Done und die Namensliste
- Done bleibt ein Dialog mit Land und Sea zones getrennt; neu steht über den Listen, woher die
  Namen kommen („64 from geodata · 3 from labels · 83 numbered“), damit der Nutzer vorher in
  Schritt 2 nachsieht statt danach 83 Namen zu tippen.
- Nach Done: Home, Stufe 1 offen, Home-Schritt „1 Connections“. Kein Umweg über die Seitenleiste.

### Durchgang Zeichenmodus: Europe 1914
Draw a map → Blatt 4000 × 2500 → **1**: *Countries from geodata…*, Europe, 40 Länder →
Land, Grenzen, Namen in drei Schritten. *Trace a picture…* mit einer Karte von 1914: Österreich-
Ungarn per Eraser zusammenlegen (Schritt 2 wählt den Eraser schon), Provinzen per Line. **3**:
*Grid…* Sea, Hexagons. **4**: *Terrain ▾* Mountains über die Alpen, Relief-Karte *Create
relief…*. **5**: Checkliste ✓, Names 40 + 0, Done. Gesucht wurde nirgends: kein Wechsel zu Map
look, kein Raten, welcher Paint zum Eraser passt.

## 3. Der Rest der App (kurz)

### Seitenleiste nach Done

| Stufe | Werkzeuge | Änderung |
|---|---|---|
| – | Home | Schritte mit Stufennummer |
| **1 Map** | Territories, Connections, Terrain effects | Canals wird Modus in Connections |
| **2 Nations** | Nations, Politics | – |
| **3 Units & economy** | Units, Production, Technology | Technology hierher |
| **4 Rules & flow** | Turn order, Game options, Objectives, Triggers, Actions | Objectives hierher |
| **5 Look** | Map look | nimmt Texturen, Size & picture, Small map & preview, Decorations |
| **6 Texts** | Game notes, Texts | Sounds wird Reiter in Texts |
| **7 Check & publish** | Publish | – |
| ▸ Advanced | Attachments, Files | Variables nach Attachments |

17 statt 20 Werkzeuge. Home-Schritte in Leisten-Reihenfolge: 1 Territories, 1 Connections,
2 Nations, 2 Land, 2 Capitals, 3 Units, 7 Check (heute Connections nach Units).

**Kopf/File ▾**: Open, New map, *Draw a map…* (neu), Recent · *Rename…* (ein Dialog: Map name
in map.yml und Game name) · New game · Find · Play with, Export as zip, Publish, Show in
Explorer · *Settings & About…* (nimmt Show all options und die zwei Versions-Haken auf) · Close.
**Bild-Menü** fällt weg: *Show the map picture* → View ▾; Bild/Grenzen-Aktionen → Territories ›
*Borders ▾*; Resize, Bild/Relief speichern → Map look › Size & picture.
**Rechtsklick** = Places ▾ › *This territory ›* (gleiche Einträge). **Startseite** unverändert,
*About ›* heißt *Settings & About ›*.

### Themen aus Teil 1 → Zuhause

| Thema | Zuhause | Bleibt als Link/Abkürzung |
|---|---|---|
| Gebiete machen, Grenzen, Bild laden | Territories › Borders ▾ (Draw-Reihe) | Home, Leerzustand; Draw-Done |
| Resize, Bild speichern, Export territory pictures | Map look › Size & picture | – |
| Relief, Texturen, Kleine Karte + preview.png | Map look (eine Relief-Karte, *Textures ▾* mit Karte, Small map & preview) | Toasts, Publish-Checkliste |
| Zusammenlegen, Entfernen, Umbenennen von Gebieten | Territories | Neuzeichnen-Dialog |
| Hauptstadt | Territories (Pinsel, Haken); Nations: *ein* Haken *Plays without a capital* statt zwei | Nations-Zeile „Capital: Berlin ›“ |
| Platzierungen | Territories › Places ▾ (mit *This territory ›*); Decorations → Map look | Rechtsklick, Files |
| Namen auf der Karte, Marker zeigen | Map look › On the map | Territories-Haken je Gebiet |
| Geländeeffekte | Terrain effects (Stufe 1) definieren, Territories zuweisen | – |
| Einheiten einfärben | Nations › Unit pictures (aus Map look raus) | Units: *Keep its own colors* |
| Kosten, Stapel-Limits, Einheiten zu Beginn | wie heute (ein Wert, zwei Sichten) | Querlinks |
| Start-PUs, Wer kauft was | Nations bzw. Production | je eine Link-Zeile |
| Bündnisse | Politics (Nations-Feld bleibt) | – |
| Benötigte Spieloptionen | Game options | überall dieselbe Zeile „Needs X · Turn on“ |
| Texte | beim Ding (auch Unit-Tool-Tip als Feld in Units); Texts = Überblick + Sounds-Reiter | – |
| Bedingungen, Chance, Anzahl | Assistent-Felder auch in Actions; Worte *Chance*, *How often* überall | Attachments roh |
| Entfernen in Attachments | nimmt Text mit (`MapProject.removeAttachment`) | – |
| Umbenennen (Map/Spiel) | File ▾ › Rename… | Publish-Zeile |
| Ordner, Zip, Publish, Check | File ▾ / Publish / Kopf | Abkürzungen ok |
| Game version | Publish, als Undo-Schritt beim Save | – |
| Editor-Einstellungen, Draw a map | Settings & About…; File ▾ | Startseite |

### Durchgang nach Done (Europe 1914, 6 Nationen, flache Farben)
Home „1 Connections“ → **Territories** Namen nachziehen, Grenzfehler mit *Borders ▾ › Eraser*
(dieselbe Reihe wie in Draw) → **Connections** *Find neighbours again…*, Meerengen, Kiel im
Modus *Canals* → **Nations** 3 dazu, Farbe, Flagge, Bündnis, Einheiten färben gleich hier →
Home **2 Land / 2 Capitals** öffnet Territories mit dem passenden Pinsel → **Politics** Matrix →
**Units**, **Production** → **Turn order**, **Game options** → **Map look**: kein Relief, *Update
the small map* und *Make preview.png* nebeneinander → **Game notes** → **Check**, **Publish**
mit *Rename…* in einem Dialog. Eine Fahrt von oben nach unten; gespart: Bild-Menü, Resize unter
„Units“, Einfärben an drei Orten, drei Umbenennen, zwei Hauptstadt-Haken.

## 4. Was wegfällt, was umbenannt wird

**Weg:** Map look im Zeichenmodus; Paint-Knöpfe Border/Terrain (der Schritt ist der Paint);
`DrawEditor.fit`/`toStep`-Umstellungen; Coast-Zeile in Schritt 1 (→ Relief-Karte Schritt 4);
*Create relief…* in Schritt 1; das Bild-Menü; Werkzeuge Canals und Sounds; Gruppen Players, Game
flow, Texts & sound, Share; Home *Rename…*, Publish-Map-name-Feld, Files-Games-Rename; Files ⋯
Show in Explorer; Guides *Copy from another map*; Territories › Paint › Textures und ⋯ Export
territory pictures; Map look › *Resize map* unter Units und *A nation's units*; Nations' zweiter
Hauptstadt-Haken; Variables in Game options; drei Einstellungen im File-Menü.

**Umbenannt:** *From a picture…* → *Trace a picture…*; *Borders from geodata…* → *Countries
from geodata…*; Draw *From another map…* → *Territories from another map…*; Files *Add a map to
copy from…* → *Open another map's folder to read…*; Draw-Schritte *1 Land and sea*, *2
Territories*, *3 Sea zones*, *4 Look*, *5 Done*; Territories *Draw borders* → *Borders ▾*;
*About…* → *Settings & About…*; *Succeeds on a roll of* → *Chance*, *Times it pays* → *How often*.

## 5. Risiken und Aufwand

| Änderung | Aufwand | Klassen | Risiko |
|---|---|---|---|
| Draw: Schritt wählt Paint, Paint-Reihe nur in 1, `fit`/`toStep` weg | M | `DrawEditor` (`Paint`, `Tool`, `fit`, `toStep`, `fillStep`), `MapView.ToolbarLayout` | viele Draw-Tests prüfen die Umstellungen; Guide `draw.md` „Every control“ neu |
| Draw: Quellen-Kachelreihe in 1, Reference als Statuszeile | S | `DrawEditor` (Reference-Zeile, Schritt-1-Knöpfe) | Take ohne geladene Reference: *Trace…* lädt erst |
| Draw: Relief-Karte nur in 4, als geteilte Komponente mit Map look | M | `DrawEditor`, `MapLookEditor`, `MapLookEditor.wholeRelief` | Strength-Pause/`commit`-Logik muss mitwandern |
| Draw: Names-Zeile, Done-Checkliste, Herkunft im Done-Dialog | S | `DrawEditor`, `RedrawDialog`, `MapFiles.nameHints` | Zählung „from labels“ braucht `RedrawDialog.wanted` vorab |
| Zeichenmodus-Leiste nur Draw, Rest grau | S | `MapMakerWindow.startDrawing`, `Sidebar` | Alt+2 belegte heute Map look |
| Resize sheet in Schritt 1, Bild-Menü im Zeichenmodus weg | S | `DrawEditor`, `MapView`, `ResizeDialog` | – |
| Territories › Borders ▾ mit Draws Werkzeugreihe | L | `TerritoriesEditor`, `DrawEditor` (Reihe herauslösen), `MapCanvas` | größter Umbau; Rectangle/Polygon/Shape in fertigen Maps neu testen (Redraw-Gruppen) |
| Seitenleiste in Stufen, Home-Reihenfolge | S | `MapMakerWindow`, `Sidebar`, `MapGuide.Id`, `HomeEditor` | Alt+Zahl ändert sich; Guide-Bilder neu (`GuideScreenshots`) |
| Bild-Menü auflösen, Map look mit Karte und Texturen | M | `MapView`, `MapLookEditor`, `TerritoriesEditor`, `Textures` | Map look braucht einen Karten-Modus |
| Canals in Connections, Sounds in Texts | M | `ConnectionsEditor`, `CanalsEditor`, `TextsEditor`, `SoundsEditor` | zwei Klick-Modi auf einer Karte: Banner muss klar sagen welcher |
| Rename-Dialog, Settings & About, Draw a map im File-Menü | S | `MapMakerWindow`, `About`, `PublishEditor`, `FilesEditor` | – |
| Ein Hauptstadt-Haken | M | `NationsEditor`, `MapProject` | alte Maps mit nur einem der zwei Werte: nur beim Ändern beide schreiben |
| Einfärben nur in Nations, Variables nach Attachments, Remove mit Text | S | `NationsEditor`, `MapLookEditor`, `RulesEditors`, `AttachmentsEditor` | – |
| Actions mit Assistent-Feldern, Game version als Undo-Schritt | M | `ActionsEditor`, `TriggerAssistant`, `PublishEditor` | Actions-Bedingungen sind Namenslisten |
| Doku | M | `AGENTS.md`, `README.md`, `docs/guide/draw.md`, Playbook | viele Seiten nennen heutige Orte |

**Reihenfolge:** Zeichenmodus zuerst (Schritt wählt Paint, Quellenreihe, Relief-Karte,
Names/Done-Checkliste, Leiste), dann Seitenleiste und Home, dann Bild-Menü und Map look,
zuletzt Territories › Borders ▾ (L), das die Draw-Reihe wiederverwendet.
