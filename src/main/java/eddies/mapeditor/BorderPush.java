package eddies.mapeditor;

import eddies.mapeditor.MapFiles.NameHint;
import eddies.mapeditor.MapPicture.Surface;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.DataBufferUShort;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.function.IntPredicate;

/**
 * Borders pushed by a drag, Move borders: each move of the mouse pushes what lies within the
 * reach along with it, the middle most and the circle's edge not at all, so borders bend and never
 * fold ({@link Step}). The areas of one side ({@link Ground}: in Draw those of the step's side,
 * {@link DrawAreas}; in Territories the map's territories that are land, or its sea zones) are
 * pushed, and where picture lines parted two of them, the lines follow in the picture's style; the
 * name points are pushed by the same. Coast, land, the other side and
 * lines that part nothing stay.
 *
 * @param box the part of the map that may change
 * @param changed the box's pixels whose area changed
 * @param before per pixel of the box the number of the side's area there before, 0 for none
 * @param after the same after the push
 * @param drawn the box's part of the picture with the lines moved; empty when none moved
 * @param hints the name points pushed
 */
record BorderPush(
    Rectangle box,
    boolean[] changed,
    int[] before,
    int[] after,
    Optional<BufferedImage> drawn,
    List<NameHint> hints) {
  // a push moves at most so much of the reach: from 0.65 of it on the map would fold
  private static final double MOST = 0.25;
  // the drag goes on by a push each time the mouse is so much of the reach from the last
  private static final double LEAST = 0.1;
  // turns to find where a pixel came from: each brings it at least 2.6 times nearer
  private static final int TURNS = 6;
  // a coast line, or a frame along the sheet's edge, is looked for so far from it
  private static final int COAST = MapPicture.OLD_COAST;
  // a piece the coast cuts off goes to the area beside it under so many times the least size Done
  // keeps, as the lines take some of it; a bigger one is a territory cut in two, which is refused
  private static final int SMALL = 2;
  // and only where so many times its size is left of the area
  private static final int MUCH = 4;
  // rasters of the box while it is worked out, in bytes a pixel of it
  static final int BYTES_PER_PIXEL = 80;
  // the most pixels of a part of the map looked at whole, to see whether an area is cut or two
  // still lie side by side
  static final long WIDE = 4_000_000;

  /** The areas a push moves, of any part of the map: one side's, each with its number. */
  @FunctionalInterface
  interface Ground {
    Part in(Rectangle box);

    /** Draw's: the areas of the step's side as Done would find them. */
    static Ground of(final DrawAreas areas, final BufferedImage land, final Surface surface) {
      return box -> {
        final boolean[] side = sideOf(land, box, surface);
        final int[] named = numbersIn(areas.layer(), box, land.getWidth());
        final int[] numbers = named.clone();
        for (int p = 0; p < numbers.length; p++) {
          if (numbers[p] != 0
              && (!side[p] || areas.areas().get(numbers[p] - 1).shown().surface() != surface)) {
            numbers[p] = 0;
          }
        }
        return new Part(side, numbers, named);
      };
    }
  }

  /**
   * A part of the ground, its pixels row by row.
   *
   * @param side the pixels of the side pushed
   * @param numbers the number of the side's area at each, 0 for none
   * @param named the same where a name point may lie: on the coast's line too, where an area of
   *     the side reaches
   */
  record Part(boolean[] side, int[] numbers, int[] named) {}

  /** A push at the point by so much. */
  record Step(double x, double y, double dx, double dy) {}

  /** The drag's pushes: the whole ones, and the rest up to where the mouse is now. */
  record Steps(List<Step> whole, List<Step> rest) {
    static Steps of(final List<Point> path, final double reach) {
      final List<Step> whole = new ArrayList<>();
      final List<Step> rest = new ArrayList<>();
      Point last = path.getFirst();
      for (final Point at : path) {
        if (last.distance(at) >= LEAST * reach) {
          split(last, at, reach, whole);
          last = at;
        }
      }
      split(last, path.getLast(), reach, rest);
      return new Steps(whole, rest);
    }

    private static void split(
        final Point from, final Point to, final double reach, final List<Step> into) {
      final int parts = (int) Math.ceil(from.distance(to) / (MOST * reach));
      for (int i = 0; i < parts; i++) {
        final double dx = (to.x - from.x) / (double) parts;
        final double dy = (to.y - from.y) / (double) parts;
        into.add(new Step(from.x + i * dx, from.y + i * dy, dx, dy));
      }
    }

    List<Step> all() {
      final List<Step> all = new ArrayList<>(whole);
      all.addAll(rest);
      return all;
    }
  }

  // how much of the push a point gets: all in the middle, none at the reach
  private static double part(final double dx, final double dy, final double reach) {
    final double r = (dx * dx + dy * dy) / (reach * reach);
    return r >= 1 ? 0 : (1 - r) * (1 - r);
  }

  private static void forward(
      final List<Step> steps, final double reach, final double[] xs, final double[] ys,
      final int count) {
    for (final Step step : steps) {
      for (int i = 0; i < count; i++) {
        final double dx = xs[i] - step.x();
        final double dy = ys[i] - step.y();
        if (Math.abs(dx) < reach && Math.abs(dy) < reach) {
          final double part = part(dx, dy, reach);
          xs[i] += part * step.dx();
          ys[i] += part * step.dy();
        }
      }
    }
  }

  /** Where the point was before the pushes; each push is turned back, the last first. */
  private static void back(final Step[] steps, final double reach, final double[] at) {
    for (int i = steps.length - 1; i >= 0; i--) {
      final Step step = steps[i];
      final double x = at[0];
      final double y = at[1];
      // a push keeps its circle, so what is outside it was there before
      if (Math.abs(x - step.x()) >= reach
          || Math.abs(y - step.y()) >= reach
          || part(x - step.x(), y - step.y(), reach) == 0) {
        continue;
      }
      double fromX = x;
      double fromY = y;
      for (int turn = 0; turn < TURNS; turn++) {
        final double part = part(fromX - step.x(), fromY - step.y(), reach);
        fromX = x - part * step.dx();
        fromY = y - part * step.dy();
      }
      at[0] = fromX;
      at[1] = fromY;
    }
  }

  private static Rectangle boxOf(
      final List<Step> steps, final double reach, final int margin, final Rectangle sheet) {
    final Rectangle2D box = new Rectangle2D.Double(steps.getFirst().x(), steps.getFirst().y(), 0, 0);
    for (final Step step : steps) {
      box.add(step.x(), step.y());
      box.add(step.x() + step.dx(), step.y() + step.dy());
    }
    final Rectangle around = box.getBounds();
    around.grow((int) Math.ceil(reach) + margin, (int) Math.ceil(reach) + margin);
    return around.intersection(sheet);
  }

  /** The part of the map a drag may change, eg to ask for its memory. */
  static Rectangle boxOf(
      final List<Point> path,
      final double reach,
      final MapPicture.LineStyle style,
      final Rectangle sheet) {
    return boxOf(Steps.of(path, reach).all(), reach, margin(style), sheet);
  }

  private static int margin(final MapPicture.LineStyle style) {
    return 3 * style.width() + 12;
  }

  /** A push worked out, or why there is none. */
  record Result(Optional<BorderPush> push, String whyNot) {
    private static Result not(final String why) {
      return new Result(Optional.empty(), "! Not moved: " + why);
    }
  }

  /**
   * The borders of the side pushed along the path, in Draw.
   *
   * @param areas the areas of these files ({@link DrawAreas#isOf})
   * @param path the drag's points in the map's pixels, at least two
   * @param reach how far around the mouse borders move along
   */
  static Result of(
      final DrawAreas areas,
      final MapFiles files,
      final Surface surface,
      final List<Point> path,
      final double reach,
      final MapPicture.LineStyle style) {
    return of(
        Ground.of(areas, files.land().orElseThrow(), surface),
        surface,
        files.picture().orElseThrow(),
        files.nameHints(),
        path,
        reach,
        style);
  }

  /**
   * The borders of the ground's side pushed along the path, in the picture.
   *
   * @param surface the ground's side
   * @param nameHints the name points, of which the side's are pushed along
   */
  static Result of(
      final Ground ground,
      final Surface surface,
      final BufferedImage picture,
      final List<NameHint> nameHints,
      final List<Point> path,
      final double reach,
      final MapPicture.LineStyle style) {
    final Rectangle sheet = new Rectangle(picture.getWidth(), picture.getHeight());
    final List<Step> steps = Steps.of(path, reach).all();
    if (steps.isEmpty()) {
      return Result.not("drag a border or a corner farther.");
    }
    final Rectangle box = boxOf(steps, reach, margin(style), sheet);
    if (box.isEmpty()) {
      return Result.not("drag on the map.");
    }
    final Box in = new Box(box, sheet);
    final Part part = ground.in(box);
    final boolean[] side = part.side();
    final int[] before = part.numbers();
    final int[] named = part.named();
    final int[] from = sources(in, side, before, steps, reach);
    final int[] after = new int[before.length];
    final boolean[] changed = new boolean[before.length];
    boolean any = pushed(before, from, after, changed);
    if (!any) {
      return Result.not("no border of this step lies within the circle.");
    }
    joinLoosePieces(in, before, after, from, SMALL * MapPicture.minArea(picture));
    any = pushed(before, from, after, changed);
    if (!any) {
      return Result.not("the coast holds the border there.");
    }
    final BufferedImage pictured = partOf(picture, box);
    final BufferedImage moved =
        Lines.of(in, side, before, after, changed, pictured, style)
            .movedIn(partOf(picture, box));
    final List<NameHint> hints =
        nameHints.stream()
            .map(h -> h.surface() == surface ? pushedHint(h, in, named, after, steps, reach) : h)
            .toList();
    return new Result(
        Optional.of(
            new BorderPush(
                box,
                changed,
                before,
                after,
                samePixels(pictured, moved) ? Optional.empty() : Optional.of(moved),
                hints)),
        "");
  }

  private static BufferedImage partOf(final BufferedImage picture, final Rectangle box) {
    return MapPicture.copyOf(picture.getSubimage(box.x, box.y, box.width, box.height));
  }

  private static boolean samePixels(final BufferedImage one, final BufferedImage other) {
    return Arrays.equals(pixels(one), pixels(other));
  }

  // of a part made here, ARGB
  private static int[] pixels(final BufferedImage part) {
    return ((DataBufferInt) part.getRaster().getDataBuffer()).getData();
  }

  /** A box of the sheet: its pixels by row, and those beside each. */
  private record Box(Rectangle at, Rectangle sheet) {
    int size() {
      return at.width * at.height;
    }

    /** The pixel beside in the direction, 0 to 3; -1 outside the box. */
    int beside(final int p, final int direction) {
      final int x = p % at.width;
      return switch (direction) {
        case 0 -> x > 0 ? p - 1 : -1;
        case 1 -> x < at.width - 1 ? p + 1 : -1;
        case 2 -> p - at.width;
        default -> p + at.width < size() ? p + at.width : -1;
      };
    }

    /** Whether the map goes on beyond the box at the pixel. */
    boolean goesOn(final int p) {
      final int x = p % at.width;
      final int y = p / at.width;
      return x == 0 && at.x > 0
          || y == 0 && at.y > 0
          || x == at.width - 1 && at.x + at.width < sheet.width
          || y == at.height - 1 && at.y + at.height < sheet.height;
    }

    boolean contains(final int x, final int y) {
      return x >= 0 && y >= 0 && x < at.width && y < at.height;
    }
  }

  private static boolean[] sideOf(
      final BufferedImage land, final Rectangle box, final Surface surface) {
    final int[] row = new int[box.width];
    final boolean[] side = new boolean[box.width * box.height];
    for (int y = 0; y < box.height; y++) {
      land.getRaster().getSamples(box.x, box.y + y, box.width, 1, 0, row);
      for (int x = 0; x < box.width; x++) {
        side[y * box.width + x] = row[x] != 0 == (surface == Surface.LAND);
      }
    }
    return side;
  }

  private static int[] numbersIn(
      final TerritoryLayer layer, final Rectangle box, final int sheetWidth) {
    final int[] numbers = new int[box.width * box.height];
    layer
        .pixels()
        .map(p -> ((DataBufferUShort) p.getRaster().getDataBuffer()).getData())
        .ifPresent(
            data -> {
              for (int p = 0; p < numbers.length; p++) {
                final int y = box.y + p / box.width;
                numbers[p] = data[y * sheetWidth + box.x + p % box.width] & 0xFFFF;
              }
            });
    return numbers;
  }

  /**
   * Per pixel the pixel whose area it has after the pushes. Beyond the coast and the sheet's edge
   * the nearest area goes on, so borders slide along them; of the piece of land or sea the pixel is
   * in, so an island takes nothing of another.
   */
  private static int[] sources(
      final Box in,
      final boolean[] side,
      final int[] areaAt,
      final List<Step> steps,
      final double reach) {
    final int[] from = new int[in.size()];
    Arrays.setAll(from, p -> p);
    final Pieces lands = Pieces.of(in, side, new int[in.size()]);
    final Map<Integer, Integer> one = new HashMap<>();
    final Set<Integer> several = new HashSet<>();
    for (int p = 0; p < areaAt.length; p++) {
      if (areaAt[p] != 0) {
        final Integer first = one.putIfAbsent(lands.of()[p], areaAt[p]);
        if (first != null && first != areaAt[p]) {
          several.add(lands.of()[p]);
        }
      }
    }
    final Step[] pushes = steps.toArray(Step[]::new);
    final double[] at = new double[2];
    for (final int piece : several) {
      final int[] nearest = new int[in.size()];
      Arrays.fill(nearest, -1);
      for (int p = 0; p < nearest.length; p++) {
        if (areaAt[p] != 0 && lands.of()[p] == piece) {
          nearest[p] = p;
        }
      }
      spread(in, nearest, p -> true);
      for (int p = 0; p < from.length; p++) {
        if (areaAt[p] == 0 || lands.of()[p] != piece) {
          continue;
        }
        at[0] = in.at().x + p % in.at().width;
        at[1] = in.at().y + p / in.at().width;
        back(pushes, reach, at);
        final int x =
            Math.clamp(Math.round(at[0]) - in.at().x, 0, in.at().width - 1);
        final int y =
            Math.clamp(Math.round(at[1]) - in.at().y, 0, in.at().height - 1);
        from[p] = nearest[y * in.at().width + x];
      }
    }
    return from;
  }

  /** Each pixel without a value, -1, that counts takes that of the nearest with one. */
  private static void spread(
      final Box in, final int[] values, final IntPredicate counts) {
    final int[] queue = new int[values.length];
    int end = 0;
    for (int p = 0; p < values.length; p++) {
      if (values[p] >= 0) {
        queue[end++] = p;
      }
    }
    for (int next = 0; next < end; next++) {
      for (int d = 0; d < 4; d++) {
        final int q = in.beside(queue[next], d);
        if (q >= 0 && values[q] < 0 && counts.test(q)) {
          values[q] = values[queue[next]];
          queue[end++] = q;
        }
      }
    }
  }

  private static boolean pushed(
      final int[] before, final int[] from, final int[] after, final boolean[] changed) {
    boolean any = false;
    for (int p = 0; p < before.length; p++) {
      after[p] = before[from[p]];
      changed[p] = after[p] != before[p];
      any |= changed[p];
    }
    return any;
  }

  /** The pieces of one value in the box: per pixel its piece, -1 for none; their sizes. */
  private record Pieces(int[] of, List<Integer> sizes, List<Integer> values, BitSet goOn) {

    static Pieces of(final Box in, final boolean[] counts, final int[] values) {
      final int[] of = new int[values.length];
      Arrays.fill(of, -1);
      final int[] queue = new int[values.length];
      final List<Integer> sizes = new ArrayList<>();
      final List<Integer> valued = new ArrayList<>();
      final BitSet goOn = new BitSet();
      for (int start = 0; start < values.length; start++) {
        if (!counts[start] || of[start] >= 0) {
          continue;
        }
        final int piece = sizes.size();
        int end = 0;
        queue[end++] = start;
        of[start] = piece;
        for (int next = 0; next < end; next++) {
          final int p = queue[next];
          if (in.goesOn(p)) {
            goOn.set(piece);
          }
          for (int d = 0; d < 4; d++) {
            final int q = in.beside(p, d);
            if (q >= 0 && counts[q] && of[q] < 0 && values[q] == values[start]) {
              of[q] = piece;
              queue[end++] = q;
            }
          }
        }
        sizes.add(end);
        valued.add(values[start]);
      }
      return new Pieces(of, sizes, valued, goOn);
    }

    /** The pieces each value's main part is: those going on beyond the box, else the biggest. */
    BitSet main() {
      final BitSet main = (BitSet) goOn.clone();
      final Set<Integer> goingOn = new HashSet<>();
      goOn.stream().forEach(piece -> goingOn.add(values.get(piece)));
      final Map<Integer, Integer> biggest = new HashMap<>();
      for (int piece = 0; piece < sizes.size(); piece++) {
        if (!goingOn.contains(values.get(piece))) {
          biggest.merge(
              values.get(piece), piece, (one, other) -> sizes.get(one) < sizes.get(other) ? other : one);
        }
      }
      biggest.values().forEach(main::set);
      return main;
    }
  }

  /**
   * A small piece the coast cut off its area goes to the area beside it, so no bit of it is left
   * along the coast; only of an area in more pieces than before.
   *
   */
  private static void joinLoosePieces(
      final Box in,
      final int[] before,
      final int[] after,
      final int[] from,
      final int small) {
    final boolean[] areas = new boolean[after.length];
    for (int p = 0; p < after.length; p++) {
      areas[p] = after[p] != 0;
    }
    final Map<Integer, Integer> piecesBefore = new HashMap<>();
    Pieces.of(in, areas, before).values().forEach(v -> piecesBefore.merge(v, 1, Integer::sum));
    final Pieces pieces = Pieces.of(in, areas, after);
    final Map<Integer, Integer> piecesNow = new HashMap<>();
    pieces.values().forEach(v -> piecesNow.merge(v, 1, Integer::sum));
    final BitSet main = pieces.main();
    final Map<Integer, Integer> mainSize = new HashMap<>();
    main.stream()
        .forEach(
            piece ->
                mainSize.merge(
                    pieces.values().get(piece),
                    pieces.goOn().get(piece) ? MUCH * small : pieces.sizes().get(piece),
                    Integer::sum));
    final BitSet loose = new BitSet();
    for (int piece = 0; piece < pieces.sizes().size(); piece++) {
      final int area = pieces.values().get(piece);
      final int size = pieces.sizes().get(piece);
      if (!main.get(piece) && piecesNow.get(area) > piecesBefore.getOrDefault(area, 0)) {
        // a bigger one stays, as Done decides about it
        if (size < small && MUCH * size <= mainSize.get(area)) {
          loose.set(piece);
        }
      }
    }
    if (loose.isEmpty()) {
      return;
    }
    final int[] source = new int[after.length];
    for (int p = 0; p < after.length; p++) {
      source[p] = areas[p] && !loose.get(pieces.of()[p]) ? from[p] : -1;
    }
    spread(in, source, p -> areas[p]);
    for (int p = 0; p < after.length; p++) {
      if (areas[p] && source[p] >= 0) {
        from[p] = source[p];
      }
    }
  }

  /**
   * The lines to move in the box.
   *
   * @param old the pixels of the old lines to take away, filled from beside them
   * @param lines the lines between the areas now
   * @param areaAt per pixel its area now, 0 for none
   */
  private record Lines(
      Box in,
      boolean[] side,
      boolean[] old,
      PointCells.Borders lines,
      int[] areaAt,
      MapPicture.LineStyle style) {

    static Lines of(
        final Box in,
        final boolean[] side,
        final int[] before,
        final int[] after,
        final boolean[] changed,
        final BufferedImage part,
        final MapPicture.LineStyle style) {
      final int w = in.at().width;
      final int h = in.at().height;
      final boolean[] line = MapPicture.linesOf(part);
      final boolean[] fixed = coastLines(in, side, line);
      final int wide = Math.max(1, style.width());
      final boolean[] near = MapPicture.dilated(changed, w, wide + 2);
      final boolean[] oldBorder = MapPicture.dilated(borders(in, before), w, wide + 1);
      final boolean[] old = new boolean[before.length];
      final boolean[] mine = new boolean[before.length];
      for (int p = 0; p < old.length; p++) {
        mine[p] = before[p] != 0 && !fixed[p];
        old[p] = oldBorder[p] && near[p] && mine[p];
      }
      final boolean[] now = borders(in, after);
      for (int p = 0; p < now.length; p++) {
        now[p] &= near[p] && mine[p];
      }
      return new Lines(
          in, side, old, new PointCells.Borders(w, h, now, mine), after, style);
    }

    /** The part of the picture with the old lines taken out and the new ones drawn, in itself. */
    BufferedImage movedIn(final BufferedImage part) {
      // a pixel taken away gets the color of the nearest of its side that is no line and stays
      final int[] pixels = pixels(part);
      final boolean[] line = MapPicture.linesOf(part);
      final int[] source = new int[old.length];
      for (int p = 0; p < source.length; p++) {
        source[p] = side[p] && !old[p] && !line[p] ? p : -1;
      }
      spread(in, source, p -> side[p] && old[p]);
      for (int p = 0; p < source.length; p++) {
        if (old[p] && source[p] >= 0) {
          pixels[p] = pixels[source[p]];
        }
      }
      lines.drawInto(part, new Point(), style);
      // where the new lines go on into the old ones a pixel may be missing: two areas side by side
      // have a line pixel between them everywhere, so no area runs into another
      final boolean[] lineNow = MapPicture.linesOf(part);
      for (int p = 0; p < areaAt.length; p++) {
        for (int d = 1; d < 4; d += 2) {
          final int q = in.beside(p, d);
          if (q >= 0
              && areaAt[p] != 0
              && areaAt[q] != 0
              && areaAt[p] != areaAt[q]
                && !lineNow[p]
              && !lineNow[q]) {
            pixels[p] = style.color().getRGB();
            lineNow[p] = true;
          }
        }
      }
      return part;
    }
  }

  private static boolean[] otherSide(final boolean[] side) {
    final boolean[] other = new boolean[side.length];
    for (int p = 0; p < side.length; p++) {
      other[p] = !side[p];
    }
    return other;
  }

  // on the pixel of the higher number, as PointCells draws cells' borders
  private static boolean[] borders(final Box in, final int[] areaAt) {
    final boolean[] border = new boolean[areaAt.length];
    for (int p = 0; p < areaAt.length; p++) {
      for (int d = 0; d < 4 && !border[p] && areaAt[p] != 0; d++) {
        final int q = in.beside(p, d);
        border[p] = q >= 0 && areaAt[q] != 0 && areaAt[q] < areaAt[p];
      }
    }
    return border;
  }

  /**
   * The side's line pixels that are the coast's, or a frame's along the sheet's edge, which stay:
   * as deep from there as most pixels are line.
   */
  private static boolean[] coastLines(final Box in, final boolean[] side, final boolean[] line) {
    final int w = in.at().width;
    final int h = in.at().height;
    final boolean[] fixed = new boolean[side.length];
    final boolean[] other = otherSide(side);
    final int[] edge = new int[side.length];
    for (int p = 0; p < side.length; p++) {
      final int x = in.at().x + p % w;
      final int y = in.at().y + p / w;
      edge[p] =
          1 + Math.min(
              Math.min(x, y), Math.min(in.sheet().width - 1 - x, in.sheet().height - 1 - y));
    }
    final int[] coast = new int[side.length];
    for (int k = COAST; k >= 1; k--) {
      final boolean[] within = MapPicture.dilated(other, w, k);
      for (int p = 0; p < coast.length; p++) {
        if (within[p]) {
          coast[p] = k;
        }
      }
    }
    for (final int[] away : List.of(coast, edge)) {
      for (int k = 1; k <= COAST; k++) {
        int all = 0;
        int lines = 0;
        for (int p = 0; p < away.length; p++) {
          if (side[p] && away[p] == k) {
            all++;
            lines += line[p] ? 1 : 0;
          }
        }
        if (2 * lines <= all) {
          break;
        }
        for (int p = 0; p < away.length; p++) {
          fixed[p] |= side[p] && away[p] == k && line[p];
        }
      }
    }
    return fixed;
  }

  /** The name point moved along, still in its area: where it lands, else its pixel nearest there. */
  private static NameHint pushedHint(
      final NameHint hint,
      final Box in,
      final int[] named,
      final int[] after,
      final List<Step> steps,
      final double reach) {
    final int w = in.at().width;
    final int x = hint.at().x - in.at().x;
    final int y = hint.at().y - in.at().y;
    if (!in.contains(x, y) || named[y * w + x] == 0) {
      return hint;
    }
    final int area = named[y * w + x];
    final double[] xs = {hint.at().x};
    final double[] ys = {hint.at().y};
    forward(steps, reach, xs, ys, 1);
    final Point to =
        new Point(
            Math.clamp(Math.round(xs[0]) - in.at().x, 0, w - 1),
            Math.clamp(Math.round(ys[0]) - in.at().y, 0, in.at().height - 1));
    if (after[to.y * w + to.x] != area) {
      double least = Double.MAX_VALUE;
      for (int p = 0; p < after.length; p++) {
        final double away = to.distanceSq(p % w, p / w);
        if (after[p] == area && away < least) {
          least = away;
          to.setLocation(p % w, p / w);
        }
      }
    }
    return new NameHint(
        hint.name(), new Point(in.at().x + to.x, in.at().y + to.y), hint.surface());
  }

  /**
   * Draws the moved lines into a part of the picture that holds the box.
   *
   * @param at where the part starts in the picture
   * @return whether lines moved
   */
  boolean drawInto(final BufferedImage part, final Point at) {
    drawn.ifPresent(
        d ->
            part.setRGB(
                box.x - at.x, box.y - at.y, box.width, box.height, pixels(d), 0, box.width));
    return drawn.isPresent();
  }

  /**
   * The numbers that more of the picture's areas are mostly of than before the push, each area as
   * big as one Make territories keeps: a territory cut in two, or pinched until its lines meet.
   *
   * @param picture the map's picture before the push
   * @param ground the ground pushed
   * @param boundsOf where all of a number's area lies
   */
  Set<Integer> cutIn(
      final BufferedImage picture, final Ground ground, final IntFunction<Rectangle> boundsOf) {
    final Rectangle sheet = new Rectangle(picture.getWidth(), picture.getHeight());
    final boolean[] lines = MapPicture.linesOf(partOf(picture, box));
    final boolean[] linesNow = drawn.map(MapPicture::linesOf).orElse(lines);
    final int least = MapPicture.minArea(picture);
    final Set<Integer> cut = moreIn(new Box(box, sheet), before, after, lines, linesNow, least);
    // one that goes around something, eg a lake, may be one piece beyond the box: counted again
    // with all of it
    cut.removeIf(
        number -> {
          final Rectangle wide = box.union(boundsOf.apply(number)).intersection(sheet);
          // shortcut: so big a part is not looked at, so a ring that big pinched is refused;
          // count in tiles if that shows
          if (wide.equals(box) || (long) wide.width * wide.height > WIDE) {
            return false;
          }
          final int[] were = ground.in(wide).numbers();
          final boolean[] linesWere = MapPicture.linesOf(partOf(picture, wide));
          final int[] are = were.clone();
          final boolean[] linesAre = linesWere.clone();
          for (int y = 0; y < box.height; y++) {
            final int to = (box.y - wide.y + y) * wide.width + box.x - wide.x;
            System.arraycopy(after, y * box.width, are, to, box.width);
            System.arraycopy(linesNow, y * box.width, linesAre, to, box.width);
          }
          return !moreIn(new Box(wide, sheet), were, are, linesWere, linesAre, least)
              .contains(number);
        });
    return cut;
  }

  // the numbers that more of the areas between the lines are mostly of than before, and than one:
  // an area that only grew to the least size is not cut
  private static Set<Integer> moreIn(
      final Box in,
      final int[] were,
      final int[] are,
      final boolean[] linesWere,
      final boolean[] linesAre,
      final int least) {
    final Map<Integer, Integer> before = pieces(in, were, linesWere, least);
    final Set<Integer> more = new HashSet<>();
    pieces(in, are, linesAre, least)
        .forEach(
            (number, count) -> {
              if (count > Math.max(1, before.getOrDefault(number, 0))) {
                more.add(number);
              }
            });
    return more;
  }

  // how many of the picture's areas of at least the size are mostly each number's: by the lines,
  // as an outline lies some pixels beside its line
  // shortcut: an area the box holds less of is not counted, so a cut at the box's edge passes;
  // count the areas of the whole picture if that shows
  private static Map<Integer, Integer> pieces(
      final Box in, final int[] areaAt, final boolean[] line, final int least) {
    final boolean[] open = new boolean[areaAt.length];
    for (int p = 0; p < open.length; p++) {
      open[p] = !line[p];
    }
    final Pieces pieces = Pieces.of(in, open, new int[areaAt.length]);
    final Map<Integer, Map<Integer, Integer>> numbers = new HashMap<>();
    for (int p = 0; p < open.length; p++) {
      if (open[p]) {
        numbers
            .computeIfAbsent(pieces.of()[p], piece -> new HashMap<>())
            .merge(areaAt[p], 1, Integer::sum);
      }
    }
    final Map<Integer, Integer> count = new HashMap<>();
    numbers.forEach(
        (piece, sizes) -> {
          if (pieces.sizes().get(piece) >= least) {
            count.merge(
                Collections.max(sizes.entrySet(), Map.Entry.comparingByValue()).getKey(),
                1,
                Integer::sum);
          }
        });
    return count;
  }

  /** What the push changed, for the stroke Make territories looks at. */
  Area area() {
    return new PointCells.Borders(box.width, box.height, changed, changed)
        .area()
        .createTransformedArea(AffineTransform.getTranslateInstance(box.x, box.y));
  }

  /** The side's borders within the reach while they are dragged, pushed along point by point. */
  static final class Live {
    // borders are collected block by block as the drag reaches them
    private static final int BLOCK = 64;

    private final Ground ground;
    private final Rectangle sheet;
    private final double reach;
    // per block reached its part of the ground, a pixel more to the right and below
    private final Map<Point, Part> collected = new HashMap<>();
    private double[] xs = new double[1024];
    private double[] ys = new double[1024];
    private int count;
    private int pushed;

    Live(
        final DrawAreas areas,
        final BufferedImage land,
        final Surface surface,
        final double reach) {
      this(
          Ground.of(areas, land, surface),
          new Rectangle(land.getWidth(), land.getHeight()),
          reach);
    }

    /**
     * @param sheet the map, in its pixels
     */
    Live(final Ground ground, final Rectangle sheet, final double reach) {
      this.ground = ground;
      this.sheet = sheet;
      this.reach = reach;
    }

    /** Whether the path goes on from what was pushed, eg not a new drag from the same point. */
    boolean goesOnWith(final List<Point> path) {
      return Steps.of(path, reach).whole().size() >= pushed;
    }

    /** Draws the borders as the drag so far moves them, in the map's pixels, so wide. */
    void paint(final Graphics2D g, final List<Point> path, final double wide) {
      final Steps steps = Steps.of(path, reach);
      for (final Step step : steps.whole().subList(pushed, steps.whole().size())) {
        collect(step);
        forward(List.of(step), reach, xs, ys, count);
      }
      pushed = steps.whole().size();
      steps.rest().forEach(this::collect);
      final double[] nowX = Arrays.copyOf(xs, count);
      final double[] nowY = Arrays.copyOf(ys, count);
      forward(steps.rest(), reach, nowX, nowY, count);
      final Rectangle2D.Double dot = new Rectangle2D.Double();
      for (int i = 0; i < count; i++) {
        final int x = (int) Math.round(nowX[i]);
        final int y = (int) Math.round(nowY[i]);
        if (sheet.contains(x, y) && isOfSide(x, y)) {
          dot.setRect(nowX[i] - wide / 2, nowY[i] - wide / 2, wide, wide);
          g.fill(dot);
        }
      }
    }

    /** How many border points follow the drag, eg for a test. */
    int count() {
      return count;
    }

    // a block is reached by its first push, so nothing moved it before
    private void collect(final Step step) {
      final int right = (int) Math.floor((step.x() + reach) / BLOCK);
      final int bottom = (int) Math.floor((step.y() + reach) / BLOCK);
      for (int by = (int) Math.floor((step.y() - reach) / BLOCK); by <= bottom; by++) {
        for (int bx = (int) Math.floor((step.x() - reach) / BLOCK); bx <= right; bx++) {
          final Point block = new Point(bx, by);
          if (!collected.containsKey(block)) {
            collected.put(block, collect(blockAt(block)));
          }
        }
      }
    }

    // with the pixels beside it to the right and below, which part its last ones from the next
    private Rectangle blockAt(final Point block) {
      return new Rectangle(block.x * BLOCK, block.y * BLOCK, BLOCK + 1, BLOCK + 1)
          .intersection(sheet);
    }

    private Part collect(final Rectangle in) {
      if (in.isEmpty()) {
        return new Part(new boolean[0], new int[0], new int[0]);
      }
      final Part part = ground.in(in);
      final int[] numbers = part.numbers();
      for (int y = 0; y < in.height - 1; y++) {
        for (int x = 0; x < in.width - 1; x++) {
          final int p = y * in.width + x;
          if (partsFrom(numbers[p], numbers[p + 1])
              || partsFrom(numbers[p], numbers[p + in.width])) {
            if (count == xs.length) {
              xs = Arrays.copyOf(xs, 2 * count);
              ys = Arrays.copyOf(ys, 2 * count);
            }
            xs[count] = in.x + x;
            ys[count++] = in.y + y;
          }
        }
      }
      return part;
    }

    private static boolean partsFrom(final int one, final int other) {
      return one != other && one != 0 && other != 0;
    }

    // a point pushed lies in a block its push reached
    private boolean isOfSide(final int x, final int y) {
      final Point block = new Point(Math.floorDiv(x, BLOCK), Math.floorDiv(y, BLOCK));
      final Part part = collected.get(block);
      final Rectangle in = blockAt(block);
      return part != null && part.side()[(y - in.y) * in.width + x - in.x];
    }
  }
}
