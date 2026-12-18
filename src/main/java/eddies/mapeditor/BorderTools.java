package eddies.mapeditor;

import eddies.mapeditor.DrawEditor.BorderShape;
import eddies.mapeditor.DrawEditor.Tool;
import eddies.mapeditor.MakerIcon.Glyph;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Point;
import java.awt.Polygon;
import java.awt.Rectangle;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Optional;
import eddies.mapeditor.MapPicture.Surface;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.Box;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JSpinner;
import javax.swing.JToggleButton;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import javax.swing.text.DefaultFormatter;
import lombok.extern.slf4j.Slf4j;

/**
 * The tools that draw border lines into the map's picture, shared by Draw's steps 2 and 3 and
 * Territories' Borders, so both draw alike: Pen, Line, Rectangle, Ellipse, Polygon, Shape (with
 * its fields) and Eraser (with its width); each line's ends brought to the borders near them. A
 * line clicked point by point is straight, rough or an arc as chosen ({@link LineShape}). Move
 * borders is in the row with them; who shows it arms it, as what it moves differs. All draws every
 * border there is anew in the color and width chosen ({@link #redrawAll}).
 */
@Slf4j
final class BorderTools {
  /** The tools that draw borders, in the order both toolbars show them. */
  static final List<Tool> TOOLS =
      List.of(
          Tool.BRUSH,
          Tool.LINE,
          Tool.RECTANGLE,
          Tool.ELLIPSE,
          Tool.POLYGON,
          Tool.SHAPE,
          Tool.ERASER,
          Tool.MOVE);

  // banner texts short enough for 1280 px beside the tools; their tool tips say more
  static final String ERASER_HOW_TO = "Click erases a border, drag a part.";
  static final String ARC_HOW_TO = "Click start and end, then move to bend the arc and click.";
  // how near a border, in pixels of the screen, a drawn line's end is brought to it
  private static final int SNAP_PIXELS = 12;
  // the colors a border may be drawn in: dark ones, as the search takes only dark lines for
  // borders (free colors are the relief's, Map look); the first stands for the picture's own
  private static final List<String> LINE_COLOR_NAMES =
      List.of("Like its lines", "Black", "Dark grey", "Dark brown", "Dark red", "Dark blue");
  private static final List<Color> LINE_COLORS =
      List.of(
          Color.BLACK,
          Color.BLACK,
          new Color(0x3A3A3A),
          new Color(0x4A2A12),
          new Color(0x7A0000),
          new Color(0x10206E));

  private final Component page;
  private final MapProject project;
  private final MapView map;
  // the picture's line style now; empty while there is no picture to draw into
  private final Supplier<Optional<MapPicture.LineStyle>> style;
  // the eraser's width, its own: at first three times the picture's lines, then as chosen
  final JSpinner eraserSize = new JSpinner(new SpinnerNumberModel(6, 1, 1000, 1));
  private boolean eraserChosen;
  private boolean settingEraser;
  // the shape a click draws as a border line with the Shape tool, its size and rotation
  private final JComboBox<BorderShape> shape = new JComboBox<>(BorderShape.values());
  private final JSpinner shapeSize = new JSpinner(new SpinnerNumberModel(120, 20, 3000, 10));
  private final JSpinner rotation = new JSpinner(new SpinnerNumberModel(0, 0, 359, 15));
  // shapes that tile go on their grid, so equal ones placed by eye still share their edges
  private final JCheckBox snap = new JCheckBox("Snap", true);
  /** The shape, its size and rotation, Snap: shown with the Shape tool. */
  final JComponent shapeTools = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  /** How the Line and the Polygon draw between the points clicked; an arc is the Line's alone. */
  final JComboBox<LineShape> lineShape = new JComboBox<>(LineShape.values());
  private boolean offeringShapes;
  // the color and width of the lines drawn, at first the picture's own
  private final JComboBox<String> lineColor =
      new JComboBox<>(LINE_COLOR_NAMES.toArray(String[]::new));
  // no wider than the widest lines the picture's style is told from (MapPicture.lineStyle)
  private final JSpinner lineWidth = new JSpinner(new SpinnerNumberModel(2, 1, 12, 1));
  private boolean widthChosen;
  private boolean settingWidth;
  /** The color and width of the lines drawn, and All: shown with the tools that draw them. */
  final JComponent lineLook = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_XS, 0));
  // All: every border there is drawn anew in the color and width chosen
  private final JButton all = new JButton("All");
  // what All does for a side, its owner's: what the borders part differs
  private Consumer<Surface> redraw = side -> {};

  /** Work in the background, its result handed on the Swing thread; empty when it failed. */
  interface Background {
    <T> void run(Callable<T> work, Consumer<Optional<T>> done);
  }

  /** How All works in the background; a test runs it at once. */
  Background inBackground = BorderTools::inBackground;

  /**
   * @param style the picture's line style, which every line is drawn in
   * @param changed runs when the shape, the line's shape or the eraser's width is chosen, so the
   *     map takes it
   */
  BorderTools(
      final Component page,
      final MapProject project,
      final MapView map,
      final Supplier<Optional<MapPicture.LineStyle>> style,
      final Runnable changed) {
    this.page = page;
    this.project = project;
    this.map = map;
    this.style = style;
    commitsAsTyped(eraserSize);
    eraserSize.setToolTipText(
        "The eraser's width in the picture's pixels; at first three times the lines' width");
    eraserSize.getAccessibleContext().setAccessibleName("Eraser width in pixels");
    eraserSize.addChangeListener(
        e -> {
          if (!settingEraser) {
            eraserChosen = true;
            changed.run();
          }
        });
    lineShape.setToolTipText(
        "Between the points clicked: straight, rough like a coast, or an arc, eg for a sea zone");
    lineShape.getAccessibleContext().setAccessibleName("Line shape");
    lineShape.addActionListener(
        e -> {
          if (!offeringShapes) {
            changed.run();
          }
        });
    lineColor.setToolTipText(
        "The color of the lines drawn next; dark ones only, as borders are found by their dark"
            + " lines. Any color: Map look's relief");
    lineColor.getAccessibleContext().setAccessibleName("Border line color");
    commitsAsTyped(lineWidth);
    lineWidth.setToolTipText(
        "How wide the lines drawn next are, in the picture's pixels; at first as its lines");
    lineWidth.getAccessibleContext().setAccessibleName("Border line width in pixels");
    lineWidth.addChangeListener(e -> widthChosen |= !settingWidth);
    lineLook.setOpaque(false);
    lineLook.add(lineColor);
    lineLook.add(lineWidth);
    all.setToolTipText(
        "Draws all borders there are anew in this color and width, as one step. Coast lines stay");
    all.getAccessibleContext().setAccessibleName("Redraw all borders in this color and width");
    all.addActionListener(e -> chooseRedraw());
    lineLook.add(all);
    shapeTools.setOpaque(false);
    shape.setToolTipText("The shape a click draws");
    shape.getAccessibleContext().setAccessibleName("Shape");
    shape.addActionListener(
        e -> {
          snap.setVisible(((BorderShape) shape.getSelectedItem()).tiles());
          changed.run();
        });
    shapeTools.add(shape);
    shapeTools.add(Box.createHorizontalStrut(Theme.GAP_M));
    shapeTools.add(Theme.newSecondaryLabel("Size"));
    shapeSize.setToolTipText("Across its corners, in the picture's pixels");
    shapeSize.getAccessibleContext().setAccessibleName("Shape size in pixels");
    shapeTools.add(shapeSize);
    shapeTools.add(Box.createHorizontalStrut(Theme.GAP_M));
    shapeTools.add(Theme.newSecondaryLabel("Rotation °"));
    rotation.setToolTipText("Turned clockwise by so many degrees");
    rotation.getAccessibleContext().setAccessibleName("Shape rotation in degrees");
    shapeTools.add(rotation);
    shapeTools.add(Box.createHorizontalStrut(Theme.GAP_M));
    snap.setOpaque(false);
    snap.setToolTipText(
        "Puts equal shapes edge to edge on their grid, which starts at the map's top left corner");
    snap.addActionListener(e -> map.repaint());
    shapeTools.add(snap);
    snap.setVisible(((BorderShape) shape.getSelectedItem()).tiles());
    for (final JSpinner number : List.of(shapeSize, rotation)) {
      commitsAsTyped(number);
      number.addChangeListener(e -> map.repaint());
    }
  }

  // each number typed counts, so the next stroke has it; four digits wide
  private static void commitsAsTyped(final JSpinner number) {
    final JSpinner.DefaultEditor editor = (JSpinner.DefaultEditor) number.getEditor();
    ((DefaultFormatter) editor.getTextField().getFormatter()).setCommitsOnValidEdit(true);
    editor.getTextField().setColumns(4);
    number.setMaximumSize(number.getPreferredSize());
  }

  /**
   * A border tool's button, by glyph and name as in Draw's row, the freehand one a Pen; short of
   * room by its glyph, its whole name in the tool tip and for screen readers.
   */
  static JToggleButton button(final Tool tool) {
    final JToggleButton button =
        namedButton(
            tool.shortTitle(DrawEditor.Paint.BORDER),
            tool.glyph(DrawEditor.Paint.BORDER),
            tool.borderTip());
    button.getAccessibleContext().setAccessibleName(tool.title(DrawEditor.Paint.BORDER));
    return button;
  }

  static JToggleButton namedButton(final String title, final Glyph glyph, final String tip) {
    final JToggleButton button = Theme.newStepTool(title, glyph);
    button.setToolTipText(tip);
    button.getAccessibleContext().setAccessibleName(title);
    return button;
  }

  /**
   * The map set to draw borders with the tool in the line style.
   *
   * @return what a drag or click does, for the banner
   */
  String arm(final Tool tool, final MapPicture.LineStyle lines) {
    if (!widthChosen) {
      settingWidth = true;
      lineWidth.setValue(Math.clamp(lines.width(), 1, 12));
      settingWidth = false;
    }
    return switch (tool) {
      case BRUSH -> {
        map.drawLine(this::drawn);
        yield "Drag a border line from border to border.";
      }
      case LINE -> {
        map.drawLineByPoints(this::drawn);
        shapeLines(tool);
        yield arcHowTo(tool).orElse("Click points, double-click to end.");
      }
      case RECTANGLE -> {
        map.drawRectangle(this::drawn);
        yield "Drag from corner to corner.";
      }
      case ELLIPSE -> {
        map.drawCircle(this::drawn);
        yield "Drag from corner to corner.";
      }
      case POLYGON -> {
        map.drawPolygon(this::drawn);
        shapeLines(tool);
        yield "Click corners, double-click to close, or drag around an area.";
      }
      case SHAPE -> {
        map.stampShape(this::shapeAt, this::stamped);
        yield "Click to draw " + shapePhrase() + ".";
      }
      case ERASER -> {
        map.eraseLine(this::erased, eraserWidth(lines), lines.width(), this::borderErased);
        // in Draw the band shows what will go: the step's side's lines alone
        map.eraseOnly(erasedSide);
        yield ERASER_HOW_TO;
      }
      case BUCKET, MOVE -> throw new IllegalArgumentException(tool.title + " draws no border line");
    };
  }

  /**
   * The line the map takes point by point next, {@link MapView#drawLineByPoints}, is drawn as
   * chosen: straight, rough, or as an arc, which only the Line offers.
   */
  void shapeLines(final Tool tool) {
    final DefaultComboBoxModel<LineShape> offered =
        (DefaultComboBoxModel<LineShape>) lineShape.getModel();
    // what the tool offers is not the map maker's choice: the map is not armed again for it
    offeringShapes = true;
    if (tool != Tool.LINE) {
      if (lineShape.getSelectedItem() == LineShape.ARC) {
        lineShape.setSelectedItem(LineShape.STRAIGHT);
      }
      offered.removeElement(LineShape.ARC);
    } else if (offered.getIndexOf(LineShape.ARC) < 0) {
      offered.addElement(LineShape.ARC);
    }
    offeringShapes = false;
    final LineShape chosen = (LineShape) lineShape.getSelectedItem();
    if (chosen != LineShape.STRAIGHT) {
      map.shapeLine(chosen::through, chosen.endsWith());
    }
  }

  /** What the clicks do while the tool draws an arc, for the banner; empty while it draws none. */
  Optional<String> arcHowTo(final Tool tool) {
    return Optional.of(ARC_HOW_TO)
        .filter(arc -> tool == Tool.LINE && lineShape.getSelectedItem() == LineShape.ARC);
  }

  /**
   * The eraser's width: three times the picture's lines until the map maker chooses one, which
   * the field then keeps for the session.
   */
  private int eraserWidth(final MapPicture.LineStyle lines) {
    if (!eraserChosen) {
      settingEraser = true;
      eraserSize.setValue(Math.clamp(3L * lines.width(), 1, 99));
      settingEraser = false;
    }
    return (Integer) eraserSize.getValue();
  }

  /**
   * A line released on the map, eg a rectangle's outline: a border drawn into the picture, its
   * ends brought to the borders near them, as one step; none for lines 0 px wide.
   */
  void drawn(final List<Point> line) {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    final Optional<MapPicture.LineStyle> lines = styled().filter(s -> s.width() > 0);
    if (picture.isPresent() && lines.isPresent()) {
      drawSnapped(
          page, project, picture.get(), line, lines.get(), map.zoom(), erasedSide.get());
    }
  }

  /** The picture's line style with the color and width chosen here, if any. */
  private Optional<MapPicture.LineStyle> styled() {
    return style
        .get()
        .map(
            lines ->
                new MapPicture.LineStyle(
                    widthChosen ? (Integer) lineWidth.getValue() : lines.width(),
                    lineColor.getSelectedIndex() == 0
                        ? lines.color()
                        : LINE_COLORS.get(lineColor.getSelectedIndex())));
  }

  /** Chooses the color, by its name in the list, and the width of the lines drawn next. */
  void chooseLineLook(final String color, final int width) {
    lineColor.setSelectedItem(color);
    lineWidth.setValue(Math.clamp(width, 1, 12));
  }

  /** What All does for a side: its owner knows what the borders part and what follows. */
  void redrawBy(final Consumer<Surface> owner) {
    redraw = owner;
  }

  // All: the side the tools work on, else the one chosen in a small menu
  private void chooseRedraw() {
    final Optional<Surface> side = erasedSide.get();
    if (side.isPresent()) {
      redraw.accept(side.get());
      return;
    }
    final JPopupMenu menu = new JPopupMenu();
    final JMenuItem land = new JMenuItem("All land borders");
    land.addActionListener(e -> redraw.accept(Surface.LAND));
    menu.add(land);
    final JMenuItem sea = new JMenuItem("All sea zone borders");
    sea.addActionListener(e -> redraw.accept(Surface.SEA));
    menu.add(sea);
    menu.show(all, 0, all.getHeight());
  }

  /** Presses All for the side, eg for a test. */
  void redrawAll(final Surface side) {
    redraw.accept(side);
  }

  /**
   * Every border line between two areas of the ground drawn anew in the color and width chosen
   * ({@link BorderPush#redrawn}), in the background, the header saying so; taken only if the map
   * did not change meanwhile. Said in a toast when nothing is redrawn: the borders look so
   * already, an area would be lost, or the step could not be undone.
   *
   * @param ground the areas of the side, worked out in the background
   * @param take makes the step of the parts that changed, on the Swing thread
   */
  void redrawAll(
      final Callable<BorderPush.Ground> ground, final Consumer<List<BorderPush.Redrawn>> take) {
    final MapFiles files = project.getFiles();
    // the sea zones are the game's
    final Object game = project.game();
    final Optional<BufferedImage> picture = files.picture();
    final Optional<MapPicture.LineStyle> lines = styled().filter(s -> s.width() > 0);
    if (picture.isEmpty() || lines.isEmpty()) {
      Dialogs.toast(page, "! The map's picture is not ready yet: try again.");
      return;
    }
    if (project.isRedrawingBorders()) {
      Dialogs.toast(page, "! The borders are still being redrawn.");
      return;
    }
    final Optional<String> noRoom =
        MapFiles.refusedAfterCollecting(files::whyNoRoomToRedrawBorders, MapFiles::freeMemory);
    if (noRoom.isPresent()) {
      Dialogs.toast(page, "! " + noRoom.get());
      return;
    }
    project.setRedrawingBorders(true);
    inBackground.run(
        () -> BorderPush.redrawn(ground.call(), picture.get(), lines.get()),
        redraw -> {
          project.setRedrawingBorders(false);
          if (redraw.isEmpty()) {
            Dialogs.toast(page, "! The borders could not be redrawn: see the log.");
          } else if (project.getFiles() != files || project.game() != game) {
            Dialogs.toast(page, "! Borders not redrawn: the map changed meanwhile.");
          } else if (redraw.get().refused().isPresent()) {
            Dialogs.toast(page, "! Not redrawn: " + redraw.get().refused().get());
          } else if (redraw.get().parts().isEmpty()) {
            Dialogs.toast(page, "! Nothing redrawn: the borders look like this already.");
          } else if (!project.undoHolds(redraw.get().parts())) {
            // else the step's own undo would be forgotten at once, and Draw could not take it back
            Dialogs.toast(
                page,
                "! Not redrawn: on a map this big so many borders at once could not be undone.");
          } else {
            take.accept(redraw.get().parts());
          }
        });
  }

  private static <T> void inBackground(
      final Callable<T> work, final Consumer<Optional<T>> done) {
    new SwingWorker<T, Void>() {
      @Override
      protected T doInBackground() throws Exception {
        return work.call();
      }

      @Override
      protected void done() {
        try {
          done.accept(Optional.of(get()));
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
          done.accept(Optional.empty());
        } catch (final ExecutionException e) {
          // also when the memory did not reach after all
          log.warn("Could not redraw the borders", e.getCause());
          done.accept(Optional.empty());
        }
      }
    }.execute();
  }

  /**
   * The line drawn into the picture as a border in the style, its ends brought to the border
   * lines near them so the areas close, as one step; one ending far from any border is not
   * drawn, said in a toast.
   *
   * @param zoom the map's zoom, as the reach is about as near as a hand misses a line on screen
   */
  static void drawSnapped(
      final Component page,
      final MapProject project,
      final BufferedImage picture,
      final List<Point> line,
      final MapPicture.LineStyle style,
      final double zoom) {
    drawSnapped(page, project, picture, line, style, zoom, Optional.empty());
  }

  /**
   * As {@link #drawSnapped(Component, MapProject, BufferedImage, List, MapPicture.LineStyle,
   * double)}; in Draw the line is drawn over the step's side alone, so a sea zone's line ends at
   * the coast and a territory's never runs on over the sea, and one ending far from any border is
   * drawn open, to draw on from later.
   */
  static void drawSnapped(
      final Component page,
      final MapProject project,
      final BufferedImage picture,
      final List<Point> line,
      final MapPicture.LineStyle style,
      final double zoom,
      final Optional<Surface> onlyOn) {
    final int reach = (int) Math.ceil(SNAP_PIXELS / zoom);
    MapPicture.snapToBorders(picture, line, reach)
        // Draw's borders may be drawn in pieces: an end at no border yet stays open
        .or(() -> onlyOn.flatMap(side -> MapPicture.snapNearEnds(picture, line, reach)))
        .ifPresentOrElse(
            snapped -> {
              if (!project.drawBorder(
                      new MapProject.BorderLine(snapped, style.width(), style.color(), onlyOn))
                  && onlyOn.isPresent()) {
                Dialogs.toast(
                    page,
                    "! Not drawn: this step's lines go over the "
                        + (onlyOn.get() == Surface.LAND ? "land" : "sea")
                        + " only.");
              }
            },
            () ->
                Dialogs.toast(
                    page,
                    "! Not drawn: start and end a border line near another border,"
                        + " the map's edge, or back at its start."));
  }

  /** The chosen shape around the point, in the map's pixels, as a click would draw it. */
  List<Point> shapeAt(final Point at) {
    final BorderShape kind = (BorderShape) shape.getSelectedItem();
    final int across = (Integer) shapeSize.getValue();
    final int degrees = (Integer) rotation.getValue();
    final Point2D center =
        snap.isSelected() && kind.tiles() ? kind.snapped(at, across, degrees) : at;
    return kind.outline(center, across, degrees);
  }

  /**
   * A shape clicked on the map, drawn into the picture as a closed border line: one step, which
   * Make territories looks at.
   */
  void stamped(final List<Point> outline) {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    final Optional<MapPicture.LineStyle> lines = styled().filter(s -> s.width() > 0);
    if (picture.isEmpty() || lines.isEmpty()) {
      return;
    }
    // smaller, its lines would fill it, and Make territories would find no area inside
    final int smallest = 6 * lines.get().width();
    if ((Integer) shapeSize.getValue() < smallest) {
      Dialogs.toast(page, "! Not drawn: with lines this wide, make it at least " + smallest + ".");
      return;
    }
    final Polygon drawn = new Polygon();
    outline.forEach(p -> drawn.addPoint(p.x, p.y));
    final Rectangle sheet = new Rectangle(picture.get().getWidth(), picture.get().getHeight());
    if (!sheet.intersects(drawn.getBounds())
        || !project.drawBorder(
            new MapProject.BorderLine(
                outline, lines.get().width(), lines.get().color(), erasedSide.get()))) {
      Dialogs.toast(page, "! Not drawn: the shape is outside the map's picture.");
    }
  }

  /** The chosen shape in a sentence, eg "a hexagon". */
  String shapePhrase() {
    return ((BorderShape) shape.getSelectedItem()).phrase();
  }

  /** Chooses the shape a click draws, eg for a test. */
  void chooseShape(final BorderShape kind, final int across, final int degrees) {
    shape.setSelectedItem(kind);
    shapeSize.setValue(across);
    rotation.setValue(degrees);
  }

  // the side the tools work on: in Draw the step's, land or sea; elsewhere the whole picture
  private Supplier<Optional<Surface>> erasedSide = Optional::empty;

  /**
   * The tools work on this side alone, eg in Draw the step's: the eraser takes only lines
   * between two of its areas, and a line is drawn over it alone.
   */
  void eraseOnly(final Supplier<Optional<Surface>> side) {
    erasedSide = side;
  }

  /** A band of the eraser released: the border lines under it go, as one step. */
  void erased(final List<Point> stroke) {
    final int width =
        style.get().map(this::eraserWidth).orElseGet(() -> (Integer) eraserSize.getValue());
    final Optional<Surface> side = erasedSide.get();
    if (!project.eraseBorders(stroke, width, side)) {
      Dialogs.toast(
          page,
          side.flatMap(only -> whyNotErased(stroke, width, only))
              .orElse("! Nothing erased: no border line under the eraser."));
    }
  }

  /**
   * Why the eraser took nothing of the lines under it, with where they are changed: the coast, or
   * a line of the other side; empty with no line under it.
   */
  private Optional<String> whyNotErased(
      final List<Point> stroke, final int width, final Surface side) {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    final Optional<BufferedImage> land = project.getFiles().land();
    if (picture.isEmpty() || land.isEmpty()) {
      return Optional.empty();
    }
    final MapPicture.Erasable other =
        MapPicture.linesOf(
            picture.get(), new Point(), land.get(), side == Surface.SEA ? Surface.LAND : Surface.SEA);
    final int reach = Math.max(1, width / 2);
    boolean line = false;
    for (final Point at : stroke) {
      for (int dy = -reach; dy <= reach; dy++) {
        for (int dx = -reach; dx <= reach; dx++) {
          final Point near = new Point(at.x + dx, at.y + dy);
          if (dx * dx + dy * dy <= reach * reach
              && new Rectangle(land.get().getWidth(), land.get().getHeight()).contains(near)
              && MapPicture.isBorderAt(picture.get(), near)) {
            line = true;
            if (!other.at(near.x, near.y)) {
              return Optional.of(
                  "! That is part of the coast: change it in step 1, Land and sea.");
            }
          }
        }
      }
    }
    return line
        ? Optional.of(
            side == Surface.SEA
                ? "! That is a land border: erase it in step 2."
                : "! That is a sea zone border: erase it in step 3.")
        : Optional.empty();
  }

  /**
   * A click of the eraser on a border: all of the line between the two territories goes from the
   * picture, as one step, so that they are one area for Make territories; told with Undo.
   */
  void borderErased(final MapFiles.SharedBorder border) {
    final String erased =
        "✓ Erased the border between " + border.first() + " and " + border.second();
    if (!project.eraseBorder(border)) {
      Dialogs.toast(page, "! Nothing erased: the picture has no line between them.");
    } else {
      Dialogs.toast(page, erased, "Undo", project::undo);
    }
  }
}
