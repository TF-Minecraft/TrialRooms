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
import net.tfminecraft.trialrooms.Texts;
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
    static final int SHOP_REFORGE = 8;
    static final int OFFERS = 9;
    static final int OWN_GUN = 20;
    static final int OTHER_GUN = 24;
    static final int PARTS = 38;
    static final int PREV = 3;
    static final int NEXT = 6;
    static final int STASH = 27;
    static final int PAGE = 27;
    static final int REFORGE_PREV = 1;
    static final int REFORGE_PICKS = 2;
    static final int REFORGE_NEXT = 6;
    static final int REFORGE_CONFIRM = 7;
    static final int REFORGE_CLEAR = 8;
    static final int REFORGE_STASH = 18;
    static final int REFORGE_PAGE = 36;
    /** Menu slot to inventory slot for a loadout's slots. */
    static final Map<Integer, Integer> LOADOUT_SLOTS = Map.ofEntries(Map.entry(9, 39), Map.entry(10, 38),
            Map.entry(11, 37), Map.entry(12, 36), Map.entry(13, 40), Map.entry(14, 9), Map.entry(15, 10),
            Map.entry(16, 11), Map.entry(17, 12), Map.entry(18, 0), Map.entry(19, 1),
            Map.entry(20, 2), Map.entry(21, 3), Map.entry(22, 4), Map.entry(23, 5), Map.entry(24, 6),
            Map.entry(25, 7), Map.entry(26, 8));
    /** The keys of the slots' names; any other slot is in the hotbar. */
    private static final Map<Integer, String> SLOTS = Map.of(39, "helmet", 38, "chestplate", 37, "leggings",
            36, "boots", 40, "off-hand", 9, "ring", 10, "amulet", 11, "artifact", 12, "artifact");

    private final LockerService service;
    private final Player player;
    private final Predicate<Player> canSwap;
    private final Inventory inventory;
    private final LockerExtras extras;
    private boolean shopping;
    private boolean reforging;
    private boolean reforgePickingTarget;
    private int reforgePage;
    private final List<String> reforgePicks = new ArrayList<>();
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
        this.inventory = Bukkit.createInventory(this, 54, Texts.menuTitle("menu.locker.title"));
    }

    boolean shopping() {
        return shopping;
    }

    boolean reforging() {
        return reforging;
    }

    boolean reforgePickingTarget() {
        return reforgePickingTarget;
    }

    List<String> reforgePicks() {
        return List.copyOf(reforgePicks);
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
            Texts.error("locker.unavailable").send(player);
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
        if (reforging) {
            renderReforge(l);
            return;
        }
        if (trading != null) {
            renderTrade(l);
            return;
        }
        if (extras != null) {
            LockerExtras.WeeklyMarks wm = extras.weeklyMarks(player);
            inventory.setItem(SHOP, wm == null
                    ? button(markIcon(), false, "menu.locker.shop", "marks", l.marks())
                    : button(markIcon(), false, "menu.locker.shop-weekly", "marks", l.marks(), "used", wm.used(), "limit", wm.limit()));
        }
        for (int i = 0; i < Locker.LOADOUTS; i++) {
            boolean worn = l.worn() == i;
            inventory.setItem(i, button(new ItemStack(i == loadout ? Material.WRITABLE_BOOK : Material.BOOK), i == loadout,
                    worn ? "menu.locker.loadout-worn" : "menu.locker.loadout", "loadout", i + 1, "items", l.loadout(i).size()));
        }
        inventory.setItem(WEAR, button(new ItemStack(Material.LIME_DYE), false, "menu.locker.wear", "loadout", loadout + 1));
        inventory.setItem(OWN, button(new ItemStack(Material.CHEST), l.worn() >= 0, "menu.locker.own"));
        inventory.setItem(8, button(new ItemStack(Material.KNOWLEDGE_BOOK), false, "menu.locker.help"));
        Map<Integer, String> slots = l.loadout(loadout);
        LOADOUT_SLOTS.forEach((menuSlot, invSlot) -> {
            String id = slots.get(invSlot);
            inventory.setItem(menuSlot, id == null || l.item(id) == null
                    ? button(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), false, "menu.locker.empty", "slot", slotName(invSlot))
                    : service.show(l, id));
        });
        List<String> ids = new ArrayList<>(l.items().keySet());
        int pages = Math.max(1, (ids.size() + PAGE - 1) / PAGE);
        page = Math.min(page, pages - 1);
        if (page > 0) {
            inventory.setItem(PREV, button(new ItemStack(Material.ARROW), false, "menu.previous-page"));
        }
        if (page < pages - 1) {
            inventory.setItem(NEXT, button(new ItemStack(Material.ARROW), false, "menu.next-page"));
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
        inventory.setItem(BACK, button(new ItemStack(Material.ARROW), false, "menu.locker.back"));
        LockerExtras.WeeklyMarks wm = extras.weeklyMarks(player);
        inventory.setItem(4, wm == null
                ? button(markIcon(), false, "menu.shop.marks", "marks", l.marks())
                : button(markIcon(), false, "menu.shop.marks-weekly", "marks", l.marks(), "used", wm.used(), "limit", wm.limit()));
        LockerExtras.ReforgeInfo rf = extras.reforgeInfo();
        if (rf != null) {
            inventory.setItem(SHOP_REFORGE, button(new ItemStack(Material.ANVIL), false, "menu.shop.reforge",
                    "count", rf.count(), "chance", (int) Math.round(rf.upgradeChance() * 100)));
        }
        int fit = Math.min(offers.size(), 54 - OFFERS);
        for (int i = 0; i < fit; i++) {
            LockerExtras.Offer o = offers.get(i);
            List<Component> lines = Texts.lines("menu.shop.offer", "item", o.name());
            List<String> rarities = new ArrayList<>(o.prices().keySet());
            int shown = Math.min(rarities.size(), 2); // a click and a shift-click
            for (int r = 0; r < shown; r++) {
                lines.addAll(Texts.lines(r == 0 ? "menu.shop.price" : "menu.shop.price-second",
                        "rarity", rarities.get(r), "marks", o.prices().get(rarities.get(r))));
            }
            inventory.setItem(OFFERS + i, Texts.icon(new ItemStack(o.icon()), lines));
        }
    }

    private void shopClick(int slot, boolean shift) {
        if (slot == BACK) {
            shopping = false;
            return;
        }
        if (slot == SHOP_REFORGE && extras.reforgeInfo() != null) {
            shopping = false;
            openReforge();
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
            extras.buy(player, o.id(), rarities.get(pick)).send(player);
        }
    }

    private void openReforge() {
        selected = null;
        trading = null;
        reforging = true;
        reforgePickingTarget = false;
        reforgePage = 0;
        reforgePicks.clear();
    }

    private void pruneReforgePicks(Locker l) {
        reforgePicks.removeIf(id -> l.item(id) == null || l.wornSlots().containsValue(id)
                || extras.reforgeTag(service.show(l, id)) == null);
    }

    private void renderReforge(Locker l) {
        LockerExtras.ReforgeInfo info = extras.reforgeInfo();
        if (info == null) {
            reforging = false;
            render();
            return;
        }
        pruneReforgePicks(l);
        if (reforgePickingTarget && reforgePicks.size() != info.count()) {
            reforgePickingTarget = false;
        }
        if (reforgePickingTarget) {
            renderReforgeTarget(l, info);
            return;
        }
        inventory.setItem(BACK, button(new ItemStack(Material.ARROW), false, "menu.locker.back"));
        int showSlots = Math.min(info.count(), 4);
        for (int i = 0; i < showSlots; i++) {
            inventory.setItem(REFORGE_PICKS + i, i < reforgePicks.size()
                    ? service.show(l, reforgePicks.get(i))
                    : button(new ItemStack(Material.GRAY_STAINED_GLASS_PANE), false, "menu.reforge.slot", "number", i + 1));
        }
        int chance = (int) Math.round(info.upgradeChance() * 100);
        if (reforgePicks.size() == info.count()) {
            boolean gem = extras.reforgeTag(service.show(l, reforgePicks.getFirst())).gem();
            inventory.setItem(REFORGE_CONFIRM, button(new ItemStack(Material.ANVIL), true,
                    gem ? "menu.reforge.confirm-gem" : "menu.reforge.confirm-gear", "count", info.count(), "chance", chance));
        } else {
            inventory.setItem(REFORGE_CONFIRM, button(new ItemStack(Material.ANVIL), false, "menu.reforge.info",
                    "picked", reforgePicks.size(), "count", info.count(), "chance", chance));
        }
        if (!reforgePicks.isEmpty()) {
            inventory.setItem(REFORGE_CLEAR, button(new ItemStack(Material.BARRIER), false, "menu.reforge.clear"));
        }
        List<String> ids = new ArrayList<>(l.items().keySet());
        int pages = Math.max(1, (ids.size() + REFORGE_PAGE - 1) / REFORGE_PAGE);
        reforgePage = Math.min(reforgePage, pages - 1);
        if (reforgePage > 0) {
            inventory.setItem(REFORGE_PREV, button(new ItemStack(Material.ARROW), false, "menu.previous-page"));
        }
        if (reforgePage < pages - 1) {
            inventory.setItem(REFORGE_NEXT, button(new ItemStack(Material.ARROW), false, "menu.next-page"));
        }
        for (int i = 0; i < REFORGE_PAGE && reforgePage * REFORGE_PAGE + i < ids.size(); i++) {
            String id = ids.get(reforgePage * REFORGE_PAGE + i);
            ItemStack shown = service.show(l, id);
            if (reforgePicks.contains(id)) {
                ItemMeta meta = shown.getItemMeta();
                meta.setEnchantmentGlintOverride(true);
                shown.setItemMeta(meta);
            }
            inventory.setItem(REFORGE_STASH + i, shown);
        }
    }

    private void renderReforgeTarget(Locker l, LockerExtras.ReforgeInfo info) {
        offers = extras.reforgeTargets(player);
        inventory.setItem(BACK, button(new ItemStack(Material.ARROW), false, "menu.reforge.back"));
        int minTier = Integer.MAX_VALUE;
        String rarityName = "";
        for (String id : reforgePicks) {
            LockerExtras.ReforgeTag tag = extras.reforgeTag(service.show(l, id));
            minTier = Math.min(minTier, tag.tier());
            rarityName = tag.rarityName();
        }
        inventory.setItem(4, button(new ItemStack(Material.ANVIL), true, "menu.reforge.summary",
                "count", info.count(), "rarity", rarityName, "tier", minTier,
                "chance", (int) Math.round(info.upgradeChance() * 100)));
        int fit = Math.min(offers.size(), 54 - OFFERS);
        for (int i = 0; i < fit; i++) {
            LockerExtras.Offer o = offers.get(i);
            inventory.setItem(OFFERS + i, Texts.icon(new ItemStack(o.icon()), Texts.lines("menu.reforge.target", "item", o.name())));
        }
    }

    private void reforgeClick(Locker l, int slot) {
        LockerExtras.ReforgeInfo info = extras.reforgeInfo();
        if (info == null) {
            reforging = false;
            return;
        }
        pruneReforgePicks(l);
        if (reforgePickingTarget) {
            if (slot == BACK) {
                reforgePickingTarget = false;
                return;
            }
            int at = slot - OFFERS;
            if (at >= 0 && at < offers.size()) {
                LockerExtras.ReforgeResult res = extras.reforge(player, List.copyOf(reforgePicks), offers.get(at).id());
                res.message().send(player);
                if (res.ok()) {
                    reforgePicks.clear();
                    reforgePickingTarget = false;
                }
            }
            return;
        }
        if (slot == BACK) {
            reforging = false;
            reforgePicks.clear();
        } else if (slot == REFORGE_PREV) {
            reforgePage = Math.max(0, reforgePage - 1);
        } else if (slot == REFORGE_NEXT) {
            reforgePage++;
        } else if (slot == REFORGE_CLEAR) {
            reforgePicks.clear();
        } else if (slot < REFORGE_PICKS + 4) {
            int idx = slot - REFORGE_PICKS;
            if (idx < reforgePicks.size()) {
                reforgePicks.remove(idx);
            }
        } else if (slot == REFORGE_CONFIRM && reforgePicks.size() == info.count()) {
            if (extras.reforgeTag(service.show(l, reforgePicks.getFirst())).gem()) {
                LockerExtras.ReforgeResult res = extras.reforge(player, List.copyOf(reforgePicks), null);
                res.message().send(player);
                if (res.ok()) {
                    reforgePicks.clear();
                }
            } else {
                reforgePickingTarget = true;
            }
        } else if (slot >= REFORGE_STASH) {
            List<String> ids = new ArrayList<>(l.items().keySet());
            int at = reforgePage * REFORGE_PAGE + slot - REFORGE_STASH;
            if (at < ids.size()) {
                toggleReforgePick(l, info, ids.get(at));
            }
        }
    }

    private void toggleReforgePick(Locker l, LockerExtras.ReforgeInfo info, String id) {
        if (reforgePicks.remove(id)) {
            return;
        }
        if (reforgePicks.size() >= info.count()) {
            Texts.error("reforge.full", "count", info.count()).send(player);
            return;
        }
        if (l.wornSlots().containsValue(id)) {
            Texts.error("trade.worn").send(player);
            return;
        }
        LockerExtras.ReforgeTag tag = extras.reforgeTag(service.show(l, id));
        if (tag == null) {
            Texts.error("reforge.not-eligible").send(player);
            return;
        }
        if (!reforgePicks.isEmpty()) {
            LockerExtras.ReforgeTag first = extras.reforgeTag(service.show(l, reforgePicks.getFirst()));
            if (tag.gem() != first.gem() || !tag.rarityId().equals(first.rarityId())) {
                Texts.error("reforge.mismatch").send(player);
                return;
            }
        }
        reforgePicks.add(id);
    }

    private void renderTrade(Locker l) {
        parts = extras.parts(player, selected, trading);
        inventory.setItem(BACK, button(new ItemStack(Material.ARROW), false, "menu.locker.back"));
        inventory.setItem(4, button(new ItemStack(Material.ANVIL), false, "menu.trade.help"));
        if (parts.isEmpty()) { // a gun went away under the menu
            return;
        }
        inventory.setItem(OWN_GUN, service.show(l, selected));
        inventory.setItem(OTHER_GUN, service.show(l, trading));
        for (int i = 0; i < parts.size(); i++) {
            LockerExtras.Part p = parts.get(i);
            inventory.setItem(PARTS + i, button(new ItemStack(Material.CROSSBOW), false, "menu.trade.part",
                    "part", p.slot(), "own", p.own(), "other", p.other()));
        }
    }

    private void tradeClick(int slot) {
        int at = slot - PARTS;
        if (slot == BACK) {
            trading = null;
        } else if (at >= 0 && at < parts.size()) {
            extras.trade(player, selected, trading, parts.get(at).slot()).send(player);
        }
    }

    /** The mark's art, or an emerald without it. */
    private ItemStack markIcon() {
        ItemStack look = extras.markLook();
        return look == null ? new ItemStack(Material.EMERALD) : look.clone();
    }

    /** What an empty loadout slot is called. */
    private static String slotName(int invSlot) {
        String key = SLOTS.get(invSlot);
        return key == null ? Texts.word("slot.hotbar-numbered", "number", invSlot + 1) : Texts.word("slot." + key);
    }

    private static ItemStack button(ItemStack it, boolean glint, String key, Object... values) {
        Texts.icon(it, Texts.lines(key, values));
        ItemMeta meta = it.getItemMeta();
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
        } else if (reforging) {
            reforgeClick(l, slot);
        } else if (trading != null) {
            tradeClick(slot);
        } else if (slot == SHOP && extras != null) {
            if (shift && extras.reforgeInfo() != null) {
                openReforge();
            } else {
                shopping = true;
            }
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
            extras.socket(player, selected, id).send(player);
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

    public static boolean gem(ItemStack item) {
        return isGem.test(item);
    }

    /** Whether an item is a gem: it carries a gem colour (gem templates come in more than one MMOItems type). */
    static Predicate<ItemStack> isGem = LockerMenu::mmoGem;

    static boolean mmoGem(ItemStack item) {
        return mythicLib.getAsBoolean() && io.lumine.mythic.lib.api.item.NBTItem.get(item).hasTag("MMOITEMS_GEM_COLOR");
    }

    private void slotClick(Locker l, int invSlot) {
        if (l.worn() >= 0) {
            Texts.error("loadout.worn-first").send(player);
            return;
        }
        if (selected == null) {
            l.unassign(loadout, invSlot);
        } else {
            ItemStack item = service.show(l, selected);
            if (!fits(item, invSlot)) {
                Texts.error("loadout.wrong-slot", "slot", Texts.word("slot." + SLOTS.getOrDefault(invSlot, "hotbar")).toLowerCase(java.util.Locale.ROOT)).send(player);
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
            Texts.error("loadout.not-here").send(player);
            return;
        }
        LockerService.Result r = wear ? service.wear(player, loadout) : service.takeOff(player);
        (switch (r) {
            case DONE -> wear ? Texts.success("loadout.worn", "loadout", (loadout + 1))
                    : Texts.success("loadout.own-gear");
            case ALREADY_WORN -> Texts.error("loadout.already-worn");
            case NOT_WORN -> Texts.info("loadout.already-own");
            case EMPTY -> Texts.error("loadout.empty", "loadout", (loadout + 1));
            case CURSOR -> Texts.error("loadout.cursor");
            case SAVE_FAILED -> wear ? Texts.error("loadout.not-saved")
                    : Texts.warning("loadout.own-not-saved");
            default -> Texts.error("loadout.no-locker");
        }).send(player);
    }
}
