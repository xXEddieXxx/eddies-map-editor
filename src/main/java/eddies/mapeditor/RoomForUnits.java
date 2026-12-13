package eddies.mapeditor;

import games.strategy.triplea.ui.mapdata.MapData;
import java.awt.Dimension;
import java.util.List;
import java.util.OptionalInt;

/**
 * Resize map's "Room for 12 units of 48 × 48 px": which territories, sea zones too, have that
 * room, as Places › *Lay out unit places* would give it ({@link MapFiles#unitPlacesInside}), and
 * the size of the map at which {@value #SHARE} % of them have it. The layout is asked on the
 * outlines and centers as a resize would make them ({@link MapFiles#outlinesResized}), so the size
 * named is the one that gives the room; no picture is resized to find out.
 */
final class RoomForUnits {
  /** Of 100 territories, so many should have the room; the rest are the Gibraltars and Maltas. */
  static final int SHARE = 90;

  private RoomForUnits() {}

  /**
   * @param territories how many territories the map has
   * @param without those without the room at the map's size now, by name
   * @param percent the smallest size, in the dialog's steps, at which {@value #SHARE} % have the
   *     room; none when they have it now, or at no size up to the biggest
   */
  record Answer(int territories, List<String> without, OptionalInt percent) {
    Answer {
      without = List.copyOf(without);
    }

    /** Whether {@value #SHARE} % of the territories have the room now. */
    boolean isEnough() {
      return without.size() <= mayLack(territories);
    }
  }

  /** The room for so many units of this size, in pixels as the game draws them, now and resized. */
  static Answer of(final MapFiles files, final int units, final Dimension unit) {
    final int territories = files.polygons().size();
    final List<String> without = without(files, units, unit, 100);
    final int mayLack = mayLack(territories);
    int low = 100 / ResizeDialog.STEP + 1;
    int high = ResizeDialog.MAX_PERCENT / ResizeDialog.STEP;
    if (without.size() <= mayLack
        || without(files, units, unit, high * ResizeDialog.STEP).size() > mayLack) {
      return new Answer(territories, without, OptionalInt.empty());
    }
    // a bigger map has more room: the smallest size that is enough lies between
    while (low < high) {
      final int middle = (low + high) / 2;
      if (without(files, units, unit, middle * ResizeDialog.STEP).size() <= mayLack) {
        high = middle;
      } else {
        low = middle + 1;
      }
    }
    return new Answer(territories, without, OptionalInt.of(high * ResizeDialog.STEP));
  }

  /**
   * The territories that would not hold so many units of this size, each wholly inside, were the
   * map resized to the percent, sorted by name.
   */
  static List<String> without(
      final MapFiles files, final int units, final Dimension unit, final int percent) {
    // the outlines resized, not the units made smaller: the layout's gutter keeps its size
    final MapFiles sized =
        files
            .outlinesResized(percent / 100.0)
            .withProperty(MapData.PROPERTY_UNITS_WIDTH, String.valueOf(unit.width))
            .withProperty(MapData.PROPERTY_UNITS_HEIGHT, String.valueOf(unit.height))
            .withProperty(MapData.PROPERTY_UNITS_SCALE, "1");
    return sized.polygons().keySet().stream()
        .filter(
            territory ->
                sized.unitPlacesInside(MapFiles.UnitLayout.SQUEEZE, units, territory) < units)
        .sorted(String.CASE_INSENSITIVE_ORDER)
        .toList();
  }

  private static int mayLack(final int territories) {
    return territories * (100 - SHARE) / 100;
  }
}
