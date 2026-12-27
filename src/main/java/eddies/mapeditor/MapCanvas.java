package eddies.mapeditor;

import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.Constants;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Composite;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Image;
import java.awt.Insets;
import java.awt.KeyEventDispatcher;
import java.awt.KeyboardFocusManager;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.TexturePaint;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.net.URL;
import java.io.Serial;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.swing.AbstractAction;
import javax.swing.Action;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.ToolTipManager;
import javax.swing.UIManager;
import javax.swing.text.JTextComponent;
import lombok.extern.slf4j.Slf4j;
import org.triplea.map.data.elements.Game;
import org.triplea.map.data.elements.Initialize.UnitInitialize.UnitPlacement;
import org.triplea.map.data.elements.Map.Connection;
import eddies.mapeditor.MapFiles.Marker;

/**
 * The map of the map maker: the territories by their outlines, colored by the chosen {@link
 * MapMode}. A click picks a territory, dragging with any mouse button moves the map, Ctrl and the
 * mouse wheel zoom, as in the game. While places are edited, the selected territory's show above
 * it, {@link #editPlaces}.
 */
@Slf4j
final class MapCanvas extends JComponent {
  @Serial private static final long serialVersionUID = 1L;

  // shared with the legend below the map
  static final Color SEA = new Color(0x3E6A8A);
  // a drawn map's land (Draw a map's grid, the Draw tool): black lines stand out on it
  static final Color LAND = new Color(0xE9DDB5);
  static final Color NEUTRAL = new Color(0xA89F86);
  /** The stripes over an impassable sea zone: dark, as the sea's color stays underneath. */
  static final Color IMPASSABLE_SEA = new Color(0x1B2F40);
  // the Political view's hues, one per alliance in its order: Okabe-Ito's, told apart also by the
  // color-blind, their shades too; no blue, which would read as sea; from the seventh alliance on
  // the hues repeat
  private static final List<Color> ALLIANCE_COLORS =
      List.of(
          new Color(0xD55E00),
          new Color(0x009E73),
          new Color(0xE69F00),
          new Color(0xCC79A7),
          new Color(0xF0E442),
          new Color(0x6A3D9A));
  // the map is content: the same under a light and a dark theme
  static final Color MAP_BACKGROUND = new Color(0xE8E4D8);
  private static final Color OUTLINE = new Color(0, 0, 0, 0x99);
  static final Color PROBLEM = new Color(0xE53935);
  // territories a tool shows together, eg a canal's: fixed, as a grey system accent drowns in maps
  static final Color MARKED = new Color(0xD81B9A);
  private static final Color BADGE = new Color(0x14, 0x14, 0x14, 0xC0);
  private static final Color BADGE_TEXT = new Color(0xFFE178);
  // at this zoom or less a smaller copy of the picture shows: the screen holds more tiles than kept
  private static final double OVERVIEW_ZOOM = 0.6;
  private static final int OVERVIEW_WIDTH = 4096;
  // unit pictures smaller than this, in pixels, are not drawn: zoomed out that far, units show
  // only after zooming in
  private static final int MIN_UNIT_SIZE = 14;
  // squares of the screen drawn once, 1 MB each at 100 %, 4 MB at 200 %: enough for a big screen
  private static final int LAYER_SIZE = 512;
  private static final int LAYER_SQUARES_KEPT = 32;
  // the radius of a marker's dot while places are edited, in pixels of the screen
  private static final int PLACE_DOT = 8;
  private static final Color CAPITAL_STAR = new Color(0xFFD400);
  // the selected territory's unit places and units, so it shows which belong to it among the
  // places of all territories
  private static final Color SELECTED_PLACE = new Color(0xFF8C00);
  // the one place the arrow keys, Delete and the drag act on: deeper, to tell it from the others
  private static final Color ACTIVE_PLACE = new Color(0xD84300);
  private static final Color CAPITAL_STAR_LINE = new Color(0x4D3B00);
  // how many pixels of the map an arrow key with Shift moves a place
  private static final int NUDGE_FAR = 10;
  // a unit place narrower on screen gets no number: zoomed out they would run into each other
  private static final int NUMBERED_PLACE = 24;
  // the size of a decoration whose picture is missing, so it can still be moved or removed
  private static final int MISSING_DECORATION = 16;
  private static final int LINE_CHECK_MS = 100;
  // how far the line's halo and end handle reach beyond it, in pixels of the screen
  private static final int LINE_REACH = 10;
  // a terrain effect's picture is never smaller than this, in pixels of the screen; a missing one
  // shows as a round badge this big
  private static final int MIN_EFFECT_ICON = 14;
  private static final int EFFECT_BADGE = 18;
  // screen px between the samples of a paint stroke, so a fast move skips no territory
  private static final int STROKE_STEP = 4;

  private final transient MapProject project;
  // a canvas made for one picture of the map (picture): the map's picture and relief come from
  // here, at the picture's size, and the editor's marks stay out
  private final transient Optional<MapShot.Scaled> still;
  // the tiles seen last, enough for a screen at any zoom; a big map has far more than fit memory
  private final transient Map<Point, Optional<Image>> tiles = newRecentlyUsed(200);
  private final transient Map<Point, Optional<Image>> reliefTiles = newRecentlyUsed(200);
  // the squares of the screen drawn last, and what they show
  private final transient Map<Point, BufferedImage> layer = newRecentlyUsed(LAYER_SQUARES_KEPT);
  private transient @Nullable LayerKey layerOf;
  // counts the changes, so the squares are drawn again after one
  private int changes;
  // what the territories show, worked out when first shown after a change, not on every repaint
  private final transient Map<String, Look> looks = new HashMap<>();
  private transient @Nullable Set<String> problemTerritories;
  private transient @Nullable Map<String, Color> allianceColors;
  // nations' colors shown while one is being chosen, before it is taken
  private transient Map<String, Color> previewColors = Map.of();
  // these follow the map's files: the territories' bounds, units' places and pictures
  private transient @Nullable MapFiles filesSeen;
  private transient Optional<BufferedImage> reliefSeen = Optional.empty();
  private final transient Map<String, Rectangle> bounds = new HashMap<>();
  private final transient Map<String, Shape> filled = new HashMap<>();
  private final transient Map<String, List<Point>> unitPlaces = new HashMap<>();
  private final transient Map<String, Optional<Image>> unitPictures = new HashMap<>();
  // the picture made smaller once, for a zoom at which the screen holds more tiles than are kept
  private transient @Nullable BufferedImage overview;
  // the relief apart, as the game draws the land's colors between the two
  private transient @Nullable BufferedImage reliefOverview;
  private transient List<Object> overviewOf = List.of();
  private Optional<Dimension> overviewSize = Optional.empty();
  // told while the map's picture is read from its tiles for the small zooms, eg for a bar
  private transient Loading loading = new Loading() {};

  /** What a long read of the map's tiles tells, eg a progress bar: nothing by default. */
  interface Loading {
    default void started(final String what) {}

    default void progressed(final int done, final int all) {}

    default void ended() {}
  }

  void onLoading(final Loading told) {
    loading = told;
  }
  private MapMode mode = MapMode.GAME;
  // the size of a unit on the map, as the files have it
  private Dimension unitSize = new Dimension();
  // how much bigger or smaller than its picture the game draws a unit, units.scale
  private double unitScale = 1;
  private double zoom = 0.5;
  private boolean showPicture = true;
  private @Nullable String selected;
  // territories a tool shows together, eg a canal's sea zones and land
  private transient Set<String> marked = Set.of();
  // territories shown lighter beside them, eg every other canal's
  private transient Set<String> faintlyMarked = Set.of();
  // canals in MARKED on a halo; other tools' marks, eg a nation's land, in the calm accent
  private boolean canalMarks;
  private transient Consumer<String> onClick = territory -> {};
  // where on the map the last click was, for what the territory alone does not say, eg an island
  private Point lastClick = new Point();
  // what Esc does, while a tool's mode is on
  private transient Optional<Runnable> onEscape = Optional.empty();
  // the selected territory's places shown to move, add and remove
  private boolean editingPlaces;
  private boolean addsUnitPlaces;
  // lays out a territory's unit places afresh, for the right-click menu
  private transient Optional<BiConsumer<MapFiles.UnitLayout, String>> onLayOut = Optional.empty();
  // the place being dragged and how far, in pixels of the screen
  private transient @Nullable Place dragged;
  private Point draggedBy = new Point();
  // where the mouse is over the map, for the Delete key; empty once it left or the map moved
  private Optional<Point> hovered = Optional.empty();
  // the place the arrow keys moved last, which they go on moving until the mouse moves
  private transient @Nullable Place nudged;
  private transient Optional<Place> hoveredPlace = Optional.empty();
  // the places chosen together, by a box or Shift+click: a drag or an arrow key moves them all;
  // of this game and these files, so no change but their own move leaves them chosen
  private transient Set<Place> chosen = Set.of();
  private transient List<Object> chosenOf = List.of();
  // the box a Shift+drag from no place draws to choose places, on the screen, and where it began
  private transient @Nullable Point boxFrom;
  private transient Optional<Rectangle> box = Optional.empty();
  // the misc picture a click places while decorations are edited
  private Optional<String> decorating = Optional.empty();
  // the Draw tool's labels and pictures over the map; while edited, the mouse and keys act on them
  private transient Optional<Overlay> overlay = Optional.empty();
  private boolean editsOverlay;
  // Draw's reference picture over the map's picture, to trace; empty while not shown
  private transient Optional<Reference> reference = Optional.empty();
  // the item being dragged and how far, in the map's pixels
  private transient Optional<Integer> overlayDragged = Optional.empty();
  private Point overlayDraggedBy = new Point();
  // whether the mouse is over the map, so the arrow keys move the chosen item only then
  private boolean mouseOver;
  // what a line dragged on the map is for, and the line being dragged, in the map's pixels
  private transient Optional<Consumer<List<Point>>> drawingLine = Optional.empty();
  private transient List<Point> line = new ArrayList<>();
  // a line set by clicks, point by point, instead of dragged; the pointer ends its last segment
  private boolean byPoints;
  // a drag from corner to corner draws an ellipse instead, given as a closed line
  private boolean byCircle;
  // ... or the rectangle between them
  private boolean byRect;
  // a line by points ends closed, at least a triangle; dragged from an empty start, a lasso
  private boolean closes;
  // a lasso being dragged
  private boolean lassoing;
  // a line by points whose drag from no point yet is drawn freehand, eg a river
  private boolean freehandFirst;
  // how a line by points is drawn between its points, eg rough or as an arc; none: as clicked
  private transient Optional<UnaryOperator<List<Point>>> lineShape = Optional.empty();
  // a line by points ends by itself with so many, eg an arc with its bend; 0: never
  private int lineEndsWith;
  // a click or a dragged lasso picks an area, eg of Draw's reference picture
  private transient Optional<Consumer<Pick>> picking = Optional.empty();
  // a click draws the shape this gives around the point clicked, shown under the mouse till then
  private transient Optional<Function<Point, List<Point>>> stamp = Optional.empty();
  // the eraser's width in the map's pixels while its band is dragged, else 0
  private int eraserWidth;
  private transient Supplier<Insets> fitInsets = () -> new Insets(0, 0, 0, 0);
  // below this size on screen the game's name font is not read: names then show at READABLE_NAME
  private static final float LEAST_NAME = 10;
  private static final Font READABLE_NAME = MapFiles.NAME_FONT.deriveFont(11f);
  private static final int NAME_GAP = 3;
  // the readable names, made once per zoom and change
  private double readableAt;
  private @Nullable Game readableGame;
  private @Nullable MapFiles readableFiles;
  private List<PlacedName> readable = List.of();
  // how many names readableNames was asked to place, those left out included
  private int readableWanted;
  // a brush's color: its round tip shows under the mouse and its band in the color
  private Optional<Color> brush = Optional.empty();
  // how far around the mouse a drag pushes borders, shown as a circle there; 0 while none does
  private int pushReach;
  private transient PushPreview pushPreview = (g, path) -> {};
  // the eraser's click: the whole border between two territories, shown while the mouse is on it
  private transient Optional<Consumer<MapFiles.SharedBorder>> onBorder = Optional.empty();
  private int borderLineWidth;
  private transient Optional<MapFiles.SharedBorder> hoveredBorder = Optional.empty();
  private transient Optional<List<String>> hoveredPair = Optional.empty();
  private transient Optional<BufferedImage> hoveredBorderPicture = Optional.empty();
  private transient @Nullable MapFiles hoveredBorderOf;
  private transient Optional<Point> pointer = Optional.empty();
  // screen px a click may move between press and release and still set a point
  private static final int CLICK_SLOP = 4;
  // how near a click comes to a point set before to end the line there, in screen px
  private static final int POINT_HIT = 8;
  // whether the line cuts, asked at most every LINE_CHECK_MS: a big outline takes a moment
  private transient Optional<Predicate<List<Point>>> lineCheck = Optional.empty();
  private boolean lineCuts;
  private final Timer lineCheckTimer = new Timer(LINE_CHECK_MS, e -> checkLine());
  // the part a split would make, hatched, in the map's pixels
  private transient List<Polygon> cut = List.of();
  // the selected territory's neighbours, in the Connections view
  private transient Set<String> neighbours = Set.of();
  // the pictures of decorations, by their file
  private final transient Map<Path, Optional<Image>> decorationPictures = new HashMap<>();
  // while a terrain effect brush is chosen: every territory's effects as the game draws them,
  // the painted one standing out; worked out once per change
  private boolean showingEffects;
  private Optional<String> standingOut = Optional.empty();
  private transient @Nullable Map<String, List<String>> effects;
  private final transient Map<String, List<Point>> effectPlaces = new HashMap<>();
  private final transient Map<String, Optional<Image>> effectPictures = new HashMap<>();
  // while a texture brush is chosen: every textured territory filled with it, worked out once per
  // change and drawn into the squares
  private boolean showingTextures;
  private transient @Nullable Map<String, Textures.Fill> textureFills;
  // the Draw tool's terrain with its textures, made again only when one of them changed
  private transient @Nullable TerrainKey terrainOf;
  // the files the key was last made of, so it is made once per change, not per square
  private transient @Nullable MapFiles terrainFiles;
  private transient Optional<Textures.Terrain> terrain = Optional.empty();
  // while borders are drawn: the picture without the relief, as lines go into the picture alone
  private boolean hidingRelief;
  // the View menu's base tiles: a view only, map.properties' map.hasRelief stays as it is
  private boolean baseTilesOnly;
  // what a left drag paints, while a brush is chosen, and the territories its stroke passed
  private transient Optional<Consumer<List<String>>> onStroke = Optional.empty();
  private transient Set<String> stroke = new LinkedHashSet<>();
  // Esc dropped the stroke being dragged: the rest of that drag paints nothing
  private boolean strokeDropped;

  // the places shown on every territory to drag, and those worked out for them once per change
  private ShownPlaces everywhere = ShownPlaces.NONE;
  private transient List<Place> shownPlaces = List.of();
  private transient List<Object> shownPlacesOf = List.of();

  /**
   * A place the game draws something at, in a territory: units, by their place in the order, a
   * marker, by its number for effects, or its center; or a decoration's picture, by its number.
   */
  private record Place(
      Optional<Marker> marker,
      Optional<String> decoration,
      int index,
      Point at,
      String territory,
      boolean center) {
    Place movedBy(final int dx, final int dy) {
      return new Place(
          marker, decoration, index, new Point(at.x + dx, at.y + dy), territory, center);
    }
  }

  /** Places that are no marker: a territory's units' and its center. */
  enum PlaceKind {
    UNITS,
    CENTERS
  }

  /** Which places every territory shows to drag: {@link PlaceKind}s and {@link Marker}s. */
  record ShownPlaces(Set<Enum<?>> kinds) {
    static final ShownPlaces NONE = new ShownPlaces(Set.of());
    // all of the selected territory's, as Move places shows them
    private static final ShownPlaces SELECTED =
        NONE.with(PlaceKind.UNITS).withAll(EnumSet.allOf(Marker.class));

    boolean shows(final Enum<?> kind) {
      return kinds.contains(kind);
    }

    ShownPlaces with(final Enum<?> kind) {
      return withAll(Set.of(kind));
    }

    ShownPlaces without(final Enum<?> kind) {
      final Set<Enum<?>> fewer = new HashSet<>(kinds);
      fewer.remove(kind);
      return new ShownPlaces(Set.copyOf(fewer));
    }

    private ShownPlaces withAll(final Set<? extends Enum<?>> more) {
      final Set<Enum<?>> all = new HashSet<>(kinds);
      all.addAll(more);
      return new ShownPlaces(Set.copyOf(all));
    }
  }

  /**
   * What the squares of the screen show; the files and the small picture compare as the same
   * objects, as each change makes new ones.
   */
  private record LayerKey(
      double zoom,
      double screenScale,
      MapMode mode,
      boolean showPicture,
      @Nullable String selected,
      Set<String> marked,
      Set<String> faintlyMarked,
      boolean canalMarks,
      boolean showingTextures,
      int changes,
      MapFiles files,
      @Nullable BufferedImage overview) {}

  /** The territories with a problem, from the project's problems of the map as it is now. */
  private Set<String> problemTerritories() {
    if (problemTerritories == null) {
      problemTerritories =
          project.problems().stream()
              .flatMap(problem -> problem.territory().stream())
              .collect(Collectors.toSet());
    }
    return problemTerritories;
  }

  /** What a territory shows, in map coordinates. */
  private record Look(
      boolean water,
      boolean impassable,
      @Nullable String owner,
      String values,
      List<UnitPlacement> units,
      boolean changed,
      Point center) {}

  MapCanvas(final MapProject project) {
    this(project, Optional.empty());
    // a new picture may change the map's size
    project.onChange(
        () -> {
          looks.clear();
          problemTerritories = null;
          allianceColors = null;
          effects = null;
          textureFills = null;
          effectPlaces.clear();
          effectPictures.clear();
          // read anew: a picture imported, eg a PU coin, has its file's name as before
          markerPictures.clear();
          changes++;
          revalidate();
          repaint();
        });
  }

  // a still listens to no change: it is painted once and let go, and the project would keep it
  private MapCanvas(final MapProject project, final Optional<MapShot.Scaled> still) {
    // its squares cover all of it: a repaint of the map starts here, not at what lies under it
    setOpaque(true);
    this.project = project;
    this.still = still;
    lineCheckTimer.setRepeats(false);
    ToolTipManager.sharedInstance().registerComponent(this);
    final MouseAdapter mouse = new Mouse();
    addMouseListener(mouse);
    addMouseMotionListener(mouse);
    addMouseWheelListener(mouse);
    // Delete removes the unit place under the mouse, or the one the arrow keys moved last; a
    // focused text field keeps its own Delete
    getInputMap(WHEN_IN_FOCUSED_WINDOW)
        .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "removePlace");
    getActionMap()
        .put(
            "removePlace",
            new AbstractAction() {
              @Serial private static final long serialVersionUID = 1L;

              @Override
              public void actionPerformed(final ActionEvent e) {
                final Optional<Integer> item = overlayChosen();
                if (item.isPresent()) {
                  overlay.get().remove(item.get());
                  return;
                }
                placeToNudge()
                    .filter(place -> place.marker().isEmpty())
                    .ifPresent(MapCanvas.this::remove);
                // gone: the next key acts on the place under the mouse, not on its number
                nudged = null;
              }
            });
    // the arrow keys move the place under the mouse a pixel of the map, with Shift ten, for the
    // fine placing a drag is too coarse for
    bindNudge(KeyEvent.VK_LEFT, "nudgeLeft", -1, 0);
    bindNudge(KeyEvent.VK_RIGHT, "nudgeRight", 1, 0);
    bindNudge(KeyEvent.VK_UP, "nudgeUp", 0, -1);
    bindNudge(KeyEvent.VK_DOWN, "nudgeDown", 0, 1);
    // like Delete, wherever the focus is in the window; without a mode Esc stays free for others
    getInputMap(WHEN_IN_FOCUSED_WINDOW)
        .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "escape");
    getActionMap()
        .put(
            "escape",
            new AbstractAction() {
              @Serial private static final long serialVersionUID = 1L;

              @Override
              public boolean isEnabled() {
                return drawingNow()
                    || !stroke.isEmpty()
                    || boxFrom != null
                    || !chosenShown().isEmpty()
                    || onEscape.isPresent();
              }

              @Override
              public void actionPerformed(final ActionEvent e) {
                // a gesture begun is dropped first; only then Esc leaves the mode
                if (drawingNow()) {
                  dropLine();
                } else if (!stroke.isEmpty()) {
                  stroke = new LinkedHashSet<>();
                  strokeDropped = true;
                  repaint();
                } else if (boxFrom != null) {
                  boxFrom = null;
                  box = Optional.empty();
                  repaint();
                } else if (!chosenShown().isEmpty()) {
                  // the choice goes first, the mode stays
                  choose(List.of());
                } else {
                  onEscape.ifPresent(Runnable::run);
                }
              }
            });
    bindWhileSettingPoints(KeyEvent.VK_ENTER, "finishLine", this::finishLine);
    bindWhileSettingPoints(KeyEvent.VK_BACK_SPACE, "dropPoint", this::dropPoint);
  }

  /**
   * An arrow key that moves the place under the mouse by a pixel of the map, with Shift by
   * {@value #NUDGE_FAR}; while no place is under the mouse the key stays free, eg for a list.
   */
  private void bindNudge(final int key, final String name, final int dx, final int dy) {
    getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, 0), name);
    getInputMap(WHEN_IN_FOCUSED_WINDOW)
        .put(KeyStroke.getKeyStroke(key, InputEvent.SHIFT_DOWN_MASK), name + "Far");
    for (final int far : new int[] {1, NUDGE_FAR}) {
      getActionMap()
          .put(
              far == 1 ? name : name + "Far",
              new AbstractAction() {
                @Serial private static final long serialVersionUID = 1L;

                @Override
                public boolean isEnabled() {
                  return nudgesChosen()
                      || placeToNudge().isPresent()
                      || overlayChosen().isPresent();
                }

                @Override
                public void actionPerformed(final ActionEvent e) {
                  final Optional<Place> place = placeToNudge();
                  if (nudgesChosen()) {
                    moveChosen(dx * far, dy * far);
                  } else if (place.isPresent()) {
                    nudge(place.get(), dx * far, dy * far);
                  } else {
                    overlayChosen()
                        .ifPresent(
                            item -> overlay.get().moved(item, new Point(dx * far, dy * far)));
                  }
                }
              });
    }
  }

  // asked before the focus: a scroll pane around the focused component takes the plain arrow keys
  // before the window's bindings are asked
  private final transient KeyEventDispatcher nudgeKeys = this::nudgeByKey;

  @Override
  public void addNotify() {
    super.addNotify();
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(nudgeKeys);
  }

  @Override
  public void removeNotify() {
    KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(nudgeKeys);
    super.removeNotify();
  }

  /**
   * An arrow key pressed anywhere in the map's window moves the place to nudge, and is used up;
   * not while a text is typed into or a menu is open, nor without such a place.
   */
  boolean nudgeByKey(final KeyEvent e) {
    final Window window = SwingUtilities.getWindowAncestor(this);
    if (e.getID() != KeyEvent.KEY_PRESSED
        || e.getComponent() instanceof JTextComponent
        || MenuSelectionManager.defaultManager().getSelectedPath().length > 0
        // in no window, as in a test, the canvas counts as shown
        || (window != null && !(isShowing() && window.isFocused()))) {
      return false;
    }
    final Object name =
        getInputMap(WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStrokeForEvent(e));
    if (!(name instanceof String nudge) || !nudge.startsWith("nudge")) {
      return false;
    }
    final Action action = getActionMap().get(name);
    if (!action.isEnabled()) {
      return false;
    }
    action.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, nudge));
    return true;
  }

  /** The place the arrow keys move: the one moved last while the mouse stays, else under it. */
  private Optional<Place> placeToNudge() {
    if (nudged != null) {
      return Optional.of(nudged);
    }
    return hovered.flatMap(this::placeAt);
  }

  /** The place moved by so many pixels of the map, as one step; it follows further arrow keys. */
  private void nudge(final Place place, final int dx, final int dy) {
    if (moveBy(List.of(place), dx, dy)) {
      nudged = place.movedBy(dx, dy);
    }
  }

  /** Whether the arrow keys move the chosen places: while there are some and the mouse is here. */
  private boolean nudgesChosen() {
    return mouseOver && !chosenShown().isEmpty();
  }

  /** The places chosen together; none any more once the map changed but by their own move. */
  private Set<Place> chosen() {
    if (!chosen.isEmpty()
        && (chosenOf.get(0) != project.game() || chosenOf.get(1) != project.getFiles())) {
      chosen = Set.of();
    }
    return chosen;
  }

  private void choose(final Collection<Place> places) {
    chosen = Set.copyOf(places);
    chosenOf = List.of(project.game(), project.getFiles());
    repaint();
  }

  /** The chosen places that show now: a kind ticked off or a mode left hides some. */
  private List<Place> chosenShown() {
    if (chosen().isEmpty()) {
      return List.of();
    }
    final Set<Place> shown = new HashSet<>(places());
    return chosen.stream().filter(shown::contains).toList();
  }

  /**
   * Lets go of the chosen places that show no more, wherever what shows changes: a kind ticked
   * off, a mode begun or left, another territory selected while its places are moved. Else a
   * choice nobody sees would take the next click, or come back with the mode.
   */
  private void keepShownChosen() {
    choose(chosenShown());
  }

  /** The shown places whose middle lies in the box on the screen, chosen with those before. */
  private void chooseIn(final Rectangle onScreen) {
    final Set<Place> all = new LinkedHashSet<>(chosenShown());
    places().stream()
        .filter(
            place -> {
              final Rectangle grip = grip(place);
              return onScreen.contains(grip.getCenterX(), grip.getCenterY());
            })
        .forEach(all::add);
    choose(all);
  }

  /** The place into the choice, or out of it when it is in. */
  private void toggleChosen(final Place place) {
    final Set<Place> all = new LinkedHashSet<>(chosenShown());
    if (!all.remove(place)) {
      all.add(place);
    }
    choose(all);
  }

  /** The chosen places moved together by so many pixels of the map, as one step; still chosen. */
  private void moveChosen(final int dx, final int dy) {
    final List<Place> group = chosenShown();
    if (moveBy(group, dx, dy)) {
      choose(group.stream().map(place -> place.movedBy(dx, dy)).toList());
    }
  }

  /** Where the places chosen together are, on the map, eg for a test. */
  List<Point> chosenPlaces() {
    return chosenShown().stream().map(Place::at).toList();
  }

  /**
   * Moves the place under the point on the screen by so many pixels of the map, as the arrow keys
   * do; nothing without a place there.
   */
  void nudgePlaceAt(final Point onScreen, final int dx, final int dy) {
    placeAt(onScreen).ifPresent(place -> nudge(place, dx, dy));
  }

  /** A key for a line being set point by point; else the key stays free for others. */
  private void bindWhileSettingPoints(final int key, final String name, final Runnable action) {
    getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, 0), name);
    getActionMap()
        .put(
            name,
            new AbstractAction() {
              @Serial private static final long serialVersionUID = 1L;

              @Override
              public boolean isEnabled() {
                return settingPoints();
              }

              @Override
              public void actionPerformed(final ActionEvent e) {
                action.run();
              }
            });
  }

  private boolean settingPoints() {
    return byPoints && drawingLine.isPresent() && !line.isEmpty();
  }

  /** A line being set or dragged: Esc drops it rather than end the tool's mode. */
  private boolean drawingNow() {
    return drawingLine.isPresent() && !line.isEmpty();
  }

  /** A map that forgets the entries used least recently beyond this many. */
  private static <K, V> Map<K, V> newRecentlyUsed(final int kept) {
    return new LinkedHashMap<>(kept + 1, 0.75f, true) {
      @Serial private static final long serialVersionUID = 1L;

      @Override
      protected boolean removeEldestEntry(final Map.Entry<K, V> eldest) {
        return size() > kept;
      }
    };
  }

  void setMode(final MapMode mode) {
    this.mode = mode;
    repaint();
  }

  // the Game view's units at the start, which the View menu switches off and on
  private boolean startingUnits = true;

  boolean showsStartingUnits() {
    return startingUnits;
  }

  void showStartingUnits() {
    startingUnits = true;
    repaint();
  }

  void hideStartingUnits() {
    startingUnits = false;
    repaint();
  }

  void showPicture() {
    showPicture = true;
    repaint();
  }

  void hidePicture() {
    showPicture = false;
    repaint();
  }

  /** What a click on a territory does. */
  void onTerritoryClick(final Consumer<String> onClick) {
    this.onClick = onClick;
  }

  /** The map's point of the last click, in the picture's pixels. */
  Point clicked() {
    return new Point(lastClick);
  }

  /** What Esc does from now on, eg end a tool's mode; empty: nothing. */
  void onEscape(final Optional<Runnable> onEscape) {
    this.onEscape = onEscape;
  }

  /**
   * Shows the selected territory's places: dragging one moves it, a click into the territory adds
   * a place for units, a right-click removes one.
   */
  void editPlaces() {
    stopEditingPlaces();
    editingPlaces = true;
    keepShownChosen();
  }

  /** Items drawn over the map, eg the Draw tool's labels, that the mouse chooses and moves. */
  interface Overlay {
    /**
     * Draws the items reaching into the region, in the map's pixels; the one dragged moved by so
     * many of them.
     */
    void paint(Graphics2D g, Rectangle region, Optional<Integer> dragged, Point by);

    /** The item at the map's point, by its number. */
    Optional<Integer> itemAt(Point onMap);

    /** A left click on the map that moved nothing. */
    void clicked(Point onMap);

    /** The item moved by so many of the map's pixels, eg dragged or by an arrow key. */
    void moved(int item, Point by);

    /** The item chosen, which Delete removes and the arrow keys move. */
    Optional<Integer> chosen();

    void remove(int item);

    /** A right click on the map, eg to remove the item there; none by default. */
    default void rightClicked(final Point onMap) {}

    /** The mouse over the map, without a button; nothing by default. */
    default void hovered(final Point onMap) {}

    /** The wheel turned by so many notches over the map's point; false: the map scrolls. */
    default boolean wheeled(final Point onMap, final double notches) {
      return false;
    }
  }

  /** A picture drawn see-through over the map's picture where it lies, in the map's pixels. */
  record Reference(BufferedImage picture, Rectangle2D at, float opacity) {}

  /** Draws the reference over the map's picture, until hidden or another editor takes the map. */
  void showReference(final Reference shown) {
    if (!reference.equals(Optional.of(shown))) {
      reference = Optional.of(shown);
      // drawn into the cached squares, so moving the map costs nothing more
      changes++;
      repaint();
    }
  }

  /** The reference drawn now, eg for a test. */
  Optional<Reference> shownReference() {
    return reference;
  }

  void hideReference() {
    if (reference.isPresent()) {
      reference = Optional.empty();
      changes++;
      repaint();
    }
  }

  /** Draws the overlay over the map, until another editor takes the map. */
  void showOverlay(final Overlay shown) {
    overlay = Optional.of(shown);
    repaint();
  }

  /** The overlay's items chosen, moved and removed with mouse and keys, until stopEditingPlaces. */
  void editOverlay() {
    stopEditingPlaces();
    editsOverlay = true;
  }

  Optional<Overlay> overlay() {
    return overlay;
  }

  void hideOverlay() {
    overlay = Optional.empty();
    editsOverlay = false;
    overlayDragged = Optional.empty();
    repaint();
  }

  /** The overlay's item the keys act on: the chosen one, while edited and the mouse is here. */
  private Optional<Integer> overlayChosen() {
    return editsOverlay && mouseOver ? overlay.flatMap(Overlay::chosen) : Optional.empty();
  }

  /**
   * Shows the decorations: dragging one moves it, a click places the misc picture given, a
   * right-click removes one.
   */
  void editDecorations(final String picture) {
    stopEditingPlaces();
    decorating = Optional.of(picture);
    keepShownChosen();
  }

  /** A line dragged with the left button goes to onLine instead of moving the map. */
  void drawLine(final Consumer<List<Point>> onLine) {
    stopEditingPlaces();
    drawingLine = Optional.of(onLine);
    lineCheck = Optional.empty();
    setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
    repaint();
  }

  /**
   * Like {@link #drawLine(Consumer)}, but each click sets a point of the line: a double-click,
   * Enter or a click on a point set before (the line then ends there) finishes it, Backspace
   * drops its last point, Esc the whole line.
   */
  void drawLineByPoints(final Consumer<List<Point>> onLine) {
    drawLine(onLine);
    byPoints = true;
  }

  /**
   * Like {@link #drawLineByPoints(Consumer)}, but a drag from no point yet draws the line
   * freehand instead, ending at the release, eg Draw's river.
   */
  void drawLineFreehandOrByPoints(final Consumer<List<Point>> onLine) {
    drawLineByPoints(onLine);
    freehandFirst = true;
  }

  /**
   * The line being set point by point, {@link #drawLineByPoints}, goes to its onLine as shape
   * makes it of the points clicked, eg rough between them, and shows so while it is set; a line
   * dragged goes as dragged.
   *
   * @param endsWith the line ends by itself with so many points, eg an arc with 3; 0 for never
   */
  void shapeLine(final UnaryOperator<List<Point>> shape, final int endsWith) {
    lineShape = Optional.of(shape);
    lineEndsWith = endsWith;
  }

  /**
   * Like {@link #drawLine(Consumer)}, but a drag from corner to corner gives the ellipse between
   * them as a closed line, its last point its first; Shift makes it round.
   */
  void drawCircle(final Consumer<List<Point>> onLine) {
    drawLine(onLine);
    byCircle = true;
  }

  /**
   * Like {@link #drawCircle(Consumer)}, the rectangle between the corners; Shift makes it a
   * square.
   */
  void drawRectangle(final Consumer<List<Point>> onLine) {
    drawLine(onLine);
    byRect = true;
  }

  /**
   * Like {@link #drawLineByPoints(Consumer)}, but the line ends closed, its last point its first,
   * with at least three corners; a drag from where no point is set yet is a freehand closed line.
   */
  void drawPolygon(final Consumer<List<Point>> onLine) {
    drawLineByPoints(onLine);
    closes = true;
  }

  /**
   * What a click or a lasso picks, in the map's pixels: a click's one point, or a lasso's closed
   * line, its last point its first; and whether Shift was down, to add it to what was picked.
   */
  record Pick(List<Point> points, boolean adds) {
    Pick {
      points = List.copyOf(points);
    }

    boolean isClick() {
      return points.size() == 1;
    }
  }

  /**
   * Like {@link #drawLine(Consumer)}, but a click gives its point and a drag a lasso, a freehand
   * closed line, to onPick, each with whether Shift was down.
   */
  void pickAreas(final Consumer<Pick> onPick) {
    drawLine(line -> {});
    picking = Optional.of(onPick);
  }

  /**
   * Like {@link #pickAreas(Consumer)}, but a drag gives the rectangle between its corners, shown
   * while dragged, eg the frame of Draw's Enlarge.
   */
  void pickFrame(final Consumer<Pick> onPick) {
    drawRectangle(line -> {});
    picking = Optional.of(onPick);
  }

  /**
   * Like {@link #drawLine(Consumer)}, but a click gives the closed line shapeAt makes around the
   * point clicked, which shows under the mouse until then; a drag moves the map.
   */
  void stampShape(
      final Function<Point, List<Point>> shapeAt, final Consumer<List<Point>> onLine) {
    drawLine(onLine);
    stamp = Optional.of(shapeAt);
  }

  /** Draws what a drag along the path so far pushes, in the map's pixels. */
  @FunctionalInterface
  interface PushPreview {
    void paint(Graphics2D onMap, List<Point> path);
  }

  /**
   * Like {@link #drawLine(Consumer)}, a circle of the reach under the mouse and the preview instead
   * of the line while dragged.
   */
  void push(
      final Consumer<List<Point>> onPush, final int reach, final PushPreview preview) {
    drawLine(onPush);
    pushReach = reach;
    pushPreview = preview;
  }

  /**
   * Like {@link #drawLine(Consumer)}, the drag shown as a band so many of the map's pixels wide:
   * what an eraser takes away.
   */
  void eraseLine(final Consumer<List<Point>> onLine, final int width) {
    drawLine(onLine);
    eraserWidth = width;
    eraserSide = Optional::empty;
  }

  /**
   * The eraser armed takes only the lines of one side of Draw's land, eg the step's: its band
   * then shows only those under it, what will go, not the band itself.
   */
  void eraseOnly(final Supplier<Optional<MapPicture.Surface>> side) {
    eraserSide = side;
  }

  // the side whose lines the eraser takes; empty: all lines, and the whole band shows
  private transient Supplier<Optional<MapPicture.Surface>> eraserSide = Optional::empty;

  // what the band dragged so far would take, by the pixel's place in the picture; kept as the
  // drag grows, so each move looks only under what it added
  private final java.util.BitSet marks = new java.util.BitSet();
  private transient @Nullable List<Point> markedLine;
  private transient @Nullable MapFiles markedFiles;
  private transient @Nullable MapPicture.Erasable markedBy;
  private int markedUpTo;

  /**
   * What the eraser's band would take, in the mark's color: the line pixels under it that the
   * eraser takes ({@link MapPicture#linesOf}, the eraser's own rule, under its own mask), found
   * move by move.
   */
  private void paintErasable(final Graphics2D g, final MapPicture.Surface side) {
    final MapFiles files = project.getFiles();
    if (files.picture().isEmpty() || files.land().isEmpty() || line.isEmpty()) {
      return;
    }
    final BufferedImage picture = files.picture().get();
    if (markedLine != line || markedFiles != files || markedBy == null) {
      // another drag, or the picture changed
      markedLine = line;
      markedFiles = files;
      markedBy = MapPicture.linesOf(picture, new Point(), files.land().get(), side);
      markedUpTo = 0;
      marks.clear();
    }
    final int wide = picture.getWidth();
    final Rectangle sheet = new Rectangle(wide, picture.getHeight());
    for (int i = Math.max(1, markedUpTo); i < line.size(); i++) {
      final Path2D part = new Path2D.Double();
      part.moveTo(line.get(i - 1).x, line.get(i - 1).y);
      part.lineTo(line.get(i).x, line.get(i).y);
      final Rectangle box = part.getBounds();
      box.grow(eraserWidth / 2 + 1, eraserWidth / 2 + 1);
      final Rectangle within = box.intersection(sheet);
      if (within.isEmpty()) {
        continue;
      }
      final boolean[] under = MapPicture.strokeMask(part, eraserWidth, within);
      for (int p = 0; p < under.length; p++) {
        final int x = within.x + p % within.width;
        final int y = within.y + p / within.width;
        if (under[p]
            && !marks.get(y * wide + x)
            && markedBy.at(x, y)
            && MapPicture.isBorderAt(picture, new Point(x, y))) {
          marks.set(y * wide + x);
        }
      }
    }
    markedUpTo = line.size();
    final Rectangle clip = g.getClipBounds();
    final int dot = (int) Math.max(1, Math.ceil(zoom));
    g.setColor(MARKED);
    for (int i = marks.nextSetBit(0); i >= 0; i = marks.nextSetBit(i + 1)) {
      final int x = (int) Math.round(i % wide * zoom);
      final int y = (int) Math.round(i / wide * zoom);
      if (clip == null || clip.intersects(x, y, dot, dot)) {
        g.fillRect(x, y, dot, dot);
      }
    }
  }

  /** The pixels the eraser's band dragged so far marks as going, eg for a test. */
  List<Point> marked() {
    final int wide = project.getFiles().size().width;
    return marks.stream().mapToObj(i -> new Point(i % wide, i / wide)).toList();
  }

  /**
   * Like {@link #eraseLine(Consumer, int)} for a brush that paints the color, eg Draw's land: its
   * round tip shows under the mouse in the color, see-through, and so does the band dragged.
   */
  void brushLine(final Consumer<List<Point>> onLine, final int width, final Color color) {
    eraseLine(onLine, width);
    brush = Optional.of(color);
  }

  /**
   * Like {@link #eraseLine(Consumer, int)}; besides, the whole border between two territories
   * shows while the mouse is on it, and a click there gives it to onBorder instead of a dot to
   * onLine.
   *
   * @param lineWidth how wide the picture's border lines are, in its pixels
   */
  void eraseLine(
      final Consumer<List<Point>> onLine,
      final int width,
      final int lineWidth,
      final Consumer<MapFiles.SharedBorder> onBorder) {
    eraseLine(onLine, width);
    borderLineWidth = lineWidth;
    this.onBorder = Optional.of(onBorder);
  }

  /** The border under the mouse while the eraser is chosen; worked out once per border. */
  private void hoverBorder(final Point onMap) {
    final MapFiles files = project.getFiles();
    final Optional<List<String>> meeting = files.territoriesMeetingAt(onMap, borderLineWidth);
    // also a pair without a border between them: asked once, not with every move of the mouse
    if (meeting.equals(hoveredPair) && hoveredBorderOf == files) {
      return;
    }
    hoveredPair = meeting;
    final Optional<Rectangle> before = hoveredBorder.map(MapFiles.SharedBorder::box);
    // shortcut: found on the Swing thread, some 100 ms for a border across a 2000 px box; in a
    // SwingWorker if a map's long borders make the mouse stutter
    hoveredBorder = meeting.flatMap(two -> files.sharedBorderAt(onMap, borderLineWidth));
    hoveredBorderOf = files;
    hoveredBorderPicture =
        hoveredBorder.map(
            border -> {
              final Rectangle box = border.box();
              final BufferedImage picture =
                  new BufferedImage(box.width, box.height, BufferedImage.TYPE_INT_ARGB);
              final int color = 0xD0000000 | (MARKED.getRGB() & 0xFFFFFF);
              for (int p = 0; p < border.between().length; p++) {
                if (border.between()[p]) {
                  picture.setRGB(p % box.width, p / box.width, color);
                }
              }
              return picture;
            });
    java.util.stream.Stream.concat(
            before.stream(), hoveredBorder.map(MapFiles.SharedBorder::box).stream())
        .forEach(
            box ->
                repaint(
                    (int) (box.x * zoom) - 2,
                    (int) (box.y * zoom) - 2,
                    (int) (box.width * zoom) + 4,
                    (int) (box.height * zoom) + 4));
  }

  /** The border a click of the eraser would take away, over the map. */
  private void paintHoveredBorder(final Graphics2D g) {
    if (hoveredBorder.isEmpty() || hoveredBorderPicture.isEmpty()) {
      return;
    }
    final Rectangle box = hoveredBorder.get().box();
    g.drawImage(
        hoveredBorderPicture.get(),
        (int) Math.round(box.x * zoom),
        (int) Math.round(box.y * zoom),
        (int) Math.round(box.width * zoom),
        (int) Math.round(box.height * zoom),
        null);
  }

  /** The border the eraser shows now, eg for a test. */
  Optional<MapFiles.SharedBorder> hoveredBorder() {
    return hoveredBorder;
  }

  /** The line set point by point goes to onLine as its shape draws it, if it has two points. */
  private void finishLine() {
    finishLine(lineShape.orElse(UnaryOperator.identity()));
  }

  private void finishLine(final UnaryOperator<List<Point>> shape) {
    final List<Point> drawn = closes ? closed(line) : List.copyOf(line);
    dropLine();
    if (drawn.size() >= (closes ? 4 : 2)) {
      drawingLine.ifPresent(onLine -> onLine.accept(shape.apply(drawn)));
    }
  }

  /** The line set by clicks, the pointer its next point, as its shape would draw it now. */
  private List<Point> shapedSoFar() {
    final List<Point> points = new ArrayList<>(line);
    pointer.filter(to -> !to.equals(line.getLast())).ifPresent(points::add);
    return lineShape
        .orElseThrow()
        .apply(closes && points.size() >= 3 ? closed(points) : List.copyOf(points));
  }

  // the point of the line within POINT_HIT screen px of the click, the last one set of several
  private OptionalInt pointAt(final Point onScreen) {
    for (int i = line.size() - 1; i >= 0; i--) {
      if (onScreen(line.get(i)).distance(onScreen) <= POINT_HIT) {
        return OptionalInt.of(i);
      }
    }
    return OptionalInt.empty();
  }

  private void dropPoint() {
    if (!line.isEmpty()) {
      line.removeLast();
    }
    if (line.isEmpty()) {
      pointer = Optional.empty();
    }
    repaint();
  }

  private void dropLine() {
    line = new ArrayList<>();
    pointer = Optional.empty();
    repaint();
  }

  /**
   * Like {@link #drawLine(Consumer)}; while dragged the line is green when cuts says it cuts the
   * selected territory, else red.
   */
  void drawLine(final Consumer<List<Point>> onLine, final Predicate<List<Point>> cuts) {
    drawLine(onLine);
    lineCheck = Optional.of(cuts);
  }

  /** Hatches the part a split would make, in the map's pixels; none clears it. */
  void setCut(final List<Polygon> part) {
    cut = List.copyOf(part);
    repaint();
  }

  private void checkLine() {
    if (line.size() >= 2 && lineCheck.isPresent()) {
      lineCuts = lineCheck.get().test(List.copyOf(line));
      repaint();
    }
  }

  /**
   * While the unit places show on every territory, a click inside the chosen territory, off its
   * places, adds one there, wherever it is, also where the unit does not wholly fit; until {@link
   * #stopEditingPlaces}.
   */
  void addUnitPlacesByClick() {
    addsUnitPlaces = true;
  }

  /** What the right-click menu's two layouts do for the territory clicked. */
  void onLayOut(final BiConsumer<MapFiles.UnitLayout, String> layOut) {
    onLayOut = Optional.of(layOut);
  }

  void stopEditingPlaces() {
    editingPlaces = false;
    addsUnitPlaces = false;
    decorating = Optional.empty();
    editsOverlay = false;
    overlayDragged = Optional.empty();
    drawingLine = Optional.empty();
    line = new ArrayList<>();
    byPoints = false;
    byCircle = false;
    byRect = false;
    closes = false;
    lassoing = false;
    freehandFirst = false;
    lineShape = Optional.empty();
    lineEndsWith = 0;
    picking = Optional.empty();
    stamp = Optional.empty();
    eraserWidth = 0;
    brush = Optional.empty();
    pushReach = 0;
    onBorder = Optional.empty();
    hoveredBorder = Optional.empty();
    hoveredPair = Optional.empty();
    hoveredBorderPicture = Optional.empty();
    pointer = Optional.empty();
    lineCheck = Optional.empty();
    lineCheckTimer.stop();
    cut = List.of();
    onStroke = Optional.empty();
    stroke = new LinkedHashSet<>();
    setCursor(Cursor.getDefaultCursor());
    dragged = null;
    boxFrom = null;
    box = Optional.empty();
    keepShownChosen();
  }

  Optional<String> getSelected() {
    return Optional.ofNullable(selected);
  }

  void setSelected(@Nullable final String territory) {
    selected = territory;
    keepShownChosen();
  }

  /** Shows the nation's land in this color until {@link #endPreview}, without a change. */
  void previewColor(final String nation, final Color color) {
    previewColors = Map.of(nation, color);
    changes++;
    repaint();
  }

  void endPreview() {
    previewColors = Map.of();
    changes++;
    repaint();
  }

  /** Whether places show to drag: of every territory, the selected one's, or the decorations. */
  private boolean showsPlaces() {
    return editingPlaces || decorating.isPresent() || !everywhere.equals(ShownPlaces.NONE);
  }

  /** Shows these places on every territory, to drag; {@link ShownPlaces#NONE} hides them. */
  void showPlaces(final ShownPlaces places) {
    everywhere = places;
    keepShownChosen();
  }

  /** Shows these territories together in the accent color, eg a nation's land; none for none. */
  void setMarked(final Set<String> territories) {
    marked = Set.copyOf(territories);
    faintlyMarked = Set.of();
    canalMarks = false;
    repaint();
  }

  /**
   * Shows a canal's territories in {@link #MARKED} on a white halo, so they stand out on any
   * picture, and the other canals' lighter.
   */
  void setCanalMarks(final Set<String> territories, final Set<String> faintly) {
    marked = Set.copyOf(territories);
    faintlyMarked = Set.copyOf(faintly);
    canalMarks = true;
    repaint();
  }

  /** Shows each territory's terrain effects as the game draws them, the one given standing out. */
  void showEffects(final Optional<String> painted) {
    showingEffects = true;
    standingOut = painted;
    repaint();
  }

  void hideEffects() {
    showingEffects = false;
    standingOut = Optional.empty();
    repaint();
  }

  /** Fills each textured territory with its texture, {@link Textures}; an own one read anew. */
  void showTextures() {
    showingTextures = true;
    textureFills = null;
    // the squares again too: an own texture's picture may be new
    changes++;
    repaint();
  }

  void hideTextures() {
    showingTextures = false;
    repaint();
  }

  /** Shows the picture without the relief, as drawn lines and the eraser change only it. */
  void hideRelief() {
    if (!hidingRelief) {
      hidingRelief = true;
      changes++;
      repaint();
    }
  }

  boolean hidesRelief() {
    return hidingRelief;
  }

  void showRelief() {
    if (hidingRelief) {
      hidingRelief = false;
      changes++;
      repaint();
    }
  }

  /** Whether the map has a relief the game draws, so the View menu offers to leave it out. */
  boolean hasRelief() {
    return project.getFiles().hasRelief() && project.getFiles().showsRelief();
  }

  boolean showsBaseTilesOnly() {
    return baseTilesOnly;
  }

  /** Shows the base tiles without the relief, until {@link #showReliefTiles}. */
  void showBaseTilesOnly() {
    baseTilesOnly = true;
    changes++;
    repaint();
  }

  void showReliefTiles() {
    baseTilesOnly = false;
    changes++;
    repaint();
  }

  /** Whether the relief is drawn over the picture: as the game does, unless hidden. */
  private boolean drawsRelief() {
    return !hidingRelief && !baseTilesOnly && project.getFiles().showsRelief();
  }

  /**
   * A left drag paints from now on, until {@link #stopEditingPlaces}: the territories it passes,
   * each once and in their order, go to onStroke at its end; a click stays a click.
   */
  void paintStrokes(final Consumer<List<String>> onStroke) {
    stopEditingPlaces();
    this.onStroke = Optional.of(onStroke);
  }

  /** Scrolls the territory into the middle of the view. */
  void scrollTo(final String territory) {
    final Point center = center(territory);
    viewport()
        .ifPresent(
            viewport -> {
              final Dimension view = viewport.getExtentSize();
              final Point origin = originIn(viewport);
              viewport.setViewPosition(
                  new Point(
                      Math.max(0, origin.x + (int) (center.x * zoom) - view.width / 2),
                      Math.max(0, origin.y + (int) (center.y * zoom) - view.height / 2)));
            });
  }

  /** The viewport that scrolls the map: its parent, or the one around the ground it lies on. */
  private Optional<JViewport> viewport() {
    return Optional.ofNullable(
        (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, this));
  }

  // where the map starts in the viewport's view: at its corner, or where its ground centers it
  private Point originIn(final JViewport viewport) {
    return viewport.getView() == this
        ? new Point()
        : SwingUtilities.convertPoint(this, 0, 0, viewport.getView());
  }

  @Override
  public Dimension getPreferredSize() {
    final Dimension size = project.getFiles().size();
    return new Dimension((int) (size.width * zoom), (int) (size.height * zoom));
  }

  @Override
  @Nullable
  public String getToolTipText(final MouseEvent event) {
    return placeAt(event.getPoint())
        .map(
            place ->
                chosen().size() > 1 && chosen.contains(place)
                    ? chosen.size()
                        + " places chosen: drag or arrow keys move them together, Esc lets go"
                    : place.marker().isPresent() || place.center()
                    ? label(place)
                        + (followsCenter(place)
                            ? ": at the center and moved with it, until dragged to a place of its"
                                + " own"
                            : ": drag or arrow keys to move")
                    : place
                            .decoration()
                            .orElse("Units " + (place.index() + 1) + " · " + place.territory())
                        + ": drag or arrow keys to move, Delete removes, right-click for more")
        .or(() -> territoryAt(event.getPoint()))
        .orElse(null);
  }

  private Optional<String> territoryAt(final Point point) {
    return project.getFiles().territoryAt(point.x / zoom, point.y / zoom);
  }

  /**
   * The colors and outlines from squares drawn once until something they show changes, so moving
   * the map only copies them; the badges and units above them anew.
   */
  @Override
  protected void paintComponent(final Graphics graphics) {
    final Graphics2D g = (Graphics2D) graphics.create();
    followFiles();
    // the screen's own scale, eg 1.5 at 150 %: squares of as many pixels stay sharp
    final double screenScale = g.getTransform().getScaleX();
    final LayerKey drawn =
        new LayerKey(
            zoom,
            screenScale,
            mode,
            showPicture,
            selected,
            marked,
            faintlyMarked,
            canalMarks,
            showingTextures,
            changes,
            project.getFiles(),
            overview);
    if (!drawn.equals(layerOf)) {
      layer.clear();
      layerOf = drawn;
      neighbours =
          mode == MapMode.CONNECTIONS && selected != null
              ? MapXml.neighbors(project.game(), selected)
              : Set.of();
    }
    final Rectangle visible =
        Optional.ofNullable(g.getClipBounds()).orElseGet(() -> new Rectangle(getSize()));
    for (int column = visible.x / LAYER_SIZE;
        column * LAYER_SIZE < visible.x + visible.width;
        column++) {
      for (int row = visible.y / LAYER_SIZE; row * LAYER_SIZE < visible.y + visible.height; row++) {
        g.drawImage(
            layer.computeIfAbsent(
                new Point(column, row), square -> newLayerSquare(square, screenScale)),
            column * LAYER_SIZE,
            row * LAYER_SIZE,
            LAYER_SIZE,
            LAYER_SIZE,
            null);
      }
    }
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    final Rectangle visibleOnMap =
        new Rectangle(
            (int) (visible.x / zoom),
            (int) (visible.y / zoom),
            (int) Math.ceil(visible.width / zoom),
            (int) Math.ceil(visible.height / zoom));
    final List<String> shown = shownIn(visibleOnMap);
    overlay.ifPresent(
        o -> {
          final Graphics2D onMap = (Graphics2D) g.create();
          onMap.scale(zoom, zoom);
          o.paint(onMap, visibleOnMap, overlayDragged, overlayDraggedBy);
          onMap.dispose();
        });
    shown.forEach(territory -> paintBadges(g, territory));
    if (mode == MapMode.GAME) {
      shown.forEach(territory -> paintGameMarkers(g, territory));
      paintReadableNames(g, visible);
    }
    if (showingEffects) {
      final Font letters = getFont().deriveFont(Font.BOLD, 11f);
      shown.forEach(territory -> paintEffects(g, territory, letters));
    }
    paintStroke(g);
    places().stream()
        .filter(place -> onScreen(place).intersects(visible))
        .forEach(place -> paintPlace(g, place));
    box.ifPresent(
        choosing -> {
          g.setColor(withAlpha(ACTIVE_PLACE, 0x30));
          g.fill(choosing);
          g.setColor(ACTIVE_PLACE);
          g.setStroke(
              new BasicStroke(
                  1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] {6, 4}, 0));
          g.draw(choosing);
        });
    paintVeil(g, visible);
    paintCut(g);
    paintHoveredBorder(g);
    paintLine(g);
    paintStamp(g);
    g.dispose();
  }

  /** While a line cuts, a white veil over all but the selected territory, so it stands out. */
  private void paintVeil(final Graphics2D g, final Rectangle visible) {
    if (drawingLine.isEmpty() || lineCheck.isEmpty() || selected == null) {
      return;
    }
    // even-odd: the outlines are holes in the veil
    final Path2D veil = new Path2D.Double(Path2D.WIND_EVEN_ODD);
    veil.append(visible, false);
    final AffineTransform toScreen = AffineTransform.getScaleInstance(zoom, zoom);
    project
        .getFiles()
        .polygons()
        .getOrDefault(selected, List.of())
        .forEach(shape -> veil.append(shape.getPathIterator(toScreen), false));
    g.setColor(withAlpha(Color.WHITE, 0x73));
    g.fill(veil);
  }

  private void paintCut(final Graphics2D g) {
    final AffineTransform toScreen = AffineTransform.getScaleInstance(zoom, zoom);
    g.setPaint(hatch(8, Theme.getAccentColor()));
    cut.forEach(part -> g.fill(toScreen.createTransformedShape(part)));
  }

  /** Accent stripes repeating every so many units of the graphics, for a part set apart. */
  private static TexturePaint hatch(final double every, final Color color) {
    final BufferedImage stripes = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = stripes.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(color);
    g.setStroke(new BasicStroke(2));
    // the corners too, so the stripes run on across tiles
    g.drawLine(-1, 9, 9, -1);
    g.drawLine(-1, 1, 1, -1);
    g.drawLine(7, 9, 9, 7);
    g.dispose();
    return new TexturePaint(stripes, new Rectangle2D.Double(0, 0, every, every));
  }

  /**
   * The line being drawn: a dashed core on a dark halo with round ends; with a check, green when it
   * cuts the selected territory, else red, and saying so at its end.
   */
  private void paintLine(final Graphics2D g) {
    // a line set by clicks: its points marked, the segment to the pointer thinner, still to come
    final Optional<Point> loose =
        byPoints && !lassoing && !line.isEmpty() ? pointer : Optional.empty();
    final List<Point> shown = new ArrayList<>(line);
    loose.ifPresent(shown::add);
    if (shown.size() < 2) {
      return;
    }
    if (pushReach > 0) {
      final Graphics2D onMap = (Graphics2D) g.create();
      onMap.scale(zoom, zoom);
      // see-through, so the lines it moves still show under it
      onMap.setColor(seeThrough(MARKED));
      pushPreview.paint(onMap, List.copyOf(line));
      onMap.dispose();
      return;
    }
    final Path2D path = new Path2D.Double();
    // a shaped line shows whole as it will be drawn, the part to the pointer too
    final boolean shaped = byPoints && !lassoing && lineShape.isPresent();
    final List<Point> drawnLine = shaped ? shapedSoFar() : outlined(line);
    path.moveTo(drawnLine.get(0).x * zoom, drawnLine.get(0).y * zoom);
    drawnLine.stream().skip(1).forEach(p -> path.lineTo(p.x * zoom, p.y * zoom));
    final Color tint =
        lineCheck.isEmpty()
            ? Color.DARK_GRAY
            : lineCuts ? Theme.getSuccessColor() : Theme.getDangerColor();
    final Color halo = new Color(0, 0, 0, 0xC0);
    // a dark halo under a white line shows on land, sea and the selected (accent) border alike
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    if (eraserWidth > 0 && brush.isEmpty() && eraserSide.get().isPresent()) {
      // only what will go: the band itself would promise more, eg the coast under it
      paintErasable(g, eraserSide.get().get());
      return;
    }
    if (eraserWidth > 0) {
      // the band the eraser clears, see-through so the lines under it still show
      final float band = (float) Math.max(2, eraserWidth * zoom);
      g.setColor(halo);
      g.setStroke(new BasicStroke(band + 2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(path);
      g.setColor(brush.map(MapCanvas::seeThrough).orElse(new Color(0xFF, 0xFF, 0xFF, 0xB0)));
      g.setStroke(new BasicStroke(band, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.draw(path);
      return;
    }
    paintDashed(g, path, tint);
    loose.filter(to -> !shaped).ifPresent(
        to -> {
          final Line2D segment =
              new Line2D.Double(
                  line.getLast().x * zoom, line.getLast().y * zoom, to.x * zoom, to.y * zoom);
          g.setColor(halo);
          g.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          g.draw(segment);
          g.setColor(Color.WHITE);
          g.setStroke(
              new BasicStroke(
                  2, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] {6, 4}, 0));
          g.draw(segment);
        });
    g.setStroke(new BasicStroke(2));
    for (final Point end :
        byPoints && !lassoing ? line : List.of(line.getFirst(), line.getLast())) {
      final Ellipse2D handle = new Ellipse2D.Double(end.x * zoom - 6, end.y * zoom - 6, 12, 12);
      g.setColor(tint);
      g.fill(handle);
      g.setColor(halo);
      g.draw(handle);
    }
    if (lineCheck.isPresent()) {
      final Point end = shown.get(shown.size() - 1);
      paintBadge(
          g,
          lineCuts ? "Cuts in two" : "Start and end outside " + Objects.toString(selected, "it"),
          (int) (end.x * zoom),
          (int) (end.y * zoom) - 20);
    }
  }

  /** A dashed core on a dark halo with round ends, as a line being drawn shows. */
  private static void paintDashed(final Graphics2D g, final Path2D path, final Color tint) {
    g.setColor(new Color(0, 0, 0, 0xC0));
    g.setStroke(new BasicStroke(8, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(path);
    g.setColor(Color.WHITE);
    g.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.draw(path);
    g.setColor(tint);
    g.setStroke(
        new BasicStroke(
            4, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, new float[] {10, 6}, 0));
    g.draw(path);
  }

  /** The shape a click would stamp, under the mouse; a brush's tip filled in its color. */
  private void paintStamp(final Graphics2D g) {
    stampUnderMouse()
        .map(this::onScreen)
        .ifPresent(
            shape ->
                brush.ifPresentOrElse(
                    color -> {
                      g.setRenderingHint(
                          RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                      g.setColor(seeThrough(color));
                      g.fill(shape);
                      paintRing(g, shape);
                    },
                    () -> {
                      if (pushReach > 0) {
                        // how far a push reaches: a fine ring, calm over the borders it moves
                        g.setRenderingHint(
                            RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                        paintRing(g, shape);
                      } else {
                        paintDashed(g, shape, Color.DARK_GRAY);
                      }
                    }));
  }

  // dark under light, so the edge shows on land and sea alike
  private static void paintRing(final Graphics2D g, final Shape shape) {
    g.setColor(new Color(0, 0, 0, 0x90));
    g.setStroke(new BasicStroke(3));
    g.draw(shape);
    g.setColor(Color.WHITE);
    g.setStroke(new BasicStroke(1));
    g.draw(shape);
  }

  private static Color seeThrough(final Color color) {
    return new Color(color.getRed(), color.getGreen(), color.getBlue(), 0xA0);
  }

  private Optional<List<Point>> stampUnderMouse() {
    final int reach = brush.isPresent() ? (eraserWidth + 1) / 2 : pushReach;
    return reach > 0
        ? pointer.map(
            p -> ellipse(new Point(p.x - reach, p.y - reach), new Point(p.x + reach, p.y + reach)))
        : stamp.flatMap(shapeAt -> pointer.map(shapeAt));
  }

  /**
   * Whether a shape shows under the mouse: one to stamp, how far a push reaches, or a brush's tip.
   */
  private boolean showsUnderMouse() {
    return stamp.isPresent() || pushReach > 0 || brush.isPresent();
  }

  private Point onMap(final Point onScreen) {
    return new Point((int) Math.round(onScreen.x / zoom), (int) Math.round(onScreen.y / zoom));
  }

  /** The stamp's preview where the mouse is now, as a zoom moved the map under it. */
  private void followMouse() {
    if (showsUnderMouse() && !GraphicsEnvironment.isHeadless()) {
      Optional.ofNullable(getMousePosition()).ifPresent(this::followMouse);
    }
  }

  /** The stamp's preview at the mouse, eg after a zoom moved the map under it. */
  private void followMouse(final Point onScreen) {
    if (showsUnderMouse()) {
      final Rectangle changed = stampOnScreen();
      pointer = Optional.of(onMap(onScreen));
      changed.add(stampOnScreen());
      repaint(changed);
    }
  }

  /** The closed line in screen pixels. */
  private Path2D onScreen(final List<Point> shape) {
    final Path2D path = new Path2D.Double();
    path.moveTo(shape.getFirst().x * zoom, shape.getFirst().y * zoom);
    shape.stream().skip(1).forEach(p -> path.lineTo(p.x * zoom, p.y * zoom));
    return path;
  }

  /** Where the stamp under the mouse shows on the screen, with its halo; empty without one. */
  private Rectangle stampOnScreen() {
    final Rectangle shown =
        stampUnderMouse().map(s -> onScreen(s).getBounds()).orElseGet(Rectangle::new);
    shown.grow(6, 6);
    return shown;
  }

  /** The ellipse between two corners as a closed line, in the map's pixels. */
  static List<Point> ellipse(final Point from, final Point to) {
    final Rectangle2D box = new Rectangle2D.Double();
    box.setFrameFromDiagonal(from, to);
    final List<Point> points = new ArrayList<>();
    final double[] at = new double[6];
    final Ellipse2D shape =
        new Ellipse2D.Double(box.getX(), box.getY(), box.getWidth(), box.getHeight());
    for (final PathIterator i = shape.getPathIterator(null, 0.5); !i.isDone(); i.next()) {
      if (i.currentSegment(at) != PathIterator.SEG_CLOSE) {
        final Point point = new Point((int) Math.round(at[0]), (int) Math.round(at[1]));
        if (points.isEmpty() || !points.getLast().equals(point)) {
          points.add(point);
        }
      }
    }
    if (!points.getLast().equals(points.getFirst())) {
      points.add(points.getFirst());
    }
    return points;
  }

  /** The line dragged as the tool gives it: an ellipse or rectangle by its corners, or as is. */
  private List<Point> outlined(final List<Point> dragged) {
    if (byCircle) {
      return ellipse(dragged.getFirst(), dragged.getLast());
    }
    return byRect ? rectangle(dragged.getFirst(), dragged.getLast()) : dragged;
  }

  /** The rectangle between two corners as a closed line, in the map's pixels. */
  static List<Point> rectangle(final Point from, final Point to) {
    final Rectangle box = new Rectangle(from);
    box.add(to);
    final Point first = box.getLocation();
    return List.of(
        first,
        new Point(box.x + box.width, box.y),
        new Point(box.x + box.width, box.y + box.height),
        new Point(box.x, box.y + box.height),
        first);
  }

  /** The line with its first point again at its end. */
  private static List<Point> closed(final List<Point> open) {
    final List<Point> line = new ArrayList<>(open);
    if (!line.isEmpty() && !line.getLast().equals(line.getFirst())) {
      line.add(line.getFirst());
    }
    return List.copyOf(line);
  }

  /** The corner that makes the box from the first one a square, for a round circle. */
  private static Point squared(final Point from, final Point to) {
    final int side = Math.max(Math.abs(to.x - from.x), Math.abs(to.y - from.y));
    return new Point(
        from.x + (to.x < from.x ? -side : side), from.y + (to.y < from.y ? -side : side));
  }

  /** Where on the screen the last segment, to the pointer, is drawn, with its halo and handle. */
  private Rectangle lastSegment() {
    final Rectangle segment = new Rectangle(onScreen(line.getLast()));
    pointer.ifPresent(p -> segment.add(onScreen(p)));
    if (lineShape.isPresent()) {
      // a shaped line moves with the pointer from where it leaves the line of the points set
      final List<Point> set = lineShape.get().apply(List.copyOf(line));
      final List<Point> all = shapedSoFar();
      int same = 0;
      while (same < Math.min(set.size(), all.size()) && set.get(same).equals(all.get(same))) {
        same++;
      }
      final int from = Math.max(0, same - 1);
      set.subList(from, set.size()).forEach(p -> segment.add(onScreen(p)));
      all.subList(from, all.size()).forEach(p -> segment.add(onScreen(p)));
    }
    segment.grow(LINE_REACH, LINE_REACH);
    return segment;
  }

  private Point onScreen(final Point onMap) {
    return new Point((int) Math.round(onMap.x * zoom), (int) Math.round(onMap.y * zoom));
  }

  /**
   * The decorations while they are edited, else the selected territory's places while they are,
   * the units' in their order first, then the markers the game draws there or the files place.
   */
  private List<Place> places() {
    final List<Place> places = new ArrayList<>();
    if (decorating.isPresent()) {
      project
          .getFiles()
          .places()
          .decorations()
          .forEach(
              (picture, points) -> {
                for (int i = 0; i < points.size(); i++) {
                  places.add(
                      new Place(
                          Optional.empty(), Optional.of(picture), i, points.get(i), "", false));
                }
              });
      return places;
    }
    final boolean editingSelected =
        editingPlaces && selected != null && project.getFiles().polygons().containsKey(selected);
    // the selected territory's own above, not twice
    shownPlaces().stream()
        .filter(place -> !(editingSelected && place.territory().equals(selected)))
        .forEach(places::add);
    if (editingSelected) {
      addPlaces(places, selected, ShownPlaces.SELECTED);
    }
    return places;
  }

  /** The shown places of every territory, worked out once per change: big maps have 700+. */
  private List<Place> shownPlaces() {
    final List<Object> of = List.of(project.game(), project.getFiles(), everywhere);
    if (shownPlacesOf.size() != of.size()
        || shownPlacesOf.get(0) != of.get(0)
        || shownPlacesOf.get(1) != of.get(1)
        || !shownPlacesOf.get(2).equals(everywhere)) {
      final List<Place> places = new ArrayList<>();
      if (!everywhere.equals(ShownPlaces.NONE)) {
        project.getFiles().polygons().keySet().forEach(t -> addPlaces(places, t, everywhere));
      }
      shownPlaces = List.copyOf(places);
      shownPlacesOf = of;
    }
    return shownPlaces;
  }

  /** The territory's places of these kinds: units in their order, its center, the markers. */
  private void addPlaces(final List<Place> places, final String territory, final ShownPlaces of) {
    if (of.shows(PlaceKind.UNITS)) {
      final List<Point> units = unitPlacesOf(territory);
      for (int i = 0; i < units.size(); i++) {
        places.add(
            new Place(Optional.empty(), Optional.empty(), i, units.get(i), territory, false));
      }
    }
    final Game game = project.game();
    final MapFiles files = project.getFiles();
    for (final Marker marker : Marker.values()) {
      // a save keeps no other
      if (of.shows(marker)
          && (files.draws(game, marker, territory)
              || (marker.keepsUnused()
                  && files.places().markers(marker).containsKey(territory)))) {
        final List<Point> points = files.markerPlaces(game, marker, territory);
        for (int i = 0; i < marker.count(game, territory); i++) {
          places.add(
              new Place(
                  Optional.of(marker),
                  Optional.empty(),
                  i,
                  points.get(Math.min(i, points.size() - 1)),
                  territory,
                  false));
        }
      }
    }
    // last, so above a flag that sits at the center until it has a place of its own
    if (of.shows(PlaceKind.CENTERS)) {
      places.add(
          new Place(Optional.empty(), Optional.empty(), 0, center(territory), territory, true));
    }
  }

  // the markers the game draws as a picture from its top left: grabbed anywhere on the picture
  private static final Set<Marker> FLAGS =
      EnumSet.of(
          Marker.CAPITAL, Marker.VICTORY_CITY, Marker.BLOCKADE, Marker.CONVOY, Marker.KAMIKAZE);

  /**
   * Whether the game draws the place's marker at the territory's center for want of a line in its
   * file, so that it follows the center: a sea zone's blockade, convoy or kamikaze flag.
   */
  private boolean followsCenter(final Place place) {
    return place
        .marker()
        .filter(m -> m == Marker.BLOCKADE || m == Marker.CONVOY || m == Marker.KAMIKAZE)
        .filter(
            m ->
                project
                    .getFiles()
                    .places()
                    .markers(m)
                    .getOrDefault(place.territory(), List.of())
                    .isEmpty())
        .isPresent();
  }

  /**
   * The place on the screen, moved while it is dragged: a unit's square, a flag's picture, another
   * marker's dot or a decoration's picture.
   */
  private Rectangle onScreen(final Place place) {
    final Optional<Rectangle> drawn = drawn(place);
    final Rectangle grip = grip(place, drawn);
    return drawn
        .filter(d -> place.marker().filter(FLAGS::contains).isPresent())
        .map(
            d -> {
              final Rectangle flag = scaled(d);
              final Point by = dragOf(place);
              flag.translate(by.x, by.y);
              // zoomed far out the dot is the bigger one
              return flag.union(grip);
            })
        .orElse(grip);
  }

  /** What the game draws at a marker's place, on the map; asked once, as it looks for a file. */
  private Optional<Rectangle> drawn(final Place place) {
    return place
        .marker()
        .map(
            m ->
                project
                    .getFiles()
                    .markerDrawn(project.game(), m, place.territory(), place.at()));
  }

  /** As {@link #onScreen}, but of a flag only the dot on its middle. */
  private Rectangle grip(final Place place) {
    return grip(place, drawn(place));
  }

  private Rectangle grip(final Place place, final Optional<Rectangle> drawn) {
    final Point by = dragOf(place);
    // a name or value on the middle of its text, not on its left end, eg over a unit's square
    final Point at =
        drawn.map(d -> new Point(d.x + d.width / 2, d.y + d.height / 2)).orElse(place.at());
    final int x = (int) (at.x * zoom) + by.x;
    final int y = (int) (at.y * zoom) + by.y;
    if (place.marker().isPresent() || place.center()) {
      return new Rectangle(x - PLACE_DOT, y - PLACE_DOT, 2 * PLACE_DOT, 2 * PLACE_DOT);
    }
    final Dimension size = place.decoration().map(this::decorationSize).orElse(unitSize);
    return new Rectangle(
        x, y, (int) Math.round(size.width * zoom), (int) Math.round(size.height * zoom));
  }

  /** How far the place is dragged now, on the screen: the one grabbed and, chosen, the others. */
  private Point dragOf(final Place place) {
    return dragged != null
            && (place.equals(dragged) || (chosen().contains(dragged) && chosen.contains(place)))
        ? draggedBy
        : new Point();
  }

  /** The size of the decoration's picture on the map; a small square for one that is missing. */
  private Dimension decorationSize(final String picture) {
    return decorationPicture(picture)
        .map(image -> new Dimension(image.getWidth(null), image.getHeight(null)))
        .orElse(new Dimension(MISSING_DECORATION, MISSING_DECORATION));
  }

  private Optional<Image> decorationPicture(final String picture) {
    return project
        .getFiles()
        .miscFolder()
        .flatMap(
            misc -> decorationPictures.computeIfAbsent(misc.resolve(picture), MapCanvas::read));
  }

  /**
   * The territory's name, value, capital flag, victory city and comment, and a sea zone's
   * kamikaze, blockade and convoy markers, as the game draws them, at their places or where the
   * game falls back to without one ({@link MapFiles#gameMarkerPlace}); what Map look's "On the
   * map" says the game shows.
   */
  private void paintGameMarkers(final Graphics2D g, final String territory) {
    final MapFiles files = project.getFiles();
    final Game game = project.game();
    final Look look = look(territory);
    // under the names, as the game draws them (IDrawable.DrawLevel)
    for (final Marker zone : List.of(Marker.KAMIKAZE, Marker.BLOCKADE, Marker.CONVOY)) {
      if (zone.isOn(game, territory)) {
        files
            .gameMarkerPlace(game, zone, territory)
            .ifPresent(at -> paintGameMarker(g, zone, territory, at, 1f));
      }
    }
    // zoomed out the names are drawn at a size to read, all at once ({@link #readableNames})
    if (namesAsInGame() && showsName(territory, look.water())) {
      files
          .gameMarkerPlace(game, Marker.NAME, territory)
          .ifPresent(at -> paintGameMarker(g, Marker.NAME, territory, at, 1f));
    }
    if (files.draws(game, Marker.VALUE, territory)
        && files.shows(MapData.PROPERTY_MAP_SHOWRESOURCES, true)) {
      files
          .gameMarkerPlace(game, Marker.VALUE, territory)
          .ifPresent(at -> paintGameMarker(g, Marker.VALUE, territory, at, 1f));
    }
    if (MapXml.isCapital(game, territory)
        && files.shows(MapData.PROPERTY_MAP_SHOWCAPITOLMARKERS, true)) {
      files
          .gameMarkerPlace(game, Marker.CAPITAL, territory)
          .ifPresent(at -> paintGameMarker(g, Marker.CAPITAL, territory, at, 1f));
    }
    if (MapXml.isVictoryCity(game, territory)) {
      files
          .gameMarkerPlace(game, Marker.VICTORY_CITY, territory)
          .ifPresent(at -> paintGameMarker(g, Marker.VICTORY_CITY, territory, at, 1f));
    }
    if (files.shows(MapData.PROPERTY_MAP_SHOWCOMMENTS, true)) {
      files
          .gameMarkerPlace(game, Marker.COMMENT, territory)
          .ifPresent(at -> paintGameMarker(g, Marker.COMMENT, territory, at, 1f));
    }
  }

  // a sea zone's name needs both boxes, and no name shows that the map says not to draw
  private boolean showsName(final String territory, final boolean water) {
    final MapFiles files = project.getFiles();
    return files.shows(MapData.PROPERTY_MAP_SHOWTERRITORYNAMES, true)
        && (!water || files.shows(MapData.PROPERTY_MAP_SHOWSEAZONENAMES, false))
        && !files.listed(MapFiles.HIDDEN_NAMES).contains(territory);
  }

  // whether the game's own name font is big enough on screen at this zoom to read
  private boolean namesAsInGame() {
    return MapFiles.NAME_FONT.getSize2D() * zoom >= LEAST_NAME;
  }

  /**
   * The territories' names at a size to read while the map is zoomed out, where the game's font
   * would be too small on screen: each around the middle of where the game draws it, the biggest
   * territories first, none over another nor much bigger than its territory ({@link
   * PlacedName#place}), so more show as the zoom grows. In screen pixels; worked out once per
   * zoom and change. What the game shows and the name places stay as they are.
   */
  List<PlacedName> readableNames() {
    final Game game = project.game();
    final MapFiles files = project.getFiles();
    if (namesAsInGame()) {
      return List.of();
    }
    if (readableAt != zoom || readableGame != game || readableFiles != files) {
      readableAt = zoom;
      readableGame = game;
      readableFiles = files;
      final Map<String, Rectangle> bounds = new HashMap<>();
      files
          .polygons()
          .forEach(
              (territory, outlines) ->
                  outlines.stream()
                      .map(Polygon::getBounds)
                      .reduce(Rectangle::union)
                      .ifPresent(box -> bounds.put(territory, box)));
      final List<PlacedName.Wanted> wanted = new ArrayList<>();
      // once for all: asked per territory, the sea zones are a walk through the whole game each
      final Set<String> seaZones = MapXml.seaZones(game);
      MapXml.territories(game).stream()
          .filter(bounds::containsKey)
          .filter(territory -> showsName(territory, seaZones.contains(territory)))
          .sorted(
              Comparator.comparingLong(
                  territory -> -(long) bounds.get(territory).width * bounds.get(territory).height))
          .forEach(
              territory ->
                  files
                      .gameMarkerPlace(game, Marker.NAME, territory)
                      .map(at -> files.markerMiddle(game, Marker.NAME, territory, at))
                      .ifPresent(
                          middle -> {
                            final Rectangle box = bounds.get(territory);
                            wanted.add(
                                new PlacedName.Wanted(
                                    territory,
                                    middle.x * zoom,
                                    middle.y * zoom,
                                    Optional.of(
                                        new Rectangle2D.Double(
                                            box.x * zoom,
                                            box.y * zoom,
                                            box.width * zoom,
                                            box.height * zoom))));
                          }));
      readable = PlacedName.place(wanted, getFontMetrics(READABLE_NAME), NAME_GAP, 0);
      readableWanted = wanted.size();
    }
    return readable;
  }

  /**
   * How many of the Game view's names zoomed out leaves out, as they would lie over another or
   * be much wider than their territory ({@link #readableNames}); 0 while all show.
   */
  int hiddenNames() {
    if (mode != MapMode.GAME || namesAsInGame()) {
      return 0;
    }
    final int shown = readableNames().size();
    return readableWanted - shown;
  }

  private void paintReadableNames(final Graphics2D g, final Rectangle visible) {
    g.setFont(READABLE_NAME);
    g.setColor(Color.BLACK);
    for (final PlacedName each : readableNames()) {
      if (each.box().intersects(visible)) {
        g.drawString(each.name(), each.x(), each.y());
      }
    }
  }

  /**
   * One marker as the game draws it at the place: its picture with its top left there, scaled
   * with the map; a text in the map's name font from its left end on the baseline, in black as
   * the game draws it, a value's picture where the map has one.
   */
  private void paintGameMarker(
      final Graphics2D g, final Marker marker, final String territory, final Point at, final float alpha) {
    final MapFiles files = project.getFiles();
    final Game game = project.game();
    final Rectangle drawn = files.markerDrawn(game, marker, territory, at);
    final Rectangle on = scaled(drawn);
    final Composite before = g.getComposite();
    if (alpha < 1f) {
      g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
    }
    final Optional<Image> picture =
        files.markerPicture(game, marker, territory).flatMap(this::markerPicture);
    if (picture.isPresent()) {
      g.drawImage(picture.get(), on.x, on.y, on.width, on.height, null);
    } else if (marker == Marker.NAME || marker == Marker.VALUE || marker == Marker.COMMENT) {
      // not in a picture of the map where the game's font is too small to read: a value of 2 px
      // would be a speck in it; the names are drawn readable apart (readableNames)
      if (still.isEmpty() || namesAsInGame()) {
        final String text =
            marker == Marker.VALUE
                ? String.valueOf(MapXml.production(game, territory))
                : territory;
        g.setFont(MapFiles.NAME_FONT.deriveFont((float) (MapFiles.NAME_FONT.getSize2D() * zoom)));
        g.setColor(Color.BLACK);
        final int baseline = on.y + (int) Math.round(g.getFontMetrics().getAscent());
        g.drawString(text, on.x, baseline);
      }
    } else {
      // a marker the game has no picture for either: its letter in a badge of the game's size
      g.setColor(BADGE);
      g.fillOval(on.x, on.y, on.width, on.height);
      g.setColor(BADGE_TEXT);
      g.setFont(getFont().deriveFont(Font.BOLD, Math.max(9f, on.height * 0.5f)));
      final FontMetrics metrics = g.getFontMetrics();
      g.drawString(
          marker.getLetter(),
          on.x + (on.width - metrics.stringWidth(marker.getLetter())) / 2,
          on.y + (on.height + metrics.getAscent() - metrics.getDescent()) / 2);
    }
    g.setComposite(before);
  }

  private Rectangle scaled(final Rectangle onMap) {
    return new Rectangle(
        (int) Math.round(onMap.x * zoom),
        (int) Math.round(onMap.y * zoom),
        (int) Math.max(1, Math.round(onMap.width * zoom)),
        (int) Math.max(1, Math.round(onMap.height * zoom)));
  }

  // the markers' pictures by their file, read once: flags, PU coins, misc markers
  private final transient Map<String, Optional<Image>> markerPictures = new HashMap<>();

  private Optional<Image> markerPicture(final URL picture) {
    return markerPictures.computeIfAbsent(
        picture.toString(),
        key -> {
          try {
            return Optional.ofNullable(ImageIO.read(picture));
          } catch (final IOException e) {
            return Optional.empty();
          }
        });
  }

  /** How the marker or center is called, with its number for effects, and its territory. */
  private static String label(final Place place) {
    final String name =
        place
            .marker()
            .map(m -> m == Marker.EFFECT ? m.getLabel() + " " + (place.index() + 1) : m.getLabel())
            .orElse("Center");
    return name + " · " + place.territory();
  }

  /**
   * The place at the point on the screen, the markers above the units; a flag's picture only where
   * no other place is, so a unit place under a big flag is still grabbed.
   */
  private Optional<Place> placeAt(final Point point) {
    return placeAt(point, this::grip)
        .or(
            () ->
                placeAt(
                    point,
                    place ->
                        place.marker().filter(FLAGS::contains).isPresent()
                            ? onScreen(place)
                            : new Rectangle()));
  }

  private Optional<Place> placeAt(final Point point, final Function<Place, Rectangle> area) {
    final List<Place> places = places();
    for (int i = places.size() - 1; i >= 0; i--) {
      if (area.apply(places.get(i)).contains(point)) {
        return Optional.of(places.get(i));
      }
    }
    return Optional.empty();
  }

  /**
   * The places moved by so many pixels of the map, all as one step; false, and none moved, when
   * the file of one of them does not read: places chosen together stay together.
   */
  private boolean moveBy(final Collection<Place> places, final int dx, final int dy) {
    final boolean refused =
        places.stream()
            .filter(place -> place.decoration().isEmpty() && !place.center())
            .map(place -> place.marker().map(Marker::getFile).orElse(MapFiles.PLACEMENTS))
            .distinct()
            .anyMatch(this::refusesPlaces);
    if (refused) {
      return false;
    }
    final Game game = project.game();
    project.editFiles(
        files -> {
          MapFiles moved = files;
          // the centers last: places not yet in a file are found from the center, and each is
          // moved from where it shows now
          for (final Place place : places.stream().filter(place -> !place.center()).toList()) {
            moved = moved(moved, game, place.movedBy(dx, dy));
          }
          for (final Place place : places.stream().filter(Place::center).toList()) {
            moved = moved(moved, game, place.movedBy(dx, dy));
          }
          return moved;
        });
    return true;
  }

  /** The files with the place at the point it has here. */
  private static MapFiles moved(final MapFiles files, final Game game, final Place place) {
    final String territory = place.territory();
    if (place.decoration().isPresent()) {
      final String picture = place.decoration().get();
      final List<Point> moved =
          new ArrayList<>(files.places().decorations().getOrDefault(picture, List.of()));
      moved.set(place.index(), place.at());
      return files.withDecorations(picture, moved);
    } else if (place.center()) {
      return files.withCenter(territory, place.at());
    } else if (place.marker().isPresent()) {
      return files.withMarkerPlace(
          game, place.marker().get(), territory, place.index(), place.at());
    }
    final List<Point> moved = new ArrayList<>(files.unitPlaces(territory));
    moved.set(place.index(), place.at());
    return files.withUnitPlaces(territory, moved);
  }

  /**
   * Whether places of this file stay as they are because the file does not read ({@link
   * MapProject#whyNoPlaces}); says so then, with the way to Files.
   */
  private boolean refusesPlaces(final String fileName) {
    final Optional<String> why = project.whyNoPlaces(fileName);
    why.ifPresent(
        text ->
            Dialogs.toast(
                this, text, "Files", () -> MapMakerWindow.openTool(this, "Files", null)));
    return why.isPresent();
  }

  /**
   * The right-click menu for the places shown in the territory at the point on the screen: a unit
   * place added there or the one under the mouse removed, the side its extra units go to, and for
   * each shown marker the game draws there, in the Places menu's order ({@link Marker#IN_MENUS}),
   * its place put at the point, or the set one under the mouse taken back to its found place.
   * Empty where no places show, and for decorations.
   */
  Optional<JPopupMenu> placesMenu(final Point point) {
    final Optional<Place> on = placeAt(point);
    final Optional<String> where = on.map(Place::territory).or(() -> territoryAt(point));
    if (decorating.isPresent() || where.isEmpty()) {
      return Optional.empty();
    }
    final String territory = where.get();
    final ShownPlaces shown =
        editingPlaces && territory.equals(selected) ? ShownPlaces.SELECTED : everywhere;
    final JPopupMenu menu = new JPopupMenu();
    if (shown.shows(PlaceKind.UNITS)) {
      menu.add("Add a unit place here").addActionListener(e -> addUnitPlace(territory, point));
      // the last one stays, as the game needs one
      on.filter(place -> place.marker().isEmpty() && !place.center())
          .filter(place -> unitPlacesOf(territory).size() > 1)
          .ifPresent(
              place ->
                  menu.add("Remove this unit place")
                      .addActionListener(e -> removeUnitPlace(territory, place.index())));
      final boolean toLeft = project.getFiles().overflowsToLeft(territory);
      final JMenuItem flip = menu.add("Units overflow to the " + (toLeft ? "right" : "left"));
      flip.setToolTipText(
          "Stacks of units beyond the last unit place go on beside it: now to the "
              + (toLeft ? "left" : "right")
              + ", as the arrow there shows");
      flip.addActionListener(e -> flipOverflow(territory));
      onLayOut.ifPresent(
          layOut -> {
            menu.add("Lay out round the center")
                .addActionListener(e -> layOut.accept(MapFiles.UnitLayout.SQUEEZE, territory));
            menu.add("Lay out in rows below the center")
                .addActionListener(e -> layOut.accept(MapFiles.UnitLayout.GRID, territory));
          });
    }
    final Game game = project.game();
    for (final Marker marker : Marker.IN_MENUS) {
      // a marker only kept from its file has no item: taken away, a save would write it a found
      // place
      if (!shown.shows(marker) || !project.getFiles().draws(game, marker, territory)) {
        continue;
      }
      final boolean set =
          !project
              .getFiles()
              .places()
              .markers(marker)
              .getOrDefault(territory, List.of())
              .isEmpty();
      // "put", not "add": the marker shows at its found place already, and has one place
      menu.add("Put here: " + marker.getLabel())
          .addActionListener(
              e -> {
                if (!refusesPlaces(marker.getFile())) {
                  // the game's place is the text's left end: set so its middle is at the click
                  final Point click =
                      new Point((int) Math.round(point.x / zoom), (int) Math.round(point.y / zoom));
                  final Point middle =
                      project.getFiles().markerMiddle(project.game(), marker, territory, click);
                  project.setMarkerPlace(
                      marker,
                      territory,
                      0,
                      new Point(2 * click.x - middle.x, 2 * click.y - middle.y));
                }
              });
      if (set && on.filter(place -> place.marker().equals(Optional.of(marker))).isPresent()) {
        final JMenuItem remove = menu.add("Back to its found place: " + marker.getLabel());
        remove.setToolTipText("Takes the set place away; the one found for it is used again");
        remove.addActionListener(
            e -> {
              if (!refusesPlaces(marker.getFile())) {
                project.findMarkerPlaceAgain(marker, territory);
              }
            });
      }
    }
    return menu.getComponentCount() == 0 ? Optional.empty() : Optional.of(menu);
  }

  /** The territory's extra units to the other side of its last unit place, told with Undo. */
  private void flipOverflow(final String territory) {
    if (refusesPlaces(MapFiles.PLACEMENTS)) {
      return;
    }
    project.flipOverflow(territory);
    Dialogs.toast(
        this,
        "✓ Units in "
            + territory
            + " overflow to the "
            + (project.getFiles().overflowsToLeft(territory) ? "left" : "right"),
        "Undo",
        project::undo);
  }

  /** A place for the territory's units after the others, centered at the point on the screen. */
  private void addUnitPlace(final String territory, final Point point) {
    if (refusesPlaces(MapFiles.PLACEMENTS)) {
      return;
    }
    final List<Point> added = new ArrayList<>(unitPlacesOf(territory));
    added.add(
        new Point(
            (int) Math.round(point.x / zoom) - unitSize.width / 2,
            (int) Math.round(point.y / zoom) - unitSize.height / 2));
    project.setUnitPlaces(territory, added);
  }

  /** Removes a place for units or a decoration; markers and centers stay. */
  private void remove(final Place place) {
    if (place.decoration().isPresent()) {
      final List<Point> removed = new ArrayList<>(decorations(place.decoration().get()));
      removed.remove(place.index());
      project.setDecorations(place.decoration().get(), removed);
    } else if (place.marker().isEmpty() && !place.center()) {
      removeUnitPlace(place.territory(), place.index());
    }
  }

  private List<Point> decorations(final String picture) {
    return project.getFiles().places().decorations().getOrDefault(picture, List.of());
  }

  /** The picture being placed once more, centered at the point on the screen. */
  private void addDecoration(final String picture, final Point point) {
    final Dimension size = decorationSize(picture);
    final List<Point> added = new ArrayList<>(decorations(picture));
    added.add(
        new Point(
            (int) Math.round(point.x / zoom) - size.width / 2,
            (int) Math.round(point.y / zoom) - size.height / 2));
    project.setDecorations(picture, added);
  }

  /** Removes the place for units; the last one stays, as the game needs one. */
  private void removeUnitPlace(final String territory, final int index) {
    if (refusesPlaces(MapFiles.PLACEMENTS)) {
      return;
    }
    final List<Point> removed = new ArrayList<>(unitPlacesOf(territory));
    removed.remove(index);
    project.setUnitPlaces(territory, removed);
  }

  /** Whether a unit place this big on screen shows its number; its tool tip always has it. */
  static boolean isNumbered(final Rectangle onScreen) {
    return onScreen.width >= NUMBERED_PLACE;
  }

  /** A unit's square with its number in the order, or a marker's dot with what it marks. */
  private void paintPlace(final Graphics2D g, final Place place) {
    final Rectangle shown = onScreen(place);
    final Color accent = Theme.getAccentColor();
    final boolean active = isActive(place);
    g.setStroke(new BasicStroke(active ? 3 : 2));
    if (place.decoration().isPresent()) {
      // the picture itself is drawn with the map
      g.setColor(active ? ACTIVE_PLACE : accent);
      g.draw(shown);
    } else if (place.marker().isEmpty() && !place.center()) {
      final boolean ofSelected = place.territory().equals(selected);
      g.setColor(
          active
              ? withAlpha(ACTIVE_PLACE, 0xB0)
              : ofSelected ? withAlpha(SELECTED_PLACE, 0x80) : withAlpha(Color.WHITE, 0x66));
      g.fill(shown);
      g.setColor(active ? ACTIVE_PLACE : ofSelected ? SELECTED_PLACE : accent);
      g.draw(shown);
      // in the middle: markers often sit at a square's corner
      if (isNumbered(shown)) {
        paintBadge(
            g,
            String.valueOf(place.index() + 1),
            (int) shown.getCenterX(),
            (int) shown.getCenterY());
      }
      if (place.index() == unitPlacesOf(place.territory()).size() - 1) {
        paintOverflowArrow(g, shown, project.getFiles().overflowsToLeft(place.territory()));
      }
    } else if (place.marker().isPresent() && place.marker().get() != Marker.EFFECT) {
      // what the game draws there, its outline, and the place itself as a dot: the map maker
      // sees the name, the value or the flag where the game puts it
      final Marker marker = place.marker().get();
      final Point by = dragOf(place);
      final Point at = new Point(place.at().x + (int) (by.x / zoom), place.at().y + (int) (by.y / zoom));
      final Rectangle drawn =
          project.getFiles().markerDrawn(project.game(), marker, place.territory(), at);
      final Rectangle outline = scaled(drawn);
      paintGameMarker(g, marker, place.territory(), at, 0.85f);
      final boolean ofSelected = place.territory().equals(selected);
      g.setColor(active ? ACTIVE_PLACE : ofSelected ? SELECTED_PLACE : accent);
      g.setStroke(new BasicStroke(active ? 3 : 1.5f));
      g.drawRoundRect(outline.x - 2, outline.y - 2, outline.width + 4, outline.height + 4, 6, 6);
      // the point the file keeps: the text's left end on its baseline, a picture's top left
      final int px = (int) (at.x * zoom);
      final int py = (int) (at.y * zoom);
      g.fillOval(px - 3, py - 3, 6, 6);
      if (hovered.map(shown::contains).orElse(false)) {
        paintBadge(
            g,
            label(place) + (followsCenter(place) ? " · at the center" : ""),
            (int) shown.getCenterX(),
            shown.y - PLACE_DOT - 6);
      }
    } else {
      // a letter on the point, the whole name while the mouse is over it
      final boolean hover = hovered.map(shown::contains).orElse(false);
      final String text =
          hover
              ? label(place)
              : place
                  .marker()
                  .map(m -> letters(m, place))
                  .orElse("+");
      g.setFont(getFont().deriveFont(Font.BOLD, 11f));
      final FontMetrics metrics = g.getFontMetrics();
      final int width = Math.max(shown.width, metrics.stringWidth(text) + 8);
      final int x = (int) shown.getCenterX() - width / 2;
      g.setColor(active ? ACTIVE_PLACE : accent);
      g.fillRoundRect(x, shown.y, width, shown.height, shown.height, shown.height);
      g.setColor(Color.WHITE);
      g.drawRoundRect(x, shown.y, width, shown.height, shown.height, shown.height);
      g.drawString(
          text,
          x + (width - metrics.stringWidth(text)) / 2,
          shown.y + (shown.height + metrics.getAscent() - metrics.getDescent()) / 2);
    }
  }

  /** The place the arrow keys, Delete or the drag act on: it stands out. */
  private boolean isActive(final Place place) {
    return place.equals(dragged)
        || place.equals(nudged)
        || chosen().contains(place)
        || (nudged == null && hoveredPlace.filter(place::equals).isPresent());
  }

  /** A marker's letter on the map: an effect's with its number, the PUs' after the value. */
  private String letters(final Marker marker, final Place place) {
    return switch (marker) {
      case EFFECT -> marker.getLetter() + (place.index() + 1);
      case VALUE -> MapXml.production(project.game(), place.territory()) + marker.getLetter();
      default -> marker.getLetter();
    };
  }

  /**
   * A small arrow beside the territory's last unit place, on the side stacks of units beyond the
   * places go on to.
   */
  private static void paintOverflowArrow(
      final Graphics2D g, final Rectangle place, final boolean toLeft) {
    final int half = Math.clamp(place.height / 4, 4, 10);
    final int direction = toLeft ? -1 : 1;
    final int base = toLeft ? place.x - 4 : place.x + place.width + 4;
    final int middle = (int) place.getCenterY();
    final Polygon arrow =
        new Polygon(
            new int[] {base, base, base + direction * (half + 3)},
            new int[] {middle - half, middle + half, middle},
            3);
    // on a white halo, as the map's other marks, so a unit drawn there does not swallow it
    g.setStroke(new BasicStroke(4, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    g.setColor(Color.WHITE);
    g.draw(arrow);
    g.setColor(Theme.getAccentColor());
    g.fill(arrow);
  }

  /** A star of five points round the point, its first one up. */
  private static Polygon star(final int x, final int y, final int radius) {
    final Polygon star = new Polygon();
    for (int i = 0; i < 10; i++) {
      final double angle = -Math.PI / 2 + i * Math.PI / 5;
      final double reach = i % 2 == 0 ? radius : radius * 0.42;
      star.addPoint(
          (int) Math.round(x + reach * Math.cos(angle)),
          (int) Math.round(y + reach * Math.sin(angle)));
    }
    return star;
  }

  /**
   * A picture of the map as a canvas shows it, without the editor's marks (selection, problems,
   * changes, places, tools): painted by a canvas of its own in the other's view, so nothing is
   * drawn a second way. On the Swing thread; what takes long is made before, in {@code scaled}.
   *
   * @param like the canvas whose view counts (Game, Owners…, picture, relief, units at the
   *     start); without one the Game view, as players see the map at the start
   */
  static BufferedImage picture(
      final MapProject project, final Optional<MapCanvas> like, final MapShot.Scaled scaled) {
    final MapCanvas still = new MapCanvas(project, Optional.of(scaled));
    like.ifPresent(
        shown -> {
          still.mode = shown.mode;
          still.showPicture = shown.showPicture;
          still.startingUnits = shown.startingUnits;
          still.baseTilesOnly = shown.baseTilesOnly;
        });
    final Rectangle area = scaled.area();
    final Dimension size = scaled.size();
    still.zoom = size.width / (double) area.width;
    still.setSize(still.getPreferredSize());
    // a canvas outside a window has no font of its own, the badges need one
    still.setFont(UIManager.getFont("Label.font"));
    final BufferedImage picture =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    final int x = (int) Math.round(area.x * still.zoom);
    final int y = (int) Math.round(area.y * still.zoom);
    g.translate(-x, -y);
    g.setClip(x, y, size.width, size.height);
    still.paintComponent(g);
    g.dispose();
    return picture;
  }

  /**
   * What of the map's files such a picture draws, so nothing else is read and shrunk for it: the
   * picture unless the canvas hides it, the relief over it where the game and the canvas draw it.
   */
  static Set<MapShot.Layer> layers(final MapFiles files, final Optional<MapCanvas> like) {
    if (like.filter(shown -> !shown.showPicture).isPresent()) {
      return Set.of();
    }
    return files.showsRelief() && like.filter(shown -> shown.baseTilesOnly).isEmpty()
        ? EnumSet.allOf(MapShot.Layer.class)
        : Set.of(MapShot.Layer.PICTURE);
  }

  /** The part of the map in view, in the map's pixels. */
  Rectangle inView() {
    final Rectangle shown = getVisibleRect();
    return new Rectangle(
        (int) (shown.x / zoom),
        (int) (shown.y / zoom),
        (int) Math.ceil(shown.width / zoom),
        (int) Math.ceil(shown.height / zoom));
  }

  /** One square of the screen's colors and outlines, at the square's place in the map. */
  private BufferedImage newLayerSquare(final Point square, final double screenScale) {
    final int pixels = (int) Math.ceil(LAYER_SIZE * screenScale);
    final BufferedImage drawn = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = drawn.createGraphics();
    g.setColor(MAP_BACKGROUND);
    g.fillRect(0, 0, pixels, pixels);
    g.scale(screenScale, screenScale);
    g.setClip(0, 0, LAYER_SIZE, LAYER_SIZE);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.translate(-square.x * LAYER_SIZE, -square.y * LAYER_SIZE);
    g.scale(zoom, zoom);
    final boolean picture = showPicture && paintPicture(g);
    final Map<String, List<Polygon>> polygons = project.getFiles().polygons();
    final List<String> shown = shownIn(g.getClipBounds());
    if (picture && landAsPlayed()) {
      paintLand(g, shown, polygons);
    }
    if (picture && drawsRelief()) {
      paintRelief(g);
    }
    reference.ifPresent(r -> paintReference(g, r));
    shown.forEach(territory -> paintTerritory(g, territory, polygons.get(territory), picture));
    if (showingTextures) {
      paintTerrain(g, screenScale);
    }
    if (picture) {
      paintDecorations(g);
    }
    if (mode == MapMode.CONNECTIONS) {
      paintConnections(g, project.game());
    }
    g.dispose();
    return drawn;
  }

  /**
   * Whether land shows as the game draws it: solid in its owner's color, between the picture and
   * the relief. Not on a map with blends, where the game mixes the two, and not while borders are
   * drawn, as those lines go into the picture.
   */
  private boolean landAsPlayed() {
    return (mode == MapMode.GAME || mode == MapMode.OWNERS)
        && !hidingRelief
        && !project.getFiles().blends();
  }

  /** The land solid in its colors, then its outlines over them, so no fill covers a border. */
  private void paintLand(
      final Graphics2D g, final List<String> shown, final Map<String, List<Polygon>> polygons) {
    final List<String> land = shown.stream().filter(t -> !look(t).water()).toList();
    for (final String territory : land) {
      g.setColor(fill(look(territory)));
      g.fill(filled.computeIfAbsent(territory, project.getFiles()::filled));
    }
    g.setColor(OUTLINE);
    g.setStroke(new BasicStroke((float) (1 / zoom)));
    land.forEach(territory -> polygons.get(territory).forEach(g::draw));
  }

  /** Only the square's part of the picture is drawn, scaled as it lies: no copy of its size. */
  private static void paintReference(final Graphics2D g, final Reference shown) {
    final Graphics2D on = (Graphics2D) g.create();
    on.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, shown.opacity()));
    on.translate(shown.at().getX(), shown.at().getY());
    on.scale(
        shown.at().getWidth() / shown.picture().getWidth(),
        shown.at().getHeight() / shown.picture().getHeight());
    on.drawImage(shown.picture(), 0, 0, null);
    on.dispose();
  }

  /**
   * The terrain painted in Draw, over the territories' textures as in the relief, at its cover
   * and without its band at the land's borders: only the square's part, a pixel per screen pixel,
   * so no picture of the whole map is held.
   */
  private void paintTerrain(final Graphics2D g, final double screenScale) {
    final MapFiles files = project.getFiles();
    if (terrainFiles != files) {
      terrainFiles = files;
      final TerrainKey key = TerrainKey.of(files);
      if (!key.equals(terrainOf)) {
        terrainOf = key;
        terrain = Textures.terrain(files);
      }
    }
    if (terrain.isEmpty()) {
      return;
    }
    final Rectangle area = g.getClipBounds().intersection(new Rectangle(files.size()));
    if (area.isEmpty()) {
      return;
    }
    final double step = Math.max(1, 1 / (zoom * screenScale));
    final int width = (int) Math.ceil(area.width / step);
    final int height = (int) Math.ceil(area.height / step);
    final BufferedImage shown = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    final int[] out = ((DataBufferInt) shown.getRaster().getDataBuffer()).getData();
    final float cover = reliefLook().cover() / 100f;
    boolean any = false;
    for (int y = 0; y < height; y++) {
      for (int x = 0; x < width; x++) {
        final int texel =
            terrain
                .get()
                .shownTexel(area.x + (int) (x * step), area.y + (int) (y * step), cover);
        out[y * width + x] = texel;
        any |= texel != 0;
      }
    }
    if (any) {
      takeBandOut(shown, area);
      g.drawImage(shown, area.x, area.y, area.width, area.height, null);
    }
  }

  /**
   * The relief's band at the land's borders taken out of the terrain shown for the area, as the
   * relief leaves it free there: on the land and on its borders' own lines, not in the sea.
   */
  private void takeBandOut(final BufferedImage shown, final Rectangle area) {
    final int band = reliefLook().band();
    if (band == 0) {
      return;
    }
    // a border outside the square has its band in it
    final Rectangle around = new Rectangle(area);
    around.grow(band, band);
    final List<String> near = shownIn(around);
    if (near.stream().allMatch(territory -> look(territory).water())) {
      return;
    }
    final MapFiles files = project.getFiles();
    final BufferedImage free =
        new BufferedImage(shown.getWidth(), shown.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D sheet = free.createGraphics();
    sheet.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    sheet.scale(shown.getWidth() / (double) area.width, shown.getHeight() / (double) area.height);
    sheet.translate(-area.x, -area.y);
    sheet.setColor(Color.BLACK);
    sheet.setStroke(bandStroke(band));
    for (final String territory : near) {
      if (!look(territory).water()) {
        sheet.draw(filled.computeIfAbsent(territory, files::filled));
      }
    }
    // the sea beside a coast keeps its terrain
    sheet.setComposite(AlphaComposite.Clear);
    for (final String territory : near) {
      if (look(territory).water()) {
        sheet.fill(filled.computeIfAbsent(territory, files::filled));
      }
    }
    sheet.dispose();
    final Graphics2D on = shown.createGraphics();
    on.setComposite(AlphaComposite.DstOut);
    on.drawImage(free, 0, 0, null);
    on.dispose();
  }

  /** A line along a border that covers the band on both its sides, round as a distance is. */
  private static BasicStroke bandStroke(final int band) {
    return new BasicStroke(2 * band, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
  }

  /** What the terrain shown depends on: its raster, the textures' names and their offsets. */
  private record TerrainKey(
      Optional<BufferedImage> raster, Map<Integer, String> names, Map<String, Point> offsets) {
    static TerrainKey of(final MapFiles files) {
      final Map<Integer, String> names = files.terrainNames();
      final Map<String, Point> offsets = new HashMap<>();
      names.values().forEach(t -> offsets.put(t, files.textureOffset(t)));
      return new TerrainKey(files.terrain(), names, offsets);
    }
  }

  /** The misc pictures that decorations.txt places, as the game draws them over the map. */
  private void paintDecorations(final Graphics2D g) {
    final Rectangle visible = g.getClipBounds();
    project
        .getFiles()
        .places()
        .decorations()
        .forEach(
            (picture, points) ->
                decorationPicture(picture)
                    .ifPresent(
                        image -> {
                          for (final Point at : points) {
                            if (visible.intersects(
                                at.x, at.y, image.getWidth(null), image.getHeight(null))) {
                              g.drawImage(image, at.x, at.y, null);
                            }
                          }
                        }));
  }

  /** The territories in this part of the map or so close that a selected one's outline shows. */
  private List<String> shownIn(final Rectangle area) {
    final int margin = (int) Math.ceil(8 / zoom);
    final Rectangle around =
        new Rectangle(
            area.x - margin, area.y - margin, area.width + 2 * margin, area.height + 2 * margin);
    return project.getFiles().polygons().keySet().stream()
        .filter(t -> boundsOf(t).intersects(around))
        .toList();
  }

  /** Starts again what follows the map's files when they changed, eg after a rename. */
  private void followFiles() {
    if (project.getFiles() != filesSeen) {
      filesSeen = project.getFiles();
      bounds.clear();
      filled.clear();
      unitPlaces.clear();
      unitSize = filesSeen.unitSize();
      unitScale = filesSeen.unitScale();
      unitPictures.clear();
      // a relief loaded, saved or undone: the tiles on disk may be new
      if (!filesSeen.relief().equals(reliefSeen)) {
        reliefSeen = filesSeen.relief();
        reliefTiles.clear();
      }
    }
  }

  private Rectangle boundsOf(final String territory) {
    return bounds.computeIfAbsent(
        territory,
        t ->
            project.getFiles().polygons().getOrDefault(t, List.of()).stream()
                .map(Polygon::getBounds)
                .reduce(Rectangle::union)
                .orElseGet(Rectangle::new));
  }

  private Look look(final String territory) {
    return looks.computeIfAbsent(
        territory,
        t -> {
          final Game game = project.game();
          return new Look(
              MapXml.isWater(game, t),
              project.isImpassable(t),
              MapXml.owner(game, t).orElse(null),
              values(game, t),
              MapXml.unitsAsDrawn(game, t, project.getFiles().listed(MapFiles.UNDRAWN_UNITS)),
              project.isChanged(t),
              center(t));
        });
  }

  /**
   * The map's own picture below the colors, loaded or in tiles; false when the map has none. At a
   * small zoom a smaller copy, made once in the background.
   */
  private boolean paintPicture(final Graphics2D g) {
    final MapFiles files = project.getFiles();
    final Optional<BufferedImage> loaded = files.picture();
    if (still.isPresent()) {
      still.get().picture().ifPresent(made -> paintOver(g, made, still.get().area()));
      return still.get().picture().isPresent();
    }
    if (loaded.isEmpty() && files.tile(0, 0).isEmpty()) {
      return false;
    }
    if (zoom <= OVERVIEW_ZOOM) {
      final Dimension map = files.size();
      overview().ifPresent(small -> g.drawImage(small, 0, 0, map.width, map.height, null));
      return true;
    }
    if (loaded.isPresent()) {
      g.drawImage(loaded.get(), 0, 0, null);
      return true;
    }
    return paintTiles(g, this::tile);
  }

  /**
   * The relief over the picture, loaded or in tiles, as the game draws it; at a small zoom its
   * smaller copy, made with the picture's.
   */
  private void paintRelief(final Graphics2D g) {
    if (still.isPresent()) {
      still.get().relief().ifPresent(made -> paintOver(g, made, still.get().area()));
      return;
    }
    if (zoom <= OVERVIEW_ZOOM) {
      final Dimension map = project.getFiles().size();
      if (reliefOverview != null) {
        g.drawImage(reliefOverview, 0, 0, map.width, map.height, null);
      }
      return;
    }
    final Optional<BufferedImage> loaded = project.getFiles().relief();
    if (loaded.isPresent()) {
      g.drawImage(loaded.get(), 0, 0, null);
    } else {
      paintTiles(g, this::reliefTile);
    }
  }

  private static void paintOver(final Graphics2D g, final BufferedImage made, final Rectangle at) {
    g.drawImage(made, at.x, at.y, at.width, at.height, null);
  }

  /** The tiles in the visible part; false when there is none. */
  private static boolean paintTiles(
      final Graphics2D g, final BiFunction<Integer, Integer, Optional<Image>> tileAt) {
    final int size = MapFiles.tileSize();
    final Rectangle visible = g.getClipBounds();
    boolean any = false;
    for (int column = Math.max(0, visible.x / size);
        column <= (visible.x + visible.width) / size;
        column++) {
      for (int row = Math.max(0, visible.y / size);
          row <= (visible.y + visible.height) / size;
          row++) {
        final Optional<Image> tile = tileAt.apply(column, row);
        if (tile.isPresent()) {
          g.drawImage(tile.get(), column * size, row * size, null);
          any = true;
        }
      }
    }
    return any;
  }

  /** The smaller picture once it is made; starts making it for a new picture or folder. */
  private Optional<BufferedImage> overview() {
    final MapFiles files = project.getFiles();
    final boolean relief = drawsRelief();
    final List<Object> source =
        List.of(
            files.picture(),
            files.folder(),
            files.relief(),
            relief,
            // lines drawn into a big picture itself leave it the same picture
            project.pictureEdits());
    if (!source.equals(overviewOf)) {
      // for the same picture, also with a line more, the old one stays until the new one is made:
      // no flash to colors at each stroke
      if (overviewOf.isEmpty()
          || !source.get(1).equals(overviewOf.get(1))
          || !sizeOf(files.picture()).equals(overviewSize)) {
        overview = null;
        reliefOverview = null;
      }
      overviewOf = source;
      overviewSize = sizeOf(files.picture());
      // a picture held is drawn at once; one in tiles is read tile by tile, which takes a while
      final boolean fromTiles =
          files.picture().isEmpty() || (relief && files.relief().isEmpty());
      if (fromTiles) {
        loading.started("Loading the map's picture…");
      }
      new SwingWorker<List<BufferedImage>, int[]>() {
        @Override
        protected List<BufferedImage> doInBackground() {
          return newOverview(files, relief, (done, all) -> publish(new int[] {done, all}));
        }

        @Override
        protected void process(final List<int[]> counts) {
          if (fromTiles && source.equals(overviewOf)) {
            final int[] last = counts.getLast();
            loading.progressed(last[0], last[1]);
          }
        }

        @Override
        protected void done() {
          if (fromTiles) {
            loading.ended();
          }
          try {
            if (source.equals(overviewOf)) {
              final List<BufferedImage> made = get();
              overview = made.getFirst();
              reliefOverview = made.size() > 1 ? made.getLast() : null;
              repaint();
            }
          } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
          } catch (final ExecutionException e) {
            // without it a small zoom shows the colors alone
            log.info("Could not make the small picture of the map", e);
          }
        }
      }.execute();
    }
    return Optional.ofNullable(overview);
  }

  private static Optional<Dimension> sizeOf(final Optional<BufferedImage> picture) {
    return picture.map(p -> new Dimension(p.getWidth(), p.getHeight()));
  }

  /**
   * The picture or the tiles drawn smaller, at most {@link #OVERVIEW_WIDTH} wide, and after it the
   * relief alone, when drawn.
   */
  private static List<BufferedImage> newOverview(
      final MapFiles files, final boolean relief, final BiConsumer<Integer, Integer> progress) {
    final Dimension map = files.size();
    final int size = MapFiles.tileSize();
    final int columns = (map.width + size - 1) / size;
    final int rows = (map.height + size - 1) / size;
    // the picture's tiles, then the relief's: counted as one
    final int all = columns * rows * (relief && files.relief().isEmpty() ? 2 : 1);
    final int[] done = {0};
    final double scale = Math.min(OVERVIEW_ZOOM, OVERVIEW_WIDTH / (double) Math.max(1, map.width));
    final BufferedImage small = newSmall(map, scale);
    final Graphics2D g = scaled(small, scale);
    if (files.picture().isPresent()) {
      g.drawImage(files.picture().get(), 0, 0, null);
    } else {
      for (int column = 0; column * size < map.width; column++) {
        for (int row = 0; row * size < map.height; row++) {
          final int x = column * size;
          final int y = row * size;
          files
              .tile(column, row)
              .flatMap(MapCanvas::read)
              .ifPresent(t -> g.drawImage(t, x, y, null));
          progress.accept(++done[0], all);
        }
      }
    }
    g.dispose();
    if (!relief) {
      return List.of(small);
    }
    final BufferedImage over = newSmall(map, scale);
    final Graphics2D onRelief = scaled(over, scale);
    if (files.relief().isPresent()) {
      onRelief.drawImage(files.relief().get(), 0, 0, null);
    } else {
      for (int column = 0; column * size < map.width; column++) {
        for (int row = 0; row * size < map.height; row++) {
          final int x = column * size;
          final int y = row * size;
          files
              .reliefTile(column, row)
              .flatMap(MapCanvas::read)
              .ifPresent(t -> onRelief.drawImage(t, x, y, null));
          progress.accept(++done[0], all);
        }
      }
    }
    onRelief.dispose();
    return List.of(small, over);
  }

  private static BufferedImage newSmall(final Dimension map, final double scale) {
    return new BufferedImage(
        Math.max(1, (int) (map.width * scale)),
        Math.max(1, (int) (map.height * scale)),
        BufferedImage.TYPE_INT_ARGB);
  }

  private static Graphics2D scaled(final BufferedImage small, final double scale) {
    final Graphics2D g = small.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.scale(scale, scale);
    return g;
  }

  private Optional<Image> tile(final int column, final int row) {
    return tiles.computeIfAbsent(
        new Point(column, row), at -> project.getFiles().tile(at.x, at.y).flatMap(MapCanvas::read));
  }

  private Optional<Image> reliefTile(final int column, final int row) {
    return reliefTiles.computeIfAbsent(
        new Point(column, row),
        at -> project.getFiles().reliefTile(at.x, at.y).flatMap(MapCanvas::read));
  }

  private static Optional<Image> read(final Path file) {
    try {
      return Optional.ofNullable(ImageIO.read(file.toFile()));
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  /** The look textures show in: the one the map's relief was made in, the first one before. */
  private ReliefMaker.Look reliefLook() {
    return ReliefMaker.Look.of(project.getFiles().properties()).orElse(ReliefMaker.Look.FIRST);
  }

  /**
   * The territory's texture as the relief draws it at its usual strength: covering as much, the
   * band at a land's border left free.
   */
  private static void paintTexture(
      final Graphics2D g,
      final Shape area,
      final Textures.Fill texture,
      final int band,
      final float cover) {
    final Composite before = g.getComposite();
    g.setComposite(AlphaComposite.SrcOver.derive(cover));
    // only the territory's part of the square painted: a sheet of the whole square for each
    // territory takes long on a map of many
    final Rectangle part = g.getClipBounds().intersection(area.getBounds());
    if (band == 0) {
      g.setPaint(texture.paint());
      g.fill(area);
    } else if (!part.isEmpty()) {
      // the texture alone on a clear sheet, the band then taken out of it
      final AffineTransform onto = g.getTransform();
      final Rectangle painted = onto.createTransformedShape(part).getBounds();
      final BufferedImage alone =
          new BufferedImage(painted.width, painted.height, BufferedImage.TYPE_INT_ARGB);
      final Graphics2D sheet = alone.createGraphics();
      sheet.translate(-painted.x, -painted.y);
      sheet.transform(onto);
      sheet.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      sheet.setPaint(texture.paint());
      sheet.fill(area);
      sheet.setComposite(AlphaComposite.DstOut);
      sheet.setColor(Color.BLACK);
      sheet.setStroke(bandStroke(band));
      sheet.draw(area);
      sheet.dispose();
      g.setTransform(new AffineTransform());
      g.drawImage(alone, painted.x, painted.y, null);
      g.setTransform(onto);
    }
    g.setComposite(before);
  }

  private void paintTerritory(
      final Graphics2D g,
      final String territory,
      final List<Polygon> shapes,
      final boolean overPicture) {
    final Look look = look(territory);
    // without the territories inside it, eg a sea zone's islands, which the fill would cover
    final Shape area = filled.computeIfAbsent(territory, project.getFiles()::filled);
    // the game view as the game draws it: seas clear; land solid under the relief (paintLand),
    // or, on a map with blends or while borders are drawn, its color thin over the picture
    final boolean asPlayed = mode == MapMode.GAME && overPicture;
    // the sides in solid colors, as in the legend; the picture only just shows through
    final boolean political = mode == MapMode.POLITICAL;
    final boolean filledBelow = overPicture && !look.water() && landAsPlayed();
    if (!(asPlayed && look.water()) && !filledBelow) {
      final Color fill = fill(look);
      g.setColor(overPicture ? withAlpha(fill, asPlayed ? 0x59 : political ? 0xE0 : 0x8C) : fill);
      g.fill(area);
    }
    // impassable land has a color of its own; an impassable sea zone, which the game draws like
    // any other, is hatched so it reads apart
    if (look.water() && look.impassable()) {
      g.setPaint(hatch(10 / zoom, withAlpha(IMPASSABLE_SEA, 0xB0)));
      g.fill(area);
    }
    if (showingTextures) {
      if (textureFills == null) {
        textureFills = Textures.fills(project.getFiles());
      }
      final Textures.Fill texture = textureFills.get(territory);
      if (texture != null) {
        final ReliefMaker.Look relief = reliefLook();
        paintTexture(g, area, texture, look.water() ? 0 : relief.band(), relief.cover() / 100f);
      }
    }
    final boolean isMarked = marked.contains(territory);
    if (isMarked) {
      // sea zones filled, land hatched, so the two read apart
      final Color mark = canalMarks ? MARKED : Theme.getAccentColor();
      if (canalMarks || look.water()) {
        g.setColor(withAlpha(mark, look.water() ? (canalMarks ? 0x66 : 0x59) : 0x33));
        g.fill(area);
      }
      if (!look.water()) {
        g.setPaint(hatch(8 / zoom, mark));
        g.fill(area);
      }
    }
    final boolean isFaint = !isMarked && faintlyMarked.contains(territory);
    if (isFaint) {
      g.setColor(withAlpha(MARKED, 0x33));
      g.fill(area);
      g.setColor(withAlpha(MARKED, 0xB0));
      g.setStroke(new BasicStroke((float) (2 / zoom)));
      shapes.forEach(g::draw);
    }
    if (neighbours.contains(territory)) {
      g.setColor(withAlpha(Theme.getAccentColor(), 0x40));
      g.fill(area);
    }
    final boolean isSelected = territory.equals(selected) || isMarked;
    // a territory with a problem stands out in red, as the legend says
    final boolean problem =
        !isSelected && still.isEmpty() && problemTerritories().contains(territory);
    // over a picture its own lines are the borders: a thin outline beside them only doubles them
    if (isMarked && canalMarks) {
      // on a white halo, so it reads on any picture
      g.setColor(Color.WHITE);
      g.setStroke(new BasicStroke((float) (7 / zoom)));
      shapes.forEach(g::draw);
    }
    if (isSelected || problem || !overPicture || political) {
      g.setColor(
          isMarked && canalMarks
              ? MARKED
              : isSelected ? Theme.getAccentColor() : problem ? PROBLEM : OUTLINE);
      g.setStroke(new BasicStroke((float) ((isSelected ? 4 : problem ? 3 : 1) / zoom)));
      shapes.forEach(g::draw);
    }
  }

  private Color fill(final Look look) {
    if (look.water()) {
      return SEA;
    }
    // as TripleA fills land: impassable in a color of its own, without owner as "Neutral"
    final Color owner =
        look.impassable()
            ? project.impassableColor()
            : Optional.ofNullable(look.owner())
                .map(n -> previewColors.getOrDefault(n, project.nationColor(n)))
                .orElseGet(project::neutralColor);
    return switch (mode) {
      case GAME, OWNERS -> owner;
      case POLITICAL -> {
        if (allianceColors == null) {
          allianceColors = allianceColors(project.game());
        }
        yield Optional.ofNullable(look.owner())
            .map(n -> allianceColors.getOrDefault(n, NEUTRAL))
            .orElse(NEUTRAL);
      }
      case VALUES, CONNECTIONS -> blend(owner, NEUTRAL);
    };
  }

  /** The alliance's hue, by its place in the game's alliances. */
  static Color allianceColor(final int alliance) {
    return ALLIANCE_COLORS.get(alliance % ALLIANCE_COLORS.size());
  }

  /**
   * Each nation in an alliance in a shade of its hue, from darker to lighter in the nations'
   * order; a nation in several alliances in its first one's.
   */
  static Map<String, Color> allianceColors(final Game game) {
    final Map<String, Color> colors = new HashMap<>();
    final List<List<String>> members = List.copyOf(allianceNations(game).values());
    for (int i = 0; i < members.size(); i++) {
      final List<String> nations = members.get(i);
      for (int k = 0; k < nations.size(); k++) {
        final double shade = nations.size() == 1 ? 0 : -0.3 + 0.6 * k / (nations.size() - 1);
        colors.put(nations.get(k), shade(allianceColor(i), shade));
      }
    }
    return Map.copyOf(colors);
  }

  /**
   * The game's alliances in order, each with the nations whose first alliance it is; without the
   * alliances no nation has first, as they color nothing.
   */
  static Map<String, List<String>> allianceNations(final Game game) {
    final Map<String, List<String>> nations = new LinkedHashMap<>();
    MapXml.allAlliances(game).forEach(alliance -> nations.put(alliance, new ArrayList<>()));
    for (final String nation : MapXml.nations(game)) {
      MapXml.alliances(game, nation).stream()
          .findFirst()
          .ifPresent(alliance -> nations.get(alliance).add(nation));
    }
    nations.values().removeIf(List::isEmpty);
    return nations;
  }

  /** The color towards black (below 0) or white (above 0) by this much. */
  private static Color shade(final Color color, final double by) {
    final int toward = by < 0 ? 0 : 255;
    final double part = Math.abs(by);
    return new Color(
        (int) Math.round(color.getRed() + (toward - color.getRed()) * part),
        (int) Math.round(color.getGreen() + (toward - color.getGreen()) * part),
        (int) Math.round(color.getBlue() + (toward - color.getBlue()) * part));
  }

  private static Color blend(final Color color, final Color other) {
    return new Color(
        (color.getRed() + other.getRed() * 2) / 3,
        (color.getGreen() + other.getGreen() * 2) / 3,
        (color.getBlue() + other.getBlue() * 2) / 3);
  }

  private static Color withAlpha(final Color color, final int alpha) {
    return new Color(color.getRed(), color.getGreen(), color.getBlue(), alpha);
  }

  /**
   * Each connection as a line between centers; with a territory selected its lines stand out above
   * the others, which fade.
   */
  private void paintConnections(final Graphics2D g, final Game game) {
    final MapFiles files = project.getFiles();
    final Dimension map = files.size();
    final Dimension wrap =
        new Dimension(files.wrapsX() ? map.width : 0, files.wrapsY() ? map.height : 0);
    final List<List<Line2D>> ofSelected = new ArrayList<>();
    for (final Connection connection : MapXml.connections(game)) {
      final List<Line2D> lines =
          connectionLines(
              center(connection.getT1()), center(connection.getT2()), map, wrap);
      if (selected == null) {
        // the overview's lines thick enough not to be missed
        g.setColor(Color.WHITE);
        drawConnection(g, lines, 6, BasicStroke.CAP_SQUARE);
        g.setColor(Color.DARK_GRAY);
        drawConnection(g, lines, 4, BasicStroke.CAP_SQUARE);
      } else if (connection.getT1().equals(selected) || connection.getT2().equals(selected)) {
        ofSelected.add(lines);
      } else {
        g.setColor(withAlpha(Color.DARK_GRAY, 0x66));
        drawConnection(g, lines, 1.5, BasicStroke.CAP_SQUARE);
      }
    }
    // the lines being edited in red, the color that draws the eye
    for (final List<Line2D> lines : ofSelected) {
      g.setColor(new Color(0, 0, 0, 0xC0));
      drawConnection(g, lines, 10, BasicStroke.CAP_ROUND);
      g.setColor(Theme.getDangerColor());
      drawConnection(g, lines, 5, BasicStroke.CAP_ROUND);
    }
  }

  // a connection that goes on at the other side of the map is dashed, the same dashes for every
  // width, so a line drawn over a wider one covers it
  private void drawConnection(
      final Graphics2D g, final List<Line2D> lines, final double width, final int cap) {
    g.setStroke(
        lines.size() == 1
            ? new BasicStroke((float) (width / zoom), cap, BasicStroke.JOIN_ROUND)
            : new BasicStroke(
                (float) (width / zoom),
                BasicStroke.CAP_BUTT,
                BasicStroke.JOIN_ROUND,
                10,
                new float[] {(float) (14 / zoom), (float) (10 / zoom)},
                0));
    lines.forEach(g::draw);
  }

  /**
   * The lines that show a connection between two centers: one between them, or, on a map that
   * goes on at the other side (map.scrollWrapX, map.scrollWrapY) where that way is the shorter
   * one, two, from each center to the edge where the line leaves the map.
   *
   * @param wrap after how many pixels the map comes again, across and down; 0 where it does
   *     not go on
   */
  static List<Line2D> connectionLines(
      final Point from, final Point to, final Dimension map, final Dimension wrap) {
    final int dx = to.x - from.x;
    final int dy = to.y - from.y;
    // where the other center is when the map is laid beside itself, if that is nearer
    final int shiftX =
        wrap.width > 0 && 2 * Math.abs(dx) > wrap.width ? -Integer.signum(dx) * wrap.width : 0;
    final int shiftY =
        wrap.height > 0 && 2 * Math.abs(dy) > wrap.height
            ? -Integer.signum(dy) * wrap.height
            : 0;
    if (shiftX == 0 && shiftY == 0) {
      return List.of(new Line2D.Double(from, to));
    }
    return List.of(
        toEdge(from, to.x + shiftX, to.y + shiftY, map),
        toEdge(to, from.x - shiftX, from.y - shiftY, map));
  }

  // how much of the way from a coordinate on the map to one maybe off it is on the map
  private static double shareInside(final int from, final int to, final int size) {
    return to < 0
        ? from / (double) (from - to)
        : to > size ? (size - from) / (double) (to - from) : 1;
  }

  /** The line from a point on the map towards one off it, as far as the map's edge. */
  private static Line2D toEdge(final Point from, final int x, final int y, final Dimension map) {
    final double until =
        Math.min(shareInside(from.x, x, map.width), shareInside(from.y, y, map.height));
    return new Line2D.Double(
        from.x, from.y, from.x + (x - from.x) * until, from.y + (y - from.y) * until);
  }

  /**
   * The territory's value in a badge, or its units: their pictures where the game draws them,
   * unless they would be too small to see. A dot marks a change not saved yet.
   */
  private void paintBadges(final Graphics2D g, final String territory) {
    final Look look = look(territory);
    final int x = (int) (look.center().x * zoom);
    final int y = (int) (look.center().y * zoom);
    // the map's unit size, as its place.txt is laid out for units of that size
    final int size = (int) Math.round(unitSize.width * zoom);
    if (mode == MapMode.GAME && startingUnits && size >= MIN_UNIT_SIZE) {
      paintUnits(g, territory, look.units(), size);
    } else if (mode == MapMode.VALUES) {
      paintBadge(g, look.values(), x, y);
    }
    if (look.changed() && still.isEmpty()) {
      g.setColor(Theme.getAccentColor());
      g.fillOval(x - 4, y + 10, 8, 8);
    }
  }

  private void paintBadge(final Graphics2D g, final String text, final int x, final int y) {
    if (!text.isEmpty()) {
      g.setFont(getFont().deriveFont(Font.BOLD, 12f));
      final FontMetrics metrics = g.getFontMetrics();
      final int width = metrics.stringWidth(text) + 12;
      final int height = metrics.getHeight();
      g.setColor(BADGE);
      g.fillRoundRect(x - width / 2, y - height / 2, width, height, height, height);
      g.setColor(BADGE_TEXT);
      g.drawString(text, x - width / 2 + 6, y - height / 2 + metrics.getAscent());
    }
  }

  /**
   * The territory's effects as the game draws them: the n-th picture from its top left corner at
   * the n-th effect place, scaled like units but at least {@link #MIN_EFFECT_ICON}; without a
   * picture a badge with the effect's first letter.
   */
  private void paintEffects(final Graphics2D g, final String territory, final Font letters) {
    final List<String> named = effects().getOrDefault(territory, List.of());
    if (named.isEmpty()) {
      return;
    }
    final List<Point> points =
        effectPlaces.computeIfAbsent(
            territory, t -> project.getFiles().effectPlaces(t, named.size()));
    for (int i = 0; i < named.size(); i++) {
      final String effect = named.get(i);
      final Point at = points.get(Math.min(i, points.size() - 1));
      final int x = (int) (at.x * zoom);
      final int y = (int) (at.y * zoom);
      final Optional<Image> picture = effectPicture(effect);
      final Dimension size =
          picture
              .map(p -> effectSize(p.getWidth(null), p.getHeight(null)))
              .orElse(new Dimension(EFFECT_BADGE, EFFECT_BADGE));
      if (standingOut.equals(Optional.of(effect))) {
        g.setColor(withAlpha(Color.WHITE, 0xD0));
        g.fillRoundRect(x - 3, y - 3, size.width + 6, size.height + 6, 8, 8);
        g.setColor(Theme.getAccentColor());
        g.setStroke(new BasicStroke(2));
        g.drawRoundRect(x - 3, y - 3, size.width + 6, size.height + 6, 8, 8);
      }
      if (picture.isPresent()) {
        g.drawImage(picture.get(), x, y, size.width, size.height, null);
      } else {
        g.setColor(BADGE);
        g.fillOval(x, y, size.width, size.height);
        final String letter = effect.substring(0, 1).toUpperCase(Locale.ENGLISH);
        g.setFont(letters);
        final FontMetrics metrics = g.getFontMetrics();
        g.setColor(BADGE_TEXT);
        g.drawString(
            letter,
            x + (size.width - metrics.stringWidth(letter)) / 2,
            y + (size.height + metrics.getAscent() - metrics.getDescent()) / 2);
      }
    }
  }

  private Dimension effectSize(final int width, final int height) {
    final double scale =
        Math.max(zoom, MIN_EFFECT_ICON / (double) Math.max(1, Math.max(width, height)));
    return new Dimension((int) Math.round(width * scale), (int) Math.round(height * scale));
  }

  private Map<String, List<String>> effects() {
    if (effects == null) {
      effects = MapXml.territoryEffects(project.game());
    }
    return effects;
  }

  /** The effect's picture as the game finds it: territoryEffects/name_large.png, else name.png. */
  private Optional<Image> effectPicture(final String effect) {
    return effectPictures.computeIfAbsent(
        effect,
        e ->
            project
                .getFiles()
                .folder()
                .map(folder -> folder.resolve("territoryEffects"))
                .flatMap(
                    pictures ->
                        read(pictures.resolve(e + "_large.png"))
                            .or(() -> read(pictures.resolve(e + ".png")))));
  }

  /** The territories a paint stroke has passed so far, filled as they will be painted. */
  private void paintStroke(final Graphics2D g) {
    final AffineTransform toScreen = AffineTransform.getScaleInstance(zoom, zoom);
    for (final String territory : stroke) {
      for (final Polygon shape : project.getFiles().polygons().getOrDefault(territory, List.of())) {
        final Shape onScreen = toScreen.createTransformedShape(shape);
        g.setColor(withAlpha(Theme.getAccentColor(), 0x59));
        g.fill(onScreen);
        g.setColor(Theme.getAccentColor());
        g.setStroke(new BasicStroke(2));
        g.draw(onScreen);
      }
    }
  }

  /** Adds the territories along the segment, in screen px, to the stroke; repaints only them. */
  private void strokeAlong(final Point from, final Point to) {
    final int steps = Math.max(1, (int) Math.ceil(from.distance(to) / STROKE_STEP));
    for (int i = 0; i <= steps; i++) {
      final Point at =
          new Point(
              from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps);
      territoryAt(at)
          .filter(stroke::add)
          .ifPresent(
              added -> {
                final Rectangle bounds = boundsOf(added);
                repaint(
                    (int) (bounds.x * zoom) - 2,
                    (int) (bounds.y * zoom) - 2,
                    (int) Math.ceil(bounds.width * zoom) + 4,
                    (int) Math.ceil(bounds.height * zoom) + 4);
              });
    }
  }

  /**
   * Each stack of units, its picture at one of the territory's places and how many beside it, as
   * the game draws them; stacks beyond the places go on beside the last, to the right or, with
   * place.txt's overflowToLeft, to the left.
   */
  private void paintUnits(
      final Graphics2D g, final String territory, final List<UnitPlacement> units, final int size) {
    if (units.isEmpty()) {
      return;
    }
    final List<Point> places = unitPlacesOf(territory);
    final int beyond = project.getFiles().overflowsToLeft(territory) ? -size : size;
    // while places show, a shade over the units of the selected territory too
    final boolean highlighted =
        territory.equals(selected) && (editingPlaces || everywhere.shows(PlaceKind.UNITS));
    // how many in a stack, growing with the units, so it stays readable zoomed in
    g.setFont(getFont().deriveFont(Font.BOLD, Math.clamp(size / 4f, 11f, 28f)));
    final FontMetrics metrics = g.getFontMetrics();
    for (int i = 0; i < units.size(); i++) {
      final UnitPlacement stack = units.get(i);
      final Point place = places.get(Math.min(i, places.size() - 1));
      final int x = (int) (place.x * zoom) + Math.max(0, i - places.size() + 1) * beyond;
      final int y = (int) (place.y * zoom);
      final Optional<Image> picture = unitPicture(stack.getOwner(), stack.getUnitType());
      // as the game (UnitImageFactory): the picture from the place's top left at its own size by
      // units.scale, not fitted to units.width and height, which only lay the places out; so a
      // small picture, eg a flag of 20 x 28 on a name plate, stays small
      final Dimension drawn =
          picture
              .map(
                  p ->
                      new Dimension(
                          (int) Math.round(p.getWidth(null) * unitScale * zoom),
                          (int) Math.round(p.getHeight(null) * unitScale * zoom)))
              .filter(d -> d.width > 0 && d.height > 0)
              .orElse(new Dimension(size, size));
      picture.ifPresentOrElse(
          p -> g.drawImage(p, x, y, drawn.width, drawn.height, null),
          () -> paintBadge(g, stack.getUnitType(), x + size / 2, y + size / 2));
      if (highlighted) {
        // an orange shade over the selected territory's units, like its places,
        // so it shows which units belong to it
        g.setColor(withAlpha(SELECTED_PLACE, 0x60));
        g.fillRect(x, y, drawn.width, drawn.height);
      }
      if (stack.getQuantity() > 1) {
        final String count = String.valueOf(stack.getQuantity());
        // as the game: units.counter.offset.width and height from the place, else a quarter of
        // the unit width in and the unit height down
        final Point offset = project.getFiles().unitCounterOffset();
        final int textX = x + (int) Math.round(offset.x * zoom);
        final int textY = y + (int) Math.round(offset.y * zoom);
        g.setColor(Color.BLACK);
        g.drawString(count, textX + 1, textY + 1);
        g.setColor(Color.WHITE);
        g.drawString(count, textX, textY);
      }
    }
  }

  /** Where the game draws the territory's units, {@link MapFiles#unitPlaces}, once per change. */
  private List<Point> unitPlacesOf(final String territory) {
    // also asked between a change and the next paint, eg by a menu's item
    followFiles();
    return unitPlaces.computeIfAbsent(territory, project.getFiles()::unitPlaces);
  }

  private Optional<Image> unitPicture(@Nullable final String owner, final String unitType) {
    final String nation = Optional.ofNullable(owner).orElse(Constants.PLAYER_NAME_NEUTRAL);
    return unitPictures.computeIfAbsent(
        nation + '/' + unitType,
        key ->
            project.unitPicture(
                nation, owner == null ? NEUTRAL : project.nationColor(nation), unitType));
  }

  private static String values(final Game game, final String territory) {
    final StringBuilder text = new StringBuilder();
    final int production = MapXml.production(game, territory);
    if (production > 0) {
      text.append(production);
    }
    if (MapXml.isCapital(game, territory)) {
      text.append(text.isEmpty() ? "" : " ").append('★');
    }
    if (MapXml.isVictoryCity(game, territory)) {
      text.append(text.isEmpty() ? "" : " ").append("VC");
    }
    return text.toString();
  }

  /** The territory's center from centers.txt, else the middle of its first outline. */
  private Point center(final String territory) {
    return Optional.ofNullable(project.getFiles().centers().get(territory))
        .or(
            () ->
                Optional.ofNullable(project.getFiles().polygons().get(territory))
                    .filter(shapes -> !shapes.isEmpty())
                    .map(shapes -> shapes.get(0).getBounds())
                    .map(b -> new Point((int) b.getCenterX(), (int) b.getCenterY())))
        .orElseGet(Point::new);
  }

  /** Zooms in or out by the factor around the middle of the view, as the zoom buttons do. */
  void zoomBy(final double factor) {
    final Rectangle shown = getVisibleRect();
    zoomAt(new Point((int) shown.getCenterX(), (int) shown.getCenterY()), factor);
  }

  /** The zoom, 1 for the map's own size; a "zoom" property change tells each new one. */
  double getZoom() {
    return zoom;
  }

  private void zoomAt(final Point at, final double factor) {
    hovered = Optional.empty();
    final double before = zoom;
    final double newZoom = Math.clamp(zoom * factor, 0.1, 3.0);
    final Optional<JViewport> scrolled = viewport();
    if (scrolled.isPresent()) {
      final JViewport viewport = scrolled.get();
      // the point stays where it is in the view
      final Point shown = SwingUtilities.convertPoint(this, at, viewport);
      final double mapX = at.x / zoom;
      final double mapY = at.y / zoom;
      zoom = newZoom;
      // sized now, not at the deferred layout, so the viewport takes the new position unclamped
      final Component view = viewport.getView();
      final Dimension extent = viewport.getExtentSize();
      if (view == this) {
        setSize(getPreferredSize());
      } else {
        final Dimension size = view.getPreferredSize();
        view.setSize(Math.max(size.width, extent.width), Math.max(size.height, extent.height));
        view.doLayout();
      }
      final Point origin = originIn(viewport);
      viewport.setViewPosition(
          new Point(
              Math.clamp(
                  origin.x + (int) (mapX * zoom) - shown.x,
                  0,
                  Math.max(0, view.getWidth() - extent.width)),
              Math.clamp(
                  origin.y + (int) (mapY * zoom) - shown.y,
                  0,
                  Math.max(0, view.getHeight() - extent.height))));
    } else {
      zoom = newZoom;
      revalidate();
    }
    repaint();
    firePropertyChange("zoom", before, zoom);
    followMouse();
  }

  /** Zooms so that the whole map fits into the view, as the Fit button does. */
  void zoomToFit() {
    zoomToFit(3.0);
  }

  /**
   * Zooms so that the whole map fits into the view, but shows it at most this much bigger than it
   * is: an opened map is fitted at most at 100 %, as a small picture blown up is blurred.
   */
  void zoomToFit(final double most) {
    final Optional<JViewport> viewport = viewport();
    if (viewport.isPresent()) {
      final Dimension view = viewport.get().getExtentSize();
      final Dimension map = project.getFiles().size();
      // the room a fitted map leaves free, eg for what floats over its top
      final Insets free = fitInsets.get();
      final int width = view.width - free.left - free.right;
      final int height = view.height - free.top - free.bottom;
      if (map.width > 0 && map.height > 0 && width > 0 && height > 0) {
        final double before = zoom;
        zoom =
            Math.clamp(
                Math.min(width / (double) map.width, height / (double) map.height), 0.1, most);
        revalidate();
        repaint();
        firePropertyChange("zoom", before, zoom);
        followMouse();
      }
    }
  }

  /** The map moved along with a drag by so many screen pixels, as far as its view scrolls. */
  void panBy(final int dx, final int dy) {
    viewport()
        .ifPresent(
            viewport -> {
              final Point view = viewport.getViewPosition();
              final Dimension extent = viewport.getExtentSize();
              final Dimension all = viewport.getView().getSize();
              viewport.setViewPosition(
                  new Point(
                      Math.clamp(view.x - dx, 0, Math.max(0, all.width - extent.width)),
                      Math.clamp(view.y - dy, 0, Math.max(0, all.height - extent.height))));
            });
  }

  /** The margins Fit leaves around the map in its view, asked at each fit; none at first. */
  void setFitInsets(final Supplier<Insets> insets) {
    fitInsets = insets;
  }

  private final class Mouse extends MouseAdapter {
    private @Nullable Point dragFrom;
    // the last point of a paint stroke, in pixels of the screen, while the left button paints
    private @Nullable Point strokeAt;
    // where the stroke began, and whether it went farther than a click's slop from there
    private Point strokeFrom = new Point();
    private boolean strokeMoved;
    // the press began a dragged line: once Esc dropped it, the rest of the drag does nothing
    private boolean lineDrag;
    // the press began a box to choose places: once Esc dropped it, the drag does nothing more
    private boolean boxDrag;

    @Override
    public void mousePressed(final MouseEvent e) {
      // any button moves the map, but a place grabbed; a left click without moving picks a
      // territory
      dragFrom = e.getLocationOnScreen();
      dragged = SwingUtilities.isLeftMouseButton(e) ? placeAt(e.getPoint()).orElse(null) : null;
      draggedBy = new Point();
      stroke = new LinkedHashSet<>();
      strokeDropped = false;
      strokeAt =
          onStroke.isPresent() && SwingUtilities.isLeftMouseButton(e) ? e.getPoint() : null;
      strokeFrom = e.getPoint();
      strokeMoved = false;
      // a plain drag from no place moves the map, as everywhere: the box takes Shift
      boxDrag =
          SwingUtilities.isLeftMouseButton(e)
              && e.isShiftDown()
              && dragged == null
              && strokeAt == null
              && drawingLine.isEmpty()
              && !editsOverlay
              && showsPlaces();
      boxFrom = boxDrag ? e.getPoint() : null;
      box = Optional.empty();
      lassoing =
          drawingLine.isPresent()
              && (closes || freehandFirst)
              && line.isEmpty()
              && SwingUtilities.isLeftMouseButton(e);
      lineDrag =
          lassoing
              || drawingLine.isPresent()
                  && !byPoints
                  && stamp.isEmpty()
                  && SwingUtilities.isLeftMouseButton(e);
      overlayDragged =
          editsOverlay && SwingUtilities.isLeftMouseButton(e)
              ? overlay.flatMap(o -> o.itemAt(onMap(e.getPoint())))
              : Optional.empty();
      overlayDraggedBy = new Point();
      if (lineDrag) {
        line = new ArrayList<>(List.of(onMap(e.getPoint())));
        lineCuts = false;
      }
    }

    @Override
    public void mouseReleased(final MouseEvent e) {
      if (dragged != null && !draggedBy.equals(new Point())) {
        final int dx = (int) Math.round(draggedBy.x / zoom);
        final int dy = (int) Math.round(draggedBy.y / zoom);
        if (chosen().contains(dragged)) {
          moveChosen(dx, dy);
        } else {
          moveBy(List.of(dragged), dx, dy);
        }
      }
      if (box.isPresent()) {
        chooseIn(box.get());
        box = Optional.empty();
      }
      boxDrag = false;
      boxFrom = null;
      if (overlayDragged.isPresent()) {
        final int item = overlayDragged.get();
        final Point by = overlayDraggedBy;
        overlayDragged = Optional.empty();
        overlayDraggedBy = new Point();
        if (!by.equals(new Point())) {
          overlay.ifPresent(o -> o.moved(item, by));
        }
        repaint();
      }
      // a point on release, not on click: AWT sends no click when the hand shook a pixel
      final boolean shortMove =
          dragFrom != null && dragFrom.distance(e.getLocationOnScreen()) <= CLICK_SLOP;
      dragged = null;
      dragFrom = null;
      lineDrag = false;
      if (strokeAt != null) {
        strokeAt = null;
        final List<String> painted = List.copyOf(stroke);
        stroke = new LinkedHashSet<>();
        repaint();
        // a click paints by mouseClicked, as without a brush it chooses; a stroke that came
        // back to where it began is still a stroke, as AWT sends no click after it
        if (strokeMoved && !painted.isEmpty()) {
          onStroke.ifPresent(paint -> paint.accept(painted));
        }
      } else if (stamp.isPresent()) {
        if (shortMove && SwingUtilities.isLeftMouseButton(e)) {
          final List<Point> shape = stamp.get().apply(onMap(e.getPoint()));
          drawingLine.ifPresent(onLine -> onLine.accept(shape));
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
      } else if (lassoing) {
        lassoing = false;
        // a lasso closed near its start went far before: only one that never did is a click
        if (!strokeMoved) {
          // a click after all: the polygon's first corner
          line = new ArrayList<>();
          setPoint(onMap(e.getPoint()));
        } else if (line.size() >= (closes ? 3 : 2)) {
          // a lasso goes as dragged
          finishLine(UnaryOperator.identity());
        } else {
          dropLine();
        }
      } else if (drawingLine.isPresent() && byPoints) {
        if (shortMove && SwingUtilities.isLeftMouseButton(e)) {
          final OptionalInt hit = pointAt(e.getPoint());
          // a double-click's second release ends the line at the point the first one set
          if (e.getClickCount() >= 2) {
            finishLine();
          } else if (closes
              && line.size() >= 3
              && onScreen(line.getFirst()).distance(e.getPoint()) <= POINT_HIT) {
            // a click on a polygon's first corner closes it
            finishLine();
          } else if (!closes && hit.isPresent() && line.size() >= 2) {
            // a click on a point set before ends the line there
            setPoint(line.get(hit.getAsInt()));
            finishLine();
          } else {
            setPoint(onMap(e.getPoint()));
            if (line.size() == lineEndsWith) {
              finishLine();
            }
          }
        }
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
      } else if (drawingLine.isPresent()) {
        final List<Point> drawn = List.copyOf(line);
        line = new ArrayList<>();
        lineCheckTimer.stop();
        repaint();
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        if (picking.isPresent() && SwingUtilities.isLeftMouseButton(e)) {
          if (shortMove) {
            picking.get().accept(new Pick(List.of(onMap(e.getPoint())), e.isShiftDown()));
          } else if (byRect && drawn.size() >= 2) {
            picking.get().accept(new Pick(outlined(drawn), e.isShiftDown()));
          } else if (drawn.size() >= 3) {
            picking.get().accept(new Pick(closed(drawn), e.isShiftDown()));
          }
        } else if (onBorder.isPresent() && shortMove && SwingUtilities.isLeftMouseButton(e)) {
          // the eraser's click: the whole border there, not a dot of it
          hoverBorder(onMap(e.getPoint()));
          final Optional<MapFiles.SharedBorder> clicked = hoveredBorder;
          hoveredBorder = Optional.empty();
          hoveredPair = Optional.empty();
          hoveredBorderPicture = Optional.empty();
          clicked.ifPresentOrElse(
              onBorder.get(),
              () ->
                  Dialogs.toast(
                      MapCanvas.this,
                      "! No border between two territories here: drag to erase a line."));
        } else if (drawn.size() >= 2 && SwingUtilities.isLeftMouseButton(e)) {
          drawingLine.get().accept(outlined(drawn));
        }
      } else {
        setCursor(Cursor.getDefaultCursor());
      }
    }

    @Override
    public void mouseClicked(final MouseEvent e) {
      if (drawingLine.isPresent() && (byPoints || stamp.isPresent())) {
        return;
      }
      if (editsOverlay && overlay.isPresent()) {
        if (SwingUtilities.isLeftMouseButton(e)) {
          lastClick = onMap(e.getPoint());
          overlay.get().clicked(onMap(e.getPoint()));
        } else if (SwingUtilities.isRightMouseButton(e)) {
          overlay.get().rightClicked(onMap(e.getPoint()));
        }
        return;
      }
      final Optional<Place> place = placeAt(e.getPoint());
      final Optional<String> territory = territoryAt(e.getPoint());
      lastClick = new Point((int) (e.getX() / zoom), (int) (e.getY() / zoom));
      if (SwingUtilities.isLeftMouseButton(e) && showsPlaces()) {
        if (e.isShiftDown() && place.isPresent()) {
          toggleChosen(place.get());
          return;
        }
        if (place.isEmpty() && !chosenShown().isEmpty()) {
          // only lets the chosen go: no unit place added by the way, and Shift missed keeps them
          if (!e.isShiftDown()) {
            choose(List.of());
          }
          return;
        }
      }
      final Optional<JPopupMenu> menu =
          SwingUtilities.isRightMouseButton(e) ? placesMenu(e.getPoint()) : Optional.empty();
      if (menu.isPresent()) {
        menu.get().show(MapCanvas.this, e.getX(), e.getY());
      } else if (place.isPresent()) {
        if (SwingUtilities.isRightMouseButton(e)) {
          remove(place.get());
        } else if (SwingUtilities.isLeftMouseButton(e) && decorating.isEmpty()) {
          // places may cover a territory: a click still chooses or paints it
          onClick.accept(place.get().territory());
        }
      } else if (SwingUtilities.isLeftMouseButton(e)) {
        if (decorating.isPresent()) {
          addDecoration(decorating.get(), e.getPoint());
        } else if (editingPlaces && territory.isPresent() && territory.get().equals(selected)) {
          addUnitPlace(territory.get(), e.getPoint());
        } else if (addsUnitPlaces
            && everywhere.shows(PlaceKind.UNITS)
            && territory.isPresent()
            && territory.get().equals(selected)) {
          // the unit places show on every territory: a click in the chosen one adds one there
          addUnitPlace(territory.get(), e.getPoint());
          Dialogs.toast(
              MapCanvas.this,
              "✓ Added a place for units in " + selected,
              "Undo",
              project::undo);
        } else {
          territory.ifPresent(onClick);
        }
      }
    }

    /** A click's point of the line; the second click of a double-click is at the first's. */
    private void setPoint(final Point at) {
      if (line.isEmpty() || !line.getLast().equals(at)) {
        line.add(at);
      }
      pointer = Optional.of(at);
      repaint();
    }

    @Override
    public void mouseExited(final MouseEvent e) {
      hovered = Optional.empty();
      mouseOver = false;
      if (showsUnderMouse()) {
        repaint(stampOnScreen());
        pointer = Optional.empty();
      }
      // the arrow keys are free again, eg for a list, and no place stands out
      nudged = null;
      if (hoveredPlace.isPresent()) {
        hoveredPlace = Optional.empty();
        repaint();
      }
    }

    @Override
    public void mouseMoved(final MouseEvent e) {
      hovered = Optional.of(e.getPoint());
      mouseOver = true;
      nudged = null;
      overlay.ifPresent(o -> o.hovered(onMap(e.getPoint())));
      if (editsOverlay && overlay.isPresent()) {
        setCursor(
            overlay.get().itemAt(onMap(e.getPoint())).isPresent()
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                : Cursor.getDefaultCursor());
      }
      if (onBorder.isPresent()) {
        hoverBorder(onMap(e.getPoint()));
      }
      // only where the shape was and is: big maps repaint just that
      followMouse(e.getPoint());
      if (settingPoints()) {
        // only the last segment moves: big maps repaint just its part
        final Rectangle changed = lastSegment();
        pointer = Optional.of(onMap(e.getPoint()));
        changed.add(lastSegment());
        repaint(changed);
      }
      if (showsPlaces()) {
        final Optional<Place> over = placeAt(e.getPoint());
        setCursor(
            over.isPresent()
                ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                : Cursor.getDefaultCursor());
        // a marker shows its whole name while the mouse is over it
        if (!over.equals(hoveredPlace)) {
          hoveredPlace = over;
          repaint();
        }
      }
    }

    @Override
    public void mouseDragged(final MouseEvent e) {
      hovered = Optional.empty();
      mouseOver = true;
      followMouse(e.getPoint());
      if (strokeAt != null) {
        if (!strokeDropped) {
          strokeAlong(strokeAt, e.getPoint());
        }
        strokeAt = e.getPoint();
        strokeMoved |= strokeFrom.distance(e.getPoint()) > CLICK_SLOP;
      } else if (!line.isEmpty()
          && (!byPoints || lassoing)
          && SwingUtilities.isLeftMouseButton(e)) {
        final Point at = onMap(e.getPoint());
        strokeMoved |= lassoing && strokeFrom.distance(e.getPoint()) > CLICK_SLOP;
        if (byCircle || byRect) {
          final Point from = line.getFirst();
          final Point corner = e.isShiftDown() ? squared(from, at) : at;
          line = new ArrayList<>(List.of(from, corner));
          repaint();
        } else if (!at.equals(line.get(line.size() - 1))) {
          line.add(at);
          // the moves of the next LINE_CHECK_MS are checked together, at its end
          if (lineCheck.isPresent() && !lineCheckTimer.isRunning()) {
            lineCheckTimer.start();
          }
          repaint();
        }
      } else if (lineDrag) {
        // Esc dropped the line being dragged: the map stays where it is
        return;
      } else if (boxDrag) {
        if (boxFrom != null) {
          final Rectangle choosing = new Rectangle(boxFrom);
          choosing.add(e.getPoint());
          box = Optional.of(choosing);
          repaint();
        }
      } else if (overlayDragged.isPresent() && dragFrom != null) {
        final Point now = e.getLocationOnScreen();
        overlayDraggedBy =
            new Point(
                (int) Math.round((now.x - dragFrom.x) / zoom),
                (int) Math.round((now.y - dragFrom.y) / zoom));
        repaint();
      } else if (dragged != null && dragFrom != null) {
        final Point now = e.getLocationOnScreen();
        draggedBy = new Point(now.x - dragFrom.x, now.y - dragFrom.y);
        repaint();
      } else if (dragFrom != null && viewport().isPresent()) {
        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        final Point now = e.getLocationOnScreen();
        panBy(now.x - dragFrom.x, now.y - dragFrom.y);
        dragFrom = now;
      }
    }

    @Override
    public void mouseWheelMoved(final MouseWheelEvent e) {
      hovered = Optional.empty();
      if ((e.getModifiersEx() & InputEvent.CTRL_DOWN_MASK) != 0) {
        zoomAt(e.getPoint(), e.getWheelRotation() < 0 ? 1.15 : 1 / 1.15);
      } else if (editsOverlay
          && overlay.isPresent()
          && overlay.get().wheeled(onMap(e.getPoint()), e.getPreciseWheelRotation())) {
        repaint();
      } else if (viewport().map(JViewport::getParent).orElse(null) instanceof JScrollPane scroll) {
        scroll.dispatchEvent(SwingUtilities.convertMouseEvent(MapCanvas.this, e, scroll));
      }
    }
  }
}
