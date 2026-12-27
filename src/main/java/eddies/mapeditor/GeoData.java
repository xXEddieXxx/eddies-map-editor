package eddies.mapeditor;

import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.MalformedJsonException;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.DoubleUnaryOperator;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.zip.GZIPInputStream;

/**
 * Real countries for Draw's *A base map…*: countries read from a GeoJSON
 * FeatureCollection of Polygons and MultiPolygons in longitude and latitude (Natural Earth's
 * built in, {@link #builtIn}), cut to an area of the world, projected and fitted into the map's
 * sheet; then what Draw paints of them: their land, and each as a territory of its own. An SVG
 * file's shapes are read as such features too ({@link SvgData}), fitted whole.
 */
final class GeoData {
  /** Natural Earth's countries at 1:50m, stripped to name and shape; see the README beside it. */
  static final String BUILT_IN = "geo/countries.geojson.gz";
  // the memory a file may need per byte of it: an SVG's tree, about; a GeoJSON, read as a stream,
  // needs less
  private static final long TREE_PER_BYTE = 10;
  // the name property most files have, in the order guessed
  private static final List<String> NAME_KEYS =
      List.of("NAME", "name", "ADMIN", "admin", "NAME_EN", "name_en", "NAME_LONG", "Name");
  // features looked at for the properties a file has
  private static final int KEYS_FROM = 50;
  // Mercator reaches no pole: latitudes beyond are taken as this
  private static final double MERCATOR_MOST = 85;
  /** The name of the features without one. */
  static final String UNNAMED = "Unnamed";

  private static final Comparator<Country> BY_NAME =
      Comparator.comparing(Country::name, String.CASE_INSENSITIVE_ORDER);

  private GeoData() {}

  /**
   * A country: its polygons, each its outer ring and then its holes, each ring its points as
   * longitude, latitude, longitude, latitude… without the closing point.
   */
  record Country(String name, List<List<double[]>> polygons) {
    Country {
      polygons = List.copyOf(polygons);
    }
  }

  /** What Draw paints of the countries ticked. */
  enum Part {
    LAND,
    // each country's borders as lines and its name
    TERRITORIES
  }

  /** Where the countries come from: a file's neighbours may not share their points. */
  enum Source {
    // also Natural Earth's states and provinces, whose borders are shared exactly, and the world
    // in a year, whose few gaps are drawn better as they are than laid onto each other's lines
    BUILT_IN,
    FILE
  }

  /**
   * The countries ticked, cut to the area, where they go on the sheet, and what to draw.
   *
   * @param seaNames where the names of the seas come from, which name sea zones with the
   *     territories; none for a flat drawing, whose sheet is no part of the world
   */
  record Request(
      List<Country> countries,
      Fit fit,
      Set<Part> parts,
      Source source,
      Optional<BaseMaps> seaNames) {
    Request {
      countries = List.copyOf(countries);
      parts = Set.copyOf(parts);
    }

    Request(
        final List<Country> countries, final Fit fit, final Set<Part> parts, final Source source) {
      this(countries, fit, parts, source, Optional.empty());
    }
  }

  /** An area of the world in degrees, west to east and south to north. */
  record Extent(double west, double east, double south, double north) {
    boolean isValid() {
      return west < east && south < north;
    }

    /** Whether the box around the ring's points meets the area. */
    private boolean meets(final double[] ring) {
      double w = Double.MAX_VALUE;
      double e = -Double.MAX_VALUE;
      double s = Double.MAX_VALUE;
      double n = -Double.MAX_VALUE;
      for (int i = 0; i < ring.length; i += 2) {
        w = Math.min(w, ring[i]);
        e = Math.max(e, ring[i]);
        s = Math.min(s, ring[i + 1]);
        n = Math.max(n, ring[i + 1]);
      }
      return w < east && e > west && s < north && n > south;
    }
  }

  /** The areas offered; Oceania ends at 180°, so no country goes over the date line. */
  enum Preset {
    WORLD("World", new Extent(-180, 180, -58, 84), Projection.MILLER),
    EUROPE("Europe", new Extent(-25, 45, 34, 72), Projection.MERCATOR),
    ASIA("Asia", new Extent(25, 180, -11, 78), Projection.MILLER),
    AFRICA("Africa", new Extent(-20, 55, -36, 38), Projection.MERCATOR),
    NORTH_AMERICA("North America", new Extent(-170, -50, 7, 75), Projection.MILLER),
    SOUTH_AMERICA("South America", new Extent(-85, -33, -57, 14), Projection.MERCATOR),
    OCEANIA("Oceania", new Extent(110, 180, -50, 0), Projection.MERCATOR),
    MIDDLE_EAST("Middle East", new Extent(24, 64, 11, 43), Projection.MERCATOR),
    // the 48 states, without Alaska and Hawaii
    USA("USA", new Extent(-125, -66, 24, 50), Projection.MERCATOR),
    BRITISH_ISLES("British Isles", new Extent(-11, 2, 49.5, 61), Projection.MERCATOR);

    final String title;
    final Extent extent;
    final Projection projection;

    Preset(final String title, final Extent extent, final Projection projection) {
      this.title = title;
      this.extent = extent;
      this.projection = projection;
    }

    @Override
    public String toString() {
      return title;
    }
  }

  /** How longitude and latitude become a flat map: x is the longitude in each. */
  enum Projection {
    EQUIRECTANGULAR("Equirectangular"),
    MERCATOR("Mercator"),
    MILLER("Miller");

    private final String title;

    Projection(final String title) {
      this.title = title;
    }

    /** The latitude's height on the map, in the longitude's radians. */
    double y(final double latitude) {
      return switch (this) {
        case EQUIRECTANGULAR -> Math.toRadians(latitude);
        case MERCATOR -> {
          final double phi =
              Math.toRadians(Math.clamp(latitude, -MERCATOR_MOST, MERCATOR_MOST));
          yield Math.log(Math.tan(Math.PI / 4 + phi / 2));
        }
        case MILLER -> 1.25 * Math.log(Math.tan(Math.PI / 4 + 0.4 * Math.toRadians(latitude)));
      };
    }

    @Override
    public String toString() {
      return title;
    }
  }

  /** Where a point of the area lies on the sheet: the area projected, as big as fits, centered. */
  record Fit(Extent extent, Projection projection, double scale, double left, double top) {
    static Fit of(final Extent extent, final Projection projection, final Dimension sheet) {
      final double wide = Math.toRadians(extent.east() - extent.west());
      final double high = projection.y(extent.north()) - projection.y(extent.south());
      final double scale = Math.min(sheet.width / wide, sheet.height / high);
      return new Fit(
          extent,
          projection,
          scale,
          (sheet.width - wide * scale) / 2,
          (sheet.height - high * scale) / 2);
    }

    Point2D.Double at(final double longitude, final double latitude) {
      return new Point2D.Double(
          left + Math.toRadians(longitude - extent.west()) * scale,
          top + (projection.y(extent.north()) - projection.y(latitude)) * scale);
    }
  }

  /** The built-in countries, read once. */
  static List<Country> builtIn() {
    return BuiltIn.COUNTRIES;
  }

  private static final class BuiltIn {
    private static final List<Country> COUNTRIES = read();

    private static List<Country> read() {
      try (InputStream in =
              Objects.requireNonNull(GeoData.class.getResourceAsStream(BUILT_IN), BUILT_IN);
          Reader reader =
              new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8)) {
        return countries(features(reader), "NAME");
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  /** A feature with an area: its properties that hold a text, and its polygons. */
  record Feature(Map<String, String> texts, List<List<double[]>> polygons) {
    Feature {
      texts = Map.copyOf(texts);
      polygons = List.copyOf(polygons);
    }
  }

  /**
   * A file read: its features, the properties that may name them as *Names from* offers them and
   * the likeliest of them, and, for a flat drawing (an SVG), the area around it in its own
   * coordinates, x as longitude and −y as latitude, which is fitted as it is (Equirectangular);
   * none for a file in longitude and latitude.
   *
   * @param leftOut the shapes of an SVG that are no region: not filled, open, not read or its
   *     background
   */
  record FileRead(
      List<Feature> features,
      List<String> nameKeys,
      Optional<String> nameKey,
      Optional<Extent> flat,
      int leftOut) {
    FileRead {
      features = List.copyOf(features);
      nameKeys = List.copyOf(nameKeys);
    }
  }

  /**
   * The file's features, a GeoJSON file's or, for a name ending in .svg, an SVG's shapes ({@link
   * SvgData}), read only if Java's memory has room for ten times the file, as an SVG's tree may
   * need; IOException when it does not read or is too big.
   *
   * @param freeBytes the bytes Java may still take, {@link MapFiles#freeMemory}
   */
  static FileRead read(final Path file, final long freeBytes) throws IOException {
    final long size = Files.size(file);
    if (size * TREE_PER_BYTE > freeBytes) {
      throw new IOException(
          "It is too big for the memory left: about "
              + (size * TREE_PER_BYTE - freeBytes + 999_999) / 1_000_000
              + " MB are missing.");
    }
    try {
      if (file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".svg")) {
        try (InputStream in = Files.newInputStream(file)) {
          return SvgData.parse(in);
        }
      }
      try (Reader in = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
        final List<Feature> features = features(in);
        final List<String> keys = nameKeys(features);
        return new FileRead(features, keys, guessName(keys), Optional.empty(), 0);
      }
    } catch (final OutOfMemoryError e) {
      // what was read is garbage once thrown: the editor goes on
      throw new IOException("It is too big for the memory left.", e);
    }
  }

  /**
   * The features with Polygons or MultiPolygons of a GeoJSON FeatureCollection, read as a stream,
   * so a big file needs little more than its points; IOException when it is none.
   */
  static List<Feature> features(final Reader in) throws IOException {
    return features(in, key -> true, DoubleUnaryOperator.identity());
  }

  /**
   * As {@link #features}, for a big file of the net: only these text properties kept, and the
   * coordinates rounded to 3 decimals (about 100 m) as the built-in countries' are, so a border
   * two regions share stays the same points in both.
   */
  static List<Feature> slimFeatures(final Reader in, final Set<String> kept) throws IOException {
    return features(in, kept::contains, degrees -> Math.round(degrees * 1000) / 1000.0);
  }

  // lenient as Gson's own parser reads, so a file with a comment is not refused; setLenient and
  // not setStrictness, which an older TripleA's Gson does not have
  @SuppressWarnings("deprecation")
  private static List<Feature> features(
      final Reader in, final Predicate<String> kept, final DoubleUnaryOperator rounded)
      throws IOException {
    final JsonReader json = new JsonReader(in);
    json.setLenient(true);
    try {
      Optional<List<Feature>> features = Optional.empty();
      if (json.peek() == JsonToken.BEGIN_OBJECT) {
        json.beginObject();
        while (json.hasNext()) {
          if (json.nextName().equals("features") && json.peek() == JsonToken.BEGIN_ARRAY) {
            features = Optional.of(featuresIn(json, kept, rounded));
          } else {
            json.skipValue();
          }
        }
      }
      return features.orElseThrow(() -> new IOException("It is no GeoJSON FeatureCollection."));
    } catch (final MalformedJsonException
        | EOFException
        | IllegalStateException
        | NumberFormatException e) {
      throw new IOException("It does not read as GeoJSON: " + e.getMessage(), e);
    }
  }

  private static List<Feature> featuresIn(
      final JsonReader json, final Predicate<String> kept, final DoubleUnaryOperator rounded)
      throws IOException {
    final List<Feature> features = new ArrayList<>();
    json.beginArray();
    while (json.hasNext()) {
      if (json.peek() == JsonToken.BEGIN_OBJECT) {
        feature(json, kept, rounded).ifPresent(features::add);
      } else {
        json.skipValue();
      }
    }
    json.endArray();
    return features;
  }

  /** The feature, if it has an area: its properties that hold a text and are kept. */
  private static Optional<Feature> feature(
      final JsonReader json, final Predicate<String> kept, final DoubleUnaryOperator rounded)
      throws IOException {
    final Map<String, String> texts = new LinkedHashMap<>();
    List<List<double[]>> polygons = List.of();
    json.beginObject();
    while (json.hasNext()) {
      final String name = json.nextName();
      if (name.equals("properties") && json.peek() == JsonToken.BEGIN_OBJECT) {
        json.beginObject();
        while (json.hasNext()) {
          final String key = json.nextName();
          if (json.peek() == JsonToken.STRING && kept.test(key)) {
            texts.put(key, json.nextString());
          } else {
            json.skipValue();
          }
        }
        json.endObject();
      } else if (name.equals("geometry") && json.peek() == JsonToken.BEGIN_OBJECT) {
        polygons = polygons(json, rounded);
      } else {
        json.skipValue();
      }
    }
    json.endObject();
    return polygons.isEmpty() ? Optional.empty() : Optional.of(new Feature(texts, polygons));
  }

  /** The properties of the first features that hold a text, eg NAME, sorted. */
  static List<String> nameKeys(final List<Feature> features) {
    final Set<String> keys = new TreeSet<>();
    features.stream().limit(KEYS_FROM).forEach(f -> keys.addAll(f.texts().keySet()));
    return List.copyOf(keys);
  }

  /** The property that most likely holds the names: NAME, name, ADMIN…, else one called so. */
  static Optional<String> guessName(final List<String> keys) {
    return NAME_KEYS.stream()
        .filter(keys::contains)
        .findFirst()
        .or(
            () ->
                keys.stream()
                    .filter(k -> k.toLowerCase(Locale.ROOT).contains("name"))
                    .findFirst())
        .or(() -> keys.stream().findFirst());
  }

  /**
   * The features by the name property, those of one name as one country, sorted by name; a
   * feature without the name is "Unnamed".
   */
  static List<Country> countries(final List<Feature> features, final String nameKey) {
    final Map<String, List<List<double[]>>> byName = new LinkedHashMap<>();
    for (final Feature feature : features) {
      byName
          .computeIfAbsent(name(feature, nameKey), name -> new ArrayList<>())
          .addAll(feature.polygons());
    }
    return byName.entrySet().stream()
        .map(e -> new Country(e.getKey(), e.getValue()))
        .sorted(BY_NAME)
        .toList();
  }

  /**
   * The features as a region each, sorted by name, for the units of many countries, eg states and
   * provinces, and no two of one name: what tells two apart follows the name in brackets, the kind
   * where a country has the name twice ("Cork [County]", "Cork [City]"), the country where more
   * than one has it ("Limburg [Belgium]", "Limburg [Netherlands]"), and a number where these are
   * the same too ("Tashkent [Region]", "Tashkent [Region 2]"). Square brackets, as a territory's
   * name is cut before a round one ({@link RedrawDialog#plain}) and Done would then make one
   * territory of the two.
   */
  static List<Country> regions(
      final List<Feature> features,
      final String nameKey,
      final String countryKey,
      final String kindKey) {
    final Map<String, Set<String>> countriesOf = new HashMap<>();
    final Map<List<String>, Integer> timesIn = new HashMap<>();
    for (final Feature feature : features) {
      final String name = name(feature, nameKey);
      final String country = name(feature, countryKey);
      countriesOf.computeIfAbsent(name, n -> new HashSet<>()).add(country);
      timesIn.merge(List.of(name, country), 1, Integer::sum);
    }
    final Map<List<String>, Integer> given = new HashMap<>();
    final List<Country> regions = new ArrayList<>();
    for (final Feature feature : features) {
      final String name = name(feature, nameKey);
      final String country = name(feature, countryKey);
      final List<String> apart = new ArrayList<>();
      if (timesIn.get(List.of(name, country)) > 1) {
        text(feature, kindKey).ifPresent(apart::add);
      }
      if (countriesOf.get(name).size() > 1) {
        apart.add(country);
      }
      final String told = String.join(", ", apart);
      // inside the brackets, as Draw numbers a territory's further pieces after its name
      final int nth = given.merge(List.of(name, told), 1, Integer::sum);
      final String inBrackets = nth == 1 ? told : (told + " " + nth).strip();
      regions.add(
          new Country(
              inBrackets.isEmpty() ? name : name + " [" + inBrackets + "]", feature.polygons()));
    }
    return regions.stream().sorted(BY_NAME).toList();
  }

  /** The feature's property as plain text, {@value #UNNAMED} without it. */
  private static String name(final Feature feature, final String key) {
    return text(feature, key).orElse(UNNAMED);
  }

  private static Optional<String> text(final Feature feature, final String key) {
    return Optional.ofNullable(feature.texts().get(key))
        .map(GeoData::plain)
        .filter(text -> !text.isEmpty());
  }

  /**
   * A name from a file as plain text: control characters gone, and no leading "<", so Swing never
   * takes it for HTML, which could fetch pictures from anywhere.
   */
  static String plain(final String name) {
    final String stripped = name.replaceAll("\\p{Cntrl}", "").strip();
    return stripped.startsWith("<") ? "‹" + stripped.substring(1) : stripped;
  }

  /** A geometry's polygons; none for points and lines, which have no area to draw. */
  private static List<List<double[]>> polygons(
      final JsonReader json, final DoubleUnaryOperator rounded) throws IOException {
    String type = "";
    Object coordinates = List.of();
    json.beginObject();
    while (json.hasNext()) {
      final String name = json.nextName();
      if (name.equals("type") && json.peek() == JsonToken.STRING) {
        type = json.nextString();
      } else if (name.equals("coordinates") && json.peek() == JsonToken.BEGIN_ARRAY) {
        json.beginArray();
        // read before the type is known, which may come after them: a MultiPolygon's are deepest
        coordinates = nested(json, rounded, 2);
      } else {
        json.skipValue();
      }
    }
    json.endObject();
    final List<List<double[]>> polygons = new ArrayList<>();
    if (coordinates instanceof List<?> parts) {
      if (type.equals("Polygon")) {
        polygon(parts).ifPresent(polygons::add);
      } else if (type.equals("MultiPolygon")) {
        for (final Object each : parts) {
          if (each instanceof List<?> rings) {
            polygon(rings).ifPresent(polygons::add);
          }
        }
      }
    }
    return polygons;
  }

  /** The rings with 3 points or more, the outer one first; none without that. */
  private static Optional<List<double[]>> polygon(final List<?> rings) {
    final List<double[]> read = new ArrayList<>();
    for (final Object ring : rings) {
      if (ring instanceof double[] points && points.length >= 6) {
        read.add(points);
      } else if (read.isEmpty()) {
        return Optional.empty();
      }
    }
    return read.isEmpty() ? Optional.empty() : Optional.of(read);
  }

  /**
   * What follows an array's "[", to its "]", kept small: a ring, an array of positions, as its
   * points (longitude, latitude…, one the same as the one before and the closing one left out);
   * an array of arrays as the list of what they hold. What is no array is skipped, as is a
   * position that is no two finite numbers.
   *
   * @param deeper how many arrays may still nest before the ring; what nests deeper is skipped
   */
  private static Object nested(
      final JsonReader json, final DoubleUnaryOperator rounded, final int deeper)
      throws IOException {
    final List<Object> parts = new ArrayList<>();
    double[] points = new double[16];
    int n = 0;
    while (json.hasNext()) {
      if (json.peek() != JsonToken.BEGIN_ARRAY) {
        json.skipValue();
        continue;
      }
      json.beginArray();
      final JsonToken first = json.peek();
      if (first == JsonToken.BEGIN_ARRAY || first == JsonToken.END_ARRAY) {
        if (deeper > 0) {
          parts.add(nested(json, rounded, deeper - 1));
        } else {
          skipToEnd(json);
        }
        continue;
      }
      final OptionalDouble longitude = coordinate(json);
      final OptionalDouble latitude = json.hasNext() ? coordinate(json) : OptionalDouble.empty();
      skipToEnd(json);
      if (longitude.isEmpty() || latitude.isEmpty()) {
        continue;
      }
      final double x = rounded.applyAsDouble(longitude.getAsDouble());
      final double y = rounded.applyAsDouble(latitude.getAsDouble());
      if (n == 0 || points[n - 2] != x || points[n - 1] != y) {
        if (n == points.length) {
          points = Arrays.copyOf(points, n * 2);
        }
        points[n++] = x;
        points[n++] = y;
      }
    }
    json.endArray();
    if (n == 0 && !parts.isEmpty()) {
      return parts;
    }
    // GeoJSON closes a ring with its first point
    if (n >= 4 && points[0] == points[n - 2] && points[1] == points[n - 1]) {
      n -= 2;
    }
    return Arrays.copyOf(points, n);
  }

  private static void skipToEnd(final JsonReader json) throws IOException {
    while (json.hasNext()) {
      json.skipValue();
    }
    json.endArray();
  }

  /** The next value if it is a finite number; none for a text, null, NaN or Infinity. */
  private static OptionalDouble coordinate(final JsonReader json) throws IOException {
    if (json.peek() != JsonToken.NUMBER) {
      json.skipValue();
      return OptionalDouble.empty();
    }
    final double read = json.nextDouble();
    return Double.isFinite(read) ? OptionalDouble.of(read) : OptionalDouble.empty();
  }

  /** The countries cut to the area; those left without a part in it are left out. */
  static List<Country> in(final List<Country> countries, final Extent extent) {
    final List<Country> inside = new ArrayList<>();
    for (final Country country : countries) {
      final List<List<double[]>> polygons = new ArrayList<>();
      for (final List<double[]> polygon : country.polygons()) {
        if (!extent.meets(polygon.getFirst())) {
          continue;
        }
        final List<double[]> rings = new ArrayList<>();
        for (final double[] ring : polygon) {
          final double[] cut = clipped(ring, extent);
          if (cut.length >= 6) {
            rings.add(cut);
          } else if (rings.isEmpty()) {
            break;
          }
        }
        if (!rings.isEmpty()) {
          polygons.add(rings);
        }
      }
      if (!polygons.isEmpty()) {
        inside.add(new Country(country.name(), polygons));
      }
    }
    return inside;
  }

  /** The ring cut at the area's sides (Sutherland–Hodgman), side by side. */
  static double[] clipped(final double[] ring, final Extent extent) {
    double[] cut = ring;
    // west, east, south, north: the axis (0 longitude, 1 latitude), the edge, which side is in
    final double[][] sides = {
      {0, extent.west(), 1}, {0, extent.east(), -1}, {1, extent.south(), 1}, {1, extent.north(), -1}
    };
    for (final double[] side : sides) {
      final int axis = (int) side[0];
      final double edge = side[1];
      final double in = side[2];
      final int points = cut.length / 2;
      final double[] next = new double[points * 4 + 4];
      int n = 0;
      for (int i = 0; i < points; i++) {
        final int a = ((i + points - 1) % points) * 2;
        final int b = i * 2;
        final boolean aIn = (cut[a + axis] - edge) * in >= 0;
        final boolean bIn = (cut[b + axis] - edge) * in >= 0;
        if (aIn != bIn) {
          final double t = (edge - cut[a + axis]) / (cut[b + axis] - cut[a + axis]);
          next[n++] = cut[a] + t * (cut[b] - cut[a]);
          next[n++] = cut[a + 1] + t * (cut[b + 1] - cut[a + 1]);
        }
        if (bIn) {
          next[n++] = cut[b];
          next[n++] = cut[b + 1];
        }
      }
      cut = Arrays.copyOf(next, n);
      if (cut.length < 6) {
        return new double[0];
      }
    }
    return cut;
  }

  /**
   * What Draw paints, in the sheet's pixels: every polygon as land, and each country with a ring
   * left on the sheet as a region; which of them keep an area of their own, Draw finds as Done
   * does; the named seas on the sheet, when asked for, to name sea zones.
   */
  record Drawing(List<List<List<Point>>> land, List<Region> countries, List<Region> seas) {
    Drawing {
      land = List.copyOf(land);
      countries = List.copyOf(countries);
      seas = List.copyOf(seas);
    }

    Drawing(final List<List<List<Point>>> land, final List<Region> countries) {
      this(land, countries, List.of());
    }

    /** The land as one shape ({@link #shapeOf}). */
    Shape landShape() {
      return shapeOf(land);
    }
  }

  /** A country on the sheet: its name and its polygons, each its outer ring and then its holes. */
  record Region(String name, List<List<List<Point>>> polygons) {
    Region {
      polygons = List.copyOf(polygons);
    }

    Shape shape() {
      return shapeOf(polygons);
    }
  }

  /**
   * The polygons as one shape: each outer ring turned one way and its holes the other, non-zero,
   * so a hole stays out but where two features overlap, eg imprecise borders or an island given
   * twice, stays in.
   */
  private static Shape shapeOf(final List<List<List<Point>>> polygons) {
    final Path2D shape = new Path2D.Float(Path2D.WIND_NON_ZERO);
    for (final List<List<Point>> polygon : polygons) {
      for (int i = 0; i < polygon.size(); i++) {
        final List<Point> ring = polygon.get(i);
        final boolean turned = (area(ring) > 0) != (i == 0);
        final List<Point> path = turned ? ring.reversed() : ring;
        shape.moveTo(path.getFirst().x, path.getFirst().y);
        path.forEach(p -> shape.lineTo(p.x, p.y));
        shape.closePath();
      }
    }
    return shape;
  }

  /** The countries, cut to the fit's area ({@link #in}), as Draw paints them on the sheet. */
  static Drawing drawing(final List<Country> countries, final Fit fit) {
    return drawing(countries, fit, UnaryOperator.identity());
  }

  /**
   * As {@link #drawing}, each ring's pixels first laid onto the picture's lines and the rings'
   * before it within reach ({@link MapPicture#snappedToLines}): for a file whose neighbours do not
   * share their points, so their two borders become one line and no sliver is left between.
   */
  static Drawing snappedDrawing(
      final List<Country> countries, final Fit fit, final BufferedImage picture, final int reach) {
    return drawing(countries, fit, rings -> MapPicture.snappedEach(picture, rings, reach));
  }

  /**
   * @param snap the rings moved, each at its index; one left empty is dropped
   */
  private static Drawing drawing(
      final List<Country> countries,
      final Fit fit,
      final UnaryOperator<List<List<Point>>> snap) {
    final List<List<Point>> projected = new ArrayList<>();
    for (final Country country : countries) {
      for (final List<double[]> polygon : country.polygons()) {
        polygon.forEach(ring -> projected.add(onSheet(ring, fit)));
      }
    }
    final List<List<Point>> moved = snap.apply(projected);
    final List<List<List<Point>>> land = new ArrayList<>();
    final List<Region> regions = new ArrayList<>();
    int next = 0;
    for (final Country country : countries) {
      final List<List<List<Point>>> mine = new ArrayList<>();
      for (final List<double[]> polygon : country.polygons()) {
        final List<List<Point>> rings = new ArrayList<>();
        for (int r = 0; r < polygon.size(); r++) {
          final List<Point> onSheet = moved.get(next++);
          if (onSheet.size() >= 3) {
            rings.add(onSheet);
          } else if (r == 0) {
            // without its outer ring a hole would become land
            next += polygon.size() - 1;
            break;
          }
        }
        if (!rings.isEmpty()) {
          mine.add(rings);
        }
      }
      land.addAll(mine);
      if (!mine.isEmpty()) {
        regions.add(new Region(country.name(), mine));
      }
    }
    return new Drawing(land, regions);
  }

  /** The ring's points on the sheet, to the pixel, a point the same as the one before left out. */
  private static List<Point> onSheet(final double[] ring, final Fit fit) {
    final List<Point> points = new ArrayList<>();
    for (int i = 0; i < ring.length; i += 2) {
      final Point2D.Double at = fit.at(ring[i], ring[i + 1]);
      final Point p = new Point((int) Math.round(at.x), (int) Math.round(at.y));
      if (points.isEmpty() || !points.getLast().equals(p)) {
        points.add(p);
      }
    }
    if (points.size() > 1 && points.getFirst().equals(points.getLast())) {
      points.removeLast();
    }
    return points;
  }

  /** The ring's area, signed by its turn (shoelace). */
  private static double area(final List<Point> ring) {
    double twice = 0;
    for (int i = 0; i < ring.size(); i++) {
      final Point a = ring.get(i);
      final Point b = ring.get((i + 1) % ring.size());
      twice += (double) a.x * b.y - (double) b.x * a.y;
    }
    return twice / 2;
  }
}
