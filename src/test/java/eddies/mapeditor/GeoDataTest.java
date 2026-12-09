package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import eddies.mapeditor.GeoData.Country;
import eddies.mapeditor.GeoData.Extent;
import eddies.mapeditor.GeoData.Fit;
import eddies.mapeditor.GeoData.Projection;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.geom.Point2D;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Borders from geodata: GeoJSON read, cut to an area, projected and fitted, drawn once. */
final class GeoDataTest {

  /** Two features: a square with a hole, and a MultiPolygon of two squares; a point too. */
  private static List<GeoData.Feature> givenCollection() throws Exception {
    return givenFeatures(
        """
            {"type": "FeatureCollection", "features": [
              {"type": "Feature", "properties": {"ADMIN": "Land A", "NAME": "A", "pop": 3},
               "geometry": {"type": "Polygon", "coordinates": [
                 [[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]],
                 [[4, 4], [6, 4], [6, 6], [4, 6], [4, 4]]]}},
              {"type": "Feature", "properties": {"NAME": "B"},
               "geometry": {"type": "MultiPolygon", "coordinates": [
                 [[[10, 0], [20, 0], [20, 10], [10, 10], [10, 0]]],
                 [[[30, 0], [31, 0], [31, 1], [30, 1], [30, 0]]]]}},
              {"type": "Feature", "properties": {"NAME": "C"},
               "geometry": {"type": "Point", "coordinates": [5, 5]}}
            ]}
            """);
  }

  private static List<GeoData.Feature> givenFeatures(final String json) throws Exception {
    return GeoData.features(GeoData.parse(new StringReader(json)));
  }

  /** A FeatureCollection of polygons, each given as its rings' text, named by their order. */
  private static List<Country> givenPolygons(final String... coordinates) throws Exception {
    final StringBuilder json =
        new StringBuilder("{\"type\": \"FeatureCollection\", \"features\": [");
    for (int i = 0; i < coordinates.length; i++) {
      json.append(i == 0 ? "" : ",")
          .append("{\"properties\": {\"NAME\": \"")
          .append((char) ('A' + i))
          .append("\"}, \"geometry\": {\"type\": \"Polygon\", \"coordinates\": ")
          .append(coordinates[i])
          .append("}}");
    }
    return GeoData.countries(givenFeatures(json.append("]}").toString()), "NAME");
  }

  /** 10 px a degree on 300 x 200, longitude -5 at x 0, latitude 15 at y 0. */
  private static Fit givenFit() {
    return Fit.of(
        new Extent(-5, 25, -5, 15), Projection.EQUIRECTANGULAR, new Dimension(300, 200));
  }

  @DisplayName("A Polygon with a hole and a MultiPolygon are read; a point has no area")
  @Test
  void readsPolygonsAndHoles() throws Exception {
    // given
    final List<GeoData.Feature> collection = givenCollection();

    // when
    final List<Country> countries = GeoData.countries(collection, "NAME");

    // then
    assertThat(countries)
        .extracting(Country::name)
        .as("the point left out")
        .containsExactly("A", "B");
    assertThat(countries.getFirst().polygons())
        .as("one polygon of an outer ring and a hole")
        .singleElement()
        .satisfies(rings -> assertThat(rings).hasSize(2));
    assertThat(countries.getFirst().polygons().getFirst().getFirst())
        .as("the closing point dropped")
        .hasSize(8);
    assertThat(countries.get(1).polygons()).as("two polygons").hasSize(2);
  }

  @DisplayName("The name property is guessed from the file's text properties, NAME first")
  @Test
  void guessesNameProperty() throws Exception {
    // given
    final List<String> keys = GeoData.nameKeys(givenCollection());

    // when
    final java.util.Optional<String> guessed = GeoData.guessName(keys);

    // then
    assertThat(keys).as("only properties holding text").containsExactly("ADMIN", "NAME");
    assertThat(guessed).as("NAME before ADMIN").contains("NAME");
    assertThat(GeoData.guessName(List.of("id", "label_name")))
        .as("else one called so")
        .contains("label_name");
  }

  @DisplayName("Projections put known latitudes where their formulas do")
  @Test
  void projectsKnownPoints() {
    // given
    final double latitude = 45;

    // when
    final double mercator = Projection.MERCATOR.y(latitude);
    final double miller = Projection.MILLER.y(latitude);

    // then
    assertThat(mercator).as("Mercator at 45°").isCloseTo(0.881374, within(1e-6));
    assertThat(miller).as("Miller at 45°").isCloseTo(0.842844, within(1e-6));
    assertThat(Projection.MILLER.y(90))
        .as("Miller reaches the pole")
        .isCloseTo(2.303413, within(1e-6));
    assertThat(Projection.EQUIRECTANGULAR.y(90))
        .as("degrees as they are")
        .isCloseTo(Math.PI / 2, within(1e-9));
    assertThat(Projection.MERCATOR.y(90))
        .as("Mercator held at 85°")
        .isCloseTo(Projection.MERCATOR.y(85), within(1e-9));
    assertThat(Projection.MERCATOR.y(0))
        .as("the equator in the middle")
        .isCloseTo(0, within(1e-12));
  }

  @DisplayName("A square area fits a wide sheet whole, in its middle")
  @Test
  void fitsAreaIntoSheet() {
    // given
    final Extent square = new Extent(-10, 10, -10, 10);

    // when
    final Fit fit = Fit.of(square, Projection.EQUIRECTANGULAR, new Dimension(200, 100));
    final Point2D.Double northWest = fit.at(-10, 10);
    final Point2D.Double southEast = fit.at(10, -10);

    // then
    assertThat(northWest.x).as("left of the middle by half the height").isCloseTo(50, within(1e-9));
    assertThat(northWest.y).as("at the top").isCloseTo(0, within(1e-9));
    assertThat(southEast.x).as("right").isCloseTo(150, within(1e-9));
    assertThat(southEast.y).as("at the bottom").isCloseTo(100, within(1e-9));
  }

  @DisplayName("A ring across the area's edge is cut at it; a country outside is left out")
  @Test
  void clipsToArea() throws Exception {
    // given
    final List<Country> countries = GeoData.countries(givenCollection(), "NAME");

    // when: lon 5 to 25, lat -5 to 5
    final List<Country> in = GeoData.in(countries, new Extent(5, 25, -5, 5));

    // then
    assertThat(in).extracting(Country::name).as("both still have a part").containsExactly("A", "B");
    final double[] a = in.getFirst().polygons().getFirst().getFirst();
    for (int i = 0; i < a.length; i += 2) {
      assertThat(a[i]).as("A's longitudes within 5 to 10").isBetween(5.0, 10.0);
      assertThat(a[i + 1]).as("A's latitudes within 0 to 5").isBetween(0.0, 5.0);
    }
    assertThat(in.getFirst().polygons().getFirst())
        .as("the hole cut too, as it reaches into the area")
        .hasSize(2);
    assertThat(in.get(1).polygons()).as("B's islet at 30° left out").hasSize(1);
  }

  @DisplayName("Natural Earth is built in; France and Germany's shared border is drawn once")
  @Test
  void drawsSharedBorderOnce() {
    // given
    final List<Country> pair =
        GeoData.builtIn().stream()
            .filter(c -> Set.of("France", "Germany").contains(c.name()))
            .toList();
    final Extent europe = GeoData.Preset.EUROPE.extent;
    final Fit fit = Fit.of(europe, Projection.MERCATOR, new Dimension(4000, 3000));

    // when
    final GeoData.Drawing drawing = GeoData.drawing(GeoData.in(pair, europe), fit, 600);

    // then
    assertThat(GeoData.builtIn()).as("about 240 countries").hasSizeGreaterThan(200);
    assertThat(pair).as("both found").hasSize(2);
    final List<Set<Long>> perCountry = new ArrayList<>();
    for (final String name : List.of("France", "Germany")) {
      final Set<Long> edges = new HashSet<>();
      GeoData.drawing(
              GeoData.in(pair.stream().filter(c -> c.name().equals(name)).toList(), europe),
              fit,
              600)
          .lines()
          .forEach(line -> edges.addAll(edges(line)));
      perCountry.add(edges);
    }
    final Set<Long> shared = new HashSet<>(perCountry.get(0));
    shared.retainAll(perCountry.get(1));
    assertThat(shared).as("France and Germany have edges in common").hasSizeGreaterThan(10);
    final List<Long> drawn =
        drawing.lines().stream().flatMap(line -> edges(line).stream()).toList();
    assertThat(drawn).as("no edge drawn twice").doesNotHaveDuplicates();
    assertThat(drawn)
        .as("every edge of either drawn")
        .hasSize(perCountry.get(0).size() + perCountry.get(1).size() - shared.size());
    assertThat(drawing.names())
        .as("a name each, inside the sheet")
        .hasSize(2)
        .allSatisfy(
            name ->
                assertThat(new java.awt.Rectangle(4000, 3000).contains(((Labels.Text) name).at()))
                    .isTrue());
  }

  @DisplayName("The dialog lists only countries in the area and draws those ticked")
  @Test
  void dialogListsCountriesInArea() throws Exception {
    // given
    final GeoDialog[] dialog = new GeoDialog[1];
    javax.swing.SwingUtilities.invokeAndWait(
        () ->
            dialog[0] =
                new GeoDialog(null, new Dimension(4000, 3000), java.util.Optional::empty));

    // when
    final List<String> europe = dialog[0].countriesInArea();
    javax.swing.SwingUtilities.invokeAndWait(() -> dialog[0].tickOnly(Set.of("France")));
    final GeoData.Request request = dialog[0].request();
    final boolean valid = dialog[0].isValid();
    javax.swing.SwingUtilities.invokeAndWait(() -> dialog[0].tickOnly(Set.of()));

    // then
    assertThat(europe)
        .as("Europe's countries, not Brazil")
        .contains("France", "Germany")
        .doesNotContain("Brazil");
    assertThat(request.countries())
        .extracting(Country::name)
        .as("only the one ticked")
        .containsExactly("France");
    assertThat(request.parts())
        .as("land, borders and names at first")
        .containsExactlyInAnyOrder(GeoData.Part.values());
    assertThat(valid).as("one ticked may be drawn").isTrue();
    assertThat(dialog[0].isValid()).as("none ticked, nothing to draw").isFalse();
  }

  @DisplayName("Overlapping features stay land where they overlap; a hole stays sea")
  @Test
  void overlapStaysLand() throws Exception {
    // given A at x 50 to 150, B overlapping it at 100 to 200, both at y 50 to 150; A with a hole
    final List<Country> countries =
        givenPolygons(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]],"
                + " [[1, 4], [1, 6], [3, 6], [3, 4], [1, 4]]]",
            "[[[5, 0], [5, 10], [15, 10], [15, 0], [5, 0]]]");

    // when
    final java.awt.Shape land = GeoData.drawing(countries, givenFit(), 30).landShape();

    // then
    assertThat(land.contains(125, 100)).as("the overlap is land").isTrue();
    assertThat(land.contains(75, 75)).as("A alone").isTrue();
    assertThat(land.contains(175, 75)).as("B alone").isTrue();
    assertThat(land.contains(70, 100)).as("A's hole stays sea").isFalse();
  }

  @DisplayName("An island under the least area is land without lines or a name")
  @Test
  void smallIslandIsLandOnly() throws Exception {
    // given A, a square of 100 x 100 px, and B, an islet of 3 x 3 px
    final List<Country> countries =
        givenPolygons(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[15, 5], [15.3, 5], [15.3, 5.3], [15, 5.3], [15, 5]]]");

    // when
    final GeoData.Drawing drawing = GeoData.drawing(countries, givenFit(), 30);

    // then
    assertThat(drawing.land()).as("both are land").hasSize(2);
    assertThat(drawing.lines().stream().flatMap(List::stream))
        .as("lines only around A")
        .allSatisfy(p -> assertThat(p.x).isBetween(50, 150));
    assertThat(drawing.names())
        .extracting(name -> ((Labels.Text) name).text())
        .as("a name for A alone")
        .containsExactly("A");
  }

  @DisplayName("With the land painted, coast edges are left out; without it they are drawn")
  @Test
  void coastEdgesOnlyWithoutLand() {
    // given land at x 50 to 149, a line across it at x 100 and one along its coast at x 50
    final java.awt.image.BufferedImage land =
        new java.awt.image.BufferedImage(300, 200, java.awt.image.BufferedImage.TYPE_BYTE_GRAY);
    final java.awt.Graphics2D g = land.createGraphics();
    g.setColor(java.awt.Color.WHITE);
    g.fillRect(50, 0, 100, 200);
    g.dispose();
    final List<List<Point>> lines =
        List.of(
            List.of(new Point(100, 20), new Point(100, 180)),
            List.of(new Point(50, 20), new Point(50, 180)));

    // when
    final PointCells.Borders inland = GeoData.inlandBorders(lines, land);
    final PointCells.Borders all = GeoData.borders(lines, land);

    // then
    assertThat(inland.line()[100 * 300 + 100]).as("the border inland drawn").isTrue();
    assertThat(inland.line()[100 * 300 + 50]).as("the coast left to the land's line").isFalse();
    assertThat(all.line()[100 * 300 + 50]).as("without land, the coast drawn").isTrue();
  }

  @DisplayName("Malformed GeoJSON is refused or skipped, never a crash")
  @Test
  void skipsMalformedInput() throws Exception {
    // given
    final String[] broken = {
      "[[\"a\", 1], [[2, 3]]]", "[[null, [1, null], [NaN, 1], [Infinity, 2]]]", "[[[\"a\", 1]]]"
    };

    // when
    final List<Country> read = givenPolygons(broken);

    // then
    assertThat(read).as("no polygon has three usable points").isEmpty();
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> GeoData.parse(new StringReader("[1, 2]")))
        .as("a root that is no FeatureCollection")
        .isInstanceOf(java.io.IOException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> GeoData.parse(new StringReader("{\"features\": [")))
        .as("a file cut short")
        .isInstanceOf(java.io.IOException.class);
  }

  @DisplayName("A file too big for the memory left is refused before it is parsed")
  @Test
  void refusesFileTooBig(@org.junit.jupiter.api.io.TempDir final java.nio.file.Path folder)
      throws Exception {
    // given 1 MB of a file
    final java.nio.file.Path file = folder.resolve("big.geojson");
    java.nio.file.Files.write(file, new byte[1_000_000]);

    // when, then
    org.assertj.core.api.Assertions.assertThatThrownBy(() -> GeoData.read(file, 5_000_000))
        .as("its tree would need about 10 MB")
        .isInstanceOf(java.io.IOException.class)
        .hasMessageContaining("too big");
  }

  @DisplayName("A name from a file is never taken for HTML")
  @Test
  void namesArePlainText() {
    // given
    final String name = "<html><img src='http://example.invalid/x.png'>";

    // when
    final String plain = GeoData.plain(name);

    // then
    assertThat(javax.swing.plaf.basic.BasicHTML.isHTMLString(plain)).as("no HTML").isFalse();
    assertThat(plain).as("otherwise as it was").endsWith("img src='http://example.invalid/x.png'>");
  }

  /** The line's edges, each either way round as one number. */
  private static List<Long> edges(final List<Point> line) {
    final List<Long> edges = new ArrayList<>();
    for (int i = 0; i + 1 < line.size(); i++) {
      final long a = (long) line.get(i).x << 16 | line.get(i).y;
      final long b = (long) line.get(i + 1).x << 16 | line.get(i + 1).y;
      edges.add(Math.min(a, b) << 32 | Math.max(a, b));
    }
    return edges;
  }
}
