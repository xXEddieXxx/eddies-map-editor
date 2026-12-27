package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import games.strategy.engine.ClientFileSystemHelper;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.Serial;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.annotation.Nullable;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.TransferHandler;
import javax.swing.WindowConstants;
import lombok.extern.slf4j.Slf4j;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MapPicture.DetectedMap;
import eddies.mapeditor.MapPicture.DetectedTerritory;
import eddies.mapeditor.MapProject.NewMap;

/**
 * The steps to a new map: its name and folder, its picture, in which the territories are found
 * (or Skip, for a map without one yet), and the nations that play it. Create makes and saves the
 * map ({@link MapProject#newMap}) in the background and hands it on. Draw a map's variant starts
 * instead from a blank sheet, real countries on one (a base map, which Draw brings), a grid of
 * territories on one ({@link TerritoryGrid}) or a picture, and has no nations step: those come
 * later, in Nations.
 */
@Slf4j
final class NewMapWizard extends JPanel {
  @Serial private static final long serialVersionUID = 1L;

  /** New map, from a picture, or Draw a map, from a blank sheet, a grid or a picture. */
  private enum Kind {
    NEW(List.of("Name", "Picture", "Nations")),
    // who plays is chosen in Nations once the territories are drawn
    DRAW(List.of("Name", "Start")),
    // the tutorial's map: only its name, the sheet and base map are the tutorial's own
    TUTORIAL(List.of("Name"));

    private final List<String> steps;

    Kind(final List<String> steps) {
      this.steps = steps;
    }
  }

  static final int SHEET_MIN = 200;
  // a side at most, room for real maps (up to 29755 px wide); the area is what memory has room
  // for, MapFiles.whyNoRoomForSheet, and 40000 x 40000 stays under Java's largest array
  static final int SHEET_MAX = 40_000;
  // Draw a map's dialog, its start step's choices above the picture's drop zone
  static final Dimension DRAW_DIALOG = new Dimension(680, 720);
  private static final Dimension DROP_ZONE = new Dimension(560, 260);
  private static final int NAME_WIDTH = 360;
  private static final List<String> PICTURE_ENDINGS = List.of("png", "jpg", "jpeg", "gif");
  // real nations to start with, which the count below them counts: grey example text looked typed
  private static final String FIRST_NATIONS = "Germans\nRussians\nBritish";

  private final Kind kind;
  private final List<String> stepNames;
  private final transient Consumer<NewMap> created;
  private final transient Path mapsFolder;
  private transient Path location;
  private final CardLayout cards = new CardLayout();
  private final JPanel steps = new JPanel(cards);
  private final List<JLabel> stepLabels;
  final JTextField name = new JTextField();
  final FieldError nameError = new FieldError(name);
  private final JLabel locationLabel = new JLabel();
  private final JLabel locationNote = Theme.newSecondaryLabel(" ");
  private final CardLayout zoneCards = new CardLayout();
  private final JPanel zone = new JPanel(zoneCards);
  private final JLabel preview = new JLabel("", SwingConstants.CENTER);
  private final JLabel pictureLine = Theme.newSecondaryLabel(" ");
  private final JPanel pictureRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
  private final JLabel skipNote =
      Theme.newSecondaryLabel("No picture? Skip this step and add one later in Territories.");
  final JTextArea nations = new JTextArea(FIRST_NATIONS, 8, 0);
  private final JLabel nationCount = Theme.newSecondaryLabel(" ");
  final JLabel status = new JLabel(" ");
  private final JProgressBar progress = new JProgressBar();
  private final JButton cancel = new JButton("Cancel");
  private final JButton back = new JButton("Back");
  final JButton skip = new JButton("Skip");
  final JButton next = new JButton("Next");
  final JRadioButton blank = new JRadioButton("Blank sheet", true);
  final JRadioButton grid = new JRadioButton("Grid");
  final JRadioButton baseMap = new JRadioButton("Base map");
  final JRadioButton fromPicture = new JRadioButton("Picture with lines");
  final JLabel startNote = Theme.newSecondaryLabel(" ");
  private final CardLayout startCards = new CardLayout();
  private final JPanel startCard = new JPanel(startCards);
  final JTextField sheetWidth = new JTextField("1600", 5);
  final JTextField sheetHeight = new JTextField("1000", 5);
  final FieldError widthError = new FieldError(sheetWidth);
  final FieldError heightError = new FieldError(sheetHeight);
  // squares with diagonals are left out: lines give a square four neighbours
  final GridChoice gridChoice =
      new GridChoice(
          new Dimension(1600, 1000),
          EnumSet.complementOf(EnumSet.of(TerritoryGrid.Pattern.SQUARES_DIAGONAL)),
          "territories");
  // the bytes Java may still take, asked as a sheet's size is typed; tests give their own
  LongSupplier freeMemory = MapFiles::freeMemory;
  // why the sheet typed is too big for the memory, found as it is typed
  private Optional<String> sheetTooBig = Optional.empty();
  // a sheet allowed whatever the memory, but whose territories Done may lack the room to make
  final JLabel sheetNote = Theme.newSecondaryLabel(" ");
  // a base map's width and height kept in its area's shape: a side typed sets the other
  final JToggleButton keepShape = new JToggleButton(MakerIcon.small(Glyph.UNLOCK), true);
  // where the size suggested for a grid or a base map comes from
  final JLabel sizeHint = Theme.newSecondaryLabel(" ");
  // while one side is set to follow the other, so that one does not follow back
  private boolean following;
  // whether Grid was the start chosen last, so choosing it again suggests no other sheet
  private boolean gridShown;
  // whether the footer says what Create waits for, so it is cleared once it waits no more
  private boolean waitingShown;
  // the base map's area, a preset, and the countries or regions of the borders chosen in it
  private GeoData.Preset area = GeoData.Preset.EUROPE;
  private List<GeoData.Country> inArea = List.of();
  // the built-in countries, read ahead in the background for Draw a map's base map; not final,
  // as tests give a read that fails or waits
  CompletableFuture<List<GeoData.Country>> countries;
  // the base maps of the net, loaded only once chosen; tests give their own, without a net
  BaseMaps baseMaps = BaseMaps.ofEditor();
  final JToggleButton today = new JToggleButton("Today's countries", true);
  final JToggleButton states = new JToggleButton("States and provinces");
  final JToggleButton year = new JToggleButton("A year in history");
  final JComboBox<BaseMaps.Year> years =
      new JComboBox<>(BaseMaps.YEARS.toArray(BaseMaps.Year[]::new));
  // a year is loaded a moment after the last one chosen, not each one passed with the keys
  private final Timer yearPause = new Timer(300, e -> chooseYear());
  // the base map of the net chosen last and its regions, loading, loaded or not loaded; kept
  // while today's countries are chosen, so going back to it loads nothing again; tests wait for it
  private Optional<BaseMaps.Source> netSource = Optional.empty();
  CompletableFuture<List<GeoData.Country>> netBorders = new CompletableFuture<>();
  final JButton tryAgain = new JButton("Try again");
  // borders from a file of one's own, a GeoJSON or an SVG, eg of historic counties (#118)
  final JToggleButton ownFile = new JToggleButton("A file…");
  // asks for that file; tests give theirs
  Supplier<Optional<Path>> chooseBaseMap =
      () ->
          MapMakerWindow.chooseFileToOpen(
              this,
              "Choose a GeoJSON or SVG file",
              Path.of(System.getProperty("user.home")),
              "geojson",
              "json",
              "svg");
  // where that file is read; tests read it at once
  Executor readFileIn = Thread::startVirtualThread;
  // the file chosen last, reading, read or not read, and its regions by the names chosen
  private Optional<Path> baseMapFile = Optional.empty();
  private CompletableFuture<GeoData.FileRead> fileRead = new CompletableFuture<>();
  private CompletableFuture<List<GeoData.Country>> fileBorders = new CompletableFuture<>();
  private final JLabel fileName = Theme.newSecondaryLabel("No file chosen");
  final JButton chooseAnother = new JButton("Choose…");
  final JComboBox<String> namesFrom = new JComboBox<>();
  // while the file's name properties are listed, which is no choice of one
  private boolean listingNames;
  private final List<JToggleButton> areaButtons = new ArrayList<>();
  private final JPanel baseMapCard = new JPanel();
  private final BaseMapPreview baseMapPreview = new BaseMapPreview();
  final JLabel baseMapLine = Theme.newSecondaryLabel(" ");
  private transient @Nullable BufferedImage picture;
  // what was found in the picture, shown before Create and taken by it
  private transient @Nullable DetectedMap found;
  private boolean busy;
  // counts the pictures asked for: only the read of the latest is taken, none after Remove
  private int reads;
  private int step;

  /** The wizard's content; a new map goes into the location, which Change… can change. */
  NewMapWizard(final Path location, final Consumer<NewMap> created) {
    this(Kind.NEW, location, created);
  }

  /** Draw a map's wizard: its second step chooses a blank sheet, a grid or a picture. */
  static NewMapWizard toDraw(final Path location, final Consumer<NewMap> created) {
    return new NewMapWizard(Kind.DRAW, location, created);
  }

  /** The tutorial's wizard: a name, then its empty sheet with the template to paint after. */
  static NewMapWizard forTutorial(final Path location, final Consumer<NewMap> created) {
    return new NewMapWizard(Kind.TUTORIAL, location, created);
  }

  private NewMapWizard(
      final Kind kind, final Path location, final Consumer<NewMap> created) {
    super(new BorderLayout(0, Theme.GAP_L));
    this.kind = kind;
    this.stepNames = kind.steps;
    this.stepLabels = stepNames.stream().map(JLabel::new).toList();
    this.created = created;
    this.mapsFolder = location;
    this.location = location;
    countries =
        drawing()
            ? CompletableFuture.supplyAsync(GeoData::builtIn)
            : CompletableFuture.completedFuture(List.of());
    steps.add(newNameStep(), stepNames.get(0));
    if (kind != Kind.TUTORIAL) {
      steps.add(drawing() ? newStartStep() : newPictureStep(), stepNames.get(1));
    }
    if (kind == Kind.NEW) {
      steps.add(newNationsStep(), stepNames.get(2));
    }
    final JPanel stepBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    for (final JLabel label : stepLabels) {
      if (stepBar.getComponentCount() > 0) {
        final JLabel between = new JLabel("›");
        between.setForeground(Theme.getSecondaryTextColor());
        spaced(stepBar, between);
      }
      spaced(stepBar, label);
    }
    cancel.addActionListener(e -> window().ifPresent(Window::dispose));
    back.addActionListener(e -> showStep(step - 1));
    // no picture: the map gets one later, in Territories
    skip.addActionListener(e -> showStep(step + 1));
    next.addActionListener(e -> next());
    Theme.setPrimaryButtonStyle(next);
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.GAP_S, 0));
    buttons.add(cancel);
    buttons.add(back);
    buttons.add(skip);
    buttons.add(next);
    progress.setIndeterminate(true);
    progress.setPreferredSize(new Dimension(120, progress.getPreferredSize().height));
    progress.setVisible(false);
    final JPanel working =
        spaced(new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)), progress, status);
    final JPanel footer = new JPanel(new BorderLayout(Theme.GAP_M, 0));
    footer.setBorder(Theme.newFooterBorder());
    footer.add(working, BorderLayout.CENTER);
    footer.add(buttons, BorderLayout.EAST);
    final JPanel body = new JPanel(new BorderLayout(0, Theme.GAP_XL));
    body.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_L, Theme.GAP_XL, 0, Theme.GAP_XL));
    body.add(stepBar, BorderLayout.NORTH);
    body.add(steps, BorderLayout.CENTER);
    add(body, BorderLayout.CENTER);
    add(footer, BorderLayout.SOUTH);
    showStep(0);
  }

  /** Shows the wizard; once the map is made, hands it on. */
  static void show(final Frame owner, final Consumer<NewMap> created) {
    show(owner, "New map", NewMapWizard::new, created);
  }

  /** Shows Draw a map's wizard; once the map is made, hands it on. */
  static void showToDraw(final Frame owner, final Consumer<NewMap> created) {
    show(owner, "Draw a map", NewMapWizard::toDraw, created);
  }

  /** Shows the tutorial's wizard, a free name typed in; once the map is made, hands it on. */
  static void showTutorial(final Frame owner, final Consumer<NewMap> created) {
    show(
        owner,
        Tutorial.MENU_TITLE,
        (location, made) -> {
          final NewMapWizard wizard = forTutorial(location, made);
          wizard.name.setText(Tutorial.freeName(location));
          return wizard;
        },
        created);
  }

  private static void show(
      final Frame owner,
      final String title,
      final BiFunction<Path, Consumer<NewMap>, NewMapWizard> wizards,
      final Consumer<NewMap> created) {
    final JDialog dialog = new JDialog(owner, title, true);
    final NewMapWizard wizard =
        wizards.apply(
            ClientFileSystemHelper.getUserMapsFolder(),
            made -> {
              dialog.dispose();
              created.accept(made);
            });
    dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    dialog.setContentPane(wizard);
    dialog.getRootPane().setDefaultButton(wizard.next);
    dialog.setMinimumSize(new Dimension(560, 480));
    dialog.setSize(wizard.drawing() ? DRAW_DIALOG : new Dimension(640, 560));
    dialog.setLocationRelativeTo(owner);
    dialog.setVisible(true);
  }

  // a year chosen just before the dialog closed is not loaded after it
  @Override
  public void removeNotify() {
    yearPause.stop();
    super.removeNotify();
  }

  private boolean drawing() {
    return kind == Kind.DRAW;
  }

  private boolean tutorial() {
    return kind == Kind.TUTORIAL;
  }

  private Optional<JDialog> window() {
    return Optional.ofNullable(SwingUtilities.getWindowAncestor(this))
        .filter(JDialog.class::isInstance)
        .map(JDialog.class::cast);
  }

  private JComponent newNameStep() {
    name.setPreferredSize(new Dimension(NAME_WIDTH, name.getPreferredSize().height));
    OnTyping.attach(name, this::checkName);
    final JButton change = new JButton("Change…");
    change.addActionListener(e -> changeLocation());
    locationLabel.setForeground(Theme.getSecondaryTextColor());
    final JPanel saved =
        spaced(
            new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)),
            new JLabel("Saved in"),
            locationLabel,
            change);
    showLocation();
    return newPage(
        "What is your map called?", name, nameError, gap(Theme.GAP_M), saved, locationNote);
  }

  private void changeLocation() {
    MapMakerWindow.chooseFolder(this, "Where should the new map go?", location)
        .ifPresent(
            chosen -> {
              location = chosen;
              showLocation();
              checkName();
            });
  }

  private void showLocation() {
    locationLabel.setText(
        SearchList.cutMiddle(
            location.toString(), locationLabel.getFontMetrics(locationLabel.getFont()), 360));
    locationLabel.setToolTipText(location.toString());
    locationNote.setText(
        location.equals(mapsFolder)
            ? "TripleA lists the maps in this folder."
            : "TripleA lists only the maps in its maps folder: move the map there to play it.");
  }

  /** A taken name or one without letters shows below the field; Next waits for a good name. */
  private void checkName() {
    nameError.setProblem(
        name.getText().isBlank()
            ? Optional.empty()
            : MapFolder.whyNoNewMap(location, name.getText()));
    updateButtons();
  }

  private JComponent newPictureStep() {
    preparePictureZone();
    return newPage(
        "Add a picture of your map",
        newNote(
            "A suitable picture: every territory closed in by dark lines, land in any color, seas"
                + " in blue. The editor finds the territories, sea zones and their neighbours."),
        zone,
        pictureRow,
        skipNote);
  }

  /** The drop zone and the line below it with the picture's name, of both wizards. */
  private void preparePictureZone() {
    final JButton choose = new JButton("Choose picture…");
    choose.addActionListener(e -> choosePicture());
    final JPanel ask = new JPanel(new FlowLayout(FlowLayout.CENTER, Theme.GAP_S, 0));
    ask.setOpaque(false);
    ask.add(new JLabel("Drop a PNG, JPG or GIF here, or"));
    ask.add(choose);
    final JLabel glyph = new JLabel("For example:", new ImageIcon(example()), SwingConstants.LEFT);
    glyph.setHorizontalTextPosition(SwingConstants.LEFT);
    glyph.setIconTextGap(Theme.GAP_M);
    glyph.setForeground(Theme.getSecondaryTextColor());
    final JPanel empty = new JPanel(new GridBagLayout());
    empty.setOpaque(false);
    final GridBagConstraints c = new GridBagConstraints();
    c.gridx = 0;
    c.insets = new Insets(0, 0, Theme.GAP_M, 0);
    empty.add(glyph, c);
    c.insets = new Insets(0, 0, 0, 0);
    empty.add(ask, c);
    zone.add(empty, "empty");
    zone.add(preview, "picture");
    zone.setPreferredSize(DROP_ZONE);
    zone.setMinimumSize(DROP_ZONE);
    zone.setBorder(
        BorderFactory.createDashedBorder(Theme.getSeparatorColor(), 1.5f, 6, 4, true));
    zone.setTransferHandler(newDropHandler());
    final JButton another = new JButton("Choose another…");
    Theme.setTertiaryButtonStyle(another);
    another.addActionListener(e -> choosePicture());
    final JButton remove = new JButton("Remove");
    Theme.setTertiaryButtonStyle(remove);
    remove.addActionListener(e -> removePicture());
    spaced(pictureRow, pictureLine, another, remove);
    pictureRow.setVisible(false);
  }

  /**
   * Draw a map's second step: a blank sheet of sea, a grid of land territories on one, both of a
   * size typed here, or a picture as New map takes it.
   */
  private JComponent newStartStep() {
    preparePictureZone();
    final ButtonGroup starts = new ButtonGroup();
    final JPanel choices = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    for (final JRadioButton start : List.of(blank, baseMap, grid, fromPicture)) {
      starts.add(start);
      start.addActionListener(e -> startPicked());
      spaced(choices, start);
    }
    for (final JTextField side : List.of(sheetWidth, sheetHeight)) {
      OnTyping.attach(side, () -> sideTyped(side));
    }
    keepShape.setSelectedIcon(MakerIcon.small(Glyph.LOCK));
    keepShape.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    // closed and open alike a bare icon, as Game options' lock
    keepShape.setContentAreaFilled(false);
    keepShape.setToolTipText("Keep the area's shape: a side typed sets the other");
    keepShape.getAccessibleContext().setAccessibleName("Keep the area's shape");
    keepShape.addActionListener(e -> sideTyped(sheetWidth));
    final JPanel size =
        spaced(
            new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)),
            labelFor("Width", sheetWidth),
            sheetWidth,
            labelFor("Height", sheetHeight),
            sheetHeight,
            Theme.newSecondaryLabel("pixels"),
            keepShape);
    final JPanel sheet = new JPanel();
    sheet.setLayout(new BoxLayout(sheet, BoxLayout.Y_AXIS));
    for (final JComponent part :
        List.of(
            size,
            sizeHint,
            widthError,
            heightError,
            sheetNote,
            (JComponent) Box.createVerticalStrut(Theme.GAP_S))) {
      sheet.add(alignedLeft(part));
    }
    sheet.add(alignedLeft(gridChoice.content()));
    sheet.add(alignedLeft(newBaseMapCard()));
    gridChoice.onChange(this::updateButtons);
    final JPanel fromFile = new JPanel();
    fromFile.setLayout(new BoxLayout(fromFile, BoxLayout.Y_AXIS));
    fromFile.add(alignedLeft(zone));
    fromFile.add(Box.createVerticalStrut(Theme.GAP_S));
    fromFile.add(alignedLeft(pictureRow));
    startCard.add(sheet, "sheet");
    startCard.add(fromFile, "picture");
    showStart();
    return newPage("How do you want to start?", choices, startNote, startCard);
  }

  /**
   * Where the base map's borders come from, its areas as buttons, a preview of their countries
   * and what Create brings.
   */
  private JComponent newBaseMapCard() {
    // borders and area alike: a heading over a row of equal buttons, one of them chosen
    final ButtonGroup sources = new ButtonGroup();
    final JPanel borders = new JPanel(new GridLayout(1, 0, Theme.GAP_XS, 0));
    for (final JToggleButton each : List.of(today, states, year, ownFile)) {
      Theme.setChoiceStyle(each);
      sources.add(each);
      each.addActionListener(e -> useBorders());
      borders.add(each);
    }
    years.setSelectedItem(new BaseMaps.Year("1914"));
    years.getAccessibleContext().setAccessibleName("Year");
    yearPause.setRepeats(false);
    years.addActionListener(e -> yearChosen());
    // the year only with its borders, on a short line of its own, so no row runs off the page
    final JPanel yearRow =
        spaced(
            new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)), labelFor("Year", years), years);
    yearRow.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_XS, 0, 0, 0));
    yearRow.setVisible(year.isSelected());
    year.addItemListener(e -> yearRow.setVisible(year.isSelected()));
    Theme.setTertiaryButtonStyle(chooseAnother);
    chooseAnother.addActionListener(
        e -> {
          // not after Cancel: it would suggest a size over the one typed
          if (chooseFile()) {
            inArea = List.of();
            showStart();
          }
        });
    namesFrom.setToolTipText("What in the file holds each shape's name");
    namesFrom.setEnabled(false);
    namesFrom.addActionListener(e -> namesChosen());
    // in the year's place, as only one of the two shows
    final JPanel fileRow =
        spaced(
            new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)),
            fileName,
            chooseAnother,
            labelFor("Names from", namesFrom),
            namesFrom);
    fileRow.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_XS, 0, 0, 0));
    fileRow.setVisible(false);
    ownFile.addItemListener(e -> fileRow.setVisible(ownFile.isSelected()));
    tryAgain.setVisible(false);
    Theme.setTertiaryButtonStyle(tryAgain);
    tryAgain.addActionListener(e -> useBorders());
    final ButtonGroup areas = new ButtonGroup();
    final List<JToggleButton> presets = areaButtons;
    for (final GeoData.Preset each : GeoData.Preset.values()) {
      final JToggleButton button = new JToggleButton(each.title, each == area);
      Theme.setChoiceStyle(button);
      areas.add(button);
      button.addActionListener(e -> useArea(each));
      presets.add(button);
    }
    // in even rows, five where they fit the preview's least width, else four, so every area
    // shows whole, also at a larger font
    final int widest =
        presets.stream().mapToInt(b -> b.getPreferredSize().width).max().orElse(0);
    final JPanel buttons =
        new JPanel(
            new GridLayout(
                0,
                5 * widest + 4 * Theme.GAP_XS <= BaseMapPreview.LEAST_WIDE ? 5 : 4,
                Theme.GAP_XS,
                Theme.GAP_XS));
    presets.forEach(buttons::add);
    baseMapCard.setLayout(new BoxLayout(baseMapCard, BoxLayout.Y_AXIS));
    baseMapCard.add(
        alignedLeft(
            Help.with(
                Theme.newSectionLabel("Borders"),
                "Today's countries come with the editor. Its states and provinces (Natural"
                    + " Earth, about 41 MB) and the world in a year of history"
                    + " (historical-basemaps, GPL 3, 1 to 4 MB a year) are loaded from the net"
                    + " when you choose them and kept in the editor's folder Base maps. A year's"
                    + " borders are approximate: check them, and name historical-basemaps in the"
                    + " notes of a map you make from one. A file of your own is a GeoJSON or an"
                    + " SVG whose filled shapes are the regions, eg a map of historic counties"
                    + " from Wikimedia Commons: an SVG fills the sheet whole, and its licence"
                    + " says how to name it in the map's notes.")));
    baseMapCard.add(Box.createVerticalStrut(Theme.GAP_XS));
    baseMapCard.add(alignedLeft(borders));
    baseMapCard.add(alignedLeft(yearRow));
    baseMapCard.add(alignedLeft(fileRow));
    baseMapCard.add(Box.createVerticalStrut(Theme.GAP_S));
    baseMapCard.add(alignedLeft(Theme.newSectionLabel("Area")));
    baseMapCard.add(Box.createVerticalStrut(Theme.GAP_XS));
    baseMapCard.add(alignedLeft(buttons));
    baseMapCard.add(Box.createVerticalStrut(Theme.GAP_S));
    baseMapCard.add(alignedLeft(baseMapPreview));
    baseMapCard.add(Box.createVerticalStrut(Theme.GAP_XS));
    final JPanel lineRow =
        spaced(new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0)), baseMapLine, tryAgain);
    // as high with Try again as without, so the page does not jump when it shows
    lineRow.add(Box.createVerticalStrut(tryAgain.getPreferredSize().height));
    baseMapCard.add(alignedLeft(lineRow));
    return baseMapCard;
  }

  /**
   * A year chosen is the borders chosen, a moment after the last one, so not every year passed
   * with the arrow keys is loaded; Create waits meanwhile.
   */
  private void yearChosen() {
    if (year.isSelected() && netSource.equals(Optional.of(yearSource()))) {
      yearPause.stop();
    } else {
      yearPause.restart();
    }
    updateButtons();
  }

  // a year chosen just before another start is not loaded for it
  private void chooseYear() {
    if (!baseMap.isSelected()) {
      return;
    }
    year.setSelected(true);
    useBorders();
  }

  private BaseMaps.Source yearSource() {
    return ((BaseMaps.Year) years.getSelectedItem()).source();
  }

  /**
   * The borders chosen: today's countries, or a base map of the net, loaded in the background
   * (from the editor's folder once kept) unless it is loaded or loading already; Try again loads
   * one that was not loaded again.
   */
  private void useBorders() {
    yearPause.stop();
    if (ownFile.isSelected()) {
      if (baseMapFile.isEmpty() || fileBorders.isCompletedExceptionally()) {
        chooseFile();
      }
    } else if (!today.isSelected()) {
      final BaseMaps.Source wanted = states.isSelected() ? BaseMaps.STATES : yearSource();
      if (!netSource.equals(Optional.of(wanted)) || netBorders.isCompletedExceptionally()) {
        final BaseMaps from = baseMaps;
        netSource = Optional.of(wanted);
        netBorders =
            CompletableFuture.supplyAsync(
                () -> {
                  try {
                    return from.load(wanted);
                  } catch (final IOException e) {
                    throw new CompletionException(e);
                  }
                },
                Thread::startVirtualThread);
      }
    }
    inArea = List.of();
    showStart();
  }

  /**
   * A GeoJSON or SVG file asked for and read in the background, refused when Java's memory has no
   * room for it; its regions named by the property guessed, the others offered in Names from. None
   * chosen, the file before stays.
   *
   * @return whether one was chosen
   */
  private boolean chooseFile() {
    final Optional<Path> chosen = chooseBaseMap.get();
    if (chosen.isEmpty()) {
      return false;
    }
    final Path file = chosen.get();
    final long free = freeMemory.getAsLong();
    final CompletableFuture<GeoData.FileRead> reading =
        CompletableFuture.supplyAsync(
            () -> {
              try {
                return GeoData.read(file, free);
              } catch (final IOException e) {
                throw new CompletionException(e);
              }
            },
            readFileIn);
    baseMapFile = chosen;
    fileRead = reading;
    fileBorders =
        reading.thenApply(read -> GeoData.countries(read.features(), read.nameKey().orElse("")));
    fileName.setText(GeoData.plain(file.getFileName().toString()));
    namesFrom.setEnabled(false);
    reading.thenAccept(
        read ->
            SwingUtilities.invokeLater(
                () -> {
                  // not the names of a file another was chosen after
                  if (fileRead == reading) {
                    listingNames = true;
                    namesFrom.removeAllItems();
                    read.nameKeys().forEach(namesFrom::addItem);
                    read.nameKey().ifPresent(namesFrom::setSelectedItem);
                    listingNames = false;
                    namesFrom.setEnabled(true);
                  }
                }));
    return true;
  }

  // other names for the file's shapes group them anew: shapes of one name are one region
  private void namesChosen() {
    if (listingNames || namesFrom.getSelectedItem() == null) {
      return;
    }
    fileBorders =
        CompletableFuture.completedFuture(
            GeoData.countries(fileRead.join().features(), (String) namesFrom.getSelectedItem()));
    if (ownFile.isSelected()) {
      inArea = List.of();
      showStart();
    }
  }

  // the year whose countries are listed, not one chosen since and still waiting to load
  private Optional<BaseMaps.Year> yearShown() {
    return BaseMaps.YEARS.stream()
        .filter(y -> year.isSelected() && netSource.equals(Optional.of(y.source())))
        .findFirst();
  }

  // the regions of the borders chosen, read or loading
  private CompletableFuture<List<GeoData.Country>> borders() {
    return today.isSelected() ? countries : ownFile.isSelected() ? fileBorders : netBorders;
  }

  /**
   * The base map's area: its countries found, the sheet suggested for them in the area's shape.
   * While the borders are still read or loaded, it says so and follows once they are, unless
   * other borders were chosen meanwhile; not loaded, it says why, with Try again.
   */
  void useArea(final GeoData.Preset chosen) {
    area = chosen;
    final CompletableFuture<List<GeoData.Country>> waited = borders();
    // asked once: a load that ends between two looks would leave "Loading…" for good
    final boolean done = waited.isDone();
    final boolean notLoaded = done && waited.isCompletedExceptionally();
    // a file is chosen again with its own button
    tryAgain.setVisible(!today.isSelected() && !ownFile.isSelected() && notLoaded);
    areaButtons.forEach(button -> button.setEnabled(flat().isEmpty()));
    if (!done || notLoaded) {
      inArea = List.of();
      // short, so Try again fits beside it
      baseMapLine.setText(waitingLine(waited));
      // nothing to wait for either while no file is chosen
      if (done || ownFile.isSelected() && baseMapFile.isEmpty()) {
        updateButtons();
        return;
      }
      // once read or failed, the line follows the borders chosen by then
      waited.whenComplete(
          (read, failed) ->
              SwingUtilities.invokeLater(
                  () -> {
                    if (baseMap.isSelected() && !inAreaOf(area)) {
                      useArea(area);
                    }
                  }));
      updateButtons();
      return;
    }
    inArea = GeoData.in(waited.join(), extent());
    // none of a file's regions in the area: no sheet for nothing over the size typed
    if (!(ownFile.isSelected() && inArea.isEmpty())) {
      suggestSheet(inArea.size(), shape());
    }
    showBaseMap();
  }

  /**
   * A sheet with room for the territories, about {@value #TERRITORY_SIDE} px a side each, in this
   * shape (width over height), said below the fields; a suggestion to change as one likes.
   */
  private void suggestSheet(final int territories, final double shape) {
    suggestSheet(territories, suggestedSheet(territories, shape));
  }

  private void suggestSheet(final int territories, final Dimension suggested) {
    following = true;
    try {
      sheetWidth.setText(String.valueOf(suggested.width));
      sheetHeight.setText(String.valueOf(suggested.height));
    } finally {
      following = false;
    }
    checkSheet();
    sizeHint.setText(
        noteHtml(
            "Suggested for "
                + SearchList.count(territories, territories, "territory", "territories")
                + ": about "
                + TERRITORY_SIDE
                + " × "
                + TERRITORY_SIDE
                + " px each, room for 3 × 3 units."));
  }

  // a map maker's rule of thumb (#102): 3 x 3 units of about 48 px, rounded up
  static final int TERRITORY_SIDE = 200;

  /**
   * About {@value #TERRITORY_SIDE} × {@value #TERRITORY_SIDE} px for each territory, in the shape,
   * within a side's limits and no bigger than a sheet allowed whatever the memory.
   */
  static Dimension suggestedSheet(final int territories, final double shape) {
    final Point2D.Double sides = sides(territories, shape);
    return new Dimension(roundedDown(sides.x), roundedDown(sides.y));
  }

  /**
   * Like {@link #suggestedSheet} with sides of whole {@value #TERRITORY_SIDE} px cells, so a grid
   * of squares counted on it gives the same count and, suggested again, the same sheet.
   */
  static Dimension suggestedGrid(final int cells, final double shape) {
    final Point2D.Double sides = sides(cells, shape);
    final Dimension sheet =
        new Dimension(
            (int) Math.max(1, Math.round(sides.x / TERRITORY_SIDE)) * TERRITORY_SIDE,
            (int) Math.max(1, Math.round(sides.y / TERRITORY_SIDE)) * TERRITORY_SIDE);
    // rounded up past the allowed: down instead
    return (double) sheet.width * sheet.height > MapFiles.HELD_PICTURE_FLOOR
            || Math.max(sheet.width, sheet.height) > SHEET_MAX
        ? suggestedSheet(cells, shape)
        : sheet;
  }

  // the sheet's width and height for the territories in the shape, not yet rounded
  private static Point2D.Double sides(final int territories, final double shape) {
    final double area =
        Math.min(
            (double) territories * TERRITORY_SIDE * TERRITORY_SIDE, MapFiles.HELD_PICTURE_FLOOR);
    final double width = Math.sqrt(area * shape);
    final double height = width / shape;
    // a side past the most: both smaller, the shape kept
    final double scale = Math.min(1, SHEET_MAX / Math.max(width, height));
    return new Point2D.Double(width * scale, height * scale);
  }

  // down, so the area stays within the allowed
  private static int roundedDown(final double pixels) {
    return Math.clamp((long) (pixels / ROUNDED) * ROUNDED, SHEET_MIN, SHEET_MAX);
  }

  /**
   * A side typed: with the base map's shape kept, the other follows it, rounded to {@value
   * #ROUNDED} px; then the sheet is checked.
   */
  private void sideTyped(final JTextField typed) {
    if (!following && baseMap.isSelected() && keepShape.isSelected()) {
      final boolean wide = typed == sheetWidth;
      side(typed)
          .ifPresent(
              pixels -> {
                final double other = wide ? pixels / shape() : pixels * shape();
                following = true;
                try {
                  (wide ? sheetHeight : sheetWidth)
                      .setText(String.valueOf(rounded((int) Math.round(other))));
                } finally {
                  following = false;
                }
              });
    }
    checkSheet();
  }

  // whether the countries listed are those of the area, so a late read does not redo them
  private boolean inAreaOf(final GeoData.Preset preset) {
    return preset == area && !inArea.isEmpty();
  }

  // what the line says while the borders are read or loaded, or why they were not
  private String waitingLine(final CompletableFuture<List<GeoData.Country>> waited) {
    if (ownFile.isSelected()) {
      return baseMapFile.isEmpty()
          ? "Choose a GeoJSON or SVG file."
          : waited.isCompletedExceptionally()
              ? "Not read: " + readError(waited)
              : "Reading " + fileName.getText() + "…";
    }
    final Optional<BaseMaps.Source> net = netSource.filter(s -> !today.isSelected());
    if (waited.isCompletedExceptionally()) {
      return net.isPresent()
          ? "Not loaded: " + readError(waited)
          : "The built-in countries did not read: " + readError(waited);
    }
    return net.map(
            s ->
                baseMaps.isKept(s)
                    ? "Reading " + s.title() + "…"
                    : "Loading " + s.title() + " (" + s.size() + ")…")
        .orElse("Reading the countries…");
  }

  // why the borders did not read, eg out of memory or no net
  private static String readError(final CompletableFuture<List<GeoData.Country>> failed) {
    try {
      failed.join();
      return "";
    } catch (final CompletionException e) {
      final Throwable cause = Optional.ofNullable(e.getCause()).orElse(e);
      return Optional.ofNullable(cause.getMessage()).orElse(cause.getClass().getSimpleName());
    }
  }

  private static final int ROUNDED = 50;

  private static int rounded(final int pixels) {
    return Math.clamp(Math.round(pixels / (float) ROUNDED) * ROUNDED, SHEET_MIN, SHEET_MAX);
  }

  // the area's width over its height as its projection draws it
  private double shape() {
    final GeoData.Extent extent = extent();
    return Math.toRadians(extent.east() - extent.west())
        / (projection().y(extent.north()) - projection().y(extent.south()));
  }

  // the area around a flat drawing, while an SVG file gives the borders: it is fitted whole
  private Optional<GeoData.Extent> flat() {
    return ownFile.isSelected() && fileRead.isDone() && !fileRead.isCompletedExceptionally()
        ? fileRead.join().flat()
        : Optional.empty();
  }

  private GeoData.Extent extent() {
    return flat().orElse(area.extent);
  }

  // a flat drawing goes onto the sheet as it is
  private GeoData.Projection projection() {
    return flat().isPresent() ? GeoData.Projection.EQUIRECTANGULAR : area.projection;
  }

  /**
   * The base map's line: how many countries come and, when the sheet's shape is far from the
   * area's, where the sea fills the rest; the preview drawn again.
   */
  private void showBaseMap() {
    if (!borders().isDone() || borders().isCompletedExceptionally()) {
      return;
    }
    final double sheet = sheetSize().map(d -> d.width / (double) d.height).orElse(shape());
    final double ratio = sheet / shape();
    final int leftOut = flat().map(f -> fileRead.join().leftOut()).orElse(0);
    if (ownFile.isSelected() && inArea.isEmpty()) {
      baseMapLine.setText("None of the file's regions lies in this area: choose another.");
      baseMapPreview.repaint();
      updateButtons();
      return;
    }
    baseMapLine.setText(
        noteHtml(
            (states.isSelected() || ownFile.isSelected()
                    ? SearchList.count(inArea.size(), inArea.size(), "region", "regions")
                    : SearchList.count(inArea.size(), inArea.size(), "country", "countries")
                        + yearShown().map(y -> " of " + y).orElse(""))
                + " with their land, borders and names. Change them in Draw; Done makes them"
                + " territories."
                + (leftOut > 0
                    ? " Left out: "
                        + SearchList.count(leftOut, leftOut, "shape", "shapes")
                        + " (the background, no fill or not closed)."
                    : "")
                + (ratio > 1.15
                    ? " The sheet is wider than the area: sea on both sides."
                    : ratio < 1 / 1.15
                        ? " The sheet is taller than the area: sea above and below."
                        : "")));
    baseMapPreview.revalidate();
    baseMapPreview.repaint();
    updateButtons();
  }

  /** The base map's countries in the sheet's shape, as Create brings them. */
  private final class BaseMapPreview extends JComponent {
    @Serial private static final long serialVersionUID = 1L;
    private static final int MOST_WIDE = 600;
    private static final int MOST_HIGH = 300;
    private static final int LEAST_WIDE = MOST_WIDE - 40;
    private static final int LEAST_HIGH = MOST_HIGH - 110;

    @Override
    public Dimension getPreferredSize() {
      return sheetIn(new Dimension(MOST_WIDE, MOST_HIGH));
    }

    @Override
    public Dimension getMaximumSize() {
      return getPreferredSize();
    }

    // the start step's page is taller than the dialog, so its layout gives each part its least
    // size: low enough that the page, with the year's row, fits the dialog and the line below
    // stays in view (#112), and still the card's width at most
    @Override
    public Dimension getMinimumSize() {
      return sheetIn(new Dimension(LEAST_WIDE, LEAST_HIGH));
    }

    /** The whole sheet, the area fitted into it as Create makes it, in the room it has. */
    @Override
    protected void paintComponent(final java.awt.Graphics graphics) {
      final Dimension sheet = sheetIn(getSize());
      GeoDialog.paintCountries(
          graphics,
          sheet,
          inArea,
          Optional.of(GeoData.Fit.of(extent(), projection(), sheet)),
          name -> false);
    }

    // the sheet's shape as big as fits into the room
    private Dimension sheetIn(final Dimension room) {
      final Dimension sheet = sheetSize().orElse(new Dimension(1600, 1000));
      final double scale =
          Math.min(room.width / (double) sheet.width, room.height / (double) sheet.height);
      return new Dimension(
          Math.max(1, (int) (sheet.width * scale)), Math.max(1, (int) (sheet.height * scale)));
    }
  }

  /** The base map's countries for Draw: all in the area, fitted into the sheet. */
  private GeoData.Request baseMapRequest(final Dimension sheet) {
    return new GeoData.Request(
        inArea,
        GeoData.Fit.of(extent(), projection(), sheet),
        Set.of(GeoData.Part.LAND, GeoData.Part.TERRITORIES),
        // only a file's borders are laid onto each other's lines, as A base map… does
        ownFile.isSelected() ? GeoData.Source.FILE : GeoData.Source.BUILT_IN,
        // a flat drawing's sheet is no part of the world: no seas to name
        flat().isPresent() ? Optional.empty() : Optional.of(baseMaps));
  }

  private static JLabel labelFor(final String text, final JComponent field) {
    final JLabel label = new JLabel(text);
    label.setLabelFor(field);
    return label;
  }

  private static JComponent alignedLeft(final JComponent part) {
    part.setAlignmentX(LEFT_ALIGNMENT);
    return part;
  }

  /**
   * A start chosen; Base map again with a year in the box other than the one listed, eg chosen
   * just before another start, loads the year the box shows. Grid, newly chosen, suggests a sheet
   * for about as many cells as it has, {@value #TERRITORY_SIDE} px wide; chosen again it keeps
   * the size and cell width typed.
   */
  private void startPicked() {
    if (grid.isSelected() && !gridShown) {
      // a size not valid has no cells to count: no hint, not the base map's
      sizeHint.setText(" ");
      sheetSize()
          .ifPresent(
              sheet -> {
                final GridChoice.Request cells = gridChoice.request();
                final int count =
                    TerritoryGrid.shape(
                            sheet, cells.pattern(), cells.cellWidth(), GridChoice.MAX_CELLS)
                        .cells();
                suggestSheet(count, suggestedGrid(count, sheet.width / (double) sheet.height));
                gridChoice.setCellWidth(TERRITORY_SIDE);
              });
    }
    gridShown = grid.isSelected();
    if (baseMap.isSelected()
        && year.isSelected()
        && !netSource.equals(Optional.of(yearSource()))) {
      useBorders();
    } else {
      showStart();
    }
  }

  private void showStart() {
    startNote.setText(
        noteHtml(
            blank.isSelected()
                ? "All sea. Paint the land and draw the borders on it in Draw; a map to trace"
                    + " loads there as a reference picture."
                : baseMap.isSelected() && states.isSelected()
                    ? "Real states and provinces to change as you like: Natural Earth's, all in"
                        + " the area, fitted into the sheet."
                : baseMap.isSelected() && ownFile.isSelected()
                    ? "The regions of a file of your own to change as you like: a GeoJSON's in"
                        + " the area, an SVG's shapes all, fitted into the sheet."
                : baseMap.isSelected() && year.isSelected()
                    ? "A year's countries to change as you like: historical-basemaps', all in"
                        + " the area, fitted into the sheet."
                : baseMap.isSelected()
                    ? "Real countries to change as you like: Natural Earth's, all in the area,"
                        + " fitted into the sheet."
                : grid.isSelected()
                    ? "Land cut into cells by lines, each named by row and column, A1, A2, B1;"
                        + " Done makes them territories. Draw on it or add sea zones after."
                    : "A picture of your map: territories closed in by dark lines, seas in blue."
                        + " The editor finds them. Only to trace? Start with a blank sheet and"
                        + " load the picture in Draw as a reference."));
    startCards.show(startCard, fromPicture.isSelected() ? "picture" : "sheet");
    gridChoice.content().setVisible(grid.isSelected());
    baseMapCard.setVisible(baseMap.isSelected());
    keepShape.setVisible(baseMap.isSelected());
    sizeHint.setVisible(baseMap.isSelected() || grid.isSelected());
    if (baseMap.isSelected() && inArea.isEmpty()) {
      useArea(area);
    }
    // a base map's borders need more room than a blank sheet
    if (checkMemory(freeMemory.getAsLong())) {
      collectAndCheck.restart();
    }
    updateButtons();
  }

  /**
   * Width and height checked as typed; the grid counts its cells on the new size. A refusal or
   * warning is asked again after a garbage collection once typing pauses, not at every key.
   */
  private void checkSheet() {
    widthError.setProblem(sideProblem("Width", sheetWidth));
    if (checkMemory(freeMemory.getAsLong())) {
      collectAndCheck.restart();
    }
    sheetSize().ifPresent(gridChoice::resize);
    showBaseMap();
    updateButtons();
  }

  // whether the sheet is refused or warned about with this much memory free
  private boolean checkMemory(final long free) {
    // with a base map told here, before Create: else Draw would refuse its borders (#117)
    sheetTooBig =
        sheetSize()
            .flatMap(
                size ->
                    baseMap.isSelected()
                        ? MapFiles.whyNoRoomForBaseMap(size, free)
                        : MapFiles.whyNoRoomForSheet(size, free));
    // a sheet too big for the memory is said below the last field
    heightError.setProblem(sideProblem("Height", sheetHeight).or(() -> sheetTooBig));
    final Optional<String> doneMayFail =
        sheetSize()
            .filter(size -> sheetTooBig.isEmpty())
            .flatMap(
                size ->
                    MapFiles.whyNoRoomToFind(
                        new Rectangle(size), free, "Give the editor more memory to be safe."));
    sheetNote.setText(
        doneMayFail
            .map(why -> noteHtml("Done may run short of memory on a sheet this big. " + why))
            .orElse(" "));
    // a line only while it warns, so the base map's page fits the dialog
    sheetNote.setVisible(doneMayFail.isPresent());
    return sheetTooBig.isPresent() || doneMayFail.isPresent();
  }

  // garbage not collected yet counts as used: asked again once, after typing pauses
  private final Timer collectAndCheck =
      new Timer(
          500,
          e -> {
            System.gc();
            checkMemory(freeMemory.getAsLong());
            updateButtons();
          });

  {
    collectAndCheck.setRepeats(false);
  }

  private static Optional<String> sideProblem(final String side, final JTextField field) {
    return side(field).isPresent()
        ? Optional.empty()
        : Optional.of(side + ": " + SHEET_MIN + " to " + SHEET_MAX + " pixels");
  }

  private static Optional<Integer> side(final JTextField field) {
    try {
      return Optional.of(Integer.parseInt(field.getText().strip()))
          .filter(pixels -> pixels >= SHEET_MIN && pixels <= SHEET_MAX);
    } catch (final NumberFormatException e) {
      return Optional.empty();
    }
  }

  private Optional<Dimension> sheetSize() {
    return side(sheetWidth).flatMap(w -> side(sheetHeight).map(h -> new Dimension(w, h)));
  }

  /** Whether the start step has what Create needs: a picture, or a good size and grid. */
  private boolean startChosen() {
    return fromPicture.isSelected()
        ? picture != null
        : sheetSize().isPresent()
            && sheetTooBig.isEmpty()
            && (blank.isSelected()
                || baseMap.isSelected() && !inArea.isEmpty() && !yearPause.isRunning()
                || grid.isSelected() && gridChoice.isValid());
  }

  private TransferHandler newDropHandler() {
    return new TransferHandler() {
      @Serial private static final long serialVersionUID = 1L;

      @Override
      public boolean canImport(final TransferSupport support) {
        return !busy && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
      }

      @Override
      public boolean importData(final TransferSupport support) {
        if (!canImport(support)) {
          return false;
        }
        try {
          final List<?> files =
              (List<?>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
          final Optional<Path> dropped =
              files.stream()
                  .map(file -> ((File) file).toPath())
                  .filter(NewMapWizard::isPicture)
                  .findFirst();
          dropped.ifPresentOrElse(
              NewMapWizard.this::readPicture,
              () -> showStatus(Theme.Status.PROBLEM, "Drop a PNG, JPG or GIF"));
          return dropped.isPresent();
        } catch (final UnsupportedFlavorException | IOException e) {
          return false;
        }
      }
    };
  }

  private static boolean isPicture(final Path file) {
    final String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
    return PICTURE_ENDINGS.stream().anyMatch(ending -> fileName.endsWith("." + ending));
  }

  private JComponent newNationsStep() {
    OnTyping.attach(nations, this::countNations);
    countNations();
    return newPage(
        "Who plays on it?",
        newNote(
            "One nation per line. These three are a start: change them here or later in"
                + " Nations."),
        new JScrollPane(nations),
        nationCount);
  }

  private void countNations() {
    final int count = (int) nations.getText().lines().filter(line -> !line.isBlank()).count();
    nationCount.setText(SearchList.count(count, count, "nation", "nations"));
  }

  /**
   * A step's page: the question, then its parts in a column from the top, each as wide as it
   * wants (a part with no width of its own, like the nations, as wide as the page).
   */
  private static JPanel newPage(final String question, final JComponent... parts) {
    final JPanel page = new JPanel(new GridBagLayout());
    final GridBagConstraints c = new GridBagConstraints();
    c.gridx = 0;
    c.anchor = GridBagConstraints.NORTHWEST;
    c.weightx = 1;
    c.insets = new Insets(0, 0, Theme.GAP_M, 0);
    page.add(Theme.newTitle(question), c);
    for (final JComponent part : parts) {
      c.fill =
          part instanceof JScrollPane ? GridBagConstraints.HORIZONTAL : GridBagConstraints.NONE;
      c.insets = new Insets(0, 0, Theme.GAP_S, 0);
      page.add(part, c);
    }
    c.weighty = 1;
    page.add(new JPanel(), c);
    return page;
  }

  /** The parts in a row, a small gap between them but none before the first. */
  private static JPanel spaced(final JPanel row, final JComponent... parts) {
    for (final JComponent part : parts) {
      if (row.getComponentCount() > 0) {
        row.add(Box.createHorizontalStrut(Theme.GAP_S));
      }
      row.add(part);
    }
    return row;
  }

  private static JComponent gap(final int height) {
    final JPanel gap = new JPanel();
    gap.setPreferredSize(new Dimension(0, height));
    return gap;
  }

  private static JLabel newNote(final String text) {
    final JLabel note = new JLabel(noteHtml(text));
    note.setForeground(Theme.getSecondaryTextColor());
    return note;
  }

  // as wide as the drop zone: Swing's HTML draws a CSS px as 4/3 of a screen pixel
  private static String noteHtml(final String text) {
    return "<html><div style='width:"
        + Theme.htmlWidth(DROP_ZONE.width)
        + "'>"
        + SearchList.escape(text)
        + "</div></html>";
  }

  private void showStep(final int shown) {
    step = shown;
    cards.show(steps, stepNames.get(step));
    for (int i = 0; i < stepLabels.size(); i++) {
      final JLabel label = stepLabels.get(i);
      label.setText((i < step ? "✓ " : (i + 1) + "  ") + stepNames.get(i));
      label.putClientProperty(FlatClientProperties.STYLE_CLASS, i == step ? "semibold" : null);
      label.setForeground(
          i == step
              ? Theme.getAccentTextColor()
              : i < step ? Theme.getSuccessColor() : Theme.getSecondaryTextColor());
    }
    showStatus(Theme.Status.TODO, " ");
    updateButtons();
  }

  private void updateButtons() {
    final boolean last = step == stepNames.size() - 1;
    cancel.setVisible(step == 0);
    back.setVisible(step > 0);
    back.setEnabled(!busy);
    // a blank sheet is Draw a map's way without a picture
    skip.setVisible(step == 1 && picture == null && !drawing());
    skip.setEnabled(!busy);
    next.setText(last ? "Create map" : "Next");
    next.setEnabled(
        !busy
            && switch (step) {
              case 0 -> !name.getText().isBlank() && !nameError.hasProblem();
              case 1 -> drawing() ? startChosen() : picture != null;
              default -> true;
            });
    showWaiting();
  }

  /**
   * What Create waits for, eg a base map loading, said beside it with the progress bar and as its
   * tool tip, so a button that is off does not read as one that is missing.
   */
  private void showWaiting() {
    final Optional<String> waiting =
        step == 1 && drawing() && baseMap.isSelected() && !busy
            ? yearPause.isRunning()
                ? Optional.of("Waiting for the year chosen…")
                : Optional.of(borders())
                    // no file chosen: it waits for the map maker, as the line says
                    .filter(b -> !b.isDone() && !(ownFile.isSelected() && baseMapFile.isEmpty()))
                    .map(this::waitingLine)
            : Optional.empty();
    next.setToolTipText(waiting.map(w -> "Create map waits: " + w).orElse(null));
    if (waiting.isPresent() || waitingShown) {
      progress.setVisible(waiting.isPresent());
      showStatus(Theme.Status.TODO, waiting.orElse(" "));
      waitingShown = waiting.isPresent();
    }
  }

  private void next() {
    if (step < stepNames.size() - 1) {
      showStep(step + 1);
    } else {
      create();
    }
  }

  /** A tiny map as the editor reads it best: land closed in by dark lines, the sea blue. */
  private static BufferedImage example() {
    final BufferedImage image = new BufferedImage(96, 60, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(new Color(0x6FA8DC));
    g.fillRect(0, 0, 96, 60);
    final Polygon land =
        new Polygon(new int[] {10, 40, 84, 78, 46, 14}, new int[] {12, 6, 16, 46, 54, 40}, 6);
    g.setColor(MapCanvas.LAND);
    g.fill(land);
    g.setColor(new Color(0x202020));
    g.setStroke(new BasicStroke(2));
    g.draw(land);
    g.drawLine(40, 6, 46, 54);
    g.drawLine(43, 30, 81, 31);
    g.drawRect(0, 0, 95, 59);
    g.dispose();
    return image;
  }

  /** What was found in a picture, eg "Found 4 territories and 1 sea zone", or why nothing. */
  static String foundLine(final DetectedMap found) {
    final int seas = (int) found.territories().stream().filter(DetectedTerritory::water).count();
    final int land = found.territories().size() - seas;
    // a picture without lines is one area
    return found.territories().size() < 2
        ? "No borders found: draw dark lines between the territories"
        : "Found "
            + SearchList.count(land, land, "territory", "territories")
            + " and "
            + SearchList.count(seas, seas, "sea zone", "sea zones");
  }

  private void showStatus(final Theme.Status kind, final String text) {
    status.setText(text);
    status.setForeground(kind.color());
  }

  private void choosePicture() {
    MapMakerWindow.chooseFileToOpen(
            this,
            "Choose the picture of your map",
            Path.of(System.getProperty("user.home")),
            PICTURE_ENDINGS.toArray(String[]::new))
        .ifPresent(this::readPicture);
  }

  // a big map's picture takes a moment to read and to search for territories; Next waits for it
  void readPicture(final Path file) {
    // by its size alone, before its pixels take the memory
    final Optional<String> tooBig =
        MapPicture.sizeOf(file)
            .flatMap(
                size ->
                    MapFiles.refusedAfterCollecting(
                        free -> MapFiles.whyNoRoomForSheet(size, free), freeMemory));
    if (tooBig.isPresent()) {
      removePicture();
      showStatus(Theme.Status.PROBLEM, tooBig.get());
      return;
    }
    final int request = startRead(file.getFileName().toString());
    new SwingWorker<ReadPicture, Void>() {
      @Override
      protected ReadPicture doInBackground() throws IOException {
        final BufferedImage read = MapPicture.read(file);
        final DetectedMap detected = MapPicture.detect(read);
        return new ReadPicture(read, detected, smaller(read, detected));
      }

      @Override
      protected void done() {
        try {
          finishRead(request, file.getFileName().toString(), get());
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          if (request == reads) {
            working(false);
            showStatus(
                Theme.Status.PROBLEM, "Could not read the picture: " + e.getCause().getMessage());
          }
        }
      }
    }.execute();
  }

  /** A picture is being read: the wizard waits for it; the number its result comes back with. */
  int startRead(final String fileName) {
    working(true);
    showStatus(Theme.Status.TODO, "Reading " + fileName + " and finding its territories…");
    return ++reads;
  }

  /**
   * Takes what was read, unless another picture was chosen or Remove pressed meanwhile: the read
   * of a big picture may end after that of a small one chosen later.
   */
  void finishRead(final int request, final String fileName, final ReadPicture read) {
    if (request != reads) {
      return;
    }
    working(false);
    showPicture(
        read.picture(),
        read.found(),
        read.preview(),
        fileName
            + " · "
            + read.picture().getWidth()
            + " × "
            + read.picture().getHeight()
            + " · "
            + foundLine(read.found()));
    showStatus(Theme.Status.TODO, " ");
  }

  /** No picture, also not the one still being read. */
  void removePicture() {
    reads++;
    working(false);
    showStatus(Theme.Status.TODO, " ");
    showPicture(null, null, null, "");
  }

  /**
   * The picture in the zone, the outlines found drawn over it, with its name, size and what was
   * found below it, or the empty zone again.
   */
  private void showPicture(
      @Nullable final BufferedImage shown,
      @Nullable final DetectedMap detected,
      @Nullable final BufferedImage small,
      final String description) {
    picture = shown;
    found = detected;
    preview.setIcon(small == null ? null : new ImageIcon(small));
    zoneCards.show(zone, shown == null ? "empty" : "picture");
    pictureLine.setText(description);
    pictureRow.setVisible(shown != null);
    skipNote.setVisible(shown == null);
    updateButtons();
  }

  /** A picture as read, what was found in it, and as the preview shows it. */
  record ReadPicture(BufferedImage picture, DetectedMap found, BufferedImage preview) {}

  // the whole picture inside the zone, never larger than it is, the outlines found over it
  static BufferedImage smaller(final BufferedImage picture, final DetectedMap detected) {
    final double scale =
        Math.min(
            1,
            Math.min(
                (DROP_ZONE.width - 8.0) / picture.getWidth(),
                (DROP_ZONE.height - 8.0) / picture.getHeight()));
    final int width = Math.max(1, (int) (picture.getWidth() * scale));
    final int height = Math.max(1, (int) (picture.getHeight() * scale));
    final BufferedImage small = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = small.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(picture, 0, 0, width, height, null);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(MapCanvas.MARKED);
    g.setStroke(new BasicStroke(1.5f));
    final AffineTransform toPreview = AffineTransform.getScaleInstance(scale, scale);
    detected.territories().stream()
        .flatMap(territory -> territory.outlines().stream())
        .forEach(outline -> g.draw(toPreview.createTransformedShape(outline)));
    g.dispose();
    return small;
  }

  private void working(final boolean now) {
    busy = now;
    setCursor(now ? Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR) : Cursor.getDefaultCursor());
    // the bar beside the status while a picture is read or the map is written
    progress.setVisible(now);
    updateButtons();
  }

  /** What Create makes from the steps as they are now; it may run on any thread. */
  Callable<NewMap> making() {
    final String mapName = name.getText().strip();
    final BufferedImage chosen = picture;
    final DetectedMap detected = found;
    final List<String> playing =
        kind == Kind.NEW ? nations.getText().lines().toList() : List.of();
    final Path folder = location;
    final Optional<Dimension> sheet =
        tutorial()
            ? Optional.of(Tutorial.SHEET)
            : drawing() && !fromPicture.isSelected() ? sheetSize() : Optional.empty();
    final Optional<GridChoice.Request> cells =
        grid.isSelected() ? Optional.of(gridChoice.request()) : Optional.empty();
    final Optional<GeoData.Request> countries =
        baseMap.isSelected() && drawing() ? sheet.map(this::baseMapRequest) : Optional.empty();
    final boolean forTutorial = tutorial();
    return () -> {
      if (sheet.isEmpty()) {
        return MapProject.newMap(mapName, chosen, detected, playing, folder);
      }
      final Start start =
          cells.map(c -> gridStart(sheet.get(), c)).orElseGet(() -> blankStart(sheet.get()));
      final NewMap made =
          MapProject.newMap(mapName, start.picture(), start.found(), playing, folder);
      if (!start.names().isEmpty()) {
        // saved with the map, so it opens without a change to save
        made.project().editFiles(f -> f.withNameHints(start.names()));
        made.project().save();
      }
      // the tutorial's template made here, in the background, as the countries take a moment
      return forTutorial
          ? Tutorial.withTemplate(made)
          : countries.map(made::withBaseMap).orElse(made);
    };
  }

  /** A sheet's picture, no territories on it, and the names for those Done will make. */
  record Start(BufferedImage picture, DetectedMap found, List<MapFiles.NameHint> names) {}

  /** All sea, no territories: the coasts and borders are drawn on it. */
  private static Start blankStart(final Dimension size) {
    return new Start(
        sheet(size, MapCanvas.SEA), new DetectedMap(size, List.of(), List.of()), List.of());
  }

  /**
   * Land cut into the grid's cells by lines in the picture, as Draw's Grid draws them ({@link
   * PointCells#grid}), and a name point in each cell, A1, A2, B1…, for Done; no territories yet, so
   * the map opens in drawing mode. A cell the sheet's edge cuts so small that Done would join it to
   * the one beside gets no name.
   */
  static Start gridStart(final Dimension size, final GridChoice.Request cells) {
    final BufferedImage picture = sheet(size, MapCanvas.LAND);
    final BufferedImage land = MapPicture.landOf(picture);
    PointCells.grid(land, cells.pattern(), cells.cellWidth(), Optional.empty())
        .drawInto(picture, new Point(), MapPicture.lineStyle(picture));
    // well over the least size PointCells joins, so no name lands in a joined cell
    final double least = 3.0 * MapPicture.minArea(picture);
    final List<MapFiles.NameHint> names =
        TerritoryGrid.grid(size, cells.pattern(), cells.cellWidth()).territories().stream()
            .filter(cell -> TerritoryGrid.area(cell.outlines().getFirst()) >= least)
            .map(cell -> new MapFiles.NameHint(cell.name(), cell.center(), MapPicture.Surface.LAND))
            .toList();
    return new Start(picture, new DetectedMap(size, List.of(), List.of()), names);
  }

  private static BufferedImage sheet(final Dimension size, final Color color) {
    final BufferedImage image =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(color);
    g.fillRect(0, 0, size.width, size.height);
    g.dispose();
    return image;
  }

  /** Makes and saves the map in the background, as finding territories and tiles takes a while. */
  private void create() {
    final Callable<NewMap> making = making();
    working(true);
    // the map is written whole or not at all: no closing halfway
    window()
        .ifPresent(dialog -> dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE));
    showStatus(Theme.Status.TODO, "Creating the map: writing its files…");
    new SwingWorker<NewMap, Void>() {
      @Override
      protected NewMap doInBackground() throws Exception {
        return making.call();
      }

      @Override
      protected void done() {
        window()
            .ifPresent(dialog -> dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE));
        // the buttons come back whatever happened, so the wizard is never stuck
        working(false);
        showStatus(Theme.Status.TODO, " ");
        try {
          created.accept(get());
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          log.info("Could not create the map {}", name.getText(), e.getCause());
          Dialogs.warn(
              NewMapWizard.this,
              "New map",
              "Could not create the map: " + e.getCause().getMessage());
        }
      }
    }.execute();
  }
}
