package eddies.mapeditor;

import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatDarkLaf;
import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.FlatLightLaf;
import com.formdev.flatlaf.util.UIScale;
import eddies.mapeditor.MakerIcon.Glyph;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.LayoutManager;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.io.Serial;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;
import javax.swing.SwingConstants;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.UIResource;
import lombok.experimental.UtilityClass;

/**
 * The editor's styles on top of the FlatLaf theme TripleA sets up: its colors (in
 * {@code theme/<theme class>.properties}, eg {@code Editor.danger}), the button kinds, titles and
 * section headings, defined here so they look the same with any TripleA version.
 */
@UtilityClass
class Theme {
  static final int GAP_XS = 4;
  static final int GAP_S = 8;
  static final int GAP_M = 12;
  static final int GAP_L = 16;
  static final int GAP_XL = 24;
  static final int GAP_XXL = 32;
  // the map's toolbar: its buttons' height and their icons' size
  static final int MAP_TOOL = 32;
  static final int MAP_TOOL_ICON = 18;
  // Draw's tools, a step higher: bigger to hit
  static final int DRAW_TOOL = 36;
  private static final String MAP_TOOL_KEY = "Editor.mapTool";
  private static final String MAP_TOOL_NAME_KEY = "Editor.mapToolName";
  private static final String MAP_TOOL_GLYPH_KEY = "Editor.mapToolGlyph";
  private static final String MAP_TOOL_KEEPS_GLYPH_KEY = "Editor.mapToolKeepsGlyph";
  private static final String STEP_COLOR_KEY = "Editor.stepColor";

  // FlatLaf reads <theme class>.properties from here on top of its own, eg FlatDarkLaf.properties
  private static final String THEME_PACKAGE = "eddies.mapeditor.theme";

  /** The editor's colors in the FlatLaf themes; call it before the look and feel is set up. */
  static void install() {
    FlatLaf.registerCustomDefaultsSource(THEME_PACKAGE, Theme.class.getClassLoader());
  }

  /**
   * FlatLaf, light or dark like the look TripleA set up, when that is another look, eg Nimbus:
   * the editor's sizes and styles are made for FlatLaf, and other looks cut its buttons to "...".
   * Call it on the Swing thread after TripleA's look is set up.
   */
  static void useFlatLaf() {
    if (UIManager.getLookAndFeel() instanceof FlatLaf) {
      return;
    }
    final Color background =
        Optional.ofNullable(UIManager.getColor("Panel.background")).orElse(Color.WHITE);
    final boolean dark =
        (background.getRed() + background.getGreen() + background.getBlue()) / 3 < 128;
    if (dark) {
      FlatDarkLaf.setup();
    } else {
      FlatLightLaf.setup();
    }
  }

  /** Undoes {@link #install()}, for tests that set up a look and feel. */
  static void uninstall() {
    FlatLaf.unregisterCustomDefaultsSource(THEME_PACKAGE, Theme.class.getClassLoader());
  }

  /** Text that says less, eg a hint below a title. */
  static Color getSecondaryTextColor() {
    return themeColor("Editor.secondaryText", themeColor("Label.disabledForeground"));
  }

  /** An example in an empty field, lighter than secondary text, so it does not read as typed. */
  static Color getPlaceholderColor() {
    return themeColor("TextField.placeholderForeground", getSecondaryTextColor());
  }

  /** Secondary text on a selected row. */
  static Color getSelectionSecondaryTextColor() {
    return themeColor("Editor.selectionSecondaryText", getSecondaryTextColor());
  }

  static Color getAccentColor() {
    return themeColor("Component.accentColor");
  }

  /** Links and tertiary buttons: the accent, lighter on a dark theme, so it reads as text. */
  static Color getAccentTextColor() {
    return themeColor("Editor.accentText", getAccentColor());
  }

  /** A card's ground, a shade off a dialog's, eg About's. */
  static Color getCardColor() {
    return themeColor("TextField.background", Color.WHITE);
  }

  static Color getSeparatorColor() {
    return themeColor("Separator.foreground");
  }

  /** A selected row, also while the focus is elsewhere. */
  static Color getSelectionColor() {
    return themeColor("List.selectionBackground");
  }

  /** A row under the mouse. */
  static Color getHoverColor() {
    return themeColor("Editor.hover", new Color(0xF5F5F5));
  }

  static Color getSuccessColor() {
    return themeColor("Editor.success", new Color(0x1A7F37));
  }

  static Color getWarningColor() {
    return themeColor("Editor.warning", new Color(0x9A6700));
  }

  static Color getDangerColor() {
    return themeColor("Editor.danger", new Color(0xCF222E));
  }

  static Color getWarningBackground() {
    return themeColor("Editor.warningBackground", new Color(0xFFF8E5));
  }

  static Color getDangerBackground() {
    return themeColor("Editor.dangerBackground", new Color(0xFBEDEE));
  }

  static Color getToastBackground() {
    return themeColor("Editor.toastBackground", new Color(0x1F2328));
  }

  /** A chosen view or mode's text and glyph in the map's toolbar, on Editor.mapToolSelected. */
  static Color getMapToolSelectedTextColor() {
    return themeColor("Editor.mapToolSelectedText", new Color(0x174EA6));
  }

  /** The chosen tool's text and glyph: the step's color for one made by {@link #newStepTool}. */
  static Color mapToolSelectedTextColor(final Component tool) {
    return tool instanceof JComponent c && c.getClientProperty(STEP_COLOR_KEY) instanceof Color step
        ? step
        : getMapToolSelectedTextColor();
  }

  /** Whether the look that is on is a dark one. */
  static boolean isDark() {
    return FlatLaf.isLafDark();
  }

  /** The ground the map's sheet lies on while it is drawn: a neutral grey, so its edge is clear. */
  static Color getMapGroundColor() {
    return isDark() ? new Color(0x17181A) : new Color(0xE9EBEF);
  }

  /** A soft shadow around and a little below the area, eg under a card that floats over the map. */
  static void paintShadow(final Graphics2D g, final Rectangle around, final int arc) {
    final Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    // rings that grow add up to a blur, darkest right under the area
    g2.setColor(new Color(16, 24, 40, isDark() ? 8 : 3));
    for (int grown = SHADOW; grown >= 1; grown--) {
      g2.fillRoundRect(
          around.x - grown,
          around.y - grown + 4,
          around.width + 2 * grown,
          around.height + 2 * grown,
          arc + 2 * grown,
          arc + 2 * grown);
    }
    g2.dispose();
  }

  // how far a shadow reaches
  static final int SHADOW = 10;

  /** A card's body: its color with the thin line around it, rounded. */
  static void paintCard(final Graphics2D g, final Rectangle body, final int arc) {
    final Graphics2D g2 = (Graphics2D) g.create();
    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g2.setColor(getCardColor());
    g2.fillRoundRect(body.x, body.y, body.width, body.height, arc, arc);
    g2.setColor(getSeparatorColor());
    g2.drawRoundRect(body.x, body.y, body.width - 1, body.height - 1, arc, arc);
    g2.dispose();
  }

  /** The base with so much of the other mixed in, from 0 to 1, eg a toolbar tinted for a mode. */
  static Color mix(final Color base, final Color other, final double share) {
    return new Color(
        (int) Math.round(base.getRed() + (other.getRed() - base.getRed()) * share),
        (int) Math.round(base.getGreen() + (other.getGreen() - base.getGreen()) * share),
        (int) Math.round(base.getBlue() + (other.getBlue() - base.getBlue()) * share));
  }

  /** How well two colors read on each other: WCAG's contrast ratio, from 1 to 21. */
  static double contrast(final Color one, final Color other) {
    final double lighter = Math.max(luminance(one), luminance(other));
    final double darker = Math.min(luminance(one), luminance(other));
    return (lighter + 0.05) / (darker + 0.05);
  }

  private static double luminance(final Color color) {
    return 0.2126 * linear(color.getRed())
        + 0.7152 * linear(color.getGreen())
        + 0.0722 * linear(color.getBlue());
  }

  private static double linear(final int channel) {
    final double share = channel / 255.0;
    return share <= 0.03928 ? share / 12.92 : Math.pow((share + 0.055) / 1.055, 2.4);
  }

  /**
   * The text color that reads on the ground at 4.5:1 or better, eg a badge's words: the editor's
   * near black, else white, else black, which reads wherever white does not.
   */
  static Color textOn(final Color ground) {
    return Stream.of(new Color(0x1F2328), Color.WHITE)
        .filter(text -> contrast(text, ground) >= 4.5)
        .findFirst()
        .orElse(Color.BLACK);
  }

  static Color getToastTextColor() {
    return themeColor("Editor.toastText", Color.WHITE);
  }

  /**
   * The 1 px outline of a color swatch: light around a dark color, dark around a light one, so a
   * near-black nation shows on the dark theme and a near-white one on the light theme.
   */
  static Color getSwatchOutlineColor(final Color fill) {
    final double luminance =
        (0.299 * fill.getRed() + 0.587 * fill.getGreen() + 0.114 * fill.getBlue()) / 255;
    return luminance < 0.5 ? new Color(0xB0B0B0) : new Color(0x505050);
  }

  private static Color themeColor(final String key) {
    return themeColor(key, Color.GRAY);
  }

  // a ColorUIResource, so a theme change gives the component the new theme's color; the fallback,
  // as TripleA may run with a look and feel that is not FlatLaf and lacks the key
  private static Color themeColor(final String key, final Color fallback) {
    return new ColorUIResource(Optional.ofNullable(UIManager.getColor(key)).orElse(fallback));
  }

  /** A screen's title. */
  static JLabel newTitle(final String text) {
    final JLabel label = new JLabel(text);
    label.putClientProperty(FlatClientProperties.STYLE_CLASS, "h2");
    return label;
  }

  /** A small line that says less, eg below a title. */
  static JLabel newSecondaryLabel(final String text) {
    final JLabel label = new JLabel(text);
    label.putClientProperty(FlatClientProperties.STYLE_CLASS, "small");
    label.setForeground(getSecondaryTextColor());
    return label;
  }

  /** A section's heading, as written. */
  static JLabel newSectionLabel(final String text) {
    final JLabel label = new JLabel(text);
    label.putClientProperty(FlatClientProperties.STYLE_CLASS, "semibold");
    return label;
  }

  /** How far a step or a check is: each with its own mark, so it never shows by color alone. */
  enum Status {
    DONE("✓", "Editor.success"),
    TODO("○", "Editor.secondaryText"),
    PROBLEM("!", "Editor.danger"),
    WARNING("!", "Editor.warning");

    private final String mark;
    // the theme key of color(), for FlatLaf styles
    private final String key;

    Status(final String mark, final String key) {
      this.mark = mark;
      this.key = key;
    }

    String mark() {
      return mark;
    }

    Color color() {
      return switch (this) {
        case DONE -> getSuccessColor();
        case TODO -> getSecondaryTextColor();
        case PROBLEM -> getDangerColor();
        case WARNING -> getWarningColor();
      };
    }
  }

  /** The status's mark and the words, in the status's color. */
  static JLabel newStatusLabel(final Status status, final String text) {
    final JLabel label = new JLabel(status.mark() + " " + text);
    label.setForeground(status.color());
    return label;
  }

  // filled in the accent with white text, not FlatLaf's default button: the light themes only
  // outline that one
  private static final String PRIMARY_STYLE =
      "background: $Component.accentColor;"
          + " foreground: #FFFFFF;"
          + " hoverBackground: darken($Component.accentColor,5%);"
          + " pressedBackground: darken($Component.accentColor,10%);"
          + " focusedBackground: $Component.accentColor;"
          + " borderColor: $Component.accentColor;"
          + " hoverBorderColor: darken($Component.accentColor,5%);"
          + " focusedBorderColor: $Component.accentColor;"
          + " font: $semibold.font";

  /** The main action of a screen: filled in the accent, white semibold text, also when focused. */
  static void setPrimaryButtonStyle(final AbstractButton button) {
    button.putClientProperty(FlatClientProperties.STYLE, PRIMARY_STYLE);
  }

  /** Whether the button has the primary style, eg for a screen's one main action. */
  static boolean isPrimary(final AbstractButton button) {
    return PRIMARY_STYLE.equals(button.getClientProperty(FlatClientProperties.STYLE));
  }

  /** Any other action with a frame: the theme's button, never narrower than 72 px. */
  static void setSecondaryButtonStyle(final AbstractButton button) {
    button.putClientProperty(FlatClientProperties.STYLE, "minimumWidth: 72");
  }

  // the header's buttons, File, Undo, Redo, Check, Save, Play and Done: one height
  static final int HEADER_BUTTON = 30;

  /**
   * A button of the window's header: bordered, {@value #HEADER_BUTTON} px high whatever it
   * holds, a word, a glyph or both, so the row reads as one, in drawing mode as outside it.
   */
  static void setHeaderButtonStyle(final AbstractButton button) {
    button.putClientProperty(FlatClientProperties.MINIMUM_HEIGHT, HEADER_BUTTON);
    final Dimension size = button.getPreferredSize();
    if (button.isPreferredSizeSet()) {
      // a glyph alone: a square of the row's height
      button.setPreferredSize(
          new Dimension(
              Math.max(size.width, UIScale.scale(HEADER_BUTTON)), UIScale.scale(HEADER_BUTTON)));
    }
  }

  /**
   * One of a few choices shown as equal buttons side by side, eg a base map's borders and area:
   * the chosen one on the map tools' selection color with an accent line around it, in light and
   * dark alike.
   */
  static void setChoiceStyle(final AbstractButton button) {
    button.putClientProperty(
        FlatClientProperties.STYLE,
        "selectedBackground: $Editor.mapToolSelected;"
            + " selectedForeground: $Editor.mapToolSelectedText;"
            + " selectedBorderColor: $Component.accentColor;"
            + " hoverSelectedBorderColor: $Component.accentColor;"
            + " focusedSelectedBorderColor: $Component.accentColor;"
            + " margin: 2,10,2,10");
  }

  /** A small action in a row or list, eg Show or Rename: text in the accent color. */
  static void setTertiaryButtonStyle(final AbstractButton button) {
    setBorderlessButtonStyle(button);
    button.putClientProperty(
        FlatClientProperties.STYLE, "foreground: $Editor.accentText; margin: 2,4,2,4");
  }

  /** An action that removes, outside dialogs: text in the danger color. */
  static void setDestructiveButtonStyle(final AbstractButton button) {
    setBorderlessButtonStyle(button);
    button.putClientProperty(FlatClientProperties.STYLE, "foreground: $Editor.danger");
  }

  /**
   * A dialog's verb that removes: filled in the danger color, its own one, as the dark theme's
   * danger text color is too light under white text.
   */
  static void setDangerButtonStyle(final AbstractButton button) {
    button.putClientProperty(
        FlatClientProperties.STYLE,
        "background: $Editor.dangerButton;"
            + " foreground: #FFFFFF;"
            + " hoverBackground: $Editor.dangerButton;"
            + " pressedBackground: $Editor.dangerButton;"
            + " focusedBackground: $Editor.dangerButton;"
            + " borderColor: $Editor.dangerButton;"
            + " font: $semibold.font");
  }

  /** A rounded button that shows a status, eg the header's problems. */
  static void setPillStyle(final AbstractButton button, final Status status) {
    final String background =
        switch (status) {
          case PROBLEM -> " background: $Editor.dangerBackground;";
          case WARNING -> " background: $Editor.warningBackground;";
          case DONE, TODO -> "";
        };
    button.putClientProperty(
        FlatClientProperties.STYLE,
        "arc: 999; margin: 2,10,2,10;" + background + " foreground: $" + status.key);
  }

  /** A button like a link; a click does not focus it, so no focus ring shows unless Tab does. */
  static void setBorderlessButtonStyle(final AbstractButton button) {
    button.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_BORDERLESS);
    button.setRequestFocusEnabled(false);
  }

  /** A 28 px button with a glyph; the tool tip says what it does, also to screen readers. */
  static JButton newIconButton(final Glyph glyph, final String toolTip, final Runnable action) {
    return newIconButton(MakerIcon.small(glyph), "", toolTip, action);
  }

  /** A 28 px button with a symbol, eg "+" or "×"; the tool tip says what it does. */
  static JButton newIconButton(final String symbol, final String toolTip, final Runnable action) {
    return newIconButton(null, symbol, toolTip, action);
  }

  private static JButton newIconButton(
      final Icon icon, final String symbol, final String toolTip, final Runnable action) {
    final JButton button = new JButton(symbol, icon);
    button.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    // a symbol in the secondary text color, as quiet as a glyph; a style outlives a theme change
    button.putClientProperty(FlatClientProperties.STYLE, "foreground: $Editor.secondaryText");
    button.setPreferredSize(new Dimension(UIScale.scale(28), UIScale.scale(28)));
    button.setToolTipText(toolTip);
    button.getAccessibleContext().setAccessibleName(toolTip);
    button.addActionListener(e -> action.run());
    return button;
  }

  /**
   * A button or toggle in the map's toolbar, {@value #MAP_TOOL} px high; a chosen toggle's text and
   * glyph in their own color on a stronger selection, so the mode or view on shows at a glance.
   */
  static void setMapToolStyle(final AbstractButton button) {
    button.putClientProperty(
        FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
    button.putClientProperty(
        FlatClientProperties.STYLE,
        "toolbar.selectedBackground: $Editor.mapToolSelected;"
            + " toolbar.selectedForeground: $Editor.mapToolSelectedText");
    button.putClientProperty(MAP_TOOL_KEY, Boolean.TRUE);
    fitMapTool(button);
  }

  /**
   * Like {@link #setMapToolStyle} for a tool shown by its name, which short of room the map's
   * toolbar shows as this glyph; the name stays its accessible name.
   */
  static void setNamedMapToolStyle(final AbstractButton button, final Glyph glyph) {
    button.putClientProperty(MAP_TOOL_GLYPH_KEY, new MakerIcon(glyph, MAP_TOOL_ICON));
    button.putClientProperty(MAP_TOOL_NAME_KEY, button.getText());
    button.getAccessibleContext().setAccessibleName(button.getText());
    setMapToolStyle(button);
  }

  /**
   * Like {@link #setNamedMapToolStyle} for a tool that shows its glyph beside its name too, eg
   * Paint ▾, so it stands apart from Select before it.
   */
  static void setGlyphAndNameMapToolStyle(final AbstractButton button, final Glyph glyph) {
    button.putClientProperty(MAP_TOOL_KEEPS_GLYPH_KEY, Boolean.TRUE);
    button.setIcon(new MakerIcon(glyph, MAP_TOOL_ICON));
    setNamedMapToolStyle(button, glyph);
  }

  /**
   * A tool of Draw's row, by glyph and name ({@link #setGlyphAndNameMapToolStyle}),
   * {@value #DRAW_TOOL} px high. Chosen, it stays on the toolbar's own ground with a line around
   * it and its name and glyph in the step's color ({@link #setStepColor}), and a soft shadow
   * below: set off, without a filled block.
   */
  static JToggleButton newStepTool(final String name, final Glyph glyph) {
    final JToggleButton tool = new StepTool(name);
    tool.setIconTextGap(6);
    // narrow, so ten of them keep their names beside the step's heading at 1280 px
    tool.setMargin(new Insets(0, 5, 0, 5));
    // read by fitMapTool, which the next line runs
    tool.putClientProperty(STEP_COLOR_KEY, getAccentColor());
    setGlyphAndNameMapToolStyle(tool, glyph);
    setStepColor(tool, getAccentColor());
    return tool;
  }

  /**
   * What stands before a tool's controls above the map: a badge, the title and under it in grey
   * what is done there now, eg "② Territories" over "draw borders", then a thin line.
   */
  static JComponent newToolHeading(final JLabel badge, final JLabel title, final JLabel does) {
    title.putClientProperty(FlatClientProperties.STYLE, "font: +2 $semibold.font");
    final JPanel words = new JPanel();
    words.setLayout(new BoxLayout(words, BoxLayout.Y_AXIS));
    words.setOpaque(false);
    words.add(title);
    words.add(does);
    final JPanel line = new JPanel();
    line.setBackground(getSeparatorColor());
    final Dimension thin = new Dimension(1, UIScale.scale(28));
    line.setPreferredSize(thin);
    line.setMinimumSize(thin);
    line.setMaximumSize(thin);
    final JPanel heading = new JPanel();
    heading.setLayout(new BoxLayout(heading, BoxLayout.X_AXIS));
    heading.setOpaque(false);
    heading.add(badge);
    heading.add(Box.createHorizontalStrut(GAP_S));
    heading.add(words);
    heading.add(Box.createHorizontalStrut(GAP_S));
    heading.add(line);
    heading.add(Box.createHorizontalStrut(GAP_S));
    return heading;
  }

  /** The color of the step a tool made by {@link #newStepTool} is a tool of, eg brick. */
  static void setStepColor(final AbstractButton tool, final Color color) {
    final String style =
        "arc: 8; toolbar.selectedBackground: $TextField.background; toolbar.selectedForeground: "
            + convertColorToHex(color);
    if (!style.equals(tool.getClientProperty(FlatClientProperties.STYLE))) {
      tool.putClientProperty(STEP_COLOR_KEY, color);
      tool.putClientProperty(FlatClientProperties.STYLE, style);
      tool.repaint();
    }
  }

  private static boolean isStepTool(final Component tool) {
    return tool instanceof JComponent c && c.getClientProperty(STEP_COLOR_KEY) != null;
  }

  /** A toggle that paints the chosen step tool's line and shadow over the look's own drawing. */
  private static final class StepTool extends JToggleButton {
    @Serial private static final long serialVersionUID = 1L;

    StepTool(final String name) {
      super(name);
    }

    @Override
    protected void paintComponent(final Graphics g) {
      super.paintComponent(g);
      if (!isSelected() || !(getClientProperty(STEP_COLOR_KEY) instanceof Color step)) {
        return;
      }
      final Graphics2D g2 = (Graphics2D) g.create();
      g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      final int arc = UIScale.scale(8);
      final float width = getWidth() - 1f;
      final float height = getHeight() - 3f;
      // the shadow: two faint lines under the body
      g2.setColor(new Color(16, 24, 40, isDark() ? 60 : 26));
      g2.draw(new RoundRectangle2D.Float(0.5f, 1.5f, width, height, arc, arc));
      g2.setColor(new Color(16, 24, 40, isDark() ? 30 : 12));
      g2.draw(new RoundRectangle2D.Float(0.5f, 2.5f, width, height, arc, arc));
      g2.setColor(getCardColor());
      g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width, height, arc, arc));
      g2.setColor(step);
      g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, width, height, arc, arc));
      g2.dispose();
    }
  }

  /**
   * A card in a panel: the card's color, a thin line around it, rounded; tiles, lists and what
   * belongs together stand in one.
   */
  static JPanel newCard(final LayoutManager layout) {
    final JPanel card =
        new JPanel(layout) {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          protected void paintComponent(final Graphics g) {
            paintCard((Graphics2D) g, new Rectangle(getSize()), UIScale.scale(CARD_ARC));
          }
        };
    card.setOpaque(false);
    card.setBorder(BorderFactory.createEmptyBorder(GAP_S, GAP_M, GAP_S, GAP_M));
    return card;
  }

  private static final int CARD_ARC = 10;

  /**
   * A tile: a card that is one button, its title in bold and below it a grey line that says what
   * it brings.
   */
  static JButton newTile(final String title, final String line) {
    final JButton tile =
        new JButton(
            "<html><b>"
                + SearchList.escape(title)
                + "</b><br><font color='"
                + convertColorToHex(getSecondaryTextColor())
                + "'>"
                + SearchList.escape(line)
                + "</font></html>");
    tile.putClientProperty(
        FlatClientProperties.STYLE,
        "arc: "
            + CARD_ARC
            + "; background: $TextField.background; borderColor: $Separator.foreground;"
            + " margin: 8,12,8,12");
    tile.setHorizontalAlignment(JButton.LEFT);
    tile.getAccessibleContext().setAccessibleName(title);
    tile.setToolTipText(line);
    return tile;
  }

  /**
   * A panel's body text a size up, Draw's: every label, button and field in it that has the
   * look's own font. What is styled apart keeps its size: secondary lines, headings, titles.
   */
  static void setBodyFont(final Container panel) {
    for (final Component each : panel.getComponents()) {
      if (each instanceof JComponent part
          && part.getFont() instanceof UIResource
          && part.getClientProperty(FlatClientProperties.STYLE_CLASS) == null
          && !String.valueOf(part.getClientProperty(FlatClientProperties.STYLE))
              .contains("font")) {
        part.setFont(part.getFont().deriveFont(part.getFont().getSize2D() + 1));
      }
      if (each instanceof Container inner) {
        setBodyFont(inner);
      }
    }
  }

  /**
   * A quiet chip that says a state beside a title, eg "Drawing": the accent's words on a little
   * of the accent, rounded.
   */
  static JLabel newChip(final String text) {
    final JLabel chip =
        new JLabel(text) {
          @Serial private static final long serialVersionUID = 1L;

          @Override
          protected void paintComponent(final Graphics g) {
            final Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(mix(getCardColor(), getAccentColor(), isDark() ? 0.3 : 0.12));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
            g2.dispose();
            super.paintComponent(g);
          }
        };
    chip.putClientProperty(
        FlatClientProperties.STYLE, "font: $semibold.font; foreground: $Editor.accentText");
    chip.setBorder(BorderFactory.createEmptyBorder(3, 10, 3, 10));
    return chip;
  }

  /**
   * A section's heading in a panel: small capitals in grey, eg "QUICK WAYS TO DIVIDE"; to screen
   * readers the words as given.
   */
  static JLabel newCapsLabel(final String text) {
    // shown in capitals, kept as written: what reads its text, eg a "?" beside it, a screen
    // reader or a search, gets the words as they are
    final JLabel label =
        new JLabel(text) {
          @Serial private static final long serialVersionUID = 1L;
          private boolean showing;

          @Override
          public String getText() {
            final String written = super.getText();
            return showing && written != null ? written.toUpperCase(Locale.ENGLISH) : written;
          }

          @Override
          protected void paintComponent(final Graphics g) {
            showing = true;
            try {
              super.paintComponent(g);
            } finally {
              showing = false;
            }
          }

          @Override
          public Dimension getPreferredSize() {
            showing = true;
            try {
              return super.getPreferredSize();
            } finally {
              showing = false;
            }
          }

          // as wide as its capitals for every layout, eg a box's, which asks for the most
          @Override
          public Dimension getMaximumSize() {
            return isMaximumSizeSet() ? super.getMaximumSize() : getPreferredSize();
          }

          @Override
          public Dimension getMinimumSize() {
            return isMinimumSizeSet() ? super.getMinimumSize() : getPreferredSize();
          }
        };
    label.putClientProperty(FlatClientProperties.STYLE, "font: -1 $semibold.font");
    label.setForeground(getSecondaryTextColor());
    return label;
  }

  /**
   * Shows a tool made with {@link #setNamedMapToolStyle} with the icon beside its name, eg the
   * texture a brush paints, and alone short of room; without one as made, with the glyph.
   */
  static void setMapToolIcon(
      final AbstractButton button, final Optional<Icon> icon, final Glyph glyph) {
    button.putClientProperty(
        MAP_TOOL_GLYPH_KEY, icon.orElseGet(() -> new MakerIcon(glyph, MAP_TOOL_ICON)));
    button.putClientProperty(MAP_TOOL_KEEPS_GLYPH_KEY, icon.isPresent() ? Boolean.TRUE : null);
    final boolean byName = mapToolName(button).filter(button.getText()::equals).isPresent();
    button.setIcon(byName ? icon.orElse(null) : mapToolGlyph(button).orElseThrow());
    fitMapTool(button);
    button.revalidate();
  }

  /** A tool made with {@link #setNamedMapToolStyle} by another name, eg the texture it paints. */
  static void renameMapTool(final AbstractButton button, final String name) {
    final boolean byName = mapToolName(button).filter(button.getText()::equals).isPresent();
    button.putClientProperty(MAP_TOOL_NAME_KEY, name);
    if (byName) {
      button.setText(name);
      fitMapTool(button);
    }
    button.revalidate();
  }

  /** Whether the tool was made with {@link #setGlyphAndNameMapToolStyle}. */
  static boolean mapToolKeepsGlyph(final AbstractButton button) {
    return button.getClientProperty(MAP_TOOL_KEEPS_GLYPH_KEY) != null;
  }

  static boolean isMapTool(final Component component) {
    return component instanceof JComponent c && c.getClientProperty(MAP_TOOL_KEY) != null;
  }

  /** The name of a tool made with {@link #setNamedMapToolStyle}. */
  static Optional<String> mapToolName(final AbstractButton button) {
    return Optional.ofNullable(button.getClientProperty(MAP_TOOL_NAME_KEY)).map(String.class::cast);
  }

  /** The glyph of a tool made with {@link #setNamedMapToolStyle}, shown instead of its name. */
  static Optional<Icon> mapToolGlyph(final AbstractButton button) {
    return Optional.ofNullable(button.getClientProperty(MAP_TOOL_GLYPH_KEY)).map(Icon.class::cast);
  }

  /**
   * Sizes a map toolbar's button to its text: {@value #MAP_TOOL} px high, one of Draw's
   * {@value #DRAW_TOOL}, at least square.
   */
  static void fitMapTool(final AbstractButton button) {
    button.setPreferredSize(null);
    final int size = mapToolSize(button);
    button.setPreferredSize(new Dimension(Math.max(button.getPreferredSize().width, size), size));
  }

  private static int mapToolSize(final AbstractButton button) {
    return UIScale.scale(isStepTool(button) ? DRAW_TOOL : MAP_TOOL);
  }

  /**
   * How wide {@link #fitMapTool} makes the button with this icon and text, measured without
   * changing it, as the look lays out a button: its insets around icon, gap and text.
   */
  static int mapToolWidth(
      final AbstractButton button, final Optional<Icon> icon, final String text) {
    final Insets insets = button.getInsets();
    final int iconWidth = icon.map(Icon::getIconWidth).orElse(0);
    final int textWidth =
        text.isEmpty() ? 0 : button.getFontMetrics(button.getFont()).stringWidth(text);
    final int gap = icon.isPresent() && !text.isEmpty() ? button.getIconTextGap() : 0;
    return Math.max(insets.left + insets.right + iconWidth + gap + textWidth, mapToolSize(button));
  }

  /**
   * The one fold row of the editor: "▸ label" closed, "▾ label" open, eg "▸ More options (4)";
   * its text starts at the left.
   */
  static JButton newFoldButton() {
    final JButton fold = new JButton();
    setBorderlessButtonStyle(fold);
    fold.setHorizontalAlignment(SwingConstants.LEADING);
    return fold;
  }

  /** Shows the fold row as open or closed, also to screen readers. */
  static void showFold(final AbstractButton fold, final String label, final boolean open) {
    fold.setText((open ? "▾ " : "▸ ") + label);
    fold.getAccessibleContext().setAccessibleName(label + (open ? ", expanded" : ", collapsed"));
  }

  /** "Title (n)", and "· k set" behind it when some of the n differ from their default. */
  static String foldLabel(final String title, final int count, final int set) {
    return title + " (" + count + ")" + (set > 0 ? " · " + set + " set" : "");
  }

  /** "+ label", eg at the end of a list's header; the label ends with "…" when a dialog follows. */
  static JButton newAddButton(final String label, final String toolTip, final Runnable action) {
    final JButton button = new JButton("+ " + label);
    button.putClientProperty(FlatClientProperties.STYLE, "margin: 2,8,2,8");
    button.setToolTipText(toolTip);
    button.addActionListener(e -> action.run());
    return button;
  }

  /** A raised, rounded area that groups what belongs together. */
  static void setCardStyle(final JComponent panel) {
    panel.putClientProperty(
        FlatClientProperties.STYLE, "arc: " + CARD_ARC + "; background: $TextField.background");
  }

  /** The line above a window's buttons. */
  static Border newFooterBorder() {
    return BorderFactory.createCompoundBorder(
        BorderFactory.createMatteBorder(1, 0, 0, 0, getSeparatorColor()),
        BorderFactory.createEmptyBorder(GAP_M, GAP_L, GAP_M, GAP_L));
  }

  /**
   * The CSS width for {@code px} screen pixels in a Swing HTML text, eg {@code "246px"} for 320:
   * Swing's CSS draws a px 1.3 times as wide.
   */
  static String htmlWidth(final int px) {
    return Math.round(UIScale.scale(px) / 1.3f) + "px";
  }

  static String convertColorToHex(final Color color) {
    return "#" + Integer.toHexString(color.getRGB()).substring(2);
  }
}
