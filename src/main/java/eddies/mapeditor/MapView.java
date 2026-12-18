package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.util.UIScale;
import eddies.mapeditor.MakerIcon.Glyph;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FileDialog;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Polygon;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.Serial;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import javax.annotation.Nullable;
import javax.swing.AbstractAction;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.KeyStroke;
import javax.swing.OverlayLayout;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.PopupMenuEvent;
import javax.swing.event.PopupMenuListener;
import org.triplea.swing.FileChooser;
import org.triplea.swing.SwingComponents;

/**
 * The map that Territories and Connections share: one toolbar above it, on a background of its
 * own, left the views ({@link MapViewsBar}) and an editor's own tools, fitted by {@link
 * ToolbarLayout}, eg its brush, right the map's controls: zoom, Fit and the picture menu
 * (picture on or off, load another, redraw borders, make the territories again); below the row a
 * second one of a fixed height, empty or with the banner of a mode a tool has on, {@link
 * #showBanner}, the goal it works towards above its text, {@link #showStep}, so the map keeps its
 * place; below the map the legend, {@link MapLegend}. Without outlines the map shows what to
 * do next instead, without toolbar and legend.
 *
 * <p>While a map is drawn ({@link #startDrawing}) the map has another frame: one toolbar row on
 * the card's color with a line in the step's color under it, no row below it, and over the map,
 * which lies centered on a grey ground with a shadow, a pill at its top that says what the chosen
 * tool does ({@link #showPill}) and the zoom at its bottom right. Nothing of it moves the map.
 */
final class MapView extends JPanel {
  @Serial private static final long serialVersionUID = 1L;
  private static final double ZOOM_STEP = 1.25;
  private static final String EDIT_MODE = "Edit mode";
  // the veil over a picture without territories yet: the map's background at 70 %
  private static final Color VEIL =
      new Color(
          MapCanvas.MAP_BACKGROUND.getRed(),
          MapCanvas.MAP_BACKGROUND.getGreen(),
          MapCanvas.MAP_BACKGROUND.getBlue(),
          178);
  // the middle's state while the map has a picture but no territories found in it
  private static final String PICTURE_ONLY = "picture";

  private final transient MapProject project;
  private final transient Runnable choosePicture;
  private final transient Runnable findTerritories;
  private final MapCanvas canvas;

  private final MapViewsBar views;
  private final MapLegend legend;
  private final JPanel top = new JPanel(new BorderLayout());
  private final JPanel editorTools = new JPanel(new BorderLayout());
  private final JPanel toolbar = new JPanel();
  // what the tool on the map is and what its mode does, before its controls
  private final JLabel headBadge = new JLabel();
  private final JLabel headTitle = new JLabel();
  private final JLabel headDoes = Theme.newSecondaryLabel("");
  private final JComponent heading = Theme.newToolHeading(headBadge, headTitle, headDoes);
  // the views and the picture menu, quiet at the toolbar's right end
  private final JPanel rightTools = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.GAP_XS, 0));
  private final JPanel banner = new JPanel(new BorderLayout(Theme.GAP_M, 0));
  private final JPanel bannerLine = new JPanel();
  // a mode's fields under its sentence, where the pill has no room for them beside it
  private final JPanel bannerBelow =
      new JPanel(new FlowLayout(FlowLayout.LEFT, 0, Theme.GAP_XS));
  private transient Optional<JComponent> bannerExtra = Optional.empty();
  // beside its fields a sentence keeps at least this width, else they go below it
  private static final int SHORT_SENTENCE = 220;
  private final JLabel bannerText = new JLabel();
  private final JLabel editBadge = newEditBadge();
  // the pill's way out of a mode: × named "Stop", or Cancel where something is previewed
  private final JButton bannerLeave = new JButton();
  private final JScrollPane scroll;
  // the map on its ground, which the scroll pane scrolls; centered on it
  private final Ground ground;
  // the scroll pane and what floats over it
  private final Stage stage;
  private final Raised pill = new Raised(Raised.ROUND, new Insets(6, 6, 6, 14));
  private final Raised zoomBox = new Raised(10, new Insets(4, 4, 4, 4));
  // zoom and Fit, in the box that floats at the map's bottom right
  private final JPanel mapTools = new JPanel(new FlowLayout(FlowLayout.RIGHT, Theme.GAP_XS, 0));
  // the banner's sentence as given: the pill may show it wrapped
  private String bannerWords = "";
  // the color under the toolbar while drawing, the step's; else the editor's accent
  private Color stepColor = Color.GRAY;
  // how far what floats stands off the map's edges, and the room a fitted map leaves for the pill
  private static final int FLOAT_GAP = 16;
  private static final int PILL_ROOM = 64;
  private static final int MARGIN = 24;
  // room at the map's right that a fitted sheet leaves free where it can, see keepFree
  private int keptFree;
  private final GoalStrip goal;
  // work on the map that takes a while, eg a resize tile by tile, in the pill while no banner
  // shows
  private final ProgressStrip progress = new ProgressStrip();
  private final CardLayout bannerCards = new CardLayout();
  private final JPanel bannerOrProgress =
      new JPanel(bannerCards) {
        @Serial private static final long serialVersionUID = 1L;

        // in the pill as wide as what shows, not as the wider of the two
        @Override
        public Dimension getPreferredSize() {
          return (banner.isVisible() ? banner : progress).getPreferredSize();
        }
      };
  private static final String BANNER_CARD = "banner";
  private static final String PROGRESS_CARD = "progress";
  private transient Consumer<MapGuide.Step.Id> followStep = step -> {};
  private final JMenuItem findAgain = new JMenuItem("Make territories again…");
  // what the middle shows: "" the map, PICTURE_ONLY, else the number of territories without map;
  // built anew only when it changes
  private Optional<String> shownState = Optional.empty();
  // while a new map is drawn there are no territories: no views to choose, no legend
  private boolean drawing;
  // the picture menu: hidden while drawing, as Draw's steps hold what a new map needs of it
  private final JButton pictureButton;
  private MapMode used = MapMode.GAME;
  // the tool that took the map with a heading, whose words the heading follows
  private transient Optional<Editor> user = Optional.empty();
  // the map's size when fitted last: lines drawn into the picture keep the view where it is
  private transient Optional<Dimension> fittedTo = Optional.empty();
  // an opened map is fitted once its view has a size, ie when a tool first shows it; after that
  // the map maker's own zoom and scrolling stay
  private boolean fitPending = true;

  /**
   * @param choosePicture asks for a picture of the map and loads it
   * @param findTerritories finds the territories in the picture, replacing the map's
   * @param redrawBorders asks for a picture with changed borders and redraws the territories' from
   *     it
   */
  MapView(
      final MapProject project,
      final Runnable choosePicture,
      final Runnable findTerritories,
      final Runnable redrawBorders) {
    // the map right under the toolbar's line; the legend keeps its own gap above it
    super(new BorderLayout());
    this.project = project;
    this.choosePicture = choosePicture;
    this.findTerritories = findTerritories;
    canvas = new MapCanvas(project);
    canvas.onLoading(
        new MapCanvas.Loading() {
          @Override
          public void started(final String what) {
            progress.start(what);
            showBannerOrProgress();
          }

          @Override
          public void progressed(final int done, final int all) {
            progress.setDone(done, all);
          }

          @Override
          public void ended() {
            progress.end();
            showBannerOrProgress();
          }
        });
    ground = new Ground();
    scroll = SwingComponents.newJScrollPane(ground);
    stage = new Stage();
    scroll.getVerticalScrollBar().setUnitIncrement(24);
    scroll.getHorizontalScrollBar().setUnitIncrement(24);
    scroll
        .getViewport()
        .addComponentListener(
            new ComponentAdapter() {
              @Override
              public void componentResized(final ComponentEvent e) {
                fitOnce();
              }
            });
    views = new MapViewsBar(MapMode.GAME, this::showMode, canvas);
    legend = new MapLegend(project);
    goal = new GoalStrip(project);
    final JButton zoomShown = new JButton();
    Theme.setBorderlessButtonStyle(zoomShown);
    zoomShown.setMargin(new Insets(0, 0, 0, 0));
    // as wide as the widest it shows, 300 %, so it never cuts to "50..."
    zoomShown.setText("300 %");
    zoomShown.setPreferredSize(
        new Dimension(zoomShown.getPreferredSize().width, UIScale.scale(Theme.MAP_TOOL)));
    zoomShown.addActionListener(e -> canvas.zoomBy(1 / canvas.getZoom()));
    showZoom(zoomShown, canvas.getZoom());
    canvas.addPropertyChangeListener("zoom", e -> showZoom(zoomShown, (Double) e.getNewValue()));
    canvas.addPropertyChangeListener("zoom", e -> showHiddenNames());
    project.onChange(Panels.whenShown(legend, this::showHiddenNames));
    final JPanel tools = mapTools;
    tools.setOpaque(false);
    final JButton fit = Theme.newIconButton(Glyph.FIT, "Fit the map (Ctrl+0)", canvas::zoomToFit);
    // the glyph as big as the picture menu's, not the text's size
    fit.setIcon(new MakerIcon(Glyph.FIT, Theme.MAP_TOOL_ICON));
    for (final JButton button :
        List.of(
            Theme.newIconButton("−", "Zoom out (Ctrl+wheel)", () -> canvas.zoomBy(1 / ZOOM_STEP)),
            zoomShown,
            Theme.newIconButton("+", "Zoom in (Ctrl+wheel)", () -> canvas.zoomBy(ZOOM_STEP)),
            fit)) {
      if (button != zoomShown) {
        final int size = UIScale.scale(Theme.MAP_TOOL);
        button.setPreferredSize(new Dimension(size, size));
      }
      tools.add(button);
    }
    pictureButton = newPictureButton(redrawBorders);
    rightTools.setOpaque(false);
    rightTools.add(views);
    rightTools.add(pictureButton);
    getInputMap(WHEN_IN_FOCUSED_WINDOW)
        .put(KeyStroke.getKeyStroke(KeyEvent.VK_0, InputEvent.CTRL_DOWN_MASK), "fit");
    getActionMap()
        .put(
            "fit",
            new AbstractAction() {
              @Serial private static final long serialVersionUID = 1L;

              @Override
              public void actionPerformed(final ActionEvent e) {
                canvas.zoomToFit();
              }
            });
    top.add(newToolbar(), BorderLayout.NORTH);
    newBanner();
    // what a mode says floats over the map as a pill, the zoom in its box: the map never moves
    pill.add(bannerOrProgress);
    zoomBox.add(mapTools);
    // what floats lies over the map: scrolling paints it anew instead of moving its pixels along
    scroll.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
    canvas.setFitInsets(this::margins);
    showFrame();
    add(top, BorderLayout.NORTH);
    add(legend, BorderLayout.SOUTH);
    showMapOrEmptyState();
    project.onChange(this::showMapOrEmptyState);
  }

  /** The row above the map, laid out by {@link ToolbarLayout}. */
  private JPanel newToolbar() {
    editorTools.setOpaque(false);
    final JPanel row = toolbar;
    row.setLayout(new ToolbarLayout(row));
    row.add(editorTools);
    row.add(rightTools);
    return row;
  }

  /**
   * A row of a tool's controls above the map, eg Territories' Select to Borders' Eraser: one line
   * wide, so the toolbar measures it so; given less room it wraps and is as tall as its lines.
   */
  static final class WrapRow extends FlowLayout {
    @Serial private static final long serialVersionUID = 1L;

    // the height its lines took when last laid out
    private int laidHeight;

    WrapRow() {
      // no gap between the tools, as in Draw's row: only the chosen one has a frame
      super(FlowLayout.LEFT, 0, 0);
    }

    @Override
    public void layoutContainer(final Container target) {
      super.layoutContainer(target);
      final int height = preferredLayoutSize(target).height;
      if (height != laidHeight) {
        laidHeight = height;
        // its lines changed with its width: the toolbar measures it again, eg a panel of rows
        // whose layout keeps the sizes it measured
        for (Container c = target; c != null; c = c.getParent()) {
          c.invalidate();
        }
        SwingUtilities.invokeLater(target::revalidate);
      }
    }

    @Override
    public Dimension preferredLayoutSize(final Container target) {
      final Dimension line = super.preferredLayoutSize(target);
      final Insets insets = target.getInsets();
      final int most = target.getWidth() - insets.left - insets.right - 2 * getHgap();
      if (target.getWidth() <= 0 || target.getWidth() >= line.width) {
        return line;
      }
      // the lines as FlowLayout lays them out: a new one where the next would pass the edge
      int x = 0;
      int lineHeight = 0;
      int height = 0;
      for (final Component component : target.getComponents()) {
        if (!component.isVisible()) {
          continue;
        }
        final Dimension size = component.getPreferredSize();
        if (x == 0 || x + size.width <= most) {
          x += (x > 0 ? getHgap() : 0) + size.width;
          lineHeight = Math.max(lineHeight, size.height);
        } else {
          height += lineHeight;
          x = size.width;
          lineHeight = size.height;
        }
      }
      return new Dimension(line.width, insets.top + insets.bottom + height + lineHeight);
    }
  }

  /**
   * The toolbar's layout: the tool's heading and controls at the left, the views and the picture
   * menu at the right, in one row as long as it fits; short of room the tool's named controls
   * show as their glyphs ({@link Theme#setNamedMapToolStyle}). If even that does not fit, it
   * wraps: the tool's controls, then the views and picture menu, on lines of their own, so nothing
   * is cut or lies over another.
   */
  private final class ToolbarLayout implements LayoutManager {
    private final JPanel row;
    // the lines laid out last, for the row's height
    private int lines = 1;

    ToolbarLayout(final JPanel row) {
      this.row = row;
    }

    @Override
    public void addLayoutComponent(final String name, final Component component) {}

    @Override
    public void removeLayoutComponent(final Component component) {}

    @Override
    public Dimension preferredLayoutSize(final Container parent) {
      final Insets insets = parent.getInsets();
      final int height = lineHeight() * lines + Theme.GAP_XS * (lines - 1);
      return new Dimension(
          insets.left + insets.right + width(true), insets.top + insets.bottom + height);
    }

    @Override
    public Dimension minimumLayoutSize(final Container parent) {
      return new Dimension(0, preferredLayoutSize(parent).height);
    }

    @Override
    public void layoutContainer(final Container parent) {
      final Insets insets = parent.getInsets();
      final int room = parent.getWidth() - insets.left - insets.right;
      final boolean toolNames = width(true) <= room;
      named(editorTools).forEach(tool -> showTool(tool, toolNames));
      final int lineHeight = lineHeight();
      final int right = parent.getWidth() - insets.right;
      int y = insets.top;
      int laidLines = 1;
      int x = insets.left;
      if (editorTools.isVisible()) {
        // no wider than the row: a row of the tool's that wraps (WrapRow) takes more lines
        final Dimension size = editorTools.getPreferredSize();
        final int height = Math.max(lineHeight, size.height);
        editorTools.setBounds(x, y, Math.min(size.width, room), height);
        x += editorTools.getWidth();
        final int rows =
            Math.max(
                1,
                Math.round((height + Theme.GAP_XS) / (float) (lineHeight + Theme.GAP_XS)));
        laidLines += rows - 1;
        y += (lineHeight + Theme.GAP_XS) * (rows - 1);
      }
      final boolean any = shownAtRight();
      if (rightTools.isVisible() != any) {
        rightTools.setVisible(any);
      }
      if (any) {
        final int width = rightTools.getPreferredSize().width;
        if (x + Theme.GAP_S + width > right && x > insets.left) {
          y += lineHeight + Theme.GAP_XS;
          laidLines++;
        }
        rightTools.setBounds(Math.max(insets.left, right - width), y, width, lineHeight);
      }
      if (laidLines != lines) {
        lines = laidLines;
        // the row's height follows once this layout is done
        SwingUtilities.invokeLater(row::revalidate);
      }
    }

    // whether the views or the picture menu show: none of them while a map is drawn
    private boolean shownAtRight() {
      return views.isVisible() || pictureButton.isVisible();
    }

    /** A line's height: that of the tools in it. */
    private int lineHeight() {
      return UIScale.scale(Theme.DRAW_TOOL);
    }

    /** The width of all in one line, the tools by name or glyph, measured without a change. */
    private int width(final boolean toolNames) {
      final int atRight =
          shownAtRight() ? Theme.GAP_S + rightTools.getPreferredSize().width : 0;
      if (!editorTools.isVisible()) {
        return atRight;
      }
      return editorTools.getPreferredSize().width
          + named(editorTools)
              .mapToInt(tool -> toolWidth(tool, toolNames) - tool.getPreferredSize().width)
              .sum()
          + atRight;
    }

    /** The editor's tools shown by name or glyph, eg Territories' Select; none hidden. */
    private static Stream<AbstractButton> named(final Component component) {
      if (!component.isVisible()) {
        return Stream.empty();
      }
      if (component instanceof AbstractButton button && Theme.mapToolName(button).isPresent()) {
        return Stream.of(button);
      }
      return component instanceof Container container
          ? Stream.of(container.getComponents()).flatMap(ToolbarLayout::named)
          : Stream.empty();
    }

    private static int toolWidth(final AbstractButton tool, final boolean byName) {
      return byName
          ? Theme.mapToolWidth(
              tool,
              Theme.mapToolGlyph(tool).filter(glyph -> Theme.mapToolKeepsGlyph(tool)),
              Theme.mapToolName(tool).orElseThrow())
          : Theme.mapToolWidth(tool, Theme.mapToolGlyph(tool), glyphText(tool));
    }

    /** Beside its glyph a tool that opens a menu keeps the arrow of its name, eg Places. */
    private static String glyphText(final AbstractButton tool) {
      return Theme.mapToolName(tool)
          .filter(name -> name.endsWith("▾"))
          .map(name -> "▾")
          .orElse("");
    }

    private static void showTool(final AbstractButton tool, final boolean byName) {
      final String text = byName ? Theme.mapToolName(tool).orElseThrow() : glyphText(tool);
      if (!text.equals(tool.getText())) {
        tool.setText(text);
        tool.setIcon(
            byName && !Theme.mapToolKeepsGlyph(tool)
                ? null
                : Theme.mapToolGlyph(tool).orElseThrow());
        Theme.fitMapTool(tool);
      }
    }
  }

  private static void showZoom(final JButton zoomShown, final double zoom) {
    final String percent = Math.round(zoom * 100) + " %";
    zoomShown.setText(percent);
    zoomShown.setToolTipText("Zoom " + percent + ". Click for 100 %");
  }

  /** The picture button: its menu shows the picture or not, loads another, redraws, finds again. */
  private JButton newPictureButton(final Runnable redrawBorders) {
    final JCheckBoxMenuItem showPicture = new JCheckBoxMenuItem("Show the map picture", true);
    showPicture.addActionListener(
        e -> {
          if (showPicture.isSelected()) {
            canvas.showPicture();
          } else {
            canvas.hidePicture();
          }
        });
    final JPopupMenu pictureMenu = new JPopupMenu();
    pictureMenu.add(showPicture);
    pictureMenu.addSeparator();
    pictureMenu.add("Load another picture…").addActionListener(e -> choosePicture.run());
    final JMenuItem redraw = pictureMenu.add("Redraw borders from a picture…");
    redraw.setToolTipText(
        "Draw the new borders as dark lines into the map's picture with a paint program, then"
            + " choose it here: the territories take the borders, keeping names, owners and units;"
            + " new areas become territories, merged ones are joined");
    redraw.addActionListener(e -> redrawBorders.run());
    findAgain.addActionListener(e -> findTerritories.run());
    pictureMenu.add(findAgain);
    final JMenuItem resize = pictureMenu.add("Resize map…");
    resize.setToolTipText(
        "Makes the whole map bigger or smaller: picture, borders and places. Units keep their"
            + " size, so a bigger map gives them more room");
    resize.addActionListener(e -> MapMakerWindow.resizeMap(this));
    pictureMenu.addSeparator();
    final JMenuItem asShown = pictureMenu.add("Save the map as shown…");
    asShown.setToolTipText(
        "To show the map to others: a picture of what you see here, in this view, with the"
            + " owners' colors, relief, names and units, the whole map or the part in view, as"
            + " wide as you say");
    asShown.addActionListener(e -> saveAsShown());
    final JMenuItem saveAs = pictureMenu.add("Save the map's picture as a file…");
    saveAs.setToolTipText(
        "The whole picture, without the relief, put together from its tiles in baseTiles: to"
            + " change it in a paint program, then Load another picture or Redraw borders");
    saveAs.addActionListener(e -> savePicture(false));
    final JMenuItem saveRelief = pictureMenu.add("Save the relief as a file…");
    saveRelief.setToolTipText(
        "The whole relief drawn over the picture, put together from its tiles in reliefTiles:"
            + " to change it in a paint program, then put the tiles back with Map look");
    saveRelief.addActionListener(e -> savePicture(true));
    final JButton picture = Theme.newIconButton(Glyph.PICTURE, "Map picture", () -> {});
    picture.setText("▾");
    picture.setIcon(new MakerIcon(Glyph.PICTURE, Theme.MAP_TOOL_ICON));
    // icon and arrow: wider than an icon button's square
    Theme.fitMapTool(picture);
    // also on a right-click and Shift+F10
    picture.setComponentPopupMenu(pictureMenu);
    picture.addActionListener(e -> pictureMenu.show(picture, 0, picture.getHeight()));
    return picture;
  }

  /** Asks which part and how wide, then where to, and writes the map as this view shows it. */
  private void saveAsShown() {
    final Optional<MapShot.Request> request =
        MapShot.ask(this, project.getFiles().size(), Optional.of(canvas.inView()), "Save…");
    final Optional<Path> chosen =
        request.flatMap(
            asked ->
                FileChooser.builder()
                    .parent((Frame) SwingUtilities.getAncestorOfClass(Frame.class, this))
                    .title("Save the map as shown")
                    .mode(FileDialog.SAVE)
                    .directory(Path.of(System.getProperty("user.home")))
                    .fileName(project.name().replaceAll("[^A-Za-z0-9_-]+", "_") + "-map.png")
                    .fileExtension(".png")
                    .build()
                    .chooseFile());
    chosen.ifPresent(
        file ->
            MapShot.take(
                this,
                project,
                Optional.of(canvas),
                request.get(),
                picture -> MapShot.write(picture, file),
                () -> Dialogs.toast(this, "✓ Saved the map as shown as " + file)));
  }

  /**
   * Asks where to, then writes the map's picture or its relief there in the background, as it may
   * be big: one in tiles is written from them row by row, at any size.
   */
  private void savePicture(final boolean relief) {
    final MapFiles files = project.getFiles();
    final String what = relief ? "relief" : "picture";
    final boolean has =
        relief
            ? files.hasRelief()
            : files.picture().isPresent() || files.tile(0, 0).isPresent();
    if (!has) {
      Dialogs.toast(this, "! The map has no " + what + " yet");
      return;
    }
    final Optional<Path> chosen =
        FileChooser.builder()
            .parent((Frame) SwingUtilities.getAncestorOfClass(Frame.class, this))
            .title("Save the map's " + what)
            .mode(FileDialog.SAVE)
            .directory(Path.of(System.getProperty("user.home")))
            .fileName(
                project.name().replaceAll("[^A-Za-z0-9_-]+", "_")
                    + (relief ? "-relief" : "")
                    + ".png")
            .fileExtension(".png")
            .build()
            .chooseFile();
    if (chosen.isEmpty()) {
      return;
    }
    new SwingWorker<Void, Void>() {
      @Override
      protected Void doInBackground() throws IOException {
        if (relief) {
          MapFolder.saveRelief(files, chosen.get());
        } else {
          MapFolder.savePicture(files, chosen.get());
        }
        return null;
      }

      @Override
      protected void done() {
        try {
          get();
          Dialogs.toast(MapView.this, "✓ Saved the map's " + what + " as " + chosen.get());
        } catch (final InterruptedException | ExecutionException e) {
          Dialogs.warn(
              MapView.this,
              "Save the map's " + what,
              "Could not save the " + what + ".\n"
                  + Optional.ofNullable(e.getCause()).orElse(e).getMessage());
        }
      }
    }.execute();
  }

  /**
   * The pill's badge: "Edit mode" in white on red, the danger color, as the lines being edited
   * are, or what a tool does on its color.
   */
  private JLabel newEditBadge() {
    final JLabel badge =
        new JLabel(EDIT_MODE) {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          protected void paintComponent(final Graphics g) {
            final Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(getBackground());
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(g);
          }
        };
    badge.setBackground(Theme.getDangerColor());
    badge.setForeground(Color.WHITE);
    badge.setFont(badge.getFont().deriveFont(Font.BOLD));
    badge.setBorder(BorderFactory.createEmptyBorder(2, Theme.GAP_S, 2, Theme.GAP_S));
    return badge;
  }

  /**
   * What says what a click does in a tool's mode, with its way out where it has one: the goal's
   * line above the sentence, the buttons beside both. It shows in the pill over the map.
   */
  private void newBanner() {
    banner.setOpaque(false);
    bannerLine.setLayout(new BoxLayout(bannerLine, BoxLayout.X_AXIS));
    bannerLine.setOpaque(false);
    final JPanel lines = new JPanel(new BorderLayout());
    lines.setOpaque(false);
    lines.add(goal, BorderLayout.NORTH);
    lines.add(bannerLine, BorderLayout.CENTER);
    bannerBelow.setOpaque(false);
    bannerBelow.setVisible(false);
    lines.add(bannerBelow, BorderLayout.SOUTH);
    banner.add(lines, BorderLayout.CENTER);
    final JPanel done = new JPanel(new GridBagLayout());
    done.setOpaque(false);
    final GridBagConstraints beforeDone = new GridBagConstraints();
    beforeDone.insets = new Insets(0, 0, 0, Theme.GAP_XS);
    done.add(goal.next(), beforeDone);
    done.add(bannerLeave);
    banner.add(done, BorderLayout.EAST);
    banner.setVisible(false);
    bannerOrProgress.setOpaque(false);
    bannerOrProgress.add(banner, BANNER_CARD);
    bannerOrProgress.add(progress, PROGRESS_CARD);
    showBannerOrProgress();
  }

  // a mode's banner comes first; the progress shows while none does; both in the pill over the
  // map, which is there only with one of them
  private void showBannerOrProgress() {
    bannerCards.show(bannerOrProgress, banner.isVisible() ? BANNER_CARD : PROGRESS_CARD);
    pill.setVisible(banner.isVisible() || progress.isRunning());
    stage.revalidate();
    stage.repaint();
  }

  /**
   * The step's color as the line under the toolbar while drawing: the one sign of the step there,
   * beside its badge.
   */
  void showStepColor(final Color color) {
    stepColor = color;
    showFrame();
  }

  /** The color under the toolbar while drawing, eg for a test. */
  Color stepColor() {
    return stepColor;
  }

  // the toolbar on the card's color, under it a line in the step's color while a map is drawn,
  // else in the editor's accent
  private void showFrame() {
    toolbar.setBackground(Theme.getCardColor());
    toolbar.setBorder(
        BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(
                0, 0, UNDERLINE, 0, drawing ? stepColor : Theme.getAccentColor()),
            BorderFactory.createEmptyBorder(10, Theme.GAP_M, 10 - UNDERLINE, Theme.GAP_M)));
    top.repaint();
  }

  private static final int UNDERLINE = 3;

  /** The toolbar and the pill under it while it shows, eg for the tutorial's ring. */
  List<Component> toolbarAndSentence() {
    return pill.isVisible() ? List.of(toolbar, pill) : List.of(toolbar);
  }

  /**
   * A map is drawn: no views button, legend or picture menu, as it has no territories yet, and
   * the line under the toolbar in the step's color ({@link #showStepColor}). Until {@link
   * #endDrawing}. The frame is the same for every tool.
   */
  void startDrawing() {
    drawing = true;
    views.setVisible(false);
    // Draw shows the relief or not itself, in its step 4
    canvas.showReliefTiles();
    pictureButton.setVisible(false);
    legend.setVisible(false);
    showFrame();
    revalidate();
    repaint();
  }

  // the room around a fitted sheet: the pill's above it, the zoom box's below, and at its right
  // what is kept free where the sheet fits beside it
  private Insets margins() {
    final int bottom = Math.max(MARGIN, zoomRoom());
    return new Insets(PILL_ROOM, MARGIN, bottom, MARGIN + (fitsBeside(bottom) ? keptFree : 0));
  }

  // whether a sheet fitted beside the room kept free is at least 70 % as big as one fitted into
  // the whole width: a tall sheet moves aside for it, a wide one keeps the width
  private boolean fitsBeside(final int bottom) {
    if (keptFree == 0) {
      return false;
    }
    final Dimension view = scroll.getViewport().getExtentSize();
    final Dimension sheet = project.getFiles().size();
    final double high = (view.height - PILL_ROOM - bottom) / (double) Math.max(1, sheet.height);
    final double wide = (view.width - 2 * MARGIN) / (double) Math.max(1, sheet.width);
    final double beside =
        (view.width - 2 * MARGIN - keptFree) / (double) Math.max(1, sheet.width);
    return Math.min(high, beside) >= 0.7 * Math.min(high, wide);
  }

  /**
   * Keeps room at the map's right free, eg for the tutorial's card: where the sheet fits beside
   * it nearly as big, it is fitted and centered in the rest, so the card lies on the ground; 0
   * for none.
   */
  void keepFree(final int right) {
    if (keptFree != right) {
      keptFree = right;
      ground.revalidate();
      ground.repaint();
    }
  }

  /** Where the zoom floats in this view, without its shadow: what lies over the map leaves it. */
  Optional<Rectangle> zoomBounds() {
    if (!TutorialCard.inView(zoomBox)) {
      return Optional.empty();
    }
    final Rectangle box = SwingUtilities.convertRectangle(stage, zoomBox.getBounds(), this);
    box.grow(-Raised.SHADOW, -Raised.SHADOW);
    return Optional.of(box);
  }

  /** The views, the picture menu and the legend again, once the map has its territories. */
  void endDrawing() {
    drawing = false;
    pictureButton.setVisible(true);
    views.setVisible(MapMode.CHOICES.contains(used));
    if (views.isVisible()) {
      views.showChosen(used);
    }
    legend.setVisible(shownState.filter(String::isEmpty).isPresent());
    showFrame();
    revalidate();
    repaint();
  }

  /** Whether a map is drawn, eg for a test. */
  boolean isDrawing() {
    return drawing;
  }

  /**
   * The ground the map lies on in the scroll pane: the map is centered on it, as big as it is at
   * its zoom, with a soft shadow, so the sheet's edge is clear. The map's own pixels start at its
   * corner: what maps mouse points stays right. The
   * wheel over the ground is the map's, eg to zoom, and a drag on it moves the map; no tool
   * starts there, as a stroke begins on the sheet.
   */
  private final class Ground extends JPanel {
    @Serial private static final long serialVersionUID = 1L;

    Ground() {
      super(null);
      add(canvas);
      addMouseWheelListener(
          e -> canvas.dispatchEvent(SwingUtilities.convertMouseEvent(this, e, canvas)));
      final MouseAdapter pan =
          new MouseAdapter() {
            private Point from;

            @Override
            public void mousePressed(final MouseEvent e) {
              from = e.getLocationOnScreen();
              setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
            }

            @Override
            public void mouseDragged(final MouseEvent e) {
              final Point now = e.getLocationOnScreen();
              canvas.panBy(now.x - from.x, now.y - from.y);
              from = now;
            }

            @Override
            public void mouseReleased(final MouseEvent e) {
              setCursor(null);
            }
          };
      addMouseListener(pan);
      addMouseMotionListener(pan);
    }

    @Override
    public Dimension getPreferredSize() {
      return canvas.getPreferredSize();
    }

    @Override
    public void doLayout() {
      final Dimension map = canvas.getPreferredSize();
      final Insets room = margins();
      canvas.setBounds(
          before(getWidth(), map.width, room.left, room.right),
          before(getHeight(), map.height, room.top, room.bottom),
          map.width,
          map.height);
    }

    // where a part of the size starts in the room: in the middle of what the margins leave; with
    // less room than both margins it shares what there is, and with none it starts at 0, scrolled
    private static int before(final int room, final int size, final int first, final int last) {
      final int free = room - size;
      if (free <= 0) {
        return 0;
      }
      return free >= first + last
          ? first + (free - first - last) / 2
          : free * first / (first + last);
    }

    @Override
    protected void paintComponent(final Graphics g) {
      // under the map nothing shows: eg a scroll step of a map that fills its room
      final Rectangle clip = g.getClipBounds();
      if (clip != null && canvas.getBounds().contains(clip)) {
        return;
      }
      g.setColor(Theme.getMapGroundColor());
      g.fillRect(0, 0, getWidth(), getHeight());
      Theme.paintShadow((Graphics2D) g, canvas.getBounds(), 0);
    }
  }

  /**
   * The scroll pane with what floats over it: the pill at the top's middle, the zoom at the bottom
   * right, both inside the scroll bars.
   */
  private final class Stage extends JPanel {
    @Serial private static final long serialVersionUID = 1L;

    Stage() {
      super(null);
      // the first added lies on top
      add(pill);
      add(zoomBox);
      add(scroll);
      pill.setVisible(false);
    }

    // what floats lies over the map: paint it again when the map repaints
    @Override
    public boolean isOptimizedDrawingEnabled() {
      return false;
    }

    @Override
    public Dimension getPreferredSize() {
      return scroll.getPreferredSize();
    }

    @Override
    public Dimension getMinimumSize() {
      return scroll.getMinimumSize();
    }

    @Override
    public void doLayout() {
      scroll.setBounds(0, 0, getWidth(), getHeight());
      final int right =
          getWidth()
              - (scroll.getVerticalScrollBar().isVisible()
                  ? scroll.getVerticalScrollBar().getWidth()
                  : 0);
      final int bottom =
          getHeight()
              - (scroll.getHorizontalScrollBar().isVisible()
                  ? scroll.getHorizontalScrollBar().getHeight()
                  : 0);
      final Dimension zoom = zoomBox.getPreferredSize();
      zoomBox.setBounds(
          right - FLOAT_GAP + Raised.SHADOW - zoom.width,
          bottom - FLOAT_GAP + Raised.SHADOW - zoom.height,
          zoom.width,
          zoom.height);
      fitPill(right * 92 / 100);
      final Dimension said = pill.getPreferredSize();
      pill.setBounds(
          (right - said.width) / 2, FLOAT_GAP - Raised.SHADOW, said.width, said.height);
    }
  }

  // the sentence in one line where the pill has the room, else wrapped: never cut; a mode's
  // fields after it, or below it where they have no room beside even a short sentence
  private void fitPill(final int most) {
    final int plain =
        bannerText.getFontMetrics(bannerText.getFont()).stringWidth(bannerWords);
    if (bannerExtra.isPresent()) {
      final JComponent extra = bannerExtra.get();
      final int beside =
          pill.getPreferredSize().width
              - bannerText.getPreferredSize().width
              + (extra.getParent() == bannerBelow ? extra.getPreferredSize().width : 0);
      final Container wanted =
          beside + Math.min(plain, UIScale.scale(SHORT_SENTENCE)) > most
              ? bannerBelow
              : bannerLine;
      if (extra.getParent() != wanted) {
        wanted.add(extra);
        bannerBelow.setVisible(wanted == bannerBelow);
        banner.revalidate();
      }
    }
    final int others = pill.getPreferredSize().width - bannerText.getPreferredSize().width;
    final String shown =
        others + plain <= most || bannerWords.isEmpty()
            ? bannerWords
            : "<html><div style='width:"
                + Theme.htmlWidth(Math.max(UIScale.scale(160), most - others))
                + "'>"
                + SearchList.escape(bannerWords)
                + "</div></html>";
    if (!shown.equals(bannerText.getText())) {
      bannerText.setText(shown);
    }
  }

  /**
   * A panel that floats over the map: rounded, on the card's color, a line around it and a soft
   * shadow, which it leaves room for around itself; only its body takes the mouse.
   */
  private static final class Raised extends JPanel {
    @Serial private static final long serialVersionUID = 1L;
    static final int SHADOW = Theme.SHADOW + 3;
    static final int ROUND = 999;
    private final int arc;

    Raised(final int arc, final Insets padding) {
      super(new BorderLayout());
      this.arc = arc;
      setOpaque(false);
      setBorder(
          BorderFactory.createEmptyBorder(
              SHADOW + padding.top,
              SHADOW + padding.left,
              SHADOW + padding.bottom,
              SHADOW + padding.right));
    }

    private Rectangle body() {
      return new Rectangle(SHADOW, SHADOW, getWidth() - 2 * SHADOW, getHeight() - 2 * SHADOW);
    }

    @Override
    public boolean contains(final int x, final int y) {
      return body().contains(x, y);
    }

    @Override
    protected void paintComponent(final Graphics g) {
      final Rectangle body = body();
      final int round = Math.min(arc, body.height);
      Theme.paintShadow((Graphics2D) g, body, round);
      Theme.paintCard((Graphics2D) g, body, round);
    }
  }

  /** Whether the views button shows, eg for a test. */
  boolean showsViews() {
    return views.isVisible();
  }

  /** Whether the picture menu's button shows, eg for a test. */
  boolean showsPictureMenu() {
    return pictureButton.isVisible();
  }

  /** Whether the legend shows, eg for a test. */
  boolean showsLegend() {
    return legend.isVisible();
  }

  /** The map and its legend in this view. */
  private void showMode(final MapMode mode) {
    canvas.setMode(mode);
    legend.explain(mode);
    showHiddenNames();
  }

  private void showHiddenNames() {
    legend.showHiddenNames(canvas.hiddenNames());
  }

  /**
   * The map once it has outlines or a saved picture (eg a blank sheet to draw borders on), else
   * what to do next: load a picture, or find the territories in
   * the one loaded, over the picture veiled; fitted to the view when it is new and of another
   * size, eg not after a line drawn into it.
   */
  private void showMapOrEmptyState() {
    final Optional<BufferedImage> picture = project.getFiles().picture();
    // only a picture loaded here can be searched: an opened map has its tiles instead
    findAgain.setEnabled(picture.isPresent());
    findAgain.setToolTipText(
        picture.isPresent()
            ? null
            : "Only a picture loaded here can be searched. An opened map has tiles instead.");
    final String state;
    // a saved picture without territories, eg Draw a map's blank sheet, is drawn on; the Borders
    // tools hold its tiles as one picture when they start
    if (project.getFiles().hasOutlines() || project.getFiles().tile(0, 0).isPresent()) {
      state = "";
    } else if (picture.isPresent()) {
      state = PICTURE_ONLY;
    } else {
      state = String.valueOf(MapXml.territories(project.game()).size());
    }
    final boolean hadMap = SwingUtilities.isDescendingFrom(scroll, this);
    if (!shownState.equals(Optional.of(state))) {
      shownState = Optional.of(state);
      Optional.ofNullable(
              ((BorderLayout) getLayout()).getLayoutComponent(this, BorderLayout.CENTER))
          .ifPresent(this::remove);
      add(middle(state), BorderLayout.CENTER);
      top.setVisible(state.isEmpty());
      legend.setVisible(state.isEmpty() && !drawing);
      revalidate();
      repaint();
    }
    // fitted again only for a picture of another size than the one before, not after a line drawn
    // into it, nor once a picture in tiles is held to draw into
    final Optional<Dimension> size = picture.map(p -> new Dimension(p.getWidth(), p.getHeight()));
    final boolean newSize = fittedTo.isPresent() && size.isPresent() && !size.equals(fittedTo);
    size.ifPresent(s -> fittedTo = Optional.of(s));
    if (SwingUtilities.isDescendingFrom(scroll, this) && (!hadMap || newSize)) {
      fitPending = true;
      // fit once the view has its size
      SwingUtilities.invokeLater(this::fitOnce);
    }
  }

  /** The map fitted to the view once more, once its layout is done, eg a new map just filled. */
  void fitAgain() {
    fitPending = true;
    SwingUtilities.invokeLater(this::fitOnce);
  }

  /** Fits the map into the view, at most at 100 %, if that is due and the view has a size. */
  private void fitOnce() {
    final Dimension view = scroll.getViewport().getExtentSize();
    if (fitPending && view.width > 0 && view.height > 0 && project.getFiles().size().width > 0) {
      fitPending = false;
      canvas.zoomToFit(1);
    }
  }

  /** The map, or the empty state of the state, see {@link #showMapOrEmptyState}. */
  private JComponent middle(final String state) {
    // hidden while it lay behind an empty state
    stage.setVisible(true);
    if (state.isEmpty()) {
      return stage;
    }
    if (state.equals(PICTURE_ONLY)) {
      return overPicture(
          Panels.empty(
              Glyph.TERRITORIES,
              "Picture loaded",
              "Next, make the territories, sea zones and their neighbours from it."
                  + " Areas between dark lines become territories, blue ones sea zones.",
              "Make territories",
              findTerritories));
    }
    final int territories = Integer.parseInt(state);
    // the map stays in the view behind the words, hidden: what a mode shows over it, eg its
    // pill's fields, is there for the tool to set, though no map shows yet
    final JPanel cards = new JPanel(new CardLayout());
    cards.add(
        territories == 0
            ? Panels.empty(
                Glyph.PICTURE,
                "No map picture yet",
                "Load a picture of your map: dark lines between territories, seas in blue. The"
                    + " editor then makes the territories from it.",
                "Load map picture…",
                choosePicture)
            : Panels.empty(
                Glyph.PICTURE,
                territories
                    + (territories == 1 ? " territory" : " territories")
                    + ", but no map picture",
                "Load the map's picture to see and click them. You can still change them in the"
                    + " list.",
                "Load map picture…",
                choosePicture));
    cards.add(stage);
    return cards;
  }

  /**
   * The empty state on a card over the picture, which shows through a veil, so the map maker sees
   * it is in; below the card's action, loading another picture.
   */
  private JComponent overPicture(final JComponent empty) {
    // the card's margin instead of the empty state's wide one
    empty.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_XL, Theme.GAP_XL, Theme.GAP_XS, Theme.GAP_XL));
    final JButton another = new JButton("Load another picture…");
    Theme.setTertiaryButtonStyle(another);
    another.setAlignmentX(Component.CENTER_ALIGNMENT);
    another.addActionListener(e -> choosePicture.run());
    final JPanel card = new JPanel();
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    Theme.setCardStyle(card);
    card.add(empty);
    card.add(another);
    card.add(Box.createVerticalStrut(Theme.GAP_M));
    final JPanel veil =
        new JPanel(new GridBagLayout()) {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          protected void paintComponent(final Graphics g) {
            g.setColor(VEIL);
            g.fillRect(0, 0, getWidth(), getHeight());
          }
        };
    veil.setOpaque(false);
    veil.add(card);
    final JPanel layers =
        new JPanel() {
          @Serial private static final long serialVersionUID = 1L;

          // the veil and the card lie over the map: paint them again when the map repaints
          @Override
          public boolean isOptimizedDrawingEnabled() {
            return false;
          }
        };
    layers.setLayout(new OverlayLayout(layers));
    layers.add(veil);
    layers.add(stage);
    return layers;
  }

  /**
   * Takes the map for a tool: its mode, before its controls above the map the heading that says
   * which tool it is and what it does now ({@link #showHeading}), and what a click does.
   */
  void useFor(
      final MapMode mapMode,
      final Editor tool,
      final String does,
      final JComponent tools,
      final Consumer<String> onClick) {
    useFor(mapMode, tools, onClick);
    user = Optional.of(tool);
    headBadge.setIcon(new MakerIcon(tool.glyph(), Theme.MAP_TOOL_ICON));
    headTitle.setText(tool.title());
    headDoes.setText(does);
    // the heading's thin line parts it from the controls: none without controls, eg Nations
    heading.getComponent(heading.getComponentCount() - 2).setVisible(tools.getComponentCount() > 0);
    editorTools.add(heading, BorderLayout.WEST);
    editorTools.setVisible(true);
    editorTools.revalidate();
  }

  /**
   * What the tool does now, above the map before its controls: a title, the tool's or a mode's
   * that has the row, eg "Borders", and under it in grey what is done, eg "edit the picture".
   * Only for the tool that has the map: another's word changes nothing.
   */
  void showHeading(final Editor of, final String title, final String does) {
    if (user.filter(tool -> tool == of).isPresent()
        && !(title.equals(headTitle.getText()) && does.equals(headDoes.getText()))) {
      headTitle.setText(title);
      headDoes.setText(does);
      toolbar.revalidate();
      toolbar.repaint();
    }
  }

  /**
   * The row for a mode's own tools alone, eg Territories' Borders with its seven: the views and
   * the picture menu give them their room, as while a map is drawn, until {@link #showViews}.
   * Only for the tool that has the map.
   */
  void hideViews(final Editor of) {
    if (user.filter(tool -> tool == of).isPresent() && !drawing) {
      views.setVisible(false);
      pictureButton.setVisible(false);
      toolbar.revalidate();
    }
  }

  /** The views and the picture menu at the row's right end again, after {@link #hideViews}. */
  void showViews(final Editor of) {
    if (user.filter(tool -> tool == of).isPresent() && !drawing) {
      views.setVisible(MapMode.CHOICES.contains(used));
      pictureButton.setVisible(true);
      toolbar.revalidate();
    }
  }

  /** The heading's two lines while a tool with one has the map, eg for a test. */
  Optional<String> headingText() {
    return heading.getParent() == editorTools
        ? Optional.of(headTitle.getText() + " · " + headDoes.getText())
        : Optional.empty();
  }

  /**
   * Takes the map for an editor that says itself what it is, eg Draw with its step: its mode, its
   * tools above the map, what a click does.
   */
  void useFor(final MapMode mapMode, final JComponent tools, final Consumer<String> onClick) {
    // a view that is the tool's own, Connections' lines, always shows: nothing to choose
    used = mapMode;
    user = Optional.empty();
    pictureButton.setVisible(!drawing);
    views.setVisible(!drawing && MapMode.CHOICES.contains(mapMode));
    if (views.isVisible()) {
      views.showChosen(mapMode);
    }
    showMode(mapMode);
    showFrame();
    editorTools.removeAll();
    tools.setOpaque(false);
    editorTools.add(tools);
    // a tool without controls of its own takes no room in the toolbar
    editorTools.setVisible(tools.getComponentCount() > 0);
    editorTools.revalidate();
    editorTools.repaint();
    legend.showNationsLink();
    canvas.onTerritoryClick(onClick);
    canvas.stopEditingPlaces();
    canvas.setMarked(Set.of());
    canvas.showPlaces(MapCanvas.ShownPlaces.NONE);
    canvas.hideEffects();
    canvas.hideTextures();
    canvas.hideOverlay();
    canvas.hideReference();
    canvas.showRelief();
    hideBanner();
  }

  /**
   * A note over the map that says why something does not work now, eg why Draw cannot paint,
   * without a badge; its × or Esc closes it.
   */
  void showNote(final String text, final Runnable closed) {
    showBanner(text, Optional.empty(), STOP, Optional.of(closed), false);
  }

  /**
   * A mode that changes the map with each click, eg Connections' connecting: the pill starts with
   * an "Edit mode" badge in the danger color; its × (Stop) and Esc end it.
   */
  void showEditPill(final String text, final Runnable leave) {
    showPill(EDIT_MODE, Theme.getDangerColor(), text, new JLabel(), leave);
  }

  /**
   * What the chosen tool does: the badge on its color, the sentence, the tool's fields
   * after it. It floats over the map's top as a pill and wraps where it has no room.
   * It has no way out: a tool stays chosen, and Esc only drops a gesture, unless the tool says
   * what else it does ({@link #onEscape}).
   */
  void showPill(
      final String badge, final Color badgeColor, final String text, final JComponent extra) {
    showBadge(badge, badgeColor, Theme.textOn(badgeColor));
    showBanner(text, Optional.of(extra), "Stop", Optional.empty(), true);
  }

  /**
   * Like {@link #showPill(String, Color, String, JComponent)} for a mode that must be left, eg
   * Place points: a small × (Stop) ends it, as Esc does.
   */
  void showPill(
      final String badge,
      final Color badgeColor,
      final String text,
      final JComponent extra,
      final Runnable leave) {
    showPill(badge, badgeColor, text, extra, STOP, leave);
  }

  /**
   * Like {@link #showPill(String, Color, String, JComponent, Runnable)} with the way out by its
   * word, eg Cancel for a preview that is not taken; Esc does the same.
   */
  void showPill(
      final String badge,
      final Color badgeColor,
      final String text,
      final JComponent extra,
      final String verb,
      final Runnable leave) {
    showBadge(badge, badgeColor, Theme.textOn(badgeColor));
    showBanner(text, Optional.of(extra), verb, Optional.of(leave), true);
  }

  /**
   * What Esc does while the pill shown has no way out of its own, eg Territories' Paint, where
   * Esc goes back to Select; until the pill hides or another shows.
   */
  void onEscape(final Runnable leave) {
    canvas.onEscape(Optional.of(leave));
  }

  // the way out of a mode: a small ×
  private static final String STOP = "Stop";

  /**
   * How far above this view's bottom a card laid over its bottom right must end to leave what
   * floats there free, the zoom.
   */
  int floatsAtBottom() {
    // the legend lies below the map's room, the zoom above it
    return (legend.isVisible() ? legend.getPreferredSize().height : 0) + zoomRoom();
  }

  // how far above the map's room's bottom the zoom box reaches, with a gap above it
  private int zoomRoom() {
    return FLOAT_GAP + zoomBox.getPreferredSize().height - 2 * Raised.SHADOW + Theme.GAP_S;
  }

  /** Whether the map shows the picture without its relief, eg for a test. */
  boolean hidesRelief() {
    return canvas.hidesRelief();
  }

  /** The pill while it shows what a mode says, eg for the tutorial's ring. */
  Optional<Component> pill() {
    return pill.isVisible() && banner.isVisible() ? Optional.of(pill) : Optional.empty();
  }

  /** Where the pill floats in this view while it shows, eg for a test. */
  Optional<Rectangle> pillBounds() {
    return pill.isVisible()
        ? Optional.of(SwingUtilities.convertRectangle(stage, pill.getBounds(), this))
        : Optional.empty();
  }

  /** The button that leaves the banner's mode while it shows one to leave, eg for a test. */
  Optional<JButton> bannerButton() {
    return banner.isVisible() && bannerLeave.isVisible()
        ? Optional.of(bannerLeave)
        : Optional.empty();
  }

  private void showBadge(final String words, final Color ground, final Color text) {
    editBadge.setText(words);
    editBadge.setBackground(ground);
    editBadge.setForeground(text);
  }

  /** The badge before the banner's text while it shows, eg "Paints land". */
  Optional<JLabel> bannerBadge() {
    return banner.isVisible() && editBadge.getParent() == bannerLine
        ? Optional.of(editBadge)
        : Optional.empty();
  }

  private void showBanner(
      final String text,
      final Optional<JComponent> extra,
      final String verb,
      final Optional<Runnable> done,
      final boolean edit) {
    bannerWords = text;
    bannerText.setText(text);
    bannerText.setToolTipText(text);
    // short of room the pill wraps the text, never cuts it or the controls after it
    bannerText.setMinimumSize(new Dimension(0, bannerText.getPreferredSize().height));
    bannerLine.removeAll();
    if (edit) {
      bannerLine.add(editBadge);
      bannerLine.add(Box.createHorizontalStrut(Theme.GAP_M));
    }
    bannerLine.add(bannerText);
    bannerLine.add(Box.createHorizontalStrut(Theme.GAP_M));
    bannerBelow.removeAll();
    bannerBelow.setVisible(false);
    bannerExtra = extra;
    extra.ifPresent(
        component -> {
          component.setMinimumSize(component.getPreferredSize());
          // centered in the row like the text, at its own width
          component.setMaximumSize(component.getPreferredSize());
          bannerLine.add(component);
        });
    // the pill's way out is a small ×, or a word where something is previewed; none without one
    bannerLeave.setVisible(done.isPresent());
    bannerLeave.setText(STOP.equals(verb) ? "×" : verb);
    bannerLeave.setToolTipText(verb + " (Esc)");
    bannerLeave.getAccessibleContext().setAccessibleName(verb);
    bannerLeave.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
    bannerLeave.putClientProperty(FlatClientProperties.STYLE, "margin: 0,6,0,6");
    final Optional<Runnable> end =
        done.map(
            leave ->
                () -> {
                  hideBanner();
                  leave.run();
                });
    for (final ActionListener listener : bannerLeave.getActionListeners()) {
      bannerLeave.removeActionListener(listener);
    }
    end.ifPresent(leave -> bannerLeave.addActionListener(e -> leave.run()));
    canvas.onEscape(end);
    banner.setVisible(true);
    fitBanner();
  }

  void hideBanner() {
    endGoal();
    canvas.onEscape(Optional.empty());
    banner.setVisible(false);
    showBannerOrProgress();
    revalidate();
    repaint();
  }

  /** The banner's text while it shows. */
  Optional<String> bannerText() {
    return banner.isVisible() ? Optional.of(bannerWords) : Optional.empty();
  }

  /**
   * Shows in the pill, above its sentence, the step to a playable map the map maker works on,
   * with a "Next" once it is done, until the pill hides; without a pill, one that says what to do
   * for it.
   */
  void showStep(final MapGuide.Step.Id step) {
    if (!banner.isVisible()) {
      showNote(MapGuide.howTo(step), () -> {});
    }
    goal.showStep(step);
    fitBanner();
  }

  /** Like {@link #showStep}, a tool's own goal, eg "Back to Terrain effects", over a banner. */
  void showGoal(
      final String title, final String progress, final String action, final Runnable onAction) {
    goal.showGoal(title, progress, action, onAction);
    fitBanner();
  }

  void endGoal() {
    goal.end();
    fitBanner();
  }

  /** Shows the bar under the toolbar for work that takes a while, moving until told how far. */
  void showProgress(final String what) {
    progress.start(what);
    showBannerOrProgress();
  }

  void setProgress(final int done, final int all) {
    progress.setDone(done, all);
  }

  void endProgress() {
    progress.end();
    showBannerOrProgress();
  }

  /** The progress bar's text, for tests; empty while none shows. */
  String progressText() {
    return progress.text();
  }

  Optional<MapGuide.Step.Id> goalStep() {
    return goal.step();
  }

  /** The goal's line while it shows. */
  Optional<String> goalText() {
    return goal.isVisible() ? Optional.of(goal.text()) : Optional.empty();
  }

  /** What following a step does: show its tool and the step there. */
  void onFollowStep(final Consumer<MapGuide.Step.Id> follow) {
    followStep = follow;
    goal.onFollowStep(follow);
  }

  /** Follows the step into its tool, eg from a tool's "Mark one in Territories". */
  void followStep(final MapGuide.Step.Id step) {
    followStep.accept(step);
  }

  private void fitBanner() {
    showBannerOrProgress();
    revalidate();
    repaint();
  }

  /** Leaves out the legend's link to Nations until another tool takes the map, eg in Nations. */
  void hideNationsLink() {
    legend.hideNationsLink();
  }

  /** What the legend's problems button does, eg show the problem list. */
  void onShowProblems(final Runnable showProblems) {
    legend.onShowProblems(showProblems);
  }

  /** Shows the nation's land in this color while it is chosen, until {@link #endPreview}. */
  void previewColor(final String nation, final Color color) {
    canvas.previewColor(nation, color);
  }

  void endPreview() {
    canvas.endPreview();
  }

  /** Shows these territories together, eg a canal's, until another editor takes the map. */
  void mark(final Set<String> territories) {
    canvas.setMarked(territories);
  }

  /** A canal's territories in a strong color that stands out, the other canals' lighter. */
  void markCanals(final Set<String> territories, final Set<String> faintly) {
    canvas.setCanalMarks(territories, faintly);
  }

  /** Shows these places on every territory to drag, until another editor takes the map. */
  void showPlaces(final MapCanvas.ShownPlaces places) {
    canvas.showPlaces(places);
  }

  /** Shows each territory's terrain effects on the map, the painted one standing out. */
  void showEffects(final Optional<String> painted) {
    canvas.showEffects(painted);
  }

  void hideEffects() {
    canvas.hideEffects();
  }

  /** Fills each textured territory with its texture, until another editor takes the map. */
  void showTextures() {
    canvas.showTextures();
  }

  void hideTextures() {
    canvas.hideTextures();
  }

  /** Draws the overlay over the map, until another editor takes the map. */
  void showOverlay(final MapCanvas.Overlay overlay) {
    canvas.showOverlay(overlay);
  }

  void hideOverlay() {
    canvas.hideOverlay();
  }

  /** The overlay drawn over the map, eg for a test. */
  Optional<MapCanvas.Overlay> overlay() {
    return canvas.overlay();
  }

  /** The overlay's items chosen and moved with the mouse, until stopEditingPlaces. */
  void editOverlay() {
    canvas.editOverlay();
  }

  /** Shows the picture without the relief, until showRelief or another editor takes the map. */
  /** Draws Draw's reference picture over the map's picture, until another editor takes the map. */
  void showReference(final MapCanvas.Reference reference) {
    canvas.showReference(reference);
  }

  /** Draw's reference picture drawn now, eg for a test. */
  Optional<MapCanvas.Reference> shownReference() {
    return canvas.shownReference();
  }

  void hideReference() {
    canvas.hideReference();
  }

  void hideRelief() {
    canvas.hideRelief();
  }

  void showRelief() {
    canvas.showRelief();
  }

  /** A left drag paints the territories it passes, given at its end; until stopEditingPlaces. */
  void paintStrokes(final Consumer<List<String>> onStroke) {
    canvas.paintStrokes(onStroke);
  }

  /** Shows the selected territory's places to edit, {@link MapCanvas#editPlaces}. */
  void editPlaces() {
    canvas.editPlaces();
  }

  /** Shows the decorations to move and remove; a click places the misc picture given. */
  void editDecorations(final String picture) {
    canvas.editDecorations(picture);
  }

  /** The map's point of the last click on it, in the picture's pixels. */
  Point clicked() {
    return canvas.clicked();
  }

  /** How much bigger than the map's own pixels it shows on the screen. */
  double zoom() {
    return canvas.getZoom();
  }

  /** A line dragged on the map goes to onLine, eg to draw it into the picture. */
  void drawLine(final Consumer<List<Point>> onLine) {
    canvas.drawLine(onLine);
  }

  /** A line set point by point with clicks goes to onLine, {@link MapCanvas#drawLineByPoints}. */
  void drawLineByPoints(final Consumer<List<Point>> onLine) {
    canvas.drawLineByPoints(onLine);
  }

  /**
   * A line dragged, or set point by point with clicks, goes to onLine, {@link
   * MapCanvas#drawLineFreehandOrByPoints}.
   */
  void drawLineFreehandOrByPoints(final Consumer<List<Point>> onLine) {
    canvas.drawLineFreehandOrByPoints(onLine);
  }

  /** The line being set by clicks is drawn as shape makes it, {@link MapCanvas#shapeLine}. */
  void shapeLine(final UnaryOperator<List<Point>> shape, final int endsWith) {
    canvas.shapeLine(shape, endsWith);
  }

  /** An ellipse dragged from corner to corner goes to onLine, {@link MapCanvas#drawCircle}. */
  void drawCircle(final Consumer<List<Point>> onLine) {
    canvas.drawCircle(onLine);
  }

  /** Runs the work with the wait cursor over the map, eg a big area painted on the Swing thread. */
  void whileWaiting(final Runnable work) {
    final Cursor before = canvas.getCursor();
    canvas.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
    try {
      work.run();
    } finally {
      canvas.setCursor(before);
    }
  }

  /** A rectangle dragged from corner to corner goes to onLine, {@link MapCanvas#drawRectangle}. */
  void drawRectangle(final Consumer<List<Point>> onLine) {
    canvas.drawRectangle(onLine);
  }

  /** A closed line set by clicks or dragged goes to onLine, {@link MapCanvas#drawPolygon}. */
  void drawPolygon(final Consumer<List<Point>> onLine) {
    canvas.drawPolygon(onLine);
  }

  /** A click or a lasso goes to onPick, {@link MapCanvas#pickAreas}. */
  void pickAreas(final Consumer<MapCanvas.Pick> onPick) {
    canvas.pickAreas(onPick);
  }

  /** A click or a frame dragged goes to onPick, {@link MapCanvas#pickFrame}. */
  void pickFrame(final Consumer<MapCanvas.Pick> onPick) {
    canvas.pickFrame(onPick);
  }

  /** A click gives the shape around it to onLine, {@link MapCanvas#stampShape}. */
  void stampShape(
      final Function<Point, List<Point>> shapeAt, final Consumer<List<Point>> onLine) {
    canvas.stampShape(shapeAt, onLine);
  }

  /** A band dragged on the map goes to onLine, {@link MapCanvas#eraseLine}. */
  void eraseLine(
      final Consumer<List<Point>> onLine,
      final int width,
      final int lineWidth,
      final Consumer<MapFiles.SharedBorder> onBorder) {
    canvas.eraseLine(onLine, width, lineWidth, onBorder);
  }

  /** The eraser armed shows and takes only one side's lines, {@link MapCanvas#eraseOnly}. */
  void eraseOnly(final java.util.function.Supplier<Optional<MapPicture.Surface>> side) {
    canvas.eraseOnly(side);
  }

  /** A drag that pushes the borders within the reach goes to onPush, {@link MapCanvas#push}. */
  void push(
      final Consumer<List<Point>> onPush, final int reach, final MapCanvas.PushPreview preview) {
    canvas.push(onPush, reach, preview);
  }

  /** A band dragged on the map goes to onLine: the Draw tool's brush. */
  void brushLine(final Consumer<List<Point>> onLine, final int width) {
    canvas.eraseLine(onLine, width);
  }

  /** Like {@link #brushLine(Consumer, int)}, a brush of the color, {@link MapCanvas#brushLine}. */
  void brushLine(final Consumer<List<Point>> onLine, final int width, final Color color) {
    canvas.brushLine(onLine, width, color);
  }

  /**
   * A line dragged on the map, in its own pixels, goes to onLine, tinted while dragged by whether
   * it cuts; until places are edited again.
   */
  void drawLine(final Consumer<List<Point>> onLine, final Predicate<List<Point>> cuts) {
    canvas.drawLine(onLine, cuts);
  }

  /** Hatches the part of a territory a split would make, in the map's pixels. */
  void showCut(final List<Polygon> part) {
    canvas.setCut(part);
  }

  void clearCut() {
    canvas.setCut(List.of());
  }

  void stopEditingPlaces() {
    canvas.stopEditingPlaces();
  }

  /** As {@link MapCanvas#addUnitPlacesByClick}. */
  void addUnitPlacesByClick() {
    canvas.addUnitPlacesByClick();
  }

  /** As {@link MapCanvas#onLayOut}. */
  void onLayOut(final BiConsumer<MapFiles.UnitLayout, String> layOut) {
    canvas.onLayOut(layOut);
  }

  void select(@Nullable final String territory) {
    canvas.setSelected(territory);
  }

  /**
   * A small field at the point of the map with the text, to name what is there, eg Names' click:
   * while whyNot has a reason for what is typed the field is outlined red with it as tool tip and
   * Enter takes nothing; else Enter closes it and gives entered what was typed. Esc closes it.
   * Closed otherwise, eg by a click beside it, closed gets what was typed, so nothing typed is
   * dropped without a word.
   */
  void askNameAt(
      final Point onMap,
      final String text,
      final Function<String, Optional<String>> whyNot,
      final Consumer<String> entered,
      final Consumer<String> closed) {
    final JTextField words = new JTextField(text, 14);
    words.getAccessibleContext().setAccessibleName("Name of the territory");
    final JPopupMenu field = new JPopupMenu();
    field.add(words);
    OnTyping.attach(
        words,
        () -> {
          final Optional<String> why = whyNot.apply(words.getText());
          words.putClientProperty(
              FlatClientProperties.OUTLINE,
              why.isPresent() ? FlatClientProperties.OUTLINE_ERROR : null);
          words.setToolTipText(why.orElse(null));
        });
    final boolean[] decided = new boolean[1];
    words.addActionListener(
        e -> {
          if (whyNot.apply(words.getText()).isEmpty()) {
            decided[0] = true;
            field.setVisible(false);
            entered.accept(words.getText());
          }
        });
    words.registerKeyboardAction(
        e -> {
          decided[0] = true;
          field.setVisible(false);
        },
        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
        JComponent.WHEN_FOCUSED);
    field.addPopupMenuListener(
        new PopupMenuListener() {
          @Override
          public void popupMenuWillBecomeInvisible(final PopupMenuEvent e) {
            if (!decided[0]) {
              decided[0] = true;
              closed.accept(words.getText());
            }
          }

          @Override
          public void popupMenuWillBecomeVisible(final PopupMenuEvent e) {}

          @Override
          public void popupMenuCanceled(final PopupMenuEvent e) {}
        });
    showPopupAt(field, onMap);
    words.requestFocusInWindow();
  }

  /** The popup shown at the point of the map, the map scrolled so it is in view. */
  void showPopupAt(final JPopupMenu popup, final Point onMap) {
    final double zoom = canvas.getZoom();
    final Point at = new Point((int) Math.round(onMap.x * zoom), (int) Math.round(onMap.y * zoom));
    canvas.scrollRectToVisible(new Rectangle(at.x - 120, at.y - 60, 240, 120));
    if (canvas.isShowing()) {
      popup.show(canvas, at.x, at.y);
    }
  }

  void scrollTo(final String territory) {
    canvas.scrollTo(territory);
    // a view not laid out yet, or still to be fitted, has no room to scroll in: again after it
    if (scroll.getViewport().getExtentSize().width == 0 || !canvas.isShowing()) {
      SwingUtilities.invokeLater(() -> canvas.scrollTo(territory));
    }
  }
}
