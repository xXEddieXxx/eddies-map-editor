package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Resize map's room for units: counted as the layout gives it, and the size that gives it. */
final class RoomForUnitsTest {
  private static final Dimension UNIT = new Dimension(48, 48);
  private static final int UNITS = 12;

  private static Polygon square(final int x, final int y, final int size) {
    return new Polygon(
        new int[] {x, x + size, x + size, x}, new int[] {y, y, y + size, y + size}, 4);
  }

  /**
   * Ten square territories side by side: five of 300 px ("Big 1" to "Big 5"), three of 150 px
   * ("Mid 1" to "Mid 3"), "Small" of 100 px and "Tiny" of 40 px.
   */
  private static MapFiles givenTenSquares() {
    MapFiles files = MapFiles.none();
    for (int i = 0; i < 5; i++) {
      files = files.withOutlines("Big " + (i + 1), List.of(square(10 + i * 310, 10, 300)));
    }
    for (int i = 0; i < 3; i++) {
      files = files.withOutlines("Mid " + (i + 1), List.of(square(10 + i * 160, 320, 150)));
    }
    return files
        .withOutlines("Small", List.of(square(500, 320, 100)))
        .withOutlines("Tiny", List.of(square(610, 320, 40)));
  }

  /** So many squares of 30 px in a row, "T01", "T02"…: none holds a unit of 48 px. */
  private static MapFiles givenSmallSquares(final int count) {
    MapFiles files = MapFiles.none();
    for (int i = 0; i < count; i++) {
      files =
          files.withOutlines(String.format("T%02d", i + 1), List.of(square(10 + i * 40, 10, 30)));
    }
    return files;
  }

  private static void awaitRoom(final ResizeDialog dialog) throws Exception {
    for (int i = 0; i < 600 && dialog.roomText().startsWith("Counting"); i++) {
      Thread.sleep(50);
    }
    SwingUtilities.invokeAndWait(() -> {});
  }

  private static int spinnersIn(final Container in) {
    int count = 0;
    for (final Component each : in.getComponents()) {
      if (each instanceof JSpinner) {
        count++;
      } else if (each instanceof Container inner) {
        count += spinnersIn(inner);
      }
    }
    return count;
  }

  @DisplayName("A territory has room when Lay out unit places gives it that many places inside")
  @Test
  void countsRoomAsTheLayoutGivesIt() {
    // given
    final MapFiles files = givenTenSquares();

    // when
    final List<String> without = RoomForUnits.without(files, UNITS, UNIT, 100);

    // then: the places Places > Lay out unit places sets, counted here by their squares
    final MapFiles laidOut =
        files.withUnitPlacesLaidOut(MapFiles.UnitLayout.SQUEEZE, UNITS, files.polygons().keySet());
    final List<String> tooFew =
        files.polygons().keySet().stream()
            .filter(
                territory ->
                    laidOut.unitPlaces(territory).stream()
                            .filter(
                                place ->
                                    files
                                        .polygons()
                                        .get(territory)
                                        .getFirst()
                                        .contains(new Rectangle(place, UNIT)))
                            .count()
                        < UNITS)
            .sorted()
            .toList();
    assertThat(without)
        .as("those the layout gives fewer than 12 places wholly inside")
        .isEqualTo(tooFew)
        .as("the squares of 150 px and under; those of 300 px hold 12")
        .containsExactly("Mid 1", "Mid 2", "Mid 3", "Small", "Tiny");
  }

  @DisplayName("Smaller units find room where bigger do not; more units than fit find none")
  @Test
  void roomDependsOnUnitsAndTheirSize() {
    // given
    final MapFiles files = givenTenSquares();

    // when, then
    assertThat(RoomForUnits.without(files, UNITS, new Dimension(16, 16), 100))
        .as("12 units of 16 px fit into 100 px, not into 40 px")
        .containsExactly("Tiny");
    assertThat(RoomForUnits.without(files, UNITS, new Dimension(16, 60), 100))
        .as("the unit's height counts as its width: 150 px hold one row of 60 px")
        .containsExactly("Mid 1", "Mid 2", "Mid 3", "Small", "Tiny");
    assertThat(RoomForUnits.without(files, 30, UNIT, 100))
        .as("300 px hold 24 units of 48 px round the center, not 30")
        .hasSize(10);
  }

  @DisplayName("The size suggested is the smallest that gives 90 % of the territories room")
  @Test
  void suggestsTheSizeFor90Percent() {
    // given
    final MapFiles files = givenTenSquares();

    // when
    final RoomForUnits.Answer answer = RoomForUnits.of(files, UNITS, UNIT);

    // then
    assertThat(answer.territories()).as("sea or land, every territory counts").isEqualTo(10);
    assertThat(answer.without()).as("at the size now").hasSize(5);
    assertThat(answer.isEnough()).as("5 of 10 are not 90 %").isFalse();
    final int percent = answer.percent().orElseThrow();
    assertThat(percent)
        .as("in the dialog's steps, bigger than now")
        .isGreaterThan(100)
        .matches(p -> p % 5 == 0);
    assertThat(RoomForUnits.without(files, UNITS, UNIT, percent))
        .as("at that size 9 of 10 have room: units there are as units of 48 / f here")
        .containsExactly("Tiny");
    assertThat(RoomForUnits.without(files, UNITS, UNIT, percent - 5))
        .as("one step smaller is not enough")
        .hasSizeGreaterThan(1);
  }

  @DisplayName("The room at a size is the room the map really resized to it has")
  @Test
  void roomAsOnTheMapResized() {
    // given squares of 64, 80 and 100 px, and the ten of other sizes
    final MapFiles small =
        MapFiles.none()
            .withOutlines("S064", List.of(square(10, 10, 64)))
            .withOutlines("S080", List.of(square(100, 10, 80)))
            .withOutlines("S100", List.of(square(200, 10, 100)));

    // when, then
    for (final MapFiles files : List.of(small, givenTenSquares())) {
      for (final int percent : List.of(150, 255, 285, 320, 370, 400)) {
        assertThat(RoomForUnits.without(files, UNITS, UNIT, percent))
            .as("at %d %%: the layout's gutter stays 2 px on a bigger map", percent)
            .isEqualTo(RoomForUnits.without(files.resized(percent / 100.0), UNITS, UNIT, 100));
      }
    }
    assertThat(RoomForUnits.without(small, UNITS, UNIT, 320))
        .as("80 px at 320 % are 256 px: 12 squares of 52 px round the center's")
        .containsExactly("S064");
    assertThat(RoomForUnits.of(MapFiles.none().withOutlines("S", List.of(square(10, 10, 64))),
                UNITS, UNIT)
            .percent())
        .as("a square of 64 px has the room at 400 %, so a size is named")
        .isPresent();
  }

  @DisplayName("A map with room enough gets no size; one no size helps is told so")
  @Test
  void suggestsNothingWithoutNeedOrHope() {
    // given
    final MapFiles roomy = givenTenSquares();
    final MapFiles hopeless = givenSmallSquares(3);

    // when
    final RoomForUnits.Answer enough = RoomForUnits.of(roomy, UNITS, new Dimension(16, 16));
    final RoomForUnits.Answer never = RoomForUnits.of(hopeless, UNITS, new Dimension(300, 300));

    // then
    assertThat(enough.isEnough()).as("9 of 10 have room").isTrue();
    assertThat(enough.percent()).as("nothing to suggest").isEmpty();
    assertThat(never.isEnough()).as("none of the 3 has room now").isFalse();
    assertThat(never.percent()).as("30 px at 400 % hold no 12 units of 300 px").isEmpty();
  }

  @DisplayName("The dialog says how many territories have room and takes the size that gives it")
  @Test
  void dialogSaysTheRoom() throws Exception {
    // given
    final ResizeDialog dialog = new ResizeDialog(givenTenSquares());

    // when
    awaitRoom(dialog);

    // then
    final Matcher line =
        Pattern.compile("5 of 10 territories have room · (\\d+) % gives 90 % of them room")
            .matcher(dialog.roomText());
    assertThat(line.matches()).as("the line: %s", dialog.roomText()).isTrue();
    assertThat(dialog.roomHelp())
        .as("the ? names those without room")
        .endsWith("Without room now: Mid 1, Mid 2, Mid 3, Small, Tiny.");

    // when
    SwingUtilities.invokeAndWait(dialog::useRoomSize);

    // then
    assertThat(dialog.factor())
        .as("Use puts the size into the dialog's field")
        .isEqualTo(Integer.parseInt(line.group(1)) / 100.0);

    // when
    dialog.setUnits(UNITS, new Dimension(16, 16));
    awaitRoom(dialog);

    // then
    assertThat(dialog.roomText())
        .as("smaller units: 9 of 10 are enough, no size named")
        .isEqualTo("9 of 10 territories have room");
  }

  @DisplayName("The dialog starts with the size the game draws the map's units at")
  @Test
  void dialogStartsWithTheMapsUnitSize() throws Exception {
    // given unit pictures of 32 px drawn at half their size
    final ResizeDialog dialog =
        new ResizeDialog(
            givenTenSquares()
                .withProperty("units.width", "32")
                .withProperty("units.height", "32")
                .withProperty("units.scale", "0.5"));

    // when
    awaitRoom(dialog);

    // then
    assertThat(dialog.roomText())
        .as("12 units of 16 px, not of 48 px: all but the square of 40 px hold them")
        .isEqualTo("9 of 10 territories have room");
  }

  @DisplayName("The ? names the first 20 territories without room; no size that helps is said")
  @Test
  void dialogNamesTheFirstTwenty() throws Exception {
    // given 25 territories of 30 px
    final ResizeDialog dialog = new ResizeDialog(givenSmallSquares(25));

    // when
    awaitRoom(dialog);

    // then
    assertThat(dialog.roomHelp())
        .as("the first 20 by name, then how many more")
        .contains("Without room now: T01, T02,")
        .endsWith("T20 and 5 more.");
    assertThat(dialog.roomText())
        .as("even at 400 % they hold no 12 units of 48 px")
        .isEqualTo("0 of 25 territories have room · no size up to 400 % gives 90 % of them room");
  }

  @DisplayName("A map without territories is not asked about room")
  @Test
  void noTerritoriesNoRoomFields() {
    // when
    final ResizeDialog dialog =
        new ResizeDialog(
            MapFiles.none().withProperty("map.width", "800").withProperty("map.height", "600"));

    // then
    assertThat(spinnersIn(dialog.content())).as("only the size in percent").isEqualTo(1);
    assertThat(new ResizeDialog(givenTenSquares()).content())
        .as("with territories: units, width and height too")
        .matches(content -> spinnersIn(content) == 4);
  }

  @DisplayName("A unit place counts only wholly inside its territory and on no other")
  @Test
  void placesInsideOnly() {
    // given a square of 300 px, alone and with an island of 110 px in its corner
    final MapFiles alone = MapFiles.none().withOutlines("Sea", List.of(square(0, 0, 300)));
    final MapFiles files = alone.withOutlines("Island", List.of(square(0, 0, 110)));

    // when
    final int seaAlone = alone.unitPlacesInside(MapFiles.UnitLayout.SQUEEZE, 30, "Sea");
    final int aroundIsland = files.unitPlacesInside(MapFiles.UnitLayout.SQUEEZE, 30, "Sea");
    final int island = files.unitPlacesInside(MapFiles.UnitLayout.SQUEEZE, 3, "Island");

    // then
    assertThat(seaAlone).as("5 x 5 squares of 52 px, the center's left free").isEqualTo(24);
    assertThat(aroundIsland).as("the island takes the places over it").isLessThan(seaAlone);
    assertThat(files.unitPlacesLaidOut(MapFiles.UnitLayout.SQUEEZE, 3, "Island").getFirst())
        .as("the layout gives a small territory places that stick out")
        .isNotEmpty();
    assertThat(island).as("they are no room: none lies wholly inside").isZero();
  }

}
