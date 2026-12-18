# Territories

[← Guide](README.md){ .back }

Click a territory to change it. Use Paint to give many territories an owner, a value or units at
once. The tool shows the map with its toolbar, the list of territories on the right, and the
chosen territory in place of the list.

??? task "Give a territory its owner, value and units"

    ![A chosen territory: Name, Kind, Owner, PUs per turn, Capital of its owner, Victory city and Units at the start](img/territories.png#only-light){ .shot }
    ![A chosen territory: Name, Kind, Owner, PUs per turn, Capital of its owner, Victory city and Units at the start](img/territories-dark.png#only-dark){ .shot }

    1. With **Select** chosen above the map, click the territory on the map or in the list.
    2. Choose its **Owner**, or No owner.
    3. Type its **PUs per turn**.
    4. Tick **Capital of its owner** if it is the nation's capital.
    5. Under **Units at the start** press **+ Add units**, pick a kind and type how many.

    !!! tip
        Type 0 as a count to remove that kind of unit.

??? task "Paint many territories at once"

    1. Press **Paint ▾** above the map and choose a brush: **Owner**, **Capital**, **PUs per
       turn**, **Units**, **Passable**, **Terrain effects** or **Textures**.
    2. Click a territory, or drag across several.
    3. Watch the pill over the map: it says what is painted, eg **Paints owner**, and has a
       field for the value. The **Paint** button itself says the kind, eg **Paint: Owner ▾**.
    4. A brush stays chosen, as a tool in Draw does: press **Select** or Esc to end painting.
       Esc during a drag first drops that stroke.

    ![The map's toolbar: Territories and what it does, Select, Paint, Places, Borders, Reshape, Join, Names, View and the map picture menu](img/territories-paint.png#only-light){ .wide }
    ![The map's toolbar: Territories and what it does, Select, Paint, Places, Borders, Reshape, Join, Names, View and the map picture menu](img/territories-paint-dark.png#only-dark){ .wide }

    !!! tip
        To paint units, choose a territory that has them first: Paint ▾ › Units then offers
        **Copy units of …**.

??? task "Move where the game draws units and names"

    1. Press **Places ▾** above the map and tick a kind, for example **Unit places** or **Names**.
    2. Drag a place to where the game should draw it. To move several at once, hold Shift and
       drag a box around them, then drag one of them or press the arrow keys.
    3. Right click a unit place for more, for example **Remove this unit place**.
    4. For every territory at once, choose **Lay out unit places** or **Create missing places**
       in the same menu.

    All items are under Places in [Menus](menus.md).

    !!! tip
        For one territory, **Move places** in its "On the map" section switches the Places mode
        on.

??? task "Draw new borders"

    1. Press **Borders** above the map. The row then reads **Borders**, *edit the picture*, and
       has Draw's border tools by glyph and name, the same as in [Draw](draw.md):
       **Pen** (drag a line), **Line** (click points; in the pill **Straight**, rough in three
       grades or an **Arc**, as in Draw), **Rectangle**, **Ellipse**, **Polygon** (straight or
       rough),
       **Shape** (a click draws a circle, triangle, square, hexagon or octagon; size, rotation and
       Snap in the pill over the map) or **Eraser**; **Move** after them shifts a border, see the
       next task. The relief is hidden so the lines show;
       lines take the width and colour most of the picture's lines have, or those chosen in
       the pill: black or a dark grey, brown, red or blue, 1 to 12 px (dark only, as
       territories are found by their dark lines). **All** beside them draws every border there
       is anew in that color and width: choose **All land borders** or **All sea zone
       borders**. The territories stay as they are; so do the coast's lines and lines that part
       nothing, eg one ending in the open. It is one step, and waits until lines you drew are
       made territories or undone. Pressed again in the same look it changes nothing and says
       so (with lines wider than about 8 px a few pixels may change). Lines that would cover
       a small territory are refused. The relief stays as it is; only a lake inside a land
       shows the picture, so after sea zone borders in such a lake were redrawn, press
       **Create relief** again.
    2. Draw across the picture. A line joins existing borders where it ends near them. The
       **Eraser** takes a line away where you drag, or a whole border with a click.
    3. Press **Make territories** in the pill over the map; it counts the lines drawn since
       territories were last made. The pill's **×** (Stop) or Esc ends drawing, keeps the lines
       and brings Territories' own row back. The territories enclosed by the new lines are found; the rest
       stay as they were. A dialog lists the changes, each with a **Take** tick: what it
       splits, merges or moves, and the names of new territories. A change your lines cross
       starts ticked (a merge, or land moving to a neighbour, only where you used the Eraser);
       one they do not touch, or that runs through a gap in an old line, starts unticked and
       says why, as does an area outside the old map.
       A new area of a change taken is added under the name you give it.
       A small area is found when your lines close it all around, eg a little island outlined
       in a sea zone; one closed partly by an older line must be a bit bigger to count. Trace
       an island the picture shows on its coast line or just beside it: farther off, the sea
       between your line and the coast comes as an area of its own.
       A change not taken stays as it was. Cancel keeps your lines, so you can close a gap
       first.
    4. Save. Only the tiles the lines touched are written, their first version kept in Backups.

    !!! tip
        New territories are named by number; rename them in the list.

??? task "Move a border"

    1. Press **Borders** above the map, then **Move** (Move borders), after the Eraser. A fine
       ring at the mouse shows how far around it borders move along: **Size** in the pill is its
       width (150 px at first).
    2. Drag a border, or a corner where three territories meet. The borders in the ring bend
       along, most in its middle, and show as thin pink lines while you drag; **Esc** drops the
       drag. A drag that starts by a border between two lands moves the land's borders, one by a
       border between two sea zones the sea zones'. Coasts and the map's edge stay: a border
       slides along them. Water between two lands, a strait or a lake, however narrow, is a
       coast too and no border.
    3. Let go: the lines are drawn anew there, as wide as before, and the territories follow at
       once, as one step; there is nothing to make again. Each keeps its name, owner, PUs, units
       and centre; a place the border passed is found again; two that now touch are connected,
       two that no longer do are not, and a message names them, with **Undo**. Ctrl+Z takes the
       push back.

    A push that would make a territory or one of its parts too small, cut it in two or leave
    its centre outside is not made, and a message says which territory; push less far. Nor is
    one where a line you drew still waits for **Make territories**: make the territories or
    undo the line first.

??? task "Give a territory land of its neighbours: Reshape"

    1. Choose the territory, then press **Reshape** above the map (or **Reshape…** in its "On
       the map" section).
    2. Choose the land it gets: **Bucket** (click a neighbour's area to take all of it) or
       **Polygon** (click corners, double-click to close).
       Only land of land and sea of sea is taken; the chosen part shows in the territory's
       colour, and the panel says what it takes, for example *+ 1 area from Castile (about 20 %)*.
       A neighbour your outline only grazes loses nothing.
    3. Press **Apply**. The borders move as one step: the old line between them goes from the
       picture and a new one is drawn where they now meet. The territory keeps its owner, units
       and places; a neighbour's places in the land it lost are found again; territories that now
       touch it are connected, ones that no longer do are not, and the message names them. A
       neighbour taken whole becomes part of it, after asking when it has something to lose.
       **Cancel** drops what you chose; Ctrl+Z takes an Apply back.

    !!! tip
        To shift a border a little, use **Borders** › **Move**: Reshape is for whole pieces of
        land.

??? task "Split or merge territories"

    1. Choose the territory.
    2. To cut it in two, press **Split with a line…**, draw a line across the territory and name
       the new one in the dialog.
    3. To add others to it, press **Merge into this…**, then click each territory that belongs
       to it, for example the islands of a group. The pill's **×** (Stop) or Esc ends. For land, a click on an
       island the picture shows in a sea zone, one that is no territory of its own, adds the
       island to it, connected to that sea zone.
    4. To make it part of another, press **Merge into…** and choose the other territory, or
       press **Join** above the map, click it, then click the other territory.

    !!! tip
        Land and sea cannot be merged; an island in a sea zone can be added to land.

??? task "Every control"

    **The map and its toolbar**

    The map has the same frame in every tool, the one of [Draw](draw.md): one row above it,
    the sheet in the middle of a grey ground, a pill floating over its top and the zoom at its
    bottom right. The map never moves when the pill shows or changes.

    - The row starts with the tool and what it does now, eg **Territories**, *select* or *paint
      owner*; while Borders or Reshape is on it reads **Borders**, *edit the picture* or
      **Reshape**, *take neighbours' land*, and has that mode's tools.
    - **Select** is the usual mode: a click on the map chooses the territory.
    - **Paint ▾**, with a paint roller, opens the brush menu: owner, capital, PUs, units,
      passable, terrain effects, textures (most are thin strokes that let the owner's color
      through; **Rock**, **Ice** and **Sand** cover it, eg for impassable land; with a texture
      brush the map shows the textures, and terrain painted in Draw, as the relief makes them,
      with its free band and cover, see [Map look](map-look.md)). While a brush is chosen, a
      click or drag paints, the button says what, eg **Paint: Owner ▾**, and the pill says what
      is painted and has a field for the value. See Paint in [Menus](menus.md). **Select** or
      Esc ends it.
    - The pill over the map says what a mode does: a badge, eg **Paints owner**, **Edit mode**
      or **Edits the picture**, a sentence and the mode's fields. A brush has no button there.
      A mode that must be left has a small **×** (Stop), as Esc: Borders, merging, moving places,
      decorations, Join's first click, Connections' connecting. Where something is previewed
      there is **Apply** and **Cancel** (Reshape) or **Cancel** (Split). While you follow a step
      of Home's guide, the step and how far it is stand in the pill's first line, with **Next**.
    - **View: Game ▾** and the map picture menu stand at the row's right end. **View** switches
      the colouring: Game, Owners, Political, Values. See View in [Menus](menus.md). While
      Borders or Reshape is on they make room for its tools.
    - **Places** shows where the game draws units, names, flags and markers on every territory,
      to drag; lays out unit places; creates missing ones. See Places in [Menus](menus.md).
    - **Borders** turns the row into Draw's border tools: Pen, Line, Rectangle, Ellipse,
      Polygon, Shape and Eraser draw lines into
      the map's picture or take them out, as in [Draw](draw.md). The relief is hidden meanwhile.
      Then **Make territories** finds the territories between the lines, keeping names, owners
      and units where a territory stays. Lines drawn are kept with the map until a save writes
      the tiles they touched. **Move** (Move borders), the last of them, shifts a border by a
      drag, **Size** in the pill wide; the territories follow at once, without Make territories.
    - **Reshape** gives the chosen territory land of its neighbours, chosen with its Bucket or
      Polygon; **Apply** in the pill moves the borders, **Cancel** drops the choice.
      Off until a territory is chosen.
    - **Join**, as in [Draw](draw.md): click an island or territory, then the territory it
      belongs to. They become one territory. The territory clicked second keeps its owner,
      units and settings; what the first has goes, asked before. Esc drops the first click.
    - **Names**, as in Draw: click a territory and type its name in the small field there.
      Enter takes it, Esc closes the field.
    - The zoom floats at the map's bottom right: **−**, the zoom in percent, **+**: zoom out
      and in; Ctrl+wheel does the same, a click on the percent goes to 100 %.
    - **Fit the map (Ctrl+0)**, beside them, shows the whole map. A drag on the grey ground
      beside the sheet moves the map.
    - **Map picture** menu: show or hide the picture, load another, redraw borders from a
      picture, make territories again, resize, save the picture or the relief as a file. See The
      map picture menu in [Menus](menus.md).
    - The legend under the map names the nations' colours; **+n nations** opens the rest. Under
      the Game view a hatched sea zone is one no unit may enter. **● n changed** counts the
      territories whose owner, value, units or kind differ from the last save, each marked with
      a dot. The territories Done has just made of a drawing are not marked: they count once
      you change something on them.

    **A chosen territory**

    - **← All territories** goes back to the list.
    - **Name**, typed and taken on Enter; a name in use is refused.
    - **Kind**: Land or Sea zone.
    - **Owner** the nation that owns it at the start, or No owner.
    - **PUs per turn** what the territory gives its owner each turn to buy units with.
    - **Capital of its owner** ticks the territory as the capital; a nation has one. **Victory
      city** below marks it for a victory condition.
    - **Units at the start**: each kind with its count, × removes it; **+ Add units** adds a
      kind, **Remove all** takes every unit away. 0 in a count removes that kind.

    **The rest of a territory**

    - **Rules**: **Impassable: no unit may enter**; **Units its factories place per turn**, as
      many as its PUs unless set here; **Original owner**, who gets it back when an ally frees
      it, if not its owner at the start.
    - **On the map: name, places, outline.** **Show its name on the map**, off where the picture
      has the name already. **Move places** switches the Places mode on for this territory.
    - **Split with a line…** draws a line across the territory and makes two of it; the new one
      is named in a dialog.
    - **Merge into this…** then click each territory that belongs to it, for example the islands
      of a group, or for land an island in a sea zone that is no territory of its own; **Merge
      into…** makes this territory part of another you choose.
    - **Find places again** finds the places inside the territory's border again, for example
      after its outline changed.
    - **More options**: **Original factory: its own, for repairs**; **Resources per turn**
      besides PUs, for example 2:Ore; **Taken by, goes to** pairs captor:receiver, so a
      territory taken by the first goes to the second; **Takes over its units when capturing**
      and **Takes its units by entering** list nations, as the game's whenCapturedByGoesTo,
      changeUnitOwners and captureUnitOnEnteringBy.
    - **Neighbours** lists the connected territories as buttons, each a click away; **→ Edit in
      Connections** opens the Connections tool on this territory.
    - **Remove territory** takes it out of the game, its outline and its places with it. Undo
      brings it back.

    **The list**

    - **Sort** orders the list by Name, Owner or PUs. See Sort in [Menus](menus.md).
    - **⋯ Many territories at once**: export and import names, export territory pictures, remove
      territories. See Many territories at once in [Menus](menus.md).
    - The count, and the search field below it: type a part of a name. Each row names the
      territory with its owner and PUs; a click chooses it.

    **Borders, step by step**

    - Choose a Borders tool. The relief is hidden so the lines show; lines take the width and
      colour most of the picture's lines have, or those chosen in the pill. **All** in the pill
      draws all land borders or all sea zone borders anew in them; coast lines and lines that
      part nothing stay.
    - Draw across the picture. A line joins existing borders where it ends near them. The Eraser
      takes a line away where you drag.
    - Choose Make territories. The territories enclosed by the new lines are found; the rest
      stay as they were. New territories are named by number; rename them in the list. The
      dialog before lets you leave out a change, which then stays as it was; changes your
      lines do not touch start left out.
    - Save. Only the tiles the lines touched are written, their first version kept in Backups.
