package eddies.mapeditor;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;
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
  // a file's tree in memory per byte of it, about, as Gson keeps every number as an object
  private static final long TREE_PER_BYTE = 10;
  // the name property most files have, in the order guessed
  private static final List<String> NAME_KEYS =
      List.of("NAME", "name", "ADMIN", "admin", "NAME_EN", "name_en", "NAME_LONG", "Name");
  // features looked at for the properties a file has
  private static final int KEYS_FROM = 50;
  // Mercator reaches no pole: latitudes beyond are taken as this
  private static final double MERCATOR_MOST = 85;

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
    BUILT_IN,
    FILE
  }

  /** The countries ticked, cut to the area, where they go on the sheet, and what to draw. */
  record Request(List<Country> countries, Fit fit, Set<Part> parts, Source source) {
    Request {
      countries = List.copyOf(countries);
      parts = Set.copyOf(parts);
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
    MIDDLE_EAST("Middle East", new Extent(24, 64, 11, 43), Projection.MERCATOR);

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
        return countries(features(parse(reader)), "NAME");
      } catch (final IOException e) {
        throw new UncheckedIOException(e);
      }
    }
  }

  /** The file's FeatureCollection; IOException when it is none. */
  static JsonObject parse(final Reader in) throws IOException {
    try {
      final JsonElement root = JsonParser.parseReader(in);
      if (root.isJsonObject()
          && root.getAsJsonObject().has("features")
          && root.getAsJsonObject().get("features").isJsonArray()) {
        return root.getAsJsonObject();
      }
    } catch (final JsonParseException | IllegalStateException e) {
      throw new IOException("It does not read as GeoJSON: " + e.getMessage(), e);
    }
    throw new IOException("It is no GeoJSON FeatureCollection.");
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
   * @param leftOut the shapes of an SVG that are no region: not filled, open or not read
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
   * SvgData}), read only if Java's memory has room for its tree, about ten times the file;
   * IOException when it does not read or is too big.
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
        final List<Feature> features = features(parse(in));
        final List<String> keys = nameKeys(features);
        return new FileRead(features, keys, guessName(keys), Optional.empty(), 0);
      }
    } catch (final OutOfMemoryError e) {
      // the tree is garbage once thrown: the editor goes on
      throw new IOException("It is too big for the memory left.", e);
    }
  }

  /** The collection's features with Polygons or MultiPolygons, so its tree may go. */
  static List<Feature> features(final JsonObject collection) {
    final List<Feature> features = new ArrayList<>();
    for (final JsonElement feature : collection.getAsJsonArray("features")) {
      if (!feature.isJsonObject()) {
        continue;
      }
      final List<List<double[]>> polygons = polygons(feature.getAsJsonObject().get("geometry"));
      if (polygons.isEmpty()) {
        continue;
      }
      final Map<String, String> texts = new LinkedHashMap<>();
      properties(feature)
          .ifPresent(
              p ->
                  p.entrySet().stream()
                      .filter(e -> e.getValue().isJsonPrimitive())
                      .filter(e -> e.getValue().getAsJsonPrimitive().isString())
                      .forEach(e -> texts.put(e.getKey(), e.getValue().getAsString())));
      features.add(new Feature(texts, polygons));
    }
    return features;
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
      final String name =
          Optional.ofNullable(feature.texts().get(nameKey))
              .map(GeoData::plain)
              .filter(n -> !n.isEmpty())
              .orElse("Unnamed");
      byName.computeIfAbsent(name, n -> new ArrayList<>()).addAll(feature.polygons());
    }
    return byName.entrySet().stream()
        .map(e -> new Country(e.getKey(), e.getValue()))
        .sorted(Comparator.comparing(Country::name, String.CASE_INSENSITIVE_ORDER))
        .toList();
  }

  /**
   * A name from a file as plain text: control characters gone, and no leading "<", so Swing never
   * takes it for HTML, which could fetch pictures from anywhere.
   */
  static String plain(final String name) {
    final String stripped = name.replaceAll("\\p{Cntrl}", "").strip();
    return stripped.startsWith("<") ? "‹" + stripped.substring(1) : stripped;
  }

  private static Optional<JsonObject> properties(final JsonElement feature) {
    return Optional.of(feature)
        .filter(JsonElement::isJsonObject)
        .map(f -> f.getAsJsonObject().get("properties"))
        .filter(JsonElement::isJsonObject)
        .map(JsonElement::getAsJsonObject);
  }

  private static List<List<double[]>> polygons(final JsonElement geometry) {
    if (geometry == null || !geometry.isJsonObject()) {
      return List.of();
    }
    final JsonObject shape = geometry.getAsJsonObject();
    final JsonElement type = shape.get("type");
    final JsonElement coordinates = shape.get("coordinates");
    if (type == null
        || !type.isJsonPrimitive()
        || coordinates == null
        || !coordinates.isJsonArray()) {
      return List.of();
    }
    final List<List<double[]>> polygons = new ArrayList<>();
    switch (type.getAsString()) {
      case "Polygon" -> polygon(coordinates.getAsJsonArray()).ifPresent(polygons::add);
      case "MultiPolygon" -> {
        for (final JsonElement each : coordinates.getAsJsonArray()) {
          if (each.isJsonArray()) {
            polygon(each.getAsJsonArray()).ifPresent(polygons::add);
          }
        }
      }
      default -> {
        // points and lines have no area to draw
      }
    }
    return polygons;
  }

  /** The rings with 3 points or more, the outer one first; none without that. */
  private static Optional<List<double[]>> polygon(final JsonArray rings) {
    final List<double[]> read = new ArrayList<>();
    for (final JsonElement ring : rings) {
      if (!ring.isJsonArray()) {
        continue;
      }
      final List<JsonElement> points = ring.getAsJsonArray().asList();
      final double[] values = new double[points.size() * 2];
      int n = 0;
      for (final JsonElement point : points) {
        final JsonArray position = point.isJsonArray() ? point.getAsJsonArray() : new JsonArray();
        final OptionalDouble longitude =
            position.size() >= 2 ? coordinate(position.get(0)) : OptionalDouble.empty();
        final OptionalDouble latitude =
            position.size() >= 2 ? coordinate(position.get(1)) : OptionalDouble.empty();
        if (longitude.isPresent() && latitude.isPresent()) {
          values[n++] = longitude.getAsDouble();
          values[n++] = latitude.getAsDouble();
        }
      }
      // GeoJSON closes a ring with its first point
      if (n >= 4 && values[0] == values[n - 2] && values[1] == values[n - 1]) {
        n -= 2;
      }
      if (n >= 6) {
        read.add(Arrays.copyOf(values, n));
      } else if (read.isEmpty()) {
        return Optional.empty();
      }
    }
    return read.isEmpty() ? Optional.empty() : Optional.of(read);
  }

  /** A number that is finite; none for a text, null, NaN or Infinity, which Gson reads too. */
  private static OptionalDouble coordinate(final JsonElement value) {
    if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
      return OptionalDouble.empty();
    }
    try {
      final double read = value.getAsDouble();
      return Double.isFinite(read) ? OptionalDouble.of(read) : OptionalDouble.empty();
    } catch (final NumberFormatException e) {
      return OptionalDouble.empty();
    }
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
   * does.
   */
  record Drawing(List<List<List<Point>>> land, List<Region> countries) {
    Drawing {
      land = List.copyOf(land);
      countries = List.copyOf(countries);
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
