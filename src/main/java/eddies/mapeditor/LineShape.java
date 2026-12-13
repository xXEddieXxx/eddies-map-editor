package eddies.mapeditor;

import java.awt.Point;
import java.awt.geom.Line2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;

/**
 * How a line clicked point by point is drawn between its points: straight, rough as a coast in
 * three grades, or as an arc for a sea zone. The line is made of the points alone, so the same
 * clicks give the same line, in the preview, when drawn and after a redo.
 */
enum LineShape {
  STRAIGHT("Straight", 0),
  ROUGH("Rough", 0.5),
  ROUGHER("Rougher", 1),
  ROUGHEST("Roughest", 2),
  ARC("Arc", 0);

  // how far apart the points of a rough line or an arc are, in the map's pixels
  private static final int STEP = 3;
  // the rough line's waves, in pixels from knot to knot: big bays down to small bumps
  private static final int[] WAVES = {64, 32, 16, 8};
  // how far a wave goes to the side at most, as a part of its length, at the middle grade
  private static final double SWING = 0.2;
  // how fast a rough line may leave a corner to the side, so its end still meets the border
  private static final double LEAVES = 1 / 3.0;

  private final String title;
  // how far to the side the line goes, 1 the middle grade; 0 for none
  private final double grade;

  LineShape(final String title, final double grade) {
    this.title = title;
    this.grade = grade;
  }

  /**
   * The line as drawn through the points clicked. A rough one goes through every point; an arc
   * runs from the first to the second, bent to the third's side and as far as it is from them.
   */
  List<Point> through(final List<Point> clicked) {
    if (this == ARC) {
      return clicked.size() < 3
          ? clicked
          : arc(clicked.get(0), clicked.get(1), clicked.get(2));
    }
    return grade == 0 || clicked.size() < 2 ? clicked : rough(clicked);
  }

  /** With so many points clicked the line is whole, eg an arc with its bend; 0 for any number. */
  int endsWith() {
    return this == ARC ? 3 : 0;
  }

  /** How far from the straight line between two clicked points the line goes at most. */
  double band() {
    double band = 0;
    for (final int wave : WAVES) {
      band += grade * SWING * wave;
    }
    return band;
  }

  @Override
  public String toString() {
    return title;
  }

  private List<Point> rough(final List<Point> corners) {
    final int pieces = corners.size() - 1;
    final boolean loop = pieces > 2 && corners.getFirst().equals(corners.getLast());
    final List<Point> line = new ArrayList<>(List.of(corners.getFirst()));
    for (int i = 0; i < pieces; i++) {
      final Point from = corners.get(i);
      final Point to = corners.get(i + 1);
      final Optional<Point> before =
          i > 0
              ? Optional.of(corners.get(i - 1))
              : loop ? Optional.of(corners.get(pieces - 1)) : Optional.empty();
      final Optional<Point> after =
          i + 1 < pieces
              ? Optional.of(corners.get(i + 2))
              : loop ? Optional.of(corners.get(1)) : Optional.empty();
      // less than half the way to the nearest piece that is no neighbour: such bands never meet
      double room = band();
      for (int other = 0; other < pieces; other++) {
        final int apart = Math.abs(other - i);
        if (apart > 1 && !(loop && apart == pieces - 1)) {
          room =
              Math.min(
                  room, apart(from, to, corners.get(other), corners.get(other + 1)) / 2 - 1);
        }
      }
      roughPiece(
          from,
          to,
          Math.max(0, room),
          before.map(p -> leaves(from, to, p)).orElse(LEAVES),
          after.map(p -> leaves(to, from, p)).orElse(LEAVES),
          line);
    }
    return List.copyOf(line);
  }

  /**
   * The piece's points after its first added to the line: to the side of the straight line by
   * waves of several lengths, never more than room, and near each end no more than its distance
   * from the end times how fast the line may leave that corner.
   */
  private void roughPiece(
      final Point from,
      final Point to,
      final double room,
      final double leavesStart,
      final double leavesEnd,
      final List<Point> line) {
    final double length = from.distance(to);
    final int steps = (int) Math.round(length / STEP);
    // of the two points alone: the same line for the same clicks, at every grade the same waves
    final Random random = new Random(Objects.hash(from.x, from.y, to.x, to.y));
    final double[][] knots = new double[WAVES.length][];
    for (int wave = 0; wave < WAVES.length; wave++) {
      knots[wave] = random.doubles((int) (length / WAVES[wave]) + 2, -1, 1).toArray();
    }
    final double sideX = -(to.y - from.y) / length;
    final double sideY = (to.x - from.x) / length;
    for (int step = 1; step < steps; step++) {
      final double along = length * step / steps;
      double side = 0;
      for (int wave = 0; wave < WAVES.length; wave++) {
        final double at = along / WAVES[wave];
        final int knot = (int) at;
        final double part = at - knot;
        final double eased = part * part * (3 - 2 * part);
        side +=
            grade
                * SWING
                * WAVES[wave]
                * (knots[wave][knot] + (knots[wave][knot + 1] - knots[wave][knot]) * eased);
      }
      final double most =
          Math.min(room, Math.min(leavesStart * along, leavesEnd * (length - along)));
      // smaller toward the ends, so the waves fade there instead of running along the band's edge
      side = Math.clamp(side * Math.min(1, 2.5 * most / band()), -most, most);
      final Point next =
          new Point(
              (int) Math.round(from.x + (to.x - from.x) * along / length + sideX * side),
              (int) Math.round(from.y + (to.y - from.y) * along / length + sideY * side));
      if (!next.equals(line.getLast())) {
        line.add(next);
      }
    }
    if (!to.equals(line.getLast())) {
      line.add(to);
    }
  }

  /**
   * How fast a rough piece may leave its corner to the side, with the neighbour piece going from
   * the corner to next: each stays in a third of the angle between them, so they never cross.
   */
  private static double leaves(final Point corner, final Point far, final Point next) {
    final double angle =
        Math.abs(
            Math.atan2(far.y - corner.y, far.x - corner.x)
                - Math.atan2(next.y - corner.y, next.x - corner.x));
    final double between = Math.min(angle, 2 * Math.PI - angle);
    return Math.min(LEAVES, Math.tan(between / 3));
  }

  /** How far apart two pieces are; 0 when they cross. */
  private static double apart(final Point a, final Point b, final Point c, final Point d) {
    if (Line2D.linesIntersect(a.x, a.y, b.x, b.y, c.x, c.y, d.x, d.y)) {
      return 0;
    }
    return Math.min(
        Math.min(
            Line2D.ptSegDist(a.x, a.y, b.x, b.y, c.x, c.y),
            Line2D.ptSegDist(a.x, a.y, b.x, b.y, d.x, d.y)),
        Math.min(
            Line2D.ptSegDist(c.x, c.y, d.x, d.y, a.x, a.y),
            Line2D.ptSegDist(c.x, c.y, d.x, d.y, b.x, b.y)));
  }

  /**
   * The arc of a circle from one point to the other, bent to the side bend is on and as far from
   * the straight line as bend is, at most a half circle; straight with bend on that line.
   */
  static List<Point> arc(final Point from, final Point to, final Point bend) {
    final double chord = from.distance(to);
    if (chord == 0) {
      return List.of(from, to);
    }
    final double alongX = (to.x - from.x) / chord;
    final double alongY = (to.y - from.y) / chord;
    final double height =
        Math.clamp(
            (bend.y - from.y) * alongX - (bend.x - from.x) * alongY, -chord / 2, chord / 2);
    if (Math.abs(height) < 1) {
      return List.of(from, to);
    }
    // to the bend's side
    final double sideX = -alongY * Math.signum(height);
    final double sideY = alongX * Math.signum(height);
    final double radius = (chord * chord / 4 + height * height) / (2 * Math.abs(height));
    final double below = radius - Math.abs(height);
    final double centerX = (from.x + to.x) / 2.0 - sideX * below;
    final double centerY = (from.y + to.y) / 2.0 - sideY * below;
    final double half = Math.atan2(chord / 2, below);
    final int steps = (int) Math.max(2, Math.ceil(2 * half * radius / STEP));
    final List<Point> arc = new ArrayList<>(List.of(from));
    for (int step = 1; step < steps; step++) {
      final double angle = -half + 2 * half * step / steps;
      final Point next =
          new Point(
              (int)
                  Math.round(
                      centerX + radius * (sideX * Math.cos(angle) + alongX * Math.sin(angle))),
              (int)
                  Math.round(
                      centerY + radius * (sideY * Math.cos(angle) + alongY * Math.sin(angle))));
      if (!next.equals(arc.getLast())) {
        arc.add(next);
      }
    }
    if (!to.equals(arc.getLast())) {
      arc.add(to);
    }
    return List.copyOf(arc);
  }
}
