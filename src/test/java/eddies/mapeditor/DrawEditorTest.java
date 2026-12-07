package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Percentage.withPercentage;

import games.strategy.triplea.ui.mapdata.MapData;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.event.FocusEvent;
import java.awt.event.FocusListener;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.DefaultButtonModel;
import javax.swing.JComboBox;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JRootPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import eddies.mapeditor.MapPicture.LineStyle;
import eddies.mapeditor.MapPicture.Surface;

/** The Draw tool's land and sea and its terrain: painted as steps, saved beside the map. */
final class DrawEditorTest {
  private static final LineStyle COAST = new LineStyle(2, Color.BLACK);
  private static final int LAND = MapCanvas.LAND.getRGB();
  private static final int SEA = MapCanvas.SEA.getRGB();
  private static final int COAST_RGB = Color.BLACK.getRGB();

  @TempDir Path folder;

  /** Draw a map's blank sheet: all sea, no territories, saved, its picture held. */
  private MapProject givenBlankSheet() throws Exception {
    return givenBlankSheet(folder);
  }

  private static MapProject givenBlankSheet(final Path in) throws Exception {
    final Dimension size = new Dimension(300, 200);
    final BufferedImage sheet =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    g.dispose();
    return MapProject.newMap(
            "Drawn",
            sheet,
            new MapPicture.DetectedMap(size, List.of(), List.of()),
            List.of("Red"),
            in)
        .project();
  }

  /** An island about 60 x 40 around (150, 100). */
  private static void givenIsland(final MapProject project) {
    project.paintSurface(
        List.of(new Point(140, 100), new Point(160, 100)), 40, Surface.LAND, COAST);
  }

  private static int pixel(final MapProject project, final int x, final int y) {
    return project.getFiles().picture().orElseThrow().getRGB(x, y);
  }

  private static boolean isLand(final MapProject project, final int x, final int y) {
    return project.getFiles().land().orElseThrow().getRaster().getSample(x, y, 0) != 0;
  }

  @DisplayName("Land painted on the sea is land with a coast line; a border inside it stays")
  @Test
  void paintsLandWithCoast() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    // a border line across the island, as Draw borders draws it
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(150, 90), new Point(150, 110)), 3, Color.BLACK));

    // when more land is painted over the line and into the sea beside it
    final boolean painted =
        project.paintSurface(
            List.of(new Point(150, 100), new Point(220, 100)), 20, Surface.LAND, COAST);

    // then
    assertThat(painted).as("the land changed").isTrue();
    assertThat(isLand(project, 150, 100)).as("the island is land").isTrue();
    assertThat(isLand(project, 225, 100)).as("and the land painted after it").isTrue();
    assertThat(isLand(project, 20, 20)).as("the rest stays sea").isFalse();
    assertThat(pixel(project, 135, 100)).as("the island in the land's color").isEqualTo(LAND);
    assertThat(pixel(project, 20, 20)).as("the sea as it was").isEqualTo(SEA);
    assertThat(pixel(project, 150, 100))
        .as("the border inside the land is left as drawn")
        .isEqualTo(Color.BLACK.getRGB());
    final int top = topOfLand(project, 135);
    assertThat(pixel(project, 135, top)).as("the coast at the land's edge").isEqualTo(COAST_RGB);
    assertThat(pixel(project, 135, top - 1)).as("sea beyond it").isEqualTo(SEA);
    assertThat(pixel(project, 135, top + 6)).as("land within it").isEqualTo(LAND);
    assertThat(pixel(project, 200, topOfLand(project, 200)))
        .as("the coast around the land painted after")
        .isEqualTo(COAST_RGB);
  }

  /** The first land pixel from the top in the column. */
  private static int topOfLand(final MapProject project, final int x) {
    int y = 0;
    while (!isLand(project, x, y)) {
      y++;
    }
    return y;
  }

  @DisplayName("A stroke is one step: undo takes back picture and land together")
  @Test
  void strokeIsOneStep() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final MapFiles island = project.getFiles();

    // when
    project.paintSurface(
        List.of(new Point(150, 100), new Point(150, 101)), 20, Surface.SEA, COAST);
    final boolean lake = !isLand(project, 150, 100);
    project.undo();

    // then
    assertThat(lake).as("sea painted into the island").isTrue();
    assertThat(project.getFiles()).as("one undo: the island as painted").isSameAs(island);
    project.undo();
    assertThat(project.getFiles().land()).as("before the first stroke: no land yet").isEmpty();
    assertThat(pixel(project, 150, 100)).as("and the sheet blank").isEqualTo(SEA);
  }

  @DisplayName("The land is saved as draw/land.png, listed before the save, and read on open")
  @Test
  void savesAndReadsLand() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final Path file = project.getFolder().orElseThrow().resolve(MapFiles.LAND_FILE);

    // when
    final List<Path> listed = project.filesToSave();
    project.save();
    final List<Path> again = project.filesToSave();
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());

    // then
    assertThat(listed).as("the save says it writes the land").contains(file);
    assertThat(file).as("written").exists();
    assertThat(again).as("unchanged, it is not written again").doesNotContain(file);
    assertThat(isLand(opened, 150, 100)).as("read again: the island").isTrue();
    assertThat(isLand(opened, 20, 20)).as("and the sea").isFalse();
  }

  @DisplayName("An island painted into the sea is found as land by Make territories")
  @Test
  void makeTerritoriesFindsPaintedIsland() throws Exception {
    // given a map with a sea along its bottom, 220 to 300
    final MapProject project =
        MapProject.newMap("Islands", MapPictureTest.givenPicture(), List.of("Red"), folder)
            .project();

    // when
    project.paintSurface(
        List.of(new Point(290, 262), new Point(310, 262)), 30, Surface.LAND, COAST);
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(
            drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());

    // then
    assertThat(redrawn.added())
        .as("the island, a new land area")
        .anyMatch(
            area ->
                !area.water()
                    && area.outlines().stream().anyMatch(o -> o.contains(300, 262)));
  }

  /** Make territories where the map maker painted, each change as the dialog first ticks it. */
  private static RedrawChoicesFound givenMadeTerritories(final MapProject project) {
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());
    return new RedrawChoicesFound(
        drawn, redrawn, RedrawDialog.content(project, drawn, redrawn).choices().get());
  }

  private record RedrawChoicesFound(
      MapFiles from, MapFiles.Redrawn redrawn, MapProject.RedrawChoices choices) {}

  @DisplayName("Land painted across a coast moves it: Make territories starts it taken")
  @Test
  void paintedCoastStartsTaken() throws Exception {
    // given a map with a sea along its bottom, 220 to 300, below land
    final MapProject project =
        MapProject.newMap("Coasts", MapPictureTest.givenPicture(), List.of("Red"), folder)
            .project();

    // when land is painted from the coast into the sea
    project.paintSurface(
        List.of(new Point(100, 230), new Point(100, 250)), 30, Surface.LAND, COAST);
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.redrawn().groups()).as("the coast moved").isNotEmpty();
    assertThat(made.choices().asItWas()).as("painted on purpose: every change taken").isEmpty();
  }

  @DisplayName("Land painted between two islands joins them: the merge starts taken")
  @Test
  void paintedJoinStartsTaken() throws Exception {
    // given two islands made territories
    final MapProject project = givenBlankSheet();
    project.paintSurface(List.of(new Point(70, 100), new Point(80, 100)), 40, Surface.LAND, COAST);
    project.paintSurface(
        List.of(new Point(220, 100), new Point(230, 100)), 40, Surface.LAND, COAST);
    final RedrawChoicesFound islands = givenMadeTerritories(project);
    project.takeRedrawn(islands.from(), islands.redrawn(), islands.choices());

    // when land is painted from one to the other
    project.paintSurface(
        List.of(new Point(75, 100), new Point(225, 100)), 20, Surface.LAND, COAST);
    final RedrawChoicesFound joined = givenMadeTerritories(project);

    // then
    assertThat(islands.redrawn().added().stream().filter(a -> !a.water()))
        .as("given: two islands")
        .hasSize(2);
    assertThat(joined.redrawn().merged()).as("they become one").isNotEmpty();
    assertThat(joined.choices().asItWas()).as("painted on purpose: taken").isEmpty();
  }

  @DisplayName("A new picture drops the land: the save lists draw/land.png and removes it")
  @Test
  void newPictureRemovesLand() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.save();
    final Path file = project.getFolder().orElseThrow().resolve(MapFiles.LAND_FILE);

    // when
    project.loadPicture(MapPictureTest.givenPicture());
    final List<Path> listed = project.filesToSave();
    project.save();

    // then
    assertThat(project.getFiles().land()).as("the land was the old picture's").isEmpty();
    assertThat(listed).as("the save says so").contains(file);
    assertThat(file).as("removed").doesNotExist();
    assertThat(MapFolder.backupOf(file)).as("its first version kept").exists();
  }

  @DisplayName("A resized map's land is scaled with it, the island where it was")
  @Test
  void resizesLand() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);

    // when
    final BufferedImage land = project.getFiles().resized(2).land().orElseThrow();

    // then
    assertThat(land.getWidth()).as("twice as wide").isEqualTo(600);
    assertThat(land.getRaster().getSample(300, 200, 0)).as("the island, doubled").isEqualTo(1);
    assertThat(land.getRaster().getSample(40, 40, 0)).as("the sea").isZero();
  }

  @DisplayName("The zip for the map server leaves the Draw tool's layers out")
  @Test
  void zipLeavesLayersOut() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.save();
    final Path pictures =
        Files.createDirectories(project.getFolder().orElseThrow().resolve(Labels.PICTURES));
    Files.write(pictures.resolve("castle.png"), new byte[] {1});
    final Path zip = folder.resolve("drawn.zip");

    // when
    MapFolder.zip(project.getFolder().orElseThrow(), zip);

    // then
    assertThat(Files.exists(project.getFolder().orElseThrow().resolve(MapFiles.LAND_FILE)))
        .as("given: the land saved")
        .isTrue();
    try (ZipFile zipped = new ZipFile(zip.toFile())) {
      assertThat(zipped.stream().map(e -> e.getName()))
          .as("no draw/ folder, nor its pictures")
          .noneMatch(name -> name.contains("draw/"))
          .anyMatch(name -> name.endsWith("map.properties"));
    }
  }

  @DisplayName("The tool paints with the brush chosen: Sea makes a lake in the island")
  @Test
  void paintsWithChosenBrush() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {}, new DefaultButtonModel());
          editor.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.BRUSH);
          editor.painted(List.of(new Point(150, 100), new Point(151, 100)));
        });

    // then
    assertThat(isLand(project, 150, 100)).as("sea now").isFalse();
    assertThat(pixel(project, 150, 100)).as("in the sea's color").isEqualTo(SEA);
  }

  @DisplayName("An eraser takes Border, a bucket Land; the paint chosen then takes the Brush")
  @Test
  void eraserIsBorderOnly() {
    // given
    final DrawEditor.Paint land = DrawEditor.Paint.LAND;

    // when
    final DrawEditor.Choice eraser = DrawEditor.fit(land, land, DrawEditor.Tool.ERASER);
    final DrawEditor.Choice sea =
        DrawEditor.fit(DrawEditor.Paint.BORDER, DrawEditor.Paint.SEA, DrawEditor.Tool.ERASER);
    final DrawEditor.Choice line = DrawEditor.fit(land, land, DrawEditor.Tool.LINE);
    final DrawEditor.Choice ellipse = DrawEditor.fit(land, land, DrawEditor.Tool.ELLIPSE);
    final DrawEditor.Choice bucket =
        DrawEditor.fit(land, DrawEditor.Paint.BORDER, DrawEditor.Tool.BUCKET);
    final DrawEditor.Choice border =
        DrawEditor.fit(DrawEditor.Paint.BORDER, DrawEditor.Paint.BORDER, DrawEditor.Tool.BUCKET);

    // then
    assertThat(eraser)
        .as("the eraser draws no land: Border")
        .isEqualTo(new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER));
    assertThat(sea)
        .as("Sea chosen while erasing: the brush")
        .isEqualTo(new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.BRUSH));
    assertThat(line)
        .as("the line paints land")
        .isEqualTo(new DrawEditor.Choice(land, DrawEditor.Tool.LINE));
    assertThat(ellipse)
        .as("the ellipse fills land")
        .isEqualTo(new DrawEditor.Choice(land, DrawEditor.Tool.ELLIPSE));
    assertThat(border)
        .as("the bucket fills no border: Land")
        .isEqualTo(new DrawEditor.Choice(land, DrawEditor.Tool.BUCKET));
    assertThat(bucket)
        .as("Border chosen while filling: the brush")
        .isEqualTo(new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH));
  }

  @DisplayName(
      "Each step chooses its paint, tool or mode; a paint chosen in step 4 goes to its step")
  @Test
  void stepChoosesItsTools() throws Exception {
    // given
    final MapProject project = givenBlankSheet();

    // when
    final List<Object> seen = new ArrayList<>();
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
          editor.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.ERASER);
          for (final DrawEditor.Step step :
              List.of(
                  DrawEditor.Step.LAND_AND_SEA,
                  DrawEditor.Step.TERRITORIES,
                  DrawEditor.Step.SEA_ZONES)) {
            editor.chooseStep(step);
            seen.add(editor.chosenTools());
          }
          editor.chooseStep(DrawEditor.Step.LOOK);
          seen.add(map.bannerText().orElse(""));
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH);
          seen.add(editor.chosenStep());
          editor.chooseStep(DrawEditor.Step.LOOK);
          editor.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.BRUSH);
          seen.add(editor.chosenStep());
          editor.chooseStep(DrawEditor.Step.SEA_ZONES);
          editor.choosePoints();
          seen.add(editor.chosenStep());
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
          editor.choosePoints();
          seen.add(editor.chosenStep());
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
          editor.chooseTexture(Optional.of("Forest"));
          seen.add(editor.chosenStep());
          editor.chooseStep(DrawEditor.Step.DONE);
          seen.add(map.bannerText().orElse("no banner"));
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE);
          seen.add(editor.chosenStep());
        });

    // then
    assertThat(seen)
        .as("land with the brush, border with the brush, border with the line, then terrain;"
            + " Border from step 4 is step 2, Sea step 1; points stay in step 3, else are step 2;"
            + " a texture is step 4; step 5 stops the map's edit mode until a paint is chosen")
        .containsExactly(
            new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.BRUSH),
            new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH),
            new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE),
            "Drag to paint Forest.",
            DrawEditor.Step.TERRITORIES,
            DrawEditor.Step.LAND_AND_SEA,
            DrawEditor.Step.SEA_ZONES,
            DrawEditor.Step.TERRITORIES,
            DrawEditor.Step.LOOK,
            "no banner",
            DrawEditor.Step.TERRITORIES);
  }

  @DisplayName("A step's ✓ follows the land painted and the borders drawn, and their undo")
  @Test
  void stepDoneFollowsUndo() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<String> seen = new ArrayList<>();
    final DrawEditor[] editor = new DrawEditor[1];
    SwingUtilities.invokeAndWait(
        () -> {
          editor[0] = givenEditor(project, (region, taken, dropped, failed) -> {});
          seen.add(stepTitles(editor[0]));
        });

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          givenIsland(project);
          seen.add(stepTitles(editor[0]));
          seen.add(
              String.valueOf(
                  buttons(editor[0])
                      .filter(DrawEditorTest::isStep)
                      .findFirst()
                      .orElseThrow()
                      .getText()
                      .contains(Theme.convertColorToHex(Theme.getSuccessColor()))));
          project.drawBorder(
              new MapProject.BorderLine(
                  List.of(new Point(30, -5), new Point(30, 205)), 3, Color.BLACK));
          seen.add(stepTitles(editor[0]));
          project.undo();
          project.undo();
          seen.add(stepTitles(editor[0]));
        });

    // then
    final String none =
        "1   Paint land and sea, 2   Divide into territories, 3   Sea zones,"
            + " 4   Look: terrain, names, stamps, 5   Done: make territories";
    assertThat(seen)
        .as("all sea: nothing done; land painted: step 1, its ✓ in the success color; a border"
            + " drawn: step 2 too; both undone: nothing again")
        .containsExactly(
            none,
            none.replace("Paint land and sea", "Paint land and sea  ✓"),
            "true",
            none.replace("Paint land and sea", "Paint land and sea  ✓")
                .replace("Divide into territories", "Divide into territories  ✓"),
            none);
  }

  @DisplayName(
      "Only the chosen step shows its sentence and controls; step 5's button is the window's Done")
  @Test
  void onlyChosenStepShowsControls() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final int[] done = new int[1];
    final DefaultButtonModel windowsDone = new DefaultButtonModel();
    windowsDone.addActionListener(e -> done[0]++);
    final List<Boolean> enabled = new ArrayList<>();

    // when
    final List<List<String>> seen = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  windowsDone);
          for (final DrawEditor.Step step : DrawEditor.Step.values()) {
            editor.chooseStep(step);
            seen.add(sentences(editor));
            seen.add(controls(editor));
          }
          final AbstractButton doneStep = button(editor.page(), "Done: make territories");
          doneStep.doClick();
          windowsDone.setEnabled(false);
          enabled.add(doneStep.isEnabled());
        });

    // then
    assertThat(seen)
        .as("the chosen step's sentence alone, then its controls: the coast and Create relief (no"
            + " relief yet); Place points; Fill sea and Place points; the looks and labels; Done")
        .containsExactly(
            List.of("Choose Land or Sea"),
            List.of("Waves", "Create relief…"),
            List.of("Choose Border"),
            List.of("Place points"),
            List.of("Divide the sea"),
            List.of("Fill sea", "Place points"),
            List.of("Paint forests"),
            List.of(
                "Terrain",
                "Labels & pictures",
                "+ Add text",
                "+ Add picture…",
                "+ Add stamp ▾",
                "Copy labels from another map…",
                "Create relief…"),
            List.of("Press Done"),
            List.of("Done: make territories"));
    assertThat(done[0]).as("the window's Done ran once").isEqualTo(1);
    assertThat(enabled)
        .as("off while the window's Done is, eg while it runs")
        .containsExactly(false);
  }

  /** The steps' titles in plain words, as screen readers have them, joined. */
  private static String stepTitles(final DrawEditor editor) {
    return String.join(
        ", ", buttons(editor).filter(DrawEditorTest::isStep).map(DrawEditorTest::nameOf).toList());
  }

  /** The page's buttons other than the steps' and the "?" bubbles, which every step has. */
  private static List<String> controls(final DrawEditor editor) {
    return buttons(editor)
        .filter(b -> !isStep(b))
        .map(AbstractButton::getText)
        .filter(t -> t != null && !t.equals("?") && !t.isEmpty())
        .toList();
  }

  /** Which of the steps' sentences show, by their first words. */
  private static List<String> sentences(final DrawEditor editor) {
    return Stream.of(
            "Choose Land or Sea", "Choose Border", "Divide the sea", "Paint forests", "Press Done")
        .filter(start -> texts(editor.page()).anyMatch(t -> t.startsWith("<html>" + start)))
        .toList();
  }

  private static Stream<AbstractButton> buttons(final DrawEditor editor) {
    return all(editor.page())
        .filter(AbstractButton.class::isInstance)
        .filter(Component::isVisible)
        .map(AbstractButton.class::cast);
  }

  private static boolean isStep(final AbstractButton button) {
    return nameOf(button).matches("\\d .*");
  }

  private static String nameOf(final AbstractButton button) {
    return String.valueOf(button.getAccessibleContext().getAccessibleName());
  }

  @DisplayName("Each paint and tool says in the banner what the map does")
  @Test
  void bannerFollowsPaintAndTool() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);

    // when
    final List<String> seen = new ArrayList<>();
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
          for (final DrawEditor.Choice choice :
              List.of(
                  new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.BRUSH),
                  new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.LINE),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.ELLIPSE),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.SHAPE),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER),
                  new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE),
                  new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.POLYGON),
                  new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.BUCKET))) {
            editor.choose(choice.paint(), choice.tool());
            seen.add(map.bannerText().orElse(""));
          }
        });

    // then
    assertThat(seen)
        .as("what a drag or click does")
        .containsExactly(
            "Drag to paint land.",
            "Click points, double-click to end.",
            "Drag a border line from border to border.",
            "Drag from corner to corner.",
            "Click to draw a circle.",
            TerritoriesEditor.ERASER_HOW_TO,
            "Drag from corner to corner.",
            "Click corners, double-click to close, or drag around an area.",
            "Click inside an area to make it sea.");
  }

  @DisplayName("Border with the brush: a line ending near the coast is brought to it, one step")
  @Test
  void borderLineSnapsToCoast() throws Exception {
    // given an island from y 80 to 120 at x 150
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final MapFiles before = project.getFiles();

    // when a line is dragged across it, ending 5 px inside its coasts
    drawn(project, DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH,
        List.of(new Point(150, 85), new Point(150, 115)));
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(pixel(project, 150, 83)).as("the line reaches the coast").isNotEqualTo(LAND);
    assertThat(areaAt(made.redrawn(), new Point(135, 100)).name())
        .as("Make territories finds two lands")
        .isNotEqualTo(areaAt(made.redrawn(), new Point(165, 100)).name());
    project.undo();
    assertThat(project.getFiles()).as("one step").isSameAs(before);
  }

  @DisplayName("Border with the line or the ellipse: drawn as a border, each one step")
  @Test
  void borderLineAndEllipse() throws Exception {
    for (final DrawEditor.Tool tool : List.of(DrawEditor.Tool.LINE, DrawEditor.Tool.ELLIPSE)) {
      // given
      final MapProject project = givenBlankSheet(Files.createTempDirectory(folder, "line"));
      givenIsland(project);
      final MapFiles before = project.getFiles();

      // when
      drawn(
          project,
          DrawEditor.Paint.BORDER,
          tool,
          tool == DrawEditor.Tool.LINE
              ? List.of(new Point(150, 85), new Point(140, 100), new Point(150, 115))
              : MapCanvas.ellipse(new Point(135, 88), new Point(165, 112)));
      final RedrawChoicesFound made = givenMadeTerritories(project);

      // then
      assertThat(areaAt(made.redrawn(), new Point(125, 100)).name())
          .as(tool + ": the island parted")
          .isNotEqualTo(areaAt(made.redrawn(), new Point(150, 100)).name());
      project.undo();
      assertThat(project.getFiles()).as(tool + ": one step").isSameAs(before);
    }
  }

  @DisplayName("Border with the rectangle or the polygon: a closed line parts the island, one step")
  @Test
  void borderRectangleAndPolygon() throws Exception {
    for (final DrawEditor.Tool tool : List.of(DrawEditor.Tool.RECTANGLE, DrawEditor.Tool.POLYGON)) {
      // given
      final MapProject project = givenBlankSheet(Files.createTempDirectory(folder, "closed"));
      givenIsland(project);
      final MapFiles before = project.getFiles();

      // when
      outlined(
          project,
          DrawEditor.Paint.BORDER,
          tool,
          tool == DrawEditor.Tool.RECTANGLE
              ? MapCanvas.rectangle(new Point(135, 88), new Point(165, 112))
              : List.of(
                  new Point(150, 86),
                  new Point(166, 100),
                  new Point(150, 114),
                  new Point(134, 100),
                  new Point(150, 86)));
      final RedrawChoicesFound made = givenMadeTerritories(project);

      // then
      assertThat(areaAt(made.redrawn(), new Point(125, 100)).name())
          .as(tool + ": the island parted")
          .isNotEqualTo(areaAt(made.redrawn(), new Point(150, 100)).name());
      project.undo();
      assertThat(project.getFiles()).as(tool + ": one step").isSameAs(before);
    }
  }

  @DisplayName("Land with the rectangle on the sea: filled, with a coast; one undo takes it back")
  @Test
  void landRectangleGetsCoast() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapFiles before = project.getFiles();

    // when
    outlined(
        project,
        DrawEditor.Paint.LAND,
        DrawEditor.Tool.RECTANGLE,
        MapCanvas.rectangle(new Point(100, 60), new Point(200, 140)));

    // then
    assertThat(isLand(project, 150, 100)).as("inside: land").isTrue();
    assertThat(pixel(project, 150, 100)).as("in the land's color").isEqualTo(LAND);
    assertThat(isLand(project, 90, 100)).as("outside: sea").isFalse();
    assertThat(pixel(project, 150, topOfLand(project, 150))).as("a coast").isEqualTo(COAST_RGB);
    assertThat(pixel(project, 90, 100)).as("the sea as it was").isEqualTo(SEA);
    project.undo();
    assertThat(project.getFiles()).as("one step").isSameAs(before);
    assertThat(project.getFiles().land()).as("the land as it was: none yet").isEmpty();
    assertThat(pixel(project, 150, 100)).as("the picture as it was").isEqualTo(SEA);
  }

  @DisplayName("Sea with the rectangle over a border inside land: the line stays where land does")
  @Test
  void seaRectangleKeepsBorderInLand() throws Exception {
    // given land over most of the sheet, a border down x 150
    final MapProject project = givenBlankSheet();
    givenLand(project);
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(150, 30), new Point(150, 170)), 3, Color.BLACK));

    // when sea fills a bay across the line's upper part
    outlined(
        project,
        DrawEditor.Paint.SEA,
        DrawEditor.Tool.RECTANGLE,
        MapCanvas.rectangle(new Point(120, 40), new Point(180, 90)));

    // then
    assertThat(isLand(project, 150, 60)).as("the bay is sea").isFalse();
    assertThat(pixel(project, 150, 60)).as("the line under it gone").isEqualTo(SEA);
    assertThat(pixel(project, 150, 130))
        .as("the line in the land left as drawn")
        .isEqualTo(Color.BLACK.getRGB());
    assertThat(pixel(project, 130, 130)).as("the land beside it as it was").isEqualTo(LAND);
  }

  @DisplayName("Land with the shape or a lasso: the area inside becomes land")
  @Test
  void landShapeAndLasso() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<Point> lasso = new ArrayList<>();
    for (int degree = 0; degree < 360; degree += 15) {
      final double wobble = degree % 30 == 0 ? 30 : 26;
      lasso.add(
          new Point(
              (int) Math.round(230 + wobble * Math.cos(Math.toRadians(degree))),
              (int) Math.round(100 + wobble * Math.sin(Math.toRadians(degree)))));
    }
    lasso.add(lasso.getFirst());

    // when
    final List<List<Point>> hexagon = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.chooseShape(DrawEditor.BorderShape.HEXAGON, 80, 0);
          editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.SHAPE);
          hexagon.add(editor.shapeAt(new Point(80, 100)));
          editor.stamped(hexagon.getFirst());
          editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.POLYGON);
          editor.outlined(lasso);
        });

    // then
    final Polygon shape = new Polygon();
    hexagon.getFirst().forEach(p -> shape.addPoint(p.x, p.y));
    final Point middle =
        new Point((int) shape.getBounds().getCenterX(), (int) shape.getBounds().getCenterY());
    assertThat(isLand(project, middle.x, middle.y)).as("the hexagon is land").isTrue();
    assertThat(pixel(project, middle.x, middle.y)).as("in the land's color").isEqualTo(LAND);
    assertThat(isLand(project, 230, 100)).as("the lasso is land").isTrue();
    assertThat(isLand(project, 160, 20)).as("between them the sea").isFalse();
  }

  @DisplayName("Land with a lasso that crosses itself, a figure eight: both loops become land")
  @Test
  void figureEightFillsBothLoops() throws Exception {
    // given
    final MapProject project = givenBlankSheet();

    // when the two diagonals cross at (150, 100)
    outlined(
        project,
        DrawEditor.Paint.LAND,
        DrawEditor.Tool.POLYGON,
        List.of(
            new Point(60, 100),
            new Point(120, 60),
            new Point(180, 140),
            new Point(240, 100),
            new Point(180, 60),
            new Point(120, 140),
            new Point(60, 100)));

    // then
    assertThat(isLand(project, 105, 100)).as("the left loop is land").isTrue();
    assertThat(isLand(project, 195, 100)).as("the right loop is land").isTrue();
    assertThat(isLand(project, 150, 65)).as("above the crossing the sea").isFalse();
  }

  @DisplayName("Land with a rectangle over the picture's edge: clipped, a coast only toward sea")
  @Test
  void rectangleOverEdgeIsClipped() throws Exception {
    // given
    final MapProject project = givenBlankSheet();

    // when
    outlined(
        project,
        DrawEditor.Paint.LAND,
        DrawEditor.Tool.RECTANGLE,
        MapCanvas.rectangle(new Point(-40, -40), new Point(100, 80)));

    // then
    int end = 0;
    while (isLand(project, end + 1, 40)) {
      end++;
    }
    assertThat(isLand(project, 0, 0)).as("land up to the corner").isTrue();
    assertThat(pixel(project, 0, 40)).as("no coast along the picture's edge").isEqualTo(LAND);
    assertThat(end).as("clipped at the rectangle's side").isBetween(98, 100);
    assertThat(pixel(project, end, 40)).as("a coast toward the sea").isEqualTo(COAST_RGB);
    assertThat(pixel(project, end + 1, 40)).as("then sea").isEqualTo(SEA);
  }

  @DisplayName("A fill outside the picture or of land on land changes nothing and says so")
  @Test
  void fillsNothingSaysSo() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final MapFiles before = project.getFiles();

    // when
    final List<String> told = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE);
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          for (final List<Point> area :
              List.of(
                  MapCanvas.rectangle(new Point(-90, -90), new Point(-10, -10)),
                  MapCanvas.rectangle(new Point(145, 95), new Point(155, 105)),
                  List.of(new Point(20, 20), new Point(40, 20), new Point(60, 20)))) {
            editor.outlined(area);
            told.add(
                Toast.shown(root.getLayeredPane())
                    .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                    .orElse(""));
          }
        });

    // then
    assertThat(project.getFiles()).as("no step").isSameAs(before);
    assertThat(told)
        .as("each told")
        .containsExactly(
            "! Not filled: the area is outside the map's picture.",
            "! Not filled: the area is land already.",
            "! Not filled: the area is too small.");
  }

  @DisplayName("Bucket with Land in a lake of an island: land, and no coast left inside")
  @Test
  void bucketFillsLake() throws Exception {
    // given an island with a lake in it
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.paintSurface(
        List.of(new Point(148, 100), new Point(152, 100)), 12, Surface.SEA, COAST);
    final MapFiles before = project.getFiles();

    // when
    final String told = bucket(project, DrawEditor.Paint.LAND, new Point(150, 100));

    // then
    assertThat(told).as("nothing to tell").isEmpty();
    assertThat(isLand(project, 150, 100)).as("the lake is land").isTrue();
    for (int y = 90; y <= 110; y++) {
      for (int x = 135; x <= 165; x++) {
        assertThat(pixel(project, x, y))
            .as("no coast of the lake left at " + x + "," + y)
            .isEqualTo(LAND);
      }
    }
    assertThat(pixel(project, 20, 20)).as("the sea outside as it was").isEqualTo(SEA);
    project.undo();
    assertThat(project.getFiles()).as("one step").isSameAs(before);
    assertThat(isLand(project, 150, 100)).as("the lake back").isFalse();
    assertThat(pixel(project, 150, 100)).as("in the picture too").isEqualTo(SEA);
  }

  @DisplayName("Bucket with Land in a sea split by a border: one side land, its line the coast")
  @Test
  void bucketStopsAtBorder() throws Exception {
    // given a border line from top to bottom of the sea
    final MapProject project = givenBlankSheet();
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(150, -5), new Point(150, 205)), 3, Color.BLACK));

    // when
    bucket(project, DrawEditor.Paint.LAND, new Point(50, 100));

    // then
    assertThat(isLand(project, 50, 100)).as("the left side is land").isTrue();
    assertThat(pixel(project, 50, 100)).as("in the land's color").isEqualTo(LAND);
    assertThat(isLand(project, 250, 100)).as("the right side stays sea").isFalse();
    assertThat(pixel(project, 250, 100)).as("as it was").isEqualTo(SEA);
    assertThat(isLand(project, 150, 100)).as("the line is the land's coast now").isTrue();
    assertThat(pixel(project, 150, 100)).as("drawn as coast").isEqualTo(COAST_RGB);
    assertThat(pixel(project, 140, 100)).as("no second coast beside it").isEqualTo(LAND);
  }

  @DisplayName("Bucket with Land beside a border left open by a pixel: the other side stays sea")
  @Test
  void bucketStopsAtGap() throws Exception {
    // given a border down the sea, one row of it missing
    final MapProject project = givenBlankSheet();
    final Graphics2D g = project.getFiles().picture().orElseThrow().createGraphics();
    g.setColor(Color.BLACK);
    g.fillRect(149, 0, 3, 100);
    g.fillRect(149, 101, 3, 99);
    g.dispose();

    // when
    bucket(project, DrawEditor.Paint.LAND, new Point(50, 100));

    // then
    assertThat(isLand(project, 50, 100)).as("the left side is land").isTrue();
    assertThat(isLand(project, 250, 100)).as("the right side stays sea").isFalse();
    assertThat(pixel(project, 250, 100)).as("as it was").isEqualTo(SEA);
    assertThat(pixel(project, 150, 50)).as("the border stays").isEqualTo(COAST_RGB);
    assertThat(pixel(project, 150, 150)).as("on both sides of the gap").isEqualTo(COAST_RGB);
  }

  @DisplayName("Bucket with Sea beside a 3 px border: the land beyond it keeps the border")
  @Test
  void bucketKeepsBorderOfLandBeyond() throws Exception {
    // given land with a border down it, 3 px wide
    final MapProject project = givenBlankSheet();
    givenLand(project);
    final Graphics2D g = project.getFiles().picture().orElseThrow().createGraphics();
    g.setColor(Color.BLACK);
    g.fillRect(149, 0, 3, 200);
    g.dispose();

    // when the land left of it is made sea
    bucket(project, DrawEditor.Paint.SEA, new Point(80, 100));

    // then
    assertThat(isLand(project, 80, 100)).as("the left is sea").isFalse();
    for (int x = 149; x <= 151; x++) {
      assertThat(isLand(project, x, 100))
          .as("the line pixel at " + x + " stays the right land's, as landOf finds it")
          .isTrue();
    }
    assertThat(pixel(project, 160, 100)).as("the right land as it was").isEqualTo(LAND);
  }

  @DisplayName("Bucket between two lines 2 px apart changes nothing and says so")
  @Test
  void bucketRefusesNarrowChannel() throws Exception {
    // given two lines down the sea with a channel of 2 px between them
    final MapProject project = givenBlankSheet();
    final Graphics2D g = project.getFiles().picture().orElseThrow().createGraphics();
    g.setColor(Color.BLACK);
    g.fillRect(146, 0, 3, 200);
    g.fillRect(151, 0, 3, 200);
    g.dispose();
    final MapFiles before = project.getFiles();

    // when
    final String told = bucket(project, DrawEditor.Paint.LAND, new Point(149, 100));

    // then
    assertThat(project.getFiles()).as("no step").isSameAs(before);
    assertThat(told).as("told").isEqualTo("! Too narrow to fill here: click a wider part.");
  }

  @DisplayName("Bucket on its own surface or on a line changes nothing and says so")
  @Test
  void bucketFillsNothingSaysSo() throws Exception {
    // given an island and a border across the sea
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(30, -5), new Point(30, 205)), 3, Color.BLACK));
    final MapFiles before = project.getFiles();

    // when
    final List<String> told =
        List.of(
            bucket(project, DrawEditor.Paint.LAND, new Point(150, 100)),
            bucket(project, DrawEditor.Paint.SEA, new Point(250, 100)),
            bucket(project, DrawEditor.Paint.SEA, new Point(30, 100)));

    // then
    assertThat(project.getFiles()).as("no step").isSameAs(before);
    assertThat(told)
        .as("each told")
        .containsExactly(
            "! Already land: click sea or a lake.",
            "! Already sea: click land or an island.",
            "! Click inside an area, not on its line.");
  }

  /** A click of Draw's bucket with the paint; the toast it showed, else "". */
  private static String bucket(
      final MapProject project, final DrawEditor.Paint paint, final Point at) throws Exception {
    final String[] told = new String[1];
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.choose(paint, DrawEditor.Tool.BUCKET);
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.filled(at);
          told[0] =
              Toast.shown(root.getLayeredPane())
                  .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                  .orElse("");
        });
    return told[0];
  }

  /** The closed line released on the map with the paint and tool chosen in Draw. */
  private static void outlined(
      final MapProject project,
      final DrawEditor.Paint paint,
      final DrawEditor.Tool tool,
      final List<Point> outline)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.choose(paint, tool);
          editor.outlined(outline);
        });
  }

  @DisplayName("Land with the line: a band as wide as Size along the clicked points, with coast")
  @Test
  void landLinePaintsBand() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapFiles before = project.getFiles();

    // when
    drawn(project, DrawEditor.Paint.LAND, DrawEditor.Tool.LINE,
        List.of(new Point(50, 50), new Point(250, 50), new Point(250, 150)));

    // then
    assertThat(isLand(project, 150, 50)).as("along the first part").isTrue();
    assertThat(isLand(project, 250, 120)).as("and the second").isTrue();
    assertThat(isLand(project, 150, 120)).as("not between them").isFalse();
    assertThat(isLand(project, 150, 50 - 30)).as("40 px wide at first").isFalse();
    assertThat(pixel(project, 150, topOfLand(project, 150))).as("a coast").isEqualTo(COAST_RGB);
    project.undo();
    assertThat(project.getFiles()).as("one step").isSameAs(before);
  }

  @DisplayName("Draw's eraser: a drag erases the line under it, a click a whole border, one step")
  @Test
  void eraserDragAndClick() throws Exception {
    for (final boolean click : List.of(false, true)) {
      // given: a black line 3 px wide down x 199 to 201
      final MapProject project = MapProject.newEmpty();
      final BufferedImage picture = MapPictureTest.givenPicture();
      project.loadPicture(picture, MapPicture.detect(picture));
      final BufferedImage before = project.getFiles().picture().orElseThrow();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
            editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
            if (click) {
              editor.borderErased(
                  project.getFiles().sharedBorderAt(new Point(200, 50), 3).orElseThrow());
            } else {
              editor.erased(List.of(new Point(200, 20), new Point(200, 90)));
            }
          });

      // then
      final String how = click ? "click" : "drag";
      assertThat(MapPicture.isBorder(project.getFiles().picture().orElseThrow().getRGB(200, 50)))
          .as(how + ": erased, the drag with three times the line's width")
          .isFalse();
      project.undo();
      assertThat(project.getFiles().picture()).as(how + ": one step").containsSame(before);
    }
  }

  /** The line released on the map with the paint and tool chosen in Draw. */
  private static void drawn(
      final MapProject project,
      final DrawEditor.Paint paint,
      final DrawEditor.Tool tool,
      final List<Point> line)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.choose(paint, tool);
          editor.drawn(line);
        });
  }

  @DisplayName("Land painted past the border of two lands at the coast: their merge starts off")
  @Test
  void paintedPastBorderStartsOff() throws Exception {
    // given Territory 3 and 4 with their border down to the coast at x 200, sea below
    final MapProject project =
        MapProject.newMap("Coasts", MapPictureTest.givenPicture(), List.of("Red"), folder)
            .project();

    // when land is painted along the coast in front of the border
    project.paintSurface(
        List.of(new Point(170, 235), new Point(230, 235)), 30, Surface.LAND, COAST);
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());
    final RedrawDialog.Content content = RedrawDialog.content(project, drawn, redrawn);

    // then
    assertThat(content.choices().get().asItWas()).as("the merge is not taken").isNotEmpty();
    assertThat(texts(content.root()))
        .as("said why")
        .anyMatch(
            text ->
                text.contains(
                    "Territory 3 and Territory 4 would become one through land painted past their"
                        + " border."));
  }

  @DisplayName("Each shape's outline is closed, with its corners on a circle as wide as its size")
  @Test
  void shapesAreClosedRegularOutlines() {
    // given
    final Point center = new Point(500, 400);

    for (final DrawEditor.BorderShape shape : DrawEditor.BorderShape.values()) {
      // when
      final List<Point> outline = shape.outline(center, 200, 0);

      // then
      assertThat(outline.getLast()).as(shape + " closed").isEqualTo(outline.getFirst());
      assertThat(outline)
          .as(shape + "'s points 100 px from its center")
          .allMatch(p -> Math.abs(p.distance(center) - 100) <= 1.5);
      if (shape != DrawEditor.BorderShape.CIRCLE) {
        assertThat(outline).as(shape + "'s corners").hasSize(shape.corners + 1);
        assertThat(Set.copyOf(outline)).as(shape + "'s corners differ").hasSize(shape.corners);
        assertThat(outline.stream().mapToInt(p -> p.y).max().orElseThrow())
            .as(shape + " lies flat on a side at the bottom")
            .isEqualTo(outline.getFirst().y)
            .isEqualTo(outline.get(shape.corners - 1).y);
      }
    }
  }

  @DisplayName("A shape reads right in the banner's sentence: an octagon, a hexagon")
  @Test
  void shapeInSentence() {
    assertThat(DrawEditor.BorderShape.OCTAGON.phrase())
        .as("an before a vowel")
        .isEqualTo("an octagon");
    assertThat(DrawEditor.BorderShape.HEXAGON.phrase())
        .as("a before a consonant")
        .isEqualTo("a hexagon");
  }

  @DisplayName("A rotation turns a shape clockwise: a hexagon by 30° stands on a corner")
  @Test
  void rotationTurnsShape() {
    // given
    final Point center = new Point(0, 0);

    // when
    final List<Point> flat = DrawEditor.BorderShape.HEXAGON.outline(center, 100, 0);
    final List<Point> turned = DrawEditor.BorderShape.HEXAGON.outline(center, 100, 30);

    // then
    assertThat(flat).as("unturned: corners left and right").contains(new Point(50, 0));
    assertThat(turned)
        .as("turned: corners at the top and bottom")
        .contains(new Point(0, -50), new Point(0, 50));
  }

  @DisplayName("A hexagon clicked on land is one step that Make territories finds as a territory")
  @Test
  void hexagonBecomesTerritory() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenLand(project);
    final BufferedImage before = project.getFiles().picture().orElseThrow();

    // when
    givenHexagons(project, new Point(150, 78));
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());

    // then
    final MapPicture.DetectedTerritory hexagon = areaAt(redrawn, new Point(150, 78));
    // 3/2 √3 r² for r 25, give or take the line's width
    assertThat(area(hexagon.outlines().getFirst()))
        .as("about the hexagon's area")
        .isCloseTo(1624, withPercentage(15));
    assertThat(hexagon.water()).as("land").isFalse();
    project.undo();
    assertThat(project.getFiles().picture()).as("one step: undone").contains(before);
  }

  @DisplayName("Hexagons or squares clicked a few px off their place snap edge to edge")
  @Test
  void snappedShapesAreNeighbours() throws Exception {
    // the grid's places from the map's corner for size 50: a hexagon's 25 √3 apart, a square's
    // 25 √2
    record Case(DrawEditor.BorderShape shape, Point one, Point other, Point exact) {}
    for (final Case shape :
        List.of(
            new Case(
                DrawEditor.BorderShape.HEXAGON,
                new Point(152, 84),
                new Point(148, 132),
                new Point(150, 130)),
            new Case(
                DrawEditor.BorderShape.SQUARE,
                new Point(143, 104),
                new Point(139, 143),
                new Point(141, 141)))) {
      // given
      final MapProject project = givenBlankSheet(Files.createTempDirectory(folder, "snap"));
      givenLand(project);

      // when
      givenShapes(project, shape.shape(), shape.one(), shape.other());
      final MapFiles drawn = project.getFiles();
      final MapFiles.Redrawn redrawn =
          drawn.withBordersFrom(
              drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());

      // then
      final MapPicture.DetectedTerritory one = areaAt(redrawn, shape.one());
      final MapPicture.DetectedTerritory other = areaAt(redrawn, shape.exact());
      assertThat(one.name()).as(shape.shape() + ": two territories").isNotEqualTo(other.name());
      assertThat(redrawn.detected().connections())
          .as(shape.shape() + ": neighbours")
          .anyMatch(n -> Set.of(n.t1(), n.t2()).equals(Set.of(one.name(), other.name())));
      assertThat(redrawn.detected().territories())
          .as(shape.shape() + ": no sliver between them")
          .allMatch(t -> t.outlines().stream().mapToDouble(DrawEditorTest::area).sum() > 300);
    }
  }

  @DisplayName("Snapping goes to the nearest place of the shape's grid, turned with it")
  @Test
  void snapsToNearestGridPlace() {
    for (final DrawEditor.BorderShape shape :
        List.of(
            DrawEditor.BorderShape.TRIANGLE,
            DrawEditor.BorderShape.SQUARE,
            DrawEditor.BorderShape.HEXAGON)) {
      for (final int degrees : List.of(0, 20)) {
        // given
        final java.awt.geom.Point2D place = shape.snapped(new Point(400, 300), 80, degrees);

        // when
        final java.awt.geom.Point2D near =
            shape.snapped(
                new java.awt.geom.Point2D.Double(place.getX() + 3, place.getY() - 2), 80, degrees);

        // then
        assertThat(place.distance(400, 300))
            .as(shape + " turned " + degrees + ": a place near the click")
            .isLessThan(40);
        assertThat(near.distance(place)).as(shape + ": a few px off, the same place").isZero();
        assertThat(shape.snapped(new Point(0, 0), 80, degrees).distance(0, 0))
            .as(shape + ": the grid starts at the map's corner")
            .isLessThan(1e-9);
      }
    }
  }

  @DisplayName("A shape too small for its lines or off the picture is not drawn")
  @Test
  void refusesShapesNotDrawable() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    // a coast 5 px wide: the picture's lines are as wide, so a shape needs 30 px
    project.paintSurface(
        List.of(new Point(100, 100), new Point(200, 100)),
        180,
        Surface.LAND,
        new LineStyle(5, Color.BLACK));
    final MapFiles before = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.chooseShape(DrawEditor.BorderShape.OCTAGON, 20, 0);
          editor.stamped(editor.shapeAt(new Point(150, 100)));
          editor.chooseShape(DrawEditor.BorderShape.OCTAGON, 50, 0);
          editor.stamped(editor.shapeAt(new Point(-200, -200)));
        });

    // then
    assertThat(project.getFiles()).as("no step").isSameAs(before);
  }

  @DisplayName("Three points on an island: one step, three neighbouring lands, the sea untouched")
  @Test
  void pointsOnIslandBecomeTerritories() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final List<Point> centers =
        List.of(new Point(130, 100), new Point(150, 100), new Point(170, 100));

    // when
    final DrawEditor editor = givenPoints(project, centers);
    final BufferedImage beforeButton = project.getFiles().picture().orElseThrow();
    SwingUtilities.invokeAndWait(editor::drawPoints);
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());

    // then
    assertThat(beforeButton).as("nothing drawn before the button").isSameAs(before);
    final List<String> lands =
        centers.stream().map(c -> areaAt(redrawn, c)).map(t -> t.name()).distinct().toList();
    assertThat(lands).as("a land territory per point").hasSize(3);
    assertThat(centers.stream().map(c -> areaAt(redrawn, c).water()))
        .as("all land")
        .containsOnly(false);
    assertThat(redrawn.detected().connections())
        .as("the cells side by side are neighbours")
        .anyMatch(n -> Set.of(n.t1(), n.t2()).equals(Set.of(lands.get(0), lands.get(1))))
        .anyMatch(n -> Set.of(n.t1(), n.t2()).equals(Set.of(lands.get(1), lands.get(2))));
    assertThat(changedPixels(project, before, false)).as("the sea untouched").isZero();
    assertThat(editor.points()).as("the points stay, to move and draw again").hasSize(3);
    project.undo();
    assertThat(project.getFiles().picture()).as("one step: undone").contains(before);
  }

  @DisplayName("Points at sea make sea zones and never cut the island between them")
  @Test
  void pointsAtSeaBecomeSeaZones() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final BufferedImage before = project.getFiles().picture().orElseThrow();

    // when
    final DrawEditor editor =
        givenPoints(project, List.of(new Point(40, 100), new Point(260, 100)));
    SwingUtilities.invokeAndWait(editor::drawPoints);
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());

    // then
    assertThat(changedPixels(project, before, true)).as("the island untouched").isZero();
    assertThat(changedPixels(project, before, false)).as("a line through the sea").isPositive();
    final MapPicture.DetectedTerritory west = areaAt(redrawn, new Point(40, 100));
    final MapPicture.DetectedTerritory east = areaAt(redrawn, new Point(260, 100));
    assertThat(List.of(west.water(), east.water())).as("sea zones").containsOnly(true);
    assertThat(west.name()).as("two of them").isNotEqualTo(east.name());
    assertThat(areaAt(redrawn, new Point(150, 100)).water()).as("the island stays land").isFalse();
  }

  @DisplayName("Fill sea puts points only on the sea, about area / size² of them, not by others")
  @Test
  void fillSeaPutsPointsOnTheSea() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final Point there = new Point(50, 50);
    final DrawEditor editor = givenPoints(project, List.of(there));
    final MapFiles before = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseCellSize(30);
          editor.fillPoints(Surface.SEA);
        });

    // then
    final List<Point> added = editor.points().subList(1, editor.points().size());
    assertThat(added).as("only on the sea").noneMatch(p -> isLand(project, p.x, p.y));
    assertThat(added).as("not by the point there").allMatch(p -> p.distance(there) >= 15);
    // 300 x 200 less the island's 60 x 40, in cells of 30 x 30
    assertThat((double) added.size()).as("about area / size²").isCloseTo(64, withPercentage(25));
    assertThat(project.getFiles()).as("nothing drawn, no step").isSameAs(before);
  }

  @DisplayName("Fill land puts points only on the land")
  @Test
  void fillLandPutsPointsOnTheLand() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenLand(project);
    final DrawEditor editor = givenPoints(project, List.of());

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseCellSize(40);
          editor.fillPoints(Surface.LAND);
        });

    // then
    assertThat(editor.points()).as("some").isNotEmpty().allMatch(p -> isLand(project, p.x, p.y));
  }

  @DisplayName("Cells found while the map changed are not drawn: the step made meanwhile stays")
  @Test
  void cellsNotDrawnAfterChange() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor =
        givenPoints(project, List.of(new Point(130, 100), new Point(170, 100)));
    final List<Runnable> found = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          editor.findCells =
              (work, done) ->
                  found.add(
                      () -> {
                        try {
                          done.accept(Optional.of(work.call()));
                        } catch (final Exception e) {
                          throw new IllegalStateException(e);
                        }
                      });
          editor.drawPoints();
        });

    // when a stroke while the cells are found
    project.paintSurface(
        List.of(new Point(40, 40), new Point(50, 40)), 10, Surface.LAND, COAST);
    final MapFiles changed = project.getFiles();
    SwingUtilities.invokeAndWait(() -> found.forEach(Runnable::run));

    // then
    assertThat(found).as("the cells were looked for").hasSize(1);
    assertThat(project.getFiles()).as("nothing drawn over the change").isSameAs(changed);
  }

  @DisplayName("Without memory for the cells Draw these borders is refused and draws nothing")
  @Test
  void cellsNeedRoom() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor =
        givenPoints(project, List.of(new Point(130, 100), new Point(170, 100)));
    final MapFiles before = project.getFiles();
    final List<String> refused = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.refuse = refused::add;
          editor.freeMemory = () -> 0;
          editor.drawPoints();
        });

    // then
    assertThat(refused).as("said why").singleElement().asString().contains("memory");
    assertThat(project.getFiles()).as("nothing drawn").isSameAs(before);
  }

  @DisplayName("On the map a click adds a point, a drag or arrow moves it, right-click or Delete")
  @Test
  void pointsOnTheMap() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor = givenPoints(project, List.of());
    final List<List<Point>> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas.Overlay onMap = editor.pointsOverlay;
          onMap.clicked(new Point(130, 100));
          onMap.clicked(new Point(170, 100));
          // a click on a point chooses it, adding none
          onMap.clicked(new Point(131, 101));
          seen.add(editor.points());
          onMap.moved(onMap.itemAt(new Point(130, 100)).orElseThrow(), new Point(5, 0));
          seen.add(editor.points());
          onMap.rightClicked(new Point(170, 100));
          seen.add(editor.points());
          // Delete removes the one chosen
          onMap.clicked(new Point(135, 100));
          onMap.remove(onMap.chosen().orElseThrow());
          seen.add(editor.points());
        });

    // then
    assertThat(seen.get(0))
        .as("two added")
        .containsExactly(new Point(130, 100), new Point(170, 100));
    assertThat(seen.get(1))
        .as("moved")
        .containsExactly(new Point(135, 100), new Point(170, 100));
    assertThat(seen.get(2)).as("right-click removed it").containsExactly(new Point(135, 100));
    assertThat(seen.get(3)).as("Delete removed the chosen one").isEmpty();
  }

  /** Draw's Borders layer with Points, these clicked, its cells found at once. */
  private static DrawEditor givenPoints(final MapProject project, final List<Point> points)
      throws Exception {
    final DrawEditor[] editor = new DrawEditor[1];
    SwingUtilities.invokeAndWait(
        () -> {
          editor[0] = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor[0].findCells =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor[0].choosePoints();
          points.forEach(editor[0]::addPoint);
        });
    return editor[0];
  }

  /** Pixels that differ from the picture before, on the land as it was or on the sea. */
  private static int changedPixels(
      final MapProject project, final BufferedImage before, final boolean onLand) {
    final BufferedImage now = project.getFiles().picture().orElseThrow();
    final BufferedImage land = project.getFiles().land().orElseThrow();
    int changed = 0;
    for (int y = 0; y < now.getHeight(); y++) {
      for (int x = 0; x < now.getWidth(); x++) {
        if ((land.getRaster().getSample(x, y, 0) != 0) == onLand
            && now.getRGB(x, y) != before.getRGB(x, y)) {
          changed++;
        }
      }
    }
    return changed;
  }

  /** Land over most of the sheet, 280 x 180. */
  private static void givenLand(final MapProject project) {
    project.paintSurface(
        List.of(new Point(100, 100), new Point(200, 100)), 180, Surface.LAND, COAST);
  }

  /** Hexagons of size 50 clicked at the points with Draw's Borders layer. */
  private static void givenHexagons(final MapProject project, final Point... at)
      throws Exception {
    givenShapes(project, DrawEditor.BorderShape.HEXAGON, at);
  }

  /** Shapes of size 50 clicked at the points with Draw's Borders layer, snapping as at first. */
  private static void givenShapes(
      final MapProject project, final DrawEditor.BorderShape shape, final Point... at)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.chooseShape(shape, 50, 0);
          for (final Point point : at) {
            editor.stamped(editor.shapeAt(point));
          }
        });
  }

  private static MapPicture.DetectedTerritory areaAt(
      final MapFiles.Redrawn redrawn, final Point at) {
    return redrawn.detected().territories().stream()
        .filter(t -> t.outlines().stream().anyMatch(o -> o.contains(at)))
        .min(Comparator.comparingDouble(t -> area(t.outlines().getFirst())))
        .orElseThrow();
  }

  /** The polygon's area by the shoelace formula. */
  private static double area(final Polygon outline) {
    double twice = 0;
    for (int i = 0; i < outline.npoints; i++) {
      final int j = (i + 1) % outline.npoints;
      twice += (double) outline.xpoints[i] * outline.ypoints[j]
          - (double) outline.xpoints[j] * outline.ypoints[i];
    }
    return Math.abs(twice) / 2;
  }

  private static int terrainAt(final MapProject project, final int x, final int y) {
    return project.getFiles().terrain().orElseThrow().getRaster().getSample(x, y, 0);
  }

  /** Forest painted across the island and the sea beside it, from (130, 100) to (230, 100). */
  private static Optional<Rectangle> givenForest(final MapProject project) {
    return project.paintTerrain(
        List.of(new Point(130, 100), new Point(230, 100)), 20, Optional.of("Forest"));
  }

  @DisplayName("A terrain stroke sets the texture's number in one step; undo takes it back")
  @Test
  void terrainStrokeIsOneStep() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final MapFiles island = project.getFiles();

    // when
    final Optional<Rectangle> region = givenForest(project);
    final int number = terrainAt(project, 200, 100);
    final String name = project.getFiles().terrainNames().get(number);
    project.undo();

    // then
    assertThat(region.orElseThrow().contains(200, 100)).as("the stroke's region").isTrue();
    assertThat(number).as("a number of its own").isPositive();
    assertThat(name).as("the number's texture").isEqualTo("Forest");
    assertThat(project.getFiles()).as("one undo: before the stroke").isSameAs(island);
    assertThat(project.getFiles().terrain()).as("no terrain then").isEmpty();
  }

  @DisplayName("No terrain takes painted terrain away, and the same texture keeps its number")
  @Test
  void noTerrainErases() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenForest(project);
    final int forest = terrainAt(project, 150, 100);

    // when
    project.paintTerrain(List.of(new Point(150, 100)), 10, Optional.empty());
    project.paintTerrain(List.of(new Point(220, 100)), 4, Optional.of("Forest"));

    // then
    assertThat(terrainAt(project, 150, 100)).as("taken away").isZero();
    assertThat(terrainAt(project, 220, 100)).as("the same number").isEqualTo(forest);
    assertThat(terrainAt(project, 180, 100)).as("the rest stays").isEqualTo(forest);
    assertThat(project.getFiles().terrainNames()).as("one texture, once").hasSize(1);
  }

  @DisplayName("The terrain is saved as draw/terrain.png with its names, listed, and read on open")
  @Test
  void savesAndReadsTerrain() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    project.save();
    givenForest(project);
    final Path mapFolder = project.getFolder().orElseThrow();
    final Path file = mapFolder.resolve(MapFiles.TERRAIN_FILE);

    // when
    final List<Path> listed = project.filesToSave();
    project.save();
    final List<Path> again = project.filesToSave();
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());

    // then
    assertThat(listed)
        .as("the save says it writes the terrain and its names")
        .contains(file, mapFolder.resolve("map.properties"));
    assertThat(again).as("unchanged, it is not written again").doesNotContain(file);
    assertThat(Files.readString(mapFolder.resolve("map.properties")))
        .as("the texture's number written")
        .contains(MapFiles.TERRAIN_NAME + "1=Forest");
    assertThat(terrainAt(opened, 200, 100)).as("read again: the forest").isEqualTo(1);
    assertThat(terrainAt(opened, 20, 20)).as("and no terrain elsewhere").isZero();
    assertThat(opened.getFiles().terrainNames()).as("with its name").containsEntry(1, "Forest");
  }

  @DisplayName("A resized map's terrain is scaled with it, pixel by pixel")
  @Test
  void resizesTerrain() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenForest(project);

    // when
    final BufferedImage terrain = project.getFiles().resized(2).terrain().orElseThrow();

    // then
    assertThat(terrain.getWidth()).as("twice as wide").isEqualTo(600);
    assertThat(terrain.getRaster().getSample(400, 200, 0)).as("the forest, doubled").isEqualTo(1);
    assertThat(terrain.getRaster().getSample(40, 40, 0)).as("none elsewhere").isZero();
  }

  @DisplayName("After a terrain stroke the relief made here is made anew there, else not")
  @Test
  void remakesReliefAfterStroke() throws Exception {
    // given one map with a relief made here and one with a relief made elsewhere
    final MapProject made = givenBlankSheet();
    givenRelief(made, Optional.of("50"));
    final MapProject elsewhere = givenBlankSheet(Files.createDirectory(folder.resolve("other")));
    givenRelief(elsewhere, Optional.empty());
    final List<Rectangle> remade = new ArrayList<>();
    final List<Rectangle> remadeElsewhere = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          givenTerrainBrush(made, (region, taken, dropped, failed) -> remade.add(region))
              .painted(List.of(new Point(130, 100), new Point(230, 100)));
          givenTerrainBrush(elsewhere, (region, taken, dropped, failed) -> remadeElsewhere.add(region))
              .painted(List.of(new Point(130, 100), new Point(230, 100)));
        });

    // then
    assertThat(remade).as("made anew once").hasSize(1);
    assertThat(remade.getFirst().contains(200, 100)).as("where the terrain changed").isTrue();
    assertThat(remadeElsewhere).as("a relief made elsewhere stays").isEmpty();
  }

  @DisplayName("A relief remake dropped as the map changed meanwhile is tried again")
  @Test
  void remakesDroppedReliefAgain() throws Exception {
    // given a relief made here; remakes end only when the test says so
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50"));
    final List<Rectangle> remade = new ArrayList<>();
    final List<Runnable> taken = new ArrayList<>();
    final List<Runnable> dropped = new ArrayList<>();
    final List<Integer> inFlight = new ArrayList<>();

    // when two strokes are painted before the first remake ends, which is dropped
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              givenTerrainBrush(
                  project,
                  (region, onTaken, onDropped, onFailed) -> {
                    remade.add(region);
                    taken.add(onTaken);
                    dropped.add(onDropped);
                  });
          editor.painted(List.of(new Point(30, 30), new Point(60, 30)));
          editor.painted(List.of(new Point(200, 150), new Point(260, 150)));
          inFlight.add(remade.size());
          dropped.getFirst().run();
          inFlight.add(remade.size());
          taken.getLast().run();
          inFlight.add(remade.size());
        });

    // then
    assertThat(inFlight.getFirst()).as("one remake at a time").isEqualTo(1);
    assertThat(remade.getFirst().contains(45, 30)).as("the first stroke").isTrue();
    assertThat(inFlight.get(1)).as("dropped: made again").isEqualTo(2);
    assertThat(remade.get(1).contains(45, 30) && remade.get(1).contains(230, 150))
        .as("with the second stroke")
        .isTrue();
    assertThat(inFlight.get(2)).as("taken: nothing left to make").isEqualTo(2);
  }

  @DisplayName("A relief remake that failed does not block the next stroke's")
  @Test
  void remakesAfterFailure() throws Exception {
    // given a relief made here whose first remake fails
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50"));
    final List<Rectangle> remade = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              givenTerrainBrush(
                  project,
                  (region, taken, dropped, failed) -> {
                    remade.add(region);
                    (remade.size() == 1 ? failed : taken).run();
                  });
          editor.painted(List.of(new Point(30, 30), new Point(60, 30)));
          editor.painted(List.of(new Point(200, 150), new Point(260, 150)));
        });

    // then
    assertThat(remade).as("not tried again at once, but with the next stroke").hasSize(2);
    assertThat(remade.get(1).contains(230, 150)).as("the next stroke's region").isTrue();
  }

  @DisplayName("A new picture of another size drops the terrain; one of the same size keeps it")
  @Test
  void newPictureDropsOrKeepsTerrain() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenForest(project);
    project.save();
    final Path file = project.getFolder().orElseThrow().resolve(MapFiles.TERRAIN_FILE);
    final BufferedImage sameSize = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);

    // when
    project.loadPicture(sameSize);
    final boolean keptForSameSize = project.getFiles().terrain().isPresent();
    project.loadPicture(MapPictureTest.givenPicture());
    final List<Path> listed = project.filesToSave();
    project.save();

    // then
    assertThat(keptForSameSize).as("a picture of the same size keeps the terrain").isTrue();
    assertThat(project.getFiles().terrain()).as("another size drops it").isEmpty();
    assertThat(listed).as("the save says it removes the file").contains(file);
    assertThat(file).as("removed").doesNotExist();
    assertThat(MapFolder.backupOf(file)).as("its first version kept").exists();
  }

  @DisplayName("A terrain file that does not read is not replaced: Draw paints no terrain")
  @Test
  void unreadTerrainStays() throws Exception {
    // given a terrain file of another size than the map
    final MapProject saved = givenBlankSheet();
    saved.save();
    final Path file = saved.getFolder().orElseThrow().resolve(MapFiles.TERRAIN_FILE);
    Files.createDirectories(file.getParent());
    ImageIO.write(MapFiles.newTerrain(10, 10), "png", file.toFile());
    final byte[] before = Files.readAllBytes(file);
    final MapProject project = MapProject.open(saved.getXmlFile().orElseThrow());

    // when
    final Optional<Rectangle> painted = givenForest(project);
    project.save();

    // then
    assertThat(project.whyNoTerrain()).as("said why").isPresent();
    assertThat(painted).as("nothing painted").isEmpty();
    assertThat(Files.readAllBytes(file)).as("the file as it was").isEqualTo(before);
  }

  @DisplayName("Adding, moving, editing and removing a label are steps each, undone one by one")
  @Test
  void labelsAreSteps() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<List<Labels.Item>> after = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.startText();
          editor.overlay.clicked(new Point(100, 60));
          after.add(labels(project));
          editor.overlay.moved(0, new Point(20, 10));
          after.add(labels(project));
          textArea(editor.page()).setText("Ruritania");
          editor.commit();
          after.add(labels(project));
          editor.overlay.remove(0);
          after.add(labels(project));
        });
    final List<List<Labels.Item>> undone = new ArrayList<>();
    for (int i = 0; i < 3; i++) {
      project.undo();
      undone.add(labels(project));
    }
    project.undo();

    // then
    assertThat(after.get(0))
        .as("a text added where clicked")
        .containsExactly(Labels.Text.of(new Point(100, 60), "Name", Labels.Preset.TERRITORY_NAME));
    assertThat(after.get(1).getFirst().at()).as("moved").isEqualTo(new Point(120, 70));
    assertThat(((Labels.Text) after.get(2).getFirst()).text())
        .as("its text typed")
        .isEqualTo("Ruritania");
    assertThat(after.get(3)).as("removed").isEmpty();
    assertThat(undone)
        .as("each undo one step back")
        .containsExactly(after.get(2), after.get(1), after.get(0));
    assertThat(labels(project)).as("before the first: none").isEmpty();
  }

  @DisplayName("Adding, moving, changing and removing a stamp are steps each, undone one by one")
  @Test
  void stampsAreSteps() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<List<Labels.Item>> after = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.startStamp(Labels.Stamp.Kind.CITY);
          editor.overlay.clicked(new Point(100, 60));
          after.add(labels(project));
          editor.overlay.moved(0, new Point(20, 10));
          after.add(labels(project));
          comboBox(editor.page()).setSelectedItem(Labels.Stamp.Kind.FOREST);
          after.add(labels(project));
          spinner(editor.page()).setValue(40);
          after.add(labels(project));
          editor.askColor = (now, title) -> Optional.of(Color.BLUE);
          button(editor.page(), "Choose…").doClick();
          after.add(labels(project));
          editor.overlay.remove(0);
          after.add(labels(project));
        });
    final List<List<Labels.Item>> undone = new ArrayList<>();
    for (int i = 0; i < 5; i++) {
      project.undo();
      undone.add(labels(project));
    }
    project.undo();

    // then
    assertThat(after.get(0))
        .as("a city added where clicked")
        .containsExactly(Labels.Stamp.of(new Point(100, 60), Labels.Stamp.Kind.CITY));
    assertThat(after.get(1).getFirst().at()).as("moved").isEqualTo(new Point(120, 70));
    assertThat(after.get(2))
        .as("a forest in its color, the size kept")
        .containsExactly(
            new Labels.Stamp(
                new Point(120, 70),
                Labels.Stamp.Kind.FOREST,
                Labels.Stamp.Kind.CITY.size,
                Labels.Stamp.Kind.FOREST.color));
    assertThat(after.get(3))
        .as("bigger, still a forest")
        .containsExactly(
            new Labels.Stamp(
                new Point(120, 70), Labels.Stamp.Kind.FOREST, 40, Labels.Stamp.Kind.FOREST.color));
    assertThat(after.get(4))
        .as("blue")
        .containsExactly(
            new Labels.Stamp(new Point(120, 70), Labels.Stamp.Kind.FOREST, 40, Color.BLUE));
    assertThat(after.get(5)).as("removed").isEmpty();
    assertThat(undone)
        .as("each undo one step back")
        .containsExactly(after.get(4), after.get(3), after.get(2), after.get(1), after.get(0));
    assertThat(labels(project)).as("before the first: none").isEmpty();
  }

  @DisplayName("After a stamp moved the relief made here is made anew over its old and new bounds")
  @Test
  void remakesReliefOverStamps() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50"));
    final List<Rectangle> remade = new ArrayList<>();
    final Labels.Stamp compass =
        Labels.Stamp.of(new Point(60, 60), Labels.Stamp.Kind.COMPASS_ROSE);
    final Labels.Layer layer = Labels.Layer.of(List.of(compass), Optional.empty());
    final Rectangle was = layer.bounds(compass);
    final Rectangle is = layer.bounds(compass.movedTo(new Point(210, 140)));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              givenEditor(
                  project,
                  (region, taken, dropped, failed) -> {
                    remade.add(region);
                    taken.run();
                  });
          editor.startStamp(Labels.Stamp.Kind.COMPASS_ROSE);
          editor.overlay.clicked(new Point(60, 60));
          editor.overlay.moved(0, new Point(150, 80));
        });

    // then
    assertThat(remade).as("made anew after each").hasSize(2);
    assertThat(remade.getFirst()).as("where it was added").isEqualTo(was);
    assertThat(remade.get(1)).as("where it was and where it is").isEqualTo(was.union(is));
  }

  /** The last spinner: the chosen item's, below the layers' coast strength. */
  private static JSpinner spinner(final Component root) {
    return all(root)
        .filter(JSpinner.class::isInstance)
        .map(JSpinner.class::cast)
        .reduce((first, last) -> last)
        .orElseThrow();
  }

  private static AbstractButton button(final Component root, final String text) {
    return all(root)
        .filter(AbstractButton.class::isInstance)
        .map(AbstractButton.class::cast)
        .filter(b -> text.equals(b.getText()))
        .findFirst()
        .orElseThrow();
  }

  private static Stream<Component> all(final Component root) {
    return root instanceof Container container
        ? Stream.concat(
            Stream.of(root),
            Arrays.stream(container.getComponents()).flatMap(DrawEditorTest::all))
        : Stream.of(root);
  }

  private static JComboBox<?> comboBox(final Component root) {
    if (root instanceof JComboBox<?> box) {
      return box;
    }
    if (root instanceof Container container) {
      for (final Component child : container.getComponents()) {
        try {
          return comboBox(child);
        } catch (final IllegalStateException e) {
          // not in this one
        }
      }
    }
    throw new IllegalStateException("no combo box");
  }

  @DisplayName("Labels are saved to draw/labels.txt only when they changed, and read on open")
  @Test
  void savesAndReadsLabels() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    project.save();
    final Path file = project.getFolder().orElseThrow().resolve(Labels.FILE);
    final List<Path> before = project.filesToSave();
    final List<Labels.Item> items =
        List.of(Labels.Text.of(new Point(30, 40), "Mare; nostrum\nüber", Labels.Preset.SEA_NAME));

    // when
    project.setLabels(items);
    final List<Path> listed = project.filesToSave();
    project.save();
    final List<Path> again = project.filesToSave();
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());

    // then
    assertThat(before).as("nothing to write before").doesNotContain(file);
    assertThat(listed).as("the save says it writes them").contains(file);
    assertThat(again).as("unchanged, not written again").doesNotContain(file);
    assertThat(opened.getFiles().labels()).as("read again").contains(items);
  }

  @DisplayName("Labels all removed: the save removes draw/labels.txt, its first version kept")
  @Test
  void removesEmptiedLabelsFile() throws Exception {
    // given a label saved
    final MapProject project = givenBlankSheet();
    project.setLabels(List.of(Labels.Text.of(new Point(30, 40), "Rome", Labels.Preset.SMALL_NOTE)));
    project.save();
    final Path file = project.getFolder().orElseThrow().resolve(Labels.FILE);

    // when
    project.setLabels(List.of());
    final List<Path> listed = project.filesToSave();
    project.save();

    // then
    assertThat(listed).as("the save says it removes the file").contains(file);
    assertThat(file).as("removed").doesNotExist();
    assertThat(MapFolder.backupOf(file)).as("its first version kept").exists();
  }

  @DisplayName("A picture's scale never falls below 1 %, so its file reads back")
  @Test
  void keepsPictureScale() {
    // given
    final Labels.Picture tiny = new Labels.Picture(new Point(5, 5), "castle.png", 0);

    // when
    final Optional<List<Labels.Item>> read = Labels.parse(Labels.text(List.of(tiny)));

    // then
    assertThat(tiny.scale()).as("1 %").isEqualTo(Labels.SMALLEST_SCALE);
    assertThat(read).as("read back").contains(List.of(tiny));
  }

  @DisplayName("A labels file that does not read is not replaced: Draw adds no label")
  @Test
  void unreadLabelsStay() throws Exception {
    // given
    final MapProject saved = givenBlankSheet();
    saved.save();
    final Path file = saved.getFolder().orElseThrow().resolve(Labels.FILE);
    Files.createDirectories(file.getParent());
    Files.writeString(file, "text;one;2;Territory name;18;000000;Rome\n");
    final byte[] before = Files.readAllBytes(file);
    final MapProject project = MapProject.open(saved.getXmlFile().orElseThrow());

    // when
    final Optional<Rectangle> changed =
        project.setLabels(List.of(Labels.Text.of(new Point(5, 5), "A", Labels.Preset.SMALL_NOTE)));
    project.save();

    // then
    assertThat(project.whyNoLabels()).as("said why").isPresent();
    assertThat(changed).as("nothing changed").isEmpty();
    assertThat(project.getFiles().labels()).as("no labels taken").isEmpty();
    assertThat(Files.readAllBytes(file)).as("the file as it was").isEqualTo(before);
  }

  @DisplayName("A resized map's labels move and grow with it")
  @Test
  void resizesLabels() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    project.setLabels(
        List.of(Labels.Text.of(new Point(100, 50), "Rome", Labels.Preset.TERRITORY_NAME)));

    // when
    final Labels.Item resized = project.getFiles().resized(2).labels().orElseThrow().getFirst();

    // then
    assertThat(resized.at()).as("twice as far").isEqualTo(new Point(200, 100));
    assertThat(((Labels.Text) resized).size())
        .as("twice as big")
        .isEqualTo(Labels.Preset.TERRITORY_NAME.size * 2);
  }

  @DisplayName("After a label moved the relief made here is made anew where it was and is")
  @Test
  void remakesReliefOverLabels() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50"));
    final List<Rectangle> remade = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              givenEditor(
                  project,
                  (region, taken, dropped, failed) -> {
                    remade.add(region);
                    taken.run();
                  });
          editor.startText();
          editor.overlay.clicked(new Point(60, 60));
          editor.overlay.moved(0, new Point(150, 80));
        });

    // then
    assertThat(remade).as("made anew after each").hasSize(2);
    assertThat(remade.getFirst().contains(60, 60)).as("where it was added").isTrue();
    assertThat(remade.get(1).contains(60, 60) && remade.get(1).contains(210, 140))
        .as("where it was and where it is")
        .isTrue();
  }

  @DisplayName("A coast setting takes the whole relief made in it and the look as one step")
  @Test
  void coastSettingIsOneStep() throws Exception {
    // given a relief made here
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50,waves,texture"));
    final BufferedImage before = project.getFiles().relief().orElseThrow();
    final List<Background> started = new ArrayList<>();
    final List<String> meanwhile = new ArrayList<>();

    // when Waves is turned off and the relief made
    SwingUtilities.invokeAndWait(
        () -> {
          button(givenCoastEditor(project, started).page(), "Waves").doClick();
          meanwhile.add(look(project));
          started.getFirst().finish();
        });

    // then
    assertThat(meanwhile).as("nothing taken while it is made").containsExactly("50,waves,texture");
    assertThat(look(project)).as("the look taken").isEqualTo("50,texture");
    assertThat(project.getFiles().relief())
        .as("with the relief made in it")
        .isNotEqualTo(Optional.of(before));
    project.undo();
    assertThat(look(project)).as("one undo takes back the look").isEqualTo("50,waves,texture");
    assertThat(project.getFiles().relief()).as("and the relief").contains(before);
  }

  @DisplayName("A coast relief that ends after an undo changes nothing")
  @Test
  void coastReliefAfterUndoIsDropped() throws Exception {
    // given a relief made here and a step after it
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50,waves,texture"));
    project.setLabels(List.of(Labels.Text.of(new Point(30, 40), "Rome", Labels.Preset.SMALL_NOTE)));
    final List<Background> started = new ArrayList<>();
    final List<MapFiles> undone = new ArrayList<>();

    // when the strength is taken, then the step undone before the relief is made
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenCoastEditor(project, started);
          strength(editor.page()).setValue(70);
          leave(strength(editor.page()));
          project.undo();
          undone.add(project.getFiles());
          started.getFirst().finish();
        });

    // then
    assertThat(project.getFiles()).as("nothing taken").isSameAs(undone.getFirst());
    assertThat(project.canRedo()).as("the step undone can still be redone").isTrue();
    assertThat(look(project)).as("the look as it was").isEqualTo("50,waves,texture");
  }

  @DisplayName("The strength is taken after a pause or when left, not at each change")
  @Test
  void strengthWaitsForPause() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50,waves,texture"));
    final List<Background> started = new ArrayList<>();
    final List<Integer> counted = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenCoastEditor(project, started);
          strength(editor.page()).setValue(60);
          strength(editor.page()).setValue(70);
          counted.add(started.size());
          leave(strength(editor.page()));
          counted.add(started.size());
          started.getFirst().finish();
        });

    // then
    assertThat(counted).as("none at each change, one when left").containsExactly(0, 1);
    assertThat(look(project)).as("the last value").isEqualTo("70,waves,texture");
  }

  @DisplayName("A strength still in its pause is dropped by the commit before an undo")
  @Test
  void commitDropsPendingStrength() throws Exception {
    // given a relief made here and a step after it
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50,waves,texture"));
    project.setLabels(List.of(Labels.Text.of(new Point(30, 40), "Rome", Labels.Preset.SMALL_NOTE)));
    final List<Background> started = new ArrayList<>();
    final List<Object> shown = new ArrayList<>();
    final JRootPane window = new JRootPane();

    // when the strength is changed, then the window commits and undoes
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenCoastEditor(project, started);
          window.getContentPane().add(editor.page());
          strength(editor.page()).setValue(70);
          editor.commit();
          shown.add(
              Toast.shown(window.getLayeredPane())
                  .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                  .orElse(""));
          project.undo();
          leave(strength(editor.page()));
          shown.add(strength(editor.page()).getValue());
        });

    // then
    assertThat(started).as("no relief made of the map as it was").isEmpty();
    assertThat(shown.getFirst())
        .as("the dropped strength is told")
        .asString()
        .contains("Strength not taken");
    assertThat(shown.getLast()).as("the row shows the map's look").isEqualTo(50);
    assertThat(look(project)).as("the look as it was").isEqualTo("50,waves,texture");
  }

  /** Focus leaves the spinner's field, as when the map maker clicks elsewhere. */
  private static void leave(final JSpinner spinner) {
    final JFormattedTextField field = ((JSpinner.DefaultEditor) spinner.getEditor()).getTextField();
    for (final FocusListener listener : field.getFocusListeners()) {
      listener.focusLost(new FocusEvent(field, FocusEvent.FOCUS_LOST));
    }
  }

  @DisplayName("The coast row works only where a relief made here can be made anew, else says why")
  @Test
  void coastRowOnlyWithReliefMadeHere() throws Exception {
    // given maps without a relief, with one made elsewhere, one hidden and one made here
    final MapProject none = givenBlankSheet(Files.createDirectory(folder.resolve("none")));
    final MapProject elsewhere = givenBlankSheet(Files.createDirectory(folder.resolve("else")));
    givenRelief(elsewhere, Optional.empty());
    final MapProject hidden = givenBlankSheet(Files.createDirectory(folder.resolve("hidden")));
    givenRelief(hidden, Optional.of("50,waves"));
    hidden.editFiles(f -> f.withProperty(MapData.PROPERTY_MAP_HASRELIEF, "false"));
    final MapProject made = givenBlankSheet();
    givenRelief(made, Optional.of("50,waves"));
    final List<AbstractButton> waves = new ArrayList<>();
    final List<Background> started = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (final MapProject project : List.of(none, elsewhere, hidden, made)) {
            final AbstractButton box = button(givenCoastEditor(project, started).page(), "Waves");
            box.doClick();
            waves.add(box);
          }
        });

    // then
    assertThat(waves.get(0).getToolTipText()).as("no relief").contains("Create relief");
    assertThat(waves.get(1).getToolTipText()).as("made elsewhere").contains("not made here");
    assertThat(waves.get(2).getToolTipText()).as("hidden").contains("hidden");
    assertThat(waves.subList(0, 3))
        .as("off without a relief made here")
        .noneMatch(Component::isEnabled);
    assertThat(look(none)).as("no look written without its relief").isNull();
    assertThat(started).as("only the relief made here is made anew").hasSize(1);
  }

  /** Work given to the background, finished when the test says. */
  private record Background(
      Callable<BufferedImage> work, Consumer<Optional<BufferedImage>> done) {
    void finish() {
      try {
        done.accept(Optional.of(work.call()));
      } catch (final Exception e) {
        throw new IllegalStateException(e);
      }
    }
  }

  private static DrawEditor givenCoastEditor(
      final MapProject project, final List<Background> started) {
    final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
    editor.makeInBackground = (work, done) -> started.add(new Background(work, done));
    return editor;
  }

  private static JSpinner strength(final Component root) {
    return all(root)
        .filter(JSpinner.class::isInstance)
        .map(JSpinner.class::cast)
        .filter(
            s -> "Coast strength in percent".equals(s.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow();
  }

  private static String look(final MapProject project) {
    return project.getFiles().properties().getProperty(ReliefMaker.Look.KEY);
  }

  @DisplayName("Labels copied from another map: one step, pictures copied, scaled to this map")
  @Test
  void copiesLabelsFromAnotherMap() throws Exception {
    // given another map half as big, and a different castle.png in this map
    final MapProject project = givenBlankSheet();
    project.save();
    final Path ours = project.getFolder().orElseThrow().resolve(Labels.PICTURES);
    Files.createDirectories(ours);
    Files.write(ours.resolve("castle.png"), new byte[] {1, 2, 3});
    final Path other =
        givenOtherMap("text;50;40;Sea name;18;112233;Mare\npicture;100;50;0.5;castle.png\n");
    ImageIO.write(
        new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB),
        "png",
        other.resolve(Labels.PICTURES).resolve("castle.png").toFile());
    final List<Optional<String>> refused = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> refused.add(givenEditor(project, (r, t, d, f) -> {}).copyLabelsFrom(other)));

    // then
    assertThat(refused).as("copied").containsExactly(Optional.empty());
    assertThat(labels(project))
        .as("scaled twice as big")
        .containsExactly(
            new Labels.Text(
                new Point(100, 80), "Mare", Labels.Preset.SEA_NAME, 36, new Color(0x112233)),
            new Labels.Picture(new Point(200, 100), "castle-2.png", 1.0));
    assertThat(ours.resolve("castle.png"))
        .as("the different picture of that name kept")
        .hasBinaryContent(new byte[] {1, 2, 3});
    assertThat(
            Files.mismatch(
                ours.resolve("castle-2.png"), other.resolve(Labels.PICTURES).resolve("castle.png")))
        .as("the other map's picture copied beside it")
        .isEqualTo(-1L);
    project.undo();
    assertThat(labels(project)).as("one step").isEmpty();
  }

  @DisplayName("Labels whose picture is outside the other map's pictures or missing are left out")
  @Test
  void copiesNoPictureFromElsewhere() throws Exception {
    // given pictures named with .., by an absolute path and not there, and one in its folder
    final MapProject project = givenBlankSheet();
    project.save();
    final Path outside = folder.resolve("outside.png");
    ImageIO.write(new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), "png", outside.toFile());
    final Path other =
        givenOtherMap(
            Labels.text(
                List.of(
                    new Labels.Picture(new Point(1, 1), "../escape.png", 1),
                    new Labels.Picture(new Point(2, 2), outside.toAbsolutePath().toString(), 1),
                    new Labels.Picture(new Point(3, 3), "gone.png", 1),
                    new Labels.Picture(new Point(4, 4), "castle.png", 1))));
    ImageIO.write(
        new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB),
        "png",
        other.resolve("draw").resolve("escape.png").toFile());
    ImageIO.write(
        new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB),
        "png",
        other.resolve(Labels.PICTURES).resolve("castle.png").toFile());
    final List<Optional<String>> refused = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> refused.add(givenEditor(project, (r, t, d, f) -> {}).copyLabelsFrom(other)));

    // then
    assertThat(refused).as("the rest copied").containsExactly(Optional.empty());
    assertThat(labels(project))
        .as("only the picture in its folder, scaled twice as big")
        .containsExactly(new Labels.Picture(new Point(8, 8), "castle.png", 2));
    try (Stream<Path> copied =
        Files.list(project.getFolder().orElseThrow().resolve(Labels.PICTURES))) {
      assertThat(copied.map(f -> f.getFileName().toString()))
          .as("no picture from outside copied")
          .containsExactly("castle.png");
    }
  }

  @DisplayName("Labels are not copied from the map's own folder")
  @Test
  void copiesNotFromItself() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    project.setLabels(List.of(Labels.Text.of(new Point(30, 40), "Rome", Labels.Preset.SMALL_NOTE)));
    project.save();
    final MapFiles before = project.getFiles();
    final List<Optional<String>> refused = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            refused.add(
                givenEditor(project, (r, t, d, f) -> {})
                    .copyLabelsFrom(project.getFolder().orElseThrow())));

    // then
    assertThat(refused.getFirst()).as("said why").isPresent();
    assertThat(project.getFiles()).as("no step").isSameAs(before);
  }

  @DisplayName("A picture's name never leads out of draw/pictures")
  @Test
  void picturesStayInTheirFolder() {
    // given
    final Path map = folder.resolve("map");

    // when
    final List<Optional<Path>> found =
        Stream.of("castle.png", "old/castle.png", "../castle.png", map.resolve("x.png").toString())
            .map(name -> Labels.pictureFile(map, name))
            .toList();

    // then
    assertThat(found.get(0)).as("a plain name").isPresent();
    assertThat(found.get(1)).as("a folder inside").isPresent();
    assertThat(found.get(2)).as("out with ..").isEmpty();
    assertThat(found.get(3)).as("an absolute name").isEmpty();
  }

  @DisplayName("Labels from a map without or with an unread labels file: nothing is copied")
  @Test
  void copiesNothingFromMissingOrUnreadLabels() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    project.save();
    final Path missing = Files.createDirectory(folder.resolve("empty"));
    final Path unread =
        givenOtherMap("text;one;2;Sea name;18;112233;Mare\npicture;1;1;1;castle.png\n");
    Files.write(unread.resolve(Labels.PICTURES).resolve("castle.png"), new byte[] {1});
    final MapFiles before = project.getFiles();
    final List<Optional<String>> refused = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (r, t, d, f) -> {});
          refused.add(editor.copyLabelsFrom(missing));
          refused.add(editor.copyLabelsFrom(unread));
        });

    // then
    assertThat(refused).as("each says why").allMatch(Optional::isPresent);
    assertThat(project.getFiles()).as("no step").isSameAs(before);
    assertThat(project.getFolder().orElseThrow().resolve(Labels.PICTURES))
        .as("no picture copied")
        .doesNotExist();
  }

  /** A map folder of 150 x 100 with the labels file's text and an empty pictures folder. */
  private Path givenOtherMap(final String labels) throws Exception {
    final Path other = Files.createDirectory(folder.resolve("other" + System.nanoTime()));
    Files.writeString(other.resolve("map.properties"), "map.width=150\nmap.height=100\n");
    Files.createDirectories(other.resolve(Labels.PICTURES));
    Files.writeString(other.resolve(Labels.FILE), labels);
    return other;
  }

  private static List<Labels.Item> labels(final MapProject project) {
    return project.getFiles().labels().orElse(List.of());
  }

  private static JTextArea textArea(final Component root) {
    if (root instanceof JTextArea area) {
      return area;
    }
    if (root instanceof Container container) {
      for (final Component child : container.getComponents()) {
        try {
          return textArea(child);
        } catch (final IllegalStateException e) {
          // not in this one
        }
      }
    }
    throw new IllegalStateException("no text area");
  }

  private static DrawEditor givenEditor(
      final MapProject project, final DrawEditor.ReliefRemaker remakeRelief) {
    return new DrawEditor(
        project,
        new MapView(project, () -> {}, () -> {}, () -> {}),
        remakeRelief,
        () -> {}, new DefaultButtonModel());
  }

  private static void givenRelief(final MapProject project, final Optional<String> look) {
    final BufferedImage relief = new BufferedImage(300, 200, BufferedImage.TYPE_INT_ARGB);
    project.editFiles(
        files ->
            look.map(l -> files.withProperty(ReliefMaker.Look.KEY, l))
                .orElse(files)
                .withRelief(relief));
  }

  private static DrawEditor givenTerrainBrush(
      final MapProject project, final DrawEditor.ReliefRemaker remakeRelief) {
    final DrawEditor editor =
        new DrawEditor(
            project,
            new MapView(project, () -> {}, () -> {}, () -> {}),
            remakeRelief,
            () -> {}, new DefaultButtonModel());
    editor.chooseTexture(Optional.of("Mountains"));
    return editor;
  }

  private static Stream<String> texts(final Component root) {
    final Stream<String> own =
        root instanceof JLabel label && label.getText() != null
            ? Stream.of(label.getText())
            : Stream.empty();
    return root instanceof Container container
        ? Stream.concat(
            own,
            Arrays.stream(container.getComponents()).flatMap(DrawEditorTest::texts))
        : own;
  }
}
