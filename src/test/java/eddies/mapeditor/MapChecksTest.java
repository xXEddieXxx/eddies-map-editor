package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.generic.xml.reader.XmlMapper;
import org.triplea.map.data.elements.AttachmentList.Attachment;
import org.triplea.map.data.elements.AttachmentList.Attachment.Option;
import org.triplea.map.data.elements.Game;
import eddies.mapeditor.MapChecks.Problem;

final class MapChecksTest {
  @TempDir Path folder;

  private static Game givenMinimapWithoutItaliansCapital() throws Exception {
    try (InputStream xml = MapChecksTest.class.getClassLoader().getResourceAsStream("minimap.xml")) {
      return MapXml.withCapital(
          new XmlMapper(xml).mapXmlToObject(Game.class), "blue capitol", null);
    }
  }

  @DisplayName("What the guide's steps say is no problem: no nations, a nation without capital")
  @Test
  void whatStepsSayIsNoProblem() throws Exception {
    final Game withoutCapital = givenMinimapWithoutItaliansCapital();
    final Game withoutNations = MapProject.newEmpty().game();

    final List<Problem> problems =
        Stream.concat(
                MapChecks.quick(withoutCapital, MapFiles.none()).stream(),
                MapChecks.quick(withoutNations, MapFiles.none()).stream())
            .toList();

    assertThat(problems)
        .as("finished maps have nations without a capital on purpose; a new map has its steps")
        .isEmpty();
  }

  @DisplayName(
      "A nation named Neutral, the game's own name for land without owner, is a problem that"
          + " says to rename it in Nations")
  @Test
  void nationNamedNeutralIsAProblem() throws Exception {
    // given
    final Game game = givenMinimapWithoutItaliansCapital();
    final String nation = MapXml.nations(game).getFirst();

    // when
    final List<Problem> problems =
        MapChecks.quick(MapXml.withRenamedNation(game, nation, "Neutral"), MapFiles.none());

    // then
    assertThat(MapChecks.quick(game, MapFiles.none())).as("given no problem before").isEmpty();
    assertThat(problems)
        .as("told with the tool that renames it")
        .extracting(p -> p.tool().orElse(""), p -> p.text().contains("rename it in Nations"))
        .containsExactly(tuple("Nations", true));
  }

  @DisplayName("A territory without neighbours is a note with its tool and territory, no problem")
  @Test
  void loneTerritoryIsANote() throws Exception {
    final Game withLoneTerritory =
        MapXml.withTerritory(givenMinimapWithoutItaliansCapital(), "Atlantis", List.of());

    final List<Problem> notes = MapChecks.notes(withLoneTerritory);

    assertThat(notes)
        .as("worth a look, shown at the territory, changed in Connections")
        .extracting(Problem::text, p -> p.tool().orElse(""), p -> p.territory().orElse(""))
        .containsExactly(
            tuple("Atlantis is not connected to any territory", "Connections", "Atlantis"));
    assertThat(MapChecks.quick(withLoneTerritory, MapFiles.none()))
        .as("many finished maps have such a territory on purpose: no problem")
        .isEmpty();
  }

  @DisplayName("A lone territory the rules name, eg an ownership dial, is not even a note")
  @Test
  void loneTerritoryNamedByRulesIsNoProblem() throws Exception {
    final Game withDial = givenLoneRingWith("triggerRing", "Italians", "territories", "Ring");

    assertThat(MapChecks.notes(withDial))
        .as("a trigger changes its owner, so it stays apart on purpose")
        .extracting(Problem::text)
        .doesNotContain("Ring is not connected to any territory");
  }

  @DisplayName("A lone territory named only by its own attachment is still a note")
  @Test
  void loneTerritoryNamedByItsOwnAttachmentIsAProblem() throws Exception {
    final Game withOwnAttachment =
        givenLoneRingWith("territoryAttachment", "Ring", "originalOwner", "Ring");

    assertThat(MapChecks.notes(withOwnAttachment))
        .as("no rule uses it, so a connection may be missing")
        .extracting(Problem::text)
        .contains("Ring is not connected to any territory");
  }

  private static Game givenLoneRingWith(
      final String attachment, final String attachTo, final String option, final String value)
      throws Exception {
    final Game game = MapXml.withTerritory(givenMinimapWithoutItaliansCapital(), "Ring", List.of());
    return AttachmentsXml.withAttachments(
        game,
        Stream.concat(
                AttachmentsXml.attachments(game).stream(),
                Stream.of(
                    Attachment.builder()
                        .name(attachment)
                        .attachTo(attachTo)
                        .javaClass("games.strategy.triplea.attachments.TriggerAttachment")
                        .type("player")
                        .options(List.of(Option.builder().name(option).value(value).build()))
                        .build()))
            .toList());
  }

  @DisplayName(
      "map.properties' size apart from the picture's is a problem that may be marked fine: held,"
          + " fixed in Map look; in tiles only, in Files")
  @Test
  void sizeApartFromThePicture() throws Exception {
    // given
    final MapProject held = givenSavedMap("Held");
    final MapProject tiled = MapProject.open(givenSavedMap("Tiled").getXmlFile().orElseThrow());
    final MapProject fits = MapProject.open(givenSavedMap("Fits").getXmlFile().orElseThrow());
    held.setMapProperty(MapFiles.HEIGHT, "301");
    tiled.setMapProperty(MapFiles.HEIGHT, "600");
    fits.setMapProperty(MapFiles.HEIGHT, "290");

    // when
    final Optional<Problem> ofHeld = MapChecks.sizeApart(held.getFiles());
    final Optional<Problem> ofTiles = MapChecks.sizeApart(tiled.getFiles());

    // then
    assertThat(ofHeld)
        .as("the held picture is 400 × 300, map.properties says 301 high: fixed in Map look")
        .map(p -> p.tool().orElse(""))
        .contains("Map look");
    assertThat(ofHeld.map(Problem::text).orElse(""))
        .as("says both sizes")
        .contains("400 × 301", "400 × 300");
    assertThat(ofTiles)
        .as("a third row of tiles the 2 × 2 tiles do not have: corrected in Files")
        .map(p -> p.tool().orElse(""))
        .contains("Files");
    assertThat(MapChecks.sizeApart(fits.getFiles()))
        .as("a size within the last tiles may be the picture's: no problem")
        .isEmpty();
    assertThat(ofHeld.map(Problem::key))
        .as("markable Fine as it is, eg for tiles left beyond on purpose")
        .contains("sizeApart");
    held.markFine(ofHeld.orElseThrow());
    assertThat(held.problems()).as("marked fine, it counts nowhere").isEmpty();
  }

  /** A 400 × 300 picture saved in 2 × 2 tiles, held. */
  private MapProject givenSavedMap(final String name) throws Exception {
    return MapProject.newMap(
            name, MapPictureTest.givenPicture(), List.of("Red"), folder.resolve("maps"))
        .project();
  }
}
