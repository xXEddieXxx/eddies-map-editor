package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.DefaultButtonModel;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JRootPane;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.triplea.map.data.elements.Game;

final class TerritoriesEditorTest {
  private static final String NORTH = "red north 1";
  private static final String SEA = "sea zone 1";
  private static final String BADGE = "Edits the picture";
  @TempDir Path folder;

  private MapProject givenMinimap() throws Exception {
    final Path xml = folder.resolve("minimap.xml");
    try (InputStream original =
        TerritoriesEditorTest.class.getClassLoader().getResourceAsStream("minimap.xml")) {
      Files.copy(original, xml);
    }
    return MapProject.open(xml);
  }

  private static MapProject givenPictureMap() throws Exception {
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = MapPictureTest.givenPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    return project;
  }

  /** Draw a map's blank sheet, made and saved: a picture, no territories. */
  private MapProject givenBlankSheet() throws Exception {
    final NewMapWizard wizard = NewMapWizard.toDraw(folder, made -> {});
    wizard.name.setText("Sketch");
    return wizard.making().call().project();
  }

  @DisplayName("Draw a map's blank sheet opens drawing: the map and the edit badge, no empty state")
  @Test
  void drawsOnBlankSheet() throws Exception {
    // given
    final MapProject project = givenBlankSheet();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.drawBorders();
          seen.add(all(map).anyMatch(c -> c instanceof JLabel l && BADGE.equals(l.getText())));
          seen.add(
              all(map)
                  .anyMatch(c -> c instanceof JLabel l && "Picture loaded".equals(l.getText())));
        });

    // then
    assertThat(seen)
        .as("the edit badge over the map, not Picture loaded")
        .containsExactly(true, false);
  }

  @DisplayName("A blank sheet closed before drawing shows again as the map, with the border tools")
  @Test
  void reopenedBlankSheetIsTheMap() throws Exception {
    // given
    final MapProject reopened = MapProject.open(givenBlankSheet().getXmlFile().orElseThrow());
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(reopened);
          new TerritoriesEditor(reopened, map).showing();
          seen.add(
              all(map)
                  .anyMatch(
                      c -> c instanceof JLabel l && "No map picture yet".equals(l.getText())));
          seen.add(shownIn(map, tool(map, "Borders")));
        });

    // then
    assertThat(reopened.getFiles().picture()).as("only tiles, as opened").isEmpty();
    assertThat(reopened.getFiles().size())
        .as("its map.properties read, though it has no polygons.txt")
        .isEqualTo(new Dimension(1600, 1000));
    assertThat(seen)
        .as("no empty state, Borders there")
        .containsExactly(false, true);
  }

  /** Whether the component and every panel up to the map is visible. */
  private static boolean shownIn(final MapView map, final Component component) {
    for (Component c = component; c != null && c != map; c = c.getParent()) {
      if (!c.isVisible()) {
        return false;
      }
    }
    return SwingUtilities.isDescendingFrom(component, map);
  }

  private static MapView givenMap(final MapProject project) {
    return new MapView(project, () -> {}, () -> {}, () -> {});
  }

  @DisplayName(
      "Each mode says what it is above the map and in the pill, and ends in one way: a brush stays"
          + " chosen without a button, a sub-mode has × named Stop, a preview Cancel; no pill has"
          + " a Done")
  @Test
  void modesSayWhatTheyAreAndEndAlike() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    project.addNation("Red");
    final List<String> seen = new ArrayList<>();
    final List<Boolean> done = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          final Runnable look =
              () -> {
                seen.add(
                    map.headingText().orElse("")
                        + " | "
                        + map.bannerBadge().map(JLabel::getText).orElse("no pill")
                        + " | "
                        + map.bannerButton()
                            .map(b -> b.getAccessibleContext().getAccessibleName())
                            .orElse("no button"));
                done.add(
                    all(map)
                        .anyMatch(
                            c ->
                                c instanceof AbstractButton b
                                    && "Done".equals(b.getText())
                                    && shownIn(map, b)));
              };
          look.run();
          editor.paintOwner("Red");
          look.run();
          menuItem(editor, "Capital").doClick();
          look.run();
          menuItem(editor, "Impassable").doClick();
          look.run();
          tool(map, "Select").doClick();
          look.run();
          editor.show("Territory 1");
          find(editor.page(), AbstractButton.class, b -> "Merge into this…".equals(b.getText()))
              .doClick();
          look.run();
          map.bannerButton().orElseThrow().doClick();
          find(editor.page(), AbstractButton.class, b -> "Split with a line…".equals(b.getText()))
              .doClick();
          look.run();
          map.bannerButton().orElseThrow().doClick();
          tool(map, "Borders").doClick();
          look.run();
          map.bannerButton().orElseThrow().doClick();
          editor.startReshape();
          look.run();
          map.bannerButton().orElseThrow().doClick();
          look.run();
        });

    // then
    assertThat(seen)
        .as("heading | the pill's badge | the pill's way out, mode by mode")
        .containsExactly(
            "Territories · select | no pill | no button",
            "Territories · paint owner | Paints owner | no button",
            "Territories · paint capital | Paints capital | no button",
            "Territories · paint passable | Paints passable | no button",
            "Territories · select | no pill | no button",
            "Territories · merge territories | Edit mode | Stop",
            "Territories · split a territory | Splits | Cancel",
            "Borders · edit the picture | Edits the picture | Stop",
            "Reshape · take neighbours' land | Reshapes | Cancel",
            "Territories · select | no pill | no button");
    assertThat(done).as("no Done anywhere on the map: that word is the header's").containsOnly(false);
  }

  @DisplayName("Borders' Pen draws a line into the picture, one step; Make territories hands it on")
  @Test
  void drawsBordersAndFindsTerritories() throws Exception {
    // given: a map whose picture is held, its lines black and 3 px wide
    final MapProject project = givenPictureMap();
    final List<BufferedImage> found = new ArrayList<>();
    final BufferedImage[] before = new BufferedImage[1];
    final BufferedImage[] after = new BufferedImage[1];

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor =
              new TerritoriesEditor(project, givenMap(project), (tool, item) -> {}, found::add);
          before[0] = project.getFiles().picture().orElseThrow();
          editor.borders().drawn(List.of(new Point(300, 20), new Point(300, 100)));
          after[0] = project.getFiles().picture().orElseThrow();
          editor.findDrawnTerritories();
        });

    // then
    assertThat(after[0]).as("a new picture, one step").isNotSameAs(before[0]);
    assertThat(after[0].getRGB(300, 60) & 0xFFFFFF)
        .as("in the color of the picture's lines")
        .isZero();
    assertThat(before[0].getRGB(300, 60) & 0xFFFFFF).as("not there before").isNotZero();
    assertThat(project.canUndo()).as("it can be undone").isTrue();
    assertThat(found)
        .as("Make territories gets the picture with the line")
        .containsExactly(after[0]);
  }

  @DisplayName(
      "Borders' pill has the lines' color and width with the tools that draw, not with the"
          + " Eraser; a line is drawn in the color and width chosen")
  @Test
  void bordersInChosenColorAndWidth() throws Exception {
    // given: a map whose picture is held, its lines black and 3 px wide
    final MapProject project = givenPictureMap();
    final List<Boolean> shown = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          borderTool(map, DrawEditor.Tool.ERASER).doClick();
          shown.add(showsLineColor(map));
          borderTool(map, DrawEditor.Tool.BRUSH).doClick();
          shown.add(showsLineColor(map));
          editor.borders().chooseLineLook("Dark red", 5);
          editor.borders().drawn(List.of(new Point(300, 20), new Point(300, 100)));
        });

    // then
    final BufferedImage picture = project.getFiles().picture().orElseThrow();
    assertThat(shown).as("not with the Eraser, with the Pen").containsExactly(false, true);
    assertThat(picture.getRGB(300, 60) & 0xFFFFFF).as("dark red").isEqualTo(0x7A0000);
    assertThat(
            IntStream.range(290, 310)
                .filter(x -> (picture.getRGB(x, 60) & 0xFFFFFF) == 0x7A0000)
                .count())
        .as("5 px wide")
        .isEqualTo(5);
  }

  private static boolean showsLineColor(final MapView map) {
    return all(map)
        .filter(JComboBox.class::isInstance)
        .anyMatch(
            c ->
                c.getParent().isVisible()
                    && "Border line color".equals(c.getAccessibleContext().getAccessibleName()));
  }

  @DisplayName("Territories shows Draw's border tools, Move among them; one chosen edits the map's"
      + " picture")
  @Test
  void showsDrawsBorderTools() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<Object> seen = new ArrayList<>();
    final List<String> names = new ArrayList<>();
    final List<Boolean> likeDraw = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          seen.add(all(map).anyMatch(c -> c instanceof JLabel l && BADGE.equals(l.getText())));
          for (final DrawEditor.Tool tool : BorderTools.TOOLS) {
            final AbstractButton button = borderTool(map, tool);
            names.add(button.getAccessibleContext().getAccessibleName());
            likeDraw.add(
                button
                        .getIcon()
                        .equals(
                            new MakerIcon(
                                tool.glyph(DrawEditor.Paint.BORDER), Theme.MAP_TOOL_ICON))
                    && button.getToolTipText().equals(tool.borderTip()));
          }
          borderTool(map, DrawEditor.Tool.RECTANGLE).doClick();
          seen.add(all(map).anyMatch(c -> c instanceof JLabel l && BADGE.equals(l.getText())));
          seen.add(map.bannerText().orElseThrow());
          seen.add(
              map.bannerButton()
                  .map(b -> b.getAccessibleContext().getAccessibleName())
                  .orElse(""));
          seen.add(map.headingText().orElse(""));
          seen.add(
              BorderTools.TOOLS.stream().allMatch(t -> shownIn(map, borderTool(map, t)))
                  && !shownIn(map, tool(map, "Select")));
          map.bannerButton().orElseThrow().doClick();
          seen.add(map.headingText().orElse(""));
          seen.add(shownIn(map, tool(map, "Select")) && !shownIn(map, borderTool(map, DrawEditor.Tool.LINE)));
        });

    // then
    assertThat(names)
        .as("Draw's border tools by name, in Draw's order: the freehand one a Pen, as it draws")
        .containsExactly(
            "Pen", "Line", "Rectangle", "Ellipse", "Polygon", "Shape", "Eraser", "Move borders");
    assertThat(likeDraw).as("each with Draw's glyph and tool tip").containsOnly(true);
    assertThat(seen)
        .as("no badge before; once Rectangle is chosen the badge, Draw's hint and the way back,"
            + " the row Borders' with its eight tools; Stop brings Territories' own row back")
        .containsExactly(
            false,
            true,
            "Drag from corner to corner.",
            "Stop",
            "Borders · edit the picture",
            true,
            "Territories · select",
            true);
  }

  @DisplayName("A Rectangle, Polygon or Shape border drawn in Territories is Draw's, then Make"
      + " territories finds the area inside")
  @Test
  void closedBordersAsInDraw() throws Exception {
    final List<Point> rectangle = MapCanvas.rectangle(new Point(240, 130), new Point(360, 200));
    final List<Point> polygon =
        List.of(new Point(240, 130), new Point(360, 130), new Point(300, 200), new Point(240, 130));
    for (final DrawEditor.Tool tool :
        List.of(DrawEditor.Tool.RECTANGLE, DrawEditor.Tool.POLYGON, DrawEditor.Tool.SHAPE)) {
      // given: Territory 4 is the grey quarter at the bottom right, (200, 110) to (400, 220)
      final MapProject inTerritories = givenPictureMap();
      final MapProject inDraw = givenPictureMap();
      final BufferedImage before = inTerritories.getFiles().picture().orElseThrow();
      final List<BufferedImage> found = new ArrayList<>();
      final List<String> make = new ArrayList<>();

      // when
      SwingUtilities.invokeAndWait(
          () -> {
            final MapView map = givenMap(inTerritories);
            final TerritoriesEditor editor =
                new TerritoriesEditor(inTerritories, map, (t, item) -> {}, found::add);
            editor.showing();
            borderTool(map, tool).doClick();
            final DrawEditor draw =
                new DrawEditor(
                    inDraw,
                    givenMap(inDraw),
                    (region, taken, dropped, failed) -> {},
                    () -> {},
                    new DefaultButtonModel());
            draw.chooseStep(DrawEditor.Step.TERRITORIES);
            draw.choose(DrawEditor.Paint.BORDER, tool);
            if (tool == DrawEditor.Tool.SHAPE) {
              editor.borders().chooseShape(DrawEditor.BorderShape.OCTAGON, 80, 0);
              editor.borders().stamped(editor.borders().shapeAt(new Point(300, 165)));
              draw.chooseShape(DrawEditor.BorderShape.OCTAGON, 80, 0);
              draw.stamped(draw.shapeAt(new Point(300, 165)));
            } else {
              final List<Point> outline =
                  tool == DrawEditor.Tool.RECTANGLE ? rectangle : polygon;
              editor.borders().drawn(outline);
              draw.drawn(outline);
            }
            final AbstractButton makeTerritories =
                find(
                    map,
                    AbstractButton.class,
                    b -> b.getText() != null && b.getText().startsWith("Make territories"));
            make.add(makeTerritories.getText());
            makeTerritories.doClick();
          });

      // then
      final BufferedImage drawn = inTerritories.getFiles().picture().orElseThrow();
      assertThat(samePixels(drawn, inDraw.getFiles().picture().orElseThrow()))
          .as(tool + ": the same lines as Draw draws")
          .isTrue();
      assertThat(make).as(tool + ": Make territories counts the line").containsExactly(
          "Make territories (1 line)");
      assertThat(found).as(tool + ": Make territories gets the picture").containsExactly(drawn);
      assertThat(MapPicture.detect(drawn).territories())
          .as(tool + ": the area inside is found")
          .hasSize(MapPicture.detect(before).territories().size() + 1);
    }
  }

  private static boolean samePixels(final BufferedImage one, final BufferedImage other) {
    if (one.getWidth() != other.getWidth() || one.getHeight() != other.getHeight()) {
      return false;
    }
    for (int y = 0; y < one.getHeight(); y++) {
      for (int x = 0; x < one.getWidth(); x++) {
        if (one.getRGB(x, y) != other.getRGB(x, y)) {
          return false;
        }
      }
    }
    return true;
  }

  /** The border tool's button above the map. */
  // a tool of the row above the map, by its accessible name
  private static AbstractButton tool(final Container in, final String name) {
    return find(
        in, AbstractButton.class, b -> name.equals(b.getAccessibleContext().getAccessibleName()));
  }

  @DisplayName("Borders › Move: a drag moves a border and the territories with it, one step; a"
      + " drag that starts on no border says why nothing moved")
  @Test
  void movesABorder() throws Exception {
    // given four lands, their borders down x 300 and across y 150
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = TerritoryPushTest.givenJaggedPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final MapFiles before = project.getFiles();
    final String left = before.territoryAt(150, 75).orElseThrow();
    final String right = before.territoryAt(450, 75).orElseThrow();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.showing();
          borderTool(map, DrawEditor.Tool.MOVE).doClick();
          seen.add(map.bannerText().orElseThrow());
          final JSpinner size =
              find(
                  map,
                  JSpinner.class,
                  s -> "Move borders size in pixels"
                      .equals(s.getAccessibleContext().getAccessibleName()));
          seen.add(shownIn(map, size));
          size.setValue(100);
          editor.bordersMoved(List.of(new Point(300, 80), new Point(340, 80)));
          seen.add(project.getFiles().territoryAt(320, 80).orElseThrow());
          seen.add(Toast.shown(root.getLayeredPane()).isPresent());
          project.undo();
          seen.add(project.getFiles() == before);
          editor.bordersMoved(List.of(new Point(150, 75), new Point(190, 75)));
          seen.add(project.getFiles() == before);
          seen.add(
              Toast.shown(root.getLayeredPane())
                  .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                  .orElse(""));
        });

    // then
    assertThat(right).as("two lands").isNotEqualTo(left);
    assertThat(seen)
        .as("the pill's hint and the Size field; the land the border passed is the left one's, no"
            + " toast; one undo takes it back; a drag inside a land moves nothing and says why")
        .containsExactly(
            "Drag a border or a corner to move it. The territories follow.",
            true,
            left,
            false,
            true,
            true,
            "! Not moved: start on or beside a border between two territories or two sea zones.");
  }

  @DisplayName("Borders › Move says which territories a push connected, with Undo")
  @Test
  void movedBorderTellsConnections() throws Exception {
    // given the land above a bay and the one below it, parted by a third at the bay's tip
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = TerritoryPushTest.givenBayTipPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final String above = project.getFiles().territoryAt(300, 50).orElseThrow();
    final String below = project.getFiles().territoryAt(300, 250).orElseThrow();
    final List<Object> seen = new ArrayList<>();

    // when the lower border's end is dragged up to the upper one's, so the two lie side by side
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.showing();
          borderTool(map, DrawEditor.Tool.MOVE).doClick();
          find(
                  map,
                  JSpinner.class,
                  s -> "Move borders size in pixels"
                      .equals(s.getAccessibleContext().getAccessibleName()))
              .setValue(120);
          editor.bordersMoved(List.of(new Point(250, 165), new Point(250, 140)));
          final Toast toast = Toast.shown(root.getLayeredPane()).orElseThrow();
          seen.add(toast.getAccessibleContext().getAccessibleDescription());
          seen.add(MapXml.neighbors(project.game(), above).contains(below));
          find(toast, AbstractButton.class, b -> "Undo".equals(b.getText())).doClick();
          seen.add(MapXml.neighbors(project.game(), above).contains(below));
        });

    // then
    assertThat(seen)
        .as("the toast names the connection made; its Undo takes the push back")
        .containsExactly(
            "✓ Border moved · "
                + String.join(" and ", new TreeSet<>(List.of(above, below)))
                + " now connected",
            true,
            false);
  }

  @DisplayName("Reshape says which territories it connected, in its toast")
  @Test
  void reshapeTellsConnections() throws Exception {
    // given four lands meeting in a point, the ones across it not connected
    final MapProject project = MapProject.newEmpty();
    final BufferedImage picture = TerritoryPushTest.givenJaggedPicture();
    project.loadPicture(picture, MapPicture.detect(picture));
    final String topLeft = project.getFiles().territoryAt(150, 75).orElseThrow();
    final String bottomRight = project.getFiles().territoryAt(450, 225).orElseThrow();
    final List<Object> seen = new ArrayList<>();

    // when the top left land takes the top right one's land above the bottom right one
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.showing();
          editor.show(topLeft);
          tool(map, "Reshape").doClick();
          editor.reshapeOutline(
              List.of(
                  new Point(290, 100), new Point(400, 100), new Point(400, 145),
                  new Point(290, 145)));
          find(map, AbstractButton.class, b -> "Apply".equals(b.getText())).doClick();
          seen.add(
              Toast.shown(root.getLayeredPane())
                  .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                  .orElse("no toast"));
        });

    // then
    assertThat(MapXml.neighbors(project.game(), topLeft))
        .as("the two lie side by side now and are connected")
        .contains(bottomRight);
    assertThat(seen)
        .as("the toast says so")
        .containsExactly(
            "✓ Reshaped "
                + topLeft
                + " · "
                + String.join(" and ", new TreeSet<>(List.of(topLeft, bottomRight)))
                + " now connected");
  }

  private static AbstractButton borderTool(final Container in, final DrawEditor.Tool tool) {
    return find(
        in,
        AbstractButton.class,
        b ->
            tool.title(DrawEditor.Paint.BORDER)
                .equals(b.getAccessibleContext().getAccessibleName()));
  }

  @DisplayName("From Map look, Territories opens with the first texture's brush")
  @Test
  void paintsTexturesFromMapLook() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          editor.paintTextures();
          seen.add(map.bannerText().orElse(""));
        });

    // then
    assertThat((String) seen.getFirst())
        .as("the banner of the texture brush")
        .startsWith("Painting " + Textures.names(project.getFiles()).getFirst());
  }

  @DisplayName("The border tool chosen last stays chosen when drawing again")
  @Test
  void lineToolIsKept() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          borderTool(map, DrawEditor.Tool.LINE).doClick();
          map.bannerButton().orElseThrow().doClick();
          tool(map, "Borders").doClick();
          seen.add(map.bannerText().orElseThrow());
          seen.add(borderTool(map, DrawEditor.Tool.LINE).isSelected());
          borderTool(map, DrawEditor.Tool.BRUSH).doClick();
          seen.add(map.bannerText().orElseThrow());
        });

    // then
    assertThat(seen)
        .as("the line's banner and its toggle on; then the brush's")
        .containsExactly(
            "Click points, double-click to end.",
            true,
            "Drag a border line from border to border.");
  }

  @DisplayName("A click on the chosen border tool keeps it, and the banner")
  @Test
  void chosenToolAgainChangesNothing() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          new TerritoriesEditor(project, map).showing();
          final AbstractButton line = borderTool(map, DrawEditor.Tool.LINE);
          line.doClick();
          final AbstractButton stop = map.bannerButton().orElseThrow();
          final Object[] endedBefore = stop.getActionListeners();
          line.doClick();
          seen.add(line.isSelected());
          seen.add(List.of(stop.getActionListeners()).equals(List.of(endedBefore)));
        });

    // then
    assertThat(seen.get(0)).as("still chosen").isEqualTo(true);
    assertThat(seen.get(1))
        .as("the banner not set again, as arming the map again would drop the points set")
        .isEqualTo(true);
  }

  @DisplayName("Reshape is off without a chosen territory; with one it starts with the Bucket and"
      + " has no Brush; an outlined part is previewed and summed up, Apply gives it as one step")
  @Test
  void reshapesWithoutABrush() throws Exception {
    // given Territory 1 at the top left, Territory 2 beside it
    final MapProject project = givenPictureMap();
    final List<Object> seen = new ArrayList<>();
    final List<String> tools = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          final AbstractButton reshape = tool(map, "Reshape");
          seen.add(reshape.isEnabled());
          editor.show("Territory 1");
          seen.add(reshape.isEnabled());
          reshape.doClick();
          seen.add(map.bannerText().orElseThrow());
          all(map)
              .filter(c -> c instanceof JToggleButton && shownIn(map, c))
              .forEach(
                  c ->
                      tools.add(
                          c.getAccessibleContext().getAccessibleName()
                              + (((JToggleButton) c).isSelected() ? " ✓" : "")));
          seen.add(all(map).anyMatch(c -> c instanceof JSpinner && shownIn(map, c)));
          editor.reshapeOutline(
              List.of(
                  new Point(190, -10), new Point(260, -10), new Point(260, 120),
                  new Point(190, 120)));
          seen.add(
              all((Container) editor.page())
                  .anyMatch(
                      c ->
                          c instanceof JLabel l
                              && l.getText() != null
                              && l.getText().contains("1 area from Territory 2")));
          seen.add(map.overlay().isPresent());
          find(map, AbstractButton.class, b -> "Apply".equals(b.getText())).doClick();
          seen.add(map.overlay().isPresent());
        });

    // then
    assertThat(seen.subList(0, 2)).as("off, then on with a territory").containsExactly(false, true);
    assertThat(seen.get(2).toString())
        .as("the banner says what it is for, and where a border is shifted")
        .startsWith("■ Territory 1 · click or outline neighbours' land")
        .contains("Borders › Move");
    assertThat(tools)
        .as("its two tools, the Bucket chosen; no Brush")
        .containsExactly("Bucket ✓", "Polygon");
    assertThat(seen.get(3)).as("and no Size field").isEqualTo(false);
    assertThat(seen.subList(4, 6)).as("summed up and previewed").containsExactly(true, true);
    assertThat(seen.get(6)).as("the preview gone after Apply").isEqualTo(false);
    assertThat(project.getFiles().territoryAt(230, 55)).as("taken").contains("Territory 1");
    project.undo();
    assertThat(project.getFiles().territoryAt(230, 55)).as("one undo").contains("Territory 2");
  }

  @DisplayName("Reshape's bucket takes a neighbour whole: asked first with what it loses, merged")
  @Test
  void reshapeBucketAsksAndMerges() throws Exception {
    // given Territory 2 worth 3 PUs, which a merge loses
    final MapProject project = givenPictureMap();
    project.edit(g -> MapXml.withProduction(g, "Territory 2", 3));
    final List<List<String>> asked = new ArrayList<>();
    final List<String> told = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          final JRootPane root = new JRootPane();
          root.getContentPane().add(editor.page());
          editor.showing();
          editor.show("Territory 1");
          editor.startReshape();
          editor.askTakeWhole =
              (other, lost) -> {
                asked.add(lost);
                return true;
              };
          editor.reshapeBucket(new Point(300, 55));
          editor.applyReshape();
          Toast.shown(root.getLayeredPane())
              .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
              .ifPresent(told::add);
        });

    // then
    assertThat(asked).as("asked once, with its PUs").singleElement().asString().contains("3 PUs");
    assertThat(told)
        .as("the toast names no connection of the territory that is gone")
        .singleElement()
        .asString()
        .startsWith("✓ Reshaped Territory 1")
        .doesNotContain("Territory 2");
    assertThat(MapXml.territories(project.game())).as("merged").doesNotContain("Territory 2");
    assertThat(project.getFiles().territoryAt(300, 55)).as("its land").contains("Territory 1");
  }

  @DisplayName("Join, as in Draw: a click on a territory, then on the one it belongs to, makes"
      + " them one; × (Stop) drops the first click, and Join stays on")
  @Test
  void joinMakesOneTerritoryOfTwoClicks() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<String> seen = new ArrayList<>();
    final List<Optional<String>> chosen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          final Runnable look = () -> seen.add(modeOn(map));
          tool(map, "Join").doClick();
          look.run();
          editor.clickOnMap("Territory 2", new Point(300, 55));
          look.run();
          map.bannerButton().orElseThrow().doClick();
          look.run();
          editor.clickOnMap("Territory 2", new Point(300, 55));
          editor.clickOnMap("Territory 1", new Point(100, 55));
          look.run();
          chosen.add(editor.chosenTerritory());
        });

    // then
    assertThat(seen)
        .as("heading | the pill's badge | the pill's way out: only a first click is left by Stop")
        .containsExactly(
            "Territories · join territories | Joins territories | no button",
            "Territories · join territories | Joins territories | Stop",
            "Territories · join territories | Joins territories | no button",
            "Territories · join territories | Joins territories | no button");
    assertThat(MapXml.territories(project.game()))
        .as("the one clicked first is part of the other")
        .contains("Territory 1")
        .doesNotContain("Territory 2");
    assertThat(project.getFiles().territoryAt(300, 55)).as("its land").contains("Territory 1");
    assertThat(chosen).as("the keeper is chosen").containsExactly(Optional.of("Territory 1"));
    project.undo();
    assertThat(MapXml.territories(project.game())).as("one step").contains("Territory 2");
  }

  @DisplayName("Join keeps its first click when the second is the same territory or a sea zone,"
      + " and drops it when that territory goes, eg by an undo")
  @Test
  void joinKeepsItsFirstClickUntilJoined() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    project.rename("Territory 4", "Delta");
    final List<String> seen = new ArrayList<>();
    final List<Optional<String>> chosen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          tool(map, "Join").doClick();
          editor.clickOnMap("Delta", new Point(300, 165));
          editor.clickOnMap("Delta", new Point(300, 165));
          seen.add(modeOn(map));
          editor.clickOnMap("Sea Zone 1", new Point(100, 260));
          seen.add(modeOn(map));
          project.undo();
          editor.clickOnMap("Territory 1", new Point(100, 55));
          chosen.add(editor.chosenTerritory());
        });

    // then
    assertThat(seen)
        .as("the first click still waits after itself and after sea")
        .containsExactly(
            "Territories · join territories | Joins territories | Stop",
            "Territories · join territories | Joins territories | Stop");
    assertThat(chosen)
        .as("with its territory gone the next click is a first one again, which chooses")
        .containsExactly(Optional.of("Territory 1"));
    assertThat(MapXml.territories(project.game()))
        .as("land and sea stay apart, nothing joined")
        .contains("Territory 1", "Territory 4", "Sea Zone 1");
  }

  @DisplayName("Names, as in Draw: a click on a territory asks its name there; a name the map"
      + " has or an empty one is refused with the reason, and Names stays on")
  @Test
  void namesRenameTheTerritoryClicked() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<String> seen = new ArrayList<>();
    final List<Optional<String>> why = new ArrayList<>();
    final List<Optional<String>> chosen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          tool(map, "Names").doClick();
          editor.clickOnMap("Territory 1", new Point(100, 55));
          for (final String typed : List.of(" Territory 1 ", "Alpha", " ", "Territory 2", "A:B")) {
            why.add(editor.whyNotName("Territory 1", typed));
          }
          editor.nameOnMap("Territory 1", " Alpha ");
          chosen.add(editor.chosenTerritory());
          editor.nameOnMap("Territory 3", "Territory 2");
          editor.nameOnMap("Territory 1", "Gone");
          seen.add(modeOn(map));
        });

    // then
    assertThat(why.subList(0, 2))
        .as("its own name and a free one are fine")
        .containsOnly(Optional.empty());
    assertThat(why.subList(2, 5))
        .as("an empty name, another territory's and one with a colon each have a reason")
        .allMatch(Optional::isPresent);
    assertThat(seen)
        .as("heading | the pill's badge | no way out: a tool that stays chosen")
        .containsExactly("Territories · name territories | Names territories | no button");
    assertThat(MapXml.territories(project.game()))
        .as("renamed as typed, without the blanks; a taken name and a territory that is no more"
            + " change nothing")
        .contains("Alpha", "Territory 2", "Territory 3")
        .doesNotContain("Territory 1", "Gone");
    assertThat(chosen)
        .as("the renamed territory stays chosen")
        .containsExactly(Optional.of("Alpha"));
    project.undo();
    assertThat(MapXml.territories(project.game())).as("one step").contains("Territory 1");
  }

  @DisplayName("A click with Names or Join after a name typed in the panel finds the territory"
      + " under its new name, and Join's first click goes along with a rename")
  @Test
  void clickAfterPendingRenameFindsTheTerritory() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final List<Optional<String>> chosen = new ArrayList<>();

    // when: "Beta" typed into the panel's Name field, not yet taken, then the click on the map;
    // then Join's first click on it, "Gamma" typed in the panel, and the click on its keeper
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          editor.show("Territory 2");
          tool(map, "Names").doClick();
          find(editor.page(), JTextField.class, f -> "Territory 2".equals(f.getText()))
              .setText("Beta");
          editor.clickOnMap("Territory 2", new Point(300, 55));
          chosen.add(editor.chosenTerritory());
          tool(map, "Join").doClick();
          editor.clickOnMap("Beta", new Point(300, 55));
          find(editor.page(), JTextField.class, f -> "Beta".equals(f.getText())).setText("Gamma");
          editor.clickOnMap("Territory 1", new Point(100, 55));
          chosen.add(editor.chosenTerritory());
        });

    // then
    assertThat(chosen)
        .as("the territory at the click by the name it has now; then the keeper of the join")
        .containsExactly(Optional.of("Beta"), Optional.of("Territory 1"));
    assertThat(MapXml.territories(project.game()))
        .as("the renamed territory, clicked first, became part of the one clicked second")
        .contains("Territory 1")
        .doesNotContain("Territory 2", "Beta", "Gamma");
    assertThat(project.getFiles().territoryAt(300, 55)).as("its land").contains("Territory 1");
  }

  /** The map's heading, the pill's badge and the pill's way out, as a mode shows them. */
  private static String modeOn(final MapView map) {
    return map.headingText().orElse("")
        + " | "
        + map.bannerBadge().map(JLabel::getText).orElse("no pill")
        + " | "
        + map.bannerButton()
            .map(b -> b.getAccessibleContext().getAccessibleName())
            .orElse("no button");
  }

  @DisplayName("Land the random start hands out says so under its owner; owned land does not")
  @Test
  void saysNeutralLandIsHandedOut() throws Exception {
    // given: the minimap without owners and with a random start; red south 2 emptied of units,
    // red north 1 given to the Russians
    final MapProject project =
        new MapProject(
            folder.resolve("random.xml"), MapGuideTest.givenRandomStart(), MapFiles.none());
    project.edit(
        game -> {
          Game emptied = MapXml.withOwner(game, NORTH, "Russians");
          for (final var placed : MapXml.units(game, EMPTIED)) {
            emptied =
                MapXml.withUnits(emptied, EMPTIED, placed.getOwner(), placed.getUnitType(), 0);
          }
          return emptied;
        });
    final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));

    // when
    editor.show(EMPTIED);
    final boolean neutral = noteShown(editor);
    editor.show(NORTH);
    final boolean owned = noteShown(editor);

    // then
    assertThat(neutral).as("handed out at the start").isTrue();
    assertThat(owned).as("owned land keeps its owner").isFalse();
  }

  private static final String EMPTIED = "red south 2";

  private static boolean noteShown(final TerritoriesEditor editor) {
    return all((Container) editor.page())
        .anyMatch(
            c ->
                c instanceof JLabel label
                    && label.getText() != null
                    && label.getText().contains("may go to a nation when the game starts"));
  }

  @DisplayName("Show its name on the map, unticked, lists the territory as not drawn, one step")
  @Test
  void hidesNameOnMap() throws Exception {
    final MapProject project = givenMinimap();
    final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
    editor.show(NORTH);

    find(editor.page(), JCheckBox.class, b -> "Show its name on the map".equals(b.getText()))
        .doClick();

    assertThat(project.getFiles().listed(MapFiles.HIDDEN_NAMES))
        .as("the game draws no name on it")
        .containsExactly(NORTH);
    assertThat(
            find(editor.page(), JCheckBox.class, b -> "Show its name on the map".equals(b.getText()))
                .isSelected())
        .as("the inspector shows it")
        .isFalse();
    project.undo();
    assertThat(project.getFiles().properties().containsKey(MapFiles.HIDDEN_NAMES))
        .as("one undo, and no empty key")
        .isFalse();
  }

  /** The editor showing red north 1 with its more options open. */
  private static TerritoriesEditor givenMoreOptions(final MapProject project) {
    final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
    editor.show(NORTH);
    find(editor.page(), AbstractButton.class, b -> b.getText().contains("More options"))
        .doClick();
    return editor;
  }

  /** Sized and laid out as in the window, without one. */
  private static void givenLaidOut(final Component component, final int width, final int height) {
    component.setSize(width, height);
    layOut(component);
  }

  private static void layOut(final Component component) {
    component.doLayout();
    if (component instanceof Container container) {
      for (final Component inner : container.getComponents()) {
        layOut(inner);
      }
    }
  }

  private static <T extends Component> T find(
      final Container in, final Class<T> kind, final Predicate<T> wanted) {
    return all(in)
        .filter(kind::isInstance)
        .map(kind::cast)
        .filter(wanted)
        .findFirst()
        .orElseThrow();
  }

  /** Everything in it, also what a menu in it opens. */
  private static Stream<Component> all(final Container in) {
    return Stream.of(in instanceof JMenu menu ? menu.getMenuComponents() : in.getComponents())
        .flatMap(
            c ->
                c instanceof Container inner
                    ? Stream.concat(Stream.of(c), all(inner))
                    : Stream.of(c));
  }

  private static boolean shows(final Component component) {
    for (Component c = component; c != null; c = c.getParent()) {
      if (!c.isVisible()) {
        return false;
      }
    }
    return true;
  }

  /** The Paint menu's entry of the text, in a menu of it too; a texture's tile by its name. */
  private static AbstractButton menuItem(final TerritoriesEditor editor, final String text) {
    return find(
        editor.paintMenu(),
        AbstractButton.class,
        i -> text.equals(i.getText()) || text.equals(i.getToolTipText()));
  }

  @DisplayName("The Paint menu is short: a menu per kind of brush, Capital at the top level")
  @Test
  void paintMenuCascades() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<String> top = new ArrayList<>();
    final Map<String, List<String>> inside = new LinkedHashMap<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          for (final Component c : editor.paintMenu().getComponents()) {
            final JMenuItem item = (JMenuItem) c;
            top.add(item.getText() + (item instanceof JMenu ? " ›" : ""));
            if (item instanceof JMenu menu) {
              inside.put(
                  menu.getText(),
                  Stream.of(menu.getMenuComponents())
                      .filter(JMenuItem.class::isInstance)
                      .map(i -> ((JMenuItem) i).getText())
                      // the textures' tiles, listed below, have no text
                      .filter(text -> !text.isEmpty())
                      .toList());
            }
          }
          inside.put(
              "tiles",
              all(editor.paintMenu())
                  .filter(c -> c instanceof AbstractButton b && b.getIcon() != null)
                  .filter(c -> ((AbstractButton) c).getIcon().getIconWidth() == 48)
                  .map(c -> ((AbstractButton) c).getToolTipText())
                  .toList());
        });

    // then
    assertThat(top)
        .as("seven rows, so the menu fits a small window")
        .containsExactly(
            "Owner ›",
            "Capital",
            "PUs per turn ›",
            "Units ›",
            "Passable ›",
            "Terrain effects ›",
            "Textures ›");
    assertThat(inside.get("Owner"))
        .as("the nations, then No owner")
        .containsExactly("Russians", "Italians", "No owner");
    assertThat(inside.get("PUs per turn"))
        .as("the usual values, then any other")
        .containsExactly(
            "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "12", "15", "20", "Other…");
    assertThat(inside.get("Units"))
        .as("copy and clear")
        .containsExactly("Copy units of the chosen one", "Clear units");
    assertThat(inside.get("Passable"))
        .as("both ways")
        .containsExactly("Impassable", "Passable");
    assertThat(inside.get("Textures"))
        .as("below the tiles")
        .containsExactly("No texture", "Import texture…", "Find textures in the map…");
    assertThat(inside.get("tiles"))
        .as("a 48 px tile per texture, named in its tool tip")
        .containsExactlyElementsOf(Textures.PREMADE);
  }

  @DisplayName("Find textures shows the bar above the map while it looks, and ends it")
  @Test
  void findTexturesShowsTheBar() throws Exception {
    // given: a saved map with a picture to look in
    final MapProject project =
        MapProject.newMap(
                "Island Wars",
                MapPictureTest.givenPicture(),
                List.of("Red"),
                folder.resolve("maps"))
            .project();
    final List<String> shown = new ArrayList<>();
    final List<MapView> maps = new ArrayList<>();

    // when: started, then the map changed, so the end tells that and asks nothing
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          maps.add(map);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          menuItem(editor, "Find textures in the map…").doClick();
          shown.add(map.progressText());
          project.edit(game -> MapXml.withNation(game, "Blue"));
        });
    for (int tries = 0; tries < 200 && !maps.getFirst().progressText().isEmpty(); tries++) {
      Thread.sleep(50);
      SwingUtilities.invokeAndWait(() -> {});
    }

    // then
    assertThat(shown).as("while it looks").containsExactly("Looking for textures in the map…");
    assertThat(maps.getFirst().progressText()).as("ended once done").isEmpty();
  }

  @DisplayName("A PU brush paints the value typed into the pill's field, each stroke one step")
  @Test
  void puBrushPaintsTheBannersValue() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          menuItem(editor, "7").doClick();
          seen.add(map.bannerText().orElseThrow());
          final JSpinner value = find(map, JSpinner.class, s -> s.getValue().equals(7));
          editor.paintStroke(List.of(NORTH));
          seen.add(MapXml.production(project.game(), NORTH));
          // typed, without Enter: a press on the map takes no focus from the field
          ((JSpinner.DefaultEditor) value.getEditor()).getTextField().setText("13");
          final Game before = project.game();
          editor.paintStroke(List.of(NORTH, SEA));
          seen.add(MapXml.production(project.game(), NORTH));
          seen.add(MapXml.production(project.game(), SEA));
          project.undo();
          seen.add(project.game() == before);
        });

    // then
    assertThat(seen)
        .as("the menu's 7, then the typed 13 on the whole stroke, which one undo takes back")
        .containsExactly(
            "Painting PUs per turn: click or drag across territories to give them",
            7,
            13,
            13,
            true);
  }

  @DisplayName("The inspector's link, title and fields start where the tool's title does")
  @Test
  void inspectorStartsAtTheEdge() throws Exception {
    final MapProject project = givenMinimap();
    final List<Integer> lefts = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          editor.show(NORTH);
          givenLaidOut(editor.page(), 320, 800);
          final AbstractButton back =
              find(editor.page(), AbstractButton.class, b -> "← All territories".equals(b.getText()));
          final JLabel name = find(editor.page(), JLabel.class, l -> "Name".equals(l.getText()));
          lefts.add(xIn(editor.page(), back) + back.getInsets().left);
          lefts.add(xIn(editor.page(), name));
        });

    assertThat(lefts).as("the back link's text and the Name label at the page's edge").containsOnly(0);
  }

  private static int xIn(final Component page, final Component part) {
    return SwingUtilities.convertPoint(part.getParent(), part.getLocation(), page).x;
  }

  @DisplayName("A text typed, committed and then cleared clears the option too")
  @Test
  void clearedTextClearsTheOption() throws Exception {
    final MapProject project = givenMinimap();
    final List<List<String>> after = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = givenMoreOptions(project);
          final JTextField resources =
              (JTextField)
                  find(editor.page(), JLabel.class, l -> "Resources per turn".equals(l.getText()))
                      .getLabelFor();
          resources.setText("2:Ore");
          resources.postActionEvent();
          after.add(TerritoryXml.values(project.game(), NORTH, "resources"));
          resources.setText("");
          resources.postActionEvent();
          after.add(TerritoryXml.values(project.game(), NORTH, "resources"));
        });

    assertThat(after)
        .as("committed, then cleared again")
        .containsExactly(List.of("2:Ore"), List.of());
  }

  @DisplayName("Another territory chosen shows its inspector from the top")
  @Test
  void anotherTerritoryScrollsInspectorToTop() throws Exception {
    final MapProject project = givenMinimap();
    final List<Point> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = givenMoreOptions(project);
          givenLaidOut(editor.page(), 340, 300);
          final JViewport inspector =
              find(editor.page(), JViewport.class, v -> v.getView() instanceof Form);
          inspector.setViewPosition(new Point(0, 200));
          seen.add(inspector.getViewPosition());

          editor.show(MapXml.territories(project.game()).getLast());
          layOut(editor.page());
          seen.add(inspector.getViewPosition());
        });

    assertThat(seen.getFirst()).as("scrolled down first").isEqualTo(new Point(0, 200));
    assertThat(seen.getLast()).as("back at the top").isEqualTo(new Point());
  }

  @DisplayName("A territory chosen in the list is scrolled into view on the map")
  @Test
  void listChoiceScrollsTheMap() throws Exception {
    final MapProject project = givenPictureMap();
    final List<JViewport> viewport = new ArrayList<>();
    final List<Point> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          givenLaidOut(map, 400, 400);
          // bigger than the view, so there is room to scroll
          find(map, MapCanvas.class, c -> true).zoomBy(4);
          layOut(map);
          viewport.add(find(map, JViewport.class, v -> v.getView() != null));
          seen.add(viewport.getFirst().getViewPosition());

          find(editor.page(), JList.class, l -> true)
              .setSelectedValue(MapXml.territories(project.game()).getLast(), false);
        });
    // a map not showing scrolls later
    SwingUtilities.invokeAndWait(() -> seen.add(viewport.getFirst().getViewPosition()));

    assertThat(seen.getLast()).as("moved to the territory").isNotEqualTo(seen.getFirst());
  }

  @DisplayName("The owner brush from Paint gives land its owner, leaves sea zones and says so")
  @Test
  void ownerBrushPaintsLandOnly() throws Exception {
    final MapProject project = givenMinimap();
    final List<Object> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          menuItem(editor, "Italians").doClick();

          editor.clickOnMap(NORTH);
          editor.clickOnMap(SEA);
          seen.add(map.bannerText());
        });

    assertThat(MapXml.owner(project.game(), NORTH))
        .as("land painted")
        .contains("Italians");
    assertThat(MapXml.owner(project.game(), SEA)).as("sea zone left as it is").isEmpty();
    assertThat(seen)
        .as("the banner says what a click does")
        .containsExactly(
            Optional.of(
                "Painting owner Italians: click or drag across land to give it to Italians. Sea"
                    + " zones stay as they are."));
  }

  @DisplayName(
      "Paint is a roller with its name and ▾, not Draw's bucket, found by its name; with a brush"
          + " chosen it says what it paints, also above the map and in the pill")
  @Test
  void paintIsAnIcon() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<AbstractButton> paint = new ArrayList<>();
    final List<Object> said = new ArrayList<>();
    final List<Boolean> escaped = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          said.add(tool(map, "Paint").getText());
          menuItem(editor, "Italians").doClick();
          said.add(map.headingText().orElse(""));
          said.add(map.bannerBadge().map(JLabel::getText).orElse(""));
          said.add(map.bannerButton().isPresent());
          paint.add(
              find(
                  map,
                  AbstractButton.class,
                  b -> "Paint".equals(b.getAccessibleContext().getAccessibleName())));
          said.add(paint.getFirst().getText());
          said.add(paint.getFirst().isSelected());
          // Select is the neutral tool: Esc goes back to it
          escaped.add(editor.isPainting());
          final MapCanvas canvas = find(map, MapCanvas.class, c -> true);
          final javax.swing.KeyStroke escape =
              javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0);
          SwingUtilities.notifyAction(
              canvas
                  .getActionMap()
                  .get(
                      canvas
                          .getInputMap(javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW)
                          .get(escape)),
              escape,
              new java.awt.event.KeyEvent(
                  canvas,
                  java.awt.event.KeyEvent.KEY_PRESSED,
                  0,
                  0,
                  java.awt.event.KeyEvent.VK_ESCAPE,
                  java.awt.event.KeyEvent.CHAR_UNDEFINED),
              canvas,
              0);
          escaped.add(editor.isPainting());
          escaped.add(tool(map, "Select").isSelected());
        });

    // then
    final AbstractButton button = paint.getFirst();
    assertThat(said)
        .as("Paint ▾ at first; with the owner brush the heading and the pill say what is painted,"
            + " and the pill has no button: Select ends it; Paint's name says what it paints,"
            + " the arrow beside it, and it is on while painting")
        .containsExactly(
            "Paint ▾", "Territories · paint owner", "Paints owner", false, "Paint: Owner ▾", true);
    assertThat(escaped)
        .as("painting, then Esc: no brush, Select chosen")
        .containsExactly(true, false, true);
    assertThat(button.getIcon())
        .as("a roller, as it paints whole territories")
        .isEqualTo(new MakerIcon(MakerIcon.Glyph.PAINT, Theme.MAP_TOOL_ICON));
    assertThat(button.getToolTipText())
        .as("says what it does")
        .isEqualTo(
            "Paint: give many territories an owner, a capital, PUs, units, rules, effects or"
                + " textures");
  }

  @DisplayName("Copy units names its source and is off until a territory is chosen")
  @Test
  void copyUnitsNeedsAChosenTerritory() throws Exception {
    final MapProject project = givenMinimap();
    final List<String> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          final JMenuItem before =
              find(editor.paintMenu(), JMenuItem.class, i -> i.getText().startsWith("Copy units"));
          seen.add(before.isEnabled() + " " + before.getToolTipText());

          editor.show(NORTH);
          final JMenuItem after =
              find(editor.paintMenu(), JMenuItem.class, i -> i.getText().startsWith("Copy units"));
          seen.add(after.isEnabled() + " " + after.getText());
        });

    assertThat(seen)
        .as("off with the reason, then on with the source in its label")
        .containsExactly("false Choose a territory first", "true Copy units of red north 1");
  }

  @DisplayName("A taken name on Enter keeps the territory's name and the text typed, with why")
  @Test
  void takenNameIsRefusedInline() throws Exception {
    final MapProject project = givenMinimap();
    final List<Object> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          editor.show(NORTH);
          final JTextField name =
              (JTextField)
                  find(editor.page(), JLabel.class, l -> "Name".equals(l.getText())).getLabelFor();

          name.setText("red capitol");
          name.postActionEvent();
          seen.add(name.getText());
          seen.add(
              find(editor.page(), FieldError.class, FieldError::hasProblem).getText());
        });

    assertThat(MapXml.territories(project.game())).as("name kept").contains(NORTH);
    assertThat(seen)
        .as("the typed text stays, the error says why")
        .containsExactly(
            "red capitol", "! Already used, empty, or holds : < (. Kept \"red north 1\".");
  }

  @DisplayName("Removing a capital and victory city says what goes with it")
  @Test
  void removeDetailsListCapitalAndVictoryCity() throws Exception {
    final MapProject project = givenMinimap();

    final List<String> details = TerritoriesEditor.removeDetails(project.game(), "red capitol");

    assertThat(details)
        .as("capital and victory city")
        .containsExactly("It is the capital of Russians.", "It is a victory city.");
  }

  @DisplayName("Split with a line shows the split card; Split makes the new territory in one step")
  @Test
  void splitWithALine() throws Exception {
    final MapProject project = givenPictureMap();
    final String territory = givenLand(project);
    final Rectangle bounds = project.getFiles().polygons().get(territory).getFirst().getBounds();
    final int middle = bounds.x + bounds.width / 2;
    final List<Point> across =
        List.of(new Point(middle, bounds.y - 4), new Point(middle, bounds.y + bounds.height + 4));
    final int before = MapXml.territories(project.game()).size();
    final List<Object> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.show(territory);
          find(editor.page(), AbstractButton.class, b -> "Split with a line…".equals(b.getText()))
              .doClick();
          seen.add(map.bannerText());
          editor.lineDrawn(across);
          seen.add(shows(find(editor.page(), JLabel.class, l -> l.getText().equals("Split " + territory))));
          find(editor.page(), AbstractButton.class, b -> "Split".equals(b.getText())).doClick();
          seen.add(map.bannerText());
        });
    final int after = MapXml.territories(project.game()).size();
    project.undo();

    assertThat(seen)
        .as("banner, split card, banner gone")
        .containsExactly(
            Optional.of(
                "Splitting "
                    + territory
                    + ": drag a line across it, from outside its border to outside again."),
            true,
            Optional.empty());
    assertThat(after).as("one more territory").isEqualTo(before + 1);
    assertThat(MapXml.territories(project.game())).as("one undo takes it back").hasSize(before);
  }

  @DisplayName("The split card says at once why a typed name is refused; Split is off then")
  @Test
  void splitCardRefusesNames() throws Exception {
    final MapProject project = givenPictureMap();
    final String territory = givenLand(project);
    final Rectangle bounds = project.getFiles().polygons().get(territory).getFirst().getBounds();
    final int middle = bounds.x + bounds.width / 2;
    final List<Object> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          editor.show(territory);
          find(editor.page(), AbstractButton.class, b -> "Split with a line…".equals(b.getText()))
              .doClick();
          editor.lineDrawn(
              List.of(
                  new Point(middle, bounds.y - 4),
                  new Point(middle, bounds.y + bounds.height + 4)));
          final JTextField name =
              find(editor.page(), JTextField.class, f -> f.getText().equals(territory + " 2"));
          final AbstractButton split =
              find(editor.page(), AbstractButton.class, b -> "Split".equals(b.getText()));
          name.setText(territory);
          seen.add(split.isEnabled());
          seen.add(problems(editor));
          name.setText(" ");
          seen.add(split.isEnabled());
          seen.add(problems(editor));
        });

    assertThat(seen)
        .as("a taken name: off, with why; a blank one: off, without a message")
        .containsExactly(
            false, List.of("! Already used by a territory, nation or unit"), false, List.of());
  }

  private static List<String> problems(final TerritoriesEditor editor) {
    return all(editor.page())
        .filter(c -> c instanceof FieldError e && e.hasProblem())
        .map(c -> ((FieldError) c).getText())
        .toList();
  }

  @DisplayName("A line that does not cut the territory says so in the banner")
  @Test
  void lineNotCuttingSaysSo() throws Exception {
    final MapProject project = givenPictureMap();
    final String territory = givenLand(project);
    final List<Object> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.show(territory);
          find(editor.page(), AbstractButton.class, b -> "Split with a line…".equals(b.getText()))
              .doClick();

          editor.lineDrawn(List.of(new Point(-50, -50), new Point(-10, -50)));
          seen.add(map.bannerText());
        });

    assertThat(seen)
        .as("the banner tells to drag again")
        .containsExactly(
            Optional.of(
                "That line doesn't cut "
                    + territory
                    + " in two. Drag again, from outside to outside."));
  }

  @DisplayName("All territories goes back to the list, the territory still chosen")
  @Test
  void backToTheList() throws Exception {
    final MapProject project = givenMinimap();
    final List<Object> seen = new ArrayList<>();

    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          editor.show(NORTH);
          final JList<?> list = find(editor.page(), JList.class, l -> true);
          seen.add(shows(list));

          find(editor.page(), AbstractButton.class, b -> "← All territories".equals(b.getText()))
              .doClick();
          seen.add(shows(list));
          seen.add(list.getSelectedValue());
        });

    assertThat(seen)
        .as("the territory card first, then the list with the territory chosen")
        .containsExactly(false, true, NORTH);
  }

  /** The first land territory found in the picture. */
  private static String givenLand(final MapProject project) {
    return MapXml.territories(project.game()).stream()
        .filter(t -> !MapXml.isWater(project.game(), t))
        .findFirst()
        .orElseThrow();
  }

  @DisplayName("The Capital brush makes owned land its owner's capital; sea and unowned land stay")
  @Test
  void capitalBrushMarksOwnedLand() throws Exception {
    // given
    final MapProject project = givenMinimap();
    project.edit(g -> MapXml.withOwner(g, "red north 2", null));
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          menuItem(editor, "Capital").doClick();
          editor.clickOnMap(NORTH);
          seen.add(MapXml.capitalOf(project.game(), NORTH));
          for (final String unchanged : List.of(SEA, "red north 2")) {
            final Object before = project.game();
            editor.clickOnMap(unchanged);
            seen.add(project.game() == before);
          }
        });

    // then
    assertThat(seen)
        .as("Russians' capital; the sea zone and the land without owner unchanged")
        .containsExactly(Optional.of("Russians"), true, true);
  }

  @DisplayName("Painting another owner keeps the land step as the goal, with a box of nations")
  @Test
  void paintOwnerKeepsTheLandGoal() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          map.showStep(MapGuide.Step.Id.LAND);
          editor.paintOwner("Italians");
          seen.add(map.goalStep());
          seen.add(map.bannerText().orElseThrow());
          seen.add(
              find(
                      map,
                      JComboBox.class,
                      box -> !(box.getSelectedItem() instanceof DrawEditor.BorderShape))
                  .getSelectedItem());
        });

    // then
    assertThat(seen)
        .as("still the land step, painting the Italians, chosen in the box")
        .containsExactly(
            Optional.of(MapGuide.Step.Id.LAND),
            "Painting owner Italians: click or drag across land to give it to Italians. Sea zones"
                + " stay as they are.",
            "Italians");
  }

  @DisplayName("A terrain effect painted shows Back to Terrain effects, which opens it there")
  @Test
  void paintEffectLeadsBack() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<String> opened = new ArrayList<>();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor =
              new TerritoriesEditor(
                  project, map, (tool, item) -> opened.add(tool + ": " + item), picture -> {});
          editor.showing();
          editor.paintEffect("Forest");
          seen.add(map.goalText().orElseThrow());
          find(map, AbstractButton.class, b -> "Back to Terrain effects".equals(b.getText()))
              .doClick();
        });

    // then
    assertThat(seen).as("the effect is the goal").containsExactly("Terrain effect Forest");
    assertThat(opened).as("back to the effect").containsExactly("Terrain effects: Forest");
  }

  @DisplayName("A stroke of the owner brush paints all the land it passed as one step")
  @Test
  void strokePaintsAsOneStep() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<String> land = List.of(NORTH, "red north 2", "red middle 1");
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          editor.showing();
          menuItem(editor, "Italians").doClick();
          editor.paintStroke(List.of(NORTH, "red north 2", SEA, "red middle 1"));
          land.forEach(t -> seen.add(MapXml.owner(project.game(), t)));
          seen.add(MapXml.owner(project.game(), SEA));
          project.undo();
          seen.add(MapXml.owner(project.game(), NORTH));
        });

    // then
    assertThat(seen.subList(0, 3))
        .as("each land territory passed is Italian")
        .containsOnly(Optional.of("Italians"));
    assertThat(seen.get(3)).as("the sea zone stays as it is").isEqualTo(Optional.empty());
    assertThat(seen.get(4))
        .as("one undo takes back the whole stroke")
        .isNotEqualTo(Optional.of("Italians"));
  }

  @DisplayName("A texture stroke paints land and sea as one step; the banner moves the texture")
  @Test
  void texturePaintsAndMoves() throws Exception {
    // given
    final MapProject project = givenMinimap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          menuItem(editor, "Coastal sea").doClick();
          editor.paintStroke(List.of(NORTH, SEA));
          seen.add(project.getFiles().textures());
          find(map, JSpinner.class, s -> s.getToolTipText().contains("right")).setValue(7);
          seen.add(project.getFiles().textureOffset("Coastal sea"));
          project.undo();
          project.undo();
          seen.add(project.getFiles().textures());
        });

    // then
    assertThat(seen.get(0))
        .as("each territory passed has the texture")
        .isEqualTo(Map.of(NORTH, "Coastal sea", SEA, "Coastal sea"));
    assertThat(seen.get(1)).as("X moves the texture").isEqualTo(new Point(7, 0));
    assertThat(seen.get(2)).as("the offset and the whole stroke are one step each").isEqualTo(Map.of());
  }

  @DisplayName("The map shows textures while a texture brush or No texture is chosen, else not")
  @Test
  void texturesShowWithTheirBrushes() throws Exception {
    // given: Territory 1 in forest, on screen within (0, 0) to (100, 55)
    final MapProject project = givenPictureMap();
    project.editFiles(files -> files.withTexture("Territory 1", Optional.of("Forest")));
    final List<Integer> changed = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          final MapCanvas canvas = find(map, MapCanvas.class, c -> true);
          canvas.setSize(400, 300);
          // the picture would be made smaller in the background
          canvas.hidePicture();
          final BufferedImage before = shown(canvas);
          menuItem(editor, "Forest").doClick();
          changed.add(changedPixels(before, shown(canvas)));
          menuItem(editor, "Impassable").doClick();
          changed.add(changedPixels(before, shown(canvas)));
          menuItem(editor, "No texture").doClick();
          changed.add(changedPixels(before, shown(canvas)));
          tool(map, "Select").doClick();
          changed.add(changedPixels(before, shown(canvas)));
        });

    // then: of Territory 1's 5,500 pixels on screen
    assertThat(changed.get(0)).as("the forest brush shows the trees").isGreaterThan(50);
    assertThat(changed.get(0))
        .as("as sparse strokes: the owner's color stays between them")
        .isLessThan(5500 / 2);
    assertThat(changed.get(1)).as("another brush does not").isZero();
    assertThat(changed.get(2)).as("No texture shows what it clears").isGreaterThan(50);
    assertThat(changed.get(3)).as("gone once painting is done").isZero();
  }

  private static BufferedImage shown(final MapCanvas canvas) {
    final BufferedImage shown = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
    final java.awt.Graphics2D g = shown.createGraphics();
    canvas.paint(g);
    g.dispose();
    return shown;
  }

  /** How many pixels within Territory 1 on screen differ. */
  private static int changedPixels(final BufferedImage before, final BufferedImage after) {
    int changed = 0;
    for (int y = 0; y < 55; y++) {
      for (int x = 0; x < 100; x++) {
        changed += before.getRGB(x, y) != after.getRGB(x, y) ? 1 : 0;
      }
    }
    return changed;
  }

  @DisplayName("The Ellipse draws a closed ring into the picture, one step; it makes a new area")
  @Test
  void circleDrawsARing() throws Exception {
    // given: Territory 4 is the grey quarter at the bottom right, (200, 110) to (400, 220)
    final MapProject project = givenPictureMap();
    final BufferedImage before = project.getFiles().picture().orElseThrow();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          borderTool(map, DrawEditor.Tool.ELLIPSE).doClick();
          seen.add(map.bannerText().orElseThrow());
          editor.borders().drawn(MapCanvas.ellipse(new Point(240, 130), new Point(360, 200)));
        });
    final BufferedImage after = project.getFiles().picture().orElseThrow();
    final int areasBefore = MapPicture.detect(before).territories().size();
    final int areasAfter = MapPicture.detect(after).territories().size();
    project.undo();

    // then
    assertThat(seen)
        .as("the ellipse's banner")
        .containsExactly("Drag from corner to corner.");
    assertThat(after.getRGB(240, 165) & 0xFFFFFF).as("the ring in the lines' color").isZero();
    assertThat(after.getRGB(300, 165) & 0xFFFFFF).as("its inside as it was").isNotZero();
    assertThat(areasAfter).as("Make territories finds the inside").isEqualTo(areasBefore + 1);
    assertThat(project.getFiles().picture())
        .as("one undo, the picture as before")
        .containsSame(before);
  }

  @DisplayName("Territory picture files: safe names, each once in an export, ignoring case")
  @Test
  void pictureFileNames() {
    // given
    final List<String> territories =
        List.of("Sea Zone 1", "A/B\\C:D?", "A_B_C_D_", "north", "North", "CON", "Cape.");

    // when
    final Map<String, String> files = TerritoriesEditor.pictureFiles(territories);

    // then
    assertThat(files)
        .as("plain names stay; others made safe; a clash numbered")
        .containsExactly(
            Map.entry("Sea Zone 1", "Sea Zone 1.png"),
            Map.entry("A/B\\C:D?", "A_B_C_D_.png"),
            Map.entry("A_B_C_D_", "A_B_C_D_ (2).png"),
            Map.entry("north", "north.png"),
            Map.entry("North", "North (2).png"),
            Map.entry("CON", "CON_.png"),
            Map.entry("Cape.", "Cape_.png"));
  }

  @DisplayName("Exporting again keeps the positions of territories exported before")
  @Test
  void picturePositionsMerge() {
    // given
    final List<String> before = List.of("Alpha;Alpha.png;1;2", "Beta;Beta.png;3;4");
    final Map<String, String> now = Map.of("Beta", "Beta;Beta.png;5;6");

    // when
    final List<String> merged = TerritoriesEditor.withPositions(before, now);

    // then
    assertThat(merged)
        .as("Alpha kept, Beta's line replaced")
        .containsExactly("Alpha;Alpha.png;1;2", "Beta;Beta.png;5;6");
  }

  @DisplayName("For the units step a land territory without units is chosen, its Add units shown")
  @Test
  void choosesATerritoryForUnits() throws Exception {
    // given: a map from a picture, no units anywhere
    final MapProject project = givenPictureMap();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          editor.showing();
          editor.paintCapitals();
          editor.select();
          seen.add(map.bannerText().isPresent());
          editor.chooseForUnits();
          seen.add(
              all(editor.page())
                  .anyMatch(
                      c -> c instanceof AbstractButton b && "+ Add units".equals(b.getText())));
        });

    // then
    assertThat(seen)
        .as("the capital brush is gone; a land territory is open with its Add units")
        .containsExactly(false, true);
  }

  @DisplayName("The Places menu: kinds by name, the sea zones' last, (none) where none shows")
  @Test
  void placesMenuInPlainWords() throws Exception {
    // given: a map from a picture, no place set yet
    final MapProject project = givenPictureMap();
    final List<String> items = new ArrayList<>();
    final List<String> tips = new ArrayList<>();
    final List<String> layOut = new ArrayList<>();
    final List<String> create = new ArrayList<>();
    final List<String> disabled = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          for (final Component c : editor.placesMenu().getComponents()) {
            if (c instanceof JMenu menu) {
              items.add(menu.getText());
              final List<String> texts = menu.getText().startsWith("Lay out") ? layOut : create;
              Stream.of(menu.getMenuComponents())
                  .filter(JMenuItem.class::isInstance)
                  .map(JMenuItem.class::cast)
                  .forEach(
                      item -> {
                        texts.add(item.getText());
                        if (!item.isEnabled()) {
                          disabled.add(item.getText());
                        }
                      });
            } else if (c instanceof JMenuItem item) {
              // the grey of "(none)" is HTML
              items.add(item.getText().replaceAll("<[^>]+>", ""));
              tips.add(item.getToolTipText());
            } else {
              items.add("—");
            }
          }
        });

    // then
    assertThat(items)
        .as("units, the kinds by name, the sea zones' own, the two menus, the reload; (none) only"
            + " for kinds no territory shows, found places count")
        .containsExactly(
            "Unit places",
            "Capitals (none)",
            "Centers",
            "Comments (none)",
            "Decorations (none)",
            "Names",
            "PUs (none)",
            "Terrain effects (none)",
            "Victory cities (none)",
            "—",
            "Blockades (none)",
            "Convoys (none)",
            "Kamikaze (none)",
            "—",
            "Lay out unit places",
            "Create missing places",
            "Reload all places from the files");
    assertThat(tips.get(0)).as("the file only in the tool tip").endsWith("place.txt");
    assertThat(tips.get(5)).as("the names' file").endsWith("name_place.txt");
    assertThat(tips.get(6))
        .as("PUs: where the game draws the number, as the Values view shows it at the center")
        .startsWith("Where the game draws a territory's PUs; the Values view shows them at its")
        .endsWith("pu_place.txt");
    assertThat(layOut)
        .as("no territory chosen: each layout for all")
        .containsExactly(
            "Round the center — in all territories",
            "In rows below the center — in all territories");
    assertThat(create)
        .as("how many are missing per kind: 5 territories, none with a value or capital")
        .startsWith("Unit places — 5 missing", "Names — 5 missing", "PUs — none missing")
        .endsWith("All kinds — 10 missing");
    assertThat(disabled)
        .as("nothing to create: off")
        .contains("PUs — none missing", "Capitals — none missing");
  }

  @DisplayName("Create missing places gives every territory its place as one step")
  @Test
  void createsMissingPlaces() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final MapFiles files = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            new TerritoriesEditor(project, givenMap(project))
                .createMissingPlaces(List.of(MapCanvas.PlaceKind.UNITS, MapFiles.Marker.NAME)));

    // then
    assertThat(project.getFiles().places().units()).as("unit places for all 5").hasSize(5);
    assertThat(project.getFiles().places().markers(MapFiles.Marker.NAME))
        .as("and names")
        .hasSize(5);
    project.undo();
    assertThat(project.getFiles()).as("one undo takes all back").isSameAs(files);
  }

  @DisplayName("Merge into this: each click on the map merges that territory, the keeper stays")
  @Test
  void mergeModeMergesClicked() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final JRootPane window = new JRootPane();
    final List<Object> seen = new ArrayList<>();
    final List<MapView> maps = new ArrayList<>();

    // when: land clicked, then open sea
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          maps.add(map);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          window.getContentPane().add(editor.page());
          editor.show("Territory 1");
          find(editor.page(), AbstractButton.class, b -> "Merge into this…".equals(b.getText()))
              .doClick();
          seen.add(map.bannerText());
          editor.clickOnMap("Territory 2");
          editor.clickOnMap("Sea Zone 1", new Point(100, 260));
          seen.add(map.bannerText().isPresent());
          seen.add(
              all(editor.page())
                  .anyMatch(c -> c instanceof JTextField f && "Territory 1".equals(f.getText())));
        });
    awaitSearch(maps.getFirst());

    // then
    assertThat(seen)
        .as("the banner; still merging after the clicks; the keeper still shown")
        .containsExactly(
            Optional.of(
                "Merging into Territory 1: click each territory that belongs to it,"
                    + " or an island in the sea. Esc ends."),
            true,
            true);
    assertThat(toastIn(window))
        .as("open sea is refused")
        .startsWith("! Not merged: Territory 1 is land and Sea Zone 1 is a sea zone");
    assertThat(MapXml.territories(project.game()))
        .as("the land clicked is part of it now; the sea zone, refused, stays")
        .doesNotContain("Territory 2")
        .contains("Territory 1", "Sea Zone 1");
    assertThat(project.getFiles().polygons().get("Territory 1")).as("two outlines").hasSize(2);
    project.undo();
    assertThat(MapXml.territories(project.game())).as("one step per click").contains("Territory 2");
  }

  @DisplayName("Merge into this: a click on an islet in the sea adds it to the land, one step")
  @Test
  void mergeModeAddsIsland() throws Exception {
    // given: an islet in the sea that is no territory of its own
    final MapProject project = MapProject.newEmpty();
    project.loadPicture(
        MapProjectTest.givenPictureWithIslet(), MapPicture.detect(MapPictureTest.givenPicture()));
    final JRootPane window = new JRootPane();
    final List<MapView> maps = new ArrayList<>();
    final Game game = project.game();
    final MapFiles files = project.getFiles();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final MapView map = givenMap(project);
          maps.add(map);
          final TerritoriesEditor editor = new TerritoriesEditor(project, map);
          window.getContentPane().add(editor.page());
          editor.show("Territory 1");
          find(editor.page(), AbstractButton.class, b -> "Merge into this…".equals(b.getText()))
              .doClick();
          editor.clickOnMap("Sea Zone 1", new Point(300, 260));
        });
    awaitSearch(maps.getFirst());

    // then
    assertThat(toastIn(window)).as("told, with Undo").startsWith("✓ Added an island to Territory 1");
    assertThat(project.getFiles().polygons().get("Territory 1"))
        .as("its own outline and the islet's")
        .hasSize(2);
    assertThat(MapXml.neighbors(project.game(), "Territory 1"))
        .as("connected to the sea zone")
        .contains("Sea Zone 1");
    project.undo();
    assertThat(project.game()).as("one undo takes the connection back").isSameAs(game);
    assertThat(project.getFiles().polygons())
        .as("and the outline")
        .isEqualTo(files.polygons());
  }

  /** Waits until the map's progress bar, eg of the island search, has ended. */
  private static void awaitSearch(final MapView map) throws Exception {
    for (int tries = 0; tries < 200 && !map.progressText().isEmpty(); tries++) {
      Thread.sleep(20);
      SwingUtilities.invokeAndWait(() -> {});
    }
    SwingUtilities.invokeAndWait(() -> {});
  }

  private static String toastIn(final JRootPane window) throws Exception {
    final List<String> told = new ArrayList<>();
    SwingUtilities.invokeAndWait(
        () ->
            told.add(
                Toast.shown(window.getLayeredPane())
                    .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                    .orElse("")));
    return told.getFirst();
  }

  @DisplayName("Remove territories lists the smallest first, each with its area")
  @Test
  void removeListSmallestFirst() {
    // given
    final MapFiles files =
        new MapFiles(
            Optional.empty(),
            Map.of(
                "Big",
                List.of(givenSquare(0, 100)),
                "Islands",
                List.of(givenSquare(200, 10), givenSquare(300, 40))),
            Map.of(),
            new Properties(),
            Optional.empty(),
            Map.of(),
            Map.of(),
            Optional.empty(),
            MapFiles.Places.none());

    // when
    final List<String> lines =
        TerritoriesEditor.smallestFirst(List.of("Big", "Islands", "Ghost"), files).stream()
            .map(t -> TerritoriesEditor.areaLine(t, files))
            .toList();

    // then
    assertThat(lines)
        .as("one without an outline, then by the area of all its outlines")
        .containsExactly("Ghost · not on the map", "Islands · 1,700 px²", "Big · 10,000 px²");
  }

  private static Polygon givenSquare(final int at, final int side) {
    return new Polygon(
        new int[] {at, at + side, at + side, at}, new int[] {0, 0, side, side}, 4);
  }

  @DisplayName("What a merge drops is told: the other's owner, units and value")
  @Test
  void mergeLossesAreTold() throws Exception {
    // given
    final MapProject project = givenMinimap();

    // when
    final List<String> lost = TerritoriesEditor.mergeLosses(project.game(), "blue north 1", NORTH);
    final List<String> ofSea = TerritoriesEditor.mergeLosses(project.game(), "sea zone 2", SEA);

    // then
    assertThat(lost)
        .as("another owner's land with units and a value")
        .contains("Its owner, Russians.", "Its starting units.");
    assertThat(lost).as("its value").anyMatch(line -> line.endsWith("per turn."));
    assertThat(ofSea).as("an empty sea zone has nothing to lose: no question asked").isEmpty();
  }

  @DisplayName("Borders' Eraser takes a line out of the picture, one step")
  @Test
  void eraserErasesBorder() throws Exception {
    // given: a map whose picture is held, a black line 3 px wide down x 199 to 201
    final MapProject project = givenPictureMap();
    final BufferedImage before = project.getFiles().picture().orElseThrow();

    // when
    SwingUtilities.invokeAndWait(
        () ->
            new TerritoriesEditor(project, givenMap(project))
                .borders()
                .erased(List.of(new Point(200, 20), new Point(200, 90))));

    // then
    assertThat(MapPicture.isBorder(before.getRGB(200, 50))).as("a line before").isTrue();
    assertThat(MapPicture.isBorder(project.getFiles().picture().orElseThrow().getRGB(200, 50)))
        .as("erased with the default width, three times the line's")
        .isFalse();
    project.undo();
    assertThat(project.getFiles().picture()).as("one step").containsSame(before);
  }

  @DisplayName("A sea zone's canal is told once in a merge, not also as its settings")
  @Test
  void mergeLossesCountOnlyTerritorySettings() throws Exception {
    // given: a canal on two sea zones, which puts a canalAttachment on each
    final MapProject project = givenMinimap();
    final Game game =
        CanalXml.withCanal(
            project.game(),
            "",
            new CanalXml.Canal("Strait", List.of(SEA, "sea zone 2"), List.of(NORTH), List.of()));

    // when
    final List<String> lost = TerritoriesEditor.mergeLosses(game, "sea zone 3", SEA);

    // then
    assertThat(lost)
        .as("the canal that goes with it; the canal's own options are no settings of the zone")
        .containsExactly("The canal Strait goes with it.");
  }

  @DisplayName("Create missing places is off for a place file that does not read, and says why")
  @Test
  void createMissingOffForUnreadFile() throws Exception {
    // given: a saved map whose place.txt names a territory twice
    final MapProject made =
        MapProject.newMap(
                "Island Wars",
                MapPictureTest.givenPicture(),
                List.of("Red"),
                folder.resolve("maps"))
            .project();
    Files.writeString(
        made.getFolder().orElseThrow().resolve("place.txt"),
        "Sea Zone 1 (1,2)\r\nSea Zone 1 (3,4)\r\n");
    final MapProject project = MapProject.open(made.getXmlFile().orElseThrow());
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor = new TerritoriesEditor(project, givenMap(project));
          seen.add(
              ((JMenuItem) editor.placesMenu().getComponent(0))
                  .getText()
                  .replaceAll("<[^>]+>", ""));
          Stream.of(editor.placesMenu().getComponents())
              .filter(c -> c instanceof JMenu menu && menu.getText().startsWith("Create"))
              .map(c -> (JMenuItem) ((JMenu) c).getMenuComponent(0))
              .forEach(
                  units -> {
                    seen.add(units.getText());
                    seen.add(units.isEnabled());
                    seen.add(units.getToolTipText());
                  });
        });

    // then
    assertThat(seen)
        .as("the units' kind says so; no places to create over lines that are not known")
        .containsExactly(
            "Unit places (not read)",
            "Unit places — file does not read",
            false,
            "place.txt does not read, eg for a name twice: open it in Files to put it right");
  }

  @DisplayName("Lay out unit places moves centers only when asked, as one step with the places")
  @Test
  void layOutMovesCentersWhenAsked() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final MapFiles before = project.getFiles();
    final List<Object> seen = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor =
              new TerritoriesEditor(project, givenMap(project), (tool, item) -> {}, picture -> {});
          final JMenu layOut =
              find(editor.placesMenu(), JMenu.class, menu -> menu.getText().startsWith("Lay out"));
          final JCheckBox move =
              find(layOut, JCheckBox.class, box -> box.getText().startsWith("Move centers"));
          seen.add(move.isSelected());
          seen.add(find(layOut, JSpinner.class, spinner -> spinner.getParent() == move.getParent())
              .getValue());
          final AbstractButton all =
              find(
                  layOut,
                  AbstractButton.class,
                  item -> "In rows below the center — in all territories".equals(item.getText()));
          all.doClick();
          seen.add(project.getFiles().centers() == before.centers());
          project.undo();
          move.setSelected(true);
          all.doClick();
        });
    // laid out in the background, then taken on the Swing thread
    final MapFiles moved = givenFilesOtherThan(project, before);
    project.undo();

    // then
    assertThat(seen)
        .as("off at first, up to 27 px; without it the layout leaves the centers")
        .containsExactly(false, 27, true);
    assertThat(moved.centers())
        .as("ticked: a center moved where a second row of units fits")
        .isNotEqualTo(before.centers());
    assertThat(moved.centers().keySet()).as("no center lost").isEqualTo(before.centers().keySet());
    assertThat(project.getFiles()).as("one undo takes centers and places back").isSameAs(before);
  }

  @DisplayName("Lay out unit places done in the background is refused when the map changed")
  @Test
  void layOutRefusedAfterAChange() throws Exception {
    // given: the editor in a window, centers to be moved
    final MapProject project = givenPictureMap();
    final JRootPane window = new JRootPane();
    final List<MapFiles> changed = new ArrayList<>();

    // when: the files change before the layout's result comes back
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor =
              new TerritoriesEditor(project, givenMap(project), (tool, item) -> {}, picture -> {});
          window.getContentPane().add(editor.page());
          final JMenu layOut =
              find(editor.placesMenu(), JMenu.class, menu -> menu.getText().startsWith("Lay out"));
          find(layOut, JCheckBox.class, box -> box.getText().startsWith("Move centers"))
              .setSelected(true);
          find(
                  layOut,
                  AbstractButton.class,
                  item -> "In rows below the center — in all territories".equals(item.getText()))
              .doClick();
          project.editFiles(files -> files.withProperty("units.scale", "0.75"));
          changed.add(project.getFiles());
        });
    final List<String> told = new ArrayList<>(List.of(""));
    for (int i = 0; i < 500 && !told.getFirst().startsWith("!"); i++) {
      Thread.sleep(20);
      SwingUtilities.invokeAndWait(
          () ->
              told.set(
                  0,
                  Toast.shown(window.getLayeredPane())
                      .map(toast -> toast.getAccessibleContext().getAccessibleDescription())
                      .orElse("")));
    }

    // then
    assertThat(told.getFirst())
        .as("the map maker is told to lay them out again")
        .startsWith("! The map changed");
    assertThat(project.getFiles()).as("the layout is not taken").isSameAs(changed.getFirst());
  }

  @DisplayName("Lay out unit places says the size units are drawn at, with the way to Map look")
  @Test
  void layOutSaysTheUnitSize() throws Exception {
    // given
    final MapProject project = givenPictureMap();
    final String standard = TerritoriesEditor.unitSizeLine(project.getFiles());
    project.editFiles(
        files ->
            files
                .withProperty("units.width", "54")
                .withProperty("units.height", "60")
                .withProperty("units.scale", "0.75"));
    final List<String> shown = new ArrayList<>();
    final List<String> opened = new ArrayList<>();

    // when
    SwingUtilities.invokeAndWait(
        () -> {
          final TerritoriesEditor editor =
              new TerritoriesEditor(
                  project, givenMap(project), (tool, item) -> opened.add(tool), picture -> {});
          final JMenu layOut =
              find(editor.placesMenu(), JMenu.class, menu -> menu.getText().startsWith("Lay out"));
          shown.add(
              find(layOut, JLabel.class, label -> label.getText().startsWith("Units")).getText());
          find(layOut, AbstractButton.class, button -> "Map look ›".equals(button.getText()))
              .doClick();
        });

    // then
    assertThat(standard).as("TripleA's own size").isEqualTo("Units are drawn 48 × 48 px at 100 %");
    assertThat(shown)
        .as("as map.properties says")
        .containsExactly("Units are drawn 54 × 60 px at 75 %");
    assertThat(opened).as("the link leads to where it is set").containsExactly("Map look");
  }

  /** The project's files once they are no longer these, as background work changed them. */
  private static MapFiles givenFilesOtherThan(final MapProject project, final MapFiles these)
      throws Exception {
    final List<MapFiles> now = new ArrayList<>(List.of(these));
    for (int i = 0; i < 500 && now.getFirst() == these; i++) {
      Thread.sleep(20);
      SwingUtilities.invokeAndWait(() -> now.set(0, project.getFiles()));
    }
    return now.getFirst();
  }
}
