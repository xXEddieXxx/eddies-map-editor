package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The held picture as one value per step, its tiles copied only where a change touches them. */
final class PictureTilesTest {

  /** 600 x 300: three columns of 256 px tiles, the last 88 wide, and two rows, the last 44 high. */
  private static BufferedImage givenPicture() {
    final BufferedImage picture = new BufferedImage(600, 300, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(new Color(40, 120, 200));
    g.fillRect(0, 0, 600, 300);
    g.setColor(new Color(90, 160, 60));
    g.fillRect(100, 50, 400, 200);
    g.dispose();
    return picture;
  }

  private static BufferedImage givenPart(final int width, final int height, final Color color) {
    final BufferedImage part = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = part.createGraphics();
    g.setColor(color);
    g.fillRect(0, 0, width, height);
    g.dispose();
    return part;
  }

  private static int[] pixelsOf(final BufferedImage picture) {
    return picture.getRGB(
        0, 0, picture.getWidth(), picture.getHeight(), null, 0, picture.getWidth());
  }

  @DisplayName("A change copies only the tiles it touches and shares the others")
  @Test
  void copiesOnlyTouchedTiles() {
    // given
    final BufferedImage picture = givenPicture();
    final int[] before = pixelsOf(picture);
    final PictureTiles first = PictureTiles.of(picture);

    // when a part inside tile 1_0, then one inside tile 0_1
    final PictureTiles one = first.with(givenPart(10, 10, Color.RED), new Point(300, 100));
    final PictureTiles two = one.with(givenPart(10, 10, Color.BLACK), new Point(20, 270));

    // then
    assertThat(pixelsOf(picture))
        .as("the picture held shows no value until shown")
        .isEqualTo(before);
    assertThat(one.differingTiles(first)).as("one tile changed").containsExactly(new Point(1, 0));
    assertThat(two.differingTiles(one)).as("then another").containsExactly(new Point(0, 1));
    assertThat(one.heldTiles())
        .as("the first change holds its tile and the first version of the one changed after it")
        .hasSize(2);
    assertThat(two.heldTiles())
        .as("the second holds its two tiles, one of them the first change's very tile")
        .hasSize(2)
        .anyMatch(tile -> one.heldTiles().stream().anyMatch(t -> t == tile));
    assertThat(first.with(first.region(new Rectangle(280, 80, 50, 50)), new Point(280, 80)))
        .as("its own pixels put back: no change, the same value")
        .isSameAs(first);
  }

  @DisplayName("Each value keeps its pixels: showing one gives back exactly what it had")
  @Test
  void showsEachValueExactly() {
    // given a change, undone, and another made instead
    final BufferedImage picture = givenPicture();
    final int[] before = pixelsOf(picture);
    final PictureTiles first = PictureTiles.of(picture);
    final PictureTiles drawn = first.with(givenPart(40, 40, Color.RED), new Point(240, 240));
    drawn.show();
    final int[] withRed = pixelsOf(picture);
    first.show();
    final int[] undone = pixelsOf(picture);
    final PictureTiles other = first.with(givenPart(20, 20, Color.BLACK), new Point(10, 10));

    // when
    other.show();

    // then
    assertThat(withRed).as("the change in the picture once shown").isNotEqualTo(before);
    assertThat(undone).as("the first value shown again: every pixel as before").isEqualTo(before);
    assertThat(picture.getRGB(250, 250))
        .as("the other value has not the undone change")
        .isEqualTo(before[250 * 600 + 250]);
    assertThat(picture.getRGB(15, 15)).as("but its own").isEqualTo(Color.BLACK.getRGB());
    assertThat(drawn.region(new Rectangle(0, 0, 600, 300)))
        .as("the undone value keeps its pixels, whatever the picture shows")
        .satisfies(region -> assertThat(pixelsOf(region)).isEqualTo(withRed));
  }

  @DisplayName("A region put across tile borders and over the edges reads back as put")
  @Test
  void regionAcrossTilesAndEdges() {
    // given
    final BufferedImage picture = givenPicture();
    final PictureTiles first = PictureTiles.of(picture);
    final BufferedImage part = givenPart(120, 80, Color.MAGENTA);
    part.setRGB(0, 0, 0x00FFFFFF);

    // when across the four tiles about 512,256 and over the right and bottom edges
    final PictureTiles laid = first.with(part, new Point(500, 240));
    final BufferedImage read = laid.region(new Rectangle(490, 230, 140, 100));

    // then
    assertThat(laid.differingTiles(first))
        .as("the tiles it touches inside the picture")
        .containsExactlyInAnyOrder(
            new Point(1, 0), new Point(2, 0), new Point(1, 1), new Point(2, 1));
    assertThat(read.getRGB(10, 10)).as("its first pixel as put, see-through").isEqualTo(0x00FFFFFF);
    assertThat(read.getRGB(11, 11)).as("its pixels").isEqualTo(Color.MAGENTA.getRGB());
    assertThat(read.getRGB(109, 69))
        .as("in the last tile, at the corner")
        .isEqualTo(Color.MAGENTA.getRGB());
    assertThat(read.getRGB(5, 5)).as("beside it the picture").isEqualTo(picture.getRGB(495, 235));
    assertThat(read.getRGB(120, 80)).as("beyond the picture: see-through").isZero();
    assertThat(first.region(new Rectangle(500, 240, 100, 60)).getRGB(50, 30))
        .as("the value before has the picture's pixels")
        .isEqualTo(picture.getRGB(550, 270));
  }
}
