package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.ReliefMaker.Touch;
import java.awt.Color;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import java.util.stream.IntStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class ReliefMakerTest {
  private static final Rectangle MAP = new Rectangle(200, 150);

  @DisplayName("The relief is as big as the map and see-through inside the land")
  @Test
  void mapSizedAndClearInside() {
    final BufferedImage relief = givenRelief(EnumSet.noneOf(Touch.class));

    assertThat(relief.getWidth()).as("the map's width").isEqualTo(200);
    assertThat(relief.getHeight()).as("the map's height").isEqualTo(150);
    assertThat(alpha(relief, 65, 70))
        .as("far from every border the map shows through")
        .isZero();
  }

  @DisplayName("A coast gets a dark line")
  @Test
  void darkCoastLine() {
    final BufferedImage relief = givenRelief(EnumSet.noneOf(Touch.class));

    final Color coast = new Color(relief.getRGB(40, 70), true);

    assertThat(coast.getAlpha()).as("the line covers the map").isGreaterThan(150);
    assertThat(coast.getRed()).as("the line is dark").isLessThan(60);
  }

  @DisplayName("Light from the top left: land borders facing it are light, the others dark")
  @Test
  void lightFromTopLeft() {
    final BufferedImage relief = givenRelief(EnumSet.noneOf(Touch.class));

    final Color facing = new Color(relief.getRGB(92, 70), true);
    final Color away = new Color(relief.getRGB(88, 70), true);

    assertThat(facing.getAlpha()).as("the east land's west border is drawn").isPositive();
    assertThat(facing.getRed()).as("and lit").isGreaterThan(200);
    assertThat(away.getAlpha()).as("the west land's east border is drawn").isPositive();
    assertThat(away.getRed()).as("and in shadow").isLessThan(60);
  }

  @DisplayName("Waves follow the coast out in the sea only when asked for")
  @Test
  void wavesWhenAsked() {
    final BufferedImage without = givenRelief(EnumSet.noneOf(Touch.class));
    final BufferedImage with = givenRelief(EnumSet.of(Touch.WAVES));

    assertThat(strongestAlpha(without, 21, 28))
        .as("13 to 19 pixels out at sea nothing is drawn without waves")
        .isZero();
    assertThat(strongestAlpha(with, 21, 28))
        .as("the outer wave lies there")
        .isPositive();
  }

  @DisplayName("A sea zone inside a land territory's outline, eg a lake, is the picture's water")
  @Test
  void lakeInsideLandIsSea() {
    // given one land territory over the whole map with a lake inside its outline (issue #114)
    final Map<String, List<Polygon>> polygons =
        Map.of(
            "Land", List.of(rectangle(0, 0, 200, 150)),
            "Lake", List.of(rectangle(50, 40, 150, 110)));

    // when
    final BufferedImage relief =
        ReliefMaker.make(
            MAP,
            polygons,
            Set.of("Lake"),
            new ReliefMaker.Look(50, EnumSet.allOf(Touch.class)),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE,
            (x, y) -> 0xFF2060A0);

    // then
    assertThat(IntStream.rangeClosed(63, 67).map(x -> relief.getRGB(x, 75)).distinct().count())
        .as("the outer wave 15 pixels off the lake's shore")
        .isGreaterThan(1);
    assertThat(IntStream.rangeClosed(90, 110).map(x -> relief.getRGB(x, 75)).distinct().boxed())
        .as("the lake's middle covers the land's color the game fills over it, without texture")
        .containsExactly(0xFF2060A0);
    assertThat(alpha(relief, 20, 75))
        .as("the land around it still shows through")
        .isLessThan(40);
  }

  @TempDir Path folder;

  private static final Map<String, List<Polygon>> LAKE_MAP =
      Map.of(
          "Land", List.of(rectangle(0, 0, 200, 150)),
          "Lake", List.of(rectangle(50, 40, 150, 110)));

  private static BufferedImage givenLakeRelief(final IntBinaryOperator pictured) {
    return ReliefMaker.make(
        MAP,
        LAKE_MAP,
        Set.of("Lake"),
        new ReliefMaker.Look(50, EnumSet.noneOf(Touch.class)),
        Map.of(),
        Optional.empty(),
        Labels.Layer.NONE,
        pictured);
  }

  @DisplayName("A lake takes its water from the map's tiles when the picture is not held")
  @Test
  void lakeFromTiles() throws Exception {
    // given a map folder with the picture only in baseTiles, each tile in a color of its own
    final int size = MapFiles.tileSize();
    Files.createDirectories(folder.resolve("baseTiles"));
    for (int column = 0; column < 2; column++) {
      final BufferedImage tile = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
      for (int p = 0; p < size * size; p++) {
        tile.setRGB(p % size, p / size, column == 0 ? 0x2060A0 : 0x30A060);
      }
      ImageIO.write(tile, "png", folder.resolve("baseTiles/" + column + "_0.png").toFile());
    }
    final MapFiles files =
        MapFiles.none()
            .withFolder(folder)
            .withProperty("map.width", String.valueOf(2 * size))
            .withProperty("map.height", String.valueOf(size));

    // when
    final IntBinaryOperator pictured = ReliefMaker.pictured(files);
    final BufferedImage relief = givenLakeRelief(pictured);

    // then
    assertThat(files.picture()).as("no picture held").isEmpty();
    assertThat(relief.getRGB(100, 75)).as("the lake as the first tile").isEqualTo(0xFF2060A0);
    assertThat(pictured.applyAsInt(size + 3, 5)).as("the second tile").isEqualTo(0xFF30A060);
    assertThat(pictured.applyAsInt(5, size + 3))
        .as("no tile there: the sea of a drawn map")
        .isEqualTo(MapCanvas.SEA.getRGB());
  }

  @DisplayName(
      "A lake takes its water from the picture held; where that is see-through, the sea color")
  @Test
  void lakeFromHeldPicture() {
    // given a picture with a see-through pixel in the lake
    final BufferedImage picture = new BufferedImage(200, 150, BufferedImage.TYPE_INT_ARGB);
    for (int p = 0; p < 200 * 150; p++) {
      picture.setRGB(p % 200, p / 200, 0xFF2060A0);
    }
    picture.setRGB(100, 75, 0);
    final MapFiles files = MapFiles.none().withPicture(picture);

    // when
    final BufferedImage relief = givenLakeRelief(ReliefMaker.pictured(files));

    // then
    assertThat(relief.getRGB(90, 75)).as("the picture's water").isEqualTo(0xFF2060A0);
    assertThat(relief.getRGB(100, 75))
        .as("no black where the picture is see-through")
        .isEqualTo(MapCanvas.SEA.getRGB());
  }

  @DisplayName("A relief remade across a lake is the one made anew, the lake's water in place")
  @Test
  void remadeAcrossLake() {
    // given a lake whose water differs from pixel to pixel, 20 pixels from a border that goes
    final IntBinaryOperator pictured = (x, y) -> 0xFF000000 | x << 8 | y;
    final Map<String, List<Polygon>> before =
        Map.of(
            "Land", List.of(rectangle(0, 0, 170, 150)),
            "East", List.of(rectangle(170, 0, 200, 150)),
            "Lake", List.of(rectangle(50, 40, 150, 110)));
    final ReliefMaker.Look look = new ReliefMaker.Look(50, EnumSet.allOf(Touch.class));
    final BufferedImage old =
        ReliefMaker.make(
            MAP, before, Set.of("Lake"), look, Map.of(), Optional.empty(), Labels.Layer.NONE,
            pictured);

    // when the border between the two lands is erased
    final BufferedImage remade =
        ReliefMaker.remade(
            old,
            new Rectangle(165, 0, 10, 150),
            LAKE_MAP,
            Set.of("Lake"),
            look,
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE,
            pictured);

    // then
    final BufferedImage anew =
        ReliefMaker.make(
            MAP, LAKE_MAP, Set.of("Lake"), look, Map.of(), Optional.empty(), Labels.Layer.NONE,
            pictured);
    assertThat(anew.getRGB(100, 75)).as("the lake's own pixel").isEqualTo(0xFF00644B);
    for (int y = 0; y < MAP.height; y++) {
      for (int x = 0; x < MAP.width; x++) {
        assertThat(remade.getRGB(x, y)).as("pixel %d, %d", x, y).isEqualTo(anew.getRGB(x, y));
      }
    }
  }

  @DisplayName("A part of the map is drawn as in the whole relief")
  @Test
  void partAsWhole() {
    final BufferedImage whole = givenRelief(EnumSet.allOf(Touch.class));

    final BufferedImage part =
        ReliefMaker.make(
            new Rectangle(30, 50, 80, 40),
            givenPolygons(),
            Set.of("Sea"),
            new ReliefMaker.Look(50, EnumSet.allOf(Touch.class)),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    assertThat(part.getRGB(10, 20))
        .as("the coast and the texture at the same place")
        .isEqualTo(whole.getRGB(40, 70));
    assertThat(part.getRGB(40, 20)).as("inside the land").isEqualTo(whole.getRGB(70, 70));
  }

  @DisplayName("A textured territory has its texture, repeated from the texture's offset on")
  @Test
  void textureFollowsOffset() {
    // given: a texture of a red and a blue pixel side by side, on West only
    final BufferedImage texture = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
    texture.setRGB(0, 0, 0xFF0000);
    texture.setRGB(1, 0, 0x0000FF);

    // when
    final BufferedImage atZero = givenTexturedRelief(texture, new Point());
    final BufferedImage moved = givenTexturedRelief(texture, new Point(1, 0));

    // then
    final Color west = new Color(atZero.getRGB(65, 70), true);
    assertThat(west.getAlpha()).as("the texture covers most of the map below").isGreaterThan(150);
    assertThat(west.getBlue())
        .as("x 65 is the texture's second, blue pixel")
        .isGreaterThan(west.getRed());
    assertThat(alpha(atZero, 115, 70)).as("East, untextured, stays clear").isZero();
    final Color westMoved = new Color(moved.getRGB(65, 70), true);
    assertThat(westMoved.getRed())
        .as("moved by one pixel, its first, red pixel is there")
        .isGreaterThan(westMoved.getBlue());
  }

  @DisplayName("Where a texture is see-through, the relief is as without it")
  @Test
  void clearTextureLeavesRelief() {
    // given: a texture of a see-through and a red pixel side by side, on West only
    final BufferedImage texture = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
    texture.setRGB(1, 0, 0xFFFF0000);

    // when
    final BufferedImage textured = givenTexturedRelief(texture, new Point());
    final BufferedImage plain = givenRelief(EnumSet.noneOf(Touch.class));

    // then
    assertThat(textured.getRGB(64, 70))
        .as("x 64 is the see-through pixel: the relief as it was")
        .isEqualTo(plain.getRGB(64, 70));
    assertThat(textured.getRGB(44, 70))
        .as("near the border, with shading, too")
        .isEqualTo(plain.getRGB(44, 70));
    assertThat(new Color(textured.getRGB(65, 70), true).getRed())
        .as("x 65 is the red pixel")
        .isGreaterThan(200);
  }

  @DisplayName("A relief remade where a border was erased is the one made anew for the new outlines")
  @Test
  void remadeRegionMatchesWholeRelief() {
    // given
    final Rectangle map = new Rectangle(400, 150);
    final Map<String, List<Polygon>> before =
        Map.of(
            "Sea", List.of(rectangle(0, 0, 400, 150)),
            "West", List.of(rectangle(40, 30, 90, 110)),
            "East", List.of(rectangle(90, 30, 140, 110)),
            "Far", List.of(rectangle(300, 30, 360, 110)));
    final Map<String, List<Polygon>> merged =
        Map.of(
            "Sea", List.of(rectangle(0, 0, 400, 150)),
            "West", List.of(rectangle(40, 30, 140, 110)),
            "Far", List.of(rectangle(300, 30, 360, 110)));
    final Set<Touch> touches = EnumSet.allOf(Touch.class);
    final BufferedImage old =
        ReliefMaker.make(
            map,
            before,
            Set.of("Sea"),
            new ReliefMaker.Look(50, touches),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    // when
    final BufferedImage remade =
        ReliefMaker.remade(
            old,
            new Rectangle(85, 25, 10, 90),
            merged,
            Set.of("Sea"),
            new ReliefMaker.Look(50, touches),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE,
            (x, y) -> 0);

    // then
    final BufferedImage anew =
        ReliefMaker.make(
            map,
            merged,
            Set.of("Sea"),
            new ReliefMaker.Look(50, touches),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
    assertThat(old.getRGB(90, 70))
        .as("the border's shading was there")
        .isNotEqualTo(anew.getRGB(90, 70));
    for (int y = 0; y < map.height; y++) {
      for (int x = 0; x < map.width; x++) {
        assertThat(remade.getRGB(x, y)).as("pixel %d, %d", x, y).isEqualTo(anew.getRGB(x, y));
      }
    }
  }

  @DisplayName("Painted terrain changes the relief where it was painted and nowhere else")
  @Test
  void paintedTerrain() {
    // given a square of snow painted from (60, 60) to (100, 100), on land and sea
    final BufferedImage raster = MapFiles.newTerrain(MAP.width, MAP.height);
    for (int y = 60; y < 100; y++) {
      for (int x = 60; x < 100; x++) {
        raster.getRaster().setSample(x, y, 0, 1);
      }
    }
    final MapFiles files =
        MapFiles.none()
            .withTerrain(Optional.of(raster))
            .withProperty(MapFiles.TERRAIN_NAME + "1", "Snow");
    final BufferedImage plain = givenRelief(EnumSet.noneOf(Touch.class));

    // when
    final BufferedImage painted =
        ReliefMaker.make(
            MAP,
            givenPolygons(),
            Set.of("Sea"),
            new ReliefMaker.Look(50, EnumSet.noneOf(Touch.class)),
            Map.of(),
            Textures.terrain(files),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    // then
    int changedInside = 0;
    for (int y = 0; y < MAP.height; y++) {
      for (int x = 0; x < MAP.width; x++) {
        if (x < 60 || x >= 100 || y < 60 || y >= 100) {
          assertThat(painted.getRGB(x, y)).as("pixel %d, %d", x, y).isEqualTo(plain.getRGB(x, y));
        } else if (painted.getRGB(x, y) != plain.getRGB(x, y)) {
          changedInside++;
        }
      }
    }
    assertThat(changedInside).as("the terrain shows where it was painted").isPositive();
  }

  @DisplayName("A band at the land's borders stays free of texture, in the sea it does not")
  @Test
  void bandFreeOfTexture() {
    // given an opaque red texture on West and on the sea
    final BufferedImage red = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    red.setRGB(0, 0, 0xFF0000);
    final Map<String, Textures.Fill> fills =
        Map.of(
            "West", new Textures.Fill(red, new Point()),
            "Sea", new Textures.Fill(red, new Point()));
    final Set<Touch> none = EnumSet.noneOf(Touch.class);

    // when
    final BufferedImage banded = givenRelief(new ReliefMaker.Look(50, none, 10, 90), fills);
    final BufferedImage full = givenRelief(new ReliefMaker.Look(50, none), fills);
    final BufferedImage plain = givenRelief(none);

    // then
    assertThat(full.getRGB(45, 70))
        .as("without a band the texture runs up to the border")
        .isNotEqualTo(plain.getRGB(45, 70));
    for (final Point inBand :
        List.of(new Point(45, 70), new Point(50, 70), new Point(65, 39), new Point(81, 70))) {
      assertThat(banded.getRGB(inBand.x, inBand.y))
          .as("up to 10 pixels from the coast or a land border, at %s", inBand)
          .isEqualTo(plain.getRGB(inBand.x, inBand.y));
    }
    assertThat(banded.getRGB(65, 70))
        .as("further in the texture is as without a band")
        .isEqualTo(full.getRGB(65, 70));
    assertThat(banded.getRGB(20, 70))
        .as("the sea's texture runs up to the coast")
        .isEqualTo(full.getRGB(20, 70));
  }

  @DisplayName("With a band, terrain painted across the line between two sea zones has no seam")
  @Test
  void bandLeavesNoSeamBetweenSeaZones() {
    // given two sea zones with a line of a pixel between them at x 110, 20 pixels off West's
    // coast, and rock, which covers, painted from the land across both
    final Map<String, List<Polygon>> polygons =
        Map.of(
            "Near Sea", List.of(rectangle(0, 0, 110, 150)),
            "Far Sea", List.of(rectangle(111, 0, 200, 150)),
            "West", List.of(rectangle(40, 30, 90, 110)));
    final Set<String> water = Set.of("Near Sea", "Far Sea");
    final BufferedImage raster = MapFiles.newTerrain(MAP.width, MAP.height);
    for (int y = 60; y < 80; y++) {
      for (int x = 60; x < 130; x++) {
        raster.getRaster().setSample(x, y, 0, 1);
      }
    }
    final MapFiles files =
        MapFiles.none()
            .withTerrain(Optional.of(raster))
            .withProperty(MapFiles.TERRAIN_NAME + "1", "Rock");
    final ReliefMaker.Look look = new ReliefMaker.Look(50, EnumSet.noneOf(Touch.class), 10, 100);

    // when
    final BufferedImage painted =
        ReliefMaker.make(
            MAP, polygons, water, look, Map.of(), Textures.terrain(files), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    // then
    final BufferedImage plain =
        ReliefMaker.make(MAP, polygons, water, look, Map.of(), Optional.empty(), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
    assertThat(alpha(painted, 109, 70)).as("the sea beside the line is covered").isEqualTo(255);
    assertThat(alpha(painted, 110, 70))
        .as("the line between the sea zones, further from land than the band, as the sea")
        .isEqualTo(255);
    assertThat(painted.getRGB(90, 70))
        .as("the coast's own line stays free of terrain")
        .isEqualTo(plain.getRGB(90, 70));
    assertThat(painted.getRGB(85, 70))
        .as("as does the band on the land beside it")
        .isEqualTo(plain.getRGB(85, 70));
  }

  @DisplayName("A territory narrower than two bands gets no texture at all")
  @Test
  void narrowTerritoryKeepsOwnerColor() {
    // given a strip 18 pixels wide between West and East's place, textured
    final BufferedImage red = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    red.setRGB(0, 0, 0xFF0000);
    final Map<String, List<Polygon>> polygons =
        Map.of(
            "Sea", List.of(rectangle(0, 0, 200, 150)),
            "West", List.of(rectangle(40, 30, 90, 110)),
            "Strip", List.of(rectangle(90, 30, 108, 110)));
    final ReliefMaker.Look look = new ReliefMaker.Look(50, EnumSet.noneOf(Touch.class), 10, 100);

    // when
    final BufferedImage textured =
        ReliefMaker.make(
            MAP,
            polygons,
            Set.of("Sea"),
            look,
            Map.of("Strip", new Textures.Fill(red, new Point())),
            Optional.empty(),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    // then
    final BufferedImage plain =
        ReliefMaker.make(
            MAP, polygons, Set.of("Sea"), look, Map.of(), Optional.empty(), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
    for (int y = 0; y < MAP.height; y++) {
      for (int x = 0; x < MAP.width; x++) {
        assertThat(textured.getRGB(x, y)).as("pixel %d, %d", x, y).isEqualTo(plain.getRGB(x, y));
      }
    }
  }

  @DisplayName("Textures cover as much as the look says, 90 % unless it says")
  @Test
  void coverInPercent() {
    // given an opaque red texture on West
    final BufferedImage red = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
    red.setRGB(0, 0, 0xFF0000);
    final Map<String, Textures.Fill> fills = Map.of("West", new Textures.Fill(red, new Point()));
    final Set<Touch> none = EnumSet.noneOf(Touch.class);

    // when
    final BufferedImage all = givenRelief(new ReliefMaker.Look(50, none, 0, 100), fills);
    final BufferedImage some = givenRelief(new ReliefMaker.Look(50, none, 0, 40), fills);
    final BufferedImage asBefore = givenRelief(new ReliefMaker.Look(50, none), fills);

    // then
    assertThat(alpha(all, 65, 70)).as("100 % hides what is below").isEqualTo(255);
    assertThat(alpha(some, 65, 70)).as("40 % of 255").isEqualTo(102);
    assertThat(alpha(asBefore, 65, 70))
        .as("a look without a cover: 90 %, as every relief before had it")
        .isEqualTo(Math.round(0.9f * 255));
  }

  @DisplayName("A look of an older editor reads as it was made; band and cover read back")
  @Test
  void oldLookReadsAsBefore() {
    // given
    final Properties old = new Properties();
    old.setProperty(ReliefMaker.Look.KEY, "50,waves,texture");
    final ReliefMaker.Look banded =
        new ReliefMaker.Look(70, EnumSet.of(Touch.TEXTURE), 12, 100);
    final Properties now = new Properties();
    now.setProperty(ReliefMaker.Look.KEY, banded.text());

    // when
    final ReliefMaker.Look read = ReliefMaker.Look.of(old).orElseThrow();

    // then
    assertThat(read)
        .as("no band, textures covering 90 %")
        .isEqualTo(new ReliefMaker.Look(50, EnumSet.allOf(Touch.class), 0, 90));
    assertThat(read.text()).as("and is written as it was").isEqualTo("50,waves,texture");
    assertThat(banded.text()).as("band and cover after the touches").endsWith(",band=12,cover=100");
    assertThat(ReliefMaker.Look.of(now)).as("read back").contains(banded);
  }

  @DisplayName("A border line reads back; a look without one is written as it was")
  @Test
  void borderLineReadsBack() {
    // given
    final ReliefMaker.Look plain = new ReliefMaker.Look(70, EnumSet.of(Touch.TEXTURE), 12, 100);
    final ReliefMaker.Look lined = plain.withBorder(3, 0x8A1C1C);
    final Properties written = new Properties();
    written.setProperty(ReliefMaker.Look.KEY, lined.text());
    final Properties byHand = new Properties();
    byHand.setProperty(ReliefMaker.Look.KEY, "50,border=3,bordercolor=red");

    // when
    final var read = ReliefMaker.Look.of(written);

    // then
    assertThat(plain.text())
        .as("no border line: as before")
        .isEqualTo("70,texture,band=12,cover=100");
    assertThat(lined.text())
        .as("width and color after the rest")
        .isEqualTo("70,texture,band=12,cover=100,border=3,bordercolor=8a1c1c");
    assertThat(read).as("read back").contains(lined);
    assertThat(read.orElseThrow().border()).as("its width").isEqualTo(3);
    assertThat(read.orElseThrow().borderColor()).as("its color").isEqualTo(0x8A1C1C);
    assertThat(ReliefMaker.Look.of(byHand)).as("a color that does not read").isEmpty();
  }

  @DisplayName("A border line of 3 px in a color lies on land borders and coasts, nowhere else")
  @Test
  void borderLineOnLandBordersAndCoasts() {
    // given two sea zones with a line between them at x 170, beside the two lands
    final Map<String, List<Polygon>> polygons =
        Map.of(
            "Sea", List.of(rectangle(0, 0, 170, 150)),
            "Far Sea", List.of(rectangle(171, 0, 200, 150)),
            "West", List.of(rectangle(40, 30, 90, 110)),
            "East", List.of(rectangle(90, 30, 140, 110)));
    final Set<String> water = Set.of("Sea", "Far Sea");
    final ReliefMaker.Look plain = new ReliefMaker.Look(80, EnumSet.allOf(Touch.class));
    final int red = 0xFF8A1C1C;

    // when
    final BufferedImage lined =
        ReliefMaker.make(
            MAP,
            polygons,
            water,
            plain.withBorder(3, 0x8A1C1C),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
    final BufferedImage none =
        ReliefMaker.make(
            MAP,
            polygons,
            water,
            plain.withBorder(0, 0x8A1C1C),
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    // then
    final BufferedImage before =
        ReliefMaker.make(
            MAP, polygons, water, plain, Map.of(), Optional.empty(), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
    for (final Point on :
        List.of(new Point(89, 70), new Point(90, 70), new Point(91, 70), new Point(40, 70))) {
      assertThat(lined.getRGB(on.x, on.y))
          .as("the color, opaque, on the land border and the coast at %s", on)
          .isEqualTo(red);
    }
    for (final Point off :
        List.of(new Point(87, 70), new Point(93, 70), new Point(65, 70), new Point(170, 70))) {
      assertThat(lined.getRGB(off.x, off.y))
          .as("no line beside it, inside a territory and between sea zones, at %s", off)
          .isEqualTo(before.getRGB(off.x, off.y));
    }
    for (int y = 0; y < MAP.height; y++) {
      for (int x = 0; x < MAP.width; x++) {
        assertThat(none.getRGB(x, y))
            .as("width 0: the relief as before, pixel %d, %d", x, y)
            .isEqualTo(before.getRGB(x, y));
      }
    }
  }

  @DisplayName("A relief with a border line remade where a border was erased is the one made anew")
  @Test
  void remadeRegionWithBorderLineMatchesWholeRelief() {
    // given
    final Rectangle map = new Rectangle(400, 150);
    final Map<String, List<Polygon>> before =
        Map.of(
            "Sea", List.of(rectangle(0, 0, 400, 150)),
            "West", List.of(rectangle(40, 30, 90, 110)),
            "East", List.of(rectangle(90, 30, 140, 110)),
            "Far", List.of(rectangle(300, 30, 360, 110)));
    final Map<String, List<Polygon>> merged =
        Map.of(
            "Sea", List.of(rectangle(0, 0, 400, 150)),
            "West", List.of(rectangle(40, 30, 140, 110)),
            "Far", List.of(rectangle(300, 30, 360, 110)));
    final ReliefMaker.Look look =
        new ReliefMaker.Look(50, EnumSet.allOf(Touch.class)).withBorder(5, 0x8A1C1C);
    final BufferedImage old =
        ReliefMaker.make(
            map, before, Set.of("Sea"), look, Map.of(), Optional.empty(), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());

    // when
    final BufferedImage remade =
        ReliefMaker.remade(
            old,
            new Rectangle(85, 25, 10, 90),
            merged,
            Set.of("Sea"),
            look,
            Map.of(),
            Optional.empty(),
            Labels.Layer.NONE,
            (x, y) -> 0);

    // then
    final BufferedImage anew =
        ReliefMaker.make(
            map, merged, Set.of("Sea"), look, Map.of(), Optional.empty(), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
    assertThat(old.getRGB(90, 70)).as("the border's line was there").isEqualTo(0xFF8A1C1C);
    for (int y = 0; y < map.height; y++) {
      for (int x = 0; x < map.width; x++) {
        assertThat(remade.getRGB(x, y)).as("pixel %d, %d", x, y).isEqualTo(anew.getRGB(x, y));
      }
    }
  }

  @DisplayName("How a relief was made reads back from its text; another text is none")
  @Test
  void lookReadsBack() {
    // given
    final ReliefMaker.Look look = new ReliefMaker.Look(70, EnumSet.of(Touch.WAVES));
    final Properties properties = new Properties();
    properties.setProperty(ReliefMaker.Look.KEY, look.text());
    final Properties byHand = new Properties();
    byHand.setProperty(ReliefMaker.Look.KEY, "strong");

    // when
    final var read = ReliefMaker.Look.of(properties);
    final var none = ReliefMaker.Look.of(new Properties());
    final var unread = ReliefMaker.Look.of(byHand);

    // then
    assertThat(read).as("as written").contains(look);
    assertThat(none).as("a relief made elsewhere").isEmpty();
    assertThat(unread).as("a value that does not read").isEmpty();
  }

  private static BufferedImage givenTexturedRelief(final BufferedImage texture, final Point at) {
    return ReliefMaker.make(
        MAP,
        givenPolygons(),
        Set.of("Sea"),
        new ReliefMaker.Look(50, EnumSet.noneOf(Touch.class)),
        Map.of("West", new Textures.Fill(texture, at)),
        Optional.empty(),
        Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
  }

  private static BufferedImage givenRelief(final Set<Touch> touches) {
    return ReliefMaker.make(
        MAP,
        givenPolygons(),
        Set.of("Sea"),
        new ReliefMaker.Look(50, touches),
        Map.of(),
        Optional.empty(),
        Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
  }

  private static BufferedImage givenRelief(
      final ReliefMaker.Look look, final Map<String, Textures.Fill> fills) {
    return ReliefMaker.make(
        MAP, givenPolygons(), Set.of("Sea"), look, fills, Optional.empty(), Labels.Layer.NONE, (x, y) -> MapCanvas.SEA.getRGB());
  }

  /** Two land territories side by side, from x 40 to 90 and 90 to 140, in a sea. */
  private static Map<String, List<Polygon>> givenPolygons() {
    return Map.of(
        "Sea", List.of(rectangle(0, 0, 200, 150)),
        "West", List.of(rectangle(40, 30, 90, 110)),
        "East", List.of(rectangle(90, 30, 140, 110)));
  }

  private static Polygon rectangle(final int x1, final int y1, final int x2, final int y2) {
    return new Polygon(new int[] {x1, x2, x2, x1}, new int[] {y1, y1, y2, y2}, 4);
  }

  private static int alpha(final BufferedImage image, final int x, final int y) {
    return image.getRGB(x, y) >>> 24;
  }

  /** The strongest alpha on the row through the land's middle between the x. */
  private static int strongestAlpha(final BufferedImage image, final int from, final int to) {
    return IntStream.rangeClosed(from, to).map(x -> alpha(image, x, 70)).max().orElseThrow();
  }
}
