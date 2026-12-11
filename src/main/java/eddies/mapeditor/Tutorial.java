package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.AWTEvent;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferUShort;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import lombok.extern.slf4j.Slf4j;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import javax.imageio.ImageIO;
import org.triplea.generic.xml.reader.exceptions.XmlParsingException;
import eddies.mapeditor.MapProject.NewMap;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.geom.Point2D;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.annotation.Nullable;
import org.triplea.awt.OpenFileUtility;
import org.triplea.map.data.elements.Game;
import org.triplea.map.data.elements.Initialize.UnitInitialize.UnitPlacement;
import eddies.mapeditor.MapPicture.Surface;

/**
 * The tutorial "Your first map", in two parts of lessons in the real editor: "Draw your map",
 * which ends with Done and its own card, and "Make it playable", which makes the map a game in
 * the other tools and runs on any map with territories. Each lesson says what to do, has the
 * checks that say it is done (on the map, or on what the editor shows), the control to use next,
 * ringed, and where it goes "Do it for me" with the methods the buttons call. Part 1's map is an
 * empty sheet with a template to paint after (Spain, Portugal, France as Draw's reference
 * picture), so every lesson goes the same way. A lesson whose checks come to hold is done, told
 * in a toast, and the next one shows; an undo that takes away what a lesson made on the map opens
 * it again. The lesson reached is kept per map in Java preferences, so the map goes on with it
 * when opened again; Quit leaves the map as it is.
 *
 * <p>Looked at again after what can change a check or the ring: a step of the map, a save or
 * Check's state (the window's {@link #changed}), and a mouse button or key released, a component
 * shown, hidden, moved or resized in the window (an AWT event listener); never on a timer.
 */
@Slf4j
final class Tutorial {
  static final String TITLE = "Your first map";
  static final String MENU_TITLE = "Tutorial: your first map";
  // the two parts: the lessons up to Done, and those that make the map a game
  static final String DRAW_PART = "Draw your map";
  static final String PLAY_PART = "Make it playable";
  static final String PLAY_MENU_TITLE = "Tutorial part 2: make it playable";
  // the tutorial's sheet: the area's shape at 1200 px wide
  static final Dimension SHEET = new Dimension(1200, 1300);
  static final List<String> COUNTRIES = List.of("Spain", "Portugal", "France");
  // Iberia and France, without the Canaries or France's lands overseas
  private static final GeoData.Extent AREA = new GeoData.Extent(-10, 10, 35.8, 51.4);
  private static final Preferences PROGRESS =
      Preferences.userNodeForPackage(Tutorial.class).node("tutorial");
  private static final int TEXT_WIDTH = TutorialCard.WIDTH - 28;
  // a new lesson's card in the middle of the window is wider: it also says why
  private static final int CENTERED_TEXT_WIDTH = TEXT_WIDTH + 80;
  // on the sheet: an island of Spain's for the lesson on Join, and Spain's mainland
  private static final Point2D.Double MALLORCA = new Point2D.Double(2.95, 39.62);
  private static final Point2D.Double MADRID = new Point2D.Double(-3.7, 40.4);
  // the closing card's list: its texts leave room for a scroll bar; higher than this it scrolls
  private static final int NEEDS_WIDTH = TEXT_WIDTH - 16;
  private static final int NEEDS_HEIGHT = 360;
  // how the lessons are counted in the progress kept: 3 since the two parts and the lesson on
  // Join; 2 was the tutorial of 19 lessons, a map without it was kept by the one of 13
  private static final int COUNTING = 3;
  private static final List<String> LESSONS_OF_13 =
      List.of(
          "Welcome",
          "Paint the land",
          "Draw the borders",
          "Divide a country",
          "Sea zones",
          "A look",
          "Done",
          "Nations",
          "Give land",
          "Capitals",
          "Units",
          "Neighbours",
          "Check, save, play");
  private static final List<String> LESSONS_OF_19 =
      List.of(
          "Welcome",
          "The template",
          "The tools",
          "The steps",
          "Paint the land",
          "Draw the borders",
          "Divide a country",
          "Sea zones",
          "A look",
          "Done",
          "Nations",
          "Paint",
          "Give land",
          "Capitals",
          "Income",
          "Units",
          "Factories",
          "Neighbours",
          "Check, save, play");
  private static final long EVENTS =
      AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK | AWTEvent.COMPONENT_EVENT_MASK;
  private static final String PLAYBOOK = "https://xxeddiexxx.github.io/eddies-map-editor/playbook/";

  private final MapMakerWindow window;
  private final TutorialCard card = new TutorialCard();
  private final AWTEventListener events = this::heard;
  // one look per burst of events, after them
  private boolean looking;
  private final Timer calm = new Timer(1500, e -> card.calmRing());
  private int at;
  private final Set<Integer> skipped;
  // whether the lesson's checks held when last looked at: only a change to holding finishes it
  private boolean held;
  // part 2 is on: without it the lesson after Done is part 1's end, its card
  private boolean playing;
  private boolean shown;
  // the lesson shown is new: its card stands in the middle of the window until Got it
  private boolean fresh = true;
  // the card folded to one line, for the session
  private static boolean folded;
  // the card's content as last filled, so it is made anew only when it changes
  private String filledFor = "";
  // the guide's steps and the pairs that touch without a connection, once per game and files
  private @Nullable Game guidedGame;
  private @Nullable MapFiles guidedFiles;
  private List<MapGuide.Step> guide = List.of();
  private int unconnected;

  private Tutorial(
      final MapMakerWindow window,
      final int at,
      final Set<Integer> skipped,
      final boolean playing) {
    this.window = window;
    this.at = at;
    this.playing = playing;
    this.skipped = new TreeSet<>(skipped);
    calm.setRepeats(false);
  }

  // ---- the map and its progress

  /** The template's countries fitted into the sheet, to draw what of them is asked. */
  static GeoData.Request countries(final Dimension sheet, final Set<GeoData.Part> parts) {
    return new GeoData.Request(
        threeCountries(), fit(sheet), parts, GeoData.Source.BUILT_IN);
  }

  private static List<GeoData.Country> threeCountries() {
    return GeoData.in(
        GeoData.builtIn().stream().filter(c -> COUNTRIES.contains(c.name())).toList(), AREA);
  }

  /**
   * The tutorial's map: the empty sheet made, with the template, Iberia and France, as Draw's
   * reference picture (draw/reference.png, fitted, half see-through) in the saved map, so no undo
   * takes it away: the key written by a save, then the map read again from its files.
   */
  static NewMap withTemplate(final NewMap made) throws IOException, XmlParsingException {
    final MapProject map = made.project();
    final Path folder = map.getFolder().orElseThrow();
    final Template template = template(map.getFiles().size());
    final Path picture = folder.resolve(DrawEditor.Reference.FILE + ".png");
    Files.createDirectories(picture.getParent());
    if (!ImageIO.write(template.picture(), "png", picture.toFile())) {
      throw new IOException("Could not write " + picture);
    }
    map.editFiles(
        f -> f.withProperty(DrawEditor.Reference.KEY, DrawEditor.Reference.FIRST.text()));
    map.save();
    final Path xml = map.getXmlFile().orElseThrow();
    map.close();
    return new NewMap(MapProject.open(xml), made.refusedNations());
  }

  /**
   * The template on a sheet of a size: each pixel's country (1 to 3 in {@link #COUNTRIES}' order,
   * 0 sea), how many each has, and its picture: the countries in light fills with thin dark
   * borders and their names, the sea plain light blue.
   */
  record Template(byte[] countryAt, int[] pixels, BufferedImage picture) {}

  // made once per size, in the background, as the countries are read first
  private static final Map<Dimension, CompletableFuture<Template>> TEMPLATES =
      new ConcurrentHashMap<>();

  private static CompletableFuture<Template> templateOf(final Dimension sheet) {
    return TEMPLATES.computeIfAbsent(
        new Dimension(sheet), size -> CompletableFuture.supplyAsync(() -> makeTemplate(size)));
  }

  /** The template of the sheet's size, waited for. */
  static Template template(final Dimension sheet) {
    return templateOf(sheet).join();
  }

  /**
   * The map's template once made; until then empty, so no check on it holds, and the tutorial
   * looks again when it is.
   */
  private Optional<Template> readyTemplate() {
    final CompletableFuture<Template> made = templateOf(project().getFiles().size());
    if (!made.isDone()) {
      if (!waitingForTemplate) {
        waitingForTemplate = true;
        made.whenComplete((template, failed) -> SwingUtilities.invokeLater(this::changed));
      }
      return Optional.empty();
    }
    if (made.isCompletedExceptionally()) {
      tellTemplateFailed(made);
      return Optional.empty();
    }
    return Optional.of(made.join());
  }

  // once: its checks cannot hold, so Skip is the way on
  private void tellTemplateFailed(final CompletableFuture<Template> made) {
    if (toldTemplateFailed) {
      return;
    }
    toldTemplateFailed = true;
    final Throwable failed = made.handle((template, thrown) -> thrown).join();
    final Throwable cause =
        failed instanceof CompletionException && failed.getCause() != null
            ? failed.getCause()
            : failed;
    log.warn("The tutorial's template could not be made", cause);
    Dialogs.toast(
        window,
        "! The tutorial's template could not be made: "
            + Optional.ofNullable(cause.getMessage()).orElse(cause.getClass().getSimpleName())
            + ". Use Skip to go on.");
  }

  private static final List<Color> FILLS =
      List.of(new Color(0xF3DFB0), new Color(0xD5ECC2), new Color(0xE6D3EE));

  private static Template makeTemplate(final Dimension sheet) {
    final GeoData.Drawing drawing = GeoData.drawing(threeCountries(), fit(sheet));
    final BufferedImage labels =
        new BufferedImage(sheet.width, sheet.height, BufferedImage.TYPE_BYTE_GRAY);
    final BufferedImage picture =
        new BufferedImage(sheet.width, sheet.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D mask = labels.createGraphics();
    final Graphics2D g = picture.createGraphics();
    g.setColor(new Color(0xD6E8F5));
    g.fillRect(0, 0, sheet.width, sheet.height);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    for (final GeoData.Region region : drawing.countries()) {
      final int index = COUNTRIES.indexOf(region.name());
      if (index < 0) {
        continue;
      }
      final Shape shape = region.shape();
      mask.setColor(new Color(index + 1, index + 1, index + 1));
      mask.fill(shape);
      g.setColor(FILLS.get(index));
      g.fill(shape);
      g.setColor(new Color(0x505050));
      g.setStroke(new BasicStroke(1.5f));
      g.draw(shape);
    }
    g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, Math.max(12, sheet.width / 50)));
    for (final GeoData.Region region : drawing.countries()) {
      if (COUNTRIES.contains(region.name())) {
        final Rectangle box = region.shape().getBounds();
        final int wide = g.getFontMetrics().stringWidth(region.name());
        g.setColor(new Color(0x505050));
        g.drawString(region.name(), (int) box.getCenterX() - wide / 2, (int) box.getCenterY());
      }
    }
    // the island the lesson on Join asks for, by its name below it
    final Point2D.Double island = fit(sheet).at(MALLORCA.x, MALLORCA.y);
    g.setFont(g.getFont().deriveFont(Font.PLAIN, Math.max(10f, sheet.width / 85f)));
    g.drawString(
        "Mallorca",
        (int) island.x - g.getFontMetrics().stringWidth("Mallorca") / 2,
        (int) island.y + sheet.width / 30);
    mask.dispose();
    g.dispose();
    final byte[] countryAt = ((DataBufferByte) labels.getRaster().getDataBuffer()).getData();
    final int[] pixels = new int[COUNTRIES.size() + 1];
    for (final byte each : countryAt) {
      pixels[Math.min(each & 0xFF, COUNTRIES.size())]++;
    }
    return new Template(countryAt, pixels, picture);
  }

  /** Where a longitude and latitude lie on a sheet of the size. */
  static GeoData.Fit fit(final Dimension sheet) {
    return GeoData.Fit.of(AREA, GeoData.Projection.MERCATOR, sheet);
  }

  /** "My first map", else with the first number free in the folder. */
  static String freeName(final Path location) {
    String name = "My first map";
    for (int n = 2; n < 100 && MapFolder.whyNoNewMap(location, name).isPresent(); n++) {
      name = "My first map " + n;
    }
    return name;
  }

  /** The map is the tutorial's, at its first lesson. */
  static void begin(final MapProject map) {
    DrawEditor.mapKey(map)
        .ifPresent(
            key -> {
              forget(key);
              PROGRESS.putInt(key, 0);
              PROGRESS.putInt(key + ".counting", COUNTING);
            });
    TutorialCard.backToItsPlace();
  }

  /**
   * Part 2 on the map, which has territories: where it was left, else at its first lesson, also
   * on a map that never was the tutorial's and on one that finished it.
   */
  static void play(final MapProject map) {
    DrawEditor.mapKey(map)
        .ifPresent(
            key -> {
              final int lesson = kept(key);
              if (lesson < PLAY_FROM || lesson >= LESSONS.size()) {
                PROGRESS.putInt(key, PLAY_FROM);
                PROGRESS.remove(key + ".skipped");
              }
              PROGRESS.putInt(key + ".counting", COUNTING);
              PROGRESS.putBoolean(key + ".part2", true);
              PROGRESS.remove(key + ".quit");
            });
  }

  /** The folder's tutorial forgotten, eg as another map is made there under the same name. */
  static void forget(final MapProject map) {
    DrawEditor.mapKey(map).ifPresent(Tutorial::forget);
  }

  private static void forget(final String key) {
    PROGRESS.remove(key);
    PROGRESS.remove(key + ".counting");
    PROGRESS.remove(key + ".skipped");
    PROGRESS.remove(key + ".quit");
    PROGRESS.remove(key + ".part2");
  }

  /** Whether the map is the tutorial's with lessons left, also when it was quit. */
  static boolean hasLessonsLeft(final MapProject map) {
    final int lesson = DrawEditor.mapKey(map).map(Tutorial::kept).orElse(-1);
    return lesson >= 0 && lesson < LESSONS.size();
  }

  /** Whether the map is the tutorial's with lessons of part 1 left: its drawing goes on. */
  static boolean isDrawnOn(final MapProject map) {
    final int lesson = DrawEditor.mapKey(map).map(Tutorial::kept).orElse(-1);
    return lesson >= 0 && lesson < PLAY_FROM;
  }

  /**
   * Whether the game's map is the tutorial's with part 1 done and part 2 not begun, eg one left
   * with Later: the start page then offers part 2.
   */
  static boolean waitsForPart2(final Path gameXml) {
    return MapFiles.folderOf(gameXml)
        .map(DrawEditor::mapKey)
        .filter(key -> kept(key) == PLAY_FROM && !PROGRESS.getBoolean(key + ".part2", false))
        .isPresent();
  }

  /**
   * The lesson kept for the map as today's list counts it, -1 for none. Progress kept by the
   * tutorials of 13 and of 19 lessons is counted anew first: its lesson and those skipped are
   * found by their titles, which stayed; its end stays the end; a lesson after Done is in part
   * 2. Nothing is thrown back: a lesson that is before the map's now and was not before, eg the
   * one on Join, counts as skipped, so the map goes on at its lesson.
   */
  private static int kept(final String key) {
    final int lesson = PROGRESS.getInt(key, -1);
    final int counting = PROGRESS.getInt(key + ".counting", 1);
    if (lesson < 0 || counting == COUNTING) {
      return lesson;
    }
    final List<String> then = counting == 2 ? LESSONS_OF_19 : LESSONS_OF_13;
    final int now = countedNow(then, lesson);
    final Set<String> before = Set.copyOf(then.subList(0, Math.min(lesson, then.size())));
    final Set<Integer> skipped = new TreeSet<>();
    Arrays.stream(PROGRESS.get(key + ".skipped", "").split(","))
        .filter(s -> s.matches("\\d+"))
        .forEach(s -> skipped.add(countedNow(then, Integer.parseInt(s))));
    for (int i = 0; i < Math.min(now, LESSONS.size()); i++) {
      if (!before.contains(LESSONS.get(i).title())) {
        skipped.add(i);
      }
    }
    PROGRESS.putInt(key, now);
    PROGRESS.put(
        key + ".skipped", skipped.stream().map(String::valueOf).collect(Collectors.joining(",")));
    PROGRESS.putBoolean(key + ".part2", now >= PLAY_FROM);
    PROGRESS.putInt(key + ".counting", COUNTING);
    return now;
  }

  // a lesson of an earlier tutorial by its title in today's list; past its last the end
  private static int countedNow(final List<String> then, final int lesson) {
    return lesson >= then.size() ? LESSONS.size() : indexOf(then.get(lesson));
  }

  private static int indexOf(final String title) {
    for (int i = 0; i < LESSONS.size(); i++) {
      if (LESSONS.get(i).title().equals(title)) {
        return i;
      }
    }
    throw new IllegalStateException("No lesson " + title);
  }

  /** The tutorial quit on the map goes on. */
  static void goOn(final MapProject map) {
    DrawEditor.mapKey(map).ifPresent(key -> PROGRESS.remove(key + ".quit"));
  }

  /** The open map's tutorial shown where it was left, if it is the tutorial's, not quit. */
  static Optional<Tutorial> resume(final MapMakerWindow window) {
    final Optional<String> key = DrawEditor.mapKey(window.project());
    if (key.isEmpty()
        || PROGRESS.getBoolean(key.get() + ".quit", false)
        || !hasLessonsLeft(window.project())) {
      return Optional.empty();
    }
    final Set<Integer> skipped =
        Arrays.stream(PROGRESS.get(key.get() + ".skipped", "").split(","))
            .filter(s -> s.matches("\\d+"))
            .map(Integer::valueOf)
            .collect(Collectors.toSet());
    final Tutorial shown =
        new Tutorial(
            window,
            Math.max(0, kept(key.get())),
            skipped,
            PROGRESS.getBoolean(key.get() + ".part2", false));
    shown.show();
    return Optional.of(shown);
  }

  private void save() {
    DrawEditor.mapKey(project())
        .ifPresent(
            key -> {
              PROGRESS.putInt(key, at);
              PROGRESS.putInt(key + ".counting", COUNTING);
              PROGRESS.putBoolean(key + ".part2", playing);
              PROGRESS.put(
                  key + ".skipped",
                  skipped.stream().map(String::valueOf).collect(Collectors.joining(",")));
            });
  }

  // ---- shown

  private void show() {
    shown = true;
    card.showIn(window.getRootPane());
    // a fitted sheet leaves the card's corner free where it has the room beside it
    window.keepFreeBesideMap(TutorialCard.WIDTH + Theme.GAP_L);
    if (at < PLAY_FROM) {
      // the template made ahead, as the first checks read it
      readyTemplate();
    }
    held = isLesson() && holds(LESSONS.get(at));
    update();
    Toolkit.getDefaultToolkit().addAWTEventListener(events, EVENTS);
  }

  /** Something the checks read changed, eg a step or Check's state: looked at once it settles. */
  void changed() {
    if (shown && !looking) {
      looking = true;
      SwingUtilities.invokeLater(
          () -> {
            looking = false;
            update();
          });
    }
  }

  // the window's own events that may change what is shown: not the card's, nor a mouse moving
  private void heard(final AWTEvent event) {
    if (!(event.getSource() instanceof Component source)
        || SwingUtilities.getWindowAncestor(source) != window
        || SwingUtilities.isDescendingFrom(source, card)) {
      return;
    }
    final int id = event.getID();
    if (id == MouseEvent.MOUSE_RELEASED
        || id == KeyEvent.KEY_RELEASED
        || id >= ComponentEvent.COMPONENT_FIRST && id <= ComponentEvent.COMPONENT_LAST) {
      changed();
    }
  }

  /** The card and ring gone, eg as another map opens; the progress stays. */
  void hide() {
    shown = false;
    Toolkit.getDefaultToolkit().removeAWTEventListener(events);
    calm.stop();
    card.remove();
    window.keepFreeBesideMap(0);
  }

  /** Quit: the card gone, the map as it is; the File menu's tutorial goes on with it. */
  void quit() {
    DrawEditor.mapKey(project()).ifPresent(key -> PROGRESS.putBoolean(key + ".quit", true));
    hide();
  }

  boolean isShown() {
    return shown;
  }

  /**
   * The lesson shown, from 0 over both parts; part 2's first while part 1's end card shows
   * ({@link #isDrawn}); the number of lessons once all are done.
   */
  int lesson() {
    return at;
  }

  /** Whether part 1's end card shows: the map is drawn, part 2 not begun. */
  boolean isDrawn() {
    return at == PLAY_FROM && !playing;
  }

  // whether a lesson shows, not a part's end card
  private boolean isLesson() {
    return at < LESSONS.size() && !isDrawn();
  }

  // the part shown: its first lesson and the one after its last
  private int partFrom() {
    return at < PLAY_FROM || isDrawn() ? 0 : PLAY_FROM;
  }

  private int partTo() {
    return partFrom() == 0 ? PLAY_FROM : LESSONS.size();
  }

  private String part() {
    return partFrom() == 0 ? DRAW_PART : PLAY_PART;
  }

  // "Lesson 5 of 11", counted within the part
  private String lessonOfPart() {
    return "Lesson " + (at - partFrom() + 1) + " of " + (partTo() - partFrom());
  }

  /** Part 1's end card's Make it playable: part 2 begins with its first lesson. */
  void play() {
    playing = true;
    goTo(PLAY_FROM);
    refresh();
  }

  /** Part 1's end card's Later: the card gone, Home shown; the File menu begins part 2. */
  void later() {
    quit();
    window.showTool("Home");
  }

  /** Whether the lesson shown is done, waiting for Next. */
  boolean lessonHolds() {
    return held;
  }

  TutorialCard card() {
    return card;
  }

  /**
   * Looks at the map and the editor: a drawing ended passes its lessons, a lesson whose work on
   * the map is gone, eg by undo, opens again, the lesson shown is done once its checks come to
   * hold; then the card and the ring follow.
   */
  void update() {
    if (!shown) {
      return;
    }
    if (draw().isEmpty() && project().getFiles().hasOutlines() && at < PLAY_FROM) {
      // Done made the territories: part 1 is over, its end card shows
      goTo(PLAY_FROM);
    }
    reopen();
    if (isLesson()) {
      final Lesson lesson = LESSONS.get(at);
      final boolean holds = holds(lesson);
      // a lesson done while its card is still centered waits for Got it, then for Next
      if (holds && !held && !lesson.checks().isEmpty() && !centered()) {
        // said of the lesson done, not on the next one's card
        Dialogs.toast(window, "✓ Well done: " + lesson.title());
        goTo(at + 1);
      } else {
        held = holds;
      }
    }
    refresh();
  }

  // whether the MAP checks can be read: the template made, while drawing the areas found
  private boolean mapKnown() {
    return readyTemplate().isPresent()
        && (draw().isEmpty() || areas().filter(a -> a.isOf(project().getFiles())).isPresent());
  }

  // the first lesson of the part before this one, not skipped, whose work on the map is gone
  private void reopen() {
    // an end reached stays the end; and nothing is judged gone before it is known, eg after a
    // resume while the areas are still looked for. Part 2 reads the game alone, on any map
    final int from = partFrom();
    if (!isLesson() || from == 0 && !mapKnown()) {
      return;
    }
    for (int i = from; i < at; i++) {
      final boolean gone =
          LESSONS.get(i).checks().stream()
              .anyMatch(c -> c.kind() == Check.Kind.MAP && !c.holds().test(this));
      if (gone && !skipped.contains(i)) {
        at = i;
        held = false;
        fresh = true;
        save();
        return;
      }
    }
  }

  private void goTo(final int lesson) {
    at = Math.clamp(lesson, partFrom(), LESSONS.size());
    held = isLesson() && holds(LESSONS.get(at));
    fresh = true;
    save();
  }

  /** Whether the lesson's card stands in the middle of the window, new, before Got it. */
  boolean isCentered() {
    return centered();
  }

  // a new lesson's card stands in the middle; a folded card stays one line where it is
  private boolean centered() {
    return fresh && !folded;
  }

  /**
   * Got it on a new lesson's card: the card goes to its place with the lesson's checks and ways;
   * a lesson without checks, eg Welcome, has nothing to show there and goes on.
   */
  void gotIt() {
    if (isLesson() && LESSONS.get(at).checks().isEmpty()) {
      next();
      return;
    }
    fresh = false;
    // done already, eg while the card was centered: Next says so, no jump
    held = isLesson() && holds(LESSONS.get(at));
    refresh();
  }

  private boolean holds(final Lesson lesson) {
    return lesson.checks().stream().allMatch(c -> c.holds().test(this));
  }

  /** Next: the lesson after this one. */
  void next() {
    goTo(at + 1);
    refresh();
  }

  void back() {
    goTo(at - 1);
    refresh();
  }

  void skip() {
    skipped.add(at);
    goTo(at + 1);
    refresh();
  }

  /** Do it for me: the lesson's work done with the methods its buttons call. */
  void doIt() {
    if (isLesson()) {
      LESSONS.get(at).doIt().ifPresent(done -> done.accept(this));
      update();
    }
  }

  /**
   * Show me: what hides the control to use is opened, eg its tool in the sidebar or its step in
   * the panel, the control scrolled into view, its ring wider for a moment.
   */
  void showMe() {
    if (isLesson()) {
      final Lesson lesson = LESSONS.get(at);
      // not in view: the way there is pressed, then the control itself is ringed
      wanted(lesson)
          .filter(control -> find(control).isEmpty())
          .flatMap(control -> lesson.way())
          .flatMap(way -> find(way.target()))
          .filter(AbstractButton.class::isInstance)
          .map(AbstractButton.class::cast)
          .ifPresent(AbstractButton::doClick);
      update();
    }
    target()
        .ifPresent(
            found -> {
              if (found instanceof JComponent shownOne) {
                shownOne.scrollRectToVisible(new Rectangle(shownOne.getSize()));
              }
            });
    card.strongRing();
    calm.restart();
  }

  // ---- the card

  private void refresh() {
    // part 1's end card stays in the middle: it asks how to go on
    final boolean centered = centered() || isDrawn() && !folded;
    // in the middle a card rings only what it tells about, eg the rundown's; at its place the
    // control to use
    final List<Component> ringed =
        centered
            ? isLesson() ? LESSONS.get(at).shows().apply(this) : List.of()
            : target().map(List::of).orElse(List.of());
    final Optional<String> way = wayShown();
    final String state =
        at
            + "|"
            + playing
            + "|"
            + folded
            + "|"
            + fresh
            + "|"
            + held
            + "|"
            + way.orElse("")
            + "|"
            + (isLesson() ? missing(LESSONS.get(at)).orElse("") : "")
            + "|"
            + (isLesson()
                ? LESSONS.get(at).checks().stream()
                    .map(c -> c.holds().test(this) ? "1" : "0")
                    .collect(Collectors.joining())
                : isDrawn()
                    ? made()
                    : NEEDS.stream()
                        .map(n -> n.has().map(h -> h.test(this) ? "1" : "0").orElse("-"))
                        .collect(Collectors.joining()));
    if (!state.equals(filledFor)) {
      filledFor = state;
      final JComponent content =
          folded
              ? foldedBar()
              : isLesson()
                  ? lessonCard(LESSONS.get(at), way)
                  : isDrawn() ? drawnCard() : endCard();
      if (centered) {
        card.fillCentered(content);
      } else {
        card.fill(content);
      }
    }
    card.placeBy(Optional.of(window.cardRoom()), window.cardLift(), () -> window.zoomIn(card));
    card.ringAround(ringed);
  }

  /** The control the lesson asks for next: its first check not holding, else its way there. */
  Optional<Component> target() {
    if (!isLesson()) {
      return Optional.empty();
    }
    final Lesson lesson = LESSONS.get(at);
    final Optional<String> wanted = wanted(lesson);
    if (wanted.isEmpty()) {
      // all done: the primary Next on the card says the rest
      return Optional.empty();
    }
    return find(wanted.get()).or(() -> lesson.way().flatMap(w -> find(w.target())));
  }

  // the words of the lesson's first check not holding, if it has any for that
  private Optional<String> missing(final Lesson lesson) {
    return lesson.checks().stream()
        .filter(c -> !c.holds().test(this))
        .findFirst()
        .flatMap(c -> c.missing().apply(this))
        .filter(words -> !words.isEmpty());
  }

  private Optional<String> wanted(final Lesson lesson) {
    return lesson.checks().stream()
        .filter(c -> !c.holds().test(this))
        .findFirst()
        .flatMap(c -> c.target().apply(this));
  }

  // the way's words while the control asked for is not in view
  private Optional<String> wayShown() {
    if (!isLesson()) {
      return Optional.empty();
    }
    final Lesson lesson = LESSONS.get(at);
    return wanted(lesson).filter(w -> find(w).isEmpty()).flatMap(w -> lesson.way().map(Way::words));
  }

  // what a ring goes to that is no button: the pill over the map, which says what to do on the
  // map, and Territories' list in the panel
  static final String PILL = "the pill over the map";
  static final String LIST = "the list in the panel";
  /** Where a control is, in the same words in every lesson. */
  static final List<String> PLACES =
      List.of(
          "in the sidebar at the left",
          "above the map",
          "in the pill over the map",
          "in the panel at the right",
          "in the header at the top right");

  /**
   * The control in view in the window by its accessible name, eg "Step 2: Territories"; also
   * {@link #PILL} and {@link #LIST}.
   */
  Optional<Component> find(final String name) {
    if (name.equals(PILL)) {
      return window.mapPill();
    }
    if (name.equals(LIST)) {
      return window
          .territoriesTool()
          .<Component>map(TerritoriesEditor::territoryList)
          .filter(TutorialCard::inView);
    }
    // the very name first, as "Territory" is the start of "Territory 1 · 5 %" too
    return find(window.getContentPane(), name, String::equals)
        .or(() -> find(window.getContentPane(), name, Tutorial::starts));
  }

  private static Optional<Component> find(
      final Container in, final String name, final BiPredicate<String, String> is) {
    for (final Component each : in.getComponents()) {
      if (!each.isVisible()) {
        continue;
      }
      if (each instanceof AbstractButton button && is.test(nameOf(button), name)) {
        return Optional.of(button);
      }
      if (each instanceof Container inner) {
        final Optional<Component> found = find(inner, name, is);
        if (found.isPresent()) {
          return found;
        }
      }
    }
    return Optional.empty();
  }

  private static String nameOf(final JComponent control) {
    return Optional.ofNullable(control.getAccessibleContext().getAccessibleName())
        .orElse("")
        .replaceFirst("^\\+ ", "");
  }

  // by the name's start, so "Spain" finds "Spain · 30 %" and "Add stamp" "+ Add stamp ▾"
  private static boolean starts(final String name, final String wanted) {
    return name.startsWith(wanted + " ") || name.startsWith(wanted + ",");
  }

  private JComponent lessonCard(final Lesson lesson, final Optional<String> way) {
    final JPanel content = column();
    content.add(header(lessonOfPart()));
    content.add(progress());
    content.add(left(title(lesson.title())));
    if (centered()) {
      // new: what to do, then why; at its place the card is short
      content.add(left(text(lesson.text(), CENTERED_TEXT_WIDTH)));
      if (!lesson.why().isEmpty()) {
        final JLabel why = text(lesson.why(), CENTERED_TEXT_WIDTH);
        why.setForeground(Theme.getSecondaryTextColor());
        content.add(left(why));
      }
    } else {
      content.add(left(text(lesson.text())));
    }
    final JPanel small = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    small.setOpaque(false);
    if (at > partFrom()) {
      small.add(quiet("Back", "The lesson before", this::back));
    }
    final JPanel buttons = new JPanel(new BorderLayout());
    buttons.setOpaque(false);
    buttons.add(small, BorderLayout.CENTER);
    if (centered()) {
      // new: only its words and Got it; the checks and ways come with the card at its place
      buttons.add(gotItButton(), BorderLayout.EAST);
    } else {
      // what the lesson builds on and the map lacks, with where to fix it; else the way to
      // the control asked for
      missing(lesson)
          .or(() -> way)
          .ifPresent(
              words -> {
                final JLabel where = text(words);
                where.putClientProperty(
                    FlatClientProperties.STYLE, "foreground: $Editor.accentText");
                content.add(left(where));
              });
      for (final Check check : lesson.checks()) {
        final boolean done = check.holds().test(this);
        final JLabel line = new JLabel((done ? "✓ " : "○ ") + check.text());
        if (done) {
          line.setForeground(Theme.getSuccessColor());
        }
        content.add(left(line));
      }
      if (!lesson.checks().isEmpty()) {
        small.add(quiet("Show me", "Shows the control to use", this::showMe));
      }
      if (lesson.doIt().isPresent() && !held) {
        small.add(quiet("Do it for me", "Does this lesson's work on your map", this::doIt));
      }
      if (held) {
        final JButton primary = new JButton("Next ›");
        Theme.setPrimaryButtonStyle(primary);
        primary.addActionListener(e -> next());
        buttons.add(primary, BorderLayout.EAST);
      } else {
        small.add(quiet("Skip", "On to the next lesson without this one", this::skip));
      }
    }
    content.add(left(gap()));
    content.add(left(buttons));
    return content;
  }

  private JButton gotItButton() {
    final JButton gotIt = new JButton("Got it");
    Theme.setPrimaryButtonStyle(gotIt);
    gotIt.addActionListener(e -> gotIt());
    // Enter presses it wherever the focus is, unless what has the focus takes Enter itself; not
    // as the window's default button, which FlatLaf's light themes only outline
    gotIt.registerKeyboardAction(
        e -> gotIt(),
        KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0),
        JComponent.WHEN_IN_FOCUSED_WINDOW);
    return gotIt;
  }

  // how many territories and sea zones Done made, for part 1's end card
  private String made() {
    final Game game = project().game();
    final int sea = MapXml.seaZones(game).size();
    final int land = MapXml.territories(game).size() - sea;
    return SearchList.count(land, land, "territory", "territories")
        + " and "
        + SearchList.count(sea, sea, "sea zone", "sea zones");
  }

  /** Part 1's end: what was made, and the two ways on, part 2 now or later. */
  private JComponent drawnCard() {
    final JPanel content = column();
    content.add(header("Done"));
    content.add(progress());
    content.add(left(title("Your map is drawn")));
    content.add(
        left(
            text(
                "It has "
                    + made()
                    + ". Part 2 makes it a game: nations, their land and income, units.",
                CENTERED_TEXT_WIDTH)));
    final JButton later =
        quiet("Later", "Home; File › " + PLAY_MENU_TITLE + " begins it", this::later);
    final JButton play = new JButton(PLAY_PART + " ›");
    Theme.setPrimaryButtonStyle(play);
    play.setToolTipText("Part 2 of the tutorial, on this map");
    play.addActionListener(e -> play());
    final JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    row.add(later, BorderLayout.WEST);
    row.add(play, BorderLayout.EAST);
    content.add(left(gap()));
    content.add(left(row));
    return content;
  }

  private JComponent endCard() {
    final JPanel content = column();
    content.add(header("Done"));
    content.add(progress());
    content.add(left(title("What a playable game needs")));
    final JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    if (centered()) {
      content.add(
          left(
              text(
                  "The next card lists what a playable game needs, what your map has of it, and"
                      + " the tool for each.",
                  CENTERED_TEXT_WIDTH)));
      row.add(gotItButton(), BorderLayout.EAST);
    } else {
      content.add(
          left(text("✓ marks what your map has. Each link opens the tool that makes it.")));
      content.add(left(needs()));
      final JPanel links = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      links.setOpaque(false);
      links.add(quiet("Home's guide", "Opens Home", () -> window.showTool("Home")));
      links.add(
          quiet(
              "Playbook",
              "The map makers' playbook in the user guide",
              () -> OpenFileUtility.openUrl(window, PLAYBOOK)));
      links.add(
          quiet("Publish", "Opens Publish", () -> window.showTool(PublishEditor.TITLE)));
      final JButton close = new JButton("Close");
      Theme.setPrimaryButtonStyle(close);
      close.addActionListener(e -> hide());
      row.add(links, BorderLayout.CENTER);
      row.add(close, BorderLayout.EAST);
    }
    content.add(left(gap()));
    content.add(left(row));
    return content;
  }

  // the list of what a game needs: as high as it is, up to a height it scrolls from
  private JComponent needs() {
    final JPanel list = new JPanel();
    list.setOpaque(false);
    list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
    for (final Need need : NEEDS) {
      final Optional<Boolean> has = need.has().map(h -> h.test(this));
      final JLabel name =
          new JLabel(has.map(h -> h ? "✓ " : "○ ").orElse("• ") + need.title());
      name.putClientProperty(FlatClientProperties.STYLE_CLASS, "semibold");
      if (has.orElse(false)) {
        name.setForeground(Theme.getSuccessColor());
      }
      final JPanel head = new JPanel(new BorderLayout());
      head.setOpaque(false);
      head.add(name, BorderLayout.CENTER);
      head.add(
          quiet(need.link() + " ›", "Opens " + need.link(), () -> need.open().accept(this)),
          BorderLayout.EAST);
      head.setMaximumSize(new Dimension(Integer.MAX_VALUE, head.getPreferredSize().height));
      list.add(left(head));
      final JLabel words = text(need.text(), NEEDS_WIDTH);
      words.setForeground(Theme.getSecondaryTextColor());
      words.setBorder(BorderFactory.createEmptyBorder(0, 0, Theme.GAP_S, 0));
      list.add(left(words));
    }
    final JScrollPane scroll =
        new JScrollPane(
            list,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    scroll.setOpaque(false);
    scroll.getViewport().setOpaque(false);
    scroll.getVerticalScrollBar().setUnitIncrement(16);
    scroll.setPreferredSize(
        new Dimension(TEXT_WIDTH, Math.min(list.getPreferredSize().height, NEEDS_HEIGHT)));
    scroll.setMaximumSize(new Dimension(Integer.MAX_VALUE, NEEDS_HEIGHT));
    return scroll;
  }

  private static JComponent gap() {
    final JPanel gap = new JPanel();
    gap.setOpaque(false);
    gap.setPreferredSize(new Dimension(0, Theme.GAP_XS));
    gap.setMaximumSize(new Dimension(Integer.MAX_VALUE, Theme.GAP_XS));
    return gap;
  }

  private static JPanel column() {
    final JPanel content = new JPanel();
    content.setOpaque(false);
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.getAccessibleContext().setAccessibleName("Tutorial");
    return content;
  }

  /** The card folded to one line, or open again; for the session, as the card's place is. */
  void fold() {
    folded = !folded;
    refresh();
  }

  /** Whether the card is folded to one line, eg for a test. */
  boolean isFolded() {
    return folded;
  }

  // "Lesson 2 of 13 · Paint the land ▴": a click opens the card, a drag moves it
  private JComponent foldedBar() {
    final JPanel content = column();
    final JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    final String line =
        isLesson() ? lessonOfPart() + " · " + LESSONS.get(at).title() : part() + " · Done";
    // the words a handle to drag, the small button opens the card
    row.add(new JLabel(line), BorderLayout.CENTER);
    final JButton open = new JButton("▴");
    Theme.setBorderlessButtonStyle(open);
    open.setToolTipText("Open the tutorial's card");
    open.getAccessibleContext().setAccessibleName("Open tutorial");
    open.addActionListener(e -> fold());
    row.add(open, BorderLayout.EAST);
    card.dragBy(row);
    content.add(left(row));
    return content;
  }

  private JComponent header(final String where) {
    final JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    row.add(Theme.newSecondaryLabel(part() + " · " + where), BorderLayout.CENTER);
    final JButton fold = new JButton("▾");
    Theme.setBorderlessButtonStyle(fold);
    fold.setToolTipText("Fold the card to one line; drag its header to move it");
    fold.getAccessibleContext().setAccessibleName("Fold tutorial");
    fold.addActionListener(e -> fold());
    final JButton quit = new JButton("×");
    Theme.setBorderlessButtonStyle(quit);
    quit.setToolTipText(
        "Quit tutorial: your map stays as it is; File › "
            + (partFrom() == 0 ? MENU_TITLE : PLAY_MENU_TITLE)
            + " goes on");
    quit.getAccessibleContext().setAccessibleName("Quit tutorial");
    quit.addActionListener(e -> quit());
    final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    buttons.setOpaque(false);
    buttons.add(fold);
    buttons.add(quit);
    row.add(buttons, BorderLayout.EAST);
    // a centered card stays in the middle: Got it sends it to its place, which a drag then moves
    if (!centered() && !isDrawn()) {
      card.dragBy(row);
    }
    return left(row);
  }

  private JComponent progress() {
    final int lessons = partTo() - partFrom();
    final JProgressBar bar = new JProgressBar(0, lessons);
    bar.setValue(isLesson() ? at - partFrom() : lessons);
    bar.getAccessibleContext()
        .setAccessibleName(isLesson() ? lessonOfPart() : "All " + lessons + " lessons done");
    bar.putClientProperty(FlatClientProperties.STYLE, "arc: 4");
    bar.setPreferredSize(new Dimension(TEXT_WIDTH, 4));
    bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, 4));
    final JPanel row = new JPanel(new BorderLayout());
    row.setOpaque(false);
    row.setBorder(BorderFactory.createEmptyBorder(2, 0, Theme.GAP_S, 0));
    row.add(bar);
    return left(row);
  }

  private static JLabel title(final String words) {
    final JLabel title = new JLabel(words);
    title.putClientProperty(FlatClientProperties.STYLE, "font: +2 $semibold.font");
    return title;
  }

  private static JLabel text(final String words) {
    return text(words, TEXT_WIDTH);
  }

  private static JLabel text(final String words, final int width) {
    final JLabel text =
        new JLabel(
            "<html><div style='width:"
                + Theme.htmlWidth(width)
                + "'>"
                + SearchList.escape(words)
                + "</div></html>");
    text.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_XS, 0, Theme.GAP_XS, 0));
    return text;
  }

  private static JButton quiet(final String text, final String tip, final Runnable action) {
    final JButton button = new JButton(text);
    Theme.setTertiaryButtonStyle(button);
    button.setToolTipText(tip);
    button.addActionListener(e -> action.run());
    return button;
  }

  private static <T extends JComponent> T left(final T part) {
    part.setAlignmentX(Component.LEFT_ALIGNMENT);
    return part;
  }

  // ---- what the checks and Do it for me use

  MapProject project() {
    return window.project();
  }

  Optional<DrawEditor> draw() {
    return window.drawing();
  }

  /**
   * The areas Done would make of the map as it is now: Draw's, when found for these files, else
   * looked for here in the background, so a lesson's check holds also while Draw shows another
   * step, eg after a resume; the ones found last until then.
   */
  private Optional<DrawAreas> areas() {
    final MapFiles files = project().getFiles();
    final Optional<DrawAreas> drawn = draw().flatMap(DrawEditor::areas).filter(a -> a.isOf(files));
    if (drawn.isPresent()) {
      known = drawn;
      return drawn;
    }
    if (known.filter(a -> a.isOf(files)).isEmpty()
        && searchedFor != files
        && files.picture().isPresent()
        && files.land().isPresent()) {
      searchedFor = files;
      final MapProject map = project();
      final Optional<DrawAreas> before = known;
      CompletableFuture.supplyAsync(() -> DrawAreas.of(map, files, before))
          .thenAccept(
              found ->
                  SwingUtilities.invokeLater(
                      () -> {
                        if (project() == map) {
                          known = Optional.of(found);
                          changed();
                        }
                      }));
    }
    return known;
  }

  // the areas found last, and the files a search runs for
  private Optional<DrawAreas> known = Optional.empty();
  private @Nullable MapFiles searchedFor;

  /** The area named so, if the map has one. */
  Optional<DrawAreas.Area> named(final String name) {
    return areas()
        .flatMap(
            found ->
                found.areas().stream()
                    // the territory once, by its biggest area, eg not by an island joined to it
                    .filter(
                        a ->
                            a.listed() && !a.numbered() && a.shown().name().equalsIgnoreCase(name))
                    .findFirst());
  }

  /**
   * The share of the template's country that the area of its name covers, 0 to 1, and of the
   * area's pixels that lie in the country, by the areas found last.
   */
  private double[] shares(final String country, final String name) {
    final Optional<Template> ready = readyTemplate();
    final Optional<DrawAreas.Area> area = named(name);
    final Optional<BufferedImage> numbers =
        known.flatMap(a -> a.layer().pixels());
    if (ready.isEmpty() || area.isEmpty() || numbers.isEmpty()) {
      return new double[2];
    }
    final Template template = ready.get();
    final short[] data =
        ((DataBufferUShort) numbers.get().getRaster().getDataBuffer()).getData();
    if (data.length != template.countryAt().length) {
      return new double[2];
    }
    final int index = COUNTRIES.indexOf(country) + 1;
    // every area of the territory, as Done makes one of those joined under its name
    final java.util.BitSet mine = new java.util.BitSet();
    known.orElseThrow().parts(area.get()).forEach(part -> mine.set(part.shown().number()));
    long inCountry = 0;
    long inArea = 0;
    for (int at = 0; at < data.length; at++) {
      if (mine.get(data[at] & 0xFFFF)) {
        inArea++;
        if (template.countryAt()[at] == index) {
          inCountry++;
        }
      }
    }
    return new double[] {
      inCountry / (double) Math.max(1, template.pixels()[index]),
      inCountry / (double) Math.max(1, inArea)
    };
  }

  /** Whether an area named after the country covers at least half of it in the template. */
  boolean countryNamed(final String country) {
    return shares(country, country)[0] >= 0.5;
  }

  /** Whether an area named Catalonia lies mostly in the template's Spain. */
  boolean cataloniaInSpain() {
    return shares("Spain", CATALONIA)[1] >= 0.5;
  }

  /**
   * Whether Done would make two sea zones of some size, a thousandth of the sheet each: a lake,
   * eg where the template leaves out Andorra, is no second zone, so a preview alone ends nothing.
   */
  boolean seaDivided() {
    return areas().filter(DrawAreas::dividesSea).isPresent();
  }

  /** Whether borders part the land into three of some size, a hundredth of the sheet each. */
  boolean landDivided() {
    return areasOf(Surface.LAND, 100) >= COUNTRIES.size();
  }

  // the territories Done would make on the side that have at least this part of the sheet
  private long areasOf(final Surface side, final int part) {
    return areas().map(found -> found.sized(side, part)).orElse(0L);
  }

  /** Whether the map has sea of some size for sea zones, a thousandth of the sheet. */
  boolean hasSea() {
    return areasOf(Surface.SEA, 1000) >= 1;
  }

  /** Whether at least half of the template's Mallorca is painted land. */
  boolean mallorcaPainted() {
    lookAtLand();
    return islandPixels > 0 && islandCovered >= 0.5 * islandPixels;
  }

  // the area Done would make at Mallorca, and the mainland's at Madrid, by the areas found last
  private Optional<DrawAreas.Area> areaAt(final Point2D.Double place) {
    return freshAreas().flatMap(found -> found.at(onMap(place.x, place.y)));
  }

  // the areas of the map as it is now, not those found last for another state of it
  private Optional<DrawAreas> freshAreas() {
    return areas()
        .filter(found -> found.isOf(project().getFiles()))
        .filter(found -> found.layer().pixels().isPresent());
  }

  /** Whether the land painted at Mallorca is one area with the mainland's. */
  boolean mallorcaOnMainland() {
    final Optional<DrawAreas.Area> island = areaAt(MALLORCA);
    return island.isPresent() && island.equals(areaAt(MADRID));
  }

  /**
   * Why Done would make no island of the land painted at Mallorca, with where to fix it: it ran
   * into the mainland, or is no land area Done keeps, eg too small. Empty for an island of its
   * own; no words while the areas are not found yet.
   */
  Optional<String> whyNoIsland() {
    final Optional<DrawAreas.Area> island = areaAt(MALLORCA);
    if (freshAreas().isEmpty()) {
      return Optional.of("");
    }
    if (island.filter(area -> area.shown().surface() == Surface.LAND).isEmpty()) {
      return Optional.of(
          "Done would not keep Mallorca as it is painted, eg as it is too small: open step 1,"
              + " Land and sea, and paint it over the template.");
    }
    return mallorcaOnMainland()
        ? Optional.of(
            "Mallorca has run into the mainland: open step 1, Land and sea, and paint Sea"
                + " between them.")
        : Optional.empty();
  }

  /**
   * Whether the area at Mallorca is land of the territory named Spain, by the areas Done would
   * make: joined to it.
   */
  boolean mallorcaInSpain() {
    return areaAt(MALLORCA)
        .filter(area -> area.shown().surface() == Surface.LAND)
        .filter(area -> named("Spain").filter(s -> s.first() == area.first()).isPresent())
        .isPresent();
  }

  // the template's Mallorca: its pixels, found once per template from the island's point over
  // Spain's, and how many of them are painted land
  private @Nullable Template islandOf;
  private java.util.BitSet island = new java.util.BitSet();
  private int islandPixels;
  private int islandCovered;

  private java.util.BitSet island(final Template template, final int width) {
    if (template != islandOf) {
      islandOf = template;
      island = new java.util.BitSet();
      final byte[] country = template.countryAt();
      final Point from = onMap(MALLORCA.x, MALLORCA.y);
      final java.util.ArrayDeque<Integer> open = new java.util.ArrayDeque<>();
      final int start = from.y * width + from.x;
      if (start >= 0 && start < country.length && country[start] == 1) {
        island.set(start);
        open.add(start);
      }
      while (!open.isEmpty()) {
        final int at = open.poll();
        final int left = at % width == 0 ? -1 : at - 1;
        final int right = (at + 1) % width == 0 ? -1 : at + 1;
        for (final int next : new int[] {at - width, at + width, left, right}) {
          if (next >= 0 && next < country.length && country[next] == 1 && !island.get(next)) {
            island.set(next);
            open.add(next);
          }
        }
      }
      islandPixels = island.cardinality();
    }
    return island;
  }

  /** The outline of the template's Mallorca on the map, to paint it as the Polygon does. */
  private List<Point> islandOutline() {
    final Point at = onMap(MALLORCA.x, MALLORCA.y);
    final List<Point> outline = new ArrayList<>();
    for (final GeoData.Region region :
        GeoData.drawing(threeCountries(), fit(project().getFiles().size())).countries()) {
      final java.awt.geom.PathIterator path = region.shape().getPathIterator(null, 0.5);
      final List<Point> ring = new ArrayList<>();
      final java.awt.Polygon polygon = new java.awt.Polygon();
      final double[] point = new double[6];
      for (; !path.isDone(); path.next()) {
        if (path.currentSegment(point) == java.awt.geom.PathIterator.SEG_CLOSE) {
          if (polygon.contains(at)) {
            outline.addAll(ring);
          }
          ring.clear();
          polygon.reset();
        } else {
          ring.add(new Point((int) Math.round(point[0]), (int) Math.round(point[1])));
          polygon.addPoint(ring.getLast().x, ring.getLast().y);
        }
      }
    }
    return outline;
  }

  // the template's land painted, and the land outside it, in pixels, once per land
  private @Nullable BufferedImage landLookedAt;
  private long landCovered;
  private long landOutside;
  private boolean waitingForTemplate;
  private boolean toldTemplateFailed;

  // the template's land in pixels; 0 while it is being made
  private long templateLand() {
    return readyTemplate().map(t -> (long) t.countryAt().length - t.pixels()[0]).orElse(0L);
  }

  /** Whether at least 70 % of the template's land is painted land. */
  boolean landCovered() {
    lookAtLand();
    return landCovered > 0 && landCovered >= 0.7 * templateLand();
  }

  /** Whether the land outside the template is under 30 % of its land. */
  boolean landInside() {
    lookAtLand();
    return landCovered > 0 && landOutside <= 0.3 * templateLand();
  }

  private void lookAtLand() {
    final Optional<BufferedImage> land = project().getFiles().land();
    final Optional<Template> ready = readyTemplate();
    if (land.isEmpty() || ready.isEmpty()) {
      landLookedAt = null;
      landCovered = 0;
      landOutside = 0;
      islandCovered = 0;
      return;
    }
    if (land.get() == landLookedAt) {
      return;
    }
    landLookedAt = land.get();
    final Template template = ready.get();
    final int width = land.get().getWidth();
    final int height = land.get().getHeight();
    final int[] row = new int[width];
    long covered = 0;
    long outside = 0;
    for (int y = 0; y < height; y++) {
      land.get().getRaster().getSamples(0, y, width, 1, 0, row);
      for (int x = 0; x < width; x++) {
        final int at = y * width + x;
        if (row[x] != 0 && at < template.countryAt().length) {
          if (template.countryAt()[at] != 0) {
            covered++;
          } else {
            outside++;
          }
        }
      }
    }
    landCovered = covered;
    landOutside = outside;
    islandCovered =
        (int)
            island(template, width).stream()
                .filter(at -> land.get().getRaster().getSample(at % width, at / width, 0) != 0)
                .count();
  }

  /** The guide's steps of the map as it is, worked out once per change. */
  private List<MapGuide.Step> guide() {
    lookAtGuide();
    return guide;
  }

  // the pairs of territories that touch without a connection, as Find neighbours again finds them
  private int unconnected() {
    lookAtGuide();
    return unconnected;
  }

  private void lookAtGuide() {
    final MapProject map = project();
    if (map.game() != guidedGame || map.getFiles() != guidedFiles) {
      guidedGame = map.game();
      guidedFiles = map.getFiles();
      guide = MapGuide.steps(map);
      unconnected =
          map.getFiles().hasOutlines()
              ? ConnectionsEditor.find(map.game(), map.getFiles().polygons()).missing().size()
              : 0;
    }
  }

  /** Whether the guide's step is done. */
  boolean stepDone(final MapGuide.Step.Id id) {
    return guide().stream().filter(s -> s.id() == id).anyMatch(MapGuide.Step::done);
  }

  /** The point of a longitude and latitude on the tutorial's map. */
  Point onMap(final double longitude, final double latitude) {
    final Point2D.Double at = fit(project().getFiles().size()).at(longitude, latitude);
    return new Point((int) Math.round(at.x), (int) Math.round(at.y));
  }

  // ---- the lessons

  /**
   * A lesson: what to do, in at most three lines of its card, and why, which only its new card
   * in the middle of the window says; its checks, the way to its controls, its work done for one,
   * and what its card rings while it stands in the middle, eg the tools it tells about.
   */
  record Lesson(
      String title,
      String text,
      String why,
      List<Check> checks,
      Optional<Way> way,
      Optional<Consumer<Tutorial>> doIt,
      Function<Tutorial, List<Component>> shows) {
    Lesson(
        final String title,
        final String text,
        final String why,
        final List<Check> checks,
        final Optional<Way> way,
        final Optional<Consumer<Tutorial>> doIt) {
      this(title, text, why, checks, way, doIt, t -> List.of());
    }
  }

  // a card of the rundown: it shows around, so nothing to do but Got it
  private static Lesson shown(
      final String title,
      final String text,
      final String why,
      final Function<Tutorial, List<Component>> shows) {
    return new Lesson(title, text, why, List.of(), Optional.empty(), Optional.empty(), shows);
  }

  /** How many lines the words take in a card's text of the width, eg for a test. */
  static int lines(final String words, final int width) {
    final JLabel label = text(words, width);
    final java.awt.Insets border = label.getInsets();
    return Math.round(
        (label.getPreferredSize().height - border.top - border.bottom)
            / (float) label.getFontMetrics(label.getFont()).getHeight());
  }

  /** The lines of the lesson's card at its place, and of its new card with the why. */
  static int[] lines(final Lesson lesson) {
    return new int[] {
      lines(lesson.text(), TEXT_WIDTH),
      lines(lesson.text(), CENTERED_TEXT_WIDTH)
          + (lesson.why().isEmpty() ? 0 : lines(lesson.why(), CENTERED_TEXT_WIDTH))
    };
  }

  /**
   * What a playable game needs, for the closing card: in a sentence, the tool that makes it, and
   * whether the map has it, where the editor can tell.
   */
  record Need(
      String title,
      String text,
      String link,
      Optional<Predicate<Tutorial>> has,
      Consumer<Tutorial> open) {
    // made in the tool of that title
    Need(final String title, final String text, final String tool) {
      this(title, text, tool, Optional.empty(), t -> t.window.showTool(tool));
    }

    Need(
        final String title, final String text, final String tool, final Predicate<Tutorial> has) {
      this(title, text, tool, Optional.of(has), t -> t.window.showTool(tool));
    }
  }

  static final List<Need> NEEDS =
      List.of(
          new Need(
              "Nations with land and capitals",
              "Every side owns land and has a capital, where it collects its income.",
              "Territories",
              t -> t.stepDone(MapGuide.Step.Id.LAND) && t.stepDone(MapGuide.Step.Id.CAPITALS)),
          new Need(
              "Income",
              "Territories with PUs per turn pay their owner each round.",
              "Territories",
              t -> hasIncome(t.project().game())),
          new Need(
              "Units at the start",
              "What each nation begins with, on the map.",
              "Territories",
              t -> t.stepDone(MapGuide.Step.Id.UNITS)),
          new Need(
              "Factories and buying",
              "Bought units are placed at a factory; Production says what a nation may buy and"
                  + " the prices.",
              "Production",
              t -> hasFactories(t.project().game())),
          new Need(
              "Turn order",
              "Who moves when, and the steps of a turn: buy, move, fight, place, collect.",
              "Turn order"),
          new Need(
              "Connections",
              "Units move only between territories that are connected.",
              "Connections",
              t -> t.stepDone(MapGuide.Step.Id.CONNECTIONS) && t.unconnected() == 0),
          new Need(
              "Victory",
              "What wins the game is set in Game options; Objectives give bonus income.",
              "Objectives"),
          new Need(
              "Game options",
              "The rules' switches, eg low luck or technology.",
              "Game options"),
          new Need(
              "Check and Play",
              "Check starts the game as TripleA does; Play opens it there.",
              "Check",
              Optional.of(t -> t.window.checkedWithoutProblems()),
              t -> t.window.followStep(MapGuide.Step.Id.CHECK)));

  /**
   * A check of a lesson: on the map, which an undo may take back and so open the lesson again, or
   * on what the editor shows, which the next lessons change; the control that does it, by its
   * accessible name; and, for what the lesson builds on, eg land to draw borders on, the words
   * its card says while it does not hold: what is missing and where to fix it.
   */
  record Check(
      String text,
      Kind kind,
      Predicate<Tutorial> holds,
      Function<Tutorial, Optional<String>> target,
      Function<Tutorial, Optional<String>> missing) {
    Check(
        final String text,
        final Kind kind,
        final Predicate<Tutorial> holds,
        final Function<Tutorial, Optional<String>> target) {
      this(text, kind, holds, target, t -> Optional.empty());
    }

    Check(
        final String text,
        final Kind kind,
        final Predicate<Tutorial> holds,
        final Optional<String> target) {
      this(text, kind, holds, t -> target);
    }

    /** The check with the words its card says while it does not hold. */
    Check saying(final Function<Tutorial, Optional<String>> words) {
      return new Check(text, kind, holds, target, words);
    }

    Check saying(final String words) {
      return saying(t -> Optional.of(words));
    }

    enum Kind {
      MAP,
      EDITOR
    }
  }

  /** Where to go first when the control is not in view: a control there, and the words. */
  record Way(String target, String words) {}

  // a check while drawing: once the drawing ended with Done, the drawing's lessons hold
  private static Check drawing(
      final String text,
      final Check.Kind kind,
      final Predicate<DrawEditor> holds,
      final Optional<String> target) {
    return new Check(text, kind, t -> t.draw().map(holds::test).orElse(true), target);
  }

  private static Check stepOpen(final DrawEditor.Step step, final String words) {
    final int number = step.ordinal() + 1;
    return drawing(
        words,
        Check.Kind.EDITOR,
        d -> d.chosenStep() == step,
        Optional.of("Step " + number + ": " + stepTitle(step)));
  }

  private static String stepTitle(final DrawEditor.Step step) {
    return step.title();
  }

  // an area named after the country over at least half of it in the template
  private static Check nameCheck(final String country) {
    return new Check(
        "Name " + country + " over its country",
        Check.Kind.MAP,
        t -> t.draw().isEmpty() || t.countryNamed(country),
        Tutorial::namingTool);
  }

  /**
   * The Pen until the land is divided, then Name territories above the map; once the tool is
   * on, the pill, which says what to do on the map.
   */
  private static Optional<String> namingTool(final Tutorial t) {
    if (t.draw().isPresent() && !t.landDivided()) {
      return t.draw()
          .map(
              d ->
                  d.chosenMode() == DrawEditor.Mode.PAINT
                          && d.chosenTools().paint() == DrawEditor.Paint.BORDER
                          && List.of(DrawEditor.Tool.BRUSH, DrawEditor.Tool.LINE)
                              .contains(d.chosenTools().tool())
                      ? PILL
                      : "Pen");
    }
    return t.draw()
        .map(d -> d.chosenMode() == DrawEditor.Mode.NAMES ? PILL : "Name territories");
  }

  // the Line until Spain is cut in two, then the naming tool; each, once on, gives way to the pill
  private static Optional<String> dividingTool(final Tutorial t) {
    if (t.named(CATALONIA).isPresent()) {
      return Optional.empty();
    }
    if (t.areasOf(Surface.LAND, 200) > COUNTRIES.size()) {
      return t.draw()
          .map(d -> d.chosenMode() == DrawEditor.Mode.NAMES ? PILL : "Name territories");
    }
    return t.draw()
        .map(
            d ->
                d.chosenMode() == DrawEditor.Mode.PAINT
                        && d.chosenTools()
                            .equals(
                                new DrawEditor.Choice(
                                    DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE))
                    ? PILL
                    : "Line");
  }

  // Territories' Paint above the map until a brush of the kind is on, then the pill
  private static Optional<String> brush(final Tutorial t, final String kind) {
    return Optional.of(
        t.find("Paint").isPresent()
                && t.window
                    .territoriesTool()
                    .flatMap(TerritoriesEditor::paintingKind)
                    .filter(kind::equals)
                    .isPresent()
            ? PILL
            : "Paint");
  }

  /**
   * In Territories the way to Add units for a territory that needs them: Select while a brush is
   * on, the list while none is chosen, back to it from a territory that needs none, else Add
   * units in its panel.
   */
  private static Optional<String> addUnits(final Tutorial t, final Predicate<String> needs) {
    final Optional<TerritoriesEditor> tool =
        t.window.territoriesTool().filter(shown -> t.find("Select").isPresent());
    if (tool.isEmpty()) {
      return Optional.of("Add units");
    }
    if (tool.get().paintingKind().isPresent()) {
      return Optional.of("Select");
    }
    final Optional<String> chosen = tool.get().chosenTerritory();
    return Optional.of(
        chosen.isEmpty() ? LIST : chosen.filter(needs).isPresent() ? "Add units" : ALL_TERRITORIES);
  }

  private static final String ALL_TERRITORIES = "← All territories";

  // step 1's row, then in step 1 the paint to choose, then the pill: where land and sea are
  // painted
  private static Optional<String> toPaint(final Tutorial t, final String paint) {
    return t.draw()
        .map(
            d ->
                d.chosenStep() != DrawEditor.Step.LAND_AND_SEA
                    ? STEP_1
                    : d.chosenMode() == DrawEditor.Mode.PAINT
                            && d.chosenTools().paint().name().equalsIgnoreCase(paint)
                        ? PILL
                        : paint);
  }

  private static final String STEP_1 = "Step 1: " + DrawEditor.Step.LAND_AND_SEA.title();

  // land to draw borders on: Paint the land's check, for a lesson after it
  private static final Check LAND_PAINTED =
      new Check(
              "Paint the land first (step 1)",
              Check.Kind.MAP,
              t -> t.draw().isEmpty() || t.landCovered(),
              t -> toPaint(t, "Land"))
          .saying(
              "The land is not painted yet: open step 1, Land and sea, and paint it over the"
                  + " template, then come back to step 2.");

  // Spain as a territory of its own, for the lessons that change it
  private static Check spainNamed() {
    return nameCheck("Spain")
        .saying(
            "No territory is named Spain yet: draw its borders, then choose Names, click it and"
                + " type its name.");
  }

  private static Way wayTo(final DrawEditor.Step step) {
    final int number = step.ordinal() + 1;
    return new Way(
        "Step " + number + ": " + stepTitle(step),
        "Not in view: open step "
            + number
            + ", "
            + stepTitle(step)
            + ", in the panel at the right first.");
  }

  private static void onDraw(final Tutorial t, final Consumer<DrawEditor> work) {
    t.draw().ifPresent(work);
  }

  private static final String CATALONIA = "Catalonia";

  private static final Way TO_TERRITORIES =
      new Way("Territories", "Not in view: open Territories in the sidebar at the left first.");

  /**
   * The lessons of both parts in order: "Draw your map" up to Done, then, from Paint, "Make it
   * playable". Each says where its control is, in the words of {@link #PLACES}, then what to do;
   * its checks read as the list of what to do, in that order.
   */
  static final List<Lesson> LESSONS =
      List.of(
          new Lesson(
              "Welcome",
              "You will draw a small map of Spain, Portugal and France here, step by step, in"
                  + " the editor itself.",
              "A TripleA map is a picture with territories, sea zones and a game's rules. This"
                  + " part draws it; part 2 makes it a game.",
              List.of(),
              Optional.empty(),
              Optional.empty()),
          shown(
              "The template",
              "The faint picture on the sheet is a template to paint over: Spain, Portugal and"
                  + " France.",
              "It is Draw's reference picture, set in the Reference card in the panel at the"
                  + " right, and never becomes part of your map.",
              t -> t.draw().map(d -> List.<Component>of(d.referenceLine())).orElse(List.of())),
          shown(
              "The tools",
              "Above the map stand the step that is on and its tools.",
              "The pill over the map says what the chosen tool does and what comes of it.",
              t -> t.window.mapToolbar()),
          shown(
              "The steps",
              "The panel at the right lists the five steps in their order; a ✓ marks one with"
                  + " something drawn.",
              "Done, the last, makes the territories.",
              t -> t.draw().map(DrawEditor::stepRows).orElse(List.of())),
          new Lesson(
              "Paint the land",
              "Above the map, choose Land and the Brush and paint over the template, the islands"
                  + " too, eg Mallorca.",
              "Step 1 paints areas; the coast draws itself. The Bucket fills an area, the Polygon"
                  + " what its outline holds.",
              List.of(
                  stepOpen(DrawEditor.Step.LAND_AND_SEA, "Open step 1, Land and sea (panel)"),
                  new Check(
                      "Paint most of the template's land",
                      Check.Kind.MAP,
                      t -> t.draw().isEmpty() || t.landCovered(),
                      t -> toPaint(t, "Land")),
                  new Check(
                      "Keep little land outside it",
                      Check.Kind.MAP,
                      t -> t.draw().isEmpty() || t.landInside(),
                      t -> toPaint(t, "Sea"))),
              Optional.of(wayTo(DrawEditor.Step.LAND_AND_SEA)),
              Optional.of(
                  t ->
                      onDraw(
                          t,
                          d -> {
                            d.chooseStep(DrawEditor.Step.LAND_AND_SEA);
                            d.drawGeo(
                                countries(
                                    t.project().getFiles().size(),
                                    Set.of(GeoData.Part.LAND)));
                          }))),
          new Lesson(
              "Draw the borders",
              "Above the map, draw the three countries' borders with the Pen or the Line. Then"
                  + " Names: click a country, type its name.",
              "Step 2 draws lines: every closed area becomes a territory.",
              List.of(
                  LAND_PAINTED,
                  stepOpen(DrawEditor.Step.TERRITORIES, "Open step 2, Territories (panel)"),
                  nameCheck("Spain"),
                  nameCheck("Portugal"),
                  nameCheck("France")),
              Optional.of(wayTo(DrawEditor.Step.TERRITORIES)),
              Optional.of(
                  t ->
                      onDraw(
                          t,
                          d -> {
                            d.chooseStep(DrawEditor.Step.TERRITORIES);
                            d.drawGeo(
                                countries(
                                    t.project().getFiles().size(),
                                    Set.of(GeoData.Part.TERRITORIES)));
                          }))),
          new Lesson(
              "Divide a country",
              "Above the map, choose the Line and draw around Spain's north-east. Name the new"
                  + " part Catalonia.",
              "A line across a territory makes two of it. Move bends a border later.",
              List.of(
                  spainNamed(),
                  new Check(
                      "Cut off Catalonia and name it",
                      Check.Kind.MAP,
                      t -> t.draw().isEmpty() || t.cataloniaInSpain(),
                      Tutorial::dividingTool)),
              Optional.of(wayTo(DrawEditor.Step.TERRITORIES)),
              Optional.of(Tutorial::divideSpain)),
          new Lesson(
              "Join an island",
              "Mallorca belongs to Spain: above the map choose Join, click the island, then"
                  + " click Spain.",
              "Done then makes one territory of both. The other islands join the same way.",
              List.of(
                  new Check(
                          "Paint Mallorca as land (step 1)",
                          Check.Kind.MAP,
                          t -> t.draw().isEmpty() || t.mallorcaPainted(),
                          t -> toPaint(t, "Land"))
                      .saying(
                          "Mallorca is not painted yet: open step 1, Land and sea, and paint it"
                              + " over the template, then come back to step 2."),
                  new Check(
                          "Keep Mallorca an island of its own",
                          Check.Kind.MAP,
                          t -> t.draw().isEmpty() || t.whyNoIsland().isEmpty(),
                          t -> toPaint(t, t.mallorcaOnMainland() ? "Sea" : "Land"))
                      .saying(Tutorial::whyNoIsland),
                  new Check(
                          "Join Mallorca to Spain (Join)",
                          Check.Kind.MAP,
                          t -> t.draw().isEmpty() || t.mallorcaInSpain(),
                          // without a Spain its name first; then Join above the map, and once
                          // it is on the pill, as the clicks are on the map
                          t ->
                              t.named("Spain").isEmpty()
                                  ? namingTool(t)
                                  : t.draw()
                                      .map(
                                          d ->
                                              d.chosenMode() == DrawEditor.Mode.JOIN
                                                  ? PILL
                                                  : "Join"))
                      .saying(
                          t ->
                              t.named("Spain").isPresent()
                                  ? Optional.empty()
                                  : Optional.of(
                                      "No territory is named Spain yet: choose Names, click"
                                          + " Spain and type its name."))),
              Optional.of(wayTo(DrawEditor.Step.TERRITORIES)),
              Optional.of(Tutorial::joinMallorca)),
          new Lesson(
              "Sea zones",
              "In the panel at the right, open step 3 and press Fill sea. Its preview counts the"
                  + " zones; Apply is in the pill over the map.",
              "Cell size makes more or fewer zones. Ships move from sea zone to sea zone.",
              List.of(
                  new Check(
                          "Have sea on the map (step 1)",
                          Check.Kind.MAP,
                          t -> t.draw().isEmpty() || t.hasSea(),
                          t -> toPaint(t, "Sea"))
                      .saying(
                          "The map has no sea to divide: open step 1, Land and sea, and paint Sea"
                              + " around the land, then come back to step 3."),
                  stepOpen(DrawEditor.Step.SEA_ZONES, "Open step 3, Sea zones (panel)"),
                  // EDITOR, as the points are Draw's: a resume must not open it again
                  new Check(
                      "Preview the zones (Fill sea, panel)",
                      Check.Kind.EDITOR,
                      t ->
                          t.draw()
                                  .filter(d -> d.points().isEmpty() && d.proposedPoints().isEmpty())
                                  .isEmpty()
                              || t.seaDivided(),
                      Optional.of("Fill sea")),
                  new Check(
                      "Divide the sea (Apply, pill)",
                      Check.Kind.EDITOR,
                      t -> t.draw().isEmpty() || t.seaDivided(),
                      Optional.of("Apply"))),
              Optional.of(wayTo(DrawEditor.Step.SEA_ZONES)),
              Optional.of(
                  t ->
                      onDraw(
                          t,
                          d -> {
                            d.chooseStep(DrawEditor.Step.SEA_ZONES);
                            d.chooseCellSize(250);
                            if (d.points().isEmpty()) {
                              d.proposeFill(Surface.SEA);
                              // after the points, as both wait for the picture held
                              d.whenHeld(d::applyProposal);
                            } else {
                              // points of an earlier try: their borders
                              d.choosePoints();
                              d.whenHeld(d::drawPoints);
                            }
                          }))),
          new Lesson(
              "A look",
              "Optional: in step 4 choose Labels & pictures above the map, then Add stamp ▾ ›"
                  + " Capital, and click on Madrid.",
              "Terrain, labels and stamps are look only: the game shows them in the relief.",
              List.of(
                  stepOpen(DrawEditor.Step.LOOK, "Open step 4, Look (panel)"),
                  new Check(
                      "Put a Capital stamp on the map",
                      Check.Kind.MAP,
                      t -> t.draw().isEmpty() || hasCapitalStamp(t.project()),
                      // Labels & pictures, then the add buttons beside it, then the click on
                      // the map, which the pill says
                      t ->
                          t.draw()
                              .map(
                                  d ->
                                      d.chosenMode() != DrawEditor.Mode.LABELS
                                          ? "Labels & pictures"
                                          : d.isPlacing() ? PILL : "Add stamp"))),
              Optional.of(wayTo(DrawEditor.Step.LOOK)),
              Optional.of(
                  t ->
                      onDraw(
                          t,
                          d -> {
                            d.chooseStep(DrawEditor.Step.LOOK);
                            if (!hasCapitalStamp(t.project())) {
                              d.startStamp(Labels.Stamp.Kind.CAPITAL);
                              d.overlay.clicked(t.onMap(MADRID.x, MADRID.y));
                            }
                          }))),
          new Lesson(
              "Done",
              "In the header at the top right, press Done: make territories. Its dialog sums up"
                  + " what it makes; Make territories takes it.",
              "The template stays out of the map.",
              List.of(
                  new Check(
                      "Make the territories (Done, header)",
                      Check.Kind.EDITOR,
                      t -> t.draw().isEmpty() && t.project().getFiles().hasOutlines(),
                      Optional.of("Done: make territories"))),
              Optional.empty(),
              Optional.of(
                  t ->
                      t.find("Done: make territories")
                          .map(AbstractButton.class::cast)
                          .ifPresent(AbstractButton::doClick))),
          new Lesson(
              "Paint",
              "Open Territories in the sidebar at the left, press Paint ▾ above the map and"
                  + " choose any brush, eg PUs per turn.",
              "Paint is the main tool from here on: a brush gives every territory you drag"
                  + " across an owner, PUs, units and more.",
              List.of(
                  new Check(
                      "Choose a brush (Paint ▾, above the map)",
                      Check.Kind.EDITOR,
                      t ->
                          t.window
                              .territoriesTool()
                              .filter(TerritoriesEditor::isPainting)
                              .isPresent(),
                      Optional.of("Paint"))),
              Optional.of(TO_TERRITORIES),
              Optional.of(
                  t -> {
                    t.window.showTool("Territories");
                    // a brush that needs no nation yet
                    t.window.territoriesTool().ifPresent(tool -> tool.paintPus(Tutorial.INCOME));
                  })),
          new Lesson(
              "Nations",
              "Open Nations in the sidebar at the left and press + Add nation… twice, eg for"
                  + " Spanish and French.",
              "Type the name in its dialog. Nations are the sides that play; each gets a color"
                  + " of its own.",
              List.of(
                  new Check(
                      "Add two nations (Nations, sidebar)",
                      Check.Kind.MAP,
                      t -> MapXml.nations(t.project().game()).size() >= 2,
                      Optional.of("Add nation…"))),
              Optional.of(
                  new Way("Nations", "Not in view: open Nations in the sidebar at the left first.")),
              Optional.of(Tutorial::addNations)),
          new Lesson(
              "Give land",
              "Above the map: Paint ▾ › Owner › a nation, then drag across its land. Do so for"
                  + " each nation.",
              "The pill over the map says whose land you paint. Land pays its owner and is where"
                  + " its units stand at the start.",
              List.of(
                  new Check(
                      "Give every nation land (Paint ▾ › Owner)",
                      Check.Kind.MAP,
                      t -> t.stepDone(MapGuide.Step.Id.LAND),
                      t -> brush(t, "Owner"))),
              Optional.of(TO_TERRITORIES),
              Optional.of(Tutorial::giveLand)),
          new Lesson(
              "Capitals",
              "Above the map: Paint ▾ › Capital, then click one territory of each nation.",
              "A nation collects its income in its capital.",
              List.of(
                  new Check(
                      "A capital for every nation with land",
                      Check.Kind.MAP,
                      t -> t.stepDone(MapGuide.Step.Id.CAPITALS),
                      t -> brush(t, "Capital"))),
              Optional.of(TO_TERRITORIES),
              Optional.of(Tutorial::markCapitals)),
          new Lesson(
              "Income",
              "Above the map: Paint ▾ › PUs per turn › a value, then drag across land of each"
                  + " nation.",
              "Land pays its owner these PUs each round; they buy new units.",
              List.of(
                  new Check(
                      "Give every nation income",
                      Check.Kind.MAP,
                      t -> withoutIncome(t.project().game()).isEmpty(),
                      t -> brush(t, "PUs"))),
              Optional.of(TO_TERRITORIES),
              Optional.of(Tutorial::giveIncome)),
          new Lesson(
              "Units",
              "Click a territory of each nation, then press + Add units in the panel at the"
                  + " right. Or paint them: Paint ▾ › Units.",
              "The units on the map are what the players start with.",
              List.of(
                  new Check(
                      "Units of each nation on the map",
                      Check.Kind.MAP,
                      t ->
                          t.stepDone(MapGuide.Step.Id.UNITS)
                              && withoutUnits(t.project().game()).isEmpty(),
                      t ->
                          addUnits(
                              t,
                              territory ->
                                  MapXml.owner(t.project().game(), territory)
                                      .filter(withoutUnits(t.project().game())::contains)
                                      .isPresent()))),
              Optional.of(TO_TERRITORIES),
              Optional.of(Tutorial::placeUnits)),
          new Lesson(
              "Factories",
              "Click each nation's capital, then press + Add units in the panel at the right"
                  + " and add one factory.",
              "Units a nation buys are placed where it has a factory.",
              List.of(
                  new Check(
                      "A factory in each capital",
                      Check.Kind.MAP,
                      t -> withoutFactory(t.project().game()).isEmpty(),
                      t ->
                          addUnits(
                              t,
                              territory ->
                                  MapXml.isCapital(t.project().game(), territory)
                                      && MapXml.owner(t.project().game(), territory)
                                          .filter(withoutFactory(t.project().game())::contains)
                                          .isPresent()))),
              Optional.of(TO_TERRITORIES),
              Optional.of(Tutorial::placeFactories)),
          new Lesson(
              "Neighbours",
              "Open Connections in the sidebar at the left and press Find neighbours again…."
                  + " Tick the pairs it lists, then Change connections.",
              "Units move only between connected territories.",
              List.of(
                  new Check(
                      "Connect all that touch (Connections)",
                      Check.Kind.MAP,
                      t -> t.stepDone(MapGuide.Step.Id.CONNECTIONS) && t.unconnected() == 0,
                      Optional.of("Find neighbours again…"))),
              Optional.of(
                  new Way(
                      "Connections",
                      "Not in view: open Connections in the sidebar at the left first.")),
              Optional.of(Tutorial::connectNeighbours)),
          new Lesson(
              "Check, save, play",
              "In the header at the top right, press Save, then Check (F6), then Play.",
              "Check loads and starts the game as TripleA does; Play opens it there. Do it for"
                  + " me saves and checks; Play is yours.",
              List.of(
                  new Check(
                      "Save (header)",
                      Check.Kind.EDITOR,
                      t -> !t.project().hasUnsavedChanges(),
                      Optional.of("Save")),
                  new Check(
                      "Check without problems (header)",
                      Check.Kind.EDITOR,
                      t -> t.window.checkedWithoutProblems(),
                      Optional.of("Check")),
                  new Check(
                      "Play in TripleA (header)",
                      Check.Kind.EDITOR,
                      t -> t.window.playStarted(),
                      Optional.of("Play"))),
              Optional.empty(),
              Optional.of(
                  t -> {
                    t.window.save();
                    t.window.followStep(MapGuide.Step.Id.CHECK);
                  })));

  // part 2's first lesson: those before it draw the map, up to Done
  private static final int PLAY_FROM = indexOf("Paint");

  // the tutorial's nations, one for Iberia, one for France
  private static final List<String> NATIONS = List.of("Spanish", "French");

  // the two nations, if need be, as Add nation adds them
  private static void addNations(final Tutorial t) {
    t.window.showTool("Nations");
    final MapProject map = t.project();
    for (final String nation : NATIONS) {
      if (MapXml.nations(map.game()).size() < 2 && !MapXml.nations(map.game()).contains(nation)) {
        map.addNation(nation, Optional.empty());
      }
    }
  }

  /**
   * Each nation without land gets land by the owner brush: the last one France's (by name, else
   * the last land without an owner), the first one the rest without an owner.
   */
  private static void giveLand(final Tutorial t) {
    t.window.followStep(MapGuide.Step.Id.LAND);
    final MapProject map = t.project();
    final List<String> landless = MapGuide.withoutLand(map.game());
    t.window
        .territoriesTool()
        .ifPresent(
            territories -> {
              for (int i = landless.size() - 1; i >= 0; i--) {
                final Game game = map.game();
                final List<String> free =
                    MapXml.territories(game).stream()
                        .filter(n -> !MapXml.isWater(game, n))
                        .filter(n -> MapXml.owner(game, n).isEmpty())
                        .toList();
                if (free.isEmpty()) {
                  return;
                }
                final List<String> france =
                    free.stream().filter(n -> n.contains("France")).toList();
                final List<String> given =
                    i == 0 ? free : france.isEmpty() ? List.of(free.getLast()) : france;
                territories.paintOwner(landless.get(i));
                territories.paintStroke(given);
              }
              territories.select();
            });
  }

  // each nation's capital clicked with the Capital brush: its country's territory, else its first
  private static void markCapitals(final Tutorial t) {
    t.window.followStep(MapGuide.Step.Id.CAPITALS);
    final MapProject map = t.project();
    t.window
        .territoriesTool()
        .ifPresent(
            territories -> {
              for (final String nation : MapGuide.withoutCapital(map)) {
                final List<String> owned = owned(map.game(), nation);
                owned.stream()
                    .filter(COUNTRIES::contains)
                    .findFirst()
                    .or(() -> owned.stream().findFirst())
                    .ifPresent(territory -> territories.clickOnMap(territory, new Point()));
              }
              territories.select();
            });
  }

  // two of the first unit type, infantry if the game has it, in each nation's capital or first land
  private static void placeUnits(final Tutorial t) {
    t.window.followStep(MapGuide.Step.Id.UNITS);
    final MapProject map = t.project();
    final List<String> types = MapXml.unitTypes(map.game());
    if (types.isEmpty()) {
      return;
    }
    final String type = types.contains("infantry") ? "infantry" : types.getFirst();
    for (final String nation : withoutUnits(map.game())) {
      final List<String> owned = owned(map.game(), nation);
      owned.stream()
          .filter(n -> MapXml.isCapital(map.game(), n))
          .findFirst()
          .or(() -> owned.stream().findFirst())
          .ifPresent(
              territory ->
                  map.edit(g -> MapXml.withUnits(g, territory, nation, type, 2)));
    }
  }

  // what Do it for me paints as a territory's PUs per turn
  private static final int INCOME = 3;

  /** The nations with land none of which pays PUs per turn. */
  static List<String> withoutIncome(final Game game) {
    return MapXml.nations(game).stream()
        .filter(n -> !owned(game, n).isEmpty())
        .filter(n -> owned(game, n).stream().allMatch(t -> MapXml.production(game, t) <= 0))
        .toList();
  }

  // some nation has land, and each that has gets PUs from it
  private static boolean hasIncome(final Game game) {
    return MapXml.nations(game).stream().anyMatch(n -> !owned(game, n).isEmpty())
        && withoutIncome(game).isEmpty();
  }

  // some nation has a capital, and each that has one has a factory in it
  private static boolean hasFactories(final Game game) {
    return MapXml.nations(game).stream().anyMatch(n -> !capitals(game, n).isEmpty())
        && !producers(game).isEmpty()
        && withoutFactory(game).isEmpty();
  }

  // the land of the nations without income painted with the PUs brush, as a drag across it does
  private static void giveIncome(final Tutorial t) {
    t.window.showTool("Territories");
    final MapProject map = t.project();
    t.window
        .territoriesTool()
        .ifPresent(
            territories -> {
              final List<String> land =
                  withoutIncome(map.game()).stream()
                      .flatMap(n -> owned(map.game(), n).stream())
                      .toList();
              if (!land.isEmpty()) {
                territories.paintPus(INCOME);
                territories.paintStroke(land);
              }
              territories.select();
            });
  }

  /** The game's unit types that produce units: factories, as TripleA reads them. */
  static List<String> producers(final Game game) {
    return MapXml.unitTypes(game).stream()
        .filter(
            type ->
                MapXml.unitFlag(game, type, "canProduceUnits")
                    || MapXml.unitFlag(game, type, "isFactory"))
        .toList();
  }

  /**
   * The nations with a capital that have no factory of theirs in one; none in a game without a
   * unit type that produces.
   */
  static List<String> withoutFactory(final Game game) {
    final List<String> producers = producers(game);
    if (producers.isEmpty()) {
      return List.of();
    }
    return MapXml.nations(game).stream()
        .filter(n -> !capitals(game, n).isEmpty())
        .filter(
            n ->
                MapXml.placements(game).stream()
                    .noneMatch(
                        p ->
                            p.getQuantity() > 0
                                && n.equals(p.getOwner())
                                && producers.contains(p.getUnitType())
                                && capitals(game, n).contains(p.getTerritory())))
        .toList();
  }

  private static List<String> capitals(final Game game, final String nation) {
    return owned(game, nation).stream().filter(t -> MapXml.isCapital(game, t)).toList();
  }

  // a factory in the capital of each nation without one, as Add units adds it; the first shown
  private static void placeFactories(final Tutorial t) {
    t.window.showTool("Territories");
    final MapProject map = t.project();
    final List<String> without = withoutFactory(map.game());
    without.stream()
        .findFirst()
        .map(n -> capitals(map.game(), n).getFirst())
        .ifPresent(
            capital ->
                t.window
                    .territoriesTool()
                    .ifPresent(
                        territories -> {
                          territories.select();
                          territories.show(capital);
                        }));
    if (without.isEmpty()) {
      return;
    }
    // without a unit type that produces no nation is without
    final String factory = producers(map.game()).getFirst();
    // one step, so one undo takes all of them back
    map.edit(
        g -> {
          Game game = g;
          for (final String nation : without) {
            game = MapXml.withUnits(game, capitals(game, nation).getFirst(), nation, factory, 1);
          }
          return game;
        });
  }

  // the pairs that touch connected, as Find neighbours again's Change connections does
  private static void connectNeighbours(final Tutorial t) {
    t.window.showTool("Connections");
    final MapProject map = t.project();
    final ConnectionsEditor.Found found =
        ConnectionsEditor.find(map.game(), map.getFiles().polygons());
    if (!found.missing().isEmpty()) {
      map.edit(g -> ConnectionsEditor.applied(g, found.missing(), List.of()));
    }
  }

  private static List<String> owned(final Game game, final String nation) {
    return MapXml.territories(game).stream()
        .filter(n -> !MapXml.isWater(game, n))
        .filter(n -> MapXml.owner(game, n).filter(nation::equals).isPresent())
        .toList();
  }

  /** The nations with land that own no units on the map. */
  static List<String> withoutUnits(final Game game) {
    final Set<String> withUnits =
        MapXml.placements(game).stream()
            .filter(p -> p.getQuantity() > 0)
            .map(UnitPlacement::getOwner)
            .filter(java.util.Objects::nonNull)
            .collect(Collectors.toSet());
    return MapXml.nations(game).stream()
        .filter(n -> !owned(game, n).isEmpty())
        .filter(n -> !withUnits.contains(n))
        .toList();
  }

  private static boolean hasCapitalStamp(final MapProject map) {
    return map.getFiles().labels().orElse(List.of()).stream()
        .anyMatch(i -> i instanceof Labels.Stamp s && s.kind() == Labels.Stamp.Kind.CAPITAL);
  }

  /**
   * Mallorca made part of Spain as Join's two clicks do: its area carries Spain's name instead
   * of its own, one step, after the island is painted if it is not, one step before. By the
   * areas found here, as Draw looks for its own in the background.
   */
  private static void joinMallorca(final Tutorial t) {
    onDraw(
        t,
        d -> {
          if (!t.mallorcaPainted()) {
            // the island first, as the Polygon paints it over the template
            final List<Point> outline = t.islandOutline();
            if (outline.size() >= 3) {
              d.chooseStep(DrawEditor.Step.LAND_AND_SEA);
              d.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.POLYGON);
              d.outlined(outline);
            }
          }
          if (d.chosenStep() != DrawEditor.Step.TERRITORIES) {
            d.chooseStep(DrawEditor.Step.TERRITORIES);
          }
          d.chooseJoin();
          final MapProject map = t.project();
          final DrawAreas found = DrawAreas.of(map, map.getFiles(), Optional.empty());
          final Optional<DrawAreas.Area> island =
              found
                  .at(t.onMap(MALLORCA.x, MALLORCA.y))
                  .filter(area -> area.shown().surface() == Surface.LAND);
          final Optional<DrawAreas.Area> spain =
              found.areas().stream()
                  .filter(a -> a.listed() && !a.numbered())
                  .filter(a -> a.shown().name().equalsIgnoreCase("Spain"))
                  .findFirst();
          if (island.isEmpty() || spain.isEmpty() || island.get().first() == spain.get().first()) {
            return;
          }
          final List<MapFiles.NameHint> hints = new ArrayList<>(map.getFiles().nameHints());
          hints.removeIf(
              hint ->
                  hint.surface() == Surface.LAND
                      && found.at(hint.at()).filter(island.get()::equals).isPresent());
          hints.add(
              new MapFiles.NameHint(spain.get().shown().name(), island.get().at(), Surface.LAND));
          map.editFiles(f -> f.withNameHints(hints));
        });
  }

  // a line around north-east Spain from the French border to the sea, then the part named
  private static void divideSpain(final Tutorial t) {
    onDraw(
        t,
        d -> {
          if (d.chosenStep() != DrawEditor.Step.TERRITORIES) {
            d.chooseStep(DrawEditor.Step.TERRITORIES);
          }
          final MapProject map = t.project();
          if (t.named(CATALONIA).isEmpty()) {
            map.getFiles()
                .picture()
                .ifPresent(
                    picture ->
                        BorderTools.drawSnapped(
                            t.window,
                            map,
                            picture,
                            List.of(t.onMap(0.6, 42.7), t.onMap(1.0, 41.6), t.onMap(0.9, 40.9)),
                            MapPicture.lineStyle(picture),
                            0.2));
          }
          final DrawAreas found = DrawAreas.of(map, map.getFiles(), Optional.empty());
          found
              .at(t.onMap(2.0, 41.9))
              .filter(a -> !a.shown().name().equals(CATALONIA))
              .ifPresent(area -> d.nameArea(area, CATALONIA));
        });
  }
}
