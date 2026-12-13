package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

final class SvgIconTest {
  private static final Offset<Double> NEAR = Offset.offset(0.02);

  /** The points of the path's lines, its curves as short lines. */
  private static List<Point2D> givenPointsOf(final String d) {
    final List<Point2D> points = new ArrayList<>();
    final double[] at = new double[6];
    for (final PathIterator i = SvgShapes.path(d).getPathIterator(null, 0.001);
        !i.isDone();
        i.next()) {
      if (i.currentSegment(at) != PathIterator.SEG_CLOSE) {
        points.add(new Point2D.Double(at[0], at[1]));
      }
    }
    return points;
  }

  private static Rectangle2D boundsOf(final List<Point2D> points) {
    final Point2D first = points.getFirst();
    final Rectangle2D bounds = new Rectangle2D.Double(first.getX(), first.getY(), 0, 0);
    points.forEach(bounds::add);
    return bounds;
  }

  /** Left, top, right and bottom of the points. */
  private static double[] edgesOf(final List<Point2D> points) {
    final Rectangle2D bounds = boundsOf(points);
    return new double[] {bounds.getMinX(), bounds.getMinY(), bounds.getMaxX(), bounds.getMaxY()};
  }

  private static Stream<Path> givenBundledIcons() throws Exception {
    final Path icons = Path.of(SvgIcon.class.getResource("icons/LICENSE").toURI()).getParent();
    try (Stream<Path> files = Files.list(icons)) {
      return files.filter(file -> file.toString().endsWith(".svg")).toList().stream();
    }
  }

  @DisplayName(
      "An arc's two flags choose among the four arcs between its ends: the center, the way"
          + " round and so its bounds")
  @ParameterizedTest(name = "large {0}, sweep {1}")
  @CsvSource({
    // from (0, 0) to (10, 10) with radius 10: large, sweep, center, bounds
    "0, 1,  0, 10,    0,   0, 10, 10",
    "1, 1, 10,  0,    0, -10, 20, 10",
    "0, 0, 10,  0,    0,   0, 10, 10",
    "1, 0,  0, 10,  -10,   0, 10, 20"
  })
  void arcFlags(
      final int large,
      final int sweep,
      final double centerX,
      final double centerY,
      final double left,
      final double top,
      final double right,
      final double bottom) {
    // when
    final List<Point2D> points =
        givenPointsOf("M0 0A10 10 0 " + large + " " + sweep + " 10 10");

    // then
    assertThat(points)
        .as("every point 10 from the center (%s, %s)", centerX, centerY)
        .allSatisfy(point -> assertThat(point.distance(centerX, centerY)).isCloseTo(10, NEAR));
    assertThat(edgesOf(points))
        .as("the arc's bounds: a quarter circle, or the three other quarters")
        .containsExactly(new double[] {left, top, right, bottom}, NEAR);
    assertThat(points.getLast().distance(10, 10)).as("ends at its end").isCloseTo(0, NEAR);
  }

  @DisplayName("Flags written without blanks, as minified files do, read as one digit each")
  @Test
  void arcFlagsWithoutBlanks() {
    // when
    final List<Point2D> points = givenPointsOf("M0 0a10 10 0 1110 10");

    // then
    assertThat(boundsOf(points).getMaxX())
        .as("the large arc round (10, 0), not a flag 11")
        .isCloseTo(20, NEAR);
    assertThat(points.getLast().distance(10, 10)).as("ends at (10, 10)").isCloseTo(0, NEAR);
  }

  @DisplayName("An arc too small to reach its end grows to a half circle, as browsers draw it")
  @Test
  void arcWithSmallRadius() {
    // when: radius 1 for ends 10 apart
    final List<Point2D> points = givenPointsOf("M0 0A1 1 0 0 1 10 0");

    // then
    final Rectangle2D bounds = boundsOf(points);
    assertThat(points)
        .as("a half circle of radius 5 round the middle")
        .allSatisfy(point -> assertThat(point.distance(5, 0)).isCloseTo(5, NEAR));
    assertThat(bounds.getMinY()).as("clockwise on screen: over the top").isCloseTo(-5, NEAR);
    assertThat(bounds.getMaxY()).as("nothing below").isCloseTo(0, NEAR);
  }

  @DisplayName("An arc of an ellipse turned by 90 degrees is as high as the ellipse was wide")
  @Test
  void arcOfTurnedEllipse() {
    // when: 10 wide and 5 high, turned, so 5 wide: its half from left to right over the top
    final List<Point2D> points = givenPointsOf("M0 0A10 5 90 0 1 10 0");

    // then
    assertThat(edgesOf(points))
        .as("the bounds of the upper half")
        .containsExactly(new double[] {0, -10, 10, 0}, NEAR);
  }

  @DisplayName(
      "Lines, relative ones, more pairs after a move and numbers without blanks between them")
  @Test
  void linesAndNumbers() {
    assertThat(givenPointsOf("m1 1 2 0 0 2z"))
        .as("pairs after a relative move are relative lines")
        .containsExactly(point(1, 1), point(3, 1), point(3, 3));
    assertThat(givenPointsOf("M1 1h4v4H1V2"))
        .as("H and V keep the other coordinate")
        .containsExactly(point(1, 1), point(5, 1), point(5, 5), point(1, 5), point(1, 2));
    assertThat(givenPointsOf("M.5.5l-.5.5,1-1"))
        .as("a second dot or a sign starts the next number")
        .containsExactly(point(.5, .5), point(0, 1), point(1, 0));
    assertThat(givenPointsOf("M1 1L3 1 3 3ZL0 0"))
        .as("after Z the path goes on from its start")
        .containsExactly(point(1, 1), point(3, 1), point(3, 3), point(0, 0));
  }

  @DisplayName("S mirrors the control point of the curve before it, also when relative")
  @Test
  void smoothCurves() {
    // given: a curve whose second control point is (5, 5), then S
    final double[] absolute = lastSegmentOf("M0 0C0 5 5 5 5 0S10 -5 10 0");
    final double[] relative = lastSegmentOf("M0 0c0 5 5 5 5 0s5 -5 5 0");
    final double[] alone = lastSegmentOf("M5 0S10 -5 10 0");

    // then
    assertThat(absolute)
        .as("the first control point is (5, 5) mirrored at (5, 0)")
        .containsExactly(5, -5, 10, -5, 10, 0);
    assertThat(relative).as("the same written relative").containsExactly(5, -5, 10, -5, 10, 0);
    assertThat(alone)
        .as("without a curve before it the point itself")
        .containsExactly(5, 0, 10, -5, 10, 0);
  }

  @DisplayName("Q is a quadratic curve to its end; T mirrors the control point before it")
  @Test
  void quadraticCurves() {
    assertThat(lastSegmentOf("M1 1q2 4 4 0"))
        .as("control point and end, relative to the start")
        .startsWith(3, 5, 5, 1);
    assertThat(lastSegmentOf("M2 12q2.5 2 5 0t5 0"))
        .as("Lucide's waves: (4.5, 14) mirrored at (7, 12)")
        .startsWith(9.5, 10, 12, 12);
    assertThat(lastSegmentOf("M2 12q2.5 2 5 0t5 0 5 0"))
        .as("a second pair goes on mirroring, down again")
        .startsWith(14.5, 14, 17, 12);
    assertThat(lastSegmentOf("M7 12T12 12"))
        .as("without a curve before it the point itself")
        .startsWith(7, 12, 12, 12);
  }

  @DisplayName("Filled, an icon has the color only where its closed lines go round an area")
  @Test
  void fillsClosedLinesOnly() {
    // given: a rectangle, and a curve between two small circles
    final Color land = new Color(0xE9DDB5);

    // when
    final BufferedImage rectangle = givenFilled("rectangle-horizontal", land);
    final BufferedImage spline = givenFilled("spline", land);

    // then
    assertThat(new Color(rectangle.getRGB(48, 48)))
        .as("the rectangle's middle has the color")
        .isEqualTo(land);
    assertThat(new Color(spline.getRGB(76, 20)))
        .as("the curve's end circle has it")
        .isEqualTo(land);
    assertThat(spline.getRGB(40, 40) >>> 24)
        .as("but not the area between the open curve's ends")
        .isZero();
  }

  /** The icon filled in the color, black lines, 96 px: four pixels a unit of its grid. */
  private static BufferedImage givenFilled(final String name, final Color fill) {
    final BufferedImage picture = new BufferedImage(96, 96, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(Color.BLACK);
    SvgIcon.of(name).orElseThrow().paintFilled(g, 96, fill);
    g.dispose();
    return picture;
  }

  @DisplayName("A path the reader does not know is refused instead of drawn wrong")
  @Test
  void refusesWhatItDoesNotRead() {
    assertThatThrownBy(() -> SvgShapes.path("M1 1X5 5"))
        .as("a letter that is no command")
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> SvgShapes.path("M1 1L5"))
        .as("a missing number")
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> SvgShapes.path("M0 0A5 5 0 2 1 10 0"))
        .as("a flag that is neither 0 nor 1")
        .isInstanceOf(IllegalArgumentException.class);
  }

  @DisplayName("An icon whose file is missing or does not read is none, so its glyph is drawn")
  @Test
  void unreadIconIsNone() {
    assertThat(SvgIcon.of("no-such-icon")).as("no file").isEmpty();
    assertThat(SvgIcon.of("does-not-read")).as("a path that does not read").isEmpty();
  }

  @DisplayName("Every bundled icon is Lucide's file as it came, reads and paints something")
  @ParameterizedTest(name = "{0}")
  @MethodSource("givenBundledIcons")
  void bundledIconsRead(final Path file) throws Exception {
    // given
    final String name = file.getFileName().toString().replace(".svg", "");
    final BufferedImage picture = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);

    // when
    final Graphics2D g = picture.createGraphics();
    SvgIcon.of(name).orElseThrow(() -> new AssertionError(name + " does not read")).paint(g, 24);
    g.dispose();

    // then
    assertThat(Files.readString(file, StandardCharsets.UTF_8))
        .as("%s keeps its licence comment", name)
        .startsWith("<!-- @license lucide-static");
    final long painted =
        Arrays.stream(picture.getRGB(0, 0, 24, 24, null, 0, 24))
            .filter(pixel -> pixel >>> 24 > 128)
            .count();
    assertThat(painted)
        .as("%s draws lines on its grid of 24, not a dot and not a blot", name)
        .isBetween(30L, 400L);
    assertThat(picture.getRGB(0, 0) >>> 24)
        .as("%s leaves the corner free, so nothing is filled by mistake", name)
        .isZero();
  }

  @DisplayName("Every drawing tool's icon is bundled")
  @Test
  void toolsHaveTheirIcons() {
    assertThat(MakerIcon.LUCIDE)
        .as("each glyph's Lucide icon reads")
        .allSatisfy((glyph, name) -> assertThat(SvgIcon.of(name)).as(name).isPresent());
  }

  private static Point2D point(final double x, final double y) {
    return new Point2D.Double(x, y);
  }

  private static double[] lastSegmentOf(final String d) {
    final double[] at = new double[6];
    for (final PathIterator i = SvgShapes.path(d).getPathIterator(null); !i.isDone(); i.next()) {
      Arrays.fill(at, 0);
      i.currentSegment(at);
    }
    return at;
  }
}
