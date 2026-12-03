package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

final class StartPageTest {

  @DisplayName("Without recent maps the cards sit in the middle; with them 120 px down")
  @Test
  void centredWithoutRecentMaps() {
    final Component firstRun = givenColumnLaidOut(List.of());
    final Component withRecent = givenColumnLaidOut(List.of(Path.of("gone", "game.xml")));

    final int centredTop = (861 - firstRun.getHeight()) / 2;

    assertThat(firstRun.getY())
        .as("no empty lower half on the first run")
        .isBetween(centredTop - 2, centredTop + 2);
    assertThat(withRecent.getY()).as("the recent maps grow downwards").isEqualTo(120);
  }

  @DisplayName("The start page offers About beside its version line")
  @Test
  void offersAbout() {
    // given
    final StartPage page = new StartPage(() -> {}, () -> {}, game -> {}, List.of());

    // when
    final List<String> buttons = buttonTexts(page);

    // then
    assertThat(buttons).as("the way to About before a map is open").contains("About ›");
  }

  private static List<String> buttonTexts(final Container container) {
    final List<String> texts = new ArrayList<>();
    for (final Component child : container.getComponents()) {
      if (child instanceof JButton button) {
        texts.add(button.getText());
      } else if (child instanceof Container inner) {
        texts.addAll(buttonTexts(inner));
      }
    }
    return texts;
  }

  /** The page's one column, laid out in a 1440 x 900 window. */
  private static Component givenColumnLaidOut(final List<Path> recentGames) {
    final StartPage page = new StartPage(() -> {}, () -> {}, game -> {}, recentGames);
    page.setSize(1424, 861);
    page.doLayout();
    return page.getComponent(0);
  }
}
