package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import eddies.mapeditor.MapPicture.Surface;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import javax.swing.DefaultButtonModel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The names Draw shows over the map, on the Europe base map as Draw a map makes it. */
class DrawNamesTest {
  private static final Dimension SHEET = new Dimension(2400, 1500);

  @TempDir static Path folder;

  private static DrawEditor editor;

  /** Europe's countries as land with borders and names on a sheet, Draw on step 2. */
  @BeforeAll
  static void givenEurope() throws Exception {
    final BufferedImage sheet =
        new BufferedImage(SHEET.width, SHEET.height, BufferedImage.TYPE_INT_ARGB);
    final Graphics2D g = sheet.createGraphics();
    g.setColor(MapCanvas.SEA);
    g.fillRect(0, 0, SHEET.width, SHEET.height);
    g.dispose();
    final MapProject project =
        MapProject.newMap(
                "Europe",
                sheet,
                new MapPicture.DetectedMap(SHEET, List.of(), List.of()),
                List.of("Red"),
                folder)
            .project();
    project.holdLand(sheet, MapPicture.landOf(sheet));
    final GeoData.Preset area = GeoData.Preset.EUROPE;
    final GeoData.Request request =
        new GeoData.Request(
            GeoData.in(GeoData.builtIn(), area.extent),
            GeoData.Fit.of(area.extent, area.projection, SHEET),
            Set.of(GeoData.Part.LAND, GeoData.Part.TERRITORIES),
            GeoData.Source.BUILT_IN);
    SwingUtilities.invokeAndWait(
        () -> {
          editor =
              new DrawEditor(
                  project,
                  new MapView(project, () -> {}, () -> {}, () -> {}),
                  (region, taken, dropped, failed) -> {},
                  () -> {},
                  new DefaultButtonModel());
          editor.findAreas = DrawNamesTest::atOnce;
          editor.findCells = DrawNamesTest::atOnce;
          editor.fitInBackground = DrawNamesTest::atOnce;
          editor.chooseStep(DrawEditor.Step.TERRITORIES);
          editor.drawGeo(request);
        });
  }

  private static <T> void atOnce(
      final java.util.concurrent.Callable<T> work,
      final java.util.function.Consumer<Optional<T>> done) {
    try {
      done.accept(Optional.of(work.call()));
    } catch (final Exception e) {
      throw new IllegalStateException(e);
    }
  }

  // the font the map draws names in at the zoom: 11 px on screen
  private static FontMetrics metricsAt(final double zoom) {
    final Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
    final FontMetrics metrics =
        g.getFontMetrics(g.getFont().deriveFont(Font.PLAIN, (float) (11 / zoom)));
    g.dispose();
    return metrics;
  }

  @DisplayName(
      "On the Europe base map no name lies over another, nor far over its neighbours: one much"
          + " wider than its area waits for a closer zoom, where more names show")
  @ParameterizedTest(name = "at {0}")
  @ValueSource(doubles = {0.41, 1.5})
  void namesNeverOverlap(final double zoom) throws Exception {
    // given
    final List<PlacedName> placed = new ArrayList<>();
    final List<PlacedName> atFit = new ArrayList<>();
    final FontMetrics metrics = metricsAt(zoom);

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          atFit.addAll(editor.placedNames(metricsAt(0.41), 0.41));
          placed.addAll(editor.placedNames(metrics, zoom));
        });
    final DrawAreas areas = editor.areas().orElseThrow();

    // then
    assertThat(areas.count(Surface.LAND)).as("Europe's countries were drawn").isGreaterThan(40);
    assertThat(placed).as("names show").hasSizeGreaterThan(15);
    for (int i = 0; i < placed.size(); i++) {
      for (int j = i + 1; j < placed.size(); j++) {
        assertThat(placed.get(i).box().intersects(placed.get(j).box()))
            .as("%s and %s keep apart", placed.get(i).name(), placed.get(j).name())
            .isFalse();
      }
    }
    for (final PlacedName each : placed) {
      final Point middle =
          new Point((int) each.box().getCenterX(), (int) each.box().getCenterY());
      final Rectangle area =
          areas
              .found()
              .territories()
              .get(areas.at(middle).orElseThrow().shown().number() - 1)
              .outlines()
              .stream()
              .map(java.awt.Polygon::getBounds)
              .reduce(Rectangle::union)
              .orElseThrow();
      assertThat(metrics.stringWidth(each.name()))
          .as("%s is at most half again as wide as its area", each.name())
          .isLessThanOrEqualTo((int) Math.ceil(1.5 * area.width));
    }
    if (zoom > 1) {
      assertThat(placed.size()).as("more names at the closer zoom").isGreaterThan(atFit.size());
      assertThat(placed.stream().map(PlacedName::name))
          .as("eg Northern Ireland's, too wide for it at fit")
          .contains("United Kingdom", "United Kingdom 2")
          .doesNotHaveDuplicates();
    } else {
      assertThat(placed.stream().map(PlacedName::name))
          .as("the big ones show at fit; an island's wide name does not lie over its mainland")
          .contains("France", "United Kingdom", "Russia")
          .doesNotContain("United Kingdom 2");
    }
  }
}
