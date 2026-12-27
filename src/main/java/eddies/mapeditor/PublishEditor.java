package eddies.mapeditor;

import com.formdev.flatlaf.util.UIScale;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MapChecks.Problem;
import eddies.mapeditor.MapFolder.MapDetails;
import eddies.mapeditor.Theme.Status;
import games.strategy.engine.framework.ui.GameNotesView;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.WindowConstants;
import javax.swing.border.Border;
import lombok.extern.slf4j.Slf4j;
import org.triplea.awt.OpenFileUtility;
import org.triplea.map.data.elements.Game;
import org.triplea.map.description.file.MapDescriptionYaml;
import org.triplea.swing.SwingComponents;

/**
 * What a map needs before players can download it: its name and version in map.yml, the
 * description and the preview picture the list of maps shows, a list of what is still missing, each
 * with the button that fixes it, and the steps of TripleA's upload guide. The editor does no git:
 * it leads there. All of it is written at once, outside undo, with ".bak", as the other map.yml
 * changes are.
 */
@Slf4j
final class PublishEditor implements Editor {
  static final String TITLE = "Publish";
  // a wide screen fills; the texts stay readable at their own width
  private static final int MAX_WIDTH = 1600;
  private static final int TEXT_WIDTH = 640;
  private static final int HINT_WIDTH = 400;
  private static final int DESCRIPTION_HEIGHT = 260;
  // how long Write it marks the Description box
  private static final int MARK_MILLIS = 1500;
  private static final int PREVIEW_WIDTH = 240;
  static final String PREVIEW = "preview";
  static final String PREVIEW_TIP =
      "Makes preview.png from the map as players see it when the game starts, land in its"
          + " owners' colors under the relief. One that is there keeps its first version as a"
          + " backup";
  // MapDescriptionYaml.MAX_MAP_NAME_LENGTH
  private static final int NAME_MAX_LENGTH = MapFolder.MAP_NAME_MAX_LENGTH;
  private static final String GUIDE =
      "https://github.com/triplea-game/triplea/blob/main/docs/map-making/how-to/"
          + "uploading-a-map-to-triplea.md";
  private static final Pattern MINIMUM_VERSION =
      Pattern.compile("<triplea\\b[^>]*\\bminimumVersion\\s*=\\s*\"([^\"]*)\"");

  /** What the list checks. */
  enum Id {
    CHECK,
    MAP_YML,
    NAME,
    VERSION,
    DESCRIPTION,
    PREVIEW,
    FOLDER,
    LEFTOVERS
  }

  /**
   * One line of the list.
   *
   * @param hint what to do about it, for a line that is not done
   */
  record Item(Id id, Status status, String text, String hint) {
    boolean done() {
      return status == Status.DONE;
    }
  }

  /** A line of the list on screen, kept while its item changes, so a click on its button counts. */
  private record Row(JPanel panel, JLabel text, JButton fix, JLabel hint) {}

  private final MapProject project;
  private final Runnable check;
  private final Runnable export;
  private final JPanel page = new JPanel(new BorderLayout());
  private final Form form = new Form(TEXT_WIDTH);
  private final Form cards = new Form(TEXT_WIDTH);
  private final JTextField name = new JTextField();
  private final JTextField version = new JTextField(6);
  private final JTextField gameVersion = new JTextField(8);
  private final JLabel ready = Theme.newSecondaryLabel("");
  private final Map<Id, Row> rows = new EnumMap<>(Id.class);
  private final Map<Id, Item> items = new EnumMap<>(Id.class);
  private final CodeArea description = new CodeArea();
  private final GameNotesView preview = new GameNotesView();
  private final JLabel descriptionLength = Theme.newSecondaryLabel("");
  // kept across the page's layouts: an address typed stays, a running upload keeps its button off
  private final JTextField address = new JTextField(36);
  private final JButton upload = new JButton("Upload");
  private final JButton download = new JButton("Get the newest");
  // what the upload is called in the repository's history; empty: by the version
  private final JTextField message = new JTextField(36);
  private boolean git;
  // the last upload and what changed since, asked when the tool opens
  private Optional<String> uploaded = Optional.empty();
  private final Newest newest;
  private final JComponent descriptionPanes;
  // the description as its file has it: typed text that differs is still to be written
  private String writtenDescription = "";
  // how many problems Check found, for the game and files it checked; empty before the first
  private Optional<Integer> problems = Optional.empty();
  private @Nullable Game checkedGame;
  private @Nullable MapFiles checkedFiles;
  // the map's name and preview picture as the list of maps shows them above the description
  private String listedHead = "";

  /**
   * @param check runs Check, whose result the window passes to {@link #setChecked}
   * @param export exports the map as a zip
   */
  PublishEditor(final MapProject project, final Runnable check, final Runnable export) {
    this(
        project,
        check,
        export,
        new Newest() {
          @Override
          public boolean mayGet() {
            return true;
          }

          @Override
          public void readAgain(final String typed) {}
        });
  }

  /** Words for What changed, eg those typed before the map was read again. */
  void whatChanged(final String typed) {
    message.setText(typed);
  }

  /** The window's part of Get the newest, which changes the files under the open map. */
  interface Newest {
    /** Whether nothing typed elsewhere would be lost, eg a text in Files; asks if need be. */
    boolean mayGet();

    /**
     * Reads the map again from its files, and tells it.
     *
     * @param typed the words in What changed, for the Publish tool of the map read again
     */
    void readAgain(String typed);
  }

  /**
   * @param check runs Check, whose result the window passes to {@link #setChecked}
   * @param export exports the map as a zip
   * @param newest the window's part of Get the newest
   */
  PublishEditor(
      final MapProject project,
      final Runnable check,
      final Runnable export,
      final Newest newest) {
    this.project = project;
    this.check = check;
    this.export = export;
    this.newest = newest;
    cards.setBorder(BorderFactory.createEmptyBorder());
    onLeaving(name, this::writeName);
    name.addActionListener(e -> writeName());
    onLeaving(version, () -> writeVersion(version.getText()));
    version.addActionListener(e -> writeVersion(version.getText()));
    onLeaving(gameVersion, () -> writeGameVersion(gameVersion.getText()));
    gameVersion.addActionListener(e -> writeGameVersion(gameVersion.getText()));
    description.setLineWrap(true);
    description.setWrapStyleWord(true);
    description.colorAsHtml();
    description.getAccessibleContext().setAccessibleName("Description");
    OnTyping.attach(description, this::showDescription);
    onLeaving(description, this::writeDescription);
    descriptionPanes =
        Panels.textAndPreview(
            SwingComponents.newJScrollPane(description), SwingComponents.newJScrollPane(preview));
    descriptionPanes.setPreferredSize(new Dimension(0, UIScale.scale(DESCRIPTION_HEIGHT)));
    for (final Id id : Id.values()) {
      rows.put(id, newRow(id));
    }
    address.getAccessibleContext().setAccessibleName("Address of the map's repository");
    address.setToolTipText("The address of the repository you created, as the browser shows it");
    Theme.setPrimaryButtonStyle(upload);
    upload.setToolTipText(
        "Uploads the map's folder as it is saved, without backup files and Draw's layers. Git"
            + " asks you to log in to GitHub the first time.");
    upload.addActionListener(
        e -> root().ifPresent(root -> upload(root, address.getText().strip())));
    message.getAccessibleContext().setAccessibleName("What changed");
    message.setToolTipText(
        "What this upload is called in the repository's history (Git's commit message)");
    Theme.setSecondaryButtonStyle(download);
    download.setToolTipText(
        "Gets what the repository has since your last upload, eg from a co-author or another"
            + " computer (Git's pull)");
    download.addActionListener(e -> root().ifPresent(this::download));
    final JScrollPane scrolled = SwingComponents.newJScrollPane(form);
    scrolled.setMaximumSize(new Dimension(UIScale.scale(MAX_WIDTH), Integer.MAX_VALUE));
    // a box gives it its maximum width at most, from the left
    final JPanel capped = new JPanel();
    capped.setLayout(new BoxLayout(capped, BoxLayout.X_AXIS));
    capped.add(scrolled);
    page.add(capped, BorderLayout.CENTER);
    // laid out when the tool shows: it reads the map's folder
    project.onChange(
        () -> {
          if (page.isShowing()) {
            fill();
          }
        });
  }

  private static void onLeaving(final JComponent field, final Runnable action) {
    field.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            action.run();
          }
        });
  }

  @Override
  public String title() {
    return TITLE;
  }

  @Override
  public Glyph glyph() {
    return Glyph.PUBLISH;
  }

  @Override
  public String hint() {
    return "What your map needs before players can download it in TripleA: its name and version,"
        + " the description and picture the list of maps shows, and the steps to upload it."
        + " Written at once into the map's folder.";
  }

  @Override
  public String files() {
    return "map.yml and description.html";
  }

  @Override
  public JComponent page() {
    return page;
  }

  @Override
  public void showing() {
    // asked of Git when the tool opens, not at every step: each answer is a program run
    git = git || MapGit.installed();
    if (git && address.getText().isBlank()) {
      root().flatMap(MapGit::remote).ifPresent(address::setText);
    }
    if (git) {
      root().ifPresent(this::askUploaded);
    }
    // files may have changed in another tool or outside, eg a .bak of a save
    fill();
  }

  // in the background: Git reads the whole folder for it, thousands of tiles on a big map
  private void askUploaded(final Path root) {
    new SwingWorker<Optional<String>, Void>() {
      @Override
      protected Optional<String> doInBackground() {
        return MapGit.state(root);
      }

      @Override
      protected void done() {
        try {
          final Optional<String> state = get();
          if (!state.equals(uploaded) && root().filter(root::equals).isPresent()) {
            uploaded = state;
            fill();
          }
        } catch (final InterruptedException | ExecutionException e) {
          log.info("Git did not tell the last upload", e);
        }
      }
    }.execute();
  }

  /** {@link #PREVIEW}: the preview picture made from the map, as the list's Create does. */
  @Override
  public void show(final String item) {
    if (PREVIEW.equals(item)) {
      root().ifPresent(this::makePreview);
    }
  }

  @Override
  public void commit() {
    writeDescription();
  }

  /** What Check found for the map as it is now. */
  void setChecked(final List<Problem> found) {
    problems = Optional.of(found.size());
    checkedGame = project.game();
    checkedFiles = project.getFiles();
    if (page.isShowing()) {
      refresh();
    }
  }

  /** Check's result, while the map is as it was checked: a save changes nothing of it. */
  private Optional<Integer> problemsNow() {
    return problems.filter(
        found -> project.game() == checkedGame && project.getFiles() == checkedFiles);
  }

  /** The list as it shows, for tests. */
  List<Item> items() {
    return List.copyOf(items.values());
  }

  private Optional<Path> root() {
    return project.getFolder().map(MapFolder::rootOf);
  }

  /** Lays the page out anew; {@link #refresh} then shows what the map's folder has. */
  private void fill() {
    form.clear();
    cards.clear();
    final Optional<Path> root = root();
    if (root.isEmpty()) {
      form.row(
          Panels.empty(
              Glyph.PUBLISH,
              "Save the map first",
              "What players download is the map's folder: its name, description and preview"
                  + " picture are files in it."));
      form.end();
      return;
    }
    cards.columns();
    showDetails(root.get());
    cards.section("Before you upload");
    cards.row(ready);
    rows.values().forEach(row -> cards.row(row.panel()));
    cards.end();
    form.row(cards);
    form.section(
        "Description",
        "What players read in TripleA's list of maps before they download yours: the setting, the"
            + " time, what is special. HTML, as game notes; saved as description.html at the"
            + " map's top when you leave the text.");
    form.row(descriptionPanes);
    form.row(leftAligned(descriptionLength));
    showUpload(root.get());
    form.end();
    refresh();
  }

  /**
   * Shows what the map's folder has now, in the fields and lines there are: nothing is taken from
   * the page, so a click that made a field write its text still reaches its button.
   */
  private void refresh() {
    final Optional<Path> root = root();
    if (root.isEmpty()) {
      return;
    }
    try {
      final MapDetails details = MapFolder.mapDetails(root.get());
      if (!name.isFocusOwner()) {
        name.setText(details.name());
      }
      if (!version.isFocusOwner()) {
        version.setText(details.version());
      }
    } catch (final IOException e) {
      // the list says so
    }
    if (!gameVersion.isFocusOwner()) {
      gameVersion.setText(gameVersionOf().orElse(""));
    }
    if (!description.isFocusOwner() && description.getText().equals(writtenDescription)) {
      // maybe changed outside meanwhile, eg in Files
      readDescription();
    }
    listedHead = listedHead(root.get());
    showDescription();
    items.clear();
    checklist(root.get(), problemsNow()).forEach(item -> items.put(item.id(), item));
    rows.forEach((id, row) -> show(row, Optional.ofNullable(items.get(id))));
    final long done = items.values().stream().filter(Item::done).count();
    ready.setText(
        done == items.size()
            ? "✓ All " + done + " are ready."
            : done + " of " + items.size() + " are ready.");
    cards.revalidate();
    cards.repaint();
  }

  // ---- name and version

  private void showDetails(final Path root) {
    cards.section("Map details");
    if (!Files.isRegularFile(root.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME))) {
      cards.note(
          "The map has no map.yml yet, the file TripleA lists a map by: its name, its version and"
              + " its games.");
      return;
    }
    cards.field(
        "Map name",
        "The name in TripleA's list of maps to download (map.yml map_name). The games in the map"
            + " have names of their own, changed in Files.",
        name);
    final JButton raise = button("Raise", this::raiseVersions);
    raise.setToolTipText("Both one higher, for an update you upload: 2 and 0.021 after 1 and 0.020");
    cards.field(
        "Version",
        "A whole number, raised with each update you upload (map.yml version): 1, then 2."
            + " TripleA's guide asks for it; today's TripleA tells players that their map is out"
            + " of date by the day of your last upload.",
        leftAligned(version, Box.createHorizontalStrut(Theme.GAP_S), raise));
    cards.field(
        "Game version",
        "The game file's own version (info version), as you like it: 0.021, 1.5b. TripleA's"
            + " upload guide recommends changing it with the game notes at each update; the game"
            + " itself does not read it. Raise raises its last number with the version above.",
        leftAligned(gameVersion));
    inGameFile().ifPresent(cards::note);
  }

  /**
   * What the game file says of the TripleA it needs, which TripleA 2.6 and later read no more; a
   * save keeps it as it is.
   */
  private Optional<String> inGameFile() {
    try {
      return gameFileLine(MapFolder.readText(project.getXmlFile().orElseThrow()));
    } catch (final IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  static Optional<String> gameFileLine(final String xml) {
    final Matcher minimum = MINIMUM_VERSION.matcher(xml);
    return minimum.find()
        ? Optional.of(
            "The game file also says: for TripleA "
                + SearchList.escape(minimum.group(1))
                + " or later. TripleA reads it no more; a save keeps it as it is.")
        : Optional.empty();
  }

  private void writeName() {
    final Optional<Path> root = root();
    final String typed = name.getText().strip();
    final String before = nameOf(root);
    if (root.isEmpty() || typed.equals(before)) {
      return;
    }
    if (typed.isEmpty() || typed.length() > NAME_MAX_LENGTH) {
      name.setText(before);
      Dialogs.toast(
          page,
          typed.isEmpty()
              ? "! A map needs a name"
              : "! TripleA takes a name of at most " + NAME_MAX_LENGTH + " characters");
      return;
    }
    try {
      MapFolder.setMapName(root.get(), typed);
    } catch (final IOException e) {
      warn("Map name", e);
    }
    refresh();
  }

  private static String nameOf(final Optional<Path> root) {
    try {
      return root.isPresent() ? MapFolder.mapDetails(root.get()).name() : "";
    } catch (final IOException e) {
      return "";
    }
  }

  private void writeVersion(final String typed) {
    final Optional<Path> root = root();
    if (root.isEmpty() || typed.strip().equals(versionOf(root.get()))) {
      return;
    }
    if (!typed.isBlank() && !MapFolder.isWholeNumber(typed)) {
      // told at once, as 0.020 or 1.5 is what map makers try first
      version.setText(versionOf(root.get()));
      Dialogs.toast(page, "! TripleA takes a whole number as the version: 1, then 2");
      return;
    }
    try {
      MapFolder.setMapVersion(root.get(), typed);
      // also when the field has the focus, eg after Raise
      version.setText(typed.strip());
    } catch (final IOException e) {
      warn("Version", e);
    }
    refresh();
  }

  /** Raise: the map.yml number by one, the game file's last number with it. */
  private void raiseVersions() {
    writeVersion(MapFolder.raised(version.getText()));
    gameVersionOf()
        .filter(v -> !v.equals(MapFolder.raisedLast(v)))
        .ifPresent(v -> writeGameVersion(MapFolder.raisedLast(v)));
  }

  private void writeGameVersion(final String typed) {
    final Optional<Path> xml = project.getXmlFile();
    if (xml.isEmpty() || typed.strip().equals(gameVersionOf().orElse(""))) {
      return;
    }
    try {
      MapFolder.setGameVersion(xml.get(), typed);
      gameVersion.setText(typed.strip());
    } catch (final IOException e) {
      warn("Game version", e);
    }
    refresh();
  }

  private Optional<String> gameVersionOf() {
    try {
      return project.getXmlFile().isPresent()
          ? MapFolder.gameVersion(project.getXmlFile().get())
          : Optional.empty();
    } catch (final IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  private static String versionOf(final Path root) {
    try {
      return MapFolder.mapDetails(root).version();
    } catch (final IOException e) {
      // a map.yml that does not read: the list says so, a version typed is tried and refused
      return "";
    }
  }

  private void createYaml(final Path root) {
    if (MapDescriptionYaml.generateForMap(root).isEmpty()) {
      Dialogs.warn(
          page,
          "Create map.yml",
          "TripleA could not make one: it needs a game file in a folder named games.");
    }
    fill();
  }

  // ---- the list

  private Row newRow(final Id id) {
    final JLabel text = new JLabel();
    final JButton fix = new JButton();
    Theme.setSecondaryButtonStyle(fix);
    fix.addActionListener(
        e ->
            Optional.ofNullable(items.get(id))
                .ifPresent(item -> root().ifPresent(root -> fix(root, item))));
    final JLabel hint = Theme.newSecondaryLabel("");
    hint.setBorder(BorderFactory.createEmptyBorder(Theme.GAP_XS, Theme.GAP_L, Theme.GAP_S, 0));
    final JPanel line = new JPanel(new BorderLayout(Theme.GAP_S, 0));
    line.setOpaque(false);
    line.add(text, BorderLayout.CENTER);
    line.add(fix, BorderLayout.EAST);
    final JPanel panel = new JPanel(new BorderLayout());
    panel.setOpaque(false);
    panel.add(line, BorderLayout.NORTH);
    panel.add(hint, BorderLayout.CENTER);
    return new Row(panel, text, fix, hint);
  }

  private static void show(final Row row, final Optional<Item> shown) {
    row.panel().setVisible(shown.isPresent());
    if (shown.isEmpty()) {
      return;
    }
    final Item item = shown.get();
    row.text().setText(item.status().mark() + " " + item.text());
    row.text()
        .setForeground(item.done() ? Theme.getSecondaryTextColor() : item.status().color());
    final Optional<String> verb = fixVerb(item);
    row.fix().setVisible(verb.isPresent());
    row.fix().setText(verb.orElse(""));
    row.fix().setToolTipText(item.id() == Id.PREVIEW ? PREVIEW_TIP : null);
    row.hint().setVisible(!item.done() && !item.hint().isEmpty());
    row.hint()
        .setText(
            "<html><div style='width:"
                + Theme.htmlWidth(HINT_WIDTH)
                + "'>"
                + item.hint()
                + "</div></html>");
  }

  /**
   * What a map to upload needs and whether it has it: what TripleA and its map server really use
   * (map.yml's map_name, description.html and preview.png at the map's top), what its upload guide
   * asks for (a version, the folder's name), and no files of the editor in the upload.
   *
   * @param root the map's own folder, with its map.yml
   * @param problems how many problems Check found, empty when it has not run for the map as it is
   */
  static List<Item> checklist(final Path root, final Optional<Integer> problems) {
    final List<Item> items = new ArrayList<>();
    items.add(
        problems
            .map(
                found ->
                    found == 0
                        ? new Item(Id.CHECK, Status.DONE, "Check found no problems", "")
                        : new Item(
                            Id.CHECK,
                            Status.PROBLEM,
                            "Check found " + found + (found == 1 ? " problem" : " problems"),
                            "Players cannot start a game that does not load."))
            .orElseGet(
                () ->
                    new Item(
                        Id.CHECK,
                        Status.TODO,
                        "Not checked since the last change",
                        "Check loads the game as TripleA does.")));
    try {
      final MapDetails details = MapFolder.mapDetails(root);
      items.add(
          details.name().isEmpty() || details.name().length() > NAME_MAX_LENGTH
              ? new Item(
                  Id.NAME,
                  Status.PROBLEM,
                  details.name().isEmpty() ? "The map has no name" : "The map's name is too long",
                  "The list of maps shows it; at most " + NAME_MAX_LENGTH + " characters.")
              : new Item(Id.NAME, Status.DONE, "Name: " + details.name(), ""));
      items.add(versionItem(root, details.version()));
    } catch (final IOException e) {
      items.add(
          new Item(
              Id.MAP_YML,
              Status.PROBLEM,
              "No map.yml that reads",
              "TripleA and its map server find a map by the map.yml at its top: "
                  + SearchList.escape(String.valueOf(e.getMessage()))));
    }
    items.add(descriptionItem(root));
    items.add(
        Files.isRegularFile(root.resolve(MapFolder.PREVIEW_FILE))
            ? new Item(Id.PREVIEW, Status.DONE, "Preview picture (preview.png)", "")
            : new Item(
                Id.PREVIEW,
                Status.TODO,
                "No preview picture yet",
                "The list of maps shows preview.png from the map's top folder above the"
                    + " description."));
    final String folder = root.getFileName().toString();
    final String wanted = folderName(folder);
    items.add(
        folder.equals(wanted)
            ? new Item(Id.FOLDER, Status.DONE, "Folder name: " + folder, "")
            : new Item(
                Id.FOLDER,
                Status.WARNING,
                "Folder name: " + folder,
                "The upload guide asks for lower case with underscores. Close the map, then"
                    + " rename its folder to <b>"
                    + SearchList.escape(wanted)
                    + "</b>; the editor renames no folder itself."));
    items.add(leftoversItem(root));
    return items;
  }

  private static Item descriptionItem(final Path root) {
    final Path file = root.resolve(MapFolder.DESCRIPTION_FILE);
    String text = "";
    try {
      text = Files.isRegularFile(file) ? MapFolder.readNotes(file) : "";
    } catch (final IOException e) {
      // counts as none: writing one replaces it, its first version kept as .bak
    }
    if (text.isBlank()) {
      return new Item(
          Id.DESCRIPTION,
          Status.TODO,
          "No description yet (description.html)",
          "Players read it in the list of maps before they download: the setting, the time, what"
              + " is special. Without one the list says that none is available. Write it goes to"
              + " the Description box below.");
    }
    return text.length() > MapFolder.DESCRIPTION_MAX_LENGTH
        ? new Item(
            Id.DESCRIPTION,
            Status.PROBLEM,
            "The description is too long (description.html)",
            "It has "
                + text.length()
                + " characters; the map server shows none longer than "
                + MapFolder.DESCRIPTION_MAX_LENGTH
                + ". Shorten it in the Description box below.")
        : new Item(Id.DESCRIPTION, Status.DONE, "Description (description.html)", "");
  }

  /**
   * The version in map.yml: done for a whole number; to do without one, or with one that is no
   * whole number, as TripleA's guide asks for 1, 2, 3. The game file's own version is named with
   * it, as map makers keep theirs there: it is the one Raise raises along, not the one the list of
   * maps goes by.
   */
  static Item versionItem(final Path root, final String version) {
    final String asked =
        "TripleA's guide asks for a whole number in map.yml that goes up with each update: 1,"
            + " then 2. Today's TripleA tells players of an update by the day of the upload.";
    final Optional<String> inGameFile = gameFileVersion(root).map(SearchList::escape);
    if (version.isEmpty()) {
      final String also =
          inGameFile
              .map(
                  v ->
                      " The game file's own version " + v + " is another thing, which the game"
                          + " does not read; Raise raises both.")
              .orElse("");
      return new Item(Id.VERSION, Status.TODO, "No version in map.yml yet", asked + also);
    }
    if (!MapFolder.isWholeNumber(version)) {
      return new Item(
          Id.VERSION,
          Status.TODO,
          "Version " + SearchList.escape(version) + " is no whole number",
          asked + " Set version 1 writes 1; Raise then counts up.");
    }
    return new Item(
        Id.VERSION,
        Status.DONE,
        "Version " + version + inGameFile.map(v -> ", game file " + v).orElse(""),
        "");
  }

  // the version="" of the map's first game file, which the game does not read
  private static Optional<String> gameFileVersion(final Path root) {
    try {
      final Optional<Path> xml = MapFolder.gamesOf(root).values().stream().findFirst();
      return xml.isPresent() ? MapFolder.gameVersion(xml.get()) : Optional.empty();
    } catch (final IOException | RuntimeException e) {
      return Optional.empty();
    }
  }

  private static Item leftoversItem(final Path root) {
    int leftovers = 0;
    try {
      leftovers = MapFolder.leftovers(root).size();
    } catch (final IOException e) {
      // a folder that cannot be listed: the export will say so
    }
    return leftovers == 0
        ? new Item(Id.LEFTOVERS, Status.DONE, "No backup files in the folder", "")
        : new Item(
            Id.LEFTOVERS,
            Status.TODO,
            leftovers + (leftovers == 1 ? " backup file" : " backup files") + " in the folder",
            "Older versions of the editor kept the first version of each changed file as .bak in"
                + " the folder; now they go to the editor's Backups folder. They are no part of"
                + " the map: the zip leaves them out; with Git, do not add them.");
  }

  /** The folder name the upload guide asks for: lower case, underscores between the words. */
  static String folderName(final String name) {
    final String wanted =
        name.strip().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
    return wanted.isEmpty() ? "my_map" : wanted;
  }

  /**
   * What the line's button says; none for a line fixed in a field beside the list, and none for
   * one that is done, but the preview picture, which the editor makes anew from the map.
   */
  static Optional<String> fixVerb(final Item item) {
    if (item.done()) {
      return item.id() == Id.PREVIEW ? Optional.of("Create again") : Optional.empty();
    }
    return switch (item.id()) {
      case CHECK -> Optional.of(item.status() == Status.TODO ? "Check" : "Show");
      case MAP_YML -> Optional.of("Create or open map.yml");
      case NAME -> Optional.empty();
      case VERSION -> Optional.of("Set version 1");
      case DESCRIPTION ->
          Optional.of(item.status() == Status.PROBLEM ? "Shorten it" : "Write it");
      case PREVIEW -> Optional.of("Create");
      case FOLDER -> Optional.of("Show folder");
      case LEFTOVERS -> Optional.of("Export as zip without them…");
    };
  }

  /** Does what the line asks for, or opens where it is done. */
  private void fix(final Path root, final Item item) {
    switch (item.id()) {
      case CHECK -> {
        if (item.status() == Status.TODO) {
          check.run();
        } else {
          MapMakerWindow.openTool(page, "Home", null);
        }
      }
      case MAP_YML -> {
        if (Files.exists(root.resolve(MapDescriptionYaml.MAP_YAML_FILE_NAME))) {
          MapMakerWindow.openTool(page, "Files", null);
        } else {
          createYaml(root);
        }
      }
      case NAME -> name.requestFocusInWindow();
      case VERSION -> writeVersion("1");
      case DESCRIPTION -> showDescriptionBox();
      case PREVIEW -> makePreview(root);
      case FOLDER -> showFolder(root);
      case LEFTOVERS -> export.run();
    }
  }

  /**
   * Brings the Description box into view with the cursor in it and marks it for a moment, as the
   * list is at the top and the box further down: the map maker sees where Write it went.
   */
  private void showDescriptionBox() {
    descriptionPanes.scrollRectToVisible(
        new Rectangle(0, 0, descriptionPanes.getWidth(), descriptionPanes.getHeight()));
    description.requestFocusInWindow();
    final Border before = descriptionPanes.getBorder();
    descriptionPanes.setBorder(
        BorderFactory.createLineBorder(Theme.getAccentColor(), UIScale.scale(2)));
    final Timer back = new Timer(MARK_MILLIS, e -> descriptionPanes.setBorder(before));
    back.setRepeats(false);
    back.start();
  }

  /**
   * The map as players see it when the game starts (the Game view: land in its owners' colors
   * under the relief, units), shrunk, as its preview.png; one there keeps its first version.
   */
  private void makePreview(final Path root) {
    final MapFiles files = project.getFiles();
    if (files.size().width <= 0 || !(files.hasOutlines() || files.hasPictureOrRelief())) {
      Dialogs.toast(page, "! The map has no picture yet to make the preview from");
      return;
    }
    MapShot.take(
        page,
        project,
        Optional.empty(),
        MapShot.Request.whole(files, MapFolder.PREVIEW_WIDTH),
        picture -> MapFolder.writePreview(root, picture),
        () -> {
          Dialogs.toast(
              page, "✓ The preview picture shows the map as players see it at the start");
          refresh();
        });
  }

  private void showFolder(final Path root) {
    try {
      Desktop.getDesktop().open(root.toFile());
    } catch (final IOException | UnsupportedOperationException e) {
      Dialogs.warn(page, "Show the map's folder", "Could not open " + root + "\n" + e.getMessage());
    }
  }

  // ---- the description

  private void readDescription() {
    final Optional<Path> file =
        root().map(root -> root.resolve(MapFolder.DESCRIPTION_FILE)).filter(Files::isRegularFile);
    String read = "";
    try {
      read = file.isPresent() ? MapFolder.readNotes(file.get()) : "";
    } catch (final IOException e) {
      log.info("Could not read {}", file.get(), e);
    }
    if (!read.equals(writtenDescription) || !read.equals(description.getText())) {
      writtenDescription = read;
      description.setText(read);
      description.setCaretPosition(0);
    }
  }

  /** The preview as the list of maps shows a map: its name, its picture, then the description. */
  private void showDescription() {
    final String typed = description.getText();
    descriptionLength.setText(
        typed.length()
            + " of "
            + MapFolder.DESCRIPTION_MAX_LENGTH
            + " characters"
            + (typed.equals(writtenDescription) ? "" : " · saved when you leave the text"));
    descriptionLength.setForeground(
        typed.length() > MapFolder.DESCRIPTION_MAX_LENGTH
            ? Theme.getDangerColor()
            : Theme.getSecondaryTextColor());
    // the head is read from the folder by refresh, not for every key
    Panels.showKeepingPlace(preview, listedHead + typed);
  }

  /**
   * What TripleA's download window puts above a map's description
   * (DownloadMapsWindowModel.toHtmlString): the map's name and its preview picture.
   */
  static String listedHead(final Path root) {
    final StringBuilder html = new StringBuilder();
    final String name = nameOf(Optional.of(root));
    html.append("<h1>")
        .append(SearchList.escape(name.isEmpty() ? root.getFileName().toString() : name))
        .append("</h1>\n");
    final Path picture = root.resolve(MapFolder.PREVIEW_FILE);
    pictureSize(picture)
        .ifPresent(
            size -> {
              // smaller than the list shows it, so that the text below shows here too
              final int width = Math.min(PREVIEW_WIDTH, size.width);
              html.append("<img src='")
                  .append(picture.toUri())
                  .append("' width='")
                  .append(width)
                  .append("' height='")
                  .append(Math.max(1, size.height * width / size.width))
                  .append("' />\n");
            });
    return html.toString();
  }

  /** The picture's size read from the head of its file; empty for none, or one that is broken. */
  private static Optional<Dimension> pictureSize(final Path picture) {
    if (!Files.isRegularFile(picture)) {
      return Optional.empty();
    }
    try (ImageInputStream in = ImageIO.createImageInputStream(picture.toFile())) {
      final Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
      if (!readers.hasNext()) {
        return Optional.empty();
      }
      final ImageReader reader = readers.next();
      try {
        reader.setInput(in);
        return Optional.of(new Dimension(reader.getWidth(0), reader.getHeight(0)))
            .filter(size -> size.width > 0 && size.height > 0);
      } finally {
        reader.dispose();
      }
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  /**
   * Writes the description typed as the map's description.html, a blank one removes the file; the
   * first version stays as ".bak". Typed text that could not be written stays in the field.
   */
  private void writeDescription() {
    final String typed = description.getText();
    final Optional<Path> root = root();
    if (root.isEmpty() || typed.equals(writtenDescription)) {
      return;
    }
    final Path file = root.get().resolve(MapFolder.DESCRIPTION_FILE);
    try {
      if (typed.isBlank()) {
        MapFolder.remove(file);
      } else {
        MapFolder.replaceText(file, typed);
      }
      writtenDescription = typed;
      refresh();
    } catch (final IOException e) {
      warn("Description", e);
    }
  }

  // ---- the way to the players

  private void showUpload(final Path root) {
    final String folder = folderName(root.getFileName().toString());
    form.section(
        "Upload",
        "TripleA's maps are kept at GitHub. "
            + (git
                ? "The editor uploads the map's folder there with the Git on this computer;"
                    + " signing up and the repository are yours to make."
                : "With Git installed the editor uploads the map's folder there; until then"
                    + " these are the steps of TripleA's guide, which shows each click."));
    step(
        1,
        "Sign up at GitHub, where TripleA's maps are kept.",
        "github.com",
        "https://github.com/");
    step(
        2,
        "Create a repository there, empty and named like the map's folder: <b>"
            + SearchList.escape(folder)
            + "</b>.",
        "New repository",
        "https://github.com/new");
    int next = 3;
    if (git) {
      address.putClientProperty(
          "JTextField.placeholderText", "https://github.com/your-name/" + folder);
      form.row(new JLabel(next++ + ". Upload the map's folder to it:"));
      message.putClientProperty(
          "JTextField.placeholderText", uploadMessage(version.getText(), ""));
      download.setVisible(uploaded.isPresent());
      form.row(leftAligned(repositoryCard()));
    } else {
      step(
          next++,
          "Install Git, the program that uploads the folder, then open Publish again.",
          "git-scm.com",
          "https://git-scm.com/downloads");
      step(
          next++,
          "Or upload the map's folder with Git GUI, without the .bak files; the guide shows how.",
          "The guide",
          GUIDE + "#5-use-git-gui-to-upload-your-map");
    }
    step(
        next++,
        "Ask for your map to be added to TripleA's maps: a new issue, <i>Map Registration</i>.",
        "New issue",
        "https://github.com/triplea-game/triplea/issues/new/choose");
    step(
        next,
        "Later updates go into your map's repository at triplea-maps"
            + (git ? ": Raise the version, then Upload to its address" : "")
            + "; players are then told that their map is out of date.",
        "triplea-maps",
        "https://github.com/triplea-maps");
  }

  /**
   * The step that uploads as a card of its own: the repository's address, what changed, the two
   * buttons and the last upload, set apart from the steps that are links.
   */
  private JPanel repositoryCard() {
    final JPanel card = Theme.newCard(new GridBagLayout());
    final GridBagConstraints at = new GridBagConstraints();
    at.anchor = GridBagConstraints.LINE_START;
    at.insets = new Insets(Theme.GAP_XS, 0, Theme.GAP_XS, Theme.GAP_M);
    at.gridy = 0;
    card.add(new JLabel("Repository"), at);
    card.add(address, at);
    at.gridy = 1;
    card.add(new JLabel("What changed"), at);
    card.add(message, at);
    at.gridy = 2;
    at.gridx = 1;
    card.add(
        leftAligned(
            upload,
            Box.createHorizontalStrut(Theme.GAP_S),
            download,
            Box.createHorizontalStrut(Theme.GAP_M),
            Theme.newSecondaryLabel(uploaded.map(state -> "Last upload: " + state).orElse(""))),
        at);
    return card;
  }

  /**
   * Uploads in the background what is saved, once the map maker agreed: it leaves the computer.
   * What Git says when it fails is shown as it is.
   */
  private void upload(final Path root, final String to) {
    if (to.isEmpty()) {
      Dialogs.toast(page, "! Paste the address of your repository first");
      return;
    }
    commit();
    if (project.hasUnsavedChanges()) {
      Dialogs.toast(page, "! Save the map first: the upload takes the files as they are saved");
      return;
    }
    if (!Dialogs.confirm(
        page,
        "Upload the map",
        "The map's folder goes to " + to + " as it is saved, without backup files and"
            + " Draw's layers.\nEveryone can see what is in a public repository."
            + MapGit.remote(root)
                .filter(before -> !before.equals(to))
                .map(before -> "\nThe folder uploaded to " + before + " until now.")
                .orElse(""),
        "Upload")) {
      return;
    }
    final String message = uploadMessage(version.getText(), this.message.getText());
    upload.setEnabled(false);
    download.setEnabled(false);
    upload.setText("Uploading…");
    new SwingWorker<Optional<String>, Void>() {
      @Override
      protected Optional<String> doInBackground() {
        try {
          MapGit.upload(root, to, message);
          return Optional.empty();
        } catch (final IOException e) {
          log.info("Git did not upload the map", e);
          return Optional.of(e.getMessage());
        }
      }

      @Override
      protected void done() {
        upload.setEnabled(true);
        download.setEnabled(true);
        upload.setText("Upload");
        Optional<String> failed;
        try {
          failed = get();
        } catch (final InterruptedException | ExecutionException e) {
          failed = Optional.of(Optional.ofNullable(e.getCause()).orElse(e).toString());
        }
        if (failed.isEmpty()) {
          // said once: the next upload gets its own words
          PublishEditor.this.message.setText("");
          showing();
        }
        failed.ifPresentOrElse(
            why -> Dialogs.warn(page, "Upload", "Git could not upload the map.\n" + lastLines(why)),
            () -> Dialogs.toast(page, "✓ Uploaded to " + to));
      }
    }.execute();
  }

  /**
   * Gets the repository's newer files in the background and reads the map again from them. Only
   * with everything saved: the files change under the open map.
   */
  private void download(final Path root) {
    commit();
    if (project.hasUnsavedChanges()) {
      Dialogs.toast(page, "! Save the map first: the newest files replace those of the folder");
      return;
    }
    if (!newest.mayGet()) {
      return;
    }
    upload.setEnabled(false);
    download.setEnabled(false);
    // over the window until Git is done: a step or a save meanwhile would be lost or mixed with
    // the files Git writes. No test shows it: a test's page is in no window
    final Optional<JDialog> waiting =
        Optional.ofNullable(SwingUtilities.getWindowAncestor(page))
            .filter(Component::isShowing)
            .map(
                window -> {
                  final JDialog over =
                      new JDialog(window, "Get the newest", Dialog.ModalityType.DOCUMENT_MODAL);
                  final JLabel says =
                      new JLabel(
                          "<html>Getting the repository's newest files…<br>Git may ask you to log"
                              + " in, in a window of its own.</html>");
                  says.setBorder(
                      BorderFactory.createEmptyBorder(
                          Theme.GAP_XL, Theme.GAP_XL, Theme.GAP_XL, Theme.GAP_XL));
                  over.add(says);
                  over.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                  over.pack();
                  over.setLocationRelativeTo(window);
                  return over;
                });
    final SwingWorker<Boolean, Void> worker =
        new SwingWorker<>() {
          @Override
          protected Boolean doInBackground() throws IOException {
            return MapGit.download(root);
          }

          @Override
          protected void done() {
            waiting.ifPresent(JDialog::dispose);
            upload.setEnabled(true);
            download.setEnabled(true);
            try {
              if (get()) {
                // the window reads the map again and says so: this page is gone with the old map
                newest.readAgain(message.getText());
              } else {
                Dialogs.toast(page, "✓ Nothing new in the repository");
              }
            } catch (final InterruptedException | ExecutionException e) {
              log.info("Git did not get the newest files", e);
              Dialogs.warn(
                  page,
                  "Get the newest",
                  "Git could not get the newest files; the map's folder is as it was.\n"
                      + lastLines(Optional.ofNullable(e.getCause()).orElse(e).getMessage())
                      + "\nIf both sides changed the same file, upload yours with Git itself.");
            }
          }
        };
    worker.execute();
    // shows until done() closes it
    waiting.ifPresent(over -> over.setVisible(true));
  }

  /**
   * The upload's name in the repository's history: the map maker's words, else the version it
   * brings.
   */
  static String uploadMessage(final String version, final String typed) {
    if (!typed.isBlank()) {
      return typed.strip();
    }
    return version.isBlank() ? "Map update" : "Version " + version.strip();
  }

  // the end is where git says what went wrong; the lines before are its progress
  private static String lastLines(final String said) {
    final List<String> lines = said.lines().toList();
    return String.join("\n", lines.subList(Math.max(0, lines.size() - 8), lines.size()));
  }

  private void step(final int number, final String text, final String link, final String url) {
    final JButton open = new JButton(link + " ›");
    Theme.setTertiaryButtonStyle(open);
    open.setToolTipText("Opens " + url + " in your browser");
    open.getAccessibleContext().setAccessibleName("Open " + link + " in the browser");
    open.addActionListener(e -> OpenFileUtility.openUrl(page, url));
    // the link right after its step, not across the page from it
    form.row(
        leftAligned(
            new JLabel("<html>" + number + ". " + text + "</html>"),
            Box.createHorizontalStrut(Theme.GAP_S),
            open));
  }

  private static JButton button(final String text, final Runnable action) {
    final JButton button = new JButton(text);
    Theme.setSecondaryButtonStyle(button);
    button.addActionListener(e -> action.run());
    return button;
  }

  private static JPanel leftAligned(final Component... parts) {
    final JPanel line = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
    line.setOpaque(false);
    for (final Component part : parts) {
      line.add(part);
    }
    return line;
  }

  private void warn(final String title, final IOException e) {
    log.warn("Could not write: {}", title, e);
    Dialogs.warn(page, title, "Could not write it.\n" + e.getMessage());
  }
}
