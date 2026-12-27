package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Map look's simple makers: dice, signs, names. */
final class MarkerPicturesTest {
  @DisplayName("A die shows as many pips as its side, in a tone that reads on its color")
  @Test
  void dieShowsItsPips() {
    // given a white die, whose pips are dark
    final Color pips = MarkerPictures.readableOn(Color.WHITE);

    // when
    final long one = pixelsOf(MarkerPictures.die(1, Color.WHITE, 32), pips);
    final long five = pixelsOf(MarkerPictures.die(5, Color.WHITE, 32), pips);
    final long onRed = pixelsOf(MarkerPictures.die(5, new Color(0xC62828), 32), Color.WHITE);

    // then
    assertThat(one).as("one pip").isPositive();
    // a pip's soft edge falls a little differently from place to place
    assertThat(five).as("five pips, each about as big as the one").isBetween(4 * one, 6 * one);
    assertThat(onRed).as("white pips on a dark die").isBetween(4 * one, 6 * one);
    assertThat(pixelsOf(MarkerPictures.die(12, Color.WHITE, 32), pips))
        .as("a number beyond six sides")
        .isPositive();
  }

  @DisplayName("A die's file says its side and whether it is thrown, a hit or ignored")
  @Test
  void dieOfItsFile() {
    final Color[] colors = {Color.WHITE, Color.RED, Color.GRAY};

    assertThat(pixelsOf(MarkerPictures.dieOf("4.png", colors, 32), Color.WHITE))
        .as("thrown, in the first color")
        .isGreaterThan(300);
    assertThat(pixelsOf(MarkerPictures.dieOf("4_hit.png", colors, 32), Color.RED))
        .as("a hit, in the second")
        .isGreaterThan(300);
    assertThat(pixelsOf(MarkerPictures.dieOf("12_ignored.png", colors, 32), Color.GRAY))
        .as("ignored, in the third; a side of two digits")
        .isGreaterThan(300);
  }

  @DisplayName("Every sign is a picture of the size asked, drawn in its color")
  @Test
  void signsHaveTheirSizeAndColor() {
    for (final MarkerPictures.Sign sign : MarkerPictures.Sign.values()) {
      final BufferedImage picture = MarkerPictures.sign(sign, Color.RED, 24);

      assertThat(picture.getWidth() + "x" + picture.getHeight()).as("%s", sign).isEqualTo("24x24");
      assertThat(pixelsOf(picture, Color.RED)).as("%s in red", sign).isGreaterThan(20);
      assertThat(new Color(picture.getRGB(23, 0), true).getAlpha())
          .as("%s: see-through around it", sign)
          .isZero();
    }
  }

  @DisplayName("A name's picture is as high as asked and as wide as the name needs")
  @Test
  void nameIsAsWideAsItNeeds() {
    // when
    final BufferedImage small = MarkerPictures.name("Rome", Color.BLACK, 14);
    final BufferedImage big = MarkerPictures.name("Rome", Color.BLACK, 28);
    final BufferedImage longer = MarkerPictures.name("Western Rome", Color.BLACK, 14);

    // then
    assertThat(pixelsOf(small, Color.BLACK)).as("the letters").isPositive();
    assertThat(big.getHeight()).as("twice the size").isGreaterThan(small.getHeight() * 3 / 2);
    assertThat(longer.getWidth()).as("a longer name").isGreaterThan(small.getWidth() * 2);
  }

  /** How many pixels have just this color: the inside of a shape, without its soft edges. */
  private static long pixelsOf(final BufferedImage picture, final Color color) {
    return IntStream.range(0, picture.getWidth() * picture.getHeight())
        .filter(
            i -> picture.getRGB(i % picture.getWidth(), i / picture.getWidth()) == color.getRGB())
        .count();
  }
}
