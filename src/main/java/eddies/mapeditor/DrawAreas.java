package eddies.mapeditor;

import eddies.mapeditor.MapFiles.NameHint;
import eddies.mapeditor.MapPicture.DetectedTerritory;
import eddies.mapeditor.MapPicture.Surface;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The territories Done would make of a drawing as it is now, so Draw shows them while lines are
 * drawn: the areas between the picture's lines and the coast, found, named and left out as Make
 * territories does it. Worked out of the map's files, never saved, no step.
 *
 * @param layer each pixel's area, the areas grown into the lines between them, with the name and
 *     side of each; the numbers are 1 to n
 * @param areas the areas in the order of their numbers
 * @param listed the numbers as a list shows them: land, then sea, each in reading order
 */
record DrawAreas(
    TerritoryLayer layer,
    List<Area> areas,
    List<Integer> listed,
    Found found,
    From from,
    boolean dividesSea) {

  /**
   * An area: how it is shown, its size, a point deep inside it, as Done's name point would be, and
   * the name point that names it, if any. Areas of one side named alike are one territory, as Done
   * makes it, eg an island joined to its mainland.
   *
   * @param numbered whether nothing names it, so its name is only a number
   * @param first the number of its territory's biggest area: its own unless it is joined to one
   */
  record Area(
      TerritoryLayer.Painted shown,
      int pixels,
      Point at,
      Optional<NameHint> hint,
      boolean numbered,
      int first) {

    /** Whether it is the area its territory is listed and named by: not a part joined to one. */
    boolean listed() {
      return first == shown.number();
    }
  }

  /** What takes long to find: the same until a line or the land changes. */
  record Found(
      List<DetectedTerritory> territories,
      TerritoryLayer numbers,
      int[] pixels,
      int[] sizes,
      Map<Integer, Point> points) {}

  /** What the areas were worked out of; the picture weakly, as undo may forget it. */
  record From(
      WeakReference<BufferedImage> picture,
      WeakReference<PictureTiles> tiles,
      Optional<BufferedImage> land,
      List<NameHint> hints,
      Map<String, List<Polygon>> polygons) {

    static From of(final MapFiles files) {
      return new From(
          new WeakReference<>(files.picture().orElse(null)),
          new WeakReference<>(files.pictureTiles().orElse(null)),
          files.land(),
          files.nameHints(),
          files.polygons());
    }

    // by identity, as each change makes new ones; a picture drawn in place has new tiles instead
    private boolean hasAreasOf(final MapFiles files) {
      return picture.get() == files.picture().orElse(null)
          && tiles.get() == files.pictureTiles().orElse(null)
          && land.equals(files.land())
          && polygons == files.polygons();
    }
  }

  /** Whether they are the files' areas and names. */
  boolean isOf(final MapFiles files) {
    return from.hasAreasOf(files) && from.hints().equals(files.nameHints());
  }

  /**
   * The areas of the files, whose picture and land are held; takes a second on a big picture, a
   * moment when only names changed since the areas before.
   */
  static DrawAreas of(
      final MapProject project, final MapFiles files, final Optional<DrawAreas> before) {
    final Optional<DrawAreas> same =
        before.filter(
            b ->
                b.from.hasAreasOf(files)
                    && b.keeping(b.from.hints()).equals(b.keeping(files.nameHints())));
    final Found found =
        same.map(DrawAreas::found)
            .orElseGet(() -> find(files.picture().orElseThrow(), files.known()));
    final List<DetectedTerritory> territories = found.territories();
    final Map<DetectedTerritory, Integer> numberOf = new IdentityHashMap<>();
    territories.forEach(t -> numberOf.put(t, numberOf.size() + 1));
    // as Done names them
    final Map<DetectedTerritory, NameHint> givers =
        RedrawDialog.givers(files.nameHints(), territories, files.polygons());
    final Map<DetectedTerritory, String> wanted = RedrawDialog.plainNames(givers);
    final RedrawDialog.Proposed names =
        RedrawDialog.proposed(project, wanted, territories, files.size().height);
    final List<TerritoryLayer.Painted> shown = new ArrayList<>();
    final List<Area> areas = new ArrayList<>();
    final Map<DetectedTerritory, DetectedTerritory> firstOf = new HashMap<>();
    names.parts().forEach((first, parts) -> parts.forEach(part -> firstOf.put(part, first)));
    for (final DetectedTerritory territory : territories) {
      final int number = numberOf.get(territory);
      final TerritoryLayer.Painted each =
          new TerritoryLayer.Painted(
              number, names.named().get(territory), territory.water() ? Surface.SEA : Surface.LAND);
      shown.add(each);
      areas.add(
          new Area(
              each,
              found.pixels()[number],
              found.points().get(number),
              Optional.ofNullable(givers.get(territory)),
              !wanted.containsKey(territory),
              numberOf.get(firstOf.getOrDefault(territory, territory))));
    }
    final List<Integer> listed =
        Stream.concat(names.land().stream(), names.sea().stream()).map(numberOf::get).toList();
    return new DrawAreas(
        new TerritoryLayer(found.numbers().pixels(), shown),
        areas,
        listed,
        found,
        From.of(files),
        // the same areas and land: divided as before, without looking again
        same.map(DrawAreas::dividesSea)
            .orElseGet(() -> dividedSea(found, files.land())));
  }

  /**
   * The names' points off the big areas of their side: those that keep a small area in a search
   * or would ({@link MapFiles#known}), so the areas are the same only while these are.
   */
  // shortcut: a lake's name inside a big sea area (no coast line between) is not counted,
  // compare the known points of areas with several once such drawings show wrong areas
  private Set<Point> keeping(final List<NameHint> hints) {
    final int least = layer.pixels().map(MapPicture::minArea).orElse(0);
    return hints.stream()
        .filter(
            h ->
                at(h.at())
                    // before it grew into its lines, as the search asks
                    .filter(
                        a ->
                            a.shown().surface() == h.surface()
                                && found.sizes()[a.shown().number()] >= least)
                    .isEmpty())
        .map(NameHint::at)
        .collect(Collectors.toSet());
  }

  /**
   * Whether the sea is divided into zones: one body of water, connected as water whatever lines
   * lie on it ({@link MapFiles#land}), holds two zones of at least a hundredth of the sheet
   * each. So a lake or an inland sea beside the ocean divides nothing, nor does a corner a short
   * line cuts off; a sea zone cut off the ocean does, and a grid of zones.
   */
  private static boolean dividedSea(final Found found, final Optional<BufferedImage> land) {
    final Optional<BufferedImage> numbers = found.numbers().pixels();
    if (numbers.isEmpty()
        || land.isEmpty()
        || land.get().getWidth() != numbers.get().getWidth()
        || land.get().getHeight() != numbers.get().getHeight()) {
      return false;
    }
    final int wide = numbers.get().getWidth();
    final int high = numbers.get().getHeight();
    final short[] zone =
        ((java.awt.image.DataBufferUShort) numbers.get().getRaster().getDataBuffer()).getData();
    final List<DetectedTerritory> territories = found.territories();
    // zones joined where they meet on water: each body's zones get one root
    final int[] body = new int[territories.size() + 1];
    for (int i = 0; i < body.length; i++) {
      body[i] = i;
    }
    final int[] row = new int[wide];
    final int[] below = new int[wide];
    land.get().getRaster().getSamples(0, 0, wide, 1, 0, row);
    for (int y = 0; y < high; y++) {
      if (y + 1 < high) {
        land.get().getRaster().getSamples(0, y + 1, wide, 1, 0, below);
      }
      for (int x = 0; x < wide; x++) {
        final int a = zone[y * wide + x] & 0xFFFF;
        if (a == 0 || row[x] != 0 || !territories.get(a - 1).water()) {
          continue;
        }
        if (x + 1 < wide && row[x + 1] == 0) {
          join(body, territories, a, zone[y * wide + x + 1] & 0xFFFF);
        }
        if (y + 1 < high && below[x] == 0) {
          join(body, territories, a, zone[(y + 1) * wide + x] & 0xFFFF);
        }
      }
      System.arraycopy(below, 0, row, 0, wide);
    }
    final long least = (long) wide * high / 100;
    final int[] zones = new int[body.length];
    for (int a = 1; a < body.length; a++) {
      if (territories.get(a - 1).water()
          && a < found.pixels().length
          && found.pixels()[a] >= least
          && ++zones[rootOf(body, a)] >= 2) {
        return true;
      }
    }
    return false;
  }

  private static void join(
      final int[] body, final List<DetectedTerritory> territories, final int a, final int b) {
    if (b != 0 && b != a && territories.get(b - 1).water()) {
      body[rootOf(body, a)] = rootOf(body, b);
    }
  }

  private static int rootOf(final int[] body, final int zone) {
    int root = zone;
    while (body[root] != root) {
      body[root] = body[body[root]];
      root = body[root];
    }
    return root;
  }

  /** The areas Done finds in the picture, each with its size and a point deep inside. */
  static Found find(final BufferedImage picture, final Collection<Point> known) {
    final MapPicture.Areas areas = MapPicture.areas(picture, known);
    final TerritoryLayer numbers = new TerritoryLayer(Optional.of(areas.numbers()), List.of());
    final Map<Integer, Point> points = new HashMap<>(numbers.deepestAbout());
    for (int i = 0; i < areas.territories().size(); i++) {
      final int number = i + 1;
      // a small or thin area may have none, or one beside it, or on the line around it
      if (numberAt(areas.numbers(), points.get(number)).filter(n -> n == number).isEmpty()
          || areas.territories().get(i).outlines().stream()
              .noneMatch(o -> o.contains(points.get(number)))) {
        points.put(number, areas.territories().get(i).center());
      }
    }
    return new Found(areas.territories(), numbers, numbers.counts(), areas.sizes(), points);
  }

  /** The area at the point of the map; empty on none, eg in a wide dark frame. */
  Optional<Area> at(final Point point) {
    return numberAt(layer.pixels().orElseThrow(), point).map(n -> areas.get(n - 1));
  }

  private static Optional<Integer> numberAt(final BufferedImage numbers, final Point at) {
    return Optional.ofNullable(at)
        .filter(new Rectangle(numbers.getWidth(), numbers.getHeight())::contains)
        .map(p -> numbers.getRaster().getSample(p.x, p.y, 0))
        .filter(n -> n > 0);
  }

  /** Every area of the area's territory, the listed one first: itself unless areas are joined. */
  List<Area> parts(final Area of) {
    final Area first = areas.get(of.first() - 1);
    return Stream.concat(
            Stream.of(first), areas.stream().filter(a -> a.first() == of.first() && a != first))
        .toList();
  }

  /** The pixels of the area's whole territory. */
  int pixels(final Area of) {
    return parts(of).stream().mapToInt(Area::pixels).sum();
  }

  /** How many territories the side has. */
  long count(final Surface side) {
    return areas.stream().filter(a -> a.shown().surface() == side && a.listed()).count();
  }

  /**
   * How many territories of the side have at least this part of the sheet, eg a thousandth: a
   * lake beside the sea is no second sea zone to speak of, an islet no second land.
   */
  long sized(final Surface side, final int part) {
    final long least =
        layer.pixels().map(p -> (long) p.getWidth() * p.getHeight() / part).orElse(0L);
    return areas.stream()
        .filter(a -> a.shown().surface() == side && a.listed())
        .filter(a -> pixels(a) >= least)
        .count();
  }

  /** How many territories of the side have a name, not just a number. */
  long named(final Surface side) {
    return areas.stream()
        .filter(a -> a.shown().surface() == side && a.listed() && !a.numbered())
        .count();
  }

  /**
   * The territories with a name, the biggest first, as the map shows their names: each once, in
   * its biggest area.
   */
  List<Area> toName() {
    return areas.stream()
        .filter(a -> !a.numbered() && a.listed())
        .sorted(Comparator.comparingInt(a -> -a.pixels()))
        .toList();
  }
}
