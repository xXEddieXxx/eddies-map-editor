package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.FlatLightLaf;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.KeyEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.DefaultButtonModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.UnsupportedLookAndFeelException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

final class MapViewTest {
  private static final String TEXT = "Paint owner: click land to give it to Germans.";

  @DisplayName("The zoom shows its widest value, 300 %, without cutting it")
  @Test
  void zoomFitsWidestValue() {
    final JButton zoom = givenZoomButton(givenMap());

    final Insets insets = zoom.getInsets();
    final int needed =
        zoom.getFontMetrics(zoom.getFont()).stringWidth("300 %") + insets.left + insets.right;

    assertThat(zoom.getPreferredSize().width)
        .as("wide enough for the most it zooms in, not \"50...\"")
        .isGreaterThanOrEqualTo(needed);
  }

  @DisplayName("A line drawn into the picture keeps the view where it is, no fit")
  @Test
  void drawnLineKeepsTheView() throws Exception {
    // given: the map at 100 %, more than fits its small view
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapView[] map = new MapView[1];
    final List<String> zoom = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          map[0] = new MapView(project, () -> {}, () -> {}, () -> {});
          map[0].setSize(300, 200);
          layOut(map[0]);
        });
    // the first fit, queued when the map showed, has run
    SwingUtilities.invokeAndWait(
        () -> {
          layOut(map[0]);
          givenZoomButton(map[0]).doClick();
          zoom.add(givenZoomButton(map[0]).getText());
        });

    // when
    SwingUtilities.invokeAndWait(
        () ->
            project.drawBorder(
                new MapProject.BorderLine(
                    List.of(new Point(10, 10), new Point(90, 90)), 2, Color.BLACK)));
    // a fit the line queued would run here
    SwingUtilities.invokeAndWait(() -> layOut(map[0]));
    SwingUtilities.invokeAndWait(() -> zoom.add(givenZoomButton(map[0]).getText()));

    // then
    assertThat(zoom.get(0)).as("zoomed to 100 %").isEqualTo("100 %");
    assertThat(zoom.get(1)).as("still 100 % after the line").isEqualTo("100 %");
  }

  /** Lays out every container down from the component, as a window on screen would. */
  /**
   * Lays out after every container forgot what it measured: without a screen none is valid, so a
   * changed text reaches no layout's kept sizes by itself.
   */
  private static void layOutAnew(final Component component) {
    for (int pass = 0; pass < 3; pass++) {
      forget(component);
      layOut(component);
    }
  }

  private static void forget(final Component component) {
    if (component instanceof Container container) {
      for (final Component child : container.getComponents()) {
        forget(child);
      }
      container.invalidate();
    }
  }

  private static void layOut(final Component component) {
    if (component instanceof Container container) {
      container.doLayout();
      for (final Component child : container.getComponents()) {
        layOut(child);
      }
    }
  }

  private static JButton givenZoomButton(final MapView map) {
    return all(map)
        .flatMap(
            c ->
                c instanceof JButton b && b.getText().endsWith(" %")
                    ? Stream.of(b)
                    : Stream.empty())
        .findFirst()
        .orElseThrow();
  }

  private static MapView givenMap() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    return new MapView(project, () -> {}, () -> {}, () -> {});
  }

  /** A new map: no picture, no territories. */
  private static MapView givenNewMap() {
    return new MapView(MapProject.newEmpty(), () -> {}, () -> {}, () -> {});
  }

  /** The minimap: territories, but no picture. */
  private static MapView givenMinimap() {
    return new MapView(
        new MapProject(Path.of("minimap.xml"), MapXmlTest.givenMinimap(), MapFiles.none()),
        () -> {},
        () -> {},
        () -> {});
  }

  /** A picture loaded, no territories found in it yet; finding them is counted. */
  private static MapView givenPictureOnly(final List<String> found) {
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(MapPictureTest.givenPicture());
    return new MapView(project, () -> {}, () -> found.add("found"), () -> {});
  }

  private static List<String> titles(final MapView map) {
    return all(map)
        .flatMap(c -> c instanceof JLabel label ? Stream.of(label.getText()) : Stream.empty())
        .toList();
  }

  /** Whether the component and every panel up to the map is visible. */
  private static boolean shown(final MapView map, final Class<?> kind) {
    return shownComponent(map, all(map).filter(kind::isInstance).findFirst().orElseThrow());
  }

  private static Optional<JButton> button(final MapView map, final String text) {
    return all(map)
        .flatMap(
            c -> c instanceof JButton b && text.equals(b.getText()) ? Stream.of(b) : Stream.empty())
        .findFirst();
  }

  private static Stream<Component> all(final Component component) {
    return component instanceof Container container
        ? Stream.concat(
            Stream.of(component), Stream.of(container.getComponents()).flatMap(MapViewTest::all))
        : Stream.of(component);
  }

  /** Whether the banner's text shows: it and every panel up to the map visible. */
  private static boolean bannerShown(final MapView map) {
    final Optional<Component> text =
        all(map)
            .filter(c -> c instanceof JLabel label && TEXT.equals(label.getText()))
            .findFirst();
    for (Component c = text.orElse(null); c != null && c != map; c = c.getParent()) {
      if (!c.isVisible()) {
        return false;
      }
    }
    return text.isPresent();
  }

  private static void pressEscape(final MapView map) {
    final MapCanvas canvas =
        all(map)
            .flatMap(c -> c instanceof MapCanvas m ? Stream.of(m) : Stream.empty())
            .findFirst()
            .orElseThrow();
    final KeyStroke escape = KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0);
    final Object action = canvas.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(escape);
    SwingUtilities.notifyAction(
        canvas.getActionMap().get(action),
        escape,
        new KeyEvent(
            canvas, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_ESCAPE, KeyEvent.CHAR_UNDEFINED),
        canvas,
        0);
  }

  @DisplayName("Without outlines the map says what to do next, without toolbar and legend")
  @Test
  void emptyStates() throws Exception {
    final List<List<String>> titles = new ArrayList<>();
    final List<Boolean> toolbarOrLegend = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          for (final MapView map :
              List.of(givenNewMap(), givenMinimap(), givenPictureOnly(new ArrayList<>()))) {
            titles.add(titles(map));
            toolbarOrLegend.add(shown(map, MapViewsBar.class) || shown(map, MapLegend.class));
          }
        });

    assertThat(titles.get(0)).as("a new map").contains("No map picture yet");
    assertThat(titles.get(1))
        .as("the minimap has 20 territories")
        .contains("20 territories, but no map picture");
    assertThat(titles.get(2)).as("a picture to make territories from").contains("Picture loaded");
    assertThat(toolbarOrLegend)
        .as("hidden in every empty state")
        .containsExactly(false, false, false);
  }

  @DisplayName("With outlines the map shows its toolbar and legend, and no \"?\"")
  @Test
  void mapShowsToolbarAndLegend() throws Exception {
    final List<Boolean> shown = new ArrayList<>();
    final List<Boolean> help = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          shown.add(shown(map, MapViewsBar.class));
          shown.add(shown(map, MapLegend.class));
          help.add(button(map, "?").isPresent());
        });

    assertThat(shown).as("toolbar and legend").containsExactly(true, true);
    assertThat(help).as("explanations live in tool tips and the banner").containsExactly(false);
  }

  @DisplayName(
      "The row above the map starts with the tool's heading and its controls by name; the views'"
          + " one button and the picture menu stand at its right end; the zoom floats over the map")
  @Test
  void viewsStartTheToolbar() throws Exception {
    // given
    final List<String> toolbar = new ArrayList<>();
    final List<Boolean> inLegend = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenToolbar(1400);
          toolbar.add(map.headingText().orElse(""));
          toolbar.addAll(toolbarTexts(map));
          inLegend.add(
              SwingUtilities.isDescendingFrom(
                  find(map, MapViewsBar.class), find(map, MapLegend.class)));
          // Fit is among the zoom's buttons, which float over the map, below the row
          final Component row = find(map, MapViewsBar.class).getParent().getParent();
          inLegend.add(
              all(map)
                  .filter(c -> c instanceof AbstractButton b
                      && "Fit the map (Ctrl+0)".equals(b.getToolTipText()))
                  .anyMatch(c -> SwingUtilities.isDescendingFrom(c, row)));
        });

    // then
    assertThat(toolbar)
        .as("the heading, then left to right the tool's own controls, then the views' one button"
            + " and the picture menu")
        .containsExactly(
            "Territories · select",
            "Select",
            "Paint ▾",
            "Places ▾",
            "Borders",
            "Reshape",
            "Join",
            "Names",
            "View: Game ▾",
            "▾");
    assertThat(inLegend)
        .as("the legend has only keys; the zoom is not in the row")
        .containsExactly(false, false);
  }

  @DisplayName("Every icon of the toolbar means one thing: no glyph shows twice")
  @Test
  void toolbarGlyphsAreUnique() throws Exception {
    // given
    final List<Icon> icons = new ArrayList<>();

    // when: with room, and short of it, where the tools show only their glyphs
    SwingUtilities.invokeAndWait(
        () ->
            inEditorsTheme(
                () -> {
                  for (final int width : List.of(1400, 470)) {
                    toolbarButtons(givenToolbar(width)).stream()
                        .map(AbstractButton::getIcon)
                        .filter(MakerIcon.class::isInstance)
                        .forEach(icons::add);
                  }
                }));

    // then: each glyph counts once
    final List<Icon> glyphs = icons.stream().distinct().toList();
    assertThat(glyphs)
        .as("Select, Paint's roller, the pin, Borders' pencil, Reshape, Join's link, Names' tag,"
            + " the Game view, the picture")
        .hasSize(9);
    assertThat(glyphs.stream().map(MapViewTest::painted))
        .as("and no two are drawn alike, eg the Game view is not the picture")
        .doesNotHaveDuplicates();
  }

  private static List<Integer> painted(final Icon icon) {
    final BufferedImage image =
        new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
    icon.paintIcon(null, image.getGraphics(), 0, 0);
    return IntStream.range(0, image.getWidth() * image.getHeight())
        .map(i -> image.getRGB(i % image.getWidth(), i / image.getWidth()))
        .boxed()
        .toList();
  }

  @DisplayName(
      "A badge on a color has words that read on it; an edit mode's badge is red again; a pill"
          + " without a way out has no button, one with it has Stop")
  @Test
  void badgeAndWayOutFollowTheMode() throws Exception {
    // given
    final Color land = new Color(0xE9DDB5);
    final List<Object> badge = new ArrayList<>();
    final List<Object> wayOut = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenToolbar(1400);
          map.showPill("Paints land", land, TEXT, new JLabel());
          final JLabel shown = map.bannerBadge().orElseThrow();
          badge.add(shown.getText());
          badge.add(shown.getBackground());
          badge.add(Theme.contrast(shown.getForeground(), shown.getBackground()) >= 4.5);
          wayOut.add(map.bannerButton().isPresent());
          final boolean[] left = new boolean[1];
          map.showPill("Places points", land, TEXT, new JLabel(), () -> left[0] = true);
          wayOut.add(
              map.bannerButton()
                  .map(b -> b.getAccessibleContext().getAccessibleName())
                  .orElse(""));
          map.bannerButton().orElseThrow().doClick();
          wayOut.add(left[0]);
          wayOut.add(map.bannerText().isPresent());
          map.showEditPill(TEXT, () -> {});
          badge.add(map.bannerBadge().orElseThrow().getBackground());
        });

    // then
    assertThat(badge)
        .as("the badge on its color with words that read; an edit mode's badge red again")
        .containsExactly("Paints land", land, true, Theme.getDangerColor());
    assertThat(wayOut)
        .as("no button for a tool that stays chosen; Stop for a mode, which leaves it and hides")
        .containsExactly(false, "Stop", true, false);
  }

  @DisplayName(
      "While a map is drawn the map keeps its place whatever the pill says, as the pill floats"
          + " over it: one line, three lines, or none")
  @Test
  void mapStaysWhereItIsWhileDrawing() throws Exception {
    // given
    final List<Integer> ys = new ArrayList<>();
    final List<Boolean> floats = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.setSize(900, 600);
          map.startDrawing();
          // twice, as the toolbar counts its lines in its layout
          layOutAnew(map);
          ys.add(mapTop(map));
          map.showPill("Draws borders", Color.DARK_GRAY, TEXT, new JLabel());
          layOutAnew(map);
          ys.add(mapTop(map));
          map.showPill(
              "Draws borders", Color.DARK_GRAY, (TEXT + " ").repeat(12), new JLabel(), () -> {});
          layOutAnew(map);
          ys.add(mapTop(map));
          final Rectangle pill = map.pillBounds().orElseThrow();
          floats.add(pill.y > ys.getLast() - 16);
          floats.add(pill.x >= 0 && pill.x + pill.width <= map.getWidth());
          map.hideBanner();
          layOutAnew(map);
          ys.add(mapTop(map));
        });

    // then
    assertThat(ys)
        .as("without a pill, with one line, with a long sentence wrapped, and after: one place")
        .containsOnly(ys.getFirst());
    assertThat(floats)
        .as("the pill lies over the map's room, inside it")
        .containsExactly(true, true);
  }

  @DisplayName(
      "In every tool the sheet lies in the middle of its room, and a click on it still finds the"
          + " territory at that pixel; while a map is drawn too")
  @Test
  void sheetIsCenteredWhileDrawing() throws Exception {
    // given
    final List<String> clicked = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          map.useFor(MapMode.GAME, new JPanel(), clicked::add);
          map.setSize(1200, 900);
          final MapCanvas canvas = find(map, MapCanvas.class);
          final String territory = MapXml.territories(project.game()).getFirst();
          final Point center = project.getFiles().centers().get(territory);
          layOut(map);
          layOut(map);
          final Point before = canvas.getLocation();
          map.startDrawing();
          layOut(map);
          layOut(map);
          // without the legend the room is higher: the same place across
          seen.add(canvas.getX() == before.x);
          final Container ground = canvas.getParent();
          final double zoom = canvas.getZoom();
          seen.add(canvas.getWidth() == (int) (picture.getWidth() * zoom));
          seen.add(Math.abs(2 * canvas.getX() + canvas.getWidth() - ground.getWidth()) <= 1);
          seen.add(canvas.getY() > 0);
          // a click where the territory's center is drawn on the sheet
          final Point at =
              new Point((int) Math.round(center.x * zoom), (int) Math.round(center.y * zoom));
          for (final int id :
              new int[] {
                MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED
              }) {
            canvas.dispatchEvent(
                new MouseEvent(
                    canvas,
                    id,
                    System.currentTimeMillis(),
                    InputEvent.BUTTON1_DOWN_MASK,
                    at.x,
                    at.y,
                    1,
                    false,
                    MouseEvent.BUTTON1));
          }
          seen.add(clicked.equals(List.of(territory)));
          map.endDrawing();
          layOut(map);
          layOut(map);
          seen.add(canvas.getLocation().equals(before));
        });

    // then
    assertThat(seen)
        .as("drawing or not, at one place: as big as the sheet at its zoom, in the middle across,"
            + " below the top; the click finds its territory")
        .containsExactly(true, true, true, true, true, true);
  }

  @DisplayName(
      "While a map is drawn a fitted sheet lies clear of the pill above it and of the zoom box at"
          + " its bottom right")
  @Test
  void fittedSheetIsFreeOfWhatFloats() throws Exception {
    // given
    final List<Boolean> free = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          map.setSize(900, 600);
          map.startDrawing();
          map.showPill("Draws borders", Color.DARK_GRAY, TEXT, new JLabel());
          layOutAnew(map);
          final MapCanvas canvas = find(map, MapCanvas.class);
          canvas.zoomToFit();
          layOutAnew(map);
          final Rectangle sheet =
              SwingUtilities.convertRectangle(canvas.getParent(), canvas.getBounds(), map);
          final Component zoom = givenZoomButton(map).getParent();
          final Component badge = map.bannerBadge().orElseThrow();
          free.add(
              !sheet.intersects(
                  SwingUtilities.convertRectangle(zoom.getParent(), zoom.getBounds(), map)));
          free.add(
              sheet.y
                  >= SwingUtilities.convertPoint(badge, 0, badge.getHeight(), map).y);
          // across it would reach under the zoom box: only its height keeps it clear
          free.add(
              sheet.x + sheet.width
                  > SwingUtilities.convertPoint(zoom, 0, 0, map).x);
        });

    // then
    assertThat(free)
        .as("the sheet does not lie under the zoom box nor under the pill, though as wide")
        .containsExactly(true, true, true);
  }

  @DisplayName(
      "While a map is drawn a drag that starts on the grey ground beside the sheet moves the map"
          + " and reaches no tool")
  @Test
  void dragOnTheGroundMovesTheMap() throws Exception {
    // given
    final List<String> clicked = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.useFor(MapMode.GAME, new JPanel(), clicked::add);
          map.setSize(500, 900);
          map.startDrawing();
          layOutAnew(map);
          final MapCanvas canvas = find(map, MapCanvas.class);
          // 800 x 600: wider than its room, less high
          canvas.zoomBy(2 / canvas.getZoom());
          layOutAnew(map);
          final Container ground = canvas.getParent();
          final JViewport viewport = (JViewport) ground.getParent();
          seen.add(canvas.getY() > 10);
          final int before = viewport.getViewPosition().x;
          int x = 300;
          for (final int id :
              new int[] {
                MouseEvent.MOUSE_PRESSED,
                MouseEvent.MOUSE_DRAGGED,
                MouseEvent.MOUSE_RELEASED,
                MouseEvent.MOUSE_CLICKED
              }) {
            x -= id == MouseEvent.MOUSE_DRAGGED ? 120 : 0;
            ground.dispatchEvent(
                new MouseEvent(
                    ground,
                    id,
                    System.currentTimeMillis(),
                    InputEvent.BUTTON1_DOWN_MASK,
                    x,
                    5,
                    x,
                    5,
                    1,
                    false,
                    MouseEvent.BUTTON1));
          }
          seen.add(viewport.getViewPosition().x - before);
        });

    // then
    assertThat(seen)
        .as("the ground shows above the sheet; a drag 120 px to the left there scrolls the map by it")
        .containsExactly(true, 120);
    assertThat(clicked).as("no click reaches the tool from the ground").isEmpty();
  }

  @DisplayName(
      "Zoomed out, where the game's name font is too small to read, the territories' names show"
          + " at a readable size: none over another, none much wider than its territory, worked"
          + " out once per zoom and change; at 100 % the names are the game's own")
  @Test
  void namesAreReadableZoomedOut() throws Exception {
    // given
    final List<List<PlacedName>> seen = new ArrayList<>();
    final List<Boolean> kept = new ArrayList<>();
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          project.loadPicture(picture, MapPicture.detect(picture));
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          map.setSize(1200, 900);
          layOut(map);
          final MapCanvas canvas = find(map, MapCanvas.class);
          for (final double zoom : new double[] {1, 0.5, 0.1}) {
            canvas.zoomBy(zoom / canvas.getZoom());
            seen.add(canvas.readableNames());
          }
          canvas.zoomBy(0.5 / canvas.getZoom());
          final List<PlacedName> first = canvas.readableNames();
          kept.add(canvas.readableNames() == first);
          project.editFiles(files -> files.withProperty("changed", "since"));
          kept.add(canvas.readableNames() == first);
        });

    // then
    assertThat(seen.get(0)).as("at 100 % the game's own names are drawn").isEmpty();
    final List<PlacedName> half = seen.get(1);
    assertThat(half.stream().map(PlacedName::name))
        .as("at 50 % the land's names show, each once")
        .isNotEmpty()
        .doesNotHaveDuplicates()
        .allMatch(name -> MapXml.territories(project.game()).contains(name));
    for (int i = 0; i < half.size(); i++) {
      for (int j = i + 1; j < half.size(); j++) {
        assertThat(half.get(i).box().intersects(half.get(j).box()))
            .as("%s and %s keep apart", half.get(i).name(), half.get(j).name())
            .isFalse();
      }
      final Rectangle area =
          project.getFiles().polygons().get(half.get(i).name()).getFirst().getBounds();
      assertThat(half.get(i).box().getWidth())
          .as("%s is not much wider than its territory on screen", half.get(i).name())
          .isLessThanOrEqualTo(1.5 * area.width * 0.5 + 8);
    }
    assertThat(seen.get(2)).as("at 10 % no name fits its territory: none shows").isEmpty();
    assertThat(kept)
        .as("the same list while nothing changed; made anew after a change")
        .containsExactly(true, false);
  }

  @DisplayName(
      "In every tool the map keeps its place when a mode's pill or the goal shows and hides: they"
          + " float over it, right under the toolbar's one row")
  @Test
  void mapStaysWhereItIs() throws Exception {
    // given
    final List<Integer> ys = new ArrayList<>();
    final List<Integer> toolbarBottom = new ArrayList<>();
    final List<Boolean> goalInPill = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenToolbar(1400);
          final Container row = find(map, MapViewsBar.class).getParent().getParent();
          toolbarBottom.add(SwingUtilities.convertPoint(row, 0, row.getHeight(), map).y);
          ys.add(mapTop(map));
          map.showNote(TEXT, () -> {});
          ys.add(mapTop(map));
          map.showEditPill(TEXT, () -> {});
          ys.add(mapTop(map));
          map.showStep(MapGuide.Step.Id.NATIONS);
          ys.add(mapTop(map));
          layOutAnew(map);
          final Rectangle pill = map.pillBounds().orElseThrow();
          final GoalStrip goal = find(map, GoalStrip.class);
          goalInPill.add(
              pill.contains(
                  SwingUtilities.convertRectangle(goal.getParent(), goal.getBounds(), map)));
          goalInPill.add(pill.x >= 0 && pill.x + pill.width <= map.getWidth());
          map.hideBanner();
          ys.add(mapTop(map));
        });

    // then
    assertThat(ys)
        .as("without a pill, with one, in an edit mode, with the goal, and after: one place")
        .containsOnly(toolbarBottom.getFirst());
    assertThat(goalInPill)
        .as("the goal's line has its place in the pill, above the sentence, inside the view")
        .containsExactly(true, true);
  }

  /** Where the map's frame, its scroll pane, starts in the view once that is laid out again. */
  private static int mapTop(final MapView map) {
    map.validate();
    layOut(map);
    final MapCanvas canvas = find(map, MapCanvas.class);
    return SwingUtilities.convertPoint(canvas.getParent().getParent(), 0, 0, map).y;
  }

  @DisplayName("At 1440 px every tool fits beside the views' button by its name; at 1280 px the"
      + " tools show their glyphs; none is cut")
  @Test
  void narrowToolbarCutsNothing() throws Exception {
    // given
    final List<String> toolbar = new ArrayList<>();
    final List<String> narrow = new ArrayList<>();
    final List<String> withBrush = new ArrayList<>();
    final List<String> borders = new ArrayList<>();
    final List<Boolean> fits = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            inEditorsTheme(
                () -> {
                  // the map's width at 1440 x 900 beside Territories' inspector
                  final MapView map = givenToolbar(888);
                  toolbar.addAll(toolbarTexts(map));
                  fits.add(cutNothing(map));
                  // and at 1280 x 800, where seven tools have no room for their names
                  final MapView small = givenToolbar(734);
                  narrow.addAll(toolbarTexts(small));
                  fits.add(cutNothing(small));
                  // and with a brush chosen, when Paint says what it paints
                  final MapProject project = MapProject.newEmpty();
                  final BufferedImage picture = MapPictureTest.givenPicture();
                  project.loadPicture(picture, MapPicture.detect(picture));
                  project.addNation("Red");
                  final MapView painting = new MapView(project, () -> {}, () -> {}, () -> {});
                  final TerritoriesEditor editor = new TerritoriesEditor(project, painting);
                  editor.showing();
                  editor.paintOwner("Red");
                  painting.setSize(888, 600);
                  layOutAnew(painting);
                  withBrush.addAll(toolbarTexts(painting));
                  fits.add(cutNothing(painting));
                  // and with Borders on, whose eight tools have the row to themselves
                  toolbarButton(painting, "Borders").doClick();
                  layOutAnew(painting);
                  borders.addAll(toolbarTexts(painting));
                  fits.add(cutNothing(painting));
                }));

    // then
    assertThat(fits)
        .as("every control whole, none over another")
        .containsExactly(true, true, true, true);
    // which names still fit at this width depends on the font: wider ones, eg on Linux, drop more
    assumeTrue(
        System.getProperty("os.name").startsWith("Windows"),
        "the width is the one of Windows' fonts");
    assertThat(toolbar)
        .as("the tool's seven controls by their names, the views' button named too")
        .containsExactly(
            "Select",
            "Paint ▾",
            "Places ▾",
            "Borders",
            "Reshape",
            "Join",
            "Names",
            "View: Game ▾",
            "▾");
    assertThat(narrow)
        .as("at 1280 px by their glyphs, a menu's arrow kept, the views' button still named")
        .containsExactly("", "▾", "▾", "", "", "", "", "View: Game ▾", "▾");
    assertThat(withBrush)
        .as("with an owner brush on, Paint says so and the names still fit")
        .containsExactly(
            "Select",
            "Paint: Owner ▾",
            "Places ▾",
            "Borders",
            "Reshape",
            "Join",
            "Names",
            "View: Game ▾",
            "▾");
    assertThat(borders)
        .as("Borders' eight tools by name, as in Draw; the views and picture menu make room")
        .containsExactly(
            "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser", "Move");
  }

  @DisplayName("Shorter of room the tool's modes show only their glyphs too, nothing is cut")
  @Test
  void shortToolbarShowsGlyphs() throws Exception {
    // given
    final List<String> toolbar = new ArrayList<>();
    final List<Object> select = new ArrayList<>();
    final List<Boolean> fits = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            inEditorsTheme(
                () -> {
                  // narrower than any window lets the map be beside a panel, eg a dragged divider
                  final MapView map = givenToolbar(470);
                  for (final String mode : List.of("Select", "Paint", "Places")) {
                    toolbar.add(toolbarButton(map, mode).getText());
                  }
                  final AbstractButton button = toolbarButton(map, "Select");
                  select.add(button.getIcon());
                  select.add(button.getToolTipText());
                  fits.add(cutNothing(map));
                }));

    // then
    assertThat(fits).as("every control whole, none over another").containsExactly(true);
    // what still shows at this width depends on the font: wider ones, eg on Linux, wrap earlier
    assumeTrue(
        System.getProperty("os.name").startsWith("Windows"),
        "the width is the one of Windows' fonts");
    assertThat(toolbar)
        .as("glyphs only, Paint and Places with their arrows")
        .containsExactly("", "▾", "▾");
    assertThat(select)
        .as("Select as its glyph, named in its tool tip")
        .containsExactly(
            new MakerIcon(MakerIcon.Glyph.SELECT, Theme.MAP_TOOL_ICON),
            "Select: a click on the map chooses the territory");
  }

  @DisplayName(
      "On a very narrow map the toolbar wraps: the views and the picture menu stay whole and"
          + " reachable on a line of their own")
  @Test
  void narrowestToolbarWraps() throws Exception {
    // given
    final List<Boolean> fits = new ArrayList<>();
    final List<Integer> rowHeight = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            inEditorsTheme(
                () -> {
                  // the narrowest the window's split lets the map be
                  final MapView map = givenToolbar(300);
                  fits.add(cutNothing(map));
                  fits.add(
                      toolbarButtons(map).stream()
                          .anyMatch(b -> "Map picture".equals(b.getToolTipText())));
                  rowHeight.add(
                      find(map, MapViewsBar.class).getParent().getParent().getHeight());
                }));

    // then
    assertThat(fits)
        .as("every control whole, none over another; the picture menu among them")
        .containsExactly(true, true);
    assertThat(rowHeight.getFirst()).as("more than one line").isGreaterThan(60);
  }

  @DisplayName("While Connections has the map there is no view button; another tool has it again")
  @Test
  void connectionsHasNoViewButton() throws Exception {
    // given
    final List<List<String>> views = new ArrayList<>();
    final List<Boolean> fits = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.setSize(1400, 600);
          for (final MapMode mode : List.of(MapMode.CONNECTIONS, MapMode.OWNERS)) {
            map.useFor(mode, new JPanel(), territory -> {});
            layOut(map);
            views.add(toolbarTexts(map).stream().filter(text -> text.startsWith("View")).toList());
            fits.add(cutNothing(map));
          }
        });

    // then
    assertThat(views)
        .as("none while the tool's lines always show, then the next tool's view to choose from")
        .containsExactly(List.of(), List.of("View: Owners ▾"));
    assertThat(fits).as("the map's tools whole both times").containsExactly(true, true);
  }

  @DisplayName("A view chosen from the menu keeps the territory the tool chose")
  @Test
  void chosenViewKeepsTheTerritory() throws Exception {
    // given
    final List<Optional<String>> selected = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          map.select("Territory 1");
          chooseView(map, MapMode.VALUES);
          selected.add(find(map, MapCanvas.class).getSelected());
        });

    // then
    assertThat(selected).as("still the tool's").containsExactly(Optional.of("Territory 1"));
  }

  /** Chooses the view in the menu of the views' button. */
  private static void chooseView(final MapView map, final MapMode mode) {
    final JMenuItem item =
        (JMenuItem)
            find(map, MapViewsBar.class)
                .viewsMenu()
                .getComponent(MapMode.CHOICES.indexOf(mode));
    item.doClick();
  }

  @DisplayName("A tool without controls of its own leaves no line and no room in the toolbar")
  @Test
  void noEditorToolsNoLine() throws Exception {
    // given
    final List<Boolean> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          map.setSize(1400, 600);
          layOut(map);
          final Container row = find(map, MapViewsBar.class).getParent();
          Stream.of(row.getComponents())
              .filter(c -> !(c instanceof MapViewsBar) && c.isVisible())
              .forEach(c -> shown.add(c instanceof JSeparator));
        });

    // then
    assertThat(shown)
        .as("only the views and the map's tools, no separator")
        .containsExactly(false);
  }

  @DisplayName("A tool's controls in two rows, as Draw's Paint and Tool, make the toolbar as high")
  @Test
  void twoRowsOfToolsFit() throws Exception {
    // given
    final List<Rectangle> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          final JPanel rows = new JPanel();
          rows.setLayout(new javax.swing.BoxLayout(rows, javax.swing.BoxLayout.Y_AXIS));
          final javax.swing.JToggleButton second = new javax.swing.JToggleButton("Second");
          for (final javax.swing.JToggleButton button :
              List.of(new javax.swing.JToggleButton("First"), second)) {
            Theme.setMapToolStyle(button);
            final JPanel row = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
            row.add(button);
            if (rows.getComponentCount() > 0) {
              rows.add(javax.swing.Box.createVerticalStrut(Theme.GAP_XS));
            }
            rows.add(row);
          }
          map.useFor(MapMode.GAME, rows, territory -> {});
          map.setSize(1400, 600);
          layOut(map);
          layOut(map);
          final Container toolbar = find(map, MapViewsBar.class).getParent();
          seen.add(new Rectangle(toolbar.getSize()));
          seen.add(SwingUtilities.convertRectangle(second.getParent(), second.getBounds(), toolbar));
        });

    // then
    assertThat(seen.get(1).y + seen.get(1).height)
        .as("the second row inside the toolbar, not under the map")
        .isLessThanOrEqualTo(seen.get(0).height);
  }

  @DisplayName("Draw's rows with Shape or Points fit the map at 1000 and 1280 px: nothing is cut")
  @Test
  void drawToolbarFits() throws Exception {
    // given the map's width beside a 340 px inspector: at 1000 px with the sidebar's icons, at
    // 1280 px with its names
    final List<String> cut = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            inEditorsTheme(
                () -> {
                  for (final int width : List.of(600, 740)) {
                    for (final boolean points : List.of(false, true)) {
                      final MapProject project = MapProject.newEmpty();
                      final BufferedImage picture = MapPictureTest.givenPicture();
                      project.loadPicture(picture, MapPicture.detect(picture));
                      final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
                      final DrawEditor draw =
                          new DrawEditor(
                              project,
                              map,
                              (r, taken, dropped, failed) -> {},
                              () -> {},
                              new DefaultButtonModel());
                      draw.showing();
                      if (points) {
                        draw.choosePoints();
                      } else {
                        draw.chooseShape(DrawEditor.BorderShape.HEXAGON, 120, 0);
                      }
                      map.setSize(width, 600);
                      layOut(map);
                      layOut(map);
                      final Container toolbar = find(map, MapViewsBar.class).getParent();
                      all(toolbar)
                          .filter(
                              c ->
                                  (c instanceof AbstractButton
                                          || c instanceof JLabel
                                          || c instanceof javax.swing.JSpinner
                                          || c instanceof javax.swing.JComboBox)
                                      && shownComponent(map, c))
                          .forEach(
                              c -> {
                                final Rectangle at =
                                    SwingUtilities.convertRectangle(
                                        c.getParent(), c.getBounds(), toolbar);
                                if (at.x + at.width > toolbar.getWidth()
                                    || at.y + at.height > toolbar.getHeight()) {
                                  cut.add(width + (points ? " Points: " : " Shape: ") + c);
                                }
                              });
                    }
                  }
                }));

    // then
    assertThat(cut).as("every control inside the toolbar").isEmpty();
  }

  @DisplayName(
      "The toolbar is one row of 56 px with a line under it, its tools 36 px, the views' button"
          + " and the picture menu a step smaller")
  @Test
  void toolbarIsTall() throws Exception {
    // given
    final List<Integer> heights = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenToolbar(1400);
          heights.add(find(map, MapViewsBar.class).getParent().getParent().getHeight());
          toolbarButtons(map).forEach(button -> heights.add(button.getHeight()));
        });

    // then
    assertThat(heights.getFirst()).as("the row").isBetween(54, 58);
    assertThat(heights.subList(1, 8)).as("the tool's seven controls").containsOnly(36);
    assertThat(heights.subList(8, heights.size()))
        .as("the views' button and the picture menu")
        .isNotEmpty()
        .containsOnly(32);
  }

  /** Runs in the editor's light theme, as sizes depend on it, then back in the one before. */
  private static void inEditorsTheme(final Runnable run) {
    final LookAndFeel before = UIManager.getLookAndFeel();
    try {
      Theme.install();
      UIManager.setLookAndFeel(new FlatLightLaf());
      run.run();
    } catch (final UnsupportedLookAndFeelException e) {
      throw new IllegalStateException(e);
    } finally {
      Theme.uninstall();
      try {
        UIManager.setLookAndFeel(before);
      } catch (final UnsupportedLookAndFeelException e) {
        throw new IllegalStateException(e);
      }
    }
  }

  /** The map at this width, laid out, with Territories' modes above it. */
  private static MapView givenToolbar(final int width) {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    new TerritoriesEditor(project, map).showing();
    map.setSize(width, 600);
    // twice, as the toolbar may change texts and lines in its layout
    layOut(map);
    layOut(map);
    return map;
  }

  /** A button of the toolbar by its accessible name. */
  private static AbstractButton toolbarButton(final MapView map, final String name) {
    return all(map)
        .flatMap(
            c ->
                c instanceof AbstractButton b
                        && name.equals(b.getAccessibleContext().getAccessibleName())
                    ? Stream.of(b)
                    : Stream.empty())
        .findFirst()
        .orElseThrow();
  }

  /** The buttons above the map, left to right. */
  private static List<AbstractButton> toolbarButtons(final MapView map) {
    final MapCanvas canvas = find(map, MapCanvas.class);
    final int mapTop = SwingUtilities.convertPoint(canvas.getParent(), 0, 0, map).y;
    return all(map)
        .filter(c -> c instanceof AbstractButton && shownComponent(map, c))
        .map(AbstractButton.class::cast)
        .filter(b -> SwingUtilities.convertPoint(b, 0, 0, map).y < mapTop)
        .sorted(Comparator.comparingInt(b -> SwingUtilities.convertPoint(b, 0, 0, map).x))
        .toList();
  }

  private static List<String> toolbarTexts(final MapView map) {
    return toolbarButtons(map).stream().map(AbstractButton::getText).toList();
  }

  /** Whether each toolbar control is as wide as it needs, inside the map, none over another. */
  private static boolean cutNothing(final MapView map) {
    final List<AbstractButton> buttons = toolbarButtons(map);
    final List<Rectangle> bounds =
        buttons.stream()
            .map(b -> SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), map))
            .toList();
    for (int i = 0; i < bounds.size(); i++) {
      final Rectangle one = bounds.get(i);
      if (one.x < 0
          || one.x + one.width > map.getWidth()
          || one.width < buttons.get(i).getPreferredSize().width) {
        return false;
      }
      for (int j = i + 1; j < bounds.size(); j++) {
        if (one.intersects(bounds.get(j))) {
          return false;
        }
      }
    }
    return true;
  }

  private static <T> T find(final MapView map, final Class<T> kind) {
    return all(map).filter(kind::isInstance).map(kind::cast).findFirst().orElseThrow();
  }

  @DisplayName(
      "Zoomed out, the legend tells how many names the Game view leaves out; none at 100 % or in"
          + " another view")
  @Test
  void legendTellsHiddenNames() throws Exception {
    // given
    final List<List<String>> told = new ArrayList<>();
    final List<Integer> hidden = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          map.setSize(1200, 900);
          layOut(map);
          final MapCanvas canvas = find(map, MapCanvas.class);
          for (final double zoom : new double[] {0.1, 1}) {
            canvas.zoomBy(zoom / canvas.getZoom());
            told.add(hiddenTold(map));
          }
          canvas.zoomBy(0.1 / canvas.getZoom());
          hidden.add(canvas.hiddenNames());
          chooseView(map, MapMode.OWNERS);
          told.add(hiddenTold(map));
        });

    // then
    assertThat(told.get(0))
        .as("at 10 % no name fits its territory: the legend says how many are hidden")
        .containsExactly(hidden.getFirst() + " names hidden · zoom in");
    assertThat(hidden.getFirst()).as("some are").isPositive();
    assertThat(told.get(1)).as("at 100 % the game's own names all show").isEmpty();
    assertThat(told.get(2)).as("the Owners view shows no names").isEmpty();
  }

  private static List<String> hiddenTold(final MapView map) {
    return titles(map).stream().filter(text -> text != null && text.contains("hidden")).toList();
  }

  @DisplayName("A view chosen above the map shows on the map and in the legend")
  @Test
  void viewChosenInLegendShows() throws Exception {
    // given
    final List<Boolean> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          chooseView(map, MapMode.VALUES);
          shown.add(titles(map).stream().anyMatch(text -> text.startsWith("Badge: PUs")));
        });

    // then
    assertThat(shown).as("the legend explains the values view").containsExactly(true);
  }

  @DisplayName("Make territories on a loaded picture finds them")
  @Test
  void findTerritoriesOverThePicture() throws Exception {
    final List<String> found = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> button(givenPictureOnly(found), "Make territories").orElseThrow().doClick());

    assertThat(found).as("the empty state's one action").containsExactly("found");
  }

  @DisplayName("Make territories again needs a picture loaded here")
  @Test
  void findAgainNeedsAPicture() throws Exception {
    final List<Boolean> enabled = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          for (final MapView map : List.of(givenMinimap(), givenPictureOnly(new ArrayList<>()))) {
            enabled.add(findAgain(map).isEnabled());
          }
        });

    assertThat(enabled).as("disabled without picture, enabled with").containsExactly(false, true);
  }

  private static JMenuItem findAgain(final MapView map) {
    final JButton picture =
        all(map)
            .flatMap(
                c ->
                    c instanceof JButton b && "Map picture".equals(b.getToolTipText())
                        ? Stream.of(b)
                        : Stream.empty())
            .findFirst()
            .orElseThrow();
    return all(picture.getComponentPopupMenu())
        .flatMap(
            c ->
                c instanceof JMenuItem item && "Make territories again…".equals(item.getText())
                    ? Stream.of(item)
                    : Stream.empty())
        .findFirst()
        .orElseThrow();
  }

  @DisplayName(
      "A pill with something to choose and Cancel as its way out, its text replaced on a call")
  @Test
  void bannerWithExtraAndVerb() throws Exception {
    final List<Object> seen = new ArrayList<>();
    final List<String> done = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          final JComboBox<String> pictures = new JComboBox<>(new String[] {"tree.png"});
          map.showPill(
              "Places", Color.DARK_GRAY, "Click to place.", pictures, "Cancel", () -> done.add("x"));
          seen.add(shownComponent(map, pictures));
          map.showPill(
              "Places", Color.DARK_GRAY, TEXT, new JLabel(), "Cancel", () -> done.add("cancelled"));
          seen.add(map.bannerText().orElseThrow());
          seen.add(shownComponent(map, pictures));
          button(map, "Cancel").orElseThrow().doClick();
          seen.add(map.bannerText().isPresent());
        });

    assertThat(seen)
        .as("extra shown, then replaced with the text; Cancel ends the mode")
        .containsExactly(true, TEXT, false, false);
    assertThat(done).as("only the last done runs").containsExactly("cancelled");
  }

  private static boolean shownComponent(final MapView map, final Component component) {
    if (all(map).noneMatch(c -> c == component)) {
      return false;
    }
    for (Component c = component; c != null && c != map; c = c.getParent()) {
      if (!c.isVisible()) {
        return false;
      }
    }
    return true;
  }

  @DisplayName(
      "Every tool on the map says above it which tool it is and what it does there; a mode's word"
          + " follows only the tool that has the map")
  @Test
  void eachToolHasItsHeading() throws Exception {
    // given
    final List<String> headings = new ArrayList<>();
    final List<Boolean> pills = new ArrayList<>();
    final List<Boolean> lines = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapProject project = MapProject.newEmpty();
          final BufferedImage picture = MapPictureTest.givenPicture();
          project.loadPicture(picture, MapPicture.detect(picture));
          final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
          final TerritoriesEditor territories = new TerritoriesEditor(project, map);
          final ConnectionsEditor connections = new ConnectionsEditor(project, map);
          final String first = MapXml.territories(project.game()).getFirst();
          final java.util.function.BooleanSupplier thinLine =
              () ->
                  all(map)
                      .anyMatch(
                          c ->
                              c instanceof JPanel
                                  && c.isVisible()
                                  && c.getPreferredSize().width == 1);
          territories.showing();
          headings.add(map.headingText().orElse(""));
          lines.add(thinLine.getAsBoolean());
          connections.showing();
          headings.add(map.headingText().orElse(""));
          connections.click(first);
          headings.add(map.headingText().orElse(""));
          pills.add(
              map.bannerBadge().filter(b -> "Edit mode".equals(b.getText())).isPresent());
          pills.add(
              map.bannerButton()
                  .filter(b -> "Stop".equals(b.getAccessibleContext().getAccessibleName()))
                  .isPresent());
          // Territories, hidden, hears of a change: the heading stays Connections'
          territories.show(first);
          headings.add(map.headingText().orElse(""));
          new CanalsEditor(project, map).showing();
          headings.add(map.headingText().orElse(""));
          new NationsEditor(project, map).showing();
          headings.add(map.headingText().orElse(""));
          lines.add(thinLine.getAsBoolean());
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          headings.add(map.headingText().orElse("none"));
        });

    // then
    assertThat(headings)
        .as("Territories, Connections before and with a territory chosen, still Connections',"
            + " Canals, Nations; none for a tool that says itself what it is, eg Draw")
        .containsExactly(
            "Territories · select",
            "Connections · click a territory",
            "Connections · connect and part",
            "Connections · connect and part",
            "Canals · click a canal's territories",
            "Nations · who owns what",
            "none");
    assertThat(pills)
        .as("Connections' connecting is an edit mode with × named Stop")
        .containsExactly(true, true);
    assertThat(lines)
        .as("a thin line parts Territories' heading from its controls; Nations has none")
        .containsExactly(true, false);
  }

  @DisplayName("A mode's banner shows until another tool takes the map")
  @Test
  void useForHidesTheBanner() throws Exception {
    final List<Boolean> shown = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.showNote(TEXT, () -> {});
          shown.add(bannerShown(map));
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          shown.add(bannerShown(map));
        });

    assertThat(shown).as("shown, then hidden by useFor").containsExactly(true, false);
  }

  @DisplayName("Esc on the map ends the mode: done runs and the banner hides")
  @Test
  void escapeIsDone() throws Exception {
    final List<String> done = new ArrayList<>();
    final List<Boolean> shown = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.showNote(TEXT, () -> done.add("done"));
          pressEscape(map);
          shown.add(bannerShown(map));
          pressEscape(map);
        });

    assertThat(done)
        .as("Esc runs done once; a second Esc without banner does nothing")
        .containsExactly("done");
    assertThat(shown).as("the banner is gone after Esc").containsExactly(false);
  }

  @DisplayName("A step shows above the banner's text, kept by a new banner, ended by hiding")
  @Test
  void stepShowsAboveTheBanner() throws Exception {
    // given
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.showStep(MapGuide.Step.Id.NATIONS);
          seen.add(map.bannerText().orElseThrow());
          map.showNote(TEXT, () -> {});
          seen.add(map.goalStep().orElseThrow());
          map.hideBanner();
          seen.add(map.goalText().isPresent());
          map.showStep(MapGuide.Step.Id.NATIONS);
          map.useFor(MapMode.GAME, new JPanel(), territory -> {});
          seen.add(map.goalStep().isPresent());
        });

    // then
    assertThat(seen)
        .as("how to add a nation; a mode's banner keeps the step; hiding and useFor end it")
        .containsExactly(
            MapGuide.howTo(MapGuide.Step.Id.NATIONS), MapGuide.Step.Id.NATIONS, false, false);
  }

  @DisplayName("An edit mode's banner says Edit mode; a plain banner after it does not")
  @Test
  void editBannerSaysSo() throws Exception {
    // given
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.showEditPill(TEXT, () -> {});
          seen.add(editBadgeShown(map));
          map.showNote(TEXT, () -> {});
          seen.add(editBadgeShown(map));
        });

    // then
    assertThat(seen).as("with the badge, then without").containsExactly(true, false);
  }

  private static boolean editBadgeShown(final MapView map) {
    return map.bannerBadge().filter(badge -> "Edit mode".equals(badge.getText())).isPresent();
  }

  private static Stream<JLabel> labels(final Component in) {
    final Stream<JLabel> self = in instanceof JLabel l ? Stream.of(l) : Stream.empty();
    return in instanceof Container c
        ? Stream.concat(self, Stream.of(c.getComponents()).flatMap(MapViewTest::labels))
        : self;
  }

  @DisplayName("Short of room the pill wraps its text, never cuts the control after it")
  @Test
  void narrowBannerKeepsItsControls() throws Exception {
    // given
    final List<Integer> widths = new ArrayList<>();
    final List<Boolean> inside = new ArrayList<>();
    final JComboBox<String> pictures = new JComboBox<>(new String[] {"a_long_picture_name.png"});

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap();
          map.showPill("Places", Color.DARK_GRAY, TEXT.repeat(5), pictures, () -> {});
          map.setSize(500, 400);
          layOutAnew(map);
          widths.add(pictures.getWidth());
          // and with fields too wide to stand beside any sentence: they go below it
          final JPanel many = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT, 0, 0));
          many.add(new JComboBox<>(new String[] {"a_long_picture_name.png"}));
          many.add(new JButton("Make territories"));
          map.showPill("Edits the picture", Color.DARK_GRAY, TEXT, many, () -> {});
          layOutAnew(map);
          final Rectangle pill = map.pillBounds().orElseThrow();
          inside.add(pill.x >= -20 && pill.x + pill.width <= 520);
          inside.add(many.getWidth() == many.getPreferredSize().width);
        });

    // then
    assertThat(widths)
        .as("the picture box keeps its width")
        .containsExactly(pictures.getPreferredSize().width);
    assertThat(inside)
        .as("the pill stays in the view, its fields whole under the sentence")
        .containsExactly(true, true);
  }

  @DisplayName("An opened map is fitted once its view has a size, at most at 100 %, then left")
  @Test
  void fitsOnceWhenFirstShown() throws Exception {
    // given: a map of 400 x 300, its view without a size yet, as before a tool shows it
    final MapView[] map = new MapView[1];
    final List<Double> zoom = new ArrayList<>();
    SwingUtilities.invokeAndWait(() -> map[0] = givenMap());
    SwingUtilities.invokeAndWait(() -> zoom.add(map[0].zoom()));

    // when: a tool shows it in a big view, then the window gets smaller
    SwingUtilities.invokeAndWait(
        () -> {
          map[0].setSize(1200, 900);
          layOut(map[0]);
        });
    SwingUtilities.invokeAndWait(() -> zoom.add(map[0].zoom()));
    SwingUtilities.invokeAndWait(
        () -> {
          map[0].setSize(300, 250);
          layOut(map[0]);
        });
    SwingUtilities.invokeAndWait(() -> zoom.add(map[0].zoom()));

    // then
    assertThat(zoom)
        .as("50 % until shown; fitted, but a small map not blown up; the zoom then stays")
        .containsExactly(0.5, 1.0, 1.0);
  }
}
