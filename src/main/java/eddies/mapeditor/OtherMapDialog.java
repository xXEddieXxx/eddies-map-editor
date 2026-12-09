package eddies.mapeditor;

import eddies.mapeditor.OtherMap.Part;
import eddies.mapeditor.OtherMap.Place;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/**
 * Draw's *From another map…*: the other map's territories to tick (sea zones marked), previewed
 * on its small map, where they go on this sheet (fitted, or at their own size) and what of them
 * is copied.
 */
final class OtherMapDialog {
  private static final int PREVIEW_WIDTH = 360;
  private static final int PREVIEW_MOST_HEIGHT = 300;

  private final OtherMap other;
  private final Dimension sheet;
  private final List<String> names;
  private final Dialogs.Ticks ticks;
  private final JPanel content = new JPanel();
  private final JLabel countLine = Theme.newSecondaryLabel(" ");
  private final JSpinner scale = new JSpinner(new SpinnerNumberModel(100.0, 1.0, 1000.0, 5.0));
  private final JSpinner x = new JSpinner(new SpinnerNumberModel(0, -99_999, 99_999, 10));
  private final JSpinner y = new JSpinner(new SpinnerNumberModel(0, -99_999, 99_999, 10));
  private final JCheckBox keepSize = new JCheckBox("Keep size");
  private final JCheckBox picture = new JCheckBox("Picture", true);
  private final JCheckBox borders = new JCheckBox("Borders", true);
  private final JCheckBox namesBox = new JCheckBox("Names", true);
  private final Preview preview = new Preview();
  private boolean setting;
  private Runnable changed = () -> {};

  OtherMapDialog(final OtherMap other, final Dimension sheet) {
    this.other = other;
    this.sheet = new Dimension(sheet);
    names = other.territories();
    ticks = Dialogs.newTicks(names, Map.of(), List.of());
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    content.add(
        row(
            new JLabel(other.name()),
            Theme.newSecondaryLabel(other.countLine())));
    for (int i = 0; i < names.size(); i++) {
      final JCheckBox box = ticks.boxes().get(i);
      if (other.isSea(names.get(i))) {
        box.setText(names.get(i) + "  · sea zone");
      }
      box.addActionListener(e -> ticksChanged());
    }
    final JButton none = new JButton("None");
    Theme.setTertiaryButtonStyle(none);
    none.setToolTipText("Untick every territory");
    none.addActionListener(
        e -> {
          ticks.boxes().forEach(box -> box.setSelected(false));
          ticksChanged();
        });
    final JPanel list = new JPanel(new BorderLayout(0, Theme.GAP_XS));
    list.setOpaque(false);
    list.add(row(countLine, none), BorderLayout.NORTH);
    list.add(ticks.root(), BorderLayout.CENTER);
    final JPanel left = new JPanel(new BorderLayout());
    left.setOpaque(false);
    left.add(preview, BorderLayout.NORTH);
    final JPanel middle = new JPanel(new BorderLayout(Theme.GAP_M, 0));
    middle.setOpaque(false);
    middle.setAlignmentX(Component.LEFT_ALIGNMENT);
    middle.add(left, BorderLayout.WEST);
    middle.add(list, BorderLayout.CENTER);
    content.add(middle);
    content.add(Box.createVerticalStrut(Theme.GAP_S));
    scale.setEditor(new JSpinner.NumberEditor(scale, "0.##"));
    x.setEditor(new JSpinner.NumberEditor(x, "#"));
    y.setEditor(new JSpinner.NumberEditor(y, "#"));
    keepSize.setOpaque(false);
    keepSize.setToolTipText("At 100 %, centered; else fitted into this map");
    keepSize.addActionListener(e -> place());
    final JButton fit = new JButton("Fit");
    Theme.setTertiaryButtonStyle(fit);
    fit.setToolTipText("The ticked territories fitted into this map, centered");
    fit.addActionListener(
        e -> {
          keepSize.setSelected(false);
          place();
        });
    for (final JSpinner field : List.of(scale, x, y)) {
      field.addChangeListener(
          e -> {
            if (!setting) {
              changed.run();
            }
          });
    }
    content.add(
        row(
            new JLabel("Where"),
            label("Scale %", scale),
            scale,
            label("X", x),
            x,
            label("Y", y),
            y,
            keepSize,
            fit));
    content.add(
        row(
            Help.with(
                Theme.newSecondaryLabel(
                    "This map is " + sheet.width + " × " + sheet.height + " px"),
                "X and Y are where the ticked territories' top left corner goes on this map, in"
                    + " its pixels; Scale % is how big they come, 100 % as on their map.")));
    for (final JCheckBox part : List.of(picture, borders, namesBox)) {
      part.setOpaque(false);
      part.addActionListener(e -> changed.run());
    }
    picture.setToolTipText(
        "Their part of that map's picture, see-through outside them; land territories become"
            + " land, sea zones sea");
    borders.setToolTipText("Their outlines as border lines in this map's line style");
    namesBox.setToolTipText("Done names the territories after them; not drawn into the map");
    content.add(
        row(
            new JLabel("Copy"),
            picture,
            borders,
            Help.with(
                namesBox,
                "Only outlines, picture and names are copied: owners, units, PUs and"
                    + " connections are not. Picture, names and borders are a step each, so Undo"
                    + " takes them back one by one. Done makes territories of the areas and names"
                    + " each after the name in it, which Draw shows until then; a name the map has"
                    + " already gets a number.")));
    ticksChanged();
  }

  JComponent content() {
    return content;
  }

  /** Runs whenever what would be copied changes, so the dialog's Copy follows {@link #isValid}. */
  void onChange(final Runnable run) {
    changed = run;
  }

  /** Whether there is something to copy: a territory ticked and a part chosen. */
  boolean isValid() {
    return !ticked().isEmpty() && !parts().isEmpty();
  }

  OtherMap.Request request() {
    return new OtherMap.Request(
        other,
        ticked(),
        new Place(
            other.bounds(ticked()),
            ((Number) scale.getValue()).doubleValue() / 100,
            new Point(((Number) x.getValue()).intValue(), ((Number) y.getValue()).intValue())),
        parts());
  }

  private List<String> ticked() {
    return IntStream.range(0, names.size())
        .filter(i -> ticks.boxes().get(i).isSelected())
        .mapToObj(names::get)
        .toList();
  }

  private Set<Part> parts() {
    final Set<Part> parts = EnumSet.noneOf(Part.class);
    if (picture.isSelected()) {
      parts.add(Part.PICTURE);
    }
    if (borders.isSelected()) {
      parts.add(Part.BORDERS);
    }
    if (namesBox.isSelected()) {
      parts.add(Part.NAMES);
    }
    return parts;
  }

  private void ticksChanged() {
    countLine.setText(ticked().size() + " of " + names.size() + " ticked");
    place();
  }

  /** The fields set to the ticked territories fitted, or at their size, centered. */
  private void place() {
    final Rectangle bounds = other.bounds(ticked());
    if (!bounds.isEmpty()) {
      final Place wanted =
          keepSize.isSelected() ? Place.keepSize(bounds, sheet) : Place.fit(bounds, sheet);
      // centered at the scale the field can take, eg 1000 % for a tiny territory
      final double percent = Math.max(1.0, Math.min(1000.0, wanted.scale() * 100));
      final Place place = Place.centered(bounds, percent / 100, sheet);
      setting = true;
      scale.setValue(percent);
      x.setValue(place.at().x);
      y.setValue(place.at().y);
      setting = false;
    }
    preview.repaint();
    changed.run();
  }

  private static JLabel label(final String text, final JSpinner field) {
    final JLabel label = Theme.newSecondaryLabel(text);
    label.setLabelFor(field);
    field.getAccessibleContext().setAccessibleName(text);
    return label;
  }

  private static JPanel row(final Component... parts) {
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, Theme.GAP_XS / 2));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (final Component part : parts) {
      row.add(part);
    }
    return row;
  }

  /** The other map, its small map if it has one, the ticked territories marked. */
  private final class Preview extends JComponent {
    @Override
    public Dimension getPreferredSize() {
      final Dimension size = other.files().size();
      final double high = (double) PREVIEW_WIDTH * size.height / Math.max(1, size.width);
      return high <= PREVIEW_MOST_HEIGHT
          ? new Dimension(PREVIEW_WIDTH, (int) Math.round(high))
          : new Dimension(
              (int) Math.round((double) PREVIEW_MOST_HEIGHT * size.width / size.height),
              PREVIEW_MOST_HEIGHT);
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
      final Graphics2D g = (Graphics2D) graphics.create();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      final Dimension shown = getPreferredSize();
      g.setColor(MapCanvas.SEA);
      g.fillRect(0, 0, shown.width, shown.height);
      other
          .smallMap()
          .ifPresent(small -> g.drawImage(small, 0, 0, shown.width, shown.height, null));
      final double factor = shown.width / (double) Math.max(1, other.files().size().width);
      g.scale(factor, factor);
      g.setStroke(new BasicStroke((float) (1.5 / factor)));
      final Color marked = MapCanvas.MARKED;
      for (final String territory : ticked()) {
        for (final Polygon outline :
            other.files().polygons().getOrDefault(territory, List.of())) {
          g.setColor(new Color(marked.getRed(), marked.getGreen(), marked.getBlue(), 110));
          g.fill(outline);
          g.setColor(marked);
          g.draw(outline);
        }
      }
      g.dispose();
      graphics.setColor(Color.DARK_GRAY);
      graphics.drawRect(0, 0, shown.width - 1, shown.height - 1);
    }
  }
}
