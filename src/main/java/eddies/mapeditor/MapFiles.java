package eddies.mapeditor;

import games.strategy.triplea.Constants;
import games.strategy.triplea.image.MapImage;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.ui.mapdata.PlayerColors;
import games.strategy.triplea.ui.screen.TileManager;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.image.AffineTransformOp;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.IndexColorModel;
import java.awt.image.Raster;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.IntConsumer;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.io.FileUtils;
import org.triplea.map.data.elements.AttachmentList.Attachment;
import org.triplea.map.data.elements.Game;
import org.triplea.util.PointFileReaderWriter;
import org.triplea.util.Tuple;
import eddies.mapeditor.MapPicture.DetectedMap;
import eddies.mapeditor.MapPicture.DetectedTerritory;

/**
 * The files of a map beside its game XML that the map maker shows: the territories' outlines and
 * centers, map.properties with the nations' colors, the picture of the map, in tiles in the folder
 * or, loaded but not saved yet, in memory, and the unit pictures uploaded since it was opened. A
 * map without outlines has no map to show.
 *
 * @param folder the map's folder with polygons.txt, empty for a map not saved yet or a game XML
 *     without one
 * @param picture the picture loaded in the map maker, empty when the map's tiles show it
 * @param unitPictures the pictures uploaded for unit types, by unit type, written for every nation
 *     on the next save
 * @param nationUnitPictures the pictures imported for one nation's units, before {@code
 *     unitPictures} for that nation
 * @param relief a relief picture loaded since the last save, cut into reliefTiles on the next
 * @param places where the game draws units, names, values and markers, read from the folder when
 *     the map opened and changed since; {@link Places}
 * @param land the Draw tool's land and sea, a bit per pixel (land set), saved as {@value
 *     #LAND_FILE}, which the game does not read; empty until read or first painted
 * @param terrain the Draw tool's terrain, a byte per pixel: 0 none, else the number of its texture
 *     in {@link #terrainNames}; saved as {@value #TERRAIN_FILE}; empty until read or first painted
 * @param labels the Draw tool's labels and pictures, saved as {@value Labels#FILE}; empty without
 *     that file, or for one that does not read, until the first is added
 * @param nameHints names Draw keeps for the territories to come, by a point inside each and
 *     whether they are land or sea, eg copied from another map or geodata: Make territories names
 *     the area of that kind around a point after it and takes those it used; saved as {@value
 *     #NAMES_FILE}, never drawn into the map
 * @param points Draw's points, whose cells Draw these borders draws, in the map's pixels; saved
 *     as {@value #POINTS_FILE}
 * @param pictureTiles the held picture as this step has it, once lines went into a picture too
 *     big to copy per step ({@link #drawsInPlace}); empty before, and for another picture
 */
@Slf4j
record MapFiles(
    Optional<Path> folder,
    Map<String, List<Polygon>> polygons,
    Map<String, Point> centers,
    Properties properties,
    Optional<BufferedImage> picture,
    Map<String, UnitPicture> unitPictures,
    Map<NationUnit, BufferedImage> nationUnitPictures,
    Optional<BufferedImage> relief,
    Places places,
    Optional<Path> tiles,
    Optional<BufferedImage> land,
    Optional<BufferedImage> terrain,
    Optional<List<Labels.Item>> labels,
    List<NameHint> nameHints,
    List<Point> points,
    Optional<PictureTiles> pictureTiles) {

  MapFiles {
    points = List.copyOf(points);
    // tiles of a picture these files no longer hold, eg before a new one, would keep it in memory
    pictureTiles = pictureTiles.filter(t -> picture.filter(p -> p == t.picture()).isPresent());
  }

  /**
   * The map's files with their tiles in the map's folder; {@code tiles} is a folder holding
   * baseTiles and reliefTiles written by a resize of a picture too big to hold, read in place of
   * the map's own until a save moves them there ({@link #tile}).
   */
  MapFiles(
      final Optional<Path> folder,
      final Map<String, List<Polygon>> polygons,
      final Map<String, Point> centers,
      final Properties properties,
      final Optional<BufferedImage> picture,
      final Map<String, UnitPicture> unitPictures,
      final Map<NationUnit, BufferedImage> nationUnitPictures,
      final Optional<BufferedImage> relief,
      final Places places) {
    this(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        List.of(),
        List.of(),
        Optional.empty());
  }

  // map.properties: the color the game tints a nation's unit pictures in, eg ...color.Germans
  static final String UNIT_TINT = "units.transform.color.";
  // the unit types never tinted, eg ones in the same colors for every nation
  static final String UNTINTED_UNITS = "units.transform.ignore";
  /** The territories whose names the game does not draw, MapData.shouldDrawTerritoryName. */
  static final String HIDDEN_NAMES = MapData.PROPERTY_DONT_DRAW_TERRITORY_NAMES;
  /**
   * The unit types the game draws nowhere on the map and leaves out of its unit statistics,
   * MapData.shouldDrawUnit.
   */
  static final String UNDRAWN_UNITS = "dont_draw_units";
  // the textures the editor bakes into the relief it makes, which the game does not read: a
  // territory's, eg relief.texture.Mordor=Mountains, and where one starts, relief.textureOffset.
  static final String TEXTURE = "relief.texture.";
  static final String TEXTURE_OFFSET = "relief.textureOffset.";
  // the nations that have no capital on purpose, which the game does not read either: the guide
  // then asks for none, eg guide.noCapital=Chinese,Dutch
  static final String NO_CAPITAL = "guide.noCapital";
  // the problems and notes the map maker marked "Fine as it is", which the game does not read
  // either: by the problem's kind and what it is about, eg guide.fine.notConnected.Sahara=true
  static final String FINE = "guide.fine.";
  // the kinds of marks about a territory and about a nation, as MapChecks makes them markable
  private static final List<String> FINE_TERRITORY_KINDS = List.of("notConnected");
  private static final List<String> FINE_NATION_KINDS = List.of("noUnitPictures", "noFlag");
  // a renamed nation's name in the folder, where its flags and unit pictures stay until the next
  // save moves them, eg editor.filesOf.Soviets=Russians; held in memory only, never written
  private static final String FILES_OF = "editor.filesOf.";
  // map.properties' entries of one nation, each with its name at the end (MapData, PlayerColors)
  private static final List<String> NATION_KEYS =
      List.of(
          PlayerColors.PROPERTY_COLOR_PREFIX,
          UNIT_TINT,
          "units.transform.brightness.",
          "units.transform.flip.");
  static final String POLYGONS = "polygons.txt";
  // the Draw tool's land and sea, in a folder of the editor's own that the game does not read
  static final String LAND_FILE = "draw/land.png";
  static final String TERRAIN_FILE = "draw/terrain.png";
  static final String NAMES_FILE = "draw/names.txt";
  static final String POINTS_FILE = "draw/points.txt";
  // the texture of each number in the terrain, eg draw.terrain.1=Forest; the game does not read it
  static final String TERRAIN_NAME = "draw.terrain.";
  static final String CENTERS = "centers.txt";
  static final String PLACEMENTS = "place.txt";
  static final String DECORATIONS = "decorations.txt";
  // the game's default map font and the sizes of its capital flags and victory city marker
  // shortcut: a map with another map font or other flag sizes gets its names and flags slightly
  // off center; read the font from map.properties and the flag size from its flags when that shows
  static final Font NAME_FONT = new Font(MapImage.FONT_FAMILY_DEFAULT, Font.BOLD, 12);
  // TripleA's DEFAULT_UNIT_ICON_SIZE, kept here: 2026-12 moved it from UnitImageFactory to MapData
  static final int UNIT_ICON_SIZE = 48;
  private static final int CAPITAL_FLAG_SIZE = 100;
  private static final int VICTORY_CITY_SIZE = 36;
  private static final int MAX_PLACES = 30;
  // pixels kept free around each laid out unit place, so neighbours stand 4 px apart
  private static final int UNIT_GUTTER = 2;
  // below so many places a territory also gets some that stick out over its border
  private static final int FEW_PLACES = 3;
  // a center to move is tried about so many steps to each side, as each try is a layout
  private static final int CENTER_TRIES = 3;
  // off the grid only for territories with at most so many positions to try, so a layout of every
  // territory stays quick: a sea of 3000 px has room on the grid
  private static final int MOST_OFF_GRID = 4000;
  // pixels around the territories redrawn where borders were drawn, for the lines around them
  private static final int REDRAW_MARGIN = 10;
  // the part of the picture first searched for an island clicked, grown while it is cut
  private static final int ISLAND_BOX = 256;
  // found effects side by side, about as wide as the game's effect pictures
  private static final int EFFECT_SPACING = 32;
  static final String MAP_PROPERTIES = "map.properties";
  static final String WIDTH = "map.width";
  static final String HEIGHT = "map.height";
  // outlines this far apart somewhere differ, less is a line followed a pixel or two off
  private static final int DIFFERS_PIXELS = 2;
  // 50 million pixels, 200 MB: a picture this big is held whole whatever memory Java says it has
  static final long HELD_PICTURE_FLOOR = 50_000_000L;
  // a held picture's uses take up to four copies of it at once, eg a resize: picture, relief and
  // both resized
  private static final long HELD_BYTES_PER_PIXEL = 16;
  // a held picture of more pixels is drawn into itself, undo keeping the tiles a line changes
  // ({@link #drawsInPlace}); not final, as tests lower it rather than make such a picture
  private static long undoPictureLimit = HELD_PICTURE_FLOOR;
  // looking for territories (MapPicture.detect, withBordersFrom): its rasters, measured about 34
  // bytes a pixel of the area searched on a 16000 x 8000 sheet
  private static final long FIND_BYTES_PER_PIXEL = 36;
  // a sheet to draw on: its picture, 4 bytes a pixel, and Make territories over all of it
  private static final long SHEET_BYTES_PER_PIXEL = 4 + FIND_BYTES_PER_PIXEL;
  // territories brought in drawn with their borders (DrawEditor.drawAsTerritories): the search in
  // a copy of the picture, 4 bytes a pixel, their numbers, the areas' and the lines, 2 each, and 2
  // to spare; measured under 36 in all on 6500 x 4000
  private static final long TERRITORIES_BYTES_PER_PIXEL = FIND_BYTES_PER_PIXEL + 12;
  // beside a big picture's own bytes: the canvas's smaller copy and squares, tiles being read
  private static final long BESIDE_PICTURE_BYTES = 256_000_000L;
  // a resized map's sides at least: below it territories fall together
  static final int MIN_RESIZED_SIDE = 200;
  // a picture counts as drawn in flat colors when this share of its pixels equals its neighbour
  private static final double FLAT_SHARE = 0.75;
  // a flat picture of more colors than this is made bigger pixel by pixel, not in its own colors
  static final int MOST_OWN_COLORS = 4096;

  /** The files of the map that the game XML belongs to, found in the folders above it. */
  static MapFiles of(final Path gameXml) {
    return folderOf(gameXml).map(MapFiles::read).orElseGet(MapFiles::none);
  }

  /** The folder of the files beside the game, by its polygons.txt, else its map.properties. */
  static Optional<Path> folderOf(final Path gameXml) {
    // a map without territories yet, eg Draw a map's blank sheet, has no polygons.txt
    return FileUtils.findFileInParentFolders(gameXml, POLYGONS)
        .or(
            () ->
                Optional.ofNullable(gameXml.toAbsolutePath().getParent())
                    .map(games -> MapFolder.rootOf(games).resolve(MAP_PROPERTIES))
                    .filter(Files::isRegularFile))
        .map(Path::getParent);
  }

  /** No files: a map without outlines, colors or picture. */
  static MapFiles none() {
    return new MapFiles(
        Optional.empty(),
        Map.of(),
        Map.of(),
        new Properties(),
        Optional.empty(),
        Map.of(),
        Map.of(),
        Optional.empty(),
        Places.none(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        List.of(),
        List.of(),
        Optional.empty());
  }

  private static MapFiles read(final Path folder) {
    try {
      final Path centers = folder.resolve(CENTERS);
      final Properties properties = readProperties(folder.resolve(MAP_PROPERTIES));
      return new MapFiles(
          Optional.of(folder),
          Files.exists(folder.resolve(POLYGONS))
              ? PointFileReaderWriter.readOneToManyPolygons(folder.resolve(POLYGONS))
              : Map.of(),
          Files.exists(centers) ? PointFileReaderWriter.readOneToOne(centers) : Map.of(),
          properties,
          Optional.empty(),
          Map.of(),
          Map.of(),
          Optional.empty(),
          Places.read(folder),
          Optional.empty(),
          readLand(folder),
          readTerrain(folder, properties),
          Labels.read(folder),
          readNameHints(folder),
          readPoints(folder),
          Optional.empty());
    } catch (final IOException e) {
      log.warn("Could not read the outlines of the map in {}", folder, e);
      return none();
    }
  }

  /**
   * A name Draw keeps for a territory to come: Make territories names the smallest area of the
   * surface around the point after it.
   */
  record NameHint(String name, Point at, MapPicture.Surface surface) {
    NameHint {
      at = new Point(at);
    }

    @Override
    public Point at() {
      return new Point(at);
    }

    /** Its line in {@value #NAMES_FILE}: surface, x, y, then the name, which may hold ";". */
    String line() {
      return surface + ";" + at.x + ";" + at.y + ";" + name;
    }

    static NameHint of(final String line) {
      final String[] parts = line.split(";", 4);
      return new NameHint(
          parts[3],
          new Point(Integer.parseInt(parts[1].strip()), Integer.parseInt(parts[2].strip())),
          MapPicture.Surface.valueOf(parts[0].strip()));
    }
  }

  /**
   * Draw's names for the territories to come as saved, a line each ({@link NameHint#line}); none
   * without the file or for one that does not read, which the next save then writes anew.
   */
  private static List<NameHint> readNameHints(final Path folder) {
    final Path file = folder.resolve(NAMES_FILE);
    if (!Files.isRegularFile(file)) {
      return List.of();
    }
    try {
      return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
          .filter(line -> !line.isBlank())
          .map(NameHint::of)
          .toList();
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not read {}", file, e);
      return List.of();
    }
  }

  /** Draw's points, handed out as copies, as a point can be changed. */
  @Override
  public List<Point> points() {
    return points.stream().map(Point::new).toList();
  }

  /**
   * Draw's points as saved, "x;y" a line each; none without the file or for one that does not
   * read, which the next save then writes anew.
   */
  private static List<Point> readPoints(final Path folder) {
    final Path file = folder.resolve(POINTS_FILE);
    if (!Files.isRegularFile(file)) {
      return List.of();
    }
    try {
      return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
          .filter(line -> !line.isBlank())
          .map(line -> line.split(";"))
          .map(xy -> new Point(Integer.parseInt(xy[0].strip()), Integer.parseInt(xy[1].strip())))
          .toList();
    } catch (final IOException | RuntimeException e) {
      log.warn("Could not read {}", file, e);
      return List.of();
    }
  }

  /** Draw's points as {@value #POINTS_FILE} has them. */
  String pointsText() {
    return points.stream().map(p -> p.x + ";" + p.y + "\n").collect(Collectors.joining());
  }

  /** The Draw tool's land as saved; empty without the file, or for one that does not read. */
  private static Optional<BufferedImage> readLand(final Path folder) {
    final Path file = folder.resolve(LAND_FILE);
    if (!Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      // a land that does not read is made from the picture again at the first stroke
      return Optional.ofNullable(ImageIO.read(file.toFile())).map(MapFiles::asLand);
    } catch (final IOException e) {
      log.warn("Could not read {}", file, e);
      return Optional.empty();
    }
  }

  /** A bit per pixel, land set, as the Draw tool holds it, eg from a land.png saved elsewhere. */
  private static BufferedImage asLand(final BufferedImage read) {
    if (read.getType() == BufferedImage.TYPE_BYTE_BINARY) {
      return read;
    }
    final BufferedImage land =
        new BufferedImage(read.getWidth(), read.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
    final Graphics2D g = land.createGraphics();
    g.drawImage(read, 0, 0, null);
    g.dispose();
    return land;
  }

  /** The Draw tool's terrain as saved; empty without the file, or for one that does not read. */
  private static Optional<BufferedImage> readTerrain(
      final Path folder, final Properties properties) {
    final Path file = folder.resolve(TERRAIN_FILE);
    if (!Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      final Optional<BufferedImage> read = Optional.ofNullable(ImageIO.read(file.toFile()));
      final String width = properties.getProperty(WIDTH, "").strip();
      final String height = properties.getProperty(HEIGHT, "").strip();
      if (read.isEmpty()
          || !width.isEmpty() && !width.equals(String.valueOf(read.get().getWidth()))
          || !height.isEmpty() && !height.equals(String.valueOf(read.get().getHeight()))) {
        // not read, so Draw paints no terrain that would replace it (MapProject#whyNoTerrain)
        log.warn("{} does not read, or is not of the map's size", file);
        return Optional.empty();
      }
      // the numbers as written in the first band, whatever kind of picture the file reads as
      final int w = read.get().getWidth();
      final int h = read.get().getHeight();
      final BufferedImage terrain = newTerrain(w, h);
      final int[] numbers = read.get().getRaster().getSamples(0, 0, w, h, 0, (int[]) null);
      terrain.getRaster().setSamples(0, 0, w, h, 0, numbers);
      return Optional.of(terrain);
    } catch (final IOException e) {
      log.warn("Could not read {}", file, e);
      return Optional.empty();
    }
  }

  /**
   * An empty terrain: its palette's entry n is the gray (n, n, n), so a fill in that color writes
   * n, and the file is written as 8-bit gray.
   */
  static BufferedImage newTerrain(final int width, final int height) {
    final byte[] gray = new byte[256];
    for (int i = 0; i < gray.length; i++) {
      gray[i] = (byte) i;
    }
    return new BufferedImage(
        width,
        height,
        BufferedImage.TYPE_BYTE_INDEXED,
        new IndexColorModel(8, gray.length, gray, gray, gray));
  }

  /** The size the map.properties in the folder gives its map; empty when it gives none. */
  static Optional<Dimension> sizeIn(final Path folder) {
    try {
      final Properties properties = readProperties(folder.resolve(MAP_PROPERTIES));
      return Optional.of(
          new Dimension(
              Integer.parseInt(properties.getProperty(WIDTH, "").strip()),
              Integer.parseInt(properties.getProperty(HEIGHT, "").strip())))
          .filter(d -> d.width > 0 && d.height > 0);
      // also a number or an escape in the file that does not read
    } catch (final IOException | IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  private static Properties readProperties(final Path file) throws IOException {
    final Properties properties = new Properties();
    if (Files.exists(file)) {
      try (InputStream in = Files.newInputStream(file)) {
        properties.load(in);
      }
    }
    return properties;
  }

  /**
   * The files with the territory's outlines, center and places under its new name, in their place.
   */
  MapFiles withRenamed(final String old, final String renamed) {
    return new MapFiles(
        folder,
        renamedKey(polygons, old, renamed),
        renamedKey(centers, old, renamed),
        propertiesMoved(old, Optional.of(renamed)),
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places.renamed(old, renamed),
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The files with these outlines for the territory, a new one last; its center stays if still
   * inside, and its places are found again in them.
   */
  MapFiles withOutlines(final String territory, final List<Polygon> outlines) {
    final Map<String, List<Polygon>> outlined = new LinkedHashMap<>(polygons);
    outlined.put(territory, List.copyOf(outlines));
    final Map<String, Point> middles = new LinkedHashMap<>(centers);
    movedCenter(territory, outlines).ifPresent(p -> middles.put(territory, p));
    return new MapFiles(
        folder,
        outlined,
        middles,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places.without(List.of(territory)),
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The territory's center in the new outlines, when it must move: the center moves only when they
   * leave it outside.
   */
  private Optional<Point> movedCenter(final String territory, final List<Polygon> outlines) {
    final Point center = centers.get(territory);
    return center == null || outlines.stream().noneMatch(o -> o.contains(center))
        ? outlines.stream().findFirst().flatMap(MapFiles::pointInside)
        : Optional.empty();
  }

  /** The files without the territory's outlines, center and places. */
  MapFiles withoutTerritory(final String territory) {
    final Map<String, List<Polygon>> outlined = new LinkedHashMap<>(polygons);
    outlined.remove(territory);
    final Map<String, Point> middles = new LinkedHashMap<>(centers);
    middles.remove(territory);
    return new MapFiles(
        folder,
        outlined,
        middles,
        propertiesMoved(territory, Optional.empty()),
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places.without(List.of(territory)),
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The properties with what names the territory under the new name, or without it: its texture
   * and its entry in the list of territories whose names the game does not draw.
   */
  private Properties propertiesMoved(final String territory, final Optional<String> renamed) {
    final Properties moved = copyOfProperties();
    final Object texture = moved.remove(TEXTURE + territory);
    if (texture != null) {
      renamed.ifPresent(r -> moved.put(TEXTURE + r, texture));
    }
    renameInList(moved, HIDDEN_NAMES, territory, renamed.stream().toList());
    moveFine(moved, FINE_TERRITORY_KINDS, territory, renamed.stream().toList());
    return moved;
  }

  /**
   * The marks "Fine as it is" of these kinds about this territory or nation under these names
   * instead: the whole key is asked, as a nation and a territory may have one name, and a name
   * may end with another, eg N.Africa.
   */
  private static void moveFine(
      final Properties properties,
      final List<String> kinds,
      final String about,
      final List<String> put) {
    for (final String kind : kinds) {
      final Object mark = properties.remove(FINE + kind + "." + about);
      if (mark != null) {
        put.forEach(name -> properties.put(FINE + kind + "." + name, mark));
      }
    }
  }

  /**
   * Whether these are the other files but for the marks "Fine as it is": what Check found for
   * the others then holds for these.
   */
  boolean differsInFineOnly(final MapFiles other) {
    return withoutFine().equals(other.withoutFine());
  }

  /** Whether these are the other files but for Draw's points. */
  boolean differsInPointsOnly(final MapFiles other) {
    return withPoints(List.of()).equals(other.withPoints(List.of()));
  }

  private MapFiles withoutFine() {
    final Properties plain = copyOfProperties();
    plain.keySet().removeIf(key -> String.valueOf(key).startsWith(FINE));
    return new MapFiles(
        folder,
        polygons,
        centers,
        plain,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** Whether the map maker marked the problem "Fine as it is": it then counts nowhere. */
  boolean isFine(final MapChecks.Problem problem) {
    return problem.key() != null && properties.containsKey(FINE + problem.key());
  }

  /** The list of names between commas with these in the name's place; an emptied list goes. */
  private static void renameInList(
      final Properties properties, final String key, final String name, final List<String> put) {
    final String listed = properties.getProperty(key);
    // the game reads the names between the commas as they are
    if (listed != null && List.of(listed.split(",")).contains(name)) {
      final String rest =
          Stream.of(listed.split(","))
              .flatMap(n -> n.equals(name) ? put.stream() : Stream.of(n))
              .distinct()
              .collect(Collectors.joining(","));
      if (rest.isEmpty()) {
        properties.remove(key);
      } else {
        properties.setProperty(key, rest);
      }
    }
  }

  /**
   * The files with the nation's settings under its new name: its color, its units' tint,
   * brightness and flip, its "has no capital", and the unit pictures imported for it. Its flags
   * and unit pictures in the folder keep the old name until the next save: {@link
   * #nationFilesName}.
   */
  MapFiles withRenamedNation(final String old, final String renamed) {
    return withNationAs(old, renamed, List.of(renamed));
  }

  /**
   * As {@link #withRenamedNation}, but the old name keeps its settings too: another game of the
   * map still has a nation of that name.
   */
  MapFiles withRenamedNationKeeping(final String old, final String renamed) {
    return withNationAs(old, renamed, List.of(old, renamed));
  }

  private MapFiles withNationAs(final String old, final String renamed, final List<String> put) {
    final Properties moved = copyOfProperties();
    for (final String key : NATION_KEYS) {
      final String value = properties.getProperty(key + old);
      if (value != null) {
        moved.remove(key + old);
        put.forEach(name -> moved.setProperty(key + name, value));
      }
    }
    renameInList(moved, NO_CAPITAL, old, put);
    moveFine(moved, FINE_NATION_KINDS, old, put);
    final String inFolder = nationFilesName(old);
    moved.remove(FILES_OF + old);
    if (!inFolder.equals(renamed)) {
      moved.setProperty(FILES_OF + renamed, inFolder);
    }
    final Map<NationUnit, BufferedImage> pictures = new LinkedHashMap<>();
    nationUnitPictures.forEach(
        (key, image) ->
            pictures.put(
                key.nation().equals(old) ? new NationUnit(renamed, key.unit()) : key, image));
    return new MapFiles(
        folder, polygons, centers, moved, picture, unitPictures, pictures, relief, places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The name the nation's flags and unit pictures have in the map's folder: its own, or for one
   * renamed since the last save the name it had then.
   */
  String nationFilesName(final String nation) {
    return properties.getProperty(FILES_OF + nation, nation);
  }

  /** The nations renamed since the last save, each with its {@link #nationFilesName}. */
  Map<String, String> renamedNations() {
    final Map<String, String> renamed = new TreeMap<>();
    for (final String key : properties.stringPropertyNames()) {
      if (key.startsWith(FILES_OF)) {
        renamed.put(key.substring(FILES_OF.length()), properties.getProperty(key));
      }
    }
    return renamed;
  }

  /**
   * The files after a save moved nations' files in the folder: each of these nations with the
   * name its files have now, eg in an undo step from before a rename the name it was saved under.
   *
   * @param moved the new name by the name in the folder before the save
   */
  MapFiles withNationFilesMoved(final Map<String, String> moved, final List<String> nations) {
    final Properties named = copyOfProperties();
    for (final String nation : nations) {
      final String before = nationFilesName(nation);
      final String now = moved.getOrDefault(before, before);
      if (now.equals(nation)) {
        named.remove(FILES_OF + nation);
      } else {
        named.setProperty(FILES_OF + nation, now);
      }
    }
    return named.equals(properties)
        ? this
        : new MapFiles(
            folder,
            polygons,
            centers,
            named,
            picture,
            unitPictures,
            nationUnitPictures,
            relief,
            places,
            tiles,
            land,
            terrain,
            labels,
            nameHints,
            points,
            pictureTiles);
  }

  /** The nations that have no capital on purpose, so the guide asks for none. */
  Set<String> nationsWithoutCapital() {
    return Stream.of(properties.getProperty(NO_CAPITAL, "").split(","))
        .filter(name -> !name.isEmpty())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** The files with the nation having no capital on purpose. */
  MapFiles withNoCapital(final String nation) {
    final Set<String> without = nationsWithoutCapital();
    return without.add(nation) ? withProperty(NO_CAPITAL, String.join(",", without)) : this;
  }

  /** The files with the nation wanting a capital again, as every nation does at first. */
  MapFiles withCapitalWanted(final String nation) {
    final Set<String> without = nationsWithoutCapital();
    return without.remove(nation) ? withProperty(NO_CAPITAL, String.join(",", without)) : this;
  }

  private static <T> Map<String, T> renamedKey(
      final Map<String, T> values, final String old, final String renamed) {
    final Map<String, T> result = new LinkedHashMap<>();
    values.forEach((name, value) -> result.put(old.equals(name) ? renamed : name, value));
    return result;
  }

  /** The files with this picture, the map of its size; the outlines and centers stay. */
  MapFiles withPicture(final BufferedImage image) {
    final Properties sized = copyOfProperties();
    sized.setProperty(WIDTH, String.valueOf(image.getWidth()));
    sized.setProperty(HEIGHT, String.valueOf(image.getHeight()));
    return new MapFiles(
        folder,
        polygons,
        centers,
        sized,
        Optional.of(image),
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files with the picture and the outlines and centers found in it, the map of its size. */
  MapFiles withPicture(final BufferedImage image, final DetectedMap detected) {
    final Map<String, List<Polygon>> outlines = new LinkedHashMap<>();
    final Map<String, Point> middles = new LinkedHashMap<>();
    for (final DetectedTerritory territory : detected.territories()) {
      outlines.put(territory.name(), territory.outlines());
      middles.put(territory.name(), territory.center());
    }
    final MapFiles pictured = withPicture(image);
    // the picture's territories are new: points in the files belong to the names found
    return new MapFiles(
        folder,
        outlines,
        middles,
        pictured.properties,
        pictured.picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The files with the picture, each territory's borders redrawn from it: each of its outlines
   * becomes the outline of the area in the picture that covers most of it and no territory before
   * took, so names, owners, units and neighbours stay. An outline keeps its border where no such
   * area is found, eg after the border between two territories was rubbed out: then the area is
   * told as merged when it holds all of the territory's outlines and the one that took it has
   * exactly it, or none took it and it holds all outlines of two or more. A territory whose
   * border changed noticeably gets its places found again, the others keep theirs.
   */
  Redrawn withBordersFrom(final BufferedImage image, final DetectedMap detected) {
    return withBordersFrom(image, detected, polygons.keySet(), Map.of());
  }

  /**
   * As {@link #withBordersFrom(BufferedImage, DetectedMap)}, only where borders were drawn: the
   * territories with an outline reaching into the region, from the areas found in the part of the
   * picture they cover; the others keep their outlines and places, and no area beyond the region
   * is new. Refused, an IllegalStateException saying why, when Java's memory has no room to look
   * in a part, which grows while an area ends on its edge, eg a blank sheet's sea.
   */
  Redrawn withBordersFrom(final BufferedImage image, final Rectangle region) {
    return withBordersFrom(image, region, MapFiles::freeMemory);
  }

  /**
   * As {@link #withBordersFrom(BufferedImage, Rectangle)}, asking freeBytes before each part.
   *
   * @param freeBytes the bytes Java may still take, eg {@link #freeMemory}
   */
  Redrawn withBordersFrom(
      final BufferedImage image, final Rectangle region, final LongSupplier freeBytes) {
    return withBordersFrom(image, region, List.of(), freeBytes);
  }

  /**
   * As {@link #withBordersFrom(BufferedImage, Rectangle, LongSupplier)}, an area that reaches
   * under what was drawn kept from a quarter of the least area, the biggest in a pocket the
   * drawn lines close all around from 30 px ({@link MapPicture#detect(BufferedImage, Rectangle,
   * Collection, Collection)}), so a small territory the map maker closed with lines is new, not
   * a hole.
   *
   * @param drawn what each line drawn by hand covers, {@link MapProject#drawnLines}
   */
  Redrawn withBordersFrom(
      final BufferedImage image,
      final Rectangle region,
      final Collection<? extends Shape> drawn,
      final LongSupplier freeBytes) {
    final Set<String> near = new HashSet<>();
    final Rectangle box = new Rectangle(region);
    polygons.forEach(
        (territory, outlines) -> {
          if (outlines.stream().anyMatch(o -> o.intersects(region))) {
            near.add(territory);
            outlines.forEach(o -> box.add(o.getBounds()));
          }
        });
    // the border lines around them too
    box.grow(REDRAW_MARGIN, REDRAW_MARGIN);
    final Rectangle whole = new Rectangle(image.getWidth(), image.getHeight());
    Rectangle within = box.intersection(whole);
    final List<Point> known = known();
    while (true) {
      final Rectangle part = within;
      final Optional<String> noRoom =
          refusedAfterCollecting(free -> whyNoRoomToFind(part, free), freeBytes);
      if (noRoom.isPresent()) {
        throw new IllegalStateException(noRoom.get());
      }
      final DetectedMap found = MapPicture.detect(image, within, known, drawn);
      // an area beyond the region is the territory's it lies in, so a new one gets it as neighbour
      final Map<DetectedTerritory, String> others = new HashMap<>();
      final List<DetectedTerritory> areas = new ArrayList<>();
      boolean cut = false;
      for (final DetectedTerritory area : found.territories()) {
        final Optional<String> holder = territoryAt(area.center());
        if (area.outlines().stream().anyMatch(o -> o.intersects(region))
            || holder.filter(near::contains).isPresent()) {
          areas.add(area);
          cut |= endsOnEdge(area, within, whole);
        } else if (holder.isPresent()) {
          areas.add(area);
          others.put(area, holder.get());
        }
      }
      // an area taken or new must be whole, eg one left out before that reaches beyond the box
      if (!cut || within.equals(whole)) {
        return withBordersFrom(
            image, new DetectedMap(found.size(), areas, found.connections()), near, others);
      }
      within = new Rectangle(within);
      within.grow(within.width, within.height);
      within = within.intersection(whole);
    }
  }

  /**
   * The points whose areas a search keeps however small: the territories' centers, Draw's land
   * names and its names in a lake ({@link #isLake}), so an island or a lake named there is a
   * territory or a sea zone, while those without a name stay part of what lies around them. A
   * sea's name is none: several in one sea would part it.
   */
  List<Point> known() {
    return Stream.concat(
            centers.values().stream(),
            nameHints.stream()
                .filter(h -> h.surface() == MapPicture.Surface.LAND || isLake(h.at()))
                .map(NameHint::at))
        .toList();
  }

  /**
   * Whether the point lies in water of {@link #land} smaller than the least area of a territory,
   * which a search finds only with a known point in it.
   */
  boolean isLake(final Point at) {
    if (land.isEmpty()) {
      return false;
    }
    final Raster mask = land.get().getRaster();
    final int least = MapPicture.minArea(land.get());
    final Set<Point> seen = new HashSet<>();
    final List<Point> open = new ArrayList<>(List.of(at));
    while (!open.isEmpty() && seen.size() < least) {
      final Point p = open.removeLast();
      if (mask.getBounds().contains(p) && mask.getSample(p.x, p.y, 0) == 0 && seen.add(p)) {
        open.addAll(
            List.of(
                new Point(p.x - 1, p.y),
                new Point(p.x + 1, p.y),
                new Point(p.x, p.y - 1),
                new Point(p.x, p.y + 1)));
      }
    }
    return !seen.isEmpty() && seen.size() < least;
  }

  /** Whether the area found within the box ends on its edge inside the picture: it was cut. */
  private static boolean endsOnEdge(
      final DetectedTerritory area, final Rectangle box, final Rectangle whole) {
    return area.outlines().stream()
        .map(Polygon::getBounds)
        .anyMatch(
            b ->
                (b.x <= box.x && box.x > whole.x)
                    || (b.y <= box.y && box.y > whole.y)
                    || (b.x + b.width >= box.x + box.width - 1
                        && box.x + box.width < whole.x + whole.width)
                    || (b.y + b.height >= box.y + box.height - 1
                        && box.y + box.height < whole.y + whole.height));
  }

  private Optional<String> territoryAt(final Point point) {
    return territoryAt(point.x, point.y);
  }

  /**
   * The outline of the land area the picture shows at the point in the sea zone, when it is an
   * island of it: inside its outlines, under half its size, on no territory's outline, eg an islet
   * the search left in the sea zone; else empty, eg on water, a sea the search does not take for
   * water or land reaching in through a gap in the coast.
   */
  Optional<Polygon> islandAt(final BufferedImage image, final Point point, final String sea) {
    final Rectangle seaBounds = boundsOf(polygons.getOrDefault(sea, List.of()));
    seaBounds.grow(REDRAW_MARGIN, REDRAW_MARGIN);
    final Rectangle whole = new Rectangle(image.getWidth(), image.getHeight());
    Rectangle within =
        new Rectangle(point.x - ISLAND_BOX / 2, point.y - ISLAND_BOX / 2, ISLAND_BOX, ISLAND_BOX)
            .intersection(whole);
    while (true) {
      final Optional<DetectedTerritory> land =
          MapPicture.detect(image, within, List.of(point)).territories().stream()
              .filter(t -> !t.water() && t.outlines().stream().anyMatch(o -> o.contains(point)))
              .findFirst();
      final Optional<Polygon> area =
          land.flatMap(t -> t.outlines().stream().filter(o -> o.contains(point)).findFirst());
      // land beyond the sea zone is no island of it however far it reaches, so the search stops
      if (area.isEmpty()
          || !seaBounds.contains(area.get().getBounds())
          || !endsOnEdge(land.get(), within, whole)
          || within.equals(whole)) {
        return area.filter(island -> isIslandOf(sea, island));
      }
      within = new Rectangle(within);
      within.grow(within.width, within.height);
      within = within.intersection(whole);
    }
  }

  private boolean isIslandOf(final String sea, final Polygon island) {
    final Rectangle bounds = island.getBounds();
    final Area outside = new Area(island);
    outside.subtract(areaOf(polygons.getOrDefault(sea, List.of())));
    return !isThick(outside, 1)
        && (long) bounds.width * bounds.height * 2 < area(sea)
        && polygons.entrySet().stream()
            .flatMap(e -> e.getValue().stream().map(o -> Map.entry(e.getKey(), o)))
            .filter(e -> e.getValue().getBounds().intersects(bounds))
            .noneMatch(
                e ->
                    !reallyDiffers(List.of(e.getValue()), List.of(island))
                        || (!e.getKey().equals(sea) && overlaps(e.getValue(), island)));
  }

  /** Whether the two overlap by more than the line between them. */
  private static boolean overlaps(final Polygon one, final Polygon other) {
    final Area both = new Area(one);
    both.intersect(new Area(other));
    return isThick(both, 1);
  }

  /**
   * The whole border between two territories: the pixels of the map between their outlines.
   *
   * @param box the part of the map the pixels are of
   * @param between row by row, which of the box's pixels lie between the two
   */
  record SharedBorder(String first, String second, Rectangle box, boolean[] between) {}

  /**
   * The two territories that meet at the point, if just two do there, eg under the mouse on their
   * border line; told by the outlines within a line's width around it.
   */
  Optional<List<String>> territoriesMeetingAt(final Point at, final int lineWidth) {
    final int reach = borderReach(lineWidth);
    final Set<String> around = new TreeSet<>();
    for (int dx = -1; dx <= 1; dx++) {
      for (int dy = -1; dy <= 1; dy++) {
        territoryAt(at.x + dx * reach, at.y + dy * reach).ifPresent(around::add);
      }
    }
    return around.size() == 2 ? Optional.of(List.copyOf(around)) : Optional.empty();
  }

  /** How far from a territory's outline its border line's pixels may lie. */
  private static int borderReach(final int lineWidth) {
    // outlines made here meet in the line's middle; those of other tools end at its edges
    return Math.max(3, lineWidth + 2);
  }

  /**
   * The border between the two territories that meet at the point ({@link #territoriesMeetingAt}):
   * every pixel within a line's width of both, where each pixel is its smallest outline's as for
   * {@link #territoryAt}, but none that close to a third territory, whose own border runs there.
   * Empty where not just two meet.
   */
  Optional<SharedBorder> sharedBorderAt(final Point at, final int lineWidth) {
    return territoriesMeetingAt(at, lineWidth)
        .flatMap(two -> sharedBorder(two.getFirst(), two.getLast(), lineWidth));
  }

  private Optional<SharedBorder> sharedBorder(
      final String first, final String second, final int lineWidth) {
    final int reach = borderReach(lineWidth);
    final Rectangle firstBox = boundsOf(polygons.getOrDefault(first, List.of()));
    final Rectangle secondBox = boundsOf(polygons.getOrDefault(second, List.of()));
    firstBox.grow(reach + 3, reach + 3);
    secondBox.grow(reach + 3, reach + 3);
    final Rectangle box = firstBox.intersection(secondBox);
    if (box.isEmpty()) {
      return Optional.empty();
    }
    final int[] owner = numbersIn(box, 0);
    final List<String> names = List.copyOf(polygons.keySet());
    final int one = names.indexOf(first) + 1;
    final int two = names.indexOf(second) + 1;
    final boolean[][] of = new boolean[4][owner.length];
    for (int p = 0; p < owner.length; p++) {
      of[owner[p] == 0 ? 0 : owner[p] == one ? 1 : owner[p] == two ? 2 : 3][p] = true;
    }
    final boolean[] nearFirst = MapPicture.dilated(of[1], box.width, reach);
    final boolean[] nearSecond = MapPicture.dilated(of[2], box.width, reach);
    // a third territory's border line reaches half its width from the territory
    final int half = (lineWidth + 1) / 2 + 1;
    final boolean[] nearOthers = MapPicture.dilated(of[3], box.width, half);
    // what is no territory and wider than a line, eg beyond the map's frame, has its line too;
    // the gap a line fills between outlines that end at its edges is not that wide
    final int thin = lineWidth / 2 + 1;
    final boolean[] territory = new boolean[owner.length];
    for (int p = 0; p < owner.length; p++) {
      territory[p] = !of[0][p];
    }
    final boolean[] nearTerritory = MapPicture.dilated(territory, box.width, thin);
    final boolean[] wide = new boolean[owner.length];
    for (int p = 0; p < owner.length; p++) {
      wide[p] = !nearTerritory[p];
    }
    final boolean[] nearOutside = MapPicture.dilated(wide, box.width, thin + half);
    final boolean[] between = new boolean[owner.length];
    boolean any = false;
    for (int p = 0; p < owner.length; p++) {
      between[p] = nearFirst[p] && nearSecond[p] && !nearOthers[p] && !nearOutside[p];
      any |= between[p];
    }
    return any ? Optional.of(new SharedBorder(first, second, box, between)) : Optional.empty();
  }

  /** As {@link #numbersIn(Rectangle, int, Predicate)}, every territory counting. */
  int[] numbersIn(final Rectangle box, final int reach) {
    return numbersIn(box, reach, name -> true);
  }

  /**
   * Whose each pixel of the box is, row by row: the number of the territory there, its place in
   * the outlines' order from 1, 0 for none that counts. The outlines are drawn big to small, so
   * the smallest one has the pixel, as for {@link #territoryAt}. So that territories meet, a
   * pixel of a line of the picture between two of them, each within the reach on opposite sides
   * of it, is the nearer one's, also under a sea zone drawn around both; and a pixel of no line
   * is that of the nearest within the reach, across or down, with no line on the way, as an
   * outline lies a pixel or two from its line. Other ground stays no one's: beyond a coast's
   * line, water between two lands, however narrow. Without a picture every pixel counts as a
   * line's. The same whatever the box.
   */
  int[] numbersIn(final Rectangle box, final int reach, final Predicate<String> counts) {
    return numbersIn(box, reach, counts, Optional.empty());
  }

  /**
   * As {@link #numbersIn(Rectangle, int, Predicate)}, with the lines of this picture in the box,
   * if given: the box of the map's picture while its lines are drawn anew.
   */
  int[] numbersIn(
      final Rectangle box,
      final int reach,
      final Predicate<String> counts,
      final Optional<BufferedImage> pictured) {
    // as far as a pixel of the box looks around, and one more behind what it finds
    final int margin = reach + 1;
    final Rectangle around = new Rectangle(box);
    around.grow(margin, margin);
    final BufferedImage owners =
        new BufferedImage(around.width, around.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = owners.createGraphics();
    g.translate(-around.x, -around.y);
    final List<Tuple<Integer, Polygon>> outlines = new ArrayList<>();
    final BitSet counting = new BitSet();
    int number = 0;
    for (final Map.Entry<String, List<Polygon>> territory : polygons.entrySet()) {
      number++;
      counting.set(number, counts.test(territory.getKey()));
      for (final Polygon outline : territory.getValue()) {
        if (outline.getBounds().intersects(around)) {
          outlines.add(Tuple.of(number, outline));
        }
      }
    }
    outlines.sort(
        Comparator.comparingDouble(
            (Tuple<Integer, Polygon> outline) -> {
              final Rectangle bounds = outline.getSecond().getBounds();
              return -(double) bounds.width * bounds.height;
            }));
    for (final Tuple<Integer, Polygon> outline : outlines) {
      g.setColor(new Color(outline.getFirst()));
      g.fill(outline.getSecond());
    }
    g.dispose();
    final int w = around.width;
    final int[] owner = owners.getRGB(0, 0, w, around.height, null, 0, w);
    final boolean[] line = reach == 0 ? new boolean[owner.length] : linesIn(around);
    if (reach > 0 && pictured.isPresent()) {
      final boolean[] now = MapPicture.linesOf(pictured.get());
      for (int y = 0; y < box.height; y++) {
        System.arraycopy(now, y * box.width, line, (y + margin) * w + margin, box.width);
      }
    }
    // ground of none that counts and no line: a way over it parts nothing
    final boolean[] free = new boolean[owner.length];
    for (int p = 0; p < owner.length; p++) {
      owner[p] &= 0xFFFFFF;
      if (!counting.get(owner[p])) {
        owner[p] = 0;
      }
      free[p] = owner[p] == 0 && !line[p];
    }
    final int[] numbers = new int[box.width * box.height];
    for (int y = 0; y < box.height; y++) {
      for (int x = 0; x < box.width; x++) {
        final int p = (y + margin) * w + x + margin;
        numbers[y * box.width + x] =
            owner[p] != 0
                ? owner[p]
                : line[p] ? between(owner, w, p, reach) : beside(owner, w, p, reach, line, free);
      }
    }
    return numbers;
  }

  // the pixels of the picture's lines in the box, which may reach beyond the map; all without one
  private boolean[] linesIn(final Rectangle box) {
    final boolean[] line = new boolean[box.width * box.height];
    if (picture.isEmpty()) {
      Arrays.fill(line, true);
      return line;
    }
    final Rectangle held = box.intersection(new Rectangle(size()));
    if (held.isEmpty()) {
      return line;
    }
    final boolean[] lines =
        MapPicture.linesOf(picture.get().getSubimage(held.x, held.y, held.width, held.height));
    for (int y = 0; y < held.height; y++) {
      System.arraycopy(
          lines,
          y * held.width,
          line,
          (held.y - box.y + y) * box.width + held.x - box.x,
          held.width);
    }
    return line;
  }

  /**
   * The nearer of two different numbers on opposite sides of the pixel, each within the reach,
   * where they lie nearest together; 0 without two.
   */
  private static int between(final int[] owner, final int width, final int p, final int reach) {
    int nearer = 0;
    int least = Integer.MAX_VALUE;
    // across, down and the two diagonals
    for (final int step : new int[] {1, width, width + 1, width - 1}) {
      final int one = awayIn(owner, p, step, reach);
      final int other = one == 0 ? 0 : awayIn(owner, p, -step, reach);
      if (other != 0
          && owner[p + one * step] != owner[p - other * step]
          && one + other < least) {
        least = one + other;
        nearer = owner[one <= other ? p + one * step : p - other * step];
      }
    }
    return nearer;
  }

  // the nearest number within the reach of the pixel, across or down, with only free pixels on
  // the way, on no line itself and with more of it behind, as an outline may hold its line's
  // pixels and one beyond; 0 for none. Not on a diagonal, which slips through a line one pixel
  // wide.
  private static int beside(
      final int[] owner,
      final int width,
      final int p,
      final int reach,
      final boolean[] line,
      final boolean[] free) {
    int nearest = 0;
    int least = Integer.MAX_VALUE;
    for (final int step : new int[] {1, -1, width, -width}) {
      for (int k = 1; k < least && k <= reach; k++) {
        final int q = p + k * step;
        if (owner[q] != 0 && !line[q] && owner[q + step] == owner[q] && !line[q + step]) {
          least = k;
          nearest = owner[q];
        } else if (!free[q]) {
          break;
        }
      }
    }
    return nearest;
  }

  // how many steps from the pixel the first one with a number lies, 0 for none within the reach;
  // the raster has a margin wider than the reach, so no step leaves it
  private static int awayIn(final int[] owner, final int p, final int step, final int reach) {
    for (int k = 1; k <= reach; k++) {
      if (owner[p + k * step] != 0) {
        return k;
      }
    }
    return 0;
  }

  /**
   * The territory at the point of the map: the one whose outline holds it, any of its outlines,
   * eg each island of a group; of several the smallest outline wins, so an island is hit and not
   * the sea zone drawn around it. Every click, tool tip and paint stroke asks this: an outline's
   * box is asked first (Polygon.contains), which leaves a handful to look at closely even on a
   * map of 700 territories.
   */
  Optional<String> territoryAt(final double x, final double y) {
    String found = null;
    double smallest = Double.MAX_VALUE;
    for (final Map.Entry<String, List<Polygon>> territory : polygons.entrySet()) {
      for (final Polygon outline : territory.getValue()) {
        if (outline.contains(x, y)) {
          final Rectangle box = outline.getBounds();
          final double size = (double) box.width * box.height;
          if (size < smallest) {
            smallest = size;
            found = territory.getKey();
          }
        }
      }
    }
    return Optional.ofNullable(found);
  }

  /**
   * The territory's area to fill: its outlines without the other territories' that lie inside
   * them, eg an island in a sea zone, whose outline has no hole for it; so the island is not
   * covered or tinted by the sea, whichever is drawn first. Asked once per change by who draws.
   */
  Shape filled(final String territory) {
    return filled(polygons, territory);
  }

  /** The territory's area to fill among these outlines, as {@link #filled(String)}. */
  static Shape filled(final Map<String, List<Polygon>> polygons, final String territory) {
    final List<Polygon> own = polygons.getOrDefault(territory, List.of());
    final Path2D shape = new Path2D.Float(Path2D.WIND_EVEN_ODD);
    own.forEach(outline -> shape.append(outline, false));
    final List<Polygon> inside =
        polygons.entrySet().stream()
            .filter(other -> !other.getKey().equals(territory))
            .flatMap(other -> other.getValue().stream())
            .filter(outline -> own.stream().anyMatch(around -> isInside(outline, around)))
            .toList();
    // one inside another of them, eg an island in a lake of an island, is no hole of its own
    inside.stream()
        .filter(outline -> inside.stream().noneMatch(around -> isInside(outline, around)))
        .forEach(outline -> shape.append(outline, false));
    return shape;
  }

  // the boxes first: only a handful of outlines are looked at closely
  private static boolean isInside(final Polygon outline, final Polygon around) {
    final Rectangle box = outline.getBounds();
    final Rectangle aroundBox = around.getBounds();
    return aroundBox.contains(box)
        && (long) box.width * box.height < (long) aroundBox.width * aroundBox.height
        && pointInside(outline).filter(around::contains).isPresent();
  }

  /**
   * Borders redrawn for these territories, the others kept as they are.
   *
   * @param taken areas that are other territories', which none of these may take
   */
  private Redrawn withBordersFrom(
      final BufferedImage image,
      final DetectedMap detected,
      final Set<String> redrawing,
      final Map<DetectedTerritory, String> taken) {
    final Map<String, List<Polygon>> outlines = new LinkedHashMap<>();
    final Map<String, Point> middles = new LinkedHashMap<>(centers);
    final Map<DetectedTerritory, String> takenBy = new HashMap<>(taken);
    final Set<String> kept = new LinkedHashSet<>();
    final Set<String> foundOne = new HashSet<>();
    // per territory, the area holding most of each outline that found no free area
    final Map<String, List<Optional<DetectedTerritory>>> heldBy = new LinkedHashMap<>();
    polygons.forEach(
        (territory, before) -> {
          if (!redrawing.contains(territory)) {
            outlines.put(territory, before);
            return;
          }
          final List<Polygon> after = new ArrayList<>();
          for (final Polygon outline : before) {
            final Optional<DetectedTerritory> area =
                freeArea(
                    territory, outline, takenBy, p -> innermostAt(p, detected.territories()));
            if (area.isPresent()) {
              foundOne.add(territory);
              if (takenBy.put(area.get(), territory) == null) {
                after.addAll(area.get().outlines());
              }
            } else {
              after.add(outline);
              kept.add(territory);
              heldBy
                  .computeIfAbsent(territory, t -> new ArrayList<>())
                  .add(areaHoldingMost(
                          outline, p -> innermostAt(p, detected.territories())));
            }
          }
          outlines.put(territory, after);
          movedCenter(territory, after).ifPresent(p -> middles.put(territory, p));
        });
    final Map<DetectedTerritory, List<String>> merged = new LinkedHashMap<>();
    final Set<DetectedTerritory> held = new HashSet<>();
    heldBy.forEach(
        (territory, areas) -> {
          areas.forEach(area -> area.ifPresent(held::add));
          final Optional<DetectedTerritory> area = areas.getFirst();
          if (!foundOne.contains(territory)
              && area.isPresent()
              && areas.stream().allMatch(area::equals)
              && (!takenBy.containsKey(area.get())
                  || outlines.get(takenBy.get(area.get())).equals(area.get().outlines()))) {
            merged
                .computeIfAbsent(
                    area.get(),
                    a -> new ArrayList<>(Optional.ofNullable(takenBy.get(a)).stream().toList()))
                .add(territory);
          }
        });
    // an area none took, as each holds too little of it, is a merge of two or more
    merged.values().removeIf(members -> members.size() < 2);
    merged.replaceAll((area, members) -> List.copyOf(members));
    final List<DetectedTerritory> added =
        detected.territories().stream()
            .filter(a -> !takenBy.containsKey(a) && !held.contains(a))
            .toList();
    final List<Group> groups = groups(outlines, merged, added);
    // a territory in no change only follows its line a pixel or two off: it keeps its outline,
    // so a save does not write it anew
    final Set<String> grouped = new HashSet<>();
    groups.forEach(group -> grouped.addAll(group.territories()));
    for (final String territory : List.copyOf(outlines.keySet())) {
      if (!grouped.contains(territory)) {
        outlines.put(territory, polygons.get(territory));
        Optional.ofNullable(centers.get(territory))
            .ifPresentOrElse(c -> middles.put(territory, c), () -> middles.remove(territory));
      }
    }
    final MapFiles pictured = withPicture(image);
    final List<String> changed =
        outlines.keySet().stream()
            .filter(grouped::contains)
            .filter(t -> !kept.contains(t))
            .filter(t -> !samePoints(polygons.get(t), outlines.get(t)))
            .toList();
    return new Redrawn(
        new MapFiles(
            folder,
            outlines,
            middles,
            pictured.properties,
            pictured.picture,
            unitPictures,
            nationUnitPictures,
            relief,
            // places the old border held may lie outside the new one: found again in it
            places.without(changed),
            tiles,
            land,
            terrain,
            labels,
            nameHints,
            points,
            pictureTiles),
        changed,
        List.copyOf(kept),
        detected,
        Map.copyOf(takenBy),
        Collections.unmodifiableMap(merged),
        Set.copyOf(held),
        groups);
  }

  /**
   * The changes to take or keep as a whole: the territories whose outlines really changed ({@link
   * #reallyDiffers}), the territories of each merged area and the new areas, joined only where
   * land moves between them: one territory's new outline over another's old one, more than a
   * line's width, or a new or merged area over a territory's old outline. So a group kept as it
   * was meets the rest without hole or overlap, as no land moved between it and the rest; two
   * that only share a line left as it was are apart. A new area over no old outline, eg a frame
   * or a legend box, is a group of its own.
   */
  private List<Group> groups(
      final Map<String, List<Polygon>> outlines,
      final Map<DetectedTerritory, List<String>> merged,
      final List<DetectedTerritory> added) {
    final Map<String, String> mergedWith = new HashMap<>();
    merged.forEach((area, members) -> members.forEach(m -> mergedWith.put(m, members.getFirst())));
    final List<String> territories = new ArrayList<>();
    final Map<String, Area> before = new HashMap<>();
    final Map<String, Area> after = new HashMap<>();
    outlines.forEach(
        (territory, now) -> {
          final List<Polygon> old = polygons.getOrDefault(territory, List.of());
          if (mergedWith.containsKey(territory) || reallyDiffers(old, now)) {
            territories.add(territory);
            before.put(territory, areaOf(old));
            after.put(territory, areaOf(now));
          }
        });
    final Map<String, Set<String>> groupOf = new LinkedHashMap<>();
    final Map<String, DetectedTerritory> areaOf = new HashMap<>();
    territories.forEach(t -> groupOf.put(t, new LinkedHashSet<>(List.of(t))));
    for (int i = 0; i < added.size(); i++) {
      final String key = "\u0000" + i;
      areaOf.put(key, added.get(i));
      groupOf.put(key, new LinkedHashSet<>(List.of(key)));
    }
    final List<Move> moves = new ArrayList<>();
    merged.values().forEach(m -> m.forEach(t -> join(groupOf, m.getFirst(), t)));
    for (final String into : territories) {
      for (final String from : territories) {
        if (!into.equals(from)
            && !(mergedWith.containsKey(into)
                && mergedWith.get(into).equals(mergedWith.get(from)))
            && overlaps(after.get(into), before.get(from))) {
          moves.add(new Move(into, from));
          join(groupOf, into, from);
        }
      }
    }
    areaOf.forEach(
        (key, area) -> {
          // land a new area holds was a territory's, which so changed too
          final Area found = areaOf(area.outlines());
          territories.stream()
              .filter(territory -> overlaps(found, before.get(territory)))
              .forEach(territory -> join(groupOf, key, territory));
        });
    // a merged area may hold land of a territory beyond it too, eg through a gap, also where no
    // territory of it took it and each keeps its outline until the merge is taken
    merged.forEach(
        (area, members) -> {
          final Area found = areaOf(area.outlines());
          territories.stream()
              .filter(territory -> !members.contains(territory))
              .filter(territory -> overlaps(found, before.get(territory)))
              .filter(
                  territory ->
                      moves.stream()
                          .noneMatch(
                              m -> members.contains(m.into()) && m.from().equals(territory)))
              .forEach(
                  territory -> {
                    moves.add(new Move(members.getFirst(), territory));
                    join(groupOf, members.getFirst(), territory);
                  });
        });
    return groupOf.values().stream()
        .distinct()
        .map(
            group ->
                new Group(
                    territories.stream().filter(group::contains).toList(),
                    groupOf.keySet().stream()
                        .filter(group::contains)
                        .filter(areaOf::containsKey)
                        .map(areaOf::get)
                        .toList(),
                    merged.keySet().stream()
                        .filter(area -> group.contains(merged.get(area).getFirst()))
                        .toList(),
                    moves.stream().filter(m -> group.contains(m.into())).toList()))
        .toList();
  }

  private static void join(
      final Map<String, Set<String>> groupOf, final String one, final String other) {
    final Set<String> first = groupOf.get(one);
    final Set<String> second = groupOf.get(other);
    if (first != second) {
      first.addAll(second);
      second.forEach(part -> groupOf.put(part, first));
    }
  }

  /** Whether the areas overlap more than a line's width: land of one lies in the other. */
  private static boolean overlaps(final Area one, final Area other) {
    if (!one.getBounds().intersects(other.getBounds())) {
      return false;
    }
    final Area common = new Area(one);
    common.intersect(other);
    return isThick(common, 1);
  }

  /**
   * Whether the outlines really differ: somewhere the old and the new one lie at least 3 px apart,
   * eg a bite out of a side; one that only follows the line a pixel or two off does not.
   */
  private static boolean reallyDiffers(final List<Polygon> before, final List<Polygon> after) {
    if (samePoints(before, after)) {
      return false;
    }
    final Rectangle a = boundsOf(before);
    final Rectangle b = boundsOf(after);
    if (Math.abs(a.x - b.x) > DIFFERS_PIXELS
        || Math.abs(a.y - b.y) > DIFFERS_PIXELS
        || Math.abs(a.x + a.width - b.x - b.width) > DIFFERS_PIXELS
        || Math.abs(a.y + a.height - b.y - b.height) > DIFFERS_PIXELS) {
      return true;
    }
    final Area differing = areaOf(before);
    differing.exclusiveOr(areaOf(after));
    // a band 3 px across has a pixel with no pixel outside it in the 3 x 3 around it
    return isThick(differing, 1);
  }

  private static Area areaOf(final List<Polygon> outlines) {
    final Area area = new Area();
    outlines.forEach(outline -> area.add(new Area(outline)));
    return area;
  }

  /** Whether the area holds a pixel with none outside it within so many pixels across or down. */
  private static boolean isThick(final Area area, final int within) {
    final Rectangle box = area.getBounds();
    if (box.isEmpty()) {
      return false;
    }
    box.grow(within + 1, within + 1);
    final BufferedImage mask =
        new BufferedImage(box.width, box.height, BufferedImage.TYPE_BYTE_GRAY);
    final Graphics2D g = mask.createGraphics();
    g.translate(-box.x, -box.y);
    g.setColor(Color.WHITE);
    g.fill(area);
    g.dispose();
    final byte[] gray = ((DataBufferByte) mask.getRaster().getDataBuffer()).getData();
    final boolean[] outside = new boolean[gray.length];
    for (int p = 0; p < gray.length; p++) {
      outside[p] = gray[p] == 0;
    }
    final boolean[] nearOutside = MapPicture.dilated(outside, box.width, within);
    for (int p = 0; p < gray.length; p++) {
      if (!nearOutside[p]) {
        return true;
      }
    }
    return false;
  }

  private static boolean samePoints(final List<Polygon> before, final List<Polygon> after) {
    if (before.size() != after.size()) {
      return false;
    }
    for (int i = 0; i < before.size(); i++) {
      final Polygon a = before.get(i);
      final Polygon b = after.get(i);
      if (a.npoints != b.npoints
          || !Arrays.equals(a.xpoints, 0, a.npoints, b.xpoints, 0, b.npoints)
          || !Arrays.equals(a.ypoints, 0, a.npoints, b.ypoints, 0, b.npoints)) {
        return false;
      }
    }
    return true;
  }

  /**
   * Changes of a redraw that are taken or kept as they were together, {@link #groups}.
   *
   * @param territories the territories it changes
   * @param added the new areas in it
   * @param merged the merged areas in it
   * @param moves where a territory in it takes land of another's old outline, not of a merge
   */
  record Group(
      List<String> territories,
      List<DetectedTerritory> added,
      List<DetectedTerritory> merged,
      List<Move> moves) {}

  /** A territory taking land that was another's: into's new outline over from's old one. */
  record Move(String into, String from) {}

  /**
   * The files with the territory's outlines, center and places as the other files have them, eg a
   * redrawn border not taken.
   */
  MapFiles withBorderOf(final MapFiles other, final String territory) {
    final Map<String, List<Polygon>> outlined = new LinkedHashMap<>(polygons);
    outlined.put(territory, other.polygons.getOrDefault(territory, List.of()));
    final Map<String, Point> middles = new LinkedHashMap<>(centers);
    Optional.ofNullable(other.centers.get(territory))
        .ifPresentOrElse(c -> middles.put(territory, c), () -> middles.remove(territory));
    return new MapFiles(
        folder,
        outlined,
        middles,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places.withPlacesOf(other.places, territory),
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * Files with borders redrawn, {@link #withBordersFrom}.
   *
   * @param changed the territories of a change whose outline is new, to look at
   * @param kept the territories with an outline that kept its border
   * @param detected the areas of the picture
   * @param takenBy the territory that took each area
   * @param merged the areas a rubbed-out border made of territories, with them: the one that took
   *     it first, if one did
   * @param held the areas holding most of an outline that kept its border: old land, not new
   * @param groups the changes to take or keep as they were, each as a whole
   */
  record Redrawn(
      MapFiles files,
      List<String> changed,
      List<String> kept,
      DetectedMap detected,
      Map<DetectedTerritory, String> takenBy,
      Map<DetectedTerritory, List<String>> merged,
      Set<DetectedTerritory> held,
      List<Group> groups) {

    /** The areas no territory took, eg drawn in as new ones, in the picture's order. */
    List<DetectedTerritory> added() {
      return detected.territories().stream()
          .filter(a -> !takenBy.containsKey(a) && !held.contains(a))
          .toList();
    }
  }

  /** The area that covers most of the territory's outline and is no other territory's. */
  private static Optional<DetectedTerritory> freeArea(
      final String territory,
      final Polygon outline,
      final Map<DetectedTerritory, String> takenBy,
      final Function<Point, Optional<DetectedTerritory>> innermost) {
    return areasCovering(outline, innermost).stream()
        .filter(a -> takenBy.getOrDefault(a, territory).equals(territory))
        .findFirst();
  }

  /**
   * The areas that cover a part of the outline, the most first, counted on a grid of points inside
   * it, so a new border through the outline's middle still finds them. An area counts only when a
   * good part of it lies in the outline: an area's outline has no holes, so a sea around an island
   * covers the island too, yet the island holds little of the sea.
   */
  private static List<DetectedTerritory> areasCovering(
      final Polygon outline, final Function<Point, Optional<DetectedTerritory>> innermost) {
    final Map<DetectedTerritory, Integer> covered =
        innermostCounts(pointsInside(outline), innermost);
    covered.keySet().removeIf(area -> !isMostlyIn(area, outline));
    return covered.entrySet().stream()
        .sorted(Map.Entry.<DetectedTerritory, Integer>comparingByValue().reversed())
        .map(Map.Entry::getKey)
        .toList();
  }

  /** How many of the points each area holds innermost: the island, not the sea around it. */
  private static Map<DetectedTerritory, Integer> innermostCounts(
      final List<Point> points, final Function<Point, Optional<DetectedTerritory>> innermost) {
    final Map<DetectedTerritory, Integer> counts = new HashMap<>();
    points.forEach(
        point -> innermost.apply(point).ifPresent(area -> counts.merge(area, 1, Integer::sum)));
    return counts;
  }

  /** The area innermost at the point by its outlines, the one with the smallest bounds. */
  private static Optional<DetectedTerritory> innermostAt(
      final Point point, final List<DetectedTerritory> areas) {
    return areas.stream()
        .filter(area -> area.outlines().stream().anyMatch(o -> o.contains(point)))
        .min(Comparator.comparingDouble(MapFiles::boundsArea));
  }

  /**
   * The area innermost at more than half of the outline, eg the big one a small territory was
   * merged into; not {@link #isMostlyIn}, as little of that area lies in the outline.
   */
  private static Optional<DetectedTerritory> areaHoldingMost(
      final Polygon outline, final Function<Point, Optional<DetectedTerritory>> innermost) {
    final List<Point> points = pointsInside(outline);
    return innermostCounts(points, innermost).entrySet().stream()
        .filter(e -> e.getValue() * 2 > points.size())
        .map(Map.Entry::getKey)
        .findFirst();
  }

  private static double boundsArea(final DetectedTerritory area) {
    return area.outlines().stream()
        .map(Polygon::getBounds)
        .mapToDouble(b -> (double) b.width * b.height)
        .sum();
  }

  /** Whether at least a quarter of the area lies in the outline, on a grid over the area. */
  private static boolean isMostlyIn(final DetectedTerritory area, final Polygon outline) {
    final List<Point> points =
        area.outlines().stream().flatMap(o -> pointsInside(o).stream()).toList();
    return points.stream().filter(outline::contains).count() * 4 >= points.size();
  }

  /** A point well inside the outline: the one nearest its middle on a grid over it. */
  private static Optional<Point> pointInside(final Polygon outline) {
    final Rectangle bounds = outline.getBounds();
    final Point middle = new Point((int) bounds.getCenterX(), (int) bounds.getCenterY());
    return outline.contains(middle)
        ? Optional.of(middle)
        : pointsInside(outline).stream().min(Comparator.comparingDouble(p -> p.distance(middle)));
  }

  /** The points of a grid of about 16 by 16 over the outline that lie inside it. */
  private static List<Point> pointsInside(final Polygon outline) {
    final Rectangle bounds = outline.getBounds();
    final int stepX = Math.max(1, bounds.width / 16);
    final int stepY = Math.max(1, bounds.height / 16);
    final List<Point> inside = new ArrayList<>();
    for (int x = bounds.x + stepX / 2; x <= bounds.x + bounds.width; x += stepX) {
      for (int y = bounds.y + stepY / 2; y <= bounds.y + bounds.height; y += stepY) {
        if (outline.contains(x, y)) {
          inside.add(new Point(x, y));
        }
      }
    }
    return inside;
  }

  private static Rectangle boundsOf(final List<Polygon> outlines) {
    return outlines.stream()
        .map(Polygon::getBounds)
        .reduce(Rectangle::union)
        .orElseGet(Rectangle::new);
  }

  /** The files with the territory's center, as centers.txt has it, at this point. */
  MapFiles withCenter(final String territory, final Point center) {
    if (center.equals(centers.get(territory))) {
      return this;
    }
    final Map<String, Point> moved = new LinkedHashMap<>(centers);
    moved.put(territory, new Point(center));
    return new MapFiles(
        folder,
        polygons,
        Collections.unmodifiableMap(moved),
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files in this folder, eg once a new map is saved. */
  MapFiles withFolder(final Path mapFolder) {
    return new MapFiles(
        Optional.of(mapFolder),
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  MapFiles withNationColor(final String nation, final Color color) {
    final Properties colored = copyOfProperties();
    colored.setProperty(
        PlayerColors.PROPERTY_COLOR_PREFIX + nation,
        String.format(Locale.ROOT, "%06X", color.getRGB() & 0xFFFFFF));
    return new MapFiles(
        folder,
        polygons,
        centers,
        colored,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  MapFiles withRelief(final BufferedImage image) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        Optional.of(image),
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files with the Draw tool's land and sea, or none, eg for a new picture. */
  MapFiles withLand(final Optional<BufferedImage> painted) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        painted,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files with the Draw tool's terrain, or none. */
  MapFiles withTerrain(final Optional<BufferedImage> painted) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        painted,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files with the Draw tool's labels and pictures. */
  MapFiles withLabels(final List<Labels.Item> items) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        Optional.of(List.copyOf(items)),
        nameHints,
        points,
        pictureTiles);
  }

  /** The files with Draw's names for the territories to come, by a point inside each. */
  MapFiles withNameHints(final List<NameHint> hints) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        List.copyOf(hints),
        points,
        pictureTiles);
  }

  /** The files with Draw's points, whose cells Draw these borders draws. */
  MapFiles withPoints(final List<Point> changed) {
    return changed.equals(points)
        ? this
        : new MapFiles(
            folder,
            polygons,
            centers,
            properties,
            picture,
            unitPictures,
            nationUnitPictures,
            relief,
            places,
            tiles,
            land,
            terrain,
            labels,
            nameHints,
            changed.stream().map(Point::new).toList(),
            pictureTiles);
  }

  /** With the map.properties entry set, or removed for an empty value, eg units.scale. */
  MapFiles withProperty(final String name, final String value) {
    final Properties changed = copyOfProperties();
    if (value.isEmpty()) {
      changed.remove(name);
    } else {
      changed.setProperty(name, value);
    }
    return new MapFiles(
        folder,
        polygons,
        centers,
        changed,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files with the territory's texture, or with none. */
  MapFiles withTexture(final String territory, final Optional<String> texture) {
    return texture.orElse("").equals(properties.getProperty(TEXTURE + territory, ""))
        ? this
        : withProperty(TEXTURE + territory, texture.orElse(""));
  }

  MapFiles withoutNationColor(final String nation) {
    final Properties uncolored = copyOfProperties();
    uncolored.remove(PlayerColors.PROPERTY_COLOR_PREFIX + nation);
    uncolored.remove(FILES_OF + nation);
    renameInList(uncolored, NO_CAPITAL, nation, List.of());
    moveFine(uncolored, FINE_NATION_KINDS, nation, List.of());
    return new MapFiles(
        folder,
        polygons,
        centers,
        uncolored,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  MapFiles withUnitPicture(final String unitType, final UnitPicture unitPicture) {
    final Map<String, UnitPicture> pictures = new LinkedHashMap<>(unitPictures);
    pictures.put(unitType, unitPicture);
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        pictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The files without the unit type's uploaded picture: its units look as the game draws them. */
  MapFiles withoutUnitPicture(final String unitType) {
    final Map<String, UnitPicture> pictures = new LinkedHashMap<>(unitPictures);
    pictures.remove(unitType);
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        pictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The files with these pictures for the nation's units, by unit type, over the ones it had; an
   * empty map takes all of them back, so the nation's units look as before.
   */
  MapFiles withNationUnitPictures(final String nation, final Map<String, BufferedImage> byUnit) {
    final Map<NationUnit, BufferedImage> pictures = new LinkedHashMap<>(nationUnitPictures);
    if (byUnit.isEmpty()) {
      pictures.keySet().removeIf(key -> key.nation().equals(nation));
    }
    byUnit.forEach((unit, image) -> pictures.put(new NationUnit(nation, unit), image));
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        pictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** A unit type as one nation's units show it. */
  record NationUnit(String nation, String unit) {}

  /**
   * A picture uploaded for a unit type, for the units of every nation.
   *
   * @param image at most of the size of a unit, {@link MapFolder#toUnitSize}
   */
  record UnitPicture(BufferedImage image, Coloring coloring) {
    /** Whether each nation's units show the picture in the nation's color or all as it is. */
    enum Coloring {
      PER_NATION,
      AS_IS
    }

    /** The picture as the units of a nation of this color show it. */
    BufferedImage forNation(final Color color) {
      return coloring == Coloring.PER_NATION ? MapFolder.tint(image, color) : image;
    }
  }

  // a step keeps its properties as they were, so a change copies them
  private Properties copyOfProperties() {
    final Properties copy = new Properties();
    copy.putAll(properties);
    return copy;
  }

  // ---- the whole map bigger or smaller

  /**
   * Why the map cannot be resized by the factor, in plain words; empty when it can. A place file
   * that does not read would keep its places where they were, off the resized map.
   */
  Optional<String> whyNotResized(final double factor) {
    return whyNotResized(factor, freeMemory());
  }

  /**
   * As {@link #whyNotResized(double)}, with so many bytes free for a picture held whole.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  Optional<String> whyNotResized(final double factor, final long freeBytes) {
    if (!places.unread().isEmpty()) {
      return Optional.of(
          String.join(", ", new TreeSet<>(places.unread()))
              + " does not read, so its places could not move with the map. Fix it in Files"
              + " first.");
    }
    final Dimension size = size();
    if (size.width <= 0 || size.height <= 0) {
      return Optional.of("The map has no size yet: load its picture first.");
    }
    final long width = Math.round(size.width * factor);
    final long height = Math.round(size.height * factor);
    final long mostHeld = mostHeldPixels(freeBytes);
    if (width * height > mostHeld && !resizesInTiles()) {
      final int most = (int) (100 * Math.sqrt(mostHeld / ((double) size.width * size.height)));
      // a map already bigger than the editor holds can only be made smaller
      return Optional.of(
          "Too big: "
              + width
              + " × "
              + height
              + " pixels. This map can be made "
              + (most < 100 ? "smaller, to " : "bigger, to ")
              + most
              + " % at most. Saved, the map is resized from its tiles at any size.");
    }
    if (Math.min(width, height) < MIN_RESIZED_SIDE) {
      return Optional.of(
          "Too small: " + width + " × " + height + " pixels leave no room for territories.");
    }
    return Optional.empty();
  }

  /** The relief put together from its tiles, as big as the map; empty without or if unread. */
  Optional<BufferedImage> reliefTilesPicture() {
    final Dimension size = size();
    if (reliefTile(0, 0).isEmpty()
        || size.width <= 0
        || size.height <= 0
        || (long) size.width * size.height > mostHeldPixels()) {
      return Optional.empty();
    }
    final BufferedImage whole =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = whole.createGraphics();
    try {
      drawTiles(g, size, this::reliefTile);
    } catch (final IOException e) {
      return Optional.empty();
    } finally {
      g.dispose();
    }
    return Optional.of(whole);
  }

  /**
   * The whole map bigger or smaller by the factor: the picture and relief held here, every
   * outline, center and place, map.width and height, the textures' offsets and the place of the
   * exported picture's title. Units, flags and names keep their size, so a place moves with the
   * middle of what the game draws there. The caller holds a picture or relief that is only in
   * tiles first ({@link MapProject#holdPicture}); takes long for a big picture.
   *
   * <p>A picture drawn in flat colors made bigger keeps its colors, so its border lines stay one
   * color, as Redraw borders needs them: it is smoothed, then each pixel takes the nearest of
   * the picture's own colors, which keeps curves even where repeating pixels would make steps;
   * made smaller it is smoothed, as leaving pixels out would break thin lines, but Draw's keeps
   * the darkest line each pixel covers ({@link #scaledPicture}). A painted one and every relief are
   * smoothed. Draw's land is found anew in the picture resized, so the two agree.
   */
  MapFiles resized(final double factor) {
    final Dimension size = size();
    final int width = (int) Math.round(size.width * factor);
    final int height = (int) Math.round(size.height * factor);
    return resizedTo(
        width,
        height,
        picture.map(p -> scaledPicture(p, width, height)),
        relief.map(r -> scaled(r, width, height, false)),
        tiles);
  }

  /**
   * As {@link #resized}, a picture or relief that is not held but lies in tiles resized tile by
   * tile ({@link TileScaler}) into the folder, where the files then read them from, so a map of
   * any size can be resized; one held is scaled in memory as before.
   *
   * @param staging an empty folder of this resize's own, for baseTiles and reliefTiles
   * @param onTile told each tile written, with how many there are in all
   */
  MapFiles resizedInTiles(final double factor, final Path staging, final IntConsumer onTile)
      throws IOException {
    final Dimension size = size();
    final int width = (int) Math.round(size.width * factor);
    final int height = (int) Math.round(size.height * factor);
    final Dimension to = new Dimension(width, height);
    if (picture.isEmpty() && tile(0, 0).isPresent()) {
      TileScaler.scale(
          this::tile, size, to, factor > 1 && isFlatInTiles(), staging.resolve("baseTiles"), onTile);
    }
    if (relief.isEmpty() && reliefTile(0, 0).isPresent()) {
      TileScaler.scale(this::reliefTile, size, to, false, staging.resolve("reliefTiles"), onTile);
    }
    return resizedTo(
        width,
        height,
        picture.map(p -> scaledPicture(p, width, height)),
        relief.map(r -> scaled(r, width, height, false)),
        Optional.of(staging));
  }

  /**
   * Only the outlines and centers as {@link #resized} would make them, with the properties and
   * the new map.width and height, nothing else: enough to ask a layout what it would give the map
   * at that size ({@link RoomForUnits}), with no picture resized for it.
   */
  MapFiles outlinesResized(final double factor) {
    final Dimension size = size();
    final int width = (int) Math.round(size.width * factor);
    final int height = (int) Math.round(size.height * factor);
    final double fx = width / (double) size.width;
    final double fy = height / (double) size.height;
    final Properties sized = copyOfProperties();
    sized.setProperty(WIDTH, String.valueOf(width));
    sized.setProperty(HEIGHT, String.valueOf(height));
    return new MapFiles(
        Optional.empty(),
        outlinesAt(fx, fy),
        centersAt(fx, fy),
        sized,
        Optional.empty(),
        Map.of(),
        Map.of(),
        Optional.empty(),
        Places.none(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        List.of(),
        List.of(),
        Optional.empty());
  }

  /**
   * The picture at the new size: Draw's (a map with {@link #land}) in flat colors made smaller
   * keeps its lines ({@link #keepingLines}), as painting land or sea over a blend would leave it;
   * every other as {@link #scaled}.
   */
  private BufferedImage scaledPicture(
      final BufferedImage image, final int width, final int height) {
    final boolean flat = isFlat(image);
    final boolean smaller = width < image.getWidth();
    return land.isPresent() && flat && smaller
        ? keepingLines(image, width, height)
        : scaled(image, width, height, flat && !smaller);
  }

  /** The land at another size, pixel by pixel, as it has only land and sea. */
  private static BufferedImage scaledLand(
      final BufferedImage land, final int width, final int height) {
    final BufferedImage scaled =
        new BufferedImage(width, height, BufferedImage.TYPE_BYTE_BINARY);
    final Graphics2D g = scaled.createGraphics();
    g.drawImage(land, 0, 0, width, height, null);
    g.dispose();
    return scaled;
  }

  /** The terrain at another size, pixel by pixel, as its pixels are numbers. */
  private static BufferedImage scaledTerrain(
      final BufferedImage terrain, final int width, final int height) {
    final BufferedImage scaled = newTerrain(width, height);
    new AffineTransformOp(
            AffineTransform.getScaleInstance(
                width / (double) terrain.getWidth(), height / (double) terrain.getHeight()),
            AffineTransformOp.TYPE_NEAREST_NEIGHBOR)
        .filter(terrain.getRaster(), scaled.getRaster());
    return scaled;
  }

  /** Whether the picture in tiles is flat, by its first tiles: most are, where one is. */
  private boolean isFlatInTiles() {
    int flat = 0;
    int looked = 0;
    for (int column = 0; column < 2; column++) {
      for (int row = 0; row < 2; row++) {
        try {
          final Optional<Path> file = tile(column, row);
          if (file.isPresent()) {
            final BufferedImage read = ImageIO.read(file.get().toFile());
            if (read != null) {
              looked++;
              flat += isFlat(read) ? 1 : 0;
            }
          }
        } catch (final IOException e) {
          log.info("Could not read a tile to tell whether the picture is flat", e);
        }
      }
    }
    return looked > 0 && 2 * flat >= looked;
  }

  private MapFiles resizedTo(
      final int width,
      final int height,
      final Optional<BufferedImage> scaledPicture,
      final Optional<BufferedImage> scaledRelief,
      final Optional<Path> readFrom) {
    final Dimension size = size();
    // by the sizes in whole pixels, so the coordinates end where the picture does
    final double fx = width / (double) size.width;
    final double fy = height / (double) size.height;
    final BiFunction<Point, Dimension, Point> about =
        (point, drawn) ->
            new Point(
                (int) Math.round((point.x + drawn.width / 2.0) * fx - drawn.width / 2.0),
                (int) Math.round((point.y + drawn.height / 2.0) * fy - drawn.height / 2.0));
    final Dimension none = new Dimension();
    final Dimension unit = unitSize();
    final Map<String, Tuple<List<Point>, Boolean>> units = new LinkedHashMap<>();
    places
        .units()
        .forEach(
            (territory, placed) ->
                units.put(
                    territory,
                    Tuple.of(
                        placed.getFirst().stream().map(p -> about.apply(p, unit)).toList(),
                        placed.getSecond())));
    final FontMetrics font = fontMetrics();
    final Map<Marker, Map<String, List<Point>>> markers = new EnumMap<>(Marker.class);
    places
        .markers()
        .forEach(
            (marker, byTerritory) -> {
              final Map<String, List<Point>> moved = new LinkedHashMap<>();
              byTerritory.forEach(
                  (territory, points) -> {
                    // what the game draws from the place: a flag or marker from its top left
                    // corner, a name from its left end; the rest at the place
                    final Dimension drawn =
                        switch (marker) {
                          case CAPITAL -> new Dimension(CAPITAL_FLAG_SIZE, CAPITAL_FLAG_SIZE);
                          case VICTORY_CITY -> new Dimension(VICTORY_CITY_SIZE, VICTORY_CITY_SIZE);
                          case NAME -> new Dimension(font.stringWidth(territory), 0);
                          default -> none;
                        };
                    moved.put(
                        territory, points.stream().map(p -> about.apply(p, drawn)).toList());
                  });
              markers.put(marker, Collections.unmodifiableMap(moved));
            });
    // shortcut: PU, blockade, convoy, kamikaze and territory effect markers (above) and
    // decorations are drawn from a corner too but move by it, as their pictures' sizes are not
    // read here, so they sit up to half a picture off; read the sizes from the map's PUs,
    // misc, flags and territoryEffects folders if that shows, till then move them in Territories'
    // Places
    final Map<String, List<Point>> decorations = new LinkedHashMap<>();
    places
        .decorations()
        .forEach(
            (picture, points) ->
                decorations.put(picture, points.stream().map(p -> about.apply(p, none)).toList()));
    final Properties sized = copyOfProperties();
    sized.setProperty(WIDTH, String.valueOf(width));
    sized.setProperty(HEIGHT, String.valueOf(height));
    for (final String key : properties.stringPropertyNames()) {
      if (key.startsWith(TEXTURE_OFFSET)) {
        final Point offset =
            about.apply(textureOffset(key.substring(TEXTURE_OFFSET.length())), none);
        sized.setProperty(key, offset.x + "," + offset.y);
      }
    }
    intProperty(MapData.PROPERTY_SCREENSHOT_TITLE_X)
        .ifPresent(
            x ->
                sized.setProperty(
                    MapData.PROPERTY_SCREENSHOT_TITLE_X, String.valueOf(Math.round(x * fx))));
    intProperty(MapData.PROPERTY_SCREENSHOT_TITLE_Y)
        .ifPresent(
            y ->
                sized.setProperty(
                    MapData.PROPERTY_SCREENSHOT_TITLE_Y, String.valueOf(Math.round(y * fy))));
    // the title's letters grow with the picture they are drawn on
    intProperty(MapData.PROPERTY_SCREENSHOT_TITLE_FONT_SIZE)
        .ifPresent(
            points ->
                sized.setProperty(
                    MapData.PROPERTY_SCREENSHOT_TITLE_FONT_SIZE,
                    String.valueOf(Math.max(1, Math.round(points * fy)))));
    return new MapFiles(
        folder,
        outlinesAt(fx, fy),
        centersAt(fx, fy),
        sized,
        scaledPicture,
        unitPictures,
        nationUnitPictures,
        scaledRelief,
        new Places(
            Collections.unmodifiableMap(units),
            markers.isEmpty() ? Map.of() : Map.copyOf(markers),
            Collections.unmodifiableMap(decorations),
            places.unread()),
        readFrom,
        // found anew in the picture as resized, so land and picture agree pixel for pixel;
        // shortcut: a picture resized tile by tile (over 50 million pixels) is not held here, so
        // its land is scaled apart and may disagree with it at the coast by a pixel; find it
        // anew from the new tiles once Draw's sheets may be that big
        land.map(
            l ->
                scaledPicture
                    .map(p -> MapPicture.landOf(p, Optional.of(scaledLand(l, width, height))))
                    .orElseGet(() -> scaledLand(l, width, height))),
        terrain.map(t -> scaledTerrain(t, width, height)),
        labels.map(l -> Labels.scaled(l, fx, fy)),
        nameHints.stream()
            .map(
                hint ->
                    new NameHint(
                        hint.name(),
                        new Point(
                            (int) Math.round(hint.at().x * fx),
                            (int) Math.round(hint.at().y * fy)),
                        hint.surface()))
            .toList(),
        points.stream()
            .map(p -> new Point((int) Math.round(p.x * fx), (int) Math.round(p.y * fy)))
            .toList(),
        pictureTiles);
  }

  private Map<String, List<Polygon>> outlinesAt(final double fx, final double fy) {
    final Map<String, List<Polygon>> outlines = new LinkedHashMap<>();
    polygons.forEach(
        (territory, shapes) ->
            outlines.put(
                territory,
                shapes.stream()
                    .map(
                        shape ->
                            new Polygon(
                                Arrays.stream(shape.xpoints)
                                    .limit(shape.npoints)
                                    .map(x -> (int) Math.round(x * fx))
                                    .toArray(),
                                Arrays.stream(shape.ypoints)
                                    .limit(shape.npoints)
                                    .map(y -> (int) Math.round(y * fy))
                                    .toArray(),
                                shape.npoints))
                    .toList()));
    return Collections.unmodifiableMap(outlines);
  }

  private Map<String, Point> centersAt(final double fx, final double fy) {
    final Map<String, Point> middles = new LinkedHashMap<>();
    centers.forEach(
        (territory, center) ->
            middles.put(
                territory,
                new Point((int) Math.round(center.x * fx), (int) Math.round(center.y * fy))));
    return Collections.unmodifiableMap(middles);
  }

  /**
   * Whether the picture is drawn in flat colors, as a map of lines and filled areas is: most of
   * its pixels are the color of the one beside them, which a painted or photographed one's are not.
   */
  static boolean isFlat(final BufferedImage image) {
    final int step = Math.max(1, Math.min(image.getWidth(), image.getHeight()) / 200);
    long same = 0;
    long all = 0;
    for (int y = 0; y < image.getHeight(); y += step) {
      for (int x = 0; x + 1 < image.getWidth(); x += step) {
        all++;
        if (image.getRGB(x, y) == image.getRGB(x + 1, y)) {
          same++;
        }
      }
    }
    return all > 0 && same >= FLAT_SHARE * all;
  }

  /**
   * The picture at this size: flat, smoothed and then in the picture's own colors only, or
   * smoothed, halved step by step.
   */
  private static BufferedImage scaled(
      final BufferedImage image, final int width, final int height, final boolean flat) {
    if (flat) {
      return inOwnColors(image, drawnAt(image, width, height, false));
    }
    BufferedImage from = image;
    // a smoothing step looks at 2 by 2 pixels only: halve until the last step is less than half
    while (from.getWidth() >= 2 * width && from.getHeight() >= 2 * height) {
      from = drawnAt(from, from.getWidth() / 2, from.getHeight() / 2, false);
    }
    return drawnAt(from, width, height, false);
  }

  /**
   * The flat picture made smaller: each pixel the darkest line pixel ({@link
   * MapPicture#isBorder}) among the old ones it covers, else the old one at its middle, so a dark
   * line stays unbroken and in its own color, and no blend is left that painting land or sea over
   * it would not take. Only for Draw's pictures, whose lines are dark: a light grey line of
   * another map could fall between the middles, so those are smoothed.
   */
  private static BufferedImage keepingLines(
      final BufferedImage image, final int width, final int height) {
    final int w = image.getWidth();
    final int h = image.getHeight();
    final BufferedImage drawn = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final int[] line = new int[width];
    for (int y = 0; y < height; y++) {
      final int top = (int) ((long) y * h / height);
      final int bottom = Math.max(top + 1, (int) ((y + 1L) * h / height));
      final int[] rows = image.getRGB(0, top, w, bottom - top, null, 0, w);
      for (int x = 0; x < width; x++) {
        final int left = (int) ((long) x * w / width);
        final int right = Math.max(left + 1, (int) ((x + 1L) * w / width));
        line[x] = rows[(bottom - top) / 2 * w + (left + right) / 2];
        int darkest = Integer.MAX_VALUE;
        for (int py = 0; py < bottom - top; py++) {
          for (int px = left; px < right; px++) {
            final int rgb = rows[py * w + px];
            // a see-through pixel is no line here: the map's edge would grow into it
            if (rgb >>> 24 >= 128 && MapPicture.isBorder(rgb) && brightness(rgb) < darkest) {
              darkest = brightness(rgb);
              line[x] = rgb;
            }
          }
        }
      }
      drawn.setRGB(0, y, width, 1, line, 0, width);
    }
    return drawn;
  }

  private static int brightness(final int rgb) {
    return ((rgb >> 16) & 0xFF) * 299 + ((rgb >> 8) & 0xFF) * 587 + (rgb & 0xFF) * 114;
  }

  /**
   * The smoothed picture with each pixel the nearest of the original's colors, so a blend at an
   * edge becomes the color on its side: a line stays one color and at least as wide, as the
   * smoothing sees it at every pixel it covers half of. A picture of more than {@value
   * #MOST_OWN_COLORS} colors, eg with anti-aliased text, is scaled pixel by pixel instead, as
   * finding the nearest among so many takes too long.
   */
  static BufferedImage inOwnColors(final BufferedImage original, final BufferedImage smoothed) {
    final Set<Integer> own = new HashSet<>();
    final int[] row = new int[original.getWidth()];
    for (int y = 0; y < original.getHeight(); y++) {
      original.getRGB(0, y, row.length, 1, row, 0, row.length);
      for (final int color : row) {
        if (own.add(color) && own.size() > MOST_OWN_COLORS) {
          return drawnAt(original, smoothed.getWidth(), smoothed.getHeight(), true);
        }
      }
    }
    final int[] palette = own.stream().mapToInt(Integer::intValue).toArray();
    // a blend between the same two colors comes up along the whole edge: found once
    final Map<Integer, Integer> nearest = new HashMap<>();
    final int[] line = new int[smoothed.getWidth()];
    for (int y = 0; y < smoothed.getHeight(); y++) {
      smoothed.getRGB(0, y, line.length, 1, line, 0, line.length);
      for (int x = 0; x < line.length; x++) {
        final int color = line[x];
        if (!own.contains(color)) {
          line[x] = nearest.computeIfAbsent(color, c -> nearestOf(palette, c));
        }
      }
      smoothed.setRGB(0, y, line.length, 1, line, 0, line.length);
    }
    return smoothed;
  }

  /** The palette's color nearest the color, by the distance of alpha, red, green and blue. */
  private static int nearestOf(final int[] palette, final int color) {
    int best = palette[0];
    long least = Long.MAX_VALUE;
    for (final int candidate : palette) {
      long distance = 0;
      for (int shift = 0; shift < 32; shift += 8) {
        final int difference = ((color >>> shift) & 0xFF) - ((candidate >>> shift) & 0xFF);
        distance += (long) difference * difference;
      }
      if (distance < least) {
        least = distance;
        best = candidate;
      }
    }
    return best;
  }

  private static BufferedImage drawnAt(
      final BufferedImage image, final int width, final int height, final boolean crisp) {
    final BufferedImage drawn = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = drawn.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION,
        crisp
            ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR
            : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(image, 0, 0, width, height, null);
    g.dispose();
    return drawn;
  }

  /** Writes the outlines into the map's folder; without a folder or outlines, nothing. */
  void writePolygons() throws IOException {
    if (folder.isPresent() && hasOutlines()) {
      MapFolder.replace(
          folder.get().resolve(POLYGONS),
          file -> PointFileReaderWriter.writeOneToManyPolygons(file, withExactPoints(polygons)));
    }
  }

  /**
   * The outlines with arrays as long as their points: TripleA writes a polygon's whole arrays, and
   * one built point by point, eg a grid's cell, has zeros behind its last, which would be read as
   * points at the map's corner.
   */
  private static Map<String, List<Polygon>> withExactPoints(
      final Map<String, List<Polygon>> outlines) {
    final Map<String, List<Polygon>> exact = new LinkedHashMap<>();
    outlines.forEach(
        (territory, polygons) ->
            exact.put(
                territory,
                polygons.stream()
                    .map(
                        o ->
                            new Polygon(
                                Arrays.copyOf(o.xpoints, o.npoints),
                                Arrays.copyOf(o.ypoints, o.npoints),
                                o.npoints))
                    .toList()));
    return exact;
  }

  /** Writes the centers into the map's folder; without a folder, outlines or centers, nothing. */
  void writeCenters() throws IOException {
    if (folder.isPresent() && hasOutlines() && !centers.isEmpty()) {
      MapFolder.replace(
          folder.get().resolve(CENTERS),
          file -> PointFileReaderWriter.writeOneToOne(file, centers));
    }
  }

  /**
   * Writes the places that changed here since the last save into place.txt, the markers' files and
   * decorations.txt, each as its line: every other line stays as it is, also of a territory the
   * game does not draw the marker for, as the map's other games share the files. So a save that
   * changed no place writes none of them. A territory removed here loses its lines, a new one gets
   * unit places found. A marker the game draws only since a change made here, eg of a new capital
   * or territory, gets its found place as a new line, in a new file if the map has none. Without a
   * folder or outlines, nothing is written.
   *
   * @param saved the files as last saved
   * @param savedGame the game as last saved
   */
  void writePlaces(final Game game, final MapFiles saved, final Game savedGame)
      throws IOException {
    if (folder.isEmpty() || !hasOutlines()) {
      return;
    }
    final Map<String, String> savedNames = savedNames(saved);
    // the game starts only with unit places for every territory
    writeKeeping(
        PLACEMENTS,
        places.units(),
        saved.places().units(),
        saved,
        t -> !savedNames.containsKey(t),
        t -> Tuple.of(unitPlaces(t), Boolean.FALSE),
        // the default, to the right, is not written, as the game reads a line without it
        placed ->
            pointsText(placed.getFirst()) + (placed.getSecond() ? " | overflowToLeft=true" : ""));
    final Set<String> changed = changedTerritories(game, savedGame, savedNames);
    for (final Marker marker : Marker.values()) {
      writeKeeping(
          marker.file,
          places.markers(marker),
          saved.places().markers(marker),
          saved,
          t ->
              changed.contains(t)
                  && draws(game, marker, t)
                  && !(savedNames.containsKey(t)
                      && saved.draws(savedGame, marker, savedNames.get(t))),
          t -> foundMarkers(game, marker, t),
          // the game reads one point but for the effects
          points -> pointsText(marker == Marker.EFFECT ? points : points.subList(0, 1)));
    }
    writeKeeping(
        DECORATIONS,
        places.decorations(),
        saved.places().decorations(),
        saved,
        picture -> false,
        picture -> List.of(),
        MapFiles::pointsText);
  }

  /**
   * Each territory's name at the last save; a new one has none. A renamed one is known by its
   * outlines, which a rename hands on as they are, so it does not count as new.
   */
  private Map<String, String> savedNames(final MapFiles saved) {
    final Map<List<Polygon>, String> gone = new IdentityHashMap<>();
    saved
        .polygons()
        .forEach(
            (name, outlines) -> {
              if (!polygons.containsKey(name)) {
                gone.put(outlines, name);
              }
            });
    final Map<String, String> names = new HashMap<>();
    polygons.forEach(
        (name, outlines) -> {
          if (saved.polygons().containsKey(name)) {
            names.put(name, name);
          } else if (gone.containsKey(outlines)) {
            names.put(name, gone.get(outlines));
          }
        });
    return names;
  }

  /**
   * The territories new since the last save or whose attachments read differently now, found in
   * one pass over each game's attachments: only for these a save asks whether a marker is drawn
   * now, as that reads all attachments again.
   */
  // shortcut: a marker drawn only since an owner or water change (a convoy's comment, a value) is
  // not seen; the game then places it itself
  private Set<String> changedTerritories(
      final Game game, final Game savedGame, final Map<String, String> savedNames) {
    final Set<String> changed = new HashSet<>(polygons.keySet());
    changed.removeAll(savedNames.keySet());
    if (game != savedGame) {
      final Map<String, List<String>> before = territoryAttachments(savedGame);
      final Map<String, List<String>> now = territoryAttachments(game);
      savedNames.forEach(
          (territory, savedName) -> {
            if (!Objects.equals(now.get(territory), before.get(savedName))) {
              changed.add(territory);
            }
          });
    }
    return changed;
  }

  /** Each territory's attachments as text, as an edit makes new ones also where nothing changed. */
  private static Map<String, List<String>> territoryAttachments(final Game game) {
    return AttachmentsXml.kept(game).stream()
        .filter(a -> "territory".equals(a.getType()) && a.getAttachTo() != null)
        .collect(
            Collectors.groupingBy(
                Attachment::getAttachTo,
                Collectors.mapping(
                    a ->
                        a.getName()
                            + AttachmentsXml.options(a).stream()
                                .map(o -> o.getName() + "=" + o.getCount() + ":" + o.getValue())
                                .toList(),
                    Collectors.toList())));
  }

  /** Points as TripleA's PointFileReaderWriter writes them after a name. */
  private static String pointsText(final List<Point> points) {
    return points.stream()
        .map(point -> " (" + point.x + "," + point.y + ") ")
        .collect(Collectors.joining());
  }

  /**
   * Changes a file of points by name, line by line. A place changed here since the last save is
   * written as its line; one taken away here is found again while its territory is there, else its
   * line goes, as the lines of territories removed here do. A territory that needs a line and has
   * none gets a found one. All other lines stay, maybe set by hand meanwhile.
   *
   * @param had the places here
   * @param savedPlaces the places as last saved
   * @param needed whether the territory must have a line in the file
   */
  private <T> void writeKeeping(
      final String fileName,
      final Map<String, T> had,
      final Map<String, T> savedPlaces,
      final MapFiles saved,
      final Predicate<String> needed,
      final Function<String, T> found,
      final Function<T, String> text)
      throws IOException {
    final Path file = folder.orElseThrow().resolve(fileName);
    final PlaceLines lines = PlaceLines.read(file);
    final Set<String> names = new LinkedHashSet<>(savedPlaces.keySet());
    names.addAll(had.keySet());
    for (final String name : names) {
      if (Objects.equals(had.get(name), savedPlaces.get(name))) {
        continue;
      }
      if (had.containsKey(name)) {
        lines.set(name, text.apply(had.get(name)));
      } else if (polygons.containsKey(name) && (lines.has(name) || needed.test(name))) {
        lines.set(name, text.apply(found.apply(name)));
      } else {
        lines.remove(name);
      }
    }
    saved.polygons().keySet().stream()
        .filter(territory -> !polygons.containsKey(territory))
        .forEach(lines::remove);
    for (final String territory : polygons.keySet()) {
      if (!lines.has(territory) && needed.test(territory)) {
        lines.set(
            territory,
            text.apply(
                Optional.ofNullable(had.get(territory)).orElseGet(() -> found.apply(territory))));
      }
    }
    lines.write(file);
  }

  /** A file of points by name as its lines, changed one by one, so the others stay as written. */
  private static final class PlaceLines {
    // each with its line end
    private final List<String> lines = new ArrayList<>();
    private final Charset charset;
    private final String lineEnd;
    private boolean changed;

    private PlaceLines(final String text, final Charset charset) {
      this.charset = charset;
      lineEnd = text.contains("\r\n") || !text.contains("\n") ? "\r\n" : "\n";
      if (!text.isEmpty()) {
        lines.addAll(List.of(text.split("(?<=\n)|(?<=\r)(?!\n)")));
      }
    }

    /** The file's lines; of no file, none. A file that is not UTF-8 keeps its bytes. */
    static PlaceLines read(final Path file) throws IOException {
      if (!Files.exists(file)) {
        return new PlaceLines("", StandardCharsets.UTF_8);
      }
      final byte[] bytes = Files.readAllBytes(file);
      final Charset charset =
          MapFolder.isUtf8(bytes) ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1;
      return new PlaceLines(new String(bytes, charset), charset);
    }

    /** The name a line gives points to, as PointFileReaderWriter reads it: up to the first "(". */
    private static String nameOf(final String line) {
      final int points = line.indexOf('(');
      return points < 0 ? "" : line.substring(0, points).trim();
    }

    boolean has(final String name) {
      return lines.stream().anyMatch(line -> name.equals(nameOf(line)));
    }

    /** The name's line with these points, at its place; a new one comes last. */
    void set(final String name, final String points) {
      final String line = name + " " + points;
      final int at =
          IntStream.range(0, lines.size())
              .filter(i -> name.equals(nameOf(lines.get(i))))
              .reduce((first, last) -> last)
              .orElse(-1);
      if (at < 0) {
        if (!lines.isEmpty() && !lines.getLast().matches("(?s).*[\r\n]")) {
          lines.set(lines.size() - 1, lines.getLast() + lineEnd);
        }
        lines.add(line);
        changed = true;
      } else if (!lines.get(at).stripTrailing().equals(line.stripTrailing())) {
        final String old = lines.get(at);
        lines.set(at, line + old.substring(old.replaceFirst("[\r\n]+$", "").length()));
        changed = true;
      }
    }

    void remove(final String name) {
      changed |= lines.removeIf(line -> name.equals(nameOf(line)));
    }

    /** Writes the file if a line changed, with its .bak; left without a line, it is removed. */
    void write(final Path file) throws IOException {
      if (!changed) {
        return;
      }
      final String text = String.join("", lines);
      if (text.isBlank()) {
        MapFolder.remove(file);
      } else {
        MapFolder.replace(file, to -> Files.write(to, text.getBytes(charset)));
      }
    }
  }

  @FunctionalInterface
  private interface PointsReader<T> {
    Map<String, T> read(Path file) throws IOException;
  }

  /**
   * A mark the game draws at a point of its own in a territory, as {@code MapData} reads them: its
   * name, value, capital's flag, victory city marker, a sea zone's blockade, convoy, comment and
   * kamikaze markers, and the territory's effects, one point each but the effects.
   */
  @AllArgsConstructor
  enum Marker {
    NAME("name_place.txt", "Name", "N"),
    VALUE("pu_place.txt", "PUs", "P"),
    CAPITAL("capitols.txt", "Capital", "C"),
    VICTORY_CITY("vc.txt", "Victory city", "V"),
    BLOCKADE("blockade.txt", "Blockade", "B"),
    CONVOY("convoy.txt", "Convoy", "Cv"),
    COMMENT("comments.txt", "Comment", "T"),
    KAMIKAZE("kamikaze_place.txt", "Kamikaze", "K"),
    EFFECT("territory_effects.txt", "Effect", "E");

    @Getter private final String file;
    @Getter private final String label;
    // on the map, where the full labels would cover each other
    @Getter private final String letter;

    /**
     * The order menus list them in, the Places menu and the map's right-click menu: by name, with
     * Centers and Decorations between them, the sea zones' rare ones last.
     */
    static final List<Marker> IN_MENUS =
        List.of(CAPITAL, COMMENT, NAME, VALUE, EFFECT, VICTORY_CITY, BLOCKADE, CONVOY, KAMIKAZE);

    /**
     * Whether the game draws it for the territory, as TripleA's TileManager decides, by the game
     * alone; a sea zone's value hangs on map.properties too, see {@link MapFiles#draws}.
     */
    boolean isOn(final Game game, final String territory) {
      final boolean water = MapXml.isWater(game, territory);
      return switch (this) {
        case NAME -> true;
        case VALUE -> !water && MapXml.production(game, territory) > 0;
        case CAPITAL -> MapXml.isCapital(game, territory);
        case VICTORY_CITY -> MapXml.isVictoryCity(game, territory);
        case BLOCKADE -> water && MapXml.hasTerritoryFlag(game, territory, "blockadeZone");
        case CONVOY ->
            water
                && (MapXml.hasTerritoryFlag(game, territory, "convoyRoute")
                    || MapXml.production(game, territory) > 0);
        // a convoy center's comment names its original owner, at the start its owner
        case COMMENT ->
            water
                && (MapXml.hasTerritoryFlag(game, territory, "convoyRoute")
                    || (MapXml.production(game, territory) > 0
                        && (MapXml.owner(game, territory).isPresent()
                            || MapXml.option(
                                    game,
                                    Constants.TERRITORY_ATTACHMENT_NAME,
                                    territory,
                                    "originalOwner")
                                .isPresent())));
        case KAMIKAZE -> water && MapXml.hasTerritoryFlag(game, territory, "kamikazeZone");
        case EFFECT -> !MapXml.territoryEffects(game, territory).isEmpty();
      };
    }

    /**
     * Whether the map shows its place from the file where the game does not draw it now: names,
     * values and flags follow the game, but triggers may make any sea zone a convoy route or
     * kamikaze zone. A save keeps every marker's lines.
     */
    boolean keepsUnused() {
      return EnumSet.of(BLOCKADE, CONVOY, COMMENT, KAMIKAZE, EFFECT).contains(this);
    }

    /** How many the game draws: one, or one per effect. */
    int count(final Game game, final String territory) {
      return this == EFFECT ? Math.max(1, MapXml.territoryEffects(game, territory).size()) : 1;
    }

    private Map<String, List<Point>> read(final Path from) throws IOException {
      if (this == EFFECT) {
        return PointFileReaderWriter.readOneToMany(from);
      }
      final Map<String, List<Point>> points = new LinkedHashMap<>();
      PointFileReaderWriter.readOneToOne(from).forEach((t, point) -> points.put(t, List.of(point)));
      return points;
    }
  }

  /**
   * Where the map's files place things: by territory the units (place.txt, with whether more stacks
   * than places go on to the left) and the markers, and the decorations by their picture in the
   * misc folder. A territory missing here has its places found, {@link #unitPlaces}, {@link
   * #markerPlaces}; places of territories the map maker does not know stay as they are.
   */
  record Places(
      Map<String, Tuple<List<Point>, Boolean>> units,
      Map<Marker, Map<String, List<Point>>> markers,
      Map<String, List<Point>> decorations,
      Set<String> unread) {
    static Places none() {
      return new Places(Map.of(), Map.of(), Map.of(), Set.of());
    }

    /**
     * The places in the folder's files; a file that does not read gives none, and a save leaves it
     * as it is.
     */
    static Places read(final Path folder) {
      final Set<String> unread = new HashSet<>();
      final Map<Marker, Map<String, List<Point>>> markers = new EnumMap<>(Marker.class);
      for (final Marker marker : Marker.values()) {
        markers.put(marker, readOrNone(folder.resolve(marker.file), marker::read, unread));
      }
      return new Places(
          readOrNone(
              folder.resolve(PLACEMENTS), PointFileReaderWriter::readOneToManyPlacements, unread),
          Map.copyOf(markers),
          readOrNone(folder.resolve(DECORATIONS), PointFileReaderWriter::readOneToMany, unread),
          Set.copyOf(unread));
    }

    /** The file's places; of one that is there but does not read none, its name noted as unread. */
    private static <T> Map<String, T> readOrNone(
        final Path file, final PointsReader<T> reader, final Set<String> unread) {
      if (!Files.exists(file)) {
        return Map.of();
      }
      try {
        return Collections.unmodifiableMap(reader.read(file));
      } catch (final IOException | IllegalArgumentException e) {
        log.warn("Could not read {}", file, e);
        unread.add(file.getFileName().toString());
        return Map.of();
      }
    }

    Map<String, List<Point>> markers(final Marker marker) {
      return markers.getOrDefault(marker, Map.of());
    }

    /** How many lines of the places' files differ between these and the other places. */
    int differing(final Places other) {
      int lines = differing(units, other.units) + differing(decorations, other.decorations);
      for (final Marker marker : Marker.values()) {
        lines += differing(markers(marker), other.markers(marker));
      }
      return lines;
    }

    private static <T> int differing(final Map<String, T> some, final Map<String, T> others) {
      final Set<String> names = new HashSet<>(some.keySet());
      names.addAll(others.keySet());
      return (int)
          names.stream().filter(n -> !Objects.equals(some.get(n), others.get(n))).count();
    }

    Places renamed(final String old, final String renamed) {
      final Map<Marker, Map<String, List<Point>>> moved = new EnumMap<>(Marker.class);
      markers.forEach(
          (marker, points) ->
              moved.put(marker, Collections.unmodifiableMap(renamedKey(points, old, renamed))));
      return new Places(
          Collections.unmodifiableMap(renamedKey(units, old, renamed)),
          Map.copyOf(moved),
          decorations,
          unread);
    }

    /** With the territory's places as the other places have them, none where they have none. */
    Places withPlacesOf(final Places other, final String territory) {
      final Map<Marker, Map<String, List<Point>>> taken = new EnumMap<>(Marker.class);
      taken.putAll(markers);
      other.markers.keySet().forEach(marker -> taken.putIfAbsent(marker, Map.of()));
      taken.replaceAll(
          (marker, points) -> withValueOf(points, other.markers(marker), territory));
      return new Places(
          withValueOf(units, other.units, territory), Map.copyOf(taken), decorations, unread);
    }

    private static <T> Map<String, T> withValueOf(
        final Map<String, T> values, final Map<String, T> other, final String territory) {
      final Map<String, T> taken = new LinkedHashMap<>(values);
      Optional.ofNullable(other.get(territory))
          .ifPresentOrElse(v -> taken.put(territory, v), () -> taken.remove(territory));
      return Collections.unmodifiableMap(taken);
    }

    /**
     * Without the territory's places of each kind that has one inside the area, so those are found
     * again; its other kinds stay, eg after Reshape took that land.
     */
    Places withoutPlacesIn(final String territory, final Shape area) {
      final boolean unitsIn =
          Optional.ofNullable(units.get(territory))
              .filter(placed -> placed.getFirst().stream().anyMatch(area::contains))
              .isPresent();
      final Map<Marker, Map<String, List<Point>>> kept = new EnumMap<>(Marker.class);
      markers.forEach(
          (marker, points) ->
              kept.put(
                  marker,
                  points.getOrDefault(territory, List.of()).stream().anyMatch(area::contains)
                      ? without(points, List.of(territory))
                      : points));
      return new Places(
          unitsIn ? without(units, List.of(territory)) : units,
          Map.copyOf(kept),
          decorations,
          unread);
    }

    /** Without the places of these territories, so they are found again. */
    Places without(final Collection<String> territories) {
      final Map<Marker, Map<String, List<Point>>> kept = new EnumMap<>(Marker.class);
      markers.forEach((marker, points) -> kept.put(marker, without(points, territories)));
      return new Places(without(units, territories), Map.copyOf(kept), decorations, unread);
    }

    private static <T> Map<String, T> without(
        final Map<String, T> values, final Collection<String> territories) {
      final Map<String, T> kept = new LinkedHashMap<>(values);
      kept.keySet().removeAll(territories);
      return Collections.unmodifiableMap(kept);
    }

    Places withUnits(final String territory, final Tuple<List<Point>, Boolean> placed) {
      final Map<String, Tuple<List<Point>, Boolean>> changed = new LinkedHashMap<>(units);
      changed.put(territory, placed);
      return new Places(Collections.unmodifiableMap(changed), markers, decorations, unread);
    }

    Places withMarker(final Marker marker, final String territory, final List<Point> points) {
      final Map<String, List<Point>> placed = new LinkedHashMap<>(markers(marker));
      placed.put(territory, points);
      final Map<Marker, Map<String, List<Point>>> changed = new EnumMap<>(Marker.class);
      changed.putAll(markers);
      changed.put(marker, Collections.unmodifiableMap(placed));
      return new Places(units, Map.copyOf(changed), decorations, unread);
    }

    Places withDecorations(final String picture, final List<Point> points) {
      final Map<String, List<Point>> changed = new LinkedHashMap<>(decorations);
      if (points.isEmpty()) {
        changed.remove(picture);
      } else {
        changed.put(picture, List.copyOf(points));
      }
      return new Places(units, markers, Collections.unmodifiableMap(changed), unread);
    }
  }

  /**
   * Where the game draws the territory's units, the first stack first: as the map's place.txt says,
   * else found inside it.
   */
  List<Point> unitPlaces(final String territory) {
    return Optional.ofNullable(places.units().get(territory))
        .map(Tuple::getFirst)
        .orElseGet(
            () ->
                placesInside(
                    polygons.getOrDefault(territory, List.of()),
                    centers.get(territory),
                    unitSize()));
  }

  /**
   * Where the game draws the marker in the territory: as the map's file says, else found; for
   * effects one point per effect, the last one again for effects beyond them.
   */
  List<Point> markerPlaces(final Game game, final Marker marker, final String territory) {
    return Optional.ofNullable(places.markers(marker).get(territory))
        .filter(points -> !points.isEmpty())
        .orElseGet(() -> foundMarkers(game, marker, territory));
  }

  /**
   * The marker's places as found: one, or the effects side by side, so each shows and can be
   * moved.
   */
  private List<Point> foundMarkers(final Game game, final Marker marker, final String territory) {
    return sideBySide(foundMarker(game, marker, territory), marker.count(game, territory));
  }

  private static List<Point> sideBySide(final Point first, final int count) {
    return IntStream.range(0, count)
        .mapToObj(i -> new Point(first.x + i * EFFECT_SPACING, first.y))
        .toList();
  }

  /**
   * Like {@link #markerPlaces} for so many effects, without asking the game how many: the map
   * shows every territory's effects at once.
   */
  List<Point> effectPlaces(final String territory, final int effects) {
    return Optional.ofNullable(places.markers(Marker.EFFECT).get(territory))
        .filter(points -> !points.isEmpty())
        .orElseGet(() -> sideBySide(middle(territory), Math.max(1, effects)));
  }

  Point markerPlace(final Game game, final Marker marker, final String territory) {
    return markerPlaces(game, marker, territory).getFirst();
  }

  /**
   * The files with the territory's units placed here, in this order; for none, unchanged, as
   * while place.txt does not read ({@link #placesUnread}): a save would replace its lines.
   */
  MapFiles withUnitPlaces(final String territory, final List<Point> points) {
    if (placesUnread(PLACEMENTS) || points.isEmpty() || points.equals(unitPlaces(territory))) {
      return this;
    }
    return withPlaces(
        places.withUnits(territory, Tuple.of(List.copyOf(points), overflowsToLeft(territory))));
  }

  /**
   * Whether the territory's stacks of units beyond its places go on to the left of the last place,
   * place.txt's overflowToLeft; to the right without.
   */
  boolean overflowsToLeft(final String territory) {
    return Optional.ofNullable(places.units().get(territory)).map(Tuple::getSecond).orElse(false);
  }

  /**
   * The files with the territory's extra units going on to the other side of its last place;
   * unchanged while place.txt does not read.
   */
  MapFiles withOverflowFlipped(final String territory) {
    if (placesUnread(PLACEMENTS) || !polygons.containsKey(territory)) {
      return this;
    }
    return withPlaces(
        places.withUnits(
            territory, Tuple.of(unitPlaces(territory), !overflowsToLeft(territory))));
  }

  /** How a territory's unit places are laid out afresh around its center. */
  enum UnitLayout {
    /** A clockwise spiral from 12:00 outward. */
    SQUEEZE,
    /** In rows from 6:00, ordered by {@code gridOrder}. */
    GRID
  }

  /**
   * The files with these territories' unit places laid out afresh, at most so many each, with the
   * overflow direction {@link #unitPlacesLaidOut} chose; a territory without outlines is skipped.
   * Unchanged while place.txt does not read.
   */
  MapFiles withUnitPlacesLaidOut(
      final UnitLayout layout, final int most, final Collection<String> territories) {
    return withUnitPlacesLaidOut(layout, most, territories, 0);
  }

  /**
   * As {@link #withUnitPlacesLaidOut(UnitLayout, int, Collection)}, each territory's center first
   * moved by up to so many pixels to where the layout gives it more places ({@link
   * #centerForMostPlaces}); 0 leaves the centers.
   */
  MapFiles withUnitPlacesLaidOut(
      final UnitLayout layout,
      final int most,
      final Collection<String> territories,
      final int moveCenters) {
    if (placesUnread(PLACEMENTS)) {
      return this;
    }
    Places laidOut = places;
    final Map<String, Point> moved = new LinkedHashMap<>(centers);
    for (final String territory : territories) {
      if (polygons.containsKey(territory)) {
        final Point center =
            moveCenters > 0
                ? centerForMostPlaces(layout, most, territory, moveCenters)
                : middle(territory);
        if (!center.equals(middle(territory))) {
          moved.put(territory, center);
        }
        laidOut =
            laidOut.withUnits(
                territory,
                unitPlacesLaidOut(layout, most, territory, center, roomOf(territory)));
      }
    }
    if (laidOut.equals(places) && moved.equals(centers)) {
      return this;
    }
    return new MapFiles(
        folder,
        polygons,
        // the same centers stay the same value: a save writes them when they are another
        moved.equals(centers) ? centers : Collections.unmodifiableMap(moved),
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        laidOut,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * Where the territory's center gives the layout the most places: the center, or a point up to
   * so many pixels from it, inside the territory and on no other territory inside it, eg an
   * island. More places wholly inside count first, then more places at all, then the nearer
   * point; the center stays unless another point is better. Each try is a layout of its own, so
   * the tries are few: a quarter of a place's step apart, or a multiple of it, at most about
   * {@value #CENTER_TRIES} to each side. That is the lattice the places off the grid lie on, so
   * the tries ask for the same squares and share the answers ({@link Room}). None for a territory
   * that has all the places wanted.
   */
  private Point centerForMostPlaces(
      final UnitLayout layout, final int most, final String territory, final int within) {
    final Point center = middle(territory);
    final Room room = roomOf(territory);
    final ToIntFunction<Point> score =
        tried -> {
          final List<Point> laidOut =
              unitPlacesLaidOut(layout, most, territory, tried, room).getFirst();
          return (int) laidOut.stream().filter(room::holds).count() * (most + 1) + laidOut.size();
        };
    final int full = Math.max(1, most) * (most + 2);
    int best = score.applyAsInt(center);
    if (best >= full) {
      return center;
    }
    final int quarterX = Math.max(1, (room.unit.width + 2 * UNIT_GUTTER) / 4);
    final int quarterY = Math.max(1, (room.unit.height + 2 * UNIT_GUTTER) / 4);
    final int stepX = quarterX * Math.max(1, within / (CENTER_TRIES * quarterX));
    final int stepY = quarterY * Math.max(1, within / (CENTER_TRIES * quarterY));
    final List<Point> tries = new ArrayList<>();
    for (int dx = -(within / stepX) * stepX; dx <= within; dx += stepX) {
      for (int dy = -(within / stepY) * stepY; dy <= within; dy += stepY) {
        final Point tried = new Point(center.x + dx, center.y + dy);
        if (dx * dx + dy * dy <= within * within
            && !tried.equals(center)
            && room.outlines.stream().anyMatch(o -> o.contains(tried))
            && room.others.stream().noneMatch(o -> o.contains(tried))) {
          tries.add(tried);
        }
      }
    }
    // the nearest first, so of two as good the nearer one is taken
    tries.sort(Comparator.comparingDouble(center::distanceSq));
    Point taken = center;
    for (final Point tried : tries) {
      final int places = score.applyAsInt(tried);
      if (places > best) {
        best = places;
        taken = tried;
      }
      if (best >= full) {
        break;
      }
    }
    return taken;
  }

  /**
   * Where a unit fits in a territory: its square wholly inside the outlines and on no other
   * territory there, as a sea's outline has no holes and the islands in it are other
   * territories' outlines; an outline around the territory, eg an island's sea zone, takes none
   * of its room. An answer is kept by the square's corner, as layouts around several centers ask
   * for the same squares.
   */
  private static final class Room {
    private final List<Polygon> outlines;
    // the outlines of the other territories whose bounds meet the territory's, none around it
    private final List<Polygon> others;
    private final Dimension unit;
    private final Map<Point, Boolean> known = new HashMap<>();

    private Room(final List<Polygon> outlines, final List<Polygon> others, final Dimension unit) {
      this.outlines = outlines;
      this.others = others;
      this.unit = unit;
    }

    boolean holds(final Point corner) {
      return known.computeIfAbsent(
          new Point(corner),
          c -> {
            final Rectangle square = new Rectangle(c, unit);
            return outlines.stream().anyMatch(o -> o.contains(square))
                && others.stream().noneMatch(o -> o.intersects(square));
          });
    }
  }

  private Room roomOf(final String territory) {
    final List<Polygon> outlines = polygons.getOrDefault(territory, List.of());
    final Rectangle bounds = boundsOf(outlines);
    return new Room(
        outlines,
        polygons.entrySet().stream()
            .filter(e -> !e.getKey().equals(territory))
            .flatMap(e -> e.getValue().stream())
            .filter(o -> o.getBounds().intersects(bounds))
            .filter(o -> outlines.stream().noneMatch(own -> isInside(own, o)))
            .toList(),
        unitSize());
  }

  /**
   * The territory's unit places as the layout orders them, at most so many, and whether its extra
   * units go to the left. The places lie on a grid of unit squares with a {@link #UNIT_GUTTER}
   * around each; a place fits when its unit square (not the gutter) is wholly inside the outlines.
   * The grid's square on the center holds none, so units leave the center free. The last place is
   * the end of the bottom row with more room beyond it, where the extra units go. If none fits,
   * the found places.
   */
  Tuple<List<Point>, Boolean> unitPlacesLaidOut(
      final UnitLayout layout, final int most, final String territory) {
    return unitPlacesLaidOut(layout, most, territory, middle(territory), roomOf(territory));
  }

  /**
   * How many of the places {@link #unitPlacesLaidOut(UnitLayout, int, String)} gives the territory
   * lie wholly inside it and on no other territory: the units it has room for, at most so many.
   */
  int unitPlacesInside(final UnitLayout layout, final int most, final String territory) {
    final Room room = roomOf(territory);
    return (int)
        unitPlacesLaidOut(layout, most, territory, middle(territory), room).getFirst().stream()
            .filter(room::holds)
            .count();
  }

  /** {@link #unitPlacesLaidOut(UnitLayout, int, String)} around this point as the center. */
  private Tuple<List<Point>, Boolean> unitPlacesLaidOut(
      final UnitLayout layout,
      final int most,
      final String territory,
      final Point middle,
      final Room room) {
    final List<Polygon> outlines = polygons.getOrDefault(territory, List.of());
    final Dimension unit = unitSize();
    final boolean toLeftNow = overflowsToLeft(territory);
    if (outlines.isEmpty()) {
      return Tuple.of(unitPlaces(territory), toLeftNow);
    }
    final Rectangle bounds =
        outlines.stream().map(Polygon::getBounds).reduce(Rectangle::union).orElseThrow();
    final int width = Math.max(1, unit.width);
    final int height = Math.max(1, unit.height);
    final int stepX = width + 2 * UNIT_GUTTER;
    final int stepY = height + 2 * UNIT_GUTTER;
    // the corner of the center's square (0,0)
    final int left = middle.x - stepX / 2;
    final int top = middle.y - stepY / 2;
    final Function<Point, Point> place =
        cell -> new Point(left + cell.x * stepX + UNIT_GUTTER, top + cell.y * stepY + UNIT_GUTTER);
    final Predicate<Point> fits = cell -> room.holds(place.apply(cell));
    // how many squares the grid reaches from the center's square to each side of the bounds
    final int toLeft = Math.max(0, Math.ceilDiv(left - bounds.x, stepX));
    final int toRight = Math.max(0, Math.ceilDiv(bounds.x + bounds.width - left - stepX, stepX));
    final int up = Math.max(0, Math.ceilDiv(top - bounds.y, stepY));
    final int down = Math.max(0, Math.ceilDiv(bounds.y + bounds.height - top - stepY, stepY));
    final List<Point> cells =
        layout == UnitLayout.SQUEEZE
            ? spiralOrder(Math.max(Math.max(toLeft, toRight), Math.max(up, down)))
            : gridOrder(toLeft, toRight, up, down);
    final List<Point> kept =
        new ArrayList<>(cells.stream().filter(fits).limit(Math.max(1, most)).toList());
    // where the grid leaves room unused, eg in a narrow or slanted shape: places off the grid
    final List<Point> offGrid =
        placesOffGrid(
            territory,
            room,
            place.apply(new Point()),
            kept.stream().map(place).toList(),
            Math.max(1, most) - kept.size());
    if (kept.isEmpty()) {
      if (!offGrid.isEmpty()) {
        return Tuple.of(offGrid, toLeftNow);
      }
      final List<Point> found = placesInside(outlines, centers.get(territory), unit);
      return Tuple.of(found.subList(0, Math.min(found.size(), Math.max(1, most))), toLeftNow);
    }
    final int bottom = kept.stream().mapToInt(cell -> cell.y).max().orElseThrow();
    final List<Point> bottomRow = kept.stream().filter(cell -> cell.y == bottom).toList();
    final Point leftEnd = bottomRow.stream().min(Comparator.comparingInt(c -> c.x)).orElseThrow();
    final Point rightEnd = bottomRow.stream().max(Comparator.comparingInt(c -> c.x)).orElseThrow();
    final boolean overflowToLeft = roomBeyond(leftEnd, -1, fits) > roomBeyond(rightEnd, 1, fits);
    final Point last = overflowToLeft ? leftEnd : rightEnd;
    kept.remove(last);
    // the grid's places, then those off it, then the place the extra units go on from
    final List<Point> laidOut = new ArrayList<>(kept.stream().map(place).toList());
    laidOut.addAll(offGrid);
    laidOut.add(place.apply(last));
    return Tuple.of(List.copyOf(laidOut), overflowToLeft);
  }

  /**
   * Up to so many more places for the territory's units, off the layout's grid, nearest the
   * center first: positions a quarter step apart whose unit square is wholly inside the outlines,
   * on no other territory, off the center's square and {@link #UNIT_GUTTER} px from every other
   * place. If the territory then has fewer than {@value #FEW_PLACES} places, also squares that
   * stick out over its border, with most of the square inside and off the center's square: first
   * those on no other territory's center or set unit places, then, if still too few, any.
   *
   * @param centerSquare the place of the grid's square on the center, which stays free
   * @param taken the places the grid gave
   */
  private List<Point> placesOffGrid(
      final String territory,
      final Room room,
      final Point centerSquare,
      final List<Point> taken,
      final int most) {
    final List<Polygon> outlines = polygons.getOrDefault(territory, List.of());
    final Dimension unit = unitSize();
    final Rectangle bounds =
        outlines.stream().map(Polygon::getBounds).reduce(Rectangle::union).orElseThrow();
    final int stepX = Math.max(1, (unit.width + 2 * UNIT_GUTTER) / 4);
    final int stepY = Math.max(1, (unit.height + 2 * UNIT_GUTTER) / 4);
    final int columns = bounds.width / stepX + 2;
    final int rows = bounds.height / stepY + 2;
    if (most <= 0 || (long) columns * rows > MOST_OFF_GRID) {
      return List.of();
    }
    final Rectangle center = new Rectangle(centerSquare, unit);
    final Point middle = new Point((int) center.getCenterX(), (int) center.getCenterY());
    final List<Point> candidates = new ArrayList<>();
    // on the grid's own lines, so a place beside a grid place can stand right at its gutter
    for (int x = centerSquare.x - Math.ceilDiv(centerSquare.x - bounds.x + unit.width, stepX) * stepX;
        x < bounds.x + bounds.width;
        x += stepX) {
      for (int y =
              centerSquare.y - Math.ceilDiv(centerSquare.y - bounds.y + unit.height, stepY) * stepY;
          y < bounds.y + bounds.height;
          y += stepY) {
        candidates.add(new Point(x, y));
      }
    }
    candidates.sort(
        Comparator.comparingDouble(
            p -> middle.distanceSq(p.x + unit.width / 2.0, p.y + unit.height / 2.0)));
    final List<Rectangle> placed =
        new ArrayList<>(taken.stream().map(p -> new Rectangle(p, unit)).toList());
    final List<Point> added = new ArrayList<>();
    final Predicate<Rectangle> apart =
        square -> {
          final Rectangle grown = new Rectangle(square);
          grown.grow(UNIT_GUTTER, UNIT_GUTTER);
          return placed.stream().noneMatch(grown::intersects);
        };
    final Predicate<Rectangle> inside =
        square -> !square.intersects(center) && room.holds(square.getLocation());
    // most of the square inside: its middle and at least 6 of 9 points spread over it
    final Predicate<Rectangle> mostlyInside =
        square ->
            !square.intersects(center)
                && outlines.stream()
                    .anyMatch(o -> o.contains(square.getCenterX(), square.getCenterY()))
                && IntStream.range(0, 9)
                        .filter(
                            i ->
                                outlines.stream()
                                    .anyMatch(
                                        o ->
                                            o.contains(
                                                square.x + square.width * (1 + 2 * (i % 3)) / 6.0,
                                                square.y + square.height * (1 + 2 * (i / 3)) / 6.0)))
                        .count()
                    >= 6;
    final List<Rectangle> othersOwn = new ArrayList<>();
    final Predicate<Rectangle> offOthers =
        square -> othersOwn.stream().noneMatch(square::intersects);
    final List<Predicate<Rectangle>> rules =
        List.of(inside, mostlyInside.and(offOthers), mostlyInside);
    for (int rule = 0; rule < rules.size(); rule++) {
      // squares that stick out only for a territory that would have too few places
      final int wanted = rule == 0 ? most : Math.min(most, FEW_PLACES - taken.size());
      if (rule == 1 && added.size() < wanted) {
        // only now, as few territories need them and a map has thousands
        centers.forEach(
            (name, point) -> {
              if (!name.equals(territory)) {
                othersOwn.add(new Rectangle(point.x, point.y, 1, 1));
              }
            });
        places
            .units()
            .forEach(
                (name, set) -> {
                  if (!name.equals(territory)) {
                    set.getFirst().forEach(p -> othersOwn.add(new Rectangle(p, unit)));
                  }
                });
      }
      for (final Point candidate : candidates) {
        if (added.size() >= wanted) {
          break;
        }
        final Rectangle square = new Rectangle(candidate, unit);
        if (rules.get(rule).test(square) && apart.test(square)) {
          placed.add(square);
          added.add(candidate);
        }
      }
    }
    return List.copyOf(added);
  }

  /** The free squares inside the outlines on from this end of its row, one after another. */
  private static int roomBeyond(final Point end, final int dx, final Predicate<Point> fits) {
    int free = 0;
    // the outlines end, so the row of fitting squares does
    for (Point next = new Point(end.x + dx, end.y); fits.test(next); next.translate(dx, 0)) {
      free++;
    }
    return free;
  }

  /**
   * Squeeze's order of grid squares (x right, y down, the center's square 0,0 left out): ring by
   * ring outward, each clockwise from 12:00.
   */
  private static List<Point> spiralOrder(final int rings) {
    final List<Point> cells = new ArrayList<>();
    for (int k = 1; k <= rings; k++) {
      for (int x = 0; x <= k; x++) {
        cells.add(new Point(x, -k));
      }
      for (int y = -k + 1; y <= k; y++) {
        cells.add(new Point(k, y));
      }
      for (int x = k - 1; x >= -k; x--) {
        cells.add(new Point(x, k));
      }
      for (int y = k - 1; y >= -k; y--) {
        cells.add(new Point(-k, y));
      }
      for (int x = -k + 1; x < 0; x++) {
        cells.add(new Point(x, -k));
      }
    }
    return cells;
  }

  /**
   * Grid's order of grid squares (x right, y down, the center's square 0,0 left out), the one place
   * that says it. The first row is the one below the center, from 6:00 outward, left first, so
   * left to right it reads 4 2 1 3 5; then the rows further below, then the center's row, then the
   * rows above, nearest first; those each left to right.
   */
  private static List<Point> gridOrder(
      final int toLeft, final int toRight, final int up, final int down) {
    final List<Point> cells = new ArrayList<>();
    if (down > 0) {
      for (int x = 0; x <= Math.max(toLeft, toRight); x++) {
        if (x > 0 && x <= toLeft) {
          cells.add(new Point(-x, 1));
        }
        if (x <= toRight) {
          cells.add(new Point(x, 1));
        }
      }
    }
    final List<Integer> rows = new ArrayList<>();
    IntStream.rangeClosed(2, down).forEach(rows::add);
    rows.add(0);
    IntStream.rangeClosed(1, up).forEach(y -> rows.add(-y));
    for (final int y : rows) {
      for (int x = -toLeft; x <= toRight; x++) {
        if (x != 0 || y != 0) {
          cells.add(new Point(x, y));
        }
      }
    }
    return cells;
  }

  /**
   * The files with the marker's point of this number (0 but for effects) at the point given;
   * unchanged while the marker's file does not read.
   */
  MapFiles withMarkerPlace(
      final Game game,
      final Marker marker,
      final String territory,
      final int index,
      final Point point) {
    if (placesUnread(marker.file)) {
      return this;
    }
    final List<Point> before = markerPlaces(game, marker, territory);
    final List<Point> moved = new ArrayList<>(before);
    while (moved.size() <= index) {
      moved.add(moved.getLast());
    }
    moved.set(index, point);
    return moved.equals(before)
        ? this
        : withPlaces(places.withMarker(marker, territory, List.copyOf(moved)));
  }

  /**
   * The files without the place set for the territory's marker, so it is found again, as {@link
   * #withPlacesFoundAgain} does for all of a territory's; unchanged while the marker's file does
   * not read.
   */
  MapFiles withMarkerPlaceFoundAgain(final Marker marker, final String territory) {
    if (placesUnread(marker.file) || !places.markers(marker).containsKey(territory)) {
      return this;
    }
    final Map<String, List<Point>> kept = new LinkedHashMap<>(places.markers(marker));
    kept.remove(territory);
    final Map<Marker, Map<String, List<Point>>> changed = new EnumMap<>(Marker.class);
    changed.putAll(places.markers());
    changed.put(marker, Collections.unmodifiableMap(kept));
    return withPlaces(
        new Places(places.units(), Map.copyOf(changed), places.decorations(), places.unread()));
  }

  /** The files with the territory's places found again; unchanged if they are the found ones. */
  MapFiles withPlacesFoundAgain(final String territory) {
    final Places found = places.without(List.of(territory));
    return found.equals(places) ? this : withPlaces(found);
  }

  /**
   * The territories on the map without a line in place.txt: the game starts only with unit places
   * for every territory. None while the file does not read ({@link #placesUnread}): its lines are
   * not known, and places set here would replace them.
   */
  List<String> withoutUnitPlaces() {
    return placesUnread(PLACEMENTS)
        ? List.of()
        : polygons.keySet().stream().filter(t -> !places.units().containsKey(t)).toList();
  }

  /**
   * The territories on the map the game draws the marker for that have no line in its file; none
   * while the file does not read.
   *
   * @param game asked about every territory: for many, give {@link
   *     MapXml#withTerritoryAttachmentsOnly}
   */
  List<String> withoutMarkerPlace(final Game game, final Marker marker) {
    if (placesUnread(marker.file)) {
      return List.of();
    }
    final Map<String, List<Point>> placed = places.markers(marker);
    return polygons.keySet().stream()
        .filter(t -> placed.getOrDefault(t, List.of()).isEmpty() && draws(game, marker, t))
        .toList();
  }

  /**
   * Whether the game draws the marker for the territory: as {@link Marker#isOn} says, and a sea
   * zone's value as well where the game draws it (TerritoryNameDrawable): with
   * map.showSeaZoneNames, or along with the zone's comment, eg a convoy center's.
   */
  boolean draws(final Game game, final Marker marker, final String territory) {
    if (marker == Marker.VALUE && MapXml.isWater(game, territory)) {
      return MapXml.production(game, territory) > 0
          && (shows(MapData.PROPERTY_MAP_SHOWSEAZONENAMES, false)
              || (shows(MapData.PROPERTY_MAP_SHOWCOMMENTS, true)
                  && Marker.COMMENT.isOn(game, territory)));
    }
    return marker.isOn(game, territory);
  }

  /** Whether the place file of this name is there but does not read, eg for a name twice. */
  boolean placesUnread(final String fileName) {
    return places.unread().contains(fileName);
  }

  /**
   * How many territories miss their line in the place file of this name, place.txt or a marker's;
   * 0 for another file.
   */
  int missingPlaces(final Game game, final String fileName) {
    return PLACEMENTS.equals(fileName)
        ? withoutUnitPlaces().size()
        : Stream.of(Marker.values())
            .filter(marker -> marker.file.equals(fileName))
            .mapToInt(marker -> withoutMarkerPlace(game, marker).size())
            .sum();
  }

  /**
   * The files with the found unit places set for each territory that has none in place.txt, so a
   * save writes them; places there stay. Unchanged when none is missing.
   */
  MapFiles withMissingUnitPlaces() {
    Places filled = places;
    for (final String territory : withoutUnitPlaces()) {
      filled = filled.withUnits(territory, Tuple.of(unitPlaces(territory), Boolean.FALSE));
    }
    return filled == places ? this : withPlaces(filled);
  }

  /** As {@link #withMissingUnitPlaces} for the marker, where the game draws it. */
  MapFiles withMissingMarkerPlaces(final Game game, final Marker marker) {
    Places filled = places;
    for (final String territory : withoutMarkerPlace(game, marker)) {
      filled = filled.withMarker(marker, territory, foundMarkers(game, marker, territory));
    }
    return filled == places ? this : withPlaces(filled);
  }

  /**
   * The files with the other territory's outlines added to the keeper's, which keeps its center
   * and places; the other goes with its center, places and texture.
   */
  MapFiles withMerged(final String keeper, final String other) {
    final List<Polygon> outlines = new ArrayList<>(polygons.getOrDefault(keeper, List.of()));
    outlines.addAll(polygons.getOrDefault(other, List.of()));
    return withOutlines(keeper, outlines)
        .withoutTerritory(other)
        .withPlaces(places.without(List.of(other)));
  }

  /** The area inside the territory's outlines in square pixels; 0 without an outline. */
  long area(final String territory) {
    double area = 0;
    for (final Polygon outline : polygons.getOrDefault(territory, List.of())) {
      double twice = 0;
      for (int i = 0; i < outline.npoints; i++) {
        final int next = (i + 1) % outline.npoints;
        twice +=
            (double) outline.xpoints[i] * outline.ypoints[next]
                - (double) outline.xpoints[next] * outline.ypoints[i];
      }
      area += Math.abs(twice) / 2;
    }
    return Math.round(area);
  }

  /**
   * The files with the misc folder's picture drawn at these top left corners; none takes it off the
   * map.
   */
  MapFiles withDecorations(final String picture, final List<Point> points) {
    return points.equals(places.decorations().getOrDefault(picture, List.of()))
        ? this
        : withPlaces(places.withDecorations(picture, points));
  }

  /** The pictures in the map's misc folder that decorations can show, by file name. */
  List<String> miscPictures() {
    final Optional<Path> misc = miscFolder().filter(Files::isDirectory);
    if (misc.isEmpty()) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(misc.get())) {
      return files
          .map(file -> file.getFileName().toString())
          .filter(name -> name.toLowerCase(Locale.ROOT).matches(".*\\.(png|gif|jpg|jpeg)"))
          .sorted()
          .toList();
    } catch (final IOException e) {
      log.info("Could not list the pictures in {}", misc.get(), e);
      return List.of();
    }
  }

  /** The map's misc folder, where the game finds the decorations' pictures. */
  Optional<Path> miscFolder() {
    return folder.map(f -> f.resolve("misc"));
  }

  /**
   * The files with the places as the folder's files have them now, eg changed by hand or with
   * another program while the map is open; a territory renamed since the last save keeps its
   * line's places under its new name. Unchanged when they are the places here, or without a
   * folder.
   *
   * @param saved the files as last saved
   */
  MapFiles withPlacesReloaded(final MapFiles saved) {
    if (folder.isEmpty()) {
      return this;
    }
    Places read = Places.read(folder.get());
    for (final Map.Entry<String, String> name : savedNames(saved).entrySet()) {
      if (!name.getKey().equals(name.getValue())) {
        read = read.renamed(name.getValue(), name.getKey());
      }
    }
    return read.equals(places) ? this : withPlaces(read);
  }

  MapFiles withPlaces(final Places changed) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        changed,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** The size of a unit on the map as the game draws it: units.width and height by units.scale. */
  Dimension unitSize() {
    final int size = UNIT_ICON_SIZE;
    final double scale = unitScale();
    return new Dimension(
        (int) (scale * intProperty(MapData.PROPERTY_UNITS_WIDTH).orElse(size)),
        (int) Math.round(scale * intProperty(MapData.PROPERTY_UNITS_HEIGHT).orElse(size)));
  }

  /** How much bigger or smaller than their pictures the game draws units: units.scale, else 1. */
  double unitScale() {
    try {
      return Double.parseDouble(properties.getProperty(MapData.PROPERTY_UNITS_SCALE, "1"));
    } catch (final NumberFormatException e) {
      // the game takes such a map's units at their size too
      return 1;
    }
  }

  /**
   * The size the map's unit pictures are made for, map.properties units.width and height (48
   * without); the game draws each picture at its own size by units.scale.
   */
  Dimension unitPictureSize() {
    final int size = UNIT_ICON_SIZE;
    return new Dimension(
        intProperty(MapData.PROPERTY_UNITS_WIDTH).filter(width -> width > 0).orElse(size),
        intProperty(MapData.PROPERTY_UNITS_HEIGHT).filter(height -> height > 0).orElse(size));
  }

  /**
   * The marker's place as the map maker finds it, eg the name above the units at the center; where
   * the game falls back on the center, the center.
   */
  private Point foundMarker(final Game game, final Marker marker, final String territory) {
    final Point middle = middle(territory);
    return switch (marker) {
      // the game draws the flag and the marker from their top left corner, else from the center:
      // the place so that the map's own flag, or the game's, is centered there
      case CAPITAL -> {
        final Dimension flag =
            markerPictureSize(game, marker, territory)
                .orElse(new Dimension(CAPITAL_FLAG_SIZE, CAPITAL_FLAG_SIZE));
        yield new Point(middle.x - flag.width / 2, middle.y - flag.height / 2);
      }
      // right of the units around the center
      case VICTORY_CITY -> {
        final Dimension vc =
            markerPictureSize(game, marker, territory)
                .orElse(new Dimension(VICTORY_CITY_SIZE, VICTORY_CITY_SIZE));
        yield new Point(
            middle.x + UNIT_ICON_SIZE / 2 + 2, middle.y - vc.height / 2);
      }
      case BLOCKADE, CONVOY, KAMIKAZE, EFFECT -> middle;
      case NAME, VALUE, COMMENT -> {
        final FontMetrics font = fontMetrics();
        final Optional<Point> namePlace =
            Optional.ofNullable(places.markers(Marker.NAME).get(territory)).map(List::getFirst);
        if (marker == Marker.COMMENT && namePlace.isPresent()) {
          // the game draws the comment a line above the name it places
          yield new Point(namePlace.get().x, namePlace.get().y - font.getHeight());
        }
        // the game draws a text from its left end, on its baseline or, set so, below its top
        final int top =
            Boolean.parseBoolean(properties.getProperty(MapData.PROPERTY_MAP_DRAWNAMESFROMTOPLEFT))
                ? font.getHeight()
                : 0;
        final Point baseline = nameBaseline(territory, font);
        final String text =
            marker == Marker.VALUE ? String.valueOf(MapXml.production(game, territory)) : territory;
        // the value a line below the name, a comment a line above it
        final int below =
            switch (marker) {
              case VALUE -> font.getHeight();
              case COMMENT -> -font.getHeight();
              default -> 0;
            };
        yield new Point(baseline.x - font.stringWidth(text) / 2, baseline.y + below - top);
      }
    };
  }

  /**
   * The middle of what the game draws at the marker's place ({@link #markerDrawn}): the middle
   * of the name's text, of the PU picture, of the capital's flag, so a mark on it is where the
   * map maker sees the thing in the game.
   */
  Point markerMiddle(
      final Game game, final Marker marker, final String territory, final Point place) {
    final Rectangle drawn = markerDrawn(game, marker, territory, place);
    return new Point(drawn.x + drawn.width / 2, drawn.y + drawn.height / 2);
  }

  /**
   * What the game draws at the marker's place, as a rectangle on the map, as TripleA's drawables
   * draw it: a name or comment from its left end on the baseline at the place, or a font's height
   * lower with map.drawNamesFromTopLeft (TerritoryNameDrawable); a value as its PU picture with
   * its top left at the place where the map has one in PUs/, else as text like the name; the
   * capital's large flag, the victory city's, blockade's and kamikaze marker's picture and a
   * convoy flag each with its top left at the place (IDrawable.drawImage); an effect's picture
   * likewise. A picture the map lacks is as big as the game's own.
   */
  Rectangle markerDrawn(
      final Game game, final Marker marker, final String territory, final Point place) {
    final FontMetrics font = NameMetrics.FONT;
    final boolean fromTopLeft =
        Boolean.parseBoolean(properties.getProperty(MapData.PROPERTY_MAP_DRAWNAMESFROMTOPLEFT));
    // a text's baseline: at the place, or a font's height below it from the top left
    final int baseline = place.y + (fromTopLeft ? font.getHeight() : 0);
    final Optional<Dimension> picture = markerPictureSize(game, marker, territory);
    return switch (marker) {
      case NAME, COMMENT -> textDrawn(territory, place.x, baseline, font);
      // a picture is not drawn like a text (TerritoryNameDrawable.draw): from the top left its top
      // left is at the place, else its bottom left, where a text's baseline would be
      case VALUE ->
          picture
              .map(
                  size ->
                      new Rectangle(
                          place.x,
                          fromTopLeft ? place.y : place.y - size.height,
                          size.width,
                          size.height))
              .orElseGet(
                  () ->
                      textDrawn(
                          String.valueOf(MapXml.production(game, territory)),
                          place.x,
                          baseline,
                          font));
      case CAPITAL ->
          new Rectangle(
              place, picture.orElse(new Dimension(CAPITAL_FLAG_SIZE, CAPITAL_FLAG_SIZE)));
      case VICTORY_CITY ->
          new Rectangle(
              place, picture.orElse(new Dimension(VICTORY_CITY_SIZE, VICTORY_CITY_SIZE)));
      case BLOCKADE, CONVOY, KAMIKAZE, EFFECT ->
          new Rectangle(place, picture.orElse(new Dimension(EFFECT_SPACING, EFFECT_SPACING)));
    };
  }

  private static Rectangle textDrawn(
      final String text, final int left, final int baseline, final FontMetrics font) {
    return new Rectangle(
        left, baseline - font.getAscent(), font.stringWidth(text), font.getAscent() + font.getDescent());
  }

  /**
   * The picture the game draws for the marker, as the game finds it: the capital's owner's large
   * flag, the PU picture of the territory's value (PUs/3.png), misc/vc.png, misc/blockade.png, a
   * convoy zone's owner's flag (ConvoyZoneDrawable: the "_convoy" one with
   * map.useNation_convoyFlags, else the nation's own), a kamikaze zone's owner's faded flag
   * (KamikazeZoneDrawable), for a zone nobody owns the flag of the game's Neutral; empty for a
   * text or a picture the map lacks that the game has none of either.
   */
  Optional<URL> markerPicture(final Game game, final Marker marker, final String territory) {
    return switch (marker) {
      case CAPITAL ->
          MapXml.capitalOf(game, territory)
              .flatMap(nation -> folder.flatMap(f -> MapFolder.flag(f, nation, "_large")));
      case CONVOY ->
          zoneFlag(
              MapXml.owner(game, territory),
              shows(MapData.PROPERTY_MAP_USENATION_CONVOYFLAGS, false) ? "_convoy" : "");
      case KAMIKAZE -> zoneFlag(kamikazeOwner(game, territory), "_fade");
      case VALUE ->
          folder
              .map(f -> f.resolve("PUs").resolve(MapXml.production(game, territory) + ".png"))
              .filter(Files::isRegularFile)
              .flatMap(MapFiles::urlOf);
      case VICTORY_CITY -> miscPicture("vc.png");
      case BLOCKADE -> miscPicture("blockade.png");
      case NAME, COMMENT, EFFECT -> Optional.empty();
    };
  }

  // a sea zone's owner's flag of this ending; nobody's zone is the game's Neutral's
  private Optional<URL> zoneFlag(final Optional<String> owner, final String ending) {
    final String nation = owner.orElse(Constants.PLAYER_NAME_NEUTRAL);
    return folder.flatMap(f -> MapFolder.flag(f, nation, ending));
  }

  /**
   * Whose flag marks the kamikaze zone, as KamikazeZoneDrawable takes it: the owner's where the
   * game option says the current owner makes the attacks, else the original owner's, at the
   * start the owner unless the attachment names another.
   */
  private static Optional<String> kamikazeOwner(final Game game, final String territory) {
    final Optional<String> owner = MapXml.owner(game, territory);
    final boolean byCurrentOwner =
        MapXml.properties(game).stream()
            .filter(
                p ->
                    Constants.KAMIKAZE_SUICIDE_ATTACKS_DONE_BY_CURRENT_TERRITORY_OWNER.equals(
                        p.getName()))
            .anyMatch(p -> Boolean.parseBoolean(GameRulesXml.value(p).strip()));
    return byCurrentOwner
        ? owner
        : MapXml.option(game, Constants.TERRITORY_ATTACHMENT_NAME, territory, "originalOwner")
            .or(() -> owner);
  }

  // the map's picture in misc/, else the game's own of that name
  private Optional<URL> miscPicture(final String name) {
    return miscFolder()
        .map(misc -> misc.resolve(name))
        .filter(Files::isRegularFile)
        .flatMap(MapFiles::urlOf)
        .or(() -> MapFolder.engineAsset("misc", name));
  }

  private static Optional<URL> urlOf(final Path file) {
    try {
      return Optional.of(file.toUri().toURL());
    } catch (final java.net.MalformedURLException e) {
      return Optional.empty();
    }
  }

  private Optional<Dimension> markerPictureSize(
      final Game game, final Marker marker, final String territory) {
    return markerPicture(game, marker, territory).flatMap(MapFiles::pictureSize);
  }

  // the sizes of the pictures the game draws, each read once: every mark on the map asks
  private static final Map<String, Optional<Dimension>> PICTURE_SIZES = new ConcurrentHashMap<>();

  private static Optional<Dimension> pictureSize(final URL picture) {
    return PICTURE_SIZES.computeIfAbsent(
        picture.toString(),
        key -> {
          try {
            final BufferedImage read = ImageIO.read(picture);
            return Optional.ofNullable(read).map(i -> new Dimension(i.getWidth(), i.getHeight()));
          } catch (final IOException e) {
            return Optional.empty();
          }
        });
  }

  /**
   * Where the game draws the marker for the territory: its place from the marker's file, else as
   * TripleA falls back (MapData, TerritoryNameDrawable): a name centered in the territory's
   * bounds, its value centered under the name, a capital, victory city, blockade, convoy or
   * kamikaze marker with its top left at the center; a comment, nowhere.
   */
  Optional<Point> gameMarkerPlace(final Game game, final Marker marker, final String territory) {
    final Optional<Point> own =
        Optional.ofNullable(places.markers(marker).get(territory))
            .filter(points -> !points.isEmpty())
            .map(List::getFirst);
    if (own.isPresent()) {
      return own;
    }
    final FontMetrics font = NameMetrics.FONT;
    final Rectangle bounds = boundsOf(polygons.getOrDefault(territory, List.of()));
    final boolean fromTopLeft =
        Boolean.parseBoolean(properties.getProperty(MapData.PROPERTY_MAP_DRAWNAMESFROMTOPLEFT));
    return switch (marker) {
      case NAME ->
          Optional.of(
              new Point(
                  bounds.x + bounds.width / 2 - font.stringWidth(territory) / 2,
                  bounds.y + bounds.height / 2 + font.getAscent() / 2
                      - (fromTopLeft ? font.getHeight() : 0)));
      case VALUE ->
          gameMarkerPlace(game, Marker.NAME, territory)
              .map(
                  name ->
                      new Point(
                          name.x
                              + (font.stringWidth(territory) >> 1)
                              - (font.stringWidth(String.valueOf(MapXml.production(game, territory)))
                                  >> 1),
                          name.y + font.getLeading() + font.getAscent()));
      case CAPITAL, VICTORY_CITY, BLOCKADE, CONVOY, KAMIKAZE, EFFECT ->
          Optional.of(middle(territory));
      case COMMENT -> Optional.empty();
    };
  }

  /**
   * Where the game draws the count of a stack of units, from the unit's place: map.properties
   * units.counter.offset.width and height, else a quarter of the unit width in and the unit
   * height down (MapData); the number's baseline starts there.
   */
  Point unitCounterOffset() {
    final int width =
        intProperty(MapData.PROPERTY_UNITS_WIDTH).orElse(UNIT_ICON_SIZE);
    final int height =
        intProperty(MapData.PROPERTY_UNITS_HEIGHT).orElse(UNIT_ICON_SIZE);
    return new Point(
        intProperty(MapData.PROPERTY_UNITS_COUNTER_OFFSET_WIDTH).orElse(width / 4),
        intProperty(MapData.PROPERTY_UNITS_COUNTER_OFFSET_HEIGHT).orElse(height));
  }

  /** Whether the game shows the kind of marker, as map.properties says, eg map.showResources. */
  boolean shows(final String property, final boolean fallback) {
    return Boolean.parseBoolean(
        properties.getProperty(property, String.valueOf(fallback)).strip());
  }

  // made once, as the map asks for every text marker it paints
  private static final class NameMetrics {
    private static final FontMetrics FONT = fontMetrics();
  }

  private static FontMetrics fontMetrics() {
    final Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
    try {
      return g.getFontMetrics(NAME_FONT);
    } finally {
      g.dispose();
    }
  }

  /**
   * The middle of the territory's name on its baseline: two lines above the units around the
   * center, room for the value below; at the center when that is outside the territory.
   */
  private Point nameBaseline(final String territory, final FontMetrics font) {
    final Point middle = middle(territory);
    final Point above =
        new Point(
            middle.x,
            middle.y
                - UNIT_ICON_SIZE / 2
                - font.getDescent()
                - font.getHeight());
    final Point textMiddle = new Point(above.x, above.y - font.getAscent() / 2);
    return polygons.get(territory).stream().anyMatch(outline -> outline.contains(textMiddle))
        ? above
        : new Point(middle.x, middle.y + font.getAscent() / 2);
  }

  /** The territory's center, else the middle of its outlines. */
  private Point middle(final String territory) {
    return Optional.ofNullable(centers.get(territory))
        .orElseGet(
            () -> {
              final Rectangle bounds =
                  polygons.get(territory).stream()
                      .map(Polygon::getBounds)
                      .reduce(Rectangle::union)
                      .orElseGet(Rectangle::new);
              return new Point((int) bounds.getCenterX(), (int) bounds.getCenterY());
            });
  }

  /**
   * Places for unit stacks inside the outlines: the top left corners of unit-sized squares on a
   * grid that lie wholly inside, nearest to the center first; the center alone if none fits.
   */
  private static List<Point> placesInside(
      final List<Polygon> outlines, @Nullable final Point center, final Dimension unit) {
    final List<Point> inside = squaresInside(outlines, center, unit);
    if (!inside.isEmpty()) {
      return inside;
    }
    final Rectangle bounds =
        outlines.stream()
            .map(Polygon::getBounds)
            .reduce(Rectangle::union)
            .orElseGet(Rectangle::new);
    final Point middle =
        Optional.ofNullable(center)
            .orElseGet(() -> new Point((int) bounds.getCenterX(), (int) bounds.getCenterY()));
    return List.of(
        new Point(
            middle.x - Math.max(1, unit.width) / 2, middle.y - Math.max(1, unit.height) / 2));
  }

  /** As {@link #placesInside}, none when no unit square fits. */
  private static List<Point> squaresInside(
      final List<Polygon> outlines, @Nullable final Point center, final Dimension unit) {
    // from the outlines' own bounds: an empty Rectangle would add the map's origin to them
    final Rectangle bounds =
        outlines.stream()
            .map(Polygon::getBounds)
            .reduce(Rectangle::union)
            .orElseGet(Rectangle::new);
    final Point middle =
        Optional.ofNullable(center)
            .orElseGet(() -> new Point((int) bounds.getCenterX(), (int) bounds.getCenterY()));
    final int width = Math.max(1, unit.width);
    final int height = Math.max(1, unit.height);
    // the grid runs through the center, so the first place sits on it where it fits
    final int startX =
        middle.x - width / 2 - Math.floorDiv(middle.x - width / 2 - bounds.x, width) * width;
    final int startY =
        middle.y - height / 2 - Math.floorDiv(middle.y - height / 2 - bounds.y, height) * height;
    final List<Point> places = new ArrayList<>();
    for (int x = startX; x + width <= bounds.x + bounds.width; x += width) {
      for (int y = startY; y + height <= bounds.y + bounds.height; y += height) {
        final Rectangle square = new Rectangle(x, y, width, height);
        if (outlines.stream().anyMatch(outline -> outline.contains(square))) {
          places.add(new Point(x, y));
        }
      }
    }
    places.sort(
        Comparator.comparingDouble(
            p -> p.distance(middle.x - width / 2.0, middle.y - height / 2.0)));
    return List.copyOf(places.subList(0, Math.min(places.size(), MAX_PLACES)));
  }

  /**
   * How many unit stacks fit side by side wholly inside each of these territories at the units'
   * size now, at most {@value #MAX_PLACES}; 0 where not even one does. Territories without
   * outlines are left out.
   */
  Map<String, Integer> unitRoom(final Collection<String> territories) {
    final Dimension unit = unitSize();
    final Map<String, Integer> room = new HashMap<>();
    for (final String territory : territories) {
      final List<Polygon> outlines = polygons.get(territory);
      if (outlines != null) {
        room.put(territory, squaresInside(outlines, centers.get(territory), unit).size());
      }
    }
    return Map.copyOf(room);
  }

  /**
   * Writes map.properties into the map's folder key by key: an entry that differs from the last
   * save gets its value in its line, a new one is added at the end, one that is gone loses its
   * line. Comments, the order and every other line stay as they are in the file, also what was
   * changed there by hand meanwhile ({@link MapTexts#withEntries}, which writes the entries anew
   * rather than lose one, should the file not read as meant after the change).
   *
   * @param before the entries as last saved; none for a map saved for the first time
   */
  void writeProperties(final Properties before) throws IOException {
    if (folder.isEmpty()) {
      return;
    }
    final Path file = folder.get().resolve(MAP_PROPERTIES);
    // a new file starts with a line, as a map without settings yet still gets its file
    final String text =
        Files.exists(file) ? MapFolder.readText(file) : "# Written by Eddie's Map Editor\n";
    final Properties inFile = new Properties();
    try {
      inFile.load(new StringReader(text));
    } catch (final IllegalArgumentException e) {
      // a file the game cannot read either, eg a broken unicode escape: every change is written
      inFile.clear();
    }
    // sorted, so new entries come in the same order each time
    final Map<String, String> changed = new TreeMap<>();
    for (final String key : properties.stringPropertyNames()) {
      final String value = properties.getProperty(key);
      if (!key.startsWith(FILES_OF)
          && !value.equals(before.getProperty(key))
          && !value.equals(inFile.getProperty(key))) {
        changed.put(key, value);
      }
    }
    final String written =
        MapTexts.withEntries(
            text,
            changed,
            before.stringPropertyNames().stream()
                .filter(k -> !properties.containsKey(k) && !k.startsWith(FILES_OF))
                .toList());
    if (!written.equals(text) || !Files.exists(file)) {
      MapFolder.replaceText(file, written);
    }
  }

  boolean hasOutlines() {
    return !polygons.isEmpty();
  }

  /**
   * The size of the map: the loaded picture's, else as map.properties says, else as far as the
   * outlines reach.
   */
  Dimension size() {
    if (picture.isPresent()) {
      return new Dimension(picture.get().getWidth(), picture.get().getHeight());
    }
    final Rectangle bounds = new Rectangle();
    polygons.values().stream().flatMap(List::stream).map(Polygon::getBounds).forEach(bounds::add);
    return new Dimension(
        intProperty(WIDTH).orElse(bounds.x + bounds.width),
        intProperty(HEIGHT).orElse(bounds.y + bounds.height));
  }

  /** The size map.properties gives the map, when it gives both numbers. */
  Optional<Dimension> sizeInProperties() {
    return intProperty(WIDTH).flatMap(w -> intProperty(HEIGHT).map(h -> new Dimension(w, h)));
  }

  private Optional<Integer> intProperty(final String name) {
    try {
      return Optional.ofNullable(properties.getProperty(name))
          .map(String::strip)
          .map(Integer::valueOf);
    } catch (final NumberFormatException e) {
      return Optional.empty();
    }
  }

  /**
   * The color the game tints the nation's unit pictures in (map.properties
   * units.transform.color.Nation), empty when it draws them as they are or the color is unreadable.
   */
  Optional<Color> unitTint(final String nation) {
    return MapLookEditor.colorOf(properties.getProperty(UNIT_TINT + nation, ""));
  }

  /**
   * The unit types the game draws as they are, never tinted in a nation's color (map.properties
   * units.transform.ignore, names split at commas as the game reads them).
   */
  List<String> untintedUnits() {
    return listed(UNTINTED_UNITS);
  }

  /**
   * The names a map.properties list holds, eg {@link #HIDDEN_NAMES}: split at commas and taken as
   * they are, as the game reads them.
   */
  List<String> listed(final String property) {
    return Arrays.stream(properties.getProperty(property, "").split(","))
        .filter(name -> !name.isEmpty())
        .toList();
  }

  /** With the name in the list, after the others; the same files when it is there. */
  MapFiles withListed(final String property, final String name) {
    final List<String> names = listed(property);
    return names.contains(name)
        ? this
        : withProperty(
            property,
            Stream.concat(names.stream(), Stream.of(name)).collect(Collectors.joining(",")));
  }

  /** Without the name in the list, the others kept; a list left empty goes with its key. */
  MapFiles withoutListed(final String property, final String name) {
    final List<String> names = listed(property);
    return names.contains(name)
        ? withProperty(
            property, names.stream().filter(n -> !n.equals(name)).collect(Collectors.joining(",")))
        : this;
  }

  /** Each territory's texture, by territory, {@link Textures}. */
  Map<String, String> textures() {
    final Map<String, String> textures = new HashMap<>();
    for (final String key : properties.stringPropertyNames()) {
      if (key.startsWith(TEXTURE)) {
        textures.put(key.substring(TEXTURE.length()), properties.getProperty(key).strip());
      }
    }
    return Map.copyOf(textures);
  }

  /** The texture of each number in the Draw tool's terrain, {@link #terrain}. */
  Map<Integer, String> terrainNames() {
    final Map<Integer, String> names = new HashMap<>();
    for (final String key : properties.stringPropertyNames()) {
      if (key.startsWith(TERRAIN_NAME)) {
        try {
          names.put(
              Integer.parseInt(key.substring(TERRAIN_NAME.length())),
              properties.getProperty(key).strip());
        } catch (final NumberFormatException e) {
          // not the editor's: ignored
        }
      }
    }
    return Map.copyOf(names);
  }

  /** Where the texture's pictures start on the map, "x,y" in map.properties; 0,0 if unset. */
  Point textureOffset(final String texture) {
    final String[] parts = properties.getProperty(TEXTURE_OFFSET + texture, "").split(",");
    try {
      return parts.length == 2
          ? new Point(Integer.parseInt(parts[0].strip()), Integer.parseInt(parts[1].strip()))
          : new Point();
    } catch (final NumberFormatException e) {
      return new Point();
    }
  }

  /**
   * The color map.properties gives the nation, or "Neutral" for land without owner; empty when it
   * gives none or what is no color ({@link MapLookEditor#colorOf}).
   */
  Optional<Color> nationColor(final String nation) {
    return MapLookEditor.colorOf(
        properties.getProperty(PlayerColors.PROPERTY_COLOR_PREFIX + nation, ""));
  }

  /** The color of land no unit may enter, as TripleA reads it: in either spelling, else its own. */
  Color impassableColor() {
    return nationColor(PlayerColors.PLAYER_NAME_IMPASSABLE)
        .or(() -> nationColor(PlayerColors.PLAYER_NAME_IMPASSABLE_LEGACY_SPELLING))
        .orElse(PlayerColors.DEFAULT_IMPASSABLE_COLOR);
  }

  /**
   * The files with every color of a nation written as TripleA reads it, six hex digits: TripleA
   * stops where it draws one written otherwise, eg #FF0000 or F00. The same files when all are;
   * what is no color at all stays, a problem of the map ({@link #unreadColors}).
   */
  MapFiles withReadableColors() {
    MapFiles files = this;
    for (final String key : colorKeys()) {
      final String value = properties.getProperty(key);
      final Optional<String> hex = MapLookEditor.colorOf(value).map(MapLookEditor::hex);
      if (hex.isPresent() && !hex.get().equalsIgnoreCase(value)) {
        files = files.withProperty(key, hex.get());
      }
    }
    return files;
  }

  /** The keys of nations' colors and unit tints whose value is no color, eg "red". */
  List<String> unreadColors() {
    return colorKeys().stream()
        .filter(key -> MapLookEditor.colorOf(properties.getProperty(key)).isEmpty())
        .sorted()
        .toList();
  }

  private List<String> colorKeys() {
    return properties.stringPropertyNames().stream()
        .filter(
            key -> key.startsWith(PlayerColors.PROPERTY_COLOR_PREFIX) || key.startsWith(UNIT_TINT))
        .toList();
  }

  /**
   * The picture put together from its tiles, as big as map.properties says (else as the tiles
   * reach); empty without tiles, for one that does not read, or one too big to hold in memory.
   */
  Optional<BufferedImage> tilesPicture() {
    return tilesPicture(mostHeldPixels());
  }

  /**
   * Whether a resize can work tile by tile, with no cap on the size: the picture and relief lie
   * in tiles, and none is held in memory with changes the tiles do not have.
   */
  boolean resizesInTiles() {
    return (tile(0, 0).isPresent() || reliefTile(0, 0).isPresent())
        && (picture.isEmpty() || tile(0, 0).isPresent());
  }

  /**
   * As {@link #tilesPicture} to draw borders into, also a picture too big for the other uses,
   * which make copies of it, while the memory Java may take has room for it ({@link
   * #memoryMissing}); lines are then drawn into it by tiles ({@link #drawsInPlace}).
   */
  Optional<BufferedImage> tilesPictureToDrawInto() {
    final Dimension size = size();
    final long pixels = (long) size.width * size.height;
    try {
      return pixels > HELD_PICTURE_FLOOR && memoryMissing(pixels, freeMemory()) > 0
          ? Optional.empty()
          : tilesPicture(Long.MAX_VALUE);
    } catch (final OutOfMemoryError e) {
      // less room than Java said, eg taken meanwhile: as too big
      return Optional.empty();
    }
  }

  /**
   * Why {@link #tilesPictureToDrawInto} gives no picture though the map has tiles: how much
   * memory is missing for one this big, else that a tile does not read.
   */
  String whyNotDrawnInto() {
    final Dimension size = size();
    final long missing = memoryMissing((long) size.width * size.height, freeMemory());
    return missing > 0
        ? "The map's picture ("
            + size.width
            + " × "
            + size.height
            + ") is too big to draw into: the editor would need about "
            + (missing + 999_999) / 1_000_000
            + " MB more memory. Close other programs and open the map again, or start the"
            + " editor's Java with more (-Xmx)."
        : "One of the map's picture tiles does not read.";
  }

  /** The bytes Java may still take: its most, less what it uses now. */
  static long freeMemory() {
    final Runtime runtime = Runtime.getRuntime();
    return runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
  }

  /** The most pixels a picture may have to be held whole now, {@link #mostHeldPixels(long)}. */
  static long mostHeldPixels() {
    return mostHeldPixels(freeMemory());
  }

  /**
   * The most pixels a picture may have to be held whole, eg put together from its tiles: as many
   * as the memory has room for with what is made of it, at least {@link #HELD_PICTURE_FLOOR}, so
   * a computer with little memory holds what it always held.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  static long mostHeldPixels(final long freeBytes) {
    // a picture is one int array: no more pixels than it may have
    return Math.min(
        Integer.MAX_VALUE,
        Math.max(HELD_PICTURE_FLOOR, (freeBytes - BESIDE_PICTURE_BYTES) / HELD_BYTES_PER_PIXEL));
  }

  /**
   * Whether a resize by the factor goes tile by tile, which takes little memory at any size: a
   * result over {@link #HELD_PICTURE_FLOOR} of a map whose tiles allow it; else it is held whole.
   */
  boolean resizesTileByTile(final double factor) {
    final Dimension size = size();
    return Math.round(size.width * factor) * Math.round(size.height * factor) > HELD_PICTURE_FLOOR
        && resizesInTiles();
  }

  /**
   * The check's refusal, asked once more after a garbage collection: garbage not collected yet
   * counts as used, so a first no may be wrong. Only a refusal pays for the collection.
   *
   * @param check a refusal, given the bytes Java may still take
   * @param freeBytes asked for those bytes, eg {@link #freeMemory}
   */
  static Optional<String> refusedAfterCollecting(
      final LongFunction<Optional<String>> check, final LongSupplier freeBytes) {
    final Optional<String> first = check.apply(freeBytes.getAsLong());
    if (first.isEmpty()) {
      return first;
    }
    System.gc();
    return check.apply(freeBytes.getAsLong());
  }

  /**
   * Why a new sheet or picture of this size, eg Draw a map's, finds no room to be drawn on: held
   * whole, with Make territories over all of it, it takes about 40 bytes a pixel; empty when there
   * is room, or it is no bigger than {@link #HELD_PICTURE_FLOOR}.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  static Optional<String> whyNoRoomForSheet(final Dimension size, final long freeBytes) {
    final long pixels = (long) size.width * size.height;
    final long needed = SHEET_BYTES_PER_PIXEL * pixels + BESIDE_PICTURE_BYTES;
    return pixels <= HELD_PICTURE_FLOOR || needed <= freeBytes
        ? Optional.empty()
        : Optional.of(
            "Too big for the memory: needs about "
                + gigabytes(needed)
                + ", Java has "
                + gigabytes(freeBytes)
                + " free. Make it smaller or give the editor more memory.");
  }

  /**
   * Why a new sheet of this size finds no room for a base map's regions with their borders: the
   * sheet's picture, 4 bytes a pixel, what their land keeps ({@link #landBytes}) and what {@link
   * #whyNoRoomForTerritories} counts; empty when there is room. Asked before the sheet is made, so
   * a sheet that is made gets its borders.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  static Optional<String> whyNoRoomForBaseMap(final Dimension size, final long freeBytes) {
    final long needed =
        4L * size.width * size.height
            + landBytes(size)
            + territoriesBytes(size)
            + BESIDE_PICTURE_BYTES;
    return needed <= freeBytes
        ? Optional.empty()
        : Optional.of(
            "Too big for the base map's borders: needs about "
                + gigabytes(needed)
                + " of memory, Java has "
                + gigabytes(freeBytes)
                + " free. Make it smaller or give the editor more memory.");
  }

  /**
   * Why territories brought in, eg a base map's regions, cannot be drawn with their borders on a
   * map of this size, whose picture is held: how much memory finding them takes; empty when there
   * is room.
   *
   * @param kept the bytes to leave free beside it, eg for their land, drawn first
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  static Optional<String> whyNoRoomForTerritories(
      final Dimension size, final long kept, final long freeBytes) {
    final long needed = territoriesBytes(size) + kept;
    return needed <= freeBytes
        ? Optional.empty()
        : Optional.of(
            "Finding the borders on "
                + size.width
                + " × "
                + size.height
                + " pixels needs about "
                + gigabytes(needed)
                + " of memory, Java has "
                + gigabytes(freeBytes)
                + " free. Nothing was drawn. Make a smaller map, or give the editor more memory.");
  }

  /** The bytes drawing territories brought in with their borders takes on a map of the size. */
  static long territoriesBytes(final Dimension size) {
    return TERRITORIES_BYTES_PER_PIXEL * size.width * size.height;
  }

  /**
   * The bytes a base map's land keeps once drawn over the whole map: the picture before, for
   * undo, 4 bytes a pixel, and the land found anew, counted as 1.
   */
  static long landBytes(final Dimension size) {
    return 5L * size.width * size.height;
  }

  /**
   * Why territories cannot be looked for in an area this big of the picture: how much memory is
   * missing; empty when there is room.
   *
   * @param area the part of the picture searched, eg the region lines were drawn in
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  static Optional<String> whyNoRoomToFind(final Rectangle area, final long freeBytes) {
    return whyNoRoomToFind(
        area,
        freeBytes,
        "Give the editor more memory, or make territories of a smaller part at a time.");
  }

  /** Like {@link #whyNoRoomToFind(Rectangle, long)}, ending with this advice. */
  static Optional<String> whyNoRoomToFind(
      final Rectangle area, final long freeBytes, final String advice) {
    final long needed =
        FIND_BYTES_PER_PIXEL * area.width * (long) area.height + BESIDE_PICTURE_BYTES;
    return needed <= freeBytes
        ? Optional.empty()
        : Optional.of(
            "Looking for territories in "
                + area.width
                + " × "
                + area.height
                + " pixels needs about "
                + gigabytes(needed)
                + " of memory, Java has "
                + gigabytes(freeBytes)
                + " free. "
                + advice);
  }

  /**
   * Why Draw does not look for the areas to show while drawing ({@link DrawAreas}): its search, a
   * copy of the picture and the areas' numbers beside what {@link #whyNoRoomToFind} counts, and the
   * same search again, as Done may start meanwhile; empty when there is room.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  static Optional<String> whyNoRoomForAreas(final Dimension size, final long freeBytes) {
    final long pixels = (long) size.width * size.height;
    return areasBytes(size) + FIND_BYTES_PER_PIXEL * pixels + BESIDE_PICTURE_BYTES <= freeBytes
        ? Optional.empty()
        : Optional.of("Too big to show every territory now: Done finds them.");
  }

  /** The bytes Draw's search for the areas to show takes while it runs ({@link DrawAreas}). */
  static long areasBytes(final Dimension size) {
    return (FIND_BYTES_PER_PIXEL + 4 + 2) * size.width * size.height;
  }

  /** Bytes in plain words, eg "1.6 GB". */
  private static String gigabytes(final long bytes) {
    return String.format(Locale.ENGLISH, "%.1f GB", Math.max(0, bytes) / 1e9);
  }

  /**
   * How many bytes are missing to hold a picture of so many pixels (4 bytes each) with what the
   * map on screen needs beside it; 0 when it fits.
   */
  static long memoryMissing(final long pixels, final long freeBytes) {
    return Math.max(0, 4 * pixels + BESIDE_PICTURE_BYTES - freeBytes);
  }

  /**
   * Sets from how many pixels on a held picture is drawn into itself, for tests, which set it
   * back.
   *
   * @return the limit before
   */
  static long setUndoPictureLimit(final long pixels) {
    final long before = undoPictureLimit;
    undoPictureLimit = pixels;
    return before;
  }

  /** These files with the held picture as the tiles have it ({@link PictureTiles#picture}). */
  MapFiles withPictureTiles(final PictureTiles changed) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        Optional.of(changed));
  }

  /**
   * Why something as big as the map cannot be made beside a picture held to draw into in
   * place, eg a relief, which takes about twice the picture's memory while it is made: how
   * much is missing; empty when there is room, or the picture is of usual size.
   *
   * @param what what is to be made, eg "the relief"
   */
  Optional<String> whyNoRoomFor(final String what) {
    if (!drawsInPlace()) {
      return Optional.empty();
    }
    final Dimension size = size();
    final long missing = memoryMissing(2L * size.width * size.height, freeMemory());
    return missing == 0
        ? Optional.empty()
        : Optional.of(
            "Not enough memory to make "
                + what
                + " for a map this big beside its picture, which is held to draw borders"
                + " into: about "
                + (missing + 999_999) / 1_000_000
                + " MB are missing. Save, open the map again and make "
                + what
                + " before drawing borders.");
  }

  /**
   * Why a stroke of terrain, which copies the Draw tool's terrain (a byte per pixel), finds no room
   * beside a picture held to draw into in place; empty when there is room, or the picture is of
   * usual size.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  Optional<String> whyNoRoomForTerrain(final long freeBytes) {
    if (!drawsInPlace()) {
      return Optional.empty();
    }
    final Dimension size = size();
    final long missing =
        Math.max(0, (long) size.width * size.height + BESIDE_PICTURE_BYTES - freeBytes);
    return missing == 0
        ? Optional.empty()
        : Optional.of(
            "Not enough memory to paint terrain on a map this big beside its picture: about "
                + (missing + 999_999) / 1_000_000
                + " MB are missing. Save and open the map again, or start the editor's Java"
                + " with more (-Xmx).");
  }

  /**
   * Why an area filled with land or sea finds no room beside a picture held to draw into in place:
   * the part around it is cut out and compared, about 22 bytes a pixel (measured for a whole
   * 16000 x 8000 sheet), and the land, a bit a pixel, found when not held yet and copied ({@link
   * MapProject#paintArea}), with a bit a pixel for the lines a bucket fill reads ({@link
   * MapProject#fillSurface}); empty when there is room, or the picture is of usual size.
   *
   * @param bounds the area's bounds in the picture's pixels
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  Optional<String> whyNoRoomForFill(final Rectangle bounds, final long freeBytes) {
    if (!drawsInPlace()) {
      return Optional.empty();
    }
    final Dimension size = size();
    final Rectangle part = bounds.intersection(new Rectangle(size));
    final long partPixels = part.isEmpty() ? 0 : (long) part.width * part.height;
    final long missing =
        Math.max(
            0,
            22 * partPixels
                + 3 * ((long) size.width * size.height / 8)
                + BESIDE_PICTURE_BYTES
                - freeBytes);
    return missing == 0
        ? Optional.empty()
        : Optional.of(
            "Not enough memory to fill an area this big on a map this big: about "
                + (missing + 999_999) / 1_000_000
                + " MB are missing. Fill a smaller area, save and open the map again, or start"
                + " the editor's Java with more (-Xmx).");
  }

  /**
   * Why Draw these borders or Grid has no room to find and draw the cells, if so: about 11 bytes a
   * pixel to find them ({@link PointCells#borders}), then a copy of the picture to draw into, 4
   * bytes a pixel, or drawn in place a part of it as big as the lines' bounds, at most the
   * picture, 12 bytes a pixel ({@link MapProject#drawCellBorders}).
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  Optional<String> whyNoRoomForCells(final long freeBytes) {
    final Dimension size = size();
    final long pixels = (long) size.width * size.height;
    final long missing = Math.max(0, pixels * (drawsInPlace() ? 12 + 12 : 12 + 4) - freeBytes);
    return missing == 0
        ? Optional.empty()
        : Optional.of(
            "Not enough memory to draw the cells' borders on a map this big: about "
                + (missing + 999_999) / 1_000_000
                + " MB are missing. Save and open the map again, or start the editor's Java"
                + " with more (-Xmx).");
  }

  /**
   * Why all borders cannot be drawn anew now ({@link BorderPush#redrawn}), if so: it takes the
   * rasters of a part of the map, the parts that changed, at most the picture (4 bytes a pixel),
   * and the step's picture: a copy of it, or drawn in place the tiles changed and their first
   * versions for undo, 8 bytes a pixel.
   *
   * @param freeBytes the bytes Java may still take, {@link #freeMemory}
   */
  Optional<String> whyNoRoomToRedrawBorders(final long freeBytes) {
    final Dimension size = size();
    final long pixels = (long) size.width * size.height;
    // a part with what is looked at around it, and the outlines' rasters beside the push's
    final long part = Math.min(pixels, 2L * BorderPush.REDRAW_PART * BorderPush.REDRAW_PART);
    final long missing =
        Math.max(
            0,
            pixels * (drawsInPlace() ? 12 : 8)
                + (BorderPush.BYTES_PER_PIXEL + 32L) * part
                - freeBytes);
    return missing == 0
        ? Optional.empty()
        : Optional.of(
            "Not enough memory to redraw the borders of a map this big: about "
                + (missing + 999_999) / 1_000_000
                + " MB are missing. Save and open the map again, or start the editor's Java"
                + " with more (-Xmx).");
  }

  /**
   * Whether lines are drawn into the picture held itself, undo keeping only the tiles they change
   * ({@link PictureTiles}): it has more pixels than a copy per line may take.
   */
  boolean drawsInPlace() {
    return picture
        .filter(p -> (long) p.getWidth() * p.getHeight() > undoPictureLimit)
        .isPresent();
  }

  private Optional<BufferedImage> tilesPicture(final long mostPixels) {
    if (tile(0, 0).isEmpty()) {
      return Optional.empty();
    }
    final int tileSize = tileSize();
    int columns = 0;
    while (tile(columns, 0).isPresent()) {
      columns++;
    }
    int rows = 0;
    while (tile(0, rows).isPresent()) {
      rows++;
    }
    final int width = intProperty(WIDTH).orElse(columns * tileSize);
    final int height = intProperty(HEIGHT).orElse(rows * tileSize);
    if (width <= 0 || height <= 0 || (long) width * height > mostPixels) {
      return Optional.empty();
    }
    final BufferedImage whole = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = whole.createGraphics();
    try {
      for (int column = 0; column * tileSize < width; column++) {
        for (int row = 0; row * tileSize < height; row++) {
          final Optional<Path> file = tile(column, row);
          if (file.isPresent()) {
            final BufferedImage read = ImageIO.read(file.get().toFile());
            if (read == null) {
              return Optional.empty();
            }
            g.drawImage(read, column * tileSize, row * tileSize, null);
          }
        }
      }
    } catch (final IOException e) {
      return Optional.empty();
    } finally {
      g.dispose();
    }
    return Optional.of(whole);
  }

  /** The map's picture without its relief, loaded or put together from its tiles. */
  Optional<BufferedImage> basePicture() {
    return picture.or(this::tilesPicture);
  }

  /** A territory's part of the map's picture and where its top left corner lies on the map. */
  record TerritoryPicture(BufferedImage picture, Point at) {}

  /**
   * The territory's part of the map, see-through outside its outlines, eg to draw on in a paint
   * program and lay back over the map at the same place; empty without outlines on the map.
   */
  Optional<TerritoryPicture> territoryPicture(final BufferedImage map, final String territory) {
    final Area area = new Area();
    polygons.getOrDefault(territory, List.of()).forEach(p -> area.add(new Area(p)));
    final Rectangle bounds =
        area.getBounds().intersection(new Rectangle(map.getWidth(), map.getHeight()));
    if (bounds.isEmpty()) {
      return Optional.empty();
    }
    final BufferedImage cut =
        new BufferedImage(bounds.width, bounds.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = cut.createGraphics();
    g.translate(-bounds.x, -bounds.y);
    g.setClip(area);
    g.drawImage(map, 0, 0, null);
    g.dispose();
    return Optional.of(new TerritoryPicture(cut, bounds.getLocation()));
  }

  /** Whether the map has a relief, loaded or in tiles. */
  boolean hasRelief() {
    return relief.isPresent() || reliefTile(0, 0).isPresent();
  }

  /** Whether the map has a picture or a relief, loaded or in tiles. */
  boolean hasPictureOrRelief() {
    return picture.isPresent()
        || relief.isPresent()
        || tile(0, 0).isPresent()
        || reliefTile(0, 0).isPresent();
  }

  /**
   * The map as players see it, its picture with the relief over it, loaded or put together from
   * tiles (a missing one left see-through); empty without either, or too big to hold in memory.
   */
  Optional<BufferedImage> shownPicture() {
    final Dimension size = size();
    if (!hasPictureOrRelief()
        || size.width <= 0
        || size.height <= 0
        || (long) size.width * size.height > mostHeldPixels()) {
      return Optional.empty();
    }
    final BufferedImage shown =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = shown.createGraphics();
    try {
      if (picture.isPresent()) {
        g.drawImage(picture.get(), 0, 0, null);
      } else {
        drawTiles(g, size, this::tile);
      }
      if (relief.isPresent()) {
        g.drawImage(relief.get(), 0, 0, null);
      } else {
        drawTiles(g, size, this::reliefTile);
      }
    } catch (final IOException e) {
      return Optional.empty();
    } finally {
      g.dispose();
    }
    return Optional.of(shown);
  }

  private static void drawTiles(
      final Graphics2D g,
      final Dimension size,
      final BiFunction<Integer, Integer, Optional<Path>> tileAt)
      throws IOException {
    final int tileSize = tileSize();
    for (int column = 0; column * tileSize < size.width; column++) {
      for (int row = 0; row * tileSize < size.height; row++) {
        final Optional<Path> file = tileAt.apply(column, row);
        if (file.isPresent()) {
          final BufferedImage read = ImageIO.read(file.get().toFile());
          if (read != null) {
            g.drawImage(read, column * tileSize, row * tileSize, null);
          }
        }
      }
    }
  }

  /** The tile of the map's picture at the column and row, as the game cuts it; empty if missing. */
  Optional<Path> tile(final int column, final int row) {
    return tilesIn("baseTiles").map(t -> t.resolve(column + "_" + row + ".png")).filter(Files::exists);
  }

  /** The tile of the relief drawn over the picture at the column and row; empty if missing. */
  Optional<Path> reliefTile(final int column, final int row) {
    return tilesIn("reliefTiles")
        .map(t -> t.resolve(column + "_" + row + ".png"))
        .filter(Files::exists);
  }

  /**
   * Where the tiles of the kind lie: those a resize wrote, while they are there (a save moves
   * them into the map's folder and takes their folder away), else the map's own.
   */
  private Optional<Path> tilesIn(final String kind) {
    return tiles
        .map(t -> t.resolve(kind))
        .filter(Files::isDirectory)
        .or(() -> folder.map(f -> f.resolve(kind)));
  }

  /**
   * Whether the picture and relief are read from the map's own tiles: none held, and none a
   * resize wrote that a save has not moved there yet.
   */
  boolean readsOwnTiles() {
    return picture.isEmpty()
        && relief.isEmpty()
        && tiles
            .filter(
                t ->
                    Files.isDirectory(t.resolve("baseTiles"))
                        || Files.isDirectory(t.resolve("reliefTiles")))
            .isEmpty();
  }

  /** The files with their tiles read from the folder, eg the old ones a save moved aside. */
  MapFiles withTiles(final Optional<Path> staged) {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        picture,
        unitPictures,
        nationUnitPictures,
        relief,
        places,
        staged,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /**
   * The files without the picture and relief held in memory, read from their tiles again, eg
   * before a resize too big to hold.
   */
  MapFiles withPicturesDropped() {
    return new MapFiles(
        folder,
        polygons,
        centers,
        properties,
        Optional.empty(),
        unitPictures,
        nationUnitPictures,
        Optional.empty(),
        places,
        tiles,
        land,
        terrain,
        labels,
        nameHints,
        points,
        pictureTiles);
  }

  /** Whether the game draws the relief, as map.properties says; it does unless told not to. */
  boolean showsRelief() {
    return Boolean.parseBoolean(
        properties.getProperty(MapData.PROPERTY_MAP_HASRELIEF, "true").strip());
  }

  /** Whether the game may mix the relief with the picture: map.mapBlends, off unless set. */
  boolean blends() {
    return Boolean.parseBoolean(
        properties.getProperty(MapData.PROPERTY_MAP_MAPBLENDS, "false").strip());
  }

  /**
   * Whether a relief shows that borders drawn cannot make anew: not made by Create relief (eg
   * made before it kept its {@link ReliefMaker.Look}), or over a picture drawn in place.
   */
  boolean reliefStaysAsItIs() {
    return showsRelief()
        && hasRelief()
        && (ReliefMaker.Look.of(properties).isEmpty() || drawsInPlace());
  }

  /**
   * Whether a part of the relief can be made anew ({@link ReliefMaker#remade}): one shows, made by
   * Create relief, over a picture not drawn in place.
   */
  boolean remakesRelief() {
    return showsRelief()
        && hasRelief()
        && !drawsInPlace()
        && ReliefMaker.Look.of(properties).isPresent();
  }

  /** Whether the game's map goes on at the other side, left and right: so unless set to false. */
  boolean wrapsX() {
    return Boolean.parseBoolean(
        properties.getProperty(MapData.PROPERTY_MAP_SCROLLWRAPX, "true").strip());
  }

  /** Whether the game's map goes on at the other side, top and bottom: only when set. */
  boolean wrapsY() {
    return Boolean.parseBoolean(
        properties.getProperty(MapData.PROPERTY_MAP_SCROLLWRAPY, "false").strip());
  }

  static int tileSize() {
    return TileManager.TILE_SIZE;
  }
}
