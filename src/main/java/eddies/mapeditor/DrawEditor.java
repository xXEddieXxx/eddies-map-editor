package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MapPicture.Surface;
import eddies.mapeditor.ReliefMaker.Look;
import eddies.mapeditor.ReliefMaker.Touch;
import java.awt.AWTEvent;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Graphics;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.HierarchyEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.io.Serial;
import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Random;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ButtonModel;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.border.EmptyBorder;
import javax.swing.text.DefaultFormatter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.map.data.elements.Game;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.WrapLayout;

/**
 * Draw: the map's land, sea and border lines painted on the map as in a paint program, in five
 * {@link Step}s, each what it paints ({@link Paint}: land and sea in step 1, borders in steps 2
 * and 3) with its own {@link Tool}s, each stroke one step into the picture, land with a
 * coast line where it meets sea ({@link MapProject#paintSurface}), borders snapped to the lines
 * near their ends ({@link BorderTools#drawSnapped}); then Make territories finds the areas,
 * as after Territories' Borders. The layer Terrain paints textures across
 * borders ({@link MapProject#paintTerrain}), which the relief shows. The layer Labels & pictures
 * places texts, stamps, pictures and rivers over the map ({@link Labels}, {@link MapProject#setLabels}), which the
 * relief shows too.
 */
@Slf4j
final class DrawEditor implements Editor {
  // the brush's width at first and at most, in the picture's pixels
  private static final int FIRST_SIZE = 40;
  private static final int SMALLEST = 4;
  private static final int BIGGEST = 1000;
  // the texture the terrain brush paints at first
  private static final String FIRST_TEXTURE = "Forest";
  // the textures' tiles in the terrain menu side by side
  private static final int TILE_COLUMNS = 4;
  // the chosen texture's tile on its button, as big as the map tools' glyphs
  private static final int ICON = Theme.MAP_TOOL_ICON;
  // a drawn line with more pixels at sea than a border's end at the coast has, for step 5
  private static final int SEA_LINE_PIXELS = 64;
  // the cells' preview is found on a grid of about so many pixels, so it follows each point fast
  private static final double PREVIEW_PIXELS = 500_000;
  // ends the reason a picture chosen as the reference was not taken
  private static final String UNCHANGED = " Nothing changed.";
  // how far, in the reference's pixels, a taken outline may leave its pixels' edges: their stairs
  // along a sloping border go, the country's shape stays
  private static final double STAIRS = 2.5;
  // Take from reference's widest gap: wider ones close a country's narrow parts too
  private static final int MOST_GAP = 12;
  // the farthest, in the map's pixels, a taken outline is moved onto a line beside it
  private static final int SNAP_MOST = 16;
  // how far beyond the lines' width a file's borders are laid onto lines near them
  private static final int GEO_REACH = 3;
  // how far a base map's or another map's territory takes pixels of none beside it, eg a coast
  private static final int TERRITORY_REACH = 4;
  private static final String NOT_FILLED = "! Not filled: the area is outside the map's picture.";

  private final MapProject project;
  private final MapView map;
  private final ReliefRemaker remakeRelief;
  private final Form page = new Form(480);
  private final JComponent scroll = SwingComponents.newJScrollPane(page);
  // rows above the map: what the step paints with (Land and Sea in step 1, the tools, Terrain or
  // Labels in step 4), and Shape's or Points' fields in a row of their own, as beside the tools
  // they would not fit a narrow map
  private final JPanel tools = new JPanel();
  private final Component paintGap = Box.createHorizontalStrut(Theme.GAP_XS);
  // hidden with the menu, so its room is the tools' when it is not there
  private final Component terrainGap = Box.createHorizontalStrut(Theme.GAP_M);
  // the step as a heading above its tools: its badge and title as in the panel, then in grey what
  // it does, so a look at the tools says which step is on
  private final JLabel stepBadge = new JLabel();
  private final JLabel stepHeading = new JLabel();
  private final JLabel stepDoes = Theme.newSecondaryLabel("");
  private final Map<Paint, JToggleButton> paintButtons = new EnumMap<>(Paint.class);
  private final Map<Tool, JToggleButton> toolButtons = new EnumMap<>(Tool.class);
  private final ButtonGroup paintGroup = new ButtonGroup();
  private final ButtonGroup toolGroup = new ButtonGroup();
  private Paint paint = Paint.LAND;
  private Tool tool = Tool.BRUSH;
  private Mode mode = Mode.PAINT;
  // the panel's steps; only the chosen one shows its controls
  private Step step = Step.LAND_AND_SEA;
  private final Map<Step, JToggleButton> stepButtons = new EnumMap<>(Step.class);
  private final ButtonGroup stepGroup = new ButtonGroup();
  // step 5's Done, on the window's button's model, so it is off while the window's is
  private final JButton doneStep = new JButton();
  // whether the map has land, by the files it was looked at in, as a step asks at every change
  private @Nullable MapFiles landLookedAt;
  private boolean hasLand;
  // whether lines cross the sea, for step 5's list, looked at once per change there
  private @Nullable MapFiles seaLookedAt;
  private boolean seaDivided;
  // the look step's two modes, above the map
  private final ButtonGroup looks = new ButtonGroup();
  private final JToggleButton terrainChoice = Theme.newStepTool("Terrain", Glyph.LAND);
  private final JToggleButton labelsChoice =
      Theme.newStepTool("Labels & pictures", Glyph.NAMES);
  // steps 2, 3 and 5 show the names Done takes over the map
  private final JCheckBox namesShown = new JCheckBox("Show on map", true);
  // Name territories above the map in steps 2 and 3: a click in an area asks its name
  private final JToggleButton namesTool = Theme.newStepTool("Names", Glyph.NAMES);
  // Join above the map in steps 2 and 3: an island or area made part of another territory
  private final JToggleButton joinTool = Theme.newStepTool("Join", Glyph.JOIN);
  // Join's first click, a point in the area to join, until the second click or Esc
  private Optional<Point> joining = Optional.empty();
  // in the pill after Join's first click on an area that is joined: parts it again
  private final JButton ownTerritory = new JButton("Own territory");
  // Enlarge in the panel of steps 1 and 2, as the tools' row is full with ten at 1280 px: an
  // island or a framed part made bigger or smaller
  private final JButton enlargeButton = new JButton("Enlarge a part…");
  // the frame clicked or dragged, until Apply or Cancel, and whether it holds no land and no line
  private Optional<Rectangle> enlargeFrame = Optional.empty();
  private boolean enlargeEmpty;
  private final JLabel enlargeScaleLabel = Theme.newSecondaryLabel("Scale %");
  private final JSpinner enlargeScale = new JSpinner(new SpinnerNumberModel(150, 50, 300, 10));
  private final JComboBox<Enlarge.Way> enlargeWay = new JComboBox<>(Enlarge.Way.values());
  private final JButton enlargeApply = new JButton("Apply");

  /** What Apply would make of the files, and their areas, which the check after it needs. */
  record Enlarged(MapFiles files, Enlarge request, Enlarge.Result made, DrawAreas before) {}

  // made in the background, one at a time; shown and applied only while the map and the choice
  // are still those it was made of
  private Optional<Enlarged> enlarged = Optional.empty();
  private boolean enlarging;
  // not final, as tests run it at once
  BiConsumer<Callable<Enlarged>, Consumer<Optional<Enlarged>>> enlargeInBackground =
      DrawEditor::inBackground;
  // the strokes that enlarged, with how: their check says so, and takes a territory that comes
  // new where the land or sea was too small to be one
  private final Map<MapProject.Stroke, Enlarge> enlargements = new WeakHashMap<>();
  // the territories listed before the list scrolls
  private static final int LISTED_ROWS = 8;
  // how much of the toolbar's tone its grey words have: the rest is the text's color
  // its name as typed, written when the field is left or on commit
  private Optional<JTextField> typedTerritory = Optional.empty();
  private String typedTerritoryWas = "";
  // the territories Done would make of the drawing, found in the background after each step while
  // a step shows them: those shown last, until newer ones are found
  private Optional<DrawAreas> areas = Optional.empty();
  private boolean findingAreas;
  // why they are not looked for; asked again when a step is chosen
  private Optional<String> noAreas = Optional.empty();
  // finds them, empty inside for no room; not final, as tests run it at once
  BiConsumer<Callable<Optional<DrawAreas>>, Consumer<Optional<Optional<DrawAreas>>>> findAreas =
      DrawEditor::inBackground;
  // a point in the area chosen, so the same area is known among those found next
  private Optional<Point> chosenArea = Optional.empty();
  // the panel's list of them, replaced in place, so areas just found take no typed name away
  private final JPanel territoryRows = new JPanel(new GridLayout(0, 1, 0, 0));
  private final JPanel territoryList = Theme.newCard(new BorderLayout());
  private final JScrollPane territoryScroll = new JScrollPane();
  // "TERRITORIES" and, at its right, how many and how many named
  private final JLabel territoryHeading = Theme.newCapsLabel("Territories");
  private final JLabel territoryTitle = Theme.newSecondaryLabel("");
  private final JLabel areasNote = Theme.newSecondaryLabel("");
  // rows beyond these are only counted, as each is a button
  private static final int MOST_ROWS = 1000;
  // the names the panel was filled with, so it is filled anew when they change
  private List<MapFiles.NameHint> namesListed = List.of();
  // the names that show on the map, of these areas or the names set, at this zoom
  private @Nullable Object placedOf;
  private double placedAt;
  private List<PlacedName> placed = List.of();
  // screen pixels kept free around a territory's name on the map
  private static final int NAME_GAP = 3;
  private final JButton terrainMenu = new JButton("Terrain ▾");
  // what the terrain brush paints; none takes terrain away
  private Optional<String> texture = Optional.of(FIRST_TEXTURE);
  // where terrain was painted whose relief is not made anew yet, eg as the map changed meanwhile
  private Optional<Rectangle> unremade = Optional.empty();
  // one remake at a time, as each copies the whole relief
  private boolean remaking;
  // Create relief is offered once after a remake failed
  private boolean offeredCreateRelief;
  private final Runnable createRelief;
  // step 4's relief card: the coast's look in the relief, Create relief's waves and strength,
  // and Create relief itself; the only place of the relief while drawing
  private final JComponent reliefCard = Theme.newCard(null);
  private final JLabel reliefLine =
      Theme.newSecondaryLabel(
          "<html><div style='width:"
              + Theme.htmlWidth(220)
              + "'>No relief yet: the game shows the coast, terrain and labels only in the"
              + " relief.</div></html>");
  private final JComponent addRow;
  // why Waves and Strength are off, below them
  private final JLabel coastWhy = Theme.newSecondaryLabel("");
  private final JComponent copyRow;
  private final JCheckBox waves = new JCheckBox("Waves along the coasts");
  private final JSpinner strength =
      Form.newNumber(Look.FIRST.strength(), 10, 100, s -> this.strengthPause.restart());
  // the band at the land's borders kept free of textures, and how much textures cover
  private final JSpinner band =
      Form.newNumber(0, Look.WIDEST_BAND, b -> this.strengthPause.restart());
  private final JSpinner cover = Form.newNumber(Look.COVER, 100, c -> this.strengthPause.restart());
  // while the coast row shows the map's look, which is no change of it
  private boolean showingCoast;
  // while the relief is made in the look chosen; one at a time
  private boolean makingCoast;
  // the strength is taken a moment after its last change, as each makes the whole relief
  private final Timer strengthPause = new Timer(700, e -> setCoast());
  // makes a relief in the background, then hands it on; not final, as tests end it when they say
  BiConsumer<Callable<BufferedImage>, Consumer<Optional<BufferedImage>>> makeInBackground =
      DrawEditor::inBackground;
  // the label or picture chosen on the map, by its number, and as its fields show it
  private Optional<Integer> chosen = Optional.empty();
  private Optional<Labels.Item> shown = Optional.empty();
  // what the next click on the map places; empty while a click chooses
  private Optional<Labels.Item> adding = Optional.empty();
  // the font a new text is written in: the one chosen last
  private Labels.Preset nextPreset = Labels.Preset.LARGE_LABEL;
  // the chosen text's words, written when the field is left or on commit
  private Optional<JTextArea> typed = Optional.empty();
  // the labels and pictures on the map, chosen and moved there while their layer is
  final MapCanvas.Overlay overlay = new LabelsOnMap();
  // the files the layer was made of, so it is made once per change
  private @Nullable MapFiles layerOf;
  private Labels.Layer layer = Labels.Layer.NONE;
  // a picture to trace, eg a real map, over the map's picture while Draw shows; its fields are
  // made once and follow the map, so a step does not take the focus from them
  private final JComponent referenceTop =
      new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_XS, Theme.GAP_XS));
  // the reference's line and what belongs to it, one card below the steps
  private final JPanel referenceCard = Theme.newCard(null);
  private final JComponent referenceButtons =
      new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_XS, Theme.GAP_XS));
  private final JComponent referenceNumbers =
      new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_XS, Theme.GAP_XS));
  private final JLabel referenceUnread =
      Theme.newSecondaryLabel("The reference picture is missing or does not read: load it again.");
  private final JCheckBox referenceShown = new JCheckBox("Show");
  private final JButton referenceRemove = new JButton("Remove");
  private final JButton referenceMoreFold = Theme.newFoldButton();
  private final JComponent referenceMore = new JPanel();
  private static final String REFERENCE_FOLD = "draw.reference";
  private final JToggleButton referenceMove = new JToggleButton("Move/scale");
  private final JButton referenceFit = new JButton("Fit to map");
  private final JSpinner seeThrough = new JSpinner(new SpinnerNumberModel(50, 10, 90, 10));
  private final JSpinner referenceX = new JSpinner(new SpinnerNumberModel(0, -99_999, 99_999, 10));
  private final JSpinner referenceY = new JSpinner(new SpinnerNumberModel(0, -99_999, 99_999, 10));
  private final JSpinner referenceScale =
      new JSpinner(
          new SpinnerNumberModel(100.0, Reference.SMALLEST_SCALE, Reference.BIGGEST_SCALE, 5.0));
  // Take from reference: areas of the reference picked by their color or a lasso, then taken
  private final JSpinner tolerance = new JSpinner(new SpinnerNumberModel(30, 0, 255, 5));
  private final JSpinner gaps =
      new JSpinner(new SpinnerNumberModel(MapPicture.PICK_GAP, 1, MOST_GAP, 1));
  private final JComponent takeTools =
      new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  private final List<Selection> selection = new ArrayList<>();
  final MapCanvas.Overlay selectionOverlay = new SelectionOnMap();
  // one area found at a time, as each reads a part of the reference
  private boolean selecting;
  // finds an area in the background; not final, as tests run it at once
  BiConsumer<Callable<Selection>, Consumer<Optional<Selection>>> pickInBackground =
      DrawEditor::inBackground;
  // says why nothing was selected or taken; not final, as tests read it
  Consumer<String> tell = text -> Dialogs.toast(page, text);
  // while the fields are set to the map's reference, which is no change of it
  private boolean settingReference;
  // whether the page lists the reference's fields, so it is laid out anew when that changes
  private boolean referenceListed;
  // See-through % with its title, in the status line
  private JComponent seeThroughPair = new JPanel();
  // the wheel's scaling, taken as one step a moment after its last turn
  private Optional<Reference> pendingReference = Optional.empty();
  private final Timer referencePause = new Timer(400, e -> takeReference());
  // the reference's picture, read once per file and time it was written
  private Optional<String> referenceReadAs = Optional.empty();
  private Optional<BufferedImage> referencePicture = Optional.empty();
  // why the file there was not read, eg no room in memory
  private Optional<String> referenceWhyNot = Optional.empty();
  // whether the page listed the picture as read, so it is laid out anew when that changes
  private boolean referencePictureListed;
  // while Draw has the map: from showing until its page hides, so a late step shows nothing
  private boolean hasMap;
  // reads a picture; not final, as tests count the reads
  Function<Path, Optional<BufferedImage>> readPicture = DrawEditor::readPicture;
  final MapCanvas.Overlay referenceOverlay = new ReferenceOnMap();
  private final JSpinner size =
      new JSpinner(new SpinnerNumberModel(FIRST_SIZE, SMALLEST, BIGGEST, 2));
  private final JLabel sizeLabel = Theme.newSecondaryLabel("Size");
  // as wide as Size and its field, there while they are not: the row is as wide with every tool,
  // so the tools keep their names and places whichever is chosen
  // Move borders' own: across the circle that moves along, about a grid's cell at first
  private final JSpinner moveSize =
      new JSpinner(new SpinnerNumberModel(150, SMALLEST, BIGGEST, 10));
  // the borders while they are dragged, on the areas the drag found
  private Optional<BorderPush.Live> dragging = Optional.empty();
  private @Nullable DrawAreas draggedOn;
  private Optional<Point> draggedFrom = Optional.empty();
  // a drag released while the areas are still looked for: pushed once they are found
  private record Waiting(MapFiles files, List<Point> path, Surface side, double reach) {}

  private Optional<Waiting> waiting = Optional.empty();
  // a push taken, until the areas found anew show that Done finds the same territories in it
  private record Checking(Object step, DrawAreas before) {}

  private Optional<Checking> checking = Optional.empty();
  // every press of a mouse button or key while Draw shows ends a check still waiting first, so a
  // stroke, a click in the panel or a key never makes a step on a push not checked: one place for
  // the map's tools, the overlays and the panel's buttons
  private final AWTEventListener beforeChange =
      e -> {
        if (checking.isPresent()
            && (e.getID() == MouseEvent.MOUSE_PRESSED || e.getID() == KeyEvent.KEY_PRESSED)) {
          concludeCheck();
        }
      };
  private static final long BEFORE_CHANGE = AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK;
  // each push's stroke with the areas before it, so its redo is checked again, also on a picture
  // drawn in place, whose undo and redo give the step a new value; weakly, as undo may
  // forget the step
  private final Map<MapProject.Stroke, DrawAreas> pushes = new WeakHashMap<>();
  // those of them that drew all borders anew, which is said otherwise when taken back
  private final Set<MapProject.Stroke> redraws = Collections.newSetFromMap(new WeakHashMap<>());
  // the push checked last, while it is the last stroke
  private @Nullable MapProject.Stroke checked;
  // Border's tools, shared with Territories: the eraser's width, the shape's fields
  private final BorderTools borders;
  // points whose cells become territories
  private final JSpinner cellSize = new JSpinner(new SpinnerNumberModel(150, 30, 1000, 10));
  private final JComponent pointTools =
      new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  private final JButton drawCells = new JButton("Draw these borders");
  // what Fill or Grid would draw, shown over the map first: nothing is in the map until Apply
  private Optional<Proposal> proposal = Optional.empty();
  private final JButton applyProposed = new JButton("Apply");
  // the points Fill proposes, made once per land, points, cell size and proposal
  private List<Object> proposedOf = List.of();
  private List<Point> proposed = List.of();
  // the grid's preview and count, made once per land and choice
  private List<Object> gridPreviewOf = List.of();
  private Optional<BufferedImage> gridPreview = Optional.empty();
  private Map<Surface, Long> gridCells = Map.of();
  private Optional<Integer> chosenPoint = Optional.empty();
  final MapCanvas.Overlay pointsOverlay = new PointsOnMap();
  // the cells' preview, made once per points and land
  private List<Point> previewOf = List.of();
  private Optional<BufferedImage> previewLand = Optional.empty();
  private Optional<BufferedImage> preview = Optional.empty();
  // one drawing of the cells at a time, as each reads the whole picture
  private boolean drawingCells;
  // the step Draw these borders made last, which drawing them again replaces while it is current
  // weakly, as a step holds a picture that undo may forget
  private WeakReference<Object> pointsStep = new WeakReference<>(null);
  // fits the countries of A base map in the background; not final, as tests run it at
  // once
  BiConsumer<Callable<GeoData.Drawing>, Consumer<Optional<GeoData.Drawing>>> fitInBackground =
      DrawEditor::inBackground;
  private boolean drawingGeo;
  // reads the part of another map's picture in the background; not final, as tests run it at once
  BiConsumer<Callable<MapFiles.TerritoryPicture>, Consumer<Optional<MapFiles.TerritoryPicture>>>
      copyInBackground = DrawEditor::inBackground;
  private boolean copying;
  final MapCanvas.Overlay namesOverlay = new NamesOnMap();
  // finds the cells' lines in the background; not final, as tests run it at once
  BiConsumer<Callable<PointCells.Borders>, Consumer<Optional<PointCells.Borders>>> findCells =
      DrawEditor::inBackground;
  // the coast's width and color, as the picture's lines when first painted
  private Optional<MapPicture.LineStyle> coast = Optional.empty();
  // a picture only in tiles is put together in the background before the brush paints into it
  private boolean preparing;
  private Optional<String> noPicture = Optional.empty();
  // the picture whose land is being found in the background
  private Optional<BufferedImage> findingLandOf = Optional.empty();
  // what waits for the picture and its land to be held, eg Done's Make territories
  private final List<Runnable> afterHolding = new ArrayList<>();
  private boolean closed;
  // the bytes Java may still take, and how a stroke without room is refused; not final for tests
  LongSupplier freeMemory = MapFiles::freeMemory;
  Consumer<String> refuse = text -> Dialogs.warn(page, "Not enough memory", text);
  // asks for a color, from the color now and the dialog's title; not final, as tests answer
  BiFunction<Color, String, Optional<Color>> askColor =
      (now, title) -> {
        final JColorChooser chooser = new JColorChooser(now);
        return Dialogs.ask(page, title, chooser, "Choose")
            ? Optional.of(chooser.getColor())
            : Optional.empty();
      };

  /** Makes the relief made here anew in a region in the background, as Make territories does. */
  interface ReliefRemaker {
    /**
     * @param taken runs once the relief is taken
     * @param dropped runs when the map changed meanwhile, so it was not taken
     * @param failed runs when it could not be made, eg as the relief's tiles do not read
     */
    void remake(Rectangle region, Runnable taken, Runnable dropped, Runnable failed);
  }

  /**
   * @param remakeRelief makes the relief made here anew where terrain was painted
   * @param createRelief opens Map look's Create relief
   * @param done the model of the window's Done, which makes the territories
   */
  DrawEditor(
      final MapProject project,
      final MapView map,
      final ReliefRemaker remakeRelief,
      final Runnable createRelief,
      final ButtonModel done) {
    this.project = project;
    this.map = map;
    this.remakeRelief = remakeRelief;
    this.createRelief = createRelief;
    borders =
        new BorderTools(
            page, project, map, () -> project.getFiles().picture().map(this::lineStyle), this::paint);
    // steps 2 and 3 each work on their side: sea never joins land by the eraser, no line of one
    // runs on over the other
    borders.eraseOnly(() -> Optional.of(stepSide()));
    borders.redrawBy(this::redrawBorders);
    doneStep.setModel(done);
    doneStep.setText("Done: make territories");
    Theme.setPrimaryButtonStyle(doneStep);
    // while Done looks for the territories itself, the memory is left to it
    doneStep.addChangeListener(e -> followAreas());
    doneStep.setToolTipText("The areas between coasts and lines become territories; Draw closes");
    buildTools();
    buildSteps();
    buildReference();
    territoryRows.setOpaque(false);
    territoryList.setBorder(
        BorderFactory.createEmptyBorder(
            Theme.GAP_XS, Theme.GAP_XS, Theme.GAP_XS, Theme.GAP_XS));
    referenceCard.setLayout(new BoxLayout(referenceCard, BoxLayout.Y_AXIS));
    // the steps as a stepper: beside the chosen step's content a thin line in its color, painted
    // with the page's margin, under its rows
    page.setBorder(
        new EmptyBorder(Theme.GAP_L, Theme.GAP_L, Theme.GAP_L, Theme.GAP_L) {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void paintBorder(
              final Component c,
              final Graphics g,
              final int x,
              final int y,
              final int width,
              final int height) {
            paintStepLine((Graphics2D) g);
          }
        });
    territoryScroll.setBorder(BorderFactory.createEmptyBorder());
    territoryScroll.setOpaque(false);
    territoryScroll.getViewport().setOpaque(false);
    // above the map beside Labels & pictures, which they belong to
    addRow = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    addRow.setBorder(BorderFactory.createEmptyBorder(0, Theme.GAP_S, 0, 0));
    addRow.setOpaque(false);
    addRow.add(
        Theme.newAddButton("Add text", "Then click on the map where it goes", this::startText));
    addRow.add(
        Theme.newAddButton(
            "Add picture…",
            "A picture copied into draw/pictures; then click where it goes",
            this::addPicture));
    final JButton stamp =
        Theme.newAddButton(
            "Add stamp ▾", "A symbol, eg a city; then click where it goes", () -> {});
    stamp.addActionListener(e -> stampsMenu().show(stamp, 0, stamp.getHeight()));
    addRow.add(stamp);
    addRow.add(
        Theme.newAddButton(
            "Add river",
            "Look only, Done does not see it; then drag it on the map or click its points",
            this::startRiver));
    addRow.setVisible(false);
    tools.add(addRow);
    final JButton copy = new JButton("Copy labels from another map…");
    Theme.setTertiaryButtonStyle(copy);
    copy.setToolTipText("Its labels, stamps, pictures and rivers, scaled to this map's size");
    copy.addActionListener(e -> copyLabels());
    copyRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    copyRow.setOpaque(false);
    copyRow.add(copy);
    buildReliefCard();
    namesShown.setOpaque(false);
    namesShown.setToolTipText("The names Done gives the areas, over the map");
    namesShown.addActionListener(e -> paint());
    followReferencePicture();
    // drawing mode's frame around the map, until close
    map.startDrawing();
    fillPage();
    // A base map's countries read ahead, so its dialog opens at once
    inBackground(GeoData::builtIn, read -> {});
    // another tool took the map: the wheel's last scaling is taken, but shows no more
    scroll.addHierarchyListener(
        e -> {
          if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) {
            return;
          }
          if (scroll.isShowing() && !closed) {
            Toolkit.getDefaultToolkit().addAWTEventListener(beforeChange, BEFORE_CHANGE);
          } else {
            Toolkit.getDefaultToolkit().removeAWTEventListener(beforeChange);
            hasMap = false;
            takeReference();
          }
        });
    final Runnable follow = Panels.whenShown(scroll, this::followMap);
    // a page in no window follows at once: once closed it is in none for good
    project.onChange(
        () -> {
          if (!closed) {
            follow.run();
          }
        });
  }

  /** Drawing mode ended: the map no longer has this Draw, which then follows no change. */
  void close() {
    closed = true;
    map.endDrawing();
    Toolkit.getDefaultToolkit().removeAWTEventListener(beforeChange);
    areas = Optional.empty();
    placedOf = null;
    draggedOn = null;
    dragging = Optional.empty();
  }

  /**
   * The reference picture's status line, its name, Show, see-through and Remove, and behind ▸ More
   * its place, Move/scale, Fit and Load…; made once, laid out by {@link #fillReference}.
   */
  private void buildReference() {
    referenceTop.setOpaque(false);
    referenceShown.setOpaque(false);
    referenceShown.setToolTipText("Show the reference picture over the map");
    referenceShown.addActionListener(
        e -> {
          changeReference(
              r ->
                  new Reference(
                      r.x(), r.y(), r.scale(), r.opacity(), referenceShown.isSelected()));
          if (!referenceShown.isSelected() && (mode == Mode.REFERENCE || mode == Mode.TAKE)) {
            stopMovingReference();
          }
        });
    referenceMove.setToolTipText("Drag on the map to move it, turn the wheel to scale it");
    referenceMove.addActionListener(
        e -> {
          commit();
          mode = referenceMove.isSelected() ? Mode.REFERENCE : stepMode();
          showing();
        });
    buildTakeTools();
    final JButton fit = referenceFit;
    fit.setToolTipText("Scaled to fit the map, in its middle");
    fit.addActionListener(
        e ->
            referencePicture
                .ifPresent(
                    p ->
                        changeReference(
                            r -> r.fittedTo(project.getFiles().size(), sizeOf(p)))));
    Theme.setTertiaryButtonStyle(referenceRemove);
    referenceRemove.setToolTipText("The map no longer shows it; Undo brings it back");
    referenceRemove.addActionListener(e -> removeReference());
    referenceButtons.setOpaque(false);
    for (final JComponent each : List.of(referenceMove, fit, newLoadButton())) {
      referenceButtons.add(each);
    }
    referenceNumbers.setOpaque(false);
    referenceScale.setEditor(new JSpinner.NumberEditor(referenceScale, "0.##"));
    referenceX.setEditor(new JSpinner.NumberEditor(referenceX, "#"));
    referenceY.setEditor(new JSpinner.NumberEditor(referenceY, "#"));
    seeThroughPair =
        addReferenceNumber(
            "See-through %",
            seeThrough,
            r -> v -> new Reference(r.x(), r.y(), r.scale(), 100 - v.intValue(), r.shown()));
    referenceNumbers.remove(seeThroughPair);
    // the status line's: the number, then "%", its words in the tool tip, so the line fits
    seeThroughPair.remove(0);
    seeThroughPair.add(Theme.newSecondaryLabel("%"));
    seeThrough.setToolTipText("See-through: how much of the map shows through the reference");
    addReferenceNumber(
        "X",
        referenceX,
        r -> v -> new Reference(v.intValue(), r.y(), r.scale(), r.opacity(), r.shown()));
    addReferenceNumber(
        "Y",
        referenceY,
        r -> v -> new Reference(r.x(), v.intValue(), r.scale(), r.opacity(), r.shown()));
    addReferenceNumber(
        "Scale %",
        referenceScale,
        r -> v -> new Reference(r.x(), r.y(), v.doubleValue(), r.opacity(), r.shown()));
    referenceUnread.setForeground(Theme.getDangerColor());
    buildReferenceMore();
    referencePause.setRepeats(false);
  }

  private JComponent addReferenceNumber(
      final String label,
      final JSpinner number,
      final Function<Reference, Function<Number, Reference>> changed) {
    final JLabel title = Theme.newSecondaryLabel(label);
    title.setLabelFor(number);
    number.getAccessibleContext().setAccessibleName("Reference picture " + label);
    number.addChangeListener(
        e -> {
          if (!settingReference) {
            changeReference(r -> changed.apply(r).apply((Number) number.getValue()));
          }
        });
    final JPanel pair = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    pair.setOpaque(false);
    pair.add(title);
    pair.add(number);
    referenceNumbers.add(pair);
    return pair;
  }

  private JButton newLoadButton() {
    final JButton load = new JButton("Load…");
    load.setToolTipText("A picture to trace, eg a real map; copied into draw/");
    load.addActionListener(e -> chooseReference());
    return load;
  }

  /**
   * The status line, "Reference: reference.png · Show · See-through % · Remove" and ▸ More with
   * the rest, or "Reference: none · Load…" without one.
   */
  private void fillReference() {
    referenceTop.removeAll();
    final JLabel title =
        new JLabel(
            "Reference: "
                + (referenceListed
                    ? project
                        .getFolder()
                        .flatMap(Reference::file)
                        .map(f -> f.getFileName().toString())
                        .orElse("missing")
                    : "none"));
    referenceTop.add(
        Help.with(
            title,
            "A picture shown see-through over the sheet while you draw, eg a real map to trace"
                + " coasts and borders from. Only Draw shows it: it is never part of the map's"
                + " picture, the relief or what the game reads."));
    referenceCard.removeAll();
    referenceCard.add(referenceTop);
    // a step's gap above the card, which closes the stepper
    final JPanel below = new JPanel(new BorderLayout());
    below.setOpaque(false);
    below.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_M, 0, 0, 0));
    below.add(referenceCard);
    page.row(below);
    if (!referenceListed) {
      referenceTop.add(newLoadButton());
      return;
    }
    referenceTop.add(referenceShown);
    referenceTop.add(seeThroughPair);
    referenceTop.add(referenceRemove);
    referenceTop.add(referenceMoreFold);
    referencePictureListed = referencePicture.isPresent();
    if (!referencePictureListed) {
      referenceUnread.setText(
          "<html>"
              + SearchList.escape(
                  referenceWhyNot.orElse(
                      "The reference picture is missing or does not read: load it again."))
              + "</html>");
      referenceCard.add(referenceUnread);
    }
    referenceCard.add(referenceMore);
    for (final Component part : referenceCard.getComponents()) {
      ((JComponent) part).setAlignmentX(Component.LEFT_ALIGNMENT);
    }
  }

  // ▸ More at the end of the status line, its rows below it
  private void buildReferenceMore() {
    referenceMore.setLayout(new BoxLayout(referenceMore, BoxLayout.Y_AXIS));
    referenceMore.setOpaque(false);
    for (final JComponent each : List.of(referenceButtons, referenceNumbers)) {
      each.setAlignmentX(Component.LEFT_ALIGNMENT);
      referenceMore.add(each);
    }
    referenceMoreFold.setToolTipText("Move/scale, its place, Fit to map, Load…");
    final Runnable show =
        () -> {
          final boolean open = Folds.isOpen(REFERENCE_FOLD);
          Theme.showFold(referenceMoreFold, "More", open);
          referenceMore.setVisible(open);
          page.revalidate();
          page.repaint();
        };
    referenceMoreFold.addActionListener(
        e -> {
          Folds.toggle(REFERENCE_FOLD);
          show.run();
        });
    show.run();
  }

  /** The map's reference picture's place and look, map.properties' {@value Reference#KEY}. */
  Optional<Reference> reference() {
    return Reference.of(project.getFiles().properties());
  }

  /**
   * The reference's picture in draw/ read anew when its file changed, if Java's memory has room
   * for it; then the page laid out anew if that changed what it lists. Only on open, when Draw
   * shows and after a step, as it asks the disk.
   */
  private void followReferencePicture() {
    final Optional<Path> file = project.getFolder().flatMap(Reference::file);
    final Optional<String> key = file.map(DrawEditor::fileKey);
    if (!key.equals(referenceReadAs)) {
      referenceReadAs = key;
      // the old picture goes first, so it is not counted against the memory left
      referencePicture = Optional.empty();
      map.hideReference();
      referenceWhyNot = file.flatMap(f -> whyNotRead(f, freeMemory.getAsLong()));
      referencePicture =
          referenceWhyNot.isPresent() ? Optional.empty() : file.flatMap(readPicture);
    }
    if (reference().isPresent() != referenceListed
        || referencePicture.isPresent() != referencePictureListed) {
      fillPage();
    }
  }

  /** A file by its path, time written and size, so a new one of the same name is read again. */
  private static String fileKey(final Path file) {
    try {
      return file + "@" + Files.getLastModifiedTime(file) + "@" + Files.size(file);
    } catch (final IOException e) {
      return file.toString();
    }
  }

  /**
   * Why the picture is not read: it is no picture, or Java's memory has no room for it, by its
   * size read without the pixels; empty when it may be read.
   */
  static Optional<String> whyNotRead(final Path file, final long freeBytes) {
    final String name = file.getFileName().toString();
    try (ImageInputStream in = ImageIO.createImageInputStream(file.toFile())) {
      final Iterator<ImageReader> readers =
          in == null ? Collections.emptyIterator() : ImageIO.getImageReaders(in);
      if (!readers.hasNext()) {
        return Optional.of(name + " does not read as a png, gif or jpg picture.");
      }
      final ImageReader reader = readers.next();
      try {
        reader.setInput(in);
        final long missing =
            MapFiles.memoryMissing(
                (long) reader.getWidth(0) * reader.getHeight(0), freeBytes);
        return missing == 0
            ? Optional.empty()
            : Optional.of(
                name
                    + " is too big for the memory left: about "
                    + (missing + 999_999) / 1_000_000
                    + " MB are missing. Make it smaller, or close other programs and open the"
                    + " map again.");
      } finally {
        reader.dispose();
      }
    } catch (final IOException e) {
      return Optional.of(name + " does not read as a png, gif or jpg picture.");
    }
  }

  private static Optional<BufferedImage> readPicture(final Path file) {
    try {
      return Optional.ofNullable(ImageIO.read(file.toFile()));
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  private static Dimension sizeOf(final BufferedImage picture) {
    return new Dimension(picture.getWidth(), picture.getHeight());
  }

  /** The fields as the map's reference, or the wheel's not taken yet, has them. */
  private void showReferenceFields() {
    final Optional<Reference> now = pendingReference.or(this::reference);
    if (now.isEmpty()) {
      return;
    }
    settingReference = true;
    referenceShown.setSelected(now.get().shown());
    seeThrough.setValue(Math.clamp(100 - now.get().opacity(), 10, 90));
    referenceX.setValue(now.get().x());
    referenceY.setValue(now.get().y());
    referenceScale.setValue(now.get().scale());
    settingReference = false;
    final boolean read = referencePicture.isPresent();
    referenceMove.setEnabled(read && now.get().shown());
    referenceFit.setEnabled(read);
  }

  /** The reference over the map's picture while it is shown and reads, else none. */
  private void showReferenceOnMap() {
    final Optional<Reference> now = pendingReference.or(this::reference);
    final Optional<BufferedImage> picture = referencePicture;
    if (hasMap && now.isPresent() && now.get().shown() && picture.isPresent()) {
      map.showReference(
          new MapCanvas.Reference(
              picture.get(), now.get().at(sizeOf(picture.get())), now.get().opacity() / 100f));
    } else {
      map.hideReference();
    }
  }

  /** The reference changed as one step, the wheel's scaling not taken yet first. */
  private void changeReference(final UnaryOperator<Reference> change) {
    if (settingReference) {
      return;
    }
    takeReference();
    reference().ifPresent(r -> setReference(change.apply(r)));
  }

  private void setReference(final Reference to) {
    project.editFiles(f -> f.withProperty(Reference.KEY, to.text()));
    showReferenceFields();
    showReferenceOnMap();
  }

  /** The wheel's scaling as one step, now rather than after the pause. */
  private void takeReference() {
    referencePause.stop();
    if (pendingReference.isPresent()) {
      final Reference taken = pendingReference.get();
      pendingReference = Optional.empty();
      setReference(taken);
    }
  }

  private void removeReference() {
    takeReference();
    if (mode == Mode.REFERENCE || mode == Mode.TAKE) {
      stopMovingReference();
    }
    project.editFiles(f -> f.withProperty(Reference.KEY, ""));
    fillPage();
    showReferenceOnMap();
  }

  private void stopMovingReference() {
    takeReference();
    mode = stepMode();
    stop();
    showChoices();
  }

  /** What the map does in the step chosen when no other mode is on: the step's paint or look. */
  // step 4's Terrain or Labels & pictures, chosen last, which a mode ended there goes back to
  private Mode lookMode = Mode.TERRAIN;

  private Mode stepMode() {
    return step == Step.LOOK ? lookMode : Mode.PAINT;
  }

  /** Load…: a picture chosen and taken as the reference, else why not. */
  private void chooseReference() {
    if (project.getFolder().isEmpty()) {
      Dialogs.toast(page, "! Save the map first: the picture goes into its folder");
      return;
    }
    MapMakerWindow.chooseFileToOpen(
            page,
            "Choose a picture to trace",
            MapFolder.chooserStart(project.getFolder(), "draw"),
            "png",
            "gif",
            "jpg",
            "jpeg")
        .ifPresent(
            file ->
                loadReference(file)
                    .ifPresent(why -> Dialogs.warn(page, "Reference picture", why)));
  }

  /**
   * The picture copied into draw/ as the reference at once, outside undo, a reference of another
   * kind there removed; fitted to the map as one step. A picture that does not read changes
   * nothing.
   *
   * @return why it was not taken
   */
  Optional<String> loadReference(final Path file) {
    final Optional<Path> folder = project.getFolder();
    if (folder.isEmpty()) {
      return Optional.of("Save the map first: the picture goes into its folder.");
    }
    final String name = file.getFileName().toString();
    final String kind = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
    final Optional<String> whyNot = whyNotRead(file, freeMemory.getAsLong());
    if (whyNot.isPresent()) {
      return whyNot.map(why -> why + UNCHANGED);
    }
    final Optional<BufferedImage> picture =
        Reference.KINDS.contains(kind) ? readPicture.apply(file) : Optional.empty();
    if (picture.isEmpty()) {
      return Optional.of(name + " does not read as a png, gif or jpg picture." + UNCHANGED);
    }
    try {
      final Path target = folder.get().resolve(Reference.FILE + "." + kind);
      MapFolder.copyInto(file, target);
      // the picture read is the copy's: not read a second time
      referenceReadAs = Optional.of(fileKey(target));
      referencePicture = picture;
      referenceWhyNot = Optional.empty();
      for (final String other : Reference.KINDS) {
        if (!other.equals(kind)) {
          MapFolder.remove(folder.get().resolve(Reference.FILE + "." + other));
        }
      }
    } catch (final IOException e) {
      return Optional.of("Could not copy " + name + ".\n" + e.getMessage());
    }
    takeReference();
    final Reference first = reference().orElse(Reference.FIRST);
    setReference(
        new Reference(first.x(), first.y(), first.scale(), first.opacity(), true)
            .fittedTo(project.getFiles().size(), sizeOf(picture.get())));
    fillPage();
    return Optional.empty();
  }

  /** The banner's Tolerance and Take as: Land, Borders, Both, then Clear. */
  private void buildTakeTools() {
    takeTools.setOpaque(false);
    final JLabel title = Theme.newSecondaryLabel("Tolerance");
    title.setLabelFor(tolerance);
    tolerance.setToolTipText(
        "How far a pixel's color may differ from the one clicked, 0 to 255 per channel; lower it"
            + " when a click takes the neighbours too");
    tolerance.getAccessibleContext().setAccessibleName("Tolerance");
    ((DefaultFormatter)
            ((JSpinner.DefaultEditor) tolerance.getEditor()).getTextField().getFormatter())
        .setCommitsOnValidEdit(true);
    takeTools.add(title);
    takeTools.add(tolerance);
    takeTools.add(Box.createHorizontalStrut(Theme.GAP_S));
    final JLabel gapsTitle = Theme.newSecondaryLabel("Gaps");
    gapsTitle.setLabelFor(gaps);
    gaps.setToolTipText(
        "A line left open by up to about this many px still counts as closed; raise it when a"
            + " click runs through a gap into the neighbours or the sea");
    gaps.getAccessibleContext().setAccessibleName("Gaps");
    ((DefaultFormatter) ((JSpinner.DefaultEditor) gaps.getEditor()).getTextField().getFormatter())
        .setCommitsOnValidEdit(true);
    takeTools.add(gapsTitle);
    takeTools.add(gaps);
    takeTools.add(Box.createHorizontalStrut(Theme.GAP_S));
    takeTools.add(Theme.newSecondaryLabel("Take as:"));
    takeTools.add(
        takeButton(
            "Land",
            "Take as land",
            "Paints the selection as land, with its coast",
            this::takeAsLand));
    takeTools.add(
        takeButton(
            "Borders",
            "Take as borders",
            "Draws the selection's outlines as border lines",
            this::takeAsBorders));
    takeTools.add(
        takeButton(
            "Both",
            "Take as both",
            "Land first, then its outlines as border lines",
            this::takeAsBoth));
    final JButton clear =
        takeButton("Clear", "Clear the selection", "Selects nothing", this::clearSelection);
    Theme.setTertiaryButtonStyle(clear);
    takeTools.add(clear);
  }

  private static JButton takeButton(
      final String text, final String name, final String tip, final Runnable action) {
    final JButton button = new JButton(text);
    button.setToolTipText(tip);
    button.getAccessibleContext().setAccessibleName(name);
    button.addActionListener(e -> action.run());
    return button;
  }

  /** Take from reference, eg for a test: clicks and lassos on the map select areas. */
  void startTaking() {
    commit();
    mode = Mode.TAKE;
    showing();
  }

  /**
   * A click or lasso on the map while taking from the reference: a lasso selects the area inside
   * it; a click the reference's area of the clicked color, found in the background and selected
   * only if the reference is still the same; Shift adds it to the selection.
   */
  void picked(final MapCanvas.Pick pick) {
    if (!pick.isClick()) {
      final Path2D lasso = new Path2D.Float(Path2D.WIND_NON_ZERO);
      lasso.moveTo(pick.points().getFirst().x, pick.points().getFirst().y);
      pick.points().forEach(p -> lasso.lineTo(p.x, p.y));
      lasso.closePath();
      final Area area = new Area(lasso);
      if (area.isEmpty()) {
        tell.accept("! Not selected: the lasso has no area inside it.");
        return;
      }
      select(new Selection(area, MapPicture.outlinesOf(area, 0.5), 0), pick);
      return;
    }
    final Optional<Reference> now = reference();
    final Optional<BufferedImage> picture = referencePicture;
    if (now.isEmpty() || picture.isEmpty() || !now.get().shown()) {
      tell.accept("! Show the reference picture first.");
      return;
    }
    final Point onMap = pick.points().getFirst();
    final double scale = now.get().scale() / 100;
    final Point seed =
        new Point(
            (int) Math.floor((onMap.x + 0.5 - now.get().x()) / scale),
            (int) Math.floor((onMap.y + 0.5 - now.get().y()) / scale));
    final int w = picture.get().getWidth();
    final int h = picture.get().getHeight();
    if (seed.x < 0 || seed.y < 0 || seed.x >= w || seed.y >= h) {
      tell.accept("! Click on the reference picture.");
      return;
    }
    if (selecting) {
      tell.accept("! Still selecting the last click: try again in a moment.");
      return;
    }
    // more than half the picture is its background, eg the sea, not a country
    final long most = (long) w * h / 2;
    final int within = (Integer) tolerance.getValue();
    final int gap = (Integer) gaps.getValue();
    selecting = true;
    map.showProgress("Selecting…");
    pickInBackground.accept(
        () -> selectionOf(picture.get(), now.get(), seed, within, gap, most),
        found -> {
          selecting = false;
          map.endProgress();
          if (mode != Mode.TAKE || !hasMap) {
            // stopped, or Draw hidden, meanwhile: nothing to select into
            return;
          }
          if (found.isEmpty()) {
            tell.accept("! Not selected: the area could not be found.");
          } else if (!reference().equals(now) || referencePicture.orElse(null) != picture.get()) {
            tell.accept("! Not selected: the reference changed meanwhile. Click again.");
          } else if (found.get().pixels() > most) {
            tell.accept(
                "! Not selected: that color covers most of the reference, eg its sea, or the"
                    + " click ran through a gap in a line. Raise Gaps, lower Tolerance, or drag"
                    + " around the area.");
          } else if (found.get().outlines().isEmpty()) {
            tell.accept("! Click inside an area, not on its line or in a narrow gap.");
          } else {
            select(found.get(), pick);
          }
        });
  }

  /**
   * The reference's area at the seed ({@link MapPicture#pickedArea}) in the map's pixels: its
   * outlines through the reference's place and scale, without the stairs of its pixels but
   * following it to about a pixel of the map; none when it is not found or has more pixels than
   * most.
   */
  static Selection selectionOf(
      final BufferedImage picture,
      final Reference at,
      final Point seed,
      final int tolerance,
      final int gap,
      final long most) {
    final Optional<MapPicture.Picked> picked =
        MapPicture.pickedArea(picture, seed, tolerance, gap, most);
    final long pixels = picked.map(MapPicture.Picked::pixels).orElse(0L);
    if (picked.isEmpty() || pixels > most) {
      return new Selection(new Area(), List.of(), pixels);
    }
    final double scale = at.scale() / 100;
    final List<List<Point>> outlines =
        MapPicture.outlinesOf(picked.get().area(), Math.max(STAIRS, 1 / scale)).stream()
            .map(
                ring ->
                    ring.stream()
                        .map(
                            p ->
                                new Point(
                                    (int) Math.round(at.x() + p.x * scale),
                                    (int) Math.round(at.y() + p.y * scale)))
                        .toList())
            .toList();
    final Path2D area = new Path2D.Float(Path2D.WIND_EVEN_ODD);
    for (final List<Point> ring : outlines) {
      area.moveTo(ring.getFirst().x, ring.getFirst().y);
      ring.forEach(p -> area.lineTo(p.x, p.y));
      area.closePath();
    }
    return new Selection(new Area(area), outlines, pixels);
  }

  private void select(final Selection found, final MapCanvas.Pick pick) {
    if (!pick.adds()) {
      selection.clear();
    }
    selection.add(found);
    map.repaint();
  }

  /** The areas selected, in the map's pixels, eg for a test. */
  List<Area> selected() {
    return selection.stream().map(s -> new Area(s.area())).toList();
  }

  void clearSelection() {
    selection.clear();
    map.repaint();
  }

  /**
   * Take as land: the selection painted as land with its coast, as one step; its outlines laid
   * onto lines near them first ({@link #snappedOutlines}), so no strip of sea is left beside a
   * country taken before.
   *
   * @return false when refused or not agreed to, said why
   */
  boolean takeAsLand() {
    final Optional<List<List<Point>>> outlines = snappedOutlines();
    if (outlines.isEmpty()) {
      return false;
    }
    final Area all = new Area();
    for (final List<Point> ring : outlines.get()) {
      final Polygon outline = new Polygon();
      ring.forEach(p -> outline.addPoint(p.x, p.y));
      all.add(new Area(outline));
    }
    return filled(all, Surface.LAND);
  }

  /**
   * Take as borders: the selection's outlines, laid onto lines near them ({@link
   * #snappedOutlines}), drawn as closed border lines in the picture's line style, all as one
   * step, so Done's Make territories finds them; outlines too small for lines this wide are left
   * out.
   */
  void takeAsBorders() {
    snappedOutlines().ifPresent(outlines -> drawOutlines(outlines, "the selection is"));
  }

  /**
   * The closed rings drawn as border lines in the picture's line style, as one step; rings too
   * small for lines this wide are left out, and all too small or off the picture said in a toast
   * about what they are, eg "the selection is".
   *
   * @return whether they were drawn
   */
  private boolean drawOutlines(final List<List<Point>> outlines, final String whatIs) {
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    final MapPicture.LineStyle style = lineStyle(picture);
    // smaller, its lines would fill it, and Make territories would find no area inside
    final int smallest = 3 * style.width();
    final List<MapProject.BorderLine> lines = new ArrayList<>();
    final Rectangle bounds = new Rectangle(-1, -1);
    for (final List<Point> ring : outlines) {
      final Polygon outline = new Polygon();
      ring.forEach(p -> outline.addPoint(p.x, p.y));
      final Rectangle box = outline.getBounds();
      if (box.width >= smallest && box.height >= smallest) {
        final List<Point> closed = new ArrayList<>(ring);
        closed.add(ring.getFirst());
        lines.add(new MapProject.BorderLine(List.copyOf(closed), style.width(), style.color()));
        bounds.add(box);
      }
    }
    if (lines.isEmpty()) {
      tell.accept("! Not drawn: " + whatIs + " too small for lines this wide.");
      return false;
    }
    if (!new Rectangle(picture.getWidth(), picture.getHeight()).intersects(bounds)) {
      tell.accept("! Not drawn: " + whatIs + " outside the map's picture.");
      return false;
    }
    bounds.grow(style.width(), style.width());
    final Optional<String> noRoom =
        project.getFiles().whyNoRoomForFill(bounds, freeMemory.getAsLong());
    if (noRoom.isPresent()) {
      refuse.accept(noRoom.get());
      return false;
    }
    final boolean[] drawn = new boolean[1];
    map.whileWaiting(() -> drawn[0] = project.drawBorders(lines));
    return drawn[0];
  }

  /**
   * The selection's outlines with each pixel along them moved onto a line of the picture, or of
   * an outline before it, within reach ({@link MapPicture#snappedToLines}): two countries' edges
   * found apart, eg on an anti-aliased border, a pixel or two off, then lie on one line instead of
   * leaving a sliver between them that Make territories would take for a territory. Reach is the
   * lines' width and two and a half of the reference's pixels. Empty, said why, without a
   * selection or a picture to take it into.
   */
  private Optional<List<List<Point>>> snappedOutlines() {
    if (selection.isEmpty()) {
      tell.accept("! Select an area first: click a country in the reference.");
      return Optional.empty();
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      tell.accept("! " + noPicture.orElse("The map's picture is not ready yet: try again."));
      return Optional.empty();
    }
    return Optional.of(
        snapped(
            picture.get(),
            selection.stream().flatMap(each -> each.outlines().stream()).toList(),
            reference().map(r -> r.scale() / 100).orElse(1.0)));
  }

  /**
   * The rings laid onto the picture's lines near them, and onto each other ({@link
   * MapPicture#snappedToLines}): within the lines' width and two and a half of the source's
   * pixels, which the scale makes this map's.
   */
  private List<List<Point>> snapped(
      final BufferedImage picture, final List<List<Point>> rings, final double scale) {
    final int reach =
        Math.min(
            SNAP_MOST, lineStyle(picture).width() + (int) Math.ceil(2.5 * Math.max(1, scale)));
    final List<List<List<Point>>> outlines = new ArrayList<>();
    // about 0.2 to 0.3 s for 20 countries of 3000 px each on 4000 x 3000: under the wait cursor
    map.whileWaiting(() -> outlines.add(MapPicture.snappedToLines(picture, rings, reach)));
    return outlines.getFirst();
  }

  /** Take as both: land, then its outlines as borders; two steps, which undo one by one. */
  void takeAsBoth() {
    // refused or not agreed to, eg drawing in place: no borders either
    if (takeAsLand()) {
      takeAsBorders();
    }
  }

  /** An area selected in the reference, in the map's pixels, and its pixels of the color. */
  record Selection(Area area, List<List<Point>> outlines, long pixels) {
    Selection {
      area = new Area(area);
      outlines = List.copyOf(outlines);
    }

    @Override
    public Area area() {
      return new Area(area);
    }
  }

  /** The names and the chosen area over the map; the names while Show on map is ticked. */
  private void showNameHints() {
    map.hideOverlay();
    map.showOverlay(namesOverlay);
  }

  // Show on map is in steps 2, 3 and 5 only; the others show the names always
  private boolean namesOnMap() {
    return namesShown.isSelected() || step == Step.LAND_AND_SEA || step == Step.LOOK;
  }

  /**
   * Over the map the names of the named areas, small, inside them (before areas are found the names
   * set where they are), never in the map's picture; the chosen area and, while naming, the one
   * under the mouse in the accent, see-through. While naming a click opens a name field there.
   */
  private final class NamesOnMap implements MapCanvas.Overlay {
    private Optional<Integer> hovered = Optional.empty();

    @Override
    public void paint(
        final Graphics2D g,
        final Rectangle region,
        final Optional<Integer> dragged,
        final Point by) {
      final double scale = g.getTransform().getScaleX();
      if (showsAreas()) {
        // every area of a territory, eg an island joined to it
        Stream.of(
                chosenArea(),
                mode == Mode.JOIN ? joinedFrom() : Optional.<DrawAreas.Area>empty(),
                hovered
                    .filter(h -> mode == Mode.NAMES || mode == Mode.JOIN)
                    .flatMap(
                        h ->
                            areas
                                .filter(a -> h <= a.areas().size())
                                .map(a -> a.areas().get(h - 1))))
            .flatMap(Optional::stream)
            .flatMap(area -> areas.orElseThrow().parts(area).stream())
            .map(area -> area.shown().number())
            .distinct()
            .forEach(number -> highlight(g, number, scale));
      }
      if (namesOnMap()) {
        paintNames(g, region, scale);
      }
      if (mode == Mode.ENLARGE) {
        enlargeRequest()
            .ifPresent(request -> request.paint(g, enlargedNow().map(Enlarged::made)));
      }
    }

    private void highlight(final Graphics2D g, final int number, final double scale) {
      areas
          .filter(a -> number <= a.found().territories().size())
          .map(a -> a.found().territories().get(number - 1).outlines())
          .ifPresent(
              outlines -> {
                final Color accent = Theme.getAccentColor();
                g.setStroke(new BasicStroke((float) (2 / scale)));
                for (final java.awt.Polygon outline : outlines) {
                  g.setColor(
                      new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 0x50));
                  g.fill(outline);
                  g.setColor(accent);
                  g.draw(outline);
                }
              });
    }

    /** The names that show at this zoom, in the region. */
    private void paintNames(final Graphics2D g, final Rectangle region, final double scale) {
      g.setFont(g.getFont().deriveFont(Font.PLAIN, (float) (11 / scale)));
      final float halo = (float) (1 / scale);
      for (final PlacedName each : placedNames(g.getFontMetrics(), scale)) {
        if (each.box().intersects(region)) {
          g.setColor(Color.WHITE);
          g.drawString(each.name(), each.x() + halo, each.y() + halo);
          g.setColor(Color.BLACK);
          g.drawString(each.name(), each.x(), each.y());
        }
      }
    }

    @Override
    public Optional<Integer> itemAt(final Point onMap) {
      return Optional.empty();
    }

    @Override
    public void clicked(final Point onMap) {
      if (mode == Mode.NAMES) {
        // a click on the map takes no focus: the name typed is taken first
        commit();
        nameAt(onMap);
      } else if (mode == Mode.JOIN) {
        commit();
        joinAt(onMap);
      }
    }

    @Override
    public void hovered(final Point onMap) {
      if (mode == Mode.NAMES || mode == Mode.JOIN) {
        final Optional<Integer> now =
            areas
                .filter(a -> a.isOf(project.getFiles()))
                .flatMap(a -> a.at(onMap))
                .filter(a -> a.shown().surface() == stepSide())
                .map(a -> a.shown().number());
        if (!now.equals(hovered)) {
          hovered = now;
          map.repaint();
        }
      }
    }

    @Override
    public void moved(final int item, final Point by) {
      // names are set by a click
    }

    @Override
    public Optional<Integer> chosen() {
      return Optional.empty();
    }

    @Override
    public void remove(final int item) {
      // an empty name removes one
    }
  }

  /**
   * The names that show at the zoom, worked out once per areas and zoom, as every part of the map
   * is painted apart: a territory's once, the biggest territories first, none over another nor
   * much bigger than its area ({@link PlacedName#place}).
   */
  List<PlacedName> placedNames(final FontMetrics metrics, final double scale) {
    final Object of = areas.isPresent() ? areas.get() : project.getFiles().nameHints();
    if (placedOf == of && placedAt == scale) {
      return placed;
    }
    placedOf = of;
    placedAt = scale;
    final List<PlacedName.Wanted> wanted = new ArrayList<>();
    areas.ifPresentOrElse(
        found ->
            found
                .toName()
                .forEach(
                    a ->
                        wanted.add(
                            new PlacedName.Wanted(
                                a.shown().name(),
                                a.at().x,
                                a.at().y,
                                found.found().territories().get(a.shown().number() - 1).outlines()
                                    .stream()
                                    .map(outline -> (Rectangle2D) outline.getBounds())
                                    .reduce(Rectangle2D::createUnion)))),
        () -> {
          // a name once, as areas joined under it are one territory
          final Set<String> seen = new HashSet<>();
          project.getFiles().nameHints().stream()
              .filter(h -> seen.add(h.surface() + " " + h.name()))
              .forEach(
                  h ->
                      wanted.add(
                          new PlacedName.Wanted(h.name(), h.at().x, h.at().y, Optional.empty())));
        });
    placed =
        PlacedName.place(wanted, metrics, (float) (NAME_GAP / scale), (float) (1 / scale));
    return placed;
  }

  /** Name territories: a click in an area asks its name there, in steps 2 and 3. */
  void chooseNames() {
    commit();
    dropProposal();
    mode = Mode.NAMES;
    showing();
  }

  /**
   * Join: a click on an island or area, then on the territory it shall belong to, in steps 2 and
   * 3. Done makes one territory of areas of one side that carry one name.
   */
  void chooseJoin() {
    commit();
    dropProposal();
    mode = Mode.JOIN;
    joining = Optional.empty();
    showing();
  }

  // the area of Join's first click, as found last
  private Optional<DrawAreas.Area> joinedFrom() {
    return joining
        .flatMap(at -> areas.flatMap(a -> a.at(at)))
        .filter(a -> a.shown().surface() == stepSide());
  }

  /**
   * Join's click: the first chooses the area to join, the second the territory it becomes part
   * of; if only the first has a name, the second becomes part of it instead, and if neither has
   * one, the second is asked its name first. Land and sea stay apart.
   */
  void joinAt(final Point onMap) {
    final Optional<DrawAreas.Area> area =
        areas.filter(a -> a.isOf(project.getFiles())).flatMap(a -> a.at(onMap));
    final Optional<DrawAreas.Area> from = joinedFrom();
    final boolean land = stepSide() == Surface.LAND;
    if (namedThoughSmall(onMap, area)) {
      return;
    }
    if (area.isEmpty()) {
      tell.accept(
          areas.isPresent() && findingAreas
              ? "! Still finding the territories: click again in a moment."
              : "! Click inside a territory, not on a line.");
    } else if (area.get().shown().surface() != stepSide()) {
      tell.accept(
          from.isPresent()
              ? "! Land and sea stay apart: click a "
                  + (land ? "territory" : "sea zone")
                  + " for it to belong to."
              : land
                  ? "! That is a sea zone: join sea zones in step 3."
                  : "! That is land: join territories in step 2.");
    } else if (from.isEmpty()) {
      joining = Optional.of(area.get().at());
      paint();
    } else if (area.get().first() == from.get().first()) {
      tell.accept(
          area.get().equals(from.get())
              ? "! Click another " + (land ? "territory" : "sea zone") + ", the one it belongs to."
              : "! They are one " + (land ? "territory" : "sea zone") + " already.");
    } else if (area.get().numbered() && !from.get().numbered()) {
      // only the one clicked first has a name: the other becomes part of it, no name to ask
      join(area.get(), from.get(), from.get().shown().name());
    } else if (area.get().numbered()) {
      askJoinName.accept(from.get(), area.get());
    } else {
      join(from.get(), area.get(), area.get().shown().name());
    }
  }

  // asks the name of a territory without one that an area is joined to; tests answer it
  BiConsumer<DrawAreas.Area, DrawAreas.Area> askJoinName =
      (from, to) -> showNameField(to, name -> join(from, to, name), () -> {});

  /**
   * The area made part of the other's territory, one step: it carries the other's name, which
   * the other gets in the same step if it had none. Only the area itself: what was joined to it
   * keeps the name it had.
   */
  void join(final DrawAreas.Area from, final DrawAreas.Area to, final String named) {
    final String name = named.strip();
    final Optional<String> why = to.numbered() ? whyNotName(to, name) : Optional.empty();
    if (name.isEmpty() || why.isPresent()) {
      tell.accept(
          "! Not joined: " + why.orElse("the territory it belongs to needs a name") + ".");
      return;
    }
    final List<MapFiles.NameHint> hints = new ArrayList<>(project.getFiles().nameHints());
    hints.removeAll(naming(from));
    if (to.numbered()) {
      hints.removeAll(naming(to));
      hints.add(new MapFiles.NameHint(name, to.at(), to.shown().surface()));
    }
    hints.add(new MapFiles.NameHint(name, from.at(), from.shown().surface()));
    joining = Optional.empty();
    project.editFiles(f -> f.withNameHints(hints));
    tell.accept("✓ Joined to " + name + ": Done makes one territory of them.");
    paint();
  }

  /**
   * Join's Own territory: the area clicked first is no part of its territory any more, one step.
   * It loses the shared name and is unnamed, as the editor has no better one for it.
   */
  void partJoined() {
    joinedFrom()
        .ifPresent(
            from -> {
              final List<MapFiles.NameHint> hints =
                  new ArrayList<>(project.getFiles().nameHints());
              hints.removeAll(naming(from));
              joining = Optional.empty();
              project.editFiles(f -> f.withNameHints(hints));
              tell.accept(
                  "✓ No part of " + from.shown().name() + " any more: name it with Names.");
              paint();
            });
  }

  // what steps 2 and 3 divide: the land, then the sea
  private Surface stepSide() {
    return step == Step.SEA_ZONES ? Surface.SEA : Surface.LAND;
  }

  /** The area clicked named: its name asked there; an area of the other side is said to wait. */
  void nameAt(final Point onMap) {
    final Optional<DrawAreas.Area> area =
        areas.filter(a -> a.isOf(project.getFiles())).flatMap(a -> a.at(onMap));
    if (namedThoughSmall(onMap, area)) {
      return;
    }
    if (area.isEmpty()) {
      tell.accept(
          areas.isPresent() && findingAreas
              ? "! Still finding the territories: click again in a moment."
              : "! Click inside a territory, not on a line.");
    } else if (area.get().shown().surface() != stepSide()) {
      tell.accept(
          stepSide() == Surface.LAND
              ? "! That is a sea zone: name sea zones in step 3."
              : "! That is land: name territories in step 2.");
    } else {
      askAreaName.accept(area.get());
    }
  }

  /**
   * Step 2's click inside land too small to be found as an area, eg an islet, which is no
   * territory, and step 3's inside such water, eg a small lake: it gets a name point, one step,
   * as what has a name is a territory or sea zone however small ({@link MapFiles#known}).
   *
   * @param found the area at the click in the areas of the map as it is, if any
   * @return whether the click was such a one, also when the place is too small even so, which is
   *     said
   */
  private boolean namedThoughSmall(final Point onMap, final Optional<DrawAreas.Area> found) {
    final MapFiles files = project.getFiles();
    final Surface side = stepSide();
    final boolean land = side == Surface.LAND;
    if (areas.filter(a -> a.isOf(files)).isEmpty()
        || found.filter(a -> a.shown().surface() == side).isPresent()
        || files.picture().filter(p -> !MapPicture.isBorderAt(p, onMap)).isEmpty()
        || files.land()
            .filter(mask -> (mask.getRaster().getSample(onMap.x, onMap.y, 0) != 0) == land)
            .isEmpty()
        // a small piece a line cuts off a sea is no lake: its name would keep nothing
        || (!land && !files.isLake(onMap))) {
      return false;
    }
    final String kind = land ? "territory" : "sea zone";
    if (!MapPicture.hasRoomAt(files.picture().get(), onMap)) {
      // the search keeps no speck: a name point there would name nothing
      tell.accept(
          "! Too small to be a " + kind + ": paint the " + (land ? "island" : "lake") + " bigger.");
      return true;
    }
    final String name =
        project.freeName(
            land ? "Island" : "Lake",
            files.nameHints().stream().map(MapFiles.NameHint::name).toList());
    final List<MapFiles.NameHint> hints = new ArrayList<>(files.nameHints());
    hints.add(new MapFiles.NameHint(name, onMap, side));
    // Join begins anew with it: what was clicked before would else join it
    joining = Optional.empty();
    project.editFiles(f -> f.withNameHints(hints));
    tell.accept("✓ " + name + " is a " + kind + " now: click it again to name or join it.");
    paint();
    return true;
  }

  // shows the area's name field on the map; not final, as tests type into it
  Consumer<DrawAreas.Area> askAreaName = this::showNameField;

  /**
   * The area chosen, marked and brought into view, with a small field at it for its name: Enter
   * takes the name, an empty one removes it, and goes on to the next unnamed area in reading
   * order; Esc closes it. A name another area or the map has is refused as typed.
   */
  private void showNameField(final DrawAreas.Area area) {
    showNameField(
        area,
        name -> nameArea(area, name),
        () ->
            nextUnnamed(area)
                .ifPresent(next -> SwingUtilities.invokeLater(() -> askAreaName.accept(next))));
  }

  // the field with what takes the name typed, and what follows after Enter
  private void showNameField(
      final DrawAreas.Area area, final Consumer<String> take, final Runnable then) {
    chooseArea(area.shown().number());
    final String before = area.numbered() ? "" : nameNow(area);
    map.askNameAt(
        area.at(),
        before,
        typed -> whyNotName(area, typed),
        typed -> {
          take.accept(typed);
          then.run();
        },
        typed -> {
          if (typed.strip().equals(before)) {
            return;
          }
          // closed by a click beside it: what was typed is said, not dropped silently
          whyNotName(area, typed)
              .ifPresentOrElse(
                  why -> tell.accept("! Not named \"" + typed.strip() + "\": " + why + "."),
                  () -> take.accept(typed));
        });
  }

  /** Why the name cannot be the area's: another area or the map has it; empty for none. */
  Optional<String> whyNotName(final DrawAreas.Area area, final String typed) {
    final String name = typed.strip();
    if (name.isEmpty()) {
      return Optional.empty();
    }
    if (RedrawDialog.plain(name).isEmpty() || !RedrawDialog.plain(name).equals(name)) {
      return Optional.of("A name may not hold : < or ( or start with them");
    }
    // the map's name points now, not the areas found last, which may be older; its own are
    // those of every area of its territory
    final List<MapFiles.NameHint> own =
        partsOf(area).stream().flatMap(part -> naming(part).stream()).toList();
    final boolean set =
        project.getFiles().nameHints().stream()
            .anyMatch(h -> !own.contains(h) && h.name().equalsIgnoreCase(name));
    return set || !project.isFreeName(name)
        ? Optional.of("Another territory has that name")
        : Optional.empty();
  }

  /**
   * The area's territory named, one step: a name point deep inside each of its areas, as Done's
   * would be, in place of those that named them; an empty name takes them away.
   */
  void nameArea(final DrawAreas.Area area, final String typed) {
    final String name = typed.strip();
    final List<MapFiles.NameHint> hints = new ArrayList<>(project.getFiles().nameHints());
    for (final DrawAreas.Area part : partsOf(area)) {
      hints.removeAll(naming(part));
      if (!name.isEmpty()) {
        hints.add(new MapFiles.NameHint(name, part.at(), part.shown().surface()));
      }
    }
    if (!hints.equals(project.getFiles().nameHints())) {
      project.editFiles(f -> f.withNameHints(hints));
    }
  }

  // every area of the area's territory: itself unless areas are joined
  private List<DrawAreas.Area> partsOf(final DrawAreas.Area area) {
    return areas
        .filter(a -> a.areas().contains(area))
        .map(a -> a.parts(area))
        .orElse(List.of(area));
  }

  /** The next area of its side without a name, in reading order; empty after the last. */
  Optional<DrawAreas.Area> nextUnnamed(final DrawAreas.Area after) {
    return areas.flatMap(
        found -> {
          final List<DrawAreas.Area> listed =
              found.listed().stream()
                  .map(n -> found.areas().get(n - 1))
                  .filter(a -> a.shown().surface() == after.shown().surface())
                  .toList();
          final int at = listed.indexOf(after);
          return listed.stream().skip(at + 1L).filter(DrawAreas.Area::numbered).findFirst();
        });
  }

  /**
   * Steps 2 and 3's territories of the step's side: those Done would make, a row each ({@link
   * #fillTerritoryRows}), Show on map and the chosen one's name, each change one step.
   */
  private void fillTerritories(final Surface side) {
    namesListed = project.getFiles().nameHints();
    fillTerritoryRows();
    final JPanel show = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    show.setOpaque(false);
    show.add(namesShown);
    final JPanel heading = new JPanel(new BorderLayout());
    heading.setOpaque(false);
    heading.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_S, 0, 0, 0));
    heading.add(territoryHeading, BorderLayout.WEST);
    heading.add(territoryTitle, BorderLayout.EAST);
    page.row(heading).row(areasNote).row(territoryList).row(show);
    chosenArea().ifPresent(area -> page.field("Name", territoryNameField(nameNow(area))));
  }

  /** The name of the territory chosen, written when the field is left or on commit. */
  private JTextField territoryNameField(final String name) {
    final JTextField words = new JTextField(name, 16);
    words.getAccessibleContext().setAccessibleName("Territory name");
    words.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            commit();
          }
        });
    words.addActionListener(e -> commit());
    typedTerritory = Optional.of(words);
    typedTerritoryWas = name;
    return words;
  }

  /** The name points that name the area now, though the areas may have been found before them. */
  private List<MapFiles.NameHint> naming(final DrawAreas.Area area) {
    return project.getFiles().nameHints().stream()
        .filter(h -> h.surface() == area.shown().surface())
        .filter(h -> areas.flatMap(a -> a.at(h.at())).filter(area::equals).isPresent())
        .toList();
  }

  /** The area's name now: its first name point's, else as found. */
  private String nameNow(final DrawAreas.Area area) {
    return naming(area).stream()
        .findFirst()
        .map(MapFiles.NameHint::name)
        .filter(n -> area.hint().filter(h -> h.name().equals(n)).isEmpty())
        .orElse(area.shown().name());
  }

  /** The area chosen, as found last. */
  private Optional<DrawAreas.Area> chosenArea() {
    return chosenArea
        .flatMap(at -> areas.flatMap(a -> a.at(at)))
        .filter(a -> a.shown().surface() == stepSide());
  }

  /**
   * The list of the step's side, in place: a row per area in reading order with its name and share
   * of the map, a name that is only a number in grey; scrolling after a few.
   */
  private void fillTerritoryRows() {
    final Surface side = stepSide();
    final boolean land = side == Surface.LAND;
    final Optional<DrawAreas.Area> chosenOne = chosenArea();
    // made only for the rows listed, as a map may have thousands
    final List<Supplier<JToggleButton>> rows = new ArrayList<>();
    // those still to name first, as found, then the named from A to Z
    final List<DrawAreas.Area> listed =
        areas.stream()
            .flatMap(found -> found.listed().stream().map(n -> found.areas().get(n - 1)))
            .filter(a -> a.shown().surface() == side)
            .sorted(
                Comparator.comparing((DrawAreas.Area a) -> !a.numbered())
                    .thenComparing(
                        a -> a.numbered() ? "" : a.shown().name(), String.CASE_INSENSITIVE_ORDER))
            .toList();
    for (final DrawAreas.Area area : listed) {
      final int number = area.shown().number();
      // a territory of several areas, eg with an island joined, is one row
      final int parts = areas.orElseThrow().parts(area).size();
      final String size =
          (parts > 1 ? " · " + parts + " areas" : "")
              + share(areas.orElseThrow().pixels(area));
      rows.add(
          () -> {
            // its name at the left, its share of the map at the right, in grey
            final JToggleButton row = new JToggleButton(area.shown().name());
            row.getAccessibleContext().setAccessibleName(area.shown().name() + size);
            row.setHorizontalAlignment(JToggleButton.LEFT);
            Theme.setBorderlessButtonStyle(row);
            // the panel's body size; as high as its name, before the share is laid into it, as a
            // button that holds a part no longer measures its own text
            row.setFont(row.getFont().deriveFont(row.getFont().getSize2D() + 1));
            final Dimension plain = row.getPreferredSize();
            final JLabel part = Theme.newSecondaryLabel(size.replaceFirst("^ · ", ""));
            part.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, Theme.GAP_S));
            row.setLayout(new BorderLayout());
            row.add(part, BorderLayout.EAST);
            row.setPreferredSize(
                new Dimension(
                    plain.width + part.getPreferredSize().width + Theme.GAP_M, plain.height));
            if (area.numbered()) {
              row.setForeground(Theme.getSecondaryTextColor());
            }
            row.setSelected(chosenOne.filter(c -> c.first() == area.first()).isPresent());
            row.addActionListener(e -> chooseArea(number));
            return row;
          });
    }
    territoryRows.removeAll();
    rows.stream().limit(MOST_ROWS).map(Supplier::get).forEach(territoryRows::add);
    if (rows.size() > MOST_ROWS) {
      territoryRows.add(
          Theme.newSecondaryLabel("and " + (rows.size() - MOST_ROWS) + " more on the map"));
    }
    territoryHeading.setText(land ? "Territories" : "Sea zones");
    territoryTitle.setText(
        areas.map(a -> a.count(side) + " · " + a.named(side) + " named").orElse("being found…"));
    // the whole line for screen readers and tests
    territoryTitle
        .getAccessibleContext()
        .setAccessibleName((land ? "Territories: " : "Sea zones: ") + territoryTitle.getText());
    areasNote.setText(noAreas.orElse(""));
    areasNote.setVisible(noAreas.isPresent());
    territoryList.removeAll();
    if (rows.size() > LISTED_ROWS) {
      // so the steps after this one stay in view; the same view, so it stays where it is scrolled
      if (territoryScroll.getViewport().getView() != territoryRows) {
        territoryScroll.setViewportView(territoryRows);
      }
      final int rowHeight = territoryRows.getComponent(0).getPreferredSize().height;
      territoryScroll.getVerticalScrollBar().setUnitIncrement(rowHeight);
      territoryScroll.setPreferredSize(
          new Dimension(territoryRows.getPreferredSize().width, LISTED_ROWS * rowHeight));
      territoryList.add(territoryScroll);
    } else {
      territoryList.add(territoryRows);
    }
    Theme.setBodyFont(territoryList);
    territoryList.setVisible(!rows.isEmpty());
    territoryList.revalidate();
    territoryList.repaint();
  }

  // a share under 1 % says nothing, so only bigger ones show
  private String share(final int pixels) {
    final Dimension sheet = project.getFiles().size();
    final double share = 100.0 * pixels / Math.max(1, (double) sheet.width * sheet.height);
    return share < 1 ? "" : " · " + Math.round(share) + " %";
  }

  /**
   * Looks for the territories Done would make ({@link DrawAreas}) in the background while a step
   * shows them, one search at a time; those of a state the map left meanwhile are dropped, as a big
   * picture is painted in place while it is read, and the state now is searched. The map does not
   * change by it.
   */
  private void followAreas() {
    showAreas();
    final MapFiles files = project.getFiles();
    if (!(showsAreas() || checking.isPresent())
        || closed
        || !hasMap
        || findingAreas
        || drawingGeo
        || copying
        || noAreas.isPresent()
        || !doneStep.isEnabled()
        || files.picture().isEmpty()
        || files.land().isEmpty()
        || areas.filter(a -> a.isOf(files)).isPresent()) {
      return;
    }
    findingAreas = true;
    final MapPicture.LineStyle style = lineStyle(files.picture().get());
    final Optional<DrawAreas> before = areas;
    findAreas.accept(
        () ->
            MapFiles.refusedAfterCollecting(
                        free -> MapFiles.whyNoRoomForAreas(files.size(), free), freeMemory)
                    .isPresent()
                ? Optional.empty()
                : Optional.of(DrawAreas.of(project, files, before)),
        found -> {
          findingAreas = false;
          if (closed) {
            return;
          }
          if (project.getFiles() == files) {
            areas = found.flatMap(a -> a);
            if (areas.isEmpty()) {
              noAreas =
                  Optional.of(
                      found.isPresent()
                          ? "Too big to show every territory now: Done finds them."
                          : "Not every territory can be shown now: Done finds them.");
            }
            areasFound();
          }
          checkPush();
          moveWaiting();
          followAreas();
        });
  }

  // the reach of Move borders: half its Size
  private double moveReach() {
    return (Integer) moveSize.getValue() / 2.0;
  }

  /** Chooses how far around the mouse Move borders moves them, eg for a test. */
  void chooseMoveSize(final int across) {
    moveSize.setValue(across);
  }

  /** The map set to Move borders; what a drag does, for the banner. */
  private void armMove() {
    dragging = Optional.empty();
    map.push(this::bordersMoved, (Integer) moveSize.getValue() / 2, this::paintMoving);
  }

  /** The borders as the drag so far moves them; nothing until the areas are the map's. */
  private void paintMoving(final Graphics2D g, final List<Point> path) {
    final MapFiles files = project.getFiles();
    final Optional<DrawAreas> found = areas.filter(a -> a.isOf(files));
    if (found.isEmpty()) {
      return;
    }
    final Point from = path.getFirst();
    if (dragging.isEmpty()
        || draggedOn != found.get()
        || !draggedFrom.equals(Optional.of(from))
        || !dragging.get().goesOnWith(path)) {
      dragging =
          Optional.of(
              new BorderPush.Live(found.get(), files.land().orElseThrow(), stepSide(), moveReach()));
      draggedOn = found.get();
      draggedFrom = Optional.of(from);
    }
    // about as wide as the lines, two pixels of the screen at least, so it reads zoomed out
    dragging
        .get()
        .paint(g, path, Math.max(lineStyle(files.picture().orElseThrow()).width(), 2 / map.zoom()));
  }

  /**
   * A drag of Move borders released: the borders within the reach pushed along it
   * ({@link BorderPush}), one step. It needs the areas of the map as it is: while they are looked
   * for it waits for them; why nothing moved is said.
   */
  void bordersMoved(final List<Point> path) {
    dragging = Optional.empty();
    moveBorders(path, stepSide(), moveReach());
  }

  private void moveBorders(final List<Point> path, final Surface side, final double reach) {
    // a drag on the map takes no focus: what is typed is taken first, as the step fills the page
    commit();
    final MapFiles files = project.getFiles();
    final Optional<DrawAreas> found = areas.filter(a -> a.isOf(files));
    if (found.isEmpty()) {
      if (waiting.isPresent()) {
        tell.accept("! Not moved: the borders moved before are not done yet. Drag again.");
      } else if (noAreas.isPresent()) {
        tell.accept("! Not moved: there is not enough memory to find the borders.");
      } else {
        waiting = Optional.of(new Waiting(files, List.copyOf(path), side, reach));
        followAreas();
      }
      return;
    }
    final MapPicture.LineStyle style = lineStyle(files.picture().orElseThrow());
    final Rectangle box =
        BorderPush.boxOf(path, reach, style, new Rectangle(files.size()));
    // what the push's rasters take, and the picture's copy when it is not drawn into in place;
    // garbage, eg of the areas searched, counts only until collected
    final Dimension sheet = files.size();
    final long needed =
        (long) BorderPush.BYTES_PER_PIXEL * box.width * box.height
            + (files.drawsInPlace() ? 0 : 4L * sheet.width * sheet.height);
    if (MapFiles.refusedAfterCollecting(
            free -> free < needed ? Optional.of("") : Optional.empty(), freeMemory)
        .isPresent()) {
      tell.accept(
          "! Not moved: not enough memory for a push this big. Choose a smaller Size or drag less"
              + " far.");
      return;
    }
    map.whileWaiting(
        () -> {
          final BorderPush.Result result =
              BorderPush.of(found.get(), files, side, path, reach, style);
          result
              .push()
              .ifPresentOrElse(
                  push -> {
                    project.moveBorders(push);
                    pushes.put(project.drawnStrokes().getLast(), found.get());
                    startCheck();
                  },
                  () -> tell.accept(result.whyNot()));
        });
  }

  /**
   * The push checked once the areas of its step are found, as Done finds them: each side with as
   * many territories, and every name that is no number still there; else the step is taken back
   * and forgotten, and the areas before show again. Another step meanwhile ends the check.
   */
  private void checkPush() {
    if (checking.isEmpty()) {
      return;
    }
    final Checking check = checking.get();
    if (project.currentStep() != check.step()) {
      endCheck();
      // an undo of it says nothing: what was there before is there again
      if (!check.before().isOf(project.getFiles())) {
        tell.accept("! The moved borders were not checked: the map changed meanwhile.");
      }
      return;
    }
    final Optional<DrawAreas> now = areas.filter(a -> a.isOf(project.getFiles()));
    if (now.isEmpty() && noAreas.isEmpty()) {
      return;
    }
    endCheck();
    checked = lastStroke();
    final Optional<Enlarge> enlargedBy = Optional.ofNullable(enlargements.get(checked));
    final boolean enlargement = enlargedBy.isPresent();
    final Optional<String> lost =
        now.isEmpty() ? Optional.of("") : lost(check.before(), now.get(), enlargedBy);
    if (lost.isPresent()) {
      areas = Optional.of(check.before());
      project.takeBack(check.step());
      final boolean redrawn = redraws.contains(checked);
      tell.accept(
          (enlargement ? "! Not enlarged: " : redrawn ? "! Not redrawn: " : "! Not moved: ")
              + (lost.get().isEmpty() ? "the territories could not be found anew." : lost.get())
              + (enlargement
                  ? " Choose a scale nearer 100 %."
                  : redrawn ? " Choose thinner lines." : " Push less far."));
    }
  }

  /**
   * The pill's All: every border line of the step's side drawn anew in the color and width chosen
   * ({@link BorderTools#redrawAll}), one step, then checked as a push of Move borders is, as wide
   * lines may swallow a small territory. The relief stays: it is made of the land, the terrain
   * and the labels, and only in a lake inside a land of the picture, where a sea zone border
   * keeps its old look until Create relief.
   */
  private void redrawBorders(final Surface side) {
    commit();
    final MapFiles files = project.getFiles();
    if (files.picture().isEmpty() || files.land().isEmpty()) {
      tell.accept("! " + noPicture.orElse("The map's picture is not ready yet: try again."));
      return;
    }
    final Optional<DrawAreas> known = areas;
    if (known.filter(a -> a.isOf(files)).isEmpty()
        && MapFiles.refusedAfterCollecting(
                free -> MapFiles.whyNoRoomForAreas(files.size(), free), freeMemory)
            .isPresent()) {
      tell.accept("! Not redrawn: there is not enough memory to find the borders.");
      return;
    }
    final AtomicReference<DrawAreas> before = new AtomicReference<>();
    borders.redrawAll(
        () -> {
          before.set(DrawAreas.of(project, files, known));
          return BorderPush.Ground.of(before.get(), files.land().get(), side);
        },
        parts -> {
          if (closed) {
            return;
          }
          project.redrawDrawnBorders(parts);
          final MapProject.Stroke stroke = project.drawnStrokes().getLast();
          pushes.put(stroke, before.get());
          redraws.add(stroke);
          startCheck();
          // step 1 shows no areas: they are looked for while the check waits for them
          followAreas();
          paint();
        });
  }

  /** The current step checked, as a push or its redo. */
  private void startCheck() {
    final Object step = project.currentStep();
    checking = Optional.of(new Checking(step, pushes.get(lastStroke())));
    map.showProgress(
        enlargements.containsKey(lastStroke())
            ? "Checking the enlarged part…"
            : redraws.contains(lastStroke())
                ? "Checking the redrawn borders…"
                : "Checking the moved borders…");
    checkPush();
  }

  private @Nullable MapProject.Stroke lastStroke() {
    final List<MapProject.Stroke> strokes = project.drawnStrokes();
    return strokes.isEmpty() ? null : strokes.getLast();
  }

  /** A redo of a push, eg after it was undone, is checked again. */
  private void checkRedonePush() {
    final MapProject.Stroke last = lastStroke();
    if (last != checked) {
      checked = null;
    }
    if (checking.isEmpty() && checked == null && last != null && pushes.containsKey(last)) {
      startCheck();
    }
  }

  /**
   * A check still waiting for its search ends now: the search on the Swing thread under the wait
   * cursor, so save, undo, Done and the next stroke never take a push not checked.
   */
  private void concludeCheck() {
    if (checking.isEmpty() || project.currentStep() != checking.get().step()) {
      checkPush();
      return;
    }
    final MapFiles files = project.getFiles();
    if (areas.filter(a -> a.isOf(files)).isEmpty() && noAreas.isEmpty()) {
      if (MapFiles.refusedAfterCollecting(
              free -> MapFiles.whyNoRoomForAreas(files.size(), free), freeMemory)
          .isPresent()) {
        noAreas = Optional.of("Not every territory can be shown now: Done finds them.");
      } else {
        map.whileWaiting(() -> areas = Optional.of(DrawAreas.of(project, files, areas)));
        areasFound();
      }
    }
    checkPush();
  }

  private void endCheck() {
    checking = Optional.empty();
    map.endProgress();
  }

  /**
   * Why Done would no longer find the territories of before: one lost, cut in two or gone. A part
   * enlarged may gain one where none was, as the land or sea there was too small to be one, eg an
   * islet, with the name set in it: where the new area's middle was before, there was no area or
   * that of the other side around it. A part of a territory cut off was that territory's.
   */
  private static Optional<String> lost(
      final DrawAreas before, final DrawAreas now, final Optional<Enlarge> enlarged) {
    final List<DrawAreas.Area> gained =
        enlarged
            .map(
                by ->
                    now.areas().stream()
                        .filter(
                            a ->
                                before
                                    .at(by.source(a.at()))
                                    .filter(was -> was.shown().surface() == a.shown().surface())
                                    .isEmpty())
                        .toList())
            .orElse(List.of());
    final Map<String, Long> names = names(before);
    names(now).forEach((name, count) -> names.merge(name, -count, Long::sum));
    gained.stream()
        .filter(a -> !a.numbered())
        .forEach(a -> names.merge(a.shown().name(), 1L, Long::sum));
    final Optional<String> missing =
        names.entrySet().stream().filter(e -> e.getValue() > 0).map(Map.Entry::getKey).findFirst();
    if (missing.isPresent()) {
      return Optional.of(missing.get() + " would be lost.");
    }
    for (final Surface side : Surface.values()) {
      final long kept =
          now.count(side)
              - gained.stream().filter(a -> a.shown().surface() == side && a.listed()).count();
      if (kept > before.count(side)) {
        return Optional.of("a territory would be cut in two.");
      }
      if (kept < before.count(side)) {
        return Optional.of("a territory would get too small.");
      }
    }
    return names.values().stream().anyMatch(n -> n != 0)
        ? Optional.of("a territory would get another name.")
        : Optional.empty();
  }

  // the names that are no numbers, which a reading order may give anew, with how often each is
  private static Map<String, Long> names(final DrawAreas areas) {
    return areas.areas().stream()
        .filter(a -> !a.numbered())
        .collect(Collectors.groupingBy(a -> a.shown().name(), HashMap::new, Collectors.counting()));
  }

  private void buildEnlarge() {
    enlargeButton.setToolTipText(
        "Click an island or drag a frame around a part of the map, then choose how big it gets."
            + " The map around it gives way.");
    enlargeButton.addActionListener(e -> chooseEnlarge());
    ((JSpinner.DefaultEditor) enlargeScale.getEditor()).getTextField().setColumns(3);
    enlargeScale.setToolTipText("How big the part gets, in % of its size; under 100 smaller");
    enlargeScale.getAccessibleContext().setAccessibleName("Scale in percent");
    enlargeScale.addChangeListener(e -> enlargeChosen());
    enlargeWay.setToolTipText(
        "Both keeps the part's shape; Across makes it only wider or narrower, Down only higher"
            + " or lower");
    enlargeWay.getAccessibleContext().setAccessibleName("Which way the part is scaled");
    enlargeWay.addActionListener(e -> enlargeChosen());
    Theme.setPrimaryButtonStyle(enlargeApply);
    enlargeApply.setToolTipText("Draws the part at its new size into the map, as one step");
    enlargeApply.addActionListener(e -> applyEnlarged());
  }

  /**
   * Enlarge: a click on an island or a frame dragged around a part of the map, in steps 1 and 2,
   * then how big it gets in the pill ({@link Enlarge}); nothing is in the map until Apply.
   */
  void chooseEnlarge() {
    commit();
    dropProposal();
    mode = Mode.ENLARGE;
    enlargeFrame = Optional.empty();
    enlarged = Optional.empty();
    showing();
  }

  /** Chooses how big the part gets, in %, and which way, eg for a test. */
  void chooseEnlargeScale(final int percent, final Enlarge.Way way) {
    enlargeScale.setValue(percent);
    enlargeWay.setSelectedItem(way);
  }

  // the preview follows the scale and the way at once
  private void enlargeChosen() {
    if (mode == Mode.ENLARGE && hasMap) {
      paint();
    }
  }

  /** Whether Enlarge holds a part or its preview, eg for a test. */
  boolean holdsEnlargement() {
    return enlargeFrame.isPresent() || enlarged.isPresent();
  }

  /** Cancel: the frame is gone and the map as it was; Enlarge stays chosen. */
  void cancelEnlarge() {
    enlargeFrame = Optional.empty();
    enlarged = Optional.empty();
    paint();
  }

  /**
   * Enlarge's click or drag on the map: the bounds of the island clicked, or the frame dragged,
   * is the part the pill's scale then enlarges.
   */
  void enlargePicked(final MapCanvas.Pick pick) {
    commit();
    whenHeld(
        () -> {
          final MapFiles files = project.getFiles();
          if (files.land().isEmpty()) {
            tell.accept("! " + noPicture.orElse("The map's picture is not ready yet: try again."));
            return;
          }
          final Rectangle dragged = new Rectangle(pick.points().getFirst());
          pick.points().forEach(dragged::add);
          final List<Rectangle> frame = new ArrayList<>();
          map.whileWaiting(
              () ->
                  (pick.isClick()
                          ? Enlarge.islandAt(files.land().get(), pick.points().getFirst())
                          : Optional.of(dragged.intersection(new Rectangle(files.size())))
                              .filter(f -> f.width > 1 && f.height > 1))
                      .ifPresent(frame::add));
          if (frame.isEmpty()) {
            tell.accept("! Click an island, or drag a frame around a part of the map.");
            return;
          }
          enlargeFrame = Optional.of(frame.getFirst());
          enlargeEmpty = Enlarge.holdsNothing(files, frame.getFirst());
          paint();
        });
  }

  private Optional<Enlarge> enlargeRequest() {
    return enlargeFrame.map(
        frame ->
            Enlarge.of(
                frame,
                (Integer) enlargeScale.getValue() / 100.0,
                (Enlarge.Way) enlargeWay.getSelectedItem()));
  }

  // what Apply would make, while the map and the choice are those it was made of
  private Optional<Enlarged> enlargedNow() {
    return enlarged.filter(
        made ->
            made.files() == project.getFiles()
                && enlargeRequest().filter(made.request()::equals).isPresent());
  }

  /**
   * The map set to Enlarge: a click or a frame dragged picks the part; with one, the pill has the
   * scale, the way, Apply and Cancel, and says why it cannot be applied: nothing in the frame, or
   * the part and its ring would leave the map.
   */
  private void armEnlarge() {
    showNameHints();
    map.pickFrame(this::enlargePicked);
    map.hideRelief();
    final Optional<String> whyNot =
        enlargeRequest()
            .flatMap(
                request ->
                    enlargeEmpty
                        ? Optional.of("Nothing in the frame: drag it around land or lines.")
                        : request.whyNot(project.getFiles().size()));
    if (enlargeFrame.isPresent() && whyNot.isEmpty()) {
      previewEnlarged();
    }
    // known only once the preview is worked out
    final Optional<String> whyNotNow =
        whyNot.or(
            () ->
                enlargedNow()
                    .filter(made -> !made.made().keepsLines())
                    .map(
                        made ->
                            "A dark area in this part is no line and would be lost: choose"
                                + " another part."));
    if (enlargeFrame.isEmpty()) {
      map.showPill(
          "Enlarges a part",
          step.color(),
          "Click an island, or drag a frame around a part of the map, eg half a continent.",
          new JLabel());
      return;
    }
    final boolean ready = whyNotNow.isEmpty() && enlargedNow().isPresent();
    enlargeApply.setEnabled(ready);
    map.showPill(
        "Previews the part",
        step.color(),
        whyNotNow.orElse(
            ready
                ? "The lines show the part at its new size."
                : "Working out the preview…"),
        fields(enlargeScaleLabel, enlargeScale, enlargeWay, enlargeApply),
        "Cancel",
        this::cancelEnlarge);
    map.repaint();
  }

  /**
   * What Apply would make, worked out in the background for the map and the choice as they are,
   * one at a time, with the map's areas if they are not found yet, for the check after Apply.
   */
  private void previewEnlarged() {
    final MapFiles files = project.getFiles();
    final Enlarge request = enlargeRequest().orElseThrow();
    if (enlarging || files.land().isEmpty() || enlargedNow().isPresent()) {
      return;
    }
    final Rectangle ring = request.ring();
    final Dimension sheet = files.size();
    // the part's rasters, the picture's copy when it is not drawn into in place, and the search
    final long needed =
        (long) Enlarge.BYTES_PER_PIXEL * ring.width * ring.height
            + (files.drawsInPlace() ? 0 : 4L * sheet.width * sheet.height);
    final Optional<DrawAreas> known = areas;
    // the map's areas as they are: those shown, else those the preview before this looked for
    final Optional<DrawAreas> before =
        known
            .filter(a -> a.isOf(files))
            .or(() -> enlarged.filter(made -> made.files() == files).map(Enlarged::before));
    final Optional<String> noRoom =
        MapFiles.refusedAfterCollecting(
            free ->
                free < needed
                    ? Optional.of(
                        "not enough memory for a part this big. Choose a smaller part or a scale"
                            + " nearer 100 %.")
                    : before.isPresent()
                        ? Optional.empty()
                        // for the check after Apply, of the whole map: no other part helps
                        : MapFiles.whyNoRoomForAreas(sheet, free)
                            .map(why -> "there is not enough memory to find the territories."),
            freeMemory);
    if (noRoom.isPresent()) {
      enlargeFrame = Optional.empty();
      tell.accept("! Not enlarged: " + noRoom.get());
      return;
    }
    enlarging = true;
    final MapPicture.LineStyle style = lineStyle(files.picture().orElseThrow());
    enlargeInBackground.accept(
        () ->
            new Enlarged(
                files,
                request,
                request.of(files, style),
                before.isPresent() ? before.get() : DrawAreas.of(project, files, known)),
        made -> {
          enlarging = false;
          enlarged = made;
          if (made.isEmpty()) {
            // not tried again at once: it would fail alike
            enlargeFrame = Optional.empty();
            tell.accept("! The preview could not be made: choose the part again.");
          }
          if (!closed && hasMap && mode == Mode.ENLARGE) {
            paint();
          }
        });
  }

  /**
   * Apply: the part as previewed into the map, one step, then checked as a push of Move borders
   * is, by the territories found anew ({@link #checkPush}): none and no name of before may be
   * lost, else the step is taken back and said why.
   */
  void applyEnlarged() {
    // what is typed is taken first, which may change the map the preview was made of
    commit();
    final Optional<Enlarged> ready = enlargedNow().filter(made -> made.made().keepsLines());
    if (ready.isEmpty()) {
      paint();
      return;
    }
    enlargeFrame = Optional.empty();
    enlarged = Optional.empty();
    map.whileWaiting(() -> project.enlarge(ready.get().made()));
    final MapProject.Stroke stroke = project.drawnStrokes().getLast();
    pushes.put(stroke, ready.get().before());
    enlargements.put(stroke, ready.get().request());
    remakeIn(ready.get().made().box());
    startCheck();
    // step 1 shows no areas: they are looked for while the check waits for them
    followAreas();
    paint();
  }

  /** The drag that waited for the areas, once they are found or will not be. */
  private void moveWaiting() {
    if (waiting.isEmpty() || findingAreas) {
      return;
    }
    final Waiting drag = waiting.get();
    if (project.getFiles() != drag.files() || !showsAreas()) {
      waiting = Optional.empty();
      tell.accept("! Not moved: the map changed meanwhile. Drag again.");
    } else if (noAreas.isPresent() || areas.filter(a -> a.isOf(drag.files())).isPresent()) {
      waiting = Optional.empty();
      moveBorders(drag.path(), drag.side(), drag.reach());
    }
  }

  private boolean showsAreas() {
    return step == Step.TERRITORIES || step == Step.SEA_ZONES || step == Step.DONE;
  }

  /** The areas found last on the map in the steps that show them, the chosen one marked. */
  private void showAreas() {
    if (!hasMap || closed) {
      return;
    }
    map.repaint();
  }

  /** The panel and map follow areas just found; a name being typed stays. */
  private void areasFound() {
    if (step == Step.DONE) {
      fillPage();
    } else if (showsAreas()) {
      fillTerritoryRows();
      final Optional<String> name = chosenArea().map(this::nameNow);
      if (name.isPresent()
          && typedTerritory.filter(f -> f.getText().equals(typedTerritoryWas)).isPresent()) {
        typedTerritoryWas = name.get();
        typedTerritory.get().setText(name.get());
      }
    }
    map.repaint();
  }

  /** An area chosen, eg in the panel: marked on the map, its name in the panel. */
  void chooseArea(final int number) {
    commit();
    final Optional<DrawAreas.Area> area =
        areas.filter(a -> number <= a.areas().size()).map(a -> a.areas().get(number - 1));
    if (area.isEmpty()) {
      return;
    }
    chosenArea = area.map(DrawAreas.Area::at);
    fillPage();
    showAreas();
  }

  /** Whether a search for them runs, eg for a test. */
  boolean isFindingAreas() {
    return findingAreas;
  }

  /** The territories Done would make, as found last; each pixel's is in their layer. */
  Optional<DrawAreas> areas() {
    return areas;
  }

  /** The names Done takes: the name points, each name once. */
  private long namesForDone() {
    return project.getFiles().nameHints().stream().map(MapFiles.NameHint::name).distinct().count();
  }

  /** Whether the sea is divided into zones: lines drawn across it, or two sea zones found. */
  boolean seaDividedIntoZones() {
    return seaDivided() || areas.filter(DrawAreas::dividesSea).isPresent();
  }

  /** The chosen area's name as typed, one step; a name the map has elsewhere is refused, said. */
  private void commitTerritoryName() {
    final Optional<DrawAreas.Area> area = chosenArea();
    if (typedTerritory.isEmpty() || area.isEmpty()) {
      return;
    }
    final String words = typedTerritory.get().getText().strip();
    if (words.equals(typedTerritoryWas)) {
      return;
    }
    final Optional<String> why = whyNotName(area.get(), words);
    if (why.isPresent()) {
      tell.accept("! Name not taken: " + why.get() + ".");
      return;
    }
    typedTerritoryWas = words;
    nameArea(area.get(), words);
  }

  /** The selection over the map, tinted and outlined; a click or lasso is the map's own. */
  private final class SelectionOnMap implements MapCanvas.Overlay {
    @Override
    public void paint(
        final Graphics2D g,
        final Rectangle region,
        final Optional<Integer> dragged,
        final Point by) {
      final Color accent = MapCanvas.MARKED;
      g.setStroke(new BasicStroke((float) (2 / g.getTransform().getScaleX())));
      for (final Selection each : selection) {
        // the record's own area, not a copy per use: this runs at every paint
        if (each.area.intersects(region)) {
          g.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 70));
          g.fill(each.area);
          g.setColor(accent);
          g.draw(each.area);
        }
      }
    }

    @Override
    public Optional<Integer> itemAt(final Point onMap) {
      return Optional.empty();
    }

    @Override
    public void clicked(final Point onMap) {
      // the map's pick: picked
    }

    @Override
    public void moved(final int item, final Point by) {
      // nothing moves
    }

    @Override
    public Optional<Integer> chosen() {
      return Optional.empty();
    }

    @Override
    public void remove(final int item) {
      // Clear in the banner
    }
  }

  /** The steps' buttons, and step 4's choice of Terrain or Labels & pictures above the map. */
  private void buildSteps() {
    for (final Step each : Step.values()) {
      final JToggleButton button = new JToggleButton();
      Theme.setBorderlessButtonStyle(button);
      // rounded, every title bold beside its badge; its look in showSteps
      button.setIconTextGap(Theme.GAP_M);
      button.setHorizontalAlignment(JToggleButton.LEFT);
      button.addActionListener(e -> chooseStep(each));
      stepGroup.add(button);
      stepButtons.put(each, button);
    }
    for (final JToggleButton look : List.of(terrainChoice, labelsChoice)) {
      looks.add(look);
    }
    terrainChoice.setToolTipText("Terrain: paint textures across borders, eg mountains");
    terrainChoice.addActionListener(e -> chooseLook(Mode.TERRAIN));
    labelsChoice.setToolTipText("Labels & pictures: names, stamps, pictures and rivers");
    labelsChoice.addActionListener(e -> chooseLook(Mode.LABELS));
  }

  private void chooseLook(final Mode look) {
    commit();
    mode = look;
    lookMode = look;
    // the tool works on the picture: the relief's view ends
    viewingRelief = false;
    // the panel says what Labels & pictures has chosen, or that nothing is
    fillPage();
    showing();
  }

  /**
   * The reference's status line, then the steps, the chosen one with its sentence and controls;
   * in step 4 the label or picture chosen, if any. Its fields are made anew for each, so they tell
   * only changes the map maker makes.
   */
  private void fillPage() {
    page.clear();
    typed = Optional.empty();
    typedTerritory = Optional.empty();
    final List<Labels.Item> items = items();
    chosen = chosen.filter(i -> i < items.size());
    shown = chosen.map(items::get);
    referenceListed = reference().isPresent();
    for (final Step each : Step.values()) {
      final JToggleButton button = stepButtons.get(each);
      // its number starts where the sentence does; the chosen one's background reaches out left
      final JPanel line = new JPanel(new BorderLayout());
      line.setOpaque(false);
      line.setBorder(BorderFactory.createEmptyBorder(0, -button.getInsets().left, 0, 0));
      line.add(button, BorderLayout.CENTER);
      if (each == Step.LAND_AND_SEA) {
        // Draw's "?", as its page has no title to carry it
        line.add(Help.button(title(), hint(), files()), BorderLayout.EAST);
      }
      page.row(line);
      // only the chosen step's sentence and controls, so every step fits in view; under its title
      if (each == step) {
        page.indent(StepBadge.size() + button.getIconTextGap());
        if (each == Step.LOOK) {
          // its panel has nothing to begin with: the eye is led up and left, to the tools
          final JLabel above = new JLabel("↖  " + TOOLBAR_ABOVE);
          above.putClientProperty(FlatClientProperties.STYLE_CLASS, "semibold");
          above.setForeground(each.color());
          page.row(above);
        }
        page.note(each.sentence);
        fillStep(each);
        page.indent(0);
      }
    }
    // below the steps, as it serves them all
    fillReference();
    showReferenceFields();
    page.end();
    showSteps();
    followRelief();
    Theme.setBodyFont(page);
    page.revalidate();
    page.repaint();
  }

  // the thin line in the step's color beside the chosen step's content, from under its row to the
  // row that follows: with the badges it makes the steps a stepper
  private void paintStepLine(final Graphics2D g) {
    final Component row = stepButtons.get(step).getParent();
    if (row == null || row.getParent() != page) {
      return;
    }
    final List<Component> rows = List.of(page.getComponents());
    final int next = rows.indexOf(row) + 1;
    // after the last of its content: the next step's row, or the reference's card
    final int until =
        IntStream.range(next, rows.size())
            .filter(i -> isStepRow(rows.get(i)) || i == rows.size() - 2)
            .findFirst()
            .orElse(next);
    if (until <= next) {
      return;
    }
    final Color color = step.color();
    g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 0x40));
    final int x = page.getInsets().left + StepBadge.size() / 2 - 1;
    final int top = row.getY() + row.getHeight() + Theme.GAP_XS;
    // not by the row before it, which a closed fold leaves without a place
    final int bottom = rows.get(until).getY() - Theme.GAP_XS;
    g.fillRect(x, top, 2, Math.max(0, bottom - top));
  }

  private boolean isStepRow(final Component row) {
    return stepButtons.values().stream().anyMatch(button -> button.getParent() == row);
  }

  /** The chosen step's controls. */
  private void fillStep(final Step chosenStep) {
    switch (chosenStep) {
      case LAND_AND_SEA -> {
        // the ways to the map's countries as one column of tiles, as they answer one question
        final JPanel tiles = new JPanel(new GridLayout(0, 1, 0, Theme.GAP_S));
        tiles.setOpaque(false);
        tiles.add(
            tile(
                "A base map…",
                "Real countries with their borders and names",
                this::askGeo));
        tiles.add(
            tile(
                "Another TripleA map…",
                "Its territories with their picture and names",
                this::askOtherMap));
        tiles.add(
            tile(
                "A picture to trace…",
                "Load a map as the reference picture, then click its countries to take them",
                this::takeFromPicture));
        tiles.add(
            tile(
                "Nothing: paint land yourself",
                "With the brush above the map",
                () -> choose(Paint.LAND, Tool.BRUSH)));
        final JButton resize = new JButton("Resize sheet…");
        resize.setToolTipText("The whole sheet bigger or smaller, with all that is drawn on it");
        resize.addActionListener(e -> MapMakerWindow.resizeMap(page));
        final JPanel resizeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        resizeRow.setOpaque(false);
        resizeRow.add(resize);
        final Dimension sheet = project.getFiles().size();
        page.row(Theme.newCapsLabel("Start from"))
            .row(tiles)
            .row(enlargeRow())
            .more(
                "draw.sheet",
                "Sheet: " + sheet.width + " × " + sheet.height + " px",
                more -> more.row(resizeRow));
      }
      case TERRITORIES, SEA_ZONES -> {
        final Surface side = chosenStep == Step.TERRITORIES ? Surface.LAND : Surface.SEA;
        final JButton fill = new JButton(side == Surface.LAND ? "Fill land" : "Fill sea");
        fill.setToolTipText(
            side == Surface.LAND
                ? "Points evenly over the land where it has none yet"
                : "Points evenly over the sea where it has none yet, for sea zones");
        fill.addActionListener(e -> proposeFill(side));
        final JPanel row = new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_S, Theme.GAP_XS));
        row.setOpaque(false);
        // the cell size beside the fill it spaces, the two wrapped together
        final JPanel cells = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
        cells.setOpaque(false);
        cells.add(Theme.newSecondaryLabel("Cell size"));
        cells.add(cellSize);
        row.add(fill);
        row.add(cells);
        final String area = side == Surface.LAND ? "territory" : "sea zone";
        // two ways, each a card that says what it is: the points with their Fill in the same
        // card, the grid as the other way, so neither reads as the next thing to do after the
        // other
        final JButton place = Theme.newTile("Place points", "A " + area + " comes around each point");
        place.addActionListener(e -> choosePoints());
        // the card is the tile here: its button has no frame of its own
        Theme.setBorderlessButtonStyle(place);
        place.putClientProperty(FlatClientProperties.STYLE, "margin: 0,0,0,0");
        final JPanel points = Theme.newCard(new BorderLayout(0, Theme.GAP_S));
        points.add(place, BorderLayout.NORTH);
        points.add(row, BorderLayout.CENTER);
        // the grid's tile opens in place: its choices beside the map, which shows what they give
        final JButton gridTile = Theme.newTile("Grid", "Or a regular grid, eg of hexagons");
        gridTile.addActionListener(e -> proposeGrid());
        Theme.setBorderlessButtonStyle(gridTile);
        gridTile.putClientProperty(FlatClientProperties.STYLE, "margin: 0,0,0,0");
        final JPanel grid = Theme.newCard(new BorderLayout(0, Theme.GAP_S));
        grid.add(gridTile, BorderLayout.NORTH);
        if (proposal.orElse(null) instanceof GridProposal chosen) {
          grid.add(chosen.options(), BorderLayout.CENTER);
        }
        page.row(waysToDivide()).row(points).row(grid);
        if (chosenStep == Step.TERRITORIES) {
          page.row(enlargeRow());
        }
        fillTerritories(side);
      }
      case LOOK -> {
        shown.ifPresent(this::fillItem);
        if (shown.isEmpty() && mode == Mode.LABELS) {
          // no blank room where the chosen one's fields stand
          page.section(Theme.newCapsLabel("Chosen label")).note(NOTHING_CHOSEN);
        }
        page.row(reliefCard)
            .more("draw.copyLabels", "Labels from another map", more -> more.row(copyRow));
      }
      case DONE -> fillDone();
    }
  }

  // made anew per page, around the one button
  private JComponent enlargeRow() {
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    row.setOpaque(false);
    row.add(enlargeButton);
    return row;
  }

  private static JButton tile(final String text, final String line, final Runnable action) {
    final JButton tile = Theme.newTile(text, line);
    tile.addActionListener(e -> action.run());
    return tile;
  }

  /**
   * Step 5: what Done finds, as far as it is known without looking for the areas: land, borders,
   * the names Done takes, a relief; then Done.
   */
  private void fillDone() {
    final boolean land = isDone(Step.LAND_AND_SEA);
    final boolean borders = isDone(Step.TERRITORIES);
    // what Done would make, once found
    final long landAreas = areas.map(a -> a.count(Surface.LAND)).orElse(0L);
    final long seaAreas = areas.map(a -> a.count(Surface.SEA)).orElse(0L);
    final boolean sea = seaDivided() || areas.filter(DrawAreas::dividesSea).isPresent();
    final long names = namesForDone();
    page.row(check(land, land ? "Land painted" : "No land yet: step 1"))
        .row(
            check(
                borders,
                !borders
                    ? "No borders yet: step 2"
                    : landAreas > 0
                        ? landAreas + (landAreas == 1 ? " territory" : " territories")
                        : "Borders drawn"))
        .row(
            check(
                names > 0,
                names + (names == 1 ? " name" : " names") + " for Done, the rest numbered"))
        // a hint, not a must: a map may have one sea zone
        .row(
            check(
                sea,
                sea && seaAreas > 1
                    ? seaAreas + " sea zones"
                    : sea ? "Sea divided into zones" : "One sea zone: divide it in step 3"));
    final JPanel show = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    show.setOpaque(false);
    show.add(namesShown);
    page.row(show);
    if (!project.getFiles().remakesRelief()) {
      final JButton create = new JButton("Create relief…");
      create.addActionListener(e -> createRelief.run());
      final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      row.setOpaque(false);
      row.add(create);
      page.note("No relief yet: the game shows the coast, terrain and labels only in the relief.")
          .row(row);
    }
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    row.setOpaque(false);
    row.add(doneStep);
    page.row(row);
  }

  // a line of step 5's list, ✓ in the success color, else ○
  private static JLabel check(final boolean done, final String text) {
    final JLabel line = new JLabel((done ? "✓ " : "○ ") + text);
    if (done) {
      line.setForeground(Theme.getSuccessColor());
    }
    return line;
  }

  /**
   * A picture to trace…: Take from reference once a reference picture reads, shown, else Load…
   * first, as taking needs one; a picture loaded then is taken from at once.
   */
  private void takeFromPicture() {
    // Remove keeps the file but takes the reference away: Load… gives it back
    if (reference().isEmpty() || referencePicture.isEmpty()) {
      chooseReference();
      if (reference().isEmpty() || referencePicture.isEmpty()) {
        return;
      }
    }
    if (!referenceShown.isSelected()) {
      referenceShown.doClick();
    }
    startTaking();
  }

  /** A base map…: the countries and what to draw of them asked, then drawn. */
  private void askGeo() {
    if (drawingCells || drawingGeo) {
      Dialogs.toast(page, "! Still drawing borders: try again once they are drawn.");
      return;
    }
    final GeoDialog choice =
        new GeoDialog(
            page,
            project.getFiles().size(),
            () ->
                MapMakerWindow.chooseFileToOpen(
                    page,
                    "Choose a GeoJSON or SVG file",
                    MapFolder.chooserStart(project.getFolder(), "draw"),
                    "geojson",
                    "json",
                    "svg"),
            BaseMaps.ofEditor());
    final Dialogs.Pane pane =
        Dialogs.newPane(
            "Real countries, cut to an area and fitted into the map.",
            List.of(),
            choice.content(),
            "Draw",
            choice::isValid);
    choice.onChange(pane.recheck());
    if (Dialogs.show(page, "A base map", pane).filter(pane.verb()::equals).isPresent()) {
      drawGeo(choice.request());
    }
  }

  /**
   * The countries asked for drawn: fitted to the sheet in the background (a file's rings laid
   * onto the lines near them, {@link GeoData#snappedDrawing}), then, if the map did not change
   * meanwhile, their land as one step ({@link MapProject#paintArea}), then their borders and names,
   * with the seas' names, as another ({@link #drawAsTerritories}). Without the memory for the
   * borders nothing is drawn, not even the land, and a dialog says why; land refused or not agreed
   * to draws nothing more.
   */
  void drawGeo(final GeoData.Request request) {
    if (drawingGeo) {
      Dialogs.toast(page, "! Still fitting the countries: try again in a moment.");
      return;
    }
    // asked first, so a refusal changes nothing, not even the land
    whenHeld(
        () -> {
          final MapFiles files = project.getFiles();
          final Optional<BufferedImage> picture = files.picture();
          if (picture.isEmpty()) {
            Dialogs.toast(
                page, "! " + noPicture.orElse("The map's picture is not ready yet: try again."));
            return;
          }
          final BufferedImage sheet = picture.get();
          final int reach = lineStyle(sheet).width() + GEO_REACH;
          drawingGeo = true;
          map.showProgress("Fitting the countries…");
          fitInBackground.accept(
              () -> {
                final GeoData.Drawing drawn =
                    request.source() == GeoData.Source.FILE
                        ? GeoData.snappedDrawing(request.countries(), request.fit(), sheet, reach)
                        : GeoData.drawing(request.countries(), request.fit());
                return new GeoData.Drawing(drawn.land(), drawn.countries(), seas(request));
              },
              made -> {
                map.endProgress();
                // till it ends no search for the areas starts: one after the land's step would
                // take the memory the borders were promised (followAreas)
                try {
                  if (made.isEmpty()) {
                    Dialogs.toast(page, "! Not drawn: the countries could not be fitted.");
                  } else if (project.getFiles() != files) {
                    Dialogs.toast(
                        page, "! Not drawn: the map changed meanwhile. Draw them again.");
                  } else {
                    drawFitted(made.get(), request.parts(), request.countries().size());
                  }
                } finally {
                  drawingGeo = false;
                  followAreas();
                }
              });
        });
  }

  /**
   * The named seas of the request's area on the sheet, read where kept, else loaded from the net,
   * when the territories are drawn with their names; none without a connection, so sea zones are
   * numbered as before.
   */
  private static List<GeoData.Region> seas(final GeoData.Request request) {
    if (request.seaNames().isEmpty() || !request.parts().contains(GeoData.Part.TERRITORIES)) {
      return List.of();
    }
    try {
      final List<GeoData.Country> named =
          request.seaNames().get().load(BaseMaps.SEAS).stream()
              .filter(sea -> !sea.name().equals(GeoData.UNNAMED))
              .toList();
      return GeoData.drawing(GeoData.in(named, request.fit().extent()), request.fit())
          .countries();
    } catch (final IOException e) {
      return List.of();
    }
  }

  private void drawFitted(
      final GeoData.Drawing drawing, final Set<GeoData.Part> parts, final int asked) {
    if (drawing.land().isEmpty()) {
      Dialogs.toast(page, "! Not drawn: the countries ticked are too small for the map.");
      return;
    }
    // asked before the land is drawn, with what the land keeps: land without its borders looks as
    // if they were lost (#117)
    final Optional<String> noRoom =
        parts.contains(GeoData.Part.TERRITORIES)
            ? whyNoRoomForTerritories(
                parts.contains(GeoData.Part.LAND)
                    ? MapFiles.landBytes(project.getFiles().size())
                    : 0)
            : Optional.empty();
    if (noRoom.isPresent()) {
      refuse.accept(noRoom.get());
      return;
    }
    if (parts.contains(GeoData.Part.LAND) && !filled(drawing.landShape(), Surface.LAND)) {
      return;
    }
    if (parts.contains(GeoData.Part.TERRITORIES)) {
      final List<GeoData.Region> named =
          drawing.countries().stream()
              .filter(c -> !RedrawDialog.plain(c.name()).isEmpty())
              .toList();
      final Drawn drawn =
          drawAsTerritories(
              named.stream().map(c -> RedrawDialog.plain(c.name())).toList(),
              named.stream().map(c -> Surface.LAND).toList(),
              named.stream().map(GeoData.Region::shape).toList(),
              seaPoints(drawing.seas()));
      // the countries the drawing left without a territory of their own
      if (drawn.territories() > 0) {
        tell.accept(drawn.news(asked, "country", "countries"));
      }
    }
  }

  /**
   * A name point at sea in each named sea: Done names the sea zone around it so. The biggest
   * first, as an area's first name point names it.
   */
  private List<MapFiles.NameHint> seaPoints(final List<GeoData.Region> seas) {
    final Optional<BufferedImage> land = project.getFiles().land();
    if (seas.isEmpty() || land.isEmpty()) {
      return List.of();
    }
    final Set<String> seen = new HashSet<>();
    return seas.stream()
        .map(sea -> Map.entry(seaName(sea.name()), sea.shape()))
        .filter(sea -> !sea.getKey().isEmpty())
        .sorted(Comparator.comparingDouble(sea -> -boxArea(sea.getValue())))
        .flatMap(
            sea ->
                atSea(sea.getValue(), land.get())
                    .map(at -> new MapFiles.NameHint(sea.getKey(), at, Surface.SEA))
                    .stream())
        // names alike would make one sea zone of two
        .filter(hint -> seen.add(hint.name().toLowerCase(Locale.ROOT)))
        .toList();
  }

  /** The sea's name as a territory's, "INDIAN OCEAN" as "Indian Ocean". */
  private static String seaName(final String name) {
    final String plain = RedrawDialog.plain(name);
    if (!plain.equals(plain.toUpperCase(Locale.ROOT))) {
      return plain;
    }
    final String[] words = plain.toLowerCase(Locale.ROOT).split(" ");
    // "Gulf of Mexico", not "Gulf Of Mexico"
    return IntStream.range(0, words.length)
        .mapToObj(
            i ->
                words[i].isEmpty() || i > 0 && Set.of("of", "the", "and").contains(words[i])
                    ? words[i]
                    : Character.toUpperCase(words[i].charAt(0)) + words[i].substring(1))
        .collect(Collectors.joining(" "));
  }

  private static double boxArea(final Shape shape) {
    final Rectangle box = shape.getBounds();
    return (double) box.width * box.height;
  }

  /**
   * A point of the shape at sea, nearest the middle of its box, on a grid of 17 by 17 over it;
   * tried nearest first, so the shape is asked only until one is found.
   */
  private static Optional<Point> atSea(final Shape shape, final BufferedImage land) {
    final Rectangle box =
        shape.getBounds().intersection(new Rectangle(land.getWidth(), land.getHeight()));
    if (box.isEmpty()) {
      return Optional.empty();
    }
    final Point middle = new Point((int) box.getCenterX(), (int) box.getCenterY());
    final List<Point> grid = new ArrayList<>();
    for (int i = 0; i <= 16; i++) {
      for (int j = 0; j <= 16; j++) {
        grid.add(
            new Point(
                Math.min(box.x + box.width * i / 16, box.x + box.width - 1),
                Math.min(box.y + box.height * j / 16, box.y + box.height - 1)));
      }
    }
    return grid.stream()
        .sorted(Comparator.comparingDouble(p -> p.distance(middle)))
        .filter(p -> land.getRaster().getSample(p.x, p.y, 0) == 0 && shape.contains(p))
        .findFirst();
  }

  /** From another map…: a map folder chosen and read in the background, then what to copy. */
  private void askOtherMap() {
    if (copying) {
      tell.accept("! Still copying: try again in a moment.");
      return;
    }
    final Path start =
        project
            .getFolder()
            .map(MapFolder::rootOf)
            .map(root -> Optional.ofNullable(root.getParent()).orElse(root))
            .orElseGet(() -> Path.of(System.getProperty("user.home")));
    final Optional<Path> chosen =
        MapMakerWindow.chooseFolder(page, "Choose the map to copy from", start);
    if (chosen.isEmpty()) {
      return;
    }
    final Optional<Path> own = project.getFolder();
    map.showProgress("Reading the map…");
    new SwingWorker<OtherMap, Void>() {
      @Override
      protected OtherMap doInBackground() throws IOException {
        return OtherMap.read(chosen.get(), own);
      }

      @Override
      protected void done() {
        map.endProgress();
        try {
          askWhatToCopy(get());
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          Dialogs.warn(
              page,
              "From another map",
              chosen.get().getFileName()
                  + " was not read.\n"
                  + Optional.ofNullable(e.getCause()).map(Throwable::getMessage).orElse(""));
        }
      }
    }.execute();
  }

  private void askWhatToCopy(final OtherMap other) {
    final OtherMapDialog choice = new OtherMapDialog(other, project.getFiles().size());
    final Dialogs.Pane pane =
        Dialogs.newPane(
            "Territories of another map, copied onto this one.",
            List.of(),
            choice.content(),
            "Copy",
            choice::isValid);
    choice.onChange(pane.recheck());
    if (Dialogs.show(page, "From another map", pane).filter(pane.verb()::equals).isPresent()) {
      copyFrom(choice.request());
    }
  }

  /**
   * The territories asked for copied: their part of the other map's picture read in the
   * background ({@link OtherMap#picture}), then, if the map did not change meanwhile, laid in with
   * the land as one step ({@link MapProject#pastePicture}), then their borders and names, land or
   * sea zone, as another ({@link #drawAsTerritories}). Refused in a toast for none ticked or a
   * place off the map, and when memory is short; a picture refused or not agreed to copies
   * nothing more.
   */
  void copyFrom(final OtherMap.Request request) {
    if (copying) {
      tell.accept("! Still copying: try again in a moment.");
      return;
    }
    if (request.territories().isEmpty()) {
      tell.accept("! Not copied: tick a territory first.");
      return;
    }
    final OtherMap.Place place = request.place();
    final Rectangle covered = place.covered();
    if (!covered.intersects(new Rectangle(project.getFiles().size()))) {
      tell.accept("! Not copied: the territories would lie off the map. Change X, Y or Scale.");
      return;
    }
    final boolean territories = request.parts().contains(OtherMap.Part.TERRITORIES);
    whenHeld(
        () -> {
          final MapFiles files = project.getFiles();
          if (files.picture().isEmpty()) {
            tell.accept(
                "! " + noPicture.orElse("The map's picture is not ready yet: try again."));
            return;
          }
          if (!request.parts().contains(OtherMap.Part.PICTURE)) {
            copied(request, Optional.empty());
            return;
          }
          final Dimension sheet = files.size();
          // the territories' borders come after the paste, so it leaves them room, and a search
          // for the areas that runs meanwhile what it takes
          final long borders =
              MapFiles.territoriesBytes(sheet) + (findingAreas ? MapFiles.areasBytes(sheet) : 0);
          final long kept = territories ? borders : 0;
          final Optional<String> noRoom =
              MapFiles.refusedAfterCollecting(
                      free ->
                          request
                              .from()
                              .whyNoRoom(place, free - kept)
                              .or(() -> files.whyNoRoomForFill(covered, free - kept)),
                      freeMemory)
                  .map(why -> territories && findingAreas ? why + WHILE_SEARCHING : why);
          if (noRoom.isPresent()) {
            refuse.accept(noRoom.get());
            return;
          }
          copying = true;
          map.showProgress("Copying the territories…");
          copyInBackground.accept(
              () -> request.from().picture(request.territories(), place),
              made -> {
                map.endProgress();
                // as for a base map: no search for the areas between the picture and the borders
                try {
                  if (made.isEmpty()) {
                    tell.accept("! Not copied: that map's picture could not be read.");
                  } else if (project.getFiles() != files) {
                    tell.accept("! Not copied: the map changed meanwhile. Copy them again.");
                  } else {
                    copied(request, made);
                  }
                } finally {
                  copying = false;
                  followAreas();
                }
              });
        });
  }

  private void copied(
      final OtherMap.Request request, final Optional<MapFiles.TerritoryPicture> part) {
    final OtherMap from = request.from();
    final OtherMap.Place place = request.place();
    final List<String> names = request.territories();
    if (part.isPresent()) {
      map.whileWaiting(() -> project.pastePicture(part.get()));
    }
    if (request.parts().contains(OtherMap.Part.TERRITORIES)) {
      final Drawn drawn =
          drawAsTerritories(
              names.stream().map(RedrawDialog::plain).toList(),
              names.stream().map(t -> from.isSea(t) ? Surface.SEA : Surface.LAND).toList(),
              names.stream().map(t -> from.areaOn(t, place)).toList());
      if (drawn.territories() > 0) {
        tell.accept(drawn.news(names.size(), "territory", "territories"));
      }
      return;
    }
    tell.accept(
        "✓ Copied "
            + names.size()
            + (names.size() == 1 ? " territory" : " territories")
            + " from "
            + from.name()
            + ". Undo takes each part back; Done makes them territories.");
  }

  private static final String WHILE_SEARCHING =
      " The territories are being looked for just now: once they are found, less is needed.";
  // rounds of joining territories without an area of their own and looking again
  private static final int ROUNDS = 4;

  /**
   * Why {@link #drawAsTerritories} has no room now, if so; a search for the areas to show that
   * runs in the background meanwhile keeps what it takes.
   *
   * @param before the bytes what is drawn before it will keep, eg a base map's land
   */
  private Optional<String> whyNoRoomForTerritories(final long before) {
    final Dimension size = project.getFiles().size();
    final long kept = before + (findingAreas ? MapFiles.areasBytes(size) : 0);
    return MapFiles.refusedAfterCollecting(
            free -> MapFiles.whyNoRoomForTerritories(size, kept, free), freeMemory)
        .map(why -> findingAreas ? why + WHILE_SEARCHING : why);
  }

  /** What {@link #drawAsTerritories} drew: territories with an area, further pieces numbered. */
  record Drawn(int territories, int numbered) {

    /** What came, eg "✓ 52 countries with borders and names, 17 islands numbered; 9 too small". */
    String news(final int asked, final String one, final String many) {
      final int tooSmall = asked - territories;
      return "✓ "
          + SearchList.count(territories, territories, one, many)
          + " with borders and names"
          + (numbered > 0
              ? ", " + SearchList.count(numbered, numbered, "island", "islands") + " numbered"
              : "")
          + (tooSmall > 0 ? "; " + tooSmall + " too small for the map" : "");
    }
  }

  /**
   * Territories of the names, sides and areas (a base map's countries, another map's territories)
   * drawn into the map as one step: their borders as lines in the picture's style where two of
   * them, or one and land or sea of none, meet ({@link PointCells#painted}, none along the coast),
   * and a name point in each area Done will find of them: the lines are drawn into a copy and the
   * areas looked for as Done does ({@link DrawAreas#find}); one that keeps no area of its own is
   * joined to the neighbour it touches most and the lines found again. Of several areas of one, eg
   * islands, the biggest gets its name, the others the name with a number by size, "Italy 2". A
   * name point of those names there before goes, so drawing them again doubles no name, and lines
   * drawn again lie on the old ones. Nothing of the numbers is kept. Refused, said why, when memory
   * is short.
   */
  Drawn drawAsTerritories(
      final List<String> names, final List<Surface> sides, final List<Shape> areas) {
    return drawAsTerritories(names, sides, areas, List.of());
  }

  /**
   * Like {@link #drawAsTerritories(List, List, List)}, in the same step the sea name points too; a
   * sea name point of one of their names there before goes. Refused, no sea is named either.
   */
  Drawn drawAsTerritories(
      final List<String> names,
      final List<Surface> sides,
      final List<Shape> areas,
      final List<MapFiles.NameHint> seaPoints) {
    final MapFiles files = project.getFiles();
    final Optional<BufferedImage> land = files.land();
    final Optional<BufferedImage> picture = files.picture();
    if (land.isEmpty() || picture.isEmpty() || names.isEmpty()) {
      return new Drawn(0, 0);
    }
    if (whyNoRoomForTerritories(0).isPresent()) {
      tell.accept(
          "! No borders drawn: not enough memory to find them on a map this big. Save and open"
              + " the map again, or give the editor more memory.");
      return new Drawn(0, 0);
    }
    final List<TerritoryLayer.Painted> territories = new ArrayList<>();
    for (int i = 0; i < names.size() && i < 65_535; i++) {
      territories.add(new TerritoryLayer.Painted(i + 1, names.get(i), sides.get(i)));
    }
    final Drawn[] drawn = {new Drawn(0, 0)};
    map.whileWaiting(
        () -> {
          final MapPicture.LineStyle style = lineStyle(picture.get());
          // the biggest first, so one inside another's outline, eg an island in its sea zone,
          // lies over it, as the smallest outline wins on the map
          final List<Integer> order =
              java.util.stream.IntStream.range(0, territories.size())
                  .boxed()
                  .sorted(
                      Comparator.comparingDouble(
                          i -> -areas.get(i).getBounds2D().getWidth()
                              * areas.get(i).getBounds2D().getHeight()))
                  .toList();
          final BufferedImage numbers =
              TerritoryLayer.painted(
                      order.stream().map(territories::get).toList(),
                      order.stream().map(areas::get).toList(),
                      land.get(),
                      TERRITORY_REACH)
                  .pixels()
                  .orElseThrow();
          final List<TerritoryLayer.Painted> bySize = renumberedBySize(numbers, territories);
          PointCells.Borders lines;
          DrawAreas.Found found;
          int[] owner;
          for (int round = 0; ; round++) {
            lines = PointCells.painted(land.get(), numbers);
            keepCoasts(lines, picture.get());
            final BufferedImage copy = MapPicture.copyOf(picture.get());
            lines.drawInto(copy, new Point(), style);
            found = DrawAreas.find(copy, files.centers().values());
            owner = owners(found, numbers, bySize);
            final Set<Integer> kept = new HashSet<>();
            for (final int each : owner) {
              kept.add(each);
            }
            final Set<Integer> lost = new HashSet<>();
            for (final short each : TerritoryLayer.data(numbers)) {
              if (each != 0 && !kept.contains(each & 0xFFFF)) {
                lost.add(each & 0xFFFF);
              }
            }
            if (lost.isEmpty() || round == ROUNDS) {
              break;
            }
            if (!joinToNeighbours(numbers, land.get(), lost)) {
              break;
            }
          }
          final List<MapFiles.NameHint> points = namePoints(found, owner, bySize);
          final Set<String> named =
              points.stream().map(MapFiles.NameHint::name).collect(Collectors.toSet());
          final Set<String> seasNamed =
              seaPoints.stream()
                  .map(h -> h.name().toLowerCase(Locale.ROOT))
                  .collect(Collectors.toSet());
          final List<MapFiles.NameHint> hints =
              Stream.of(
                      files.nameHints().stream()
                          .filter(h -> !named.contains(h.name()))
                          .filter(
                              h ->
                                  h.surface() != Surface.SEA
                                      || !seasNamed.contains(h.name().toLowerCase(Locale.ROOT))),
                      points.stream(),
                      seaPoints.stream())
                  .flatMap(h -> h)
                  .toList();
          project.drawCellBorders(lines, style, hints);
          final long withArea = Arrays.stream(owner).filter(n -> n > 0).distinct().count();
          drawn[0] = new Drawn((int) withArea, points.size() - (int) withArea);
        });
    if (drawn[0].territories() == 0) {
      tell.accept("! Nothing drawn: no land or sea of their kind lies under them.");
    }
    return drawn[0];
  }

  /**
   * A coast the picture has already, eg painted as land, is not drawn again: the line's width
   * around it would eat into the land of a small territory.
   */
  private static void keepCoasts(final PointCells.Borders lines, final BufferedImage picture) {
    final int width = lines.width();
    final boolean[] line = lines.line();
    final boolean[] land = lines.land();
    for (int p = 0; p < line.length; p++) {
      if (!line[p] || !land[p] || !MapPicture.isBorder(picture.getRGB(p % width, p / width))) {
        continue;
      }
      final int x = p % width;
      for (final int q :
          new int[] {x > 0 ? p - 1 : -1, x < width - 1 ? p + 1 : -1, p - width, p + width}) {
        if (q >= 0 && q < line.length && !land[q]) {
          line[p] = false;
        }
      }
    }
  }

  /**
   * The territories numbered anew by their pixels, the smallest 1, in the pixels too, so the line
   * between two, which goes on the higher number's pixels ({@link PointCells#painted}), takes
   * nothing of the smaller one, eg Luxembourg beside Germany.
   *
   * @return the territories in the order of their new numbers
   */
  private static List<TerritoryLayer.Painted> renumberedBySize(
      final BufferedImage numbers, final List<TerritoryLayer.Painted> territories) {
    final int[] counts = new TerritoryLayer(Optional.of(numbers), List.of()).counts();
    final List<TerritoryLayer.Painted> bySize =
        territories.stream().sorted(Comparator.comparingInt(t -> counts[t.number()])).toList();
    final short[] to = new short[65_536];
    final List<TerritoryLayer.Painted> renumbered = new ArrayList<>();
    for (int i = 0; i < bySize.size(); i++) {
      final TerritoryLayer.Painted each = bySize.get(i);
      to[each.number()] = (short) (i + 1);
      renumbered.add(new TerritoryLayer.Painted(i + 1, each.name(), each.surface()));
    }
    final short[] data = TerritoryLayer.data(numbers);
    for (int p = 0; p < data.length; p++) {
      data[p] = to[data[p] & 0xFFFF];
    }
    return renumbered;
  }

  /**
   * Whose each area found is, at its index: the territory most of its pixels are, by a majority
   * vote over its pixels checked by a count, else counted; 0 for none.
   */
  private static int[] owners(
      final DrawAreas.Found found,
      final BufferedImage numbers,
      final List<TerritoryLayer.Painted> territories) {
    final int count = found.territories().size();
    final int[] candidate = new int[count + 1];
    final int[] votes = new int[count + 1];
    final short[] areaOf = TerritoryLayer.data(found.numbers().pixels().orElseThrow());
    final short[] territoryOf = TerritoryLayer.data(numbers);
    for (int p = 0; p < areaOf.length; p++) {
      final int area = areaOf[p] & 0xFFFF;
      if (area == 0) {
        continue;
      }
      final int territory = territoryOf[p] & 0xFFFF;
      if (votes[area] == 0) {
        candidate[area] = territory;
        votes[area] = 1;
      } else {
        votes[area] += candidate[area] == territory ? 1 : -1;
      }
    }
    // the vote's winner holds over half only if it does: counted
    final int[] size = new int[count + 1];
    final int[] held = new int[count + 1];
    for (int p = 0; p < areaOf.length; p++) {
      final int area = areaOf[p] & 0xFFFF;
      size[area]++;
      if ((territoryOf[p] & 0xFFFF) == candidate[area]) {
        held[area]++;
      }
    }
    // an area without a territory of over half its pixels, eg one of two halves: the one of the
    // most pixels, counted, which may be none
    final Map<Integer, Map<Integer, Integer>> counted = new HashMap<>();
    for (int area = 1; area <= count; area++) {
      if (2 * held[area] <= size[area]) {
        counted.put(area, new HashMap<>());
      }
    }
    if (!counted.isEmpty()) {
      for (int p = 0; p < areaOf.length; p++) {
        final Map<Integer, Integer> counts = counted.get(areaOf[p] & 0xFFFF);
        if (counts != null) {
          counts.merge(territoryOf[p] & 0xFFFF, 1, Integer::sum);
        }
      }
    }
    final int[] owner = new int[count];
    for (int i = 0; i < count; i++) {
      // an area of the other side is no territory's, eg the sea around a country
      final boolean water = found.territories().get(i).water();
      owner[i] =
          counted.containsKey(i + 1)
              ? counted.get(i + 1).entrySet().stream()
                  .max(Map.Entry.comparingByValue())
                  .map(Map.Entry::getKey)
                  .orElse(0)
              : candidate[i + 1];
      if (owner[i] > 0 && (territories.get(owner[i] - 1).surface() == Surface.SEA) != water) {
        owner[i] = 0;
      }
    }
    return owner;
  }

  /**
   * The territories lost each taken by the one of their side they touch most, the smallest first,
   * so two small ones that touch only each other, eg the halves of an island, become one; one
   * touching none stays as it is.
   *
   * @return whether any was taken
   */
  private static boolean joinToNeighbours(
      final BufferedImage numbers, final BufferedImage landMask, final Set<Integer> lost) {
    final int width = numbers.getWidth();
    final short[] data = TerritoryLayer.data(numbers);
    final boolean[] land = PointCells.sides(landMask, width, numbers.getHeight());
    final Map<Integer, Map<Integer, Integer>> touching = new HashMap<>();
    final Map<Integer, Integer> size = new HashMap<>();
    for (int p = 0; p < data.length; p++) {
      final int here = data[p] & 0xFFFF;
      if (lost.contains(here)) {
        size.merge(here, 1, Integer::sum);
      }
      for (final int q : new int[] {p % width < width - 1 ? p + 1 : -1, p + width}) {
        if (q < 0 || q >= data.length || land[p] != land[q]) {
          continue;
        }
        final int there = data[q] & 0xFFFF;
        if (here != there && there != 0 && lost.contains(here)) {
          touching.computeIfAbsent(here, k -> new HashMap<>()).merge(there, 1, Integer::sum);
        }
        if (here != there && here != 0 && lost.contains(there)) {
          touching.computeIfAbsent(there, k -> new HashMap<>()).merge(here, 1, Integer::sum);
        }
      }
    }
    final Map<Integer, Integer> into = new HashMap<>();
    final java.util.function.IntUnaryOperator resolved =
        n -> {
          int at = n;
          while (into.containsKey(at)) {
            at = into.get(at);
          }
          return at;
        };
    lost.stream()
        .sorted(Comparator.comparingInt(n -> size.getOrDefault(n, 0)))
        .forEach(
            each ->
                touching.getOrDefault(each, Map.of()).entrySet().stream()
                    .filter(e -> resolved.applyAsInt(e.getKey()) != each)
                    .max(Map.Entry.comparingByValue())
                    .ifPresent(e -> into.put(each, e.getKey())));
    for (int p = 0; p < data.length; p++) {
      final int here = data[p] & 0xFFFF;
      if (into.containsKey(here)) {
        data[p] = (short) resolved.applyAsInt(here);
      }
    }
    return !into.isEmpty();
  }

  /**
   * A name point deep inside each area that is a territory's: the biggest of a territory by its
   * name, the others by its name and a number by size, "Italy 2".
   */
  private static List<MapFiles.NameHint> namePoints(
      final DrawAreas.Found found,
      final int[] owner,
      final List<TerritoryLayer.Painted> territories) {
    final Map<Integer, List<Integer>> areasOf = new HashMap<>();
    for (int i = 0; i < owner.length; i++) {
      if (owner[i] > 0) {
        areasOf.computeIfAbsent(owner[i], k -> new ArrayList<>()).add(i);
      }
    }
    final List<MapFiles.NameHint> points = new ArrayList<>();
    for (final TerritoryLayer.Painted territory : territories) {
      final List<Integer> mine = areasOf.getOrDefault(territory.number(), List.of());
      final List<Integer> bySize =
          mine.stream()
              .sorted(Comparator.comparingInt(i -> -found.pixels()[i + 1]))
              .toList();
      for (int k = 0; k < bySize.size(); k++) {
        final int area = bySize.get(k);
        points.add(
            new MapFiles.NameHint(
                k == 0 ? territory.name() : territory.name() + " " + (k + 1),
                found.points().get(area + 1),
                found.territories().get(area).water() ? Surface.SEA : Surface.LAND));
      }
    }
    return points;
  }

  /** The heading of Place points and Grid, with its "?": made anew per page. */
  private JComponent waysToDivide() {
    return Help.with(
        Theme.newCapsLabel("Quick ways to divide"),
        "Click where territories and sea zones have their middle, or Fill land and Fill sea;"
            + " the cells between them show, a land point's only on land, a sea point's only at"
            + " sea. Draw these borders draws them into the picture as one step. Points are saved"
            + " with the map and stay until Clear, so to change drawn borders move points and"
            + " draw again.");
  }

  /**
   * Grid: its pattern, cell size and side chosen in the panel's tile while the map shows the grid
   * they give, with how many cells; nothing is drawn until Apply.
   */
  void proposeGrid() {
    if (drawingCells || drawingGeo) {
      Dialogs.toast(page, "! Still drawing borders: try again once they are drawn.");
      return;
    }
    if (proposal.orElse(null) instanceof GridProposal) {
      return;
    }
    commit();
    final GridChoice choice = gridChoice();
    final Map<String, Optional<Surface>> sides = new LinkedHashMap<>();
    sides.put("Land only", Optional.of(Surface.LAND));
    sides.put("Sea only", Optional.of(Surface.SEA));
    sides.put("Everywhere", Optional.empty());
    final Optional<Surface> first =
        Optional.of(step == Step.SEA_ZONES ? Surface.SEA : Surface.LAND);
    final AtomicReference<Optional<Surface>> side = new AtomicReference<>(first);
    choice.hideNeighbours();
    final JPanel where = new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    where.setOpaque(false);
    where.add(new JLabel("Where:"));
    final ButtonGroup group = new ButtonGroup();
    sides.forEach(
        (label, surface) -> {
          final JRadioButton button = new JRadioButton(label, surface.equals(first));
          button.setOpaque(false);
          button.addActionListener(
              e -> {
                side.set(surface);
                paint();
              });
          group.add(button);
          where.add(button);
        });
    final JPanel content = new JPanel();
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    where.setAlignmentX(Component.LEFT_ALIGNMENT);
    choice.content().setAlignmentX(Component.LEFT_ALIGNMENT);
    content.add(choice.content());
    content.add(Box.createVerticalStrut(Theme.GAP_S));
    content.add(where);
    // the preview and its count follow each choice at once
    choice.onChange(this::paint);
    proposal =
        Optional.of(
            new GridProposal(choice, side, content, mode == Mode.POINTS ? Mode.POINTS : stepMode()));
    mode = Mode.POINTS;
    fillPage();
    showing();
    // its options open in place under the tile: brought into view, eg in a low window
    SwingUtilities.invokeLater(
        () -> {
          scroll.validate();
          content.scrollRectToVisible(new Rectangle(content.getSize()));
        });
  }

  /**
   * What the pill says of a grid whose side has nothing under it, eg Land only on a sheet that is
   * all sea: why no grid shows, and the two ways on.
   */
  static String noRoomForGrid(final Surface side) {
    final boolean land = side == Surface.LAND;
    return "No "
        + (land ? "land" : "sea")
        + " under the grid: paint "
        + (land ? "land" : "sea")
        + " in step 1, Land and sea, or choose Everywhere in the panel.";
  }

  /** What Fill or Grid would draw, until Apply or Cancel; from is the mode Cancel goes back to. */
  private sealed interface Proposal {
    Mode from();
  }

  private record FillProposal(Surface side, long seed, Mode from) implements Proposal {}

  private record GridProposal(
      GridChoice choice, AtomicReference<Optional<Surface>> side, JComponent options, Mode from)
      implements Proposal {}

  /** The grid being chosen in the panel, if one is, eg for a test. */
  Optional<GridChoice> proposedGrid() {
    return proposal
        .filter(GridProposal.class::isInstance)
        .map(p -> ((GridProposal) p).choice());
  }

  /** Where the grid being chosen goes: land, sea, or empty for everywhere; eg for a test. */
  void chooseGridSide(final Optional<Surface> side) {
    if (proposal.orElse(null) instanceof GridProposal grid) {
      grid.side().set(side);
      paint();
    }
  }

  /**
   * Fill land or Fill sea: the points it would add on a grid of the cell size, a little moved at
   * random, on that side where there are none yet, shown with the cells of all points first;
   * Cell size changes them at once. Nothing is in the map until Apply.
   */
  void proposeFill(final Surface side) {
    commit();
    whenHeld(
        () -> {
          final Optional<Proposal> before = proposal;
          proposal =
              Optional.of(
                  new FillProposal(
                      side,
                      new Random().nextLong(),
                      before.map(Proposal::from).orElse(mode == Mode.POINTS ? mode : stepMode())));
          if (project.getFiles().land().isEmpty()) {
            proposal = before;
            Dialogs.toast(page, "! " + noPicture.orElse("No picture to fill yet."));
          } else if (proposedPoints().isEmpty()) {
            proposal = before;
            Dialogs.toast(
                page,
                side == Surface.LAND
                    ? "No land left without points"
                    : "No sea left without points");
          } else {
            mode = Mode.POINTS;
            if (before.isPresent()) {
              fillPage();
            }
            showing();
          }
        });
  }

  /** The points Fill proposes now, beside the map's own; none without a Fill to apply. */
  List<Point> proposedPoints() {
    final Optional<BufferedImage> land = project.getFiles().land();
    if (!(proposal.orElse(null) instanceof FillProposal fill) || land.isEmpty()) {
      return List.of();
    }
    final List<Object> of = List.of(land.get(), points(), cellSize.getValue(), fill);
    if (!of.equals(proposedOf)) {
      proposedOf = of;
      proposed =
          PointCells.fill(
              land.get(),
              points(),
              (Integer) cellSize.getValue(),
              fill.side(),
              new Random(fill.seed()));
    }
    return proposed;
  }

  /**
   * Apply: what is proposed drawn into the picture as one step, Fill's points with their cells'
   * borders in it; then the result shows, without points or preview over it.
   */
  void applyProposal() {
    switch (proposal.orElse(null)) {
      case FillProposal fill ->
          drawCells(
              Stream.concat(points().stream(), proposedPoints().stream()).toList(),
              LinesOf.FILL);
      case GridProposal grid -> {
        if (grid.choice().isValid()) {
          drawGrid(grid.choice().request(), grid.side().get());
        }
      }
      case null -> {}
    }
  }

  /** Cancel: the proposal is gone and the map as it was, with the mode it came from. */
  void cancelProposal() {
    proposal.ifPresent(
        was -> {
          proposal = Optional.empty();
          mode = was.from();
          fillPage();
          paint();
        });
  }

  // a tool, step or mode chosen while one shows: it is not taken
  private void dropProposal() {
    if (proposal.isPresent()) {
      proposal = Optional.empty();
      fillPage();
    }
  }

  // how many cells each side gets from what is proposed: a point's or a grid cell's by its middle
  private Map<Surface, Long> proposedCells() {
    final Optional<BufferedImage> land = project.getFiles().land();
    if (land.isEmpty()) {
      return Map.of();
    }
    if (proposal.orElse(null) instanceof GridProposal) {
      gridPreview();
      return gridCells;
    }
    return sides(land.get(), Stream.concat(points().stream(), proposedPoints().stream()).toList());
  }

  private static Map<Surface, Long> sides(final BufferedImage land, final List<Point> points) {
    final Rectangle sheet = new Rectangle(land.getWidth(), land.getHeight());
    return points.stream()
        .filter(sheet::contains)
        .collect(
            Collectors.groupingBy(
                p -> land.getRaster().getSample(p.x, p.y, 0) != 0 ? Surface.LAND : Surface.SEA,
                Collectors.counting()));
  }

  // "About 35 sea zones.", for the sides the proposal draws on
  private String proposedCount(final Optional<Surface> side) {
    final Map<Surface, Long> cells = proposedCells();
    final List<String> counts = new ArrayList<>();
    for (final Surface each : Surface.values()) {
      final long n = cells.getOrDefault(each, 0L);
      if (side.map(each::equals).orElse(n > 0)) {
        counts.add(
            n
                + (each == Surface.LAND
                    ? n == 1 ? " territory" : " territories"
                    : n == 1 ? " sea zone" : " sea zones"));
      }
    }
    return "About " + String.join(" and ", counts) + ".";
  }

  /**
   * The proposed grid's lines over the map, only on the side chosen, at most about PREVIEW_PIXELS
   * px, made once per land and choice, with how many of its cells have their middle on each side.
   */
  private Optional<BufferedImage> gridPreview() {
    final Optional<BufferedImage> land = project.getFiles().land();
    if (!(proposal.orElse(null) instanceof GridProposal grid)
        || land.isEmpty()
        || !grid.choice().isValid()) {
      return Optional.empty();
    }
    final List<Object> of = List.of(land.get(), grid.choice().request(), grid.side().get());
    if (!of.equals(gridPreviewOf)) {
      gridPreviewOf = of;
      final Dimension sheet = new Dimension(land.get().getWidth(), land.get().getHeight());
      final List<MapPicture.DetectedTerritory> cells =
          TerritoryGrid.grid(sheet, grid.choice().request().pattern(), grid.choice().cellWidth())
              .territories();
      final double scale =
          Math.min(1, Math.sqrt(PREVIEW_PIXELS / ((double) sheet.width * sheet.height)));
      final int width = Math.max(1, (int) Math.round(sheet.width * scale));
      final int height = Math.max(1, (int) Math.round(sheet.height * scale));
      final BufferedImage lines = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
      final Graphics2D g = lines.createGraphics();
      g.scale(scale, scale);
      g.setColor(MapCanvas.MARKED);
      g.setStroke(new BasicStroke((float) (2 / scale)));
      cells.forEach(cell -> g.draw(cell.outlines().getFirst()));
      g.dispose();
      // only on the side it is drawn on
      grid.side()
          .get()
          .ifPresent(
              side -> {
                final boolean[] isLand = PointCells.sides(land.get(), width, height);
                for (int p = 0; p < isLand.length; p++) {
                  if (isLand[p] != (side == Surface.LAND)) {
                    lines.setRGB(p % width, p / width, 0);
                  }
                }
              });
      gridPreview = Optional.of(lines);
      gridCells =
          sides(land.get(), cells.stream().map(MapPicture.DetectedTerritory::center).toList());
    }
    return gridPreview;
  }

  /**
   * Grid's pattern and size over the map's picture; without diagonals, as drawn lines alone
   * give a square only 4 neighbours.
   */
  GridChoice gridChoice() {
    return new GridChoice(
        project.getFiles().size(),
        EnumSet.complementOf(EnumSet.of(TerritoryGrid.Pattern.SQUARES_DIAGONAL)),
        "cells");
  }

  /** The reference's card below the steps, eg for the tutorial's ring. */
  JComponent referenceLine() {
    return referenceCard;
  }

  /** The steps' buttons in the panel, in their order, eg for the tutorial's ring. */
  List<Component> stepRows() {
    return List.copyOf(stepButtons.values());
  }

  /** The steps' badges and their plain words for screen readers; they follow undo. */
  private void showSteps() {
    for (final Step each : Step.values()) {
      final JToggleButton button = stepButtons.get(each);
      final int number = each.ordinal() + 1;
      final boolean finished = isDone(each);
      button.setText(each.title);
      // the chosen step's row with a little of its color; a step still to come quieter
      final boolean quiet = each != step && !finished;
      button.putClientProperty(
          FlatClientProperties.STYLE,
          "font: +2 "
              + (quiet ? "$defaultFont" : "$semibold.font")
              + "; arc: 10; margin: 6,8,6,8;"
              + (quiet ? " foreground: $Editor.secondaryText;" : "")
              + " toolbar.selectedBackground: "
              + Theme.convertColorToHex(each.tone())
              + "; toolbar.selectedForeground: $Label.foreground");
      button.setIcon(
          new StepBadge(
              number,
              each == step
                  ? StepBadge.Look.CHOSEN
                  : finished ? StepBadge.Look.DONE : StepBadge.Look.OPEN,
              each.color()));
      // the plain words for screen readers and tests, as the badge is a picture
      button
          .getAccessibleContext()
          .setAccessibleName("Step " + number + ": " + each.title + (finished ? ", done" : ""));
    }
    stepButtons.get(step).setSelected(true);
  }

  /**
   * A step's round number badge: the chosen one's number on the step's color, a ✓ white on the
   * success color for one done, else the number in a thin outline. Drawn, so it costs no picture.
   */
  record StepBadge(int number, Look look, Color color) implements Icon {
    enum Look {
      CHOSEN,
      DONE,
      OPEN
    }

    static int size() {
      return UIScale.scale(24);
    }

    @Override
    public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
      final Graphics2D g2 = (Graphics2D) g.create();
      try {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        final int size = size();
        g2.translate(x, y);
        switch (look) {
          case CHOSEN -> {
            g2.setColor(color);
            g2.fill(new Ellipse2D.Float(0, 0, size, size));
            drawNumber(g2, c, Theme.textOn(color));
          }
          case DONE -> {
            g2.setColor(Theme.getSuccessColor());
            g2.fill(new Ellipse2D.Float(0, 0, size, size));
            g2.setColor(Color.WHITE);
            g2.setStroke(
                new BasicStroke(
                    UIScale.scale(2f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            final Path2D.Float check = new Path2D.Float();
            check.moveTo(size * 0.28f, size * 0.52f);
            check.lineTo(size * 0.44f, size * 0.68f);
            check.lineTo(size * 0.73f, size * 0.36f);
            g2.draw(check);
          }
          case OPEN -> {
            final float line = UIScale.scale(1f);
            g2.setColor(Theme.getSecondaryTextColor());
            g2.setStroke(new BasicStroke(line));
            g2.draw(new Ellipse2D.Float(line / 2, line / 2, size - line, size - line));
            drawNumber(g2, c, Theme.getSecondaryTextColor());
          }
        }
      } finally {
        g2.dispose();
      }
    }

    private void drawNumber(final Graphics2D g2, final Component c, final Color color) {
      final Font font = c.getFont().deriveFont(Font.BOLD);
      final FontMetrics metrics = c.getFontMetrics(font);
      final String text = String.valueOf(number);
      final int size = size();
      g2.setFont(font);
      g2.setColor(color);
      g2.drawString(
          text,
          (size - metrics.stringWidth(text)) / 2f,
          (size - metrics.getHeight()) / 2f + metrics.getAscent());
    }

    @Override
    public int getIconWidth() {
      return size();
    }

    @Override
    public int getIconHeight() {
      return size();
    }
  }

  /**
   * Whether a step is done: land painted or found, borders drawn or territories made, the sea
   * divided into zones; the others are never done, as nothing tells their end.
   */
  private boolean isDone(final Step asked) {
    final List<MapProject.Kind> drawn =
        project.drawnStrokes().stream().map(MapProject.Stroke::kind).toList();
    return switch (asked) {
      case LAND_AND_SEA -> drawn.contains(MapProject.Kind.PAINTED) || hasLand();
      case TERRITORIES -> drawn.contains(MapProject.Kind.DRAWN) || project.getFiles().hasOutlines();
      // two sea zones of some size: a lake beside the sea divides nothing
      case SEA_ZONES -> areas.filter(DrawAreas::dividesSea).isPresent();
      case LOOK, DONE -> false;
    };
  }

  /** Whether the map has land: a set bit, looked at once per change. */
  private boolean hasLand() {
    final MapFiles files = project.getFiles();
    if (landLookedAt != files) {
      landLookedAt = files;
      // the land is a bit per pixel, land set (MapFiles.land): any byte not 0 has land
      hasLand =
          files
              .land()
              .map(land -> anySet(((DataBufferByte) land.getRaster().getDataBuffer()).getData()))
              .orElse(false);
    }
    return hasLand;
  }

  /** Whether lines were drawn across the sea, as dividing it into zones does. */
  private boolean seaDivided() {
    final MapFiles files = project.getFiles();
    if (seaLookedAt != files) {
      seaLookedAt = files;
      seaDivided =
          files.land().map(land -> linesAtSea(land, project.drawnStrokes())).orElse(false);
    }
    return seaDivided;
  }

  /**
   * Whether the drawn strokes cover more sea than a border's end at the coast does: their areas
   * filled into bits of the land's layout, counted where the land has none.
   */
  static boolean linesAtSea(final BufferedImage land, final List<MapProject.Stroke> strokes) {
    final List<Area> drawn =
        strokes.stream()
            .filter(each -> each.kind() == MapProject.Kind.DRAWN)
            .map(MapProject.Stroke::area)
            .toList();
    if (drawn.isEmpty()) {
      return false;
    }
    // stroke by stroke within its own bounds, as a sheet may be far too big for a copy
    final Rectangle sheet = new Rectangle(land.getWidth(), land.getHeight());
    int atSea = 0;
    for (final Area each : drawn) {
      final Rectangle box = each.getBounds().intersection(sheet);
      if (box.isEmpty()) {
        continue;
      }
      final BufferedImage lines =
          new BufferedImage(box.width, box.height, BufferedImage.TYPE_BYTE_BINARY);
      final Graphics2D g = lines.createGraphics();
      g.setColor(Color.WHITE);
      g.translate(-box.x, -box.y);
      g.fill(each);
      g.dispose();
      for (int y = 0; y < box.height && atSea <= SEA_LINE_PIXELS; y++) {
        for (int x = 0; x < box.width; x++) {
          if (lines.getRaster().getSample(x, y, 0) != 0
              && land.getRaster().getSample(box.x + x, box.y + y, 0) == 0) {
            atSea++;
          }
        }
      }
      if (atSea > SEA_LINE_PIXELS) {
        break;
      }
    }
    return atSea > SEA_LINE_PIXELS;
  }

  private static boolean anySet(final byte[] bits) {
    for (final byte b : bits) {
      if (b != 0) {
        return true;
      }
    }
    return false;
  }

  /**
   * A step chosen: its controls shown and the paint, tool or mode it starts with chosen, as the
   * step is what is painted; what is typed or stepped to is taken first.
   */
  void chooseStep(final Step chosenStep) {
    takeStrength();
    commit();
    // an area chosen in one step is not open in another, eg land in Sea zones
    chosenArea = Optional.empty();
    joining = Optional.empty();
    proposal = Optional.empty();
    // there may be room now
    noAreas = Optional.empty();
    step = chosenStep;
    switch (chosenStep) {
      case LAND_AND_SEA -> startPainting(Paint.LAND, Tool.BRUSH);
      case TERRITORIES -> startPainting(Paint.BORDER, Tool.BRUSH);
      case SEA_ZONES -> startPainting(Paint.BORDER, Tool.LINE);
      case LOOK -> mode = lookMode;
      // the map rests: nothing to paint while Done is next
      case DONE -> startPainting(paint, tool);
    }
    fillPage();
    showing();
  }

  /** A preference's key for the map, by its folder, which may be longer than a key may be. */
  static Optional<String> mapKey(final MapProject map) {
    return map.getFiles().folder().map(DrawEditor::mapKey);
  }

  /** The key of the map whose files lie in the folder, eg of one not open. */
  static String mapKey(final Path folder) {
    return Integer.toHexString(folder.toAbsolutePath().normalize().toString().hashCode());
  }

  private void startPainting(final Paint with, final Tool by) {
    paint = with;
    tool = by;
    mode = Mode.PAINT;
  }

  /** What the map does now, eg for a test. */
  Mode chosenMode() {
    return mode;
  }

  // step 4: where its tools are, what to do first there, and what its panel says with none chosen
  static final String TOOLBAR_ABOVE = "Use the toolbar above the map";
  static final String ADD_FIRST =
      "Choose Add text, Add stamp, Add picture or Add river above, then click on the map.";
  static final String NOTHING_CHOSEN =
      "Nothing chosen: add something with the toolbar above, or click a label on the map.";

  /** Whether a label, stamp, picture or river is chosen to add and waits for its click. */
  boolean isPlacing() {
    return adding.isPresent();
  }

  /** The step chosen, eg for a test. */
  Step chosenStep() {
    return step;
  }

  /** The chosen label's or picture's fields, each change one step. */
  private void fillItem(final Labels.Item item) {
    switch (item) {
      case Labels.Text text -> {
        final JTextArea words = new JTextArea(text.text(), 2, 16);
        words.setLineWrap(true);
        words.setWrapStyleWord(true);
        words.getAccessibleContext().setAccessibleName("Text");
        words.addFocusListener(
            new FocusAdapter() {
              @Override
              public void focusLost(final FocusEvent e) {
                commit();
              }
            });
        typed = Optional.of(words);
        final JComboBox<Labels.Preset> font = new JComboBox<>(Labels.Preset.values());
        font.setSelectedItem(text.preset());
        font.addActionListener(
            e -> {
              final Labels.Preset preset = (Labels.Preset) font.getSelectedItem();
              nextPreset = preset;
              // a preset brings its size and color, as that is what makes it
              changeText(t -> new Labels.Text(t.at(), t.text(), preset, preset.size, preset.color));
              fillPage();
            });
        page.section(Theme.newCapsLabel("Chosen text"))
            .field("Text", new JScrollPane(words))
            .field("Font", font)
            .number(
                "Size",
                Form.newNumber(
                    text.size(),
                    4,
                    400,
                    size -> changeText(t -> t.withSize(size))))
            .field(
                "Color",
                colorRow(
                    text.color(), "Color of the text", c -> changeText(t -> t.withColor(c))))
            .remove("Remove text", this::removeChosen);
      }
      case Labels.Stamp stamp -> {
        final JComboBox<Labels.Stamp.Kind> kind = new JComboBox<>(Labels.Stamp.Kind.values());
        kind.setSelectedItem(stamp.kind());
        kind.addActionListener(
            e -> {
              final Labels.Stamp.Kind to = (Labels.Stamp.Kind) kind.getSelectedItem();
              // its color, as a forest is green; the size stays, as the map maker set it
              changeStamp(s -> s.withKind(to).withColor(to.color));
              fillPage();
            });
        page.section(Theme.newCapsLabel("Chosen stamp"))
            .field("Stamp", kind)
            .number(
                "Size",
                Form.newNumber(stamp.size(), 4, 400, size -> changeStamp(s -> s.withSize(size))))
            .field(
                "Color",
                colorRow(
                    stamp.color(), "Color of the stamp", c -> changeStamp(s -> s.withColor(c))))
            .remove("Remove stamp", this::removeChosen);
      }
      case Labels.Picture picture -> {
        final boolean missing =
            layer().pictures().getOrDefault(picture.file(), Optional.empty()).isEmpty();
        page.section(Theme.newCapsLabel("Chosen picture"))
            .note(
                picture.file()
                    + (missing ? " · not found in " + Labels.PICTURES : " in " + Labels.PICTURES))
            .number(
                "Scale %",
                Form.newNumber(
                    (int) Math.round(picture.scale() * 100),
                    1,
                    1000,
                    percent ->
                        shown
                            .filter(Labels.Picture.class::isInstance)
                            .map(Labels.Picture.class::cast)
                            .ifPresent(p -> change(p.withScale(percent / 100.0)))))
            .remove("Remove picture", this::removeChosen);
      }
      case Labels.River river ->
          page.section(Theme.newCapsLabel("Chosen river"))
              .note("Look only: the game shows it in the relief, Done does not see it")
              .number(
                  "Width",
                  Form.newNumber(
                      river.width(), 1, 200, width -> changeRiver(r -> r.withWidth(width))))
              .field(
                  "Color",
                  colorRow(
                      river.color(),
                      "Color of the river",
                      c -> changeRiver(r -> r.withColor(c))))
              .remove("Remove river", this::removeChosen);
    }
  }

  private void changeRiver(final UnaryOperator<Labels.River> changed) {
    if (shown.orElse(null) instanceof Labels.River river) {
      change(changed.apply(river));
    }
  }

  /** The chosen text changed by the function, with what is typed in its field. */
  private void changeText(final UnaryOperator<Labels.Text> changed) {
    if (shown.orElse(null) instanceof Labels.Text text) {
      // with the words typed, which are no step yet
      change(changed.apply(text.withText(typed.map(JTextArea::getText).orElse(text.text()))));
    }
  }

  private void changeStamp(final UnaryOperator<Labels.Stamp> changed) {
    if (shown.orElse(null) instanceof Labels.Stamp stamp) {
      change(changed.apply(stamp));
    }
  }

  /** A swatch of the color at its own width beside "Choose…", which asks for another. */
  private JComponent colorRow(final Color now, final String title, final Consumer<Color> chosen) {
    final JButton color = new JButton("Choose…", new MapLegend.Swatch(now));
    Theme.setTertiaryButtonStyle(color);
    color.setToolTipText(title);
    color.getAccessibleContext().setAccessibleName(title);
    color.addActionListener(
        e ->
            askColor
                .apply(now, title)
                .ifPresent(
                    c -> {
                      chosen.accept(c);
                      fillPage();
                    }));
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    row.setOpaque(false);
    row.add(color);
    return row;
  }

  /** The chosen item replaced, as one step; its fields stay, as they show it already. */
  private void change(final Labels.Item to) {
    if (chosen.isEmpty()) {
      return;
    }
    final List<Labels.Item> items = new ArrayList<>(items());
    items.set(chosen.get(), to);
    shown = Optional.of(to);
    changeLabels(items);
  }

  private void removeChosen() {
    chosen.ifPresent(overlay::remove);
  }

  /** The labels as one step; the relief made here made anew where they changed. */
  private void changeLabels(final List<Labels.Item> after) {
    project.setLabels(after).ifPresent(this::remakeIn);
  }

  private List<Labels.Item> items() {
    return project.getFiles().labels().orElse(List.of());
  }

  /** The labels with their pictures, made once per change, as the map asks at every paint. */
  private Labels.Layer layer() {
    final MapFiles files = project.getFiles();
    if (layerOf != files) {
      layerOf = files;
      layer = Labels.Layer.of(files);
    }
    return layer;
  }

  /**
   * After a step, eg an undo: the chosen item's fields shown anew when it changed, none when it is
   * gone; Create relief while there is no relief made here.
   */
  private void followMap() {
    final List<Labels.Item> items = items();
    if (chosen.filter(i -> i >= items.size()).isPresent()) {
      chosen = Optional.empty();
    }
    // step 5's list follows every change, eg an undo
    if (!chosen.map(items::get).equals(shown)
        || step == Step.DONE
        || (step == Step.TERRITORIES || step == Step.SEA_ZONES)
            && !project.getFiles().nameHints().equals(namesListed)) {
      fillPage();
    }
    followAreas();
    checkPush();
    checkRedonePush();
    if (mode == Mode.ENLARGE && hasMap && enlargeFrame.isPresent() && enlargedNow().isEmpty()) {
      // the map changed under the preview, eg an undo: made anew
      paint();
    }
    followReferencePicture();
    pointsChanged();
    showSteps();
    final boolean viewed = isViewingRelief();
    followRelief();
    if (!viewed && isViewingRelief()) {
      // a relief just made in step 4: the map shows it
      paint();
    }
    showReferenceFields();
    showReferenceOnMap();
  }

  /** The relief card: its line while there is no relief made here, its look as the map's. */
  private void followRelief() {
    final MapFiles files = project.getFiles();
    reliefLine.setVisible(!files.remakesRelief());
    // a relief just made, or made in another look, is shown: that is what was asked for
    final Optional<Object> made =
        files.hasRelief()
            ? Optional.of(Look.of(files.properties()).<Object>map(look -> look).orElse("a file's"))
            : Optional.empty();
    if (reliefLooked && !made.equals(reliefMade) && made.isPresent()) {
      viewingRelief = true;
    }
    reliefLooked = true;
    reliefMade = made;
    showingCoast = true;
    showRelief.setEnabled(made.isPresent());
    showRelief.setSelected(viewingRelief && made.isPresent());
    showRelief.setToolTipText(
        made.isPresent()
            ? "The map as the game draws it; unticked, the picture the tools work on"
            : "Create relief… first");
    showingCoast = false;
    showCoast();
  }

  /** Whether step 4 shows the relief instead of a tool's picture, eg for a test. */
  boolean isViewingRelief() {
    return step == Step.LOOK && viewingRelief && project.getFiles().hasRelief();
  }

  // step 4: the map shows the relief as the game draws it, not the picture its tools work on
  private boolean viewingRelief;
  // the relief's look when last looked at, to see a new one
  private boolean reliefLooked;
  private Optional<Object> reliefMade = Optional.empty();
  private final JCheckBox showRelief = new JCheckBox("Show relief on the map");
  static final String RELIEF_VIEW =
      "The map as the game draws it: coast, terrain and labels. Choose Terrain or Labels &"
          + " pictures above to change them.";
  static final String RELIEF_RULE =
      "Steps 1 to 3 and step 4's tools show the picture they work on; step 5 shows the relief,"
          + " and so does this tick.";

  /** Step 4's relief card: why the relief counts, the coast's look, Create relief…. */
  private void buildReliefCard() {
    reliefCard.setLayout(new BoxLayout(reliefCard, BoxLayout.Y_AXIS));
    final JLabel title = new JLabel("Relief");
    title.putClientProperty(FlatClientProperties.STYLE, "font: $semibold.font");
    waves.setOpaque(false);
    waves.addActionListener(e -> setCoast());
    showRelief.setOpaque(false);
    showRelief.addActionListener(
        e -> {
          if (!showingCoast) {
            viewingRelief = showRelief.isSelected();
            showing();
          }
        });
    final JLabel rule =
        new JLabel(
            "<html><div style='width:"
                + Theme.htmlWidth(220)
                + "'>"
                + SearchList.escape(RELIEF_RULE)
                + "</div></html>");
    rule.setForeground(Theme.getSecondaryTextColor());
    final JComponent strengthRow =
        numberRow(new JLabel("Strength %"), strength, "Coast strength in percent");
    final JComponent bandRow =
        numberRow(new JLabel(MapLookEditor.BAND), band, "Band free of textures in pixels");
    bandRow.add(Help.button(MapLookEditor.BAND, MapLookEditor.BAND_HELP));
    final JComponent coverRow =
        numberRow(new JLabel(MapLookEditor.COVER), cover, "Textures cover in percent");
    coverRow.add(Help.button(MapLookEditor.COVER, MapLookEditor.COVER_HELP));
    strengthPause.setRepeats(false);
    final JButton create = new JButton("Create relief…");
    create.setToolTipText("Makes the relief anew, its look chosen in a dialog");
    create.addActionListener(e -> createRelief.run());
    final JPanel createRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    createRow.setOpaque(false);
    createRow.add(create);
    coastWhy.setVisible(false);
    for (final JComponent each :
        List.of(
            title,
            reliefLine,
            showRelief,
            rule,
            waves,
            strengthRow,
            bandRow,
            coverRow,
            coastWhy,
            createRow)) {
      each.setAlignmentX(Component.LEFT_ALIGNMENT);
      reliefCard.add(each);
      reliefCard.add(Box.createVerticalStrut(Theme.GAP_XS));
    }
  }

  /** A number of the relief's look with its label; taken after the pause or when left. */
  private JComponent numberRow(final JLabel label, final JSpinner number, final String name) {
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    row.setOpaque(false);
    label.setLabelFor(number);
    row.add(label);
    number.getAccessibleContext().setAccessibleName(name);
    final JFormattedTextField typed = ((JSpinner.DefaultEditor) number.getEditor()).getTextField();
    // each number typed counts after the pause, not each digit
    ((DefaultFormatter) typed.getFormatter()).setCommitsOnValidEdit(true);
    typed.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            takeStrength();
          }
        });
    row.add(number);
    return row;
  }

  /** The strength typed or stepped to, now rather than after the pause. */
  private void takeStrength() {
    if (strengthPause.isRunning()) {
      strengthPause.stop();
      setCoast();
    }
  }

  /**
   * The coast row as the map's look has it; usable only where a relief made here can be made
   * anew, so no look is written without its relief, and not while one is made.
   */
  private void showCoast() {
    final MapFiles files = project.getFiles();
    final Look look = Look.of(files.properties()).orElse(Look.FIRST);
    showingCoast = true;
    waves.setSelected(look.touches().contains(Touch.WAVES));
    // a strength still in its pause stays, to be taken after it
    if (!strengthPause.isRunning()) {
      strength.setValue(Math.clamp(look.strength(), 10, 100));
      band.setValue(look.band());
      cover.setValue(look.cover());
      strengthPause.stop();
    }
    showingCoast = false;
    final Optional<String> why = whyNoCoast(files);
    waves.setEnabled(why.isEmpty());
    waves.setToolTipText(why.orElse("Wave lines in the sea along the coasts"));
    strength.setEnabled(why.isEmpty());
    band.setEnabled(why.isEmpty());
    band.setToolTipText(why.orElse("A band at the land's borders kept free of textures"));
    cover.setEnabled(why.isEmpty());
    cover.setToolTipText(why.orElse("How much textures hide the owner's color"));
    // in words, not only in a tool tip of a control that is off
    coastWhy.setText(
        "<html><div style='width:"
            + Theme.htmlWidth(220)
            + "'>"
            + why.map(SearchList::escape).orElse("")
            + "</div></html>");
    coastWhy.setVisible(why.isPresent());
    strength.setToolTipText(
        why.orElse("How strongly coast lines, shadows and raised land are drawn"));
  }

  private Optional<String> whyNoCoast(final MapFiles files) {
    if (makingCoast) {
      return Optional.of("Making the relief in this look…");
    }
    if (!files.hasRelief()) {
      return Optional.of("Create relief… first, then change these.");
    }
    if (!files.showsRelief()) {
      return Optional.of("The relief is hidden: Map look shows it again after Done");
    }
    if (Look.of(files.properties()).isEmpty()) {
      return Optional.of("The relief was not made here: Create relief… makes one with these");
    }
    return files.drawsInPlace()
        ? Optional.of("The picture is too big to make the relief anew here: use Create relief…")
        : Optional.empty();
  }

  /**
   * The coast row's look, the texture kept: the whole relief made in it in the background, as
   * the coast is everywhere, then relief and look taken as one step if the map is still the same.
   */
  private void setCoast() {
    final MapFiles files = project.getFiles();
    if (showingCoast || whyNoCoast(files).isPresent()) {
      return;
    }
    final Look now = Look.of(files.properties()).orElse(Look.FIRST);
    final Set<Touch> touches = EnumSet.noneOf(Touch.class);
    touches.addAll(now.touches());
    if (waves.isSelected()) {
      touches.add(Touch.WAVES);
    } else {
      touches.remove(Touch.WAVES);
    }
    final Look to =
        new Look(
                (Integer) strength.getValue(),
                touches,
                (Integer) band.getValue(),
                (Integer) cover.getValue())
            // Map look's border line stays: this card does not show it
            .withBorder(now.border(), now.borderColor());
    if (to.equals(now)) {
      return;
    }
    final Game game = project.game();
    makingCoast = true;
    showCoast();
    makeInBackground.accept(
        () -> MapLookEditor.wholeRelief(files, game, to),
        made -> {
          makingCoast = false;
          if (made.isEmpty()) {
            Dialogs.toast(page, "! The relief could not be made in this look");
          } else if (!project.takeRelief(game, files, made.get(), to)) {
            Dialogs.toast(page, "! The map changed while the relief was made: choose again");
          }
          showCoast();
        });
  }

  /** Makes the work in the background, then hands its result on the Swing thread. */
  private static <T> void inBackground(
      final Callable<T> work, final Consumer<Optional<T>> done) {
    new SwingWorker<T, Void>() {
      @Override
      protected T doInBackground() throws Exception {
        return work.call();
      }

      @Override
      protected void done() {
        try {
          done.accept(Optional.of(get()));
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          done.accept(Optional.empty());
        } catch (final ExecutionException e) {
          log.warn("Could not finish in the background", e.getCause());
          done.accept(Optional.empty());
        }
      }
    }.execute();
  }

  /** Add text: the next click on the map places a text in the font chosen last. */
  void startText() {
    startAdding(Labels.Text.of(new Point(), "Name", nextPreset));
  }

  /** Add river: the next line drawn on the map, dragged or clicked point by point, is a river. */
  void startRiver() {
    startAdding(Labels.River.of(List.of(new Point(), new Point())));
  }

  /** A river's line drawn on the map: a river along it, chosen, as one step. */
  void riverDrawn(final List<Point> line) {
    commit();
    added(Labels.River.of(line));
    map.repaint();
  }

  /** The item added as one step and chosen, its fields shown; the map chooses again. */
  private void added(final Labels.Item item) {
    final List<Labels.Item> items = new ArrayList<>(items());
    items.add(item);
    adding = Optional.empty();
    changeLabels(items);
    chosen = Optional.of(items().size() - 1).filter(i -> i >= 0);
    fillPage();
    typed.ifPresent(
        words -> {
          words.requestFocusInWindow();
          words.selectAll();
        });
    paint();
  }

  /** The stamps with their icons; the one chosen is placed by the next click. */
  private JPopupMenu stampsMenu() {
    final JPopupMenu menu = new JPopupMenu();
    for (final Labels.Stamp.Kind kind : Labels.Stamp.Kind.values()) {
      final JMenuItem item = new JMenuItem(kind.title, new ImageIcon(Labels.icon(kind)));
      item.addActionListener(e -> startStamp(kind));
      menu.add(item);
    }
    return menu;
  }

  /** Add stamp: the next click on the map places a stamp of the kind. */
  void startStamp(final Labels.Stamp.Kind kind) {
    startAdding(Labels.Stamp.of(new Point(), kind));
  }

  /**
   * Add picture: a picture chosen is copied into draw/pictures at once, outside undo, as other
   * imports are; the next click on the map places it.
   */
  private void addPicture() {
    final Optional<Path> folder = project.getFolder();
    if (folder.isEmpty()) {
      Dialogs.toast(page, "! Save the map first: its pictures go into its folder");
      return;
    }
    final Optional<String> noLabels = project.whyNoLabels();
    if (noLabels.isPresent()) {
      Dialogs.warn(page, "Add picture", noLabels.get());
      return;
    }
    MapMakerWindow.chooseFileToOpen(
            page,
            "Choose a picture to place on the map",
            MapFolder.chooserStart(folder, Labels.PICTURES),
            "png",
            "gif",
            "jpg",
            "jpeg")
        .ifPresent(
            file -> {
              try {
                if (ImageIO.read(file.toFile()) == null) {
                  throw new IOException("It is no png, gif or jpg picture.");
                }
                startAdding(
                    new Labels.Picture(
                        new Point(),
                        NotesEditor.pictureIn(folder.get().resolve(Labels.PICTURES), file),
                        1));
              } catch (final IOException e) {
                Dialogs.warn(
                    page,
                    "Picture",
                    "Could not take " + file.getFileName() + ".\n" + e.getMessage());
              }
            });
  }

  /** Copy labels from another map: a map folder chosen, its labels copied in, else why not. */
  private void copyLabels() {
    final Optional<Path> folder = project.getFolder();
    if (folder.isEmpty()) {
      Dialogs.toast(page, "! Save the map first: its pictures go into its folder");
      return;
    }
    final Optional<String> noLabels = project.whyNoLabels();
    if (noLabels.isPresent()) {
      Dialogs.warn(page, "Copy labels", noLabels.get());
      return;
    }
    final Path root = MapFolder.rootOf(folder.get());
    MapMakerWindow.chooseFolder(
            page,
            "Choose the map to copy labels from",
            Optional.ofNullable(root.getParent()).orElse(root))
        .ifPresent(
            from ->
                copyLabelsFrom(from).ifPresent(why -> Dialogs.warn(page, "Copy labels", why)));
  }

  /**
   * The labels of the map in the folder added as one step, scaled by this map's size to its own;
   * the pictures they name copied into this map's {@value Labels#PICTURES} at once, outside undo
   * as other imports are, under a free name where one of the name differs. A picture that is not
   * in its pictures folder or does not read is left out, and the toast says how many.
   *
   * @return why nothing was copied; empty when the labels were
   */
  Optional<String> copyLabelsFrom(final Path chosen) {
    final Optional<Path> folder = project.getFolder();
    if (folder.isEmpty()) {
      return Optional.of("Save the map first: its pictures go into its folder.");
    }
    final Optional<String> noLabels = project.whyNoLabels();
    if (noLabels.isPresent()) {
      return noLabels;
    }
    final Path root = MapFolder.rootOf(chosen);
    // the labels lie beside map.properties: where chosen, at the map's top or in its map/ folder
    final Optional<Path> from =
        Stream.of(chosen, root, root.resolve("map"))
            .filter(f -> Files.isRegularFile(f.resolve(Labels.FILE)))
            .findFirst();
    if (from.isEmpty()) {
      return Optional.of(
          "There is no " + Labels.FILE + " in " + chosen.getFileName() + ": it has no labels.");
    }
    if (sameFolder(from.get(), folder.get())) {
      return Optional.of("That is this map: its labels are here already.");
    }
    final Optional<List<Labels.Item>> read = Labels.read(from.get());
    if (read.isEmpty()) {
      return Optional.of("Its " + Labels.FILE + " does not read, so nothing was copied.");
    }
    if (read.get().isEmpty()) {
      return Optional.of("Its " + Labels.FILE + " has no labels.");
    }
    // every picture checked before any is copied, so a bad one leaves no copies behind
    final List<Labels.Item> taken = new ArrayList<>();
    final List<Optional<Path>> files = new ArrayList<>();
    for (final Labels.Item item : read.get()) {
      final Optional<Path> file =
          item instanceof Labels.Picture p
              ? readablePicture(from.get(), p.file())
              : Optional.empty();
      if (!(item instanceof Labels.Picture) || file.isPresent()) {
        taken.add(item);
        files.add(file);
      }
    }
    final int skipped = read.get().size() - taken.size();
    if (taken.isEmpty()) {
      return Optional.of("None of its pictures could be read, so nothing was copied.");
    }
    final Path into = folder.get().resolve(Labels.PICTURES);
    final List<Labels.Item> copied = new ArrayList<>();
    try {
      for (int i = 0; i < taken.size(); i++) {
        copied.add(
            taken.get(i) instanceof Labels.Picture p
                ? new Labels.Picture(
                    p.at(), NotesEditor.pictureIn(into, files.get(i).orElseThrow()), p.scale())
                : taken.get(i));
      }
    } catch (final IOException e) {
      return Optional.of("Could not copy its pictures.\n" + e.getMessage());
    }
    final Dimension size = project.getFiles().size();
    final Dimension theirs = MapFiles.sizeIn(from.get()).orElse(size);
    final List<Labels.Item> items = new ArrayList<>(items());
    items.addAll(
        Labels.scaled(
            copied,
            size.width / (double) theirs.width,
            size.height / (double) theirs.height));
    changeLabels(items);
    Dialogs.toast(
        page,
        "✓ Copied "
            + copied.size()
            + " labels from "
            + chosen.getFileName()
            + (skipped == 0 ? "" : "; " + skipped + " pictures left out, not found or unread"));
    return Optional.empty();
  }

  private static boolean sameFolder(final Path one, final Path other) {
    try {
      return Files.isSameFile(one, other);
    } catch (final IOException e) {
      return false;
    }
  }

  /**
   * The picture's file in the other map's pictures folder, if it is really there, also behind
   * links, and reads as a picture; the name comes from that map's file.
   */
  private static Optional<Path> readablePicture(final Path map, final String name) {
    try {
      final Optional<Path> file = Labels.pictureFile(map, name);
      if (file.isEmpty() || !Files.isRegularFile(file.get())) {
        return Optional.empty();
      }
      final Path pictures = map.resolve(Labels.PICTURES).toRealPath();
      return file.get().toRealPath().startsWith(pictures)
              && ImageIO.read(file.get().toFile()) != null
          ? file
          : Optional.empty();
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  private void startAdding(final Labels.Item item) {
    commit();
    adding = Optional.of(item);
    mode = Mode.LABELS;
    lookMode = Mode.LABELS;
    showing();
  }

  /**
   * The rows above the map: the step as a heading, beside which the map's zoom stands; below it
   * Land and Sea, the tools, Terrain and Labels & pictures, Terrain's texture and Size, each shown
   * in the step it paints in, by glyph and name, short of room by glyph; below them Shape's or
   * Points' fields.
   */
  private void buildTools() {
    // no gap between them: only the chosen one has a frame, and ten keep their names at 1280 px
    tools.setLayout(new FlowLayout(FlowLayout.LEFT, 0, 0));
    tools.add(Theme.newToolHeading(stepBadge, stepHeading, stepDoes));
    for (final Paint chosen : List.of(Paint.LAND, Paint.SEA)) {
      // they say what every tool paints: their glyph filled in the color it paints
      final JToggleButton button = Theme.newStepTool(chosen.title, chosen.glyph);
      Theme.setMapToolIcon(
          button,
          Optional.of(new MakerIcon(chosen.glyph, Theme.MAP_TOOL_ICON).filled(chosen.color())),
          chosen.glyph);
      button.setToolTipText(chosen.tip);
      button.addActionListener(e -> choose(chosen, tool));
      paintGroup.add(button);
      paintButtons.put(chosen, button);
      tools.add(button);
    }
    tools.add(paintGap);
    for (final Tool chosen : Tool.values()) {
      final JToggleButton button = Theme.newStepTool(chosen.title, chosen.glyph);
      // until its step shows it, which says what it does there
      button.setToolTipText(chosen.tip());
      button.addActionListener(e -> choose(paint, chosen));
      toolGroup.add(button);
      toolButtons.put(chosen, button);
      tools.add(button);
    }
    buildEnlarge();
    joinTool.addActionListener(e -> chooseJoin());
    toolGroup.add(joinTool);
    tools.add(joinTool);
    ownTerritory.setToolTipText("No part of its territory any more: it loses the shared name");
    ownTerritory.addActionListener(e -> partJoined());
    namesTool.addActionListener(e -> chooseNames());
    toolGroup.add(namesTool);
    tools.add(namesTool);
    tools.add(terrainChoice);
    tools.add(labelsChoice);
    // each number typed counts, so the next stroke has it
    ((DefaultFormatter) ((JSpinner.DefaultEditor) size.getEditor()).getTextField().getFormatter())
        .setCommitsOnValidEdit(true);
    ((JSpinner.DefaultEditor) size.getEditor()).getTextField().setColumns(4);
    size.setMaximumSize(size.getPreferredSize());
    size.setToolTipText("The brush's width in the picture's pixels");
    size.getAccessibleContext().setAccessibleName("Brush size in pixels");
    size.addChangeListener(e -> paint());
    Theme.setNamedMapToolStyle(terrainMenu, Glyph.BRUSH);
    terrainMenu.getAccessibleContext().setAccessibleName("Texture to paint");
    terrainMenu.addActionListener(
        e -> texturesMenu().show(terrainMenu, 0, terrainMenu.getHeight()));
    showTexture();
    tools.add(terrainGap);
    tools.add(terrainMenu);
    buildPointTools();
    ((DefaultFormatter)
            ((JSpinner.DefaultEditor) moveSize.getEditor()).getTextField().getFormatter())
        .setCommitsOnValidEdit(true);
    ((JSpinner.DefaultEditor) moveSize.getEditor()).getTextField().setColumns(4);
    moveSize.setMaximumSize(moveSize.getPreferredSize());
    moveSize.setToolTipText("Across the circle that moves along, in the picture's pixels");
    moveSize.getAccessibleContext().setAccessibleName("Move borders size in pixels");
    moveSize.addChangeListener(e -> paint());
  }

  /**
   * A tool's fields for the pill over the map, after its sentence, eg Size and its number; they
   * are the same ones for every tool, so a number typed stays.
   */
  private static JComponent fields(final JComponent... parts) {
    final JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    fields.setOpaque(false);
    for (final JComponent part : parts) {
      part.setVisible(true);
      fields.add(part);
    }
    return fields;
  }

  // what the chosen paint and tool have to set: Size for a brush, the shape for Shape
  private JComponent toolFields() {
    if (paint != Paint.BORDER && tool == Tool.BRUSH) {
      return fields(sizeLabel, size);
    }
    if (paint != Paint.BORDER && tool == Tool.LINE) {
      return fields(sizeLabel, size, borders.lineShape);
    }
    if (paint != Paint.BORDER) {
      return switch (tool) {
        case POLYGON -> fields(borders.lineShape);
        case SHAPE -> fields(borders.shapeTools);
        default -> new JLabel();
      };
    }
    return switch (tool) {
      case LINE, POLYGON -> fields(borders.lineShape, borders.lineLook);
      case ERASER -> fields(sizeLabel, borders.eraserSize);
      case MOVE -> fields(sizeLabel, moveSize);
      case SHAPE -> fields(borders.shapeTools, borders.lineLook);
      default -> fields(borders.lineLook);
    };
  }

  /**
   * Clear above the map; Fill land and Fill sea with Cell size are in the panel, Draw these borders
   * in the banner.
   */
  private void buildPointTools() {
    pointTools.setOpaque(false);
    cellSize.setToolTipText("Fill's distance between points, in the picture's pixels");
    cellSize.getAccessibleContext().setAccessibleName("Cell size in pixels");
    ((DefaultFormatter)
            ((JSpinner.DefaultEditor) cellSize.getEditor()).getTextField().getFormatter())
        .setCommitsOnValidEdit(true);
    cellSize.setMaximumSize(cellSize.getPreferredSize());
    final JButton clear = new JButton("Clear");
    clear.setToolTipText("Takes every point away");
    clear.addActionListener(e -> clearPoints());
    Theme.setTertiaryButtonStyle(clear);
    pointTools.add(clear);
    drawCells.setToolTipText("Draws the lines between the cells into the picture, as one step");
    drawCells.addActionListener(e -> drawPoints());
    Theme.setPrimaryButtonStyle(applyProposed);
    applyProposed.setToolTipText("Draws what the map shows into the picture, as one step");
    applyProposed.addActionListener(e -> applyProposal());
    // Fill's preview follows the cell size at once
    cellSize.addChangeListener(
        e -> {
          if (proposal.isPresent()) {
            paint();
            map.repaint();
          }
        });
  }

  /**
   * The textures as tiles, as Territories' Paint › Textures has them, then No terrain; the tiles
   * are items of the menu itself, in its grid, so the arrow keys reach them and a click closes it.
   */
  JPopupMenu texturesMenu() {
    final JPopupMenu menu = new JPopupMenu();
    menu.setLayout(new GridBagLayout());
    final GridBagConstraints cell = new GridBagConstraints();
    final MapFiles files = project.getFiles();
    final List<String> names = Textures.names(files);
    for (int i = 0; i < names.size(); i++) {
      final String name = names.get(i);
      final Optional<ImageIcon> picture =
          Textures.icon(files, name, groundOf(name))
              .map(ImageIcon::new);
      // a picture that does not read: its name instead
      final JMenuItem tile = new JMenuItem(picture.isPresent() ? "" : name);
      picture.ifPresent(tile::setIcon);
      tile.setToolTipText(name);
      tile.getAccessibleContext().setAccessibleName(name);
      tile.addActionListener(e -> chooseTexture(Optional.of(name)));
      cell.gridx = i % TILE_COLUMNS;
      cell.gridy = i / TILE_COLUMNS;
      menu.add(tile, cell);
    }
    final GridBagConstraints row = new GridBagConstraints();
    row.gridx = 0;
    row.gridwidth = GridBagConstraints.REMAINDER;
    row.fill = GridBagConstraints.HORIZONTAL;
    row.weightx = 1;
    menu.add(new JPopupMenu.Separator(), row);
    final JMenuItem none = new JMenuItem("No terrain");
    none.setToolTipText("Takes painted terrain away");
    none.addActionListener(e -> chooseTexture(Optional.empty()));
    menu.add(none, row);
    final Optional<Path> folder = files.folder();
    final JMenuItem own = new JMenuItem("Import texture…");
    own.setEnabled(folder.isPresent());
    own.setToolTipText(
        folder.isPresent()
            ? "Copies a picture into the map's textures folder; it is repeated over the terrain"
            : "Save the map first: the picture goes into its folder.");
    folder.ifPresent(f -> own.addActionListener(e -> importTexture(f)));
    menu.add(own, row);
    return menu;
  }

  /** Import texture…: a picture copied into the map's textures folder, then painted with. */
  private void importTexture(final Path folder) {
    TerritoriesEditor.askTexture(page, folder)
        .ifPresent(texture -> chooseTexture(Optional.of(texture)));
  }

  /** Chooses what the terrain brush paints, eg for a test; none takes terrain away. */
  void chooseTexture(final Optional<String> chosen) {
    texture = chosen;
    showTexture();
    mode = Mode.TERRAIN;
    lookMode = Mode.TERRAIN;
    showing();
  }

  /** The chosen texture's tile on the terrain button; none for No terrain. */
  private void showTexture() {
    Theme.renameMapTool(terrainMenu, texture.orElse("No terrain") + " ▾");
    Theme.setMapToolIcon(
        terrainMenu,
        texture
            .flatMap(t -> Textures.icon(project.getFiles(), t, groundOf(t)))
            .map(tile -> new ImageIcon(tile.getScaledInstance(ICON, ICON, Image.SCALE_SMOOTH))),
        Glyph.BRUSH);
  }

  /** The color a texture's tile lies on: a sea's on the sea, the rest on land. */
  private static Color groundOf(final String texture) {
    return texture.endsWith(" sea") ? MapCanvas.SEA : MapCanvas.LAND;
  }

  @Override
  public String title() {
    return "Draw";
  }

  @Override
  public String hint() {
    return "Follow the steps below: each step shows its tools above the map. Done makes the"
        + " territories.";
  }

  @Override
  public String files() {
    return "the map's picture (baseTiles), draw/land.png, draw/terrain.png, draw/names.txt"
        + " and draw/labels.txt with draw/pictures, which the game does"
        + " not read";
  }

  @Override
  public Glyph glyph() {
    return Glyph.BRUSH;
  }

  @Override
  public JComponent page() {
    return scroll;
  }

  @Override
  public boolean usesMap() {
    return true;
  }

  @Override
  public boolean hasTitle() {
    return false;
  }

  @Override
  public void showing() {
    map.useFor(MapMode.GAME, tools, territory -> {});
    hasMap = true;
    followReferencePicture();
    showReferenceOnMap();
    paint();
  }

  @Override
  public void commit() {
    // the window commits before undo and redo: a strength, band or cover still in its pause would
    // make a relief of the map as it was, so it is dropped, the row showing the map's look again;
    // said, as typed input is never dropped silently
    if (strengthPause.isRunning()) {
      Dialogs.toast(page, "! The relief's new look not taken: choose it again");
    }
    strengthPause.stop();
    showCoast();
    takeReference();
    if (typed.isPresent()
        && shown.orElse(null) instanceof Labels.Text text
        && !typed.get().getText().equals(text.text())) {
      change(text.withText(typed.get().getText()));
    }
    commitTerritoryName();
    concludeCheck();
  }

  /**
   * What the map does for the mode, paint and tool chosen, with its banner, once the picture is
   * held to paint into; else why it cannot paint.
   */
  private void paint() {
    if (mode != Mode.ENLARGE) {
      // Enlarge was left, eg for a tool: nothing holds its part's rasters and the map of then
      enlargeFrame = Optional.empty();
      enlarged = Optional.empty();
    }
    showChoices();
    followRelief();
    followAreas();
    if (mode == Mode.REFERENCE) {
      adding = Optional.empty();
      map.showOverlay(referenceOverlay);
      map.editOverlay();
      map.showPill(
          "Moves the reference",
          step.color(),
          "Drag to move the reference picture, turn the wheel to scale it.",
          new JLabel(),
          this::stopMovingReference);
      return;
    }
    if (mode == Mode.TAKE) {
      adding = Optional.empty();
      // the picture held now, so a take need not wait for it
      if (project.getFiles().picture().isEmpty()) {
        preparePicture();
      }
      map.showOverlay(selectionOverlay);
      map.pickAreas(this::picked);
      map.showPill(
          "Selects in the reference",
          step.color(),
          "Click a country to select it by its color, Shift+click to add one, or drag around an"
              + " area.",
          takeTools,
          this::stopMovingReference);
      return;
    }
    if (step == Step.DONE) {
      adding = Optional.empty();
      stop();
      map.hideBanner();
      // what Done needs held, also when Draw opens at this step
      if (project.getFiles().picture().isEmpty()) {
        preparePicture();
      } else {
        findLand();
      }
      map.showOverlay(namesOverlay);
      return;
    }
    if (isViewingRelief()) {
      // no tool: the relief as the game draws it, with what terrain and labels were just changed
      remake();
      stop();
      map.showPill("Shows the relief", step.color(), RELIEF_VIEW, new JLabel());
      return;
    }
    if (mode != Mode.LABELS) {
      adding = Optional.empty();
    }
    if (mode == Mode.LABELS) {
      final Optional<String> noLabels = project.whyNoLabels();
      if (noLabels.isPresent()) {
        map.stopEditingPlaces();
        map.showNote(noLabels.get(), () -> {});
        return;
      }
      remake();
      // only here, where the relief that shows them too is hidden
      map.showOverlay(overlay);
      map.editOverlay();
      if (adding.orElse(null) instanceof Labels.River) {
        map.drawLineFreehandOrByPoints(this::riverDrawn);
        borders.shapeLines(Tool.LINE);
      }
      // the relief would show the labels a second time, where they were
      map.hideRelief();
      final String placing =
          adding
              .map(
                  a ->
                      switch (a) {
                        case Labels.Text t -> "Click where the text goes.";
                        case Labels.Stamp t -> "Click where the stamp goes.";
                        case Labels.Picture t -> "Click where the picture goes.";
                        case Labels.River t ->
                            borders
                                .arcHowTo(Tool.LINE)
                                .orElse(
                                    "Drag the river, or click its points and double-click to"
                                        + " end.");
                      })
              .orElse(
                  items().isEmpty()
                      ? ADD_FIRST
                      : "Click a label, stamp, picture or river to choose it, drag to move it.");
      if (adding.isPresent()) {
        // one to place is a mode to leave: × or Esc keeps the labels as they are
        map.showPill(
            "Places labels",
            step.color(),
            placing,
            adding.get() instanceof Labels.River ? fields(borders.lineShape) : new JLabel(),
            this::stopAdding);
      } else {
        map.showPill("Places labels", step.color(), placing, new JLabel());
      }
      return;
    }
    if (mode == Mode.TERRAIN) {
      final Optional<String> noTerrain = project.whyNoTerrain();
      if (noTerrain.isPresent()) {
        map.stopEditingPlaces();
        map.showNote(noTerrain.get(), () -> {});
        return;
      }
      // a relief left behind while another tool showed
      remake();
      showNameHints();
      // the terrain is of the map's size alone: no picture to hold
      map.brushLine(this::painted, (Integer) size.getValue());
      map.showTextures();
      map.hideRelief();
      map.showPill(
          "Paints terrain",
          step.color(),
          texture.map(t -> "Drag to paint " + t + ".").orElse("Drag to take terrain away."),
          fields(sizeLabel, size));
      return;
    }
    if (mode == Mode.NAMES || mode == Mode.JOIN) {
      // the land tells a name's surface; no picture needed to name
      if (project.getFiles().picture().isPresent()) {
        findLand();
      }
      map.hideOverlay();
      map.showOverlay(namesOverlay);
      map.editOverlay();
      if (mode == Mode.NAMES) {
        map.showPill(step.namesBadge(), step.color(), step.namesHowTo(), new JLabel());
        return;
      }
      final String area = step == Step.SEA_ZONES ? "sea zone" : "territory";
      final Optional<DrawAreas.Area> from = joinedFrom();
      if (from.isEmpty()) {
        joining = Optional.empty();
        map.showPill(
            step.joinBadge(),
            step.color(),
            "Click the island or area to join to another " + area + ".",
            new JLabel());
      } else {
        // the first click is a state to leave: × or Esc drops it
        final boolean joined = partsOf(from.get()).size() > 1;
        map.showPill(
            step.joinBadge(),
            step.color(),
            "Now click the "
                + area
                + " it belongs to."
                + (joined ? " Or make it its own " + area + " again." : ""),
            joined ? fields(ownTerritory) : new JLabel(),
            () -> {
              joining = Optional.empty();
              paint();
            });
      }
      return;
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      preparePicture();
      map.stopEditingPlaces();
      map.showNote(noPicture.orElse("Getting the map's picture ready to paint…"), () -> {});
      return;
    }
    findLand();
    if (mode == Mode.ENLARGE) {
      armEnlarge();
      return;
    }
    if (mode == Mode.POINTS) {
      map.showOverlay(pointsOverlay);
      map.editOverlay();
      map.hideRelief();
      if (proposal.isPresent()) {
        final boolean grid = proposal.get() instanceof GridProposal;
        final Optional<GridChoice> choice = proposedGrid();
        final Optional<Surface> side =
            proposal.get() instanceof GridProposal chosen
                ? chosen.side().get()
                : Optional.of(((FillProposal) proposal.get()).side());
        // a grid on a side the sheet has nothing of shows no cell: said, not left as an empty map
        final Optional<Surface> empty =
            grid && choice.filter(GridChoice::isValid).isPresent()
                ? side.filter(s -> proposedCells().getOrDefault(s, 0L) == 0)
                : Optional.empty();
        applyProposed.setEnabled(
            !drawingCells && empty.isEmpty() && choice.map(GridChoice::isValid).orElse(true));
        map.showPill(
            grid
                ? "Previews a grid"
                : side.get() == Surface.SEA ? "Previews sea zones" : "Previews territories",
            step.color(),
            choice
                .filter(c -> !c.isValid())
                .map(GridChoice::resultText)
                .or(() -> empty.map(DrawEditor::noRoomForGrid))
                .orElseGet(
                    () ->
                        proposedCount(side)
                            + (grid
                                ? " Change the grid in the panel, then Apply."
                                : " One comes around each point. Change Cell size in the panel,"
                                    + " then Apply.")),
            fields(applyProposed),
            "Cancel",
            this::cancelProposal);
        map.repaint();
        return;
      }
      drawCells.setEnabled(!points().isEmpty() && !drawingCells);
      map.showPill(
          "Places points",
          step.color(),
          "Click to add a point, drag to move it, right-click to remove it. A "
              + (stepSide() == Surface.SEA ? "sea zone" : "territory")
              + " comes around each point.",
          fields(pointTools, drawCells),
          this::stopPoints);
      return;
    }
    showNameHints();
    if (paint == Paint.BORDER) {
      if (tool == Tool.MOVE) {
        armMove();
      } else {
        borders.arm(tool, lineStyle(picture.get()));
      }
    } else {
      switch (tool) {
        case BRUSH -> map.brushLine(this::painted, (Integer) size.getValue(), paint.color());
        case BUCKET -> map.stampShape(List::of, at -> filled(at.getFirst()));
        case LINE -> {
          map.drawLineByPoints(this::drawn);
          borders.shapeLines(tool);
        }
        case RECTANGLE -> map.drawRectangle(this::outlined);
        case ELLIPSE -> map.drawCircle(this::outlined);
        case POLYGON -> {
          map.drawPolygon(this::outlined);
          borders.shapeLines(tool);
        }
        case SHAPE -> map.stampShape(this::shapeAt, this::stamped);
        // only on borders
        case ERASER, MOVE -> borders.arm(tool, lineStyle(picture.get()));
      }
    }
    // the picture alone shows what changed: the relief over it would hide it
    map.hideRelief();
    map.showPill(
        badge(paint, tool),
        paint == Paint.BORDER ? step.color() : paint.color(),
        borders.arcHowTo(tool).orElseGet(() -> howTo(step, paint, tool, borders.shapePhrase())),
        toolFields());
  }

  // the label, stamp or picture to place is not placed
  private void stopAdding() {
    adding = Optional.empty();
    paint();
  }

  /** What the paint and tool do to the map, in two words for the banner's badge. */
  static String badge(final Paint paint, final Tool tool) {
    return switch (paint) {
      case LAND -> "Paints land";
      case SEA -> "Paints sea";
      case BORDER ->
          switch (tool) {
            case ERASER -> "Erases borders";
            case MOVE -> "Moves borders";
            default -> "Draws borders";
          };
    };
  }

  /**
   * What to do with the tool in the step and what comes of it, in whole sentences: the line under
   * the tools and, after the tool's name, its tool tip.
   *
   * @param shape the shape the Shape tool stamps, eg "a hexagon"
   */
  static String howTo(final Step step, final Paint paint, final Tool tool, final String shape) {
    if (paint != Paint.BORDER) {
      final String made = paint == Paint.LAND ? "land" : "sea";
      return switch (tool) {
        case BRUSH ->
            paint == Paint.LAND
                ? "Drag to paint land over the sea. The coast draws itself."
                : "Drag to paint sea over the land, eg a lake or a bay. The coast draws itself.";
        case BUCKET ->
            "Click inside an area to fill it with " + made + ", up to its lines and coast.";
        case LINE ->
            "Click points: the line through them becomes "
                + made
                + ", as wide as Size. Double-click to end.";
        case RECTANGLE -> "Drag a rectangle: its area becomes " + made + ".";
        case ELLIPSE -> "Drag an ellipse: its area becomes " + made + ".";
        case POLYGON ->
            "Click the corners or drag around an area: what is inside becomes "
                + made
                + ". Double-click to close.";
        case SHAPE -> "Click to stamp " + shape + ": its area becomes " + made + ".";
        case ERASER, MOVE ->
            throw new IllegalArgumentException(tool.title + " works on borders only");
      };
    }
    final boolean sea = step == Step.SEA_ZONES;
    final String across = sea ? "sea" : "land";
    final String area = sea ? "sea zone" : "territory";
    return switch (tool) {
      case BRUSH ->
          "Drag a line across the "
              + across
              + ", from coast to coast or border to border. Every closed area becomes a "
              + area
              + ".";
      case LINE ->
          "Click points for a line across the "
              + across
              + ", double-click to end. Every closed area becomes a "
              + area
              + ".";
      case RECTANGLE -> "Drag a rectangle: its outline becomes a border.";
      case ELLIPSE -> "Drag an ellipse: its outline becomes a border.";
      case POLYGON ->
          "Click the corners or drag around an area: its outline becomes a border."
              + " Double-click to close.";
      case SHAPE -> "Click to stamp " + shape + ": its outline becomes a border.";
      case ERASER ->
          "Drag over a border to erase it, or click it to erase it whole: the two "
              + (sea ? "sea zones" : "territories")
              + " become one.";
      case MOVE ->
          "Drag a border or a corner to move it. The borders within Size around it move along.";
      case BUCKET -> throw new IllegalArgumentException("The bucket fills areas, not borders");
    };
  }

  /**
   * The buttons and fields above the map as the step, mode, paint and tool chosen: only what the
   * step paints with shows, so no choice changes another.
   */
  private void showChoices() {
    final boolean painting = mode == Mode.PAINT && !step.tools().isEmpty();
    // Names and Join are tools of steps 2 and 3: the others stay, to go back to
    final boolean naming = mode == Mode.NAMES || mode == Mode.JOIN;
    // with Enlarge the step's tools stay, as with Place points: choosing one leaves it
    final boolean enlarges = mode == Mode.ENLARGE;
    paintButtons.forEach(
        (each, button) -> button.setVisible((painting || enlarges) && step.paints(each)));
    paintGap.setVisible((painting || enlarges) && step == Step.LAND_AND_SEA);
    // with Place points too, where choosing one leaves it
    final boolean pointing = mode == Mode.POINTS;
    final boolean tooled = painting || naming || pointing || enlarges;
    toolButtons.forEach(
        (each, button) -> button.setVisible(tooled && step.tools().contains(each)));
    final boolean dividing = tooled && (step == Step.TERRITORIES || step == Step.SEA_ZONES);
    namesTool.setVisible(dividing);
    joinTool.setVisible(dividing);
    joinTool.setToolTipText(
        "Join: click an island or area, then the "
            + (step == Step.SEA_ZONES ? "sea zone" : "territory")
            + " it belongs to. Done makes one of them.");
    // "Names" in the row, so the tools keep their names in a narrow window; the whole name here
    namesTool.setToolTipText(step.namesTitle() + ": " + step.namesHowTo());
    namesTool.getAccessibleContext().setAccessibleName(step.namesTitle());
    showStepAtTools();
    if (painting) {
      Optional.ofNullable(paintButtons.get(paint)).ifPresent(b -> b.setSelected(true));
      toolButtons.get(tool).setSelected(true);
    } else if (naming) {
      (mode == Mode.JOIN ? joinTool : namesTool).setSelected(true);
    } else if (pointing || enlarges) {
      toolGroup.clearSelection();
    }
    final boolean looking = step == Step.LOOK && (mode == Mode.TERRAIN || mode == Mode.LABELS);
    terrainChoice.setVisible(looking);
    labelsChoice.setVisible(looking);
    if (mode == Mode.TERRAIN) {
      terrainChoice.setSelected(true);
    } else if (mode == Mode.LABELS) {
      labelsChoice.setSelected(true);
    }
    referenceMove.setSelected(mode == Mode.REFERENCE);
    terrainMenu.setVisible(mode == Mode.TERRAIN);
    terrainGap.setVisible(mode == Mode.TERRAIN);
    addRow.setVisible(mode == Mode.LABELS);
    terrainMenu.setToolTipText("Paints " + texture.orElse("no terrain") + ": choose a texture");
  }

  /**
   * The step at the tools: its badge and title with what it does, its color under the toolbar,
   * and each tool as the step uses it. Step 1 paints areas, so its tools' glyphs are filled in the
   * color chosen, land or sea; steps 2 and 3 draw lines, so theirs are outlines and the freehand
   * tool is a pen.
   */
  private void showStepAtTools() {
    stepBadge.setIcon(new StepBadge(step.ordinal() + 1, StepBadge.Look.CHOSEN, step.color()));
    stepHeading.setText(step.title);
    stepDoes.setText(step.does);
    if (hasMap) {
      map.showStepColor(step.color());
    }
    Stream.of(
            paintButtons.values().stream(),
            toolButtons.values().stream(),
            Stream.of(namesTool, joinTool, terrainChoice, labelsChoice))
        .flatMap(buttons -> buttons)
        .forEach(button -> Theme.setStepColor(button, step.color()));
    final Paint shown = step.paints(paint) ? paint : Paint.BORDER;
    final String shape = borders.shapePhrase();
    toolButtons.forEach(
        (each, button) -> {
          if (!step.tools().contains(each) || !step.paints(shown)) {
            return;
          }
          final MakerIcon outline = new MakerIcon(each.glyph(shown), Theme.MAP_TOOL_ICON);
          final Icon icon = shown == Paint.BORDER ? outline : outline.filled(shown.color());
          if (!Theme.mapToolGlyph(button).equals(Optional.of(icon))) {
            Theme.setMapToolIcon(button, Optional.of(icon), each.glyph(shown));
          }
          if (!Theme.mapToolName(button).equals(Optional.of(each.shortTitle(shown)))) {
            Theme.renameMapTool(button, each.shortTitle(shown));
          }
          button.getAccessibleContext().setAccessibleName(each.title(shown));
          button.setToolTipText(
              each.title(shown)
                  + ": "
                  + howTo(step, shown, each, shape)
                  + (each.keys.isEmpty() ? "" : " " + each.keys + "."));
        });
  }

  /**
   * Finds the land in the picture held in the background, once, so the first stroke need not;
   * kept only while the map still holds that picture without land ({@link MapProject#holdLand}).
   */
  private void findLand() {
    final MapFiles files = project.getFiles();
    final Optional<BufferedImage> picture = files.picture();
    if (picture.isEmpty() || files.land().isPresent() || findingLandOf.equals(picture)) {
      return;
    }
    findingLandOf = picture;
    // a big picture is painted in place, the same picture: a stroke meanwhile makes this land old
    final int edits = project.pictureEdits();
    new SwingWorker<BufferedImage, Void>() {
      @Override
      protected BufferedImage doInBackground() {
        return MapPicture.landOf(picture.get());
      }

      @Override
      protected void done() {
        findingLandOf = Optional.empty();
        try {
          final BufferedImage land = get();
          if (project.pictureEdits() == edits) {
            project.holdLand(picture.get(), land);
          }
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          // the first stroke finds it then
        }
        followAreas();
        runWhenHeld();
      }
    }.execute();
  }

  /** Makes the relief anew in the region too, after the remakes before it. */
  private void remakeIn(final Rectangle region) {
    unremade = Optional.of(unremade.map(region::union).orElse(region));
    remake();
  }

  /**
   * Makes the relief anew where terrain was painted since it last was, one remake at a time; a
   * region not taken, as the map changed meanwhile, and strokes painted while it ran are made
   * after it.
   */
  private void remake() {
    if (remaking || unremade.isEmpty() || !project.getFiles().remakesRelief()) {
      return;
    }
    remaking = true;
    final Rectangle sent = unremade.get();
    remakeRelief.remake(
        sent,
        () -> {
          remaking = false;
          if (unremade.filter(sent::equals).isPresent()) {
            unremade = Optional.empty();
          }
          remake();
        },
        () -> {
          remaking = false;
          remake();
        },
        () -> {
          // not again at once: it would fail alike; the next stroke tries again
          remaking = false;
          if (!offeredCreateRelief) {
            offeredCreateRelief = true;
            Dialogs.toast(
                page, "The relief could not be made anew", "Create relief…", createRelief);
          }
        });
  }

  private void stop() {
    adding = Optional.empty();
    // the relief shows them again
    map.hideOverlay();
    map.stopEditingPlaces();
    map.hideTextures();
    map.showRelief();
  }

  /**
   * A stroke released on the map: land or sea painted along it, or terrain, one step. The relief
   * made here is made anew where terrain changed.
   */
  void painted(final List<Point> stroke) {
    if (mode == Mode.TERRAIN) {
      final Optional<String> noRoom =
          project.getFiles().whyNoRoomForTerrain(freeMemory.getAsLong());
      if (noRoom.isPresent()) {
        refuse.accept(noRoom.get());
        return;
      }
      project
          .paintTerrain(stroke, (Integer) size.getValue(), texture)
          .ifPresent(this::remakeIn);
      return;
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      return;
    }
    map.whileWaiting(
        () ->
            project.paintSurface(
                stroke,
                (Integer) size.getValue(),
                paint == Paint.LAND ? Surface.LAND : Surface.SEA,
                lineStyle(picture.get())));
  }

  /**
   * A line released on the map: a border drawn into the picture, its ends brought to the borders
   * near them, as Territories' Borders draw one; land or sea painted along it as wide as Size.
   */
  void drawn(final List<Point> line) {
    if (paint != Paint.BORDER) {
      painted(line);
      return;
    }
    borders.drawn(line);
  }

  /**
   * A closed line released on the map, eg a rectangle: a border drawn as {@link #drawn} draws one,
   * or the area inside it filled with land or sea.
   */
  void outlined(final List<Point> outline) {
    if (paint == Paint.BORDER) {
      drawn(outline);
    } else {
      filled(outline);
    }
  }

  /** The area inside the closed line made land or sea, with coast lines, as one step. */
  private void filled(final List<Point> outline) {
    // non-zero winding: a lasso that crosses itself fills every loop
    final Path2D area = new Path2D.Float(Path2D.WIND_NON_ZERO);
    area.moveTo(outline.getFirst().x, outline.getFirst().y);
    outline.forEach(p -> area.lineTo(p.x, p.y));
    area.closePath();
    filled(area, paint == Paint.LAND ? Surface.LAND : Surface.SEA);
  }

  /**
   * The area made land or sea, with coast lines, as one step.
   *
   * @return false when refused or not agreed to, said why; true also for an area that is that
   *     surface already
   */
  private boolean filled(final Shape area, final Surface surface) {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      Dialogs.toast(
          page, "! " + noPicture.orElse("The map's picture is not ready yet: try again."));
      return false;
    }
    // eg corners in a line, or a rectangle dragged a pixel: nothing to fill
    if (new java.awt.geom.Area(area).isEmpty()) {
      Dialogs.toast(page, "! Not filled: the area is too small.");
      return false;
    }
    // checked first, so the whole picture is not copied for nothing
    if (!area.intersects(new Rectangle(picture.get().getWidth(), picture.get().getHeight()))) {
      Dialogs.toast(page, NOT_FILLED);
      return false;
    }
    final Optional<String> noRoom =
        project.getFiles().whyNoRoomForFill(area.getBounds(), freeMemory.getAsLong());
    if (noRoom.isPresent()) {
      refuse.accept(noRoom.get());
      return false;
    }
    final boolean[] changed = new boolean[1];
    map.whileWaiting(
        () ->
            changed[0] = project.paintArea(area, surface, lineStyle(picture.get())));
    if (!changed[0]) {
      final String already = surface == Surface.LAND ? "land" : "sea";
      Dialogs.toast(page, "! Not filled: the area is " + already + " already.");
    }
    return true;
  }

  /**
   * The area clicked, up to its lines and coast, made land or sea with coast lines, as one step:
   * the bucket.
   */
  void filled(final Point seed) {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      return;
    }
    if (!new Rectangle(picture.get().getWidth(), picture.get().getHeight()).contains(seed)) {
      Dialogs.toast(page, NOT_FILLED);
      return;
    }
    if (MapPicture.isBorderAt(picture.get(), seed)) {
      Dialogs.toast(page, "! Click inside an area, not on its line.");
      return;
    }
    if (MapPicture.isNarrowAt(picture.get(), seed)) {
      Dialogs.toast(page, "! Too narrow to fill here: click a wider part.");
      return;
    }
    final Surface surface = paint == Paint.LAND ? Surface.LAND : Surface.SEA;
    final boolean[] changed = new boolean[1];
    final List<String> noRoom = new ArrayList<>();
    map.whileWaiting(
        () ->
            changed[0] =
                project.fillSurface(
                    seed, surface, lineStyle(picture.get()), freeMemory.getAsLong(), noRoom::add));
    if (!noRoom.isEmpty()) {
      refuse.accept(noRoom.getFirst());
    } else if (!changed[0]) {
      Dialogs.toast(
          page,
          surface == Surface.LAND
              ? "! Already land: click sea or a lake."
              : "! Already sea: click land or an island.");
    }
  }

  /** The border tools, eg for a test. */
  BorderTools borders() {
    return borders;
  }

  /** A band of the eraser released: the border lines under it go, as one step. */
  void erased(final List<Point> stroke) {
    borders.erased(stroke);
  }

  /** A click of the eraser on a border: all of it goes, as one step. */
  void borderErased(final MapFiles.SharedBorder border) {
    borders.borderErased(border);
  }

  /** The coast's and borders' width and color: the picture's lines when first drawn into. */
  private MapPicture.LineStyle lineStyle(final BufferedImage picture) {
    if (coast.isEmpty()) {
      coast = Optional.of(MapPicture.lineStyle(picture));
    }
    return coast.get();
  }

  /** The chosen shape around the point, in the map's pixels, as a click would draw it. */
  List<Point> shapeAt(final Point at) {
    return borders.shapeAt(at);
  }

  /**
   * A shape clicked on the map, drawn into the picture as a closed border line, as Territories'
   * Borders draw one: one step, which Done's Make territories looks at; with Land or Sea filled.
   */
  void stamped(final List<Point> outline) {
    if (paint == Paint.BORDER) {
      borders.stamped(outline);
    } else {
      filled(outline);
    }
  }

  /** Chooses the shape a click draws, eg for a test. */
  void chooseShape(final BorderShape kind, final int across, final int degrees) {
    borders.chooseShape(kind, across, degrees);
    choose(paint, Tool.SHAPE);
  }

  /** Place points: clicks on the map set points, in steps 2 and 3; eg also for a test. */
  void choosePoints() {
    commit();
    dropProposal();
    mode = Mode.POINTS;
    showing();
  }

  /** Points' Stop: the step's tool chosen before paints again; the points stay the map's. */
  private void stopPoints() {
    mode = Mode.PAINT;
    paint();
  }

  /** Chooses the cell size Fill land and Fill sea space their points by, eg for a test. */
  void chooseCellSize(final int size) {
    cellSize.setValue(size);
  }

  /** The points whose cells Draw these borders draws, in the map's pixels. */
  List<Point> points() {
    return project.getFiles().points();
  }

  /** A point added, eg by a click on the map, as one step. */
  void addPoint(final Point at) {
    final List<Point> points = new ArrayList<>(points());
    points.add(at);
    setPoints(points);
    chosenPoint = Optional.of(points.size() - 1);
    pointsChanged();
  }

  private void setPoints(final List<Point> points) {
    project.editFiles(files -> files.withPoints(points));
  }

  void clearPoints() {
    if (!points().isEmpty()) {
      setPoints(List.of());
    }
    // new points draw borders of their own, beside those drawn before
    pointsStep = new WeakReference<>(null);
    pointsChanged();
  }

  /** The preview and Draw these borders follow the points. */
  private void pointsChanged() {
    final List<Point> points = points();
    chosenPoint = chosenPoint.filter(i -> i < points.size());
    drawCells.setEnabled(!points.isEmpty() && !drawingCells);
    map.repaint();
  }

  /**
   * Draw these borders: the lines between the points' cells found in the background on the land
   * held, then drawn into the picture as one step, if the map did not change meanwhile and there
   * is memory for it; the points stay until Clear.
   */
  void drawPoints() {
    drawCells(points(), LinesOf.POINTS);
  }

  // the points stay, so a point moved and drawing again changes them
  private void drawCells(final List<Point> drawn, final LinesOf of) {
    if (drawn.isEmpty()) {
      return;
    }
    drawLines(
        "Finding the cells…",
        land -> PointCells.borders(land, drawn, 1),
        "✓ Borders drawn. To change them, Place points, move points and draw again.",
        borders -> "! Nothing to draw: the lines are there already, or a side has one point.",
        of,
        drawn);
  }

  /**
   * Grid's Draw grid: the grid's lines drawn into the picture as Draw these borders draws the
   * cells', only over the side given (else everywhere), as one step.
   */
  void drawGrid(final GridChoice.Request grid, final Optional<Surface> side) {
    final boolean onLand = side.filter(s -> s == Surface.LAND).isPresent();
    final String noSide =
        side.isEmpty()
            ? "! Not drawn: no line of the grid falls on the picture."
            : onLand
                ? "! Not drawn: the map has no land under the grid. Paint land first."
                : "! Not drawn: the map has no sea under the grid.";
    drawLines(
        "Drawing the grid…",
        land -> PointCells.grid(land, grid.pattern(), grid.cellWidth(), side),
        "✓ Grid drawn. Undo takes it back; Done makes territories of its cells.",
        borders ->
            borders.bounds().isEmpty()
                ? noSide
                : "! Nothing to draw: the lines are there already.",
        LinesOf.OTHER,
        points());
  }

  /**
   * What drawLines draws: the points' cells replace those drawn last while nothing came since;
   * Fill's come with their points in the one step.
   */
  private enum LinesOf {
    POINTS,
    FILL,
    OTHER
  }

  /**
   * Lines found in the background on the land held, then drawn into the picture as one step, if
   * the map did not change meanwhile and there is memory for it; one drawing at a time.
   */
  private void drawLines(
      final String progress,
      final Function<BufferedImage, PointCells.Borders> find,
      final String drawnText,
      final Function<PointCells.Borders, String> nothingText,
      final LinesOf of,
      final List<Point> now) {
    if (drawingCells) {
      return;
    }
    drawingCells = true;
    drawCells.setEnabled(false);
    applyProposed.setEnabled(false);
    whenHeld(
        () -> {
          final MapFiles files = project.getFiles();
          final Optional<BufferedImage> picture = files.picture();
          final Optional<String> noRoom = files.whyNoRoomForCells(freeMemory.getAsLong());
          if (noRoom.isPresent()) {
            refuse.accept(noRoom.get());
          }
          if (picture.isEmpty() || noRoom.isPresent()) {
            cellsDone();
            return;
          }
          final MapPicture.LineStyle style = lineStyle(picture.get());
          map.showProgress(progress);
          findCells.accept(
              () -> find.apply(files.land().orElseGet(() -> MapPicture.landOf(picture.get()))),
              borders -> {
                map.endProgress();
                cellsDone();
                if (borders.isEmpty()) {
                  Dialogs.toast(page, "! Not drawn: the lines could not be found.");
                } else if (project.getFiles() != files) {
                  Dialogs.toast(page, "! Not drawn: the map changed meanwhile. Draw them again.");
                } else {
                  // the points' borders drawn last, with only points changed since, go for the
                  // new ones; the points as they are now stay
                  final Optional<Integer> since =
                      Optional.ofNullable(of == LinesOf.POINTS ? pointsStep.get() : null)
                          .flatMap(project::pointsOnlySince);
                  for (int i = 0; i <= since.orElse(-1); i++) {
                    project.undo();
                  }
                  if (of == LinesOf.FILL
                      ? project.drawCellBordersOf(now, borders.get(), style)
                      : project.drawCellBorders(borders.get(), style)) {
                    pointsStep =
                        new WeakReference<>(of == LinesOf.OTHER ? null : project.currentStep());
                    setPoints(now);
                    Dialogs.toast(page, drawnText);
                    // the result shows, without points or a preview over it
                    final boolean chosen = proposal.isPresent();
                    proposal = Optional.empty();
                    if (mode == Mode.POINTS) {
                      mode = stepMode();
                    }
                    if (chosen) {
                      fillPage();
                    }
                    paint();
                  } else {
                    for (int i = 0; i <= since.orElse(-1); i++) {
                      project.redo();
                    }
                    Dialogs.toast(page, nothingText.apply(borders.get()));
                  }
                }
              });
        });
  }

  private void cellsDone() {
    drawingCells = false;
    applyProposed.setEnabled(true);
    pointsChanged();
  }

  /** The cells' lines over the map, made once per points and land, at most about this many px. */
  private Optional<BufferedImage> preview(final List<Point> points) {
    final Optional<BufferedImage> land = project.getFiles().land();
    if (land.isEmpty() || points.size() < 2) {
      return Optional.empty();
    }
    if (previewLand.filter(l -> l == land.get()).isEmpty() || !points.equals(previewOf)) {
      previewLand = land;
      previewOf = points;
      final double pixels = (double) land.get().getWidth() * land.get().getHeight();
      final double scale = Math.min(1, Math.sqrt(PREVIEW_PIXELS / pixels));
      preview =
          Optional.of(
              PointCells.borders(land.get(), previewOf, scale).picture(MapCanvas.MARKED));
    }
    return preview;
  }

  /** The points on the map with their cells: a click adds one, a drag moves it. */
  private final class PointsOnMap implements MapCanvas.Overlay {
    // a point's dot, and how near a click grabs it, in screen pixels
    private static final int DOT = 5;
    private static final int GRAB = 9;

    @Override
    public void paint(
        final Graphics2D g,
        final Rectangle region,
        final Optional<Integer> dragged,
        final Point by) {
      final Dimension sheet = project.getFiles().size();
      final List<Point> points = points();
      if (proposal.orElse(null) instanceof GridProposal) {
        // a grid has no points: its lines alone
        gridPreview()
            .ifPresent(lines -> g.drawImage(lines, 0, 0, sheet.width, sheet.height, null));
        return;
      }
      final List<Point> offered = proposedPoints();
      preview(Stream.concat(points.stream(), offered.stream()).toList())
          .ifPresent(lines -> g.drawImage(lines, 0, 0, sheet.width, sheet.height, null));
      final double zoom = g.getTransform().getScaleX();
      final double dot = DOT / zoom;
      g.setStroke(new BasicStroke((float) (1.5 / zoom)));
      // Fill's points, not the map's yet: rings, smaller
      g.setColor(Color.WHITE);
      for (final Point at : offered) {
        if (region.contains(at)) {
          g.draw(new Ellipse2D.Double(at.x - dot * 0.6, at.y - dot * 0.6, dot * 1.2, dot * 1.2));
        }
      }
      final Rectangle shown = new Rectangle(region);
      shown.grow((int) Math.ceil(dot) + 1, (int) Math.ceil(dot) + 1);
      for (int i = 0; i < points.size(); i++) {
        final Point at = points.get(i);
        final int index = i;
        if (!shown.contains(at) && dragged.filter(d -> d == index).isEmpty()) {
          continue;
        }
        final boolean moving = dragged.filter(d -> d == index).isPresent();
        final double x = at.x + (moving ? by.x : 0);
        final double y = at.y + (moving ? by.y : 0);
        final Ellipse2D shape = new Ellipse2D.Double(x - dot, y - dot, 2 * dot, 2 * dot);
        g.setColor(
            chosenPoint.filter(c -> c == index).isPresent() ? Theme.getAccentColor() : Color.WHITE);
        g.fill(shape);
        g.setColor(Color.BLACK);
        g.draw(shape);
      }
    }

    @Override
    public Optional<Integer> itemAt(final Point onMap) {
      if (proposal.orElse(null) instanceof GridProposal) {
        return Optional.empty();
      }
      final double grab = GRAB / map.zoom();
      final List<Point> points = points();
      int nearest = -1;
      for (int i = 0; i < points.size(); i++) {
        final double distance = points.get(i).distance(onMap);
        if (distance <= grab
            && (nearest < 0 || distance < points.get(nearest).distance(onMap))) {
          nearest = i;
        }
      }
      return nearest < 0 ? Optional.empty() : Optional.of(nearest);
    }

    @Override
    public void clicked(final Point onMap) {
      final Optional<Integer> at = itemAt(onMap);
      if (proposal.orElse(null) instanceof GridProposal) {
        // a grid takes no points
      } else if (at.isPresent()) {
        chosenPoint = at;
        map.repaint();
      } else {
        addPoint(onMap);
      }
    }

    @Override
    public void moved(final int item, final Point by) {
      final List<Point> points = new ArrayList<>(points());
      if (item < points.size()) {
        final Point was = points.get(item);
        points.set(item, new Point(was.x + by.x, was.y + by.y));
        setPoints(points);
        chosenPoint = Optional.of(item);
        pointsChanged();
      }
    }

    @Override
    public Optional<Integer> chosen() {
      return chosenPoint;
    }

    @Override
    public void remove(final int item) {
      final List<Point> points = new ArrayList<>(points());
      if (item < points.size()) {
        points.remove(item);
        setPoints(points);
        chosenPoint = Optional.empty();
        pointsChanged();
      }
    }

    @Override
    public void rightClicked(final Point onMap) {
      itemAt(onMap).ifPresent(this::remove);
    }
  }

  /** A shape Border with the Shape tool draws: a circle or a regular polygon. */
  enum BorderShape {
    CIRCLE("Circle", 0),
    TRIANGLE("Triangle", 3),
    SQUARE("Square", 4),
    HEXAGON("Hexagon", 6),
    OCTAGON("Octagon", 8);

    private final String title;
    final int corners;

    BorderShape(final String title, final int corners) {
      this.title = title;
      this.corners = corners;
    }

    /** In a sentence, eg "an octagon". */
    String phrase() {
      final String word = title.toLowerCase(java.util.Locale.ENGLISH);
      return ("aeiou".indexOf(word.charAt(0)) >= 0 ? "an " : "a ") + word;
    }

    /**
     * The outline as a closed line, its last point its first, the corners on a circle as wide as
     * across; unturned a side lies flat at the bottom, so equal shapes fit side by side.
     */
    List<Point> outline(final Point2D center, final int across, final int degrees) {
      final double radius = across / 2.0;
      if (corners == 0) {
        final int x = (int) Math.round(center.getX());
        final int y = (int) Math.round(center.getY());
        final int r = (int) Math.round(radius);
        return MapCanvas.ellipse(new Point(x - r, y - r), new Point(x + r, y + r));
      }
      final List<Point> points = new ArrayList<>();
      // the screen's y goes down: 90° is straight down, and more degrees turn clockwise
      final double first = Math.toRadians(90 + 180.0 / corners + degrees);
      for (int i = 0; i <= corners; i++) {
        final double angle = first + 2 * Math.PI * (i % corners) / corners;
        points.add(
            new Point(
                (int) Math.round(center.getX() + radius * Math.cos(angle)),
                (int) Math.round(center.getY() + radius * Math.sin(angle))));
      }
      return points;
    }

    /** Whether equal shapes, all turned alike, cover the land edge to edge. */
    boolean tiles() {
      return corners == 3 || corners == 4 || corners == 6;
    }

    /**
     * The center of the shape on its grid nearest the point: the grid of equal shapes edge to edge
     * from the map's top left corner, turned with them. Triangles all point alike; the gaps
     * between them are triangles too.
     */
    Point2D snapped(final Point2D at, final int across, final int degrees) {
      final double r = across / 2.0;
      // the grid's two steps, unturned
      final double[] a;
      final double[] b;
      switch (corners) {
        case 3 -> {
          a = new double[] {r * Math.sqrt(3), 0};
          b = new double[] {r * Math.sqrt(3) / 2, -1.5 * r};
        }
        case 4 -> {
          a = new double[] {r * Math.sqrt(2), 0};
          b = new double[] {0, r * Math.sqrt(2)};
        }
        default -> {
          a = new double[] {1.5 * r, r * Math.sqrt(3) / 2};
          b = new double[] {0, r * Math.sqrt(3)};
        }
      }
      final double turn = Math.toRadians(degrees);
      final double cos = Math.cos(turn);
      final double sin = Math.sin(turn);
      // the point turned back, so the grid is unturned, then counted in steps of a and b
      final double x = at.getX() * cos + at.getY() * sin;
      final double y = -at.getX() * sin + at.getY() * cos;
      final double det = a[0] * b[1] - a[1] * b[0];
      final double i = Math.floor((x * b[1] - y * b[0]) / det);
      final double j = Math.floor((a[0] * y - a[1] * x) / det);
      // the steps meet at 60° or 90°: the nearest is a corner of the step it lies in
      double bestX = 0;
      double bestY = 0;
      double best = Double.MAX_VALUE;
      for (int di = 0; di <= 1; di++) {
        for (int dj = 0; dj <= 1; dj++) {
          final double cx = (i + di) * a[0] + (j + dj) * b[0];
          final double cy = (i + di) * a[1] + (j + dj) * b[1];
          final double distance = Math.hypot(cx - x, cy - y);
          if (distance < best) {
            best = distance;
            bestX = cx;
            bestY = cy;
          }
        }
      }
      return new Point2D.Double(bestX * cos - bestY * sin, bestX * sin + bestY * cos);
    }

    @Override
    public String toString() {
      return title;
    }
  }

  /** What the map's tools paint. */
  enum Paint {
    LAND("Land", Glyph.LAND, "Land: paint land; on the sea it gets a coast line"),
    SEA("Sea", Glyph.SEA, "Sea: paint lakes, bays, or a territory sunk"),
    BORDER("Border", Glyph.PENCIL, "Border: draw lines between territories and sea zones");

    private final String title;
    private final Glyph glyph;
    private final String tip;

    Paint(final String title, final Glyph glyph, final String tip) {
      this.title = title;
      this.glyph = glyph;
      this.tip = tip;
    }

    /** The color it paints in the picture: the map's land or sea; a border has none. */
    Color color() {
      return switch (this) {
        case LAND -> MapCanvas.LAND;
        case SEA -> MapCanvas.SEA;
        case BORDER -> throw new IllegalStateException("A border is a line, it fills no area");
      };
    }
  }

  /** How they paint it. */
  enum Tool {
    BRUSH("Brush", Glyph.BRUSH, "drag to paint", ""),
    BUCKET(
        "Bucket",
        Glyph.BUCKET,
        "click inside an area to fill it with land or sea, up to its lines and coast",
        ""),
    LINE(
        "Line",
        Glyph.POLYLINE,
        "click points; a double-click, Enter or a click on a point set before ends it",
        "Backspace takes back a point, Esc the line"),
    RECTANGLE("Rectangle", Glyph.RECTANGLE, "drag from corner to corner", "Shift for a square"),
    ELLIPSE("Ellipse", Glyph.CIRCLE, "drag from corner to corner", "Shift for a circle"),
    POLYGON(
        "Polygon",
        Glyph.POLYGON,
        "click its corners or drag around an area; a double-click, Enter or a click on the first"
            + " corner closes it",
        "Backspace takes back a corner, Esc the polygon"),
    SHAPE(
        "Shape",
        Glyph.SHAPES,
        "a click draws the shape, eg hexagons side by side",
        "Snap puts them edge to edge"),
    ERASER(
        "Eraser",
        Glyph.ERASER,
        "drag over border lines to take them away, or click a border between two territories",
        ""),
    MOVE(
        "Move borders",
        Glyph.MOVE_BORDERS,
        "drag a border or a corner; Size is how far around it moves along",
        "");

    final String title;
    final Glyph glyph;
    private final String how;
    // its keys and the like, which a tool tip says after how to use it; none for most
    final String keys;

    Tool(final String title, final Glyph glyph, final String how, final String keys) {
      this.title = title;
      this.glyph = glyph;
      this.how = how;
      this.keys = keys;
    }

    /**
     * Its name with the paint: the freehand tool is a Pen where it draws border lines and a Brush
     * where it paints areas, so the name says which of the two a drag does.
     */
    String title(final Paint paint) {
      return this == BRUSH && paint == Paint.BORDER ? "Pen" : title;
    }

    /**
     * Its name in the row above the map: {@link #title(Paint)}, but "Move" for Move borders, so
     * the tools keep their names in a narrow window; the tool tip has the whole name.
     */
    String shortTitle(final Paint paint) {
      return this == MOVE ? "Move" : title(paint);
    }

    /** Its glyph with the paint: the Pen's is a pencil. */
    Glyph glyph(final Paint paint) {
      return this == BRUSH && paint == Paint.BORDER ? Glyph.PENCIL : glyph;
    }

    /** Its tool tip by its own name: how to use it, then its keys. */
    String tip() {
      return title + ": " + how + (keys.isEmpty() ? "" : "; " + keys);
    }

    /** Its tool tip where it draws borders outside Draw's steps: Territories' Borders. */
    String borderTip() {
      return this == BRUSH ? "Pen: drag a border line from border to border" : tip();
    }
  }

  /** The panel's steps to a drawn map, in their order; each is what the map paints. */
  enum Step {
    LAND_AND_SEA(
        "Land and sea",
        "paint areas",
        0x3F7D3A,
        "Paint land and sea above the map; the coast draws itself."),
    TERRITORIES(
        "Territories",
        "draw borders",
        0xA4574A,
        "Draw the borders above the map or place points, then name the territories."),
    SEA_ZONES(
        "Sea zones",
        "divide the sea",
        0x2F6FA3,
        "Divide the sea with the tools above the map or with Fill sea, then name the zones."),
    LOOK(
        "Look",
        "terrain and labels",
        0x7257A6,
        "Terrain paints forests and mountains; Labels & pictures adds texts, stamps, pictures"
            + " and rivers."),
    DONE(
        "Done",
        "make the territories",
        0x8F6A14,
        "Done makes each area of land between the lines a territory, each piece of sea a sea"
            + " zone.");

    private final String title;
    // what it does, in grey after its title above the map
    private final String does;
    private final Color hue;
    private final String sentence;

    Step(final String title, final String does, final int hue, final String sentence) {
      this.title = title;
      this.does = does;
      this.hue = new Color(hue);
      this.sentence = sentence;
    }

    /**
     * Its color, the one sign of the step: its badge, the line under the toolbar, the chosen tool's
     * name and line, the pill's badge (green for land and sea, brick for borders, blue for the sea
     * zones). White reads on it; on a dark look it is lighter, so it reads as text there too.
     */
    Color color() {
      return Theme.isDark() ? Theme.mix(hue, Color.WHITE, 0.4) : hue;
    }

    /** Its row in the panel while it is chosen: the panel's ground with a little of its color. */
    Color tone() {
      return Theme.mix(
          UIManager.getColor("Panel.background"), color(), Theme.isDark() ? 0.18 : 0.08);
    }

    /** What its Names tool is called, eg "Name sea zones". */
    String namesTitle() {
      return this == SEA_ZONES ? "Name sea zones" : "Name territories";
    }

    /** What naming does, for the banner's badge. */
    String namesBadge() {
      return this == SEA_ZONES ? "Names sea zones" : "Names territories";
    }

    /** What Join does, for the pill's badge. */
    String joinBadge() {
      return this == SEA_ZONES ? "Joins sea zones" : "Joins territories";
    }

    /** How to name, in whole sentences. */
    String namesHowTo() {
      return "Click in a "
          + (this == SEA_ZONES ? "sea zone" : "territory")
          + " to name it. Enter goes on to the next, Esc closes.";
    }

    /** Its title, as its button says it, eg "Sea zones". */
    String title() {
      return title;
    }

    /** The tools above the map in this step; none in steps 4 and 5. */
    Set<Tool> tools() {
      return switch (this) {
        case LAND_AND_SEA -> EnumSet.complementOf(EnumSet.of(Tool.ERASER, Tool.MOVE));
        case TERRITORIES, SEA_ZONES -> EnumSet.complementOf(EnumSet.of(Tool.BUCKET));
        case LOOK, DONE -> EnumSet.noneOf(Tool.class);
      };
    }

    /** Whether this step paints with it: Land and Sea in step 1, Border in steps 2 and 3. */
    boolean paints(final Paint asked) {
      return switch (this) {
        case LAND_AND_SEA -> asked != Paint.BORDER;
        case TERRITORIES, SEA_ZONES -> asked == Paint.BORDER;
        case LOOK, DONE -> false;
      };
    }
  }

  /**
   * What the map does: paint with the tools above it, or Points, Names, Terrain, Labels or
   * Reference.
   */
  enum Mode {
    PAINT,
    POINTS,
    // the areas between the lines named by a click in them
    NAMES,
    // an area made part of another's territory by two clicks
    JOIN,
    // an island or a framed part of the map made bigger or smaller
    ENLARGE,
    TERRAIN,
    LABELS,
    // the reference picture moved and scaled on the map
    REFERENCE,
    // areas of the reference picture selected, to take as land or borders
    TAKE
  }

  /** A paint and a tool that work together. */
  record Choice(Paint paint, Tool tool) {}

  /**
   * Paints with the paint and tool on the map, as their buttons do. Only the step's own: its
   * paint (Land or Sea in step 1, Border in steps 2 and 3) and tools; nothing is switched to fit.
   *
   * @throws IllegalArgumentException for a paint or tool the step has not
   */
  void choose(final Paint wanted, final Tool with) {
    if (!step.paints(wanted) || !step.tools().contains(with)) {
      throw new IllegalArgumentException(
          wanted + " with " + with + " is not in the step " + step.title);
    }
    paint = wanted;
    tool = with;
    mode = Mode.PAINT;
    dropProposal();
    showing();
  }

  /** The paint and tool chosen, eg for a test. */
  Choice chosenTools() {
    return new Choice(paint, tool);
  }

  /** Puts the picture together from its tiles in the background, once, to paint into. */
  private void preparePicture() {
    final MapFiles files = project.getFiles();
    if (preparing || noPicture.isPresent()) {
      return;
    }
    if (files.tile(0, 0).isEmpty()) {
      noPicture =
          Optional.of(
              "The map has no picture to paint into: choose one in the picture menu at the"
                  + " right.");
      return;
    }
    preparing = true;
    new SwingWorker<Optional<BufferedImage>, Void>() {
      @Override
      protected Optional<BufferedImage> doInBackground() {
        return files.tilesPictureToDrawInto();
      }

      @Override
      protected void done() {
        preparing = false;
        try {
          get()
              .ifPresentOrElse(
                  project::holdPicture, () -> noPicture = Optional.of(files.whyNotDrawnInto()));
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          noPicture = Optional.of("The map's picture tiles could not be read.");
        } catch (final ExecutionException e) {
          noPicture = Optional.of("The map's picture tiles could not be read.");
        }
        // the brush, or why there is none, while the tool has the map, also when its window
        // showed only after Draw was chosen; it then finds the land
        if (hasMap && !closed) {
          paint();
        }
        runWhenHeld();
      }
    }.execute();
  }

  /**
   * Runs then once the picture and its land, found in the background, are held: holding them
   * changes the map, so a redraw started before would be refused as "the map changed".
   */
  void whenHeld(final Runnable then) {
    afterHolding.add(then);
    runWhenHeld();
  }

  private void runWhenHeld() {
    if (!preparing && findingLandOf.isEmpty()) {
      final List<Runnable> waiting = List.copyOf(afterHolding);
      afterHolding.clear();
      waiting.forEach(Runnable::run);
    }
  }

  /** The labels and pictures on the map: a click chooses or places one, a drag moves it. */
  private final class LabelsOnMap implements MapCanvas.Overlay {
    @Override
    public void paint(
        final Graphics2D g,
        final Rectangle region,
        final Optional<Integer> dragged,
        final Point by) {
      final Labels.Layer shownLayer = layer();
      final List<Labels.Item> items = new ArrayList<>(shownLayer.items());
      final Labels.Layer drawn =
          dragged
              .filter(i -> i < items.size())
              .map(
                  i -> {
                    items.set(i, movedBy(items.get(i), by));
                    return shownLayer.with(items);
                  })
              .orElse(shownLayer);
      drawn.paint(g, region);
      chosen
          .filter(i -> i < items.size())
          .ifPresent(
              i -> {
                final Rectangle bounds = drawn.bounds(items.get(i));
                final float line = (float) (2 / g.getTransform().getScaleX());
                g.setStroke(new BasicStroke(line));
                g.setColor(Theme.getAccentColor());
                g.drawRect(bounds.x, bounds.y, bounds.width, bounds.height);
              });
    }

    @Override
    public Optional<Integer> itemAt(final Point onMap) {
      return layer().itemAt(onMap);
    }

    @Override
    public void clicked(final Point onMap) {
      commit();
      if (adding.isPresent()) {
        added(adding.get().movedTo(onMap));
      } else {
        chosen = itemAt(onMap);
        fillPage();
      }
      map.repaint();
    }

    @Override
    public void moved(final int item, final Point by) {
      commit();
      final List<Labels.Item> items = new ArrayList<>(items());
      if (item >= items.size()) {
        return;
      }
      items.set(item, movedBy(items.get(item), by));
      chosen = Optional.of(item);
      changeLabels(items);
      fillPage();
    }

    @Override
    public Optional<Integer> chosen() {
      return chosen;
    }

    @Override
    public void remove(final int item) {
      final List<Labels.Item> items = new ArrayList<>(items());
      if (item >= items.size()) {
        return;
      }
      items.remove(item);
      chosen = Optional.empty();
      changeLabels(items);
      fillPage();
      map.repaint();
    }

    private static Labels.Item movedBy(final Labels.Item item, final Point by) {
      return item.movedTo(new Point(item.at().x + by.x, item.at().y + by.y));
    }
  }

  /**
   * Where the reference picture lies on the map and how it shows: its top left corner in the
   * map's pixels, its scale and opacity in percent, whether shown; map.properties' {@value KEY},
   * eg draw.reference=-20,35,62.5,50,shown, which the game does not read.
   */
  record Reference(int x, int y, double scale, int opacity, boolean shown) {
    static final String KEY = "draw.reference";
    // the picture, draw/reference.png or of another kind, which the game does not read
    static final String FILE = "draw/reference";
    static final List<String> KINDS = List.of("png", "gif", "jpg", "jpeg");
    static final double SMALLEST_SCALE = 1;
    static final double BIGGEST_SCALE = 10_000;
    static final Reference FIRST = new Reference(0, 0, 100, 50, true);

    Reference {
      // two decimals, so it reads back as written
      scale = Math.round(Math.clamp(scale, SMALLEST_SCALE, BIGGEST_SCALE) * 100) / 100.0;
      opacity = Math.clamp(opacity, 0, 100);
    }

    /** The map's reference; empty without one or for one that does not read. */
    static Optional<Reference> of(final Properties properties) {
      final String[] parts = properties.getProperty(KEY, "").split(",");
      if (parts.length != 5) {
        return Optional.empty();
      }
      try {
        return Optional.of(
            new Reference(
                Integer.parseInt(parts[0].strip()),
                Integer.parseInt(parts[1].strip()),
                Double.parseDouble(parts[2].strip()),
                Integer.parseInt(parts[3].strip()),
                !parts[4].strip().equals("hidden")));
      } catch (final NumberFormatException e) {
        return Optional.empty();
      }
    }

    String text() {
      return x
          + ","
          + y
          + ","
          + BigDecimal.valueOf(scale).stripTrailingZeros().toPlainString()
          + ","
          + opacity
          + ","
          + (shown ? "shown" : "hidden");
    }

    /** The reference's picture in the map's folder, of the first kind there. */
    static Optional<Path> file(final Path folder) {
      return KINDS.stream()
          .map(kind -> folder.resolve(FILE + "." + kind))
          .filter(Files::isRegularFile)
          .findFirst();
    }

    /** Where a picture of the size lies on the map, in the map's pixels. */
    Rectangle2D at(final Dimension picture) {
      return new Rectangle2D.Double(
          x, y, picture.width * scale / 100, picture.height * scale / 100);
    }

    /** As big as fits the map, in its middle. */
    Reference fittedTo(final Dimension map, final Dimension picture) {
      final double fit =
          100 * Math.min(map.getWidth() / picture.width, map.getHeight() / picture.height);
      final Reference scaled = new Reference(0, 0, fit, opacity, shown);
      final Rectangle2D lies = scaled.at(picture);
      return new Reference(
          (int) Math.round((map.width - lies.getWidth()) / 2),
          (int) Math.round((map.height - lies.getHeight()) / 2),
          scaled.scale,
          opacity,
          shown);
    }

    Reference movedBy(final Point by) {
      return new Reference(x + by.x, y + by.y, scale, opacity, shown);
    }

    /** Scaled by the factor about the map's point, which stays over the same part of it. */
    Reference scaledAbout(final Point onMap, final double factor) {
      final Reference scaled = new Reference(x, y, scale * factor, opacity, shown);
      final double by = scaled.scale / scale;
      return new Reference(
          (int) Math.round(onMap.x - (onMap.x - x) * by),
          (int) Math.round(onMap.y - (onMap.y - y) * by),
          scaled.scale,
          opacity,
          shown);
    }
  }

  /** The reference picture on the map while Move/scale is on: a drag moves it, the wheel scales. */
  private final class ReferenceOnMap implements MapCanvas.Overlay {
    @Override
    public void paint(
        final Graphics2D g,
        final Rectangle region,
        final Optional<Integer> dragged,
        final Point by) {
      final Optional<BufferedImage> picture = referencePicture;
      final Optional<Reference> now = pendingReference.or(DrawEditor.this::reference);
      if (picture.isEmpty() || now.isEmpty()) {
        return;
      }
      // its edge, where it is dragged to: the picture itself follows on release
      final Rectangle2D at =
          now.get().movedBy(dragged.isPresent() ? by : new Point()).at(sizeOf(picture.get()));
      g.setStroke(new BasicStroke((float) (2 / g.getTransform().getScaleX())));
      g.setColor(Theme.getAccentColor());
      g.draw(at);
    }

    @Override
    public Optional<Integer> itemAt(final Point onMap) {
      // a drag anywhere moves it, as it may lie beyond the map
      return referencePicture.isPresent() ? Optional.of(0) : Optional.empty();
    }

    @Override
    public void clicked(final Point onMap) {
      // a click moves nothing
    }

    @Override
    public void moved(final int item, final Point by) {
      final Optional<Reference> now = pendingReference.or(DrawEditor.this::reference);
      pendingReference = Optional.empty();
      referencePause.stop();
      now.ifPresent(r -> setReference(r.movedBy(by)));
    }

    @Override
    public Optional<Integer> chosen() {
      return Optional.empty();
    }

    @Override
    public void remove(final int item) {
      // Delete removes no reference: Remove in the panel does
    }

    @Override
    public boolean wheeled(final Point onMap, final double notches) {
      final Optional<Reference> now = pendingReference.or(DrawEditor.this::reference);
      if (now.isEmpty() || notches == 0) {
        return now.isPresent();
      }
      pendingReference = Optional.of(now.get().scaledAbout(onMap, Math.pow(1.1, -notches)));
      // one step a moment after the last turn, as each step refreshes every tool
      referencePause.restart();
      showReferenceFields();
      showReferenceOnMap();
      return true;
    }
  }
}
