package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Drawing mode: Draw only while a new map is drawn, until Done makes its territories. */
final class DrawingModeTest {
  private static final String DONE = "Done: make territories";
  private static final List<String> DRAWING = List.of("Draw", "Map look");

  @TempDir Path folder;

  @DisplayName("A map with territories has no Draw among its tools, nor a drawing bar")
  @Test
  void normalWindowHasNoDraw() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenMapWithTerritories();

    // when
    final AtomicReference<List<String>> sidebar = new AtomicReference<>();
    final AtomicReference<List<String>> tools = new AtomicReference<>();
    onWindow(
        window -> {
          window.showProject(project);
          sidebar.set(sidebarTools(window));
          tools.set(tools(window));
        });

    // then
    assertThat(sidebar.get())
        .as("Draw is only for drawing a new map")
        .contains("Home", "Territories")
        .doesNotContain("Draw");
    assertThat(tools.get()).as("not reachable either, eg by a link").doesNotContain("Draw");
  }

  @DisplayName("A drawn map without territories opens in drawing mode: Draw, Map look")
  @Test
  void blankSheetDraws() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenDrawnSheet("Drawn");

    // when
    final AtomicReference<List<String>> sidebar = new AtomicReference<>();
    final AtomicBoolean done = new AtomicBoolean();
    onWindow(
        window -> {
          window.showProject(project);
          sidebar.set(sidebarTools(window));
          done.set(button(window, DONE).getParent().isVisible());
        });

    // then
    assertThat(sidebar.get()).as("only the tools to draw").containsExactlyElementsOf(DRAWING);
    assertThat(done.get()).as("the bar with Done shows").isTrue();
  }

  @DisplayName(
      "Reopened, a drawn map without territories draws again; one with territories, or from New"
          + " map without them, does not")
  @Test
  void reopenedDrawingGoesOn() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: saved, then opened from their files, the picture only in tiles
    final MapProject blank = reopened(givenDrawnSheet("Drawn"));
    final MapProject notDrawn = reopened(givenBlankSheet("New"));
    final BufferedImage picture = MapPictureTest.givenPicture();
    final MapProject found =
        MapProject.open(
            MapProject.newMap("Found", picture, List.of("Red"), folder)
                .project()
                .getXmlFile()
                .orElseThrow());

    // when
    final AtomicReference<List<String>> blankTools = new AtomicReference<>();
    final AtomicReference<List<String>> foundTools = new AtomicReference<>();
    final AtomicReference<List<String>> notDrawnTools = new AtomicReference<>();
    onWindow(
        window -> {
          window.showProject(blank);
          blankTools.set(sidebarTools(window));
          window.showProject(found);
          foundTools.set(sidebarTools(window));
          window.showProject(notDrawn);
          notDrawnTools.set(sidebarTools(window));
        });

    // then
    assertThat(blankTools.get()).as("the drawing goes on").containsExactlyElementsOf(DRAWING);
    assertThat(foundTools.get()).as("the normal editor").doesNotContain("Draw").contains("Home");
    assertThat(notDrawnTools.get())
        .as("New map without territories found: no draw/ folder, the normal editor")
        .doesNotContain("Draw")
        .contains("Home");
  }

  @DisplayName("While drawing the map has no views button and no legend; after Done both show")
  @Test
  void drawingHidesViewsAndLegend() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenMapWithTerritories();

    // when
    final List<Boolean> drawing = new ArrayList<>();
    final List<Boolean> after = new ArrayList<>();
    onWindow(
        window -> {
          window.showProject(project);
          window.startDrawing();
          final MapView map = map(window);
          drawing.addAll(List.of(map.showsViews(), map.showsLegend()));
          button(window, DONE).doClick();
          after.addAll(List.of(map.showsViews(), map.showsLegend()));
        });

    // then
    assertThat(drawing).as("views button and legend hidden").containsExactly(false, false);
    assertThat(after).as("both back").containsExactly(true, true);
  }

  private static MapView map(final MapMakerWindow window) {
    try {
      final Field map = MapMakerWindow.class.getDeclaredField("map");
      map.setAccessible(true);
      return (MapView) map.get(window);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  @DisplayName("Done on a map that has territories, eg a grid, ends drawing mode at once")
  @Test
  void gridDoneEndsAtOnce() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: Draw a map's grid start, which opens in drawing mode
    final MapProject project = givenMapWithTerritories();

    // when
    final AtomicReference<List<String>> drawingTools = new AtomicReference<>();
    final AtomicReference<List<String>> after = new AtomicReference<>();
    onWindow(
        window -> {
          window.showProject(project);
          window.startDrawing();
          drawingTools.set(sidebarTools(window));
          button(window, DONE).doClick();
          after.set(sidebarTools(window));
        });

    // then
    assertThat(drawingTools.get()).as("drawing").containsExactlyElementsOf(DRAWING);
    assertThat(after.get()).as("the normal editor").doesNotContain("Draw").contains("Home");
  }

  @DisplayName(
      "Done makes the territories: taken, the normal editor shows; cancelled, drawing goes on")
  @Test
  void doneMakesTerritories() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: an island painted on a blank sheet
    final MapProject cancelled = givenDrawnSheet("Cancelled");
    final MapProject taken = givenDrawnSheet("Taken");
    final AtomicReference<MapMakerWindow> window = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> window.set(new MapMakerWindow()));
    try {
      // when
      SwingUtilities.invokeAndWait(
          () -> {
            window.get().showProject(cancelled);
            button(window.get(), DONE).doClick();
          });
      answer("Cancel");
      awaitNoDialog();
      final AtomicReference<List<String>> afterCancel = new AtomicReference<>();
      SwingUtilities.invokeAndWait(() -> afterCancel.set(sidebarTools(window.get())));
      SwingUtilities.invokeAndWait(
          () -> {
            window.get().showProject(taken);
            button(window.get(), DONE).doClick();
          });
      answer("Make territories");
      final AtomicReference<List<String>> afterTaken = new AtomicReference<>(List.of());
      for (int i = 0; i < 100 && !afterTaken.get().contains("Home"); i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> afterTaken.set(sidebarTools(window.get())));
      }
      final AtomicReference<List<String>> toolsAfter = new AtomicReference<>();
      SwingUtilities.invokeAndWait(() -> toolsAfter.set(tools(window.get())));

      // then
      assertThat(afterCancel.get())
          .as("Cancel keeps drawing")
          .containsExactlyElementsOf(DRAWING);
      assertThat(cancelled.getFiles().hasOutlines()).as("nothing made").isFalse();
      assertThat(taken.getFiles().hasOutlines()).as("the island and the sea made").isTrue();
      assertThat(afterTaken.get()).as("the normal editor").contains("Home").doesNotContain("Draw");
      assertThat(toolsAfter.get()).as("Draw is gone").doesNotContain("Draw");
    } finally {
      SwingUtilities.invokeAndWait(() -> window.get().dispose());
    }
  }

  @DisplayName(
      "Done right after a drawing is reopened waits for Draw's picture and land, not refused")
  @Test
  void doneRightAfterOpeningIsNotRefused() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the picture only in tiles, so Draw puts it together, then finds its land
    final MapProject reopened =
        reopened(givenDrawnSheet("Reopened"));
    final AtomicReference<MapMakerWindow> window = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> window.set(new MapMakerWindow()));
    try {
      // when: Done before either is held
      SwingUtilities.invokeAndWait(
          () -> {
            window.get().showProject(reopened);
            button(window.get(), DONE).doClick();
          });
      // then: the names of the territories, not "The map changed while the borders were redrawn"
      answer("Make territories");
      for (int i = 0; i < 100 && !reopened.getFiles().hasOutlines(); i++) {
        Thread.sleep(100);
      }
      assertThat(reopened.getFiles().hasOutlines()).as("the territories made").isTrue();
    } finally {
      SwingUtilities.invokeAndWait(() -> window.get().dispose());
    }
  }

  @DisplayName("Text typed into a label is kept when Done ends drawing")
  @Test
  void doneKeepsTypedLabel() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: a grid's map, saved, drawing, a text placed and its words typed, not left
    final MapProject project =
        MapProject.newMap("Grid", MapPictureTest.givenPicture(), List.of("Red"), folder)
            .project();

    // when
    onWindow(
        window -> {
          window.showProject(project);
          window.startDrawing();
          final DrawEditor draw = (DrawEditor) editors(window).get("Draw");
          draw.startText();
          draw.overlay.clicked(new Point(100, 60));
          textArea(draw.page()).orElseThrow().setText("Ruritania");
          button(window, DONE).doClick();
        });

    // then
    assertThat(project.getFiles().labels().orElse(List.of()))
        .as("the typed words taken before Draw went")
        .singleElement()
        .extracting(item -> ((Labels.Text) item).text())
        .isEqualTo("Ruritania");
  }

  @DisplayName("Done without memory to look for territories says so and changes nothing")
  @Test
  void doneRefusedWithoutMemory() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given an island drawn, and Java with nothing free
    final MapProject project = givenDrawnSheet("NoRoom");
    final AtomicReference<MapMakerWindow> window = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> window.set(new MapMakerWindow()));
    try {
      SwingUtilities.invokeAndWait(
          () -> {
            window.get().freeMemory = () -> 0L;
            window.get().showProject(project);
          });

      // when: the dialog is modal, so the click is not waited for
      SwingUtilities.invokeLater(() -> button(window.get(), DONE).doClick());
      final List<String> told = new ArrayList<>();
      for (int i = 0; i < 100 && told.isEmpty(); i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(
            () ->
                Stream.of(Window.getWindows())
                    .filter(JDialog.class::isInstance)
                    .filter(Window::isVisible)
                    .flatMap(DrawingModeTest::texts)
                    .filter(t -> t != null && t.contains("Looking for territories"))
                    .forEach(told::add));
      }
      answer("Close");
      awaitNoDialog();
      final AtomicBoolean doneAgain = new AtomicBoolean();
      SwingUtilities.invokeAndWait(() -> doneAgain.set(button(window.get(), DONE).isEnabled()));

      // then
      assertThat(told).as("says it lacks the memory").isNotEmpty();
      assertThat(project.getFiles().hasOutlines()).as("nothing made").isFalse();
      assertThat(doneAgain.get()).as("Done on again").isTrue();
    } finally {
      SwingUtilities.invokeAndWait(() -> window.get().dispose());
    }
  }

  @DisplayName("Done pressed twice makes the territories once")
  @Test
  void doneTwiceRedrawsOnce() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenDrawnSheet("Twice");
    final AtomicReference<MapMakerWindow> window = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> window.set(new MapMakerWindow()));
    try {
      // when
      SwingUtilities.invokeAndWait(
          () -> {
            window.get().showProject(project);
            button(window.get(), DONE).doClick();
            button(window.get(), DONE).doClick();
          });
      answer("Cancel");
      awaitNoDialog();
      Thread.sleep(1500);
      final AtomicBoolean another = new AtomicBoolean();
      SwingUtilities.invokeAndWait(() -> another.set(dialogShows()));
      final AtomicBoolean doneAgain = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () -> doneAgain.set(button(window.get(), DONE).isEnabled()));

      // then
      assertThat(another.get()).as("no second dialog, nor \"the map changed\"").isFalse();
      assertThat(doneAgain.get()).as("Done on again after Cancel").isTrue();
    } finally {
      SwingUtilities.invokeAndWait(() -> window.get().dispose());
    }
  }

  @DisplayName("While drawing, Alt+n and links cannot open a hidden tool")
  @Test
  void hiddenToolsStayHidden() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenDrawnSheet("Hidden");

    // when
    final List<String> shown = new ArrayList<>();
    onWindow(
        window -> {
          window.showProject(project);
          MapMakerWindow.openTool(window.getContentPane(), "Nations", null);
          shown.add(shownTool(window));
          MapMakerWindow.openTool(window.getContentPane(), "Territories", null);
          shown.add(shownTool(window));
          // Alt+3: the third tool, of which the drawing sidebar has none
          window.getRootPane().getActionMap().get("tool3").actionPerformed(null);
          shown.add(shownTool(window));
          window.getRootPane().getActionMap().get("tool2").actionPerformed(null);
          shown.add(shownTool(window));
        });

    // then
    assertThat(shown)
        .as(
            "Draw stays for the links, also to Territories, and Alt+3; Alt+2 is the drawing"
                + " sidebar's Map look")
        .containsExactly("Draw", "Draw", "Draw", "Map look");
  }

  /** As Draw a map makes it: a blank sheet, its draw/ folder made by drawing mode. */
  private MapProject givenDrawnSheet(final String name) throws Exception {
    final MapProject project = givenBlankSheet(name);
    Files.createDirectories(project.getFiles().folder().orElseThrow().resolve("draw"));
    return project;
  }

  private static MapProject reopened(final MapProject saved) throws Exception {
    return MapProject.open(saved.getXmlFile().orElseThrow());
  }

  /** Sea with an island outlined in black, saved without territories, as Draw a map makes it. */
  private MapProject givenBlankSheet(final String name) throws Exception {
    final Dimension size = new Dimension(300, 200);
    final BufferedImage sheet =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    g.setColor(MapCanvas.LAND);
    g.fillRect(80, 60, 140, 80);
    g.setColor(Color.BLACK);
    g.drawRect(80, 60, 140, 80);
    g.dispose();
    return MapProject.newMap(
            name,
            sheet,
            new MapPicture.DetectedMap(size, List.of(), List.of()),
            List.of("Red"),
            folder)
        .project();
  }

  private static MapProject givenMapWithTerritories() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  private static void onWindow(final Consumer<MapMakerWindow> use)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final MapMakerWindow window = new MapMakerWindow();
          try {
            use.accept(window);
          } finally {
            window.dispose();
          }
        });
  }

  private static boolean dialogShows() {
    return Stream.of(Window.getWindows())
        .anyMatch(w -> w instanceof JDialog && w.isVisible());
  }

  private static void awaitNoDialog() throws Exception {
    final AtomicBoolean shows = new AtomicBoolean(true);
    for (int i = 0; i < 100 && shows.get(); i++) {
      SwingUtilities.invokeAndWait(() -> shows.set(dialogShows()));
      Thread.sleep(50);
    }
  }

  /** Clicks the button of a dialog that opens meanwhile; else says which dialog showed. */
  private static void answer(final String verb) throws Exception {
    for (int i = 0; i < 200; i++) {
      final AtomicBoolean clicked = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () ->
              Stream.of(Window.getWindows())
                  .filter(JDialog.class::isInstance)
                  .filter(Window::isVisible)
                  .flatMap(DrawingModeTest::buttons)
                  .filter(b -> verb.equals(b.getText()))
                  .findFirst()
                  .ifPresent(
                      b -> {
                        clicked.set(true);
                        SwingUtilities.invokeLater(b::doClick);
                      }));
      if (clicked.get()) {
        return;
      }
      Thread.sleep(100);
    }
    final List<String> seen = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () ->
            Stream.of(Window.getWindows())
                .filter(Window::isVisible)
                .forEach(w -> seen.add(texts(w).toList().toString())));
    throw new AssertionError("no dialog with " + verb + ": " + seen);
  }

  // the texts of labels and fields, to tell which dialog showed instead
  private static Stream<String> texts(final Component component) {
    final Stream<String> own =
        component instanceof JTextComponent t
            ? Stream.of(t.getText())
            : component instanceof JLabel l ? Stream.of(l.getText()) : Stream.empty();
    return component instanceof Container container
        ? Stream.concat(own, Stream.of(container.getComponents()).flatMap(DrawingModeTest::texts))
        : own;
  }

  private static AbstractButton button(final MapMakerWindow window, final String text) {
    return buttons(window.getContentPane())
        .filter(b -> text.equals(b.getText()))
        .findFirst()
        .orElseThrow();
  }

  /** The sidebar's tools by title, also those folded under Advanced. */
  private static List<String> sidebarTools(final MapMakerWindow window) {
    return buttons(window.getContentPane())
        .filter(JToggleButton.class::isInstance)
        .map(b -> b.getClientProperty("Sidebar.title"))
        .filter(String.class::isInstance)
        .map(String.class::cast)
        .toList();
  }

  /** Every tool the window can show, by title. */
  private static List<String> tools(final MapMakerWindow window) {
    return List.copyOf(editors(window).keySet());
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Editor> editors(final MapMakerWindow window) {
    try {
      final Field editors = MapMakerWindow.class.getDeclaredField("editors");
      editors.setAccessible(true);
      return (Map<String, Editor>) editors.get(window);
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The tool whose card shows: its page and all around it visible. */
  private static String shownTool(final MapMakerWindow window) {
    return editors(window).values().stream()
        .filter(tool -> visibleUpTo(tool.page(), window.getContentPane()))
        .map(Editor::title)
        .findFirst()
        .orElse("");
  }

  private static boolean visibleUpTo(final Component component, final Container top) {
    for (Component c = component; c != null && c != top; c = c.getParent()) {
      if (!c.isVisible()) {
        return false;
      }
    }
    return SwingUtilities.isDescendingFrom(component, top);
  }

  private static Optional<JTextArea> textArea(final Component root) {
    if (root instanceof JTextArea area) {
      return Optional.of(area);
    }
    return root instanceof Container container
        ? Stream.of(container.getComponents())
            .map(DrawingModeTest::textArea)
            .flatMap(Optional::stream)
            .findFirst()
        : Optional.empty();
  }

  private static Stream<AbstractButton> buttons(final Component component) {
    final Stream<AbstractButton> own =
        component instanceof AbstractButton b ? Stream.of(b) : Stream.empty();
    return component instanceof Container container
        ? Stream.concat(own, Stream.of(container.getComponents()).flatMap(DrawingModeTest::buttons))
        : own;
  }
}
