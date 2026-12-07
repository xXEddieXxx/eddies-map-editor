package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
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
 * A picture too big to copy for every line is drawn into itself: no undo for the picture, which
 * the tool says first, and a save writes the tiles the lines touched.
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

  private static boolean isBlack(final BufferedImage picture, final int x, final int y) {
    return (picture.getRGB(x, y) & 0xFFFFFF) == 0;
  }

  @DisplayName("Land painted into a picture over the limit: in place, the land saved with it")
  @Test
  void paintsLandInPlace() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final Path land = project.getFolder().orElseThrow().resolve(MapFiles.LAND_FILE);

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
    assertThat(project.canUndo()).as("no step to undo").isFalse();
    assertThat(land).as("the land written with the picture's tiles").exists();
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
          editor.askToDrawInPlace = text -> true;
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
    assertThat(project.canUndo()).as("no step to undo").isFalse();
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
          editor.askToDrawInPlace = text -> true;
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
    assertThat(project.canUndo()).as("no step to undo").isFalse();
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

  @DisplayName("Draw on a picture over the limit: Cancel at the question paints nothing")
  @Test
  void drawToolAsksBeforePaintingInPlace() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final int before = picture.getRGB(300, 262);
    final List<String> asked = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {}, new DefaultButtonModel());
          // Cancel
          editor.askToDrawInPlace =
              text -> {
                asked.add(text);
                return false;
              };
          editor.painted(List.of(new Point(290, 262), new Point(310, 262)));
        });

    // then
    assertThat(asked).as("asked first").hasSize(1);
    assertThat(picture.getRGB(300, 262)).as("Cancel: nothing painted").isEqualTo(before);
    assertThat(project.getFiles().land()).as("nor the land").isEmpty();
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
    assertThat(project.canUndo()).as("no step to undo").isFalse();
    assertThat(project.drawnRegion())
        .as("counted as drawn, for Make territories")
        .hasValueSatisfying(region -> assertThat(region.contains(200, 100)).isTrue());
  }

  @DisplayName("A line into a picture over the limit changes the picture itself: no undo step")
  @Test
  void drawsInPlaceWithoutUndo() throws Exception {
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
    assertThat(project.canUndo()).as("no step to undo").isFalse();
    assertThat(project.hasUnsavedChanges()).as("but something to save").isTrue();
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
    assertThat(project.canUndo()).as("still no step").isFalse();
  }

  @DisplayName("A line drawn in place is kept in every step holding the picture")
  @Test
  void inPlaceStrokeInEveryStep() throws Exception {
    // given: a step that holds the same picture
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    project.setNationColor("Red", Color.BLUE);

    // when
    project.drawBorder(LINE);
    final int now = project.drawnStrokes().size();
    project.undo();

    // then
    assertThat(now).as("the line").isEqualTo(1);
    assertThat(project.drawnStrokes())
        .as("also in the step before, which holds the same picture")
        .singleElement()
        .matches(stroke -> stroke.kind() == MapProject.Kind.DRAWN, "drawn");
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
    assertThat(project.canUndo()).as("and no step was made").isFalse();
  }

  @DisplayName("A line marks its region only in the steps that hold the picture drawn into")
  @Test
  void otherPicturesKeepTheirRegion() throws Exception {
    // given the map with another picture loaded, undone again: a redo holds the other one
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage other = MapPictureTest.givenPicture();
    project.loadPicture(other, MapPicture.detect(other));
    project.undo();

    // when a line is drawn into the first picture
    project.drawBorder(LINE);
    final boolean here = project.drawnRegion().isPresent();
    project.redo();

    // then
    assertThat(here).as("drawn in the picture it went into").isTrue();
    assertThat(project.getFiles().picture().orElseThrow()).as("the other picture").isSameAs(other);
    assertThat(project.drawnRegion()).as("has no line: nothing drawn there").isEmpty();
    assertThat(isBlack(other, 300, 60)).as("nor in its pixels").isFalse();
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

  @DisplayName("Before the first line without undo the tool asks, once, and Cancel draws nothing")
  @Test
  void asksBeforeTheFirstLine() throws Exception {
    // given
    givenPicturesOverTheLimit();
    final MapProject project = givenMapWithPictureHeld();
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final List<String> asked = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();
    final List<Point> line = List.of(new Point(300, 20), new Point(300, 100));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor =
              new TerritoriesEditor(
                  project, new MapView(project, () -> {}, () -> {}, () -> {}));
          // Cancel the first time, Draw anyway the second
          editor.askToDrawInPlace = text -> asked.add(text) && asked.size() > 1;
          editor.borderDrawn(line);
          seen.add(isBlack(picture, 300, 60));
          editor.borderDrawn(line);
          seen.add(isBlack(picture, 300, 60));
          editor.borderDrawn(List.of(new Point(100, 20), new Point(100, 100)));
          seen.add(isBlack(picture, 100, 60));
        });

    // then
    assertThat(seen)
        .as("Cancel: no line; Draw anyway: the line; then lines without asking")
        .containsExactly(false, true, true);
    assertThat(asked).as("asked until agreed, then no more").hasSize(2);
    assertThat(asked.getFirst())
        .as("says how big the picture is and what to do first")
        .contains("400 × 300", "cannot be undone", "Save first");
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
}
