package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import javax.swing.DefaultButtonModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Draw's Enlarge: an island or a framed part made bigger or smaller, the map around giving way. */
class EnlargeTest {
  private static final Dimension SIZE = new Dimension(900, 600);
  private static final MapPicture.LineStyle LINES = new MapPicture.LineStyle(2, Color.BLACK);
  private static final Rectangle ISLAND = new Rectangle(200, 220, 160, 120);

  @TempDir Path folder;
  private int maps;

  private MapProject givenLand(final Shape land) throws Exception {
    return givenLand(land, LINES);
  }

  /** A continent with a straight border from point to point, drawn so wide as its coast. */
  private MapProject givenBorder(final int width, final Point from, final Point to)
      throws Exception {
    final MapProject project =
        givenLand(
            new Ellipse2D.Double(60, 40, 780, 520), new MapPicture.LineStyle(width, Color.BLACK));
    project.drawBorder(new MapProject.BorderLine(List.of(from, to), width, Color.BLACK));
    return project;
  }

  private MapProject givenLand(final Shape land, final MapPicture.LineStyle lines)
      throws Exception {
    final BufferedImage sheet =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.dispose();
    final MapProject project =
        MapProject.newMap(
                "Enlarged",
                sheet,
                new MapPicture.DetectedMap(SIZE, List.of(), List.of()),
                List.of("Red"),
                // a test may make more than one map
                folder.resolve("map" + maps++))
            .project();
    project.paintArea(land, Surface.LAND, lines);
    return project;
  }

  /**
   * An island of two territories, West and East, a smaller one beside it, Islet, in the sea Ocean.
   */
  private MapProject givenIslands() throws Exception {
    final MapProject project = givenLand(new Ellipse2D.Double(200, 220, 160, 120));
    project.paintArea(new Ellipse2D.Double(430, 250, 60, 50), Surface.LAND, LINES);
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(280, 215), new Point(280, 345)), 2, Color.BLACK));
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint("West", new Point(240, 280), Surface.LAND),
                    new MapFiles.NameHint("East", new Point(320, 280), Surface.LAND),
                    new MapFiles.NameHint("Islet", new Point(460, 275), Surface.LAND),
                    new MapFiles.NameHint("Ocean", new Point(700, 100), Surface.SEA))));
    return project;
  }

  /** A continent cut into hexagons 120 px wide, each named after its number. */
  private MapProject givenContinent() throws Exception {
    final MapProject project = givenLand(new Ellipse2D.Double(60, 40, 780, 520));
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.HEX_ROWS,
            120,
            Optional.of(Surface.LAND)),
        LINES);
    final DrawAreas areas = areas(project);
    project.editFiles(
        f ->
            f.withNameHints(
                areas.areas().stream()
                    .map(
                        a ->
                            new MapFiles.NameHint(
                                "Cell " + a.shown().number(), a.at(), a.shown().surface()))
                    .toList()));
    return project;
  }

  private static DrawAreas areas(final MapProject project) {
    return DrawAreas.of(project, project.getFiles(), Optional.empty());
  }

  private static Map<Surface, Long> counts(final DrawAreas areas) {
    return areas.areas().stream()
        .collect(Collectors.groupingBy(a -> a.shown().surface(), Collectors.counting()));
  }

  private static Set<String> names(final DrawAreas areas) {
    return areas.areas().stream()
        .filter(a -> !a.numbered())
        .map(a -> a.shown().name())
        .collect(Collectors.toSet());
  }

  private static int pixelsOf(final DrawAreas areas, final String name) {
    return areas.areas().stream()
        .filter(a -> a.shown().name().equals(name))
        .mapToInt(DrawAreas.Area::pixels)
        .sum();
  }

  private static int[] pixels(final BufferedImage image) {
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }

  private static void enlarge(final MapProject project, final Enlarge enlarge) {
    assertThat(enlarge.whyNot(SIZE)).as("not refused").isEmpty();
    project.enlarge(enlarge.of(project.getFiles(), LINES));
  }

  /** Enlarges in the style the picture has now, measured anew, as a map opened again does. */
  private static void enlargeAsMeasured(final MapProject project, final Enlarge enlarge) {
    final Enlarge.Result made =
        enlarge.of(
            project.getFiles(), MapPicture.lineStyle(project.getFiles().picture().orElseThrow()));
    assertThat(made.keepsLines()).as("every line is drawn anew").isTrue();
    project.enlarge(made);
  }

  private static int linePixels(final MapProject project, final Rectangle in) {
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    int lines = 0;
    for (int y = in.y; y < in.y + in.height; y++) {
      for (int x = in.x; x < in.x + in.width; x++) {
        lines += MapPicture.isBorderAt(picture, new Point(x, y)) ? 1 : 0;
      }
    }
    return lines;
  }

  private static Rectangle island(final MapProject project, final Point at) {
    return Enlarge.islandAt(project.getFiles().land().orElseThrow(), at).orElseThrow();
  }

  // how many line pixels lie side by side in the row, around the column
  private static int lineWidth(final MapProject project, final int x, final int y) {
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    int width = 0;
    for (int at = x - 6; at <= x + 6; at++) {
      width += MapPicture.isBorderAt(picture, new Point(at, y)) ? 1 : 0;
    }
    return width;
  }

  @DisplayName(
      "An island enlarged is as much bigger about its middle, keeps its territories and names,"
          + " and its lines their width; the island beside it gives way and stays")
  @Test
  void enlargesIsland() throws Exception {
    // given
    final MapProject project = givenIslands();
    final DrawAreas before = areas(project);
    final Rectangle frame = island(project, new Point(240, 280));
    final int[] picture = pixels(project.getFiles().picture().orElseThrow());

    // when
    final Enlarge enlarge = Enlarge.of(frame, 1.5, Enlarge.Way.BOTH);
    enlarge(project, enlarge);

    // then
    final DrawAreas after = areas(project);
    final Rectangle now = island(project, new Point(240, 280));
    final int[] pictureNow = pixels(project.getFiles().picture().orElseThrow());
    final Rectangle ring = enlarge.ring();
    ring.grow(20, 20);
    final Rectangle about = new Rectangle(frame);
    about.grow(3, 3);
    assertThat(about.contains(ISLAND) && ISLAND.contains(frame))
        .as("the click's frame is the island's bounds: %s", frame)
        .isTrue();
    assertThat(now.width).as("half as wide again").isBetween(236, 244);
    assertThat(now.height).as("and as high").isBetween(176, 184);
    assertThat(now.getCenterX()).as("about its middle").isBetween(278.0, 282.0);
    assertThat(counts(after)).as("as many territories and sea zones").isEqualTo(counts(before));
    assertThat(names(after))
        .as("every name")
        .containsExactlyInAnyOrder("West", "East", "Islet", "Ocean");
    assertThat(pixelsOf(after, "West"))
        .as("its territories bigger")
        .isGreaterThan(2 * pixelsOf(before, "West"));
    assertThat(MapPicture.lineStyle(project.getFiles().picture().orElseThrow()))
        .as("in the picture's line style")
        .isEqualTo(LINES);
    assertThat(lineWidth(project, 280, 280)).as("the border as wide as it was").isEqualTo(2);
    assertThat(lineWidth(project, 280, 240)).as("also farther up").isEqualTo(2);
    for (int p = 0; p < picture.length; p++) {
      if (!ring.contains(p % SIZE.width, p / SIZE.width)) {
        assertThat(pictureNow[p]).as("nothing changes outside the ring").isEqualTo(picture[p]);
      }
    }
  }

  @DisplayName("Across only makes an island wider and leaves its height")
  @Test
  void enlargesAcrossOnly() throws Exception {
    // given
    final MapProject project = givenIslands();
    final DrawAreas before = areas(project);

    // when
    enlarge(project, Enlarge.of(ISLAND, 1.5, Enlarge.Way.ACROSS));

    // then
    final Rectangle now = island(project, new Point(240, 280));
    assertThat(now.width).as("wider").isBetween(236, 244);
    assertThat(now.height).as("as high as it was").isBetween(118, 122);
    assertThat(counts(areas(project))).as("as many areas").isEqualTo(counts(before));
  }

  @DisplayName(
      "A frame on a continent made bigger or smaller keeps every territory and name, inside it"
          + " and in the ring around it, and the lines' style")
  @ParameterizedTest
  @ValueSource(doubles = {1.3, 0.7})
  void enlargesPartOfContinent(final double scale) throws Exception {
    // given
    final MapProject project = givenContinent();
    final DrawAreas before = areas(project);
    final String inside = before.at(new Point(450, 300)).orElseThrow().shown().name();

    // when
    enlarge(project, Enlarge.of(new Rectangle(350, 220, 200, 160), scale, Enlarge.Way.BOTH));

    // then
    final DrawAreas after = areas(project);
    assertThat(counts(after)).as("as many territories and sea zones").isEqualTo(counts(before));
    assertThat(names(after)).as("every name, inside and around").isEqualTo(names(before));
    assertThat(pixelsOf(after, inside) > pixelsOf(before, inside))
        .as("the cell in the frame's middle bigger when enlarged, smaller when shrunk")
        .isEqualTo(scale > 1);
    assertThat(MapPicture.lineStyle(project.getFiles().picture().orElseThrow()))
        .as("in the picture's line style")
        .isEqualTo(LINES);
  }

  @DisplayName(
      "Refused in plain words: 100 %, a ring that would leave the sheet; a frame on open sea"
          + " holds nothing")
  @Test
  void refuses() throws Exception {
    // given
    final MapProject project = givenIslands();

    // when
    final Optional<String> same = Enlarge.of(ISLAND, 1, Enlarge.Way.BOTH).whyNot(SIZE);
    final Optional<String> off =
        Enlarge.of(new Rectangle(20, 20, 200, 200), 1.5, Enlarge.Way.BOTH).whyNot(SIZE);
    final Optional<String> fits = Enlarge.of(ISLAND, 1.5, Enlarge.Way.BOTH).whyNot(SIZE);

    // then
    assertThat(same).as("nothing to do at 100 %").get().asString().contains("100 %");
    assertThat(off).as("the ring would leave the sheet").get().asString().contains("leave the map");
    assertThat(fits).as("an island with room around it").isEmpty();
    assertThat(Enlarge.holdsNothing(project.getFiles(), new Rectangle(600, 400, 100, 100)))
        .as("open sea")
        .isTrue();
    assertThat(Enlarge.holdsNothing(project.getFiles(), ISLAND)).as("an island").isFalse();
    assertThat(Enlarge.islandAt(project.getFiles().land().orElseThrow(), new Point(700, 500)))
        .as("a click at sea finds no island")
        .isEmpty();
  }

  @DisplayName("One undo brings picture, land and names back exactly")
  @Test
  void undoesExactly() throws Exception {
    // given
    final MapProject project = givenIslands();
    final MapFiles files = project.getFiles();
    final int[] picture = pixels(files.picture().orElseThrow());

    // when
    enlarge(project, Enlarge.of(ISLAND, 1.5, Enlarge.Way.BOTH));
    final Point west = project.getFiles().nameHints().getFirst().at();
    project.undo();

    // then
    assertThat(west.x).as("the name moved out with its territory").isBetween(218, 222);
    assertThat(project.getFiles()).as("one step").isSameAs(files);
    assertThat(pixels(project.getFiles().picture().orElseThrow()))
        .as("the picture as it was")
        .isEqualTo(picture);
    assertThat(project.canUndo()).as("the steps before it stay").isTrue();
  }

  @DisplayName("On a picture drawn in place it is one step too, undone exactly")
  @Test
  void enlargesInPlace() throws Exception {
    // given
    final long usual = MapFiles.setUndoPictureLimit(1000);
    try {
      final MapProject project = givenIslands();
      final BufferedImage held = project.getFiles().picture().orElseThrow();
      final int[] before = pixels(held);
      final Map<Surface, Long> counts = counts(areas(project));

      // when
      enlarge(project, Enlarge.of(ISLAND, 1.5, Enlarge.Way.BOTH));
      final int[] after = pixels(held);
      final Map<Surface, Long> now = counts(areas(project));
      final int wide = island(project, new Point(240, 280)).width;
      project.undo();

      // then
      assertThat(project.getFiles().picture().orElseThrow()).as("in place").isSameAs(held);
      assertThat(after).as("the picture changed").isNotEqualTo(before);
      assertThat(wide).as("the island bigger").isBetween(236, 244);
      assertThat(now).as("as many areas").isEqualTo(counts);
      assertThat(pixels(held)).as("undone").isEqualTo(before);
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  /** Draw on step 1 with Enlarge chosen, its searches and previews at once, what it says kept. */
  private static DrawEditor givenEnlarging(
      final MapProject project, final MapView map, final List<String> told) {
    final DrawEditor editor =
        new DrawEditor(
            project,
            map,
            (region, taken, dropped, failed) -> {},
            () -> {},
            new DefaultButtonModel());
    editor.tell = told::add;
    editor.findAreas =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    editor.enlargeInBackground =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
    editor.chooseEnlarge();
    return editor;
  }

  private static MapCanvas.Pick click(final int x, final int y) {
    return new MapCanvas.Pick(List.of(new Point(x, y)), false);
  }

  @DisplayName(
      "In step 1 a click on an island, a scale and Apply enlarge it as one step, checked and"
          + " kept; undo takes it back")
  @Test
  void appliesFromThePill() throws Exception {
    // given
    final MapProject project = givenIslands();
    final List<String> told = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();
    final Object step = project.currentStep();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, told);
          seen.add(map.bannerText().orElse(""));
          editor.enlargePicked(click(240, 280));
          editor.chooseEnlargeScale(150, Enlarge.Way.BOTH);
          seen.add(map.bannerText().orElse(""));
          seen.add(project.currentStep() == step);
          editor.applyEnlarged();
          seen.add(project.currentStep() == step);
          seen.add(island(project, new Point(240, 280)).width);
          project.undo();
          seen.add(project.currentStep() == step);
        });

    // then
    assertThat(seen.get(0)).as("how to start").asString().startsWith("Click an island");
    assertThat(seen.get(1))
        .as("the preview is ready")
        .asString()
        .startsWith("The lines show the part");
    assertThat(seen.get(2)).as("nothing in the map until Apply").isEqualTo(true);
    assertThat(seen.get(3)).as("Apply is a step").isEqualTo(false);
    assertThat((Integer) seen.get(4)).as("the island bigger").isBetween(236, 244);
    assertThat(seen.get(5)).as("one undo takes it back").isEqualTo(true);
    assertThat(told).as("checked without a word").isEmpty();
  }

  @DisplayName(
      "A frame on open sea, and a part whose ring would leave the map, say why in the pill and"
          + " Apply does nothing")
  @Test
  void refusedInThePill() throws Exception {
    // given
    final MapProject project = givenIslands();
    final List<String> told = new ArrayList<>();
    final List<String> pill = new ArrayList<>();
    final Object step = project.currentStep();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, told);
          editor.enlargePicked(
              new MapCanvas.Pick(
                  MapCanvas.rectangle(new Point(600, 400), new Point(700, 500)), false));
          pill.add(map.bannerText().orElse(""));
          editor.applyEnlarged();
          editor.enlargePicked(click(240, 280));
          editor.chooseEnlargeScale(300, Enlarge.Way.BOTH);
          pill.add(map.bannerText().orElse(""));
          editor.applyEnlarged();
        });

    // then
    assertThat(pill.get(0)).as("open sea").startsWith("Nothing in the frame");
    assertThat(pill.get(1)).as("at 300 % the ring leaves the sheet").contains("leave the map");
    assertThat(project.currentStep()).as("nothing applied").isSameAs(step);
  }

  @DisplayName(
      "A part shrunk until a territory is lost is taken back and said why; an islet too small"
          + " to be a territory, enlarged, becomes one and stays")
  @Test
  void checksAsAPush() throws Exception {
    // given an island just big enough to be a territory, and an islet that is not
    final MapProject project = givenLand(new Rectangle(300, 300, 16, 16));
    project.paintArea(new Rectangle(600, 300, 7, 7), Surface.LAND, LINES);
    final List<String> told = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();
    final Object step = project.currentStep();
    final int[] picture = pixels(project.getFiles().picture().orElseThrow());
    final long land = areas(project).count(Surface.LAND);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, told);
          editor.enlargePicked(click(308, 308));
          editor.chooseEnlargeScale(50, Enlarge.Way.BOTH);
          editor.applyEnlarged();
          seen.add(project.currentStep() == step);
          seen.add(project.canRedo());
          seen.add(pixels(project.getFiles().picture().orElseThrow()));
          seen.add(List.copyOf(told));
          editor.enlargePicked(click(603, 303));
          editor.chooseEnlargeScale(300, Enlarge.Way.BOTH);
          editor.applyEnlarged();
        });

    // then
    assertThat(land).as("the island is a territory, the islet none").isEqualTo(1);
    assertThat(seen.get(0)).as("taken back").isEqualTo(true);
    assertThat(seen.get(1)).as("and forgotten").isEqualTo(false);
    assertThat((int[]) seen.get(2)).as("the picture as it was").isEqualTo(picture);
    assertThat(told)
        .as("said why, once")
        .singleElement()
        .asString()
        .startsWith("! Not enlarged: ")
        .endsWith("Choose a scale nearer 100 %.");
    assertThat(seen.get(3)).as("said when it was taken back").isEqualTo(told);
    assertThat(project.currentStep()).as("the islet enlarged stays").isNotSameAs(step);
    assertThat(areas(project).count(Surface.LAND)).as("and is a territory now").isEqualTo(2);
  }

  @DisplayName(
      "A slanted border keeps its width however often its part is enlarged: as many line"
          + " pixels a row, the same line style, the same territories")
  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3, 4})
  void slantedLineKeepsWidth(final int width) throws Exception {
    // given a border at 41 degrees through the frame's middle, where it stays as it is scaled
    final MapProject project = givenBorder(width, new Point(200, 550), new Point(700, 120));
    final Rectangle rows = new Rectangle(380, 315, 140, 40);
    final MapPicture.LineStyle style =
        MapPicture.lineStyle(project.getFiles().picture().orElseThrow());
    final int before = linePixels(project, rows);
    final long areas = areas(project).areas().size();

    // when
    final List<Integer> after = new ArrayList<>();
    final List<MapPicture.LineStyle> styles = new ArrayList<>();
    for (int apply = 0; apply < 6; apply++) {
      enlargeAsMeasured(
          project,
          Enlarge.of(
              new Rectangle(400, 285, 100, 100), apply % 2 == 0 ? 1.2 : 0.85, Enlarge.Way.BOTH));
      after.add(linePixels(project, rows));
      styles.add(MapPicture.lineStyle(project.getFiles().picture().orElseThrow()));
    }

    // then
    assertThat(style.width()).as("the picture's lines are as wide as drawn").isEqualTo(width);
    assertThat(styles).as("the line style stays, measured anew each time").containsOnly(style);
    assertThat(after)
        .as("as many line pixels in 40 rows as the %s before, each time", before)
        .allSatisfy(
            lines ->
                assertThat(lines)
                    .as("no thicker and no thinner")
                    .isBetween((int) (before * 0.88), (int) (before * 1.12)));
    assertThat(areas(project).areas().size()).as("the territories stay").isEqualTo(areas);
  }

  @DisplayName(
      "A border at exactly 45 degrees, two or three pixels wide, stays a border at every scale;"
          + " a line that bounds nothing yet stays too")
  @ParameterizedTest
  @ValueSource(ints = {2, 3})
  void keepsDiagonalBorder(final int width) throws Exception {
    for (final double scale : new double[] {0.7, 1.1, 1.2, 1.3}) {
      // given a border from coast to coast, and a line inside the land that ends in it
      final MapProject bounding = givenBorder(width, new Point(200, 550), new Point(700, 50));
      final MapProject loose = givenBorder(width, new Point(330, 420), new Point(570, 180));
      final Rectangle all = new Rectangle(SIZE);
      final int lines = linePixels(loose, all);
      final long areas = areas(bounding).areas().size();

      // when
      final Enlarge enlarge =
          Enlarge.of(new Rectangle(400, 250, 100, 100), scale, Enlarge.Way.BOTH);
      enlargeAsMeasured(bounding, enlarge);
      enlargeAsMeasured(loose, enlarge);

      // then
      assertThat(areas).as("the border parts the land in two, with the sea three").isEqualTo(3);
      assertThat(areas(bounding).areas().size())
          .as("at %s the border still parts the land", scale)
          .isEqualTo(areas);
      assertThat(linePixels(loose, all))
          .as("at %s the line that bounds nothing is still there, as wide", scale)
          .isBetween((int) (lines * 0.9), (int) (lines * 1.1));
    }
  }

  @DisplayName(
      "Thinning leaves a middle in every line, one to five pixels wide, at every slope: none is"
          + " taken away whole")
  @Test
  void thinsEverySlope() {
    for (int width = 1; width <= 5; width++) {
      for (int angle = 0; angle < 180; angle += 3) {
        // given a line as the editor draws one
        final int size = 200;
        final BufferedImage drawn = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = drawn.createGraphics();
        g.setColor(Color.BLACK);
        g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        final int dx = (int) Math.round(80 * Math.cos(Math.toRadians(angle)));
        final int dy = (int) Math.round(80 * Math.sin(Math.toRadians(angle)));
        g.drawLine(100 - dx, 100 - dy, 100 + dx, 100 + dy);
        g.dispose();
        final boolean[] line = new boolean[size * size];
        for (int p = 0; p < line.length; p++) {
          line[p] = drawn.getRGB(p % size, p / size) != 0;
        }

        // when
        final boolean[] middles = Enlarge.middles(line, size);

        // then
        for (int p = 0; p < line.length; p++) {
          if (line[p]) {
            boolean near = false;
            for (int q = 0; q < line.length && !near; q++) {
              near =
                  middles[q]
                      && Math.abs(q % size - p % size) <= width
                      && Math.abs(q / size - p / size) <= width;
            }
            assertThat(near)
                .as("a middle near the line's pixel %s, width %s, %s degrees", p, width, angle)
                .isTrue();
          }
        }
      }
    }
  }

  @DisplayName(
      "A dark area, which is no line, is not thinned to one: the part is refused, in the pill"
          + " too, and Apply does nothing")
  @Test
  void refusesDarkArea() throws Exception {
    // given a black square of 30 px on the island
    final MapProject project = givenIslands();
    final BufferedImage picture = MapPicture.copyOf(project.getFiles().picture().orElseThrow());
    final Graphics2D g = picture.createGraphics();
    g.setColor(Color.BLACK);
    g.fillRect(225, 265, 30, 30);
    g.dispose();
    project.editFiles(f -> f.withPicture(picture));
    final List<String> told = new ArrayList<>();
    final List<String> pill = new ArrayList<>();
    final Object step = project.currentStep();

    // when
    final Enlarge.Result made =
        Enlarge.of(ISLAND, 1.5, Enlarge.Way.BOTH).of(project.getFiles(), LINES);
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, told);
          editor.enlargePicked(click(300, 300));
          editor.chooseEnlargeScale(150, Enlarge.Way.BOTH);
          pill.add(map.bannerText().orElse(""));
          editor.applyEnlarged();
        });

    // then
    assertThat(made.keepsLines()).as("the square would be lost").isFalse();
    assertThat(pill).as("the pill says why").singleElement().asString().startsWith("A dark area");
    assertThat(project.currentStep()).as("nothing applied").isSameAs(step);
  }

  @DisplayName(
      "The grid of a continent enlarged and shrunk eight times keeps its line style, its line"
          + " pixels, its territories and names")
  @Test
  void keepsLinesOverManyApplies() throws Exception {
    // given
    final MapProject project = givenContinent();
    final DrawAreas before = areas(project);
    final Rectangle all = new Rectangle(SIZE);
    final int lines = linePixels(project, all);

    // when
    for (int apply = 0; apply < 8; apply++) {
      enlargeAsMeasured(
          project,
          Enlarge.of(
              new Rectangle(350, 220, 200, 160), apply % 2 == 0 ? 1.2 : 0.85, Enlarge.Way.BOTH));
    }

    // then
    final DrawAreas after = areas(project);
    assertThat(MapPicture.lineStyle(project.getFiles().picture().orElseThrow()))
        .as("the line style as it was")
        .isEqualTo(LINES);
    assertThat(linePixels(project, all))
        .as("about as many line pixels as the %s before: no line got thicker", lines)
        .isBetween((int) (lines * 0.95), (int) (lines * 1.05));
    assertThat(counts(after)).as("as many territories and sea zones").isEqualTo(counts(before));
    assertThat(names(after)).as("every name").isEqualTo(names(before));
  }

  @DisplayName(
      "Terrain, Draw's points, a label and a river move with the part; a label keeps its size,"
          + " a river bends point by point; far away nothing moves")
  @Test
  void movesTerrainPointsAndLabels() throws Exception {
    // given a square of terrain, points and labels around the frame's middle, 450 300
    final MapProject project = givenLand(new Ellipse2D.Double(60, 40, 780, 520));
    final BufferedImage terrain = MapFiles.newTerrain(SIZE.width, SIZE.height);
    for (int y = 290; y < 310; y++) {
      for (int x = 440; x < 460; x++) {
        terrain.getRaster().setSample(x, y, 0, 1);
      }
    }
    final Labels.Text text =
        new Labels.Text(new Point(470, 300), "Hills", Labels.Preset.values()[0], 20, Color.BLACK);
    final Labels.River river =
        new Labels.River(List.of(new Point(440, 290), new Point(460, 310)), 3, Color.BLUE);
    final Labels.Text far =
        new Labels.Text(new Point(800, 300), "Far", Labels.Preset.values()[0], 20, Color.BLACK);
    project.editFiles(
        f ->
            f.withTerrain(Optional.of(terrain))
                .withPoints(List.of(new Point(430, 300), new Point(800, 100)))
                .withLabels(List.of(text, river, far)));

    // when
    enlarge(project, Enlarge.of(new Rectangle(400, 250, 100, 100), 1.5, Enlarge.Way.BOTH));

    // then
    final MapFiles files = project.getFiles();
    final java.awt.image.Raster painted = files.terrain().orElseThrow().getRaster();
    int textured = 0;
    for (int y = 0; y < SIZE.height; y++) {
      for (int x = 0; x < SIZE.width; x++) {
        textured += painted.getSample(x, y, 0) == 1 ? 1 : 0;
      }
    }
    assertThat(textured).as("the terrain's square of 20 px is one of 30 px").isBetween(840, 960);
    assertThat(painted.getSample(436, 286, 0)).as("its corner moved out").isEqualTo(1);
    assertThat(files.points())
        .as("a point moves half as far again from the middle, one far away stays")
        .containsExactly(new Point(420, 300), new Point(800, 100));
    assertThat(files.labels().orElseThrow())
        .as("the text moved and as big as it was; the river's points each; the far text as it was")
        .containsExactly(
            text.withAt(new Point(480, 300)),
            river.withPoints(List.of(new Point(435, 285), new Point(465, 315))),
            far);
  }

  @DisplayName(
      "A picture with smoothed lines keeps no grey of their edges beside the line drawn anew")
  @Test
  void leavesNoSmoothedEdge() throws Exception {
    // given a smoothed line 3 px wide across the land
    final MapProject project = givenLand(new Ellipse2D.Double(60, 40, 780, 520));
    final BufferedImage picture = MapPicture.copyOf(project.getFiles().picture().orElseThrow());
    final Graphics2D g = picture.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(new java.awt.geom.Line2D.Double(300, 250.3, 600, 351.7));
    g.dispose();
    project.editFiles(f -> f.withPicture(picture));
    final Rectangle part = new Rectangle(380, 240, 140, 120);
    final int greyBefore = neitherAreaNorLine(project, part);

    // when
    enlargeAsMeasured(project, Enlarge.of(new Rectangle(425, 275, 50, 50), 2, Enlarge.Way.BOTH));

    // then
    assertThat(greyBefore).as("the smoothed line has grey edges").isGreaterThan(100);
    assertThat(neitherAreaNorLine(project, part))
        .as("no grey left in the part: land and the line drawn anew")
        .isZero();
  }

  private static int neitherAreaNorLine(final MapProject project, final Rectangle in) {
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    int other = 0;
    for (int y = in.y; y < in.y + in.height; y++) {
      for (int x = in.x; x < in.x + in.width; x++) {
        final int rgb = picture.getRGB(x, y);
        other +=
            rgb == MapCanvas.LAND.getRGB()
                    || rgb == MapCanvas.SEA.getRGB()
                    || rgb == Color.BLACK.getRGB()
                ? 0
                : 1;
      }
    }
    return other;
  }

  @DisplayName(
      "A neck of land that a shrink closes cuts its territory in two: taken back and said so,"
          + " not kept as a territory that comes new")
  @Test
  void takesBackCutInTwo() throws Exception {
    // given two squares of land joined by a neck 6 px high: one territory
    final java.awt.geom.Area land = new java.awt.geom.Area(new Rectangle(250, 250, 100, 100));
    land.add(new java.awt.geom.Area(new Rectangle(450, 250, 100, 100)));
    land.add(new java.awt.geom.Area(new Rectangle(340, 297, 120, 6)));
    final MapProject project = givenLand(land);
    final List<String> told = new ArrayList<>();
    final Object step = project.currentStep();
    final long before = areas(project).count(Surface.LAND);
    final List<Long> shrunk = new ArrayList<>();

    // when the neck is made half as high
    final Enlarge enlarge = Enlarge.of(new Rectangle(370, 280, 60, 40), 0.5, Enlarge.Way.DOWN);
    final MapProject alone = givenLand(land);
    alone.enlarge(enlarge.of(alone.getFiles(), LINES));
    shrunk.add(areas(alone).count(Surface.LAND));
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, told);
          editor.enlargePicked(
              new MapCanvas.Pick(
                  MapCanvas.rectangle(new Point(370, 280), new Point(430, 320)), false));
          editor.chooseEnlargeScale(50, Enlarge.Way.DOWN);
          editor.applyEnlarged();
        });

    // then
    assertThat(before).as("one territory with its neck").isEqualTo(1);
    assertThat(shrunk).as("the shrink closes the neck: two").containsExactly(2L);
    assertThat(told)
        .as("said why")
        .singleElement()
        .asString()
        .isEqualTo("! Not enlarged: a territory would be cut in two. Choose a scale nearer 100 %.");
    assertThat(project.currentStep()).as("taken back").isSameAs(step);
  }

  @DisplayName(
      "With too little memory to find the territories of the whole map the toast says so, not"
          + " to choose a smaller part")
  @Test
  void saysNoMemoryForTheSearch() throws Exception {
    // given
    final MapProject project = givenIslands();
    final List<String> told = new ArrayList<>();

    // when there is room for the part, not for the search
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, told);
          editor.freeMemory = () -> 100_000_000L;
          editor.enlargePicked(click(240, 280));
        });

    // then
    assertThat(told)
        .as("what is missing, in plain words")
        .containsExactly("! Not enlarged: there is not enough memory to find the territories.");
  }

  @DisplayName("Leaving Enlarge for a tool or a step lets go of the part and its preview")
  @Test
  void letsGoOfThePart() throws Exception {
    // given
    final MapProject project = givenIslands();
    final List<Boolean> held = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor = givenEnlarging(project, map, new ArrayList<>());
          editor.enlargePicked(click(240, 280));
          held.add(editor.holdsEnlargement());
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          held.add(editor.holdsEnlargement());
        });

    // then
    assertThat(held)
        .as("held while Enlarge is chosen, let go with it")
        .containsExactly(true, false);
  }
}
