package eddies.mapeditor;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.ExecutionException;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import lombok.extern.slf4j.Slf4j;

/**
 * Resize map: by how much the whole map gets bigger or smaller, with the size that gives, and why
 * not when {@link MapFiles#whyNotResized} refuses it. A map whose units.scale is not 1 is offered
 * the size at which units drawn at their pictures' size fill as much of the map as they do now.
 * A map with territories is asked how many units of which size a territory should hold, and told
 * how many have that room and the size that gives it to most ({@link RoomForUnits}).
 */
@Slf4j
final class ResizeDialog {
  static final String TEXT =
      "Make the whole map bigger or smaller\n"
          + "The picture, the borders and every place are resized with it. Units keep their size, so a"
          + " bigger map gives them more room.\n"
          + "From 25 % to 400 %, each side at least "
          + MapFiles.MIN_RESIZED_SIDE
          + " pixels. A saved map is resized tile by tile, at any size; a picture not saved yet"
          + " is held whole, as big as Java's memory has room for, at least "
          + MapFiles.HELD_PICTURE_FLOOR / 1_000_000
          + " million pixels.";
  private static final int MIN_PERCENT = 25;
  static final int MAX_PERCENT = 400;
  static final int STEP = 5;
  private static final List<Integer> USUAL = List.of(50, 75, 150, 200);
  // the units a territory should hold: map makers plan 9 to 16
  private static final int UNITS = 12;
  private static final int MAX_UNIT_SIDE = 999;
  private static final int MOST_NAMED = 20;
  private static final String COUNTING = "Counting the room…";

  /** What was asked: the factor, eg 1.5 for 150 %, and whether units.scale is set to 1 with it. */
  record Request(double factor, boolean unitsFullSize) {}

  private final MapFiles files;
  private final JPanel content = new JPanel();
  private final List<JButton> usual = new ArrayList<>();
  private final JSpinner percent =
      new JSpinner(new SpinnerNumberModel(150, MIN_PERCENT, MAX_PERCENT, STEP));
  private final JLabel result = new JLabel(" ");
  private final JLabel note = Theme.newSecondaryLabel(" ");
  private final JCheckBox fullSize = new JCheckBox();
  private final JSpinner units = new JSpinner(new SpinnerNumberModel(UNITS, 1, 99, 1));
  private final JSpinner unitWidth;
  private final JSpinner unitHeight;
  private final JPanel roomRow = newRow();
  private final JLabel room = Theme.newSecondaryLabel(COUNTING);
  private final JButton useRoom = new JButton();
  // the size that gives most territories the room, once counted and if one does
  private OptionalInt roomSize = OptionalInt.empty();
  private String roomHelp = "";
  // the room is counted a moment after the last change, not at every step of a spinner
  private final Timer pause = new Timer(300, e -> countRoom());
  // the count asked for last: the answer to an earlier one is not shown
  private int asked;

  ResizeDialog(final MapFiles files) {
    this.files = files;
    content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
    content.setOpaque(false);
    final Dimension size = files.size();
    final Dimension unit = files.unitSize();
    unitWidth = newUnitSide(unit.width, "Unit width in pixels");
    unitHeight = newUnitSide(unit.height, "Unit height in pixels");
    final JPanel choice = newRow();
    for (final int value : USUAL) {
      final JButton button = new JButton(value + " %");
      Theme.setSecondaryButtonStyle(button);
      button.addActionListener(e -> percent.setValue(value));
      button.setEnabled(files.whyNotResized(value / 100.0).isEmpty());
      files.whyNotResized(value / 100.0).ifPresent(button::setToolTipText);
      usual.add(button);
      choice.add(button);
    }
    choice.add(Box.createHorizontalStrut(Theme.GAP_S));
    final JLabel own = new JLabel("or");
    own.setLabelFor(percent);
    choice.add(own);
    percent.setEditor(new JSpinner.NumberEditor(percent, "#"));
    percent.getAccessibleContext().setAccessibleName("Size in percent");
    choice.add(percent);
    choice.add(new JLabel("%"));
    percent.addChangeListener(e -> show());
    final List<JComponent> parts = new ArrayList<>();
    parts.add(Theme.newSecondaryLabel("Now " + size.width + " × " + size.height + " pixels"));
    parts.add(choice);
    parts.add(result);
    parts.add(note);
    if (!files.polygons().isEmpty()) {
      parts.add(newRoomFields());
      parts.add(roomRow);
      countRoom();
    }
    final Optional<Integer> suggested = percentForFullSizeUnits();
    fullSize.setOpaque(false);
    fullSize.setVisible(suggested.isPresent());
    suggested.ifPresent(
        value -> {
          fullSize.setText(
              "Draw units at their pictures' size: units.scale 1 instead of "
                  + files.unitScale()
                  + ". At "
                  + value
                  + " % they take as much of the map as now.");
          fullSize.setToolTipText(
              "The game draws units at units.scale times their pictures; at 1 they are drawn as"
                  + " they are, which looks sharpest");
          fullSize.addActionListener(
              e -> {
                if (fullSize.isSelected()) {
                  percent.setValue(value);
                }
              });
          parts.add(fullSize);
        });
    for (final JComponent part : parts) {
      part.setAlignmentX(Component.LEFT_ALIGNMENT);
      content.add(part);
      content.add(Box.createVerticalStrut(Theme.GAP_S));
    }
    show();
  }

  private static JPanel newRow() {
    final JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, Theme.GAP_S, 0));
    row.setOpaque(false);
    // no gap before the first, so it lines up with the lines around it
    row.setBorder(BorderFactory.createEmptyBorder(0, -Theme.GAP_S, 0, 0));
    return row;
  }

  private static JSpinner newUnitSide(final int pixels, final String name) {
    final JSpinner side =
        new JSpinner(
            new SpinnerNumberModel(Math.clamp(pixels, 1, MAX_UNIT_SIDE), 1, MAX_UNIT_SIDE, 1));
    side.getAccessibleContext().setAccessibleName(name);
    return side;
  }

  /** "Room for [12] units of [48] × [48] px", the size as the game draws the map's units now. */
  private JPanel newRoomFields() {
    final JPanel fields = newRow();
    final JLabel label = new JLabel("Room for");
    label.setLabelFor(units);
    units.getAccessibleContext().setAccessibleName("Units a territory should hold");
    units.setToolTipText("How many units a territory should hold, typically 9 to 16");
    pause.setRepeats(false);
    Theme.setTertiaryButtonStyle(useRoom);
    useRoom.addActionListener(e -> roomSize.ifPresent(percent::setValue));
    fields.add(label);
    fields.add(units);
    fields.add(new JLabel("units of"));
    fields.add(unitWidth);
    fields.add(new JLabel("×"));
    fields.add(unitHeight);
    fields.add(new JLabel("px"));
    for (final JSpinner field : List.of(units, unitWidth, unitHeight)) {
      field.addChangeListener(e -> pause.restart());
    }
    return fields;
  }

  /**
   * Counts the room in the background, as a big map takes a while; the line says so meanwhile,
   * and an answer is shown only if nothing else was asked since.
   */
  private void countRoom() {
    pause.stop();
    final int count = (Integer) units.getValue();
    final Dimension unit =
        new Dimension((Integer) unitWidth.getValue(), (Integer) unitHeight.getValue());
    final int mine = ++asked;
    showRoom(Optional.empty());
    new SwingWorker<RoomForUnits.Answer, Void>() {
      @Override
      protected RoomForUnits.Answer doInBackground() {
        return RoomForUnits.of(files, count, unit);
      }

      @Override
      protected void done() {
        if (mine != asked) {
          return;
        }
        try {
          showRoom(Optional.of(get()));
        } catch (final InterruptedException e) {
          Thread.currentThread().interrupt();
        } catch (final ExecutionException e) {
          log.warn("Could not count the room for units", e);
          room.setText("The room could not be counted.");
        }
      }
    }.execute();
  }

  /** The answer in one line, a button that takes its size, and a "?" naming who has no room. */
  private void showRoom(final Optional<RoomForUnits.Answer> answer) {
    room.setText(answer.map(ResizeDialog::roomLine).orElse(COUNTING));
    roomSize = answer.map(RoomForUnits.Answer::percent).orElse(OptionalInt.empty());
    useRoom.setVisible(roomSize.isPresent());
    roomSize.ifPresent(
        size -> {
          useRoom.setText("Use " + size + " %");
          useRoom.setToolTipText("Sets the size to " + size + " %");
        });
    roomHelp =
        "A territory has room when Places › Lay out unit places finds that many places wholly"
            + " inside it; sea zones count too. Units keep their size, so a bigger map gives"
            + " them more room: at the size named, "
            + RoomForUnits.SHARE
            + " % of the territories have it. The rest are the small ones, whose units overflow."
            + answer.map(ResizeDialog::withoutRoom).orElse("");
    roomRow.removeAll();
    roomRow.add(room);
    roomRow.add(useRoom);
    // made anew, as a bubble's text is set once
    roomRow.add(Help.button("Room for units", roomHelp));
    // as high as with the button, so the lines below stay where they are
    roomRow.add(Box.createVerticalStrut(new JButton("Use").getPreferredSize().height));
    roomRow.revalidate();
    roomRow.repaint();
  }

  private static String roomLine(final RoomForUnits.Answer answer) {
    final int all = answer.territories();
    final int with = all - answer.without().size();
    final String now =
        (with == all ? "All " + all : with + " of " + all)
            + (all == 1 ? " territory has room" : " territories have room");
    if (answer.isEnough()) {
      return now;
    }
    return now
        + " · "
        + (answer.percent().isPresent()
            ? answer.percent().getAsInt() + " % gives "
            : "no size up to " + MAX_PERCENT + " % gives ")
        + RoomForUnits.SHARE
        + " % of them room";
  }

  /** The first territories without room by name, then how many more. */
  private static String withoutRoom(final RoomForUnits.Answer answer) {
    final List<String> without = answer.without();
    if (without.isEmpty()) {
      return "";
    }
    return " Without room now: "
        + String.join(", ", without.subList(0, Math.min(without.size(), MOST_NAMED)))
        + (without.size() > MOST_NAMED ? " and " + (without.size() - MOST_NAMED) + " more." : ".");
  }

  /** Asks by how much; empty when cancelled. */
  static Optional<Request> ask(final Component parent, final MapFiles files) {
    final ResizeDialog dialog = new ResizeDialog(files);
    return Dialogs.ask(parent, "Resize map", TEXT, dialog.content, "Resize map", dialog::isValid)
        ? Optional.of(dialog.request())
        : Optional.empty();
  }

  /** The fields under {@link #TEXT}, which the dialog's pane shows above them. */
  JComponent content() {
    return content;
  }

  void setPercent(final int value) {
    percent.setValue(value);
  }

  double factor() {
    return (Integer) percent.getValue() / 100.0;
  }

  Request request() {
    return new Request(factor(), fullSize.isVisible() && fullSize.isSelected());
  }

  boolean isValid() {
    return factor() != 1 && files.whyNotResized(factor()).isEmpty();
  }

  /** What the dialog says about the size chosen, for tests. */
  String resultText() {
    return result.getText();
  }

  /** The line about the room for units, for tests; "Counting the room…" until it is counted. */
  String roomText() {
    return room.getText();
  }

  /** The units a territory should hold and their size, eg for a test; counted at once. */
  void setUnits(final int count, final Dimension unit) {
    units.setValue(count);
    unitWidth.setValue(unit.width);
    unitHeight.setValue(unit.height);
    countRoom();
  }

  /** What the room's "?" says, for tests. */
  String roomHelp() {
    return roomHelp;
  }

  /** Presses the room's "Use … %", for tests. */
  void useRoomSize() {
    useRoom.doClick();
  }

  /** Whether each usual size's button can be pressed, in {@link #USUAL}'s order, for tests. */
  List<Boolean> usualEnabled() {
    return usual.stream().map(JButton::isEnabled).toList();
  }

  /** The units.scale check box's text, empty while units are drawn at their size, for tests. */
  String fullSizeText() {
    return fullSize.isVisible() ? fullSize.getText() : "";
  }

  void setFullSize(final boolean selected) {
    fullSize.setSelected(selected);
    if (selected) {
      percentForFullSizeUnits().ifPresent(percent::setValue);
    }
  }

  /**
   * The size at which units drawn at their pictures' size (units.scale 1) take as much of the map
   * as they do now: 100 / units.scale, rounded up to the spinner's step, eg 115 % for 0.875; empty
   * while units.scale is 1 or the size cannot be done.
   */
  Optional<Integer> percentForFullSizeUnits() {
    final double scale = files.unitScale();
    if (scale == 1 || scale <= 0) {
      return Optional.empty();
    }
    final int value = (int) Math.ceil(100 / scale / STEP) * STEP;
    return Optional.of(value)
        .filter(v -> v >= MIN_PERCENT && v <= MAX_PERCENT && v != 100)
        .filter(v -> files.whyNotResized(v / 100.0).isEmpty());
  }

  private void show() {
    final Dimension size = files.size();
    final Optional<String> refused = files.whyNotResized(factor());
    result.setForeground(
        refused.isPresent() ? Theme.getDangerColor() : new JLabel().getForeground());
    result.setText(
        refused.orElseGet(
            () ->
                factor() == 1
                    ? "The size it has now."
                    : "New size: "
                        + Math.round(size.width * factor())
                        + " × "
                        + Math.round(size.height * factor())
                        + " pixels"));
    note.setText(
        factor() < 1
            ? "Made smaller, thin border lines get softer. Undo takes it back."
            : "Undo takes it back. Save writes the new picture.");
  }
}
