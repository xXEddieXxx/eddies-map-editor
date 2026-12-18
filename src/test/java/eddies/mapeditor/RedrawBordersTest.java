package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.DefaultButtonModel;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The border tools' All: every border line of a side drawn anew in another width or color. */
class RedrawBordersTest {
  private static final Dimension SIZE = new Dimension(900, 600);
  private static final Shape ISLAND = new Ellipse2D.Double(60, 40, 780, 520);
  private static final BorderTools.Background AT_ONCE =
      new BorderTools.Background() {
        @Override
        public <T> void run(final Callable<T> work, final Consumer<Optional<T>> done) {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        }
      };

  @TempDir Path folder;

  private static MapPicture.LineStyle lines(final int width) {
    return new MapPicture.LineStyle(width, Color.BLACK);
  }

  /** An island in the sea, both cut into hexagons 120 px wide by lines of the width. */
  private MapProject givenHexagons(final int width) throws Exception {
    final BufferedImage sheet =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.dispose();
    final MapProject project =
        MapProject.newMap(
                "Redrawn",
                sheet,
                new MapPicture.DetectedMap(SIZE, List.of(), List.of()),
                List.of("Red"),
                folder)
            .project();
    project.paintArea(ISLAND, Surface.LAND, lines(width));
    for (final Surface side : Surface.values()) {
      project.drawCellBorders(
          PointCells.grid(
              project.getFiles().land().orElseThrow(),
              TerritoryGrid.Pattern.HEX_ROWS,
              120,
              Optional.of(side)),
          lines(width));
    }
    return project;
  }

  private static DrawAreas areas(final MapProject project) {
    return DrawAreas.of(project, project.getFiles(), Optional.empty());
  }

  private static List<BorderPush.Redrawn> redrawn(
      final MapProject project, final Surface side, final int width) {
    final MapFiles files = project.getFiles();
    return BorderPush.redrawn(
            BorderPush.Ground.of(areas(project), files.land().orElseThrow(), side),
            files.picture().orElseThrow(),
            lines(width))
        .parts();
  }

  private static Map<Surface, Long> counts(final MapProject project) {
    return areas(project).areas().stream()
        .collect(Collectors.groupingBy(a -> a.shown().surface(), Collectors.counting()));
  }

  private static int[] pixels(final BufferedImage image) {
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }

  private static int[] pixels(final MapProject project) {
    return pixels(project.getFiles().picture().orElseThrow());
  }

  private static boolean isLand(final MapProject project, final int x, final int y) {
    return project.getFiles().land().orElseThrow().getRaster().getSample(x, y, 0) != 0;
  }

  // whether the pixel is of the side and at least 8 px from the other
  private static boolean isDeepIn(
      final MapProject project, final Surface side, final int x, final int y) {
    for (int dy = -8; dy <= 8; dy++) {
      for (int dx = -8; dx <= 8; dx++) {
        final int nx = Math.clamp(x + dx, 0, SIZE.width - 1);
        final int ny = Math.clamp(y + dy, 0, SIZE.height - 1);
        if (isLand(project, nx, ny) != (side == Surface.LAND)) {
          return false;
        }
      }
    }
    return true;
  }

  // the line pixels deep in the side, and how many pixels of the other side and of the coast's
  // line differ
  private record Counted(int dark, int changedElsewhere) {}

  private static Counted counted(
      final MapProject project, final Surface side, final int[] before, final int[] after) {
    int dark = 0;
    int changed = 0;
    for (int y = 0; y < SIZE.height; y++) {
      for (int x = 0; x < SIZE.width; x++) {
        final int p = y * SIZE.width + x;
        if (isDeepIn(project, side, x, y)) {
          dark += MapPicture.isOpaqueDark(after[p]) ? 1 : 0;
        } else if (isLand(project, x, y) != (side == Surface.LAND)
            // the coast's line lies on the land
            || side == Surface.LAND
                && isCoast(project, x, y)
                && MapPicture.isOpaqueDark(before[p])) {
          changed += before[p] != after[p] ? 1 : 0;
        }
      }
    }
    return new Counted(dark, changed);
  }

  // a pixel beside one of the other side
  private static boolean isCoast(final MapProject project, final int x, final int y) {
    final boolean land = isLand(project, x, y);
    return x > 0 && isLand(project, x - 1, y) != land
        || x < SIZE.width - 1 && isLand(project, x + 1, y) != land
        || y > 0 && isLand(project, x, y - 1) != land
        || y < SIZE.height - 1 && isLand(project, x, y + 1) != land;
  }

  @DisplayName(
      "All borders of a side drawn wider or thinner: every area stays parted, the lines have the"
          + " new width, and the coast and the other side's lines keep their pixels")
  @ParameterizedTest(name = "{0}: {1} px to {2} px")
  @CsvSource({"LAND, 2, 5", "LAND, 5, 1", "SEA, 2, 5", "SEA, 5, 1"})
  void redrawsWiderAndThinner(final Surface side, final int from, final int to) throws Exception {
    // given
    final MapProject project = givenHexagons(from);
    final Map<Surface, Long> counts = counts(project);
    final int[] before = pixels(project);
    final Counted was = counted(project, side, before, before);

    // when
    project.redrawDrawnBorders(redrawn(project, side, to));
    final Counted now = counted(project, side, before, pixels(project));

    // then
    assertThat(counts(project)).as("as many areas on each side").isEqualTo(counts);
    assertThat(now.dark() / (double) was.dark())
        .as("line pixels of the side, by the widths")
        .isBetween(0.7 * to / from, 1.3 * to / from);
    assertThat(now.changedElsewhere()).as("the other side and the coast stay").isZero();
  }

  @DisplayName("A line that parts nothing stays as it is")
  @Test
  void keepsLineThatPartsNothing() throws Exception {
    // given a short line in the middle of a hexagon
    final MapProject project = givenHexagons(2);
    final Point middle =
        areas(project).at(new Point(450, 300)).orElseThrow().at();
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(middle.x - 8, middle.y), new Point(middle.x + 8, middle.y)),
            2,
            Color.BLACK));
    final Rectangle around = new Rectangle(middle.x - 14, middle.y - 6, 28, 12);
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final int[] line = before.getRGB(around.x, around.y, around.width, around.height, null, 0, 28);

    // when
    project.redrawDrawnBorders(redrawn(project, Surface.LAND, 6));

    // then
    final BufferedImage after = project.getFiles().picture().orElseThrow();
    assertThat(after).as("redrawn").isNotSameAs(before);
    assertThat(after.getRGB(around.x, around.y, around.width, around.height, null, 0, 28))
        .as("the line inside one area")
        .isEqualTo(line);
  }

  /** The hexagons with every pixel that is no line in a light color of its own. */
  private MapProject givenArtwork(final int width) throws Exception {
    final MapProject project = givenHexagons(width);
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final Random random = new Random(3);
    for (int y = 0; y < SIZE.height; y++) {
      for (int x = 0; x < SIZE.width; x++) {
        if (!MapPicture.isOpaqueDark(picture.getRGB(x, y))) {
          picture.setRGB(
              x,
              y,
              new Color(200 + random.nextInt(50), 150 + random.nextInt(50), 80 + random.nextInt(50))
                  .getRGB());
        }
      }
    }
    return project;
  }

  @DisplayName("On a picture with artwork only line pixels and the new lines change")
  @ParameterizedTest(name = "{0} px to {1} px")
  @CsvSource({"2, 4", "4, 1"})
  void keepsArtwork(final int from, final int to) throws Exception {
    // given
    final MapProject project = givenArtwork(from);
    final int[] before = pixels(project);

    // when
    project.redrawDrawnBorders(redrawn(project, Surface.LAND, to));
    final int[] after = pixels(project);

    // then
    int smeared = 0;
    int changed = 0;
    for (int p = 0; p < before.length; p++) {
      changed += after[p] != before[p] ? 1 : 0;
      smeared +=
          after[p] != before[p]
                  && !MapPicture.isOpaqueDark(before[p])
                  && after[p] != Color.BLACK.getRGB()
              ? 1
              : 0;
    }
    assertThat(changed).as("lines redrawn").isPositive();
    assertThat(smeared).as("pixels that were no line and got none, changed").isZero();
  }

  private static int[] with(final BufferedImage picture, final List<BorderPush.Redrawn> parts) {
    final BufferedImage copy = MapPicture.copyOf(picture);
    parts.forEach(
        part -> copy.createGraphics().drawImage(part.part(), part.at().x, part.at().y, null));
    return pixels(copy);
  }

  @DisplayName("Worked through in small parts the picture comes out as in one: no seam shows")
  @ParameterizedTest(name = "{0} px to {1} px")
  @CsvSource({"2, 5", "5, 1"})
  void leavesNoSeam(final int from, final int to) throws Exception {
    // given
    final MapProject project = givenArtwork(from);
    final MapFiles files = project.getFiles();
    final BufferedImage picture = files.picture().orElseThrow();
    final BorderPush.Ground ground =
        BorderPush.Ground.of(areas(project), files.land().orElseThrow(), Surface.LAND);

    // when
    final List<BorderPush.Redrawn> whole =
        BorderPush.redrawn(ground, picture, lines(to), 4096).parts();
    final List<BorderPush.Redrawn> parts =
        BorderPush.redrawn(ground, picture, lines(to), 128).parts();

    // then
    assertThat(parts).as("in several parts").hasSizeGreaterThan(4);
    assertThat(with(picture, parts)).as("the same pixels").isEqualTo(with(picture, whole));
  }

  @DisplayName("One undo gives the picture back, also one drawn in place, which stays the same")
  @ParameterizedTest(name = "in place: {0}")
  @CsvSource({"false", "true"})
  void undoesAsOneStep(final boolean inPlace) throws Exception {
    final long usual = MapFiles.setUndoPictureLimit(inPlace ? 1000 : MapFiles.HELD_PICTURE_FLOOR);
    try {
      // given
      final MapProject project = givenHexagons(2);
      final BufferedImage held = project.getFiles().picture().orElseThrow();
      final int[] before = pixels(project);
      final Map<Surface, Long> counts = counts(project);
      final Object step = project.currentStep();

      // when
      project.redrawDrawnBorders(redrawn(project, Surface.LAND, 5));
      final int[] after = pixels(project);
      final Map<Surface, Long> now = counts(project);
      final boolean same = project.getFiles().picture().orElseThrow() == held;
      project.undo();

      // then
      assertThat(same).as("drawn into the picture held").isEqualTo(inPlace);
      assertThat(after).as("lines redrawn").isNotEqualTo(before);
      assertThat(now).as("as many areas").isEqualTo(counts);
      if (!inPlace) {
        // in place an undo gives the step a new value, as the picture held changed
        assertThat(project.currentStep()).as("one step").isSameAs(step);
      }
      assertThat(pixels(project)).as("undone").isEqualTo(before);
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  private static DrawEditor givenDraw(final MapProject project, final List<String> told)
      throws Exception {
    final DrawEditor[] editor = new DrawEditor[1];
    SwingUtilities.invokeAndWait(
        () -> {
          editor[0] =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor[0].tell = told::add;
          editor[0].findAreas = AT_ONCE::run;
          editor[0].borders().inBackground = AT_ONCE;
          editor[0].chooseStep(DrawEditor.Step.TERRITORIES);
          editor[0].choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH);
        });
    return editor[0];
  }

  @DisplayName(
      "Draw's All redraws the step's borders in the pill's width as one step; lines so wide that"
          + " a territory would be covered are refused and said")
  @Test
  void drawRedrawsAndChecks() throws Exception {
    // given a territory 14 px across in the middle of a hexagon
    final MapProject project = givenHexagons(2);
    final long hexagons = counts(project).get(Surface.LAND);
    final Point middle = areas(project).at(new Point(450, 300)).orElseThrow().at();
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(
                new Point(middle.x - 8, middle.y - 8),
                new Point(middle.x + 8, middle.y - 8),
                new Point(middle.x + 8, middle.y + 8),
                new Point(middle.x - 8, middle.y + 8),
                new Point(middle.x - 8, middle.y - 8)),
            2,
            Color.BLACK));
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenDraw(project, told);
    final Map<Surface, Long> counts = counts(project);
    final Object step = project.currentStep();
    final int[] before = pixels(project);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.borders().chooseLineLook("Like its lines", 3);
          editor.borders().redrawAll(Surface.LAND);
        });
    final Object redrawn = project.currentStep();
    final Map<Surface, Long> now = counts(project);

    final boolean busy = project.isRedrawingBorders();
    final JRootPane root = new JRootPane();
    SwingUtilities.invokeAndWait(
        () -> {
          root.getContentPane().add(editor.page());
          editor.borders().chooseLineLook("Like its lines", 12);
          editor.borders().redrawAll(Surface.LAND);
          told.add(toast(root));
        });

    // then
    assertThat(counts.get(Surface.LAND)).as("the small one is a territory").isEqualTo(hexagons + 1);
    assertThat(redrawn).as("a step").isNotSameAs(step);
    assertThat(now).as("as many areas").isEqualTo(counts);
    assertThat(busy).as("the header's sign ended").isFalse();
    assertThat(project.currentStep()).as("the wide lines are no step").isSameAs(redrawn);
    assertThat(told)
        .as("said why")
        .containsExactly("! Not redrawn: a territory would be covered. Choose thinner lines.");
    SwingUtilities.invokeAndWait(project::undo);
    assertThat(pixels(project)).as("undone").isEqualTo(before);
  }

  /** Four lands above a coast along y 300, two sea zones below, lines 2 px; 600 x 400. */
  private static MapProject givenJagged() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = TerritoryPushTest.givenJaggedPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  /** Territories with its page in a root pane, whose toasts {@link #toast} reads. */
  private static TerritoriesEditor givenTerritories(
      final MapProject project, final JRootPane root) throws Exception {
    final TerritoriesEditor[] editor = new TerritoriesEditor[1];
    SwingUtilities.invokeAndWait(
        () -> {
          editor[0] =
              new TerritoriesEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (tool, item) -> {},
                  found -> {});
          root.getContentPane().add(editor[0].page());
          editor[0].borders().inBackground = AT_ONCE;
        });
    return editor[0];
  }

  private static String toast(final JRootPane root) {
    return Toast.shown(root.getLayeredPane())
        .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
        .orElse("");
  }

  private static int parted(final MapProject project) {
    return MapPicture.detect(project.getFiles().picture().orElseThrow()).territories().size();
  }

  @DisplayName(
      "Territories' All pressed three times, wider, thinner and the same again: the picture"
          + " parts its six territories each time, and the third says that nothing changed")
  @ParameterizedTest(name = "{0}")
  @CsvSource({"LAND", "SEA"})
  void territoriesRedrawsAgainAndAgain(final Surface side) throws Exception {
    // given
    final MapProject project = givenJagged();
    final JRootPane root = new JRootPane();
    final TerritoriesEditor editor = givenTerritories(project, root);
    final int[] before = pixels(project);
    final List<Integer> parted = new ArrayList<>();
    final List<int[]> pictures = new ArrayList<>();
    final List<String> told = new ArrayList<>();

    // when
    for (final int width : List.of(5, 1, 1)) {
      SwingUtilities.invokeAndWait(
          () -> {
            editor.borders().chooseLineLook("Black", width);
            editor.borders().redrawAll(side);
            told.add(toast(root));
          });
      parted.add(parted(project));
      pictures.add(pixels(project));
    }

    // then
    assertThat(parted).as("the territories the picture parts").containsExactly(6, 6, 6);
    assertThat(dark(pictures.get(0), 0, 400))
        .as("wider lines first")
        .isGreaterThan(dark(before, 0, 400));
    assertThat(dark(pictures.get(1), 0, 400))
        .as("then thinner ones than there were at first")
        .isLessThan(dark(before, 0, 400));
    assertThat(pictures.get(2)).as("the third changes nothing").isEqualTo(pictures.get(1));
    assertThat(told.get(1)).as("the second is a step").contains("borders redrawn");
    assertThat(told.get(2)).as("the third says so").startsWith("! Nothing redrawn");
  }

  @DisplayName("Borders drawn anew in the look they have change nothing: no parts come back")
  @ParameterizedTest(name = "{0}, {1} px")
  @CsvSource({"LAND, 3", "LAND, 4", "SEA, 3", "SEA, 4"})
  void secondRedrawChangesNothing(final Surface side, final int width) throws Exception {
    // given Draw's hexagons and Territories' map, each redrawn once
    final MapProject drawn = givenHexagons(2);
    drawn.redrawDrawnBorders(redrawn(drawn, side, width));
    final MapProject made = givenJagged();
    final List<BorderPush.Redrawn> first =
        BorderPush.redrawn(
                made.redrawGround(side), made.getFiles().picture().orElseThrow(), lines(width))
            .parts();
    made.redrawBorders(first);

    // when
    final List<BorderPush.Redrawn> inDraw = redrawn(drawn, side, width);
    final List<BorderPush.Redrawn> inTerritories =
        BorderPush.redrawn(
                made.redrawGround(side), made.getFiles().picture().orElseThrow(), lines(width))
            .parts();

    // then
    assertThat(first).as("the first redraws").isNotEmpty();
    assertThat(inDraw).as("Draw's second").isEmpty();
    assertThat(inTerritories).as("Territories' second").isEmpty();
  }

  @DisplayName(
      "Lines wider than a small territory would cover it: Territories' All is refused and says"
          + " so, no step; a little bigger one stays")
  @ParameterizedTest(name = "{0} px across: redrawn {1}")
  @CsvSource({"14, false", "24, true"})
  void refusesToCoverTerritory(final int across, final boolean redrawn) throws Exception {
    // given a square territory inside a land
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = TerritoryPushTest.givenJaggedPicture();
    final Graphics2D g = picture.createGraphics();
    g.setColor(Color.BLACK);
    g.setStroke(new java.awt.BasicStroke(2));
    g.drawRect(120, 60, across, across);
    g.dispose();
    project.loadPicture(picture, MapPicture.detect(picture));
    final JRootPane root = new JRootPane();
    final TerritoriesEditor editor = givenTerritories(project, root);
    final Object step = project.currentStep();
    final List<String> told = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.borders().chooseLineLook("Black", 12);
          editor.borders().redrawAll(Surface.LAND);
          told.add(toast(root));
        });

    // then
    assertThat(project.getFiles().polygons()).as("seven territories").hasSize(7);
    assertThat(parted(project)).as("the picture still parts them").isEqualTo(7);
    assertThat(project.currentStep() != step).as("a step").isEqualTo(redrawn);
    assertThat(told)
        .as("said")
        .containsExactly(
            redrawn
                ? "✓ Land borders redrawn"
                : "! Not redrawn: a territory would be covered. Choose thinner lines.");
  }

  @DisplayName("Lines in a color the search takes for no line would part nothing: refused")
  @Test
  void refusesLinesThatPartNothing() {
    // given
    final MapProject project = givenJagged();

    // when
    final BorderPush.Redraw redraw =
        BorderPush.redrawn(
            project.redrawGround(Surface.LAND),
            project.getFiles().picture().orElseThrow(),
            new MapPicture.LineStyle(3, Color.WHITE));

    // then
    assertThat(redraw.parts()).as("nothing to take").isEmpty();
    assertThat(redraw.refused())
        .as("why")
        .contains("two territories would run together. Choose thinner or darker lines.");
  }

  @DisplayName(
      "In place, All whose first tiles would not fit the undo steps' room is refused, the picture"
          + " as it was; with room it is a step that one undo takes back")
  @Test
  void refusesWhatCouldNotBeUndone() throws Exception {
    final long usualLimit = MapFiles.setUndoPictureLimit(1000);
    final long usualBytes = MapProject.setUndoPictureBytes(1000);
    try {
      // given
      final MapProject project = givenJagged();
      final JRootPane root = new JRootPane();
      final TerritoriesEditor editor = givenTerritories(project, root);
      final int[] before = pixels(project);
      final Object step = project.currentStep();
      final List<String> told = new ArrayList<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            editor.borders().chooseLineLook("Black", 5);
            editor.borders().redrawAll(Surface.LAND);
            told.add(toast(root));
          });
      final Object refused = project.currentStep();
      final int[] kept = pixels(project);
      MapProject.setUndoPictureBytes(usualBytes);
      SwingUtilities.invokeAndWait(() -> editor.borders().redrawAll(Surface.LAND));
      final int[] redrawn = pixels(project);
      SwingUtilities.invokeAndWait(project::undo);

      // then
      assertThat(project.getFiles().drawsInPlace()).as("drawn in place").isTrue();
      assertThat(refused).as("no step").isSameAs(step);
      assertThat(kept).as("the picture as it was").isEqualTo(before);
      assertThat(told)
          .as("said")
          .containsExactly(
              "! Not redrawn: on a map this big so many borders at once could not be undone.");
      assertThat(redrawn).as("with room: redrawn").isNotEqualTo(before);
      assertThat(pixels(project)).as("one undo gives the picture back").isEqualTo(before);
    } finally {
      MapFiles.setUndoPictureLimit(usualLimit);
      MapProject.setUndoPictureBytes(usualBytes);
    }
  }

  @DisplayName("Borders redrawn while the map changed are dropped, and said")
  @Test
  void dropsWhatTheMapOutran() throws Exception {
    // given a background that ends after a step was made
    final MapProject project = givenJagged();
    final JRootPane root = new JRootPane();
    final TerritoriesEditor editor = givenTerritories(project, root);
    final int[] before = pixels(project);
    final List<String> told = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.borders().inBackground =
              new BorderTools.Background() {
                @Override
                public <T> void run(final Callable<T> work, final Consumer<Optional<T>> done) {
                  AT_ONCE.run(
                      work,
                      result -> {
                        project.edit(game -> MapXml.withNotes(game, "A note"));
                        done.accept(result);
                      });
                }
              };
          editor.borders().chooseLineLook("Black", 5);
          editor.borders().redrawAll(Surface.LAND);
          told.add(toast(root));
        });

    // then
    assertThat(pixels(project)).as("the picture as it was").isEqualTo(before);
    assertThat(told).as("said").containsExactly("! Borders not redrawn: the map changed meanwhile.");
    assertThat(project.isRedrawingBorders()).as("the header's sign ended").isFalse();
  }

  @DisplayName(
      "Without the memory for the step's picture and a part's rasters the redraw is refused; a"
          + " picture drawn in place needs its tiles' first versions too")
  @Test
  void refusesWithoutMemory() throws Exception {
    // given
    final MapFiles files = givenHexagons(2).getFiles();
    final long pixels = (long) SIZE.width * SIZE.height;
    final long copied = pixels * 8 + (BorderPush.BYTES_PER_PIXEL + 32L) * pixels;

    // when
    final Optional<String> enough = files.whyNoRoomToRedrawBorders(copied);
    final Optional<String> short3 = files.whyNoRoomToRedrawBorders(copied - 3_000_000);
    final long usual = MapFiles.setUndoPictureLimit(1000);
    final Optional<String> inPlace;
    try {
      inPlace = files.whyNoRoomToRedrawBorders(copied);
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }

    // then
    assertThat(enough).as("just enough").isEmpty();
    assertThat(short3).as("3 MB short").get().asString().contains("about 3 MB are missing");
    assertThat(inPlace)
        .as("in place 4 bytes a pixel more")
        .get()
        .asString()
        .contains("about 3 MB are missing");
  }

  private static List<String> backups(final MapProject project) throws Exception {
    final Path tiles =
        MapFolder.backupFolderOf(project.getFolder().orElseThrow()).resolve("baseTiles");
    if (!Files.isDirectory(tiles)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(tiles)) {
      return files.map(file -> file.getFileName().toString()).sorted().toList();
    }
  }

  @DisplayName("A save after All writes only the tiles whose lines changed, each with its .bak")
  @ParameterizedTest(name = "in place: {0}")
  @CsvSource({"false", "true"})
  void savesOnlyTheTilesRedrawn(final boolean inPlace) throws Exception {
    final long usual = MapFiles.setUndoPictureLimit(inPlace ? 1000 : MapFiles.HELD_PICTURE_FLOOR);
    try {
      // given a saved map of 3 x 2 tiles, opened again; its sea zones' one line is in tile 1, 1
      final MapProject made =
          MapProject.newMap(
                  "Jagged", TerritoryPushTest.givenJaggedPicture(), List.of("Red"), folder)
              .project();
      final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
      project.holdPicture(project.getFiles().tilesPictureToDrawInto().orElseThrow());
      final Path tile = project.getFolder().orElseThrow().resolve("baseTiles/1_1.png");
      final int[] first = pixels(ImageIO.read(tile.toFile()));

      // when
      project.redrawBorders(
          BorderPush.redrawn(
                  project.redrawGround(Surface.SEA),
                  project.getFiles().picture().orElseThrow(),
                  lines(5))
              .parts());
      project.save();

      // then
      assertThat(project.getFiles().drawsInPlace()).as("drawn in place").isEqualTo(inPlace);
      assertThat(backups(project)).as("only the line's tile was written").containsExactly("1_1.png.bak");
      assertThat(pixels(ImageIO.read(tile.toFile()))).as("with the wider line").isNotEqualTo(first);
      assertThat(project.hasUnsavedChanges()).as("all saved").isFalse();
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  @DisplayName(
      "Territories' All redraws the land's borders or the sea zones': the other's and the coast"
          + " keep their pixels, the outlines stay; refused while lines drawn wait for Make"
          + " territories")
  @Test
  void territoriesRedrawsOneSide() throws Exception {
    // given
    final MapProject project = givenJagged();
    final MapFiles files = project.getFiles();
    final int[] before = pixels(project);
    final JRootPane root = new JRootPane();
    final TerritoriesEditor[] editor = {givenTerritories(project, root)};
    SwingUtilities.invokeAndWait(() -> editor[0].borders().chooseLineLook("Black", 5));

    // when
    SwingUtilities.invokeAndWait(() -> editor[0].borders().redrawAll(Surface.LAND));
    final int[] land = pixels(project);
    final MapFiles landRedrawn = project.getFiles();
    SwingUtilities.invokeAndWait(() -> editor[0].borders().redrawAll(Surface.SEA));
    final int[] both = pixels(project);
    final int parted = parted(project);
    final List<Object> steps = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          project.drawBorder(
              new MapProject.BorderLine(
                  List.of(new Point(100, 0), new Point(100, 150)), 2, Color.BLACK));
          steps.add(project.currentStep());
          editor[0].borders().chooseLineLook("Black", 1);
          editor[0].borders().redrawAll(Surface.LAND);
        });

    // then
    assertThat(dark(land, 0, 280) / (double) dark(before, 0, 280))
        .as("the land's lines 5 px for 2")
        .isBetween(2.0, 3.0);
    assertThat(changed(before, land, 292, 400)).as("the coast and the sea zones' line").isZero();
    assertThat(land).as("the land's lines redrawn").isNotEqualTo(before);
    assertThat(dark(both, 320, 400) / (double) dark(land, 320, 400))
        .as("then the sea zones' line")
        .isBetween(2.0, 3.0);
    assertThat(changed(land, both, 0, 308)).as("the coast and the land's lines").isZero();
    assertThat(landRedrawn.polygons()).as("the outlines stay").isSameAs(files.polygons());
    assertThat(parted).as("the picture still parts six").isEqualTo(6);
    assertThat(project.currentStep())
        .as("refused while a line drawn waits for Make territories")
        .isSameAs(steps.getFirst());
  }

  private static int dark(final int[] pixels, final int fromY, final int toY) {
    int dark = 0;
    for (int p = fromY * 600; p < toY * 600; p++) {
      dark += MapPicture.isOpaqueDark(pixels[p]) ? 1 : 0;
    }
    return dark;
  }

  // how many pixels of the rows differ, but for where the lands' and the sea zones' line meet
  // the coast, x 300: there the line redrawn ends
  private static int changed(final int[] one, final int[] other, final int fromY, final int toY) {
    int changed = 0;
    for (int p = fromY * 600; p < toY * 600; p++) {
      changed += one[p] != other[p] && Math.abs(p % 600 - 300) > 12 ? 1 : 0;
    }
    return changed;
  }
}
