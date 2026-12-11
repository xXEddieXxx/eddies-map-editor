package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.Serial;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLayeredPane;
import javax.swing.JPanel;
import javax.swing.JRootPane;
import javax.swing.SwingUtilities;

/**
 * The tutorial's layer over the window: its card in the middle of the window while its lesson is
 * new ({@link #fillCentered}), then at the bottom right of the map, or where its
 * header was dragged to (kept for the session), and a calm ring in
 * the accent color around the control the lesson asks for. On the layered pane above the content,
 * so nothing of the layout moves; only the card takes the mouse, every other click goes through.
 */
final class TutorialCard extends JComponent {
  @Serial private static final long serialVersionUID = 1L;

  // narrow, so it covers little of the map; a new lesson's card in the middle is as wide as its
  // words
  static final int WIDTH = 300;
  // how far the ring stands off its control, and its line
  private static final int RING_GAP = 3;
  private static final float RING = 2.5f;
  private static final float STRONG_RING = 4.5f;

  private final JPanel card = new JPanel(new BorderLayout());
  private final transient ComponentAdapter follow =
      new ComponentAdapter() {
        @Override
        public void componentResized(final ComponentEvent e) {
          fitToLayers();
        }
      };
  private transient Optional<Component> anchor = Optional.empty();
  // what the card never covers, in this layer's place, eg the map's zoom
  private transient Supplier<Optional<Rectangle>> free = Optional::empty;
  // how far the card's bottom stays above its room's
  private int lift = Theme.GAP_L;
  private transient List<Component> ringed = List.of();
  private Optional<Rectangle> ring = Optional.empty();
  private boolean strong;
  // the card in the middle of the window, eg a new lesson's until Got it
  private boolean centered;
  // where the map maker dragged the card, its top left in the layer, for the session
  private static Optional<Point> movedTo = Optional.empty();

  TutorialCard() {
    setOpaque(false);
    Theme.setCardStyle(card);
    card.putClientProperty(
        FlatClientProperties.STYLE,
        "arc: 16; background: $TextField.background; border: 12,14,12,14,"
            + Theme.convertColorToHex(Theme.getSeparatorColor())
            + ",1,16");
    add(card);
  }

  /** Over the window's content, below its menus and toasts. */
  void showIn(final JRootPane root) {
    final JLayeredPane layers = root.getLayeredPane();
    layers.add(this, JLayeredPane.PALETTE_LAYER);
    layers.addComponentListener(follow);
    fitToLayers();
  }

  void remove() {
    Optional.ofNullable(getParent())
        .ifPresent(
            layers -> {
              layers.removeComponentListener(follow);
              layers.remove(this);
              layers.repaint();
            });
  }

  private void fitToLayers() {
    Optional.ofNullable(getParent())
        .ifPresent(layers -> setBounds(0, 0, layers.getWidth(), layers.getHeight()));
    place();
  }

  /** The card's content at the card's place, eg a lesson's with its checks. */
  void fill(final JComponent content) {
    centered = false;
    show(content);
  }

  /** The content in the middle of the window, eg a new lesson's until Got it. */
  void fillCentered(final JComponent content) {
    centered = true;
    show(content);
  }

  private void show(final JComponent content) {
    // a button pressed on the card goes with its content: the focus stays on the card
    final boolean focused =
        Optional.ofNullable(
                KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner())
            .filter(owner -> SwingUtilities.isDescendingFrom(owner, card))
            .isPresent();
    card.removeAll();
    card.add(content, BorderLayout.CENTER);
    card.revalidate();
    if (focused) {
      final List<AbstractButton> buttons = buttonsIn(content);
      buttons.stream()
          .filter(Theme::isPrimary)
          .findFirst()
          .or(() -> buttons.stream().findFirst())
          .ifPresent(AbstractButton::requestFocusInWindow);
    }
    place();
    repaint();
  }

  private static List<AbstractButton> buttonsIn(final Container in) {
    final List<AbstractButton> found = new ArrayList<>();
    for (final Component each : in.getComponents()) {
      if (each instanceof AbstractButton button) {
        found.add(button);
      } else if (each instanceof Container inner) {
        found.addAll(buttonsIn(inner));
      }
    }
    return found;
  }

  /**
   * The card goes to the bottom right of this component, eg the map, else of the window, its
   * bottom so far above the component's, eg above the zoom that floats there; wherever it is,
   * also dragged or folded, it stays off what is to stay free, going above it.
   */
  void placeBy(
      final Optional<Component> by,
      final int above,
      final Supplier<Optional<Rectangle>> staysFree) {
    anchor = by;
    lift = above;
    free = staysFree;
    place();
  }

  /** The card at its own place again, not where it was dragged, eg as a new tutorial begins. */
  static void backToItsPlace() {
    movedTo = Optional.empty();
  }

  /** A drag on the handle, eg the card's header, moves the card; kept for the session. */
  void dragBy(final JComponent handle) {
    final MouseAdapter drag =
        new MouseAdapter() {
          private Point start = new Point();
          private Point from = new Point();

          @Override
          public void mousePressed(final MouseEvent e) {
            start = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), TutorialCard.this);
            from = card.getLocation();
          }

          @Override
          public void mouseDragged(final MouseEvent e) {
            final Point now =
                SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), TutorialCard.this);
            movedTo = Optional.of(new Point(from.x + now.x - start.x, from.y + now.y - start.y));
            place();
          }
        };
    listenTo(handle, drag);
  }

  // the handle and what is in it but buttons, so a drag anywhere on its words moves the card
  private static void listenTo(final Component part, final MouseAdapter drag) {
    if (part instanceof AbstractButton) {
      return;
    }
    part.addMouseListener(drag);
    part.addMouseMotionListener(drag);
    part.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
    if (part instanceof Container inner) {
      for (final Component each : inner.getComponents()) {
        listenTo(each, drag);
      }
    }
  }

  private void place() {
    final Dimension size = card.getPreferredSize();
    final int width = Math.max(size.width, WIDTH);
    final Rectangle room =
        anchor
            .filter(TutorialCard::inView)
            .filter(a -> getParent() != null)
            .map(a -> SwingUtilities.convertRectangle(a.getParent(), a.getBounds(), this))
            .orElse(new Rectangle(0, 0, getWidth(), getHeight()));
    // bottom right: the sheet's left and its lower land stay free to paint, eg Iberia
    final Point at =
        centered
            ? new Point((getWidth() - width) / 2, (getHeight() - size.height) / 2)
            : movedTo.orElse(
                new Point(
                    room.x + room.width - width - Theme.GAP_L,
                    room.y + room.height - size.height - lift));
    final int x = Math.clamp(at.x, 0, Math.max(0, getWidth() - width));
    final int y = Math.clamp(at.y, 0, Math.max(0, getHeight() - size.height));
    final Rectangle bounds = new Rectangle(x, y, width, size.height);
    if (!centered) {
      free.get()
          .filter(bounds::intersects)
          .ifPresent(box -> bounds.y = Math.max(0, box.y - bounds.height - Theme.GAP_S));
    }
    if (!bounds.equals(card.getBounds())) {
      card.setBounds(bounds);
      card.validate();
      repaint();
    }
  }

  /** The ring drawn wider, for a moment after Show me. */
  void strongRing() {
    strong = true;
    ringAround(ringed);
  }

  void calmRing() {
    strong = false;
    ringAround(ringed);
  }

  /** The ring around the control, or none. */
  void ring(final Optional<Component> around) {
    ringAround(around.map(List::of).orElse(List.of()));
  }

  /** One ring around all of the controls together, eg the panel's steps; none for none. */
  void ringAround(final List<Component> around) {
    ringed = List.copyOf(around);
    final Optional<Rectangle> now =
        ringed.stream().flatMap(each -> ringOf(each).stream()).reduce(Rectangle::union);
    if (!now.equals(ring)) {
      ring.ifPresent(this::repaintRing);
      now.ifPresent(this::repaintRing);
      ring = now;
    } else {
      ring.ifPresent(this::repaintRing);
    }
    place();
  }

  /** Where the ring is drawn, eg for a test. */
  Optional<Rectangle> ringBounds() {
    return ring;
  }

  /** The card, eg for a test. */
  JComponent card() {
    return card;
  }

  // the part of the control in view, grown by the ring's gap, in this layer's place
  private Optional<Rectangle> ringOf(final Component around) {
    if (!inView(around) || getParent() == null || !(around instanceof JComponent shown)) {
      return Optional.empty();
    }
    final Rectangle visible = shown.getVisibleRect();
    if (visible.isEmpty()) {
      return Optional.empty();
    }
    final Rectangle here = SwingUtilities.convertRectangle(shown, visible, this);
    here.grow(RING_GAP, RING_GAP);
    return Optional.of(here);
  }

  /**
   * Whether the control and all around it up to its window's root are visible, eg not in a card
   * hidden; also in a window not on screen yet, as a test's.
   */
  static boolean inView(final Component control) {
    for (Component c = control; c != null; c = c.getParent()) {
      if (c instanceof JRootPane) {
        return true;
      }
      if (!c.isVisible()) {
        return false;
      }
    }
    return false;
  }

  private void repaintRing(final Rectangle at) {
    final int pad = (int) Math.ceil(STRONG_RING) + 1;
    repaint(at.x - pad, at.y - pad, at.width + 2 * pad, at.height + 2 * pad);
  }

  // only the card takes the mouse: clicks elsewhere reach the window below
  @Override
  public boolean contains(final int x, final int y) {
    return card.isVisible() && card.getBounds().contains(x, y);
  }

  @Override
  protected void paintComponent(final Graphics graphics) {
    ring.ifPresent(
        at -> {
          final Graphics2D g = (Graphics2D) graphics.create();
          g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
          g.setColor(Theme.getAccentColor());
          g.setStroke(new BasicStroke(strong ? STRONG_RING : RING));
          g.drawRoundRect(at.x, at.y, at.width, at.height, 10, 10);
          g.dispose();
        });
  }
}
