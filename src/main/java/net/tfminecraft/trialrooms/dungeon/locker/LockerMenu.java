package net.tfminecraft.trialrooms.dungeon.locker;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * The locker screen. Every click is the menu's own (nothing is ever picked up), so no item can be
 * carried out of it:
 * <ul>
 * <li>top row: the three loadouts, "wear this loadout" and "wear your own gear";</li>
 * <li>rows two and three: the chosen loadout's slots (armour, off hand, accessories, hotbar);</li>
 * <li>the bottom three rows: every dungeon item in the locker, a page at a time.</li>
 * </ul>
 * Click an item below, then a loadout slot, to put it there; click a filled slot to empty it.
 * Click a dungeon gem, then a dungeon item, to socket it. Click a gun, then shift-click another of its
 * type, to trade parts between them. The shop button turns the screen into the
 * mark shop: click an item to buy it at the first rarity, shift-click for the second.
 */
public final class LockerMenu implements InventoryHolder, ClickMenu {

    static final int WEAR = 4;
    static final int OWN = 5;
    static final int SHOP = 7;
    static final int BACK = 0;
    static final int OFFERS = 9;
    static final int OWN_GUN = 20;
    static final int OTHER_GUN = 24;
    static final int PARTS = 38;
    static final int PREV = 3;
    static final int NEXT = 6;
    static final int STASH = 27;
    static final int PAGE = 27;
    /** Menu slot to inventory slot for a loadout's slots. */
    static final Map<Integer, Integer> LOADOUT_SLOTS = Map.ofEntries(Map.entry(9, 39), Map.entry(10, 38),
            Map.entry(11, 37), Map.entry(12, 36), Map.entry(13, 40), Map.entry(14, 9), Map.entry(15, 10),
            Map.entry(16, 11), Map.entry(17, 12), Map.entry(18, 0), Map.entry(19, 1),
            Map.entry(20, 2), Map.entry(21, 3), Map.entry(22, 4), Map.entry(23, 5), Map.entry(24, 6),
            Map.entry(25, 7), Map.entry(26, 8));
    private static final Map<Integer, String> SLOT_NAMES = Map.of(39, "Helmet", 38, "Chestplate", 37, "Leggings",
            36, "Boots", 40, "Off hand", 9, "Ring", 10, "Amulet", 11, "Artifact", 12, "Artifact");

    private final LockerService service;
    private final Player player;
    private final Predicate<Player> canSwap;
    private final Inventory inventory;
    private final LockerExtras extras;
    private boolean shopping;
    private List<LockerExtras.Offer> offers = List.of();
    private int loadout;
    private int page;
    private String selected;
    /** The gun the selected one trades parts with, or null. */
    private String trading;
    private List<LockerExtras.Part> parts = List.of();
    /** True just after a socket, until TLibs has put the item's look back (clicks wait meanwhile). */
    private boolean settling;

    /**
     * Runs a task a little later, after TLibs' rebuild of a socketed item. TLibs writes the rebuilt
     * item a tick after the socket, onto the menu slot that was clicked, or, when that slot shows
     * something else by then, onto any matching item it finds, the player's own inventory included.
     * So the screen holds still until it has.
     */
    static java.util.function.Consumer<Runnable> later = LockerMenu::afterRebuild;
    static final long SETTLE_TICKS = 2;

    static void afterRebuild(Runnable task) {
        Bukkit.getScheduler().runTaskLater(Bukkit.getPluginManager().getPlugin("TrialRooms"), task, SETTLE_TICKS);
    }

    /** @param canSwap whether the player stands where loadouts may be put on and taken off */
    public LockerMenu(LockerService service, Player player, Predicate<Player> canSwap) {
        this(service, player, canSwap, null);
    }

    /** @param extras the mark shop and socketing, or null without dungeon loot */
    public LockerMenu(LockerService service, Player player, Predicate<Player> canSwap, LockerExtras extras) {
        this.service = service;
        this.player = player;
        this.canSwap = canSwap;
        this.extras = extras;
        this.inventory = Bukkit.createInventory(this, 54, Component.text("Dungeon locker"));
    }

    boolean shopping() {
        return shopping;
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    int loadout() {
        return loadout;
    }

    int page() {
        return page;
    }

    String selected() {
        return selected;
    }

    /** Opens the menu; false when the player has no usable locker. */
    public boolean open() {
        if (service.locker(player) == null) {
            player.sendMessage("§cYour dungeon locker can't be opened right now"
                    + " (play a character, or ask staff if this keeps happening).");
            return false;
        }
        render();
        player.openInventory(inventory);
        return true;
    }

    void render() {
        Locker l = service.locker(player);
        inventory.clear();
        if (l == null) {
            return;
        }
        if (shopping) {
            renderShop(l);
            return;
        }
        if (trading != null) {
            renderTrade(l);
            return;
        }
        if (extras != null) {
            inventory.setItem(SHOP, button(markIcon(), "Mark shop", false, "§7Your marks: §b" + l.marks(),
                    "§7Buy the dungeon item you want.", "", "§eClick to open"));
        }
        for (int i = 0; i < Locker.LOADOUTS; i++) {
            boolean worn = l.worn() == i;
            inventory.setItem(i, button(i == loadout ? Material.WRITABLE_BOOK : Material.BOOK,
                    "Loadout " + (i + 1), i == loadout, "§7Items: §f" + l.loadout(i).size(),
                    worn ? "§aWorn now" : "§eClick to edit"));
        }
        inventory.setItem(WEAR, button(Material.LIME_DYE, "Wear loadout " + (loadout + 1), false,
                "§7Swaps your own items for this",
                "§7loadout's. Only in a dungeon's",
                "§7entrance room, before the doors open."));
        inventory.setItem(OWN, button(Material.CHEST, "Wear your own gear", l.worn() >= 0,
                "§7The loadout goes back in the",
                "§7locker; your own items come back."));
        inventory.setItem(8, button(Material.KNOWLEDGE_BOOK, "Dungeon items stay in the dungeons", false,
                "§eItem, then slot: §7add it to the loadout",
                "§eFilled slot: §7empty it",
                "§eGem, then item: §7socket it",
                "§eGun, then shift-click a gun: §7trade parts",
                "",
                "§7One item can be in several loadouts.",
                "§7Leaving a dungeon always gives",
                "§7your own items back."));
        Map<Integer, String> slots = l.loadout(loadout);
        LOADOUT_SLOTS.forEach((menuSlot, invSlot) -> {
            String id = slots.get(invSlot);
            inventory.setItem(menuSlot, id == null || l.item(id) == null
                    ? button(Material.GRAY_STAINED_GLASS_PANE, SLOT_NAMES.getOrDefault(invSlot, "Hotbar " + (invSlot + 1)),
                            false, "§8Empty")
                    : service.show(l, id));
        });
        List<String> ids = new ArrayList<>(l.items().keySet());
        int pages = Math.max(1, (ids.size() + PAGE - 1) / PAGE);
        page = Math.min(page, pages - 1);
        if (page > 0) {
            inventory.setItem(PREV, button(Material.ARROW, "Previous page", false));
        }
        if (page < pages - 1) {
            inventory.setItem(NEXT, button(Material.ARROW, "Next page", false));
        }
        for (int i = 0; i < PAGE && page * PAGE + i < ids.size(); i++) {
            String id = ids.get(page * PAGE + i);
            ItemStack shown = service.show(l, id);
            if (id.equals(selected)) {
                ItemMeta meta = shown.getItemMeta();
                meta.setEnchantmentGlintOverride(true);
                shown.setItemMeta(meta);
            }
            inventory.setItem(STASH + i, shown);
        }
    }

    private void renderShop(Locker l) {
        offers = extras.offers(player);
        inventory.setItem(BACK, button(Material.ARROW, "Back to the locker", false));
        inventory.setItem(4, button(markIcon(), "Your marks: " + l.marks(), false,
                "§eClick §7an item: buy its first rarity", "§eShift-click§7: buy its second"));
        int fit = Math.min(offers.size(), 54 - OFFERS);
        for (int i = 0; i < fit; i++) {
            LockerExtras.Offer o = offers.get(i);
            List<String> lines = new ArrayList<>();
            List<String> rarities = new ArrayList<>(o.prices().keySet());
            int shown = Math.min(rarities.size(), 2); // a click and a shift-click
            for (int r = 0; r < shown; r++) {
                lines.add((r == 0 ? "§eClick: §f" : "§eShift-click: §f") + rarities.get(r) + " §7for §b"
                        + o.prices().get(rarities.get(r)) + " marks");
            }
            inventory.setItem(OFFERS + i, button(o.icon(), o.name(), false, lines.toArray(String[]::new)));
        }
    }

    private void shopClick(int slot, boolean shift) {
        if (slot == BACK) {
            shopping = false;
            return;
        }
        int at = slot - OFFERS;
        if (at < 0 || at >= offers.size()) {
            return;
        }
        LockerExtras.Offer o = offers.get(at);
        List<String> rarities = new ArrayList<>(o.prices().keySet());
        int pick = shift ? 1 : 0;
        if (pick < rarities.size()) {
            player.sendMessage(extras.buy(player, o.id(), rarities.get(pick)));
        }
    }

    private void renderTrade(Locker l) {
        parts = extras.parts(player, selected, trading);
        inventory.setItem(BACK, button(Material.ARROW, "Back to the locker", false));
        inventory.setItem(4, button(Material.ANVIL, "Trade gun parts", false, "§eClick §7a part to move it to the other gun.",
                "§7Each gun keeps its strength.", "§7A gun takes the set it has the most",
                "§7parts of; rarer parts count more."));
        if (parts.isEmpty()) { // a gun went away under the menu
            return;
        }
        inventory.setItem(OWN_GUN, service.show(l, selected));
        inventory.setItem(OTHER_GUN, service.show(l, trading));
        for (int i = 0; i < parts.size(); i++) {
            LockerExtras.Part p = parts.get(i);
            inventory.setItem(PARTS + i, button(Material.CROSSBOW, "Trade parts: " + p.slot(), false, "Left gun: " + p.own(),
                    "Right gun: " + p.other()));
        }
    }

    private void tradeClick(int slot) {
        int at = slot - PARTS;
        if (slot == BACK) {
            trading = null;
        } else if (at >= 0 && at < parts.size()) {
            player.sendMessage(extras.trade(player, selected, trading, parts.get(at).slot()));
        }
    }

    /** The mark's art, or an emerald without it. */
    private ItemStack markIcon() {
        ItemStack look = extras.markLook();
        return look == null ? new ItemStack(Material.EMERALD) : look.clone();
    }

    private static ItemStack button(Material type, String name, boolean glint, String... lore) {
        return button(new ItemStack(type), name, glint, lore);
    }

    private static ItemStack button(ItemStack it, String name, boolean glint, String... lore) {
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String line : lore) {
            lines.add(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                    .deserialize(line).colorIfAbsent(NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        }
        meta.lore(lines);
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
        it.setItemMeta(meta);
        return it;
    }

    /** A click on the menu's own slots (raw slot 0-53). */
    public void click(int slot) {
        click(slot, false);
    }

    /** A click, plain or with shift held. */
    @Override
    public void click(int slot, boolean shift) {
        if (settling) {
            return; // (a socketed item's look is still being put back on its slot)
        }
        Locker l = service.locker(player);
        if (l == null) {
            inventory.clear(); // the character went away under the menu
            return;
        }
        if (shopping) {
            shopClick(slot, shift);
        } else if (trading != null) {
            tradeClick(slot);
        } else if (slot == SHOP && extras != null) {
            shopping = true;
        } else if (slot < Locker.LOADOUTS) {
            loadout = slot;
        } else if (slot == WEAR || slot == OWN) {
            swap(slot == WEAR);
        } else if (slot == PREV) {
            page = Math.max(0, page - 1);
        } else if (slot == NEXT) {
            page++;
        } else if (LOADOUT_SLOTS.containsKey(slot)) {
            slotClick(l, LOADOUT_SLOTS.get(slot));
        } else if (slot >= STASH) { // the stash rows run to the end of the menu
            List<String> ids = new ArrayList<>(l.items().keySet());
            int at = page * PAGE + slot - STASH;
            if (at < ids.size()) {
                stashClick(l, ids.get(at), shift);
            }
        }
        if (!settling) {
            render();
        } // (just socketed: the clicked slot keeps the item's icon until TLibs has written onto it, see later)
    }

    private void stashClick(Locker l, String id, boolean shift) {
        if (extras != null && shift && selected != null && !selected.equals(id)
                && !extras.parts(player, selected, id).isEmpty()) {
            trading = id;
            return;
        }
        if (extras != null && selected != null && !selected.equals(id) && gem(service.show(l, selected))
                && !gem(service.show(l, id))) {
            player.sendMessage(extras.socket(player, selected, id));
            selected = null;
            // Show the page the item is on: TLibs puts a socketed item's look back a tick later on a
            // matching item in the open screen, and this keeps that the item's own icon here. Until it
            // has, the screen is not drawn again (the gem leaving shifts the icons) and clicks wait, so
            // the clicked slot still shows the item, even if the menu is closed meanwhile (see later).
            int at = new ArrayList<>(l.items().keySet()).indexOf(id);
            page = Math.max(0, at) / PAGE;
            settling = true;
            later.accept(() -> {
                settling = false;
                render();
            });
            return;
        }
        selected = id.equals(selected) ? null : id;
    }

    static boolean gem(ItemStack item) {
        return isGem.test(item);
    }

    /** Whether an item is a gem: it carries a gem colour (gem templates come in more than one MMOItems type). */
    static Predicate<ItemStack> isGem = LockerMenu::mmoGem;

    static boolean mmoGem(ItemStack item) {
        return mythicLib.getAsBoolean() && io.lumine.mythic.lib.api.item.NBTItem.get(item).hasTag("MMOITEMS_GEM_COLOR");
    }

    private void slotClick(Locker l, int invSlot) {
        if (l.worn() >= 0) {
            player.sendMessage("§cTake the worn loadout off first (wear your own gear) to change loadouts.");
            return;
        }
        if (selected == null) {
            l.unassign(loadout, invSlot);
        } else {
            ItemStack item = service.show(l, selected);
            if (!fits(item, invSlot)) {
                player.sendMessage("§cThat doesn't go in the " + SLOT_NAMES.getOrDefault(invSlot, "hotbar").toLowerCase()
                        + " slot.");
                return;
            }
            l.assign(loadout, invSlot, selected);
            selected = null;
        }
        service.saveLocker(player, l);
    }

    /**
     * Armour slots take only what is worn there, the ring, amulet and artifact slots only MMOItems
     * rings, amulets and artifacts (as MMOInventory allows); the off hand and hotbar take anything but
     * dungeon gems.
     */
    static boolean fits(ItemStack item, int invSlot) {
        if (gem(item)) {
            return false; // gems are socketed from the locker, never carried
        }
        if (Accessories.slot(invSlot)) {
            return (invSlot == 9 ? "RING" : invSlot == 10 ? "AMULET" : "ARTIFACT").equalsIgnoreCase(itemType.apply(item));
        }
        EquipmentSlot need = switch (invSlot) {
            case 39 -> EquipmentSlot.HEAD;
            case 38 -> EquipmentSlot.CHEST;
            case 37 -> EquipmentSlot.LEGS;
            case 36 -> EquipmentSlot.FEET;
            default -> null;
        };
        return need == null || wornOn.apply(item) == need;
    }

    /** Where an item is worn: by its equippable part (skinned items), else by its material. */
    static Function<ItemStack, EquipmentSlot> wornOn = LockerMenu::wornOn;

    static Function<Material, EquipmentSlot> materialSlot = Material::getEquipmentSlot;

    /** An item's MMOItems type (RING, AMULET, ...), or null. */
    static Function<ItemStack, String> itemType = LockerMenu::mmoType;

    static String mmoType(ItemStack item) {
        return mythicLib.getAsBoolean() ? io.lumine.mythic.lib.api.item.NBTItem.get(item).getType() : null;
    }

    /** Whether MythicLib (and with it MMOItems types) is there to ask. */
    static java.util.function.BooleanSupplier mythicLib = LockerMenu::mythicLibEnabled;

    static boolean mythicLibEnabled() {
        return Bukkit.getPluginManager().isPluginEnabled("MythicLib");
    }

    static EquipmentSlot wornOn(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        return meta != null && meta.hasEquippable() ? meta.getEquippable().getSlot() : materialSlot.apply(item.getType());
    }

    private void swap(boolean wear) {
        if (!canSwap.test(player)) {
            player.sendMessage("§cLoadouts go on and come off only in a dungeon's entrance room, before its doors open.");
            return;
        }
        LockerService.Result r = wear ? service.wear(player, loadout) : service.takeOff(player);
        player.sendMessage(switch (r) {
            case DONE -> wear ? "§aYou put on loadout " + (loadout + 1) + ". Your own items wait in the locker."
                    : "§aYou are back in your own gear.";
            case ALREADY_WORN -> "§cA loadout is already on: wear your own gear first.";
            case NOT_WORN -> "§7You are already in your own gear.";
            case EMPTY -> "§cLoadout " + (loadout + 1) + " is empty.";
            case CURSOR -> "§cPut down the item you are holding first.";
            case SAVE_FAILED -> wear ? "§cThe locker could not be saved, so nothing changed. Tell staff if this keeps happening."
                    : "§eYou are back in your own gear, but the locker could not be saved. Tell staff.";
            default -> "§cYour dungeon locker can't be used right now. Tell staff if this keeps happening.";
        });
    }
}
