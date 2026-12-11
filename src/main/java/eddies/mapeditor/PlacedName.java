package eddies.mapeditor;

import java.awt.FontMetrics;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A name as it shows over the map at a readable size: where its text starts on its baseline, and
 * its box, which holds the gap kept around it. Draw's names and the map's territory names when
 * zoomed out are placed so ({@link #place}).
 */
record PlacedName(String name, float x, float y, Rectangle2D.Float box) {
  // how much wider or higher than its area a name may be to show there
  private static final double ROOM = 1.5;

  /**
   * A name to place: its text, its middle and, where it must fit one, the bounds of its area, all
   * in the units the names are drawn in.
   */
  record Wanted(String name, double x, double y, Optional<Rectangle2D> area) {}

  /**
   * The names that show, each around its middle, taken in the order given, eg the biggest
   * territories first: a name whose box would overlap one before it is left out, so names never
   * lie over each other, and one much wider or higher than its area too, eg an island's, as it
   * would lie over its neighbours. Zoomed in, the areas are bigger beside the letters, and more
   * show.
   *
   * @param gap the room kept around a name
   * @param halo how far a name's light edge reaches beyond its letters, eg 0 without one
   */
  static List<PlacedName> place(
      final List<Wanted> inOrder, final FontMetrics metrics, final float gap, final float halo) {
    final List<PlacedName> placed = new ArrayList<>();
    final float high = metrics.getAscent() + metrics.getDescent() + halo + 2 * gap;
    // by the row their box starts in, a box high: only the rows beside are looked at
    final Map<Integer, List<PlacedName>> rows = new HashMap<>();
    for (final Wanted each : inOrder) {
      final int wide = metrics.stringWidth(each.name());
      if (each.area()
          .filter(
              a -> wide > ROOM * a.getWidth() || metrics.getAscent() > ROOM * a.getHeight())
          .isPresent()) {
        continue;
      }
      final float x = (float) (each.x() - wide / 2.0);
      final float y = (float) (each.y() + metrics.getAscent() / 2.0);
      final Rectangle2D.Float box =
          new Rectangle2D.Float(
              x - gap, y - metrics.getAscent() - gap, wide + halo + 2 * gap, high);
      final int row = (int) Math.floor(box.y / high);
      boolean free = true;
      for (int near = row - 1; near <= row + 1 && free; near++) {
        free =
            rows.getOrDefault(near, List.of()).stream()
                .noneMatch(other -> other.box().intersects(box));
      }
      if (free) {
        final PlacedName shown = new PlacedName(each.name(), x, y, box);
        rows.computeIfAbsent(row, r -> new ArrayList<>()).add(shown);
        placed.add(shown);
      }
    }
    return placed;
  }
}
