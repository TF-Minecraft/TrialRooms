package net.tfminecraft.trialrooms.dungeon.run;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.awt.Color;
import java.util.List;

import org.bukkit.map.MapCanvas;
import org.junit.jupiter.api.Test;

import net.tfminecraft.trialrooms.dungeon.grid.Side;
import net.tfminecraft.trialrooms.dungeon.template.Doorway;

class DungeonMapTest {

  final Color[][] px = new Color[128][128];
  final MapCanvas canvas = mock(MapCanvas.class);
  /** Ten pixels a cell, from the map's corner. */
  final DungeonMap.Fit fit = new DungeonMap.Fit(0, 0, 10, 0, 0);

  DungeonMapTest() {
    doAnswer(i -> {
      px[(int) i.getArgument(0)][(int) i.getArgument(1)] = i.getArgument(2);
      return null;
    }).when(canvas).setPixelColor(anyInt(), anyInt(), any());
  }

  @Test
  void roomsGetWallsOnlyWhereTheyEnd() {
    // an L: (0,0) (1,0) and (0,1)
    DungeonMap.room(canvas, fit, List.of(new int[] { 0, 0 }, new int[] { 1, 0 }, new int[] { 0, 1 }), Color.RED);
    assertEquals(DungeonMap.WALL, px[0][5], "west edge");
    assertEquals(DungeonMap.WALL, px[5][0], "north edge");
    assertEquals(Color.RED, px[9][5], "open to its east cell");
    assertEquals(Color.RED, px[10][5], "open to its west cell");
    assertEquals(Color.RED, px[5][9], "open to its south cell");
    assertEquals(Color.RED, px[5][10], "open to its north cell");
    assertEquals(DungeonMap.WALL, px[19][5], "east edge");
    assertEquals(DungeonMap.WALL, px[15][9], "south edge under (1,0)");
    assertNull(px[15][15], "(1,1) is no part of it");
  }

  @Test
  void doorwaysOpenTheirStretchOfWall() {
    DungeonMap.gap(canvas, fit, new Doorway(0, 0, Side.NORTH, 4), 32, Color.RED);
    DungeonMap.gap(canvas, fit, new Doorway(0, 0, Side.SOUTH, 4), 32, Color.GREEN);
    DungeonMap.gap(canvas, fit, new Doorway(0, 0, Side.WEST, 4), 32, Color.BLUE);
    DungeonMap.gap(canvas, fit, new Doorway(0, 0, Side.EAST, 4), 32, Color.CYAN);
    assertEquals(Color.RED, px[4][0]);
    assertEquals(Color.GREEN, px[4][9]);
    assertEquals(Color.BLUE, px[0][4]);
    assertEquals(Color.CYAN, px[9][4]);
    assertNull(px[2][0], "only the door's stretch");
  }

  @Test
  void aLayoutFitsTheMapCentred() {
    DungeonMap.Fit f = new DungeonMap.Fit(-2, 3, 12, 4, 34);
    assertEquals(4, f.px(-2));
    assertEquals(16, f.px(-1));
    assertEquals(34, f.py(3));
    assertEquals(0, f.px(-10), "clamped");
    assertEquals(128, f.py(100), "clamped");
  }
}
