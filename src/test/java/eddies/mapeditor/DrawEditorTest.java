package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.data.Percentage.withPercentage;

import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLightLaf;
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
import java.awt.event.HierarchyEvent;
import java.awt.event.FocusListener;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.DefaultButtonModel;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JTextField;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.LookAndFeel;
import javax.swing.UIManager;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.doneRegion().orElseThrow());
    return new RedrawChoicesFound(
        drawn, redrawn, RedrawDialog.content(project, drawn, redrawn).choices().get());
  }

  private record RedrawChoicesFound(
      MapFiles from, MapFiles.Redrawn redrawn, MapProject.RedrawChoices choices) {}

  @DisplayName("Make territories grown over a sea reaching the region's edge is refused without room")
  @Test
  void refusesGrownSearchWithoutRoom() throws Exception {
    // given an island on a blank sheet and a region drawn inside it: the island and its sea
    // reach past the region; room for the first part searched, 40 x 40, not for more
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final MapFiles drawn = project.getFiles();
    final Rectangle region = new Rectangle(140, 90, 20, 20);
    final long free = 256_000_000L + 36L * 40 * 40 + 100_000;

    // when
    final Throwable refused =
        catchThrowable(
            () -> drawn.withBordersFrom(drawn.picture().orElseThrow(), region, () -> free));

    // then
    assertThat(refused)
        .as("refused in plain words once the search grows past the region")
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Looking for territories in")
        .hasMessageNotContaining("40 × 40");
    assertThat(drawn.withBordersFrom(drawn.picture().orElseThrow(), region, () -> Long.MAX_VALUE))
        .as("with room the island and its sea are found")
        .satisfies(r -> assertThat(r.added()).isNotEmpty());
  }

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

  @DisplayName("After a resize, sea or land painted over the old island leaves nothing of it")
  @Test
  void paintsOverResizedLand() throws Exception {
    final Map<String, Integer> leftovers = new TreeMap<>();
    for (final double factor : new double[] {0.7, 0.5, 1.3, 2}) {
      for (final Surface surface : Surface.values()) {
        // given an island with its coast, the map resized
        final MapProject project = givenBlankSheet(Files.createTempDirectory(folder, "map"));
        givenIsland(project);
        final MapFiles from = project.getFiles();
        project.takeResized(from, from.resized(factor), factor);

        // when the whole sheet is painted over
        project.paintSurface(
            List.of(new Point(10, 10), new Point(11, 10)), 3000, surface, COAST);
        final int wanted = surface == Surface.SEA ? SEA : LAND;
        final BufferedImage picture = project.getFiles().picture().orElseThrow();
        int left = 0;
        for (int y = 0; y < picture.getHeight(); y++) {
          for (int x = 0; x < picture.getWidth(); x++) {
            left += picture.getRGB(x, y) == wanted ? 0 : 1;
          }
        }
        leftovers.put(factor + " " + surface, left);
      }
    }

    // then
    assertThat(leftovers)
        .as("resized smaller or bigger, no pixel of the old island or its coast is left")
        .allSatisfy((resize, left) -> assertThat(left).as(resize).isZero());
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
          choose(editor, DrawEditor.Paint.SEA, DrawEditor.Tool.BRUSH);
          editor.painted(List.of(new Point(150, 100), new Point(151, 100)));
        });

    // then
    assertThat(isLand(project, 150, 100)).as("sea now").isFalse();
    assertThat(pixel(project, 150, 100)).as("in the sea's color").isEqualTo(SEA);
  }

  @DisplayName(
      "Above the map only the step's own: step 1 Land, Sea and the bucket, steps 2 and 3 the"
          + " eraser, step 4 Terrain and Labels, step 5 nothing")
  @Test
  void stepShowsOnlyItsTools() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});

    // when
    final List<List<String>> seen = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  map,
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          for (final DrawEditor.Step step : DrawEditor.Step.values()) {
            editor.chooseStep(step);
            seen.add(
                all(map)
                    .filter(javax.swing.JToggleButton.class::isInstance)
                    .filter(Component::isVisible)
                    .map(AbstractButton.class::cast)
                    .map(DrawEditorTest::nameOf)
                    .filter(DRAW_TOOLS::contains)
                    .toList());
          }
        });

    // then
    assertThat(seen)
        .as("no Border button: the step is the paint; the bucket only on land and sea, the eraser"
            + " only on borders")
        .containsExactly(
            List.of(
                "Land", "Sea", "Brush", "Bucket", "Line", "Rectangle", "Ellipse", "Polygon",
                "Shape"),
            List.of(
                "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser", "Move borders"),
            List.of(
                "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser", "Move borders"),
            List.of("Terrain", "Labels & pictures"),
            List.of());
  }

  @DisplayName("Step 4 comes back to Terrain or Labels & pictures, whichever was chosen last")
  @Test
  void lookKeepsItsChoice() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final boolean[] labels = new boolean[1];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseStep(DrawEditor.Step.LOOK);
          all(map)
              .filter(AbstractButton.class::isInstance)
              .map(AbstractButton.class::cast)
              .filter(b -> "Labels & pictures".equals(nameOf(b)))
              .findFirst()
              .orElseThrow()
              .doClick();
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
          editor.chooseStep(DrawEditor.Step.LOOK);
          labels[0] =
              all(map)
                  .filter(AbstractButton.class::isInstance)
                  .map(AbstractButton.class::cast)
                  .filter(b -> "Labels & pictures".equals(nameOf(b)))
                  .findFirst()
                  .orElseThrow()
                  .isSelected();
        });

    // then
    assertThat(labels[0]).as("Labels & pictures still chosen").isTrue();
  }

  @DisplayName(
      "Nothing switches silently: a tool keeps its paint and step, one of another step is refused")
  @Test
  void noSilentSwitch() throws Exception {
    // given
    final MapProject project = givenBlankSheet();

    // when
    final List<Object> seen = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.BUCKET);
          editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.BUCKET);
          seen.add(editor.chosenTools());
          seen.add(editor.chosenStep());
          for (final Runnable refused :
              List.<Runnable>of(
                  () -> editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.ERASER),
                  () -> editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH))) {
            try {
              refused.run();
              seen.add("taken");
            } catch (final IllegalArgumentException e) {
              seen.add("refused");
            }
          }
          seen.add(editor.chosenTools());
          editor.chooseStep(DrawEditor.Step.SEA_ZONES);
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
          editor.choosePoints();
          seen.add(editor.chosenStep());
          editor.chooseStep(DrawEditor.Step.LOOK);
          editor.chooseTexture(Optional.of("Forest"));
          editor.startText();
          seen.add(editor.chosenStep());
        });

    // then
    assertThat(seen)
        .as("Land kept with the bucket in step 1; no eraser and no border there; points stay in"
            + " step 3, a text in step 4")
        .containsExactly(
            new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.BUCKET),
            DrawEditor.Step.LAND_AND_SEA,
            "refused",
            "refused",
            new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.BUCKET),
            DrawEditor.Step.SEA_ZONES,
            DrawEditor.Step.LOOK);
  }

  @DisplayName("Each step chooses its paint, tool or mode; step 5 stops the map's edit mode")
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
          editor.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.LINE);
          for (final DrawEditor.Step step :
              List.of(
                  DrawEditor.Step.LAND_AND_SEA,
                  DrawEditor.Step.TERRITORIES,
                  DrawEditor.Step.SEA_ZONES)) {
            editor.chooseStep(step);
            seen.add(editor.chosenTools());
          }
          editor.chooseStep(DrawEditor.Step.LOOK);
          seen.add(editor.chosenMode());
          editor.chooseTexture(Optional.of("Forest"));
          seen.add(map.bannerText().orElse(""));
          editor.chooseStep(DrawEditor.Step.DONE);
          seen.add(map.bannerText().orElse("no banner"));
        });

    // then
    assertThat(seen)
        .as("land with the brush, border with the brush, border with the line, then terrain;"
            + " step 5 has no banner")
        .containsExactly(
            new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.BRUSH),
            new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH),
            new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE),
            DrawEditor.Mode.TERRAIN,
            "Drag to paint Forest.",
            "no banner");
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
          // step 1 is chosen: its badge shows the ✓ once step 2 is chosen
          editor[0].chooseStep(DrawEditor.Step.TERRITORIES);
          seen.add(
              String.valueOf(
                  paints(
                      buttons(editor[0]).filter(DrawEditorTest::isStep).findFirst().orElseThrow(),
                      Theme.getSuccessColor())));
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
        "Step 1: Land and sea, Step 2: Territories, Step 3: Sea zones, Step 4: Look, Step 5: Done";
    assertThat(seen)
        .as("all sea: nothing done; land painted: step 1, its ✓ in the success color; a border"
            + " drawn: step 2 too; both undone: nothing again")
        .containsExactly(
            none,
            none.replace("Land and sea", "Land and sea, done"),
            "true",
            none.replace("Land and sea", "Land and sea, done")
                .replace("2: Territories", "2: Territories, done"),
            none);
  }

  @DisplayName(
      "Step 4 leads to the toolbar above the map: a pointer in its color, the pill says what to"
          + " add first, the panel says Nothing chosen until a label is; steps 1 to 3 name"
          + " where their tools are")
  @Test
  void lookLeadsToTheToolbar() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<Object> seen = new ArrayList<>();
    final List<Color> colors = new ArrayList<>();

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
          final java.util.function.Predicate<String> says =
              start -> texts(editor.page()).anyMatch(t -> t.contains(start));
          for (final DrawEditor.Step step :
              List.of(
                  DrawEditor.Step.LAND_AND_SEA,
                  DrawEditor.Step.TERRITORIES,
                  DrawEditor.Step.SEA_ZONES)) {
            editor.chooseStep(step);
            seen.add(says.test("above the map"));
          }
          // step 4 with Terrain: the pointer, no empty state
          editor.chooseStep(DrawEditor.Step.LOOK);
          all(editor.page())
              .filter(c -> c instanceof JLabel l && l.getText() != null)
              .filter(c -> ((JLabel) c).getText().contains(DrawEditor.TOOLBAR_ABOVE))
              .forEach(c -> colors.add(c.getForeground()));
          seen.add(says.test("↖"));
          seen.add(says.test(DrawEditor.NOTHING_CHOSEN));
          // Labels & pictures, nothing placed
          button(map, "Labels & pictures").doClick();
          seen.add(map.bannerText().orElse(""));
          seen.add(says.test(DrawEditor.NOTHING_CHOSEN));
          // a text placed and chosen: its fields
          editor.startText();
          editor.overlay.clicked(new Point(100, 80));
          seen.add(says.test(DrawEditor.NOTHING_CHOSEN));
          seen.add(says.test("CHOSEN TEXT") || says.test("Chosen text"));
          seen.add(map.bannerText().orElse(""));
        });

    // then
    assertThat(seen)
        .as("steps 1 to 3 say above the map; step 4 points up and left, with Terrain no empty"
            + " state; with Labels & pictures the pill says what to add first and the panel"
            + " Nothing chosen; with a text chosen its fields, and the pill how to choose")
        .containsExactly(
            true,
            true,
            true,
            true,
            false,
            DrawEditor.ADD_FIRST,
            true,
            false,
            true,
            "Click a label, stamp, picture or river to choose it, drag to move it.");
    assertThat(colors)
        .as("the pointer in step 4's color")
        .containsExactly(DrawEditor.Step.LOOK.color());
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
        .as("the chosen step's sentence alone, then its controls: the four ways to countries,"
            + " Enlarge and the sheet; Place points with its Fill, Grid (and Enlarge in step 2);"
            + " adding labels, the relief card and"
            + " copying labels; the checklist with Create relief (no relief yet) and Done; below"
            + " the steps the reference's card with Load")
        .containsExactly(
            List.of("Paint land and sea"),
            List.of(
                "A base map…",
                "Another TripleA map…",
                "A picture to trace…",
                "Nothing: paint land yourself",
                "Enlarge a part…",
                "▸ Sheet: 300 × 200 px",
                "Resize sheet…",
                "Load…"),
            List.of("Draw the borders"),
            List.of(
                "Place points", "Fill land", "Grid", "Enlarge a part…", "Show on map", "Load…"),
            List.of("Divide the sea"),
            List.of("Place points", "Fill sea", "Grid", "Show on map", "Load…"),
            List.of("Terrain paints"),
            List.of(
                "Show relief on the map",
                "Waves along the coasts",
                "Create relief…",
                "▸ Labels from another map",
                "Copy labels from another map…",
                "Load…"),
            List.of("Done makes"),
            List.of("Show on map", "Create relief…", "Done: make territories", "Load…"));
    assertThat(done[0]).as("the window's Done ran once").isEqualTo(1);
    assertThat(enabled)
        .as("off while the window's Done is, eg while it runs")
        .containsExactly(false);
  }

  @DisplayName(
      "Steps 2 and 3 offer points and a grid as two tiles under a heading, each with a line that"
          + " says what it is")
  @Test
  void pointsAndGridAreTwoTiles() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenDraw(project);
    final List<List<String>> tiles = new ArrayList<>();
    final List<Boolean> headed = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (final DrawEditor.Step step :
              List.of(DrawEditor.Step.TERRITORIES, DrawEditor.Step.SEA_ZONES)) {
            editor.chooseStep(step);
            tiles.add(
                buttons(editor)
                    .filter(b -> List.of("Place points", "Grid").contains(nameOf(b)))
                    .map(b -> nameOf(b) + " | " + b.getToolTipText())
                    .toList());
            headed.add(
                all(editor.page())
                    .anyMatch(
                        c ->
                            c instanceof javax.swing.JLabel label
                                && "Quick ways to divide".equals(label.getText())
                                && "Quick ways to divide"
                                    .equals(label.getAccessibleContext().getAccessibleName())));
          }
        });

    // then
    assertThat(tiles)
        .as("the points first, with what comes of them; the grid as the other way")
        .containsExactly(
            List.of(
                "Place points | A territory comes around each point",
                "Grid | Or a regular grid, eg of hexagons"),
            List.of(
                "Place points | A sea zone comes around each point",
                "Grid | Or a regular grid, eg of hexagons"));
    assertThat(headed)
        .as("under their heading in small capitals, to screen readers as written")
        .containsExactly(true, true);
  }

  @DisplayName("Tools show their glyph and their name, which their tool tip starts with")
  @Test
  void paintsAndToolsAreIcons() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final List<AbstractButton> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor =
              new DrawEditor(
                  project,
                  map,
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor.showing();
          all(map)
              .filter(javax.swing.JToggleButton.class::isInstance)
              .map(AbstractButton.class::cast)
              .filter(b -> b.getIcon() instanceof MakerIcon || Theme.mapToolName(b).isPresent())
              .forEach(shown::add);
        });

    // then
    assertThat(shown.stream().map(DrawEditorTest::nameOf))
        .as("every paint and tool, by its name; Border is steps 2 and 3, no button")
        .containsSubsequence(
            "Land", "Sea", "Brush", "Bucket", "Line", "Rectangle", "Ellipse", "Polygon", "Shape",
            "Eraser")
        .doesNotContain("Border");
    assertThat(shown)
        .as("the name in the tool tip")
        .allMatch(b -> b.getToolTipText().startsWith(nameOf(b) + ":"));
    assertThat(shown)
        .as("each by its glyph and its name, so a newcomer need not guess from a glyph; the"
            + " naming tool by a short one")
        .allMatch(
            b ->
                b.getIcon() != null
                    && (nameOf(b).equals(b.getText()) || "Names".equals(b.getText())));
  }

  @DisplayName(
      "A tool stays chosen and has no Stop; a mode to leave, eg Place points, has one, which"
          + " brings the step's tools back")
  @Test
  void onlyModesToLeaveHaveStop() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    assertThat(editor.loadReference(givenReferencePicture())).as("loaded").isEmpty();
    final List<String> withStop = new ArrayList<>();
    final List<String> left = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final java.util.function.Consumer<String> look =
              what -> {
                if (map.bannerButton().isPresent()) {
                  withStop.add(what);
                }
              };
          editor.showing();
          for (final DrawEditor.Tool tool :
              DrawEditor.Step.LAND_AND_SEA.tools().stream().sorted().toList()) {
            editor.choose(DrawEditor.Paint.LAND, tool);
            look.accept("step 1 " + tool);
          }
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          for (final DrawEditor.Tool tool :
              DrawEditor.Step.TERRITORIES.tools().stream().sorted().toList()) {
            editor.choose(DrawEditor.Paint.BORDER, tool);
            look.accept("step 2 " + tool);
          }
          editor.chooseNames();
          look.accept("names");
          editor.chooseJoin();
          look.accept("join");
          editor.choosePoints();
          look.accept("points");
          map.bannerButton().orElseThrow().doClick();
          left.add("points: " + editor.chosenMode());
          editor.startTaking();
          look.accept("take");
          map.bannerButton().orElseThrow().doClick();
          left.add("take: " + editor.chosenMode());
          button(editor.page(), "Move/scale").doClick();
          look.accept("move the reference");
          map.bannerButton().orElseThrow().doClick();
          left.add("move the reference: " + editor.chosenMode());
          editor.chooseStep(DrawEditor.Step.LOOK);
          look.accept("terrain");
          editor.startText();
          look.accept("a text to place");
          map.bannerButton().orElseThrow().doClick();
          look.accept("labels");
          left.add("a text to place: " + editor.chosenMode());
        });

    // then
    assertThat(withStop)
        .as("Stop only where a mode is to be left: no tool of steps 1 and 2, nor naming or Join")
        .containsExactly("points", "take", "move the reference", "a text to place");
    assertThat(left)
        .as("Stop goes back to the step's own: its tools, or its labels")
        .containsExactly(
            "points: PAINT", "take: PAINT", "move the reference: PAINT", "a text to place: LABELS");
  }

  @DisplayName(
      "Move borders and the naming tool have short names in the row, their whole names in tool"
          + " tip and for screen readers")
  @Test
  void longNamesAreShortInTheRow() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<String> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (final DrawEditor.Step step :
              List.of(DrawEditor.Step.TERRITORIES, DrawEditor.Step.SEA_ZONES)) {
            editor.chooseStep(step);
            all(map)
                .filter(javax.swing.JToggleButton.class::isInstance)
                .filter(Component::isVisible)
                .map(AbstractButton.class::cast)
                .filter(b -> List.of("Move", "Names").contains(b.getText()))
                .forEach(
                    b ->
                        seen.add(
                            b.getText()
                                + " | "
                                + nameOf(b)
                                + " | "
                                + b.getToolTipText().startsWith(nameOf(b) + ": ")));
          }
        });

    // then
    assertThat(seen)
        .as("the short name, the whole one, and the tool tip that starts with the whole one")
        .containsExactly(
            "Move | Move borders | true",
            "Names | Name territories | true",
            "Move | Move borders | true",
            "Names | Name sea zones | true");
  }

  @DisplayName(
      "The freehand tool is a Brush where it paints areas and a Pen with a pencil where it draws"
          + " borders")
  @Test
  void brushInStepOnePenInStepsTwoAndThree() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<String> names = new ArrayList<>();
    final List<MakerIcon.Glyph> glyphs = new ArrayList<>();
    final List<String> tips = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (final DrawEditor.Step step :
              List.of(
                  DrawEditor.Step.LAND_AND_SEA,
                  DrawEditor.Step.TERRITORIES,
                  DrawEditor.Step.SEA_ZONES)) {
            editor.chooseStep(step);
            // the step's first tool, the freehand one
            final AbstractButton freehand =
                all(map)
                    .filter(javax.swing.JToggleButton.class::isInstance)
                    .filter(Component::isVisible)
                    .map(AbstractButton.class::cast)
                    .filter(b -> List.of("Brush", "Pen").contains(nameOf(b)))
                    .findFirst()
                    .orElseThrow();
            names.add(nameOf(freehand) + "/" + freehand.getText());
            glyphs.add(((MakerIcon) freehand.getIcon()).glyph());
            tips.add(freehand.getToolTipText());
          }
        });

    // then
    assertThat(names)
        .as("its name, for screen readers and on the button")
        .containsExactly("Brush/Brush", "Pen/Pen", "Pen/Pen");
    assertThat(glyphs)
        .as("a brush, then a pencil")
        .containsExactly(
            MakerIcon.Glyph.BRUSH, MakerIcon.Glyph.PENCIL, MakerIcon.Glyph.PENCIL);
    assertThat(tips)
        .as("the tool tip: the name, then the step's sentence")
        .containsExactly(
            "Brush: Drag to paint land over the sea. The coast draws itself.",
            "Pen: Drag a line across the land, from coast to coast or border to border."
                + " Every closed area becomes a territory.",
            "Pen: Drag a line across the sea, from coast to coast or border to border."
                + " Every closed area becomes a sea zone.");
  }

  @DisplayName(
      "Step 1's tools are filled in the color chosen, land or sea; steps 2 and 3 show outlines")
  @Test
  void toolsAreFilledWhereTheyPaintAreas() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<Optional<Color>> fills = new ArrayList<>();
    final List<Boolean> painted = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
          for (final Runnable chosen :
              List.<Runnable>of(
                  () -> editor.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.BRUSH),
                  () -> editor.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.BRUSH),
                  () -> editor.chooseStep(DrawEditor.Step.TERRITORIES))) {
            chosen.run();
            final AbstractButton rectangle =
                all(map)
                    .filter(javax.swing.JToggleButton.class::isInstance)
                    .map(AbstractButton.class::cast)
                    .filter(b -> "Rectangle".equals(nameOf(b)))
                    .findFirst()
                    .orElseThrow();
            fills.add(((MakerIcon) rectangle.getIcon()).fill());
            painted.add(
                paints(rectangle, MapCanvas.LAND) || paints(rectangle, MapCanvas.SEA));
          }
        });

    // then
    assertThat(fills)
        .as("the rectangle that paints land, the one that paints sea, the one that draws a border")
        .containsExactly(
            Optional.of(MapCanvas.LAND), Optional.of(MapCanvas.SEA), Optional.empty());
    assertThat(painted)
        .as("the color is in the glyph's pixels where it fills, and nowhere in the outline's")
        .containsExactly(true, true, false);
  }

  @DisplayName(
      "In step 4 the add actions stand above the map beside Labels & pictures while it is chosen,"
          + " not in the panel and not with Terrain")
  @Test
  void addActionsStandBesideLabels() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<String> adds =
        List.of("+ Add text", "+ Add picture…", "+ Add stamp ▾", "+ Add river");
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.showing();
          editor.chooseStep(DrawEditor.Step.LOOK);
          seen.add(shown(map, adds));
          button(map, "Labels & pictures").doClick();
          seen.add(shown(map, adds));
          seen.add(shown(editor.page(), adds));
          button(map, "Terrain").doClick();
          seen.add(shown(map, adds));
        });

    // then
    assertThat(seen)
        .as("none with Terrain; all four above the map with Labels & pictures, none in the panel")
        .containsExactly(List.of(), adds, List.of(), List.of());
  }

  // which of the buttons show under the root, by their text
  private static List<String> shown(final Component root, final List<String> texts) {
    return all(root)
        .filter(AbstractButton.class::isInstance)
        .filter(c -> c.isVisible() && c.getParent().isVisible())
        .map(c -> ((AbstractButton) c).getText())
        .filter(texts::contains)
        .toList();
  }

  @DisplayName(
      "Before its tools the step stands as a heading with what it does, and its color is the line"
          + " under the toolbar")
  @Test
  void stepIsTheToolbarsHeading() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<String> headings = new ArrayList<>();
    final List<Color> colors = new ArrayList<>();
    final List<Boolean> badges = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.showing();
          for (final DrawEditor.Step step : DrawEditor.Step.values()) {
            editor.chooseStep(step);
            final List<javax.swing.JLabel> labels =
                all(map)
                    .filter(javax.swing.JLabel.class::isInstance)
                    .filter(Component::isVisible)
                    .map(javax.swing.JLabel.class::cast)
                    .toList();
            final int title =
                IntStream.range(0, labels.size())
                    .filter(i -> step.title().equals(labels.get(i).getText()))
                    .findFirst()
                    .orElseThrow();
            headings.add(labels.get(title).getText() + " · " + labels.get(title + 1).getText());
            badges.add(
                labels.get(title - 1).getIcon()
                    instanceof DrawEditor.StepBadge badge
                    && badge.number() == step.ordinal() + 1
                    && badge.color().equals(step.color()));
            colors.add(map.stepColor());
          }
        });

    // then
    assertThat(headings)
        .as("each step's title, then what it does")
        .containsExactly(
            "Land and sea · paint areas",
            "Territories · draw borders",
            "Sea zones · divide the sea",
            "Look · terrain and labels",
            "Done · make the territories");
    assertThat(badges)
        .as("before it the step's number badge on the step's color, as in the panel")
        .containsOnly(true);
    assertThat(colors)
        .as("the line under the toolbar in each step's own color: another step, another mode")
        .containsExactly(
            Stream.of(DrawEditor.Step.values()).map(DrawEditor.Step::color).toArray(Color[]::new))
        .doesNotHaveDuplicates();
  }

  @DisplayName("A step's color reads where it is used, light and dark")
  @Test
  void stepColorsRead() throws Exception {
    final LookAndFeel before = UIManager.getLookAndFeel();
    try {
      for (final LookAndFeel look : List.of(new FlatLightLaf(), new FlatDarkLaf())) {
        // given
        Theme.install();
        UIManager.setLookAndFeel(look);

        for (final DrawEditor.Step step : DrawEditor.Step.values()) {
          // when
          final Color color = step.color();

          // then
          assertThat(Theme.contrast(Theme.textOn(color), color))
              .as("%s: the number on %s's badge and the pill's words, 4.5:1", look.getName(), step)
              .isGreaterThanOrEqualTo(4.5);
          assertThat(Theme.contrast(color, Theme.getCardColor()))
              .as("%s: the chosen tool's name in %s's color on the toolbar", look.getName(), step)
              .isGreaterThanOrEqualTo(4.5);
          assertThat(Theme.contrast(UIManager.getColor("Label.foreground"), step.tone()))
              .as("%s: %s's title on its row in the panel", look.getName(), step)
              .isGreaterThanOrEqualTo(4.5);
        }
      }
    } finally {
      Theme.uninstall();
      UIManager.setLookAndFeel(before);
    }
  }

  /** The steps' titles in plain words, as screen readers have them, joined. */
  // whether the button's icon paints a pixel of that color, eg a step's badge its ✓ in success
  private static boolean paints(final AbstractButton button, final Color color) {
    final javax.swing.Icon icon = button.getIcon();
    final BufferedImage image =
        new BufferedImage(icon.getIconWidth(), icon.getIconHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = image.createGraphics();
    icon.paintIcon(button, g, 0, 0);
    g.dispose();
    return IntStream.range(0, image.getWidth() * image.getHeight())
        .anyMatch(
            i -> (image.getRGB(i % image.getWidth(), i / image.getWidth()) & 0xFFFFFF)
                == (color.getRGB() & 0xFFFFFF));
  }

  private static String stepTitles(final DrawEditor editor) {
    return String.join(
        ", ", buttons(editor).filter(DrawEditorTest::isStep).map(DrawEditorTest::nameOf).toList());
  }

  /** The page's buttons other than the steps' and the "?" bubbles, which every step has. */
  private static List<String> controls(final DrawEditor editor) {
    return buttons(editor)
        .filter(b -> !isStep(b))
        .map(DrawEditorTest::named)
        .filter(t -> t != null && !t.equals("?") && !t.isEmpty())
        .toList();
  }

  // a button's words: its accessible name when its text is HTML, eg a tile's title and line
  private static String named(final AbstractButton button) {
    return String.valueOf(button.getText()).startsWith("<html>")
        ? button.getAccessibleContext().getAccessibleName()
        : button.getText();
  }

  /** Which of the steps' sentences show, by their first words. */
  private static List<String> sentences(final DrawEditor editor) {
    return Stream.of(
            "Paint land and sea", "Draw the borders", "Divide the sea", "Terrain paints",
            "Done makes")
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
    return nameOf(button).matches("Step \\d: .*");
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
    final List<String> badges = new ArrayList<>();
    final List<Double> contrasts = new ArrayList<>();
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
          final Runnable look =
              () -> {
                seen.add(map.bannerText().orElse(""));
                final javax.swing.JLabel badge = map.bannerBadge().orElseThrow();
                badges.add(badge.getText());
                contrasts.add(Theme.contrast(badge.getForeground(), badge.getBackground()));
              };
          for (final DrawEditor.Choice choice :
              List.of(
                  new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.BRUSH),
                  new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.LINE),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.ELLIPSE),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.SHAPE),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER),
                  new DrawEditor.Choice(DrawEditor.Paint.BORDER, DrawEditor.Tool.MOVE),
                  new DrawEditor.Choice(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE),
                  new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.POLYGON),
                  new DrawEditor.Choice(DrawEditor.Paint.SEA, DrawEditor.Tool.BUCKET))) {
            choose(editor, choice.paint(), choice.tool());
            look.run();
          }
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.chooseNames();
          look.run();
          editor.chooseStep(DrawEditor.Step.SEA_ZONES);
          look.run();
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
          look.run();
          editor.chooseNames();
          look.run();
        });

    // then
    assertThat(seen)
        .as("a whole sentence: what to do and what comes of it")
        .containsExactly(
            "Drag to paint land over the sea. The coast draws itself.",
            "Click points: the line through them becomes sea, as wide as Size. Double-click to"
                + " end.",
            "Drag a line across the land, from coast to coast or border to border. Every closed"
                + " area becomes a territory.",
            "Drag an ellipse: its outline becomes a border.",
            "Click to stamp a circle: its outline becomes a border.",
            "Drag over a border to erase it, or click it to erase it whole: the two territories"
                + " become one.",
            "Drag a border or a corner to move it. The borders within Size around it move along.",
            "Drag a rectangle: its area becomes land.",
            "Click the corners or drag around an area: what is inside becomes sea. Double-click to"
                + " close.",
            "Click inside an area to fill it with sea, up to its lines and coast.",
            "Click in a territory to name it. Enter goes on to the next, Esc closes.",
            "Click points for a line across the sea, double-click to end. Every closed area"
                + " becomes a sea zone.",
            "Drag over a border to erase it, or click it to erase it whole: the two sea zones"
                + " become one.",
            "Click in a sea zone to name it. Enter goes on to the next, Esc closes.");
    assertThat(badges)
        .as("the badge says what happens, not that the picture is edited")
        .containsExactly(
            "Paints land",
            "Paints sea",
            "Draws borders",
            "Draws borders",
            "Draws borders",
            "Erases borders",
            "Moves borders",
            "Paints land",
            "Paints sea",
            "Paints sea",
            "Names territories",
            "Draws borders",
            "Erases borders",
            "Names sea zones");
    assertThat(contrasts)
        .as("each badge's words read on its color, at least 4.5:1")
        .allMatch(contrast -> contrast >= 4.5);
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
          choose(editor, DrawEditor.Paint.LAND, DrawEditor.Tool.SHAPE);
          hexagon.add(editor.shapeAt(new Point(80, 100)));
          editor.stamped(hexagon.getFirst());
          choose(editor, DrawEditor.Paint.LAND, DrawEditor.Tool.POLYGON);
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
          choose(editor, DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE);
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
          choose(editor, paint, DrawEditor.Tool.BUCKET);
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
          choose(editor, paint, tool);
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

  /**
   * A sheet of sea with a square of land in two halves and a line that parts the sea east of it:
   * a land border down x 200, the coast around 100 to 300, a sea border down x 450.
   */
  private MapProject givenLandAndSeaWithBorders() throws Exception {
    final MapProject project = givenSheetOf(new Dimension(600, 400));
    final MapPicture.LineStyle lines = new MapPicture.LineStyle(2, Color.BLACK);
    project.paintArea(new Rectangle(100, 100, 200, 200), MapPicture.Surface.LAND, lines);
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(200, 98), new Point(200, 302)), 2, Color.BLACK));
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(450, -2), new Point(450, 402)), 2, Color.BLACK));
    return project;
  }

  // the territories and sea zones Done would make of the map as it is
  private static List<Integer> landAndSea(final MapProject project) {
    final DrawAreas found = DrawAreas.of(project, project.getFiles(), Optional.empty());
    return List.of(
        (int) found.count(MapPicture.Surface.LAND), (int) found.count(MapPicture.Surface.SEA));
  }

  private static boolean lineAt(final MapProject project, final int x, final int y) {
    return MapPicture.isBorderAt(project.getFiles().picture().orElseThrow(), new Point(x, y));
  }

  @DisplayName(
      "Draw's eraser works on the step's side: in step 3 a drag across a land border, the coast"
          + " and a sea border takes only the sea border, so two sea zones are one and no sea"
          + " joins land; in step 2 only the land border; a click on a line of the other kind"
          + " says where it is changed")
  @Test
  void eraserKeepsToItsSide() throws Exception {
    final MapProject project = givenLandAndSeaWithBorders();
    final MapFiles drawn = project.getFiles();
    assertThat(List.of(lineAt(project, 200, 200), lineAt(project, 299, 200), lineAt(project, 450, 200)))
        .as("given the land border, the coast and the sea border at y 200")
        .containsExactly(true, true, true);
    for (final DrawEditor.Step step :
        List.of(DrawEditor.Step.SEA_ZONES, DrawEditor.Step.TERRITORIES)) {
      // given the map as drawn
      while (project.getFiles() != drawn) {
        project.undo();
      }
      final List<Integer> before = landAndSea(project);
      final List<String> told = new ArrayList<>();

      // when: one drag at y 200 across all three lines, then clicks on the lines left
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
            // a root pane, so toasts have where to show; no window, so it runs without a screen
            final javax.swing.JRootPane frame = new javax.swing.JRootPane();
            frame.getContentPane().add(editor.page());
            editor.chooseStep(step);
            editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
            editor.erased(List.of(new Point(150, 200), new Point(500, 200)));
            // on the coast, then on the line of the other side
            for (final Point click :
                List.of(
                    new Point(299, 150),
                    step == DrawEditor.Step.SEA_ZONES
                        ? new Point(200, 150)
                        : new Point(450, 100))) {
              editor.erased(List.of(click));
              told.add(frame.getAccessibleContext().getAccessibleDescription());
            }
          });

      // then
      final boolean sea = step == DrawEditor.Step.SEA_ZONES;
      assertThat(before).as("two territories and two sea zones at first").containsExactly(2, 2);
      assertThat(
              List.of(
                  lineAt(project, 200, 200), lineAt(project, 299, 200), lineAt(project, 450, 200)))
          .as(step + ": under the drag the land border, the coast, the sea border")
          .containsExactly(sea, true, !sea);
      assertThat(landAndSea(project))
          .as(step + ": by the areas Done would make, only this step's two became one")
          .containsExactly(sea ? 2 : 1, sea ? 1 : 2);
      assertThat(told)
          .as(step + ": a click on the coast, then on the line of the " + (sea ? "land" : "sea"))
          .containsExactly(
              "! That is part of the coast: change it in step 1, Land and sea.",
              sea
                  ? "! That is a land border: erase it in step 2."
                  : "! That is a sea zone border: erase it in step 3.");
    }
  }

  /** The line pixels of a rectangle's part of the picture, by their place. */
  private static java.util.Set<Point> linesIn(final MapProject project, final Rectangle part) {
    final java.util.Set<Point> lines = new java.util.HashSet<>();
    for (int y = part.y; y < part.y + part.height; y++) {
      for (int x = part.x; x < part.x + part.width; x++) {
        if (lineAt(project, x, y)) {
          lines.add(new Point(x, y));
        }
      }
    }
    return lines;
  }

  static Stream<org.junit.jupiter.params.provider.Arguments> shapesCoastsAndLines() {
    final List<org.junit.jupiter.params.provider.Arguments> cases = new ArrayList<>();
    for (final String shape : List.of("rectangle", "ellipse", "L with a bay")) {
      for (final int coast : List.of(1, 2, 3, 4, 6)) {
        for (final int width : List.of(1, 2, 3, 5)) {
          cases.add(org.junit.jupiter.params.provider.Arguments.of(shape, coast, width));
        }
      }
    }
    return cases.stream();
  }

  private static java.awt.Shape landOf(final String shape) {
    if (shape.equals("rectangle")) {
      return new Rectangle(120, 80, 360, 240);
    }
    if (shape.equals("ellipse")) {
      return new java.awt.geom.Ellipse2D.Double(120, 80, 360, 240);
    }
    // an L: its bay has an inner corner at 300, 200
    final java.awt.Polygon l = new java.awt.Polygon();
    for (final int[] p :
        new int[][] {{120, 80}, {480, 80}, {480, 200}, {300, 200}, {300, 320}, {120, 320}}) {
      l.addPoint(p[0], p[1]);
    }
    return l;
  }

  private static java.util.Set<Point> allLines(final MapProject project) {
    return linesIn(project, new Rectangle(600, 400));
  }

  // the pixels that are no line any more, and of those left how far the farthest is from a
  // pixel of the coast
  private static double farthestFromCoast(
      final java.util.Set<Point> left, final java.util.Set<Point> coast) {
    double farthest = 0;
    for (final Point each : left) {
      double nearest = Double.MAX_VALUE;
      for (final Point shore : coast) {
        nearest = Math.min(nearest, each.distance(shore));
      }
      farthest = Math.max(farthest, nearest);
    }
    return farthest;
  }

  @DisplayName(
      "Draw's eraser, run over the whole map, takes the lines of its step's side and nothing"
          + " else, whatever the coast's width and direction: no pixel of a coast goes, the"
          + " other side's lines and areas stay, its own lines go but for small wedges where"
          + " they meet the coast; an islet's coast stays, a loose line at sea goes")
  @org.junit.jupiter.params.ParameterizedTest(name = "{0}, coast {1} px, lines {2} px")
  @org.junit.jupiter.params.provider.MethodSource("shapesCoastsAndLines")
  void eraserTakesItsSidesLinesOnly(final String shape, final int coast, final int width)
      throws Exception {
    // given land of the shape and an islet, their coast of the width; a coast wider than Draw
    // paints is a line of that width along the shore, as a picture from another map has it
    final MapProject project = givenSheetOf(new Dimension(600, 400));
    final MapPicture.LineStyle ring = new MapPicture.LineStyle(Math.min(coast, 4), Color.BLACK);
    final MapPicture.LineStyle lines = new MapPicture.LineStyle(width, Color.BLACK);
    project.paintArea(landOf(shape), MapPicture.Surface.LAND, ring);
    project.paintArea(
        new java.awt.geom.Ellipse2D.Double(556, 20, 18, 18), MapPicture.Surface.LAND, ring);
    if (coast > 4) {
      final List<Point> shore = new ArrayList<>();
      final double[] at = new double[6];
      for (final java.awt.geom.PathIterator path = landOf(shape).getPathIterator(null, 0.5);
          !path.isDone();
          path.next()) {
        if (path.currentSegment(at) != java.awt.geom.PathIterator.SEG_CLOSE) {
          shore.add(new Point((int) Math.round(at[0]), (int) Math.round(at[1])));
        }
      }
      shore.add(shore.getFirst());
      project.drawBorder(new MapProject.BorderLine(shore, coast, Color.BLACK));
    }
    final java.util.Set<Point> coastPixels = allLines(project);
    // a hexagon grid on the land, a square grid at sea, and a loose line in a sea zone
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.HEX_ROWS,
            70,
            Optional.of(MapPicture.Surface.LAND)),
        lines);
    final java.util.Set<Point> landLines = allLines(project);
    landLines.removeAll(coastPixels);
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.SQUARES,
            90,
            Optional.of(MapPicture.Surface.SEA)),
        lines);
    final java.util.Set<Point> seaLines = allLines(project);
    seaLines.removeAll(coastPixels);
    seaLines.removeAll(landLines);
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(20, 40), new Point(50, 40)), width, Color.BLACK));
    final java.util.Set<Point> loose = allLines(project);
    loose.removeAll(coastPixels);
    loose.removeAll(landLines);
    loose.removeAll(seaLines);
    final List<Integer> before = landAndSea(project);
    final MapFiles drawn = project.getFiles();
    // the eraser's band, 40 px wide, row by row over the whole map
    final List<Point> everywhere = new ArrayList<>();
    for (int y = 10; y <= 400; y += 30) {
      everywhere.add(new Point(y / 30 % 2 == 0 ? 0 : 600, y));
      everywhere.add(new Point(y / 30 % 2 == 0 ? 600 : 0, y));
    }

    // when step 2's eraser runs over all of it, and from the same map step 3's
    project.eraseBorders(everywhere, 40, Optional.of(MapPicture.Surface.LAND));
    final java.util.Set<Point> afterLand = allLines(project);
    final List<Integer> areasAfterLand = landAndSea(project);
    while (project.getFiles() != drawn) {
      project.undo();
    }
    project.eraseBorders(everywhere, 40, Optional.of(MapPicture.Surface.SEA));
    final java.util.Set<Point> afterSea = allLines(project);
    final List<Integer> areasAfterSea = landAndSea(project);

    // then
    final java.util.Set<Point> landLeft = new java.util.HashSet<>(landLines);
    landLeft.retainAll(afterLand);
    final java.util.Set<Point> seaLeft = new java.util.HashSet<>(seaLines);
    seaLeft.retainAll(afterSea);
    assertThat(afterLand).as("step 2: no pixel of a coast went").containsAll(coastPixels);
    assertThat(afterLand).as("step 2: the sea's lines all stay").containsAll(seaLines).containsAll(loose);
    assertThat(areasAfterLand.get(1)).as("step 2: the sea zones as before").isEqualTo(before.get(1));
    assertThat(areasAfterLand.get(0))
        .as("step 2: the land is one territory and the islet; at most one cell more, which a"
            + " wide line at a flat angle to the coast still cuts off with its wedge")
        .isBetween(2, 3);
    assertThat(farthestFromCoast(landLeft, coastPixels))
        .as("step 2: what is left of the land's lines are wedges at the coast, the pixels"
            + " nearer to the sea than to the second land: longer the flatter the line meets"
            + " the coast, measured at most three lines deep")
        .isLessThanOrEqualTo(3 * width + 1);
    assertThat(landLeft.size())
        .as("step 2: and few of the land's lines' pixels")
        .isLessThan(landLines.size() / 10);
    assertThat(afterSea).as("step 3: no pixel of a coast went, the islet's too").containsAll(coastPixels);
    assertThat(afterSea).as("step 3: the land's lines all stay").containsAll(landLines);
    assertThat(areasAfterSea)
        .as("step 3: the territories as before, the sea one zone")
        .containsExactly(before.get(0), 1);
    assertThat(farthestFromCoast(seaLeft, coastPixels))
        .as("step 3: what is left of the sea's lines are wedges at the coast")
        .isLessThanOrEqualTo(3 * width + 1);
    assertThat(seaLeft.size())
        .as("step 3: and few of the sea's lines' pixels")
        .isLessThan(seaLines.size() / 10);
    assertThat(afterSea).as("step 3: the loose line in a sea zone went").doesNotContainAnyElementsOf(loose);
  }

  @DisplayName(
      "A land border along the coast, a few pixels inland, is no coast: the eraser takes it"
          + " whole and the coast stays")
  @Test
  void borderAlongTheCoastGoesWhole() throws Exception {
    // given land from 100 to 300 and a border down x 108, 8 px in from its west coast
    final MapProject project = givenSheetOf(new Dimension(600, 400));
    project.paintArea(
        new Rectangle(100, 100, 200, 200),
        MapPicture.Surface.LAND,
        new MapPicture.LineStyle(2, Color.BLACK));
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(108, 98), new Point(108, 302)), 2, Color.BLACK));
    final java.util.Set<Point> coastBefore = linesIn(project, new Rectangle(98, 120, 5, 160));

    // when the eraser is dragged down it
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
          editor.erased(List.of(new Point(108, 110), new Point(108, 290)));
        });

    // then
    assertThat(linesIn(project, new Rectangle(106, 120, 6, 160)))
        .as("nothing of the border is left")
        .isEmpty();
    assertThat(linesIn(project, new Rectangle(98, 120, 5, 160)))
        .as("the coast beside it is as it was")
        .isEqualTo(coastBefore);
  }

  @DisplayName(
      "What the eraser's band marks while it is dragged is exactly what the eraser then takes")
  @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
  @org.junit.jupiter.params.provider.EnumSource(
      value = MapPicture.Surface.class,
      names = {"LAND", "SEA"})
  void markIsWhatTheEraserTakes(final MapPicture.Surface side) throws Exception {
    // given a coast of 3 px, a land border and a sea border, both 1 px
    final MapProject project = givenSheetOf(new Dimension(600, 400));
    project.paintArea(
        new Rectangle(100, 100, 200, 200),
        MapPicture.Surface.LAND,
        new MapPicture.LineStyle(3, Color.BLACK));
    project.drawBorders(
        List.of(
            new MapProject.BorderLine(
                List.of(new Point(200, 98), new Point(200, 302)), 1, Color.BLACK),
            new MapProject.BorderLine(
                List.of(new Point(450, -2), new Point(450, 402)), 1, Color.BLACK)));
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final List<Point> band =
        List.of(new Point(150, 150), new Point(500, 150), new Point(200, 90), new Point(200, 320));
    final List<java.util.Set<Point>> seen = new ArrayList<>();

    // when the band is dragged, then the same band erased
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(project);
          canvas.zoomBy(1 / canvas.getZoom());
          canvas.setSize(600, 400);
          canvas.hidePicture();
          canvas.eraseLine(stroke -> {}, 6, 1, border -> {});
          canvas.eraseOnly(() -> Optional.of(side));
          for (int i = 0; i < band.size(); i++) {
            canvas.dispatchEvent(
                new java.awt.event.MouseEvent(
                    canvas,
                    i == 0
                        ? java.awt.event.MouseEvent.MOUSE_PRESSED
                        : java.awt.event.MouseEvent.MOUSE_DRAGGED,
                    System.currentTimeMillis(),
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                    band.get(i).x,
                    band.get(i).y,
                    1,
                    false,
                    java.awt.event.MouseEvent.BUTTON1));
            // painted after every move, as on screen
            painted(canvas);
          }
          seen.add(new java.util.HashSet<>(canvas.marked()));
        });
    project.eraseBorders(band, 6, Optional.of(side));
    final BufferedImage after = project.getFiles().picture().orElseThrow();
    final java.util.Set<Point> erased = new java.util.HashSet<>();
    for (int y = 0; y < 400; y++) {
      for (int x = 0; x < 600; x++) {
        if (before.getRGB(x, y) != after.getRGB(x, y)) {
          erased.add(new Point(x, y));
        }
      }
    }

    // then
    assertThat(erased).as("something goes").isNotEmpty();
    assertThat(seen.getFirst()).as("marked is erased, pixel for pixel").isEqualTo(erased);
  }

  @DisplayName(
      "The sea counts as divided, for step 3's ✓ as for the tutorial, only where one body of"
          + " water holds two zones of a hundredth of the sheet each: on a base map of Europe"
          + " not untouched, though it has the Black Sea, nor with a small corner cut off; a sea"
          + " zone cut off the ocean divides it, and so does a grid of zones")
  @Test
  void seaIsDividedInOneBody() throws Exception {
    // given Europe's land as A base map draws it, on 1600 x 1000
    final Dimension sheet = new Dimension(1600, 1000);
    final MapProject project = givenSheetOf(sheet);
    final MapPicture.LineStyle lines = new MapPicture.LineStyle(2, Color.BLACK);
    final GeoData.Extent europe = new GeoData.Extent(-25, 45, 34, 72);
    project.paintArea(
        GeoData.drawing(
                GeoData.in(GeoData.builtIn(), europe),
                GeoData.Fit.of(europe, GeoData.Projection.MERCATOR, sheet))
            .landShape(),
        MapPicture.Surface.LAND,
        lines);
    final MapFiles drawn = project.getFiles();
    final List<Object> seen = new ArrayList<>();

    // when nothing is drawn at sea; a corner of some hundred px is cut off; a sea zone of
    // about 45,000 px is cut off the Atlantic in the south-west; a grid of sea zones is drawn
    final DrawAreas untouched = DrawAreas.of(project, drawn, Optional.empty());
    seen.add(untouched.count(MapPicture.Surface.SEA) >= 2);
    seen.add(untouched.dividesSea());
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(-2, 970), new Point(32, 1002)), 2, Color.BLACK));
    seen.add(DrawAreas.of(project, project.getFiles(), Optional.empty()).dividesSea());
    project.undo();
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(-2, 700), new Point(300, 1002)), 2, Color.BLACK));
    final DrawAreas cut = DrawAreas.of(project, project.getFiles(), Optional.empty());
    seen.add(cut.at(new Point(40, 960)).map(a -> cut.pixels(a) > 30_000).orElse(false));
    seen.add(cut.dividesSea());
    project.undo();
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.SQUARES,
            250,
            Optional.of(MapPicture.Surface.SEA)),
        lines);
    seen.add(DrawAreas.of(project, project.getFiles(), Optional.empty()).dividesSea());

    // then
    assertThat(seen)
        .as("several waters, eg the Black Sea, and not divided; nor with the corner; with a sea"
            + " zone of more than 30,000 px cut off: divided; with a grid: divided")
        .containsExactly(true, false, false, true, true, true);
  }

  @DisplayName(
      "The eraser's band in Draw shows only what will go: in step 3 the sea border under it is"
          + " marked, the coast, the land border and the plain sea under it look as before")
  @Test
  void eraserBandShowsWhatGoes() throws Exception {
    // given
    final MapProject project = givenLandAndSeaWithBorders();
    final List<Boolean> changed = new ArrayList<>();
    final List<Integer> marked = new ArrayList<>();

    // when the eraser is dragged at y 200 across the land border, the coast and the sea border
    SwingUtilities.invokeAndWait(
        () -> {
          // the eraser armed as Draw's step 3 arms it, on a map of its own size
          final MapCanvas canvas = new MapCanvas(project);
          canvas.zoomBy(1 / canvas.getZoom());
          canvas.setSize(600, 400);
          // the picture's tiles would be read in the background, past the end of the test
          canvas.hidePicture();
          canvas.eraseLine(stroke -> {}, 6, 2, border -> {});
          canvas.eraseOnly(() -> Optional.of(MapPicture.Surface.SEA));
          final BufferedImage before = painted(canvas);
          for (final int[] event :
              new int[][] {
                {java.awt.event.MouseEvent.MOUSE_PRESSED, 150}, {java.awt.event.MouseEvent.MOUSE_DRAGGED, 500}
              }) {
            canvas.dispatchEvent(
                new java.awt.event.MouseEvent(
                    canvas,
                    event[0],
                    System.currentTimeMillis(),
                    java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
                    event[1],
                    200,
                    1,
                    false,
                    java.awt.event.MouseEvent.BUTTON1));
          }
          final BufferedImage during = painted(canvas);
          // on the land border, on the coast, in the plain sea between, on the sea border
          for (final int x : List.of(200, 299, 380, 450)) {
            changed.add(during.getRGB(x, 200) != before.getRGB(x, 200));
          }
          marked.add(during.getRGB(450, 200) & 0xFFFFFF);
        });

    // then
    assertThat(changed)
        .as("under the band only the sea border shows as going")
        .containsExactly(false, false, false, true);
    assertThat(marked).as("in the mark's color").containsExactly(MapCanvas.MARKED.getRGB() & 0xFFFFFF);
  }

  private static BufferedImage painted(final MapCanvas canvas) {
    final BufferedImage image =
        new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    canvas.paint(g);
    g.dispose();
    return image;
  }

  @DisplayName(
      "A line drawn in step 3 ends at the coast and does not run on over land; one drawn in step"
          + " 2 stays on the land; wholly over the other side nothing is drawn")
  @Test
  void linesKeepToTheirSide() throws Exception {
    // given
    final MapProject project = givenLandAndSeaWithBorders();
    final MapFiles untouched = project.getFiles();
    final List<List<Boolean>> lines = new ArrayList<>();
    final List<List<Integer>> areas = new ArrayList<>();
    final List<MapFiles> overSea = new ArrayList<>();

    // when: a line at y 250 from the map's west edge to the sea border, across the land
    final List<Point> across = List.of(new Point(0, 250), new Point(450, 250));
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          for (final DrawEditor.Step step :
              List.of(DrawEditor.Step.SEA_ZONES, DrawEditor.Step.TERRITORIES)) {
            editor.chooseStep(step);
            editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE);
            editor.drawn(across);
            lines.add(
                List.of(
                    lineAt(project, 50, 250), lineAt(project, 150, 250), lineAt(project, 380, 250)));
            areas.add(landAndSea(project));
            project.undo();
          }
          // in step 2 a line over the sea alone, from the east edge to the sea border
          editor.drawn(List.of(new Point(599, 250), new Point(450, 250)));
          overSea.add(project.getFiles());
        });

    // then
    assertThat(lines.get(0))
        .as("step 3: drawn over the sea west and east of the land, not over the land")
        .containsExactly(true, false, true);
    assertThat(areas.get(0))
        .as("step 3: the land's two as before, the west sea cut in two")
        .containsExactly(2, 3);
    assertThat(lines.get(1)).as("step 2: drawn over the land only").containsExactly(false, true, false);
    assertThat(areas.get(1))
        .as("step 2: both lands cut in two, the sea as before")
        .containsExactly(4, 2);
    assertThat(overSea).as("step 2, over the sea alone: no step").containsExactly(untouched);
  }

  @DisplayName(
      "Draw shows the relief by one rule, said in the Relief card: steps 1 to 3 and step 4's"
          + " tools show the picture, step 5 the relief, and so does the card's tick Show relief"
          + " on the map, which a relief just made sets and a tool chosen clears")
  @Test
  void reliefShowsByTheTick() throws Exception {
    // given a map with a relief made here
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50"));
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
          editor.showing();
          seen.add(map.hidesRelief());
          editor.chooseStep(DrawEditor.Step.LOOK);
          seen.add(map.hidesRelief());
          final javax.swing.JCheckBox tick =
              all(editor.page())
                  .filter(javax.swing.JCheckBox.class::isInstance)
                  .map(javax.swing.JCheckBox.class::cast)
                  .filter(box -> "Show relief on the map".equals(box.getText()))
                  .findFirst()
                  .orElseThrow();
          seen.add(tick.isEnabled() && !tick.isSelected());
          seen.add(texts(editor.page()).anyMatch(t -> t.contains(DrawEditor.RELIEF_RULE)));
          tick.doClick();
          seen.add(map.hidesRelief());
          seen.add(map.bannerText().orElse(""));
          // a tool of step 4 works on the picture again
          button(map, "Labels & pictures").doClick();
          seen.add(map.hidesRelief());
          seen.add(tick.isSelected());
          // a relief made anew, eg in another look: shown at once
          givenRelief(project, Optional.of("70"));
          seen.add(map.hidesRelief());
          seen.add(tick.isSelected());
          editor.chooseStep(DrawEditor.Step.DONE);
          seen.add(map.hidesRelief());
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          seen.add(map.hidesRelief());
        });

    // then
    assertThat(seen)
        .as("step 1 the picture; step 4 with Terrain the picture, the tick there and off, the"
            + " rule said; ticked: the relief, the pill says so; Labels & pictures: the picture,"
            + " unticked; a new relief: shown, ticked; step 5 the relief; step 2 the picture")
        .containsExactly(
            true,
            true,
            true,
            true,
            false,
            DrawEditor.RELIEF_VIEW,
            true,
            false,
            false,
            true,
            false,
            true);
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
            choose(editor, DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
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
          choose(editor, paint, tool);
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
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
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

  @DisplayName(
      "Fill sea proposes points only on the sea, about area / size² of them, not by others, more"
          + " with a smaller Cell size; the map has none of them until Apply")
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
          editor.chooseCellSize(60);
          editor.proposeFill(Surface.SEA);
        });
    final int wide = editor.proposedPoints().size();
    SwingUtilities.invokeAndWait(() -> editor.chooseCellSize(30));

    // then
    final List<Point> added = editor.proposedPoints();
    assertThat(added).as("only on the sea").noneMatch(p -> isLand(project, p.x, p.y));
    assertThat(added).as("not by the point there").allMatch(p -> p.distance(there) >= 15);
    // 300 x 200 less the island's 60 x 40, in cells of 30 x 30
    assertThat((double) added.size()).as("about area / size²").isCloseTo(64, withPercentage(25));
    assertThat(wide).as("fewer with cells twice as wide").isLessThan(added.size() / 2);
    assertThat(editor.points()).as("the map's points are its own").containsExactly(there);
    assertThat(project.getFiles()).as("no step: nothing set, nothing drawn").isSameAs(before);
  }

  @DisplayName("Fill land proposes points only on the land")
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
          editor.proposeFill(Surface.LAND);
        });

    // then
    assertThat(editor.proposedPoints())
        .as("some")
        .isNotEmpty()
        .allMatch(p -> isLand(project, p.x, p.y));
  }

  @DisplayName("Drawing the points' borders again replaces those drawn last; the points stay")
  @Test
  void pointsDrawnAgainReplaceTheirBorders() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final BufferedImage island = project.getFiles().picture().orElseThrow();
    final DrawEditor editor =
        givenPoints(project, List.of(new Point(130, 100), new Point(170, 100)));
    final MapFiles placed = project.getFiles();
    SwingUtilities.invokeAndWait(editor::drawPoints);
    final BufferedImage first = project.getFiles().picture().orElseThrow();

    // when a point is added and moved, then the borders drawn again
    SwingUtilities.invokeAndWait(
        () -> {
          editor.addPoint(new Point(150, 80));
          editor.pointsOverlay.moved(2, new Point(0, 5));
          editor.drawPoints();
        });
    final MapFiles again = project.getFiles();
    project.undo();
    final BufferedImage undone = project.getFiles().picture().orElseThrow();
    project.undo();

    // then
    assertThat(first).as("drawn the first time").isNotSameAs(island);
    assertThat(again.picture().orElseThrow()).as("drawn again").isNotSameAs(first);
    assertThat(again.points()).as("with the points as they are").contains(new Point(150, 85));
    assertThat(undone).as("one undo: the points as when drawn, the new borders").isNotSameAs(first);
    assertThat(project.getFiles())
        .as("two undos: before any of the borders, the first borders gone")
        .isSameAs(placed);
  }

  @DisplayName("After Clear, new points' borders come beside those drawn before")
  @Test
  void clearedPointsDrawBesideEarlierBorders() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor =
        givenPoints(project, List.of(new Point(130, 100), new Point(170, 100)));
    SwingUtilities.invokeAndWait(editor::drawPoints);
    final MapFiles first = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.clearPoints();
          editor.addPoint(new Point(150, 85));
          editor.addPoint(new Point(150, 115));
          editor.drawPoints();
        });
    project.undo();

    // then
    assertThat(project.getFiles().picture())
        .as("one undo: the first borders stay")
        .isSameAs(first.picture());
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

  @DisplayName("Points are steps: adding, moving, removing and Clear each undone alone")
  @Test
  void pointsAreSteps() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor = givenPoints(project, List.of(new Point(130, 100)));
    final List<List<Point>> undone = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.addPoint(new Point(170, 100));
          editor.pointsOverlay.moved(1, new Point(5, 0));
          editor.pointsOverlay.remove(0);
          editor.clearPoints();
          for (int i = 0; i < 4; i++) {
            project.undo();
            undone.add(editor.points());
          }
        });

    // then
    assertThat(undone.get(0)).as("Clear undone").containsExactly(new Point(175, 100));
    assertThat(undone.get(1))
        .as("the removal undone")
        .containsExactly(new Point(130, 100), new Point(175, 100));
    assertThat(undone.get(2))
        .as("the move undone")
        .containsExactly(new Point(130, 100), new Point(170, 100));
    assertThat(undone.get(3)).as("the addition undone").containsExactly(new Point(130, 100));
  }

  @DisplayName("Points are saved as draw/points.txt, listed, read on open, removed when cleared")
  @Test
  void savesAndReadsPoints() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor =
        givenPoints(project, List.of(new Point(130, 100), new Point(170, 100)));
    final Path file = project.getFolder().orElseThrow().resolve(MapFiles.POINTS_FILE);

    // when
    final List<Path> listed = project.filesToSave();
    project.save();
    final List<Path> again = project.filesToSave();
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());
    SwingUtilities.invokeAndWait(editor::clearPoints);
    final List<Path> cleared = project.filesToSave();
    project.save();

    // then
    assertThat(listed).as("the save says it writes the points").contains(file);
    assertThat(again).as("unchanged, they are not written again").doesNotContain(file);
    assertThat(opened.getFiles().points())
        .as("read again")
        .containsExactly(new Point(130, 100), new Point(170, 100));
    assertThat(cleared).as("cleared, the save removes the file").contains(file);
    assertThat(file).as("removed").doesNotExist();
  }

  @DisplayName("A resized map's points are scaled with it")
  @Test
  void resizesPoints() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    project.editFiles(files -> files.withPoints(List.of(new Point(130, 100))));

    // when
    final List<Point> points = project.getFiles().resized(2).points();

    // then
    assertThat(points).as("doubled").containsExactly(new Point(260, 200));
  }

  @DisplayName("A grid on land only: one step of square lands, the sea untouched, step 2's ✓")
  @Test
  void gridOnLandBecomesTerritories() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenLand(project);
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final DrawEditor editor = givenPoints(project, List.of());

    // when
    SwingUtilities.invokeAndWait(
        () ->
            editor.drawGrid(
                new GridChoice.Request(TerritoryGrid.Pattern.SQUARES, 40),
                Optional.of(Surface.LAND)));
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.drawnRegion().orElseThrow());
    final String titles = stepTitles(editor);

    // then
    final List<MapPicture.DetectedTerritory> cells =
        Stream.of(new Point(100, 100), new Point(140, 100), new Point(100, 140))
            .map(c -> areaAt(redrawn, c))
            .toList();
    assertThat(cells.stream().map(t -> t.name()).distinct())
        .as("a territory per cell")
        .hasSize(3);
    assertThat(cells.stream().map(t -> t.water())).as("all land").containsOnly(false);
    assertThat(changedPixels(project, before, false)).as("the sea untouched").isZero();
    assertThat(changedPixels(project, before, true)).as("lines on the land").isPositive();
    assertThat(titles).as("step 2 done").contains("Step 2: Territories, done");
    project.undo();
    assertThat(project.getFiles().picture()).as("one step: undone").contains(before);
  }

  @DisplayName(
      "A base map: land, then the countries' borders as lines and their names, a step each; drawn"
          + " again, no name doubled")
  @Test
  void drawsCountriesFromGeodata() throws Exception {
    // given two countries side by side, 10° each, on 300 x 200 at 10 px a degree: A at x 50 to
    // 150, B at 150 to 250, both at y 50 to 150
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    // its land held, as Draw finds it in the background when it shows
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));
    final List<MapFiles.NameHint> names = project.getFiles().nameHints();
    final BufferedImage drawn = project.getFiles().picture().orElseThrow();

    // then
    assertThat(isLand(project, 100, 100)).as("A is land").isTrue();
    assertThat(isLand(project, 200, 100)).as("B is land").isTrue();
    assertThat(isLand(project, 30, 100)).as("the sea beside stays").isFalse();
    assertThat(
            IntStream.rangeClosed(146, 154).map(x -> pixel(project, x, 100)).anyMatch(c -> c != LAND))
        .as("a line between A and B")
        .isTrue();
    assertThat(pixel(project, 100, 100)).as("no line inside A").isEqualTo(LAND);
    assertThat(names)
        .as("a name each, inside its country")
        .extracting(MapFiles.NameHint::name, h -> h.at().x < 150)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple("A", true),
            org.assertj.core.groups.Tuple.tuple("B", false));
    SwingUtilities.invokeAndWait(
        () ->
            editor.drawGeo(
                new GeoData.Request(
                    request.countries(),
                    request.fit(),
                    Set.of(GeoData.Part.TERRITORIES),
                    request.source())));
    assertThat(project.getFiles().nameHints()).as("drawn again: no name doubled").hasSize(2);
    assertThat(pixels(project.getFiles().picture().orElseThrow()))
        .as("and the lines on the old ones")
        .isEqualTo(pixels(drawn));
    project.undo();
    project.undo();
    project.undo();
    assertThat(project.getFiles().picture()).as("three steps: all undone").contains(before);
    assertThat(project.getFiles().nameHints()).as("no names").isEmpty();
  }

  private static int[] pixels(final BufferedImage image) {
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }

  @DisplayName("A base map refused without memory for its borders draws no land either, said why")
  @Test
  void refusesBaseMapBordersWithoutMemory() throws Exception {
    // given 3 MB free for 300 x 200 pixels: enough for the borders, 48 bytes a pixel, but not
    // once the land is drawn, which keeps 5
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> refused = new ArrayList<>();
    editor.refuse = refused::add;
    editor.freeMemory = () -> 3_000_000L;
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));

    // then
    assertThat(refused)
        .as("said why in a dialog that stays")
        .singleElement()
        .asString()
        .contains("Finding the borders on 300 × 200 pixels needs", "Nothing was drawn");
    assertThat(project.getFiles().picture())
        .as("no land without its borders, which would look as if they were lost")
        .contains(before);
    assertThat(project.getFiles().nameHints()).as("no names").isEmpty();
  }

  @DisplayName("A base map's borders are drawn with the memory the search takes, 48 bytes a pixel")
  @Test
  void drawsBaseMapBordersWithTheMemoryTheyTake() throws Exception {
    // given 3.2 MB free for 300 x 200 pixels: what the land keeps and the search takes, not more
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> told = givenTold(editor);
    editor.freeMemory = () -> 3_200_000L;
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));

    // then
    assertThat(told).as("both drawn").last().isEqualTo("✓ 2 countries with borders and names");
    assertThat(project.getFiles().nameHints())
        .extracting(MapFiles.NameHint::name)
        .as("named")
        .containsExactlyInAnyOrder("A", "B");
  }

  @DisplayName("A base map leaves a search for the areas that runs meanwhile its memory")
  @Test
  void refusesBaseMapWhileAreasAreSearched() throws Exception {
    // given memory for the land and the borders, and a search for the areas that does not end
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> refused = new ArrayList<>();
    editor.refuse = refused::add;
    editor.freeMemory = () -> 3_200_000L;
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.findAreas = (work, done) -> {};
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.drawGeo(request);
        });

    // then
    assertThat(refused).as("the search keeps 42 bytes a pixel more").hasSize(1);
    assertThat(project.getFiles().picture()).as("nothing drawn").contains(before);
  }

  @DisplayName("A base map drawn while a step shows the areas comes whole: no search in between")
  @Test
  void drawsBaseMapWhileAreasAreShown() throws Exception {
    // given memory for the land and the borders, not for a search for the areas beside them
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> told = givenTold(editor);
    final List<Runnable> searches = new ArrayList<>();
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);

    // when the step that shows the areas has found them, and the base map is drawn
    SwingUtilities.invokeAndWait(
        () -> {
          editor.findAreas =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.findAreas = (work, done) -> searches.add(() -> {});
          editor.freeMemory = () -> 3_200_000L;
          editor.drawGeo(request);
        });

    // then
    assertThat(told)
        .as("the land's step started no search that takes the borders' memory")
        .last()
        .isEqualTo("✓ 2 countries with borders and names");
    assertThat(searches).as("the areas are looked for once both are drawn").hasSize(1);
  }

  @DisplayName("A base map's toast counts the countries too small for the map")
  @Test
  void toldCountriesTooSmall() throws Exception {
    // given A of 100 x 100 px and B under a pixel
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> told = givenTold(editor);
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[15, 5], [15.01, 5], [15.01, 5.01], [15, 5.01], [15, 5]]]",
            GeoData.Source.BUILT_IN);

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));

    // then
    assertThat(told)
        .as("short, with what is missing")
        .last()
        .isEqualTo("✓ 1 country with borders and names; 1 too small for the map");
  }

  @DisplayName("A base map's countries: Done makes a territory of each, named after it")
  @Test
  void doneMakesTerritoriesOfCountries() throws Exception {
    // given A and B of a base map drawn
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));

    // when
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.redrawn().added().stream().filter(t -> !t.water()))
        .as("Make territories finds the two countries")
        .hasSize(2);
    assertThat(made.choices().added().values())
        .as("named after the countries")
        .extracting(MapPicture.DetectedTerritory::name)
        .contains("A", "B");
  }

  @DisplayName(
      "A base map names the seas of its area at sea, the biggest first: Done names the sea zone"
          + " after the sea it lies in, not \"Sea Zone 1\"")
  @Test
  void baseMapNamesSeaZones() throws Exception {
    // given A and B, North Sea above them, Bay of the Small beside them (all caps in the file),
    // a sea over A's land, one without a name and one outside the area, from the net
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> asked = new ArrayList<>();
    final GeoData.Request request =
        givenSeaNames(
            givenGeoRequest(
                "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
                "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
                GeoData.Source.BUILT_IN),
            givenNet(
                url -> {
                  asked.add(url);
                  return DrawEditorTest.class.getResourceAsStream("seas.geojson");
                }));

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));
    final List<MapFiles.NameHint> seas =
        project.getFiles().nameHints().stream()
            .filter(h -> h.surface() == MapPicture.Surface.SEA)
            .toList();
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(asked)
        .as("Natural Earth's named seas asked for")
        .containsExactly(BaseMaps.SEAS.url());
    assertThat(seas)
        .as("the seas at sea, the biggest first, written as a name")
        .extracting(MapFiles.NameHint::name)
        .containsExactly("North Sea", "Bay of the Small");
    assertThat(seas)
        .as("each at sea, inside its sea")
        .allMatch(h -> !isLand(project, h.at().x, h.at().y), "at sea")
        .first()
        .matches(h -> h.at().y < 40, "in the North Sea");
    assertThat(made.choices().added().values().stream().filter(MapPicture.DetectedTerritory::water))
        .as("the sea zone named after the sea it lies in")
        .extracting(MapPicture.DetectedTerritory::name)
        .containsExactly("North Sea");
  }

  @DisplayName("A base map's sea names come in the territories' step: one undo takes both back")
  @Test
  void baseMapSeaNamesInTerritoriesStep() throws Exception {
    // given A and B with named seas, drawn
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final GeoData.Request request =
        givenSeaNames(
            givenGeoRequest(
                "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
                "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
                GeoData.Source.BUILT_IN),
            givenNet(url -> DrawEditorTest.class.getResourceAsStream("seas.geojson")));
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));
    final List<MapFiles.NameHint> drawn = project.getFiles().nameHints();

    // when
    SwingUtilities.invokeAndWait(project::undo);

    // then
    assertThat(drawn)
        .as("countries and seas named")
        .extracting(MapFiles.NameHint::surface)
        .contains(MapPicture.Surface.LAND, MapPicture.Surface.SEA);
    assertThat(project.getFiles().nameHints())
        .as("one undo takes the seas' names back with the countries'")
        .isEmpty();
  }

  @DisplayName("A base map without a connection numbers the sea zones as before, and says nothing")
  @Test
  void baseMapWithoutNetNumbersSeaZones() throws Exception {
    // given no connection to the net
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final List<String> told = givenTold(editor);
    final GeoData.Request request =
        givenSeaNames(
            givenGeoRequest(
                "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
                "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
                GeoData.Source.BUILT_IN),
            givenNoNet());

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(hintNames(project))
        .as("the countries' names only")
        .containsExactlyInAnyOrder("A", "B");
    assertThat(told).as("nothing said of the seas").noneMatch(t -> t.startsWith("!"));
    assertThat(made.choices().added().values().stream().filter(MapPicture.DetectedTerritory::water))
        .as("the sea zone numbered")
        .extracting(MapPicture.DetectedTerritory::name)
        .containsExactly("Sea Zone 1");
  }

  /** Base maps without a connection to the net, so a test never loads its seas. */
  private BaseMaps givenNoNet() {
    return givenNet(
        url -> {
          throw new IOException("no connection to the net");
        });
  }

  /** Base maps of this net, kept in the test's folder. */
  private BaseMaps givenNet(final BaseMaps.Fetch net) {
    return new BaseMaps(folder.resolve("Base maps"), net, 1_000_000, Duration.ofSeconds(10));
  }

  /** The request with the named seas of these base maps. */
  private static GeoData.Request givenSeaNames(
      final GeoData.Request request, final BaseMaps seas) {
    return new GeoData.Request(
        request.countries(), request.fit(), request.parts(), request.source(), Optional.of(seas));
  }

  @DisplayName(
      "Draw a map's base map of Europe: Done names every territory after its country, further"
          + " pieces numbered, none \"Territory n\"; drawn again, nothing changes")
  @ParameterizedTest(name = "{0} x {1}")
  @CsvSource({"1600, 1000", "3000, 1800"})
  void baseMapBecomesTerritories(final int width, final int height) throws Exception {
    // given Draw a map's base map of Europe, made
    final NewMapWizard wizard = NewMapWizard.toDraw(folder, created -> {});
    wizard.baseMaps = givenNoNet();
    wizard.countries.join();
    wizard.name.setText("Europe");
    wizard.baseMap.doClick();
    // the sheet's own shape, not the area's
    wizard.keepShape.doClick();
    wizard.sheetWidth.setText(String.valueOf(width));
    wizard.sheetHeight.setText(String.valueOf(height));
    final MapProject.NewMap made = wizard.making().call();
    final MapProject project = made.project();
    final BufferedImage sheet = project.getFiles().picture().orElseThrow();
    project.holdLand(sheet, MapPicture.landOf(sheet));
    final DrawEditor editor = givenGeo(project);
    final List<String> told = givenTold(editor);
    final GeoData.Request countries = made.baseMap().orElseThrow();
    final Set<String> asked =
        countries.countries().stream()
            .map(c -> RedrawDialog.plain(c.name()))
            .collect(java.util.stream.Collectors.toSet());
    final Point paris = toPoint(countries.fit().at(2.35, 48.86));

    // when drawn, then drawn again
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(countries));
    final List<String> hinted = hintNames(project);
    final int[] picture = pixels(project.getFiles().picture().orElseThrow());
    final RedrawChoicesFound found = givenMadeTerritories(project);
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(countries));

    // then
    final List<String> names =
        found.choices().added().values().stream()
            .filter(t -> !t.water())
            .map(MapPicture.DetectedTerritory::name)
            .toList();
    assertThat(names)
        .as("a territory per name set, no other")
        .containsExactlyInAnyOrderElementsOf(hinted)
        .noneMatch(n -> n.matches("Territory \\d+"));
    assertThat(names)
        .as("each a country's name, or with a number by size")
        .allMatch(n -> asked.contains(n.replaceFirst(" \\d+$", "")), "a country's")
        .contains("France", "Italy", "Lebanon", "Italy 2");
    if (width >= 3000) {
      assertThat(names).as("big enough for Luxembourg").contains("Luxembourg");
    }
    assertThat(
            found.choices().added().entrySet().stream()
                .filter(e -> e.getKey().outlines().getFirst().contains(paris))
                .map(e -> e.getValue().name()))
        .as("Paris in France")
        .contains("France");
    assertThat(told.getFirst()).as("says what happened").contains("islands numbered");
    assertThat(hintNames(project)).as("drawn again: the same names").isEqualTo(hinted);
    assertThat(pixels(project.getFiles().picture().orElseThrow()))
        .as("and the same lines")
        .isEqualTo(picture);
  }

  private static Point toPoint(final java.awt.geom.Point2D at) {
    return new Point((int) Math.round(at.getX()), (int) Math.round(at.getY()));
  }

  @DisplayName("A file's two countries a few pixels apart get one border, no sliver between")
  @Test
  void snapsFileBordersTogether() throws Exception {
    // given B's west side 4 px east of A's east side, as in a file whose neighbours do not
    // share their points
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10.4, 0], [20, 0], [20, 10], [10.4, 10], [10.4, 0]]]",
            GeoData.Source.FILE);

    // when
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.redrawn().added().stream().filter(t -> !t.water()))
        .as("the two countries")
        .hasSize(2);
    assertThat(isLand(project, 152, 100)).as("no strip of sea between them").isTrue();
  }

  @DisplayName("Countries too small for the map draw nothing and say so")
  @Test
  void refusesCountriesTooSmall() throws Exception {
    // given a country of a hundredth of a degree, under a pixel
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [0.01, 0], [0.01, 0.01], [0, 0.01], [0, 0]]]",
            "[[[5, 5], [5.01, 5], [5.01, 5.01], [5, 5.01], [5, 5]]]",
            GeoData.Source.BUILT_IN);
    final String[] told = new String[1];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.drawGeo(request);
          told[0] =
              Toast.shown(root.getLayeredPane())
                  .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                  .orElse("");
        });

    // then
    assertThat(told[0]).as("said why").contains("too small for the map");
    assertThat(project.getFiles().picture()).as("nothing drawn").contains(before);
  }

  /** Draw with its geodata fitted and its lines found at once. */
  private static DrawEditor givenGeo(final MapProject project) throws Exception {
    final DrawEditor editor = givenPoints(project, List.of());
    editor.fitInBackground =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    return editor;
  }

  /**
   * Countries A and B of the polygons, everything drawn, at 10 px a degree on 300 x 200: lon 0 at
   * x 50, lat 0 at y 150.
   */
  private static GeoData.Request givenGeoRequest(
      final String a, final String b, final GeoData.Source source) throws Exception {
    final List<GeoData.Country> countries =
        GeoData.countries(
            GeoData.features(
                new java.io.StringReader(
                    "{\"type\": \"FeatureCollection\", \"features\": ["
                        + "{\"properties\": {\"NAME\": \"A\"}, \"geometry\":"
                        + " {\"type\": \"Polygon\", \"coordinates\": "
                        + a
                        + "}}, {\"properties\": {\"NAME\": \"B\"}, \"geometry\":"
                        + " {\"type\": \"Polygon\", \"coordinates\": "
                        + b
                        + "}}]}")),
            "NAME");
    final GeoData.Extent extent = new GeoData.Extent(-5, 25, -5, 15);
    return new GeoData.Request(
        GeoData.in(countries, extent),
        GeoData.Fit.of(extent, GeoData.Projection.EQUIRECTANGULAR, new Dimension(300, 200)),
        Set.of(GeoData.Part.values()),
        source);
  }

  @DisplayName("A grid on sea only leaves the island whole; everywhere crosses both, one step")
  @Test
  void gridKeepsToItsSide() throws Exception {
    // given
    final MapProject atSea = givenBlankSheet(folder.resolve("sea"));
    givenIsland(atSea);
    final BufferedImage seaBefore = atSea.getFiles().picture().orElseThrow();
    final MapProject everywhere = givenBlankSheet(folder.resolve("everywhere"));
    givenIsland(everywhere);
    final BufferedImage everywhereBefore = everywhere.getFiles().picture().orElseThrow();

    // when
    final String seaTold = grid(atSea, Optional.of(Surface.SEA));
    final String everywhereTold = grid(everywhere, Optional.empty());

    // then
    assertThat(changedPixels(atSea, seaBefore, true)).as("the island untouched").isZero();
    assertThat(changedPixels(atSea, seaBefore, false)).as("lines at sea").isPositive();
    assertThat(seaTold).as("said it drew").startsWith("✓ Grid drawn");
    assertThat(changedPixels(everywhere, everywhereBefore, true)).as("lines on land").isPositive();
    assertThat(changedPixels(everywhere, everywhereBefore, false)).as("and at sea").isPositive();
    assertThat(everywhereTold).as("said it drew").startsWith("✓ Grid drawn");
    everywhere.undo();
    assertThat(everywhere.getFiles().picture()).as("one step").contains(everywhereBefore);
  }

  @DisplayName("A grid on a side the map has none of draws nothing and says so")
  @Test
  void gridWithoutItsSideSaysSo() throws Exception {
    // given an all-sea sheet and an all-land one
    final MapProject sea = givenBlankSheet(folder.resolve("sea"));
    // its land held as Draw finds it, all sea, so the grid does not wait for the search
    sea.holdLand(
        sea.getFiles().picture().orElseThrow(),
        new BufferedImage(300, 200, BufferedImage.TYPE_BYTE_BINARY));
    final MapFiles seaBefore = sea.getFiles();
    final MapProject land = givenBlankSheet(folder.resolve("land"));
    land.paintSurface(List.of(new Point(150, 100), new Point(151, 100)), 800, Surface.LAND, COAST);
    final MapFiles landBefore = land.getFiles();

    // when
    final String noLand = grid(sea, Optional.of(Surface.LAND));
    final String noSea = grid(land, Optional.of(Surface.SEA));

    // then
    assertThat(noLand)
        .as("told")
        .isEqualTo("! Not drawn: the map has no land under the grid. Paint land first.");
    assertThat(noSea).as("told").isEqualTo("! Not drawn: the map has no sea under the grid.");
    assertThat(sea.getFiles()).as("nothing drawn on the sea sheet").isSameAs(seaBefore);
    assertThat(land.getFiles()).as("nothing drawn on the land sheet").isSameAs(landBefore);
  }

  @DisplayName("Grid offers no squares with diagonals and counts cells, not territories")
  @Test
  void gridDialogOffersWhatLinesCanSay() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenPoints(project, List.of());

    // when
    final GridChoice[] choice = new GridChoice[1];
    SwingUtilities.invokeAndWait(() -> choice[0] = editor.gridChoice());

    // then
    assertThat(
            all(choice[0].content())
                .filter(AbstractButton.class::isInstance)
                .map(c -> ((AbstractButton) c).getText()))
        .as("no diagonals: drawn lines give a square 4 neighbours")
        .contains("Squares", "Hexagons in straight rows")
        .doesNotContain(TerritoryGrid.Pattern.SQUARES_DIAGONAL.label);
    assertThat(choice[0].resultText()).as("cells, as a side may have fewer").contains(" cells, ");
  }

  /** Squares of 40 px drawn by Grid on the side; the toast it showed, else "". */
  private static String grid(final MapProject project, final Optional<Surface> side)
      throws Exception {
    final DrawEditor editor = givenPoints(project, List.of());
    final String[] told = new String[1];
    SwingUtilities.invokeAndWait(
        () -> {
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.drawGrid(new GridChoice.Request(TerritoryGrid.Pattern.SQUARES, 40), side);
          told[0] =
              Toast.shown(root.getLayeredPane())
                  .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                  .orElse("");
        });
    return told[0];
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
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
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
    final int number = terrainAt(project, 150, 100);
    final String name = project.getFiles().terrainNames().get(number);
    project.undo();

    // then
    assertThat(region.orElseThrow().contains(200, 100)).as("the stroke's region").isTrue();
    assertThat(number).as("a number of its own").isPositive();
    assertThat(name).as("the number's texture").isEqualTo("Forest");
    assertThat(project.getFiles()).as("one undo: before the stroke").isSameAs(island);
    assertThat(project.getFiles().terrain()).as("no terrain then").isEmpty();
  }

  @DisplayName("In Draw a land texture paints no sea and a sea texture no land (#108)")
  @Test
  void terrainKeepsToDrawnLandOrSea() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);

    // when
    givenForest(project);
    project.paintTerrain(
        List.of(new Point(130, 140), new Point(130, 60)), 20, Optional.of("Open sea"));

    // then
    final Map<Integer, String> names = project.getFiles().terrainNames();
    assertThat(names.get(terrainAt(project, 150, 100)))
        .as("forest on the island")
        .isEqualTo("Forest");
    assertThat(terrainAt(project, 200, 100)).as("no forest on the sea beside it").isZero();
    assertThat(names.get(terrainAt(project, 130, 140)))
        .as("open sea below the island")
        .isEqualTo("Open sea");
    assertThat(names.get(terrainAt(project, 130, 100)))
        .as("the island's forest kept")
        .isEqualTo("Forest");
  }

  @DisplayName("Without Draw's land a land texture keeps to the land territories, a sea one off them")
  @Test
  void terrainKeepsToLandTerritories() {
    // given four land territories above a sea zone from y 222 down
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));

    // when
    project.paintTerrain(
        List.of(new Point(100, 180), new Point(100, 260)), 10, Optional.of("Forest"));
    project.paintTerrain(
        List.of(new Point(300, 180), new Point(300, 260)), 10, Optional.of("Coastal sea"));

    // then
    assertThat(project.getFiles().land()).as("no land of Draw's").isEmpty();
    final Map<Integer, String> names = project.getFiles().terrainNames();
    assertThat(names.get(terrainAt(project, 100, 180))).as("forest on land").isEqualTo("Forest");
    assertThat(terrainAt(project, 100, 260)).as("no forest in the sea zone").isZero();
    assertThat(names.get(terrainAt(project, 300, 260)))
        .as("coastal sea in the sea zone")
        .isEqualTo("Coastal sea");
    assertThat(terrainAt(project, 300, 180)).as("no coastal sea on land").isZero();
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

  @DisplayName("Draw's Terrain menu imports a texture of the map maker's own, as Territories does")
  @Test
  void terrainMenuImportsTextures() throws Exception {
    // given
    final DrawEditor editor = givenDraw(givenBlankSheet());

    // when
    final List<JMenuItem> items = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () ->
            Arrays.stream(editor.texturesMenu().getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .forEach(items::add));

    // then
    assertThat(items)
        .as("Import texture… on, as the map has a folder")
        .anyMatch(item -> item.getText().equals("Import texture…") && item.isEnabled());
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
          editor.chooseStep(DrawEditor.Step.LOOK);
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
        .containsExactly(Labels.Text.of(new Point(100, 60), "Name", Labels.Preset.LARGE_LABEL));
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
          editor.chooseStep(DrawEditor.Step.LOOK);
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

  @DisplayName("Adding, moving, widening and removing a river are steps each, undone one by one")
  @Test
  void riversAreSteps() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<Point> line = List.of(new Point(20, 20), new Point(100, 40), new Point(160, 120));
    final List<List<Labels.Item>> after = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenEditor(project, (region, taken, dropped, failed) -> {});
          editor.chooseStep(DrawEditor.Step.LOOK);
          editor.startRiver();
          editor.riverDrawn(line);
          after.add(labels(project));
          editor.overlay.moved(0, new Point(10, 5));
          after.add(labels(project));
          spinner(editor.page()).setValue(9);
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
    assertThat(after.get(0)).as("a river along the line").containsExactly(Labels.River.of(line));
    assertThat(((Labels.River) after.get(1).getFirst()).points())
        .as("moved, every point")
        .containsExactly(new Point(30, 25), new Point(110, 45), new Point(170, 125));
    assertThat(((Labels.River) after.get(2).getFirst()).width()).as("wider").isEqualTo(9);
    assertThat(after.get(3)).as("removed").isEmpty();
    assertThat(undone)
        .as("each undo one step back")
        .containsExactly(after.get(2), after.get(1), after.get(0));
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
          editor.chooseStep(DrawEditor.Step.LOOK);
          editor.startStamp(Labels.Stamp.Kind.COMPASS_ROSE);
          editor.overlay.clicked(new Point(60, 60));
          editor.overlay.moved(0, new Point(150, 80));
        });

    // then
    assertThat(remade).as("made anew after each").hasSize(2);
    assertThat(remade.getFirst()).as("where it was added").isEqualTo(was);
    assertThat(remade.get(1)).as("where it was and where it is").isEqualTo(was.union(is));
  }

  /** The chosen item's last spinner, not the relief card's numbers below it. */
  private static JSpinner spinner(final Component root) {
    return all(root)
        .filter(JSpinner.class::isInstance)
        .map(JSpinner.class::cast)
        .filter(s -> !RELIEF_NUMBERS.contains(s.getAccessibleContext().getAccessibleName()))
        .reduce((first, last) -> last)
        .orElseThrow();
  }

  private static final List<String> RELIEF_NUMBERS =
      List.of(
          "Coast strength in percent",
          "Band free of textures in pixels",
          "Textures cover in percent");

  private static AbstractButton button(final Component root, final String text) {
    return all(root)
        .filter(AbstractButton.class::isInstance)
        .map(AbstractButton.class::cast)
        .filter(b -> text.equals(named(b)))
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
        List.of(Labels.Text.of(new Point(30, 40), "Mare; nostrum\nüber", Labels.Preset.SEA_LABEL));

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
        List.of(Labels.Text.of(new Point(100, 50), "Rome", Labels.Preset.LARGE_LABEL)));

    // when
    final Labels.Item resized = project.getFiles().resized(2).labels().orElseThrow().getFirst();

    // then
    assertThat(resized.at()).as("twice as far").isEqualTo(new Point(200, 100));
    assertThat(((Labels.Text) resized).size())
        .as("twice as big")
        .isEqualTo(Labels.Preset.LARGE_LABEL.size * 2);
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
          editor.chooseStep(DrawEditor.Step.LOOK);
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
          button(givenCoastEditor(project, started).page(), "Waves along the coasts").doClick();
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

  @DisplayName("The relief card's band and cover take the relief made with them as one step")
  @Test
  void bandAndCoverAreOneStep() throws Exception {
    // given a relief made here, by an editor that knew no band
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50,waves,texture"));
    final List<Background> started = new ArrayList<>();
    final List<Object> shown = new ArrayList<>();

    // when both are set within the pause and the last one left
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenCoastEditor(project, started);
          shown.add(reliefNumber(editor.page(), 1).getValue());
          shown.add(reliefNumber(editor.page(), 2).getValue());
          reliefNumber(editor.page(), 1).setValue(10);
          reliefNumber(editor.page(), 2).setValue(100);
          leave(reliefNumber(editor.page(), 2));
          started.getFirst().finish();
        });

    // then
    assertThat(shown).as("an old look shows no band and 90 %").containsExactly(0, 90);
    assertThat(started).as("one relief made for both").hasSize(1);
    assertThat(look(project)).as("the look taken").isEqualTo("50,waves,texture,band=10,cover=100");
    project.undo();
    assertThat(look(project)).as("one undo takes it back").isEqualTo("50,waves,texture");
  }

  @DisplayName("The relief card keeps the border line Map look gave the relief")
  @Test
  void reliefCardKeepsBorderLine() throws Exception {
    // given a relief made in Map look with a border line
    final MapProject project = givenBlankSheet();
    givenRelief(project, Optional.of("50,waves,texture,border=3,bordercolor=8a1c1c"));
    final List<Background> started = new ArrayList<>();

    // when the band is set
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawEditor editor = givenCoastEditor(project, started);
          reliefNumber(editor.page(), 1).setValue(10);
          leave(reliefNumber(editor.page(), 1));
          started.getFirst().finish();
        });

    // then
    assertThat(look(project))
        .as("the band with the border line as it was")
        .isEqualTo("50,waves,texture,band=10,border=3,bordercolor=8a1c1c");
  }

  private static JSpinner reliefNumber(final Component root, final int number) {
    return all(root)
        .filter(JSpinner.class::isInstance)
        .map(JSpinner.class::cast)
        .filter(
            s ->
                RELIEF_NUMBERS
                    .get(number)
                    .equals(s.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow();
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
        .contains("new look not taken");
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
            final AbstractButton box = button(givenCoastEditor(project, started).page(), "Waves along the coasts");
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
    // the relief card is step 4's
    editor.chooseStep(DrawEditor.Step.LOOK);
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
                new Point(100, 80), "Mare", Labels.Preset.SEA_LABEL, 36, new Color(0x112233)),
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

  // the names of Draw's buttons above the map
  private static final Set<String> DRAW_TOOLS =
      Set.of(
          "Land", "Sea", "Border", "Brush", "Pen", "Bucket", "Line", "Rectangle", "Ellipse",
          "Polygon", "Shape", "Eraser", "Move borders", "Terrain", "Labels & pictures");

  /** The paint's step chosen, as a click on it, then the paint and tool, as their buttons. */
  private static void choose(
      final DrawEditor editor, final DrawEditor.Paint paint, final DrawEditor.Tool tool) {
    if (!editor.chosenStep().paints(paint)) {
      editor.chooseStep(
          paint == DrawEditor.Paint.BORDER
              ? DrawEditor.Step.TERRITORIES
              : DrawEditor.Step.LAND_AND_SEA);
    }
    editor.choose(paint, tool);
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

  @DisplayName("The reference's key reads back as written; Fit to map centers it at its size")
  @Test
  void referenceKeyAndFit() {
    // given
    final DrawEditor.Reference moved = new DrawEditor.Reference(-20, 35, 62.5, 40, false);
    final Properties properties = new Properties();
    properties.setProperty(DrawEditor.Reference.KEY, moved.text());

    // when
    final Optional<DrawEditor.Reference> read = DrawEditor.Reference.of(properties);
    final DrawEditor.Reference fitted =
        DrawEditor.Reference.FIRST.fittedTo(new Dimension(300, 200), new Dimension(600, 100));

    // then
    assertThat(moved.text()).as("written plainly").isEqualTo("-20,35,62.5,40,hidden");
    assertThat(read).as("read back as written").contains(moved);
    assertThat(fitted)
        .as("half its size fits 300 wide, 50 high in the middle of 200")
        .isEqualTo(new DrawEditor.Reference(0, 75, 50, 50, true));
  }

  @DisplayName("Scaling the reference keeps the point under the mouse over the same part of it")
  @Test
  void referenceScalesAboutTheMouse() {
    // given
    final DrawEditor.Reference reference = new DrawEditor.Reference(100, 50, 100, 50, true);
    final Point mouse = new Point(300, 150);
    final Dimension picture = new Dimension(400, 400);

    // when
    final DrawEditor.Reference scaled = reference.scaledAbout(mouse, 2);
    final DrawEditor.Reference moved = scaled.movedBy(new Point(10, -5));

    // then
    assertThat(scaled.scale()).as("twice as big").isEqualTo(200);
    // the picture's pixel (200, 100) was under the mouse and stays there
    assertThat(scaled.at(picture).getX() + 200 * 2).as("x under the mouse").isEqualTo(300);
    assertThat(scaled.at(picture).getY() + 100 * 2).as("y under the mouse").isEqualTo(150);
    assertThat(new Point(moved.x(), moved.y()))
        .as("a drag moves it by as many map pixels")
        .isEqualTo(new Point(scaled.x() + 10, scaled.y() - 5));
  }

  @DisplayName("A loaded reference is copied into draw/, fitted as a step and saved only as a key")
  @Test
  void loadsReference() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final Path picture = givenReferencePicture();
    final Path map = project.getFolder().orElseThrow();
    final DrawEditor editor = givenDraw(project);
    final List<Path> reads = givenReadsCounted(editor);

    // when
    final Optional<String> refused = editor.loadReference(picture);
    final List<Path> listed = project.filesToSave();
    project.save();
    SwingUtilities.invokeAndWait(editor::showing);
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());

    // then
    assertThat(refused).as("taken").isEmpty();
    assertThat(map.resolve("draw/reference.png")).as("copied into draw/").exists();
    assertThat(reads)
        .as("read once: the copy is not read again after a step, a save or showing Draw")
        .containsExactly(picture);
    assertThat(editor.reference())
        .as("fitted to the 300 x 200 sheet")
        .contains(new DrawEditor.Reference(0, 75, 50, 50, true));
    assertThat(listed)
        .as("the save writes only map.properties: no picture, tile or small map with it")
        .containsExactly(map.resolve("map.properties"));
    assertThat(pixel(project, 150, 100)).as("the sheet stays blank sea").isEqualTo(SEA);
    assertThat(DrawEditor.Reference.of(opened.getFiles().properties()))
        .as("opened again, the map has it")
        .contains(new DrawEditor.Reference(0, 75, 50, 50, true));
    project.undo();
    assertThat(editor.reference()).as("undone: no reference").isEmpty();
  }

  @DisplayName("A reference that does not read changes nothing and says why")
  @Test
  void refusesUnreadReference() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final Path notPicture = folder.resolve("europe.png");
    Files.writeString(notPicture, "no picture");
    final DrawEditor editor = givenDraw(project);
    final MapFiles before = project.getFiles();

    // when
    final Optional<String> refused = editor.loadReference(notPicture);

    // then
    assertThat(refused)
        .as("told")
        .hasValueSatisfying(why -> assertThat(why).contains("europe.png"));
    assertThat(project.getFiles()).as("no step").isSameAs(before);
    assertThat(project.getFolder().orElseThrow().resolve("draw/reference.png"))
        .as("nothing copied")
        .doesNotExist();
  }

  @DisplayName("A reference Java's memory has no room for is refused before it is read")
  @Test
  void refusesReferenceWithoutRoom() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final Path picture = givenReferencePicture();
    final DrawEditor editor = givenDraw(project);
    final List<Path> reads = givenReadsCounted(editor);
    editor.freeMemory = () -> 0;
    final MapFiles before = project.getFiles();

    // when
    final Optional<String> refused = editor.loadReference(picture);

    // then
    assertThat(refused)
        .as("told in plain words")
        .hasValueSatisfying(why -> assertThat(why).contains("too big for the memory left"));
    assertThat(reads).as("not read").isEmpty();
    assertThat(project.getFiles()).as("no step").isSameAs(before);
    assertThat(project.getFolder().orElseThrow().resolve("draw/reference.png"))
        .as("nothing copied")
        .doesNotExist();
  }

  @DisplayName(
      "The reference is one status line: none with Load…; else its file, Show, see-through %,"
          + " Remove and ▸ More, the rest below it")
  @Test
  void referenceIsOneLine() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenDraw(project);
    final List<List<String>> seen = new ArrayList<>();
    SwingUtilities.invokeAndWait(() -> seen.add(referenceLine(editor)));

    // when
    assertThat(editor.loadReference(givenReferencePicture())).as("loaded").isEmpty();
    SwingUtilities.invokeAndWait(() -> seen.add(referenceLine(editor)));

    // then
    assertThat(seen.getFirst())
        .as("without one")
        .containsSubsequence("Reference: none", "Load…")
        .doesNotContain("Show");
    assertThat(seen.getLast())
        .as("with one: the line, then the fold, Move/scale and Load… folded in it")
        .containsSubsequence(
            "Reference: reference.png",
            "Show",
            "%",
            "Remove",
            "▸ More",
            "Move/scale",
            "Load…");
  }

  @DisplayName("Remove in the reference's line takes the picture off the map in one click, one step")
  @Test
  void removesReferenceFromItsLine() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenDraw(project);
    assertThat(editor.loadReference(givenReferencePicture())).as("loaded").isEmpty();
    final List<List<String>> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          all(editor.page())
              .filter(c -> c instanceof JButton b && "Remove".equals(b.getText()))
              .map(JButton.class::cast)
              .findFirst()
              .orElseThrow()
              .doClick();
          seen.add(referenceLine(editor));
        });

    // then
    assertThat(editor.reference()).as("gone").isEmpty();
    assertThat(seen.getFirst()).as("the line says so").contains("Reference: none");
    SwingUtilities.invokeAndWait(project::undo);
    assertThat(editor.reference()).as("Undo brings it back").isPresent();
  }

  /** The texts of the labels and buttons in the reference's card, in their order. */
  private static List<String> referenceLine(final DrawEditor editor) {
    return all(editor.referenceLine())
        .<String>mapMulti(
            (c, out) -> {
              if (c instanceof JLabel l && l.getText() != null) {
                out.accept(l.getText());
              } else if (c instanceof AbstractButton b && b.getText() != null) {
                out.accept(b.getText());
              }
            })
        .toList();
  }

  @DisplayName("Step 1's A picture to trace… takes from the reference, shown again if it was hidden")
  @Test
  void stepOneTakesFromPicture() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenDraw(project);
    assertThat(editor.loadReference(givenReferencePicture())).as("loaded").isEmpty();
    SwingUtilities.invokeAndWait(
        () -> {
          button(editor.page(), "Show").doClick();
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
        });

    // when
    SwingUtilities.invokeAndWait(() -> button(editor.page(), "A picture to trace…").doClick());

    // then
    assertThat(editor.reference().orElseThrow().shown()).as("shown again").isTrue();
    assertThat(editor.chosenMode()).as("taking from it").isEqualTo(DrawEditor.Mode.TAKE);
  }

  @DisplayName("A wheel scaling waiting when Draw's page hides is one step, and shows no more")
  @Test
  void takesPendingScaleOnHide() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final Path picture = givenReferencePicture();
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<Optional<MapCanvas.Reference>> drawn = new ArrayList<>();
    final List<Optional<DrawEditor.Reference>> stepped = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.loadReference(picture);
          editor.showing();
          drawn.add(map.shownReference());
          editor.referenceOverlay.wheeled(new Point(150, 100), -1);
          stepped.add(editor.reference());
          // another tool took the map: Draw's page no longer shows
          final JComponent page = editor.page();
          page.dispatchEvent(
              new HierarchyEvent(
                  page,
                  HierarchyEvent.HIERARCHY_CHANGED,
                  page,
                  page.getParent(),
                  HierarchyEvent.SHOWING_CHANGED));
          stepped.add(editor.reference());
          drawn.add(map.shownReference());
          project.undo();
          drawn.add(map.shownReference());
        });

    // then
    assertThat(drawn.getFirst()).as("shown while Draw has the map").isPresent();
    assertThat(stepped.get(0).orElseThrow().scale()).as("the wheel waits").isEqualTo(50);
    assertThat(stepped.get(1).orElseThrow().scale())
        .as("taken as a step when the page hides")
        .isEqualTo(55);
    assertThat(drawn.subList(1, 3))
        .as("then not drawn over the other tool, also not after an undo")
        .containsExactly(Optional.empty(), Optional.empty());
  }

  @DisplayName("Unticking Show ends Move/scale")
  @Test
  void hidingReferenceEndsMoving() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final Path picture = givenReferencePicture();
    final DrawEditor editor = givenDraw(project);
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.loadReference(picture);
          editor.showing();
          final AbstractButton move = button(editor.page(), "Move/scale");
          move.doClick();
          seen.add(editor.chosenMode());
          button(editor.page(), "Show").doClick();
          seen.add(editor.chosenMode());
          seen.add(move.isSelected());
        });

    // then
    assertThat(seen)
        .as("moving, then painting again with Move/scale off")
        .containsExactly(DrawEditor.Mode.REFERENCE, DrawEditor.Mode.PAINT, false);
  }

  /** The pictures the editor reads from now on, each as it reads it. */
  private static List<Path> givenReadsCounted(final DrawEditor editor) {
    final List<Path> reads = new ArrayList<>();
    final Function<Path, Optional<BufferedImage>> read = editor.readPicture;
    editor.readPicture =
        file -> {
          reads.add(file);
          return read.apply(file);
        };
    return reads;
  }

  /** A 600 x 100 picture outside the map's folder. */
  private Path givenReferencePicture() throws Exception {
    final BufferedImage europe = new BufferedImage(600, 100, BufferedImage.TYPE_INT_RGB);
    final Path file = folder.resolve("europe.png");
    ImageIO.write(europe, "png", file.toFile());
    return file;
  }

  private static DrawEditor givenDraw(final MapProject project) throws Exception {
    return givenDraw(project, new MapView(project, () -> {}, () -> {}, () -> {}));
  }

  private static DrawEditor givenDraw(final MapProject project, final MapView map)
      throws Exception {
    final DrawEditor[] editor = new DrawEditor[1];
    SwingUtilities.invokeAndWait(
        () ->
            editor[0] =
                new DrawEditor(
                    project,
                    map,
                    (region, taken, dropped, failed) -> {},
                    () -> {},
                    new DefaultButtonModel()));
    return editor[0];
  }

  @DisplayName("A click selects the reference's country of that color where the reference lies")
  @Test
  void selectsFromReference() throws Exception {
    // given a 40 x 30 reference at (10, 20), scaled 200 %, its square at 10..19, 5..14
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<String> told = givenTold(editor);

    // when
    SwingUtilities.invokeAndWait(() -> editor.picked(click(new Point(40, 40))));

    // then
    assertThat(told).as("nothing refused").isEmpty();
    assertThat(editor.selected())
        .as("one area, the square through the reference's place and scale")
        .singleElement()
        .satisfies(
            area ->
                assertThat(area.getBounds())
                    .as("map pixels 30 to 50")
                    .isEqualTo(new Rectangle(30, 30, 20, 20)));
  }

  @DisplayName("Shift adds a pick, a lasso selects the area inside it, a plain pick replaces")
  @Test
  void addsAndReplacesSelection() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<Integer> counts = new ArrayList<>();
    final List<Point> lasso =
        List.of(
            new Point(200, 100),
            new Point(260, 100),
            new Point(260, 150),
            new Point(200, 150),
            new Point(200, 100));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(click(new Point(40, 40)));
          editor.picked(new MapCanvas.Pick(lasso, true));
          counts.add(editor.selected().size());
          editor.picked(click(new Point(40, 40)));
          counts.add(editor.selected().size());
        });

    // then
    assertThat(counts).as("two with Shift, then one again").containsExactly(2, 1);
  }

  @DisplayName("Take as land paints exactly the selected area as land, as one step")
  @Test
  void takesSelectionAsLand() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final MapFiles before = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(click(new Point(40, 40)));
          editor.takeAsLand();
        });

    // then
    for (int y = 25; y < 55; y++) {
      for (int x = 25; x < 55; x++) {
        final boolean inside = x >= 30 && x < 50 && y >= 30 && y < 50;
        assertThat(isLand(project, x, y)).as("land exactly inside the square: %d, %d", x, y)
            .isEqualTo(inside);
      }
    }
    assertThat(project.drawnStrokes())
        .as("painted on purpose")
        .singleElement()
        .extracting(MapProject.Stroke::kind)
        .isEqualTo(MapProject.Kind.PAINTED);
    project.undo();
    assertThat(project.getFiles()).as("one undo takes it back").isSameAs(before);
  }

  @DisplayName("Take as borders draws closed lines that Make territories turns into a territory")
  @Test
  void takesSelectionAsBorders() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final MapFiles before = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(click(new Point(40, 40)));
          editor.takeAsBorders();
        });
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(pixel(project, 30, 40)).as("a line on the square's edge").isEqualTo(COAST_RGB);
    assertThat(made.redrawn().added())
        .as("the square's inside becomes a territory")
        .anyMatch(area -> area.outlines().stream().anyMatch(o -> o.contains(40, 40)));
    project.undo();
    assertThat(project.getFiles()).as("one undo takes the lines back").isSameAs(before);
  }

  @DisplayName("An area taken beside one taken before lies on its line: no sliver between them")
  @Test
  void snapsToLineTakenBefore() throws Exception {
    // given the square taken as borders, its right line at x 49 and 50
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<Point> beside =
        List.of(
            new Point(53, 30),
            new Point(90, 30),
            new Point(90, 50),
            new Point(53, 50),
            new Point(53, 30));

    // when an area 3 px right of it is taken as borders too
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(click(new Point(40, 40)));
          editor.takeAsBorders();
          editor.picked(new MapCanvas.Pick(beside, false));
          editor.takeAsBorders();
        });
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(pixel(project, 53, 40)).as("no second line beside the first").isEqualTo(SEA);
    assertThat(made.redrawn().added())
        .as("the two areas and the sea around them, no sliver between")
        .hasSize(3)
        .allSatisfy(
            area ->
                assertThat(area.outlines().getFirst().getBounds().width)
                    .as("no area a few pixels wide")
                    .isGreaterThan(10));
  }

  @DisplayName("A click off the reference, on a hidden one or on its background selects nothing")
  @Test
  void refusesPicks() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<String> told = givenTold(editor);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(click(new Point(200, 150)));
          editor.picked(click(new Point(12, 22)));
          project.editFiles(
              f ->
                  f.withProperty(
                      DrawEditor.Reference.KEY,
                      new DrawEditor.Reference(10, 20, 200, 50, false).text()));
          editor.picked(click(new Point(40, 40)));
          editor.takeAsLand();
        });

    // then
    assertThat(told)
        .as("each told in plain words")
        .containsExactly(
            "! Click on the reference picture.",
            "! Not selected: that color covers most of the reference, eg its sea, or the"
                + " click ran through a gap in a line. Raise Gaps, lower Tolerance, or drag"
                + " around the area.",
            "! Show the reference picture first.",
            "! Select an area first: click a country in the reference.");
    assertThat(editor.selected()).as("nothing selected").isEmpty();
  }

  @DisplayName("A pick found after the reference changed is not selected, and says so")
  @Test
  void refusesPickAfterReferenceChanged() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<String> told = givenTold(editor);
    final var findAtOnce = editor.pickInBackground;
    editor.pickInBackground =
        (work, done) -> {
          // moved while the area is found
          project.editFiles(
              f ->
                  f.withProperty(
                      DrawEditor.Reference.KEY,
                      new DrawEditor.Reference(30, 20, 200, 50, true).text()));
          findAtOnce.accept(work, done);
        };

    // when
    SwingUtilities.invokeAndWait(() -> editor.picked(click(new Point(40, 40))));

    // then
    assertThat(told)
        .as("told")
        .containsExactly("! Not selected: the reference changed meanwhile. Click again.");
    assertThat(editor.selected()).as("nothing selected").isEmpty();
  }

  @DisplayName("A pick found after Take stopped or Draw hid is dropped")
  @Test
  void dropsLatePick() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<String> told = givenTold(editor);
    final var findAtOnce = editor.pickInBackground;
    final List<Integer> selected = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          // stopped while the area is found: painting with a tool again
          editor.pickInBackground =
              (work, done) -> {
                choose(editor, DrawEditor.Paint.LAND, DrawEditor.Tool.BRUSH);
                findAtOnce.accept(work, done);
              };
          editor.picked(click(new Point(40, 40)));
          selected.add(editor.selected().size());
          // Draw's page hidden while the area is found
          editor.startTaking();
          editor.pickInBackground =
              (work, done) -> {
                final JComponent page = editor.page();
                page.dispatchEvent(
                    new HierarchyEvent(
                        page,
                        HierarchyEvent.HIERARCHY_CHANGED,
                        page,
                        page.getParent(),
                        HierarchyEvent.SHOWING_CHANGED));
                findAtOnce.accept(work, done);
              };
          editor.picked(click(new Point(40, 40)));
          selected.add(editor.selected().size());
        });

    // then
    assertThat(selected).as("nothing selected either time").containsExactly(0, 0);
    assertThat(told).as("nothing to say").isEmpty();
  }

  @DisplayName("Take as both is land, then borders: two steps, undone one by one")
  @Test
  void takesBothAsTwoSteps() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final MapFiles before = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(click(new Point(40, 40)));
          editor.takeAsBoth();
        });
    final List<MapProject.Kind> strokes =
        project.drawnStrokes().stream().map(MapProject.Stroke::kind).toList();
    project.undo();
    final List<MapProject.Kind> afterOne =
        project.drawnStrokes().stream().map(MapProject.Stroke::kind).toList();
    final boolean landAfterOne = isLand(project, 40, 40);
    project.undo();

    // then
    assertThat(strokes)
        .as("land painted, then its outline drawn")
        .startsWith(MapProject.Kind.PAINTED)
        .contains(MapProject.Kind.DRAWN);
    assertThat(afterOne).as("one undo takes the borders").containsOnly(MapProject.Kind.PAINTED);
    assertThat(landAfterOne).as("and leaves the land").isTrue();
    assertThat(project.getFiles()).as("the second takes the land").isSameAs(before);
  }

  @DisplayName("An area too small for the lines is not drawn as borders, and says so")
  @Test
  void refusesTooSmallForLines() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final DrawEditor editor = givenTaking(project, new DrawEditor.Reference(10, 20, 200, 50, true));
    final List<String> told = givenTold(editor);
    final MapFiles before = project.getFiles();
    final List<Point> speck =
        List.of(
            new Point(200, 100),
            new Point(203, 100),
            new Point(203, 103),
            new Point(200, 103),
            new Point(200, 100));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.picked(new MapCanvas.Pick(speck, false));
          editor.takeAsBorders();
        });

    // then
    assertThat(told)
        .as("told")
        .containsExactly("! Not drawn: the selection is too small for lines this wide.");
    assertThat(project.getFiles()).as("no step").isSameAs(before);
  }

  private static MapCanvas.Pick click(final Point at) {
    return new MapCanvas.Pick(List.of(at), false);
  }

  private static List<String> givenTold(final DrawEditor editor) {
    final List<String> told = new ArrayList<>();
    editor.tell = told::add;
    return told;
  }

  /**
   * Draw taking from a 40 x 30 white reference with a square in a country's color at 10..19,
   * 5..14, lying where given; the areas found at once.
   */
  private DrawEditor givenTaking(final MapProject project, final DrawEditor.Reference at)
      throws Exception {
    final BufferedImage europe = new BufferedImage(40, 30, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = europe.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 40, 30);
    g.setColor(new Color(200, 120, 120));
    g.fillRect(10, 5, 10, 10);
    g.dispose();
    final Path file = folder.resolve("europe.png");
    ImageIO.write(europe, "png", file.toFile());
    final DrawEditor editor = givenDraw(project);
    editor.pickInBackground =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    SwingUtilities.invokeAndWait(
        () -> {
          editor.loadReference(file);
          project.editFiles(f -> f.withProperty(DrawEditor.Reference.KEY, at.text()));
          editor.startTaking();
        });
    return editor;
  }

  @DisplayName("From another map: picture and land, then borders and names; Done names them")
  @Test
  void copiesFromAnotherMap() throws Exception {
    // given land A and the sea zone Gulf of another map, at their own size: A at 70..150 x
    // 70..130, Gulf at 155..230
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final List<String> told = givenTold(editor);
    final OtherMap.Request request =
        givenCopyRequest(List.of("A", "Gulf"), Set.of(OtherMap.Part.values()));

    // when
    SwingUtilities.invokeAndWait(() -> editor.copyFrom(request));

    // then
    assertThat(told).as("said so").last().asString().isEqualTo("✓ 2 territories with borders and names");
    assertThat(pixel(project, 100, 100))
        .as("A's picture")
        .isEqualTo(OtherMapTest.A_COLOR.getRGB());
    assertThat(pixel(project, 200, 100))
        .as("Gulf's picture")
        .isEqualTo(OtherMapTest.GULF_COLOR.getRGB());
    assertThat(pixel(project, 30, 100)).as("the sheet beside stays").isEqualTo(SEA);
    assertThat(isLand(project, 100, 100)).as("A is land").isTrue();
    assertThat(isLand(project, 200, 100)).as("Gulf is sea").isFalse();
    assertThat(isLand(project, 215, 95)).as("the unticked island in Gulf is land").isTrue();
    assertThat(project.getFiles().nameHints())
        .as("a name each, of its kind")
        .extracting(MapFiles.NameHint::name, MapFiles.NameHint::surface)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple("A", Surface.LAND),
            org.assertj.core.groups.Tuple.tuple("Gulf", Surface.SEA));
    assertThat(labels(project)).as("no label, so nothing in the relief").isEmpty();
    final RedrawChoicesFound made = givenMadeTerritories(project);
    assertThat(made.choices().added().values())
        .as("Done's Make territories names the areas after them")
        .extracting(MapPicture.DetectedTerritory::name)
        .contains("A", "Gulf");
    while (project.canUndo()) {
      project.undo();
    }
    assertThat(project.getFiles().picture()).as("all undone").contains(before);
    assertThat(isLand(project, 100, 100)).as("no land left").isFalse();
  }

  @DisplayName(
      "Another map without coast or border lines, copied at 50, 100 and 200 %: Done makes each"
          + " copied land territory and sea zone, by its name")
  @ParameterizedTest(name = "{0} %")
  @org.junit.jupiter.params.provider.ValueSource(ints = {50, 100, 200})
  void copiesMapWithoutLines(final int percent) throws Exception {
    // given land L1 and L2 side by side, sea zones S1 and S2, and an island I in S2: only colors,
    // no line, onto a sheet of 900 x 400
    final OtherMap other = OtherMap.read(givenUnlinedMap(folder.resolve("unlined")), Optional.empty());
    final List<String> all = List.of("L1", "L2", "S1", "S2", "I");
    final MapProject project = givenSheetOf(new Dimension(900, 400));
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final List<String> told = givenTold(editor);

    // when
    SwingUtilities.invokeAndWait(
        () ->
            editor.copyFrom(
                new OtherMap.Request(
                    other,
                    all,
                    new OtherMap.Place(other.bounds(all), percent / 100.0, new Point(20, 20)),
                    Set.of(OtherMap.Part.values()))));
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    final Map<Boolean, List<String>> bySide =
        made.choices().added().values().stream()
            .collect(
                java.util.stream.Collectors.partitioningBy(
                    MapPicture.DetectedTerritory::water,
                    java.util.stream.Collectors.mapping(
                        MapPicture.DetectedTerritory::name,
                        java.util.stream.Collectors.toList())));
    assertThat(bySide.get(false)).as("the land, by its names").containsExactlyInAnyOrder("L1", "L2", "I");
    assertThat(bySide.get(true))
        .as("the sea zones by their names, and the sheet's sea around them")
        .contains("S1", "S2")
        .hasSize(3);
    assertThat(told).as("what came").containsExactly("✓ 5 territories with borders and names");
  }

  private MapProject givenSheetOf(final Dimension size) throws Exception {
    final BufferedImage sheet =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    g.dispose();
    return MapProject.newMap(
            "Sheet",
            sheet,
            new MapPicture.DetectedMap(size, List.of(), List.of()),
            List.of("Red"),
            folder.resolve("sheet"))
        .project();
  }

  /** A map whose picture has land and sea in colors only: no coast, no border line. */
  private static Path givenUnlinedMap(final Path root) throws Exception {
    final Path map = Files.createDirectories(root.resolve("map"));
    Files.writeString(
        root.resolve("map.yml"),
        "map_name: Unlined\ngames:\n- game_name: Unlined\n  file_name: games/unlined.xml\n");
    Files.createDirectories(root.resolve("games"));
    Files.writeString(
        root.resolve("games/unlined.xml"),
        "<game><map><territory name=\"L1\"/><territory name=\"L2\"/>"
            + "<territory water=\"true\" name=\"S1\"/><territory water=\"true\" name=\"S2\"/>"
            + "<territory name=\"I\"/></map></game>");
    Files.writeString(map.resolve("map.properties"), "map.width=400\nmap.height=100\n");
    final Map<String, List<Polygon>> outlines =
        Map.of(
            "L1", List.of(box(10, 10, 100, 90)),
            "L2", List.of(box(100, 10, 190, 90)),
            "S1", List.of(box(190, 10, 290, 90)),
            "S2", List.of(box(290, 10, 390, 90)),
            "I", List.of(box(330, 40, 350, 60)));
    org.triplea.util.PointFileReaderWriter.writeOneToManyPolygons(
        map.resolve(MapFiles.POLYGONS), outlines);
    final Map<String, Point> centers = new TreeMap<>();
    outlines.forEach(
        (name, polygons) -> {
          final java.awt.Rectangle r = polygons.getFirst().getBounds();
          centers.put(name, new Point((int) r.getCenterX(), (int) r.getCenterY()));
        });
    org.triplea.util.PointFileReaderWriter.writeOneToOne(map.resolve("centers.txt"), centers);
    final BufferedImage tile = new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = tile.createGraphics();
    g.setColor(OtherMapTest.GULF_COLOR);
    g.fillRect(0, 0, 512, 512);
    g.setColor(OtherMapTest.A_COLOR);
    g.fillRect(10, 10, 180, 80);
    g.fillRect(330, 40, 20, 20);
    g.dispose();
    Files.createDirectories(map.resolve("baseTiles"));
    for (int column = 0; column < 2; column++) {
      ImageIO.write(
          tile.getSubimage(column * 256, 0, 256, 256),
          "png",
          map.resolve("baseTiles/" + column + "_0.png").toFile());
    }
    return root;
  }

  private static Polygon box(final int left, final int top, final int right, final int bottom) {
    return new Polygon(
        new int[] {left, right, right, left}, new int[] {top, top, bottom, bottom}, 4);
  }

  @DisplayName("Draw's names are saved in draw/names.txt and read again")
  @Test
  void savesNameHints() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<MapFiles.NameHint> hints =
        List.of(
            new MapFiles.NameHint("Rome; old", new Point(10, 20), Surface.LAND),
            new MapFiles.NameHint("Sea Zone 1", new Point(30, 40), Surface.SEA));
    project.editFiles(f -> f.withNameHints(hints));

    // when
    project.save();
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());

    // then
    assertThat(opened.getFiles().nameHints()).as("read again, with their kind").isEqualTo(hints);
  }

  @DisplayName(
      "A folder with draw/territories.png and .txt of an earlier version opens; a save leaves them")
  @Test
  void oldPaintedTerritoriesStay() throws Exception {
    // given a saved drawing with the painted territories' files an earlier version wrote
    final MapProject project = givenBlankSheet();
    project.save();
    final Path draw = project.getFolder().orElseThrow().resolve("draw");
    java.nio.file.Files.createDirectories(draw);
    final Path list = draw.resolve("territories.txt");
    final Path pixels = draw.resolve("territories.png");
    java.nio.file.Files.writeString(list, "1;LAND;ff0000;Elba\n");
    javax.imageio.ImageIO.write(
        new BufferedImage(10, 10, BufferedImage.TYPE_USHORT_GRAY), "png", pixels.toFile());
    final byte[] listBefore = java.nio.file.Files.readAllBytes(list);
    final byte[] pixelsBefore = java.nio.file.Files.readAllBytes(pixels);

    // when
    final MapProject opened = MapProject.open(project.getXmlFile().orElseThrow());
    opened.editFiles(
        f -> f.withNameHints(List.of(new MapFiles.NameHint("Elba", new Point(10, 10), Surface.LAND))));
    opened.save();

    // then
    assertThat(opened.getFiles().nameHints()).as("opened and saved").hasSize(1);
    assertThat(java.nio.file.Files.readAllBytes(list)).as("the list left").isEqualTo(listBefore);
    assertThat(java.nio.file.Files.readAllBytes(pixels))
        .as("the pixels left")
        .isEqualTo(pixelsBefore);
  }

  @DisplayName("From another map: without memory for the borders too, nothing is laid in")
  @Test
  void copyNeedsRoomForItsBorders() throws Exception {
    // given 2 MB free on 300 x 200: enough for the picture's part, not for the borders after it,
    // 48 bytes a pixel
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final List<String> refused = new ArrayList<>();
    final OtherMap.Request request =
        givenCopyRequest(List.of("A", "Gulf"), Set.of(OtherMap.Part.values()));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.refuse = refused::add;
          editor.freeMemory = () -> 2_000_000L;
          editor.copyFrom(request);
        });

    // then
    assertThat(refused).as("said why").hasSize(1);
    assertThat(project.getFiles().picture())
        .as("no picture without its borders")
        .contains(before);
  }

  @DisplayName("From another map: a search for the areas that runs meanwhile keeps its memory")
  @Test
  void refusesCopyWhileAreasAreSearched() throws Exception {
    // given memory for the copy and its borders, and a search for the areas that does not end
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final List<String> refused = new ArrayList<>();
    final OtherMap.Request request =
        givenCopyRequest(List.of("A", "Gulf"), Set.of(OtherMap.Part.values()));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.refuse = refused::add;
          editor.findAreas = (work, done) -> {};
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.freeMemory = () -> 3_200_000L;
          editor.copyFrom(request);
        });

    // then
    assertThat(refused).as("the search keeps 42 bytes a pixel more").hasSize(1);
    assertThat(project.getFiles().picture())
        .as("no picture without its borders")
        .contains(before);
  }

  @DisplayName("From another map while a step shows the areas: no search before the borders")
  @Test
  void copiesWhileAreasAreShown() throws Exception {
    // given memory for the copy and its borders, not for a search for the areas beside them
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final List<String> told = givenTold(editor);
    final List<Runnable> searches = new ArrayList<>();
    final OtherMap.Request request =
        givenCopyRequest(List.of("A", "Gulf"), Set.of(OtherMap.Part.values()));

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.findAreas =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.findAreas = (work, done) -> searches.add(() -> {});
          editor.freeMemory = () -> 3_200_000L;
          editor.copyFrom(request);
        });

    // then
    assertThat(told)
        .as("the picture's step started no search that takes the borders' memory")
        .last()
        .isEqualTo("✓ 2 territories with borders and names");
    assertThat(searches).as("the areas are looked for once both are there").hasSize(1);
  }

  @DisplayName("A resize keeps a base map's lines and names: Done still makes each by its name")
  @Test
  void resizeKeepsLinesAndNames() throws Exception {
    // given A and B of a base map drawn on 300 x 200
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenGeo(project);
    final GeoData.Request request =
        givenGeoRequest(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]]",
            GeoData.Source.BUILT_IN);
    SwingUtilities.invokeAndWait(() -> editor.drawGeo(request));

    // when made twice as big
    final MapFiles from = project.getFiles();
    project.takeResized(from, from.resized(2), 2);
    final MapFiles resized = project.getFiles();
    resized.picture().ifPresent(p -> project.holdLand(p, MapPicture.landOf(p)));
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(project.getFiles().nameHints())
        .as("the names moved with the map")
        .extracting(MapFiles.NameHint::name, h -> h.at().x < 300)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple("A", true),
            org.assertj.core.groups.Tuple.tuple("B", false));
    assertThat(made.choices().added().values().stream().filter(t -> !t.water()))
        .as("Done makes A and B")
        .extracting(MapPicture.DetectedTerritory::name)
        .containsExactlyInAnyOrder("A", "B");
  }

  @DisplayName("From another map: none ticked, off the map, no memory, map changed: nothing")
  @Test
  void refusesCopies() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final List<String> told = givenTold(editor);
    final List<String> refused = new ArrayList<>();
    final OtherMap.Request all =
        givenCopyRequest(List.of("A", "Gulf"), Set.of(OtherMap.Part.values()));
    final OtherMap.Request offMap =
        new OtherMap.Request(
            all.from(),
            all.territories(),
            new OtherMap.Place(all.place().bounds(), 1, new Point(1000, 1000)),
            all.parts());
    final MapFiles held = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.copyFrom(
              new OtherMap.Request(all.from(), List.of(), all.place(), all.parts()));
          editor.copyFrom(offMap);
          editor.refuse = refused::add;
          editor.freeMemory = () -> 0;
          editor.copyFrom(all);
          editor.freeMemory = () -> Long.MAX_VALUE;
        });
    final boolean noStep = project.getFiles() == held;
    editor.copyInBackground =
        (work, done) -> {
          try {
            final MapFiles.TerritoryPicture read = work.call();
            project.editFiles(f -> f.withProperty("changed", "meanwhile"));
            done.accept(Optional.of(read));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    SwingUtilities.invokeAndWait(() -> editor.copyFrom(all));

    // then
    assertThat(told.get(0)).as("none ticked").contains("tick a territory");
    assertThat(told.get(1)).as("off the map").contains("off the map");
    assertThat(refused).as("no memory").singleElement().asString().contains("MB more");
    assertThat(noStep).as("nothing copied so far").isTrue();
    assertThat(told.getLast()).as("the map changed").contains("changed meanwhile");
    assertThat(project.getFiles().picture()).as("nothing copied").contains(before);
  }

  @DisplayName("A name goes to the smallest area around it: an enclave's is not its surrounder's")
  @Test
  void namesTheSmallestArea() throws Exception {
    // given a square at sea with a smaller one inside it, the name Inner in the smaller one and a
    // name cut to nothing in the bigger one
    final MapProject project = givenBlankSheet();
    project.drawBorders(
        List.of(givenSquareLine(60, 30, 240, 170), givenSquareLine(120, 80, 180, 120)));
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint("Inner", new Point(150, 100), Surface.SEA),
                    new MapFiles.NameHint("(none)", new Point(80, 50), Surface.SEA))));

    // when
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.choices().added().values())
        .as("the enclave named, the area around it not after it")
        .extracting(MapPicture.DetectedTerritory::name)
        .contains("Inner", "Sea Zone 1")
        .doesNotContain("Inner 2", "(none)");
  }

  @DisplayName("A land name inside a sea zone, eg an islet's, does not name the sea zone")
  @Test
  void landNameNamesNoSeaZone() throws Exception {
    // given a square at sea with the land name Malta inside
    final MapProject project = givenBlankSheet();
    project.drawBorders(List.of(givenSquareLine(60, 30, 240, 170)));
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(new MapFiles.NameHint("Malta", new Point(150, 100), Surface.LAND))));

    // when
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.choices().added().values())
        .as("the sea zone keeps a sea zone's name")
        .extracting(MapPicture.DetectedTerritory::name)
        .doesNotContain("Malta");
  }

  @DisplayName("A land name inside a lake still names the land around the lake")
  @Test
  void landNameInLakeNamesTheLand() throws Exception {
    // given land with a lake in its middle, and the land name Gondor in the lake
    final MapProject project = givenBlankSheet();
    project.paintSurface(
        List.of(new Point(100, 100), new Point(200, 100)), 100, Surface.LAND, COAST);
    project.paintSurface(
        List.of(new Point(145, 100), new Point(155, 100)), 24, Surface.SEA, COAST);
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(new MapFiles.NameHint("Gondor", new Point(150, 100), Surface.LAND))));

    // when
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.choices().added().values())
        .as("the land is named, the lake is not")
        .filteredOn(area -> area.name().equals("Gondor"))
        .singleElement()
        .matches(area -> !area.water(), "land");
  }

  @DisplayName("The same copied again elsewhere: lines at both places, its name moves, not doubled")
  @Test
  void keepsOneNameOfTwoCopies() throws Exception {
    // given Gulf copied at its size in the middle, then again near the top left corner
    final MapProject project = givenBlankSheet();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    project.holdLand(before, MapPicture.landOf(before));
    final DrawEditor editor = givenCopying(project);
    final OtherMap.Request first =
        givenCopyRequest(List.of("Gulf"), Set.of(OtherMap.Part.TERRITORIES));
    final OtherMap.Request second =
        new OtherMap.Request(
            first.from(),
            first.territories(),
            new OtherMap.Place(first.place().bounds(), 1, new Point(10, 10)),
            first.parts());

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.copyFrom(first);
          editor.copyFrom(second);
          editor.copyFrom(second);
        });
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(project.getFiles().nameHints())
        .as("one name, where it was copied last")
        .singleElement()
        .matches(h -> h.name().equals("Gulf") && h.at().x < 150, "Gulf at the second place");
    assertThat(made.choices().added().values())
        .as("Done names one Gulf; the other is numbered")
        .extracting(MapPicture.DetectedTerritory::name)
        .containsOnlyOnce("Gulf")
        .anyMatch(n -> n.startsWith("Sea Zone"));
  }

  private static MapProject.BorderLine givenSquareLine(
      final int left, final int top, final int right, final int bottom) {
    return new MapProject.BorderLine(
        List.of(
            new Point(left, top),
            new Point(right, top),
            new Point(right, bottom),
            new Point(left, bottom),
            new Point(left, top)),
        2,
        Color.BLACK);
  }

  @DisplayName("Make territories names an area after its name point, a taken name numbered")
  @Test
  void namesAreasAfterNamePoints() throws Exception {
    // given a closed border at sea with the name point "Red", the nation's name, inside
    final MapProject project = givenSquareAtSea();
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(new MapFiles.NameHint("Red", new Point(150, 100), Surface.SEA))));

    // when
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.choices().added().values())
        .as("named after the point, with a number as the nation has the name")
        .extracting(MapPicture.DetectedTerritory::name)
        .contains("Red 2");
  }

  @DisplayName("A label in the font that was Territory name names no area: labels are look only")
  @Test
  void labelsNameNothing() throws Exception {
    // given a closed border at sea with a Large label and a Sea label inside
    final MapProject project = givenSquareAtSea();
    project.setLabels(
        List.of(
            Labels.Text.of(new Point(150, 90), "Rome", Labels.Preset.LARGE_LABEL),
            Labels.Text.of(new Point(150, 110), "Mare", Labels.Preset.SEA_LABEL)));

    // when
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    assertThat(made.choices().added().values())
        .as("no area named after a label")
        .extracting(MapPicture.DetectedTerritory::name)
        .doesNotContain("Rome", "Mare");
  }

  private MapProject givenSquareAtSea() throws Exception {
    final MapProject project = givenBlankSheet();
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(
                new Point(100, 50),
                new Point(200, 50),
                new Point(200, 150),
                new Point(100, 150),
                new Point(100, 50)),
            2,
            Color.BLACK));
    return project;
  }

  @DisplayName(
      "Name territories: a click opens the area's name; Enter names it and goes on to the next"
          + " unnamed; a name replaces, an empty one removes, one in use is refused")
  @Test
  void namesTerritoriesByClicks() throws Exception {
    // given an island in two parts, step 2, Name territories chosen, the name fields asked kept
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<DrawAreas.Area> asked = new ArrayList<>();
    final List<List<String>> names = new ArrayList<>();
    final List<Optional<String>> refused = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseNames();
          editor.askAreaName = asked::add;
          editor.namesOverlay.clicked(new Point(130, 100));
          final DrawAreas.Area west = asked.getLast();
          editor.nameArea(west, "West");
          names.add(hintNames(project));
          final Optional<DrawAreas.Area> next = editor.nextUnnamed(west);
          next.ifPresent(a -> editor.nameArea(a, "East"));
          names.add(hintNames(project));
          refused.add(editor.whyNotName(areaShownAt(editor, 130, 100), "East"));
          editor.nameArea(areaShownAt(editor, 130, 100), "Far West");
          names.add(hintNames(project));
          editor.nameArea(areaShownAt(editor, 130, 100), "");
          names.add(hintNames(project));
          // a click at sea in step 2 asks nothing
          editor.namesOverlay.clicked(new Point(20, 20));
        });

    // then
    assertThat(asked).as("asked once, for the land clicked").hasSize(1);
    assertThat(names)
        .as("named, the next named, replaced, removed")
        .containsExactly(
            List.of("West"), List.of("West", "East"), List.of("East", "Far West"), List.of("East"));
    assertThat(refused).as("a name in use refused").allMatch(Optional::isPresent);
    assertThat(areaShownAt(editor, 170, 100).shown().name()).as("shown at once").isEqualTo("East");
  }

  @DisplayName(
      "The name field closed by a click beside it keeps what was typed, or says why not; Esc"
          + " drops it")
  @Test
  void nameFieldKeepsTypedName() throws Exception {
    org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless(), "the field shows in a window");
    // given an island in two parts in a window, Name territories chosen
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenAreas(givenDraw(project, map));
    final List<String> told = givenTold(editor);
    final javax.swing.JFrame frame = new javax.swing.JFrame();
    final List<List<String>> names = new ArrayList<>();
    try {
      // when the west's field closes as a click beside it would, the east's by Esc, then the
      // east's with the west's name by a click beside it
      SwingUtilities.invokeAndWait(
          () -> {
            frame.add(map);
            frame.setSize(600, 400);
            frame.setVisible(true);
            editor.chooseNames();
            final List<Point> clicks =
                List.of(new Point(130, 100), new Point(170, 100), new Point(170, 100));
            for (int i = 0; i < clicks.size(); i++) {
              final Point at = clicks.get(i);
              editor.namesOverlay.clicked(at);
              final javax.swing.JPopupMenu field =
                  (javax.swing.JPopupMenu)
                      javax.swing.MenuSelectionManager.defaultManager().getSelectedPath()[0];
              final JTextField words = (JTextField) field.getComponent(0);
              words.setText(i == 1 ? "East" : "West");
              if (i != 1) {
                field.setVisible(false);
              } else {
                words
                    .getActionForKeyStroke(
                        javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0))
                    .actionPerformed(null);
              }
              names.add(hintNames(project));
            }
          });
    } finally {
      SwingUtilities.invokeAndWait(frame::dispose);
    }

    // then
    assertThat(names)
        .as("West kept, East not, the second West not")
        .containsExactly(List.of("West"), List.of("West"), List.of("West"));
    assertThat(told)
        .as("the name not taken said")
        .containsExactly("! Not named \"West\": Another territory has that name.");
  }

  @DisplayName("A name just set is refused for another area also while the areas are looked for")
  @Test
  void nameJustSetIsTaken() throws Exception {
    // given an island in two parts, the west named, the search after it held back
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<Optional<String>> why = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawAreas.Area west = areaShownAt(editor, 130, 100);
          final DrawAreas.Area east = areaShownAt(editor, 170, 100);
          editor.findAreas = (work, done) -> {};
          editor.nameArea(west, "West");
          why.add(editor.whyNotName(east, "west"));
          why.add(editor.whyNotName(west, "West"));
          // renamed: its old name free at once
          editor.nameArea(west, "Castile");
          why.add(editor.whyNotName(east, "West"));
        });

    // then
    assertThat(why)
        .as("refused for the east, its own for the west; free once the west is renamed")
        .containsExactly(
            Optional.of("Another territory has that name"), Optional.empty(), Optional.empty());
  }

  private static List<String> hintNames(final MapProject project) {
    return project.getFiles().nameHints().stream().map(MapFiles.NameHint::name).toList();
  }

  @DisplayName("Another step closes the territory chosen and its Name field")
  @Test
  void stepDropsChosenArea() throws Exception {
    // given the island chosen in step 2
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<Boolean> nameOpen = new ArrayList<>();

    // when Sea zones is chosen
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseArea(areaShownAt(editor, 150, 100).shown().number());
          nameOpen.add(hasNameField(editor));
          editor.chooseStep(DrawEditor.Step.SEA_ZONES);
          nameOpen.add(hasNameField(editor));
        });

    // then
    assertThat(nameOpen).as("open in step 2, not in step 3").containsExactly(true, false);
  }

  private static boolean hasNameField(final DrawEditor editor) {
    return all(editor.page())
        .filter(JTextField.class::isInstance)
        .anyMatch(f -> "Territory name".equals(f.getAccessibleContext().getAccessibleName()));
  }

  @DisplayName("Step 5 says whether the sea is divided: a border on land does not, one at sea does")
  @Test
  void doneTellsSeaZones() throws Exception {
    // given an island of land with a border across it
    final MapProject project = givenBlankSheet();
    outlined(
        project,
        DrawEditor.Paint.LAND,
        DrawEditor.Tool.RECTANGLE,
        MapCanvas.rectangle(new Point(100, 60), new Point(200, 140)));
    project.drawBorder(
        new MapProject.BorderLine(
            List.of(new Point(150, 60), new Point(150, 140)), 2, Color.BLACK));
    final DrawEditor editor = givenDraw(project);
    final List<List<String>> seen = new ArrayList<>();

    // when step 5 shows, before and after a line across the sea
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseStep(DrawEditor.Step.DONE);
          seen.add(seaLines(editor));
          project.drawBorder(
              new MapProject.BorderLine(
                  List.of(new Point(0, 100), new Point(100, 100)), 2, Color.BLACK));
          seen.add(seaLines(editor));
        });

    // then
    assertThat(seen)
        .as("a hint to step 3 at first; ✓ once a line divides the sea, the list following it")
        .containsExactly(
            List.of("○ One sea zone: divide it in step 3"), List.of("✓ Sea divided into zones"));
  }

  private static List<String> seaLines(final DrawEditor editor) {
    return all(editor.page())
        .filter(JLabel.class::isInstance)
        .map(c -> ((JLabel) c).getText())
        .filter(t -> t != null && (t.startsWith("○ One sea") || t.startsWith("✓ Sea")))
        .toList();
  }

  @DisplayName("A picture held in the background brings the brush, though the page never showed")
  @Test
  void heldPictureBringsTheBrush() throws Exception {
    // given a saved sheet opened again, its picture only in tiles
    final MapProject saved = givenBlankSheet();
    saved.save();
    final MapProject project = MapProject.open(saved.getXmlFile().orElseThrow());
    final MapView map = new MapView(project, () -> {}, () -> {}, () -> {});
    final DrawEditor editor = givenDraw(project, map);
    final List<String> seen = new ArrayList<>();

    // when step 1 is chosen and the picture is held
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseStep(DrawEditor.Step.LAND_AND_SEA);
          seen.add(map.bannerText().orElse(""));
        });
    for (int i = 0; i < 100 && project.getFiles().picture().isEmpty(); i++) {
      Thread.sleep(50);
    }
    SwingUtilities.invokeAndWait(() -> seen.add(map.bannerText().orElse("")));

    // then
    assertThat(seen)
        .as("getting the picture ready, then the brush, without choosing the step again")
        .containsExactly(
            "Getting the map's picture ready to paint…",
            "Drag to paint land over the sea. The coast draws itself.");
  }

  private static void givenTypedName(final DrawEditor editor, final String name) {
    all(editor.page())
        .filter(JTextField.class::isInstance)
        .map(JTextField.class::cast)
        .filter(f -> "Name".equals(f.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow()
        .setText(name);
  }

  /** Draw copying from another map, its picture read at once. */
  private static DrawEditor givenCopying(final MapProject project) throws Exception {
    final DrawEditor editor = givenDraw(project);
    editor.findCells =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    editor.copyInBackground =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    return editor;
  }

  /** The territories of {@link OtherMapTest#givenOtherMap} at their own size on 300 x 200. */
  private OtherMap.Request givenCopyRequest(
      final List<String> territories, final Set<OtherMap.Part> parts) throws Exception {
    final OtherMap other =
        OtherMap.read(
            OtherMapTest.givenOtherMap(Files.createDirectories(folder.resolve("from"))),
            Optional.empty());
    return new OtherMap.Request(
        other,
        territories,
        OtherMap.Place.keepSize(other.bounds(territories), new Dimension(300, 200)),
        parts);
  }

  @DisplayName("A painted territory's name point lies deepest inside it, away from its edges")
  @Test
  void namePointLiesInside() {
    // given an L of number 1: a long thin bar and a square block
    final BufferedImage pixels = TerritoryLayer.newPixels(100, 100);
    for (int y = 0; y < 100; y++) {
      for (int x = 0; x < 100; x++) {
        if (y < 4 || x >= 50 && y >= 40 && y < 90) {
          pixels.getRaster().setSample(x, y, 0, 1);
        }
      }
    }
    final TerritoryLayer layer =
        new TerritoryLayer(
            Optional.of(pixels),
            List.of(new TerritoryLayer.Painted(1, "L", Surface.LAND)));

    // when
    final Point at = layer.deepest().get(1);

    // then
    assertThat(at.y).as("in the block, not the thin bar").isBetween(55, 75);
    assertThat(at.x).as("away from its sides").isBetween(65, 85);
  }

  /** The rectangle's corners, for a polygon. */
  private static List<Point> givenBox(
      final int left, final int top, final int right, final int bottom) {
    return List.of(
        new Point(left, top), new Point(right, top), new Point(right, bottom), new Point(left, bottom));
  }

  /** Draw finding the painted territories' borders at once. */
  private static DrawEditor givenDoneAtOnce(final DrawEditor editor) {
    editor.findCells =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    return editor;
  }



  private static MapProject.BorderLine givenLine(final int x, final int top, final int bottom) {
    return new MapProject.BorderLine(
        List.of(new Point(x, top), new Point(x, bottom)), 2, Color.BLACK);
  }

  /** Draw that finds the areas at once, its step 2 chosen. */
  private static DrawEditor givenAreas(final DrawEditor editor) throws Exception {
    editor.findAreas =
        (work, done) -> {
          try {
            done.accept(Optional.of(work.call()));
          } catch (final Exception e) {
            throw new IllegalStateException(e);
          }
        };
    // a search started before in the background ends first
    final boolean[] searching = {true};
    for (int i = 0; i < 100 && searching[0]; i++) {
      Thread.sleep(i == 0 ? 0 : 50);
      SwingUtilities.invokeAndWait(() -> searching[0] = editor.isFindingAreas());
    }
    SwingUtilities.invokeAndWait(() -> editor.chooseStep(DrawEditor.Step.TERRITORIES));
    return editor;
  }

  private static DrawAreas.Area areaShownAt(final DrawEditor editor, final int x, final int y) {
    return editor.areas().flatMap(a -> a.at(new Point(x, y))).orElseThrow();
  }

  private static List<String> territoryRows(final DrawEditor editor) {
    return all(editor.page())
        .filter(
            c ->
                c instanceof javax.swing.JToggleButton b
                    && !(b instanceof javax.swing.JCheckBox)
                    && b.getIcon() == null
                    && !b.getText().isEmpty())
        .map(c -> ((javax.swing.JToggleButton) c).getText())
        .filter(t -> !List.of("Land and sea", "Territories", "Sea zones", "Look", "Done").contains(t))
        .toList();
  }

  @DisplayName("A line across an island shows two territories at once; undo and the eraser join them")
  @Test
  void lineShowsTwoTerritories() throws Exception {
    // given an island, step 2 open
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<Long> counts = new ArrayList<>();
    final List<DrawAreas.Area> parts = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          counts.add(editor.areas().orElseThrow().count(Surface.LAND));
          project.drawBorder(givenLine(140, 75, 125));
          counts.add(editor.areas().orElseThrow().count(Surface.LAND));
          parts.add(areaShownAt(editor, 130, 100));
          parts.add(areaShownAt(editor, 170, 100));
          project.undo();
          counts.add(editor.areas().orElseThrow().count(Surface.LAND));
          project.redo();
          project.eraseBorders(List.of(new Point(140, 84), new Point(140, 116)), 6);
          counts.add(editor.areas().orElseThrow().count(Surface.LAND));
        });

    // then
    assertThat(counts)
        .as("one island, two by the line, one by undo, one once the line is erased")
        .containsExactly(1L, 2L, 1L, 1L);
    assertThat(parts.get(0)).as("two territories").isNotEqualTo(parts.get(1));
    assertThat(editor.areas().orElseThrow().at(new Point(140, 80)))
        .as("the areas meet on the line, no gap")
        .isPresent();
  }

  @DisplayName("Looking for the territories is no step and leaves nothing to save")
  @Test
  void areasChangeNothing() throws Exception {
    // given a saved drawing with a line
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    project.save();
    final MapFiles files = project.getFiles();
    final Object step = project.currentStep();

    // when
    final DrawEditor editor = givenAreas(givenDraw(project));

    // then
    assertThat(editor.areas()).as("found").isPresent();
    assertThat(project.getFiles()).as("the files as they were").isSameAs(files);
    assertThat(project.currentStep()).as("no undo step").isSameAs(step);
    assertThat(project.hasUnsavedChanges()).as("nothing to save").isFalse();
  }

  @DisplayName("The list names the territories as Done's dialog does: named and numbered")
  @Test
  void listNamesAsDoneDoes() throws Exception {
    // given an island with a line each side of its middle, its right named
    final MapProject project = givenBlankSheet();
    project.paintSurface(
        List.of(new Point(60, 100), new Point(240, 100)), 40, Surface.LAND, COAST);
    project.drawBorder(givenLine(110, 75, 125));
    project.drawBorder(givenLine(190, 75, 125));
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(150, 0), new Point(150, 79)), 2, Color.BLACK));
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint("Right", new Point(220, 100), Surface.LAND),
                    new MapFiles.NameHint("Ocean", new Point(10, 10), Surface.SEA))));
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<String> rows = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(() -> rows.addAll(territoryRows(editor)));
    final MapFiles drawn = project.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), project.doneRegion().orElseThrow());
    final Map<MapPicture.DetectedTerritory, MapPicture.DetectedTerritory> proposed =
        RedrawDialog.content(project, drawn, redrawn).choices().get().added();

    // then
    assertThat(rows)
        .as("in reading order, with their shares")
        .extracting(t -> t.split(" · ")[0])
        .contains("Right", "Territory 1", "Territory 2");
    assertThat(proposed).as("what Done lists").isNotEmpty();
    proposed.forEach(
        (area, named) ->
            assertThat(areaShownAt(editor, area.center().x, area.center().y).shown().name())
                .as("the area at " + area.center())
                .isEqualTo(named.name()));
  }

  @DisplayName("Naming a territory between lines sets a name point in it, as one step, then changes it")
  @Test
  void namesAreaBetweenLines() throws Exception {
    // given an island in two parts, the left one chosen in the list
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<List<MapFiles.NameHint>> hints = new ArrayList<>();
    final List<String> names = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseArea(areaShownAt(editor, 130, 100).shown().number());
          for (final String name : List.of("West", "Far West")) {
            all(editor.page())
                .filter(JTextField.class::isInstance)
                .map(JTextField.class::cast)
                .filter(
                    f ->
                        "Territory name".equals(f.getAccessibleContext().getAccessibleName()))
                .findFirst()
                .orElseThrow()
                .setText(name);
            editor.commit();
            hints.add(project.getFiles().nameHints());
            names.add(areaShownAt(editor, 130, 100).shown().name());
          }
          project.undo();
          hints.add(project.getFiles().nameHints());
        });

    // then
    assertThat(names).as("shown at once").containsExactly("West", "Far West");
    assertThat(hints.get(0))
        .as("one land name, inside the left part")
        .singleElement()
        .satisfies(h -> assertThat(h.at().x).isLessThan(150))
        .extracting(MapFiles.NameHint::surface)
        .isEqualTo(Surface.LAND);
    assertThat(hints.get(1))
        .as("replaced, not a second one")
        .extracting(MapFiles.NameHint::name)
        .containsExactly("Far West");
    assertThat(hints.get(2)).as("each name one step").isEqualTo(hints.get(0));
  }

  @DisplayName("Areas found while the map changed are dropped, the map as it is now searched")
  @Test
  void dropsAreasOfChangedMap() throws Exception {
    // given Draw whose searches end when the test says
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor = givenDraw(project);
    final List<Runnable> searches = new ArrayList<>();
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
    final List<Optional<Long>> counts = new ArrayList<>();
    final List<Integer> started = new ArrayList<>();

    // when two lines are drawn while the first search runs
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          project.drawBorder(givenLine(140, 75, 125));
          project.drawBorder(givenLine(160, 75, 125));
          started.add(searches.size());
          searches.get(0).run();
          counts.add(editor.areas().map(a -> a.count(Surface.LAND)));
          started.add(searches.size());
          searches.get(1).run();
          counts.add(editor.areas().map(a -> a.count(Surface.LAND)));
          editor.close();
          project.undo();
          started.add(searches.size());
        });

    // then
    assertThat(started).as("one at a time, one more for both lines, none once closed")
        .containsExactly(1, 2, 2);
    assertThat(counts)
        .as("the first dropped, the second with both lines")
        .containsExactly(Optional.empty(), Optional.of(3L));
  }

  @DisplayName("Without memory the panel says calmly that territories do not show; drawing goes on")
  @Test
  void noRoomForAreas() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    final DrawEditor editor = givenDraw(project);
    editor.freeMemory = () -> 0;
    final List<String> refused = new ArrayList<>();
    editor.refuse = refused::add;

    // when
    givenAreas(editor);
    SwingUtilities.invokeAndWait(
        () -> {
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE);
          editor.drawn(List.of(new Point(150, 80), new Point(150, 120)));
        });

    // then
    assertThat(editor.areas()).as("none").isEmpty();
    assertThat(refused).as("no dialog").isEmpty();
    assertThat(project.drawnStrokes()).as("the line drawn").hasSize(2);
    assertThat(
            all(editor.page())
                .filter(c -> c instanceof JLabel && c.isVisible())
                .map(c -> ((JLabel) c).getText()))
        .as("said in the panel")
        .contains("Too big to show every territory now: Done finds them.");
  }

  @DisplayName("On a picture drawn in place a line and its undo are followed too")
  @Test
  void areasOfPictureDrawnInPlace() throws Exception {
    // given a picture over the lowered limit, so lines go into the picture held itself
    final long usual = MapFiles.setUndoPictureLimit(1000);
    try {
      final MapProject project = givenBlankSheet();
      givenIsland(project);
      final DrawEditor editor = givenDraw(project);
      editor.freeMemory = () -> Long.MAX_VALUE;
      givenAreas(editor);
      final List<Long> counts = new ArrayList<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            project.drawBorder(givenLine(140, 75, 125));
            counts.add(editor.areas().orElseThrow().count(Surface.LAND));
            project.undo();
            counts.add(editor.areas().orElseThrow().count(Surface.LAND));
          });

      // then
      assertThat(counts).as("two by the line, one again").containsExactly(2L, 1L);
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  /** The color shown at the point of the map. */
  private static int shownAt(final MapCanvas canvas, final int x, final int y) {
    canvas.setSize(canvas.getPreferredSize());
    final double zoom = canvas.getWidth() / 300.0;
    final BufferedImage image =
        new BufferedImage(canvas.getWidth(), canvas.getHeight(), BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    canvas.paint(g);
    g.dispose();
    return image.getRGB((int) (x * zoom), (int) (y * zoom));
  }

  private static JTextField territoryName(final DrawEditor editor) {
    return territoryNames(editor).findFirst().orElseThrow();
  }

  private static Stream<JTextField> territoryNames(final DrawEditor editor) {
    return all(editor.page())
        .filter(JTextField.class::isInstance)
        .map(JTextField.class::cast)
        .filter(f -> "Territory name".equals(f.getAccessibleContext().getAccessibleName()));
  }

  @DisplayName("A name corrected while the areas are looked for replaces the one typed before")
  @Test
  void correctsNameWhileSearching() throws Exception {
    // given an island's left part chosen, and then no search ending
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    final DrawEditor editor = givenAreas(givenDraw(project));
    final List<String> shown = new ArrayList<>();

    // when Spain is typed, then Castile
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseArea(areaShownAt(editor, 130, 100).shown().number());
          editor.findAreas = (work, done) -> {};
          territoryName(editor).setText("Spain");
          editor.commit();
          shown.add(territoryName(editor).getText());
          territoryName(editor).setText("Castile");
          editor.commit();
        });

    // then
    assertThat(shown).as("the field keeps what was typed").containsExactly("Spain");
    assertThat(project.getFiles().nameHints())
        .as("one name point, corrected")
        .extracting(MapFiles.NameHint::name)
        .containsExactly("Castile");
  }

  @DisplayName(
      "Draw a map's grid start: lines and names A1, A2… in the picture, no territories; Done makes"
          + " a territory per cell with its name")
  @Test
  void gridStartIsLinesAndNames() throws Exception {
    // given Draw a map with a grid of hexagons 100 px wide on 600 x 400
    final NewMapWizard wizard = NewMapWizard.toDraw(folder, created -> {});
    wizard.name.setText("Hexes");
    wizard.grid.doClick();
    wizard.sheetWidth.setText("600");
    wizard.sheetHeight.setText("400");
    wizard.gridChoice.setPattern(TerritoryGrid.Pattern.HEX_ROWS);
    wizard.gridChoice.setCellWidth(100);

    // when
    final MapProject project = wizard.making().call().project();
    final BufferedImage sheet = project.getFiles().picture().orElseThrow();
    project.holdLand(sheet, MapPicture.landOf(sheet));
    final RedrawChoicesFound made = givenMadeTerritories(project);

    // then
    final List<String> names = hintNames(project);
    assertThat(project.getFiles().hasOutlines()).as("no territories yet").isFalse();
    assertThat(project.hasUnsavedChanges()).as("saved so").isFalse();
    assertThat(names).as("a name per cell").contains("A1", "A2", "B2").doesNotHaveDuplicates();
    assertThat(made.choices().added().values())
        .as("Done makes a territory per named cell, by its name")
        .extracting(MapPicture.DetectedTerritory::name)
        .containsAll(names);
    assertThat(made.choices().added().values().stream().filter(t -> !t.water()))
        .as("and no other")
        .hasSize(names.size());
  }

  @DisplayName("A name still typed is taken before a drag of Move borders")
  @Test
  void movingBordersTakesTypedName() throws Exception {
    // given the left part's name typed, not yet entered
    final MapProject project = givenBlankSheet();
    givenIsland(project);
    project.drawBorder(givenLine(150, 75, 125));
    final DrawEditor editor = givenAreas(givenDraw(project));

    // when the border is dragged
    SwingUtilities.invokeAndWait(
        () -> {
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.MOVE);
          editor.chooseMoveSize(60);
          editor.chooseArea(areaShownAt(editor, 130, 100).shown().number());
          territoryName(editor).setText("West");
          editor.bordersMoved(List.of(new Point(150, 100), new Point(158, 100)));
        });

    // then
    assertThat(areaShownAt(editor, 130, 100).shown().name()).as("named").isEqualTo("West");
    assertThat(areaShownAt(editor, 154, 100).shown().name())
        .as("and the border moved")
        .isEqualTo("West");
  }

}
