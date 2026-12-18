package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Draw tool's labels and pictures: their file, a resize, and the relief that shows them. */
final class LabelsTest {
  private static final Rectangle MAP = new Rectangle(200, 150);

  @TempDir Path folder;

  @DisplayName("The labels file reads back the same items, odd characters in texts included")
  @Test
  void roundTrips() {
    // given
    final List<Labels.Item> items =
        List.of(
            new Labels.Text(
                new Point(40, 30),
                "Semi;colon = equals\nsecond line \\ back – Österreich 東京",
                Labels.Preset.SEA_LABEL,
                21,
                new Color(0x12AB34)),
            Labels.Text.of(new Point(-5, 900), "", Labels.Preset.REGION_TITLE),
            new Labels.Picture(new Point(100, 80), "castle;1.png", 1.5));

    // when
    final Optional<List<Labels.Item>> read = Labels.parse(Labels.text(items));

    // then
    assertThat(read).as("the same items").contains(items);
  }

  @DisplayName("A freehand river keeps its ends and a point every few px, not every mouse move")
  @Test
  void thinsFreehandRivers() {
    // given a line with a point per pixel
    final List<Point> moves =
        IntStream.rangeClosed(0, 60).mapToObj(x -> new Point(x, 10)).toList();

    // when
    final Labels.River river = Labels.River.of(moves);

    // then
    assertThat(river.points().getFirst()).as("its start").isEqualTo(new Point(0, 10));
    assertThat(river.points().getLast()).as("its end").isEqualTo(new Point(60, 10));
    assertThat(river.points()).as("about one point in 6").hasSizeBetween(10, 12);
  }

  @DisplayName("Stamps read back from the labels file with kind, size and color")
  @Test
  void roundTripsStamps() {
    // given
    final List<Labels.Item> items =
        List.of(
            Labels.Stamp.of(new Point(40, 30), Labels.Stamp.Kind.CAPITAL),
            new Labels.Stamp(
                new Point(-3, 700), Labels.Stamp.Kind.COMPASS_ROSE, 91, new Color(0x123456)),
            Labels.Text.of(new Point(5, 5), "Rome", Labels.Preset.SMALL_NOTE));

    // when
    final Optional<List<Labels.Item>> read = Labels.parse(Labels.text(items));

    // then
    assertThat(read).as("the same items").contains(items);
  }

  @DisplayName("A stamp's kind is written by its fixed key, not its title")
  @Test
  void writesStampKey() {
    // given
    final Labels.Stamp compass = Labels.Stamp.of(new Point(1, 2), Labels.Stamp.Kind.COMPASS_ROSE);

    // when
    final String text = Labels.text(List.of(compass));

    // then
    assertThat(text).as("the key").contains("stamp;1;2;COMPASS_ROSE;64;2f5f8a");
  }

  @DisplayName("A stamp of a kind not known makes the file unread, so no save drops its line")
  @Test
  void refusesUnknownStamp() {
    // given
    final String text = "stamp;1;2;CITY;24;a23b2a\nstamp;1;2;DRAGON;24;a23b2a\n";

    // when
    final Optional<List<Labels.Item>> read = Labels.parse(text);

    // then
    assertThat(read).as("not read").isEmpty();
  }

  @DisplayName("Every stamp draws inside its bounds, nothing outside, the same each time")
  @Test
  void stampsDrawInBounds() {
    for (final Labels.Stamp.Kind kind : Labels.Stamp.Kind.values()) {
      // given
      final Labels.Stamp stamp = new Labels.Stamp(new Point(60, 50), kind, 40, kind.color);
      final Labels.Layer layer = Labels.Layer.of(List.of(stamp), Optional.empty());

      // when
      final BufferedImage first = givenDrawn(layer);
      final BufferedImage second = givenDrawn(Labels.Layer.of(List.of(stamp), Optional.empty()));

      // then
      final Rectangle bounds = layer.bounds(stamp);
      int inside = 0;
      for (int y = 0; y < MAP.height; y++) {
        for (int x = 0; x < MAP.width; x++) {
          final boolean drawn = first.getRGB(x, y) != 0;
          if (!bounds.contains(x, y)) {
            assertThat(drawn).as("%s: nothing outside, at %d, %d", kind, x, y).isFalse();
          } else if (drawn) {
            inside++;
          }
          assertThat(second.getRGB(x, y))
              .as("%s: the same pixel again at %d, %d", kind, x, y)
              .isEqualTo(first.getRGB(x, y));
        }
      }
      assertThat(inside).as("%s drawn", kind).isGreaterThan(40);
      assertThat(bounds.width).as("%s about its size", kind).isBetween(20, 60);
    }
  }

  private static BufferedImage givenDrawn(final Labels.Layer layer) {
    final BufferedImage image =
        new BufferedImage(MAP.width, MAP.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = image.createGraphics();
    layer.paint(g, MAP);
    g.dispose();
    return image;
  }

  @DisplayName("A labels file with a line that does not read is not read at all")
  @Test
  void refusesUnreadLine() {
    // given
    final String text =
        "text;1;2;Territory name;18;000000;Rome\ntext;x;2;Sea name;18;000000;Sea\n";

    // when
    final Optional<List<Labels.Item>> read = Labels.parse(text);

    // then
    assertThat(read).as("not read").isEmpty();
  }

  @DisplayName("A resize scales the items' places, a text's size and a picture's scale")
  @Test
  void scales() {
    // given
    final List<Labels.Item> items =
        List.of(
            Labels.Text.of(new Point(40, 30), "Rome", Labels.Preset.LARGE_LABEL),
            new Labels.Picture(new Point(100, 80), "castle.png", 1),
            Labels.Stamp.of(new Point(10, 20), Labels.Stamp.Kind.PORT));
    final Labels.Stamp tiny =
        new Labels.Stamp(new Point(10, 20), Labels.Stamp.Kind.TOWN, 2, Color.RED);

    // when
    final List<Labels.Item> scaled = Labels.scaled(items, 2, 2);
    final List<Labels.Item> shrunk = Labels.scaled(List.of(tiny), 0.25, 0.25);

    // then
    assertThat(scaled.get(0))
        .as("the text twice as far and big")
        .isEqualTo(
            new Labels.Text(
                new Point(80, 60),
                "Rome",
                Labels.Preset.LARGE_LABEL,
                Labels.Preset.LARGE_LABEL.size * 2,
                Labels.Preset.LARGE_LABEL.color));
    assertThat(scaled.get(1))
        .as("the picture too")
        .isEqualTo(new Labels.Picture(new Point(200, 160), "castle.png", 2));
    assertThat(scaled.get(2))
        .as("the stamp twice as far and big")
        .isEqualTo(
            new Labels.Stamp(
                new Point(20, 40), Labels.Stamp.Kind.PORT, 48, Labels.Stamp.Kind.PORT.color));
    assertThat(((Labels.Stamp) shrunk.getFirst()).size()).as("a stamp at least 1").isEqualTo(1);
  }

  @DisplayName("A second alike item added or removed counts as changed where it lies")
  @Test
  void changedCountsDuplicates() {
    // given
    final Labels.Item rome = Labels.Text.of(new Point(60, 50), "Rome", Labels.Preset.SMALL_NOTE);

    // when
    final Optional<Rectangle> added =
        Labels.changed(List.of(rome), List.of(rome, rome), Optional.empty());
    final Optional<Rectangle> removed =
        Labels.changed(List.of(rome, rome), List.of(rome), Optional.empty());

    // then
    assertThat(added.map(r -> r.contains(60, 50))).as("added").contains(true);
    assertThat(removed.map(r -> r.contains(60, 50))).as("removed").contains(true);
  }

  @DisplayName("An item's place and color cannot be changed from outside, and has no alpha")
  @Test
  void keepsItsValues() {
    // given
    final Point at = new Point(10, 20);
    final Labels.Text text =
        new Labels.Text(at, "A", Labels.Preset.SMALL_NOTE, 12, new Color(0x80112233, true));

    // when
    at.translate(5, 5);
    text.at().translate(5, 5);

    // then
    assertThat(text.at()).as("where it was made").isEqualTo(new Point(10, 20));
    assertThat(text.color().getAlpha()).as("solid").isEqualTo(255);
    assertThat(text.color().getRGB() & 0xFFFFFF).as("its color").isEqualTo(0x112233);
  }

  @DisplayName("The relief draws a label and a picture inside their bounds, nothing outside")
  @Test
  void reliefDrawsItemsInBounds() throws Exception {
    // given a text and a red picture
    final Path pictures = Files.createDirectories(folder.resolve(Labels.PICTURES));
    final BufferedImage red = new BufferedImage(20, 10, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = red.createGraphics();
    g.setColor(Color.RED);
    g.fillRect(0, 0, 20, 10);
    g.dispose();
    ImageIO.write(red, "png", pictures.resolve("red.png").toFile());
    final List<Labels.Item> items =
        List.of(
            Labels.Text.of(new Point(60, 50), "Rome", Labels.Preset.LARGE_LABEL),
            new Labels.Picture(new Point(150, 110), "red.png", 2));
    final Labels.Layer layer = Labels.Layer.of(items, Optional.of(folder));

    // when
    final BufferedImage with = givenRelief(layer);
    final BufferedImage without = givenRelief(Labels.Layer.NONE);

    // then
    final Rectangle text = layer.bounds(items.get(0));
    final Rectangle picture = layer.bounds(items.get(1));
    assertThat(picture)
        .as("the picture at twice its size")
        .isEqualTo(new Rectangle(130, 100, 40, 20));
    int inText = 0;
    for (int y = 0; y < MAP.height; y++) {
      for (int x = 0; x < MAP.width; x++) {
        final boolean differs = with.getRGB(x, y) != without.getRGB(x, y);
        if (!text.contains(x, y) && !picture.contains(x, y)) {
          assertThat(differs).as("nothing drawn outside, at %d, %d", x, y).isFalse();
        } else if (differs && text.contains(x, y)) {
          inText++;
        }
      }
    }
    assertThat(inText).as("the text drawn").isPositive();
    assertThat(with.getRGB(150, 110)).as("the picture drawn").isEqualTo(Color.RED.getRGB());
  }

  private static BufferedImage givenRelief(final Labels.Layer layer) {
    return ReliefMaker.make(
        MAP,
        Map.of(),
        Set.of(),
        new ReliefMaker.Look(50, EnumSet.noneOf(ReliefMaker.Touch.class)),
        Map.of(),
        Optional.empty(),
        layer, (x, y) -> MapCanvas.SEA.getRGB());
  }

  @DisplayName("A river reads back from its line in the labels file; one of a single point does not")
  @Test
  void riverRoundTrips() {
    // given
    final List<Labels.Item> items =
        List.of(
            new Labels.River(
                List.of(new Point(10, 20), new Point(-5, 40), new Point(90, 41)),
                6,
                new Color(0x3366AA)));

    // when
    final String text = Labels.text(items);
    final Optional<List<Labels.Item>> read = Labels.parse(text);
    final Optional<List<Labels.Item>> single = Labels.parse("river;4;3366aa;10,20\n");

    // then
    assertThat(text).as("its line").contains("river;6;3366aa;10,20 -5,40 90,41\n");
    assertThat(read).as("the same river").contains(items);
    assertThat(single).as("a river of one point is no river").isEmpty();
  }

  @DisplayName("A resize scales a river's points and its width")
  @Test
  void scalesRiver() {
    // given
    final Labels.River river =
        new Labels.River(List.of(new Point(10, 20), new Point(30, 5)), 4, Color.BLUE);

    // when
    final List<Labels.Item> scaled = Labels.scaled(List.of(river), 2, 3);

    // then
    assertThat(scaled)
        .as("each point scaled, the width by the mean factor")
        .containsExactly(
            new Labels.River(List.of(new Point(20, 60), new Point(60, 15)), 10, Color.BLUE));
  }

  @DisplayName("A river is drawn into the relief inside its bounds, and chosen only near its line")
  @Test
  void riverDrawnAndChosen() {
    // given a river from the top left to the bottom right
    final Labels.River river =
        new Labels.River(
            List.of(new Point(20, 20), new Point(100, 30), new Point(180, 130)), 6, Color.BLUE);
    final Labels.Layer layer = Labels.Layer.of(List.of(river), Optional.empty());

    // when
    final BufferedImage with = givenRelief(layer);
    final BufferedImage without = givenRelief(Labels.Layer.NONE);

    // then
    final Rectangle bounds = layer.bounds(river);
    int drawn = 0;
    for (int y = 0; y < MAP.height; y++) {
      for (int x = 0; x < MAP.width; x++) {
        final boolean differs = with.getRGB(x, y) != without.getRGB(x, y);
        assertThat(differs && !bounds.contains(x, y))
            .as("nothing drawn outside, at %d, %d", x, y)
            .isFalse();
        drawn += differs ? 1 : 0;
      }
    }
    assertThat(drawn).as("the river drawn").isGreaterThan(200);
    assertThat(with.getRGB(20, 20)).as("its color at its start").isEqualTo(Color.BLUE.getRGB());
    assertThat(layer.itemAt(new Point(22, 23))).as("chosen beside its line").contains(0);
    assertThat(layer.itemAt(new Point(40, 120)))
        .as("not chosen far from it, though inside its bounds")
        .isEmpty();
  }
}
