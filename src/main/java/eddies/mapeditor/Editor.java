package eddies.mapeditor;

import javax.swing.JComponent;
import eddies.mapeditor.MakerIcon.Glyph;

/**
 * One tool of the map maker, chosen in the sidebar: a title, what it does (its "?") and its page;
 * a tool that works on the map has it beside its page, the others take the whole room.
 */
interface Editor {
  String title();

  /** What the tool does, shown by its "?" and as its icon's tool tip. */
  String hint();

  /**
   * The map's files the tool reads and writes, the first line of its "?"; empty for a tool that
   * changes none itself.
   */
  default String files() {
    return "the game file (games/*.xml)";
  }

  /** The tool's icon in the sidebar. */
  Glyph glyph();

  /** The tool's lists and settings. */
  JComponent page();

  /**
   * Whether its page stands under its title, "?" and first-visit line; not Draw's, whose step
   * above the map says where one is.
   */
  default boolean hasTitle() {
    return true;
  }

  /** Whether the tool works on the map, so the map shows beside its panel. */
  default boolean usesMap() {
    return false;
  }

  /** Called each time the editor is shown, eg to take the shared map for its clicks. */
  default void showing() {}

  /** Shows the territory, for an editor that has territories. */
  default void show(final String territory) {}

  /** Makes an edit still being typed a step, eg before a save. */
  default void commit() {}
}
