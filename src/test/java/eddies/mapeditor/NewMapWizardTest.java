package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.AWTEvent;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.JDialog;
import javax.swing.JTextField;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import com.formdev.flatlaf.FlatLightLaf;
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

    // when
    wizard.baseMap.doClick();
    final double europeShape = shapeOf(wizard);
    wizard.useArea(GeoData.Preset.WORLD);
    final double worldShape = shapeOf(wizard);
    wizard.useArea(GeoData.Preset.EUROPE);
    final String europeSize = wizard.sheetWidth.getText() + "x" + wizard.sheetHeight.getText();
    final MapProject.NewMap made = wizard.making().call();

    // then
    assertThat(europeShape).as("Europe in Mercator nearly square").isBetween(0.85, 1.15);
    assertThat(worldShape).as("the world wide and low").isBetween(1.4, 2.1);
    assertThat(wizard.next.isEnabled()).as("Create may run").isTrue();
    assertThat(wizard.baseMapLine.getText())
        .as("says what comes")
        .contains("countries with their land, borders and names")
        .contains("Done makes them territories");
    assertThat(made.project().getFiles().picture().map(p -> p.getWidth() + "x" + p.getHeight()))
        .as("a sheet of the size proposed")
        .contains(europeSize);
    assertThat(made.baseMap().orElseThrow().countries())
        .extracting(GeoData.Country::name)
        .as("all of Europe's countries, for Draw")
        .contains("France", "Germany")
        .doesNotContain("Brazil");
    assertThat(made.baseMap().orElseThrow().parts())
        .as("land and the countries as territories")
        .containsExactlyInAnyOrder(GeoData.Part.LAND, GeoData.Part.TERRITORIES);
  }

  // the sheet's width over its height, as typed
  private static double shapeOf(final NewMapWizard wizard) {
    return Integer.parseInt(wizard.sheetWidth.getText())
        / (double) Integer.parseInt(wizard.sheetHeight.getText());
  }

  @DisplayName(
      "Base map: with the area's shape kept, the default, a side typed sets the other;"
          + " unlocked, it leaves it")
  @Test
  void baseMapKeepsTheAreasShape() {
    // given Europe, its sheet suggested in its shape
    final NewMapWizard wizard = givenDrawWizard();
    wizard.countries.join();
    wizard.baseMap.doClick();
    final double area = shapeOf(wizard);
    final boolean lockedAtFirst = wizard.keepShape.isSelected();

    // when
    wizard.sheetWidth.setText("3000");
    final double afterWidth = shapeOf(wizard);
    final String heightAfterWidth = wizard.sheetHeight.getText();
    wizard.sheetHeight.setText("1000");
    final double afterHeight = shapeOf(wizard);
    wizard.keepShape.doClick();
    wizard.sheetWidth.setText("2000");

    // then
    assertThat(lockedAtFirst).as("on by default for a base map").isTrue();
    assertThat(afterWidth).as("the height follows the width").isCloseTo(area, within(0.05));
    assertThat(Integer.parseInt(heightAfterWidth) % 50).as("rounded to 50 px").isZero();
    assertThat(afterHeight).as("the width follows the height").isCloseTo(area, within(0.05));
    assertThat(wizard.sheetHeight.getText()).as("unlocked: left as typed").isEqualTo("1000");
  }

  @DisplayName("A blank sheet has no shape to keep: no lock, a side typed leaves the other")
  @Test
  void blankSheetHasNoLock() {
    // given
    final NewMapWizard wizard = givenDrawWizard();

    // when
    wizard.sheetWidth.setText("3000");

    // then
    assertThat(wizard.keepShape.isVisible()).as("only for a base map").isFalse();
    assertThat(wizard.sheetHeight.getText()).as("left as it was").isEqualTo("1000");
  }

  @DisplayName(
      "A sheet suggested for n territories: about 200 x 200 px each, in the shape asked, within"
          + " a side's limits and the area allowed whatever the memory")
  @Test
  void suggestsSheetForTerritories() {
    // when
    final Dimension square = NewMapWizard.suggestedSheet(256, 1);
    final Dimension wide = NewMapWizard.suggestedSheet(100, 2);
    final Dimension many = NewMapWizard.suggestedSheet(4596, 2);
    final Dimension one = NewMapWizard.suggestedSheet(1, 1);

    // then
    assertThat(square).as("16 x 16 territories of 200 px").isEqualTo(new Dimension(3200, 3200));
    assertThat(wide).as("the shape kept, rounded down to 50 px").isEqualTo(new Dimension(2800, 1400));
    assertThat((long) many.width * many.height)
        .as("no bigger than a sheet allowed whatever the memory")
        .isLessThanOrEqualTo(MapFiles.HELD_PICTURE_FLOOR);
    assertThat(many.width / (double) many.height).as("still twice as wide").isCloseTo(2, within(0.02));
    assertThat(one).as("at least the least a side may be").isEqualTo(new Dimension(200, 200));
  }

  @DisplayName("Base map: the sheet is suggested for the area's countries and says why")
  @Test
  void baseMapSuggestsSheetForCountries() {
    // given
    final NewMapWizard wizard = givenDrawWizard();
    wizard.countries.join();

    // when
    wizard.baseMap.doClick();
    final int countries = GeoData.in(wizard.countries.join(), GeoData.Preset.EUROPE.extent).size();

    // then
    assertThat(
            Integer.parseInt(wizard.sheetWidth.getText())
                * (long) Integer.parseInt(wizard.sheetHeight.getText()))
        .as("about 200 x 200 px a country")
        .isBetween(countries * 40_000L * 85 / 100, countries * 40_000L);
    assertThat(wizard.sizeHint.isVisible()).as("shown").isTrue();
    assertThat(wizard.sizeHint.getText())
        .as("says where it comes from")
        .contains("Suggested for " + countries + " territories", "200 × 200 px each");
  }

  @DisplayName("Grid: chosen, it keeps its count of cells on a sheet suggested for them, 200 px a cell")
  @Test
  void gridSuggestsSheetForCells() {
    // given 1600 x 1000, where the grid's cells of 80 px give 20 x 13
    final NewMapWizard wizard = givenDrawWizard();

    // when
    wizard.grid.doClick();

    // then
    assertThat(wizard.gridChoice.request().cellWidth()).as("a cell 200 px wide").isEqualTo(200);
    assertThat(wizard.sheetWidth.getText() + "x" + wizard.sheetHeight.getText())
        .as("260 cells of 200 px in the sheet's shape, whole cells a side")
        .isEqualTo("4000x2600");
    assertThat(
            TerritoryGrid.shape(
                    new Dimension(4000, 2600),
                    wizard.gridChoice.request().pattern(),
                    200,
                    GridChoice.MAX_CELLS)
                .cells())
        .as("the count kept")
        .isEqualTo(260);
    assertThat(wizard.sizeHint.getText()).as("says why").contains("Suggested for 260 territories");
  }

  @DisplayName("Grid: chosen again, it keeps the sheet and the cell width typed")
  @Test
  void gridChosenAgainKeepsSheet() {
    // given Grid chosen, then a size and cell width typed
    final NewMapWizard wizard = givenDrawWizard();
    wizard.grid.doClick();
    wizard.sheetWidth.setText("3000");
    wizard.sheetHeight.setText("2000");
    wizard.gridChoice.setCellWidth(120);

    // when
    wizard.grid.doClick();

    // then
    assertThat(wizard.sheetWidth.getText() + "x" + wizard.sheetHeight.getText())
        .as("the size typed, not suggested anew")
        .isEqualTo("3000x2000");
    assertThat(wizard.gridChoice.request().cellWidth()).as("the width typed").isEqualTo(120);
  }

  @DisplayName("Grid: chosen with a size not valid, the hint says nothing of the base map")
  @Test
  void gridWithBadSizeClearsHint() {
    // given a hint left by a suggestion and a width that is not a number
    final NewMapWizard wizard = givenDrawWizard();
    wizard.sizeHint.setText("Suggested for 12 territories");
    wizard.sheetWidth.setText("abc");

    // when
    wizard.grid.doClick();

    // then
    assertThat(wizard.sizeHint.getText().trim()).as("no hint without a size").isEmpty();
  }

  @DisplayName("Base map: countries that did not read say so and keep Create off")
  @Test
  void baseMapCountriesNotRead() throws Exception {
    // given a read of the countries that failed
    final NewMapWizard wizard = givenDrawWizard();
    wizard.countries =
        CompletableFuture.failedFuture(new OutOfMemoryError("Java heap space"));

    // when
    SwingUtilities.invokeAndWait(wizard.baseMap::doClick);
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(() -> {});
    final int events = new CountingQueue().countFor(300);

    // then
    assertThat(wizard.baseMapLine.getText())
        .as("said why, not reading forever")
        .contains("The built-in countries did not read: Java heap space");
    assertThat(wizard.next.isEnabled()).as("no Create without countries").isFalse();
    assertThat(wizard.tryAgain.isVisible()).as("Try again only loads from the net").isFalse();
    assertThat(events).as("Swing idle, not told of the failure again and again").isLessThan(50);
  }

  @DisplayName("Base map: countries read late change nothing once another start is chosen")
  @Test
  void lateCountriesLeaveOtherStart() throws Exception {
    // given Base map chosen while the countries are still read, then Blank sheet
    final NewMapWizard wizard = givenDrawWizard();
    final CompletableFuture<List<GeoData.Country>> reading =
        new CompletableFuture<>();
    wizard.countries = reading;
    SwingUtilities.invokeAndWait(
        () -> {
          wizard.baseMap.doClick();
          wizard.blank.doClick();
          wizard.sheetHeight.setText("1000");
        });

    // when
    reading.complete(GeoData.builtIn());
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(() -> {});

    // then
    assertThat(wizard.sheetHeight.getText()).as("the blank sheet's size kept").isEqualTo("1000");
  }

  /** Base maps kept in the test's folder; the net answers with the text or throws. */
  private BaseMaps givenNet(final Callable<String> answer) {
    return new BaseMaps(
        maps.resolve("Base maps"),
        url -> {
          asked.add(url);
          try {
            return new ByteArrayInputStream(
                answer.call().getBytes(StandardCharsets.UTF_8));
          } catch (final IOException e) {
            throw e;
          } catch (final Exception e) {
            throw new IOException(e);
          }
        },
        1_000_000,
        Duration.ofSeconds(10));
  }

  // the addresses the wizard asked the net for
  private final List<String> asked = new CopyOnWriteArrayList<>();

  /** Draw a map's wizard on Base map, with the built-in countries read and this net. */
  private NewMapWizard givenBaseMapWizard(final BaseMaps net) throws Exception {
    final NewMapWizard wizard = givenDrawWizard();
    wizard.baseMaps = net;
    wizard.countries.join();
    SwingUtilities.invokeAndWait(wizard.baseMap::doClick);
    return wizard;
  }

  /** Until the net's base map came, and Swing was told. */
  private static void awaitLoaded(final NewMapWizard wizard) throws Exception {
    // the wizard is told in a callback of the load, which hands it to Swing
    for (int i = 0;
        i < 500
            && !(wizard.netBorders.isDone() && wizard.netBorders.getNumberOfDependents() == 0);
        i++) {
      Thread.sleep(20);
    }
    assertThat(wizard.netBorders.isDone()).as("loaded or not in 10 s").isTrue();
    SwingUtilities.invokeAndWait(() -> {});
    SwingUtilities.invokeAndWait(() -> {});
  }

  /** Counts the events Swing dispatches while it is pushed, until popped. */
  private static final class CountingQueue extends EventQueue {
    private final AtomicInteger dispatched = new AtomicInteger();

    @Override
    protected void dispatchEvent(final AWTEvent event) {
      dispatched.incrementAndGet();
      super.dispatchEvent(event);
    }

    /** The events dispatched in the time, the queue popped after. */
    int countFor(final long millis) throws InterruptedException {
      Toolkit.getDefaultToolkit().getSystemEventQueue().push(this);
      try {
        Thread.sleep(millis);
        return dispatched.get();
      } finally {
        pop();
      }
    }
  }

  @DisplayName("Base map: the year shows on its own line only while a year in history is chosen")
  @Test
  void baseMapShowsTheYearOnlyForAYear() throws Exception {
    // given
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
    final boolean yearWithToday = wizard.years.getParent().isVisible();

    // when
    SwingUtilities.invokeAndWait(wizard.year::doClick);
    final boolean yearWithAYear = wizard.years.getParent().isVisible();
    awaitLoaded(wizard);
    SwingUtilities.invokeAndWait(wizard.states::doClick);
    // no load left running into the next test
    awaitLoaded(wizard);

    // then
    assertThat(yearWithToday).as("no year with today's countries").isFalse();
    assertThat(yearWithAYear).as("the year with a year in history").isTrue();
    assertThat(wizard.years.getParent().isVisible())
        .as("no year with states and provinces")
        .isFalse();
  }

  @DisplayName("Base map: a year chosen anew keeps Create off until it is loaded, a moment after")
  @Test
  void baseMapWaitsForTheYearChosen() throws Exception {
    // given 1914 loaded
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
    SwingUtilities.invokeAndWait(wizard.year::doClick);
    awaitLoaded(wizard);
    final boolean createWith1914 = wizard.next.isEnabled();

    // when 1500 is chosen
    SwingUtilities.invokeAndWait(() -> wizard.years.setSelectedItem(new BaseMaps.Year("1500")));
    final boolean createInThePause = wizard.next.isEnabled();
    final String lineInThePause = wizard.baseMapLine.getText();
    for (int i = 0; i < 500 && asked.size() < 2; i++) {
      Thread.sleep(20);
    }
    awaitLoaded(wizard);

    // then
    assertThat(createWith1914).as("1914 may be made").isTrue();
    assertThat(createInThePause).as("not 1914's countries while 1500 waits").isFalse();
    assertThat(lineInThePause).as("the countries listed are still 1914's").contains("of 1914");
    assertThat(asked)
        .as("1500 loaded after the pause")
        .last()
        .asString()
        .endsWith("world_1500.geojson");
    assertThat(wizard.next.isEnabled()).as("Create once 1500 is loaded").isTrue();
    assertThat(wizard.baseMapLine.getText()).as("named by its year").contains("of 1500");
  }

  @DisplayName(
      "Base map: an area clicked while a year waits counts the countries of the year listed")
  @Test
  void baseMapAreaInThePauseNamesTheYearListed() throws Exception {
    // given 1914 loaded, then 1500 chosen
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
    SwingUtilities.invokeAndWait(wizard.year::doClick);
    awaitLoaded(wizard);

    // when an area is clicked within the pause
    SwingUtilities.invokeAndWait(
        () -> {
          wizard.years.setSelectedItem(new BaseMaps.Year("1500"));
          wizard.useArea(GeoData.Preset.WORLD);
        });

    // then
    assertThat(wizard.baseMapLine.getText()).as("1914's countries listed").contains("of 1914");
  }

  @DisplayName("Base map: a year chosen just before another start or closing is not loaded")
  @Test
  void baseMapYearNotLoadedForAnotherStart() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the dialog's frame needs a screen");
    // given two wizards, each with a year just chosen, one in a dialog
    final NewMapWizard toBlank = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
    final NewMapWizard toClose = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
    final JDialog dialog = new JDialog();
    SwingUtilities.invokeAndWait(
        () -> {
          dialog.setContentPane(toClose);
          dialog.addNotify();
          toBlank.years.setSelectedItem(new BaseMaps.Year("1500"));
          toClose.years.setSelectedItem(new BaseMaps.Year("1500"));
        });

    // when a blank sheet is chosen, and the dialog closed, within the pause
    SwingUtilities.invokeAndWait(
        () -> {
          toBlank.blank.doClick();
          dialog.dispose();
        });
    // nothing to wait for but the pause going by
    Thread.sleep(600);
    SwingUtilities.invokeAndWait(() -> {});

    // then
    assertThat(asked).as("no year loaded").isEmpty();
    assertThat(toBlank.blank.isSelected()).as("the blank sheet stays chosen").isTrue();
    assertThat(toBlank.year.isSelected()).as("the year not chosen behind it").isFalse();
  }

  @DisplayName(
      "Base map chosen again loads the year the box shows, when another was chosen just before"
          + " a blank sheet")
  @Test
  void baseMapAgainLoadsTheYearShown() throws Exception {
    // given 1914 loaded, then 1500 chosen and a blank sheet within the pause
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
    SwingUtilities.invokeAndWait(wizard.year::doClick);
    awaitLoaded(wizard);
    SwingUtilities.invokeAndWait(
        () -> {
          wizard.years.setSelectedItem(new BaseMaps.Year("1500"));
          wizard.blank.doClick();
        });

    // when Base map is chosen again
    SwingUtilities.invokeAndWait(wizard.baseMap::doClick);
    awaitLoaded(wizard);

    // then
    assertThat(asked)
        .as("the year in the box loaded")
        .last()
        .asString()
        .endsWith("world_1500.geojson");
    assertThat(wizard.baseMapLine.getText()).as("and listed").contains("of 1500");
  }

  @DisplayName(
      "Base map: states and provinces chosen again are not loaded again; the note fits them")
  @Test
  void baseMapStatesLoadedOnce() throws Exception {
    // given
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenStates));

    // when states, today's countries and states again are chosen
    SwingUtilities.invokeAndWait(wizard.states::doClick);
    awaitLoaded(wizard);
    final String note = wizard.startNote.getText();
    // not kept any more: loaded again, it would be asked of the net
    Files.delete(maps.resolve("Base maps").resolve(BaseMaps.STATES.file()));
    SwingUtilities.invokeAndWait(wizard.today::doClick);
    SwingUtilities.invokeAndWait(wizard.states::doClick);
    awaitLoaded(wizard);

    // then
    assertThat(asked).as("loaded once").hasSize(1);
    assertThat(note).as("worded for them").contains("Real states and provinces");
    assertThat(wizard.baseMapLine.getText()).as("listed").contains("3 regions");
  }

  @DisplayName("Base map: states kept from before are read, and the line says so")
  @Test
  void baseMapReadsKeptStates() throws Exception {
    // given states loading from a net that answers only when let
    final CountDownLatch answer = new CountDownLatch(1);
    final NewMapWizard wizard =
        givenBaseMapWizard(
            givenNet(
                () -> {
                  answer.await();
                  return BaseMapsTest.givenStates();
                }));
    SwingUtilities.invokeAndWait(wizard.states::doClick);

    // when the file is kept meanwhile and the line asked again
    Files.createDirectories(maps.resolve("Base maps"));
    Files.writeString(
        maps.resolve("Base maps").resolve(BaseMaps.STATES.file()), BaseMapsTest.givenStates());
    SwingUtilities.invokeAndWait(() -> wizard.useArea(GeoData.Preset.EUROPE));
    final String line = wizard.baseMapLine.getText();
    answer.countDown();
    awaitLoaded(wizard);

    // then
    assertThat(line).as("read, not loaded").isEqualTo("Reading states and provinces…");
  }

  @DisplayName(
      "Base map offers today's countries, chosen, states and provinces and a year;"
          + " none loaded")
  @Test
  void baseMapOffersBorders() throws Exception {
    // given
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenStates));

    // when
    final MapProject.NewMap made = wizard.making().call();

    // then
    assertThat(List.of(wizard.today, wizard.states, wizard.year))
        .extracting(AbstractButton::getText)
        .as("the borders offered")
        .containsExactly("Today's countries", "States and provinces", "A year in history");
    assertThat(wizard.today.isSelected()).as("today's countries, as before").isTrue();
    assertThat(wizard.years.getSelectedItem()).as("a year to start with").hasToString("1914");
    assertThat(asked).as("nothing loaded before it is chosen").isEmpty();
    assertThat(made.baseMap().orElseThrow().countries())
        .extracting(GeoData.Country::name)
        .as("today's countries")
        .contains("France");
  }

  @DisplayName(
      "Base map: states and provinces load when chosen, Create off until then,"
          + " then brought")
  @Test
  void baseMapLoadsStates() throws Exception {
    // given a net that answers only when let
    final CountDownLatch answer = new CountDownLatch(1);
    final NewMapWizard wizard =
        givenBaseMapWizard(
            givenNet(
                () -> {
                  answer.await();
                  return BaseMapsTest.givenStates();
                }));

    // when
    SwingUtilities.invokeAndWait(wizard.states::doClick);
    final String loadingLine = wizard.baseMapLine.getText();
    final boolean createWhileLoading = wizard.next.isEnabled();
    answer.countDown();
    awaitLoaded(wizard);
    final MapProject.NewMap made = wizard.making().call();

    // then
    assertThat(loadingLine).as("says so").contains("Loading states and provinces (about 41 MB)…");
    assertThat(createWhileLoading).as("no map from an empty list").isFalse();
    assertThat(wizard.next.isEnabled()).as("Create once loaded").isTrue();
    assertThat(wizard.baseMapLine.getText())
        .as("counts regions")
        .contains("3 regions with their land, borders and names");
    assertThat(made.baseMap().orElseThrow().countries())
        .extracting(GeoData.Country::name)
        .as("the states, all in the area")
        .contains("Bavaria")
        .doesNotContain("France");
    assertThat(made.baseMap().orElseThrow().source())
        .as("drawn as A base map… draws them")
        .isEqualTo(GeoData.Source.BUILT_IN);
  }

  @DisplayName(
      "Base map: while states and provinces load, Create map says why it waits, beside it and"
          + " in its tool tip, until loaded")
  @Test
  void baseMapSaysWhatCreateWaitsFor() throws Exception {
    // given a net that answers only when let
    final CountDownLatch answer = new CountDownLatch(1);
    final NewMapWizard wizard =
        givenBaseMapWizard(
            givenNet(
                () -> {
                  answer.await();
                  return BaseMapsTest.givenStates();
                }));

    // when
    SwingUtilities.invokeAndWait(wizard.states::doClick);
    final String statusWhileLoading = wizard.status.getText();
    final String tipWhileLoading = wizard.next.getToolTipText();
    answer.countDown();
    awaitLoaded(wizard);

    // then
    assertThat(statusWhileLoading)
        .as("said beside the button")
        .isEqualTo("Loading states and provinces (about 41 MB)…");
    assertThat(tipWhileLoading)
        .as("and when pointed at")
        .isEqualTo("Create map waits: Loading states and provinces (about 41 MB)…");
    assertThat(wizard.status.getText()).as("cleared once loaded").isBlank();
    assertThat(wizard.next.getToolTipText()).as("no tool tip then").isNull();
  }

  @DisplayName(
      "Base map: the start step's page, with a year's row, fits Draw a map's dialog, so its"
          + " line and Create map stay in view")
  @Test
  void baseMapPageFitsTheDialog() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the dialog's frame needs a screen");
    // given the editor's look, a year in history chosen
    final LookAndFeel before = UIManager.getLookAndFeel();
    Theme.install();
    UIManager.setLookAndFeel(new FlatLightLaf());
    try {
      final NewMapWizard wizard = givenBaseMapWizard(givenNet(BaseMapsTest::givenWorld));
      SwingUtilities.invokeAndWait(wizard.year::doClick);
      awaitLoaded(wizard);
      final AtomicReference<Dimension> least = new AtomicReference<>();
      final AtomicReference<Dimension> given = new AtomicReference<>();

      // when laid out in the dialog at the size it opens with
      SwingUtilities.invokeAndWait(
          () -> {
            final JDialog dialog = new JDialog();
            try {
              dialog.setContentPane(wizard);
              dialog.pack();
              dialog.setSize(NewMapWizard.DRAW_DIALOG);
              dialog.validate();
              final Container page = wizard.startNote.getParent();
              least.set(page.getMinimumSize());
              given.set(page.getSize());
            } finally {
              dialog.dispose();
            }
          });

      // then
      assertThat(least.get().height)
          .as("the page's least height within the room it is given, so nothing is cut")
          .isLessThanOrEqualTo(given.get().height);
    } finally {
      Theme.uninstall();
      UIManager.setLookAndFeel(before);
    }
  }

  @DisplayName(
      "Base map: a year not loaded says why with Try again, Create off;"
          + " loaded again after")
  @Test
  void baseMapYearNotLoaded() throws Exception {
    // given a net that does not answer the first time
    final NewMapWizard wizard =
        givenBaseMapWizard(
            givenNet(
                () -> {
                  if (asked.size() == 1) {
                    throw new IOException("no connection to the net");
                  }
                  return BaseMapsTest.givenWorld();
                }));

    // when
    SwingUtilities.invokeAndWait(wizard.year::doClick);
    awaitLoaded(wizard);
    final String failedLine = wizard.baseMapLine.getText();
    final boolean createAfterFailure = wizard.next.isEnabled();
    final boolean tryAgainShown = wizard.tryAgain.isVisible();
    SwingUtilities.invokeAndWait(wizard.tryAgain::doClick);
    awaitLoaded(wizard);

    // then
    assertThat(failedLine).as("in one plain line").contains("Not loaded: no connection to the net");
    assertThat(createAfterFailure).as("no map from an empty list").isFalse();
    assertThat(tryAgainShown).as("Try again beside it").isTrue();
    assertThat(asked).as("asked again").hasSize(2).allMatch(u -> u.endsWith("world_1914.geojson"));
    assertThat(wizard.baseMapLine.getText())
        .as("the year's countries")
        .contains("countries of 1914 with their land");
    assertThat(wizard.tryAgain.isVisible()).as("gone once loaded").isFalse();
    assertThat(wizard.next.isEnabled()).as("Create once loaded").isTrue();
  }

  @DisplayName(
      "Base map: borders that come from the net after today's are chosen again"
          + " are not taken")
  @Test
  void baseMapDropsLateBorders() throws Exception {
    // given states chosen on a net that answers only when let
    final CountDownLatch answer = new CountDownLatch(1);
    final NewMapWizard wizard =
        givenBaseMapWizard(
            givenNet(
                () -> {
                  answer.await();
                  return BaseMapsTest.givenStates();
                }));
    SwingUtilities.invokeAndWait(wizard.states::doClick);

    // when today's countries are chosen, and then the answer comes
    SwingUtilities.invokeAndWait(wizard.today::doClick);
    answer.countDown();
    awaitLoaded(wizard);
    final MapProject.NewMap made = wizard.making().call();

    // then
    assertThat(made.baseMap().orElseThrow().countries())
        .extracting(GeoData.Country::name)
        .as("still today's countries")
        .contains("France")
        .doesNotContain("Bavaria");
    assertThat(wizard.baseMapLine.getText()).as("counted as countries").contains("countries with");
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

  @DisplayName("A base map's sheet is checked for its borders too: 7850 x 12300 fits 8 GB, not 4.5")
  @Test
  void checksBaseMapSheetAgainstMemory() {
    // given Java with 4.5 GB free, then with 8 GB, as half of a computer's 16 GB
    final NewMapWizard small = givenDrawWizard();
    small.freeMemory = () -> 4_500_000_000L;
    final NewMapWizard big = givenDrawWizard();
    big.freeMemory = () -> 8_000_000_000L;

    // when a base map on the sheet a map maker lost the counties on (#117)
    for (final NewMapWizard wizard : List.of(small, big)) {
      wizard.countries.join();
      wizard.baseMap.doClick();
      wizard.keepShape.doClick();
      wizard.sheetWidth.setText("7850");
      wizard.sheetHeight.setText("12300");
    }
    final boolean smallMayCreate = small.next.isEnabled();
    final String smallProblem = small.heightError.getText();
    small.blank.doClick();

    // then
    assertThat(smallMayCreate).as("4.5 GB: Draw would refuse the borders, so no Create").isFalse();
    assertThat(smallProblem)
        .as("says what the borders need and what Java has")
        .contains(
            "Too big for the base map's borders: needs about 5.8 GB of memory, Java has 4.5 GB"
                + " free");
    assertThat(small.next.isEnabled()).as("a blank sheet of that size has room").isTrue();
    assertThat(big.next.isEnabled()).as("8 GB: the base map comes with its borders").isTrue();
    assertThat(big.heightError.isVisible()).as("no problem told").isFalse();
  }

  @DisplayName("Base map from an SVG file: its shapes are the regions, fitted whole, named anew")
  @Test
  void baseMapFromSvgFile() throws Exception {
    // given an SVG of two counties, each with an id and a title, and a line that is no region
    final Path file = maps.resolve("counties.svg");
    Files.writeString(
        file,
        "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 200 100\">"
            + "<path id=\"k\" fill=\"#ccc\" d=\"M10 10 H90 V90 H10 Z\"><title>Kent</title></path>"
            + "<path id=\"e\" fill=\"#ccc\" d=\"M110 10 H190 V90 H110 Z\"><title>Essex</title>"
            + "</path><path id=\"line\" fill=\"none\" d=\"M0 0 L5 5\"/></svg>");
    final NewMapWizard wizard = givenFileWizard(file);

    // when the file is chosen, and its names taken from the titles
    chooseFile(wizard);
    SwingUtilities.invokeAndWait(() -> wizard.namesFrom.setSelectedItem("title"));
    final MapProject.NewMap made = wizard.making().call();

    // then
    final GeoData.Request request = made.baseMap().orElseThrow();
    assertThat(wizard.baseMapLine.getText())
        .as("says what comes and what does not")
        .contains("2 regions with their land, borders and names", "Left out: 1 shape (");
    assertThat(wizard.next.isEnabled()).as("Create may run").isTrue();
    assertThat(shapeOf(wizard)).as("the sheet in the drawing's shape, 2 to 1").isBetween(1.8, 2.2);
    assertThat(request.countries())
        .extracting(GeoData.Country::name)
        .as("the shapes by their titles, for Draw")
        .containsExactlyInAnyOrder("Kent", "Essex");
    assertThat(request.source()).as("drawn as a file is").isEqualTo(GeoData.Source.FILE);
    assertThat(request.seaNames()).as("a drawing has no seas of the world").isEmpty();
    assertThat(request.fit().extent().east())
        .as("fitted whole: the drawing's own area, not Europe's")
        .isGreaterThan(190);
  }

  @DisplayName("Base map from a file: none chosen, Create waits and the line asks for one")
  @Test
  void baseMapFileNotChosen() throws Exception {
    // given a map maker who closes the file dialog
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(() -> ""));
    wizard.chooseBaseMap = Optional::empty;

    // when
    SwingUtilities.invokeAndWait(wizard.ownFile::doClick);

    // then
    assertThat(wizard.baseMapLine.getText()).as("asks").contains("Choose a GeoJSON or SVG file");
    assertThat(wizard.next.isEnabled()).as("nothing to create from").isFalse();
    assertThat(wizard.next.getToolTipText()).as("not waiting for a load").isNull();
  }

  /** Draw a map's wizard on Base map that reads this file at once when A file… is chosen. */
  private NewMapWizard givenFileWizard(final Path file) throws Exception {
    final NewMapWizard wizard = givenBaseMapWizard(givenNet(() -> ""));
    wizard.chooseBaseMap = () -> Optional.of(file);
    wizard.readFileIn = Runnable::run;
    return wizard;
  }

  /** A file… chosen, and Swing told what was read. */
  private static void chooseFile(final NewMapWizard wizard) throws Exception {
    SwingUtilities.invokeAndWait(wizard.ownFile::doClick);
    SwingUtilities.invokeAndWait(() -> {});
  }

  @DisplayName("Base map from a GeoJSON file: its regions in the area chosen, with sea names")
  @Test
  void baseMapFromGeoJsonFile() throws Exception {
    // given a file with a county in Europe and one in Brazil
    final Path file = maps.resolve("counties.geojson");
    Files.writeString(
        file,
        "{\"type\": \"FeatureCollection\", \"features\": ["
            + "{\"properties\": {\"NAME\": \"Kent\"}, \"geometry\": {\"type\": \"Polygon\","
            + " \"coordinates\": [[[0, 50], [2, 50], [2, 52], [0, 52], [0, 50]]]}},"
            + "{\"properties\": {\"NAME\": \"Acre\"}, \"geometry\": {\"type\": \"Polygon\","
            + " \"coordinates\": [[[-70, -10], [-68, -10], [-68, -8], [-70, -8], [-70, -10]]]}}]}");
    final NewMapWizard wizard = givenFileWizard(file);

    // when
    chooseFile(wizard);
    final GeoData.Request request = wizard.making().call().baseMap().orElseThrow();

    // then
    assertThat(request.countries())
        .extracting(GeoData.Country::name)
        .as("Europe is the area: only what lies in it")
        .containsExactly("Kent");
    assertThat(request.source()).as("drawn as a file is").isEqualTo(GeoData.Source.FILE);
    assertThat(request.seaNames()).as("a part of the world: its seas named").isPresent();
    assertThat(request.fit().extent()).as("Europe").isEqualTo(GeoData.Preset.EUROPE.extent);
  }

  @DisplayName("Base map from a file: Choose… cancelled or no region in the area keeps the size")
  @Test
  void baseMapFileKeepsTheSizeTyped() throws Exception {
    // given a county in Europe read, and a size typed
    final Path file = maps.resolve("county.geojson");
    Files.writeString(
        file,
        "{\"type\": \"FeatureCollection\", \"features\": ["
            + "{\"properties\": {\"NAME\": \"Kent\"}, \"geometry\": {\"type\": \"Polygon\","
            + " \"coordinates\": [[[0, 50], [2, 50], [2, 52], [0, 52], [0, 50]]]}}]}");
    final NewMapWizard wizard = givenFileWizard(file);
    chooseFile(wizard);
    SwingUtilities.invokeAndWait(
        () -> {
          wizard.keepShape.doClick();
          wizard.sheetWidth.setText("3000");
          wizard.sheetHeight.setText("2000");
        });

    // when Choose… is cancelled, then an area without the county chosen
    wizard.chooseBaseMap = Optional::empty;
    SwingUtilities.invokeAndWait(wizard.chooseAnother::doClick);
    final String afterCancel = wizard.sheetWidth.getText() + "x" + wizard.sheetHeight.getText();
    SwingUtilities.invokeAndWait(() -> wizard.useArea(GeoData.Preset.OCEANIA));

    // then
    assertThat(afterCancel).as("Cancel changes nothing").isEqualTo("3000x2000");
    assertThat(wizard.sheetWidth.getText() + "x" + wizard.sheetHeight.getText())
        .as("no sheet suggested for no region")
        .isEqualTo("3000x2000");
    assertThat(wizard.baseMapLine.getText())
        .as("says why Create is off")
        .contains("None of the file's regions lies in this area");
    assertThat(wizard.next.isEnabled()).as("nothing to create from").isFalse();
  }

  @DisplayName("Base map from a file that does not read: the line says why, Create waits")
  @Test
  void baseMapFileNotRead() throws Exception {
    // given a file that is no SVG
    final Path file = maps.resolve("broken.svg");
    Files.writeString(file, "<html/>");
    final NewMapWizard wizard = givenFileWizard(file);

    // when
    chooseFile(wizard);

    // then
    assertThat(wizard.baseMapLine.getText()).as("says why").contains("Not read: It is no SVG");
    assertThat(wizard.tryAgain.isVisible()).as("chosen again with Choose…").isFalse();
    assertThat(wizard.next.isEnabled()).as("nothing to create from").isFalse();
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
    ihdr.put("IHDR".getBytes(StandardCharsets.US_ASCII));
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
    wizard.grid.doClick();
    wizard.sheetWidth.setText("400");
    wizard.sheetHeight.setText("200");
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
