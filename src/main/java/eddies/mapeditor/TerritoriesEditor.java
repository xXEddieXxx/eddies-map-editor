package eddies.mapeditor;

import com.formdev.flatlaf.util.UIScale;
import eddies.mapeditor.DrawEditor.Tool;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MapCanvas.PlaceKind;
import eddies.mapeditor.MapCanvas.ShownPlaces;
import eddies.mapeditor.MapFiles.Marker;
import eddies.mapeditor.MapFiles.UnitLayout;
import eddies.mapeditor.MapGuide.Step;
import eddies.mapeditor.MapProject.Renamed;
import games.strategy.triplea.Constants;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.KeyEvent;
import java.awt.geom.Area;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButton;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.text.DefaultFormatter;
import org.triplea.map.data.elements.Game;
import org.triplea.map.data.elements.Initialize.UnitInitialize.UnitPlacement;
import org.triplea.swing.FileChooser;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.WrapLayout;

/**
 * The main editor: every territory with its kind, owner, value, capital, victory city and the units
 * it starts with. A click on the map chooses a territory, or paints the brush onto it.
 */
final class TerritoriesEditor implements Editor {
  // first in the owner boxes; told by its place, as a map may have a nation called "No owner"
  private static final String NO_OWNER = "No owner";
  private static final String OWNER_AT_START = "(its owner at the start)";
  private static final List<Integer> VALUES =
      List.of(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20);
  private static final int MAX_PUS = 999;
  private static final String PUS_BRUSH = "PUs per turn";
  private static final int TILE_COLUMNS = 4;
  // the width of the decoration box: G40's misc folder holds dozens of long names
  private static final String DECORATION_WIDTH = "a_decoration_name.png";
  private static final String LIST = "list";
  // after a kind of place in the Places menu: the map shows none of it, or its file does not read
  private static final String NONE = "(none)";
  private static final String NOT_READ = "(not read)";
  private static final String TERRITORY = "territory";
  private static final String SPLIT = "split";
  private static final String NAME_REFUSED = "Already used, empty, or holds : < (.";
  private static final int MAX_NAMED = 6;

  // the colors a line drawn into the picture may have; the first stands for the picture's own
  private static final List<String> LINE_COLOR_NAMES = List.of("Like its lines", "Black", "Grey");
  private static final List<Color> LINE_COLORS =
      List.of(Color.BLACK, Color.BLACK, new Color(0x80, 0x80, 0x80));

  private static final Brush CAPITAL =
      new Brush(
          "Capital",
          MapGuide.CAPITAL_HOW_TO,
          Optional.empty(),
          MapXml::withCapitalMovedTo);

  // with the effect brushes: the map shows the effects it clears
  private static final Brush NO_EFFECTS =
      new Brush(
          "No effects",
          "Clearing effects: click or drag across territories to take all their effects away.",
          Optional.empty(),
          (g, t) -> TerritoryXml.withEffects(g, t, List.of()));

  // with the texture brushes: the map shows the textures it clears
  private static final Brush NO_TEXTURE =
      new Brush(
          "No texture",
          "Clearing textures: click or drag across territories to take their texture away.",
          Optional.empty(),
          (g, t) -> g,
          Optional.empty(),
          (f, t) -> f.withTexture(t, Optional.empty()),
          Optional.empty());

  /** What a click on the map does besides choosing the territory. */
  private enum Mode {
    SELECT,
    PAINT,
    DECORATE,
    MOVE_PLACES,
    SPLIT,
    MERGE,
    JOIN,
    NAMES,
    DRAW,
    RESHAPE
  }

  private final MapProject project;
  private final MapView map;
  private final BiConsumer<String, String> openTool;
  private final CardLayout cards = new CardLayout();
  private final JPanel page = new JPanel(cards);
  private final SearchList list;
  private final Form inspector = new Form(280).body();
  private final JScrollPane inspectorScroll = SwingComponents.newJScrollPane(inspector);
  private final Form splitForm = new Form(280);
  private final JToggleButton select = Theme.newStepTool("Select", Glyph.SELECT);
  // a roller, as it paints whole territories: Borders' Brush and Draw's Bucket are other tools
  private final JToggleButton paint = Theme.newStepTool(PAINT_MENU, Glyph.PAINT);
  private static final String PAINT_MENU = "Paint ▾";
  private static final String RESHAPE_TIP =
      "Reshape: give the chosen territory land of its neighbours. To shift a border, use Borders"
          + " › Move";
  // not shown: the Decorations mode starts from the Places menu, but its button is in the group
  private final JToggleButton decorations = new JToggleButton();
  // Draw's border tools, each starting to draw borders into the picture with it
  private final Map<Tool, JToggleButton> borderButtons = new EnumMap<>(Tool.class);
  private final transient BorderTools borders;
  private final JButton makeTerritories = new JButton("Make territories");
  private final JLabel eraserLabel = Theme.newSecondaryLabel("Size");
  // Move borders' own, as in Draw: across the circle that moves along
  private final JSpinner moveSize = new JSpinner(new SpinnerNumberModel(150, 4, 1000, 10));
  // the borders while they are dragged, found at the drag's start
  private Optional<Dragged> dragged = Optional.empty();
  // Borders: its click turns the row into Draw's border tools, until Stop
  private final JToggleButton bordersTool = Theme.newStepTool("Borders", Glyph.PENCIL);
  // Reshape: neighbours' land chosen for the territory, applied as one step
  private final JToggleButton reshape = Theme.newStepTool("Reshape", Glyph.TERRITORIES);
  private final Map<Tool, JToggleButton> reshapeButtons = new EnumMap<>(Tool.class);
  // Join, as in Draw: a click on an island or territory, then on the territory it belongs to
  private final JToggleButton join = Theme.newStepTool("Join", Glyph.JOIN);
  // Join's first click, until the second one or Esc
  private Optional<String> joining = Optional.empty();
  // Names, as in Draw: a click on a territory opens a small field there with its name
  private final JToggleButton names = Theme.newStepTool("Names", Glyph.NAMES);
  private final JButton applyReshape = new JButton("Apply");
  private Tool reshapeTool = Tool.BUCKET;
  private Area reshapePainted = new Area();
  private Map<String, Area> reshapeTakes = Map.of();
  // the preview's color, the territory's on the map, worked out when the painting changes
  private Color reshapeColor = Color.GRAY;
  private final transient MapCanvas.Overlay reshapeOverlay = new ReshapeOnMap();
  // asked before a neighbour Reshape takes whole goes, given it and what it loses; not final, as
  // tests answer
  BiPredicate<String, List<String>> askTakeWhole =
      (other, lost) ->
          Dialogs.confirmRemove(
              page,
              "Take all of " + other + "?",
              other + " becomes part of " + this.selected + ". What " + other + " has goes.\nUndo"
                  + " takes it back.",
              lost,
              "Apply");
  // not a mode: the places shown on every territory stay while modes change
  private final JToggleButton places = Theme.newStepTool("Places ▾", Glyph.PLACES);
  private ShownPlaces shownPlaces = ShownPlaces.NONE;
  // the layouts' places per territory at most; huge sea zones rely on overflow
  private final JSpinner mostPlaces = new JSpinner(new SpinnerNumberModel(16, 1, 999, 1));
  // off at first: a center is also where the game draws eg a flag
  private final JCheckBox moveCenters =
      new JCheckBox("Move centers where that fits more places (up to");
  // half the tallest unit the game has
  private final JSpinner moveCentersBy = new JSpinner(new SpinnerNumberModel(27, 1, 999, 1));
  private final Consumer<BufferedImage> findTerritories;
  // the tools' row above the map: the tool's own, or Borders' or Reshape's while one is on
  private final JPanel toolRow = new JPanel(new MapView.WrapRow());
  // in the pill with Borders: the eraser's width, Move's Size or the shape's fields, then Make
  // territories
  private final JPanel drawFields = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  private final JPanel reshapeFields =
      new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  // in the inspector, built again with it; one button, so the pill's × can untoggle it
  private final JToggleButton movePlaces = new JToggleButton("Move places");
  private final JComboBox<String> decorationPicture = new JComboBox<>();
  // the chosen texture's offset, in the pill while its brush is chosen
  private final JSpinner textureX = new JSpinner(new SpinnerNumberModel(0, -9999, 9999, 1));
  private final JSpinner textureY = new JSpinner(new SpinnerNumberModel(0, -9999, 9999, 1));
  // what the PU brush paints, in the pill while it is chosen; read when a stroke is painted
  private final JSpinner paintedPus = Form.newNumber(1, MAX_PUS, value -> {});
  private final transient Brush pusBrush =
      new Brush(
          PUS_BRUSH,
          "Painting PUs per turn: click or drag across territories to give them",
          Optional.empty(),
          // the field's value when painted
          (g, t) -> MapXml.withProduction(g, t, (Integer) paintedPus.getValue()));
  private Order sort = Order.NAME;
  private Mode mode = Mode.SELECT;
  private Optional<Brush> brush = Optional.empty();
  // the territory whose units the copy brush copies, taken when the brush is chosen
  private Optional<String> copySource = Optional.empty();
  // the effect painted and its territories marked, when the Terrain effects tool asked for it
  private Optional<String> paintedEffect = Optional.empty();
  // a line drawn across the chosen territory that cuts it, until Split or Cancel
  private Optional<OutlineCut.Cut> pendingCut = Optional.empty();
  private List<Point> pendingLine = List.of();
  // how a split draws its border into the picture: as the picture's lines, the width as last chosen
  private Optional<MapPicture.LineStyle> foundStyle = Optional.empty();
  private Optional<BufferedImage> styleOf = Optional.empty();
  private Optional<Integer> chosenWidth = Optional.empty();
  private Optional<Color> chosenColor = Optional.empty();
  // the border tool chosen, kept for the session
  private Tool drawTool = Tool.BRUSH;
  // a picture only in tiles is put together in the background before lines go into it
  private boolean preparingPicture;
  private boolean pictureTooBig;
  private boolean pictureUnread;
  private Optional<JTextField> splitName = Optional.empty();
  private String card = LIST;
  private boolean refilling;
  private @Nullable String selected;
  private boolean editingHere;
  // a name the rename refused, kept in the field until another territory is chosen
  private Optional<String> refusedName = Optional.empty();
  // the commit of a text being typed, made a step by commit()
  private Optional<Runnable> typing = Optional.empty();

  /** Without a way to open another tool: "Edit in Connections" does nothing. */
  TerritoriesEditor(final MapProject project, final MapView map) {
    this(project, map, (tool, item) -> {}, picture -> {});
  }

  /**
   * @param openTool opens the tool of the title with the item chosen, eg ("Connections", territory)
   * @param findTerritories finds the territories in the picture with borders drawn into it, as
   *     Redraw borders does
   */
  TerritoriesEditor(
      final MapProject project,
      final MapView map,
      final BiConsumer<String, String> openTool,
      final Consumer<BufferedImage> findTerritories) {
    this.project = project;
    this.map = map;
    this.openTool = openTool;
    this.findTerritories = findTerritories;
    list =
        new SearchList(
            "territory",
            "territories",
            this::territoriesInOrder,
            t -> t,
            this::detail,
            this::chooseInList);
    // the fields start where the tool's title does: the panel has its margin already
    for (final Form form : List.of(inspector, splitForm)) {
      form.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_XS, 0, Theme.GAP_L, Theme.GAP_L));
    }
    page.add(newListCard(), LIST);
    page.add(newTerritoryCard(), TERRITORY);
    page.add(SwingComponents.newJScrollPane(splitForm), SPLIT);
    borders =
        new BorderTools(
            page,
            project,
            map,
            this::borderStyle,
            () -> {
              if (mode == Mode.DRAW) {
                applyMode();
              }
            });
    borders.redrawBy(this::redrawBorders);
    buildModes();
    // the map's right-click menu lays out the territory clicked, as the Places menu the chosen one
    map.onLayOut((layout, territory) -> layOut(layout, List.of(territory)));
    // a number typed counts without Enter: a click on Squeeze closes the menu before focus-lost,
    // and a press on the map takes no focus, so a stroke would paint the value before
    List.of(mostPlaces, moveCentersBy, paintedPus, textureX, textureY, moveSize)
        .forEach(TerritoriesEditor::takeAsTyped);
    project.onChange(
        () -> {
          list.refresh();
          final boolean sourceGone =
              copySource.filter(s -> !MapXml.territories(project.game()).contains(s)).isPresent();
          final boolean keeperGone =
              mode == Mode.MERGE && !MapXml.territories(project.game()).contains(selected);
          // Join's first click on a territory that is no more, eg after an undo or a rename
          if (joining.filter(t -> !MapXml.territories(project.game()).contains(t)).isPresent()) {
            joining = Optional.empty();
            refreshMap();
          }
          // a cut of the outlines before the change, eg an undo, would split what is no more
          if (sourceGone || keeperGone || pendingCut.isPresent()) {
            resetMode();
            refreshMap();
          } else if (mode == Mode.PAINT && paintedEffect.isPresent()) {
            refreshMap();
          }
          // an undo may move the texture back
          brush.flatMap(Brush::texture).ifPresent(this::showOffset);
          showLinesDrawn();
          if (mode == Mode.RESHAPE && selected != null) {
            if (MapXml.territories(project.game()).contains(selected)) {
              followReshape();
            } else {
              resetMode();
              refreshMap();
            }
          }
          fillDecorationPictures();
          if (!editingHere) {
            showInspector();
          }
        });
    fillDecorationPictures();
    decorationPicture.setPrototypeDisplayValue(DECORATION_WIDTH);
    decorationPicture.addActionListener(
        e -> {
          if (!refilling && mode == Mode.DECORATE) {
            applyMode();
          }
        });
    for (final JSpinner offset : List.of(textureX, textureY)) {
      offset.addChangeListener(
          e -> {
            if (!refilling) {
              brush
                  .flatMap(Brush::texture)
                  .ifPresent(
                      texture ->
                          project.setTextureOffset(
                              texture,
                              new Point((int) textureX.getValue(), (int) textureY.getValue())));
            }
          });
    }
    textureX.setToolTipText("Moves the texture right, eg to line it up with the one beside it");
    textureY.setToolTipText("Moves the texture down, eg to line it up with the one beside it");
    movePlaces.addActionListener(
        e -> {
          if (movePlaces.isSelected()) {
            startMode(Mode.MOVE_PLACES);
          } else {
            endMode();
          }
        });
    showInspector();
  }

  /** The list with "⋯" at the right of its count, for the names menu. */
  private JComponent newListCard() {
    final JPopupMenu namesMenu = new JPopupMenu();
    final JMenuItem exportNames = namesMenu.add("Export names…");
    exportNames.setToolTipText("Writes the names as lines name; to fill in the new names");
    exportNames.addActionListener(e -> exportNames());
    final JMenuItem importNames = namesMenu.add("Import names…");
    importNames.setToolTipText("Renames territories by a text or CSV file of lines old;new");
    importNames.addActionListener(e -> importNames());
    namesMenu.addSeparator();
    final JMenuItem exportPictures = namesMenu.add("Export territory pictures…");
    exportPictures.setToolTipText(
        "A PNG of each territory chosen, to draw on in a paint program and lay over the map");
    exportPictures.addActionListener(e -> exportPictures());
    namesMenu.addSeparator();
    final JMenuItem removeMany = namesMenu.add("Remove territories…");
    removeMany.setToolTipText(
        "Tick the territories to remove, the smallest first, eg islands found by mistake");
    removeMany.addActionListener(e -> removeTerritories());
    final JPopupMenu sortMenu = new JPopupMenu();
    final ButtonGroup sortGroup = new ButtonGroup();
    final JButton sortButton = new JButton();
    Theme.setTertiaryButtonStyle(sortButton);
    for (final Order order : Order.values()) {
      final JRadioButtonMenuItem item = new JRadioButtonMenuItem(order.title, order == sort);
      item.addActionListener(
          e -> {
            sort = order;
            sortButton.setText("Sort: " + order.title + " ▾");
            list.refresh();
          });
      sortGroup.add(item);
      sortMenu.add(item);
    }
    sortButton.setText("Sort: " + sort.title + " ▾");
    sortButton.setToolTipText("The order of the list: by name, by owner or by PUs");
    sortButton.addActionListener(e -> sortMenu.show(sortButton, 0, sortButton.getHeight()));
    final JButton names = new JButton("⋯");
    Theme.setTertiaryButtonStyle(names);
    final String manyTip = "Many territories at once: names and pictures as files, remove";
    names.setToolTipText(manyTip);
    names.getAccessibleContext().setAccessibleName(manyTip);
    names.addActionListener(e -> namesMenu.show(names, 0, names.getHeight()));
    // over the list's count line, which the list draws itself
    final JPanel listCard =
        new JPanel(null) {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          public void doLayout() {
            list.setBounds(0, 0, getWidth(), getHeight());
            final Dimension size = names.getPreferredSize();
            names.setBounds(getWidth() - size.width - Theme.GAP_S, -2, size.width, size.height);
            final Dimension sortSize = sortButton.getPreferredSize();
            sortButton.setBounds(
                getWidth() - size.width - Theme.GAP_S - sortSize.width,
                -2,
                sortSize.width,
                sortSize.height);
          }

          @Override
          public Dimension getPreferredSize() {
            return list.getPreferredSize();
          }

          @Override
          public boolean isOptimizedDrawingEnabled() {
            return false;
          }
        };
    listCard.add(sortButton);
    listCard.add(names);
    listCard.add(list);
    return listCard;
  }

  /** The order of the list, chosen by "Sort ▾" over it. */
  private enum Order {
    NAME("Name"),
    OWNER("Owner"),
    PUS("PUs");

    private final String title;

    Order(final String title) {
      this.title = title;
    }
  }

  /** The territories as the game lists them, or by owner (sea zones last) or by PUs, most first. */
  private List<String> territoriesInOrder() {
    final Game game = project.game();
    final List<String> territories = MapXml.territories(game);
    return switch (sort) {
      case NAME -> territories;
      case OWNER ->
          territories.stream()
              .sorted(
                  Comparator.comparing(
                          (String t) ->
                              MapXml.isWater(game, t)
                                  ? "￿"
                                  : MapXml.owner(game, t).orElse("￾"))
                      .thenComparing(t -> t))
              .toList();
      case PUS ->
          territories.stream()
              .sorted(
                  Comparator.comparingInt((String t) -> -MapXml.production(game, t))
                      .thenComparing(t -> t))
              .toList();
    };
  }

  /** "← All territories" over the chosen territory's form; Esc goes back too. */
  private JComponent newTerritoryCard() {
    final JButton back = new JButton("← All territories");
    Theme.setTertiaryButtonStyle(back);
    back.addActionListener(e -> showList());
    final JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    // the link's text in line with the fields; its hover background reaches out to the left
    top.setBorder(BorderFactory.createEmptyBorder(0, -back.getInsets().left, 0, 0));
    top.add(back);
    final JPanel territoryCard = new JPanel(new BorderLayout(0, Theme.GAP_XS));
    territoryCard.add(top, BorderLayout.NORTH);
    territoryCard.add(inspectorScroll, BorderLayout.CENTER);
    territoryCard.registerKeyboardAction(
        e -> showList(),
        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
        JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
    return territoryCard;
  }

  /**
   * Select, Paint (a roller with ▾), Places (with ▾), Borders and Reshape above the map; Borders
   * and Reshape give the row to their own tools, which change the map's picture.
   */
  private void buildModes() {
    final ButtonGroup group = new ButtonGroup();
    for (final JToggleButton button : List.of(select, paint, decorations)) {
      group.add(button);
    }
    List.of(select, paint).forEach(toolRow::add);
    select.setSelected(true);
    // with the name, as only the glyph shows when the toolbar is short of room
    select.setToolTipText("Select: a click on the map chooses the territory");
    paint.setToolTipText(
        "Paint: give many territories an owner, a capital, PUs, units, rules, effects or"
            + " textures");
    paint.getAccessibleContext().setAccessibleName("Paint");
    select.addActionListener(e -> endMode());
    paint.addActionListener(
        e -> {
          // the click toggled it: the menu decides
          showModeButtons();
          paintMenu().show(paint, 0, paint.getHeight());
        });
    places.getAccessibleContext().setAccessibleName("Places");
    places.setToolTipText(
        "Places: show where the game draws units, names, flags and markers on every territory,"
            + " drag one to move it, Shift+drag a box to choose several and move them together;"
            + " lay out units; create missing places; place decorations");
    places.addActionListener(
        e -> {
          // the click toggled it: the menu decides
          showModeButtons();
          placesMenu().show(places, 0, places.getHeight());
        });
    toolRow.add(places);
    bordersTool.setToolTipText(
        "Borders: draw lines into the map's picture with Draw's border tools, then make"
            + " territories of them, or move a border. The relief is hidden meanwhile");
    bordersTool.addActionListener(e -> drawWith(drawTool));
    toolRow.add(bordersTool);
    reshape.setToolTipText(RESHAPE_TIP);
    reshape.addActionListener(e -> startReshape());
    group.add(reshape);
    toolRow.add(reshape);
    join.setToolTipText(
        "Join: click an island or territory, then the territory it belongs to. They become one"
            + " territory");
    join.addActionListener(e -> startMode(Mode.JOIN));
    group.add(join);
    toolRow.add(join);
    names.setToolTipText("Names: click a territory and type its name there. Enter takes it");
    names.addActionListener(e -> startMode(Mode.NAMES));
    group.add(names);
    toolRow.add(names);
    for (final Tool tool : BorderTools.TOOLS) {
      final JToggleButton button = BorderTools.button(tool);
      button.addActionListener(e -> drawWith(tool));
      group.add(button);
      borderButtons.put(tool, button);
      toolRow.add(button);
    }
    final ButtonGroup reshapeGroup = new ButtonGroup();
    for (final Tool tool : List.of(Tool.BUCKET, Tool.POLYGON)) {
      final JToggleButton button =
          BorderTools.namedButton(
              tool.title,
              tool.glyph,
              tool == Tool.BUCKET
                  ? "Bucket: click a neighbour's area to take all of it"
                  : "Polygon: click its corners, a double-click closes it; or drag around an"
                      + " area");
      button.addActionListener(
          e -> {
            if (reshapeTool != tool) {
              reshapeTool = tool;
              applyMode();
            }
          });
      reshapeGroup.add(button);
      reshapeButtons.put(tool, button);
      toolRow.add(button);
    }
    moveSize.setToolTipText("Across the circle that moves along, in the picture's pixels");
    moveSize.getAccessibleContext().setAccessibleName("Move borders size in pixels");
    moveSize.addChangeListener(
        e -> {
          if (mode == Mode.DRAW && drawTool == Tool.MOVE) {
            applyMode();
          }
        });
    Theme.setPrimaryButtonStyle(applyReshape);
    applyReshape.setToolTipText("Gives the territory the land chosen, as one step");
    applyReshape.addActionListener(e -> applyReshape());
    makeTerritories.setToolTipText(
        "The areas between the lines become territories, as Redraw borders does");
    Theme.setPrimaryButtonStyle(makeTerritories);
    makeTerritories.addActionListener(e -> findDrawnTerritories());
    toolRow.setOpaque(false);
    // what a mode has to set stands in the pill over the map, after its sentence
    drawFields.setOpaque(false);
    List.of(
            eraserLabel,
            borders.eraserSize,
            moveSize,
            borders.shapeTools,
            borders.lineShape,
            borders.lineLook,
            makeTerritories)
        .forEach(drawFields::add);
    reshapeFields.setOpaque(false);
    reshapeFields.add(applyReshape);
    showModeButtons();
  }

  /**
   * The row as the mode has it: the tool's own controls, or Borders' eight tools, or Reshape's
   * two, each with the heading that says so; Reshape is on with a territory that has an outline.
   */
  private void showReshapeTools() {
    final boolean drawing = mode == Mode.DRAW;
    final boolean reshaping = mode == Mode.RESHAPE;
    List.of(select, paint, places, bordersTool, reshape, join, names)
        .forEach(button -> button.setVisible(!drawing && !reshaping));
    bordersTool.setSelected(false);
    borderButtons.values().forEach(button -> button.setVisible(drawing));
    reshapeButtons.values().forEach(button -> button.setVisible(reshaping));
    reshapeButtons.get(reshapeTool).setSelected(true);
    final boolean outlined =
        selected != null
            && !project.getFiles().polygons().getOrDefault(selected, List.of()).isEmpty();
    reshape.setEnabled(outlined || reshaping);
    reshape.setToolTipText(
        outlined || reshaping ? RESHAPE_TIP : "Reshape: choose a territory with an outline first");
    // while a brush is on, Paint says what it paints
    final String painting =
        mode == Mode.PAINT && brush.isPresent()
            ? "Paint: " + kindOf(brush.get()) + " ▾"
            : PAINT_MENU;
    if (!Theme.mapToolName(paint).equals(Optional.of(painting))) {
      Theme.renameMapTool(paint, painting);
    }
    // only while this tool has the map, which the map knows; a mode's own tools have the row
    // to themselves, so their names fit as in Draw
    if (drawing || reshaping) {
      map.hideViews(this);
    } else {
      map.showViews(this);
    }
    if (drawing) {
      map.showHeading(this, "Borders", "edit the picture");
    } else if (reshaping) {
      map.showHeading(this, "Reshape", "take neighbours' land");
    } else {
      map.showHeading(
          this,
          title(),
          switch (mode) {
            case PAINT -> "paint " + brush.map(this::kindInWords).orElse("");
            case DECORATE -> "place decorations";
            case MOVE_PLACES -> "move places";
            case SPLIT -> "split a territory";
            case MERGE -> "merge territories";
            case JOIN -> "join territories";
            case NAMES -> "name territories";
            default -> "select";
          });
    }
  }

  // the brush's kind within a sentence: "owner", but "PUs"
  private String kindInWords(final Brush painted) {
    final String kind = kindOf(painted);
    return kind.equals("PUs") ? kind : kind.toLowerCase(Locale.ROOT);
  }

  // what a brush paints, in a word, for Paint's button and the heading
  private String kindOf(final Brush painted) {
    if (painted.texture().isPresent() || painted == NO_TEXTURE) {
      return "Texture";
    }
    if (painted.effect().isPresent() || painted == NO_EFFECTS) {
      return "Effects";
    }
    if (painted == CAPITAL) {
      return "Capital";
    }
    if (painted == pusBrush) {
      return "PUs";
    }
    if (painted.title().toLowerCase(Locale.ROOT).contains("units")) {
      return "Units";
    }
    return painted.title().endsWith("assable") ? "Passable" : "Owner";
  }

  /** Draws borders with the tool; the chosen one again changes nothing, so a half-set line stays. */
  private void drawWith(final Tool tool) {
    if (mode == Mode.DRAW && drawTool == tool) {
      return;
    }
    drawTool = tool;
    if (mode == Mode.DRAW) {
      applyMode();
    } else {
      startMode(Mode.DRAW);
    }
  }

  /**
   * A check per kind of place in plain words, several at once, the menu staying open to check
   * more: the units', then the others by name, the sea zones' rare ones behind a line ({@link
   * Marker#IN_MENUS}); a kind the map shows no place of says "(none)", one whose file does not read
   * "(not read)". Then laying out unit places and creating the missing ones, each a menu of its
   * own.
   */
  JPopupMenu placesMenu() {
    final JPopupMenu menu = new JPopupMenu();
    menu.add(placesItem("Unit places", MapFiles.PLACEMENTS, PlaceKind.UNITS));
    menu.add(placesItem(Marker.IN_MENUS.get(0)));
    menu.add(placesItem("Centers", MapFiles.CENTERS, PlaceKind.CENTERS));
    menu.add(placesItem(Marker.IN_MENUS.get(1)));
    final JCheckBoxMenuItem decorate =
        new JCheckBoxMenuItem(
            withNote(
                "Decorations",
                project.getFiles().placesUnread(MapFiles.DECORATIONS)
                    ? Optional.of(NOT_READ)
                    : Optional.of(NONE)
                        .filter(n -> project.getFiles().places().decorations().isEmpty())),
            mode == Mode.DECORATE);
    decorate.getAccessibleContext().setAccessibleName("Decorations");
    decorate.setToolTipText(
        (decorationPicture.getItemCount() > 0
                ? "Place pictures from the map's misc folder anywhere on the map"
                : "The map's misc folder has no pictures to place; Files imports them")
            + " — decorations.txt");
    decorate.setEnabled(decorationPicture.getItemCount() > 0);
    decorate.addActionListener(
        e -> {
          if (decorate.isSelected()) {
            startMode(Mode.DECORATE);
          } else {
            endMode();
          }
        });
    menu.add(decorate);
    Marker.IN_MENUS.subList(2, 6).forEach(marker -> menu.add(placesItem(marker)));
    menu.addSeparator();
    Marker.IN_MENUS.subList(6, 9).forEach(marker -> menu.add(placesItem(marker)));
    menu.addSeparator();
    menu.add(layOutMenu());
    menu.add(createMissingMenu());
    final JMenuItem reload = new JMenuItem("Reload all places from the files");
    reload.setToolTipText(
        "Reads place.txt, the marker files and decorations.txt again, eg changed by hand or with"
            + " another program while the map is open");
    reload.setEnabled(project.getFolder().isPresent());
    reload.addActionListener(e -> reloadPlaces());
    menu.add(reload);
    return menu;
  }

  /** The places as the files have them now, as one step; places not saved yet are asked about. */
  private void reloadPlaces() {
    if (project.hasUnsavedPlaces()
        && !Dialogs.confirm(
            page,
            "Reload all places from the files",
            "Places changed here are not saved yet. Reloading shows the files' places instead;"
                + " Undo brings yours back.",
            "Reload")) {
      return;
    }
    final int changed = project.reloadPlaces();
    // the reloaded unit places show, else a map maker sees nothing of them
    if (!shownPlaces.shows(PlaceKind.UNITS)
        && !project.getFiles().places().units().isEmpty()
        && !project.getFiles().placesUnread(MapFiles.PLACEMENTS)) {
      shownPlaces = shownPlaces.with(PlaceKind.UNITS);
      showModeButtons();
      map.showPlaces(shownPlaces);
    }
    if (changed == 0) {
      Dialogs.toast(page, "The files have the places shown here");
    } else {
      Dialogs.toast(
          page,
          "✓ Places reloaded from the files: " + changed + " changed",
          "Undo",
          project::undo);
    }
  }

  /** The marker's places in the menu, in plain words. */
  private static String placesName(final Marker marker) {
    return switch (marker) {
      case NAME -> "Names";
      case VALUE -> "PUs";
      case CAPITAL -> "Capitals";
      case VICTORY_CITY -> "Victory cities";
      case BLOCKADE -> "Blockades";
      case CONVOY -> "Convoys";
      case COMMENT -> "Comments";
      case KAMIKAZE -> "Kamikaze";
      case EFFECT -> "Terrain effects";
    };
  }

  /** How many places a territory gets at most, then each layout for the chosen one and for all. */
  private JMenu layOutMenu() {
    final JMenu layOut = new JMenu("Lay out unit places");
    final JPanel most = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    most.setOpaque(false);
    // in line with the items: a centered panel would push the menu's rows apart
    most.setAlignmentX(Component.LEFT_ALIGNMENT);
    // the rows start where the items' texts do, the flow's gap before the first one
    final int textStart = menuTextStart();
    most.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_XS, textStart - Theme.GAP_S, Theme.GAP_XS, 0));
    final JLabel atMost = new JLabel("At most");
    atMost.setLabelFor(mostPlaces);
    most.add(atMost);
    most.add(mostPlaces);
    most.add(new JLabel("per territory"));
    mostPlaces.setToolTipText("More units than places go on beside the last place");
    layOut.add(most);
    final JPanel centers = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    centers.setOpaque(false);
    centers.setAlignmentX(Component.LEFT_ALIGNMENT);
    centers.setBorder(BorderFactory.createEmptyBorder(0, textStart - Theme.GAP_S, Theme.GAP_XS, 0));
    moveCenters.setOpaque(false);
    moveCenters.setToolTipText(
        "A territory short of places gets its center moved to where more units fit, inside it;"
            + " one undo takes centers and places back");
    moveCentersBy.getAccessibleContext().setAccessibleName("Move centers up to, in px");
    centers.add(moveCenters);
    centers.add(moveCentersBy);
    centers.add(new JLabel("px)"));
    layOut.add(centers);
    // the places are laid out for units of this size; a menu may be a window of its own, so the
    // link gets the way to the tool
    final JComponent size =
        Help.link(
            unitSizeLine(project.getFiles()),
            "Map look",
            () -> {
              MenuSelectionManager.defaultManager().clearSelectedPath();
              openTool.accept("Map look", null);
            });
    size.setAlignmentX(Component.LEFT_ALIGNMENT);
    size.setBorder(BorderFactory.createEmptyBorder(0, textStart, Theme.GAP_XS, 0));
    layOut.add(size);
    for (final UnitLayout layout : UnitLayout.values()) {
      final String name =
          layout == UnitLayout.SQUEEZE ? "Round the center" : "In rows below the center";
      layOut.addSeparator();
      Optional.ofNullable(selected)
          .filter(project.getFiles().polygons()::containsKey)
          .ifPresent(t -> layOut.add(layOutItem(name + " — in " + t, layout, List.of(t))));
      layOut.add(
          layOutItem(
              name + " — in all territories",
              layout,
              List.copyOf(project.getFiles().polygons().keySet())));
    }
    return layOut;
  }

  /** Where a menu item's text starts: its margin, the column for icons and the gap after it. */
  private static int menuTextStart() {
    return UIScale.scale(
        Optional.ofNullable(UIManager.getInsets("MenuItem.margin")).map(i -> i.left).orElse(6)
            + Optional.ofNullable(UIManager.getDimension("MenuItem.minimumIconSize"))
                .map(d -> d.width)
                .orElse(16)
            + UIManager.getInt("MenuItem.iconTextGap"));
  }

  /** The size the game draws units at, as map.properties says, eg before laying out places. */
  static String unitSizeLine(final MapFiles files) {
    final Dimension picture = files.unitPictureSize();
    return "Units are drawn "
        + picture.width
        + " × "
        + picture.height
        + " px at "
        + Math.round(files.unitScale() * 100)
        + " %";
  }

  /** Lays out the territories' unit places as one step, and shows them. */
  private JMenuItem layOutItem(
      final String text, final UnitLayout layout, final List<String> territories) {
    final JMenuItem item = new JMenuItem(text);
    item.setToolTipText(
        layout == UnitLayout.SQUEEZE
            ? "Places round the center, clockwise from 12:00, 4 px apart"
            : "Places in rows below the center, the first at 6:00, 4 px apart");
    item.addActionListener(e -> layOut(layout, territories));
    return item;
  }

  /** The territories' unit places laid out with the Places menu's settings, as one step. */
  private void layOut(final UnitLayout layout, final List<String> territories) {
    final Optional<String> refused = project.whyNoPlaces(MapFiles.PLACEMENTS);
    if (refused.isPresent()) {
      Dialogs.toast(
          page, refused.get(), "Files", () -> MapMakerWindow.openTool(page, "Files", null));
      return;
    }
    final int most = (Integer) mostPlaces.getValue();
    if (moveCenters.isSelected()) {
      layOutMovingCenters(layout, most, territories, (Integer) moveCentersBy.getValue());
      return;
    }
    project.layOutUnitPlaces(layout, most, territories);
    shownPlaces = shownPlaces.with(PlaceKind.UNITS);
    showModeButtons();
    map.showPlaces(shownPlaces);
  }

  /**
   * Lays out the places with centers moved, in the background, as each center tried is a layout of
   * its own and a big map takes seconds; taken as one step only if the files did not change
   * meanwhile.
   */
  private void layOutMovingCenters(
      final UnitLayout layout, final int most, final List<String> territories, final int within) {
    final MapFiles files = project.getFiles();
    Dialogs.toast(page, "Laying out unit places…");
    new SwingWorker<MapFiles, Void>() {
      @Override
      protected MapFiles doInBackground() {
        return files.withUnitPlacesLaidOut(layout, most, territories, within);
      }

      @Override
      protected void done() {
        final MapFiles laidOut;
        try {
          laidOut = get();
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        } catch (final ExecutionException e) {
          final Throwable cause = e.getCause();
          Dialogs.warn(
              page,
              "Lay out unit places",
              Optional.ofNullable(cause.getMessage()).orElse(cause.getClass().getSimpleName()));
          return;
        }
        if (project.getFiles() != files) {
          Dialogs.toast(page, "! The map changed while places were laid out. Lay them out again.");
          return;
        }
        project.editFiles(f -> laidOut);
        final long moved =
            territories.stream()
                .filter(t -> !Objects.equals(laidOut.centers().get(t), files.centers().get(t)))
                .count();
        Dialogs.toast(
            page,
            "✓ Unit places laid out · "
                + moved
                + (moved == 1 ? " center moved" : " centers moved"),
            "Undo",
            project::undo);
        shownPlaces = shownPlaces.with(PlaceKind.UNITS);
        showModeButtons();
        map.showPlaces(shownPlaces);
      }
    }.execute();
  }

  /**
   * Per kind of place, and for all, how many territories miss their line in its file; an item
   * creates them.
   */
  private JMenu createMissingMenu() {
    final JMenu create = new JMenu("Create missing places");
    final List<Enum<?>> kinds = new ArrayList<>(List.of(PlaceKind.UNITS));
    kinds.addAll(List.of(Marker.values()));
    // every territory is asked about, per kind
    final Game territories = MapXml.withTerritoryAttachmentsOnly(project.game());
    int all = 0;
    for (final Enum<?> kind : kinds) {
      final int missing = missingPlaces(territories, kind);
      all += missing;
      final String file = kind instanceof Marker marker ? marker.getFile() : MapFiles.PLACEMENTS;
      final JMenuItem item =
          createMissingItem(
              kind instanceof Marker marker ? placesName(marker) : "Unit places",
              missing,
              "Each territory without a line in "
                  + file
                  + " gets its found place there; places set already stay",
              List.of(kind));
      if (project.getFiles().placesUnread(file)) {
        item.setText(item.getText().replaceFirst(" — .*", " — file does not read"));
        item.setToolTipText(
            file + " does not read, eg for a name twice: open it in Files to put it right");
      }
      create.add(item);
    }
    create.addSeparator();
    create.add(
        createMissingItem(
            "All kinds",
            all,
            "Each territory gets the found place of every kind it has none of; places set already"
                + " stay",
            kinds));
    return create;
  }

  private int missingPlaces(final Game territories, final Enum<?> kind) {
    final MapFiles files = project.getFiles();
    return kind instanceof Marker marker
        ? files.withoutMarkerPlace(territories, marker).size()
        : files.withoutUnitPlaces().size();
  }

  private JMenuItem createMissingItem(
      final String name, final int missing, final String tip, final List<Enum<?>> kinds) {
    final JMenuItem item =
        new JMenuItem(name + " — " + (missing == 0 ? "none missing" : missing + " missing"));
    item.setEnabled(missing > 0);
    item.setToolTipText(tip);
    item.addActionListener(e -> createMissingPlaces(kinds));
    return item;
  }

  /**
   * Gives every territory that misses a place of these kinds its found one, as one step, so the
   * next save writes them; one kind then shows on the map.
   */
  void createMissingPlaces(final List<Enum<?>> kinds) {
    commit();
    // a marker's place is found from the territory's own attachment
    final Game game = MapXml.withTerritoryAttachmentsOnly(project.game());
    final int missing = kinds.stream().mapToInt(kind -> missingPlaces(game, kind)).sum();
    project.editFiles(
        files -> {
          MapFiles filled = files;
          for (final Enum<?> kind : kinds) {
            filled =
                kind instanceof Marker marker
                    ? filled.withMissingMarkerPlaces(game, marker)
                    : filled.withMissingUnitPlaces();
          }
          return filled;
        });
    if (kinds.size() == 1) {
      shownPlaces = shownPlaces.with(kinds.getFirst());
      showModeButtons();
      map.showPlaces(shownPlaces);
    }
    Dialogs.toast(
        page,
        "✓ "
            + missing
            + (missing == 1 ? " place created." : " places created.")
            + " The next save writes "
            + (missing == 1 ? "it." : "them."));
  }

  private JCheckBoxMenuItem placesItem(final Marker marker) {
    return placesItem(placesName(marker), marker.getFile(), marker);
  }

  private JCheckBoxMenuItem placesItem(final String text, final String file, final Enum<?> kind) {
    final MapFiles files = project.getFiles();
    final Game game = project.game();
    // what the map shows of the kind: found places too, so none only where no territory has one
    final boolean none =
        kind instanceof Marker marker
            ? files.polygons().keySet().stream()
                .noneMatch(
                    t ->
                        files.draws(game, marker, t)
                            || (marker.keepsUnused()
                                && files.places().markers(marker).containsKey(t)))
            : files.polygons().isEmpty();
    final JCheckBoxMenuItem item =
        new JCheckBoxMenuItem(
            withNote(
                text,
                files.placesUnread(file)
                    ? Optional.of(NOT_READ)
                    : Optional.of(NONE).filter(n -> none)),
            shownPlaces.shows(kind));
    item.getAccessibleContext().setAccessibleName(text);
    item.setToolTipText(
        (kind == Marker.VALUE
                ? "Where the game draws a territory's PUs; the Values view shows them at its"
                    + " center. "
                : "")
            + "Shown on every territory, to drag; a right-click there for more"
            + (kind == PlaceKind.UNITS
                ? "; a click in the chosen territory adds a place"
                : "")
            + " — "
            + file);
    item.putClientProperty("CheckBoxMenuItem.doNotCloseOnMouseClick", true);
    item.addActionListener(
        e -> {
          shownPlaces = item.isSelected() ? shownPlaces.with(kind) : shownPlaces.without(kind);
          showModeButtons();
          map.showPlaces(shownPlaces);
        });
    return item;
  }

  /** The kind's name, with a grey note after it, eg "(none)" when the map shows no such place. */
  private static String withNote(final String name, final Optional<String> note) {
    return note.map(
            n ->
                "<html>"
                    + name
                    + " <font color='"
                    + Theme.convertColorToHex(Theme.getSecondaryTextColor())
                    + "'>"
                    + n
                    + "</font></html>")
        .orElse(name);
  }

  /** The kind of place a file holds, eg name_place.txt the names'; none for another file. */
  private static Optional<Enum<?>> placeKind(final String file) {
    if (MapFiles.PLACEMENTS.equals(file)) {
      return Optional.of(PlaceKind.UNITS);
    }
    if (MapFiles.CENTERS.equals(file)) {
      return Optional.of(PlaceKind.CENTERS);
    }
    return Arrays.stream(Marker.values())
        .filter(marker -> marker.getFile().equals(file))
        .findFirst()
        .map(marker -> marker);
  }

  @Override
  public boolean usesMap() {
    return true;
  }

  @Override
  public String title() {
    return "Territories";
  }

  @Override
  public Glyph glyph() {
    return Glyph.TERRITORIES;
  }

  @Override
  public String hint() {
    return "Click a territory to change it. Use Paint to give many territories an owner, a value"
        + " or units at once.";
  }

  @Override
  public String files() {
    return "the game file (games/*.xml); centers.txt, polygons.txt and the place files";
  }

  @Override
  public JComponent page() {
    return page;
  }

  @Override
  public void showing() {
    map.useFor(MapMode.GAME, this, "select", toolRow, this::clickOnMap);
    map.showPlaces(shownPlaces);
    applyMode();
    map.select(selected);
  }

  /**
   * Shows the territory; or, for a place file's name, eg name_place.txt from Files, its kind of
   * place on every territory, with the Places menu open to create the missing ones.
   */
  @Override
  public void show(final String territory) {
    final Optional<Enum<?>> kind =
        placeKind(territory).filter(k -> !MapXml.territories(project.game()).contains(territory));
    if (kind.isPresent()) {
      shownPlaces = shownPlaces.with(kind.get());
      showModeButtons();
      map.showPlaces(shownPlaces);
      SwingUtilities.invokeLater(
          () -> {
            if (places.isShowing()) {
              placesMenu().show(places, 0, places.getHeight());
            }
          });
      return;
    }
    choose(territory);
    list.choose(territory);
    map.scrollTo(territory);
  }

  /** "Sea zone", "Italians · 1 PU", "No owner · 2 PUs", with " ●" when changed. */
  private String detail(final String territory) {
    final Game game = project.game();
    final String kind =
        MapXml.isWater(game, territory)
            ? "Sea zone"
            : MapXml.owner(game, territory).orElse(NO_OWNER);
    final int value = MapXml.production(game, territory);
    return kind
        + (value > 0 ? " · " + pus(value) : "")
        + (project.isChanged(territory) ? " ●" : "");
  }

  private static String pus(final int value) {
    return value == 1 ? "1 PU" : value + " PUs";
  }

  @Override
  public void commit() {
    typing.ifPresent(Runnable::run);
  }

  /** Makes the spinner take each valid number as it is typed, not only on Enter or focus-lost. */
  private static void takeAsTyped(final JSpinner spinner) {
    final JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor) spinner.getEditor();
    ((DefaultFormatter) editor.getTextField().getFormatter()).setCommitsOnValidEdit(true);
  }

  /** A click on the map: paints the brush, if any, and chooses the territory. */
  void clickOnMap(final String territory) {
    clickOnMap(territory, map.clicked());
  }

  /** As {@link #clickOnMap(String)}, the click at this point of the map, eg on an island. */
  void clickOnMap(final String territory, final Point at) {
    if (mode == Mode.SPLIT || mode == Mode.DRAW) {
      // a click while drawing the line must not change the territory being cut
      return;
    }
    // a text being typed is the shown territory's, before the inspector shows another
    commit();
    if (mode == Mode.MERGE && selected != null) {
      // the keeper stays chosen: each click brings it another part
      final Game game = project.game();
      if (MapXml.isWater(game, territory) && !MapXml.isWater(game, selected)) {
        addIsland(selected, territory, at);
      } else if (!territory.equals(selected)) {
        merge(selected, territory);
      }
      return;
    }
    // the commit may have renamed the territory clicked, eg by a name typed in the panel
    final String clicked =
        MapXml.territories(project.game()).contains(territory)
            ? territory
            : project.getFiles().territoryAt(at.x, at.y).orElse(territory);
    if (mode == Mode.JOIN) {
      joinAt(clicked);
      return;
    }
    if (mode == Mode.NAMES) {
      choose(clicked);
      list.choose(clicked);
      // Enter renames it; closed otherwise, eg by a click beside it, it takes what was typed too
      map.askNameAt(
          at,
          clicked,
          typed -> whyNotName(clicked, typed),
          typed -> nameOnMap(clicked, typed),
          typed -> nameOnMap(clicked, typed));
      return;
    }
    final boolean capitalBrush = mode == Mode.PAINT && brush.equals(Optional.of(CAPITAL));
    final boolean capitalsWanted = capitalBrush && !MapGuide.withoutCapital(project).isEmpty();
    final Optional<String> capitalBefore =
        MapXml.owner(project.game(), territory)
            .filter(owner -> capitalBrush)
            .map(owner -> MapXml.capitalsOf(project.game(), owner))
            .filter(capitals -> capitals.size() == 1)
            .map(List::getFirst);
    final Game before = project.game();
    brush.filter(b -> mode == Mode.PAINT).ifPresent(b -> paint(b, List.of(territory)));
    final boolean capitalPainted = capitalBrush && project.game() != before;
    if (capitalPainted && capitalsWanted && MapGuide.withoutCapital(project).isEmpty()) {
      // the last capital: the brush has done its work, and a later click must not move one
      final boolean stepTold = map.goalStep().filter(Step.Id.CAPITALS::equals).isPresent();
      endMode();
      if (!stepTold) {
        Dialogs.toast(page, "✓ Every nation with land has its capital");
      }
    } else if (capitalPainted) {
      tellCapital(territory, capitalBefore);
    }
    choose(territory);
    list.choose(territory);
  }

  /**
   * Join's click: the first chooses the island or territory to join, the second the territory it
   * becomes part of ({@link #merge}); Join stays on for the next one. As in Draw, the first click
   * stays when the second is refused, not agreed to or on the same territory.
   */
  private void joinAt(final String territory) {
    final Optional<String> first = joining;
    if (first.isEmpty()) {
      joining = Optional.of(territory);
    } else if (first.get().equals(territory)) {
      Dialogs.toast(page, "! Click another territory, the one it belongs to.");
    } else if (merge(territory, first.get())) {
      joining = Optional.empty();
    }
    // the territory clicked first, then the keeper after a join, as the other is gone
    if (first.isEmpty() || joining.isEmpty()) {
      choose(territory);
      list.choose(territory);
    }
    applyMode();
  }

  /** Why the territory cannot take the name typed; empty for its own name or one it can take. */
  Optional<String> whyNotName(final String territory, final String typed) {
    final String name = typed.strip();
    if (name.equals(territory)) {
      return Optional.empty();
    }
    return name.isEmpty()
        ? Optional.of("a territory needs a name")
        : project.whyNotRenamed(territory, name);
  }

  /** Renames the territory to what was typed in Names' field, one step; says why not in a toast. */
  void nameOnMap(final String territory, final String typed) {
    final String name = typed.strip();
    if (name.equals(territory)) {
      return;
    }
    final Optional<String> why = whyNotName(territory, name);
    if (why.isPresent() || !renamed(territory, name)) {
      Dialogs.toast(page, "! Not named \"" + name + "\": " + why.orElse(NAME_REFUSED));
    }
  }

  /** Renames the territory, chosen under its new name; false, changing nothing, if refused. */
  private boolean renamed(final String territory, final String name) {
    refusedName = Optional.empty();
    final Optional<String> joiningBefore = joining;
    // chosen before the change, so that the inspector shown after it is the renamed one's, and
    // Join's first click goes along with its territory's name
    selected = name;
    joining = joining.map(first -> first.equals(territory) ? name : first);
    if (project.rename(territory, name)) {
      list.choose(name);
      map.select(name);
      return true;
    }
    selected = territory;
    joining = joiningBefore;
    return false;
  }

  /** "Canada's capital is now Ottawa (was Toronto)", with Undo, as a click moved it. */
  private void tellCapital(final String territory, final Optional<String> before) {
    final String owner = MapXml.owner(project.game(), territory).orElse("");
    final int capitals = MapXml.capitalsOf(project.game(), owner).size();
    Dialogs.toast(
        page,
        capitals > 1
            ? "✓ " + territory + " is another capital of " + owner + " (it has " + capitals + ")"
            : "✓ "
                + owner
                + "'s capital is now "
                + territory
                + before.map(was -> " (was " + was + ")").orElse(""),
        "Undo",
        project::undo);
  }

  /** A drag across the map with a brush: paints each territory it passed, as one step. */
  void paintStroke(final List<String> territories) {
    commit();
    // capitals are clicked one by one: a drag across land would make every territory one
    brush
        .filter(b -> mode == Mode.PAINT && b != CAPITAL)
        .ifPresent(b -> paint(b, territories));
  }

  /** The brush on the territories as one step: a brush changes the game or the files. */
  private void paint(final Brush b, final List<String> territories) {
    project.edit(
        game -> {
          Game painted = game;
          for (final String territory : territories) {
            painted = b.paint().apply(painted, territory);
          }
          return painted;
        });
    project.editFiles(
        files -> {
          MapFiles painted = files;
          for (final String territory : territories) {
            painted = b.paintFiles().apply(painted, territory);
          }
          return painted;
        });
  }

  /** A choice in the list also brings the territory into view; one on the map is in it. */
  private void chooseInList(final String territory) {
    choose(territory);
    map.scrollTo(territory);
  }

  private void choose(final String territory) {
    commit();
    final boolean another = !territory.equals(selected);
    selected = territory;
    card = TERRITORY;
    map.select(territory);
    if (another) {
      refusedName = Optional.empty();
      // the line cuts the territory chosen before; the banner names the one whose places move
      if (mode == Mode.SPLIT
          || mode == Mode.MERGE
          || mode == Mode.MOVE_PLACES
          || mode == Mode.RESHAPE) {
        if (mode != Mode.MOVE_PLACES) {
          resetMode();
        }
        refreshMap();
      }
    }
    showInspector();
    if (another) {
      inspectorScroll.getViewport().setViewPosition(new Point());
    }
  }

  /** Back to the list; the territory stays chosen on the map. */
  private void showList() {
    commit();
    card = LIST;
    list.choose(selected);
    showInspector();
  }

  // ---- modes

  private void startMode(final Mode started) {
    commit();
    resetMode();
    mode = started;
    applyMode();
  }

  /** Back to Select, as Done, Esc or Select do. */
  private void endMode() {
    resetMode();
    applyMode();
    showInspector();
  }

  private void resetMode() {
    mode = Mode.SELECT;
    brush = Optional.empty();
    copySource = Optional.empty();
    paintedEffect = Optional.empty();
    pendingCut = Optional.empty();
    joining = Optional.empty();
    reshapePainted = new Area();
    reshapeTakes = Map.of();
    map.endGoal();
  }

  /** The map as the mode needs it, only while this tool has the map. */
  private void refreshMap() {
    if (page.isShowing()) {
      applyMode();
    } else {
      showModeButtons();
    }
  }

  /** The mode on the map: what a click or drag does, and the banner that says so. */
  private void applyMode() {
    showModeButtons();
    final String territory = Objects.requireNonNullElse(selected, "");
    final Set<String> withEffect = paintedEffect.map(this::territoriesWith).orElse(Set.of());
    switch (mode) {
      case SELECT -> {
        map.stopEditingPlaces();
        // with the Places menu's Unit places shown, a click in the chosen territory adds a place
        map.addUnitPlacesByClick();
        map.hideBanner();
      }
      case PAINT -> {
        if (brush.equals(Optional.of(CAPITAL))) {
          // click only: no drag paints, so none shows its territories filled
          map.stopEditingPlaces();
        } else {
          map.paintStrokes(this::paintStroke);
        }
        // a tool that stays chosen, as Draw's: Select ends it
        map.showPill(
            "Paints " + kindInWords(brush.orElseThrow()),
            Theme.getAccentColor(),
            brush.orElseThrow().banner(),
            map.goalStep()
                .filter(Step.Id.LAND::equals)
                .map(step -> (JComponent) nationBox())
                .or(() -> brush.flatMap(Brush::texture).map(this::offsetBox))
                // by identity: a nation or effect may have its title
                .or(() -> brush.filter(b -> b == pusBrush).map(b -> pusBox()))
                .orElseGet(JLabel::new));
        // Select is the neutral tool here: Esc goes back to it, after a stroke begun is dropped
        map.onEscape(this::endMode);
        paintedEffect.ifPresent(
            effect -> {
              map.showGoal(
                  "Terrain effect " + effect,
                  SearchList.count(
                      withEffect.size(), withEffect.size(), "territory", "territories"),
                  "Back to Terrain effects",
                  () -> openTool.accept("Terrain effects", effect));
            });
      }
      case DECORATE -> {
        if (decorationPicture.getSelectedItem() instanceof String picture) {
          map.editDecorations(picture);
        } else {
          map.stopEditingPlaces();
        }
        decorationPicture.setToolTipText(
            "The picture a click places: " + decorationPicture.getSelectedItem());
        map.showPill(
            "Places decorations",
            Theme.getAccentColor(),
            "Click the map to place the picture chosen here. Drag one or press the arrow keys"
                + " to move it; right-click or Delete removes it.",
            decorationPicture,
            this::endMode);
      }
      case MOVE_PLACES -> {
        map.editPlaces();
        map.showPill(
            "Moves places",
            Theme.getAccentColor(),
            "Moving "
                + territory
                + "'s places: drag one to move it, click inside to add a unit place,"
                + " right-click for more.",
            new JLabel(),
            this::endMode);
      }
      case MERGE -> {
        map.stopEditingPlaces();
        map.showEditPill(
            "Merging into "
                + territory
                + ": click each territory that belongs to it"
                + (MapXml.isWater(project.game(), territory) ? "" : ", or an island in the sea")
                + ". Esc ends.",
            this::endMode);
      }
      case JOIN -> {
        map.stopEditingPlaces();
        if (joining.isEmpty()) {
          // a tool that stays chosen, as Draw's Join: Esc goes back to Select
          map.showPill(
              "Joins territories",
              Theme.getAccentColor(),
              "Click the island or territory to join to another territory.",
              new JLabel());
          map.onEscape(this::endMode);
        } else {
          // the first click is a state to leave: × or Esc drops it
          map.showPill(
              "Joins territories",
              Theme.getAccentColor(),
              "Now click the territory " + joining.get() + " belongs to.",
              new JLabel(),
              () -> {
                joining = Optional.empty();
                applyMode();
              });
        }
      }
      case NAMES -> {
        map.stopEditingPlaces();
        // a tool that stays chosen, as Draw's Names: Esc goes back to Select
        map.showPill(
            "Names territories",
            Theme.getAccentColor(),
            "Click a territory and type its name there. Enter takes it.",
            new JLabel());
        map.onEscape(this::endMode);
      }
      case DRAW -> {
        borderStyle()
            .ifPresentOrElse(
                style -> {
                  final String how =
                      drawTool == Tool.MOVE ? armMove() : borders.arm(drawTool, style);
                  showLinesDrawn();
                  // an edit mode: each line changes the map's picture, which the badge says
                  map.showPill(
                      "Edits the picture", Theme.getDangerColor(), how, drawFields, this::endMode);
                },
                () -> {
                  // no click places or draws anything while it says why it cannot draw
                  map.stopEditingPlaces();
                  map.showNote(noLineReason(), this::endMode);
                });
      }
      case RESHAPE -> {
        // held in the background, so Apply can redraw the border in it
        borderStyle();
        armReshape();
        map.showPill(
            "Reshapes",
            Theme.getAccentColor(),
            "■ "
                + territory
                + " · click or outline neighbours' land to give it. To shift a border: Borders ›"
                + " Move.",
            reshapeFields,
            "Cancel",
            this::endMode);
      }
      case SPLIT -> {
        map.drawLine(this::lineDrawn, line -> cut(line).isPresent());
        // after drawLine, which clears the cut
        pendingCut.ifPresent(cut -> map.showCut(cut.split()));
        map.showPill(
            "Splits",
            Theme.getAccentColor(),
            "Splitting "
                + territory
                + ": drag a line across it, from outside its border to outside again.",
            new JLabel(),
            "Cancel",
            this::endMode);
      }
    }
    map.mark(
        mode == Mode.MERGE
            ? Set.of(territory)
            : mode == Mode.JOIN ? joining.map(Set::of).orElse(Set.of()) : withEffect);
    final Optional<String> brushEffect = brush.flatMap(Brush::effect);
    if (mode == Mode.PAINT
        && (brushEffect.isPresent() || brush.equals(Optional.of(NO_EFFECTS)))) {
      map.showEffects(brushEffect);
    } else {
      map.hideEffects();
    }
    if (mode == Mode.PAINT
        && (brush.flatMap(Brush::texture).isPresent() || brush.equals(Optional.of(NO_TEXTURE)))) {
      map.showTextures();
    } else {
      map.hideTextures();
    }
    if (mode == Mode.RESHAPE) {
      map.showOverlay(reshapeOverlay);
    } else if (map.overlay().filter(o -> o == reshapeOverlay).isPresent()) {
      map.hideOverlay();
    }
    // lines go into the picture alone: the relief over it would hide what changed
    if (mode == Mode.DRAW) {
      map.hideRelief();
    } else {
      map.showRelief();
    }
  }

  /** The texture's offset, X and Y, each change a step. */
  private JComponent offsetBox(final String texture) {
    showOffset(texture);
    final JPanel box = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    box.setOpaque(false);
    box.add(new JLabel("Offset X"));
    box.add(textureX);
    box.add(new JLabel("Y"));
    box.add(textureY);
    return box;
  }

  private void showOffset(final String texture) {
    final Point offset = project.getFiles().textureOffset(texture);
    refilling = true;
    textureX.setValue(offset.x);
    textureY.setValue(offset.y);
    refilling = false;
  }

  /** The nation the owner brush paints, to change it without the Paint menu. */
  private JComboBox<String> nationBox() {
    final JComboBox<String> nations =
        new JComboBox<>(MapXml.nations(project.game()).toArray(String[]::new));
    nations.setSelectedItem(brush.map(Brush::title).orElse(null));
    nations.setToolTipText("The nation that gets the land");
    nations.addActionListener(
        e -> {
          if (nations.getSelectedItem() instanceof String nation
              && !brush.map(Brush::title).equals(Optional.of(nation))) {
            paintOwner(nation);
          }
        });
    return nations;
  }

  private void showModeButtons() {
    (switch (mode) {
          case PAINT -> paint;
          case DECORATE -> decorations;
          case DRAW -> borderButtons.get(drawTool);
          case RESHAPE -> reshape;
          case JOIN -> join;
          case NAMES -> names;
          default -> select;
        })
        .setSelected(true);
    movePlaces.setSelected(mode == Mode.MOVE_PLACES);
    borders.eraserSize.setVisible(mode == Mode.DRAW && drawTool == Tool.ERASER);
    moveSize.setVisible(mode == Mode.DRAW && drawTool == Tool.MOVE);
    eraserLabel.setVisible(borders.eraserSize.isVisible() || moveSize.isVisible());
    borders.shapeTools.setVisible(mode == Mode.DRAW && drawTool == Tool.SHAPE);
    borders.lineShape.setVisible(
        mode == Mode.DRAW && (drawTool == Tool.LINE || drawTool == Tool.POLYGON));
    // with the tools that draw a line
    borders.lineLook.setVisible(
        mode == Mode.DRAW && drawTool != Tool.ERASER && drawTool != Tool.MOVE);
    showReshapeTools();
    toolRow.revalidate();
    places.setSelected(mode == Mode.DECORATE || !shownPlaces.equals(ShownPlaces.NONE));
  }

  private Set<String> territoriesWith(final String effect) {
    return Set.copyOf(
        TerritoryEffectsXml.territoriesWith(project.game()).getOrDefault(effect, List.of()));
  }

  /** What a paint click does to a territory, its title and the pill's sentence. */
  private record Brush(
      String title,
      String banner,
      Optional<Icon> icon,
      BiFunction<Game, String, Game> paint,
      Optional<String> effect,
      BiFunction<MapFiles, String, MapFiles> paintFiles,
      Optional<String> texture) {
    Brush(
        final String title,
        final String banner,
        final Optional<Icon> icon,
        final BiFunction<Game, String, Game> paint) {
      this(title, banner, icon, paint, Optional.empty(), (f, t) -> f, Optional.empty());
    }
  }

  /**
   * The Paint menu, built for each click: a menu each for owners, PUs, units, passable, terrain
   * effects and textures, so the whole stays short; Capital, one brush, at the top level.
   */
  JPopupMenu paintMenu() {
    final JPopupMenu menu = new JPopupMenu();
    final Game game = project.game();
    final JMenu owners = new JMenu("Owner");
    for (final String nation : MapXml.nations(game)) {
      owners.add(item(ownerBrush(nation)));
    }
    owners.addSeparator();
    owners.add(
        item(
            new Brush(
                NO_OWNER,
                "Painting no owner: click or drag across land to take its owner away.",
                Optional.empty(),
                (g, t) -> MapXml.isWater(g, t) ? g : MapXml.withOwner(g, t, null))));
    menu.add(owners);
    menu.add(item(CAPITAL));
    final JMenu values = new JMenu(PUS_BRUSH);
    for (final int value : VALUES) {
      values.add(String.valueOf(value)).addActionListener(e -> paintPus(value));
    }
    values.addSeparator();
    final JMenuItem other = values.add("Other…");
    other.setToolTipText("Any other value; the field over the map changes it while painting, too");
    other.addActionListener(e -> askPus());
    menu.add(values);
    menu.add(unitsMenu(game));
    final JMenu passable = new JMenu("Passable");
    passable.add(
        item(
            new Brush(
                "Impassable",
                "Painting impassable: click or drag across territories no unit may enter.",
                Optional.empty(),
                (g, t) -> TerritoryXml.withFlag(g, t, TerritoryXml.IMPASSABLE))));
    passable.add(
        item(
            new Brush(
                "Passable",
                "Painting passable: click or drag across territories units may enter again.",
                Optional.empty(),
                (g, t) -> TerritoryXml.withoutFlag(g, t, TerritoryXml.IMPASSABLE))));
    menu.add(passable);
    final JMenu effects = new JMenu("Terrain effects");
    TerritoryEffectsXml.effects(game).forEach(effect -> effects.add(item(effectBrush(effect))));
    if (effects.getItemCount() == 0) {
      effects.setEnabled(false);
      effects.setToolTipText("The game has none yet: the Terrain effects tool makes them");
    } else {
      effects.addSeparator();
      effects.add(item(NO_EFFECTS));
    }
    menu.add(effects);
    menu.add(texturesMenu(game));
    return menu;
  }

  private JMenu unitsMenu(final Game game) {
    final JMenu units = new JMenu("Units");
    final Optional<String> source =
        Optional.ofNullable(selected).filter(MapXml.territories(game)::contains);
    final JMenuItem copy =
        units.add(source.map(s -> "Copy units of " + s).orElse("Copy units of the chosen one"));
    copy.setEnabled(source.isPresent());
    if (source.isEmpty()) {
      copy.setToolTipText("Choose a territory first");
    }
    source.ifPresent(
        from ->
            copy.addActionListener(
                e -> {
                  paintWith(
                      new Brush(
                          "Copy units of " + from,
                          "Copying "
                              + from
                              + "'s units: click or drag across territories to give them"
                              + " the same starting units, turned to their owner.",
                          Optional.empty(),
                          (g, t) ->
                              MapXml.territories(g).contains(from)
                                  ? MapXml.withUnitsCopied(g, from, t)
                                  : g));
                  copySource = Optional.of(from);
                }));
    units.add(
        item(
            new Brush(
                "Clear units",
                "Clearing units: click or drag across territories to take their starting units"
                    + " away.",
                Optional.empty(),
                (g, t) -> MapXml.withTerritoryUnits(g, t, List.of()))));
    return units;
  }

  /**
   * The textures as tiles in a grid, each on the color it lies on; then clearing and adding. The
   * tiles are items of the menu itself, laid out in its grid, so the arrow keys reach them.
   */
  private JMenu texturesMenu(final Game game) {
    final JMenu textures = new JMenu("Textures");
    final MapFiles files = project.getFiles();
    final List<String> names = Textures.names(files);
    final Set<String> onWater =
        files.textures().entrySet().stream()
            .filter(e -> MapXml.isWater(game, e.getKey()))
            .map(Map.Entry::getValue)
            .collect(Collectors.toUnmodifiableSet());
    // many textures, eg found ones, in a wider grid, so the menu stays short
    final int columns = names.size() > 3 * TILE_COLUMNS ? 2 * TILE_COLUMNS : TILE_COLUMNS;
    final JPopupMenu popup = textures.getPopupMenu();
    popup.setLayout(new GridBagLayout());
    final GridBagConstraints cell = new GridBagConstraints();
    for (int i = 0; i < names.size(); i++) {
      final String texture = names.get(i);
      final boolean water = texture.endsWith(" sea") || onWater.contains(texture);
      final Optional<Icon> picture =
          Textures.icon(files, texture, water ? MapCanvas.SEA : MapCanvas.NEUTRAL)
              .map(ImageIcon::new);
      // a picture that does not read: its name instead
      final JMenuItem tile = new JMenuItem(picture.isPresent() ? "" : texture);
      picture.ifPresent(tile::setIcon);
      tile.setToolTipText(texture);
      tile.getAccessibleContext().setAccessibleName(texture);
      tile.addActionListener(e -> paintWith(textureBrush(texture)));
      cell.gridx = i % columns;
      cell.gridy = i / columns;
      popup.add(tile, cell);
    }
    // the rows below span the grid
    final GridBagConstraints row = new GridBagConstraints();
    row.gridx = 0;
    row.gridwidth = GridBagConstraints.REMAINDER;
    row.fill = GridBagConstraints.HORIZONTAL;
    row.weightx = 1;
    popup.add(new JPopupMenu.Separator(), row);
    popup.add(item(NO_TEXTURE), row);
    final Optional<Path> folder = files.folder();
    final JMenuItem own = new JMenuItem("Import texture…");
    popup.add(own, row);
    own.setEnabled(folder.isPresent());
    own.setToolTipText(
        folder.isPresent()
            ? "Copies a picture into the map's textures folder; it is repeated over the territory"
            : "Save the map first: the picture goes into its folder.");
    folder.ifPresent(f -> own.addActionListener(e -> importTexture(f)));
    final JMenuItem find = new JMenuItem("Find textures in the map…");
    popup.add(find, row);
    final boolean canFind = folder.isPresent() && files.hasPictureOrRelief();
    find.setEnabled(canFind);
    find.setToolTipText(
        canFind
            ? "Finds the textures painted into the map's picture or relief, as brushes"
            : folder.isEmpty()
                ? "Save the map first: the textures go into its folder."
                : "The map has no picture or relief to find textures in.");
    folder.ifPresent(f -> find.addActionListener(e -> findTextures(f)));
    return textures;
  }

  /** Paints the value; the pill's field changes it while painting. */
  void paintPus(final int value) {
    paintedPus.setValue(value);
    paintWith(pusBrush);
  }

  /** Asks for a value the menu does not list, eg 25, and paints it. */
  private void askPus() {
    Dialogs.askName(
            page,
            "Paint PUs per turn",
            PUS_BRUSH,
            String.valueOf(paintedPus.getValue()),
            "Paint",
            typed ->
                typed.matches("\\d{1,3}")
                    ? Optional.empty()
                    : Optional.of("A whole number from 0 to " + MAX_PUS + "."))
        .ifPresent(typed -> paintPus(Integer.parseInt(typed)));
  }

  /** The value a PU brush paints, to change it without the Paint menu. */
  private JComponent pusBox() {
    final JPanel box = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    box.setOpaque(false);
    box.add(paintedPus);
    box.add(new JLabel("PUs"));
    return box;
  }

  /**
   * Finds the textures in the map in the background; if the map is still the same, asks which to
   * take: their pictures go into textures/ at once, the territories get them as one step.
   */
  private void findTextures(final Path folder) {
    final MapFiles files = project.getFiles();
    final Game game = project.game();
    final Set<String> water =
        files.polygons().keySet().stream()
            .filter(t -> MapXml.isWater(game, t))
            .collect(Collectors.toUnmodifiableSet());
    // a second or so on a big map: the bar in the map's pill, as other work on the picture
    map.showProgress("Looking for textures in the map…");
    new SwingWorker<List<TextureFinder.Found>, Void>() {
      @Override
      protected List<TextureFinder.Found> doInBackground() {
        return files
            .shownPicture()
            .map(picture -> TextureFinder.find(picture, files.polygons(), water))
            .orElse(List.of());
      }

      @Override
      protected void done() {
        map.endProgress();
        final List<TextureFinder.Found> found;
        try {
          found = get();
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        } catch (final ExecutionException e) {
          Dialogs.warn(page, "Find textures", String.valueOf(e.getCause().getMessage()));
          return;
        }
        if (project.getFiles() != files || project.game() != game) {
          Dialogs.toast(page, "! The map changed while textures were looked for. Find them again.");
          return;
        }
        FindTexturesDialog.ask(page, found, Textures.names(files))
            .filter(taken -> !taken.isEmpty())
            .ifPresent(
                taken -> {
                  try {
                    TextureFinder.write(folder, taken);
                  } catch (final IOException e) {
                    Dialogs.warn(
                        page, "Find textures", "Could not write them.\n" + e.getMessage());
                    return;
                  }
                  project.editFiles(f -> TextureFinder.withFound(f, taken));
                });
      }
    }.execute();
  }

  // the relief Map look makes has the textures; the game knows none
  private Brush textureBrush(final String texture) {
    return new Brush(
        texture,
        "Painting " + texture + ". In the game after Map look's Create relief.",
        Optional.empty(),
        (g, t) -> g,
        Optional.empty(),
        (f, t) -> f.withTexture(t, Optional.of(texture)),
        Optional.of(texture));
  }

  /** Copies a picture into the map's textures folder at once, outside undo, and paints it. */
  private void importTexture(final Path folder) {
    askTexture(page, folder).ifPresent(texture -> paintWith(textureBrush(texture)));
  }

  /**
   * A picture chosen and copied into the map's textures folder at once, outside undo; its
   * texture's name, none when nothing was taken. Draw's Terrain menu imports with it too.
   */
  static Optional<String> askTexture(final JComponent page, final Path folder) {
    final Optional<Path> chosen =
        MapMakerWindow.chooseFileToOpen(page, "Texture picture", folder, "png", "gif", "jpg");
    if (chosen.isEmpty()) {
      return Optional.empty();
    }
    final String file = chosen.get().getFileName().toString();
    final int dot = file.lastIndexOf('.');
    final String texture = (dot > 0 ? file.substring(0, dot) : file) + ".png";
    final Path target = folder.resolve(Textures.FOLDER).resolve(texture);
    if (Files.exists(target)
        && !Dialogs.confirm(
            page,
            "Import texture",
            "The map has a texture "
                + texture
                + " already. Replace it? Its first version stays as .bak.",
            "Replace")) {
      return Optional.empty();
    }
    try {
      MapFolder.importPicture(chosen.get(), target);
    } catch (final IOException e) {
      Dialogs.warn(page, "Import texture", "Could not take " + file + ".\n" + e.getMessage());
      return Optional.empty();
    }
    return Optional.of(texture);
  }

  // owners paint land only: a sweep across the map leaves the sea zones as they are
  private Brush ownerBrush(final String nation) {
    return new Brush(
        nation,
        "Painting owner "
            + nation
            + ": click or drag across land to give it to "
            + nation
            + ". Sea zones stay as they are.",
        Optional.of(new MapLegend.Swatch(project.nationColor(nation))),
        (g, t) -> MapXml.isWater(g, t) ? g : MapXml.withOwner(g, t, nation));
  }

  private JMenuItem item(final Brush chosen) {
    final JMenuItem item = new JMenuItem(chosen.title());
    chosen.icon().ifPresent(item::setIcon);
    item.addActionListener(e -> paintWith(chosen));
    return item;
  }

  private static Brush effectBrush(final String effect) {
    return new Brush(
        effect,
        "Painting " + effect + ": click or drag across territories to add the effect.",
        Optional.empty(),
        (g, t) -> TerritoryXml.withEffect(g, t, effect),
        Optional.of(effect),
        (f, t) -> f,
        Optional.empty());
  }

  private void paintWith(final Brush chosen) {
    paintWith(chosen, Optional.empty());
  }

  /** Paints the nation's land, keeping the goal shown, eg the step "Give every nation its land". */
  void paintOwner(final String nation) {
    paintKeepingGoal(ownerBrush(nation));
  }

  /** Paints capitals, keeping the goal shown, eg the step "Mark each nation's capital". */
  void paintCapitals() {
    paintKeepingGoal(CAPITAL);
  }

  /** What the brush chosen paints, in a word, eg "Owner" or "PUs"; empty without a brush. */
  Optional<String> paintingKind() {
    return mode == Mode.PAINT ? brush.map(this::kindOf) : Optional.empty();
  }

  /** The territory whose panel shows, if one is chosen. */
  Optional<String> chosenTerritory() {
    return Optional.ofNullable(selected);
  }

  /** The list of territories in the panel, eg for the tutorial's ring. */
  JComponent territoryList() {
    return list;
  }

  /** Whether a brush of Paint ▾ is chosen, eg for the tutorial's lesson on it. */
  boolean isPainting() {
    return mode == Mode.PAINT && brush.isPresent();
  }

  /** Back to Select, eg for a step followed while the brush of another one was still chosen. */
  void select() {
    commit();
    endMode();
  }

  /**
   * Chooses a territory to place units in, so its panel shows "Add units" at once: the first land
   * without units, one with an owner before the others.
   */
  void chooseForUnits() {
    final Game game = project.game();
    MapXml.territories(game).stream()
        .filter(t -> !MapXml.isWater(game, t) && MapXml.units(game, t).isEmpty())
        .min(Comparator.comparing(t -> MapXml.owner(game, t).isEmpty()))
        .ifPresent(this::show);
  }

  private void paintKeepingGoal(final Brush chosen) {
    final Optional<Step.Id> step = map.goalStep();
    paintWith(chosen);
    step.ifPresent(
        shown -> {
          map.showStep(shown);
          // again: the pill's fields depend on the goal
          applyMode();
        });
  }

  /** Starts drawing borders with the tool chosen last, as its button does, eg for a test. */
  void drawBorders() {
    startMode(Mode.DRAW);
  }

  /** The border tools, eg for a test to release a line on the map. */
  BorderTools borders() {
    return borders;
  }

  /** The first texture's brush, so every textured territory shows its texture: from Map look. */
  void paintTextures() {
    paintWith(textureBrush(Textures.names(project.getFiles()).getFirst()));
  }

  /** Paints the effect, its territories marked on the map, eg from the Terrain effects tool. */
  void paintEffect(final String effect) {
    paintWith(effectBrush(effect), Optional.of(effect));
  }

  private void paintWith(final Brush chosen, final Optional<String> markedEffect) {
    commit();
    resetMode();
    mode = Mode.PAINT;
    brush = Optional.of(chosen);
    paintedEffect = markedEffect;
    applyMode();
  }

  /** The misc pictures in the decoration box, keeping the one chosen. */
  private void fillDecorationPictures() {
    // the pictures in the map's misc folder, placed anywhere on the map as the game draws them,
    // and those decorations.txt names but misc lacks, so their decorations can still be moved
    final Set<String> named = new TreeSet<>(project.getFiles().miscPictures());
    named.addAll(project.getFiles().places().decorations().keySet());
    final List<String> pictures = List.copyOf(named);
    final List<String> shown =
        IntStream.range(0, decorationPicture.getItemCount())
            .mapToObj(decorationPicture::getItemAt)
            .toList();
    if (pictures.equals(shown)) {
      return;
    }
    final Object chosen = decorationPicture.getSelectedItem();
    refilling = true;
    decorationPicture.removeAllItems();
    pictures.forEach(decorationPicture::addItem);
    if (chosen != null) {
      decorationPicture.setSelectedItem(chosen);
    }
    refilling = false;
    if (mode == Mode.DECORATE) {
      if (pictures.isEmpty()) {
        resetMode();
      }
      // the chosen picture may be gone from misc: the map places the one chosen now
      refreshMap();
    }
  }

  // ---- draw borders

  /** Ends drawing and finds the territories in the picture with the lines drawn into it. */
  void findDrawnTerritories() {
    endMode();
    project.getFiles().picture().ifPresent(findTerritories);
  }

  /** Make territories with the number of lines drawn since territories were last made. */
  private void showLinesDrawn() {
    final int lines = project.drawnStrokes().size();
    makeTerritories.setText(
        lines == 0
            ? "Make territories"
            : "Make territories (" + SearchList.count(lines, lines, "line", "lines") + ")");
  }

  /**
   * The pill's All: every line between two lands, or two sea zones, drawn anew in the color and
   * width chosen ({@link BorderTools#redrawAll}), one step. The outlines stay, as the lines stay
   * where they are. Refused while lines drawn wait for Make territories, which part no
   * territories yet. The relief stays: it is made of the outlines, and only in a lake inside a land of the
   * picture, where a sea zone border keeps its old look until Create relief.
   */
  private void redrawBorders(final MapPicture.Surface side) {
    final Optional<MapPicture.LineStyle> style = borderStyle().filter(s -> s.width() > 0);
    if (style.isEmpty()) {
      Dialogs.toast(page, "! The map's picture is not ready yet: try again.");
      return;
    }
    commit();
    if (!project.drawnStrokes().isEmpty()) {
      Dialogs.toast(page, "! Not redrawn: make or undo the lines drawn first.");
      return;
    }
    final BorderPush.Ground ground = project.redrawGround(side);
    borders.redrawAll(
        () -> ground,
        parts -> {
          project.redrawBorders(parts);
          Dialogs.toast(
              page,
              (side == MapPicture.Surface.LAND ? "✓ Land" : "✓ Sea zone") + " borders redrawn",
              "Undo",
              project::undo);
        });
  }

  // ---- move borders

  /**
   * The borders a drag moves, found at its start: none where no border lies within the reach.
   *
   * @param on the files it started on
   * @param from where it started
   */
  private record Dragged(MapFiles on, Point from, Optional<BorderPush.Live> live) {}

  /** The map set to Move borders, as in Draw; what a drag does, for the pill. */
  private String armMove() {
    dragged = Optional.empty();
    map.push(this::bordersMoved, (int) moveReach(), this::paintMoving);
    return "Drag a border or a corner to move it. The territories follow.";
  }

  // the reach of Move borders: half its Size
  private double moveReach() {
    return (Integer) moveSize.getValue() / 2.0;
  }

  /** The borders as the drag so far moves them: those of the side of the border nearest. */
  private void paintMoving(final Graphics2D g, final List<Point> path) {
    final MapFiles files = project.getFiles();
    final Optional<MapPicture.LineStyle> style = borderStyle();
    if (style.isEmpty()) {
      return;
    }
    final Point from = path.getFirst();
    if (dragged
        .filter(d -> d.on() == files && d.from().equals(from))
        .filter(d -> d.live().isEmpty() || d.live().get().goesOnWith(path))
        .isEmpty()) {
      dragged =
          Optional.of(
              new Dragged(
                  files,
                  from,
                  project
                      .pushedSide(from, moveReach(), style.get())
                      .map(
                          side ->
                              new BorderPush.Live(
                                  project.pushGround(side, style.get()),
                                  new Rectangle(files.size()),
                                  moveReach()))));
    }
    // about as wide as the lines, two pixels of the screen at least, so it reads zoomed out
    dragged
        .flatMap(Dragged::live)
        .ifPresent(live -> live.paint(g, path, Math.max(style.get().width(), 2 / map.zoom())));
  }

  /**
   * A drag of Move borders released: the borders within the reach pushed along it and the
   * territories with them ({@link MapProject#moveBorders(List, double, MapPicture.LineStyle)}),
   * one step; why nothing moved is said, and which territories it connected or no longer
   * connects, with Undo.
   */
  void bordersMoved(final List<Point> path) {
    dragged = Optional.empty();
    final Optional<MapPicture.LineStyle> style = borderStyle().filter(s -> s.width() > 0);
    if (mode != Mode.DRAW || style.isEmpty()) {
      return;
    }
    // a drag on the map takes no focus: what is typed is taken first
    commit();
    final MapFiles files = project.getFiles();
    final Rectangle box =
        BorderPush.boxOf(path, moveReach(), style.get(), new Rectangle(files.size()));
    final Dimension sheet = files.size();
    // the push's rasters and the outlines' beside them, and the picture's copy when it is not
    // drawn into in place
    final long needed =
        (BorderPush.BYTES_PER_PIXEL + 32L) * box.width * box.height
            + (files.drawsInPlace() ? 0 : 4L * sheet.width * sheet.height);
    if (MapFiles.refusedAfterCollecting(
            free -> free < needed ? Optional.of("") : Optional.empty(), MapFiles::freeMemory)
        .isPresent()) {
      Dialogs.toast(
          page,
          "! Not moved: not enough memory for a push this big. Choose a smaller Size or drag less"
              + " far.");
      return;
    }
    final Game before = project.game();
    map.whileWaiting(
        () ->
            project
                .moveBorders(path, moveReach(), style.get())
                .ifPresentOrElse(
                    why -> Dialogs.toast(page, why),
                    () ->
                        connectionNews(before, project.game())
                            .ifPresent(
                                news ->
                                    Dialogs.toast(
                                        page,
                                        "✓ Border moved · " + news,
                                        "Undo",
                                        project::undo))));
  }

  /**
   * The connections the game after has and the one before had not, and the other way, in words;
   * none of a territory that is gone, eg taken whole.
   */
  private static Optional<String> connectionNews(final Game before, final Game after) {
    final Set<Set<String>> was = connected(before);
    final Set<Set<String>> now = connected(after);
    final List<String> news = new ArrayList<>();
    for (final Set<String> two : now) {
      if (!was.contains(two)) {
        news.add(String.join(" and ", two) + " now connected");
      }
    }
    for (final Set<String> two : was) {
      if (!now.contains(two) && MapXml.territories(after).containsAll(two)) {
        news.add(String.join(" and ", two) + " no longer connected");
      }
    }
    return news.isEmpty() ? Optional.empty() : Optional.of(String.join(" · ", news));
  }

  // each connection as its two territories by name, whichever comes first in the XML
  private static Set<Set<String>> connected(final Game game) {
    final Set<Set<String>> connected = new LinkedHashSet<>();
    MapXml.connections(game)
        .forEach(c -> connected.add(new TreeSet<>(List.of(c.getT1(), c.getT2()))));
    return connected;
  }

  // ---- reshape

  /** Reshape for the chosen territory: its tools above the map, nothing chosen yet. */
  void startReshape() {
    if (selected == null
        || project.getFiles().polygons().getOrDefault(selected, List.of()).isEmpty()) {
      showModeButtons();
      return;
    }
    if (mode != Mode.RESHAPE) {
      startMode(Mode.RESHAPE);
      showInspector();
    }
  }

  /** What a click or drag on the map does with Reshape's tool. */
  private void armReshape() {
    if (reshapeTool == Tool.BUCKET) {
      // as Draw's bucket: a stamp of no outline is a plain click that gives the map's point, the
      // map showing nothing under the mouse
      map.stampShape(List::of, at -> reshapeBucket(at.getFirst()));
    } else {
      map.drawPolygon(this::reshapeOutline);
    }
  }

  /** A bucket click: the neighbour's area there, between its lines, taken whole. */
  void reshapeBucket(final Point at) {
    project
        .getFiles()
        .territoryAt(at.x, at.y)
        .flatMap(
            other ->
                project.getFiles().polygons().getOrDefault(other, List.of()).stream()
                    .filter(outline -> outline.contains(at))
                    .min(Comparator.comparingDouble((Polygon o) -> OutlineCut.size(new Area(o)))))
        .ifPresent(outline -> reshapePaint(new Area(outline)));
  }

  /** A polygon closed on the map: the area inside it painted. */
  void reshapeOutline(final List<Point> outline) {
    final Polygon area = new Polygon();
    outline.forEach(p -> area.addPoint(p.x, p.y));
    reshapePaint(new Area(area));
  }

  private void reshapePaint(final Area painted) {
    if (mode != Mode.RESHAPE || selected == null) {
      return;
    }
    reshapePainted.add(painted);
    followReshape();
    map.repaint();
    showInspector();
  }

  /** What the painting takes as the map is now, and the preview's color. */
  private void followReshape() {
    reshapeTakes = project.reshapeTakes(selected, reshapePainted);
    reshapeColor =
        MapXml.owner(project.game(), selected)
            .map(project::nationColor)
            .orElse(MapXml.isWater(project.game(), selected) ? MapCanvas.SEA : Color.GRAY);
  }

  /**
   * What Apply will do, for the panel: "+ 2 areas from B (about 15 %)" per neighbour, "+ all of B"
   * for one taken whole, then what stays.
   */
  private List<String> reshapeSummary(final String territory) {
    if (reshapeTakes.isEmpty()) {
      return List.of(
          "Click a neighbour of "
              + SearchList.escape(territory)
              + " on the map to give it that land, or outline a part of it with the Polygon. To"
              + " shift a border, use Borders › Move.");
    }
    final Set<String> whole = project.takenWhole(territory, reshapeTakes);
    final List<String> lines = new ArrayList<>();
    reshapeTakes.forEach(
        (other, taken) -> {
          if (whole.contains(other)) {
            lines.add("+ all of " + SearchList.escape(other) + ", which goes");
            return;
          }
          final int parts = OutlineCut.parts(taken).size();
          final double of =
              OutlineCut.size(
                  OutlineCut.areaOf(project.getFiles().polygons().getOrDefault(other, List.of())));
          lines.add(
              "+ "
                  + SearchList.count(Math.max(1, parts), Math.max(1, parts), "area", "areas")
                  + " from "
                  + SearchList.escape(other)
                  + " (about "
                  + Math.max(1, Math.round(100 * OutlineCut.size(taken) / Math.max(1, of)))
                  + " %)");
        });
    lines.add(
        "Owner, units and places stay; the shared border is redrawn in the picture. One undo"
            + " step.");
    return List.copyOf(lines);
  }

  /**
   * Apply: the land chosen given to the territory, as one step, after asking about each neighbour
   * taken whole that has something to lose; refused in plain words, what was chosen kept.
   */
  void applyReshape() {
    if (mode != Mode.RESHAPE || selected == null) {
      return;
    }
    final String territory = selected;
    if (project.getFiles().picture().isEmpty() && project.getFiles().tile(0, 0).isPresent()) {
      Dialogs.toast(page, "! " + noLineReason());
      return;
    }
    final Game game = project.game();
    for (final String other : project.takenWhole(territory, reshapeTakes)) {
      final List<String> named = RulesXml.whereNamed(MapXml.withoutTerritory(game, other), other);
      if (!named.isEmpty()) {
        Dialogs.refuseNamed(page, other + " can't be taken whole yet", stillNamedText(named), named);
        return;
      }
      final List<String> lost = mergeLosses(game, territory, other);
      if (!lost.isEmpty() && !askTakeWhole.test(other, lost)) {
        return;
      }
    }
    final List<List<String>> why = new ArrayList<>();
    map.whileWaiting(
        () ->
            why.add(
                project.reshapeTerritory(
                    territory, reshapePainted, borderStyle(), MapFiles.freeMemory())));
    if (!why.getFirst().isEmpty()) {
      Dialogs.toast(page, "! Not reshaped: " + why.getFirst().getFirst());
      return;
    }
    endMode();
    Dialogs.toast(
        page,
        "✓ Reshaped "
            + territory
            + connectionNews(game, project.game()).map(news -> " · " + news).orElse(""),
        "Undo",
        project::undo);
  }

  /** The painted part of each neighbour in the territory's color, until Apply or Cancel. */
  private final class ReshapeOnMap implements MapCanvas.Overlay {
    @Override
    public void paint(
        final Graphics2D g, final Rectangle region, final Optional<Integer> dragged, final Point by) {
      if (reshapeTakes.isEmpty()) {
        return;
      }
      final Color color = reshapeColor;
      for (final Area taken : reshapeTakes.values()) {
        g.setColor(new Color(color.getRed(), color.getGreen(), color.getBlue(), 150));
        g.fill(taken);
        g.setColor(color.darker());
        g.setStroke(new BasicStroke(2f));
        g.draw(taken);
      }
    }

    @Override
    public Optional<Integer> itemAt(final Point onMap) {
      return Optional.empty();
    }

    @Override
    public void clicked(final Point onMap) {}

    @Override
    public void moved(final int item, final Point by) {}

    @Override
    public Optional<Integer> chosen() {
      return Optional.empty();
    }

    @Override
    public void remove(final int item) {}
  }

  // ---- split

  /** A line released on the map: a cut shows hatched with the split card, else the banner says why. */
  void lineDrawn(final List<Point> line) {
    if (mode != Mode.SPLIT || selected == null) {
      return;
    }
    final String territory = selected;
    final Optional<OutlineCut.Cut> cut = cut(line);
    if (cut.isEmpty()) {
      pendingCut = Optional.empty();
      map.clearCut();
      showInspector();
      map.showPill(
          "Splits",
          Theme.getAccentColor(),
          "That line doesn't cut " + territory + " in two. Drag again, from outside to outside.",
          new JLabel(),
          "Cancel",
          this::endMode);
      return;
    }
    final boolean first = pendingCut.isEmpty();
    pendingCut = cut;
    pendingLine = List.copyOf(line);
    applyMode();
    if (first) {
      // a line drawn again keeps the name typed
      splitName = Optional.empty();
      fillSplitCard(territory);
    }
    showInspector();
  }

  private Optional<OutlineCut.Cut> cut(final List<Point> line) {
    return Optional.ofNullable(selected)
        .map(t -> project.getFiles().polygons().getOrDefault(t, List.of()))
        .filter(outlines -> !outlines.isEmpty())
        .flatMap(outlines -> OutlineCut.cut(outlines, line));
  }

  private void fillSplitCard(final String territory) {
    // filled again once the picture is ready: the name typed stays
    final JTextField name =
        new JTextField(
            splitName
                .map(JTextField::getText)
                .orElseGet(() -> project.freeName(territory, Set.of())));
    splitName = Optional.of(name);
    splitForm.clear();
    splitForm.title("Split " + territory);
    splitForm.note(
        "The hatched part becomes a new territory. "
            + SearchList.escape(territory)
            + " keeps the rest, its owner and its units.");
    splitForm.field("Name of the new territory", name);
    final FieldError error = splitForm.error(name);
    splitStyle()
        .ifPresentOrElse(
            style -> splitForm.field("Border line in the picture", lineFields(style)),
            () -> splitForm.note(noLineReason()));
    final JButton cancel = new JButton("Cancel");
    Theme.setSecondaryButtonStyle(cancel);
    cancel.addActionListener(e -> endMode());
    final JButton split = new JButton("Split");
    Theme.setPrimaryButtonStyle(split);
    final Runnable check =
        () -> {
          final Optional<String> problem = project.nameProblem(name.getText());
          error.setProblem(problem);
          // while the picture is got ready the border line would be missed
          split.setEnabled(
              problem.isEmpty() && !name.getText().isBlank() && !preparingPicture);
        };
    OnTyping.attach(name, check);
    check.run();
    split.addActionListener(
        e ->
            split(
                territory,
                name.getText(),
                splitStyle()
                    .filter(style -> style.width() > 0)
                    .map(
                        style ->
                            new MapProject.BorderLine(
                                pendingLine, style.width(), style.color()))));
    name.addActionListener(
        e -> {
          if (split.isEnabled()) {
            split.doClick();
          }
        });
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.GAP_S, 0));
    buttons.add(cancel);
    buttons.add(split);
    splitForm.row(buttons).end();
  }

  /**
   * The picture's lines, as wide as most of them and in their color, which the border tools and
   * Reshape draw in; empty for a map without a picture to draw into, which is then got ready.
   */
  private Optional<MapPicture.LineStyle> borderStyle() {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      preparePicture();
      return Optional.empty();
    }
    // while drawing each line makes a new picture: its lines must not change the style found
    if (styleOf.isEmpty() || (picture.get() != styleOf.get() && mode != Mode.DRAW)) {
      foundStyle = picture.map(MapPicture::lineStyle);
      styleOf = picture;
    }
    return foundStyle;
  }

  /** A split's border line: the picture's style, the width and color as chosen this session. */
  private Optional<MapPicture.LineStyle> splitStyle() {
    return borderStyle()
        .map(
            style ->
                new MapPicture.LineStyle(
                    chosenWidth.orElse(style.width()), chosenColor.orElse(style.color())));
  }

  /** Puts the picture together from its tiles in the background, once, to draw into. */
  private void preparePicture() {
    if (preparingPicture
        || pictureTooBig
        || pictureUnread
        || project.getFiles().tile(0, 0).isEmpty()) {
      return;
    }
    preparingPicture = true;
    final MapFiles files = project.getFiles();
    new SwingWorker<Optional<BufferedImage>, Void>() {
      @Override
      protected Optional<BufferedImage> doInBackground() {
        return files.tilesPictureToDrawInto();
      }

      @Override
      protected void done() {
        preparingPicture = false;
        try {
          get().ifPresentOrElse(project::holdPicture, () -> pictureTooBig = true);
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          pictureUnread = true;
        } catch (final ExecutionException e) {
          pictureUnread = true;
        }
        // the banner and the split card get the line's fields now
        if (mode == Mode.DRAW && page.isShowing()) {
          applyMode();
        }
        if (pendingCut.isPresent() && selected != null) {
          fillSplitCard(selected);
        }
      }
    }.execute();
  }

  /** Why there are no line fields: the picture is being got ready, too big, or there is none. */
  private String noLineReason() {
    return preparingPicture
        ? "Getting the map's picture ready to draw into…"
        : pictureTooBig
            ? project.getFiles().whyNotDrawnInto()
            : pictureUnread
                ? "The map's picture tiles could not be read."
                : "The map has no picture to draw into: choose one in the picture menu at the right.";
  }

  /** The color and width of the line, kept for the session as changed. */
  private JPanel lineFields(final MapPicture.LineStyle style) {
    final JComboBox<String> color = new JComboBox<>(LINE_COLOR_NAMES.toArray(String[]::new));
    color.setSelectedIndex(chosenColor.map(LINE_COLORS::lastIndexOf).filter(i -> i > 0).orElse(0));
    color.setToolTipText("At first in the color of most of the picture's lines");
    color.getAccessibleContext().setAccessibleName("Line color");
    color.addActionListener(
        e ->
            chosenColor =
                color.getSelectedIndex() == 0
                    ? Optional.empty()
                    : Optional.of(LINE_COLORS.get(color.getSelectedIndex())));
    final JSpinner width = new JSpinner(new SpinnerNumberModel(style.width(), 0, 20, 1));
    takeAsTyped(width);
    width.setToolTipText(
        "Pixels wide; at first as wide as most of the picture's lines. 0 draws nothing: a"
            + " split's border then shows on the map only while chosen.");
    width.getAccessibleContext().setAccessibleName("Line width in pixels");
    width.addChangeListener(e -> chosenWidth = Optional.of((Integer) width.getValue()));
    final JPanel fields = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    fields.setOpaque(false);
    fields.add(color);
    fields.add(Box.createHorizontalStrut(Theme.GAP_S));
    fields.add(width);
    fields.add(Box.createHorizontalStrut(Theme.GAP_XS));
    fields.add(new JLabel("px"));
    return fields;
  }

  /** The split as one step, its border drawn into the picture if given; the new territory chosen. */
  private void split(
      final String territory, final String newName, final Optional<MapProject.BorderLine> border) {
    final Optional<OutlineCut.Cut> cut = pendingCut;
    endMode();
    if (cut.isPresent() && project.splitTerritory(territory, cut.get(), newName, border)) {
      show(newName);
    }
  }

  // ---- inspector

  /** The card of the moment: the split, the chosen territory or the list. */
  private void showInspector() {
    // Reshape needs a territory chosen
    showReshapeTools();
    final boolean known =
        selected != null && MapXml.territories(project.game()).contains(selected);
    if (known) {
      fillInspector(selected);
    }
    cards.show(page, pendingCut.isPresent() && known ? SPLIT : known ? card : LIST);
  }

  private void fillInspector(final String territory) {
    inspector.clear();
    final Game game = project.game();
    inspector.title(territory).subtitle(detail(territory));
    if (mode == Mode.RESHAPE) {
      reshapeSummary(territory).forEach(inspector::note);
    }
    addName(territory);

    final JRadioButton land = new JRadioButton("Land", !MapXml.isWater(game, territory));
    final JRadioButton sea = new JRadioButton("Sea zone", MapXml.isWater(game, territory));
    final ButtonGroup kind = new ButtonGroup();
    kind.add(land);
    kind.add(sea);
    land.addActionListener(e -> project.edit(g -> MapXml.withLand(g, territory)));
    sea.addActionListener(e -> project.edit(g -> MapXml.withWater(g, territory)));
    final JPanel kinds = leftAligned();
    kinds.add(land);
    kinds.add(sea);
    inspector.field("Kind", kinds);

    final Optional<String> owner = MapXml.owner(game, territory);
    final JComboBox<String> owners = newOwnerBox(owner.orElse(null));
    owners.addActionListener(
        e -> project.edit(g -> MapXml.withOwner(g, territory, chosenOwner(owners))));
    inspector.field("Owner", owners);
    // land TripleA's random start hands out: passable, neutral and without units
    if (owner.isEmpty()
        && !MapXml.isWater(game, territory)
        && !MapXml.isImpassable(game, territory)
        && MapXml.units(game, territory).isEmpty()
        && !GameRulesXml.pickingLand(game).isEmpty()) {
      inspector.note("Neutral: may go to a nation when the game starts.");
    }
    final JSpinner value =
        Form.newNumber(
            MapXml.production(game, territory),
            999,
            v -> edit(g -> MapXml.withProduction(g, territory, v)));
    value.setToolTipText("What the territory gives its owner each turn to buy units with");
    inspector.number("PUs per turn", value);
    final JCheckBox capital =
        new JCheckBox(
            owner.map(o -> "Capital of " + o).orElse("Capital of its owner"),
            MapXml.isCapital(game, territory));
    capital.setEnabled(owner.isPresent() || capital.isSelected());
    capital.addActionListener(
        e ->
            project.edit(
                g ->
                    MapXml.withCapital(
                        g, territory, capital.isSelected() ? owner.orElse(null) : null)));
    inspector.row(
        Help.with(
            capital,
            "Where the nation collects its income; losing it costs the nation its PUs. A nation"
                + " normally has one: the Capital brush moves it. Tick this on another territory"
                + " for a second capital, which TripleA allows."));
    final JCheckBox victoryCity =
        new JCheckBox("Victory city", MapXml.isVictoryCity(game, territory));
    victoryCity.addActionListener(
        e ->
            project.edit(
                g ->
                    victoryCity.isSelected()
                        ? MapXml.withVictoryCity(g, territory)
                        : MapXml.withoutVictoryCity(g, territory)));
    inspector.row(victoryCity);

    final List<UnitPlacement> units = MapXml.units(game, territory);
    inspector.section("Units at the start (" + units.size() + ")");
    units.forEach(u -> inspector.row(unitRow(territory, u)));
    final JButton addUnits =
        Theme.newAddButton(
            "Add units", "Add starting units", () -> addUnits(territory, owner.orElse(null)));
    addUnits.setEnabled(!MapXml.unitTypes(game).isEmpty());
    final JPanel addRow = leftAligned();
    addRow.add(addUnits);
    if (!units.isEmpty()) {
      final JButton removeAll = new JButton("Remove all");
      Theme.setTertiaryButtonStyle(removeAll);
      removeAll.setToolTipText("Take all units away from " + territory + "; Undo brings them back");
      removeAll.addActionListener(e -> removeUnits(territory));
      addRow.add(Box.createHorizontalStrut(Theme.GAP_S));
      addRow.add(removeAll);
    }
    inspector.row(addRow);

    final boolean water = MapXml.isWater(game, territory);
    inspector.fold("territory.rules", "Rules", 0, f -> fillRules(f, game, territory, water));
    final List<String> effects = TerritoryEffectsXml.effects(game);
    if (!effects.isEmpty()) {
      final List<String> has = MapXml.territoryEffects(game, territory);
      inspector.more(
          "territory.effects",
          Theme.foldLabel("Terrain effects", effects.size(), has.size()),
          f -> f.row(effectBoxes(territory, effects, has)));
    }
    inspector.fold(
        "territory.map", "On the map: name, places, outline", 0, f -> fillOnTheMap(f, territory));
    inspector.more("territory.more", 5, f -> fillMore(f, game, territory));

    final Set<String> neighbours = MapXml.neighbors(game, territory);
    inspector.section("Neighbours (" + neighbours.size() + ")");
    final JPanel links = new JPanel(new WrapLayout(FlowLayout.LEFT, 0, 0));
    for (final String neighbour : neighbours) {
      final JButton link = new JButton(neighbour);
      Theme.setTertiaryButtonStyle(link);
      link.addActionListener(e -> show(neighbour));
      links.add(link);
    }
    final JButton connections = new JButton("→");
    Theme.setTertiaryButtonStyle(connections);
    connections.setToolTipText("Edit in Connections");
    connections.getAccessibleContext().setAccessibleName("Edit in Connections");
    connections.addActionListener(e -> openTool.accept("Connections", territory));
    links.add(connections);
    inspector.row(links);
    inspector.remove("Remove territory", () -> removeTerritory(territory));
    inspector.end();
    // the neighbours wrap by their row's width, which the first layout only gives them
    SwingUtilities.invokeLater(inspector::revalidate);
  }

  /**
   * The name, renamed on Enter, focus loss or commit(); a refused one stays typed with the reason
   * below it, the territory keeping its name.
   */
  private void addName(final String territory) {
    final JTextField name = new JTextField(territory);
    inspector.field("Name", name);
    final FieldError error = inspector.error(name);
    final String refused = NAME_REFUSED + " Kept \"" + territory + "\".";
    refusedName.ifPresent(
        typed -> {
          name.setText(typed);
          error.setProblem(Optional.of(refused));
        });
    final Runnable rename =
        () -> {
          typing = Optional.empty();
          final String typed = name.getText().strip();
          // after a rename the old field may still lose the focus: its territory is gone then
          if (typed.equals(territory) || !MapXml.territories(project.game()).contains(territory)) {
            return;
          }
          if (!renamed(territory, typed)) {
            refusedName = Optional.of(name.getText());
            error.setProblem(Optional.of(refused));
          }
        };
    whenTyped(name, rename);
  }

  private void fillRules(
      final Form rules, final Game game, final String territory, final boolean water) {
    rules.row(flagBox(game, territory, TerritoryXml.IMPASSABLE, "Impassable: no unit may enter"));
    if (water) {
      rules.row(flagBox(game, territory, "blockadeZone", "Blockade zone: ships here cut enemy PUs"));
      rules.row(
          flagBox(game, territory, "kamikazeZone", "Kamikaze zone: kamikaze attacks strike here"));
      rules.row(flagBox(game, territory, "convoyRoute", "Convoy route: enemy ships here cut PUs"));
      return;
    }
    final JSpinner production =
        Form.newNumber(
            TerritoryXml.unitProduction(game, territory),
            999,
            value -> edit(g -> TerritoryXml.withUnitProduction(g, territory, value)));
    production.setToolTipText("As many as its PUs per turn, unless set otherwise here");
    rules.field("Units its factories place per turn", production);
    final JComboBox<String> original = new JComboBox<>();
    original.addItem(OWNER_AT_START);
    MapXml.nations(game).forEach(original::addItem);
    TerritoryXml.originalOwner(game, territory)
        .ifPresent(
            nation -> {
              if (!MapXml.nations(game).contains(nation)) {
                original.addItem(nation);
              }
              original.setSelectedItem(nation);
            });
    original.setToolTipText("Who gets it back when an ally frees it, if not its owner at the start");
    original.addActionListener(
        e ->
            project.edit(
                g ->
                    TerritoryXml.withOriginalOwner(
                        g,
                        territory,
                        original.getSelectedIndex() == 0
                            ? null
                            : (String) original.getSelectedItem())));
    rules.field("Original owner", original);
  }

  private JPanel effectBoxes(
      final String territory, final List<String> effects, final List<String> has) {
    final JPanel boxes = new JPanel(new GridLayout(0, 2));
    boxes.setOpaque(false);
    for (final String effect : effects) {
      final JCheckBox box = new JCheckBox(effect, has.contains(effect));
      box.addActionListener(
          e ->
              project.edit(
                  g ->
                      box.isSelected()
                          ? TerritoryXml.withEffect(g, territory, effect)
                          : TerritoryXml.withEffects(
                              g,
                              territory,
                              MapXml.territoryEffects(g, territory).stream()
                                  .filter(other -> !other.equals(effect))
                                  .toList())));
      boxes.add(box);
    }
    return boxes;
  }

  private void fillOnTheMap(final Form onTheMap, final String territory) {
    Theme.setSecondaryButtonStyle(movePlaces);
    movePlaces.setSelected(mode == Mode.MOVE_PLACES);
    final JButton findPlaces = new JButton("Find places again");
    Theme.setTertiaryButtonStyle(findPlaces);
    findPlaces.setToolTipText("Finds the places inside " + territory + "'s border again");
    findPlaces.addActionListener(e -> project.findPlacesAgain(territory));
    final JButton split = new JButton("Split with a line…");
    Theme.setSecondaryButtonStyle(split);
    final List<Polygon> outlines =
        project.getFiles().polygons().getOrDefault(territory, List.of());
    split.setEnabled(!outlines.isEmpty());
    split.setToolTipText(
        outlines.isEmpty() ? territory + " has no outline on the map to cut." : null);
    split.addActionListener(e -> startMode(Mode.SPLIT));
    onTheMap.row(nameCheck(territory));
    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    actions.setOpaque(false);
    actions.add(movePlaces);
    actions.add(split);
    onTheMap.row(actions);
    final JButton reshapeHere = new JButton("Reshape…");
    Theme.setSecondaryButtonStyle(reshapeHere);
    reshapeHere.setEnabled(!outlines.isEmpty());
    reshapeHere.setToolTipText(
        outlines.isEmpty()
            ? territory + " has no outline on the map to reshape."
            : "Paint " + territory + " over its neighbours to give it their land");
    reshapeHere.addActionListener(e -> startReshape());
    final JPanel reshaping = leftAligned();
    reshaping.add(reshapeHere);
    onTheMap.row(reshaping);
    final JButton mergeHere = new JButton("Merge into this…");
    Theme.setSecondaryButtonStyle(mergeHere);
    mergeHere.setToolTipText(
        "Then click each territory that belongs to "
            + territory
            + ", eg the islands of a group: it becomes part of it");
    mergeHere.addActionListener(e -> startMode(Mode.MERGE));
    final JButton mergeInto = new JButton("Merge into…");
    Theme.setSecondaryButtonStyle(mergeInto);
    mergeInto.setToolTipText(territory + " becomes part of another territory you choose");
    mergeInto.addActionListener(e -> mergeInto(territory));
    final JPanel merging = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    merging.setOpaque(false);
    merging.add(mergeHere);
    merging.add(mergeInto);
    onTheMap.row(merging);
    final JPanel again = leftAligned();
    again.add(findPlaces);
    onTheMap.row(again);
    onTheMap.note(
        "Where the game draws " + SearchList.escape(territory) + "'s units, name and markers.");
  }

  /** Whether the game draws the territory's name, map.properties dont_draw_territory_names. */
  private JCheckBox nameCheck(final String territory) {
    final JCheckBox named =
        new JCheckBox(
            "Show its name on the map",
            !project.getFiles().listed(MapFiles.HIDDEN_NAMES).contains(territory));
    named.setOpaque(false);
    named.setToolTipText(
        "Off: the game draws no name here, eg where the map's picture has it already.");
    named.addActionListener(
        e ->
            project.editFiles(
                f ->
                    named.isSelected()
                        ? f.withoutListed(MapFiles.HIDDEN_NAMES, territory)
                        : f.withListed(MapFiles.HIDDEN_NAMES, territory)));
    return named;
  }

  private void fillMore(final Form more, final Game game, final String territory) {
    more.row(flagBox(game, territory, "originalFactory", "Original factory: its own, for repairs"));
    more.field(
        "Resources per turn",
        withTip(
            newText(territory, "resources"),
            "Resources besides PUs it gives its owner each turn, eg 2:Ore; several with ';'"));
    more.field(
        "Taken by, goes to",
        withTip(
            newText(territory, "whenCapturedByGoesTo"),
            "Pairs captor:receiver, eg Germans:Italians: taken by the first, it goes to the"
                + " second; several with ';' (whenCapturedByGoesTo)"));
    more.field(
        "Takes over its units when capturing",
        withTip(
            newText(territory, "changeUnitOwners"),
            "Nations, eg Germans:Italians, that take over the units in it when they capture it"
                + " (changeUnitOwners)"));
    more.field(
        "Takes its units by entering",
        withTip(
            newText(territory, "captureUnitOnEnteringBy"),
            "Nations, eg Germans:Italians, that capture the units in it by moving in"
                + " (captureUnitOnEnteringBy)"));
  }

  private static JTextField withTip(final JTextField field, final String tip) {
    field.setToolTipText(tip);
    return field;
  }

  private static JPanel leftAligned() {
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    row.setOpaque(false);
    return row;
  }

  /** A check box for an option that is true or not there, eg blockadeZone. */
  private JCheckBox flagBox(
      final Game game, final String territory, final String option, final String label) {
    final JCheckBox box = new JCheckBox(label, MapXml.hasTerritoryFlag(game, territory, option));
    box.addActionListener(
        e ->
            project.edit(
                g ->
                    box.isSelected()
                        ? TerritoryXml.withFlag(g, territory, option)
                        : TerritoryXml.withoutFlag(g, territory, option)));
    return box;
  }

  /**
   * A text of the option's values separated by ';' that becomes a step on Enter, when it loses the
   * focus, or before a save or another territory is shown.
   */
  private JTextField newText(final String territory, final String option) {
    final JTextField field =
        new JTextField(String.join("; ", TerritoryXml.values(project.game(), territory, option)));
    whenTyped(
        field,
        () -> {
          typing = Optional.empty();
          final List<String> values =
              Arrays.stream(field.getText().split(";"))
                  .map(String::strip)
                  .filter(v -> !v.isEmpty())
                  .toList();
          // compared with the game as it is now, which withValues does: a text committed once
          // and then cleared must clear the option too; the territory may be gone meanwhile, eg
          // renamed, and its option must not come back
          edit(
              g ->
                  MapXml.territories(g).contains(territory)
                      ? TerritoryXml.withValues(g, territory, option, values)
                      : g);
        });
    return field;
  }

  /** The commit runs on Enter, on focus loss, and by commit() once something is typed. */
  private void whenTyped(final JTextField field, final Runnable commit) {
    OnTyping.attach(field, () -> typing = Optional.of(commit));
    field.addActionListener(e -> commit.run());
    field.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            commit.run();
          }
        });
  }

  // ---- remove

  private void removeTerritory(final String territory) {
    commit();
    final Game game = project.game();
    // eg a playerAttachment's capital: no point asking to remove what stays anyway
    final List<String> stillNamed =
        RulesXml.whereNamed(MapXml.withoutTerritory(game, territory), territory);
    if (!stillNamed.isEmpty()) {
      tellStillNamed(territory, stillNamed);
      return;
    }
    if (!Dialogs.confirmRemove(
        page,
        "Remove " + territory + "?",
        territory
            + " goes with its owner, starting units, connections, settings, outline and places.\n"
            + "Undo takes it back.",
        removeDetails(game, territory),
        "Remove territory")) {
      return;
    }
    // chosen before the change, so that the list shows after it
    selected = null;
    final List<String> named = project.removeTerritory(territory);
    if (named.isEmpty()) {
      map.select(null);
      card = LIST;
      showInspector();
    } else {
      selected = territory;
      tellStillNamed(territory, named);
    }
  }

  /**
   * Removes the territories ticked in a list, the smallest first, as one step, and tells which
   * stay because attachments still name them.
   */
  private void removeTerritories() {
    commit();
    final Game game = project.game();
    final MapFiles files = project.getFiles();
    final Map<String, String> byLine = new LinkedHashMap<>();
    smallestFirst(MapXml.territories(game), files)
        .forEach(t -> byLine.put(areaLine(t, files), t));
    final List<String> chosen =
        Dialogs.pickMany(
                page, "Remove territories", List.copyOf(byLine.keySet()), List.of(), "Next")
            .orElse(List.of())
            .stream()
            .map(byLine::get)
            .toList();
    if (chosen.isEmpty()) {
      return;
    }
    final String many = SearchList.count(chosen.size(), chosen.size(), "territory", "territories");
    if (!Dialogs.confirmRemove(
        page,
        "Remove " + many + "?",
        "They go with their owners, starting units, connections, settings, outlines and places."
            + " One that attachments still name stays.\nUndo takes them back.",
        removeDetails(game, chosen),
        "Remove " + many)) {
      return;
    }
    final Map<String, List<String>> named = project.removeTerritories(chosen);
    if (selected != null && !MapXml.territories(project.game()).contains(selected)) {
      selected = null;
      map.select(null);
      card = LIST;
      showInspector();
    }
    if (named.isEmpty()) {
      Dialogs.toast(page, "✓ Removed " + many + ".");
    } else {
      final List<String> where = new ArrayList<>();
      named.forEach((territory, places) -> places.forEach(p -> where.add(territory + ": " + p)));
      Dialogs.refuseNamed(
          page,
          (chosen.size() - named.size()) + " removed, " + named.size() + " can't be removed yet",
          stillNamedText("them", where),
          named.values().stream().flatMap(List::stream).toList());
    }
  }

  /** The territories by the area inside their outlines, the smallest first, then by name. */
  static List<String> smallestFirst(final Collection<String> territories, final MapFiles files) {
    return territories.stream()
        .sorted(Comparator.<String>comparingLong(files::area).thenComparing(t -> t))
        .toList();
  }

  /** "Tiny Island · 1,240 px²"; one without an outline says so. */
  static String areaLine(final String territory, final MapFiles files) {
    final long area = files.area(territory);
    return territory
        + " · "
        + (area == 0 ? "not on the map" : String.format(Locale.ENGLISH, "%,d px²", area));
  }

  /** What goes with many territories: how many have an owner or units, then each one's own. */
  static List<String> removeDetails(final Game game, final List<String> territories) {
    final List<String> details = new ArrayList<>();
    final long owned = territories.stream().filter(t -> MapXml.owner(game, t).isPresent()).count();
    if (owned > 0) {
      details.add(owned + " of them " + (owned == 1 ? "has" : "have") + " an owner.");
    }
    final long withUnits =
        territories.stream().filter(t -> !MapXml.units(game, t).isEmpty()).count();
    if (withUnits > 0) {
      details.add(
          withUnits + " of them " + (withUnits == 1 ? "has" : "have") + " starting units.");
    }
    territories.forEach(
        t -> removeDetails(game, t).forEach(d -> details.add(t + ": " + d)));
    return List.copyOf(details);
  }

  // ---- merge

  /** Asks which territory this one becomes part of, among those of its kind, and merges it. */
  private void mergeInto(final String territory) {
    commit();
    final Game game = project.game();
    final boolean water = MapXml.isWater(game, territory);
    final List<String> keepers =
        MapXml.territories(game).stream()
            .filter(t -> !t.equals(territory) && MapXml.isWater(game, t) == water)
            .sorted()
            .toList();
    Dialogs.pick(
            page,
            "Merge " + territory,
            territory
                + " becomes part of the territory chosen, which keeps its own owner, units and"
                + " settings.",
            keepers,
            t -> t,
            "Merge")
        .filter(keeper -> merge(keeper, territory))
        .ifPresent(this::show);
  }

  /**
   * Makes the other part of the keeper, as one step, asking first when the other has something
   * that goes with it; says why not for land with sea or while attachments still name the other.
   */
  private boolean merge(final String keeper, final String other) {
    final Game game = project.game();
    final Optional<String> refusal = project.mergeRefusal(keeper, other);
    if (refusal.isPresent()) {
      Dialogs.toast(page, "! Not merged: " + refusal.get());
      return false;
    }
    // no point asking to merge what stays anyway
    final List<String> stillNamed =
        RulesXml.whereNamed(MapXml.withoutTerritory(game, other), other);
    final List<String> lost = stillNamed.isEmpty() ? mergeLosses(game, keeper, other) : List.of();
    if (!lost.isEmpty()
        && !Dialogs.confirmRemove(
            page,
            "Merge " + other + " into " + keeper + "?",
            other
                + " becomes part of "
                + keeper
                + ", which keeps its own owner, units and settings. What "
                + other
                + " has goes.\nUndo takes it back.",
            lost,
            "Merge")) {
      return false;
    }
    final List<String> named =
        stillNamed.isEmpty() ? project.mergeTerritories(keeper, other) : stillNamed;
    if (!named.isEmpty()) {
      Dialogs.refuseNamed(page, other + " can't be merged yet", stillNamedText(named), named);
      return false;
    }
    Dialogs.toast(page, "✓ " + other + " is now part of " + keeper + ".");
    return true;
  }

  /**
   * Adds the island the picture shows at the point in the sea zone to the land, in the background
   * as the picture may first be put together from its tiles; on open sea or without a picture says
   * why land and sea are not merged. Nothing is taken once the merge ended or the map changed.
   */
  private void addIsland(final String land, final String sea, final Point at) {
    final Game game = project.game();
    final MapFiles files = project.getFiles();
    record Found(Optional<BufferedImage> picture, Optional<Polygon> island) {}
    map.showProgress("Looking for an island…");
    new SwingWorker<Found, Void>() {
      @Override
      protected Found doInBackground() {
        final Optional<BufferedImage> picture = files.basePicture();
        return new Found(picture, picture.flatMap(p -> files.islandAt(p, at, sea)));
      }

      @Override
      protected void done() {
        map.endProgress();
        Found found = new Found(Optional.empty(), Optional.empty());
        try {
          found = get();
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          // as none found: the refusal below says what a click on the sea does
        }
        if (mode != Mode.MERGE || !land.equals(selected)) {
          return;
        }
        if (project.game() != game || project.getFiles() != files) {
          Dialogs.toast(page, "! The map changed meanwhile: click the island again.");
          return;
        }
        // held, as the Borders tools hold it, so the next click need not put the tiles together again
        found.picture().filter(p -> files.picture().isEmpty()).ifPresent(project::holdPicture);
        found
            .island()
            .ifPresentOrElse(
                outline -> {
                  project.addIsland(land, sea, outline);
                  Dialogs.toast(page, "✓ Added an island to " + land, "Undo", project::undo);
                },
                () -> merge(land, sea));
      }
    }.execute();
  }

  /** What the other territory has that a merge drops, as the keeper keeps its own. */
  static List<String> mergeLosses(final Game game, final String keeper, final String other) {
    final List<String> lost = new ArrayList<>();
    MapXml.owner(game, other)
        .filter(owner -> !MapXml.owner(game, keeper).equals(Optional.of(owner)))
        .ifPresent(owner -> lost.add("Its owner, " + owner + "."));
    if (!MapXml.units(game, other).isEmpty()) {
      lost.add("Its starting units.");
    }
    final int production = MapXml.production(game, other);
    if (production > 0) {
      lost.add("Its " + pus(production) + " per turn.");
    }
    final long settings =
        // not its canals, told with the canal
        AttachmentsXml.kept(game, Constants.TERRITORY_ATTACHMENT_NAME, other).stream()
            .flatMap(a -> AttachmentsXml.options(a).stream())
            .map(option -> String.valueOf(option.getName()))
            .filter(name -> !Set.of("production", "capital", "victoryCity").contains(name))
            .count();
    if (settings > 0) {
      lost.add(settings == 1 ? "Another setting of its own." : settings + " other settings.");
    }
    lost.addAll(removeDetails(game, other));
    return List.copyOf(lost);
  }

  /** What else goes with the territory: its being a capital or victory city, its canals. */
  static List<String> removeDetails(final Game game, final String territory) {
    final List<String> details = new ArrayList<>();
    MapXml.capitalOf(game, territory)
        .ifPresent(nation -> details.add("It is the capital of " + nation + "."));
    if (MapXml.isVictoryCity(game, territory)) {
      details.add("It is a victory city.");
    }
    CanalXml.canals(game).stream()
        .filter(c -> c.seaZones().contains(territory) || c.lands().contains(territory))
        .forEach(c -> details.add("The canal " + c.name() + " goes with it."));
    return List.copyOf(details);
  }

  private void tellStillNamed(final String territory, final List<String> named) {
    Dialogs.refuseNamed(page, territory + " can't be removed yet", stillNamedText(named), named);
  }

  /** Why a territory stays: what still names it, at most six of them. */
  static String stillNamedText(final List<String> named) {
    return stillNamedText("it", named);
  }

  /** As {@link #stillNamedText(List)}; of several territories: "them". */
  private static String stillNamedText(final String what, final List<String> named) {
    return "The game would not load without "
        + what
        + ".\nThese still name "
        + what
        + ":\n"
        + named.stream().limit(MAX_NAMED).map(n -> "• " + n).collect(Collectors.joining("\n"))
        + (named.size() > MAX_NAMED ? " … and " + (named.size() - MAX_NAMED) + " more" : "")
        + "\nChange them in Attachments first.";
  }

  // ---- names

  /** Renames the territories a chosen file lists, as one step, and tells how it went. */
  private void importNames() {
    commit();
    final Optional<Path> file =
        MapMakerWindow.chooseFileToOpen(page, "Import territory names", userFolder(), "txt", "csv");
    if (file.isEmpty()) {
      return;
    }
    final Renamed renamed;
    try {
      renamed = project.renameAll(Files.readAllLines(file.get(), StandardCharsets.UTF_8));
    } catch (final IOException e) {
      Dialogs.warn(
          page, "Import names", "Could not read " + file.get().getFileName() + ":\n" + e.getMessage());
      return;
    }
    final String count =
        renamed.count() + (renamed.count() == 1 ? " territory" : " territories");
    if (renamed.refused().isEmpty()) {
      Dialogs.toast(page, "✓ Renamed " + count + " as one step.", "Undo", project::undo);
      return;
    }
    Dialogs.warn(
        page,
        "Import names",
        "Renamed "
            + count
            + (renamed.count() > 0 ? " as one step: Undo takes all back." : ".")
            + "\nRefused:\n"
            + String.join("\n", renamed.refused()));
  }

  private static Path userFolder() {
    return Path.of(System.getProperty("user.home"));
  }

  /**
   * Writes a PNG of each territory chosen into a folder, see-through outside its outlines, and
   * territory-pictures.txt with where each lies on the map (name;file;x;y), so a design drawn on
   * it can be laid back at its place; files there already are replaced only after asking.
   */
  private static final String PICTURE_POSITIONS = "territory-pictures.txt";
  // Windows' reserved file names, also with an extension
  private static final Pattern RESERVED =
      Pattern.compile("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])(\\..*)?");

  private void exportPictures() {
    final List<String> territories = List.copyOf(project.getFiles().polygons().keySet());
    final Optional<List<String>> chosen =
        Dialogs.pickMany(
            page,
            "Export territory pictures",
            territories,
            Optional.ofNullable(selected).map(List::of).orElse(List.of()),
            "Next");
    if (chosen.isEmpty() || chosen.get().isEmpty()) {
      return;
    }
    final Optional<Path> folder =
        MapMakerWindow.chooseFolder(page, "Choose a folder for the pictures", userFolder());
    if (folder.isEmpty()) {
      return;
    }
    final Map<String, String> pictures = pictureFiles(chosen.get());
    final Path positions = folder.get().resolve(PICTURE_POSITIONS);
    final long there =
        pictures.values().stream().map(folder.get()::resolve).filter(Files::exists).count();
    if (there > 0
        && !Dialogs.confirm(
            page,
            "Export territory pictures",
            there + " of these pictures are in the folder already. Replace them?",
            "Replace")) {
      return;
    }
    final MapFiles files = project.getFiles();
    new SwingWorker<Integer, Void>() {
      @Override
      protected Integer doInBackground() throws IOException {
        final BufferedImage map =
            files
                .basePicture()
                .orElseThrow(
                    () ->
                        new IOException(
                            "The map has no picture, or one too big to hold in memory."));
        final Map<String, String> lines = new LinkedHashMap<>();
        for (final Map.Entry<String, String> picture : pictures.entrySet()) {
          final Optional<MapFiles.TerritoryPicture> cut =
              files.territoryPicture(map, picture.getKey());
          if (cut.isPresent()) {
            ImageIO.write(
                cut.get().picture(), "png", folder.get().resolve(picture.getValue()).toFile());
            lines.put(
                picture.getKey(),
                String.join(
                    ";",
                    picture.getKey(),
                    picture.getValue(),
                    String.valueOf(cut.get().at().x),
                    String.valueOf(cut.get().at().y)));
          }
        }
        final List<String> before =
            Files.exists(positions)
                ? Files.readAllLines(positions, StandardCharsets.UTF_8)
                : List.of();
        Files.write(positions, withPositions(before, lines), StandardCharsets.UTF_8);
        return lines.size();
      }

      @Override
      protected void done() {
        try {
          Dialogs.toast(page, "✓ Wrote " + get() + " territory pictures.");
        } catch (final ExecutionException e) {
          Dialogs.warn(
              page,
              "Export territory pictures",
              "Could not write the pictures:\n" + e.getCause().getMessage());
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        }
      }
    }.execute();
  }

  /**
   * Each territory's picture file: its name with what files may not have replaced, and a number
   * after a name taken already in this export (files on Windows ignore case).
   */
  static Map<String, String> pictureFiles(final List<String> territories) {
    final Map<String, String> files = new LinkedHashMap<>();
    final Set<String> taken = new HashSet<>();
    for (final String territory : territories) {
      final String base = fileSafe(territory);
      String file = base + ".png";
      for (int n = 2; !taken.add(file.toLowerCase(Locale.ROOT)); n++) {
        file = base + " (" + n + ").png";
      }
      files.put(territory, file);
    }
    return files;
  }

  private static String fileSafe(final String name) {
    final String safe =
        name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").replaceAll("[. ]+$", "_");
    return safe.isEmpty() || RESERVED.matcher(safe).matches() ? safe + "_" : safe;
  }

  /**
   * territory-pictures.txt with these lines (name;file;x;y by territory): an earlier export's
   * lines stay, but for the territories written now or a file written over now.
   */
  static List<String> withPositions(final List<String> before, final Map<String, String> now) {
    final Set<String> files =
        now.values().stream()
            .map(line -> line.split(";")[1].toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    final List<String> lines = new ArrayList<>();
    for (final String line : before) {
      final String[] parts = line.split(";");
      if (parts.length < 2
          || (!now.containsKey(parts[0]) && !files.contains(parts[1].toLowerCase(Locale.ROOT)))) {
        lines.add(line);
      }
    }
    lines.addAll(now.values());
    return lines;
  }

  /** Writes the names as lines "name;" for a spreadsheet, where the new names are filled in. */
  private void exportNames() {
    final Optional<Path> file =
        FileChooser.builder()
            .parent((Frame) SwingUtilities.getAncestorOfClass(Frame.class, page))
            .title("Export territory names")
            .mode(FileDialog.SAVE)
            .directory(userFolder())
            .fileName("territory-names.csv")
            .fileExtension(".csv")
            .build()
            .chooseFile();
    if (file.isEmpty()) {
      return;
    }
    final List<String> names = project.nameList();
    try {
      Files.write(file.get(), names, StandardCharsets.UTF_8);
    } catch (final IOException e) {
      Dialogs.warn(
          page,
          "Export names",
          "Could not write " + file.get().getFileName() + ":\n" + e.getMessage());
      return;
    }
    Dialogs.toast(
        page,
        "✓ Wrote the names of "
            + names.size()
            + " territories. Fill in the new names after the ';', then use Import names.");
  }

  // ---- units

  /** A box with no owner first, then the nations, showing the owner given (none for null). */
  private JComboBox<String> newOwnerBox(@Nullable final String owner) {
    final List<String> nations = MapXml.nations(project.game());
    final JComboBox<String> box = new JComboBox<>();
    box.addItem(NO_OWNER);
    nations.forEach(box::addItem);
    box.setSelectedIndex(owner == null ? 0 : nations.indexOf(owner) + 1);
    return box;
  }

  /** The nation chosen in an owner box, null for no owner. */
  @Nullable
  private static String chosenOwner(final JComboBox<String> owners) {
    return owners.getSelectedIndex() == 0 ? null : (String) owners.getSelectedItem();
  }

  private JPanel unitRow(final String territory, final UnitPlacement units) {
    final JPanel row = new JPanel(new BorderLayout(Theme.GAP_S, 0));
    row.setOpaque(false);
    row.add(
        new JLabel(
            units.getUnitType()
                + " · "
                + Optional.ofNullable(units.getOwner()).orElse(NO_OWNER)),
        BorderLayout.CENTER);
    final UnaryOperator<Game> removed =
        g -> MapXml.withUnits(g, territory, units.getOwner(), units.getUnitType(), 0);
    final JSpinner count =
        Form.newNumber(
            units.getQuantity(),
            9999,
            c -> {
              if (c == 0) {
                // through the project, so the list is built again without the row
                project.edit(removed);
              } else {
                edit(
                    g ->
                        MapXml.withUnits(
                            g, territory, units.getOwner(), units.getUnitType(), c));
              }
            });
    count.setToolTipText("0 removes them");
    count.setPreferredSize(new Dimension(96, count.getPreferredSize().height));
    final JPanel end = leftAligned();
    end.add(count);
    end.add(
        Theme.newIconButton(
            "×", "Remove " + units.getUnitType(), () -> project.edit(removed)));
    row.add(end, BorderLayout.EAST);
    return row;
  }

  /** All the territory's units away as one step, told with Undo instead of asked before. */
  private void removeUnits(final String territory) {
    commit();
    final int count =
        MapXml.units(project.game(), territory).stream().mapToInt(UnitPlacement::getQuantity).sum();
    project.edit(g -> MapXml.withTerritoryUnits(g, territory, List.of()));
    Dialogs.toast(
        page,
        "✓ Removed " + SearchList.count(count, count, "unit", "units") + " from " + territory,
        "Undo",
        project::undo);
  }

  /** Asks for a unit type and its owner, the territory's first (none for null), and adds one. */
  private void addUnits(final String territory, @Nullable final String owner) {
    commit();
    final JComboBox<String> type = new JComboBox<>();
    MapXml.unitTypes(project.game()).forEach(type::addItem);
    final JComboBox<String> of = newOwnerBox(owner);
    final Form fields = new Form(240);
    fields.setBorder(BorderFactory.createEmptyBorder());
    fields.field("Unit type", type).field("Owner", of);
    if (!Dialogs.ask(page, "Add units", fields, "Add")
        || !(type.getSelectedItem() instanceof String unitType)) {
      return;
    }
    final String unitOwner = chosenOwner(of);
    final int already =
        MapXml.units(project.game(), territory).stream()
            .filter(u -> unitType.equals(u.getUnitType()) && Objects.equals(unitOwner, u.getOwner()))
            .mapToInt(UnitPlacement::getQuantity)
            .sum();
    project.edit(g -> MapXml.withUnits(g, territory, unitOwner, unitType, already + 1));
  }

  /** A change from the inspector, which keeps its fields instead of being built again. */
  private void edit(final UnaryOperator<Game> change) {
    editingHere = true;
    try {
      project.edit(change);
    } finally {
      editingHere = false;
    }
  }
}
