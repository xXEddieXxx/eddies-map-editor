package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import lombok.extern.slf4j.Slf4j;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * An icon of the Lucide set (resources {@code icons/<name>.svg}, ISC licence). TripleA's jar has
 * no SVG renderer, so this reads the few elements Lucide draws with into shapes on its grid of
 * 24 and draws them as lines 2 wide with round ends: vectors when painted, sharp at any scale.
 *
 * @param lines the shapes to draw as lines
 * @param areas the shapes its file fills, eg a tag's hole, each the area of its line and inside
 *     as one, as drawn one over the other they would show a seam
 * @param closed those of the lines that go round an area, eg a rectangle or a brush's head, which
 *     {@link #paintFilled} fills
 */
@Slf4j
record SvgIcon(List<Shape> lines, List<Shape> areas, List<Shape> closed) {
  private static final double GRID = 24;
  private static final BasicStroke LINE =
      new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
  private static final Map<String, Optional<SvgIcon>> READ = new ConcurrentHashMap<>();

  /** The icon of the name, read once; none, logged once, when its file does not read. */
  static Optional<SvgIcon> of(final String name) {
    return READ.computeIfAbsent(name, SvgIcon::read);
  }

  // whatever a file does wrong, the toolbar still gets its buttons
  private static Optional<SvgIcon> read(final String name) {
    try (InputStream in = SvgIcon.class.getResourceAsStream("icons/" + name + ".svg")) {
      if (in == null) {
        throw new FileNotFoundException("icons/" + name + ".svg");
      }
      return Optional.of(parse(in));
    } catch (final IOException | SAXException | ParserConfigurationException | RuntimeException e) {
      log.warn("Could not read the icon {}: the editor draws its own instead", name, e);
      return Optional.empty();
    }
  }

  static SvgIcon parse(final InputStream svg)
      throws IOException, SAXException, ParserConfigurationException {
    final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
    final NodeList nodes =
        factory.newDocumentBuilder().parse(svg).getDocumentElement().getChildNodes();
    final List<Shape> lines = new ArrayList<>();
    final List<Shape> areas = new ArrayList<>();
    for (int i = 0; i < nodes.getLength(); i++) {
      if (nodes.item(i) instanceof Element element) {
        final Shape shape = shape(element);
        if ("currentColor".equals(element.getAttribute("fill"))) {
          areas.add(lineAndInside(shape));
        } else {
          lines.add(shape);
        }
      }
    }
    if (lines.isEmpty() && areas.isEmpty()) {
      throw new IllegalArgumentException("An icon without shapes");
    }
    return new SvgIcon(
        List.copyOf(lines), List.copyOf(areas), lines.stream().filter(SvgIcon::isClosed).toList());
  }

  /** Whether the line ends where it starts, each part of it: it goes round an area. */
  private static boolean isClosed(final Shape line) {
    final double[] at = new double[6];
    double startX = 0;
    double startY = 0;
    double x = 0;
    double y = 0;
    boolean closed = true;
    for (final PathIterator parts = line.getPathIterator(null); !parts.isDone(); parts.next()) {
      final int kind = parts.currentSegment(at);
      if (kind == PathIterator.SEG_MOVETO) {
        closed &= Point2D.distance(startX, startY, x, y) < 0.01;
        startX = at[0];
        startY = at[1];
      }
      final int ends =
          switch (kind) {
            case PathIterator.SEG_CUBICTO -> 4;
            case PathIterator.SEG_QUADTO -> 2;
            default -> 0;
          };
      x = kind == PathIterator.SEG_CLOSE ? startX : at[ends];
      y = kind == PathIterator.SEG_CLOSE ? startY : at[ends + 1];
    }
    return closed && Point2D.distance(startX, startY, x, y) < 0.01;
  }

  private static Shape lineAndInside(final Shape shape) {
    final Area area = new Area(LINE.createStrokedShape(shape));
    area.add(new Area(shape));
    return area;
  }

  private static Shape shape(final Element element) {
    return switch (element.getTagName()) {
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
      default -> throw new IllegalArgumentException("Unknown element: " + element.getTagName());
    };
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

  /** Draws the icon {@code size} px wide and high at the origin, in the graphics' color. */
  void paint(final Graphics2D g, final double size) {
    paint(g, size, Optional.empty());
  }

  /**
   * Like {@link #paint(Graphics2D, double)}, what its closed lines go round filled in the color
   * under them, eg a rectangle that paints land, or of a brush its head alone.
   */
  void paintFilled(final Graphics2D g, final double size, final Color fill) {
    paint(g, size, Optional.of(fill));
  }

  private void paint(final Graphics2D g, final double size, final Optional<Color> fill) {
    final Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    // lines where the file has them, not moved to whole pixels
    g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    g2.scale(size / GRID, size / GRID);
    g2.setStroke(LINE);
    fill.ifPresent(
        color -> {
          g2.setColor(color);
          closed.forEach(g2::fill);
          g2.setColor(g.getColor());
        });
    lines.forEach(g2::draw);
    areas.forEach(g2::fill);
    g2.dispose();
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
