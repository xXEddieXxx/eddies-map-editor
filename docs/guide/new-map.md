# New map

[← Guide](README.md){ .back }

The wizard makes a map from a picture in three steps and saves it in TripleA's maps folder,
where TripleA finds it. Open it with File → New map… (Ctrl+N), or New map on the start page.
**Draw a map…** on the start page is the same wizard for a map you draw: it starts from a blank
sheet, a grid of territories or a picture, in two steps, Name and Start.

??? task "Make a map from a picture"

    ![New map, step 2: a picture chosen, its territories outlined, and what was found](img/new-map.png#only-light){ .shot }
    ![New map, step 2: a picture chosen, its territories outlined, and what was found](img/new-map-dark.png#only-dark){ .shot }

    1. Type the name under **What is your map called?** and press **Next**.
    2. Press **Choose picture…** and choose a PNG, JPEG or GIF. Wait until the status line
       says what was found, then press **Next**.
    3. Type the **Nations**, one per line.
    4. Press **Create map**. The map opens on [Home](home.md).

    !!! tip
        If the count of territories is wrong, the picture's borders are not closed or not dark
        enough: fix the picture and choose it again.

??? task "Make a map without a picture"

    1. Type the name and press **Next**.
    2. Press **Skip** on the picture step.
    3. Type the nations and press **Create map**.
    4. Draw the borders later with the Borders tools in [Territories](territories.md).

??? task "Draw a map: a blank sheet, a base map, a grid or a picture"

    1. On the start page, press **Draw a map…**. Type the name and press **Next**.
    2. Under **How do you want to start?** choose one:
        - **Blank sheet**: all sea. Type its **Width** and **Height** in pixels (200 to 40,000
          a side; how big in all depends on your computer's memory, see below).
        - **Base map**: real countries to change as you like. Under **Borders** keep *Today's
          countries* (built in), or choose *States and provinces* or *A year in history* and a
          **Year** (eg 1914 or 323 BC; approximate borders, from historical-basemaps): these are
          loaded from the net when you choose them and kept, as for Draw's *A base map…*. While
          one loads the line says so, and beside **Create map**, which waits (its tool tip says
          why too); without a connection it says "Not loaded: …" with **Try again**. Or choose
          **A file…**, a GeoJSON or an SVG of your own, eg a map of historic counties from
          Wikimedia Commons: **Names from** says what in the file names its regions (try
          *title* when the names look wrong), and an SVG is fitted into the sheet whole, so
          the areas are off (more in Draw's *A base map…*). Click an
          area (World, Europe, Asia, …); the preview shows the whole sheet with the area's
          countries fitted as Create fits them, and **Width** and **Height** are suggested for
          them: about 200 × 200 pixels a country, room for 3 × 3 units, in the area's shape
          (the line below the fields says so). Change them as you like: with the lock beside
          them closed, as it starts, a side you type sets the other to keep the area's shape,
          rounded to 50 pixels; open it to set both apart (when the sheet's shape is far from
          the area's, the line says where the sea fills the rest). The line below counts the countries (or regions): each comes with its land,
          its borders as lines and its name (further pieces, eg islands, with a number, *Italy 2*,
          each a territory of its own until you **Join** it to its country in Draw; a country too
          small for a territory of its own goes to its neighbour); change them in Draw, and Done
          makes them territories. The seas of the area come with their names, as with Draw's
          *A base map…*, so Done names a sea zone after its sea. When the map opens, Draw starts
          at step 1, *Land and sea*, and brings them in the background.
        - **Grid**: land cut into cells on a sheet of that size; choosing it makes the cells
          200 pixels wide and suggests a sheet for as many as before. Choose squares, hexagons in
          straight rows or columns, or offset squares like bricks, and how big the cells are: by
          their width or by how many columns go across. The line below counts the territories
          that gives (2 to 10,000). The cells' borders are drawn into the picture as lines, as
          Draw's **Grid** draws them, and each cell gets its name by row and column, A1, A2,
          B1 (a sliver the sheet's edge cuts off gets none); **Done** makes them territories.
        - **Picture with lines**: a map picture you have, its territories closed in by lines, as
          in New map.
    3. Press **Create map**. There is no nations step: once the territories are made, add who
       plays in [Nations](nations.md).
    4. The map opens in drawing mode in [Draw](draw.md): paint land and sea, part the land with
       border lines in step 2, then press **Done: make territories** in the header.
       Once the territories are taken, every tool shows and Draw is gone; change the territories
       later in Territories.

??? task "Save the map in another folder"

    ![New map, step 1: the name, Saved in and Change…](img/new-map-folder.png#only-light){ .shot }
    ![New map, step 1: the name, Saved in and Change…](img/new-map-folder-dark.png#only-dark){ .shot }

    1. On the first step, look at **Saved in**: it shows TripleA's maps folder.
    2. Press **Change…** and pick another folder.

    !!! tip
        TripleA lists the maps in the folder it is told, so a map elsewhere does not show there.

??? task "Go on after the wizard"

    1. The map opens on Home, which says what was found and what to do next.
    2. Follow Home's guide. It lists the steps to a playable map: give every nation its land,
       mark the capitals, place starting units, check the connections, then Check and Play.
    3. Click a step: it opens its tool with the step as the goal above the map.

??? task "Every control"

    **1 Name**

    - **What is your map called?** The name players see. It becomes the folder's name too, in
      small letters with underscores, and the game's name. Rename map changes the game's name
      later; the folder keeps its name.
    - **Saved in** shows TripleA's maps folder. **Change…** picks another folder; TripleA lists
      the maps in the folder it is told.
    - **Next** goes on once the name is typed; **Cancel** leaves without a map.

    **2 Picture**

    - **Choose the picture of your map** opens the system's file dialog for a PNG, JPEG or
      GIF. The editor reads it and looks for territories at once: areas of one colour between
      dark lines become territories, the blue ones sea zones. A big picture takes a moment; the
      status line and a bar say so, and Next waits for it.
    - A preview shows the territories found, each with its outline. If the count is wrong, the
      picture's borders are not closed or not dark enough: fix the picture and choose it again.
    - A map without a picture is possible too: skip this step and draw the borders later with
      the Borders tools in Territories.

    **2 Start** (Draw a map)

    - **Blank sheet**, **Base map**, **Grid** or **Picture with lines**; the line below says what
      each gives.
    - **Width** and **Height** of the sheet, 200 to 40,000 pixels; a size out of range says so
      below the field and Next waits. Any sheet up to 7000 × 7000 is fine; a bigger one needs
      about 40 bytes of memory a pixel, eg 5.4 GB for 16000 × 8000, so it can be drawn on and
      made into territories. When Java has less free, the line below Height says how much it
      needs and has, eg "Too big for the memory: needs about 5.4 GB, Java has 3.1 GB free" (a
      **Base map** needs more, about 57 bytes a pixel at any size, for its regions' borders:
      "Too big for the base map's borders: …"), and
      Next waits. A picture too big for the memory is refused the same way, before it is read. A
      sheet up to 7000 × 7000 that Done may lack the memory for gets a warning, and Next works.
    - For the grid, its pattern and **Cells this wide** or **This many columns**, with the count
      of rows, columns and territories below. Cells at the sheet's edge are cut to it.
    - For a picture, the same drop zone and **Choose picture…** as New map's picture step.

    **3 Nations**

    - **Nations** one per line. Each gets a colour, a flag and the unit pictures of a standard
      nation, tinted in its colour, so the map plays at once.
    - **Create map** writes the map: its folder with map.yml, the game, the outlines, the picture
      cut into tiles, flags and unit pictures. A bar shows it working; a map is written whole or
      not at all. Then the map opens on Home, which says what was found and what to do next.

    **After the wizard**

    - Home's guide lists the steps to a playable map: give every nation its land, mark the
      capitals, place starting units, check the connections, then Check and Play. Each step
      opens its tool with the step as the goal above the map.

??? tip "Give the editor more memory"

    The editor takes up to half of your computer's memory. For a bigger map, set the environment
    variable `JAVA_TOOL_OPTIONS` to `-Xmx` with the memory it may take, eg `-Xmx12g` for 12 GB,
    and start the editor again:

    - Windows: *Settings › System › About › Advanced system settings › Environment Variables*,
      a new user variable `JAVA_TOOL_OPTIONS` with the value `-Xmx12g`.
    - macOS: an app started from the Finder or the Dock does not see a terminal's `export`.
      Run `launchctl setenv JAVA_TOOL_OPTIONS -Xmx12g` in a terminal, then start the editor
      (again after each restart of the Mac), or start the program inside the app from that
      terminal: `export JAVA_TOOL_OPTIONS=-Xmx12g`, then
      `"/Applications/Eddies Map Editor.app/Contents/MacOS/Eddies Map Editor"`.
    - Linux: `export JAVA_TOOL_OPTIONS=-Xmx12g` before starting it from a terminal.

    Leave room for the system: not more than about three quarters of the computer's memory.
    Every Java program started then takes it too, eg TripleA.
