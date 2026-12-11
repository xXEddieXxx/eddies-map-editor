package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.awt.GraphicsEnvironment;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import javax.swing.JMenuItem;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The tutorial "Your first map": its map, its two parts' lessons, going on and quitting. */
final class TutorialTest {
  // the lessons from 0. Part 1: Welcome, the rundown's three cards (the template, the tools, the
  // steps), then Paint the land, Draw the borders, Divide a country, Join an island, Sea zones,
  // A look, Done. Part 2 from Paint: Nations, Give land, Capitals, Income, Units, Factories,
  // Neighbours and Check, save, play
  private static final int TEMPLATE = 1;
  private static final int LAND = 4;
  private static final int BORDERS = 5;
  private static final int DIVIDE = 6;
  private static final int JOIN = 7;
  private static final int SEA_ZONES = 8;
  private static final int LOOK = 9;
  private static final int DONE = 10;
  private static final int PAINT = 11;
  private static final int NATIONS = 12;
  private static final int INCOME = 15;
  private static final int FACTORIES = 17;
  // the last, Check, save, play
  private static final int LAST = 19;
  private static final int PART_1 = PAINT;
  private static final int PART_2 = LAST + 1 - PAINT;

  @TempDir Path folder;

  @DisplayName(
      "The tutorial's wizard makes an empty sheet with Iberia and France as the reference picture"
          + " to paint after")
  @Test
  void entryMakesSheetWithTemplate() throws Exception {
    // given
    final NewMapWizard wizard = givenWizard("Tour");

    // when
    final MapProject.NewMap made = wizard.making().call();

    // then
    final MapFiles files = made.project().getFiles();
    final Path picture =
        DrawEditor.Reference.file(made.project().getFolder().orElseThrow()).orElseThrow();
    final java.awt.image.BufferedImage read = javax.imageio.ImageIO.read(picture.toFile());
    assertThat(files.size()).as("the tutorial's sheet").isEqualTo(Tutorial.SHEET);
    assertThat(files.hasOutlines()).as("nothing drawn yet").isFalse();
    assertThat(files.nameHints()).as("no territory named").isEmpty();
    assertThat(made.baseMap()).as("no countries brought: they are drawn").isEmpty();
    assertThat(DrawEditor.Reference.of(files.properties()))
        .as("the template fitted and shown, half see-through, in the saved map")
        .contains(DrawEditor.Reference.FIRST);
    assertThat(made.project().hasUnsavedChanges()).as("so no undo takes it").isFalse();
    assertThat(new java.awt.Dimension(read.getWidth(), read.getHeight()))
        .as("the template as big as the sheet")
        .isEqualTo(Tutorial.SHEET);
    assertThat(java.util.Arrays.stream(Tutorial.template(Tutorial.SHEET).pixels()).boxed())
        .as("sea and the three countries in it")
        .allMatch(count -> count > 1000);
  }

  @DisplayName(
      "The tutorial opens drawing at its first lesson; a lesson is done when its checks hold, and"
          + " an undo of its work opens it again")
  @Test
  void lessonsFollowTheirChecks() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Lessons").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final AtomicInteger first = new AtomicInteger();
      final AtomicInteger afterStart = new AtomicInteger();
      final AtomicInteger afterCatalonia = new AtomicInteger();
      final AtomicInteger afterUndo = new AtomicInteger();
      final AtomicBoolean drawing = new AtomicBoolean();
      final AtomicBoolean landBefore = new AtomicBoolean(true);

      // when: the land and the borders over the template, then Catalonia
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            drawing.set(window.drawing().isPresent());
            first.set(tutorial.lesson());
            landBefore.set(tutorial.landCovered());
            tutorial.next();
            afterStart.set(tutorial.lesson());
          });
      givenStarted(window);
      doItForMe(window, LAND);
      doItForMe(window, BORDERS);
      doItForMe(window, DIVIDE);
      afterCatalonia.set(lesson(window));
      SwingUtilities.invokeAndWait(() -> window.project().undo());
      // the areas of the map undone are looked for in the background
      for (int i = 0; i < 100 && lesson(window) != DIVIDE; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().update());
      }
      afterUndo.set(lesson(window));

      // then
      assertThat(drawing.get()).as("the tutorial's map draws").isTrue();
      assertThat(first.get()).as("Welcome first").isZero();
      assertThat(landBefore.get()).as("the empty sheet has no land on the template").isFalse();
      assertThat(afterStart.get()).as("Welcome goes on to the rundown").isEqualTo(TEMPLATE);
      assertThat(afterCatalonia.get()).as("Catalonia named: done").isEqualTo(JOIN);
      assertThat(afterUndo.get())
          .as("its name undone, the lesson is open again")
          .isEqualTo(DIVIDE);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "The tutorial's map opened again in lesson 3 or 4 goes on there, also once the areas are"
          + " found anew in the background")
  @org.junit.jupiter.params.ParameterizedTest(name = "lesson {0}")
  @org.junit.jupiter.params.provider.ValueSource(ints = {BORDERS, DIVIDE})
  void resumesWhenOpenedAgain(final int at) throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the lessons before done by Do it for me, saved
    final MapProject.NewMap made = givenWizard("Resume" + at).making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      for (int lesson = LAND; lesson < at; lesson++) {
        doItForMe(window, lesson);
      }
      SwingUtilities.invokeAndWait(window::save);
      final Path xml = made.project().getXmlFile().orElseThrow();

      // when
      final AtomicReference<Optional<Integer>> lesson = new AtomicReference<>();
      final AtomicReference<Optional<Integer>> later = new AtomicReference<>();
      SwingUtilities.invokeAndWait(
          () -> {
            window.showProject(MapProject.newEmpty());
            try {
              window.showProject(MapProject.open(xml));
            } catch (final Exception e) {
              throw new IllegalStateException(e);
            }
            lesson.set(window.tutorial().filter(Tutorial::isShown).map(Tutorial::lesson));
          });
      for (int i = 0; i < 40; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().ifPresent(Tutorial::update));
      }
      SwingUtilities.invokeAndWait(
          () -> later.set(window.tutorial().filter(Tutorial::isShown).map(Tutorial::lesson)));

      // then
      assertThat(lesson.get()).as("where it was left").contains(at);
      assertThat(later.get()).as("still, the areas found").contains(at);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Land mostly outside the template keeps its check open")
  @Test
  void thresholdsKeepChecksOpen() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the template's land painted, and a big block of land in the sea at the top left
    final MapProject.NewMap made = givenWizard("Thresholds").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      doItForMe(window, LAND);
      final AtomicBoolean coveredBefore = new AtomicBoolean();
      final AtomicBoolean insideBefore = new AtomicBoolean();
      final AtomicBoolean covered = new AtomicBoolean();
      final AtomicBoolean inside = new AtomicBoolean(true);

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            tutorial.gotIt();
            coveredBefore.set(tutorial.landCovered());
            insideBefore.set(tutorial.landInside());
            draw.chooseStep(DrawEditor.Step.LAND_AND_SEA);
            draw.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE);
            draw.outlined(
                List.of(
                    new java.awt.Point(0, 0),
                    new java.awt.Point(650, 0),
                    new java.awt.Point(650, 420),
                    new java.awt.Point(0, 420)));
            covered.set(tutorial.landCovered());
            inside.set(tutorial.landInside());
          });

      // then
      assertThat(coveredBefore.get() && insideBefore.get())
          .as("the template's land alone passes")
          .isTrue();
      assertThat(covered.get()).as("the template still covered").isTrue();
      assertThat(inside.get()).as("Little land outside it: open").isFalse();
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "A new lesson's card stands in the middle of the window with Got it, without checks or"
          + " ring; Got it sends it to the map's bottom right with its checks and the ring; the"
          + " next lesson is in the middle again")
  @Test
  void newLessonIsCenteredUntilGotIt() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: Welcome read, so Paint the land is new
    final MapProject.NewMap made = givenWizard("Centered").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final AtomicReference<Shown> welcome = new AtomicReference<>();
      final AtomicReference<Shown> fresh = new AtomicReference<>();
      final AtomicReference<Shown> afterGotIt = new AtomicReference<>();
      final AtomicReference<Shown> next = new AtomicReference<>();
      final AtomicInteger afterWelcome = new AtomicInteger();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            welcome.set(shown(window));
            tutorial.gotIt();
            afterWelcome.set(tutorial.lesson());
            start(tutorial);
            fresh.set(shown(window));
            tutorial.gotIt();
            afterGotIt.set(shown(window));
            tutorial.skip();
            next.set(shown(window));
          });

      // then
      assertThat(welcome.get().centered()).as("Welcome in the middle of the window").isTrue();
      assertThat(afterWelcome.get()).as("without checks, Got it goes on").isEqualTo(TEMPLATE);
      assertThat(fresh.get().centered()).as("the new lesson in the middle").isTrue();
      assertThat(fresh.get().buttons())
          .as("only Got it and the quiet ways out")
          .containsExactlyInAnyOrder("▾", "×", "Back", "Got it");
      assertThat(fresh.get().onEnter()).as("Enter presses Got it").containsExactly("Got it");
      assertThat(fresh.get().labels()).as("no checks yet").noneMatch(l -> l.startsWith("○"));
      assertThat(fresh.get().ring()).as("no ring yet").isEmpty();
      assertThat(afterGotIt.get().atBottomRight())
          .as("after Got it at the map's bottom right")
          .isTrue();
      assertThat(afterGotIt.get().labels())
          .as("with the lesson's checks")
          .contains("✓ Open step 1, Land and sea (panel)", "○ Paint most of the template's land");
      assertThat(afterGotIt.get().buttons())
          .as("and its ways")
          .contains("Show me", "Do it for me", "Skip")
          .doesNotContain("Got it");
      assertThat(afterGotIt.get().onEnter()).as("Enter is free again").isEmpty();
      assertThat(afterGotIt.get().ring())
          .as("the ring: around the pill, as Land is chosen and the next thing is on the map")
          .isPresent();
      assertThat(next.get().centered()).as("the next lesson in the middle again").isTrue();
      assertThat(next.get().ring()).as("without ring").isEmpty();
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "A lesson whose checks come to hold while its card is still in the middle does not go on"
          + " unseen: after Got it its card says Next")
  @Test
  void lessonDoneWhileCenteredWaitsForGotIt() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: Paint the land new, its card in the middle
    final MapProject.NewMap made = givenWizard("Waits").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      final AtomicInteger whenDone = new AtomicInteger();
      final AtomicReference<Shown> afterGotIt = new AtomicReference<>();

      // when: the land painted meanwhile
      SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().doIt());
      for (int i = 0; i < 300 && !holds(window); i++) {
        Thread.sleep(100);
      }
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            tutorial.update();
            whenDone.set(tutorial.lesson());
            tutorial.gotIt();
            afterGotIt.set(shown(window));
          });

      // then
      assertThat(whenDone.get()).as("still Paint the land").isEqualTo(LAND);
      assertThat(lesson(window)).as("and after Got it").isEqualTo(LAND);
      assertThat(afterGotIt.get().buttons()).as("Next goes on").contains("Next ›");
    } finally {
      close(window);
    }
  }

  @DisplayName("The tutorial's map opened again shows its lesson in the middle of the window")
  @Test
  void resumeIsCentered() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: Paint the land's card at its place, the map saved
    final MapProject.NewMap made = givenWizard("ResumeCentered").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final Path xml = made.project().getXmlFile().orElseThrow();
      final AtomicReference<Shown> before = new AtomicReference<>();
      final AtomicReference<Shown> reopened = new AtomicReference<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            start(window.tutorial().orElseThrow());
            window.tutorial().orElseThrow().gotIt();
            before.set(shown(window));
            window.showProject(open(xml));
            reopened.set(shown(window));
          });

      // then
      assertThat(before.get().centered()).as("at its place before").isFalse();
      assertThat(reopened.get().centered()).as("in the middle when opened again").isTrue();
      assertThat(reopened.get().buttons()).as("with Got it").contains("Got it");
      assertThat(reopened.get().ring()).as("and no ring").isEmpty();
    } finally {
      close(window);
    }
  }

  /** What the tutorial shows: where its card is, its words and buttons, the ring. */
  private record Shown(
      boolean centered,
      boolean atBottomRight,
      List<String> labels,
      List<String> buttons,
      List<String> onEnter,
      Optional<java.awt.Rectangle> ring) {}

  private static Shown shown(final MapMakerWindow window) {
    final TutorialCard layer = window.tutorial().orElseThrow().card();
    final java.awt.Rectangle card = layer.card().getBounds();
    final java.awt.Rectangle room =
        SwingUtilities.convertRectangle(
            window.cardRoom().getParent(), window.cardRoom().getBounds(), layer);
    return new Shown(
        Math.abs(card.getCenterX() - layer.getWidth() / 2.0) <= 1
            && Math.abs(card.getCenterY() - layer.getHeight() / 2.0) <= 1,
        card.x + card.width == room.x + room.width - Theme.GAP_L
            && card.y + card.height == room.y + room.height - window.cardLift(),
        labels(layer),
        buttons(layer).map(b -> b.getText()).toList(),
        // wherever the focus is in the window, not only on the button
        buttons(layer)
            .filter(
                b ->
                    b.getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                            .get(
                                javax.swing.KeyStroke.getKeyStroke(
                                    java.awt.event.KeyEvent.VK_ENTER, 0))
                        != null)
            .map(b -> b.getText())
            .toList(),
        layer.ringBounds());
  }

  private static boolean holds(final MapMakerWindow window) throws Exception {
    final AtomicBoolean holds = new AtomicBoolean();
    SwingUtilities.invokeAndWait(
        () -> {
          final Tutorial tutorial = window.tutorial().orElseThrow();
          holds.set(
              Tutorial.LESSONS.get(tutorial.lesson()).checks().stream()
                  .allMatch(c -> c.holds().test(tutorial)));
        });
    return holds.get();
  }

  @DisplayName("The card folds to one line with its lesson, and opens again")
  @Test
  void cardFolds() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Folds").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final AtomicReference<List<String>> foldedTexts = new AtomicReference<>();
      final AtomicReference<List<String>> foldedButtons = new AtomicReference<>();
      final AtomicBoolean openAgain = new AtomicBoolean();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            start(tutorial);
            tutorial.fold();
            foldedTexts.set(labels(tutorial.card()));
            foldedButtons.set(buttons(tutorial.card()).map(b -> b.getText()).toList());
            tutorial.fold();
            openAgain.set(!tutorial.isFolded());
          });

      // then
      assertThat(foldedTexts.get())
          .as("one line: the lesson, words to drag the card by")
          .containsExactly(
              "Lesson " + (LAND + 1) + " of " + PART_1 + " · Paint the land");
      assertThat(foldedButtons.get()).as("and the small way to open it").containsExactly("▴");
      assertThat(openAgain.get()).as("open again").isTrue();
    } finally {
      close(window);
    }
  }

  private static List<String> labels(final java.awt.Container in) {
    final List<String> found = new java.util.ArrayList<>();
    for (final java.awt.Component each : in.getComponents()) {
      if (each instanceof javax.swing.JLabel label) {
        found.add(label.getText());
      } else if (each instanceof java.awt.Container inner) {
        found.addAll(labels(inner));
      }
    }
    return found;
  }

  @DisplayName(
      "Saved after its sea zones and opened again, the tutorial goes on after Sea zones, though"
          + " the lines drawn are known only while the map is open")
  @Test
  void resumesAfterSeaZones() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: lessons 2 to 4 done by Do it for me, saved
    final MapProject.NewMap made = givenWizard("SeaZones").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      for (int lesson = LAND; lesson <= SEA_ZONES; lesson++) {
        doItForMe(window, lesson);
      }
      final AtomicBoolean saved = new AtomicBoolean();
      SwingUtilities.invokeAndWait(() -> saved.set(window.save()));
      final Path xml = made.project().getXmlFile().orElseThrow();

      // when
      final AtomicReference<Optional<Integer>> lesson = new AtomicReference<>();
      SwingUtilities.invokeAndWait(
          () -> {
            window.showProject(open(xml));
          });
      // also once the areas, looked for in the background, are known
      for (int i = 0; i < 40; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().ifPresent(Tutorial::update));
      }
      SwingUtilities.invokeAndWait(
          () -> lesson.set(window.tutorial().filter(Tutorial::isShown).map(Tutorial::lesson)));

      // then
      assertThat(saved.get()).as("saved").isTrue();
      assertThat(lesson.get().orElseThrow())
          .as("after Sea zones, not back at it")
          .isGreaterThan(SEA_ZONES);
    } finally {
      close(window);
    }
  }

  @DisplayName("A lesson skipped stays skipped over an undo and when the map opens again")
  @Test
  void skippedStaysSkipped() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the painting lessons skipped
    final MapProject.NewMap made = givenWizard("Skipped").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final Path xml = made.project().getXmlFile().orElseThrow();
      final AtomicInteger afterUndo = new AtomicInteger();
      final AtomicReference<Optional<Integer>> reopened = new AtomicReference<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            start(tutorial);
            tutorial.skip();
            tutorial.skip();
            tutorial.skip();
            window.project().undo();
            tutorial.update();
            afterUndo.set(tutorial.lesson());
            window.showProject(open(xml));
            reopened.set(window.tutorial().filter(Tutorial::isShown).map(Tutorial::lesson));
          });

      // then
      assertThat(afterUndo.get()).as("not opened again by the undo").isEqualTo(JOIN);
      assertThat(reopened.get()).as("nor when the map opens again").contains(JOIN);
    } finally {
      close(window);
    }
  }

  private static MapProject open(final Path xml) {
    try {
      return MapProject.open(xml);
    } catch (final Exception e) {
      throw new IllegalStateException(e);
    }
  }

  @DisplayName(
      "Quit leaves the map as it is and the tutorial off when it opens again; the File menu goes"
          + " on with it")
  @Test
  void quitLeavesTheMap() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Quit").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final AtomicReference<MapFiles> filesBefore = new AtomicReference<>();
      final AtomicBoolean shownAfterQuit = new AtomicBoolean(true);
      final AtomicReference<Optional<Tutorial>> reopened = new AtomicReference<>();
      final AtomicReference<MapFiles> filesAfter = new AtomicReference<>();
      final AtomicReference<Optional<Integer>> fromMenu = new AtomicReference<>();
      final Path xml = made.project().getXmlFile().orElseThrow();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            start(tutorial);
            filesBefore.set(window.project().getFiles());
            tutorial.quit();
            shownAfterQuit.set(tutorial.isShown());
            filesAfter.set(window.project().getFiles());
            try {
              window.showProject(MapProject.open(xml));
            } catch (final Exception e) {
              throw new IllegalStateException(e);
            }
            reopened.set(window.tutorial());
            Stream.of(window.fileMenu().getComponents())
                .filter(JMenuItem.class::isInstance)
                .map(JMenuItem.class::cast)
                .filter(item -> item.getText().equals(Tutorial.MENU_TITLE + "…"))
                .findFirst()
                .orElseThrow()
                .doClick();
            fromMenu.set(window.tutorial().filter(Tutorial::isShown).map(Tutorial::lesson));
          });

      // then
      assertThat(shownAfterQuit.get()).as("the card gone").isFalse();
      assertThat(filesAfter.get()).as("the map as it was").isSameAs(filesBefore.get());
      assertThat(reopened.get()).as("not shown on its map again").isEmpty();
      assertThat(fromMenu.get())
          .as("File › Tutorial goes on where it was quit")
          .contains(LAND);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Do it for me runs every lesson of both parts: part 1 ends with its card, Your map is"
          + " drawn, Make it playable begins part 2, and the map ends saved, every step of the"
          + " guide done, Check without a problem, at the closing card")
  @Test
  void doItForMeRunsEveryLesson() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Every").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      // when: Start, then each lesson by Do it for me, or Next where it is done already
      givenStarted(window);
      final java.util.Map<String, Looked> looked = new java.util.LinkedHashMap<>();
      for (int lesson = LAND; lesson <= DONE; lesson++) {
        doItForMe(window, lesson);
      }
      // part 1's end: its card in the middle, with what was made and the two ways on
      final AtomicReference<Shown> drawn = new AtomicReference<>();
      final AtomicBoolean isDrawn = new AtomicBoolean();
      final AtomicBoolean joined = new AtomicBoolean();
      final AtomicReference<Shown> firstOfPart2 = new AtomicReference<>();
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial shown = window.tutorial().orElseThrow();
            isDrawn.set(shown.isDrawn());
            drawn.set(shown(window));
            joined.set(
                window.project().getFiles().polygons().getOrDefault("Spain", List.of()).size()
                    > 1);
            buttons(shown.card())
                .filter(b -> "Make it playable ›".equals(b.getText()))
                .findFirst()
                .orElseThrow()
                .doClick();
            firstOfPart2.set(shown(window));
          });
      for (int lesson = PAINT; lesson < LAST; lesson++) {
        if (List.of(PAINT, INCOME, FACTORIES).contains(lesson)) {
          final Looked at = lookedAt(window);
          looked.put(at.title(), at);
        }
        doItForMe(window, lesson);
      }
      final int last = lesson(window);
      final AtomicReference<Tutorial> tutorial = new AtomicReference<>();
      SwingUtilities.invokeAndWait(() -> tutorial.set(window.tutorial().orElseThrow()));
      SwingUtilities.invokeAndWait(() -> tutorial.get().doIt());
      final AtomicBoolean checked = new AtomicBoolean();
      for (int i = 0; i < 600 && !checked.get(); i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> checked.set(isChecked(window)));
      }
      final AtomicReference<List<String>> problems = new AtomicReference<>();
      final AtomicReference<List<MapGuide.Step>> steps = new AtomicReference<>();
      final AtomicBoolean saved = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () -> {
            problems.set(
                window.project().problems().stream().map(MapChecks.Problem::text).toList());
            steps.set(
                MapGuide.steps(window.project()).stream()
                    .filter(s -> s.id() != MapGuide.Step.Id.CHECK)
                    .toList());
            saved.set(!window.project().hasUnsavedChanges());
            checked.set(window.checkedWithoutProblems());
          });
      final AtomicReference<List<String>> withoutIncome = new AtomicReference<>();
      final AtomicReference<List<String>> withoutFactory = new AtomicReference<>();
      final AtomicReference<List<String>> producers = new AtomicReference<>();
      final AtomicReference<Shown> endNew = new AtomicReference<>();
      final AtomicReference<Shown> end = new AtomicReference<>();
      final AtomicReference<List<String>> linksWithoutTool = new AtomicReference<>();
      SwingUtilities.invokeAndWait(
          () -> {
            final org.triplea.map.data.elements.Game game = window.project().game();
            withoutIncome.set(Tutorial.withoutIncome(game));
            withoutFactory.set(Tutorial.withoutFactory(game));
            producers.set(Tutorial.producers(game));
            // Play is the map maker's: skipped here, the closing card shows
            tutorial.get().skip();
            endNew.set(shown(window));
            tutorial.get().gotIt();
            end.set(shown(window));
            linksWithoutTool.set(
                Tutorial.NEEDS.stream()
                    .map(Tutorial.Need::link)
                    .filter(link -> !"Check".equals(link) && !window.hasTool(link))
                    .toList());
          });

      // then
      assertThat(isDrawn.get()).as("after Done part 1 is over: its end card").isTrue();
      assertThat(drawn.get().centered()).as("in the middle of the window").isTrue();
      assertThat(drawn.get().labels())
          .as("what was made")
          .contains("Draw your map · Done", "Your map is drawn")
          .anyMatch(l -> l.matches(".*It has \\d+ territories and \\d+ sea zones\\..*"));
      assertThat(drawn.get().buttons())
          .as("the two ways on")
          .contains("Later", "Make it playable ›");
      assertThat(joined.get())
          .as("Mallorca joined: Done made Spain one territory with more than one outline")
          .isTrue();
      assertThat(firstOfPart2.get().labels())
          .as("part 2 begins with Paint, counted within the part")
          .contains("Make it playable · Lesson 1 of " + PART_2, "Paint");
      assertThat(firstOfPart2.get().buttons())
          .as("no way back into part 1")
          .doesNotContain("Back");
      assertThat(last).as("the last lesson, Check, save, play, reached").isEqualTo(LAST);
      assertThat(Tutorial.LESSONS.get(LAST).title())
          .as("which it is")
          .isEqualTo("Check, save, play");
      assertThat(steps.get())
          .as("every step of the guide before Check done")
          .allMatch(MapGuide.Step::done);
      assertThat(saved.get()).as("saved").isTrue();
      assertThat(problems.get()).as("no problem known").isEmpty();
      assertThat(checked.get()).as("Check ran and found no problem").isTrue();
      assertThat(looked.keySet())
          .as("the lessons on Paint, income and factories, in the tools after Done")
          .containsExactly("Paint", "Income", "Factories");
      assertThat(looked.values())
          .as("each open when it shows, its control or the way to it there for the ring")
          .allMatch(at -> !at.holds() && at.found());
      assertThat(looked.values().stream().map(Looked::target).limit(2))
          .as("Paint ▾ above the map for the first two")
          .containsExactly(Optional.of("Paint"), Optional.of("Paint"));
      assertThat(withoutIncome.get()).as("Do it for me gave every nation income").isEmpty();
      assertThat(producers.get()).as("the game's unit type that produces").contains("factory");
      assertThat(withoutFactory.get()).as("and a factory in each capital").isEmpty();
      assertThat(endNew.get().centered()).as("the closing card first in the middle").isTrue();
      assertThat(endNew.get().labels())
          .as("part 2's end")
          .contains("Make it playable · Done");
      assertThat(end.get().labels())
          .as("what a playable game needs: ✓ what the map has, • what the editor cannot tell")
          .contains(
              "What a playable game needs",
              "✓ Nations with land and capitals",
              "✓ Income",
              "✓ Units at the start",
              "✓ Factories and buying",
              "• Turn order",
              "✓ Connections",
              "• Victory",
              "• Game options",
              "✓ Check and Play");
      assertThat(end.get().buttons())
          .as("each with the link to its tool, then Close")
          .contains(
              "Territories ›",
              "Production ›",
              "Turn order ›",
              "Connections ›",
              "Objectives ›",
              "Game options ›",
              "Check ›",
              "Close");
      assertThat(linksWithoutTool.get()).as("every link names a tool the window has").isEmpty();
    } finally {
      close(window);
    }
  }

  /**
   * A lesson as it shows after Got it: whether done, the control it asks for, and whether that or
   * the way to it is there to ring.
   */
  private record Looked(String title, boolean holds, boolean found, Optional<String> target) {}

  private static Looked lookedAt(final MapMakerWindow window) throws Exception {
    final AtomicReference<Looked> looked = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final Tutorial tutorial = window.tutorial().orElseThrow();
          tutorial.gotIt();
          final Tutorial.Lesson lesson = Tutorial.LESSONS.get(tutorial.lesson());
          final Optional<String> target = lesson.checks().getFirst().target().apply(tutorial);
          looked.set(
              new Looked(
                  lesson.title(),
                  tutorial.lessonHolds(),
                  target
                      .flatMap(tutorial::find)
                      .or(() -> lesson.way().flatMap(way -> tutorial.find(way.target())))
                      .isPresent(),
                  target));
        });
    return looked.get();
  }

  @DisplayName(
      "After Welcome three cards show around: the template, the tools, the steps, each in the"
          + " middle with Got it and a ring around what it tells about")
  @Test
  void rundownShowsAround() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Rundown").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final List<String> titles = new java.util.ArrayList<>();
      final List<Shown> cards = new java.util.ArrayList<>();
      final List<Boolean> around = new java.util.ArrayList<>();
      final AtomicInteger after = new AtomicInteger();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            tutorial.gotIt();
            for (final List<java.awt.Component> told :
                List.of(
                    List.<java.awt.Component>of(draw.referenceLine()),
                    window.mapToolbar(),
                    draw.stepRows())) {
              titles.add(Tutorial.LESSONS.get(tutorial.lesson()).title());
              final Shown shown = shown(window);
              cards.add(shown);
              around.add(
                  told.stream()
                      .map(
                          c ->
                              SwingUtilities.convertRectangle(
                                  c.getParent(), c.getBounds(), tutorial.card()))
                      .allMatch(
                          bounds -> shown.ring().filter(r -> r.intersects(bounds)).isPresent()));
              tutorial.gotIt();
            }
            after.set(tutorial.lesson());
          });

      // then
      assertThat(titles)
          .as("the rundown's cards, in their order")
          .containsExactly("The template", "The tools", "The steps");
      assertThat(cards)
          .as("each in the middle with Got it, and nothing to do")
          .allMatch(
              card ->
                  card.centered()
                      && card.buttons().contains("Got it")
                      && card.labels().stream().noneMatch(l -> l.startsWith("○")));
      assertThat(around)
          .as("one ring around the Reference line, the toolbar with its sentence, all five steps")
          .containsExactly(true, true, true);
      assertThat(after.get()).as("Got it moves on, to Paint the land").isEqualTo(LAND);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Sea zones teaches one way, the points: its words and its ring never lead to Grid")
  @Test
  void seaZonesLessonIsThePointsWay() {
    // given
    final Tutorial.Lesson lesson = Tutorial.LESSONS.get(SEA_ZONES);

    // then
    assertThat(lesson.title()).as("the lesson").isEqualTo("Sea zones");
    assertThat(lesson.text() + " " + lesson.why())
        .as("Fill sea's preview with its count, Apply, then Cell size; no grid")
        .contains("Fill sea", "preview", "counts", "Cell size", "Apply")
        .doesNotContainIgnoringCase("grid");
    assertThat(lesson.checks().stream().skip(1).map(check -> check.target().apply(null)))
        .as("after the sea it needs, the ring goes to the step, then Fill sea, then Apply")
        .containsExactly(
            Optional.of("Step 3: Sea zones"), Optional.of("Fill sea"), Optional.of("Apply"));
  }

  @DisplayName(
      "A map kept by the tutorial of 13 lessons goes on at its lesson, found by its title, with"
          + " what it skipped; lessons new before it count as skipped, so nothing throws it"
          + " back; one that reached the end stays at the end")
  @Test
  void progressOfThirteenLessonsGoesOn() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: progress as the tutorial of 13 lessons kept it: at Sea zones, its lesson 5, the three
    // lessons before skipped
    final MapProject.NewMap made = givenWizard("Thirteen").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final Path xml = made.project().getXmlFile().orElseThrow();
      final java.util.prefs.Preferences kept =
          java.util.prefs.Preferences.userNodeForPackage(Tutorial.class).node("tutorial");
      final String key = DrawEditor.mapKey(made.project()).orElseThrow();
      final AtomicReference<Optional<String>> lesson = new AtomicReference<>();
      final AtomicReference<String> skipped = new AtomicReference<>();
      final AtomicBoolean leftAfterEnd = new AtomicBoolean(true);

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            kept.putInt(key, 4);
            kept.put(key + ".skipped", "1,2,3");
            kept.remove(key + ".counting");
            window.showProject(open(xml));
            lesson.set(
                window
                    .tutorial()
                    .filter(Tutorial::isShown)
                    .map(tutorial -> Tutorial.LESSONS.get(tutorial.lesson()).title()));
            skipped.set(kept.get(key + ".skipped", ""));
            kept.putInt(key, 13);
            kept.remove(key + ".counting");
            leftAfterEnd.set(Tutorial.hasLessonsLeft(window.project()));
          });

      // then
      assertThat(lesson.get()).as("the same lesson, by its new number").contains("Sea zones");
      assertThat(skipped.get())
          .as("the lessons skipped, by their new numbers: Paint the land to Divide a country,"
              + " and those new before Sea zones: the rundown's three and Join an island")
          .isEqualTo("1,2,3," + LAND + "," + BORDERS + "," + DIVIDE + "," + JOIN);
      assertThat(leftAfterEnd.get())
          .as("all 13 done is all done: no lesson left, the map opens without the tutorial")
          .isFalse();
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Progress kept by the tutorial of 19 lessons goes into the two parts by its lesson's title:"
          + " a map past Done is in part 2, skipped stays skipped, the end the end")
  @Test
  void progressOfNineteenLessonsGoesIntoTheParts() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the tutorial's map; what is kept is read whatever is drawn
    final MapProject.NewMap made = givenWizard("Nineteen").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final Path xml = made.project().getXmlFile().orElseThrow();
      final java.util.prefs.Preferences kept =
          java.util.prefs.Preferences.userNodeForPackage(Tutorial.class).node("tutorial");
      final String key = DrawEditor.mapKey(made.project()).orElseThrow();
      final List<Object> seen = new java.util.ArrayList<>();

      // when: at Nations, its lesson 11 then, A look skipped; at Sea zones; at the end
      SwingUtilities.invokeAndWait(
          () -> {
            kept.putInt(key, 10);
            kept.put(key + ".skipped", "8");
            kept.putInt(key + ".counting", 2);
            kept.remove(key + ".part2");
            window.showProject(open(xml));
            final Tutorial shown = window.tutorial().orElseThrow();
            seen.add(Tutorial.LESSONS.get(shown.lesson()).title());
            seen.add(shown.isDrawn());
            seen.add(kept.get(key + ".skipped", ""));
            shown.update();
            seen.add(Tutorial.LESSONS.get(shown.lesson()).title());
            kept.putInt(key, 19);
            kept.putInt(key + ".counting", 2);
            seen.add(Tutorial.hasLessonsLeft(window.project()));
          });

      // then
      assertThat(seen)
          .as("Nations, in part 2 and not at part 1's end card; A look skipped as it was, and"
              + " Join an island and Paint, which now come before it; still there after a look"
              + " at the map; all 19 done is all done")
          .containsExactly("Nations", false, JOIN + ",9," + PAINT, "Nations", false);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Every lesson says what to do in at most three lines of its card, and its new card in the"
          + " middle, which also says why, in at most four")
  @Test
  void lessonsAreShort() throws Exception {
    // a line's width is the font's: wider ones, eg on Linux, wrap earlier
    org.junit.jupiter.api.Assumptions.assumeTrue(
        System.getProperty("os.name").startsWith("Windows"), "the width is Windows' fonts'");
    // given
    final List<String> long3 = new java.util.ArrayList<>();
    final List<String> long4 = new java.util.ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          for (final Tutorial.Lesson lesson : Tutorial.LESSONS) {
            final int[] lines = Tutorial.lines(lesson);
            if (lines[0] > 3) {
              long3.add(lesson.title() + ": " + lines[0]);
            }
            if (lines[1] > 4) {
              long4.add(lesson.title() + ": " + lines[1]);
            }
          }
        });

    // then
    assertThat(long3).as("lessons over three lines at their place").isEmpty();
    assertThat(long4).as("lessons over four lines in the middle").isEmpty();
    assertThat(Tutorial.LESSONS)
        .as("each says why, on its new card")
        .allMatch(lesson -> !lesson.why().isBlank());
  }

  @DisplayName(
      "Every lesson that asks for a control says where it is, in the same few words everywhere;"
          + " its checks read as what to do, short enough for the card")
  @Test
  void lessonsSayWhere() {
    // given
    final List<Tutorial.Lesson> asking =
        Tutorial.LESSONS.stream().filter(lesson -> !lesson.checks().isEmpty()).toList();

    // then
    assertThat(asking)
        .as("each names one of the places: " + Tutorial.PLACES)
        .allSatisfy(
            lesson ->
                assertThat(lesson.text().toLowerCase(java.util.Locale.ROOT))
                    .as(lesson.title())
                    .containsAnyOf(Tutorial.PLACES.toArray(String[]::new)));
    assertThat(asking.stream().flatMap(lesson -> lesson.checks().stream()))
        .as("a check is one line of the card")
        .allSatisfy(check -> assertThat(check.text()).as(check.text()).hasSizeLessThan(42));
  }

  @DisplayName(
      "Well done is said of the lesson just finished, in a toast; the next lesson's card has no"
          + " such line, and counts its lesson within the part under the part's name")
  @Test
  void wellDoneBelongsToTheLessonDone() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("WellDone").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      final AtomicReference<Shown> before = new AtomicReference<>();
      final AtomicReference<Shown> next = new AtomicReference<>();
      final AtomicReference<String> told = new AtomicReference<>();
      SwingUtilities.invokeAndWait(() -> before.set(shown(window)));

      // when: the land painted, its lesson done
      SwingUtilities.invokeAndWait(
          () -> {
            window.tutorial().orElseThrow().gotIt();
            window.tutorial().orElseThrow().doIt();
          });
      for (int i = 0; i < 300 && lesson(window) == LAND; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().update());
      }
      SwingUtilities.invokeAndWait(
          () -> {
            next.set(shown(window));
            told.set(
                Toast.shown(window.getLayeredPane())
                    .map(toast -> window.getRootPane().getAccessibleContext())
                    .map(javax.accessibility.AccessibleContext::getAccessibleDescription)
                    .orElse(""));
          });

      // then
      assertThat(before.get().labels())
          .as("the part's name and the lesson within the part")
          .contains("Draw your map · Lesson " + (LAND + 1) + " of " + PART_1);
      assertThat(told.get()).as("the toast").isEqualTo("✓ Well done: Paint the land");
      assertThat(next.get().labels())
          .as("the next lesson's card: its own title, no Well done above it")
          .contains("Draw the borders")
          .noneMatch(l -> l.contains("Well done"));
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Join an island: the template has Mallorca as Spain's; the ring goes to Join until it is"
          + " on; Do it for me makes the island part of Spain, by the areas Done would make")
  @Test
  void joinsAnIsland() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: land, borders and Catalonia drawn
    final MapProject.NewMap made = givenWizard("Join").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      for (int lesson = LAND; lesson < JOIN; lesson++) {
        doItForMe(window, lesson);
      }
      final List<Object> seen = new java.util.ArrayList<>();
      final Tutorial.Check check = Tutorial.LESSONS.get(JOIN).checks().getLast();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final java.awt.Point island = tutorial.onMap(2.95, 39.62);
            seen.add(
                Tutorial.template(Tutorial.SHEET)
                    .countryAt()[island.y * Tutorial.SHEET.width + island.x]);
            tutorial.gotIt();
            seen.add(check.holds().test(tutorial));
            seen.add(check.target().apply(tutorial));
            seen.add(tutorial.find("Join").isPresent());
            window.drawing().orElseThrow().chooseJoin();
            seen.add(check.target().apply(tutorial));
          });
      doItForMe(window, JOIN);
      SwingUtilities.invokeAndWait(
          () -> seen.add(check.holds().test(window.tutorial().orElseThrow())));

      // then
      assertThat(seen)
          .as("Spain's in the template (1); open, the ring on Join, which is above the map; with"
              + " Join on it goes to the pill, as the clicks are the map's; after Do it for me"
              + " Mallorca is Spain's")
          .containsExactly(
              (byte) 1, false, Optional.of("Join"), true, Optional.of(Tutorial.PILL), true);
      assertThat(lesson(window)).as("and the lesson is done").isEqualTo(SEA_ZONES);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Later on part 1's end card leaves the map with Home shown; the start page then offers"
          + " Part 2 for it, and the File menu's part 2 begins it; while a map is drawn the menu's"
          + " part 2 is off")
  @Test
  void laterLeavesPartTwoToBeBegun() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Later").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      final Path xml = made.project().getXmlFile().orElseThrow();
      final List<Object> seen = new java.util.ArrayList<>();
      SwingUtilities.invokeAndWait(
          () -> {
            seen.add(part2Item(window).isEnabled());
            seen.add(Tutorial.waitsForPart2(xml));
          });
      givenStarted(window);
      for (int lesson = LAND; lesson <= DONE; lesson++) {
        doItForMe(window, lesson);
      }

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            buttons(tutorial.card())
                .filter(b -> "Later".equals(b.getText()))
                .findFirst()
                .orElseThrow()
                .doClick();
            seen.add(tutorial.isShown());
            seen.add(Tutorial.waitsForPart2(xml));
            final StartPage start =
                new StartPage(
                    () -> {},
                    () -> {},
                    () -> {},
                    () -> seen.add("a new tutorial"),
                    game -> seen.add("part 2 of " + game.getFileName()),
                    game -> {},
                    List.of(xml));
            final javax.swing.JComponent card =
                cards(start)
                    .filter(
                        c ->
                            "Part 2: make it playable…"
                                .equals(c.getAccessibleContext().getAccessibleName()))
                    .findFirst()
                    .orElseThrow();
            seen.add(card.getAccessibleContext().getAccessibleDescription());
            for (final java.awt.event.MouseListener listener : card.getMouseListeners()) {
              listener.mouseClicked(
                  new java.awt.event.MouseEvent(
                      card, java.awt.event.MouseEvent.MOUSE_CLICKED, 0, 0, 5, 5, 1, false));
            }
            buttons(card)
                .filter(b -> "Start a new tutorial".equals(b.getText()))
                .findFirst()
                .orElseThrow()
                .doClick();
            seen.add(part2Item(window).isEnabled());
            part2Item(window).doClick();
            seen.add(window.tutorial().filter(Tutorial::isShown).map(Tutorial::lesson));
            seen.add(window.tutorial().orElseThrow().isDrawn());
            seen.add(Tutorial.waitsForPart2(xml));
          });

      // then
      assertThat(seen)
          .as("while drawing no part 2, nor waited for; after Later the card is gone and part 2"
              + " waited for: the start page's card names the map and begins it, and its quiet"
              + " link starts a new tutorial; the File menu's"
              + " item is on and begins part 2 at Paint, which is then no longer waited for")
          .containsExactly(
              false,
              false,
              false,
              true,
              "The tutorial goes on with Later",
              "part 2 of " + xml.getFileName(),
              "a new tutorial",
              true,
              Optional.of(PAINT),
              false,
              false);
    } finally {
      close(window);
    }
  }

  private static JMenuItem part2Item(final MapMakerWindow window) {
    return Stream.of(window.fileMenu().getComponents())
        .filter(JMenuItem.class::isInstance)
        .map(JMenuItem.class::cast)
        .filter(item -> item.getText().equals(Tutorial.PLAY_MENU_TITLE + "…"))
        .findFirst()
        .orElseThrow();
  }

  private static Stream<javax.swing.JComponent> cards(final java.awt.Container in) {
    return Stream.of(in.getComponents())
        .flatMap(
            c ->
                Stream.concat(
                    c instanceof javax.swing.JComponent j ? Stream.of(j) : Stream.empty(),
                    c instanceof java.awt.Container inner ? cards(inner) : Stream.empty()));
  }

  @DisplayName(
      "Part 2 runs on any saved map with territories, from the File menu: it begins at Paint,"
          + " its lessons read the map open, and nothing of part 1 opens")
  @Test
  void partTwoRunsOnAnyMap() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: a map of its own with territories and two nations, never the tutorial's
    final MapProject map =
        MapProject.newMap("Isles", MapPictureTest.givenPicture(), List.of("Red", "Blue"), folder)
            .project();
    final AtomicReference<MapMakerWindow> made = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          made.set(new MapMakerWindow());
          made.get().pack();
          made.get().setSize(1440, 900);
          made.get().showProject(map);
          made.get().validate();
        });
    final MapMakerWindow window = made.get();
    try {
      final List<Object> seen = new java.util.ArrayList<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            seen.add(window.tutorial().isPresent());
            part2Item(window).doClick();
            final Tutorial tutorial = window.tutorial().orElseThrow();
            seen.add(tutorial.lesson());
            seen.add(shown(window).labels().contains("Make it playable · Lesson 1 of " + PART_2));
            tutorial.skip();
            tutorial.update();
            seen.add(tutorial.lesson());
            seen.add(tutorial.lessonHolds());
          });

      // then
      assertThat(seen)
          .as("no tutorial at first; then Paint, lesson 1 of part 2; after it Nations, done"
              + " already as the map has two, and still there after a look at the map")
          .containsExactly(false, PAINT, true, NATIONS, true);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "The card at its place is narrow and lies beside the sheet, which is fitted into the room"
          + " left of it; wherever it is dragged, also folded, it never covers the zoom")
  @Test
  void cardLeavesTheSheetAndTheZoomFree() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // a window cannot be bigger than the screen, eg GitHub's Windows runner's 1024 × 768
    org.junit.jupiter.api.Assumptions.assumeTrue(
        java.awt.Toolkit.getDefaultToolkit().getScreenSize().width >= 1440
            && java.awt.Toolkit.getDefaultToolkit().getScreenSize().height >= 900,
        "the screen holds a window of 1440 × 900");
    // given: Paint the land's card at its place
    final MapProject.NewMap made = givenWizard("Beside").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      final List<Object> seen = new java.util.ArrayList<>();
      // the map is fitted once its layout is done
      SwingUtilities.invokeAndWait(() -> {});
      SwingUtilities.invokeAndWait(() -> {});

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            tutorial.gotIt();
            window.validate();
            tutorial.update();
            final TutorialCard layer = tutorial.card();
            final MapCanvas canvas =
                cards(window.getContentPane())
                    .filter(MapCanvas.class::isInstance)
                    .map(MapCanvas.class::cast)
                    .findFirst()
                    .orElseThrow();
            final java.awt.Rectangle sheet =
                SwingUtilities.convertRectangle(canvas.getParent(), canvas.getBounds(), layer);
            // its words' width, with what its row of buttons needs
            seen.add(layer.card().getWidth() <= TutorialCard.WIDTH + 12);
            seen.add(sheet.width > 0 && !sheet.intersects(layer.card().getBounds()));
            final java.awt.Rectangle zoom = window.zoomIn(layer).orElseThrow();
            seen.add(zoom.intersects(layer.card().getBounds()));
            // dragged onto the zoom, open and folded
            final javax.swing.JComponent handle =
                cards(layer.card())
                    .filter(c -> c instanceof javax.swing.JLabel l && l.getText().contains("Lesson"))
                    .findFirst()
                    .orElseThrow();
            drag(handle, zoom.x - layer.card().getX(), zoom.y - layer.card().getY());
            seen.add(zoom.intersects(layer.card().getBounds()));
            tutorial.fold();
            seen.add(window.zoomIn(layer).orElseThrow().intersects(layer.card().getBounds()));
            tutorial.fold();
          });

      // then
      assertThat(seen)
          .as("narrow; the sheet beside it; the zoom free at its place, dragged onto it and"
              + " folded there")
          .containsExactly(true, true, false, false, false);
    } finally {
      // the card's place is the session's: back for the tests after this one
      TutorialCard.backToItsPlace();
      close(window);
    }
  }

  private static void drag(final java.awt.Component handle, final int dx, final int dy) {
    for (final int[] event :
        new int[][] {
          {java.awt.event.MouseEvent.MOUSE_PRESSED, 2, 2},
          {java.awt.event.MouseEvent.MOUSE_DRAGGED, 2 + dx, 2 + dy},
          {java.awt.event.MouseEvent.MOUSE_RELEASED, 2 + dx, 2 + dy}
        }) {
      handle.dispatchEvent(
          new java.awt.event.MouseEvent(
              handle,
              event[0],
              System.currentTimeMillis(),
              java.awt.event.InputEvent.BUTTON1_DOWN_MASK,
              event[1],
              event[2],
              1,
              false,
              java.awt.event.MouseEvent.BUTTON1));
    }
  }

  // Draw the borders' check on Spain's name
  private static final Tutorial.Check SPAIN = Tutorial.LESSONS.get(BORDERS).checks().get(2);

  private static boolean divided(final MapMakerWindow window) throws Exception {
    final AtomicBoolean divided = new AtomicBoolean();
    SwingUtilities.invokeAndWait(
        () -> divided.set(window.tutorial().orElseThrow().landDivided()));
    return divided.get();
  }

  @DisplayName(
      "Sea zones is not done by Fill sea's preview, though the template's lake at Andorra is a"
          + " second water: the ring then goes to Apply, and Apply's zones end the lesson")
  @Test
  void seaZonesWaitForApply() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the map drawn up to Join an island
    final MapProject.NewMap made = givenWizard("Preview").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      for (int lesson = LAND; lesson < SEA_ZONES; lesson++) {
        doItForMe(window, lesson);
      }
      final List<Object> seen = new java.util.ArrayList<>();
      final AtomicBoolean held = new AtomicBoolean();

      // when: step 3 and Fill sea, the areas found meanwhile
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor draw = window.drawing().orElseThrow();
            window.tutorial().orElseThrow().gotIt();
            draw.chooseStep(DrawEditor.Step.SEA_ZONES);
            draw.proposeFill(MapPicture.Surface.SEA);
            draw.whenHeld(() -> held.set(true));
          });
      for (int i = 0; i < 100 && !held.get(); i++) {
        Thread.sleep(100);
      }
      for (int i = 0; i < 20; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().update());
      }
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            seen.add(tutorial.lesson());
            seen.add(!draw.proposedPoints().isEmpty());
            seen.add(
                Tutorial.LESSONS.get(SEA_ZONES).checks().stream()
                    .map(check -> check.holds().test(tutorial))
                    .toList());
            seen.add(tutorial.find("Apply").isPresent());
            draw.applyProposal();
          });
      for (int i = 0; i < 300 && lesson(window) == SEA_ZONES; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().update());
      }

      // then
      assertThat(seen)
          .as("still Sea zones with its preview: sea there, the step open, the preview there, the"
              + " sea not divided; Apply in the pill for the ring")
          .containsExactly(SEA_ZONES, true, List.of(true, true, true, false), true);
      assertThat(lesson(window)).as("after Apply the lesson is done").isEqualTo(SEA_ZONES + 1);
    } finally {
      close(window);
    }
  }

  /**
   * The lesson shown and where its ring is: the control its first open check asks for, " by
   * way" when that is not in view and the way to it is ringed, " NO RING" when nothing is.
   */
  private static String ringed(final MapMakerWindow window) throws Exception {
    final AtomicReference<String> ringed = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final Tutorial tutorial = window.tutorial().orElseThrow();
          window.validate();
          tutorial.update();
          if (tutorial.lesson() >= Tutorial.LESSONS.size() || tutorial.isDrawn()) {
            ringed.set("end");
            return;
          }
          final Tutorial.Lesson lesson = Tutorial.LESSONS.get(tutorial.lesson());
          if (tutorial.isCentered()) {
            // a new lesson's card in the middle rings nothing to use yet
            ringed.set(lesson.title() + ": none");
            return;
          }
          final Optional<String> name =
              lesson.checks().stream()
                  .filter(check -> !check.holds().test(tutorial))
                  .findFirst()
                  .flatMap(check -> check.target().apply(tutorial));
          final boolean ring =
              tutorial.target().filter(TutorialCard::inView).isPresent()
                  && tutorial.card().ringBounds().isPresent();
          ringed.set(
              lesson.title()
                  + ": "
                  + name.orElse(tutorial.lessonHolds() ? "done" : "none")
                  + (name.flatMap(tutorial::find).isPresent() || name.isEmpty() ? "" : " by way")
                  + (ring || name.isEmpty() ? "" : " NO RING"));
        });
    return ringed.get();
  }

  /** Notes where the ring is in this state, once it is where it is expected or after a wait. */
  private static void ring(
      final MapMakerWindow window,
      final String expected,
      final List<String> seen,
      final List<String> wanted)
      throws Exception {
    for (int i = 0; i < 300 && !ringed(window).equals(expected); i++) {
      Thread.sleep(100);
    }
    wanted.add(expected);
    seen.add(ringed(window));
  }

  private static void onDraw(
      final MapMakerWindow window, final java.util.function.Consumer<DrawEditor> work)
      throws Exception {
    SwingUtilities.invokeAndWait(() -> work.accept(window.drawing().orElseThrow()));
  }

  private static void onTerritories(
      final MapMakerWindow window, final java.util.function.Consumer<TerritoriesEditor> work)
      throws Exception {
    SwingUtilities.invokeAndWait(() -> work.accept(window.territoriesTool().orElseThrow()));
  }

  private static void gotIt(final MapMakerWindow window) throws Exception {
    SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().gotIt());
  }

  /** The area at the place named, as Names' field does, once Draw has found the areas. */
  private static void name(
      final MapMakerWindow window, final double longitude, final double latitude, final String as)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final MapProject map = window.project();
          final DrawAreas found = DrawAreas.of(map, map.getFiles(), Optional.empty());
          window
              .drawing()
              .orElseThrow()
              .nameArea(
                  found
                      .at(window.tutorial().orElseThrow().onMap(longitude, latitude))
                      .orElseThrow(),
                  as);
        });
  }

  @DisplayName(
      "Walked by their own steps, every lesson of both parts has its ring at every state with"
          + " something left to do: on the next control, on the way to it while it is not in"
          + " view, on the pill over the map when the next thing is on the map")
  @Test
  void everyOpenStateHasItsRing() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // a window cannot be bigger than the screen, eg GitHub's Windows runner's 1024 × 768
    org.junit.jupiter.api.Assumptions.assumeTrue(
        java.awt.Toolkit.getDefaultToolkit().getScreenSize().width >= 1440
            && java.awt.Toolkit.getDefaultToolkit().getScreenSize().height >= 900,
        "the screen holds a window of 1440 × 900");
    // given
    final MapProject.NewMap made = givenWizard("Rings").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    final String pill = Tutorial.PILL;
    final List<String> seen = new java.util.ArrayList<>();
    final List<String> wanted = new java.util.ArrayList<>();
    try {
      givenStarted(window);

      // when: Paint the land
      gotIt(window);
      ring(window, "Paint the land: " + pill, seen, wanted);
      onDraw(window, d -> d.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.BRUSH));
      ring(window, "Paint the land: Land", seen, wanted);
      work(window, LAND);
      ring(window, "Draw the borders: none", seen, wanted);

      // Draw the borders: its card new, then step 2, the Pen, another tool
      gotIt(window);
      ring(window, "Draw the borders: Step 2: Territories", seen, wanted);
      onDraw(window, d -> d.chooseStep(DrawEditor.Step.TERRITORIES));
      ring(window, "Draw the borders: " + pill, seen, wanted);
      onDraw(window, d -> d.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER));
      ring(window, "Draw the borders: Pen", seen, wanted);
      work(window, BORDERS);
      ring(window, "Divide a country: none", seen, wanted);
      // the names taken away again: the borders are there, the lesson opens for the names
      SwingUtilities.invokeAndWait(
          () -> window.project().editFiles(files -> files.withNameHints(List.of())));
      ring(window, "Draw the borders: none", seen, wanted);
      gotIt(window);
      ring(window, "Draw the borders: Name territories", seen, wanted);
      onDraw(window, DrawEditor::chooseNames);
      ring(window, "Draw the borders: " + pill, seen, wanted);
      name(window, -3.7, 40.4, "Spain");
      name(window, -8.0, 39.5, "Portugal");
      name(window, 2.5, 47.0, "France");
      ring(window, "Divide a country: none", seen, wanted);

      // Divide a country: the Line, the pill, the naming tool, the pill
      gotIt(window);
      ring(window, "Divide a country: Line", seen, wanted);
      onDraw(window, d -> d.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.LINE));
      ring(window, "Divide a country: " + pill, seen, wanted);
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial t = window.tutorial().orElseThrow();
            final java.awt.image.BufferedImage picture =
                window.project().getFiles().picture().orElseThrow();
            BorderTools.drawSnapped(
                window,
                window.project(),
                picture,
                List.of(t.onMap(0.6, 42.7), t.onMap(1.0, 41.6), t.onMap(0.9, 40.9)),
                MapPicture.lineStyle(picture),
                0.2);
          });
      ring(window, "Divide a country: Name territories", seen, wanted);
      onDraw(window, DrawEditor::chooseNames);
      ring(window, "Divide a country: " + pill, seen, wanted);
      name(window, 2.0, 41.9, "Catalonia");
      ring(window, "Join an island: none", seen, wanted);

      // Join an island: Join, then the pill for both clicks
      gotIt(window);
      ring(window, "Join an island: Join", seen, wanted);
      onDraw(window, DrawEditor::chooseJoin);
      ring(window, "Join an island: " + pill, seen, wanted);
      final AtomicBoolean found = new AtomicBoolean();
      for (int i = 0; i < 300 && !found.get(); i++) {
        Thread.sleep(100);
        onDraw(
            window,
            d -> found.set(d.areas().filter(a -> a.isOf(window.project().getFiles())).isPresent()));
      }
      onDraw(window, d -> d.joinAt(window.tutorial().orElseThrow().onMap(2.95, 39.62)));
      ring(window, "Join an island: " + pill, seen, wanted);
      onDraw(window, d -> d.joinAt(window.tutorial().orElseThrow().onMap(-3.7, 40.4)));
      ring(window, "Sea zones: none", seen, wanted);

      // Sea zones: step 3, Fill sea, Apply
      gotIt(window);
      ring(window, "Sea zones: Step 3: Sea zones", seen, wanted);
      onDraw(window, d -> d.chooseStep(DrawEditor.Step.SEA_ZONES));
      ring(window, "Sea zones: Fill sea", seen, wanted);
      final AtomicBoolean held = new AtomicBoolean();
      onDraw(
          window,
          d -> {
            d.chooseCellSize(250);
            d.proposeFill(MapPicture.Surface.SEA);
            d.whenHeld(() -> held.set(true));
          });
      for (int i = 0; i < 100 && !held.get(); i++) {
        Thread.sleep(100);
      }
      ring(window, "Sea zones: Apply", seen, wanted);
      onDraw(window, DrawEditor::applyProposal);
      ring(window, "A look: none", seen, wanted);

      // A look: step 4, Labels & pictures, Add stamp, the pill
      gotIt(window);
      ring(window, "A look: Step 4: Look", seen, wanted);
      onDraw(window, d -> d.chooseStep(DrawEditor.Step.LOOK));
      ring(window, "A look: Labels & pictures", seen, wanted);
      SwingUtilities.invokeAndWait(
          () ->
              ((javax.swing.AbstractButton)
                      window.tutorial().orElseThrow().find("Labels & pictures").orElseThrow())
                  .doClick());
      ring(window, "A look: Add stamp", seen, wanted);
      onDraw(window, d -> d.startStamp(Labels.Stamp.Kind.CAPITAL));
      ring(window, "A look: " + pill, seen, wanted);
      onDraw(window, d -> d.overlay.clicked(window.tutorial().orElseThrow().onMap(-3.7, 40.4)));
      ring(window, "Done: none", seen, wanted);

      // Done: the header's button; its dialog is modal
      gotIt(window);
      ring(window, "Done: Done: make territories", seen, wanted);
      SwingUtilities.invokeLater(() -> window.tutorial().orElseThrow().doIt());
      answer("Make territories");
      ring(window, "end", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().play());

      // Paint: the sidebar's Territories, then Paint above the map
      gotIt(window);
      ring(window, "Paint: Paint by way", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.showTool("Territories"));
      ring(window, "Paint: Paint", seen, wanted);
      onTerritories(window, tool -> tool.paintPus(3));
      ring(window, "Nations: none", seen, wanted);

      // Nations: the sidebar's Nations, then Add nation
      gotIt(window);
      ring(window, "Nations: Add nation… by way", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.showTool("Nations"));
      ring(window, "Nations: Add nation…", seen, wanted);
      SwingUtilities.invokeAndWait(
          () -> {
            window.project().addNation("Spanish", Optional.empty());
            window.project().addNation("French", Optional.empty());
          });
      ring(window, "Give land: none", seen, wanted);

      // Give land: back to Territories, Paint, then the pill while an owner is painted
      gotIt(window);
      ring(window, "Give land: Paint by way", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.showTool("Territories"));
      ring(window, "Give land: Paint", seen, wanted);
      final List<String> land = new java.util.ArrayList<>();
      SwingUtilities.invokeAndWait(
          () -> {
            final org.triplea.map.data.elements.Game game = window.project().game();
            MapXml.territories(game).stream()
                .filter(name -> !MapXml.isWater(game, name))
                .forEach(land::add);
          });
      final List<String> french = land.stream().filter(name -> name.contains("France")).toList();
      final List<String> spanish = land.stream().filter(name -> !french.contains(name)).toList();
      onTerritories(window, tool -> tool.paintOwner("Spanish"));
      ring(window, "Give land: " + pill, seen, wanted);
      onTerritories(
          window,
          tool -> {
            tool.paintStroke(spanish);
            tool.paintOwner("French");
          });
      ring(window, "Give land: " + pill, seen, wanted);
      onTerritories(window, tool -> tool.paintStroke(french));
      ring(window, "Capitals: none", seen, wanted);

      // Capitals: Paint, then the pill with the Capital brush
      gotIt(window);
      ring(window, "Capitals: Paint", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.followStep(MapGuide.Step.Id.CAPITALS));
      ring(window, "Capitals: " + pill, seen, wanted);
      onTerritories(
          window,
          tool -> {
            tool.clickOnMap("Spain", new java.awt.Point());
            tool.clickOnMap("France", new java.awt.Point());
          });
      ring(window, "Income: none", seen, wanted);

      // Income: Paint, then the pill with the PU brush
      gotIt(window);
      ring(window, "Income: Paint", seen, wanted);
      onTerritories(window, tool -> tool.paintPus(3));
      ring(window, "Income: " + pill, seen, wanted);
      onTerritories(window, tool -> tool.paintStroke(land));
      ring(window, "Units: none", seen, wanted);

      // Units: Select while a brush is on, a territory that needs units, Add units
      gotIt(window);
      ring(window, "Units: Select", seen, wanted);
      onTerritories(
          window,
          tool -> {
            tool.select();
            tool.show("Spain");
          });
      ring(window, "Units: Add units", seen, wanted);
      SwingUtilities.invokeAndWait(
          () ->
              window.project().edit(g -> MapXml.withUnits(g, "Spain", "Spanish", "infantry", 2)));
      ring(window, "Units: ← All territories", seen, wanted);
      onTerritories(window, tool -> tool.show("France"));
      ring(window, "Units: Add units", seen, wanted);
      SwingUtilities.invokeAndWait(
          () ->
              window.project().edit(g -> MapXml.withUnits(g, "France", "French", "infantry", 2)));
      ring(window, "Factories: none", seen, wanted);

      // Factories: the capital chosen, Add units; then the other capital
      gotIt(window);
      ring(window, "Factories: Add units", seen, wanted);
      final String factory = Tutorial.producers(window.project().game()).getFirst();
      SwingUtilities.invokeAndWait(
          () -> window.project().edit(g -> MapXml.withUnits(g, "France", "French", factory, 1)));
      ring(window, "Factories: ← All territories", seen, wanted);
      onTerritories(window, tool -> tool.show("Spain"));
      ring(window, "Factories: Add units", seen, wanted);
      SwingUtilities.invokeAndWait(
          () -> window.project().edit(g -> MapXml.withUnits(g, "Spain", "Spanish", factory, 1)));
      ring(window, "Neighbours: none", seen, wanted);

      // Neighbours: one connection taken away, so there is something to find
      SwingUtilities.invokeAndWait(
          () -> window.project().edit(g -> MapXml.withoutConnection(g, "Spain", "France")));
      gotIt(window);
      ring(window, "Neighbours: Find neighbours again… by way", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.showTool("Connections"));
      ring(window, "Neighbours: Find neighbours again…", seen, wanted);
      work(window, LAST - 1);
      ring(window, "Check, save, play: none", seen, wanted);

      // Check, save, play: the header's three, one after the other
      gotIt(window);
      ring(window, "Check, save, play: Save", seen, wanted);
      SwingUtilities.invokeAndWait(window::save);
      ring(window, "Check, save, play: Check", seen, wanted);
      SwingUtilities.invokeAndWait(() -> window.followStep(MapGuide.Step.Id.CHECK));
      ring(window, "Check, save, play: Play", seen, wanted);

      // then
      assertThat(seen)
          .as("the ring at each state, lesson by lesson (\"none\": the new lesson's card in the"
              + " middle, which rings nothing)")
          .containsExactlyElementsOf(wanted);
    } finally {
      close(window);
    }
  }

  /**
   * What the card asks for now: the lesson's first check not holding, the control its ring goes
   * to, and whether the card says the words of what is missing.
   */
  private record Asked(String check, Optional<String> target, boolean said) {}

  private static Asked asked(final MapMakerWindow window) throws Exception {
    final AtomicReference<Asked> asked = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          final Tutorial tutorial = window.tutorial().orElseThrow();
          // the panel just filled is laid out, as on screen, before the ring looks for its place
          window.validate();
          tutorial.update();
          final Tutorial.Check open =
              Tutorial.LESSONS.get(tutorial.lesson()).checks().stream()
                  .filter(check -> !check.holds().test(tutorial))
                  .findFirst()
                  .orElseThrow();
          final Optional<String> words = open.missing().apply(tutorial).filter(w -> !w.isEmpty());
          asked.set(
              new Asked(
                  open.text(),
                  open.target().apply(tutorial),
                  words.isPresent()
                      && labels(tutorial.card()).stream()
                          .anyMatch(label -> label.contains(words.get().substring(0, 30)))
                      && tutorial.card().ringBounds().isPresent()));
        });
    return asked.get();
  }

  /** Waits until the card asks for the check, as the areas are found in the background. */
  private static Asked askedFor(final MapMakerWindow window, final String check)
      throws Exception {
    for (int i = 0; i < 300 && !asked(window).check().equals(check); i++) {
      Thread.sleep(100);
    }
    return asked(window);
  }

  /** The lessons from Paint the land skipped up to this one, its card at its place. */
  private static void givenSkippedTo(final MapMakerWindow window, final int lesson)
      throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          final Tutorial tutorial = window.tutorial().orElseThrow();
          start(tutorial);
          while (tutorial.lesson() < lesson) {
            tutorial.skip();
          }
          tutorial.gotIt();
        });
  }

  private static void work(final MapMakerWindow window, final int ofLesson) throws Exception {
    SwingUtilities.invokeAndWait(
        () ->
            Tutorial.LESSONS
                .get(ofLesson)
                .doIt()
                .orElseThrow()
                .accept(window.tutorial().orElseThrow()));
  }

  @DisplayName(
      "Draw the borders without land says so and points back to step 1 and Land; with the land"
          + " painted it goes on to step 2")
  @Test
  void bordersNeedLand() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: Paint the land skipped
    final MapProject.NewMap made = givenWizard("NoLand").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenSkippedTo(window, BORDERS);

      // when
      final Asked without = asked(window);
      SwingUtilities.invokeAndWait(
          () -> window.drawing().orElseThrow().chooseStep(DrawEditor.Step.TERRITORIES));
      final Asked inStep2 = asked(window);
      work(window, LAND);
      final Asked with = askedFor(window, "Open step 2, Territories (panel)");

      // then
      assertThat(without)
          .as("in step 1 with Land on: the land, said on the card, the ring on the pill")
          .isEqualTo(
              new Asked("Paint the land first (step 1)", Optional.of(Tutorial.PILL), true));
      assertThat(inStep2.target())
          .as("from step 2 back to step 1's row")
          .contains("Step 1: Land and sea");
      assertThat(with)
          .as("with land the lesson goes on: to step 2, nothing missing")
          .isEqualTo(
              new Asked(
                  "Open step 2, Territories (panel)", Optional.of("Step 2: Territories"), false));
      assertThat(lesson(window)).as("still its lesson").isEqualTo(BORDERS);
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Divide a country without a territory named Spain says so and points to the borders and"
          + " the names; with Spain it goes on to the Line")
  @Test
  void dividingNeedsSpain() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the land painted, Draw the borders skipped
    final MapProject.NewMap made = givenWizard("NoSpain").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      doItForMe(window, LAND);
      givenSkippedTo(window, DIVIDE);
      SwingUtilities.invokeAndWait(
          () -> window.drawing().orElseThrow().chooseStep(DrawEditor.Step.TERRITORIES));

      // when
      final Asked without = asked(window);
      work(window, BORDERS);
      final Asked with = askedFor(window, "Cut off Catalonia and name it");

      // then
      assertThat(without)
          .as("no Spain: said on the card; the land is not divided and the Pen is on, so the"
              + " ring is on the pill")
          .isEqualTo(
              new Asked("Name Spain over its country", Optional.of(Tutorial.PILL), true));
      assertThat(with)
          .as("with Spain the lesson goes on: the Line, nothing missing")
          .isEqualTo(new Asked("Cut off Catalonia and name it", Optional.of("Line"), false));
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "Join an island without Mallorca painted says so and points back to step 1 and Land; run"
          + " into the mainland it says that and points to Sea; Do it for me paints the island"
          + " and joins it")
  @Test
  void joiningNeedsTheIsland() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the land painted but Mallorca, which is sea again, then the borders and Catalonia
    final MapProject.NewMap made = givenWizard("NoIsland").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      doItForMe(window, LAND);
      final AtomicReference<java.awt.Point> island = new AtomicReference<>();
      final AtomicReference<java.awt.Point> coast = new AtomicReference<>();
      final AtomicBoolean painted = new AtomicBoolean(true);
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            island.set(tutorial.onMap(2.95, 39.62));
            // on the mainland, west of the island
            coast.set(tutorial.onMap(-0.5, 39.6));
            draw.chooseStep(DrawEditor.Step.LAND_AND_SEA);
            draw.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.RECTANGLE);
            draw.outlined(box(island.get().x - 60, island.get().y - 40, 120, 80));
            painted.set(tutorial.mallorcaPainted());
          });
      doItForMe(window, BORDERS);
      doItForMe(window, DIVIDE);
      SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().gotIt());

      // when
      final Asked without = asked(window);
      SwingUtilities.invokeAndWait(
          () -> window.drawing().orElseThrow().chooseStep(DrawEditor.Step.LAND_AND_SEA));
      final Asked inStep1 = asked(window);
      // a bar of land from the coast across the island
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor draw = window.drawing().orElseThrow();
            draw.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE);
            draw.outlined(
                box(
                    coast.get().x,
                    island.get().y - 30,
                    island.get().x + 45 - coast.get().x,
                    60));
          });
      final Asked expected =
          new Asked("Keep Mallorca an island of its own", Optional.of("Sea"), true);
      for (int i = 0; i < 300 && !asked(window).equals(expected); i++) {
        Thread.sleep(100);
      }
      final Asked onMainland = asked(window);
      SwingUtilities.invokeAndWait(() -> window.project().undo());
      SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().doIt());
      for (int i = 0; i < 300 && lesson(window) == JOIN; i++) {
        Thread.sleep(100);
        SwingUtilities.invokeAndWait(() -> window.tutorial().orElseThrow().update());
      }
      final AtomicBoolean joined = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () -> joined.set(window.tutorial().orElseThrow().mallorcaInSpain()));

      // then
      assertThat(painted.get()).as("Mallorca painted over with sea").isFalse();
      assertThat(without)
          .as("said on the card; from step 2 the ring goes back to step 1's row")
          .isEqualTo(
              new Asked(
                  "Paint Mallorca as land (step 1)", Optional.of("Step 1: Land and sea"), true));
      assertThat(inStep1.target())
          .as("in step 1, where Land is on, to the pill")
          .contains(Tutorial.PILL);
      assertThat(onMainland)
          .as("painted into the mainland: said, the ring on Sea to part them")
          .isEqualTo(expected);
      assertThat(lesson(window)).as("Do it for me painted and joined it: done").isEqualTo(SEA_ZONES);
      assertThat(joined.get()).as("Mallorca is Spain's").isTrue();
    } finally {
      close(window);
    }
  }

  @DisplayName(
      "A look leads to the toolbar above the map: the ring goes to step 4, then to Labels &"
          + " pictures there, then to Add stamp")
  @Test
  void aLookRingsTheToolbar() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given
    final MapProject.NewMap made = givenWizard("Look").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenSkippedTo(window, LOOK);
      final List<Object> seen = new java.util.ArrayList<>();
      final Runnable look =
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            tutorial.update();
            final Optional<String> target =
                Tutorial.LESSONS.get(LOOK).checks().stream()
                    .filter(check -> !check.holds().test(tutorial))
                    .findFirst()
                    .flatMap(check -> check.target().apply(tutorial));
            seen.add(target.orElse(""));
            // in the map's toolbar row, above the sheet
            seen.add(
                target
                    .flatMap(tutorial::find)
                    .filter(c -> window.mapToolbar().stream().anyMatch(
                        row -> SwingUtilities.isDescendingFrom(c, row)))
                    .isPresent());
          };

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            look.run();
            draw.chooseStep(DrawEditor.Step.LOOK);
            look.run();
            ((javax.swing.AbstractButton) tutorial.find("Labels & pictures").orElseThrow())
                .doClick();
            look.run();
          });

      // then
      assertThat(seen)
          .as("the step in the panel; then, both in the toolbar above the map, Labels & pictures"
              + " and Add stamp")
          .containsExactly(
              "Step 4: Look", false, "Labels & pictures", true, "Add stamp", true);
      assertThat(Tutorial.LESSONS.get(LOOK).text())
          .as("its words say where")
          .contains("Labels & pictures above the map");
    } finally {
      close(window);
    }
  }

  private static List<java.awt.Point> box(final int x, final int y, final int wide, final int high) {
    return List.of(
        new java.awt.Point(x, y),
        new java.awt.Point(x + wide, y),
        new java.awt.Point(x + wide, y + high),
        new java.awt.Point(x, y + high));
  }

  @DisplayName(
      "Sea zones on a sheet all land says the map has no sea and points back to step 1 and Sea;"
          + " with sea it goes on to step 3")
  @Test
  void seaZonesNeedSea() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the whole sheet painted land, the lessons before skipped
    final MapProject.NewMap made = givenWizard("NoSea").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      final AtomicBoolean held = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () -> window.drawing().orElseThrow().whenHeld(() -> held.set(true)));
      for (int i = 0; i < 100 && !held.get(); i++) {
        Thread.sleep(100);
      }
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor draw = window.drawing().orElseThrow();
            draw.choose(DrawEditor.Paint.LAND, DrawEditor.Tool.RECTANGLE);
            draw.outlined(box(0, 0, Tutorial.SHEET.width, Tutorial.SHEET.height));
          });
      givenSkippedTo(window, SEA_ZONES);

      // when
      final Asked without = askedFor(window, "Have sea on the map (step 1)");
      SwingUtilities.invokeAndWait(
          () -> {
            final DrawEditor draw = window.drawing().orElseThrow();
            draw.choose(DrawEditor.Paint.SEA, DrawEditor.Tool.RECTANGLE);
            draw.outlined(box(0, 0, 400, 400));
          });
      final Asked with = askedFor(window, "Open step 3, Sea zones (panel)");

      // then
      assertThat(without)
          .as("no sea: said on the card, the ring on Sea in step 1")
          .isEqualTo(new Asked("Have sea on the map (step 1)", Optional.of("Sea"), true));
      assertThat(with)
          .as("with sea the lesson goes on: to step 3, nothing missing")
          .isEqualTo(
              new Asked(
                  "Open step 3, Sea zones (panel)", Optional.of("Step 3: Sea zones"), false));
    } finally {
      close(window);
    }
  }

  /**
   * Got it, then Do it for me on the lesson, Next if it is done already, until the next lesson
   * shows.
   */
  private static void doItForMe(final MapMakerWindow window, final int lesson) throws Exception {
    final AtomicBoolean holds = new AtomicBoolean();
    SwingUtilities.invokeAndWait(
        () -> {
          window.tutorial().orElseThrow().gotIt();
          holds.set(window.tutorial().orElseThrow().lessonHolds());
        });
    if (holds.get()) {
      givenStarted(window);
    } else {
      // Done's dialog is modal: not waited for here
      SwingUtilities.invokeLater(() -> window.tutorial().orElseThrow().doIt());
      if (lesson == DONE) {
        answer("Make territories");
      }
    }
    for (int i = 0; i < 300 && lesson(window) == lesson; i++) {
      Thread.sleep(100);
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            tutorial.update();
            if (tutorial.lesson() == lesson && tutorial.lessonHolds()) {
              tutorial.next();
            }
          });
    }
    assertThat(lesson(window)).as("lesson " + (lesson + 1) + " done").isGreaterThan(lesson);
  }

  /** Welcome and the rundown passed with Got it: Paint the land shows. */
  private static void givenStarted(final MapMakerWindow window) throws Exception {
    SwingUtilities.invokeAndWait(() -> start(window.tutorial().orElseThrow()));
  }

  private static void start(final Tutorial tutorial) {
    while (tutorial.lesson() < LAND) {
      tutorial.gotIt();
    }
  }

  private static int lesson(final MapMakerWindow window) throws Exception {
    final AtomicInteger lesson = new AtomicInteger();
    SwingUtilities.invokeAndWait(() -> lesson.set(window.tutorial().orElseThrow().lesson()));
    return lesson.get();
  }

  private static boolean isChecked(final MapMakerWindow window) {
    try {
      final java.lang.reflect.Field check = MapMakerWindow.class.getDeclaredField("check");
      check.setAccessible(true);
      return "DONE".equals(String.valueOf(check.get(window)));
    } catch (final ReflectiveOperationException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Clicks the verb of the dialog that shows, as the map maker would. */
  private static void answer(final String verb) throws Exception {
    for (int i = 0; i < 300; i++) {
      final AtomicBoolean clicked = new AtomicBoolean();
      SwingUtilities.invokeAndWait(
          () ->
              Stream.of(java.awt.Window.getWindows())
                  .filter(javax.swing.JDialog.class::isInstance)
                  .filter(java.awt.Window::isVisible)
                  .flatMap(w -> buttons(w))
                  .filter(b -> verb.equals(b.getText()))
                  .findFirst()
                  .ifPresent(
                      b -> {
                        clicked.set(true);
                        SwingUtilities.invokeLater(b::doClick);
                      }));
      if (clicked.get()) {
        return;
      }
      Thread.sleep(100);
    }
    throw new AssertionError("no dialog with " + verb);
  }

  private static Stream<javax.swing.AbstractButton> buttons(final java.awt.Container in) {
    return Stream.of(in.getComponents())
        .flatMap(
            c ->
                Stream.concat(
                    c instanceof javax.swing.AbstractButton b ? Stream.of(b) : Stream.empty(),
                    c instanceof java.awt.Container inner ? buttons(inner) : Stream.empty()));
  }

  private NewMapWizard givenWizard(final String name) throws Exception {
    final AtomicReference<NewMapWizard> wizard = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          wizard.set(NewMapWizard.forTutorial(folder, made -> {}));
          wizard.get().name.setText(name);
        });
    return wizard.get();
  }

  /** A window with the tutorial's map made, its base map drawn in the background. */
  private static MapMakerWindow givenTutorialWindow(final MapProject.NewMap made)
      throws Exception {
    final AtomicReference<MapMakerWindow> window = new AtomicReference<>();
    SwingUtilities.invokeAndWait(
        () -> {
          window.set(new MapMakerWindow());
          // displayable, not shown: a page not on screen fills again only when it shows
          window.get().pack();
          window.get().setSize(1440, 900);
          window.get().createdTutorial(made);
          window.get().validate();
        });
    return window.get();
  }

  /** Disposed once Draw's picture is held, so no read of its tiles is open in the folder. */
  private static void close(final MapMakerWindow window) throws Exception {
    final AtomicBoolean held = new AtomicBoolean();
    SwingUtilities.invokeAndWait(
        () ->
            window
                .drawing()
                .ifPresentOrElse(d -> d.whenHeld(() -> held.set(true)), () -> held.set(true)));
    for (int i = 0; i < 100 && !held.get(); i++) {
      Thread.sleep(100);
    }
    SwingUtilities.invokeAndWait(window::dispose);
  }

  @DisplayName(
      "Draw the borders points to the Pen until borders part the land, then to Name territories"
          + " above the map; a tool that is on gives the ring to the pill over the map")
  @Test
  void pointsToNameTerritories() throws Exception {
    assumeFalse(GraphicsEnvironment.isHeadless(), "the window needs a screen");
    // given: the land painted, step 2 open with its border tools
    final MapProject.NewMap made = givenWizard("Points").making().call();
    final MapMakerWindow window = givenTutorialWindow(made);
    try {
      givenStarted(window);
      doItForMe(window, LAND);
      final List<Optional<String>> targets = new java.util.ArrayList<>();
      final AtomicReference<Optional<java.awt.Component>> tool = new AtomicReference<>();
      final AtomicReference<Optional<java.awt.Component>> pen = new AtomicReference<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            draw.chooseStep(DrawEditor.Step.TERRITORIES);
            targets.add(SPAIN.target().apply(tutorial));
            draw.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.ERASER);
            targets.add(SPAIN.target().apply(tutorial));
            pen.set(tutorial.find("Pen"));
            // the borders as Do it for me draws them, the names left to do
            draw.drawGeo(
                Tutorial.countries(
                    window.project().getFiles().size(), java.util.Set.of(GeoData.Part.TERRITORIES)));
          });
      for (int i = 0; i < 300 && !divided(window); i++) {
        Thread.sleep(100);
      }
      SwingUtilities.invokeAndWait(
          () -> {
            final Tutorial tutorial = window.tutorial().orElseThrow();
            final DrawEditor draw = window.drawing().orElseThrow();
            draw.choose(DrawEditor.Paint.BORDER, DrawEditor.Tool.BRUSH);
            targets.add(SPAIN.target().apply(tutorial));
            tool.set(tutorial.find("Name territories"));
            draw.chooseNames();
            targets.add(SPAIN.target().apply(tutorial));
          });

      // then
      assertThat(targets)
          .as("the land one: with the Pen on, the pill that says what to draw, with another tool"
              + " the Pen; the land divided: the naming tool, then with it on the pill")
          .containsExactly(
              Optional.of(Tutorial.PILL),
              Optional.of("Pen"),
              Optional.of("Name territories"),
              Optional.of(Tutorial.PILL));
      assertThat(pen.get())
          .as("the Pen above the map")
          .get()
          .isInstanceOf(javax.swing.AbstractButton.class);
      assertThat(tool.get())
          .as("the tool above the map")
          .get()
          .isInstanceOf(javax.swing.AbstractButton.class);
    } finally {
      close(window);
    }
  }
}
