package eddies.mapeditor;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import eddies.mapeditor.MapPicture.Surface;

/**
 * Territories from points (Draw's Borders layer): each point's cell is the part of its side, land
 * or sea, nearer to it than to the side's other points, found pixel by pixel on the land mask
 * ({@link MapFiles#land}), so a land cell never reaches into the sea nor a sea zone onto land.
 */
final class PointCells {
  // a cell under so many times the least area Make territories keeps joins a neighbour, as its
  // lines would leave too little inside it
  private static final int SMALL = 2;
  // the stroke's area in blocks of so many pixels: exact enough to say which areas it crosses
  private static final int BLOCK = 8;
  // the most sweeps; a few reach every pixel of a side, also around bays
  private static final int SWEEPS = 64;
  // small pieces are joined again so often at most: side by side ones take a pass or two
  private static final int JOIN_PASSES = 16;

  private PointCells() {}

  /**
   * The lines between the cells, a pixel wide, in a grid of the land's size times scale: set on
   * the cell's side where it meets another cell of its side; none along the coast. The arrays
   * are made here and never changed after.
   */
  record Borders(int width, int height, boolean[] line, boolean[] land) {

    /** Where lines are, in the grid's pixels; empty without one. */
    Rectangle bounds() {
      int left = width;
      int top = height;
      int right = -1;
      int bottom = -1;
      for (int p = 0; p < line.length; p++) {
        if (line[p]) {
          left = Math.min(left, p % width);
          right = Math.max(right, p % width);
          top = Math.min(top, p / width);
          bottom = Math.max(bottom, p / width);
        }
      }
      return right < 0
          ? new Rectangle()
          : new Rectangle(left, top, right - left + 1, bottom - top + 1);
    }

    /**
     * What the lines cover, in blocks a block wider than them on each side, for the drawn
     * stroke; runs of blocks that do not overlap, as an Area of many overlapping ones is slow.
     */
    Area area() {
      final int columns = (width + BLOCK - 1) / BLOCK;
      final int rows = (height + BLOCK - 1) / BLOCK;
      final boolean[] blocks = new boolean[columns * rows];
      for (int p = 0; p < line.length; p++) {
        if (line[p]) {
          blocks[(p / width / BLOCK) * columns + (p % width) / BLOCK] = true;
        }
      }
      final Path2D runs = new Path2D.Float();
      for (int y = 0; y < rows; y++) {
        int start = -1;
        for (int x = 0; x <= columns; x++) {
          final boolean in = x < columns && near(blocks, columns, rows, x, y);
          if (in && start < 0) {
            start = x;
          } else if (!in && start >= 0) {
            runs.append(
                new Rectangle(start * BLOCK, y * BLOCK, (x - start) * BLOCK, BLOCK), false);
            start = -1;
          }
        }
      }
      return new Area(runs);
    }

    /** Whether a block or one beside it holds a line. */
    private static boolean near(
        final boolean[] blocks, final int columns, final int rows, final int x, final int y) {
      for (int by = Math.max(0, y - 1); by <= Math.min(rows - 1, y + 1); by++) {
        for (int bx = Math.max(0, x - 1); bx <= Math.min(columns - 1, x + 1); bx++) {
          if (blocks[by * columns + bx]) {
            return true;
          }
        }
      }
      return false;
    }

    /** The lines in the color, two pixels wide so they show over a map zoomed out. */
    BufferedImage picture(final Color color) {
      final BufferedImage shown = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
      final int[] pixels = new int[line.length];
      for (int p = 0; p < line.length; p++) {
        final boolean on =
            line[p] || (p % width > 0 && line[p - 1]) || (p >= width && line[p - width]);
        pixels[p] = on ? color.getRGB() : 0;
      }
      shown.setRGB(0, 0, width, height, pixels, 0, width);
      return shown;
    }

    /**
     * Draws the lines, of a grid at scale 1, as the style's lines into a part of the picture that
     * starts at the point, each only over its own side, so the coast stays as it is.
     *
     * @return whether a pixel changed
     */
    boolean drawInto(final BufferedImage part, final Point at, final MapPicture.LineStyle style) {
      final int wide = Math.max(1, style.width());
      final int before = (wide - 1) / 2;
      final int rgb = style.color().getRGB();
      boolean changed = false;
      for (int y = Math.max(0, at.y - wide); y < Math.min(height, at.y + part.getHeight() + wide);
          y++) {
        for (int x = Math.max(0, at.x - wide); x < Math.min(width, at.x + part.getWidth() + wide);
            x++) {
          final int p = y * width + x;
          if (!line[p]) {
            continue;
          }
          for (int dy = -before; dy < wide - before; dy++) {
            for (int dx = -before; dx < wide - before; dx++) {
              final int px = x + dx;
              final int py = y + dy;
              final int ix = px - at.x;
              final int iy = py - at.y;
              if (px >= 0 && py >= 0 && px < width && py < height
                  && ix >= 0 && iy >= 0 && ix < part.getWidth() && iy < part.getHeight()
                  && land[py * width + px] == land[p]
                  && part.getRGB(ix, iy) != rgb) {
                part.setRGB(ix, iy, rgb);
                changed = true;
              }
            }
          }
        }
      }
      return changed;
    }
  }

  /**
   * The lines between the points' cells, the land read at the scale given (1 to draw them, less
   * for a quick preview). A point's side is the land's at its pixel; a cell under twice the least
   * area Make territories keeps ({@link MapPicture#minArea}) joins a cell beside it, and a part of
   * a side without a point gets no line.
   */
  static Borders borders(
      final BufferedImage landMask, final List<Point> points, final double scale) {
    final int width = Math.max(1, (int) Math.round(landMask.getWidth() * scale));
    final int height = Math.max(1, (int) Math.round(landMask.getHeight() * scale));
    final boolean[] land = sides(landMask, width, height);
    final int[] labels = new int[width * height];
    Arrays.fill(labels, -1);
    final double[] xs = new double[points.size()];
    final double[] ys = new double[points.size()];
    for (int i = 0; i < points.size(); i++) {
      xs[i] = points.get(i).x * width / (double) landMask.getWidth();
      ys[i] = points.get(i).y * height / (double) landMask.getHeight();
      final int x = (int) xs[i];
      final int y = (int) ys[i];
      if (x >= 0 && y >= 0 && x < width && y < height) {
        labels[y * width + x] = i;
      }
    }
    nearest(labels, land, width, height, xs, ys);
    final long least = (long) MapPicture.minArea(landMask) * SMALL;
    joinSmall(labels, land, width, height, (int) Math.ceil(least * scale * scale));
    return new Borders(width, height, lines(labels, land, width, height), land);
  }

  /**
   * The lines of a grid of territories ({@link TerritoryGrid}) over the land's picture, at scale
   * 1, only on the side given, else everywhere: each cell's pixels of a side labelled as a point's
   * cell is, so a piece the coast cuts too small joins a cell beside it, as there.
   */
  static Borders grid(
      final BufferedImage landMask,
      final TerritoryGrid.Pattern pattern,
      final int cellWidth,
      final Optional<Surface> side) {
    final int width = landMask.getWidth();
    final int height = landMask.getHeight();
    final BufferedImage cells = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = cells.createGraphics();
    final List<MapPicture.DetectedTerritory> grid =
        TerritoryGrid.grid(new Dimension(width, height), pattern, cellWidth).territories();
    for (int i = 0; i < grid.size(); i++) {
      // the cell's index + 1, as black is no cell
      g.setColor(new Color(i + 1));
      g.fillPolygon(grid.get(i).outlines().getFirst());
    }
    g.dispose();
    final boolean[] land = sides(landMask, width, height);
    final int[] labels = cells.getRGB(0, 0, width, height, null, 0, width);
    final boolean everywhere = side.isEmpty();
    final boolean onLand = side.filter(s -> s == Surface.LAND).isPresent();
    for (int p = 0; p < labels.length; p++) {
      labels[p] = everywhere || land[p] == onLand ? (labels[p] & 0xffffff) - 1 : -1;
    }
    joinSmall(labels, land, width, height, MapPicture.minArea(landMask) * SMALL);
    return new Borders(width, height, lines(labels, land, width, height), land);
  }

  /**
   * The lines of territories given as numbers ({@link TerritoryLayer}), at scale 1: where two numbers
   * of a side meet, none (0) counting as one too, so each is parted from the rest, and the coast
   * where land and sea of two of them, or of one and none, meet; a piece under the least area Done keeps joins the one
   * beside it, left joined so in the numbers.
   */
  static Borders painted(final BufferedImage landMask, final BufferedImage numbers) {
    final int width = numbers.getWidth();
    final int height = numbers.getHeight();
    final boolean[] land = sides(landMask, width, height);
    final int[] labels = numbers.getRaster().getSamples(0, 0, width, height, 0, (int[]) null);
    joinSmall(labels, land, width, height, MapPicture.minArea(landMask));
    numbers.getRaster().setSamples(0, 0, width, height, 0, labels);
    final boolean[] line = lines(labels, land, width, height);
    // the coast too, on the land, where one of them meets the other side: a picture laid in, eg
    // from another map, has none, and without it Done finds land and sea as one area
    for (int p = 0; p < labels.length; p++) {
      if (!land[p]) {
        continue;
      }
      final int x = p % width;
      for (final int q : new int[] {x > 0 ? p - 1 : -1, x < width - 1 ? p + 1 : -1, p - width, p + width}) {
        if (q >= 0 && q < labels.length && !land[q] && labels[p] != labels[q]) {
          line[p] = true;
        }
      }
    }
    return new Borders(width, height, line, land);
  }

  /** A line on the higher label's pixel where two cells of a side meet. */
  private static boolean[] lines(
      final int[] labels, final boolean[] land, final int width, final int height) {
    final boolean[] line = new boolean[labels.length];
    for (int p = 0; p < labels.length; p++) {
      final int x = p % width;
      final int y = p / width;
      // the higher label's pixel only: a line one pixel wide parts the cells for a 4-way fill
      line[p] =
          labels[p] >= 0
              && ((x > 0 && lower(labels, land, p, p - 1))
                  || (x < width - 1 && lower(labels, land, p, p + 1))
                  || (y > 0 && lower(labels, land, p, p - width))
                  || (y < height - 1 && lower(labels, land, p, p + width)));
    }
    return line;
  }

  private static boolean lower(final int[] labels, final boolean[] land, final int p, final int q) {
    return land[q] == land[p] && labels[q] >= 0 && labels[q] < labels[p];
  }

  /** Whether each pixel of a grid of the size given is land, read from the mask's nearest. */
  static boolean[] sides(final BufferedImage landMask, final int width, final int height) {
    final Raster raster = landMask.getRaster();
    final boolean[] land = new boolean[width * height];
    final int[] row = new int[landMask.getWidth()];
    for (int y = 0; y < height; y++) {
      raster.getSamples(
          0, Math.min(landMask.getHeight() - 1, (int) ((long) y * landMask.getHeight() / height)),
          landMask.getWidth(), 1, 0, row);
      for (int x = 0; x < width; x++) {
        land[y * width + x] = row[(int) ((long) x * landMask.getWidth() / width)] != 0;
      }
    }
    return land;
  }

  /**
   * Gives each pixel the nearest point it reaches without leaving its side: sweeps down and up
   * that take a neighbour's point when it is nearer, until none changes.
   */
  private static void nearest(
      final int[] labels,
      final boolean[] land,
      final int width,
      final int height,
      final double[] xs,
      final double[] ys) {
    final int[][] down = {{-1, 0}, {-1, -1}, {0, -1}, {1, -1}};
    final int[][] up = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}};
    boolean changed = true;
    for (int sweep = 0; changed && sweep < SWEEPS; sweep++) {
      changed = false;
      for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
          changed |= takeNearer(labels, land, width, height, xs, ys, x, y, down);
        }
      }
      for (int y = height - 1; y >= 0; y--) {
        for (int x = width - 1; x >= 0; x--) {
          changed |= takeNearer(labels, land, width, height, xs, ys, x, y, up);
        }
      }
    }
  }

  private static boolean takeNearer(
      final int[] labels,
      final boolean[] land,
      final int width,
      final int height,
      final double[] xs,
      final double[] ys,
      final int x,
      final int y,
      final int[][] around) {
    final int p = y * width + x;
    int best = labels[p];
    double distance = best < 0 ? Double.MAX_VALUE : squared(xs[best] - x, ys[best] - y);
    for (final int[] d : around) {
      final int nx = x + d[0];
      final int ny = y + d[1];
      if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
        continue;
      }
      final int q = ny * width + nx;
      final int label = labels[q];
      if (label >= 0 && label != best && land[q] == land[p]) {
        final double to = squared(xs[label] - x, ys[label] - y);
        if (to < distance) {
          best = label;
          distance = to;
        }
      }
    }
    if (best == labels[p]) {
      return false;
    }
    labels[p] = best;
    return true;
  }

  private static double squared(final double dx, final double dy) {
    return dx * dx + dy * dy;
  }

  /**
   * Gives each piece of a cell under the least area the cell beside it that it touches most, if
   * any, again until no piece changes, so small pieces side by side end in a big one.
   */
  static void joinSmall(
      final int[] labels,
      final boolean[] land,
      final int width,
      final int height,
      final int least) {
    // which piece's fill reached a pixel: its start + 1, 0 none yet
    final int[] seen = new int[labels.length];
    // the piece's pixels, also the queue its fill works through
    final int[] piece = new int[labels.length];
    boolean joined = true;
    for (int pass = 0; joined && pass < JOIN_PASSES; pass++) {
      joined = false;
      Arrays.fill(seen, 0);
      for (int start = 0; start < labels.length; start++) {
        joined |= joinIfSmall(labels, land, width, height, least, seen, piece, start);
      }
    }
  }

  /** Joins the piece at the start to a cell beside it if it is small; whether it did. */
  private static boolean joinIfSmall(
      final int[] labels,
      final boolean[] land,
      final int width,
      final int height,
      final int least,
      final int[] seen,
      final int[] piece,
      final int start) {
    if (seen[start] != 0 || labels[start] < 0) {
      return false;
    }
    final int label = labels[start];
    final int stamp = start + 1;
    int head = 0;
    int tail = 0;
    piece[tail++] = start;
    seen[start] = stamp;
    // part of a piece of its cell filled before, eg one it joined earlier in this pass: counted
    boolean partOfFilled = false;
    // the cells beside the piece by how much of it they touch: a sliver along a coast joins the
    // cell it lies against, not the sliver next to it
    final Map<Integer, Integer> touching = new HashMap<>();
    while (head < tail) {
      final int p = piece[head++];
      final int x = p % width;
      final int y = p / width;
      final int[] around = {
        x > 0 ? p - 1 : -1,
        x < width - 1 ? p + 1 : -1,
        y > 0 ? p - width : -1,
        y < height - 1 ? p + width : -1
      };
      for (final int q : around) {
        if (q < 0 || land[q] != land[p] || labels[q] < 0) {
          continue;
        }
        if (labels[q] != label) {
          if (tail < least) {
            touching.merge(labels[q], 1, Integer::sum);
          }
        } else if (seen[q] == 0) {
          seen[q] = stamp;
          piece[tail++] = q;
        } else if (seen[q] != stamp) {
          partOfFilled = true;
        }
      }
    }
    if (tail >= least || touching.isEmpty() || partOfFilled) {
      return false;
    }
    final int beside =
        touching.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    for (int i = 0; i < tail; i++) {
      labels[piece[i]] = beside;
      // unseen again, so the piece it joined counts it when that is filled in this pass
      seen[piece[i]] = 0;
    }
    return true;
  }

  /**
   * Points on a grid of the size given, each moved a little at random, only on the side chosen
   * and not within half a step of a point there is: about the side's area / size² of them.
   */
  static List<Point> fill(
      final BufferedImage landMask,
      final List<Point> points,
      final int size,
      final Surface side,
      final Random random) {
    final Raster raster = landMask.getRaster();
    final List<Point> added = new ArrayList<>();
    final double jitter = size / 2.0;
    // the points there are by grid square, so each try looks at the 3 x 3 squares around it
    final Map<Point, List<Point>> near = new HashMap<>();
    points.forEach(
        p ->
            near.computeIfAbsent(new Point(p.x / size, p.y / size), k -> new ArrayList<>())
                .add(p));
    for (int top = 0; top < landMask.getHeight(); top += size) {
      for (int left = 0; left < landMask.getWidth(); left += size) {
        final Point at =
            new Point(
                (int) (left + size / 2.0 + (random.nextDouble() - 0.5) * jitter),
                (int) (top + size / 2.0 + (random.nextDouble() - 0.5) * jitter));
        if (at.x >= 0
            && at.y >= 0
            && at.x < landMask.getWidth()
            && at.y < landMask.getHeight()
            && (raster.getSample(at.x, at.y, 0) != 0) == (side == Surface.LAND)
            && noneNear(near, at, size)) {
          added.add(at);
        }
      }
    }
    return added;
  }

  private static boolean noneNear(
      final Map<Point, List<Point>> near, final Point at, final int size) {
    for (int y = at.y / size - 1; y <= at.y / size + 1; y++) {
      for (int x = at.x / size - 1; x <= at.x / size + 1; x++) {
        for (final Point p : near.getOrDefault(new Point(x, y), List.of())) {
          if (p.distance(at) < size / 2.0) {
            return false;
          }
        }
      }
    }
    return true;
  }
}
