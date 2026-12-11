package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.JToggleButton;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import eddies.mapeditor.MakerIcon.Glyph;

final class MakerIconTest {
  private static final Color LAND = new Color(0xE9DDB5);

  private static long pixelsOf(final MakerIcon icon, final Component on, final Color color) {
    final BufferedImage picture = givenPicture();
    final Graphics2D g = picture.createGraphics();
    icon.paintIcon(on, g, 0, 0);
    g.dispose();
    return Arrays.stream(picture.getRGB(0, 0, 32, 32, null, 0, 32))
        .filter(pixel -> pixel == color.getRGB())
        .count();
  }

  @DisplayName(
      "A filled icon has the color where its closed lines go round an area: a rectangle wholly,"
          + " a brush its head; none while its button is off")
  @Test
  void filledIconShowsItsColor() {
    // given
    final JToggleButton off = new JToggleButton();
    off.setEnabled(false);

    // when
    final long rectangle =
        pixelsOf(new MakerIcon(Glyph.RECTANGLE, 32).filled(LAND), new JToggleButton(), LAND);
    final long brush =
        pixelsOf(new MakerIcon(Glyph.BRUSH, 32).filled(LAND), new JToggleButton(), LAND);
    final long outline = pixelsOf(new MakerIcon(Glyph.RECTANGLE, 32), new JToggleButton(), LAND);
    final long disabled = pixelsOf(new MakerIcon(Glyph.RECTANGLE, 32).filled(LAND), off, LAND);

    // then
    assertThat(rectangle).as("the rectangle's inside, most of the icon").isGreaterThan(200);
    assertThat(brush)
        .as("the brush's head alone: an accent, so the brush still reads")
        .isBetween(5L, 80L);
    assertThat(outline).as("an outline has none of it").isZero();
    assertThat(disabled).as("nor a tool that is off").isZero();
  }

  private static BufferedImage givenPicture() {
    return new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
  }

  @DisplayName("Each icon draws something, also without a component around it")
  @ParameterizedTest
  @EnumSource(Glyph.class)
  void drawsTheGlyph(final Glyph glyph) {
    final BufferedImage picture = givenPicture();
    final Graphics2D g = picture.createGraphics();

    new MakerIcon(glyph, 32).paintIcon(null, g, 0, 0);
    g.dispose();

    assertThat(
            Arrays.stream(picture.getRGB(0, 0, 32, 32, null, 0, 32))
                .anyMatch(pixel -> pixel >>> 24 != 0))
        .as("%s has a drawing", glyph)
        .isTrue();
  }
}
