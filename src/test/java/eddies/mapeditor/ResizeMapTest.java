package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import eddies.mapeditor.MapFiles.Marker;

final class ResizeMapTest {
  private static final String LAND = "Territory 1";

  @TempDir Path folder;

  /** A saved map of the 400x300 picture, opened again, so its picture is only in tiles. */
  private MapProject givenSavedMap() throws Exception {
    final MapProject made =
        MapProject.newMap(
                "Island Wars", MapPictureTest.givenPicture(), List.of("Red"), folder.resolve("maps"))
            .project();
    return MapProject.open(made.getXmlFile().orElseThrow());
  }

  /** The map with a place of every kind at 100,60, the picture held as Resize map holds it. */
  private MapProject givenMapWithPlaces() throws Exception {
    final MapProject project = givenSavedMap();
    project.holdPicture(project.getFiles().tilesPicture().orElseThrow());
    project.setCenter(LAND, new Point(100, 60));
    project.setUnitPlaces(LAND, List.of(new Point(100, 60)));
    project.setMarkerPlace(Marker.VALUE, LAND, 0, new Point(100, 60));
    project.setMarkerPlace(Marker.CAPITAL, LAND, 0, new Point(100, 60));
    project.setDecorations("ship.png", List.of(new Point(100, 60)));
    project.setTextureOffset("Forest", new Point(100, 60));
    project.setMapProperty("screenshot.title.x", "100");
    project.setMapProperty("screenshot.title.font.size", "20");
    return project;
  }

  private static void whenResized(final MapProject project, final double factor) {
    final MapFiles from = project.getFiles();
    assertThat(project.takeResized(from, from.resized(factor), factor))
        .as("taken, as the map did not change meanwhile")
        .isTrue();
  }

  @DisplayName("A map resized to 200 % has every outline, center, place and offset twice as far")
  @Test
  void scalesEveryCoordinate() throws Exception {
    // given
    final MapProject project = givenMapWithPlaces();
    final Rectangle outline = project.getFiles().polygons().get(LAND).getFirst().getBounds();

    // when
    whenResized(project, 2);

    // then
    final MapFiles files = project.getFiles();
    assertThat(files.size()).as("the map's size").isEqualTo(new java.awt.Dimension(800, 600));
    assertThat(files.properties().getProperty("map.width")).as("map.width").isEqualTo("800");
    assertThat(files.properties().getProperty("map.height")).as("map.height").isEqualTo("600");
    assertThat(files.picture().orElseThrow().getWidth()).as("the picture's width").isEqualTo(800);
    assertThat(files.polygons().get(LAND).getFirst().getBounds())
        .as("the outline, twice as big from the map's corner")
        .isEqualTo(
            new Rectangle(outline.x * 2, outline.y * 2, outline.width * 2, outline.height * 2));
    assertThat(files.centers().get(LAND)).as("the center").isEqualTo(new Point(200, 120));
    assertThat(files.unitPlaces(LAND))
        .as("a 48 px unit keeps its size: its middle, at 124,84, is twice as far")
        .containsExactly(new Point(224, 144));
    assertThat(files.places().markers(Marker.VALUE).get(LAND))
        .as("the value, drawn at its place")
        .containsExactly(new Point(200, 120));
    assertThat(files.places().markers(Marker.CAPITAL).get(LAND))
        .as("the 100 px flag's middle, at 150,110, is twice as far")
        .containsExactly(new Point(250, 170));
    assertThat(files.places().decorations().get("ship.png"))
        .as("the decoration")
        .containsExactly(new Point(200, 120));
    assertThat(files.textureOffset("Forest")).as("the texture's offset").isEqualTo(new Point(200, 120));
    assertThat(files.properties().getProperty("screenshot.title.x"))
        .as("the exported picture's title")
        .isEqualTo("200");
    assertThat(files.properties().getProperty("screenshot.title.font.size"))
        .as("and its letters")
        .isEqualTo("40");
    assertThat(files.properties().getProperty("units.scale"))
        .as("the units keep their size")
        .isNull();
  }

  @DisplayName("A resize is one step: one undo brings the map back as it was")
  @Test
  void isOneStep() throws Exception {
    // given
    final MapProject project = givenMapWithPlaces();
    final MapFiles before = project.getFiles();

    // when
    whenResized(project, 1.5);
    project.undo();

    // then
    assertThat(project.getFiles()).as("the files as before the resize").isSameAs(before);
  }

  @DisplayName("A map that changed while it was resized stays as it is")
  @Test
  void refusesWhenChangedMeanwhile() throws Exception {
    // given
    final MapProject project = givenMapWithPlaces();
    final MapFiles from = project.getFiles();
    final MapFiles resized = from.resized(2);

    // when
    project.setCenter(LAND, new Point(90, 50));

    // then
    assertThat(project.takeResized(from, resized, 2)).as("not taken").isFalse();
    assertThat(project.getFiles().size().width).as("the map's width").isEqualTo(400);
  }

  @DisplayName("A flat picture made bigger keeps its colors; made smaller, its lines stay closed")
  @Test
  void keepsLinesOfThePicture() throws Exception {
    // given
    final MapProject project = givenMapWithPlaces();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();

    // when
    final BufferedImage bigger = project.getFiles().resized(1.5).picture().orElseThrow();
    final BufferedImage smaller = project.getFiles().resized(0.5).picture().orElseThrow();

    // then
    assertThat(colors(bigger))
        .as("no color between two others: each pixel is one of the picture's")
        .isSubsetOf(colors(picture));
    assertThat(Stream.iterate(0, x -> x + 1).limit(300))
        .as("the 3 px line across the picture at y 110 is still dark all along at y 165")
        .allMatch(x -> new Color(bigger.getRGB(x, 165)).getRed() < 120);
    assertThat(Stream.iterate(0, x -> x + 1).limit(200))
        .as("the 3 px line across the picture at y 110 is still dark all along at y 55")
        .allMatch(x -> new Color(smaller.getRGB(x, 55)).getRed() < 120);
  }

  @DisplayName("A flat picture of another map made smaller keeps its thin light grey line")
  @Test
  void keepsThinGreyLineOfAnotherMap() throws Exception {
    // given a flat picture with a 1 px light grey line on an even row, no Draw land
    final BufferedImage picture = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(MapCanvas.LAND);
    g.fillRect(0, 0, 300, 200);
    g.setColor(new Color(0xA0A0A0));
    g.drawLine(0, 100, 299, 100);
    g.dispose();
    final MapProject project =
        MapProject.newMap("Grey Lines", picture, List.of("Red"), folder).project();

    // when
    final BufferedImage smaller = project.getFiles().resized(0.5).picture().orElseThrow();

    // then
    assertThat(project.getFiles().land()).as("given: not drawn in Draw").isEmpty();
    assertThat(Stream.iterate(0, x -> x + 1).limit(150))
        .as("the line still shows all along at y 50, smoothed into the land")
        .allMatch(x -> new Color(smaller.getRGB(x, 50)).getRed() < MapCanvas.LAND.getRed() - 20);
  }

  private static java.util.Set<Integer> colors(final BufferedImage image) {
    final java.util.Set<Integer> colors = new java.util.HashSet<>();
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        colors.add(image.getRGB(x, y) | 0xFF000000);
      }
    }
    return colors;
  }

  @DisplayName("A save after a resize writes tiles, outlines, places and size; TripleA loads it")
  @Test
  void savesResizedMap() throws Exception {
    // given
    final MapProject project = givenMapWithPlaces();
    final Path map = project.getFolder().orElseThrow();
    final byte[] firstTile = Files.readAllBytes(map.resolve("baseTiles/0_0.png"));
    final byte[] smallMap = Files.readAllBytes(map.resolve("smallMap.png"));
    final byte[] preview = Files.readAllBytes(map.resolve("preview.png"));

    // when
    whenResized(project, 2);
    project.save();

    // then
    assertThat(map.resolve("baseTiles/3_2.png")).as("800x600 needs 4 by 3 tiles").exists();
    assertThat(MapFolder.backupOf(map.resolve("baseTiles/0_0.png")))
        .as("the first tile as it was before the resize")
        .hasBinaryContent(firstTile);
    assertThat(map.resolve("smallMap.png"))
        .as("the small map, maybe made with the relief, stays as it is")
        .hasBinaryContent(smallMap);
    assertThat(map.resolve("preview.png")).as("so does the preview").hasBinaryContent(preview);
    final Properties saved = new Properties();
    saved.load(Files.newBufferedReader(map.resolve("map.properties")));
    assertThat(saved.getProperty("map.width")).as("map.width in the file").isEqualTo("800");
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());
    assertThat(opened.getFiles().centers().get(LAND))
        .as("centers.txt")
        .isEqualTo(new Point(200, 120));
    assertThat(opened.getFiles().unitPlaces(LAND))
        .as("place.txt")
        .containsExactly(new Point(224, 144));
    assertThat(opened.getFiles().places().decorations().get("ship.png"))
        .as("decorations.txt")
        .containsExactly(new Point(200, 120));
    assertThat(opened.getFiles().tilesPicture().orElseThrow().getWidth())
        .as("the picture put together from the tiles")
        .isEqualTo(800);
    assertThat(MapChecks.findError(project.getXmlFile().orElseThrow()))
        .as("the game still loads in TripleA")
        .isEmpty();
  }

  @DisplayName("Made smaller and saved, the tiles beyond the map go, kept as .bak; undo and save"
      + " bring the picture back")
  @Test
  void savesSmallerAndBack() throws Exception {
    // given: 400x300 takes 2 by 2 tiles
    final MapProject project = givenMapWithPlaces();
    final Path tiles = project.getFolder().orElseThrow().resolve("baseTiles");

    // when
    whenResized(project, 0.5);
    project.save();

    // then
    assertThat(tiles.resolve("1_1.png")).as("no tile beyond 200x150").doesNotExist();
    assertThat(MapFolder.backupOf(tiles.resolve("1_1.png"))).as("its first version").exists();

    // when
    project.undo();
    project.save();

    // then
    assertThat(ImageIO.read(tiles.resolve("1_1.png").toFile()))
        .as("the tile is back with the old picture")
        .isNotNull();
    assertThat(MapProject.open(project.getXmlFile().orElseThrow()).getFiles().size().width)
        .as("the saved map's width")
        .isEqualTo(400);
  }

  @DisplayName("Resized from its tiles: shown from new tiles, undone for free; saved, the tiles move"
      + " into the map, the old ones aside, so undo and save bring them back")
  @Test
  void resizesFromTiles() throws Exception {
    // given: a saved map, its picture not held
    final MapProject project = givenSavedMap();
    final Path map = project.getFolder().orElseThrow();
    final byte[] firstTile = Files.readAllBytes(map.resolve("baseTiles/0_0.png"));
    final MapFiles from = project.getFiles();
    assertThat(from.picture()).as("nothing held").isEmpty();

    // when: 200 %, in tiles
    final Path staging = project.newStagingFolder();
    final MapFiles resized = from.withPicturesDropped().resizedInTiles(2, staging, all -> {});
    assertThat(project.takeResized(from, resized, 2)).isTrue();

    // then
    assertThat(project.getFiles().tile(3, 2))
        .as("800x600 in 4 by 3 tiles, read from the resize's folder")
        .hasValueSatisfying(tile -> assertThat(tile).startsWith(staging));
    assertThat(project.getFiles().tilesPicture().orElseThrow().getWidth())
        .as("the picture put together from the new tiles")
        .isEqualTo(800);
    assertThat(map.resolve("baseTiles/3_2.png")).as("nothing written to the map yet").doesNotExist();

    // when: undone, then done again and saved
    project.undo();
    assertThat(project.getFiles().tile(3, 2)).as("undone: the map's own tiles").isEmpty();
    project.redo();
    final List<Path> written = project.save();

    // then
    assertThat(written).as("the save lists the tiles").contains(map.resolve("baseTiles/3_2.png"));
    assertThat(map.resolve("baseTiles/3_2.png")).exists();
    assertThat(MapFolder.backupOf(map.resolve("baseTiles/0_0.png")))
        .as("the first tile as it was before the resize")
        .hasBinaryContent(firstTile);
    assertThat(staging.resolve("baseTiles")).as("the resize's folder is taken").doesNotExist();
    assertThat(project.getFiles().tile(3, 2))
        .as("read from the map now")
        .hasValueSatisfying(tile -> assertThat(tile).startsWith(map));
    assertThat(MapProject.open(project.getXmlFile().orElseThrow()).getFiles().size().width)
        .isEqualTo(800);

    // when: undone after the save, and saved again
    project.undo();
    assertThat(project.getFiles().tilesPicture().orElseThrow().getWidth())
        .as("the old tiles, moved aside by the save, are shown")
        .isEqualTo(400);
    project.save();

    // then
    assertThat(map.resolve("baseTiles/3_2.png")).as("the tile beyond 400x300 is gone").doesNotExist();
    assertThat(map.resolve("baseTiles/0_0.png")).as("the first tile is back").hasBinaryContent(firstTile);
    assertThat(MapProject.open(project.getXmlFile().orElseThrow()).getFiles().size().width)
        .isEqualTo(400);
    project.close();
    assertThat(staging).as("closed, the folders go").doesNotExist();
  }

  @DisplayName("A relief held from its tiles is resized and saved with the map")
  @Test
  void resizesRelief() throws Exception {
    // given
    final MapProject made = givenSavedMap();
    final BufferedImage relief = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = relief.createGraphics();
    g.setColor(new Color(0, 0, 0, 80));
    g.fillRect(0, 0, 200, 300);
    g.dispose();
    made.setRelief(relief);
    made.save();
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
    project.holdPicture(project.getFiles().tilesPicture().orElseThrow());

    // when
    project.holdRelief(project.getFiles().reliefTilesPicture().orElseThrow());

    // then
    assertThat(project.hasUnsavedChanges()).as("holding the relief changes nothing").isFalse();

    // when
    whenResized(project, 2);
    project.save();

    // then
    final BufferedImage saved =
        MapProject.open(project.getXmlFile().orElseThrow())
            .getFiles()
            .reliefTilesPicture()
            .orElseThrow();
    assertThat(saved.getRGB(300, 300) >>> 24).as("the shaded left half reaches to x 400").isEqualTo(80);
    assertThat(saved.getRGB(500, 300) >>> 24).as("the right half stays see-through").isZero();
  }

  @DisplayName("Too big, too small or with a place file that does not read, a resize is refused")
  @Test
  void refusesWhatCannotBeDone() throws Exception {
    // given
    final MapProject project = givenSavedMap();
    final MapFiles files = project.getFiles();
    final Path places = project.getFolder().orElseThrow().resolve("place.txt");
    Files.writeString(places, Files.readString(places) + "\r\n" + LAND + " (1,2)\r\n");
    final MapFiles unread = MapProject.open(project.getXmlFile().orElseThrow()).getFiles();

    // then
    assertThat(files.whyNotResized(1.5)).as("150 % is fine").isEmpty();
    assertThat(files.whyNotResized(40))
        .as("16000x12000 is more than is held, but the map's tiles are resized tile by tile")
        .isEmpty();
    assertThat(MapFiles.none().withPicture(MapPictureTest.givenPicture()).whyNotResized(40, 0))
        .as("a picture held with no tiles to resize from is capped")
        .hasValueSatisfying(why -> assertThat(why).startsWith("Too big"));
    assertThat(files.whyNotResized(0.25))
        .as("100x75 leaves no room")
        .hasValueSatisfying(why -> assertThat(why).startsWith("Too small"));
    assertThat(unread.whyNotResized(1.5))
        .as("place.txt names a territory twice, so it does not read")
        .hasValueSatisfying(why -> assertThat(why).startsWith("place.txt does not read"));
  }

  @DisplayName("The dialog says the new size and turns its verb off for a size refused")
  @Test
  void dialogSaysTheSize() throws Exception {
    // given
    final ResizeDialog dialog = new ResizeDialog(givenSavedMap().getFiles());

    // then
    assertThat(dialog.resultText()).as("150 % to start with").isEqualTo("New size: 600 × 450 pixels");
    assertThat(dialog.isValid()).as("150 % can be done").isTrue();

    // when
    dialog.setPercent(25);

    // then
    assertThat(dialog.resultText()).as("100x75 is refused").startsWith("Too small");
    assertThat(dialog.isValid()).as("the verb is off").isFalse();

    // when
    dialog.setPercent(100);

    // then
    assertThat(dialog.isValid()).as("the size it has is no resize").isFalse();
    assertThat(dialog.usualEnabled())
        .as("50 % of 400x300 leaves a side under 200 pixels, so its button is off; the rest on")
        .containsExactly(false, true, true, true);
    assertThat(dialog.fullSizeText()).as("units are drawn at their size: nothing to offer").isEmpty();
  }

  @DisplayName("The dialog offers the size at which units drawn at their pictures' size fit as now")
  @Test
  void dialogOffersFullSizeUnits() throws Exception {
    // given: units at 0.875, so 1 / 0.875 = 114.3 %, rounded up to the spinner's 5
    final MapProject project = givenMapWithPlaces();
    project.setMapProperty("units.scale", "0.875");
    final ResizeDialog dialog = new ResizeDialog(project.getFiles());

    // then
    assertThat(dialog.percentForFullSizeUnits()).as("115 %").contains(115);
    assertThat(dialog.fullSizeText()).as("said in the check box").contains("115 %", "0.875");
    assertThat(dialog.request().unitsFullSize()).as("not checked to start with").isFalse();

    // when
    dialog.setFullSize(true);

    // then
    assertThat(dialog.factor()).as("the check sets the size").isEqualTo(1.15);
    assertThat(dialog.request()).isEqualTo(new ResizeDialog.Request(1.15, true));
    assertThat(dialog.isValid()).isTrue();

    // when: as the window does it
    final MapFiles resized =
        project.getFiles().resized(1.15).withProperty("units.scale", "");

    // then
    assertThat(resized.unitScale()).as("units at their pictures' size").isEqualTo(1);
    assertThat(resized.size().width).isEqualTo(460);
  }

  @DisplayName("A map too big to hold is resized from its tiles: every size can be done; a picture"
      + " held with no tiles can only be made smaller")
  @Test
  void dialogGrowsAMapTooBigToHoldFromItsTiles() throws Exception {
    // given: a map of 10000 x 6000 by its properties, 60 million pixels: 50 million is held
    final MapProject project = givenSavedMap();
    project.setMapProperty("map.width", "10000");
    project.setMapProperty("map.height", "6000");
    final ResizeDialog dialog = new ResizeDialog(project.getFiles());
    // a picture held with no folder: 400 x 300, at 40 times 16000 x 12000
    final MapFiles held = MapFiles.none().withPicture(MapPictureTest.givenPicture());

    // then
    assertThat(project.getFiles().whyNotResized(1.5)).as("from its tiles").isEmpty();
    assertThat(dialog.usualEnabled()).as("every usual size").containsExactly(true, true, true, true);
    assertThat(held.whyNotResized(40, 0))
        .hasValueSatisfying(
            why -> assertThat(why).startsWith("Too big").contains("Saved, the map is resized"));
    assertThat(ResizeDialog.TEXT).as("the limits are said").contains("tile by tile", "25 % to 400 %");
  }

  @DisplayName("A resize over 50 million pixels goes tile by tile when the tiles allow, else held")
  @Test
  void routesBigResizesToTiles() throws Exception {
    // given a saved map of 10000 x 6000 by its properties, and a picture held with no tiles
    final MapProject project = givenSavedMap();
    project.setMapProperty("map.width", "10000");
    project.setMapProperty("map.height", "6000");
    final MapFiles held = MapFiles.none().withPicture(MapPictureTest.givenPicture());

    // when, then
    assertThat(project.getFiles().resizesTileByTile(1.5)).as("90 M pixels from tiles").isTrue();
    assertThat(project.getFiles().resizesTileByTile(0.5))
        .as("15 M pixels: held whole, as small maps are")
        .isFalse();
    assertThat(held.resizesTileByTile(40)).as("no tiles to read: held whole").isFalse();
  }

  @DisplayName("Home notes units too big for most land territories, and not once they fit")
  @Test
  void notesBigUnits() throws Exception {
    // given: four land territories of about 200x110
    final MapProject project = givenSavedMap();
    final HomeEditor home =
        new HomeEditor(project, t -> {}, t -> {}, s -> {}, () -> {}, () -> {}, () -> {});

    // then
    assertThat(home.notes()).as("48 px units fit").noneMatch(n -> n.text().startsWith("Units are big"));

    // when: units of 240 px fit into none
    project.setMapProperty("units.scale", "5");

    // then
    assertThat(home.notes())
        .as("the note, fixed in Map look")
        .anyMatch(n -> n.text().startsWith("Units are big") && n.tool().equals(java.util.Optional.of("Map look")));

    // when
    project.setMapProperty("units.scale", "0.5");

    // then
    assertThat(home.notes()).as("24 px units fit").noneMatch(n -> n.text().startsWith("Units are big"));
  }
}
