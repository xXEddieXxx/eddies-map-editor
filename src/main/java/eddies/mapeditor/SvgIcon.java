package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.PathIterator;
import java.awt.geom.Point2D;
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
 * no SVG renderer, so this reads the few elements Lucide draws with ({@link SvgShapes}) into
 * shapes on its grid of 24 and draws them as lines 2 wide with round ends: vectors when painted,
 * sharp at any scale.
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
        final Shape shape = SvgShapes.of(element);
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
}
