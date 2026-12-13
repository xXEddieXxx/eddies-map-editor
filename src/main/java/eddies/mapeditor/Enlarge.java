package eddies.mapeditor;

import eddies.mapeditor.MapFiles.NameHint;
import java.awt.BasicStroke;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.geom.Line2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

/**
 * Draw's Enlarge: what a frame of the map holds made bigger or smaller about the frame's middle,
 * across, down or both. Around the frame the map gives way in a ring, most at the frame and not at
 * all at the ring's edge, with the falloff of Move borders ({@link BorderPush}), so nothing tears
 * or folds; beyond the ring nothing changes. Land and sea, terrain, name points, points and labels
 * move by the same. The picture's lines are drawn anew along their middles in its style, so they
 * stay unbroken and of their width however much a part grows or shrinks. It knows no territories:
 * what Done makes of the result is asked of {@link DrawAreas}.
 *
 * @param frame the part to enlarge, in the map's pixels
 * @param across how many times as wide its content gets, 1 for as it is
 * @param down how many times as high
 */
record Enlarge(Rectangle frame, double across, double down) {
  // the ring is so many times as wide as the frame's corners move, so the map in it is pressed to
  // half at most: under 1.54 times it would fold
  private static final double RING = 3;
  // turns to find where a point of the ring was: each halves what is left
  private static final int TURNS = 24;
  // rows of the picture looked at at once for a line
  private static final int BAND = 256;
  // rasters of the box while it is worked out, in bytes a pixel of it
  static final int BYTES_PER_PIXEL = 64;

  Enlarge {
    frame = new Rectangle(frame);
  }

  /** Which way a part is scaled: both keeps its shape. */
  enum Way {
    BOTH("Both"),
    ACROSS("Across"),
    DOWN("Down");

    private final String title;

    Way(final String title) {
      this.title = title;
    }

    @Override
    public String toString() {
      return title;
    }
  }

  /** The frame scaled so many times the way given. */
  static Enlarge of(final Rectangle frame, final double scale, final Way way) {
    return new Enlarge(frame, way == Way.DOWN ? 1 : scale, way == Way.ACROSS ? 1 : scale);
  }

  @Override
  public Rectangle frame() {
    return new Rectangle(frame);
  }

  /**
   * The bounds of the piece of land at the point, which sea surrounds, eg an island; empty at sea
   * and off the map.
   */
  static Optional<Rectangle> islandAt(final BufferedImage land, final Point at) {
    final int w = land.getWidth();
    final Raster raster = land.getRaster();
    if (!new Rectangle(w, land.getHeight()).contains(at)
        || raster.getSample(at.x, at.y, 0) == 0) {
      return Optional.empty();
    }
    final Rectangle bounds = new Rectangle(at.x, at.y, 1, 1);
    final BitSet seen = new BitSet();
    final ArrayDeque<Integer> open = new ArrayDeque<>();
    open.push(at.y * w + at.x);
    while (!open.isEmpty()) {
      final int p = open.pop();
      if (seen.get(p)) {
        continue;
      }
      final int y = p / w;
      int left = p % w;
      int right = left;
      while (left > 0 && raster.getSample(left - 1, y, 0) != 0) {
        left--;
      }
      while (right < w - 1 && raster.getSample(right + 1, y, 0) != 0) {
        right++;
      }
      seen.set(y * w + left, y * w + right + 1);
      bounds.add(new Rectangle(left, y, right - left + 1, 1));
      // a seed per run of land in the rows above and below
      for (final int row : new int[] {y - 1, y + 1}) {
        if (row < 0 || row >= land.getHeight()) {
          continue;
        }
        boolean inRun = false;
        for (int x = left; x <= right; x++) {
          final boolean isLand = raster.getSample(x, row, 0) != 0;
          if (isLand && !inRun && !seen.get(row * w + x)) {
            open.push(row * w + x);
          }
          inRun = isLand;
        }
      }
    }
    return Optional.of(bounds);
  }

  /** Whether the frame holds neither land nor a line of the picture: nothing to enlarge. */
  static boolean holdsNothing(final MapFiles files, final Rectangle frame) {
    final BufferedImage picture = files.picture().orElseThrow();
    final Raster land = files.land().orElseThrow().getRaster();
    final int[] row = new int[frame.width];
    for (int top = frame.y; top < frame.y + frame.height; top += BAND) {
      final int rows = Math.min(BAND, frame.y + frame.height - top);
      for (int y = top; y < top + rows; y++) {
        land.getSamples(frame.x, y, frame.width, 1, 0, row);
        if (Arrays.stream(row).anyMatch(bit -> bit != 0)) {
          return false;
        }
      }
      final boolean[] lines =
          MapPicture.linesOf(picture.getSubimage(frame.x, top, frame.width, rows));
      if (IntStream.range(0, lines.length).anyMatch(p -> lines[p])) {
        return false;
      }
    }
    return true;
  }

  /** Why it cannot be applied on a sheet of the size, in plain words; empty when it can. */
  Optional<String> whyNot(final Dimension sheet) {
    if (across == 1 && down == 1) {
      return Optional.of("At 100 % nothing changes.");
    }
    return new Rectangle(sheet).contains(ring())
        ? Optional.empty()
        : Optional.of(
            "It would leave the map: choose a scale nearer 100 %, or a part farther from the"
                + " edge.");
  }

  /** The frame with the ring around it: what changes at most. */
  Rectangle ring() {
    final Rectangle ring = new Rectangle(frame);
    final int reach = (int) Math.ceil(reach());
    ring.grow(reach, reach);
    return ring;
  }

  // how far around the frame the map gives way: so many times as far as its corners move
  private double reach() {
    return RING * Math.hypot(moveAcross(), moveDown());
  }

  // how far the frame's right edge moves out, and its lower one down; back in for less than 0
  private double moveAcross() {
    return (across - 1) * frame.width / 2.0;
  }

  private double moveDown() {
    return (down - 1) * frame.height / 2.0;
  }

  /** Where the frame's edge goes. */
  Rectangle scaled() {
    final double a = across * frame.width / 2.0;
    final double b = down * frame.height / 2.0;
    return new Rectangle2D.Double(middleX() - a, middleY() - b, 2 * a, 2 * b).getBounds();
  }

  private double middleX() {
    return frame.x + frame.width / 2.0;
  }

  private double middleY() {
    return frame.y + frame.height / 2.0;
  }

  /**
   * The part of the map enlarged.
   *
   * @param box the part of the map that may change: the ring and a margin for its lines
   * @param drawn the box's part of the picture
   * @param land the box's pixels that are land
   * @param terrain the box's part of the terrain, a byte a pixel; empty without terrain
   * @param hints the name points moved
   * @param points Draw's points moved
   * @param labels the labels, stamps, pictures and rivers moved, each as big as it was
   * @param preview the lines' middles in the box, to show over the map before it is applied
   * @param keepsLines whether every line of the part is drawn anew: false where one is no line
   *     the editor can follow, eg a dark area, which would be lost
   */
  record Result(
      Rectangle box,
      BufferedImage drawn,
      boolean[] land,
      Optional<byte[]> terrain,
      List<NameHint> hints,
      List<Point> points,
      Optional<List<Labels.Item>> labels,
      BufferedImage preview,
      boolean keepsLines) {

    /** Draws the box into a part of the picture that holds it and starts at the point. */
    void drawInto(final BufferedImage part, final Point at) {
      part.setRGB(
          box.x - at.x, box.y - at.y, box.width, box.height, pixels(drawn), 0, box.width);
    }

    /** The files with all but the picture as enlarged: land, terrain, names, points, labels. */
    MapFiles in(final MapFiles files) {
      final BufferedImage before = files.land().orElseThrow();
      final BufferedImage after =
          new BufferedImage(before.getColorModel(), before.copyData(null), false, null);
      final int[] bits = new int[land.length];
      Arrays.setAll(bits, p -> land[p] ? 1 : 0);
      after.getRaster().setSamples(box.x, box.y, box.width, box.height, 0, bits);
      final Optional<BufferedImage> painted =
          terrain.map(
              bytes -> {
                final BufferedImage old = files.terrain().orElseThrow();
                final BufferedImage copy =
                    new BufferedImage(old.getColorModel(), old.copyData(null), false, null);
                copy.getRaster().setDataElements(box.x, box.y, box.width, box.height, bytes);
                return copy;
              });
      final MapFiles moved =
          files
              .withLand(Optional.of(after))
              .withTerrain(painted.or(files::terrain))
              .withNameHints(hints)
              .withPoints(points);
      return labels.map(moved::withLabels).orElse(moved);
    }
  }

  /**
   * The files' map enlarged, which hold their picture and land; refused before by {@link
   * #whyNot}. Takes a second for a big part.
   */
  Result of(final MapFiles files, final MapPicture.LineStyle style) {
    final BufferedImage picture = files.picture().orElseThrow();
    final Rectangle sheet = new Rectangle(picture.getWidth(), picture.getHeight());
    final Rectangle ring = ring().intersection(sheet);
    final Rectangle grown = new Rectangle(ring);
    grown.grow(3 * style.width() + 12, 3 * style.width() + 12);
    final Rectangle box = grown.intersection(sheet);
    final int w = box.width;
    final int h = box.height;
    final int[] pixels =
        pixels(MapPicture.copyOf(picture.getSubimage(box.x, box.y, w, h)));
    final boolean[] line = lines(pixels, w);
    final int[] wasLand =
        files.land().orElseThrow().getRaster().getSamples(box.x, box.y, w, h, 0, (int[]) null);
    // a line's pixel shows what lies beside it: the nearest pixel that is no line
    final int[] beside = besideLines(line, nearDark(pixels, w), w);
    final int[] from = sources(box, ring);
    final int[] drawn = new int[pixels.length];
    final boolean[] side = new boolean[pixels.length];
    for (int p = 0; p < drawn.length; p++) {
      final boolean moves = ring.contains(box.x + p % w, box.y + p / w);
      drawn[p] = pixels[moves ? beside[from[p]] : p];
      side[p] = wasLand[moves ? beside[from[p]] : p] != 0;
    }
    final Lines lines = movedLines(line, middles(line, w), box, ring, style);
    for (int p = 0; p < drawn.length; p++) {
      if (lines.drawn()[p]) {
        drawn[p] = style.color().getRGB();
      }
    }
    final BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    out.setRGB(0, 0, w, h, drawn, 0, w);
    final boolean[] lineNow = closedCoast(out, side, box, ring, style);
    // a coast's line is its land's, as wide as it is, as when the land is found in a picture
    final Raster found = MapPicture.landOf(out, Optional.of(landOf(side, w))).getRaster();
    final boolean[] land = new boolean[side.length];
    for (int p = 0; p < land.length; p++) {
      land[p] =
          !ring.contains(box.x + p % w, box.y + p / w)
              ? wasLand[p] != 0
              : lineNow[p] ? found.getSample(p % w, p / w, 0) != 0 : side[p];
    }
    final Optional<byte[]> terrain =
        files
            .terrain()
            .filter(t -> t.getWidth() == sheet.width && t.getHeight() == sheet.height)
            .map(
                t -> {
                  final byte[] was =
                      (byte[]) t.getRaster().getDataElements(box.x, box.y, w, h, null);
                  final byte[] now = new byte[was.length];
                  for (int p = 0; p < now.length; p++) {
                    now[p] = was[from[p]];
                  }
                  return now;
                });
    return new Result(
        box,
        out,
        land,
        terrain,
        files.nameHints().stream()
            .map(hint -> new NameHint(hint.name(), moved(hint.at()), hint.surface()))
            .toList(),
        files.points().stream().map(this::moved).toList(),
        files.labels().map(items -> items.stream().map(this::moved).toList()),
        new PointCells.Borders(w, h, lines.middles(), new boolean[drawn.length])
            .picture(MapCanvas.MARKED),
        lines.kept());
  }

  private Labels.Item moved(final Labels.Item item) {
    return switch (item) {
      // a line bends along, each of its points moved
      case Labels.River river ->
          river.withPoints(river.points().stream().map(this::moved).toList());
      // the others move as big as they are
      default -> item.movedTo(moved(item.at()));
    };
  }

  private Point moved(final Point at) {
    final Point2D.Double to = moved(at.x + 0.5, at.y + 0.5);
    return new Point((int) Math.floor(to.x), (int) Math.floor(to.y));
  }

  /**
   * Where a point of the map goes: one in the frame as the frame is scaled, one in the ring as the
   * frame's point nearest it, by as much less as it is away from the frame.
   */
  Point2D.Double moved(final double x, final double y) {
    final double dx = x - middleX();
    final double dy = y - middleY();
    final double nearX = Math.clamp(dx, -frame.width / 2.0, frame.width / 2.0);
    final double nearY = Math.clamp(dy, -frame.height / 2.0, frame.height / 2.0);
    final double part = part(Math.hypot(dx - nearX, dy - nearY));
    return new Point2D.Double(
        x + part * (across - 1) * nearX, y + part * (down - 1) * nearY);
  }

  // how much of the frame's move a point so far from it gets: all at the frame, none at the reach
  private double part(final double away) {
    final double t = away / reach();
    return t >= 1 ? 0 : (1 - t * t) * (1 - t * t);
  }

  // of a picture made here, ARGB
  private static int[] pixels(final BufferedImage part) {
    return ((DataBufferInt) part.getRaster().getDataBuffer()).getData();
  }

  private static boolean[] lines(final int[] pixels, final int w) {
    final BufferedImage part =
        new BufferedImage(w, pixels.length / w, BufferedImage.TYPE_INT_ARGB);
    part.setRGB(0, 0, w, pixels.length / w, pixels, 0, w);
    return MapPicture.linesOf(part);
  }

  private static BufferedImage landOf(final boolean[] side, final int w) {
    final BufferedImage land =
        new BufferedImage(w, side.length / w, BufferedImage.TYPE_BYTE_BINARY);
    final int[] bits = new int[side.length];
    Arrays.setAll(bits, p -> side[p] ? 1 : 0);
    land.getRaster().setSamples(0, 0, w, side.length / w, 0, bits);
    return land;
  }

  /**
   * The pixels within the reach of a dark line's smoothed edge: in a picture with smoothed lines
   * they are grey, no line and not what lies beside it.
   */
  private static boolean[] nearDark(final int[] pixels, final int w) {
    final int h = pixels.length / w;
    final boolean[] inRow = new boolean[pixels.length];
    for (int p = 0; p < pixels.length; p++) {
      if (MapPicture.isOpaqueDark(pixels[p])) {
        final int x = p % w;
        for (int near = Math.max(0, x - MapPicture.LINE_REACH);
            near <= Math.min(w - 1, x + MapPicture.LINE_REACH);
            near++) {
          inRow[p - x + near] = true;
        }
      }
    }
    final boolean[] near = new boolean[pixels.length];
    for (int p = 0; p < pixels.length; p++) {
      if (inRow[p]) {
        final int y = p / w;
        for (int row = Math.max(0, y - MapPicture.LINE_REACH);
            row <= Math.min(h - 1, y + MapPicture.LINE_REACH);
            row++) {
          near[p + (row - y) * w] = true;
        }
      }
    }
    return near;
  }

  /**
   * Per pixel of the box the pixel that shows what lies there without the lines: for a pixel that
   * is no line and not at a line's edge itself; for one at an edge the nearest such in its area,
   * so a smoothed edge leaves no grey behind and a strait keeps its side; for a line's the nearest
   * of them.
   */
  private static int[] besideLines(final boolean[] line, final boolean[] edge, final int w) {
    final int[] beside = new int[line.length];
    Arrays.setAll(beside, p -> line[p] || edge[p] ? -1 : p);
    spread(beside, line, w);
    // an area that is all edge, eg a strait a few pixels wide
    for (int p = 0; p < beside.length; p++) {
      if (beside[p] < 0 && !line[p]) {
        beside[p] = p;
      }
    }
    spread(beside, new boolean[line.length], w);
    for (int p = 0; p < beside.length; p++) {
      if (beside[p] < 0) {
        beside[p] = p;
      }
    }
    return beside;
  }

  // every pixel without one takes its nearest neighbour's, step by step, never across a wall
  private static void spread(final int[] beside, final boolean[] wall, final int w) {
    final int[] queue = new int[beside.length];
    int end = 0;
    for (int p = 0; p < beside.length; p++) {
      if (beside[p] >= 0) {
        queue[end++] = p;
      }
    }
    for (int next = 0; next < end; next++) {
      final int p = queue[next];
      final int x = p % w;
      for (final int q : new int[] {x > 0 ? p - 1 : -1, x < w - 1 ? p + 1 : -1, p - w, p + w}) {
        if (q >= 0 && q < beside.length && beside[q] < 0 && !wall[q]) {
          beside[q] = beside[p];
          queue[end++] = q;
        }
      }
    }
  }

  /**
   * Per pixel of the box the pixel it shows after: itself outside the ring. How far beyond the
   * frame's edge a column or a row was is found once each.
   */
  private int[] sources(final Rectangle box, final Rectangle ring) {
    final int w = box.width;
    final double[] beyondAcross = new double[w];
    for (int x = 0; x < w; x++) {
      beyondAcross[x] =
          beyond(Math.abs(box.x + x + 0.5 - middleX()) - frame.width / 2.0, moveAcross());
    }
    final double[] beyondDown = new double[box.height];
    for (int y = 0; y < box.height; y++) {
      beyondDown[y] =
          beyond(Math.abs(box.y + y + 0.5 - middleY()) - frame.height / 2.0, moveDown());
    }
    final int[] from = new int[w * box.height];
    for (int p = 0; p < from.length; p++) {
      final int x = p % w;
      final int y = p / w;
      from[p] = p;
      if (ring.contains(box.x + x, box.y + y)) {
        final Point2D.Double was =
            pulled(box.x + x + 0.5, box.y + y + 0.5, beyondAcross[x], beyondDown[y]);
        from[p] =
            Math.clamp((int) Math.floor(was.y) - box.y, 0, box.height - 1) * w
                + Math.clamp((int) Math.floor(was.x) - box.x, 0, w - 1);
      }
    }
    return from;
  }

  /** Where the point of the map was before: {@link #moved(double, double)} turned back. */
  Point source(final Point at) {
    final double x = at.x + 0.5;
    final double y = at.y + 0.5;
    final Point2D.Double was =
        pulled(
            x,
            y,
            beyond(Math.abs(x - middleX()) - frame.width / 2.0, moveAcross()),
            beyond(Math.abs(y - middleY()) - frame.height / 2.0, moveDown()));
    return new Point((int) Math.floor(was.x), (int) Math.floor(was.y));
  }

  /**
   * Where a point was whose column was so far beyond the frame's left or right edge and whose row
   * so far beyond its upper or lower one: beside the frame, above or below it, or, beyond a
   * corner, by how much of the corner's move it got.
   */
  private Point2D.Double pulled(
      final double x, final double y, final double over, final double under) {
    final double a = frame.width / 2.0;
    final double b = frame.height / 2.0;
    final double dx = x - middleX();
    final double dy = y - middleY();
    final double besideY = dy / (1 + part(Math.max(0, over)) * (down - 1));
    final double aboveX = dx / (1 + part(Math.max(0, under)) * (across - 1));
    if (over < 0 && under < 0) {
      return new Point2D.Double(middleX() + dx / across, middleY() + dy / down);
    }
    if (over >= 0 && Math.abs(besideY) <= b) {
      return new Point2D.Double(middleX() + Math.signum(dx) * (a + over), middleY() + besideY);
    }
    if (under >= 0 && Math.abs(aboveX) <= a) {
      return new Point2D.Double(middleX() + aboveX, middleY() + Math.signum(dy) * (b + under));
    }
    final double moveX = Math.signum(dx) * moveAcross();
    final double moveY = Math.signum(dy) * moveDown();
    final double part = atCorner(dx - Math.signum(dx) * a, dy - Math.signum(dy) * b, moveX, moveY);
    return new Point2D.Double(x - part * moveX, y - part * moveY);
  }

  /**
   * How far beyond the frame's edge a point was that now lies so far beyond where the edge was,
   * the edge moved by so much; -1 for one inside the frame as scaled.
   */
  private double beyond(final double now, final double move) {
    if (now <= move) {
      return -1;
    }
    if (now >= reach()) {
      return now;
    }
    double low = 0;
    double high = reach();
    for (int turn = 0; turn < TURNS; turn++) {
      final double middle = (low + high) / 2;
      if (middle + part(middle) * move < now) {
        low = middle;
      } else {
        high = middle;
      }
    }
    return (low + high) / 2;
  }

  /**
   * How much of the corner's move a point beyond a corner of the frame got that now lies so far
   * from where the corner was.
   */
  private double atCorner(final double x, final double y, final double moveX, final double moveY) {
    double low = 0;
    double high = 1;
    for (int turn = 0; turn < TURNS; turn++) {
      final double middle = (low + high) / 2;
      if (middle < part(Math.hypot(x - middle * moveX, y - middle * moveY))) {
        low = middle;
      } else {
        high = middle;
      }
    }
    return (low + high) / 2;
  }

  /**
   * The lines thinned to their middles, a pixel wide and unbroken where they were (Guo and Hall:
   * pixels go from the lines' two sides in turn while none parts its line or ends it; a line two
   * pixels wide on a diagonal stays, which Zhang and Suen's thinning takes away whole).
   */
  static boolean[] middles(final boolean[] line, final int w) {
    final boolean[] thin = line.clone();
    final int[] open = IntStream.range(0, thin.length).filter(p -> thin[p]).toArray();
    final int[] going = new int[open.length];
    int count = open.length;
    boolean changed = true;
    while (changed) {
      changed = false;
      for (int turn = 0; turn < 2; turn++) {
        int gone = 0;
        for (int i = 0; i < count; i++) {
          if (goes(thin, w, open[i], turn)) {
            going[gone++] = open[i];
          }
        }
        for (int i = 0; i < gone; i++) {
          thin[going[i]] = false;
        }
        changed |= gone > 0;
        int kept = 0;
        for (int i = 0; i < count; i++) {
          if (thin[open[i]]) {
            open[kept++] = open[i];
          }
        }
        count = kept;
      }
    }
    return thin;
  }

  private static boolean goes(final boolean[] set, final int w, final int p, final int turn) {
    final int x = p % w;
    final boolean up = p >= w;
    final boolean below = p + w < set.length;
    final boolean left = x > 0;
    final boolean right = x < w - 1;
    final boolean n = up && set[p - w];
    final boolean ne = up && right && set[p - w + 1];
    final boolean e = right && set[p + 1];
    final boolean se = below && right && set[p + w + 1];
    final boolean s = below && set[p + w];
    final boolean sw = below && left && set[p + w - 1];
    final boolean west = left && set[p - 1];
    final boolean nw = up && left && set[p - w - 1];
    // how many runs of line lie around it: with one it parts nothing
    final int runs =
        (!n && (ne || e) ? 1 : 0)
            + (!e && (se || s) ? 1 : 0)
            + (!s && (sw || west) ? 1 : 0)
            + (!west && (nw || n) ? 1 : 0);
    final int pairs =
        Math.min(
            (nw || n ? 1 : 0) + (ne || e ? 1 : 0) + (se || s ? 1 : 0) + (sw || west ? 1 : 0),
            (n || ne ? 1 : 0) + (e || se ? 1 : 0) + (s || sw ? 1 : 0) + (west || nw ? 1 : 0));
    if (runs != 1 || pairs < 2 || pairs > 3) {
      return false;
    }
    return turn == 0 ? !((s || sw || !nw) && west) : !((n || ne || !se) && e);
  }

  /**
   * The lines as they are drawn anew.
   *
   * @param drawn the pixels of the lines
   * @param middles the pixels of their middles, for the preview
   * @param kept whether every pixel of a line in the ring had a middle near it
   */
  private record Lines(boolean[] drawn, boolean[] middles, boolean kept) {}

  /**
   * The lines where they go: each middle in the ring moved, finer than a pixel, and joined to those
   * beside it as a stroke with round ends, as wide across as the lines are; so a line stays
   * unbroken where the map is stretched and gets no wider, however often and at whatever slope.
   * Lines one pixel wide are drawn as such a line is, a pixel a step.
   */
  private Lines movedLines(
      final boolean[] line,
      final boolean[] middles,
      final Rectangle box,
      final Rectangle ring,
      final MapPicture.LineStyle style) {
    final int w = box.width;
    final int reach = Math.max(2, style.width());
    final int[] at = IntStream.range(0, middles.length).filter(p -> middles[p]).toArray();
    final int[] slot = new int[middles.length];
    final Point2D.Double[] centres = new Point2D.Double[at.length];
    for (int i = 0; i < at.length; i++) {
      slot[at[i]] = i;
      centres[i] = centre(line, w, at[i], reach);
    }
    // from each middle to those after it in reading order: the ones before joined it to them
    final int[][] joined = new int[at.length][];
    double length = 0;
    for (int i = 0; i < at.length; i++) {
      final int p = at[i];
      final int x = p % w;
      final boolean south = p + w < middles.length;
      final boolean e = x < w - 1 && middles[p + 1];
      final boolean s = south && middles[p + w];
      // not on a diagonal where a way around the corner joins them
      joined[i] =
          IntStream.of(
                  e ? p + 1 : -1,
                  s ? p + w : -1,
                  south && x > 0 && middles[p + w - 1] && !s && !middles[p - 1] ? p + w - 1 : -1,
                  south && x < w - 1 && middles[p + w + 1] && !s && !e ? p + w + 1 : -1)
              .filter(q -> q >= 0)
              .map(q -> slot[q])
              .toArray();
      for (final int j : joined[i]) {
        length += centres[i].distance(centres[j]);
      }
    }
    final long pixels = IntStream.range(0, line.length).filter(p -> line[p]).count();
    // as wide across as the lines are on the whole, and no wider than the style: its width is
    // measured along rows, where slanted lines are wider, so it must not make them wider still.
    // A quarter less counts as the whole pixel: a crisp slanted line has fewer pixels than its
    // width, eg 1.4 a pixel of length for a line 2 wide.
    final int wide =
        length == 0
            ? Math.max(1, style.width())
            : (int) Math.clamp(Math.ceil(pixels / length - 0.25), 1, Math.max(1, style.width()));
    final boolean[] moved = new boolean[middles.length];
    final boolean[] drawn = new boolean[middles.length];
    for (int i = 0; i < at.length; i++) {
      final boolean inRing = ring.contains(box.x + at[i] % w, box.y + at[i] / w);
      final Point2D.Double from = moved(box.x + centres[i].x, box.y + centres[i].y);
      for (final int j : joined[i]) {
        if (inRing || ring.contains(box.x + at[j] % w, box.y + at[j] / w)) {
          final Point2D.Double to = moved(box.x + centres[j].x, box.y + centres[j].y);
          mark(moved, box, from, to);
          stroke(drawn, box, from, to, wide);
        }
      }
      if (inRing) {
        mark(moved, box, from, from);
        stroke(drawn, box, from, from, wide);
      }
    }
    return new Lines(drawn, moved, keeps(line, middles, box, ring, reach));
  }

  /**
   * The middle of the line at one of its middle pixels, finer than a pixel, in the box: the centre
   * of the line's pixels around it that hang together with it, so a line two pixels wide has its
   * middle between its rows and a slanted one's steps even out.
   */
  private static Point2D.Double centre(
      final boolean[] line, final int w, final int p, final int reach) {
    final int size = 2 * reach + 1;
    final boolean[] seen = new boolean[size * size];
    final int[] open = new int[size * size];
    int end = 0;
    open[end++] = reach * size + reach;
    seen[reach * size + reach] = true;
    long sumX = 0;
    long sumY = 0;
    for (int next = 0; next < end; next++) {
      final int x = p % w + open[next] % size - reach;
      final int y = p / w + open[next] / size - reach;
      sumX += x;
      sumY += y;
      for (int dy = -1; dy <= 1; dy++) {
        for (int dx = -1; dx <= 1; dx++) {
          final int nx = x + dx;
          final int ny = y + dy;
          final int in = (ny - p / w + reach) * size + nx - p % w + reach;
          if (Math.abs(nx - p % w) <= reach
              && Math.abs(ny - p / w) <= reach
              && nx >= 0
              && ny >= 0
              && nx < w
              && ny * w + nx < line.length
              && line[ny * w + nx]
              && !seen[in]) {
            seen[in] = true;
            open[end++] = in;
          }
        }
      }
    }
    return new Point2D.Double(sumX / (double) end + 0.5, sumY / (double) end + 0.5);
  }

  // every pixel of the box on the way between the two points
  private static void mark(
      final boolean[] set,
      final Rectangle box,
      final Point2D.Double from,
      final Point2D.Double to) {
    final int steps =
        Math.max(1, (int) Math.ceil(Math.max(Math.abs(to.x - from.x), Math.abs(to.y - from.y))));
    for (int i = 0; i <= steps; i++) {
      final int x = (int) Math.floor(from.x + (to.x - from.x) * i / steps) - box.x;
      final int y = (int) Math.floor(from.y + (to.y - from.y) * i / steps) - box.y;
      if (x >= 0 && y >= 0 && x < box.width && y < box.height) {
        set[y * box.width + x] = true;
      }
    }
  }

  /**
   * Every pixel of the box the stroke between the two points, so wide, lies on: one whose middle
   * is no farther than half the width from the way between them. A line one pixel wide is drawn as
   * such a line is, a pixel a step: on the pixels whose diamond, the corners in the middles of its
   * sides, the way goes through.
   */
  private static void stroke(
      final boolean[] set,
      final Rectangle box,
      final Point2D.Double from,
      final Point2D.Double to,
      final int wide) {
    final double far = wide / 2.0;
    final int left = Math.max(0, (int) Math.floor(Math.min(from.x, to.x) - far) - box.x);
    final int right =
        Math.min(box.width - 1, (int) Math.ceil(Math.max(from.x, to.x) + far) - box.x);
    final int top = Math.max(0, (int) Math.floor(Math.min(from.y, to.y) - far) - box.y);
    final int bottom =
        Math.min(box.height - 1, (int) Math.ceil(Math.max(from.y, to.y) + far) - box.y);
    for (int y = top; y <= bottom; y++) {
      for (int x = left; x <= right; x++) {
        final double px = box.x + x + 0.5;
        final double py = box.y + y + 0.5;
        // a hair more, so a line that lies as far from two rows is on both and not on none
        if (wide == 1
            ? diamondDistance(from, to, px, py) <= far + 1e-6
            : Line2D.ptSegDistSq(from.x, from.y, to.x, to.y, px, py) <= far * far + 1e-6) {
          set[y * box.width + x] = true;
        }
      }
    }
  }

  // how far the point is from the way between the two, across plus down: least at an end of the
  // way, or where it is level with the point or straight above or below it
  private static double diamondDistance(
      final Point2D.Double from, final Point2D.Double to, final double px, final double py) {
    final double dx = to.x - from.x;
    final double dy = to.y - from.y;
    double least = Double.MAX_VALUE;
    for (final double at :
        new double[] {0, 1, dx == 0 ? 0 : (px - from.x) / dx, dy == 0 ? 0 : (py - from.y) / dy}) {
      final double t = Math.clamp(at, 0.0, 1.0);
      least =
          Math.min(least, Math.abs(from.x + t * dx - px) + Math.abs(from.y + t * dy - py));
    }
    return least;
  }

  /**
   * Whether every pixel of a line in the ring has a middle within the reach, so it is drawn anew:
   * not so in what is no line, eg a dark area, which would be gone.
   */
  private static boolean keeps(
      final boolean[] line,
      final boolean[] middles,
      final Rectangle box,
      final Rectangle ring,
      final int reach) {
    final int w = box.width;
    final boolean[] inRow = new boolean[line.length];
    for (int p = 0; p < line.length; p++) {
      if (middles[p]) {
        final int x = p % w;
        for (int near = Math.max(0, x - reach); near <= Math.min(w - 1, x + reach); near++) {
          inRow[p - x + near] = true;
        }
      }
    }
    for (int p = 0; p < line.length; p++) {
      if (!line[p] || !ring.contains(box.x + p % w, box.y + p / w)) {
        continue;
      }
      boolean near = false;
      for (int q = p - reach * w; q <= p + reach * w && !near; q += w) {
        near = q >= 0 && q < line.length && inRow[q];
      }
      if (!near) {
        return false;
      }
    }
    return true;
  }

  /**
   * The picture's line pixels, after a line pixel is set wherever land and sea still lie side by
   * side in the ring, eg where a thin coast line came to lie a pixel beside the coast: no land
   * runs into the sea.
   */
  private static boolean[] closedCoast(
      final BufferedImage out,
      final boolean[] side,
      final Rectangle box,
      final Rectangle ring,
      final MapPicture.LineStyle style) {
    final int w = box.width;
    final boolean[] line = MapPicture.linesOf(out);
    for (int p = 0; p < side.length; p++) {
      final int x = p % w;
      if (line[p] || !ring.contains(box.x + x, box.y + p / w)) {
        continue;
      }
      for (final int q : new int[] {x < w - 1 ? p + 1 : -1, p + w}) {
        if (q >= 0
            && q < side.length
            && !line[q]
            && side[q] != side[p]
            && ring.contains(box.x + q % w, box.y + q / w)) {
          out.setRGB(x, p / w, style.color().getRGB());
          line[p] = true;
          break;
        }
      }
    }
    return line;
  }

  /**
   * Over the map, in its pixels: the frame as it is, dashed, where its edge goes, the ring's edge,
   * fine, and the lines as Apply would draw them, once they are worked out.
   */
  void paint(final Graphics2D g, final Optional<Result> made) {
    final float pixel = (float) (1 / g.getTransform().getScaleX());
    made.ifPresent(m -> g.drawImage(m.preview(), m.box().x, m.box().y, null));
    g.setColor(MapCanvas.MARKED);
    final float[] dashes = {6 * pixel, 4 * pixel};
    g.setStroke(
        new BasicStroke(pixel, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, dashes, 0));
    g.draw(frame);
    final double reach = reach();
    g.draw(
        new RoundRectangle2D.Double(
            frame.x - reach,
            frame.y - reach,
            frame.width + 2 * reach,
            frame.height + 2 * reach,
            2 * reach,
            2 * reach));
    g.setStroke(new BasicStroke(2 * pixel));
    g.draw(scaled());
  }
}
