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
    return GeoData.features(new StringReader(json));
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

  @DisplayName("Natural Earth is built in; France and Germany come as a region each, on the sheet")
  @Test
  void drawsCountriesAsRegions() {
    // given
    final List<Country> pair =
        GeoData.builtIn().stream()
            .filter(c -> Set.of("France", "Germany").contains(c.name()))
            .toList();
    final Extent europe = GeoData.Preset.EUROPE.extent;
    final Fit fit = Fit.of(europe, Projection.MERCATOR, new Dimension(4000, 3000));

    // when
    final GeoData.Drawing drawing = GeoData.drawing(GeoData.in(pair, europe), fit);

    // then
    assertThat(GeoData.builtIn()).as("about 240 countries").hasSizeGreaterThan(200);
    assertThat(drawing.countries())
        .extracting(GeoData.Region::name)
        .as("a region each")
        .containsExactlyInAnyOrder("France", "Germany");
    assertThat(drawing.countries())
        .as("inside the sheet")
        .allSatisfy(
            c ->
                assertThat(new java.awt.Rectangle(4000, 3000).contains(c.shape().getBounds()))
                    .isTrue());
    final GeoData.Region france =
        drawing.countries().stream().filter(c -> c.name().equals("France")).findFirst().get();
    final java.awt.geom.Point2D paris = fit.at(2.35, 48.86);
    assertThat(france.shape().contains(paris)).as("Paris in France").isTrue();
  }

  @DisplayName("The dialog lists only countries in the area and draws those ticked")
  @Test
  void dialogListsCountriesInArea() throws Exception {
    // given
    final GeoDialog[] dialog = new GeoDialog[1];
    javax.swing.SwingUtilities.invokeAndWait(
        () ->
            dialog[0] =
                new GeoDialog(
                    null,
                    new Dimension(4000, 3000),
                    java.util.Optional::empty,
                    BaseMapsTest.givenNoNet()));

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
        .as("land and countries as territories at first")
        .containsExactlyInAnyOrder(GeoData.Part.values());
    assertThat(request.seaNames()).as("the world's countries name their seas").isPresent();
    assertThat(valid).as("one ticked may be drawn").isTrue();
    assertThat(dialog[0].isValid()).as("none ticked, nothing to draw").isFalse();
  }

  @DisplayName("The preview keeps the countries' outlines while only ticks change")
  @Test
  void previewKeepsItsOutlines() throws Exception {
    // given
    final GeoDialog[] dialog = new GeoDialog[1];
    javax.swing.SwingUtilities.invokeAndWait(
        () ->
            dialog[0] =
                new GeoDialog(
                    null,
                    new Dimension(4000, 3000),
                    java.util.Optional::empty,
                    BaseMapsTest.givenNoNet()));
    final List<List<java.awt.geom.Path2D>> outlines = new ArrayList<>();

    // when
    javax.swing.SwingUtilities.invokeAndWait(
        () -> {
          outlines.add(dialog[0].previewOutlines());
          dialog[0].tickOnly(Set.of("France"));
          outlines.add(dialog[0].previewOutlines());
          dialog[0].usePreset(GeoData.Preset.AFRICA);
          outlines.add(dialog[0].previewOutlines());
        });

    // then
    assertThat(outlines.get(0)).as("an outline for each country in Europe").hasSizeGreaterThan(30);
    assertThat(outlines.get(1))
        .as("not made anew for a tick, which paints the same outlines")
        .isSameAs(outlines.get(0));
    assertThat(outlines.get(2)).as("made anew for another area").isNotSameAs(outlines.get(0));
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
    final java.awt.Shape land = GeoData.drawing(countries, givenFit()).landShape();

    // then
    assertThat(land.contains(125, 100)).as("the overlap is land").isTrue();
    assertThat(land.contains(75, 75)).as("A alone").isTrue();
    assertThat(land.contains(175, 75)).as("B alone").isTrue();
    assertThat(land.contains(70, 100)).as("A's hole stays sea").isFalse();
  }

  @DisplayName("Every country with a ring on the sheet is a region, also a small island")
  @Test
  void smallIslandIsARegion() throws Exception {
    // given A, a square of 100 x 100 px, and B, an islet of 3 x 3 px
    final List<Country> countries =
        givenPolygons(
            "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]",
            "[[[15, 5], [15.3, 5], [15.3, 5.3], [15, 5.3], [15, 5]]]");

    // when
    final GeoData.Drawing drawing = GeoData.drawing(countries, givenFit());

    // then
    assertThat(drawing.land()).as("both are land").hasSize(2);
    assertThat(drawing.countries())
        .extracting(GeoData.Region::name)
        .as("a region each: Draw finds which keep an area")
        .containsExactly("A", "B");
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
            () -> GeoData.features(new StringReader("[1, 2]")))
        .as("a root that is no FeatureCollection")
        .isInstanceOf(java.io.IOException.class);
    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> GeoData.features(new StringReader("{\"features\": [")))
        .as("a file cut short")
        .isInstanceOf(java.io.IOException.class);
  }

  @DisplayName("Coordinates given before the type are read alike; lines nested alike are not")
  @Test
  void readsCoordinatesBeforeTheType() throws Exception {
    // given a file whose writer sorts the keys, and lines that nest as a Polygon's rings do
    final String ring = "[[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]]]";
    final List<GeoData.Feature> features =
        givenFeatures(
            "{\"features\": ["
                + "{\"geometry\": {\"coordinates\": "
                + ring
                + ", \"type\": \"Polygon\"}, \"properties\": {\"NAME\": \"A\"}},"
                + "{\"geometry\": {\"coordinates\": ["
                + ring
                + "], \"type\": \"MultiPolygon\"}, \"properties\": {\"NAME\": \"B\"}},"
                + "{\"geometry\": {\"coordinates\": "
                + ring
                + ", \"type\": \"MultiLineString\"}, \"properties\": {\"NAME\": \"C\"}}"
                + "], \"type\": \"FeatureCollection\"}");

    // when
    final List<Country> countries = GeoData.countries(features, "NAME");

    // then
    assertThat(countries)
        .extracting(Country::name)
        .as("the lines left out")
        .containsExactly("A", "B");
    assertThat(countries)
        .as("a ring of four points each")
        .allSatisfy(c -> assertThat(c.polygons().getFirst().getFirst()).hasSize(8));
  }

  @DisplayName("A big file of the net is read slim: only the names kept, coordinates to 3 decimals")
  @Test
  void readsSlim() throws Exception {
    // given two neighbours whose shared corner differs in the 6th decimal, and points 10 m apart
    final String json =
        "{\"features\": ["
            + "{\"properties\": {\"name\": \"A\", \"admin\": \"X\", \"wikipedia\": \"long\"},"
            + " \"geometry\": {\"type\": \"Polygon\", \"coordinates\": [[[0, 0], [1.000001, 0],"
            + " [1.00004, 0.00002], [1.0004, 1], [0, 1], [0, 0]]]}},"
            + "{\"properties\": {\"name\": \"B\", \"admin\": \"X\"},"
            + " \"geometry\": {\"type\": \"Polygon\", \"coordinates\": [[[1.000002, 0], [2, 0],"
            + " [2, 1], [1.0004, 1], [1.000002, 0]]]}}]}";

    // when
    final List<GeoData.Feature> slim =
        GeoData.slimFeatures(new StringReader(json), Set.of("name", "admin"));

    // then
    assertThat(slim.getFirst().texts())
        .as("only the properties asked for")
        .containsOnlyKeys("name", "admin");
    assertThat(slim.getFirst().polygons().getFirst().getFirst())
        .as("rounded to 3 decimals, the point that then repeats and the closing one dropped")
        .containsExactly(0, 0, 1, 0, 1, 1, 0, 1);
    assertThat(slim.get(1).polygons().getFirst().getFirst())
        .as("the neighbour's corner is the same point now")
        .startsWith(1, 0);
    assertThat(givenFeatures(json).getFirst().polygons().getFirst().getFirst())
        .as("a file of the map maker's keeps its points as they are")
        .contains(1.000001, 1.00004);
  }

  @DisplayName("The areas USA and British Isles hold what they say")
  @Test
  void offersUsaAndBritishIsles() {
    // given
    final GeoData.Preset usa = GeoData.Preset.USA;
    final GeoData.Preset isles = GeoData.Preset.BRITISH_ISLES;

    // when
    final List<String> inUsa =
        GeoData.in(GeoData.builtIn(), usa.extent).stream().map(Country::name).toList();
    final List<String> inIsles =
        GeoData.in(GeoData.builtIn(), isles.extent).stream().map(Country::name).toList();

    // then
    assertThat(inUsa)
        .as("the 48 states' area with its neighbours, not Europe")
        .contains("United States of America", "Canada", "Mexico")
        .doesNotContain("France");
    assertThat(usa.extent.north()).as("Alaska is left out").isLessThan(55);
    assertThat(inIsles)
        .as("both islands, and Shetland in the north")
        .contains("United Kingdom", "Ireland")
        .doesNotContain("Germany");
    assertThat(isles.extent.north()).as("north of Shetland").isGreaterThanOrEqualTo(61);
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
