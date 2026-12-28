# Map look

[← Guide](README.md){ .back }

How the game draws your map: the size of the units, whether it scrolls around, what it shows on
the territories, and a relief picture over it. Everything here goes into map.properties.

The page is made of cards in three groups, side by side as many as the window has room for:
**What the game draws** (On the map, Units, Relief, Scrolling), **The map's own pictures** (PU
look, Markers and mouse pointer, Dice in battles, Territory names as pictures) and **Beside the
map** (Small map, Exported map picture).

??? task "Make the units smaller or bigger"

    ![The Units section: Size, the line about a bigger map with Resize map…, and Stack up to](img/map-look.png#only-light){ .shot }
    ![The Units section: Size, the line about a bigger map with Resize map…, and Stack up to](img/map-look-dark.png#only-dark){ .shot }

    1. Go to the section **Units**.
    2. Set **Size**: how big the game draws units, as a fraction of their pictures.
    3. Set **Stack up to**: how many units of a kind are drawn on top of each other.

    !!! tip
        Smaller units: more fit into a territory. Or give them a bigger map with **Resize map…**.

??? task "Create a relief"

    ![The Relief section: Create relief…, Load picture…, Show the relief and Blending](img/map-look-relief.png#only-light){ .shot }
    ![The Relief section: Create relief…, Load picture…, Show the relief and Blending](img/map-look-relief-dark.png#only-dark){ .shot }

    1. Press **Create relief…** in the section **Relief**.
    2. Choose the look: its **Strength**, **Waves along the coasts** and **Texture on the land**.
       For the textures painted in Territories: **Free band px** keeps them that far off every
       land border and coast, so the owner's color shows there (0 for none; a territory narrower
       than two bands gets no texture), and **Textures cover %** says how much they hide the
       owner's color (100 hides it; thin strokes hide little either way, the fills Rock, Ice and
       Sand cover). **Border line px** draws a line that wide on the borders of the land
       territories and along the coasts, in the color of the button beside it (0 for none).
       The picture above shows each choice.
       It starts as the relief was made last; Draw's **Relief** card in step 4 changes it later.
    3. Press **Create relief**. The relief is made from the outlines: coasts, waves and raised
       land. A sea zone inside a land territory, eg a lake, gets the picture's water: the game
       fills the land in its owner's color over it, and the relief brings the water back.
    4. Leave **Show the relief** ticked, so the game draws it.

    **Load picture…** takes a picture as big as the map as the relief instead.

    !!! tip
        Paint the textures first: "Textures for the relief are painted in Territories ›" opens
        Territories, where Paint → Textures paints them.

<a id="resize-map"></a>

??? task "Resize the map"

    ![The Resize map dialog: Now, the sizes 50 %, 75 %, 150 %, 200 %, the field, New size and Resize map](img/map-look-resize.png#only-light){ .shot }
    ![The Resize map dialog: Now, the sizes 50 %, 75 %, 150 %, 200 %, the field, New size and Resize map](img/map-look-resize-dark.png#only-dark){ .shot }

    1. Press **Resize map…** here, or choose it in the map picture menu.
    2. Choose **50 %, 75 %, 150 %** or **200 %**, or type a value from 25 to 400 % into the field.
    3. Read **New size**: the result in pixels.
    4. Press **Resize map**. Undo takes it back.

    The picture, the borders and every place are resized with it; units keep their size, so a
    bigger map gives them more room.

    How big is big enough? Under **Room for** say how many units a territory should hold
    (typically 9 to 16) and how big a unit is drawn. The line below answers, eg *71 of 80
    territories have room · 135 % gives 90 % of them room*; **Use 135 %** puts that size into
    the field. The rest are the small ones, a Gibraltar or a Malta, whose units overflow.

    !!! tip
        Resize in whole steps such as 200 %: a map enlarged by an odd factor such as 120 % looks
        softer than before.

??? task "Let the map scroll around"

    1. Go to the section **Scrolling**.
    2. Choose whether the map goes on at the other side: **Around left and right**, **Around top
       and bottom**, **Both** or **Neither**.

??? task "Tint a nation's units"

    1. Go to **A nation's units: tint, brightness** and pick the **Nation**.
    2. Tick **Tint the pictures** and choose the colour with **Change…**.
    3. Set **Brightness** from −100, dark, to 100, light.

    **Facing the other way** mirrors the nation's unit pictures.

??? task "Give the PUs a look of their own"

    The game draws a territory's PUs as a plain number, unless the map has a picture for the
    value.

    1. Save the map first if it is new: the pictures go into its folder.
    2. Go to the **PU look** card. It has a tile for each value your territories give: the
       map's picture, or a dashed square with a plus where the game draws its own number.
    3. Press **Make pictures…**, choose **Shape** (Coin, Box or Number alone), the colours and
       the **Size in pixels**, look at the preview and press **Make**: a picture for every
       value at once.
    4. Or click a value's tile and pick a picture you drew for that value.

    The map shows the new pictures at once. A picture that was there keeps its first version
    as a backup. Where a number sits is set in Territories under **Places ▾**.

??? task "Use your own dice, markers or name pictures"

    1. Under **The map's own pictures**, click the tile of what you want to change in
       **Markers and mouse pointer**, for example **Victory city**, say **Choose a picture…**
       and pick a picture file. A dashed tile with a plus has the game's own picture.
    2. **Dice in battles** has a line for **Thrown**, **A hit** and **Ignored** with a tile
       for each side; click one to choose its picture.
    3. For a territory's name drawn as a picture press **Choose for a territory…**, pick the
       territory, then the picture.

    The game draws a name's picture only where it draws the name. On a map with **Territory
    names** off, or with **Sea zone names** off for the sea zones' pictures, a line under the
    buttons says that they are not shown; **Draw names** or **Draw them** beside it turns the
    names on. A territory whose name is hidden (Territories, On the map) shows no picture
    either; a line of its own counts them and its tool tip names them.

    No picture at hand? The editor draws simple ones: **Make a simple one…** on a marker's
    tile (a star, a
    barred ring, a cross, an arrow, error and warning signs), **Make dice…** for every side as
    thrown, as a hit and ignored, **Make for all…** for every territory's name. Each asks for
    the colours and the size and shows what it will make.

    Where the map has no picture the game shows its own. Terrain effects, flags and units have
    their pictures in Terrain effects, Nations and Units.

??? task "Every control"

    **What the game draws: On the map, Units**

    - **On the map**: what the game draws on every territory. **Territory names**, **Sea zone
      names**, **PUs (resources)**, **Capital markers**, **Territory effect markers**, **Comment
      markers**. **Land without owner** is the colour of land that belongs to no nation. Under More: **Each nation's own convoy flags**, and **Names from their place's top
      left** for maps whose name places mark the top left corner instead of the middle.
    - **Units → Size**: how big the game draws units, as a fraction of their pictures, for example
      scale 0.875. Smaller units: more fit into a territory. "Or give them a bigger map" leads to
      Resize map.
    - **Resize map…** makes the whole map bigger or smaller, see **Resize map** below. The line
      beside it says the map's size now.
    - **Stack up to**: how many units of a kind are drawn on top of each other; 0 for one with a
      number.
    - **Picture size and count position**: **Picture width** and **height** of the unit pictures in
      pixels, 48 for the game's own; **Number left** and **Number down**, where the count is drawn
      from the picture's corner.
    - **A nation's units: tint, brightness**: pick the **Nation**; **Tint the pictures** in a colour
      chosen with **Change…**; **Brightness** from −100, dark, to 100, light; **Facing the other
      way** mirrors the pictures.

    **Relief, Scrolling, and the other two groups**

    - **Create relief…** makes a relief from the outlines: coasts, waves and raised land, in a look
      you choose: **Strength**, **Waves along the coasts**, **Texture on the land**, **Free band
      px** (a band at the land's borders kept free of textures), **Textures cover %** and
      **Border line px** with its color: a line up to 12 pixels wide, in any color, on the
      borders of the land territories and along the coasts; not between two sea zones. The
      lines in the map's picture stay dark, as the editor finds the territories by them. The
      relief is kept in `reliefTiles`, its look in map.properties as `relief.made`, which the
      game does not read.
    - **Load picture…** takes a picture as big as the map as the relief; saving cuts it into
      reliefTiles. "Textures for the relief are painted in Territories ›" opens Territories, where
      Paint → Textures paints them.
    - **Show the relief** is what the game does unless told not to (map.hasRelief). To look at
      the map without its relief, untick **Relief** in the map's **View ▾** menu instead: that
      changes no file.
    - **Blending**: **Mode** and **Strength in %**, how the relief blends over the picture.
    - **Scrolling**: whether the map goes on at the other side, **Around left and right**, **Around
      top and bottom**, **Both** or **Neither**.
    - **PU look**: the pictures of the PU values, PUs/3.png for 3 PUs. A tile for each value
      the territories give, a click chooses a picture; **Make pictures…** draws them all: **Shape**,
      **Its colour**, **The number's colour**, **Size in pixels**.
    - **Markers and mouse pointer**: pictures a map can bring in place of the game's own, each
      a tile whose click asks **Choose a picture…** or **Make a simple one…**: victory city, blockade zone, units that cannot withdraw, mouse pointer,
      error and warning signs (the map's misc folder). The map's own pointer is misc/cursor.gif;
      **Pointer: point left** and **Pointer: point down** are the point of it that clicks.
      The maker asks for **Colour** and **Size in pixels**.
    - **Dice in battles**: each side thrown, as a hit and ignored (dice). **Make dice…** draws
      them all: the colours **Thrown**, **A hit**, **Ignored** and the **Size in pixels** (the
      game's own are 32).
    - **Territory names as pictures**: **Choose for a territory…** (territoryNames); **Make for
      all…** draws every name in a **Colour** and **Size in pixels**. Where the game draws no
      names, so none of the pictures: **Draw names** (Territory names), **Draw them** (Sea zone
      names); a line for the pictures on hidden names.
    - **Small map**: the map in the corner of the game. **Territory colors in %**, **Unit dots**
      size in pixels, the **Frame** colour and the colour **Inside the frame** with **cover in %**.
    - **Update the small map** makes the small map's picture anew from the map's picture with its
      relief, written at once; the game fills the land in the owners' colours over it.
    - **Exported map picture**: what a player's File → Export map picture writes: **With a title**,
      **Title left**, **Title down**, **Title size** and **Title color**.

    **Resize map**

    From Map look or the map picture menu.

    - **Now** shows the size.
    - **50 %, 75 %, 150 %, 200 %** are the usual sizes; **or** a value from 25 to 400 % typed in the
      field. **New size** says the result in pixels. A size that cannot be done says why and keeps
      Resize map off.
    - **Room for** [12] **units of** [48] × [48] **px**, on a map with territories: how many
      units a territory should hold, and the size a unit is drawn at; it starts at the map's
      units.width and height times units.scale, 48 × 48 without. The line below says how many
      territories, sea zones too, have that room now, and the smallest size, in steps of 5 %,
      at which 90 % of them have it; **Use … %** puts it into the field. It is counted in the
      background and says *Counting the room…* meanwhile. A territory has room when Places ›
      **Lay out unit places** would find that many places wholly inside it. The **?** names the
      territories without room, the first 20. It is a suggestion: the size stays yours, and a
      size that cannot be done is refused as any other.
    - **Draw units at their pictures' size** appears for a map whose units.scale is not 1: ticked,
      the resize sets units.scale to 1 and the suggested size keeps the units as big on the map as
      they are now.
    - **Resize map** does it. The picture, the borders and every place are resized with it; units
      keep their size, so a bigger map gives them more room. Undo takes it back.

    What happens:

    - A saved map is resized tile by tile from its tiles on disk, never holding the whole picture,
      so any size works. A progress bar in the pill over the map and a spinner beside the button show it
      working; a big map takes a few minutes. The new tiles show at once; a save moves them into the
      map's folder and keeps the old ones aside, so an undo after the save still has them.
    - A picture not saved yet is held whole, as big as the memory has room for (at least 50
      million pixels): save first for a bigger size.
    - A picture with lines drawn that are not saved yet asks for a save first, so the tiles have the
      lines.
    - A map enlarged by an odd factor such as 120 % looks softer than before: a painted relief
      cannot be enlarged sharply by resampling. For the sharpest result enlarge the picture in an
      image editor and load it with Load another picture, or resize in whole steps.
    - The message after the save ends with the map's new size.
