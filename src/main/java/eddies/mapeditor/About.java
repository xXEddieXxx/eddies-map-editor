package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import games.strategy.triplea.EngineImageLoader;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import org.triplea.awt.OpenFileUtility;
import org.triplea.config.product.ProductVersionReader;

/** File › About…: what the editor is, who is behind it and under which licence it comes. */
final class About {
  private static final String PROJECT = "https://github.com/xXEddieXxx/eddies-map-editor";
  private static final int WIDTH = 460;
  private static final int ARC = 12;
  // calm colors that carry white letters in light and dark themes alike
  private static final List<Color> AVATAR_COLORS =
      List.of(
          new Color(0x2E6DA4),
          new Color(0x6E8B3D),
          new Color(0xB5651D),
          new Color(0x7D5BA6),
          new Color(0x2A8C82),
          new Color(0xA8434F));

  private About() {}

  /** One line of people.txt: their part, eg "Author", and their name. */
  record Person(String part, String name) {}

  static void show(final Component parent) {
    Dialogs.show(parent, "About", content(parent));
  }

  static JComponent content(final Component parent) {
    final JPanel content = column();
    content.add(header());
    content.add(Box.createVerticalStrut(Theme.GAP_M));
    content.add(
        links(
            parent,
            "GitHub", PROJECT,
            "User guide", "https://xxeddiexxx.github.io/eddies-map-editor/",
            "Feedback and bugs", PROJECT + "/issues"));
    content.add(Box.createVerticalStrut(Theme.GAP_L));
    content.add(peopleCard(parent));
    content.add(Box.createVerticalStrut(Theme.GAP_M));
    content.add(licenceCard(parent));
    return content;
  }

  private static JComponent header() {
    final JPanel header = new JPanel(new BorderLayout(Theme.GAP_L, 0));
    header.setOpaque(false);
    header.setAlignmentX(Component.LEFT_ALIGNMENT);
    header.add(
        new JLabel(new ImageIcon(EngineImageLoader.loadImage("icons", "triplea_icon_64_64.png"))),
        BorderLayout.WEST);
    final JPanel words = column();
    final JLabel name = new JLabel("Eddie's Map Editor");
    name.putClientProperty(FlatClientProperties.STYLE_CLASS, "h1");
    words.add(name);
    words.add(
        Theme.newSecondaryLabel(
            "Version "
                + EddiesMapEditor.version()
                + "  ·  runs with TripleA "
                + ProductVersionReader.getCurrentVersion()));
    words.add(Box.createVerticalStrut(Theme.GAP_S));
    words.add(
        text(
            "Edits a TripleA map, its game and the files beside it on one screen, so a map maker"
                + " never has to touch the files by hand. Free, made in spare time.",
            WIDTH - 80));
    header.add(words, BorderLayout.CENTER);
    return header;
  }

  private static JComponent peopleCard(final Component parent) {
    final JPanel card = card("People");
    final List<Person> people = people(peopleText());
    final JPanel grid = new JPanel(new GridLayout(0, 2, Theme.GAP_M, Theme.GAP_S));
    grid.setOpaque(false);
    grid.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (int i = 0; i < people.size(); i++) {
      grid.add(person(people.get(i), AVATAR_COLORS.get(i % AVATAR_COLORS.size())));
    }
    card.add(grid);
    card.add(Box.createVerticalStrut(Theme.GAP_M));
    card.add(
        secondary(
            "With thanks to the map makers whose feedback shaped it, and to TripleA and its"
                + " developers, whose engine it is built on."));
    card.add(links(parent, "triplea-game.org", "https://triplea-game.org/"));
    return card;
  }

  private static JComponent person(final Person person, final Color color) {
    final JLabel label =
        new JLabel(
            "<html><b>"
                + SearchList.escape(person.name())
                + "</b><br><span style='color:"
                + Theme.convertColorToHex(Theme.getSecondaryTextColor())
                + "'>"
                + SearchList.escape(person.part())
                + "</span></html>",
            new Initial(person.name(), color),
            JLabel.LEADING);
    label.setIconTextGap(Theme.GAP_S);
    return label;
  }

  private static JComponent licenceCard(final Component parent) {
    final JPanel card = card("Licence");
    card.add(
        text(
            "Free software under the <b>GNU General Public License, version 3</b>. It brings"
                + " RSyntaxTextArea along (BSD 3-Clause licence); TripleA's own parts come with"
                + " the TripleA it runs with. Country borders and seas: Natural Earth, public domain;"
                + " the world in a year of history: historical-basemaps, GPL 3."
                + " The drawing tools' icons: Lucide, ISC licence.",
            WIDTH - 2 * Theme.GAP_L));
    card.add(
        links(
            parent,
            "GPL 3 licence", PROJECT + "/blob/main/LICENSE",
            "RSyntaxTextArea", "https://github.com/bobbylight/RSyntaxTextArea",
            "Natural Earth", "https://www.naturalearthdata.com",
            "historical-basemaps", "https://github.com/aourednik/historical-basemaps",
            "Lucide", "https://lucide.dev"));
    return card;
  }

  /** The lines "part: name" of the text; blank lines and those starting with # left out. */
  static List<Person> people(final String text) {
    return text.lines()
        .map(String::strip)
        .filter(line -> !line.isEmpty() && !line.startsWith("#") && line.contains(":"))
        .map(line -> line.split(":", 2))
        .map(parts -> new Person(parts[0].strip(), parts[1].strip()))
        .toList();
  }

  private static String peopleText() {
    try (InputStream in = About.class.getResourceAsStream("people.txt")) {
      return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static JPanel column() {
    final JPanel column = new JPanel();
    column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
    column.setOpaque(false);
    column.setAlignmentX(Component.LEFT_ALIGNMENT);
    return column;
  }

  /** A rounded panel a shade off the dialog's ground, with its heading. */
  private static JPanel card(final String title) {
    final JPanel card =
        new JPanel() {
          @Override
          protected void paintComponent(final Graphics g) {
            final Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Theme.getCardColor());
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
            g2.setColor(Theme.getSeparatorColor());
            g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, ARC, ARC);
            g2.dispose();
          }
        };
    card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
    card.setOpaque(false);
    card.setAlignmentX(Component.LEFT_ALIGNMENT);
    card.setBorder(
        BorderFactory.createEmptyBorder(Theme.GAP_M, Theme.GAP_L, Theme.GAP_M, Theme.GAP_L));
    card.add(Theme.newSectionLabel(title));
    card.add(Box.createVerticalStrut(Theme.GAP_S));
    return card;
  }

  private static JLabel text(final String html, final int width) {
    final JLabel label =
        new JLabel("<html><div style='width:" + Theme.htmlWidth(width) + "'>" + html + "</div>");
    label.setAlignmentX(Component.LEFT_ALIGNMENT);
    return label;
  }

  private static JLabel secondary(final String html) {
    final JLabel label = text(html, WIDTH - 2 * Theme.GAP_L);
    label.setForeground(Theme.getSecondaryTextColor());
    return label;
  }

  // pairs of link text and address
  private static JComponent links(final Component parent, final String... textsAndUrls) {
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
    row.setOpaque(false);
    row.setAlignmentX(Component.LEFT_ALIGNMENT);
    for (int i = 0; i < textsAndUrls.length; i += 2) {
      final String url = textsAndUrls[i + 1];
      final JButton open = new JButton(textsAndUrls[i] + " ›");
      Theme.setTertiaryButtonStyle(open);
      open.setToolTipText(url);
      open.addActionListener(e -> OpenFileUtility.openUrl(parent, url));
      row.add(open);
    }
    return row;
  }

  /** A person's first letter in white on a colored circle. */
  private record Initial(String name, Color color) implements Icon {
    private static final int SIZE = 32;

    @Override
    public void paintIcon(final Component c, final Graphics g, final int x, final int y) {
      final Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g2.setColor(color);
      g2.fillOval(x, y, SIZE, SIZE);
      final String letter = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
      g2.setFont(c.getFont().deriveFont(Font.BOLD, 15f));
      final FontMetrics metrics = g2.getFontMetrics();
      g2.setColor(Color.WHITE);
      g2.drawString(
          letter,
          x + (SIZE - metrics.stringWidth(letter)) / 2,
          y + (SIZE - metrics.getHeight()) / 2 + metrics.getAscent());
      g2.dispose();
    }

    @Override
    public int getIconWidth() {
      return SIZE;
    }

    @Override
    public int getIconHeight() {
      return SIZE;
    }
  }
}
