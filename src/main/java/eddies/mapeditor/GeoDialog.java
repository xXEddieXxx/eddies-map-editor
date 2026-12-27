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
import java.util.ArrayList;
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
 * in, its states and provinces or the world in a year of history, loaded from the net when chosen
 * and kept ({@link BaseMaps}), or a GeoJSON file and which property names them), the area of the
 * world, the projection, the countries in the area to draw, previewed on the sheet's shape, and
 * what to draw of them. An SVG file is flat: its shapes are fitted into the sheet whole, the area
 * and the projection off.
 */
final class GeoDialog {
  private static final int PREVIEW_WIDTH = 360;
  private static final int PREVIEW_MOST_HEIGHT = 300;

  private final Dimension sheet;
  private final Component parent;
  private final Supplier<Optional<Path>> chooseFile;
  private final BaseMaps baseMaps;
  private final JPanel content = new JPanel();
  private final JRadioButton builtIn = new JRadioButton("Natural Earth countries (built in)");
  private final JRadioButton states =
      new JRadioButton("States and provinces (Natural Earth, loaded once)");
  private final JRadioButton year = new JRadioButton("The world in the year");
  private final JComboBox<BaseMaps.Year> years =
      new JComboBox<>(BaseMaps.YEARS.toArray(BaseMaps.Year[]::new));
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
  private final JButton allIn = new JButton("All in the area");
  private final JButton none = new JButton("None");
  private final JProgressBar reading = new JProgressBar();
  private Optional<GeoData.FileRead> file = Optional.empty();
  // the source taken: the one whose countries are listed, or are loading or were not loaded
  private JRadioButton source = builtIn;
  // counts the sources taken, so a base map that comes late from the net is not
  private int taken;
  // the list's place says that a base map is loading or was not loaded
  private boolean noticed;
  // the base map of the net that is listed or loading, so it is not loaded again; none once it
  // was not loaded or is no longer waited for
  private Optional<BaseMaps.Source> shown = Optional.empty();
  // the source's countries, and those with a part in the area, cut to it
  private List<Country> all = GeoData.builtIn();
  private List<Country> inArea = List.of();
  private Dialogs.Ticks ticks = Dialogs.newTicks(List.of(), Map.of(), List.of());
  // the names the boxes show, so they are made anew only when that changes; none: make them
  private Optional<List<String>> listed = Optional.empty();
  // the area typed is taken a moment after the last change, not at every step of a spinner
  private final Timer pause = new Timer(300, e -> refresh());
  // a year is loaded a moment after the last one chosen, not each one passed with the keys
  private final Timer yearPause = new Timer(300, e -> loadYear());
  // by name, so a country stays unticked when the area changes
  private final Set<String> unticked = new HashSet<>();
  private boolean setting;
  private Runnable changed = () -> {};

  /**
   * @param sheet the map's size, whose shape the area is fitted into
   * @param chooseFile asks for a GeoJSON or SVG file
   * @param baseMaps loads and keeps the base maps of the net
   */
  GeoDialog(
      final Component parent,
      final Dimension sheet,
      final Supplier<Optional<Path>> chooseFile,
      final BaseMaps baseMaps) {
    this.parent = parent;
    this.sheet = new Dimension(sheet);
    this.chooseFile = chooseFile;
    this.baseMaps = baseMaps;
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    final ButtonGroup sources = new ButtonGroup();
    List.of(builtIn, states, year, fromFile).forEach(sources::add);
    builtIn.setSelected(true);
    builtIn.addActionListener(e -> useBuiltIn());
    states.addActionListener(e -> useStates());
    year.addActionListener(e -> loadYear());
    years.setSelectedItem(new BaseMaps.Year("1914"));
    years.getAccessibleContext().setAccessibleName("Year");
    yearPause.setRepeats(false);
    years.addActionListener(e -> yearChosen());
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
    final JComponent sourceLabel =
        Help.with(
            new JLabel("Source"),
            "Natural Earth's countries of today come with the editor. Its states and provinces"
                + " (public domain, about 41 MB) and the world in a year of history (the project"
                + " historical-basemaps, GPL 3, 1 to 4 MB a year) are loaded from the net when"
                + " you first choose them and kept in the editor's folder Base maps, so the next"
                + " time needs no net. A year's borders are approximate: check them, and name"
                + " historical-basemaps in the notes of a map you make from one. Or choose a"
                + " GeoJSON or SVG file of your own.");
    content.add(row(sourceLabel, builtIn));
    // the other sources under the first
    final Supplier<Component> indent =
        () -> Box.createHorizontalStrut(sourceLabel.getPreferredSize().width);
    content.add(row(indent.get(), states));
    content.add(row(indent.get(), year, years));
    reading.setIndeterminate(true);
    reading.setVisible(false);
    content.add(row(indent.get(), fromFile, choose, fileName, reading));
    content.add(row(indent.get(), Theme.newSecondaryLabel("Names from"), nameKey));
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
    allIn.addActionListener(e -> tickAll(true));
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

  /**
   * Whether there is something to draw: a country ticked and a part chosen, and no other year
   * chosen that is about to be loaded.
   */
  boolean isValid() {
    return !yearPause.isRunning() && !ticked().isEmpty() && !parts().isEmpty();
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
        // only a file's borders are laid onto each other's lines; a year's come out worse so
        source == fromFile ? GeoData.Source.FILE : GeoData.Source.BUILT_IN,
        flat().isPresent() ? Optional.empty() : Optional.of(baseMaps));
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
    return source == fromFile ? file.flatMap(GeoData.FileRead::flat) : Optional.empty();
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
    switchTo(builtIn);
    all = GeoData.builtIn();
    refresh();
  }

  /** The states and provinces as the source, eg for a test. */
  void useStates() {
    load(states, BaseMaps.STATES);
  }

  /** The world in the year as the source, at once, eg for a test. */
  void useYear(final BaseMaps.Year chosen) {
    years.setSelectedItem(chosen);
    loadYear();
  }

  /**
   * A year chosen is the source chosen, a moment after the last one, so not every year passed
   * with the arrow keys or typed through is loaded; the year listed already is left as it is.
   */
  private void yearChosen() {
    if (shown.filter(yearInList()::equals).isPresent()) {
      yearPause.stop();
    } else {
      yearPause.restart();
    }
    changed.run();
  }

  private void loadYear() {
    load(year, yearInList());
  }

  private BaseMaps.Source yearInList() {
    return ((BaseMaps.Year) years.getSelectedItem()).source();
  }

  /**
   * A base map of the net as the source: read from the editor's folder or loaded into it in the
   * background, the list's place saying so; listed unless another source was taken meanwhile.
   * Not loaded, the list stays empty, so nothing is drawn, and the line says why, with Try again.
   * The one listed or loading already is not loaded again.
   */
  private void load(final JRadioButton chosen, final BaseMaps.Source wanted) {
    yearPause.stop();
    chosen.setSelected(true);
    if (shown.filter(wanted::equals).isPresent()) {
      changed.run();
      return;
    }
    switchTo(chosen);
    shown = Optional.of(wanted);
    all = List.of();
    final int mine = taken;
    final JProgressBar loading = new JProgressBar();
    loading.setIndeterminate(true);
    // short, so the line beside it is read whole
    loading.setPreferredSize(new Dimension(60, loading.getPreferredSize().height));
    notice(
        baseMaps.isKept(wanted)
            ? "Reading " + wanted.title() + "…"
            : "Loading " + wanted.title() + " (" + wanted.size() + ")…",
        loading);
    new SwingWorker<List<Country>, Void>() {
      @Override
      protected List<Country> doInBackground() throws IOException {
        return baseMaps.load(wanted);
      }

      @Override
      protected void done() {
        if (mine != taken) {
          return;
        }
        try {
          all = get();
          noticed = false;
          refresh();
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          final JButton again = new JButton("Try again");
          again.addActionListener(pressed -> load(chosen, wanted));
          final Optional<String> why = Optional.ofNullable(e.getCause()).map(Throwable::getMessage);
          shown = Optional.empty();
          notice("Not loaded: " + why.orElse("no answer"), again);
        }
      }
    }.execute();
  }

  /** One line where the countries are listed, the list empty: the text, cut where too long. */
  private void notice(final String text, final Component after) {
    noticed = true;
    listed = Optional.empty();
    ticks = Dialogs.newTicks(List.of(), Map.of(), List.of());
    final JLabel label = Theme.newSecondaryLabel(text);
    label.setToolTipText(text);
    final JPanel line = new JPanel(new BorderLayout(Theme.GAP_S, 0));
    line.setOpaque(false);
    line.add(label, BorderLayout.CENTER);
    line.add(after, BorderLayout.EAST);
    countriesBox.removeAll();
    countriesBox.add(line, BorderLayout.NORTH);
    countriesBox.revalidate();
    countriesBox.repaint();
    refresh();
  }

  /** The source whose countries are listed from now on; one still loading is not taken later. */
  private void switchTo(final JRadioButton chosen) {
    // a year still waiting to load is not wanted once another source is
    yearPause.stop();
    source = chosen;
    taken++;
    noticed = false;
    shown = Optional.empty();
    nameKey.setEnabled(false);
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
    // nor while the file is chosen, or after it does not read
    yearPause.stop();
    final Optional<Path> chosen = chooseFile.get();
    if (chosen.isEmpty()) {
      source.setSelected(true);
      return;
    }
    // chosen, the file is the source; switched back while it reads, it is not taken
    fromFile.setSelected(true);
    // nor is a base map still loading listed under it when it comes: loaded again if the file is
    // not read
    final Optional<BaseMaps.Source> waitedFor = noticed ? shown : Optional.empty();
    if (waitedFor.isPresent()) {
      taken++;
      shown = Optional.empty();
    }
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
          // switched back to another source meanwhile: the file is not taken
          if (fromFile.isSelected()) {
            take(chosen.get(), read);
          }
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          source.setSelected(true);
          if (noticed && shown.isEmpty()) {
            waitedFor.ifPresent(wanted -> load(source, wanted));
          }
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
    switchTo(fromFile);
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
    if (noticed || listed.filter(inAreaNow::equals).isPresent()) {
      countTicked();
      return;
    }
    listed = Optional.of(inAreaNow);
    ticks =
        Dialogs.newTicks(
            inAreaNow, Map.of(), inAreaNow.stream().filter(n -> !unticked.contains(n)).toList());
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
    final String count = ticked().size() + " of " + inArea.size();
    countLine.setText(
        !extent().isValid()
            ? "West must be less than east, south less than north"
            : noticed
                ? " "
                : flat().isEmpty()
                    ? count + (source == states ? " regions" : " countries") + " in the area"
                    : count + " shapes" + (leftOut > 0 ? " · " + leftOut + " left out" : ""));
    countLine.setToolTipText(
        leftOut > 0
            ? "Left out: the background, shapes without a fill, open lines and what does not read"
            : null);
    allIn.setEnabled(!noticed);
    none.setEnabled(!noticed);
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
    // the outlines painted last, kept while the countries and the fit stay: a tick paints again
    private List<Country> outlined = List.of();
    private Optional<Fit> outlinedOn = Optional.empty();
    private List<Path2D> outlines = List.of();

    @Override
    public Dimension getPreferredSize() {
      final double high = (double) PREVIEW_WIDTH * sheet.height / Math.max(1, sheet.width);
      return high <= PREVIEW_MOST_HEIGHT
          ? new Dimension(PREVIEW_WIDTH, (int) Math.round(high))
          : new Dimension(
              (int) Math.round((double) PREVIEW_MOST_HEIGHT * sheet.width / sheet.height),
              PREVIEW_MOST_HEIGHT);
    }

    /** The countries' outlines on the preview, made anew only for other countries or fit. */
    private List<Path2D> outlines() {
      final Optional<Fit> fit =
          extent().isValid()
              ? Optional.of(Fit.of(extent(), projectionUsed(), getPreferredSize()))
              : Optional.empty();
      if (outlined != inArea || !outlinedOn.equals(fit)) {
        outlined = inArea;
        outlinedOn = fit;
        outlines = fit.map(on -> GeoDialog.outlines(inArea, on)).orElse(List.of());
      }
      return outlines;
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
      final List<Path2D> shapes = outlines();
      paintOutlines(graphics, getPreferredSize(), outlined, shapes, unticked::contains);
    }
  }

  /** The preview's outlines, eg for a test. */
  List<Path2D> previewOutlines() {
    return preview.outlines();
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
    final List<Path2D> shapes = fit.map(on -> outlines(countries, on)).orElse(List.of());
    paintOutlines(graphics, size, countries, shapes, leftOut);
  }

  /** Each country's outline as fitted, in their order. */
  private static List<Path2D> outlines(final List<Country> countries, final Fit fit) {
    final List<Path2D> outlines = new ArrayList<>();
    for (final Country country : countries) {
      final Path2D shape = new Path2D.Float(Path2D.WIND_EVEN_ODD);
      country.polygons().forEach(p -> p.forEach(ring -> add(shape, ring, fit)));
      outlines.add(shape);
    }
    return outlines;
  }

  /**
   * @param outlines the countries' outlines, in their order; none paints the sea alone
   */
  private static void paintOutlines(
      final Graphics graphics,
      final Dimension size,
      final List<Country> countries,
      final List<Path2D> outlines,
      final Predicate<String> leftOut) {
    final Graphics2D g = (Graphics2D) graphics.create();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, size.width, size.height);
    g.setStroke(new BasicStroke(0.6f));
    for (int i = 0; i < outlines.size(); i++) {
      if (!leftOut.test(countries.get(i).name())) {
        g.setColor(MapCanvas.LAND);
        g.fill(outlines.get(i));
        g.setColor(Color.DARK_GRAY);
      } else {
        g.setColor(Color.GRAY);
      }
      g.draw(outlines.get(i));
    }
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
