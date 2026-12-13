package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import lombok.experimental.UtilityClass;
import org.triplea.map.data.elements.Game;
import org.triplea.swing.SwingComponents;
import eddies.mapeditor.MapFiles.Group;
import eddies.mapeditor.MapFiles.Redrawn;
import eddies.mapeditor.MapPicture.DetectedTerritory;
import eddies.mapeditor.MapProject.RedrawChoices;
import eddies.mapeditor.MapProject.Stroke;

/**
 * Asks which changes of a redrawn picture to take, group by group ({@link Redrawn#groups}): each
 * taken or kept as it was as a whole, so no hole or overlap is left; in a taken one, which
 * territory keeps each merged area, and which new areas to add under what name. After Draw
 * borders a change starts taken only where a line drawn crosses it; from a new picture every
 * change starts taken.
 */
@UtilityClass
class RedrawDialog {
  private static final String TITLE = "Redraw borders";
  private static final String MAKE = "Make territories";
  private static final String LAND = "Land";
  private static final String SEA = "Sea zone";
  private static final String SEA_PREFIX = "Sea Zone";
  private static final String NAME_REFUSED = "Already used, used twice, or holds : < (.";
  private static final String HOW_TO_HIDDEN = "redrawHowToHidden";
  private static final String LOOK = "\n\nLook at them on the map; Undo takes it all back.";
  private static final String UNTOUCHED = "Not touched by your lines: off unless you tick it.";
  // a loop drawn this close around a new area traces it
  private static final int TRACED = 12;
  private static final String REMOVED =
      "Where territories become one, the others are removed with their owners and units; their"
          + " neighbours go to the one kept; canals through them are removed.";
  // more groups than this start folded, their pictures made only when opened
  private static final int FOLDED_FROM = 30;
  private static final int WIDTH = 640;
  private static final int MAX_HEIGHT = 560;
  // every row's picture is this size, so a wide merged area stays readable and rows line up
  private static final int THUMBNAIL_WIDTH = 160;
  private static final int THUMBNAIL_HEIGHT = 110;
  private static final int CARD_TEXT_WIDTH = WIDTH - THUMBNAIL_WIDTH - 5 * Theme.GAP_M;
  // the how-to shows once a session at most (Swing thread)
  private static boolean howToShown;

  /** The dialog's inside, built without a window, so tests can look at it. */
  record Content(
      JComponent root,
      Supplier<Optional<String>> problem,
      Supplier<RedrawChoices> choices,
      Runnable takeAll,
      Runnable takeNone) {}

  /** A new area's row: its name and kind, what is wrong with the name. */
  private record NewRow(
      DetectedTerritory area,
      JTextField name,
      JComboBox<String> kind,
      FieldError error) {}

  /**
   * Before the picture is chosen, what to draw into it; once a session and not after "Don't show
   * again". Whether to go on.
   */
  static boolean howTo(final Component parent) {
    return howTo(parent, Preferences.userNodeForPackage(RedrawDialog.class));
  }

  static boolean howTo(final Component parent, final Preferences preferences) {
    if (howToShown || preferences.getBoolean(HOW_TO_HIDDEN, false)) {
      return true;
    }
    final JCheckBox hide = new JCheckBox("Don't show again");
    final JPanel content = new JPanel();
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    content.add(
        wrapped(
            "Draw the new borders as dark lines into a copy of the map's picture with a paint"
                + " program, then choose that picture. Territories keep their names, owners and"
                + " units; new areas become territories, rubbed-out borders merge territories.",
            480));
    content.add(Box.createVerticalStrut(Theme.GAP_M));
    content.add(hide);
    final boolean chosen = Dialogs.ask(parent, TITLE, content, "Choose picture…");
    if (hide.isSelected()) {
      preferences.putBoolean(HOW_TO_HIDDEN, true);
    }
    howToShown |= chosen;
    return chosen;
  }

  /** The choices, empty when cancelled; the verb is off while a ticked name is refused. */
  static Optional<RedrawChoices> ask(
      final Component parent, final MapProject project, final MapFiles from, final Redrawn redrawn) {
    final Content content = content(project, from, redrawn);
    final String title = from.hasOutlines() ? TITLE : MAKE;
    return Dialogs.ask(parent, title, content.root(), title, () -> content.problem().get().isEmpty())
        ? Optional.of(content.choices().get())
        : Optional.empty();
  }

  /** The summary and a card per group of changes, and the choices made in them. */
  static Content content(final MapProject project, final MapFiles from, final Redrawn redrawn) {
    if (!from.hasOutlines()) {
      return nameList(project, from, redrawn);
    }
    final BufferedImage picture = redrawn.files().picture().orElseThrow();
    final Form form = new Form(CARD_TEXT_WIDTH);
    form.setBorder(BorderFactory.createEmptyBorder());
    final List<NewRow> rows = new ArrayList<>();
    final Map<DetectedTerritory, JComboBox<String>> keepers = new LinkedHashMap<>();
    final Map<Group, JCheckBox> takes = new LinkedHashMap<>();
    // lines drawn into the map's own picture stay with Cancel; a picture from a file is not taken
    final boolean drawnHere = from.picture().equals(redrawn.files().picture());
    final List<Stroke> strokes = drawnHere ? project.drawnStrokes() : List.of();
    final Map<Group, List<String>> whyOff = new LinkedHashMap<>();
    redrawn
        .groups()
        .forEach(
            group -> whyOff.put(group, whyOff(group, strokes, from, redrawn, project.game())));
    final String cancel =
        strokes.isEmpty()
            ? " Cancel changes nothing."
            : whyOff.values().stream().anyMatch(why -> !why.isEmpty())
                ? " Cancel keeps your lines: close a gap with a border tool and make"
                    + " territories again."
                : " Cancel keeps your lines.";
    final Set<Group> outside =
        redrawn.groups().stream()
            .filter(group -> isOutside(from, group, strokes))
            .collect(Collectors.toUnmodifiableSet());
    final Map<DetectedTerritory, String> names = names(project, from, redrawn, whyOff, outside);
    final String nothing =
        drawnHere
            ? "The borders stay as they were."
            : "Takes the new picture; the borders stay as they were.";
    final JLabel summary = wrapped("", WIDTH);
    final Runnable check =
        () -> {
          showRefused(project, rows);
          summary.setText(
              html(summary(choices(rows, keepers, takes), takes.size(), nothing, cancel), WIDTH));
        };
    final JButton all = new JButton("All");
    final JButton none = new JButton("None");
    Theme.setTertiaryButtonStyle(all);
    Theme.setTertiaryButtonStyle(none);
    all.setToolTipText("Take every change");
    none.setToolTipText("Keep every change as it was");
    all.addActionListener(e -> takeAll(takes, true));
    none.addActionListener(e -> takeAll(takes, false));
    final List<JComponent> actions = new ArrayList<>();
    if (!redrawn.merged().isEmpty()) {
      actions.add(Help.button(REMOVED));
    }
    actions.addAll(List.of(all, none));
    form.row(
        heading(
            "Changes (" + redrawn.groups().size() + ")", 0, actions.toArray(JComponent[]::new)));
    form.row(secondary("Unticked, a change stays as it was: old borders, no merge, nothing new."));
    final JPanel cards = new JPanel();
    cards.setLayout(new BoxLayout(cards, BoxLayout.Y_AXIS));
    cards.setOpaque(false);
    final List<Runnable> pictures = new ArrayList<>();
    for (final Group group : redrawn.groups()) {
      if (cards.getComponentCount() > 0) {
        cards.add(Box.createVerticalStrut(Theme.GAP_S));
      }
      cards.add(
          groupCard(
              from,
              redrawn,
              group,
              whyOff.get(group),
              outside.contains(group),
              names,
              rows,
              keepers,
              takes,
              check,
              pictures));
    }
    if (redrawn.groups().size() < FOLDED_FROM) {
      pictures.forEach(Runnable::run);
    } else {
      final JButton fold = Theme.newFoldButton();
      final String label = "Show them (" + redrawn.groups().size() + ")";
      Theme.showFold(fold, label, false);
      cards.setVisible(false);
      fold.addActionListener(
          e -> {
            pictures.forEach(Runnable::run);
            pictures.clear();
            cards.setVisible(!cards.isVisible());
            Theme.showFold(fold, label, cards.isVisible());
            cards.revalidate();
          });
      form.row(fold);
    }
    form.row(cards);
    form.end();
    check.run();
    final JScrollPane scroll = SwingComponents.newJScrollPane(form);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    final JPanel root = new JPanel(new BorderLayout(0, Theme.GAP_M));
    root.setOpaque(false);
    root.add(summary, BorderLayout.NORTH);
    final JPanel body = new JPanel(new BorderLayout(0, Theme.GAP_M));
    body.setOpaque(false);
    body.add(scroll, BorderLayout.CENTER);
    // room the dialog has over is left below everything, not between the cards and the footer
    final JPanel hug = new JPanel(new BorderLayout());
    hug.setOpaque(false);
    hug.add(body, BorderLayout.NORTH);
    root.add(hug, BorderLayout.CENTER);
    int fixed = summary.getPreferredSize().height + Theme.GAP_M;
    if (!redrawn.merged().isEmpty()) {
      final JLabel footer = secondary("A territory still named in triggers keeps its old border.");
      body.add(footer, BorderLayout.SOUTH);
      fixed += footer.getPreferredSize().height + Theme.GAP_M;
    }
    scroll.setPreferredSize(
        new Dimension(WIDTH, Math.min(MAX_HEIGHT - fixed, form.getPreferredSize().height + 4)));
    return new Content(
        root,
        () -> refusedName(project, rows),
        () -> choices(rows, keepers, takes),
        () -> takeAll(takes, true),
        () -> takeAll(takes, false));
  }

  /**
   * On a map without territories yet, eg Done after drawing, every area is taken, so instead of
   * cards one line that counts what Done makes and how many territories have no name yet, then
   * the names in two lists, apart: Land, those without a name first, then from A to Z, and Sea
   * zones as they lie, under the prefix their numbered ones are named by, so a prefix typed anew
   * is seen to rename them. Beside each other where the dialog has the room, else land above. A
   * field's area shows beside the lists while it has the focus. Land is named by Draw's names
   * ({@link #wanted}), else "Territory n"; sea zones too, else the prefix field's "Sea Zone n",
   * which renames every such name not typed over. A territory of several areas, eg an island
   * joined in Draw, says so, in the summary and in its row. A row is made when it first comes
   * into view, as a map may have thousands of areas.
   */
  private static Content nameList(
      final MapProject project, final MapFiles from, final Redrawn redrawn) {
    final BufferedImage picture = redrawn.files().picture().orElseThrow();
    final Map<DetectedTerritory, String> wanted = wanted(from, redrawn);
    final List<DetectedTerritory> areas =
        redrawn.groups().stream().flatMap(group -> group.added().stream()).toList();
    final Proposed proposed = proposed(project, wanted, areas, picture.getHeight());
    final List<Named> all =
        Stream.concat(proposed.land().stream(), proposed.sea().stream())
            .map(
                a ->
                    new Named(
                        proposed.partsOf(a), proposed.named().get(a), !wanted.containsKey(a)))
            .toList();
    final List<Named> unnamedLand = all.stream().filter(n -> n.numbered && !n.sea()).toList();
    final List<Named> unnamedSea = all.stream().filter(n -> n.numbered && n.sea()).toList();
    final List<Named> named =
        all.stream()
            .filter(n -> !n.numbered)
            .sorted(Comparator.comparing(n -> n.name, String.CASE_INSENSITIVE_ORDER))
            .toList();
    final JLabel preview = new JLabel();
    preview.setPreferredSize(new Dimension(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT));
    preview.setVerticalAlignment(JLabel.TOP);
    final Runnable check = () -> showNames(project, all);
    final Function<Named, Row> row = n -> new Row(() -> nameRow(n, picture, preview, check));
    // what needs a name on top, then the named from A to Z
    final LazyRows land = new LazyRows();
    land.show(
        Stream.concat(unnamedLand.stream(), named.stream().filter(n -> !n.sea())).map(row).toList());
    // every sea zone as it lies, so a new prefix is seen to rename the numbered ones
    final LazyRows sea = new LazyRows();
    sea.show(all.stream().filter(Named::sea).map(row).toList());
    final List<JComponent> lists = new ArrayList<>();
    if (!proposed.land().isEmpty()) {
      lists.add(
          listed(
              heading("Land (" + proposed.land().size() + ")", 0), Optional.empty(), land));
    }
    if (!proposed.sea().isEmpty()) {
      lists.add(
          listed(
              heading("Sea zones (" + proposed.sea().size() + ")", 0),
              unnamedSea.isEmpty()
                  ? Optional.empty()
                  : Optional.of(prefixRow(project, unnamedSea, all, check)),
              sea));
    }
    all.stream()
        .filter(n -> n.numbered)
        .findFirst()
        .or(() -> all.stream().findFirst())
        .ifPresent(n -> preview.setIcon(thumbnail(picture, n.outlines(), List.of())));
    final boolean drawnHere = from.picture().equals(redrawn.files().picture());
    final int unnamed = unnamedLand.size();
    // numbered sea zones are usual: said, not asked for
    final String numbered =
        unnamedSea.isEmpty()
            ? ""
            : unnamedSea.size() == proposed.sea().size()
                ? unnamedSea.size() == 1 ? "the sea zone is numbered" : "the sea zones are numbered"
                : count(unnamedSea.size(), "sea zone is numbered", "sea zones are numbered");
    final JPanel summary = new JPanel();
    summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
    summary.setOpaque(false);
    summary.add(
        leftAligned(
            wrapped(
                count(proposed.land().size(), "territory", "territories")
                    + " and "
                    + count(proposed.sea().size(), "sea zone", "sea zones")
                    + ". "
                    + (unnamed == 0
                        ? numbered.isEmpty()
                            ? "All are named."
                            : "All territories are named; " + numbered + "."
                        : (unnamed == 1 ? "1 territory has" : unnamed + " territories have")
                            + " no name yet: name "
                            + (unnamed == 1 ? "it" : "them")
                            + " here or later in Territories.")
                    + (drawnHere && !project.drawnStrokes().isEmpty()
                        ? " Cancel keeps your lines."
                        : " Cancel changes nothing."),
                WIDTH)));
    final List<String> joined =
        all.stream()
            .filter(n -> n.parts.size() > 1)
            .map(n -> n.name + " (" + n.parts.size() + " parts)")
            .toList();
    if (!joined.isEmpty()) {
      summary.add(Box.createVerticalStrut(Theme.GAP_XS));
      summary.add(
          leftAligned(
              wrapped(
                  "Areas of one name become one territory: "
                      + String.join(", ", joined.subList(0, Math.min(MOST_JOINED, joined.size())))
                      + (joined.size() > MOST_JOINED
                          ? " and " + (joined.size() - MOST_JOINED) + " more."
                          : "."),
                  WIDTH)));
    }
    final JPanel root = new JPanel(new BorderLayout(Theme.GAP_M, Theme.GAP_M));
    root.setOpaque(false);
    root.add(summary, BorderLayout.NORTH);
    root.add(
        new Lists(lists, MAX_HEIGHT - summary.getPreferredSize().height - Theme.GAP_M),
        BorderLayout.CENTER);
    root.add(preview, BorderLayout.EAST);
    check.run();
    return new Content(
        root,
        () -> all.stream().filter(n -> n.refused).map(n -> n.name).findFirst(),
        () -> {
          // every area of a territory is added under its one name, so Done makes one of them
          final Map<DetectedTerritory, DetectedTerritory> added = new LinkedHashMap<>();
          all.forEach(
              n ->
                  n.parts.forEach(
                      part ->
                          added.put(
                              part,
                              new DetectedTerritory(
                                  n.name, part.water(), part.outlines(), part.center()))));
          return new RedrawChoices(added, Map.of(), Set.of());
        },
        () -> {},
        () -> {});
  }

  // how many joined territories the summary names
  private static final int MOST_JOINED = 6;
  // a list of names: its field with the note after it, eg "2 parts"
  private static final int LIST_WIDTH = 330;

  /** A list under its heading, the sea zones' under their prefix too; it scrolls by itself. */
  private static JComponent listed(
      final JComponent heading, final Optional<JComponent> above, final LazyRows rows) {
    final JScrollPane scroll = SwingComponents.newJScrollPane(rows);
    scroll.setBorder(BorderFactory.createEmptyBorder());
    scroll.getVerticalScrollBar().setUnitIncrement(rows.rowHeight);
    scroll.getViewport().addChangeListener(e -> rows.makeIn(scroll.getViewport().getViewRect()));
    final JPanel top = new JPanel();
    top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
    top.setOpaque(false);
    top.add(leftAligned(heading));
    above.ifPresent(part -> top.add(leftAligned(part)));
    final JPanel list = new JPanel(new BorderLayout(0, Theme.GAP_XS));
    list.setOpaque(false);
    list.add(top, BorderLayout.NORTH);
    list.add(scroll, BorderLayout.CENTER);
    return list;
  }

  /**
   * Done's lists, land left and sea zones right where they have the room beside each other, else
   * one under the other; as high as the longer one, up to a height they scroll from.
   */
  private static final class Lists extends JPanel {
    @java.io.Serial private static final long serialVersionUID = 1L;
    private final int most;

    Lists(final List<JComponent> lists, final int most) {
      super(null);
      this.most = most;
      setOpaque(false);
      lists.forEach(this::add);
    }

    @Override
    public Dimension getPreferredSize() {
      int high = 0;
      for (final Component list : getComponents()) {
        high = Math.max(high, list.getPreferredSize().height);
      }
      final int lists = getComponentCount();
      return new Dimension(
          lists * LIST_WIDTH + Math.max(0, lists - 1) * Theme.GAP_L, Math.min(high, most));
    }

    @Override
    public void doLayout() {
      final int lists = getComponentCount();
      if (lists == 0) {
        return;
      }
      final boolean beside = getWidth() >= lists * LIST_WIDTH + (lists - 1) * Theme.GAP_L;
      final int wide = beside ? (getWidth() - (lists - 1) * Theme.GAP_L) / lists : getWidth();
      final int high = beside ? getHeight() : (getHeight() - (lists - 1) * Theme.GAP_M) / lists;
      for (int i = 0; i < lists; i++) {
        getComponent(i)
            .setBounds(
                beside ? i * (wide + Theme.GAP_L) : 0,
                beside ? 0 : i * (high + Theme.GAP_M),
                wide,
                high);
      }
    }
  }

  /**
   * A territory to come in Done's list: its areas, the listed one first, its name as typed so
   * far, and its field and note once its row was shown.
   */
  private static final class Named {
    private final List<DetectedTerritory> parts;
    private final boolean numbered;
    private String name;
    private boolean refused;
    private Optional<JTextField> field = Optional.empty();
    private final JLabel note = Theme.newSecondaryLabel("");

    Named(final List<DetectedTerritory> parts, final String name, final boolean numbered) {
      this.parts = parts;
      this.name = name;
      this.numbered = numbered;
    }

    boolean sea() {
      return parts.getFirst().water();
    }

    List<Polygon> outlines() {
      return parts.stream().flatMap(part -> part.outlines().stream()).toList();
    }

    void rename(final String to) {
      name = to;
      field.filter(f -> !f.getText().equals(to)).ifPresent(f -> f.setText(to));
    }
  }

  /** A row of the list, made when it first shows. */
  private static final class Row {
    private final Supplier<JComponent> make;
    private Optional<JComponent> made = Optional.empty();

    Row(final Supplier<JComponent> make) {
      this.make = make;
    }

    JComponent component() {
      if (made.isEmpty()) {
        made = Optional.of(make.get());
      }
      return made.get();
    }
  }

  /** Rows of one height under each other, each made when it first comes into view. */
  private static final class LazyRows extends JPanel {
    @java.io.Serial private static final long serialVersionUID = 1L;
    // the rows made at once, before the list has a size: a screen of them
    private static final int FIRST = 20;
    private final int rowHeight = new JTextField().getPreferredSize().height + Theme.GAP_XS;
    private transient List<Row> rows = List.of();
    private final java.util.BitSet added = new java.util.BitSet();

    LazyRows() {
      super(null);
      setOpaque(false);
    }

    void show(final List<Row> shown) {
      rows = List.copyOf(shown);
      added.clear();
      removeAll();
      makeIn(getVisibleRect());
      revalidate();
      repaint();
    }

    /** Makes the rows in the part in view and a screen below it, so Tab goes on. */
    void makeIn(final Rectangle view) {
      final int from = Math.max(0, view.y / rowHeight);
      final int to = Math.min(rows.size(), (view.y + view.height) / rowHeight + 1 + FIRST);
      for (int i = from; i < to; i++) {
        if (!added.get(i)) {
          // in the list's order, which is the order Tab goes
          add(rows.get(i).component(), added.get(0, i).cardinality());
          added.set(i);
        }
      }
      doLayout();
    }

    @Override
    public Dimension getPreferredSize() {
      return new Dimension(0, rows.size() * rowHeight);
    }

    // in a scroll pane: as high as its rows, which the lists' panel cuts to its room
    public Dimension getPreferredScrollableViewportSize() {
      return getPreferredSize();
    }

    @Override
    public void doLayout() {
      for (int i = added.nextSetBit(0); i >= 0; i = added.nextSetBit(i + 1)) {
        rows.get(i).component().setBounds(0, i * rowHeight, getWidth(), rowHeight);
      }
    }
  }

  /** A territory's name field and what is to say of it; with the focus its areas show beside. */
  private static JComponent nameRow(
      final Named named, final BufferedImage picture, final JLabel preview, final Runnable check) {
    final JTextField name = new JTextField(named.name, 22);
    name.getAccessibleContext().setAccessibleName("Name of the new territory");
    name.addFocusListener(
        new FocusAdapter() {
          @Override
          public void focusGained(final FocusEvent e) {
            preview.setIcon(thumbnail(picture, named.outlines(), List.of()));
            // a row reached by Tab comes into view
            name.scrollRectToVisible(new Rectangle(name.getSize()));
          }
        });
    named.field = Optional.of(name);
    OnTyping.attach(
        name,
        () -> {
          named.name = name.getText();
          check.run();
        });
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, Theme.GAP_S, 0));
    row.setOpaque(false);
    row.add(name);
    row.add(named.note);
    check.run();
    return row;
  }

  /**
   * The numbered sea zones in one line, "32 sea zones, numbered: [Sea Zone] 1 to 32": the prefix
   * typed anew renames each of them not typed over.
   */
  private static JComponent prefixRow(
      final MapProject project,
      final List<Named> numbered,
      final List<Named> all,
      final Runnable check) {
    final List<String> names = new ArrayList<>(numbered.stream().map(n -> n.name).toList());
    final List<String> fixed =
        all.stream().filter(n -> !numbered.contains(n)).map(n -> n.name).toList();
    final JTextField prefix = new JTextField(SEA_PREFIX, 12);
    prefix.getAccessibleContext().setAccessibleName("Sea zones are named");
    prefix.setToolTipText("Renames each numbered sea zone not typed over");
    OnTyping.attach(
        prefix,
        () -> {
          final List<String> renamed =
              numbered(project, prefix.getText().strip(), numbered.size(), fixed);
          for (int i = 0; i < numbered.size(); i++) {
            if (numbered.get(i).name.equals(names.get(i))) {
              numbered.get(i).rename(renamed.get(i));
            }
            names.set(i, renamed.get(i));
          }
          check.run();
        });
    final JLabel title =
        new JLabel(count(numbered.size(), "sea zone", "sea zones") + ", numbered:");
    title.setLabelFor(prefix);
    return line(
        title, prefix, new JLabel(numbered.size() == 1 ? "1" : "1 to " + numbered.size()));
  }

  /**
   * Each name the map cannot take, or that another territory of the list has too, whatever its
   * capitals, is refused and says so at its field, with what else is to say of it: its areas.
   */
  private static void showNames(final MapProject project, final List<Named> all) {
    final Map<String, Integer> uses = new HashMap<>();
    all.forEach(n -> uses.merge(n.name.toLowerCase(Locale.ROOT), 1, Integer::sum));
    for (final Named each : all) {
      each.refused =
          !project.isFreeName(each.name) || uses.get(each.name.toLowerCase(Locale.ROOT)) > 1;
      if (each.field.isPresent()) {
        each.field
            .get()
            .putClientProperty(
                FlatClientProperties.OUTLINE,
                each.refused ? FlatClientProperties.OUTLINE_ERROR : null);
        final String parts =
            each.parts.size() > 1
                ? each.parts.size() + " parts"
                : each.sea() && !each.numbered ? "sea zone" : "";
        each.note.setText(each.refused ? NAME_REFUSED : parts);
        each.note.setForeground(
            each.refused ? Theme.getDangerColor() : Theme.getSecondaryTextColor());
        each.note.setToolTipText(
            each.parts.size() > 1 && !each.refused
                ? "Its areas carry one name, eg an island joined in Draw: Done makes one"
                    + " territory of them"
                : null);
      }
    }
  }

  /**
   * The territories of a map without territories yet, in reading order, each with the name
   * proposed. Areas of one side wanted under one name are one territory, eg an island joined to
   * its mainland: listed by its biggest area, all of them named alike.
   *
   * @param parts for each listed area of a territory of several its areas, the listed one first
   */
  record Proposed(
      List<DetectedTerritory> land,
      List<DetectedTerritory> sea,
      Map<DetectedTerritory, String> named,
      Map<DetectedTerritory, List<DetectedTerritory>> parts) {

    /** The areas of the territory the area is listed for: itself, or all joined to it. */
    List<DetectedTerritory> partsOf(final DetectedTerritory listed) {
      return parts.getOrDefault(listed, List.of(listed));
    }
  }

  /**
   * The names proposed for the areas of a map without territories yet: the names wanted ({@link
   * #wanted}) first, so they keep their plain form, then "Territory n" and "Sea Zone n".
   *
   * @param height the picture's, as the areas are read in bands of rows
   */
  static Proposed proposed(
      final MapProject project,
      final Map<DetectedTerritory, String> wanted,
      final List<DetectedTerritory> areas,
      final int height) {
    final Map<String, List<DetectedTerritory>> alike = new LinkedHashMap<>();
    areas.stream()
        .filter(wanted::containsKey)
        .sorted(Comparator.comparingDouble(a -> -size(a)))
        .forEach(
            a ->
                alike
                    .computeIfAbsent(
                        // whatever its capitals: "Spain" and "spain" are one name
                        (a.water() ? "sea " : "land ") + wanted.get(a).toLowerCase(Locale.ROOT),
                        k -> new ArrayList<>())
                    .add(a));
    final Map<DetectedTerritory, List<DetectedTerritory>> parts = new HashMap<>();
    final Set<DetectedTerritory> joined = new HashSet<>();
    alike.values().stream()
        .filter(group -> group.size() > 1)
        .forEach(
            group -> {
              parts.put(group.getFirst(), List.copyOf(group));
              joined.addAll(group.subList(1, group.size()));
            });
    final List<DetectedTerritory> listed = areas.stream().filter(a -> !joined.contains(a)).toList();
    final List<DetectedTerritory> land = inReadingOrder(ofKind(listed, false), height);
    final List<DetectedTerritory> sea = inReadingOrder(ofKind(listed, true), height);
    // names that differ only in their capitals count as one, so no two territories get such
    final Collection<String> given = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
    final Map<DetectedTerritory, String> named = new HashMap<>();
    Stream.concat(land.stream(), sea.stream())
        .filter(wanted::containsKey)
        .forEach(
            area -> {
              named.put(area, project.freeName(wanted.get(area), given));
              given.add(named.get(area));
            });
    for (final Map.Entry<String, List<DetectedTerritory>> side :
        List.of(Map.entry("Territory", land), Map.entry(SEA_PREFIX, sea))) {
      final List<DetectedTerritory> left =
          side.getValue().stream().filter(a -> !named.containsKey(a)).toList();
      final List<String> names = numbered(project, side.getKey(), left.size(), given);
      given.addAll(names);
      for (int i = 0; i < left.size(); i++) {
        named.put(left.get(i), names.get(i));
      }
    }
    parts.forEach((first, group) -> group.forEach(part -> named.put(part, named.get(first))));
    return new Proposed(land, sea, named, parts);
  }

  // all its outlines' area, by which a territory's biggest area is its first
  private static double size(final DetectedTerritory area) {
    return area.outlines().stream().mapToDouble(TerritoryGrid::area).sum();
  }

  /**
   * Top left to bottom right: by the center's row, rows about as many as the areas' square root
   * over the picture's height, then by its x.
   */
  private static List<DetectedTerritory> inReadingOrder(
      final List<DetectedTerritory> areas, final int height) {
    final int band =
        Math.max(1, height / Math.max(1, (int) Math.round(Math.sqrt(areas.size()))));
    return areas.stream()
        .sorted(
            Comparator.<DetectedTerritory>comparingInt(a -> a.center().y / band)
                .thenComparingInt(a -> a.center().x))
        .toList();
  }

  /** "Sea Zone 1", "Sea Zone 2"…, skipping numbers the map or the names given have. */
  private static List<String> numbered(
      final MapProject project,
      final String prefix,
      final int n,
      final Collection<String> given) {
    final List<String> names = new ArrayList<>();
    // a prefix no name may hold, eg one typed as far as "Sea (", frees no number: numbered all
    // the same, the rows telling why
    final boolean anyFree = prefix.chars().noneMatch(c -> ":<(".indexOf(c) >= 0);
    for (int k = 1; names.size() < n; k++) {
      final String name = (prefix + " " + k).strip();
      if (!anyFree || project.isFreeName(name) && !given.contains(name)) {
        names.add(name);
      }
    }
    return names;
  }

  private static JComponent leftAligned(final JComponent component) {
    component.setAlignmentX(Component.LEFT_ALIGNMENT);
    return component;
  }

  /**
   * Why a change starts off after border lines drawn: no stroke touched it ({@link Stroke#crosses}); or
   * land runs where no erased or painted stroke lets it ({@link Stroke#lets}), eg through a gap: a
   * territory taking part of another, or territories becoming one. None without strokes, eg from
   * a new picture, where every change starts taken.
   */
  private static List<String> whyOff(
      final Group group,
      final List<Stroke> strokes,
      final MapFiles from,
      final Redrawn redrawn,
      final Game game) {
    if (strokes.isEmpty()) {
      return List.of();
    }
    if (strokes.stream().noneMatch(stroke -> stroke.crosses(group, from, redrawn))
        && !closedIn(group, strokes)) {
      return List.of(UNTOUCHED);
    }
    final List<String> leaks = new ArrayList<>();
    final Map<String, List<String>> mergeOf = new HashMap<>();
    for (final DetectedTerritory area : group.merged()) {
      final List<String> members = redrawn.merged().get(area);
      members.forEach(m -> mergeOf.put(m, members));
      leaks.addAll(unerased(members, strokes, from, game));
    }
    group.moves().stream()
        .filter(
            move ->
                mergeOf.getOrDefault(move.into(), List.of(move.into())).stream()
                    .noneMatch(
                        into ->
                            strokes.stream()
                                .anyMatch(
                                    s -> s.lets(new MapFiles.Move(into, move.from()), from, game))))
        .forEach(
            move ->
                leaks.add(
                    together(mergeOf.getOrDefault(move.into(), List.of(move.into())))
                        + " would take part of "
                        + move.from()
                        + how(List.of(move.into(), move.from()), strokes, from)));
    return List.copyOf(leaks);
  }

  /**
   * Whether lines drawn close around a new area of the group without reaching it, eg an island
   * traced a little off its coast: its center lies inside a ring of what the lines near it
   * cover, and that ring is within {@value #TRACED} px of the area all around; an area far
   * inside a big loop is not what the loop was drawn for.
   */
  private static boolean closedIn(final Group group, final List<Stroke> strokes) {
    return group.added().stream()
        .anyMatch(
            area -> {
              final Rectangle bounds =
                  area.outlines().stream()
                      .map(Polygon::getBounds)
                      .reduce(Rectangle::union)
                      .orElseGet(Rectangle::new);
              final Area lines = new Area();
              strokes.stream()
                  .filter(stroke -> stroke.kind() == MapProject.Kind.DRAWN)
                  .filter(stroke -> stroke.region().intersects(bounds))
                  .forEach(stroke -> lines.add(stroke.area()));
              bounds.grow(TRACED, TRACED);
              return ringsOf(lines).stream()
                  .anyMatch(
                      ring ->
                          ring.contains(area.center()) && bounds.contains(ring.getBounds2D()));
            });
  }

  /** Each closed line of the shape's outline as a shape of its own, a hole's too. */
  private static List<Path2D> ringsOf(final Area shape) {
    final List<Path2D> rings = new ArrayList<>();
    final double[] at = new double[6];
    for (final PathIterator path = shape.getPathIterator(null, 1); !path.isDone(); path.next()) {
      switch (path.currentSegment(at)) {
        case PathIterator.SEG_MOVETO -> {
          rings.add(new Path2D.Double());
          rings.getLast().moveTo(at[0], at[1]);
        }
        case PathIterator.SEG_LINETO -> rings.getLast().lineTo(at[0], at[1]);
        default -> rings.getLast().closePath();
      }
    }
    return rings;
  }

  /**
   * What of a merge no erased stroke lets: its territories joined by the pairs an erased stroke
   * reaches both of; each set apart from the biggest would join it through a gap.
   */
  private static List<String> unerased(
      final List<String> members,
      final List<Stroke> strokes,
      final MapFiles from,
      final Game game) {
    final Map<String, Set<String>> setOf = new LinkedHashMap<>();
    members.forEach(m -> setOf.put(m, new LinkedHashSet<>(List.of(m))));
    for (final String one : members) {
      for (final String other : members) {
        if (!one.equals(other)
            && setOf.get(one) != setOf.get(other)
            && strokes.stream()
                .anyMatch(s -> s.lets(new MapFiles.Move(one, other), from, game))) {
          final Set<String> joined = setOf.get(one);
          joined.addAll(setOf.get(other));
          joined.forEach(m -> setOf.put(m, joined));
        }
      }
    }
    final List<Set<String>> sets = setOf.values().stream().distinct().toList();
    if (sets.size() == 1) {
      return List.of();
    }
    if (sets.size() == members.size()) {
      return List.of(together(members) + " would become one" + how(members, strokes, from));
    }
    final Set<String> biggest =
        sets.stream().max(Comparator.comparingInt(Set::size)).orElseThrow();
    return sets.stream()
        .filter(set -> set != biggest)
        .map(
            set ->
                together(List.copyOf(set))
                    + " would join "
                    + together(List.copyOf(biggest))
                    + how(members, strokes, from))
        .toList();
  }

  /**
   * How land runs between the territories though no stroke lets it: past their border, where land
   * was painted over two of them, else through a gap in a line.
   */
  private static String how(
      final List<String> territories, final List<Stroke> strokes, final MapFiles from) {
    final boolean painted =
        territories.stream()
            .anyMatch(
                one ->
                    territories.stream()
                        .anyMatch(
                            other ->
                                !one.equals(other)
                                    && strokes.stream()
                                        .anyMatch(
                                            s ->
                                                s.paintedOver(
                                                    new MapFiles.Move(one, other), from))));
    return painted
        ? " through land painted past their border."
        : " through a gap in the line.";
  }

  /**
   * The new areas' names, those of the changes that start taken first, so they get the plain
   * ones, eg "New territory" before "New territory 2"; an area a name is meant for ({@link
   * #wanted}) is named after it, with a number when the map has the name.
   */
  private static Map<DetectedTerritory, String> names(
      final MapProject project,
      final MapFiles from,
      final Redrawn redrawn,
      final Map<Group, List<String>> whyOff,
      final Set<Group> outside) {
    return newNames(
        project,
        wanted(from, redrawn),
        Stream.concat(
                redrawn.groups().stream()
                    .filter(group -> startsTaken(group, whyOff.get(group), outside)),
                redrawn.groups().stream()
                    .filter(group -> !startsTaken(group, whyOff.get(group), outside)))
            .flatMap(group -> group.added().stream())
            .toList());
  }

  /** The names of new areas of a map with territories, in their order: the one wanted, else new. */
  static Map<DetectedTerritory, String> newNames(
      final MapProject project,
      final Map<DetectedTerritory, String> wanted,
      final List<DetectedTerritory> added) {
    final Map<DetectedTerritory, String> names = new HashMap<>();
    final List<String> given = new ArrayList<>();
    for (final DetectedTerritory area : added) {
      final String name =
          project.freeName(
              Optional.ofNullable(wanted.get(area))
                  .orElse(area.water() ? "New sea zone" : "New territory"),
              given);
      names.put(area, name);
      given.add(name);
    }
    return names;
  }

  /**
   * The names meant for new areas: each of Draw's names for the territories to come ({@link
   * MapFiles#nameHints}; labels are look only) goes to the smallest outline around its point, as
   * a click finds a territory ({@link MapFiles#territoryAt}), so an enclave's name stays the
   * enclave's, if that area is of its kind, land or sea, so an islet's name does not name its sea
   * zone; an area keeps the first name it gets, and one inside an old territory's smaller outline
   * names nothing. A name on one line, cut before the characters a territory's name may not have;
   * none left, no name.
   */
  static Map<DetectedTerritory, String> wanted(final MapFiles from, final Redrawn redrawn) {
    final List<DetectedTerritory> added =
        redrawn.groups().stream().flatMap(group -> group.added().stream()).toList();
    return plainNames(givers(from.nameHints(), added, from.polygons()));
  }

  /** Each name on one line, without the areas whose name has nothing left. */
  static Map<DetectedTerritory, String> plainNames(
      final Map<DetectedTerritory, MapFiles.NameHint> givers) {
    final Map<DetectedTerritory, String> names = new HashMap<>();
    givers.forEach((area, hint) -> names.put(area, plain(hint.name())));
    names.values().removeIf(String::isEmpty);
    return names;
  }

  /** The name point that names each area, by the rule of {@link #wanted}: the first of an area. */
  static Map<DetectedTerritory, MapFiles.NameHint> givers(
      final Collection<MapFiles.NameHint> hints,
      final List<DetectedTerritory> added,
      final Map<String, List<Polygon>> old) {
    final Map<DetectedTerritory, MapFiles.NameHint> givers = new HashMap<>();
    final List<DetectedTerritory> land = ofKind(added, false);
    final List<DetectedTerritory> sea = ofKind(added, true);
    for (final MapFiles.NameHint hint : hints) {
      smallestAt(hint.surface() == MapPicture.Surface.SEA ? sea : land, old, hint.at())
          .ifPresent(area -> givers.putIfAbsent(area, hint));
    }
    return givers;
  }

  // only areas of the name's kind, so a lake inside a land territory does not keep its name away
  private static List<DetectedTerritory> ofKind(
      final List<DetectedTerritory> added, final boolean sea) {
    return added.stream().filter(area -> area.water() == sea).toList();
  }

  /** The new area whose outline is the smallest around the point, unless an old one is smaller. */
  private static Optional<DetectedTerritory> smallestAt(
      final List<DetectedTerritory> added,
      final Map<String, List<Polygon>> old,
      final Point at) {
    Optional<DetectedTerritory> found = Optional.empty();
    double smallest = Double.MAX_VALUE;
    for (final DetectedTerritory area : added) {
      for (final Polygon outline : area.outlines()) {
        if (outline.contains(at) && size(outline) < smallest) {
          smallest = size(outline);
          found = Optional.of(area);
        }
      }
    }
    for (final List<Polygon> outlines : old.values()) {
      for (final Polygon outline : outlines) {
        if (outline.contains(at) && size(outline) < smallest) {
          smallest = size(outline);
          found = Optional.empty();
        }
      }
    }
    return found;
  }

  private static double size(final Polygon outline) {
    final Rectangle box = outline.getBounds();
    return (double) box.width * box.height;
  }

  /** The text on one line, cut before the first character a territory's name may not have. */
  static String plain(final String text) {
    return text.replaceAll("\\s+", " ").split("[:<(]", 2)[0].strip();
  }

  // a new area over no old outline, eg a frame or a legend box, is no territory unless chosen
  private static boolean startsTaken(
      final Group group, final List<String> whyOff, final Set<Group> outside) {
    return whyOff.isEmpty() && !outside.contains(group);
  }

  /**
   * Whether the change counts as lying over no old outline: it changes no territory, as a frame
   * or a legend box, and also as an area the picture shows inside a territory that keeps its
   * outline, eg a lake or a box printed in a sea zone, which a redraw from a picture must not
   * make a territory unasked. Not when lines were drawn and its new area lies in a territory, eg
   * an islet drawn into a sea zone: that is meant.
   */
  private static boolean isOutside(
      final MapFiles from, final Group group, final List<Stroke> strokes) {
    return group.territories().isEmpty()
        && (strokes.isEmpty()
            || group.added().stream()
                .noneMatch(
                    area -> from.territoryAt(area.center().x, area.center().y).isPresent()));
  }

  /**
   * A group's card: what taking it does, Take, why it starts off if it does, which territory keeps
   * each merged area and the new areas' rows, all off while it is not taken. Its picture is drawn
   * by the runnable it adds to pictures.
   */
  private static JComponent groupCard(
      final MapFiles from,
      final Redrawn redrawn,
      final Group group,
      final List<String> whyOff,
      final boolean outside,
      final Map<DetectedTerritory, String> names,
      final List<NewRow> rows,
      final Map<DetectedTerritory, JComboBox<String>> keepers,
      final Map<Group, JCheckBox> takes,
      final Runnable check,
      final List<Runnable> pictures) {
    final JCheckBox take = new JCheckBox("Take", whyOff.isEmpty() && !outside);
    take.getAccessibleContext().setAccessibleName("Take this change");
    takes.put(group, take);
    final List<JComponent> lines = new ArrayList<>();
    lines.add(line(take));
    lines.add(wrapped(whatTakeDoes(from, group, redrawn), CARD_TEXT_WIDTH));
    whyOff.forEach(why -> lines.add(secondary(why)));
    final List<JComponent> parts = new ArrayList<>();
    for (final DetectedTerritory area : group.merged()) {
      final JComboBox<String> keeper =
          new JComboBox<>(redrawn.merged().get(area).toArray(String[]::new));
      keeper.setToolTipText("Territory keeping the merged area");
      keeper.getAccessibleContext().setAccessibleName("Territory keeping the merged area");
      keeper.addItemListener(e -> check.run());
      keepers.put(area, keeper);
      lines.add(line(new JLabel("Merged area kept by"), keeper));
      parts.add(keeper);
    }
    for (final DetectedTerritory area : group.added()) {
      final NewRow row =
          newRow(area, names.get(area), outside, check, lines);
      rows.add(row);
      parts.addAll(List.of(row.name(), row.kind()));
    }
    final Runnable enable =
        () -> {
          parts.forEach(part -> part.setEnabled(take.isSelected()));
          check.run();
        };
    take.addItemListener(e -> enable.run());
    parts.forEach(part -> part.setEnabled(take.isSelected()));
    final JLabel thumbnail = new JLabel();
    thumbnail.setPreferredSize(new Dimension(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT));
    pictures.add(
        () ->
            thumbnail.setIcon(
                thumbnail(
                    redrawn.files().picture().orElseThrow(),
                    Stream.of(
                            outlinesOf(redrawn.files(), group.territories()),
                            group.added().stream().flatMap(a -> a.outlines().stream()).toList())
                        .flatMap(List::stream)
                        .toList(),
                    outlinesOf(from, group.territories()))));
    return card(thumbnail, lines.toArray(JComponent[]::new));
  }

  /** "Canton splits in two; Champagne and Alsace become one; new border for Lorraine." */
  private static String whatTakeDoes(
      final MapFiles from, final Group group, final Redrawn redrawn) {
    final List<String> parts = new ArrayList<>();
    final Set<String> told = new HashSet<>();
    for (final DetectedTerritory area : group.merged()) {
      parts.add(together(redrawn.merged().get(area)) + " become one");
      told.addAll(redrawn.merged().get(area));
    }
    int elsewhere = 0;
    final Map<String, Integer> splits = new LinkedHashMap<>();
    for (final DetectedTerritory area : group.added()) {
      final Optional<String> in =
          group.territories().stream()
              .filter(
                  t ->
                      outlinesOf(from, List.of(t)).stream()
                          .anyMatch(o -> o.contains(area.center())))
              .findFirst();
      if (in.isPresent()) {
        splits.merge(in.get(), 1, Integer::sum);
      } else {
        elsewhere++;
      }
    }
    splits.forEach(
        (territory, n) -> {
          if (!told.contains(territory)) {
            parts.add(territory + (n == 1 ? " splits in two" : " splits into " + (n + 1)));
            told.add(territory);
          }
        });
    if (elsewhere > 0) {
      parts.add(count(elsewhere, "new area", "new areas"));
    }
    final List<String> rest = group.territories().stream().filter(t -> !told.contains(t)).toList();
    if (!rest.isEmpty()) {
      parts.add((rest.size() == 1 ? "new border for " : "new borders for ") + together(rest));
    }
    final String text = String.join("; ", parts) + ".";
    return Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  private static List<Polygon> outlinesOf(final MapFiles files, final List<String> territories) {
    return territories.stream()
        .flatMap(t -> files.polygons().getOrDefault(t, List.of()).stream())
        .toList();
  }

  private static void takeAll(final Map<Group, JCheckBox> takes, final boolean take) {
    takes.values().forEach(box -> box.setSelected(take));
  }

  /**
   * "Takes 2 changes (1 new territory, 1 merge). 1 change stays as it was. Cancel…"
   *
   * @param nothing what taking nothing still does
   * @param cancel what Cancel does, a sentence after a space
   */
  private static String summary(
      final RedrawChoices choices, final int total, final String nothing, final String cancel) {
    final int kept = choices.asItWas().size();
    final int taken = total - kept;
    final List<String> parts = new ArrayList<>();
    if (!choices.added().isEmpty()) {
      parts.add(count(choices.territoriesAdded(), "new territory", "new territories"));
    }
    if (!choices.keepers().isEmpty()) {
      parts.add(count(choices.keepers().size(), "merge", "merges"));
    }
    return (taken == 0
            ? nothing
            : "Takes "
                + count(taken, "change", "changes")
                + (parts.isEmpty() ? "" : " (" + String.join(", ", parts) + ")")
                + "."
                + (kept == 0
                    ? ""
                    : kept == 1
                        ? " 1 change stays as it was."
                        : " " + kept + " changes stay as they were."))
        + cancel;
  }

  /** What a redraw taken after the dialog tells: a toast, and a warning only with its own news. */
  record News(String toast, Optional<String> warning) {}

  /**
   * The news of a redraw taken after the dialog: a toast counting what was taken and kept, and a
   * warning only for what the dialog could not show ({@link #notShown}).
   *
   * @param territories the game's territories after the redraw
   * @param stillNamed the territories kept as rules still name them, "territory: where"
   * @param canalsGone the canals removed with merged territories
   */
  static News news(
      final Redrawn redrawn,
      final RedrawChoices choices,
      final List<String> territories,
      final List<String> stillNamed,
      final List<String> canalsGone) {
    final Set<DetectedTerritory> notMerged = new HashSet<>();
    choices.asItWas().forEach(group -> notMerged.addAll(group.merged()));
    int removed = 0;
    for (final Map.Entry<DetectedTerritory, List<String>> merge : redrawn.merged().entrySet()) {
      if (!notMerged.contains(merge.getKey())) {
        final String keeper =
            choices.keepers().getOrDefault(merge.getKey(), merge.getValue().getFirst());
        removed +=
            (int)
                merge.getValue().stream()
                    .filter(m -> !m.equals(keeper) && !territories.contains(m))
                    .count();
      }
    }
    final int changed =
        (int)
            redrawn.groups().stream()
                .filter(group -> !choices.asItWas().contains(group))
                .flatMap(group -> group.territories().stream())
                .filter(territories::contains)
                .count();
    final List<String> parts = new ArrayList<>();
    if (changed > 0) {
      parts.add(count(changed, "territory changed", "territories changed"));
    }
    if (!choices.added().isEmpty()) {
      parts.add(count(choices.territoriesAdded(), "added", "added"));
    }
    if (removed > 0) {
      parts.add(count(removed, "merged into another", "merged into others"));
    }
    final int keptAsItWas = choices.asItWas().size();
    final String notShown = notShown(redrawn, stillNamed, canalsGone);
    return new News(
        (parts.isEmpty() ? "Borders as they were" : "Territories made: " + String.join(", ", parts))
            + (keptAsItWas == 0
                ? ""
                : "; " + count(keptAsItWas, "change kept as it was", "changes kept as they were")),
        notShown.isEmpty() ? Optional.empty() : Optional.of(notShown.strip() + LOOK));
  }

  /**
   * The report of a redraw taken without the dialog, as it found no change to choose: the borders
   * that changed and {@link #notShown}.
   */
  static String report(
      final Redrawn redrawn,
      final List<String> territories,
      final List<String> stillNamed,
      final List<String> canalsGone) {
    final List<String> borders = redrawn.changed().stream().filter(territories::contains).toList();
    return (borders.isEmpty()
            ? "No border changed noticeably."
            : "Borders changed: " + MapMakerWindow.names(borders) + ".")
        + notShown(redrawn, stillNamed, canalsGone)
        + LOOK;
  }

  /**
   * What the dialog does not show, each after a blank line: canals gone, territories still named
   * and those kept as the picture has no area of their own; empty without any.
   */
  private static String notShown(
      final Redrawn redrawn, final List<String> stillNamed, final List<String> canalsGone) {
    final Set<String> merged = new HashSet<>();
    redrawn.merged().values().forEach(merged::addAll);
    // a merged territory is told otherwise: it was removed, or kept its border as still named
    final List<String> kept = redrawn.kept().stream().filter(t -> !merged.contains(t)).toList();
    return (canalsGone.isEmpty()
            ? ""
            : "\n\nCanals removed with them: " + MapMakerWindow.names(canalsGone) + ".")
        + (stillNamed.isEmpty()
            ? ""
            : "\n\nKept their old border, still named: " + MapMakerWindow.names(stillNamed) + ".")
        + (kept.isEmpty()
            ? ""
            : "\n\nThese kept their border, as the picture has no area there of their own: "
                + MapMakerWindow.names(kept)
                + ".");
  }

  private static String count(final int n, final String one, final String many) {
    return n + " " + (n == 1 ? one : many);
  }

  /** "a and b", "a, b and c". */
  private static String together(final List<String> names) {
    return names.size() == 1
        ? names.getFirst()
        : String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.getLast();
  }

  /**
   * A new area's row, its lines added to the card's.
   *
   * @param outside whether it lies over no old outline, eg a frame or a legend box
   */
  private static NewRow newRow(
      final DetectedTerritory area,
      final String named,
      final boolean outside,
      final Runnable check,
      final List<JComponent> lines) {
    final JTextField name = new JTextField(named, 16);
    name.getAccessibleContext().setAccessibleName("Name of the new territory");
    final JComboBox<String> kind = new JComboBox<>(new String[] {LAND, SEA});
    kind.setSelectedItem(area.water() ? SEA : LAND);
    kind.setToolTipText("Land or sea zone");
    kind.getAccessibleContext().setAccessibleName("Land or sea zone");
    final FieldError error = new FieldError(name);
    OnTyping.attach(name, check);
    lines.add(line(new JLabel("Add as"), name, kind));
    lines.add(error);
    if (outside) {
      lines.add(secondary("Outside the old map, eg a frame or a legend box."));
    }
    return new NewRow(area, name, kind, error);
  }

  // a row adds its area when its group is taken
  private static boolean adds(final NewRow row) {
    return row.name().isEnabled();
  }

  /** Each ticked name the map cannot take, or that another ticked row has too, says so. */
  private static void showRefused(final MapProject project, final List<NewRow> rows) {
    final Set<String> names = new HashSet<>();
    for (final NewRow row : rows) {
      final boolean refused = adds(row) && isRefused(project, names, row);
      row.error().setProblem(refused ? Optional.of(NAME_REFUSED) : Optional.empty());
    }
  }

  /** The first ticked name the map cannot take or that another ticked row has too. */
  private static Optional<String> refusedName(final MapProject project, final List<NewRow> rows) {
    final Set<String> names = new HashSet<>();
    return rows.stream()
        .filter(RedrawDialog::adds)
        .filter(r -> isRefused(project, names, r))
        .map(r -> r.name().getText())
        .findFirst();
  }

  private static boolean isRefused(
      final MapProject project, final Set<String> seen, final NewRow row) {
    final String name = row.name().getText();
    // seen first, so a refused name still counts for the rows below it
    final boolean twice = !seen.add(name);
    return twice || !project.isFreeName(name);
  }

  private static JComponent heading(final String text, final int above, final JComponent... actions) {
    final JPanel heading = new JPanel(new BorderLayout());
    heading.setOpaque(false);
    heading.setBorder(BorderFactory.createEmptyBorder(above, 0, 0, 0));
    heading.add(Theme.newSectionLabel(text), BorderLayout.WEST);
    final JPanel right = new JPanel(new FlowLayout(FlowLayout.TRAILING, Theme.GAP_XS, 0));
    right.setOpaque(false);
    for (final JComponent action : actions) {
      right.add(action);
    }
    heading.add(right, BorderLayout.EAST);
    return heading;
  }

  /** The thumbnail at the left, the lines stacked beside it. */
  private static JComponent card(final JLabel thumbnail, final JComponent... lines) {
    final JPanel text = new JPanel();
    text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
    text.setOpaque(false);
    for (final JComponent part : lines) {
      part.setAlignmentX(Component.LEFT_ALIGNMENT);
      if (text.getComponentCount() > 0) {
        text.add(Box.createVerticalStrut(Theme.GAP_XS));
      }
      text.add(part);
    }
    final JPanel card = new JPanel(new BorderLayout(Theme.GAP_M, 0));
    Theme.setCardStyle(card);
    card.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_S, Theme.GAP_S, Theme.GAP_S, Theme.GAP_S));
    card.add(thumbnail, BorderLayout.WEST);
    card.add(text, BorderLayout.CENTER);
    return card;
  }

  private static JPanel line(final JComponent... parts) {
    final JPanel line = new JPanel();
    line.setLayout(new BoxLayout(line, BoxLayout.X_AXIS));
    line.setOpaque(false);
    for (final JComponent part : parts) {
      if (line.getComponentCount() > 0) {
        line.add(Box.createHorizontalStrut(Theme.GAP_S));
      }
      part.setMaximumSize(part.getPreferredSize());
      line.add(part);
    }
    line.setMaximumSize(line.getPreferredSize());
    return line;
  }

  private static JLabel secondary(final String text) {
    final JLabel label = wrapped(text, CARD_TEXT_WIDTH);
    label.setForeground(Theme.getSecondaryTextColor());
    return label;
  }

  private static JLabel wrapped(final String text, final int width) {
    return new JLabel(html(text, width));
  }

  private static String html(final String text, final int width) {
    return "<html><div style='width:"
        + Theme.htmlWidth(width)
        + "'>"
        + SearchList.escape(text)
        + "</div></html>";
  }

  /**
   * The picture around the outlines, fitted into the thumbnail's box, at most at its own size; the
   * outlines in the accent color on a dark halo, those before them, if any, as a thin white line.
   */
  private static ImageIcon thumbnail(
      final BufferedImage picture, final List<Polygon> outlines, final List<Polygon> before) {
    final Rectangle around =
        Stream.concat(outlines.stream(), before.stream())
            .map(Polygon::getBounds)
            .reduce(Rectangle::union)
            .orElseGet(Rectangle::new);
    around.grow(10, 10);
    final double scale =
        Math.min(
            1,
            Math.min(
                (double) THUMBNAIL_WIDTH / Math.max(1, around.width),
                (double) THUMBNAIL_HEIGHT / Math.max(1, around.height)));
    final BufferedImage image =
        new BufferedImage(THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(Color.DARK_GRAY);
    g.fillRect(0, 0, THUMBNAIL_WIDTH, THUMBNAIL_HEIGHT);
    // the area in the middle of the box, the picture around it filling the rest
    g.translate(THUMBNAIL_WIDTH / 2.0, THUMBNAIL_HEIGHT / 2.0);
    g.scale(scale, scale);
    g.translate(-around.getCenterX(), -around.getCenterY());
    final Rectangle crop =
        new Rectangle(
                (int) (around.getCenterX() - THUMBNAIL_WIDTH / 2.0 / scale) - 1,
                (int) (around.getCenterY() - THUMBNAIL_HEIGHT / 2.0 / scale) - 1,
                (int) (THUMBNAIL_WIDTH / scale) + 2,
                (int) (THUMBNAIL_HEIGHT / scale) + 2)
            .intersection(new Rectangle(picture.getWidth(), picture.getHeight()));
    if (!crop.isEmpty()) {
      g.drawImage(
          picture.getSubimage(crop.x, crop.y, crop.width, crop.height), crop.x, crop.y, null);
    }
    g.setColor(new Color(0, 0, 0, 0xC0));
    g.setStroke(new BasicStroke((float) (5 / scale)));
    outlines.forEach(g::draw);
    g.setColor(Theme.getAccentColor());
    g.setStroke(new BasicStroke((float) (3 / scale)));
    outlines.forEach(g::draw);
    g.setColor(Color.WHITE);
    g.setStroke(new BasicStroke((float) (1 / scale)));
    before.forEach(g::draw);
    g.dispose();
    return new ImageIcon(image);
  }

  private static RedrawChoices choices(
      final List<NewRow> rows,
      final Map<DetectedTerritory, JComboBox<String>> keepers,
      final Map<Group, JCheckBox> takes) {
    final Map<DetectedTerritory, DetectedTerritory> added = new LinkedHashMap<>();
    for (final NewRow row : rows) {
      if (adds(row)) {
        added.put(
            row.area(),
            new DetectedTerritory(
                row.name().getText(),
                SEA.equals(row.kind().getSelectedItem()),
                row.area().outlines(),
                row.area().center()));
      }
    }
    final Map<DetectedTerritory, String> kept = new LinkedHashMap<>();
    keepers.forEach(
        (area, keeper) -> {
          if (keeper.isEnabled()) {
            kept.put(area, (String) keeper.getSelectedItem());
          }
        });
    final Set<Group> asItWas = new LinkedHashSet<>();
    takes.forEach(
        (group, take) -> {
          if (!take.isSelected()) {
            asItWas.add(group);
          }
        });
    return new RedrawChoices(added, kept, Collections.unmodifiableSet(asItWas));
  }
}
