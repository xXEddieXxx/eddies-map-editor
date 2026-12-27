package eddies.mapeditor;

import eddies.mapeditor.GeoData.Extent;
import eddies.mapeditor.GeoData.Feature;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * Draw's *A base map…* from an SVG file: every closed, filled shape (path, polygon, rect, circle,
 * ellipse; curves as short lines, the transforms of the shape and its groups applied) as one of
 * {@link GeoData}'s features, x as its longitude and −y as its latitude, so an area around them
 * all ({@link GeoData.FileRead#flat}) fitted without a projection puts the drawing on the sheet
 * as it is. What a base map does not read (use, CSS classes, text, pictures, clip paths) is
 * skipped; shapes without a fill, open ones, those that do not read and the drawing's background
 * are left out and counted.
 */
final class SvgData {
  /** What may name a shape, in the order *Names from* offers them. */
  static final List<String> NAME_KEYS = List.of("inkscape:label", "title", "id");

  /**
   * *Names from*'s last choice, which no file has: every shape apart, "Shape n", as a drawing
   * program's shapes have no names and share their layer's.
   */
  static final String EACH_SHAPE = "Each shape";

  // a curve's lines stay within the drawing's longer side by this part: under a pixel on any sheet
  private static final double FLATNESS = 1.0 / 10_000;
  // the room left around the drawing, of its longer side, so no coast lies on the sheet's edge
  private static final double MARGIN = 0.02;
  private static final Pattern TRANSFORM = Pattern.compile("(\\w+)\\s*\\(([^)]*)\\)");
  private static final Pattern BETWEEN_NUMBERS = Pattern.compile("[\\s,]+");

  private SvgData() {}

  /** A shape read: what names it, and its outline with its transforms applied. */
  private record Read(Map<String, String> names, Shape shape) {}

  /** A closed line of a shape: its points as x, y, x, y… and what they go round. */
  private record Ring(double[] points, Path2D path, Rectangle2D bounds) {
    double area() {
      return bounds.getWidth() * bounds.getHeight();
    }

    boolean holds(final Ring other) {
      return bounds.contains(other.bounds) && path.contains(other.points[0], other.points[1]);
    }
  }

  /** The file's shapes; IOException, in plain words, when it is no SVG or has none to draw. */
  static GeoData.FileRead parse(final InputStream svg) throws IOException {
    final Element root;
    try {
      root = newBuilder().parse(svg).getDocumentElement();
    } catch (final SAXException | ParserConfigurationException e) {
      throw new IOException("It does not read as SVG: " + e.getMessage(), e);
    }
    if (!"svg".equals(SvgShapes.tagOf(root))) {
      throw new IOException("It is no SVG file.");
    }
    final Reading reading = new Reading();
    reading.readChildren(root, new AffineTransform(), Map.of(), true);
    // about the drawing's size, from the curves' control points: enough for how fine they get
    final double flatness =
        FLATNESS
            * reading.shapes.stream()
                .map(read -> read.shape().getBounds2D())
                .mapToDouble(box -> Math.max(box.getWidth(), box.getHeight()))
                .max()
                .orElse(0);
    final List<List<Ring>> shapes =
        reading.shapes.stream().map(read -> rings(read.shape(), flatness)).toList();
    final Rectangle2D bounds =
        shapes.stream()
            .flatMap(List::stream)
            .map(Ring::bounds)
            .reduce(Rectangle2D::createUnion)
            .orElseGet(Rectangle2D.Double::new);
    final List<Feature> features = new ArrayList<>();
    int leftOut = reading.leftOut;
    for (int i = 0; i < shapes.size(); i++) {
      final List<Ring> rings = shapes.get(i);
      // a background stays in the bounds, so the drawing keeps the sea around it
      if (rings.isEmpty() || shapes.size() > 1 && isBackground(rings, bounds)) {
        leftOut++;
      } else {
        features.add(new Feature(reading.shapes.get(i).names(), polygons(rings)));
      }
    }
    if (features.isEmpty() || bounds.getWidth() <= 0 || bounds.getHeight() <= 0) {
      throw new IOException(
          "It has no closed, filled shape to draw"
              + (leftOut > 0
                  ? ": " + leftOut + " without a fill, open, not read or the background."
                  : "."));
    }
    final List<String> keys =
        Stream.concat(
                NAME_KEYS.stream()
                    .filter(key -> features.stream().anyMatch(f -> f.texts().containsKey(key))),
                Stream.of(EACH_SHAPE))
            .toList();
    final double margin = Math.max(bounds.getWidth(), bounds.getHeight()) * MARGIN;
    return new GeoData.FileRead(
        features,
        keys,
        // a name the shapes have themselves before one only a group has, eg an Inkscape layer's;
        // not one all shapes share, eg the id of a drawing program's one layer: each apart then
        keys.stream()
            .filter(reading.own::contains)
            .findFirst()
            .or(() -> keys.stream().findFirst())
            .filter(key -> features.size() == 1 || GeoData.countries(features, key).size() > 1)
            .or(() -> Optional.of(EACH_SHAPE)),
        Optional.of(
            new Extent(
                bounds.getMinX() - margin,
                bounds.getMaxX() + margin,
                -bounds.getMaxY() - margin,
                -bounds.getMinY() + margin)),
        leftOut);
  }

  /**
   * A parser for a file from the web: a DOCTYPE is read, as drawing programs write one, but
   * nothing outside the file, no DTD and no entity.
   */
  private static DocumentBuilder newBuilder() throws ParserConfigurationException {
    final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
    factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
    factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
    factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
    factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
    factory.setXIncludeAware(false);
    final DocumentBuilder builder = factory.newDocumentBuilder();
    builder.setEntityResolver((publicId, systemId) -> new InputSource(new StringReader("")));
    // a file that does not read is told in the dialog, not printed
    builder.setErrorHandler(new DefaultHandler());
    return builder;
  }

  /** The shapes of a file as its elements are read, and what was left out. */
  private static final class Reading {
    private final List<Read> shapes = new ArrayList<>();
    // the name keys a shape has itself, not from its group
    private final Set<String> own = new HashSet<>();
    private int leftOut;

    /**
     * @param above the transforms of the groups around the element
     * @param group the names of the groups around it, each key's from the nearest that has it
     * @param filledAbove whether the groups around it leave their shapes filled
     */
    private void readChildren(
        final Element parent,
        final AffineTransform above,
        final Map<String, String> group,
        final boolean filledAbove) {
      for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
        if (child instanceof Element element) {
          read(element, above, group, filledAbove);
        }
      }
    }

    private void read(
        final Element element,
        final AffineTransform above,
        final Map<String, String> group,
        final boolean filledAbove) {
      final String tag = SvgShapes.tagOf(element);
      final boolean isGroup = tag.equals("g") || tag.equals("a");
      final boolean isOpen = tag.equals("line") || tag.equals("polyline");
      final boolean isShape = List.of("path", "polygon", "rect", "circle", "ellipse").contains(tag);
      // use, text, image, defs, clipPath, style…: not read
      if (!isGroup && !isOpen && !isShape
          || styleOf(element, "display").filter("none"::equals).isPresent()) {
        return;
      }
      final boolean filled =
          styleOf(element, "fill").map(fill -> !fill.equals("none")).orElse(filledAbove);
      final Map<String, String> itsNames = namesOf(element);
      final Map<String, String> names = new LinkedHashMap<>(group);
      names.putAll(itsNames);
      try {
        final AffineTransform transform = transformed(above, element.getAttribute("transform"));
        if (isGroup) {
          readChildren(element, transform, names, filled);
          return;
        }
        final Shape shape = transform.createTransformedShape(SvgShapes.of(element));
        final Rectangle2D bounds = shape.getBounds2D();
        if (isOpen
            || !filled
            || !Double.isFinite(
                bounds.getMinX() + bounds.getMinY() + bounds.getMaxX() + bounds.getMaxY())) {
          leftOut++;
          return;
        }
        own.addAll(itsNames.keySet());
        final String numbered = "Shape " + (shapes.size() + 1);
        // a shape that neither has an id nor a group with one is a region of its own under id;
        // one in a group with an id is a part of it, eg an island of a country
        names.putIfAbsent("id", numbered);
        names.put(EACH_SHAPE, numbered);
        shapes.add(new Read(names, shape));
      } catch (final RuntimeException e) {
        // whatever a shape or its transform does wrong, it is left out, not the file refused
        leftOut++;
      }
    }
  }

  /**
   * inkscape:label (without a leading "#"), the title child's text and id, those the element has,
   * as plain text.
   */
  private static Map<String, String> namesOf(final Element element) {
    final Map<String, String> names = new LinkedHashMap<>();
    for (final String key : NAME_KEYS) {
      final String text = key.equals("title") ? titleOf(element) : element.getAttribute(key);
      // Inkscape's own label for an object without one is "#" and its id
      final boolean hash = key.equals("inkscape:label") && text.startsWith("#");
      final String name = GeoData.plain((hash ? text.substring(1) : text).replaceAll("\\s+", " "));
      if (!name.isEmpty()) {
        names.put(key, name);
      }
    }
    return names;
  }

  private static String titleOf(final Element element) {
    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
      if (child instanceof Element title && SvgShapes.tagOf(title).equals("title")) {
        return title.getTextContent();
      }
    }
    return "";
  }

  /**
   * Whether the shape is the drawing's background, eg its sea or page: one rectangle over four
   * fifths of the drawing's width and height. As a region it would make the whole sheet land.
   */
  private static boolean isBackground(final List<Ring> rings, final Rectangle2D drawing) {
    // four corners at least: a triangle's three are corners of its box too
    if (rings.size() != 1 || rings.getFirst().points().length < 8) {
      return false;
    }
    final Rectangle2D box = rings.getFirst().bounds();
    final double[] points = rings.getFirst().points();
    for (int i = 0; i + 1 < points.length; i += 2) {
      if (points[i] != box.getMinX() && points[i] != box.getMaxX()
          || points[i + 1] != box.getMinY() && points[i + 1] != box.getMaxY()) {
        return false;
      }
    }
    return box.getWidth() >= 0.8 * drawing.getWidth()
        && box.getHeight() >= 0.8 * drawing.getHeight();
  }

  /** A property as the element's style says it, else its attribute of that name; no CSS classes. */
  private static Optional<String> styleOf(final Element element, final String property) {
    for (final String declaration : element.getAttribute("style").split(";")) {
      final int colon = declaration.indexOf(':');
      if (colon > 0 && declaration.substring(0, colon).strip().equals(property)) {
        return Optional.of(declaration.substring(colon + 1).strip());
      }
    }
    return Optional.of(element.getAttribute(property).strip()).filter(value -> !value.isEmpty());
  }

  /**
   * The transform with the attribute's applied inside it: matrix, translate, scale, rotate, skewX
   * and skewY, one after another; anything else is refused, as it would put the shape elsewhere.
   */
  static AffineTransform transformed(final AffineTransform above, final String transform) {
    final AffineTransform at = new AffineTransform(above);
    final Matcher functions = TRANSFORM.matcher(transform);
    while (functions.find()) {
      final String name = functions.group(1);
      final double[] n =
          functions.group(2).strip().isEmpty()
              ? new double[0]
              : BETWEEN_NUMBERS
                  .splitAsStream(functions.group(2).strip())
                  .mapToDouble(Double::parseDouble)
                  .toArray();
      if (n.length < (name.equals("matrix") ? 6 : 1)) {
        throw new IllegalArgumentException("Numbers are missing in: " + transform);
      }
      switch (name) {
        case "matrix" -> at.concatenate(new AffineTransform(n));
        case "translate" -> at.translate(n[0], n.length > 1 ? n[1] : 0);
        case "scale" -> at.scale(n[0], n.length > 1 ? n[1] : n[0]);
        case "rotate" -> {
          if (n.length >= 3) {
            at.rotate(Math.toRadians(n[0]), n[1], n[2]);
          } else {
            at.rotate(Math.toRadians(n[0]));
          }
        }
        case "skewX" -> at.shear(Math.tan(Math.toRadians(n[0])), 0);
        case "skewY" -> at.shear(0, Math.tan(Math.toRadians(n[0])));
        default -> throw new IllegalArgumentException("Unknown transform: " + transform);
      }
    }
    return at;
  }

  /**
   * The shape's closed lines of 3 points or more, its curves as lines no further from them than
   * the flatness; a line that neither is closed nor ends where it starts is left out.
   */
  private static List<Ring> rings(final Shape shape, final double flatness) {
    final List<Ring> rings = new ArrayList<>();
    final List<double[]> points = new ArrayList<>();
    final double[] at = new double[6];
    for (final PathIterator parts = shape.getPathIterator(null, flatness); ; parts.next()) {
      final int kind = parts.isDone() ? PathIterator.SEG_MOVETO : parts.currentSegment(at);
      if (kind == PathIterator.SEG_CLOSE || kind == PathIterator.SEG_MOVETO) {
        ring(points, kind == PathIterator.SEG_CLOSE, flatness).ifPresent(rings::add);
        // a path that goes on after a close without a move starts anew where the ring did
        final Optional<double[]> start =
            points.stream().findFirst().filter(first -> kind == PathIterator.SEG_CLOSE);
        points.clear();
        start.ifPresent(points::add);
      }
      if (parts.isDone()) {
        return rings;
      }
      if (kind != PathIterator.SEG_CLOSE
          && (points.isEmpty()
              || points.getLast()[0] != at[0]
              || points.getLast()[1] != at[1])) {
        points.add(new double[] {at[0], at[1]});
      }
    }
  }

  private static Optional<Ring> ring(
      final List<double[]> line, final boolean closed, final double flatness) {
    final List<double[]> points = new ArrayList<>(line);
    final boolean endsAtStart =
        points.size() > 1
            && Math.hypot(
                    points.getFirst()[0] - points.getLast()[0],
                    points.getFirst()[1] - points.getLast()[1])
                <= flatness;
    if (endsAtStart) {
      points.removeLast();
    }
    if (points.size() < 3 || !closed && !endsAtStart) {
      return Optional.empty();
    }
    final double[] flat = new double[points.size() * 2];
    final Path2D path = new Path2D.Double();
    for (int i = 0; i < points.size(); i++) {
      flat[2 * i] = points.get(i)[0];
      flat[2 * i + 1] = points.get(i)[1];
      if (i == 0) {
        path.moveTo(flat[0], flat[1]);
      } else {
        path.lineTo(flat[2 * i], flat[2 * i + 1]);
      }
    }
    path.closePath();
    return Optional.of(new Ring(flat, path, path.getBounds2D()));
  }

  /**
   * The rings as polygons in longitude and latitude, each its outer ring and then its holes: a
   * ring inside an odd number of the shape's other rings is a hole of the smallest around it.
   */
  // shortcut: every shape is taken as fill-rule evenodd; a nonzero shape whose inner ring turns
  // as its outer one gets a hole there. Read the ring's turn once such a file shows up.
  private static List<List<double[]>> polygons(final List<Ring> rings) {
    final List<Ring> biggestFirst =
        rings.stream().sorted(Comparator.comparingDouble(Ring::area).reversed()).toList();
    final Map<Ring, List<double[]>> byOuter = new LinkedHashMap<>();
    for (int i = 0; i < biggestFirst.size(); i++) {
      final Ring ring = biggestFirst.get(i);
      final List<Ring> around =
          biggestFirst.subList(0, i).stream().filter(bigger -> bigger.holds(ring)).toList();
      final double[] lonLat = ring.points().clone();
      for (int y = 1; y < lonLat.length; y += 2) {
        lonLat[y] = -lonLat[y];
      }
      (around.size() % 2 == 0
              ? Optional.<List<double[]>>empty()
              : Optional.ofNullable(byOuter.get(around.getLast())))
          .ifPresentOrElse(
              outer -> outer.add(lonLat),
              () -> byOuter.put(ring, new ArrayList<>(List.of(lonLat))));
    }
    return List.copyOf(byOuter.values());
  }
}
