package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.util.PointFileReaderWriter;

/** Draw's From another map…: another map's folder read, placed on the sheet, its picture cut. */
final class OtherMapTest {
  static final Color A_COLOR = new Color(200, 60, 60);
  static final Color GULF_COLOR = new Color(80, 120, 200);

  @TempDir Path folder;

  /**
   * A map of 200 x 100 with map.yml at its top and its files in map/: land A at 20..100 x 20..80,
   * a triangle T of land at 120..180 x 85..99, and the sea zone Gulf at 105..180 x 20..80, which
   * the game marks as water, with the island I at 160..170 x 40..50 in it; the picture A, T and I
   * red, Gulf blue, a black line between A and Gulf at 101..104.
   */
  static Path givenOtherMap(final Path in) throws IOException {
    final Path root = Files.createDirectories(in.resolve("other"));
    final Path map = Files.createDirectories(root.resolve("map"));
    Files.writeString(
        root.resolve("map.yml"),
        "map_name: Other\ngames:\n- game_name: Other\n  file_name: games/other.xml\n");
    Files.createDirectories(root.resolve("games"));
    Files.writeString(
        root.resolve("games/other.xml"),
        "<game><map><territory name=\"A\"/><territory water=\"true\" name=\"Gulf\"/>"
            + "<territory name=\"T\"/><territory name=\"I\"/></map></game>");
    Files.writeString(map.resolve("map.properties"), "map.width=200\nmap.height=100\n");
    PointFileReaderWriter.writeOneToManyPolygons(
        map.resolve(MapFiles.POLYGONS),
        Map.of(
            "A", List.of(rectangle(20, 20, 100, 80)),
            "Gulf", List.of(rectangle(105, 20, 180, 80)),
            "T",
                List.of(new Polygon(new int[] {120, 180, 120}, new int[] {85, 85, 99}, 3)),
            "I",
                List.of(rectangle(160, 40, 170, 50))));
    PointFileReaderWriter.writeOneToOne(
        map.resolve("centers.txt"),
        Map.of(
            "A", new Point(60, 50),
            "Gulf", new Point(120, 50),
            "T", new Point(135, 90),
            "I", new Point(165, 45)));
    final BufferedImage tile = new BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = tile.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 256, 256);
    g.setColor(A_COLOR);
    g.fillRect(20, 20, 81, 60);
    g.fillRect(120, 85, 60, 15);
    g.setColor(GULF_COLOR);
    g.fillRect(105, 20, 75, 60);
    g.setColor(A_COLOR);
    g.fillRect(160, 40, 10, 10);
    g.setColor(Color.BLACK);
    g.fillRect(101, 20, 4, 60);
    // A's coast, 2 px, as maps draw one
    g.drawRect(20, 20, 80, 59);
    g.drawRect(21, 21, 78, 57);
    g.dispose();
    Files.createDirectories(map.resolve("baseTiles"));
    ImageIO.write(tile, "png", map.resolve("baseTiles/0_0.png").toFile());
    return root;
  }

  private static Polygon rectangle(
      final int left, final int top, final int right, final int bottom) {
    return new Polygon(
        new int[] {left, right, right, left}, new int[] {top, top, bottom, bottom}, 4);
  }

  @DisplayName("Another map is read from its top folder: its territories, sea zones and size")
  @Test
  void readsAnotherMap() throws Exception {
    // given
    final Path other = givenOtherMap(folder);

    // when
    final OtherMap read = OtherMap.read(other, Optional.empty());

    // then
    assertThat(read.folder()).as("its files in map/").isEqualTo(other.resolve("map"));
    assertThat(read.name()).as("named as its top folder").isEqualTo("other");
    assertThat(read.territories()).as("its territories").containsExactly("A", "Gulf", "I", "T");
    assertThat(read.isSea("Gulf")).as("water as the game says").isTrue();
    assertThat(read.isSea("A")).as("land").isFalse();
    assertThat(read.files().size()).as("its size").isEqualTo(new Dimension(200, 100));
  }

  @DisplayName("This map, a folder without territories or a picture that does not read: refused")
  @Test
  void refusesWhatCannotBeCopied() throws Exception {
    // given
    final Path other = givenOtherMap(folder);
    final Path empty = Files.createDirectories(folder.resolve("empty"));
    final Path unread = givenOtherMap(Files.createDirectories(folder.resolve("unread")));
    Files.writeString(unread.resolve("map/baseTiles/0_0.png"), "no picture");

    // when / then
    assertThatThrownBy(() -> OtherMap.read(other, Optional.of(other.resolve("map"))))
        .as("this map's own folder")
        .hasMessageContaining("That is this map");
    assertThatThrownBy(() -> OtherMap.read(empty, Optional.empty()))
        .as("no polygons.txt")
        .hasMessageContaining("no territories to copy");
    assertThatThrownBy(() -> OtherMap.read(unread, Optional.empty()))
        .as("its picture does not read")
        .hasMessageContaining("picture does not read");
    Files.writeString(unread.resolve("map/polygons.txt"), "A < (1,2) (3");
    assertThatThrownBy(() -> OtherMap.read(unread, Optional.empty()))
        .as("its polygons.txt does not read")
        .hasMessageContaining("polygons.txt or centers.txt does not read");
  }

  @DisplayName("Sea zones: from the game in either quotes with entities, else by their names")
  @Test
  void findsSeaZones() throws Exception {
    // given a game in single quotes with a numeric entity, and a map without a game
    final Path quoted = givenOtherMap(Files.createDirectories(folder.resolve("quoted")));
    Files.writeString(
        quoted.resolve("games/other.xml"),
        "<game><map><territory water='true' name='Gulf'/>"
            + "<territory name=\"Bay &#x26; Sound\" water=\"true\"/></map></game>");
    final Path gameless = givenOtherMap(Files.createDirectories(folder.resolve("gameless")));
    Files.delete(gameless.resolve("games/other.xml"));
    Files.delete(gameless.resolve("map.yml"));
    PointFileReaderWriter.writeOneToManyPolygons(
        gameless.resolve("map/" + MapFiles.POLYGONS),
        Map.of(
            "Sea Zone 1", List.of(rectangle(105, 20, 180, 80)),
            "SZ 2", List.of(rectangle(0, 0, 10, 10)),
            "Rome", List.of(rectangle(20, 20, 100, 80))));

    // when
    final OtherMap fromGame = OtherMap.read(quoted, Optional.empty());
    final OtherMap byName = OtherMap.read(gameless, Optional.empty());

    // then
    assertThat(fromGame.seaZones())
        .as("both quotes, the entity read")
        .containsOnly("Gulf", "Bay & Sound");
    assertThat(byName.seaZones()).as("named like sea zones").containsOnly("Sea Zone 1", "SZ 2");
  }

  @DisplayName("A name is put on one line and cut before what a territory's name may not have")
  @Test
  void plainNames() {
    assertThat(RedrawDialog.plain("Rome (city)")).as("cut before (").isEqualTo("Rome");
    assertThat(RedrawDialog.plain(" New\n  York ")).as("one line").isEqualTo("New York");
    assertThat(RedrawDialog.plain("(none)")).as("nothing left").isEmpty();
  }

  @DisplayName("Territories are fitted into the sheet, centered, or kept at their size")
  @Test
  void fitsOrKeepsSize() {
    // given the bounds 160 x 60 at (20, 20) and a sheet of 300 x 200
    final Rectangle bounds = new Rectangle(20, 20, 160, 60);
    final Dimension sheet = new Dimension(300, 200);

    // when
    final OtherMap.Place fit = OtherMap.Place.fit(bounds, sheet);
    final OtherMap.Place kept = OtherMap.Place.keepSize(bounds, sheet);

    // then
    assertThat(fit.scale()).as("as wide as the sheet").isEqualTo(300 / 160.0);
    assertThat(fit.at()).as("centered top to bottom").isEqualTo(new Point(0, 44));
    assertThat(fit.on(new Point(180, 80))).as("the far corner").isEqualTo(new Point(300, 157));
    assertThat(kept.scale()).as("their own size").isEqualTo(1);
    assertThat(kept.at()).as("centered").isEqualTo(new Point(70, 70));
    assertThat(kept.on(new Point(20, 20)))
        .as("their corner at the place")
        .isEqualTo(new Point(70, 70));
  }

  @DisplayName("Their part of the picture is copied only inside their outlines, and scaled")
  @Test
  void copiesPictureInsideOutlines() throws Exception {
    // given the triangle T at 120..180 x 85..99
    final OtherMap other = OtherMap.read(givenOtherMap(folder), Optional.empty());
    final List<String> t = List.of("T");

    // when
    final MapFiles.TerritoryPicture kept =
        other.picture(t, new OtherMap.Place(other.bounds(t), 1, new Point(10, 20)));
    final MapFiles.TerritoryPicture doubled =
        other.picture(t, new OtherMap.Place(other.bounds(t), 2, new Point(10, 20)));

    // then
    assertThat(kept.at()).as("where it goes").isEqualTo(new Point(10, 20));
    assertThat(kept.picture().getRGB(3, 10)).as("inside: the picture").isEqualTo(A_COLOR.getRGB());
    assertThat(kept.picture().getRGB(50, 10) >>> 24)
        .as("in its bounds but outside the triangle: see-through")
        .isZero();
    assertThat(doubled.picture().getWidth()).as("scaled").isEqualTo(2 * kept.picture().getWidth());
  }

  @DisplayName("Their part of the picture finds no room without memory")
  @Test
  void refusesWithoutMemory() throws Exception {
    // given
    final OtherMap other = OtherMap.read(givenOtherMap(folder), Optional.empty());
    final OtherMap.Place place =
        OtherMap.Place.keepSize(other.bounds(List.of("A")), new Dimension(300, 200));

    // when / then
    assertThat(other.whyNoRoom(place, 0)).as("no memory").get().asString().contains("MB more");
    assertThat(other.whyNoRoom(place, Long.MAX_VALUE)).as("room").isEmpty();
  }
}
