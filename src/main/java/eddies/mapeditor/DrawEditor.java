package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Image;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.LongSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ButtonModel;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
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
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.text.DefaultFormatter;
import lombok.extern.slf4j.Slf4j;
import org.triplea.map.data.elements.Game;
import org.triplea.swing.SwingComponents;
import org.triplea.swing.WrapLayout;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MapPicture.Surface;
import eddies.mapeditor.ReliefMaker.Look;
import eddies.mapeditor.ReliefMaker.Touch;

/**
 * Draw: the map's land, sea and border lines painted on the map as in a paint program, what with
 * {@link Paint} and how with {@link Tool}, each stroke one step into the picture, land with a
 * coast line where it meets sea ({@link MapProject#paintSurface}), borders snapped to the lines
 * near their ends ({@link TerritoriesEditor#drawSnapped}); then Make territories finds the areas,
 * as after Draw borders. The layer Terrain paints textures across
 * borders ({@link MapProject#paintTerrain}), which the relief shows. The layer Labels & pictures
 * places texts and pictures over the map ({@link Labels}, {@link MapProject#setLabels}), which the
 * relief shows too.
 */
@Slf4j
final class DrawEditor implements Editor {
  // the brush's width at first and at most, in the picture's pixels
  private static final int FIRST_SIZE = 40;
  private static final int SMALLEST = 4;
  private static final int BIGGEST = 200;
  // the texture the terrain brush paints at first
  private static final String FIRST_TEXTURE = "Forest";
  // the textures' tiles in the terrain menu side by side
  private static final int TILE_COLUMNS = 4;
  // the chosen texture's tile on its button, as big as the map tools' glyphs
  private static final int ICON = Theme.MAP_TOOL_ICON;
  // the cells' preview is found on a grid of about so many pixels, so it follows each point fast
  private static final double PREVIEW_PIXELS = 500_000;
  private static final String NOT_FILLED = "! Not filled: the area is outside the map's picture.";

  private final MapProject project;
  private final MapView map;
  private final ReliefRemaker remakeRelief;
  private final Form page = new Form(250);
  private final JComponent scroll = SwingComponents.newJScrollPane(page);
  // rows above the map: Paint (what) and Tool (how), and Shape's or Points' fields in a row of
  // their own, as beside the tools they would not fit a narrow map
  private final JPanel tools = new JPanel();
  private final JPanel paintRow = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  private final JPanel toolRow = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  private final JPanel fieldsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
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
  // the look step's two modes; none chosen while the map paints with the tools above it
  private final ButtonGroup looks = new ButtonGroup();
  private final JToggleButton terrainChoice = new JToggleButton("Terrain");
  private final JToggleButton labelsChoice = new JToggleButton("Labels & pictures");
  private final JComponent looksRow = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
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
  private final JComponent reliefMissing = new JPanel(new BorderLayout(0, Theme.GAP_XS));
  private final JLabel reliefLine = Theme.newSecondaryLabel("");
  private final JComponent addRow;
  private final JComponent copyRow;
  // the coast's look in the relief: Create relief's waves and strength
  private final JCheckBox waves = new JCheckBox("Waves");
  private final JSpinner strength =
      Form.newNumber(Look.FIRST.strength(), 10, 100, s -> this.strengthPause.restart());
  private final JComponent coastRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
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
  private Labels.Preset nextPreset = Labels.Preset.TERRITORY_NAME;
  // the chosen text's words, written when the field is left or on commit
  private Optional<JTextArea> typed = Optional.empty();
  // the labels and pictures on the map, chosen and moved there while their layer is
  final MapCanvas.Overlay overlay = new LabelsOnMap();
  // the files the layer was made of, so it is made once per change
  private @Nullable MapFiles layerOf;
  private Labels.Layer layer = Labels.Layer.NONE;
  private final JSpinner size =
      new JSpinner(new SpinnerNumberModel(FIRST_SIZE, SMALLEST, BIGGEST, 2));
  private final JLabel sizeLabel = Theme.newSecondaryLabel("Size");
  // the eraser's width, its own: at first three times the picture's lines, then as chosen
  private final JSpinner eraserSize = new JSpinner(new SpinnerNumberModel(6, 1, 99, 1));
  private boolean eraserChosen;
  private boolean settingEraser;
  // the shape a click draws as a border line with Border and the Shape tool, its size and rotation
  private final JComboBox<BorderShape> shape = new JComboBox<>(BorderShape.values());
  private final JSpinner shapeSize = new JSpinner(new SpinnerNumberModel(120, 20, 1000, 10));
  private final JSpinner rotation = new JSpinner(new SpinnerNumberModel(0, 0, 359, 15));
  // shapes that tile go on their grid, so equal ones placed by eye still share their edges
  private final JCheckBox snap = new JCheckBox("Snap", true);
  private final JComponent shapeTools =
      new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  // points whose cells become territories
  private final JSpinner cellSize = new JSpinner(new SpinnerNumberModel(150, 30, 1000, 10));
  private final JComponent pointTools =
      new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  private final JButton drawCells = new JButton("Draw these borders");
  // the points, in the map's pixels; the session's only, as they are a help to draw lines
  private final List<Point> points = new ArrayList<>();
  private Optional<Integer> chosenPoint = Optional.empty();
  final MapCanvas.Overlay pointsOverlay = new PointsOnMap();
  // the cells' preview, made once per points and land
  private List<Point> previewOf = List.of();
  private Optional<BufferedImage> previewLand = Optional.empty();
  private Optional<BufferedImage> preview = Optional.empty();
  // one drawing of the cells at a time, as each reads the whole picture
  private boolean drawingCells;
  // finds the cells' lines in the background; not final, as tests run it at once
  BiConsumer<Callable<PointCells.Borders>, Consumer<Optional<PointCells.Borders>>> findCells =
      DrawEditor::inBackground;
  // the coast's width and color, as the picture's lines when first painted
  private Optional<MapPicture.LineStyle> coast = Optional.empty();
  // a picture only in tiles is put together in the background before the brush paints into it
  private boolean preparing;
  private Optional<String> noPicture = Optional.empty();
  private boolean inPlaceAgreed;
  // the picture whose land is being found in the background
  private Optional<BufferedImage> findingLandOf = Optional.empty();
  // what waits for the picture and its land to be held, eg Done's Make territories
  private final List<Runnable> afterHolding = new ArrayList<>();
  private boolean closed;
  // asks before the first stroke into a picture changed in place; not final, as tests answer
  Predicate<String> askToDrawInPlace =
      text -> Dialogs.confirm(page, "Draw into the map's picture", text, "Draw anyway");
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
    doneStep.setModel(done);
    doneStep.setText("Done: make territories");
    Theme.setPrimaryButtonStyle(doneStep);
    doneStep.setToolTipText("The areas between coasts and lines become territories; Draw closes");
    buildTools();
    buildSteps();
    // three buttons do not fit beside each other in a narrow panel
    addRow = new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_XS, Theme.GAP_XS));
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
    final JButton copy = new JButton("Copy labels from another map…");
    Theme.setTertiaryButtonStyle(copy);
    copy.setToolTipText("Its labels, stamps and pictures, scaled to this map's size");
    copy.addActionListener(e -> copyLabels());
    copyRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    copyRow.setOpaque(false);
    copyRow.add(copy);
    buildCoastRow();
    final JButton create = new JButton("Create relief…");
    create.addActionListener(e -> createRelief.run());
    final JPanel createRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    createRow.setOpaque(false);
    createRow.add(create);
    reliefMissing.setOpaque(false);
    reliefMissing.add(reliefLine, BorderLayout.NORTH);
    reliefMissing.add(createRow, BorderLayout.SOUTH);
    fillPage();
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
  }

  /** The steps' buttons, and step 4's choice of Terrain or Labels & pictures. */
  private void buildSteps() {
    for (final Step each : Step.values()) {
      final JToggleButton button = new JToggleButton();
      Theme.setBorderlessButtonStyle(button);
      button.setHorizontalAlignment(JToggleButton.LEFT);
      button.addActionListener(e -> chooseStep(each));
      stepGroup.add(button);
      stepButtons.put(each, button);
    }
    looksRow.setOpaque(false);
    for (final JToggleButton look : List.of(terrainChoice, labelsChoice)) {
      looks.add(look);
      looksRow.add(look);
    }
    terrainChoice.setToolTipText("Paint textures across borders, eg mountains along a range");
    terrainChoice.addActionListener(e -> chooseLook(Mode.TERRAIN));
    labelsChoice.setToolTipText("Write names, place stamps and pictures over the map");
    labelsChoice.addActionListener(e -> chooseLook(Mode.LABELS));
  }

  private void chooseLook(final Mode look) {
    mode = look;
    showing();
  }

  /**
   * The steps, the chosen one with its sentence and controls; in step 4 the label or
   * picture chosen, if any. Its fields are made anew for each, so they tell only changes the map
   * maker makes.
   */
  private void fillPage() {
    page.clear();
    typed = Optional.empty();
    final List<Labels.Item> items = items();
    chosen = chosen.filter(i -> i < items.size());
    shown = chosen.map(items::get);
    for (final Step each : Step.values()) {
      final JToggleButton button = stepButtons.get(each);
      // its number starts where the sentence does; the chosen one's background reaches out left
      final JPanel line = new JPanel(new BorderLayout());
      line.setOpaque(false);
      line.setBorder(BorderFactory.createEmptyBorder(0, -button.getInsets().left, 0, 0));
      line.add(button, BorderLayout.CENTER);
      page.row(line);
      // only the chosen step's sentence and controls, so every step fits in view
      if (each == step) {
        page.note(each.sentence);
        fillStep(each);
      }
    }
    page.end();
    showSteps();
    followRelief();
    page.revalidate();
    page.repaint();
  }

  /** The chosen step's controls. */
  private void fillStep(final Step chosenStep) {
    switch (chosenStep) {
      case LAND_AND_SEA -> page.row(coastRow).row(reliefMissing);
      case TERRITORIES -> page.row(placePoints());
      case SEA_ZONES -> {
        final JButton fillSea = new JButton("Fill sea");
        fillSea.setToolTipText("Points evenly over the sea where it has none yet, for sea zones");
        fillSea.addActionListener(
            e -> {
              choosePoints();
              fillPoints(Surface.SEA);
            });
        final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
        row.setOpaque(false);
        row.add(fillSea);
        row.add(placePoints());
        page.row(row);
      }
      case LOOK -> {
        page.row(looksRow).row(addRow).row(copyRow).row(reliefMissing);
        shown.ifPresent(this::fillItem);
      }
      case DONE -> {
        final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        row.setOpaque(false);
        row.add(doneStep);
        page.row(row);
      }
    }
  }

  /** Place points, with its "?": made anew per page, as steps 2 and 3 both show it. */
  private JComponent placePoints() {
    final JButton button = new JButton("Place points");
    button.setToolTipText("Click points on the map; the borders between their cells are drawn");
    button.addActionListener(e -> choosePoints());
    return Help.with(
        button,
        "Click where territories and sea zones have their middle, or Fill land and Fill sea;"
            + " the cells between them show, a land point's only on land, a sea point's only at"
            + " sea. Draw these borders draws them into the picture as one step. Points are not"
            + " saved; they stay until Clear, so to change drawn borders undo, move points and"
            + " draw again.");
  }

  /** The steps' titles with a ✓ for those done, the chosen one bold; they follow undo. */
  private void showSteps() {
    for (final Step each : Step.values()) {
      final JToggleButton button = stepButtons.get(each);
      final String title = (each.ordinal() + 1) + "   " + each.title;
      final boolean finished = isDone(each);
      // the ✓ in the success color, as Home's steps; the plain words for screen readers and tests
      button.setText(
          finished
              ? "<html>"
                  + SearchList.escape(title).replace("   ", "&nbsp;&nbsp; ")
                  + "&nbsp; <font color='"
                  + Theme.convertColorToHex(Theme.getSuccessColor())
                  + "'>✓</font></html>"
              : title);
      button.getAccessibleContext().setAccessibleName(title + (finished ? "  ✓" : ""));
      button.putClientProperty(
          FlatClientProperties.STYLE, each == step ? "font: $semibold.font" : null);
    }
    stepButtons.get(step).setSelected(true);
  }

  /**
   * Whether a step is done: land painted or found, borders drawn or territories made; the other
   * steps are never done, as nothing tells their end.
   */
  private boolean isDone(final Step asked) {
    final List<MapProject.Kind> drawn =
        project.drawnStrokes().stream().map(MapProject.Stroke::kind).toList();
    return switch (asked) {
      case LAND_AND_SEA -> drawn.contains(MapProject.Kind.PAINTED) || hasLand();
      case TERRITORIES ->
          drawn.contains(MapProject.Kind.DRAWN) || project.getFiles().hasOutlines();
      case SEA_ZONES, LOOK, DONE -> false;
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

  private static boolean anySet(final byte[] bits) {
    for (final byte b : bits) {
      if (b != 0) {
        return true;
      }
    }
    return false;
  }

  /**
   * A step chosen: its controls shown and the paint, tool or mode it starts with chosen; what is
   * typed or stepped to is taken first.
   */
  void chooseStep(final Step chosenStep) {
    takeStrength();
    commit();
    step = chosenStep;
    switch (chosenStep) {
      case LAND_AND_SEA -> startPainting(Paint.LAND, Tool.BRUSH);
      case TERRITORIES -> startPainting(Paint.BORDER, Tool.BRUSH);
      case SEA_ZONES -> startPainting(Paint.BORDER, Tool.LINE);
      case LOOK -> mode = Mode.TERRAIN;
      // the map rests: nothing to paint while Done is next
      case DONE -> startPainting(paint, tool);
    }
    fillPage();
    showing();
  }

  private void startPainting(final Paint with, final Tool by) {
    paint = with;
    tool = by;
    mode = Mode.PAINT;
  }

  /** The step chosen, eg for a test. */
  Step chosenStep() {
    return step;
  }

  /** The step shown, its controls made anew only when it is another one. */
  private void toStep(final Step to) {
    if (step != to) {
      step = to;
      fillPage();
    }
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
        page.section("Chosen text")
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
        page.section("Chosen stamp")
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
        page.section("Chosen picture")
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
    if (!chosen.map(items::get).equals(shown)) {
      fillPage();
    }
    showSteps();
    followRelief();
  }

  /**
   * Create relief only while there is no relief made here to show the coast, terrain or labels;
   * the coast row as the map's look has it.
   */
  private void followRelief() {
    reliefLine.setText(
        mode == Mode.LABELS
            ? "The game shows these only in the relief."
            : mode == Mode.TERRAIN
                ? "The game shows terrain only in the relief."
                : "The game shows the coast's look only in the relief.");
    reliefMissing.setVisible(!project.getFiles().remakesRelief());
    showCoast();
  }

  private void buildCoastRow() {
    coastRow.setOpaque(false);
    final JLabel title = new JLabel("Coast");
    coastRow.add(title);
    coastRow.add(Box.createHorizontalStrut(Theme.GAP_S));
    waves.setOpaque(false);
    waves.addActionListener(e -> setCoast());
    coastRow.add(waves);
    coastRow.add(Box.createHorizontalStrut(Theme.GAP_S));
    final JLabel label = new JLabel("Strength %");
    label.setLabelFor(strength);
    coastRow.add(label);
    coastRow.add(Box.createHorizontalStrut(Theme.GAP_XS));
    strength.getAccessibleContext().setAccessibleName("Coast strength in percent");
    final JFormattedTextField typed =
        ((JSpinner.DefaultEditor) strength.getEditor()).getTextField();
    // each number typed counts after the pause, not each digit
    ((DefaultFormatter) typed.getFormatter()).setCommitsOnValidEdit(true);
    typed.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            takeStrength();
          }
        });
    strengthPause.setRepeats(false);
    coastRow.add(strength);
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
      strengthPause.stop();
    }
    showingCoast = false;
    final Optional<String> why = whyNoCoast(files);
    waves.setEnabled(why.isEmpty());
    waves.setToolTipText(why.orElse("Wave lines in the sea along the coasts"));
    strength.setEnabled(why.isEmpty());
    strength.setToolTipText(
        why.orElse("How strongly coast lines, shadows and raised land are drawn"));
  }

  private Optional<String> whyNoCoast(final MapFiles files) {
    if (makingCoast) {
      return Optional.of("Making the relief in this look…");
    }
    if (files.relief().isEmpty() && files.reliefTile(0, 0).isEmpty()) {
      return Optional.of("Make a relief first with Create relief…, which has these options");
    }
    if (!files.showsRelief()) {
      return Optional.of("The relief is hidden: show it in Map look first");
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
    final Look to = new Look((Integer) strength.getValue(), touches);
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
    toStep(Step.LOOK);
    showing();
  }

  /**
   * The rows above the map: Paint with Land, Sea and Border, then Terrain's texture; Tool with
   * the tools and Size; below them Shape's or Points' fields.
   */
  private void buildTools() {
    tools.setLayout(new BoxLayout(tools, BoxLayout.Y_AXIS));
    for (final JPanel row : List.of(paintRow, toolRow, fieldsRow)) {
      row.setOpaque(false);
      row.setAlignmentX(Component.LEFT_ALIGNMENT);
    }
    tools.add(paintRow);
    tools.add(Box.createVerticalStrut(Theme.GAP_XS));
    tools.add(toolRow);
    // the gap above it hides with it
    fieldsRow.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_XS, 0, 0, 0));
    tools.add(fieldsRow);
    paintRow.add(Theme.newSecondaryLabel("Paint:"));
    for (final Paint chosen : Paint.values()) {
      final JToggleButton button = new JToggleButton(chosen.title);
      Theme.setMapToolStyle(button);
      button.setToolTipText(chosen.tip);
      button.addActionListener(e -> choose(chosen, tool));
      paintGroup.add(button);
      paintButtons.put(chosen, button);
      paintRow.add(button);
    }
    toolRow.add(Theme.newSecondaryLabel("Tool:"));
    for (final Tool chosen : Tool.values()) {
      final JToggleButton button = new JToggleButton(chosen.title);
      Theme.setNamedMapToolStyle(button, chosen.glyph);
      button.setToolTipText(chosen.tip);
      button.addActionListener(e -> choose(paint, chosen));
      toolGroup.add(button);
      toolButtons.put(chosen, button);
      toolRow.add(button);
    }
    // each number typed counts, so the next stroke has it
    for (final JSpinner number : List.of(size, eraserSize)) {
      ((DefaultFormatter)
              ((JSpinner.DefaultEditor) number.getEditor()).getTextField().getFormatter())
          .setCommitsOnValidEdit(true);
      number.setMaximumSize(number.getPreferredSize());
    }
    size.setToolTipText("The brush's width in the picture's pixels");
    size.getAccessibleContext().setAccessibleName("Brush size in pixels");
    size.addChangeListener(e -> paint());
    eraserSize.setToolTipText(
        "The eraser's width in the picture's pixels; at first three times the lines' width");
    eraserSize.getAccessibleContext().setAccessibleName("Eraser width in pixels");
    eraserSize.addChangeListener(
        e -> {
          if (!settingEraser) {
            eraserChosen = true;
            paint();
          }
        });
    Theme.setNamedMapToolStyle(terrainMenu, Glyph.BRUSH);
    terrainMenu.getAccessibleContext().setAccessibleName("Texture to paint");
    terrainMenu.addActionListener(
        e -> texturesMenu().show(terrainMenu, 0, terrainMenu.getHeight()));
    showTexture();
    paintRow.add(Box.createHorizontalStrut(Theme.GAP_M));
    paintRow.add(terrainMenu);
    buildPointTools();
    fieldsRow.add(pointTools);
    toolRow.add(Box.createHorizontalStrut(Theme.GAP_M));
    toolRow.add(sizeLabel);
    toolRow.add(size);
    toolRow.add(eraserSize);
    buildShapeTools();
    fieldsRow.add(shapeTools);
  }

  /** Cell size, Fill land, Fill sea and Clear; Draw these borders is in the banner. */
  private void buildPointTools() {
    pointTools.setOpaque(false);
    pointTools.add(Theme.newSecondaryLabel("Cell size"));
    cellSize.setToolTipText("Fill's distance between points, in the picture's pixels");
    cellSize.getAccessibleContext().setAccessibleName("Cell size in pixels");
    ((DefaultFormatter)
            ((JSpinner.DefaultEditor) cellSize.getEditor()).getTextField().getFormatter())
        .setCommitsOnValidEdit(true);
    cellSize.setMaximumSize(cellSize.getPreferredSize());
    pointTools.add(cellSize);
    final JButton fillLand = new JButton("Fill land");
    fillLand.setToolTipText("Points evenly over the land where it has none yet");
    fillLand.addActionListener(e -> fillPoints(Surface.LAND));
    final JButton fillSea = new JButton("Fill sea");
    fillSea.setToolTipText("Points evenly over the sea where it has none yet, for sea zones");
    fillSea.addActionListener(e -> fillPoints(Surface.SEA));
    final JButton clear = new JButton("Clear");
    clear.setToolTipText("Takes every point away");
    clear.addActionListener(e -> clearPoints());
    for (final JButton button : List.of(fillLand, fillSea, clear)) {
      Theme.setTertiaryButtonStyle(button);
      pointTools.add(button);
    }
    drawCells.setToolTipText("Draws the lines between the cells into the picture, as one step");
    drawCells.addActionListener(e -> drawPoints());
  }

  /** The shape, its size and rotation; each change shows at once in the shape under the mouse. */
  private void buildShapeTools() {
    shapeTools.setOpaque(false);
    shape.setToolTipText("The shape a click draws");
    shape.getAccessibleContext().setAccessibleName("Shape");
    shape.addActionListener(e -> paint());
    shapeTools.add(shape);
    shapeTools.add(Box.createHorizontalStrut(Theme.GAP_M));
    shapeTools.add(Theme.newSecondaryLabel("Size"));
    shapeSize.setToolTipText("Across its corners, in the picture's pixels");
    shapeSize.getAccessibleContext().setAccessibleName("Shape size in pixels");
    shapeTools.add(shapeSize);
    shapeTools.add(Box.createHorizontalStrut(Theme.GAP_M));
    shapeTools.add(Theme.newSecondaryLabel("Rotation °"));
    rotation.setToolTipText("Turned clockwise by so many degrees");
    rotation.getAccessibleContext().setAccessibleName("Shape rotation in degrees");
    shapeTools.add(rotation);
    shapeTools.add(Box.createHorizontalStrut(Theme.GAP_M));
    snap.setOpaque(false);
    snap.setToolTipText(
        "Puts equal shapes edge to edge on their grid, which starts at the map's top left corner");
    snap.addActionListener(e -> map.repaint());
    shapeTools.add(snap);
    for (final JSpinner number : List.of(shapeSize, rotation)) {
      ((DefaultFormatter)
              ((JSpinner.DefaultEditor) number.getEditor()).getTextField().getFormatter())
          .setCommitsOnValidEdit(true);
      number.setMaximumSize(number.getPreferredSize());
      number.addChangeListener(e -> map.repaint());
    }
  }

  /**
   * The textures as tiles, as Territories' Paint › Textures has them, then No terrain; the tiles
   * are items of the menu itself, in its grid, so the arrow keys reach them and a click closes it.
   */
  private JPopupMenu texturesMenu() {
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
    return menu;
  }

  /** Chooses what the terrain brush paints, eg for a test; none takes terrain away. */
  void chooseTexture(final Optional<String> chosen) {
    texture = chosen;
    showTexture();
    mode = Mode.TERRAIN;
    toStep(Step.LOOK);
    showing();
  }

  /** The chosen texture's tile on the terrain button; none for No terrain. */
  private void showTexture() {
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
    return "Follow the steps below: choose one, then paint on the map with the tools above it."
        + " Done makes the territories.";
  }

  @Override
  public String files() {
    return "the map's picture (baseTiles), draw/land.png, draw/terrain.png and draw/labels.txt"
        + " with draw/pictures, which the game does not read";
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
  public void showing() {
    map.useFor(MapMode.GAME, tools, territory -> {});
    paint();
  }

  @Override
  public void commit() {
    // the window commits before undo and redo: a strength still in its pause would make a relief
    // of the map as it was, so it is dropped, the row showing the map's look again; said, as
    // typed input is never dropped silently
    if (strengthPause.isRunning()) {
      Dialogs.toast(page, "! Strength not taken: choose it again");
    }
    strengthPause.stop();
    showCoast();
    if (typed.isPresent()
        && shown.orElse(null) instanceof Labels.Text text
        && !typed.get().getText().equals(text.text())) {
      change(text.withText(typed.get().getText()));
    }
  }

  /**
   * What the map does for the mode, paint and tool chosen, with its banner, once the picture is
   * held to paint into; else why it cannot paint.
   */
  private void paint() {
    showChoices();
    followRelief();
    if (step == Step.DONE) {
      adding = Optional.empty();
      stop();
      map.hideBanner();
      return;
    }
    if (mode != Mode.LABELS) {
      adding = Optional.empty();
    }
    if (mode == Mode.LABELS) {
      final Optional<String> noLabels = project.whyNoLabels();
      if (noLabels.isPresent()) {
        map.stopEditingPlaces();
        map.showBanner(noLabels.get(), Optional.empty(), "Close", () -> {});
        return;
      }
      remake();
      // only here, where the relief that shows them too is hidden
      map.showOverlay(overlay);
      map.editOverlay();
      // the relief would show the labels a second time, where they were
      map.hideRelief();
      map.showEditBanner(
          "Edits labels",
          adding
              .map(
                  a ->
                      switch (a) {
                        case Labels.Text t -> "Click where the text goes.";
                        case Labels.Stamp t -> "Click where the stamp goes.";
                        case Labels.Picture t -> "Click where the picture goes.";
                      })
              .orElse("Click a label, stamp or picture to choose it, drag to move it."),
          new JLabel(),
          "Stop",
          this::stop);
      return;
    }
    if (mode == Mode.TERRAIN) {
      final Optional<String> noTerrain = project.whyNoTerrain();
      if (noTerrain.isPresent()) {
        map.stopEditingPlaces();
        map.showBanner(noTerrain.get(), Optional.empty(), "Close", () -> {});
        return;
      }
      // a relief left behind while another tool showed
      remake();
      // the terrain is of the map's size alone: no picture to hold
      map.brushLine(this::painted, (Integer) size.getValue());
      map.showTextures();
      map.hideRelief();
      map.showEditBanner(
          "Edits the terrain",
          texture.map(t -> "Drag to paint " + t + ".").orElse("Drag to take terrain away."),
          new JLabel(),
          "Stop",
          this::stop);
      return;
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      preparePicture();
      map.stopEditingPlaces();
      map.showBanner(
          noPicture.orElse("Getting the map's picture ready to paint…"),
          Optional.empty(),
          "Close",
          () -> {});
      return;
    }
    findLand();
    final String badge = project.drawsInPlace() ? "Edits the picture · no undo" : "Edits the picture";
    if (mode == Mode.POINTS) {
      map.showOverlay(pointsOverlay);
      map.editOverlay();
      map.hideRelief();
      drawCells.setEnabled(!points.isEmpty() && !drawingCells);
      map.showEditBanner(
          badge,
          "Click to add a point, drag to move it, right-click to remove it.",
          drawCells,
          "Stop",
          this::stop);
      return;
    }
    final String how =
        switch (tool) {
          case BRUSH -> {
            if (paint == Paint.BORDER) {
              map.drawLine(this::drawn);
              yield "Drag a border line from border to border.";
            }
            map.brushLine(this::painted, (Integer) size.getValue());
            yield paint == Paint.LAND ? "Drag to paint land." : "Drag to paint sea.";
          }
          case BUCKET -> {
            map.stampShape(List::of, at -> filled(at.getFirst()));
            yield paint == Paint.LAND
                ? "Click inside an area to make it land."
                : "Click inside an area to make it sea.";
          }
          case LINE -> {
            map.drawLineByPoints(this::drawn);
            yield "Click points, double-click to end.";
          }
          case RECTANGLE -> {
            map.drawRectangle(this::outlined);
            yield "Drag from corner to corner.";
          }
          case ELLIPSE -> {
            map.drawCircle(this::outlined);
            yield "Drag from corner to corner.";
          }
          case POLYGON -> {
            map.drawPolygon(this::outlined);
            yield "Click corners, double-click to close, or drag around an area.";
          }
          case SHAPE -> {
            map.stampShape(this::shapeAt, this::stamped);
            yield "Click to draw " + ((BorderShape) shape.getSelectedItem()).phrase() + ".";
          }
          case ERASER -> {
            map.eraseLine(
                this::erased,
                eraserWidth(picture.get()),
                lineStyle(picture.get()).width(),
                this::borderErased);
            yield TerritoriesEditor.ERASER_HOW_TO;
          }
        };
    // the picture alone shows what changed: the relief over it would hide it
    map.hideRelief();
    map.showEditBanner(badge, how, new JLabel(), "Stop", this::stop);
  }

  /** The buttons and fields above the map as the mode, paint and tool chosen. */
  private void showChoices() {
    final boolean painting = mode == Mode.PAINT && step != Step.DONE;
    if (painting) {
      paintButtons.get(paint).setSelected(true);
      toolButtons.get(tool).setSelected(true);
    } else {
      paintGroup.clearSelection();
      toolGroup.clearSelection();
    }
    switch (mode) {
      case TERRAIN -> terrainChoice.setSelected(true);
      case LABELS -> labelsChoice.setSelected(true);
      case PAINT, POINTS -> looks.clearSelection();
    }
    terrainMenu.setVisible(mode == Mode.TERRAIN);
    pointTools.setVisible(mode == Mode.POINTS);
    // land and sea only with the brush and the line, which are as wide as Size
    size.setVisible(
        mode == Mode.TERRAIN
            || painting && paint != Paint.BORDER && (tool == Tool.BRUSH || tool == Tool.LINE));
    eraserSize.setVisible(painting && tool == Tool.ERASER);
    sizeLabel.setVisible(size.isVisible() || eraserSize.isVisible());
    shapeTools.setVisible(painting && tool == Tool.SHAPE);
    fieldsRow.setVisible(shapeTools.isVisible() || pointTools.isVisible());
    snap.setVisible(((BorderShape) shape.getSelectedItem()).tiles());
    terrainMenu.setToolTipText("Paints " + texture.orElse("no terrain") + ": choose a texture");
  }

  /**
   * The eraser's width: three times the picture's lines until the map maker chooses one, which
   * the field then keeps for the session.
   */
  private int eraserWidth(final BufferedImage picture) {
    if (!eraserChosen) {
      settingEraser = true;
      eraserSize.setValue(Math.clamp(3L * lineStyle(picture).width(), 1, 99));
      settingEraser = false;
    }
    return (Integer) eraserSize.getValue();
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
    if (picture.isEmpty() || !mayChangePicture()) {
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
   * near them, as Draw borders draws one; land or sea painted along it as wide as Size.
   */
  void drawn(final List<Point> line) {
    if (paint != Paint.BORDER) {
      painted(line);
      return;
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isPresent() && mayChangePicture()) {
      TerritoriesEditor.drawSnapped(
          page, project, picture.get(), line, lineStyle(picture.get()), map.zoom());
    }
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
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()) {
      return;
    }
    // non-zero winding: a lasso that crosses itself fills every loop
    final Path2D area = new Path2D.Float(Path2D.WIND_NON_ZERO);
    area.moveTo(outline.getFirst().x, outline.getFirst().y);
    outline.forEach(p -> area.lineTo(p.x, p.y));
    area.closePath();
    // eg corners in a line, or a rectangle dragged a pixel: nothing to fill
    if (new java.awt.geom.Area(area).isEmpty()) {
      Dialogs.toast(page, "! Not filled: the area is too small.");
      return;
    }
    // checked first, so the whole picture is not copied for nothing
    if (!area.intersects(new Rectangle(picture.get().getWidth(), picture.get().getHeight()))) {
      Dialogs.toast(page, NOT_FILLED);
      return;
    }
    final Optional<String> noRoom =
        project.getFiles().whyNoRoomForFill(area.getBounds(), freeMemory.getAsLong());
    if (noRoom.isPresent()) {
      refuse.accept(noRoom.get());
      return;
    }
    if (!mayChangePicture()) {
      return;
    }
    final boolean[] changed = new boolean[1];
    map.whileWaiting(
        () ->
            changed[0] =
                project.paintArea(
                    area,
                    paint == Paint.LAND ? Surface.LAND : Surface.SEA,
                    lineStyle(picture.get())));
    if (!changed[0]) {
      final String surface = paint == Paint.LAND ? "land" : "sea";
      Dialogs.toast(page, "! Not filled: the area is " + surface + " already.");
    }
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
    if (!mayChangePicture()) {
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

  /** A band of the eraser released: the border lines under it go, as one step. */
  void erased(final List<Point> stroke) {
    if (mayChangePicture()) {
      TerritoriesEditor.eraseBand(page, project, stroke, (Integer) eraserSize.getValue());
    }
  }

  /** A click of the eraser on a border: all of it goes, as one step. */
  void borderErased(final MapFiles.SharedBorder border) {
    if (mayChangePicture()) {
      TerritoriesEditor.eraseBorder(page, project, border);
    }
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
    final BorderShape kind = (BorderShape) shape.getSelectedItem();
    final int across = (Integer) shapeSize.getValue();
    final int degrees = (Integer) rotation.getValue();
    final Point2D center =
        snap.isSelected() && kind.tiles() ? kind.snapped(at, across, degrees) : at;
    return kind.outline(center, across, degrees);
  }

  /**
   * A shape clicked on the map, drawn into the picture as a closed border line, as Draw borders
   * draws a circle: one step, which Done's Make territories looks at; with Land or Sea filled.
   */
  void stamped(final List<Point> outline) {
    if (paint != Paint.BORDER) {
      filled(outline);
      return;
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty() || !mayChangePicture()) {
      return;
    }
    final MapPicture.LineStyle style = lineStyle(picture.get());
    // smaller, its lines would fill it, and Make territories would find no area inside
    final int smallest = 6 * style.width();
    if ((Integer) shapeSize.getValue() < smallest) {
      Dialogs.toast(page, "! Not drawn: with lines this wide, make it at least " + smallest + ".");
      return;
    }
    final Polygon drawn = new Polygon();
    outline.forEach(p -> drawn.addPoint(p.x, p.y));
    final Rectangle sheet = new Rectangle(picture.get().getWidth(), picture.get().getHeight());
    if (!sheet.intersects(drawn.getBounds())
        || !project.drawBorder(
            new MapProject.BorderLine(outline, style.width(), style.color()))) {
      Dialogs.toast(page, "! Not drawn: the shape is outside the map's picture.");
    }
  }

  /** Chooses the shape a click draws, eg for a test. */
  void chooseShape(final BorderShape kind, final int across, final int degrees) {
    shape.setSelectedItem(kind);
    shapeSize.setValue(across);
    rotation.setValue(degrees);
    choose(Paint.BORDER, Tool.SHAPE);
  }

  /** Chooses Points, eg for a test. */
  void choosePoints() {
    mode = Mode.POINTS;
    if (step != Step.SEA_ZONES) {
      toStep(Step.TERRITORIES);
    }
    showing();
  }

  /** Chooses the cell size Fill land and Fill sea space their points by, eg for a test. */
  void chooseCellSize(final int size) {
    cellSize.setValue(size);
  }

  /** The points whose cells Draw these borders draws, in the map's pixels. */
  List<Point> points() {
    return List.copyOf(points);
  }

  /** A point added, eg by a click on the map. */
  void addPoint(final Point at) {
    points.add(new Point(at));
    chosenPoint = Optional.of(points.size() - 1);
    pointsChanged();
  }

  /**
   * Fill land or Fill sea: points on a grid of the cell size, a little moved at random, on that
   * side where there are none yet; the land found first, if need be.
   */
  void fillPoints(final Surface side) {
    whenHeld(
        () -> {
          final MapFiles files = project.getFiles();
          final Optional<BufferedImage> land =
              files.land().or(() -> files.picture().map(MapPicture::landOf));
          if (land.isEmpty()) {
            Dialogs.toast(page, "! " + noPicture.orElse("No picture to fill yet."));
            return;
          }
          final List<Point> added =
              PointCells.fill(
                  land.get(), points, (Integer) cellSize.getValue(), side, new Random());
          points.addAll(added);
          if (added.isEmpty()) {
            Dialogs.toast(
                page,
                side == Surface.LAND
                    ? "No land left without points"
                    : "No sea left without points");
          }
          pointsChanged();
        });
  }

  private void clearPoints() {
    points.clear();
    pointsChanged();
  }

  /** The preview and Draw these borders follow the points. */
  private void pointsChanged() {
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
    if (points.isEmpty() || drawingCells) {
      return;
    }
    drawingCells = true;
    drawCells.setEnabled(false);
    whenHeld(
        () -> {
          final MapFiles files = project.getFiles();
          final Optional<BufferedImage> picture = files.picture();
          final Optional<String> noRoom = files.whyNoRoomForCells(freeMemory.getAsLong());
          if (noRoom.isPresent()) {
            refuse.accept(noRoom.get());
          }
          if (picture.isEmpty() || noRoom.isPresent() || !mayChangePicture()) {
            cellsDone();
            return;
          }
          final MapPicture.LineStyle style = lineStyle(picture.get());
          final List<Point> drawn = List.copyOf(points);
          map.showProgress("Finding the cells…");
          findCells.accept(
              () ->
                  PointCells.borders(
                      files.land().orElseGet(() -> MapPicture.landOf(picture.get())), drawn, 1),
              borders -> {
                map.endProgress();
                cellsDone();
                if (borders.isEmpty()) {
                  Dialogs.toast(page, "! Not drawn: the cells could not be found.");
                } else if (project.getFiles() != files) {
                  Dialogs.toast(page, "! Not drawn: the map changed meanwhile. Draw them again.");
                } else if (project.drawCellBorders(borders.get(), style)) {
                  // the points stay, so an undo, a point moved and drawing again changes them
                  Dialogs.toast(
                      page, "✓ Borders drawn. To change them: undo, move points, draw again.");
                } else {
                  Dialogs.toast(
                      page,
                      "! Nothing to draw: the lines are there already, or a side has one point.");
                }
              });
        });
  }

  private void cellsDone() {
    drawingCells = false;
    pointsChanged();
  }

  /** The cells' lines over the map, made once per points and land, at most about this many px. */
  private Optional<BufferedImage> preview() {
    final Optional<BufferedImage> land = project.getFiles().land();
    if (land.isEmpty() || points.size() < 2) {
      return Optional.empty();
    }
    if (previewLand.filter(l -> l == land.get()).isEmpty() || !points.equals(previewOf)) {
      previewLand = land;
      previewOf = points.stream().map(Point::new).toList();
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
      preview().ifPresent(lines -> g.drawImage(lines, 0, 0, sheet.width, sheet.height, null));
      final double zoom = g.getTransform().getScaleX();
      final double dot = DOT / zoom;
      g.setStroke(new BasicStroke((float) (1.5 / zoom)));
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
      final double grab = GRAB / map.zoom();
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
      if (at.isPresent()) {
        chosenPoint = at;
        map.repaint();
      } else {
        addPoint(onMap);
      }
    }

    @Override
    public void moved(final int item, final Point by) {
      if (item < points.size()) {
        final Point was = points.get(item);
        // a new point, as the preview and the points handed out keep the ones they have
        points.set(item, new Point(was.x + by.x, was.y + by.y));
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
      if (item < points.size()) {
        points.remove(item);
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
    LAND("Land", "Paint land: on the sea it gets a coast line"),
    SEA("Sea", "Paint sea: lakes, bays, or a territory sunk"),
    BORDER("Border", "Draw border lines between territories and sea zones");

    private final String title;
    private final String tip;

    Paint(final String title, final String tip) {
      this.title = title;
      this.tip = tip;
    }
  }

  /** How they paint it. */
  enum Tool {
    BRUSH("Brush", Glyph.BRUSH, "Brush: drag to paint"),
    BUCKET(
        "Bucket",
        Glyph.BUCKET,
        "Bucket: click inside an area to fill it with land or sea, up to its lines and coast"),
    LINE(
        "Line",
        Glyph.POLYLINE,
        "Line: click points, double-click or Enter ends it; Backspace takes back a point, Esc"
            + " the line"),
    RECTANGLE(
        "Rectangle",
        Glyph.RECTANGLE,
        "Rectangle: drag from corner to corner; Shift for a square"),
    ELLIPSE("Ellipse", Glyph.CIRCLE, "Ellipse: drag from corner to corner; Shift for a circle"),
    POLYGON(
        "Polygon",
        Glyph.POLYGON,
        "Polygon: click its corners, double-click or Enter closes it; Backspace takes back a"
            + " corner, Esc the polygon; or drag around an area"),
    SHAPE(
        "Shape",
        Glyph.TERRITORIES,
        "Shape: a click draws the shape, eg hexagons side by side; Snap puts them edge to edge"),
    ERASER(
        "Eraser",
        Glyph.ERASER,
        "Eraser: drag over border lines to take them away, or click a border between two"
            + " territories");

    private final String title;
    private final Glyph glyph;
    private final String tip;

    Tool(final String title, final Glyph glyph, final String tip) {
      this.title = title;
      this.glyph = glyph;
      this.tip = tip;
    }
  }

  /** The panel's steps to a drawn map, in their order. */
  enum Step {
    LAND_AND_SEA(
        "Paint land and sea",
        "Choose Land or Sea above the map and paint; the coast line draws itself. The bucket fills"
            + " a lake or a whole sea at once."),
    TERRITORIES(
        "Divide into territories",
        "Choose Border and draw the lines between territories, click shapes such as hexagons, or"
            + " place points and let the editor draw the borders between them."),
    SEA_ZONES(
        "Sea zones",
        "Divide the sea the same way: draw border lines across it, or press Fill sea to spread"
            + " zones evenly."),
    LOOK(
        "Look: terrain, names, stamps",
        "Paint forests and mountains, write names and place stamps and pictures; the game shows"
            + " them in the relief."),
    DONE(
        "Done: make territories",
        "Press Done: each area between the lines becomes a territory, each piece of sea a sea"
            + " zone. Change them later in Territories.");

    private final String title;
    private final String sentence;

    Step(final String title, final String sentence) {
      this.title = title;
      this.sentence = sentence;
    }
  }

  /** What the map does: paint with the tools above it, or Points, Terrain or Labels. */
  enum Mode {
    PAINT,
    POINTS,
    TERRAIN,
    LABELS
  }

  // tools that work only on border lines
  private static final Set<Tool> BORDERS_ONLY = EnumSet.of(Tool.ERASER);
  // tools that work only on land and sea
  private static final Set<Tool> SURFACES_ONLY = EnumSet.of(Tool.BUCKET);

  /** A paint and a tool that work together. */
  record Choice(Paint paint, Tool tool) {}

  /**
   * The paint and tool wanted, made to work together: a tool that draws only border lines takes
   * Border, one that paints only land and sea takes Land; but where the paint is what changed from
   * before, the tool gives way to the brush.
   */
  static Choice fit(final Paint before, final Paint paint, final Tool tool) {
    final boolean fits =
        paint == Paint.BORDER ? !SURFACES_ONLY.contains(tool) : !BORDERS_ONLY.contains(tool);
    if (fits) {
      return new Choice(paint, tool);
    }
    if (paint != before) {
      return new Choice(paint, Tool.BRUSH);
    }
    return new Choice(paint == Paint.BORDER ? Paint.LAND : Paint.BORDER, tool);
  }

  /** Paints with the paint and tool, made to fit, on the map; eg a button's, or for a test. */
  void choose(final Paint wanted, final Tool with) {
    final Choice fitted = fit(paint, wanted, with);
    paint = fitted.paint();
    tool = fitted.tool();
    mode = Mode.PAINT;
    // steps 4 and 5 have no paint or tool: the step that paints with them
    if (step == Step.LOOK || step == Step.DONE) {
      commit();
      toStep(paint == Paint.BORDER ? Step.TERRITORIES : Step.LAND_AND_SEA);
    }
    showing();
  }

  /** The paint and tool chosen, eg for a test. */
  Choice chosenTools() {
    return new Choice(paint, tool);
  }

  /** Whether the picture may be changed: asked once for a picture changed in place, no undo. */
  private boolean mayChangePicture() {
    if (!project.drawsInPlace() || inPlaceAgreed) {
      return true;
    }
    final Dimension at = project.getFiles().size();
    inPlaceAgreed =
        askToDrawInPlace.test(
            "This map's picture is very large ("
                + at.width
                + " × "
                + at.height
                + "). What you paint into it cannot be undone. Save first if you want a point to"
                + " return to: until you save, reopening the map brings the picture back.");
    return inPlaceAgreed;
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
        // the brush, or why there is none, while the tool shows; it then finds the land
        if (scroll.isShowing()) {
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
        final List<Labels.Item> items = new ArrayList<>(items());
        items.add(adding.get().movedTo(onMap));
        adding = Optional.empty();
        changeLabels(items);
        chosen = Optional.of(items().size() - 1).filter(i -> i >= 0);
        fillPage();
        typed.ifPresent(
            words -> {
              words.requestFocusInWindow();
              words.selectAll();
            });
        DrawEditor.this.paint();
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
}
