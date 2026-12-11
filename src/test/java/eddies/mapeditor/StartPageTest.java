package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JButton;
import javax.swing.JPanel;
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
    final StartPage page = givenStartPage(List.of());

    // when
    final List<String> buttons = buttonTexts(page);

    // then
    assertThat(buttons).as("the way to About before a map is open").contains("About ›");
  }

  @DisplayName(
      "The start page has four cards side by side: Open, New, Draw a map and the tutorial")
  @Test
  void fourCards() {
    // given
    final StartPage page = givenStartPage(List.of());

    // when
    final List<Component> cards = cards(page);

    // then
    assertThat(cards.stream().map(card -> card.getAccessibleContext().getAccessibleName()))
        .as("the four ways to start")
        .containsExactly("Open a map…", "New map…", "Draw a map…", "Your first map…");
  }

  private static StartPage givenStartPage(final List<Path> recentGames) {
    return new StartPage(
        () -> {}, () -> {}, () -> {}, () -> {}, game -> {}, game -> {}, recentGames);
  }

  /** The panels that act as buttons, named for screen readers. */
  private static List<Component> cards(final Container container) {
    final List<Component> cards = new ArrayList<>();
    for (final Component child : container.getComponents()) {
      if (child instanceof JPanel panel
          && panel.getAccessibleContext().getAccessibleName() != null) {
        cards.add(panel);
      } else if (child instanceof Container inner) {
        cards.addAll(cards(inner));
      }
    }
    return cards;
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
    final StartPage page = givenStartPage(recentGames);
    page.setSize(1424, 861);
    page.doLayout();
    return page.getComponent(0);
  }
}
