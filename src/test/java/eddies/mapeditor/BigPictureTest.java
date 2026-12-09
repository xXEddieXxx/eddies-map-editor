package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.DefaultButtonModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import eddies.mapeditor.MapProject.BorderLine;

/**
 * A picture too big to copy for every line is drawn into itself, each line a step that keeps only
 * the tiles it changed, and a save writes the tiles that differ from the saved ones.
 */
final class BigPictureTest {
  // from the top edge to the picture's border line at y 109, in the tile 1_0 only
  private static final BorderLine LINE =
      new BorderLine(List.of(new Point(300, 0), new Point(300, 109)), 3, Color.BLACK);

  @TempDir Path folder;

  private long usualLimit = -1;

  @AfterEach
  void usualLimitAgain() {
    if (usualLimit >= 0) {
      MapFiles.setUndoPictureLimit(usualLimit);
    }
  }

  /** A saved map of 400 x 300, opened again and its picture held from its tiles. */
  private MapProject givenMapWithPictureHeld() throws Exception {
    final MapProject made =
        MapProject.newMap("Island Wars", MapPictureTest.givenPicture(), List.of("Red"), folder)
            .project();
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
    project.holdPicture(project.getFiles().tilesPictureToDrawInto().orElseThrow());
    return project;
  }

  private void givenPicturesOverTheLimit() {
    // a lowered limit instead of a picture of 136 million pixels
    usualLimit = MapFiles.setUndoPictureLimit(1000);
  }

  private static List<String> backups(final MapProject project) throws Exception {
    final Path backups = MapFolder.backupFolderOf(project.getFolder().orElseThrow());
    if (!Files.isDirectory(backups.resolve("baseTiles"))) {
      return List.of();
    }
    try (Stream<Path> tiles = Files.list(backups.resolve("baseTiles"))) {
      return tiles
          .map(file -> file.getFileName().toString())
          .filter(name -> name.endsWith(".bak"))
          .sorted()
          .toList();
    }
  }

  private static int[] pixelsOf(final BufferedImage picture) {
    return picture.getRGB(
        0, 0, picture.getWidth(), picture.getHeight(), null, 0, picture.getWidth());
  }

  private static boolean isBlack(final BufferedImage picture, final int x, final int y) {
    return (picture.getRGB(x, y) & 0xFFFFFF) == 0;
  }

  @DisplayName("Land painted into a picture over the limit: in place, a step, the land saved")
  @Test
  void paintsLandInPlace() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final Path land = project.getFolder().orElseThrow().resolve(MapFiles.LAND_FILE);
    final int sea = picture.getRGB(300, 262);

    // when an island in the sea along the bottom
    final boolean painted =
        project.paintSurface(
            List.of(new Point(290, 262), new Point(310, 262)),
            30,
            MapPicture.Surface.LAND,
            new MapPicture.LineStyle(2, Color.BLACK));
    project.save();

    // then
    assertThat(painted).as("painted").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(picture.getRGB(300, 262)).as("land now").isEqualTo(MapCanvas.LAND.getRGB());
    assertThat(land).as("the land written with the picture's tiles").exists();

    // when
    project.undo();

    // then
    assertThat(picture.getRGB(300, 262)).as("undone: sea again").isEqualTo(sea);
    assertThat(project.getFiles().land()).as("and the land as before the stroke").isEmpty();
  }

  @DisplayName("A picture part laid into a picture over the limit: in place, its land set")
  @Test
  void pastesPictureInPlace() throws Exception {
    // given a red square of land to lay into the sea along the bottom
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final BufferedImage part = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = part.createGraphics();
    g.setColor(new Color(200, 60, 60));
    g.fillRect(0, 0, 20, 20);
    g.dispose();

    // when
    final boolean pasted =
        project.pastePicture(new MapFiles.TerritoryPicture(part, new Point(290, 252)));

    // then
    assertThat(pasted).as("laid in").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(picture.getRGB(300, 262)).as("its pixels").isEqualTo(part.getRGB(10, 10));
    assertThat(project.getFiles().land().orElseThrow().getRaster().getSample(300, 262, 0))
        .as("land there now")
        .isNotZero();
    assertThat(project.canUndo()).as("one step to undo").isTrue();
  }

  @DisplayName("Several border lines drawn into a picture over the limit: in place, at once")
  @Test
  void drawsBordersInPlace() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final BorderLine other =
        new BorderLine(List.of(new Point(100, 0), new Point(100, 109)), 3, Color.BLACK);

    // when
    final boolean drawn = project.drawBorders(List.of(LINE, other));

    // then
    assertThat(drawn).as("drawn").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(isBlack(picture, 300, 50)).as("the one line").isTrue();
    assertThat(isBlack(picture, 100, 50)).as("and the other").isTrue();
    assertThat(project.canUndo()).as("one step to undo").isTrue();
    assertThat(project.drawnStrokes()).as("both count as drawn").hasSize(2);
  }

  @DisplayName("An area filled on a picture over the limit: in place, refused without memory")
  @Test
  void fillsAreaInPlace() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final List<String> refused = new ArrayList<>();
    final List<Point> island = MapCanvas.rectangle(new Point(280, 250), new Point(320, 275));

    // when
    final boolean[] painted = new boolean[2];
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {}, new DefaultButtonModel());
          editor.refuse = refused::add;
          editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE);
          editor.freeMemory = () -> 0;
          editor.outlined(island);
          painted[0] = project.getFiles().land().isPresent();
          editor.freeMemory = () -> Long.MAX_VALUE;
          editor.outlined(island);
          painted[1] = project.getFiles().land().isPresent();
        });

    // then
    assertThat(painted[0]).as("no room: nothing filled").isFalse();
    assertThat(refused).as("and said why").singleElement().asString().contains("memory");
    assertThat(painted[1]).as("with room it fills").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(picture.getRGB(300, 262)).as("land now").isEqualTo(MapCanvas.LAND.getRGB());
    assertThat(project.canUndo()).as("one step to undo").isTrue();
  }

  @DisplayName("A bucket fill on a picture over the limit: in place, refused without memory")
  @Test
  void bucketFillsInPlace() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final List<String> refused = new ArrayList<>();
    final Point sea = new Point(300, 262);

    // when
    final boolean[] painted = new boolean[2];
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {}, new DefaultButtonModel());
          editor.refuse = refused::add;
          editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.BUCKET);
          editor.freeMemory = () -> 0;
          editor.filled(sea);
          painted[0] = project.getFiles().land().isPresent();
          editor.freeMemory = () -> Long.MAX_VALUE;
          editor.filled(sea);
          painted[1] = project.getFiles().land().isPresent();
        });

    // then
    assertThat(painted[0]).as("no room: nothing filled").isFalse();
    assertThat(refused).as("and said why").singleElement().asString().contains("memory");
    assertThat(painted[1]).as("with room it fills").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(picture.getRGB(20, 290))
        .as("the whole sea land now")
        .isEqualTo(MapCanvas.LAND.getRGB());
    assertThat(picture.getRGB(20, 150))
        .as("the land above as it was")
        .isNotEqualTo(MapCanvas.LAND.getRGB());
    assertThat(project.canUndo()).as("one step to undo").isTrue();
    assertThat(project.drawnRegion())
        .as("one region drawn, around the sea")
        .hasValueSatisfying(r -> assertThat(r.contains(sea)).as("the click in it").isTrue());
  }

  @DisplayName("A bucket fill without memory for the land's copy is refused before any copy")
  @Test
  void bucketRefusedBeforeCopy() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final List<String> refused = new ArrayList<>();

    // when land is filled on land, which only the flood would find out
    final boolean filled =
        project.fillSurface(
            new Point(100, 50),
            MapPicture.Surface.LAND,
            new MapPicture.LineStyle(2, Color.BLACK),
            0,
            refused::add);

    // then
    assertThat(filled).as("nothing filled").isFalse();
    assertThat(refused)
        .as("refused before the land was copied and flooded")
        .singleElement()
        .asString()
        .contains("memory");
  }

  @DisplayName("Terrain on a picture over the limit: without memory for a copy it is refused")
  @Test
  void terrainNeedsRoomOnBigPicture() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final List<String> refused = new ArrayList<>();
    final List<Point> stroke = List.of(new Point(100, 100), new Point(200, 100));

    // when
    final boolean[] painted = new boolean[2];
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {}, new DefaultButtonModel());
          editor.refuse = refused::add;
          editor.chooseTexture(Optional.of("Forest"));
          editor.freeMemory = () -> 0;
          editor.painted(stroke);
          painted[0] = project.getFiles().terrain().isPresent();
          editor.freeMemory = () -> Long.MAX_VALUE;
          editor.painted(stroke);
          painted[1] = project.getFiles().terrain().isPresent();
        });

    // then
    assertThat(painted[0]).as("no room: nothing painted").isFalse();
    assertThat(refused).as("and said why").singleElement().asString().contains("memory");
    assertThat(painted[1]).as("with room it paints").isTrue();
  }

  @DisplayName("Cells' borders into a picture over the limit change the picture itself, as drawn")
  @Test
  void drawsCellBordersInPlace() throws Exception {
    // given two points in the land above the sea along the bottom
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final PointCells.Borders borders =
        PointCells.borders(
            MapPicture.landOf(picture), List.of(new Point(100, 100), new Point(300, 100)), 1);

    // when
    final boolean drawn =
        project.drawCellBorders(borders, new MapPicture.LineStyle(2, Color.BLACK));

    // then
    assertThat(drawn).as("drawn").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(project.canUndo()).as("one step to undo").isTrue();
    assertThat(project.drawnRegion())
        .as("counted as drawn, for Make territories")
        .hasValueSatisfying(region -> assertThat(region.contains(200, 100)).isTrue());
  }

  @DisplayName("A line into a picture over the limit changes the picture itself, as a step")
  @Test
  void drawsInPlaceAsAStep() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final int before = picture.getRGB(300, 60);
    final int edits = project.pictureEdits();

    // when
    final boolean drawn = project.drawBorder(LINE);

    // then
    assertThat(drawn).as("the line is drawn").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("into the same picture")
        .isSameAs(picture);
    assertThat(isBlack(picture, 300, 60)).as("black now where the line is").isTrue();
    assertThat(project.canUndo()).as("a step to undo").isTrue();
    assertThat(project.hasUnsavedChanges()).as("and something to save").isTrue();
    assertThat(project.drawnRegion()).as("where Make territories looks").isPresent();
    assertThat(project.pictureEdits())
        .as("told to who keeps a copy of the picture")
        .isEqualTo(edits + 1);

    // when the line is erased again, in place too
    final boolean erased =
        project.eraseBorders(List.of(new Point(300, 30), new Point(300, 80)), 9);

    // then
    assertThat(erased).as("erased").isTrue();
    assertThat(picture.getRGB(300, 60)).as("the land's color again").isEqualTo(before);

    // when both are undone
    project.undo();
    final boolean lineAgain = isBlack(picture, 300, 60);
    project.undo();

    // then
    assertThat(lineAgain).as("the erasing undone: the line again").isTrue();
    assertThat(picture.getRGB(300, 60)).as("the line undone: as before").isEqualTo(before);
    assertThat(project.drawnRegion()).as("nothing drawn any more").isEmpty();
    assertThat(project.hasUnsavedChanges()).as("nothing to save").isFalse();
  }

  @DisplayName("Undo and redo of a line in a picture over the limit give back every pixel")
  @Test
  void undoAndRedoGiveBackThePixels() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final int[] before = pixelsOf(picture);
    // across the four tiles of the picture
    project.drawBorder(
        new BorderLine(List.of(new Point(200, 200), new Point(300, 290)), 5, Color.BLACK));
    final int[] drawn = pixelsOf(picture);

    // when
    project.undo();
    final int[] undone = pixelsOf(picture);
    project.redo();

    // then
    assertThat(drawn).as("the line changed the picture").isNotEqualTo(before);
    assertThat(undone).as("undo: every pixel as before").isEqualTo(before);
    assertThat(pixelsOf(picture)).as("redo: every pixel as drawn").isEqualTo(drawn);
    assertThat(project.getFiles().picture().orElseThrow())
        .as("all in the one picture held")
        .isSameAs(picture);
  }

  @DisplayName("Work in the background on the picture as it was is refused after a line")
  @Test
  void lineChangesTheMapForBackgroundWork() throws Exception {
    // given the files a background job, eg a resize or Make territories, started with
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final MapFiles from = project.getFiles();

    // when a line is drawn meanwhile
    project.drawBorder(LINE);

    // then
    assertThat(project.getFiles()).as("the map has other files now").isNotSameAs(from);
    assertThat(project.getFiles().picture()).as("with the same picture").isEqualTo(from.picture());
    assertThat(project.takeResized(from, from, 1))
        .as("so a result made from the picture before the line is not taken")
        .isFalse();
  }

  @DisplayName("An eraser stroke over no line leaves the files as they were")
  @Test
  void noChangeKeepsTheFiles() throws Exception {
    // given the files a background job started with
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final MapFiles from = project.getFiles();

    // when the eraser goes over the land's inside, where there is no line
    final boolean erased =
        project.eraseBorders(List.of(new Point(150, 40), new Point(160, 40)), 3);

    // then
    assertThat(erased).as("nothing erased").isFalse();
    assertThat(project.getFiles()).as("so the job's files are still the map's").isSameAs(from);
  }

  @DisplayName("Work in the background over an undo and a redo of a line is refused")
  @Test
  void undoAndRedoChangeTheMapForBackgroundWork() throws Exception {
    // given the files a background job started with, after a line, and what it made of them
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    project.drawBorder(LINE);
    final MapFiles from = project.getFiles();
    final BufferedImage picture = from.picture().orElseThrow();
    final MapFiles.Redrawn redrawn =
        from.withBordersFrom(picture, MapPicture.detect(picture, from.centers().values()));

    // when the line is undone and done again meanwhile, its pixels changed under the job
    project.undo();
    project.redo();

    // then
    assertThat(project.getFiles()).as("the map has other files now").isNotSameAs(from);
    assertThat(project.takeResized(from, from, 1)).as("a resize is not taken").isFalse();
    assertThat(project.takeRedrawn(from, redrawn, MapProject.RedrawChoices.none()))
        .as("nor territories made")
        .isEmpty();
  }

  @DisplayName("An undo after another picture was loaded shows the first picture as it was")
  @Test
  void undoBackToThePictureDrawnInto() throws Exception {
    // given a line into the picture, then another picture loaded
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    project.drawBorder(LINE);
    final BufferedImage other = MapPictureTest.givenPicture();
    project.loadPicture(other, MapPicture.detect(other));

    // when
    project.undo();
    final boolean withLine = isBlack(picture, 300, 60);
    project.undo();
    final boolean withoutLine = !isBlack(picture, 300, 60);
    project.redo();
    project.redo();

    // then
    assertThat(withLine).as("back at the line").isTrue();
    assertThat(withoutLine).as("and before it").isTrue();
    assertThat(project.getFiles().picture().orElseThrow()).as("the other picture").isSameAs(other);
    assertThat(project.drawnRegion()).as("has no line: nothing drawn there").isEmpty();
    assertThat(isBlack(other, 300, 60)).as("nor in its pixels").isFalse();
  }

  @DisplayName("Land found after a line in place is held only in the steps with that line")
  @Test
  void landHeldOnlyWithItsPixels() throws Exception {
    // given a line drawn into the picture, the step before without it
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    project.drawBorder(LINE);

    // when the land is found in the picture as it is now, eg by Draw in the background
    project.holdLand(picture, MapPicture.landOf(picture));
    final boolean heldNow = project.getFiles().land().isPresent();
    project.undo();

    // then
    assertThat(heldNow).as("held in the step it was found for").isTrue();
    assertThat(project.getFiles().land())
        .as("not in the step before, which has other pixels in the same picture")
        .isEmpty();
  }

  @DisplayName("Undo forgets the oldest lines in place once their tiles take more than allowed")
  @Test
  void undoCountsTiles() throws Exception {
    // given room for the first versions of two tiles, 256 x 256 and 144 x 256, not of a third
    givenPicturesOverTheLimit();
    final long usualBytes = MapProject.setUndoPictureBytes(420_000);
    try {
      final MapProject project = givenMapWithPictureHeld();

      // when a line into each of three tiles: 0_1, 256 x 44; 1_0; 0_0
      project.drawBorder(
          new BorderLine(List.of(new Point(100, 265), new Point(100, 290)), 3, Color.BLACK));
      project.drawBorder(LINE);
      project.drawBorder(
          new BorderLine(List.of(new Point(100, 20), new Point(100, 100)), 3, Color.BLACK));
      int undone = 0;
      while (project.canUndo()) {
        project.undo();
        undone++;
      }

      // then
      assertThat(undone)
          .as("the last two lines undo; the first one's tile was forgotten with its step")
          .isEqualTo(2);
      assertThat(isBlack(project.getFiles().picture().orElseThrow(), 100, 280))
          .as("so the first line stays")
          .isTrue();
    } finally {
      MapProject.setUndoPictureBytes(usualBytes);
    }
  }

  @DisplayName("A save writes only the tiles a line drawn in place touched, each with its .bak")
  @Test
  void savesOnlyTheTilesDrawnInto() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    project.drawBorder(LINE);

    // when
    project.save();

    // then
    assertThat(backups(project))
        .as("only the tile with the line was written")
        .containsExactly("1_0.png.bak");
    assertThat(project.hasUnsavedChanges()).as("all saved").isFalse();
    final BufferedImage tile =
        ImageIO.read(project.getFolder().orElseThrow().resolve("baseTiles/1_0.png").toFile());
    assertThat(isBlack(tile, 300 - 256, 60)).as("the tile has the line").isTrue();

    // when nothing was drawn since
    project.edit(game -> MapXml.withNotes(game, "A note"));
    project.save();

    // then
    assertThat(backups(project)).as("no tile is written again").containsExactly("1_0.png.bak");

    // when the line is undone after the save
    project.undo();
    project.undo();
    final List<Path> written = project.save();

    // then
    assertThat(written)
        .as("its tile written again, without the line")
        .anyMatch(file -> file.endsWith(Path.of("baseTiles", "1_0.png")));
    final BufferedImage undone =
        ImageIO.read(project.getFolder().orElseThrow().resolve("baseTiles/1_0.png").toFile());
    assertThat(isBlack(undone, 300 - 256, 60)).as("the tile has no line").isFalse();
  }

  @DisplayName("A map under the limit still undoes a line")
  @Test
  void smallPictureKeepsUndo() throws Exception {
    // given
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();

    // when
    project.drawBorder(LINE);
    final BufferedImage drawn = project.getFiles().picture().orElseThrow();
    project.undo();

    // then
    assertThat(project.drawsInPlace()).as("a picture of usual size").isFalse();
    assertThat(drawn).as("the line went into a copy, one step").isNotSameAs(picture);
    assertThat(isBlack(drawn, 300, 60)).as("with the line").isTrue();
    assertThat(project.getFiles().picture().orElseThrow())
        .as("undone: the picture before")
        .isSameAs(picture);
    assertThat(isBlack(picture, 300, 60)).as("which has no line").isFalse();
  }

  @DisplayName("A picture is held only while Java has room for it and the map on screen")
  @Test
  void holdsOnlyWithRoom() {
    // given the picture of 1941 Global Command Decision: 16816 x 8085
    final long pixels = 16816L * 8085;

    // when, then
    assertThat(MapFiles.memoryMissing(pixels, 4_000_000_000L)).as("4 GB free: it fits").isZero();
    assertThat(MapFiles.memoryMissing(pixels, 500_000_000L))
        .as("500 MB free: its 544 MB and what the map needs beside it are missing")
        .isBetween(250_000_000L, 350_000_000L);
  }

  @DisplayName("A picture is held whole as big as the memory has room for, at least 50 M pixels")
  @Test
  void heldPictureFollowsMemory() {
    // given 1941 Global Command Decision's 16816 x 8085 pixels
    final long pixels = 16816L * 8085;

    // when, then
    assertThat(MapFiles.mostHeldPixels(0)).as("no memory: as always held").isEqualTo(50_000_000L);
    assertThat(MapFiles.mostHeldPixels(1_000_000_000L))
        .as("1 GB free: the floor, not less")
        .isEqualTo(50_000_000L);
    assertThat(MapFiles.mostHeldPixels(4_000_000_000L))
        .as("4 GB free: 1941 GCD is held")
        .isGreaterThan(pixels);
    assertThat(MapFiles.mostHeldPixels(16_000_000_000L))
        .as("more memory, more pixels")
        .isGreaterThan(MapFiles.mostHeldPixels(4_000_000_000L));
  }

  @DisplayName("Looking for territories is refused, in plain words, when memory has no room")
  @Test
  void findsTerritoriesOnlyWithRoom() {
    // given a whole 16000 x 8000 sheet to look in
    final java.awt.Rectangle sheet = new java.awt.Rectangle(16000, 8000);

    // when, then
    assertThat(MapFiles.whyNoRoomToFind(sheet, 8_000_000_000L)).as("8 GB free: it fits").isEmpty();
    assertThat(MapFiles.whyNoRoomToFind(sheet, 2_000_000_000L))
        .as("2 GB free: says the size, the need and what Java has")
        .hasValueSatisfying(
            why ->
                assertThat(why)
                    .contains("16000 × 8000", "needs about 4.9 GB", "Java has 2.0 GB free"));
  }
}
