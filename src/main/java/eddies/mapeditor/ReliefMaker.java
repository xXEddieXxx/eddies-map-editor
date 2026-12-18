package eddies.mapeditor;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.IndexColorModel;
import java.util.BitSet;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntBinaryOperator;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * A relief made from the territories' outlines, for a map maker without a paint program: a dark
 * line and a soft shadow along the coasts, wave lines in the sea beside them, and land raised a
 * little at its borders with light from the top left; see-through everywhere else, as the game
 * draws the relief over the map. A sea zone inside a land territory's outline, eg a lake, has the
 * picture's water under all that, as the game fills the land's whole outline in its owner's color.
 * A territory with a texture ({@link Textures}) has it under all
 * that, so its borders stay, at the texture's own alpha: its see-through parts add nothing. Terrain
 * painted in Draw lies over the territories' textures, alike; a look's own border line over those;
 * Draw's labels and pictures over all.
 */
final class ReliefMaker {
  /** What the relief has besides the coasts and the raised land. */
  enum Touch {
    WAVES,
    TEXTURE
  }

  private static final byte NONE = 0;
  private static final byte WATER = 1;
  private static final byte LAND = 2;
  // water a land territory's outline holds, eg a lake: only where the kinds are told, water after
  private static final byte LAKE = 3;
  // distances in fifths of a pixel (chamfer 5-7-11), at most 51 pixels in a byte
  private static final int UNIT = 5;
  private static final int FAR = 255;
  // the neighbours already passed going forward, with their distance; going back mirrored
  private static final int[][] STEPS = {
    {-1, 0, 5}, {-1, -1, 7}, {0, -1, 5}, {1, -1, 7},
    {-2, -1, 11}, {-1, -2, 11}, {1, -2, 11}, {2, -1, 11}
  };
  // a coast's line may lie in a gap between the outlines up to this wide
  private static final float GAP = 8;
  private static final float BEVEL = 6;
  private static final float SHALLOWS = 12;
  private static final float SHADOW = 10;
  private static final float[] WAVES = {5, 9.5f, 15};
  private static final float[] WAVE_ALPHAS = {0.3f, 0.2f, 0.12f};
  private static final int MAX_FILLS = 255;

  private ReliefMaker() {}

  /**
   * How a relief was made here, kept in map.properties (which the game does not read there) so a
   * part of it can be made again; eg relief.made=50,waves,texture or, with a band of 10 px at the
   * land's borders kept free of textures, which cover all below, ...,texture,band=10,cover=100;
   * with the land's borders drawn 3 px wide in a color, ...,border=3,bordercolor=8a1c1c.
   *
   * @param band how far from a land territory's border textures stay off, in px, so the owner's
   *     color shows there; 0 for none
   * @param cover how much of the map below a texture covers where it is opaque, in percent
   * @param border how wide the line on the land's borders and coasts is, in px; 0 for none
   * @param borderColor that line's color, as RGB
   */
  record Look(
      int strength, Set<Touch> touches, int band, int cover, int border, int borderColor) {
    static final String KEY = "relief.made";
    // the distances the relief knows end there
    static final int WIDEST_BAND = FAR / UNIT - 1;
    // nearly all, as a painted texture would: the relief's before it was a choice
    static final int COVER = 90;
    static final int WIDEST_BORDER = 12;
    static final int BORDER_COLOR = 0x000000;
    /** The look Create relief offers first: as meant, with waves and texture. */
    static final Look FIRST =
        new Look(50, Collections.unmodifiableSet(EnumSet.of(Touch.WAVES, Touch.TEXTURE)));

    Look {
      band = Math.clamp(band, 0, WIDEST_BAND);
      cover = Math.clamp(cover, 0, 100);
      border = Math.clamp(border, 0, WIDEST_BORDER);
      borderColor &= 0xFFFFFF;
    }

    /** A look without a band, its textures covering as they always did. */
    Look(final int strength, final Set<Touch> touches) {
      this(strength, touches, 0, COVER);
    }

    /** A look without a line on the borders, as every relief before had it. */
    Look(final int strength, final Set<Touch> touches, final int band, final int cover) {
      this(strength, touches, band, cover, 0, BORDER_COLOR);
    }

    /** This look with the line on the land's borders that wide, in the color. */
    Look withBorder(final int width, final int color) {
      return new Look(strength, touches, band, cover, width, color);
    }

    /** The look the map's relief was made with; empty for one made elsewhere. */
    static Optional<Look> of(final Properties properties) {
      final String[] parts = properties.getProperty(KEY, "").split(",");
      try {
        final Set<Touch> touches = EnumSet.noneOf(Touch.class);
        int band = 0;
        int cover = COVER;
        int border = 0;
        int borderColor = BORDER_COLOR;
        for (int i = 1; i < parts.length; i++) {
          final String part = parts[i].strip().toLowerCase(Locale.ROOT);
          if (part.startsWith("band=")) {
            band = Integer.parseInt(part.substring("band=".length()));
          } else if (part.startsWith("cover=")) {
            cover = Integer.parseInt(part.substring("cover=".length()));
          } else if (part.startsWith("border=")) {
            border = Integer.parseInt(part.substring("border=".length()));
          } else if (part.startsWith("bordercolor=")) {
            borderColor = Integer.parseInt(part.substring("bordercolor=".length()), 16);
          } else {
            touches.add(Touch.valueOf(part.toUpperCase(Locale.ROOT)));
          }
        }
        return Optional.of(
            new Look(Integer.parseInt(parts[0].strip()), touches, band, cover, border, borderColor));
      } catch (final IllegalArgumentException e) {
        return Optional.empty();
      }
    }

    /**
     * As map.properties keeps it; band, cover and the border only when set, so an old look reads as
     * it did.
     */
    String text() {
      return Stream.of(
              Stream.of(String.valueOf(strength)),
              touches.stream().map(t -> t.name().toLowerCase(Locale.ROOT)),
              Stream.of("band=" + band).filter(b -> band != 0),
              Stream.of("cover=" + cover).filter(c -> cover != COVER),
              Stream.of("border=" + border).filter(b -> border != 0),
              Stream.of(String.format("bordercolor=%06x", borderColor))
                  .filter(c -> borderColor != BORDER_COLOR))
          .flatMap(s -> s)
          .collect(Collectors.joining(","));
    }
  }

  /**
   * The relief with the region made anew from the outlines, the rest as it was: for a relief made
   * here with the look, its pixels there are those a whole new relief would have.
   */
  static BufferedImage remade(
      final BufferedImage relief,
      final Rectangle region,
      final Map<String, List<Polygon>> polygons,
      final Set<String> water,
      final Look look,
      final Map<String, Textures.Fill> fills,
      final Optional<Textures.Terrain> terrain,
      final Labels.Layer labels,
      final IntBinaryOperator pictured) {
    final Rectangle map = new Rectangle(relief.getWidth(), relief.getHeight());
    // a pixel's look depends on the outlines up to FAR away: what changed reaches that far, and
    // what is made needs that much around it
    final int reach = FAR / UNIT + 1;
    final Rectangle patch = grown(region, reach).intersection(map);
    final Rectangle area = grown(patch, reach).intersection(map);
    final BufferedImage made = make(area, polygons, water, look, fills, terrain, labels, pictured);
    final BufferedImage copy =
        new BufferedImage(
            relief.getColorModel(), relief.copyData(null), relief.isAlphaPremultiplied(), null);
    copy.setRGB(
        patch.x,
        patch.y,
        patch.width,
        patch.height,
        made.getRGB(
            patch.x - area.x, patch.y - area.y, patch.width, patch.height, null, 0, patch.width),
        0,
        patch.width);
    return copy;
  }

  private static Rectangle grown(final Rectangle r, final int by) {
    final Rectangle grown = new Rectangle(r);
    grown.grow(by, by);
    return grown;
  }

  /**
   * The relief of the area of the map; for the whole map the area is its size.
   *
   * @param look how strong the relief is drawn, 50 as meant, up to 100, and what it has
   * @param fills the textured territories' fills, by territory
   * @param terrain the terrain painted in Draw, over the fills
   * @param labels the labels and pictures of Draw, over all the rest
   * @param pictured the color of the map's picture at a pixel of the map ({@link #pictured}), for
   *     a lake
   */
  static BufferedImage make(
      final Rectangle area,
      final Map<String, List<Polygon>> polygons,
      final Set<String> water,
      final Look look,
      final Map<String, Textures.Fill> fills,
      final Optional<Textures.Terrain> terrain,
      final Labels.Layer labels,
      final IntBinaryOperator pictured) {
    final Set<Touch> touches = look.touches();
    final int width = area.width;
    final int height = area.height;
    final byte[] kind = kinds(area, polygons, water);
    final BitSet lake = new BitSet();
    for (int i = 0; i < kind.length; i++) {
      if (kind[i] == LAKE) {
        lake.set(i);
        kind[i] = WATER;
      }
    }
    final List<String> textured =
        polygons.keySet().stream()
            .filter(fills::containsKey)
            // land over sea, as kinds draws them
            .sorted(Comparator.comparing(t -> !water.contains(t)))
            .toList();
    // territories of one texture share its fill, so its pixels are taken once
    // shortcut: at most 255 different fills, the rest left out; a short index if maps need more
    final List<Textures.Fill> distinct =
        textured.stream().map(fills::get).distinct().limit(MAX_FILLS).toList();
    // without textures no index: on a big map it would take as much memory as the kinds
    final byte[] fillOf =
        distinct.isEmpty()
            ? new byte[0]
            : fillIndex(area, polygons, textured, t -> distinct.indexOf(fills.get(t)));
    final int[][] texels = distinct.stream().map(f -> pixels(f.picture())).toArray(int[][]::new);
    final byte[] toWater = distances(kind, width, height, WATER);
    final byte[] toLand = distances(kind, width, height, LAND);
    final byte[] toBorder = distancesFromOther(kind, width, height);
    final BufferedImage relief = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final int[] out = ((DataBufferInt) relief.getRaster().getDataBuffer()).getData();
    final float scale = look.strength() / 50f;
    final float cover = look.cover() / 100f;
    IntStream.range(0, height)
        .parallel()
        .forEach(
            y -> {
              for (int x = 0; x < width; x++) {
                final int i = y * width + x;
                final Pixel pixel = new Pixel(scale);
                if (lake.get(i)) {
                  // the game fills the land's outline over it: the picture's water comes back
                  // where the picture is see-through, the sea of a drawn map
                  final int shown = pictured.applyAsInt(x + area.x, y + area.y);
                  pixel.paint(shown >>> 24 == 0 ? MapCanvas.SEA.getRGB() : shown, 1);
                }
                final float shows =
                    cover * inside(look.band(), kind[i], toBorder[i] & 0xFF, toLand[i] & 0xFF);
                final int f = fillOf.length == 0 ? 0 : fillOf[i] & 0xFF;
                if (f > 0) {
                  final Textures.Fill fill = distinct.get(f - 1);
                  final int w = fill.picture().getWidth();
                  final int h = fill.picture().getHeight();
                  final int tx = Math.floorMod(x + area.x - fill.offset().x, w);
                  final int ty = Math.floorMod(y + area.y - fill.offset().y, h);
                  final int texel = texels[f - 1][ty * w + tx];
                  // a see-through texture pixel leaves the relief as it is
                  pixel.overColor(texel, shows * (texel >>> 24) / 255f);
                }
                if (terrain.isPresent()) {
                  final int texel = terrain.get().texel(x + area.x, y + area.y);
                  pixel.overColor(texel, shows * (texel >>> 24) / 255f);
                }
                shade(pixel, i, x, y, width, height, kind, toWater, toLand, toBorder);
                if (touches.contains(Touch.WAVES) && kind[i] == WATER) {
                  waves(pixel, (toLand[i] & 0xFF) / (float) UNIT);
                }
                if (touches.contains(Touch.TEXTURE) && kind[i] == LAND) {
                  final float n = noise(x + area.x, y + area.y);
                  pixel.over(n > 0 ? 1 : 0, 0.08f * Math.abs(n));
                }
                coastLine(pixel, i, kind, toWater, toLand);
                if (look.border() > 0) {
                  pixel.paint(
                      look.borderColor(),
                      onBorder(look.border(), kind[i], toBorder[i] & 0xFF, toLand[i] & 0xFF));
                }
                out[i] = pixel.argb();
              }
            });
    final Graphics2D g = relief.createGraphics();
    g.translate(-area.x, -area.y);
    labels.paint(g, area);
    g.dispose();
    return relief;
  }

  /**
   * The color of the map's picture at a pixel: of the picture held, else of its tile, read once;
   * the sea color of a drawn map where neither has the pixel.
   */
  static IntBinaryOperator pictured(final MapFiles files) {
    final int sea = MapCanvas.SEA.getRGB();
    if (files.picture().isPresent()) {
      final BufferedImage picture = files.picture().get();
      return (x, y) ->
          x < picture.getWidth() && y < picture.getHeight() ? picture.getRGB(x, y) : sea;
    }
    final int size = MapFiles.tileSize();
    final Map<Point, Optional<BufferedImage>> tiles = new ConcurrentHashMap<>();
    return (x, y) ->
        tiles
            .computeIfAbsent(
                new Point(x / size, y / size),
                at -> files.tile(at.x, at.y).flatMap(MapLookEditor::read))
            .filter(tile -> x % size < tile.getWidth() && y % size < tile.getHeight())
            .map(tile -> tile.getRGB(x % size, y % size))
            .orElse(sea);
  }

  /**
   * Which pixels are water, land, a lake or neither; land borders are left out, so they are edges.
   */
  private static byte[] kinds(
      final Rectangle area, final Map<String, List<Polygon>> polygons, final Set<String> water) {
    final byte[] gray = {0, (byte) 255, (byte) 128, 64};
    final IndexColorModel colors = new IndexColorModel(8, 4, gray, gray, gray);
    final BufferedImage kinds =
        new BufferedImage(
            area.width, area.height, BufferedImage.TYPE_BYTE_INDEXED, colors);
    final Graphics2D g = kinds.createGraphics();
    g.translate(-area.x, -area.y);
    // without the territories inside, so a sea zone inside a land's outline, eg a lake, is water
    // only those in the area: filled looks at every outline, too slow for all of a big map
    final List<String> inArea =
        polygons.keySet().stream().filter(t -> meets(polygons.get(t), area)).toList();
    g.setColor(new Color(255, 255, 255));
    inArea.stream().filter(water::contains).forEach(t -> g.fill(MapFiles.filled(polygons, t)));
    // all a land's outline holds, as the game fills it; the land is drawn over it next, so of
    // this only the water inside stays
    final List<String> land = inArea.stream().filter(t -> !water.contains(t)).toList();
    g.setColor(new Color(64, 64, 64));
    land.forEach(t -> g.fill(whole(polygons.get(t))));
    g.setColor(new Color(128, 128, 128));
    land.forEach(t -> g.fill(MapFiles.filled(polygons, t)));
    g.setColor(Color.BLACK);
    inArea.stream()
        .filter(t -> !water.contains(t))
        .flatMap(t -> polygons.get(t).stream())
        .forEach(g::drawPolygon);
    g.dispose();
    return ((DataBufferByte) kinds.getRaster().getDataBuffer()).getData();
  }

  // as MapFiles.filled draws its outlines, so the two fills end on the same pixels
  private static Shape whole(final List<Polygon> outlines) {
    final Path2D shape = new Path2D.Float(Path2D.WIND_EVEN_ODD);
    outlines.forEach(outline -> shape.append(outline, false));
    return shape;
  }

  /**
   * How much of a texture shows at a pixel: none in the band at a land territory's border, so a
   * territory narrower than two bands has none at all; all of it further in and in the sea. Where
   * no territory is, eg on the line between two sea zones or under terrain painted before Done,
   * none nearer to land than the band and all of it further out.
   */
  private static float inside(
      final int band, final byte kind, final int toBorder, final int toLand) {
    if (band == 0 || kind == WATER) {
      return 1;
    }
    // a border's own line, and a gap between outlines, is as far in as it is from the land: none
    // on a land border, all on the line between two sea zones out at sea, which is no seam then
    final float edge = (kind == LAND ? toBorder : toLand) / (float) UNIT;
    return Math.clamp(edge - band, 0, 1);
  }

  /** Which fill each pixel has, its index counted from 1; 0 for none. */
  private static byte[] fillIndex(
      final Rectangle area,
      final Map<String, List<Polygon>> polygons,
      final List<String> textured,
      final ToIntFunction<String> fillOf) {
    // a palette whose entry i is the color (i, 0, 0), so a fill in that color writes i
    final byte[] reds = new byte[256];
    for (int i = 0; i < reds.length; i++) {
      reds[i] = (byte) i;
    }
    final byte[] none = new byte[256];
    final BufferedImage index =
        new BufferedImage(
            area.width,
            area.height,
            BufferedImage.TYPE_BYTE_INDEXED,
            new IndexColorModel(8, 256, reds, none, none));
    final Graphics2D g = index.createGraphics();
    g.translate(-area.x, -area.y);
    for (final String territory : textured) {
      final int fill = fillOf.applyAsInt(territory);
      if (fill >= 0 && meets(polygons.getOrDefault(territory, List.of()), area)) {
        g.setColor(new Color(fill + 1, 0, 0));
        g.fill(MapFiles.filled(polygons, territory));
      }
    }
    g.dispose();
    return ((DataBufferByte) index.getRaster().getDataBuffer()).getData();
  }

  private static boolean meets(final List<Polygon> outlines, final Rectangle area) {
    // a pixel wider, as an outline's line is drawn on the pixels of its right and lower edge
    final Rectangle near = new Rectangle(area.x - 1, area.y - 1, area.width + 2, area.height + 2);
    return outlines.stream().anyMatch(outline -> outline.getBounds().intersects(near));
  }

  private static int[] pixels(final BufferedImage picture) {
    final int width = picture.getWidth();
    return picture.getRGB(0, 0, width, picture.getHeight(), null, 0, width);
  }

  /** How far each pixel is from the nearest pixel of the kind. */
  private static byte[] distances(
      final byte[] kind, final int width, final int height, final byte from) {
    final byte[] distance = new byte[kind.length];
    for (int i = 0; i < kind.length; i++) {
      distance[i] = (byte) (kind[i] == from ? 0 : FAR);
    }
    return chamfer(distance, width, height);
  }

  /** How far each land pixel is from the nearest pixel that is no land: its territory's edge. */
  private static byte[] distancesFromOther(final byte[] kind, final int width, final int height) {
    final byte[] distance = new byte[kind.length];
    for (int i = 0; i < kind.length; i++) {
      distance[i] = (byte) (kind[i] == LAND ? FAR : 0);
    }
    return chamfer(distance, width, height);
  }

  private static byte[] chamfer(final byte[] distance, final int width, final int height) {
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        relax(distance, width, height, x, y, 1);
      }
    }
    for (int y = height - 1; y >= 0; y--) {
      for (int x = width - 1; x >= 0; x--) {
        relax(distance, width, height, x, y, -1);
      }
    }
    return distance;
  }

  private static void relax(
      final byte[] distance,
      final int width,
      final int height,
      final int x,
      final int y,
      final int direction) {
    final int i = y * width + x;
    int best = distance[i] & 0xFF;
    if (best == 0) {
      return;
    }
    for (final int[] step : STEPS) {
      final int nx = x + step[0] * direction;
      final int ny = y + step[1] * direction;
      if (nx >= 0 && ny >= 0 && nx < width && ny < height) {
        best = Math.min(best, (distance[ny * width + nx] & 0xFF) + step[2]);
      }
    }
    distance[i] = (byte) Math.min(best, FAR);
  }

  /** The shallows, the shadow on the land side of a coast and the raised land borders. */
  private static void shade(
      final Pixel pixel,
      final int i,
      final int x,
      final int y,
      final int width,
      final int height,
      final byte[] kind,
      final byte[] toWater,
      final byte[] toLand,
      final byte[] toBorder) {
    if (kind[i] == WATER) {
      final float d = (toLand[i] & 0xFF) / (float) UNIT;
      if (d < SHALLOWS) {
        final float near = 1 - d / SHALLOWS;
        pixel.over(1, 0.22f * near * near);
      }
      return;
    }
    if (kind[i] != LAND) {
      return;
    }
    final float coast = (toWater[i] & 0xFF) / (float) UNIT;
    if (coast >= 1 && coast < SHADOW + 1) {
      final float near = 1 - (coast - 1) / SHADOW;
      pixel.over(0, 0.4f * near * near);
    }
    final float edge = (toBorder[i] & 0xFF) / (float) UNIT;
    if (edge < BEVEL) {
      final float dx = at(toBorder, width, height, x + 1, y) - at(toBorder, width, height, x - 1, y);
      final float dy = at(toBorder, width, height, x, y + 1) - at(toBorder, width, height, x, y - 1);
      // rising to the bottom right faces the light from the top left
      final float facing = (dx + dy) / (2 * UNIT) / (float) Math.sqrt(2);
      final float lit = Math.max(-1, Math.min(1, facing)) * (1 - edge / BEVEL);
      pixel.over(lit > 0 ? 1 : 0, (lit > 0 ? 0.45f : 0.35f) * Math.abs(lit));
    }
  }

  private static int at(
      final byte[] distance, final int width, final int height, final int x, final int y) {
    return distance[Math.clamp(y, 0, height - 1) * width + Math.clamp(x, 0, width - 1)] & 0xFF;
  }

  /** Thin lines following the coast, fainter further out. */
  private static void waves(final Pixel pixel, final float fromCoast) {
    for (int w = 0; w < WAVES.length; w++) {
      final float on = 1 - Math.abs(fromCoast - WAVES[w]) / 0.75f;
      if (on > 0) {
        pixel.over(0, WAVE_ALPHAS[w] * on);
      }
    }
  }

  /** The dark line where land meets water, in the gap between their outlines if there is one. */
  private static void coastLine(
      final Pixel pixel,
      final int i,
      final byte[] kind,
      final byte[] toWater,
      final byte[] toLand) {
    final float water = (toWater[i] & 0xFF) / (float) UNIT;
    final float land = (toLand[i] & 0xFF) / (float) UNIT;
    final float across =
        switch (kind[i]) {
          case LAND -> water;
          case WATER -> land;
          default -> water + land <= GAP ? water - land : Float.NaN;
        };
    final float on = Math.clamp(1.8f - Math.abs(across), 0, 1);
    if (on > 0) {
      pixel.over(0, 0.85f * on);
    }
  }

  /**
   * How much of the look's border line is at a pixel: all of it up to half its width from a land
   * territory's border or coast, on both sides, none on the line between two sea zones out at sea.
   * From the distances alone, so a part made anew has it as the whole relief.
   */
  private static float onBorder(
      final int width, final byte kind, final int toBorder, final int toLand) {
    // from the border's own line, a pixel that is neither: on the land its nearest pixel that is no
    // land, elsewhere the pixel beside the land
    final float from = kind == LAND ? toBorder / (float) UNIT : toLand / (float) UNIT - 1;
    return Math.clamp((width + 1) / 2f - from, 0, 1);
  }

  /** Smooth noise in -1 to 1, the same for a pixel however much of the map is made. */
  private static float noise(final int x, final int y) {
    return 0.6f * smooth(x, y, 16) + 0.4f * smooth(x, y, 5);
  }

  private static float smooth(final int x, final int y, final int cell) {
    final int cx = Math.floorDiv(x, cell);
    final int cy = Math.floorDiv(y, cell);
    final float fx = ease(Math.floorMod(x, cell) / (float) cell);
    final float fy = ease(Math.floorMod(y, cell) / (float) cell);
    final float top = hash(cx, cy) + (hash(cx + 1, cy) - hash(cx, cy)) * fx;
    final float bottom = hash(cx, cy + 1) + (hash(cx + 1, cy + 1) - hash(cx, cy + 1)) * fx;
    return top + (bottom - top) * fy;
  }

  private static float ease(final float t) {
    return t * t * (3 - 2 * t);
  }

  private static float hash(final int x, final int y) {
    int h = x * 374_761_393 + y * 668_265_263;
    h = (h ^ (h >>> 13)) * 1_274_126_177;
    return ((h ^ (h >>> 16)) & 0xFFFF) / 32_767.5f - 1;
  }

  /** One pixel of the relief, layers laid over each other: gray ones and textures. */
  private static final class Pixel {
    private final float scale;
    // premultiplied
    private float red;
    private float green;
    private float blue;
    private float alpha;

    Pixel(final float scale) {
      this.scale = scale;
    }

    void over(final float layerGray, final float layerAlpha) {
      over(layerGray, layerGray, layerGray, layerAlpha);
    }

    /** A texture's color at this alpha; the alpha the texture has is the caller's to apply. */
    void overColor(final int rgb, final float layerAlpha) {
      over(
          (rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, layerAlpha);
    }

    /** A color at this alpha whatever the relief's strength: a line of the look's own. */
    void paint(final int rgb, final float a) {
      blend((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, a);
    }

    private void over(final float r, final float g, final float b, final float layerAlpha) {
      blend(r, g, b, Math.min(1, layerAlpha * scale));
    }

    private void blend(final float r, final float g, final float b, final float a) {
      red = r * a + red * (1 - a);
      green = g * a + green * (1 - a);
      blue = b * a + blue * (1 - a);
      alpha = a + alpha * (1 - a);
    }

    int argb() {
      if (alpha <= 0) {
        return 0;
      }
      return Math.round(alpha * 255) << 24
          | channel(red) << 16
          | channel(green) << 8
          | channel(blue);
    }

    private int channel(final float premultiplied) {
      return Math.clamp(Math.round(premultiplied / alpha * 255), 0, 255);
    }
  }
}
