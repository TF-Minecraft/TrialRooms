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
import net.tfminecraft.trialrooms.dungeon.load.RecipeLoader;
import net.tfminecraft.trialrooms.dungeon.locker.ClickMenu;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;

/**
 * The gate's difficulty choice: one button per difficulty, with its tier, how much tougher the
 * enemies are and what gear it is meant for. Locked ones say what opens them.
 */
public final class DifficultyMenu implements ClickMenu, InventoryHolder {

    private static final Material[] ICONS = {Material.IRON_SWORD, Material.DIAMOND_SWORD, Material.NETHERITE_SWORD};

    private final RunManager runs;
    private final Plugin plugin;
    private final Player player;
    private final GateStore.Gate gate;
    private final RecipeLoader.Entry entry;
    private final Inventory inventory;

    public DifficultyMenu(RunManager runs, Plugin plugin, Player player, GateStore.Gate gate, RecipeLoader.Entry entry) {
        this.runs = runs;
        this.plugin = plugin;
        this.player = player;
        this.gate = gate;
        this.entry = entry;
        this.inventory = Bukkit.createInventory(this, 27, Texts.menuTitle("menu.difficulty.title"));
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    /** The slot of the i-th difficulty: centred in the middle row, a gap between each. */
    int slot(int i) {
        int n = Math.min(entry.difficulties().size(), 5);
        return 13 - (n - 1) + 2 * i;
    }

    public void open() {
        List<Difficulty> ds = entry.difficulties();
        for (int i = 0; i < ds.size() && i < 5; i++) {
            Difficulty d = ds.get(i);
            boolean open = runs.unlocked(player, gate.recipe(), d);
            List<Component> lore = Texts.lines("menu.difficulty.name", "difficulty", d.name(), "tier", d.tier());
            if (d.health() != 1 || d.damage() != 1) {
                lore.addAll(Texts.lines("menu.difficulty.enemies", "health", d.health(), "damage", d.damage()));
            }
            if (!d.advice().isBlank()) {
                lore.add(Component.empty());
                lore.addAll(wrap("menu.line", d.advice()));
            }
            if (!d.lootRules().isEmpty()) {
                lore.add(Component.empty());
                d.lootRules().forEach(rule -> lore.addAll(wrap(rule)));
            }
            List<WeeklyAffix> weekly = runs.weeklyAffixes(gate.recipe(), d.tier());
            double par = entry.rules().with(d).par();
            Records records = runs.records();
            Records.Clear best = records == null ? null : records.best(gate.recipe(), d.id());
            if (!weekly.isEmpty() || par > 0 || best != null) {
                lore.add(Component.empty());
            }
            if (!weekly.isEmpty()) {
                lore.addAll(Texts.lines("menu.difficulty.week", "affixes",
                        String.join(", ", weekly.stream().map(WeeklyAffix::title).toList())));
            }
            if (par > 0) {
                lore.addAll(Texts.lines("menu.difficulty.par", "time", Records.time((long) (par * 60_000))));
            }
            if (best != null) {
                lore.addAll(Texts.lines("menu.difficulty.record", "time", Records.time(best.millis()),
                        "party", best.party().isBlank() ? String.join(", ", best.names()) : best.party()));
                String mine = records.lastName(player.getUniqueId());
                long own = records.partyBest(gate.recipe(), d.id(), mine);
                if (own >= 0) {
                    lore.addAll(Texts.lines("menu.difficulty.own", "party", mine, "time", Records.time(own)));
                }
            }
            RunRewards.WeeklyStatus weeklyStatus = runs.weeklyStatus(player);
            if (weeklyStatus != null) {
                int usedRuns = weeklyStatus.runsUsed(gate.recipe());
                int runsLimit = weeklyStatus.runsLimit();
                int usedMarks = weeklyStatus.marksUsed();
                int marksLimit = weeklyStatus.marksLimit();
                lore.add(Component.empty());
                lore.addAll(Texts.lines(usedRuns >= runsLimit ? "menu.difficulty.weekly-runs-done" : "menu.difficulty.weekly-runs",
                        "used", usedRuns, "limit", runsLimit));
                lore.addAll(Texts.lines(usedMarks >= marksLimit ? "menu.difficulty.weekly-marks-done" : "menu.difficulty.weekly-marks",
                        "used", usedMarks, "limit", marksLimit));
            }
            if (!open) {
                Difficulty needs = entry.difficulty(d.needs());
                lore.add(Component.empty());
                lore.addAll(Texts.lines("menu.difficulty.locked", "difficulty", needs == null ? d.needs() : needs.name()));
            } else {
                lore.add(Component.empty());
                lore.addAll(Texts.lines("menu.difficulty.enter"));
            }
            inventory.setItem(slot(i), Texts.icon(new ItemStack(open ? ICONS[Math.min(i, ICONS.length - 1)] : Material.BARRIER), lore));
        }
        player.openInventory(inventory);
    }

    /** A rule split into menu lines; one that costs the player something stands out. */
    static List<Component> wrap(Message rule) {
        return wrap(rule.type() == MessageType.WARNING ? "menu.line-warning" : "menu.line", rule.plain());
    }

    /** A long text split into lines of at most 36 characters, each in the look of a key. */
    static List<Component> wrap(String key, String text) {
        List<Component> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (!line.isEmpty() && line.length() + 1 + word.length() > 36) {
                out.addAll(Texts.lines(key, "text", line));
                line.setLength(0);
            }
            line.append(line.isEmpty() ? "" : " ").append(word);
        }
        out.addAll(Texts.lines(key, "text", line));
        return out;
    }

    /** Whether the player is still by the same gate (it may have been removed, or they carried off). */
    boolean stillAtGate() {
        var world = Bukkit.getWorld(gate.world());
        if (!player.isOnline() || world == null || !player.getWorld().equals(world)) {
            return false;
        }
        var block = world.getBlockAt(gate.x(), gate.y(), gate.z());
        return gate.equals(runs.gates().at(block))
                && player.getLocation().distance(block.getLocation().add(0.5, 0.5, 0.5)) <= REACH;
    }

    /** How far from the gate a choice still counts. */
    static final double REACH = 8;

    @Override
    public void click(int slot, boolean shift) {
        List<Difficulty> ds = entry.difficulties();
        for (int i = 0; i < ds.size() && i < 5; i++) {
            if (slot(i) == slot) {
                Difficulty d = ds.get(i);
                if (!runs.unlocked(player, gate.recipe(), d)) {
                    Texts.error("gate.not-open-yet", "difficulty", d.name()).send(player);
                    return;
                }
                // (closing a screen inside its own click is left to the next tick)
                Bukkit.getScheduler().runTask(plugin, () -> {
                    player.closeInventory();
                    if (stillAtGate()) {
                        runs.useGate(player, gate, d.id());
                    } else if (player.isOnline()) {
                        Texts.error("gate.walked-off").send(player);
                    }
                });
                return;
            }
        }
    }
}
