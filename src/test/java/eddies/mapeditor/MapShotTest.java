package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A picture of the map as the editor shows it: its size, what it shows and what it leaves out. */
final class MapShotTest {
  private static final Color OWNER = new Color(0x20, 0x30, 0x60);
  private static final int SEA = new Color(60, 110, 200).getRGB() & 0xFFFFFF;

  @TempDir Path maps;

  private long usualLimit = -1;

  @AfterEach
  void usualLimitAgain() {
    if (usualLimit >= 0) {
      MapFiles.setUndoPictureLimit(usualLimit);
    }
  }

  /**
   * The test picture's map of 400 x 300, not saved: Territory 1, its top left land, owned by a
   * nation of the color {@link #OWNER}.
   */
  private static MapProject givenOwnedMap() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    project.edit(
        game -> MapXml.withOwner(MapXml.withNation(game, "Loner"), "Territory 1", "Loner"));
    project.editFiles(
        files ->
            files
                .withProperty("color.Loner", String.format("%06X", OWNER.getRGB() & 0xFFFFFF))
                .withProperty("map.mapBlends", "false"));
    return project;
  }

  /** A relief that is see-through but for a magenta square on Territory 1, at 120,20 to 160,60. */
  private static void givenReliefSquare(final MapProject project) {
    final Dimension size = project.getFiles().size();
    final BufferedImage relief =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = relief.createGraphics();
    g.setColor(Color.MAGENTA);
    g.fillRect(120, 20, 40, 40);
    g.dispose();
    project.setRelief(relief);
  }

  /** The test picture's map saved and opened again: its picture only in baseTiles. */
  private MapProject givenSavedMap() throws Exception {
    final MapProject made =
        MapProject.newMap("Island Wars", MapPictureTest.givenPicture(), List.of("Red"), maps)
            .project();
    return MapProject.open(made.getXmlFile().orElseThrow());
  }

  /** The picture as {@link MapShot#take} makes it, without its background threads. */
  private static BufferedImage shot(
      final MapProject project, final Optional<MapCanvas> like, final MapShot.Request request)
      throws Exception {
    final MapShot.Scaled scaled =
        MapShot.Scaled.of(
            project.getFiles(), request, MapCanvas.layers(project.getFiles(), like));
    final BufferedImage[] made = new BufferedImage[1];
    SwingUtilities.invokeAndWait(() -> made[0] = MapCanvas.picture(project, like, scaled));
    return made[0];
  }

  private static MapShot.Request whole(final MapProject project, final int width) {
    return MapShot.Request.whole(project.getFiles(), width);
  }

  private static long pixelsOf(final BufferedImage picture, final Color color) {
    return IntStream.of(
            picture.getRGB(
                0, 0, picture.getWidth(), picture.getHeight(), null, 0, picture.getWidth()))
        .filter(rgb -> (rgb & 0xFFFFFF) == (color.getRGB() & 0xFFFFFF))
        .count();
  }

  @DisplayName("The picture has the width asked for and the map's proportions, never wider")
  @Test
  void widthAndProportions() throws Exception {
    // given
    final MapProject project = givenOwnedMap();

    // when
    final BufferedImage half = shot(project, Optional.empty(), whole(project, 200));
    final MapShot.Request wider = whole(project, 5000);

    // then
    assertThat(List.of(half.getWidth(), half.getHeight()))
        .as("200 wide, and as high as 400 x 300 makes it")
        .containsExactly(200, 150);
    assertThat(wider.width()).as("no wider than the map's own 400 pixels").isEqualTo(400);
  }

  @DisplayName("Land shows in its owner's color, the relief over it, as the game draws the map")
  @Test
  void ownersColorUnderTheRelief() throws Exception {
    // given
    final MapProject project = givenOwnedMap();
    givenReliefSquare(project);

    // when
    final BufferedImage full = shot(project, Optional.empty(), whole(project, 400));
    final BufferedImage half = shot(project, Optional.empty(), whole(project, 200));

    // then
    assertThat(List.of(full.getRGB(20, 90) & 0xFFFFFF, half.getRGB(10, 45) & 0xFFFFFF))
        .as("the owner's color itself, not the picture's pink")
        .containsOnly(OWNER.getRGB() & 0xFFFFFF);
    assertThat(List.of(full.getRGB(140, 40) & 0xFFFFFF, half.getRGB(70, 20) & 0xFFFFFF))
        .as("the relief's square over the owner's color")
        .containsOnly(Color.MAGENTA.getRGB() & 0xFFFFFF);
    assertThat(List.of(full.getRGB(300, 262) & 0xFFFFFF, half.getRGB(150, 131) & 0xFFFFFF))
        .as("the sea as the picture has it")
        .containsOnly(SEA);
  }

  @DisplayName("The part in view gives that part of the map alone")
  @Test
  void partOfTheMap() throws Exception {
    // given
    final MapProject project = givenOwnedMap();
    final BufferedImage all = shot(project, Optional.empty(), whole(project, 400));

    // when the right half of the upper lands, twice as small
    final BufferedImage part =
        shot(
            project,
            Optional.empty(),
            new MapShot.Request(new Rectangle(200, 0, 200, 100), 100));

    // then
    assertThat(List.of(part.getWidth(), part.getHeight())).as("its size").containsExactly(100, 50);
    assertThat(pixelsOf(part, OWNER)).as("the owned land lies left of the part").isZero();
    assertThat(part.getRGB(50, 25))
        .as("the middle of the part is the map's point 300,50")
        .isEqualTo(all.getRGB(300, 50));
  }

  @DisplayName("The view counts, the editor's marks do not: no selection, place or change mark")
  @Test
  void viewWithoutMarks() throws Exception {
    // given a canvas in the Values view, a territory selected and its places shown to move,
    // and a territory with a problem: its owner is no nation
    final MapProject project = givenOwnedMap();
    project.edit(game -> MapXml.withOwner(game, "Territory 2", "Nobody"));
    final MapCanvas[] canvas = new MapCanvas[1];
    final BufferedImage onScreen = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    SwingUtilities.invokeAndWait(
        () -> {
          canvas[0] = new MapCanvas(project);
          canvas[0].setSize(400, 300);
          canvas[0].setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
          canvas[0].zoomBy(2);
          canvas[0].setMode(MapMode.VALUES);
          canvas[0].setSelected("Territory 1");
          canvas[0].editPlaces();
          final Graphics2D g = onScreen.createGraphics();
          canvas[0].paint(g);
          g.dispose();
        });

    // when
    final BufferedImage shown = shot(project, Optional.of(canvas[0]), whole(project, 400));
    final BufferedImage asPlayed = shot(project, Optional.empty(), whole(project, 400));

    // then
    assertThat(pixelsOf(onScreen, Theme.getAccentColor()))
        .as("the screen marks the selected territory and the change not saved")
        .isPositive();
    assertThat(pixelsOf(shown, Theme.getAccentColor())).as("no such mark in the picture").isZero();
    assertThat(pixelsOf(onScreen, MapCanvas.PROBLEM))
        .as("the screen outlines the territory with a problem in red")
        .isPositive();
    assertThat(pixelsOf(shown, MapCanvas.PROBLEM)).as("the picture does not").isZero();
    assertThat(shown.getRGB(20, 90))
        .as("the canvas's view, Values, not the Game view's solid owner color")
        .isNotEqualTo(asPlayed.getRGB(20, 90));
  }

  @DisplayName("A value too small to read at the picture's scale is left out, not drawn as a speck")
  @Test
  void unreadableValueLeftOut() throws Exception {
    // given the same map without and with a value of 5 PUs on Territory 2
    final MapProject plain = givenOwnedMap();
    final MapProject valued = givenOwnedMap();
    valued.edit(game -> MapXml.withProduction(game, "Territory 2", 5));

    // when
    final BufferedImage plainHalf = shot(plain, Optional.empty(), whole(plain, 200));
    final BufferedImage valuedHalf = shot(valued, Optional.empty(), whole(valued, 200));
    final BufferedImage plainFull = shot(plain, Optional.empty(), whole(plain, 400));
    final BufferedImage valuedFull = shot(valued, Optional.empty(), whole(valued, 400));

    // then
    assertThat(rgbOf(valuedFull))
        .as("at the map's own size the value shows, as in the game")
        .isNotEqualTo(rgbOf(plainFull));
    assertThat(rgbOf(valuedHalf))
        .as("at half size its text of 6 px is not drawn")
        .isEqualTo(rgbOf(plainHalf));
  }

  private static int[] rgbOf(final BufferedImage picture) {
    return picture.getRGB(
        0, 0, picture.getWidth(), picture.getHeight(), null, 0, picture.getWidth());
  }

  @DisplayName("Only what the picture will show is read: no relief unticked, nothing hidden")
  @Test
  void readsOnlyTheLayersShown() throws Exception {
    // given a map with a relief, a canvas showing base tiles only and one hiding the picture
    final MapProject project = givenOwnedMap();
    givenReliefSquare(project);
    final MapCanvas[] canvases = new MapCanvas[2];
    SwingUtilities.invokeAndWait(
        () -> {
          canvases[0] = new MapCanvas(project);
          canvases[0].showBaseTilesOnly();
          canvases[1] = new MapCanvas(project);
          canvases[1].hidePicture();
        });
    final MapFiles files = project.getFiles();
    final MapShot.Request request = whole(project, 200);

    // when
    final MapShot.Scaled asPlayed =
        MapShot.Scaled.of(files, request, MapCanvas.layers(files, Optional.empty()));
    final MapShot.Scaled baseOnly =
        MapShot.Scaled.of(files, request, MapCanvas.layers(files, Optional.of(canvases[0])));
    final MapShot.Scaled hidden =
        MapShot.Scaled.of(files, request, MapCanvas.layers(files, Optional.of(canvases[1])));
    final MapShot.Scaled reliefOff =
        MapShot.Scaled.of(
            files,
            request,
            MapCanvas.layers(files.withProperty("map.hasRelief", "false"), Optional.empty()));

    // then
    assertThat(List.of(asPlayed.picture().isPresent(), asPlayed.relief().isPresent()))
        .as("as played: the picture and its relief")
        .containsExactly(true, true);
    assertThat(List.of(baseOnly.picture().isPresent(), baseOnly.relief().isPresent()))
        .as("Relief unticked in the view: the picture alone")
        .containsExactly(true, false);
    assertThat(List.of(hidden.picture().isPresent(), hidden.relief().isPresent()))
        .as("the picture hidden: neither is drawn, so neither is read")
        .containsExactly(false, false);
    assertThat(reliefOff.relief()).as("a relief the game does not draw").isEmpty();
  }

  @DisplayName("A picture there is no memory for is refused in words; less is drawn bigger first")
  @Test
  void refusedWithoutMemory() {
    // given a preview of 960 x 600 and a picture of 12000 x 7600
    final Dimension preview = new Dimension(960, 600);
    final Rectangle map = new Rectangle(12000, 7600);

    // then
    assertThat(MapShot.whyNot(new Dimension(12000, 7600), 500_000_000L))
        .as("about 1.1 GB with 500 MB free")
        .hasValueSatisfying(
            why ->
                assertThat(why)
                    .as("says the size and what to do")
                    .contains("12000 × 7600")
                    .contains("smaller width"));
    assertThat(MapShot.whyNot(preview, 150_000_000L)).as("7 MB of 150 MB free").isEmpty();
    assertThat(MapShot.timesBigger(preview, map, 2_000_000_000L))
        .as("with room, four times bigger first")
        .isEqualTo(4);
    assertThat(MapShot.timesBigger(preview, map, 150_000_000L))
        .as("46 MB for four times would be more than a quarter of 150 MB: twice")
        .isEqualTo(2);
    assertThat(MapShot.timesBigger(preview, map, 20_000_000L))
        .as("with little free, at its own size")
        .isEqualTo(1);
    assertThat(MapShot.timesBigger(preview, new Rectangle(1000, 625), 2_000_000_000L))
        .as("a map with no more pixels is not drawn bigger")
        .isEqualTo(1);
  }

  @DisplayName(
      "The dialog: the part in view only while the map shows a part, its width the most there is,"
          + " told in the size line; no choice where no map shows")
  @Test
  void dialogOffersThePartInView() throws Exception {
    // given a map of 4000 x 2000: all but a pixel in view, a part in view, no map on screen
    final Dimension map = new Dimension(4000, 2000);
    final MapShot.Asked[] asked = new MapShot.Asked[3];
    final String[] sizes = new String[2];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          asked[0] = new MapShot.Asked(map, Optional.of(new Rectangle(0, 0, 4000, 1999)));
          asked[1] = new MapShot.Asked(map, Optional.of(new Rectangle(100, 200, 1235, 705)));
          asked[2] = new MapShot.Asked(map, Optional.empty());
          sizes[0] = asked[1].size.getText();
          asked[1].view.doClick();
          sizes[1] = asked[1].size.getText();
        });

    // then
    assertThat(asked[0].view.isEnabled()).as("the whole map in view: no part to choose").isFalse();
    assertThat(asked[1].view.isEnabled()).as("a part in view").isTrue();
    assertThat(sizes[0])
        .as("what the line is, and the most the width can be")
        .isEqualTo("The picture: 1600 × 800 pixels · at most 4000 wide");
    assertThat(sizes[1])
        .as("the part is 1235 wide: the width follows, and the line says why")
        .isEqualTo("The picture: 1235 × 705 pixels · at most 1235 wide");
    assertThat(asked[1].request())
        .as("the part asked for")
        .isEqualTo(new MapShot.Request(new Rectangle(100, 200, 1235, 705), 1235));
    assertThat(asked[2].whole.getParent()).as("no choice without a map on screen").isNull();
    assertThat(asked[2].request())
        .as("the whole map then")
        .isEqualTo(new MapShot.Request(new Rectangle(map), 1600));
  }

  @DisplayName("A map whose picture is only in baseTiles is read tile by tile, part or whole")
  @Test
  void pictureOnlyInTiles() throws Exception {
    // given
    final MapProject project = givenSavedMap();

    // when
    final BufferedImage all = shot(project, Optional.empty(), whole(project, 200));
    final BufferedImage part =
        shot(project, Optional.empty(), new MapShot.Request(new Rectangle(260, 230, 100, 60), 100));

    // then
    assertThat(project.getFiles().picture()).as("no picture held").isEmpty();
    assertThat(all.getRGB(150, 131) & 0xFFFFFF).as("the sea from the tiles").isEqualTo(SEA);
    assertThat(part.getRGB(50, 30) & 0xFFFFFF).as("and in a part across tiles").isEqualTo(SEA);
  }

  @DisplayName("A picture over the limit, held to draw into, gives the picture just the same")
  @Test
  void pictureOverTheLimit() throws Exception {
    // given a lowered limit instead of a picture of 136 million pixels
    usualLimit = MapFiles.setUndoPictureLimit(1000);
    final MapProject project = givenSavedMap();
    project.holdPicture(project.getFiles().tilesPictureToDrawInto().orElseThrow());

    // when
    final BufferedImage all = shot(project, Optional.empty(), whole(project, 200));

    // then
    assertThat(project.getFiles().drawsInPlace()).as("drawn in place").isTrue();
    assertThat(List.of(all.getWidth(), all.getHeight())).as("its size").containsExactly(200, 150);
    assertThat(all.getRGB(150, 131) & 0xFFFFFF).as("the sea of the picture held").isEqualTo(SEA);
  }
}
