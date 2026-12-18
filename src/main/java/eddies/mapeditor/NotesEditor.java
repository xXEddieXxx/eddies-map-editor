package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import eddies.mapeditor.MakerIcon.Glyph;
import games.strategy.engine.framework.ui.GameNotesView;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Serial;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.Timer;
import org.triplea.map.data.elements.Info;
import org.triplea.swing.SwingComponents;
import org.triplea.util.LocalizeHtml;

/**
 * The game's notes, the HTML players read about the game before and during it: the text on the
 * left, on the right as the game shows it, over the whole width as notes are often wide. Typing
 * becomes one step to undo when it pauses or the text is left, not one per key.
 */
final class NotesEditor implements Editor {
  private static final int PAUSE_MILLIS = 1000;
  private static final int SPLIT_MIN_WIDTH = 960;
  private static final int TOOLBAR_HEIGHT = 36;
  private static final int CAPTION_HEIGHT = 24;
  private static final int SWITCH_HEIGHT = 28;
  private static final String NOTES_CARD = "notes";
  // where the game finds the pictures notes name, eg <img src="preview.png">
  private static final String DOC_IMAGES = "doc/images";
  private static final String EMPTY_CARD = "empty";

  /** Which panes show. */
  enum View {
    TEXT,
    SPLIT,
    PREVIEW
  }

  // kept for the session, as a maker who chose a view wants it on every map
  private static Optional<View> chosenView = Optional.empty();

  private final MapProject project;
  private final JPanel page = new JPanel(new BorderLayout());
  private final CodeArea text = new CodeArea();
  private final GameNotesView preview = new GameNotesView();
  private final CardLayout previewCards = new CardLayout();
  private final JPanel previewPanel = new JPanel(previewCards);
  private final JLabel savedIn = Theme.newSecondaryLabel("");
  private final JToggleButton[] viewButtons = new JToggleButton[View.values().length];
  private final JSplitPane split;
  private final Timer pause = new Timer(PAUSE_MILLIS, e -> commit());
  private boolean editingHere;

  NotesEditor(final MapProject project) {
    this.project = project;
    text.setLineWrap(true);
    text.setWrapStyleWord(true);
    text.colorAsHtml();
    text.setText(MapXml.notes(project.game()));
    // on Swing's thread the caret follows the text to its end, and the view with it
    text.setCaretPosition(0);
    preview.setText(asShown(text.getText()));
    pause.setRepeats(false);
    OnTyping.attach(
        text,
        () -> {
          pause.restart();
          showEmptyOrNotes();
        });
    text.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusLost(final FocusEvent e) {
            commit();
          }
        });
    bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_B, InputEvent.CTRL_DOWN_MASK), this::bold);
    bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_I, InputEvent.CTRL_DOWN_MASK), this::italic);
    bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), this::lineBreak);

    final JScrollPane textScroll = CodeArea.scrolled(text, true);
    previewPanel.add(SwingComponents.newJScrollPane(preview), NOTES_CARD);
    previewPanel.add(
        Panels.empty(
            Glyph.NOTES,
            "No game notes yet",
            "Players read them before and during the game: the story, special rules, how to win.",
            "Start from a template",
            this::startFromTemplate),
        EMPTY_CARD);
    split =
        Panels.textAndPreview(captioned("HTML", textScroll), captioned("Preview", previewPanel));
    page.add(newToolbar(), BorderLayout.NORTH);
    page.add(split, BorderLayout.CENTER);
    showSavedIn();
    showEmptyOrNotes();
    show(chosenView.orElse(View.SPLIT));
    project.onChange(
        () -> {
          showSavedIn();
          final String notes = MapXml.notes(project.game());
          // undo, redo or another map: the text follows; typing here keeps the caret
          if (!editingHere && !notes.equals(text.getText())) {
            text.setText(notes);
            preview.setText(asShown(notes));
          }
        });
  }

  private void bindKey(final KeyStroke key, final Runnable action) {
    final String name = "notes " + key;
    text.getInputMap().put(key, name);
    text.getActionMap()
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

  private void bold() {
    wrap("<b>", "</b>");
  }

  private void italic() {
    wrap("<i>", "</i>");
  }

  private void lineBreak() {
    wrap("<br>\n", "");
  }

  /** The selection between the tags, or the tags at the caret: nothing else of the HTML changes. */
  private void wrap(final String open, final String close) {
    final String selected = Optional.ofNullable(text.getSelectedText()).orElse("");
    text.replaceSelection(open + selected + close);
    text.requestFocusInWindow();
  }

  private void addLink() {
    Dialogs.askName(page, "Add link", "Address", "https://", "Add", a -> Optional.empty())
        .filter(address -> !address.isBlank())
        .ifPresent(
            address -> {
              final String selected = Optional.ofNullable(text.getSelectedText()).orElse("");
              final String href = address.replace("\"", "&quot;");
              wrap("<a href=\"" + href + "\">" + (selected.isEmpty() ? address : ""), "</a>");
            });
  }

  /** A picture from a file or of the map itself; told why not for a map not saved yet. */
  private void choosePicture(final JButton under) {
    final Optional<Path> folder = project.getFiles().folder();
    if (folder.isEmpty()) {
      Dialogs.toast(page, "! Save the map first: its pictures go into its folder");
      return;
    }
    final Path images = folder.get().resolve(DOC_IMAGES);
    final JPopupMenu from = new JPopupMenu();
    from.add("Choose a picture file…").addActionListener(e -> addPicture(images));
    from.add("Make a picture of the map…").addActionListener(e -> addMapPicture(images));
    from.show(under, 0, under.getHeight());
  }

  /**
   * A picture chosen goes into the map's doc/images, where the game finds the pictures of notes,
   * and its tag at the caret; written at once, outside undo, as other imports.
   */
  private void addPicture(final Path images) {
    MapMakerWindow.chooseFileToOpen(page, "Choose a picture", images, "png", "jpg", "gif")
        .ifPresent(
            file -> {
              try {
                wrap("<img src=\"" + pictureIn(images, file) + "\"/>", "");
              } catch (final IOException e) {
                Dialogs.warn(page, "Picture not added", file + " could not be copied: " + e);
              }
            });
  }

  /**
   * A picture of the whole map in the Game view, as players see it at the start ({@link
   * MapShot}), made into doc/images and linked at the caret like a file chosen.
   */
  private void addMapPicture(final Path images) {
    // no map shows beside the notes: the whole map, as players see it at the start
    MapShot.ask(page, project.getFiles().size(), Optional.empty(), "Add")
        .ifPresent(request -> addMapPicture(images, request));
  }

  void addMapPicture(final Path images, final MapShot.Request request) {
    final AtomicReference<String> link = new AtomicReference<>("");
    MapShot.take(
        page,
        project,
        Optional.empty(),
        request,
        picture -> link.set(mapPictureIn(images, picture)),
        () -> wrap("<img src=\"" + link.get() + "\"/>", ""));
  }

  /** The picture as a file in the folder that replaces none there; its name, as an img names it. */
  static String mapPictureIn(final Path images, final BufferedImage picture) throws IOException {
    String free = "map.png";
    for (int i = 2; Files.exists(images.resolve(free)); i++) {
      free = "map-" + i + ".png";
    }
    Files.createDirectories(images);
    MapShot.write(picture, images.resolve(free));
    return free;
  }

  /**
   * The picture's path in the folder, as an img tag names it; a file from elsewhere copied in
   * first, under a name no other picture there has, unless the same picture is there.
   */
  static String pictureIn(final Path images, final Path file) throws IOException {
    if (file.toAbsolutePath().startsWith(images.toAbsolutePath())) {
      // an img link's path is a URL's, with "/" also on Windows
      return images.toAbsolutePath().relativize(file.toAbsolutePath()).toString().replace('\\', '/');
    }
    final String name = file.getFileName().toString();
    final int dot = name.lastIndexOf('.');
    final String stem = dot < 0 ? name : name.substring(0, dot);
    final String ending = dot < 0 ? "" : name.substring(dot);
    String free = name;
    for (int i = 2; Files.exists(images.resolve(free)); i++) {
      // the same picture there already: no copy of it
      if (Files.mismatch(images.resolve(free), file) == -1) {
        return free;
      }
      free = stem + "-" + i + ending;
    }
    MapFolder.copyInto(file, images.resolve(free));
    return free;
  }

  private JComponent newToolbar() {
    final JPanel tags = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
    tags.setOpaque(false);
    tags.add(Theme.newIconButton("B", "Bold (Ctrl+B)", this::bold));
    tags.add(Theme.newIconButton("I", "Italic (Ctrl+I)", this::italic));
    tags.add(Theme.newIconButton("H", "Heading", () -> wrap("<h3>", "</h3>")));
    tags.add(Theme.newIconButton("•", "List", () -> wrap("<ul>\n  <li>", "</li>\n</ul>")));
    tags.add(Theme.newIconButton("¶", "Line break (Shift+Enter)", this::lineBreak));
    tags.add(tagButton("<a>", "Link…", this::addLink));
    tags.add(
        tagButton(
            "<img>",
            "Picture…: a file, or a picture of the map; put into doc/images",
            this::choosePicture));

    final JPanel views = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    views.setOpaque(false);
    final ButtonGroup group = new ButtonGroup();
    for (final View view : View.values()) {
      final String name = view.name().charAt(0) + view.name().substring(1).toLowerCase();
      final JToggleButton button = new JToggleButton(name);
      button.putClientProperty(
          FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
      button.setPreferredSize(new Dimension(button.getPreferredSize().width, SWITCH_HEIGHT));
      button.addActionListener(
          e -> {
            chosenView = Optional.of(view);
            show(view);
          });
      group.add(button);
      viewButtons[view.ordinal()] = button;
      views.add(button);
    }

    final JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
    right.setOpaque(false);
    right.add(savedIn);
    right.add(Box.createHorizontalStrut(Theme.GAP_M));
    right.add(views);

    final JPanel toolbar = new JPanel(new BorderLayout());
    toolbar.setOpaque(false);
    toolbar.setPreferredSize(new Dimension(0, TOOLBAR_HEIGHT));
    toolbar.setBorder(BorderFactory.createEmptyBorder(0, 0, Theme.GAP_S, 0));
    toolbar.add(tags, BorderLayout.WEST);
    toolbar.add(right, BorderLayout.EAST);
    return toolbar;
  }

  /** As the other, its action handed the button, eg to show a menu under it. */
  private static JButton tagButton(
      final String tag, final String tip, final Consumer<JButton> action) {
    final JButton[] button = new JButton[1];
    button[0] = tagButton(tag, tip, () -> action.accept(button[0]));
    return button[0];
  }

  /** An icon button showing its tag, as wide as the tag's letters, which 28 px cut off. */
  private static JButton tagButton(final String tag, final String tip, final Runnable action) {
    final JButton button = Theme.newIconButton(tag, tip, action);
    final int height = button.getPreferredSize().height;
    button.setPreferredSize(null);
    button.setPreferredSize(new Dimension(button.getPreferredSize().width, height));
    return button;
  }

  private static JComponent captioned(final String caption, final JComponent pane) {
    final JLabel label = Theme.newSecondaryLabel(caption);
    label.setPreferredSize(new Dimension(0, CAPTION_HEIGHT));
    final JPanel captioned = new JPanel(new BorderLayout());
    captioned.setOpaque(false);
    captioned.add(label, BorderLayout.NORTH);
    captioned.add(pane, BorderLayout.CENTER);
    return captioned;
  }

  private void showSavedIn() {
    savedIn.setText(
        project
            .getXmlFile()
            .map(xml -> "Saved in " + MapProject.notesFile(xml).getFileName())
            .orElse("Saved beside the game file"));
  }

  private void showEmptyOrNotes() {
    previewCards.show(previewPanel, text.getText().isBlank() ? EMPTY_CARD : NOTES_CARD);
  }

  void show(final View view) {
    viewButtons[view.ordinal()].setSelected(true);
    split.getLeftComponent().setVisible(view != View.PREVIEW);
    split.getRightComponent().setVisible(view != View.TEXT);
    split.resetToPreferredSizes();
    split.revalidate();
    split.repaint();
  }

  /** A start for blank notes only, as one step: notes with text stay exactly as typed. */
  private void startFromTemplate() {
    commit();
    if (!MapXml.notes(project.game()).isBlank()) {
      return;
    }
    final String name =
        Optional.ofNullable(project.game().getInfo()).map(Info::getName).orElse("");
    text.setText(
        "<h2>"
            + SearchList.escape(name)
            + "</h2>\n<p><b>Made by:</b> your name</p>\n<h3>How to win</h3>\n<p>…</p>\n"
            + "<h3>Special rules</h3>\n<ul>\n  <li>…</li>\n</ul>\n");
    commit();
  }

  @Override
  public String title() {
    return "Game notes";
  }

  @Override
  public Glyph glyph() {
    return Glyph.NOTES;
  }

  @Override
  public String hint() {
    return "What players read about your game: its story, rules and tips, in HTML. The preview"
        + " shows it as the game does.";
  }

  @Override
  public JComponent page() {
    return page;
  }

  @Override
  public void showing() {
    if (chosenView.isEmpty()) {
      show(page.getWidth() >= SPLIT_MIN_WIDTH || page.getWidth() == 0 ? View.SPLIT : View.TEXT);
    }
  }

  @Override
  public void commit() {
    pause.stop();
    final String typed = text.getText();
    if (typed.equals(MapXml.notes(project.game()))) {
      return;
    }
    Panels.showKeepingPlace(preview, asShown(typed));
    editingHere = true;
    try {
      project.edit(game -> MapXml.withNotes(game, typed));
    } finally {
      editingHere = false;
    }
  }

  /**
   * The notes with their pictures found as the game finds them, eg {@code <img src="preview.png">}
   * in the map's doc/images folder; the notes saved keep the links as typed.
   */
  String asShown(final String notes) {
    return project.getFiles().folder()
        .map(folder -> LocalizeHtml.localizeImgLinksInHtml(notes, folder))
        .orElse(notes);
  }
}
