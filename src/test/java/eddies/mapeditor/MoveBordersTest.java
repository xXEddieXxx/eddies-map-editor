package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.swing.DefaultButtonModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import eddies.mapeditor.MapPicture.Surface;

/** Draw's Move borders: a drag pushes the borders within the reach along. */
class MoveBordersTest {
  private static final Dimension SIZE = new Dimension(900, 600);
  private static final MapPicture.LineStyle LINES = new MapPicture.LineStyle(2, Color.BLACK);
  private static final int REACH = 75;

  @TempDir Path folder;

  private MapProject givenSheet(final Color color, final MapPicture.DetectedMap found)
      throws Exception {
    final BufferedImage sheet =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(color);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.dispose();
    return MapProject.newMap("Moved", sheet, found, List.of("Red"), folder).project();
  }

  /** Land of the shape in the sea, cut into hexagons 120 px wide by lines in the picture. */
  private MapProject givenHexagons(final Shape land) throws Exception {
    return givenHexagons(land, Surface.LAND, LINES);
  }

  private MapProject givenHexagons(
      final Shape land, final Surface side, final MapPicture.LineStyle lines) throws Exception {
    final MapProject project = givenLand(land, lines);
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.HEX_ROWS,
            120,
            Optional.of(side)),
        lines);
    return project;
  }

  private MapProject givenLand(final Shape land) throws Exception {
    return givenLand(land, LINES);
  }

  private MapProject givenLand(final Shape land, final MapPicture.LineStyle lines)
      throws Exception {
    final MapProject project =
        givenSheet(MapCanvas.SEA, new MapPicture.DetectedMap(SIZE, List.of(), List.of()));
    project.paintArea(land, Surface.LAND, lines);
    return project;
  }

  private static final Shape ISLAND = new Ellipse2D.Double(60, 40, 780, 520);

  private static DrawAreas areas(final MapProject project) {
    return DrawAreas.of(project, project.getFiles(), Optional.empty());
  }

  private static BorderPush.Result push(final MapProject project, final Point... path) {
    final BorderPush.Result result =
        BorderPush.of(
            areas(project), project.getFiles(), Surface.LAND, List.of(path), REACH, LINES);
    result.push().ifPresent(project::moveBorders);
    return result;
  }

  /** A corner where three cells meet, near the point, and the three. */
  private static Point cornerNear(final DrawAreas areas, final Point near) {
    Point best = new Point();
    double least = Double.MAX_VALUE;
    for (int y = 60; y < SIZE.height - 60; y++) {
      for (int x = 60; x < SIZE.width - 60; x++) {
        if (near.distance(x, y) < least && around(areas, x, y).size() == 3) {
          least = near.distance(x, y);
          best = new Point(x, y);
        }
      }
    }
    return best;
  }

  private static java.util.Set<Integer> around(final DrawAreas areas, final int x, final int y) {
    final java.util.Set<Integer> found = new java.util.HashSet<>();
    for (final Point p :
        List.of(
            new Point(x - 1, y - 1), new Point(x + 1, y - 1), new Point(x - 1, y + 1),
            new Point(x + 1, y + 1))) {
      areas.at(p).ifPresent(a -> found.add(a.shown().number()));
    }
    return found;
  }

  private static Map<Surface, Long> counts(final MapProject project) {
    return areas(project).areas().stream()
        .collect(Collectors.groupingBy(a -> a.shown().surface(), Collectors.counting()));
  }

  private static int[] pixels(final BufferedImage image) {
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }

  private static boolean isLand(final MapProject project, final int x, final int y) {
    return project.getFiles().land().orElseThrow().getRaster().getSample(x, y, 0) != 0;
  }

  // how many pixels of the sea, or of the coast's line around it, the two pictures differ in
  private static int coastChanges(
      final MapProject project, final BufferedImage before, final BufferedImage after) {
    int changes = 0;
    for (int y = 1; y < SIZE.height - 1; y++) {
      for (int x = 1; x < SIZE.width - 1; x++) {
        final boolean atSea =
            !isLand(project, x, y)
                || !isLand(project, x - 1, y)
                || !isLand(project, x + 1, y)
                || !isLand(project, x, y - 1)
                || !isLand(project, x, y + 1);
        changes += atSea && before.getRGB(x, y) != after.getRGB(x, y) ? 1 : 0;
      }
    }
    return changes;
  }

  @DisplayName(
      "A grid's corner dragged makes one cell bigger and the two it moves into smaller; all stay,"
          + " and the coast")
  @Test
  void dragsCorner() throws Exception {
    // given
    final MapProject project = givenHexagons(ISLAND);
    final DrawAreas before = areas(project);
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final Point corner = cornerNear(before, new Point(450, 300));
    final Map<Point, Integer> sizes = new HashMap<>();
    around(before, corner.x, corner.y)
        .forEach(
            n -> sizes.put(before.areas().get(n - 1).at(), before.areas().get(n - 1).pixels()));
    // away from the middle of the first cell
    final Point grows = sizes.keySet().iterator().next();
    final double away = grows.distance(corner);
    final Point to =
        new Point(
            corner.x + (int) Math.round((corner.x - grows.x) * 40 / away),
            corner.y + (int) Math.round((corner.y - grows.y) * 40 / away));

    // when
    push(project, corner, to);

    // then
    final DrawAreas after = areas(project);
    sizes.forEach(
        (at, pixels) -> {
          final int now = after.at(at).orElseThrow().pixels();
          if (at.equals(grows)) {
            assertThat(now).as("the cell dragged bigger").isGreaterThan(pixels + 400);
          } else {
            assertThat(now).as("a neighbour smaller").isLessThan(pixels - 100);
          }
        });
    assertThat(counts(project))
        .as("as many areas, so each still one piece")
        .isEqualTo(
            before.areas().stream()
                .collect(Collectors.groupingBy(a -> a.shown().surface(), Collectors.counting())));
    assertThat(coastChanges(project, picture, project.getFiles().picture().orElseThrow()))
        .as("the sea and the coast as they were")
        .isZero();
    assertThat(cornerNear(after, to).distance(to)).as("the corner is under the mouse").isLessThan(4);
  }

  @DisplayName("Twenty pushes keep every cell, the lines' width and no line left behind")
  @Test
  void manyPushesKeepLines() throws Exception {
    // given
    final MapProject project = givenHexagons(ISLAND);
    final Map<Surface, Long> before = counts(project);
    final double usual = darkPerBorder(project);
    final java.util.Random random = new java.util.Random(7);

    // when
    int moved = 0;
    for (int i = 0; i < 20; i++) {
      final Point from = new Point(250 + random.nextInt(400), 180 + random.nextInt(240));
      final Point to =
          new Point(from.x + random.nextInt(121) - 60, from.y + random.nextInt(121) - 60);
      moved += push(project, from, to).push().isPresent() ? 1 : 0;
    }

    // then
    assertThat(moved).as("pushes taken").isGreaterThan(12);
    assertThat(counts(project)).as("as many areas").isEqualTo(before);
    assertThat(darkPerBorder(project))
        .as("line pixels per pixel of border: not thicker, no old line left")
        .isBetween(0.85 * usual, 1.15 * usual);
    assertThat(MapPicture.lineStyle(project.getFiles().picture().orElseThrow()))
        .as("in the picture's style")
        .isEqualTo(LINES);
  }

  // line pixels away from the coast per pixel where two areas meet
  private static double darkPerBorder(final MapProject project) {
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final DrawAreas areas = areas(project);
    int dark = 0;
    int border = 0;
    for (int y = 150; y < 450; y++) {
      for (int x = 200; x < 700; x++) {
        dark += MapPicture.isBorderAt(picture, new Point(x, y)) ? 1 : 0;
        final int here = areas.at(new Point(x, y)).map(a -> a.shown().number()).orElse(0);
        border +=
            here != areas.at(new Point(x + 1, y)).map(a -> a.shown().number()).orElse(0)
                    || here != areas.at(new Point(x, y + 1)).map(a -> a.shown().number()).orElse(0)
                ? 1
                : 0;
      }
    }
    return dark / (double) border;
  }

  @DisplayName("One undo brings picture and names back exactly")
  @Test
  void undoesExactly() throws Exception {
    // given a name point beside a border
    final MapProject project = givenHexagons(ISLAND);
    final Point corner = cornerNear(areas(project), new Point(450, 300));
    final Point named = new Point(corner.x - 20, corner.y + 4);
    project.editFiles(
        f -> f.withNameHints(List.of(new MapFiles.NameHint("Elba", named, Surface.LAND))));
    final DrawAreas before = areas(project);
    final MapFiles files = project.getFiles();
    final int[] picture = pixels(files.picture().orElseThrow());

    // when
    push(project, corner, new Point(corner.x + 45, corner.y));
    final MapFiles.NameHint moved = project.getFiles().nameHints().getFirst();
    final String shown = areas(project).at(moved.at()).orElseThrow().shown().name();
    project.undo();

    // then
    assertThat(before.at(named).orElseThrow().shown().name()).as("named").isEqualTo("Elba");
    assertThat(moved.at().x).as("the name moves along").isGreaterThan(named.x + 10);
    assertThat(shown).as("and stays in its area").isEqualTo("Elba");
    assertThat(project.getFiles()).as("one step").isSameAs(files);
    assertThat(pixels(project.getFiles().picture().orElseThrow()))
        .as("the picture as it was")
        .isEqualTo(picture);
  }

  @DisplayName("Near the coast and the sheet's edge borders slide along them, no sliver left")
  @Test
  void slidesAlongCoastAndEdge() throws Exception {
    // given land to the sheet's right edge, a border from its upper coast to its lower one
    final MapProject project = givenLand(new Rectangle(100, 100, 800, 400));
    for (final int x : List.of(400, 800)) {
      project.drawBorder(
          new MapProject.BorderLine(List.of(new Point(x, 98), new Point(x, 502)), 2, Color.BLACK));
    }
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(800, 300), new Point(899, 300)), 2, Color.BLACK));
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final Map<Surface, Long> counts = counts(project);

    // when pushed along the coast, at the coast out to sea, and along the sheet's edge
    push(project, new Point(400, 104), new Point(440, 104));
    push(project, new Point(890, 300), new Point(890, 340));

    // then
    final DrawAreas after = areas(project);
    final BufferedImage now = project.getFiles().picture().orElseThrow();
    assertThat(counts(project)).as("as many areas").isEqualTo(counts);
    assertThat(after.at(new Point(425, 108)).orElseThrow())
        .as("the border moved along the coast")
        .isEqualTo(after.at(new Point(200, 300)).orElseThrow());
    assertThat(after.at(new Point(896, 320)).orElseThrow())
        .as("and along the sheet's edge")
        .isEqualTo(after.at(new Point(850, 200)).orElseThrow());
    assertThat(coastChanges(project, before, now)).as("the coast stays").isZero();
  }

  @DisplayName("On a picture drawn in place a push is one step too, undone exactly")
  @Test
  void pushesInPlace() throws Exception {
    // given
    final long usual = MapFiles.setUndoPictureLimit(1000);
    try {
      final MapProject project = givenHexagons(ISLAND);
      final BufferedImage held = project.getFiles().picture().orElseThrow();
      final int[] before = pixels(held);
      final Map<Surface, Long> counts = counts(project);
      final Point corner = cornerNear(areas(project), new Point(450, 300));

      // when
      push(project, corner, new Point(corner.x + 40, corner.y));
      final int[] after = pixels(held);
      final Map<Surface, Long> now = counts(project);
      project.undo();

      // then
      assertThat(project.getFiles().picture().orElseThrow()).as("in place").isSameAs(held);
      assertThat(after).as("lines moved").isNotEqualTo(before);
      assertThat(now).as("as many areas").isEqualTo(counts);
      assertThat(pixels(held)).as("undone").isEqualTo(before);
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  /** Draw a map's grid start: land cut into hexagons by lines, a name in each. */
  private MapProject givenGridStart() throws Exception {
    final NewMapWizard.Start start =
        NewMapWizard.gridStart(
            SIZE, new GridChoice.Request(TerritoryGrid.Pattern.HEX_ROWS, 120));
    final MapProject project =
        MapProject.newMap("Moved", start.picture(), start.found(), List.of("Red"), folder)
            .project();
    project.editFiles(f -> f.withNameHints(start.names()));
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    project.holdLand(picture, MapPicture.landOf(picture));
    return project;
  }

  @DisplayName("A grid start's cells show their own names; a cell divided gets one numbered part")
  @Test
  void gridStartKeepsItsNames() throws Exception {
    // given
    final MapProject project = givenGridStart();
    final DrawAreas before = areas(project);
    final java.util.Set<String> hinted =
        project.getFiles().nameHints().stream()
            .map(MapFiles.NameHint::name)
            .collect(Collectors.toSet());

    // when a cell is divided
    final Point middle = hint(project, "B2");
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(
                new Point(middle.x - 70, middle.y - 20), new Point(middle.x + 70, middle.y - 20)),
            1,
            Color.BLACK));
    final DrawAreas after = areas(project);

    // then
    assertThat(names(before)).as("each cell by its name").isEqualTo(hinted);
    assertThat(names(after)).as("still").isEqualTo(hinted);
    assertThat(after.count(Surface.LAND))
        .as("one part more, numbered")
        .isEqualTo(before.count(Surface.LAND) + 1);
  }

  private static Point hint(final MapProject project, final String name) {
    return project.getFiles().nameHints().stream()
        .filter(h -> h.name().equals(name))
        .findFirst()
        .orElseThrow()
        .at();
  }

  @DisplayName("A grid's outlines are saved with their corners only, none at the map's corner")
  @Test
  void savesGridOutlines() throws Exception {
    // given
    final MapPicture.DetectedMap grid =
        TerritoryGrid.grid(SIZE, TerritoryGrid.Pattern.HEX_ROWS, 120);

    // when made, which saves it and opens it again
    final MapProject project = givenSheet(MapCanvas.LAND, grid);

    // then
    grid.territories()
        .forEach(
            cell ->
                assertThat(project.getFiles().polygons().get(cell.name()).getFirst().getBounds())
                    .as(cell.name())
                    .isEqualTo(cell.outlines().getFirst().getBounds()));
  }

  private static MapProject.RedrawChoices choices(final MapProject project) {
    final MapFiles from = project.getFiles();
    return RedrawDialog.content(
            project,
            from,
            from.withBordersFrom(
                from.picture().orElseThrow(), project.doneRegion().orElseThrow()))
        .choices()
        .get();
  }

  @DisplayName(
      "Two cells joined under one name, twenty pushes, then Done: they are still one territory"
          + " and every other cell its own")
  @Test
  void pushesKeepJoinedCellsOneTerritory() throws Exception {
    // given two cells apart that carry one name
    final MapProject project = givenHexagons(ISLAND);
    final DrawAreas cells = areas(project);
    final Point one = cells.at(new Point(330, 250)).orElseThrow().at();
    final Point other = cells.at(new Point(570, 350)).orElseThrow().at();
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint("Twin", one, Surface.LAND),
                    new MapFiles.NameHint("Twin", other, Surface.LAND))));
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenMoving(project, Surface.LAND, told);
    final long territories = areas(project).count(Surface.LAND);
    final java.util.Random random = new java.util.Random(11);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (int i = 0; i < 20; i++) {
            final Point from = new Point(250 + random.nextInt(400), 180 + random.nextInt(240));
            editor.bordersMoved(
                List.of(
                    from,
                    new Point(
                        from.x + random.nextInt(121) - 60, from.y + random.nextInt(121) - 60)));
          }
        });
    final DrawAreas after = areas(project);
    final Made made = done(project, editor);

    // then
    assertThat(territories)
        .as("the two cells count as one territory")
        .isEqualTo(cells.count(Surface.LAND) - 1);
    assertThat(after.count(Surface.LAND)).as("as many territories after the pushes").isEqualTo(territories);
    assertThat(after.parts(after.at(one).orElseThrow()))
        .as("Twin still has its two cells")
        .hasSize(2)
        .allMatch(a -> a.shown().name().equals("Twin"));
    assertThat(told).as("no push lost a name").noneMatch(t -> t.contains("Twin"));
    assertThat(made.land()).as("Done makes that many").isEqualTo(territories);
    assertThat(made.names()).as("Twin once").containsExactly("Twin");
  }

  @DisplayName("A grid start's border moved, then Done: every cell keeps its name, shapes taken")
  @Test
  void gridStartMovedThenDone() throws Exception {
    // given
    final MapProject project = givenGridStart();
    final List<String> names =
        project.getFiles().nameHints().stream().map(MapFiles.NameHint::name).toList();
    final Point middle = hint(project, "B2");
    final Point corner = cornerNear(areas(project), middle);
    final int before = areas(project).at(middle).orElseThrow().pixels();

    // when the corner is dragged away from B2's middle and Done takes what starts ticked
    final double away = middle.distance(corner);
    final BorderPush.Result moved =
        push(
            project,
            corner,
            new Point(
                corner.x + (int) ((corner.x - middle.x) * 40 / away),
                corner.y + (int) ((corner.y - middle.y) * 40 / away)));
    final int after = areas(project).at(middle).orElseThrow().pixels();
    final MapFiles from = project.getFiles();
    final MapFiles.Redrawn redrawn =
        from.withBordersFrom(from.picture().orElseThrow(), project.doneRegion().orElseThrow());
    final MapProject.RedrawChoices choices =
        RedrawDialog.content(project, from, redrawn).choices().get();
    project.takeRedrawn(from, redrawn, choices);

    // then
    assertThat(moved.push()).as("moved").isPresent();
    assertThat(after).as("B2 bigger").isGreaterThan(before + 300);
    assertThat(project.getFiles().polygons().keySet())
        .as("a territory per cell by its name, no other")
        .containsExactlyInAnyOrderElementsOf(names);
  }

  @DisplayName("A drag while the areas are looked for waits for them; a changed map is said")
  @Test
  void dragWaitsForAreas() throws Exception {
    // given Draw's step 2 with Move borders, searches ending when the test says
    final MapProject project = givenHexagons(ISLAND);
    final Point corner = cornerNear(areas(project), new Point(450, 300));
    final List<Point> drag = List.of(corner, new Point(corner.x + 40, corner.y));
    final List<Runnable> searches = new ArrayList<>();
    final List<String> told = new ArrayList<>();
    final List<Boolean> moved = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor.tell = told::add;
          editor.findAreas =
              (work, done) ->
                  searches.add(
                      () -> {
                        try {
                          done.accept(Optional.of(work.call()));
                        } catch (final Exception e) {
                          throw new IllegalStateException(e);
                        }
                      });
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.MOVE);
          final MapFiles files = project.getFiles();
          editor.bordersMoved(drag);
          moved.add(project.getFiles() != files);
          searches.removeFirst().run();
          moved.add(project.getFiles() != files);
          // a line drawn, the next drag waits for its search, but the map changes
          editor.commit();
          project.drawBorder(
              new MapProject.BorderLine(
                  List.of(new Point(100, 100), new Point(200, 100)), 2, Color.BLACK));
          final MapFiles lined = project.getFiles();
          editor.bordersMoved(drag);
          project.undo();
          while (!searches.isEmpty()) {
            searches.removeFirst().run();
          }
          moved.add(project.getFiles() != lined);
        });

    // then
    assertThat(moved).as("pushed once the areas were found, only the first").containsExactly(
        false, true, true);
    assertThat(told).as("the second said").containsExactly(
        "! Not moved: the map changed meanwhile. Drag again.");
  }

  @DisplayName(
      "A push waiting for its check: commit checks it at once, an undo meanwhile says nothing, and"
          + " its redo is checked again")
  @Test
  void commitUndoAndRedoConcludeCheck() throws Exception {
    // given the strip along the coast, searches ending when the test says
    final MapProject project = givenStrip();
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenMoving(project, Surface.LAND, told);
    final List<Runnable> searches = new ArrayList<>();
    final Object step = project.currentStep();
    final List<Object> steps = new ArrayList<>();
    final List<Integer> waiting = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.findAreas = (work, done) -> searches.add(() -> {
            try {
              done.accept(Optional.of(work.call()));
            } catch (final Exception e) {
              throw new IllegalStateException(e);
            }
          });
          editor.chooseMoveSize(800);
          // a push that loses the strip, concluded by commit
          editor.bordersMoved(List.of(new Point(400, 130), new Point(400, 10)));
          editor.commit();
          steps.add(project.currentStep());
          // a push that keeps it, undone before its check, then redone
          editor.chooseMoveSize(100);
          editor.bordersMoved(List.of(new Point(400, 130), new Point(400, 118)));
          final Object pushed = project.currentStep();
          project.undo();
          editor.commit();
          while (!searches.isEmpty()) {
            searches.removeFirst().run();
          }
          project.redo();
          steps.add(project.currentStep() == pushed ? "redone" : "not redone");
          waiting.add(searches.size());
          editor.commit();
          steps.add(project.currentStep() == pushed ? "kept" : "taken back");
        });

    // then
    assertThat(steps.getFirst()).as("the losing push taken back by commit").isSameAs(step);
    assertThat(steps.subList(1, 3)).as("redone, checked, kept").containsExactly("redone", "kept");
    assertThat(waiting).as("the redo's check looks for the areas").containsExactly(1);
    assertThat(told)
        .as("the losing push said, the undo not")
        .singleElement()
        .asString()
        .startsWith("! Not moved: ");
  }

  @DisplayName(
      "A press of the mouse while a push waits for its check checks it first: a losing push is"
          + " taken back, the line drawn right after it is drawn")
  @Test
  void pressChecksPushFirst() throws Exception {
    org.junit.jupiter.api.Assumptions.assumeFalse(
        java.awt.GraphicsEnvironment.isHeadless(), "Draw listens while it shows");
    // given the strip along the coast in a window, the Line chosen, searches held back
    final MapProject project = givenStrip();
    final List<String> told = new ArrayList<>();
    final List<Runnable> searches = new ArrayList<>();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final javax.swing.JFrame frame = new javax.swing.JFrame();
    final DrawEditor editor = givenShownMoving(project, map, frame, told, searches);
    final Object step = project.currentStep();
    final List<Object> base = new ArrayList<>();

    try {
      // when a losing push, then at once a press and a line
      SwingUtilities.invokeAndWait(
          () -> {
            editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE);
            editor.chooseMoveSize(800);
            editor.bordersMoved(List.of(new Point(400, 130), new Point(400, 10)));
            map.dispatchEvent(
                new java.awt.event.MouseEvent(
                    map, java.awt.event.MouseEvent.MOUSE_PRESSED, 0, 0, 10, 10, 1, false));
            base.add(project.currentStep());
            editor.drawn(List.of(new Point(600, 100), new Point(600, 500)));
          });
    } finally {
      SwingUtilities.invokeAndWait(frame::dispose);
    }

    // then
    assertThat(base).as("the push taken back before the line").containsExactly(step);
    assertThat(project.currentStep()).as("the line drawn").isNotSameAs(step);
    assertThat(told).as("why the push went").anyMatch(t -> t.startsWith("! Not moved: "));
  }

  @DisplayName("On a picture drawn in place a redone push is checked again")
  @Test
  void redoChecksInPlace() throws Exception {
    final long usual = MapFiles.setUndoPictureLimit(1000);
    try {
      // given a push on hexagons drawn in place, checked, searches held back
      final MapProject project = givenHexagons(ISLAND);
      final List<Runnable> searches = new ArrayList<>();
      final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
      final DrawEditor editor = givenShownMoving(project, map, null, new ArrayList<>(), searches);
      final Point corner = cornerNear(areas(project), new Point(450, 300));
      final List<String> progress = new ArrayList<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            editor.chooseMoveSize(100);
            editor.bordersMoved(List.of(corner, new Point(corner.x + 30, corner.y)));
            runAll(searches);
            progress.add(map.progressText());
            project.undo();
            runAll(searches);
            project.redo();
            progress.add(map.progressText());
          });

      // then
      assertThat(project.getFiles().drawsInPlace()).as("in place").isTrue();
      assertThat(progress)
          .as("checked, then checked again after the redo")
          .containsExactly("", "Checking the moved borders…");
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  private static void runAll(final List<Runnable> searches) {
    while (!searches.isEmpty()) {
      searches.removeFirst().run();
    }
  }

  /** Draw with Move borders on the map given, in a window when one is given, searches held. */
  private static DrawEditor givenShownMoving(
      final MapProject project,
      final MapView map,
      final javax.swing.JFrame frame,
      final List<String> told,
      final List<Runnable> searches)
      throws Exception {
    final DrawEditor[] editor = new DrawEditor[1];
    SwingUtilities.invokeAndWait(
        () -> {
          editor[0] =
              new DrawEditor(
                  project, map, (region, taken, dropped, failed) -> {}, () -> {},
                  new DefaultButtonModel());
          editor[0].tell = told::add;
          editor[0].findAreas =
              (work, done) ->
                  searches.add(
                      () -> {
                        try {
                          done.accept(Optional.of(work.call()));
                        } catch (final Exception e) {
                          throw new IllegalStateException(e);
                        }
                      });
          if (frame != null) {
            final javax.swing.JPanel both = new javax.swing.JPanel(new java.awt.BorderLayout());
            both.add(map);
            both.add(editor[0].page(), java.awt.BorderLayout.EAST);
            frame.add(both);
            frame.setSize(900, 600);
            frame.setVisible(true);
          }
          editor[0].chooseStep(DrawEditor.Step.TERRITORIES);
          editor[0].choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.MOVE);
        });
    SwingUtilities.invokeAndWait(() -> runAll(searches));
    return editor[0];
  }

  @DisplayName("A push's memory counts the picture's copy when it is not drawn into in place")
  @Test
  void pushCountsPictureCopy() throws Exception {
    // given free memory just enough for the push's rasters, not for them and a copy of the picture
    final MapProject project = givenHexagons(ISLAND);
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenMoving(project, Surface.LAND, told);
    final Point corner = cornerNear(areas(project), new Point(450, 300));
    final List<Point> path = List.of(corner, new Point(corner.x + 30, corner.y));
    final Rectangle box =
        BorderPush.boxOf(path, 50, LINES, new Rectangle(project.getFiles().size()));
    final long rasters = (long) BorderPush.BYTES_PER_PIXEL * box.width * box.height;
    final Object before = project.currentStep();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.freeMemory = () -> rasters + 1000;
          editor.chooseMoveSize(100);
          editor.bordersMoved(path);
        });

    // then
    assertThat(project.currentStep()).as("not taken").isSameAs(before);
    assertThat(told).as("said why").singleElement().asString().contains("not enough memory");
  }

  @DisplayName("The preview collects the borders within the reach and goes on with the drag")
  @Test
  void previewFollowsDrag() throws Exception {
    // given
    final MapProject project = givenHexagons(ISLAND);
    final DrawAreas areas = areas(project);
    final Point corner = cornerNear(areas, new Point(450, 300));
    final BorderPush.Live live =
        new BorderPush.Live(
            areas, project.getFiles().land().orElseThrow(), Surface.LAND, REACH);
    final BufferedImage shown =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = shown.createGraphics();
    g.setColor(Color.RED);

    // when
    live.paint(g, List.of(corner, new Point(corner.x + 20, corner.y)), 3);
    g.setComposite(java.awt.AlphaComposite.Clear);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.setComposite(java.awt.AlphaComposite.SrcOver);
    final List<Point> path =
        List.of(corner, new Point(corner.x + 20, corner.y), new Point(corner.x + 40, corner.y));
    live.paint(g, path, 3);
    g.dispose();

    // then
    assertThat(live.count()).as("border points").isPositive();
    assertThat(shown.getRGB(corner.x + 40, corner.y))
        .as("the corner under the mouse")
        .isEqualTo(Color.RED.getRGB());
    assertThat(shown.getRGB(corner.x, corner.y)).as("gone from where it was").isZero();
  }

  @DisplayName("Esc drops a drag of Move borders; without it the release gives the path")
  @Test
  void escapeDropsDrag() throws Exception {
    // given
    final MapProject project = givenLand(ISLAND);
    final List<List<Point>> pushed = new ArrayList<>();
    final List<Integer> previews = new ArrayList<>();

    // when dragged twice, the first dropped with Esc
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(canvas.getPreferredSize());
          canvas.push(pushed::add, REACH, (g, path) -> previews.add(path.size()));
          for (final boolean escapes : new boolean[] {true, false}) {
            mouse(canvas, java.awt.event.MouseEvent.MOUSE_PRESSED, 50);
            mouse(canvas, java.awt.event.MouseEvent.MOUSE_DRAGGED, 80);
            canvas.paint(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB).createGraphics());
            if (escapes) {
              canvas.getActionMap().get("escape").actionPerformed(null);
            }
            mouse(canvas, java.awt.event.MouseEvent.MOUSE_DRAGGED, 90);
            mouse(canvas, java.awt.event.MouseEvent.MOUSE_RELEASED, 90);
          }
        });

    // then
    assertThat(previews).as("both previewed").hasSize(2);
    assertThat(pushed).as("only the second given").hasSize(1);
  }

  private static void mouse(final MapCanvas canvas, final int id, final int x) {
    canvas.dispatchEvent(
        new java.awt.event.MouseEvent(
            canvas,
            id,
            0,
            java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
            x,
            50,
            x,
            50,
            1,
            false,
            java.awt.event.MouseEvent.BUTTON1));
  }

  /** How the cells of a random run are drawn: by Draw's Grid or as a base map's countries. */
  private enum Cells {
    LINES,
    BASE_MAP
  }

  /** Cells over one side of the island's sheet, each named. */
  private MapProject givenCells(
      final Cells cells,
      final Shape land,
      final Surface side,
      final TerritoryGrid.Pattern pattern,
      final int across,
      final MapPicture.LineStyle lines)
      throws Exception {
    final MapProject project = givenLand(land, lines);
    final BufferedImage mask = project.getFiles().land().orElseThrow();
    if (cells == Cells.LINES) {
      project.drawCellBorders(PointCells.grid(mask, pattern, across, Optional.of(side)), lines);
    } else {
      final List<MapPicture.DetectedTerritory> grid =
          TerritoryGrid.grid(SIZE, pattern, across).territories();
      final DrawEditor editor = givenMoving(project, side, new ArrayList<>());
      SwingUtilities.invokeAndWait(
          () -> {
            editor.drawAsTerritories(
                grid.stream().map(c -> "P" + c.name()).toList(),
                grid.stream().map(c -> side).toList(),
                grid.stream().map(c -> (Shape) c.outlines().getFirst()).toList());
          });
    }
    final DrawAreas areas = DrawAreas.of(project, project.getFiles(), Optional.empty());
    project.editFiles(
        f -> {
          final List<MapFiles.NameHint> named = new ArrayList<>(f.nameHints());
          areas.areas().stream()
              .filter(DrawAreas.Area::numbered)
              .forEach(a -> named.add(new MapFiles.NameHint(a.shown().name(), a.at(), a.shown().surface())));
          return f.withNameHints(named);
        });
    return project;
  }

  private static List<Point> path(final java.util.Random random, final int turns) {
    final List<Point> path = new ArrayList<>();
    path.add(new Point(40 + random.nextInt(820), 30 + random.nextInt(540)));
    for (int i = 0; i < turns; i++) {
      final Point last = path.getLast();
      path.add(
          new Point(last.x + random.nextInt(121) - 60, last.y + random.nextInt(121) - 60));
    }
    return path;
  }

  private static java.util.Set<String> names(final DrawAreas areas) {
    return areas.areas().stream()
        .filter(a -> !a.numbered())
        .map(a -> a.shown().name())
        .collect(Collectors.toSet());
  }

  /** Draw on the step of the side with Move borders, its searches at once, what it says kept. */
  private static DrawEditor givenMoving(
      final MapProject project, final Surface side, final List<String> told) throws Exception {
    final DrawEditor[] editor = new DrawEditor[1];
    run(
        () -> {
          editor[0] =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor[0].tell = told::add;
          editor[0].findAreas =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor[0].findCells =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor[0].chooseStep(
              side == Surface.LAND ? DrawEditor.Step.TERRITORIES : DrawEditor.Step.SEA_ZONES);
          editor[0].choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.MOVE);
        });
    return editor[0];
  }

  // on the Swing thread, also when already there
  private static void run(final Runnable work) throws Exception {
    if (SwingUtilities.isEventDispatchThread()) {
      work.run();
    } else {
      SwingUtilities.invokeAndWait(work);
    }
  }

  /** What Done makes: how many territories of land and of sea, and the names no numbers. */
  private record Made(long land, long sea, List<String> names) {}

  // the names Done numbers, which a reading order may give anew
  private static final java.util.regex.Pattern NUMBERED =
      java.util.regex.Pattern.compile("(Territory|Sea Zone|New territory|New sea zone)( \\d+)?");

  /**
   * What Done makes of the drawing, by its own steps (the areas found where lines were drawn, the
   * names its dialog proposes), all taken back after.
   */
  private static Made done(final MapProject project, final DrawEditor editor) {
    final Object start = project.currentStep();
    final MapFiles from = project.getFiles();
    final Optional<Rectangle> region = project.doneRegion();
    if (region.isPresent()) {
      final MapFiles.Redrawn redrawn =
          from.withBordersFrom(from.picture().orElseThrow(), region.get());
      project.takeRedrawn(
          from, redrawn, RedrawDialog.content(project, from, redrawn).choices().get());
    }
    final List<String> territories = MapXml.territories(project.game());
    final long sea = territories.stream().filter(t -> MapXml.isWater(project.game(), t)).count();
    final Made made =
        new Made(
            territories.size() - sea,
            sea,
            territories.stream().filter(t -> !NUMBERED.matcher(t).matches()).sorted().toList());
    while (project.currentStep() != start && project.canUndo()) {
      project.undo();
    }
    return made;
  }

  @DisplayName("A push that would lose a territory is taken back and forgotten, said why")
  @Test
  void takesBackLosingPush() throws Exception {
    // given a strip along the upper coast, named
    final MapProject project = givenStrip();
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenMoving(project, Surface.LAND, told);
    final Object step = project.currentStep();
    final int[] picture = pixels(project.getFiles().picture().orElseThrow());
    final List<Boolean> redo = new ArrayList<>();

    // when its lower border is pushed far over the coast, then a little
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseMoveSize(800);
          editor.bordersMoved(List.of(new Point(400, 130), new Point(400, 10)));
          redo.add(project.canRedo());
        });
    final Object after = project.currentStep();
    final int[] pictureAfter = pixels(project.getFiles().picture().orElseThrow());
    SwingUtilities.invokeAndWait(
        () -> editor.bordersMoved(List.of(new Point(400, 130), new Point(400, 118))));

    // then
    assertThat(after).as("taken back").isSameAs(step);
    assertThat(redo).as("and forgotten").containsExactly(false);
    assertThat(pictureAfter).as("the picture as it was").isEqualTo(picture);
    assertThat(told)
        .as("said why")
        .first()
        .asString()
        .startsWith("! Not moved: ")
        .endsWith("Push less far.");
    assertThat(project.currentStep()).as("a push that keeps it is taken").isNotSameAs(step);
    assertThat(told).as("without a word").hasSize(1);
  }

  /** Land with a strip along its upper coast, named Strip, between two lines. */
  private MapProject givenStrip() throws Exception {
    final MapProject project = givenLand(new Rectangle(100, 100, 700, 400));
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(
                new Point(300, 98), new Point(300, 130), new Point(500, 130), new Point(500, 98)),
            2,
            Color.BLACK));
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(new MapFiles.NameHint("Strip", new Point(400, 112), Surface.LAND))));
    return project;
  }

  @DisplayName("Random pushes over coast and middle: what Done makes stays the same")
  @ParameterizedTest(name = "{0} on {1}, lines {2} px, seed {3}")
  @CsvSource({
    "LINES, LAND, 1, 5", "LINES, LAND, 3, 6", "LINES, SEA, 3, 7", "BASE_MAP, LAND, 2, 21",
    "BASE_MAP, SEA, 5, 22", "BASE_MAP, LAND, 1, 23"
  })
  void randomPushesKeepWhatDoneMakes(
      final Cells cells, final Surface side, final int width, final int seed) throws Exception {
    // given
    final MapPicture.LineStyle lines = new MapPicture.LineStyle(width, Color.BLACK);
    final MapProject project =
        givenCells(cells, ISLAND, side, TerritoryGrid.Pattern.HEX_ROWS, 90, lines);
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenMoving(project, side, told);
    final java.util.Random random = new java.util.Random(seed);
    final Made[] made = new Made[1];
    SwingUtilities.invokeAndWait(() -> made[0] = done(project, editor));

    // when, then
    final int[] moved = new int[1];
    for (int i = 0; i < 15; i++) {
      final List<Point> path = path(random, 1 + random.nextInt(4));
      final int across = 60 + random.nextInt(300);
      final int push = i;
      SwingUtilities.invokeAndWait(
          () -> {
            final Object before = project.currentStep();
            editor.chooseMoveSize(across);
            editor.bordersMoved(path);
            if (project.currentStep() != before) {
              moved[0]++;
              final Made now = done(project, editor);
              assertThat(now).as("Done makes the same after push %d along %s", push, path)
                  .isEqualTo(made[0]);
            }
          });
    }
    assertThat(moved[0]).as("pushes taken").isGreaterThan(3);
  }

  @DisplayName("Random pushes on a grid start: Done makes every cell by its name, nothing more")
  @ParameterizedTest(name = "seed {0}")
  @ValueSource(ints = {1, 2})
  void randomPushesOnGridStart(final int seed) throws Exception {
    // given
    final MapProject project = givenGridStart();
    final List<String> names =
        project.getFiles().nameHints().stream().map(MapFiles.NameHint::name).sorted().toList();
    final DrawEditor editor = givenMoving(project, Surface.LAND, new ArrayList<>());
    final java.util.Random random = new java.util.Random(seed);
    final Made[] made = new Made[1];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (int i = 0; i < 15; i++) {
            editor.chooseMoveSize(60 + random.nextInt(300));
            editor.bordersMoved(path(random, 1 + random.nextInt(4)));
          }
          made[0] = done(project, editor);
        });

    // then
    assertThat(made[0]).as("a territory per cell").isEqualTo(new Made(names.size(), 0, names));
  }

  @DisplayName("A push is taken when memory is short only until garbage is collected")
  @Test
  void collectsBeforeRefusingPush() throws Exception {
    // given free memory low at first, plenty once collected
    final MapProject project = givenHexagons(ISLAND);
    final List<String> told = new ArrayList<>();
    final DrawEditor editor = givenMoving(project, Surface.LAND, told);
    final java.util.concurrent.atomic.AtomicInteger asked =
        new java.util.concurrent.atomic.AtomicInteger();
    final Point corner = cornerNear(areas(project), new Point(450, 300));
    final Object before = project.currentStep();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.freeMemory = () -> asked.getAndIncrement() == 0 ? 0 : Long.MAX_VALUE;
          editor.bordersMoved(List.of(corner, new Point(corner.x + 30, corner.y)));
        });

    // then
    assertThat(project.currentStep()).as("taken").isNotSameAs(before);
    assertThat(told).as("nothing said").isEmpty();
  }
}
