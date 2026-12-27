package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.List;
import lombok.experimental.UtilityClass;

/**
 * Map look's makers beside {@link PuPictures}: simple pictures of the dice, the markers and the
 * territories' names, so a map has a look of its own without a drawing program.
 */
@UtilityClass
class MarkerPictures {
  /** The die's size the game draws its own in; a map's pictures are shown as they are. */
  static final int DIE_SIZE = 32;

  /** What a marker's picture shows. */
  enum Sign {
    /** A star, eg a victory city. */
    STAR,
    /** A ring with a bar across, eg a blockade zone. */
    BARRED,
    /** A disc with a cross, eg units that cannot withdraw. */
    CROSS,
    /** An arrow whose tip is the picture's top left, the mouse pointer. */
    ARROW,
    /** A disc with "!". */
    ERROR,
    /** A triangle with "!". */
    WARNING
  }

  /** The sign in the color, the picture's width and height the size. */
  static BufferedImage sign(final Sign sign, final Color color, final int size) {
    final BufferedImage picture = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = smooth(picture);
    final float line = Math.max(1.5f, size / 8f);
    final double in = size - line;
    final Color onIt = readableOn(color);
    g.setColor(color);
    g.setStroke(new BasicStroke(line, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    switch (sign) {
      case STAR -> {
        g.fill(star(size));
        g.setColor(color.darker());
        g.setStroke(new BasicStroke(Math.max(1, size / 20f)));
        g.draw(star(size));
      }
      case BARRED -> {
        g.draw(new Ellipse2D.Double(line / 2, line / 2, in, in));
        g.draw(new Line2D.Double(size * 0.22, size * 0.22, size * 0.78, size * 0.78));
      }
      case CROSS -> {
        g.fill(new Ellipse2D.Double(0, 0, size, size));
        g.setColor(onIt);
        g.draw(new Line2D.Double(size * 0.32, size * 0.32, size * 0.68, size * 0.68));
        g.draw(new Line2D.Double(size * 0.68, size * 0.32, size * 0.32, size * 0.68));
      }
      case ARROW -> {
        final Path2D arrow = new Path2D.Double();
        arrow.moveTo(0, 0);
        arrow.lineTo(0, size * 0.8);
        arrow.lineTo(size * 0.22, size * 0.6);
        arrow.lineTo(size * 0.4, size * 0.97);
        arrow.lineTo(size * 0.53, size * 0.9);
        arrow.lineTo(size * 0.36, size * 0.55);
        arrow.lineTo(size * 0.62, size * 0.55);
        arrow.closePath();
        g.fill(arrow);
        // a rim in the other tone, so the pointer shows on light and on dark land
        g.setColor(onIt);
        g.setStroke(new BasicStroke(Math.max(1, size / 24f)));
        g.draw(arrow);
      }
      case ERROR -> {
        g.fill(new Ellipse2D.Double(0, 0, size, size));
        mark(g, onIt, size, size * 0.5);
      }
      case WARNING -> {
        final Path2D triangle = new Path2D.Double();
        triangle.moveTo(size / 2.0, line / 2);
        triangle.lineTo(size - line / 2, size - line / 2);
        triangle.lineTo(line / 2, size - line / 2);
        triangle.closePath();
        g.fill(triangle);
        g.draw(triangle);
        mark(g, onIt, size, size * 0.6);
      }
    }
    g.dispose();
    return picture;
  }

  private static Path2D star(final int size) {
    final Path2D star = new Path2D.Double();
    final double middle = size / 2.0;
    for (int i = 0; i < 10; i++) {
      final double radius = (i % 2 == 0 ? 0.48 : 0.2) * size;
      final double angle = -Math.PI / 2 + i * Math.PI / 5;
      final double x = middle + radius * Math.cos(angle);
      final double y = middle + radius * Math.sin(angle) + size * 0.03;
      if (i == 0) {
        star.moveTo(x, y);
      } else {
        star.lineTo(x, y);
      }
    }
    star.closePath();
    return star;
  }

  // "!" with its middle at this height
  private static void mark(
      final Graphics2D g, final Color color, final int size, final double middle) {
    final String text = "!";
    final Font font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size * 0.62f);
    final Rectangle2D box =
        font.createGlyphVector(g.getFontRenderContext(), text).getVisualBounds();
    g.setFont(font);
    g.setColor(color);
    g.drawString(
        text,
        (float) ((size - box.getWidth()) / 2 - box.getX()),
        (float) (middle - box.getHeight() / 2 - box.getY()));
  }

  /**
   * A die's side in the color: its pips up to six, as the game's own dice, a number beyond; the
   * pips dark or light, whichever reads on the color.
   */
  static BufferedImage die(final int side, final Color color, final int size) {
    final BufferedImage picture = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = smooth(picture);
    final float rim = Math.max(1, size / 16f);
    final RoundRectangle2D body =
        new RoundRectangle2D.Double(
            rim / 2, rim / 2, size - rim, size - rim, size / 4.0, size / 4.0);
    g.setColor(color);
    g.fill(body);
    g.setColor(color.darker());
    g.setStroke(new BasicStroke(rim));
    g.draw(body);
    g.setColor(readableOn(color));
    if (side < 1 || side > PIPS.size()) {
      final String text = String.valueOf(side);
      Font font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont(size * 0.6f);
      Rectangle2D box = font.createGlyphVector(g.getFontRenderContext(), text).getVisualBounds();
      // a number of several digits as wide as the die has room
      font = font.deriveFont((float) (font.getSize2D() * Math.min(1, size * 0.7 / box.getWidth())));
      box = font.createGlyphVector(g.getFontRenderContext(), text).getVisualBounds();
      g.setFont(font);
      g.drawString(
          text,
          (float) ((size - box.getWidth()) / 2 - box.getX()),
          (float) ((size - box.getHeight()) / 2 - box.getY()));
    } else {
      final double pip = size / 5.5;
      for (final int at : PIPS.get(side - 1)) {
        g.fill(
            new Ellipse2D.Double(
                size * (0.27 + 0.23 * (at % 3)) - pip / 2,
                size * (0.27 + 0.23 * (at / 3)) - pip / 2,
                pip,
                pip));
      }
    }
    g.dispose();
    return picture;
  }

  /**
   * The die of a file as the game names them, {@code 3.png}, {@code 3_hit.png}, {@code
   * 3_ignored.png}: its side in the first, second or third color.
   */
  static BufferedImage dieOf(final String file, final Color[] colors, final int size) {
    final String side = file.substring(0, file.indexOf(file.contains("_") ? '_' : '.'));
    return die(
        Integer.parseInt(side),
        colors[file.contains("_hit") ? 1 : file.contains("_ignored") ? 2 : 0],
        size);
  }

  // a side's pips as cells of a 3 x 3 grid, counted by row
  private static final List<List<Integer>> PIPS =
      List.of(
          List.of(4),
          List.of(0, 8),
          List.of(0, 4, 8),
          List.of(0, 2, 6, 8),
          List.of(0, 2, 4, 6, 8),
          List.of(0, 2, 3, 5, 6, 8));

  /** A territory's name as a picture: bold letters of this height in pixels, nothing around. */
  static BufferedImage name(final String text, final Color color, final int size) {
    final Font font = new Font(Font.SANS_SERIF, Font.BOLD, 1).deriveFont((float) size);
    final Graphics2D measure = smooth(new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB));
    final Rectangle2D box =
        font.createGlyphVector(measure.getFontRenderContext(), text).getVisualBounds();
    measure.dispose();
    final BufferedImage picture =
        new BufferedImage(
            (int) Math.ceil(box.getWidth()) + 2,
            (int) Math.ceil(box.getHeight()) + 2,
            BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = smooth(picture);
    g.setFont(font);
    g.setColor(color);
    g.drawString(text, (float) (1 - box.getX()), (float) (1 - box.getY()));
    g.dispose();
    return picture;
  }

  private static Graphics2D smooth(final BufferedImage picture) {
    final Graphics2D g = picture.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    return g;
  }

  /** Dark on a light color, white on a dark one. */
  static Color readableOn(final Color color) {
    final int light =
        (color.getRed() * 299 + color.getGreen() * 587 + color.getBlue() * 114) / 1000;
    return light > 140 ? new Color(0x202020) : Color.WHITE;
  }
}
