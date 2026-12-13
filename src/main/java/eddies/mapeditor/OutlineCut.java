package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.Stroke;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.experimental.UtilityClass;
import eddies.mapeditor.MapPicture.Neighbours;

/** Cuts a territory's outlines in two along a line drawn on the map, for a split territory. */
@UtilityClass
class OutlineCut {
  // found outlines are 4 px apart across a 3 px border line: 5 px on each side reaches over it
  private static final Stroke NEAR = new BasicStroke(10);
  private static final double SLIVER = 4;
  // where outlines meet only at a corner, they overlap in a square of NEAR's reach at most
  private static final int CORNER = 5;

  /** The outlines the territory keeps, the larger part and those the line missed, and the cut off. */
  record Cut(List<Polygon> kept, List<Polygon> split) {}

  /**
   * The outlines cut along the line, when it crosses one outline once from outside to outside;
   * empty when it cuts nothing, a line ending inside only makes a slit, or it cuts into more parts.
   */
  static Optional<Cut> cut(final List<Polygon> outlines, final List<Point> line) {
    final Path2D path = new Path2D.Double();
    path.moveTo(line.get(0).x, line.get(0).y);
    line.stream().skip(1).forEach(p -> path.lineTo(p.x, p.y));
    final Area blade =
        new Area(
            new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_BEVEL)
                .createStrokedShape(path));
    final List<Polygon> kept = new ArrayList<>();
    Optional<Polygon> split = Optional.empty();
    for (final Polygon outline : outlines) {
      final Area rest = new Area(outline);
      rest.subtract(blade);
      final List<Polygon> parts = parts(rest);
      if (parts.size() <= 1) {
        kept.add(outline);
      } else if (parts.size() > 2 || split.isPresent()) {
        return Optional.empty();
      } else {
        final boolean firstLarger = area(parts.get(0)) >= area(parts.get(1));
        kept.add(parts.get(firstLarger ? 0 : 1));
        split = Optional.of(parts.get(firstLarger ? 1 : 0));
      }
    }
    return split.map(s -> new Cut(List.copyOf(kept), List.of(s)));
  }

  /** The area the outlines cover together. */
  static Area areaOf(final List<Polygon> outlines) {
    final Area area = new Area();
    outlines.forEach(outline -> area.add(new Area(outline)));
    return area;
  }

  /** The area's size in square pixels, holes taken out. */
  static double size(final Area area) {
    double sum = 0;
    final List<Double> ring = new ArrayList<>();
    final double[] at = new double[6];
    for (final PathIterator it = area.getPathIterator(null, 0.5); !it.isDone(); it.next()) {
      final int kind = it.currentSegment(at);
      if (kind == PathIterator.SEG_MOVETO) {
        ring.clear();
      }
      if (kind == PathIterator.SEG_CLOSE) {
        sum += signedArea(ring.stream().mapToDouble(Double::doubleValue).toArray());
        ring.clear();
      } else {
        ring.add(at[0]);
        ring.add(at[1]);
      }
    }
    return Math.abs(sum);
  }

  /** The area's outer rings as whole-pixel polygons, without holes and slivers. */
  static List<Polygon> parts(final Area area) {
    return outerRings(area).stream()
        .filter(r -> Math.abs(signedArea(r)) >= SLIVER)
        .map(OutlineCut::rounded)
        .filter(p -> p.npoints >= 3)
        .toList();
  }

  /** The area with its holes filled, as {@link #parts} has it, but to the pixel's part. */
  static Area filled(final Area area) {
    final Path2D whole = new Path2D.Double();
    for (final double[] ring : outerRings(area)) {
      whole.moveTo(ring[0], ring[1]);
      for (int i = 2; i < ring.length; i += 2) {
        whole.lineTo(ring[i], ring[i + 1]);
      }
      whole.closePath();
    }
    return new Area(whole);
  }

  /**
   * How deep the area is on average, in pixels: its size by half the length of its edge, which is
   * a strip's width however long it is, and half the side of a square.
   */
  static double depth(final Area area) {
    double edge = 0;
    for (final double[] ring : rings(area)) {
      for (int i = 0; i < ring.length; i += 2) {
        final int next = (i + 2) % ring.length;
        edge += Math.hypot(ring[next] - ring[i], ring[next + 1] - ring[i + 1]);
      }
    }
    return edge == 0 ? 0 : 2 * size(area) / edge;
  }

  // the rings that turn as the biggest one does: the others are holes
  private static List<double[]> outerRings(final Area area) {
    final List<double[]> rings = rings(area);
    final double outer =
        Math.signum(
            rings.stream()
                .map(OutlineCut::signedArea)
                .max(Comparator.comparingDouble(Math::abs))
                .orElse(0.0));
    return rings.stream()
        .filter(r -> r.length >= 6 && Math.signum(signedArea(r)) == outer)
        .toList();
  }

  // each ring's corners, x and y in turn
  private static List<double[]> rings(final Area area) {
    final List<double[]> rings = new ArrayList<>();
    final List<Double> ring = new ArrayList<>();
    final double[] at = new double[6];
    for (final PathIterator it = area.getPathIterator(null, 0.5); !it.isDone(); it.next()) {
      final int kind = it.currentSegment(at);
      if (kind == PathIterator.SEG_MOVETO) {
        ring.clear();
      }
      if (kind == PathIterator.SEG_CLOSE) {
        rings.add(ring.stream().mapToDouble(Double::doubleValue).toArray());
        ring.clear();
      } else {
        ring.add(at[0]);
        ring.add(at[1]);
      }
    }
    return rings;
  }

  private static double signedArea(final double[] xy) {
    double sum = 0;
    for (int i = 0; i < xy.length; i += 2) {
      final int next = (i + 2) % xy.length;
      sum += xy[i] * xy[next + 1] - xy[next] * xy[i + 1];
    }
    return sum / 2;
  }

  private static double area(final Polygon polygon) {
    final double[] xy = new double[polygon.npoints * 2];
    for (int i = 0; i < polygon.npoints; i++) {
      xy[2 * i] = polygon.xpoints[i];
      xy[2 * i + 1] = polygon.ypoints[i];
    }
    return Math.abs(signedArea(xy));
  }

  private static Polygon rounded(final double[] xy) {
    final Polygon polygon = new Polygon();
    for (int i = 0; i < xy.length; i += 2) {
      final int x = (int) Math.round(xy[i]);
      final int y = (int) Math.round(xy[i + 1]);
      final int last = polygon.npoints - 1;
      if (last < 0 || polygon.xpoints[last] != x || polygon.ypoints[last] != y) {
        polygon.addPoint(x, y);
      }
    }
    final int last = polygon.npoints - 1;
    if (last > 0
        && polygon.xpoints[last] == polygon.xpoints[0]
        && polygon.ypoints[last] == polygon.ypoints[0]) {
      polygon.npoints--;
    }
    return polygon;
  }

  /**
   * The pairs of territories whose outlines touch ({@link #touches}) along more than a corner, as
   * four territories meeting in a point are no neighbours across it; each pair once, in the order
   * of the names given. Territories whose boxes are apart are not compared, so a big map takes
   * seconds, not minutes.
   */
  static List<Neighbours> touching(final Map<String, List<Polygon>> outlines) {
    final List<String> names = List.copyOf(outlines.keySet());
    final List<Rectangle> boxes =
        names.stream()
            .map(
                name -> {
                  final Rectangle box = new Rectangle(-1, -1);
                  outlines.get(name).forEach(polygon -> box.add(polygon.getBounds()));
                  // as far as touches looks beyond an outline
                  box.grow(5, 5);
                  return box;
                })
            .toList();
    final List<Neighbours> touching = new ArrayList<>();
    for (int i = 0; i < names.size(); i++) {
      for (int j = i + 1; j < names.size(); j++) {
        if (boxes.get(i).intersects(boxes.get(j))
            && touches(outlines.get(names.get(i)), outlines.get(names.get(j)), CORNER)) {
          touching.add(new Neighbours(names.get(i), names.get(j)));
        }
      }
    }
    return touching;
  }

  /** Whether they touch along more than a corner, as {@link #touching} counts neighbours. */
  static boolean touchesAlong(final List<Polygon> outlines, final List<Polygon> others) {
    return touches(outlines, others, CORNER);
  }

  /** Whether the outlines lie at or a border line's width from the others. */
  static boolean touches(final List<Polygon> outlines, final List<Polygon> others) {
    return touches(outlines, others, 0);
  }

  /**
   * @param longerThan how long, in pixels, the stretch where they meet must at least be
   */
  private static boolean touches(
      final List<Polygon> outlines, final List<Polygon> others, final int longerThan) {
    for (final Polygon outline : outlines) {
      final Rectangle near = outline.getBounds();
      near.grow(5, 5);
      Optional<Area> grown = Optional.empty();
      for (final Polygon other : others) {
        if (near.intersects(other.getBounds())) {
          if (grown.isEmpty()) {
            final Area area = new Area(NEAR.createStrokedShape(outline));
            area.add(new Area(outline));
            grown = Optional.of(area);
          }
          final Area overlap = new Area(other);
          overlap.intersect(grown.get());
          final Rectangle met = overlap.getBounds();
          if (!overlap.isEmpty()
              && (longerThan == 0 || Math.max(met.width, met.height) > longerThan)) {
            return true;
          }
        }
      }
    }
    return false;
  }
}
