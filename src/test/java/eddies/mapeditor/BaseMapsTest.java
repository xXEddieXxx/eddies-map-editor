package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import eddies.mapeditor.GeoData.Country;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Base maps of the net: loaded once, kept, refused when wrong; the net is a list of texts here. */
final class BaseMapsTest {
  private static final BaseMaps.Year YEAR_1914 = new BaseMaps.Year("1914");
  private static final long MOST = 1_000_000;
  private static final Duration PATIENCE = Duration.ofSeconds(10);

  @TempDir Path folder;
  // the addresses asked for, in order
  private final List<String> asked = new CopyOnWriteArrayList<>();

  /** Base maps for a dialog that chooses none: a test has no net and keeps nothing. */
  static BaseMaps givenNoNet() {
    return new BaseMaps(
        Path.of("no-base-maps"),
        url -> {
          throw new IOException("a test has no net");
        },
        0,
        Duration.ZERO);
  }

  /** Rome and Gaul in Europe and two regions without a name, as a year's file has them. */
  static String givenWorld() {
    return "{\"type\": \"FeatureCollection\", \"features\": ["
        + givenFeature("\"NAME\": \"Rome\", \"BORDERPRECISION\": 1", 10, 40)
        + ","
        + givenFeature("\"NAME\": \"Gaul\", \"SUBJECTO\": \"Gaul\"", 0, 44)
        + ","
        + givenFeature("\"NAME\": null", 20, 50)
        + ","
        + givenFeature("\"NAME\": null", 30, 50)
        + "]}";
  }

  /** Two provinces called Limburg, of Belgium and of the Netherlands, and Bavaria. */
  static String givenStates() {
    return "{\"type\": \"FeatureCollection\", \"features\": ["
        + givenFeature("\"name\": \"Limburg\", \"admin\": \"Belgium\"", 5, 50)
        + ","
        + givenFeature("\"name\": \"Limburg\", \"admin\": \"Netherlands\"", 5, 52)
        + ","
        + givenFeature("\"name\": \"Bavaria\", \"admin\": \"Germany\"", 10, 48)
        + "]}";
  }

  /** A state or province as Natural Earth has it: its name, country and kind, a square there. */
  private static String givenUnit(
      final String name, final String country, final String kind, final int west) {
    return givenFeature(
        "\"name\": \"" + name + "\", \"admin\": \"" + country + "\", \"type_en\": " + kind,
        west,
        50);
  }

  /** A feature of one square of 2 degrees, its south west corner there. */
  private static String givenFeature(final String properties, final int west, final int south) {
    final int east = west + 2;
    final int north = south + 2;
    return "{\"type\": \"Feature\", \"properties\": {"
        + properties
        + "}, \"geometry\": {\"type\": \"MultiPolygon\", \"coordinates\": [[[["
        + String.join(
            "], [",
            west + ", " + south,
            east + ", " + south,
            east + ", " + north,
            west + ", " + north,
            west + ", " + south)
        + "]]]]}}";
  }

  /** Base maps kept in the test's folder; the net answers every address, with the texts in turn. */
  private BaseMaps givenNet(final String... answers) {
    return givenNet(
        url -> {
          asked.add(url);
          return bytes(answers[Math.min(asked.size(), answers.length) - 1]);
        });
  }

  /** Base maps kept in the test's folder, of at most 1 MB, waiting 10 s for bytes. */
  private BaseMaps givenNet(final BaseMaps.Fetch fetch) {
    return new BaseMaps(folder, fetch, MOST, PATIENCE);
  }

  /**
   * A net that answers only when let: counts {@code asking} down when asked, then waits for
   * {@code answer}.
   */
  private BaseMaps givenSlowNet(final CountDownLatch asking, final CountDownLatch answer) {
    return givenNet(
        url -> {
          asking.countDown();
          try {
            answer.await();
          } catch (final InterruptedException e) {
            throw new IOException(e);
          }
          return bytes(givenWorld());
        });
  }

  /** An answer that begins and then brings nothing more, until it is closed. */
  private static final class Stalled extends InputStream {
    private final CountDownLatch closed = new CountDownLatch(1);
    private boolean begun;

    @Override
    public int read() throws IOException {
      if (!begun) {
        begun = true;
        return '{';
      }
      try {
        closed.await();
      } catch (final InterruptedException e) {
        Thread.currentThread().interrupt();
      }
      throw new IOException("closed");
    }

    @Override
    public int read(final byte[] into, final int from, final int most) throws IOException {
      final int first = read();
      into[from] = (byte) first;
      return 1;
    }

    @Override
    public void close() {
      closed.countDown();
    }
  }

  private static InputStream bytes(final String text) {
    return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  private static GeoDialog givenDialog(final BaseMaps baseMaps) throws Exception {
    return givenDialog(baseMaps, Optional::empty);
  }

  private static GeoDialog givenDialog(
      final BaseMaps baseMaps, final Supplier<Optional<Path>> chooseFile) throws Exception {
    final GeoDialog[] dialog = new GeoDialog[1];
    SwingUtilities.invokeAndWait(
        () -> dialog[0] = new GeoDialog(null, new Dimension(4000, 3000), chooseFile, baseMaps));
    return dialog[0];
  }

  @DisplayName("A base map is loaded from the net once and kept: the next time asks no net")
  @Test
  void loadsOnceAndKeeps() throws Exception {
    // given
    final BaseMaps baseMaps = givenNet(givenWorld());

    // when
    final List<Country> first = baseMaps.load(YEAR_1914.source());
    final List<Country> again = baseMaps.load(YEAR_1914.source());

    // then
    assertThat(asked)
        .as("asked once, for the year's file at the pinned commit")
        .containsExactly(
            "https://raw.githubusercontent.com/aourednik/historical-basemaps/"
                + "2bc211ee968eef5706857a171e68c199ae47c80f/geojson/world_1914.geojson");
    assertThat(filesKept())
        .as("kept whole, nothing beside it")
        .containsExactly("world_1914.geojson");
    assertThat(first)
        .extracting(Country::name)
        .as("named by NAME; those without a name are one, Unnamed")
        .containsExactly("Gaul", "Rome", "Unnamed");
    assertThat(first.getLast().polygons()).as("both regions without a name").hasSize(2);
    assertThat(again).extracting(Country::name).as("the same from the file").hasSize(3);
  }

  @DisplayName("The years are listed in order of time, written 323 BC and 1914")
  @Test
  void listsTheYears() {
    // given
    final List<BaseMaps.Year> years = BaseMaps.YEARS;

    // when
    final List<String> written = years.stream().map(BaseMaps.Year::toString).toList();

    // then
    assertThat(written).as("every year the project has").hasSize(59);
    assertThat(written)
        .as("in order of time")
        .startsWith("123000 BC")
        .containsSubsequence("323 BC", "1 BC", "100", "1914")
        .endsWith("2012");
    assertThat(new BaseMaps.Year("bc323").source().file())
        .as("the file of a year before Christ")
        .isEqualTo("world_bc323.geojson");
  }

  @DisplayName("States of one name in two countries are told apart by the country in brackets")
  @Test
  void tellsStatesOfOneNameApart() throws Exception {
    // given
    final BaseMaps baseMaps = givenNet(givenStates());

    // when
    final List<Country> states = baseMaps.load(BaseMaps.STATES);

    // then
    assertThat(states)
        .extracting(Country::name)
        .as("a name only one country has stays as it is")
        .containsExactly("Bavaria", "Limburg [Belgium]", "Limburg [Netherlands]");
    assertThat(states).as("none joined").allSatisfy(s -> assertThat(s.polygons()).hasSize(1));
    assertThat(states)
        .extracting(Country::name)
        .as("each whole as a territory's name, so Done joins none either")
        .allSatisfy(name -> assertThat(RedrawDialog.plain(name)).isEqualTo(name));
    assertThat(asked)
        .as("Natural Earth's file of the built-in countries' version")
        .containsExactly(
            "https://raw.githubusercontent.com/nvkelso/natural-earth-vector/v5.1.2/geojson/"
                + "ne_10m_admin_1_states_provinces.geojson");
  }

  @DisplayName("Two units of one name in one country are told apart by their kind, or a number")
  @Test
  void tellsUnitsOfOneCountryApart() throws Exception {
    // given Cork, county and city, two regions called Tashkent, and two places without a kind
    final BaseMaps baseMaps =
        givenNet(
            "{\"type\": \"FeatureCollection\", \"features\": ["
                + givenUnit("Cork", "Ireland", "\"County\"", 0)
                + ","
                + givenUnit("Cork", "Ireland", "\"City\"", 3)
                + ","
                + givenUnit("Tashkent", "Uzbekistan", "\"Region\"", 6)
                + ","
                + givenUnit("Tashkent", "Uzbekistan", "\"Region\"", 9)
                + ","
                + givenUnit("Zebbug", "Malta", "null", 12)
                + ","
                + givenUnit("Zebbug", "Malta", "null", 15)
                + ","
                + givenUnit("Kent", "United Kingdom", "\"County\"", 18)
                + "]}");

    // when
    final List<Country> units = baseMaps.load(BaseMaps.STATES);

    // then
    assertThat(units)
        .extracting(Country::name)
        .as("the kind where it differs, a number where it does not; a name had once as it is")
        .containsExactly(
            "Cork [City]",
            "Cork [County]",
            "Kent",
            "Tashkent [Region 2]",
            "Tashkent [Region]",
            "Zebbug",
            "Zebbug [2]");
    assertThat(units).as("none joined").allSatisfy(u -> assertThat(u.polygons()).hasSize(1));
    assertThat(units.stream().map(u -> RedrawDialog.plain(u.name())))
        .as("each a territory's name of its own, so Done joins none either")
        .doesNotHaveDuplicates();
  }

  @DisplayName("An answer that brings nothing more is given up, said plainly; the next load works")
  @Test
  @Timeout(20)
  void givesUpAStalledAnswer() throws Exception {
    // given a net whose first answer stalls after it began, and 0.2 s of patience
    final Stalled stalled = new Stalled();
    final BaseMaps baseMaps =
        new BaseMaps(
            folder,
            url -> {
              asked.add(url);
              return asked.size() == 1 ? stalled : bytes(givenWorld());
            },
            MOST,
            Duration.ofMillis(200));

    // when, then
    assertThatThrownBy(() -> baseMaps.load(YEAR_1914.source()))
        .as("given up in plain words, not waited for without end")
        .isInstanceOf(IOException.class)
        .hasMessage("the connection broke off");
    assertThat(filesKept()).as("neither the file nor the part that came").isEmpty();
    assertThat(stalled.closed.getCount()).as("the answer is closed").isZero();
    assertThat(baseMaps.load(YEAR_1914.source()))
        .as("its turn is over: the next load is not kept waiting")
        .hasSize(3);
  }

  @DisplayName("An answer bigger than allowed is refused while it comes; nothing of it is kept")
  @Test
  @Timeout(10)
  void refusesAnAnswerTooBig() throws Exception {
    // given an answer without an end where 1 MB is the most
    final BaseMaps baseMaps =
        givenNet(
            url ->
                new InputStream() {
                  @Override
                  public int read() {
                    return ' ';
                  }
                });

    // when, then
    assertThatThrownBy(() -> baseMaps.load(YEAR_1914.source()))
        .as("refused in plain words")
        .isInstanceOf(IOException.class)
        .hasMessage("it is bigger than 1 MB");
    assertThat(filesKept()).as("neither the file nor a part of it").isEmpty();
  }

  @DisplayName("An answer that is no GeoJSON is refused and not kept, so the next time asks again")
  @Test
  void refusesAnAnswerThatDoesNotRead() throws Exception {
    // given
    final BaseMaps baseMaps = givenNet("<html>Not here</html>", givenWorld());

    // when, then
    assertThatThrownBy(() -> baseMaps.load(YEAR_1914.source()))
        .as("refused in plain words")
        .isInstanceOf(IOException.class)
        .hasMessage("the file does not read as GeoJSON");
    assertThat(filesKept()).as("not kept").isEmpty();
    assertThat(baseMaps.load(YEAR_1914.source())).as("the next time it is asked again").hasSize(3);
  }

  @DisplayName("Without an answer nothing is kept and no folder is made")
  @Test
  void keepsNothingWithoutAnAnswer() {
    // given
    final Path none = folder.resolve("Base maps");
    final BaseMaps baseMaps =
        new BaseMaps(
            none,
            url -> {
              throw new IOException("no connection to the net");
            },
            MOST,
            PATIENCE);

    // when, then
    assertThatThrownBy(() -> baseMaps.load(BaseMaps.STATES))
        .as("as the net said it")
        .isInstanceOf(IOException.class)
        .hasMessage("no connection to the net");
    assertThat(none).as("no folder for nothing").doesNotExist();
  }

  @DisplayName("A kept file that does not read is deleted and loaded again, once")
  @Test
  void loadsABrokenFileAgain() throws Exception {
    // given a kept file cut short
    final BaseMaps baseMaps = givenNet(givenWorld());
    Files.writeString(folder.resolve("world_1914.geojson"), givenWorld().substring(0, 200));

    // when
    final List<Country> countries = baseMaps.load(YEAR_1914.source());

    // then
    assertThat(countries).as("read from the net's").hasSize(3);
    assertThat(asked).as("loaded again, once").hasSize(1);
    assertThat(Files.readString(folder.resolve("world_1914.geojson")))
        .as("the whole file is kept now")
        .isEqualTo(givenWorld());
  }

  @DisplayName("The dialog asks no net before a year is chosen, then lists the year's countries")
  @Test
  void dialogListsAYear() throws Exception {
    // given
    final GeoDialog dialog = givenDialog(givenNet(givenWorld()));
    final int askedAtFirst = asked.size();

    // when
    SwingUtilities.invokeAndWait(() -> dialog.useYear(YEAR_1914));
    await("the year's countries", () -> dialog.countriesInArea().contains("Rome"));

    // then
    assertThat(askedAtFirst).as("nothing loaded for the built-in countries").isZero();
    assertThat(onSwing(dialog::countriesInArea))
        .as("the year's, in Europe, and none of today's")
        .containsExactly("Gaul", "Rome", "Unnamed");
    assertThat(onSwing(dialog::isValid)).as("they may be drawn").isTrue();
    assertThat(onSwing(dialog::request).source())
        .as("drawn as it is, like the built-in countries: laid onto each other's lines as a"
            + " file's, a year's borders leave more slivers")
        .isEqualTo(GeoData.Source.BUILT_IN);
  }

  @DisplayName("States and provinces are drawn as the built-in countries and counted as regions")
  @Test
  void dialogListsStates() throws Exception {
    // given
    final GeoDialog dialog = givenDialog(givenNet(givenStates()));

    // when
    SwingUtilities.invokeAndWait(dialog::useStates);
    await("the states", () -> dialog.countriesInArea().contains("Bavaria"));

    // then
    assertThat(onSwing(dialog::request).source())
        .as("their neighbours share their points, as the built-in countries'")
        .isEqualTo(GeoData.Source.BUILT_IN);
    assertThat(texts(dialog.content()))
        .as("the line above the list")
        .contains("3 of 3 regions in the area");
  }

  @DisplayName("Not loaded, the dialog says so with Try again, lists nothing and draws nothing")
  @Test
  void dialogSaysNotLoadedAndTriesAgain() throws Exception {
    // given a net that does not answer the first time
    final BaseMaps baseMaps =
        givenNet(
            url -> {
              asked.add(url);
              if (asked.size() == 1) {
                throw new IOException("no connection to the net");
              }
              return bytes(givenWorld());
            });
    final GeoDialog dialog = givenDialog(baseMaps);

    // when
    SwingUtilities.invokeAndWait(() -> dialog.useYear(YEAR_1914));
    await("the line that says so", () -> button(dialog.content(), "Try again").isPresent());
    final List<String> said = onSwing(() -> texts(dialog.content()));
    final List<String> listed = onSwing(dialog::countriesInArea);
    final boolean valid = onSwing(dialog::isValid);
    final List<Boolean> tickButtons = onSwing(() -> tickButtonsOn(dialog));
    SwingUtilities.invokeAndWait(() -> button(dialog.content(), "Try again").get().doClick());
    await("the year's countries", () -> dialog.countriesInArea().contains("Rome"));

    // then
    assertThat(said).as("in one plain line").contains("Not loaded: no connection to the net");
    assertThat(listed).as("no countries, not those of the source before").isEmpty();
    assertThat(valid).as("nothing to draw by accident").isFalse();
    assertThat(tickButtons)
        .as("All in the area and None are off: nothing to tick")
        .containsOnly(false);
    assertThat(onSwing(() -> tickButtonsOn(dialog))).as("on again once loaded").containsOnly(true);
    assertThat(asked).as("asked again").hasSize(2);
    assertThat(onSwing(() -> button(dialog.content(), "Try again")))
        .as("the line is gone once loaded")
        .isEmpty();
  }

  @DisplayName("A year that comes from the net after another source was chosen is not listed")
  @Test
  void dialogTakesNoLateAnswer() throws Exception {
    // given a net that answers only when let, and the year chosen
    final CountDownLatch asking = new CountDownLatch(1);
    final CountDownLatch answer = new CountDownLatch(1);
    final BaseMaps slow = givenSlowNet(asking, answer);
    final GeoDialog dialog = givenDialog(slow);
    SwingUtilities.invokeAndWait(() -> dialog.useYear(YEAR_1914));
    assertThat(asking.await(10, TimeUnit.SECONDS)).as("the net is asked").isTrue();

    // when the built-in countries are chosen, and then the answer comes
    SwingUtilities.invokeAndWait(
        () -> button(dialog.content(), "Natural Earth countries (built in)").get().doClick());
    answer.countDown();
    // loads take turns: this one returns once the dialog's has
    slow.load(YEAR_1914.source());
    awaitWorkersToldSwing();

    // then
    assertThat(onSwing(dialog::countriesInArea))
        .as("still the built-in countries")
        .contains("France")
        .doesNotContain("Rome");
    assertThat(onSwing(dialog::request).source())
        .as("drawn as the built-in countries")
        .isEqualTo(GeoData.Source.BUILT_IN);
  }

  @DisplayName("A year that comes while a file chosen is read is not listed under the file")
  @Test
  void dialogListsNoYearUnderAFile() throws Exception {
    // given a year still loading, and a file to choose
    final Path file = folder.resolve("hill.geojson");
    Files.writeString(
        file,
        "{\"type\": \"FeatureCollection\", \"features\": ["
            + givenFeature("\"NAME\": \"Hill\"", 10, 40)
            + "]}");
    final CountDownLatch asking = new CountDownLatch(1);
    final CountDownLatch answer = new CountDownLatch(1);
    final BaseMaps slow = givenSlowNet(asking, answer);
    final GeoDialog dialog = givenDialog(slow, () -> Optional.of(file));
    final List<List<String>> listed = new CopyOnWriteArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          dialog.onChange(() -> listed.add(dialog.countriesInArea()));
          dialog.useYear(YEAR_1914);
        });
    assertThat(asking.await(10, TimeUnit.SECONDS)).as("the net is asked").isTrue();

    // when the year comes, and before Swing is told of it the file is chosen
    final List<Exception> thrown = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            answer.countDown();
            // loads take turns: this one returns once the dialog's has
            slow.load(YEAR_1914.source());
            // its worker tells Swing next, which is held here
            Thread.sleep(100);
          } catch (final IOException | InterruptedException e) {
            thrown.add(e);
          }
          button(dialog.content(), "GeoJSON or SVG file:").get().doClick();
        });
    await("the file's shapes", () -> dialog.countriesInArea().contains("Hill"));

    // then
    assertThat(thrown).as("the year was loaded").isEmpty();
    assertThat(listed).as("the year's countries never shown").noneMatch(l -> l.contains("Rome"));
    assertThat(onSwing(dialog::countriesInArea)).as("the file's").containsExactly("Hill");
  }

  @DisplayName("Years passed on the way to another are not loaded, nor the year listed again")
  @Test
  void dialogLoadsOnlyTheYearChosenLast() throws Exception {
    // given
    final GeoDialog dialog = givenDialog(givenNet(givenWorld()));
    final JComboBox<?> years = years(dialog);

    // when 1920 and 1930 are passed with the arrow keys, 1938 stays
    SwingUtilities.invokeAndWait(
        () -> {
          years.setSelectedItem(new BaseMaps.Year("1920"));
          years.setSelectedItem(new BaseMaps.Year("1930"));
          years.setSelectedItem(new BaseMaps.Year("1938"));
        });
    final boolean validMeanwhile = onSwing(dialog::isValid);
    await("the year's countries", () -> dialog.countriesInArea().contains("Rome"));
    final List<String> askedFor = List.copyOf(asked);
    // and when 1938 is chosen once more, eg with Enter, and then its source
    final List<Boolean> valid = new CopyOnWriteArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          dialog.onChange(() -> valid.add(dialog.isValid()));
          years.setSelectedItem(new BaseMaps.Year("1938"));
          button(dialog.content(), "The world in the year").get().doClick();
        });

    // then
    assertThat(askedFor)
        .as("only the last year is loaded")
        .singleElement()
        .asString()
        .endsWith("world_1938.geojson");
    assertThat(validMeanwhile).as("no Draw of the countries before while the year waits").isFalse();
    assertThat(valid)
        .as("listed already: not loaded again either time, Draw stays on")
        .hasSize(2)
        .containsOnly(true);
    assertThat(onSwing(dialog::countriesInArea)).as("still listed").contains("Rome");
  }

  @DisplayName("A year still waiting to load is not loaded once another source is chosen")
  @Test
  void dialogDropsTheYearWaitingWhenAnotherSourceIsChosen() throws Exception {
    // given
    final GeoDialog dialog = givenDialog(givenNet(givenWorld()));
    final JComboBox<?> years = years(dialog);

    // when a year is chosen and, within its pause, the built-in countries
    SwingUtilities.invokeAndWait(
        () -> {
          years.setSelectedItem(new BaseMaps.Year("1945"));
          button(dialog.content(), "Natural Earth countries (built in)").get().doClick();
        });
    Thread.sleep(600);

    // then
    assertThat(asked).as("no year asked for").isEmpty();
    assertThat(onSwing(() -> button(dialog.content(), "Natural Earth countries (built in)")
            .get()
            .isSelected()))
        .as("the built-in countries stay the source")
        .isTrue();
  }

  private static JComboBox<?> years(final GeoDialog dialog) {
    return allOf(dialog.content(), JComboBox.class).stream()
        .filter(combo -> combo.getItemAt(0) instanceof BaseMaps.Year)
        .findFirst()
        .orElseThrow();
  }

  /** Whether All in the area and None are on. */
  private static List<Boolean> tickButtonsOn(final GeoDialog dialog) {
    return Stream.of("All in the area", "None")
        .map(text -> button(dialog.content(), text).orElseThrow().isEnabled())
        .toList();
  }

  private static <T> List<T> allOf(final Container in, final Class<T> kind) {
    final List<T> found = new ArrayList<>();
    for (final Component each : in.getComponents()) {
      if (kind.isInstance(each)) {
        found.add(kind.cast(each));
      } else if (each instanceof Container inner) {
        found.addAll(allOf(inner, kind));
      }
    }
    return found;
  }

  private List<String> filesKept() throws IOException {
    try (Stream<Path> files = Files.list(folder)) {
      return files.map(file -> file.getFileName().toString()).toList();
    }
  }

  private static void await(final String what, final Callable<Boolean> reached) throws Exception {
    for (int i = 0; i < 500 && !onSwing(reached); i++) {
      Thread.sleep(20);
    }
    assertThat(onSwing(reached)).as("in 10 s: %s", what).isTrue();
  }

  /** A worker's done() runs after those of the workers that finished before it. */
  private static void awaitWorkersToldSwing() throws Exception {
    final CountDownLatch told = new CountDownLatch(1);
    new SwingWorker<Void, Void>() {
      @Override
      protected Void doInBackground() {
        return null;
      }

      @Override
      protected void done() {
        told.countDown();
      }
    }.execute();
    assertThat(told.await(10, TimeUnit.SECONDS)).as("the workers are done").isTrue();
  }

  private static <T> T onSwing(final Callable<T> asking) throws Exception {
    final List<T> answer = new ArrayList<>();
    final List<Exception> thrown = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () -> {
          try {
            answer.add(asking.call());
          } catch (final Exception e) {
            thrown.add(e);
          }
        });
    if (!thrown.isEmpty()) {
      throw thrown.getFirst();
    }
    return answer.getFirst();
  }

  private static Optional<AbstractButton> button(final Container in, final String text) {
    for (final Component each : in.getComponents()) {
      if (each instanceof AbstractButton button && text.equals(button.getText())) {
        return Optional.of(button);
      }
      if (each instanceof Container inner) {
        final Optional<AbstractButton> found = button(inner, text);
        if (found.isPresent()) {
          return found;
        }
      }
    }
    return Optional.empty();
  }

  private static List<String> texts(final Container in) {
    final List<String> texts = new ArrayList<>();
    for (final Component each : in.getComponents()) {
      if (each instanceof JLabel label) {
        texts.add(label.getText());
      } else if (each instanceof Container inner) {
        texts.addAll(texts(inner));
      }
    }
    return texts;
  }
}
