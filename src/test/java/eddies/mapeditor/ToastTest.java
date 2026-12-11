package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.awt.Component;
import java.awt.Rectangle;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

final class ToastTest {

  @DisplayName("A toast shows at the bottom centre above everything and never takes the focus")
  @Test
  void showsAboveEverything() {
    final JRootPane window = givenWindow();

    Dialogs.toast(window.getContentPane(), "✓ Saved");

    final JLayeredPane layers = window.getLayeredPane();
    final Toast toast = Toast.shown(layers).orElseThrow();
    assertThat(layers.getLayer(toast)).as("above the tools").isEqualTo(JLayeredPane.POPUP_LAYER);
    assertThat(toast.getAccessibleContext().getAccessibleDescription())
        .as("the words, also for screen readers")
        .isEqualTo("✓ Saved");
    assertThat(toast.isFocusable()).as("typing goes on where it was").isFalse();
    assertThat(List.of(toast.getComponents()))
        .as("its buttons do not take the focus either")
        .filteredOn(JButton.class::isInstance)
        .noneMatch(Component::isFocusable);
    assertThat(toast.getX() + toast.getWidth() / 2)
        .as("centred")
        .isCloseTo(layers.getWidth() / 2, within(1));
    assertThat(toast.getY() + toast.getHeight())
        .as("16 px above the bottom")
        .isEqualTo(layers.getHeight() - 16);
  }

  @DisplayName("A long toast wraps onto more lines instead of being cut: every word shows")
  @Test
  void longToastWraps() {
    // given
    final JRootPane window = givenWindow();
    final String news =
        "! Not drawn: start and end a border line near another border, the map's edge, or back at"
            + " its start, so that the areas beside it close.";

    // when
    Dialogs.toast(window.getContentPane(), "✓ Saved");
    final int oneLine = Toast.shown(window.getLayeredPane()).orElseThrow().getHeight();
    Dialogs.toast(window.getContentPane(), news);

    // then
    final Toast toast = Toast.shown(window.getLayeredPane()).orElseThrow();
    final String shown =
        List.of(toast.getComponents()).stream()
            .filter(javax.swing.JLabel.class::isInstance)
            .map(c -> ((javax.swing.JLabel) c).getText())
            .findFirst()
            .orElseThrow();
    assertThat(shown)
        .as("the whole text, none of it cut")
        .startsWith("<html>")
        .contains("so that the areas beside it close.")
        .doesNotContain("…");
    assertThat(toast.getHeight()).as("on more than one line").isGreaterThan(oneLine);
    assertThat(toast.getWidth()).as("no wider than a toast may be").isLessThanOrEqualTo(480);
  }

  @DisplayName(
      "A toast's action shows its word under the editor's look: in the toast's light text color,"
          + " also after the look has styled the button")
  @Test
  void actionsWordShows() throws Exception {
    // given the editor's look, which styles a button again when its style class is set
    final javax.swing.LookAndFeel before = javax.swing.UIManager.getLookAndFeel();
    Theme.install();
    com.formdev.flatlaf.FlatLightLaf.setup();
    final List<Double> contrasts = new java.util.ArrayList<>();

    // when
    try {
      final JRootPane window = givenWindow();
      Dialogs.toast(window.getContentPane(), "✓ Territories made: 185 added", "Undo", () -> {});
      final Toast toast = Toast.shown(window.getLayeredPane()).orElseThrow();
      List.of(toast.getComponents())
          .forEach(
              part -> contrasts.add(Theme.contrast(part.getForeground(), toast.getBackground())));
    } finally {
      Theme.uninstall();
      javax.swing.UIManager.setLookAndFeel(before);
    }

    // then
    assertThat(contrasts)
        .as("the text, Undo and the × all read on the toast's dark ground")
        .hasSize(3)
        .allMatch(contrast -> contrast >= 4.5);
  }

  @DisplayName("A new toast replaces the one showing")
  @Test
  void oneAtATime() {
    final JRootPane window = givenWindow();

    Dialogs.toast(window, "✓ Saved");
    Dialogs.toast(window, "✓ Copied 12 files into sounds/");

    assertThat(List.of(window.getLayeredPane().getComponents()))
        .as("only the newest shows")
        .filteredOn(Toast.class::isInstance)
        .singleElement()
        .extracting(toast -> toast.getAccessibleContext().getAccessibleDescription())
        .isEqualTo("✓ Copied 12 files into sounds/");
  }

  @DisplayName("A toast's action runs once and closes the toast")
  @Test
  void actionClosesToast() {
    final JRootPane window = givenWindow();
    final AtomicInteger shown = new AtomicInteger();
    Dialogs.toast(
        window, "Saved. The old file stays as minimap.xml.bak", "Show", shown::incrementAndGet);
    final Toast toast = Toast.shown(window.getLayeredPane()).orElseThrow();

    List.of(toast.getComponents()).stream()
        .filter(c -> c instanceof JButton button && button.getText().equals("Show"))
        .map(JButton.class::cast)
        .findFirst()
        .orElseThrow()
        .doClick();

    assertThat(shown.get()).as("the action ran").isEqualTo(1);
    assertThat(Toast.shown(window.getLayeredPane())).as("the toast is gone").isEmpty();
  }

  @DisplayName(
      "A word too long for a line is cut in its middle, so the toast's action and × stay beside"
          + " the text")
  @Test
  void longTextKeepsButtonsInSight() {
    final JRootPane window = givenWindow();
    final String text =
        "✓ Saved. The old file stays as " + "very_long_game_name_".repeat(10) + ".bak";

    Dialogs.toast(window, text, "Show", () -> {});

    final Toast toast = Toast.shown(window.getLayeredPane()).orElseThrow();
    toast.doLayout();
    final Rectangle inside = new Rectangle(toast.getSize());
    assertThat(List.of(toast.getComponents()))
        .as("every part inside the toast")
        .allMatch(part -> inside.contains(part.getBounds()));
    assertThat(List.of(toast.getComponents()))
        .as("the long word cut in its middle, the words before it whole, all of it in the tool tip")
        .filteredOn(JLabel.class::isInstance)
        .map(JLabel.class::cast)
        .singleElement()
        .satisfies(
            label ->
                assertThat(label.getText())
                    .contains("✓ Saved. The old file stays as very_long", "…")
                    .endsWith(".bak</div></html>"))
        .satisfies(label -> assertThat(label.getToolTipText()).isEqualTo(text));
  }

  @DisplayName("A component outside any window shows no toast and does not fail")
  @Test
  void nothingWithoutWindow() {
    final JPanel alone = new JPanel();

    Dialogs.toast(alone, "✓ Saved");

    assertThat(alone.getComponentCount()).as("nothing added anywhere").isZero();
  }

  private static JRootPane givenWindow() {
    final JRootPane window = new JRootPane();
    window.setSize(1100, 700);
    window.doLayout();
    return window;
  }
}
