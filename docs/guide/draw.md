# Draw

[← Guide](README.md){ .back }

Paint the map's land, sea and border lines as in a paint program. The panel at the right leads
you through five steps: **1 Land and sea**, **2 Territories**, **3 Sea zones**, **4 Look** and
**5 Done**. The step is what you paint: above the map show only its tools, **Land · Sea** and
the bucket in step 1, the border tools and the eraser in steps 2 and 3, **Terrain · Labels &
pictures** in step 4. Nothing switches by itself. The chosen step says in one sentence what to
do and shows its buttons; click another step to choose it. Steps 1 and 2 get a ✓ once land is
painted and borders are drawn; an undo takes the ✓ back with them.

Draw is the first step of a map from **Draw a map…**, not a tool of the finished map. While you
draw, the header says **Drawing** beside the map's name and has **Done: make territories** at
its right, and the sidebar is a narrow rail with only Draw; below it, greyed, a glyph for each
group of tools that comes once the territories are made (its tool tip names them).
The sheet lies in the middle of its room on a grey ground, with the zoom (−, %, +, Fit) at its
bottom right. The relief, which Map look makes later, is in step 4 while you draw. The map has no
views button and no legend while you draw; both come back with the territories. Press **Done: make territories** there when the map is drawn: the areas between the
coasts and lines become territories, and once you take them the editor shows Home with every
tool, without Draw. Change the territories later in [Territories](territories.md). Cancel in the
dialog keeps you drawing. A map that has its territories already, eg a grid, ends drawing at once,
unless you painted or drew lines since: those become territories first.

A map from Draw a map that has no territories yet, eg one closed before Done, opens in drawing
mode again, at step 1 *Land and sea*, with all you drew. Drawing mode keeps a `draw` folder in the map's
folder for this. A map from **New map** never opens in drawing mode, nor does removing every
territory or undoing Done.

??? task "A reference picture to trace"

    Below the steps, the card **Reference: none · Load…** takes a picture to draw after, eg a real map
    of Europe in 1914. It is copied into the map's `draw` folder and shown see-through over the
    sheet, fitted to the map. Only Draw shows it: it is never part of the map's picture, the
    relief, the small map or the zip you publish.

    - The line then says **Reference: reference.png**: **Show** switches it off and on; the
      **%** beside it is how much of the sheet shows through it; **Remove** takes it off the map
      (Ctrl+Z brings it back). **▸ More** at its end opens the rest below it.
    - **Move/scale**: drag on the map to move it, turn the mouse wheel to scale it about the
      mouse (Ctrl+wheel still zooms). The **×** in the pill over the map (Stop), Esc or any
      tool ends it. **X**, **Y** and
      **Scale %** set it exactly; **Fit to map** fits it again.
    - A new **Load…** replaces it.
    - **Take from reference**, started by step 1's **A picture to trace…** (after **Load…** when
      there is no reference yet): click a country in the reference picture and it is selected by
      its color, up to the lines around it; Shift+click adds another, a drag around an area
      selects what is inside. If a click takes its neighbours too, lower **Tolerance** in the
      pill over the map; if it runs through an opening in a line, eg of a scanned drawing, raise **Gaps**
      (lines open by up to that many px count as closed, 2 at first); a click on the sea or the
      background is refused. Then **Take as: Land** paints
      the selection as land with its coast, **Borders** draws its outlines as border lines, and
      **Both** does both (two steps: Ctrl+Z takes back the borders first). A country taken
      beside one taken before shares its line. **Clear** selects nothing; the pill's **×**
      (Stop) or Esc ends it.

    Every tool works through it as before: trace the coasts in step 1 and the borders in step 2.
    Its place and look are saved with the map, so it shows again when you open the map. A file
    that is no png, gif or jpg picture is not taken, and a message says so.

??? task "A base map: real countries without tracing"

    In step 1, **A base map…** brings real countries into the sheet (Draw a map's **Base map**
    does the same at the start, see [Start a new map](new-map.md)):

    - **Source**: *Natural Earth countries (built in)*, today's countries; *States and
      provinces (Natural Earth, loaded once)*, today's regions inside the countries, eg the
      states of the USA or the counties of the UK; **The world in the year**, with the year
      beside it, from 123000 BC to 2012, eg *323 BC* or *1914*; or **GeoJSON or SVG file:**
      **Choose…** a file of your own. A GeoJSON file must be a FeatureCollection of polygons in
      longitude and latitude; **Names from** says which property names them (the editor guesses
      NAME, name or ADMIN first).
    - **States and provinces** and **a year** are not part of the editor: the first time you
      choose one, it is loaded from the net (about 41 MB for the states and provinces, 1 to 4 MB
      for a year) and kept in the editor's folder *Base maps*, beside *Backups*, so the next
      time needs no net. The line where the countries are listed says what is loading. When it
      cannot be loaded, eg without internet or when the connection breaks off, the line says
      **Not loaded** and why, the list stays empty and **Try again** loads it once more. States
      and provinces of one name get what tells them apart in square brackets, so they stay two
      territories: their country, eg *Limburg [Belgium]* and *Limburg [Netherlands]*, or in one
      country their kind, eg *Cork [County]* and *Cork [City]*; rename them in step 2 if you
      like. A year's regions without a name are one region, *Unnamed*: untick it, or divide and
      name it in step 2. A year's borders come from the project
      [historical-basemaps](https://github.com/aourednik/historical-basemaps) (GPL 3) and are
      approximate: check them against a map you trust, and name the project in the notes of a
      map you make from one. The **?** beside Source says the same.
    - With **borders and names**, the seas of the area get their names too, eg *North Sea* or
      *Bay of Biscay*, each once, at sea (Natural Earth's named seas, public domain, about
      1.7 MB, loaded from the net the first time and kept in *Base maps*; not for an SVG file).
      Done names the sea zone holding such a name after it; the other sea zones are numbered.
      Without a connection there are no sea names and nothing is said.
    - An **SVG file**, eg a map of the UK's counties drawn in Inkscape: every closed, filled
      shape (path, polygon, rect, circle, ellipse) is a region, where its own and its groups'
      transforms put it, curves as short lines. **Names from** offers *inkscape:label*, *title*
      and *id*; a shape without one takes its group's, shapes of one name are one region, eg a
      country of several islands. Its last choice, *Each shape*, keeps every shape apart, as
      *Shape 1*, *Shape 2*…; it is chosen for you when the names would make one region of all
      the shapes, as in a file from Illustrator or Figma, whose shapes share a layer's name. An
      SVG is flat: **Area** and **Projection** are off, the drawing is fitted into the sheet
      whole. The line above the list says how many shapes were left out: the background (a
      rectangle over the whole drawing, eg its sea), those without a fill, open lines and what
      does not read. A label Inkscape wrote as "#Kent" names the shape *Kent*. *use*, CSS
      classes, text and pictures are not read.
    - **Area**: World, Europe, Asia, Africa, North America, South America, Oceania, Middle
      East, USA (the 48 states) or British Isles, or type **West**, **East**, **South** and
      **North** in degrees.
    - **Projection**: Mercator keeps shapes but grows the far north and south; Miller grows
      them less, for the world; Equirectangular keeps degrees equal. Each area chooses one
      first.
    - The preview has your map's shape: the area is fitted in whole, centered. Beside it, the
      countries with a part in the area, all ticked; untick those you do not want, or **None**
      and tick a few. Countries crossing the area's edge are cut at it.
    - **Draw**: **Land** paints the ticked countries as land with coasts; **Countries as
      territories** draws each country's borders into the picture as lines, one line between
      neighbours and none along the coast, and sets its name inside it. In step 2 divide a
      country with a border line, bend borders with **Move borders** or rename with **Name
      territories**; **Done** makes a territory of each, named after it.

    The editor looks for the territories as Done will: a country too small for a territory of
    its own gets no line and no name, its land goes to the neighbour it touches most, or alone to
    the sea zone around it. Further pieces of a country, eg islands, get its name with a number
    by size, eg *Italy 2*. The message after drawing says it, eg "✓ 52 countries with borders and
    names, 17 islands numbered; 9 too small for the map". The islands stay territories of their
    own; to make one a part of its country, use **Join** (see its task). Drawing again draws the same lines
    on the old ones and moves each country's name, so no name is doubled. When memory is short
    for the borders, nothing is drawn, not the land either, and a dialog says what is missing.
    Land and borders are a step each, so Ctrl+Z takes them back one by one. Then go on as with
    any drawing, eg sea zones in step 3.

??? task "Another TripleA map: copy its territories"

    In step 1, **Another TripleA map…** copies territories of another TripleA map into the sheet.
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
      is land and a lake in land is sea; **Territories** draws their borders as lines and sets
      their names, a land territory in step 2, a sea zone in step 3.

    Picture and territories are a step each, so Ctrl+Z takes them back one by one. Only the
    outlines, the picture and the names come: owners, units, PUs and connections do not.
    Their borders and the coast are drawn from their outlines, whatever lines the other map's
    picture has, and the editor looks for them as **Done** will: Done makes a territory of each,
    named after it (a name the map already has gets a number, eg "Red 2"); a further piece, eg
    an island, gets the name with a number, and one too small for the map goes to its neighbour.
    The message says what came, eg "✓ 260 territories with borders and names, 17 islands
    numbered; 10 too small for the map". A lake in a land territory stays part of it, and an
    islet in a sea zone that is no territory stays the sea zone's, as in that map; land or sea
    of no copied territory, eg the sheet around them, becomes a numbered territory or sea zone.
    The same territories copied again elsewhere get their lines there too and their names move
    there, so no name is doubled. Nothing is copied when no territory is ticked, the place lies
    off the map, memory is short or the map changed while the picture was read.

??? task "1 Land and sea"

    ![Draw: the step's tools above the map; the steps in the panel](img/draw.png#only-light){ .shot }
    ![Draw: the step's tools above the map; the steps in the panel](img/draw-dark.png#only-dark){ .shot }

    Step 1 shows **Start from**: **A base map…**, **Another TripleA map…**, **A picture to
    trace…** (see the reference task) or **Nothing: paint land yourself**, which chooses Land
    and the Brush; each tile says in a line what it brings. **▸ Sheet** shows the sheet's size and **Resize sheet…**, which
    makes the whole sheet bigger or smaller with all that is drawn on it.

    Step 1 paints areas. The one row above the map starts with the step, **① Land and sea**
    with *paint areas* under it, then **Land** and **Sea** and the tools by glyph and name; a
    very narrow window shows the glyphs alone. Every step has its own color: its number, the
    line under the row, the chosen tool's name and frame, and its row in the panel. The tools'
    glyphs are filled in the color you paint, the land's sand or the sea's blue. A pill floating
    over the top of the map says what happens, eg **Paints land**, and in a sentence what the
    chosen tool does and what comes of it, with the tool's fields after it, eg **Size**; the same
    sentence is the tool's tool tip. With the Brush, its round tip follows the mouse in that
    color. A tool stays chosen until you choose another; Esc drops a line or drag you began.

    1. Click **1 Land and sea** in the panel: it chooses **Land** and the **Brush**. Choose
       **Land** or **Sea** above the map and a tool; for the Brush and the Line also the brush's
       **Size** in pixels.
    2. With the Brush, drag across the map. The band shows where the brush goes; when you let
       go, the land or sea is painted into the map's picture. With the Line, click points and
       double-click at the last: the land or sea is painted along them, as wide as Size.
       **Rectangle** and **Ellipse**: drag from corner to corner (Shift for a square or a
       circle). **Polygon**: click its corners and double-click at the last or press Enter
       (Backspace takes back a corner, Esc the polygon), or drag around an area. For a coast
       that looks like one, choose **Rough**, **Rougher** or **Roughest** instead of
       **Straight** in the pill over the map: the Polygon's outline and the Line then run rough
       between the points you click, and the map shows the line so while you click. **Shape**: click where the shape goes. The area inside becomes land or sea; one
       outside the picture, or already all land or sea, is not filled, and a message says so.
       **Bucket**: click inside an area, eg a lake or a sea between border lines: all of it up
       to its lines and coast becomes land or sea, with coast lines; a line between two seas
       becomes the coast of land filled beside it. A click on a line, or on land with Land (sea
       with Sea), fills nothing, and a message says so. A gap or a channel up to 3 px wide stops
       the bucket; fill it with the Brush.
       Each stroke or area is one step: Ctrl+Z takes it back.
    !!! tip
        Painting changes only what turned from land to sea or back, and the coast around it.
        Border lines drawn inside the land stay. What you paint is meant: in the dialog, a coast
        moved or two islands joined start ticked. Land painted past the end of a border joins the
        two territories: that change starts unticked, so draw the border on first.

??? task "2 Territories"

    Step 2 draws lines, not areas: the row reads **② Territories**, *draw borders*, in another
    color, the tools' glyphs are outlines, and the freehand tool is the **Pen**, a pencil. The
    pill over the map says **Draws borders**, **Erases borders**, **Moves borders**, **Joins
    territories** or **Names territories**, and what the tool does. **Move borders** and **Name
    territories** stand in the row as **Move** and **Names**; their tool tips have the whole
    names.

    1. Click **2 Territories** in the panel: the tools above the map now draw border lines, the
       **Pen** chosen. Choose another tool if you like:
       - **Pen**: drag a line from border to border. A line that ends in the open stays, so a
         long border can be drawn in pieces: start the next line at its end. The area is
         divided once the border reaches another border, the coast or the map's edge.
       - **Line**: click points, double-click or Enter at the last; Backspace takes back a
         point, Esc the line. In the pill over the map choose how it runs between the points:
         **Straight**, **Rough**, **Rougher** or **Roughest** (a rough line is the same each
         time for the same points and stays near the straight one, so it never crosses another
         piece you clicked), or **Arc**, eg for a sea zone: click its start and its end, move
         the mouse to bend it to one side, and click.
       - **Rectangle** or **Ellipse**: drag from corner to corner; Shift for a square or a
         circle.
       - **Polygon**: click its corners and double-click at the last, or press Enter, which
         closes it; Backspace takes back a corner, Esc the polygon. Or drag around an area.
         With **Rough**, **Rougher** or **Roughest** chosen in the pill, its clicked sides are
         rough; an area dragged around stays as dragged.
       - **Shape**: choose **Circle**, **Triangle**, **Square**, **Hexagon** or **Octagon**, its
         **Size** across its corners in pixels and its **Rotation °**, then click on the map. The
         shape's outline follows the mouse.
    2. The line is drawn into the picture in the style of its lines. The pill over the map has
       the color and the width in pixels of the lines drawn next: at first those of the
       picture's lines, then **Black** or a dark grey, brown, red or blue. Only dark colors,
       as the editor finds the territories by their dark lines; borders in any color and width
       come with the relief (Map look, **Create relief**). **All** beside them draws every
       border of the step there is anew in that color and width, thinner or wider, as one step:
       in step 2 the borders between territories, in step 3 those between sea zones. The coast,
       a frame along the map's edge and the other step's lines stay as they are, and so does a
       line that parts nothing: one that ends in the open or lies inside one territory. On a big
       map it takes some seconds, on a very big one a minute or two; the header says *redrawing the borders…* and you can go on
       looking, a change meanwhile drops it. Lines so wide that a small territory would be covered
       are refused and said. A line that **Move** pushes is drawn
       anew like the picture's lines. A line's ends are brought to
       a border, the coast or the map's edge near them; one ending far from any stays open and
       divides nothing until a further line brings it to a border. A rectangle, ellipse, polygon or shape is
       closed: it becomes a territory of its own. Each line or shape is one step: Ctrl+Z
       takes it back.

    The **Eraser** takes border lines away: drag over them, or click on one. It works on the
    step's side alone: in step 2 it takes lines between two territories, in step 3 lines between
    two sea zones. The coast and the other side's lines under it stay, so sea never joins land;
    a click on such a line says where it is changed (*That is part of the coast: change it in
    step 1, Land and sea.*). A border that runs along the coast touching it counts as part of the
    coast and stays too, and where a line meets the coast a small wedge of it stays: both change
    by painting land or sea in step 1. While you drag, the map marks only the lines that will go. Its **Size** is
    its own, at first three times the lines' width.

    The lines you draw keep to the step's side too: a territory's border drawn in step 2 goes
    over land only, a sea zone's line in step 3 ends at the coast and never runs on over land.

    After Done the same border tools stay above the map in [Territories](territories.md), under
    **Borders**.

    !!! tip
        Triangles, squares and hexagons **Snap** at first: each goes to the nearest place on a
        grid of equal shapes edge to edge, which starts at the map's top left corner, so the
        territories are neighbours. Triangles all point the same way; the gaps between them
        become triangles too. Untick **Snap** to place a shape freely. A shape too small for the
        picture's lines, or outside the picture, is not drawn; a message says why.

??? task "2 and 3: divide land and sea around points"

    Under **Quick ways to divide**, steps 2 and 3 have two tiles: **Place points** and
    **Grid**. They are two ways, not one after the other: points give a territory or sea zone
    around each point, the grid a regular pattern.

    1. Press **Place points** under step 2 or 3 in the panel. The pill over the map then has
       **Clear** and **Draw these borders**. The step's tools stay above the map, none chosen:
       choosing one, the pill's **×** (Stop) or Esc leaves the points, which stay the map's.
    2. Click where territories and sea zones should have their middle. The cells between the
       points show on the map: each takes what is nearer to its point than to the others, a land
       point only land, a sea point only sea. Drag a point to move it; right-click it, or press
       **Delete** with the mouse over the map, to remove it.
    3. Press **Draw these borders** in the pill. The lines halfway between the points are drawn into
       the picture as one step: Ctrl+Z takes them back. The coast stays as it is. Then the
       points are over and you see the result, with the step's tool again. The points stay the
       map's: press **Place points** to see them again, move some and press **Draw these
       borders** again, which replaces the borders it drew last, as long as nothing else was
       changed since.

    **Fill land** (step 2) and **Fill sea** (step 3) propose the points for you, and show what
    comes of them before anything is drawn:

    1. Press **Fill land** or **Fill sea** in the tile. The map shows points spread evenly over
       the land or the sea where you placed none, as small rings, and the cells' borders they
       give, together with your own points' cells. The pill counts them, eg **About 35 sea
       zones**. Nothing is in the map yet, and nothing to undo.
    2. Change **Cell size** in the tile, the distance between the points in pixels: the preview
       and the count follow at once. You can still add, move and remove points of your own.
    3. Press **Apply** in the pill: the proposed points become the map's and all cells' borders
       are drawn, as one step that Ctrl+Z takes back whole. **Cancel**, Esc or another tool
       leaves the map exactly as it was.

    !!! tip
        Points are saved with the map, each change one step that Ctrl+Z takes back; **Clear**
        takes them away, and new points then draw beside the borders drawn before.
        A cell too small for a territory joins the cell beside it. On a very large map the
        editor may lack the memory to draw them; a message says how much is missing.

??? task "2 and 3: divide land or sea into a grid"

    1. Press the tile **Grid** under step 2 or 3 in the panel, instead of points. The tile opens
       with the grid's choices, and the map shows the grid they give as a preview; nothing is
       drawn yet.
    2. Choose the pattern (squares, hexagons, offset squares; a pattern's tool tip says its
       neighbours) and how big the cells are: **Cells this wide** in pixels, or **This many
       columns** across, at most 10,000 cells.
    3. Choose **Where**: **Land only** (at first in step 2), **Sea only** (at first in step 3) or
       **Everywhere**. Each choice changes the preview at once, and the pill counts what it
       gives, eg **About 82 territories**; a cell counts for the side its middle lies on. On a
       sheet that has nothing of the side, eg **Land only** before any land is painted, no grid
       shows: the pill says so (*No land under the grid: paint land in step 1, Land and sea, or
       choose Everywhere in the panel.*) and **Apply** is off.
    4. Press **Apply** in the pill. The grid's lines are drawn into the picture as borders, each
       only over the side chosen, so the coast stays as it is. It is one step: Ctrl+Z takes the
       whole grid back. **Cancel**, Esc or another tool draws nothing. **Done: make
       territories** makes a territory of each cell.

    !!! tip
        A map without land, or without sea, for the side chosen draws nothing; a message says
        why. On a very large map the editor may lack the memory to draw the grid; a message says
        how much is missing.

??? task "3 Sea zones"

    1. Click **3 Sea zones** in the panel: it chooses the **Line**, which draws border lines.
    2. Click points across the sea from coast to coast, or from a coast to the map's edge, and
       double-click at the last: each line parts the sea, as borders part the land.
    3. Or press **Fill sea**: the map shows sea zones around points spread evenly over the sea
       and the pill counts them; change **Cell size** until the number suits the map, then
       **Apply** draws their borders (see the points task).

??? task "2 and 3: see the territories while you draw"

    Draw border lines, and a moment after each stroke the editor finds the areas they close, as
    **Done** would make them. Erase a line, or press Ctrl+Z, and the two become one again. A
    line that stops short of the next one parts nothing until you close the gap. The map shows
    land, sea and lines only, no colors.

    - In the panel, **Territories** with **n · m named** beside it (step 3: **Sea zones**) lists
      them with their share of the map (from 1 %): first those still without a name, in grey
      by a number, eg "Territory 3", as Done would give it, then the named ones from A to Z.
      Eight rows show before the list scrolls. A territory with an island joined to it is one
      row, eg "Italy · 2 areas".
    - Click one in the list: it is marked on the map, and **Name** below the list names it; each
      name is one step.
    - While **Show on map** is ticked, the named ones show their names inside them. Names never
      lie over each other: where two would, the bigger territory's shows. A name much wider
      than its territory, eg a small island's, waits too, so it does not lie over its
      neighbours. More show as you zoom in.
    - A map begun as a **Grid** has a name in each cell, eg B2. A cell you divide gets one part
      without a name.
    - The areas are only found while you draw: they are not saved and are no step. On a map too
      big for the memory the panel says that they do not show; you can draw on, and Done finds
      them.

??? task "2 and 3: make some cells of a grid bigger"

    After **Grid** or **Draw these borders**, or on any borders you drew:

    1. Press **Move** (Move borders) above the map, after the Eraser. A fine ring at the mouse
       shows how far around it borders move along: **Size** in the pill is its width (150 px at
       first).
    2. Drag a border, or a corner where three territories meet, away from the middle of the cell
       to make it bigger. The borders in the ring bend along, most in its middle, and show as
       thin pink lines while you drag; **Esc** drops the drag.
    3. Let go: the lines are drawn anew there, as wide as before, as one step. Ctrl+Z takes it back.

    Coast, land and the sheet's edge stay: a border slides along them. Step 2 moves the land's
    borders, step 3 the sea zones'. The names move along with their territories. Right after a
    push the editor finds the territories anew, as Done will: if one would be lost, cut in two or
    too small, the push is taken back and a message says which; push less far. Save, Ctrl+Z, Done
    and the next drag finish that check first. Right after a stroke the editor may still be
    finding the territories; your drag then waits for them.

??? task "1 and 2: make an island or a part of the map bigger"

    An island too small for its units, or a part of a continent with many small territories,
    eg Europe on a world map:

    1. Press **Enlarge a part…** in the panel of step 1 or 2.
    2. Click an island: its frame is the part. Or drag a frame around any part of the map, eg
       half a continent.
    3. In the pill, set **Scale %**, 50 to 300: over 100 makes the part bigger, under 100
       smaller. **Both** keeps its shape, **Across** makes it only wider or narrower, **Down**
       only higher or lower. Pink lines over the map show the part at its new size: the frame
       as it is (dashed), where its edge goes, and the outer dashed line up to which the map
       around gives way.
    4. Press **Apply**: it is one step, Ctrl+Z takes it back. **Cancel** drops the frame.

    The part grows or shrinks about its middle. Around it the map gives way, most at the part
    and not at all at the outer line, so nothing tears; beyond that line nothing changes. Land
    and sea, the borders, the names, points, terrain and labels move along. The lines are drawn
    anew in the picture's line color: unbroken and as wide as before, however much the part
    grows and however often you enlarge it. All lines of the part get one width, the one most
    of them have. A label, stamp or picture moves but keeps its size; the reference picture
    stays.

    Apply is off, and the pill says why, when the frame holds nothing, when the part with
    the map that gives way around it would leave the map (choose a scale nearer 100 %, or a
    part farther from the edge), or when the part holds a dark area that is no line, which
    would be lost. Right after Apply the editor finds the territories anew, as Done will: if
    one or a name would be lost, eg an island shrunk until it is too small, or one would be
    cut in two, eg a narrow neck of land closed, the step is taken back and a message says
    which. An island that was too small to be a territory may become one.

??? task "2 and 3: join an island to a territory"

    A base map and a copied map give each island its own territory, eg *Italy 2* for Sardinia.
    The editor leaves them so. Where an island shall belong to a territory, join it:

    1. Press **Join** above the map, after Move. The pill says **Click the island or area to
       join**.
    2. Click the island: it is marked, and the pill says **Now click the territory it belongs
       to**. Esc or the pill's **×** drops that click.
    3. Click the territory. The island now carries its name: the list shows one row for both,
       eg "Italy · 2 areas", the map shows the name once, in the bigger part, and pointing at
       either marks both. **Done** makes one territory of them, with two outlines, its center
       in the bigger part and the neighbours of both. It is one step: Ctrl+Z takes it back.

    - A territory without a name is asked its name first, in a field on the map; island and
      territory then get it in one step. If only the area clicked first has a name, the
      other becomes part of it, whichever way round you click.
    - A very small island is at first part of its sea zone. Click it with **Join** or
      **Names**: it is named *Island* and is a territory from then on; click it again to
      join or rename it. Small islands without a name stay part of the sea zone; one of only
      a few pixels is too small even so: paint it bigger.
    - A very small lake is at first part of the land around it, and the game would draw that
      land's colour over it. Click it in step 3 with **Join** or **Names**: it is named *Lake*
      and is a sea zone from then on.
    - Join more islands the same way: a territory may have any number of parts.
    - Only the area you click first changes: what was joined to it before keeps the name it
      had. (If only the first has a name, it is the second that changes.)
    - Land joins land and sea zones join sea zones (step 3); land with sea is refused.
    - To part it again, press **Join**, click the island and press **Own territory** in the
      pill: it loses the shared name and is a territory of its own again, without a name
      until you give it one with **Names**.
    - **Names** on a joined territory renames all its parts. A name another territory has is
      still refused when typed: Join is the way to give two areas one name.

??? task "2 and 3: name the territories"

    1. Press **Names** above the map (Name territories in step 2, Name sea zones in step 3),
       after the border tools. The territory under the mouse is marked.
    2. Click in a territory: a small field opens there with its name. Type and press **Enter**:
       the name is set deep inside it, and the field moves on to the next territory without a
       name, from top left to bottom right, brought into view. **Esc** closes the field; a click
       beside it keeps what you typed, or a message says why the name was not taken. An empty name takes the name away; a name another
       territory has turns the field red and is not taken.
    3. Another tool ends naming. Each name is one step: Ctrl+Z takes it back.

    !!! tip
        Labels are look only: a text label names no territory. Use Name territories for that.

??? task "4 Look: paint terrain"

    1. Click **4 Look** in the panel: it chooses **Terrain** above the map.
    2. Choose a texture in the menu above the map that is named after the chosen one, eg
       **Forest ▾**, and the brush's **Size**.
    3. Drag across the map, also across borders. Each stroke is one step. **No terrain** takes
       terrain away.

    !!! tip
        The game shows terrain only in the relief. With a relief made by **Create relief…**, the
        relief follows each stroke. Without one, press **Create relief…** in step 4's
        **Relief** card.

??? task "4 Look: the relief"

    Step 4's **Relief** card is the relief while you draw. **Create relief…** makes it, its look
    chosen in a dialog. **Waves along the coasts** and **Strength %** change how the relief
    draws the coasts: each change makes the whole relief anew, then takes it as one step. They
    work once Create relief has made a relief here; else they are off, and the card says
    why.

    **Free band px** and **Textures cover %** are for the textures, and work the same way. The
    game fills a territory in its owner's color and draws the relief over it. With a free band
    of eg 10, textures stay 10 pixels off every land border and coast, so the owner's color
    shows there; a territory narrower than two bands gets no texture. The band comes with the
    territories, so painted terrain shows it after Done. Textures cover % says how much a
    texture hides the color below it: 100 hides it, the 90 it starts with lets a little through.
    The premade textures are thin strokes that hide little either way; **Rock**, **Ice** and
    **Sand** are ground that covers, eg for impassable land.

    Where the map shows the relief: steps 1 to 3 and step 4's tools, **Terrain** and **Labels &
    pictures**, show the picture they work on; step 5 shows the relief, and so does the card's
    tick **Show relief on the map**. A relief just made, or made anew in another look, sets the
    tick, so you see it; choosing Terrain or Labels & pictures clears it. While it is ticked the
    pill says **Shows the relief** and no tool is on.

??? task "4 Look: write names, place stamps and pictures, draw rivers"

    1. Click **4 Look** in the panel. Its tools are in the toolbar above the map, where the
       panel's **↖ Use the toolbar above the map** points: choose **Labels & pictures** there.
       The add buttons stand beside it, in the same row; with nothing placed yet the pill over
       the map says to choose one of them, and the panel says **Nothing chosen**.
    2. Press **+ Add text**, then click on the map where the text goes. Type its words in
       **Text**. Or press **+ Add stamp ▾** and choose a symbol, eg City, Port or Compass rose,
       then click where it goes. Or press **+ Add picture…**, choose a PNG, JPG or GIF, and click
       where it goes. Or press **+ Add river**, then drag the river on the map, or click its
       points and double-click (or press Enter) to end it; clicked, it runs **Straight**, rough
       in three grades or as an **Arc** between the points, as chosen in the pill.
    3. Click a text, stamp, picture or river to choose it: it is outlined, and its fields show in the panel.
       Drag it to move it, or nudge it with the arrow keys while the mouse is over the map.
       **Delete** removes it.

    A river is look only: Done does not see it, and in the game it does nothing. A river that
    should part two territories is a border: paint it as sea.

    Each change is one step: Ctrl+Z takes it back.

    **▸ Labels from another map › Copy labels from another map…** takes the labels, stamps, pictures and rivers of a map drawn in
    Draw: choose its folder. Their pictures are copied into `draw/pictures` at once (one of the
    same name that differs is kept, the copy gets a new name); the labels come as one step, scaled
    when that map is of another size. A picture that is missing or does not read is left out.

    !!! tip
        The game shows labels, stamps, pictures and rivers only in the relief, as terrain. With a
        relief made by **Create relief…**, the relief follows each change. Without one, press
        **Create relief…** in step 4's **Relief** card.

??? task "5 Done: make territories"

    1. Click **5 Done** in the panel. It lists what Done will find: land painted, the territories
       it would make, how many names it has for the areas (the rest get
       numbers), and whether lines divide the sea (else *One sea zone: divide it
       in step 3*, a hint, as a map may have one); **Show on map** shows the names. Without a
       relief it says so, with **Create relief…**. Press **Done: make territories** there, or the
       same button in the header.
    2. The areas between the coasts and lines become territories, each piece of sea a sea zone.
       The first time, a dialog says in one line what Done makes, eg *69 territories and 35 sea
       zones. 4 territories have no name yet.* Below it are two lists, apart: **Land (n)** at the
       left and **Sea zones (n)** at the right (one under the other in a narrow dialog). Land
       has those without a name on top, as *Territory 1, 2, …*, then the named ones from A to Z:
       type a name over; the field you are in shows its area beside the lists. Sea zones
       named in Draw, eg after a base map's seas, keep that name; those without a name are
       numbered, as is usual: above their list stands *35 sea zones,
       numbered: Sea Zone 1 to 35*; change *Sea Zone* there, eg to *SZ*, and the list shows
       all of them you did not type over renamed at once. With all land named (*All territories
       are named; the sea zones are numbered.*) there is nothing to fill in: press **Make
       territories**.
    3. A
       territory of several areas, eg an island joined to its country, says so, in a line
       under the summary and at its row: *Italy (2 parts)*. Areas that carry one name become
       one territory, also when the names came from a file changed by hand; names that differ
       only in capitals, eg *Spain* and *spain*, count as one name.
    4. A name already used, also one that differs only in capitals, turns its field red and
       keeps **Make territories** off. Take them, and
       the editor shows Home with every tool. The new territories are not marked as changed:
       only what you set on them afterwards is. Change the territories later in
       [Territories](territories.md). Done after that, on a map with territories, lists the
       changes as Make territories in Territories does.
    - On a very large map, Done needs about 36 bytes of memory per pixel of the part it looks
      in: the part drawn, grown while an area reaches beyond it, eg the sea around an island up
      to the whole sheet. With less free it says how much it needs and has, and nothing changes:
      give the editor more memory ([New map](new-map.md)).

??? task "Every control"

    - The row above the map starts with the step: its number and title, under it what it does,
      eg **② Territories**, *draw borders*. The step's color is its number's, the line under the
      row, the chosen tool's and, lighter, the step's row in the panel.
    - **Land** and **Sea** above the map, step 1 only: what the tool paints. Steps 2 and 3
      draw border lines.
    - The tools, by glyph and name where the window has room: **Brush** (step 1) or **Pen**
      (steps 2 and 3), **Bucket** (step 1), **Line**, **Rectangle**, **Ellipse**,
      **Polygon**, **Shape**, **Eraser** and **Move** (Move borders; the last two in steps 2 and
      3). In
      step 1 Rectangle, Ellipse,
      Polygon and Shape fill the area inside with land or sea, and their glyphs are filled in
      that color; in steps 2 and 3 they draw its outline, and their glyphs are outlines.
    - **Straight ▾** in the pill over the map, with the Line and the Polygon: how the line
      runs between the points clicked. **Straight**; **Rough**, **Rougher**, **Roughest**, eg
      for a coast or a land border; **Arc**, the Line's alone, eg for a sea zone: start, end,
      then a click where it bends.
    - **Terrain** and **Labels & pictures** above the map, step 4 only.
    - The texture menu above the map, named after its choice, eg **Forest ▾**: the texture a
      drag paints with Terrain, or **No terrain**;
      **Import texture…** copies a picture of your own into the map's textures/ folder and
      paints with it.
    - **Size**, in the pill over the map: the brush's width in the picture's pixels, 4 to 1000,
      for Land and Sea with the Brush and the Line, and for Terrain; with the Eraser its own
      width, with Move how far around the mouse borders move along. On a very large map,
      an area too big for the memory left is not filled; a message says how much is missing.
    - With Shape, in the pill, the shape, its **Size** across its corners, 20 to 3000 pixels,
      **Rotation °**, 0 to 359, clockwise, and **Snap** for triangles, squares and hexagons; a
      click draws it. With Points, a click adds a point;
      **Cell size** in the panel, 30 to 1000 pixels, is how far apart **Fill land** and **Fill
      sea** propose theirs; **Clear** takes every point away; **Draw these borders** in the pill
      draws the cells' borders and ends the points. With a preview of **Fill** or **Grid**, the
      pill has **Apply** and **Cancel**; with one of **Enlarge a part…** (steps 1 and 2, in the
      panel) also **Scale %** and **Both**, **Across** or **Down**.
    - The pill over the top of the map says what happens: **Paints land**, **Paints sea**,
      **Draws borders**, **Erases borders**, **Moves borders**, **Joins territories**, **Names
      territories** (step 3: **Joins sea zones**, **Names sea zones**), **Places points**,
      **Previews territories**, **Previews sea zones** or **Previews a grid**, **Enlarges a
      part** or **Previews the part**, on Terrain
      **Paints terrain**; beside it a
      sentence on what the chosen tool does, on more lines in a narrow window, never cut, then
      the tool's fields. It floats: the map does not move when it changes. Work that takes a
      while, eg checking moved borders, shows in it too. A tool has no Stop: it stays chosen.
      Only what must be left has a small **×** (Stop), as Esc: Place points, Take from
      reference, Move/scale of the reference, a label still to place, Join's first click. A
      preview has **Cancel** instead.
    - The zoom at the map's bottom right: **−**, the percent (a click gives 100 %), **+** and
      **Fit** (Ctrl+0).
    - **Steps** in the panel: a click shows the step's buttons and its tools above the map:
      1 Land and the Brush, 2 the Pen, 3 the Line, 4 Terrain. A ✓ marks step 1 once there is
      land and step 2 once borders are drawn. Under **Quick ways to divide** (steps 2 and 3),
      the tile **Place points** makes a click add a point, **Fill land** (step 2) and
      **Fill sea** (step 3) in it preview the land or sea filled with points, and the tile
      **Grid** opens a grid's choices and previews it instead. Step 5 stops painting, so the map
      rests until you choose another step.
      A map opened again goes on at the step chosen last.
    - **Reference: …**, the card below the steps: the reference picture, see its task.
    - **Join** above the map, steps 2 and 3: two clicks make an island part of a territory, see
      its task.
    - **+ Add text**, **+ Add stamp ▾** and **+ Add picture…**, above the map beside **Labels &
      pictures** while it is chosen: the next click on the map places
      a text, a stamp or a picture. A picture is copied into `draw/pictures` at once. **+ Add
      river**: the next line dragged, or clicked point by point, is a river.
    - **Names** (Name territories, step 3: Name sea zones) above the map, steps 2 and 3: a
      click in an area names it, see its task.
    - **Chosen text**: **Text** (Enter starts a new line), **Font** (**Large label**, **Sea
      label**, **Region title** in spaced capitals, **Small note**; each brings its size and
      color), **Size**, **Color**, **Remove text**. **Chosen stamp**: **Stamp** (City, Capital,
      Town, Port, Castle, Mountain, Hills, Forest, Battle, Compass rose; each brings its color),
      **Size**, **Color**, **Remove stamp**. **Chosen picture**: **Scale %**, **Remove
      picture**. **Chosen river**: **Width**, **Color**, **Remove river**.
    - On Labels & pictures the pill says **Places labels**, and what to do: with nothing placed
      yet, to choose Add text, Add stamp, Add picture or Add river above; else to click one to
      choose it. With none chosen the panel says **Nothing chosen** where the chosen one's
      fields stand.
    - **Relief** (step 4): **Show relief on the map** shows the map as the game draws it, instead
      of the picture step 4's tools work on (step 5 always shows it; steps 1 to 3 the picture).
      **Waves along the coasts** and **Strength %** of the relief's coasts, **Free band px**
      (textures stay that far off the land's borders) and **Textures cover %**,
      as in Create relief; only with a relief made by it, else the card says why. **Create
      relief…** makes it.
    - **Copy labels from another map…**: the labels of another map's `draw/labels.txt`, with
      their pictures.
    - **Done: make territories** in the header finds the territories where you
      drew; once you take them, the editor with every tool shows.
    - The land and sea are saved as `draw/land.png`, the terrain as `draw/terrain.png` with its
      textures' names in map.properties, the names as `draw/names.txt`, the labels, stamps, pictures and rivers as `draw/labels.txt` with the
      pictures in `draw/pictures`, in the map's folder, so they stay
      paintable. The game does not read that folder, and the zip for the map server leaves it
      out.
