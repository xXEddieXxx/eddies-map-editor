package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.PuPictures.Kind;
import eddies.mapeditor.PuPictures.Style;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Map look's PU look: the pictures the editor draws for the PU values. */
final class PuPicturesTest {
  @TempDir Path map;

  private static int alpha(final BufferedImage picture, final int x, final int y) {
    return picture.getRGB(x, y) >>> 24;
  }

  /** How many pixels have just this color: the inside of a shape or number, without its edges. */
  private static long pixelsOf(final BufferedImage picture, final Color color) {
    return IntStream.range(0, picture.getWidth() * picture.getHeight())
        .map(i -> picture.getRGB(i % picture.getWidth(), i / picture.getWidth()))
        .filter(rgb -> rgb >>> 24 > 200 && (rgb & 0xFFFFFF) == (color.getRGB() & 0xFFFFFF))
        .count();
  }

  @DisplayName("A coin is round with the number on it; a number alone has nothing behind it")
  @Test
  void drawsCoinAndNumber() {
    // given
    final Style coin = new Style(Kind.COIN, Color.YELLOW, Color.BLUE, 40);
    final Style number = new Style(Kind.NUMBER, Color.YELLOW, Color.BLUE, 40);

    // when
    final BufferedImage onCoin = PuPictures.draw(coin, 12);
    final BufferedImage alone = PuPictures.draw(number, 12);

    // then
    assertThat(onCoin.getWidth()).as("as big as asked").isEqualTo(40);
    assertThat(alpha(onCoin, 0, 0)).as("round: nothing in the corner").isZero();
    assertThat(new Color(onCoin.getRGB(20, 5)))
        .as("the coin above the number")
        .isEqualTo(Color.YELLOW);
    assertThat(pixelsOf(onCoin, Color.BLUE)).as("the number on it").isPositive();
    assertThat(pixelsOf(alone, Color.YELLOW)).as("no coin behind a number alone").isZero();
    assertThat(pixelsOf(alone, Color.BLUE))
        .as("and the number bigger, with the whole picture to itself")
        .isGreaterThan(pixelsOf(onCoin, Color.BLUE));
  }

  @DisplayName("Make pictures writes PUs/<value>.png for every value")
  @Test
  void writesAPictureForEveryValue() throws Exception {
    // when
    PuPictures.write(map, Style.FIRST, List.of(1, 10));

    // then
    assertThat(map.resolve("PUs")).as("the folder the game looks in").isDirectory();
    for (final String name : List.of("1.png", "10.png")) {
      final BufferedImage read = ImageIO.read(map.resolve("PUs").resolve(name).toFile());
      assertThat(read.getWidth()).as(name + " reads, at the style's size").isEqualTo(28);
    }
    try (Stream<Path> made = Files.list(map.resolve("PUs"))) {
      assertThat(made.filter(f -> f.toString().endsWith(".png")))
          .as("no picture for a value not asked")
          .hasSize(2);
    }
  }
}
