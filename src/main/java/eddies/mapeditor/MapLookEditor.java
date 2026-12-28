package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import eddies.mapeditor.MakerIcon.Glyph;
import eddies.mapeditor.MarkerPictures.Sign;
import eddies.mapeditor.ReliefMaker.Touch;
import games.strategy.triplea.Constants;
import games.strategy.triplea.ui.mapdata.MapData;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JColorChooser;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JProgressBar;
import javax.swing.JRadioButton;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.ListCellRenderer;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import lombok.extern.slf4j.Slf4j;
import org.triplea.map.data.elements.Game;
import org.triplea.swing.SwingComponents;

/**
 * How the game draws the map, as map.properties sets it: the size of the units, whether the map
 * scrolls around, what it shows on the territories, and a relief picture over it. What TripleA's
 * map creator does with its map properties maker and the relief part of its tile image breaker.
 */
@Slf4j
final class MapLookEditor implements Editor {
  private static final int TEXT_WIDTH = 400;
  // a card's least width: the widest row, six dice side by side, fits
  private static final int CARD_WIDTH = 440;
  private static final int DICE_PER_BLOCK = 6;
  private static final Dimension PREVIEW = new Dimension(480, 320);
  private static final int SWATCH = 20;
  // TripleA draws land without owner in the color of a nation named Neutral
  private static final String NEUTRAL_COLOR = "color." + Constants.PLAYER_NAME_NEUTRAL;
  // the scales the game's map creator offers; a map's own value is added to them
  private static final List<String> SCALES =
      List.of("1.25", "1", "0.875", "0.8333", "0.75", "0.6666", "0.5625", "0.5");

  // the game's ways of blending the relief into the map, BlendComposite
  private static final List<String> BLEND_MODES =
      List.of("NORMAL", "OVERLAY", "MULTIPLY", "DIFFERENCE", "LINEAR_LIGHT");
  // MapData keeps these keys private
  private static final String TRANSFORM_COLOR = MapFiles.UNIT_TINT;
  private static final String TRANSFORM_BRIGHTNESS = "units.transform.brightness.";
  private static final String TRANSFORM_FLIP = "units.transform.flip.";
  private static final String SMALL_MAP_SATURATION = "smallMap.territory.saturation";
  private static final String SMALL_MAP_UNIT_SIZE = "smallMap.unit.size";
  private static final String SMALL_MAP_BORDER = "smallMap.viewer.borderColor";
  private static final String SMALL_MAP_FILL = "smallMap.viewer.fillColor";
  private static final String SMALL_MAP_FILL_ALPHA = "smallMap.viewer.fillAlpha";
  // what the game takes for the title's place and size without all three
  private static final int SCREENSHOT_TITLE_DEFAULT = 15;
  /** The item that opens Create relief…, eg from the View menu or Home: {@link #show}. */
  static final String RELIEF = "relief";
  static final String SMALL_MAP = "smallMap";
  private static final String POINTER_TIP =
      "The map's own pointer is misc/cursor.gif; this is the point of it that clicks.";

  private final MapProject project;
  private final Runnable goToTerritories;
  private final Runnable paintTextures;
  private final Form form = new Form(TEXT_WIDTH);
  // the cards, in three groups
  private final Form cards = new Form(TEXT_WIDTH);
  private final JPanel page = new JPanel(new BorderLayout());
  // while the form is filled from the map, its fields tell no changes
  private boolean filling;
  // a change made here keeps the form, so a field keeps its focus
  private boolean editingHere;
  // the nation whose units' look is shown
  private String tintedNation = "";
  // shows or hides the notes on name pictures the game does not draw; a form built again sets it
  private Runnable namesNote = () -> {};

  MapLookEditor(final MapProject project) {
    this(project, () -> {});
  }

  /**
   * @param goToTerritories shows Territories, where the outlines a relief needs are found
   */
  MapLookEditor(final MapProject project, final Runnable goToTerritories) {
    this(project, goToTerritories, goToTerritories);
  }

  /**
   * @param goToTerritories shows Territories, where the outlines a relief needs are found
   * @param paintTextures shows Territories with a texture brush, where the relief's textures are
   *     painted
   */
  MapLookEditor(
      final MapProject project, final Runnable goToTerritories, final Runnable paintTextures) {
    this.project = project;
    this.goToTerritories = goToTerritories;
    this.paintTextures = paintTextures;
    cards.setBorder(BorderFactory.createEmptyBorder());
    // the whole width: the cards take as many columns as fit
    page.add(SwingComponents.newJScrollPane(form), BorderLayout.CENTER);
    project.onChange(Panels.whenShown(page, this::fill));
    fill();
  }

  @Override
  public String title() {
    return "Map look";
  }

  @Override
  public Glyph glyph() {
    return Glyph.MAP_LOOK;
  }

  @Override
  public String hint() {
    return "How the game draws your map: the size of the units, whether it scrolls around, what"
        + " it shows on the territories, and a relief picture over it.";
  }

  @Override
  public String files() {
    return "map.properties";
  }

  @Override
  public JComponent page() {
    return page;
  }

  /**
   * {@link #RELIEF}: Create relief…, filled with the last look, as its button would;
   * {@link #SMALL_MAP}: the small map made anew, as Update the small map does.
   */
  @Override
  public void show(final String item) {
    if (SMALL_MAP.equals(item)) {
      updateSmallMap();
    }
    if (RELIEF.equals(item) && project.getFiles().hasOutlines() && !project.isMakingRelief()) {
      // once the page shows, so the dialog stands over it
      SwingUtilities.invokeLater(this::createRelief);
    }
  }

  private void fill() {
    if (editingHere) {
      return;
    }
    filling = true;
    try {
      form.clear();
      cards.clear();
      // what the game draws first, then the pictures a map brings, then the rarer settings
      cards.cards("What the game draws", CARD_WIDTH);
      onTheMap();
      units();
      relief();
      scrolling();
      cards.cards("The map's own pictures", CARD_WIDTH);
      puLook(cards);
      pictures(cards);
      cards.cards("Beside the map", CARD_WIDTH);
      cards.section("Small map");
      smallMap(cards);
      cards.section("Exported map picture");
      screenshot(cards);
      cards.end();
      form.row(cards);
      form.end();
    } finally {
      filling = false;
    }
  }

  /**
   * The pictures of the PU values the game's territories have, each to choose, and Make pictures…
   * for all at once.
   */
  private void puLook(final Form f) {
    f.section(
        "PU look",
        "The game draws a territory's PUs as a plain number, or as the picture the map has for"
            + " the value (PUs/3.png for 3 PUs).");
    final Optional<Path> folder = project.getFiles().folder();
    if (folder.isEmpty()) {
      f.note("Save the map first: the pictures go into its folder.");
      return;
    }
    final List<Integer> values = puValues();
    if (values.isEmpty()) {
      f.note("No territory gives PUs yet: set them in Territories.");
      return;
    }
    final JButton make = new JButton("Make pictures…");
    Theme.setSecondaryButtonStyle(make);
    make.setToolTipText("Draws a picture for every value: a coin, a box or the number alone");
    make.addActionListener(e -> makePuPictures(folder.get(), values));
    f.row(fitting(make));
    f.row(
        pictureTable(
            values.stream()
                .map(
                    value ->
                        new Slot(
                            value + (value == 1 ? " PU" : " PUs"),
                            folder.get().resolve(PuPictures.FOLDER).resolve(value + ".png")))
                .toList(),
            3));
  }

  /** The values of the game's territories, each once, smallest first: those the game looks for. */
  private List<Integer> puValues() {
    return MapFolder.picturesFor(PuPictures.FOLDER, project.game()).stream()
        .map(file -> Integer.valueOf(file.substring(0, file.indexOf('.'))))
        .toList();
  }

  private void makePuPictures(final Path folder, final List<Integer> values) {
    final PuPictures.Style[] style = {PuPictures.Style.FIRST};
    final JPanel preview = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    final Runnable show =
        () -> {
          preview.removeAll();
          values.stream()
              .limit(8)
              .forEach(v -> preview.add(new JLabel(new ImageIcon(PuPictures.draw(style[0], v)))));
          preview.revalidate();
          preview.repaint();
        };
    final JComboBox<PuPictures.Kind> kind = new JComboBox<>(PuPictures.Kind.values());
    kind.addActionListener(
        e -> {
          style[0] =
              new PuPictures.Style(
                  (PuPictures.Kind) kind.getSelectedItem(),
                  style[0].fill(),
                  style[0].number(),
                  style[0].size());
          show.run();
        });
    final JSpinner size = new JSpinner(new SpinnerNumberModel(style[0].size(), 12, 96, 2));
    size.addChangeListener(
        e -> {
          style[0] =
              new PuPictures.Style(
                  style[0].kind(), style[0].fill(), style[0].number(), (Integer) size.getValue());
          show.run();
        });
    final Form fields = new Form(360);
    fields.field("Shape", kind);
    fields.field(
        "Its colour",
        colorChoice(
            "the shape's colour",
            style[0].fill(),
            c -> {
              style[0] =
                  new PuPictures.Style(style[0].kind(), c, style[0].number(), style[0].size());
              show.run();
            }));
    fields.field(
        "The number's colour",
        colorChoice(
            "the number's colour",
            style[0].number(),
            c -> {
              style[0] =
                  new PuPictures.Style(style[0].kind(), style[0].fill(), c, style[0].size());
              show.run();
            }));
    fields.number("Size in pixels", size);
    fields.row(preview);
    fields.note("Pictures there are replaced; the first version of each is kept as a backup.");
    fields.end();
    show.run();
    if (!Dialogs.ask(page, "Make PU pictures", fields, "Make")) {
      return;
    }
    try {
      PuPictures.write(folder, style[0], values);
      Dialogs.toast(
          page,
          "✓ " + values.size() + (values.size() == 1 ? " PU picture" : " PU pictures")
              + " made, in PUs/");
    } catch (final IOException e) {
      Dialogs.warn(page, "PU pictures", "Could not write them.\n" + e.getMessage());
    }
    project.showAgain();
  }

  /** A swatch with Change…, telling the color chosen. */
  private JPanel colorChoice(final String what, final Color first, final Consumer<Color> chosen) {
    final Color[] shown = {first};
    final JLabel swatch = new JLabel(swatchOf(first));
    final JButton change = new JButton("Change…");
    Theme.setSecondaryButtonStyle(change);
    change.setToolTipText("Another colour for " + what);
    change.getAccessibleContext().setAccessibleName("Change " + what);
    change.addActionListener(
        e -> {
          final JColorChooser chooser = new JColorChooser(shown[0]);
          if (Dialogs.ask(change, "Choose a colour", chooser, "Choose")) {
            shown[0] = chooser.getColor();
            swatch.setIcon(swatchOf(shown[0]));
            chosen.accept(shown[0]);
          }
        });
    return fitting(swatch, change);
  }

  /**
   * The other elements a map can show with pictures of its own, by what they are instead of by
   * their folders and file names; the least for each is to choose a picture file.
   */
  private void pictures(final Form f) {
    f.section(
        "Markers and mouse pointer",
        "Where the map has a picture for one of these, the game shows it in place of its own.");
    final Optional<Path> folder = project.getFiles().folder();
    if (folder.isEmpty()) {
      f.note("Save the map first: the pictures go into its folder.");
      pointer(f);
      return;
    }
    final Path misc = folder.get().resolve("misc");
    f.row(
        pictureTable(
            List.of(
                new Slot("Victory city", misc.resolve("vc.png"), Sign.STAR, GOLD, 32),
                new Slot("Blockade zone", misc.resolve("blockade.png"), Sign.BARRED, SIGN_RED, 32),
                new Slot(
                    "Cannot withdraw",
                    misc.resolve("non-withdrawable.png"),
                    Sign.CROSS,
                    SIGN_RED,
                    32),
                new Slot(
                    "Cannot withdraw, small",
                    misc.resolve("non-withdrawable_small.png"),
                    Sign.CROSS,
                    SIGN_RED,
                    16),
                new Slot("Mouse pointer", misc.resolve("cursor.gif"), Sign.ARROW, Color.WHITE, 32),
                new Slot("Error sign", misc.resolve("error.gif"), Sign.ERROR, SIGN_RED, 24),
                new Slot("Warning sign", misc.resolve("warning.gif"), Sign.WARNING, GOLD, 24)),
            2));
    pointer(f);
    f.section("Dice in battles", "A picture for each side: as thrown, as a hit and ignored.");
    // a line per side: thrown, a hit, ignored
    final List<Slot> dice =
        MapFolder.picturesFor("dice", project.game()).stream()
            .map(
                file -> {
                  final String side = file.substring(0, file.indexOf('.')).replace("_", ", ");
                  return new Slot(
                      side.contains(",") ? side.replace("hit", "a hit") : side + ", thrown",
                      folder.get().resolve("dice").resolve(file));
                })
            .toList();
    final JButton makeDice = new JButton("Make dice…");
    Theme.setSecondaryButtonStyle(makeDice);
    makeDice.setToolTipText("Draws every side: as thrown, as a hit and ignored, in your colours");
    makeDice.addActionListener(e -> makeDice(dice));
    makeDice.setEnabled(!dice.isEmpty());
    f.row(fitting(makeDice));
    f.row(diceTable(dice));
    f.section(
        "Territory names as pictures",
        "A picture drawn in place of a territory's name, eg in a lettering of its own. The game"
            + " draws it only where it draws the name: with Territory names on, at sea also Sea"
            + " zone names, and not on a territory whose name is hidden (all under On the map).");
    final List<String> territories = MapXml.territories(project.game());
    // the file the game looks for, territory by territory
    final List<String> files = MapFolder.picturesFor("territoryNames", project.game());
    final Path names = folder.get().resolve("territoryNames");
    final Set<String> made = namesIn(names);
    // the game takes a file with the name's spaces too
    final List<String> pictured =
        IntStream.range(0, files.size())
            .filter(i -> made.contains(files.get(i)) || made.contains(territories.get(i) + ".png"))
            .mapToObj(territories::get)
            .toList();
    final boolean atSea = pictured.stream().anyMatch(MapXml.seaZones(project.game())::contains);
    final List<String> hidden =
        pictured.stream()
            .filter(project.getFiles().listed(MapFiles.HIDDEN_NAMES)::contains)
            .toList();
    final List<Slot> nameSlots = nameSlots(names, territories, files);
    final JButton choose = new JButton("Choose for a territory…");
    Theme.setSecondaryButtonStyle(choose);
    choose.setToolTipText("A picture drawn in place of the territory's name");
    choose.addActionListener(
        e ->
            Dialogs.pick(
                    page,
                    "A territory's name as a picture",
                    "The picture is drawn in place of its name.",
                    territories,
                    t -> t,
                    "Choose picture…")
                .ifPresent(
                    t ->
                        nameSlots.stream()
                            .filter(slot -> slot.what().equals(t))
                            .findFirst()
                            .ifPresentOrElse(
                                slot -> choosePicture(slot.file()),
                                () ->
                                    Dialogs.toast(
                                        page, "! " + t + " cannot be a file's name"))));
    final JButton makeNames = new JButton("Make for all…");
    Theme.setSecondaryButtonStyle(makeNames);
    makeNames.setToolTipText("Draws every territory's name as a picture, in your colour and size");
    makeNames.addActionListener(e -> makeNames(nameSlots, territories.size()));
    if (nameSlots.isEmpty()) {
      choose.setEnabled(false);
      makeNames.setEnabled(false);
      makeNames.setToolTipText("The map has no territories yet");
    }
    f.row(
        fitting(
            Theme.newSecondaryLabel(pictured.size() + " of " + territories.size() + " have one"),
            choose,
            makeNames));
    final JPanel noNames =
        notDrawn(
            "Not shown: the game draws no names.",
            "Draw names",
            "Territory names",
            MapData.PROPERTY_MAP_SHOWTERRITORYNAMES);
    final JPanel noSeaNames =
        notDrawn(
            "Not shown at sea: the game draws no names there.",
            "Draw them",
            "Sea zone names",
            MapData.PROPERTY_MAP_SHOWSEAZONENAMES);
    final JLabel onHidden =
        Theme.newStatusLabel(
            Theme.Status.WARNING,
            "Not shown on " + hidden.size() + " of them: no name is drawn there.");
    onHidden.setToolTipText(hiddenTip(hidden));
    namesNote =
        () -> {
          final boolean drawn = bool(MapData.PROPERTY_MAP_SHOWTERRITORYNAMES, true);
          noNames.setVisible(!pictured.isEmpty() && !drawn);
          noSeaNames.setVisible(
              atSea && drawn && !bool(MapData.PROPERTY_MAP_SHOWSEAZONENAMES, false));
          onHidden.setVisible(!hidden.isEmpty() && drawn);
        };
    namesNote.run();
    f.row(noNames);
    f.row(noSeaNames);
    f.row(onHidden);
  }

  /**
   * The game draws a name's picture only where it draws the name: says so, with the button that
   * turns the names on.
   *
   * @param check the check box under On the map that the button ticks
   */
  private JPanel notDrawn(
      final String text, final String turnOn, final String check, final String property) {
    final JButton button = new JButton(turnOn);
    Theme.setTertiaryButtonStyle(button);
    button.setToolTipText("Turns on " + check + ", under On the map");
    // not through set: the check box shows it too, so the form is built again
    button.addActionListener(e -> project.setMapProperty(property, "true"));
    return fitting(Theme.newStatusLabel(Theme.Status.WARNING, text), button);
  }

  private static String hiddenTip(final List<String> hidden) {
    return "<html>The game draws no name on: "
        + SearchList.escape(String.join(", ", hidden))
        + "<br>Set per territory in Territories, On the map.</html>";
  }

  private void makeDice(final List<Slot> dice) {
    final Color[] colors = {Color.WHITE, SIGN_RED, new Color(0x9E9E9E)};
    final int[] size = {MarkerPictures.DIE_SIZE, 16, 64};
    make(
        "Make dice",
        List.of("Thrown", "A hit", "Ignored"),
        colors,
        size,
        dice,
        slot -> MarkerPictures.dieOf(slot.file().getFileName().toString(), colors, size[0]),
        dice.stream().limit(9).toList());
  }

  /**
   * A slot for each territory whose name picture is a file of the folder: a name with a character
   * a file cannot have, or one that leads out of the folder, eg in a map from elsewhere, has none.
   *
   * @param files the file the game looks for, territory by territory
   */
  static List<Slot> nameSlots(
      final Path folder, final List<String> territories, final List<String> files) {
    final List<Slot> slots = new ArrayList<>();
    for (int i = 0; i < files.size(); i++) {
      try {
        final Path file = folder.resolve(files.get(i)).normalize();
        if (folder.normalize().equals(file.getParent())) {
          slots.add(new Slot(territories.get(i), file));
        }
      } catch (final InvalidPathException e) {
        // no file of that name on this computer
      }
    }
    return List.copyOf(slots);
  }

  private void makeNames(final List<Slot> names, final int territories) {
    final int leftOut = territories - names.size();
    final Color[] colors = {new Color(0x202020)};
    final int[] size = {14, 8, 72};
    make(
        "Make name pictures"
            + (leftOut == 0 ? "" : " (" + leftOut + " left out: no file can have the name)"),
        List.of("Colour"),
        colors,
        size,
        names,
        slot -> MarkerPictures.name(slot.what(), colors[0], size[0]),
        names.stream().limit(3).toList());
  }

  private void makeSign(final Slot slot) {
    final Color[] colors = {slot.color()};
    final int[] size = {slot.size(), 12, 96};
    make(
        "Make: " + slot.what(),
        List.of("Colour"),
        colors,
        size,
        List.of(slot),
        s -> MarkerPictures.sign(slot.sign().orElseThrow(), colors[0], size[0]),
        List.of(slot));
  }

  /**
   * Asks for the colors and the size with a preview, then writes each slot's picture; one there
   * keeps its first version as a backup.
   *
   * @param colors the colors to start with, changed as chosen
   * @param size the size to start with, changed as chosen, its least and its most
   */
  private void make(
      final String title,
      final List<String> colorNames,
      final Color[] colors,
      final int[] size,
      final List<Slot> slots,
      final Function<Slot, BufferedImage> drawn,
      final List<Slot> previewed) {
    final JPanel preview = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    final Runnable show =
        () -> {
          preview.removeAll();
          previewed.forEach(slot -> preview.add(new JLabel(new ImageIcon(drawn.apply(slot)))));
          preview.revalidate();
          preview.repaint();
        };
    final Form fields = new Form(360);
    for (int i = 0; i < colors.length; i++) {
      final int which = i;
      fields.field(
          colorNames.get(i),
          colorChoice(
              "the colour: " + colorNames.get(i),
              colors[i],
              c -> {
                colors[which] = c;
                show.run();
              }));
    }
    final JSpinner pixels = new JSpinner(new SpinnerNumberModel(size[0], size[1], size[2], 1));
    pixels.addChangeListener(
        e -> {
          size[0] = (Integer) pixels.getValue();
          show.run();
        });
    fields.number("Size in pixels", pixels);
    fields.row(preview);
    fields.note(
        slots.size() == 1
            ? "A picture there is replaced; its first version is kept as a backup."
            : slots.size()
                + " pictures. Those there are replaced; the first version of each is kept as a"
                + " backup.");
    fields.end();
    show.run();
    if (!Dialogs.ask(page, title, fields, "Make")) {
      return;
    }
    try {
      write(slots, drawn);
      Dialogs.toast(
          page,
          "✓ "
              + (slots.size() == 1 ? "Picture" : slots.size() + " pictures")
              + " made, in "
              + slots.getFirst().file().getParent().getFileName()
              + "/");
    } catch (final IOException e) {
      Dialogs.warn(page, title, "Could not write them.\n" + e.getMessage());
    }
    project.showAgain();
  }

  /** Each slot's picture written as its file; one there keeps its first version as a backup. */
  static void write(final List<Slot> slots, final Function<Slot, BufferedImage> drawn)
      throws IOException {
    for (final Slot slot : slots) {
      MapFolder.writePicture(drawn.apply(slot), slot.file());
    }
  }

  private void pointer(final Form f) {
    f.number("Pointer: point left", tipped(number(MapData.PROPERTY_MAP_CURSOR_HOTSPOT_X, 0, 256)));
    f.number("Pointer: point down", tipped(number(MapData.PROPERTY_MAP_CURSOR_HOTSPOT_Y, 0, 256)));
  }

  // listed once: asking the disk for each territory's file is slow on a map of thousands
  private static Set<String> namesIn(final Path folder) {
    try (Stream<Path> files = Files.list(folder)) {
      return files.map(file -> file.getFileName().toString()).collect(Collectors.toSet());
    } catch (final IOException e) {
      // no such folder yet
      return Set.of();
    }
  }

  /**
   * An element whose picture a map can bring, and the file the game looks for.
   *
   * @param sign what Make… draws for it; without, it has no maker of its own
   * @param color the color and
   * @param size the size Make… starts with
   */
  record Slot(String what, Path file, Optional<Sign> sign, Color color, int size) {
    Slot(final String what, final Path file) {
      this(what, file, Optional.empty(), Color.BLACK, 0);
    }

    Slot(
        final String what,
        final Path file,
        final Sign sign,
        final Color color,
        final int size) {
      this(what, file, Optional.of(sign), color, size);
    }
  }

  private static final Color GOLD = new Color(0xE8C24A);
  private static final Color SIGN_RED = new Color(0xC62828);

  /**
   * The slots as tiles with their names beside them, so many to a line: calmer than a line of
   * buttons for each.
   */
  private JPanel pictureTable(final List<Slot> slots, final int perLine) {
    final JPanel table = new JPanel(new GridBagLayout());
    table.setOpaque(false);
    for (int i = 0; i < slots.size(); i++) {
      final GridBagConstraints at = new GridBagConstraints();
      at.gridy = i / perLine;
      at.anchor = GridBagConstraints.LINE_START;
      at.insets = new Insets(Theme.GAP_XS, 0, 0, Theme.GAP_S);
      table.add(tile(slots.get(i)), at);
      at.insets = new Insets(Theme.GAP_XS, 0, 0, Theme.GAP_XL);
      table.add(new JLabel(slots.get(i).what()), at);
    }
    // a column that takes what is left, so the table stays at the left
    final GridBagConstraints rest = new GridBagConstraints();
    rest.gridy = 0;
    rest.weightx = 1;
    table.add(Box.createGlue(), rest);
    return table;
  }

  /**
   * The slot as a square button: the map's picture, or a dashed square with a plus where the game
   * draws its own. A click chooses a picture; a slot with a maker asks which, Choose… or Make….
   */
  private JButton tile(final Slot slot) {
    final Optional<ImageIcon> picture = FilesEditor.thumbnail(slot.file());
    final JButton tile = new JButton(new TileIcon(picture.map(ImageIcon::getImage)));
    tile.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    tile.setMargin(new Insets(2, 2, 2, 2));
    tile.getAccessibleContext().setAccessibleName("Choose the picture of " + slot.what());
    tile.setToolTipText(
        slot.what()
            + ": "
            + (picture.isPresent() ? "the map's picture, " : "the game's own. The map's would be ")
            + slot.file().getParent().getFileName()
            + "/"
            + slot.file().getFileName()
            + ". Click to change it");
    if (slot.sign().isEmpty()) {
      tile.addActionListener(e -> choosePicture(slot.file()));
      return tile;
    }
    final JPopupMenu menu = new JPopupMenu();
    menu.add("Choose a picture…").addActionListener(e -> choosePicture(slot.file()));
    menu.add("Make a simple one…").addActionListener(e -> makeSign(slot));
    tile.setComponentPopupMenu(menu);
    tile.addActionListener(e -> menu.show(tile, 0, tile.getHeight()));
    return tile;
  }

  /** A tile's face: the picture in the middle of a square, or the square dashed with a plus. */
  private record TileIcon(Optional<Image> picture) implements Icon {
    private static final int SIZE = 40;

    @Override
    public void paintIcon(final Component on, final Graphics g, final int x, final int y) {
      final Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      final int size = getIconWidth();
      final RoundRectangle2D square =
          new RoundRectangle2D.Double(x + 0.5, y + 0.5, size - 1, size - 1, 8, 8);
      if (picture.isPresent()) {
        g2.setColor(Theme.getSeparatorColor());
        g2.draw(square);
        final Image shown = picture.get();
        g2.drawImage(
            shown,
            x + (size - shown.getWidth(null)) / 2,
            y + (size - shown.getHeight(null)) / 2,
            null);
      } else {
        g2.setColor(Theme.getSecondaryTextColor());
        g2.setStroke(
            new BasicStroke(
                1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[] {3, 3}, 0));
        g2.draw(square);
        g2.setStroke(new BasicStroke(1.5f));
        final double middle = size / 2.0;
        g2.draw(new Line2D.Double(x + middle - 5, y + middle, x + middle + 5, y + middle));
        g2.draw(new Line2D.Double(x + middle, y + middle - 5, x + middle, y + middle + 5));
      }
      g2.dispose();
    }

    @Override
    public int getIconWidth() {
      return UIScale.scale(SIZE);
    }

    @Override
    public int getIconHeight() {
      return UIScale.scale(SIZE);
    }
  }

  /**
   * A line each for thrown, a hit and ignored, a tile per side: the dice as they lie. Six sides to
   * a block, so the dice of a game with more, eg 12, stay inside the card.
   */
  private JPanel diceTable(final List<Slot> slots) {
    final JPanel table = new JPanel(new GridBagLayout());
    table.setOpaque(false);
    final List<String> lines = List.of("Thrown", "A hit", "Ignored");
    final int sides = slots.size() / lines.size();
    final GridBagConstraints at = new GridBagConstraints();
    at.insets = new Insets(Theme.GAP_XS, 0, 0, Theme.GAP_S);
    for (int first = 0; first < sides; first += DICE_PER_BLOCK) {
      final int top = first / DICE_PER_BLOCK * (lines.size() + 1);
      final int end = Math.min(sides, first + DICE_PER_BLOCK);
      // the sides' numbers above their tiles
      at.gridy = top;
      at.anchor = GridBagConstraints.CENTER;
      for (int side = first; side < end; side++) {
        at.gridx = 1 + side - first;
        table.add(Theme.newSecondaryLabel(String.valueOf(side + 1)), at);
      }
      at.anchor = GridBagConstraints.LINE_START;
      for (int line = 0; line < lines.size(); line++) {
        at.gridy = top + 1 + line;
        at.gridx = 0;
        table.add(Theme.newSecondaryLabel(lines.get(line)), at);
        // the slots come side by side: thrown, a hit, ignored
        for (int side = first; side < end; side++) {
          at.gridx = 1 + side - first;
          table.add(tile(slots.get(side * lines.size() + line)), at);
        }
      }
    }
    at.gridx = DICE_PER_BLOCK + 1;
    // a column that takes what is left, so the table stays at the left
    at.gridy = 0;
    at.weightx = 1;
    table.add(Box.createGlue(), at);
    return table;
  }

  /** Writes the picture chosen as the file; the one there before keeps its first version. */
  private void choosePicture(final Path file) {
    final Optional<Path> chosen =
        MapMakerWindow.chooseFileToOpen(
            page,
            "Choose a picture",
            MapFolder.chooserStart(
                project.getFiles().folder(), file.getParent().getFileName().toString()),
            "png",
            "gif",
            "jpg");
    if (chosen.isEmpty()) {
      return;
    }
    try {
      MapFolder.importPicture(chosen.get(), file);
    } catch (final IOException e) {
      Dialogs.warn(
          page,
          "Picture",
          "Could not take " + chosen.get().getFileName() + ".\n" + e.getMessage());
      return;
    }
    // the map and this page show it
    project.showAgain();
  }

  private void onTheMap() {
    cards.section("On the map");
    cards.row(check("Territory names", MapData.PROPERTY_MAP_SHOWTERRITORYNAMES, true));
    cards.row(check("Sea zone names", MapData.PROPERTY_MAP_SHOWSEAZONENAMES, false));
    final List<String> unnamed = project.getFiles().listed(MapFiles.HIDDEN_NAMES);
    if (!unnamed.isEmpty()) {
      final JLabel hidden =
          Theme.newSecondaryLabel("No name on " + NationsEditor.shortList(unnamed));
      hidden.setToolTipText(hiddenTip(unnamed));
      final JButton showAll = new JButton("Show all");
      Theme.setTertiaryButtonStyle(showAll);
      showAll.setToolTipText("The game draws every territory's name again");
      // not through set: the line goes with the list, so the form is built again
      showAll.addActionListener(e -> project.setMapProperty(MapFiles.HIDDEN_NAMES, ""));
      final JPanel line = fitting(hidden, showAll);
      line.setBorder(BorderFactory.createEmptyBorder(0, 20, 0, 0));
      cards.row(line);
    }
    cards.row(check("PUs (resources)", MapData.PROPERTY_MAP_SHOWRESOURCES, true));
    cards.row(check("Capital markers", MapData.PROPERTY_MAP_SHOWCAPITOLMARKERS, true));
    cards.row(
        check("Territory effect markers", MapData.PROPERTY_MAP_USETERRITORYEFFECTMARKERS, false));
    cards.row(check("Comment markers", MapData.PROPERTY_MAP_SHOWCOMMENTS, true));
    final JPanel neutral = color(NEUTRAL_COLOR, project.neutralColor());
    neutral.setToolTipText("The color of land that belongs to no nation");
    cards.field("Land without owner", neutral);
    cards.more(
        "look.onMap",
        "More (2)",
        f -> {
          f.row(
              check(
                  "Each nation's own convoy flags",
                  MapData.PROPERTY_MAP_USENATION_CONVOYFLAGS,
                  false));
          f.row(
              check(
                  "Names from their place's top left",
                  MapData.PROPERTY_MAP_DRAWNAMESFROMTOPLEFT,
                  false));
        });
  }

  private void units() {
    cards.section("Units");
    final JComboBox<String> size = scaleChoice();
    final JLabel scale = Theme.newSecondaryLabel("scale " + size.getSelectedItem());
    size.addActionListener(e -> scale.setText("scale " + size.getSelectedItem()));
    cards.field("Size", fitting(size, scale));
    cards.note("Smaller units: more fit into a territory. Or give them a bigger map:");
    final MapFiles files = project.getFiles();
    final JButton resize = new JButton("Resize map…");
    Theme.setSecondaryButtonStyle(resize);
    resize.setToolTipText(
        "Makes the whole map bigger or smaller: picture, borders and places. Units keep their"
            + " size");
    resize.setEnabled(
        !project.isResizing() && (files.hasOutlines() || files.hasPictureOrRelief()));
    resize.addActionListener(e -> MapMakerWindow.resizeMap(page));
    final Dimension mapSize = files.size();
    if (project.isResizing()) {
      // a spinner beside the button while the resize works in the background
      final JProgressBar spinner = new JProgressBar();
      spinner.setIndeterminate(true);
      spinner.setPreferredSize(new Dimension(UIScale.scale(80), spinner.getPreferredSize().height));
      spinner.getAccessibleContext().setAccessibleName("Resizing the map");
      cards.row(fitting(resize, spinner, Theme.newSecondaryLabel("Resizing…")));
    } else {
      cards.row(
          fitting(
              resize,
              Theme.newSecondaryLabel(
                  resize.isEnabled()
                      ? "now " + mapSize.width + " × " + mapSize.height + " pixels"
                      : "once the map has a picture")));
    }
    // the game draws the map at map.properties' size, not the picture's (MapChecks.sizeApart)
    files.sizeInProperties()
        .filter(said -> files.picture().isPresent() && !said.equals(mapSize))
        .ifPresent(
            said -> {
              cards.note(
                  "map.properties gives "
                      + said.width
                      + " × "
                      + said.height
                      + " pixels, and the game draws the map at that size:");
              final JButton use = new JButton("Use the picture's size");
              Theme.setSecondaryButtonStyle(use);
              use.setToolTipText("Writes the picture's size into map.properties");
              use.addActionListener(
                  e ->
                      project.setMapProperties(
                          Map.of(
                              MapFiles.WIDTH,
                              String.valueOf(mapSize.width),
                              MapFiles.HEIGHT,
                              String.valueOf(mapSize.height))));
              cards.row(fitting(use));
            });
    // label above, as Size's: both fields in one column
    cards.field(
        "Stack up to",
        "How many units of a kind are drawn on top of each other; 0 for one with a number.",
        number(MapData.PROPERTY_UNITS_STACK_SIZE, 0, 99));
    cards.more(
        "look.unitPicture",
        "Picture size and count position (4)",
        f -> {
          f.number(
              "Picture width",
              tipped(
                  number(MapData.PROPERTY_UNITS_WIDTH, MapFiles.UNIT_ICON_SIZE, 400),
                  "The width of the unit pictures in pixels; 48 for the game's own."));
          f.number(
              "Picture height",
              tipped(
                  number(MapData.PROPERTY_UNITS_HEIGHT, MapFiles.UNIT_ICON_SIZE, 400),
                  "The height of the unit pictures in pixels; 48 for the game's own."));
          f.number(
              "Number left",
              tipped(
                  number(
                      MapData.PROPERTY_UNITS_COUNTER_OFFSET_WIDTH,
                      intValue(MapData.PROPERTY_UNITS_WIDTH, MapFiles.UNIT_ICON_SIZE) / 4,
                      400),
                  "Where the number of units is drawn, from the left of the picture."));
          f.number(
              "Number down",
              tipped(
                  number(
                      MapData.PROPERTY_UNITS_COUNTER_OFFSET_HEIGHT,
                      intValue(MapData.PROPERTY_UNITS_HEIGHT, MapFiles.UNIT_ICON_SIZE),
                      400),
                  "Where the number of units is drawn, from the top of the picture."));
        });
    if (!MapXml.nations(project.game()).isEmpty()) {
      cards.more("look.nation", "A nation's units: tint, brightness", this::unitTint);
    }
  }

  /** The components side by side at their own width, as a row would stretch one over the form. */
  private static JPanel fitting(final JComponent... components) {
    final JPanel fitting = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    fitting.setOpaque(false);
    // no gap before the first, so it lines up with the label above it
    fitting.setBorder(BorderFactory.createEmptyBorder(0, -Theme.GAP_S, 0, 0));
    for (final JComponent component : components) {
      fitting.add(component);
    }
    return fitting;
  }

  /** The scales as percents, eg "88 %" for 0.875; written as the scale. */
  private JComboBox<String> scaleChoice() {
    final String scale = value(MapData.PROPERTY_UNITS_SCALE, "1");
    final JComboBox<String> choice = new JComboBox<>(SCALES.toArray(String[]::new));
    if (!SCALES.contains(scale)) {
      choice.addItem(scale);
    }
    choice.setSelectedItem(scale);
    showAs(choice, MapLookEditor::percentOf);
    choice.addActionListener(
        e -> set(MapData.PROPERTY_UNITS_SCALE, (String) choice.getSelectedItem()));
    return choice;
  }

  static String percentOf(final String scale) {
    try {
      return Math.round(Float.parseFloat(scale.strip()) * 100) + " %";
    } catch (final NumberFormatException e) {
      return scale;
    }
  }

  /** The choice shows its items as the label makes them, and keeps them as they are written. */
  private static void showAs(final JComboBox<String> choice, final UnaryOperator<String> label) {
    final ListCellRenderer<? super String> plain = choice.getRenderer();
    choice.setRenderer(
        (list, item, index, selected, focused) ->
            plain.getListCellRendererComponent(
                list, item == null ? null : label.apply(item), index, selected, focused));
  }

  private JSpinner number(final String property, final int fallback, final int max) {
    return number(property, fallback, 0, max);
  }

  private JSpinner number(
      final String property, final int fallback, final int min, final int max) {
    return Form.newNumber(
        intValue(property, fallback), min, max, n -> set(property, String.valueOf(n)));
  }

  private static JSpinner tipped(final JSpinner spinner) {
    return tipped(spinner, POINTER_TIP);
  }

  // on the text field too, as the spinner's own tool tip shows only over its arrows
  private static JSpinner tipped(final JSpinner spinner, final String tip) {
    spinner.setToolTipText(tip);
    if (spinner.getEditor() instanceof JSpinner.DefaultEditor editor) {
      editor.getTextField().setToolTipText(tip);
    }
    return spinner;
  }

  /** The whole number; a map's value the game cannot read either as the game's default. */
  private int intValue(final String property, final int fallback) {
    try {
      return Integer.parseInt(value(property, String.valueOf(fallback)).strip());
    } catch (final NumberFormatException e) {
      return fallback;
    }
  }

  /** A share from 0 to 1, eg 0.5f, as a percent. */
  private JSpinner percent(final String property, final float fallback) {
    float share;
    try {
      share = Float.parseFloat(value(property, String.valueOf(fallback)).strip());
    } catch (final NumberFormatException e) {
      share = fallback;
    }
    return Form.newNumber(
        Math.round(share * 100), 100, n -> set(property, String.valueOf(n / 100.0)));
  }

  /** A swatch, the color as "#C0C0C0" and "Change…", which a color chooser changes. */
  private JPanel color(final String property, final Color fallback) {
    return color(property, fallback, "");
  }

  /**
   * @param unset what shows while the map sets no color, eg "None"; empty: the fallback color
   */
  private JPanel color(final String property, final Color fallback, final String unset) {
    final Optional<Color> set =
        Optional.ofNullable(project.getFiles().properties().getProperty(property))
            .flatMap(MapLookEditor::colorOf);
    final Color[] shown = {set.orElse(fallback)};
    final JLabel swatch = new JLabel(swatchOf(shown[0]));
    final JLabel hex = new JLabel("#" + hex(shown[0]));
    if (set.isEmpty() && !unset.isEmpty()) {
      swatch.setVisible(false);
      hex.setText(unset);
    }
    final JButton change = new JButton("Change…");
    Theme.setSecondaryButtonStyle(change);
    change.addActionListener(
        e -> {
          final JColorChooser chooser = new JColorChooser(shown[0]);
          if (Dialogs.ask(page, "Choose a colour", chooser, "Choose")) {
            shown[0] = chooser.getColor();
            swatch.setIcon(swatchOf(shown[0]));
            swatch.setVisible(true);
            hex.setText("#" + hex(shown[0]));
            set(property, hex(shown[0]));
          }
        });
    return fitting(swatch, hex, change);
  }

  static Icon swatchOf(final Color color) {
    return new Icon() {
      @Override
      public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
        g.setColor(color);
        g.fillRect(x, y, SWATCH, SWATCH);
        g.setColor(Theme.getSwatchOutlineColor(color));
        g.drawRect(x, y, SWATCH - 1, SWATCH - 1);
      }

      @Override
      public int getIconWidth() {
        return SWATCH;
      }

      @Override
      public int getIconHeight() {
        return SWATCH;
      }
    };
  }

  /**
   * The color map.properties holds, eg FF0011; empty for what is no color. TripleA reads six hex
   * digits only and stops at anything else; here blanks around them, a leading # and the short
   * form (F01) are read too, and {@link MapFiles#withReadableColors} writes them as TripleA does.
   */
  static Optional<Color> colorOf(final String value) {
    final String written = value.strip().replaceFirst("^#", "");
    final String hex = written.length() == 3 ? written.replaceAll("(.)", "$1$1") : written;
    return hex.matches("[0-9A-Fa-f]{6}")
        ? Optional.of(new Color(Integer.parseInt(hex, 16)))
        : Optional.empty();
  }

  static String hex(final Color color) {
    return String.format("%06X", color.getRGB() & 0xFFFFFF);
  }

  /** How a nation's units are drawn: tinted, lighter or darker, turned to face the other way. */
  private void unitTint(final Form f) {
    final List<String> nations = MapXml.nations(project.game());
    if (!nations.contains(tintedNation)) {
      tintedNation = nations.getFirst();
    }
    final JComboBox<String> nation = new JComboBox<>(nations.toArray(String[]::new));
    nation.setSelectedItem(tintedNation);
    nation.addActionListener(
        e -> {
          tintedNation = (String) nation.getSelectedItem();
          fill();
        });
    f.field("Nation", fitting(nation));
    final String property = TRANSFORM_COLOR + tintedNation;
    final JCheckBox tinted =
        new JCheckBox("Tint the pictures", colorOf(value(property, "")).isPresent());
    tinted.setToolTipText("Without a tint the pictures keep their own colors.");
    final JPanel tint = color(property, Color.GRAY, "None");
    final Runnable enable =
        () -> {
          for (final Component part : tint.getComponents()) {
            part.setEnabled(tinted.isSelected());
          }
        };
    // ticked, nothing is written until a color is chosen; unticked, the tint is taken away
    tinted.addActionListener(
        e -> {
          enable.run();
          if (!tinted.isSelected()) {
            set(property, "");
            // the tint row says None again
            fill();
          }
        });
    enable.run();
    f.row(tinted);
    f.field("Tint", tint);
    f.number(
        "Brightness",
        tipped(
            number(TRANSFORM_BRIGHTNESS + tintedNation, 0, -100, 100),
            "From -100, dark, to 100, light; 0 as the pictures are."));
    f.row(check("Facing the other way", TRANSFORM_FLIP + tintedNation, false));
  }

  private void relief() {
    cards.section("Relief");
    if (project.isMakingRelief()) {
      cards.note("Making the relief…");
      final JProgressBar progress = new JProgressBar();
      progress.setIndeterminate(true);
      cards.row(progress);
    } else {
      cards.note(reliefNote());
    }
    final boolean canMake = project.getFiles().hasOutlines() && !project.isMakingRelief();
    final JButton create = new JButton("Create relief…");
    create.setToolTipText("Make a relief from the outlines: coasts, waves and raised land");
    create.addActionListener(e -> createRelief());
    final JButton load = new JButton("Load picture…");
    load.setToolTipText("A picture as big as the map; saving cuts it into the reliefTiles folder");
    load.addActionListener(e -> loadRelief());
    for (final JButton button : List.of(create, load)) {
      Theme.setSecondaryButtonStyle(button);
      button.setEnabled(canMake);
    }
    cards.row(fitting(create, load));
    if (!project.getFiles().hasOutlines()) {
      cards.note("Needs the territories' outlines first. Find them in Territories.");
      final JButton go = new JButton("Go to Territories");
      Theme.setTertiaryButtonStyle(go);
      go.addActionListener(e -> goToTerritories.run());
      cards.row(fitting(go));
    } else {
      // hard to find from here: the textures are a Paint brush of Territories
      cards.row(Help.link("Textures for the relief are painted in", "Territories", paintTextures));
    }
    final JCheckBox show = check("Show the relief", MapData.PROPERTY_MAP_HASRELIEF, true);
    if (!hasRelief()) {
      // nothing to show: unticked here, the file's setting stays as it is
      show.setSelected(false);
      show.setEnabled(false);
    }
    cards.row(show);
    cards.more("look.blend", "Blending", this::blends);
  }

  private void blends(final Form f) {
    final JComboBox<String> mode = new JComboBox<>(BLEND_MODES.toArray(String[]::new));
    final String current =
        value(MapData.PROPERTY_MAP_MAPBLENDMODE, "normal").strip().toUpperCase(Locale.ROOT);
    if (!BLEND_MODES.contains(current)) {
      mode.addItem(current);
    }
    mode.setSelectedItem(current);
    showAs(mode, MapLookEditor::blendWords);
    mode.addActionListener(
        e -> set(MapData.PROPERTY_MAP_MAPBLENDMODE, (String) mode.getSelectedItem()));
    f.field(
        "Mode",
        "How the relief is blended into the map when a player turns on View, Show Map Blends.",
        fitting(mode));
    f.number("Strength in %", percent(MapData.PROPERTY_MAP_MAPBLENDALPHA, 0.5f));
  }

  /** A blend mode as words, eg "Linear light" for LINEAR_LIGHT. */
  private static String blendWords(final String mode) {
    return mode.isEmpty()
        ? mode
        : mode.charAt(0) + mode.substring(1).toLowerCase(Locale.ROOT).replace('_', ' ');
  }

  /** One choice for both directions, written as one step. */
  private void scrolling() {
    cards.section("Scrolling");
    final boolean x = bool(MapData.PROPERTY_MAP_SCROLLWRAPX, true);
    final boolean y = bool(MapData.PROPERTY_MAP_SCROLLWRAPY, false);
    final ButtonGroup group = new ButtonGroup();
    final JPanel choices = new JPanel(new GridLayout(2, 2, Theme.GAP_M, 0));
    choices.setOpaque(false);
    choices.add(scroll(group, "Around left and right", true, false, x && !y));
    choices.add(scroll(group, "Around top and bottom", false, true, !x && y));
    choices.add(scroll(group, "Both", true, true, x && y));
    choices.add(scroll(group, "Neither", false, false, !x && !y));
    cards.row(fitting(choices));
  }

  private JRadioButton scroll(
      final ButtonGroup group,
      final String label,
      final boolean aroundX,
      final boolean aroundY,
      final boolean chosen) {
    final JRadioButton radio = new JRadioButton(label, chosen);
    group.add(radio);
    radio.addActionListener(
        e -> {
          final Map<String, String> written = new LinkedHashMap<>();
          written.put(MapData.PROPERTY_MAP_SCROLLWRAPX, String.valueOf(aroundX));
          written.put(MapData.PROPERTY_MAP_SCROLLWRAPY, String.valueOf(aroundY));
          setAll(written);
        });
    return radio;
  }

  private void smallMap(final Form f) {
    f.number(
        "Territory colors in %",
        "The whole map in small, with a frame where the player looks. This is how strongly the"
            + " nations' colors show in it.",
        percent(SMALL_MAP_SATURATION, 1));
    f.number("Unit dots", tipped(number(SMALL_MAP_UNIT_SIZE, 4, 50), "Their size in pixels."));
    f.field("Frame", color(SMALL_MAP_BORDER, Color.LIGHT_GRAY));
    f.field("Inside the frame", color(SMALL_MAP_FILL, Color.LIGHT_GRAY));
    f.number(
        "Inside the frame, cover in %",
        tipped(percent(SMALL_MAP_FILL_ALPHA, 0), "0 leaves the map clear inside the frame."));
    final JButton update = new JButton("Update the small map");
    Theme.setSecondaryButtonStyle(update);
    update.setToolTipText(
        "Makes the small map's picture anew from the map's picture with its relief, written at"
            + " once. The game fills the land in the owners' colors, so the relief shows in the"
            + " sea and on the coasts. A save leaves a small map that is there as it is.");
    update.setEnabled(project.getFolder().isPresent());
    update.addActionListener(e -> updateSmallMap());
    f.row(fitting(update));
  }

  /**
   * Writes the small map from the map's picture and relief as they are now, in the background as
   * the picture may be big.
   */
  void updateSmallMap() {
    if (project.getFolder().isEmpty()) {
      return;
    }
    final MapFiles files = project.getFiles();
    final Path folder = project.getFolder().orElseThrow();
    new SwingWorker<Boolean, Void>() {
      @Override
      protected Boolean doInBackground() throws IOException {
        if (!files.hasPictureOrRelief() || files.size().width <= 0) {
          return false;
        }
        // shrunk tile by tile, so a map too big to hold whole gets its small map too
        final MapShot.Scaled shown =
            MapShot.Scaled.of(
                files,
                MapShot.Request.whole(files, MapFolder.SMALL_MAP_WIDTH),
                EnumSet.allOf(MapShot.Layer.class));
        MapFolder.writeSmallMap(folder, () -> Optional.of(shown.withRelief()));
        return true;
      }

      @Override
      protected void done() {
        try {
          Dialogs.toast(
              page,
              get()
                  ? "✓ The small map shows the map with its relief"
                  : "! The map has no picture to make the small map from");
        } catch (final InterruptedException | ExecutionException e) {
          log.warn("Could not write the small map", e);
          Dialogs.warn(page, "Update the small map", "Could not write it.\n" + e.getMessage());
        }
      }
    }.execute();
  }

  /** The title of a picture of the map the game saves, eg "Big World Round 3". */
  private void screenshot(final Form f) {
    f.row(check("With a title", MapData.PROPERTY_SCREENSHOT_TITLE_ENABLED, true));
    f.number("Title left", titleNumber(MapData.PROPERTY_SCREENSHOT_TITLE_X, 100_000));
    f.number("Title down", titleNumber(MapData.PROPERTY_SCREENSHOT_TITLE_Y, 100_000));
    f.number("Title size", titleNumber(MapData.PROPERTY_SCREENSHOT_TITLE_FONT_SIZE, 400));
    f.field("Title color", color(MapData.PROPERTY_SCREENSHOT_TITLE_COLOR, Color.BLACK));
    f.note("Where a player's File ▸ Export map picture writes the title.");
  }

  /**
   * One of the title's place and size: the game reads them only all three, else takes 15 for
   * each, so a change writes all three.
   */
  private JSpinner titleNumber(final String property, final int max) {
    return Form.newNumber(
        titlePlace().get(property),
        max,
        n -> {
          final Map<String, String> written = new LinkedHashMap<>();
          titlePlace().forEach((k, v) -> written.put(k, String.valueOf(v)));
          written.put(property, String.valueOf(n));
          setAll(written);
        });
  }

  private Map<String, Integer> titlePlace() {
    final List<String> keys =
        List.of(
            MapData.PROPERTY_SCREENSHOT_TITLE_X,
            MapData.PROPERTY_SCREENSHOT_TITLE_Y,
            MapData.PROPERTY_SCREENSHOT_TITLE_FONT_SIZE);
    final Map<String, Integer> place = new LinkedHashMap<>();
    try {
      for (final String key : keys) {
        place.put(key, Integer.parseInt(value(key, "").strip()));
      }
    } catch (final NumberFormatException e) {
      keys.forEach(key -> place.put(key, SCREENSHOT_TITLE_DEFAULT));
    }
    return place;
  }

  private JCheckBox check(final String label, final String property, final boolean fallback) {
    final JCheckBox check = new JCheckBox(label, bool(property, fallback));
    check.addActionListener(
        e -> {
          set(property, String.valueOf(check.isSelected()));
          // the form is kept, so the notes that hang on these boxes are set here
          namesNote.run();
        });
    return check;
  }

  private boolean bool(final String property, final boolean fallback) {
    return Boolean.parseBoolean(value(property, String.valueOf(fallback)).strip());
  }

  private String value(final String property, final String fallback) {
    final Properties properties = project.getFiles().properties();
    return properties.getProperty(property, fallback);
  }

  private void set(final String property, final String value) {
    setAll(Map.of(property, value));
  }

  private void setAll(final Map<String, String> values) {
    if (filling) {
      return;
    }
    editingHere = true;
    try {
      project.setMapProperties(values);
    } finally {
      editingHere = false;
    }
  }

  private String reliefNote() {
    if (project.hasUnsavedRelief()) {
      return "A new relief picture is loaded; saving writes it.";
    }
    return hasRelief() ? "The map has relief tiles." : "The map has no relief yet.";
  }

  private boolean hasRelief() {
    return project.hasUnsavedRelief()
        || project
            .getFolder()
            .map(folder -> Files.isDirectory(folder.resolve("reliefTiles")))
            .orElse(false);
  }

  private void loadRelief() {
    final Optional<Path> file =
        MapMakerWindow.chooseFileToOpen(
            page,
            "Choose a relief picture",
            project.getFolder().orElse(Path.of(System.getProperty("user.home"))),
            "png",
            "gif");
    if (file.isEmpty()) {
      return;
    }
    final BufferedImage image;
    try {
      image = ImageIO.read(file.get().toFile());
    } catch (final IOException e) {
      showNoRelief(file.get(), e.getMessage());
      return;
    }
    if (image == null) {
      showNoRelief(file.get(), "It is no png or gif picture.");
      return;
    }
    final Dimension size = project.getFiles().size();
    if (image.getWidth() != size.width || image.getHeight() != size.height) {
      showNoRelief(
          file.get(),
          "It is "
              + image.getWidth()
              + " x "
              + image.getHeight()
              + " pixels, the map "
              + size.width
              + " x "
              + size.height
              + ". The relief must be as big as the map.");
      return;
    }
    project.setRelief(image);
  }

  /** Asks how the relief should look, showing a part of the map, then makes it for the map. */
  void createRelief() {
    if (project.isMakingRelief()) {
      Dialogs.toast(page, "The relief is being made.");
      return;
    }
    final MapFiles files = project.getFiles();
    final Optional<String> noRoom = files.whyNoRoomFor("the relief");
    if (noRoom.isPresent()) {
      Dialogs.warn(page, "Create relief", noRoom.get());
      return;
    }
    final Game game = project.game();
    final Set<String> water =
        files.polygons().keySet().stream()
            .filter(t -> MapXml.isWater(game, t))
            .collect(Collectors.toUnmodifiableSet());
    final ReliefOptions options = new ReliefOptions(files, water);
    if (Dialogs.ask(page, "Create relief", options.form, "Create relief")) {
      makeRelief(files, game, options.look());
    }
  }

  // the relief's two settings for textures, here and in Draw's Relief card
  static final String BAND = "Free band px";
  static final String BAND_HELP =
      "Textures stay this far off a land territory's border, so the owner's color shows there;"
          + " 0 for none. A territory narrower than two bands gets no texture.";
  static final String COVER = "Textures cover %";
  static final String COVER_HELP =
      "How much textures hide the owner's color below them: 100 hides it, 0 shows no texture."
          + " Thin strokes hide little either way; the fills Rock, Ice and Sand cover.";
  static final String BORDER = "Border line px";
  static final String BORDER_HELP =
      "A line in the color you choose on the borders of the land territories and along the"
          + " coasts, this wide; 0 for none. The lines in the map's picture stay dark: the editor"
          + " finds the territories by them.";

  /** How the relief should look, with a part of the map showing it. */
  static final class ReliefOptions {
    final Form form = new Form(PREVIEW.width);
    final JSlider strength = new JSlider(10, 100, 50);
    private final JCheckBox waves = new JCheckBox("Waves along the coasts", true);
    private final JCheckBox texture = new JCheckBox("Texture on the land", true);
    private final JSpinner band;
    private final JSpinner cover;
    private final JSpinner border;
    private final JButton borderColor = new JButton();
    private int borderRgb;
    private final JLabel preview = new JLabel();
    private final MapFiles files;
    private final Set<String> water;
    private final Rectangle area;
    private final BufferedImage under;
    private final Map<String, Textures.Fill> fills;

    ReliefOptions(final MapFiles files, final Set<String> water) {
      this.files = files;
      this.water = water;
      // as the relief was made last, or as Draw's coast row set it
      final ReliefMaker.Look look =
          ReliefMaker.Look.of(files.properties()).orElse(ReliefMaker.Look.FIRST);
      strength.setValue(look.strength());
      waves.setSelected(look.touches().contains(Touch.WAVES));
      texture.setSelected(look.touches().contains(Touch.TEXTURE));
      band = Form.newNumber(look.band(), ReliefMaker.Look.WIDEST_BAND, b -> show());
      cover = Form.newNumber(look.cover(), 100, c -> show());
      border = Form.newNumber(look.border(), ReliefMaker.Look.WIDEST_BORDER, b -> show());
      border.setToolTipText("How wide the line on the land's borders is; 0 for none");
      borderRgb = look.borderColor();
      borderColor.setIcon(swatchOf(new Color(borderRgb)));
      Theme.setTertiaryButtonStyle(borderColor);
      borderColor.setToolTipText("The border line's color");
      borderColor.getAccessibleContext().setAccessibleName("The border line's color");
      borderColor.addActionListener(e -> chooseBorderColor());
      fills = Textures.fills(files);
      area = previewArea(files, water, fills.keySet());
      under = pictureOf(files, area);
      // as wide as its widest text, so the slider does not move while dragged
      final JLabel value = new JLabel("100 %");
      value.setPreferredSize(value.getPreferredSize());
      value.setText(strength.getValue() + " %");
      strength.addChangeListener(
          e -> {
            value.setText(strength.getValue() + " %");
            if (!strength.getValueIsAdjusting()) {
              show();
            }
          });
      strength.setToolTipText("How strongly the relief is drawn");
      waves.addActionListener(e -> show());
      texture.addActionListener(e -> show());
      show();
      final JLabel label = new JLabel("Strength");
      label.setLabelFor(strength);
      form.note(
          "A part of your map with the relief. Textures painted in Territories are included: "
              + (fills.isEmpty()
                  ? "no territory has one yet."
                  : fills.size() == 1
                      ? "1 territory has one."
                      : fills.size() + " territories have one.")
              + " Saving writes it for the whole map into reliefTiles.");
      form.row(preview);
      form.row(
          fitting(
              label,
              (JComponent) Box.createHorizontalStrut(Theme.GAP_S),
              new JLabel("Light"),
              strength,
              new JLabel("Strong"),
              value));
      form.row(waves);
      form.row(texture);
      form.number(BAND, BAND_HELP, band);
      form.number(COVER, COVER_HELP, cover);
      form.number(BORDER, BORDER_HELP, border);
      // the color on the width's line: they are one choice
      border.getParent().add(Box.createHorizontalStrut(Theme.GAP_S));
      border.getParent().add(borderColor);
      form.end();
    }

    private void chooseBorderColor() {
      final JColorChooser chooser = new JColorChooser(new Color(borderRgb));
      if (Dialogs.ask(borderColor, "Choose a colour", chooser, "Choose")) {
        setBorderColor(chooser.getColor());
      }
    }

    void setBorderColor(final Color color) {
      borderRgb = color.getRGB() & 0xFFFFFF;
      borderColor.setIcon(swatchOf(color));
      show();
    }

    /** The look chosen. */
    ReliefMaker.Look look() {
      return new ReliefMaker.Look(
              strength.getValue(),
              touches(),
              (Integer) band.getValue(),
              (Integer) cover.getValue())
          .withBorder((Integer) border.getValue(), borderRgb);
    }

    Set<Touch> touches() {
      final Set<Touch> chosen = EnumSet.noneOf(Touch.class);
      if (waves.isSelected()) {
        chosen.add(Touch.WAVES);
      }
      if (texture.isSelected()) {
        chosen.add(Touch.TEXTURE);
      }
      return chosen;
    }

    // a part of the map is made at once, so the preview follows the choices right away
    private void show() {
      final BufferedImage shown = copy(under);
      final Graphics2D g = shown.createGraphics();
      g.drawImage(
          ReliefMaker.make(
              area,
              files.polygons(),
              water,
              look(),
              fills,
              Textures.terrain(files),
              Labels.Layer.of(files),
              (x, y) -> under.getRGB(x - area.x, y - area.y)),
          0,
          0,
          null);
      g.dispose();
      preview.setIcon(new ImageIcon(shown));
    }
  }

  /** Makes the relief of the whole map in the background; taken if the map is still the same. */
  private void makeRelief(final MapFiles files, final Game game, final ReliefMaker.Look look) {
    // the project tells it, so the header shows it wherever it was started, eg in Draw
    project.setMakingRelief(true);
    new SwingWorker<BufferedImage, Void>() {
      @Override
      protected BufferedImage doInBackground() {
        return wholeRelief(files, game, look);
      }

      @Override
      protected void done() {
        try {
          take();
        } finally {
          // after the relief is taken, so no tool sees it done with the old relief still there
          project.setMakingRelief(false);
        }
      }

      private void take() {
        final BufferedImage relief;
        try {
          relief = get();
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        } catch (final ExecutionException e) {
          log.warn("Could not make the relief", e.getCause());
          Dialogs.warn(
              page, "Could not make the relief", String.valueOf(e.getCause().getMessage()));
          return;
        }
        if (project.getFiles() != files || project.game() != game) {
          Dialogs.toast(page, "! The map changed while the relief was made. Create it again.");
          return;
        }
        project.setRelief(relief, look);
      }
    }.execute();
  }

  /** The relief of the whole map in the look, as Create relief makes it; slow, for the background. */
  static BufferedImage wholeRelief(
      final MapFiles files, final Game game, final ReliefMaker.Look look) {
    return ReliefMaker.make(
        new Rectangle(files.size()),
        files.polygons(),
        files.polygons().keySet().stream()
            .filter(t -> MapXml.isWater(game, t))
            .collect(Collectors.toUnmodifiableSet()),
        look,
        Textures.fills(files),
        Textures.terrain(files),
        Labels.Layer.of(files),
        ReliefMaker.pictured(files));
  }

  /**
   * A part of the map with a coast, the one nearest its middle; the middle if it has none. With
   * textures, a border of a textured territory instead, so they show.
   */
  private static Rectangle previewArea(
      final MapFiles files, final Set<String> water, final Set<String> textured) {
    final Dimension size = files.size();
    final Point middle = new Point(size.width / 2, size.height / 2);
    final List<Polygon> seas =
        files.polygons().entrySet().stream()
            .filter(e -> water.contains(e.getKey()))
            .flatMap(e -> e.getValue().stream())
            .toList();
    final Point at =
        files.polygons().entrySet().stream()
            .filter(
                e ->
                    textured.isEmpty()
                        ? !water.contains(e.getKey())
                        : textured.contains(e.getKey()))
            .flatMap(e -> e.getValue().stream())
            .flatMap(p -> IntStream.range(0, p.npoints).mapToObj(i -> corner(p, i)))
            .filter(
                p ->
                    !textured.isEmpty()
                        || seas.stream().anyMatch(sea -> sea.intersects(p.x - 4, p.y - 4, 8, 8)))
            .min(Comparator.comparingDouble(p -> p.distance(middle)))
            .orElse(middle);
    final int width = Math.min(PREVIEW.width, size.width);
    final int height = Math.min(PREVIEW.height, size.height);
    return new Rectangle(
        Math.clamp(at.x - width / 2, 0, size.width - width),
        Math.clamp(at.y - height / 2, 0, size.height - height),
        width,
        height);
  }

  private static Point corner(final Polygon polygon, final int index) {
    return new Point(polygon.xpoints[index], polygon.ypoints[index]);
  }

  /** The map's picture in the area, over a land color where its tiles are see-through. */
  private static BufferedImage pictureOf(final MapFiles files, final Rectangle area) {
    final BufferedImage picture =
        new BufferedImage(area.width, area.height, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = picture.createGraphics();
    g.setColor(new Color(205, 190, 150));
    g.fillRect(0, 0, area.width, area.height);
    g.translate(-area.x, -area.y);
    if (files.picture().isPresent()) {
      g.drawImage(files.picture().get(), 0, 0, null);
    } else {
      final int tile = MapFiles.tileSize();
      for (int column = area.x / tile; column * tile < area.x + area.width; column++) {
        for (int row = area.y / tile; row * tile < area.y + area.height; row++) {
          final int x = column * tile;
          final int y = row * tile;
          files
              .tile(column, row)
              .flatMap(MapLookEditor::read)
              .ifPresent(t -> g.drawImage(t, x, y, null));
        }
      }
    }
    g.dispose();
    return picture;
  }

  static Optional<BufferedImage> read(final Path file) {
    try {
      return Optional.ofNullable(ImageIO.read(file.toFile()));
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  private static BufferedImage copy(final BufferedImage image) {
    final BufferedImage copy =
        new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
    copy.setData(image.getRaster());
    return copy;
  }

  private void showNoRelief(final Path file, final String why) {
    Dialogs.warn(
        page,
        "Could not load the relief",
        "Could not take " + file.getFileName() + " as the relief.\n" + why);
  }
}

