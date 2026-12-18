package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.util.PointFileReaderWriter;

/** Places chosen together on the map, by a box or Shift+click, and moved as one. */
final class PlacesChoiceTest {
  private static final String LAND = "Territory 1";
  private static final int SHIFT = InputEvent.SHIFT_DOWN_MASK;
  @TempDir Path maps;

  private static MapProject givenProject() {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  /** The project's canvas, painted once, showing these kinds on every territory. */
  private static MapCanvas givenCanvasShowing(final MapProject project, final Enum<?>... kinds) {
    final MapCanvas canvas = new MapCanvas(project);
    canvas.setSize(400, 300);
    canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
    MapCanvas.ShownPlaces shown = MapCanvas.ShownPlaces.NONE;
    for (final Enum<?> kind : kinds) {
      shown = shown.with(kind);
    }
    canvas.showPlaces(shown);
    // an opened map's tiles would be read in the background, past the end of the test, and its
    // folder then not deleted
    canvas.hidePicture();
    // a paint takes the unit size the places are drawn in
    final Graphics2D g = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB).createGraphics();
    canvas.paint(g);
    g.dispose();
    return canvas;
  }

  private static void mouse(
      final MapCanvas canvas, final int id, final Point at, final int modifiers) {
    canvas.dispatchEvent(
        new MouseEvent(
            canvas,
            id,
            System.currentTimeMillis(),
            InputEvent.BUTTON1_DOWN_MASK | modifiers,
            at.x,
            at.y,
            at.x,
            at.y,
            1,
            false,
            MouseEvent.BUTTON1));
  }

  private static void drag(
      final MapCanvas canvas, final Point from, final Point to, final int modifiers) {
    mouse(canvas, MouseEvent.MOUSE_PRESSED, from, modifiers);
    mouse(canvas, MouseEvent.MOUSE_DRAGGED, to, modifiers);
    mouse(canvas, MouseEvent.MOUSE_RELEASED, to, modifiers);
  }

  /** A box drawn with Shift around the whole map, from just outside it. */
  private static void givenAllChosen(final MapCanvas canvas, final MapProject project) {
    final Dimension size = project.getFiles().size();
    final double z = canvas.getZoom();
    drag(
        canvas,
        new Point(-5, -5),
        new Point((int) (size.width * z) + 5, (int) (size.height * z) + 5),
        SHIFT);
  }

  private static Point onScreen(final MapCanvas canvas, final Point onMap) {
    return new Point((int) (onMap.x * canvas.getZoom()), (int) (onMap.y * canvas.getZoom()));
  }

  /** A point on the screen in the territory with no place under it. */
  private static Point givenFreePointIn(final MapCanvas canvas, final String territory) {
    for (int y = 0; y < 300; y += 3) {
      for (int x = 0; x < 400; x += 3) {
        final Point at = new Point(x, y);
        final MouseEvent over =
            new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0, 0, x, y, 0, false);
        if (territory.equals(canvas.getToolTipText(over))) {
          return at;
        }
      }
    }
    throw new IllegalStateException("no free point in " + territory);
  }

  private static List<Point> moved(final List<Point> points, final int dx, final int dy) {
    return points.stream().map(p -> new Point(p.x + dx, p.y + dy)).toList();
  }

  private static List<Point> allNamePlaces(final MapProject project) {
    return project.getFiles().polygons().keySet().stream()
        .map(
            territory ->
                project
                    .getFiles()
                    .markerPlace(project.game(), MapFiles.Marker.NAME, territory))
        .toList();
  }

  private static List<Point> allUnitPlaces(final MapProject project) {
    return project.getFiles().polygons().keySet().stream()
        .flatMap(territory -> project.getFiles().unitPlaces(territory).stream())
        .toList();
  }

  @DisplayName("A box drawn with Shift chooses the places in it, of the kinds shown only")
  @Test
  void boxChoosesShownPlacesInside() throws Exception {
    // given
    final MapProject project = givenProject();
    final List<List<Point>> chosen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowing(project, MapCanvas.PlaceKind.CENTERS);
          givenAllChosen(canvas, project);
          chosen.add(canvas.chosenPlaces());
          // a small box around one center, after Esc
          canvas.getActionMap().get("escape").actionPerformed(new ActionEvent(canvas, 0, ""));
          chosen.add(canvas.chosenPlaces());
          final Point center = onScreen(canvas, project.getFiles().centers().get(LAND));
          drag(
              canvas,
              new Point(center.x - 12, center.y - 12),
              new Point(center.x + 12, center.y + 12),
              SHIFT);
          chosen.add(canvas.chosenPlaces());
        });

    // then
    assertThat(project.getFiles().polygons().size()).as("a map of several").isGreaterThan(1);
    assertThat(chosen.get(0))
        .as("every center, and no unit place or name: those are not shown")
        .containsExactlyInAnyOrderElementsOf(project.getFiles().centers().values());
    assertThat(chosen.get(1)).as("Esc lets them go").isEmpty();
    assertThat(chosen.get(2))
        .as("only the center inside the small box")
        .containsExactly(project.getFiles().centers().get(LAND));
    assertThat(project.canUndo()).as("choosing is no step").isEqualTo(givenProject().canUndo());
  }

  @DisplayName("Dragging one chosen place moves all of them, as one step; an undo gives all back")
  @Test
  void dragMovesAllChosenAsOneStep() throws Exception {
    // given
    final MapProject project = givenProject();
    final MapFiles before = project.getFiles();
    final List<Point> units = allUnitPlaces(project);
    final List<Point> centers = List.copyOf(before.centers().values());
    final List<Point> names = allNamePlaces(project);
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas =
              givenCanvasShowing(
                  project,
                  MapCanvas.PlaceKind.UNITS,
                  MapCanvas.PlaceKind.CENTERS,
                  MapFiles.Marker.NAME);
          givenAllChosen(canvas, project);
          final double z = canvas.getZoom();
          final Point unit = before.unitPlaces(LAND).getFirst();
          final Point onUnit = new Point((int) (unit.x * z) + 3, (int) (unit.y * z) + 3);
          drag(canvas, onUnit, new Point(onUnit.x + 10, onUnit.y + 6), 0);
          final int dx = (int) Math.round(10 / z);
          final int dy = (int) Math.round(6 / z);
          seen.add(allUnitPlaces(project).equals(moved(units, dx, dy)));
          seen.add(
              List.copyOf(project.getFiles().centers().values()).equals(moved(centers, dx, dy)));
          seen.add(allNamePlaces(project).equals(moved(names, dx, dy)));
          seen.add(canvas.chosenPlaces().size());
          project.undo();
          seen.add(project.getFiles() == before);
          seen.add(canvas.chosenPlaces().size());
        });

    // then
    assertThat(seen)
        .as(
            "every unit place, center and name moved, all still chosen; one undo gives the"
                + " files back, and nothing stays chosen")
        .containsExactly(
            true, true, true, units.size() + centers.size() + names.size(), true, 0);
    assertThat(names).as("every territory shows a name").hasSameSizeAs(centers);
  }

  @DisplayName("The arrow keys move all chosen places a pixel, with Shift ten")
  @Test
  void arrowKeysMoveAllChosen() throws Exception {
    // given
    final MapProject project = givenProject();
    final List<Point> centers = List.copyOf(project.getFiles().centers().values());
    final List<Boolean> enabled = new ArrayList<>();
    final List<List<Point>> chosen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowing(project, MapCanvas.PlaceKind.CENTERS);
          final var right = canvas.getActionMap().get("nudgeRight");
          canvas.dispatchEvent(
              new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0, 0, 2, 2, 0, false));
          enabled.add(right.isEnabled());
          givenAllChosen(canvas, project);
          enabled.add(right.isEnabled());
          right.actionPerformed(new ActionEvent(canvas, 0, ""));
          right.actionPerformed(new ActionEvent(canvas, 0, ""));
          canvas.getActionMap().get("nudgeDownFar").actionPerformed(new ActionEvent(canvas, 0, ""));
          chosen.add(canvas.chosenPlaces());
        });

    // then
    assertThat(enabled)
        .as("the keys are free without a place under the mouse, and taken with places chosen")
        .containsExactly(false, true);
    assertThat(List.copyOf(project.getFiles().centers().values()))
        .as("every center two to the right and ten down")
        .isEqualTo(moved(centers, 2, 10));
    assertThat(chosen.getFirst())
        .as("they stay chosen where they are now")
        .containsExactlyInAnyOrderElementsOf(moved(centers, 2, 10));
  }

  @DisplayName(
      "Shift+click takes a place into the choice or out of it; a click on no place lets all go"
          + " and adds no unit place")
  @Test
  void shiftClickTogglesAndClickOffDrops() throws Exception {
    // given
    final MapProject project = givenProject();
    final MapFiles before = project.getFiles();
    final List<Integer> chosen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas =
              givenCanvasShowing(
                  project, MapCanvas.PlaceKind.UNITS, MapCanvas.PlaceKind.CENTERS);
          canvas.setSelected(LAND);
          canvas.addUnitPlacesByClick();
          final Point center = onScreen(canvas, before.centers().get(LAND));
          final Point free = givenFreePointIn(canvas, LAND);
          mouse(canvas, MouseEvent.MOUSE_CLICKED, center, SHIFT);
          chosen.add(canvas.chosenPlaces().size());
          mouse(canvas, MouseEvent.MOUSE_CLICKED, center, SHIFT);
          chosen.add(canvas.chosenPlaces().size());
          mouse(canvas, MouseEvent.MOUSE_CLICKED, center, SHIFT);
          mouse(canvas, MouseEvent.MOUSE_CLICKED, free, 0);
          chosen.add(canvas.chosenPlaces().size());
        });

    // then
    assertThat(chosen).as("in, out, and in again then let go").containsExactly(1, 0, 0);
    assertThat(project.getFiles())
        .as("the click that let them go added no unit place")
        .isSameAs(before);
  }

  @DisplayName("A kind ticked off and the places hidden leave none of them chosen")
  @Test
  void hiddenPlacesAreNotChosen() throws Exception {
    // given
    final MapProject project = givenProject();
    final List<List<Point>> chosen = new ArrayList<>();
    final MapCanvas.ShownPlaces units = MapCanvas.ShownPlaces.NONE.with(MapCanvas.PlaceKind.UNITS);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas =
              givenCanvasShowing(
                  project, MapCanvas.PlaceKind.UNITS, MapCanvas.PlaceKind.CENTERS);
          givenAllChosen(canvas, project);
          canvas.showPlaces(units);
          chosen.add(canvas.chosenPlaces());
          canvas.showPlaces(units.with(MapCanvas.PlaceKind.CENTERS));
          chosen.add(canvas.chosenPlaces());
          canvas.showPlaces(MapCanvas.ShownPlaces.NONE);
          canvas.showPlaces(units);
          chosen.add(canvas.chosenPlaces());
        });

    // then
    assertThat(chosen.get(0))
        .as("centers ticked off: only the unit places stay chosen")
        .containsExactlyInAnyOrderElementsOf(allUnitPlaces(project));
    assertThat(chosen.get(1))
        .as("centers ticked on again are not chosen again")
        .containsExactlyInAnyOrderElementsOf(allUnitPlaces(project));
    assertThat(chosen.get(2)).as("all hidden once: none chosen").isEmpty();
  }

  @DisplayName("A save writes the places moved together, each to its file")
  @Test
  void saveWritesTheMovedPlaces() throws Exception {
    // given
    final MapProject made = givenProject();
    made.saveAsNewMap("Chosen", maps);
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
    final Path folder = project.getFolder().orElseThrow();
    final List<Point> units = project.getFiles().unitPlaces(LAND);
    final Point center = project.getFiles().centers().get(LAND);
    final Point name =
        project.getFiles().markerPlace(project.game(), MapFiles.Marker.NAME, LAND);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas =
              givenCanvasShowing(
                  project,
                  MapCanvas.PlaceKind.UNITS,
                  MapCanvas.PlaceKind.CENTERS,
                  MapFiles.Marker.NAME);
          givenAllChosen(canvas, project);
          canvas.dispatchEvent(
              new MouseEvent(canvas, MouseEvent.MOUSE_MOVED, 0, 0, 2, 2, 0, false));
          canvas
              .getActionMap()
              .get("nudgeRightFar")
              .actionPerformed(new ActionEvent(canvas, 0, ""));
        });
    project.save();

    // then
    assertThat(PointFileReaderWriter.readOneToManyPlacements(folder.resolve("place.txt")).get(LAND))
        .as("place.txt has the territory's unit places ten to the right")
        .extracting(placed -> placed.getFirst())
        .isEqualTo(moved(units, 10, 0));
    assertThat(PointFileReaderWriter.readOneToOne(folder.resolve("centers.txt")).get(LAND))
        .as("centers.txt its center")
        .isEqualTo(new Point(center.x + 10, center.y));
    assertThat(
            PointFileReaderWriter.readOneToOne(folder.resolve(MapFiles.Marker.NAME.getFile()))
                .get(LAND))
        .as("name_place.txt its name")
        .isEqualTo(new Point(name.x + 10, name.y));
    assertThat(MapChecks.findError(project.getXmlFile().orElseThrow()))
        .as("TripleA loads the game")
        .isEmpty();
  }

  @DisplayName("While place.txt does not read, places chosen together stay together: none moves")
  @Test
  void groupStaysWhenOneFileDoesNotRead() throws Exception {
    // given: place.txt names a territory twice
    final MapProject made = givenProject();
    made.saveAsNewMap("Unread", maps);
    final Path placeTxt = made.getFolder().orElseThrow().resolve("place.txt");
    final String line = Files.readAllLines(placeTxt).getFirst();
    Files.writeString(placeTxt, Files.readString(placeTxt) + System.lineSeparator() + line);
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
    final MapFiles before = project.getFiles();
    final List<Optional<String>> why = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas =
              givenCanvasShowing(
                  project, MapCanvas.PlaceKind.UNITS, MapCanvas.PlaceKind.CENTERS);
          why.add(project.whyNoPlaces(MapFiles.PLACEMENTS));
          givenAllChosen(canvas, project);
          final Point center = onScreen(canvas, before.centers().get(LAND));
          drag(canvas, center, new Point(center.x + 10, center.y + 6), 0);
        });

    // then
    assertThat(why.getFirst()).as("place.txt does not read").isPresent();
    assertThat(project.getFiles())
        .as("no center moved without the unit places chosen with it")
        .isSameAs(before);
  }

  @DisplayName(
      "Places chosen and then hidden by Decorations take no click: the first one places the"
          + " picture, and leaving Decorations brings none of them back")
  @Test
  void choiceHiddenByDecorationsIsLetGo() throws Exception {
    // given
    final MapProject project = givenProject();
    final List<Integer> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowing(project, MapCanvas.PlaceKind.UNITS);
          final Point free = givenFreePointIn(canvas, LAND);
          givenAllChosen(canvas, project);
          seen.add(canvas.chosenPlaces().size());
          canvas.editDecorations("a.png");
          canvas.stopEditingPlaces();
          seen.add(canvas.chosenPlaces().size());
          givenAllChosen(canvas, project);
          canvas.editDecorations("a.png");
          mouse(canvas, MouseEvent.MOUSE_CLICKED, free, 0);
          seen.add(
              project.getFiles().places().decorations().getOrDefault("a.png", List.of()).size());
        });

    // then
    assertThat(seen)
        .as(
            "the unit places chosen; none after Decorations was left again; one click in"
                + " Decorations places one picture")
        .containsExactly(allUnitPlaces(project).size(), 0, 1);
  }

  @DisplayName(
      "Places of the selected territory chosen while moved are let go with another territory"
          + " selected: the first click there adds a unit place")
  @Test
  void choiceOfTheTerritoryLeftIsLetGo() throws Exception {
    // given
    final MapProject project = givenProject();
    final String other = "Territory 2";
    final int before = project.getFiles().unitPlaces(other).size();
    final List<Integer> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowing(project);
          canvas.setSelected(LAND);
          canvas.editPlaces();
          final Point free = givenFreePointIn(canvas, other);
          givenAllChosen(canvas, project);
          seen.add(canvas.chosenPlaces().isEmpty() ? 0 : 1);
          canvas.setSelected(other);
          seen.add(canvas.chosenPlaces().size());
          mouse(canvas, MouseEvent.MOUSE_CLICKED, free, 0);
          seen.add(project.getFiles().unitPlaces(other).size());
        });

    // then
    assertThat(seen)
        .as("some chosen; none with the other territory selected; its click adds a unit place")
        .containsExactly(1, 0, before + 1);
  }

  @DisplayName("Decorations chosen together move together, as one step")
  @Test
  void decorationsMoveTogether() throws Exception {
    // given
    final MapProject project = givenProject();
    final List<Point> placed = List.of(new Point(40, 40), new Point(200, 120));
    project.setDecorations("a.png", placed);
    final MapFiles before = project.getFiles();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvasShowing(project);
          canvas.editDecorations("a.png");
          givenAllChosen(canvas, project);
          seen.add(canvas.chosenPlaces().size());
          final double z = canvas.getZoom();
          final Point on = onScreen(canvas, placed.getFirst());
          on.translate(2, 2);
          drag(canvas, on, new Point(on.x + 10, on.y + 6), 0);
          seen.add(
              project
                  .getFiles()
                  .places()
                  .decorations()
                  .get("a.png")
                  .equals(moved(placed, (int) Math.round(10 / z), (int) Math.round(6 / z))));
          project.undo();
          seen.add(project.getFiles() == before);
        });

    // then
    assertThat(seen)
        .as("both chosen, both moved by the drag of one, and one undo gives both back")
        .containsExactly(2, true, true);
  }
}
