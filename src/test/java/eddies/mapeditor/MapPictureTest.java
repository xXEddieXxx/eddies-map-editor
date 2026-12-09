package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Area;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import eddies.mapeditor.MapPicture.DetectedMap;
import eddies.mapeditor.MapPicture.DetectedTerritory;
import eddies.mapeditor.MapPicture.Neighbours;

final class MapPictureTest {
  private static final Color RED_AREA = new Color(230, 180, 180);
  private static final Color GREEN_AREA = new Color(180, 230, 180);

  /**
   * A 400x300 map: four land areas in a 2x2 grid split by black lines, a blue sea below them, and
   * in the top left area a small black ring, like a letter, around a few white pixels.
   */
  static BufferedImage givenPicture() {
    final BufferedImage image = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(230, 180, 180));
    g.fillRect(0, 0, 200, 110);
    g.setColor(new Color(180, 230, 180));
    g.fillRect(200, 0, 200, 110);
    g.setColor(new Color(240, 230, 150));
    g.fillRect(0, 110, 200, 110);
    g.setColor(new Color(210, 210, 210));
    g.fillRect(200, 110, 200, 110);
    g.setColor(new Color(60, 110, 200));
    g.fillRect(0, 220, 400, 80);
    g.setColor(Color.BLACK);
    g.fillRect(0, 109, 400, 3);
    g.fillRect(199, 0, 3, 220);
    g.fillRect(0, 219, 400, 3);
    g.fillRect(60, 40, 8, 8);
    g.setColor(Color.WHITE);
    g.fillRect(62, 42, 4, 4);
    g.dispose();
    return image;
  }

  @DisplayName("The areas between the lines become territories, the blue one a sea zone")
  @Test
  void findsTerritories() {
    final DetectedMap map = MapPicture.detect(givenPicture());

    assertThat(map.territories())
        .as("4 land areas and the sea; the white inside the small ring is too small")
        .extracting(DetectedTerritory::name)
        .containsExactly("Territory 1", "Territory 2", "Territory 3", "Territory 4", "Sea Zone 1");
    assertThat(map.territories())
        .as("only the blue area is water")
        .filteredOn(DetectedTerritory::water)
        .extracting(DetectedTerritory::name)
        .containsExactly("Sea Zone 1");
    assertThat(map.territories())
        .as("each center lies inside its outline")
        .allMatch(t -> t.outlines().get(0).contains(t.center()));
    assertThat(map.size().width).as("the picture's size").isEqualTo(400);
  }

  @DisplayName("Within a box an area wholly in it is found as in the whole picture; none outside")
  @Test
  void findsTerritoriesWithinBox() {
    // given
    final BufferedImage picture = givenPicture();
    final DetectedTerritory whole = topRightOf(MapPicture.detect(picture));

    // when
    final DetectedMap boxed =
        MapPicture.detect(picture, new Rectangle(190, 0, 210, 125), List.of());
    final DetectedMap outside =
        MapPicture.detect(picture, new Rectangle(500, 500, 10, 10), List.of());

    // then
    final DetectedTerritory found = topRightOf(boxed);
    assertThat(found.outlines().getFirst().getBounds())
        .as("the top right area's outline, in the picture's coordinates")
        .isEqualTo(whole.outlines().getFirst().getBounds());
    assertThat(found.center()).as("its center").isEqualTo(whole.center());
    assertThat(outside.territories()).as("a box beyond the picture finds nothing").isEmpty();
  }

  private static DetectedTerritory topRightOf(final DetectedMap map) {
    return map.territories().stream()
        .filter(t -> t.outlines().getFirst().contains(300, 50))
        .findFirst()
        .orElseThrow();
  }

  @DisplayName("Outlines of areas across a line meet on the line, not beside it with a gap")
  @Test
  void outlinesMeetOnTheLine() {
    for (final int lineWidth : List.of(1, 3)) {
      final List<DetectedTerritory> territories =
          MapPicture.detect(givenTwoAreas(lineWidth)).territories();

      final Rectangle left = territories.get(0).outlines().getFirst().getBounds();
      final Rectangle right = territories.get(1).outlines().getFirst().getBounds();

      assertThat(left.x + left.width)
          .as("%d px line: the left area reaches into the line at x 100", lineWidth)
          .isGreaterThanOrEqualTo(100);
      assertThat(right.x - (left.x + left.width))
          .as("%d px line: no strip of the line between the two outlines", lineWidth)
          .isLessThanOrEqualTo(1);
    }
  }

  /** Two areas of 100x100 beside each other, a black line of this width from x 100 between. */
  private static BufferedImage givenTwoAreas(final int lineWidth) {
    final BufferedImage image =
        new BufferedImage(200 + lineWidth, 100, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(230, 180, 180));
    g.fillRect(0, 0, image.getWidth(), 100);
    g.setColor(Color.BLACK);
    g.fillRect(100, 0, lineWidth, 100);
    g.dispose();
    return image;
  }

  @DisplayName("A center is inside its area, also when the area's middle is on a line")
  @Test
  void centerOffTheLine() {
    // a U on black: its mean pixel lies in the black between its arms, the row's longest run
    // ends on black pixels the U grows into
    final BufferedImage image = new BufferedImage(120, 120, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(230, 180, 180));
    g.fillRect(0, 0, 30, 120);
    g.fillRect(90, 0, 30, 120);
    g.fillRect(0, 70, 120, 50);
    g.dispose();

    final List<DetectedTerritory> territories = MapPicture.detect(image).territories();

    assertThat(territories)
        .as("each center is on a pixel of the area, not on a black line")
        .allMatch(t -> (image.getRGB(t.center().x, t.center().y) & 0xFFFFFF) != 0);
  }

  @DisplayName("The picture's lines are found as wide and in the color most of them have")
  @Test
  void findsLineStyle() {
    final MapPicture.LineStyle thick = MapPicture.lineStyle(givenPicture());
    final MapPicture.LineStyle thin = MapPicture.lineStyle(givenTwoAreas(1));

    assertThat(thick).as("3 px black lines").isEqualTo(new MapPicture.LineStyle(3, Color.BLACK));
    assertThat(thin.width()).as("a 1 px line").isEqualTo(1);
  }

  @DisplayName("A drawn line's ends go to the borders near them; one far from any is refused")
  @Test
  void snapsLineToBorders() {
    // given: the top right area is x 202-399, y 0-108, the line left of it at x 199-201
    final BufferedImage picture = givenPicture();

    // when
    final Optional<List<Point>> shortOfLine =
        MapPicture.snapToBorders(picture, List.of(new Point(210, 50), new Point(390, 50)), 12);
    final Optional<List<Point>> past =
        MapPicture.snapToBorders(picture, List.of(new Point(190, 50), new Point(390, 50)), 12);
    final Optional<List<Point>> far =
        MapPicture.snapToBorders(picture, List.of(new Point(300, 50), new Point(390, 50)), 12);

    // then
    assertThat(shortOfLine.orElseThrow().getFirst())
        .as("a start short of the line goes on to it")
        .isEqualTo(new Point(201, 50));
    assertThat(shortOfLine.orElseThrow().getLast())
        .as("an end near the picture's edge goes to it")
        .matches(end -> end.x >= 399);
    assertThat(past.orElseThrow().getFirst())
        .as("a start past the line is cut back to it")
        .isEqualTo(new Point(199, 50));
    assertThat(far).as("a start far from any border: nothing").isEmpty();
  }

  @DisplayName("A line short of a near border keeps it across a narrow area; the areas split")
  @Test
  void snapKeepsTheNearBorder() {
    // given: the yellow area is x 0-198, y 112-218, between lines at y 109-111 and y 219-221
    final BufferedImage picture = givenPicture();
    final int areasBefore = MapPicture.detect(picture).territories().size();

    // when: from 3 px below the upper line down past the lower one, as at zoom 0.1
    final List<Point> snapped =
        MapPicture.snapToBorders(
                picture, List.of(new Point(100, 115), new Point(100, 290)), 120)
            .orElseThrow();
    final Optional<List<Point>> collapsed =
        MapPicture.snapToBorders(picture, List.of(new Point(150, 111), new Point(150, 101)), 12);
    final BufferedImage drawn = givenDrawn(picture, snapped);

    // then
    assertThat(snapped.getFirst())
        .as("on to the near line, not cut to the far one")
        .isEqualTo(new Point(100, 111));
    assertThat(MapPicture.detect(drawn).territories())
        .as("the yellow area and the sea it goes on through each split in two")
        .hasSize(areasBefore + 2);
    assertThat(collapsed).as("a line left only on the border: nothing").isEmpty();
  }

  /** The picture with the line drawn into it, 3 px black, as Draw borders does. */
  private static BufferedImage givenDrawn(final BufferedImage picture, final List<Point> line) {
    final BufferedImage drawn =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = drawn.createGraphics();
    g.drawImage(picture, 0, 0, null);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(3, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    for (int i = 1; i < line.size(); i++) {
      g.drawLine(line.get(i - 1).x, line.get(i - 1).y, line.get(i).x, line.get(i).y);
    }
    g.dispose();
    return drawn;
  }

  @DisplayName("A thin grey line between white areas is a border; a pale blue area is sea")
  @Test
  void findsGreyLinesAndPaleSea() {
    // given: two white areas split by a 1 px grey line, a pale blue sea below its dark coast, as
    // in a printed map
    final BufferedImage image = new BufferedImage(200, 150, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 200, 100);
    g.setColor(new Color(221, 240, 246));
    g.fillRect(0, 100, 200, 50);
    g.setColor(new Color(160, 160, 160));
    g.fillRect(100, 0, 1, 100);
    g.setColor(new Color(60, 60, 60));
    g.fillRect(0, 100, 200, 1);
    g.dispose();

    // when
    final List<DetectedTerritory> found = MapPicture.detect(image).territories();

    // then
    assertThat(found).as("two lands and the sea").hasSize(3);
    assertThat(found).filteredOn(DetectedTerritory::water).as("the pale blue is sea").hasSize(1);
    assertThat(found)
        .filteredOn(t -> !t.water())
        .as("the land reaches the coast line")
        .allMatch(t -> t.outlines().getFirst().getBounds().getMaxY() >= 99);
  }

  @DisplayName("Where a grey area meets a white one without a line, no border is found")
  @Test
  void edgeOfTwoColorsIsNoBorder() {
    // given: a grey half and a white half, nothing drawn between them
    final BufferedImage image = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(150, 150, 150));
    g.fillRect(0, 0, 100, 100);
    g.setColor(Color.WHITE);
    g.fillRect(100, 0, 100, 100);
    g.dispose();

    // when
    final List<DetectedTerritory> found = MapPicture.detect(image).territories();

    // then
    assertThat(found).as("one area: an edge is not a line").hasSize(1);
  }

  @DisplayName("A blue river across a white area is no border")
  @Test
  void riverIsNoBorder() {
    // given: a white area with a 2 px blue river from edge to edge
    final BufferedImage image = givenWhite(200, 100);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(70, 130, 200));
    g.fillRect(100, 0, 2, 100);
    g.dispose();

    // when
    final List<DetectedTerritory> found = MapPicture.detect(image).territories();

    // then
    assertThat(found).as("one area: a colored line is not a border").hasSize(1);
  }

  @DisplayName("Grey borders give the line style, and a drawn line's end snaps to them")
  @Test
  void greyLinesStyleAndSnap() {
    // given: two white areas split by a 1 px grey line at x 100
    final BufferedImage image = givenWhite(200, 100);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(160, 160, 160));
    g.fillRect(100, 0, 1, 100);
    g.dispose();

    // when
    final MapPicture.LineStyle style = MapPicture.lineStyle(image);
    final Optional<List<Point>> snapped =
        MapPicture.snapToBorders(image, List.of(new Point(106, 50), new Point(190, 50)), 12);

    // then
    assertThat(style)
        .as("1 px, grey")
        .isEqualTo(new MapPicture.LineStyle(1, new Color(160, 160, 160)));
    assertThat(snapped.orElseThrow().getFirst())
        .as("on to the grey line")
        .isEqualTo(new Point(100, 50));
  }

  @DisplayName("The style is the lines most of the picture has: grey borders over a dark coast")
  @Test
  void styleOfTheMostLines() {
    // given: one dark coast line and four longer grey borders
    final BufferedImage image = givenWhite(400, 200);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(160, 160, 160));
    for (int x = 80; x <= 320; x += 80) {
      g.fillRect(x, 0, 1, 200);
    }
    g.setColor(new Color(60, 60, 60));
    g.fillRect(0, 100, 40, 1);
    g.dispose();

    // when
    final MapPicture.LineStyle style = MapPicture.lineStyle(image);

    // then
    assertThat(style.color()).as("the grey of the borders").isEqualTo(new Color(160, 160, 160));
  }

  @DisplayName("A smoothed black line measures as wide as it is drawn, not with its fringe")
  @Test
  void smoothedLineKeepsItsWidth() {
    // given: a 1 px black line drawn smoothed across white, slanted so its edges blend
    final BufferedImage image = givenWhite(200, 200);
    final Graphics2D g = image.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(Color.BLACK);
    for (int x = 20; x < 200; x += 40) {
      g.drawLine(x, 0, x + 30, 199);
    }
    g.dispose();

    // when
    final MapPicture.LineStyle style = MapPicture.lineStyle(image);

    // then
    assertThat(style.width())
        .as("the dark core, 1 or 2 px of a slanted line")
        .isLessThanOrEqualTo(2);
    assertThat(style.color())
        .as("dark as its core, not the grey of its smoothed edge")
        .matches(c -> c.getRed() + c.getGreen() + c.getBlue() < 3 * 64);
  }

  @DisplayName("A small island with a closed outline is found where the map has a territory's"
      + " center; an islet without one stays the sea zone's")
  @Test
  void findsSmallIslandsTheMapKnows() {
    // given: a sea on which areas under 100 pixels count as gaps, two islands of 81
    final BufferedImage sea = givenSeaWithIslands(new Point(500, 500), new Point(1500, 500));
    final Point island = new Point(505, 505);
    // and a speck of 16 pixels with a point in it
    final Graphics2D g = sea.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(1000, 200, 5, 5);
    g.setColor(Color.BLACK);
    g.drawRect(1000, 200, 5, 5);
    g.dispose();

    // when
    final DetectedMap plain = MapPicture.detect(sea);
    final DetectedMap known = MapPicture.detect(sea, List.of(island, new Point(1002, 202)));
    final DetectedMap boxed =
        MapPicture.detect(sea, new Rectangle(400, 400, 300, 300), List.of(island));

    // then
    assertThat(plain.territories()).as("too small to be told from a gap: only the sea").hasSize(1);
    assertThat(known.territories())
        .as("the island the map has a center in, and the sea; not the other islet nor the speck")
        .hasSize(2)
        .filteredOn(t -> !t.water())
        .singleElement()
        .matches(t -> t.outlines().getFirst().contains(island));
    assertThat(boxed.territories())
        .as("also within a box, eg after drawing borders")
        .anyMatch(t -> !t.water() && t.outlines().getFirst().contains(island));
  }

  static BufferedImage givenSeaWithIslands(final Point... islands) {
    final BufferedImage image = new BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(110, 170, 230));
    g.fillRect(0, 0, 2000, 1000);
    for (final Point at : islands) {
      g.setColor(Color.WHITE);
      g.fillRect(at.x, at.y, 10, 10);
      g.setColor(Color.BLACK);
      g.drawRect(at.x, at.y, 10, 10);
    }
    g.dispose();
    return image;
  }

  private static BufferedImage givenWhite(final int width, final int height) {
    final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, width, height);
    g.dispose();
    return image;
  }

  @DisplayName("Areas across a line are neighbours, diagonal ones are not")
  @Test
  void findsNeighbours() {
    final DetectedMap map = MapPicture.detect(givenPicture());

    assertThat(map.connections())
        .as("named by place: 1 top left, 2 top right, 3 bottom left, 4 bottom right")
        .extracting(MapPictureTest::pair)
        .containsExactlyInAnyOrder(
            Set.of("Territory 1", "Territory 2"),
            Set.of("Territory 1", "Territory 3"),
            Set.of("Territory 2", "Territory 4"),
            Set.of("Territory 3", "Territory 4"),
            Set.of("Territory 3", "Sea Zone 1"),
            Set.of("Territory 4", "Sea Zone 1"));
  }

  private static Set<String> pair(final Neighbours neighbours) {
    return Set.copyOf(List.of(neighbours.t1(), neighbours.t2()));
  }

  @DisplayName("A line back at its start, far from borders, is a closed loop; an open one is not")
  @Test
  void loopNeedsNoBorder() {
    // given: the green area is x 202-399, y 0-108; the loop stays 30 px off its lines
    final BufferedImage picture = givenPicture();
    final List<Point> loop =
        List.of(
            new Point(250, 30),
            new Point(350, 30),
            new Point(350, 80),
            new Point(250, 80),
            new Point(255, 36));

    // when
    final Optional<List<Point>> closed = MapPicture.snapToBorders(picture, loop, 12);
    final Optional<List<Point>> open =
        MapPicture.snapToBorders(picture, List.of(new Point(250, 30), new Point(350, 80)), 12);

    // then
    assertThat(closed.orElseThrow().getLast())
        .as("accepted, its end joined to its start")
        .isEqualTo(new Point(250, 30));
    assertThat(MapPicture.detect(givenDrawn(picture, closed.orElseThrow())).territories())
        .as("the inside becomes an area of its own")
        .hasSize(MapPicture.detect(picture).territories().size() + 1);
    assertThat(open).as("an open line far from any border: nothing").isEmpty();
  }

  /** A red area and a green one of 100x100, a black line 3 px wide from x 100 between them. */
  private static BufferedImage givenRedAndGreen() {
    final BufferedImage image = new BufferedImage(203, 100, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(RED_AREA);
    g.fillRect(0, 0, 100, 100);
    g.setColor(Color.BLACK);
    g.fillRect(100, 0, 3, 100);
    g.setColor(GREEN_AREA);
    g.fillRect(103, 0, 100, 100);
    g.dispose();
    return image;
  }

  @DisplayName("The eraser takes the line pixels under its stroke, each side's color growing in")
  @Test
  void eraserTakesLinesUnderTheStroke() {
    // given
    final BufferedImage image = givenRedAndGreen();

    // when: a stroke 9 px wide down the line, from y 20 to 60
    final BufferedImage erased =
        MapPicture.withoutLines(image, List.of(new Point(101, 20), new Point(101, 60)), 9)
            .orElseThrow();

    // then
    for (int y = 20; y <= 60; y++) {
      assertThat(new Color(erased.getRGB(100, y)))
          .as("the line's left pixel at y %d, in the color of the area left of it", y)
          .isEqualTo(RED_AREA);
      assertThat(new Color(erased.getRGB(102, y)))
          .as("the line's right pixel at y %d, in the color of the area right of it", y)
          .isEqualTo(GREEN_AREA);
      assertThat(new Color(erased.getRGB(101, y)))
          .as("the line's middle at y %d, in the color of a side", y)
          .isIn(RED_AREA, GREEN_AREA);
    }
    for (int y = 0; y < 100; y++) {
      for (int x = 0; x < 203; x++) {
        if ((x < 100 || x > 102) || y < 10 || y > 70) {
          assertThat(erased.getRGB(x, y))
              .as("no pixel off the line or away from the stroke changes: %d, %d", x, y)
              .isEqualTo(image.getRGB(x, y));
        }
      }
    }
    assertThat(new Color(image.getRGB(101, 40)))
        .as("the picture given stays as it is: the erased one is a copy")
        .isEqualTo(Color.BLACK);
  }

  @DisplayName("With a line erased the areas it parted are found as one")
  @Test
  void erasedLineJoinsAreas() {
    // given
    final BufferedImage image = givenRedAndGreen();

    // when
    final BufferedImage erased =
        MapPicture.withoutLines(image, List.of(new Point(101, 20), new Point(101, 60)), 9)
            .orElseThrow();

    // then
    assertThat(MapPicture.detect(image).territories()).as("two areas before").hasSize(2);
    assertThat(MapPicture.detect(erased).territories()).as("one area through the gap").hasSize(1);
  }

  @DisplayName("A one-pixel gap in a line parts two areas the map knows apart, as 1911's"
      + " Alsace and Champagne; without known points the area stays one")
  @Test
  void closesGapBetweenKnownAreas() {
    // given: a line with a one-pixel step that leaves a row open, as at 1911's (1868,934)
    final BufferedImage image = givenTwoChambersWithGap();
    final List<Point> known = List.of(new Point(50, 60), new Point(150, 60));

    // when
    final DetectedMap plain = MapPicture.detect(image);
    final DetectedMap knowing = MapPicture.detect(image, known);
    final DetectedMap boxed = MapPicture.detect(image, new Rectangle(0, 0, 200, 120), known);

    // then
    assertThat(plain.territories()).as("nothing tells the gap is no neck").hasSize(1);
    assertThat(knowing.territories())
        .as("each known point in an area of its own")
        .hasSize(2)
        .allMatch(
            t -> known.stream().filter(p -> t.outlines().getFirst().contains(p)).count() == 1);
    assertThat(knowing.connections()).as("the two are neighbours").hasSize(1);
    assertThat(boxed.territories()).as("also within a box, eg after drawing borders").hasSize(2);
  }

  @DisplayName("A gap erased on purpose, wider than one pixel, stays open between known areas")
  @Test
  void erasedGapStaysOpen() {
    // given: a 1 px line with 3 px erased, as the eraser's narrowest band leaves it
    final BufferedImage image = givenTwoChambersWithGap();
    final Graphics2D g = image.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(99, 0, 3, 120);
    g.setColor(Color.BLACK);
    g.fillRect(0, 0, 200, 2);
    g.fillRect(0, 118, 200, 2);
    g.fillRect(100, 0, 1, 58);
    g.fillRect(100, 61, 1, 59);
    g.dispose();

    // when
    final DetectedMap found =
        MapPicture.detect(image, List.of(new Point(50, 60), new Point(150, 60)));

    // then
    assertThat(found.territories()).as("one area through the erased gap").hasSize(1);
  }

  @DisplayName("An island whose coast line was partly erased stays apart from its sea zone where"
      + " the map knows both; a river or a lake on land is no sea zone")
  @Test
  void erasedCoastKeepsIslandApart() {
    // given: a sea with an island, its east coast line erased as the eraser does, into white
    final BufferedImage image = new BufferedImage(200, 120, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(110, 160, 220));
    g.fillRect(0, 0, 200, 120);
    g.setColor(Color.BLACK);
    g.drawRect(0, 0, 199, 119);
    g.drawRect(40, 30, 60, 60);
    g.setColor(Color.WHITE);
    g.fillRect(41, 31, 60, 59);
    // and a river across the island, and a lake without a line in it
    g.setColor(new Color(110, 160, 220));
    g.fillRect(41, 60, 60, 2);
    g.fillRect(75, 35, 10, 10);
    g.dispose();
    final Point island = new Point(60, 45);
    final Point sea = new Point(160, 60);

    // when
    final DetectedMap found = MapPicture.detect(image, List.of(island, sea));

    // then
    assertThat(found.territories())
        .as("the island, whole across its river and round its lake, and the sea")
        .hasSize(2)
        .anyMatch(t -> !t.water() && t.outlines().getFirst().contains(new Point(60, 75)))
        .anyMatch(t -> t.water() && t.outlines().getFirst().contains(sea));
  }

  private static BufferedImage givenTwoChambersWithGap() {
    final BufferedImage image = new BufferedImage(200, 120, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 200, 120);
    g.setColor(Color.BLACK);
    g.fillRect(0, 0, 200, 2);
    g.fillRect(0, 118, 200, 2);
    g.fillRect(0, 0, 2, 120);
    g.fillRect(198, 0, 2, 120);
    // the line steps one pixel left, and its row 60 is left white
    g.fillRect(100, 0, 2, 60);
    g.fillRect(99, 61, 2, 59);
    g.dispose();
    return image;
  }

  @DisplayName("An eraser stroke over no line changes nothing")
  @Test
  void eraserOffTheLinesErasesNothing() {
    // given
    final BufferedImage image = givenRedAndGreen();

    // when
    final Optional<BufferedImage> erased =
        MapPicture.withoutLines(image, List.of(new Point(30, 20), new Point(60, 60)), 9);

    // then
    assertThat(erased).as("no line under the stroke").isEmpty();
  }

  @DisplayName("A line between land and sea is the land's: its coast")
  @Test
  void coastLineIsLand() {
    // given land left of x 100, sea right of it, a 3 px line between
    final BufferedImage picture = givenCoast();

    // when
    final BufferedImage land = MapPicture.landOf(picture);

    // then
    assertThat(land.getRaster().getSample(50, 20, 0)).as("land").isEqualTo(1);
    assertThat(land.getRaster().getSample(101, 20, 0)).as("the line's outer pixel").isEqualTo(1);
    assertThat(land.getRaster().getSample(110, 20, 0)).as("the sea").isZero();
  }

  /** Land 0..99, a 3 px black line 99..101, sea from 102, 200 x 40. */
  private static BufferedImage givenCoast() {
    final BufferedImage picture = new BufferedImage(200, 40, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(MapCanvas.LAND);
    g.fillRect(0, 0, 100, 40);
    g.setColor(MapCanvas.SEA);
    g.fillRect(100, 0, 100, 40);
    g.setColor(Color.BLACK);
    g.fillRect(99, 0, 3, 40);
    g.dispose();
    return picture;
  }

  @DisplayName("Sea painted over an island with a 3 px coast leaves no dark pixel")
  @Test
  void seaOverIslandLeavesNoCoast() {
    // given an island with a 3 px coast line in the sea
    final BufferedImage picture = new BufferedImage(120, 120, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, 120, 120);
    g.setColor(MapCanvas.LAND);
    g.fillOval(30, 30, 60, 60);
    g.setColor(Color.BLACK);
    g.setStroke(new BasicStroke(3));
    g.drawOval(30, 30, 60, 60);
    g.dispose();
    final BufferedImage before = MapPicture.landOf(picture);

    // when all of it is painted sea
    final Rectangle all = new Rectangle(0, 0, 120, 120);
    final BufferedImage after = MapPicture.withPainted(before, all, MapPicture.Surface.SEA);
    MapPicture.paintSurface(
        picture, new Point(), before, after, all, new MapPicture.LineStyle(2, Color.BLACK));

    // then
    final long dark =
        java.util.stream.IntStream.range(0, 120 * 120)
            .filter(p -> MapPicture.isBorder(picture.getRGB(p % 120, p / 120)))
            .count();
    assertThat(dark).as("no ring of the old coast in the sea").isZero();
  }

  @DisplayName("Land painted past a coast takes its line, not a border's end nor a line inland")
  @Test
  void paintedPastCoastKeepsOtherLines() {
    // given land above a 3 px coast (rows 50 to 52), sea below; a border down to the coast at
    // x 99 to 101; a line along the coast inland, rows 47 and 48, land between it and the coast
    final BufferedImage picture = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(MapCanvas.LAND);
    g.fillRect(0, 0, 200, 50);
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 53, 200, 47);
    g.setColor(Color.BLACK);
    g.fillRect(0, 50, 200, 3);
    g.fillRect(99, 0, 3, 53);
    g.fillRect(140, 47, 50, 2);
    g.dispose();
    final BufferedImage before = MapPicture.landOf(picture);

    // when land is painted below the coast
    final Rectangle brush = new Rectangle(0, 53, 200, 30);
    final BufferedImage after = MapPicture.withPainted(before, brush, MapPicture.Surface.LAND);
    MapPicture.paintSurface(
        picture, new Point(), before, after, brush, new MapPicture.LineStyle(2, Color.BLACK));

    // then
    assertThat(picture.getRGB(50, 51)).as("the old coast is land now").isEqualTo(
        MapCanvas.LAND.getRGB());
    assertThat(picture.getRGB(100, 48)).as("the border keeps its end").isEqualTo(
        Color.BLACK.getRGB());
    assertThat(picture.getRGB(160, 48)).as("the line along the coast stays").isEqualTo(
        Color.BLACK.getRGB());
  }

  @DisplayName("A pick runs through a gap wider than its gaps, and not with gaps as wide as it")
  @Test
  void picksAcrossWiderGapsOnlyWhenAsked() {
    // given a line down the middle, open for 6 px
    final BufferedImage picture = new BufferedImage(100, 60, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 100, 60);
    g.setColor(Color.BLACK);
    g.fillRect(49, 0, 2, 25);
    g.fillRect(49, 31, 2, 29);
    g.dispose();

    // when
    final MapPicture.Picked usual =
        MapPicture.pickedArea(picture, new Point(10, 10), 30, Long.MAX_VALUE).orElseThrow();
    final MapPicture.Picked closed =
        MapPicture.pickedArea(picture, new Point(10, 10), 30, 6, Long.MAX_VALUE).orElseThrow();

    // then
    assertThat(usual.area().contains(80.5, 10.5)).as("through the 6 px gap at first").isTrue();
    assertThat(closed.area().contains(80.5, 10.5)).as("not with gaps of 6").isFalse();
    assertThat(closed.area().contains(20.5, 50.5)).as("its own side whole").isTrue();
  }

  @DisplayName("A pick takes the area of the clicked color within the tolerance, not through a gap")
  @Test
  void picksAreaByColor() {
    // given
    final BufferedImage picture = givenTwoAreasWithGap();

    // when
    final MapPicture.Picked loose =
        MapPicture.pickedArea(picture, new Point(5, 30), 30, Long.MAX_VALUE).orElseThrow();
    final MapPicture.Picked strict =
        MapPicture.pickedArea(picture, new Point(5, 30), 10, Long.MAX_VALUE).orElseThrow();
    final Optional<MapPicture.Picked> sea =
        MapPicture.pickedArea(picture, new Point(5, 30), 30, 100);

    // then
    assertThat(loose.area().contains(15.5, 5.5))
        .as("a shade 15 off the clicked color is taken with tolerance 30")
        .isTrue();
    assertThat(strict.area().contains(15.5, 5.5)).as("but not with tolerance 10").isFalse();
    assertThat(loose.area().contains(60.5, 30.5))
        .as("the area of the same color beyond the line is not reached through its 1 px gap")
        .isFalse();
    assertThat(loose.area().contains(49.5, 10.5))
        .as("the area grows into the line up to its middle")
        .isTrue();
    assertThat(loose.area().contains(50.5, 10.5))
        .as("and leaves the other half to the area beyond it")
        .isFalse();
    assertThat(sea.orElseThrow().pixels())
        .as("past the most pixels it stops")
        .isGreaterThan(100);
    assertThat(sea.orElseThrow().area().isEmpty()).as("with no area").isTrue();
  }

  @DisplayName("A pick fills its holes, and an odd line's middle pixel goes only to the left area")
  @Test
  void picksWithHolesFilledAndSharedMiddle() {
    // given 100x60: two colors either side of a black line 3 px wide at x 49 to 51, a black
    // ring like a letter in the left one
    final BufferedImage image = new BufferedImage(100, 60, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(200, 120, 120));
    g.fillRect(0, 0, 49, 60);
    g.setColor(new Color(120, 200, 120));
    g.fillRect(52, 0, 48, 60);
    g.setColor(Color.BLACK);
    g.fillRect(49, 0, 3, 60);
    g.drawRect(15, 20, 10, 10);
    g.dispose();

    // when
    final Area left =
        MapPicture.pickedArea(image, new Point(5, 5), 30, Long.MAX_VALUE).orElseThrow().area();
    final Area right =
        MapPicture.pickedArea(image, new Point(80, 5), 30, Long.MAX_VALUE).orElseThrow().area();

    // then
    assertThat(left.contains(20.5, 25.5)).as("inside the ring: the hole filled").isTrue();
    assertThat(left.contains(50.5, 30.5)).as("the line's middle pixel the left area's").isTrue();
    assertThat(right.contains(50.5, 30.5)).as("not the right one's too").isFalse();
    assertThat(right.contains(51.5, 30.5)).as("which takes its own half").isTrue();
  }

  /**
   * 100x60: one color left and right of a black line 2 px wide at x 49 and 50, which has a gap of
   * one pixel at y 30; a block of a shade 15 off at the top edge, x 10 to 19.
   */
  private static BufferedImage givenTwoAreasWithGap() {
    final BufferedImage image = new BufferedImage(100, 60, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(new Color(200, 120, 120));
    g.fillRect(0, 0, 100, 60);
    g.setColor(new Color(215, 120, 120));
    g.fillRect(10, 0, 10, 10);
    g.setColor(Color.BLACK);
    g.fillRect(49, 0, 2, 30);
    g.fillRect(49, 31, 2, 29);
    g.dispose();
    return image;
  }
}
