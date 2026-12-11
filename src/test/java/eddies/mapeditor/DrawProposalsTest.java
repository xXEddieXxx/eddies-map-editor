package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.DefaultButtonModel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Draw's Fill and Grid show what they would make over the map first, and Place points keeps the
 * step's tools.
 */
class DrawProposalsTest {
  private static final Dimension SIZE = new Dimension(300, 200);
  private static final MapPicture.LineStyle COAST = new MapPicture.LineStyle(2, Color.BLACK);
  private static final Point AT_SEA = new Point(50, 50);

  @TempDir Path folder;

  private MapView map;

  /** A sheet of sea with an island of land about 120 x 80 in its middle, saved. */
  private MapProject givenIsland() throws Exception {
    final BufferedImage sheet =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.dispose();
    final MapProject project =
        MapProject.newMap(
                "Proposed",
                sheet,
                new MapPicture.DetectedMap(SIZE, List.of(), List.of()),
                List.of("Red"),
                folder)
            .project();
    project.paintArea(new Rectangle(90, 60, 120, 80), Surface.LAND, COAST);
    return project;
  }

  /** Draw on the step, shown on its map, what it finds in the background found at once. */
  private DrawEditor givenDraw(final MapProject project, final DrawEditor.Step step)
      throws Exception {
    final DrawEditor[] editor = new DrawEditor[1];
    SwingUtilities.invokeAndWait(
        () -> {
          map = new MapView(project, () -> {}, () -> {}, () -> {});
          editor[0] =
              new DrawEditor(
                  project,
                  map,
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor[0].findCells =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor[0].chooseStep(step);
        });
    return editor[0];
  }

  private static Stream<Component> all(final Component root) {
    return root instanceof Container container
        ? Stream.concat(
            Stream.of(root), Stream.of(container.getComponents()).flatMap(DrawProposalsTest::all))
        : Stream.of(root);
  }

  private static List<String> shownButtons(final Component root) {
    return all(root)
        .filter(AbstractButton.class::isInstance)
        .filter(Component::isVisible)
        .map(b -> String.valueOf(b.getAccessibleContext().getAccessibleName()))
        .toList();
  }

  @DisplayName(
      "Grid is in steps 2 and 3 alike: its tile under Place points, its options open in place"
          + " and in view, Where starts at the step's side with the others offered, and the"
          + " preview counts that side's cells")
  @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
  @org.junit.jupiter.params.provider.EnumSource(
      value = DrawEditor.Step.class,
      names = {"TERRITORIES", "SEA_ZONES"})
  void gridIsInBothSteps(final DrawEditor.Step step) throws Exception {
    org.junit.jupiter.api.Assumptions.assumeFalse(
        java.awt.GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given an island in the sea, Draw in a low window
    final MapProject project = givenIsland();
    final DrawEditor editor = givenDraw(project, step);
    final List<Object> seen = new ArrayList<>();
    final javax.swing.JFrame[] frame = new javax.swing.JFrame[1];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          frame[0] = new javax.swing.JFrame();
          frame[0].add(editor.page());
          frame[0].pack();
          frame[0].setSize(380, 360);
          frame[0].validate();
          final List<String> tiles = shownButtons(editor.page());
          seen.add(
              tiles.indexOf("Place points") >= 0
                  && tiles.indexOf("Place points") < tiles.indexOf("Grid")
                  && tiles.indexOf("Grid") < tiles.indexOf("Show on map"));
          all(editor.page())
              .filter(AbstractButton.class::isInstance)
              .map(AbstractButton.class::cast)
              .filter(b -> "Grid".equals(b.getAccessibleContext().getAccessibleName()))
              .findFirst()
              .orElseThrow()
              .doClick();
        });
    // the options are brought into view once they are laid out
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(
        () -> {
          seen.add(editor.proposedGrid().isPresent());
          final List<javax.swing.JRadioButton> where =
              all(editor.page())
                  .filter(javax.swing.JRadioButton.class::isInstance)
                  .map(javax.swing.JRadioButton.class::cast)
                  .filter(b -> List.of("Land only", "Sea only", "Everywhere").contains(b.getText()))
                  .toList();
          seen.add(where.stream().map(AbstractButton::getText).toList());
          seen.add(
              where.stream().filter(AbstractButton::isSelected).map(AbstractButton::getText).toList());
          final javax.swing.JViewport view = ((javax.swing.JScrollPane) editor.page()).getViewport();
          seen.add(
              view.getViewRect()
                  .intersects(
                      SwingUtilities.convertRectangle(
                          where.getFirst().getParent(),
                          where.getFirst().getBounds(),
                          view.getView())));
          seen.add(map.bannerText().orElse(""));
          frame[0].dispose();
        });

    // then
    final boolean land = step == DrawEditor.Step.TERRITORIES;
    assertThat(seen.subList(0, 5))
        .as("the tile after Place points, before the list; options open; the three sides offered,"
            + " the step's chosen; the options in view of the low panel")
        .containsExactly(
            true,
            true,
            List.of("Land only", "Sea only", "Everywhere"),
            List.of(land ? "Land only" : "Sea only"),
            true);
    assertThat((String) seen.get(5))
        .as("the preview counts the step's side")
        .matches(
            "About [1-9]\\d* "
                + (land ? "territor(y|ies)" : "sea zones?")
                + "\\. Change the grid in the panel, then Apply\\.");
  }

  @DisplayName(
      "A grid for land on a sheet that is all sea shows no cell: the pill says why and the two"
          + " ways on, Apply is off; Everywhere counts the sea")
  @Test
  void gridWithoutItsSideSaysSo() throws Exception {
    // given a sheet without land, step 2
    final MapProject project =
        MapProject.newMap(
                "Sea",
                seaSheet(),
                new MapPicture.DetectedMap(SIZE, List.of(), List.of()),
                List.of("Red"),
                folder.resolve("sea"))
            .project();
    final DrawEditor editor = givenDraw(project, DrawEditor.Step.TERRITORIES);
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.proposeGrid();
          seen.add(map.bannerText().orElse(""));
          seen.add(
              all(map)
                  .filter(AbstractButton.class::isInstance)
                  .map(AbstractButton.class::cast)
                  .filter(b -> "Apply".equals(b.getText()))
                  .anyMatch(Component::isEnabled));
          editor.chooseGridSide(Optional.empty());
          seen.add(map.bannerText().orElse("").startsWith("About "));
        });

    // then
    assertThat(seen)
        .as("why nothing shows and where to go; Apply off; Everywhere has cells")
        .containsExactly(DrawEditor.noRoomForGrid(Surface.LAND), false, true);
  }

  private static BufferedImage seaSheet() {
    final BufferedImage sheet =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final java.awt.Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.dispose();
    return sheet;
  }

  @DisplayName(
      "Fill sea shows the sea zones it would make with their count and draws nothing; Apply"
          + " draws them with their points as one step and ends the preview and the points")
  @Test
  void fillIsPreviewedThenAppliedAsOneStep() throws Exception {
    // given
    final MapProject project = givenIsland();
    final DrawEditor editor = givenDraw(project, DrawEditor.Step.SEA_ZONES);
    SwingUtilities.invokeAndWait(
        () -> {
          editor.choosePoints();
          editor.addPoint(AT_SEA);
          editor.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE);
          editor.chooseCellSize(60);
        });
    final MapFiles before = project.getFiles();
    final Object step = project.currentStep();
    final List<Object> previewed = new ArrayList<>();
    final List<Object> applied = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.proposeFill(Surface.SEA);
          final List<Point> proposed = editor.proposedPoints();
          previewed.add(map.bannerBadge().orElseThrow().getText());
          previewed.add(
              map.bannerText()
                  .orElse("")
                  .equals(
                      "About "
                          + (proposed.size() + 1)
                          + " sea zones. One comes around each point. Change Cell size in the"
                          + " panel, then Apply."));
          previewed.add(map.bannerButton().map(AbstractButton::getText));
          previewed.add(project.getFiles() == before);
          previewed.add(editor.chosenMode());
          editor.applyProposal();
          applied.add(editor.points().size() == proposed.size() + 1);
          applied.add(editor.points().containsAll(proposed));
          applied.add(project.getFiles().picture().equals(before.picture()));
          applied.add(editor.proposedPoints().isEmpty());
          applied.add(editor.chosenMode());
          project.undo();
          applied.add(project.currentStep() == step);
          applied.add(editor.points());
        });

    // then
    assertThat(previewed)
        .as("the pill counts the zones, its way out is Cancel; the map is as it was, in points mode")
        .containsExactly(
            "Previews sea zones", true, Optional.of("Cancel"), true, DrawEditor.Mode.POINTS);
    assertThat(applied)
        .as("Apply: the points are the map's, the borders drawn, no preview, the tools again; one"
            + " undo takes all of it back")
        .containsExactly(
            true, true, false, true, DrawEditor.Mode.PAINT, true, List.of(AT_SEA));
  }

  @DisplayName(
      "Cell size changes Fill's preview at once without a step; Cancel leaves the map exactly as"
          + " it was, in the mode it came from")
  @Test
  void cellSizeChangesThePreviewAndCancelChangesNothing() throws Exception {
    // given
    final MapProject project = givenIsland();
    final DrawEditor editor = givenDraw(project, DrawEditor.Step.SEA_ZONES);
    final MapFiles before = project.getFiles();
    final List<Integer> proposed = new ArrayList<>();
    final List<String> said = new ArrayList<>();
    final List<Object> after = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.chooseCellSize(80);
          editor.proposeFill(Surface.SEA);
          proposed.add(editor.proposedPoints().size());
          said.add(map.bannerText().orElse(""));
          editor.chooseCellSize(40);
          proposed.add(editor.proposedPoints().size());
          said.add(map.bannerText().orElse(""));
          after.add(project.getFiles() == before);
          map.bannerButton().orElseThrow().doClick();
          after.add(project.getFiles() == before);
          after.add(project.canUndo() && project.currentStep() != null);
          after.add(editor.proposedPoints().isEmpty());
          after.add(editor.chosenMode());
          after.add(editor.points());
        });

    // then
    assertThat(proposed.get(1)).as("smaller cells, more zones").isGreaterThan(2 * proposed.get(0));
    assertThat(said)
        .as("the count follows")
        .containsExactly(
            "About " + proposed.get(0) + " sea zones. One comes around each point. Change Cell"
                + " size in the panel, then Apply.",
            "About " + proposed.get(1) + " sea zones. One comes around each point. Change Cell"
                + " size in the panel, then Apply.");
    assertThat(after)
        .as("no step while previewing nor by Cancel; back at the step's tool, no points")
        .containsExactly(true, true, true, true, DrawEditor.Mode.PAINT, List.of());
  }

  @DisplayName(
      "Grid opens its choices in the panel and shows the grid they give with its count; each"
          + " choice changes the preview, none the map, until Apply draws it as one step")
  @Test
  void gridIsPreviewedWithItsChoices() throws Exception {
    // given
    final MapProject project = givenIsland();
    final DrawEditor editor = givenDraw(project, DrawEditor.Step.TERRITORIES);
    final MapFiles before = project.getFiles();
    final Object step = project.currentStep();
    final List<String> said = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.proposeGrid();
          final GridChoice grid = editor.proposedGrid().orElseThrow();
          seen.add(shownButtons(editor.page()).containsAll(List.of("Squares", "Land only")));
          grid.setCellWidth(60);
          said.add(map.bannerText().orElse(""));
          grid.setCellWidth(30);
          said.add(map.bannerText().orElse(""));
          editor.chooseGridSide(Optional.empty());
          said.add(map.bannerText().orElse(""));
          grid.setColumns(1);
          said.add(map.bannerText().orElse(""));
          seen.add(shownButtons(map).contains("Apply"));
          seen.add(
              all(map)
                  .filter(AbstractButton.class::isInstance)
                  .map(AbstractButton.class::cast)
                  .filter(b -> "Apply".equals(b.getText()))
                  .anyMatch(Component::isEnabled));
          seen.add(project.getFiles() == before);
          grid.setCellWidth(30);
          editor.chooseGridSide(Optional.of(Surface.LAND));
          editor.applyProposal();
          seen.add(project.getFiles().picture().equals(before.picture()));
          seen.add(editor.proposedGrid().isPresent());
          seen.add(shownButtons(editor.page()).contains("Squares"));
          seen.add(editor.chosenMode());
          project.undo();
          seen.add(project.currentStep() == step);
        });

    // then
    assertThat(said.get(0))
        .as("the island's cells counted")
        .matches("About \\d+ territories\\. Change the grid in the panel, then Apply\\.");
    assertThat(count(said.get(1)))
        .as("cells half as wide: about four times as many")
        .isGreaterThan(2 * count(said.get(0)));
    assertThat(said.get(2))
        .as("everywhere: both sides counted")
        .matches("About \\d+ territories and \\d+ sea zones\\. Change the grid.*");
    assertThat(said.get(3)).as("a grid of one cell is said, not counted").contains("too few");
    assertThat(seen)
        .as("the choices in the panel; Apply off for a grid that is none; no step until Apply,"
            + " which draws, closes the choices and goes back to the tools; one undo")
        .containsExactly(true, true, false, true, false, false, false, DrawEditor.Mode.PAINT, true);
  }

  private static int count(final String said) {
    return Integer.parseInt(said.replaceFirst("About (\\d+) .*", "$1"));
  }

  @DisplayName(
      "With Place points the step's tools stay above the map, none chosen; choosing one leaves"
          + " the points, which stay the map's")
  @Test
  void toolsStayWithPlacePoints() throws Exception {
    // given
    final MapProject project = givenIsland();
    final DrawEditor editor = givenDraw(project, DrawEditor.Step.TERRITORIES);
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.choosePoints();
          editor.addPoint(new Point(120, 100));
          final List<JToggleButton> tools =
              all(map)
                  .filter(JToggleButton.class::isInstance)
                  .map(JToggleButton.class::cast)
                  .filter(b -> b.isVisible() && b.getIcon() instanceof MakerIcon)
                  .toList();
          seen.add(
              tools.stream().map(b -> b.getAccessibleContext().getAccessibleName()).toList());
          seen.add(tools.stream().noneMatch(AbstractButton::isSelected));
          tools.stream()
              .filter(b -> "Line".equals(b.getAccessibleContext().getAccessibleName()))
              .findFirst()
              .orElseThrow()
              .doClick();
          seen.add(editor.chosenMode());
          seen.add(editor.points());
        });

    // then
    assertThat(seen)
        .as("all of step 2's tools, none chosen; Line leaves points mode and keeps the point")
        .containsExactly(
            List.of(
                "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser",
                "Move borders", "Join", "Name territories"),
            true,
            DrawEditor.Mode.PAINT,
            List.of(new Point(120, 100)));
  }

  @DisplayName(
      "Draw these borders ends the points: the tools paint again; Place points brings the points"
          + " back")
  @Test
  void drawnBordersEndThePoints() throws Exception {
    // given
    final MapProject project = givenIsland();
    final DrawEditor editor = givenDraw(project, DrawEditor.Step.TERRITORIES);
    final List<Point> points = List.of(new Point(120, 100), new Point(180, 100));
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.choosePoints();
          points.forEach(editor::addPoint);
          editor.drawPoints();
          seen.add(project.getFiles().picture().orElseThrow() != before);
          seen.add(editor.chosenMode());
          seen.add(map.bannerBadge().orElseThrow().getText());
          editor.choosePoints();
          seen.add(editor.chosenMode());
          seen.add(editor.points());
        });

    // then
    assertThat(seen)
        .as("drawn; the step's tool again; the points still there when asked for")
        .containsExactly(
            true, DrawEditor.Mode.PAINT, "Draws borders", DrawEditor.Mode.POINTS, points);
  }
}
