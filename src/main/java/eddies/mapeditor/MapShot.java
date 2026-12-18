package eddies.mapeditor;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.BiFunction;
import javax.imageio.ImageIO;
import javax.swing.Box;
import javax.swing.ButtonGroup;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import lombok.extern.slf4j.Slf4j;
import org.triplea.map.data.elements.Game;

/**
 * A picture of the map as the editor shows it, eg for the description, the notes or the preview:
 * what is asked ({@link #ask}), the map's picture and relief shrunk to the picture's size in the
 * background, never held whole ({@link Scaled}), and the canvas's own painting over them
 * ({@link MapCanvas#picture}).
 */
@Slf4j
final class MapShot {
  static final int USUAL_WIDTH = 1600;
  private static final String TITLE = "Picture of the map";
  // while a picture is made: the map's picture and its relief at its size, and the picture
  private static final int BYTES_PER_PIXEL = 12;
  // drawn up to this many pixels bigger first, then halved: no more than about 128 MB for a moment
  private static final long MOST_DRAWN_BIGGER = 32_000_000;
  // a pixel drawn bigger, with its share of the first halving
  private static final int BYTES_PER_PIXEL_BIGGER = 5;
  // a part in view that is nearly all of the map is the whole map
  private static final double PART_AT_MOST = 0.98;

  private MapShot() {}

  /** The area of the map, in its pixels, and how wide its picture gets; the height follows. */
  record Request(Rectangle area, int width) {
    /** The whole map, at most this wide and never wider than the map. */
    static Request whole(final MapFiles files, final int width) {
      final Dimension map = files.size();
      return new Request(new Rectangle(map), Math.clamp(width, 1, Math.max(1, map.width)));
    }

    Dimension size() {
      return new Dimension(
          width, Math.max(1, (int) Math.round(area.height * (double) width / area.width)));
    }
  }

  /** What of the map's files a picture shows under and over the canvas's colors. */
  enum Layer {
    PICTURE,
    RELIEF
  }

  /**
   * The map's picture and its relief in the area, at the size of the picture to make: the part
   * that takes long. Apart, as the canvas draws the land's colors between the two.
   */
  record Scaled(
      Rectangle area,
      Dimension size,
      Optional<BufferedImage> picture,
      Optional<BufferedImage> relief) {

    /**
     * Reads only the area, held or tile by tile, and only the layers that will be drawn; off the
     * Swing thread.
     */
    static Scaled of(final MapFiles files, final Request request, final Set<Layer> shown)
        throws IOException {
      final Rectangle area = request.area();
      final Dimension size = request.size();
      return new Scaled(
          area,
          size,
          shown.contains(Layer.PICTURE)
                  && (files.picture().isPresent() || files.tile(0, 0).isPresent())
              ? Optional.of(drawn(area, size, files.picture(), files::tile))
              : Optional.empty(),
          shown.contains(Layer.RELIEF) && files.hasRelief()
              ? Optional.of(drawn(area, size, files.relief(), files::reliefTile))
              : Optional.empty());
    }

    /** The picture with its relief over it, as the game's small map takes it. */
    BufferedImage withRelief() {
      final BufferedImage both =
          new BufferedImage(size.width, size.height, BufferedImage.TYPE_INT_ARGB);
      final Graphics2D g = both.createGraphics();
      picture.ifPresent(p -> g.drawImage(p, 0, 0, null));
      relief.ifPresent(r -> g.drawImage(r, 0, 0, null));
      g.dispose();
      return both;
    }
  }

  /**
   * Asks how wide and, beside a map on screen, which part: the whole map or the part in view.
   *
   * @param inView the part the map shows now, in the map's pixels; empty where no map shows,
   *     which leaves the choice out: the whole map then
   */
  static Optional<Request> ask(
      final Component parent,
      final Dimension map,
      final Optional<Rectangle> inView,
      final String verb) {
    if (map.width <= 0 || map.height <= 0) {
      Dialogs.toast(parent, "! The map has nothing to show yet");
      return Optional.empty();
    }
    final Asked asked = new Asked(map, inView);
    return Dialogs.ask(parent, TITLE, asked.form, verb)
        ? Optional.of(asked.request())
        : Optional.empty();
  }

  /** The dialog's fields, built without a window, so tests can look at them. */
  static final class Asked {
    final Form form = new Form(320);
    final JRadioButton whole = new JRadioButton("The whole map", true);
    final JRadioButton view = new JRadioButton("The part in view");
    final JLabel size = Theme.newSecondaryLabel(" ");
    private final Rectangle all;
    private final Optional<Rectangle> part;
    private final SpinnerNumberModel width;

    Asked(final Dimension map, final Optional<Rectangle> inView) {
      all = new Rectangle(map);
      part = inView.map(all::intersection).filter(shown -> isPart(shown, all));
      width = new SpinnerNumberModel(Math.min(USUAL_WIDTH, map.width), 1, map.width, 100);
      final JSpinner spinner = new JSpinner(width);
      spinner.setEditor(new JSpinner.NumberEditor(spinner, "#"));
      whole.addActionListener(e -> show());
      view.addActionListener(e -> show());
      spinner.addChangeListener(e -> show());
      if (inView.isPresent()) {
        form.field(
            "Part of the map",
            "The picture shows the map as it shows here now: its view (Game, Owners, Political,"
                + " Values, or a tool's own, eg Connections with its lines), with or without"
                + " relief and units, without the marks of the tools. The part in view is what"
                + " the map shows now: zoom and move the map first.",
            newChoice());
      }
      form.field(
              "Width in pixels",
              inView.isPresent()
                  ? "The height follows from the map. At most as wide as the part of the map is."
                  : "The whole map as players see it when the game starts. The height follows"
                      + " from the map. At most as wide as the map is.",
              spinner)
          .row(size)
          .end();
      show();
    }

    private JPanel newChoice() {
      whole.setOpaque(false);
      view.setOpaque(false);
      view.setEnabled(part.isPresent());
      if (part.isEmpty()) {
        view.setToolTipText("The whole map is in view");
      }
      final ButtonGroup group = new ButtonGroup();
      group.add(whole);
      group.add(view);
      // no gap before the first: the row starts at the form's left edge, as the others
      final JPanel choice = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
      choice.setOpaque(false);
      choice.add(whole);
      choice.add(Box.createHorizontalStrut(Theme.GAP_M));
      choice.add(view);
      return choice;
    }

    // the width follows the area's own, and the line says the size made and the most there is
    private void show() {
      final Rectangle area = area();
      width.setMaximum(area.width);
      if (width.getNumber().intValue() > area.width) {
        width.setValue(area.width);
      }
      final Dimension made = request().size();
      size.setText(
          "The picture: "
              + made.width
              + " × "
              + made.height
              + " pixels · at most "
              + area.width
              + " wide");
    }

    private Rectangle area() {
      return view.isSelected() ? part.orElse(all) : all;
    }

    Request request() {
      return new Request(area(), width.getNumber().intValue());
    }
  }

  // a view that shows the whole map is a pixel or two short of it by rounding
  private static boolean isPart(final Rectangle shown, final Rectangle all) {
    return !shown.isEmpty()
        && (long) shown.width * shown.height < PART_AT_MOST * all.width * all.height;
  }

  /** Where a picture made goes, eg a file or the map's preview; off the Swing thread. */
  interface Writer {
    void write(BufferedImage picture) throws IOException;
  }

  /**
   * Makes the picture and writes it, both in the background but the canvas's painting, then runs
   * {@code written} on the Swing thread; says so in plain words when there is no room for it, the
   * map changed meanwhile or it could not be written.
   *
   * @param like the canvas whose view the picture shows; without one the Game view, as players
   *     see the map at the start
   */
  static void take(
      final Component parent,
      final MapProject project,
      final Optional<MapCanvas> like,
      final Request request,
      final Writer writer,
      final Runnable written) {
    final Dimension size = request.size();
    final Optional<String> refused = whyNot(size, MapFiles.freeMemory());
    if (refused.isPresent()) {
      Dialogs.warn(parent, TITLE, refused.get());
      return;
    }
    final MapFiles files = project.getFiles();
    final Game game = project.game();
    final Set<Layer> shown = MapCanvas.layers(files, like);
    Dialogs.toast(parent, "Making the picture of the map…");
    new SwingWorker<Scaled, Void>() {
      @Override
      protected Scaled doInBackground() throws IOException {
        try {
          return Scaled.of(files, request, shown);
        } catch (final OutOfMemoryError e) {
          throw new IOException(noRoom(size), e);
        }
      }

      @Override
      protected void done() {
        try {
          final Scaled scaled = get();
          if (project.getFiles() != files || project.game() != game) {
            Dialogs.toast(parent, "! The map changed meanwhile: no picture made. Try again.");
            return;
          }
          write(parent, MapCanvas.picture(project, like, scaled), writer, written);
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException | OutOfMemoryError e) {
          log.warn("Could not make the picture of the map", e);
          Dialogs.warn(
              parent,
              TITLE,
              e instanceof OutOfMemoryError
                  ? noRoom(size)
                  : "Could not make the picture.\n" + reason(e));
        }
      }
    }.execute();
  }

  /**
   * Why a picture of the size is not made with so much memory free: none while its picture,
   * relief and itself take at most half of it. What is drawn bigger first takes of the rest
   * ({@link #timesBigger}).
   */
  static Optional<String> whyNot(final Dimension size, final long freeBytes) {
    return (long) size.width * size.height * BYTES_PER_PIXEL > freeBytes / 2
        ? Optional.of(noRoom(size))
        : Optional.empty();
  }

  // a failure without words of its own is told by its kind
  private static String reason(final Throwable failed) {
    final Throwable cause = Optional.ofNullable(failed.getCause()).orElse(failed);
    return Optional.ofNullable(cause.getMessage()).orElse(cause.getClass().getSimpleName());
  }

  private static String noRoom(final Dimension size) {
    return "Not enough memory for a picture of "
        + size.width
        + " × "
        + size.height
        + " pixels. Choose a smaller width.";
  }

  private static void write(
      final Component parent,
      final BufferedImage picture,
      final Writer writer,
      final Runnable written) {
    new SwingWorker<Void, Void>() {
      @Override
      protected Void doInBackground() throws IOException {
        writer.write(picture);
        return null;
      }

      @Override
      protected void done() {
        try {
          get();
          written.run();
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          log.warn("Could not write the picture of the map", e);
          Dialogs.warn(parent, TITLE, "Could not write the picture.\n" + reason(e));
        }
      }
    }.execute();
  }

  /** The picture as a PNG file; one there keeps its first version as every import does. */
  static void write(final BufferedImage picture, final Path file) throws IOException {
    MapFolder.replace(file, to -> ImageIO.write(picture, "png", to.toFile()));
  }

  /**
   * The area of a picture held, or of its tiles, at the size. Drawn two or four times bigger
   * first where the map is, then halved, so thin border lines stay lines when a big map shrinks.
   */
  private static BufferedImage drawn(
      final Rectangle area,
      final Dimension size,
      final Optional<BufferedImage> held,
      final BiFunction<Integer, Integer, Optional<Path>> tileAt)
      throws IOException {
    int times = timesBigger(size, area, MapFiles.freeMemory());
    BufferedImage drawn = newPicture(size.width * times, size.height * times);
    final Graphics2D g = smooth(drawn);
    g.scale(drawn.getWidth() / (double) area.width, drawn.getHeight() / (double) area.height);
    g.translate(-area.x, -area.y);
    if (held.isPresent()) {
      g.drawImage(held.get(), 0, 0, null);
    } else {
      final int tile = MapFiles.tileSize();
      for (int column = area.x / tile; column * tile < area.x + area.width; column++) {
        for (int row = area.y / tile; row * tile < area.y + area.height; row++) {
          final Optional<BufferedImage> read = read(tileAt.apply(column, row));
          if (read.isPresent()) {
            g.drawImage(read.get(), column * tile, row * tile, null);
          }
        }
      }
    }
    g.dispose();
    for (; times > 1; times /= 2) {
      final BufferedImage half = newPicture(drawn.getWidth() / 2, drawn.getHeight() / 2);
      final Graphics2D onHalf = smooth(half);
      onHalf.drawImage(drawn, 0, 0, half.getWidth(), half.getHeight(), null);
      onHalf.dispose();
      drawn = half;
    }
    return drawn;
  }

  /**
   * How many times bigger than the size the area is drawn first: 2 or 4 while the map has the
   * pixels, they are at most {@link #MOST_DRAWN_BIGGER} and take at most a quarter of the free
   * memory; else 1, the size itself.
   */
  static int timesBigger(final Dimension size, final Rectangle area, final long freeBytes) {
    int times = 1;
    while (size.width * times * 2 <= area.width
        && biggerPixels(size, times * 2) <= MOST_DRAWN_BIGGER
        && biggerPixels(size, times * 2) * BYTES_PER_PIXEL_BIGGER <= freeBytes / 4) {
      times *= 2;
    }
    return times;
  }

  private static long biggerPixels(final Dimension size, final int times) {
    return (long) size.width * size.height * times * times;
  }

  // a tile that is missing or no picture leaves its place see-through
  private static Optional<BufferedImage> read(final Optional<Path> tile) throws IOException {
    return tile.isPresent()
        ? Optional.ofNullable(ImageIO.read(tile.get().toFile()))
        : Optional.empty();
  }

  private static BufferedImage newPicture(final int width, final int height) {
    return new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
  }

  private static Graphics2D smooth(final BufferedImage picture) {
    final Graphics2D g = picture.createGraphics();
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
    return g;
  }
}
