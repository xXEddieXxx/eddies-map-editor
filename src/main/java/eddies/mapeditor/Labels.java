package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.LineMetrics;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.imageio.ImageIO;
import lombok.With;
import lombok.extern.slf4j.Slf4j;

/**
 * The Draw tool's layer Labels & pictures: texts, stamps, pictures and rivers over the map, which
 * the relief made here draws last; kept in {@value #FILE}, which the game does not read, the
 * pictures in {@value #PICTURES}. Each item is placed by its middle (a river by its points), in the
 * map's pixels.
 */
@Slf4j
final class Labels {
  static final String FILE = "draw/labels.txt";
  static final String PICTURES = "draw/pictures";
  // a picture whose file is missing is a square this big, so it can still be chosen and removed
  private static final int MISSING = 24;
  private static final String HEADER =
      "# Labels and pictures of Eddie's Map Editor's Draw tool; the game does not read this file."
          + "\n# text;x;y;preset;size;color;text   picture;x;y;scale;file in draw/pictures"
          + "   stamp;x;y;kind;size;color   river;width;color;x,y x,y ...\n";
  private static final FontRenderContext MEASURED = new FontRenderContext(null, true, true);
  // the halo around a text keeps it readable on any ground
  private static final Color HALO = new Color(255, 255, 255, 200);
  // the pictures by file, read again when the file changed; read on the canvas and for the relief
  // shortcut: never emptied, fine for the few pictures a map has; a bounded cache if maps need
  private static final Map<Path, Read> READ = new ConcurrentHashMap<>();
  // a text's letters at its middle, by text, preset and size, as drawing and finding items asks
  // for them at every paint and mouse move; emptied when it grows that big, eg while typing
  private static final Map<Letters, Shaped> SHAPED = new ConcurrentHashMap<>();
  private static final int MOST_SHAPED = 500;
  // a stamp's shapes by kind and size; emptied when it grows that big, eg while sizes are typed
  private static final Map<Stamped, Shaped> STAMPED = new ConcurrentHashMap<>();
  private static final int MOST_STAMPED = 200;
  // a stamp's lines: dark, as the premade textures' strokes, so color is the fill's alone
  private static final Color INK = new Color(40, 34, 30);
  // a stamp in the Add stamp menu
  static final int ICON = 20;
  static final double SMALLEST_SCALE = 0.01;
  // how far beside a river's line, in the map's pixels, a click still chooses it
  private static final int RIVER_HIT = 6;

  private Labels() {}

  /** A label or picture of the layer. */
  sealed interface Item permits Text, Picture, Stamp, River {
    /** Its middle, in the map's pixels; a river's first point. */
    Point at();

    Item movedTo(Point to);
  }

  /** A text in a preset's font; its lines are centered on each other. */
  @With
  record Text(Point at, String text, Preset preset, int size, Color color) implements Item {
    Text {
      // a copy, as a point can be changed; the file and the game know no see-through color
      at = new Point(at);
      color = new Color(color.getRGB() & 0xFFFFFF);
    }

    @Override
    public Point at() {
      return new Point(at);
    }

    @Override
    public Text movedTo(final Point to) {
      return new Text(to, text, preset, size, color);
    }

    /** A new text of the preset at its size and color. */
    static Text of(final Point at, final String text, final Preset preset) {
      return new Text(at, text, preset, preset.size, preset.color);
    }
  }

  /** A picture in {@value #PICTURES}, by its file's name there, at a scale of its own size. */
  @With
  record Picture(Point at, String file, double scale) implements Item {
    Picture {
      at = new Point(at);
      // never 0, which the file would not read back
      scale = scale >= SMALLEST_SCALE ? scale : SMALLEST_SCALE;
    }

    @Override
    public Point at() {
      return new Point(at);
    }

    @Override
    public Picture movedTo(final Point to) {
      return new Picture(to, file, scale);
    }
  }

  /**
   * A river: a line through its points, drawn smooth with round ends at its width. Look only, as
   * Done never sees it: a river that is a border is painted as sea.
   */
  @With
  record River(List<Point> points, int width, Color color) implements Item {
    static final int WIDTH = 4;
    // a freehand river's points at least this far apart, in map px
    private static final int KEPT_APART = 6;
    static final Color BLUE = new Color(0x4A7FB5);

    River {
      points = points.stream().map(Point::new).toList();
      color = new Color(color.getRGB() & 0xFFFFFF);
    }

    @Override
    public List<Point> points() {
      return points.stream().map(Point::new).toList();
    }

    /** Its first point. */
    @Override
    public Point at() {
      return new Point(points.getFirst());
    }

    @Override
    public River movedTo(final Point to) {
      final int dx = to.x - points.getFirst().x;
      final int dy = to.y - points.getFirst().y;
      return withPoints(points.stream().map(p -> new Point(p.x + dx, p.y + dy)).toList());
    }

    /** A new river along the points at the first width and color. */
    static River of(final List<Point> points) {
      // a freehand line sends a point per mouse move: those near the one kept before go
      final List<Point> kept = new ArrayList<>(List.of(points.getFirst()));
      for (final Point p : points.subList(1, points.size() - 1)) {
        if (p.distance(kept.getLast()) >= KEPT_APART) {
          kept.add(p);
        }
      }
      kept.add(points.getLast());
      return new River(List.copyOf(kept), WIDTH, BLUE);
    }

    /** Its line, smooth: curves through the middles of its segments, the points as controls. */
    private Path2D path() {
      final Path2D path = new Path2D.Double();
      path.moveTo(points.getFirst().x, points.getFirst().y);
      for (int i = 1; i < points.size() - 1; i++) {
        final Point p = points.get(i);
        final Point next = points.get(i + 1);
        path.quadTo(p.x, p.y, (p.x + next.x) / 2.0, (p.y + next.y) / 2.0);
      }
      path.lineTo(points.getLast().x, points.getLast().y);
      return path;
    }

    private BasicStroke stroke(final float width) {
      return new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
    }
  }

  /** A symbol drawn in code, eg a city's ring, in its kind's lines and filled in its color. */
  @With
  record Stamp(Point at, Kind kind, int size, Color color) implements Item {
    Stamp {
      at = new Point(at);
      color = new Color(color.getRGB() & 0xFFFFFF);
    }

    @Override
    public Point at() {
      return new Point(at);
    }

    @Override
    public Stamp movedTo(final Point to) {
      return new Stamp(to, kind, size, color);
    }

    /** A new stamp of the kind at its size and color. */
    static Stamp of(final Point at, final Kind kind) {
      return new Stamp(at, kind, kind.size, kind.color);
    }

    /**
     * The symbols, drawn in a square of 100 around the middle: what {@link #fill} gives is filled
     * in the stamp's color, what {@link #ink} gives is drawn as dark lines over it.
     */
    enum Kind {
      CITY("City", 24, new Color(0xA23B2A)),
      CAPITAL("Capital", 28, new Color(0xA23B2A)),
      TOWN("Town", 12, new Color(0xA23B2A)),
      PORT("Port", 24, new Color(0x2F5F8A)),
      CASTLE("Castle", 28, new Color(0x9A8A72)),
      MOUNTAIN("Mountain", 32, new Color(0x9A8A72)),
      HILLS("Hills", 28, new Color(0xA89C64)),
      FOREST("Forest", 28, new Color(0x4E7A3A)),
      BATTLE("Battle", 24, new Color(0xA23B2A)),
      COMPASS_ROSE("Compass rose", 64, new Color(0x2F5F8A));

      final String title;
      final int size;
      final Color color;

      Kind(final String title, final int size, final Color color) {
        this.title = title;
        this.size = size;
        this.color = color;
      }

      @Override
      public String toString() {
        return title;
      }

      private Shape fill() {
        final Path2D fill = new Path2D.Double();
        switch (this) {
          case CITY -> fill.append(circle(0, 0, 18), false);
          case CAPITAL -> fill.append(star(5, 34, 14, -90), false);
          case TOWN -> fill.append(circle(0, 0, 40), false);
          case PORT -> {
            fill.append(circle(0, -38, 9), false);
            fill.append(triangle(-40, 4, -30, 18, -44, 22), false);
            fill.append(triangle(40, 4, 30, 18, 44, 22), false);
          }
          case CASTLE -> fill.append(castle(), false);
          case MOUNTAIN -> {
            fill.append(triangle(4, 40, 28, -6, 50, 40), false);
            fill.append(triangle(-48, 40, -12, -42, 24, 40), false);
          }
          case HILLS -> {
            fill.append(hill(-48, 62, 48), false);
            fill.append(hill(-8, 58, 36), false);
          }
          case FOREST -> {
            fill.append(tree(0, -14, 20), false);
            fill.append(tree(-26, 8, 17), false);
            fill.append(tree(26, 8, 17), false);
          }
          case BATTLE -> {
            fill.append(sword(45), false);
            fill.append(sword(-45), false);
          }
          case COMPASS_ROSE -> fill.append(star(4, 48, 10, -90), false);
        }
        return fill;
      }

      private Shape ink() {
        final Path2D ink = new Path2D.Double();
        ink.append(fill(), false);
        switch (this) {
          case CITY -> ink.append(circle(0, 0, 40), false);
          case CAPITAL -> ink.append(circle(0, 0, 44), false);
          case PORT -> {
            ink.append(new Line2D.Double(0, -29, 0, 40), false);
            ink.append(new Line2D.Double(-20, -16, 20, -16), false);
            ink.append(new Arc2D.Double(-38, -36, 76, 76, 200, 140, Arc2D.OPEN), false);
          }
          case CASTLE -> ink.append(new Arc2D.Double(-8, 18, 16, 20, 0, 180, Arc2D.OPEN), false);
          case MOUNTAIN -> {
            // shade on the lee side, as the textures' hachures
            ink.append(new Line2D.Double(-6, -26, 2, 4), false);
            ink.append(new Line2D.Double(0, -14, 10, 18), false);
          }
          case FOREST -> {
            ink.append(new Line2D.Double(0, 6, 0, 30), false);
            ink.append(new Line2D.Double(-26, 25, -26, 44), false);
            ink.append(new Line2D.Double(26, 25, 26, 44), false);
          }
          case COMPASS_ROSE -> {
            ink.append(circle(0, 0, 30), false);
            ink.append(star(4, 28, 8, -45), false);
          }
          default -> {}
        }
        return ink;
      }
    }
  }

  private static Shape circle(final double x, final double y, final double r) {
    return new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r);
  }

  private static Shape triangle(
      final double x1,
      final double y1,
      final double x2,
      final double y2,
      final double x3,
      final double y3) {
    final Path2D path = new Path2D.Double();
    path.moveTo(x1, y1);
    path.lineTo(x2, y2);
    path.lineTo(x3, y3);
    path.closePath();
    return path;
  }

  /** A star of the points, the first at the angle in degrees, eg -90 up. */
  private static Shape star(
      final int points, final double outer, final double inner, final double first) {
    final Path2D path = new Path2D.Double();
    for (int i = 0; i < 2 * points; i++) {
      final double angle = Math.toRadians(first + i * 180.0 / points);
      final double r = i % 2 == 0 ? outer : inner;
      if (i == 0) {
        path.moveTo(r * Math.cos(angle), r * Math.sin(angle));
      } else {
        path.lineTo(r * Math.cos(angle), r * Math.sin(angle));
      }
    }
    path.closePath();
    return path;
  }

  /** A tower between two walls, with battlements. */
  private static Shape castle() {
    final Path2D path = new Path2D.Double();
    path.moveTo(-40, 38);
    path.lineTo(-40, -10);
    for (final int x : new int[] {-40, -14, 14}) {
      path.lineTo(x, -18);
      path.lineTo(x + 8, -18);
      path.lineTo(x + 8, -10);
      path.lineTo(x + 18, -10);
      path.lineTo(x + 18, -18);
      path.lineTo(x + 26, -18);
      if (x == -14) {
        // the tower, higher than the walls
        path.lineTo(x + 26, -40);
        path.lineTo(x + 22, -40);
        path.lineTo(x + 22, -32);
        path.lineTo(x + 4, -32);
        path.lineTo(x + 4, -40);
        path.lineTo(x, -40);
        path.lineTo(x, -18);
      }
    }
    path.lineTo(40, 38);
    path.closePath();
    return path;
  }

  /** A rounded hill from x to x + width on the ground, as high as given. */
  private static Shape hill(final double x, final double width, final double high) {
    final Path2D path = new Path2D.Double();
    path.moveTo(x, 22);
    path.curveTo(x + width * 0.25, 22 - high, x + width * 0.75, 22 - high, x + width, 22);
    path.closePath();
    return path;
  }

  /** A tree's crown, a drop pointing up, around its middle. */
  private static Shape tree(final double x, final double y, final double r) {
    final Path2D path = new Path2D.Double();
    path.moveTo(x, y - 1.6 * r);
    path.curveTo(x + 1.2 * r, y - 0.4 * r, x + 1.1 * r, y + r, x, y + r);
    path.curveTo(x - 1.1 * r, y + r, x - 1.2 * r, y - 0.4 * r, x, y - 1.6 * r);
    path.closePath();
    return path;
  }

  /** A sword, point up, turned by the degrees. */
  private static Shape sword(final double degrees) {
    final Path2D path = new Path2D.Double();
    path.moveTo(0, -46);
    path.lineTo(5, -38);
    path.lineTo(5, 22);
    path.lineTo(14, 22);
    path.lineTo(14, 28);
    path.lineTo(3, 28);
    path.lineTo(3, 40);
    path.lineTo(-3, 40);
    path.lineTo(-3, 28);
    path.lineTo(-14, 28);
    path.lineTo(-14, 22);
    path.lineTo(-5, 22);
    path.lineTo(-5, -38);
    path.closePath();
    return AffineTransform.getRotateInstance(Math.toRadians(degrees)).createTransformedShape(path);
  }

  /** The fonts a label is written in, made of Java's fonts that every system has. */
  enum Preset {
    // keys as the first files wrote them, when labels still named territories
    LARGE_LABEL(
        "Large label", "Territory name", Font.SERIF, Font.BOLD, 18, new Color(0x2B2B2B), 0),
    SEA_LABEL("Sea label", "Sea name", Font.SERIF, Font.ITALIC, 18, new Color(0x2F5F8A), 0),
    // spaced capitals, as maps title their regions
    REGION_TITLE(
        "Region title", "Region title", Font.SERIF, Font.BOLD, 36, new Color(0x3A2E22), 0.25f),
    SMALL_NOTE("Small note", "Small note", Font.SANS_SERIF, Font.PLAIN, 12, new Color(0x333333), 0);

    final String title;
    // its name in labels.txt
    private final String key;
    private final String family;
    private final int style;
    final int size;
    final Color color;
    private final float tracking;

    Preset(
        final String title,
        final String key,
        final String family,
        final int style,
        final int size,
        final Color color,
        final float tracking) {
      this.title = title;
      this.key = key;
      this.family = family;
      this.style = style;
      this.size = size;
      this.color = color;
      this.tracking = tracking;
    }

    @Override
    public String toString() {
      return title;
    }

    private Font font(final int points) {
      final Font font = new Font(family, style, points);
      return tracking == 0 ? font : font.deriveFont(Map.of(TextAttribute.TRACKING, tracking));
    }

    private String shown(final String text) {
      return tracking == 0 ? text : text.toUpperCase(Locale.ROOT);
    }
  }

  /**
   * The items with their pictures, read once when it is made, as the map and the relief draw them:
   * made once per change, so drawing and finding an item read no file.
   */
  record Layer(List<Item> items, Map<String, Optional<BufferedImage>> pictures) {
    static final Layer NONE = new Layer(List.of(), Map.of());

    static Layer of(final MapFiles files) {
      return of(files.labels().orElse(List.of()), files.folder());
    }

    static Layer of(final List<Item> items, final Optional<Path> folder) {
      final Map<String, Optional<BufferedImage>> pictures = new HashMap<>();
      for (final Item item : items) {
        if (item instanceof Picture p) {
          pictures.computeIfAbsent(p.file(), file -> picture(folder, file));
        }
      }
      return new Layer(List.copyOf(items), Map.copyOf(pictures));
    }

    /** Other items with the same pictures, eg one dragged elsewhere. */
    Layer with(final List<Item> moved) {
      return new Layer(List.copyOf(moved), pictures);
    }

    /** The item on top at the point of the map, by its place in the list. */
    Optional<Integer> itemAt(final Point at) {
      for (int i = items.size() - 1; i >= 0; i--) {
        final Item item = items.get(i);
        // a river only near its line, as its bounds cover much of the map
        final boolean hit =
            item instanceof River r
                ? r.stroke(r.width() + 2f * RIVER_HIT).createStrokedShape(r.path()).contains(at)
                : bounds(item).contains(at);
        if (hit) {
          return Optional.of(i);
        }
      }
      return Optional.empty();
    }

    /** What the item covers on the map, a text's halo too. */
    Rectangle bounds(final Item item) {
      return switch (item) {
        case Text t -> {
          final Rectangle bounds = shaped(t).bounds();
          bounds.translate(t.at().x, t.at().y);
          yield bounds;
        }
        case Stamp s -> {
          final Rectangle bounds = stamped(s).bounds();
          bounds.translate(s.at().x, s.at().y);
          yield bounds;
        }
        case Picture p -> {
          final Optional<BufferedImage> picture =
              pictures.getOrDefault(p.file(), Optional.empty());
          final int w = picture.map(i -> scaled(i.getWidth(), p.scale())).orElse(MISSING);
          final int h = picture.map(i -> scaled(i.getHeight(), p.scale())).orElse(MISSING);
          yield new Rectangle(p.at().x - w / 2, p.at().y - h / 2, w, h);
        }
        case River r -> {
          final Rectangle bounds = r.path().getBounds();
          final int grow = r.width() / 2 + 2;
          bounds.grow(grow, grow);
          yield bounds;
        }
      };
    }

    /** Draws the items that reach into the region, in the map's pixels, a later one on top. */
    void paint(final Graphics2D g, final Rectangle region) {
      final Graphics2D drawn = (Graphics2D) g.create();
      drawn.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      drawn.setRenderingHint(
          RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      for (final Item item : items) {
        final Rectangle bounds = bounds(item);
        if (!bounds.intersects(region)) {
          continue;
        }
        switch (item) {
          case Text t -> {
            final Shape outline = shaped(t).outline();
            drawn.translate(t.at().x, t.at().y);
            drawn.setColor(HALO);
            drawn.setStroke(
                new BasicStroke(
                    (float) (2 * halo(t.size())), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            drawn.draw(outline);
            drawn.setColor(t.color());
            drawn.fill(outline);
            drawn.translate(-t.at().x, -t.at().y);
          }
          case Stamp s -> paintStamp(drawn, s);
          case Picture p ->
              pictures
                  .getOrDefault(p.file(), Optional.empty())
                  .ifPresent(
                      i ->
                          drawn.drawImage(
                              i, bounds.x, bounds.y, bounds.width, bounds.height, null));
          case River r -> {
            drawn.setColor(r.color());
            drawn.setStroke(r.stroke(r.width()));
            drawn.draw(r.path());
          }
        }
      }
      drawn.dispose();
    }
  }

  private static void paintStamp(final Graphics2D g, final Stamp stamp) {
    final Shaped shapes = stamped(stamp);
    g.translate(stamp.at().x, stamp.at().y);
    g.setColor(HALO);
    g.fill(shapes.halo());
    g.setColor(stamp.color());
    g.fill(shapes.fill());
    g.setColor(INK);
    g.fill(shapes.outline());
    g.translate(-stamp.at().x, -stamp.at().y);
  }

  /** The stamp kind at about the menu's icon size in its own color, drawn by the same code. */
  static BufferedImage icon(final Stamp.Kind kind) {
    final BufferedImage icon = new BufferedImage(ICON, ICON, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = icon.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    final Stamp stamp = new Stamp(new Point(ICON / 2, ICON / 2), kind, ICON - 6, kind.color);
    paintStamp(g, stamp);
    g.dispose();
    return icon;
  }

  /** The labels saved in the map's folder; empty without the file, or one that does not read. */
  static Optional<List<Item>> read(final Path folder) {
    final Path file = folder.resolve(FILE);
    if (!Files.isRegularFile(file)) {
      return Optional.empty();
    }
    try {
      final Optional<List<Item>> read = parse(Files.readString(file, StandardCharsets.UTF_8));
      if (read.isEmpty()) {
        // not read, so Draw adds no label that would replace it (MapProject#whyNoLabels)
        log.warn("{} does not read", file);
      }
      return read;
    } catch (final IOException e) {
      log.warn("Could not read {}", file, e);
      return Optional.empty();
    }
  }

  /** The items of a labels file; empty when a line does not read. */
  static Optional<List<Item>> parse(final String text) {
    final List<Item> items = new ArrayList<>();
    for (final String line : text.replace("\uFEFF", "").split("\r?\n")) {
      if (line.isBlank() || line.startsWith("#")) {
        continue;
      }
      final Optional<Item> item = parseLine(line);
      if (item.isEmpty()) {
        return Optional.empty();
      }
      items.add(item.get());
    }
    return Optional.of(List.copyOf(items));
  }

  private static Optional<Item> parseLine(final String line) {
    try {
      if (line.startsWith("text;")) {
        final String[] parts = line.split(";", 7);
        final Optional<Preset> preset =
            List.of(Preset.values()).stream().filter(p -> p.key.equals(parts[3])).findFirst();
        final int size = Integer.parseInt(parts[4]);
        if (parts.length < 7
            || preset.isEmpty()
            || size <= 0
            || !parts[5].matches("[0-9a-fA-F]{6}")) {
          return Optional.empty();
        }
        return Optional.of(
            new Text(
                point(parts),
                unescaped(parts[6]),
                preset.get(),
                size,
                new Color(Integer.parseInt(parts[5], 16))));
      }
      if (line.startsWith("stamp;")) {
        final String[] parts = line.split(";", 6);
        final Optional<Stamp.Kind> kind =
            List.of(Stamp.Kind.values()).stream()
                .filter(k -> k.name().equals(parts[3]))
                .findFirst();
        final int size = Integer.parseInt(parts[4]);
        // an unknown kind, eg of a newer editor, makes the file unread, so no save drops its line
        if (parts.length < 6
            || kind.isEmpty()
            || size <= 0
            || !parts[5].matches("[0-9a-fA-F]{6}")) {
          return Optional.empty();
        }
        return Optional.of(
            new Stamp(point(parts), kind.get(), size, new Color(Integer.parseInt(parts[5], 16))));
      }
      if (line.startsWith("picture;")) {
        final String[] parts = line.split(";", 5);
        final double scale = Double.parseDouble(parts[3]);
        if (parts.length < 5 || !(scale > 0) || Double.isInfinite(scale) || parts[4].isEmpty()) {
          return Optional.empty();
        }
        return Optional.of(new Picture(point(parts), unescaped(parts[4]), scale));
      }
      if (line.startsWith("river;")) {
        final String[] parts = line.split(";", 4);
        final int width = Integer.parseInt(parts[1]);
        if (parts.length < 4 || width <= 0 || !parts[2].matches("[0-9a-fA-F]{6}")) {
          return Optional.empty();
        }
        final List<Point> points = new ArrayList<>();
        for (final String xy : parts[3].trim().split("\\s+")) {
          final String[] both = xy.split(",", -1);
          if (both.length != 2) {
            return Optional.empty();
          }
          points.add(new Point(Integer.parseInt(both[0]), Integer.parseInt(both[1])));
        }
        return points.size() < 2
            ? Optional.empty()
            : Optional.of(new River(points, width, new Color(Integer.parseInt(parts[2], 16))));
      }
      return Optional.empty();
    } catch (final NumberFormatException | ArrayIndexOutOfBoundsException e) {
      return Optional.empty();
    }
  }

  private static Point point(final String[] parts) {
    return new Point(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
  }

  /** The items as their file has them, a line each. */
  static String text(final List<Item> items) {
    final StringBuilder text = new StringBuilder(HEADER);
    for (final Item item : items) {
      text.append(
              switch (item) {
                case Text t ->
                    String.join(
                        ";",
                        "text",
                        String.valueOf(t.at().x),
                        String.valueOf(t.at().y),
                        t.preset().key,
                        String.valueOf(t.size()),
                        String.format("%06x", t.color().getRGB() & 0xFFFFFF),
                        escaped(t.text()));
                case Stamp s ->
                    String.join(
                        ";",
                        "stamp",
                        String.valueOf(s.at().x),
                        String.valueOf(s.at().y),
                        // a fixed key, as titles are for the eye and may change
                        s.kind().name(),
                        String.valueOf(s.size()),
                        String.format("%06x", s.color().getRGB() & 0xFFFFFF));
                case Picture p ->
                    String.join(
                        ";",
                        "picture",
                        String.valueOf(p.at().x),
                        String.valueOf(p.at().y),
                        String.valueOf(p.scale()),
                        escaped(p.file()));
                case River r ->
                    String.join(
                        ";",
                        "river",
                        String.valueOf(r.width()),
                        String.format("%06x", r.color().getRGB() & 0xFFFFFF),
                        String.join(
                            " ", r.points().stream().map(p -> p.x + "," + p.y).toList()));
              })
          .append('\n');
    }
    return text.toString();
  }

  // a line per item: line breaks written as \n, a backslash as \\
  private static String escaped(final String text) {
    return text.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r");
  }

  private static String unescaped(final String text) {
    final StringBuilder plain = new StringBuilder(text.length());
    for (int i = 0; i < text.length(); i++) {
      final char c = text.charAt(i);
      if (c == '\\' && i + 1 < text.length()) {
        final char next = text.charAt(++i);
        plain.append(next == 'n' ? '\n' : next == 'r' ? '\r' : next);
      } else {
        plain.append(c);
      }
    }
    return plain.toString();
  }

  /**
   * The items of a map resized by these factors: their places, and texts, stamps, pictures and
   * rivers' widths with it.
   */
  static List<Item> scaled(final List<Item> items, final double fx, final double fy) {
    final double by = (fx + fy) / 2;
    return items.stream()
        .<Item>map(
            item -> {
              final Point at =
                  new Point(
                      (int) Math.round(item.at().x * fx), (int) Math.round(item.at().y * fy));
              return switch (item) {
                case Text t ->
                    new Text(
                        at,
                        t.text(),
                        t.preset(),
                        Math.max(1, (int) Math.round(t.size() * by)),
                        t.color());
                case Stamp s ->
                    new Stamp(
                        at, s.kind(), Math.max(1, (int) Math.round(s.size() * by)), s.color());
                case Picture p -> new Picture(at, p.file(), p.scale() * by);
                case River r ->
                    r.withPoints(
                            r.points().stream()
                                .map(
                                    p ->
                                        new Point(
                                            (int) Math.round(p.x * fx),
                                            (int) Math.round(p.y * fy)))
                                .toList())
                        .withWidth(Math.max(1, (int) Math.round(r.width() * by)));
              };
            })
        .toList();
  }

  /**
   * Where the items that differ between before and after lie, those gone and those new, each as
   * often as it differs (one of two alike added counts): what the relief needs made anew; empty
   * when none differ.
   */
  static Optional<Rectangle> changed(
      final List<Item> before, final List<Item> after, final Optional<Path> folder) {
    final List<Item> added = new ArrayList<>(after);
    final List<Item> differ = new ArrayList<>();
    for (final Item item : before) {
      if (!added.remove(item)) {
        differ.add(item);
      }
    }
    differ.addAll(added);
    final Layer layer = Layer.of(differ, folder);
    return differ.stream().map(layer::bounds).reduce(Rectangle::union);
  }

  private static int scaled(final int side, final double scale) {
    return (int) Math.max(1, Math.round(side * scale));
  }

  private static double halo(final int size) {
    return Math.max(1.2, size / 12.0);
  }

  private record Letters(String text, Preset preset, int size) {}

  /**
   * A text's letters around its middle, or a stamp's lines, and what they and their halo cover; a
   * stamp also its fill and its halo, a text's halo being its letters' outline drawn wide.
   */
  private record Shaped(Shape outline, Rectangle bounds, Shape fill, Shape halo) {
    Shaped(final Shape outline, final Rectangle bounds) {
      this(outline, bounds, new Path2D.Float(), new Path2D.Float());
    }

    @Override
    public Rectangle bounds() {
      return new Rectangle(bounds);
    }
  }

  private static Shaped shaped(final Text text) {
    if (SHAPED.size() > MOST_SHAPED) {
      SHAPED.clear();
    }
    return SHAPED.computeIfAbsent(
        new Letters(text.text(), text.preset(), text.size()), Labels::shape);
  }

  /** The letters as a shape around the point 0, 0, each line centered on it. */
  private static Shaped shape(final Letters letters) {
    final Font font = letters.preset().font(letters.size());
    final String[] lines = letters.preset().shown(letters.text()).split("\n", -1);
    final LineMetrics metrics = font.getLineMetrics("Xg", MEASURED);
    final float height = metrics.getAscent() + metrics.getDescent() + metrics.getLeading();
    final float top = -height * lines.length / 2;
    final Path2D outline = new Path2D.Float();
    for (int i = 0; i < lines.length; i++) {
      if (lines[i].isEmpty()) {
        continue;
      }
      final TextLayout layout = new TextLayout(lines[i], font, MEASURED);
      final float x = -layout.getAdvance() / 2;
      final float baseline = top + i * height + metrics.getAscent();
      outline.append(layout.getOutline(AffineTransform.getTranslateInstance(x, baseline)), false);
    }
    final Rectangle bounds = outline.getBounds();
    final int size = letters.size();
    if (bounds.isEmpty()) {
      // an empty text is still there to choose
      return new Shaped(outline, new Rectangle(-size / 2, -size / 2, size, size));
    }
    final int halo = (int) Math.ceil(halo(size)) + 1;
    bounds.grow(halo, halo);
    return new Shaped(outline, bounds);
  }

  private record Stamped(Stamp.Kind kind, int size) {}

  private static Shaped stamped(final Stamp stamp) {
    if (STAMPED.size() > MOST_STAMPED) {
      STAMPED.clear();
    }
    return STAMPED.computeIfAbsent(new Stamped(stamp.kind(), stamp.size()), Labels::shapeStamp);
  }

  /** The stamp's shapes at its size around 0, 0: lines, halo and fill filled, nothing stroked. */
  private static Shaped shapeStamp(final Stamped stamped) {
    final int size = stamped.size();
    final AffineTransform scale = AffineTransform.getScaleInstance(size / 100.0, size / 100.0);
    final Shape fill = scale.createTransformedShape(stamped.kind().fill());
    final Shape lines = scale.createTransformedShape(stamped.kind().ink());
    final float width = Math.max(1, size / 24f);
    final Shape outline =
        new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            .createStrokedShape(lines);
    final Shape halo =
        new BasicStroke(
                (float) (width + 2 * halo(size)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            .createStrokedShape(lines);
    final Rectangle bounds = halo.getBounds();
    bounds.grow(1, 1);
    return new Shaped(outline, bounds, fill, halo);
  }

  /** The picture of the file in the map's {@value #PICTURES}; empty when missing or unread. */
  static Optional<BufferedImage> picture(final Optional<Path> folder, final String file) {
    final Optional<Path> found = folder.flatMap(f -> pictureFile(f, file));
    if (found.isEmpty()) {
      return Optional.empty();
    }
    final Path path = found.get();
    try {
      final FileTime modified = Files.getLastModifiedTime(path);
      final Read known = READ.get(path);
      if (known != null && known.modified().equals(modified)) {
        return known.picture();
      }
      final Optional<BufferedImage> picture = Optional.ofNullable(ImageIO.read(path.toFile()));
      READ.put(path, new Read(modified, picture));
      return picture;
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  /**
   * The file a picture's name means in the map folder's {@value #PICTURES}; empty for a name that
   * leads out of it, eg "../x.png" or an absolute one, as the labels file may come from elsewhere.
   * A name with a folder inside it stays, as Add picture… names one chosen there so.
   */
  static Optional<Path> pictureFile(final Path folder, final String file) {
    final Path pictures = folder.resolve(PICTURES).toAbsolutePath().normalize();
    try {
      return Optional.of(pictures.resolve(file).normalize())
          .filter(p -> p.startsWith(pictures) && !p.equals(pictures));
    } catch (final InvalidPathException e) {
      return Optional.empty();
    }
  }

  private record Read(FileTime modified, Optional<BufferedImage> picture) {}
}
