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

  static org.bukkit.inventory.ItemStack map() {
    var map = new org.bukkit.inventory.ItemStack(org.bukkit.Material.FILLED_MAP);
    map.editMeta(m -> m.getPersistentDataContainer().set(DungeonMap.KEY,
        org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1));
    return map;
  }

  @Test
  void mapsAreTakenOutOfBundlesAndShulkerBoxes() {
    var server = org.mockbukkit.mockbukkit.MockBukkit.mock();
    try {
      var stone = new org.bukkit.inventory.ItemStack(org.bukkit.Material.STONE);
      var noMetaMap = mock(org.bukkit.inventory.ItemStack.class);
      when(noMetaMap.getType()).thenReturn(org.bukkit.Material.FILLED_MAP);
      when(noMetaMap.hasItemMeta()).thenReturn(false);
      assertFalse(DungeonMap.is(noMetaMap), "plain filled map without meta");
      assertFalse(DungeonMap.is(new org.bukkit.inventory.ItemStack(org.bukkit.Material.FILLED_MAP)), "plain filled map");
      assertTrue(DungeonMap.strip(map()));
      assertFalse(DungeonMap.strip(stone));
      var bundle = new org.bukkit.inventory.ItemStack(org.bukkit.Material.BUNDLE);
      assertFalse(DungeonMap.strip(bundle), "an empty bundle");
      bundle.editMeta(org.bukkit.inventory.meta.BundleMeta.class, b -> b.setItems(List.of(map(), stone)));
      assertTrue(DungeonMap.strip(bundle));
      assertEquals(List.of(stone), ((org.bukkit.inventory.meta.BundleMeta) bundle.getItemMeta()).getItems());
      assertFalse(DungeonMap.strip(bundle), "nothing left to take");
      var box = new org.bukkit.inventory.ItemStack(org.bukkit.Material.SHULKER_BOX);
      box.editMeta(org.bukkit.inventory.meta.BlockStateMeta.class, m -> {
        var state = (org.bukkit.block.ShulkerBox) m.getBlockState();
        state.getInventory().setItem(3, map());
        state.getInventory().setItem(4, stone);
        m.setBlockState(state);
      });
      assertTrue(DungeonMap.strip(box));
      var left = (org.bukkit.block.ShulkerBox) ((org.bukkit.inventory.meta.BlockStateMeta) box.getItemMeta()).getBlockState();
      assertNull(left.getInventory().getItem(3));
      assertEquals(stone, left.getInventory().getItem(4));
      assertFalse(DungeonMap.strip(box));
      var chest = new org.bukkit.inventory.ItemStack(org.bukkit.Material.CHEST);
      assertFalse(DungeonMap.strip(chest), "block state, no shulker box");
      // nested: a bundle holding a dungeon map inside a shulker box
      var nestedBundle = new org.bukkit.inventory.ItemStack(org.bukkit.Material.BUNDLE);
      nestedBundle.editMeta(org.bukkit.inventory.meta.BundleMeta.class, b -> b.setItems(List.of(map(), stone)));
      var nestedBox = new org.bukkit.inventory.ItemStack(org.bukkit.Material.SHULKER_BOX);
      nestedBox.editMeta(org.bukkit.inventory.meta.BlockStateMeta.class, m -> {
        var state = (org.bukkit.block.ShulkerBox) m.getBlockState();
        state.getInventory().setItem(0, nestedBundle);
        m.setBlockState(state);
      });
      assertTrue(DungeonMap.hasMap(nestedBox), "hasMap sees map inside bundle inside shulker");
      assertTrue(DungeonMap.hasMap(nestedBundle));
      assertFalse(DungeonMap.hasMap(null));
      assertFalse(DungeonMap.hasMap(noMetaMap));
      assertFalse(DungeonMap.hasMap(stone));
      assertFalse(DungeonMap.hasMap(new org.bukkit.inventory.ItemStack(org.bukkit.Material.BUNDLE)));
      assertFalse(DungeonMap.hasMap(chest));
      assertFalse(DungeonMap.hasMap(box));
      assertTrue(DungeonMap.strip(nestedBox), "strip removes map inside bundle inside shulker");
      assertFalse(DungeonMap.hasMap(nestedBox));
      // take() strips loose maps and maps inside containers from a player's inventory
      var p = server.addPlayer("Ann");
      var heldBundle = new org.bukkit.inventory.ItemStack(org.bukkit.Material.BUNDLE);
      heldBundle.editMeta(org.bukkit.inventory.meta.BundleMeta.class, b -> b.setItems(List.of(map(), stone)));
      p.getInventory().setItem(0, heldBundle);
      var dm = new DungeonMap(null);
      assertTrue(dm.give(p), "already has map inside bundle: no duplicate handed out");
      assertNull(p.getInventory().getItem(1));
      p.getInventory().setItem(1, map());
      p.getInventory().setItem(2, stone);
      dm.take(p);
      assertEquals(List.of(stone), ((org.bukkit.inventory.meta.BundleMeta) p.getInventory().getItem(0).getItemMeta()).getItems());
      assertNull(p.getInventory().getItem(1));
      assertEquals(stone, p.getInventory().getItem(2));
      // attach() clears any existing renderers and locks the view
      var oldRenderer = mock(org.bukkit.map.MapRenderer.class);
      var view = mock(org.bukkit.map.MapView.class);
      when(view.getRenderers()).thenReturn(List.of(oldRenderer));
      assertSame(view, dm.attach(view));
      verify(view).removeRenderer(oldRenderer);
      verify(view).setLocked(true);
      verify(view).addRenderer(dm);
    } finally {
      org.mockbukkit.mockbukkit.MockBukkit.unmock();
    }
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
