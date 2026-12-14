package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenuItem;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

final class MapViewsBarTest {

  @DisplayName("The views are one button, \"View: Game ▾\", saying what the view shows")
  @Test
  void oneButtonNamesTheView() throws Exception {
    // given
    final List<AbstractButton> buttons = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            buttons.addAll(
                shownButtons(new MapViewsBar(MapMode.GAME, mode -> {}, givenCanvas()))));

    // then
    assertThat(buttons.stream().map(AbstractButton::getText))
        .as("one button, no toggle per view")
        .containsExactly("View: Game ▾");
    assertThat(buttons.getFirst().getToolTipText())
        .as("what the view shows and that there are others")
        .isEqualTo(
            "View: Game. " + MapMode.GAME.getDescription() + ". Click for the other views");
    assertThat(buttons.getFirst().getAccessibleContext().getAccessibleName())
        .as("named without the arrow")
        .isEqualTo("View: Game");
  }

  @DisplayName("The menu lists Game, Owners, Political and Values, not the Connections tool's view")
  @Test
  void menuListsTheViewsToChoose() throws Exception {
    // given
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final List<JMenuItem> entries =
              entries(new MapViewsBar(MapMode.OWNERS, mode -> {}, givenCanvas()));
          seen.add(
              entries.stream().map(e -> e.getAccessibleContext().getAccessibleName()).toList());
          seen.add(entries.stream().allMatch(e -> e.getIcon() != null));
          seen.add(entries.stream().filter(JMenuItem::isSelected).map(JMenuItem::getText).count());
          seen.add(entries.get(1).isSelected());
        });

    // then
    assertThat(seen)
        .as("an entry per view to choose, with icon, name and what it shows, the shown one marked")
        .containsExactly(
            Stream.of(MapMode.GAME, MapMode.OWNERS, MapMode.POLITICAL, MapMode.VALUES)
                .map(mode -> mode + ": " + mode.getDescription())
                .toList(),
            true,
            1L,
            true);
  }

  @DisplayName("The menu's choice shows on the button and reports; showChosen only shows")
  @Test
  void choiceReportsShowChosenDoesNot() throws Exception {
    // given
    final List<MapMode> reported = new ArrayList<>();
    final List<String> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapViewsBar bar = new MapViewsBar(MapMode.GAME, reported::add, givenCanvas());
          entries(bar).get(MapMode.CHOICES.indexOf(MapMode.VALUES)).doClick();
          shown.add(shownButtons(bar).getFirst().getText());
          bar.showChosen(MapMode.OWNERS);
          shown.add(shownButtons(bar).getFirst().getText());
        });

    // then
    assertThat(reported).as("only the map maker's choice reports").containsExactly(MapMode.VALUES);
    assertThat(shown)
        .as("the chosen view, then the one a tool chose")
        .containsExactly("View: Values ▾", "View: Owners ▾");
  }

  private static List<JMenuItem> entries(final MapViewsBar bar) {
    return Stream.of(bar.viewsMenu().getComponents())
        .filter(JRadioButtonMenuItem.class::isInstance)
        .map(JMenuItem.class::cast)
        .toList();
  }

  private static MapCanvas givenCanvas() {
    return new MapCanvas(givenCanvasProject());
  }

  private static MapProject givenCanvasProject() {
    return new MapProject(Path.of("minimap.xml"), MapXmlTest.givenMinimap(), MapFiles.none());
  }

  @DisplayName("Below the views, Units at the start switches the Game view's units off and on")
  @Test
  void switchesStartingUnits() throws Exception {
    // given
    final List<Boolean> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = givenCanvas();
          final MapViewsBar bar = new MapViewsBar(MapMode.GAME, mode -> {}, canvas);
          final JCheckBoxMenuItem units = unitsSwitch(bar);
          shown.add(units.isSelected());
          units.doClick();
          shown.add(canvas.showsStartingUnits());
          shown.add(unitsSwitch(bar).isSelected());
          unitsSwitch(bar).doClick();
          shown.add(canvas.showsStartingUnits());
        });

    // then
    assertThat(shown)
        .as("on at first, off at a click, the menu says so when opened again, on again")
        .containsExactly(true, false, false, true);
  }

  @DisplayName("On a map with a relief, Relief switches to the base tiles, map.properties unchanged")
  @Test
  void switchesTheReliefAsAViewOnly() throws Exception {
    // given
    final List<List<String>> menus = new ArrayList<>();
    final List<Boolean> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          menus.add(menuTexts(new MapViewsBar(MapMode.GAME, mode -> {}, givenCanvas())));
          final MapProject project = givenProjectWithRelief();
          final MapCanvas canvas = new MapCanvas(project);
          final MapViewsBar bar = new MapViewsBar(MapMode.GAME, mode -> {}, canvas);
          menus.add(menuTexts(bar));
          final MapFiles before = project.getFiles();
          reliefSwitch(bar).doClick();
          seen.add(canvas.showsBaseTilesOnly());
          seen.add(reliefSwitch(bar).isSelected());
          seen.add(project.getFiles() == before);
          reliefSwitch(bar).doClick();
          seen.add(canvas.showsBaseTilesOnly());
        });

    // then
    assertThat(menus.getFirst())
        .as("a map without a relief has nothing to switch")
        .doesNotContain("Relief", "Change the relief…");
    assertThat(menus.get(1))
        .as("with a relief: the switch and the way to its settings")
        .contains("Relief", "Change the relief…");
    assertThat(seen)
        .as("base tiles, the menu says so, the map's files untouched, the relief again")
        .containsExactly(true, false, true, false);
  }

  private static MapProject givenProjectWithRelief() {
    final MapProject project = givenCanvasProject();
    project.editFiles(
        files -> files.withRelief(new BufferedImage(30, 20, BufferedImage.TYPE_INT_ARGB)));
    return project;
  }

  private static List<String> menuTexts(final MapViewsBar bar) {
    return Stream.of(bar.viewsMenu().getComponents())
        .filter(JMenuItem.class::isInstance)
        .map(item -> ((JMenuItem) item).getText())
        .toList();
  }

  private static JCheckBoxMenuItem reliefSwitch(final MapViewsBar bar) {
    return Stream.of(bar.viewsMenu().getComponents())
        .filter(JCheckBoxMenuItem.class::isInstance)
        .map(JCheckBoxMenuItem.class::cast)
        .filter(item -> "Relief".equals(item.getText()))
        .findFirst()
        .orElseThrow();
  }

  private static JCheckBoxMenuItem unitsSwitch(final MapViewsBar bar) {
    return Stream.of(bar.viewsMenu().getComponents())
        .filter(JCheckBoxMenuItem.class::isInstance)
        .map(JCheckBoxMenuItem.class::cast)
        .filter(item -> "Units at the start".equals(item.getText()))
        .findFirst()
        .orElseThrow();
  }

  private static List<AbstractButton> shownButtons(final MapViewsBar bar) {
    return Stream.of(bar.getComponents())
        .filter(Component::isVisible)
        .map(AbstractButton.class::cast)
        .toList();
  }
}
