package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import org.assertj.core.api.InstanceOfAssertFactories;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.triplea.map.data.elements.Game;
import org.triplea.util.Tuple;

/** Territories' Move borders: a push moves the picture's lines and the territories with them. */
class TerritoryPushTest {
  private static final MapPicture.LineStyle LINES = new MapPicture.LineStyle(2, Color.BLACK);
  // where the fixture's borders cross, and its coast
  private static final int MIDDLE = 300;
  private static final int ACROSS = 150;
  private static final int COAST = 300;
  private static final Color SEA = new Color(60, 110, 200);
  private static final Color LAND = new Color(235, 225, 200);

  /**
   * A 600 x 400 map with jagged lines 2 px wide: four lands, parted down x 300 and across y 150,
   * above a coast along y 300 and two sea zones parted down x 300.
   */
  static BufferedImage givenJaggedPicture() {
    final BufferedImage image = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(235, 225, 200));
    g.fillRect(0, 0, 600, 400);
    g.setColor(new Color(60, 110, 200));
    g.fillRect(0, COAST, 600, 100);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(2));
    final Random random = new Random(7);
    g.draw(jagged(random, new Point(-5, COAST), new Point(605, COAST)));
    g.draw(jagged(random, new Point(MIDDLE, -5), new Point(MIDDLE, COAST)));
    g.draw(jagged(random, new Point(-5, ACROSS), new Point(605, ACROSS)));
    g.draw(jagged(random, new Point(MIDDLE, COAST), new Point(MIDDLE, 405)));
    g.dispose();
    return image;
  }

  // every 10 px up to 5 px off the straight line, but straight where the lines cross
  private static Path2D jagged(final Random random, final Point from, final Point to) {
    final Path2D path = new Path2D.Double();
    path.moveTo(from.x, from.y);
    final int steps = (int) (from.distance(to) / 10);
    for (int i = 1; i < steps; i++) {
      final int x = from.x + (to.x - from.x) * i / steps;
      final int y = from.y + (to.y - from.y) * i / steps;
      final boolean crossing =
          Math.abs(x - MIDDLE) < 25 && (Math.abs(y - ACROSS) < 25 || Math.abs(y - COAST) < 25);
      final int off = crossing ? 0 : random.nextInt(11) - 5;
      path.lineTo(x + (from.x == to.x ? off : 0), y + (from.y == to.y ? off : 0));
    }
    path.lineTo(to.x, to.y);
    return path;
  }

  private static MapProject givenJaggedMap() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = givenJaggedPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  private static String at(final MapProject project, final int x, final int y) {
    return project.getFiles().territoryAt(x, y).orElseThrow();
  }

  private static Map<String, Set<String>> connections(final MapProject project) {
    final Map<String, Set<String>> connections = new TreeMap<>();
    MapXml.territories(project.game())
        .forEach(name -> connections.put(name, MapXml.neighbors(project.game(), name)));
    return connections;
  }

  /** A picture of the size, all of the colour, to draw black lines of the width on. */
  private static Graphics2D givenSheet(
      final BufferedImage picture, final Color ground, final int lines) {
    final Graphics2D g = picture.createGraphics();
    g.setColor(ground);
    g.fillRect(0, 0, picture.getWidth(), picture.getHeight());
    g.setStroke(new BasicStroke(lines));
    return g;
  }

  private static MapProject givenMapOf(final BufferedImage picture) {
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  // the sea pixels beside a land pixel, no line between: holes in a coast
  private static List<Point> coastHoles(final BufferedImage picture) {
    final List<Point> holes = new ArrayList<>();
    for (int y = 1; y < picture.getHeight() - 1; y++) {
      for (int x = 1; x < picture.getWidth() - 1; x++) {
        if (picture.getRGB(x, y) == SEA.getRGB()
            && List.of(
                    picture.getRGB(x - 1, y),
                    picture.getRGB(x + 1, y),
                    picture.getRGB(x, y - 1),
                    picture.getRGB(x, y + 1))
                .contains(LAND.getRGB())) {
          holes.add(new Point(x, y));
        }
      }
    }
    return holes;
  }

  private static long seaPixels(final BufferedImage picture) {
    long sea = 0;
    for (int y = 0; y < picture.getHeight(); y++) {
      for (int x = 0; x < picture.getWidth(); x++) {
        if (picture.getRGB(x, y) == SEA.getRGB()) {
          sea++;
        }
      }
    }
    return sea;
  }

  private static int areas(final BufferedImage picture) {
    return MapPicture.detect(picture).territories().size();
  }

  // the first line pixel of the row from there on, within 120 px
  private static Optional<Point> lineIn(final BufferedImage picture, final int y, final int from) {
    for (int x = from; x < from + 120; x++) {
      if (MapPicture.isBorder(picture.getRGB(x, y))) {
        return Optional.of(new Point(x, y));
      }
    }
    return Optional.empty();
  }

  @DisplayName("A push moves the line in the picture and the territories follow at once: owner,"
      + " units, PUs, center, places and connections stay, no line waits for Make territories, one"
      + " undo")
  @Test
  void pushMovesLineAndTerritories() {
    // given the land right of the middle with an owner, units, PUs and places
    final MapProject project = givenJaggedMap();
    final String left = at(project, 150, 75);
    final String right = at(project, 450, 75);
    project.addNation("Red");
    project.addUnitType("infantry", "");
    project.edit(
        g ->
            MapXml.withUnits(
                MapXml.withProduction(MapXml.withOwner(g, right, "Red"), right, 3),
                right,
                "Red",
                "infantry",
                2));
    // a wall: the two lands below touch, but nothing goes from one to the other
    final String below = at(project, 150, 225);
    final String belowRight = at(project, 450, 225);
    project.edit(g -> MapXml.withoutConnection(g, below, belowRight));
    project.editFiles(
        f ->
            f.withPlaces(
                f.places()
                    .withUnits(right, Tuple.of(List.of(new Point(320, 80)), false))
                    .withMarker(MapFiles.Marker.NAME, right, List.of(new Point(500, 40)))));
    final MapFiles before = project.getFiles();
    final Game game = project.game();
    final BufferedImage pictureBefore = before.picture().orElseThrow();
    final Map<String, Set<String>> connected = connections(project);
    final Point oldLine = lineIn(pictureBefore, 80, 280).orElseThrow();

    // when the border between them is dragged 40 px to the right, and the one below it 30 px
    final Optional<String> why =
        project.moveBorders(List.of(new Point(MIDDLE, 80), new Point(MIDDLE + 40, 80)), 60, LINES);
    final Optional<String> whyBelow =
        project.moveBorders(
            List.of(new Point(MIDDLE, 225), new Point(MIDDLE + 30, 225)), 50, LINES);

    // then
    final MapFiles after = project.getFiles();
    final BufferedImage picture = after.picture().orElseThrow();
    assertThat(why).as("moved").isEmpty();
    assertThat(whyBelow).as("the one below too").isEmpty();
    assertThat(MapPicture.isBorder(picture.getRGB(oldLine.x, oldLine.y)))
        .as("the old line is gone from the picture")
        .isFalse();
    assertThat(lineIn(picture, 80, 280))
        .as("and stands about 40 px to the right")
        .hasValueSatisfying(line -> assertThat(line.x).isBetween(MIDDLE + 30, MIDDLE + 46));
    assertThat(after.territoryAt(MIDDLE + 20, 80))
        .as("the land pushed over is the left's")
        .contains(left);
    assertThat(after.territoryAt(MIDDLE + 60, 80))
        .as("beyond the line the right's")
        .contains(right);
    assertThat(after.territoryAt(MIDDLE - 40, 80)).as("the left keeps its own").contains(left);
    assertThat(MapXml.owner(project.game(), right)).as("its owner stays").contains("Red");
    assertThat(MapXml.production(project.game(), right)).as("its PUs").isEqualTo(3);
    assertThat(MapXml.units(project.game(), right)).as("its units").hasSize(1);
    assertThat(after.centers()).as("every center stays").isEqualTo(before.centers());
    assertThat(after.places().units())
        .as("its unit place in the land it lost is found again")
        .doesNotContainKey(right);
    assertThat(after.places().markers(MapFiles.Marker.NAME).get(right))
        .as("its name's place in the land it keeps stays")
        .containsExactly(new Point(500, 40));
    assertThat(connections(project))
        .as("the connections as before, none made across the wall")
        .isEqualTo(connected);
    assertThat(project.drawnStrokes()).as("nothing left for Make territories").isEmpty();
    for (int x = 0; x < 600; x += 7) {
      for (int y = COAST - 6; y < COAST + 7; y++) {
        assertThat(picture.getRGB(x, y))
            .as("the coast does not move, at " + x + ", " + y)
            .isEqualTo(pictureBefore.getRGB(x, y));
      }
    }
    project.undo();
    project.undo();
    assertThat(project.getFiles()).as("two undos: the files as they were").isSameAs(before);
    assertThat(project.game()).as("and the game").isSameAs(game);
  }

  @DisplayName("A push over a territory's center is refused with the reason, nothing changes")
  @Test
  void pushOverCenterIsRefused() {
    // given
    final MapProject project = givenJaggedMap();
    final String right = at(project, 450, 75);
    final Point center = project.getFiles().centers().get(right);
    final MapFiles before = project.getFiles();
    final Game game = project.game();
    final Object step = project.currentStep();

    // when the border is dragged right across its center
    final Optional<String> why =
        project.moveBorders(
            List.of(new Point(MIDDLE, center.y), new Point(center.x + 20, center.y)), 90, LINES);

    // then
    assertThat(why)
        .as("refused, with the territory and why")
        .hasValueSatisfying(
            told ->
                assertThat(told)
                    .startsWith("! Not moved: " + right)
                    .contains("would lose its center"));
    assertThat(project.getFiles()).as("the files as they were").isSameAs(before);
    assertThat(project.game()).as("and the game").isSameAs(game);
    assertThat(project.currentStep()).as("no step").isSameAs(step);
  }

  /** The jagged map with a pocket of land at the coast, 40 x 28 px, a territory of its own. */
  private static MapProject givenPocket() {
    final BufferedImage picture = givenJaggedPicture();
    final Graphics2D g = picture.createGraphics();
    g.setColor(Color.BLACK);
    g.fillRect(480, 268, 2, 34);
    g.fillRect(520, 268, 2, 34);
    g.fillRect(480, 268, 42, 2);
    g.dispose();
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  @DisplayName("A push that would squeeze a small territory away against the coast is refused")
  @Test
  void pushSqueezingATerritoryAwayIsRefused() {
    // given
    final MapProject project = givenPocket();
    final String pocket = at(project, 500, 285);
    final MapFiles before = project.getFiles();

    // when its border is dragged down to the coast
    final Optional<String> why =
        project.moveBorders(List.of(new Point(500, 262), new Point(500, 296)), 45, LINES);

    // then
    assertThat(why)
        .as("refused, with the territory")
        .hasValueSatisfying(told -> assertThat(told).startsWith("! Not moved: " + pocket));
    assertThat(project.getFiles()).as("the files as they were").isSameAs(before);
    assertThat(MapXml.territories(project.game())).as("it is still there").contains(pocket);
  }

  @DisplayName("A drag on the sea moves the sea zones' border; one away from every border, or"
      + " along the coast, moves nothing and says so")
  @Test
  void pushesTheSideOfTheNearestBorder() {
    // given
    final MapProject project = givenJaggedMap();
    final String leftSea = at(project, 150, 350);
    final MapFiles before = project.getFiles();

    // when
    final Optional<String> inland =
        project.moveBorders(List.of(new Point(150, 75), new Point(170, 75)), 30, LINES);
    final Optional<String> coast =
        project.moveBorders(List.of(new Point(150, COAST), new Point(150, COAST - 30)), 30, LINES);
    final MapFiles untouched = project.getFiles();
    final Optional<String> sea =
        project.moveBorders(
            List.of(new Point(MIDDLE, 350), new Point(MIDDLE + 40, 350)), 40, LINES);

    // then
    assertThat(inland).as("no border within the circle").isPresent();
    assertThat(coast).as("the coast is no border to move").isPresent();
    assertThat(untouched).as("nothing changed by those").isSameAs(before);
    assertThat(sea).as("the sea zones' border moved").isEmpty();
    assertThat(project.getFiles().territoryAt(MIDDLE + 20, 350))
        .as("the left sea zone has the sea pushed over")
        .contains(leftSea);
    assertThat(project.pushedSide(new Point(MIDDLE, 350), 40, LINES))
        .as("the side of the border nearest")
        .contains(Surface.SEA);
    assertThat(project.pushedSide(new Point(MIDDLE, 80), 40, LINES))
        .as("on land the lands'")
        .contains(Surface.LAND);
  }

  /** A 400 x 300 map of one sea zone around an island of two lands, parted down x 200. */
  private static MapProject givenIsland() {
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(new Color(60, 110, 200));
    g.fillRect(0, 0, 400, 300);
    g.setColor(new Color(235, 225, 200));
    g.fillRect(100, 80, 200, 140);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(2));
    g.drawRect(100, 80, 200, 140);
    g.drawLine(200, 80, 200, 220);
    g.dispose();
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  // the pixels that differ, of those that count
  private static List<Point> changed(
      final BufferedImage before, final BufferedImage after, final Predicate<Point> counts) {
    final List<Point> changed = new ArrayList<>();
    for (int y = 0; y < before.getHeight(); y++) {
      for (int x = 0; x < before.getWidth(); x++) {
        final Point at = new Point(x, y);
        if (counts.test(at) && before.getRGB(x, y) != after.getRGB(x, y)) {
          changed.add(at);
        }
      }
    }
    return changed;
  }

  @DisplayName("On an island of two lands in one sea zone the border between them moves; the coast"
      + " stays")
  @Test
  void pushesABorderOnAnIsland() {
    // given the sea zone's outline around the whole island, as outlines have no holes
    final MapProject project = givenIsland();
    final String left = at(project, 150, 150);
    final String right = at(project, 250, 150);
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final Rectangle inland = new Rectangle(104, 84, 192, 132);

    // when
    final Optional<Surface> side = project.pushedSide(new Point(200, 150), 40, LINES);
    final Optional<String> why =
        project.moveBorders(List.of(new Point(200, 150), new Point(230, 150)), 40, LINES);

    // then
    final MapFiles after = project.getFiles();
    assertThat(MapXml.seaZones(project.game())).as("one sea zone around both lands").hasSize(1);
    assertThat(right).as("two lands").isNotEqualTo(left);
    assertThat(side)
        .as("the border between the lands is found under the sea zone")
        .contains(Surface.LAND);
    assertThat(why).as("moved").isEmpty();
    assertThat(after.territoryAt(215, 150)).as("the land pushed over is the left's").contains(left);
    assertThat(after.territoryAt(260, 150)).as("beyond the line the right's").contains(right);
    assertThat(lineIn(after.picture().orElseThrow(), 150, 220)).as("the line moved").isPresent();
    assertThat(changed(before, after.picture().orElseThrow(), at -> !inland.contains(at)))
        .as("the coast and the sea as they were")
        .isEmpty();
  }

  @DisplayName("Where a pushed border meets the coast the coast's line stays, push after push,"
      + " also with no sea zone behind it")
  @Test
  void coastStaysWherePushedBorderMeetsIt() {
    for (final boolean seaZones : List.of(true, false)) {
      // given
      final MapProject project = givenJaggedMap();
      if (!seaZones) {
        project.removeTerritories(List.copyOf(MapXml.seaZones(project.game())));
      }
      final String how = seaZones ? "with sea zones" : "without sea zones";
      final MapFiles before = project.getFiles();
      final BufferedImage picture = before.picture().orElseThrow();
      final List<Optional<String>> whys = new ArrayList<>();

      // when the border down x 300 is pushed to and fro just above the coast
      int x = MIDDLE;
      for (int push = 0; push < 5; push++) {
        final int to = x + (push % 2 == 0 ? 14 : -14);
        whys.add(
            project.moveBorders(
                List.of(new Point(x, COAST - 8), new Point(to, COAST - 8)), 25, LINES));
        x = to;
      }

      // then
      final MapFiles after = project.getFiles();
      final BufferedImage now = after.picture().orElseThrow();
      assertThat(whys).as("each push moved, " + how).containsOnly(Optional.<String>empty());
      assertThat(lineIn(now, COAST - 4, MIDDLE + 8))
          .as("the border meets the coast 14 px to the right, " + how)
          .hasValueSatisfying(line -> assertThat(line.x).isBetween(MIDDLE + 10, MIDDLE + 16));
      assertThat(MapPicture.isBorder(now.getRGB(MIDDLE, COAST - 4)))
          .as("and no longer where it did, " + how)
          .isFalse();
      // the coast is straight there, its line on rows 299 and 300
      assertThat(changed(picture, now, at -> at.y >= COAST - 1))
          .as("the coast's line and the sea as they were, " + how)
          .isEmpty();
      for (int at = MIDDLE - 40; at <= MIDDLE + 40; at += 4) {
        assertThat(after.territoryAt(at, COAST + 3))
            .as("no land reaches beyond the coast at x " + at + ", " + how)
            .isEqualTo(before.territoryAt(at, COAST + 3));
      }
    }
  }

  @DisplayName("A sea zones' border pushed along a round island leaves the island's coast whole,"
      + " with lines one pixel wide")
  @Test
  void roundCoastStaysWhole() {
    // given a round island of two lands between two sea zones, their border ending at its coast
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, SEA, 1);
    g.setColor(LAND);
    g.fill(new Ellipse2D.Double(130, 100, 140, 120));
    g.setColor(Color.BLACK);
    g.draw(new Ellipse2D.Double(130, 100, 140, 120));
    g.drawLine(200, 0, 200, 299);
    g.dispose();
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapPicture.LineStyle thin = new MapPicture.LineStyle(1, Color.BLACK);

    // when the sea zones' border is dragged right, just above the island
    final Optional<String> why =
        project.moveBorders(List.of(new Point(200, 96), new Point(235, 96)), 40, thin);

    // then
    final BufferedImage now = project.getFiles().picture().orElseThrow();
    assertThat(project.getFiles().polygons()).as("two lands and two sea zones").hasSize(4);
    assertThat(why).as("moved").isEmpty();
    assertThat(lineIn(now, 90, 220)).as("the sea zones' border moved").isPresent();
    assertThat(coastHoles(now)).as("sea beside land with no line between").isEmpty();
  }

  /**
   * A 400 x 300 map of three lands around a bay that ends in a tip at 250,150: the borders between
   * them end at the tip and 20 px from it on the bay's lower shore, so the land between them
   * touches the bay there and parts the land above the bay from the one below.
   */
  static BufferedImage givenBayTipPicture() {
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    final Polygon bay = new Polygon(new int[] {250, 400, 400}, new int[] {150, 90, 210}, 3);
    g.setColor(SEA);
    g.fill(bay);
    g.setColor(Color.BLACK);
    g.draw(bay);
    g.drawLine(0, 60, 250, 150);
    g.drawLine(0, 260, 270, 158);
    g.dispose();
    return picture;
  }

  @DisplayName("A push that takes the land between two others off the coast connects the two, which"
      + " now lie side by side; pushed back, they are no longer connected")
  @Test
  void pushMakesAndTakesConnections() {
    // given the land above a bay and the one below it, parted by a third at the bay's tip
    final MapProject project = givenMapOf(givenBayTipPicture());
    final String above = at(project, 300, 50);
    final String below = at(project, 300, 250);
    final Map<String, Set<String>> first = connections(project);

    // when the lower border's end is dragged up along the bay to the upper one's, then back
    final Optional<String> why =
        project.moveBorders(List.of(new Point(250, 165), new Point(250, 140)), 60, LINES);
    final Game pushed = project.game();
    final Optional<String> whyBack =
        project.moveBorders(List.of(new Point(250, 140), new Point(250, 165)), 60, LINES);

    // then
    assertThat(first.get(above)).as("at first not connected").doesNotContain(below);
    assertThat(why).as("moved").isEmpty();
    assertThat(whyBack).as("moved back").isEmpty();
    assertThat(MapXml.neighbors(pushed, above))
        .as("the land above lies along the one below, so they are connected")
        .contains(below);
    assertThat(connections(project))
        .as("pushed back, the connections are as they were")
        .isEqualTo(first);
  }

  @DisplayName("A crossing of four lands pushed as a whole stays a crossing: the lands across it"
      + " are not connected, as they meet in a corner only")
  @Test
  void pushedCrossingConnectsNone() {
    // given four lands meeting in a point
    final MapProject project = givenJaggedMap();
    final String topRight = at(project, 450, 75);
    final String bottomLeft = at(project, 150, 225);
    final Map<String, Set<String>> first = connections(project);

    // when the crossing is dragged down and left, then the border above it to the right
    final Optional<String> why =
        project.moveBorders(
            List.of(new Point(MIDDLE, ACROSS), new Point(MIDDLE - 15, ACROSS + 15)), 60, LINES);
    final Map<String, Set<String>> moved = connections(project);
    final String whose = at(project, MIDDLE - 8, ACROSS + 5);
    final Optional<String> whyAside =
        project.moveBorders(
            List.of(new Point(MIDDLE - 15, ACROSS + 5), new Point(MIDDLE + 5, ACROSS + 5)),
            25,
            LINES);

    // then
    assertThat(first.get(topRight))
        .as("not connected across the crossing")
        .doesNotContain(bottomLeft);
    assertThat(why).as("moved").isEmpty();
    assertThat(whose)
        .as("the crossing moved: the top right land has ground it left")
        .isEqualTo(topRight);
    assertThat(moved).as("the connections as they were").isEqualTo(first);
    assertThat(whyAside).as("moved aside").isEmpty();
    assertThat(connections(project)).as("and after the push aside").isEqualTo(first);
  }

  @DisplayName("A connection the map has across a crossing stays when the crossing is pushed, and"
      + " so does one of two lands a push leaves side by side by a few pixels only")
  @Test
  void pushKeepsConnectionsOfLandsThatStillMeet() {
    // given four lands meeting in a point, two across it connected by the map maker
    final MapProject crossing = givenJaggedMap();
    final String topLeft = at(crossing, 150, 75);
    final String bottomRight = at(crossing, 450, 225);
    crossing.edit(game -> MapXml.withConnection(game, topLeft, bottomRight));
    // and two lands side by side by 11 px, between two corners of three lands
    final BufferedImage picture = new BufferedImage(600, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    g.setColor(Color.BLACK);
    g.drawLine(0, 150, 599, 150);
    g.drawLine(308, 0, 308, 150);
    g.drawLine(296, 150, 296, 299);
    g.dispose();
    final MapProject project = givenMapOf(picture);
    final String above = at(project, 150, 75);
    final String below = at(project, 450, 225);
    final boolean first = MapXml.neighbors(project.game(), above).contains(below);

    // when the crossing is dragged down and partly back, and one corner towards the other
    final List<Optional<String>> whys =
        List.of(
            crossing.moveBorders(List.of(new Point(290, 150), new Point(290, 170)), 30, LINES),
            crossing.moveBorders(List.of(new Point(290, 170), new Point(290, 162)), 30, LINES),
            project.moveBorders(List.of(new Point(308, 149), new Point(300, 149)), 10, LINES));

    // then
    assertThat(whys).as("all moved").containsOnly(Optional.<String>empty());
    assertThat(MapXml.neighbors(crossing.game(), topLeft))
        .as("the connection across the crossing is the map maker's and stays")
        .contains(bottomRight);
    assertThat(first).as("the two side by side were connected").isTrue();
    assertThat(lineIn(project.getFiles().picture().orElseThrow(), 146, 290))
        .as("the corner moved towards the other: their border is shorter")
        .get()
        .extracting(at -> at.x)
        .asInstanceOf(InstanceOfAssertFactories.INTEGER)
        .isBetween(297, 303);
    assertThat(MapXml.neighbors(project.game(), above))
        .as("they still meet, so they stay connected")
        .contains(below);
  }

  @DisplayName("Two lands that a push parts at one place stay connected when they still lie side"
      + " by side elsewhere, beyond what the push reaches")
  @Test
  void pushKeepsConnectionOfLandsThatMeetElsewhere() {
    // given two lands parted down the middle, a third on their border, 20 px below the top
    final BufferedImage picture = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    g.setColor(Color.BLACK);
    g.drawLine(300, 0, 300, 399);
    g.setColor(LAND);
    g.fillRect(270, 20, 60, 140);
    g.setColor(Color.BLACK);
    g.drawRect(270, 20, 60, 140);
    g.dispose();
    final MapProject project = givenMapOf(picture);
    final String left = at(project, 100, 200);
    final String right = at(project, 500, 200);
    final String between = at(project, 300, 90);
    final boolean first = MapXml.neighbors(project.game(), left).contains(right);

    // when the third land's top is dragged up to the map's edge, over their border above it
    final Optional<String> why =
        project.moveBorders(List.of(new Point(300, 20), new Point(300, -6)), 20, LINES);

    // then
    assertThat(first).as("connected at first").isTrue();
    assertThat(why).as("moved").isEmpty();
    assertThat(at(project, 296, 4)).as("the land between reaches the top").isEqualTo(between);
    assertThat(MapXml.neighbors(project.game(), left))
        .as("they still lie side by side below the third land")
        .contains(right);
  }

  @DisplayName("A push that would squeeze away a small part of a territory of two parts is refused,"
      + " though the big part stays; a smaller push of it moves")
  @Test
  void pushSqueezingAPartAwayIsRefused() {
    // given two lands above the sea and a pocket of 14 x 12 px at the coast in the left one,
    // which is a part of the right one
    final BufferedImage picture = new BufferedImage(1500, 1200, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    g.setColor(SEA);
    g.fillRect(0, 900, 1500, 300);
    g.setColor(Color.BLACK);
    g.drawLine(0, 900, 1499, 900);
    g.drawLine(750, 0, 750, 900);
    g.drawRect(695, 886, 16, 14);
    g.dispose();
    final MapProject project = givenMapOf(picture);
    final String right = at(project, 1100, 400);
    project.mergeTerritories(right, at(project, 703, 893));
    final MapFiles before = project.getFiles();

    // when the pocket's border is dragged down to the coast, then only a little
    final Optional<String> why =
        project.moveBorders(List.of(new Point(703, 886), new Point(703, 904)), 10, LINES);
    final MapFiles refused = project.getFiles();
    final Optional<String> whyLess =
        project.moveBorders(List.of(new Point(703, 886), new Point(703, 890)), 6, LINES);

    // then
    assertThat(before.polygons().get(right)).as("the right land has two parts").hasSize(2);
    assertThat(why)
        .as("the pocket would be squeezed away")
        .contains("! Not moved: " + right + " would get too small. Push less far.");
    assertThat(refused).as("and nothing changed").isSameAs(before);
    assertThat(whyLess).as("a small push of its border moves").isEmpty();
    assertThat(project.getFiles().polygons().get(right))
        .as("and it still has two parts")
        .hasSize(2);
    assertThat(at(project, 703, 896)).as("the pocket is still the right land's").isEqualTo(right);
  }

  @DisplayName("A center the map maker put outside its territory stays where it is when the"
      + " territory's border is pushed")
  @Test
  void pushLeavesACenterOutsideItsTerritory() {
    // given a land whose center lies in the land across the crossing
    final MapProject project = givenJaggedMap();
    final String topLeft = at(project, 150, 75);
    final Point center = new Point(450, 225);
    project.setCenter(topLeft, center);

    // when its border is pushed
    final Optional<String> why =
        project.moveBorders(
            List.of(new Point(MIDDLE, 60), new Point(MIDDLE + 15, 60)), 30, LINES);

    // then
    assertThat(why).as("moved").isEmpty();
    assertThat(at(project, MIDDLE + 6, 60)).as("the land grew").isEqualTo(topLeft);
    assertThat(project.getFiles().centers().get(topLeft)).as("its center").isEqualTo(center);
  }

  @DisplayName("A territory smaller than Make territories keeps can be pushed bigger: an area that"
      + " grows to that size is not one cut in two")
  @Test
  void smallTerritoryGrows() {
    // given a land of 10 x 10 px in a big one, pushed smaller from two sides
    final BufferedImage picture = new BufferedImage(1200, 900, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    g.setColor(Color.BLACK);
    g.drawRect(600, 400, 12, 12);
    g.dispose();
    final MapProject project = givenMapOf(picture);
    final String small = at(project, 603, 403);
    final List<Optional<String>> smaller =
        List.of(
            project.moveBorders(List.of(new Point(612, 406), new Point(608, 406)), 10, LINES),
            project.moveBorders(List.of(new Point(606, 412), new Point(606, 408)), 10, LINES));
    final double before =
        OutlineCut.size(OutlineCut.areaOf(project.getFiles().polygons().get(small)));

    // when its lower border is dragged out again
    final Optional<String> why =
        project.moveBorders(List.of(new Point(606, 408), new Point(606, 414)), 10, LINES);

    // then
    assertThat(smaller).as("pushed smaller").containsOnly(Optional.<String>empty());
    assertThat(before)
        .as("smaller than a territory Make territories keeps")
        .isLessThan(MapPicture.minArea(picture));
    assertThat(why).as("moved").isEmpty();
    assertThat(OutlineCut.size(OutlineCut.areaOf(project.getFiles().polygons().get(small))))
        .as("and bigger")
        .isGreaterThan(before + 15);
  }

  @DisplayName("A border that ends in a bay's corner, or where the coast jogs, is pushed aside and"
      + " the coast stays whole")
  @Test
  void coastStaysAtABaysCorner() {
    // given two lands above the sea, their border ending in the corner of a bay that narrows to
    // a point, then one ending where the coast steps down two pixels
    final BufferedImage bay = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(bay, LAND, 2);
    final Polygon sea =
        new Polygon(
            new int[] {0, 180, 200, 220, 400, 400, 0},
            new int[] {200, 200, 150, 200, 200, 300, 300},
            7);
    g.setColor(SEA);
    g.fill(sea);
    g.setColor(Color.BLACK);
    g.draw(sea);
    g.drawLine(200, 0, 200, 150);
    g.dispose();
    final BufferedImage jog = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D j = givenSheet(jog, LAND, 2);
    j.setColor(SEA);
    j.fillRect(0, 200, 200, 100);
    j.fillRect(200, 202, 200, 98);
    j.setColor(Color.BLACK);
    j.drawPolyline(new int[] {0, 200, 200, 400}, new int[] {200, 200, 202, 202}, 4);
    j.drawLine(200, 0, 200, 200);
    j.dispose();
    for (final Tuple<BufferedImage, Integer> given :
        List.of(Tuple.of(bay, 140), Tuple.of(jog, 190))) {
      final BufferedImage picture = given.getFirst();
      final int y = given.getSecond();
      for (final int by : List.of(15, -15)) {
        final MapProject project = givenMapOf(picture);

        // when the border is dragged aside just above its end
        final Optional<String> why =
            project.moveBorders(List.of(new Point(200, y), new Point(200 + by, y)), 30, LINES);

        // then
        final BufferedImage now = project.getFiles().picture().orElseThrow();
        final String how = (picture == bay ? "bay" : "jog") + ", dragged by " + by;
        assertThat(why).as("moved, " + how).isEmpty();
        assertThat(coastHoles(now)).as("sea beside land with no line between, " + how).isEmpty();
        assertThat(seaPixels(now)).as("the sea as it was, " + how).isEqualTo(seaPixels(picture));
        assertThat(areas(now)).as("the picture's areas, " + how).isEqualTo(areas(picture));
      }
    }
  }

  /** Two lands left of a strait of 3 px of water down x 200, one right of it. */
  private static BufferedImage givenStraitPicture() {
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    g.setColor(SEA);
    g.fillRect(200, 0, 3, 300);
    g.setColor(Color.BLACK);
    g.fillRect(198, 0, 2, 300);
    g.fillRect(203, 0, 2, 300);
    g.drawLine(0, 150, 198, 150);
    g.dispose();
    return picture;
  }

  @DisplayName("A strait of a few pixels of water between two lands is no border of theirs: a drag"
      + " on it moves nothing, a land border that ends at it moves and the water stays")
  @Test
  void straitIsNoBorder() {
    // given
    final BufferedImage picture = givenStraitPicture();
    final MapProject project = givenMapOf(picture);
    final MapFiles before = project.getFiles();

    // when the strait is dragged, then the border that ends at it
    final Optional<Surface> side = project.pushedSide(new Point(201, 75), 30, LINES);
    final Optional<String> whyStrait =
        project.moveBorders(List.of(new Point(201, 75), new Point(215, 75)), 30, LINES);
    final MapFiles afterStrait = project.getFiles();
    final Optional<String> why =
        project.moveBorders(List.of(new Point(190, 150), new Point(190, 165)), 30, LINES);

    // then
    final BufferedImage now = project.getFiles().picture().orElseThrow();
    assertThat(side).as("no border at the strait").isEmpty();
    assertThat(whyStrait)
        .as("so a drag there is refused")
        .contains(
            "! Not moved: start on or beside a border between two territories or two sea zones.");
    assertThat(afterStrait).as("and nothing changed").isSameAs(before);
    assertThat(why).as("the land border moved").isEmpty();
    assertThat(project.getFiles().territoryAt(190, 158))
        .as("the land above it has the ground pushed over")
        .isEqualTo(before.territoryAt(190, 140));
    assertThat(seaPixels(now)).as("the strait's water as it was").isEqualTo(seaPixels(picture));
    assertThat(coastHoles(now)).as("sea beside land with no line between").isEmpty();
    assertThat(areas(now)).as("the picture's areas").isEqualTo(areas(picture));
  }

  @DisplayName("A border pushed up to a lake in the land beside it moves: that land goes around the"
      + " lake and stays one")
  @Test
  void pushUpToALakeMoves() {
    // given a land with a lake 40 px from its border to the land on the left
    final BufferedImage picture = new BufferedImage(600, 400, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = givenSheet(picture, LAND, 2);
    g.setColor(SEA);
    g.fill(new Ellipse2D.Double(240, 150, 120, 100));
    g.setColor(Color.BLACK);
    g.draw(new Ellipse2D.Double(240, 150, 120, 100));
    g.drawLine(200, 0, 200, 399);
    g.dispose();
    final MapProject project = givenMapOf(picture);
    final String left = at(project, 100, 200);
    final String right = at(project, 500, 200);

    // when the border is dragged onto the lake with a small Size, the push's box across the lake
    final Optional<String> why =
        project.moveBorders(List.of(new Point(200, 200), new Point(250, 200)), 20, LINES);

    // then
    final BufferedImage now = project.getFiles().picture().orElseThrow();
    assertThat(why).as("moved: the land around the lake is not cut in two").isEmpty();
    final MapFiles after = project.getFiles();
    assertThat(after.territoryAt(225, 200)).as("the left land reaches the lake").contains(left);
    assertThat(after.territoryAt(300, 120)).as("the right land above it").contains(right);
    assertThat(after.territoryAt(300, 280)).as("and below it").contains(right);
    assertThat(coastHoles(now)).as("sea beside land with no line between").isEmpty();
    assertThat(areas(now)).as("the picture's areas").isEqualTo(areas(picture));
  }

  @DisplayName("An enclave pushed as a whole moves; the land around it is not cut in two by it")
  @Test
  void pushesAnEnclaveWhole() {
    // given a land with a round one of 60 px inside it
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(new Color(235, 225, 200));
    g.fillRect(0, 0, 400, 300);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(2));
    g.drawOval(170, 120, 60, 60);
    g.dispose();
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    final String enclave = at(project, 200, 150);
    final String around = at(project, 50, 50);

    // when a wide push carries all of its border 15 px to the right
    final Optional<String> why =
        project.moveBorders(List.of(new Point(200, 150), new Point(215, 150)), 120, LINES);

    // then
    assertThat(around).as("two lands").isNotEqualTo(enclave);
    assertThat(why).as("moved").isEmpty();
    assertThat(project.getFiles().territoryAt(238, 150))
        .as("the enclave has the land it was pushed over")
        .contains(enclave);
    assertThat(project.getFiles().territoryAt(174, 150))
        .as("the land around it what it left")
        .contains(around);
    assertThat(project.getFiles().polygons().get(around))
        .as("the land around it is one outline still")
        .hasSize(1);
  }

  @DisplayName("A push that cuts a territory in two against the coast is refused")
  @Test
  void pushCuttingATerritoryInTwoIsRefused() {
    // given the land between the border across y 150 and the coast
    final MapProject project = givenJaggedMap();
    final String below = at(project, 150, 225);
    final MapFiles before = project.getFiles();

    // when that border is dragged down to the coast, left of its center
    final Optional<String> why =
        project.moveBorders(List.of(new Point(60, ACROSS), new Point(60, COAST + 10)), 30, LINES);

    // then
    assertThat(why)
        .as("refused, with the territory and why")
        .contains("! Not moved: " + below + " would be cut in two. Push less far.");
    assertThat(project.getFiles()).as("the files as they were").isSameAs(before);
  }

  @DisplayName("Small pushes cut nothing: of a straight stretch of a border, each way, and at the"
      + " map's edge")
  @Test
  void smallPushesMove() {
    for (final List<Point> path :
        List.of(
            List.of(new Point(MIDDLE, ACROSS - 12), new Point(MIDDLE + 12, ACROSS - 12)),
            List.of(new Point(MIDDLE, ACROSS - 12), new Point(MIDDLE - 12, ACROSS - 12)),
            List.of(new Point(MIDDLE - 15, ACROSS), new Point(MIDDLE - 15, ACROSS + 12)),
            List.of(new Point(596, ACROSS), new Point(596, ACROSS + 12)),
            List.of(new Point(596, ACROSS), new Point(596, ACROSS - 12)),
            List.of(new Point(3, ACROSS), new Point(3, ACROSS + 12)),
            List.of(new Point(MIDDLE, 3), new Point(MIDDLE + 12, 3)),
            List.of(new Point(MIDDLE, 397), new Point(MIDDLE - 12, 397)))) {
      // given
      final MapProject project = givenJaggedMap();

      // when
      final Optional<String> why = project.moveBorders(path, 30, LINES);

      // then
      assertThat(why).as("moved, from " + path.getFirst() + " to " + path.getLast()).isEmpty();
    }
  }

  @DisplayName("A border drawn wide pushed away from the land that grows moves: what is made anew"
      + " reaches the old outline across the line")
  @Test
  void pushOfAWideLineMoves() {
    // given four lands parted by lines 8 px wide
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(new Color(235, 225, 200));
    g.fillRect(0, 0, 400, 300);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(8));
    g.drawLine(200, 0, 200, 299);
    g.drawLine(0, 150, 400, 150);
    g.dispose();
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    final String right = at(project, 300, 75);

    // when the border down the middle is dragged left
    final Optional<String> why =
        project.moveBorders(
            List.of(new Point(200, 75), new Point(185, 75)),
            30,
            new MapPicture.LineStyle(8, Color.BLACK));

    // then
    assertThat(why).as("moved: no land is cut in two").isEmpty();
    assertThat(project.getFiles().territoryAt(194, 75))
        .as("the land on the right has what the line left")
        .contains(right);
    assertThat(project.getFiles().polygons().get(right)).as("as one outline").hasSize(1);
  }

  @DisplayName("Pushes all along a border drawn by hand, in every direction: none is refused for a"
      + " bit of the line left loose beside what is made anew")
  @Test
  void pushesAlongAHandDrawnBorderMove() {
    // given two lands parted by a border with waves and jags
    final BufferedImage picture = MapProjectTest.givenRaggedPicture(18);
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapPicture.LineStyle style = MapPicture.lineStyle(picture);
    final List<String> refused = new ArrayList<>();

    // when each stretch of it is dragged a little, each push on the map as it was
    for (int y = 10; y < 190; y += 3) {
      final Point on = lineIn(picture, y, 120).orElseThrow();
      for (final Point by :
          List.of(
              new Point(12, 0),
              new Point(-12, 0),
              new Point(0, 12),
              new Point(0, -12),
              new Point(8, 8),
              new Point(-8, -8),
              new Point(8, -9),
              new Point(-8, 9))) {
        final Optional<String> why =
            project.moveBorders(List.of(on, new Point(on.x + by.x, on.y + by.y)), 15, style);
        why.ifPresent(said -> refused.add(on + " by " + by + ": " + said));
        if (why.isEmpty()) {
          project.undo();
        }
      }
    }

    // then
    assertThat(refused).as("pushes refused").isEmpty();
  }

  @DisplayName("A push where a line drawn waits for Make territories is refused; elsewhere it"
      + " moves")
  @Test
  void pushWaitsForMakeTerritories() {
    // given a Pen line across the top right land, from its border with the top left one
    final MapProject project = givenJaggedMap();
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(MIDDLE, 70), new Point(450, 70)), 2, Color.BLACK));
    final MapFiles before = project.getFiles();

    // when the border it ends at is pushed, then one far from it
    final Optional<String> why =
        project.moveBorders(List.of(new Point(MIDDLE, 80), new Point(MIDDLE + 30, 80)), 40, LINES);
    final MapFiles refused = project.getFiles();
    final Optional<String> whyBelow =
        project.moveBorders(
            List.of(new Point(MIDDLE, 225), new Point(MIDDLE + 20, 225)), 30, LINES);

    // then
    assertThat(project.drawnStrokes()).as("the line still waits").hasSize(1);
    assertThat(why)
        .as("refused: the line would be left behind")
        .contains("! Not moved: make or undo the lines drawn there first.");
    assertThat(refused).as("nothing changed").isSameAs(before);
    assertThat(whyBelow).as("away from the line the border moves").isEmpty();
  }

  @DisplayName("A push on a big picture drawn in place: line and territories move, undo takes"
      + " both back")
  @Test
  void pushInPlace() {
    final long usual = MapFiles.setUndoPictureLimit(1000);
    try {
      // given
      final MapProject project = givenJaggedMap();
      final String left = at(project, 150, 75);
      final String right = at(project, 450, 75);
      final Point oldLine =
          lineIn(project.getFiles().picture().orElseThrow(), 80, 280).orElseThrow();

      // when
      final Optional<String> why =
          project.moveBorders(
              List.of(new Point(MIDDLE, 80), new Point(MIDDLE + 40, 80)), 60, LINES);

      // then
      final BufferedImage after = project.getFiles().picture().orElseThrow();
      assertThat(project.getFiles().drawsInPlace()).as("drawn in place").isTrue();
      assertThat(why).as("moved").isEmpty();
      assertThat(MapPicture.isBorder(after.getRGB(oldLine.x, oldLine.y)))
          .as("the old line is gone")
          .isFalse();
      assertThat(lineIn(after, 80, MIDDLE + 20)).as("a new one to the right").isPresent();
      assertThat(project.getFiles().territoryAt(MIDDLE + 20, 80)).as("the left's").contains(left);
      project.undo();
      assertThat(
              MapPicture.isBorder(
                  project.getFiles().picture().orElseThrow().getRGB(oldLine.x, oldLine.y)))
          .as("one undo shows the old line again")
          .isTrue();
      assertThat(project.getFiles().territoryAt(MIDDLE + 20, 80))
          .as("and the land is the right's again")
          .contains(right);
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  @DisplayName("The preview shows the territories' borders within the reach following the drag")
  @Test
  void previewFollowsDrag() {
    // given
    final MapProject project = givenJaggedMap();
    final BorderPush.Live live =
        new BorderPush.Live(
            project.pushGround(Surface.LAND, LINES), new Rectangle(600, 400), 40);
    final BufferedImage shown = new BufferedImage(600, 400, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = shown.createGraphics();
    g.setColor(Color.RED);
    final Point border =
        lineIn(project.getFiles().picture().orElseThrow(), 80, 280).orElseThrow();

    // when
    live.paint(g, List.of(border, new Point(border.x + 30, border.y)), 3);
    g.dispose();

    // then
    assertThat(live.count()).as("border points collected").isPositive();
    final List<Integer> dots = new ArrayList<>();
    for (int x = 0; x < 600; x++) {
      if (shown.getRGB(x, 80) != 0) {
        dots.add(x);
      }
    }
    assertThat(dots)
        .as("the border under the mouse shows about 30 px to the right, and only there")
        .isNotEmpty()
        .allSatisfy(x -> assertThat(x).isBetween(border.x + 24, border.x + 36));
    for (int x = 0; x < 600; x++) {
      assertThat(shown.getRGB(x, COAST + 1)).as("nothing drawn along the coast, x " + x).isZero();
    }
  }
}
