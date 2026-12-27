package eddies.mapeditor;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import lombok.experimental.UtilityClass;

/**
 * Map look's PU look: draws the pictures the game shows for a territory's PUs, {@code
 * PUs/<value>.png}, so a map maker needs no drawing program for them.
 */
@UtilityClass
class PuPictures {
  static final String FOLDER = "PUs";

  /** What stands behind the number. */
  enum Kind {
    COIN("Coin"),
    BOX("Box"),
    NUMBER("Number alone");

    private final String title;

    Kind(final String title) {
      this.title = title;
    }

    @Override
    public String toString() {
      return title;
    }
  }

  /**
   * @param fill the coin's or box's color; a number alone has none
   * @param size the picture's width and height in pixels
   */
  record Style(Kind kind, Color fill, Color number, int size) {
    static final Style FIRST = new Style(Kind.COIN, new Color(0xE8C24A), new Color(0x2B2B2B), 28);
  }

  /** The picture of the value: its number in the middle, on the coin or box if the style has one. */
  static BufferedImage draw(final Style style, final int value) {
    final int size = style.size();
    final BufferedImage picture = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = picture.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    final float rim = Math.max(1, size / 14f);
    final double inside = size - rim;
    final Optional<Shape> back =
        switch (style.kind()) {
          case COIN -> Optional.of(new Ellipse2D.Double(rim / 2, rim / 2, inside, inside));
          case BOX ->
              Optional.of(
                  new RoundRectangle2D.Double(
                      rim / 2, rim / 2, inside, inside, size / 4.0, size / 4.0));
          case NUMBER -> Optional.empty();
        };
    back.ifPresent(
        shape -> {
          g.setColor(style.fill());
          g.fill(shape);
          g.setColor(style.fill().darker());
          g.setStroke(new BasicStroke(rim));
          g.draw(shape);
        });
    final String text = String.valueOf(value);
    // as big as fits: two digits take the width, one the height
    Font font = new Font(Font.SANS_SERIF, Font.BOLD, size);
    final double room = (back.isEmpty() ? 1 : 0.7) * size;
    final FontMetrics full = g.getFontMetrics(font);
    final double scale =
        Math.min(room / Math.max(1, full.stringWidth(text)), room / Math.max(1, full.getAscent()));
    font = font.deriveFont((float) (size * scale));
    g.setFont(font);
    g.setColor(style.number());
    // by the digits' own outline, not the font's line: a number sits in the middle of a coin
    final Rectangle2D box =
        font.createGlyphVector(g.getFontRenderContext(), text).getVisualBounds();
    g.drawString(
        text,
        (float) ((size - box.getWidth()) / 2 - box.getX()),
        (float) ((size - box.getHeight()) / 2 - box.getY()));
    g.dispose();
    return picture;
  }

  /**
   * Writes the pictures of the values into the map's PUs folder; one there keeps its first version
   * as a backup, as every picture the editor writes.
   */
  static void write(final Path mapFolder, final Style style, final List<Integer> values)
      throws IOException {
    for (final int value : values) {
      MapFolder.writePicture(draw(style, value), mapFolder.resolve(FOLDER).resolve(value + ".png"));
    }
  }
}
