package eddies.mapeditor;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferUShort;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Territories as a number a pixel, 0 for none, with their names and sides: the areas Draw finds
 * ({@link DrawAreas}), and while a base map or another map is drawn the countries or territories
 * it brings, whose borders and name points then go into the map ({@link PointCells#painted},
 * {@link #namePoints}). Only a help while working: never saved, no step.
 *
 * @param pixels a number a pixel (16-bit gray) of the map's size; empty for none
 * @param territories in the order of their numbers
 */
record TerritoryLayer(Optional<BufferedImage> pixels, List<Painted> territories) {
  // a pixel holds 16 bits
  private static final int MOST = 65_535;
  // the copy names are placed on for the map
  private static final int ABOUT = 500_000;

  TerritoryLayer {
    territories =
        territories.stream().sorted(Comparator.comparingInt(Painted::number)).toList();
  }

  /** A territory: its number in the pixels, its name, its side. */
  record Painted(int number, String name, Surface surface) {}

  /**
   * The territories painted over their areas, land and sea alike, in their order, so a later one
   * lies over an earlier one, eg an island over its sea zone, and a lake in a land territory is
   * its own, as in the map it comes from; then unpainted pixels
   * within {@code reach} px of theirs, on the same side, are taken by them, so a coast or a gap
   * between two outlines gets no border of its own. One that got no pixel is left out. Besides the
   * pixels it takes {@link #GROW_BYTES} a pixel of the areas' bounds grown by the reach.
   *
   * @param areas each territory's area, at its index
   */
  static TerritoryLayer painted(
      final List<Painted> added,
      final List<Shape> areas,
      final BufferedImage land,
      final int reach) {
    final int width = land.getWidth();
    final int height = land.getHeight();
    final BufferedImage changed = newPixels(width, height);
    final short[] to = data(changed);
    final boolean[] mine = new boolean[MOST + 1];
    for (final Painted each : added) {
      mine[each.number()] = true;
    }
    Rectangle box = new Rectangle();
    for (int i = 0; i < added.size(); i++) {
      paint(to, areas.get(i), added.get(i).number(), land);
      box = box.isEmpty() ? areas.get(i).getBounds() : box.union(areas.get(i).getBounds());
    }
    box.grow(reach, reach);
    grow(to, mine, land, box.intersection(new Rectangle(width, height)), reach);
    final int[] counts = new TerritoryLayer(Optional.of(changed), List.of()).counts();
    return new TerritoryLayer(
        Optional.of(changed), added.stream().filter(t -> counts[t.number()] > 0).toList());
  }

  static BufferedImage newPixels(final int width, final int height) {
    return new BufferedImage(width, height, BufferedImage.TYPE_USHORT_GRAY);
  }

  static short[] data(final BufferedImage pixels) {
    return ((DataBufferUShort) pixels.getRaster().getDataBuffer()).getData();
  }

  private static BufferedImage copyOf(final BufferedImage pixels) {
    final BufferedImage copy = newPixels(pixels.getWidth(), pixels.getHeight());
    System.arraycopy(data(pixels), 0, data(copy), 0, data(pixels).length);
    return copy;
  }

  /** The pixels at the size given, their numbers kept: nearest neighbour. */
  private TerritoryLayer scaled(final int width, final int height) {
    return new TerritoryLayer(
        pixels.map(
            p -> {
              final BufferedImage scaled = newPixels(width, height);
              final short[] from = data(p);
              final short[] to = data(scaled);
              for (int y = 0; y < height; y++) {
                final int fy = (int) ((long) y * p.getHeight() / height);
                for (int x = 0; x < width; x++) {
                  final int fx = (int) ((long) x * p.getWidth() / width);
                  to[y * width + x] = from[fy * p.getWidth() + fx];
                }
              }
              return scaled;
            }),
        territories);
  }

  /** How many pixels each number has, by number. */
  int[] counts() {
    final int[] counts = new int[MOST + 1];
    pixels.ifPresent(
        p -> {
          for (final short each : data(p)) {
            counts[each & MOST]++;
          }
        });
    return counts;
  }

  /**
   * Paints the area in the number, the pixels of its bounds only; whether any changed.
   */
  private static boolean paint(
      final short[] to, final Shape area, final int number, final BufferedImage land) {
    final int width = land.getWidth();
    final Rectangle box =
        area.getBounds().intersection(new Rectangle(width, land.getHeight()));
    if (box.isEmpty()) {
      return false;
    }
    final BufferedImage mask =
        new BufferedImage(box.width, box.height, BufferedImage.TYPE_BYTE_BINARY);
    final Graphics2D g = mask.createGraphics();
    g.setColor(Color.WHITE);
    g.translate(-box.x, -box.y);
    g.fill(area);
    g.dispose();
    final int[] inArea = new int[box.width];
    boolean any = false;
    for (int y = 0; y < box.height; y++) {
      mask.getRaster().getSamples(0, y, box.width, 1, 0, inArea);
      for (int x = 0; x < box.width; x++) {
        final int p = (box.y + y) * width + box.x + x;
        if (inArea[x] != 0 && (to[p] & MOST) != number) {
          to[p] = (short) number;
          any = true;
        }
      }
    }
    return any;
  }

  /** What {@link #painted} takes a pixel of its box beside the copy: numbers and sides. */
  static final int GROW_BYTES = 3;

  /**
   * Unpainted pixels in the box beside the numbers marked take theirs, of the same side, so many
   * rounds.
   */
  private static void grow(
      final short[] to,
      final boolean[] marked,
      final BufferedImage land,
      final Rectangle box,
      final int reach) {
    if (box.isEmpty()) {
      return;
    }
    final int width = land.getWidth();
    final int w = box.width;
    final int h = box.height;
    final boolean[] isLand = new boolean[w * h];
    final int[] row = new int[w];
    for (int y = 0; y < h; y++) {
      land.getRaster().getSamples(box.x, box.y + y, w, 1, 0, row);
      for (int x = 0; x < w; x++) {
        isLand[y * w + x] = row[x] != 0;
      }
    }
    final short[] before = new short[w * h];
    for (int round = 0; round < reach; round++) {
      for (int y = 0; y < h; y++) {
        System.arraycopy(to, (box.y + y) * width + box.x, before, y * w, w);
      }
      boolean any = false;
      for (int p = 0; p < before.length; p++) {
        if (before[p] != 0) {
          continue;
        }
        final int x = p % w;
        int q = taker(before, marked, isLand, p, x > 0 ? p - 1 : -1);
        if (q < 0) {
          q = taker(before, marked, isLand, p, x < w - 1 ? p + 1 : -1);
        }
        if (q < 0) {
          q = taker(before, marked, isLand, p, p - w);
        }
        if (q < 0) {
          q = taker(before, marked, isLand, p, p + w);
        }
        if (q >= 0) {
          to[(box.y + p / w) * width + box.x + x] = before[q];
          any = true;
        }
      }
      if (!any) {
        return;
      }
    }
  }

  // the neighbour q when the pixel takes its number (painted, marked, of its side), else -1
  private static int taker(
      final short[] before,
      final boolean[] marked,
      final boolean[] isLand,
      final int p,
      final int q) {
    return q >= 0 && q < before.length && before[q] != 0 && marked[before[q] & MOST]
            && isLand[q] == isLand[p]
        ? q
        : -1;
  }

  /**
   * A name point for each painted territory, in its biggest piece: its pixel deepest inside, the
   * farthest from the piece's edge across and down, so it lies away from the borders Done draws.
   * The picture's lines part pieces too, as they part Done's areas, so of a territory a line runs
   * across the bigger part gets the name. The most painted first, as the first point in an area
   * names it: one too small for an area of its own does not name a bigger one's.
   */
  List<MapFiles.NameHint> namePoints(final BufferedImage picture) {
    final Map<Integer, Point> points = deepest(picture);
    return byPaint().stream()
        .filter(t -> points.containsKey(t.number()))
        .map(t -> new MapFiles.NameHint(t.name(), points.get(t.number()), t.surface()))
        .toList();
  }

  /** The territories, the one with the most paint first. */
  List<Painted> byPaint() {
    final int[] counts = counts();
    return territories.stream()
        .sorted(Comparator.comparingInt(t -> -counts[t.number()]))
        .toList();
  }

  /** The points of {@link #namePoints(BufferedImage)} by number. */
  Map<Integer, Point> deepest(final BufferedImage picture) {
    return new TerritoryLayer(
            pixels.map(
                p -> {
                  final BufferedImage between = copyOf(p);
                  final short[] data = data(between);
                  for (int i = 0; i < data.length; i++) {
                    if (data[i] != 0
                        && MapPicture.isBorderAt(
                            picture, new Point(i % p.getWidth(), i / p.getWidth()))) {
                      data[i] = 0;
                    }
                  }
                  return between;
                }),
            territories)
        .deepest();
  }

  /**
   * As {@link #deepest()} on a copy of at most {@value #ABOUT} pixels, so close to it: enough to
   * show names. A thin or small piece may have none, or one just beside it.
   */
  Map<Integer, Point> deepestAbout() {
    if (pixels.isEmpty()) {
      return Map.of();
    }
    final int width = pixels.get().getWidth();
    final int height = pixels.get().getHeight();
    final int step = (int) Math.max(1, Math.ceil(Math.sqrt((double) width * height / ABOUT)));
    final Map<Integer, Point> points = new HashMap<>();
    scaled(Math.max(1, width / step), Math.max(1, height / step))
        .deepest()
        .forEach(
            (number, at) ->
                points.put(number, new Point(at.x * step + step / 2, at.y * step + step / 2)));
    return points;
  }

  /** By number, the pixel deepest inside the number's biggest piece. */
  Map<Integer, Point> deepest() {
    if (pixels.isEmpty()) {
      return Map.of();
    }
    final int width = pixels.get().getWidth();
    final short[] numbers = data(pixels.get());
    // the piece of each pixel, -1 none yet; per piece its size
    final int[] piece = new int[numbers.length];
    Arrays.fill(piece, -1);
    final int[] queue = new int[numbers.length];
    final List<Integer> sizes = new ArrayList<>();
    final int[] biggest = new int[MOST + 1];
    Arrays.fill(biggest, -1);
    for (int start = 0; start < numbers.length; start++) {
      final int number = numbers[start] & MOST;
      if (number == 0 || piece[start] >= 0) {
        continue;
      }
      final int id = sizes.size();
      int head = 0;
      int tail = 0;
      queue[tail++] = start;
      piece[start] = id;
      while (head < tail) {
        final int p = queue[head++];
        final int x = p % width;
        tail = joined(numbers, piece, queue, tail, x > 0 ? p - 1 : -1, number, id);
        tail = joined(numbers, piece, queue, tail, x < width - 1 ? p + 1 : -1, number, id);
        tail = joined(numbers, piece, queue, tail, p - width, number, id);
        tail = joined(numbers, piece, queue, tail, p + width, number, id);
      }
      sizes.add(tail);
      if (biggest[number] < 0 || sizes.get(biggest[number]) < tail) {
        biggest[number] = id;
      }
    }
    final int[] depth = depths(piece, width);
    // per number its biggest piece's deepest pixel
    final int[] deepest = new int[MOST + 1];
    Arrays.fill(deepest, -1);
    for (int p = 0; p < piece.length; p++) {
      if (piece[p] < 0) {
        continue;
      }
      final int number = numbers[p] & MOST;
      if (piece[p] == biggest[number]
          && (deepest[number] < 0 || depth[p] > depth[deepest[number]])) {
        deepest[number] = p;
      }
    }
    final Map<Integer, Point> points = new HashMap<>();
    for (int number = 1; number < deepest.length; number++) {
      if (deepest[number] >= 0) {
        points.put(number, new Point(deepest[number] % width, deepest[number] / width));
      }
    }
    return points;
  }

  /**
   * Each pixel's depth in its piece: the least of its distances to the ends of its piece's run
   * across and its run down; 0 outside pieces.
   */
  private static int[] depths(final int[] piece, final int width) {
    final int height = piece.length / width;
    final int[] depth = new int[piece.length];
    for (int y = 0; y < height; y++) {
      int start = 0;
      for (int x = 1; x <= width; x++) {
        if (x == width || piece[y * width + x] != piece[y * width + start]) {
          for (int k = start; k < x; k++) {
            depth[y * width + k] = Math.min(k - start, x - 1 - k) + 1;
          }
          start = x;
        }
      }
    }
    for (int x = 0; x < width; x++) {
      int start = 0;
      for (int y = 1; y <= height; y++) {
        if (y == height || piece[y * width + x] != piece[start * width + x]) {
          for (int k = start; k < y; k++) {
            final int down = Math.min(k - start, y - 1 - k) + 1;
            depth[k * width + x] = Math.min(depth[k * width + x], down);
          }
          start = y;
        }
      }
    }
    return depth;
  }

  /** The pixel joined to the piece when it has the piece's number; the queue's new end. */
  private static int joined(
      final short[] numbers,
      final int[] piece,
      final int[] queue,
      final int tail,
      final int q,
      final int number,
      final int id) {
    if (q < 0 || q >= numbers.length || piece[q] >= 0 || (numbers[q] & MOST) != number) {
      return tail;
    }
    piece[q] = id;
    queue[tail] = q;
    return tail + 1;
  }
}
