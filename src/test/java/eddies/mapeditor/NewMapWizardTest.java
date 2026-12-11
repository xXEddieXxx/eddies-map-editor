package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.JTextField;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The new-map wizard's steps, as a panel without its dialog. */
final class NewMapWizardTest {
  @TempDir Path maps;

  private NewMapWizard givenWizard() {
    return new NewMapWizard(maps, made -> {});
  }

  @DisplayName("Next waits for a name")
  @Test
  void waitsForName() {
    final NewMapWizard wizard = givenWizard();
    final boolean enabledWithoutName = wizard.next.isEnabled();

    wizard.name.setText("Pacific 1942");
    final boolean enabledWithName = wizard.next.isEnabled();
    wizard.name.setText("   ");

    assertThat(enabledWithoutName).as("no name yet, no Next").isFalse();
    assertThat(enabledWithName).as("with a name, Next").isTrue();
    assertThat(wizard.next.isEnabled()).as("only blanks are no name").isFalse();
    assertThat(wizard.nameError.hasProblem()).as("blank is not an error to show").isFalse();
  }

  @DisplayName("A name taken in the folder shows below the field and stops Next")
  @Test
  void showsTakenName() throws IOException {
    Files.createDirectory(maps.resolve("pacific_1942"));
    final NewMapWizard wizard = givenWizard();

    wizard.name.setText("Pacific 1942");

    assertThat(wizard.nameError.hasProblem()).as("the name is taken").isTrue();
    assertThat(wizard.nameError.getText())
        .as("says why, under the field")
        .contains("pacific_1942");
    assertThat(wizard.next.isEnabled()).as("no Next with a taken name").isFalse();
  }

  @DisplayName("The picture step offers Skip and waits for a picture before Next")
  @Test
  void offersSkipWithoutPicture() {
    final NewMapWizard wizard = givenWizard();
    wizard.name.setText("Island");

    wizard.next.doClick();

    assertThat(wizard.skip.isVisible()).as("no picture yet, Skip").isTrue();
    assertThat(wizard.next.isEnabled()).as("Next only with a picture").isFalse();
  }

  @DisplayName("The nations step starts with three real nations, which the map gets")
  @Test
  void startsWithNations() throws Exception {
    final NewMapWizard wizard = givenWizard();
    wizard.name.setText("Island");

    final MapProject made = wizard.making().call().project();

    assertThat(wizard.nations.getText().lines())
        .as("typed text, not an example in grey that the count below does not count")
        .containsExactly("Germans", "Russians", "British");
    assertThat(MapXml.nations(made.game()))
        .as("what the step shows is what the map gets")
        .containsExactly("Germans", "Russians", "British");
  }

  @DisplayName("The picture step says what was found and shows the outlines over the preview")
  @Test
  void showsWhatWasFound() {
    // given
    final BufferedImage picture = MapPictureTest.givenPicture();
    final MapPicture.DetectedMap found = MapPicture.detect(picture);

    // when
    final String line = NewMapWizard.foundLine(found);
    final BufferedImage preview = NewMapWizard.smaller(picture, found);

    // then
    assertThat(line).as("before Create").isEqualTo("Found 4 territories and 1 sea zone");
    assertThat(countOf(preview, MapCanvas.MARKED))
        .as("the outlines drawn over the picture, which has no such color")
        .isGreaterThan(200);
    assertThat(NewMapWizard.foundLine(MapPicture.detect(blank())))
        .as("a picture without lines says why nothing was found")
        .startsWith("No borders found");
  }

  private static BufferedImage blank() {
    final BufferedImage image = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
    final Graphics2D g = image.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 200, 100);
    g.dispose();
    return image;
  }

  private static long countOf(final BufferedImage image, final Color color) {
    long count = 0;
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        // smoothed lines are blended with the picture: near the color counts
        final Color pixel = new Color(image.getRGB(x, y));
        if (Math.abs(pixel.getRed() - color.getRed())
                + Math.abs(pixel.getGreen() - color.getGreen())
                + Math.abs(pixel.getBlue() - color.getBlue())
            < 90) {
          count++;
        }
      }
    }
    return count;
  }

  /** A picture as the wizard's background read hands it on, with what it found. */
  private static NewMapWizard.ReadPicture givenRead(
      final BufferedImage picture, final MapPicture.DetectedMap found) {
    return new NewMapWizard.ReadPicture(picture, found, NewMapWizard.smaller(picture, found));
  }

  @DisplayName("Of two pictures being read, the one chosen last counts, also when read first")
  @Test
  void olderReadFinishingLastIsDropped() throws Exception {
    // given: a big picture chosen, then a small one, whose read ends first
    final NewMapWizard wizard = givenWizard();
    wizard.name.setText("Island");
    final BufferedImage chosenLast = MapPictureTest.givenPicture();
    final int first = wizard.startRead("big.png");
    final int second = wizard.startRead("small.png");

    // when
    wizard.finishRead(second, "small.png", givenRead(chosenLast, MapPicture.detect(chosenLast)));
    wizard.finishRead(first, "big.png", givenRead(blank(), MapPicture.detect(blank())));
    final MapProject made = wizard.making().call().project();

    // then
    assertThat(MapXml.territories(made.game()))
        .as("the picture chosen last, not the one whose read ended last")
        .hasSize(5);
    assertThat(wizard.next.isEnabled()).as("no longer waiting").isTrue();
  }

  @DisplayName("Remove while a picture is read leaves the wizard without one")
  @Test
  void removeCancelsTheRead() throws Exception {
    // given
    final NewMapWizard wizard = givenWizard();
    wizard.name.setText("Island");
    final BufferedImage picture = MapPictureTest.givenPicture();
    final int read = wizard.startRead("map.png");

    // when
    wizard.removePicture();
    wizard.finishRead(read, "map.png", givenRead(picture, MapPicture.detect(picture)));
    final MapProject made = wizard.making().call().project();

    // then
    assertThat(made.getFiles().picture()).as("the picture does not come back").isEmpty();
    assertThat(MapXml.territories(made.game())).as("nor its territories").isEmpty();
  }

  @DisplayName("Create takes what the picture step found, without searching the picture again")
  @Test
  void createReusesWhatWasFound() throws Exception {
    // given: what was found differs from what a second search would find, to tell them apart
    final NewMapWizard wizard = givenWizard();
    wizard.name.setText("Island");
    final BufferedImage picture = MapPictureTest.givenPicture();
    final MapPicture.DetectedMap all = MapPicture.detect(picture);
    final MapPicture.DetectedMap found =
        new MapPicture.DetectedMap(all.size(), all.territories().subList(0, 1), List.of());

    // when
    wizard.finishRead(wizard.startRead("map.png"), "map.png", givenRead(picture, found));
    final MapProject made = wizard.making().call().project();

    // then
    assertThat(MapXml.territories(made.game()))
        .as("the territories of what was found and shown")
        .containsExactly(found.territories().getFirst().name());
  }

  /** Draw a map's wizard, named, on its start step. */
  private NewMapWizard givenDrawWizard() {
    final NewMapWizard wizard = NewMapWizard.toDraw(maps, made -> {});
    wizard.name.setText("Sketch");
    wizard.next.doClick();
    return wizard;
  }

  @DisplayName("Draw a map's blank sheet makes a map of the size typed, all sea, no territories")
  @Test
  void blankSheet() throws Exception {
    // given
    final NewMapWizard wizard = givenDrawWizard();
    wizard.sheetWidth.setText("800");
    wizard.sheetHeight.setText("500");

    // when
    final MapProject made = wizard.making().call().project();

    // then
    assertThat(wizard.skip.isVisible())
        .as("the blank sheet is the way without a picture")
        .isFalse();
    assertThat(made.getFiles().picture().map(p -> p.getWidth() + "x" + p.getHeight()))
        .as("a picture of that size, held to draw into")
        .contains("800x500");
    assertThat(new Color(made.getFiles().picture().orElseThrow().getRGB(400, 250)))
        .as("all sea")
        .isEqualTo(MapCanvas.SEA);
    assertThat(MapXml.territories(made.game())).as("no territories yet").isEmpty();
    assertThat(wizard.next.getText())
        .as("the start is the last step: nations come later, in Nations")
        .isEqualTo("Create map");
    assertThat(MapXml.nations(made.game())).as("no nations yet").isEmpty();
  }

  @DisplayName("Base map: the sheet fits the area's shape, and Create brings all its countries")
  @Test
  void baseMap() throws Exception {
    // given
    final NewMapWizard wizard = givenDrawWizard();
    wizard.countries.join();
    wizard.sheetWidth.setText("800");

    // when
    wizard.baseMap.doClick();
    final String europeHeight = wizard.sheetHeight.getText();
    wizard.useArea(GeoData.Preset.WORLD);
    final String worldHeight = wizard.sheetHeight.getText();
    wizard.useArea(GeoData.Preset.EUROPE);
    final MapProject.NewMap made = wizard.making().call();

    // then
    assertThat(Integer.parseInt(europeHeight))
        .as("Europe in Mercator nearly square")
        .isBetween(700, 900);
    assertThat(Integer.parseInt(worldHeight)).as("the world wide and low").isBetween(400, 600);
    assertThat(wizard.next.isEnabled()).as("Create may run").isTrue();
    assertThat(wizard.baseMapLine.getText())
        .as("says what comes")
        .contains("countries with their land, borders and names")
        .contains("Done makes them territories");
    assertThat(made.project().getFiles().picture().map(p -> p.getWidth() + "x" + p.getHeight()))
        .as("a sheet of the size proposed")
        .contains("800x" + europeHeight);
    assertThat(made.baseMap().orElseThrow().countries())
        .extracting(GeoData.Country::name)
        .as("all of Europe's countries, for Draw")
        .contains("France", "Germany")
        .doesNotContain("Brazil");
    assertThat(made.baseMap().orElseThrow().parts())
        .as("land and the countries as territories")
        .containsExactlyInAnyOrder(GeoData.Part.LAND, GeoData.Part.TERRITORIES);
  }

  @DisplayName("Base map: countries that did not read say so and keep Create off")
  @Test
  void baseMapCountriesNotRead() throws Exception {
    // given a read of the countries that failed
    final NewMapWizard wizard = givenDrawWizard();
    wizard.countries =
        java.util.concurrent.CompletableFuture.failedFuture(new OutOfMemoryError("Java heap space"));

    // when
    javax.swing.SwingUtilities.invokeAndWait(wizard.baseMap::doClick);
    javax.swing.SwingUtilities.invokeAndWait(() -> {});

    // then
    assertThat(wizard.baseMapLine.getText())
        .as("said why, not reading forever")
        .contains("The built-in countries did not read: Java heap space");
    assertThat(wizard.next.isEnabled()).as("no Create without countries").isFalse();
  }

  @DisplayName("Base map: countries read late change nothing once another start is chosen")
  @Test
  void lateCountriesLeaveOtherStart() throws Exception {
    // given Base map chosen while the countries are still read, then Blank sheet
    final NewMapWizard wizard = givenDrawWizard();
    final java.util.concurrent.CompletableFuture<List<GeoData.Country>> reading =
        new java.util.concurrent.CompletableFuture<>();
    wizard.countries = reading;
    javax.swing.SwingUtilities.invokeAndWait(
        () -> {
          wizard.baseMap.doClick();
          wizard.blank.doClick();
          wizard.sheetHeight.setText("1000");
        });

    // when
    reading.complete(GeoData.builtIn());
    javax.swing.SwingUtilities.invokeAndWait(() -> {});
    javax.swing.SwingUtilities.invokeAndWait(() -> {});

    // then
    assertThat(wizard.sheetHeight.getText()).as("the blank sheet's size kept").isEqualTo("1000");
  }

  @DisplayName("A sheet's size is checked as typed: out of range says why and stops Next")
  @Test
  void checksSheetSize() {
    // given
    final NewMapWizard wizard = givenDrawWizard();
    final boolean nextWithDefault = wizard.next.isEnabled();

    // when
    wizard.sheetWidth.setText("50");

    // then
    assertThat(nextWithDefault).as("the size it starts with is fine").isTrue();
    assertThat(wizard.next.isEnabled()).as("no Next with a sheet too narrow").isFalse();
    assertThat(wizard.widthError.getText()).as("says the range").contains("200 to 40000");
  }

  @DisplayName("A sheet's area is checked against the memory as typed: too big says what is missing")
  @Test
  void checksSheetAgainstMemory() {
    // given Java with 1.1 GB free, then with 16 GB
    final NewMapWizard small = givenDrawWizard();
    small.freeMemory = () -> 1_100_000_000L;
    final NewMapWizard big = givenDrawWizard();
    big.freeMemory = () -> 16_000_000_000L;

    // when a sheet of 16000 x 8000, about the size of real big maps
    for (final NewMapWizard wizard : List.of(small, big)) {
      wizard.sheetWidth.setText("16000");
      wizard.sheetHeight.setText("8000");
    }

    // then
    assertThat(small.next.isEnabled()).as("1.1 GB: too big to draw on").isFalse();
    assertThat(small.heightError.getText())
        .as("says what it needs and what Java has")
        .contains(
            "Too big for the memory: needs about 5.4 GB, Java has 1.1 GB free",
            "give the editor more memory");
    assertThat(big.next.isEnabled()).as("16 GB: over 7000 px a side is fine").isTrue();
    assertThat(big.heightError.isVisible()).as("no problem told").isFalse();
  }

  @DisplayName("A sheet no bigger than 7000 x 7000 is made whatever Java says is free, with a warning")
  @Test
  void smallSheetNeedsNoMemoryCheck() {
    // given Java that says nothing is free
    final NewMapWizard wizard = givenDrawWizard();
    wizard.freeMemory = () -> 0L;

    // when
    wizard.sheetWidth.setText("7000");
    wizard.sheetHeight.setText("7000");

    // then
    assertThat(wizard.next.isEnabled()).as("as before memory was asked").isTrue();
    assertThat(wizard.sheetNote.getText())
        .as("warned that Done may lack the memory")
        .contains("Done may run short of memory", "Java has 0.0 GB free");
  }

  @DisplayName("A picture too big for the memory is refused by its size, before it is decoded")
  @Test
  void refusesPictureTooBigForMemory() throws IOException {
    // given a PNG whose head says 8000 x 7000, 56 million pixels, and Java with nothing free
    final Path png = givenPngHead(8000, 7000);
    final NewMapWizard wizard = givenDrawWizard();
    wizard.fromPicture.doClick();
    wizard.freeMemory = () -> 0L;

    // when
    wizard.readPicture(png);

    // then
    assertThat(wizard.status.getText())
        .as("says the memory it needs and has")
        .contains("Too big for the memory: needs about 2.5 GB, Java has 0.0 GB free");
    assertThat(wizard.next.isEnabled()).as("no picture: no Create").isFalse();
  }

  /** Only a PNG's head: its size, which is all a picture reader reads for it. */
  private Path givenPngHead(final int width, final int height) throws IOException {
    final java.nio.ByteBuffer ihdr = java.nio.ByteBuffer.allocate(17);
    ihdr.put("IHDR".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
    ihdr.putInt(width).putInt(height).put((byte) 8).put((byte) 2).put((byte) 0).put((byte) 0);
    ihdr.put((byte) 0);
    final java.util.zip.CRC32 crc = new java.util.zip.CRC32();
    crc.update(ihdr.array());
    final java.nio.ByteBuffer file = java.nio.ByteBuffer.allocate(8 + 4 + 17 + 4);
    file.put(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 0x1a, 10});
    file.putInt(13).put(ihdr.array()).putInt((int) crc.getValue());
    final Path png = maps.resolve("big.png");
    Files.write(png, file.array());
    return png;
  }

  @DisplayName(
      "Draw a map's grid draws the cells' lines and names A1, A2… for Done, no territories yet;"
          + " squares with 8 neighbours are not offered")
  @Test
  void gridOfLinesAndNames() throws Exception {
    // given
    final NewMapWizard wizard = givenDrawWizard();
    wizard.sheetWidth.setText("400");
    wizard.sheetHeight.setText("200");
    wizard.grid.doClick();
    wizard.gridChoice.setCellWidth(100);

    // when
    final MapProject made = wizard.making().call().project();

    // then
    final java.awt.image.BufferedImage picture = made.getFiles().picture().orElseThrow();
    assertThat(made.getFiles().nameHints())
        .as("4 columns of 2 rows, on land")
        .allMatch(h -> h.surface() == MapPicture.Surface.LAND, "land")
        .extracting(MapFiles.NameHint::name)
        .containsExactly("A1", "A2", "A3", "A4", "B1", "B2", "B3", "B4");
    assertThat(MapXml.territories(made.game())).as("no territories before Done").isEmpty();
    assertThat(
            java.util.stream.IntStream.rangeClosed(98, 101)
                .anyMatch(x -> picture.getRGB(x, 50) != MapCanvas.LAND.getRGB()))
        .as("the borders drawn into the picture")
        .isTrue();
    assertThat(picture.getRGB(50, 50)).as("land inside").isEqualTo(MapCanvas.LAND.getRGB());
    assertThat(made.hasUnsavedChanges()).as("saved").isFalse();
    assertThat(wizard.gridChoice.patterns.keySet())
        .as("no squares with 8 neighbours: lines give a square 4")
        .doesNotContain(TerritoryGrid.Pattern.SQUARES_DIAGONAL);
  }

  @DisplayName("On a blank sheet a closed line makes two territories, both ticked to take")
  @Test
  void blankSheetTakesDrawnBorders() throws Exception {
    // given
    final NewMapWizard wizard = givenDrawWizard();
    wizard.sheetWidth.setText("600");
    wizard.sheetHeight.setText("400");
    final MapProject made = wizard.making().call().project();

    // when
    made.drawBorder(
        new MapProject.BorderLine(
            List.of(
                new Point(200, 100),
                new Point(400, 100),
                new Point(400, 300),
                new Point(200, 300),
                new Point(200, 100)),
            3,
            Color.BLACK));
    final MapFiles drawn = made.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), made.drawnRegion().orElseThrow());

    final MapProject.RedrawChoices taken =
        RedrawDialog.content(made, drawn, redrawn).choices().get();

    // then
    assertThat(redrawn.added()).as("the area inside the line and the sea around it").hasSize(2);
    assertThat(taken.added())
        .as("on a map without territories yet every new area starts taken")
        .hasSize(2);
  }

  @DisplayName("On a map without territories Make territories names every area in reading order")
  @Test
  void firstMakeTerritoriesNamesAreas() throws Exception {
    // given three islands, one with Draw's name Gondor, and two sea zones drawn on a blank sheet
    final MapProject made = givenSheetWithIslandsAndSeaZones();
    final MapFiles drawn = made.getFiles();
    final MapFiles.Redrawn redrawn =
        drawn.withBordersFrom(drawn.picture().orElseThrow(), made.drawnRegion().orElseThrow());

    // when
    final RedrawDialog.Content content = RedrawDialog.content(made, drawn, redrawn);
    final Map<Point, String> first = namesAt(content.choices().get());
    textFields(content.root()).stream()
        .filter(f -> f.getText().equals(first.get(new Point(300, 330))))
        .findFirst()
        .orElseThrow()
        .setText("Mare Nostrum");
    textFields(content.root()).stream()
        .filter(f -> "Sea zones are named".equals(f.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow()
        .setText("Ocean");
    final Map<Point, String> renamed = namesAt(content.choices().get());

    // then
    assertThat(first)
        .as("land numbered top left to bottom right, Draw's name kept; sea zones numbered alike")
        .containsEntry(new Point(100, 100), "Territory 1")
        .containsEntry(new Point(500, 100), "Gondor")
        .containsEntry(new Point(100, 300), "Territory 2")
        .containsEntry(new Point(300, 70), "Sea Zone 1")
        .containsEntry(new Point(300, 330), "Sea Zone 2");
    assertThat(renamed)
        .as("the prefix renames the numbered sea zones, not one typed over")
        .containsEntry(new Point(300, 70), "Ocean 1")
        .containsEntry(new Point(300, 330), "Mare Nostrum")
        .containsEntry(new Point(100, 100), "Territory 1");
    assertThat(content.problem().get()).as("every name free").isEmpty();
  }

  @DisplayName("A sea zone prefix no name may hold, eg typed as far as \"Sea (\", is refused")
  @Test
  void refusedPrefixDoesNotHang() throws Exception {
    // given
    final MapProject made = givenSheetWithIslandsAndSeaZones();
    final MapFiles drawn = made.getFiles();
    final RedrawDialog.Content content =
        RedrawDialog.content(
            made,
            drawn,
            drawn.withBordersFrom(
                drawn.picture().orElseThrow(), made.drawnRegion().orElseThrow()));

    // when
    textFields(content.root()).stream()
        .filter(f -> "Sea zones are named".equals(f.getAccessibleContext().getAccessibleName()))
        .findFirst()
        .orElseThrow()
        .setText("Sea (");

    // then
    assertThat(namesAt(content.choices().get()))
        .as("numbered all the same")
        .containsEntry(new Point(300, 70), "Sea ( 1");
    assertThat(content.problem().get()).as("told").isPresent();
  }

  private MapProject givenSheetWithIslandsAndSeaZones() throws Exception {
    final NewMapWizard wizard = givenDrawWizard();
    wizard.sheetWidth.setText("600");
    wizard.sheetHeight.setText("400");
    final MapProject made = wizard.making().call().project();
    final MapPicture.LineStyle coast = new MapPicture.LineStyle(2, Color.BLACK);
    for (final Point island : List.of(new Point(100, 100), new Point(500, 100), new Point(100, 300))) {
      made.paintSurface(
          List.of(new Point(island.x - 5, island.y), new Point(island.x + 5, island.y)),
          60,
          MapPicture.Surface.LAND,
          coast);
    }
    made.editFiles(
        f ->
            f.withNameHints(
                List.of(
                    new MapFiles.NameHint(
                        "Gondor", new Point(500, 100), MapPicture.Surface.LAND))));
    for (final int top : List.of(20, 280)) {
      made.drawBorder(
          new MapProject.BorderLine(
              List.of(
                  new Point(250, top),
                  new Point(350, top),
                  new Point(350, top + 100),
                  new Point(250, top + 100),
                  new Point(250, top)),
              3,
              Color.BLACK));
    }
    return made;
  }

  /** Each name taken by the point it holds, of the points the test looks at. */
  private static Map<Point, String> namesAt(final MapProject.RedrawChoices choices) {
    final Map<Point, String> names = new HashMap<>();
    for (final Point at :
        List.of(
            new Point(100, 100),
            new Point(500, 100),
            new Point(100, 300),
            new Point(300, 70),
            new Point(300, 330))) {
      // the smallest outline around the point, as the sea around an island holds it too
      choices.added().values().stream()
          .flatMap(a -> a.outlines().stream().filter(o -> o.contains(at)).map(o -> Map.entry(a, o)))
          .min(
              Comparator.comparingDouble(
                  e -> e.getValue().getBounds().getWidth() * e.getValue().getBounds().getHeight()))
          .ifPresent(e -> names.put(at, e.getKey().name()));
    }
    return names;
  }

  private static List<JTextField> textFields(final Component in) {
    final List<JTextField> found = new ArrayList<>();
    if (in instanceof JTextField field) {
      found.add(field);
    }
    if (in instanceof Container container) {
      for (final Component child : container.getComponents()) {
        found.addAll(textFields(child));
      }
    }
    return found;
  }
}
