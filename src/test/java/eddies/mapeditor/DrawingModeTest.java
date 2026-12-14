package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.formdev.flatlaf.FlatLightLaf;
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
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Drawing mode: Draw only while a new map is drawn, until Done makes its territories. */
final class DrawingModeTest {
  private static final String DONE = "Done: make territories";
  private static final List<String> DRAWING = List.of("Draw");

  @TempDir Path folder;

  @DisplayName("A map with territories has no Draw among its tools")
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

  @DisplayName(
      "A drawn map without territories opens in drawing mode: Draw alone, the groups after Done"
          + " greyed below it")
  @Test
  void blankSheetDraws() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenDrawnSheet("Drawn");

    // when
    final AtomicReference<List<String>> sidebar = new AtomicReference<>();
    final AtomicReference<List<String>> later = new AtomicReference<>();
    final AtomicBoolean done = new AtomicBoolean();
    onWindow(
        window -> {
          window.showProject(project);
          sidebar.set(sidebarTools(window));
          later.set(
              buttons(window.getContentPane())
                  .filter(b -> !b.isEnabled())
                  .filter(b -> String.valueOf(b.getToolTipText()).startsWith("After Done: "))
                  .map(b -> b.getAccessibleContext().getAccessibleName())
                  .toList());
          done.set(button(window, DONE).isVisible());
        });

    // then
    assertThat(sidebar.get())
        .as("only Draw to choose: no Map look")
        .containsExactlyElementsOf(DRAWING);
    assertThat(later.get())
        .as("the way after Done as greyed glyphs in the rail, not to choose")
        .contains("Home", "Map", "Players")
        .hasSizeGreaterThan(4);
    assertThat(done.get()).as("Done shows in the header").isTrue();
  }

  @DisplayName(
      "While a map is drawn the header has Done at its right, which shares its state with step"
          + " 5's Done, and says Drawing beside the map's name; no bar of its own for it")
  @Test
  void doneIsInTheHeader() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenDrawnSheet("Header");
    final List<Object> seen = new ArrayList<>();

    // when
    onWindow(
        window -> {
          window.showProject(project);
          draw(window).chooseStep(DrawEditor.Step.DONE);
          final List<AbstractButton> done =
              buttons(window.getContentPane()).filter(b -> DONE.equals(b.getText())).toList();
          seen.add(done.size());
          seen.add(done.getFirst().getModel() == done.getLast().getModel());
          // the header's is not on Draw's page, step 5's is
          seen.add(SwingUtilities.isDescendingFrom(done.getFirst(), draw(window).page()));
          seen.add(SwingUtilities.isDescendingFrom(done.getLast(), draw(window).page()));
          done.getFirst().setEnabled(false);
          seen.add(done.getLast().isEnabled());
          seen.add(
              labels(window.getContentPane())
                  .filter(Component::isVisible)
                  .map(JLabel::getText)
                  .filter(text -> text != null)
                  .filter(text -> text.equals("Drawing") || text.equals("Drawing a new map"))
                  .toList());
        });

    // then
    assertThat(seen)
        .as("two Done buttons of one model, the header's and step 5's: off together; the chip"
            + " Drawing, and no bar titled Drawing a new map")
        .containsExactly(2, true, false, true, false, List.of("Drawing"));
  }

  @DisplayName(
      "At 1280 px the tools of steps 1 to 3 fit their row, none cut; on Windows by glyph and name")
  @Test
  void toolsKeepTheirNamesAt1280() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // a window cannot be bigger than the screen, eg GitHub's Windows runner's 1024 × 768
    org.junit.jupiter.api.Assumptions.assumeTrue(
        java.awt.Toolkit.getDefaultToolkit().getScreenSize().width >= 1280
            && java.awt.Toolkit.getDefaultToolkit().getScreenSize().height >= 800,
        "the screen holds a window of 1280 × 800");
    // given: the editor's look, whose font the names are measured in
    final MapProject project = givenDrawnSheet("Narrow");
    final List<List<String>> names = new ArrayList<>();
    final List<Boolean> inside = new ArrayList<>();
    final LookAndFeel before = UIManager.getLookAndFeel();
    Theme.install();
    FlatLightLaf.setup();

    // when
    try {
      onWindow(
          window -> narrowWindowTools(window, project, names, inside));
    } finally {
      Theme.uninstall();
      UIManager.setLookAndFeel(before);
    }

    // then
    assertThat(inside).as("every tool of each step inside the row").containsExactly(true, true, true);
    assumeTrue(
        System.getProperty("os.name").startsWith("Windows"),
        "the names' widths are those of Windows' font");
    assertThat(names)
        .as("each by its name too, the long ones short")
        .containsExactly(
            List.of(
                "Land", "Sea", "Brush", "Bucket", "Line", "Rectangle", "Ellipse", "Polygon",
                "Shape"),
            List.of(
                "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser", "Move",
                "Join", "Names"),
            List.of(
                "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser", "Move",
                "Join", "Names"));
  }

  // the tools' names and whether they lie inside their row, for steps 1 to 3 at 1280 x 800
  private static void narrowWindowTools(
      final MapMakerWindow window,
      final MapProject project,
      final List<List<String>> names,
      final List<Boolean> inside) {
          // displayable, so the layout counts
          window.pack();
          window.setSize(1280, 800);
          window.showProject(project);
          for (final DrawEditor.Step step :
              List.of(
                  DrawEditor.Step.LAND_AND_SEA,
                  DrawEditor.Step.TERRITORIES,
                  DrawEditor.Step.SEA_ZONES)) {
            draw(window).chooseStep(step);
            window.validate();
            window.validate();
            final MapView view = map(window);
            final List<AbstractButton> tools =
                buttons(view)
                    .filter(JToggleButton.class::isInstance)
                    .filter(b -> b.isVisible() && b.getIcon() instanceof MakerIcon)
                    .toList();
            names.add(tools.stream().map(AbstractButton::getText).toList());
            inside.add(
                tools.stream()
                    .allMatch(
                        b ->
                            SwingUtilities.convertRectangle(b.getParent(), b.getBounds(), view)
                                    .getMaxX()
                                <= view.getWidth()));
          }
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
    final AtomicReference<DrawEditor.Step> step = new AtomicReference<>();
    onWindow(
        window -> {
          window.showProject(blank);
          blankTools.set(sidebarTools(window));
          // left at another step, then opened again
          draw(window).chooseStep(DrawEditor.Step.SEA_ZONES);
          window.showProject(found);
          foundTools.set(sidebarTools(window));
          window.showProject(notDrawn);
          notDrawnTools.set(sidebarTools(window));
          window.showProject(blank);
          step.set(draw(window).chosenStep());
        });

    // then
    assertThat(blankTools.get()).as("the drawing goes on").containsExactlyElementsOf(DRAWING);
    assertThat(step.get())
        .as("at step 1, not where it was left")
        .isEqualTo(DrawEditor.Step.LAND_AND_SEA);
    assertThat(foundTools.get()).as("the normal editor").doesNotContain("Draw").contains("Home");
    assertThat(notDrawnTools.get())
        .as("New map without territories found: no draw/ folder, the normal editor")
        .doesNotContain("Draw")
        .contains("Home");
  }

  @DisplayName(
      "While drawing the map has no views button, legend or picture menu; after Done all show")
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
          drawing.addAll(List.of(map.showsViews(), map.showsLegend(), map.showsPictureMenu()));
          button(window, DONE).doClick();
          after.addAll(List.of(map.showsViews(), map.showsLegend(), map.showsPictureMenu()));
        });

    // then
    assertThat(drawing)
        .as("views button, legend and picture menu hidden")
        .containsExactly(false, false, false);
    assertThat(after).as("all back").containsExactly(true, true, true);
  }

  @DisplayName("Draw a map's base map opens drawing on step 1 and brings a territory per country")
  @Test
  void baseMapOpensOnLandAndSea() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given Draw a map's base map of Europe on a sheet 800 px wide, made
    final NewMapWizard wizard = NewMapWizard.toDraw(folder, made -> {});
    // no net, so its seas are not loaded
    wizard.baseMaps =
        new BaseMaps(
            folder.resolve("Base maps"),
            url -> {
              throw new java.io.IOException("no connection to the net");
            },
            1_000_000,
            java.time.Duration.ofSeconds(10));
    wizard.countries.join();
    final AtomicReference<MapProject.NewMap> made = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          wizard.name.setText("Europe");
          wizard.baseMap.doClick();
          wizard.sheetWidth.setText("800");
        });
    made.set(wizard.making().call());
    final List<MapFiles.NameHint> before = made.get().project().getFiles().nameHints();
    final AtomicReference<MapMakerWindow> window = new AtomicReference<>();
    SwingUtilities.invokeAndWait(() -> window.set(new MapMakerWindow()));
    try {
      // when
      final AtomicReference<DrawEditor.Step> step = new AtomicReference<>();
      final AtomicReference<List<String>> tools = new AtomicReference<>();
      SwingUtilities.invokeAndWait(
          () -> {
            window.get().createdToDraw(made.get());
            step.set(draw(window.get()).chosenStep());
            tools.set(sidebarTools(window.get()));
          });
      final MapProject project = made.get().project();
      for (int i = 0; i < 200 && project.getFiles().nameHints().isEmpty(); i++) {
        Thread.sleep(100);
      }
      final List<DrawEditor.Mode> modes = new ArrayList<>();
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor draw = draw(window.get());
            modes.add(draw.chosenMode());
            draw.chooseStep(DrawEditor.Step.TERRITORIES);
            modes.add(draw.chosenMode());
          });

      // then
      assertThat(before).as("nothing drawn by Create itself").isEmpty();
      assertThat(tools.get()).as("drawing mode").containsExactlyElementsOf(DRAWING);
      assertThat(step.get()).as("on step 1").isEqualTo(DrawEditor.Step.LAND_AND_SEA);
      assertThat(project.getFiles().nameHints())
          .as("a name per country, after the background work")
          .extracting(MapFiles.NameHint::name)
          .contains("France", "Germany");
      assertThat(modes)
          .as("land is painted in step 1; in step 2 the border tools are on")
          .containsExactly(DrawEditor.Mode.PAINT, DrawEditor.Mode.PAINT);
    } finally {
      SwingUtilities.invokeAndWait(() -> window.get().dispose());
    }
  }

  private static DrawEditor draw(final MapMakerWindow window) {
    try {
      final Field drawing = MapMakerWindow.class.getDeclaredField("drawing");
      drawing.setAccessible(true);
      return ((Optional<?>) drawing.get(window))
          .map(DrawEditor.class::cast)
          .orElseThrow();
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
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
          draw.chooseStep(DrawEditor.Step.LOOK);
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
        .as("Draw stays for the links, also to Territories, and Alt+3 and Alt+2: Draw is alone")
        .containsExactly("Draw", "Draw", "Draw", "Draw");
  }

  @DisplayName(
      "While drawing, the header shows the map's size beside its name, and a relief Draw's Create"
          + " relief makes in the background, though Map look is not shown")
  @Test
  void headerShowsSizeAndReliefWhileDrawing() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject project = givenDrawnSheet("Sized");

    // when
    final List<String> before = new ArrayList<>();
    final List<String> making = new ArrayList<>();
    onWindow(
        window -> {
          window.showProject(project);
          before.addAll(shownLabels(window));
          project.setMakingRelief(true);
          making.addAll(shownLabels(window));
          project.setMakingRelief(false);
        });

    // then
    assertThat(before)
        .as("the size beside the name; a drawing is not checked yet")
        .contains("300 × 200 px")
        .noneMatch(text -> text.contains("not checked"));
    assertThat(making).as("the relief is being made").contains(" · making the relief…");
  }

  private static List<String> shownLabels(final MapMakerWindow window) {
    return labels(window.getContentPane())
        .filter(l -> visibleUpTo(l, window.getContentPane()))
        .map(JLabel::getText)
        .toList();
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

  private static Stream<JLabel> labels(final Component component) {
    final Stream<JLabel> own =
        component instanceof JLabel l ? Stream.of(l) : Stream.empty();
    return component instanceof Container container
        ? Stream.concat(own, Stream.of(container.getComponents()).flatMap(DrawingModeTest::labels))
        : own;
  }

  private static Stream<AbstractButton> buttons(final Component component) {
    final Stream<AbstractButton> own =
        component instanceof AbstractButton b ? Stream.of(b) : Stream.empty();
    return component instanceof Container container
        ? Stream.concat(own, Stream.of(container.getComponents()).flatMap(DrawingModeTest::buttons))
        : own;
  }
}
