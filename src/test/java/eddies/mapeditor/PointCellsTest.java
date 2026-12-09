package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Points' cells: pieces too small for a territory joined to a cell beside them. */
final class PointCellsTest {

  @DisplayName("Two small pieces side by side end in a big cell, none left small")
  @Test
  void smallPiecesSideBySideAreJoined() {
    // given a row of land: A (10 px) beside B (10 px) beside C (40 px); A touches only B
    final int[] labels = new int[60];
    Arrays.fill(labels, 0, 10, 1);
    Arrays.fill(labels, 10, 20, 2);
    Arrays.fill(labels, 20, 60, 0);
    final boolean[] land = new boolean[60];
    Arrays.fill(land, true);

    // when
    PointCells.joinSmall(labels, land, 60, 1, 30);

    // then
    assertThat(labels).as("A and B, 20 px together, joined C").containsOnly(0);
  }

  @DisplayName("A grid's cell cut by the coast to a sliver joins the cell beside it: no line")
  @Test
  void gridSliverJoinsItsNeighbour() {
    // given land up to x 61: the coast cuts the squares from x 60 to a 1 px sliver per row
    final BufferedImage landMask = new BufferedImage(300, 200, BufferedImage.TYPE_BYTE_GRAY);
    final Graphics2D g = landMask.createGraphics();
    g.setColor(Color.WHITE);
    g.fillRect(0, 0, 61, 200);
    g.dispose();

    // when
    final PointCells.Borders borders =
        PointCells.grid(
            landMask, TerritoryGrid.Pattern.SQUARES, 30, Optional.of(MapPicture.Surface.LAND));

    // then
    final boolean[] column60 = new boolean[200];
    final boolean[] column50 = new boolean[200];
    final boolean[] column30 = new boolean[200];
    for (int y = 0; y < 200; y++) {
      column60[y] = borders.line()[y * 300 + 60];
      column50[y] = borders.line()[y * 300 + 50];
      column30[y] = borders.line()[y * 300 + 30];
    }
    assertThat(column60)
        .as("the sliver joined: only the rows' borders reach it, no line parts it off")
        .isEqualTo(column50);
    assertThat(column30).as("the cells' own border stays").containsOnly(true);
    assertThat(borders.line()[100 * 300 + 120]).as("no line at sea").isFalse();
  }
}
