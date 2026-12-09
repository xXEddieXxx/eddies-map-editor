# Draw

[← Guide](README.md){ .back }

Paint the map's land, sea and border lines as in a paint program: **Paint** above the map says
what, **Tool** how. The panel at the right leads you through five steps: **1 Paint land and
sea**, **2 Divide into territories**, **3 Sea zones**, **4 Look: terrain, names, stamps** and
**5 Done: make territories**. The chosen step says in one sentence what to do and shows its
buttons; click another step to choose it, and it chooses the paint and tool to start with. Steps 1 and 2 get a ✓ once land is
painted and borders are drawn; an undo takes the ✓ back with them.

Draw is the first step of a map from **Draw a map…**, not a tool of the finished map. While you
draw, the bar under the header says **Drawing a new map**, and the sidebar has only Draw
and Map look; the other tools wait until the territories are made. The map has no
views button and no legend while you draw; both come back with the territories. Press **Done: make territories** there when the map is drawn: the areas between the
coasts and lines become territories, and once you take them the editor shows Home with every
tool, without Draw. Change the territories later in [Territories](territories.md). Cancel in the
dialog keeps you drawing. A map that has its territories already, eg a grid, ends drawing at once,
unless you painted or drew lines since: those become territories first.

A map from Draw a map that has no territories yet, eg one closed before Done, opens in drawing
mode again, so you go on where you left off. Drawing mode keeps a `draw` folder in the map's
folder for this. A map from **New map** never opens in drawing mode, nor does removing every
territory or undoing Done.

??? task "A reference picture to trace"

    Above the steps, **Reference picture › Load…** takes a picture to draw after, eg a real map
    of Europe in 1914. It is copied into the map's `draw` folder and shown see-through over the
    sheet, fitted to the map. Only Draw shows it: it is never part of the map's picture, the
    relief, the small map or the zip you publish.

    - **Show** switches it off and on; **See-through %** sets how much of the sheet shows
      through it.
    - **Move/scale**: drag on the map to move it, turn the mouse wheel to scale it about the
      mouse (Ctrl+wheel still zooms). **Stop** or any tool ends it. **X**, **Y** and
      **Scale %** set it exactly; **Fit to map** fits it again.
    - **Remove** takes it off the map; Ctrl+Z brings it back. A new **Load…** replaces it.
    - **Take from reference**: click a country in the reference picture and it is selected by
      its color, up to the lines around it; Shift+click adds another, a drag around an area
      selects what is inside. If a click takes its neighbours too, lower **Tolerance** in the
      banner; if it runs through an opening in a line, eg of a scanned drawing, raise **Gaps**
      (lines open by up to that many px count as closed, 2 at first); a click on the sea or the
      background is refused. Step 1's **From a picture…** starts it too, after **Load…** when
      there is no reference yet. Then **Take as: Land** paints
      the selection as land with its coast, **Borders** draws its outlines as border lines, and
      **Both** does both (two steps: Ctrl+Z takes back the borders first). A country taken
      beside one taken before shares its line. **Clear** selects nothing; **Stop** ends it.

    Every tool works through it as before: trace the coasts in step 1 and the borders in step 2.
    Its place and look are saved with the map, so it shows again when you open the map. A file
    that is no png, gif or jpg picture is not taken, and a message says so.

??? task "Borders from geodata: real countries without tracing"

    In step 1, **Borders from geodata…** draws real countries into the sheet:

    - **Source**: *Natural Earth countries (built in)*, today's countries, or **GeoJSON file:**
      **Choose…** a file of your own, eg historical borders. It must be a FeatureCollection of
      polygons in longitude and latitude; **Names from** says which property names them (the
      editor guesses NAME, name or ADMIN first).
    - **Area**: World, Europe, Asia, Africa, North America, South America, Oceania or Middle
      East, or type **West**, **East**, **South** and **North** in degrees.
    - **Projection**: Mercator keeps shapes but grows the far north and south; Miller grows
      them less, for the world; Equirectangular keeps degrees equal. Each area chooses one
      first.
    - The preview has your map's shape: the area is fitted in whole, centered. Beside it, the
      countries with a part in the area, all ticked; untick those you do not want, or **None**
      and tick a few. Countries crossing the area's edge are cut at it.
    - **Draw**: **Land** paints the ticked countries as land with coasts, **Borders** draws the
      lines between them (a border two countries share once; with Land only the borders
      between land, as the coasts are lines already), **Names** keeps each country's name in
      its middle for Done. Draw shows the names over the map while you paint; they are never
      drawn into the map, as the game writes territory names itself.

    Islands smaller than Make territories keeps are painted as land but get no border or name:
    they belong to the sea zone around them. In a file, two countries' borders that lie a few
    pixels apart become one line. Drawing again does not add a name twice. Land, names and
    borders are a step each, so
    Ctrl+Z takes them back one by one. Then go on as with any drawing, eg sea zones in step 3,
    and **Done** makes a territory of each country (one per part, eg an island of its own),
    named after its name.

??? task "From another map: copy its territories"

    In step 1, **From another map…** copies territories of another TripleA map into the sheet.
    Choose the map's folder (its top folder with map.yml, or the folder with its
    polygons.txt); it is read in the background. This map itself, a folder without
    polygons.txt and a map whose picture does not read are refused with the reason.

    - **Territories**: tick them in the list (sea zones say *sea zone*; the game file tells,
      else names like "Sea Zone" or "SZ"); the search finds them by name. The preview shows
      the other map with the ticked ones marked.
    - **Where**: at first the ticked territories are fitted into this map, centered; **Keep
      size** puts them at 100 %, **Fit** fits them again. **Scale %**, **X** and **Y** (where
      their top left corner goes) can be typed.
    - **Copy**: **Picture** lays in their part of the other map's picture, see-through outside
      their outlines; Draw's land and sea under it follow its colors, so an island in a sea zone
      is land and a lake in land is sea; **Borders** draws their
      outlines as lines in this map's line style, laid onto the lines near them, so a border two
      territories share is one line; **Names** keeps each territory's name at its center for
      Done, shown over the map while you paint and never drawn into it.

    Picture, names and borders are a step each, so Ctrl+Z takes them back one by one. Only the
    outlines, the picture and the names come: owners, units, PUs and connections do not.
    **Done** makes territories of the areas and names each after the name inside it, the
    smallest area around a name getting it if it is of the name's kind, so an enclave keeps its
    own and a small island's name does not name its sea zone (a name the map already has, or
    one copied twice, eg Sea Zone 1 of two maps, gets a number, eg "Red 2"). A Territory name or Sea name label you typed names
    its area too. The names are saved in `draw/names.txt` until Done uses them; those Done did not use stay. An island
    inside a ticked sea zone comes with its picture and becomes a new territory of its own. Nothing is copied when no
    territory is ticked, the place lies off the map, memory is short or the map changed while
    the picture was read.

??? task "1 Paint land and sea"

    ![Draw: Paint and Tool above the map; the steps in the panel](img/draw.png#only-light){ .shot }
    ![Draw: Paint and Tool above the map; the steps in the panel](img/draw-dark.png#only-dark){ .shot }

    1. Click **1 Paint land and sea** in the panel: it chooses **Land** and the **Brush**. Choose
       **Paint: Land** or **Sea** above the map and a **Tool**; for the Brush and the Line also
       the brush's **Size** in pixels.
    2. With the Brush, drag across the map. The band shows where the brush goes; when you let
       go, the land or sea is painted into the map's picture. With the Line, click points and
       double-click at the last: the land or sea is painted along them, as wide as Size.
       **Rectangle** and **Ellipse**: drag from corner to corner (Shift for a square or a
       circle). **Polygon**: click its corners and double-click at the last or press Enter
       (Backspace takes back a corner, Esc the polygon), or drag around an area. **Shape**: click where the shape goes. The area inside becomes land or sea; one
       outside the picture, or already all land or sea, is not filled, and a message says so.
       **Bucket**: click inside an area, eg a lake or a sea between border lines: all of it up
       to its lines and coast becomes land or sea, with coast lines; a line between two seas
       becomes the coast of land filled beside it. A click on a line, or on land with Land (sea
       with Sea), fills nothing, and a message says so. A gap or a channel up to 3 px wide stops
       the bucket; fill it with the Brush.
       Each stroke or area is one step: Ctrl+Z takes it back.
    !!! tip
        **Coast** under step 1 sets how the relief draws the coasts: **Waves** and
        **Strength %**. It works once Map look's **Create relief** has made a relief: each change
        makes the whole relief anew, then takes it as one step. Without such a relief the row is
        off; its tool tip says why.

    !!! tip
        Painting changes only what turned from land to sea or back, and the coast around it.
        Border lines drawn inside the land stay. What you paint is meant: in the dialog, a coast
        moved or two islands joined start ticked. Land painted past the end of a border joins the
        two territories: that change starts unticked, so draw the border on first.

??? task "2 Divide into territories"

    1. Click **2 Divide into territories** in the panel: it chooses **Border** and the **Brush**.
       Choose another tool above the map if you like:
       - **Brush**: drag a line from border to border.
       - **Line**: click points, double-click or Enter at the last; Backspace takes back a
         point, Esc the line.
       - **Rectangle** or **Ellipse**: drag from corner to corner; Shift for a square or a
         circle.
       - **Polygon**: click its corners and double-click at the last, or press Enter, which
         closes it; Backspace takes back a corner, Esc the polygon. Or drag around an area.
       - **Shape**: choose **Circle**, **Triangle**, **Square**, **Hexagon** or **Octagon**, its
         **Size** across its corners in pixels and its **Rotation °**, then click on the map. The
         shape's outline follows the mouse.
    2. The line is drawn into the picture in the style of its lines. A line's ends are brought to
       a border, the coast or the map's edge near them; one ending far from any, and not back at
       its start, is not drawn, and a message says so. A rectangle, ellipse, polygon or shape is
       closed: it becomes a territory of its own. Each line or shape is one step: Ctrl+Z
       takes it back.

    The **Eraser** takes border lines away: drag over them, or click a border between two
    territories to take all of it. Its **Size** is its own, at first three times the lines'
    width.

    !!! tip
        Triangles, squares and hexagons **Snap** at first: each goes to the nearest place on a
        grid of equal shapes edge to edge, which starts at the map's top left corner, so the
        territories are neighbours. Triangles all point the same way; the gaps between them
        become triangles too. Untick **Snap** to place a shape freely. A shape too small for the
        picture's lines, or outside the picture, is not drawn; a message says why.

??? task "2 and 3: divide land and sea around points"

    1. Press **Place points** under step 2 or 3 in the panel.
    2. Click where territories and sea zones should have their middle. The cells between the
       points show on the map: each takes what is nearer to its point than to the others, a land
       point only land, a sea point only sea. Drag a point to move it; right-click it, or press
       **Delete** with the mouse over the map, to remove it.
    3. Or press **Fill land** or **Fill sea**: points spread evenly over the land or the sea where
       there are none yet, **Cell size** pixels apart. Fill sea divides the sea into sea zones.
    4. Press **Draw these borders** in the banner. The lines between the cells are drawn into
       the picture as one step: Ctrl+Z takes them back. The coast stays as it is. The points
       stay: to change the borders, move points and press it again, which replaces the borders
       it drew last, as long as nothing else was changed since.

    !!! tip
        Points are only a help for drawing: they are not saved, and **Clear** takes them away.
        A cell too small for a territory joins the cell beside it. On a very large map the
        editor may lack the memory to draw them; a message says how much is missing.

??? task "2 and 3: divide land or sea into a grid"

    1. Press **Grid…** under step 2 or 3 in the panel.
    2. Choose the pattern (squares, hexagons, offset squares) and how
       big the cells are: **Cells this wide** in pixels, or **This many columns** across. The
       dialog counts the territories that gives, at most 10,000.
    3. Choose **Where**: **Land only** (at first in step 2), **Sea only** (at first in step 3) or
       **Everywhere**, and press **Draw grid**.
    4. The grid's lines are drawn into the picture as borders, each only over the side chosen,
       so the coast stays as it is. It is one step: Ctrl+Z takes the whole grid back. **Done:
       make territories** makes a territory of each cell.

    !!! tip
        A map without land, or without sea, for the side chosen draws nothing; a message says
        why. On a very large map the editor may lack the memory to draw the grid; a message says
        how much is missing.

??? task "3 Sea zones"

    1. Click **3 Sea zones** in the panel: it chooses **Border** and the **Line**.
    2. Click points across the sea from coast to coast, or from a coast to the map's edge, and
       double-click at the last: each line parts the sea, as borders part the land.
    3. Or press **Fill sea**: points spread evenly over the sea, **Cell size** pixels apart, and
       **Draw these borders** in the banner draws the sea zones' borders (see the points task).

??? task "4 Look: paint terrain"

    1. Click **4 Look: terrain, names, stamps** in the panel: it chooses **Terrain**.
    2. Choose a texture in **Terrain ▾** above the map, eg Mountains, and the brush's **Size**.
    3. Drag across the map, also across borders. Each stroke is one step. **No terrain** takes
       terrain away.

    !!! tip
        The game shows terrain only in the relief. With a relief made by **Create relief** in Map
        look, the relief follows each stroke. Without one, press **Create relief…** under step 4.

??? task "4 Look: write names, place stamps and pictures, draw rivers"

    1. Click **4 Look: terrain, names, stamps** in the panel and choose **Labels & pictures**.
    2. Press **+ Add text**, then click on the map where the text goes. Type its words in
       **Text**. Or press **+ Add stamp ▾** and choose a symbol, eg City, Port or Compass rose,
       then click where it goes. Or press **+ Add picture…**, choose a PNG, JPG or GIF, and click
       where it goes. Or press **+ Add river**, then drag the river on the map, or click its
       points and double-click (or press Enter) to end it.
    3. Click a text, stamp, picture or river to choose it: it is outlined, and its fields show in the panel.
       Drag it to move it, or nudge it with the arrow keys while the mouse is over the map.
       **Delete** removes it.

    A river is look only: Done does not see it, and in the game it does nothing. A river that
    should part two territories is a border: paint it as sea.

    Each change is one step: Ctrl+Z takes it back.

    **Copy labels from another map…** takes the labels, stamps, pictures and rivers of a map drawn in
    Draw: choose its folder. Their pictures are copied into `draw/pictures` at once (one of the
    same name that differs is kept, the copy gets a new name); the labels come as one step, scaled
    when that map is of another size. A picture that is missing or does not read is left out.

    !!! tip
        The game shows labels, stamps, pictures and rivers only in the relief, as terrain. With a relief made by
        **Create relief** in Map look, the relief follows each change. Without one, press
        **Create relief…** under step 4.

??? task "5 Done: make territories"

    1. Click **5 Done: make territories** in the panel and press **Done: make territories**
       there, or the same button in the bar under the header.
    2. The areas between the coasts and lines become territories, each piece of sea a sea zone.
       The first time, a dialog lists them by name, **Land** and **Sea zones** apart, from top
       left to bottom right: land named by your names and labels, else *Territory 1, 2, …*, sea
       zones *Sea Zone 1, 2, …*. Type a name over, or change *Sea Zone* above the sea zones to
       rename all numbered ones you did not type over; the field you are in shows its area beside
       the list. A name already used stays red and keeps **Make territories** off. Take them, and
       the editor shows Home with every tool. Change the territories later in
       [Territories](territories.md). Done after that, on a map with territories, lists the
       changes as Draw borders does.
    - On a very large map, Done needs about 36 bytes of memory per pixel of the part it looks
      in: the part drawn, grown while an area reaches beyond it, eg the sea around an island up
      to the whole sheet. With less free it says how much it needs and has, and nothing changes:
      give the editor more memory ([New map](new-map.md)).

??? task "Every control"

    - **Paint:** **Land**, **Sea** or **Border** above the map: what the tool paints.
    - **Tool:** **Brush**, **Bucket**, **Line**, **Rectangle**, **Ellipse**, **Polygon**,
      **Shape** or **Eraser**: how. With Land or Sea, Rectangle, Ellipse, Polygon and Shape fill
      the area inside; with Border they draw its outline. The Bucket fills the area clicked with
      land or sea only: choosing it with Border chooses Land, and Border then chooses the Brush.
      The Eraser takes only borders away: choosing it chooses Border, and Land or Sea then
      chooses the Brush.
    - **Terrain ▾** above the map: the texture a drag paints with Terrain, or **No terrain**;
      **Import texture…** copies a picture of your own into the map's textures/ folder and
      paints with it.
    - **Size**: the brush's width in the picture's pixels, 4 to 1000, for Land and Sea with the
      Brush and the Line, and for Terrain; with the Eraser its own width. On a very large map,
      an area too big for the memory left is not filled; a message says how much is missing.
    - With Shape, the shape above the map, its **Size** across its corners, 20 to 3000 pixels,
      **Rotation °**, 0 to 359, clockwise, and **Snap** for triangles, squares and hexagons; a
      click draws it. With Points, a click adds a point;
      **Cell size**, 30 to 1000 pixels, is how far apart **Fill land** and **Fill sea** put
      theirs; **Clear** takes every point away; **Draw these borders** in the banner draws the
      cells' borders.
    - The banner says **Edits the picture**, also on a very large picture, where undo keeps
      only the parts a stroke changed; on Terrain, **Edits the terrain**.
      **Stop** stops the brush; choose a paint, a tool or a texture to paint again.
    - **Steps** in the panel: a click shows the step's buttons and chooses its paint and tool:
      1 Land and the Brush, 2 Border and the Brush, 3 Border and the Line, 4 Terrain. A ✓ marks
      step 1 once there is land and step 2 once borders are drawn. **Place points** (steps 2
      and 3) makes a click add a point, **Grid…** (steps 2 and 3) draws a grid of borders,
      **Fill sea** (step 3) fills the sea with points.
      Step 4's **Terrain** and **Labels & pictures** paint terrain or place labels; Paint and
      Tool above the map are then none, and choosing one goes back to step 1 (Land, Sea) or 2
      (Border). Step 5 stops painting, so the map rests until you choose a step, a paint or a
      tool again.
    - **+ Add text**, **+ Add stamp ▾** and **+ Add picture…**: the next click on the map places
      a text, a stamp or a picture. A picture is copied into `draw/pictures` at once. **+ Add
      river**: the next line dragged, or clicked point by point, is a river.
    - **Chosen text**: **Text** (Enter starts a new line), **Font** (**Territory name**, **Sea
      name**, **Region title** in spaced capitals, **Small note**; each brings its size and
      color), **Size**, **Color**, **Remove text**. **Chosen stamp**: **Stamp** (City, Capital,
      Town, Port, Castle, Mountain, Hills, Forest, Battle, Compass rose; each brings its color),
      **Size**, **Color**, **Remove stamp**. **Chosen picture**: **Scale %**, **Remove
      picture**. **Chosen river**: **Width**, **Color**, **Remove river**.
    - On Labels & pictures the banner says **Edits labels**.
    - **Coast**: **Waves** and **Strength %** of the relief's coasts, as in Map look's Create
      relief; only with a relief made there.
    - **Copy labels from another map…**: the labels of another map's `draw/labels.txt`, with
      their pictures.
    - **Done: make territories** in the bar under the header finds the territories where you
      painted and drew; once you take them, the editor with every tool shows.
    - The land and sea are saved as `draw/land.png`, the terrain as `draw/terrain.png` with its
      textures' names in map.properties, the labels, stamps, pictures and rivers as `draw/labels.txt` with the
      pictures in `draw/pictures`, in the map's folder, so they stay
      paintable. The game does not read that folder, and the zip for the map server leaves it
      out.
