package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import eddies.mapeditor.MakerIcon.Glyph;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.io.Serial;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.prefs.Preferences;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSeparator;
import javax.swing.JToggleButton;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import org.triplea.swing.SwingComponents;

/**
 * The tools by name in their groups down the left, Advanced folded; below a window 1280 px wide
 * only their icons, unless the map maker pins it open. While a map is drawn it is a rail of icons
 * at any width: Draw, and greyed below it a glyph per group of the tools that come after Done.
 */
final class Sidebar extends JPanel {
  @Serial private static final long serialVersionUID = 1L;

  static final int COLLAPSE_BELOW = 1280;
  private static final int WIDTH = 200;
  private static final int COLLAPSED_WIDTH = 48;
  // drawing mode's rail: a step wider, its rows square and rounded
  private static final int RAIL_WIDTH = 56;
  private static final int RAIL_ROW = 36;
  // every tool shows without scrolling: a content area of 1280 x 760 with names, 1100 x 660 icons
  private static final int ROW_HEIGHT = 24;
  private static final int RAIL_ROW_HEIGHT = 24;
  private static final int ACCENT_BAR = 3;
  // Preferences: "true" pinned open, "false" pinned to icons, absent: by the window's width
  private static final String OPEN_KEY = "open";
  private static final String ADVANCED_KEY = "advancedOpen";

  /** Tools under a name. */
  record Group(String name, List<Editor> tools) {}

  private final transient Preferences preferences;
  private final Map<Editor, JToggleButton> rows = new LinkedHashMap<>();
  private final List<Editor> advancedTools;
  // what shows only with labels, and what only without them
  private final List<JComponent> labelsOnly = new ArrayList<>();
  private final List<JComponent> iconsOnly = new ArrayList<>();
  // the rail's greyed groups after Done
  private final List<AbstractButton> laterRows = new ArrayList<>();
  private final JButton advanced = new JButton();
  private final JButton guides = new JButton();
  private final JButton pin = new JButton();
  private final JPanel rowsPanel = new JPanel();
  private boolean collapsed;
  // drawing mode's: icons only whatever the width, nothing to pin
  private final boolean rail;
  private boolean advancedOpen;
  private int windowWidth = Integer.MAX_VALUE;

  Sidebar(
      final List<Group> groups,
      final Group advancedGroup,
      final Consumer<Editor> onChoose,
      final JPopupMenu guidesMenu) {
    this(
        groups,
        advancedGroup,
        onChoose,
        guidesMenu,
        Preferences.userNodeForPackage(Sidebar.class).node("sidebar"));
  }

  /**
   * As the rail of drawing mode: below its tools, after a line, a glyph for each group that comes
   * once drawing is done, greyed and not to choose, its tools in its tool tip.
   */
  Sidebar(
      final List<Group> groups,
      final Group advancedGroup,
      final Consumer<Editor> onChoose,
      final JPopupMenu guidesMenu,
      final List<Group> afterDone) {
    this(
        groups,
        advancedGroup,
        onChoose,
        guidesMenu,
        Preferences.userNodeForPackage(Sidebar.class).node("sidebar"),
        afterDone);
  }

  Sidebar(
      final List<Group> groups,
      final Group advancedGroup,
      final Consumer<Editor> onChoose,
      final JPopupMenu guidesMenu,
      final Preferences preferences) {
    this(groups, advancedGroup, onChoose, guidesMenu, preferences, List.of());
  }

  private Sidebar(
      final List<Group> groups,
      final Group advancedGroup,
      final Consumer<Editor> onChoose,
      final JPopupMenu guidesMenu,
      final Preferences preferences,
      final List<Group> afterDone) {
    super(new BorderLayout());
    this.preferences = preferences;
    rail = !afterDone.isEmpty();
    advancedTools = advancedGroup.tools();
    advancedOpen = preferences.getBoolean(ADVANCED_KEY, false);
    setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, Theme.getSeparatorColor()));
    rowsPanel.setLayout(new BoxLayout(rowsPanel, BoxLayout.Y_AXIS));
    rowsPanel.setBorder(
        BorderFactory.createEmptyBorder(
            rail ? Theme.GAP_M : Theme.GAP_XS, 0, Theme.GAP_XS, 0));
    final ButtonGroup chosen = new ButtonGroup();
    final List<Editor> inOrder = new ArrayList<>();
    groups.forEach(group -> inOrder.addAll(group.tools()));
    inOrder.addAll(advancedTools);
    for (final Group group : groups) {
      // the first group, Home, needs no name above it
      if (group != groups.getFirst()) {
        addGroupStart(group.name());
      }
      group.tools().forEach(tool -> addRow(tool, inOrder.indexOf(tool), chosen, onChoose));
    }
    addGap();
    styleRow(advanced, "Advanced", Optional.empty());
    advanced.addActionListener(e -> setAdvancedOpen(!advancedOpen, true));
    // drawing mode has no advanced tools
    advanced.setVisible(!advancedTools.isEmpty());
    rowsPanel.add(advanced);
    advancedTools.forEach(tool -> addRow(tool, inOrder.indexOf(tool), chosen, onChoose));
    if (!afterDone.isEmpty()) {
      addGroupStart("After Done");
      afterDone.forEach(this::addLater);
    }
    rowsPanel.add(Box.createVerticalGlue());
    final JScrollPane scroll = SwingComponents.newJScrollPane(rowsPanel);
    scroll.setBorder(null);
    scroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    scroll.getVerticalScrollBar().setUnitIncrement(ROW_HEIGHT);
    add(scroll, BorderLayout.CENTER);

    final JPanel bottom = new JPanel();
    bottom.setLayout(new BoxLayout(bottom, BoxLayout.Y_AXIS));
    bottom.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.getSeparatorColor()),
            BorderFactory.createEmptyBorder()));
    styleRow(guides, "Guides & links", Optional.of(Glyph.RESOURCES));
    guides.addActionListener(e -> guidesMenu.show(guides, guides.getWidth(), 0));
    bottom.add(guides);
    styleRow(pin, "", Optional.empty());
    pin.addActionListener(e -> pinOpen(collapsed));
    pin.setVisible(!rail);
    bottom.add(pin);
    add(bottom, BorderLayout.SOUTH);
    setAdvancedOpen(advancedOpen, false);
    applyCollapsed();
  }

  /** Marks the tool as the one shown, without choosing it again; opens Advanced for its tools. */
  void select(final Editor editor) {
    if (advancedTools.contains(editor) && !advancedOpen) {
      setAdvancedOpen(true, false);
    }
    Optional.ofNullable(rows.get(editor))
        .ifPresent(
            row -> {
              row.setSelected(true);
              // once laid out, eg Files at the end of a low window
              SwingUtilities.invokeLater(
                  () -> row.scrollRectToVisible(new Rectangle(row.getSize())));
            });
  }

  /** Its tools in their order, also those under Advanced. */
  List<Editor> tools() {
    return List.copyOf(rows.keySet());
  }

  /** Icons only below 1280 px, unless pinned. */
  void fitTo(final int width) {
    windowWidth = width;
    applyCollapsed();
  }

  boolean isCollapsed() {
    return collapsed;
  }

  // the group's name, or between the icons a thin line
  private void addGroupStart(final String name) {
    addGap();
    // in small capitals, as the sections of a panel, but in the text's color: the groups are
    // what one looks for first, also in the dark look
    final JLabel header = Theme.newCapsLabel(name);
    header.setForeground(javax.swing.UIManager.getColor("Label.foreground"));
    header.setBorder(BorderFactory.createEmptyBorder(0, Theme.GAP_L, 0, 0));
    header.setAlignmentX(alignment());
    rowsPanel.add(header);
    labelsOnly.add(header);
  }

  // a group of what comes after drawing: its first tool's glyph, greyed, its tools in the tool tip
  private void addLater(final Group group) {
    final JButton later = new JButton();
    styleRow(later, group.name(), Optional.of(group.tools().getFirst().glyph()));
    later.setEnabled(false);
    later.setToolTipText(
        "After Done: "
            + String.join(", ", group.tools().stream().map(Editor::title).toList()));
    rowsPanel.add(later);
    laterRows.add(later);
  }

  // 8 px with names, a line centred in 5 px between the icons
  private void addGap() {
    final JComponent gap = (JComponent) Box.createVerticalStrut(Theme.GAP_S);
    gap.setAlignmentX(alignment());
    rowsPanel.add(gap);
    labelsOnly.add(gap);
    final JSeparator line = new JSeparator();
    line.setPreferredSize(new Dimension(1, 5));
    line.setMaximumSize(new Dimension(Integer.MAX_VALUE, 5));
    line.setAlignmentX(alignment());
    rowsPanel.add(line);
    iconsOnly.add(line);
  }

  private void addRow(
      final Editor tool,
      final int index,
      final ButtonGroup chosen,
      final Consumer<Editor> onChoose) {
    final JToggleButton row = new JToggleButton();
    // Alt+1 for the first tool, Alt+2 to 9 for the next ones
    final String key = index < 9 ? " (Alt+" + (index + 1) + ")" : "";
    styleRow(row, tool.title(), Optional.of(tool.glyph()));
    row.setToolTipText(tool.title() + key);
    row.addActionListener(e -> onChoose.accept(tool));
    // the selected row: the selection color and a bar in the accent color at its left
    row.addItemListener(e -> row.setBorder(rowBorder(row.isSelected())));
    chosen.add(row);
    rows.put(tool, row);
    rowsPanel.add(row);
  }

  private void styleRow(final AbstractButton row, final String title, final Optional<Glyph> glyph) {
    row.putClientProperty("Sidebar.title", title);
    glyph.map(MakerIcon::small).ifPresent(row::setIcon);
    row.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    row.putClientProperty(
        FlatClientProperties.STYLE,
        "arc: "
            + (rail ? 8 : 0)
            + "; toolbar.hoverBackground: $Editor.hover"
            + (row instanceof JToggleButton
                ? "; toolbar.selectedBackground: $List.selectionBackground"
                : ""));
    row.getAccessibleContext().setAccessibleName(title);
    row.setIconTextGap(Theme.GAP_S);
    row.setBorder(rowBorder(false));
    row.setAlignmentX(alignment());
    row.setFocusPainted(false);
  }

  // the rail's rows stand in its middle
  private float alignment() {
    return rail ? Component.CENTER_ALIGNMENT : Component.LEFT_ALIGNMENT;
  }

  private Border rowBorder(final boolean selected) {
    if (rail) {
      return BorderFactory.createEmptyBorder();
    }
    return BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(
            0,
            ACCENT_BAR,
            0,
            0,
            selected ? Theme.getAccentColor() : new Color(0, 0, 0, 0)),
        BorderFactory.createEmptyBorder(0, Theme.GAP_L - ACCENT_BAR, 0, Theme.GAP_S));
  }

  private void setAdvancedOpen(final boolean open, final boolean remember) {
    advancedOpen = open;
    if (remember) {
      preferences.putBoolean(ADVANCED_KEY, open);
    }
    advancedTools.forEach(tool -> rows.get(tool).setVisible(open));
    applyCollapsed();
  }

  // the map maker's own choice, kept: open at any width, or icons only
  private void pinOpen(final boolean open) {
    preferences.put(OPEN_KEY, String.valueOf(open));
    applyCollapsed();
  }

  private void applyCollapsed() {
    final String pinned = preferences.get(OPEN_KEY, "");
    collapsed =
        rail
            || (pinned.isEmpty()
                ? windowWidth < COLLAPSE_BELOW
                : !Boolean.parseBoolean(pinned));
    labelsOnly.forEach(c -> c.setVisible(!collapsed));
    iconsOnly.forEach(c -> c.setVisible(collapsed));
    final List<AbstractButton> all = new ArrayList<>(rows.values());
    all.addAll(laterRows);
    all.addAll(List.of(advanced, guides, pin));
    for (final AbstractButton row : all) {
      final String title = (String) row.getClientProperty("Sidebar.title");
      row.setText(collapsed ? "" : title);
      row.setHorizontalAlignment(collapsed ? SwingConstants.CENTER : SwingConstants.LEADING);
      if (!rows.containsValue(row) && !laterRows.contains(row)) {
        row.setToolTipText(collapsed ? title : null);
      }
    }
    final String fold = advancedOpen ? "▾" : "▸";
    advanced.setText(collapsed ? fold : fold + " Advanced");
    advanced.setToolTipText(advancedOpen ? "Hide Advanced" : "Show Advanced");
    pin.setText(collapsed ? "»" : "«");
    pin.setToolTipText(collapsed ? "Show the names" : "Icons only");
    pin.getAccessibleContext().setAccessibleName(pin.getToolTipText());
    final int width = rail ? RAIL_WIDTH : collapsed ? COLLAPSED_WIDTH : WIDTH;
    final int height = rail ? RAIL_ROW : collapsed ? RAIL_ROW_HEIGHT : ROW_HEIGHT;
    for (final AbstractButton row : all) {
      final Dimension size = new Dimension(rail ? RAIL_ROW : width, height);
      row.setPreferredSize(size);
      row.setMinimumSize(size);
      row.setMaximumSize(new Dimension(rail ? RAIL_ROW : Integer.MAX_VALUE, height));
    }
    setPreferredSize(new Dimension(width + 1, 0));
    revalidate();
    repaint();
  }
}
