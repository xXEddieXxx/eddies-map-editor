package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.DefaultButtonModel;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Draw's Join: areas of one side under one name are one territory, as Done makes it. */
class JoinTest {
  private static final Dimension SIZE = new Dimension(900, 600);
  private static final MapPicture.LineStyle LINES = new MapPicture.LineStyle(2, Color.BLACK);
  private static final Point WEST = new Point(200, 300);
  private static final Point EAST = new Point(400, 300);
  private static final Point ISLAND = new Point(690, 250);
  private static final Point ISLET = new Point(680, 425);
  private static final Point SEA = new Point(50, 50);

  @TempDir Path folder;

  private final List<String> told = new ArrayList<>();
  private MapView map;

  /**
   * A mainland of West and East, named, an island and an islet east of it, both without a name,
   * in one sea; Draw on step 2, its searches at once.
   */
  private MapProject givenMainlandAndIslands() throws Exception {
    final BufferedImage sheet =
        new BufferedImage(SIZE.width, SIZE.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, SIZE.width, SIZE.height);
    g.dispose();
    final MapProject project =
        MapProject.newMap(
                "Joined",
                sheet,
                new MapPicture.DetectedMap(SIZE, List.of(), List.of()),
                List.of("Red"),
                folder)
            .project();
    project.paintArea(new Rectangle(100, 100, 400, 400), Surface.LAND, LINES);
    project.paintArea(new Ellipse2D.Double(620, 200, 140, 100), Surface.LAND, LINES);
    project.paintArea(new Ellipse2D.Double(620, 380, 120, 90), Surface.LAND, LINES);
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(300, 98), new Point(300, 502)), 2, Color.BLACK));
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint("West", WEST, Surface.LAND),
                    new MapFiles.NameHint("East", EAST, Surface.LAND))));
    return project;
  }

  private DrawEditor givenJoining(final MapProject project) throws Exception {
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
          editor[0].tell = told::add;
          editor[0].findAreas =
              (work, done) -> {
                try {
                  done.accept(Optional.of(work.call()));
                } catch (final Exception e) {
                  throw new IllegalStateException(e);
                }
              };
          editor[0].chooseStep(DrawEditor.Step.TERRITORIES);
          editor[0].chooseJoin();
        });
    return editor[0];
  }

  private static void join(final DrawEditor editor, final Point from, final Point to)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          editor.joinAt(from);
          editor.joinAt(to);
        });
  }

  /**
   * Done as the window runs it: the areas found where lines were drawn, named by its list.
   *
   * @return the names its list asks, a field each
   */
  private static List<String> done(final MapProject project) throws Exception {
    final List<String> asked = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final MapFiles from = project.getFiles();
          final MapFiles.Redrawn redrawn =
              from.withBordersFrom(
                  from.picture().orElseThrow(), project.doneRegion().orElseThrow());
          final RedrawDialog.Content content = RedrawDialog.content(project, from, redrawn);
          all(content.root())
              .filter(javax.swing.JTextField.class::isInstance)
              .map(field -> ((javax.swing.JTextField) field).getText())
              .forEach(asked::add);
          project.takeRedrawn(from, redrawn, content.choices().get());
        });
    return asked;
  }

  private static List<String> land(final MapProject project) {
    return MapXml.territories(project.game()).stream()
        .filter(t -> !MapXml.isWater(project.game(), t))
        .sorted()
        .toList();
  }

  private static List<Polygon> outlines(final MapProject project, final String territory) {
    return project.getFiles().polygons().get(territory);
  }

  @DisplayName(
      "An island joined to a territory: Draw lists and names them as one, and Done makes one"
          + " territory with two outlines, its center on the mainland, the neighbours of both")
  @Test
  void joinedIslandIsOneTerritory() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands();
    final DrawEditor editor = givenJoining(project);
    final Object before = project.currentStep();

    // when
    join(editor, ISLAND, EAST);
    final DrawAreas areas = editor.areas().orElseThrow();
    final List<String> said = new ArrayList<>();
    SwingUtilities.invokeAndWait(() -> said.add(map.bannerText().orElse("")));
    final boolean oneStep = project.canUndo();
    SwingUtilities.invokeAndWait(project::undo);
    final Object undone = project.currentStep();
    SwingUtilities.invokeAndWait(project::redo);
    final List<String> asked = done(project);

    // then
    assertThat(asked)
        .as("Done's lists: the land, the islet without a name on top and the joined one once;"
            + " then the sea zones' prefix and the sea zone")
        .containsExactly("Territory 1", "East", "West", "Sea Zone", "Sea Zone 1");
    assertThat(undone).as("one undo step takes the join back").isSameAs(before);
    assertThat(oneStep).isTrue();
    assertThat(areas.count(Surface.LAND))
        .as("West, East with its island, and the islet: three territories of four areas")
        .isEqualTo(3);
    assertThat(areas.toName().stream().map(a -> a.shown().name()))
        .as("each name once on the map: the island shows none of its own")
        .containsExactlyInAnyOrder("West", "East");
    assertThat(areas.parts(areas.at(ISLAND).orElseThrow()))
        .as("the island's territory: the mainland part first, then the island")
        .containsExactly(areas.at(EAST).orElseThrow(), areas.at(ISLAND).orElseThrow());
    assertThat(told).as("said").containsExactly("✓ Joined to East: Done makes one territory of them.");
    assertThat(said).as("the pill asks for the next one").first().asString().startsWith("Click the island");
    assertThat(land(project))
        .as("Done makes West, East and the islet, no territory of the island alone")
        .containsExactly("East", "Territory 1", "West");
    assertThat(outlines(project, "East")).as("East has two outlines").hasSize(2);
    assertThat(outlines(project, "East").getFirst().contains(project.getFiles().centers().get("East")))
        .as("its center lies in the first, the mainland's")
        .isTrue();
    assertThat(outlines(project, "East").getFirst().contains(EAST)).isTrue();
    assertThat(outlines(project, "East").getLast().contains(ISLAND)).isTrue();
    assertThat(MapXml.neighbors(project.game(), "East"))
        .as("connected as both parts are: to West and to the sea around them")
        .containsExactlyInAnyOrder("West", "Sea Zone 1");
  }

  @DisplayName(
      "Join on a joined island offers Own territory, which parts it again: it loses the shared"
          + " name, and Done makes two territories")
  @Test
  void partedIsItsOwnTerritoryAgain() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands();
    final DrawEditor editor = givenJoining(project);
    join(editor, ISLAND, EAST);
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          editor.joinAt(ISLAND);
          seen.add(map.bannerText().orElse(""));
          seen.add(map.bannerButton().map(b -> b.getAccessibleContext().getAccessibleName()));
          final Object step = project.currentStep();
          editor.partJoined();
          project.undo();
          seen.add(project.currentStep() == step);
          project.redo();
        });
    final long territories = editor.areas().orElseThrow().count(Surface.LAND);
    done(project);

    // then
    assertThat(seen)
        .as("after the first click the pill offers to part it, × drops the click; one step")
        .containsExactly(
            "Now click the territory it belongs to. Or make it its own territory again.",
            Optional.of("Stop"),
            true);
    assertThat(territories).as("four territories again").isEqualTo(4);
    assertThat(land(project))
        .as("the island is a territory of its own, numbered as the islet is")
        .containsExactly("East", "Territory 1", "Territory 2", "West");
    assertThat(outlines(project, "East")).as("East has one outline").hasSize(1);
  }

  @DisplayName("Two islands joined to one territory: Done makes it of three outlines")
  @Test
  void threePartsAreOneTerritory() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands();
    final DrawEditor editor = givenJoining(project);

    // when
    join(editor, ISLAND, EAST);
    join(editor, ISLET, ISLAND);
    done(project);

    // then
    assertThat(land(project)).as("West and East, nothing else").containsExactly("East", "West");
    assertThat(outlines(project, "East")).as("the mainland part, the island, the islet").hasSize(3);
    assertThat(MapXml.neighbors(project.game(), "East"))
        .containsExactlyInAnyOrder("West", "Sea Zone 1");
  }

  @DisplayName("Land is not joined to sea: said in plain words, nothing changes, the first click stays")
  @Test
  void landWithSeaIsRefused() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands();
    final DrawEditor editor = givenJoining(project);
    final Object before = project.currentStep();
    final List<String> said = new ArrayList<>();

    // when
    join(editor, ISLAND, SEA);
    SwingUtilities.invokeAndWait(() -> said.add(map.bannerText().orElse("")));

    // then
    assertThat(told)
        .containsExactly("! Land and sea stay apart: click a territory for it to belong to.");
    assertThat(project.currentStep()).as("no step").isSameAs(before);
    assertThat(said).as("still waiting for the territory").first().asString().startsWith("Now click");
  }

  @DisplayName(
      "Joined to an area without a name, that one is asked its name first; both get it in one step")
  @Test
  void targetWithoutNameIsNamedFirst() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands();
    final DrawEditor editor = givenJoining(project);
    final Object before = project.currentStep();
    final List<Point> asked = new ArrayList<>();
    editor.askJoinName =
        (from, to) -> {
          asked.add(to.at());
          editor.join(from, to, "Isles");
        };

    // when
    join(editor, ISLET, ISLAND);
    final DrawAreas areas = editor.areas().orElseThrow();
    SwingUtilities.invokeAndWait(project::undo);

    // then
    assertThat(asked).as("the island clicked second is asked its name").hasSize(1);
    assertThat(areas.at(asked.getFirst())).isEqualTo(areas.at(ISLAND));
    assertThat(areas.parts(areas.at(ISLET).orElseThrow()).stream().map(a -> a.shown().name()))
        .as("island and islet are Isles")
        .containsExactly("Isles", "Isles");
    assertThat(project.currentStep()).as("one step for the name and the join").isSameAs(before);
  }

  @DisplayName(
      "The panel lists the territories still to name first, then the named from A to Z, a joined"
          + " one as one row with its areas; eight rows show before the list scrolls")
  @Test
  void listIsUnnamedFirstThenAToZ() throws Exception {
    // given the mainland cut into cells, three of them named, and the island joined to one
    final MapProject project = givenMainlandAndIslands();
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.SQUARES,
            100,
            Optional.of(Surface.LAND)),
        LINES);
    project.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint("Zeta", new Point(150, 150), Surface.LAND),
                    new MapFiles.NameHint("alpha", new Point(250, 250), Surface.LAND),
                    new MapFiles.NameHint("Mid", new Point(450, 350), Surface.LAND))));
    final DrawEditor editor = givenJoining(project);
    join(editor, ISLAND, new Point(450, 350));
    final List<String> rows = new ArrayList<>();
    final List<Integer> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final List<JToggleButton> listed =
              all(editor.page())
                  .filter(JToggleButton.class::isInstance)
                  .map(JToggleButton.class::cast)
                  // not the steps' own buttons, nor Show on map
                  .filter(b -> !(b instanceof javax.swing.JCheckBox))
                  .filter(b -> !b.getAccessibleContext().getAccessibleName().startsWith("Step "))
                  .toList();
          listed.forEach(row -> rows.add(row.getAccessibleContext().getAccessibleName()));
          final java.awt.Container scroll =
              SwingUtilities.getAncestorOfClass(javax.swing.JScrollPane.class, listed.getFirst());
          shown.add(scroll.getPreferredSize().height / listed.getFirst().getPreferredSize().height);
        });

    // then
    final List<String> named = rows.stream().filter(r -> !r.startsWith("Territory ")).toList();
    assertThat(rows.subList(0, rows.size() - named.size()))
        .as("those without a name come first")
        .isNotEmpty()
        .allMatch(r -> r.startsWith("Territory "));
    assertThat(named.stream().map(r -> r.replaceFirst(" · \\d+ %$", "")))
        .as("then the named from A to Z, whatever their case; Mid with its island as one row")
        .containsExactly("alpha", "Mid · 2 areas", "Zeta");
    assertThat(shown).as("eight rows before it scrolls").containsExactly(8);
  }

  private static Stream<Component> all(final Component root) {
    return root instanceof Container container
        ? Stream.concat(Stream.of(root), Stream.of(container.getComponents()).flatMap(JoinTest::all))
        : Stream.of(root);
  }

  @DisplayName(
      "Typing a name another territory has stays refused; a joined territory renamed keeps its"
          + " parts together")
  @Test
  void namesStayOnePerTerritory() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands();
    final DrawEditor editor = givenJoining(project);
    join(editor, ISLAND, EAST);
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final DrawAreas areas = editor.areas().orElseThrow();
          seen.add(editor.whyNotName(areas.at(ISLET).orElseThrow(), "East"));
          seen.add(editor.whyNotName(areas.at(ISLAND).orElseThrow(), "East"));
          editor.nameArea(areas.at(ISLAND).orElseThrow(), "Orient");
        });
    final DrawAreas renamed = editor.areas().orElseThrow();

    // then
    assertThat(seen)
        .as("the islet may not be typed East; East's own island may keep it")
        .containsExactly(Optional.of("Another territory has that name"), Optional.empty());
    assertThat(renamed.parts(renamed.at(EAST).orElseThrow()).stream().map(a -> a.shown().name()))
        .as("mainland part and island renamed together")
        .containsExactly("Orient", "Orient");
  }
}
