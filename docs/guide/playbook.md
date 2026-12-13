# Playbook: from an idea to a published map

[← Guide](README.md){ .back }

How a map maker builds a TripleA map with the editor, start to end. There are two ways in: a
**real-world map** (eg Europe 1914), drawn after real borders, and a **fantasy map**, drawn
freely. They part only at the start; from the territories on, both go the same way. Each step
links the page that tells every button.

## 0. Plan before you draw

- **Size.** How big is the map on screen? TripleA shows the picture at its own size: a
  territory should be at least about 80 × 80 px, so its units, name and flag fit. Count your
  territories and pick the size from that, eg 150 territories on 4000 × 2500 px. Once the
  territories are made, **Resize map…** in [Map look](map-look.md#resize-map) says how many
  have room for, say, 12 units of your unit pictures' size, and the size that gives most of
  them that room.
- **Territories and sea zones.** List them, or sketch them on paper: which land, which sea
  zones, where the canals and straits are.
- **Nations and alliances.** Who plays, who is neutral, who starts with what.
- **Rules.** Start from a game you know (eg a World War II game) and change what differs.

## 1. Start the map

=== "Real-world map"

    1. On the start page choose **Draw a map** and a **blank sheet** of the size you planned, or
       a **Base map** of your area, which brings its countries at once (then skip to 4).
    2. In [Draw](draw.md), **Reference: none · Load…** a real map you may use: it shows
       see-through over the sheet, fitted to it. Set **See-through %**, and under **▸ More**
       with **Move/scale** drag it into place and turn the wheel to scale it, or type **X**, **Y**
       and **Scale %**. Only Draw shows it; it never goes into the map. Don't start the
       wizard with that picture: a picture start makes it the map itself.
    3. Bring in the countries: step 1 shows *Start from* with a tile for each way.
        - **A base map**: press **A base map…** and choose the source: keep *Natural Earth
          countries (built in)* for today's countries; for a map of a year, eg 1914 or 323 BC,
          choose **The world in the year** and the year; for today's regions inside a country,
          eg the states of the USA, choose *States and provinces*; or choose a GeoJSON file of
          your own. A year and the states and provinces are loaded from the net the first time.
          Pick the area (eg Europe, USA or British Isles) and the projection, tick the countries
          and press **Draw**: their land is painted, their borders drawn as lines and each named;
          Done makes them territories. A year's borders are approximate: name their source,
          historical-basemaps, in the map's notes. An SVG file, eg of counties or states, is
          taken the same way: its closed shapes are the regions, fitted into the sheet whole.
          Draw a map's **Base map** does this at the start, with all the area's countries, of
          today, a year, or the states and provinces. See
          [Draw](draw.md).
        - **From the picture**: press **A picture to trace…**, click a country (Shift+click for more, or drag around an
          area), then **Take as: Both**. Lower **Tolerance** if a click takes the neighbours too. Countries taken one
          after the other share their borders. Raise **Gaps** if a click runs through an
          opening in the picture's lines.
        - **From another TripleA map**: in step 1 press **Another TripleA map…**, choose its
          folder, tick its territories and press **Copy**: their part of its picture comes with
          their borders and names, as for a base map. See
          [Draw](draw.md).
        - **Nothing: paint land yourself**: trace them over the reference picture in [Draw](draw.md): step 1 with
          the Brush or Polygon for the land, step 2 with the Line for the borders.
    4. Your own twists: in step 2 erase a border with the Eraser and draw it anew with the
       Line, or bend it with **Move borders**; divide countries into provinces with lines and
       name each part with **Name territories**: a click in it, its name, Enter.

=== "Fantasy map"

    1. On the start page choose **Draw a map**: a **blank sheet**, or a **grid** of territories
       for a board-game look.
    2. In [Draw](draw.md), step 1: paint the land with the Brush, the Bucket fills a closed
       coast, Shape stamps round islands.
    3. Step 2: divide the land. Draw borders with the Pen or the Line: each area they close
       becomes a territory at Done. Or click **Place points** and let the cells between the points
       become territories, or click **Grid** for squares or hexagons on the land: the map
       shows the grid first, **Apply** draws it. **Name
       territories** names them: a click in one, its name, Enter goes on to the next.
       **Move borders** then makes some cells of a grid bigger: drag their corners.
       On a base map, **Join** makes an island part of its country: click the island, then the
       country; else each island stays a territory of its own.

!!! tip "Bigger than 7000 × 7000"
    A sheet may be as big as your computer's memory allows, up to 40,000 px a side: about 40
    bytes a pixel, eg 5.4 GB for 16000 × 8000. Too big, the wizard says how much it needs and
    how much Java has. To give the editor more, see
    [Give the editor more memory](new-map.md).

## 2. Sea zones and the look

1. [Draw](draw.md), step 3: cut the sea into zones: **Fill sea** shows the zones it would make
   and counts them, **Cell size** makes them more or fewer, **Apply** draws them; or **Grid**
   with *Sea only*, or lines with the Line. To shift a zone afterwards, press **Place points**,
   move its point and press **Draw these borders**.
2. Step 4: terrain (forests, mountains), names, stamps (cities, a compass rose), pictures and
   rivers.
   They show in the game through the relief: **Create relief…** in step 4's **Relief** card. Labels are look
   only: name territories with **Name territories** in step 2 or 3. **Terrain ▾ › Import
   texture…** brings your own background pictures.
3. Rivers: step 4's **Labels & pictures**, **+ Add river**, then drag it on the map or click
   its points and double-click. A river is look only: the game shows it in the relief, Done
   does not see it. A river that is a border is painted as sea.
4. Step 5, **Done: make territories**: the areas become territories, sea zones and neighbours.
   On a new map the dialog is a list of names, land and sea zones apart, from top left to
   bottom right: land after your names and labels, else Territory 1, 2, 3, sea zones Sea Zone
   1, 2, 3 (change the prefix above them to rename them all).

## 3. Territories and connections

1. [Territories](territories.md): names, owners and PUs, one by one or with the Paint brush.
2. [Connections](connections.md): *Find neighbours again…* compares them with the outlines;
   add straits and remove what should not connect.
3. [Canals](canals.md) and [Terrain effects](terrain-effects.md) where the map has them.
4. Territories › Places: *Lay out unit places* for all, then fix the odd ones by hand.

## 4. Nations, units and the round

1. [Nations](nations.md): colors, flags, alliances, capitals. Home's guide shows what is still
   missing.
2. [Units](units.md): the unit types, their costs and abilities; Territories: the units at the
   start.
3. [Turn order](turn-order.md), [Politics](politics.md), [Production](production.md),
   [Game options](game-options.md).
4. Optional: [Objectives](objectives.md), [Triggers](triggers.md),
   [Technology](technology.md), [Game notes](game-notes.md).

## 5. Check, play, publish

1. **Check** (F6) starts the game in memory and plays its first round; fix what it finds.
2. **Play** starts TripleA with your map. Play a few rounds with friends or against the
   computer, and balance with *Compare nations ›* in Nations.
3. [Publish](publish.md): name, version, description, preview, then upload.
