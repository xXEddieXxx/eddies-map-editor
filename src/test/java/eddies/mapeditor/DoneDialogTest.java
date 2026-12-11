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
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JTextField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Done's dialog on a map without territories: a short summary, then only what has no name. */
class DoneDialogTest {
  private static final MapPicture.LineStyle LINES = new MapPicture.LineStyle(2, Color.BLACK);
  private static final Point WEST = new Point(200, 300);
  private static final Point EAST = new Point(400, 300);
  private static final Point ISLAND = new Point(690, 250);
  private static final Point ISLET = new Point(680, 425);
  private static final Point SEA = new Point(50, 50);

  @TempDir Path folder;

  private MapProject givenSheet(final Dimension size) throws Exception {
    final BufferedImage sheet =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    g.dispose();
    return MapProject.newMap(
            "Done",
            sheet,
            new MapPicture.DetectedMap(size, List.of(), List.of()),
            List.of("Red"),
            folder)
        .project();
  }

  /**
   * A mainland of two territories, an island and an islet in one sea, with these names of Draw's.
   */
  private MapProject givenMainlandAndIslands(final MapFiles.NameHint... names) throws Exception {
    final MapProject project = givenSheet(new Dimension(900, 600));
    project.paintArea(new Rectangle(100, 100, 400, 400), Surface.LAND, LINES);
    project.paintArea(new Ellipse2D.Double(620, 200, 140, 100), Surface.LAND, LINES);
    project.paintArea(new Ellipse2D.Double(620, 380, 120, 90), Surface.LAND, LINES);
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(300, 98), new Point(300, 502)), 2, Color.BLACK));
    project.editFiles(f -> f.withNameHints(List.of(names)));
    return project;
  }

  private static MapFiles.NameHint land(final String name, final Point at) {
    return new MapFiles.NameHint(name, at, Surface.LAND);
  }

  // the areas Done found for the dialog made last, which its choices are of
  private MapFiles.Redrawn redrawn;

  private static MapFiles.Redrawn found(final MapProject project) {
    final MapFiles from = project.getFiles();
    return from.withBordersFrom(from.picture().orElseThrow(), project.doneRegion().orElseThrow());
  }

  private RedrawDialog.Content dialog(final MapProject project) {
    redrawn = found(project);
    return RedrawDialog.content(project, project.getFiles(), redrawn);
  }

  private static Stream<Component> all(final Component root) {
    return root instanceof Container container
        ? Stream.concat(
            Stream.of(root), Stream.of(container.getComponents()).flatMap(DoneDialogTest::all))
        : Stream.of(root);
  }

  // the dialog's texts without their HTML
  private static List<String> said(final RedrawDialog.Content content) {
    return all(content.root())
        .filter(JLabel.class::isInstance)
        .map(label -> ((JLabel) label).getText())
        .filter(text -> text != null && !text.isBlank())
        .map(text -> text.replaceAll("<[^>]*>", ""))
        .toList();
  }

  private static List<JTextField> fields(final RedrawDialog.Content content) {
    return all(content.root())
        .filter(JTextField.class::isInstance)
        .map(JTextField.class::cast)
        .toList();
  }

  private static List<String> typed(final RedrawDialog.Content content) {
    return fields(content).stream().map(JTextField::getText).toList();
  }

  // the field the numbered sea zones are named by
  private static JTextField prefix(final RedrawDialog.Content content) {
    return fields(content).stream()
        .filter(f -> "Sea zones are named".equals(f.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow();
  }

  private List<String> made(final MapProject project, final RedrawDialog.Content content) {
    project.takeRedrawn(project.getFiles(), redrawn, content.choices().get());
    return MapXml.territories(project.game()).stream().sorted().toList();
  }

  @DisplayName(
      "The dialog counts what Done makes and how many have no name yet, and shows both lists,"
          + " land and sea zones apart, without a fold: land without a name first, then from A"
          + " to Z; the sea zones under their prefix")
  @Test
  void summaryCountsAndBothListsShow() throws Exception {
    // given West, East and alba named, an islet and the sea without a name
    final MapProject project =
        givenMainlandAndIslands(land("West", WEST), land("East", EAST), land("alba", ISLAND));

    // when
    final RedrawDialog.Content content = dialog(project);
    final List<String> atFirst = typed(content);
    fields(content).stream()
        .filter(f -> f.getText().equals("West"))
        .findFirst()
        .orElseThrow()
        .setText("Occident");

    // then
    assertThat(said(content))
        .as("one line that counts, then the two lists' headings and the sea zones' prefix line")
        .contains(
            "4 territories and 1 sea zone. 1 territory has no name yet: name it here or later"
                + " in Territories. Cancel keeps your lines.",
            "Land (4)",
            "Sea zones (1)",
            "1 sea zone, numbered:");
    assertThat(atFirst)
        .as("land: what needs a name on top, then A to Z whatever the capitals; then the sea"
            + " zones' prefix and every sea zone")
        .containsExactly("Territory 1", "alba", "East", "West", "Sea Zone", "Sea Zone 1");
    assertThat(
            all(content.root())
                .filter(AbstractButton.class::isInstance)
                .map(b -> String.valueOf(((AbstractButton) b).getText())))
        .as("nothing folded away")
        .noneMatch(text -> text.contains("Show all names"));
    assertThat(content.problem().get()).as("the verb is on").isEmpty();
    assertThat(made(project, content))
        .as("the name typed in the list is taken")
        .containsExactly("East", "Occident", "Sea Zone 1", "Territory 1", "alba");
  }

  @DisplayName(
      "The lists stand beside each other, land left and sea zones right, where the dialog has"
          + " the room; in a narrow one the sea zones go under the land")
  @Test
  void listsBesideOrUnderEachOther() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands(land("West", WEST), land("East", EAST));
    final RedrawDialog.Content content = dialog(project);
    final Container lists =
        (Container)
            all(content.root())
                .filter(c -> c.getClass().getSimpleName().equals("Lists"))
                .findFirst()
                .orElseThrow();

    // when
    lists.setSize(lists.getPreferredSize());
    lists.doLayout();
    final Rectangle land = lists.getComponent(0).getBounds();
    final Rectangle sea = lists.getComponent(1).getBounds();
    lists.setSize(400, 400);
    lists.doLayout();
    final Rectangle landNarrow = lists.getComponent(0).getBounds();
    final Rectangle seaNarrow = lists.getComponent(1).getBounds();

    // then
    assertThat(List.of(land.y == sea.y, sea.x >= land.x + land.width, land.width == sea.width))
        .as("at its own size: one row, sea zones right of the land, as wide")
        .containsExactly(true, true, true);
    assertThat(List.of(seaNarrow.x == landNarrow.x, seaNarrow.y >= landNarrow.y + landNarrow.height))
        .as("narrow: the sea zones under the land")
        .containsExactly(true, true);
  }

  @DisplayName(
      "With every area named the dialog says so and its verb is on at once: one click is"
          + " enough")
  @Test
  void allNamedNeedsOneClick() throws Exception {
    // given
    final MapProject project =
        givenMainlandAndIslands(
            land("West", WEST),
            land("East", EAST),
            land("Alba", ISLAND),
            land("Iona", ISLET),
            new MapFiles.NameHint("Mare", SEA, Surface.SEA));

    // when
    final RedrawDialog.Content content = dialog(project);

    // then
    assertThat(said(content))
        .as("counted, all named")
        .contains("4 territories and 1 sea zone. All are named. Cancel keeps your lines.");
    assertThat(typed(content))
        .as("every name in its list, to change if wanted; no prefix, as no sea zone is numbered")
        .containsExactly("Alba", "East", "Iona", "West", "Mare");
    assertThat(content.problem().get()).as("Make territories is on").isEmpty();
    assertThat(made(project, content))
        .as("taken by their names")
        .containsExactly("Alba", "East", "Iona", "Mare", "West");
  }

  @DisplayName(
      "Numbered sea zones are usual: nothing asks for their names; their prefix stands above"
          + " their list, and typed anew it is seen to rename them there at once, but not one"
          + " typed over")
  @Test
  void prefixRenamesTheSeaZonesInTheList() throws Exception {
    // given all land named, and lines that cut the sea in three
    final MapProject project =
        givenMainlandAndIslands(
            land("West", WEST), land("East", EAST), land("Alba", ISLAND), land("Iona", ISLET));
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(550, -2), new Point(550, 602)), 2, Color.BLACK));
    project.drawBorder(
        new MapProject.BorderLine(List.of(new Point(-2, 550), new Point(550, 550)), 2, Color.BLACK));
    final RedrawDialog.Content content = dialog(project);

    // when
    final List<String> summary = said(content);
    final List<String> atFirst = typed(content);
    fields(content).stream()
        .filter(f -> f.getText().equals("Sea Zone 2"))
        .findFirst()
        .orElseThrow()
        .setText("Mare Nostrum");
    prefix(content).setText("SZ");
    final List<String> renamed = typed(content);

    // then
    assertThat(summary)
        .as("nothing to name: the land is named, the sea zones numbered")
        .contains(
            "4 territories and 3 sea zones. All territories are named; the sea zones are"
                + " numbered. Cancel keeps your lines.",
            "Sea zones (3)",
            "3 sea zones, numbered:",
            "1 to 3");
    assertThat(atFirst)
        .as("the land, then the prefix and every sea zone by its name")
        .containsExactly(
            "Alba", "East", "Iona", "West", "Sea Zone", "Sea Zone 1", "Sea Zone 2", "Sea Zone 3");
    assertThat(renamed)
        .as("the new prefix shows in the list at once; the one typed over keeps its name")
        .containsExactly("Alba", "East", "Iona", "West", "SZ", "SZ 1", "Mare Nostrum", "SZ 3");
    assertThat(content.problem().get()).as("Make territories is on").isEmpty();
    assertThat(made(project, content))
        .as("taken as the list shows them")
        .containsExactly("Alba", "East", "Iona", "Mare Nostrum", "SZ 1", "SZ 3", "West");
  }

  @DisplayName(
      "A territory of several areas says so before it is taken: in the summary and at its row")
  @Test
  void joinedTerritoryShowsItsParts() throws Exception {
    // given the island and the islet under East's name, as Join leaves them or a file by hand
    final MapProject project =
        givenMainlandAndIslands(
            land("West", WEST), land("East", EAST), land("East", ISLAND), land("East", ISLET));

    // when
    final RedrawDialog.Content content = dialog(project);
    final List<String> summary = said(content);

    // then
    assertThat(summary)
        .as("two territories of four areas, and which one is of several")
        .contains(
            "2 territories and 1 sea zone. All territories are named; the sea zone is numbered."
                + " Cancel keeps your lines.",
            "Areas of one name become one territory: East (3 parts).");
    assertThat(said(content)).as("at East's field in the land's list").contains("3 parts");
    assertThat(project.getFiles().polygons()).as("nothing taken yet").isEmpty();
    assertThat(made(project, content)).containsExactly("East", "Sea Zone 1", "West");
    assertThat(project.getFiles().polygons().get("East")).as("East's three outlines").hasSize(3);
  }

  @DisplayName(
      "Names that differ only in their capitals are one name: such a pair read from a file is"
          + " one territory, shown so, and typed into a field it is refused")
  @Test
  void capitalsDoNotMakeAnotherName() throws Exception {
    // given East and east on two areas, as a names.txt edited by hand may have them
    final MapProject project =
        givenMainlandAndIslands(land("West", WEST), land("East", EAST), land("east", ISLAND));
    final RedrawDialog.Content content = dialog(project);
    final List<String> summary = said(content);

    // when the islet is typed "west"
    final JTextField islet =
        fields(content).stream()
            .filter(f -> f.getText().equals("Territory 1"))
            .findFirst()
            .orElseThrow();
    islet.setText("west");
    final Optional<String> refused = content.problem().get();
    final List<String> told = said(content);
    islet.setText("Iona");

    // then
    assertThat(summary)
        .as("East and east are one territory, by the bigger one's spelling")
        .contains("Areas of one name become one territory: East (2 parts).");
    assertThat(refused.map(name -> name.toLowerCase(java.util.Locale.ROOT)))
        .as("west beside West turns the verb off")
        .contains("west");
    assertThat(told).as("said at the field").contains("Already used, used twice, or holds : < (.");
    assertThat(content.problem().get()).as("another name is taken").isEmpty();
    assertThat(made(project, content)).containsExactly("East", "Iona", "Sea Zone 1", "West");
  }

  @DisplayName(
      "With 2,000 areas the dialog opens fast: it makes fields only for the rows in view, more"
          + " as the list scrolls")
  @Test
  void manyAreasMakeFewFields() throws Exception {
    // given land cut into more than 2,000 cells without names
    final MapProject project = givenSheet(new Dimension(2000, 1100));
    project.paintArea(new Rectangle(20, 20, 1960, 1060), Surface.LAND, LINES);
    project.drawCellBorders(
        PointCells.grid(
            project.getFiles().land().orElseThrow(),
            TerritoryGrid.Pattern.SQUARES,
            31,
            Optional.of(Surface.LAND)),
        LINES);
    final MapFiles.Redrawn cells = found(project);

    // when
    final long start = System.nanoTime();
    final RedrawDialog.Content content = RedrawDialog.content(project, project.getFiles(), cells);
    final long millis = (System.nanoTime() - start) / 1_000_000;
    final int atFirst = fields(content).size();
    // the list scrolled to its end
    final javax.swing.JViewport view =
        all(content.root())
            .filter(javax.swing.JViewport.class::isInstance)
            .map(javax.swing.JViewport.class::cast)
            .findFirst()
            .orElseThrow();
    view.setSize(400, 400);
    view.setViewPosition(new Point(0, view.getView().getPreferredSize().height - 400));
    final List<String> scrolled = typed(content);

    // then
    final long territories =
        content.choices().get().added().values().stream().filter(t -> !t.water()).count();
    assertThat(territories).as("the cells Done makes").isGreaterThan(2000);
    assertThat(atFirst).as("a screen of fields, not one per area").isBetween(10, 40);
    assertThat(millis).as("opened in a moment").isLessThan(3000);
    assertThat(scrolled.size()).as("the rows scrolled to are made too").isGreaterThan(atFirst);
    assertThat(scrolled).as("the sea zones' list beside it has its prefix").contains("Sea Zone");
    assertThat(content.problem().get()).as("every proposed name is free").isEmpty();
  }

  @DisplayName(
      "Right after Done no territory counts as changed, though none is saved yet; what is set on"
          + " one later does")
  @Test
  void newTerritoriesAreNoChange() throws Exception {
    // given
    final MapProject project = givenMainlandAndIslands(land("West", WEST), land("East", EAST));

    // when Done makes the territories, then East gets an owner
    final List<Long> toldAtDone = new ArrayList<>();
    project.onChange(() -> toldAtDone.add(project.changedCount()));
    final List<String> territories = made(project, dialog(project));
    final long afterDone = project.changedCount();
    final List<String> changedAfterDone =
        territories.stream().filter(project::isChanged).toList();
    project.edit(game -> MapXml.withOwner(game, "East", "Red"));

    // then
    assertThat(territories).as("made").hasSize(5);
    assertThat(afterDone).as("a calm map: none changed").isZero();
    assertThat(toldAtDone.getFirst())
        .as("also for what looks at the step as it is told, eg the map")
        .isZero();
    assertThat(changedAfterDone).isEmpty();
    assertThat(territories.stream().filter(project::isChanged))
        .as("a change made on one of them shows")
        .containsExactly("East");
    assertThat(project.changedCount()).isEqualTo(1);
  }

  @DisplayName(
      "A territory renamed since Done and a part split off one are unsaved work and count as"
          + " changed; a neighbour changed on one Done made too")
  @Test
  void renamedAndSplitCountAsChanged() throws Exception {
    // given the territories as Done made them
    final MapProject project = givenMainlandAndIslands(land("West", WEST), land("East", EAST));
    made(project, dialog(project));

    // when West is renamed and East split in two
    final boolean renamed = project.rename("West", "Occident");
    final boolean split =
        project.splitTerritory(
            "East",
            OutlineCut.cut(
                    project.getFiles().polygons().get("East"),
                    List.of(new Point(290, 300), new Point(510, 300)))
                .orElseThrow(),
            "South");

    // then
    assertThat(List.of(renamed, split)).as("renamed and split").containsExactly(true, true);
    assertThat(project.isChanged("Occident")).as("the renamed one is unsaved work").isTrue();
    assertThat(project.isChanged("South")).as("the part split off too").isTrue();
    assertThat(project.isChanged("East"))
        .as("and East, which has South as a neighbour it was not made with")
        .isTrue();
    assertThat(project.isChanged("Territory 1")).as("the islet is as Done made it").isFalse();
  }
}
