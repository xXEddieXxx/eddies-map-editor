package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.UIManager;

/**
 * The map maker's icons, drawn on a grid of 16 at any size: in the text's color for tools and
 * actions, in their own colors where the color is the point, eg the owners' fields. The tools
 * above the map are icons of the Lucide set ({@link #LUCIDE}, {@link SvgIcon}); should one not
 * read, its glyph drawn here stands in.
 */
record MakerIcon(Glyph glyph, int size, Optional<Color> fill) implements Icon {
  private static final List<Color> OWNER_COLORS =
      List.of(new Color(0xC0392B), new Color(0x2E86C1), new Color(0x28B463), new Color(0xD68910));
  private static final Color SEA = new Color(0x3E6A8A);
  private static final Color LAND = new Color(0x6E8B3D);
  private static final Color SUN = new Color(0xF1C40F);
  private static final Color GOLD = new Color(0xD4A017);

  // the stand-ins drawn on a grid of 20 with a line of 1.6 px; the other glyphs on 16 with 1.5
  private static final Set<Glyph> ON_GRID_OF_20 =
      EnumSet.of(
          Glyph.BRUSH,
          Glyph.BUCKET,
          Glyph.POLYLINE,
          Glyph.RECTANGLE,
          Glyph.CIRCLE,
          Glyph.POLYGON,
          Glyph.SHAPES,
          Glyph.ERASER,
          Glyph.MOVE_BORDERS,
          Glyph.JOIN,
          Glyph.PAINT,
          Glyph.NAMES);

  /** The map toolbar's icons of the Lucide set, by their file's name in resources icons/. */
  static final Map<Glyph, String> LUCIDE =
      Map.ofEntries(
          Map.entry(Glyph.BRUSH, "brush"),
          Map.entry(Glyph.BUCKET, "paint-bucket"),
          Map.entry(Glyph.POLYLINE, "spline"),
          Map.entry(Glyph.RECTANGLE, "rectangle-horizontal"),
          Map.entry(Glyph.CIRCLE, "ellipse"),
          Map.entry(Glyph.POLYGON, "pentagon"),
          Map.entry(Glyph.SHAPES, "shapes"),
          Map.entry(Glyph.ERASER, "eraser"),
          Map.entry(Glyph.MOVE_BORDERS, "separator-vertical"),
          Map.entry(Glyph.JOIN, "link"),
          Map.entry(Glyph.PAINT, "paint-roller"),
          Map.entry(Glyph.NAMES, "tag"),
          Map.entry(Glyph.PENCIL, "pencil"),
          Map.entry(Glyph.LAND, "mountain"),
          Map.entry(Glyph.SEA, "waves"),
          Map.entry(Glyph.SELECT, "mouse-pointer-2"),
          Map.entry(Glyph.PLACES, "map-pin"),
          Map.entry(Glyph.FIT, "maximize"));

  /** What an icon shows. */
  enum Glyph {
    OVERVIEW,
    NOTES,
    FILES,
    TERRITORIES,
    CONNECTIONS,
    NATIONS,
    OPTIONS,
    TURN_ORDER,
    UNITS,
    PICTURE,
    OWNERS,
    POLITICAL,
    VALUES,
    NEW_MAP,
    UNDO,
    REDO,
    VALIDATE,
    PLAYTEST,
    SAVE,
    MENU,
    RESOURCES,
    MAP_LOOK,
    TEXTS,
    ATTACHMENTS,
    PRODUCTION,
    POLITICS,
    TECHNOLOGY,
    SOUNDS,
    CANALS,
    EFFECTS,
    ACTIONS,
    TRIGGERS,
    OBJECTIVES,
    LOCK,
    UNLOCK,
    FREEHAND,
    POLYLINE,
    CIRCLE,
    RECTANGLE,
    POLYGON,
    BRUSH,
    BUCKET,
    LAND,
    SEA,
    SHAPES,
    SELECT,
    DECORATIONS,
    PENCIL,
    PLACES,
    ERASER,
    MOVE_BORDERS,
    JOIN,
    PAINT,
    NAMES,
    PUBLISH,
    DIE,
    FIT
  }

  MakerIcon(final Glyph glyph, final int size) {
    this(glyph, size, Optional.empty());
  }

  /**
   * The icon with what its closed lines go round filled in the color, eg a rectangle that paints
   * land, of a brush its head: only a Lucide icon, and not while its button is off.
   */
  MakerIcon filled(final Color color) {
    return new MakerIcon(glyph, size, Optional.of(color));
  }

  /** The icon at the size of the text around it. */
  static MakerIcon small(final Glyph glyph) {
    return new MakerIcon(glyph, 16);
  }

  @Override
  public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
    final Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g2.translate(x, y);
    final Color text = UIManager.getColor("Label.foreground");
    // painted without a component, eg into a picture, the icon is as if enabled
    final boolean enabled = c == null || c.isEnabled();
    final Color foreground = text != null || c == null ? text : c.getForeground();
    g2.setColor(enabled ? Optional.ofNullable(foreground).orElse(Color.DARK_GRAY) : Color.GRAY);
    // a chosen view or mode in the map's toolbar: in its text's color, also when only the icon shows
    if (enabled && c instanceof AbstractButton button && button.isSelected() && Theme.isMapTool(c)) {
      g2.setColor(Theme.mapToolSelectedTextColor(c));
    }
    Optional.ofNullable(LUCIDE.get(glyph))
        .flatMap(SvgIcon::of)
        .ifPresentOrElse(
            icon ->
                fill.filter(color -> enabled)
                    .ifPresentOrElse(
                        color -> icon.paintFilled(g2, size, color), () -> icon.paint(g2, size)),
            () -> paintDrawn(g2));
    g2.dispose();
  }

  private void paintDrawn(final Graphics2D g) {
    final boolean drawTool = ON_GRID_OF_20.contains(glyph);
    final double grid = drawTool ? 20 : 16;
    g.scale(size / grid, size / grid);
    g.setStroke(
        new BasicStroke(drawTool ? 1.6f : 1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    paint(g);
  }

  private void paint(final Graphics2D g) {
    switch (glyph) {
      case OVERVIEW -> {
        g.drawRoundRect(1, 1, 6, 6, 2, 2);
        g.drawRoundRect(9, 1, 6, 6, 2, 2);
        g.drawRoundRect(1, 9, 6, 6, 2, 2);
        g.drawRoundRect(9, 9, 6, 6, 2, 2);
      }
      case NOTES -> {
        g.drawRoundRect(2, 1, 12, 14, 2, 2);
        g.drawLine(5, 5, 11, 5);
        g.drawLine(5, 8, 11, 8);
        g.drawLine(5, 11, 9, 11);
      }
      case FILES -> {
        g.drawPolygon(
            new Polygon(new int[] {1, 6, 8, 15, 15, 1}, new int[] {3, 3, 5, 5, 14, 14}, 6));
      }
      case TERRITORIES ->
          g.drawPolygon(
              new Polygon(new int[] {2, 8, 14, 13, 9, 3}, new int[] {4, 1, 4, 11, 15, 12}, 6));
      case CONNECTIONS -> {
        g.drawLine(3, 12, 8, 4);
        g.drawLine(8, 4, 13, 12);
        g.drawLine(3, 12, 13, 12);
        g.fillOval(0, 9, 6, 6);
        g.fillOval(5, 1, 6, 6);
        g.fillOval(10, 9, 6, 6);
      }
      case NATIONS -> {
        g.drawLine(3, 1, 3, 15);
        g.fillPolygon(new Polygon(new int[] {4, 14, 11, 14, 4}, new int[] {2, 2, 5, 8, 8}, 5));
      }
      case OPTIONS -> {
        g.drawLine(2, 4, 14, 4);
        g.drawLine(2, 8, 14, 8);
        g.drawLine(2, 12, 14, 12);
        g.fillOval(4, 2, 4, 4);
        g.fillOval(9, 6, 4, 4);
        g.fillOval(5, 10, 4, 4);
      }
      case TURN_ORDER -> {
        g.drawArc(2, 2, 12, 12, 30, 280);
        g.fillPolygon(new Polygon(new int[] {12, 16, 11}, new int[] {1, 5, 6}, 3));
      }
      case UNITS -> {
        g.fillOval(5, 1, 6, 6);
        g.fillPolygon(new Polygon(new int[] {3, 13, 15, 1}, new int[] {8, 8, 15, 15}, 4));
      }
      case PICTURE -> {
        g.setColor(SEA);
        g.fillRoundRect(0, 1, 16, 14, 3, 3);
        g.setColor(LAND);
        g.fillPolygon(
            new Polygon(
                new int[] {0, 5, 9, 12, 16, 16, 0}, new int[] {13, 6, 10, 7, 12, 15, 15}, 7));
        g.setColor(SUN);
        g.fillOval(10, 3, 4, 4);
      }
      case OWNERS -> {
        for (int i = 0; i < OWNER_COLORS.size(); i++) {
          g.setColor(OWNER_COLORS.get(i));
          g.fillRoundRect(1 + (i % 2) * 8, 1 + (i / 2) * 8, 6, 6, 2, 2);
        }
      }
      case POLITICAL -> {
        // two sides facing each other
        g.setColor(OWNER_COLORS.get(1));
        g.fillPolygon(new Polygon(new int[] {1, 9, 7, 1}, new int[] {1, 1, 15, 15}, 4));
        g.setColor(OWNER_COLORS.getFirst());
        g.fillPolygon(new Polygon(new int[] {10, 15, 15, 8}, new int[] {1, 1, 15, 15}, 4));
      }
      case VALUES -> {
        g.setColor(GOLD);
        g.fillOval(1, 1, 14, 14);
        g.setColor(GOLD.darker());
        g.drawOval(4, 4, 8, 8);
      }
      case NEW_MAP -> {
        g.drawPolygon(new Polygon(new int[] {3, 10, 13, 13, 3}, new int[] {1, 1, 4, 15, 15}, 5));
        g.drawLine(8, 6, 8, 12);
        g.drawLine(5, 9, 11, 9);
      }
      case UNDO -> {
        g.drawArc(4, 4, 10, 10, 270, 200);
        g.fillPolygon(new Polygon(new int[] {1, 6, 6}, new int[] {7, 3, 11}, 3));
      }
      case REDO -> {
        g.drawArc(2, 4, 10, 10, 70, 200);
        g.fillPolygon(new Polygon(new int[] {15, 10, 10}, new int[] {7, 3, 11}, 3));
      }
      case VALIDATE -> {
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawPolyline(new int[] {2, 6, 14}, new int[] {8, 12, 3}, 3);
      }
      case PLAYTEST -> g.fillPolygon(new Polygon(new int[] {4, 14, 4}, new int[] {2, 8, 14}, 3));
      case SAVE -> {
        g.drawRoundRect(1, 1, 14, 14, 2, 2);
        g.fillRect(4, 1, 7, 5);
        g.drawRect(4, 9, 8, 6);
      }
      case PUBLISH -> {
        // an arrow up out of a tray
        g.drawLine(8, 2, 8, 10);
        g.drawPolyline(new int[] {4, 8, 12}, new int[] {6, 2, 6}, 3);
        g.drawPolyline(new int[] {2, 2, 14, 14}, new int[] {10, 14, 14, 10}, 4);
      }
      case MENU -> {
        g.drawLine(2, 4, 14, 4);
        g.drawLine(2, 8, 14, 8);
        g.drawLine(2, 12, 14, 12);
      }
      case RESOURCES -> {
        // an open book
        g.drawPolyline(new int[] {8, 4, 1, 1, 4, 8}, new int[] {4, 2, 2, 13, 13, 15}, 6);
        g.drawPolyline(new int[] {8, 12, 15, 15, 12, 8}, new int[] {4, 2, 2, 13, 13, 15}, 6);
        g.drawLine(8, 4, 8, 15);
      }
      case MAP_LOOK -> {
        // a painter's palette
        g.drawOval(1, 2, 14, 12);
        g.fillOval(4, 5, 3, 3);
        g.fillOval(8, 4, 3, 3);
        g.fillOval(10, 8, 3, 3);
      }
      case TEXTS -> {
        // a speech bubble
        g.drawRoundRect(1, 2, 14, 9, 3, 3);
        g.drawPolyline(new int[] {4, 4, 8}, new int[] {11, 15, 11}, 3);
        g.drawLine(4, 6, 12, 6);
      }
      case ATTACHMENTS -> {
        // a paper clip
        g.drawRoundRect(4, 1, 8, 14, 8, 8);
        g.drawLine(8, 5, 8, 11);
      }
      case PRODUCTION -> {
        // a factory
        g.drawPolyline(
            new int[] {1, 1, 6, 6, 11, 11, 15, 15, 1},
            new int[] {15, 7, 10, 7, 10, 7, 10, 15, 15},
            9);
        g.drawLine(13, 9, 13, 2);
      }
      case POLITICS -> {
        // two linked rings
        g.drawOval(1, 4, 8, 8);
        g.drawOval(7, 4, 8, 8);
      }
      case TECHNOLOGY -> {
        // a flask
        g.drawPolygon(
            new Polygon(new int[] {6, 10, 10, 15, 1, 6}, new int[] {1, 1, 6, 15, 15, 6}, 6));
        g.drawLine(4, 10, 12, 10);
      }
      case SOUNDS -> {
        // a speaker with a sound wave
        g.drawPolygon(new Polygon(new int[] {1, 5, 9, 9, 5, 1}, new int[] {6, 6, 2, 14, 10, 10}, 6));
        g.drawArc(8, 4, 6, 8, -60, 120);
      }
      case CANALS -> {
        // two banks with a waterway between them
        g.drawPolyline(new int[] {1, 6, 6, 1}, new int[] {2, 2, 14, 14}, 4);
        g.drawPolyline(new int[] {15, 10, 10, 15}, new int[] {2, 2, 14, 14}, 4);
        g.drawLine(8, 4, 8, 6);
        g.drawLine(8, 10, 8, 12);
      }
      case EFFECTS -> {
        // a tree on a hill
        g.drawArc(1, 10, 14, 10, 0, 180);
        g.fillPolygon(new Polygon(new int[] {8, 12, 4}, new int[] {1, 9, 9}, 3));
      }
      case ACTIONS -> {
        // a hand pressing a button
        g.drawRoundRect(2, 9, 12, 5, 2, 2);
        g.drawLine(8, 2, 8, 9);
        g.drawLine(5, 5, 8, 2);
        g.drawLine(11, 5, 8, 2);
      }
      case TRIGGERS -> {
        // a lightning bolt
        g.drawPolygon(
            new Polygon(new int[] {9, 3, 8, 6, 13, 8}, new int[] {1, 9, 9, 15, 6, 6}, 6));
      }
      case OBJECTIVES -> {
        // a flag on its pole
        g.drawLine(4, 1, 4, 15);
        g.drawPolygon(new Polygon(new int[] {4, 13, 4}, new int[] {2, 5, 8}, 3));
      }
      case LOCK -> {
        // a padlock, its shackle closed
        g.drawArc(5, 2, 6, 8, 0, 180);
        g.drawLine(5, 6, 5, 8);
        g.drawLine(11, 6, 11, 8);
        g.fillRoundRect(3, 8, 10, 7, 2, 2);
      }
      case UNLOCK -> {
        // a padlock, its shackle open to the right
        g.drawArc(8, 1, 6, 8, 0, 180);
        g.drawLine(8, 5, 8, 8);
        g.drawLine(14, 5, 14, 6);
        g.fillRoundRect(1, 8, 10, 7, 2, 2);
      }
      case FREEHAND -> {
        final Path2D curve = new Path2D.Double();
        curve.moveTo(2, 12);
        curve.curveTo(5, 2, 9, 15, 14, 4);
        g.draw(curve);
      }
      case POLYLINE -> {
        // a line clicked point by point
        g.draw(line(3.5, 15, 8.5, 5, 12.5, 13.5, 16.5, 5.5));
        dots(g, 1.8, 3.5, 15, 8.5, 5, 12.5, 13.5, 16.5, 5.5);
      }
      case CIRCLE -> g.draw(new Ellipse2D.Double(2.5, 4.5, 15, 11));
      case RECTANGLE -> g.draw(new RoundRectangle2D.Double(2.5, 4.5, 15, 11, 3, 3));
      case POLYGON -> {
        // a closed outline, a point at each corner clicked
        g.draw(closed(3.5, 6.5, 11.5, 3, 17, 9.5, 12.5, 17, 4, 14.5));
        dots(g, 1.8, 3.5, 6.5, 11.5, 3, 17, 9.5, 12.5, 17, 4, 14.5);
      }
      case BRUSH -> {
        // a paint brush, its handle up right, and the stroke its tip paints
        final Path2D head = new Path2D.Double();
        head.moveTo(9.25, 7.65);
        head.lineTo(12.35, 10.75);
        head.curveTo(13.2, 13.6, 9, 15.8, 4.2, 15.8);
        head.curveTo(6.4, 14, 5.6, 9.6, 9.25, 7.65);
        head.closePath();
        g.fill(head);
        final Path2D stroke = new Path2D.Double();
        stroke.moveTo(6.5, 17.5);
        stroke.curveTo(10, 17.8, 12, 15.8, 17, 17);
        g.draw(stroke);
        g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(line(17, 3, 12.6, 7.4));
      }
      case BUCKET -> {
        // a pail tipped over, its rim up right, the paint in it and a drop
        final Path2D pail = new Path2D.Double();
        pail.moveTo(9, 2.5);
        pail.lineTo(16, 9.5);
        pail.lineTo(10.5, 15);
        pail.quadTo(9, 16.5, 7.5, 15);
        pail.lineTo(3.5, 11);
        pail.quadTo(2, 9.5, 3.5, 8);
        pail.closePath();
        g.draw(pail);
        final Path2D paint = new Path2D.Double();
        paint.moveTo(3.5, 11);
        paint.lineTo(14.5, 11);
        paint.lineTo(10.5, 15);
        paint.quadTo(9, 16.5, 7.5, 15);
        paint.closePath();
        g.fill(paint);
        g.draw(paint);
        final Path2D drop = new Path2D.Double();
        drop.moveTo(16.4, 12.5);
        drop.curveTo(17.4, 14.3, 18.1, 15.2, 18.1, 16.2);
        drop.curveTo(18.1, 17.3, 17.3, 18, 16.4, 18);
        drop.curveTo(15.5, 18, 14.7, 17.3, 14.7, 16.2);
        drop.curveTo(14.7, 15.2, 15.4, 14.3, 16.4, 12.5);
        g.fill(drop);
      }
      case LAND ->
          // two hills on the ground
          g.drawPolyline(
              new int[] {1, 5, 8, 10, 12, 15}, new int[] {13, 5, 11, 8, 10, 13}, 6);
      case SHAPES ->
          // a hexagon, one of the regular shapes a click stamps
          g.draw(closed(17.5, 10, 13.75, 16.5, 6.25, 16.5, 2.5, 10, 6.25, 3.5, 13.75, 3.5));
      case SEA -> {
        // three waves
        for (final int y : new int[] {4, 8, 12}) {
          final Path2D wave = new Path2D.Double();
          wave.moveTo(1, y);
          wave.curveTo(3, y - 2, 5, y - 2, 6, y);
          wave.curveTo(7, y + 2, 9, y + 2, 10, y);
          wave.curveTo(11, y - 2, 13, y - 2, 15, y);
          g.draw(wave);
        }
      }
      case SELECT ->
          // a mouse pointer
          g.drawPolygon(
              new Polygon(
                  new int[] {3, 3, 6, 9, 11, 8, 13}, new int[] {1, 14, 11, 15, 14, 10, 10}, 7));
      case DECORATIONS -> {
        // a picture with a hill and the sun
        g.drawRoundRect(1, 2, 14, 12, 2, 2);
        g.drawPolyline(new int[] {1, 6, 9, 11, 15}, new int[] {13, 7, 10, 8, 12}, 5);
        g.fillOval(10, 4, 3, 3);
      }
      case PENCIL -> {
        // a pencil drawing down left
        g.drawPolygon(new Polygon(new int[] {11, 15, 5, 1}, new int[] {1, 5, 15, 11}, 4));
        g.drawLine(9, 3, 13, 7);
        g.fillPolygon(new Polygon(new int[] {1, 5, 1}, new int[] {11, 15, 15}, 3));
      }
      case PLACES -> {
        // a map pin: a drop with its point down, a hole in its head
        final Path2D pin = new Path2D.Double();
        pin.moveTo(8, 15);
        pin.curveTo(4, 10, 3, 8, 3, 6);
        pin.curveTo(3, -0.5, 13, -0.5, 13, 6);
        pin.curveTo(13, 8, 12, 10, 8, 15);
        pin.closePath();
        g.draw(pin);
        g.fillOval(6, 4, 4, 4);
      }
      case ERASER -> {
        // a slanted rubber on the line it stands on, its sleeve's edge across it
        g.draw(closed(12.5, 2.5, 17.5, 7.5, 8, 17, 3, 12));
        g.draw(line(7.3, 7.7, 12.3, 12.7));
        g.draw(line(8, 17, 17.5, 17));
      }
      case MOVE_BORDERS -> {
        // a border bent to the right by the arrow that pushes it
        final Path2D border = new Path2D.Double();
        border.moveTo(8, 2.5);
        border.curveTo(8, 7, 15.5, 5.5, 15.5, 10);
        border.curveTo(15.5, 14.5, 8, 13, 8, 17.5);
        g.draw(border);
        g.draw(line(2.5, 10, 10.5, 10));
        g.draw(line(8, 7.5, 10.5, 10, 8, 12.5));
      }
      case PAINT -> {
        // a paint roller: its roll, its bent arm, its handle
        g.drawRoundRect(2, 2, 13, 5, 2, 2);
        g.draw(line(15, 4.5, 18, 4.5, 18, 9.5, 10, 9.5, 10, 13));
        g.drawRoundRect(8, 13, 4, 5, 1, 1);
      }
      case JOIN -> {
        // two rings that hold each other
        g.draw(new java.awt.geom.Ellipse2D.Double(2.5, 6, 9, 9));
        g.draw(new java.awt.geom.Ellipse2D.Double(8.5, 6, 9, 9));
      }
      case NAMES -> {
        // a name tag with its hole
        g.draw(closed(3, 3, 10, 3, 17.5, 10.5, 10.5, 17.5, 3, 10));
        dots(g, 1.4, 6.8, 6.8);
      }
      case DIE -> {
        // a die showing three: the map as it plays
        g.drawRoundRect(2, 2, 12, 12, 4, 4);
        g.fillOval(4, 4, 2, 2);
        g.fillOval(7, 7, 2, 2);
        g.fillOval(10, 10, 2, 2);
      }
      case FIT -> {
        // four corners pointing out
        g.drawPolyline(new int[] {1, 1, 5}, new int[] {5, 1, 1}, 3);
        g.drawPolyline(new int[] {11, 15, 15}, new int[] {1, 1, 5}, 3);
        g.drawPolyline(new int[] {15, 15, 11}, new int[] {11, 15, 15}, 3);
        g.drawPolyline(new int[] {5, 1, 1}, new int[] {15, 15, 11}, 3);
        g.drawRect(5, 5, 6, 6);
      }
      default -> throw new IllegalStateException("Unknown icon: " + glyph);
    }
  }

  // a line through the points, x and y in turn
  private static Path2D line(final double... xy) {
    final Path2D line = new Path2D.Double();
    line.moveTo(xy[0], xy[1]);
    for (int i = 2; i < xy.length; i += 2) {
      line.lineTo(xy[i], xy[i + 1]);
    }
    return line;
  }

  private static Path2D closed(final double... xy) {
    final Path2D outline = line(xy);
    outline.closePath();
    return outline;
  }

  // a filled dot of the radius at each point, eg a line's clicked points
  private static void dots(final Graphics2D g, final double radius, final double... xy) {
    for (int i = 0; i < xy.length; i += 2) {
      g.fill(
          new Ellipse2D.Double(xy[i] - radius, xy[i + 1] - radius, 2 * radius, 2 * radius));
    }
  }

  @Override
  public int getIconWidth() {
    return size;
  }

  @Override
  public int getIconHeight() {
    return size;
  }
}
