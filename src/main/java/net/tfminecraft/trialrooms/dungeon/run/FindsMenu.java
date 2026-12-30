package net.tfminecraft.trialrooms.dungeon.run;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.tfminecraft.trialrooms.Texts;
import net.tfminecraft.trialrooms.dungeon.locker.ClickMenu;
import net.tfminecraft.trialrooms.dungeon.run.RunRewards.Find;
import net.tfminecraft.tlibs.feedback.Message;

/**
 * The finds screens. Every click is the screen's own; nothing on it can be taken.
 * <ul>
 * <li>{@link Mode#VIEW}: what a player carries (lost if they fall) and what is banked, each with
 * its value, and the run's loot rules;</li>
 * <li>{@link Mode#EXIT}: a treasure room's way out: what comes home anyway, and the finds at risk to
 * pick from, up to what the way out allows; then leave;</li>
 * <li>{@link Mode#INSURE}: in the lobby of a run with gear at stake, the worn pieces and what
 * insuring each costs (one piece; picked again, it is cancelled and the marks come back).</li>
 * </ul>
 */
public final class FindsMenu implements ClickMenu, InventoryHolder {

    public enum Mode { VIEW, EXIT, INSURE }

    static final int INFO = 4;
    /** The marks corner (top right). */
    static final int MARKS = 8;
    static final int FIRST = 9;
    static final int SHOWN = 36;
    static final int CANCEL = 45;
    static final int CONFIRM = 53;

    private final RunManager runs;
    private final Plugin plugin;
    private final Player player;
    private final Mode mode;
    private final Inventory inventory;
    /** Picked finds at risk (EXIT), by index, in the order picked. */
    private final List<Integer> picks = new ArrayList<>();
    private RunFinds.Offer offer;
    private List<RunFinds.Insurable> pieces = List.of();

    public FindsMenu(RunManager runs, Plugin plugin, Player player, Mode mode) {
        this.runs = runs;
        this.plugin = plugin;
        this.player = player;
        this.mode = mode;
        this.inventory = Bukkit.createInventory(this, 54, Texts.menuTitle(mode == Mode.VIEW ? "menu.finds.title"
                : mode == Mode.EXIT ? "menu.exit.title" : "menu.insure.title"));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    List<Integer> picks() {
        return picks;
    }

    public void open() {
        render();
        player.openInventory(inventory);
    }

    void render() {
        inventory.clear();
        if (mode == Mode.VIEW) {
            renderView();
        } else if (mode == Mode.EXIT) {
            renderExit();
        } else {
            renderInsure();
        }
    }

    private void renderView() {
        RunFinds.Held h = runs.heldBy(player);
        if (h == null) {
            return;
        }
        List<Component> info = Texts.lines("menu.finds.info");
        List<Message> rules = runs.lootRules(player);
        rules.forEach(rule -> info.addAll(DifficultyMenu.wrap(rule)));
        if (!rules.isEmpty()) {
            info.add(Component.empty());
        }
        info.addAll(Texts.lines("menu.finds.values", "carried", RunFinds.value(h.carried), "banked", RunFinds.value(h.banked)));
        inventory.setItem(INFO, Texts.icon(new ItemStack(Material.BOOK), info));
        int slot = piles(h.carried, Texts.part("menu.finds.carried"), FIRST);
        piles(h.banked, Texts.part("menu.finds.banked"), slot);
        int carried = marks(h.carried);
        int banked = marks(h.banked);
        if (carried + banked > 0) {
            inventory.setItem(MARKS, marks(carried, banked));
        }
    }

    /**
     * Every item of the finds on its own icon, the same items stacked into one; a find not rolled
     * yet is one icon. Returns the next free slot.
     */
    private int piles(List<Find> finds, Component status, int slot) {
        List<ItemStack> items = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (Find f : finds) {
            if (!f.rolled()) {
                if (slot < FIRST + SHOWN) {
                    inventory.setItem(slot++, find(f, List.of(status), false));
                }
                continue;
            }
            for (ItemStack it : runs.items(f)) {
                int at = indexOfSimilar(items, it);
                if (at < 0) {
                    items.add(it);
                    counts.add(it.getAmount());
                } else {
                    counts.set(at, counts.get(at) + it.getAmount());
                }
            }
        }
        for (int i = 0; i < items.size() && slot < FIRST + SHOWN; i++) {
            ItemStack it = items.get(i).clone();
            int n = counts.get(i);
            it.setAmount(Math.min(n, it.getMaxStackSize()));
            List<Component> add = new ArrayList<>();
            add.add(Component.empty());
            if (n > it.getAmount()) {
                add.add(Texts.part("menu.finds.in-all", "count", n));
            }
            add.add(status);
            inventory.setItem(slot++, lines(it, add, false));
        }
        return slot;
    }

    private static int indexOfSimilar(List<ItemStack> items, ItemStack it) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).isSimilar(it)) {
                return i;
            }
        }
        return -1;
    }

    private static int marks(List<Find> finds) {
        return finds.stream().mapToInt(Find::marks).sum();
    }

    /** The marks corner: carried and banked marks on one icon of their own. */
    private ItemStack marks(int carried, int banked) {
        ItemStack it = markIcon(carried + banked);
        List<Component> lore = Texts.lines("menu.finds.marks");
        if (carried > 0) {
            lore.addAll(Texts.lines("menu.finds.marks-carried", "marks", carried));
        }
        if (banked > 0) {
            lore.addAll(Texts.lines("menu.finds.marks-banked", "marks", banked));
        }
        return Texts.icon(it, lore);
    }

    private ItemStack markIcon(int amount) {
        ItemStack look = runs.markLook();
        ItemStack it = look == null ? new ItemStack(Material.EMERALD) : look.clone();
        it.setAmount(Math.max(1, Math.min(64, amount)));
        return it;
    }

    private void renderExit() {
        offer = runs.exitOffer(player);
        if (offer == null) {
            return;
        }
        int size = offer.atRisk().size();
        picks.removeIf(i -> i >= size); // (a save point since may have banked some of them away)
        int picked = picks.stream().mapToInt(i -> RunFinds.Offer.weight(offer.atRisk().get(i))).sum();
        inventory.setItem(INFO, Texts.icon(new ItemStack(Material.ENDER_EYE), Texts.lines(
                offer.safe().isEmpty() ? "menu.exit.info" : "menu.exit.info-banked", "limit", offer.allowance())));
        int slot = FIRST;
        for (Find f : offer.safe()) {
            if (slot < FIRST + SHOWN) {
                inventory.setItem(slot++, find(f, Texts.lines("menu.exit.safe"), false));
            }
        }
        for (int i = 0; i < offer.atRisk().size() && slot < FIRST + SHOWN; i++) {
            boolean on = picks.contains(i);
            inventory.setItem(slot++, find(offer.atRisk().get(i),
                    Texts.lines(on ? "menu.exit.picked" : "menu.exit.pick"), on));
        }
        inventory.setItem(CANCEL, Texts.icon(new ItemStack(Material.BARRIER), Texts.lines("menu.exit.stay")));
        inventory.setItem(CONFIRM, Texts.icon(new ItemStack(Material.LIME_DYE),
                Texts.lines("menu.exit.leave", "picked", picked, "limit", offer.allowance())));
    }

    private void renderInsure() {
        pieces = runs.insurable(player);
        String insured = runs.insured(player);
        inventory.setItem(INFO, Texts.icon(new ItemStack(Material.SHIELD),
                Texts.lines("menu.insure.info", "marks", Math.max(0, runs.marksOf(player)))));
        if (pieces.isEmpty()) {
            inventory.setItem(FIRST + 4, Texts.icon(new ItemStack(Material.GRAY_DYE), Texts.lines("menu.insure.nothing")));
        }
        int slot = FIRST;
        for (RunFinds.Insurable i : pieces) {
            if (slot < FIRST + SHOWN) {
                boolean on = i.id().equals(insured);
                inventory.setItem(slot++, lines(i.item().clone(), Texts.lines(on ? "menu.insure.insured" : "menu.insure.piece",
                        "value", i.value(), "marks", i.cost()), on));
            }
        }
    }

    @Override
    public void click(int slot, boolean shift) {
        if (mode == Mode.EXIT) {
            clickExit(slot);
        } else if (mode == Mode.INSURE) {
            clickInsure(slot);
        } // (the view is a screen to look at)
    }

    private void clickExit(int slot) {
        if (offer == null) {
            return;
        }
        if (slot == CANCEL) {
            later(player::closeInventory);
            return;
        }
        if (slot == CONFIRM) {
            List<Integer> chosen = List.copyOf(picks);
            later(() -> {
                player.closeInventory();
                Message no = runs.exitWith(player, chosen);
                if (no != null) {
                    no.send(player);
                }
            });
            return;
        }
        int i = slot - FIRST - offer.safe().size();
        if (i < 0 || i >= offer.atRisk().size()) {
            return;
        }
        if (picks.contains(i)) {
            picks.remove(Integer.valueOf(i));
        } else {
            List<Integer> more = new ArrayList<>(picks);
            more.add(i);
            if (!offer.allows(more)) {
                Texts.error("exit.over-limit", "limit", offer.allowance()).send(player);
                return;
            }
            picks.add(i);
        }
        render();
    }

    private void clickInsure(int slot) {
        int i = slot - FIRST;
        if (i < 0 || i >= pieces.size()) {
            return;
        }
        runs.insure(player, pieces.get(i).id()).send(player);
        render();
    }

    /** Closing (or acting on) a screen inside its own click is left to the next tick. */
    private void later(Runnable r) {
        Bukkit.getScheduler().runTask(plugin, r);
    }

    /**
     * One find on one icon (the way out picks whole finds): a single item as itself, several as a
     * bundle listing them, marks alone as marks, anything else by its name.
     */
    private ItemStack find(Find f, List<Component> extra, boolean glint) {
        List<ItemStack> items = f.rolled() ? runs.items(f) : List.of();
        List<Component> lore = new ArrayList<>();
        ItemStack it;
        if (items.size() > 1) {
            it = Texts.icon(new ItemStack(Material.BUNDLE), Texts.lines("menu.finds.spoils"));
            lore.addAll(listed(items));
        } else if (items.size() == 1) {
            it = items.get(0).clone();
        } else if (f.marks() > 0) {
            it = Texts.icon(markIcon(f.marks()), Texts.lines("menu.finds.only-marks", "marks", f.marks()));
        } else {
            it = runs.icon(f).clone();
            lore.addAll(Texts.lines("menu.finds.name", "find", f.label()));
        }
        if (f.marks() > 0 && !items.isEmpty()) {
            lore.addAll(Texts.lines("menu.finds.and-marks", "marks", f.marks()));
        }
        lore.add(Component.empty());
        lore.addAll(Texts.lines("menu.finds.value", "value", f.value()));
        lore.addAll(extra);
        return lines(it, lore, glint);
    }

    /** "3× Frost Shard" lines, the same items counted together. */
    private static List<Component> listed(List<ItemStack> items) {
        java.util.Map<String, Integer> n = new java.util.LinkedHashMap<>();
        items.forEach(i -> n.merge(nameOf(i), i.getAmount(), Integer::sum));
        List<Component> out = new ArrayList<>();
        n.forEach((name, count) -> out.addAll(Texts.lines("menu.finds.listed", "count", count, "item", name)));
        return out;
    }

    static String nameOf(ItemStack it) {
        ItemMeta meta = it.getItemMeta();
        if (meta.hasDisplayName()) {
            return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                    .serialize(meta.displayName());
        }
        String key = it.getType().getKey().getKey().replace('_', ' ');
        return Character.toUpperCase(key.charAt(0)) + key.substring(1);
    }

    /** An item with lines added under its own lore. */
    private static ItemStack lines(ItemStack it, List<Component> add, boolean glint) {
        ItemMeta meta = it.getItemMeta();
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        add.forEach(l -> lore.add(l.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)));
        meta.lore(lore);
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
        it.setItemMeta(meta);
        return it;
    }
}
