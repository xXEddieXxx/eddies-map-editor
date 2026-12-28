package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import games.strategy.triplea.ui.mapdata.MapData;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.map.data.elements.Game;

final class MapLookTest {
  @TempDir Path folder;

  @DisplayName("A ticked box sets its map.properties entry as one step, saved in the file")
  @Test
  void checkBoxSetsProperty() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);

    checkBox(look.page(), "Sea zone names").doClick();
    project.save();

    assertThat(savedProperties(project).getProperty("map.showSeaZoneNames"))
        .as("written to map.properties")
        .isEqualTo("true");
    project.undo();
    assertThat(project.getFiles().properties().getProperty("map.showSeaZoneNames"))
        .as("one undo takes it back")
        .isNull();
  }

  @DisplayName("On the map has the color of land without owner, as map.properties gives it")
  @Test
  void landWithoutOwnerHasItsColor() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    project.setMapProperty("color.Neutral", "112233");

    // when
    final MapLookEditor look = new MapLookEditor(project);

    // then
    assertThat(inner(fieldOf(look.page(), "Land without owner"), JLabel.class).getIcon())
        .as("a swatch to change it")
        .isNotNull();
    assertThat(
            components((Container) fieldOf(look.page(), "Land without owner"))
                .filter(JLabel.class::isInstance)
                .map(c -> ((JLabel) c).getText()))
        .as("the map's color for Neutral")
        .contains("#112233");
  }

  @DisplayName("Use the picture's size writes it into map.properties as one step; the problem goes")
  @Test
  void usesThePicturesSize() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    project.setMapProperty(MapFiles.HEIGHT, "12500");
    final MapLookEditor look = new MapLookEditor(project);

    // when
    button(look.page(), JButton.class, "Use the picture's size").doClick();

    // then
    assertThat(project.getFiles().sizeInProperties())
        .as("the held picture's 400 × 300")
        .contains(new Dimension(400, 300));
    assertThat(MapChecks.sizeApart(project.getFiles())).as("nothing apart any more").isEmpty();
    assertThat(components(look.page()).filter(JButton.class::isInstance).map(JButton.class::cast))
        .as("nothing left to fix: the button is gone")
        .noneMatch(b -> "Use the picture's size".equals(b.getText()));
    project.undo();
    assertThat(project.getFiles().sizeInProperties())
        .as("one undo brings the size map.properties gave back")
        .contains(new Dimension(400, 12500));
  }

  @DisplayName("The names not drawn show under Territory names; Show all removes the key, one step")
  @Test
  void showsAllNames() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    project.setMapProperty(MapFiles.HIDDEN_NAMES, "Territory 1,Unit List");
    final MapLookEditor look = new MapLookEditor(project);

    button(look.page(), JButton.class, "Show all").doClick();

    assertThat(project.getFiles().properties().containsKey(MapFiles.HIDDEN_NAMES))
        .as("no name is hidden, and no empty key stays")
        .isFalse();
    assertThat(components(look.page()).filter(JButton.class::isInstance).map(JButton.class::cast))
        .as("nothing left to show: the line is gone")
        .noneMatch(b -> "Show all".equals(b.getText()));
    project.undo();
    assertThat(project.getFiles().listed(MapFiles.HIDDEN_NAMES))
        .as("one undo hides both again")
        .containsExactly("Territory 1", "Unit List");
  }

  @DisplayName("A changed setting changes its line of map.properties only; comments, order stay")
  @Test
  void savesMapPropertiesKeyByKey() throws Exception {
    // given: a map.properties as map makers write it, with comments, odd spacing and old keys
    final MapProject made = givenSavedMapWithRed();
    final Path file = made.getFolder().orElseThrow().resolve("map.properties");
    final String byHand =
        "# My map, by me\r\n"
            + "\r\n"
            + "color.Red = FF0000\r\n"
            + "   units.scale=1\r\n"
            + "#map.mapBlends=false   forces the switch off\r\n"
            + "map.mapBlends=true\r\n"
            + "dont_draw_units=factory\r\n"
            + "odd key\\ of mine : kept   \r\n"
            + Files.readString(file, StandardCharsets.ISO_8859_1)
                .lines()
                .filter(MapLookTest::isOfTheMap)
                .collect(Collectors.joining("\r\n"))
            + "\r\n";
    Files.writeString(file, byHand, StandardCharsets.ISO_8859_1);
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());

    // when: one setting changed, one list emptied, one key new
    project.setMapProperty("units.scale", "0.75");
    project.editFiles(f -> f.withoutListed(MapFiles.UNDRAWN_UNITS, "factory"));
    project.setMapProperty("map.showSeaZoneNames", "true");
    project.save();

    // then
    assertThat(Files.readString(file, StandardCharsets.ISO_8859_1))
        .as("the changed line, the removed key's line gone, the new key at the end; all else as"
            + " written, byte for byte")
        .isEqualTo(
            byHand
                    .replace("   units.scale=1\r\n", "units.scale=0.75\r\n")
                    .replace("dont_draw_units=factory\r\n", "")
                + "map.showSeaZoneNames=true\r\n");
    assertThat(savedProperties(project).getProperty("map.mapBlends"))
        .as("a key the editor has no control for stays")
        .isEqualTo("true");
  }

  @DisplayName(
      "PU look has a row per value the territories give; the other pictures by what they are")
  @Test
  void listsThePicturesOfTheMap() throws Exception {
    // given two territories worth 3 and one worth 1, and a picture for 3 PUs in the map
    final MapProject project = givenSavedMapWithRed();
    final List<String> territories = MapXml.territories(project.game());
    project.edit(
        game ->
            MapXml.withProduction(
                MapXml.withProduction(
                    MapXml.withProduction(game, territories.get(0), 3), territories.get(1), 3),
                territories.get(2),
                1));
    PuPictures.write(project.getFolder().orElseThrow(), PuPictures.Style.FIRST, List.of(3));

    // when
    final MapLookEditor look = new MapLookEditor(project);
    final List<String> choosers =
        components(look.page())
            .filter(JButton.class::isInstance)
            .map(c -> c.getAccessibleContext().getAccessibleName())
            .filter(name -> name != null && name.startsWith("Choose the picture of "))
            .map(name -> name.substring("Choose the picture of ".length()))
            .toList();

    // then
    assertThat(choosers)
        .as("each value once, smallest first, then the markers and the dice by what they are")
        .startsWith("1 PU", "3 PUs", "Victory city", "Blockade zone")
        .contains("Mouse pointer", "1, thrown", "6, a hit", "6, ignored");
    assertThat(tile(look, "3 PUs").getToolTipText())
        .as("3 PUs shows the map's picture")
        .startsWith("3 PUs: the map's picture, PUs/3.png");
    assertThat(tile(look, "1 PU").getToolTipText())
        .as("1 PU that the game draws its own")
        .startsWith("1 PU: the game's own");
    assertThat(
            components(look.page())
                .filter(JButton.class::isInstance)
                .map(c -> c.getAccessibleContext().getAccessibleName()))
        .as("a maker for the PUs, the dice and the names")
        .contains("Make pictures…", "Make dice…", "Make for all…");
    assertThat(
            Stream.of(tile(look, "Warning sign").getComponentPopupMenu().getSubElements())
                .map(item -> ((AbstractButton) item).getText()))
        .as("a marker's tile asks: a picture of one's own, or a simple one made here")
        .containsExactly("Choose a picture…", "Make a simple one…");
    assertThat(tile(look, "1 PU").getComponentPopupMenu())
        .as("a PU value has no maker of its own: its tile chooses at once")
        .isNull();
  }

  private static JButton tile(final MapLookEditor look, final String what) {
    return components(look.page())
        .filter(JButton.class::isInstance)
        .map(JButton.class::cast)
        .filter(
            b ->
                ("Choose the picture of " + what)
                    .equals(b.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No tile of " + what));
  }

  @DisplayName("Dice of twelve sides stand six to a block, so all stay inside their card")
  @Test
  void manyDiceSidesWrap() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    project.edit(game -> GameRulesXml.withDiceSides(game, 12));

    // when
    final MapLookEditor look = new MapLookEditor(project);
    final JButton first = tile(look, "1, thrown");
    final JButton seventh = tile(look, "7, thrown");
    final JButton last = tile(look, "12, ignored");
    final GridBagLayout table = (GridBagLayout) first.getParent().getLayout();

    // then
    assertThat(table.getConstraints(seventh).gridx)
        .as("the seventh side starts a new block, under the first")
        .isEqualTo(table.getConstraints(first).gridx);
    assertThat(table.getConstraints(seventh).gridy)
        .as("below the first block's three lines")
        .isGreaterThan(table.getConstraints(first).gridy + 2);
    assertThat(table.getConstraints(last).gridx).as("six to a block").isEqualTo(6);
  }

  @DisplayName("A made picture is written as the file the game looks for, the one before kept")
  @Test
  void writesMadePictures() throws Exception {
    // given a map with a pointer of its own, and names of which two cannot be files of the folder
    final Path map = givenSavedMapWithRed().getFolder().orElseThrow();
    final Path pointer = Files.createDirectories(map.resolve("misc")).resolve("cursor.gif");
    Files.writeString(pointer, "the old pointer");
    final List<MapLookEditor.Slot> names =
        MapLookEditor.nameSlots(
            map.resolve("territoryNames"),
            List.of("Western Rome", "Up", "No"),
            List.of("Western_Rome.png", "../../Up.png", "sub/No.png"));

    // when
    MapLookEditor.write(names, slot -> MarkerPictures.name(slot.what(), Color.BLACK, 14));
    MapLookEditor.write(
        List.of(new MapLookEditor.Slot("Mouse pointer", pointer)),
        slot -> MarkerPictures.sign(MarkerPictures.Sign.ARROW, Color.WHITE, 32));

    // then
    assertThat(names.stream().map(MapLookEditor.Slot::what))
        .as("a name that leads out of the folder or into another has no picture")
        .containsExactly("Western Rome");
    assertThat(ImageIO.read(map.resolve("territoryNames/Western_Rome.png").toFile()))
        .as("the name's picture, where the game looks for it")
        .isNotNull();
    assertThat(Files.readAllBytes(pointer)).as("written as a gif").startsWith('G', 'I', 'F');
    assertThat(MapFolder.backupOf(pointer))
        .as("the first version kept")
        .hasContent("the old pointer");
  }

  @DisplayName(
      "Name pictures the game does not draw are told: no names, then no sea zone names, each with"
          + " the button that turns them on")
  @Test
  void tellsNamePicturesTheGameDoesNotDraw() throws Exception {
    // given a map whose game draws no names, open in Map look
    final MapProject project = givenSavedMapWithRed();
    assertThat(MapXml.seaZones(project.game())).as("the map has sea zones").isNotEmpty();
    project.setMapProperty(MapData.PROPERTY_MAP_SHOWTERRITORYNAMES, "false");
    final MapLookEditor look = new MapLookEditor(project);
    assertThat(notShown(look)).as("no name pictures, nothing to tell").isEmpty();

    // when a picture is made for every name, land and sea
    MapLookEditor.write(
        MapLookEditor.nameSlots(
            project.getFolder().orElseThrow().resolve("territoryNames"),
            MapXml.territories(project.game()),
            MapFolder.picturesFor("territoryNames", project.game())),
        slot -> MarkerPictures.name(slot.what(), Color.BLACK, 14));
    project.showAgain();

    // then
    assertThat(notShown(look))
        .as("the game draws a name's picture only where it draws names")
        .containsExactly("Not shown: the game draws no names.");

    // when
    button(look.page(), JButton.class, "Draw names").doClick();

    // then
    assertThat(checkBox(look.page(), "Territory names").isSelected())
        .as("the button turns Territory names on")
        .isTrue();
    assertThat(notShown(look))
        .as("the land's show now; the game draws no sea zone names unless told")
        .containsExactly("Not shown at sea: the game draws no names there.");

    // when
    button(look.page(), JButton.class, "Draw them").doClick();

    // then
    assertThat(project.getFiles().properties())
        .as("both written as the game reads them")
        .containsEntry(MapData.PROPERTY_MAP_SHOWTERRITORYNAMES, "true")
        .containsEntry(MapData.PROPERTY_MAP_SHOWSEAZONENAMES, "true");
    assertThat(notShown(look)).as("all of them show").isEmpty();

    // when the names are turned off under On the map
    checkBox(look.page(), "Territory names").doClick();

    // then
    assertThat(notShown(look))
        .as("told at once, in the form as it stands")
        .containsExactly("Not shown: the game draws no names.");
  }

  @DisplayName(
      "Only name pictures the game leaves out are told: one on land needs no sea zone names, a"
          + " file with the name's spaces counts, and one on a hidden name is told")
  @Test
  void tellsOnlyNamePicturesLeftOut() throws Exception {
    // given a map whose game draws names, with a picture for one land territory, its file
    // named with the name's space as older maps do
    final MapProject project = givenSavedMapWithRed();
    final Set<String> sea = MapXml.seaZones(project.game());
    final List<String> territories = MapXml.territories(project.game());
    final String land =
        territories.stream()
            .filter(territory -> !sea.contains(territory) && territory.contains(" "))
            .findFirst()
            .orElseThrow();
    final Path names =
        Files.createDirectories(project.getFolder().orElseThrow().resolve("territoryNames"));
    ImageIO.write(
        MarkerPictures.name(land, Color.BLACK, 14), "png", names.resolve(land + ".png").toFile());

    // when
    final MapLookEditor look = new MapLookEditor(project);

    // then
    assertThat(labelsIn(look.page()))
        .as("the game takes the file with the space too")
        .contains("1 of " + territories.size() + " have one");
    assertThat(notShown(look))
        .as("names are drawn, and no sea zone has a picture that would need its names")
        .isEmpty();

    // when the territory's name is hidden
    project.setMapProperty(MapFiles.HIDDEN_NAMES, land);

    // then
    assertThat(notShown(look))
        .as("the game draws no name there, so no picture")
        .containsExactly("Not shown on 1 of them: no name is drawn there.");

    // when
    checkBox(look.page(), "Territory names").doClick();

    // then
    assertThat(notShown(look))
        .as("no names at all says it for every picture")
        .containsExactly("Not shown: the game draws no names.");
  }

  /** The notes on name pictures the game does not draw, as far as they show; without the mark. */
  private static List<String> notShown(final MapLookEditor look) {
    return components(look.page())
        .filter(JLabel.class::isInstance)
        .filter(label -> label.isVisible() && label.getParent().isVisible())
        .map(label -> ((JLabel) label).getText())
        .filter(text -> text != null && text.contains("Not shown"))
        .map(text -> text.substring(text.indexOf("Not shown")))
        .toList();
  }

  @DisplayName("The map shows a PU picture made anew at once, not the one it read before")
  @Test
  void mapShowsANewPuPicture() throws Exception {
    // given every territory worth 3, the map's picture for 3 PUs all red, and the map painted
    final MapProject project = givenSavedMapWithRed();
    project.edit(
        game -> {
          Game worth = game;
          for (final String territory : MapXml.territories(game)) {
            worth = MapXml.withProduction(worth, territory, 3);
          }
          return worth;
        });
    final Path map = project.getFolder().orElseThrow();
    PuPictures.write(
        map, new PuPictures.Style(PuPictures.Kind.BOX, Color.RED, Color.RED, 28), List.of(3));
    final List<Long> blue = new ArrayList<>();

    // when the picture is made anew, all blue
    SwingUtilities.invokeAndWait(
        () -> {
          final MapCanvas canvas = new MapCanvas(project);
          canvas.setSize(400, 300);
          canvas.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
          canvas.showPlaces(MapCanvas.ShownPlaces.NONE.with(MapFiles.Marker.VALUE));
          blue.add(pixelsOf(canvas, Color.BLUE));
          try {
            PuPictures.write(
                map,
                new PuPictures.Style(PuPictures.Kind.BOX, Color.BLUE, Color.BLUE, 28),
                List.of(3));
          } catch (final IOException e) {
            throw new UncheckedIOException(e);
          }
          project.showAgain();
          blue.add(pixelsOf(canvas, Color.BLUE));
        });

    // then
    assertThat(blue.get(0)).as("the red picture first").isZero();
    assertThat(blue.get(1)).as("then the blue one, without opening the map again").isPositive();
  }

  private static long pixelsOf(final MapCanvas canvas, final Color color) {
    final BufferedImage shown = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = shown.createGraphics();
    canvas.paint(g);
    g.dispose();
    return IntStream.range(0, 400 * 300)
        .filter(i -> shown.getRGB(i % 400, i / 400) == color.getRGB())
        .count();
  }

  /** The saved map opened with this text as its map.properties, the map's size kept. */
  private MapProject givenMapWithProperties(final String byHand) throws Exception {
    final MapProject made = givenSavedMapWithRed();
    Files.writeString(givenFile(made), givenSize(made) + byHand, StandardCharsets.ISO_8859_1);
    return MapProject.open(made.getXmlFile().orElseThrow());
  }

  private static Path givenFile(final MapProject project) {
    return project.getFolder().orElseThrow().resolve("map.properties");
  }

  private static String givenSize(final MapProject project) throws Exception {
    return Files.readString(givenFile(project), StandardCharsets.ISO_8859_1)
            .lines()
            .filter(MapLookTest::isOfTheMap)
            .collect(Collectors.joining("\n"))
        + "\n";
  }

  // the lines a file written by hand keeps of the new map's: its size, and the color of land
  // without owner, which the editor wrote when the map was made
  private static boolean isOfTheMap(final String line) {
    return line.startsWith("map.width")
        || line.startsWith("map.height")
        || line.startsWith("color.Neutral");
  }

  @DisplayName("A new map's first save writes every entry of its map.properties")
  @Test
  void firstSaveWritesAllProperties() throws Exception {
    final MapProject project = givenSavedMapWithRed();

    assertThat(savedProperties(project))
        .as("the file reads as the map holds it")
        .isEqualTo(project.getFiles().properties())
        .containsKey("color.Red");
  }

  @DisplayName("A key changed by hand in the file since opening stays; one changed here wins")
  @Test
  void keepsHandChangesOfOtherKeys() throws Exception {
    // given: opened, then units.scale and map.showComments changed in the file by hand
    final MapProject project = givenMapWithProperties("units.scale=1\nmap.showComments=true\n");
    final String size = givenSize(project);
    Files.writeString(
        givenFile(project),
        size + "# by hand\nunits.scale=2\nmap.showComments=false\nmine=1\n",
        StandardCharsets.ISO_8859_1);

    // when: the editor changes one of the two
    project.setMapProperty("map.showComments", "true");
    project.setMapProperty("map.showComments", "maybe");
    project.save();

    // then
    assertThat(Files.readString(givenFile(project), StandardCharsets.ISO_8859_1))
        .as("the scale and the key set by hand stay; the key changed here has the editor's value")
        .isEqualTo(size + "# by hand\nunits.scale=2\nmap.showComments=maybe\nmine=1\n");
  }

  @DisplayName("A key with blanks and letters beyond ASCII is written as the game reads it")
  @Test
  void writesOddKeys() throws Exception {
    final MapProject project = givenMapWithProperties("units.scale=1\n");

    project.setMapProperty("relief.texture.Sea Zone 1", "Open sea");
    project.setMapProperty("relief.texture.S\u00fcd: See", "W\u00e4lder \u4e2d");
    project.save();

    assertThat(savedProperties(project))
        .as("read back by Properties, key and value whole")
        .containsEntry("relief.texture.Sea Zone 1", "Open sea")
        .containsEntry("relief.texture.S\u00fcd: See", "W\u00e4lder \u4e2d")
        .containsEntry("units.scale", "1");
    assertThat(Files.readString(givenFile(project), StandardCharsets.ISO_8859_1))
        .as("the lines there stay, the new ones follow")
        .startsWith(givenSize(project) + "units.scale=1\n")
        .contains("relief.texture.Sea\\ Zone\\ 1=Open sea\n");
  }

  @DisplayName("Of a key given twice the last is changed; a continued line stays until changed")
  @Test
  void writesRepeatedAndContinuedKeys() throws Exception {
    final String byHand =
        "units.scale=1\nunits.scale=2\ndont_draw_units=factory,\\\n    bunker\n# end\n";
    final MapProject project = givenMapWithProperties(byHand);
    final String size = givenSize(project);

    project.setMapProperty("units.scale", "3");
    project.save();
    final String scaled = Files.readString(givenFile(project), StandardCharsets.ISO_8859_1);
    project.editFiles(f -> f.withoutListed(MapFiles.UNDRAWN_UNITS, "factory"));
    project.save();

    assertThat(project.getFiles().listed(MapFiles.UNDRAWN_UNITS))
        .as("the continued line read as the game reads it, before its change")
        .containsExactly("bunker");
    assertThat(scaled)
        .as("the entry the game reads, the last, changed; the continued line byte for byte")
        .isEqualTo(size + byHand.replace("units.scale=2", "units.scale=3"));
    assertThat(Files.readString(givenFile(project), StandardCharsets.ISO_8859_1))
        .as("changed, the continued entry is one line")
        .isEqualTo(
            size + "units.scale=1\nunits.scale=3\ndont_draw_units=bunker\n# end\n");
  }

  @DisplayName("Create relief starts with the map's look, else with the first one")
  @Test
  void reliefOptionsStartWithLook() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    final MapFiles without = project.getFiles();
    final MapFiles with =
        without.withProperty(ReliefMaker.Look.KEY, "70,texture,band=12,cover=100");
    final List<MapLookEditor.ReliefOptions> options = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          options.add(new MapLookEditor.ReliefOptions(with, Set.of()));
          options.add(new MapLookEditor.ReliefOptions(without, Set.of()));
        });

    // then
    assertThat(options.get(0).strength.getValue()).as("its strength").isEqualTo(70);
    assertThat(options.get(0).touches())
        .as("waves off, texture on")
        .containsExactly(ReliefMaker.Touch.TEXTURE);
    assertThat(options.get(0).look())
        .as("its band and cover, so Create relief makes it as before")
        .isEqualTo(new ReliefMaker.Look(70, Set.of(ReliefMaker.Touch.TEXTURE), 12, 100));
    assertThat(options.get(1).look()).as("no look: the first").isEqualTo(ReliefMaker.Look.FIRST);
  }

  @DisplayName("Create relief's border line: its width and color start with the look and are taken")
  @Test
  void reliefOptionsHaveBorderLine() throws Exception {
    // given
    final MapFiles files =
        givenSavedMapWithRed()
            .getFiles()
            .withProperty(ReliefMaker.Look.KEY, "50,waves,border=3,bordercolor=8a1c1c");
    final List<ReliefMaker.Look> looks = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapLookEditor.ReliefOptions options =
              new MapLookEditor.ReliefOptions(files, Set.of());
          looks.add(options.look());
          options.setBorderColor(new Color(0x1C, 0x8A, 0x1C));
          looks.add(options.look());
        });

    // then
    assertThat(looks.get(0).text())
        .as("as the relief was made")
        .isEqualTo("50,waves,border=3,bordercolor=8a1c1c");
    assertThat(looks.get(1).text())
        .as("the color chosen")
        .isEqualTo("50,waves,border=3,bordercolor=1c8a1c");
  }

  @DisplayName("Change the relief… opens Create relief with outlines, nothing without")
  @Test
  void showReliefOpensCreateRelief() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the dialog needs a screen");
    // given a map with outlines and a blank sheet without
    final MapLookEditor withOutlines = new MapLookEditor(givenSavedMapWithRed());
    final MapLookEditor blank = new MapLookEditor(givenBlankSheet());

    // when
    SwingUtilities.invokeAndWait(() -> blank.show(MapLookEditor.RELIEF));
    final boolean blankAsks = awaitCreateRelief(5);
    SwingUtilities.invokeAndWait(() -> withOutlines.show(MapLookEditor.RELIEF));
    final boolean asks = awaitCreateRelief(50);

    // then
    assertThat(blankAsks).as("no outlines, no relief to make").isFalse();
    assertThat(asks).as("Create relief opens once the page shows").isTrue();
  }

  @DisplayName("Create relief while a relief is being made opens no second one")
  @Test
  void createReliefWhileMaking() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the dialog needs a screen");
    // given a relief being made
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);
    project.setMakingRelief(true);

    // when: a dialog would be modal, so the call is not waited for
    SwingUtilities.invokeLater(look::createRelief);
    final boolean asks = awaitCreateRelief(10);

    // then
    assertThat(asks).as("no second relief asked for").isFalse();
  }

  // whether Create relief shows within so many tenths of a second; closed if it does
  private static boolean awaitCreateRelief(final int tenths) throws Exception {
    for (int i = 0; i < tenths; i++) {
      Thread.sleep(100);
      final AtomicBoolean shown = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () ->
              Stream.of(Window.getWindows())
                  .filter(JDialog.class::isInstance)
                  .map(JDialog.class::cast)
                  .filter(d -> d.isVisible() && "Create relief".equals(d.getTitle()))
                  .forEach(
                      d -> {
                        shown.set(true);
                        d.dispose();
                      }));
      if (shown.get()) {
        return true;
      }
    }
    return false;
  }

  private MapProject givenBlankSheet() throws Exception {
    final Dimension size = new Dimension(300, 200);
    return MapProject.newMap(
            "Blank",
            new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB),
            new MapPicture.DetectedMap(size, List.of(), List.of()),
            List.of("Red"),
            folder.resolve("blank"))
        .project();
  }

  @DisplayName(
      "The small map made anew, also from Home: the picture with its relief shrunk from the"
          + " tiles, no owners' colors, the one that was there kept as a backup")
  @Test
  void smallMapMadeAnewFromTiles() throws Exception {
    // given a saved map with a relief, Territory 1 owned by Red, opened again: only tiles, its
    // picture over the limit held to draw into, and a small map drawn by hand
    final MapProject made = givenSavedMapWithRed();
    made.edit(game -> MapXml.withOwner(game, "Territory 1", "Red"));
    final BufferedImage relief = new BufferedImage(400, 300, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = relief.createGraphics();
    g.setColor(Color.MAGENTA);
    g.fillRect(120, 20, 40, 40);
    g.dispose();
    made.setRelief(relief);
    made.save();
    final long usual = MapFiles.setUndoPictureLimit(1000);
    try {
      final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
      project.holdPicture(project.getFiles().tilesPictureToDrawInto().orElseThrow());
      final Path smallMap = project.getFolder().orElseThrow().resolve("smallMap.png");
      Files.writeString(smallMap, "drawn by hand");
      final MapLookEditor[] look = new MapLookEditor[1];

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            look[0] = new MapLookEditor(project);
            look[0].show(MapLookEditor.SMALL_MAP);
          });
      for (int i = 0; i < 200 && Files.size(smallMap) < 100; i++) {
        Thread.sleep(50);
      }
      final BufferedImage small = ImageIO.read(smallMap.toFile());

      // then
      assertThat(project.getFiles().relief()).as("the relief only in tiles").isEmpty();
      assertThat(small.getWidth()).as("the small map's width").isEqualTo(250);
      assertThat(new Color(small.getRGB(187, 163)))
          .as("the picture's sea")
          .isEqualTo(new Color(60, 110, 200));
      assertThat(new Color(small.getRGB(87, 25)))
          .as("the relief's square over the picture")
          .isEqualTo(Color.MAGENTA);
      assertThat(new Color(small.getRGB(12, 56)))
          .as("the land as the picture has it: the game fills in the owners' colors itself")
          .isEqualTo(new Color(230, 180, 180));
      assertThat(MapFolder.backupOf(smallMap))
          .as("the one drawn by hand is kept")
          .hasContent("drawn by hand");
    } finally {
      MapFiles.setUndoPictureLimit(usual);
    }
  }

  private MapProject givenSavedMapWithRed() throws Exception {
    return MapProject.newMap(
            "Island Wars", MapPictureTest.givenPicture(), List.of("Red"), folder.resolve("maps"))
        .project();
  }

  private static JCheckBox checkBox(final Container in, final String label) {
    return components(in)
        .filter(JCheckBox.class::isInstance)
        .map(JCheckBox.class::cast)
        .filter(box -> box.getText().equals(label))
        .findFirst()
        .orElseThrow();
  }

  private static Stream<Component> components(final Container in) {
    return Stream.of(in.getComponents())
        .flatMap(
            c ->
                c instanceof Container inner
                    ? Stream.concat(Stream.of(c), components(inner))
                    : Stream.of(c));
  }

  private static Properties savedProperties(final MapProject project) throws Exception {
    final Properties saved = new Properties();
    try (InputStream in =
        Files.newInputStream(project.getFolder().orElseThrow().resolve("map.properties"))) {
      saved.load(in);
    }
    return saved;
  }

  @DisplayName("Painted textures wait for a relief: a save alone shows the game nothing new")
  @Test
  void texturesWaitForARelief() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    final String territory = project.getFiles().polygons().keySet().iterator().next();
    final Dimension size = project.getFiles().size();

    // when
    final boolean before = project.hasTexturesNotInRelief();
    project.editFiles(files -> files.withTexture(territory, Optional.of("Forest")));
    final boolean painted = project.hasTexturesNotInRelief();
    project.setRelief(new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB));
    final boolean withRelief = project.hasTexturesNotInRelief();

    // then
    assertThat(before).as("nothing painted yet").isFalse();
    assertThat(painted).as("a texture painted, the relief still the old one").isTrue();
    assertThat(withRelief).as("a relief made since: the save writes it").isFalse();
  }

  @DisplayName("A save of new picture tiles without new relief tiles leaves the relief behind")
  @Test
  void pictureTilesLeaveTheReliefBehind() throws Exception {
    // given
    final MapProject project = givenSavedMapWithReliefTiles();
    final Path folder = project.getFolder().orElseThrow();
    final List<Path> tile = List.of(folder.resolve("baseTiles").resolve("0_0.png"));
    final List<Path> both =
        List.of(tile.getFirst(), folder.resolve("reliefTiles").resolve("0_0.png"));

    // when
    final boolean pictureOnly = project.leftReliefBehind(tile);
    final boolean reliefWritten = project.leftReliefBehind(both);
    final boolean noTiles = project.leftReliefBehind(List.of(folder.resolve("map.properties")));
    project.editFiles(files -> files.withProperty(MapData.PROPERTY_MAP_HASRELIEF, "false"));
    final boolean reliefOff = project.leftReliefBehind(tile);

    // then
    assertThat(pictureOnly).as("the relief still shows the old borders").isTrue();
    assertThat(reliefWritten).as("a new relief was saved with the picture").isFalse();
    assertThat(noTiles).as("the picture did not change").isFalse();
    assertThat(reliefOff).as("the game does not draw the relief").isFalse();
  }

  @DisplayName("A map without relief has none to leave behind")
  @Test
  void noReliefNoneLeftBehind() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    final Path folder = project.getFolder().orElseThrow();

    // when
    final boolean left =
        project.leftReliefBehind(List.of(folder.resolve("baseTiles").resolve("0_0.png")));

    // then
    assertThat(left).as("no reliefTiles folder").isFalse();
  }

  @DisplayName("Only a relief Create relief made is made anew; another stays as it is")
  @Test
  void reliefWithoutLookStays() throws Exception {
    // given
    final MapProject project = givenSavedMapWithRed();
    final Dimension size = project.getFiles().size();
    final BufferedImage relief =
        new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);

    // when
    final boolean none = project.getFiles().reliefStaysAsItIs();
    project.setRelief(relief);
    final boolean fromFile = project.getFiles().reliefStaysAsItIs();
    project.setRelief(relief, new ReliefMaker.Look(50, Set.of(ReliefMaker.Touch.WAVES)));
    final boolean madeHere = project.getFiles().reliefStaysAsItIs();

    // then
    assertThat(none).as("no relief to leave behind").isFalse();
    assertThat(fromFile).as("no Look kept, so not made anew").isTrue();
    assertThat(madeHere).as("made anew where borders were drawn").isFalse();
  }

  private MapProject givenSavedMapWithReliefTiles() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    Files.createDirectories(project.getFolder().orElseThrow().resolve("reliefTiles"));
    return project;
  }

  @DisplayName("A relief picture is cut into relief tiles on saving; tiles before keep a .bak")
  @Test
  void reliefIsCutIntoTiles() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final Path tiles = project.getFolder().orElseThrow().resolve("reliefTiles");
    Files.createDirectories(tiles);
    Files.writeString(tiles.resolve("9_9.png"), "an old tile");
    final Dimension size = project.getFiles().size();

    project.setRelief(new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB));
    project.save();

    assertThat(project.hasUnsavedRelief()).as("saved, so no longer to be written").isFalse();
    assertThat(project.getFiles().reliefTile(0, 0)).as("the map shows its tile").isPresent();
    assertThat(project.getFiles().showsRelief()).as("shown unless told not to").isTrue();
    project.setMapProperty("map.hasRelief", "false");
    assertThat(project.getFiles().showsRelief()).as("hidden when switched off").isFalse();
    assertThat(tiles.resolve("0_0.png")).as("the first tile written").exists();
    assertThat(tiles.resolve("9_9.png")).as("a tile beyond the relief removed").doesNotExist();
    assertThat(MapFolder.backupOf(tiles.resolve("9_9.png"))).as("its first version kept").hasContent("an old tile");
  }

  @DisplayName("A new relief on a map told not to show one is shown, in the same step")
  @Test
  void newReliefIsShown() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    project.setMapProperty("map.hasRelief", "false");
    final Dimension size = project.getFiles().size();

    project.setRelief(new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB));

    assertThat(project.getFiles().showsRelief()).as("switched on with the relief").isTrue();
    project.undo();
    assertThat(project.getFiles().relief()).as("one undo takes the relief back").isEmpty();
    assertThat(project.getFiles().showsRelief()).as("and hides it again").isFalse();
  }

  @DisplayName("Each field of the further sections sets its map.properties entry as one step")
  @Test
  void furtherFieldsSetProperties() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);
    final List<Change> changes =
        List.of(
            new Change("Comment markers", null, "map.showComments", "false"),
            new Change("Each nation's own convoy flags", null, "map.useNation_convoyFlags", "true"),
            new Change(
                "Names from their place's top left", null, "map.drawNamesFromTopLeft", "true"),
            new Change("With a title", null, "screenshot.title.enabled", "false"),
            new Change("Facing the other way", null, "units.transform.flip.Red", "true"),
            new Change("Number left", 20, "units.counter.offset.width", "20"),
            new Change("Number down", 30, "units.counter.offset.height", "30"),
            new Change("Brightness", -20, "units.transform.brightness.Red", "-20"),
            new Change("Strength in %", 30, "map.mapBlendAlpha", "0.3"),
            new Change("Territory colors in %", 80, "smallMap.territory.saturation", "0.8"),
            new Change("Unit dots", 6, "smallMap.unit.size", "6"),
            new Change("Inside the frame, cover in %", 25, "smallMap.viewer.fillAlpha", "0.25"),
            new Change("Pointer: point left", 5, "map.cursor.hotspot.x", "5"),
            new Change("Pointer: point down", 7, "map.cursor.hotspot.y", "7"),
            new Change("Mode", "OVERLAY", "map.mapBlendMode", "OVERLAY"));

    for (final Change change : changes) {
      change.make(look.page());
      assertThat(project.getFiles().properties().getProperty(change.key()))
          .as("%s sets %s", change.label(), change.key())
          .isEqualTo(change.written());
      project.undo();
      assertThat(project.getFiles().properties().getProperty(change.key()))
          .as("one undo takes %s back", change.key())
          .isNull();
    }
  }

  /** A field's change: a check box clicked, or a number or choice set. */
  private record Change(String label, Object value, String key, String written) {
    void make(final Container in) {
      if (value == null) {
        checkBox(in, label).doClick();
        return;
      }
      final Component field = fieldOf(in, label);
      if (value instanceof Integer) {
        inner(field, JSpinner.class).setValue(value);
      } else {
        inner(field, JComboBox.class).setSelectedItem(value);
      }
    }
  }

  private static Component fieldOf(final Container in, final String label) {
    return components(in)
        .filter(JLabel.class::isInstance)
        .map(JLabel.class::cast)
        .filter(l -> label.equals(l.getText()) && l.getLabelFor() != null)
        .map(JLabel::getLabelFor)
        .findFirst()
        .orElseThrow(() -> new AssertionError("No field " + label));
  }

  private static <T> T inner(final Component field, final Class<T> kind) {
    return Stream.concat(
            Stream.of(field),
            field instanceof Container c ? components(c) : Stream.<Component>empty())
        .filter(kind::isInstance)
        .map(kind::cast)
        .findFirst()
        .orElseThrow();
  }

  @DisplayName("The title of the map picture is written with its place and size, all or none")
  @Test
  void titlePlaceIsWrittenWhole() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);

    inner(fieldOf(look.page(), "Title left"), JSpinner.class).setValue(40);

    final Properties properties = project.getFiles().properties();
    assertThat(List.of("screenshot.title.x", "screenshot.title.y", "screenshot.title.font.size"))
        .as("the game reads them only all three, else takes 15 for each")
        .map(properties::getProperty)
        .containsExactly("40", "15", "15");
    project.undo();
    assertThat(project.getFiles().properties().getProperty("screenshot.title.y"))
        .as("one undo takes all three back")
        .isNull();
  }

  @DisplayName("A color is written as the game reads it, six hex digits; what is none is not read")
  @Test
  void colorsAsTheGameReadsThem() {
    final Color color = new Color(0x12, 0xAB, 0xEF);

    final String written = MapLookEditor.hex(color);

    assertThat(written).as("six digits, no #").isEqualTo("12ABEF");
    assertThat(MapLookEditor.colorOf(written)).as("read back").contains(color);
    assertThat(MapLookEditor.colorOf(" #12abef ")).as("read, to be written as above").contains(color);
    assertThat(MapLookEditor.colorOf("1AE")).as("the short form").contains(new Color(0x11AAEE));
    assertThat(MapLookEditor.colorOf("sky blue")).as("no color").isEmpty();
  }

  @DisplayName("A scrolling choice writes both directions as one step")
  @Test
  void scrollingIsOneStep() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);

    button(look.page(), JRadioButton.class, "Neither").doClick();

    final Properties properties = project.getFiles().properties();
    assertThat(List.of("map.scrollWrapX", "map.scrollWrapY"))
        .as("neither direction scrolls around")
        .map(properties::getProperty)
        .containsExactly("false", "false");
    project.undo();
    assertThat(project.getFiles().properties().getProperty("map.scrollWrapX"))
        .as("one undo takes both back")
        .isNull();
  }

  @DisplayName("The four scrolling choices sit in one grid, two by two")
  @Test
  void scrollingInOneGrid() throws Exception {
    final MapLookEditor look = new MapLookEditor(givenSavedMapWithRed());

    final Container grid =
        button(look.page(), JRadioButton.class, "Around left and right").getParent();

    assertThat(grid.getLayout()).as("one layout for all four").isInstanceOf(GridLayout.class);
    assertThat(Stream.of(grid.getComponents()).map(c -> ((JRadioButton) c).getText()))
        .as("in reading order")
        .containsExactly("Around left and right", "Around top and bottom", "Both", "Neither");
  }

  private static <T extends AbstractButton> T button(
      final Container in, final Class<T> kind, final String text) {
    return components(in)
        .filter(kind::isInstance)
        .map(kind::cast)
        .filter(b -> b.getText().equals(text))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No button " + text));
  }

  @DisplayName("The unit size shows as a percent and is written as the game's scale")
  @Test
  @SuppressWarnings("unchecked")
  void unitSizeAsPercent() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);
    final JComboBox<String> size = inner(fieldOf(look.page(), "Size"), JComboBox.class);

    size.setSelectedItem("0.875");

    final JLabel shown =
        (JLabel)
            size.getRenderer()
                .getListCellRendererComponent(new JList<>(), "0.875", 0, false, false);
    assertThat(shown.getText()).as("a maker reads a percent").isEqualTo("88 %");
    assertThat(project.getFiles().properties().getProperty("units.scale"))
        .as("the game reads the scale")
        .isEqualTo("0.875");
  }

  @DisplayName("Unticking a nation's tint writes no tint; ticking writes nothing yet")
  @Test
  void tintIsTickedOff() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    project.setMapProperty("units.transform.color.Red", "FF0000");
    final MapLookEditor look = new MapLookEditor(project);
    final JCheckBox tint = checkBox(look.page(), "Tint the pictures");

    tint.doClick();
    final String unticked = project.getFiles().properties().getProperty("units.transform.color.Red");
    tint.doClick();

    assertThat(unticked).as("no tint, as the game reads it").isNullOrEmpty();
    assertThat(project.getFiles().properties().getProperty("units.transform.color.Red"))
        .as("ticked again, nothing is written until a colour is chosen")
        .isNullOrEmpty();
  }

  @DisplayName("A nation without a tint shows None, not a grey colour it does not have; with one,"
      + " its colour")
  @Test
  void noTintSaysNone() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor look = new MapLookEditor(project);
    final List<String> without = labelsIn(fieldOf(look.page(), "Tint"));

    project.setMapProperty("units.transform.color.Red", "FF0000");
    final List<String> with = labelsIn(fieldOf(look.page(), "Tint"));

    assertThat(without).as("no tint is set").contains("None").doesNotContain("#808080");
    assertThat(with).as("the tint the map sets").contains("#FF0000").doesNotContain("None");
  }

  private static List<String> labelsIn(final Component field) {
    return components((Container) field)
        .filter(JLabel.class::isInstance)
        .filter(Component::isVisible)
        .map(c -> ((JLabel) c).getText())
        .toList();
  }

  @DisplayName("The page uses the whole width, its cards side by side as many as fit, the intro"
      + " left to the window")
  @Test
  void pageUsesTheWholeWidth() {
    final MapLookEditor look = new MapLookEditor(MapProject.newEmpty());
    final Container page = (Container) look.page();

    final List<Integer> wide = cardColumnsAt(page, 1600);
    final List<Integer> narrow = cardColumnsAt(page, 600);

    assertThat(wide).as("three cards side by side in a wide window").hasSize(3);
    assertThat(wide.getLast()).as("the last of them reaches the right side").isGreaterThan(1000);
    assertThat(narrow).as("one below another in a narrow one").hasSize(1);
    assertThat(components(page).filter(JLabel.class::isInstance)
            .map(c -> ((JLabel) c).getText()))
        .as("the window already shows the tool's intro")
        .noneMatch(t -> t != null && t.startsWith("How the game draws your map"));
  }

  /** Where the cards of the page's first group start, from the left, at this width. */
  private static List<Integer> cardColumnsAt(final Container page, final int width) {
    page.setSize(width, 900);
    // more than once: each level takes its width from the one above, and the form's width
    // decides how many columns its cards get
    for (int i = 0; i < 4; i++) {
      Stream.concat(Stream.of(page), components(page)).forEach(Component::doLayout);
    }
    final Container cards =
        components(page)
            .filter(Container.class::isInstance)
            .map(Container.class::cast)
            .filter(c -> c.getLayout() != null)
            .filter(c -> "Cards".equals(c.getLayout().getClass().getSimpleName()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("No cards"));
    return Stream.of(cards.getComponents()).map(Component::getX).distinct().sorted().toList();
  }

  @DisplayName("Without outlines the relief buttons are off, say why and lead to Territories")
  @Test
  void reliefNeedsOutlines() {
    final MapProject project = MapProject.newEmpty();
    final AtomicBoolean wentToTerritories = new AtomicBoolean();
    final MapLookEditor look = new MapLookEditor(project, () -> wentToTerritories.set(true));

    button(look.page(), JButton.class, "Go to Territories").doClick();

    assertThat(button(look.page(), JButton.class, "Create relief…").isEnabled())
        .as("a relief is made from the outlines")
        .isFalse();
    assertThat(button(look.page(), JButton.class, "Load picture…").isEnabled())
        .as("a loaded relief is cut along them too")
        .isFalse();
    assertThat(components(look.page()).filter(JLabel.class::isInstance).map(JLabel.class::cast))
        .as("the reason is shown, not only a disabled button")
        .anyMatch(
            l -> String.valueOf(l.getText()).contains("Needs the territories' outlines first."));
    assertThat(wentToTerritories).as("the link leads to Territories").isTrue();
  }

  @DisplayName("Show the relief is off and unticked while the map has no relief, writing nothing")
  @Test
  void showReliefNeedsRelief() throws Exception {
    final MapProject project = givenSavedMapWithRed();

    final JCheckBox without = checkBox(new MapLookEditor(project).page(), "Show the relief");
    Files.createDirectories(project.getFolder().orElseThrow().resolve("reliefTiles"));
    final JCheckBox with = checkBox(new MapLookEditor(project).page(), "Show the relief");

    assertThat(without.isSelected()).as("nothing is shown").isFalse();
    assertThat(without.isEnabled()).as("nothing to switch on").isFalse();
    assertThat(project.canUndo()).as("the file's setting stays").isFalse();
    assertThat(with.isSelected() && with.isEnabled()).as("with relief tiles, as set").isTrue();
  }

  @DisplayName("Size and Stack up to share one field column")
  @Test
  void unitFieldsInOneColumn() throws Exception {
    final MapLookEditor look = new MapLookEditor(givenSavedMapWithRed());
    final Container page = (Container) look.page();
    page.setSize(1200, 900);
    layOut(page);

    final Component size = inner(fieldOf(page, "Size"), JComboBox.class);
    final Component stack = fieldOf(page, "Stack up to");

    assertThat(SwingUtilities.convertPoint(stack.getParent(), stack.getLocation(), page).x)
        .as("the spinner starts where the combo does")
        .isEqualTo(SwingUtilities.convertPoint(size.getParent(), size.getLocation(), page).x);
  }

  private static void layOut(final Component component) {
    component.doLayout();
    if (component instanceof Container container) {
      for (final Component inner : container.getComponents()) {
        layOut(inner);
      }
    }
  }

  @DisplayName("Stack up to, Blending, the small map and the four cards of pictures have a \"?\"")
  @Test
  void helpButtonsOnlyWhereNeeded() throws Exception {
    final MapLookEditor look = new MapLookEditor(givenSavedMapWithRed());

    final long helps =
        components(look.page())
            .filter(JButton.class::isInstance)
            .map(JButton.class::cast)
            .filter(b -> b.getText().equals("?"))
            .count();

    assertThat(helps).as("the other explanations are tool tips").isEqualTo(7);
  }

  @DisplayName("The relief section leads to the texture brushes, and Create relief counts them")
  @Test
  void reliefLeadsToTextures() throws Exception {
    // given a map with one textured territory
    final MapProject project = givenSavedMapWithRed();
    project.editFiles(files -> files.withTexture("Territory 1", Optional.of("Forest")));
    final List<String> opened = new ArrayList<>();
    final MapLookEditor look =
        new MapLookEditor(project, () -> opened.add("outlines"), () -> opened.add("textures"));

    // when
    components(look.page())
        .filter(JButton.class::isInstance)
        .map(JButton.class::cast)
        .filter(b -> "Territories ›".equals(b.getText()))
        .findFirst()
        .orElseThrow(() -> new AssertionError("No link to Territories"))
        .doClick();
    final MapLookEditor.ReliefOptions options =
        new MapLookEditor.ReliefOptions(project.getFiles(), Set.of());

    // then
    assertThat(opened).as("the link opens Territories' texture brush").containsExactly("textures");
    assertThat(labelsIn(look.page()))
        .as("the line before the link")
        .contains("Textures for the relief are painted in");
    assertThat(String.join(" ", labelsIn(options.form)))
        .as("the dialog says the painted textures are in, and how many territories have one")
        .contains("Textures painted in Territories are included: 1 territory has one.");
  }

  @DisplayName("The relief's strength shows its value as the slider moves")
  @Test
  void reliefStrengthShowsValue() throws Exception {
    final MapProject project = givenSavedMapWithRed();
    final MapLookEditor.ReliefOptions options =
        new MapLookEditor.ReliefOptions(project.getFiles(), Set.of());

    options.strength.setValue(70);

    assertThat(components(options.form).filter(JLabel.class::isInstance).map(JLabel.class::cast))
        .as("the value right of the slider, between its ends")
        .extracting(JLabel::getText)
        .contains("Light", "Strong", "70 %");
  }
}
