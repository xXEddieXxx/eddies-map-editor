package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eddies.mapeditor.MapPicture.LineStyle;
import eddies.mapeditor.MapPicture.Surface;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.geom.Area;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.DefaultButtonModel;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Rough lines and arcs: how they run between the clicked points, and what Done makes of them. */
final class LineShapeTest {
  private static final LineStyle LINES = new LineStyle(2, Color.BLACK);

  @TempDir Path folder;

  @DisplayName(
      "A rough line runs unbroken through every clicked point, off the straight line, and is the"
          + " same again for the same points")
  @Test
  void roughLineIsConnectedAndRepeats() {
    // given
    final List<Point> clicked = List.of(new Point(40, 60), new Point(300, 90), new Point(420, 300));

    // when
    final List<Point> line = LineShape.ROUGHER.through(clicked);

    // then
    assertThat(line.getFirst()).as("it starts at the first click").isEqualTo(clicked.getFirst());
    assertThat(line.getLast()).as("and ends at the last").isEqualTo(clicked.getLast());
    assertThat(line).as("through the corner clicked between").contains(clicked.get(1));
    assertThat(longestStep(line)).as("no gap: its points a few pixels apart").isLessThan(8);
    assertThat(farthestFrom(clicked, line))
        .as("rough: it leaves the straight line by some pixels")
        .isGreaterThan(4);
    assertThat(LineShape.ROUGHER.through(clicked))
        .as("the same line for the same points, eg in the preview and when drawn")
        .isEqualTo(line);
    assertThat(farthestFrom(clicked, LineShape.ROUGHEST.through(clicked)))
        .as("a rougher grade goes farther to the side")
        .isGreaterThan(farthestFrom(clicked, line));
    assertThat(LineShape.STRAIGHT.through(clicked))
        .as("a straight one as clicked")
        .isEqualTo(clicked);
  }

  @DisplayName(
      "A rough line stays in a band around the straight line, narrower where another clicked"
          + " piece is near, so its pieces never cross")
  @Test
  void roughLineStaysInItsBand() {
    // given: a wide line, and a hairpin whose two long pieces are 12 px apart
    final List<Point> wide = List.of(new Point(40, 60), new Point(500, 90), new Point(420, 380));
    final List<Point> hairpin =
        List.of(new Point(50, 50), new Point(400, 50), new Point(400, 62), new Point(50, 62));
    // and a closed star with sharp corners
    final List<Point> star = new ArrayList<>();
    for (int corner = 0; corner <= 10; corner++) {
      final double angle = Math.PI * corner / 5;
      final int radius = corner % 2 == 0 ? 200 : 110;
      star.add(
          new Point(
              300 + (int) Math.round(radius * Math.cos(angle)),
              300 + (int) Math.round(radius * Math.sin(angle))));
    }
    // and a spike whose two pieces meet at 8 degrees, the middle between them along y 280
    final Point tip = new Point(400, 280);
    final List<Point> spike = List.of(new Point(100, 300), tip, new Point(100, 260));

    for (final LineShape grade :
        List.of(LineShape.ROUGH, LineShape.ROUGHER, LineShape.ROUGHEST)) {
      // when
      final List<Point> narrow = grade.through(hairpin);
      final List<Point> pointed = grade.through(spike);

      // then
      assertThat(farthestFrom(wide, grade.through(wide)))
          .as("%s: within its band of %s px", grade, grade.band())
          .isLessThanOrEqualTo(grade.band() + 1);
      assertThat(narrow)
          .as("%s: each long piece keeps to its half of the 12 px between them", grade)
          .allMatch(p -> p.y >= 44 && p.y <= 68)
          .noneMatch(p -> p.x < 390 && p.y > 55 && p.y < 57);
      assertThat(crossings(narrow)).as("%s: the hairpin never crosses itself", grade).isZero();
      assertThat(crossings(grade.through(star)))
          .as("%s: nor does a star, whose pieces meet at sharp corners", grade)
          .isZero();
      assertThat(pointed.subList(0, pointed.indexOf(tip)))
          .as("%s: toward a sharp corner a piece keeps to its side of the middle", grade)
          .allMatch(p -> p.y >= 280);
      assertThat(pointed.subList(pointed.indexOf(tip), pointed.size()))
          .as("%s: and so does the piece after the corner", grade)
          .allMatch(p -> p.y <= 280);
    }
  }

  @DisplayName(
      "An arc runs from the first point to the second on a circle, bent to the third point's side"
          + " and as far as it is from them, at most a half circle")
  @Test
  void arcBendsToTheSide() {
    // given
    final Point from = new Point(100, 200);
    final Point to = new Point(300, 200);

    // when
    final List<Point> arc = LineShape.ARC.through(List.of(from, to, new Point(180, 150)));
    final List<Point> other = LineShape.ARC.through(List.of(from, to, new Point(180, 250)));
    final List<Point> most = LineShape.ARC.through(List.of(from, to, new Point(200, -500)));

    // then
    assertThat(List.of(arc.getFirst(), arc.getLast()))
        .as("from end to end")
        .containsExactly(from, to);
    assertThat(longestStep(arc)).as("no gap").isLessThan(8);
    assertThatThrownBy(() -> arc.add(from))
        .as("as a straight or rough line, it is not to be changed by who gets it")
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(arc).as("bent up, to the third point's side").allMatch(p -> p.y <= 200);
    assertThat(arc.stream().mapToInt(p -> p.y).min().orElseThrow())
        .as("as far from the straight line as the third point")
        .isBetween(149, 151);
    // a circle through (100, 200), (200, 150), (300, 200) has its centre at (200, 275)
    assertThat(arc)
        .as("on one circle")
        .allMatch(p -> Math.abs(p.distance(200, 275) - 125) <= 1);
    assertThat(other).as("bent down with the third point below").allMatch(p -> p.y >= 200);
    assertThat(most)
        .as("a half circle at most, however far the third point")
        .allMatch(p -> p.distance(200, 200) <= 101);
    assertThat(LineShape.ARC.through(List.of(from, to, new Point(250, 200))))
        .as("straight with the third point on the line")
        .containsExactly(from, to);
    assertThat(LineShape.ARC.through(List.of(from, to)))
        .as("straight until the bend is set")
        .containsExactly(from, to);
  }

  @DisplayName(
      "A rough border across a territory is drawn unbroken from coast to coast: the search finds"
          + " two territories, as with a straight one")
  @Test
  void roughBorderPartsTerritory() throws Exception {
    // given: a square of land, one territory
    final MapProject project = givenLand();
    final List<Point> rough =
        LineShape.ROUGHEST.through(List.of(new Point(200, 108), new Point(200, 292)));
    final long before = landAndSea(project).getFirst();

    // when: drawn as the Line draws it, its ends 8 px short of the coast
    BorderTools.drawSnapped(
        new JPanel(), project, project.getFiles().picture().orElseThrow(), rough, LINES, 1);

    // then
    assertThat(before).as("given one territory").isEqualTo(1);
    assertThat(landAndSea(project))
        .as("two territories, the sea as it was")
        .containsExactly(2L, 1L);
    assertThat(
            IntStream.range(130, 270)
                .filter(y -> lineAt(project, 200, y))
                .count())
        .as("rough: mostly off the straight line down x 200")
        .isLessThan(100);
  }

  @DisplayName(
      "In Draw a border ending far from any border is drawn open; a second line from its end to"
          + " the coast closes it: two territories")
  @Test
  void borderDrawnInTwoPieces() throws Exception {
    // given
    final MapProject project = givenLand();
    final List<Long> seen = new ArrayList<>();

    // when: from the coast to the middle of the land, then on to the other coast
    for (final List<Point> piece :
        List.of(
            List.of(new Point(200, 102), new Point(200, 200)),
            List.of(new Point(200, 200), new Point(200, 298)))) {
      BorderTools.drawSnapped(
          new JPanel(),
          project,
          project.getFiles().picture().orElseThrow(),
          piece,
          LINES,
          1,
          Optional.of(Surface.LAND));
      seen.add(landAndSea(project).getFirst());
    }

    // then
    assertThat(lineAt(project, 200, 150)).as("the first piece is drawn").isTrue();
    assertThat(seen).as("one territory while open, two once closed").containsExactly(1L, 2L);
  }

  @DisplayName(
      "Draw's border in the color and width chosen: drawn dark red and 6 px wide, and still a"
          + " border that parts the land")
  @Test
  void borderInChosenColorAndWidth() throws Exception {
    // given
    final MapProject project = givenLand();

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
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH);
          editor.borders().chooseLineLook("Dark red", 6);
          editor.drawn(List.of(new Point(200, 102), new Point(200, 298)));
        });

    // then
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    assertThat(new Color(picture.getRGB(200, 200)))
        .as("the line's color")
        .isEqualTo(new Color(0x7A0000));
    assertThat(IntStream.range(190, 210).filter(x -> lineAt(project, x, 200)).count())
        .as("6 px wide")
        .isEqualTo(6);
    assertThat(landAndSea(project).getFirst()).as("it parts the land in two").isEqualTo(2);
  }

  @DisplayName(
      "Draw's pill has the border lines' color and width with the tools that draw them, the"
          + " width the picture's until chosen; a color chosen alone keeps that width")
  @Test
  void pillHasBorderLineLook() throws Exception {
    // given: land whose coast is 4 px wide, not the width the field starts with
    final MapProject project = givenSheet("wide");
    project.paintArea(
        new Rectangle(100, 100, 200, 200),
        Surface.LAND,
        new MapPicture.LineStyle(4, Color.BLACK));
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  map,
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH);
          seen.add(find(map, JSpinner.class, "Border line width in pixels").getValue());
          find(map, JComboBox.class, "Border line color").setSelectedItem("Dark blue");
          editor.drawn(List.of(new Point(200, 102), new Point(200, 298)));
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
          seen.add(hasBorderLineLook(map));
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
          seen.add(hasBorderLineLook(map));
        });

    // then
    assertThat(seen)
        .as("with the Pen as wide as the picture's lines; none with the Eraser nor in step 1")
        .containsExactly(4, false, false);
    assertThat(new Color(project.getFiles().picture().orElseThrow().getRGB(200, 200)))
        .as("the line in the color chosen")
        .isEqualTo(new Color(0x10206E));
    assertThat(IntStream.range(190, 210).filter(x -> lineAt(project, x, 200)).count())
        .as("as wide as the picture's lines")
        .isEqualTo(4);
  }

  private static boolean hasBorderLineLook(final Container in) {
    return all(in)
        .filter(JComboBox.class::isInstance)
        .anyMatch(
            c -> "Border line color".equals(c.getAccessibleContext().getAccessibleName()));
  }

  @DisplayName("An arc across a corner of the sea parts it: the search finds two sea zones")
  @Test
  void arcPartsTheSea() throws Exception {
    // given
    final MapProject project = givenLand();
    final List<Point> arc =
        LineShape.ARC.through(List.of(new Point(400, 2), new Point(598, 200), new Point(450, 150)));

    // when
    BorderTools.drawSnapped(
        new JPanel(), project, project.getFiles().picture().orElseThrow(), arc, LINES, 1);

    // then
    assertThat(landAndSea(project)).as("the land as it was, two sea zones").containsExactly(1L, 2L);
    assertThat(lineAt(project, 499, 101))
        .as("no straight line: the middle between its ends is free")
        .isFalse();
  }

  @DisplayName(
      "Step 1's Polygon with Rough chosen paints land with a rough coast, one piece of land; an"
          + " arc is the Line's alone")
  @Test
  void roughPolygonPaintsOnePieceOfLand() throws Exception {
    // given
    final MapProject straight = givenSheet("straight");
    final MapProject rough = givenSheet("rough");
    final List<Integer> offered = new ArrayList<>();

    // when: the same corners clicked on both, double-click to close
    SwingUtilities.invokeAndWait(
        () -> {
          for (final MapProject project : List.of(straight, rough)) {
            final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
            final DrawEditor editor =
                new DrawEditor(
                    project,
                    map,
                    (region, taken, dropped, failed) -> {},
                    () -> {},
                    new DefaultButtonModel());
            editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
            editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.LINE);
            offered.add(lineShape(map).getItemCount());
            editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.POLYGON);
            offered.add(lineShape(map).getItemCount());
            if (project == rough) {
              lineShape(map).setSelectedItem(LineShape.ROUGHEST);
            }
            final MapCanvas canvas = find(map, MapCanvas.class);
            click(canvas, new Point(100, 100), 1);
            click(canvas, new Point(500, 100), 1);
            click(canvas, new Point(500, 300), 1);
            click(canvas, new Point(100, 300), 1);
            click(canvas, new Point(100, 300), 2);
          }
        });

    // then
    assertThat(offered)
        .as("the Line offers Straight, three grades of rough and Arc, the Polygon no arc")
        .containsExactly(5, 4, 5, 4);
    assertThat(coast(straight).stream().distinct().count())
        .as("straight: the coast along one row")
        .isEqualTo(1);
    assertThat(coast(rough).stream().distinct().count())
        .as("rough: the coast goes up and down")
        .isGreaterThan(5);
    assertThat(landAndSea(rough)).as("one piece of land in one sea").containsExactly(1L, 1L);
  }

  @DisplayName(
      "Territories' Borders draw a rough line with the Line as Draw does; the stroke recorded"
          + " covers it and Make territories finds the two halves")
  @Test
  void roughBorderInTerritories() throws Exception {
    // given: Territory 4 is the grey quarter at the bottom right, (200, 110) to (400, 220)
    final MapProject project = MapProject.newEmpty();
    final BufferedImage before = MapPictureTest.givenPicture();
    project.loadPicture(before, MapPicture.detect(before));
    final List<BufferedImage> found = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final TerritoriesEditor editor =
              new TerritoriesEditor(project, map, (tool, item) -> {}, found::add);
          editor.showing();
          find(map, AbstractButton.class, "Line").doClick();
          lineShape(map).setSelectedItem(LineShape.ROUGHEST);
          final MapCanvas canvas = find(map, MapCanvas.class);
          click(canvas, new Point(210, 164), 1);
          click(canvas, new Point(390, 164), 1);
          click(canvas, new Point(390, 164), 2);
          editor.findDrawnTerritories();
        });

    // then
    final BufferedImage after = project.getFiles().picture().orElseThrow();
    final Area recorded = new Area();
    project.drawnLines().forEach(recorded::add);
    final List<Point> drawn = new ArrayList<>();
    for (int y = 0; y < after.getHeight(); y++) {
      for (int x = 0; x < after.getWidth(); x++) {
        if (after.getRGB(x, y) != before.getRGB(x, y)) {
          drawn.add(new Point(x, y));
        }
      }
    }
    assertThat(drawn.stream().map(p -> p.y).distinct().count())
        .as("a rough line: it goes up and down around y 164")
        .isGreaterThan(8);
    assertThat(drawn)
        .as("the stroke recorded for Make territories covers all of it")
        .allMatch(recorded::contains);
    assertThat(found).as("Make territories gets the picture with the line").containsExactly(after);
    assertThat(MapPicture.detect(after).territories())
        .as("and finds the quarter in two halves: one territory more")
        .hasSize(MapPicture.detect(before).territories().size() + 1);
  }

  @DisplayName(
      "Step 4's river clicked point by point with a rough grade chosen runs rough between its"
          + " points, one dragged as dragged")
  @Test
  void roughRiver() throws Exception {
    // given
    final MapProject project = givenSheet("river");
    final List<Point> clicked =
        List.of(new Point(60, 60), new Point(300, 100), new Point(500, 300));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  map,
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor.chooseStep(DrawEditor.Step.LOOK);
          editor.startRiver();
          lineShape(map).setSelectedItem(LineShape.ROUGHEST);
          final MapCanvas canvas = find(map, MapCanvas.class);
          clicked.forEach(at -> click(canvas, at, 1));
          click(canvas, clicked.getLast(), 2);
        });

    // then
    final List<Point> river =
        project.getFiles().labels().orElse(List.of()).stream()
            .filter(Labels.River.class::isInstance)
            .map(item -> ((Labels.River) item).points())
            .findFirst()
            .orElseThrow();
    assertThat(List.of(river.getFirst(), river.getLast()))
        .as("one river from the first click to the last")
        .containsExactly(clicked.getFirst(), clicked.getLast());
    assertThat(farthestFrom(clicked, river))
        .as("rough: it leaves the straight lines between the clicks")
        .isGreaterThan(8);
  }

  @DisplayName(
      "The map shows a clicked line as its shape will draw it and hands it on so: an arc ends by"
          + " itself with its bend; a line dragged goes as dragged")
  @Test
  void canvasShapesClickedLines() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();
    final List<BufferedImage> shown = new ArrayList<>();

    // when: at zoom 0.5, so the map's pixels are twice the screen's
    SwingUtilities.invokeAndWait(
        () -> {
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
          canvas.drawLineByPoints(lines::add);
          canvas.shapeLine(LineShape.ARC::through, LineShape.ARC.endsWith());
          shown.add(painted(canvas));
          click(canvas, new Point(80, 160), 1);
          click(canvas, new Point(280, 160), 1);
          move(canvas, new Point(90, 50));
          shown.add(painted(canvas));
          click(canvas, new Point(180, 100), 1);
          canvas.drawPolygon(lines::add);
          canvas.shapeLine(LineShape.ROUGHEST::through, 0);
          drag(canvas, new Point(10, 10), new Point(100, 10), new Point(100, 80));
        });

    // then
    assertThat(lines.getFirst())
        .as("the arc, whole with its third click, no double-click")
        .isEqualTo(
            LineShape.arc(new Point(80, 160), new Point(280, 160), new Point(180, 100)));
    assertThat(lines.getLast())
        .as("a lasso as dragged, closed, not roughened")
        .containsExactly(
            new Point(20, 20), new Point(200, 20), new Point(200, 160), new Point(20, 20));
    assertThat(lines).as("two lines").hasSize(2);
    assertThat(shown.get(1).getRGB(90, 50))
        .as("while its bend is set the arc shows where it will be drawn: its top at the mouse")
        .isNotEqualTo(shown.get(0).getRGB(90, 50));
    assertThat(List.of(shown.get(1).getRGB(90, 80), shown.get(1).getRGB(115, 65)))
        .as("and no straight line between its ends or from its end to the mouse")
        .containsExactly(shown.get(0).getRGB(90, 80), shown.get(0).getRGB(115, 65));
  }

  /** A sheet of sea, 600 x 400, saved, its picture held. */
  private MapProject givenSheet(final String name) throws Exception {
    final Dimension size = new Dimension(600, 400);
    final BufferedImage sheet =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    g.dispose();
    return MapProject.newMap(
            name,
            sheet,
            new MapPicture.DetectedMap(size, List.of(), List.of()),
            List.of("Red"),
            folder.resolve(name))
        .project();
  }

  /** The sheet with a square of land from 100 to 300 both ways, its coast drawn. */
  private MapProject givenLand() throws Exception {
    final MapProject project = givenSheet("land");
    project.paintArea(new Rectangle(100, 100, 200, 200), Surface.LAND, LINES);
    return project;
  }

  // the territories and sea zones Done would make of the map as it is
  private static List<Long> landAndSea(final MapProject project) {
    final DrawAreas found = DrawAreas.of(project, project.getFiles(), Optional.empty());
    return List.of(found.count(Surface.LAND), found.count(Surface.SEA));
  }

  private static boolean lineAt(final MapProject project, final int x, final int y) {
    return MapPicture.isBorderAt(project.getFiles().picture().orElseThrow(), new Point(x, y));
  }

  // where the land begins from the top, column by column between the polygon's upper corners
  private static List<Integer> coast(final MapProject project) {
    final java.awt.image.Raster land = project.getFiles().land().orElseThrow().getRaster();
    return IntStream.range(150, 450)
        .map(
            x ->
                IntStream.range(0, land.getHeight())
                    .filter(y -> land.getSample(x, y, 0) != 0)
                    .findFirst()
                    .orElse(-1))
        .boxed()
        .toList();
  }

  private static double longestStep(final List<Point> line) {
    return IntStream.range(1, line.size())
        .mapToDouble(i -> line.get(i - 1).distance(line.get(i)))
        .max()
        .orElse(0);
  }

  // how far the line goes from the straight pieces between the clicked points, at most
  private static double farthestFrom(final List<Point> clicked, final List<Point> line) {
    return line.stream()
        .mapToDouble(
            p ->
                IntStream.range(1, clicked.size())
                    .mapToDouble(
                        i ->
                            new Line2D.Double(clicked.get(i - 1), clicked.get(i)).ptSegDist(p))
                    .min()
                    .orElseThrow())
        .max()
        .orElse(0);
  }

  // how many pairs of the line's steps cross, but those that follow each other
  private static long crossings(final List<Point> line) {
    final boolean loop = line.getFirst().equals(line.getLast());
    long crossings = 0;
    for (int i = 1; i < line.size(); i++) {
      for (int j = i + 2; j < line.size(); j++) {
        if (loop && i == 1 && j == line.size() - 1) {
          continue;
        }
        if (new Line2D.Double(line.get(i - 1), line.get(i))
            .intersectsLine(new Line2D.Double(line.get(j - 1), line.get(j)))) {
          crossings++;
        }
      }
    }
    return crossings;
  }

  @SuppressWarnings("unchecked")
  private static JComboBox<LineShape> lineShape(final Container in) {
    return find(in, JComboBox.class, "Line shape");
  }

  private static <T extends Component> T find(final Container in, final Class<T> kind) {
    return all(in).filter(kind::isInstance).map(kind::cast).findFirst().orElseThrow();
  }

  private static <T extends Component> T find(
      final Container in, final Class<T> kind, final String name) {
    return all(in)
        .filter(kind::isInstance)
        .map(kind::cast)
        .filter(c -> name.equals(c.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow();
  }

  private static Stream<Component> all(final Container in) {
    return Stream.of(in.getComponents())
        .flatMap(
            c ->
                c instanceof Container inner
                    ? Stream.concat(Stream.of(c), all(inner))
                    : Stream.of(c));
  }

  private static BufferedImage painted(final MapCanvas canvas) {
    final BufferedImage image =
        new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = image.createGraphics();
    canvas.paint(g);
    g.dispose();
    return image;
  }

  /** A click on the map's point at the canvas's first zoom, 0.5. */
  private static void click(final MapCanvas canvas, final Point onMap, final int count) {
    for (final int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
      canvas.dispatchEvent(mouse(canvas, id, new Point(onMap.x / 2, onMap.y / 2), count));
    }
  }

  private static void move(final MapCanvas canvas, final Point onScreen) {
    canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, onScreen, 0));
  }

  private static void drag(final MapCanvas canvas, final Point from, final Point... to) {
    canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, from, 1));
    for (final Point next : to) {
      canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, next, 1));
    }
    canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, to[to.length - 1], 1));
  }

  private static MouseEvent mouse(
      final MapCanvas canvas, final int id, final Point at, final int count) {
    return new MouseEvent(
        canvas,
        id,
        System.currentTimeMillis(),
        id == MouseEvent.MOUSE_DRAGGED ? java.awt.event.InputEvent.BUTTON1_DOWN_MASK : 0,
        at.x,
        at.y,
        at.x,
        at.y,
        count,
        false,
        id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1);
  }
}
