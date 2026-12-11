# Plan: Zeichenmodus nach Entwurf B

Stand 2026-12-09. Entschieden vom Owner: Entwurf B aus `docs/ui-proposal-b.md` (Abschnitt
„Zeichenmodus zuerst“), dazu das Names-Werkzeug aus A, Labels nur noch Optik, Map look raus
aus dem Zeichenmodus, Punkte und der letzte Schritt werden gespeichert. Bilder:
https://claude.ai/artifact/1YbMJdztqi3cEBauXDjKR6 (Main = Schritt 1, B2 = Schritt 2, B4 =
Schritt 4, B5 = Done). Nur der Zeichenmodus; der Rest der App bleibt, wie er ist.
Draw a map ist noch nicht veröffentlicht (nur auf feature/draw-mode): keine Umwandlung alter
Zeichnungen nötig.

## Grundsatz

Der Schritt ist das, was gemalt wird. Keine stillen Umschaltungen mehr (`DrawEditor.fit`,
`toStep` fallen weg); jede Werkzeugleiste zeigt nur, was im Schritt geht.

## Paket 1: Schritte, Werkzeugleiste, Seitenleiste

| Schritt | Über der Karte | Im Panel |
|---|---|---|
| 1 Land and sea | *Land · Sea*, Brush, Bucket, Line, Rectangle, Ellipse, Polygon, Shape, Size | Satz; **Where do your countries come from?** vier Kacheln: *Trace a picture…* (Referenzbild laden, falls keins, sonst zeigen und Take from reference starten), *Countries from geodata…*, *Territories from another map…*, *By hand* (wählt Land + Brush); gefaltet `▸ Sheet: W × H px` mit *Resize sheet…* (der vorhandene Resize-Dialog) |
| 2 Territories | Brush, Line, Rectangle, Ellipse, Polygon, Shape, Eraser, Size, **Names** (Paket 2) | Satz; *Grid…* (Where: Land), *Place points*, *Fill land*; Kasten „Names for Done“ (Paket 2) |
| 3 Sea zones | wie 2 | *Grid…* (Where: Sea), *Place points*, *Fill sea*; Kasten „Names for Done“ |
| 4 Look | *Terrain · Labels & pictures*; bei Terrain *Terrain ▾* und Size; bei Labels nichts weiter | Add text, Add stamp ▾, Add picture…, Add river; die Felder des Gewählten; **Relief-Karte**: *Waves along the coasts*, *Strength*, *Create relief* (heute Coast-Zeile in Schritt 1 und *Create relief…*); gefaltet *Copy labels from another map…* |
| 5 Done | keine | Checkliste: Land painted, n areas between borders, n sea zones, n names (Rest nummeriert) · *Show on map*, Hinweis ohne Relief mit *Create relief*; Knopf *Done: make territories* (gleiches Modell wie der Balken) |

- Kein *Paint:*-Knopf für Border, Terrain, Labels mehr: Schritt 2/3 ist Border, 4 ist Terrain oder
  Labels. Bucket nur in 1, Eraser nur in 2/3.
- **Referenzbild**: oben eine Statuszeile `Reference: datei.png · [x] Show · 40 % · ▸ More`;
  aufgeklappt Move/scale, X, Y, Scale %, Fit, Remove, Load… (anderes Bild). Ohne Bild: `Reference:
  none · Load…`. Take from reference bleibt ein Banner-Modus (Tolerance, Gaps, Take as).
- **Seitenleiste im Zeichenmodus**: nur *Draw*; darunter grau, nicht wählbar, unter „After Done“
  die Gruppen der Seitenleiste nach Done. Map look ist weg; Alt+1 bleibt Draw.
- Balken unter dem Kopf: „Drawing a new map · Saved drawings open here again. Done makes the
  territories.“ (kurz halten).

## Paket 2: Names-Werkzeug, Labels nur Optik

- **Names** in Schritt 2 und 3 über der Karte: Klick setzt einen Namenspunkt (Land oder See nach
  `MapFiles.land` am Punkt), Klick auf einen Punkt wählt ihn, Ziehen verschiebt, Delete entfernt.
  Es sind die vorhandenen `MapFiles.nameHints` (draw/names.txt), die Geodaten und andere Map
  setzen; jede Änderung ein Schritt.
- Kasten „Names for Done: n“ im Panel mit *Show on map* (zeigt die Punkte, `DrawEditor.NamesOnMap`),
  „n from geodata/another map · n set here“ wenn das einfach zu zählen ist, sonst nur n; der
  gewählte Name: Feld *Name*, *Land / Sea zone*, *Remove*.
- **Labels benennen keine Gebiete mehr**: `RedrawDialog.wanted` nimmt nur noch die Namenspunkte.
  Die Fonts heißen dann z. B. *Large label*, *Sea label*, *Region title*, *Small note* (Schlüssel
  in labels.txt bleiben lesbar). Der Satz in Schritt 4 zu Namen-Labels (#95) fällt weg.

## Paket 3: Speichern und Weitermachen

- **Punkte** von *Place points* werden Teil von `MapFiles` wie die Namenspunkte (jede Änderung ein
  Schritt, Undo), gespeichert als `draw/points.txt`, beim Öffnen gelesen, beim Resize skaliert.
  *Draw these borders* und das Ersetzen der zuletzt gezeichneten (#93) bleiben.
- **Letzter Schritt**: gemerkt pro Map (Java preferences, Schlüssel nach dem Ordner, nicht in der
  Map, damit ein Schrittwechsel nichts ungespeichert macht); beim Öffnen im Zeichenmodus geht Draw
  dorthin, sonst zum ersten Schritt ohne ✓.

## Paket 4: Gebiets-Pinsel

Entschieden 2026-12-09 (Bild D3 auf der Designfläche): Gebiete direkt ausmalen, Grenzen entstehen,
wo zwei Farben aneinanderstoßen.

- **Gebietsebene** in `MapFiles`: ein Raster gleicher Größe wie das Bild mit einer Gebiets-Nummer
  je Pixel (0 = ungemalt; 16 Bit, Tausende Gebiete), dazu die Liste der Gebiete (Nummer, Name,
  Farbe, Land oder See). Jeder Strich ein Undo-Schritt (wie Draws Gelände); gespeichert als
  `draw/territories.png` (16-Bit-Grau) und `draw/territories.txt`, beim Öffnen gelesen, beim Resize
  skaliert (nächster Nachbar), Zip ohne draw/. Zu groß für den Speicher: abgelehnt wie das Gelände
  (`whyNoRoomForTerrain`-Art).
- **Schritte 2 und 3**: Knopf *Territory* über der Karte (neben den Grenzwerkzeugen und Names).
  Dann gelten Brush, Bucket, Polygon und Eraser für die Gebietsebene: Brush malt das gewählte
  Gebiet, Bucket füllt die zusammenhängende Fläche gleicher Nummer (bis zu Linien im Bild), Polygon
  füllt seine Fläche, Eraser macht ungemalt. Schritt 2 malt nur auf Land, Schritt 3 nur auf Meer
  (`MapFiles.land`).
- **Panel**: „Territories painted: n“, die Liste (Farbe, Name, Anteil), *+ New territory* (Name
  fragen, Farbe frei wählen aus einer ruhigen Palette), das gewählte: Name, Farbe, Remove (seine
  Pixel werden ungemalt). Banner: „Paints territory ■ Name · drag to paint, the bucket fills an
  area. Borders come where colors meet.“
- **Karte**: die Gebiete halb durchsichtig in ihrer Farbe (nur im Zeichenmodus, nur Steps 2, 3, 5
  oder immer – einfach halten), pro Kachel wie das Gelände gezeichnet.
- **Done**: zuerst die Grenzen der Gebietsebene ins Bild zeichnen (wo zwei Nummern oder Nummer
  und ungemalt aneinanderstoßen, im Linienstil des Bildes, wie `PointCells.Borders` /
  `drawCellBorders`), dann Make territories wie bisher; jedes gemalte Gebiet gibt seinen Namen als
  Namenspunkt in seinem Inneren (größtes Stück), so ist die Namensliste ausgefüllt. Danach bleibt
  die Gebietsebene ungenutzt liegen (oder wird geleert; keine Daten verlieren, solange Undo geht).

## Paket 5: Base map und „Start from“

Entschieden 2026-12-09 (Bilder D1, D2):

- Schritt 1: Überschrift **Start from**, Kacheln *A base map…* (heute Countries from geodata),
  *Another TripleA map…*, *A picture to trace…*, *Nothing* (Land malen).
- **Assistent** *Draw a map*, Schritt Start: vierte Wahl **Base map** mit den Vorlagen der
  eingebauten Länder (`GeoData.Preset`: World, Europe, …), Vorschau, Breite/Höhe passend zum
  Gebiet vorgeschlagen; *Create* legt das Blatt an und bringt Land und Länder.
- **Länder als gemalte Gebiete**: Base map (Assistent und Schritt 1) und *Another TripleA map…*
  bringen ihre Länder bzw. Gebiete in die Gebietsebene (Paket 4), je eins mit Name und Farbe,
  statt als Linien ins Bild; das Land wie bisher. So kann man sie umfärben, zusammenlegen und
  teilen. Grenzen erst bei Done.

## Paket 6: Territories nach Done (Bilder R1, R2)

Entschieden 2026-12-09.

- **Borders wie in Draw**: Territories' *Draw borders* (Freehand, Line, Circle, Eraser) wird eine
  Reihe „Borders:“ mit genau Draws Grenzwerkzeugen (Brush, Line, Rectangle, Ellipse, Polygon,
  Shape, Eraser; gleiche Symbole, Namen und Code wie Draws Schritt 2), dazu Shape-Felder und
  Size; Banner „Edits the picture“ mit *Make territories (n lines)* und *Stop*. Split, Merge und
  Move places bleiben im Panel.
- **Reshape**: im Panel des gewählten Gebiets *Reshape…* und als Knopf über der Karte; Brush,
  Bucket, Polygon, Size; man malt das gewählte Gebiet über Nachbarn (gleiche Seite: Land über
  Land, See über See), Vorschau in seiner Farbe, das Panel fasst zusammen („+ n areas from X“).
  *Apply* als ein Undo-Schritt: Umrisse von Gebiet und Nachbarn geändert, die gemeinsame Grenze im
  Bild neu gezeichnet (alte Linie weg, neue Linie im Linienstil des Bildes), Besitzer, Einheiten,
  Plätze bleiben (Plätze, die nun außerhalb liegen, neu finden), Verbindungen nachgeführt (ein
  Nachbar, der ganz verschwindet, wird wie bei Merge behandelt und vorher gefragt); *Cancel*
  verwirft die Vorschau.

## Paket 7: Linien zuerst, Gebiete sofort sehen, Grenzen verschieben

Entschieden 2026-12-10: „Man zeichnet Linien, die Grenzen sind, anstatt Flächen“; Flächenmalen
bleibt als zweites Werkzeug; ein weiteres Werkzeug verschiebt Grenzen, eg nach Grid…, um manche
Zellen zu vergrößern.

### 7a: Linien zuerst, Gebiete sofort sehen

- **Schritt 2 und 3 öffnen immer mit den Grenzwerkzeugen** (2 Brush, 3 Line), auch mit gemalten
  Gebieten (eg Base map). *Territory* steht hinter den Grenzwerkzeugen, nicht mehr davor.
- **Gebiete sofort**: nach jedem Schritt im Hintergrund gefunden (zusammengefasst, der neueste
  Stand zählt): die Flächen, die Done fände, aus den Linien im Bild, der Küste **und** den Grenzen
  der Gebietsebene. Gezeigt in Schritt 2, 3 und 5 halb durchsichtig, jedes in eigener Farbe (wie
  die Gebietsebene; ein gemaltes Gebiet behält seine Farbe, seine abgetrennten Stücke bekommen
  neue), mit Namen. Eine Fläche behält ihre Farbe über die Schritte, soweit sie dieselbe bleibt.
- **Nur abgeleitet, nie gespeichert**: kein Undo-Schritt, keine ungesicherte Änderung, keine neue
  Datei. Linie radieren oder Undo vereint die Flächen daher von selbst.
- **Liste** im Panel: „Territories: n“ (Schritt 3 „Sea zones: n“) statt „Territories painted“:
  Farbe, Name (oder „Territory n“ / „Sea Zone n“ grau), Anteil. Ein Klick auf die Zeile wählt; das
  Feld *Name* benennt: ein gemaltes Gebiet seinen Eintrag, sonst ein Namenspunkt (`nameHints`) im
  Inneren der Fläche. Die Namen sind die, die Done vorschlägt (Regel wie `RedrawDialog.wanted`).
- Zu groß für den Speicher: keine Vorschau, eine ruhige Zeile sagt es; Zeichnen geht weiter.

### 7b: Move borders

- Neues Werkzeug in Schritt 2 und 3, nach dem Eraser: **Move borders**. Ziehen an einer Grenze
  oder Ecke schiebt die Grenzen im Umkreis mit (*Size* = Reichweite, am Cursor als Kreis
  gezeigt), außen weniger, am Rand des Kreises nichts. Beim Ziehen folgt eine Vorschau der
  Linien; Loslassen ist ein Undo-Schritt, Esc verwirft.
- Es verschiebt beides gleich: die Linien im Bild und die Gebietsebene; Namenspunkte im Umkreis
  wandern mit, damit jeder in seinem Gebiet bleibt. Küste, Land und die andere Seite bleiben.
- Linien bleiben geschlossen und im Linienstil des Bildes, gleich breit, auch nach vielen
  Verschiebungen; Flächen falten sich nicht und reißen nicht.

## Paket 8: Nur Grenzen zeigen, danach benennen; Tutorial-Karte; Werkzeug-Symbole

Entschieden 2026-12-10 nach dem Ausprobieren von Paket 7: „Ich möchte Linien malen, wie ich will,
und anschließend entscheiden, welches Territorium wie heißt; sie sollen keine unterschiedlichen
Farben haben, sondern nur die Grenzen anzeigen.“

### 8a: Ein Modell: Land und Meer, Linien, Namen

Entschieden 2026-12-10 (zweite Antwort am selben Tag): die **Farbflächen werden entfernt**. Alle
Fehler von Move borders kamen von der Gebietsebene als zweitem System neben den Linien; mit
Linien allein waren alle Zufallsläufe fehlerfrei. In Draw gibt es nur noch Land/Meer, Linien im
Bild und Namen (Namenspunkte). Was Paket 4 und 5 dazu sagten, gilt nicht mehr.

- **Weg**: das Werkzeug *Territory* (Flächenmalen), die Gebietsebene in `MapFiles`, Undo, Save,
  Resize (`draw/territories.png`, `.txt` werden nicht mehr gelesen oder geschrieben; nie
  veröffentlicht, daher keine Umwandlung), `drawPainted`/`takeBackPainted` vor Done, alles
  „painted“ in `DrawAreas` und `BorderPush`, *Color…*.
- **Base map** (Assistent und Schritt 1) und **Another TripleA map…**: Land wie bisher, die
  Grenzen der Länder bzw. Gebiete **sofort als Linien** im Linienstil des Bildes und je ein
  **Namenspunkt** im Inneren des größten Stücks, als ein Schritt (plus dem für das Land). Der Weg
  dahin darf die bisherigen Raster als Rechenhilfe nutzen (Länder in ein Nummernraster, Lücken
  geschlossen, Linien wo Nummern sich treffen, wie Dones `PointCells.painted`), nur gespeichert
  wird davon nichts.
- **Grid-Start im Assistenten**: wie *Grid…* in Draw: Blatt aus Land, die Zelllinien im Bild und
  die Namen A1, A2 … als Namenspunkte; keine fertigen Gebiete, also öffnet nie eine Karte mit
  Gebieten im Zeichenmodus. Die Wahl „Quadrate mit 8 Nachbarn“ entfällt im Assistenten.
  Folge: `DrawAreas` braucht keinen Abgleich mit alten Gebieten, Done ist dort immer die
  Namensliste.
- **Anzeige**: keine Farbflächen. Die Karte zeigt Land, Meer, Linien; die Namen der benannten
  Gebiete in ihnen. Eine Hervorhebung in einer Farbe (Akzent, durchsichtig) für das gewählte
  Gebiet und im Namen-Modus unter der Maus.
- **Benennen nach dem Zeichnen**: *Names* heißt *Name territories* (Schritt 3 *Name sea zones*):
  ein Klick in ein Gebiet öffnet ein kleines Namensfeld an der Stelle; Enter übernimmt und geht
  zum nächsten unbenannten in Lesereihenfolge, Esc schließt. Der Name ist ein Namenspunkt im
  Gebiet (ein vorhandener wird ersetzt). Unbenannte zeigen keinen Text auf der Karte; das Panel
  zählt „n of m named“, die Liste bleibt (unbenannte grau „Territory n“), ein Klick auf eine Zeile
  wählt das Gebiet.
- **Move borders**: schiebt Linien und Namenspunkte. Die Prüfung nach dem Schieben bleibt (echte
  Suche, Zahl und Namen), und `commit()` schließt eine laufende Prüfung sofort ab (die Suche dann
  gleich auf dem Swing-Thread), damit Save, Undo, Done und der nächste Strich nie einen
  ungeprüften Schub übernehmen. Ein Undo während der Prüfung sagt nichts; ein Redo prüft erneut.
  Der Speicher-Check zählt die Bildkopie mit, wenn nicht an Ort gezeichnet wird.

### 8b: Tutorial

- **Karte**: jede neue Lektion erscheint in der Mitte des Fensters, mit Titel, Text und dem
  Hauptknopf *Got it*; erst danach wandert die Karte nach unten rechts (oder dorthin, wohin sie
  gezogen wurde) und zeigt Prüfpunkte, *Show me*, *Do it for me*, *Skip*, und der Ring erscheint.
  Auch beim Fortsetzen und bei *Back*.
- **Lektionen 3 und 4** folgen dem neuen Weg: 3 „Draw the borders“ (Linien nach der Vorlage
  zwischen Spanien, Portugal, Frankreich), dann benennen per Klick; 4 „Divide a country“ (eine
  Linie durch Spanien, das neue Stück Catalonia nennen). Prüfungen an den gefundenen Gebieten
  und Namen, *Do it for me* zeichnet und benennt. Move borders in einem Satz erwähnt.

### 8c: Werkzeug-Symbole

- Die Symbole der Zeichenwerkzeuge über der Karte (Brush, Bucket, Line, Rectangle, Ellipse,
  Polygon, Shape, Eraser, Move borders, Territory, Names) neu gezeichnet: ein Raster, eine
  Strichstärke, runde Enden, klar bei 16 und 20 px, hell und dunkel. Vorher/Nachher-Blatt zum
  Anschauen.

### 8d: Flächen malen und Linien ziehen unterscheiden

Rückmeldung 2026-12-10: Schritt 1 (*Land and sea*) und Schritt 2 (*Territories*) zeigen dieselben
Werkzeuge; dass sie etwas anderes tun, sagt nur das Panel rechts. Das muss die Leiste selbst
zeigen, und unter den Werkzeugen soll ein beschreibender Satz stehen.

- **Schritt 1 malt Flächen**: die Symbole der Werkzeuge gefüllt, in der Farbe der Wahl (Land in
  der Landfarbe, Sea in der Meerfarbe), also sieht man am Symbol, was entsteht.
- **Schritt 2 und 3 ziehen Linien**: Umriss-Symbole; das Freihand-Werkzeug heißt dort **Pen** mit
  einem Stift (nicht Brush), auch in Territories' Borders. Am Anfang der Leiste, wo Schritt 1
  *Land · Sea* hat, steht dort das Etikett **Borders** (Schritt 3 **Sea zone borders**).
- **Zeile unter den Werkzeugen**: statt des roten „Edits the picture“ sagt das Etikett, was
  gerade geschieht, in der passenden Farbe: *Paints land*, *Paints sea*, *Draws borders*,
  *Erases borders*, *Moves borders*, *Names territories*; daneben ein ganzer Satz je Schritt und
  Werkzeug, eg „Drag to paint land over the sea. The coast draws itself.“ / „Drag a line across
  the land, from coast to coast or border to border. Every closed area becomes a territory.“
  Dieselben Sätze als Tooltips der Werkzeuge. Territories behält „Edits the picture“.
- **Mauszeiger**: in Schritt 1 der Pinselkreis in der Malfarbe; in Schritt 2 und 3 ein Fadenkreuz.
- **Tutorial**: Lektion 2 und 3 sagen den Unterschied in einem Satz.

### 8e: Leiste deutlicher, Rundgang, Seezonen, was ein Spiel braucht

Rückmeldung 2026-12-10 nach dem Tutorial-Test.

- **Werkzeuge schwer zu sehen**: die Werkzeugleiste in Draw deutlicher: Symbol **und Name**, wo
  Platz ist (sonst Symbole), größere Treffer, das gewählte klar abgesetzt.
- **Der Modus soll sich sichtbar ändern**: die Leiste beginnt mit dem Schritt als Überschrift,
  Nummernkreis und Titel wie im Panel, eg „② Territories“, dahinter was er tut („draw borders“);
  jeder Schritt mit eigener ruhiger Tönung der Leiste (Land, Grenzen, See, Look, Done), dieselbe
  Tönung am gewählten Schritt im Panel, damit Leiste und Schritt zusammengehören.
- **Rundgang am Anfang des Tutorials**: nach Welcome drei kurze Karten mit Ring, je *Got it*:
  die Vorlage (das Hintergrundbild, *Reference*), die Werkzeugleiste (was sie zeigt, die
  Überschrift des Schritts), die Schritte im Panel (Reihenfolge, ✓, *Done*).
- **Seezonen** (Lektion und Schritt 3): ein Weg, klar erklärt: *Fill sea* setzt Punkte, um jeden
  Punkt entsteht eine Seezone, *Draw these borders* zieht die Grenzen in der Mitte zwischen den
  Punkten; Punkte verschieben oder löschen ändert die Zonen. *Grid…* ist die Alternative (ein
  regelmäßiges Raster), nicht der nächste Schritt; im Panel beide als Kacheln mit einer Zeile
  Beschreibung, wie „Start from“.
- **Paint als zentrales Werkzeug**: eine eigene Lektion in Territories für *Paint ▾* über der
  Karte: Owner, PUs per turn, Units, Capital, Passable, Terrain effects, Textures; man malt
  Eigenschaften auf Gebiete, wie vorher Land. Die Lektionen Give land, Capitals, Units bauen
  darauf auf.
- **Was ein spielbares Spiel noch braucht**: Lektionen für Einkommen (PUs per turn malen) und
  Fabriken (eine Fabrik in die Hauptstadt), und am Ende eine Karte „What a playable game needs“:
  erledigt (✓ aus `MapGuide`) und was darüber hinausgeht, je mit einem Satz und Link zum
  Werkzeug: Einkommen, Fabriken und Kaufen (Production), Zugreihenfolge, Verbindungen,
  Siegbedingungen/Objectives, Game options, Check und Play.

## Nicht jetzt

Territories' Grenzwerkzeuge wie Draw (B, nach Done), das Bild-Menü, der Rest der Seitenleiste.

## Prüfen

Tests je Paket; am Ende Review und ein Offscreen-Rendering jedes Schritts neben den Bildern.
