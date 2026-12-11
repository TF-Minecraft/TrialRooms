package net.tfminecraft.trialrooms.dungeon.run;

import java.awt.Color;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapCursorCollection;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

import net.tfminecraft.trialrooms.dungeon.generator.DungeonLayout;
import net.tfminecraft.trialrooms.dungeon.generator.PlacedRoom;
import net.tfminecraft.trialrooms.dungeon.run.RunManager.ActiveRun;
import net.tfminecraft.trialrooms.dungeon.grid.Side;
import net.tfminecraft.trialrooms.dungeon.template.Doorway;

/**
 * The run's map: every room drawn the same way, shown once the party has entered it, cleared rooms
 * lighter, doorways as gaps in the walls, and the party as cursors. One map serves every run: it
 * draws the viewer's own run, and only redraws when the rooms it shows change.
 */
final class DungeonMap extends MapRenderer {

    static final NamespacedKey KEY = Objects.requireNonNull(NamespacedKey.fromString("trialrooms:dungeon_map"));
    static final int SIZE = 128;
    static final Color BACK = new Color(24, 24, 32);
    static final Color ROOM = new Color(112, 112, 112);
    static final Color CLEARED = new Color(150, 186, 196);
    static final Color WALL = new Color(52, 52, 60);

    private final RunManager runs;
    /** What each viewer's canvas shows now, so a frame only redraws when that changes. */
    private final Map<UUID, Long> drawn = new HashMap<>();
    private MapView view;

    DungeonMap(RunManager runs) {
        super(true);
        this.runs = runs;
    }

    /** Whether an item is a dungeon map. */
    static boolean is(ItemStack item) {
        if (item == null || item.getType() != Material.FILLED_MAP || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(KEY, PersistentDataType.BYTE);
    }

    /** Whether an item is a dungeon map or holds one inside a bundle or shulker box. */
    static boolean hasMap(ItemStack item) {
        if (is(item)) {
            return true;
        }
        if (item == null || !item.hasItemMeta()) {
            return false;
        }
        if (item.getItemMeta() instanceof org.bukkit.inventory.meta.BundleMeta bundle && bundle.hasItems()) {
            return bundle.getItems().stream().anyMatch(DungeonMap::hasMap);
        }
        if (item.getItemMeta() instanceof org.bukkit.inventory.meta.BlockStateMeta state
                && state.getBlockState() instanceof org.bukkit.block.ShulkerBox box) {
            for (ItemStack it : box.getInventory().getContents()) {
                if (hasMap(it)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Gives a player the map, unless they hold one; false when it found no room in their pack. */
    boolean give(Player p) {
        PlayerInventory inv = p.getInventory();
        for (ItemStack i : inv.getContents()) {
            if (hasMap(i)) {
                return true;
            }
        }
        ItemStack map = new ItemStack(Material.FILLED_MAP);
        MapMeta meta = (MapMeta) map.getItemMeta();
        meta.setMapView(view());
        meta.displayName(text("§bDungeon map"));
        meta.lore(List.of(text("§7Rooms appear once your party"), text("§7has stood in them.")));
        meta.getPersistentDataContainer().set(KEY, PersistentDataType.BYTE, (byte) 1);
        map.setItemMeta(meta);
        return inv.addItem(map).isEmpty();
    }

    /** Takes every dungeon map off a player, in bundles and shulker boxes too (they never leave the dungeon). */
    void take(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) {
            if (all[i] != null && strip(all[i])) {
                inv.setItem(i, is(all[i]) ? null : all[i]);
            }
        }
        drawn.remove(p.getUniqueId());
    }

    /** Whether an item is a dungeon map or held some (then taken out of it). */
    static boolean strip(ItemStack item) {
        if (is(item)) {
            return true;
        }
        if (item.getItemMeta() instanceof org.bukkit.inventory.meta.BundleMeta bundle && bundle.hasItems()) {
            List<ItemStack> kept = new java.util.ArrayList<>();
            boolean changed = false;
            for (ItemStack it : bundle.getItems()) {
                if (is(it)) {
                    changed = true;
                } else {
                    changed |= strip(it);
                    kept.add(it);
                }
            }
            if (changed) {
                bundle.setItems(kept);
                item.setItemMeta(bundle);
                return true;
            }
        } else if (item.getItemMeta() instanceof org.bukkit.inventory.meta.BlockStateMeta state
                && state.getBlockState() instanceof org.bukkit.block.ShulkerBox box) {
            boolean found = false;
            for (int i = 0; i < box.getInventory().getSize(); i++) {
                ItemStack it = box.getInventory().getItem(i);
                if (it != null && strip(it)) {
                    box.getInventory().setItem(i, is(it) ? null : it);
                    found = true;
                }
            }
            if (found) {
                state.setBlockState(box);
                item.setItemMeta(state);
                return true;
            }
        }
        return false;
    }

    /** The one map view, made the first time a map is handed out. */
    MapView view() {
        if (view == null) {
            view = attach(Bukkit.createMap(runs.world()));
        }
        return view;
    }

    /** Clears default renderers, locks terrain scans, and attaches this renderer to {@code v}. */
    MapView attach(MapView v) {
        for (MapRenderer r : List.copyOf(v.getRenderers())) {
            v.removeRenderer(r);
        }
        v.setLocked(true); // (no terrain scans while it is carried: the renderer draws it all)
        v.addRenderer(this);
        return v;
    }

    @Override
    public void render(MapView map, MapCanvas canvas, Player p) {
        ActiveRun ar = runs.runOf(p);
        if (ar == null) {
            return;
        }
        Fit fit = Fit.of(ar.geo.layout());
        long seen = shown(ar);
        Long was = drawn.put(p.getUniqueId(), seen);
        if (was == null || was != seen) {
            draw(canvas, ar, fit);
        }
        canvas.setCursors(cursors(ar, p, fit));
    }

    /** A fingerprint of what the map shows for a run: which rooms are seen, and which cleared. */
    static long shown(ActiveRun ar) {
        long h = System.identityHashCode(ar);
        for (int i = 0; i < ar.run.layout().rooms().size(); i++) {
            h = h * 3 + (!ar.visited.contains(i) ? 0 : ar.run.room(i) == DungeonRun.Room.CLEARED ? 2 : 1);
        }
        return h;
    }

    static void draw(MapCanvas canvas, ActiveRun ar, Fit fit) {
        for (int x = 0; x < SIZE; x++) {
            for (int y = 0; y < SIZE; y++) {
                canvas.setPixelColor(x, y, BACK);
            }
        }
        List<PlacedRoom> rooms = ar.run.layout().rooms();
        for (int r = 0; r < rooms.size(); r++) {
            if (!ar.visited.contains(r)) {
                continue;
            }
            Color fill = ar.run.room(r) == DungeonRun.Room.CLEARED ? CLEARED : ROOM;
            room(canvas, fit, rooms.get(r).cells(), fill);
            for (Doorway d : rooms.get(r).doorways()) {
                gap(canvas, fit, d, ar.geo.cellSize(), fill);
            }
        }
    }

    /** A room's cells filled, with a wall on every edge that doesn't lead to another of its cells. */
    static void room(MapCanvas canvas, Fit fit, List<int[]> cells, Color fill) {
        for (int[] c : cells) {
            int x0 = fit.px(c[0]);
            int x1 = fit.px(c[0] + 1);
            int y0 = fit.py(c[1]);
            int y1 = fit.py(c[1] + 1);
            rect(canvas, x0, x1, y0, y1, fill);
            if (!has(cells, c[0] - 1, c[1])) {
                rect(canvas, x0, x0 + 1, y0, y1, WALL);
            }
            if (!has(cells, c[0] + 1, c[1])) {
                rect(canvas, x1 - 1, x1, y0, y1, WALL);
            }
            if (!has(cells, c[0], c[1] - 1)) {
                rect(canvas, x0, x1, y0, y0 + 1, WALL);
            }
            if (!has(cells, c[0], c[1] + 1)) {
                rect(canvas, x0, x1, y1 - 1, y1, WALL);
            }
        }
    }

    private static void rect(MapCanvas canvas, int x0, int x1, int y0, int y1, Color color) {
        for (int x = x0; x < x1; x++) {
            for (int y = y0; y < y1; y++) {
                canvas.setPixelColor(x, y, color);
            }
        }
    }

    private static boolean has(List<int[]> cells, int cx, int cz) {
        for (int[] c : cells) {
            if (c[0] == cx && c[1] == cz) {
                return true;
            }
        }
        return false;
    }

    /** A doorway opens its stretch of wall. */
    static void gap(MapCanvas canvas, Fit fit, Doorway d, int cell, Color fill) {
        double from = d.offsetInCell(cell) / (double) cell;
        double to = (d.offsetInCell(cell) + d.width()) / (double) cell;
        int cx = d.cellX();
        int cz = d.cellZ();
        switch (d.side()) {
            case NORTH, SOUTH -> {
                int y = d.side() == Side.NORTH ? fit.py(cz) : fit.py(cz + 1) - 1;
                for (int x = fit.px(cx + from); x < Math.max(fit.px(cx + to), fit.px(cx + from) + 1); x++) {
                    canvas.setPixelColor(x, y, fill);
                }
            }
            default -> {
                int x = d.side() == Side.WEST ? fit.px(cx) : fit.px(cx + 1) - 1;
                for (int y = fit.py(cz + from); y < Math.max(fit.py(cz + to), fit.py(cz + from) + 1); y++) {
                    canvas.setPixelColor(x, y, fill);
                }
            }
        }
    }

    /** The party as cursors: the viewer's own arrow, the others green, the fallen as a red cross. */
    MapCursorCollection cursors(ActiveRun ar, Player viewer, Fit fit) {
        MapCursorCollection all = new MapCursorCollection();
        for (Player p : runs.online(ar)) {
            if (!runs.inDungeonWorld(p)) {
                continue;
            }
            Location l = p.getLocation();
            byte x = cursor(fit.px(ar.geo.cellX(l.getX())));
            byte y = cursor(fit.py(ar.geo.cellZ(l.getZ())));
            byte dir = (byte) Math.floorMod(Math.round(l.getYaw() * 16f / 360f), 16);
            MapCursor.Type type = p.equals(viewer) ? MapCursor.Type.PLAYER
                    : runs.isDowned(p) ? MapCursor.Type.RED_X : MapCursor.Type.FRAME;
            all.addCursor(new MapCursor(x, y, dir, type, true));
        }
        return all;
    }

    private static net.kyori.adventure.text.Component text(String legacy) {
        return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                .deserialize(legacy).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false);
    }

    private static byte cursor(int px) {
        return (byte) Math.max(-128, Math.min(127, px * 2 - SIZE + 1));
    }

    /** How a layout's cells fit the map: one scale for both axes, centred, 4 pixels of margin. */
    record Fit(int minX, int minZ, double scale, double offX, double offY) {

        static Fit of(DungeonLayout layout) {
            int minX = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            for (PlacedRoom r : layout.rooms()) {
                for (int[] c : r.cells()) {
                    minX = Math.min(minX, c[0]);
                    minZ = Math.min(minZ, c[1]);
                    maxX = Math.max(maxX, c[0]);
                    maxZ = Math.max(maxZ, c[1]);
                }
            }
            int w = maxX - minX + 1;
            int h = maxZ - minZ + 1;
            double scale = (SIZE - 8) / (double) Math.max(w, h);
            return new Fit(minX, minZ, scale, (SIZE - w * scale) / 2, (SIZE - h * scale) / 2);
        }

        int px(double cellX) {
            return clamp((int) Math.floor(offX + (cellX - minX) * scale));
        }

        int py(double cellZ) {
            return clamp((int) Math.floor(offY + (cellZ - minZ) * scale));
        }

        private static int clamp(int v) {
            return Math.max(0, Math.min(SIZE, v));
        }
    }
}
