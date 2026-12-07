package eddies.mapeditor;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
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
}
