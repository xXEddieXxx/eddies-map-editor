package eddies.mapeditor;

import eddies.mapeditor.TerritoryGrid.Pattern;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import org.triplea.swing.WrapLayout;

/**
 * Grid of territories, in Draw a map's start step: which pattern, and how big its cells are, by
 * their width or by how many columns go across the sheet, with the count of cells that gives.
 */
final class GridChoice {
  /** More cells than this would make a map no one plays, and a slow one. */
  static final int MAX_CELLS = 10_000;

  /** What was asked: the pattern and the cells' width. */
  record Request(Pattern pattern, int cellWidth) {}

  private Dimension size;
  private final JPanel content = new JPanel();
  final Map<Pattern, JRadioButton> patterns = new EnumMap<>(Pattern.class);
  private final JRadioButton byWidth = new JRadioButton("Cells this wide:");
  private final JRadioButton byColumns = new JRadioButton("This many columns:");
  private final SpinnerNumberModel widthModel;
  private final SpinnerNumberModel columnsModel;
  private final JLabel result = new JLabel(" ");
  private final List<JLabel> hints = new ArrayList<>();
  private Pattern pattern = Pattern.SQUARES;
  // counted once per change, and only up to just past MAX_CELLS
  private TerritoryGrid.Shape shape = new TerritoryGrid.Shape(0, 0, 0);
  private Runnable changed = () -> {};
  private final String noun;

  /**
   * Only the patterns offered, eg not those whose neighbours lines alone cannot say, counted as
   * the noun says, eg "cells" for a grid drawn on one side only.
   */
  GridChoice(final Dimension size, final Set<Pattern> offered, final String noun) {
    this.size = new Dimension(size);
    this.noun = noun;
    widthModel =
        new SpinnerNumberModel(
            Math.min(widestCell(), Math.max(TerritoryGrid.MIN_CELL_WIDTH, size.width / 20)),
            TerritoryGrid.MIN_CELL_WIDTH,
            widestCell(),
            1);
    columnsModel = new SpinnerNumberModel(20, 1, mostColumns(), 1);
    final JSpinner width = new JSpinner(widthModel);
    width.getAccessibleContext().setAccessibleName("Cell width in pixels");
    final JSpinner columns = new JSpinner(columnsModel);
    columns.getAccessibleContext().setAccessibleName("Columns across");
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    final ButtonGroup kinds = new ButtonGroup();
    for (final Pattern p : EnumSet.copyOf(offered)) {
      final JRadioButton button = new JRadioButton(p.label);
      button.setToolTipText(p.neighbours);
      button.setSelected(p == pattern);
      button.addActionListener(e -> setPattern(p));
      kinds.add(button);
      patterns.put(p, button);
      final JLabel neighbours = Theme.newSecondaryLabel(p.neighbours);
      hints.add(neighbours);
      content.add(leftAligned(button, neighbours));
    }
    content.add(Box.createVerticalStrut(Theme.GAP_M));
    final ButtonGroup sizes = new ButtonGroup();
    sizes.add(byWidth);
    sizes.add(byColumns);
    byWidth.setSelected(true);
    byWidth.addActionListener(e -> show());
    byColumns.addActionListener(e -> show());
    width.addChangeListener(e -> show());
    columns.addChangeListener(e -> show());
    content.add(leftAligned(byWidth, width, new JLabel("pixels")));
    content.add(leftAligned(byColumns, columns));
    content.add(Box.createVerticalStrut(Theme.GAP_S));
    // cut with … where it has no room, eg in Draw's panel, whole in its tool tip
    result.setAlignmentX(Component.LEFT_ALIGNMENT);
    result.setBorder(BorderFactory.createEmptyBorder(0, Theme.GAP_S, 0, 0));
    content.add(result);
    show();
  }

  JComponent content() {
    return content;
  }

  /**
   * For a narrow place, eg Draw's panel: without the lines that say each pattern's neighbours,
   * which stay the patterns' tool tips.
   */
  void hideNeighbours() {
    hints.forEach(hint -> hint.setVisible(false));
  }

  /** Runs whenever the grid chosen changes, eg so the wizard's Next follows whether it is valid. */
  void onChange(final Runnable run) {
    changed = run;
  }

  /** The sheet the grid lies over has a new size: the limits and the count follow it. */
  void resize(final Dimension sheet) {
    size = new Dimension(sheet);
    widthModel.setMaximum(widestCell());
    columnsModel.setMaximum(mostColumns());
    // each set runs show() when it changes the value
    widthModel.setValue(Math.min((Integer) widthModel.getValue(), widestCell()));
    columnsModel.setValue(Math.min((Integer) columnsModel.getValue(), mostColumns()));
    show();
  }

  private int widestCell() {
    return Math.max(TerritoryGrid.MIN_CELL_WIDTH, Math.min(size.width, size.height));
  }

  private int mostColumns() {
    return Math.max(1, size.width / 2);
  }

  void setPattern(final Pattern chosen) {
    pattern = chosen;
    patterns.get(chosen).setSelected(true);
    show();
  }

  void setCellWidth(final int pixels) {
    byWidth.setSelected(true);
    widthModel.setValue(pixels);
    show();
  }

  void setColumns(final int count) {
    byColumns.setSelected(true);
    columnsModel.setValue(count);
    show();
  }

  int cellWidth() {
    return byColumns.isSelected()
        ? TerritoryGrid.cellWidthFor(size, pattern, (Integer) columnsModel.getValue())
        : (Integer) widthModel.getValue();
  }

  Request request() {
    return new Request(pattern, cellWidth());
  }

  boolean isValid() {
    return shape.cells() >= 2 && shape.cells() <= MAX_CELLS;
  }

  /** What the choice says about the grid chosen, for tests. */
  String resultText() {
    return result.getText();
  }

  /** The pattern chosen, as its radio button shows it, for tests. */
  Pattern shownPattern() {
    return patterns.entrySet().stream()
        .filter(entry -> entry.getValue().isSelected())
        .map(Map.Entry::getKey)
        .findFirst()
        .orElseThrow();
  }

  private void show() {
    shape = TerritoryGrid.shape(size, pattern, cellWidth(), MAX_CELLS);
    if (shape.cells() > MAX_CELLS) {
      result.setText(
          "More than " + MAX_CELLS + " " + noun + ": too many. Make the cells wider.");
    } else {
      final String about =
          shape.columns()
              + " columns × "
              + shape.rows()
              + " rows, "
              + shape.cells()
              + " "
              + noun
              + ", cells "
              + cellWidth()
              + " pixels wide";
      result.setText(shape.cells() < 2 ? about + ": too few. Make the cells smaller." : about);
    }
    result.setToolTipText(result.getText());
    changed.run();
  }

  private static JPanel leftAligned(final JComponent... parts) {
    // on more lines where it has no room, eg in Draw's panel
    final JPanel line = new JPanel(new WrapLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    line.setOpaque(false);
    for (final JComponent part : parts) {
      line.add(part);
    }
    line.setAlignmentX(Component.LEFT_ALIGNMENT);
    return line;
  }
}
