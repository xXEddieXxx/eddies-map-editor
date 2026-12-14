package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.TexturePaint;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * The textures a territory can be filled with in the relief: premade ones, drawn here so they are
 * free to share, seamless and the same on every run, and the map's own pictures in its textures
 * folder. Most premade ones are strokes that let the owner's color through; {@link #COVERING} are
 * opaque ground, eg for impassable land. TripleA has no textures; the relief the editor makes has
 * them baked in.
 */
final class Textures {
  static final String FOLDER = "textures";
  static final List<String> PREMADE =
      List.of(
          "Open sea",
          "Coastal sea",
          "Grass",
          "Forest",
          "Hills",
          "Mountains",
          "Desert",
          "Swamp",
          "Snow",
          "Rock",
          "Ice",
          "Sand");
  /** The premade fills for the sea; the other premade ones are for land. */
  static final List<String> SEA = List.of("Open sea", "Coastal sea");
  /** The premade fills that cover the owner's color: ground, not strokes. */
  static final List<String> COVERING = List.of("Rock", "Ice", "Sand");
  static final int SIZE = 256;
  // mountains are big marks: a bigger tile repeats less visibly
  private static final int MOUNTAINS_SIZE = 512;
  private static final List<String> KINDS = List.of("png", "gif", "jpg");
  private static final Map<String, BufferedImage> MADE = new ConcurrentHashMap<>();
  // the open map's own pictures, read again only when changed (guarded by the class)
  private static final Map<Path, Read> READ = new HashMap<>();
  private static Optional<Path> readFrom = Optional.empty();
  // a menu's tile of a texture
  private static final int ICON = 48;
  // the strokes: dark and nearly without color, as color shows the owner
  private static final Color INK = new Color(50, 44, 38, 140);
  private static final Color WATER_INK = new Color(40, 62, 88, 130);
  // hachures and shade ticks: lighter, so a mark's outline leads
  private static final Color HATCH = new Color(50, 44, 38, 90);
  // a crown's faint fill
  private static final Color SHADE = new Color(50, 44, 38, 35);
  // how far a mark may stand off its square's middle, in squares
  private static final double JITTER = 0.45;

  private Textures() {}

  /** A texture on a territory: its picture, repeated over the map from the offset on. */
  record Fill(BufferedImage picture, Point offset) {
    TexturePaint paint() {
      return new TexturePaint(
          picture, new Rectangle(offset.x, offset.y, picture.getWidth(), picture.getHeight()));
    }
  }

  /** The premade textures, then the map's own by file name. */
  static List<String> names(final MapFiles files) {
    return Stream.concat(PREMADE.stream(), own(files).stream()).toList();
  }

  /** The pictures in the map's textures folder, by file name, eg "lava.png". */
  static List<String> own(final MapFiles files) {
    final Optional<Path> folder = files.folder().map(f -> f.resolve(FOLDER));
    if (folder.isEmpty() || !Files.isDirectory(folder.get())) {
      return List.of();
    }
    try (Stream<Path> listed = Files.list(folder.get())) {
      return listed
          .map(p -> p.getFileName().toString())
          .filter(name -> KINDS.contains(kind(name)))
          .sorted()
          .toList();
    } catch (final IOException e) {
      return List.of();
    }
  }

  private static String kind(final String fileName) {
    return fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
  }

  /** The texture's picture; empty for an own one that is gone or does not read. */
  static Optional<BufferedImage> picture(final MapFiles files, final String name) {
    if (PREMADE.contains(name)) {
      return Optional.of(premade(name));
    }
    return files
        .folder()
        .map(f -> f.resolve(FOLDER).resolve(name))
        .filter(Files::isRegularFile)
        .flatMap(Textures::read);
  }

  /**
   * A tile of the texture for a menu, eg the Paint menu's: its first 48 px as on the map, on the
   * color it lies on there, as most are strokes on a see-through ground.
   */
  static Optional<BufferedImage> icon(final MapFiles files, final String name, final Color ground) {
    return picture(files, name)
        .map(
            picture -> {
              final BufferedImage icon = new BufferedImage(ICON, ICON, BufferedImage.TYPE_INT_RGB);
              final Graphics2D g = icon.createGraphics();
              g.setColor(ground);
              g.fillRect(0, 0, ICON, ICON);
              g.drawImage(picture, 0, 0, null);
              g.dispose();
              return icon;
            });
  }

  /**
   * The picture, read again only when the file changed, as the map asks after every change; the
   * pictures of another map's folder are forgotten.
   */
  private static synchronized Optional<BufferedImage> read(final Path file) {
    final Optional<Path> folder = Optional.ofNullable(file.getParent());
    if (!folder.equals(readFrom)) {
      READ.clear();
      readFrom = folder;
    }
    try {
      final FileTime modified = Files.getLastModifiedTime(file);
      final Read seen = READ.get(file);
      if (seen != null && seen.modified().equals(modified)) {
        return seen.picture();
      }
      final Optional<BufferedImage> picture = Optional.ofNullable(ImageIO.read(file.toFile()));
      READ.put(file, new Read(modified, picture));
      return picture;
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  private record Read(FileTime modified, Optional<BufferedImage> picture) {}

  /** Each textured territory's fill, by territory; one whose picture is missing has none. */
  static Map<String, Fill> fills(final MapFiles files) {
    final Map<String, Optional<Fill>> byTexture = new HashMap<>();
    final Map<String, Fill> fills = new HashMap<>();
    files
        .textures()
        .forEach(
            (territory, texture) ->
                byTexture
                    .computeIfAbsent(
                        texture,
                        t -> picture(files, t).map(p -> new Fill(p, files.textureOffset(t))))
                    .ifPresent(fill -> fills.put(territory, fill)));
    return Map.copyOf(fills);
  }

  /**
   * The terrain painted in Draw ({@link MapFiles#terrain}) with its textures' pictures; empty
   * without any painted. A number whose texture is gone paints nothing.
   */
  static Optional<Terrain> terrain(final MapFiles files) {
    if (files.terrain().isEmpty()) {
      return Optional.empty();
    }
    final BufferedImage raster = files.terrain().get();
    final Fill[] fills = new Fill[256];
    final int[][] texels = new int[fills.length][];
    for (final Map.Entry<Integer, String> named : files.terrainNames().entrySet()) {
      final int number = named.getKey();
      final Optional<BufferedImage> picture = picture(files, named.getValue());
      if (number > 0 && number < fills.length && picture.isPresent()) {
        final BufferedImage p = picture.get();
        fills[number] = new Fill(p, files.textureOffset(named.getValue()));
        texels[number] = p.getRGB(0, 0, p.getWidth(), p.getHeight(), null, 0, p.getWidth());
      }
    }
    return Optional.of(
        new Terrain(
            ((DataBufferByte) raster.getRaster().getDataBuffer()).getData(),
            raster.getWidth(),
            raster.getHeight(),
            fills,
            texels));
  }

  /** Painted terrain, per pixel the number of its texture; read by {@link #texel}. */
  static final class Terrain {
    private final byte[] numbers;
    private final int width;
    private final int height;
    private final Fill[] fills;
    private final int[][] texels;

    private Terrain(
        final byte[] numbers,
        final int width,
        final int height,
        final Fill[] fills,
        final int[][] texels) {
      this.numbers = numbers;
      this.width = width;
      this.height = height;
      this.fills = fills;
      this.texels = texels;
    }

    /** The texture's color at the map's pixel, as the texture repeats; 0, see-through, if none. */
    int texel(final int x, final int y) {
      if (x < 0 || y < 0 || x >= width || y >= height) {
        return 0;
      }
      final int number = numbers[y * width + x] & 0xFF;
      final Fill fill = fills[number];
      if (fill == null) {
        return 0;
      }
      final int w = fill.picture().getWidth();
      final int tx = Math.floorMod(x - fill.offset().x, w);
      final int ty = Math.floorMod(y - fill.offset().y, fill.picture().getHeight());
      return texels[number][ty * w + tx];
    }

    /** The texel as the relief draws it, covering this much of what is below, for the map. */
    int shownTexel(final int x, final int y, final float cover) {
      final int texel = texel(x, y);
      return Math.round((texel >>> 24) * cover) << 24 | texel & 0xFFFFFF;
    }
  }

  /** The premade texture, made once; it must not be drawn into. */
  static BufferedImage premade(final String name) {
    return MADE.computeIfAbsent(name, Textures::make);
  }

  /**
   * Draws the premade texture: small fine symbols as on old printed maps, eg trees, hatched peaks
   * or marsh signs, on a see-through ground, as they only hint at the terrain; the owner's color
   * shows between them. A covering fill has them on a ground of its own, mottled.
   */
  static BufferedImage make(final String name) {
    final Random random = new Random(name.hashCode());
    final int size = name.equals("Mountains") ? MOUNTAINS_SIZE : SIZE;
    final BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = image.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g.setStroke(new BasicStroke(1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.setColor(name.contains("sea") || name.equals("Snow") ? WATER_INK : INK);
    switch (name) {
      case "Open sea" -> scatter(g, random, 28, size, (m, r) -> wave(m, r, 8));
      case "Coastal sea" -> scatter(g, random, 16, size, (m, r) -> wave(m, r, 5));
      case "Grass" -> scatter(g, random, 17, size, Textures::tuft);
      case "Forest" -> scatter(g, random, 18, size, Textures::tree);
      case "Hills" -> scatter(g, random, 30, size, Textures::hill);
      case "Mountains" -> scatter(g, random, 32, size, Textures::peak);
      case "Desert" -> {
        scatter(g, random, 9, size, Textures::grains);
        scatter(g, random, 42, size, Textures::dune);
      }
      case "Swamp" -> scatter(g, random, 22, size, Textures::marsh);
      case "Snow" -> scatter(g, random, 19, size, Textures::flake);
      case "Rock" -> {
        ground(g, random, size, new Color(0x8F877D));
        scatter(g, random, 20, size, Textures::crag);
      }
      case "Ice" -> {
        ground(g, random, size, new Color(0xDDE9EF));
        g.setColor(WATER_INK);
        scatter(g, random, 30, size, Textures::crack);
      }
      case "Sand" -> {
        ground(g, random, size, new Color(0xDCC591));
        scatter(g, random, 9, size, Textures::grains);
        scatter(g, random, 42, size, Textures::dune);
      }
      default -> throw new IllegalArgumentException("No premade texture " + name);
    }
    g.dispose();
    return image;
  }

  /**
   * A mark in each square of a grid, a little off its middle and every other row shifted half a
   * square, so they keep an even rhythm without standing in line; each is drawn also a picture's
   * width and height away, so one cut by an edge goes on at the other: the texture is seamless.
   */
  private static void scatter(
      final Graphics2D g,
      final Random random,
      final int cell,
      final int size,
      final BiConsumer<Graphics2D, Random> mark) {
    // an even count of squares that fills the picture, so the rows go on alike across its edges
    final int cells = Math.max(2, 2 * Math.round(size / (2f * cell)));
    final double side = size / (double) cells;
    for (int row = 0; row < cells; row++) {
      for (int column = 0; column < cells; column++) {
        final double x = (column + (row % 2) * 0.5 + 0.5 + jitter(random)) * side;
        final double y = (row + 0.5 + jitter(random)) * side;
        final long markSeed = random.nextLong();
        for (int dx = -size; dx <= size; dx += size) {
          for (int dy = -size; dy <= size; dy += size) {
            final Graphics2D at = (Graphics2D) g.create();
            // on a pixel's middle, so a mark's upright and level strokes stay 1 px sharp
            at.translate(Math.floor(x) + dx + 0.5, Math.floor(y) + dy + 0.5);
            mark.accept(at, new Random(markSeed));
            at.dispose();
          }
        }
      }
    }
  }

  private static double jitter(final Random random) {
    return (random.nextDouble() - 0.5) * JITTER;
  }

  /** A covering fill's ground: the color all over, mottled with soft lighter and darker patches. */
  private static void ground(
      final Graphics2D g, final Random random, final int size, final Color color) {
    final Color ink = g.getColor();
    g.setColor(color);
    g.fillRect(0, 0, size, size);
    scatter(g, random, 24, size, Textures::patch);
    g.setColor(ink);
  }

  /** A lighter or darker patch, fading out to its rim. */
  private static void patch(final Graphics2D g, final Random r) {
    final int tone = r.nextBoolean() ? 255 : 0;
    final float radius = 16 + r.nextInt(14);
    g.scale(1, 0.7);
    g.setPaint(
        new RadialGradientPaint(
            0,
            0,
            radius,
            new float[] {0, 1},
            new Color[] {new Color(tone, tone, tone, 30), new Color(tone, tone, tone, 0)}));
    g.fill(new Ellipse2D.Double(-radius, -radius, 2 * radius, 2 * radius));
  }

  /** A rock's broken edge: two or three short strokes at an angle, shade below the first. */
  private static void crag(final Graphics2D g, final Random r) {
    final int w = 4 + r.nextInt(4);
    final int h = 2 + r.nextInt(3);
    final Path2D edge = new Path2D.Double();
    edge.moveTo(-w, h);
    edge.lineTo(-1, -h);
    edge.lineTo(w, r.nextInt(3) - 1);
    if (r.nextBoolean()) {
      edge.lineTo(w - 2, h + 2);
    }
    g.draw(edge);
    g.setColor(HATCH);
    g.draw(new Line2D.Double(-w + 2, h + 1, 0, -h + 2));
  }

  /** A crack in the ice: a bent line, now and then with a branch. */
  private static void crack(final Graphics2D g, final Random r) {
    final int w = 7 + r.nextInt(6);
    final int bend = r.nextInt(7) - 3;
    final Path2D crack = new Path2D.Double();
    crack.moveTo(-w, r.nextInt(5) - 2);
    crack.lineTo(-2, bend);
    crack.lineTo(w, r.nextInt(9) - 4);
    if (r.nextInt(3) == 0) {
      crack.moveTo(-2, bend);
      crack.lineTo(1, bend + 6);
    }
    g.draw(crack);
  }

  /** A short wave mark, like a tilde. */
  private static void wave(final Graphics2D g, final Random r, final int length) {
    final double w = length + r.nextInt(3);
    final Path2D wave = new Path2D.Double();
    wave.moveTo(-w / 2, 0);
    wave.quadTo(-w / 4, -2.4, 0, 0);
    wave.quadTo(w / 4, 2.4, w / 2, 0);
    g.draw(wave);
  }

  /** A tuft: two or three short blades side by side. */
  private static void tuft(final Graphics2D g, final Random r) {
    final int high = 3 + r.nextInt(2);
    if (r.nextInt(3) == 0) {
      g.draw(new Line2D.Double(-1, 0, -2, -high));
      g.draw(new Line2D.Double(1, 0, 2, -high));
      return;
    }
    g.draw(new Line2D.Double(-2, 0, -3, -high + 1));
    g.draw(new Line2D.Double(0, 0, 0, -high));
    g.draw(new Line2D.Double(2, 0, 3, -high + 1));
  }

  /** A small conifer, now and then a round broadleaf crown, each with a tick of shade. */
  private static void tree(final Graphics2D g, final Random r) {
    if (r.nextInt(4) == 0) {
      final Shape crown = new Ellipse2D.Double(-3, -9, 6, 6);
      g.draw(crown);
      g.draw(new Line2D.Double(0, -3, 0, 0));
      g.setColor(SHADE);
      g.fill(crown);
    } else {
      final int high = 8 + r.nextInt(2);
      final Path2D conifer = new Path2D.Double();
      conifer.moveTo(0, 0);
      conifer.lineTo(0, -high);
      conifer.moveTo(-3, -2);
      conifer.lineTo(0, -5);
      conifer.lineTo(3, -2);
      conifer.moveTo(-2, -high + 3);
      conifer.lineTo(0, -high);
      conifer.lineTo(2, -high + 3);
      g.draw(conifer);
    }
    g.setColor(HATCH);
    g.draw(new Line2D.Double(1, 0, 3, 0));
  }

  /** Two low humps, the nearer one hatched on its shade side. */
  private static void hill(final Graphics2D g, final Random r) {
    final int w = 5 + r.nextInt(2);
    final int h = 3 + r.nextInt(2);
    final Path2D humps = new Path2D.Double();
    humps.moveTo(-w, 0);
    humps.quadTo(0, -2 * h, w, 0);
    humps.moveTo(-2 * w + 3, 0);
    humps.quadTo(-w - 1, -h - 0.5, -w + 2, -h * 0.6);
    g.draw(humps);
    g.setColor(HATCH);
    for (int x = 1; x < w - 1; x += 2) {
      final double y = -h * (1 - (double) x * x / (w * w));
      g.draw(new Line2D.Double(x, y + 1.5, x + 1, Math.min(0, y + 3.5)));
    }
  }

  /** A peak, hatched down its shade side. */
  private static void peak(final Graphics2D g, final Random r) {
    final int half = 4 + r.nextInt(5);
    final double high = Math.round(half * 1.3) + 1;
    final Path2D outline = new Path2D.Double();
    outline.moveTo(-half, 0);
    outline.lineTo(0, -high);
    outline.lineTo(half + 1, 0);
    g.draw(outline);
    g.setColor(HATCH);
    for (int x = 0; x < half; x += 2) {
      final double y = -high * (1 - x / (half + 1.0));
      final double length = -y * 0.6;
      g.draw(new Line2D.Double(x, y + 1, x - length * 0.3, y + 1 + length));
    }
  }

  /** One or two grains of sand. */
  private static void grains(final Graphics2D g, final Random r) {
    g.fill(new Rectangle2D.Double(-0.5, -0.5, 1, 1));
    if (r.nextInt(3) == 0) {
      g.fill(new Rectangle2D.Double(1.5 + r.nextInt(2), 0.5 + r.nextInt(2), 1, 1));
    }
  }

  /** A dune's short curve. */
  private static void dune(final Graphics2D g, final Random r) {
    final int w = 9 + r.nextInt(4);
    g.draw(new Arc2D.Double(-w / 2.0, -2, w, 5, 25, 130, Arc2D.OPEN));
  }

  /** The marsh sign: three reeds on a line of water, now and then a second dash below. */
  private static void marsh(final Graphics2D g, final Random r) {
    g.draw(new Line2D.Double(-2, -2, -3, -4));
    g.draw(new Line2D.Double(0, -2, 0, -5));
    g.draw(new Line2D.Double(2, -2, 3, -4));
    g.setColor(WATER_INK);
    g.draw(new Line2D.Double(-4, 0, 4, 0));
    if (r.nextInt(5) < 2) {
      final int x = r.nextBoolean() ? 1 : -6;
      g.draw(new Line2D.Double(x, 2, x + 5, 2));
    }
  }

  /** A dot of snow, now and then a tiny asterisk. */
  private static void flake(final Graphics2D g, final Random r) {
    if (r.nextInt(4) > 0) {
      g.fill(new Ellipse2D.Double(-1, -1, 2, 2));
      return;
    }
    g.draw(new Line2D.Double(-2, 0, 2, 0));
    g.draw(new Line2D.Double(-1, -2, 1, 2));
    g.draw(new Line2D.Double(1, -2, -1, 2));
  }
}
