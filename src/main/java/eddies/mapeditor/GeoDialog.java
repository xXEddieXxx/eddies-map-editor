package eddies.mapeditor;

import eddies.mapeditor.GeoData.Country;
import eddies.mapeditor.GeoData.Extent;
import eddies.mapeditor.GeoData.Fit;
import eddies.mapeditor.GeoData.Part;
import eddies.mapeditor.GeoData.Preset;
import eddies.mapeditor.GeoData.Projection;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.io.IOException;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import javax.swing.Timer;

/**
 * Draw's *A base map…*: where the borders come from (Natural Earth's countries built
 * in, or a GeoJSON file and which property names them), the area of the world, the projection, the
 * countries in the area to draw, previewed on the sheet's shape, and what to draw of them. An SVG
 * file is flat: its shapes are fitted into the sheet whole, the area and the projection off.
 */
final class GeoDialog {
  private static final int PREVIEW_WIDTH = 360;
  private static final int PREVIEW_MOST_HEIGHT = 300;

  private final Dimension sheet;
  private final Component parent;
  private final Supplier<Optional<Path>> chooseFile;
  private final JPanel content = new JPanel();
  private final JRadioButton builtIn = new JRadioButton("Natural Earth countries (built in)");
  private final JRadioButton fromFile = new JRadioButton("GeoJSON or SVG file:");
  private final JLabel fileName = Theme.newSecondaryLabel("none chosen");
  private final JComboBox<String> nameKey = new JComboBox<>();
  private final JComboBox<Preset> preset = new JComboBox<>(Preset.values());
  private final JSpinner west = degrees(-180, 180);
  private final JSpinner east = degrees(-180, 180);
  private final JSpinner south = degrees(-90, 90);
  private final JSpinner north = degrees(-90, 90);
  private final JComboBox<Projection> projection = new JComboBox<>(Projection.values());
  private final JPanel countriesBox = new JPanel(new BorderLayout());
  private final JLabel countLine = Theme.newSecondaryLabel(" ");
  private final JCheckBox land = new JCheckBox("Land", true);
  private final JCheckBox territories = new JCheckBox("Countries as territories", true);
  private final Preview preview = new Preview();
  private final JButton choose = new JButton("Choose…");
  private final JProgressBar reading = new JProgressBar();
  private Optional<GeoData.FileRead> file = Optional.empty();
  // the source's countries, and those with a part in the area, cut to it
  private List<Country> all = GeoData.builtIn();
  private List<Country> inArea = List.of();
  private Dialogs.Ticks ticks = Dialogs.newTicks(List.of(), Map.of(), List.of());
  // the names the boxes show, so they are made anew only when that changes
  private List<String> listed = List.of();
  // the area typed is taken a moment after the last change, not at every step of a spinner
  private final Timer pause = new Timer(300, e -> refresh());
  // by name, so a country stays unticked when the area changes
  private final Set<String> unticked = new HashSet<>();
  private boolean setting;
  private Runnable changed = () -> {};

  /**
   * @param sheet the map's size, whose shape the area is fitted into
   * @param chooseFile asks for a GeoJSON or SVG file
   */
  GeoDialog(
      final Component parent,
      final Dimension sheet,
      final Supplier<Optional<Path>> chooseFile) {
    this.parent = parent;
    this.sheet = new Dimension(sheet);
    this.chooseFile = chooseFile;
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    final ButtonGroup sources = new ButtonGroup();
    sources.add(builtIn);
    sources.add(fromFile);
    builtIn.setSelected(true);
    builtIn.addActionListener(e -> useBuiltIn());
    fromFile.addActionListener(e -> useFile());
    choose.setToolTipText(
        "A GeoJSON FeatureCollection of polygons in longitude and latitude, or an SVG file, whose"
            + " closed, filled shapes are fitted into the map whole");
    choose.addActionListener(e -> chooseAndRead());
    nameKey.setToolTipText("The property that holds each shape's name");
    nameKey.setEnabled(false);
    nameKey.addActionListener(
        e -> {
          if (!setting) {
            readCountries();
          }
        });
    content.add(row(new JLabel("Source"), builtIn));
    reading.setIndeterminate(true);
    reading.setVisible(false);
    content.add(row(Box.createHorizontalStrut(0), fromFile, choose, fileName, reading));
    content.add(row(Box.createHorizontalStrut(0), Theme.newSecondaryLabel("Names from"), nameKey));
    preset.addActionListener(e -> usePreset((Preset) preset.getSelectedItem()));
    content.add(
        row(
            new JLabel("Area"),
            preset,
            label("West", west),
            west,
            label("East", east),
            east,
            label("South", south),
            south,
            label("North", north),
            north));
    pause.setRepeats(false);
    for (final JSpinner each : List.of(west, east, south, north)) {
      each.addChangeListener(
          e -> {
            if (!setting) {
              pause.restart();
            }
          });
    }
    projection.addActionListener(e -> preview.repaint());
    content.add(row(new JLabel("Projection"), projection));
    final JPanel middle = new JPanel(new BorderLayout(Theme.GAP_M, 0));
    middle.setOpaque(false);
    final JPanel stack = new JPanel(new BorderLayout(0, Theme.GAP_XS));
    stack.setOpaque(false);
    stack.add(preview, BorderLayout.NORTH);
    stack.add(
        Theme.newSecondaryLabel(
            "The map is " + sheet.width + " × " + sheet.height + " px: the area fills its shape"),
        BorderLayout.SOUTH);
    final JPanel left = new JPanel(new BorderLayout());
    left.setOpaque(false);
    left.add(stack, BorderLayout.NORTH);
    middle.add(left, BorderLayout.WEST);
    final JButton allIn = new JButton("All in the area");
    allIn.addActionListener(e -> tickAll(true));
    final JButton none = new JButton("None");
    Theme.setTertiaryButtonStyle(none);
    none.addActionListener(e -> tickAll(false));
    final JPanel countries = new JPanel(new BorderLayout(0, Theme.GAP_XS));
    countries.setOpaque(false);
    countries.add(row(countLine, allIn, none), BorderLayout.NORTH);
    countriesBox.setOpaque(false);
    countries.add(countriesBox, BorderLayout.CENTER);
    middle.add(countries, BorderLayout.CENTER);
    middle.setAlignmentX(Component.LEFT_ALIGNMENT);
    content.add(Box.createVerticalStrut(Theme.GAP_S));
    content.add(middle);
    content.add(Box.createVerticalStrut(Theme.GAP_S));
    for (final JCheckBox part : List.of(land, territories)) {
      part.setOpaque(false);
      part.addActionListener(e -> changed.run());
    }
    land.setToolTipText("Paints the countries ticked as land, with coasts");
    territories.setToolTipText(
        "Each country's borders drawn as lines and its name set; Done makes them territories");
    content.add(
        row(
            new JLabel("Draw"),
            land,
            Help.with(
                territories,
                "The countries ticked are cut to the area and fitted into the map, kept in shape"
                    + " and centered. Mercator keeps shapes but grows the far north and south;"
                    + " Miller grows them less, for the world; Equirectangular keeps degrees"
                    + " equal. Each country's borders are drawn as lines, on land only, and its"
                    + " name set inside it; Done makes them territories, further pieces such as"
                    + " islands numbered, eg Italy 2. Countries too small for a territory of their"
                    + " own, as Done would find them, are land of their neighbour or, alone, of"
                    + " the sea zone around them. Land and borders are a step each, so Undo takes"
                    + " them back one by one.")));
    usePreset(Preset.EUROPE);
  }

  JComponent content() {
    return content;
  }

  /** Runs whenever what would be drawn changes, so the dialog's Draw follows {@link #isValid}. */
  void onChange(final Runnable run) {
    changed = run;
  }

  /** Whether there is something to draw: a country ticked and a part chosen. */
  boolean isValid() {
    return !ticked().isEmpty() && !parts().isEmpty();
  }

  /** The countries ticked, cut to the area, where they go on the sheet and what to draw. */
  GeoData.Request request() {
    if (pause.isRunning()) {
      pause.stop();
      refresh();
    }
    return new GeoData.Request(
        ticked(),
        fit(),
        parts(),
        all == GeoData.builtIn() ? GeoData.Source.BUILT_IN : GeoData.Source.FILE);
  }

  /** The area, eg for a test; its projection is the preset's. */
  void usePreset(final Preset chosen) {
    setting = true;
    preset.setSelectedItem(chosen);
    west.setValue(chosen.extent.west());
    east.setValue(chosen.extent.east());
    south.setValue(chosen.extent.south());
    north.setValue(chosen.extent.north());
    projection.setSelectedItem(chosen.projection);
    setting = false;
    refresh();
  }

  /** The countries in the area, by name, eg for a test. */
  List<String> countriesInArea() {
    return inArea.stream().map(Country::name).toList();
  }

  /** Only these countries ticked, eg for a test. */
  void tickOnly(final Set<String> chosen) {
    inArea.forEach(c -> setTicked(c.name(), chosen.contains(c.name())));
    ticks.boxes().forEach(box -> box.setSelected(!unticked.contains(box.getText())));
    countTicked();
  }

  private List<Country> ticked() {
    return inArea.stream().filter(c -> !unticked.contains(c.name())).toList();
  }

  private Set<Part> parts() {
    final Set<Part> parts = EnumSet.noneOf(Part.class);
    if (land.isSelected()) {
      parts.add(Part.LAND);
    }
    if (territories.isSelected()) {
      parts.add(Part.TERRITORIES);
    }
    return parts;
  }

  /** The area around a flat drawing, while an SVG file is the source. */
  private Optional<Extent> flat() {
    return all == GeoData.builtIn() ? Optional.empty() : file.flatMap(GeoData.FileRead::flat);
  }

  private Extent extent() {
    return flat()
        .orElseGet(() -> new Extent(value(west), value(east), value(south), value(north)));
  }

  // a flat drawing goes onto the sheet as it is
  private Projection projectionUsed() {
    return flat().isPresent()
        ? Projection.EQUIRECTANGULAR
        : (Projection) projection.getSelectedItem();
  }

  private Fit fit() {
    return Fit.of(extent(), projectionUsed(), sheet);
  }

  private void useBuiltIn() {
    nameKey.setEnabled(false);
    all = GeoData.builtIn();
    refresh();
  }

  private void useFile() {
    if (file.isEmpty()) {
      chooseAndRead();
    } else {
      readCountries();
    }
  }

  /**
   * A GeoJSON or SVG file chosen and read in the background, refused when Java's memory has no
   * room for it; its name property guessed. Not read, the source stays.
   */
  private void chooseAndRead() {
    final Optional<Path> chosen = chooseFile.get();
    if (chosen.isEmpty()) {
      (all == GeoData.builtIn() ? builtIn : fromFile).setSelected(true);
      return;
    }
    // chosen, the file is the source; switched back while it reads, it is not taken
    fromFile.setSelected(true);
    final long free = MapFiles.freeMemory();
    choose.setEnabled(false);
    reading.setVisible(true);
    new SwingWorker<GeoData.FileRead, Void>() {
      @Override
      protected GeoData.FileRead doInBackground() throws IOException {
        return GeoData.read(chosen.get(), free);
      }

      @Override
      protected void done() {
        choose.setEnabled(true);
        reading.setVisible(false);
        try {
          final GeoData.FileRead read = get();
          // switched back to the built-in countries meanwhile: the file is not taken
          if (fromFile.isSelected()) {
            take(chosen.get(), read);
          }
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          (all == GeoData.builtIn() ? builtIn : fromFile).setSelected(true);
          Dialogs.warn(
              parent,
              "A base map",
              chosen.get().getFileName()
                  + " was not read.\n"
                  + Optional.ofNullable(e.getCause()).map(Throwable::getMessage).orElse(""));
        }
      }
    }.execute();
  }

  /** The file read as the source, eg for a test. */
  void take(final Path chosen, final GeoData.FileRead read) {
    file = Optional.of(read);
    fileName.setText(GeoData.plain(chosen.getFileName().toString()));
    setting = true;
    nameKey.removeAllItems();
    read.nameKeys().forEach(nameKey::addItem);
    read.nameKey().ifPresent(nameKey::setSelectedItem);
    setting = false;
    fromFile.setSelected(true);
    readCountries();
  }

  private void readCountries() {
    nameKey.setEnabled(file.isPresent());
    file.ifPresent(
        read ->
            all =
                GeoData.countries(
                    read.features(),
                    Optional.ofNullable((String) nameKey.getSelectedItem()).orElse("")));
    refresh();
  }

  /** The countries in the area listed again, the preview drawn again. */
  private void refresh() {
    pause.stop();
    for (final JComponent field : List.of(preset, west, east, south, north, projection)) {
      field.setEnabled(flat().isEmpty());
    }
    final Extent extent = extent();
    inArea = extent.isValid() ? GeoData.in(all, extent) : List.of();
    showCountries();
  }

  private void showCountries() {
    final List<String> inAreaNow = countriesInArea();
    if (inAreaNow.equals(listed)) {
      countTicked();
      return;
    }
    listed = inAreaNow;
    ticks =
        Dialogs.newTicks(
            listed, Map.of(), listed.stream().filter(n -> !unticked.contains(n)).toList());
    for (final JCheckBox box : ticks.boxes()) {
      box.addActionListener(
          e -> {
            setTicked(box.getText(), box.isSelected());
            countTicked();
          });
    }
    countriesBox.removeAll();
    countriesBox.add(ticks.root(), BorderLayout.CENTER);
    countriesBox.revalidate();
    countriesBox.repaint();
    countTicked();
  }

  private void setTicked(final String name, final boolean on) {
    if (on) {
      unticked.remove(name);
    } else {
      unticked.add(name);
    }
  }

  private void tickAll(final boolean on) {
    for (final JCheckBox box : ticks.boxes()) {
      box.setSelected(on);
      setTicked(box.getText(), on);
    }
    countTicked();
  }

  private void countTicked() {
    final int leftOut =
        file.filter(read -> flat().isPresent()).map(GeoData.FileRead::leftOut).orElse(0);
    countLine.setText(
        !extent().isValid()
            ? "West must be less than east, south less than north"
            : flat().isEmpty()
                ? ticked().size() + " of " + inArea.size() + " countries in the area"
                : ticked().size()
                    + " of "
                    + inArea.size()
                    + " shapes"
                    + (leftOut > 0 ? " · " + leftOut + " left out" : ""));
    countLine.setToolTipText(
        leftOut > 0 ? "Left out: shapes without a fill, open lines and what does not read" : null);
    preview.repaint();
    changed.run();
  }

  private static JSpinner degrees(final int least, final int most) {
    final JSpinner spinner = new JSpinner(new SpinnerNumberModel(0.0, least, most, 1.0));
    spinner.setEditor(new JSpinner.NumberEditor(spinner, "0.##"));
    return spinner;
  }

  private static double value(final JSpinner spinner) {
    return ((Number) spinner.getValue()).doubleValue();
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

  /** The area's countries on the sheet's shape, those ticked as land. */
  private final class Preview extends JComponent {
    @Override
    public Dimension getPreferredSize() {
      final double high = (double) PREVIEW_WIDTH * sheet.height / Math.max(1, sheet.width);
      return high <= PREVIEW_MOST_HEIGHT
          ? new Dimension(PREVIEW_WIDTH, (int) Math.round(high))
          : new Dimension(
              (int) Math.round((double) PREVIEW_MOST_HEIGHT * sheet.width / sheet.height),
              PREVIEW_MOST_HEIGHT);
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
      final Dimension size = getPreferredSize();
      paintCountries(
          graphics,
          size,
          inArea,
          extent().isValid()
              ? Optional.of(Fit.of(extent(), projectionUsed(), size))
              : Optional.empty(),
          unticked::contains);
    }
  }

  /**
   * The countries on a sheet of the size, as fitted, those not left out as land; the wizard's
   * base map shows them so too.
   */
  static void paintCountries(
      final Graphics graphics,
      final Dimension size,
      final List<Country> countries,
      final Optional<Fit> fit,
      final Predicate<String> leftOut) {
    final Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    fit.ifPresent(
        on -> {
          g.setStroke(new BasicStroke(0.6f));
          for (final Country country : countries) {
            final Path2D shape = new Path2D.Float(Path2D.WIND_EVEN_ODD);
            country.polygons().forEach(p -> p.forEach(ring -> add(shape, ring, on)));
            if (!leftOut.test(country.name())) {
              g.setColor(MapCanvas.LAND);
              g.fill(shape);
              g.setColor(Color.DARK_GRAY);
            } else {
              g.setColor(Color.GRAY);
            }
            g.draw(shape);
          }
        });
    g.setColor(Color.DARK_GRAY);
    g.drawRect(0, 0, size.width - 1, size.height - 1);
    g.dispose();
  }

  private static void add(final Path2D shape, final double[] ring, final Fit fit) {
    final Point2D.Double first = fit.at(ring[0], ring[1]);
    shape.moveTo(first.x, first.y);
    for (int i = 2; i < ring.length; i += 2) {
      final Point2D.Double at = fit.at(ring[i], ring[i + 1]);
      shape.lineTo(at.x, at.y);
    }
    shape.closePath();
  }
}
