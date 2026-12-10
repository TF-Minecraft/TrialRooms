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
import net.tfminecraft.trialrooms.dungeon.locker.ClickMenu;
import net.tfminecraft.trialrooms.dungeon.run.RunRewards.Find;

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
        this.inventory = Bukkit.createInventory(this, 54, Component.text(mode == Mode.VIEW ? "Your finds"
                : mode == Mode.EXIT ? "The way out: pick your finds" : "Insure a worn piece"));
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
        List<String> info = new ArrayList<>();
        runs.lootRules(player).forEach(rule -> info.addAll(DifficultyMenu.wrap(rule.startsWith("Your worn") ? "§c" : "§7", rule)));
        if (!info.isEmpty()) {
            info.add("");
        }
        info.add("§7Carried value: §f" + RunFinds.value(h.carried));
        info.add("§7Banked value: §f" + RunFinds.value(h.banked));
        inventory.setItem(INFO, button(Material.BOOK, "Your finds", info));
        int slot = piles(h.carried, "§c✖ Carried: lost if you fall", FIRST);
        piles(h.banked, "§a✔ Banked: safe", slot);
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
    private int piles(List<Find> finds, String status, int slot) {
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
            List<String> add = new ArrayList<>();
            add.add("");
            if (n > it.getAmount()) {
                add.add("§7" + n + " in all");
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
        List<String> lore = new ArrayList<>();
        if (carried > 0) {
            lore.add("§7Carried: §f" + carried + " §c· lost if you fall");
        }
        if (banked > 0) {
            lore.add("§7Banked: §f" + banked);
        }
        return named(it, "§bDungeon marks", lore);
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
        inventory.setItem(INFO, button(Material.ENDER_EYE, "The way out", List.of(
                "§7Leave alone, right now. You take home:",
                offer.safe().isEmpty() ? "§f· only the finds you pick" : "§f· your banked finds",
                offer.safe().isEmpty() ? "" : "§f· the finds you pick",
                "§7Pick up to §fvalue " + offer.allowance() + "§7: half of",
                "§7what you'd lose, or your best find.",
                "§7The rest stays behind.")));
        int slot = FIRST;
        for (Find f : offer.safe()) {
            if (slot < FIRST + SHOWN) {
                inventory.setItem(slot++, find(f, List.of("§aComes home"), false));
            }
        }
        for (int i = 0; i < offer.atRisk().size() && slot < FIRST + SHOWN; i++) {
            boolean on = picks.contains(i);
            inventory.setItem(slot++, find(offer.atRisk().get(i),
                    List.of(on ? "§bPicked §7· click to put it back" : "§eClick to take it"), on));
        }
        inventory.setItem(CANCEL, button(Material.BARRIER, "Stay", List.of("§7Close this and stay in the run")));
        inventory.setItem(CONFIRM, button(Material.LIME_DYE, "Leave now", List.of(
                "§7Picked: §fvalue " + picked + " §7of §f" + offer.allowance())));
    }

    private void renderInsure() {
        pieces = runs.insurable(player);
        String insured = runs.insured(player);
        inventory.setItem(INFO, button(Material.SHIELD, "Insurance", List.of(
                "§cYour worn dungeon gear is at stake.",
                "§7Insure one piece: if you fall,",
                "§7that piece is spared.",
                "§7Pick it again to cancel: the",
                "§7marks come back.",
                "",
                "§7Your marks: §b" + Math.max(0, runs.marksOf(player)))));
        if (pieces.isEmpty()) {
            inventory.setItem(FIRST + 4, button(Material.GRAY_DYE, "Nothing worn",
                    List.of("§7Put on a loadout in the locker first.")));
        }
        int slot = FIRST;
        for (RunFinds.Insurable i : pieces) {
            if (slot < FIRST + SHOWN) {
                boolean on = i.id().equals(insured);
                inventory.setItem(slot++, lines(i.item().clone(), List.of("§7Value: §f" + i.value(),
                        on ? "§bInsured §7· click to cancel" : "§eClick: §7insure for §b" + i.cost() + " marks"), on));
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
                String no = runs.exitWith(player, chosen);
                if (no != null) {
                    player.sendMessage(no);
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
                player.sendMessage("§cThat goes past what the way out lets you take (" + offer.allowance() + ").");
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
        player.sendMessage(runs.insure(player, pieces.get(i).id()));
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
    private ItemStack find(Find f, List<String> extra, boolean glint) {
        List<ItemStack> items = f.rolled() ? runs.items(f) : List.of();
        List<String> lore = new ArrayList<>();
        ItemStack it;
        if (items.size() > 1) {
            it = named(new ItemStack(Material.BUNDLE), "§fRoom spoils", List.of());
            lore.addAll(listed(items));
        } else if (items.size() == 1) {
            it = items.get(0).clone();
        } else if (f.marks() > 0) {
            it = named(markIcon(f.marks()), "§b" + f.marks() + " dungeon marks", List.of());
        } else {
            it = runs.icon(f).clone();
            lore.add("§f" + f.label());
        }
        if (f.marks() > 0 && !items.isEmpty()) {
            lore.add("§b+" + f.marks() + " dungeon marks");
        }
        lore.add("");
        lore.add("§7Value " + f.value());
        lore.addAll(extra);
        return lines(it, lore, glint);
    }

    /** "3× Frost Shard" lines, the same items counted together. */
    private static List<String> listed(List<ItemStack> items) {
        java.util.Map<String, Integer> n = new java.util.LinkedHashMap<>();
        items.forEach(i -> n.merge(nameOf(i), i.getAmount(), Integer::sum));
        List<String> out = new ArrayList<>();
        n.forEach((name, count) -> out.add("§f" + count + "× " + name));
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

    private static ItemStack named(ItemStack it, String name, List<String> lore) {
        ItemMeta meta = it.getItemMeta();
        meta.displayName(legacy(name));
        meta.lore(null);
        it.setItemMeta(meta);
        return lines(it, lore, false);
    }

    private static Component legacy(String line) {
        return net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection()
                .deserialize(line).decoration(TextDecoration.ITALIC, false);
    }

    /** An item with lines added under its own lore. */
    private static ItemStack lines(ItemStack it, List<String> add, boolean glint) {
        ItemMeta meta = it.getItemMeta();
        List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
        add.forEach(l -> lore.add(legacy(l)));
        meta.lore(lore);
        if (glint) {
            meta.setEnchantmentGlintOverride(true);
        }
        it.setItemMeta(meta);
        return it;
    }

    private static ItemStack button(Material type, String name, List<String> lore) {
        ItemStack it = new ItemStack(type);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore.stream().map(l -> (Component) legacy(l).colorIfAbsent(NamedTextColor.GRAY)).toList());
        it.setItemMeta(meta);
        return it;
    }
}
