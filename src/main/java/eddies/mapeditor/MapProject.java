package eddies.mapeditor;

import games.strategy.triplea.Constants;
import games.strategy.triplea.EngineImageLoader;
import games.strategy.triplea.image.ImageTransformer;
import games.strategy.triplea.ui.mapdata.MapData;
import games.strategy.triplea.ui.mapdata.PlayerColors;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import org.triplea.generic.xml.reader.XmlMapper;
import org.triplea.generic.xml.reader.exceptions.XmlParsingException;
import org.triplea.io.FileUtils;
import org.triplea.java.ColorUtils;
import org.triplea.map.data.elements.AttachmentList;
import org.triplea.map.data.elements.Game;
import org.triplea.map.data.elements.Info;
import eddies.mapeditor.MapChecks.Problem;
import eddies.mapeditor.MapFiles.Group;
import eddies.mapeditor.MapFiles.Marker;
import eddies.mapeditor.MapFiles.NationUnit;
import eddies.mapeditor.MapFiles.Redrawn;
import eddies.mapeditor.MapFiles.UnitPicture;
import eddies.mapeditor.MapPicture.DetectedMap;
import eddies.mapeditor.MapPicture.DetectedTerritory;
import eddies.mapeditor.MapPicture.Neighbours;

/**
 * A map open in the map maker: the game and its map files as last saved, as they are now, and the
 * steps between them to undo and redo. Each step is a whole game with its files, as {@link MapXml}
 * changes make new ones. A new map has no file until it is saved the first time.
 */
final class MapProject {
  private static final String NEUTRAL_REFUSED =
      "TripleA keeps the name Neutral for land without owner";
  private static final String UNTITLED = "Untitled map";
  // distinct colors for new nations, before any made up; also the colors Nations suggests
  static final List<Color> NATION_COLORS =
      List.of(
          new Color(0xC0392B),
          new Color(0x2E86C1),
          new Color(0x28B463),
          new Color(0xD68910),
          new Color(0x8E44AD),
          new Color(0x17A589),
          new Color(0x7F8C8D),
          new Color(0xF1C40F));

  // greys apart from each other and from the main colors' grey (0x7F8C8D), for minor nations
  static final List<Color> MINOR_COLORS =
      List.of(new Color(0x2C3E50), new Color(0xBDC3C7), new Color(0xE5E7E9));

  /**
   * The colors of the palette that are not alike any of the others, eg the other nations':
   * suggestions that stand apart on the map.
   */
  static List<Color> freeColors(final List<Color> palette, final Collection<Color> others) {
    return palette.stream()
        .filter(c -> others.stream().noneMatch(o -> distance(c, o) < ALIKE))
        .toList();
  }

  // below this distance in RGB two colors are hard to tell apart on the map
  private static final double ALIKE = 60;

  private static double distance(final Color a, final Color b) {
    return Math.sqrt(
        Math.pow(a.getRed() - b.getRed(), 2)
            + Math.pow(a.getGreen() - b.getGreen(), 2)
            + Math.pow(a.getBlue() - b.getBlue(), 2));
  }

  // TripleA's colors for nations without one in map.properties, in its order (PlayerColors)
  private static final List<Color> GAME_COLORS =
      List.of(
          Color.RED,
          Color.MAGENTA,
          Color.YELLOW,
          Color.ORANGE,
          Color.CYAN,
          Color.GREEN,
          Color.PINK,
          Color.GRAY);

  // 600 MB: about 60 lines drawn into a 2000x1200 picture; into a huge one, which keeps only the
  // tiles a line changes, many more. Not final, as tests lower it
  private static long undoPictureBytes = 600_000_000L;
  private final Deque<State> undos = new ArrayDeque<>();
  // a picture with lines drawn into it: the picture it came from, so a save writes changed tiles;
  // that first one stays in memory while a later one is used, outside the undo pictures' limit
  private final Map<BufferedImage, BufferedImage> drawnOn = new WeakHashMap<>();
  // how often a picture held was changed in place ({@link #changeInPlace}, undo and redo of it)
  private int pictureEdits;
  // the files the next save writes, as last asked, and the step they were found for
  private List<Path> toSave = List.of();
  @Nullable private State toSaveOf;
  // how many files or kinds of pictures a line about a save names
  private static final int FILES_NAMED = 4;
  // folders a save writes many pictures into (the file's folder or the one above), and what one
  // is called
  private static final Map<String, String> PICTURES_COUNTED =
      Map.of(
          "baseTiles", "tile", "reliefTiles", "relief tile", "flags", "flag", "units",
          "unit picture");
  // how much wider than a line its stroke counts, so one ending on a border line reaches it
  private static final int STROKE_MARGIN = 4;
  // pixels around a line drawn or erased in place that are cut out with it
  private static final int IN_PLACE_MARGIN = 64;
  // a piece painted over a neighbour smaller than this, in square pixels, takes nothing
  private static final double RESHAPE_SLIVER = 4;
  // how far apart the outlines of neighbours may lie, as each goes to the middle of their line
  private static final int RESHAPE_GAP = 3;
  // a take less deep than this on average, a few lines' widths, is a strip along the border, as
  // an outline drawn along it leaves beyond its jags
  private static final double RESHAPE_GRAZE = 10;
  // two territories that lie side by side by no more pixels than this meet in a corner only
  private static final int CORNER = 5;
  // a resized picture: the picture it was made from, so a save writes its tiles and leaves the
  // small map and the preview, which show the same map, as they are
  private final Map<BufferedImage, BufferedImage> resizedFrom = new WeakHashMap<>();
  private final Deque<State> redos = new ArrayDeque<>();
  private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
  private @Nullable Path xmlFile;
  private @Nullable Path folder;
  // the folders a resize of a picture too big to hold writes its tiles into, and a save moves the
  // tiles there were aside into, for undo; deleted when the map is closed or the editor ends
  private @Nullable Path staging;
  private int stagingCount;
  // where the last save moved the tiles there were, for the states that showed them
  private @Nullable Path tilesAside;
  // while Resize map works in the background: the tools show it, eg a spinner beside the button
  private boolean resizing;
  // while Create relief makes the whole relief in the background, wherever it was started
  private boolean makingRelief;
  private boolean redrawingBorders;
  private static final Set<Path> STAGING_ROOTS = ConcurrentHashMap.newKeySet();

  static {
    Runtime.getRuntime()
        .addShutdownHook(new Thread(() -> STAGING_ROOTS.forEach(MapProject::deleteQuietly)));
  }
  // the name of a map made here, written into its game whenever that is written
  private @Nullable String mapName;
  private State saved;
  private State current;
  // the quick problems of a step, worked out once for the overview and the map's markers
  private @Nullable State problemsOf;
  // the colors TripleA shows and the impassable territories, once per step
  private @Nullable State gameColorsOf;
  private Map<String, Color> gameColors = Map.of();
  private Color impassableColor = PlayerColors.DEFAULT_IMPASSABLE_COLOR;
  private Set<String> impassable = Set.of();
  private List<Problem> problems = List.of();
  private List<Problem> fineProblems = List.of();
  // how many territories changed since the save, worked out once per step and save for the legend
  private @Nullable State changedOf;
  private @Nullable State changedSince;
  // the saved game's territories, looked up once per save: one not among them is new
  private @Nullable State savedNamesOf;
  private Set<String> savedNames = Set.of();
  // the game as Done made it of a drawing, with its territories: the start they are compared with
  private @Nullable Game madeByDone;
  private Set<String> madeNames = Set.of();
  // the step being taken is Done's on a drawing
  private boolean doneMakes;
  private long changedCount;

  /**
   * One step: the game, the map's files, which change together when a territory is renamed, the
   * texts beside them, and the lines drawn into the picture since territories were last made
   * from it.
   */
  private record State(Game game, MapFiles files, MapTexts texts, Optional<Drawn> drawn) {

    State(final Game game, final MapFiles files, final MapTexts texts) {
      this(game, files, texts, Optional.empty());
    }

    /**
     * The pictures the step holds in memory: the map's, its relief, the Draw tool's land,
     * terrain, as far as held, and the tiles of a picture changed in
     * place as the step has them.
     */
    List<BufferedImage> pictures() {
      return Stream.concat(
              Stream.of(
                      files.picture(),
                      files.relief(),
                      files.land(),
                      files.terrain())
                  .flatMap(Optional::stream),
              files.pictureTiles().stream().flatMap(t -> t.heldTiles().stream()))
          .toList();
    }
  }

  /**
   * The lines drawn or erased in the picture since territories were last made: where Make
   * territories looks, and each stroke, which tells it what the map maker meant to change.
   */
  record Drawn(List<Stroke> strokes) {

    Drawn {
      strokes = List.copyOf(strokes);
    }

    /** Where Make territories looks: every stroke's region. */
    Rectangle region() {
      return strokes.stream()
          .map(Stroke::region)
          .reduce(Rectangle::union)
          .orElseGet(Rectangle::new);
    }

    Drawn with(final Drawn more) {
      return new Drawn(Stream.concat(strokes.stream(), more.strokes().stream()).toList());
    }

    Drawn scaled(final double factor) {
      return new Drawn(strokes.stream().map(stroke -> stroke.scaled(factor)).toList());
    }
  }

  /**
   * Whether a stroke drew a line into the picture (pencil, circle, split), erased lines, or
   * painted land or sea (Draw), which moves coasts on purpose, or moved borders (Draw).
   */
  enum Kind {
    DRAWN,
    ERASED,
    PAINTED,
    MOVED
  }

  /**
   * A line drawn or erased in the picture.
   *
   * @param area what it covered, a little wider than the line
   * @param region its bounds grown to reach the territories it touches
   */
  record Stroke(Kind kind, Area area, Rectangle region) {

    Stroke {
      area = new Area(area);
      region = new Rectangle(region);
    }

    @Override
    public Area area() {
      return new Area(area);
    }

    @Override
    public Rectangle region() {
      return new Rectangle(region);
    }

    /**
     * Whether the stroke lets the territory take land that was the other's: erased or painted, it
     * reaches both, eg the eraser on the line between them, or land painted joining two islands;
     * not a pencil line, nor a gap in an old line; nor land painted past the border of two lands
     * that touched, as their border line ends at the old coast.
     */
    boolean lets(final MapFiles.Move move, final MapFiles from, final Game game) {
      // borders moved again and again may reach land whose first neighbour was another territory
      if (kind == Kind.MOVED) {
        return crosses(from.polygons().getOrDefault(move.from(), List.of()));
      }
      return reachesBoth(move, from)
          && (kind == Kind.ERASED
              || (kind == Kind.PAINTED
                  && (MapXml.isWater(game, move.into())
                      || MapXml.isWater(game, move.from())
                      || !OutlineCut.touches(
                          from.polygons().getOrDefault(move.into(), List.of()),
                          from.polygons().getOrDefault(move.from(), List.of())))));
    }

    /** Whether land or sea was painted over both territories, eg past the border between them. */
    boolean paintedOver(final MapFiles.Move move, final MapFiles from) {
      return kind == Kind.PAINTED && reachesBoth(move, from);
    }

    private boolean reachesBoth(final MapFiles.Move move, final MapFiles from) {
      return kind != Kind.DRAWN
          && crosses(from.polygons().getOrDefault(move.into(), List.of()))
          && crosses(from.polygons().getOrDefault(move.from(), List.of()));
    }

    Stroke scaled(final double factor) {
      // both corners outward, so the region still holds the line
      final int left = (int) Math.floor(region.x * factor);
      final int top = (int) Math.floor(region.y * factor);
      return new Stroke(
          kind,
          area.createTransformedArea(AffineTransform.getScaleInstance(factor, factor)),
          new Rectangle(
              left,
              top,
              (int) Math.ceil((region.x + region.width) * factor) - left,
              (int) Math.ceil((region.y + region.height) * factor) - top));
    }

    /**
     * Whether the stroke crosses the change anywhere, so the map maker touched it: an old or new
     * outline of a territory in it, a merge's too, or a new area.
     */
    boolean crosses(final Group group, final MapFiles from, final Redrawn redrawn) {
      return crosses(outlinesOf(group.territories(), group.added(), from, redrawn));
    }

    private static List<Polygon> outlinesOf(
        final List<String> territories,
        final List<DetectedTerritory> added,
        final MapFiles from,
        final Redrawn redrawn) {
      final List<Polygon> outlines = new ArrayList<>();
      territories.forEach(
          t -> {
            outlines.addAll(from.polygons().getOrDefault(t, List.of()));
            outlines.addAll(redrawn.files().polygons().getOrDefault(t, List.of()));
          });
      added.forEach(area -> outlines.addAll(area.outlines()));
      return outlines;
    }

    private boolean crosses(final List<Polygon> outlines) {
      return outlines.stream()
          .filter(outline -> outline.getBounds().intersects(region))
          .anyMatch(
              outline -> {
                final Area common = new Area(outline);
                common.intersect(area);
                return !common.isEmpty();
              });
    }
  }

  MapProject(final Path xmlFile, final Game game, final MapFiles files) {
    this.xmlFile = xmlFile;
    folder = files.folder().orElseGet(() -> mapFolderOf(xmlFile));
    saved = new State(game, files, MapTexts.read(folder));
    current = whole(saved);
  }

  private MapProject(final Game game) {
    saved = new State(game, MapFiles.none(), MapTexts.none());
    current = whole(saved);
  }

  /**
   * The state with what TripleA needs to start the game: a territory attachment for every land
   * territory, a nation without capital marked optional, and the nations' colors written as
   * TripleA reads them; a map opened without it has it as a change to save.
   */
  private static State whole(final State state) {
    final Game whole =
        MapXml.withoutCapitalOptional(MapXml.withTerritoryAttachments(state.game()));
    final MapFiles files = state.files().withReadableColors();
    return whole == state.game() && files == state.files()
        ? state
        : new State(whole, files, state.texts(), state.drawn());
  }

  /**
   * The step with a color for land without owner, when it makes the first such land of a map
   * that had none (so every new map) and map.properties gives it no color: TripleA then takes
   * the first of its colors for nations without one, a bright red, so the editor's calm one is
   * written; Map look's "Land without owner" changes it. A map opened with such land keeps
   * TripleA's color, which players know it by. Impassable land has a color of its own.
   */
  private State withNeutralColor(final State next) {
    // only for a map with territories to fill: a game file alone gets no map.properties
    if (!next.files().hasOutlines()
        || next.files().nationColor(Constants.PLAYER_NAME_NEUTRAL).isPresent()
        || !hasLandWithoutOwner(next.game())
        || (current.files().hasOutlines() && hasLandWithoutOwner(current.game()))) {
      return next;
    }
    return new State(
        next.game(),
        next.files().withNationColor(Constants.PLAYER_NAME_NEUTRAL, MapCanvas.NEUTRAL),
        next.texts(),
        next.drawn());
  }

  private static boolean hasLandWithoutOwner(final Game game) {
    final Map<String, String> owners = MapXml.ownersByTerritory(game);
    final Set<String> seas = MapXml.seaZones(game);
    final Set<String> impassable = impassable(game);
    return MapXml.territories(game).stream()
        .anyMatch(t -> !owners.containsKey(t) && !impassable.contains(t) && !seas.contains(t));
  }

  /**
   * The territories no unit may enter, the attachments read once; of several territory
   * attachments the last counts, as in TripleA and {@link MapXml#isImpassable}.
   */
  private static Set<String> impassable(final Game game) {
    final Map<String, Boolean> last = new HashMap<>();
    AttachmentsXml.kept(game).stream()
        .filter(a -> AttachmentsXml.isNamed(a, Constants.TERRITORY_ATTACHMENT_NAME))
        .forEach(
            a ->
                last.put(
                    String.valueOf(a.getAttachTo()),
                    AttachmentsXml.options(a).stream()
                        .filter(o -> AttachmentsXml.isOption(o, "isImpassable"))
                        .map(o -> o.getValue())
                        .filter(Objects::nonNull)
                        .findFirst()
                        .filter(Boolean::parseBoolean)
                        .isPresent()));
    return last.entrySet().stream()
        .filter(Map.Entry::getValue)
        .map(Map.Entry::getKey)
        .collect(Collectors.toSet());
  }

  /** A step with this game and these files, the texts and the borders drawn as they are. */
  private State state(final Game game, final MapFiles files) {
    return new State(game, files, current.texts(), current.drawn());
  }

  /** The folder of the map the game XML belongs to: above its "games" folder, else its own. */
  private static Path mapFolderOf(final Path xmlFile) {
    final Path parent = xmlFile.toAbsolutePath().getParent();
    return parent.getFileName() != null
            && "games".equals(parent.getFileName().toString())
            && parent.getParent() != null
        ? parent.getParent()
        : parent;
  }

  /** Opens the game; notes in a file of their own beside it count, as the game shows those. */
  static MapProject open(final Path xmlFile) throws IOException, XmlParsingException {
    final byte[] bytes = Files.readAllBytes(xmlFile);
    try (InputStream xml = new ByteArrayInputStream(bytes)) {
      final Game game = new XmlMapper(xml).mapXmlToObject(Game.class);
      GameXmlKeeper.remember(bytes, game);
      final Path notes = notesFile(xmlFile);
      return new MapProject(
          xmlFile,
          Files.exists(notes) ? MapXml.withNotes(game, MapFolder.readNotes(notes)) : game,
          MapFiles.of(xmlFile));
    }
  }

  /**
   * The game's notes file, eg games/my_map.notes.html: the game shows the notes in it, and makes it
   * from the notes in the game file when it is missing.
   */
  static Path notesFile(final Path xmlFile) {
    final String name = xmlFile.getFileName().toString();
    return xmlFile.resolveSibling(name.replaceFirst("\\.xml$", "") + ".notes.html");
  }

  /**
   * A new map, not saved yet: the rules of the map maker's template (classic units, purchases and
   * turn) without nations, territories or picture.
   */
  static MapProject newEmpty() {
    try (InputStream xml = MapProject.class.getResourceAsStream("new-game.xml")) {
      return new MapProject(new XmlMapper(xml).mapXmlToObject(Game.class));
    } catch (final IOException | XmlParsingException e) {
      throw new IllegalStateException("The map maker's template of a new game is missing", e);
    }
  }

  /**
   * A new map as the new-map wizard makes it: the template with the territories found in the
   * picture and these nations, saved as a map of its own in the maps folder and opened from there,
   * so its history starts with the saved map.
   *
   * @param picture the map's picture, null to load one later
   * @throws IOException also for a name without letters or digits or of a map that is there
   */
  static NewMap newMap(
      final String mapName,
      @Nullable final BufferedImage picture,
      final List<String> nations,
      final Path mapsFolder)
      throws IOException, XmlParsingException {
    return newMap(
        mapName, picture, picture == null ? null : MapPicture.detect(picture), nations, mapsFolder);
  }

  /**
   * Like {@link #newMap(String, BufferedImage, List, Path)}, with what was already found in the
   * picture, eg by the wizard to show it, so a big picture is not searched twice.
   */
  static NewMap newMap(
      final String mapName,
      @Nullable final BufferedImage picture,
      @Nullable final DetectedMap found,
      final List<String> nations,
      final Path mapsFolder)
      throws IOException, XmlParsingException {
    final MapProject made = newEmpty();
    if (picture != null) {
      made.loadPicture(
          picture, Objects.requireNonNull(found, "a picture comes with what was found in it"));
    }
    final List<String> refused = new ArrayList<>();
    for (final String line : nations) {
      final String nation = line.strip();
      if (!nation.isEmpty() && !made.addNation(nation)) {
        refused.add(nation);
      }
    }
    made.saveAsNewMap(mapName, mapsFolder);
    final Path xml = made.getXmlFile().orElseThrow();
    final MapProject opened = open(xml);
    // the picture stays held, the same as the tiles just written, so a split can draw into it
    return new NewMap(
        picture == null
            ? opened
            : new MapProject(xml, opened.game(), opened.getFiles().withPicture(picture)),
        List.copyOf(refused));
  }

  /**
   * A map the new-map wizard made, the nation names it refused, eg twice the same, and the
   * countries Draw brings onto it once it opens, for Draw a map's base map.
   */
  record NewMap(
      MapProject project, List<String> refusedNations, Optional<GeoData.Request> baseMap) {
    NewMap(final MapProject project, final List<String> refusedNations) {
      this(project, refusedNations, Optional.empty());
    }

    NewMap withBaseMap(final GeoData.Request countries) {
      return new NewMap(project, refusedNations, Optional.of(countries));
    }
  }

  /** The game XML, empty for a new map not saved yet. */
  Optional<Path> getXmlFile() {
    return Optional.ofNullable(xmlFile);
  }

  /** The map's folder, empty for a new map not saved yet. */
  Optional<Path> getFolder() {
    return Optional.ofNullable(folder);
  }

  /**
   * The name to show: a map's made here, else the opened game's or its file's, else "Untitled map".
   */
  String name() {
    return Optional.ofNullable(mapName)
        .or(
            () ->
                getXmlFile()
                    .map(
                        file ->
                            Optional.ofNullable(game().getInfo())
                                .map(Info::getName)
                                .orElse(file.getFileName().toString())))
        .orElse(UNTITLED);
  }

  /**
   * Gives the map the name: the game's name, as players choose it, one step like any edit. A map
   * made here keeps the folder's name the game finds its files by, in the game from now on.
   */
  void rename(final String newName) {
    final String folderName = mapName;
    mapName = null;
    edit(
        g ->
            MapXml.withGameName(
                folderName == null ? g : MapXml.withMapName(g, folderName), newName));
  }

  Game game() {
    return current.game();
  }

  /** The step the map is at: the same while no change, undo or redo came since. */
  Object currentStep() {
    return current;
  }

  /**
   * How many steps after the one given changed only Draw's points up to the current step; empty
   * when the current step is not reached so from it, eg after another change or once it is
   * forgotten.
   */
  Optional<Integer> pointsOnlySince(final Object step) {
    State later = current;
    int steps = 0;
    for (final State before : undos) {
      if (later == step) {
        return Optional.of(steps);
      }
      if (before.game() != later.game()
          || before.texts() != later.texts()
          || !before.drawn().equals(later.drawn())
          || !before.files().differsInPointsOnly(later.files())) {
        return Optional.empty();
      }
      later = before;
      steps++;
    }
    return later == step ? Optional.of(steps) : Optional.empty();
  }

  /** The map's outlines, centers, colors and picture as they are now. */
  MapFiles getFiles() {
    return current.files();
  }

  /** Called after every change, undo and save. */
  void onChange(final Runnable listener) {
    listeners.add(listener);
  }

  /** Applies a change; one that changes nothing is no step to undo. */
  void edit(final UnaryOperator<Game> change) {
    final Game changed = change.apply(current.game());
    if (changed != current.game()) {
      step(state(changed, current.files()));
    }
  }

  /**
   * Removes the attachment at the index with its objectives text and group entry, eg a trigger
   * the objectives file lists, as one step (Triggers, Attachments).
   */
  void removeAttachment(final int index) {
    final AttachmentList.Attachment removed = AttachmentsXml.attachments(game()).get(index);
    final Game without = AttachmentsXml.withoutAttachment(game(), index);
    edit(g -> without, texts -> texts.withoutObjectiveTextOf(without, removed));
  }

  /**
   * Changes the game and the texts beside it together, eg a trigger and its message, as one step;
   * one that changes neither is no step.
   */
  void edit(final UnaryOperator<Game> change, final UnaryOperator<MapTexts> textChange) {
    final Game changed = change.apply(current.game());
    final MapTexts changedTexts = textChange.apply(current.texts());
    if (changed != current.game() || changedTexts != current.texts()) {
      step(new State(changed, current.files(), changedTexts, current.drawn()));
    }
  }

  /** Changes the map's files, eg textures painted on territories; one changing nothing is no step. */
  void editFiles(final UnaryOperator<MapFiles> change) {
    stepFiles(change.apply(current.files()));
  }

  private void step(final State next) {
    undos.push(current);
    redos.clear();
    current = whole(withNeutralColor(next));
    if (doneMakes) {
      doneMakes = false;
      madeByDone = current.game();
      madeNames = Set.copyOf(MapXml.territories(madeByDone));
    }
    showPicture();
    forgetOldPictures();
    listeners.forEach(Runnable::run);
  }

  /**
   * The picture held shows the step's tiles, eg after an undo of a line drawn in place. Its files
   * then become a new value: an undo and a redo give back the same files, but work in the
   * background read the picture while its pixels changed, and is refused by the files' identity.
   */
  private void showPicture() {
    final Optional<PictureTiles> tiles = current.files().pictureTiles();
    if (tiles.filter(PictureTiles::show).isPresent()) {
      pictureEdits++;
      final State shown =
          new State(
              current.game(),
              current.files().withPictureTiles(tiles.get()),
              current.texts(),
              current.drawn());
      if (saved == current) {
        saved = shown;
      }
      current = shown;
    }
  }

  /**
   * Drops the oldest undo steps once the pictures they hold, eg one per line drawn into it, take
   * more than {@link #undoPictureBytes}; they can no longer be undone then.
   */
  private void forgetOldPictures() {
    final int kept =
        keptSteps(
            undos.stream().map(State::pictures).toList(), current.pictures(), undoPictureBytes);
    while (undos.size() > kept) {
      undos.removeLast();
    }
  }

  /**
   * How many of the undo steps, newest first, to keep so the distinct pictures they hold (each
   * step's pictures, by the bytes of their pixels' data), besides the current ones, take at most
   * this many bytes.
   */
  static int keptSteps(
      final List<List<BufferedImage>> pictures,
      final List<BufferedImage> current,
      final long limitBytes) {
    final Set<BufferedImage> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    seen.addAll(current);
    long bytes = 0;
    int kept = 0;
    for (final List<BufferedImage> held : pictures) {
      for (final BufferedImage picture : held) {
        if (seen.add(picture)) {
          // a bit per pixel for the land, a byte for the terrain, 4 for a picture
          final DataBuffer data = picture.getRaster().getDataBuffer();
          bytes +=
              DataBuffer.getDataTypeSize(data.getDataType())
                  / 8L
                  * data.getSize()
                  * data.getNumBanks();
        }
      }
      if (bytes > limitBytes) {
        break;
      }
      kept++;
    }
    return kept;
  }

  /**
   * Sets how many bytes the undo steps' pictures may take, for tests, which set it back.
   *
   * @return the bytes before
   */
  static long setUndoPictureBytes(final long bytes) {
    final long before = undoPictureBytes;
    undoPictureBytes = bytes;
    return before;
  }

  /** Takes the picture as the map's, as one step; the territories stay until they are found. */
  void loadPicture(final BufferedImage picture) {
    // the Draw tool's land was of the picture before
    step(
        new State(
            game(),
            withTerrainFitting(
                current.files().withPicture(picture).withLand(Optional.empty()), picture),
            current.texts()));
  }

  /**
   * The Draw tool's terrain kept for a new picture of its size: painted by hand, not found.
   */
  private static MapFiles withTerrainFitting(final MapFiles files, final BufferedImage picture) {
    return files
        .withTerrain(
            files
                .terrain()
                .filter(
                    t ->
                        t.getWidth() == picture.getWidth()
                            && t.getHeight() == picture.getHeight()));
  }

  /**
   * Takes the picture as the map's: its territories and connections replace the game's, its
   * outlines and centers the files', as one step.
   */
  void loadPicture(final BufferedImage picture, final DetectedMap detected) {
    step(
        new State(
            MapXml.withWorld(game(), detected),
            withTerrainFitting(
                current.files().withPicture(picture, detected).withLand(Optional.empty()),
                picture),
            current.texts()));
  }

  /**
   * Renames the territory in the game and in the map's outlines and centers, as one step.
   *
   * @return false, changing nothing, for a name {@link #isFreeName} refuses, or when the old name
   *     is also a nation's or a unit's: the options name both alike, so renaming would rename them
   *     too
   */
  boolean rename(final String old, final String renamed) {
    if (whyNotRenamed(game(), old, renamed).isPresent()) {
      return false;
    }
    step(
        state(
            MapXml.withRenamedTerritory(game(), old, renamed),
            current.files().withRenamed(old, renamed)));
    return true;
  }

  /** Why {@link #rename} refuses the name for the territory, empty if it takes it. */
  Optional<String> whyNotRenamed(final String old, final String renamed) {
    return whyNotRenamed(game(), old, renamed);
  }

  /** Why the territory may not take the name, empty if it may. */
  private static Optional<String> whyNotRenamed(
      final Game game, final String old, final String renamed) {
    if (!MapXml.territories(game).contains(old)) {
      return Optional.of("no territory is called " + old);
    }
    if (MapXml.nations(game).contains(old) || MapXml.unitTypes(game).contains(old)) {
      return Optional.of("named like a nation or a unit, so it keeps its name");
    }
    return isFreeName(game, renamed)
        ? Optional.empty()
        : Optional.of("the new name is taken, or holds : < or (");
  }

  /**
   * Renames the nation wherever the game names it ({@link MapXml#withRenamedNation}), in
   * map.properties (color, unit tint, "has no capital") and in the texts (objectives, tool tips,
   * sounds, buy window tabs), all as one step. Its flags and unit pictures in the folder keep the
   * old name until the next save moves them, so an undo needs nothing on disk; until then they
   * are found under {@link MapFiles#nationFilesName}. Where another game of the map still has a
   * nation of the old name, that name keeps the settings and texts the games share.
   *
   * @return false, changing nothing, where {@link #whyNotRenamedNation} gives a reason
   */
  boolean renameNation(final String old, final String renamed) {
    if (whyNotRenamedNation(old, renamed).isPresent()) {
      return false;
    }
    final boolean shared = isInOtherGame(old);
    final MapFiles files = current.files();
    final MapTexts texts = current.texts();
    step(
        new State(
            MapXml.withRenamedNation(game(), old, renamed),
            shared
                ? files.withRenamedNationKeeping(old, renamed)
                : files.withRenamedNation(old, renamed),
            shared
                ? texts.withRenamedNationKeeping(game(), old, renamed)
                : texts.withRenamedNation(game(), old, renamed),
            current.drawn()));
    return true;
  }

  private boolean isInOtherGame(final String nation) {
    return folder != null
        && xmlFile != null
        && MapFolder.otherGameHasNation(folder, xmlFile, nation);
  }

  /** Why the nation may not take the name, in words for the map maker; empty if it may. */
  Optional<String> whyNotRenamedNation(final String old, final String renamed) {
    final Game game = game();
    if (!MapXml.nations(game).contains(old)) {
      return Optional.of("No nation is called " + old + ".");
    }
    if (renamed.isBlank()) {
      return Optional.of("A nation needs a name.");
    }
    if (!renamed.strip().equals(renamed)) {
      return Optional.of("No spaces at the start or end.");
    }
    if (isTheGamesNeutral(renamed)) {
      return Optional.of(NEUTRAL_REFUSED + ".");
    }
    // ':' '<' '(' as for every name; the others cannot be in the names of its flags and its
    // folder of unit pictures, ';' and ',' part its name from others in the texts and lists
    if (renamed.chars().anyMatch(c -> ":<(\\/*?\">|;,".indexOf(c) >= 0)) {
      return Optional.of("No : < ( > \\ / * ? \" | ; or comma in a name.");
    }
    // told by letters alone too: Windows takes Soviets.png and soviets.png for one file
    if (!isFreeName(game, renamed)
        || MapXml.nations(game).stream()
            .anyMatch(n -> !n.equals(old) && n.equalsIgnoreCase(renamed))) {
      return Optional.of("Already used by a territory, nation or unit.");
    }
    // the options name all of these alike, so a rename would rename the other one too
    if (Stream.of(
            MapXml.territories(game),
            MapXml.unitTypes(game),
            ProductionXml.resources(game),
            ProductionXml.frontiers(game),
            RulesXml.relationshipTypes(game),
            TerritoryEffectsXml.effects(game),
            TechXml.techNames(game),
            RulesXml.delegates(game),
            RulesXml.steps(game).stream().map(step -> step.getName()).toList(),
            MapXml.properties(game).stream().map(property -> property.getName()).toList(),
            ProductionXml.rules(game).stream().map(rule -> rule.getName()).toList(),
            ProductionXml.rules(ProductionXml.repairView(game)).stream()
                .map(rule -> rule.getName())
                .toList(),
            ProductionXml.frontiers(ProductionXml.repairView(game)),
            AttachmentsXml.attachments(game).stream().map(a -> a.getName()).toList())
        .anyMatch(names -> names.contains(old))) {
      return Optional.of(old + " also names something else: it stays.");
    }
    if (MapXml.buildsNamesFrom(game, old)) {
      return Optional.of("foreach attachments build names from it: it stays.");
    }
    return filesNameTakenBy(renamed)
        .filter(other -> !other.equals(old))
        .map(other -> "Save first: " + other + "'s pictures still have this name.");
  }

  /** The nation renamed since the last save whose pictures in the folder still have the name. */
  private Optional<String> filesNameTakenBy(final String name) {
    return getFiles().renamedNations().entrySet().stream()
        .filter(e -> e.getValue().equalsIgnoreCase(name))
        .map(Map.Entry::getKey)
        .findFirst();
  }

  /** How many territories {@link #renameAll} renamed, and the lines it refused with the reason. */
  record Renamed(int count, List<String> refused) {}

  /**
   * Renames territories by lines "old name;new name" ("," or "=" may stand for ";"), all as one
   * step, each as {@link #rename} does. Blank lines, lines starting with '#' and lines without a
   * new name, as {@link #nameList} writes them, are skipped.
   */
  Renamed renameAll(final List<String> lines) {
    Game game = game();
    MapFiles files = getFiles();
    int count = 0;
    final List<String> refused = new ArrayList<>();
    for (final String raw : lines) {
      // a spreadsheet's UTF-8 file may start with a byte order mark
      final String line = raw.replace("﻿", "").strip();
      if (line.isEmpty() || line.charAt(0) == '#') {
        continue;
      }
      final int separator = separator(line);
      if (separator < 0) {
        refused.add(line + ": no ; , or = between the old and the new name");
        continue;
      }
      final String old = line.substring(0, separator).strip();
      final String renamed = line.substring(separator + 1).strip();
      if (renamed.isEmpty() || renamed.equals(old)) {
        continue;
      }
      final Optional<String> why = whyNotRenamed(game, old, renamed);
      if (why.isPresent()) {
        refused.add(line + ": " + why.get());
        continue;
      }
      game = MapXml.withRenamedTerritory(game, old, renamed);
      files = files.withRenamed(old, renamed);
      count++;
    }
    if (count > 0) {
      step(state(game, files));
    }
    return new Renamed(count, List.copyOf(refused));
  }

  /** Where the old name ends: at ';', else '=', else ',' as names hold commas more often. */
  private static int separator(final String line) {
    return IntStream.of(line.indexOf(';'), line.indexOf('='), line.indexOf(','))
        .filter(i -> i >= 0)
        .findFirst()
        .orElse(-1);
  }

  /** The territories as lines "name;" for {@link #renameAll}, to fill in the new names. */
  List<String> nameList() {
    return MapXml.territories(game()).stream().map(t -> t + ";").toList();
  }

  /**
   * Whether a territory, nation or unit type may take the name: not blank, no spaces around it,
   * none of ':' '<' '(' that the game's and map's files cannot hold, and not the name of a
   * territory, nation or unit type already, as options name them alike.
   */
  boolean isFreeName(final String name) {
    return isFreeName(game(), name);
  }

  /**
   * Why a new territory, nation or unit type may not take the name, as {@link #isFreeName} judges
   * it; empty when it may, and for a blank name (the caller's button is off then).
   */
  Optional<String> nameProblem(final String name) {
    if (name.isBlank() || isFreeName(name)) {
      return Optional.empty();
    }
    if (name.chars().anyMatch(c -> ":<(".indexOf(c) >= 0)) {
      return Optional.of("Must not contain : < or (");
    }
    return name.strip().equals(name)
        ? Optional.of("Already used by a territory, nation or unit")
        : Optional.of("No spaces at the start or end");
  }

  /**
   * As {@link #nameProblem} for a new nation; also a name whose flags and unit pictures in the
   * folder are still those of a nation renamed since the last save.
   */
  Optional<String> nationNameProblem(final String name) {
    return filesNameTakenBy(name)
        .map(other -> "Save first: " + other + "'s pictures still have this name")
        .or(() -> Optional.of(NEUTRAL_REFUSED).filter(why -> isTheGamesNeutral(name)))
        .or(() -> nameProblem(name));
  }

  /**
   * Whether the name is the one TripleA gives the owner of land and sea without owner: it tells
   * players by their names alone, so a nation of that name owns every sea zone and the game stops
   * at its turn's end, "No territory attachment for …".
   */
  static boolean isTheGamesNeutral(final String nation) {
    return Constants.PLAYER_NAME_NEUTRAL.equals(nation);
  }

  /**
   * The first of base, "base 2", "base 3", ... that {@link #isFreeName} takes and alsoTaken has not.
   */
  String freeName(final String base, final Collection<String> alsoTaken) {
    return IntStream.iterate(1, i -> i + 1)
        .mapToObj(i -> i == 1 ? base : base + " " + i)
        .filter(name -> isFreeName(name) && !alsoTaken.contains(name))
        .findFirst()
        .orElseThrow();
  }

  private static boolean isFreeName(final Game game, final String name) {
    return !name.isBlank()
        && name.strip().equals(name)
        && name.chars().noneMatch(c -> ":<(".indexOf(c) >= 0)
        && Stream.of(MapXml.territories(game), MapXml.nations(game), MapXml.unitTypes(game))
            .noneMatch(names -> names.contains(name));
  }

  /**
   * Adds a nation with its turn and a color of its own, as one step.
   *
   * @return false, changing nothing, for a name {@link #isFreeName} refuses and for the game's
   *     own Neutral ({@link #isTheGamesNeutral})
   */
  boolean addNation(final String nation) {
    return addNation(nation, Optional.empty());
  }

  /**
   * As {@link #addNation(String)}; the nation buys, and repairs, what the other one does, from
   * lists of its own with the same rules ({@link ProductionXml#withPurchasesLike}), all one step.
   */
  boolean addNation(final String nation, final Optional<String> buysLike) {
    if (!isFreeName(nation)
        || isTheGamesNeutral(nation)
        || filesNameTakenBy(nation).isPresent()) {
      return false;
    }
    final Game added = MapXml.withNation(game(), nation);
    step(
        state(
            buysLike.map(like -> ProductionXml.withPurchasesLike(added, nation, like)).orElse(added),
            current.files().withNationColor(nation, newNationColor())));
    return true;
  }

  /** The first of the colors no nation has, else one made up. */
  private Color newNationColor() {
    final Set<Color> used =
        MapXml.nations(game()).stream()
            .flatMap(n -> getFiles().nationColor(n).stream())
            .collect(Collectors.toSet());
    return NATION_COLORS.stream()
        .filter(c -> !used.contains(c))
        .findFirst()
        .orElseGet(() -> Color.getHSBColor((used.size() * 0.618f) % 1, 0.6f, 0.75f));
  }

  /**
   * The nation's color as TripleA shows it: from map.properties, else the one TripleA gives a
   * nation without ({@link #gameColors}), so the editor and the game agree.
   */
  Color nationColor(final String nation) {
    return Optional.ofNullable(gameColors().get(nation))
        .or(() -> getFiles().nationColor(nation))
        .orElseGet(() -> ColorUtils.randomColor(nation.hashCode()));
  }

  /** The color of land no unit may enter ({@link MapFiles#impassableColor}), read once per step. */
  Color impassableColor() {
    gameColors();
    return impassableColor;
  }

  /** The color of land without owner, which TripleA takes as that of a nation named Neutral. */
  Color neutralColor() {
    return nationColor(Constants.PLAYER_NAME_NEUTRAL);
  }

  /** Whether no unit may enter the territory, which TripleA fills in a color of its own. */
  boolean isImpassable(final String territory) {
    gameColors();
    return impassable.contains(territory);
  }

  /**
   * The colors of the nations and of the owners of land: map.properties' (read here once, as
   * every filled territory asks), and for those without one the color TripleA gives: the next of
   * its fixed ones (PlayerColors), then one made from the name, in the order it first asks, which
   * is the territories' order in the game when it draws its small map: land that is not
   * impassable, its owner or Neutral. Nations without land are asked later, for their units, so
   * they follow in the nations' order. Worked out once per step.
   */
  private Map<String, Color> gameColors() {
    if (gameColorsOf != current) {
      final Game game = game();
      impassable = impassable(game);
      impassableColor = getFiles().impassableColor();
      final Map<String, String> owners = MapXml.ownersByTerritory(game);
      final Set<String> seas = MapXml.seaZones(game);
      final Set<String> asked = new LinkedHashSet<>();
      MapXml.territories(game).stream()
          .filter(territory -> !seas.contains(territory))
          .filter(territory -> !impassable.contains(territory))
          .map(territory -> owners.getOrDefault(territory, Constants.PLAYER_NAME_NEUTRAL))
          .forEach(asked::add);
      asked.addAll(MapXml.nations(game));
      final Iterator<Color> next = GAME_COLORS.iterator();
      final Map<String, Color> colors = new HashMap<>();
      for (final String nation : asked) {
        colors.put(
            nation,
            getFiles()
                .nationColor(nation)
                .orElseGet(
                    () ->
                        next.hasNext() ? next.next() : ColorUtils.randomColor(nation.hashCode())));
      }
      gameColors = colors;
      gameColorsOf = current;
    }
    return gameColors;
  }

  /**
   * Removes the nation, all that names it and its color, as one step; unless attachments, eg
   * triggers, still name it, as the game would not load then.
   *
   * @return where it is still named, empty when it was removed
   */
  List<String> removeNation(final String nation) {
    // the unit options that only list nations let it go; the rest must be changed first
    final Game without =
        RulesXml.withoutNationInUnitLists(MapXml.withoutNation(game(), nation), nation);
    final List<String> named =
        Stream.concat(
                RulesXml.whereNamed(without, nation).stream(),
                RulesXml.whereAttachmentsOfNamed(game(), without, nation).stream())
            .toList();
    if (named.isEmpty()) {
      step(state(without, current.files().withoutNationColor(nation)));
    }
    return named;
  }

  /**
   * Removes the territory, all that belongs to it, its outline and places, as one step; unless
   * attachments, eg triggers, still name it, as the game would not load then.
   *
   * @return where it is still named, empty when it was removed
   */
  List<String> removeTerritory(final String territory) {
    final Game without = MapXml.withoutTerritory(game(), territory);
    final List<String> named = RulesXml.whereNamed(without, territory);
    if (named.isEmpty()) {
      step(state(without, current.files().withoutTerritory(territory)));
    }
    return named;
  }

  /**
   * Removes the territories, each as {@link #removeTerritory}, all as one step; one that
   * attachments still name stays.
   *
   * @return for each that stays, where it is still named; empty when all were removed
   */
  Map<String, List<String>> removeTerritories(final Collection<String> territories) {
    Game game = game();
    MapFiles files = current.files();
    final Map<String, List<String>> named = new LinkedHashMap<>();
    for (final String territory : territories) {
      final Game without = MapXml.withoutTerritory(game, territory);
      final List<String> where = RulesXml.whereNamed(without, territory);
      if (where.isEmpty()) {
        game = without;
        files = files.withoutTerritory(territory);
      } else {
        named.put(territory, where);
      }
    }
    if (game != game()) {
      step(state(game, files));
    }
    return Collections.unmodifiableMap(named);
  }

  /**
   * Why the two cannot be one territory, in plain words: land with sea, or the same one; empty
   * when {@link #mergeTerritories} may merge them.
   */
  Optional<String> mergeRefusal(final String keeper, final String other) {
    if (keeper.equals(other)) {
      return Optional.of(keeper + " cannot be merged into itself.");
    }
    final boolean keeperIsSea = MapXml.isWater(game(), keeper);
    return keeperIsSea == MapXml.isWater(game(), other)
        ? Optional.empty()
        : Optional.of(
            keeperIsSea
                ? keeper + " is a sea zone and " + other + " is land: land and sea stay apart."
                : keeper + " is land and " + other + " is a sea zone: land and sea stay apart.");
  }

  /**
   * Makes the other territory part of the keeper, as one step: its outlines become the keeper's
   * too, as several islands may be one territory, and its connections the keeper's; the keeper
   * keeps its owner, units, settings and places, the other's go with it, as {@link
   * #removeTerritory} takes them.
   *
   * @return why it was not merged: {@link #mergeRefusal}, else where attachments, eg triggers,
   *     still name the other; empty when it was merged
   */
  List<String> mergeTerritories(final String keeper, final String other) {
    final Optional<String> refusal = mergeRefusal(keeper, other);
    if (refusal.isPresent()) {
      return List.of(refusal.get());
    }
    final Game merged = withMerged(game(), keeper, other);
    final List<String> named = RulesXml.whereNamed(merged, other);
    if (named.isEmpty()) {
      step(state(merged, current.files().withMerged(keeper, other)));
    }
    return named;
  }

  /** The game without the member, its neighbours the keeper's too. */
  private static Game withMerged(final Game game, final String keeper, final String member) {
    Game merged = game;
    for (final String neighbour : MapXml.neighbors(game, member)) {
      if (!neighbour.equals(keeper) && !MapXml.neighbors(merged, keeper).contains(neighbour)) {
        merged = MapXml.withConnection(merged, keeper, neighbour);
      }
    }
    return MapXml.withoutTerritory(merged, member);
  }

  /**
   * Makes the island ({@link MapFiles#islandAt}) one more outline of the land, as one step,
   * connected to the sea zone it lies in, so its units can go by sea from there.
   */
  void addIsland(final String land, final String sea, final Polygon island) {
    final List<Polygon> outlines =
        new ArrayList<>(current.files().polygons().getOrDefault(land, List.of()));
    outlines.add(island);
    final Game game =
        MapXml.neighbors(game(), land).contains(sea)
            ? game()
            : MapXml.withConnection(game(), land, sea);
    // the land's places stay where they are, as a merge keeps the keeper's
    step(
        state(
            game,
            current.files().withOutlines(land, outlines).withPlaces(current.files().places())));
  }

  /**
   * What the territory takes of the area painted over it, Territories' Reshape: from each other
   * territory of its kind (land of land, sea zones of sea zones) the part the paint covers, inside
   * the map and outside territories of the other kind, eg an island in a sea zone; in the order of
   * the territories, none that loses nothing. Beside a take that goes deep a thin one along the
   * border ({@link #RESHAPE_GRAZE}) that is under half its neighbour is none: the paint only
   * grazed that one.
   */
  Map<String, Area> reshapeTakes(final String territory, final Area painted) {
    final MapFiles files = current.files();
    final Kinds kinds = kinds(territory);
    final Area paint = new Area(painted);
    paint.intersect(new Area(new Rectangle(files.size())));
    paint.subtract(OutlineCut.areaOf(files.polygons().getOrDefault(territory, List.of())));
    final Map<String, Area> takes = new LinkedHashMap<>();
    if (paint.isEmpty()) {
      return takes;
    }
    final Rectangle within = paint.getBounds();
    final Map<String, List<Polygon>> near = within(files, within);
    final Rectangle ownBounds = boundsOf(files.polygons().getOrDefault(territory, List.of()));
    near.forEach(
        (other, outlines) -> {
          // not one around it, eg a sea zone whose outline covers the island it lies on
          if (kinds.other().contains(other) && !boundsOf(outlines).contains(ownBounds)) {
            paint.subtract(OutlineCut.areaOf(outlines));
          }
        });
    near.forEach(
        (other, outlines) -> {
          if (kinds.same().contains(other) && !other.equals(territory)) {
            final Area taken = OutlineCut.areaOf(outlines);
            taken.intersect(paint);
            if (OutlineCut.size(taken) >= RESHAPE_SLIVER) {
              takes.put(other, taken);
            }
          }
        });
    if (takes.values().stream().anyMatch(taken -> OutlineCut.depth(taken) >= RESHAPE_GRAZE)) {
      takes
          .entrySet()
          .removeIf(
              take ->
                  OutlineCut.depth(take.getValue()) < RESHAPE_GRAZE
                      && 2 * OutlineCut.size(take.getValue())
                          < OutlineCut.size(OutlineCut.areaOf(near.get(take.getKey()))));
    }
    return takes;
  }

  /** The territories of its kind and of the other kind, worked out once per question. */
  private record Kinds(Set<String> same, Set<String> other) {}

  private Kinds kinds(final String territory) {
    final Game game = game();
    final Set<String> seaZones = MapXml.seaZones(game);
    final boolean water = seaZones.contains(territory);
    final Set<String> same = new HashSet<>();
    final Set<String> other = new HashSet<>();
    for (final String name : MapXml.territories(game)) {
      (seaZones.contains(name) == water ? same : other).add(name);
    }
    return new Kinds(same, other);
  }

  /** The territories with an outline whose bounds meet the box, in the files' order. */
  private static Map<String, List<Polygon>> within(final MapFiles files, final Rectangle box) {
    final Map<String, List<Polygon>> near = new LinkedHashMap<>();
    files
        .polygons()
        .forEach(
            (name, outlines) -> {
              if (outlines.stream().anyMatch(o -> o.getBounds().intersects(box))) {
                near.put(name, outlines);
              }
            });
    return near;
  }

  private static Rectangle boundsOf(final List<Polygon> outlines) {
    final Rectangle bounds = new Rectangle(-1, -1);
    outlines.forEach(o -> bounds.add(o.getBounds()));
    return bounds;
  }

  /** The area and what lies within a few pixels of it, as far as a gap between outlines goes. */
  private static Area grown(final Area area) {
    final Area grown = new Area(new BasicStroke(2 * RESHAPE_GAP).createStrokedShape(area));
    grown.add(area);
    return grown;
  }

  /**
   * What each neighbour keeps of its outlines once the territory took its part: without what lies
   * inside them that is another territory's, eg an island in a sea zone or an enclave, as the outer
   * ring keeps covering those.
   */
  private Map<String, Area> rests(final String territory, final Map<String, Area> takes) {
    final MapFiles files = current.files();
    final Map<String, Area> rests = new LinkedHashMap<>();
    takes.forEach(
        (other, taken) -> {
          final List<Polygon> outlines = files.polygons().get(other);
          final Rectangle bounds = boundsOf(outlines);
          final Area rest = OutlineCut.areaOf(outlines);
          rest.subtract(taken);
          within(files, bounds)
              .forEach(
                  (name, inner) -> {
                    if (!name.equals(other)
                        && !name.equals(territory)
                        && !takes.containsKey(name)
                        && inner.stream().allMatch(o -> bounds.contains(o.getBounds()))) {
                      rest.subtract(OutlineCut.areaOf(inner));
                    }
                  });
          rests.put(other, rest);
        });
    return rests;
  }

  /** The territories of the takes that keep nothing worth a territory, so they would go whole. */
  Set<String> takenWhole(final String territory, final Map<String, Area> takes) {
    return whole(rests(territory, takes));
  }

  private Set<String> whole(final Map<String, Area> rests) {
    final Set<String> whole = new LinkedHashSet<>();
    rests
        .forEach(
            (other, rest) -> {
              if (OutlineCut.size(rest) < leastKept()) {
                whole.add(other);
              }
            });
    return whole;
  }

  // a rest smaller than Make territories keeps is no territory of its own
  private double leastKept() {
    final Dimension size = current.files().size();
    return Math.max(RESHAPE_SLIVER, (double) size.width * size.height / 20_000);
  }

  /**
   * Gives the territory the area painted over its neighbours of its kind ({@link #reshapeTakes}),
   * as one step: its outlines and theirs change; in the map's picture held the lines that were
   * between them where it now lies go, and lines in the style are drawn where it now meets them
   * ({@link MapPicture#withMovedBorders}), also in a big picture drawn in place. It keeps its
   * owner, units, center and places; a neighbour's places in the land it lost are found again.
   * Territories that now touch it along more than a corner are connected; ones whose outlines
   * touched and no longer do are not. A neighbour that keeps nothing ({@link #takenWhole}) is
   * merged into it ({@link #mergeTerritories}).
   *
   * @param style the picture's lines; empty draws nothing
   * @return why nothing changed, in plain words, eg where a neighbour taken whole is still named;
   *     empty when it was reshaped
   */
  List<String> reshapeTerritory(
      final String territory,
      final Area painted,
      final Optional<MapPicture.LineStyle> style,
      final long freeBytes) {
    final MapFiles files = current.files();
    final Game game = game();
    final List<Polygon> own = files.polygons().getOrDefault(territory, List.of());
    if (own.isEmpty()) {
      return List.of(territory + " has no outline on the map to reshape.");
    }
    final Map<String, Area> takes = reshapeTakes(territory, painted);
    if (takes.isEmpty()) {
      return List.of(
          "Nothing taken: paint over neighbours of "
              + territory
              + (MapXml.isWater(game, territory) ? " that are sea zones" : " that are land")
              + ". Land and sea stay apart.");
    }
    final Map<String, Area> rests = rests(territory, takes);
    final Set<String> whole = whole(rests);
    Game changed = game;
    for (final String other : whole) {
      changed = withMerged(changed, territory, other);
      final List<String> named = RulesXml.whereNamed(changed, other);
      if (!named.isEmpty()) {
        return named;
      }
    }
    final Area ownBefore = OutlineCut.areaOf(own);
    final Area ownAfter = new Area(ownBefore);
    final Area allTaken = new Area();
    takes.values().forEach(allTaken::add);
    ownAfter.add(allTaken);
    final Rectangle box = new Rectangle(allTaken.getBounds());
    final Optional<MapPicture.LineStyle> lines = style.filter(s -> s.width() > 0);
    final boolean pictured = lines.isPresent() && files.picture().isPresent();
    if (lines.isPresent() && files.picture().isEmpty() && files.tile(0, 0).isPresent()) {
      return List.of("The map's picture is not ready yet: try again in a moment.");
    }
    final int margin = 2 * lines.map(MapPicture.LineStyle::width).orElse(0) + 16;
    box.grow(margin, margin);
    // three rasters of ints and some twenty of booleans over the box, and the part changed: 48
    // bytes a pixel, as memoryMissing counts 4 a pixel
    if (pictured && MapFiles.memoryMissing(12L * box.width * box.height, freeBytes) > 0) {
      return List.of(
          "Not enough memory to redraw the border over an area this big: paint a smaller part,"
              + " save and open the map again, or start the editor's Java with more (-Xmx).");
    }
    // outlines lie in the middle of their lines, a pixel or so apart: the gap between the
    // territory and what it takes becomes its too, and the one between what it takes of two
    // neighbours, where their line was, but no other territory's
    final Area gaps = grown(ownBefore);
    gaps.intersect(grown(allTaken));
    final List<Area> grownTakes = takes.values().stream().map(MapProject::grown).toList();
    for (int i = 0; i < grownTakes.size(); i++) {
      for (int j = i + 1; j < grownTakes.size(); j++) {
        final Area between = new Area(grownTakes.get(i));
        between.intersect(grownTakes.get(j));
        gaps.add(between);
      }
    }
    // the other territories there: those around the involved ones, eg a sea zone whose outline
    // covers an island of two territories, lie under them; the others, eg an island or an enclave
    // inside, over them, as territoryAt decides by the smallest outline
    final List<Rectangle> involvedBounds = new ArrayList<>();
    involvedBounds.add(boundsOf(own));
    takes.keySet().forEach(name -> involvedBounds.add(boundsOf(files.polygons().get(name))));
    final Map<String, List<Polygon>> under = new LinkedHashMap<>();
    final Map<String, List<Polygon>> over = new LinkedHashMap<>();
    within(files, box)
        .forEach(
            (name, outlines) -> {
              if (!name.equals(territory) && !takes.containsKey(name)) {
                final Rectangle bounds = boundsOf(outlines);
                (involvedBounds.stream().anyMatch(bounds::contains) ? under : over)
                    .put(name, outlines);
              }
            });
    over.values().forEach(outlines -> gaps.subtract(OutlineCut.areaOf(outlines)));
    rests.forEach((other, rest) -> gaps.subtract(rest));
    ownAfter.add(gaps);
    final Map<String, List<Polygon>> after = new LinkedHashMap<>();
    after.put(territory, OutlineCut.parts(ownAfter));
    // the territory and its neighbours, then every other territory there as it is, so the
    // picture's lines around an island or an enclave stay
    final List<Area> areasBefore = new ArrayList<>(List.of(ownBefore));
    // as its outlines have it, without the holes a wide gap between two outlines leaves in it,
    // where a bit of the old line would stay; but not rounded as they are, so it meets the
    // neighbours' rests everywhere and the new line is whole
    final List<Area> areasAfter = new ArrayList<>(List.of(OutlineCut.filled(ownAfter)));
    rests.forEach(
        (other, rest) -> {
          areasBefore.add(OutlineCut.areaOf(files.polygons().get(other)));
          areasAfter.add(whole.contains(other) ? new Area() : rest);
          if (!whole.contains(other)) {
            after.put(other, OutlineCut.parts(rest));
          }
        });
    final int involved = areasBefore.size();
    for (final Map<String, List<Polygon>> others : List.of(over, under)) {
      others.values().forEach(
          outlines -> {
            final Area as = OutlineCut.areaOf(outlines);
            areasBefore.add(as);
            areasAfter.add(as);
          });
    }
    final int lyingOver = over.size();
    // outlines, centers and places
    MapFiles reshaped = files;
    for (final String other : whole) {
      reshaped = reshaped.withMerged(territory, other);
    }
    for (final Map.Entry<String, List<Polygon>> outlines : after.entrySet()) {
      final String name = outlines.getKey();
      reshaped = reshaped.withOutlines(name, outlines.getValue());
      final MapFiles.Places kept = reshaped.places().withPlacesOf(files.places(), name);
      reshaped =
          reshaped.withPlaces(
              name.equals(territory) ? kept : kept.withoutPlacesIn(name, takes.get(name)));
    }
    changed = withReshapedConnections(changed, files, reshaped, after.keySet(), box);
    if (pictured && files.drawsInPlace()) {
      final MapFiles outlined = reshaped;
      final Optional<MapFiles> drawn =
          changedInPlace(
              box,
              (part, at) ->
                  MapPicture.withMovedBorders(
                      part, at, box, areasBefore, areasAfter, involved, lyingOver, lines.get()));
      if (drawn.isPresent()) {
        reshaped = outlined.withPictureTiles(drawn.get().pictureTiles().orElseThrow());
      }
    } else if (pictured) {
      final BufferedImage picture = files.picture().get();
      final Optional<BufferedImage> drawn =
          MapPicture.withMovedBorders(
              picture, new Point(), box, areasBefore, areasAfter, involved, lyingOver, lines.get());
      if (drawn.isPresent()) {
        drawnOn.put(drawn.get(), firstOf(picture));
        reshaped = reshaped.withPicture(drawn.get());
      }
    }
    step(new State(changed, reshaped, current.texts(), current.drawn()));
    return List.of();
  }

  /**
   * The game with the reshaped territories connected to those they now touch along more than a
   * corner and did not before, and no longer to those they touched so before and no longer do: a
   * connection goes the way it comes. Connections of territories that never touched, eg across a
   * strait, stay, and two that touched without one, eg across a wall, get none.
   */
  private static Game withReshapedConnections(
      final Game game,
      final MapFiles before,
      final MapFiles after,
      final Set<String> reshaped,
      final Rectangle box) {
    final Rectangle near = new Rectangle(box);
    near.grow(16, 16);
    final Set<String> around = new LinkedHashSet<>(within(after, near).keySet());
    for (final String name : reshaped) {
      around.addAll(MapXml.neighbors(game, name));
    }
    final Set<String> territories = new HashSet<>(MapXml.territories(game));
    Game changed = game;
    for (final String name : reshaped) {
      for (final String other : around) {
        if (!other.equals(name) && territories.contains(other)) {
          changed = withTouch(changed, before, after, name, other);
        }
      }
    }
    return changed;
  }

  /** The game with the two connected or no longer, as their outlines touch otherwise than before. */
  private static Game withTouch(
      final Game game,
      final MapFiles before,
      final MapFiles after,
      final String name,
      final String other) {
    final List<Polygon> now = after.polygons().getOrDefault(name, List.of());
    final List<Polygon> otherNow = after.polygons().getOrDefault(other, List.of());
    final List<Polygon> was = before.polygons().getOrDefault(name, List.of());
    final List<Polygon> otherWas = before.polygons().getOrDefault(other, List.of());
    final boolean connected = MapXml.neighbors(game, name).contains(other);
    if (!connected
        && OutlineCut.touchesAlong(now, otherNow)
        && !OutlineCut.touchesAlong(was, otherWas)) {
      return MapXml.withConnection(game, name, other);
    }
    if (connected
        && !OutlineCut.touchesAlong(now, otherNow)
        && OutlineCut.touchesAlong(was, otherWas)) {
      return MapXml.withoutConnection(game, name, other);
    }
    return game;
  }

  /**
   * Splits the territory along the cut, as one step: it keeps the kept outlines with all that
   * belongs to it; the split ones become a new territory, land or sea as it is, with its owner,
   * connected to it and to the neighbours it touches. A neighbour only the new part touches is no
   * longer the old one's; neighbours without an outline stay the old one's.
   *
   * @return false, changing nothing, for a name {@link #isFreeName} refuses
   */
  boolean splitTerritory(final String territory, final OutlineCut.Cut cut, final String newName) {
    return splitTerritory(territory, cut, newName, Optional.empty());
  }

  /**
   * Holds the picture, the map's put together from its tiles ({@link MapFiles#tilesPicture}, in
   * the background), in every state that holds none, so lines can be drawn into it and undo and
   * save see the same; no step, nobody told, as it is the picture as it is.
   */
  void holdPicture(final BufferedImage whole) {
    if (current.files().picture().isEmpty()) {
      hold(files -> files.picture().isEmpty() ? files.withPicture(whole) : files);
    }
  }

  /**
   * As {@link #holdPicture} for the relief put together from its tiles ({@link
   * MapFiles#reliefTilesPicture}), so a resize can scale it and undo and save see the same.
   */
  void holdRelief(final BufferedImage whole) {
    if (current.files().relief().isEmpty()) {
      hold(files -> files.relief().isEmpty() ? files.withRelief(whole) : files);
    }
  }

  private void hold(final UnaryOperator<MapFiles> held) {
    holdEach(state -> held.apply(state.files()));
  }

  private void holdEach(final Function<State, MapFiles> held) {
    changeEach(
        s -> {
          final MapFiles files = held.apply(s);
          return files == s.files() ? s : new State(s.game(), files, s.texts(), s.drawn());
        });
  }

  /** Changes every state there is, no step: what was done and saved stays what it was. */
  private void changeEach(final UnaryOperator<State> change) {
    // a state is the same state after it, so current == saved stays
    final Map<State, State> holding = new IdentityHashMap<>();
    final UnaryOperator<State> hold = state -> holding.computeIfAbsent(state, change);
    final List<State> undone = undos.stream().map(hold).toList();
    final List<State> redone = redos.stream().map(hold).toList();
    undos.clear();
    undos.addAll(undone);
    redos.clear();
    redos.addAll(redone);
    saved = hold.apply(saved);
    current = hold.apply(current);
  }

  /**
   * Takes the map resized by the factor ({@link MapFiles#resized}, made in the background) as one
   * step, the region borders were drawn in with it; false, changing nothing, when the files it
   * was made from are no longer the map's.
   */
  boolean takeResized(final MapFiles from, final MapFiles resized, final double factor) {
    if (current.files() != from) {
      return false;
    }
    if (from.picture().isPresent() && resized.picture().isPresent()) {
      // the first of a chain of resizes: each one held the one before it, past the undo cap
      resizedFrom.put(resized.picture().get(), sourceOf(from.picture().get()));
    }
    step(
        new State(
            game(),
            // a scaled relief is no longer as made here: a part made anew would not fit
            resized.withProperty(ReliefMaker.Look.KEY, ""),
            current.texts(),
            current.drawn().map(d -> d.scaled(factor))));
    return true;
  }

  /** The picture this one shows resized or with lines drawn into it, at the start of both. */
  private BufferedImage sourceOf(final BufferedImage picture) {
    BufferedImage source = firstOf(picture);
    while (resizedFrom.containsKey(source)) {
      source = firstOf(resizedFrom.get(source));
    }
    return source;
  }

  /**
   * The line drawn into the map's picture, as one step; false without a picture held to draw into
   * ({@link #holdPicture}).
   */
  boolean drawBorder(final BorderLine border) {
    return drawBorders(List.of(border));
  }

  /**
   * The lines drawn into the map's picture as one step, each a drawn stroke, eg the outlines of
   * areas taken from Draw's reference picture; false without a picture held or a line.
   */
  boolean drawBorders(final List<BorderLine> borders) {
    final MapFiles files = current.files();
    if (files.picture().isEmpty() || borders.isEmpty()) {
      return false;
    }
    final Drawn drawn =
        new Drawn(
            borders.stream().flatMap(b -> drawnOf(b, Kind.DRAWN).strokes().stream()).toList());
    if (files.drawsInPlace()) {
      return changeInPlace(
          borders.stream().map(MapProject::reachOf).reduce(Rectangle::union).orElseThrow(),
          drawn,
          (part, at) ->
              Optional.of(
                  withLines(
                      part, borders.stream().map(b -> moved(b, at)).toList(), files.land(), at)));
    }
    final BufferedImage picture = files.picture().orElseThrow();
    final BufferedImage changed = withLines(picture, borders, files.land(), new Point());
    // lines of one side drawn wholly over the other leave the picture as it is: no step
    if (borders.stream().allMatch(b -> b.onlyOn().isPresent())
        && borders.stream().noneMatch(b -> differs(changed, picture, reachOf(b)))) {
      return false;
    }
    drawnOn.put(changed, firstOf(picture));
    step(new State(game(), files.withPicture(changed), current.texts(), withDrawn(drawn)));
    return true;
  }

  /**
   * The lines between points' cells ({@link PointCells#borders}, at scale 1) drawn into the map's
   * picture in the style, as one step and one drawn stroke, so Make territories finds the cells;
   * false without a picture held ({@link #holdPicture}) or a line that changes it.
   */
  boolean drawCellBorders(final PointCells.Borders borders, final MapPicture.LineStyle style) {
    return drawCellBorders(borders, style, current.files().nameHints());
  }

  /**
   * As {@link #drawCellBorders(PointCells.Borders, MapPicture.LineStyle)}, with these points as
   * Draw's in the same step, eg those Fill proposed, whose cells the lines part.
   */
  boolean drawCellBordersOf(
      final List<Point> points,
      final PointCells.Borders borders,
      final MapPicture.LineStyle style) {
    if (!drawCellBorders(borders, style)) {
      return false;
    }
    if (!points.equals(current.files().points())) {
      // into the step just made, no step of its own
      current =
          new State(
              current.game(),
              current.files().withPoints(points),
              current.texts(),
              current.drawn());
      listeners.forEach(Runnable::run);
    }
    return true;
  }

  /**
   * As {@link #drawCellBorders(PointCells.Borders, MapPicture.LineStyle)}, with these name points
   * in the same step, eg a base map's countries' names; one step even without a line.
   */
  boolean drawCellBorders(
      final PointCells.Borders borders,
      final MapPicture.LineStyle style,
      final List<MapFiles.NameHint> hints) {
    final MapFiles files = current.files();
    final Rectangle bounds = borders.bounds();
    if (files.picture().isEmpty()) {
      return false;
    }
    if (bounds.isEmpty()) {
      if (hints.equals(files.nameHints())) {
        return false;
      }
      editFiles(f -> f.withNameHints(hints));
      return true;
    }
    final Rectangle region = new Rectangle(bounds);
    final int reach = 3 * style.width() + 2;
    region.grow(reach, reach);
    final Drawn drawn = new Drawn(List.of(new Stroke(Kind.DRAWN, borders.area(), region)));
    if (files.drawsInPlace()) {
      bounds.grow(style.width(), style.width());
      final boolean changed =
          changeInPlace(
              bounds,
              drawn,
              (part, at) ->
                  borders.drawInto(part, at, style) ? Optional.of(part) : Optional.empty(),
              f -> f.withNameHints(hints));
      if (!changed && !hints.equals(files.nameHints())) {
        editFiles(f -> f.withNameHints(hints));
        return true;
      }
      return changed;
    }
    final BufferedImage picture = files.picture().get();
    final BufferedImage copy =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = copy.createGraphics();
    g.drawImage(picture, 0, 0, null);
    g.dispose();
    if (!borders.drawInto(copy, new Point(), style)) {
      if (hints.equals(files.nameHints())) {
        return false;
      }
      editFiles(f -> f.withNameHints(hints));
      return true;
    }
    drawnOn.put(copy, firstOf(picture));
    step(
        new State(
            game(), files.withPicture(copy).withNameHints(hints), current.texts(), withDrawn(drawn)));
    return true;
  }

  /**
   * Draw's Move borders: the borders pushed, in the picture held, and the name points, as one step and one stroke, so Make
   * territories looks there.
   */
  void moveBorders(final BorderPush push) {
    step(
        new State(
            game(),
            withLinesOf(push).withNameHints(push.hints()),
            current.texts(),
            withDrawn(new Drawn(List.of(new Stroke(Kind.MOVED, push.area(), push.box()))))));
  }

  /** The files with the push's lines in the picture held, in place in a big one; no step. */
  private MapFiles withLinesOf(final BorderPush push) {
    final MapFiles files = current.files();
    if (files.drawsInPlace()) {
      return changedInPlace(
              push.box(),
              (part, at) -> push.drawInto(part, at) ? Optional.of(part) : Optional.empty())
          .orElse(files);
    }
    final BufferedImage copy = MapPicture.copyOf(files.picture().orElseThrow());
    if (!push.drawInto(copy, new Point())) {
      return files;
    }
    drawnOn.put(copy, firstOf(files.picture().orElseThrow()));
    return files.withPicture(copy);
  }

  /**
   * Draw's redraw of all borders of a side ({@link BorderPush#redrawn}): the parts into the
   * picture held, in place in a big one, as one step and one stroke over the whole map, by which
   * Draw checks it as it checks a push; no step without a part.
   */
  void redrawDrawnBorders(final List<BorderPush.Redrawn> parts) {
    final Rectangle sheet = new Rectangle(current.files().size());
    final MapFiles drawn = withRedrawn(parts);
    if (drawn != current.files()) {
      step(
          new State(
              game(),
              drawn,
              current.texts(),
              withDrawn(new Drawn(List.of(new Stroke(Kind.MOVED, new Area(sheet), sheet))))));
    }
  }

  /**
   * Territories' redraw of all borders of a side ({@link BorderPush#redrawn}): the parts into the
   * picture held, in place in a big one, as one step. The outlines, centers and places stay, as
   * the lines stay where they are; so it is no stroke, and Make territories has nothing to do.
   */
  void redrawBorders(final List<BorderPush.Redrawn> parts) {
    stepFiles(withRedrawn(parts));
  }

  /**
   * Whether a step of these parts could be undone: on a picture drawn in place the first versions
   * of its tiles count as the undo steps' pictures, and more than those may take
   * ({@link #undoPictureBytes}) are forgotten at once.
   */
  boolean undoHolds(final List<BorderPush.Redrawn> parts) {
    return !drawsInPlace()
        || parts.stream()
                .mapToLong(part -> 4L * part.part().getWidth() * part.part().getHeight())
                .sum()
            <= undoPictureBytes;
  }

  /** The files with the parts in the picture held, in place in a big one; no step. */
  private MapFiles withRedrawn(final List<BorderPush.Redrawn> parts) {
    final MapFiles files = current.files();
    if (parts.isEmpty() || files.picture().isEmpty()) {
      return files;
    }
    if (files.drawsInPlace()) {
      final Optional<PictureTiles> held = files.pictureTiles();
      final PictureTiles tiles = held.orElseGet(() -> PictureTiles.of(files.picture().get()));
      PictureTiles changed = tiles;
      for (final BorderPush.Redrawn part : parts) {
        changed = changed.with(part.part(), part.at());
      }
      if (changed == tiles) {
        return files;
      }
      if (held.isEmpty()) {
        holdFirstTiles(tiles);
      }
      return current.files().withPictureTiles(changed);
    }
    final BufferedImage copy = MapPicture.copyOf(files.picture().get());
    for (final BorderPush.Redrawn part : parts) {
      final BufferedImage drawn = part.part();
      copy.setRGB(
          part.at().x,
          part.at().y,
          drawn.getWidth(),
          drawn.getHeight(),
          drawn.getRGB(0, 0, drawn.getWidth(), drawn.getHeight(), null, 0, drawn.getWidth()),
          0,
          drawn.getWidth());
    }
    drawnOn.put(copy, firstOf(files.picture().get()));
    return files.withPicture(copy);
  }

  /**
   * Territories' Move borders: the borders within the reach pushed along the drag ({@link
   * BorderPush}) and the territories with them, as one step. The picture's lines move, in place
   * in a big picture; the outlines of the territories pushed are made anew where something changed
   * and stay as they are elsewhere. Each keeps its name, owner, units, center and places; a place
   * in land it lost is found again. Territories that now touch along more than a corner are
   * connected, ones that did and no longer touch are not. Land and sea stay apart: the coast does
   * not move. Refused where a line drawn waits for Make territories, as it parts no territories
   * yet.
   *
   * @param path the drag's points in the map's pixels, at least two
   * @return why nothing changed, for a toast, eg a territory that would lose its center; empty
   *     when the borders moved
   */
  Optional<String> moveBorders(
      final List<Point> path, final double reach, final MapPicture.LineStyle style) {
    final MapFiles files = current.files();
    if (files.picture().isEmpty()) {
      return Optional.of("! Not moved: the map's picture is not ready yet.");
    }
    // a line that waits for Make territories parts no territories yet: a push would leave it
    // behind, or run a border over it
    final Rectangle may = BorderPush.boxOf(path, reach, style, new Rectangle(files.size()));
    if (drawnStrokes().stream().anyMatch(stroke -> stroke.region().intersects(may))) {
      return Optional.of("! Not moved: make or undo the lines drawn there first.");
    }
    final Optional<MapPicture.Surface> side = pushedSide(path.getFirst(), reach, style);
    if (side.isEmpty()) {
      return Optional.of(
          "! Not moved: start on or beside a border between two territories or two sea zones.");
    }
    final BorderPush.Ground ground = pushGround(side.get(), style);
    final BorderPush.Result result =
        BorderPush.of(
            ground,
            side.get(),
            files.picture().get(),
            List.of(),
            path,
            reach,
            style);
    if (result.push().isEmpty()) {
      return Optional.of(result.whyNot());
    }
    final BorderPush push = result.push().get();
    final Rectangle box = push.box();
    final List<String> names = List.copyOf(files.polygons().keySet());
    // the outlines follow where something changed and around it as far as the line between two
    // of them is wide, so what is made anew lies over the old outline beside it and is one with it
    final boolean[] near = MapPicture.dilated(push.changed(), box.width, pushReach(style) + 1);
    final Area nearArea = areaOf(near, box);
    final Rectangle reached = nearArea.getBounds();
    reached.grow(1, 1);
    final Set<Integer> moved = new TreeSet<>();
    for (int p = 0; p < near.length; p++) {
      if (push.changed()[p]) {
        moved.add(push.before()[p]);
        moved.add(push.after()[p]);
      }
    }
    moved.remove(0);
    // by the picture's lines too: a territory pinched until its lines meet is one outline still
    final Set<Integer> cut =
        push.cutIn(
            files.picture().get(), ground, number -> boundsOf(files, names.get(number - 1)));
    final int bit = MapPicture.minArea(files.picture().get());
    MapFiles pushed = files;
    for (final int number : moved) {
      final String name = names.get(number - 1);
      final List<Polygon> outlines = files.polygons().get(name);
      final List<Polygon> made = new ArrayList<>();
      final List<Polygon> remade = new ArrayList<>();
      for (final Polygon outline : outlines) {
        (outline.getBounds().intersects(reached) ? remade : made).add(outline);
      }
      final boolean[] own = new boolean[near.length];
      final boolean[] lost = new boolean[near.length];
      for (int p = 0; p < near.length; p++) {
        own[p] = near[p] && push.after()[p] == number;
        lost[p] = push.before()[p] == number && push.after()[p] != number;
      }
      final Area before = OutlineCut.areaOf(remade);
      final Area after = new Area(before);
      after.subtract(nearArea);
      after.add(areaOf(own, box));
      final List<Polygon> parts = new ArrayList<>(OutlineCut.parts(after));
      parts.sort(Comparator.comparingDouble(part -> -OutlineCut.size(new Area(part))));
      // what is left inside a territory that lies in this one, eg an enclave pushed as a whole,
      // is no part of its own: the outline around holds it
      parts.removeIf(part -> part != parts.getFirst() && isWithin(part, parts.getFirst()));
      // nor is a bit of a line left loose at the edge of what is made anew: smaller than a
      // territory Make territories keeps, and one more than there were
      while (parts.size() > remade.size() && OutlineCut.size(new Area(parts.getLast())) < bit) {
        parts.removeLast();
      }
      made.addAll(parts);
      final Point center = files.centers().get(name);
      final String why;
      // each part of it by itself too: one squeezed away while a bigger one stays is gone as well
      if (OutlineCut.size(after) < Math.min(leastKept(), OutlineCut.size(before) / 2)
          || remade.stream()
              .anyMatch(
                  outline ->
                      leftOf(outline, parts)
                          < Math.min(leastKept(), OutlineCut.size(new Area(outline)) / 2))) {
        why = " would get too small.";
      } else if (parts.size() > remade.size() || cut.contains(number)) {
        why = " would be cut in two.";
      } else if (center != null
          && outlines.stream().anyMatch(o -> o.contains(center))
          && made.stream().noneMatch(o -> o.contains(center))) {
        why = " would lose its center.";
      } else {
        why = "";
      }
      if (!why.isEmpty()) {
        return Optional.of("! Not moved: " + name + why + " Push less far.");
      }
      pushed = pushed.withOutlines(name, made);
      // a center that lay outside its territory is where the map maker put it: no push moves it
      if (center != null && outlines.stream().noneMatch(o -> o.contains(center))) {
        pushed = pushed.withCenter(name, center);
      }
      pushed =
          pushed.withPlaces(
              pushed
                  .places()
                  .withPlacesOf(files.places(), name)
                  .withoutPlacesIn(name, areaOf(lost, box)));
    }
    // by the pixels, as outlines made anew lie side by side without a gap, also at a corner: two
    // that came to lie side by side by more than a corner are connected, two that did and no
    // longer meet at all are not, so a connection the map has across a corner stays; only those
    // of a corner in the box before or after can be such
    final Map<List<Integer>, Integer> met = metIn(push.before(), box.width);
    final Map<List<Integer>, Integer> meet = metIn(push.after(), box.width);
    final Set<List<Integer>> pairs = new LinkedHashSet<>(met.keySet());
    pairs.addAll(meet.keySet());
    Game changed = game();
    for (final List<Integer> pair : pairs) {
      final int was = met.getOrDefault(pair, 0);
      final int now = meet.getOrDefault(pair, 0);
      if (was != now && Math.min(was, now) <= CORNER) {
        final String one = names.get(pair.get(0) - 1);
        final String other = names.get(pair.get(1) - 1);
        final Rectangle both = boundsOf(files, one).intersection(boundsOf(files, other));
        both.grow(pushReach(style) + 1, pushReach(style) + 1);
        // shortcut: two whose bounds overlap wider than this keep their connection as it is, as
        // their ground would take too long and too much memory; count it in strips once big maps
        // need connections made or taken there
        if ((long) both.width * both.height > BorderPush.WIDE) {
          continue;
        }
        final int beyond = besideBeyond(ground, box, pair, both);
        final int before = beyond + was;
        final int after = beyond + now;
        final boolean connected = MapXml.neighbors(changed, one).contains(other);
        if (!connected && before <= CORNER && after > CORNER) {
          changed = MapXml.withConnection(changed, one, other);
        } else if (connected && before > CORNER && after == 0) {
          changed = MapXml.withoutConnection(changed, one, other);
        }
      }
    }
    final MapFiles outlined = pushed;
    final MapFiles drawn = withLinesOf(push);
    step(
        state(
            changed,
            drawn == files
                ? outlined
                : drawn
                    .pictureTiles()
                    .map(outlined::withPictureTiles)
                    .orElseGet(() -> outlined.withPicture(drawn.picture().orElseThrow()))));
    return Optional.empty();
  }

  /**
   * The side a drag from the point pushes on a map with territories: the one of the border
   * nearest to it within the reach, between two lands or two sea zones; empty without one.
   */
  Optional<MapPicture.Surface> pushedSide(
      final Point at, final double reach, final MapPicture.LineStyle style) {
    final int around = (int) Math.ceil(reach);
    final Rectangle box =
        new Rectangle(at.x - around, at.y - around, 2 * around + 1, 2 * around + 1)
            .intersection(new Rectangle(current.files().size()));
    Optional<MapPicture.Surface> nearest = Optional.empty();
    double least = reach * reach;
    for (final MapPicture.Surface surface : MapPicture.Surface.values()) {
      final int[] numbers = pushGround(surface, style).in(box).numbers();
      for (int p = 0; p < numbers.length; p++) {
        final int x = p % box.width;
        final int right = x < box.width - 1 ? numbers[p + 1] : 0;
        final int below = p + box.width < numbers.length ? numbers[p + box.width] : 0;
        final double away = at.distanceSq(box.x + x, box.y + p / box.width);
        if (numbers[p] != 0
            && away < least
            && (right != 0 && right != numbers[p] || below != 0 && below != numbers[p])) {
          least = away;
          nearest = Optional.of(surface);
        }
      }
    }
    return nearest;
  }

  /**
   * What Territories' Move borders pushes: the map's territories that are land, or its sea zones,
   * each by its number and with the lines between two of them ({@link MapFiles#numbersIn}), so
   * the outlines are what is pushed and nothing is searched. The other side's territories and
   * ground of no territory are not of the side, so a coast stays also with no sea zone behind it;
   * nor are the pixels of the coast's line that an outline holds, as outlines lie about a pixel
   * from where the picture has the coast.
   */
  BorderPush.Ground pushGround(
      final MapPicture.Surface surface, final MapPicture.LineStyle style) {
    return ground(surface, pushReach(style), Math.max(1, style.width()));
  }

  /**
   * As {@link #pushGround}, for all borders drawn anew ({@link BorderPush#redrawn}): whatever the
   * width of the lines there are, so the same before and after, and drawn again nothing changes.
   * Only the coast's outermost pixels are not of the side; the rest of its line is told there, as
   * in Draw.
   */
  BorderPush.Ground redrawGround(final MapPicture.Surface surface) {
    // the border tools draw lines up to 12 wide
    return ground(surface, 12 + 2, 1);
  }

  // reach: as far as a line's pixels lie from the outlines beside it; coast: a line's pixel as
  // near to ground that is not the side's is the coast's
  private BorderPush.Ground ground(
      final MapPicture.Surface surface, final int reach, final int coast) {
    final MapFiles files = current.files();
    final Set<String> ofSide = new HashSet<>(MapXml.territories(game()));
    final Set<String> seaZones = MapXml.seaZones(game());
    ofSide.removeIf(name -> seaZones.contains(name) != (surface == MapPicture.Surface.SEA));
    return new BorderPush.Ground() {
      @Override
      public BorderPush.Part in(final Rectangle box) {
        return in(
            box,
            Optional.empty(),
            files
                .picture()
                .map(p -> MapPicture.linesOf(p.getSubimage(box.x, box.y, box.width, box.height)))
                .orElseGet(() -> new boolean[box.width * box.height]));
      }

      @Override
      public BorderPush.Part in(final Rectangle box, final BufferedImage pictured) {
        return in(box, Optional.of(pictured), MapPicture.linesOf(pictured));
      }

      private BorderPush.Part in(
          final Rectangle box, final Optional<BufferedImage> pictured, final boolean[] line) {
        final int[] numbers = files.numbersIn(box, reach, ofSide::contains, pictured);
        final boolean[] side = new boolean[numbers.length];
        final boolean[] open = new boolean[numbers.length];
        for (int p = 0; p < numbers.length; p++) {
          open[p] = numbers[p] == 0 && !line[p];
        }
        final boolean[] atCoast = MapPicture.dilated(open, box.width, coast);
        for (int p = 0; p < numbers.length; p++) {
          if (line[p] && atCoast[p]) {
            numbers[p] = 0;
          }
          side[p] = numbers[p] != 0;
        }
        return new BorderPush.Part(side, numbers, numbers);
      }
    };
  }

  // by how many pixels the two lie side by side in the part of the map beyond the box, where
  // nothing changed
  private int besideBeyond(
      final BorderPush.Ground ground,
      final Rectangle box,
      final List<Integer> pair,
      final Rectangle part) {
    final Rectangle both = part.intersection(new Rectangle(current.files().size()));
    if (both.isEmpty() || box.contains(both)) {
      return 0;
    }
    final int[] numbers = ground.in(both).numbers();
    final Rectangle changed = box.intersection(both);
    for (int y = changed.y - both.y; y < changed.y - both.y + changed.height; y++) {
      final int from = y * both.width + changed.x - both.x;
      Arrays.fill(numbers, from, from + changed.width, 0);
    }
    return metIn(numbers, both.width).getOrDefault(pair, 0);
  }

  // how big the biggest of the parts is that lies on the outline: what a push leaves of it
  private static double leftOf(final Polygon outline, final List<Polygon> parts) {
    return parts.stream()
        .filter(
            part -> {
              final Area common = new Area(part);
              common.intersect(new Area(outline));
              return !common.isEmpty();
            })
        .mapToDouble(part -> OutlineCut.size(new Area(part)))
        .max()
        .orElse(0);
  }

  private static Rectangle boundsOf(final MapFiles files, final String name) {
    return files.polygons().getOrDefault(name, List.of()).stream()
        .map(Polygon::getBounds)
        .reduce(Rectangle::union)
        .orElse(new Rectangle());
  }

  // as far as a line's pixels lie from the outlines beside it
  private static int pushReach(final MapPicture.LineStyle style) {
    return Math.max(3, style.width() + 2);
  }

  private static boolean isWithin(final Polygon part, final Polygon around) {
    final Area beyond = new Area(part);
    beyond.subtract(new Area(around));
    return beyond.isEmpty();
  }

  /** How many pixels of each two numbers lie side by side in the box, by the lower number first. */
  private static Map<List<Integer>, Integer> metIn(final int[] numbers, final int width) {
    final Map<List<Integer>, Integer> met = new HashMap<>();
    for (int p = 0; p < numbers.length; p++) {
      for (final int q : List.of(p % width < width - 1 ? p + 1 : -1, p + width)) {
        if (q >= 0
            && q < numbers.length
            && numbers[p] != 0
            && numbers[q] != 0
            && numbers[p] != numbers[q]) {
          met.merge(
              List.of(Math.min(numbers[p], numbers[q]), Math.max(numbers[p], numbers[q])),
              1,
              Integer::sum);
        }
      }
    }
    return met;
  }

  /** The pixels set, of a box of the map row by row, as an area: runs that do not overlap. */
  private static Area areaOf(final boolean[] set, final Rectangle box) {
    final Path2D runs = new Path2D.Float();
    for (int y = 0; y < box.height; y++) {
      int start = -1;
      for (int x = 0; x <= box.width; x++) {
        final boolean in = x < box.width && set[y * box.width + x];
        if (in && start < 0) {
          start = x;
        } else if (!in && start >= 0) {
          runs.append(new Rectangle(box.x + start, box.y + y, x - start, 1), false);
          start = -1;
        }
      }
    }
    return new Area(runs);
  }

  /**
   * Draw's Enlarge: the part of the picture held as enlarged, and the land, terrain, name points,
   * points and labels moved with it ({@link Enlarge}), as one step and one stroke, so Make
   * territories looks there.
   */
  void enlarge(final Enlarge.Result made) {
    final MapFiles files = current.files();
    final MapFiles drawn;
    if (files.drawsInPlace()) {
      drawn =
          changedInPlace(
                  made.box(),
                  (part, at) -> {
                    made.drawInto(part, at);
                    return Optional.of(part);
                  })
              .orElse(files);
    } else {
      final BufferedImage copy = MapPicture.copyOf(files.picture().orElseThrow());
      made.drawInto(copy, new Point());
      drawnOn.put(copy, firstOf(files.picture().orElseThrow()));
      drawn = files.withPicture(copy);
    }
    step(
        new State(
            game(),
            made.in(drawn),
            current.texts(),
            withDrawn(
                new Drawn(List.of(new Stroke(Kind.MOVED, new Area(made.box()), made.box()))))));
  }

  /**
   * Takes the border lines under the stroke out of the map's picture ({@link
   * MapPicture#withoutLines}), as one step, the stroke's region counting as drawn; false without a
   * picture held ({@link #holdPicture}) or a line under the stroke.
   */
  boolean eraseBorders(final List<Point> stroke, final int width) {
    return eraseBorders(stroke, width, Optional.empty());
  }

  /**
   * As {@link #eraseBorders(List, int)}, in Draw only the lines of the step's side: those between
   * two seas, or between two lands ({@link MapPicture#linesOf} over Draw's land). The coast and
   * the other side's lines under the stroke stay, so sea never joins land by the eraser.
   */
  boolean eraseBorders(
      final List<Point> stroke, final int width, final Optional<MapPicture.Surface> onlyOn) {
    final Optional<BufferedImage> land = current.files().land();
    // which line pixels of the picture, or of a part of it at a place, may go
    final java.util.function.BiFunction<BufferedImage, Point, MapPicture.Erasable> erasable =
        (pictured, at) ->
            onlyOn
                .flatMap(side -> land.map(bits -> MapPicture.linesOf(pictured, at, bits, side)))
                .orElse((x, y) -> true);
    if (current.files().drawsInPlace()) {
      final BorderLine band = new BorderLine(stroke, width, Color.BLACK);
      return changeInPlace(
          reachOf(band),
          drawnOf(band, Kind.ERASED),
          (part, at) ->
              MapPicture.withoutLines(
                  part, moved(band, at).line(), width, erasable.apply(part, at)));
    }
    final Optional<BufferedImage> picture = current.files().picture();
    final Optional<BufferedImage> erased =
        picture.flatMap(
            p -> MapPicture.withoutLines(p, stroke, width, erasable.apply(p, new Point())));
    if (erased.isEmpty()) {
      return false;
    }
    drawnOn.put(erased.get(), firstOf(picture.orElseThrow()));
    step(
        new State(
            game(),
            current.files().withPicture(erased.get()),
            current.texts(),
            withDrawn(drawnOf(new BorderLine(stroke, width, Color.BLACK), Kind.ERASED))));
    return true;
  }

  /**
   * Takes the whole border between two territories out of the map's picture, every line pixel
   * between their outlines ({@link MapFiles#sharedBorderAt}), as one step, its box counting as
   * drawn; false without a picture held or a line there.
   */
  boolean eraseBorder(final MapFiles.SharedBorder border) {
    if (current.files().drawsInPlace()) {
      final Rectangle box = border.box();
      return changeInPlace(
          box,
          drawnOf(border),
          (part, at) ->
              MapPicture.withoutLines(
                  part,
                  new Rectangle(box.x - at.x, box.y - at.y, box.width, box.height),
                  border.between()));
    }
    final Optional<BufferedImage> picture = current.files().picture();
    final Optional<BufferedImage> erased =
        picture.flatMap(p -> MapPicture.withoutLines(p, border.box(), border.between()));
    if (erased.isEmpty()) {
      return false;
    }
    drawnOn.put(erased.get(), firstOf(picture.orElseThrow()));
    step(
        new State(
            game(),
            current.files().withPicture(erased.get()),
            current.texts(),
            withDrawn(drawnOf(border))));
    return true;
  }

  /** The border erased as drawn: its box's region, its pixels as the stroke. */
  private static Drawn drawnOf(final MapFiles.SharedBorder border) {
    final Rectangle box = border.box();
    final Path2D pixels = new Path2D.Float();
    for (int y = 0; y < box.height; y++) {
      int start = -1;
      for (int x = 0; x <= box.width; x++) {
        final boolean in = x < box.width && border.between()[y * box.width + x];
        if (in && start < 0) {
          start = x;
        } else if (!in && start >= 0) {
          pixels.append(new Rectangle(box.x + start, box.y + y, x - start, 1), false);
          start = -1;
        }
      }
    }
    return new Drawn(
        List.of(
            new Stroke(
                Kind.ERASED,
                new Area(pixels),
                regionOf(
                    new BorderLine(
                        List.of(
                            box.getLocation(), new Point(box.x + box.width, box.y + box.height)),
                        1,
                        Color.BLACK)))));
  }

  /**
   * Land or sea painted with a round brush along the stroke, as one step: the Draw tool's land
   * ({@link MapFiles#land}, at first found in the picture) and the picture where it changed, with
   * a coast line where land meets sea ({@link MapPicture#paintSurface}); the stroke's region
   * counts as drawn, so Make territories finds new coasts there. False without a picture held
   * ({@link #holdPicture}) or a change.
   *
   * @param size the brush's width in the picture's pixels
   * @param coast the coast line's width and color, eg as the picture's lines
   */
  boolean paintSurface(
      final List<Point> stroke,
      final int size,
      final MapPicture.Surface surface,
      final MapPicture.LineStyle coast) {
    final MapFiles files = current.files();
    if (files.picture().isEmpty() || stroke.isEmpty()) {
      return false;
    }
    final BufferedImage before = landNow();
    final BorderLine band = new BorderLine(stroke, size, coast.color());
    final Path2D path = new Path2D.Float();
    path.moveTo(stroke.getFirst().x, stroke.getFirst().y);
    stroke.forEach(p -> path.lineTo(p.x, p.y));
    final Shape brush =
        new BasicStroke(size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            .createStrokedShape(path);
    return paintLand(
        before,
        MapPicture.withPainted(before, brush, surface),
        brush.getBounds(),
        reachOf(band),
        drawnOf(band, Kind.PAINTED),
        coast);
  }

  /**
   * The area filled with land or sea, as one step, as {@link #paintSurface} paints a stroke: eg a
   * rectangle, an ellipse, a polygon or a shape of the Draw tool. False without a picture held
   * ({@link #holdPicture}) or a change.
   *
   * @param coast the coast line's width and color, eg as the picture's lines
   */
  boolean paintArea(
      final Shape area, final MapPicture.Surface surface, final MapPicture.LineStyle coast) {
    if (current.files().picture().isEmpty()) {
      return false;
    }
    final BufferedImage before = landNow();
    final Rectangle within = area.getBounds();
    final Rectangle around = new Rectangle(within);
    around.grow(1, 1);
    // the area with its edge a little wider, where the new coast is drawn
    final Area covered = new Area(area);
    covered.add(
        new Area(
            new BasicStroke(
                    coast.width() + STROKE_MARGIN, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                .createStrokedShape(area)));
    final Rectangle region = new Rectangle(within);
    final int reach = 3 * coast.width() + 2;
    region.grow(reach, reach);
    return paintLand(
        before,
        MapPicture.withPainted(before, area, surface),
        within,
        around,
        new Drawn(List.of(new Stroke(Kind.PAINTED, covered, region))),
        coast);
  }

  /**
   * A picture laid over the map's picture at its point, its see-through pixels leaving the map's
   * as they are, as one step: eg territories copied from another map. Under its pixels the Draw
   * tool's land is found anew as from the picture ({@link MapPicture#landOf}), so it shows what
   * the picture does, eg an island in a sea zone or a lake in land. Its box counts as painted, so
   * Make territories looks there. In place for a big picture, then false when no pixel changed;
   * false without a picture held ({@link #holdPicture}) or off it.
   */
  boolean pastePicture(final MapFiles.TerritoryPicture pasted) {
    final MapFiles files = current.files();
    if (files.picture().isEmpty()) {
      return false;
    }
    final BufferedImage picture = files.picture().get();
    final BufferedImage part = pasted.picture();
    final Point at = pasted.at();
    final Rectangle box = new Rectangle(at.x, at.y, part.getWidth(), part.getHeight());
    final Rectangle inside =
        box.intersection(new Rectangle(picture.getWidth(), picture.getHeight()));
    if (inside.isEmpty()) {
      return false;
    }
    final Rectangle region = new Rectangle(box);
    region.grow(STROKE_MARGIN, STROKE_MARGIN);
    final Drawn drawn = new Drawn(List.of(new Stroke(Kind.PAINTED, new Area(box), region)));
    final BiFunction<BufferedImage, Point, Optional<BufferedImage>> laid =
        (into, from) -> {
          final Graphics2D g = into.createGraphics();
          g.drawImage(part, at.x - from.x, at.y - from.y, null);
          g.dispose();
          return Optional.of(into);
        };
    final BufferedImage composed =
        new BufferedImage(inside.width, inside.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D c = composed.createGraphics();
    c.drawImage(picture, -inside.x, -inside.y, null);
    c.dispose();
    laid.apply(composed, inside.getLocation());
    final BufferedImage found = MapPicture.landOf(composed);
    final BufferedImage before = landNow();
    final BufferedImage after =
        new BufferedImage(before.getColorModel(), before.copyData(null), false, null);
    final int[] alpha =
        part.getRGB(
            inside.x - at.x, inside.y - at.y, inside.width, inside.height, null, 0, inside.width);
    for (int y = 0; y < inside.height; y++) {
      for (int x = 0; x < inside.width; x++) {
        if (alpha[y * inside.width + x] >>> 24 != 0) {
          after
              .getRaster()
              .setSample(inside.x + x, inside.y + y, 0, found.getRaster().getSample(x, y, 0));
        }
      }
    }
    if (files.drawsInPlace()) {
      return changeInPlace(box, drawn, laid, held -> held.withLand(Optional.of(after)));
    }
    final BufferedImage copy =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = copy.createGraphics();
    g.drawImage(picture, 0, 0, null);
    g.dispose();
    laid.apply(copy, new Point());
    drawnOn.put(copy, firstOf(picture));
    step(
        new State(
            game(),
            files.withPicture(copy).withLand(Optional.of(after)),
            current.texts(),
            withDrawn(drawn)));
    return true;
  }

  /**
   * The area at the seed, up to its lines and coast, made land or sea as one step, as {@link
   * #paintSurface} paints a stroke: the Draw tool's bucket ({@link MapPicture#filledLand}). False
   * without a picture held, for a seed on a line or on the surface already, and when a picture
   * changed in place finds no room ({@link MapFiles#whyNoRoomForFill}), which goes to noRoom: asked
   * before the land is copied, then again for the part the fill changes.
   *
   * @param freeBytes the bytes Java may still take, {@link MapFiles#freeMemory}
   */
  boolean fillSurface(
      final Point seed,
      final MapPicture.Surface surface,
      final MapPicture.LineStyle coast,
      final long freeBytes,
      final Consumer<String> noRoom) {
    final Optional<BufferedImage> picture = current.files().picture();
    if (picture.isEmpty()) {
      return false;
    }
    final Optional<String> noCopy = current.files().whyNoRoomForFill(new Rectangle(), freeBytes);
    if (noCopy.isPresent()) {
      noRoom.accept(noCopy.get());
      return false;
    }
    final BufferedImage before = landNow();
    final Optional<MapPicture.FilledLand> filled =
        MapPicture.filledLand(before, picture.get(), seed, surface);
    if (filled.isEmpty()) {
      return false;
    }
    final Rectangle within = filled.get().bounds();
    // the old coast around the area is recolored too, eg a lake's
    final Rectangle around = new Rectangle(within);
    around.grow(MapPicture.OLD_COAST + 1, MapPicture.OLD_COAST + 1);
    final Optional<String> tooBig = current.files().whyNoRoomForFill(around, freeBytes);
    if (tooBig.isPresent()) {
      noRoom.accept(tooBig.get());
      return false;
    }
    final Rectangle region = new Rectangle(within);
    final int reach = 3 * coast.width() + 2;
    region.grow(reach, reach);
    // the rows filled with their edge a little wider, where the new coast is drawn
    final int edge = coast.width() + STROKE_MARGIN;
    final Path2D rows = new Path2D.Float();
    for (final Rectangle run : filled.get().runs()) {
      rows.append(
          new Rectangle(run.x - edge, run.y - edge, run.width + 2 * edge, 1 + 2 * edge), false);
    }
    return paintLand(
        before,
        filled.get().after(),
        within,
        around,
        new Drawn(List.of(new Stroke(Kind.PAINTED, new Area(rows), region))),
        coast);
  }

  /** The Draw tool's land of the picture held: as kept, else found in it. */
  private BufferedImage landNow() {
    final MapFiles files = current.files();
    final BufferedImage picture = files.picture().orElseThrow();
    return files
        .land()
        .filter(l -> l.getWidth() == picture.getWidth() && l.getHeight() == picture.getHeight())
        .orElseGet(() -> MapPicture.landOf(picture));
  }

  /**
   * The picture colored where the land changed from before to after within the box, with coast
   * lines, and the land after kept, as one step; in place for a big picture, then around is what
   * changes at most.
   */
  private boolean paintLand(
      final BufferedImage before,
      final BufferedImage after,
      final Rectangle within,
      final Rectangle around,
      final Drawn drawn,
      final MapPicture.LineStyle coast) {
    final MapFiles files = current.files();
    final BufferedImage picture = files.picture().orElseThrow();
    if (files.drawsInPlace()) {
      // as the picture itself: the land in every state that holds it, written by the next save
      return changeInPlace(
          around,
          drawn,
          (part, at) ->
              MapPicture.paintSurface(part, at, before, after, within, coast)
                  ? Optional.of(part)
                  : Optional.empty(),
          held -> held.withLand(Optional.of(after)));
    }
    final BufferedImage painted =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = painted.createGraphics();
    g.drawImage(picture, 0, 0, null);
    g.dispose();
    if (!MapPicture.paintSurface(painted, new Point(), before, after, within, coast)) {
      return false;
    }
    drawnOn.put(painted, firstOf(picture));
    step(
        new State(
            game(),
            files.withPicture(painted).withLand(Optional.of(after)),
            current.texts(),
            withDrawn(drawn)));
    return true;
  }

  /**
   * Holds the Draw tool's land found in the picture ({@link MapPicture#landOf}, in the background)
   * in every state that holds that picture as it is now, its tiles too, and no land yet; no step,
   * as it is the picture's.
   */
  void holdLand(final BufferedImage picture, final BufferedImage land) {
    final Optional<PictureTiles> now = current.files().pictureTiles();
    hold(
        files ->
            files.land().isEmpty()
                    && files.picture().filter(p -> p == picture).isPresent()
                    && files.pictureTiles().equals(now)
                ? files.withLand(Optional.of(land))
                : files);
  }

  /**
   * Terrain painted with a round brush along the stroke, as one step: the texture, or none, into
   * the Draw tool's terrain ({@link MapFiles#terrain}), the texture's number kept in map.properties
   * ({@link MapFiles#TERRAIN_NAME}). Its relief is not made here: {@link #takeRemadeRelief}.
   *
   * @param size the brush's width in the picture's pixels
   * @return where the terrain changed; empty for no change, or for a texture beyond the 255 that
   *     one terrain holds
   */
  Optional<Rectangle> paintTerrain(
      final List<Point> stroke, final int size, final Optional<String> texture) {
    final MapFiles files = current.files();
    final Dimension map = files.size();
    final int number = texture.map(t -> terrainNumber(files.terrainNames(), t)).orElse(0);
    final boolean noRoom = texture.isPresent() && number == 0;
    if (stroke.isEmpty() || map.width <= 0 || map.height <= 0 || noRoom) {
      return Optional.empty();
    }
    if (whyNoTerrain().isPresent()) {
      return Optional.empty();
    }
    final BufferedImage before =
        files.terrain().orElseGet(() -> MapFiles.newTerrain(map.width, map.height));
    final BufferedImage after =
        new BufferedImage(before.getColorModel(), before.copyData(null), false, null);
    final Path2D path = new Path2D.Float();
    path.moveTo(stroke.getFirst().x, stroke.getFirst().y);
    stroke.forEach(p -> path.lineTo(p.x, p.y));
    final Shape brush =
        new BasicStroke(size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            .createStrokedShape(path);
    final Graphics2D g = after.createGraphics();
    // the palette's entry of the number, so the pixels hold the number
    g.setColor(new Color(number, number, number));
    g.fill(brush);
    g.dispose();
    final Rectangle box = brush.getBounds().intersection(new Rectangle(map));
    texture
        .filter(Textures.PREMADE::contains)
        .ifPresent(t -> keepToKind(before, after, box, Textures.SEA.contains(t)));
    if (Arrays.equals(
        ((DataBufferByte) before.getRaster().getDataBuffer()).getData(),
        ((DataBufferByte) after.getRaster().getDataBuffer()).getData())) {
      return Optional.empty();
    }
    final MapFiles named =
        texture.isPresent()
            ? files.withProperty(MapFiles.TERRAIN_NAME + number, texture.get())
            : files;
    step(state(game(), named.withTerrain(Optional.of(after))));
    return Optional.of(box);
  }

  /**
   * Takes the stroke back where it lies on the other kind, so a sea texture paints no land and a
   * land texture no sea. A map's own texture, whose kind is unknown, stays where painted.
   */
  private void keepToKind(
      final BufferedImage before, final BufferedImage after, final Rectangle box, final boolean sea) {
    if (box.isEmpty()) {
      return;
    }
    landIn(box)
        .ifPresent(
            land -> {
              for (int y = 0; y < box.height; y++) {
                for (int x = 0; x < box.width; x++) {
                  if ((land.getRaster().getSample(x, y, 0) != 0) == sea) {
                    after
                        .getRaster()
                        .setSample(
                            box.x + x,
                            box.y + y,
                            0,
                            before.getRaster().getSample(box.x + x, box.y + y, 0));
                  }
                }
              }
            });
  }

  /**
   * The land in the box, a bit per pixel: Draw's land, else the land territories' outlines; empty
   * with neither, eg a blank sheet, where the stroke is kept whole.
   */
  private Optional<BufferedImage> landIn(final Rectangle box) {
    final MapFiles files = current.files();
    if (files.land().isEmpty() && files.polygons().isEmpty()) {
      return Optional.empty();
    }
    final BufferedImage land =
        new BufferedImage(box.width, box.height, BufferedImage.TYPE_BYTE_BINARY);
    final Graphics2D g = land.createGraphics();
    g.translate(-box.x, -box.y);
    if (files.land().isPresent()) {
      g.drawImage(files.land().get(), 0, 0, null);
    } else {
      g.setColor(Color.WHITE);
      final Set<String> water = MapXml.waterTerritories(game());
      files.polygons().entrySet().stream()
          .filter(e -> !water.contains(e.getKey()))
          .flatMap(e -> e.getValue().stream())
          .filter(p -> p.getBounds().intersects(box))
          .forEach(g::fill);
    }
    g.dispose();
    return Optional.of(land);
  }

  /**
   * Why no terrain can be painted, as a stroke would replace terrain painted before: a
   * draw/terrain.png the map opened with did not read or is not of the map's size, or the terrain
   * held is not; empty when it can.
   */
  Optional<String> whyNoTerrain() {
    final MapFiles files = current.files();
    final Dimension map = files.size();
    if (files
        .terrain()
        .filter(t -> t.getWidth() != map.width || t.getHeight() != map.height)
        .isPresent()) {
      return Optional.of("The painted terrain is not of the map's size: undo to paint terrain.");
    }
    final boolean unread =
        files.terrain().isEmpty()
            && saved.files().terrain().isEmpty()
            && getFolder()
                .map(f -> f.resolve(MapFiles.TERRAIN_FILE))
                .filter(Files::isRegularFile)
                .isPresent();
    return unread
        ? Optional.of(
            MapFiles.TERRAIN_FILE
                + " does not read or is not of the map's size. Repair or remove it in the map's"
                + " folder to paint terrain.")
        : Optional.empty();
  }

  /**
   * The Draw tool's labels and pictures as one step, eg one added, moved, changed or removed.
   *
   * @return where they changed, for the relief: the items gone and new; empty for no change, or
   *     while they cannot be changed ({@link #whyNoLabels})
   */
  Optional<Rectangle> setLabels(final List<Labels.Item> after) {
    final MapFiles files = current.files();
    final List<Labels.Item> before = files.labels().orElse(List.of());
    if (whyNoLabels().isPresent() || before.equals(after)) {
      return Optional.empty();
    }
    step(state(game(), files.withLabels(after)));
    return Labels.changed(before, after, getFolder());
  }

  /**
   * Why no label can be added or changed, as that would replace the labels file the map opened
   * with, which did not read; empty when they can.
   */
  Optional<String> whyNoLabels() {
    final boolean unread =
        current.files().labels().isEmpty()
            && saved.files().labels().isEmpty()
            && getFolder()
                .map(f -> f.resolve(Labels.FILE))
                .filter(Files::isRegularFile)
                .isPresent();
    return unread
        ? Optional.of(
            Labels.FILE
                + " does not read. Repair or remove it in the map's folder to add labels.")
        : Optional.empty();
  }

  /** The texture's number in the terrain: its own, else the first free; 0 when none is free. */
  private static int terrainNumber(final Map<Integer, String> names, final String texture) {
    return names.entrySet().stream()
        .filter(e -> e.getValue().equals(texture))
        .map(Map.Entry::getKey)
        .findFirst()
        .orElseGet(
            () -> IntStream.range(1, 256).filter(n -> !names.containsKey(n)).findFirst().orElse(0));
  }

  /**
   * A border line to draw into the map's picture: where, how wide in pixels, in which color; and,
   * in Draw, the side it is drawn on alone, land or sea: over the other side, and for a sea line
   * over the coast, the picture stays as it is, so the line ends at the coast.
   */
  record BorderLine(List<Point> line, int width, Color color, Optional<MapPicture.Surface> onlyOn) {
    BorderLine(final List<Point> line, final int width, final Color color) {
      this(line, width, color, Optional.empty());
    }
  }

  /**
   * Where Done's Make territories looks: on a map without territories the whole sheet, as an area
   * painted or drawn in an earlier session, eg an island painted as one territory, has no line
   * drawn since; else where borders were drawn since ({@link #drawnRegion}).
   */
  Optional<Rectangle> doneRegion() {
    return getFiles().hasOutlines()
        ? drawnRegion()
        : Optional.of(new Rectangle(getFiles().size()));
  }

  /**
   * Where borders were drawn into the picture since territories were last made, for Make
   * territories to look only there; empty when none were.
   */
  Optional<Rectangle> drawnRegion() {
    return current.drawn().map(Drawn::region);
  }

  /**
   * Each line drawn or erased in the picture since territories were last made, so Make
   * territories knows which changes the map maker drew.
   */
  List<Stroke> drawnStrokes() {
    return current.drawn().map(Drawn::strokes).orElse(List.of());
  }

  /**
   * What each line drawn into the picture since territories were last made covers, a little wider
   * than drawn, so Make territories keeps a small area they close; none of a stroke that erased,
   * painted or moved, and none while the map has no territories, where Draw shows the areas Done
   * will make by the least area alone ({@link DrawAreas}).
   */
  List<Area> drawnLines() {
    return getFiles().hasOutlines()
        ? drawnStrokes().stream()
            .filter(stroke -> stroke.kind() == Kind.DRAWN)
            .map(Stroke::area)
            .toList()
        : List.of();
  }

  /** What is drawn with this. */
  private Optional<Drawn> withDrawn(final Drawn more) {
    return Optional.of(current.drawn().map(d -> d.with(more)).orElse(more));
  }

  /** The line as drawn or erased: its region and, a little wider than it, the area it covers. */
  private static Drawn drawnOf(final BorderLine border, final Kind kind) {
    final Path2D path = new Path2D.Float();
    path.moveTo(border.line().getFirst().x, border.line().getFirst().y);
    border.line().forEach(p -> path.lineTo(p.x, p.y));
    return new Drawn(
        List.of(
            new Stroke(
                kind,
                new Area(
                    new BasicStroke(
                            border.width() + STROKE_MARGIN,
                            BasicStroke.CAP_ROUND,
                            BasicStroke.JOIN_ROUND)
                        .createStrokedShape(path)),
                regionOf(border))));
  }

  private static Rectangle regionOf(final BorderLine border) {
    final Rectangle region = boundsOf(border);
    final int reach = 3 * border.width() + 2;
    region.grow(reach, reach);
    return region;
  }

  private static Rectangle boundsOf(final BorderLine border) {
    final Rectangle bounds = new Rectangle(border.line().getFirst());
    border.line().forEach(bounds::add);
    return bounds;
  }

  /** What a line or an eraser of its width covers at most. */
  private static Rectangle reachOf(final BorderLine border) {
    final Rectangle reach = boundsOf(border);
    reach.grow(border.width() / 2 + 1, border.width() / 2 + 1);
    return reach;
  }

  /** The line as it lies in a part of the picture that starts at this point. */
  private static BorderLine moved(final BorderLine border, final Point at) {
    return new BorderLine(
        border.line().stream().map(p -> new Point(p.x - at.x, p.y - at.y)).toList(),
        border.width(),
        border.color(),
        border.onlyOn());
  }

  /**
   * Whether lines are drawn into the map's picture itself, undo keeping only the tiles they change
   * ({@link PictureTiles}): it is held and so big ({@link MapFiles#drawsInPlace}) that a copy per
   * line takes too much memory.
   */
  boolean drawsInPlace() {
    return current.files().drawsInPlace();
  }

  /**
   * How often the picture held was changed in place, also by an undo: who keeps a copy of it makes
   * it anew then.
   */
  int pictureEdits() {
    return pictureEdits;
  }

  /**
   * Changes the map's big picture where a line is drawn or erased, as one step that holds only
   * the tiles it changed: the part around it is cut out of the tiles, changed as a small picture
   * is, and put back ({@link #changedInPlace}). The picture held shows the step, the tiles
   * changed written by the next save.
   *
   * @param around what changes at most, in the picture's pixels
   * @param change the part changed, given the part and where it starts; empty for no change
   * @return false, changing nothing, when change makes none
   */
  private boolean changeInPlace(
      final Rectangle around,
      final Drawn drawn,
      final BiFunction<BufferedImage, Point, Optional<BufferedImage>> change) {
    return changeInPlace(around, drawn, change, files -> files);
  }

  /**
   * As {@link #changeInPlace(Rectangle, Drawn, BiFunction)}, the step's files changed too, eg the
   * Draw tool's land.
   */
  private boolean changeInPlace(
      final Rectangle around,
      final Drawn drawn,
      final BiFunction<BufferedImage, Point, Optional<BufferedImage>> change,
      final UnaryOperator<MapFiles> alsoFiles) {
    final Optional<MapFiles> changed = changedInPlace(around, change);
    changed.ifPresent(
        files ->
            step(new State(game(), alsoFiles.apply(files), current.texts(), withDrawn(drawn))));
    return changed.isPresent();
  }

  /** The files with the part around changed in the tiles of the big picture held; empty for none. */
  private Optional<MapFiles> changedInPlace(
      final Rectangle around,
      final BiFunction<BufferedImage, Point, Optional<BufferedImage>> change) {
    final Optional<PictureTiles> held = current.files().pictureTiles();
    final PictureTiles tiles =
        held.orElseGet(() -> PictureTiles.of(current.files().picture().orElseThrow()));
    final BufferedImage picture = tiles.picture();
    final Rectangle grown = new Rectangle(around);
    // room for the colors an eraser takes from beside a line
    grown.grow(IN_PLACE_MARGIN, IN_PLACE_MARGIN);
    final Rectangle part =
        grown.intersection(new Rectangle(picture.getWidth(), picture.getHeight()));
    if (part.isEmpty()) {
      return Optional.empty();
    }
    final Optional<PictureTiles> changed =
        change
            .apply(tiles.region(part), part.getLocation())
            .map(p -> tiles.with(p, part.getLocation()))
            .filter(t -> t != tiles);
    if (changed.isPresent() && held.isEmpty()) {
      holdFirstTiles(tiles);
    }
    return changed.map(t -> current.files().withPictureTiles(t));
  }

  /**
   * At the first change of the big picture held, every state holding it gets its tiles as they
   * were, so each keeps its pixels when another changes.
   */
  private void holdFirstTiles(final PictureTiles first) {
    holdEach(
        s ->
            s.files().pictureTiles().isEmpty()
                    && s.files().picture().filter(p -> p == first.picture()).isPresent()
                ? s.files().withPictureTiles(first)
                : s.files());
  }

  /**
   * As {@link #splitTerritory(String, OutlineCut.Cut, String)}, the line also drawn into the map's
   * picture held ({@link #holdPicture}), within the territory and up to its border, in the same
   * step; without one only the outlines change.
   */
  boolean splitTerritory(
      final String territory,
      final OutlineCut.Cut cut,
      final String newName,
      final Optional<BorderLine> drawn) {
    if (!isFreeName(newName)) {
      return false;
    }
    final MapFiles files = current.files();
    Game changed = game();
    final List<String> newNeighbours = new ArrayList<>(List.of(territory));
    for (final String neighbour : MapXml.neighbors(changed, territory)) {
      final List<Polygon> outlines = files.polygons().get(neighbour);
      if (outlines != null && OutlineCut.touches(cut.split(), outlines)) {
        newNeighbours.add(neighbour);
        if (!OutlineCut.touches(cut.kept(), outlines)) {
          changed = MapXml.withoutConnection(changed, territory, neighbour);
        }
      }
    }
    changed = MapXml.withTerritory(changed, newName, newNeighbours);
    if (MapXml.isWater(game(), territory)) {
      changed = MapXml.withWater(changed, newName);
    }
    final Optional<String> owner = MapXml.owner(game(), territory);
    if (owner.isPresent()) {
      changed = MapXml.withOwner(changed, newName, owner.get());
    }
    if (drawn.isPresent() && files.drawsInPlace()) {
      // the line into the big picture's tiles, in the same step as the split
      final List<Polygon> within = files.polygons().getOrDefault(territory, List.of());
      final Optional<MapFiles> lined =
          changedInPlace(
              reachOf(drawn.get()),
              (part, at) ->
                  Optional.of(
                      withLine(
                          part,
                          moved(drawn.get(), at),
                          Optional.of(
                              within.stream()
                                  .map(
                                      outline -> {
                                        final Polygon moved =
                                            new Polygon(
                                                outline.xpoints, outline.ypoints, outline.npoints);
                                        moved.translate(-at.x, -at.y);
                                        return moved;
                                      })
                                  .toList()))));
      step(
          new State(
              changed,
              lined
                  .orElse(current.files())
                  .withOutlines(territory, cut.kept())
                  .withOutlines(newName, cut.split())
                  .withTexture(newName, Optional.ofNullable(files.textures().get(territory))),
              current.texts(),
              lined.isPresent()
                  ? withDrawn(drawnOf(drawn.get(), Kind.DRAWN))
                  : current.drawn()));
      return true;
    }
    final MapFiles pictured =
        drawn
            .flatMap(
                border ->
                    files
                        .picture()
                        .map(
                            picture ->
                                files.withPicture(
                                    drawn(
                                        picture,
                                        border,
                                        Optional.of(
                                            files
                                                .polygons()
                                                .getOrDefault(territory, List.of()))))))
            .orElse(files);
    step(
        new State(
            changed,
            pictured
                .withOutlines(territory, cut.kept())
                .withOutlines(newName, cut.split())
                .withTexture(newName, Optional.ofNullable(files.textures().get(territory))),
            current.texts(),
            pictured == files
                ? current.drawn()
                : withDrawn(drawnOf(drawn.orElseThrow(), Kind.DRAWN))));
    return true;
  }

  /** A copy of the picture with the lines drawn into it, as {@link #withLine} draws one. */
  private static boolean differs(
      final BufferedImage one, final BufferedImage other, final Rectangle in) {
    final Rectangle box = in.intersection(new Rectangle(one.getWidth(), one.getHeight()));
    for (int y = box.y; y < box.y + box.height; y++) {
      for (int x = box.x; x < box.x + box.width; x++) {
        if (one.getRGB(x, y) != other.getRGB(x, y)) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * As {@link #withLines(BufferedImage, List)}; a line of one side of Draw's land is kept only
   * over that side: elsewhere the picture's pixels are as they were.
   *
   * @param at the picture's corner in the map, eg of a part of a big picture
   */
  private static BufferedImage withLines(
      final BufferedImage picture,
      final List<BorderLine> borders,
      final Optional<BufferedImage> land,
      final Point at) {
    final BufferedImage drawn = withLines(picture, borders);
    for (final BorderLine border : borders) {
      if (border.onlyOn().isEmpty() || land.isEmpty()) {
        continue;
      }
      final boolean onLand = border.onlyOn().get() == MapPicture.Surface.LAND;
      final java.awt.image.Raster bits = land.get().getRaster();
      final Rectangle box =
          reachOf(border).intersection(new Rectangle(drawn.getWidth(), drawn.getHeight()));
      for (int y = box.y; y < box.y + box.height; y++) {
        for (int x = box.x; x < box.x + box.width; x++) {
          final int lx = x + at.x;
          final int ly = y + at.y;
          final boolean inside =
              lx >= 0 && ly >= 0 && lx < bits.getWidth() && ly < bits.getHeight();
          if (!inside || (bits.getSample(lx, ly, 0) != 0) != onLand) {
            drawn.setRGB(x, y, picture.getRGB(x, y));
          }
        }
      }
    }
    return drawn;
  }

  private static BufferedImage withLines(
      final BufferedImage picture, final List<BorderLine> borders) {
    final BufferedImage copy =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = copy.createGraphics();
    g.drawImage(picture, 0, 0, null);
    for (final BorderLine border : borders) {
      g.setColor(border.color());
      g.setStroke(
          new BasicStroke(border.width(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      final Path2D path = new Path2D.Double();
      path.moveTo(border.line().getFirst().x, border.line().getFirst().y);
      border.line().stream().skip(1).forEach(p -> path.lineTo(p.x, p.y));
      g.draw(path);
    }
    g.dispose();
    return copy;
  }

  /** {@link #withLine}, the copy remembered as drawn on the picture it came from. */
  private BufferedImage drawn(
      final BufferedImage picture, final BorderLine border, final Optional<List<Polygon>> within) {
    final BufferedImage copy = withLine(picture, border, within);
    drawnOn.put(copy, firstOf(picture));
    return copy;
  }

  /** The picture lines were drawn into to make this one, else itself. */
  private BufferedImage firstOf(final BufferedImage picture) {
    return drawnOn.getOrDefault(picture, picture);
  }

  /**
   * A copy of the picture with the line drawn into it, crisp, in one color, like the picture's
   * lines; within outlines, inside them and beyond them only over the picture's dark border line
   * there, so it meets that line and stops.
   */
  private static BufferedImage withLine(
      final BufferedImage picture, final BorderLine border, final Optional<List<Polygon>> within) {
    final BufferedImage copy =
        new BufferedImage(picture.getWidth(), picture.getHeight(), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = copy.createGraphics();
    g.drawImage(picture, 0, 0, null);
    final Area inside = new Area();
    final Area reached = new Area();
    final BasicStroke reach = new BasicStroke(border.width() * 2f + 2);
    within.ifPresent(
        outlines ->
            outlines.forEach(
                outline -> {
                  inside.add(new Area(outline));
                  reached.add(new Area(reach.createStrokedShape(outline)));
                }));
    reached.add(inside);
    within.ifPresent(outlines -> g.setClip(reached));
    g.setColor(border.color());
    g.setStroke(new BasicStroke(border.width(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    final List<Point> line = border.line();
    final Path2D path = new Path2D.Double();
    path.moveTo(line.getFirst().x, line.getFirst().y);
    line.stream().skip(1).forEach(p -> path.lineTo(p.x, p.y));
    g.draw(path);
    g.dispose();
    if (within.isPresent()) {
      // past the outline only where the picture already has its line, not into the neighbour
      final Rectangle drawnIn =
          reached.getBounds().intersection(new Rectangle(0, 0, copy.getWidth(), copy.getHeight()));
      for (int y = drawnIn.y; y < drawnIn.y + drawnIn.height; y++) {
        for (int x = drawnIn.x; x < drawnIn.x + drawnIn.width; x++) {
          final int was = picture.getRGB(x, y);
          if (copy.getRGB(x, y) != was
              && !MapPicture.isBorder(was)
              && !inside.contains(x + 0.5, y + 0.5)) {
            copy.setRGB(x, y, was);
          }
        }
      }
    }
    return copy;
  }

  /**
   * The relief picture, drawn over the map, cut into relief tiles on the next save; one step. A
   * map told not to show its relief shows it again, as a new one is meant to be seen. One made
   * elsewhere: its parts are not made again where borders are drawn.
   */
  void setRelief(final BufferedImage relief) {
    setRelief(relief, "");
  }

  /** As {@link #setRelief(BufferedImage)} for one made here, remade where borders are drawn. */
  void setRelief(final BufferedImage relief, final ReliefMaker.Look look) {
    setRelief(relief, look.text());
  }

  /**
   * As {@link #setRelief(BufferedImage, ReliefMaker.Look)}, if game and files are still those the
   * relief was made from in the background; else nothing changes.
   *
   * @return whether it was taken
   */
  boolean takeRelief(
      final Game from, final MapFiles of, final BufferedImage relief, final ReliefMaker.Look look) {
    if (current.game() != from || current.files() != of) {
      return false;
    }
    setRelief(relief, look);
    return true;
  }

  private void setRelief(final BufferedImage relief, final String look) {
    final MapFiles files =
        current.files().withRelief(relief).withProperty(ReliefMaker.Look.KEY, look);
    step(
        state(
            game(),
            files.showsRelief()
                ? files
                : files.withProperty(MapData.PROPERTY_MAP_HASRELIEF, "")));
  }

  /** Sets a map.properties entry as one step; an empty value removes it. */
  void setMapProperty(final String name, final String value) {
    setMapProperties(Map.of(name, value));
  }

  /**
   * Sets map.properties entries together as one step, eg those the game reads only all together;
   * an empty value removes its entry.
   */
  void setMapProperties(final Map<String, String> values) {
    MapFiles changed = current.files();
    for (final Map.Entry<String, String> value : values.entrySet()) {
      if (!value.getValue().equals(changed.properties().getProperty(value.getKey(), ""))) {
        changed = changed.withProperty(value.getKey(), value.getValue());
      }
    }
    stepFiles(changed);
  }

  /** Where the texture's pictures start on the map, as one step; 0,0 needs no entry. */
  void setTextureOffset(final String texture, final Point offset) {
    setMapProperty(
        MapFiles.TEXTURE_OFFSET + texture,
        offset.x == 0 && offset.y == 0 ? "" : offset.x + "," + offset.y);
  }

  /** The nation's color, and its units' tint along with it when it was the old color, one step. */
  void setNationColor(final String nation, final Color color) {
    if (color.equals(nationColor(nation))) {
      return;
    }
    final MapFiles files = current.files();
    final MapFiles colored = files.withNationColor(nation, color);
    step(
        state(
            game(),
            files.unitTint(nation).equals(Optional.of(nationColor(nation)))
                ? colored.withProperty(MapFiles.UNIT_TINT + nation, MapLookEditor.hex(color))
                : colored));
  }

  /** The unit type in each nation's tint again, as the others, as one step. */
  void tintUnitType(final String unit) {
    setMapProperty(
        MapFiles.UNTINTED_UNITS,
        String.join(
            ",", getFiles().untintedUnits().stream().filter(u -> !u.equals(unit)).toList()));
  }

  /** The unit type drawn in its own colors for every nation, never tinted, as one step. */
  void keepUnitTypeColors(final String unit) {
    final List<String> untinted = new ArrayList<>(getFiles().untintedUnits());
    if (!untinted.contains(unit)) {
      untinted.add(unit);
      setMapProperty(MapFiles.UNTINTED_UNITS, String.join(",", untinted));
    }
  }

  /**
   * Has the game tint these nations' unit pictures in their colors, as one step; a nation's color
   * the map does not set yet is written too, so land and units agree in the game.
   */
  void tintUnits(final Collection<String> nations) {
    final Map<String, String> values = new HashMap<>();
    for (final String nation : nations) {
      final String color = MapLookEditor.hex(nationColor(nation));
      values.put(MapFiles.UNIT_TINT + nation, color);
      values.put(PlayerColors.PROPERTY_COLOR_PREFIX + nation, color);
    }
    setMapProperties(values);
  }

  /**
   * The picture as the unit type's for every nation from the next save on, as one step; one the
   * same for all nations is also kept from the game's tint ({@link #keepUnitTypeColors}); one
   * switched from that to colored per nation is tinted again, others stay as the map has them.
   */
  void setUnitPicture(final String unitType, final UnitPicture picture) {
    final MapFiles files = current.files();
    final boolean wasSame =
        Optional.ofNullable(files.unitPictures().get(unitType))
            .filter(before -> before.coloring() == UnitPicture.Coloring.AS_IS)
            .isPresent();
    final List<String> untinted = new ArrayList<>(files.untintedUnits());
    if (picture.coloring() == UnitPicture.Coloring.AS_IS && !untinted.contains(unitType)) {
      untinted.add(unitType);
    } else if (picture.coloring() == UnitPicture.Coloring.PER_NATION && wasSame) {
      untinted.removeIf(unitType::equals);
    }
    final MapFiles pictured = files.withUnitPicture(unitType, picture);
    step(
        state(
            game(),
            untinted.equals(files.untintedUnits())
                ? pictured
                : pictured.withProperty(MapFiles.UNTINTED_UNITS, String.join(",", untinted))));
  }

  /**
   * These pictures as the nation's units, by unit type, from the next save on, as one step; an
   * empty map takes back all imported for the nation.
   */
  void setNationUnitPictures(final String nation, final Map<String, BufferedImage> byUnit) {
    step(state(game(), current.files().withNationUnitPictures(nation, byUnit)));
  }

  /**
   * Why places kept in this file (place.txt or a marker's) are not changed here: it is there but
   * does not read, so its lines are not known and a save would replace them; empty when they
   * are.
   */
  Optional<String> whyNoPlaces(final String fileName) {
    return getFiles().placesUnread(fileName)
        ? Optional.of(
            "! " + fileName + " does not read, eg for a name twice: put it right in Files first")
        : Optional.empty();
  }

  /** Whether places were changed here and not saved yet: {@link #reloadPlaces} drops them. */
  boolean hasUnsavedPlaces() {
    return !current.files().places().equals(saved.files().places());
  }

  /**
   * Reads place.txt, the markers' files and decorations.txt again, eg changed by hand while the
   * map is open, as one step, so an undo brings the places here back. What was last saved here
   * stays what it was: the next save writes the reloaded places that differ from it, the values
   * the files have, and after an undo none of them, so nothing changed by hand is written over.
   *
   * @return how many lines of the files differ from the places here; 0 changes nothing
   */
  int reloadPlaces() {
    final MapFiles before = current.files();
    final MapFiles reloaded = before.withPlacesReloaded(saved.files());
    stepFiles(reloaded);
    return reloaded.places().differing(before.places());
  }

  /**
   * Places the territory's units here, in this order, as one step; for none, nothing, as while
   * place.txt does not read ({@link #whyNoPlaces}).
   */
  void setUnitPlaces(final String territory, final List<Point> places) {
    stepFiles(current.files().withUnitPlaces(territory, places));
  }

  /**
   * Lays out the territories' unit places afresh, at most so many each, all as one step, {@link
   * MapFiles#unitPlacesLaidOut}.
   */
  void layOutUnitPlaces(
      final MapFiles.UnitLayout layout, final int most, final Collection<String> territories) {
    stepFiles(current.files().withUnitPlacesLaidOut(layout, most, territories));
  }

  /**
   * Places the territory's marker, eg its name, at this point, as one step; the index counts the
   * effects, 0 for the other markers.
   */
  void setMarkerPlace(
      final Marker marker, final String territory, final int index, final Point place) {
    stepFiles(current.files().withMarkerPlace(game(), marker, territory, index, place));
  }

  /** Takes away the place set for the territory's marker, so it is found again, as one step. */
  void findMarkerPlaceAgain(final Marker marker, final String territory) {
    stepFiles(current.files().withMarkerPlaceFoundAgain(marker, territory));
  }

  /**
   * Lets the territory's stacks of units beyond its places go on to the other side of the last
   * place, as one step; nothing while place.txt does not read.
   */
  void flipOverflow(final String territory) {
    stepFiles(current.files().withOverflowFlipped(territory));
  }

  /** Moves the territory's center to this point, as one step. */
  void setCenter(final String territory, final Point center) {
    stepFiles(current.files().withCenter(territory, center));
  }

  /** Draws the misc picture at these top left corners, as one step; none takes it off the map. */
  void setDecorations(final String picture, final List<Point> places) {
    stepFiles(current.files().withDecorations(picture, places));
  }

  /** Finds the territory's places again, as one step; nothing if they are the found ones. */
  void findPlacesAgain(final String territory) {
    stepFiles(current.files().withPlacesFoundAgain(territory));
  }

  // a change that changes nothing is no step to undo
  private void stepFiles(final MapFiles changed) {
    if (changed != current.files()) {
      step(state(game(), changed));
    }
  }

  /**
   * Takes borders redrawn from a picture, {@link MapFiles#withBordersFrom}, as one step, if the
   * files they were redrawn from are still the map's; a change meanwhile keeps it. Each merged
   * area goes to its keeper, the others in it are removed, their neighbours going to the keeper;
   * each chosen new area becomes a territory, connected as in the picture. A group of changes
   * kept as it was ({@link Redrawn#groups}) gives its territories their old outlines, centers and
   * places back, with no merge. Draw's names for the territories to come ({@link
   * MapFiles#nameHints}) inside an area added go with it; the others stay.
   *
   * @return empty when not taken, else for each territory to go that rules still name, so it
   *     stays with its old border, "territory: where"
   */
  Optional<List<String>> takeRedrawn(
      final MapFiles from, final Redrawn redrawn, final RedrawChoices choices) {
    if (getFiles() != from) {
      return Optional.empty();
    }
    Game g = game();
    MapFiles f = redrawn.files();
    final List<String> named = new ArrayList<>();
    final Map<String, String> areaOf = new HashMap<>();
    redrawn.takenBy().forEach((area, territory) -> areaOf.put(area.name(), territory));
    final Set<DetectedTerritory> notMerged = new HashSet<>();
    for (final Group group : choices.asItWas()) {
      for (final String territory : group.territories()) {
        f = f.withBorderOf(from, territory);
      }
      notMerged.addAll(group.merged());
    }
    for (final Map.Entry<DetectedTerritory, List<String>> merge : redrawn.merged().entrySet()) {
      if (notMerged.contains(merge.getKey())) {
        continue;
      }
      final String keeper =
          choices.keepers().getOrDefault(merge.getKey(), merge.getValue().getFirst());
      f = f.withOutlines(keeper, merge.getKey().outlines());
      areaOf.put(merge.getKey().name(), keeper);
      for (final String member : merge.getValue()) {
        if (member.equals(keeper)) {
          continue;
        }
        final Game without = withMerged(g, keeper, member);
        final List<String> where = RulesXml.whereNamed(without, member);
        if (where.isEmpty()) {
          g = without;
          f = f.withoutTerritory(member);
        } else {
          f = f.withOutlines(member, from.polygons().get(member));
          where.forEach(w -> named.add(member + ": " + w));
        }
      }
    }
    choices.added().forEach((area, chosen) -> areaOf.put(area.name(), chosen.name()));
    // areas added under one name are one territory with all their outlines, eg an island joined
    // to its mainland: the first's center, the neighbours of all
    final Map<String, List<DetectedTerritory>> areasOf = new LinkedHashMap<>();
    choices
        .added()
        .forEach(
            (area, chosen) ->
                areasOf.computeIfAbsent(chosen.name(), n -> new ArrayList<>()).add(area));
    for (final Map.Entry<String, List<DetectedTerritory>> add : areasOf.entrySet()) {
      final String name = add.getKey();
      final Set<String> areas =
          add.getValue().stream().map(DetectedTerritory::name).collect(Collectors.toSet());
      final Set<String> neighbours = new LinkedHashSet<>();
      for (final Neighbours pair : redrawn.detected().connections()) {
        final String other =
            areas.contains(pair.t1()) ? pair.t2() : areas.contains(pair.t2()) ? pair.t1() : "";
        Optional.ofNullable(areaOf.get(other)).ifPresent(neighbours::add);
      }
      neighbours.remove(name);
      g = MapXml.withTerritory(g, name, neighbours);
      if (choices.added().get(add.getValue().getFirst()).water()) {
        g = MapXml.withWater(g, name);
      }
      f =
          f.withOutlines(
              name,
              add.getValue().stream()
                  .flatMap(area -> choices.added().get(area).outlines().stream())
                  .toList());
    }
    // the territories are made from the lines drawn; those of a change kept as it was stay drawn
    // strokes of a picture loaded instead belong to the one replaced
    final List<Stroke> left =
        (redrawn.files().picture().equals(from.picture()) ? drawnStrokes() : List.<Stroke>of())
            .stream()
            .filter(
                stroke ->
                    choices.asItWas().stream()
                        .anyMatch(group -> stroke.crosses(group, from, redrawn)))
            .toList();
    // Done on a drawing: its territories are new, not changed; known before the step is told
    doneMakes = !from.hasOutlines();
    // Draw's names for the territories to come inside an area added have named it
    step(
        new State(
            g,
            f.withNameHints(withoutHintsIn(f.nameHints(), choices.added().keySet())),
            current.texts(),
            left.isEmpty() ? Optional.empty() : Optional.of(new Drawn(left))));
    return Optional.of(List.copyOf(named));
  }

  /** The hints but those inside one of the areas of their surface, which they named. */
  private static List<MapFiles.NameHint> withoutHintsIn(
      final List<MapFiles.NameHint> hints, final Collection<DetectedTerritory> areas) {
    return hints.stream()
        .filter(
            hint ->
                areas.stream()
                    .noneMatch(
                        a ->
                            a.water() == (hint.surface() == MapPicture.Surface.SEA)
                                && a.outlines().stream().anyMatch(o -> o.contains(hint.at()))))
        .toList();
  }

  /**
   * The relief made anew where borders were drawn ({@link ReliefMaker#remade}, in the background
   * after {@link #takeRedrawn}) into that step, no step of its own: an undo of the territories
   * takes it back too. False, changing nothing, when the files are no longer the map's.
   */
  boolean takeRemadeRelief(final MapFiles from, final BufferedImage relief) {
    if (getFiles() != from) {
      return false;
    }
    current = new State(game(), from.withRelief(relief), current.texts(), current.drawn());
    forgetOldPictures();
    listeners.forEach(Runnable::run);
    return true;
  }

  /**
   * What the map maker chose for borders redrawn with new or merged areas or changed borders.
   *
   * @param added the new areas to add, each as detected and as named in the dialog, its name and
   *     water chosen there
   * @param keepers the territory keeping each merged area; one not given goes to its first
   * @param asItWas the groups of changes not taken: their territories as they were
   */
  record RedrawChoices(
      Map<DetectedTerritory, DetectedTerritory> added,
      Map<DetectedTerritory, String> keepers,
      Set<Group> asItWas) {

    static RedrawChoices none() {
      return new RedrawChoices(Map.of(), Map.of(), Set.of());
    }

    /** How many territories the added areas make: those of one name are one. */
    int territoriesAdded() {
      return (int) added.values().stream().map(DetectedTerritory::name).distinct().count();
    }
  }

  /** The unit type as the game draws it again, as one step; nothing without an uploaded one. */
  void removeUnitPicture(final String unitType) {
    if (getFiles().unitPictures().containsKey(unitType)) {
      step(state(game(), current.files().withoutUnitPicture(unitType)));
    }
  }

  /** Objectives, messages and unit tool tips beside the game, as they are now. */
  MapTexts texts() {
    return current.texts();
  }

  /** Sets the entry's text in the file, or adds the entry, as one step. */
  void setText(final MapTexts.Kind kind, final String key, final String value) {
    stepTexts(current.texts().with(kind, key, value));
  }

  void removeText(final MapTexts.Kind kind, final String key) {
    stepTexts(current.texts().without(kind, key));
  }

  // a change that changes nothing is no step to undo
  private void stepTexts(final MapTexts changed) {
    if (changed != current.texts()) {
      step(new State(game(), current.files(), changed, current.drawn()));
    }
  }

  /**
   * Adds a unit type with the stats and cost of another, as one step.
   *
   * @return false, changing nothing, for a name {@link #isFreeName} refuses
   */
  boolean addUnitType(final String unitType, final String like) {
    if (!isFreeName(unitType)) {
      return false;
    }
    edit(g -> MapXml.withUnitType(g, unitType, like));
    return true;
  }

  /** Has the tools show the map again, eg after "Show all options" changed what they show. */
  void showAgain() {
    listeners.forEach(Runnable::run);
  }

  boolean canUndo() {
    return !undos.isEmpty();
  }

  /**
   * Takes the step back while it is the current one, eg a check found it wrong, so redo cannot
   * bring it back; nothing otherwise.
   *
   * @return whether it was taken back
   */
  boolean takeBack(final Object step) {
    if (current != step || !canUndo()) {
      return false;
    }
    undo();
    redos.clear();
    return true;
  }

  void undo() {
    if (canUndo()) {
      redos.push(current);
      current = undos.pop();
      showPicture();
      listeners.forEach(Runnable::run);
    }
  }

  boolean canRedo() {
    return !redos.isEmpty();
  }

  void redo() {
    if (canRedo()) {
      undos.push(current);
      current = redos.pop();
      showPicture();
      listeners.forEach(Runnable::run);
    }
  }

  boolean hasUnsavedChanges() {
    return current != saved;
  }

  /** The tiles of the picture held that the state has otherwise than the saved one. */
  private Set<Point> unsavedTilesOf(final MapFiles files) {
    return files
        .pictureTiles()
        .flatMap(now -> saved.files().pictureTiles().map(now::differingTiles))
        .orElse(Set.of());
  }

  /** The game as last saved or opened, eg to tell what a save has written pictures for. */
  Game savedGame() {
    return saved.game();
  }

  /** Whether a relief picture was loaded since the last save, so the next one writes it. */
  /** Whether Resize map is working on the map in the background. */
  boolean isResizing() {
    return resizing;
  }

  /** Tells the tools that a resize started or ended, so they show it, eg a spinner. */
  void setResizing(final boolean now) {
    if (resizing != now) {
      resizing = now;
      listeners.forEach(Runnable::run);
    }
  }

  /** Whether all borders of a side are drawn anew in the background ({@link BorderTools}). */
  boolean isRedrawingBorders() {
    return redrawingBorders;
  }

  /** Tells the tools that redrawing the borders started or ended, so they show it, eg the header. */
  void setRedrawingBorders(final boolean now) {
    if (redrawingBorders != now) {
      redrawingBorders = now;
      listeners.forEach(Runnable::run);
    }
  }

  /** Whether Create relief is making the whole relief in the background. */
  boolean isMakingRelief() {
    return makingRelief;
  }

  /** Tells the tools that making the relief started or ended, so they show it, eg the header. */
  void setMakingRelief(final boolean now) {
    if (makingRelief != now) {
      makingRelief = now;
      listeners.forEach(Runnable::run);
    }
  }

  /**
   * A new empty folder of this map's own for the tiles of a resize ({@link
   * MapFiles#resizedInTiles}); gone with {@link #close}.
   */
  Path newStagingFolder() throws IOException {
    if (staging == null) {
      staging = Files.createTempDirectory("eddies-map-editor-tiles-");
      STAGING_ROOTS.add(staging);
    }
    return Files.createDirectories(staging.resolve("resize-" + ++stagingCount));
  }

  /** Whether the picture held in memory has changes its tiles on disk do not, eg lines drawn. */
  boolean hasUnsavedPicture() {
    final MapFiles files = current.files();
    return files.picture().isPresent()
        && (!files.picture().equals(saved.files().picture())
            || !files.pictureTiles().equals(saved.files().pictureTiles()));
  }

  /** Deletes the tiles a resize wrote and a save moved aside; the map is left. */
  void close() {
    if (staging != null) {
      STAGING_ROOTS.remove(staging);
      deleteQuietly(staging);
      staging = null;
    }
  }

  private static void deleteQuietly(final Path folder) {
    try {
      FileUtils.deleteDirectory(folder);
    } catch (final IOException | RuntimeException e) {
      // a folder in the system's temp that could not go: the system cleans it in time
    }
  }

  /** The map's size when it was resized since the last save; empty when it is as saved. */
  Optional<java.awt.Dimension> unsavedResize() {
    final java.awt.Dimension now = getFiles().size();
    return now.equals(saved.files().size()) ? Optional.empty() : Optional.of(now);
  }

  boolean hasUnsavedRelief() {
    return getFiles().relief().isPresent()
        && !getFiles().relief().equals(saved.files().relief());
  }

  /**
   * Whether textures were painted since the last save and no relief was made since: the game
   * shows a texture only in the relief, so a save alone changes nothing a player sees.
   */
  boolean hasTexturesNotInRelief() {
    return !getFiles().textures().equals(saved.files().textures()) && !hasUnsavedRelief();
  }

  /**
   * Whether a save that wrote these files changed the picture's tiles but not the relief over
   * them: the game then still draws the old borders' shading, and a line erased in the picture
   * can stay in the relief.
   */
  boolean leftReliefBehind(final List<Path> written) {
    return folder != null
        && getFiles().showsRelief()
        && Files.isDirectory(folder.resolve("reliefTiles"))
        && written.stream().anyMatch(p -> inFolder(p, "baseTiles"))
        && written.stream().noneMatch(p -> inFolder(p, "reliefTiles"));
  }

  private static boolean inFolder(final Path file, final String name) {
    return file.getParent() != null && file.getParent().endsWith(name);
  }

  /**
   * The problems {@link MapChecks#quick} finds in the map as it is now, without those marked as
   * fine.
   */
  List<Problem> problems() {
    findProblems();
    return problems;
  }

  /** The problems of the map as it is now that are marked "Fine as it is". */
  List<Problem> fineProblems() {
    findProblems();
    return fineProblems;
  }

  private void findProblems() {
    if (problemsOf != current) {
      final List<Problem> all =
          Stream.concat(
                  MapChecks.quickWithFine(game(), getFiles()).stream(),
                  Stream.concat(
                      MapTexts.foreignObjectivesProblem(texts(), game()).stream()
                          .map(t -> Problem.in("Texts", t).markable("foreignObjectives", "")),
                      ProductionTabs.problems(texts(), game()).stream()
                          .map(t -> Problem.in("Production", t))))
              .toList();
      problems = all.stream().filter(p -> !getFiles().isFine(p)).toList();
      fineProblems = all.stream().filter(getFiles()::isFine).toList();
      problemsOf = current;
    }
  }

  /**
   * Marks the problem or note "Fine as it is", as one step, kept in map.properties: it no longer
   * shows or counts. Nothing for a problem that keeps TripleA from loading or starting the game.
   */
  void markFine(final Problem problem) {
    if (problem.key() != null) {
      setMapProperty(MapFiles.FINE + problem.key(), "true");
    }
  }

  /** Takes the mark "Fine as it is" back, as one step: the problem counts again. */
  void countAgain(final Problem problem) {
    if (problem.key() != null) {
      setMapProperty(MapFiles.FINE + problem.key(), "");
    }
  }

  /** How many territories {@link #isChanged} finds changed. */
  long changedCount() {
    if (changedOf != current || changedSince != saved) {
      changedCount = MapXml.territories(game()).stream().filter(this::isChanged).count();
      changedOf = current;
      changedSince = saved;
    }
    return changedCount;
  }

  /**
   * Whether the territory differs from the last save in owner, value, units, its kind or its
   * neighbours. A territory Done made of a drawing since the save is no change as Done made it:
   * what counts is what differs from that since. One renamed or split off since the save is a
   * change, as any other the saved game does not have.
   */
  boolean isChanged(final String territory) {
    // asked for every territory shown after a change: a part of the game a change kept, as each
    // change makes a new game from the parts it does not touch, needs no comparing
    if (current == saved) {
      return false;
    }
    if (savedNamesOf != saved) {
      savedNamesOf = saved;
      savedNames = Set.copyOf(MapXml.territories(saved.game()));
    }
    // what Done made is compared with how Done made it, the rest with the last save
    final Game was =
        madeByDone != null && madeNames.contains(territory) && !savedNames.contains(territory)
            ? madeByDone
            : saved.game();
    final Game now = current.game();
    return (was.getMap() != now.getMap()
            && !mapSummary(was, territory).equals(mapSummary(now, territory)))
        || (was.getInitialize() != now.getInitialize()
            && !startSummary(was, territory).equals(startSummary(now, territory)))
        || (was.getAttachmentList() != now.getAttachmentList()
            && !valueSummary(was, territory).equals(valueSummary(now, territory)));
  }

  private static List<Object> mapSummary(final Game game, final String territory) {
    return List.of(MapXml.isWater(game, territory), MapXml.neighbors(game, territory));
  }

  private static List<Object> startSummary(final Game game, final String territory) {
    return List.of(
        MapXml.owner(game, territory),
        MapXml.units(game, territory).stream()
            .map(u -> Objects.toString(u.getOwner()) + u.getUnitType() + u.getQuantity())
            .toList());
  }

  private static List<Object> valueSummary(final Game game, final String territory) {
    return List.of(
        MapXml.production(game, territory),
        MapXml.isCapital(game, territory),
        MapXml.isVictoryCity(game, territory));
  }

  /**
   * The nation's flag as the game shows it, the map's own or the game's; empty without one or
   * before the map has a folder. A game whose folder has no outlines yet still has its flags
   * folder. Read anew each time, as an import replaces the file.
   */
  Optional<BufferedImage> flagPicture(final String nation) {
    return getFiles()
        .folder()
        .or(this::getFolder)
        // a nation renamed since the last save has its flags under the name it was saved with
        .flatMap(folder -> MapFolder.flag(folder, getFiles().nationFilesName(nation), ""))
        .flatMap(
            url -> {
              try {
                return Optional.ofNullable(ImageIO.read(url));
              } catch (final IOException e) {
                return Optional.empty();
              }
            });
  }

  /**
   * The unit's picture as the first nation with one of the map's shows it, else as the first nation
   * shows it; before there are nations, an uploaded one as it is or the game's of the Germans.
   */
  Optional<Image> unitPicture(final String unit) {
    final List<String> nations = MapXml.nations(game());
    final Optional<UnitPicture> uploaded = Optional.ofNullable(getFiles().unitPictures().get(unit));
    if (nations.isEmpty() && uploaded.isPresent()) {
      return Optional.of(uploaded.get().image());
    }
    final List<String> showing = nations.isEmpty() ? List.of("Germans") : nations;
    // a map often draws a unit type only for the nations that have it, eg 270BC's archers
    return showing.stream()
        .map(nation -> mapsUnitPicture(nation, nationColor(nation), unit))
        .flatMap(Optional::stream)
        .findFirst()
        .or(() -> gamesUnitPicture(showing.getFirst(), unit))
        .or(() -> gamesUnitPicture("Germans", unit));
  }

  /**
   * The unit's picture as the nation's units show it: one imported for the nation, else an uploaded
   * one in the nation's color, else the map's own (not one the last save wrote from a picture taken
   * back since), else the game's of the nation or of the Germans; empty for a unit type the game
   * has no picture of.
   */
  Optional<Image> unitPicture(final String nation, final Color color, final String unit) {
    return mapsUnitPicture(nation, color, unit)
        .or(() -> gamesUnitPicture(nation, unit))
        // a save copies the game's pictures of the name a renamed nation had
        .or(() -> gamesUnitPicture(getFiles().nationFilesName(nation), unit))
        .or(() -> gamesUnitPicture("Germans", unit))
        .map(picture -> tinted(nation, unit, picture));
  }

  /** The picture as the game draws it with the map's tint for the nation, if it has one. */
  private Image tinted(final String nation, final String unit, final Image picture) {
    final Properties properties = getFiles().properties();
    final Optional<Color> tint = getFiles().unitTint(nation);
    if (tint.isEmpty() || getFiles().untintedUnits().contains(unit)) {
      return picture;
    }
    int brightness = 0;
    try {
      brightness =
          Math.clamp(
              Integer.parseInt(
                  properties.getProperty("units.transform.brightness." + nation, "0")),
              -100,
              100);
    } catch (final NumberFormatException e) {
      // the game would not start with it; Check says so, the picture shows without it
    }
    final BufferedImage copy =
        new BufferedImage(
            picture.getWidth(null), picture.getHeight(null), BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = copy.createGraphics();
    g.drawImage(picture, 0, 0, null);
    g.dispose();
    ImageTransformer.colorize(tint.get(), brightness, copy);
    return copy;
  }

  /** The nation's picture of the unit that the map has: imported, uploaded or in its folder. */
  private Optional<Image> mapsUnitPicture(
      final String nation, final Color color, final String unit) {
    final Optional<BufferedImage> imported =
        Optional.ofNullable(getFiles().nationUnitPictures().get(new NationUnit(nation, unit)));
    if (imported.isPresent()) {
      return Optional.of(imported.get());
    }
    final Optional<UnitPicture> uploaded = Optional.ofNullable(getFiles().unitPictures().get(unit));
    if (uploaded.isPresent()) {
      return Optional.of(uploaded.get().forNation(color));
    }
    // a nation renamed since the last save has its pictures under the name it was saved with
    final String inFolder = getFiles().nationFilesName(nation);
    // the last save wrote a picture taken back since: the next save brings the game's back
    final boolean takenBack =
        saved.files().nationUnitPictures().containsKey(new NationUnit(inFolder, unit))
            || saved.files().unitPictures().containsKey(unit);
    // the nation's own picture, else one shared by every nation in the units folder itself, as
    // the game looks for them: maps keep eg factories and bunkers there
    final Optional<Path> units = getFolder().filter(f -> !takenBack).map(f -> f.resolve("units"));
    for (final Path own :
        units.stream()
            .flatMap(
                u -> Stream.of(u.resolve(inFolder).resolve(unit + ".png"), u.resolve(unit + ".png")))
            .filter(Files::exists)
            .toList()) {
      try {
        final Optional<Image> read = Optional.ofNullable(ImageIO.read(own.toFile()));
        if (read.isPresent()) {
          return read;
        }
      } catch (final IOException expected) {
        // a picture of the map's that cannot be read shows as the game's
      }
    }
    return Optional.empty();
  }

  private static Optional<Image> gamesUnitPicture(final String nation, final String unit) {
    try {
      return Optional.of(EngineImageLoader.loadImage("units", nation, unit + ".png"));
    } catch (final IllegalStateException e) {
      // the game has no such picture, eg of a nation or unit type new to it
      return Optional.empty();
    }
  }

  /**
   * Writes what changed since the last save: the outlines and centers, map.properties, the picture
   * in tiles, flags and unit pictures of new nations and unit types, uploaded unit pictures, the
   * notes, the objectives, messages and tool tips ({@link MapTexts}), and the game; the places of
   * units, names, capital flags and victory city markers when
   * they differ from the files, as they follow the outlines and the game. Text files are written as
   * {@link MapFolder#replace} does, so a failed save loses nothing.
   *
   * @return the files written, made or removed, in the save's order
   * @throws IllegalStateException for a new map, which {@link #saveAsNewMap} saves first
   */
  List<Path> save() throws IOException {
    final Path xml =
        getXmlFile().orElseThrow(() -> new IllegalStateException("Not saved yet: " + UNTITLED));
    return MapFolder.written(() -> write(xml, Objects.requireNonNull(folder)));
  }

  /**
   * The files the next save writes, makes or removes, found by running the save itself with
   * nothing written ({@link MapFolder#wouldWrite}): it reads the place files and compares a
   * changed picture tile by tile, so it is asked when the list is shown and kept per step. None
   * for a map not saved yet.
   */
  List<Path> filesToSave() throws IOException {
    if (xmlFile == null || folder == null) {
      return List.of();
    }
    if (toSaveOf != current) {
      final State saving = current;
      final Path xml = xmlFile;
      final Path mapFolder = folder;
      toSave =
          MapFolder.wouldWrite(
              () ->
                  removeOldNationFiles(
                      saving.game(), xml, mapFolder, writeFiles(saving, xml, mapFolder)));
      toSaveOf = saving;
    }
    return toSave;
  }

  /** Has {@link #filesToSave} look again, eg as the map's folder may have changed meanwhile. */
  void findFilesToSaveAgain() {
    toSaveOf = null;
  }

  /**
   * The files as a line's end, eg "3 files: 300BC.xml, place.txt, map.properties": pictures the
   * save writes many of as their number (tiles, relief tiles, flags, unit pictures), always, and
   * at most {@value #FILES_NAMED} other files by name, then "and 4 more". Only their path in the
   * map's folder counts, so a map in a folder named eg "units" is no unit picture.
   */
  // shortcut: a file the save removes (eg emptied notes, a renamed nation's old pictures) is
  // listed like a written one; say "removes" if map makers ask which
  static String filesLine(final Path mapFolder, final List<Path> files) {
    // by file name, or by kind of picture, in the save's order
    final Map<String, Integer> counts = new LinkedHashMap<>();
    for (final Path file : files) {
      final List<String> in = new ArrayList<>();
      (file.startsWith(mapFolder) ? mapFolder.relativize(file) : file.getFileName())
          .forEach(part -> in.add(part.toString()));
      final int last = in.size() - 1;
      counts.merge(
          PICTURES_COUNTED.entrySet().stream()
              .filter(e -> in.subList(Math.max(0, last - 2), last).contains(e.getKey()))
              .map(Map.Entry::getValue)
              .findFirst()
              .orElse(in.get(last)),
          1,
          Integer::sum);
    }
    // every kind of picture, as a map maker asks whether all tiles were written, then the first
    // files by name
    final List<Map.Entry<String, Integer>> named = new ArrayList<>();
    int byName = 0;
    for (final Map.Entry<String, Integer> entry : counts.entrySet()) {
      if (PICTURES_COUNTED.containsValue(entry.getKey())) {
        named.add(entry);
      } else if (byName < FILES_NAMED) {
        named.add(entry);
        byName++;
      }
    }
    final int more = files.size() - named.stream().mapToInt(Map.Entry::getValue).sum();
    return files.size()
        + (files.size() == 1 ? " file: " : " files: ")
        + named.stream()
            .map(
                e ->
                    PICTURES_COUNTED.containsValue(e.getKey())
                        ? e.getValue() + " " + e.getKey() + (e.getValue() == 1 ? "" : "s")
                        : e.getKey())
            .collect(Collectors.joining(", "))
        + (more > 0 ? " and " + more + " more" : "");
  }

  /**
   * Saves a new map the first time: a folder of its name in the maps folder with map.yml, its game,
   * and its outlines, map.properties, picture, flags and unit pictures as far as it has them. A
   * folder that could not be written whole is deleted again.
   *
   * @throws IOException also for a name without letters or digits or of a map that is there
   */
  void saveAsNewMap(final String newMapName, final Path mapsFolder) throws IOException {
    final Path xml = MapFolder.newMapFolder(mapsFolder, newMapName);
    final Path newFolder = xml.getParent().getParent();
    mapName = newMapName.strip();
    try {
      write(xml, newFolder);
    } catch (final IOException | RuntimeException e) {
      mapName = null;
      // half a map would only stand in the way of the next try
      FileUtils.deleteDirectory(newFolder);
      throw e;
    }
    xmlFile = xml;
    folder = newFolder;
    listeners.forEach(Runnable::run);
  }

  private void write(final Path xml, final Path mapFolder) throws IOException {
    final State saving = current;
    final Map<String, String> movedNations = writeFiles(saving, xml, mapFolder);
    saved = saving;
    current = saved;
    // the same step writes other files now
    findFilesToSaveAgain();
    if (tilesAside != null) {
      // every other state that showed the tiles there were finds them where the save moved them
      final Path aside = tilesAside;
      tilesAside = null;
      holdEach(
          state ->
              state != saving && state.files().readsOwnTiles()
                  ? state.files().withTiles(Optional.of(aside))
                  : state.files());
    }
    if (!movedNations.isEmpty()) {
      // every step finds its nations' pictures where they are now, eg after an undo of the rename
      holdEach(
          state ->
              state
                  .files()
                  .withNationFilesMoved(movedNations, MapXml.nations(state.game())));
    }
    try {
      // after the map counts as saved: a picture that does not go, eg open in another program,
      // leaves it saved
      removeOldNationFiles(saving.game(), xml, mapFolder, movedNations);
    } finally {
      listeners.forEach(Runnable::run);
    }
  }

  /**
   * The game is saved under the new names: the pictures under the old ones go, unless a nation of
   * this or another game of the map still has the name.
   *
   * @param movedNations the renamed nations' new names by their old ones
   */
  private static void removeOldNationFiles(
      final Game game, final Path xml, final Path mapFolder, final Map<String, String> movedNations)
      throws IOException {
    for (final Map.Entry<String, String> moved : movedNations.entrySet()) {
      if (!MapXml.nations(game).contains(moved.getKey())
          && !MapFolder.otherGameHasNation(mapFolder, xml, moved.getKey())) {
        MapFolder.removeNationFiles(
            mapFolder, moved.getKey(), moved.getValue(), MapXml.nations(game));
      }
    }
  }

  /**
   * Everything a save writes of the state into the map's folder, the game last; this project
   * stays as it is, so {@link #filesToSave} can ask the same code what it would write.
   *
   * @return the nations renamed since the last save, the new names by the old ones
   */
  private Map<String, String> writeFiles(final State saving, final Path xml, final Path mapFolder)
      throws IOException {
    final MapFiles files = saving.files().withFolder(mapFolder);
    final boolean firstSave = xmlFile == null;
    // the outlines first: if they fail, the game file still names the territories they hold
    // each only when it changed: a moved center leaves polygons.txt as it is
    if (firstSave || saving.files().polygons() != saved.files().polygons()) {
      files.writePolygons();
    }
    if (firstSave || saving.files().centers() != saved.files().centers()) {
      files.writeCenters();
    }
    files.writePlaces(saving.game(), saved.files(), saved.game());
    if (firstSave || !saving.files().properties().equals(saved.files().properties())) {
      files.writeProperties(firstSave ? new Properties() : saved.files().properties());
    }
    // asked before a new picture writes one: a map without gets its small map with the relief
    final boolean hadSmallMap = MapFolder.hasSmallMap(mapFolder);
    if (files.picture().isPresent()
        && (firstSave || !files.picture().equals(saved.files().picture()))) {
      final BufferedImage picture = files.picture().get();
      final Optional<BufferedImage> before =
          firstSave
              ? Optional.empty()
              : saved.files().picture().filter(b -> firstOf(b) == firstOf(picture));
      // lines drawn into it, or taken back: only the tiles they touch; a new picture: all, with
      // the small map and the preview
      if (before.isPresent()) {
        MapFolder.writeChangedTiles(mapFolder, picture, before.get());
      } else if (!firstSave
          && saved.files().picture().filter(b -> sourceOf(b) == sourceOf(picture)).isPresent()) {
        // the same map resized, or back at its size: its tiles; a small map there stays, maybe
        // made with the relief
        MapFolder.writeTiles(mapFolder, picture);
        if (!hadSmallMap) {
          MapFolder.writeSmallMap(
              mapFolder, () -> files.shownPicture().or(() -> Optional.of(picture)));
        }
      } else {
        MapFolder.writePicture(mapFolder, picture);
      }
    }
    // lines drawn into a big picture itself, or undone: the tiles that differ from the saved ones
    final Set<Point> drawnTiles = unsavedTilesOf(files);
    if (!drawnTiles.isEmpty() && !firstSave && files.picture().equals(saved.files().picture())) {
      MapFolder.writeTiles(mapFolder, files.picture().orElseThrow(), drawnTiles);
    }

    // tiles a resize wrote for a picture or relief too big to hold: moved into the map's folder,
    // the tiles there were moved aside, so an undo after the save still shows them
    tilesAside = null;
    if (files.tiles().isPresent() && !files.tiles().equals(saved.files().tiles())) {
      final Path staged = files.tiles().get();
      final Path aside = newStagingFolder();
      if (files.picture().isEmpty()) {
        MapFolder.takeTiles(mapFolder, "baseTiles", staged.resolve("baseTiles"), aside.resolve("baseTiles"));
      }
      if (files.relief().isEmpty()) {
        MapFolder.takeTiles(
            mapFolder, "reliefTiles", staged.resolve("reliefTiles"), aside.resolve("reliefTiles"));
      }
      if (Files.isDirectory(aside.resolve("baseTiles")) || Files.isDirectory(aside.resolve("reliefTiles"))) {
        tilesAside = aside;
      }
      if (!hadSmallMap) {
        MapFolder.writeSmallMap(mapFolder, files::shownPicture);
      }
    }
    if (files.relief().isPresent() && !files.relief().equals(saved.files().relief())) {
      MapFolder.writeRelief(mapFolder, files.relief().get());
      // a map without a small map gets one with the relief; one there may be made by hand and
      // stays, until Map look's Update the small map
      if (!hadSmallMap) {
        MapFolder.writeSmallMap(mapFolder, files::shownPicture);
      }
    }
    // the Draw tool's land: as it changed
    final Path landFile = mapFolder.resolve(MapFiles.LAND_FILE);
    if (files.land().isPresent() && !files.land().equals(saved.files().land())) {
      MapFolder.writeDrawLayer(landFile, files.land().get());
    } else if (files.land().isEmpty() && saved.files().land().isPresent()) {
      // of a picture no longer the map's
      MapFolder.remove(landFile);
    }
    // the Draw tool's terrain: as it changed; gone with a new picture of another size
    final Path terrainFile = mapFolder.resolve(MapFiles.TERRAIN_FILE);
    if (files.terrain().isPresent() && !files.terrain().equals(saved.files().terrain())) {
      MapFolder.writeDrawLayer(terrainFile, files.terrain().get());
    } else if (files.terrain().isEmpty() && saved.files().terrain().isPresent()) {
      MapFolder.remove(terrainFile);
    }
    // the Draw tool's labels: as they changed; a file left without any goes
    final Path labelsFile = mapFolder.resolve(Labels.FILE);
    if (files.labels().isPresent() && !files.labels().equals(saved.files().labels())) {
      if (files.labels().get().isEmpty()) {
        MapFolder.remove(labelsFile);
      } else {
        MapFolder.writeDrawText(labelsFile, Labels.text(files.labels().get()));
      }
    }
    if (!files.nameHints().equals(saved.files().nameHints())) {
      final Path namesFile = mapFolder.resolve(MapFiles.NAMES_FILE);
      if (files.nameHints().isEmpty()) {
        MapFolder.remove(namesFile);
      } else {
        MapFolder.writeDrawText(
            namesFile,
            files.nameHints().stream()
                .map(hint -> hint.line() + "\n")
                .collect(Collectors.joining()));
      }
    }
    if (!files.points().equals(saved.files().points())) {
      final Path pointsFile = mapFolder.resolve(MapFiles.POINTS_FILE);
      if (files.points().isEmpty()) {
        MapFolder.remove(pointsFile);
      } else {
        MapFolder.writeDrawText(pointsFile, files.pointsText());
      }
    }
    final Game before = firstSave ? Game.builder().build() : saved.game();
    // before pictures are made for new names: a renamed nation brings its own
    // copied only: should the save fail before the game is written, the game there still names
    // the old nation and finds its pictures
    final Map<String, String> movedNations = new HashMap<>();
    for (final Map.Entry<String, String> renamed : files.renamedNations().entrySet()) {
      MapFolder.copyNationFiles(
          mapFolder,
          renamed.getValue(),
          renamed.getKey(),
          MapXml.unitTypes(saving.game()),
          MapXml.nations(saving.game()));
      movedNations.put(renamed.getValue(), renamed.getKey());
    }
    writeNationPictures(saving.game(), files, before);
    if (firstSave
        || !files.unitPictures().equals(saved.files().unitPictures())
        || !files.nationUnitPictures().equals(saved.files().nationUnitPictures())
        || !files.properties().equals(saved.files().properties())
        || !MapXml.nations(saving.game()).equals(MapXml.nations(before))) {
      writeUploadedUnitPictures(saving.game(), files, saved.files());
    }
    // an unchanged game keeps its file as it is, so a save of other files leaves its formatting;
    // a map made here has its name in the file since the first save
    final boolean writesGame = firstSave || saving.game() != saved.game();
    final String notes = MapXml.notes(saving.game());
    // the game file is written without notes, so notes only it had move into the notes file first
    if (firstSave
        || !notes.equals(MapXml.notes(saved.game()))
        || (writesGame && !notes.isBlank() && !Files.exists(notesFile(xml)))) {
      writeNotes(notesFile(xml), notes);
    }
    saving.texts().writeChanged(mapFolder, saved.texts());
    if (writesGame) {
      final Game game =
          MapXml.withoutNotes(
              mapName == null ? saving.game() : MapXml.withMapName(saving.game(), mapName));
      // the file there is the last save: what TripleA's model does not hold is kept from it
      MapFolder.replace(xml, file -> GameXmlKeeper.export(game, xml, file));
    }
    return movedNations;
  }

  /**
   * The uploaded pictures for every nation and the ones imported for a nation, over the pictures
   * there were; a type whose picture was taken back since the last save gets the game's again.
   */
  private static void writeUploadedUnitPictures(
      final Game game, final MapFiles files, final MapFiles before) throws IOException {
    final Path mapFolder = files.folder().orElseThrow();
    final List<String> units = MapXml.unitTypes(game);
    for (final String nation : MapXml.nations(game)) {
      final Color color = files.nationColor(nation).orElse(Color.GRAY);
      for (final String unit : units) {
        final NationUnit nationUnit = new NationUnit(nation, unit);
        final Optional<BufferedImage> imported =
            Optional.ofNullable(files.nationUnitPictures().get(nationUnit));
        final Optional<UnitPicture> uploaded = Optional.ofNullable(files.unitPictures().get(unit));
        if (imported.isPresent()) {
          MapFolder.writeUnitPicture(mapFolder, nation, unit, imported.get());
        } else if (uploaded.isPresent()) {
          MapFolder.writeUnitPicture(mapFolder, nation, unit, uploaded.get().forNation(color));
        } else if (before.unitPictures().containsKey(unit)
            || before.nationUnitPictures().containsKey(nationUnit)) {
          MapFolder.restoreUnitPicture(mapFolder, nation, color, unit);
        }
      }
    }
  }

  /**
   * The notes file the game shows; for no notes none, which the game makes again, empty, from the
   * game file's notes.
   */
  private static void writeNotes(final Path file, final String notes) throws IOException {
    if (notes.isBlank()) {
      MapFolder.remove(file);
    } else {
      MapFolder.replace(file, written -> Files.writeString(written, notes));
    }
  }

  /** Flags and unit pictures for the nations and unit types that the game before did not have. */
  private static void writeNationPictures(final Game game, final MapFiles files, final Game before)
      throws IOException {
    final Path mapFolder = files.folder().orElseThrow();
    final List<String> units = MapXml.unitTypes(game);
    final List<String> newUnits =
        units.stream().filter(u -> !MapXml.unitTypes(before).contains(u)).toList();
    for (final String nation : MapXml.nations(game)) {
      final Color color = files.nationColor(nation).orElse(Color.GRAY);
      // a nation only renamed has its pictures, also those all nations share (units/<unit>.png)
      final boolean isNew =
          !MapXml.nations(before).contains(nation)
              && !files.renamedNations().containsKey(nation);
      if (isNew) {
        MapFolder.writeFlags(mapFolder, nation, color);
      }
      MapFolder.writeUnitPictures(mapFolder, nation, color, isNew ? units : newUnits);
    }
  }
}
