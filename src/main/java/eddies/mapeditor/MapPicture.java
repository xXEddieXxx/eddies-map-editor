package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.WritableRaster;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.imageio.ImageIO;

/**
 * Finds the territories in a picture of a map: areas separated by dark or thin grey border lines,
 * seas in blue.
 * Each area becomes a territory with its outline and center, areas next to each other across a line
 * become neighbours. Small areas, eg the letters of a name, are left out.
 */
final class MapPicture {
  private static final int DARK = 64;
  // a pixel this much darker than a pixel on both sides within LINE_REACH is part of a thin line
  private static final int LINE_CONTRAST = 40;
  private static final int LINE_REACH = 3;
  // across, down and both diagonals
  private static final int[] LINE_DX = {1, 0, 1, 1};
  private static final int[] LINE_DY = {0, 1, 1, -1};
  // the four pixels beside a pixel
  private static final int[] SIDE_DX = {1, -1, 0, 0};
  private static final int[] SIDE_DY = {0, 0, 1, -1};
  // the widest line the eraser finds the colors beside, as lineStyle measures lines up to it
  private static final int MAX_ERASED_LINE = 12;
  private static final int ERASE_PASSES = 4;
  // a line pixel's color channels differ less than this: it is grey
  private static final int GREY = 30;
  private static final int REACH = 4;
  private static final int MIN_SUPPORT = 3;
  private static final double EPSILON = 1.0;
  // a drawn line's end is cut back to a border it crosses this much farther than the nearest
  private static final double OVERSHOOT_SLACK = 3;
  // every 4th pixel of a drawn line keeps its shape and hides the stairs of rounding
  private static final int SMOOTH_STEP = 4;
  // how far, in pixels, areas grow into the dark line around them, so outlines lie on the line
  private static final int GROW = 2;
  // a smaller area holding a known point is still kept, from this many pixels, not a speck
  private static final int MIN_KNOWN_AREA = 30;
  // the widest gap in a line closed where it joins areas the map knows apart; an eraser's band is
  // wider, so a border erased on purpose stays open
  private static final int GAP = 1;
  // how far around a pixel is looked to tell whether it is on the land or the sea side of a coast
  private static final int COAST_RADIUS = 2;
  // the 8 neighbours of a pixel, clockwise on the screen, starting west
  private static final int[] DX = {-1, -1, 0, 1, 1, 1, 0, -1};
  private static final int[] DY = {0, -1, -1, -1, 0, 1, 1, 1};

  /** A territory found in the picture. */
  record DetectedTerritory(String name, boolean water, List<Polygon> outlines, Point center) {}

  /** Two territories next to each other. */
  record Neighbours(String t1, String t2) {}

  /** What the picture shows: its size, the territories and which of them touch. */
  record DetectedMap(
      Dimension size, List<DetectedTerritory> territories, List<Neighbours> connections) {}

  /** An area of the picture: its label and what is summed over its pixels. */
  private record Region(
      int label, int area, long sumX, long sumY, long sumR, long sumG, long sumB, int first) {}

  private final int width;
  private final int height;
  private final int[] rgb;
  // -1 for a border pixel, else the label of its area; after dropping small areas 0 for those
  private final int[] labels;
  // smaller areas are dropped, eg gaps where a line nearly meets another
  private final int minArea;
  // points of territories the map has, eg their centers: a smaller area holding one is kept
  private final List<Point> known;

  private MapPicture(final BufferedImage image, final int minArea, final List<Point> known) {
    width = image.getWidth();
    height = image.getHeight();
    rgb = image.getRGB(0, 0, width, height, null, 0, width);
    labels = new int[width * height];
    this.minArea = minArea;
    this.known = List.copyOf(known);
  }

  /** The least area of a territory Make territories keeps, in pixels. */
  static int minArea(final BufferedImage image) {
    return Math.max(30, image.getWidth() * image.getHeight() / 20_000);
  }

  /** Reads a picture of a map; an IOException also for a file that is no picture. */
  static BufferedImage read(final Path file) throws IOException {
    final BufferedImage image = ImageIO.read(file.toFile());
    if (image == null) {
      throw new IOException(file.getFileName() + " is no picture the map maker can read");
    }
    return image;
  }

  /** How the picture's border lines are drawn: their width in pixels and their color. */
  record LineStyle(int width, Color color) {}

  /**
   * The width and color most of the picture's border lines have: the commonest run of line pixels
   * across rows, up to 12 pixels, of its dark lines or of its thin grey ones (not the smoothed edge
   * of a dark one), whichever has more pixels; 2 pixels black for a picture without lines.
   */
  static LineStyle lineStyle(final BufferedImage image) {
    // the dark lines without their smoothed edges, or the thin grey ones, whichever has more
    final Optional<Measured> dark = styleOf(image, (x, y) -> isOpaqueDark(image.getRGB(x, y)));
    final Optional<Measured> grey =
        styleOf(
            image,
            (x, y) ->
                !isOpaqueDark(image.getRGB(x, y))
                    && isThinLineAt(image, x, y)
                    && !nearDark(image, x, y));
    return Stream.of(dark, grey)
        .flatMap(Optional::stream)
        .max(Comparator.comparingInt(Measured::pixels))
        .map(Measured::style)
        .orElse(new LineStyle(2, Color.BLACK));
  }

  private static boolean isOpaqueDark(final int argb) {
    return isBorder(argb) && (argb >>> 24) >= 128;
  }

  /** A dark line's pixel within LINE_REACH: a grey one there is its smoothed edge, no line. */
  private static boolean nearDark(final BufferedImage image, final int x, final int y) {
    final int bottom = Math.min(image.getHeight() - 1, y + LINE_REACH);
    final int right = Math.min(image.getWidth() - 1, x + LINE_REACH);
    for (int py = Math.max(0, y - LINE_REACH); py <= bottom; py++) {
      for (int px = Math.max(0, x - LINE_REACH); px <= right; px++) {
        if (isOpaqueDark(image.getRGB(px, py))) {
          return true;
        }
      }
    }
    return false;
  }

  /** A line style and how many of the sampled pixels have it. */
  private record Measured(LineStyle style, int pixels) {}

  /** The commonest run of line pixels across every 4th row, and their commonest color. */
  private static Optional<Measured> styleOf(final BufferedImage image, final LinePixel line) {
    final int[] widths = new int[13];
    final Map<Integer, Integer> colors = new HashMap<>();
    // every 4th row is plenty to find the commonest
    for (int y = 0; y < image.getHeight(); y += 4) {
      int start = -1;
      for (int x = 0; x < image.getWidth(); x++) {
        if (line.at(x, y)) {
          if (start < 0) {
            start = x;
          }
          colors.merge(image.getRGB(x, y) | 0xFF000000, 1, Integer::sum);
        } else {
          if (start > 0 && x - start < widths.length) {
            widths[x - start]++;
          }
          start = -1;
        }
      }
    }
    if (colors.isEmpty()) {
      return Optional.empty();
    }
    int common = 2;
    for (int w = 1; w < widths.length; w++) {
      if (widths[w] > widths[common]) {
        common = w;
      }
    }
    final int color =
        colors.entrySet().stream().max(Map.Entry.comparingByValue()).orElseThrow().getKey();
    return Optional.of(
        new Measured(
            new LineStyle(common, new Color(color)),
            colors.values().stream().mapToInt(Integer::intValue).sum()));
  }

  @FunctionalInterface
  private interface LinePixel {
    boolean at(int x, int y);
  }

  /**
   * The line with each end brought to the border line nearest it, so the areas it cuts close: an
   * end short of a border line is drawn on to it, one just past it is cut back to it, each within
   * reach pixels; the picture's edge counts as a border. A line closed already (its last point its
   * first), or else one whose end comes back within reach of its start, is a loop, closed and kept
   * as it is: it encloses an area on its own, eg an island. Empty when an end is farther from any,
   * or when nothing is left off the border lines.
   */
  static Optional<List<Point>> snapToBorders(
      final BufferedImage image, final List<Point> line, final int reach) {
    final Optional<List<Point>> loop = closed(line, reach);
    if (line.getFirst().equals(line.getLast()) && loop.isPresent()) {
      return loop;
    }
    return snapStart(image, everyPixel(line), reach)
        .flatMap(snapped -> snapStart(image, snapped.reversed(), reach))
        .map(List::reversed)
        .filter(snapped -> snapped.stream().anyMatch(p -> !isBorderAt(image, p)))
        .map(MapPicture::smoothed)
        .or(() -> loop);
  }

  /**
   * The line closed, its end joined to its start, when they are within reach; empty for a line
   * too short around to enclose more than a dot.
   */
  private static Optional<List<Point>> closed(final List<Point> line, final int reach) {
    if (line.getFirst().distance(line.getLast()) > reach) {
      return Optional.empty();
    }
    final List<Point> loop = new ArrayList<>(line);
    if (!loop.getLast().equals(loop.getFirst())) {
      loop.add(loop.getFirst());
    }
    final List<Point> path = everyPixel(loop);
    return path.size() > 4 * reach ? Optional.of(smoothed(path)) : Optional.empty();
  }

  /** The line's points one pixel apart, so a step cannot jump over a thin line. */
  private static List<Point> everyPixel(final List<Point> line) {
    final List<Point> path = new ArrayList<>(List.of(line.getFirst()));
    for (int i = 1; i < line.size(); i++) {
      final Point from = line.get(i - 1);
      final Point to = line.get(i);
      final int steps = Math.max(Math.abs(to.x - from.x), Math.abs(to.y - from.y));
      for (int step = 1; step <= steps; step++) {
        path.add(
            new Point(
                from.x + Math.round((to.x - from.x) * (float) step / steps),
                from.y + Math.round((to.y - from.y) * (float) step / steps)));
      }
    }
    return path;
  }

  /** Every few of the pixel steps and both ends, so a wide line is not drawn in stairs. */
  private static List<Point> smoothed(final List<Point> path) {
    final List<Point> kept = new ArrayList<>();
    for (int i = 0; i < path.size(); i += SMOOTH_STEP) {
      kept.add(path.get(i));
    }
    if (!kept.getLast().equals(path.getLast())) {
      kept.add(path.getLast());
    }
    return kept;
  }

  /**
   * The path from its start's border line: cut back to a border it crosses about as near as the
   * nearest one, so only an end drawn past a line is cut; else on from the nearest border.
   */
  private static Optional<List<Point>> snapStart(
      final BufferedImage image, final List<Point> path, final int reach) {
    final Optional<Point> nearest = nearestBorder(image, path.getFirst(), reach);
    if (nearest.isEmpty()) {
      return Optional.empty();
    }
    final double cutWithin = path.getFirst().distance(nearest.get()) + OVERSHOOT_SLACK;
    double walked = 0;
    for (int i = 0; i < path.size() && walked <= cutWithin; i++) {
      if (i > 0) {
        walked += path.get(i - 1).distance(path.get(i));
      }
      if (walked <= cutWithin && isBorderAt(image, path.get(i))) {
        return Optional.of(path.subList(i, path.size()));
      }
    }
    final List<Point> extended = new ArrayList<>(List.of(nearest.get()));
    extended.addAll(path);
    return Optional.of(extended);
  }

  /** The border pixel nearest the point within reach, the picture's edge counting as one. */
  private static Optional<Point> nearestBorder(
      final BufferedImage image, final Point at, final int reach) {
    Optional<Point> nearest = Optional.empty();
    double best = reach + 0.5;
    for (int y = at.y - reach; y <= at.y + reach; y++) {
      for (int x = at.x - reach; x <= at.x + reach; x++) {
        final Point candidate = new Point(x, y);
        final double distance = at.distance(candidate);
        if (distance < best && isBorderAt(image, candidate)) {
          best = distance;
          nearest = Optional.of(candidate);
        }
      }
    }
    return nearest;
  }

  /** A pixel of the picture's lines ({@link #lines}), or one outside it: the edge stops areas too. */
  static boolean isBorderAt(final BufferedImage image, final Point at) {
    return isBorderAt(image, at.x, at.y);
  }

  private static boolean isBorderAt(final BufferedImage image, final int x, final int y) {
    if (x < 0 || y < 0 || x >= image.getWidth() || y >= image.getHeight()) {
      return true;
    }
    return isBorder(image.getRGB(x, y)) || isThinLineAt(image, x, y);
  }

  /** {@link #isThinLine} of a pixel of the picture. */
  private static boolean isThinLineAt(final BufferedImage image, final int x, final int y) {
    final int argb = image.getRGB(x, y);
    // a pixel lighter than this is never that much darker than both its sides
    return luminance(argb) <= 255 - LINE_CONTRAST
        && isGrey(argb)
        && isThinLine(
            (px, py) ->
                px < 0 || py < 0 || px >= image.getWidth() || py >= image.getHeight()
                    ? -1
                    : luminance(image.getRGB(px, py)),
            x,
            y);
  }

  /** A pixel without much color: borders are drawn grey, rivers and names often in color. */
  private static boolean isGrey(final int argb) {
    final int r = (argb >> 16) & 0xFF;
    final int g = (argb >> 8) & 0xFF;
    final int b = argb & 0xFF;
    return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b)) < GREY;
  }

  /**
   * The pixels of the picture's border lines: dark or see-through ones ({@link #isBorder}), and
   * grey ones of a thin line clearly darker than both sides of it, eg between white areas; the
   * edge between a darker and a lighter area is not one, nor a colored line, eg a river.
   */
  private static boolean[] lines(final int[] rgb, final int width, final int height) {
    final int[] luminance = new int[rgb.length];
    for (int i = 0; i < rgb.length; i++) {
      luminance[i] = luminance(rgb[i]);
    }
    final Luminance at =
        (x, y) -> x < 0 || y < 0 || x >= width || y >= height ? -1 : luminance[y * width + x];
    final boolean[] lines = new boolean[rgb.length];
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        final int p = y * width + x;
        lines[p] = isBorder(rgb[p]) || isGrey(rgb[p]) && isThinLine(at, x, y);
      }
    }
    return lines;
  }

  /** The luminance of a pixel, -1 outside the picture. */
  @FunctionalInterface
  private interface Luminance {
    int at(int x, int y);
  }

  /**
   * Whether the pixel is at least LINE_CONTRAST darker than a pixel within LINE_REACH on each side
   * of it, across, down or on a diagonal: a line up to 5 pixels wide has such a pixel.
   */
  private static boolean isThinLine(final Luminance luminance, final int x, final int y) {
    final int own = luminance.at(x, y);
    for (int d = 0; d < LINE_DX.length; d++) {
      int before = -1;
      int after = -1;
      for (int k = 1; k <= LINE_REACH; k++) {
        before = Math.max(before, luminance.at(x - LINE_DX[d] * k, y - LINE_DY[d] * k));
        after = Math.max(after, luminance.at(x + LINE_DX[d] * k, y + LINE_DY[d] * k));
      }
      if (Math.min(before, after) >= own + LINE_CONTRAST) {
        return true;
      }
    }
    return false;
  }

  private static int luminance(final int argb) {
    return (((argb >> 16) & 0xFF) * 299 + ((argb >> 8) & 0xFF) * 587 + (argb & 0xFF) * 114) / 1000;
  }

  /**
   * A copy of the picture without the border lines under a stroke of this width along the points:
   * each line pixel there ({@link #lines}) gets the color of the nearest pixel that is no line, so
   * the areas on both sides grow to the line's middle; no other pixel changes. Empty when there is
   * no line under the stroke.
   */
  static Optional<BufferedImage> withoutLines(
      final BufferedImage image, final List<Point> stroke, final int width) {
    final Rectangle picture = new Rectangle(image.getWidth(), image.getHeight());
    final Path2D path = new Path2D.Double();
    path.moveTo(stroke.getFirst().x, stroke.getFirst().y);
    // a click is a dot: a line to itself draws the round end
    stroke.forEach(p -> path.lineTo(p.x, p.y));
    final Rectangle box = path.getBounds();
    // colors come from beside the line, also when it is wider than the brush
    final int reach = width / 2 + MAX_ERASED_LINE;
    box.grow(reach + 1, reach + 1);
    final Rectangle within = box.intersection(picture);
    if (within.isEmpty()) {
      return Optional.empty();
    }
    final boolean[] under = strokeMask(path, width, within);
    final boolean[] near = strokeMask(path, width + 2 * MAX_ERASED_LINE, within);
    BufferedImage erased = image;
    // a line's smoothed edge may be left as a thinner line: taken out too
    for (int pass = 0; pass < ERASE_PASSES; pass++) {
      final Optional<BufferedImage> next = erasedOnce(erased, erased == image, under, near, within);
      if (next.isEmpty()) {
        break;
      }
      erased = next.get();
    }
    return erased == image ? Optional.empty() : Optional.of(erased);
  }

  /**
   * As {@link #withoutLines(BufferedImage, List, int)} for the line pixels among these pixels of a
   * box of the picture, eg the whole border between two territories ({@link
   * MapFiles#sharedBorderAt}).
   *
   * @param among row by row, which of the box's pixels to clear of lines
   */
  static Optional<BufferedImage> withoutLines(
      final BufferedImage image, final Rectangle box, final boolean[] among) {
    final Rectangle grown = new Rectangle(box);
    grown.grow(MAX_ERASED_LINE + 1, MAX_ERASED_LINE + 1);
    final Rectangle within = grown.intersection(new Rectangle(image.getWidth(), image.getHeight()));
    if (within.isEmpty()) {
      return Optional.empty();
    }
    final boolean[] under = new boolean[within.width * within.height];
    for (int p = 0; p < among.length; p++) {
      final int x = box.x + p % box.width - within.x;
      final int y = box.y + p / box.width - within.y;
      if (among[p] && x >= 0 && y >= 0 && x < within.width && y < within.height) {
        under[y * within.width + x] = true;
      }
    }
    // colors come from beside the line, as for a stroke
    final boolean[] near = dilated(under, within.width, MAX_ERASED_LINE);
    BufferedImage erased = image;
    for (int pass = 0; pass < ERASE_PASSES; pass++) {
      final Optional<BufferedImage> next = erasedOnce(erased, erased == image, under, near, within);
      if (next.isEmpty()) {
        break;
      }
      erased = next.get();
    }
    return erased == image ? Optional.empty() : Optional.of(erased);
  }

  /** The pixels within so many pixels, across or down, of one that is set; rows of this width. */
  static boolean[] dilated(final boolean[] set, final int width, final int by) {
    final int height = width == 0 ? 0 : set.length / width;
    final boolean[] across = new boolean[set.length];
    for (int y = 0; y < height; y++) {
      // how far back the last set pixel of the row is, then the same from the right
      int since = by + 1;
      for (int x = 0; x < width; x++) {
        since = set[y * width + x] ? 0 : since + 1;
        across[y * width + x] = since <= by;
      }
      since = by + 1;
      for (int x = width - 1; x >= 0; x--) {
        since = set[y * width + x] ? 0 : since + 1;
        across[y * width + x] |= since <= by;
      }
    }
    final boolean[] both = new boolean[set.length];
    for (int x = 0; x < width; x++) {
      int since = by + 1;
      for (int y = 0; y < height; y++) {
        since = across[y * width + x] ? 0 : since + 1;
        both[y * width + x] = since <= by;
      }
      since = by + 1;
      for (int y = height - 1; y >= 0; y--) {
        since = across[y * width + x] ? 0 : since + 1;
        both[y * width + x] |= since <= by;
      }
    }
    return both;
  }

  /** The box's pixels a stroke of this width along the path covers. */
  private static boolean[] strokeMask(final Path2D path, final int width, final Rectangle box) {
    final BufferedImage mask =
        new BufferedImage(box.width, box.height, BufferedImage.TYPE_BYTE_GRAY);
    final Graphics2D g = mask.createGraphics();
    g.translate(-box.x, -box.y);
    g.setColor(Color.WHITE);
    g.setStroke(new BasicStroke(width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(path);
    g.dispose();
    final byte[] gray = ((DataBufferByte) mask.getRaster().getDataBuffer()).getData();
    final boolean[] covered = new boolean[gray.length];
    for (int i = 0; i < gray.length; i++) {
      covered[i] = gray[i] != 0;
    }
    return covered;
  }

  /**
   * One pass of {@link #withoutLines}: colors spread from the pixels near the stroke that are no
   * line into the line pixels, step by step, and stay on those under it; into a copy if asked.
   * Empty when no line pixel under the stroke got a color.
   */
  private static Optional<BufferedImage> erasedOnce(
      final BufferedImage image,
      final boolean copy,
      final boolean[] under,
      final boolean[] near,
      final Rectangle box) {
    final int[] color = new int[near.length];
    // 0: no line, or not near; 1: a line pixel waiting for its color
    final byte[] waiting = new byte[near.length];
    final int[] queue = new int[near.length];
    int queued = 0;
    boolean any = false;
    for (int p = 0; p < near.length; p++) {
      if (near[p]) {
        final Point at = new Point(box.x + p % box.width, box.y + p / box.width);
        if (isBorderAt(image, at)) {
          waiting[p] = 1;
          any |= under[p];
        } else {
          color[p] = image.getRGB(at.x, at.y);
          queue[queued++] = p;
        }
      }
    }
    if (!any || queued == 0) {
      return Optional.empty();
    }
    for (int next = 0; next < queued; next++) {
      final int p = queue[next];
      final int x = p % box.width;
      final int y = p / box.width;
      for (int d = 0; d < 4; d++) {
        final int nx = x + SIDE_DX[d];
        final int ny = y + SIDE_DY[d];
        if (nx >= 0 && ny >= 0 && nx < box.width && ny < box.height) {
          final int n = ny * box.width + nx;
          if (waiting[n] == 1) {
            waiting[n] = 0;
            color[n] = color[p];
            queue[queued++] = n;
          }
        }
      }
    }
    final BufferedImage erased;
    if (copy) {
      erased =
          new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
      final Graphics2D g = erased.createGraphics();
      g.drawImage(image, 0, 0, null);
      g.dispose();
    } else {
      erased = image;
    }
    boolean changed = false;
    for (int p = 0; p < near.length; p++) {
      // a line pixel got a color unless no pixel beside its line is near
      if (under[p] && color[p] != 0) {
        final int x = box.x + p % box.width;
        final int y = box.y + p / box.width;
        if (erased.getRGB(x, y) != color[p]) {
          erased.setRGB(x, y, color[p]);
          changed = true;
        }
      }
    }
    return changed ? Optional.of(erased) : Optional.empty();
  }

  static DetectedMap detect(final BufferedImage image) {
    return detect(image, List.of());
  }

  /**
   * As {@link #detect(BufferedImage)}, keeping also an area too small to be told from a gap in a
   * line if one of the points is in it, eg a small island whose center the map has (1911 Theatre
   * of Empires: Cyprus, Malta), while the islets a sea zone holds stay the sea zone's.
   */
  static DetectedMap detect(final BufferedImage image, final Collection<Point> known) {
    return new MapPicture(image, minArea(image), List.copyOf(known)).detect();
  }

  /**
   * As {@link #detect(BufferedImage)}, only within the box, eg around borders drawn, which is faster
   * on a big picture; areas the box cuts end at its edge. Outlines and centers are the picture's,
   * the areas as small as there are dropped, but one holding a known point, as {@link
   * #detect(BufferedImage, Collection)}; the points in the picture's coordinates.
   */
  static DetectedMap detect(
      final BufferedImage image, final Rectangle box, final Collection<Point> known) {
    final Rectangle within = box.intersection(new Rectangle(image.getWidth(), image.getHeight()));
    final Dimension size = new Dimension(image.getWidth(), image.getHeight());
    if (within.isEmpty()) {
      return new DetectedMap(size, List.of(), List.of());
    }
    final DetectedMap found =
        new MapPicture(
                image.getSubimage(within.x, within.y, within.width, within.height),
                minArea(image),
                known.stream()
                    .filter(within::contains)
                    .map(p -> new Point(p.x - within.x, p.y - within.y))
                    .toList())
            .detect();
    return new DetectedMap(
        size,
        found.territories().stream()
            .map(
                t ->
                    new DetectedTerritory(
                        t.name(),
                        t.water(),
                        t.outlines().stream()
                            .map(
                                o -> {
                                  final Polygon moved = new Polygon(o.xpoints, o.ypoints, o.npoints);
                                  moved.translate(within.x, within.y);
                                  return moved;
                                })
                            .toList(),
                        new Point(t.center().x + within.x, t.center().y + within.y)))
            .toList(),
        found.connections());
  }

  private DetectedMap detect() {
    final List<Region> kept = keptRegions();
    final List<int[]> touching = touching();
    final Map<Integer, Point> centers = new HashMap<>();
    kept.forEach(r -> centers.put(r.label(), center(r)));
    // traced from the first pixel of the grown area in scan order, which has none of it to the west
    final Grown grown = grow();
    final List<Region> ordered =
        kept.stream()
            .sorted(
                Comparator.<Region>comparingInt(r -> centers.get(r.label()).y)
                    .thenComparingInt(r -> centers.get(r.label()).x))
            .toList();
    // a territory's place in the list, to name and order the connections
    final Map<Integer, Integer> rank = new HashMap<>();
    final List<DetectedTerritory> territories = new ArrayList<>();
    int land = 0;
    int sea = 0;
    for (final Region region : ordered) {
      final boolean water = isWater(region);
      rank.put(region.label(), territories.size());
      territories.add(
          new DetectedTerritory(
              water ? "Sea Zone " + ++sea : "Territory " + ++land,
              water,
              List.of(outline(region.label(), grown)),
              centers.get(region.label())));
    }
    final List<Neighbours> connections =
        touching.stream()
            .map(pair -> new int[] {rank.get(pair[0]), rank.get(pair[1])})
            .map(pair -> new int[] {Math.min(pair[0], pair[1]), Math.max(pair[0], pair[1])})
            .sorted(Comparator.<int[]>comparingInt(p -> p[0]).thenComparingInt(p -> p[1]))
            .map(p -> new Neighbours(territories.get(p[0]).name(), territories.get(p[1]).name()))
            .toList();
    return new DetectedMap(new Dimension(width, height), territories, connections);
  }

  /** Labels all areas and keeps those big enough; the others become 0 in the labels. */
  private List<Region> keptRegions() {
    final boolean[] lines = lines(rgb, width, height);
    for (int i = 0; i < rgb.length; i++) {
      labels[i] = lines[i] ? -1 : 0;
    }
    final List<Region> all = new ArrayList<>();
    final int[] stack = new int[labels.length];
    int next = 1;
    for (int start = 0; start < labels.length; start++) {
      if (labels[start] == 0) {
        final Region region = fill(start, next++, stack);
        // a speck is never kept, so the list does not hold every one of a noisy picture
        if (region.area() >= MIN_KNOWN_AREA) {
          all.add(region);
        }
      }
    }
    next = partedAtGapsAndCoasts(all, stack, next);
    // shortcut: a point is any territory's center, so a sea zone's center on an islet keeps that
    // islet as an area of its own; pass whether a point is sea if a map shows that
    final Set<Integer> holdingKnown = new HashSet<>();
    known.stream()
        .filter(p -> p.x >= 0 && p.y >= 0 && p.x < width && p.y < height)
        .forEach(p -> holdingKnown.add(labels[p.y * width + p.x]));
    final List<Region> kept =
        all.stream()
            .filter(r -> r.area() >= minArea || holdingKnown.contains(r.label()))
            .collect(Collectors.toCollection(ArrayList::new));
    final boolean[] isKept = new boolean[next];
    kept.forEach(r -> isKept[r.label()] = true);
    for (int i = 0; i < labels.length; i++) {
      labels[i] = labels[i] > 0 && isKept[labels[i]] ? labels[i] : 0;
    }
    return kept;
  }

  /**
   * Parts an area holding two or more known points where its lines have gaps of {@link #GAP}
   * px, eg a missing pixel in 1911's border of Alsace and Champagne, and, with points on land
   * and at sea, along the coast, eg an island whose coast line was erased; only if that parts the
   * points, as an area without them may have a narrow neck that is meant.
   *
   * @return the next free label
   */
  private int partedAtGapsAndCoasts(
      final List<Region> all, final int[] stack, final int firstFree) {
    final Map<Integer, List<Integer>> knownIn = new HashMap<>();
    known.stream()
        .filter(p -> p.x >= 0 && p.y >= 0 && p.x < width && p.y < height)
        .map(p -> p.y * width + p.x)
        .distinct()
        .filter(p -> labels[p] > 0)
        .forEach(p -> knownIn.computeIfAbsent(labels[p], l -> new ArrayList<>()).add(p));
    knownIn.values().removeIf(points -> points.size() < 2);
    final Map<Integer, IntStream.Builder> pixelsOf = new HashMap<>();
    knownIn.keySet().forEach(label -> pixelsOf.put(label, IntStream.builder()));
    for (int p = 0; p < labels.length; p++) {
      final IntStream.Builder of = pixelsOf.get(labels[p]);
      if (of != null) {
        of.add(p);
      }
    }
    // by pixel, whether it is on the sea side of a coast; set only within the area being parted
    final boolean[] water = knownIn.isEmpty() ? new boolean[0] : new boolean[labels.length];
    int next = firstFree;
    for (final Map.Entry<Integer, List<Integer>> entry : knownIn.entrySet()) {
      final int label = entry.getKey();
      final int[] pixels = pixelsOf.get(label).build().toArray();
      // a known point stays in an area, so the area holding it is kept
      final int[] gaps =
          Arrays.stream(pixels).filter(p -> inGap(p) && !entry.getValue().contains(p)).toArray();
      Arrays.stream(gaps).forEach(p -> labels[p] = -1);
      Arrays.stream(pixels).filter(p -> labels[p] == label).forEach(p -> labels[p] = 0);
      final boolean coast = markedSeaSide(pixels, entry.getValue(), water);
      final Joins joins = coast ? (p, n) -> water[p] == water[n] : (p, n) -> true;
      final List<Region> parts = new ArrayList<>();
      for (final int p : pixels) {
        if (labels[p] == 0) {
          parts.add(fill(p, next++, stack, joins));
        }
      }
      Arrays.stream(pixels).forEach(p -> water[p] = false);
      final Set<Integer> withKnown =
          entry.getValue().stream().map(p -> labels[p]).collect(Collectors.toSet());
      if (withKnown.size() > 1) {
        all.removeIf(r -> r.label() == label);
        // a pocket on the other side of a coast, eg a lake without a line, stays a hole in its part
        // shortcut: a pocket on the area's edge leaves a gap that grow closes only 2 px of; give
        // it to the part it touches if such pictures show gaps between outlines
        parts.stream()
            .filter(r -> withKnown.contains(r.label()) || !coast && r.area() >= MIN_KNOWN_AREA)
            .forEach(all::add);
      } else {
        Arrays.stream(pixels).forEach(p -> labels[p] = label);
      }
    }
    return next;
  }

  /**
   * With known points both on land and at sea, marks the area's pixels on the sea side of its
   * coast, which the fill then does not cross; a side is what most pixels around say, so a river
   * or a wave line is no coast.
   *
   * @return whether the area has known points on both sides
   */
  // shortcut: a sea zone's center on an islet without a line reads as land; pass whether a known
  // point is sea if such maps part wrongly
  private boolean markedSeaSide(
      final int[] pixels, final List<Integer> points, final boolean[] water) {
    if (points.stream().map(this::isWaterAround).distinct().count() < 2) {
      return false;
    }
    Arrays.stream(pixels).filter(this::isWaterAround).forEach(p -> water[p] = true);
    return true;
  }

  /** Whether most of the free pixels within {@link #COAST_RADIUS} px look like sea. */
  private boolean isWaterAround(final int p) {
    final int x = p % width;
    final int y = p / width;
    int water = 0;
    int free = 0;
    final int right = Math.min(width - 1, x + COAST_RADIUS);
    final int bottom = Math.min(height - 1, y + COAST_RADIUS);
    for (int ny = Math.max(0, y - COAST_RADIUS); ny <= bottom; ny++) {
      for (int nx = Math.max(0, x - COAST_RADIUS); nx <= right; nx++) {
        final int n = ny * width + nx;
        if (labels[n] != -1) {
          free++;
          water += isWater(rgb[n]) ? 1 : 0;
        }
      }
    }
    return water * 2 > free;
  }

  /** Whether the fill goes on from a pixel to its neighbour. */
  @FunctionalInterface
  private interface Joins {
    boolean joins(int pixel, int neighbour);
  }

  /** Whether a free pixel lies between line pixels at most {@link #GAP} px off on both sides. */
  private boolean inGap(final int p) {
    final int x = p % width;
    final int y = p / width;
    for (int d = 0; d < 4; d++) {
      if (lineWithinGap(x, y, DX[d], DY[d]) && lineWithinGap(x, y, -DX[d], -DY[d])) {
        return true;
      }
    }
    return false;
  }

  private boolean lineWithinGap(final int x, final int y, final int dx, final int dy) {
    for (int step = 1; step <= GAP; step++) {
      final int nx = x + dx * step;
      final int ny = y + dy * step;
      if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
        return false;
      }
      if (labels[ny * width + nx] == -1) {
        return true;
      }
    }
    return false;
  }

  /** A dark or mostly transparent pixel, part of a border line. */
  static boolean isBorder(final int argb) {
    final int alpha = argb >>> 24;
    final int r = (argb >> 16) & 0xFF;
    final int g = (argb >> 8) & 0xFF;
    final int b = argb & 0xFF;
    return alpha < 128 || (r * 299 + g * 587 + b * 114) / 1000 < DARK;
  }

  /** Labels the 4-connected area at the start pixel, with a stack instead of recursion. */
  private Region fill(final int start, final int label, final int[] stack) {
    return fill(start, label, stack, (p, n) -> true);
  }

  private Region fill(final int start, final int label, final int[] stack, final Joins joins) {
    int top = 0;
    stack[top++] = start;
    labels[start] = label;
    int area = 0;
    long sumX = 0;
    long sumY = 0;
    long sumR = 0;
    long sumG = 0;
    long sumB = 0;
    while (top > 0) {
      final int p = stack[--top];
      final int x = p % width;
      final int y = p / width;
      area++;
      sumX += x;
      sumY += y;
      sumR += (rgb[p] >> 16) & 0xFF;
      sumG += (rgb[p] >> 8) & 0xFF;
      sumB += rgb[p] & 0xFF;
      final int[] around = {
        x > 0 ? p - 1 : -1,
        x < width - 1 ? p + 1 : -1,
        y > 0 ? p - width : -1,
        y < height - 1 ? p + width : -1
      };
      for (final int n : around) {
        if (n >= 0 && labels[n] == 0 && joins.joins(p, n)) {
          labels[n] = label;
          stack[top++] = n;
        }
      }
    }
    return new Region(label, area, sumX, sumY, sumR, sumG, sumB, start);
  }

  private static boolean isWater(final Region region) {
    final long area = region.area();
    return isWater(region.sumR() / area, region.sumG() / area, region.sumB() / area);
  }

  private static boolean isWater(final int rgb) {
    return isWater((rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF);
  }

  private static boolean isWater(final long r, final long g, final long b) {
    // pale sea blue too, eg 221 240 246, but not a greenish land
    return b > r + 15 && b > g;
  }

  /**
   * The mean pixel if it is in the area; else the middle of the longest run of the area on the
   * mean's row; else the area's first pixel.
   */
  private Point center(final Region region) {
    final int x = (int) (region.sumX() / region.area());
    final int y = (int) (region.sumY() / region.area());
    if (labels[y * width + x] == region.label()) {
      return new Point(x, y);
    }
    int bestStart = 0;
    int bestLength = 0;
    int runStart = -1;
    for (int column = 0; column <= width; column++) {
      final boolean inside = column < width && labels[y * width + column] == region.label();
      if (inside && runStart < 0) {
        runStart = column;
      } else if (!inside && runStart >= 0) {
        if (column - runStart > bestLength) {
          bestLength = column - runStart;
          bestStart = runStart;
        }
        runStart = -1;
      }
    }
    return bestLength > 0
        ? new Point(bestStart + bestLength / 2, y)
        : new Point(region.first() % width, region.first() / width);
  }

  /**
   * Grows each kept area into the dark line and left out pixels next to it, up to {@value #GROW}
   * pixels, so neighbours' outlines meet on the line instead of beside it.
   *
   * @return each label's first pixel in scan order and its area after growing
   */
  private Grown grow() {
    for (int pass = 0; pass < GROW; pass++) {
      // a pixel taken in this pass is marked -2 - label, so it does not grow on in the same pass
      for (int p = 0; p < labels.length; p++) {
        if (labels[p] <= 0 && labels[p] > -2) {
          final int x = p % width;
          final int y = p / width;
          final int[] around = {
            x > 0 ? labels[p - 1] : 0,
            y > 0 ? labels[p - width] : 0,
            x < width - 1 ? labels[p + 1] : 0,
            y < height - 1 ? labels[p + width] : 0
          };
          for (final int label : around) {
            if (label > 0) {
              labels[p] = -2 - label;
              break;
            }
          }
        }
      }
      for (int p = 0; p < labels.length; p++) {
        if (labels[p] <= -2) {
          labels[p] = -2 - labels[p];
        }
      }
    }
    final int labelCount = Arrays.stream(labels).max().orElse(0) + 1;
    final int[] firsts = new int[labelCount];
    final int[] areas = new int[labelCount];
    for (int p = labels.length - 1; p >= 0; p--) {
      if (labels[p] > 0) {
        firsts[labels[p]] = p;
        areas[labels[p]]++;
      }
    }
    return new Grown(firsts, areas);
  }

  /** By label: the first pixel in scan order and the area, of the grown areas. */
  private record Grown(int[] firsts, int[] areas) {}

  /** The outer contour by Moore-neighbour tracing from the area's first pixel, simplified. */
  private Polygon outline(final int label, final Grown grown) {
    final int startX = grown.firsts()[label] % width;
    final int startY = grown.firsts()[label] / width;
    final List<Point> ring = new ArrayList<>();
    ring.add(new Point(startX, startY));
    int x = startX;
    int y = startY;
    // the first pixel in scan order has nothing of its area to the west
    int backtrack = 0;
    int firstStep = -1;
    final int maxSteps = 8 * grown.areas()[label] + 16;
    for (int step = 0; step < maxSteps; step++) {
      final int found = nextStep(x, y, backtrack, label);
      if (found < 0) {
        break; // a single pixel
      }
      if (x == startX && y == startY) {
        if (found == firstStep) {
          break; // round once, about to go the same way again
        }
        firstStep = firstStep < 0 ? found : firstStep;
      }
      final int beforeX = x + DX[(found + 7) % 8];
      final int beforeY = y + DY[(found + 7) % 8];
      x += DX[found];
      y += DY[found];
      backtrack = direction(beforeX - x, beforeY - y);
      if (x != startX || y != startY) {
        ring.add(new Point(x, y));
      }
    }
    final List<Point> simplified = simplify(ring);
    return new Polygon(
        simplified.stream().mapToInt(p -> p.x).toArray(),
        simplified.stream().mapToInt(p -> p.y).toArray(),
        simplified.size());
  }

  /** The first neighbour in the area, clockwise from the one after the backtrack; -1 for none. */
  private int nextStep(final int x, final int y, final int backtrack, final int label) {
    for (int i = 1; i <= 8; i++) {
      final int d = (backtrack + i) % 8;
      if (labelAt(x + DX[d], y + DY[d]) == label) {
        return d;
      }
    }
    return -1;
  }

  private static int direction(final int dx, final int dy) {
    for (int d = 0; d < 8; d++) {
      if (DX[d] == dx && DY[d] == dy) {
        return d;
      }
    }
    throw new IllegalStateException("Not a neighbour: " + dx + "," + dy);
  }

  /** Douglas–Peucker on the closed ring, with a stack of index pairs instead of recursion. */
  private static List<Point> simplify(final List<Point> ring) {
    if (ring.size() < 4) {
      return ring;
    }
    final List<Point> closed = new ArrayList<>(ring);
    closed.add(ring.get(0));
    final boolean[] keep = new boolean[closed.size()];
    keep[0] = true;
    final List<int[]> stack = new ArrayList<>();
    stack.add(new int[] {0, closed.size() - 1});
    while (!stack.isEmpty()) {
      final int[] span = stack.remove(stack.size() - 1);
      double farthest = 0;
      int index = -1;
      for (int i = span[0] + 1; i < span[1]; i++) {
        final double distance = distance(closed.get(i), closed.get(span[0]), closed.get(span[1]));
        if (distance > farthest) {
          farthest = distance;
          index = i;
        }
      }
      if (index >= 0 && farthest > EPSILON) {
        keep[index] = true;
        stack.add(new int[] {span[0], index});
        stack.add(new int[] {index, span[1]});
      }
    }
    final List<Point> kept = new ArrayList<>();
    // the last point closes the ring, it is the first
    for (int i = 0; i < closed.size() - 1; i++) {
      if (keep[i]) {
        kept.add(closed.get(i));
      }
    }
    return kept;
  }

  /** The distance of the point from the segment's line, or from its start if it has no length. */
  private static double distance(final Point p, final Point a, final Point b) {
    final double dx = b.x - (double) a.x;
    final double dy = b.y - (double) a.y;
    final double length = Math.hypot(dx, dy);
    return length == 0
        ? p.distance(a)
        : Math.abs(dy * p.x - dx * p.y + b.x * (double) a.y - b.y * (double) a.x) / length;
  }

  /**
   * The pairs of area labels that touch: next to each other, or across a line or a left out area
   * with the nearest area at most {@value #REACH} pixels away on both sides, seen from at least
   * {@value #MIN_SUPPORT} pixels.
   */
  private List<int[]> touching() {
    final Map<Long, Integer> support = new HashMap<>();
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        final int p = y * width + x;
        // across the pixel to the right and down: from its own area, or between two others
        for (int across = 0; across < 2; across++) {
          final int dx = 1 - across;
          final int dy = across;
          final long a = labels[p] > 0 ? labels[p] : nearest(x, y, -dx, -dy);
          final long b = labels[p] > 0 ? labelAt(x + dx, y + dy) : nearest(x, y, dx, dy);
          if (a > 0 && b > 0 && a != b) {
            support.merge((Math.min(a, b) << 32) | Math.max(a, b), 1, Integer::sum);
          }
        }
      }
    }
    return support.entrySet().stream()
        .filter(e -> e.getValue() >= MIN_SUPPORT)
        .map(e -> new int[] {(int) (e.getKey() >> 32), (int) (e.getKey() & 0xFFFFFFFFL)})
        .toList();
  }

  /** The label of the nearest kept area in the direction, 0 if none is that close. */
  private int nearest(final int x, final int y, final int dx, final int dy) {
    for (int i = 1; i <= REACH; i++) {
      final int label = labelAt(x + dx * i, y + dy * i);
      if (label > 0) {
        return label;
      }
    }
    return 0;
  }

  /** The label of the pixel, -1 outside the picture. */
  private int labelAt(final int x, final int y) {
    return x < 0 || y < 0 || x >= width || y >= height ? -1 : labels[y * width + x];
  }

  /** What the Draw tool's brush paints: land or sea. */
  enum Surface {
    LAND,
    SEA
  }

  // rows of the picture read at once to find its land
  private static final int LAND_BAND = 256;
  // the pixels around a line pixel that say whether it lies in land or sea
  private static final int LAND_REACH = 3;
  // a coast line at most so wide, whatever width the picture's lines have
  private static final int MOST_COAST = 4;
  // a coast line there was at most so wide, eg a loaded picture's, so none of it is left inside
  // land painted beyond it
  static final int OLD_COAST = 6;

  /**
   * The picture's land and sea, a bit per pixel, land set: water where the color says so ({@link
   * #isWater(int)}), a line pixel land when a pixel near it that is no line is land, so a coast
   * line belongs to its land, however wide; read in bands of rows, as the picture may be huge.
   */
  static BufferedImage landOf(final BufferedImage picture) {
    final int w = picture.getWidth();
    final int h = picture.getHeight();
    final BufferedImage land = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_BINARY);
    final WritableRaster raster = land.getRaster();
    for (int top = 0; top < h; top += LAND_BAND) {
      // the band with the rows around it a line pixel looks at
      final int from = Math.max(0, top - LAND_REACH);
      final int to = Math.min(h, top + LAND_BAND + LAND_REACH);
      final int[] pixels = picture.getRGB(0, from, w, to - from, null, 0, w);
      for (int y = top; y < Math.min(h, top + LAND_BAND); y++) {
        for (int x = 0; x < w; x++) {
          final int rgb = pixels[(y - from) * w + x];
          final boolean isLand =
              isBorder(rgb)
                  ? landNear(pixels, w, to - from, x, y - from)
                  : !isWater(rgb & 0xFFFFFF);
          raster.setSample(x, y, 0, isLand ? 1 : 0);
        }
      }
    }
    return land;
  }

  /** Whether a pixel near this line pixel is land, or none near it is anything but line. */
  private static boolean landNear(
      final int[] pixels, final int w, final int h, final int x, final int y) {
    boolean sea = false;
    for (int py = Math.max(0, y - LAND_REACH); py <= Math.min(h - 1, y + LAND_REACH); py++) {
      for (int px = Math.max(0, x - LAND_REACH); px <= Math.min(w - 1, x + LAND_REACH); px++) {
        final int rgb = pixels[py * w + px];
        if (!isBorder(rgb)) {
          if (!isWater(rgb & 0xFFFFFF)) {
            return true;
          }
          sea = true;
        }
      }
    }
    return !sea;
  }

  /** A copy of the land with the brush's area made land or sea. */
  static BufferedImage withPainted(
      final BufferedImage land, final Shape brush, final Surface surface) {
    final BufferedImage painted =
        new BufferedImage(land.getColorModel(), land.copyData(null), false, null);
    final Graphics2D g = painted.createGraphics();
    g.setColor(surface == Surface.LAND ? Color.WHITE : Color.BLACK);
    g.fill(brush);
    g.dispose();
    return painted;
  }

  /**
   * The land after a fill, the box of every pixel it changed, and the runs of rows it filled, one
   * pixel high each.
   */
  record FilledLand(BufferedImage after, Rectangle bounds, List<Rectangle> runs) {}

  /**
   * A copy of the land with the area at the seed made the surface: the pixels of the seed's
   * surface reached from it without crossing a line of the picture ({@link #isBorderAt}) or a gap
   * in one ({@link #inGapOf}), then the line pixels near them as {@link #landOf} would find them
   * now, so a line between two seas becomes the coast of land filled beside it and an island's
   * coast ring goes with the island. Besides the copy, it holds a bit per pixel of the rows it
   * reaches; the picture is read in bands. Empty when the seed lies on a line, off the picture or
   * on the surface already.
   */
  static Optional<FilledLand> filledLand(
      final BufferedImage land, final BufferedImage picture, final Point seed, final Surface to) {
    final int w = land.getWidth();
    final int h = land.getHeight();
    final int target = to == Surface.LAND ? 1 : 0;
    if (isBorderAt(picture, seed)
        || isNarrowAt(picture, seed)
        || land.getRaster().getSample(seed.x, seed.y, 0) == target) {
      return Optional.empty();
    }
    final BufferedImage after =
        new BufferedImage(land.getColorModel(), land.copyData(null), false, null);
    final WritableRaster raster = after.getRaster();
    // a pixel filled is of the target surface: the land after is the visited set too
    final long[][] lineRows = new long[h][];
    final IntPredicate open =
        p ->
            raster.getSample(p % w, p / w, 0) != target
                && !isLineIn(lineRows, picture, p % w, p / w)
                && !inGapOf(lineRows, picture, p % w, p / w);
    final List<Rectangle> runs = new ArrayList<>();
    final ArrayDeque<Integer> seeds = new ArrayDeque<>();
    seeds.push(seed.y * w + seed.x);
    while (!seeds.isEmpty()) {
      final int p = seeds.pop();
      if (!open.test(p)) {
        continue;
      }
      final int y = p / w;
      int left = p % w;
      int right = left;
      while (left > 0 && open.test(y * w + left - 1)) {
        left--;
      }
      while (right < w - 1 && open.test(y * w + right + 1)) {
        right++;
      }
      for (int x = left; x <= right; x++) {
        raster.setSample(x, y, 0, target);
      }
      runs.add(new Rectangle(left, y, right - left + 1, 1));
      // a seed per run of open pixels in the rows above and below
      for (final int row : new int[] {y - 1, y + 1}) {
        if (row < 0 || row >= h) {
          continue;
        }
        boolean inRun = false;
        for (int x = left; x <= right; x++) {
          final boolean isOpen = open.test(row * w + x);
          if (isOpen && !inRun) {
            seeds.push(row * w + x);
          }
          inRun = isOpen;
        }
      }
    }
    if (runs.isEmpty()) {
      return Optional.empty();
    }
    final Rectangle bounds = new Rectangle(runs.getFirst());
    runs.forEach(bounds::add);
    // a gap's pixels beside the area filled too, but no further, eg a notch in the coast's stairs
    runs.addAll(gapsBeside(land, after, picture, lineRows, bounds, target));
    runs.forEach(bounds::add);
    final List<Point> turned = linesTurned(land, after, picture, bounds, target);
    // set after all are decided, as landOf decides by the pixels that are no line alone
    for (final Point p : turned) {
      raster.setSample(p.x, p.y, 0, target);
      bounds.add(new Rectangle(p.x, p.y, 1, 1));
    }
    return Optional.of(new FilledLand(after, bounds, joined(runs)));
  }

  /**
   * Whether the pixel lies in a gap of a line or a channel too narrow for the bucket ({@link
   * #inGapOf}), which then fills nothing there.
   */
  static boolean isNarrowAt(final BufferedImage picture, final Point at) {
    return !isBorderAt(picture, at)
        && inGapOf(new long[picture.getHeight()][], picture, at.x, at.y);
  }

  /**
   * The runs with those of the same columns in rows one below another joined into one rectangle,
   * as an Area of a rectangle per row grows slow on big fills.
   */
  private static List<Rectangle> joined(final List<Rectangle> runs) {
    final List<Rectangle> sorted =
        runs.stream()
            .sorted(
                Comparator.comparingInt((Rectangle r) -> r.x)
                    .thenComparingInt(r -> r.width)
                    .thenComparingInt(r -> r.y))
            .toList();
    final List<Rectangle> joined = new ArrayList<>();
    for (final Rectangle run : sorted) {
      final Rectangle last = joined.isEmpty() ? null : joined.getLast();
      if (last != null
          && last.x == run.x
          && last.width == run.width
          && last.y + last.height >= run.y) {
        last.height = Math.max(last.height, run.y + run.height - last.y);
      } else {
        joined.add(new Rectangle(run));
      }
    }
    return List.copyOf(joined);
  }

  /**
   * The pixels in a gap ({@link #inGapOf}) of the seed's surface beside the pixels filled in the
   * box, set to the target surface, each as a run of one pixel.
   */
  private static List<Rectangle> gapsBeside(
      final BufferedImage before,
      final BufferedImage after,
      final BufferedImage picture,
      final long[][] lineRows,
      final Rectangle bounds,
      final int target) {
    final Rectangle box = new Rectangle(bounds);
    box.grow(1, 1);
    box.setBounds(box.intersection(new Rectangle(after.getWidth(), after.getHeight())));
    final WritableRaster raster = after.getRaster();
    final List<Rectangle> gaps = new ArrayList<>();
    for (int y = box.y; y < box.y + box.height; y++) {
      for (int x = box.x; x < box.x + box.width; x++) {
        if (raster.getSample(x, y, 0) != target
            && !isLineIn(lineRows, picture, x, y)
            && besideFilled(before, after, x, y)
            && inGapOf(lineRows, picture, x, y)) {
          gaps.add(new Rectangle(x, y, 1, 1));
        }
      }
    }
    gaps.forEach(gap -> raster.setSample(gap.x, gap.y, 0, target));
    return gaps;
  }

  /** Whether a pixel across or down from this one was filled: its land changed. */
  private static boolean besideFilled(
      final BufferedImage before, final BufferedImage after, final int x, final int y) {
    for (int d = 0; d < 4; d++) {
      final int nx = x + SIDE_DX[d];
      final int ny = y + SIDE_DY[d];
      if (nx >= 0
          && ny >= 0
          && nx < after.getWidth()
          && ny < after.getHeight()
          && isLand(after, nx, ny) != isLand(before, nx, ny)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The line pixels within {@link #LAND_REACH} of the box that turn to the target surface, each
   * seeing the pixels around it as {@link #landOf} does; the picture read in bands of rows.
   */
  private static List<Point> linesTurned(
      final BufferedImage before,
      final BufferedImage after,
      final BufferedImage picture,
      final Rectangle bounds,
      final int target) {
    final Rectangle sheet = new Rectangle(picture.getWidth(), picture.getHeight());
    final Rectangle checked = new Rectangle(bounds);
    checked.grow(LAND_REACH, LAND_REACH);
    checked.setBounds(checked.intersection(sheet));
    final List<Point> turned = new ArrayList<>();
    for (int top = checked.y; top < checked.y + checked.height; top += LAND_BAND) {
      final int end = Math.min(checked.y + checked.height, top + LAND_BAND);
      // a line pixel at the band's edge sees as far beyond it as landOf
      final Rectangle read = new Rectangle(checked.x, top, checked.width, end - top);
      read.grow(LAND_REACH, LAND_REACH);
      read.setBounds(read.intersection(sheet));
      final int[] pixels =
          picture.getRGB(read.x, read.y, read.width, read.height, null, 0, read.width);
      for (int y = top; y < end; y++) {
        for (int x = checked.x; x < checked.x + checked.width; x++) {
          final int i = (y - read.y) * read.width + x - read.x;
          if (isBorder(pixels[i]) && after.getRaster().getSample(x, y, 0) != target) {
            lineNowOf(before, after, pixels, read, x, y, target).ifPresent(turned::add);
          }
        }
      }
    }
    return turned;
  }

  /**
   * Whether the pixel lies in a gap of a line: line pixels left and right of it, or above and
   * below, at most {@link #GAP} + 1 px off, so a fill does not run through a line left open by a
   * pixel or two; not across, as a pixel in a step of a line's stairs has line on both of those.
   */
  private static boolean inGapOf(
      final long[][] rows, final BufferedImage picture, final int x, final int y) {
    return lineNear(rows, picture, x, y, 1, 0) && lineNear(rows, picture, x, y, -1, 0)
        || lineNear(rows, picture, x, y, 0, 1) && lineNear(rows, picture, x, y, 0, -1);
  }

  private static boolean lineNear(
      final long[][] rows,
      final BufferedImage picture,
      final int x,
      final int y,
      final int dx,
      final int dy) {
    for (int step = 1; step <= GAP + 1; step++) {
      final int nx = x + dx * step;
      final int ny = y + dy * step;
      if (nx < 0 || ny < 0 || nx >= picture.getWidth() || ny >= picture.getHeight()) {
        return false;
      }
      if (isLineIn(rows, picture, nx, ny)) {
        return true;
      }
    }
    return false;
  }

  /**
   * {@link #isBorderAt} of a pixel in the picture, its row read at once the first time and kept
   * as bits, as reading pixel by pixel took most of a fill's time.
   */
  private static boolean isLineIn(
      final long[][] rows, final BufferedImage picture, final int x, final int y) {
    if (rows[y] == null) {
      final int w = picture.getWidth();
      final int[] rgb = picture.getRGB(0, y, w, 1, null, 0, w);
      final long[] row = new long[(w + 63) / 64];
      for (int i = 0; i < w; i++) {
        final boolean maybeThin = luminance(rgb[i]) <= 255 - LINE_CONTRAST && isGrey(rgb[i]);
        if (isBorder(rgb[i]) || maybeThin && isThinLineAt(picture, i, y)) {
          row[i >> 6] |= 1L << i;
        }
      }
      rows[y] = row;
    }
    return (rows[y][x >> 6] & 1L << x) != 0;
  }

  /**
   * The line pixel, if it becomes the target surface: a pixel near it was filled, and {@link
   * #landNear} says so of the land after.
   */
  private static Optional<Point> lineNowOf(
      final BufferedImage before,
      final BufferedImage after,
      final int[] pixels,
      final Rectangle lines,
      final int x,
      final int y,
      final int target) {
    boolean filledNear = false;
    boolean landNear = false;
    boolean seaNear = false;
    for (int py = Math.max(lines.y, y - LAND_REACH);
        py <= Math.min(lines.y + lines.height - 1, y + LAND_REACH);
        py++) {
      for (int px = Math.max(lines.x, x - LAND_REACH);
          px <= Math.min(lines.x + lines.width - 1, x + LAND_REACH);
          px++) {
        if (!isBorder(pixels[(py - lines.y) * lines.width + px - lines.x])) {
          final boolean isLand = isLand(after, px, py);
          filledNear |= isLand != isLand(before, px, py);
          landNear |= isLand;
          seaNear |= !isLand;
        }
      }
    }
    final boolean land = landNear || !seaNear;
    return filledNear && (land ? 1 : 0) == target ? Optional.of(new Point(x, y)) : Optional.empty();
  }

  /**
   * Colors the part of the picture, which starts at the point given, where land and sea changed
   * within the box: a pixel that became land or sea gets its color, land beside sea the coast
   * line, a coast pixel no longer one its color again, also a line pixel of a wider coast there
   * was; every other pixel stays, eg a border line
   * drawn inside the land.
   *
   * @return whether a pixel changed
   */
  static boolean paintSurface(
      final BufferedImage part,
      final Point at,
      final BufferedImage before,
      final BufferedImage after,
      final Rectangle within,
      final LineStyle coast) {
    final int reach = Math.clamp(coast.width(), 1, MOST_COAST);
    final Rectangle box = new Rectangle(within);
    box.grow(OLD_COAST + 1, OLD_COAST + 1);
    final Rectangle painted =
        box.intersection(new Rectangle(at.x, at.y, part.getWidth(), part.getHeight()))
            .intersection(new Rectangle(after.getWidth(), after.getHeight()));
    final int line = coast.color().getRGB();
    final int landColor = MapCanvas.LAND.getRGB();
    final int seaColor = MapCanvas.SEA.getRGB();
    // decided on the part as it was, then set: a pixel colored would change its neighbours' lines
    final int[] colors = new int[Math.max(0, painted.width) * Math.max(0, painted.height)];
    for (int y = painted.y; y < painted.y + painted.height; y++) {
      for (int x = painted.x; x < painted.x + painted.width; x++) {
        final boolean isLand = isLand(after, x, y);
        final boolean turned = isLand != isLand(before, x, y);
        final boolean wasCoast =
            isCoast(before, x, y, reach)
                || (isOldCoast(part, at, before, x, y) && !isCoast(after, x, y, OLD_COAST));
        final boolean isCoast = isCoast(after, x, y, reach);
        final int color;
        if (isCoast && (turned || !wasCoast)) {
          color = line;
        } else if (!isCoast && (turned || wasCoast)) {
          color = isLand ? landColor : seaColor;
        } else {
          continue;
        }
        colors[(y - painted.y) * painted.width + x - painted.x] = color;
      }
    }
    boolean changed = false;
    for (int p = 0; p < colors.length; p++) {
      final int x = painted.x + p % painted.width - at.x;
      final int y = painted.y + p / painted.width - at.y;
      if (colors[p] != 0 && part.getRGB(x, y) != colors[p]) {
        part.setRGB(x, y, colors[p]);
        changed = true;
      }
    }
    return changed;
  }

  /**
   * Whether the pixel is part of a coast line there was: line pixels from it across or down to the
   * old sea, at most {@value #OLD_COAST}, and land that is no line as near on the other side; not
   * a border's end where it meets the coast, nor a line running along the coast inland.
   */
  private static boolean isOldCoast(
      final BufferedImage part,
      final Point at,
      final BufferedImage before,
      final int x,
      final int y) {
    if (!isLand(before, x, y) || !isLineAt(part, at, x, y)) {
      return false;
    }
    for (final int[] d : new int[][] {{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
      if (lineToSea(part, at, before, x, y, d[0], d[1])
          && landBeyondLine(part, at, x, y, -d[0], -d[1])) {
        return true;
      }
    }
    return false;
  }

  /** Whether only line pixels lie between the pixel and the old sea that way, near enough. */
  private static boolean lineToSea(
      final BufferedImage part,
      final Point at,
      final BufferedImage before,
      final int x,
      final int y,
      final int dx,
      final int dy) {
    for (int k = 1; k <= OLD_COAST; k++) {
      if (isSea(before, x + k * dx, y + k * dy)) {
        return true;
      }
      if (!isLineAt(part, at, x + k * dx, y + k * dy)) {
        return false;
      }
    }
    return false;
  }

  /** Whether land that is no line lies that way within {@value #OLD_COAST} pixels. */
  private static boolean landBeyondLine(
      final BufferedImage part, final Point at, final int x, final int y, final int dx,
      final int dy) {
    for (int k = 1; k <= OLD_COAST; k++) {
      final int px = x + k * dx - at.x;
      final int py = y + k * dy - at.y;
      if (px < 0 || py < 0 || px >= part.getWidth() || py >= part.getHeight()) {
        return false;
      }
      if (!isBorder(part.getRGB(px, py))) {
        return true;
      }
    }
    return false;
  }

  /** A line pixel of the part, which starts at the point given; none outside it. */
  private static boolean isLineAt(
      final BufferedImage part, final Point at, final int x, final int y) {
    final int px = x - at.x;
    final int py = y - at.y;
    return px >= 0
        && py >= 0
        && px < part.getWidth()
        && py < part.getHeight()
        && isBorder(part.getRGB(px, py));
  }

  private static boolean isLand(final BufferedImage land, final int x, final int y) {
    return land.getRaster().getSample(x, y, 0) != 0;
  }

  /** Land with sea at most so many pixels away across or down; the map's edge is no sea. */
  private static boolean isCoast(
      final BufferedImage land, final int x, final int y, final int reach) {
    if (!isLand(land, x, y)) {
      return false;
    }
    for (int d = 1; d <= reach; d++) {
      if (isSea(land, x - d, y)
          || isSea(land, x + d, y)
          || isSea(land, x, y - d)
          || isSea(land, x, y + d)) {
        return true;
      }
    }
    return false;
  }

  private static boolean isSea(final BufferedImage land, final int x, final int y) {
    return x >= 0
        && y >= 0
        && x < land.getWidth()
        && y < land.getHeight()
        && !isLand(land, x, y);
  }
}
