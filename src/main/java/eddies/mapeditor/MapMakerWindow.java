package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.SystemFileChooser;
import games.strategy.engine.ClientFileSystemHelper;
import games.strategy.triplea.EngineImageLoader;
import games.strategy.triplea.ui.mapdata.MapData;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.net.URI;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javax.annotation.Nullable;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JPopupMenu;
import javax.swing.JRadioButtonMenuItem;
import javax.swing.JSplitPane;
import javax.swing.KeyStroke;
import javax.swing.MenuSelectionManager;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.ToolTipManager;
import javax.swing.SwingWorker;
import javax.swing.WindowConstants;
import javax.swing.plaf.basic.BasicSplitPaneUI;
import lombok.extern.slf4j.Slf4j;
import org.triplea.game.client.HeadedGameRunner;
import org.triplea.map.data.elements.Game;
import org.triplea.swing.FileChooser;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MapChecks.Problem;
import eddies.mapeditor.MapProject.NewMap;
import eddies.mapeditor.MapProject.RedrawChoices;
import eddies.mapeditor.Theme.Status;

/**
 * The map maker: one window for all changes to a map. It opens on a {@link StartPage} to open a
 * map's folder, one of the maps opened last, or create one with {@link NewMapWizard} (name,
 * picture with its territories, nations); a new map is saved as a map folder at once. On the left
 * the tools by name in their groups ({@link Sidebar}); the chosen tool takes the rest, under its
 * title and "?": a tool that works on the map shows it left of its panel. At the top the map's
 * name (its menu), whether all is saved, its problems and the buttons for the whole map.
 */
@Slf4j
public final class MapMakerWindow extends JFrame {
  private static final String RELEASES_PAGE =
      "github.com/xXEddieXxx/eddies-map-editor/releases";

  @Serial private static final long serialVersionUID = 1L;

  // the same on every theme: the task bar is not the editor's
  private static final Color ICON_BLUE = new Color(0x2563EB);
  private static final int INSPECTOR_WIDTH = 340;
  private static final int INSPECTOR_MAX_WIDTH = 480;
  private static final int INSPECTOR_MIN_WIDTH = 300;
  // on a split whose divider the map maker dragged: its panel keeps that width
  private static final String DRAGGED_KEY = "eddies.draggedDivider";
  private static final int NAME_MIN_WIDTH = 160;
  private static final String SAVE = "Save";
  private static final String FINISH_DRAWING = "! Finish drawing first with Done: make territories";
  private static final String SAVE_TIP = "Writes the map's files (Ctrl+S)";

  /** How far Check is with the map as it is now. */
  enum Check {
    NOT_YET,
    RUNNING,
    DONE
  }

  /** The header's problems pill: its words and how it looks. */
  record Pill(String text, Status status) {}

  /** The header's one primary button. */
  enum Primary {
    SAVE,
    CHECK,
    PLAY
  }

  // nothing to save or leave until a map is opened or created; set here, before the Files view
  // below asks for its folder
  private transient MapProject project = MapProject.newEmpty();
  // a map's own game file, kept as .bak on the first save; a map made here has no older version
  private boolean openedFromFile;
  private transient @Nullable HomeEditor home;
  private transient @Nullable PublishEditor publish;
  private final transient Map<String, Editor> editors = new LinkedHashMap<>();
  // the place of the shared map in each tool that works on it
  private final transient Map<Editor, JPanel> mapSlots = new HashMap<>();
  private final JButton fileButton = new JButton("File ▾");
  // the map's name: a menu of its games when it has several, else plain text
  private final JButton mapButton = new JButton();
  private final JLabel mapName = new JLabel();
  private final JLabel mapSize = Theme.newSecondaryLabel("");
  private final JLabel saveState = new JLabel();
  private final JLabel checkState = Theme.newSecondaryLabel("");
  private final JButton pill = new JButton();
  private final JPanel workspace = new JPanel(new CardLayout());
  private final JButton saveButton =
      new JButton(SAVE, MakerIcon.small(Glyph.SAVE)) {
        @Serial private static final long serialVersionUID = 1L;

        // asked when the tool tip shows: the files are found by a save that writes nothing
        @Override
        public String getToolTipText(final MouseEvent event) {
          return saveToolTip(project);
        }
      };
  private final JButton playButton = new JButton("Play", MakerIcon.small(Glyph.PLAYTEST));
  // at the top right while a newer version is known; what a click on it offers
  private final JButton updateButton = new JButton();
  private Runnable onUpdate = () -> {};
  // what File > Look for a new version found last, shown beside it; "" before it was asked
  private String lookAnswer = "";
  private final JButton checkButton = new JButton("Check", MakerIcon.small(Glyph.VALIDATE));
  private final JButton undoButton =
      Theme.newIconButton(Glyph.UNDO, "Undo (Ctrl+Z)", this::undo);
  private final JButton redoButton =
      Theme.newIconButton(Glyph.REDO, "Redo (Ctrl+Y)", this::redo);
  private transient @Nullable MapView map;
  private transient @Nullable TerritoriesEditor territories;
  private transient @Nullable Sidebar sidebar;
  // the sidebar of every tool, shown when drawing mode ends
  private transient @Nullable Sidebar allTools;
  // the full sidebar's groups, which drawing mode shows greyed as what comes after Done
  private transient List<Sidebar.Group> toolGroups = List.of();
  // Draw, only while a new map is drawn (drawing mode), which ends with its territories made
  private transient Optional<DrawEditor> drawing = Optional.empty();
  // the tutorial's card over the map, while its map is open and it was not quit
  private transient Optional<Tutorial> tutorial = Optional.empty();
  // the bytes Java may still take, asked before territories are looked for; tests give their own
  transient LongSupplier freeMemory = MapFiles::freeMemory;
  // off while its Make territories runs, so it runs once
  private final JButton doneButton = newDoneButton();
  // beside the map's name while it is drawn
  private final JLabel drawingChip = Theme.newChip("Drawing");
  private final JPanel header = new JPanel(new BorderLayout(Theme.GAP_L, 0));
  // the game's name after the map's, when the map has more than one
  private transient Optional<String> gameName = Optional.empty();
  private Check check = Check.NOT_YET;
  // one for the window, so the maps added to copy from and the open file stay across reloads
  private final transient FilesEditor files =
      new FilesEditor(() -> project, this::mayWriteMapFile, this::reloadFromFiles, this::showTool);
  private boolean mapShown;
  // a file saved in Files does not read: the map in memory is older than its files
  private boolean filesAhead;
  // Play's check of the saved game is running
  private boolean playChecking;
  // whether Play started TripleA for the map shown, for the tutorial's last lesson
  private boolean playStarted;

  MapMakerWindow() {
    super("Eddie's Map Editor");
    // in all its sizes, so the title bar and the task bar each take a sharp one
    setIconImages(
        IntStream.of(16, 32, 48, 64, 128, 256)
            .mapToObj(
                size ->
                    ownIcon(
                        EngineImageLoader.loadImage(
                            "icons", "triplea_icon_" + size + "_" + size + ".png"),
                        size))
            .toList());
    setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
    addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(final WindowEvent e) {
            if (mayLeaveProject()) {
              dispose();
            }
          }
        });
    // the sidebar shows only icons in a narrow window
    addComponentListener(
        new ComponentAdapter() {
          @Override
          public void componentResized(final ComponentEvent e) {
            Optional.ofNullable(sidebar).ifPresent(s -> s.fitTo(getWidth()));
          }
        });
    setMinimumSize(new Dimension(1000, 640));
    newHeaderButtons();
    bindKeys();
    showStart();
  }

  /**
   * The editor's icon: TripleA's with a blue disc at the lower right, a white pencil on it, so the
   * editor and the game, open side by side, are told apart on the task bar.
   */
  static BufferedImage ownIcon(final Image tripleA, final int size) {
    final BufferedImage icon = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = icon.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.drawImage(tripleA, 0, 0, size, size, null);
    final double disc = size * 0.6;
    final double at = size - disc;
    final double rim = Math.max(1, size / 32.0);
    g.setColor(Color.WHITE);
    g.fill(new Ellipse2D.Double(at, at, disc, disc));
    g.setColor(ICON_BLUE);
    g.fill(new Ellipse2D.Double(at + rim, at + rim, disc - 2 * rim, disc - 2 * rim));
    // the title bar's 16 px take the disc alone: a pencil that small is a smudge
    if (size >= 32) {
      g.setColor(Color.WHITE);
      g.translate(at + disc * 0.22, at + disc * 0.22);
      SvgIcon.of("pencil").ifPresent(pencil -> pencil.paint(g, disc * 0.56));
    }
    g.dispose();
    return icon;
  }

  /** Starts the editor on its own, with TripleA's settings and look. */
  private static final int TOOL_TIP_DELAY_MS = 300;

  static void start() {
    // TripleA's settings hold the maps folder; its look gives the editor its colors and styles
    HeadedGameRunner.initializeClientSettingAndLogging();
    // before the look and feel is set up, which reads the editor's colors then
    Theme.install();
    HeadedGameRunner.initializeLookAndFeel();
    SwingUtilities.invokeLater(
        () -> {
          Theme.useFlatLaf();
          // Swing waits 750 ms: too long for a tip that says why a field is off
          ToolTipManager.sharedInstance().setInitialDelay(TOOL_TIP_DELAY_MS);
          openStandalone();
        });
  }

  /** Opens the editor on its start page; closing it ends the program. */
  private static void openStandalone() {
    final MapMakerWindow window = new MapMakerWindow();
    window.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosed(final WindowEvent e) {
            // TripleA's settings and logging keep threads that would keep the program running
            System.exit(0);
          }
        });
    window.setSize(1500, 920);
    window.setLocationRelativeTo(null);
    window.setExtendedState(JFrame.MAXIMIZED_BOTH);
    window.setVisible(true);
    final String own = EddiesMapEditor.version();
    // a newer version learnt of at an earlier start shows at once, without asking again
    UpdateCheck.known(own).ifPresent(window::showUpdate);
    UpdateCheck.whenDue(
        own,
        (release, first) -> {
          window.showUpdate(release);
          if (first) {
            window.offerUpdate(release);
          }
        });
    window.offerTestInstall();
  }

  /**
   * A newer release shows as a button at the top right, on the start page and beside a map's
   * buttons, for as long as this version is the older one; a click offers it.
   */
  void showUpdate(final UpdateCheck.Release release) {
    showUpdate(
        "⬆ New version " + release.version(),
        "Eddie's Map Editor " + release.version() + " is out; this is " + EddiesMapEditor.version(),
        () -> offerUpdate(release));
  }

  private void showUpdate(final String label, final String tip, final Runnable offer) {
    updateButton.setText(label);
    updateButton.setToolTipText(tip);
    onUpdate = offer;
    updateButton.setVisible(true);
    Optional.ofNullable(updateButton.getParent())
        .ifPresent(
            around -> {
              around.setVisible(true);
              around.revalidate();
            });
  }

  /**
   * The offer in the middle of the window: an editor installed by its Windows installer offers to
   * install the release, downloading its installer and replacing this version; any other offers
   * the release's page. Later leaves the button at the top right.
   */
  private void offerUpdate(final UpdateCheck.Release release) {
    final String title = "Eddie's Map Editor " + release.version() + " is out";
    final String own =
        "This is version " + EddiesMapEditor.version() + "." + newsLines(release.news());
    final Optional<Path> installed = release.installer().flatMap(installer -> Updater.installedAt());
    if (installed.isPresent()) {
      if (Dialogs.confirm(
          this,
          "New version",
          title + "\n" + own + " The editor downloads the new version, closes, lets Windows"
              + " install it and starts again.",
          "Later",
          "Install")) {
        downloadUpdate(release, installed.get());
      }
    } else if (Dialogs.confirm(
        this,
        "New version",
        title + "\n" + own + " The release's page has the new version to download.",
        "Later",
        "Open the page")) {
      openPage(release);
    }
  }

  /** What is new in a release for its offer, a line per entry, at most six; empty for none. */
  static String newsLines(final List<String> news) {
    if (news.isEmpty()) {
      return "";
    }
    final int shown = Math.min(6, news.size());
    return "\nNew in it:\n• "
        + String.join("\n• ", news.subList(0, shown))
        + (news.size() > shown ? "\n… and more on the release's page" : "")
        + "\n";
  }

  private void openPage(final UpdateCheck.Release release) {
    try {
      Desktop.getDesktop().browse(URI.create(release.page()));
    } catch (final IOException | RuntimeException e) {
      Dialogs.warn(this, "Download", "Could not open the browser. The page: " + release.page());
    }
  }

  /**
   * File > Look for a new version: asks GitHub now. The answer shows beside the item's words, in
   * the menu still open and the next time it opens: that this is the newest, or that GitHub gave
   * none. A newer version closes the menu and is offered.
   */
  private void lookForNewVersion(final JMenuItem item) {
    final String own = EddiesMapEditor.version();
    item.setText(lookText("looking…"));
    UpdateCheck.now(
        own,
        latest -> {
          if (latest.isPresent() && UpdateCheck.isNewer(own, latest.get().version())) {
            lookAnswer = "";
            MenuSelectionManager.defaultManager().clearSelectedPath();
            showUpdate(latest.get());
            offerUpdate(latest.get());
            return;
          }
          lookAnswer = latest.isPresent() ? "✓ this is the newest" : "no answer from GitHub";
          item.setText(lookText(lookAnswer));
          // the item is as wide as its words: the menu follows
          Optional.ofNullable(SwingUtilities.getAncestorOfClass(JPopupMenu.class, item))
              .map(JPopupMenu.class::cast)
              .filter(JPopupMenu::isVisible)
              .ifPresent(JPopupMenu::pack);
        });
  }

  /** The item's words, and beside them in the secondary color what looking found, if anything. */
  static String lookText(final String answer) {
    final String words = "Look for a new version";
    return answer.isEmpty()
        ? words
        : "<html>"
            + words
            + " <span style='color:"
            + Theme.convertColorToHex(Theme.getSecondaryTextColor())
            + "'>· "
            + answer
            + "</span></html>";
  }

  /**
   * Downloads the release's installer, showing how far it is, with Cancel; then offers to install
   * it. A download that fails or is not the release's file offers the release's page instead.
   */
  private void downloadUpdate(final UpdateCheck.Release release, final Path folder) {
    final JDialog dialog = new JDialog(this, "Eddie's Map Editor " + release.version(), true);
    final JProgressBar progress = new JProgressBar(0, 100);
    final AtomicBoolean cancelled = new AtomicBoolean();
    final SwingWorker<Optional<Path>, Integer> download =
        new SwingWorker<>() {
          @Override
          protected Optional<Path> doInBackground() throws Exception {
            return Updater.download(
                release.installer().orElseThrow(), this::publish, cancelled::get);
          }

          @Override
          protected void process(final List<Integer> percents) {
            progress.setValue(percents.getLast());
          }

          @Override
          protected void done() {
            dialog.dispose();
          }
        };
    final JButton cancel = new JButton("Cancel");
    cancel.addActionListener(
        e -> {
          cancelled.set(true);
          dialog.dispose();
        });
    dialog.addWindowListener(
        new WindowAdapter() {
          @Override
          public void windowClosing(final WindowEvent e) {
            cancelled.set(true);
          }
        });
    dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
    final JPanel content = new JPanel(new BorderLayout(0, Theme.GAP_M));
    content.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_L, Theme.GAP_L, Theme.GAP_L, Theme.GAP_L));
    content.add(new JLabel("Downloading version " + release.version() + "…"), BorderLayout.NORTH);
    progress.setPreferredSize(new Dimension(360, progress.getPreferredSize().height));
    content.add(progress, BorderLayout.CENTER);
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
    buttons.add(cancel);
    content.add(buttons, BorderLayout.SOUTH);
    dialog.setContentPane(content);
    dialog.pack();
    dialog.setResizable(false);
    dialog.setLocationRelativeTo(this);
    download.execute();
    // until the download is done or cancelled
    dialog.setVisible(true);
    if (cancelled.get()) {
      return;
    }
    try {
      download.get().ifPresent(msi -> installUpdate(release.version(), msi, folder));
    } catch (final ExecutionException e) {
      log.info("The new version did not download", e.getCause());
      if (Dialogs.confirm(
          this,
          "Install version " + release.version(),
          "The new version could not be downloaded.\n"
              + Optional.ofNullable(e.getCause()).map(Throwable::getMessage).orElse("")
              + "\nThe release's page has it to download and install by hand.",
          "Close",
          "Open the page")) {
        openPage(release);
      }
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  /**
   * Asks, and about unsaved changes too; then the installer is started and the editor closes, as
   * Windows cannot replace a running program. Not now deletes the download.
   */
  private void installUpdate(final String version, final Path msi, final Path folder) {
    if (!Dialogs.confirm(
            this,
            "Install version " + version,
            "Version " + version + " is ready to install.\nThe editor closes, Windows installs the"
                + " new version and the editor starts again. That takes about a minute.",
            "Not now",
            "Install and restart")
        || !mayLeaveProject()) {
      Updater.delete(msi);
      return;
    }
    try {
      Updater.install(msi, folder);
      dispose();
    } catch (final IOException e) {
      log.info("The installer did not start", e);
      Updater.delete(msi);
      Dialogs.warn(
          this,
          "Install version " + version,
          "The installer did not start.\nThe new version is at " + RELEASES_PAGE + ".");
    }
  }

  /**
   * For trying the installation step without a release: with {@value Updater#TEST_MSI} naming an
   * msi, eg one the Build workflow made, an installed editor offers to install that, by the same
   * button and the same steps as a release's.
   */
  private void offerTestInstall() {
    final Optional<Path> msi =
        Optional.ofNullable(System.getenv(Updater.TEST_MSI))
            .map(Path::of)
            .filter(Files::isRegularFile);
    final Optional<Path> folder = msi.flatMap(file -> Updater.installedAt());
    if (folder.isEmpty()) {
      return;
    }
    final Runnable offer =
        () -> {
          try {
            installUpdate("of " + msi.get().getFileName(), Updater.staged(msi.get()), folder.get());
          } catch (final IOException e) {
            Dialogs.warn(this, "Test", String.valueOf(e.getMessage()));
          }
        };
    showUpdate("⬆ Test update", "Installs " + msi.get(), offer);
    offer.run();
  }

  // ---- new, opening and leaving a map

  /** The page the map maker opens with: open a map, one opened last, or a new one. */
  private void showStart() {
    endTutorial();
    mapShown = false;
    sidebar = null;
    setTitle("Eddie's Map Editor");
    // above the page, at the top right: a newer version, where a map's header has it too
    final JPanel top = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.GAP_L, Theme.GAP_M));
    top.add(updateButton);
    top.setVisible(updateButton.isVisible());
    final JPanel page = new JPanel(new BorderLayout());
    page.add(top, BorderLayout.NORTH);
    page.add(
        new StartPage(
            this::chooseAndOpen,
            this::createMap,
            this::drawMap,
            this::startTutorial,
            this::openForPart2,
            this::openProject),
        BorderLayout.CENTER);
    setContentPane(page);
    revalidate();
    repaint();
  }

  /** Back to the start page, asking first about unsaved changes. */
  private void closeMap() {
    if (!mayLeaveProject()) {
      return;
    }
    project.close();
    project = MapProject.newEmpty();
    editors.clear();
    mapSlots.clear();
    workspace.removeAll();
    home = null;
    map = null;
    territories = null;
    filesAhead = false;
    // the map's typed text was dropped when the player agreed to leave it
    files.forgetText();
    showStart();
  }

  /** The new-map wizard; the map it makes opens on Home, with what was found in its picture. */
  private void createMap() {
    createMap(NewMapWizard::show, () -> {});
  }

  /** Draw a map's wizard; the map it makes opens in drawing mode, painting land and sea. */
  private void drawMap() {
    createMap(NewMapWizard::showToDraw, this::startDrawing);
  }

  /**
   * The tutorial: on its map, where its drawing was quit, it goes on; else its wizard makes its
   * map, which opens drawing with the tutorial's card.
   */
  private void startTutorial() {
    if (Tutorial.isDrawnOn(project)) {
      Tutorial.goOn(project);
      resumeTutorial();
    } else {
      createMap(NewMapWizard::showTutorial, this::beginTutorial);
    }
  }

  /**
   * The tutorial's part 2 on the open map, which has territories: where it was left, else from
   * its first lesson; eg for a test.
   */
  void playTutorial() {
    Tutorial.play(project);
    resumeTutorial();
  }

  // why part 2 cannot run on the open map; empty: it can
  private Optional<String> whyNoPart2() {
    if (drawing.isPresent() || !project.getFiles().hasOutlines()) {
      return Optional.of("Part 2 needs a map with territories: make them first");
    }
    return DrawEditor.mapKey(project).isPresent()
        ? Optional.empty()
        : Optional.of("Save the map first");
  }

  // a tutorial map left after part 1, from the start page: opened, part 2 begun
  private void openForPart2(final Path xml) {
    openProject(xml);
    if (whyNoPart2().isEmpty()) {
      playTutorial();
    }
  }

  /** The tutorial's map, made by its wizard, opened drawing with the first lesson, eg for a test. */
  void createdTutorial(final NewMap made) {
    created(made, this::beginTutorial);
  }

  private void beginTutorial() {
    startDrawing();
    Tutorial.begin(project);
    resumeTutorial();
  }

  /** The tutorial's card where the open map's tutorial was left, if it has one going on. */
  private void resumeTutorial() {
    endTutorial();
    tutorial = Tutorial.resume(this);
    // the whole sheet in view, so the card's corner leaves the land to paint free
    tutorial.flatMap(shown -> Optional.ofNullable(map)).ifPresent(MapView::fitAgain);
  }

  private void endTutorial() {
    tutorial.ifPresent(Tutorial::hide);
    tutorial = Optional.empty();
  }

  // the tutorial's event listener is the toolkit's: it goes with the window
  @Override
  public void dispose() {
    endTutorial();
    super.dispose();
  }

  /** The tutorial shown, eg for a test. */
  Optional<Tutorial> tutorial() {
    return tutorial;
  }

  /** The open map, for the tutorial's checks. */
  MapProject project() {
    return project;
  }

  /** Draw, while the map is drawn, for the tutorial's checks. */
  Optional<DrawEditor> drawing() {
    return drawing;
  }

  /** Where the tutorial's card goes: the map, if it shows, else the tools' room. */
  Component cardRoom() {
    return Optional.ofNullable(map)
        .filter(TutorialCard::inView)
        .<Component>map(shown -> shown)
        .orElse(workspace);
  }

  /** How far above the card room's bottom the tutorial's card ends, eg above the map's zoom. */
  int cardLift() {
    return Optional.ofNullable(map)
        .filter(TutorialCard::inView)
        .map(MapView::floatsAtBottom)
        .filter(lift -> lift > 0)
        .orElse(Theme.GAP_L);
  }

  /** The pill over the map while it shows, for the tutorial's ring. */
  Optional<Component> mapPill() {
    return Optional.ofNullable(map).filter(TutorialCard::inView).flatMap(MapView::pill);
  }

  /** Room at the map's right kept free of a fitted sheet, for the tutorial's card; 0 none. */
  void keepFreeBesideMap(final int right) {
    Optional.ofNullable(map).ifPresent(shown -> shown.keepFree(right));
  }

  /** Where the map's zoom floats, in the layer's place: the tutorial's card never covers it. */
  Optional<Rectangle> zoomIn(final Component layer) {
    return Optional.ofNullable(map)
        .filter(TutorialCard::inView)
        .flatMap(
            shown ->
                shown
                    .zoomBounds()
                    .map(box -> SwingUtilities.convertRectangle(shown, box, layer)));
  }

  /** The map's toolbar and what says the tool's sentence, while the map shows: for a ring. */
  List<Component> mapToolbar() {
    return Optional.ofNullable(map)
        .filter(TutorialCard::inView)
        .map(MapView::toolbarAndSentence)
        .orElse(List.of());
  }

  /** Whether the window has a tool of the title, eg one the tutorial links to. */
  boolean hasTool(final String title) {
    return editors.containsKey(title);
  }

  /** Territories, once a map is shown, for the tutorial's lessons. */
  Optional<TerritoriesEditor> territoriesTool() {
    return Optional.ofNullable(territories);
  }

  /** Whether Check ran on the map as it is and found no problem. */
  boolean checkedWithoutProblems() {
    return home != null && home.checked() && home.problems().isEmpty();
  }

  /** Whether Play started TripleA for the map shown. */
  boolean playStarted() {
    return playStarted;
  }

  private void createMap(
      final BiConsumer<Frame, Consumer<NewMap>> wizard, final Runnable afterOpening) {
    if (mayLeaveProject()) {
      wizard.accept(this, made -> created(made, afterOpening));
    }
  }

  /** A map Draw a map's wizard made, opened in drawing mode, eg for a test. */
  void createdToDraw(final NewMap made) {
    created(made, this::startDrawing);
  }

  private void created(final NewMap made, final Runnable afterOpening) {
    // a tutorial once in a folder of this name is not this map's; the tutorial's begins after
    Tutorial.forget(made.project());
    opened(made);
    // Home tells what was found and left out; the pill tells Check's result
    Optional.ofNullable(home).ifPresent(shown -> shown.welcome(made));
    if (made.project().getFiles().hasOutlines()) {
      check(problems -> {});
    }
    afterOpening.run();
    // a base map's countries come in Draw, where they are divided further
    made.baseMap()
        .ifPresent(
            countries ->
                drawing.ifPresent(
                    draw -> {
                      draw.drawGeo(countries);
                      // fitted at the view's first size, before the window's layout was done
                      Optional.ofNullable(map).ifPresent(MapView::fitAgain);
                    }));
  }

  /** Shows a map just made and saved; it has no older version of its game file to keep. */
  private void opened(final NewMap made) {
    showProject(made.project());
    openedFromFile = false;
    made.project().getXmlFile().ifPresent(RecentMaps::add);
  }

  /** The system's own folder dialog for a map's folder, then its game, asking when it has more. */
  private void chooseAndOpen() {
    if (!mayLeaveProject()) {
      return;
    }
    chooseFolder(
            this,
            "Open a map folder",
            project
                .getFolder()
                .map(MapFolder::rootOf)
                // the folder around the map; a map at the top of a drive starts in itself
                .map(root -> Optional.ofNullable(root.getParent()).orElse(root))
                .orElseGet(ClientFileSystemHelper::getUserMapsFolder))
        .ifPresent(this::openMapFolder);
  }

  /**
   * Before a file of the map is written in Files: the changes made in the other editors are saved
   * first or dropped, as the player chooses, since the map is read again from its files after.
   */
  private boolean mayWriteMapFile() {
    editors.values().forEach(Editor::commit);
    // with the files ahead, the next file saved is the fix: nothing of the old map to keep
    if (filesAhead || !project.hasUnsavedChanges()) {
      return true;
    }
    return switch (Dialogs.askToSave(
        this,
        "Save file",
        "Save the map's changes first?\nSaving this file reads the map again from its files;"
            + " Don't save drops the changes made in the other tools.")) {
      case SAVE -> save();
      case DONT_SAVE -> true;
      case CANCEL -> false;
    };
  }

  /** Reads the open map again from its files after one was changed in Files, staying there. */
  private void reloadFromFiles() {
    reloadFromFiles("The file is saved");
  }

  /**
   * Reads the open map again from its files, changed in Files or by Git, and shows Files.
   *
   * @param done what happened to the files, said when the map does not read from them
   * @return whether the map read
   */
  private boolean reloadFromFiles(final String done) {
    final Optional<Path> xml = project.getXmlFile();
    if (xml.isEmpty()) {
      return false;
    }
    try {
      showProject(MapProject.open(xml.get()));
      // back to the file just saved, which showProject read again
      showFiles();
      return true;
    } catch (final Exception e) {
      log.info("Could not read the map again from {}", xml.get(), e);
      // the map as it was must not be written over the files the player changed
      filesAhead = true;
      Dialogs.warn(
          this,
          "Files",
          done + ", but the map could not be read from its files\n"
              + e.getMessage()
              + "\nFix it in Files. Until the map reads again, the other tools show it as it"
              + " was and nothing is saved from them.");
      return false;
    }
  }

  /** The system's own dialog to choose a folder. */
  static Optional<Path> chooseFolder(
      final Component parent, final String dialogTitle, final Path start) {
    final SystemFileChooser chooser = new SystemFileChooser(start.toFile());
    chooser.setDialogTitle(dialogTitle);
    chooser.setFileSelectionMode(SystemFileChooser.DIRECTORIES_ONLY);
    return chooser.showOpenDialog(parent) == SystemFileChooser.APPROVE_OPTION
        ? Optional.of(chooser.getSelectedFile().toPath())
        : Optional.empty();
  }

  private void openMapFolder(final Path folder) {
    final Map<String, Path> games = gamesOf(folder);
    if (games.isEmpty()) {
      Dialogs.warn(
          this,
          "Open",
          "No game found in "
              + folder
              + "\nA map folder has its map.yml and its games in a games folder.");
      return;
    }
    final List<String> names = List.copyOf(games.keySet());
    final Optional<String> game =
        names.size() == 1
            ? Optional.of(names.getFirst())
            : Dialogs.pick(this, "Open", "Which game of the map?", names, name -> name, "Open");
    game.map(games::get).ifPresent(this::openProject);
  }

  /** The games of the map in this folder; none when its folders cannot be read. */
  private static Map<String, Path> gamesOf(final Path folder) {
    try {
      return MapFolder.gamesOf(folder);
    } catch (final IOException e) {
      // the map maker says no game was found; a warning would show a second dialog
      log.info("Could not look for games in {}", folder, e);
      return Map.of();
    }
  }

  /**
   * The system's own dialog to pick a file of these kinds; Windows filters by the pattern given as
   * the file name, the other systems by the filter.
   */
  static Optional<Path> chooseFileToOpen(
      final Component parent,
      final String dialogTitle,
      final Path folder,
      final String... extensions) {
    return FileChooser.builder()
        .parent(
            parent instanceof Frame frame
                ? frame
                : (Frame) SwingUtilities.getAncestorOfClass(Frame.class, parent))
        .title(dialogTitle)
        .mode(FileDialog.LOAD)
        .directory(folder)
        .fileName(Arrays.stream(extensions).map(e -> "*." + e).collect(Collectors.joining(";")))
        // no kinds given: any file
        .filenameFilter(
            (dir, name) ->
                extensions.length == 0
                    || Arrays.stream(extensions)
                        .anyMatch(e -> name.toLowerCase(Locale.ROOT).endsWith("." + e)))
        .build()
        .chooseFile();
  }

  /** Opens the game, the mouse waiting meanwhile: a big map takes a moment to read. */
  private void openProject(final Path xml) {
    setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    try {
      showProject(MapProject.open(xml));
      RecentMaps.add(xml);
    } catch (final Exception e) {
      log.warn("Could not open {} in the map maker", xml, e);
      Dialogs.warn(
          this, "Open", "Could not read " + xml.getFileName() + " as a game\n" + e.getMessage());
    } finally {
      setCursor(Cursor.getDefaultCursor());
    }
  }

  /** A copy of the saved game under a new name beside it, opened. */
  private void newGame() {
    final Optional<Path> template = project.getXmlFile();
    if (template.isEmpty() || !mayLeaveProject()) {
      return;
    }
    final Map<String, Path> games = gamesOf(template.get().getParent());
    final Optional<String> name =
        Dialogs.askName(
            this,
            "New game",
            "Name",
            "My game",
            "Create",
            typed ->
                games.containsKey(typed)
                    ? Optional.of("A game of that name exists")
                    : Optional.empty());
    if (name.isPresent()) {
      try {
        openProject(MapFolder.newGame(template.get(), name.get()));
      } catch (final Exception e) {
        Dialogs.warn(this, "New game", "Could not make the game\n" + e.getMessage());
      }
    }
  }

  /** Asks whether to save first; false if the player cancelled. */
  private boolean mayLeaveProject() {
    // text typed in Files is not part of the map until it is saved there
    if (!files.mayDropText()) {
      return false;
    }
    editors.values().forEach(Editor::commit);
    // with the files ahead, the editors' changes cannot be saved: they are left with the map
    if (filesAhead || !project.hasUnsavedChanges()) {
      return true;
    }
    return switch (Dialogs.askToSave(
        this, "Unsaved changes", "Save the changes to " + project.name() + " first?")) {
      case SAVE -> save();
      case DONT_SAVE -> true;
      case CANCEL -> false;
    };
  }

  // ---- the picture

  /** Asks for a picture of the map; the territories stay until Make territories. */
  private void choosePicture() {
    chooseFileToOpen(
            this,
            "Choose the picture of your map",
            Path.of(System.getProperty("user.home")),
            "png",
            "jpg",
            "jpeg",
            "gif")
        .ifPresent(this::loadPicture);
  }

  /** Reads the picture in the background, then takes it as the map's. */
  private void loadPicture(final Path file) {
    final MapProject loadingInto = project;
    inBackground(
        "Could not load the picture",
        () -> MapPicture.read(file),
        image -> {
          if (loadingInto == project) {
            loadingInto.loadPicture(image);
          }
        });
  }

  /**
   * Makes the territories from the map's picture in the background, first asking whether to replace
   * the ones there are, then takes them as one step.
   */
  private void findTerritories() {
    if (refusesToFind("Make territories", new Rectangle(project.getFiles().size()))) {
      return;
    }
    final Optional<BufferedImage> picture = project.getFiles().picture();
    if (picture.isEmpty()
        || (project.getFiles().hasOutlines()
            && !Dialogs.confirm(
                this,
                "Make territories",
                "Make the territories again?\nThe territories and connections found replace the"
                    + " ones the map has now, with their owners and units. Undo takes it back.",
                "Make again"))) {
      return;
    }
    final MapProject findingIn = project;
    final int edits = findingIn.pictureEdits();
    // small islands of the map found again, where its centers are or Draw named them
    final MapFiles files = findingIn.getFiles();
    inBackground(
        "Could not make the territories",
        () -> MapPicture.detect(picture.get(), files.known()),
        detected -> {
          // a picture loaded meanwhile keeps its territories until Make territories is pressed
          // nor one a line was drawn into meanwhile
          if (findingIn == project
              && findingIn.getFiles().picture().equals(picture)
              && findingIn.pictureEdits() == edits) {
            findingIn.loadPicture(picture.get(), detected);
            showFound(findingIn.game());
          }
        });
  }

  /**
   * Asks for a picture with changed borders, finds its areas in the background, then redraws the
   * territories' borders from it as one step and tells which kept theirs.
   */
  private void redrawBorders() {
    if (!RedrawDialog.howTo(this)) {
      return;
    }
    final Optional<Path> file =
        chooseFileToOpen(
            this,
            "Choose the picture with the new borders",
            project.getFolder().orElseGet(() -> Path.of(System.getProperty("user.home"))),
            "png",
            "jpg",
            "jpeg",
            "gif");
    if (file.isEmpty()) {
      return;
    }
    redrawFrom(() -> MapPicture.read(file.get()), Optional.empty());
  }

  /** Tells, after the news, that the relief still shows the old borders, with Create relief. */
  private void offerCreateRelief(final String news) {
    if (editors.get("Map look") instanceof MapLookEditor look) {
      Dialogs.toast(
          this,
          news + ". The relief still shows the old borders",
          "Create relief…",
          () -> createRelief(look));
    }
  }

  /** Map look's Create relief…, with Map look shown unless drawing, which has no Map look. */
  private void createRelief(final MapLookEditor look) {
    if (drawing.isEmpty()) {
      showTool("Map look");
    }
    look.createRelief();
  }

  /**
   * Makes a relief made here anew in the region borders were drawn in, in the background, into
   * the step that made the territories, so an erased line leaves no shadow. Not for a relief
   * made elsewhere or for a picture drawn in place; a toast offers Create relief for those.
   *
   * @param taken runs once the relief is taken
   * @param dropped runs when the map changed meanwhile, so the relief was not taken
   * @param failed runs when no relief could be made: none to make anew, or the work failed
   */
  private void remakeRelief(
      final MapProject remaking,
      final Rectangle region,
      final Runnable taken,
      final Runnable dropped,
      final Runnable failed) {
    final MapFiles files = remaking.getFiles();
    final Optional<ReliefMaker.Look> look = ReliefMaker.Look.of(files.properties());
    if (look.isEmpty() || !files.remakesRelief()) {
      failed.run();
      return;
    }
    final Game game = remaking.game();
    final Set<String> water =
        files.polygons().keySet().stream()
            .filter(t -> MapXml.isWater(game, t))
            .collect(Collectors.toUnmodifiableSet());
    inBackground(
        "Could not make the relief anew",
        () ->
            files
                .relief()
                .or(files::reliefTilesPicture)
                .map(
                    old ->
                        ReliefMaker.remade(
                            old,
                            region,
                            files.polygons(),
                            water,
                            look.get(),
                            Textures.fills(files),
                            Textures.terrain(files),
                            Labels.Layer.of(files),
                            ReliefMaker.pictured(files))),
        remade -> {
          if (remade.isEmpty()) {
            // the relief's tiles could not be put together
            failed.run();
          } else if (remaking == project) {
            if (remaking.takeRemadeRelief(files, remade.get())) {
              taken.run();
            } else {
              dropped.run();
            }
          }
        },
        failed);
  }

  /**
   * The map's borders as the picture shows them: new areas, merged ones and moved borders; within
   * the region only, if one is given.
   */
  private void redrawFrom(
      final Callable<BufferedImage> picture, final Optional<Rectangle> region) {
    redrawFrom(picture, region, () -> {}, () -> {});
  }

  /**
   * As {@link #redrawFrom(Callable, Optional)}, running taken once the borders were taken, and
   * ended at its end, however it ends: taken, cancelled, refused or failed.
   */
  private void redrawFrom(
      final Callable<BufferedImage> picture,
      final Optional<Rectangle> region,
      final Runnable taken,
      final Runnable ended) {
    final Rectangle whole = new Rectangle(project.getFiles().size());
    if (refusesToFind(
        region.isEmpty() ? "Redraw borders" : "Make territories",
        region.map(whole::intersection).orElse(whole))) {
      ended.run();
      return;
    }
    final MapProject redrawing = project;
    final MapFiles from = redrawing.getFiles();
    final LongSupplier free = freeMemory;
    final List<Area> drawn = region.isPresent() ? redrawing.drawnLines() : List.of();
    inBackground(
        "Could not redraw the borders",
        () -> {
          final BufferedImage image = picture.call();
          if (region.isPresent()) {
            return from.withBordersFrom(image, region.get(), drawn, free);
          }
          // a picture from a file may be bigger than the map
          final Optional<String> noRoom =
              MapFiles.refusedAfterCollecting(
                  bytes ->
                      MapFiles.whyNoRoomToFind(
                          new Rectangle(image.getWidth(), image.getHeight()), bytes),
                  free);
          if (noRoom.isPresent()) {
            throw new IOException(noRoom.get());
          }
          return from.withBordersFrom(image, MapPicture.detect(image, from.known()));
        },
        redrawn -> {
          try {
            if (redrawing != project) {
              return;
            }
            if (redrawing.getFiles() != from) {
              tellMapChangedWhileRedrawing();
              return;
            }
            final boolean asked = !redrawn.groups().isEmpty();
            final Optional<RedrawChoices> choices =
                asked
                    ? RedrawDialog.ask(this, redrawing, from, redrawn)
                    : Optional.of(RedrawChoices.none());
            if (choices.isEmpty()) {
              return;
            }
            final List<CanalXml.Canal> canalsBefore = CanalXml.canals(redrawing.game());
            final Optional<List<String>> stillNamed =
                redrawing.takeRedrawn(from, redrawn, choices.get());
            if (stillNamed.isEmpty()) {
              tellMapChangedWhileRedrawing();
              return;
            }
            final boolean reliefStays =
                region.isPresent() && redrawing.getFiles().reliefStaysAsItIs();
            region.ifPresent(
                r ->
                    remakeRelief(
                        redrawing,
                        r,
                        () -> {},
                        () -> offerCreateRelief("The map changed meanwhile"),
                        () -> {}));
            // a removed territory takes the canals through it along
            final List<CanalXml.Canal> canalsAfter = CanalXml.canals(redrawing.game());
            final List<String> canalsGone =
                canalsBefore.stream()
                    .filter(c -> !canalsAfter.contains(c))
                    .map(CanalXml.Canal::name)
                    .toList();
            final List<String> territories = MapXml.territories(redrawing.game());
            if (asked) {
              final RedrawDialog.News news =
                  RedrawDialog.news(
                      redrawn, choices.get(), territories, stillNamed.get(), canalsGone);
              Dialogs.toast(this, news.toast(), "Undo", this::undo);
              news.warning().ifPresent(text -> Dialogs.warn(this, "Redraw borders", text));
            } else {
              Dialogs.warn(
                  this,
                  "Redraw borders",
                  RedrawDialog.report(redrawn, territories, stillNamed.get(), canalsGone));
            }
            if (reliefStays) {
              offerCreateRelief("Territories made");
            }
            taken.run();
          } finally {
            ended.run();
          }
        },
        ended);
  }

  /** Rename map, from the window the component is in, eg from Home; outside it nothing happens. */
  static void renameMap(final Component inWindow) {
    if (SwingUtilities.getWindowAncestor(inWindow) instanceof MapMakerWindow window) {
      window.renameMap();
    }
  }

  /**
   * Asks for the map's new name and gives it to the game as one step, and to map.yml where the
   * old name stands. The folder keeps its name: the game finds the map's files by it.
   */
  private void renameMap() {
    final String before = project.name();
    final Optional<String> typed =
        Dialogs.askName(
            this,
            "Rename map",
            "The name players choose the map and its game by",
            before,
            "Rename",
            name ->
                name.length() > MapFolder.MAP_NAME_MAX_LENGTH
                    ? Optional.of(
                        "TripleA takes a name of at most "
                            + MapFolder.MAP_NAME_MAX_LENGTH
                            + " characters")
                    : Optional.empty());
    if (typed.isEmpty() || typed.get().equals(before)) {
      return;
    }
    editors.values().forEach(Editor::commit);
    project.rename(typed.get());
    final Optional<Path> root = project.getFolder().map(MapFolder::rootOf);
    if (root.isPresent()) {
      try {
        MapFolder.renameMap(
            root.get(),
            project.getXmlFile().map(xml -> xml.getFileName().toString()),
            before,
            typed.get());
      } catch (final IOException e) {
        log.warn("Could not rename the map in map.yml", e);
        Dialogs.warn(
            this, "Rename map", "The game is renamed, but not in map.yml\n" + e.getMessage());
      }
    }
    gameName = gameNameOf(project);
    updateState();
    Dialogs.toast(
        this,
        "✓ "
            + typed.get()
            + ". Save writes it to the game. The folder keeps its name, which the game finds the"
            + " map by.");
  }

  /**
   * Resize map, from the window the component is in, eg from Map look or the picture menu; outside
   * the editor's window nothing happens.
   */
  static void resizeMap(final Component inWindow) {
    if (SwingUtilities.getWindowAncestor(inWindow) instanceof MapMakerWindow window) {
      window.resizeMap();
    }
  }

  /**
   * Asks by how much, then makes the whole map bigger or smaller as one step, in the background:
   * first a picture and relief that are only in tiles are held, so undo and save have them too.
   */
  private void resizeMap() {
    final MapProject resizing = project;
    final MapFiles asked = resizing.getFiles();
    if (!asked.hasOutlines() && !asked.hasPictureOrRelief()) {
      Dialogs.toast(this, "! The map has no picture to resize yet");
      return;
    }
    final Optional<ResizeDialog.Request> request = ResizeDialog.ask(this, asked);
    if (request.isEmpty()) {
      return;
    }
    final double factor = request.get().factor();
    if (asked.resizesTileByTile(factor)) {
      resizeInTiles(resizing, asked, request.get());
      return;
    }
    showProgress("Resizing the map…");
    resizing.setResizing(true);
    inBackground(
        "Could not read the map's picture.",
        () ->
            new HeldPictures(
                asked.picture().or(asked::tilesPicture),
                asked.relief().or(asked::reliefTilesPicture)),
        held -> {
          if (project != resizing || resizing.getFiles() != asked) {
            endProgress();
            resizing.setResizing(false);
            tellMapChangedWhileResizing();
            return;
          }
          if ((held.picture().isEmpty() && asked.tile(0, 0).isPresent())
              || (held.relief().isEmpty() && asked.reliefTile(0, 0).isPresent())) {
            endProgress();
            resizing.setResizing(false);
            Dialogs.warn(
                this,
                "Resize map",
                "The map's picture is too big to resize here, or one of its tiles does not read.");
            return;
          }
          held.picture().ifPresent(resizing::holdPicture);
          held.relief().ifPresent(resizing::holdRelief);
          final MapFiles from = resizing.getFiles();
          // the read's end took the bar away; the resize itself takes as long again
          showProgress("Resizing the map…");
          inBackground(
              "Could not resize the map.",
              () ->
                  request.get().unitsFullSize()
                      // units drawn at their pictures' size, the map big enough for them
                      ? from.resized(factor).withProperty(MapData.PROPERTY_UNITS_SCALE, "")
                      : from.resized(factor),
              resized -> {
                endProgress();
                resizing.setResizing(false);
                if (project != resizing || !resizing.takeResized(from, resized, factor)) {
                  tellMapChangedWhileResizing();
                  return;
                }
                final Dimension size = resized.size();
                Dialogs.toast(
                    this,
                    "✓ The map is "
                        + size.width
                        + " × "
                        + size.height
                        + " pixels now. Save writes its picture anew.",
                    "Undo",
                    () -> {
                      if (resizing.getFiles() == resized) {
                        resizing.undo();
                      }
                    });
              });
        });
  }

  /**
   * A resize too big to hold the picture: tile by tile from the tiles on disk ({@link
   * MapFiles#resizedInTiles}), in the background; a picture held with changes the tiles do not
   * have would be resized without them, so the map is saved first.
   */
  private void resizeInTiles(
      final MapProject resizing, final MapFiles asked, final ResizeDialog.Request request) {
    if (resizing.hasUnsavedPicture()) {
      Dialogs.warn(
          this,
          "Resize map",
          "The map's picture is too big to hold at that size, so it is resized from its tiles"
              + " on disk. Save the map first, so they have the lines drawn into it.");
      return;
    }
    final double factor = request.factor();
    showProgress("Resizing the map tile by tile…");
    resizing.setResizing(true);
    setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    new SwingWorker<MapFiles, Integer>() {
      private int done;

      @Override
      protected MapFiles doInBackground() throws Exception {
        final MapFiles from = asked.withPicturesDropped();
        final MapFiles resized =
            from.resizedInTiles(
                factor,
                resizing.newStagingFolder(),
                all -> {
                  done++;
                  // the picture's tiles, then the relief's: the bar counts both as one
                  publish(all);
                });
        return request.unitsFullSize()
            ? resized.withProperty(MapData.PROPERTY_UNITS_SCALE, "")
            : resized;
      }

      @Override
      protected void process(final List<Integer> alls) {
        final int all = alls.getLast();
        final int tiles = asked.reliefTile(0, 0).isPresent() && asked.tile(0, 0).isPresent() ? 2 * all : all;
        MapMakerWindow.this.setProgress(Math.min(done, tiles), tiles);
      }

      @Override
      protected void done() {
        setCursor(Cursor.getDefaultCursor());
        endProgress();
        resizing.setResizing(false);
        final MapFiles resized;
        try {
          resized = get();
        } catch (final InterruptedException | ExecutionException e) {
          log.warn("Could not resize the map", e);
          Dialogs.warn(
              MapMakerWindow.this,
              "Resize map",
              "Could not resize the map.\n"
                  + Optional.ofNullable(e.getCause()).orElse(e).getMessage());
          return;
        }
        takeResizedInTiles(resizing, asked, resized, factor);
      }
    }.execute();
  }

  private void takeResizedInTiles(
      final MapProject resizing, final MapFiles asked, final MapFiles resized, final double factor) {
          if (project != resizing || !resizing.takeResized(asked, resized, factor)) {
            tellMapChangedWhileResizing();
            return;
          }
          final Dimension size = resized.size();
          Dialogs.toast(
              this,
              "✓ The map is "
                  + size.width
                  + " × "
                  + size.height
                  + " pixels now, in new tiles. Save moves them into the map.",
              "Undo",
              () -> {
                if (resizing.getFiles() == resized) {
                  resizing.undo();
                }
              });
  }

  private void showProgress(final String what) {
    if (map != null) {
      map.showProgress(what);
    }
  }

  private void setProgress(final int done, final int all) {
    if (map != null) {
      map.setProgress(done, all);
    }
  }

  private void endProgress() {
    if (map != null) {
      map.endProgress();
    }
  }

  /** The map's picture and relief as held to resize; empty where the map has none. */
  private record HeldPictures(Optional<BufferedImage> picture, Optional<BufferedImage> relief) {}

  private void tellMapChangedWhileResizing() {
    Dialogs.warn(
        this,
        "Resize map",
        "The map changed while it was resized, so it stays as it is.\nChoose Resize map again.");
  }

  /**
   * Whether Java's memory has no room to look for territories in the area of the picture, which
   * takes many times its pixels beside it; refused, told, rather than run out of memory.
   */
  private boolean refusesToFind(final String title, final Rectangle area) {
    final Optional<String> noRoom =
        MapFiles.refusedAfterCollecting(free -> MapFiles.whyNoRoomToFind(area, free), freeMemory);
    noRoom.ifPresent(why -> Dialogs.warn(this, title, why));
    return noRoom.isPresent();
  }

  private void tellMapChangedWhileRedrawing() {
    Dialogs.warn(
        this,
        "Redraw borders",
        "The map changed while the borders were redrawn, so they stay as they are."
            + "\nChoose Redraw borders again.");
  }

  /** The names for a message, at most a screen's worth. */
  static String names(final List<String> names) {
    final int shown = Math.min(names.size(), 30);
    return String.join(", ", names.subList(0, shown))
        + (names.size() > shown ? " and " + (names.size() - shown) + " more" : "");
  }

  /** Runs the work with the wait cursor, then hands its result on or tells why it failed. */
  private <T> void inBackground(
      final String failure, final Callable<T> work, final Consumer<T> then) {
    inBackground(failure, work, then, () -> {});
  }

  /** As {@link #inBackground(String, Callable, Consumer)}, running failed after the warning. */
  private <T> void inBackground(
      final String failure,
      final Callable<T> work,
      final Consumer<T> then,
      final Runnable failed) {
    setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    new SwingWorker<T, Void>() {
      @Override
      protected T doInBackground() throws Exception {
        return work.call();
      }

      @Override
      protected void done() {
        setCursor(Cursor.getDefaultCursor());
        endProgress();
        final T result;
        try {
          result = get();
        } catch (final Exception e) {
          final Throwable cause = e instanceof ExecutionException ? e.getCause() : e;
          log.warn(failure, cause);
          Dialogs.warn(MapMakerWindow.this, "Picture", failure + "\n" + cause.getMessage());
          failed.run();
          return;
        }
        then.accept(result);
      }
    }.execute();
  }

  /** What the picture gave, then Check, staying in the tool. */
  private void showFound(final Game game) {
    final long seas =
        MapXml.territories(game).stream().filter(t -> MapXml.isWater(game, t)).count();
    final long land = MapXml.territories(game).size() - seas;
    Dialogs.toast(this, "Found " + land + " territories and " + seas + " sea zones.");
    // the pill tells the result; a toast of its own would hide the one above
    check(problems -> {});
  }

  // ---- the editor layout

  void showProject(final MapProject opened) {
    endTutorial();
    playStarted = false;
    mapShown = true;
    filesAhead = false;
    check = Check.NOT_YET;
    // typed text of the map left was dropped when the player agreed to leave it
    files.forgetText();
    if (project != opened) {
      project.close();
    }
    project = opened;
    openedFromFile = opened.getXmlFile().isPresent();
    gameName = gameNameOf(opened);
    editors.clear();
    mapSlots.clear();
    workspace.removeAll();
    final MapView shared =
        new MapView(opened, this::choosePicture, this::findTerritories, this::redrawBorders);
    map = shared;
    final TerritoriesEditor territoriesEditor =
        new TerritoriesEditor(
            opened,
            shared,
            (title, item) ->
                Optional.ofNullable(editors.get(title)).ifPresent(e -> showEditor(e, item)),
            picture -> redrawFrom(() -> picture, opened.drawnRegion()));
    territories = territoriesEditor;
    final HomeEditor homeEditor =
        new HomeEditor(
            opened,
            territory -> showEditor(territoriesEditor, territory),
            this::showTool,
            this::followStep,
            this::validateMap,
            this::save,
            this::playtest);
    home = homeEditor;
    final PublishEditor publishEditor =
        new PublishEditor(
            opened,
            this::validateMap,
            this::export,
            new PublishEditor.Newest() {
              @Override
              public boolean mayGet() {
                // a text typed in Files is no step: the files read again would drop it
                return files.mayDropText();
              }

              @Override
              public void readAgain(final String typed) {
                if (reloadFromFiles("The repository's newest files are in the map's folder")) {
                  // the map read again has a Publish tool of its own: the words typed go along
                  Optional.ofNullable(publish).ifPresent(tool -> tool.whatChanged(typed));
                  showTool(PublishEditor.TITLE);
                  Dialogs.toast(MapMakerWindow.this, "✓ The map has the repository's newest files");
                }
              }
            });
    publish = publishEditor;
    shared.onShowProblems(this::showProblems);
    shared.onFollowStep(this::followStep);
    final List<Sidebar.Group> groups =
        List.of(
            new Sidebar.Group("Home", List.of(homeEditor)),
            new Sidebar.Group(
                "Map",
                List.of(
                    territoriesEditor,
                    new ConnectionsEditor(opened, shared),
                    new CanalsEditor(opened, shared),
                    new TerritoryEffectsEditor(
                        opened,
                        effect -> {
                          showEditor(territoriesEditor);
                          territoriesEditor.paintEffect(effect);
                        }),
                    new MapLookEditor(
                        opened,
                        () -> showTool("Territories"),
                        () -> {
                          showEditor(territoriesEditor);
                          territoriesEditor.paintTextures();
                        }))),
            new Sidebar.Group(
                "Players",
                List.of(
                    new NationsEditor(opened, shared),
                    new PoliticsEditor(opened, this::showTool),
                    new ObjectivesEditor(opened),
                    new TechnologyEditor(opened))),
            new Sidebar.Group(
                "Units & economy", List.of(new UnitsEditor(opened), new ProductionEditor(opened))),
            new Sidebar.Group(
                "Game flow",
                List.of(
                    new TurnOrderEditor(opened),
                    RulesEditors.newGameOptions(opened),
                    new ActionsEditor(opened),
                    new TriggersEditor(opened))),
            new Sidebar.Group(
                "Texts & sound",
                List.of(
                    new NotesEditor(opened),
                    new TextsEditor(opened, this::showTool),
                    new SoundsEditor(opened))),
            new Sidebar.Group("Share", List.of(publishEditor)));
    final Sidebar.Group advanced =
        new Sidebar.Group("Advanced", List.of(new AttachmentsEditor(opened), files));
    final List<Editor> inOrder = new ArrayList<>();
    groups.forEach(group -> inOrder.addAll(group.tools()));
    inOrder.addAll(advanced.tools());
    inOrder.forEach(this::addEditor);
    final Sidebar tools = new Sidebar(groups, advanced, this::showEditor, guidesMenu());
    allTools = tools;
    toolGroups = groups;
    drawing = Optional.empty();

    final JPanel content = new JPanel(new BorderLayout());
    content.add(newHeader(), BorderLayout.NORTH);
    content.add(workspace, BorderLayout.CENTER);
    setContentPane(content);
    useSidebar(tools);
    final AtomicReference<Game> heard = new AtomicReference<>(opened.game());
    opened.onChange(
        () -> {
          tellLeftLoops(AttachmentsXml.leftLoops(heard.getAndSet(opened.game()), opened.game()));
          // a Check was of the map before this change, unless it is that map still, eg after a
          // save (Home, which heard of the change first, knows)
          if (check != Check.RUNNING) {
            check = homeEditor.checked() ? Check.DONE : Check.NOT_YET;
          }
          updateState();
        });
    updateState();
    // first Home: what is done, what comes next, the problems
    showEditor(homeEditor);
    revalidate();
    repaint();
    // a drawing left before its territories were made goes on; a map from New map never draws
    if (!opened.getFiles().hasOutlines()
        && drawFolder(opened).filter(Files::isDirectory).isPresent()) {
      startDrawing();
    }
    // the tutorial's map goes on with its lesson
    resumeTutorial();
  }

  /** The draw/ folder beside the map's files, which drawing mode makes: Draw's layers go there. */
  private static Optional<Path> drawFolder(final MapProject opened) {
    return opened.getFiles().folder().map(f -> f.resolve(MapFiles.LAND_FILE).getParent());
  }

  private static void removeIfEmpty(final Path folder) {
    try {
      Files.deleteIfExists(folder);
    } catch (final java.nio.file.DirectoryNotEmptyException e) {
      // a layer is in it: it stays
    } catch (final IOException e) {
      log.warn("Could not remove {}", folder, e);
    }
  }

  private JPopupMenu guidesMenu() {
    return MakerResources.menu(
        this,
        () -> {
          // while drawing Files is not shown, so no folder is added behind the map maker's back
          if (drawing.isEmpty()) {
            showFiles();
            files.addFolder();
          } else {
            Dialogs.toast(this, FINISH_DRAWING);
          }
        });
  }

  // ---- drawing mode

  /**
   * Drawing mode, while a new map is drawn: the sidebar is a rail with only Draw, the tools after
   * Done greyed below it, Draw shows, the header says "Drawing" beside the map's name and has
   * Done at its right, which makes the territories and ends it.
   */
  void startDrawing() {
    if (drawing.isPresent() || map == null) {
      return;
    }
    final MapProject opened = project;
    final DrawEditor draw =
        new DrawEditor(
            opened,
            map,
            (region, taken, dropped, failed) ->
                remakeRelief(opened, region, taken, dropped, failed),
            () -> {
              if (editors.get("Map look") instanceof MapLookEditor look) {
                createRelief(look);
              }
            },
            doneButton.getModel());
    drawing = Optional.of(draw);
    addEditor(draw);
    // Draw alone, the way after Done greyed below it
    useSidebar(
        new Sidebar(
            List.of(new Sidebar.Group("Drawing", List.of(draw))),
            new Sidebar.Group("Advanced", List.of()),
            this::showEditor,
            guidesMenu(),
            toolGroups));
    doneButton.setEnabled(true);
    updateState();
    showEditor(draw);
    draw.chooseStep(DrawEditor.Step.LAND_AND_SEA);
    // so the map opens drawing again until its territories are made
    drawFolder(opened)
        .ifPresent(
            folder -> {
              try {
                Files.createDirectories(folder);
              } catch (final IOException e) {
                log.warn("Could not make {}", folder, e);
              }
            });
  }

  /** Done, the header's primary button while a map is drawn; step 5's shares its model. */
  private JButton newDoneButton() {
    final JButton done = new JButton("Done: make territories");
    Theme.setPrimaryButtonStyle(done);
    done.setToolTipText("The areas between coasts and lines become territories; Draw closes");
    done.addActionListener(e -> doneDrawing());
    done.setVisible(false);
    return done;
  }

  /**
   * Done: makes the territories of what was drawn, then ends drawing mode, which a map with
   * territories and no lines drawn since ends at once. Cancel in the dialog keeps drawing. It
   * waits for Draw's picture and land held in the background, which would refuse the redraw.
   */
  private void doneDrawing() {
    if (!doneButton.isEnabled()) {
      return;
    }
    editors.values().forEach(Editor::commit);
    if (project.getFiles().hasOutlines() && project.drawnRegion().isEmpty()) {
      endDrawing();
      return;
    }
    final MapProject drawn = project;
    drawing.ifPresent(
        draw -> {
          doneButton.setEnabled(false);
          draw.whenHeld(
              () -> {
                if (isDrawing(drawn, draw)) {
                  makeDrawnTerritories(drawn, draw);
                } else {
                  doneButton.setEnabled(true);
                }
              });
        });
  }

  /** Whether the window still shows this map in drawing mode with this Draw. */
  private boolean isDrawing(final MapProject drawn, final DrawEditor draw) {
    return drawn == project && drawing.filter(d -> d == draw).isPresent();
  }

  private void makeDrawnTerritories(final MapProject drawn, final DrawEditor draw) {
    final MapFiles sheet = drawn.getFiles();
    final boolean[] taken = new boolean[1];
    redrawFrom(
        () -> sheet.basePicture().orElseThrow(() -> new IOException("The map has no picture.")),
        drawn.doneRegion(),
        () -> {
          taken[0] = true;
          if (isDrawing(drawn, draw) && drawn.getFiles().hasOutlines()) {
            endDrawing();
          }
        },
        () -> doneButton.setEnabled(true));
  }

  /** The normal editor again, on Home: Draw is gone, with what it was typing committed. */
  private void endDrawing() {
    drawing.ifPresent(
        draw -> {
          editors.values().forEach(Editor::commit);
          draw.close();
          editors.remove(draw.title());
          Optional.ofNullable(mapSlots.remove(draw))
              .map(Component::getParent)
              .ifPresent(workspace::remove);
          drawing = Optional.empty();
          // the marker folder, if the drawing wrote no layer into it, is not left behind
          drawFolder(project).ifPresent(MapMakerWindow::removeIfEmpty);
          Optional.ofNullable(allTools).ifPresent(this::useSidebar);
          updateState();
          Optional.ofNullable(home).ifPresent(this::showEditor);
        });
  }

  /** The sidebar shown, its tools Alt+1 to 9 in its order. */
  private void useSidebar(final Sidebar shown) {
    Optional.ofNullable(sidebar).ifPresent(getContentPane()::remove);
    shown.fitTo(getWidth());
    getContentPane().add(shown, BorderLayout.WEST);
    sidebar = shown;
    final List<Editor> inOrder = shown.tools();
    for (int key = 1; key <= 9; key++) {
      final Optional<Editor> tool =
          key <= inOrder.size() ? Optional.of(inOrder.get(key - 1)) : Optional.empty();
      bind(
          "tool" + key,
          KeyStroke.getKeyStroke(KeyEvent.VK_0 + key, InputEvent.ALT_DOWN_MASK),
          () -> tool.ifPresent(this::showEditor));
    }
    revalidate();
    repaint();
  }

  // a change of what a loop (foreach) makes is kept in a copy for that thing alone: never silently
  private void tellLeftLoops(final List<String> things) {
    if (!things.isEmpty()) {
      // after the tool's own toast for the change, eg the Capital brush's, which this one replaces
      SwingUtilities.invokeLater(
          () ->
              Dialogs.toast(
                  this,
                  (things.size() == 1
                          ? things.getFirst() + " has its own attachment now and no longer follows"
                          : things.size()
                              + " things have their own attachments now and no longer follow")
                      + " the loop (foreach)",
                  "Undo",
                  this::undo));
    }
  }

  /** The open game's name, when the map has more than one game to tell apart. */
  private static Optional<String> gameNameOf(final MapProject opened) {
    final Optional<Path> xml = opened.getXmlFile().map(MapMakerWindow::normalized);
    final Map<String, Path> games =
        opened.getFolder().map(MapMakerWindow::gamesOf).orElse(Map.of());
    return games.size() < 2
        ? Optional.empty()
        : games.entrySet().stream()
            .filter(game -> xml.equals(Optional.of(normalized(game.getValue()))))
            .map(Map.Entry::getKey)
            .findFirst();
  }

  void showTool(final String title) {
    Optional.ofNullable(editors.get(title)).ifPresent(this::showEditor);
  }

  /**
   * Shows the step's tool with the step as the map's goal, ready to act: for land and capitals the
   * matching Paint brush, the land for the first nation without; for units a territory chosen, its
   * panel with Add units; Check runs.
   */
  void followStep(final MapGuide.Step.Id step) {
    if (step == MapGuide.Step.Id.CHECK) {
      validateMap();
      return;
    }
    final Game game = project.game();
    MapGuide.steps(project).stream()
        .filter(s -> s.id() == step)
        .findFirst()
        .ifPresent(s -> showTool(s.tool()));
    final TerritoriesEditor territoriesTool = Objects.requireNonNull(territories);
    if (step == MapGuide.Step.Id.TERRITORIES || step == MapGuide.Step.Id.UNITS) {
      // the brush of a step before would keep its banner, eg "Painting capitals"
      territoriesTool.select();
    }
    // Territories' empty state, a picture to load, says what to do
    if (step != MapGuide.Step.Id.TERRITORIES) {
      Objects.requireNonNull(map).showStep(step);
    }
    if (step == MapGuide.Step.Id.LAND) {
      MapGuide.withoutLand(game).stream()
          .findFirst()
          .or(() -> MapXml.nations(game).stream().findFirst())
          .ifPresent(territoriesTool::paintOwner);
    } else if (step == MapGuide.Step.Id.CAPITALS) {
      territoriesTool.paintCapitals();
    } else if (step == MapGuide.Step.Id.UNITS) {
      territoriesTool.chooseForUnits();
    }
  }

  /**
   * Shows the tool of this title, and the item in it if given, in the window the component is in,
   * eg from a link to where a setting is made; outside the editor's window nothing happens.
   */
  static void openTool(
      final Component inWindow, final String title, @Nullable final String item) {
    if (SwingUtilities.getWindowAncestor(inWindow) instanceof MapMakerWindow window) {
      Optional.ofNullable(window.editors.get(title)).ifPresent(e -> window.showEditor(e, item));
    }
  }

  /** Brings Files to the front, eg when a file is chosen in its tree. */
  private void showFiles() {
    if (!files.page().isShowing()) {
      showEditor(files);
    }
  }

  /**
   * The tool's screen, a card of the workspace: a tool on the map gets the map left of its panel;
   * the others take the whole width.
   */
  private void addEditor(final Editor editor) {
    editors.put(editor.title(), editor);
    final JComponent screen;
    if (editor.usesMap()) {
      final JPanel mapSlot = new JPanel(new BorderLayout());
      // a big map would ask for all the room: the panel keeps its width, the map takes the rest
      mapSlot.setPreferredSize(new Dimension(400, 0));
      mapSlot.setMinimumSize(new Dimension(300, 0));
      mapSlots.put(editor, mapSlot);
      final JComponent inspector = titled(editor, editor.page());
      inspector.setPreferredSize(new Dimension(INSPECTOR_WIDTH, 0));
      inspector.setMinimumSize(new Dimension(INSPECTOR_MIN_WIDTH, 0));
      final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, mapSlot, inspector);
      split.setResizeWeight(1);
      split.setBorder(null);
      keepDragged(split);
      split.addComponentListener(
          new ComponentAdapter() {
            @Override
            public void componentResized(final ComponentEvent e) {
              fitInspector(split, getWidth());
            }
          });
      screen = split;
    } else {
      screen = titled(editor, editor.page());
    }
    workspace.add(screen, editor.title());
  }

  /** Notes a press on the split's divider, so {@link #fitInspector} leaves it where it is put. */
  static void keepDragged(final JSplitPane split) {
    if (split.getUI() instanceof BasicSplitPaneUI ui) {
      ui.getDivider()
          .addMouseListener(
              new MouseAdapter() {
                @Override
                public void mousePressed(final MouseEvent e) {
                  split.putClientProperty(DRAGGED_KEY, Boolean.TRUE);
                }
              });
    }
  }

  /**
   * Gives the split's panel its width for the window, eg after a resize; one whose divider the map
   * maker dragged keeps its width.
   */
  static void fitInspector(final JSplitPane split, final int windowWidth) {
    if (split.getWidth() > 0 && split.getClientProperty(DRAGGED_KEY) == null) {
      split.setDividerLocation(
          split.getWidth() - split.getDividerSize() - inspectorWidth(windowWidth));
    }
  }

  /** A tool's panel beside the map: about a quarter of the window, never cramped or sprawling. */
  static int inspectorWidth(final int windowWidth) {
    return Math.clamp(windowWidth * 24L / 100, INSPECTOR_WIDTH, INSPECTOR_MAX_WIDTH);
  }

  /** The tool's title with its one "?", its first-visit line, then the content. */
  private static JComponent titled(final Editor editor, final JComponent content) {
    if (!editor.hasTitle()) {
      return content;
    }
    // no gap before the title, so it lines up with the intro line and the content below
    final JPanel titleRow = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
    titleRow.add(Theme.newTitle(editor.title()));
    titleRow.add(Box.createHorizontalStrut(Theme.GAP_XS));
    titleRow.add(Help.button(editor.title(), editor.hint(), editor.files()));
    final JPanel top = new JPanel();
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    for (final JComponent part : List.of(titleRow, Help.intro(editor.title(), editor.hint()))) {
      part.setAlignmentX(Component.LEFT_ALIGNMENT);
      top.add(part);
    }
    final JPanel screen = new JPanel(new BorderLayout(0, Theme.GAP_M));
    screen.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_L, Theme.GAP_L, Theme.GAP_L, Theme.GAP_L));
    screen.add(top, BorderLayout.NORTH);
    screen.add(content, BorderLayout.CENTER);
    return screen;
  }

  private void showEditor(final Editor editor) {
    showEditor(editor, null);
  }

  /** Home with all the map's problems, eg from the header's pill. */
  private void showProblems() {
    Optional.ofNullable(home)
        .ifPresent(
            shown -> {
              showEditor(shown);
              shown.showProblems();
            });
  }

  private void showEditor(final Editor editor, @Nullable final String territory) {
    // while drawing only the drawing sidebar's tools, also from links, menus and the search
    if (drawing.isPresent()
        && Optional.ofNullable(sidebar).filter(s -> s.tools().contains(editor)).isEmpty()) {
      Dialogs.toast(this, FINISH_DRAWING);
      return;
    }
    // the map in the game view, a click there opening the territory; a tool may take it over
    Optional.ofNullable(map)
        .ifPresent(
            shared -> {
              shared.useFor(
                  MapMode.GAME,
                  new JPanel(),
                  clicked ->
                      Optional.ofNullable(territories).ifPresent(t -> showEditor(t, clicked)));
              // the one map moves into the tool that works on it
              Optional.ofNullable(mapSlots.get(editor))
                  .filter(slot -> shared.getParent() != slot)
                  .ifPresent(
                      slot -> {
                        slot.add(shared, BorderLayout.CENTER);
                        slot.revalidate();
                      });
            });
    editor.showing();
    ((CardLayout) workspace.getLayout()).show(workspace, editor.title());
    Optional.ofNullable(sidebar).ifPresent(s -> s.select(editor));
    if (territory != null) {
      editor.show(territory);
    }
  }

  // ---- the header

  private void newHeaderButtons() {
    Theme.setSecondaryButtonStyle(fileButton);
    fileButton.getAccessibleContext().setAccessibleName("File");
    fileButton.setToolTipText("Open, new, recent maps, export, publish, the map's folder, close");
    fileButton.addActionListener(e -> fileMenu().show(fileButton, 0, fileButton.getHeight()));
    Theme.setBorderlessButtonStyle(mapButton);
    mapButton.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
    mapName.putClientProperty(FlatClientProperties.STYLE_CLASS, "h3");
    mapButton.setToolTipText("The map's games");
    mapButton.setMinimumSize(new Dimension(NAME_MIN_WIDTH, 0));
    mapName.setMinimumSize(new Dimension(NAME_MIN_WIDTH, 0));
    mapButton.addActionListener(e -> gamesMenu().show(mapButton, 0, mapButton.getHeight()));
    checkButton.setToolTipText("Looks for problems, also by loading the game (F6)");
    checkButton.addActionListener(e -> validateMap());
    pill.setToolTipText("Shows the problems in Home");
    pill.addActionListener(e -> showProblems());
    // set, so the button has a tool tip at all; its text is saveToolTip
    saveButton.setToolTipText(SAVE_TIP);
    saveButton.addActionListener(e -> save());
    playButton.setToolTipText("Saves and starts the game in a new TripleA window (F7)");
    playButton.addActionListener(e -> playtest());
    // hidden until a newer version is known
    // not primary, as Check is the header's one main action: outlined, its words in the accent
    Theme.setSecondaryButtonStyle(updateButton);
    updateButton.setForeground(Theme.getAccentTextColor());
    updateButton.setVisible(false);
    updateButton.addActionListener(e -> onUpdate.run());
  }

  /**
   * The bar for the whole map: File, its name (the menu of its games, if several), whether all is
   * saved and checked on the left; its problems, Undo, Redo, Check, Save and Play on the right.
   */
  private JComponent newHeader() {
    header.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.getSeparatorColor()),
            BorderFactory.createEmptyBorder(Theme.GAP_M, Theme.GAP_L, Theme.GAP_M, Theme.GAP_L)));
    // a long name gives way first, the save state stays
    final JPanel naming = new JPanel();
    naming.setOpaque(false);
    naming.setLayout(new BoxLayout(naming, BoxLayout.X_AXIS));
    naming.add(fileButton);
    naming.add(Box.createHorizontalStrut(Theme.GAP_M));
    naming.add(mapButton);
    naming.add(mapName);
    naming.add(Box.createHorizontalStrut(Theme.GAP_S));
    mapSize.setToolTipText("The map's size in pixels; Resize map in Map look changes it");
    naming.add(mapSize);
    naming.add(Box.createHorizontalStrut(Theme.GAP_M));
    drawingChip.setToolTipText(
        "Drawing a new map. Saved drawings open here again; Done makes the territories.");
    naming.add(drawingChip);
    naming.add(Box.createHorizontalStrut(Theme.GAP_M));
    naming.add(saveState);
    naming.add(checkState);
    naming.add(Box.createHorizontalGlue());
    header.add(naming, BorderLayout.CENTER);
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.GAP_S, 0));
    buttons.setOpaque(false);
    // Undo and Redo bordered like the buttons beside them, all of one height
    for (final JButton each : List.of(undoButton, redoButton)) {
      each.putClientProperty(FlatClientProperties.BUTTON_TYPE, null);
      each.putClientProperty(FlatClientProperties.STYLE, null);
    }
    for (final JButton each :
        List.of(
            fileButton, undoButton, redoButton, checkButton, saveButton, playButton, doneButton)) {
      Theme.setHeaderButtonStyle(each);
    }
    // a newer version, while there is one
    buttons.add(updateButton);
    buttons.add(pill);
    buttons.add(Box.createHorizontalStrut(Theme.GAP_S));
    buttons.add(undoButton);
    buttons.add(redoButton);
    buttons.add(Box.createHorizontalStrut(Theme.GAP_S));
    buttons.add(checkButton);
    buttons.add(saveButton);
    buttons.add(playButton);
    // while a map is drawn, instead of Check and Play
    buttons.add(doneButton);
    header.add(buttons, BorderLayout.EAST);
    return header;
  }

  /** The map's games, this one chosen, and a new game from this one. */
  private JPopupMenu gamesMenu() {
    final JPopupMenu menu = new JPopupMenu();
    final Optional<Path> open = project.getXmlFile().map(MapMakerWindow::normalized);
    final ButtonGroup games = new ButtonGroup();
    project
        .getFolder()
        .map(MapMakerWindow::gamesOf)
        .orElse(Map.of())
        .forEach(
            (name, file) -> {
              final boolean isOpen = open.equals(Optional.of(normalized(file)));
              final JRadioButtonMenuItem item = new JRadioButtonMenuItem(name, isOpen);
              games.add(item);
              item.addActionListener(
                  e -> {
                    if (!isOpen && mayLeaveProject()) {
                      openProject(file);
                    }
                  });
              menu.add(item);
            });
    menu.addSeparator();
    menu.add("New game from this one…").addActionListener(e -> newGame());
    return menu;
  }

  /**
   * Open, new, recent maps; a new game from this one (the way to a map's second game, after which
   * the map's name is the menu of its games); Find in the map; export, Publish, the TripleA for Play, the folder;
   * close.
   */
  JPopupMenu fileMenu() {
    final JPopupMenu menu = new JPopupMenu();
    menu.add(menuItem("Open a map…", KeyEvent.VK_O, InputEvent.CTRL_DOWN_MASK))
        .addActionListener(e -> chooseAndOpen());
    menu.add(menuItem("New map…", KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK))
        .addActionListener(e -> createMap());
    menu.add(recentMaps());
    menu.add(Tutorial.MENU_TITLE + "…").addActionListener(e -> startTutorial());
    final JMenuItem part2 = menu.add(Tutorial.PLAY_MENU_TITLE + "…");
    part2.setEnabled(whyNoPart2().isEmpty());
    part2.setToolTipText(
        whyNoPart2()
            .orElse("Nations, land, income and units on this map, lesson by lesson"));
    part2.addActionListener(e -> playTutorial());
    final JMenuItem newGame = menu.add("New game from this one…");
    newGame.setEnabled(project.getXmlFile().isPresent());
    newGame.setToolTipText(
        newGame.isEnabled()
            ? "Another game of this map, eg a shorter one, started as a copy of this one"
            : "Save the map first");
    newGame.addActionListener(e -> newGame());
    menu.add("Rename map…").addActionListener(e -> renameMap());
    menu.addSeparator();
    menu.add(menuItem(MapSearch.TITLE + "…", KeyEvent.VK_K, InputEvent.CTRL_DOWN_MASK))
        .addActionListener(e -> findInMap());
    menu.addSeparator();
    menu.add(menuItem("Export as zip…", KeyEvent.VK_F8, 0)).addActionListener(e -> export());
    menu.add("Publish…").addActionListener(e -> showTool(PublishEditor.TITLE));
    final String tripleA = PlayWith.describe();
    menu.add(tripleA.isEmpty() ? "Play with…" : "Play with: " + tripleA + "…")
        .addActionListener(e -> PlayWith.choose(this));
    final boolean mac = System.getProperty("os.name").toLowerCase(Locale.ROOT).startsWith("mac");
    final JMenuItem show = new JMenuItem(mac ? "Show in Finder" : "Show in Explorer");
    show.setEnabled(project.getFolder().isPresent() && Desktop.isDesktopSupported());
    show.addActionListener(e -> showFolder());
    menu.add(show);
    menu.addSeparator();
    menu.add(menuItem("Close map", KeyEvent.VK_W, InputEvent.CTRL_DOWN_MASK))
        .addActionListener(e -> closeMap());
    menu.addSeparator();
    final JCheckBoxMenuItem all = new JCheckBoxMenuItem("Show all options", Folds.showsAll());
    all.setToolTipText(
        "Every \"▸ More options\" row starts open, in every tool and the next time too");
    all.addActionListener(
        e -> {
          editors.values().forEach(Editor::commit);
          Folds.toggleShowAll();
          project.showAgain();
        });
    menu.add(all);
    final JCheckBoxMenuItem tell =
        new JCheckBoxMenuItem("Tell me of new versions", UpdateCheck.tells());
    tell.setToolTipText(
        "Once a day when the editor starts, ask GitHub for the latest release and say when there"
            + " is a newer one");
    tell.addActionListener(e -> UpdateCheck.setTells(tell.isSelected()));
    menu.add(tell);
    // a click leaves the menu open, so the answer shows beside the item's words
    final JMenuItem look =
        new JMenuItem(lookText(lookAnswer)) {
          @Override
          protected void processMouseEvent(final MouseEvent e) {
            if (e.getID() == MouseEvent.MOUSE_RELEASED && contains(e.getPoint())) {
              // not the menu's own handling, which closes it
              fireActionPerformed(
                  new ActionEvent(this, ActionEvent.ACTION_PERFORMED, getActionCommand()));
              e.consume();
            } else {
              super.processMouseEvent(e);
            }
          }
        };
    menu.add(look);
    look.setToolTipText(
        "Asks GitHub for the latest release now; an editor installed by its installer can"
            + " install it from here");
    look.addActionListener(e -> lookForNewVersion(look));
    menu.add("About…").addActionListener(e -> About.show(this));
    menu.add("Version " + EddiesMapEditor.version()).setEnabled(false);
    return menu;
  }

  // the key shows in the menu; the window's own bindings do the work
  private static JMenuItem menuItem(final String text, final int key, final int modifiers) {
    final JMenuItem item = new JMenuItem(text);
    item.setAccelerator(KeyStroke.getKeyStroke(key, modifiers));
    return item;
  }

  private JMenu recentMaps() {
    final JMenu recent = new JMenu("Recent maps");
    final Optional<Path> open = project.getXmlFile().map(MapMakerWindow::normalized);
    for (final Path xml : RecentMaps.list()) {
      if (open.equals(Optional.of(normalized(xml)))) {
        continue;
      }
      final Path folder = MapFolder.rootOf(xml.getParent());
      final String game = xml.getFileName().toString().replaceFirst("\\.xml$", "");
      final JMenuItem item = new JMenuItem(folder.getFileName() + " · " + game);
      item.setToolTipText(xml.toString());
      item.addActionListener(
          e -> {
            if (mayLeaveProject()) {
              openProject(xml);
            }
          });
      recent.add(item);
    }
    recent.setEnabled(recent.getItemCount() > 0);
    return recent;
  }

  private void showFolder() {
    final Path root = MapFolder.rootOf(project.getFolder().orElseThrow());
    try {
      Desktop.getDesktop().open(root.toFile());
    } catch (final IOException | UnsupportedOperationException e) {
      log.info("Could not show {}", root, e);
      Dialogs.warn(this, "Show the map's folder", "Could not open " + root + "\n" + e.getMessage());
    }
  }

  /** The map's name, with the game's when the map has another game and it is named apart. */
  static String headerTitle(final String mapName, final Optional<String> gameName) {
    return mapName + gameName.filter(game -> !game.equals(mapName)).map(g -> " · " + g).orElse("");
  }

  private static Path normalized(final Path file) {
    return file.toAbsolutePath().normalize();
  }

  private void updateState() {
    // after the map, its saving and Check's state, which the tutorial's checks read
    tutorial.ifPresent(Tutorial::changed);
    final boolean unsaved = project.hasUnsavedChanges();
    saveState.setText(unsaved ? "• Not saved" : "All saved");
    saveState.setForeground(unsaved ? Theme.getWarningColor() : Theme.getSecondaryTextColor());
    // only a map with several games needs the name's menu
    final String title = headerTitle(project.name(), gameName);
    mapButton.setText(title + " ▾");
    mapButton.getAccessibleContext().setAccessibleName("Map: " + project.name());
    mapButton.setVisible(gameName.isPresent());
    mapName.setText(title);
    mapName.setVisible(gameName.isEmpty());
    mapSize.setText(sizeNote(project.getFiles()).orElse(""));
    undoButton.setEnabled(project.canUndo());
    redoButton.setEnabled(project.canRedo());
    final int problems = Optional.ofNullable(home).map(h -> h.problems().size()).orElse(0);
    final Optional<String> busy = busyNote(project);
    final String note = busy.orElseGet(() -> checkNote(problems, check));
    checkState.setText(note.isEmpty() ? "" : " · " + note);
    saveButton.setVisible(unsaved);
    // while drawing, Done is the one primary; a map without territories is not checked or played
    final boolean normal = drawing.isEmpty();
    checkButton.setVisible(normal);
    playButton.setVisible(normal);
    doneButton.setVisible(!normal);
    drawingChip.setVisible(!normal);
    // on the card's color while drawing, as the toolbar below it: one calm top
    header.setBackground(normal ? UIManager.getColor("Panel.background") : Theme.getCardColor());
    // a drawing is not checked yet, but it says work in the background, eg Draw's Create relief
    checkState.setVisible(normal || busy.isPresent());
    final Primary primary = primary(project, problems, check);
    style(saveButton, normal && primary == Primary.SAVE);
    style(checkButton, primary == Primary.CHECK);
    style(playButton, primary == Primary.PLAY);
    final Optional<Pill> shown = pill(problems, check).filter(p -> normal);
    pill.setVisible(shown.isPresent());
    shown.ifPresent(
        p -> {
          pill.setText(p.text());
          Theme.setPillStyle(pill, p.status());
        });
    setTitle((unsaved ? "● " : "") + project.name() + " — Eddie's Map Editor");
  }

  private static void style(final JButton button, final boolean primary) {
    if (primary) {
      Theme.setPrimaryButtonStyle(button);
    } else {
      Theme.setSecondaryButtonStyle(button);
    }
  }

  /**
   * The header's one primary button, what comes next: Save while there are changes, then Check
   * while it has not run on the map as it is or problems are known, then Play.
   */
  static Primary primary(final MapProject project, final int problems, final Check check) {
    if (project.hasUnsavedChanges()) {
      return Primary.SAVE;
    }
    return check == Check.DONE && problems == 0 ? Primary.PLAY : Primary.CHECK;
  }

  /** The pill, only with something to say: the problems known, or that Check found none. */
  static Optional<Pill> pill(final int problems, final Check check) {
    if (problems > 0) {
      return Optional.of(
          new Pill("! " + problems + (problems == 1 ? " problem" : " problems"), Status.PROBLEM));
    }
    return check == Check.DONE
        ? Optional.of(new Pill("✓ No problems", Status.DONE))
        : Optional.empty();
  }

  /**
   * The map's size beside its name, eg "8000 × 12500 px", as the editor draws it ({@link
   * MapFiles#size}); none before it has a picture or outlines.
   */
  static Optional<String> sizeNote(final MapFiles files) {
    if (!files.hasOutlines() && !files.hasPictureOrRelief()) {
      return Optional.empty();
    }
    final Dimension size = files.size();
    return Optional.of(size.width + " × " + size.height + " px");
  }

  /**
   * Work on the whole map in the background, in grey beside the save state in every tool, also
   * the ones that do not show the map or the tool that started it, eg Draw's Create relief.
   */
  static Optional<String> busyNote(final MapProject project) {
    if (project.isResizing()) {
      return Optional.of("resizing the map…");
    }
    if (project.isRedrawingBorders()) {
      return Optional.of("redrawing the borders…");
    }
    return project.isMakingRelief() ? Optional.of("making the relief…") : Optional.empty();
  }

  /** How far Check is, in grey beside the save state; nothing once the pill says it. */
  static String checkNote(final int problems, final Check check) {
    return switch (check) {
      case RUNNING -> "checking…";
      case NOT_YET -> problems == 0 ? "not checked" : "";
      case DONE -> "";
    };
  }

  // ---- actions on the whole map

  /** Takes the last change back; typing not yet a step becomes one first, so that is undone. */
  private void undo() {
    editors.values().forEach(Editor::commit);
    project.undo();
  }

  private void redo() {
    editors.values().forEach(Editor::commit);
    project.redo();
  }

  /** Saves; false, with a message, if it failed. */
  boolean save() {
    if (filesAhead) {
      Dialogs.warn(
          this,
          SAVE,
          "The map's files were changed in Files and do not read yet\nFix them there first:"
              + " saving here would write the map as it was over them.");
      return false;
    }
    editors.values().forEach(Editor::commit);
    // every map shown has its game file: opened from one, or made and saved by the wizard
    final Path xml = project.getXmlFile().orElseThrow();
    final Path backup = backupOf(xml);
    final boolean firstBackup = !Files.exists(backup);
    // a small map there, maybe made by hand, is not replaced by a save that writes a new relief
    final boolean smallMapStays =
        project.hasUnsavedRelief()
            && project.getFolder().filter(MapFolder::hasSmallMap).isPresent();
    final boolean texturesWait = project.hasTexturesNotInRelief();
    final Optional<Dimension> resized = project.unsavedResize();
    // a big map's game file takes a second or so to write: the cursor says it is busy, and goes
    // back to what it was, eg the wait of a resize still running
    final Cursor before = getCursor();
    setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    try {
      final List<Path> written = project.save();
      // with news and an action after it only the count, so the toast stays short; a resized
      // map's new size is the news a map maker waits for, as the resize said it before the save
      final String saved =
          "✓ Saved "
              + written.size()
              + (written.size() == 1 ? " file" : " files")
              + resized.map(MapMakerWindow::sizeNews).orElse("");
      if (texturesWait && editors.get("Map look") instanceof MapLookEditor look) {
        Dialogs.toast(
            this,
            saved + ". The game shows the new textures once the relief is made",
            "Create relief…",
            () -> createRelief(look));
      } else if (project.leftReliefBehind(written) && editors.get("Map look") != null) {
        offerCreateRelief(saved);
      } else if (smallMapStays && editors.get("Map look") instanceof MapLookEditor look) {
        Dialogs.toast(
            this,
            saved + ". The small map still shows the map without the new relief",
            "Update the small map",
            look::updateSmallMap);
      } else if (openedFromFile && firstBackup && Files.exists(backup)) {
        Dialogs.toast(
            this,
            saved + ". The old file is kept in the editor's Backups folder",
            "Show",
            () -> {
              showFiles();
              files.reveal(backup);
            });
      } else {
        Dialogs.toast(this, savedNews(project.getFolder().orElseThrow(), written, resized));
      }
      return true;
    } catch (final Exception e) {
      log.warn("Could not save {}", xml, e);
      Dialogs.warn(this, SAVE, "Could not save the map\n" + e.getMessage());
      return false;
    } finally {
      setCursor(before);
    }
  }

  /** The toast after a save: the files it wrote, or that there was nothing to write. */
  static String savedNews(
      final Path mapFolder, final List<Path> written, final Optional<Dimension> resized) {
    return written.isEmpty()
        ? "✓ Nothing to save"
        : "✓ Saved "
            + MapProject.filesLine(mapFolder, written)
            + resized.map(MapMakerWindow::sizeNews).orElse("");
  }

  /** eg ". The map is 4800 × 3000 pixels now", after the save of a resized map. */
  // where the game file's first version goes; the file itself when Backups cannot be made
  private static Path backupOf(final Path xml) {
    try {
      return MapFolder.backupOf(xml);
    } catch (final IOException e) {
      return xml;
    }
  }

  private static String sizeNews(final Dimension size) {
    return ". The map is " + size.width + " × " + size.height + " pixels now";
  }

  /**
   * The Save button's tool tip: the files the next save writes, eg "Saves 3 files: 300BC.xml,
   * place.txt, map.properties (Ctrl+S)", so a change not meant is seen before it is saved. With
   * nothing to write, eg all undone, the plain one.
   */
  static String saveToolTip(final MapProject project) {
    if (!project.hasUnsavedChanges()) {
      return SAVE_TIP;
    }
    try {
      final List<Path> files = project.filesToSave();
      return files.isEmpty()
          ? SAVE_TIP
          : "Saves "
              + MapProject.filesLine(project.getFolder().orElseThrow(), files)
              + " (Ctrl+S)";
    } catch (final IOException | RuntimeException | OutOfMemoryError e) {
      // eg a place file that cannot be read now, or a big picture's tiles compared with too little
      // memory: the save itself will say so
      log.info("Could not tell what a save writes", e);
      return SAVE_TIP;
    }
  }

  /** Check, then a toast with what it found; the tool stays. */
  private void validateMap() {
    check(
        problems -> {
          if (problems.isEmpty()) {
            Dialogs.toast(this, "✓ Check found no problems");
          } else {
            Dialogs.toast(
                this,
                "! Check found "
                    + problems.size()
                    + (problems.size() == 1 ? " problem" : " problems"),
                "Show",
                this::showProblems);
          }
        });
  }

  /** Checks the map in the background; the result counts only for the map as it still is. */
  private void check(final Consumer<List<Problem>> then) {
    if (home == null) {
      return;
    }
    final MapProject checked = project;
    final Game checkedGame = checked.game();
    // taken here, on the Swing thread: the files or texts may be others when Check ends
    final MapFiles checkedFiles = checked.getFiles();
    final MapTexts checkedTexts = checked.texts();
    final HomeEditor shownIn = home;
    check = Check.RUNNING;
    updateState();
    new SwingWorker<List<Problem>, Void>() {
      @Override
      protected List<Problem> doInBackground() {
        return MapChecks.all(checkedGame, checkedFiles);
      }

      @Override
      protected void done() {
        // another map was opened or this one changed meanwhile: the result is of an older one
        if (shownIn != home
            || checked.game() != checkedGame
            || checked.getFiles() != checkedFiles
            || checked.texts() != checkedTexts) {
          if (shownIn == home) {
            check = Check.NOT_YET;
            updateState();
          }
          return;
        }
        final List<Problem> problems;
        try {
          problems = get();
        } catch (final Exception e) {
          log.warn("Validating the map failed", e);
          check = Check.NOT_YET;
          updateState();
          return;
        }
        shownIn.setValidated(problems, checkedGame, checkedFiles, checkedTexts);
        Optional.ofNullable(publish).ifPresent(tool -> tool.setChecked(problems));
        check = Check.DONE;
        updateState();
        then.accept(problems);
      }
    }.execute();
  }

  /** Saves the changes for an action that needs the map's files; false if it is not saved. */
  private boolean savedFor() {
    // notes still being typed count as a change to save; with the files ahead save() says why not
    editors.values().forEach(Editor::commit);
    return (!filesAhead && !project.hasUnsavedChanges()) || save();
  }

  /**
   * Saves, then starts the saved game in memory first ({@link MapChecks#playError}): TripleA
   * opens only a game that starts, else the reason is told here.
   */
  private void playtest() {
    // its check takes seconds: a second press must not start a second check and TripleA
    if (playChecking || !savedFor()) {
      return;
    }
    final MapProject played = project;
    final Path xml = played.getXmlFile().orElseThrow();
    playChecking = true;
    Dialogs.toast(this, "Checking that TripleA can start the game…");
    new SwingWorker<Optional<String>, Void>() {
      @Override
      protected Optional<String> doInBackground() {
        return MapChecks.playError(xml);
      }

      @Override
      protected void done() {
        playChecking = false;
        // another map was opened meanwhile: its Play was not asked for
        if (played != project) {
          return;
        }
        Optional<String> whyNot = Optional.empty();
        try {
          whyNot = get();
        } catch (final Exception e) {
          // the check itself failed: TripleA says what it thinks of the game
          log.warn("Could not check that the game starts", e);
        }
        if (whyNot.isPresent()) {
          Dialogs.warn(
              MapMakerWindow.this, "Play", "TripleA would not start this game.\n" + whyNot.get());
        } else {
          startTripleA(xml);
        }
      }
    }.execute();
  }

  private void startTripleA(final Path xml) {
    try {
      final String tripleA = PlayWith.play(xml);
      playStarted = true;
      tutorial.ifPresent(Tutorial::changed);
      Dialogs.toast(this, "Starting " + tripleA + " with this game.");
    } catch (final Exception e) {
      log.warn("Could not start the playtest", e);
      Dialogs.warn(this, "Play", "Could not start TripleA\n" + e.getMessage());
    }
  }

  private void export() {
    if (!savedFor()) {
      return;
    }
    // with its map.yml, also when the map keeps its files in a folder below it
    final Path folder = MapFolder.rootOf(project.getFolder().orElseThrow());
    // the system's own save dialog, which also asks before replacing a file
    final Optional<Path> chosenZip =
        FileChooser.builder()
            .parent(this)
            .title("Export the map as a zip")
            .mode(FileDialog.SAVE)
            .directory(ClientFileSystemHelper.getUserRootFolder())
            .fileName(folder.getFileName() + ".zip")
            .fileExtension(".zip")
            .build()
            .chooseFile();
    if (chosenZip.isEmpty()) {
      return;
    }
    final Path zip = chosenZip.get();
    new SwingWorker<Integer, Void>() {
      @Override
      protected Integer doInBackground() throws Exception {
        return MapFolder.zip(folder, zip);
      }

      @Override
      protected void done() {
        try {
          Dialogs.toast(MapMakerWindow.this, "✓ Exported " + get() + " files to " + zip);
        } catch (final Exception e) {
          log.warn("Could not export {}", zip, e);
          Dialogs.warn(
              MapMakerWindow.this, "Export", "Could not export the map\n" + e.getMessage());
        }
      }
    }.execute();
  }

  private void bindKeys() {
    final int ctrl = InputEvent.CTRL_DOWN_MASK;
    bind("save", KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrl), this::save);
    bind("undo", KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrl), this::undo);
    bind("redo", KeyStroke.getKeyStroke(KeyEvent.VK_Y, ctrl), this::redo);
    bind("validate", KeyStroke.getKeyStroke(KeyEvent.VK_F6, 0), this::validateMap);
    bind("playtest", KeyStroke.getKeyStroke(KeyEvent.VK_F7, 0), this::playtest);
    bind("export", KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0), this::export);
    bind("close", KeyStroke.getKeyStroke(KeyEvent.VK_W, ctrl), this::closeMap);
    bind("find", KeyStroke.getKeyStroke(KeyEvent.VK_K, ctrl), this::findInMap);
    bindAlways("open", KeyStroke.getKeyStroke(KeyEvent.VK_O, ctrl), this::chooseAndOpen);
    bindAlways("new", KeyStroke.getKeyStroke(KeyEvent.VK_N, ctrl), this::createMap);
  }

  /** Find in the map: whatever a typed name finds, opened in its tool. */
  private void findInMap() {
    if (drawing.isPresent()) {
      Dialogs.toast(this, FINISH_DRAWING);
      return;
    }
    editors.values().forEach(Editor::commit);
    MapSearch.show(this, project);
  }

  /** A key for an open map; the start page has no map to save, undo or test. */
  private void bind(final String name, final KeyStroke key, final Runnable action) {
    bindAlways(
        name,
        key,
        () -> {
          if (mapShown) {
            action.run();
          }
        });
  }

  private void bindAlways(final String name, final KeyStroke key, final Runnable action) {
    getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key, name);
    getRootPane()
        .getActionMap()
        .put(
            name,
            new AbstractAction() {
              @Serial private static final long serialVersionUID = 1L;

              @Override
              public void actionPerformed(final ActionEvent e) {
                action.run();
              }
            });
  }
}
