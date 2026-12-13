package eddies.mapeditor;

import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import org.w3c.dom.Element;

/**
 * An SVG file's elements as Java shapes, as TripleA's jar has no SVG renderer: the icons' ({@link
 * SvgIcon}) and a base map's ({@link SvgData}). Path data with M, L, H, V, C, S, Q, T, A and Z,
 * circle, ellipse, rect, line, polyline and polygon; anything else is refused.
 */
final class SvgShapes {
  private SvgShapes() {}

  /** The element's shape, in its own coordinates; its transform is the caller's. */
  static Shape of(final Element element) {
    return switch (tagOf(element)) {
      case "path" -> path(element.getAttribute("d"));
      case "circle" ->
          ellipse(
              number(element, "cx"),
              number(element, "cy"),
              number(element, "r"),
              number(element, "r"));
      case "ellipse" ->
          ellipse(
              number(element, "cx"),
              number(element, "cy"),
              number(element, "rx"),
              number(element, "ry"));
      case "rect" -> {
        // of rx and ry the one given counts for both
        final String rx = element.hasAttribute("rx") ? "rx" : "ry";
        final String ry = element.hasAttribute("ry") ? "ry" : "rx";
        yield new RoundRectangle2D.Double(
            number(element, "x"),
            number(element, "y"),
            number(element, "width"),
            number(element, "height"),
            2 * number(element, rx),
            2 * number(element, ry));
      }
      case "line" ->
          new Line2D.Double(
              number(element, "x1"),
              number(element, "y1"),
              number(element, "x2"),
              number(element, "y2"));
      case "polyline" -> path("M" + element.getAttribute("points"));
      case "polygon" -> path("M" + element.getAttribute("points") + "Z");
      default -> throw new IllegalArgumentException("Unknown element: " + element.getTagName());
    };
  }

  /** The element's name without a namespace's prefix: "path" for svg:path, as some files have. */
  static String tagOf(final Element element) {
    final String tag = element.getTagName();
    return tag.substring(tag.indexOf(':') + 1);
  }

  private static Shape ellipse(final double cx, final double cy, final double rx, final double ry) {
    return new Ellipse2D.Double(cx - rx, cy - ry, 2 * rx, 2 * ry);
  }

  // an attribute left out is 0, as in SVG
  private static double number(final Element element, final String attribute) {
    return element.hasAttribute(attribute)
        ? Double.parseDouble(element.getAttribute(attribute).strip())
        : 0;
  }

  /**
   * The shape of a path's {@code d}: M, L, H, V, C, S, Q, T, A and Z, each also relative in lower
   * case; anything else is refused.
   */
  static Path2D path(final String d) {
    final Path2D path = new Path2D.Double();
    final Text in = new Text(d);
    char command = ' ';
    double x = 0;
    double y = 0;
    double startX = 0;
    double startY = 0;
    // the last curve's second control point, which S mirrors, and the last quadratic curve's,
    // which T mirrors; else the point itself
    double controlX = 0;
    double controlY = 0;
    double quadX = 0;
    double quadY = 0;
    while (in.hasMore()) {
      if (in.atLetter()) {
        command = in.letter();
      } else if (command == 'M' || command == 'm') {
        // more pairs after a move are lines
        command = command == 'M' ? 'L' : 'l';
      } else if (command == ' ' || command == 'Z' || command == 'z') {
        throw new IllegalArgumentException("A number without its command in: " + d);
      }
      final double fromX = Character.isLowerCase(command) ? x : 0;
      final double fromY = Character.isLowerCase(command) ? y : 0;
      final char kind = Character.toUpperCase(command);
      switch (kind) {
        case 'M' -> {
          x = fromX + in.number();
          y = fromY + in.number();
          path.moveTo(x, y);
          startX = x;
          startY = y;
        }
        case 'L' -> {
          x = fromX + in.number();
          y = fromY + in.number();
          path.lineTo(x, y);
        }
        case 'H' -> {
          x = fromX + in.number();
          path.lineTo(x, y);
        }
        case 'V' -> {
          y = fromY + in.number();
          path.lineTo(x, y);
        }
        case 'C', 'S' -> {
          final double x1 = kind == 'C' ? fromX + in.number() : 2 * x - controlX;
          final double y1 = kind == 'C' ? fromY + in.number() : 2 * y - controlY;
          controlX = fromX + in.number();
          controlY = fromY + in.number();
          x = fromX + in.number();
          y = fromY + in.number();
          path.curveTo(x1, y1, controlX, controlY, x, y);
        }
        case 'Q', 'T' -> {
          quadX = kind == 'Q' ? fromX + in.number() : 2 * x - quadX;
          quadY = kind == 'Q' ? fromY + in.number() : 2 * y - quadY;
          x = fromX + in.number();
          y = fromY + in.number();
          path.quadTo(quadX, quadY, x, y);
        }
        case 'A' -> {
          final double rx = in.number();
          final double ry = in.number();
          final double turned = in.number();
          final boolean large = in.flag();
          final boolean sweep = in.flag();
          final double toX = fromX + in.number();
          final double toY = fromY + in.number();
          arc(path, x, y, rx, ry, turned, large, sweep, toX, toY);
          x = toX;
          y = toY;
        }
        case 'Z' -> {
          path.closePath();
          x = startX;
          y = startY;
        }
        default -> throw new IllegalArgumentException("Unknown command " + command + " in: " + d);
      }
      if (kind != 'C' && kind != 'S') {
        controlX = x;
        controlY = y;
      }
      if (kind != 'Q' && kind != 'T') {
        quadX = x;
        quadY = y;
      }
    }
    return path;
  }

  // An arc given by its ends, as SVG does, needs its center: SVG's implementation notes, F.6.5.
  // Angles grow clockwise on screen there, in Arc2D the other way.
  private static void arc(
      final Path2D path,
      final double x0,
      final double y0,
      final double radiusX,
      final double radiusY,
      final double turned,
      final boolean large,
      final boolean sweep,
      final double x,
      final double y) {
    if (x0 == x && y0 == y) {
      return;
    }
    if (radiusX == 0 || radiusY == 0) {
      path.lineTo(x, y);
      return;
    }
    final double cos = Math.cos(Math.toRadians(turned));
    final double sin = Math.sin(Math.toRadians(turned));
    final double x1 = (cos * (x0 - x) + sin * (y0 - y)) / 2;
    final double y1 = (-sin * (x0 - x) + cos * (y0 - y)) / 2;
    // radii too small to reach the end grow until they do
    final double grow =
        Math.max(
            1,
            Math.sqrt(x1 * x1 / (radiusX * radiusX) + y1 * y1 / (radiusY * radiusY)));
    final double rx = Math.abs(radiusX) * grow;
    final double ry = Math.abs(radiusY) * grow;
    final double under = rx * rx * y1 * y1 + ry * ry * x1 * x1;
    final double factor =
        (large == sweep ? -1 : 1) * Math.sqrt(Math.max(0, (rx * rx * ry * ry - under) / under));
    final double cx1 = factor * rx * y1 / ry;
    final double cy1 = -factor * ry * x1 / rx;
    final double cx = cos * cx1 - sin * cy1 + (x0 + x) / 2;
    final double cy = sin * cx1 + cos * cy1 + (y0 + y) / 2;
    final double start = Math.atan2((y1 - cy1) / ry, (x1 - cx1) / rx);
    double extent = Math.atan2((-y1 - cy1) / ry, (-x1 - cx1) / rx) - start;
    if (sweep && extent < 0) {
      extent += 2 * Math.PI;
    } else if (!sweep && extent > 0) {
      extent -= 2 * Math.PI;
    }
    final Arc2D arc =
        new Arc2D.Double(
            cx - rx,
            cy - ry,
            2 * rx,
            2 * ry,
            -Math.toDegrees(start),
            -Math.toDegrees(extent),
            Arc2D.OPEN);
    path.append(
        AffineTransform.getRotateInstance(Math.toRadians(turned), cx, cy)
            .createTransformedShape(arc),
        true);
  }

  /** A path's text, read number by number. */
  private static final class Text {
    private final String text;
    private int at;

    Text(final String text) {
      this.text = text;
    }

    boolean hasMore() {
      while (at < text.length() && (text.charAt(at) == ',' || text.charAt(at) <= ' ')) {
        at++;
      }
      return at < text.length();
    }

    boolean atLetter() {
      return hasMore() && Character.isLetter(text.charAt(at));
    }

    char letter() {
      return text.charAt(at++);
    }

    // numbers may follow each other without a blank: "1.5.5-2" is 1.5, .5 and -2
    double number() {
      final int from = hasMore() ? at : text.length();
      if (at < text.length() && (text.charAt(at) == '-' || text.charAt(at) == '+')) {
        at++;
      }
      digits();
      if (at < text.length() && text.charAt(at) == '.') {
        at++;
        digits();
      }
      // an exponent, as drawing programs write small numbers: "1.5e-4"; an "e" alone is no command
      if (at + 1 < text.length()
          && (text.charAt(at) == 'e' || text.charAt(at) == 'E')
          && (Character.isDigit(text.charAt(at + 1))
              || at + 2 < text.length()
                  && (text.charAt(at + 1) == '-' || text.charAt(at + 1) == '+')
                  && Character.isDigit(text.charAt(at + 2)))) {
        at += 2;
        digits();
      }
      try {
        return Double.parseDouble(text.substring(from, at));
      } catch (final NumberFormatException e) {
        throw new IllegalArgumentException("A number is missing at " + from + " in: " + text, e);
      }
    }

    private void digits() {
      while (at < text.length() && Character.isDigit(text.charAt(at))) {
        at++;
      }
    }

    // an arc's flag is one digit, also right before the next number: "0110" is 0, 1 and 10
    boolean flag() {
      final char flag = hasMore() ? text.charAt(at++) : ' ';
      if (flag != '0' && flag != '1') {
        throw new IllegalArgumentException("An arc's flag is missing at " + at + " in: " + text);
      }
      return flag == '1';
    }
  }
}
