package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import eddies.mapeditor.GeoData.Country;
import eddies.mapeditor.GeoData.Feature;
import eddies.mapeditor.GeoData.FileRead;
import eddies.mapeditor.GeoData.Fit;
import eddies.mapeditor.GeoData.Projection;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Shape;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javax.swing.JComboBox;
import javax.swing.JSpinner;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A base map from an SVG file: its closed shapes read as regions, fitted whole into the sheet. */
final class SvgDataTest {
  private static final String SVG =
      "<svg xmlns=\"http://www.w3.org/2000/svg\""
          + " xmlns:inkscape=\"http://www.inkscape.org/namespaces/inkscape\">";

  private static FileRead givenSvg(final String body) throws IOException {
    return givenFile(SVG + body + "</svg>");
  }

  private static FileRead givenFile(final String text) throws IOException {
    return SvgData.parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
  }

  /**
   * A layer "West", moved by 10, 20, with a rectangle and a path twice its size, labelled Hill;
   * and a group moved by 100 with a circle titled Round Lake and a triangle turned by 90°.
   */
  private static FileRead givenGroups() throws IOException {
    return givenSvg(
        """
        <g id="layer1" inkscape:label="West" transform="translate(10,20)">
          <rect id="r1" x="0" y="0" width="40" height="30"/>
          <path id="p1" inkscape:label="Hill" d="M0 40h40v20h-40z" transform="scale(2)"/>
        </g>
        <g transform="matrix(1 0 0 1 100 0)">
          <circle cx="20" cy="20" r="10"><title>Round
              Lake</title></circle>
          <polygon points="0,50 30,50 30,80" transform="rotate(90 0 50)"/>
        </g>
        """);
  }

  /** Left, top, right and bottom of the feature in the file's coordinates, y down. */
  private static double[] edgesOf(final Feature feature) {
    final double[] edges = {
      Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE
    };
    for (final List<double[]> polygon : feature.polygons()) {
      for (final double[] ring : polygon) {
        for (int i = 0; i < ring.length; i += 2) {
          edges[0] = Math.min(edges[0], ring[i]);
          edges[1] = Math.min(edges[1], -ring[i + 1]);
          edges[2] = Math.max(edges[2], ring[i]);
          edges[3] = Math.max(edges[3], -ring[i + 1]);
        }
      }
    }
    return edges;
  }

  private static Feature featureOf(final FileRead read, final String id) {
    return read.features().stream()
        .filter(feature -> id.equals(feature.texts().get("id")))
        .findFirst()
        .orElseThrow();
  }

  private static <T extends Component> List<T> allOf(final Container in, final Class<T> kind) {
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

  @DisplayName("Shapes are read where their own and their groups' transforms put them")
  @Test
  void appliesTransforms() throws Exception {
    // when
    final FileRead read = givenGroups();

    // then
    assertThat(read.features()).as("a region per closed shape").hasSize(4);
    assertThat(edgesOf(featureOf(read, "r1")))
        .as("the rectangle, moved with its layer")
        .containsExactly(new double[] {10, 20, 50, 50}, within(0.001));
    assertThat(edgesOf(featureOf(read, "p1")))
        .as("the path at twice its size, then moved with its layer")
        .containsExactly(new double[] {10, 100, 90, 140}, within(0.001));
    assertThat(edgesOf(featureOf(read, "Shape 3")))
        .as("the circle round 120, 20, its curve as lines")
        .containsExactly(new double[] {110, 10, 130, 30}, within(0.05));
    assertThat(edgesOf(featureOf(read, "Shape 4")))
        .as("the triangle turned by 90° round 0, 50, then moved by 100")
        .containsExactly(new double[] {70, 50, 100, 80}, within(0.001));
    assertThat(featureOf(read, "Shape 3").polygons().getFirst().getFirst().length / 2)
        .as("a circle is many short lines")
        .isGreaterThan(16);
  }

  @DisplayName("Names come from inkscape:label, title and id; a shape without takes its group's")
  @Test
  void readsNames() throws Exception {
    // when
    final FileRead read = givenGroups();

    // then
    assertThat(read.nameKeys())
        .as("what Names from offers, in this order, last every shape apart")
        .containsExactly("inkscape:label", "title", "id", "Each shape");
    assertThat(read.nameKey()).as("a shape has a label of its own").contains("inkscape:label");
    assertThat(GeoData.countries(read.features(), "inkscape:label"))
        .extracting(Country::name)
        .as("the rectangle takes its layer's label; two have none")
        .containsExactly("Hill", "Unnamed", "West");
    assertThat(GeoData.countries(read.features(), "title"))
        .extracting(Country::name)
        .as("the title's text on one line")
        .containsExactly("Round Lake", "Unnamed");
    assertThat(GeoData.countries(read.features(), "id"))
        .extracting(Country::name)
        .as("a shape's own id before its group's; one without is numbered")
        .containsExactly("p1", "r1", "Shape 3", "Shape 4");
  }

  @DisplayName("A label only a layer has is not the name guessed: the shapes' ids are")
  @Test
  void guessesTheShapesOwnNames() throws Exception {
    // when
    final FileRead read =
        givenSvg(
            "<g inkscape:label=\"Layer 1\"><rect id=\"a\" width=\"5\" height=\"5\"/>"
                + "<rect id=\"b\" x=\"9\" width=\"5\" height=\"5\"/></g>");

    // then
    assertThat(read.nameKey()).as("else every shape would be Layer 1").contains("id");
  }

  @DisplayName("A rectangle over the whole drawing, eg its sea, is left out; its room stays")
  @Test
  void leavesOutTheBackground() throws Exception {
    // when two counties on a sea of 100 x 100
    final FileRead read =
        givenSvg(
            "<rect id=\"sea\" width=\"100\" height=\"100\"/>"
                + "<rect id=\"a\" x=\"10\" y=\"10\" width=\"20\" height=\"20\"/>"
                + "<rect id=\"b\" x=\"50\" y=\"50\" width=\"20\" height=\"20\"/>");

    // then
    assertThat(GeoData.countries(read.features(), "id"))
        .extracting(GeoData.Country::name)
        .as("the sea is no region: it would make the whole sheet land")
        .containsExactlyInAnyOrder("a", "b");
    assertThat(read.leftOut()).as("counted as left out").isEqualTo(1);
    assertThat(read.flat().orElseThrow().east())
        .as("the drawing keeps the sea around the counties")
        .isGreaterThan(100);
  }

  @DisplayName("Inkscape's own label, \"#\" and the id, names a shape without the \"#\"")
  @Test
  void namesWithoutInkscapesHash() throws Exception {
    // when
    final FileRead read =
        givenSvg(
            "<rect id=\"k\" inkscape:label=\"#Kent\" width=\"5\" height=\"5\"/>"
                + "<rect id=\"e\" inkscape:label=\"#Essex\" x=\"9\" width=\"5\" height=\"5\"/>");

    // then
    assertThat(GeoData.countries(read.features(), "inkscape:label"))
        .extracting(GeoData.Country::name)
        .as("a territory's name has no #")
        .containsExactlyInAnyOrder("Kent", "Essex");
  }

  @DisplayName("Shapes without names in one layer, as drawing programs write them, are each apart")
  @Test
  void keepsTheShapesOfOneLayerApart() throws Exception {
    // when a file as Illustrator or Figma write it
    final FileRead read =
        givenSvg(
            "<g id=\"Layer_1\"><path d=\"M0 0h5v5z\"/><path d=\"M10 0h5v5z\"/>"
                + "<path d=\"M20 0h5v5z\"/></g>");

    // then
    assertThat(GeoData.countries(read.features(), "id"))
        .extracting(Country::name)
        .as("by id all three are their layer")
        .containsExactly("Layer_1");
    assertThat(read.nameKey())
        .as("so that is not the guess: the file is drawn shape by shape")
        .contains(SvgData.EACH_SHAPE);
    assertThat(GeoData.countries(read.features(), SvgData.EACH_SHAPE))
        .extracting(Country::name)
        .as("each shape a region, numbered")
        .containsExactly("Shape 1", "Shape 2", "Shape 3");
  }

  @DisplayName("Shapes in groups that name them, as maps of countries have them, are one each")
  @Test
  void keepsTheShapesOfANamedGroupTogether() throws Exception {
    // when a file as Wikipedia's maps: a country of two islands, and another
    final FileRead read =
        givenSvg(
            "<g id=\"France\"><path d=\"M0 0h5v5z\"/><path d=\"M10 0h5v5z\"/></g>"
                + "<g id=\"Spain\"><path d=\"M20 0h5v5z\"/></g>");

    // then
    assertThat(read.nameKey()).as("the groups' ids tell the shapes apart").contains("id");
    final List<Country> countries = GeoData.countries(read.features(), "id");
    assertThat(countries)
        .extracting(Country::name)
        .as("a region per group")
        .containsExactly("France", "Spain");
    assertThat(countries.getFirst().polygons()).as("France with both its islands").hasSize(2);
    assertThat(GeoData.countries(read.features(), SvgData.EACH_SHAPE))
        .as("every shape apart is still a choice")
        .hasSize(3);
  }

  @DisplayName("A file whose elements have a namespace's prefix is read as one without")
  @Test
  void readsPrefixedElements() throws Exception {
    // when
    final FileRead read =
        givenFile(
            "<svg:svg xmlns:svg=\"http://www.w3.org/2000/svg\"><svg:g id=\"g\">"
                + "<svg:path id=\"p\" d=\"M0 0h10v10z\"/>"
                + "<svg:rect id=\"r\" x=\"20\" width=\"10\" height=\"5\"/></svg:g></svg:svg>");

    // then
    assertThat(read.leftOut()).as("svg:path and svg:rect are a path and a rect").isZero();
    assertThat(edgesOf(featureOf(read, "r")))
        .as("the rect where it is")
        .containsExactly(new double[] {20, 0, 30, 5}, within(0.001));
    assertThat(edgesOf(featureOf(read, "p")))
        .as("the path too")
        .containsExactly(new double[] {0, 0, 10, 10}, within(0.001));
  }

  @DisplayName("A path that goes on after Z without a move ends its ring at the Z")
  @Test
  void endsARingAtItsClose() throws Exception {
    // when a triangle, closed, and an open line on from its start
    final FileRead read = givenSvg("<path id=\"p\" d=\"M0 0L10 0L10 10Z L30 30 L40 0\"/>");

    // then
    final Feature feature = featureOf(read, "p");
    assertThat(feature.polygons()).as("the triangle alone").hasSize(1);
    assertThat(feature.polygons().getFirst().getFirst().length / 2)
        .as("its three points, none of the open line after it")
        .isEqualTo(3);
    assertThat(edgesOf(feature))
        .as("so it ends at 10, 10")
        .containsExactly(new double[] {0, 0, 10, 10}, within(0.001));
  }

  @DisplayName("A name from an SVG is never taken for HTML")
  @Test
  void namesArePlainText() throws Exception {
    // when
    final FileRead read =
        givenSvg("<rect id=\"&lt;html&gt;&lt;img src='http://example.invalid/x.png'&gt;\""
            + " width=\"5\" height=\"5\"/>");

    // then
    assertThat(read.features().getFirst().texts().get("id"))
        .as("no HTML for Swing to render")
        .doesNotStartWith("<")
        .endsWith("img src='http://example.invalid/x.png'>");
  }

  @DisplayName("What is no closed, filled shape is skipped or counted, never an error")
  @Test
  void skipsWhatIsNotRead() throws Exception {
    // when
    final FileRead read =
        givenSvg(
            """
            <defs><path id="inDefs" d="M0 0h9v9z"/></defs>
            <clipPath><rect id="clip" width="9" height="9"/></clipPath>
            <style>.land { fill: none }</style>
            <use href="#inDefs"/>
            <text x="1" y="1">A text</text>
            <image href="http://example.invalid/x.png" width="9" height="9"/>
            <g style="display:none"><rect id="hidden" width="9" height="9"/></g>
            <rect id="land" class="land" width="50" height="40"/>
            <path id="noFill" fill="none" d="M0 0h9v9z"/>
            <g style="stroke:#000;fill:none"><rect id="noFillGroup" width="9" height="9"/></g>
            <path id="open" d="M0 0L10 10L20 0"/>
            <line id="line" x1="0" y1="0" x2="9" y2="9"/>
            <path id="broken" d="M0 0 X 5 5"/>
            <rect id="moved" width="9" height="9" transform="perspective(3)"/>
            <path id="closedByItsEnd" style="fill:#ccc" d="M60 0L70 0L70 1e1L60 0"/>
            """);

    // then
    assertThat(read.features())
        .extracting(feature -> feature.texts().get("id"))
        .as("the shapes drawn: a CSS class is not read, a path that ends where it starts is closed")
        .containsExactly("land", "closedByItsEnd");
    assertThat(read.leftOut())
        .as("no fill (2), open (2), a path and a transform that do not read")
        .isEqualTo(6);
    assertThat(edgesOf(featureOf(read, "closedByItsEnd")))
        .as("1e1 is 10")
        .containsExactly(new double[] {60, 0, 70, 10}, within(0.001));
  }

  @DisplayName("A ring inside another of its path is a hole, a ring beside it another polygon")
  @Test
  void readsHoles() throws Exception {
    // given a square with a hole and an island beside it, as one path
    final FileRead read =
        givenSvg("<path d=\"M0 0h100v100h-100z M40 40h20v20h-20z M150 0h20v20h-20z\"/>");

    // when
    final Feature feature = read.features().getFirst();
    final Fit fit =
        Fit.of(read.flat().orElseThrow(), Projection.EQUIRECTANGULAR, new Dimension(400, 400));
    final Shape land =
        GeoData.drawing(GeoData.countries(read.features(), "id"), fit).landShape();

    // then
    assertThat(feature.polygons())
        .extracting(List::size)
        .as("the square with its hole, and the island")
        .containsExactly(2, 1);
    assertThat(land.contains(fit.at(20, -20))).as("the square is land").isTrue();
    assertThat(land.contains(fit.at(50, -50))).as("its hole is not").isFalse();
    assertThat(land.contains(fit.at(160, -10))).as("the island is").isTrue();
  }

  @DisplayName("The drawing is fitted into the sheet whole and centered, whatever its size")
  @Test
  void fitsTheDrawingWhole() throws Exception {
    // given a drawing 4000 wide and 1000 high, far from the origin
    final FileRead read =
        givenSvg(
            "<rect id=\"a\" x=\"10000\" y=\"5000\" width=\"2000\" height=\"1000\"/>"
                + "<rect id=\"b\" x=\"12000\" y=\"5000\" width=\"2000\" height=\"1000\"/>");
    final Dimension sheet = new Dimension(800, 600);

    // when
    final GeoData.Drawing drawing =
        GeoData.drawing(
            GeoData.in(GeoData.countries(read.features(), "id"), read.flat().orElseThrow()),
            Fit.of(read.flat().orElseThrow(), Projection.EQUIRECTANGULAR, sheet));

    // then
    final Rectangle a = drawing.countries().get(0).shape().getBounds();
    final Rectangle b = drawing.countries().get(1).shape().getBounds();
    assertThat(drawing.countries())
        .extracting(GeoData.Region::name)
        .as("both rectangles, by their ids")
        .containsExactly("a", "b");
    assertThat(a.x).as("a little room at the left").isBetween(5, 30);
    assertThat(sheet.width - b.x - b.width).as("as much at the right").isCloseTo(a.x, within(1));
    assertThat(a.y)
        .as("centered between top and bottom")
        .isCloseTo(sheet.height - a.y - a.height, within(1));
    assertThat(a.width).as("both as wide, in the drawing's shape").isCloseTo(b.width, within(1));
    assertThat((double) a.width / a.height).as("2 to 1 as in the file").isCloseTo(2, within(0.05));
  }

  @DisplayName("A file with no shape to draw, or that is no SVG, is refused in plain words")
  @Test
  void refusesFilesWithoutShapes(@TempDir final Path folder) throws Exception {
    // given
    final Path big = folder.resolve("Big.SVG");
    Files.write(big, new byte[1_000_000]);

    // when, then
    assertThatThrownBy(() -> givenSvg("<text>Nothing</text><path fill=\"none\" d=\"M0 0h9v9z\"/>"))
        .as("only a shape without a fill")
        .isInstanceOf(IOException.class)
        .hasMessageContaining("no closed, filled shape")
        .hasMessageContaining("1 without a fill");
    assertThatThrownBy(
            () ->
                givenSvg(
                    "<rect width=\"9\" height=\"9\"/>"
                        + "<rect fill=\"#aaf\" width=\"9\" height=\"9\"/>"))
        .as("only a page and a sea: no region, said so, not an empty map")
        .isInstanceOf(IOException.class)
        .hasMessageContaining("no closed, filled shape")
        .hasMessageContaining("2 without a fill, open, not read or the background");
    assertThatThrownBy(() -> givenFile("<html><rect width=\"5\" height=\"5\"/></html>"))
        .as("another XML file")
        .isInstanceOf(IOException.class)
        .hasMessage("It is no SVG file.");
    assertThatThrownBy(() -> givenFile("<svg><rect width=\"5\""))
        .as("a file cut short")
        .isInstanceOf(IOException.class)
        .hasMessageStartingWith("It does not read as SVG");
    assertThatThrownBy(() -> GeoData.read(big, 5_000_000))
        .as("its tree would need about 10 MB, as a GeoJSON file's")
        .isInstanceOf(IOException.class)
        .hasMessageContaining("too big");
  }

  @DisplayName("A file's DOCTYPE is read, but no DTD and no entity outside the file is loaded")
  @Test
  void loadsNothingFromOutside(@TempDir final Path folder) throws Exception {
    // given a DTD that gives every rect an id, and a file an entity would read
    final Path dtd = folder.resolve("svg.dtd");
    Files.writeString(dtd, "<!ATTLIST rect id CDATA \"FROM-DTD\">");
    final Path secret = folder.resolve("secret.txt");
    Files.writeString(secret, "TOP-SECRET");
    final Path file = folder.resolve("map.svg");
    Files.writeString(
        file,
        "<?xml version=\"1.0\"?>\n<!DOCTYPE svg PUBLIC \"-//W3C//DTD SVG 1.1//EN\" \""
            + dtd.toUri()
            + "\" [<!ENTITY secret SYSTEM \""
            + secret.toUri()
            + "\"><!ENTITY own \"Its own\">]>\n"
            + SVG
            + "<rect width=\"5\" height=\"5\"><title>&own; &secret;</title></rect></svg>");

    // when
    final FileRead read = GeoData.read(file, Long.MAX_VALUE / 100);

    // then
    assertThat(read.features()).as("read, as drawing programs write a DOCTYPE").hasSize(1);
    assertThat(read.features().getFirst().texts())
        .as("the DTD's id is not there, nor the other file's text; the file's own entity is")
        .containsEntry("id", "Shape 1")
        .containsEntry("title", "Its own");
  }

  @DisplayName("The dialog takes an SVG without area and projection and draws its shapes ticked")
  @Test
  void dialogTakesAnSvg() throws Exception {
    // given
    final FileRead read = givenGroups();
    final GeoDialog[] dialog = new GeoDialog[1];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          dialog[0] =
              new GeoDialog(
                  null, new Dimension(4000, 3000), Optional::empty, BaseMapsTest.givenNoNet());
          dialog[0].take(Path.of("map.svg"), read);
        });
    final GeoData.Request request = dialog[0].request();

    // then
    assertThat(dialog[0].countriesInArea())
        .as("the shapes by their labels, all in the area")
        .containsExactly("Hill", "Unnamed", "West");
    assertThat(allOf(dialog[0].content(), JSpinner.class))
        .as("west, east, south and north are off")
        .hasSize(4)
        .noneMatch(Component::isEnabled);
    assertThat(allOf(dialog[0].content(), JComboBox.class))
        .extracting(Component::isEnabled)
        .as("the year and Names from on; the area's preset and the projection off")
        .containsExactly(true, true, false, false);
    assertThat(request.source())
        .as("laid onto each other's lines as a file's")
        .isEqualTo(GeoData.Source.FILE);
    assertThat(request.fit().projection()).as("flat").isEqualTo(Projection.EQUIRECTANGULAR);
    assertThat(request.seaNames()).as("a flat picture has no seas of the world").isEmpty();
    assertThat(GeoData.drawing(request.countries(), request.fit()).countries())
        .as("every shape on the sheet")
        .hasSize(3)
        .allSatisfy(
            region ->
                assertThat(new Rectangle(4000, 3000).contains(region.shape().getBounds()))
                    .as("%s lies on the sheet", region.name())
                    .isTrue());
  }
}
