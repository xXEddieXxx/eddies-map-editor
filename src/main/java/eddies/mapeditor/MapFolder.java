package eddies.mapeditor;

import games.strategy.engine.framework.CliProperties;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ResourceLoader;
import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.lang.ref.WeakReference;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import lombok.experimental.UtilityClass;
import org.triplea.game.ApplicationContext;
import org.triplea.io.FileUtils;
import org.triplea.map.data.elements.DiceSides;
import org.triplea.map.data.elements.Game;
import org.triplea.map.data.elements.TerritoryEffectList;
import org.triplea.map.description.file.MapDescriptionYaml;
import org.triplea.map.description.file.MapDescriptionYaml.MapGame;
import org.triplea.util.Services;
import org.triplea.yaml.YamlReader;
import org.triplea.yaml.YamlWriter;

/**
 * What the map maker does with a map's folder: its games, a new map's folder, a new game in it, the
 * picture in tiles, flags and unit pictures for new nations, a zip of it, a test game.
 */
@UtilityClass
class MapFolder {
  static final int SMALL_MAP_WIDTH = 250;
  static final int PREVIEW_WIDTH = 960;
  private static final int UNIT_SIZE = 48;
  // the file name endings and sizes of the game's flags, eg flags/Germans_small.png
  private static final Map<String, Integer> FLAG_SIZES =
      Map.of("", 32, "_small", 12, "_large", 100);
  private static final String BASE_NATION = "Germans";
  // as the faded flags of the maps that have them, eg Big World 1940's Japanese_fade.png
  private static final float FADE_ALPHA = 0.4f;
  private static final String MAP_NAME_KEY = "map_name";

  /** The most characters the list of maps to download shows of a map's name. */
  static final int MAP_NAME_MAX_LENGTH = 70;
  private static final String VERSION_KEY = "version";
  private static final Pattern WHOLE_NUMBER = Pattern.compile("\\d{1,9}");
  private static final Pattern LAST_NUMBER = Pattern.compile("(\\d+)(?!.*\\d)");
  // group 1 the attribute with the space before it, group 2 its value
  private static final Pattern INFO_VERSION =
      Pattern.compile("<info\\b[^>]*?(\\s+version\\s*=\\s*\"([^\"]*)\")");
  // group 1 the tag up to its last attribute, before > or />
  private static final Pattern INFO_TAG = Pattern.compile("(<info\\b[^>]*?)\\s*/?>");
  static final String PREVIEW_FILE = "preview.png";
  static final String DESCRIPTION_FILE = "description.html";
  // the map server shows no longer one: its database column (MapDescriptionReader)
  static final int DESCRIPTION_MAX_LENGTH = 3000;

  /**
   * Where a chooser of pictures for one of the map's folders starts: in that folder, else the
   * map's, else the home folder for a map not saved yet.
   */
  static Path chooserStart(final Optional<Path> mapFolder, final String folder) {
    return mapFolder
        .map(map -> Files.isDirectory(map.resolve(folder)) ? map.resolve(folder) : map)
        .orElseGet(() -> Path.of(System.getProperty("user.home")));
  }

  /**
   * A copy of the game XML under a new name beside it, listed in the map's map.yml so that it shows
   * among the games.
   *
   * @return the new game XML
   * @throws IOException also when a game file of that name is there already
   */
  static Path newGame(final Path template, final String gameName) throws IOException {
    final String fileName = safeName(gameName) + ".xml";
    final Path xml = template.resolveSibling(fileName);
    // the game file holds no notes, the editor writes them into the notes file alone
    final Path notes = MapProject.notesFile(xml);
    for (final Path there : List.of(xml, notes)) {
      if (Files.exists(there)) {
        throw new IOException("There is a file " + there.getFileName() + " already");
      }
    }
    final Optional<Path> yamlFile =
        FileUtils.findFileInParentFolders(template, MapDescriptionYaml.MAP_YAML_FILE_NAME);
    // read first: a map.yml that does not read leaves no game file behind
    final Optional<Map<String, Object>> yaml =
        yamlFile.isPresent() ? Optional.of(readYaml(yamlFile.get())) : Optional.empty();
    Files.copy(template, xml);
    try {
      if (Files.exists(MapProject.notesFile(template))) {
        Files.copy(MapProject.notesFile(template), notes);
      }
    } catch (final IOException e) {
      Files.deleteIfExists(xml);
      throw e;
    }
    if (yamlFile.isPresent()) {
      final List<Object> games = new ArrayList<>();
      if (yaml.get().get("games") instanceof List<?> listed) {
        games.addAll(listed);
      }
      final Map<String, Object> game = new LinkedHashMap<>();
      game.put("game_name", gameName.strip());
      // the file name only: the game looks it up in the map's games folder
      game.put("file_name", xml.getFileName().toString());
      games.add(game);
      yaml.get().put("games", games);
      try {
        replaceText(yamlFile.get(), YamlWriter.writeToString(yaml.get()));
      } catch (final IOException e) {
        // a game file map.yml does not list would only confuse: take it back
        Files.deleteIfExists(xml);
        Files.deleteIfExists(notes);
        throw e;
      }
    }
    return xml;
  }

  /**
   * The map's own folder: the one with its map.yml, which may keep the map's files in a folder
   * below it (eg map/); else this folder.
   */
  static Path rootOf(final Path folder) {
    // as close as map.yml sits to a map's games, eg map/games/; a map.yml further up is another's
    Path candidate = folder.toAbsolutePath();
    for (int up = 0; candidate != null && up <= 2; up++, candidate = candidate.getParent()) {
      if (Files.isRegularFile(candidate.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME))) {
        return candidate;
      }
    }
    return folder;
  }

  /**
   * The games of the map in this folder, or in the folder of the map it belongs to: by the names
   * its map.yml gives them, in that order; without them the XML files in its games folders, by file
   * name.
   */
  static Map<String, Path> gamesOf(final Path folder) throws IOException {
    final Path root = rootOf(folder);
    final Map<String, Path> games = new LinkedHashMap<>();
    MapDescriptionYaml.fromMap(root)
        .ifPresent(
            yaml ->
                yaml.getMapGameList()
                    .forEach(
                        game ->
                            yaml.getGameXmlPathByGameName(game.getGameName())
                                .ifPresent(xml -> games.put(game.getGameName(), xml))));
    if (games.isEmpty()) {
      try (Stream<Path> files =
          Files.find(
              root,
              4,
              (path, attributes) ->
                  attributes.isRegularFile()
                      && path.getFileName().toString().endsWith(".xml")
                      // a drive's top has no name: valueOf gives "null"
                      && "games".equals(String.valueOf(path.getParent().getFileName())))) {
        files.sorted().forEach(xml -> games.put(xml.getFileName().toString(), xml));
      } catch (final UncheckedIOException e) {
        // a folder the walk cannot read
        throw e.getCause();
      }
    }
    return games;
  }

  /** The name as a file or folder name: letters, digits, '_' and '-' only, in lower case. */
  private static String safeName(final String name) {
    return name.strip().replaceAll("[^A-Za-z0-9_-]+", "_").toLowerCase(Locale.ROOT);
  }

  /**
   * Why a new map of this name cannot be made in the maps folder: a name without letters or digits,
   * or a map folder of that name there already; empty when it can.
   */
  static Optional<String> whyNoNewMap(final Path mapsFolder, final String mapName) {
    final String name = safeName(mapName);
    if (!name.matches(".*[a-z0-9].*")) {
      return Optional.of("The name needs letters or digits");
    }
    return Files.exists(mapsFolder.resolve(name))
        ? Optional.of("There is a map folder " + name + " already")
        : Optional.empty();
  }

  /**
   * A new map's folder in the maps folder, named after the map, with its map.yml listing its one
   * game.
   *
   * @return the game XML the map.yml names, not written yet
   * @throws IOException also for a name without letters or digits, or when a map folder of that
   *     name is there already
   */
  static Path newMapFolder(final Path mapsFolder, final String mapName) throws IOException {
    final Optional<String> refused = whyNoNewMap(mapsFolder, mapName);
    if (refused.isPresent()) {
      throw new IOException(refused.get());
    }
    final String name = safeName(mapName);
    final Path folder = mapsFolder.resolve(name);
    Files.createDirectories(folder.resolve("games"));
    final Path gameXml = folder.resolve("games").resolve(name + ".xml");
    final Path yamlFile = folder.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME);
    Files.writeString(
        yamlFile,
        MapDescriptionYaml.builder()
            .yamlFileLocation(yamlFile)
            .mapName(mapName.strip())
            .game(
                MapGame.builder()
                    .gameName(mapName.strip())
                    .xmlFileName(gameXml.getFileName().toString())
                    .build())
            .build()
            .toYamlString());
    return gameXml;
  }

  /**
   * Writes the tiles of the picture that differ from the same tile of the picture before, each as
   * {@link #replace} does, so its first version stays as .bak; the rest, the small map and the
   * preview stay as they are.
   */
  static void writeChangedTiles(
      final Path folder, final BufferedImage image, final BufferedImage before) throws IOException {
    writeTiles(
        folder, image, listsOnly() ? listedTiles(image, before) : changedTiles(image, before));
  }

  // per picture, the tiles that differ from a picture before, as a save that only lists its files
  // found them: it is asked after every step, and a big picture has thousands of tiles. Only for
  // the list, so a picture changed in place meanwhile still gets every changed tile written
  private static final Map<BufferedImage, ChangedTiles> LISTED_TILES =
      Collections.synchronizedMap(new WeakHashMap<>());

  private record ChangedTiles(WeakReference<BufferedImage> before, List<Point> tiles) {}

  private static List<Point> listedTiles(final BufferedImage image, final BufferedImage before) {
    final ChangedTiles known = LISTED_TILES.get(image);
    if (known != null && known.before().get() == before) {
      return known.tiles();
    }
    final List<Point> tiles = changedTiles(image, before);
    LISTED_TILES.put(image, new ChangedTiles(new WeakReference<>(before), tiles));
    return tiles;
  }

  /** The tiles of the picture that differ from the same tile of the one before, as (column, row). */
  private static List<Point> changedTiles(final BufferedImage image, final BufferedImage before) {
    final int size = MapFiles.tileSize();
    final List<Point> changed = new ArrayList<>();
    for (int column = 0; column * size < image.getWidth(); column++) {
      for (int row = 0; row * size < image.getHeight(); row++) {
        if (!Arrays.equals(
            pixels(tileOf(image, column, row, size)), pixels(tileOf(before, column, row, size)))) {
          changed.add(new Point(column, row));
        }
      }
    }
    return List.copyOf(changed);
  }

  /**
   * Writes these tiles of the picture, each given as (column, row), as {@link #writeChangedTiles}
   * writes a changed one: for a picture changed in place, of which there is no picture before.
   */
  static void writeTiles(
      final Path folder, final BufferedImage image, final Collection<Point> changed)
      throws IOException {
    final int size = MapFiles.tileSize();
    final Path tiles = made(folder.resolve("baseTiles"));
    for (final Point tile : changed) {
      final Path file = tiles.resolve(tile.x + "_" + tile.y + ".png");
      MapFolder.replace(
          file,
          f -> ImageIO.write(overOldTile(file, image, tile.x, tile.y, size), "png", f.toFile()));
    }
  }

  private static BufferedImage tileOf(
      final BufferedImage image, final int column, final int row, final int size) {
    final BufferedImage tile = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = tile.createGraphics();
    g.drawImage(image, -column * size, -row * size, null);
    g.dispose();
    return tile;
  }

  /** The tile file with the picture's part drawn over it, so what it has beyond the map stays. */
  private static BufferedImage overOldTile(
      final Path file, final BufferedImage image, final int column, final int row, final int size)
      throws IOException {
    final BufferedImage tile = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = tile.createGraphics();
    final Optional<BufferedImage> old =
        Files.exists(file) ? Optional.ofNullable(ImageIO.read(file.toFile())) : Optional.empty();
    old.ifPresent(o -> g.drawImage(o, 0, 0, null));
    g.setComposite(AlphaComposite.Src);
    g.setClip(
        0,
        0,
        Math.min(size, image.getWidth() - column * size),
        Math.min(size, image.getHeight() - row * size));
    g.drawImage(image, -column * size, -row * size, null);
    g.dispose();
    return tile;
  }

  private static int[] pixels(final BufferedImage image) {
    return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
  }

  /**
   * The picture cut into the game's base tiles, and shrunk as the game's small map; tiles of a
   * bigger picture before it are removed. Each tile there was keeps its first version as ".bak",
   * as a new or resized picture replaces one that may be drawn by hand.
   */
  static void writePicture(final Path folder, final BufferedImage image) throws IOException {
    writeTiles(folder, image);
    // the game needs a small map to show the whole map at once
    writeSmallMap(folder, () -> Optional.of(image));
    // the map browser and the game chooser show the map by its preview
    final Path preview = folder.resolve("preview.png");
    if (writes(preview)) {
      ImageIO.write(shrunk(image, PREVIEW_WIDTH), "png", preview.toFile());
    }
  }

  /**
   * The base tiles of {@link #writePicture} alone, eg for the map's picture resized: the small
   * map and the preview, maybe made by hand or with the relief, stay as they are.
   */
  static void writeTiles(final Path folder, final BufferedImage image) throws IOException {
    final int size = MapFiles.tileSize();
    final Path tiles = made(folder.resolve("baseTiles"));
    final Set<Path> written = new HashSet<>();
    for (int column = 0; column * size < image.getWidth(); column++) {
      for (int row = 0; row * size < image.getHeight(); row++) {
        final Path file = tiles.resolve(column + "_" + row + ".png");
        final int x = column;
        final int y = row;
        replace(file, to -> ImageIO.write(tileOf(image, x, y, size), "png", to.toFile()));
        written.add(file);
      }
    }
    removeStale(tiles, written);
  }

  /**
   * Takes the tiles a resize wrote ({@link MapFiles#resizedInTiles}) into the map's folder as its
   * tiles of the kind, eg baseTiles: each file is moved into place, the one there before moved
   * into the folder kept aside (so an undo after the save has it), its first version kept as
   * ".bak" as {@link #replace} keeps it; tiles there were beyond the new picture go aside too.
   * The staged folder of the kind is removed, so the files read the map's own tiles again.
   *
   * @param staged the folder with the tiles written, eg …/baseTiles; nothing without it
   * @param aside where the tiles there were go, made as needed
   */
  static void takeTiles(final Path folder, final String kind, final Path staged, final Path aside)
      throws IOException {
    if (!Files.isDirectory(staged)) {
      return;
    }
    final Path tiles = made(folder.resolve(kind));
    final Set<Path> written = new HashSet<>();
    for (final String name : names(staged)) {
      final Path file = tiles.resolve(name);
      written.add(file);
      if (!writes(file)) {
        continue;
      }
      backUp(file);
      if (Files.exists(file)) {
        Files.move(file, Files.createDirectories(aside).resolve(name), StandardCopyOption.REPLACE_EXISTING);
      }
      Files.move(staged.resolve(name), file);
    }
    if (listsOnly()) {
      names(tiles).stream().map(tiles::resolve).filter(f -> !written.contains(f)).forEach(MapFolder::writes);
      return;
    }
    try (Stream<Path> files = Files.list(tiles)) {
      for (final Path stale : files.sorted().toList()) {
        if (stale.getFileName().toString().endsWith(".png") && !written.contains(stale)) {
          backUp(stale);
          Files.move(
              stale,
              Files.createDirectories(aside).resolve(stale.getFileName().toString()),
              StandardCopyOption.REPLACE_EXISTING);
        }
      }
    }
    FileUtils.deleteDirectory(staged);
  }

  /**
   * The relief picture cut into the game's relief tiles, drawn over the base tiles; tiles there
   * were before keep their first version as ".bak", as relief is drawn by hand.
   */
  static void writeRelief(final Path folder, final BufferedImage image) throws IOException {
    final int size = MapFiles.tileSize();
    final Path tiles = made(folder.resolve("reliefTiles"));
    final Set<Path> written = new HashSet<>();
    for (int column = 0; column * size < image.getWidth(); column++) {
      for (int row = 0; row * size < image.getHeight(); row++) {
        final Path file = tiles.resolve(column + "_" + row + ".png");
        final int x = column;
        final int y = row;
        replace(file, to -> ImageIO.write(tileOf(image, x, y, size), "png", to.toFile()));
        written.add(file);
      }
    }
    removeStale(tiles, written);
  }

  /** A layer of the Draw tool as a PNG, eg the land black and white, its folder made. */
  static void writeDrawLayer(final Path file, final BufferedImage layer) throws IOException {
    made(file.getParent());
    replace(file, to -> ImageIO.write(layer, "png", to.toFile()));
  }

  /** A text file of the Draw tool, eg its labels, its folder made. */
  static void writeDrawText(final Path file, final String text) throws IOException {
    made(file.getParent());
    replaceText(file, text);
  }

  /** Removes the tiles there that the save did not write, eg of a bigger picture before. */
  private static void removeStale(final Path tiles, final Set<Path> written) throws IOException {
    final List<Path> before;
    if (listsOnly()) {
      // the folder may not be made yet, as nothing is
      before = names(tiles).stream().map(tiles::resolve).sorted().toList();
    } else {
      // a folder that cannot be read fails the save; sorted, as the list of files it wrote is
      try (Stream<Path> files = Files.list(tiles)) {
        before = files.sorted().toList();
      }
    }
    for (final Path stale : before) {
      if (stale.getFileName().toString().endsWith(".png") && !written.contains(stale)) {
        remove(stale);
      }
    }
  }

  private static BufferedImage shrunk(final BufferedImage image, final int maxWidth) {
    final double scale = Math.min(1.0, maxWidth / (double) image.getWidth());
    final int width = Math.max(1, (int) (image.getWidth() * scale));
    final int height = Math.max(1, (int) (image.getHeight() * scale));
    final BufferedImage small = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = small.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(image, 0, 0, width, height, null);
    g.dispose();
    return small;
  }

  /**
   * The nation's flags in its color, in the sizes the game shows them, unless the game has flags of
   * its own for it or the map has them already.
   */
  static void writeFlags(final Path folder, final String nation, final Color color)
      throws IOException {
    if (engineAsset("flags", nation + ".png").isPresent()) {
      return;
    }
    final Path flags = made(folder.resolve("flags"));
    for (final Map.Entry<String, Integer> size : FLAG_SIZES.entrySet()) {
      final Path file = flags.resolve(nation + size.getKey() + ".png");
      if (!Files.exists(file) && writes(file)) {
        final int side = size.getValue();
        final BufferedImage flag = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = flag.createGraphics();
        g.setColor(color);
        g.fillRect(0, 0, side, side);
        g.setColor(color.darker().darker());
        g.drawRect(0, 0, side - 1, side - 1);
        g.dispose();
        ImageIO.write(flag, "png", file.toFile());
      }
    }
  }

  /**
   * The nation's flags made from one picture, each over the one there was as {@link #replace}
   * does: the flag beside the units and in the lists 32 px high, the small one 12, the one on the
   * capital up to 100 (never blown up), and the faded one the game draws on kamikaze zones
   * (KamikazeZoneDrawable), the flag at {@value #FADE_ALPHA} of its strength. No convoy flag: the
   * game takes the flag itself unless map.properties says map.useNation_convoyFlags.
   */
  static void importFlag(final Path folder, final String nation, final BufferedImage picture)
      throws IOException {
    final Path flags = Files.createDirectories(folder.resolve("flags"));
    for (final Map.Entry<String, Integer> size : FLAG_SIZES.entrySet()) {
      final BufferedImage flag = fitted(picture, Math.min(size.getValue(), picture.getHeight()));
      writeFlag(flags, nation + size.getKey(), flag);
    }
    final BufferedImage flag = fitted(picture, Math.min(FLAG_SIZES.get(""), picture.getHeight()));
    final BufferedImage faded =
        new BufferedImage(flag.getWidth(), flag.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = faded.createGraphics();
    g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, FADE_ALPHA));
    g.drawImage(flag, 0, 0, null);
    g.dispose();
    writeFlag(flags, nation + "_fade", faded);
  }

  /**
   * The flag as a png; a gif of its name goes (its .bak stays), as the game takes a gif first. Not
   * the large one's: the game reads a large flag only as png, so its gif hides nothing.
   */
  private static void writeFlag(final Path flags, final String name, final BufferedImage flag)
      throws IOException {
    replace(flags.resolve(name + ".png"), to -> ImageIO.write(flag, "png", to.toFile()));
    if (!name.endsWith("_large")) {
      remove(flags.resolve(name + ".gif"));
    }
  }

  /** The picture at this height, keeping its shape and its see-through parts. */
  private static BufferedImage fitted(final BufferedImage picture, final int height) {
    // in halves first, as one big step down leaves a picture's lines jagged
    BufferedImage from = picture;
    while (from.getHeight() >= height * 2 && from.getWidth() >= 2) {
      from = drawn(from, from.getWidth() / 2, from.getHeight() / 2);
    }
    return drawn(
        from,
        Math.max(1, (int) Math.round(picture.getWidth() * height / (double) picture.getHeight())),
        height);
  }

  private static BufferedImage drawn(
      final BufferedImage picture, final int width, final int height) {
    final BufferedImage drawn = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = drawn.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
    g.drawImage(picture, 0, 0, width, height, null);
    g.dispose();
    return drawn;
  }

  /**
   * The flag's file as the game finds it (FlagIconImageFactory): a gif, the map's before the
   * game's own, then a png likewise; the ending is "", "_small", "_large" (png only), "_fade" or
   * "_convoy".
   */
  static Optional<URL> flag(final Path folder, final String nation, final String ending) {
    final List<String> names =
        "_large".equals(ending)
            ? List.of(nation + ending + ".png")
            : List.of(nation + ending + ".gif", nation + ending + ".png");
    for (final String name : names) {
      final Path file = folder.resolve("flags").resolve(name);
      if (Files.isRegularFile(file)) {
        try {
          return Optional.of(file.toUri().toURL());
        } catch (final MalformedURLException e) {
          // a file the game could not name either
        }
      }
      final Optional<URL> own = engineAsset("flags", name);
      if (own.isPresent()) {
        return own;
      }
    }
    return Optional.empty();
  }

  /**
   * Whether another game of the map, not the one in this file, has a nation of the name: the
   * games of a map share its flags, unit pictures and settings by the nations' names. Read as
   * text, as a map may have many big games.
   */
  static boolean otherGameHasNation(final Path folder, final Path xml, final String nation) {
    final Pattern player =
        Pattern.compile(
            "<player\\s[^>]*\\bname\\s*=\\s*[\"']"
                + Pattern.quote(nation.replace("&", "&amp;"))
                + "[\"']");
    try {
      for (final Path game : gamesOf(folder).values()) {
        if (!Files.isSameFile(game, xml) && player.matcher(readNotes(game)).find()) {
          return true;
        }
      }
      return false;
    } catch (final IOException e) {
      // games that cannot be read may name it: the safe answer keeps the old name's files
      return true;
    }
  }

  /**
   * Copies a renamed nation's pictures to its new name: its flags (flags/&lt;nation&gt;.png or
   * .gif, _small, _large, _fade, _convoy) and its folder of unit pictures. A picture there under
   * the new name keeps its first version as ".bak". Where the map has none but the game has its
   * own for the old name, eg the Germans' flag, those are copied, so the nation looks as before.
   * The old name keeps its pictures: {@link #removeNationFiles} takes them away once the game is
   * saved under the new name, unless another game's nation has them. A name that differs in its
   * letters' case only is the same file on Windows: those are renamed here.
   */
  static void copyNationFiles(
      final Path folder, final String old, final String renamed, final Collection<String> units)
      throws IOException {
    copyNationFiles(folder, old, renamed, units, List.of());
  }

  /**
   * As {@link #copyNationFiles(Path, String, String, Collection)}; a flag of another of the
   * nations whose name starts with the old name, eg Red_Army's for Red, is not the old nation's.
   */
  static void copyNationFiles(
      final Path folder,
      final String old,
      final String renamed,
      final Collection<String> units,
      final Collection<String> nations)
      throws IOException {
    final Path flags = folder.resolve("flags");
    for (final String name : names(flags)) {
      final Matcher matcher = flagOf(old).matcher(name);
      if (matcher.matches() && !isAnotherNations(name, old, nations)) {
        copy(flags.resolve(name), flags.resolve(renamed + matcher.group(1)));
      }
    }
    for (final String ending : List.of("", "_small", "_large", "_fade", "_convoy")) {
      for (final String type : List.of(".gif", ".png")) {
        copyEngineAsset(
            flags.resolve(renamed + ending + type),
            List.of("flags", old + ending + type),
            List.of("flags", renamed + ending + type));
      }
    }
    final Path from = folder.resolve("units").resolve(old);
    final Path to = folder.resolve("units").resolve(renamed);
    if (Files.isDirectory(from) && Files.exists(to) && Files.isSameFile(from, to)) {
      // the folder itself in the new letters
      copy(from, to);
    } else if (Files.isDirectory(from)) {
      final List<Path> pictures;
      try (Stream<Path> walk = Files.walk(from)) {
        pictures = walk.filter(Files::isRegularFile).toList();
      }
      for (final Path picture : pictures) {
        copy(picture, to.resolve(from.relativize(picture).toString()));
      }
    }
    // shortcut: of the game's own unit pictures only the unit, hit and disabled ones are copied,
    // not eg a technology's variants; list the game's folder if a map misses those
    for (final String unit : units) {
      for (final String ending : List.of("", "_hit", "_disabled")) {
        final String name = unit + ending + ".png";
        copyEngineAsset(
            to.resolve(name), List.of("units", old, name), List.of("units", renamed, name));
      }
    }
  }

  /** A nation's flags among the names in flags/, their ending as the group. */
  /**
   * The nation's files in the flags folder: its flag, and every variant named after it with an
   * underscore, the game's (_small, _large, _fade, _convoy) and a map's own (eg _star_fill, _flag,
   * _large_alt), which a decoration or a trigger may show; the rest of the name is the group.
   */
  private static Pattern flagOf(final String nation) {
    return Pattern.compile(
        Pattern.quote(nation) + "((?:_[^/\\\\]*)?\\.(?:png|gif))", Pattern.CASE_INSENSITIVE);
  }

  // eg "Red_Army.png" is Red_Army's, not Red's: another nation's name is a longer start of it
  private static boolean isAnotherNations(
      final String name, final String nation, final Collection<String> nations) {
    final String lower = name.toLowerCase(Locale.ROOT);
    return nations.stream()
        .filter(other -> !other.equalsIgnoreCase(nation))
        .filter(other -> other.length() > nation.length())
        .anyMatch(
            other ->
                lower.startsWith(other.toLowerCase(Locale.ROOT) + ".")
                    || lower.startsWith(other.toLowerCase(Locale.ROOT) + "_"));
  }

  /**
   * Takes a renamed nation's pictures under its old name away, after {@link #copyNationFiles}
   * and the game's save: they are under the new name now. Nothing where the names differ in
   * their letters' case only, as those were renamed.
   */
  static void removeNationFiles(final Path folder, final String old, final String renamed)
      throws IOException {
    removeNationFiles(folder, old, renamed, List.of());
  }

  /** As {@link #removeNationFiles(Path, String, String)}, another nation's flags left alone. */
  static void removeNationFiles(
      final Path folder, final String old, final String renamed, final Collection<String> nations)
      throws IOException {
    if (old.equalsIgnoreCase(renamed)) {
      return;
    }
    final Path flags = folder.resolve("flags");
    for (final String name : names(flags)) {
      if (flagOf(old).matcher(name).matches()
          && !isAnotherNations(name, old, nations)
          && writes(flags.resolve(name))) {
        Files.deleteIfExists(flags.resolve(name));
      }
    }
    final Path units = folder.resolve("units").resolve(old);
    if (Files.isDirectory(units)) {
      try (Stream<Path> walk = Files.walk(units)) {
        // deepest first: the files, then the folders they leave empty
        for (final Path left : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
          // a folder is no file to tell of
          if (Files.isDirectory(left) ? !listsOnly() : writes(left)) {
            Files.deleteIfExists(left);
          }
        }
      }
    }
  }

  private static void copy(final Path from, final Path to) throws IOException {
    if (Files.exists(to) && Files.isSameFile(from, to)) {
      // only the letters' case differs, which Windows takes for the same file: renamed, by way
      // of another name, as a move to itself is none
      if (!to.toRealPath().getFileName().equals(to.getFileName()) && writes(to)) {
        final Path between = from.resolveSibling(from.getFileName() + ".renaming");
        Files.move(from, between, StandardCopyOption.REPLACE_EXISTING);
        Files.move(between, to);
      }
      return;
    }
    if (writes(to)) {
      Files.createDirectories(to.getParent());
      backUp(to);
      Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  /** The game's own picture into the map, where the map has none and the game none of that name. */
  private static void copyEngineAsset(
      final Path to, final List<String> asset, final List<String> assetOfNewName)
      throws IOException {
    final Optional<URL> own = engineAsset(asset.toArray(String[]::new));
    if (own.isPresent()
        && !Files.exists(to)
        && engineAsset(assetOfNewName.toArray(String[]::new)).isEmpty()
        && writes(to)) {
      Files.createDirectories(to.getParent());
      try (java.io.InputStream in = own.get().openStream()) {
        Files.copy(in, to);
      }
    }
  }

  /**
   * Writes the map's whole picture, without its relief, as one png: the one loaded, else put
   * together from its base tiles (TripleA's Tile Image Reconstructor), eg for a paint program.
   *
   * @throws IOException also for a map without a picture, or one too big to hold in memory
   */
  static void savePicture(final MapFiles files, final Path file) throws IOException {
    saveWhole(files.picture(), files::tile, files, file, "The map has no picture in baseTiles.");
  }

  /** As {@link #savePicture} for the relief, the one loaded or put together from reliefTiles. */
  static void saveRelief(final MapFiles files, final Path file) throws IOException {
    saveWhole(
        files.relief(), files::reliefTile, files, file, "The map has no relief in reliefTiles.");
  }

  // the picture held, else its tiles read row by row as the png is written: any size
  private static void saveWhole(
      final Optional<BufferedImage> held,
      final BiFunction<Integer, Integer, Optional<Path>> tileAt,
      final MapFiles files,
      final Path file,
      final String none)
      throws IOException {
    final Dimension size = files.size();
    if (held.isPresent()) {
      replace(file, to -> ImageIO.write(held.get(), "png", to.toFile()));
      return;
    }
    if (tileAt.apply(0, 0).isEmpty() || size.width <= 0 || size.height <= 0) {
      throw new IOException(none);
    }
    replace(
        file,
        to -> {
          try {
            ImageIO.write(new TiledPicture(tileAt, size), "png", to.toFile());
          } catch (final UncheckedIOException e) {
            throw e.getCause();
          }
        });
  }

  /**
   * The picture shrunk as the game's small map, over the one there was as {@link #replace} does.
   * The game draws it as it is and only fills the land in its owners' colors over it
   * (SmallMapImageManager), so the sea and the coasts show a relief only when this picture has it.
   * The picture is asked for only when the file is written, not when a save just lists its files;
   * none writes nothing.
   */
  // shortcut: a save that only lists its files names the small map also where the picture would
  // be none (eg tiles that do not read); ask the picture there too if that misleads
  static void writeSmallMap(final Path folder, final Supplier<Optional<BufferedImage>> picture)
      throws IOException {
    final String kind = smallMapKind(folder).orElse("png");
    final Path file = folder.resolve(Constants.SMALL_MAP_FILENAME + "." + kind);
    if (!writes(file)) {
      return;
    }
    final Optional<BufferedImage> shown = picture.get();
    if (shown.isPresent()) {
      final BufferedImage small = shrunk(shown.get(), SMALL_MAP_WIDTH);
      replace(file, to -> ImageIO.write(small, kind.equals("png") ? "png" : "jpeg", to.toFile()));
    }
  }

  /** Whether the map has a small map's file, maybe made by hand. */
  static boolean hasSmallMap(final Path folder) {
    return smallMapKind(folder).isPresent();
  }

  /** The ending of the small map's file the game takes: the first there is of jpeg, jpg, png. */
  private static Optional<String> smallMapKind(final Path folder) {
    return Arrays.stream(Constants.SMALL_MAP_EXTENSIONS)
        .filter(
            ending -> Files.exists(folder.resolve(Constants.SMALL_MAP_FILENAME + "." + ending)))
        .findFirst();
  }

  /**
   * The picture shrunk as the map's preview.png at the top of the map, which the map server shows
   * in the list of maps to download; over the one there was as {@link #replace} does.
   */
  static void writePreview(final Path root, final BufferedImage picture) throws IOException {
    final BufferedImage small = shrunk(picture, PREVIEW_WIDTH);
    replace(root.resolve(PREVIEW_FILE), to -> ImageIO.write(small, "png", to.toFile()));
  }

  /**
   * A picture for each unit type of the nation that neither the game nor the map has: the game's
   * picture of the unit for the {@value #BASE_NATION} in the nation's color, else a disc in its
   * color with the unit's first letter.
   */
  static void writeUnitPictures(
      final Path folder, final String nation, final Color color, final Collection<String> units)
      throws IOException {
    for (final String unit : units) {
      final Path file = unitPicture(folder, nation, unit);
      if (engineAsset("units", nation, unit + ".png").isEmpty() && !Files.exists(file)) {
        final Optional<URL> base = engineAsset("units", BASE_NATION, unit + ".png");
        final Optional<BufferedImage> basePicture =
            base.isPresent() ? Optional.ofNullable(ImageIO.read(base.get())) : Optional.empty();
        writeUnitPicture(
            folder,
            nation,
            unit,
            basePicture.map(p -> tint(p, color)).orElseGet(() -> newUnitPicture(unit, color)));
      }
    }
  }

  /**
   * The nation's unit types the game finds no picture for and so draws as a placeholder
   * (UnitImageFactory.getBaseImageUrl): none in the map's units/&lt;nation&gt;/ nor in units/, and
   * none among the game's own for the nation or for all.
   *
   * @param forAll the {@link #names} in the map's units folder, listed once for all nations
   */
  static List<String> unitsWithoutPicture(
      final Path folder,
      final Set<String> forAll,
      final String nation,
      final Collection<String> units) {
    final Set<String> own = names(folder.resolve("units").resolve(nation));
    return units.stream()
        .filter(unit -> !own.contains(unit + ".png") && !forAll.contains(unit + ".png"))
        .filter(unit -> engineAsset("units", nation, unit + ".png").isEmpty())
        .filter(unit -> engineAsset("units", unit + ".png").isEmpty())
        .toList();
  }

  /** The names of what is in the folder, in one listing as a big map has thousands of pictures. */
  static Set<String> names(final Path folder) {
    try (Stream<Path> files = Files.list(folder)) {
      return files.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
    } catch (final IOException | UncheckedIOException expected) {
      // no such folder: nothing there
      return Set.of();
    }
  }

  private static Path unitPicture(final Path folder, final String nation, final String unit) {
    return folder.resolve("units").resolve(nation).resolve(unit + ".png");
  }

  /**
   * Writes the picture as the nation's units of the type show it, over the one there was, whose
   * first version stays as ".bak".
   */
  static void writeUnitPicture(
      final Path folder, final String nation, final String unit, final BufferedImage picture)
      throws IOException {
    final Path file = unitPicture(folder, nation, unit);
    if (!writes(file)) {
      return;
    }
    Files.createDirectories(file.getParent());
    backUp(file);
    ImageIO.write(picture, "png", file.toFile());
  }

  /**
   * The nation's units of the type as the game shows them again: the map's picture of them deleted,
   * then one of {@link #writeUnitPictures} where the game has none.
   */
  static void restoreUnitPicture(
      final Path folder, final String nation, final Color color, final String unit)
      throws IOException {
    remove(unitPicture(folder, nation, unit));
    writeUnitPictures(folder, nation, color, List.of(unit));
  }

  /**
   * The picture in the color: each pixel takes the color's hue and saturation and keeps its own
   * brightness and transparency, so shading and outlines stay.
   */
  static BufferedImage tint(final BufferedImage image, final Color color) {
    final float[] hsb = Color.RGBtoHSB(color.getRed(), color.getGreen(), color.getBlue(), null);
    final BufferedImage tinted =
        new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
    for (int x = 0; x < image.getWidth(); x++) {
      for (int y = 0; y < image.getHeight(); y++) {
        final int argb = image.getRGB(x, y);
        final float brightness =
            Color.RGBtoHSB((argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF, null)[2];
        tinted.setRGB(
            x, y, (argb & 0xFF000000) | (Color.HSBtoRGB(hsb[0], hsb[1], brightness) & 0xFFFFFF));
      }
    }
    return tinted;
  }

  /**
   * The unit pictures in a folder, eg another map's {@code units/<nation>}: each picture named like
   * one of the unit types (case does not matter) as it is, by unit type; the others' names.
   */
  static UnitPictures readUnitPictures(final Path folder, final Collection<String> unitTypes)
      throws IOException {
    final Map<String, String> byLowerName = new LinkedHashMap<>();
    unitTypes.forEach(unit -> byLowerName.put(unit.toLowerCase(Locale.ROOT), unit));
    final Map<String, BufferedImage> found = new LinkedHashMap<>();
    final List<String> unknown = new ArrayList<>();
    try (Stream<Path> files = Files.list(folder)) {
      for (final Path file : files.sorted().toList()) {
        final String name = file.getFileName().toString();
        final int dot = name.lastIndexOf('.');
        if (dot <= 0
            || !List.of("png", "gif", "jpg", "jpeg")
                .contains(name.substring(dot + 1).toLowerCase(Locale.ROOT))) {
          continue;
        }
        final String unit = byLowerName.get(name.substring(0, dot).toLowerCase(Locale.ROOT));
        final Optional<BufferedImage> image =
            unit == null ? Optional.empty() : readPicture(file);
        if (image.isPresent()) {
          found.put(unit, image.get());
        } else {
          unknown.add(name);
        }
      }
    }
    return new UnitPictures(found, unknown);
  }

  /** The picture in the file, empty when it is no picture or broken, so the others still come. */
  private static Optional<BufferedImage> readPicture(final Path file) {
    try {
      return Optional.ofNullable(ImageIO.read(file.toFile()));
    } catch (final IOException expected) {
      return Optional.empty();
    }
  }

  /**
   * Unit pictures read from a folder, {@link #readUnitPictures}.
   *
   * @param unknown the pictures named like no unit type, or named like one but not readable
   */
  record UnitPictures(Map<String, BufferedImage> byUnit, List<String> unknown) {}

  /**
   * The picture as a unit's: one larger than a unit shrunk to fit, keeping its shape, in the middle
   * of a clear square of a unit's size; a smaller one as it is.
   */
  static BufferedImage toUnitSize(final BufferedImage image, final Dimension unit) {
    if (image.getWidth() <= unit.width && image.getHeight() <= unit.height) {
      return image;
    }
    final double scale =
        Math.min(unit.width / (double) image.getWidth(), unit.height / (double) image.getHeight());
    final BufferedImage scaled =
        fitted(image, Math.max(1, (int) Math.round(image.getHeight() * scale)));
    final BufferedImage unitPicture =
        new BufferedImage(unit.width, unit.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = unitPicture.createGraphics();
    g.drawImage(
        scaled,
        (unit.width - scaled.getWidth()) / 2,
        (unit.height - scaled.getHeight()) / 2,
        null);
    g.dispose();
    return unitPicture;
  }

  /**
   * Whether the picture is clearly bigger than a unit of this size, so that it would cover its
   * neighbours on the map: more than a quarter wider or taller.
   */
  static boolean isBiggerThanUnit(final BufferedImage image, final Dimension unit) {
    return image.getWidth() > unit.width * 1.25 || image.getHeight() > unit.height * 1.25;
  }

  private static BufferedImage newUnitPicture(final String unit, final Color color) {
    final BufferedImage picture =
        new BufferedImage(UNIT_SIZE, UNIT_SIZE, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(color);
    g.fillOval(4, 4, UNIT_SIZE - 8, UNIT_SIZE - 8);
    g.setColor(color.darker().darker());
    g.drawOval(4, 4, UNIT_SIZE - 8, UNIT_SIZE - 8);
    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 20));
    final String letter = unit.substring(0, 1).toUpperCase(Locale.ROOT);
    final FontMetrics metrics = g.getFontMetrics();
    g.setColor(isDark(color) ? Color.WHITE : Color.BLACK);
    g.drawString(
        letter,
        (UNIT_SIZE - metrics.stringWidth(letter)) / 2,
        (UNIT_SIZE - metrics.getHeight()) / 2 + metrics.getAscent());
    g.dispose();
    return picture;
  }

  private static boolean isDark(final Color color) {
    return color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114 < 128_000;
  }

  /** A picture among the game's own assets, which the game takes when a map has none. */
  static Optional<URL> engineAsset(final String... path) {
    return Optional.ofNullable(
        MapFolder.class.getClassLoader().getResource(ResourceLoader.getAssetsFileLocation(path)));
  }

  /** A text file as the game reads it: a .properties file as ISO-8859-1, the others as UTF-8. */
  static String readText(final Path file) throws IOException {
    return Files.readString(file, charsetOf(file));
  }

  /**
   * A game's notes as TripleA shows them (FileUtils.readContents): UTF-8, else ISO-8859-1, so old
   * notes open. Only notes: another file is written back as read, eg an XML under its declaration.
   */
  static String readNotes(final Path file) throws IOException {
    final byte[] bytes = Files.readAllBytes(file);
    return new String(
        bytes, isUtf8(bytes) ? StandardCharsets.UTF_8 : StandardCharsets.ISO_8859_1);
  }

  /** Whether the bytes read as UTF-8. */
  static boolean isUtf8(final byte[] bytes) {
    try {
      StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
      return true;
    } catch (final CharacterCodingException e) {
      return false;
    }
  }

  /**
   * Writes a text file as {@link #replace} does, as the game reads it: in a .properties file a
   * character beyond ISO-8859-1 as a unicode escape like the game's own files have.
   */
  static void replaceText(final Path file, final String text) throws IOException {
    final Charset charset = charsetOf(file);
    final StringBuilder written = new StringBuilder(text.length());
    for (final char c : text.toCharArray()) {
      written.append(
          charset.equals(StandardCharsets.UTF_8) || c <= 0xFF
              ? String.valueOf(c)
              : String.format("\\u%04X", (int) c));
    }
    replace(file, to -> Files.writeString(to, written, charset));
  }

  private static Charset charsetOf(final Path file) {
    return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".properties")
        ? StandardCharsets.ISO_8859_1
        : StandardCharsets.UTF_8;
  }

  /**
   * Writes a file anew without risk: the file as it was before the map maker first replaced it
   * stays next to it as ".bak", and the new one is written beside it first, so a failed write loses
   * nothing.
   */
  static void replace(final Path file, final ContentWriter writer) throws IOException {
    if (!writes(file)) {
      return;
    }
    backUp(file);
    final Path written = file.resolveSibling(file.getFileName() + ".saving");
    Files.deleteIfExists(written);
    writer.write(written);
    if (!Files.exists(written) || Files.size(written) == 0) {
      throw new IOException("Could not write " + written);
    }
    Files.move(written, file, StandardCopyOption.REPLACE_EXISTING);
  }

  private static void backUp(final Path file) throws IOException {
    if (!Files.exists(file)) {
      return;
    }
    final Path backup = backupOf(file);
    if (!Files.exists(backup)) {
      Files.createDirectories(backup.getParent());
      Files.copy(file, backup);
    }
  }

  // the Backups folder's property, for the tests: the developer's own backups stay untouched
  static final String BACKUPS_PROPERTY = "eddies.backups";
  // names the map a backup folder belongs to, as two maps may be called the same
  private static final String ORIGIN = ".origin";

  /**
   * The editor's Backups folder, where the first version of each file a save changes is kept,
   * out of the map's folder so that a copied or uploaded map holds the map alone: the user's
   * eddies-map-editor/Backups, or what the property eddies.backups says.
   */
  static Path backupsFolder() {
    return Optional.ofNullable(System.getProperty(BACKUPS_PROPERTY))
        .filter(set -> !set.isBlank())
        .map(Path::of)
        .orElseGet(
            () -> Path.of(System.getProperty("user.home"), "eddies-map-editor", "Backups"));
  }

  /**
   * The map's own folder in Backups, named like the map's folder; a second map of that name gets
   * "-2" and so on, as a .origin file in each names the map folder it belongs to.
   */
  static Path backupFolderOf(final Path mapFolder) throws IOException {
    final Path root = mapFolder.toAbsolutePath().normalize();
    final String base = Optional.ofNullable(root.getFileName()).map(Path::toString).orElse("map");
    final Path backups = backupsFolder();
    for (int n = 1; n < 1000; n++) {
      final Path folder = backups.resolve(n == 1 ? base : base + "-" + n);
      final Path origin = folder.resolve(ORIGIN);
      if (!Files.exists(folder)) {
        Files.createDirectories(folder);
        Files.writeString(origin, root.toString());
        return folder;
      }
      if (Files.isRegularFile(origin) && Files.readString(origin).strip().equals(root.toString())) {
        return folder;
      }
    }
    throw new IOException("No room for the backups of " + root + " in " + backups);
  }

  /**
   * Where a file's first version is kept: in the map's folder in Backups, under the file's path
   * in the map, named with ".bak"; eg Backups/my_map/games/my_map.xml.bak. The map's folder is the
   * nearest above the file with a map.yml, map.properties, polygons.txt or games folder.
   */
  static Path backupOf(final Path file) throws IOException {
    final Path absolute = file.toAbsolutePath().normalize();
    final Path root = mapFolderOf(absolute);
    return backupFolderOf(root)
        .resolve(root.relativize(absolute).toString() + ".bak");
  }

  private static Path mapFolderOf(final Path file) {
    final Path parent = Optional.ofNullable(file.getParent()).orElse(file);
    Path candidate = parent;
    for (int up = 0; candidate != null && up < 8; up++, candidate = candidate.getParent()) {
      if (Files.isRegularFile(candidate.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME))
          || Files.isRegularFile(candidate.resolve("map.properties"))
          || Files.isRegularFile(candidate.resolve("polygons.txt"))
          || Files.isDirectory(candidate.resolve("games"))) {
        return candidate;
      }
    }
    return parent;
  }

  /** Deletes a file as {@link #replace} replaces one: the first version stays as ".bak". */
  static void remove(final Path file) throws IOException {
    if (Files.exists(file) && writes(file)) {
      backUp(file);
      Files.deleteIfExists(file);
    }
  }

  /** Writes a file's content to the path given. */
  @FunctionalInterface
  interface ContentWriter {
    void write(Path to) throws IOException;
  }

  // while a save runs on this thread: the files it writes, makes or removes. Per thread, as
  // imports write on others meanwhile
  private static final ThreadLocal<Noted> NOTED = new ThreadLocal<>();

  /** The files of a save in its order; one that only lists them changes nothing on disk. */
  private static final class Noted {
    private final Set<Path> files = new LinkedHashSet<>();
    private final boolean listsOnly;

    private Noted(final boolean listsOnly) {
      this.listsOnly = listsOnly;
    }
  }

  /** What a save does to the map's folder, with the methods of this class. */
  @FunctionalInterface
  interface Save {
    void run() throws IOException;
  }

  /** Runs the save; the files it wrote, made or removed, in its order. */
  static List<Path> written(final Save save) throws IOException {
    return noted(save, new Noted(false));
  }

  /**
   * The files the save would write, make or remove, in its order, by running it with nothing
   * written: so the list is the save's own, whatever it compares to find them.
   */
  static List<Path> wouldWrite(final Save save) throws IOException {
    return noted(save, new Noted(true));
  }

  private static List<Path> noted(final Save save, final Noted noted) throws IOException {
    // a save asked for its files while it runs, eg by a listener, finds the one before again
    final Noted before = NOTED.get();
    NOTED.set(noted);
    try {
      save.run();
    } finally {
      NOTED.set(before);
    }
    return List.copyOf(noted.files);
  }

  /** Notes the file for the save that runs; false if that save only lists its files. */
  private static boolean writes(final Path file) {
    final Optional<Noted> noted = Optional.ofNullable(NOTED.get());
    noted.ifPresent(n -> n.files.add(file));
    return !listsOnly();
  }

  private static boolean listsOnly() {
    return Optional.ofNullable(NOTED.get()).filter(n -> n.listsOnly).isPresent();
  }

  /** The folder, made unless the save that runs only lists its files. */
  private static Path made(final Path folder) throws IOException {
    return listsOnly() ? folder : Files.createDirectories(folder);
  }

  /** The folders of pictures the game looks for in a map, with what they hold. */
  static final Map<String, String> PICTURE_FOLDERS =
      Map.of(
          "PUs", "The PU coins on the territories, one for each value.",
          "territoryNames", "Territory names as pictures, in place of the drawn ones.",
          "territoryEffects", "The markers of territory effects, eg a forest.",
          "dice", "The dice in battles: thrown, hits and ignored.",
          "misc", "Victory city and blockade markers, the mouse pointer and decorations.");

  /**
   * The pictures the game looks for in one of the {@link #PICTURE_FOLDERS} for this game, eg 3.png
   * in PUs for a territory worth 3; the game draws its own where one is missing.
   */
  static List<String> picturesFor(final String folderName, final Game game) {
    return switch (folderName) {
      case "PUs" ->
          MapXml.territories(game).stream()
              .map(t -> MapXml.production(game, t))
              .filter(value -> value > 0)
              .distinct()
              .sorted()
              .map(value -> value + ".png")
              .toList();
      case "territoryNames" ->
          MapXml.territories(game).stream().map(t -> t.replace(' ', '_') + ".png").toList();
      case "territoryEffects" ->
          Optional.ofNullable(game.getTerritoryEffectList())
              .map(TerritoryEffectList::getTerritoryEffects)
              .orElse(List.of())
              .stream()
              .map(TerritoryEffectList.TerritoryEffect::getName)
              .flatMap(effect -> Stream.of(effect + ".png", effect + "_large.png"))
              .toList();
      case "dice" ->
          IntStream.rangeClosed(
                  1,
                  Optional.ofNullable(game.getDiceSides()).map(DiceSides::getValue).orElse(6))
              .boxed()
              .flatMap(side -> Stream.of("", "_hit", "_ignored").map(kind -> side + kind + ".png"))
              .toList();
      case "misc" ->
          List.of(
              "vc.png",
              "blockade.png",
              "cursor.gif",
              "error.gif",
              "warning.gif",
              "non-withdrawable.png",
              "non-withdrawable_small.png");
      default -> List.of();
    };
  }

  /** Copies the file into the map as {@link #replace} writes one, eg a sound. */
  static void copyInto(final Path source, final Path target) throws IOException {
    Files.createDirectories(target.getParent());
    replace(target, to -> Files.copy(source, to));
  }

  /**
   * The picture written as the target's kind, eg PUs/3.png from a jpg, as {@link #replace} writes
   * a file. A gif for a gif is copied as it is: written anew, a moving one, eg the mouse pointer,
   * would keep its first picture only.
   *
   * @throws IOException also for a file that is no picture
   */
  static void importPicture(final Path source, final Path target) throws IOException {
    if (isGif(source) && isGif(target)) {
      copyInto(source, target);
      return;
    }
    final BufferedImage picture = ImageIO.read(source.toFile());
    if (picture == null) {
      throw new IOException(source.getFileName() + " is no picture");
    }
    writePicture(picture, target);
  }

  private static boolean isGif(final Path file) {
    return file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".gif");
  }

  /** The picture written as the target's kind, as {@link #replace} writes one. */
  static void writePicture(final BufferedImage picture, final Path target) throws IOException {
    final String name = target.getFileName().toString();
    final String kind = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    Files.createDirectories(target.getParent());
    // a jpg has no see-through parts, which png and gif keep
    replace(target, to -> ImageIO.write(picture, kind, to.toFile()));
  }

  /**
   * Gives the game of this XML file a new name in the map.yml, the name the game lists it by; every
   * other entry of the file stays.
   *
   * @throws IOException also for a map.yml that does not read
   */
  static void renameGame(final Path yamlFile, final String xmlFileName, final String gameName)
      throws IOException {
    final Map<String, Object> yaml = readYaml(yamlFile);
    if (yaml.get("games") instanceof List<?> games) {
      for (final Object game : games) {
        if (game instanceof Map<?, ?> entry
            && xmlFileName.equals(entry.get("file_name"))) {
          @SuppressWarnings("unchecked")
          final Map<String, Object> named = (Map<String, Object>) entry;
          named.put("game_name", gameName.strip());
        }
      }
    }
    replaceText(yamlFile, YamlWriter.writeToString(yaml));
  }

  /**
   * What the map's map.yml says of the map itself.
   *
   * @param name map_name, the name in the list of maps to download; "" without one
   * @param version version, "a simple number" the map's maker raises with an update; "" without
   */
  record MapDetails(String name, String version) {}

  /**
   * The map's name and version in the map.yml at its top.
   *
   * @throws IOException for a map without a map.yml, or one that does not read
   */
  static MapDetails mapDetails(final Path root) throws IOException {
    final Map<String, Object> yaml = readYaml(yamlOf(root));
    return new MapDetails(
        Objects.toString(yaml.get(MAP_NAME_KEY), "").strip(),
        Objects.toString(yaml.get(VERSION_KEY), "").strip());
  }

  /** Gives the map a new name in its map.yml; every other entry of the file stays. */
  static void setMapName(final Path root, final String name) throws IOException {
    setMapDetail(root, MAP_NAME_KEY, name.strip());
  }

  /**
   * Renames the map in its map.yml, as Rename map does with the game: the map's name when it was
   * the old name or the map has this one game, and the game's entry when it was the old name.
   * A map without a map.yml is left as it is.
   *
   * @param xmlFileName the game's file, as map.yml lists it; empty for a game not saved yet
   */
  static void renameMap(
      final Path root,
      final Optional<String> xmlFileName,
      final String oldName,
      final String newName)
      throws IOException {
    final Path yamlFile = root.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME);
    if (!Files.isRegularFile(yamlFile)) {
      return;
    }
    final Map<String, Object> yaml = readYaml(yamlFile);
    final List<?> games = yaml.get("games") instanceof List<?> listed ? listed : List.of();
    final String before = oldName.strip();
    final String after = newName.strip();
    if (games.size() <= 1 || Objects.toString(yaml.get(MAP_NAME_KEY), "").strip().equals(before)) {
      yaml.put(MAP_NAME_KEY, after);
    }
    for (final Object game : games) {
      if (game instanceof Map<?, ?> entry
          && xmlFileName.map(name -> name.equals(entry.get("file_name"))).orElse(false)
          && Objects.toString(entry.get("game_name"), "").strip().equals(before)) {
        @SuppressWarnings("unchecked")
        final Map<String, Object> named = (Map<String, Object>) entry;
        named.put("game_name", after);
      }
    }
    replaceText(yamlFile, YamlWriter.writeToString(yaml));
  }

  /**
   * Sets the map's version in its map.yml, a whole number as one (as TripleA's own example has
   * it), other text as typed, none for a blank one; every other entry of the file stays.
   */
  static void setMapVersion(final Path root, final String version) throws IOException {
    final String typed = version.strip();
    if (typed.isEmpty()) {
      final Path yamlFile = yamlOf(root);
      final Map<String, Object> yaml = readYaml(yamlFile);
      yaml.remove(VERSION_KEY);
      replaceText(yamlFile, YamlWriter.writeToString(yaml));
      return;
    }
    setMapDetail(
        root, VERSION_KEY, WHOLE_NUMBER.matcher(typed).matches() ? Integer.valueOf(typed) : typed);
  }

  /** Whether the version is what TripleA's guide asks for: a whole number, eg 1. */
  static boolean isWholeNumber(final String version) {
    return WHOLE_NUMBER.matcher(version.strip()).matches();
  }

  /** The version after this one: its whole number raised by one, 1 for none. */
  static String raised(final String version) {
    final Matcher number = WHOLE_NUMBER.matcher(version.strip());
    return String.valueOf(number.lookingAt() ? Integer.parseInt(number.group()) + 1 : 1);
  }

  /**
   * A free-form version with its last number raised by one, keeping its figures: 0.020 becomes
   * 0.021, 1.9 becomes 1.10, 2b stays 2b as its number is not last; one without a number stays.
   */
  static String raisedLast(final String version) {
    final Matcher last = LAST_NUMBER.matcher(version);
    if (!last.find()) {
      return version;
    }
    final String number = last.group(1);
    final String raised = new java.math.BigInteger(number).add(java.math.BigInteger.ONE).toString();
    final String padded = "0".repeat(Math.max(0, number.length() - raised.length())) + raised;
    return version.substring(0, last.start(1)) + padded + version.substring(last.end(1));
  }

  /**
   * The game file's own version, {@code <info version="…">}: TripleA's upload guide recommends
   * raising it with each update, though the engine does not read it.
   */
  static Optional<String> gameVersion(final Path gameXml) throws IOException {
    final Matcher found = INFO_VERSION.matcher(readText(gameXml));
    return found.find() ? Optional.of(found.group(2)) : Optional.empty();
  }

  /**
   * Sets the game file's own version in its text, so the rest of the file stays as it is; blank
   * takes the attribute out. The model drops the attribute, so a save keeps what the file has.
   */
  static void setGameVersion(final Path gameXml, final String version) throws IOException {
    final String xml = readText(gameXml);
    final Matcher found = INFO_VERSION.matcher(xml);
    final String value = version.strip();
    final String changed;
    if (found.find()) {
      changed =
          value.isEmpty()
              ? xml.substring(0, found.start(1)) + xml.substring(found.end())
              : xml.substring(0, found.start(2)) + escapeXml(value) + xml.substring(found.end(2));
    } else if (value.isEmpty()) {
      return;
    } else {
      final Matcher info = INFO_TAG.matcher(xml);
      if (!info.find()) {
        throw new IOException("The game file has no <info> element to hold the version.");
      }
      changed =
          xml.substring(0, info.end(1))
              + " version=\""
              + escapeXml(value)
              + "\""
              + xml.substring(info.end(1));
    }
    if (!changed.equals(xml)) {
      replaceText(gameXml, changed);
    }
  }

  private static String escapeXml(final String text) {
    return text.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
  }

  private static void setMapDetail(final Path root, final String key, final Object value)
      throws IOException {
    final Path yamlFile = yamlOf(root);
    final Map<String, Object> yaml = readYaml(yamlFile);
    // a new entry goes before the games, as in TripleA's example; one there keeps its place
    final Map<String, Object> ordered = new LinkedHashMap<>();
    for (final Map.Entry<String, Object> entry : yaml.entrySet()) {
      if (entry.getKey().equals("games")) {
        ordered.putIfAbsent(key, value);
      }
      ordered.put(entry.getKey(), entry.getValue());
    }
    ordered.put(key, value);
    replaceText(yamlFile, YamlWriter.writeToString(ordered));
  }

  private static Path yamlOf(final Path root) throws IOException {
    final Path yamlFile = root.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME);
    if (!Files.isRegularFile(yamlFile)) {
      throw new IOException("The map has no map.yml");
    }
    return yamlFile;
  }

  /**
   * The files in the map's folder that are no part of the map: the ".bak" of a file's first
   * version, as the editor kept it there before 0.1.92, and what a save that failed left; {@link
   * #zip} leaves them out.
   */
  static List<Path> leftovers(final Path root) throws IOException {
    try (Stream<Path> walk = Files.walk(root)) {
      return walk.filter(Files::isRegularFile).filter(MapFolder::isLeftover).sorted().toList();
    } catch (final UncheckedIOException e) {
      throw e.getCause();
    }
  }

  private static boolean isLeftover(final Path file) {
    final String name = file.getFileName().toString();
    return name.endsWith(".bak") || name.endsWith(".saving");
  }

  /**
   * The map.yml as its entries, to change and write back with every other entry; its comments are
   * lost, kept in the .bak {@link #replaceText} leaves.
   */
  private static Map<String, Object> readYaml(final Path yamlFile) throws IOException {
    try {
      return new LinkedHashMap<>(YamlReader.readMap(readText(yamlFile)));
    } catch (final YamlReader.InvalidYamlFormatException | ClassCastException e) {
      throw new IOException(yamlFile.getFileName() + " does not read: " + e.getMessage(), e);
    }
  }

  /**
   * A file in the Draw tool's draw/ folder beside the map's files ({@link MapFiles#LAND_FILE}),
   * also in a folder of it, eg its pictures.
   */
  private static boolean isDrawLayer(final Path folder, final Path file) {
    for (Path parent = file.getParent();
        parent != null && parent.startsWith(folder) && !parent.equals(folder);
        parent = parent.getParent()) {
      final Path map = parent.getParent();
      if (parent.getFileName() != null
          && parent.getFileName().toString().equals("draw")
          && map != null
          && (map.equals(folder) || Files.isRegularFile(map.resolve("map.properties")))) {
        return true;
      }
    }
    return false;
  }

  /** Packs the folder into a zip, as the map server takes a map; returns the number of files. */
  static int zip(final Path folder, final Path zipFile) throws IOException {
    final List<Path> files;
    try (Stream<Path> walk = Files.walk(folder)) {
      files =
          walk.filter(Files::isRegularFile)
              // a file's first version, and what a save that failed left
              .filter(f -> !isLeftover(f))
              // the Draw tool's layers, kept to paint on, which the game does not read
              .filter(f -> !isDrawLayer(folder, f))
              .filter(f -> !f.toAbsolutePath().equals(zipFile.toAbsolutePath()))
              // a clone's .git, .github, .gitignore: no part of the map
              .filter(
                  f ->
                      StreamSupport.stream(folder.relativize(f).spliterator(), false)
                          .noneMatch(part -> part.toString().startsWith(".")))
              .toList();
    }
    try (OutputStream out = Files.newOutputStream(zipFile);
        ZipOutputStream zip = new ZipOutputStream(out)) {
      final Path base = folder.getParent() == null ? folder : folder.getParent();
      for (final Path file : files) {
        zip.putNextEntry(new ZipEntry(base.relativize(file).toString().replace('\\', '/')));
        Files.copy(file, zip);
        zip.closeEntry();
      }
    }
    return files.size();
  }

  /** Starts TripleA once more with the game, which it launches at once, to play it. */
  static void playtest(final Path gameXml) throws IOException {
    final String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
    final String mainClass = Services.loadAny(ApplicationContext.class).getMainClass().getName();
    new ProcessBuilder(
            java,
            "-classpath",
            System.getProperty("java.class.path"),
            "-D" + CliProperties.TRIPLEA_GAME + "=" + gameXml.toAbsolutePath(),
            mainClass)
        .inheritIO()
        .start();
  }

  /**
   * The picture as the resource's icons, fitted keeping its shape into the squares the game shows
   * them in: {@code resources/<resource>.png} and {@code _large.png}; their first versions stay as
   * ".bak".
   */
  static void writeResourceIcon(
      final Path folder, final String resource, final BufferedImage picture) throws IOException {
    final Path icons = Files.createDirectories(folder.resolve("resources"));
    for (final Map.Entry<String, Integer> size : Map.of(".png", 20, "_large.png", 48).entrySet()) {
      final int side = size.getValue();
      final double scale =
          Math.min(side / (double) picture.getWidth(), side / (double) picture.getHeight());
      final int width = Math.max(1, (int) Math.round(picture.getWidth() * scale));
      final int height = Math.max(1, (int) Math.round(picture.getHeight() * scale));
      final BufferedImage icon = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
      final Graphics2D g = icon.createGraphics();
      g.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
      g.drawImage(picture, (side - width) / 2, (side - height) / 2, width, height, null);
      g.dispose();
      replace(
          icons.resolve(resource + size.getKey()),
          file -> ImageIO.write(icon, "png", file.toFile()));
    }
  }
}
