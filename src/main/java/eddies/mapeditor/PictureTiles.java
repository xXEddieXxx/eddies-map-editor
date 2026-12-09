package eddies.mapeditor;

import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import javax.annotation.Nullable;

/**
 * The map's held picture as one value per undo step, in tiles of {@link MapFiles#tileSize}: a
 * change copies only the tiles it touches and shares the others, so a step costs its tiles, not a
 * picture. The picture itself is held once and shows the value last {@link #show shown}, the
 * current step's; every value keeps its own pixels: the tiles it changed, and the first version of
 * a tile changed after it, which a later value keeps for the ones before it.
 */
final class PictureTiles {
  private final Shared shared;
  // the tiles this value has as they are in it, every tile changed before it was made
  private final Map<Point, BufferedImage> tiles;
  // the era it was made in: the first versions of the tiles changed after it lie there and after
  private final Era era;

  /** The picture held, which shows one value, and the newest era. */
  private static final class Shared {
    private final BufferedImage picture;
    private PictureTiles shown;
    private Era newest = new Era();

    private Shared(final BufferedImage picture) {
      this.picture = picture;
    }
  }

  /**
   * The first versions of the tiles first changed while it was the newest era, and the era after
   * it: a value reaches the eras from its own on, so the first versions go when the values made
   * before them are gone, eg undo steps forgotten.
   */
  private static final class Era {
    private final Map<Point, BufferedImage> firsts = new ConcurrentHashMap<>();
    private volatile @Nullable Era next;
  }

  private PictureTiles(final Shared shared, final Map<Point, BufferedImage> tiles, final Era era) {
    this.shared = shared;
    this.tiles = tiles;
    this.era = era;
  }

  /** The picture as it is now, as a value to change; the picture is not copied. */
  static PictureTiles of(final BufferedImage picture) {
    final Shared shared = new Shared(picture);
    final PictureTiles first = new PictureTiles(shared, Map.of(), shared.newest);
    shared.shown = first;
    return first;
  }

  /** The picture held, which shows the value last shown. */
  BufferedImage picture() {
    return shared.picture;
  }

  /**
   * This value's pixels in the area as a picture of its own (see-through beyond the picture), eg
   * to change and {@link #with put back}; on the thread that changes and shows the values, as a
   * tile never changed is read from the picture held.
   */
  BufferedImage region(final Rectangle area) {
    final BufferedImage part =
        new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_ARGB);
    final int size = MapFiles.tileSize();
    final Rectangle inside = area.intersection(bounds());
    if (inside.isEmpty()) {
      return part;
    }
    for (int column = inside.x / size; column <= (inside.x + inside.width - 1) / size; column++) {
      for (int row = inside.y / size; row <= (inside.y + inside.height - 1) / size; row++) {
        final Rectangle tile = tileBounds(column, row).intersection(inside);
        final int[] pixels = new int[tile.width * tile.height];
        final BufferedImage own = tileOf(new Point(column, row));
        if (own == null) {
          // a tile never changed: the picture's own pixels
          shared.picture.getRGB(tile.x, tile.y, tile.width, tile.height, pixels, 0, tile.width);
        } else {
          own.getRGB(
              tile.x - column * size,
              tile.y - row * size,
              tile.width,
              tile.height,
              pixels,
              0,
              tile.width);
        }
        part.setRGB(tile.x - area.x, tile.y - area.y, tile.width, tile.height, pixels, 0, tile.width);
      }
    }
    return part;
  }

  /**
   * This value with the part's pixels at the point, as they are, see-through ones too; only the
   * tiles with a pixel that changed are copied. This value itself when none changed.
   */
  PictureTiles with(final BufferedImage part, final Point at) {
    final int size = MapFiles.tileSize();
    final Rectangle inside =
        new Rectangle(at.x, at.y, part.getWidth(), part.getHeight()).intersection(bounds());
    if (inside.isEmpty()) {
      return this;
    }
    final Map<Point, BufferedImage> changed = new HashMap<>();
    final Map<Point, BufferedImage> firsts = new HashMap<>();
    for (int column = inside.x / size; column <= (inside.x + inside.width - 1) / size; column++) {
      for (int row = inside.y / size; row <= (inside.y + inside.height - 1) / size; row++) {
        final Point key = new Point(column, row);
        final Rectangle tile = tileBounds(column, row);
        final BufferedImage own = tileOf(key);
        final BufferedImage was = own == null ? copyOf(shared.picture, tile) : own;
        final int[] before = pixelsOf(was);
        final int[] after = before.clone();
        final Rectangle laid = tile.intersection(inside);
        final int[] from =
            part.getRGB(
                laid.x - at.x, laid.y - at.y, laid.width, laid.height, null, 0, laid.width);
        for (int y = 0; y < laid.height; y++) {
          System.arraycopy(
              from,
              y * laid.width,
              after,
              (laid.y - tile.y + y) * tile.width + laid.x - tile.x,
              laid.width);
        }
        if (!Arrays.equals(before, after)) {
          changed.put(key, tileOf(after, tile.width, tile.height));
          if (own == null) {
            firsts.put(key, was);
          }
        }
      }
    }
    if (changed.isEmpty()) {
      return this;
    }
    synchronized (shared) {
      // what this value reaches in eras goes into the new one, which reaches only its own era
      final Map<Point, BufferedImage> all = new HashMap<>();
      for (Era e = era; e != null; e = e.next) {
        e.firsts.forEach(all::putIfAbsent);
      }
      all.putAll(tiles);
      all.putAll(changed);
      if (!firsts.isEmpty()) {
        final Era next = new Era();
        shared.newest.firsts.putAll(firsts);
        shared.newest.next = next;
        shared.newest = next;
      }
      return new PictureTiles(shared, Map.copyOf(all), shared.newest);
    }
  }

  /**
   * Makes the picture held show this value: writes the tiles that differ from the value it showed;
   * on the thread that draws the picture. False when no tile had to be written.
   */
  boolean show() {
    final PictureTiles was = shared.shown;
    if (was == this) {
      return false;
    }
    boolean wrote = false;
    for (final Point key : touchedWith(was)) {
      final BufferedImage now = tileOf(key);
      if (now != null && now != was.tileOf(key)) {
        final int size = MapFiles.tileSize();
        shared.picture.setRGB(
            key.x * size,
            key.y * size,
            now.getWidth(),
            now.getHeight(),
            pixelsOf(now),
            0,
            now.getWidth());
        wrote = true;
      }
    }
    shared.shown = this;
    return wrote;
  }

  /**
   * The tiles, as (column, row), whose pixels differ in the other value of the same picture, eg the
   * one saved last.
   */
  Set<Point> differingTiles(final PictureTiles other) {
    final Set<Point> differing = new HashSet<>();
    for (final Point key : touchedWith(other)) {
      final BufferedImage mine = tileOf(key);
      final BufferedImage theirs = other.tileOf(key);
      if (mine != theirs
          && (mine == null || theirs == null || !Arrays.equals(pixelsOf(mine), pixelsOf(theirs)))) {
        differing.add(key);
      }
    }
    return differing;
  }

  /**
   * The tiles this value holds in memory, its own and the first versions it reaches, to count
   * against the undo steps' memory; the picture held is not among them.
   */
  Collection<BufferedImage> heldTiles() {
    final List<BufferedImage> held = new ArrayList<>(tiles.values());
    for (Era e = era; e != null; e = e.next) {
      e.firsts.forEach(
          (key, tile) -> {
            if (!tiles.containsKey(key)) {
              held.add(tile);
            }
          });
    }
    return held;
  }

  // a tile differs between two values only where one of them has its own: both reach the same
  // first version of every other changed tile
  private Set<Point> touchedWith(final PictureTiles other) {
    final Set<Point> keys = new HashSet<>(tiles.keySet());
    keys.addAll(other.tiles.keySet());
    return keys;
  }

  /** The tile as this value has it; null for one never changed, which the picture holds. */
  private @Nullable BufferedImage tileOf(final Point key) {
    final BufferedImage own = tiles.get(key);
    if (own != null) {
      return own;
    }
    for (Era e = era; e != null; e = e.next) {
      final BufferedImage first = e.firsts.get(key);
      if (first != null) {
        return first;
      }
    }
    return null;
  }

  private Rectangle bounds() {
    return new Rectangle(shared.picture.getWidth(), shared.picture.getHeight());
  }

  private Rectangle tileBounds(final int column, final int row) {
    final int size = MapFiles.tileSize();
    return new Rectangle(column * size, row * size, size, size).intersection(bounds());
  }

  private static BufferedImage copyOf(final BufferedImage picture, final Rectangle tile) {
    return tileOf(
        picture.getRGB(tile.x, tile.y, tile.width, tile.height, null, 0, tile.width),
        tile.width,
        tile.height);
  }

  private static BufferedImage tileOf(final int[] pixels, final int width, final int height) {
    final BufferedImage tile = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    System.arraycopy(pixels, 0, pixelsOf(tile), 0, pixels.length);
    return tile;
  }

  // a tile's own array, never handed out: tiles are not changed once made
  private static int[] pixelsOf(final BufferedImage tile) {
    return ((DataBufferInt) tile.getRaster().getDataBuffer()).getData();
  }
}
