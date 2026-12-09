package eddies.mapeditor;

import games.strategy.triplea.Constants;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.triplea.util.PointFileReaderWriter;

/**
 * Draw's *From another map…*: another TripleA map's territories (outlines, centers, which are sea
 * zones, its small map), read to copy some of them onto this sheet with their part of its
 * picture, their borders and their names.
 *
 * @param folder the other map's folder with its polygons.txt
 */
record OtherMap(
    Path folder, MapFiles files, Set<String> seaZones, Optional<BufferedImage> smallMap) {
  private static final Pattern TERRITORY = Pattern.compile("<territory\\s[^>]*>");
  private static final Pattern NAME = Pattern.compile("\\bname\\s*=\\s*([\"'])(.*?)\\1");
  private static final Pattern WATER = Pattern.compile("\\bwater\\s*=\\s*([\"'])true\\1");
  private static final Pattern ENTITY = Pattern.compile("&(#?[xX]?[0-9a-fA-F]+|[a-z]+);");
  // without a game to read, names like these are sea zones, as most maps name them
  private static final Pattern SEA_NAME = Pattern.compile("(?i)\\b(sea zone|sz)\\b");

  /** What of the territories ticked is copied. */
  enum Part {
    PICTURE,
    BORDERS,
    NAMES
  }

  /** The territories ticked, where they go and what of them is copied. */
  record Request(OtherMap from, List<String> territories, Place place, Set<Part> parts) {
    Request {
      territories = List.copyOf(territories);
      parts = Set.copyOf(parts);
    }
  }

  /**
   * Where territories go on this sheet: the top left corner of their bounds at the point, their
   * pixels times the scale.
   */
  record Place(Rectangle bounds, double scale, Point at) {
    Place {
      bounds = new Rectangle(bounds);
      at = new Point(at);
    }

    /** The bounds fitted into the sheet, kept in shape and centered. */
    static Place fit(final Rectangle bounds, final Dimension sheet) {
      return centered(
          bounds,
          Math.min(
              sheet.width / (double) Math.max(1, bounds.width),
              sheet.height / (double) Math.max(1, bounds.height)),
          sheet);
    }

    /** The bounds at their own size, centered on the sheet. */
    static Place keepSize(final Rectangle bounds, final Dimension sheet) {
      return centered(bounds, 1, sheet);
    }

    /** The bounds at the scale, centered on the sheet. */
    static Place centered(
        final Rectangle bounds, final double scale, final Dimension sheet) {
      return new Place(
          bounds,
          scale,
          new Point(
              (int) Math.round((sheet.width - bounds.width * scale) / 2),
              (int) Math.round((sheet.height - bounds.height * scale) / 2)));
    }

    /** Where the other map's point lies on this sheet. */
    Point on(final Point theirs) {
      return new Point(
          (int) Math.round(at.x + (theirs.x - bounds.x) * scale),
          (int) Math.round(at.y + (theirs.y - bounds.y) * scale));
    }

    /** What the bounds cover on this sheet. */
    Rectangle covered() {
      return new Rectangle(
          at.x,
          at.y,
          (int) Math.ceil(bounds.width * scale),
          (int) Math.ceil(bounds.height * scale));
    }
  }

  /**
   * The map in the chosen folder, there, at the top of its map (map.yml) or in its map/ folder;
   * IOException in plain words when it is this map, has no territories or its picture does not
   * read.
   *
   * @param own this map's folder, which is refused
   */
  static OtherMap read(final Path chosen, final Optional<Path> own) throws IOException {
    final Path root = MapFolder.rootOf(chosen);
    final Optional<Path> folder =
        Stream.of(chosen, root, root.resolve("map"))
            .filter(f -> Files.isRegularFile(f.resolve(MapFiles.POLYGONS)))
            .findFirst();
    if (folder.isEmpty()) {
      throw new IOException(
          "There is no "
              + MapFiles.POLYGONS
              + " in "
              + chosen.getFileName()
              + ": it has no territories to copy.");
    }
    if (own.filter(o -> sameFolder(MapFolder.rootOf(o), root) || sameFolder(o, folder.get()))
        .isPresent()) {
      throw new IOException("That is this map: choose another one.");
    }
    final MapFiles files = slimRead(folder.get());
    if (files.polygons().isEmpty()) {
      throw new IOException("Its " + MapFiles.POLYGONS + " has no territories.");
    }
    if (files.tile(0, 0).flatMap(MapPicture::sizeOf).filter(OtherMap::fitsTile).isEmpty()) {
      throw new IOException(
          "Its picture does not read: "
              + chosen.getFileName()
              + " has no readable baseTiles.");
    }
    return new OtherMap(folder.get(), files, seaZones(root, files), smallMap(folder.get()));
  }

  /**
   * Only what copying needs: outlines, centers and map.properties (size, tiles), not Draw's files
   * or the place files, which may be big.
   */
  private static MapFiles slimRead(final Path folder) throws IOException {
    try {
      final Path centers = folder.resolve(MapFiles.CENTERS);
      final Properties properties = new Properties();
      final Path file = folder.resolve(MapFiles.MAP_PROPERTIES);
      if (Files.isRegularFile(file)) {
        try (InputStream in = Files.newInputStream(file)) {
          properties.load(in);
        }
      }
      return new MapFiles(
          Optional.of(folder),
          PointFileReaderWriter.readOneToManyPolygons(folder.resolve(MapFiles.POLYGONS)),
          Files.isRegularFile(centers) ? PointFileReaderWriter.readOneToOne(centers) : Map.of(),
          properties,
          Optional.empty(),
          Map.of(),
          Map.of(),
          Optional.empty(),
          MapFiles.Places.none());
      // TripleA's reader throws IllegalArgumentException and others for lines it cannot read
    } catch (final IOException | RuntimeException e) {
      throw new IOException("Its " + MapFiles.POLYGONS + " or centers.txt does not read.", e);
    }
  }

  // a tile bigger than the game cuts would take memory its size does not say, eg a crafted one
  private static boolean fitsTile(final Dimension size) {
    final int most = MapFiles.tileSize();
    return size.width > 0 && size.height > 0 && size.width <= most && size.height <= most;
  }

  private static boolean sameFolder(final Path one, final Path other) {
    try {
      return Files.isSameFile(one, other);
    } catch (final IOException e) {
      return false;
    }
  }

  /**
   * The sea zones as the map's first game marks them (water="true"), read as text, as the whole
   * game would take long on a big map; without a game that reads or marks any, those named like
   * sea zones.
   */
  private static Set<String> seaZones(final Path root, final MapFiles files) {
    try {
      final Optional<Path> game = MapFolder.gamesOf(root).values().stream().findFirst();
      if (game.isPresent()) {
        // malformed bytes replaced, not refused: only the territories' names matter
        final String text =
            new String(Files.readAllBytes(game.get()), StandardCharsets.UTF_8);
        final Set<String> water = new HashSet<>();
        final Matcher territory = TERRITORY.matcher(text);
        while (territory.find()) {
          final String tag = territory.group();
          final Matcher name = NAME.matcher(tag);
          if (WATER.matcher(tag).find() && name.find()) {
            water.add(unescaped(name.group(2)));
          }
        }
        if (!water.isEmpty()) {
          return Set.copyOf(water);
        }
      }
    } catch (final IOException e) {
      // by name below
    }
    return files.polygons().keySet().stream()
        .filter(name -> SEA_NAME.matcher(name).find())
        .collect(Collectors.toUnmodifiableSet());
  }

  private static String unescaped(final String xml) {
    final Matcher entity = ENTITY.matcher(xml);
    final StringBuilder plain = new StringBuilder();
    while (entity.find()) {
      final String name = entity.group(1);
      final String character =
          switch (name) {
            case "lt" -> "<";
            case "gt" -> ">";
            case "quot" -> "\"";
            case "apos" -> "'";
            case "amp" -> "&";
            default ->
                name.startsWith("#x") || name.startsWith("#X")
                    ? Character.toString(Integer.parseInt(name.substring(2), 16))
                    : name.startsWith("#")
                        ? Character.toString(Integer.parseInt(name.substring(1)))
                        : entity.group();
          };
      entity.appendReplacement(plain, Matcher.quoteReplacement(character));
    }
    entity.appendTail(plain);
    return plain.toString();
  }

  /** The map's small map, as the game reads it, if it reads. */
  private static Optional<BufferedImage> smallMap(final Path folder) {
    for (final String ending : Constants.SMALL_MAP_EXTENSIONS) {
      final Path file = folder.resolve(Constants.SMALL_MAP_FILENAME + "." + ending);
      if (Files.isRegularFile(file)) {
        try {
          return Optional.ofNullable(ImageIO.read(file.toFile()));
        } catch (final IOException e) {
          return Optional.empty();
        }
      }
    }
    return Optional.empty();
  }

  /** The map's name as its folder has it: the one with its map.yml, eg not its map/. */
  String name() {
    return String.valueOf(MapFolder.rootOf(folder).getFileName());
  }

  /** The territories by name, case ignored. */
  List<String> territories() {
    return files.polygons().keySet().stream()
        .sorted(String.CASE_INSENSITIVE_ORDER)
        .toList();
  }

  boolean isSea(final String territory) {
    return seaZones.contains(territory);
  }

  /** What the territories' outlines cover on the other map; empty for none. */
  Rectangle bounds(final Collection<String> territories) {
    final Rectangle bounds = new Rectangle(-1, -1);
    territories.forEach(
        t -> files.polygons().getOrDefault(t, List.of()).forEach(p -> bounds.add(p.getBounds())));
    return bounds.width < 0 ? new Rectangle() : bounds;
  }

  /**
   * Why their part of the picture finds no room: it is read, then scaled, 4 bytes a pixel each;
   * empty when there is room.
   */
  Optional<String> whyNoRoom(final Place place, final long freeBytes) {
    final Rectangle read = place.bounds().intersection(new Rectangle(files.size()));
    final Rectangle covered = place.covered();
    final long needed =
        4L * read.width * read.height
            + (place.scale() == 1 ? 0 : 4L * covered.width * covered.height);
    return needed < freeBytes
        ? Optional.empty()
        : Optional.of(
            "Their part of the picture ("
                + covered.width
                + " × "
                + covered.height
                + ") needs about "
                + (needed - freeBytes + 999_999) / 1_000_000
                + " MB more memory. Tick fewer territories, copy them smaller, or close other"
                + " programs.");
  }

  /**
   * The territories' part of the other map's picture, see-through outside their outlines,
   * scaled, and where it goes on this sheet: only the tiles under their bounds are read.
   * IOException when one of them does not read.
   */
  MapFiles.TerritoryPicture picture(final Collection<String> territories, final Place place)
      throws IOException {
    final Rectangle read = place.bounds().intersection(new Rectangle(files.size()));
    if (read.isEmpty()) {
      throw new IOException("They lie outside that map's picture.");
    }
    final BufferedImage cut =
        new BufferedImage(read.width, read.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = cut.createGraphics();
    g.translate(-read.x, -read.y);
    g.setClip(area(territories));
    final int size = MapFiles.tileSize();
    try {
      for (int column = read.x / size; column * size < read.x + read.width; column++) {
        for (int row = read.y / size; row * size < read.y + read.height; row++) {
          final Optional<Path> file = files.tile(column, row);
          if (file.isPresent()) {
            if (MapPicture.sizeOf(file.get()).filter(OtherMap::fitsTile).isEmpty()) {
              throw new IOException(
                  "Its picture tile "
                      + file.get().getFileName()
                      + " does not read or is bigger than a tile.");
            }
            final BufferedImage tile = ImageIO.read(file.get().toFile());
            if (tile == null) {
              throw new IOException(
                  "Its picture tile " + file.get().getFileName() + " does not read.");
            }
            g.drawImage(tile, column * size, row * size, null);
          }
        }
      }
    } finally {
      g.dispose();
    }
    final Point at = place.on(read.getLocation());
    if (place.scale() == 1) {
      return new MapFiles.TerritoryPicture(cut, at);
    }
    final Point end = place.on(new Point(read.x + read.width, read.y + read.height));
    final BufferedImage scaled =
        new BufferedImage(
            Math.max(1, end.x - at.x), Math.max(1, end.y - at.y), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D s = scaled.createGraphics();
    s.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    s.drawImage(cut, 0, 0, scaled.getWidth(), scaled.getHeight(), null);
    s.dispose();
    return new MapFiles.TerritoryPicture(scaled, at);
  }

  /**
   * The territories' outlines on the other map as one shape, non-zero, as adding Areas one by one
   * takes long for many outlines.
   */
  Path2D area(final Collection<String> territories) {
    final Path2D area = new Path2D.Float(Path2D.WIND_NON_ZERO);
    territories.forEach(
        t -> files.polygons().getOrDefault(t, List.of()).forEach(p -> area.append(p, false)));
    return area;
  }

  /** Each outline of the territories as a ring of points on this sheet, without its last. */
  List<List<Point>> outlinesOn(final Collection<String> territories, final Place place) {
    final List<List<Point>> rings = new ArrayList<>();
    for (final String territory : territories) {
      for (final Polygon outline : files.polygons().getOrDefault(territory, List.of())) {
        final List<Point> ring = new ArrayList<>();
        for (int i = 0; i < outline.npoints; i++) {
          final Point p = place.on(new Point(outline.xpoints[i], outline.ypoints[i]));
          if (ring.isEmpty() || !ring.getLast().equals(p)) {
            ring.add(p);
          }
        }
        if (ring.size() > 1 && ring.getFirst().equals(ring.getLast())) {
          ring.removeLast();
        }
        if (ring.size() >= 3) {
          rings.add(List.copyOf(ring));
        }
      }
    }
    return rings;
  }

  /** Where the territory's name goes on this sheet: its center, else its bounds' middle. */
  Point centerOn(final String territory, final Place place) {
    final Point center =
        Optional.ofNullable(files.centers().get(territory))
            .orElseGet(
                () -> {
                  final Rectangle box = bounds(List.of(territory));
                  return new Point((int) box.getCenterX(), (int) box.getCenterY());
                });
    return place.on(center);
  }


  /**
   * The territories' names where they go on this sheet, land or sea, as Draw keeps them for Make
   * territories ({@link MapFiles#nameHints}): on one line, cut before what a territory's name may
   * not have.
   */
  List<MapFiles.NameHint> nameHintsOn(final Collection<String> territories, final Place place) {
    return territories.stream()
        .filter(t -> !RedrawDialog.plain(t).isEmpty())
        .map(
            t ->
                new MapFiles.NameHint(
                    RedrawDialog.plain(t),
                    centerOn(t, place),
                    isSea(t) ? MapPicture.Surface.SEA : MapPicture.Surface.LAND))
        .toList();
  }

  /** "12 territories, 3 sea zones", for the dialog. */
  String countLine() {
    final long sea = files.polygons().keySet().stream().filter(this::isSea).count();
    return (files.polygons().size() - sea)
        + " territories, "
        + sea
        + " sea zones · "
        + files.size().width
        + " × "
        + files.size().height
        + " px";
  }
}
