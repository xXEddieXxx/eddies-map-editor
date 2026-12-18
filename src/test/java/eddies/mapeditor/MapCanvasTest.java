package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import games.strategy.triplea.attachments.TerritoryAttachment;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.Action;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import lombok.experimental.ExtensionMethod;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.map.data.elements.Game;
import org.triplea.map.data.elements.PlayerList;

@ExtensionMethod(Builders.class)
final class MapCanvasTest {
  private static final String EFFECT_LAND = "Territory 1";
  @TempDir Path maps;

  private static MapCanvas givenCanvas() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapCanvas canvas = new MapCanvas(project);
    canvas.setSize(400, 300);
    // a canvas outside a window has no font of its own, the badges need one
    canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    return canvas;
  }

  private static void drag(final MapCanvas canvas, final Point from, final Point to) {
    canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, from));
    canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, to));
    canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, to));
  }

  private static MouseEvent mouse(final MapCanvas canvas, final int id, final Point at) {
    return new MouseEvent(
        canvas,
        id,
        System.currentTimeMillis(),
        InputEvent.BUTTON1_DOWN_MASK,
        at.x,
        at.y,
        at.x,
        at.y,
        1,
        false,
        MouseEvent.BUTTON1);
  }

  @DisplayName("Moving places after drawing a split line draws no line any more")
  @Test
  void editPlacesEndsTheLine() throws Exception {
    final List<List<Point>> lines = new ArrayList<>();
    final List<Integer> cursors = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawLine(lines::add);
          canvas.editPlaces();
          drag(canvas, new Point(20, 20), new Point(120, 60));
          cursors.add(canvas.getCursor().getType());
        });

    assertThat(lines).as("a drag while moving places offers no split").isEmpty();
    assertThat(cursors)
        .as("the crosshair of the line is gone")
        .containsExactly(Cursor.DEFAULT_CURSOR);
  }

  /** The project's canvas, painted once, showing units and centers on every territory. */
  private static MapCanvas givenCanvasShowingPlaces(final MapProject project) {
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapCanvas canvas = new MapCanvas(project);
    canvas.setSize(400, 300);
    canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    canvas.showPlaces(
        MapCanvas.ShownPlaces.NONE
            .with(MapCanvas.PlaceKind.UNITS)
            .with(MapCanvas.PlaceKind.CENTERS));
    // a paint takes the unit size the places are drawn in
    shown(canvas);
    return canvas;
  }

  @DisplayName("The arrow keys move the place under the mouse a pixel, with Shift ten")
  @Test
  void arrowKeysNudgeThePlaceUnderTheMouse() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<Point> seen = new ArrayList<>();
    final List<Boolean> enabled = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          final double z = canvas.getZoom();
          final Point unit = project.getFiles().unitPlaces(EFFECT_LAND).getFirst();
          seen.add(unit);
          final Point onUnit = new Point((int) (unit.x * z) + 3, (int) (unit.y * z) + 3);
          final Action right = canvas.getActionMap().get("nudgeRight");
          final Action downFar = canvas.getActionMap().get("nudgeDownFar");
          enabled.add(right.isEnabled());
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, onUnit));
          enabled.add(right.isEnabled());
          right.actionPerformed(new ActionEvent(canvas, 0, ""));
          right.actionPerformed(new ActionEvent(canvas, 0, ""));
          downFar.actionPerformed(new ActionEvent(canvas, 0, ""));
          seen.add(project.getFiles().unitPlaces(EFFECT_LAND).getFirst());
          project.undo();
          seen.add(project.getFiles().unitPlaces(EFFECT_LAND).getFirst());
          enabled.add(
              canvas.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                      .get(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.SHIFT_DOWN_MASK))
                  != null);
        });

    // then
    assertThat(enabled)
        .as("off without the mouse over a place, on over one; Shift+Down is bound")
        .containsExactly(false, true, true);
    final Point unit = seen.getFirst();
    assertThat(seen.get(1))
        .as("two to the right, then ten down")
        .isEqualTo(new Point(unit.x + 2, unit.y + 10));
    assertThat(seen.get(2)).as("each key one step").isEqualTo(new Point(unit.x + 2, unit.y));
  }

  @DisplayName("Places shown on every territory drag there, each move one step, centers too")
  @Test
  void shownPlacesDragOnAnyTerritory() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<Point> before = new ArrayList<>();
    final List<Point> after = new ArrayList<>();
    final List<Boolean> undone = new ArrayList<>();
    final List<Double> zoom = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          final double z = canvas.getZoom();
          zoom.add(z);
          final Point unit = project.getFiles().unitPlaces(EFFECT_LAND).getFirst();
          final Point center = project.getFiles().centers().get(EFFECT_LAND);
          before.addAll(List.of(unit, center));
          final Point onUnit = new Point((int) (unit.x * z) + 3, (int) (unit.y * z) + 3);
          drag(canvas, onUnit, new Point(onUnit.x + 10, onUnit.y + 6));
          final Point onCenter = new Point((int) (center.x * z), (int) (center.y * z));
          drag(canvas, onCenter, new Point(onCenter.x - 8, onCenter.y + 4));
          after.add(project.getFiles().unitPlaces(EFFECT_LAND).getFirst());
          after.add(project.getFiles().centers().get(EFFECT_LAND));
          project.undo();
          undone.add(project.getFiles().centers().get(EFFECT_LAND).equals(center));
          project.undo();
          undone.add(project.getFiles().unitPlaces(EFFECT_LAND).getFirst().equals(unit));
        });

    // then
    final double z = zoom.getFirst();
    assertThat(after)
        .as("the unselected territory's unit place and center, moved by the drags")
        .containsExactly(
            new Point(
                before.get(0).x + (int) Math.round(10 / z),
                before.get(0).y + (int) Math.round(6 / z)),
            new Point(
                before.get(1).x - (int) Math.round(8 / z),
                before.get(1).y + (int) Math.round(4 / z)));
    assertThat(undone).as("each move undone by one step").containsExactly(true, true);
  }

  @DisplayName("Unit places show their number only while big enough on screen to read")
  @Test
  void placeNumbersOnlyWhenBigEnough() {
    // given: a 48 px unit at 100 % and zoomed out to fit a big map
    final Rectangle full = new Rectangle(0, 0, 48, 48);
    final Rectangle fit = new Rectangle(0, 0, 15, 15);

    // when, then
    assertThat(MapCanvas.isNumbered(full)).as("readable at 100 %").isTrue();
    assertThat(MapCanvas.isNumbered(fit)).as("numbers would run together at fit").isFalse();
  }

  @DisplayName("A unit's picture is drawn at its own size, as the game draws it, not fitted to the"
      + " map's unit size: a flag of 20 x 28 stays that small")
  @Test
  void unitPictureAtItsOwnSize() throws Exception {
    // given: a saved map whose infantry of Red is a magenta picture of 20 x 28, one in a territory
    final MapProject made =
        MapProject.newMap("Island Wars", MapPictureTest.givenPicture(), List.of("Red"), maps)
            .project();
    final Path units =
        Files.createDirectories(made.getFolder().orElseThrow().resolve("units").resolve("Red"));
    final BufferedImage flag = new BufferedImage(20, 28, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D paint = flag.createGraphics();
    paint.setColor(Color.MAGENTA);
    paint.fillRect(0, 0, 20, 28);
    paint.dispose();
    javax.imageio.ImageIO.write(flag, "png", units.resolve("infantry.png").toFile());
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
    project.edit(game -> MapXml.withUnits(game, EFFECT_LAND, "Red", "infantry", 1));
    final List<Integer> magenta = new ArrayList<>();

    // when: the Game view at 100 %
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
          canvas.zoomBy(2.0);
          canvas.setSize(400, 300);
          canvas.setMode(MapMode.GAME);
          magenta.add(magentaPixels(shown(canvas)));
          // the View menu's Units at the start, off and on again
          canvas.hideStartingUnits();
          magenta.add(magentaPixels(shown(canvas)));
          canvas.showStartingUnits();
          magenta.add(magentaPixels(shown(canvas)));
        });

    // then
    assertThat(magenta)
        .as("20 x 28 pixels of it, not the 48 x 48 of the map's unit size; none while switched off")
        .containsExactly(20 * 28, 0, 20 * 28);
  }

  @DisplayName("Faintly marked territories, eg the other canals, show in the mark's color")
  @Test
  void faintMarksShow() throws Exception {
    // given
    final List<Integer> magenta = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          final int before = magentaPixels(shown(canvas));
          canvas.setCanalMarks(Set.of(), Set.of(EFFECT_LAND));
          magenta.add(magentaPixels(shown(canvas)) - before);
        });

    // then
    assertThat(magenta)
        .as("the territory tinted and outlined in the mark's color")
        .allMatch(n -> n > 100);
  }

  @DisplayName("Other tools' marks, eg a nation's land, stay in the calm accent, not magenta")
  @Test
  void otherMarksNotMagenta() throws Exception {
    // given
    final List<Integer> magenta = new ArrayList<>();
    final List<Integer> changed = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          final BufferedImage before = shown(canvas);
          canvas.setMarked(Set.of(EFFECT_LAND));
          final BufferedImage after = shown(canvas);
          magenta.add(magentaPixels(after) - magentaPixels(before));
          changed.add(changedPixels(before, after));
        });

    // then
    assertThat(magenta).as("no magenta for a nation's land").allMatch(n -> n < 20);
    assertThat(changed).as("the land is marked all the same").allMatch(n -> n > 100);
  }

  private static int changedPixels(final BufferedImage before, final BufferedImage after) {
    int count = 0;
    for (int y = 0; y < before.getHeight(); y++) {
      for (int x = 0; x < before.getWidth(); x++) {
        if (before.getRGB(x, y) != after.getRGB(x, y)) {
          count++;
        }
      }
    }
    return count;
  }

  /** Pixels clearly more red and blue than green, as the mark's magenta tints them. */
  private static int magentaPixels(final BufferedImage image) {
    int count = 0;
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        final Color c = new Color(image.getRGB(x, y));
        if (c.getRed() - c.getGreen() > 40 && c.getBlue() - c.getGreen() > 20) {
          count++;
        }
      }
    }
    return count;
  }

  private static BufferedImage shown(final MapCanvas canvas) {
    final BufferedImage shown = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = shown.createGraphics();
    canvas.paint(g);
    g.dispose();
    return shown;
  }

  private static int brightness(final int rgb) {
    final Color color = new Color(rgb);
    return color.getRed() + color.getGreen() + color.getBlue();
  }

  @DisplayName("While a cutting line is drawn the other territories are veiled")
  @Test
  void drawingLineVeilsOthers() throws Exception {
    final List<Integer> brightness = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.setSelected("Territory 1");
          // (150, 25) on the screen at zoom 0.5 is in Territory 2, (50, 25) in Territory 1
          final BufferedImage before = shown(canvas);
          canvas.drawLine(lines -> {}, lines -> true);
          final BufferedImage drawing = shown(canvas);
          brightness.add(brightness(drawing.getRGB(150, 25)) - brightness(before.getRGB(150, 25)));
          brightness.add(brightness(drawing.getRGB(50, 25)) - brightness(before.getRGB(50, 25)));
        });

    assertThat(brightness.get(0)).as("another territory is lighter under the veil").isPositive();
    assertThat(brightness.get(1)).as("the territory to split stays as it is").isZero();
  }
  @DisplayName("A free line, drawn into the picture, veils nothing")
  @Test
  void freeLineVeilsNothing() throws Exception {
    // given
    final List<Integer> brightness = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.setSelected("Territory 1");
          final BufferedImage before = shown(canvas);
          canvas.drawLine(lines -> {});
          brightness.add(
              brightness(shown(canvas).getRGB(150, 25)) - brightness(before.getRGB(150, 25)));
        });

    // then
    assertThat(brightness.get(0)).as("another territory as it was").isZero();
  }

  @DisplayName("Picking areas: a click gives its point, a drag a closed lasso")
  @Test
  void picksByClickAndLasso() throws Exception {
    // given
    final List<MapCanvas.Pick> picks = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.pickAreas(picks::add);
          click(canvas, new Point(50, 50), 1);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, new Point(10, 10)));
          for (final Point at : List.of(new Point(60, 10), new Point(60, 60), new Point(10, 60))) {
            canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, at));
          }
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(10, 60)));
        });

    // then
    assertThat(picks).as("one pick each").hasSize(2);
    assertThat(picks.get(0).isClick()).as("the click's point").isTrue();
    assertThat(picks.get(0).adds()).as("without Shift it replaces").isFalse();
    assertThat(picks.get(1).isClick()).as("the drag a lasso").isFalse();
    assertThat(picks.get(1).points().getFirst())
        .as("closed: its last point its first")
        .isEqualTo(picks.get(1).points().getLast());
  }

  @DisplayName("Picking a frame: a click gives its point, a drag the rectangle between its corners")
  @Test
  void picksByClickAndFrame() throws Exception {
    // given
    final List<MapCanvas.Pick> picks = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.pickFrame(picks::add);
          click(canvas, new Point(50, 50), 1);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, new Point(10, 10)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(40, 20)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(60, 40)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(60, 40)));
        });

    // then
    assertThat(picks).as("one pick each").hasSize(2);
    assertThat(picks.get(0).isClick()).as("the click's point").isTrue();
    assertThat(picks.get(1).points())
        .as("the drag's frame: its four corners, closed")
        .hasSize(5)
        .startsWith(picks.get(1).points().getLast());
    assertThat(picks.get(1).points().get(2).x - picks.get(1).points().get(0).x)
        .as("from corner to corner, in the map's pixels at zoom 0.5")
        .isEqualTo(100);
  }

  /** A click whose hand shakes a pixel or two, so AWT would send no MOUSE_CLICKED. */
  private static void click(final MapCanvas canvas, final Point at, final int count) {
    for (final int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
      final int shake = id == MouseEvent.MOUSE_RELEASED ? 2 : 0;
      canvas.dispatchEvent(
          new MouseEvent(
              canvas,
              id,
              System.currentTimeMillis(),
              0,
              at.x,
              at.y,
              at.x + shake,
              at.y + shake,
              count,
              false,
              MouseEvent.BUTTON1));
    }
  }

  /** Presses the key as the window would: only while its action is enabled. */
  private static void press(final MapCanvas canvas, final int key) {
    final Object name =
        canvas
            .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
            .get(KeyStroke.getKeyStroke(key, 0));
    final Action action = canvas.getActionMap().get(name);
    if (action.isEnabled()) {
      action.actionPerformed(new ActionEvent(canvas, ActionEvent.ACTION_PERFORMED, ""));
    }
  }

  @DisplayName(
      "A brush shows its round tip under the mouse in the color it paints; an eraser's band has"
          + " none")
  @Test
  void brushShowsItsTipInItsColor() throws Exception {
    // given
    final Color land = new Color(0xE9DDB5);
    final List<Boolean> tinted = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          // 40 map px wide: at zoom 0.5 a tip of 20 px around the mouse
          canvas.brushLine(line -> {}, 40, land);
          final BufferedImage before = painted(canvas);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, new Point(200, 150)));
          final BufferedImage brush = painted(canvas);
          tinted.add(before.getRGB(200, 150) != brush.getRGB(200, 150));
          tinted.add(before.getRGB(200, 170) == brush.getRGB(200, 170));
          tinted.add(nearer(brush.getRGB(204, 154), before.getRGB(204, 154), land));
          canvas.eraseLine(line -> {}, 40);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, new Point(200, 150)));
          tinted.add(before.getRGB(204, 154) == painted(canvas).getRGB(204, 154));
        });

    // then
    assertThat(tinted)
        .as("the tip changes the pixels under the mouse, not those 20 px off; towards the brush's"
            + " color; an eraser shows no tip")
        .containsExactly(true, true, true, true);
  }

  private static BufferedImage painted(final MapCanvas canvas) {
    final BufferedImage picture = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    canvas.paint(g);
    g.dispose();
    return picture;
  }

  /** Whether the pixel is nearer the color than it was before. */
  private static boolean nearer(final int now, final int before, final Color color) {
    return distance(new Color(now), color) < distance(new Color(before), color);
  }

  @DisplayName("A shape stamp: a click draws it at the release, a drag or right click does not")
  @Test
  void stampDrawnByLeftClickOnly() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();
    final Function<Point, List<Point>> hexagon =
        at -> DrawEditor.BorderShape.HEXAGON.outline(at, 40, 0);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.stampShape(hexagon, lines::add);
          click(canvas, new Point(100, 80), 1);
          drag(canvas, new Point(20, 20), new Point(120, 60));
          for (final int id : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            canvas.dispatchEvent(
                new MouseEvent(
                    canvas,
                    id,
                    System.currentTimeMillis(),
                    InputEvent.BUTTON3_DOWN_MASK,
                    150,
                    50,
                    150,
                    50,
                    1,
                    false,
                    MouseEvent.BUTTON3));
          }
        });

    // then
    assertThat(lines)
        .as("one shape, around the release at zoom 0.5 in map px; the drag moved the map")
        .containsExactly(hexagon.apply(new Point(200, 160)));
    assertThat(lines.getFirst().getLast()).as("closed").isEqualTo(lines.getFirst().getFirst());
  }

  @DisplayName("Moving places after choosing a shape stamp draws no shape any more")
  @Test
  void stampEndsWithEditingPlaces() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.stampShape(at -> DrawEditor.BorderShape.SQUARE.outline(at, 40, 0), lines::add);
          canvas.stopEditingPlaces();
          click(canvas, new Point(100, 80), 1);
        });

    // then
    assertThat(lines).as("no stamp after it was stopped").isEmpty();
  }

  @DisplayName("A line of clicked points ends with a double-click, through every point")
  @Test
  void lineByPointsEndsWithDoubleClick() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawLineByPoints(lines::add);
          click(canvas, new Point(10, 10), 1);
          drag(canvas, new Point(50, 50), new Point(60, 60));
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(100, 80), 1);
          click(canvas, new Point(102, 81), 2); // the hand shook between the two clicks
        });

    // then
    assertThat(lines)
        .as("one line, a drag and a shaky second click adding nothing, at zoom 0.5 in map px")
        .containsExactly(List.of(new Point(20, 20), new Point(200, 20), new Point(200, 160)));
  }

  @DisplayName("A click on a point set before ends the line there; a polygon's first corner closes"
      + " it")
  @Test
  void clickOnEarlierPointEndsLine() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawLineByPoints(lines::add);
          click(canvas, new Point(10, 10), 1);
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(100, 80), 1);
          click(canvas, new Point(14, 13), 1);
          canvas.drawPolygon(lines::add);
          click(canvas, new Point(10, 10), 1);
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(100, 80), 1);
          click(canvas, new Point(12, 9), 1);
        });

    // then
    assertThat(lines)
        .as("the line back at its first point; the polygon closed, in map px at zoom 0.5")
        .containsExactly(
            List.of(
                new Point(20, 20),
                new Point(200, 20),
                new Point(200, 160),
                new Point(20, 20)),
            List.of(new Point(20, 20), new Point(200, 20), new Point(200, 160), new Point(20, 20)));
  }

  @DisplayName("Backspace takes back a point, Esc the unfinished line, Enter ends the line")
  @Test
  void lineByPointsKeys() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();
    final List<String> escaped = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.onEscape(Optional.of(() -> escaped.add("mode ended")));
          canvas.drawLineByPoints(lines::add);
          click(canvas, new Point(10, 10), 1);
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(100, 80), 1);
          press(canvas, KeyEvent.VK_BACK_SPACE);
          press(canvas, KeyEvent.VK_ENTER);
          click(canvas, new Point(30, 30), 1);
          click(canvas, new Point(60, 30), 1);
          press(canvas, KeyEvent.VK_ESCAPE);
          press(canvas, KeyEvent.VK_ENTER);
          escaped.add("line dropped");
          press(canvas, KeyEvent.VK_ESCAPE);
        });

    // then
    assertThat(lines)
        .as("the line without its last point; the dropped one never ends")
        .containsExactly(List.of(new Point(20, 20), new Point(200, 20)));
    assertThat(escaped)
        .as("Esc drops the unfinished line first, then ends the mode")
        .containsExactly("line dropped", "mode ended");
  }

  @DisplayName("A single clicked point, ended, draws nothing")
  @Test
  void singlePointDrawsNothing() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawLineByPoints(lines::add);
          click(canvas, new Point(10, 10), 1);
          press(canvas, KeyEvent.VK_ENTER);
          click(canvas, new Point(40, 40), 1);
          click(canvas, new Point(40, 40), 2);
        });

    // then
    assertThat(lines).as("no line of one point").isEmpty();
  }

  @DisplayName("Drawing freehand after point by point drags a line again")
  @Test
  void freehandAfterPoints() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawLineByPoints(lines::add);
          canvas.drawLine(lines::add);
          drag(canvas, new Point(10, 10), new Point(100, 10));
        });

    // then
    assertThat(lines)
        .as("the freehand line dragged")
        .containsExactly(List.of(new Point(20, 20), new Point(200, 20)));
  }

  @DisplayName("A line is checked at most every 100 ms while dragged, and green when it cuts")
  @Test
  void lineCheckIsThrottledAndTinted() throws Exception {
    final List<Integer> checks = new ArrayList<>();
    final List<Integer> pixels = new ArrayList<>();
    final MapCanvas[] canvas = new MapCanvas[1];
    SwingUtilities.invokeAndWait(
        () -> {
          canvas[0] = givenCanvas();
          canvas[0].setSelected("Territory 1");
          canvas[0].drawLine(
              lines -> {},
              line -> {
                checks.add(line.size());
                return true;
              });
          canvas[0].dispatchEvent(mouse(canvas[0], MouseEvent.MOUSE_PRESSED, new Point(10, 80)));
          for (int x = 20; x <= 120; x += 10) {
            canvas[0].dispatchEvent(mouse(canvas[0], MouseEvent.MOUSE_DRAGGED, new Point(x, 80)));
          }
          checks.add(-1);
        });

    Thread.sleep(400);
    SwingUtilities.invokeAndWait(() -> pixels.add(shown(canvas[0]).getRGB(10, 80) & 0xFFFFFF));

    assertThat(checks)
        .as("no check per mouse move, one for all moves of the 100 ms, with the whole line")
        .containsExactly(-1, 12);
    assertThat(pixels)
        .as("the line's start handle in the success color, as the line cuts")
        .containsExactly(Theme.getSuccessColor().getRGB() & 0xFFFFFF);
  }

  @DisplayName("The part a split would make is hatched until editing stops")
  @Test
  void cutIsHatched() throws Exception {
    final List<Long> changed = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          final BufferedImage before = shown(canvas);
          canvas.setCut(
              List.of(new Polygon(new int[] {0, 200, 200, 0}, new int[] {0, 0, 110, 110}, 4)));
          changed.add(differing(before, shown(canvas)));
          canvas.stopEditingPlaces();
          changed.add(differing(before, shown(canvas)));
        });

    assertThat(changed.get(0)).as("stripes over the part").isPositive();
    assertThat(changed.get(1)).as("gone once editing stops").isZero();
  }

  private static long differing(final BufferedImage a, final BufferedImage b) {
    long count = 0;
    for (int x = 0; x < a.getWidth(); x++) {
      for (int y = 0; y < a.getHeight(); y++) {
        count += a.getRGB(x, y) == b.getRGB(x, y) ? 0 : 1;
      }
    }
    return count;
  }

  private static List<List<Integer>> ends(final List<java.awt.geom.Line2D> lines) {
    return lines.stream()
        .map(
            l ->
                List.of(
                    (int) Math.round(l.getX1()),
                    (int) Math.round(l.getY1()),
                    (int) Math.round(l.getX2()),
                    (int) Math.round(l.getY2())))
        .toList();
  }

  @DisplayName("A connection across the edge of a wrapping map is two lines to the nearer edges")
  @Test
  void connectionGoesTheShortWayAround() {
    // given a map of 1000 x 400 and centers near its left and right edge
    final java.awt.Dimension map = new java.awt.Dimension(1000, 400);
    final Point west = new Point(100, 100);
    final Point east = new Point(900, 300);

    // when
    final java.awt.Dimension across = new java.awt.Dimension(1000, 0);
    final java.awt.Dimension none = new java.awt.Dimension();
    final var wrapped = MapCanvas.connectionLines(west, east, map, across);
    final var notWrapping = MapCanvas.connectionLines(west, east, map, none);
    final var near = MapCanvas.connectionLines(west, new Point(400, 300), map, map);
    final var overTheTop =
        MapCanvas.connectionLines(new Point(500, 50), new Point(500, 350), map, map);

    // then
    assertThat(ends(wrapped))
        .as("from each center off its nearer edge, meeting at the same height: 200 px apart in"
            + " x the wrapped way, so half the 200 px in y on each side")
        .containsExactly(List.of(100, 100, 0, 200), List.of(900, 300, 1000, 200));
    assertThat(ends(notWrapping))
        .as("a map that does not go on: the direct line")
        .containsExactly(List.of(100, 100, 900, 300));
    assertThat(ends(near))
        .as("the direct way is shorter: one line")
        .containsExactly(List.of(100, 100, 400, 300));
    assertThat(ends(overTheTop))
        .as("top and bottom too, where the map wraps that way")
        .containsExactly(List.of(500, 50, 500, 0), List.of(500, 350, 500, 400));
  }

  @DisplayName("Textures show on the map as the relief makes them: its band free, its cover")
  @Test
  void texturesShowBandAndCover() throws Exception {
    final List<Boolean> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          // given a land territory with a fill that covers, at the canvas' zoom of 50 %
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          final Rectangle land =
              project.getFiles().polygons().get("Territory 4").getFirst().getBounds();
          final Point edge = new Point((land.x + 8) / 2, (land.y + 30) / 2);
          // off its middle, where its name is
          final Point inside = new Point((land.x + 40) / 2, (land.y + 30) / 2);
          canvas.showTextures();
          final BufferedImage plain = shown(canvas);

          // when
          project.editFiles(files -> files.withTexture("Territory 4", Optional.of("Rock")));
          final BufferedImage asBefore = shown(canvas);
          project.setMapProperty(ReliefMaker.Look.KEY, "50,band=12,cover=100");
          final BufferedImage banded = shown(canvas);

          // then
          seen.add(asBefore.getRGB(edge.x, edge.y) != plain.getRGB(edge.x, edge.y));
          seen.add(banded.getRGB(edge.x, edge.y) == plain.getRGB(edge.x, edge.y));
          seen.add(banded.getRGB(inside.x, inside.y) != plain.getRGB(inside.x, inside.y));
          seen.add(banded.getRGB(inside.x, inside.y) != asBefore.getRGB(inside.x, inside.y));
        });

    assertThat(seen)
        .as(
            "without a band the texture reaches the border; with one the border shows as without"
                + " a texture, further in it has it, and covers more at 100 % than at 90 %")
        .containsExactly(true, true, true, true);
  }

  @DisplayName("Painted terrain shows on the map as the relief makes it: its band free on land")
  @Test
  void terrainShowsBand() throws Exception {
    final List<Boolean> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          // given territories, as after Done, and rock, which covers, painted over all the map
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          final Rectangle land =
              project.getFiles().polygons().get("Territory 4").getFirst().getBounds();
          final Rectangle sea =
              project.getFiles().polygons().get("Sea Zone 1").getFirst().getBounds();
          final Point edge = new Point((land.x + 8) / 2, (land.y + 30) / 2);
          final Point inside = new Point((land.x + 40) / 2, (land.y + 30) / 2);
          final Point offCoast = new Point((land.x + 40) / 2, (sea.y + 6) / 2);
          canvas.showTextures();
          final BufferedImage plain = shown(canvas);
          final BufferedImage rock = MapFiles.newTerrain(picture.getWidth(), picture.getHeight());
          for (int y = 0; y < rock.getHeight(); y++) {
            for (int x = 0; x < rock.getWidth(); x++) {
              rock.getRaster().setSample(x, y, 0, 1);
            }
          }

          // when
          project.editFiles(
              files ->
                  files
                      .withTerrain(Optional.of(rock))
                      .withProperty(MapFiles.TERRAIN_NAME + "1", "Rock"));
          final BufferedImage asBefore = shown(canvas);
          project.setMapProperty(ReliefMaker.Look.KEY, "50,band=12,cover=100");
          final BufferedImage banded = shown(canvas);

          // then
          seen.add(asBefore.getRGB(edge.x, edge.y) != plain.getRGB(edge.x, edge.y));
          seen.add(banded.getRGB(edge.x, edge.y) == plain.getRGB(edge.x, edge.y));
          seen.add(banded.getRGB(inside.x, inside.y) != plain.getRGB(inside.x, inside.y));
          seen.add(banded.getRGB(offCoast.x, offCoast.y) != plain.getRGB(offCoast.x, offCoast.y));
        });

    assertThat(seen)
        .as(
            "without a band the terrain reaches the border; with one the border shows as without"
                + " terrain, further in it has it, and so has the sea right off the coast")
        .containsExactly(true, true, true, true);
  }

  @DisplayName("The band on the map is round at a territory's inner corner, as the relief's")
  @Test
  void bandIsRoundAtInnerCorners() throws Exception {
    final List<Boolean> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          // given a land territory shaped as an L, its inner corner at 350, 150, textured; its
          // name far from that corner
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          project.editFiles(
              files ->
                  files
                      .withOutlines(
                          "Territory 4",
                          List.of(
                              new Polygon(
                                  new int[] {204, 396, 396, 350, 350, 204},
                                  new int[] {114, 114, 216, 216, 150, 150},
                                  6)))
                      .withCenter("Territory 4", new Point(230, 132)));
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          canvas.showTextures();
          project.setMapProperty(ReliefMaker.Look.KEY, "50,band=12,cover=100");
          final BufferedImage plain = shown(canvas);

          // when
          project.editFiles(files -> files.withTexture("Territory 4", Optional.of("Rock")));
          final BufferedImage banded = shown(canvas);

          // then: 10 px from both borders that meet at the corner, 14 px from the corner
          seen.add(banded.getRGB(360 / 2, 140 / 2) != plain.getRGB(360 / 2, 140 / 2));
          seen.add(banded.getRGB(360 / 2, 120 / 2) == plain.getRGB(360 / 2, 120 / 2));
        });

    assertThat(seen)
        .as(
            "further from the inner corner than the band the texture shows, though nearer than"
                + " the band to both borders' lines drawn on; in the band at a border it does not")
        .containsExactly(true, true);
  }

  @DisplayName("In the Connections view the selected territory's lines and neighbours stand out")
  @Test
  void connectionsOfSelectedStandOut() throws Exception {
    final List<Integer> pixels = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          // a map that does not go on at its other side: every line is the direct one
          project.setMapProperty("map.scrollWrapX", "false");
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          canvas.setMode(MapMode.CONNECTIONS);
          final BufferedImage unselected = shown(canvas);
          canvas.setSelected("Territory 1");
          final BufferedImage selected = shown(canvas);
          final Point from = project.getFiles().centers().get("Territory 1");
          final Point to = project.getFiles().centers().get("Territory 2");
          pixels.add(selected.getRGB((from.x + to.x) / 4, (from.y + to.y) / 4) & 0xFFFFFF);
          // at zoom 0.5: a corner of Territory 2, its neighbour, and of Territory 4, diagonal
          pixels.add(selected.getRGB(190, 5) == unselected.getRGB(190, 5) ? 0 : 1);
          pixels.add(selected.getRGB(190, 105) == unselected.getRGB(190, 105) ? 0 : 1);
        });

    assertThat(pixels.get(0))
        .as("the middle of its line to a neighbour is red, as it is being edited")
        .isEqualTo(Theme.getDangerColor().getRGB() & 0xFFFFFF);
    assertThat(pixels.subList(1, 3))
        .as("its neighbour is tinted, a territory that is none is not")
        .containsExactly(1, 0);
  }

  @DisplayName("The map's background is the same under a dark theme")
  @Test
  void layerSquareFillsTheMapBackground() throws Exception {
    final List<Integer> pixels = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(MapProject.newEmpty());
          canvas.setSize(100, 100);
          canvas.setBackground(Color.BLACK);
          final BufferedImage shown = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
          final Graphics2D g = shown.createGraphics();
          canvas.paint(g);
          g.dispose();
          pixels.add(shown.getRGB(50, 50) & 0xFFFFFF);
        });

    assertThat(pixels)
        .as("a map without picture shows the fixed map background, not the theme's")
        .containsExactly(MapCanvas.MAP_BACKGROUND.getRGB() & 0xFFFFFF);
  }

  @DisplayName("Draw's reference picture shows over the map while set, and goes when hidden")
  @Test
  void drawsReferenceOnlyWhileSet() throws Exception {
    // given
    final BufferedImage blue = new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = blue.createGraphics();
    g.setColor(Color.BLUE);
    g.fillRect(0, 0, 10, 10);
    g.dispose();
    final List<Integer> pixels = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(MapProject.newEmpty());
          canvas.setSize(100, 100);
          pixels.add(shown(canvas).getRGB(25, 25) & 0xFFFFFF);
          // a small picture scaled up to 80 x 80 at (10, 10), half see-through; at zoom 0.5
          canvas.showReference(
              new MapCanvas.Reference(blue, new Rectangle2D.Double(10, 10, 80, 80), 0.5f));
          pixels.add(shown(canvas).getRGB(25, 25) & 0xFFFFFF);
          pixels.add(shown(canvas).getRGB(2, 2) & 0xFFFFFF);
          canvas.hideReference();
          pixels.add(shown(canvas).getRGB(25, 25) & 0xFFFFFF);
        });

    // then
    final Color under = new Color(pixels.get(0));
    final Color over = new Color(pixels.get(1));
    assertThat(over.getBlue())
        .as("half blue over the map where it lies")
        .isGreaterThan(under.getBlue())
        .isLessThan(255);
    assertThat(pixels.get(2)).as("nothing beyond its edge").isEqualTo(pixels.get(0));
    assertThat(pixels.get(3)).as("gone once hidden").isEqualTo(pixels.get(0));
  }

  /** The picture map saved and opened again, Territory 1 a Forest, so it has a folder. */
  private MapProject givenForestMap() throws Exception {
    final MapProject made = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    made.loadPicture(picture, MapPicture.detect(picture));
    made.edit(g -> TerritoryXml.withEffect(g, EFFECT_LAND, "Forest"));
    made.saveAsNewMap("Effects", maps);
    return MapProject.open(made.getXmlFile().orElseThrow());
  }

  private static void givenForestPicture(final MapProject project) throws Exception {
    final BufferedImage forest = new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = forest.createGraphics();
    g.setColor(Color.MAGENTA);
    g.fillRect(0, 0, 20, 20);
    g.dispose();
    final Path pictures = project.getFiles().folder().orElseThrow().resolve("territoryEffects");
    Files.createDirectories(pictures);
    ImageIO.write(forest, "png", pictures.resolve("Forest.png").toFile());
  }

  /** Where the effect is drawn on the screen at the canvas' zoom of 0.5, its top left corner. */
  private static Point effectOnScreen(final MapProject project) {
    final Point at = project.getFiles().effectPlaces(EFFECT_LAND, 1).getFirst();
    return new Point(at.x / 2, at.y / 2);
  }

  private static MapCanvas givenCanvas(final MapProject project) {
    final MapCanvas canvas = new MapCanvas(project);
    canvas.setSize(400, 300);
    canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    // the picture's tiles would be read in the background, past the end of the test
    canvas.hidePicture();
    return canvas;
  }

  @DisplayName("The relief hides while borders are drawn and shows again after")
  @Test
  void reliefHidesWhileDrawing() throws Exception {
    // given
    final List<Integer> pixels = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasWithMagentaRelief();
          pixels.add(shown(canvas).getRGB(10, 10) & 0xFFFFFF);
          canvas.hideRelief();
          pixels.add(shown(canvas).getRGB(10, 10) & 0xFFFFFF);
          canvas.showRelief();
          pixels.add(shown(canvas).getRGB(10, 10) & 0xFFFFFF);
        });

    // then
    assertThat(new Color(pixels.get(0)).getGreen())
        .as("the magenta relief over the picture")
        .isLessThan(100);
    assertThat(pixels.get(1)).as("the picture alone while drawing").isNotEqualTo(pixels.get(0));
    assertThat(pixels.get(2)).as("the relief again after").isEqualTo(pixels.get(0));
  }

  /** At zoom 1, as below 0.6 the smaller copy is made in the background. */
  private static MapCanvas givenCanvasWithMagentaRelief() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final BufferedImage relief =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = relief.createGraphics();
    g.setColor(Color.MAGENTA);
    g.fillRect(0, 0, relief.getWidth(), relief.getHeight());
    g.dispose();
    project.setRelief(relief);
    final MapCanvas canvas = new MapCanvas(project);
    canvas.setSize(400, 300);
    canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    canvas.zoomBy(2);
    return canvas;
  }

  @DisplayName("With an effect brush the map shows the effect's picture where the game draws it")
  @Test
  void effectBrushShowsEffectPictures() throws Exception {
    // given
    final MapProject project = givenForestMap();
    givenForestPicture(project);
    final List<Integer> pixels = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas(project);
          // 20 px at zoom 0.5 would be 10, so it is drawn 14 px, its middle 7 px in
          final Point at = effectOnScreen(project);
          pixels.add(shown(canvas).getRGB(at.x + 7, at.y + 7) & 0xFFFFFF);
          canvas.showEffects(Optional.of("Forest"));
          pixels.add(shown(canvas).getRGB(at.x + 7, at.y + 7) & 0xFFFFFF);
          pixels.add(shown(canvas).getRGB(at.x + 12, at.y + 12) & 0xFFFFFF);
          canvas.hideEffects();
          pixels.add(shown(canvas).getRGB(at.x + 7, at.y + 7) & 0xFFFFFF);
        });

    // then
    assertThat(pixels.get(0)).as("no effects without the brush").isNotEqualTo(0xFF00FF);
    assertThat(pixels.subList(1, 3))
        .as("the picture at the effect's place, at least 14 screen px")
        .containsExactly(0xFF00FF, 0xFF00FF);
    assertThat(pixels.get(3)).as("gone once the brush is left").isNotEqualTo(0xFF00FF);
  }

  @DisplayName("An effect without a picture shows as a dark badge with its letter")
  @Test
  void effectWithoutPictureShowsBadge() throws Exception {
    // given
    final MapProject project = givenForestMap();
    final List<Integer> brightness = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas(project);
          final Point at = effectOnScreen(project);
          // left in the round badge, beside its letter
          brightness.add(brightness(shown(canvas).getRGB(at.x + 3, at.y + 9)));
          canvas.showEffects(Optional.empty());
          brightness.add(brightness(shown(canvas).getRGB(at.x + 3, at.y + 9)));
        });

    // then
    assertThat(brightness.get(1))
        .as("the badge darkens the map where the effect is")
        .isLessThan(brightness.get(0) - 100);
  }

  /** Presses the button at the first point, drags through the others, releases at the last. */
  private static void stroke(final MapCanvas canvas, final int button, final Point... points) {
    final int mask =
        button == MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK;
    for (int i = 0; i < points.length; i++) {
      final int id =
          i == 0
              ? MouseEvent.MOUSE_PRESSED
              : i == points.length - 1 ? MouseEvent.MOUSE_RELEASED : MouseEvent.MOUSE_DRAGGED;
      canvas.dispatchEvent(
          new MouseEvent(
              canvas,
              id,
              System.currentTimeMillis(),
              id == MouseEvent.MOUSE_RELEASED ? 0 : mask,
              points[i].x,
              points[i].y,
              points[i].x,
              points[i].y,
              1,
              false,
              button));
    }
  }

  @DisplayName("A left drag with a brush paints every territory it passes, once, in one stroke")
  @Test
  void dragPaintsTerritoriesPassed() throws Exception {
    // given
    final List<List<String>> strokes = new ArrayList<>();
    final List<String> clicked = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.onTerritoryClick(clicked::add);
          canvas.paintStrokes(strokes::add);
          // into the right neighbour in one jump, down into the third and back
          stroke(
              canvas,
              MouseEvent.BUTTON1,
              new Point(50, 25),
              new Point(150, 25),
              new Point(150, 80),
              new Point(150, 25),
              new Point(150, 25));
          // a right drag still moves the map
          stroke(
              canvas,
              MouseEvent.BUTTON3,
              new Point(50, 25),
              new Point(150, 80),
              new Point(150, 80));
        });

    // then
    assertThat(strokes).as("one stroke, the right drag none").hasSize(1);
    assertThat(strokes.getFirst())
        .as("three territories, each once")
        .hasSize(3)
        .doesNotHaveDuplicates();
    assertThat(clicked).as("a drag is no click").isEmpty();
  }

  @DisplayName(
      "Esc drops a paint stroke begun: the rest of the drag paints nothing; only without a stroke"
          + " Esc does what the tool says, eg back to Select")
  @Test
  void escapeDropsTheStrokeFirst() throws Exception {
    // given
    final List<List<String>> strokes = new ArrayList<>();
    final List<String> left = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.paintStrokes(strokes::add);
          canvas.onEscape(Optional.of(() -> left.add("left")));
          final KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
          final Runnable press =
              () ->
                  SwingUtilities.notifyAction(
                      canvas
                          .getActionMap()
                          .get(canvas.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape)),
                      escape,
                      new KeyEvent(
                          canvas,
                          KeyEvent.KEY_PRESSED,
                          0,
                          0,
                          KeyEvent.VK_ESCAPE,
                          KeyEvent.CHAR_UNDEFINED),
                      canvas,
                      0);
          final java.util.function.BiConsumer<Integer, Point> mouse =
              (id, at) ->
                  canvas.dispatchEvent(
                      new MouseEvent(
                          canvas,
                          id,
                          System.currentTimeMillis(),
                          id == MouseEvent.MOUSE_RELEASED ? 0 : InputEvent.BUTTON1_DOWN_MASK,
                          at.x,
                          at.y,
                          1,
                          false,
                          MouseEvent.BUTTON1));
          mouse.accept(MouseEvent.MOUSE_PRESSED, new Point(50, 25));
          mouse.accept(MouseEvent.MOUSE_DRAGGED, new Point(150, 25));
          press.run();
          left.add("after the first Esc");
          mouse.accept(MouseEvent.MOUSE_DRAGGED, new Point(150, 80));
          mouse.accept(MouseEvent.MOUSE_RELEASED, new Point(150, 80));
          press.run();
        });

    // then
    assertThat(strokes).as("the dropped stroke paints nothing, nor does the drag's rest").isEmpty();
    assertThat(left)
        .as("the first Esc only drops the stroke, the second leaves")
        .containsExactly("after the first Esc", "left");
  }

  @DisplayName("A click with a brush stays a click; without a brush a drag paints nothing")
  @Test
  void clickIsNoStroke() throws Exception {
    // given
    final List<List<String>> strokes = new ArrayList<>();
    final List<String> clicked = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.onTerritoryClick(clicked::add);
          canvas.paintStrokes(strokes::add);
          click(canvas, new Point(50, 25), 1);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_CLICKED, new Point(50, 25)));
          canvas.stopEditingPlaces();
          stroke(
              canvas,
              MouseEvent.BUTTON1,
              new Point(50, 25),
              new Point(150, 25),
              new Point(150, 25));
        });

    // then
    assertThat(clicked).as("the click chooses or paints one territory").hasSize(1);
    assertThat(strokes).as("no stroke from a click, nor once painting ended").isEmpty();
  }

  @DisplayName("A circle dragged from corner to corner is given closed; Esc in the drag drops it")
  @Test
  void circleIsClosedAndEscDropsIt() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawCircle(lines::add);
          stroke(
              canvas, MouseEvent.BUTTON1, new Point(20, 20), new Point(80, 60), new Point(80, 60));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, new Point(20, 20)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(80, 60)));
          press(canvas, KeyEvent.VK_ESCAPE);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(80, 60)));
        });

    // then
    assertThat(lines).as("only the first circle").hasSize(1);
    final List<Point> circle = lines.getFirst();
    assertThat(circle.getLast()).as("closed").isEqualTo(circle.getFirst());
    assertThat(circle)
        .as("within its corners, in map px at zoom 0.5")
        .allMatch(p -> p.x >= 40 && p.x <= 160 && p.y >= 40 && p.y <= 120)
        .anyMatch(p -> p.x == 40)
        .anyMatch(p -> p.y == 120);
  }

  @DisplayName("A stroke back to where it began still paints what it passed")
  @Test
  void strokeBackToItsStartPaints() throws Exception {
    // given
    final List<List<String>> strokes = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.paintStrokes(strokes::add);
          stroke(
              canvas,
              MouseEvent.BUTTON1,
              new Point(50, 25),
              new Point(150, 25),
              new Point(50, 25),
              new Point(50, 25));
        });

    // then
    assertThat(strokes).as("one stroke, though released at its start").hasSize(1);
    assertThat(strokes.getFirst()).as("both territories it passed").hasSize(2);
  }

  @DisplayName("Esc drops a dragged line; the rest of that drag does not move the map")
  @Test
  void escapedLineDragDoesNotPan() throws Exception {
    // given
    final List<Point> views = new ArrayList<>();
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          final JViewport viewport = new JViewport();
          viewport.setView(canvas);
          viewport.setSize(200, 150);
          canvas.setSize(800, 600);
          viewport.setViewPosition(new Point(100, 100));
          canvas.drawLine(lines::add);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, new Point(300, 300)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(310, 310)));
          press(canvas, KeyEvent.VK_ESCAPE);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_DRAGGED, new Point(350, 350)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(350, 350)));
          views.add(viewport.getViewPosition());
        });

    // then
    assertThat(views).as("the map where it was").containsExactly(new Point(100, 100));
    assertThat(lines).as("no line drawn").isEmpty();
  }

  @DisplayName("Political: the nations of one alliance in shades of its hue, another in its own")
  @Test
  void alliancesInShadesOfTheirHue() {
    // given
    final var game = GameRulesXmlTest.givenG40();

    // when
    final var colors = MapCanvas.allianceColors(game);

    // then
    final float germans = hue(colors.get("Germans"));
    assertThat(colors.get("Germans"))
        .as("two Axis nations told apart")
        .isNotEqualTo(colors.get("Japanese"));
    assertThat(Math.abs(germans - hue(colors.get("Japanese"))))
        .as("but in one hue, as they are one side")
        .isLessThan(0.02f);
    assertThat(Math.abs(germans - hue(colors.get("Russians"))))
        .as("the Allies in another hue")
        .isGreaterThan(0.1f);
  }

  private static float hue(final Color color) {
    return Color.RGBtoHSB(color.getRed(), color.getGreen(), color.getBlue(), null)[0];
  }

  @DisplayName("Political: land of a nation in no alliance is grey as land without an owner")
  @Test
  void noAllianceIsGrey() throws Exception {
    // given
    final List<Integer> pixels = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapProject project = givenOwnedBy("Loner", "");
          final MapCanvas canvas = givenCanvas(project);
          canvas.setMode(MapMode.POLITICAL);
          pixels.add(shown(canvas).getRGB(50, 25));
          project.edit(game -> MapXml.withOwner(game, EFFECT_LAND, null));
          pixels.add(shown(canvas).getRGB(50, 25));
          project.edit(game -> MapXml.withOwner(game, EFFECT_LAND, "Loner"));
          project.edit(game -> MapXml.withAlliance(game, "Loner", "Axis"));
          pixels.add(shown(canvas).getRGB(50, 25));
        });

    // then
    assertThat(pixels.get(0)).as("no alliance: as no owner").isEqualTo(pixels.get(1));
    assertThat(pixels.get(2))
        .as("in an alliance it has the alliance's color")
        .isNotEqualTo(pixels.get(1));
  }

  /** The test picture's map, Territory 1 owned by a new nation in this alliance, none for blank. */
  private static MapProject givenOwnedBy(final String nation, final String alliance) {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    project.edit(
        game ->
            MapXml.withOwner(
                MapXml.withAlliance(MapXml.withNation(game, nation), nation, alliance),
                EFFECT_LAND,
                nation));
    return project;
  }

  @DisplayName("Owners and Game show land solid in its owner's color, as the game, borders kept")
  @Test
  void landInItsOwnersColor() throws Exception {
    // given
    final Color owner = new Color(0x20, 0x30, 0x60);
    final List<Integer> land = new ArrayList<>();
    final List<Integer> border = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenLandOwnedIn(owner, "false");
          for (final MapMode mode : List.of(MapMode.OWNERS, MapMode.GAME)) {
            canvas.setMode(mode);
            final BufferedImage shown = shown(canvas);
            land.add(shown.getRGB(20, 90) & 0xFFFFFF);
            land.add(shown.getRGB(380, 90) & 0xFFFFFF);
            border.add(brightness(shown.getRGB(200, 90)));
          }
        });

    // then
    assertThat(land)
        .as("the owner's color itself, not mixed with the picture's pink and green")
        .containsOnly(owner.getRGB() & 0xFFFFFF);
    assertThat(border)
        .as("the line between two territories of one owner still shows, darker than their color")
        .allMatch(b -> b < brightness(owner.getRGB()) - 40);
  }

  @DisplayName("On a map with map blends the owner's color stays see-through over the picture")
  @Test
  void blendedMapShowsThePicture() throws Exception {
    // given
    final Color owner = new Color(0x20, 0x30, 0x60);
    final List<Integer> land = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenLandOwnedIn(owner, "true");
          for (final MapMode mode : List.of(MapMode.OWNERS, MapMode.GAME)) {
            canvas.setMode(mode);
            land.add(brightness(shown(canvas).getRGB(20, 90)));
          }
        });

    // then
    assertThat(land)
        .as("the light picture shows through the dark color")
        .allMatch(b -> b > brightness(owner.getRGB()) + 40);
  }

  @DisplayName(
      "While the relief is hidden to draw borders, the owner's color is see-through, so the lines"
          + " drawn into the picture show; solid again after")
  @Test
  void pictureShowsWhileDrawingBorders() throws Exception {
    // given
    final Color owner = new Color(0x20, 0x30, 0x60);
    final List<Integer> land = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenLandOwnedIn(owner, "false");
          canvas.setMode(MapMode.OWNERS);
          canvas.hideRelief();
          land.add(brightness(shown(canvas).getRGB(20, 90)));
          canvas.showRelief();
          land.add(brightness(shown(canvas).getRGB(20, 90)));
        });

    // then
    assertThat(land.get(0))
        .as("the light picture shows through the dark color while drawing")
        .isGreaterThan(brightness(owner.getRGB()) + 40);
    assertThat(land.get(1)).as("solid again").isEqualTo(brightness(owner.getRGB()));
  }

  /**
   * The test picture's two upper territories owned by one nation of this color, map.mapBlends as
   * given; at zoom 1, as below 0.6 the smaller copy is made in the background.
   */
  private static MapCanvas givenLandOwnedIn(final Color color, final String blends) {
    final MapProject project = givenOwnedBy("Loner", "");
    final String beside = project.getFiles().territoryAt(300, 50).orElseThrow();
    project.edit(game -> MapXml.withOwner(game, beside, "Loner"));
    project.editFiles(
        files ->
            files
                .withProperty("color.Loner", String.format("%06X", color.getRGB() & 0xFFFFFF))
                .withProperty("map.mapBlends", blends));
    final MapCanvas canvas = new MapCanvas(project);
    canvas.setSize(400, 300);
    canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    canvas.zoomBy(2);
    return canvas;
  }

  @DisplayName("Political: nations of different alliances clearly apart, and apart from the sea")
  @Test
  void allianceColorsClearlyApart() {
    // given
    final Game game = givenAlliancesOfThree(6);
    final List<Double> fromSea = new ArrayList<>();
    final List<Double> acrossAlliances = new ArrayList<>();

    // when
    final var colors = MapCanvas.allianceColors(game);
    for (final String nation : colors.keySet()) {
      fromSea.add(distance(colors.get(nation), MapCanvas.SEA));
      for (final String other : colors.keySet()) {
        if (nation.charAt(0) != other.charAt(0)) {
          acrossAlliances.add(distance(colors.get(nation), colors.get(other)));
        }
      }
    }

    // then
    assertThat(fromSea).as("no side's land reads as sea").allMatch(d -> d > 30);
    assertThat(acrossAlliances)
        .as("no nation looks like one of another side, also in its shades")
        .allMatch(d -> d > 20);
  }

  /** A game with this many alliances "A".."F" of three nations each, eg "A1". */
  private static Game givenAlliancesOfThree(final int alliances) {
    Game game = MapProject.newEmpty().game();
    for (int i = 0; i < alliances; i++) {
      final String alliance = String.valueOf((char) ('A' + i));
      for (int k = 1; k <= 3; k++) {
        game = MapXml.withAlliance(MapXml.withNation(game, alliance + k), alliance + k, alliance);
      }
    }
    return game;
  }

  /** How far apart two colors look: CIE76 in Lab. */
  private static double distance(final Color a, final Color b) {
    final double[] x = lab(a);
    final double[] y = lab(b);
    return Math.sqrt(
        Math.pow(x[0] - y[0], 2) + Math.pow(x[1] - y[1], 2) + Math.pow(x[2] - y[2], 2));
  }

  private static double[] lab(final Color color) {
    final double r = linear(color.getRed());
    final double g = linear(color.getGreen());
    final double b = linear(color.getBlue());
    final double x = labPart((0.4124 * r + 0.3576 * g + 0.1805 * b) / 0.95047);
    final double y = labPart(0.2126 * r + 0.7152 * g + 0.0722 * b);
    final double z = labPart((0.0193 * r + 0.1192 * g + 0.9505 * b) / 1.08883);
    return new double[] {116 * y - 16, 500 * (x - y), 200 * (y - z)};
  }

  private static double linear(final int channel) {
    final double c = channel / 255.0;
    return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
  }

  private static double labPart(final double v) {
    return v > 0.008856 ? Math.cbrt(v) : 7.787 * v + 16 / 116.0;
  }

  @DisplayName("Political: a nation in two alliances counts in its first, an empty one is left out")
  @Test
  void nationInTwoAlliancesCountsInItsFirst() {
    // given
    final Game game = givenGermansAlsoIn("Allies");

    // when
    final var nations = MapCanvas.allianceNations(game);
    final var colors = MapCanvas.allianceColors(game);

    // then
    assertThat(nations.get("Allies")).as("not listed under its second").doesNotContain("Germans");
    assertThat(nations.get("Axis")).as("listed under its first").contains("Germans");
    assertThat(Math.abs(hue(colors.get("Germans")) - hue(colors.get("Japanese"))))
        .as("in its first alliance's hue")
        .isLessThan(0.02f);
    assertThat(MapCanvas.allianceNations(givenGermansAlsoIn("Neutral")))
        .as("an alliance no nation has first spends no chip and no hue")
        .doesNotContainKey("Neutral");
  }

  /** G40 with the Germans also in this alliance, after their Axis. */
  private static Game givenGermansAlsoIn(final String alliance) {
    final Game game = GameRulesXmlTest.givenG40();
    final List<PlayerList.Alliance> alliances =
        new ArrayList<>(game.getPlayerList().getAlliances());
    alliances.add(PlayerList.Alliance.builder().player("Germans").alliance(alliance).build());
    return game.toBuilder()
        .playerList(game.getPlayerList().toBuilder().alliances(alliances).build())
        .build();
  }

  /** The texts of the right-click menu at the point; none without a menu. */
  private static List<String> menuTexts(final MapCanvas canvas, final Point at) {
    return canvas.placesMenu(at).stream()
        .flatMap(menu -> Stream.of(menu.getComponents()))
        .map(item -> ((JMenuItem) item).getText())
        .toList();
  }

  private static void choose(final MapCanvas canvas, final Point at, final String text) {
    Stream.of(canvas.placesMenu(at).orElseThrow().getComponents())
        .map(JMenuItem.class::cast)
        .filter(item -> item.getText().equals(text))
        .findFirst()
        .orElseThrow()
        .doClick();
  }

  @DisplayName("A right-click where places show offers what is shown there, each item one step")
  @Test
  void rightClickMenuForPlaces() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<List<String>> menus = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          final double z = canvas.getZoom();
          final List<Point> units = project.getFiles().unitPlaces(EFFECT_LAND);
          final Point onUnit =
              new Point((int) (units.getFirst().x * z) + 3, (int) (units.getFirst().y * z) + 3);
          menus.add(menuTexts(canvas, onUnit));
          choose(canvas, onUnit, "Add a unit place here");
          seen.add(project.getFiles().unitPlaces(EFFECT_LAND).size() - units.size());
          choose(canvas, onUnit, "Remove this unit place");
          seen.add(project.getFiles().unitPlaces(EFFECT_LAND).size() - units.size());
          choose(canvas, onUnit, "Units overflow to the left");
          seen.add(project.getFiles().overflowsToLeft(EFFECT_LAND));
          menus.add(menuTexts(canvas, onUnit));
          // the names shown alone: a name's place set at the click, then taken away there
          canvas.showPlaces(MapCanvas.ShownPlaces.NONE.with(MapFiles.Marker.NAME));
          final Point free = new Point(onUnit.x + 1, onUnit.y + 1);
          menus.add(menuTexts(canvas, free));
          final MapFiles before = project.getFiles();
          choose(canvas, free, "Put here: Name");
          // the name's mark, on the middle of its text, is where the click was
          final Point mark =
              project
                  .getFiles()
                  .markerMiddle(
                      project.game(),
                      MapFiles.Marker.NAME,
                      EFFECT_LAND,
                      project
                          .getFiles()
                          .places()
                          .markers(MapFiles.Marker.NAME)
                          .get(EFFECT_LAND)
                          .getFirst());
          seen.add(mark);
          menus.add(menuTexts(canvas, free));
          choose(canvas, free, "Back to its found place: Name");
          seen.add(
              project.getFiles().places().markers(MapFiles.Marker.NAME).containsKey(EFFECT_LAND));
          project.undo();
          project.undo();
          seen.add(project.getFiles() == before);
          canvas.showPlaces(MapCanvas.ShownPlaces.NONE);
          menus.add(menuTexts(canvas, free));
          seen.add(new Point((int) Math.round(free.x / z), (int) Math.round(free.y / z)));
        });

    // then
    assertThat(menus)
        .as("on a unit place; flipped; names shown, none set; on the set name; no places shown")
        .containsExactly(
            List.of(
                "Add a unit place here", "Remove this unit place", "Units overflow to the left"),
            List.of(
                "Add a unit place here", "Remove this unit place", "Units overflow to the right"),
            List.of("Put here: Name"),
            List.of("Put here: Name", "Back to its found place: Name"),
            List.of());
    assertThat(seen.subList(0, 6))
        .as("a place more, then as many as before, to the left, the name's mark at the click,"
            + " then found again, each one step")
        .containsExactly(1, 0, true, seen.get(6), false, true);
  }

  @DisplayName("The map binds no Ctrl+O: it stays the window's Open a map")
  @Test
  void ctrlOStaysTheWindowsOpen() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<Object> bound = new ArrayList<>();

    // when: the chosen territory's unit places show
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          canvas.setSelected(EFFECT_LAND);
          bound.add(
              String.valueOf(
                  canvas
                      .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                      .get(KeyStroke.getKeyStroke(KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK))));
        });

    // then
    assertThat(bound).as("no action of the map on Ctrl+O").containsExactly("null");
  }

  @DisplayName("A capital's place shows the flag as the game draws it, from the place's top left;"
      + " the overflow arrow follows the side")
  @Test
  void capitalFlagAndOverflowArrow() throws Exception {
    // given: a capital, its place and the unit places shown
    final MapProject project = MapProject.newEmpty();
    final List<Integer> changed = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          project.edit(game -> MapXml.withNation(game, "Red"));
          project.edit(game -> MapXml.withCapital(game, EFFECT_LAND, "Red"));
          final BufferedImage withoutCapitals = shown(canvas);
          canvas.showPlaces(
              MapCanvas.ShownPlaces.NONE
                  .with(MapCanvas.PlaceKind.UNITS)
                  .with(MapFiles.Marker.CAPITAL));
          final BufferedImage toRight = shown(canvas);
          changed.add(changedPixels(withoutCapitals, toRight));
          project.flipOverflow(EFFECT_LAND);
          changed.add(changedPixels(toRight, shown(canvas)));
        });

    // then
    assertThat(changed.get(0))
        .as("the capital's marker, a flag's size, drawn once capitals show")
        .isGreaterThan(400);
    assertThat(changed.get(1)).as("the arrow drawn on the other side").isGreaterThan(10);
  }

  @DisplayName("An arrow key moves the place under the mouse whatever has the focus, but a text")
  @Test
  void arrowKeyNudgesFromAnyFocusButAText() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<Boolean> taken = new ArrayList<>();
    final List<Point> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          final double z = canvas.getZoom();
          final Point unit = project.getFiles().unitPlaces(EFFECT_LAND).getFirst();
          seen.add(unit);
          final Point onUnit = new Point((int) (unit.x * z) + 3, (int) (unit.y * z) + 3);
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, onUnit));
          taken.add(canvas.nudgeByKey(pressed(new JTextField(), KeyEvent.VK_RIGHT)));
          // eg a button in the inspector's scroll pane, which takes the plain arrow keys itself;
          // asked directly, as a test has no screen for a focused window to send the key through
          taken.add(canvas.nudgeByKey(pressed(new JButton(), KeyEvent.VK_RIGHT)));
          taken.add(canvas.nudgeByKey(pressed(new JButton(), KeyEvent.VK_A)));
          seen.add(project.getFiles().unitPlaces(EFFECT_LAND).getFirst());
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_EXITED, onUnit));
          taken.add(canvas.nudgeByKey(pressed(new JButton(), KeyEvent.VK_RIGHT)));
        });

    // then
    assertThat(taken)
        .as("not from a text field; from a button; no other key; not once the mouse left the map")
        .containsExactly(false, true, false, false);
    assertThat(seen.get(1))
        .as("one pixel to the right, once")
        .isEqualTo(new Point(seen.getFirst().x + 1, seen.getFirst().y));
  }

  @DisplayName("With the mouse over the map the keys move and remove the overlay's chosen item")
  @Test
  void keysActOnOverlayChosenItem() throws Exception {
    // given an overlay whose item 0 is chosen
    final MapProject project = MapProject.newEmpty();
    final List<String> done = new ArrayList<>();
    final List<Boolean> taken = new ArrayList<>();
    final MapCanvas.Overlay overlay =
        new MapCanvas.Overlay() {
          @Override
          public void paint(
              final Graphics2D g,
              final Rectangle region,
              final Optional<Integer> dragged,
              final Point by) {}

          @Override
          public Optional<Integer> itemAt(final Point onMap) {
            return Optional.empty();
          }

          @Override
          public void clicked(final Point onMap) {}

          @Override
          public void moved(final int item, final Point by) {
            done.add("moved " + item + " by " + by.x + "," + by.y);
          }

          @Override
          public Optional<Integer> chosen() {
            return Optional.of(0);
          }

          @Override
          public void remove(final int item) {
            done.add("removed " + item);
          }
        };

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          canvas.showOverlay(overlay);
          canvas.editOverlay();
          final Action delete = canvas.getActionMap().get("removePlace");
          final Point inside = new Point(50, 50);
          // the mouse not over the map yet
          taken.add(canvas.nudgeByKey(pressed(new JButton(), KeyEvent.VK_RIGHT)));
          delete.actionPerformed(new ActionEvent(canvas, 0, ""));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, inside));
          taken.add(canvas.nudgeByKey(pressed(new JTextArea(), KeyEvent.VK_RIGHT)));
          taken.add(canvas.nudgeByKey(pressed(new JButton(), KeyEvent.VK_RIGHT)));
          delete.actionPerformed(new ActionEvent(canvas, 0, ""));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_EXITED, inside));
          taken.add(canvas.nudgeByKey(pressed(new JButton(), KeyEvent.VK_DOWN)));
          delete.actionPerformed(new ActionEvent(canvas, 0, ""));
        });

    // then
    assertThat(taken)
        .as("not before the mouse is over the map, nor from a text; then yes; not once it left")
        .containsExactly(false, false, true, false);
    assertThat(done)
        .as("one pixel to the right, then removed, both only with the mouse over the map")
        .containsExactly("moved 0 by 1,0", "removed 0");
  }

  private static KeyEvent pressed(final JComponent focused, final int key) {
    return new KeyEvent(
        focused, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, key, KeyEvent.CHAR_UNDEFINED);
  }

  /** Pixels of the active place's deep orange line. */
  private static int deepOrangePixels(final BufferedImage image) {
    int count = 0;
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        final Color color = new Color(image.getRGB(x, y));
        if (color.getRed() > 200
            && color.getGreen() > 50
            && color.getGreen() < 90
            && color.getBlue() < 30) {
          count++;
        }
      }
    }
    return count;
  }

  @DisplayName("The place under the mouse stands out, also once nudged away, and Delete removes it")
  @Test
  void activePlaceStandsOutAndIsTheOneDeleted() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<Integer> deepOrange = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          final double z = canvas.getZoom();
          final List<Point> units = project.getFiles().unitPlaces(EFFECT_LAND);
          final Point onUnit =
              new Point((int) (units.getFirst().x * z) + 3, (int) (units.getFirst().y * z) + 3);
          deepOrange.add(deepOrangePixels(shown(canvas)));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_MOVED, onUnit));
          deepOrange.add(deepOrangePixels(shown(canvas)));
          // out from under the mouse: still the one the keys act on
          final Action far = canvas.getActionMap().get("nudgeDownFar");
          for (int i = 0; i < 12; i++) {
            far.actionPerformed(new ActionEvent(canvas, 0, ""));
          }
          final Point nudged = project.getFiles().unitPlaces(EFFECT_LAND).getFirst();
          seen.add(nudged.y - units.getFirst().y);
          deepOrange.add(deepOrangePixels(shown(canvas)));
          canvas.getActionMap().get("removePlace").actionPerformed(new ActionEvent(canvas, 0, ""));
          final List<Point> left = project.getFiles().unitPlaces(EFFECT_LAND);
          seen.add(units.size() - left.size());
          seen.add(left.contains(nudged));
          // the mouse stays: no key acts on the removed place's number again
          canvas.getActionMap().get("removePlace").actionPerformed(new ActionEvent(canvas, 0, ""));
          far.actionPerformed(new ActionEvent(canvas, 0, ""));
          seen.add(project.getFiles().unitPlaces(EFFECT_LAND).equals(left));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_EXITED, onUnit));
          deepOrange.add(deepOrangePixels(shown(canvas)));
        });

    // then
    assertThat(deepOrange.get(0)).as("no place stands out without the mouse").isZero();
    assertThat(deepOrange.get(1)).as("the place under the mouse").isGreaterThan(50);
    assertThat(deepOrange.get(2)).as("the nudged place, away from the mouse").isGreaterThan(50);
    assertThat(deepOrange.get(3)).as("none once the mouse left").isZero();
    assertThat(seen)
        .as("nudged 120 px down; Delete removed one place, the nudged one; more keys, no more")
        .containsExactly(120, 1, false, true);
  }

  @DisplayName("The right-click menu lays out the unit places of the territory clicked")
  @Test
  void rightClickMenuLaysOutTheTerritory() throws Exception {
    // given
    final MapProject project = MapProject.newEmpty();
    final List<String> asked = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          canvas.onLayOut((layout, territory) -> asked.add(layout + " in " + territory));
          final double z = canvas.getZoom();
          final Point unit = project.getFiles().unitPlaces(EFFECT_LAND).getFirst();
          final Point onUnit = new Point((int) (unit.x * z) + 3, (int) (unit.y * z) + 3);
          choose(canvas, onUnit, "Lay out round the center");
          choose(canvas, onUnit, "Lay out in rows below the center");
        });

    // then
    assertThat(asked)
        .as("each layout for the territory under the click")
        .containsExactly("SQUEEZE in " + EFFECT_LAND, "GRID in " + EFFECT_LAND);
  }

  @DisplayName("A flag is grabbed anywhere on it; a zone's flag says that it follows the center"
      + " until it is dragged")
  @Test
  void flagsAreGrabbedAsAWhole() throws Exception {
    // given: a capital and a kamikaze zone, neither with a place of its own
    final MapProject project = MapProject.newEmpty();
    final List<String> tips = new ArrayList<>();
    final List<Boolean> placed = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowingPlaces(project);
          project.edit(game -> MapXml.withNation(game, "Red"));
          project.edit(game -> MapXml.withCapital(game, EFFECT_LAND, "Red"));
          final String sea =
              project.getFiles().polygons().keySet().stream()
                  .filter(t -> MapXml.isWater(project.game(), t))
                  .findFirst()
                  .orElseThrow();
          project.edit(
              game ->
                  MapXml.withOption(
                      game,
                      new MapXml.AttachmentKey(
                          "territoryAttachment",
                          TerritoryAttachment.class.getName(),
                          "territory",
                          sea),
                      "kamikazeZone",
                      "true"));
          canvas.showPlaces(
              MapCanvas.ShownPlaces.NONE
                  .with(MapFiles.Marker.CAPITAL)
                  .with(MapFiles.Marker.KAMIKAZE));
          final double z = canvas.getZoom();
          final MapFiles files = project.getFiles();
          // well inside the flag, far from its middle
          final Point flag =
              files.markerPlace(project.game(), MapFiles.Marker.CAPITAL, EFFECT_LAND);
          final Point onFlag = new Point((int) (flag.x * z) + 4, (int) (flag.y * z) + 4);
          tips.add(canvas.getToolTipText(mouse(canvas, MouseEvent.MOUSE_MOVED, onFlag)));
          final Point zone =
              files.markerMiddle(
                  project.game(),
                  MapFiles.Marker.KAMIKAZE,
                  sea,
                  files.markerPlace(project.game(), MapFiles.Marker.KAMIKAZE, sea));
          final Point onZone = new Point((int) (zone.x * z), (int) (zone.y * z));
          tips.add(canvas.getToolTipText(mouse(canvas, MouseEvent.MOUSE_MOVED, onZone)));
          // the center's mark is above the flag that sits on it
          canvas.showPlaces(
              MapCanvas.ShownPlaces.NONE
                  .with(MapFiles.Marker.KAMIKAZE)
                  .with(MapCanvas.PlaceKind.CENTERS));
          final Point center = files.centers().get(sea);
          tips.add(
              canvas.getToolTipText(
                  mouse(
                      canvas,
                      MouseEvent.MOUSE_MOVED,
                      new Point((int) (center.x * z), (int) (center.y * z)))));
          // a unit place under the capital's flag is still the one grabbed
          canvas.showPlaces(
              MapCanvas.ShownPlaces.NONE
                  .with(MapCanvas.PlaceKind.UNITS)
                  .with(MapFiles.Marker.CAPITAL));
          final Rectangle capital =
              files.markerDrawn(project.game(), MapFiles.Marker.CAPITAL, EFFECT_LAND, flag);
          final Point underFlag =
              files.unitPlaces(EFFECT_LAND).stream()
                  .map(unit -> new Point(unit.x + 3, unit.y + 3))
                  .filter(capital::contains)
                  .filter(at -> at.distance(capital.getCenterX(), capital.getCenterY()) > 20)
                  .findFirst()
                  .orElseThrow();
          tips.add(
              canvas.getToolTipText(
                  mouse(
                      canvas,
                      MouseEvent.MOUSE_MOVED,
                      new Point((int) (underFlag.x * z), (int) (underFlag.y * z)))));
          canvas.showPlaces(
              MapCanvas.ShownPlaces.NONE
                  .with(MapFiles.Marker.CAPITAL)
                  .with(MapFiles.Marker.KAMIKAZE));
          placed.add(files.places().markers(MapFiles.Marker.KAMIKAZE).containsKey(sea));
          final Point to = new Point(onZone.x + 12, onZone.y);
          drag(canvas, onZone, to);
          placed.add(
              project.getFiles().places().markers(MapFiles.Marker.KAMIKAZE).containsKey(sea));
          tips.add(canvas.getToolTipText(mouse(canvas, MouseEvent.MOUSE_MOVED, to)));
        });

    // then
    assertThat(tips.get(0)).as("the flag's corner is the capital's place").startsWith("Capital · ");
    assertThat(tips.get(1))
        .as("without a line in its file the zone's flag is where the center is")
        .startsWith("Kamikaze · ")
        .contains("at the center");
    assertThat(tips.get(2)).as("the center on the flag's corner").startsWith("Center · ");
    assertThat(tips.get(3)).as("a unit place the flag covers").startsWith("Units ");
    assertThat(placed).as("the drag gives it a place of its own").containsExactly(false, true);
    assertThat(tips.get(4))
        .as("placed, it no longer follows the center")
        .startsWith("Kamikaze · ")
        .doesNotContain("at the center");
  }

  @DisplayName("A rectangle dragged from corner to corner is given closed; Shift makes a square")
  @Test
  void rectangleAndShiftSquare() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawRectangle(lines::add);
          stroke(
              canvas, MouseEvent.BUTTON1, new Point(20, 20), new Point(80, 60), new Point(80, 60));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_PRESSED, new Point(20, 20)));
          canvas.dispatchEvent(
              new MouseEvent(
                  canvas,
                  MouseEvent.MOUSE_DRAGGED,
                  System.currentTimeMillis(),
                  InputEvent.BUTTON1_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK,
                  80,
                  60,
                  80,
                  60,
                  1,
                  false,
                  MouseEvent.BUTTON1));
          canvas.dispatchEvent(mouse(canvas, MouseEvent.MOUSE_RELEASED, new Point(80, 60)));
        });

    // then
    assertThat(lines)
        .as("the box between the corners, then a square on the longer side, in map px at zoom 0.5")
        .containsExactly(
            MapCanvas.rectangle(new Point(40, 40), new Point(160, 120)),
            MapCanvas.rectangle(new Point(40, 40), new Point(160, 160)));
    assertThat(lines.getFirst())
        .as("closed, corner by corner")
        .containsExactly(
            new Point(40, 40),
            new Point(160, 40),
            new Point(160, 120),
            new Point(40, 120),
            new Point(40, 40));
  }

  @DisplayName("A polygon of clicked corners closes with a double-click; two corners are none")
  @Test
  void polygonClosesOnDoubleClick() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawPolygon(lines::add);
          click(canvas, new Point(10, 10), 1);
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(100, 80), 1);
          click(canvas, new Point(102, 81), 2);
          click(canvas, new Point(10, 10), 1);
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(102, 11), 2);
        });

    // then
    assertThat(lines)
        .as("one triangle, back at its first corner, in map px at zoom 0.5")
        .containsExactly(
            List.of(new Point(20, 20), new Point(200, 20), new Point(200, 160), new Point(20, 20)));
  }

  @DisplayName("A drag with the polygon tool is a freehand outline, given closed")
  @Test
  void lassoIsClosed() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawPolygon(lines::add);
          stroke(
              canvas,
              MouseEvent.BUTTON1,
              new Point(20, 20),
              new Point(80, 20),
              new Point(80, 60),
              new Point(20, 60),
              new Point(20, 60));
        });

    // then
    assertThat(lines)
        .as("the dragged points, closed, in map px at zoom 0.5")
        .containsExactly(
            List.of(
                new Point(40, 40),
                new Point(160, 40),
                new Point(160, 120),
                new Point(40, 120),
                new Point(40, 40)));
  }

  @DisplayName("A lasso closed 2 px from its start is given closed, not taken for a click")
  @Test
  void lassoEndingNearItsStart() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawPolygon(lines::add);
          stroke(
              canvas,
              MouseEvent.BUTTON1,
              new Point(20, 20),
              new Point(80, 20),
              new Point(80, 60),
              new Point(22, 20),
              new Point(22, 20));
        });

    // then
    assertThat(lines)
        .as("the dragged points, closed, in map px at zoom 0.5")
        .containsExactly(
            List.of(
                new Point(40, 40),
                new Point(160, 40),
                new Point(160, 120),
                new Point(44, 40),
                new Point(40, 40)));
  }

  @DisplayName("A river's line is a drag drawn freehand, open, or points clicked to a double-click")
  @Test
  void lineFreehandOrByPoints() throws Exception {
    // given
    final List<List<Point>> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          canvas.drawLineFreehandOrByPoints(lines::add);
          stroke(
              canvas,
              MouseEvent.BUTTON1,
              new Point(20, 20),
              new Point(80, 20),
              new Point(80, 60),
              new Point(80, 60));
          click(canvas, new Point(10, 10), 1);
          click(canvas, new Point(100, 10), 1);
          click(canvas, new Point(102, 11), 2);
        });

    // then
    assertThat(lines)
        .as("the drag's points, not closed, then the clicked ones, in map px at zoom 0.5")
        .containsExactly(
            List.of(new Point(40, 40), new Point(160, 40), new Point(160, 120)),
            List.of(new Point(20, 20), new Point(200, 20)));
  }
}
