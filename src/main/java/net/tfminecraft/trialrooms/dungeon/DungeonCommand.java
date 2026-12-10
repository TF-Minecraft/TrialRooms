package net.tfminecraft.trialrooms.dungeon;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.trialrooms.dungeon.generator.DungeonLayout;
import net.tfminecraft.trialrooms.dungeon.generator.LayoutMap;
import net.tfminecraft.trialrooms.dungeon.locker.LockerMenu;
import net.tfminecraft.trialrooms.dungeon.locker.LockerService;
import net.tfminecraft.trialrooms.dungeon.loot.DungeonLoot;
import net.tfminecraft.trialrooms.dungeon.run.DungeonRun;
import net.tfminecraft.trialrooms.dungeon.run.GateStore;
import net.tfminecraft.trialrooms.dungeon.run.RunManager;

/**
 * Commands under {@code /tr dungeon}. Staff: {@code map}, {@code preview}, {@code clear},
 * {@code reload} and the run tools; they work from the console too, except that only a player is
 * teleported to a preview. Players: {@code leave}, {@code ready} and {@code locker}.
 */
public final class DungeonCommand {

    static final String USAGE = "§eUsage: /tr dungeon <map|preview|start> <recipe> [seed] | clear | reload | runs"
            + " | end <run> | rooms <run> | allies | gate <add <recipe>|remove|list> | leave | ready | top <dungeon> | stats"
            + " | locker [give <player>] | supplies [give <player> <supply> [amount]] | loot <player> [tier] [rarity|any] [item|gem] | marks <player> <amount>"
            + " | finds | insure | losses <player> | restore <player> <id> | mobtest <mob> [tier] [leader] | attacks";
    static final List<String> SUBCOMMANDS = List.of("map", "preview", "start", "clear", "reload", "runs", "end",
            "rooms", "allies", "gate", "leave", "ready", "name", "locker", "supplies", "loot", "marks", "claim", "top", "stats", "finds", "insure", "sets",
            "mobtest", "attacks",
            "losses", "restore");
    /** What players without the staff permission may use. */
    public static final List<String> PLAYER_SUBCOMMANDS = List.of("leave", "ready", "name", "locker", "supplies", "claim", "top", "stats",
            "sets", "finds", "insure");

    private final DungeonModule module;

    public DungeonCommand(DungeonModule module) {
        this.module = module;
    }

    /** Handles the arguments after {@code dungeon}. */
    public void run(CommandSender sender, String[] args) {
        String sub = args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "map", "preview" -> generate(sender, sub.equals("preview"), args);
            case "start" -> start(sender, args);
            case "runs" -> runs(sender);
            case "end" -> end(sender, args);
            case "rooms" -> rooms(sender, args);
            case "allies" -> sender.sendMessage(module.allyFilter() == null ? "§cThe ally filter is not running."
                    : "§aAlly filter: " + module.allyFilter().report());
            case "gate" -> gate(sender, args);
            case "leave" -> leave(sender);
            case "ready" -> ready(sender);
            case "name" -> {
                if (!(sender instanceof Player p) || args.length < 2
                        || !module.runs().nameParty(p, String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)))) {
                    sender.sendMessage("§cNo gate is waiting for your party's name.");
                }
            }
            case "claim" -> claim(sender);
            case "top" -> top(sender, args);
            case "stats" -> {
                if (sender instanceof Player p) {
                    module.runs().totals(p).forEach(p::sendMessage);
                } else {
                    sender.sendMessage("§cOnly players have dungeon totals.");
                }
            }
            case "locker" -> locker(sender, args);
            case "supplies" -> supplies(sender, args);
            case "loot" -> loot(sender, args);
            case "marks" -> marks(sender, args);
            case "finds", "insure" -> {
                if (!(sender instanceof Player p)) {
                    sender.sendMessage("§cOnly players hold finds.");
                } else if (sub.equals("finds")) {
                    module.runs().openFinds(p);
                } else {
                    module.runs().openInsurance(p);
                }
            }
            case "sets" -> sets(sender);
            case "mobtest" -> mobTest(sender, args);
            case "attacks" -> {
                var a = module.attacks();
                List<String> lines = a == null ? List.of() : a.describe();
                sender.sendMessage("§a" + lines.size() + " enemy attacks under way.");
                lines.forEach(l -> sender.sendMessage("§7" + l));
            }
            case "losses" -> losses(sender, args);
            case "restore" -> restore(sender, args);
            case "clear" -> sender.sendMessage("§aCleared " + module.clearPreviews() + " dungeon previews.");
            case "reload" -> {
                List<String> problems = module.reload();
                sender.sendMessage("§aDungeons reloaded: " + module.kits().size() + " kits, "
                        + module.recipes().size() + " recipes, " + problems.size() + " problems.");
                problems.forEach(p -> sender.sendMessage("§c- " + p));
            }
            default -> sender.sendMessage(USAGE);
        }
    }

    private void generate(CommandSender sender, boolean preview, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(USAGE + " §7(recipes: " + String.join(", ", module.recipes().keySet()) + ")");
            return;
        }
        long seed;
        try {
            seed = args.length > 2 ? Long.parseLong(args[2]) : ThreadLocalRandom.current().nextLong();
        } catch (NumberFormatException e) {
            sender.sendMessage("§cThe seed must be a whole number.");
            return;
        }
        DungeonLayout layout;
        try {
            layout = module.generate(args[1], seed);
        } catch (RuntimeException e) {
            sender.sendMessage("§c" + e.getMessage());
            return;
        }
        sender.sendMessage("§a" + layout.recipeId() + " seed " + seed + ": " + layout.rooms().size()
                + " rooms (attempt " + (layout.attempt() + 1) + ")");
        for (String line : LayoutMap.render(layout)) {
            sender.sendMessage("§f" + line);
        }
        if (!preview) {
            return;
        }
        sender.sendMessage("§7Building the preview...");
        module.preview(layout).whenComplete((arrival, error) -> {
            if (error != null) {
                sender.sendMessage("§cPreview failed: " + error);
                return;
            }
            sender.sendMessage("§aPreview built at " + arrival.getBlockX() + " " + arrival.getBlockY() + " "
                    + arrival.getBlockZ() + " in " + arrival.getWorld().getName() + ".");
            if (sender instanceof Player player) {
                player.teleport(arrival);
            }
        });
    }

    private void start(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 2) {
            sender.sendMessage("§eUsage (in game): /tr dungeon start <recipe> [seed] [difficulty]");
            return;
        }
        try {
            long seed = args.length > 2 ? Long.parseLong(args[2]) : ThreadLocalRandom.current().nextLong();
            module.runs().startRun(p, args[1], seed, args.length > 3 ? args[3] : null);
        } catch (NumberFormatException e) {
            sender.sendMessage("§cThe seed must be a whole number.");
        }
    }

    private void runs(CommandSender sender) {
        List<RunManager.ActiveRun> all = module.runs().runs();
        sender.sendMessage("§a" + all.size() + " dungeon runs.");
        for (RunManager.ActiveRun ar : all) {
            DungeonRun r = ar.run();
            sender.sendMessage("§f" + r.id().toString().substring(0, 8) + " §7" + r.recipeId() + " " + r.state()
                    + ", players " + r.present().size() + ", lives " + r.lives() + ", rooms cleared " + r.roomsCleared());
            for (DungeonRun.Member m : r.members()) {
                sender.sendMessage("§7  member " + m.id() + " " + m.status() + (m.online() ? " online" : " away")
                        + " room " + m.room());
            }
        }
    }

    private void end(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage("§eUsage: /tr dungeon end <run id start>");
            return;
        }
        for (RunManager.ActiveRun ar : module.runs().runs()) {
            if (ar.run().id().toString().startsWith(args[1])) {
                module.runs().end(ar, true, "§cA keeper of the dungeons has closed this run. Your key is returned.");
                sender.sendMessage("§aEnded run " + args[1] + ".");
                return;
            }
        }
        sender.sendMessage("§cNo run starts with " + args[1] + ".");
    }

    /** Each room of a run: type, state, entry and template, for staff and tests. */
    private void rooms(CommandSender sender, String[] args) {
        for (RunManager.ActiveRun ar : module.runs().runs()) {
            if (args.length > 1 && ar.run().id().toString().startsWith(args[1])) {
                DungeonRun r = ar.run();
                for (int i = 0; i < r.layout().rooms().size(); i++) {
                    double[] c = ar.geometry().centre(i);
                    sender.sendMessage("§7room " + i + " " + r.layout().rooms().get(i).node().type() + " " + r.room(i)
                            + " at " + (int) c[0] + " " + (int) c[1] + " " + (int) c[2] + " ("
                            + r.layout().rooms().get(i).template().id() + ")"
                            + (ar.event(i) == null ? "" : " [" + ar.event(i).id() + "]"));
                }
                return;
            }
        }
        sender.sendMessage("§eUsage: /tr dungeon rooms <run id start>");
    }

    private void gate(CommandSender sender, String[] args) {
        String what = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (what.equals("list")) {
            List<GateStore.Gate> gates = module.runs().gates().all();
            sender.sendMessage("§a" + gates.size() + " dungeon gates.");
            gates.forEach(g -> sender.sendMessage("§f" + g.world() + " " + g.x() + " " + g.y() + " " + g.z()
                    + " §7-> " + g.recipe()));
            return;
        }
        if (!(sender instanceof Player p) || !(what.equals("add") && args.length > 2 || what.equals("remove"))) {
            sender.sendMessage("§eUsage (in game, looking at a block): /tr dungeon gate add <recipe> | remove | list");
            return;
        }
        Block block = p.getTargetBlockExact(6);
        if (block == null) {
            sender.sendMessage("§cLook at the gate block (within 6 blocks).");
        } else if (what.equals("remove")) {
            sender.sendMessage(module.runs().gates().remove(block) ? "§aGate removed." : "§cThat block is no gate.");
        } else if (!module.recipes().containsKey(args[2])) {
            sender.sendMessage("§cUnknown recipe: " + args[2]);
        } else {
            module.runs().gates().add(block, args[2]);
            sender.sendMessage("§aThat block is now a gate to " + args[2] + ".");
        }
    }

    private void leave(CommandSender sender) {
        if (sender instanceof Player p && module.runs().leave(p)) {
            p.sendMessage("§7You leave the dungeon.");
        } else if (sender instanceof Player p && module.runs().unqueue(p)) {
            p.sendMessage("§7Your party stops waiting for a dungeon.");
        } else {
            sender.sendMessage("§cYou are not in a dungeon.");
        }
    }

    private void ready(CommandSender sender) {
        if (sender instanceof Player p && module.runs().ready(p)) {
            p.sendMessage("§aYou are ready.");
        } else {
            sender.sendMessage("§cThere is nothing to get ready for: the doors are already open, or you are not in a dungeon.");
        }
    }

    /**
     * The leaderboards: /tr dungeon top lists the dungeons; with a dungeon, each difficulty's record;
     * with a difficulty, its top ten (add "week" for this week's), each with its party on hover.
     */
    private void top(CommandSender sender, String[] args) {
        var records = module.runs().records();
        if (records == null) {
            sender.sendMessage("§cDungeon leaderboards are off.");
            return;
        }
        if (args.length < 2) {
            sender.sendMessage("§eUsage: /tr dungeon top <dungeon> [difficulty] [week]. §7Dungeons: "
                    + String.join(", ", module.recipes().keySet()));
            return;
        }
        var entry = module.recipes().get(args[1]);
        if (entry == null) {
            sender.sendMessage("§cNo dungeon " + args[1] + ".");
            return;
        }
        List<String> difficulties = entry.difficulties().isEmpty() ? java.util.Collections.singletonList(null)
                : entry.difficulties().stream().map(net.tfminecraft.trialrooms.dungeon.run.Difficulty::id).toList();
        if (args.length < 3) {
            sender.sendMessage("§6Records of " + args[1]);
            for (String d : difficulties) {
                var best = records.best(args[1], d);
                String label = d == null ? "Best" : entry.difficulty(d).name();
                sender.sendMessage("§f" + label + ": §7" + (best == null ? "no clears yet"
                        : net.tfminecraft.trialrooms.dungeon.run.Records.time(best.millis()) + " " + who(best)));
            }
            return;
        }
        var difficulty = entry.difficulty(args[2]);
        if (difficulty == null && !entry.difficulties().isEmpty()) {
            sender.sendMessage("§c" + args[1] + " has no difficulty " + args[2] + ".");
            return;
        }
        String d = difficulty == null ? null : difficulty.id();
        boolean week = args.length > 3 && args[3].equalsIgnoreCase("week");
        var board = week ? records.week(args[1], d, module.runs().week()) : records.top(args[1], d);
        sender.sendMessage("§6" + args[1] + (difficulty == null ? "" : ", " + difficulty.name())
                + (week ? ", this week" : "") + (board.isEmpty() ? ": §7no clears yet" : ""));
        java.time.format.DateTimeFormatter day = java.time.format.DateTimeFormatter.ofPattern("d MMM")
                .withZone(java.time.ZoneId.systemDefault());
        for (int i = 0; i < board.size(); i++) {
            var c = board.get(i);
            sender.sendMessage(net.kyori.adventure.text.Component.text((i + 1) + ". "
                    + net.tfminecraft.trialrooms.dungeon.run.Records.time(c.millis()) + " ", net.kyori.adventure.text.format.NamedTextColor.WHITE)
                    .append(net.kyori.adventure.text.Component.text(who(c) + " (" + day.format(java.time.Instant.ofEpochMilli(c.at())) + ")",
                            net.kyori.adventure.text.format.NamedTextColor.GRAY))
                    .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(net.kyori.adventure.text.Component.text(
                            "Party: " + String.join(", ", c.names())))));
        }
    }

    /** A clear's party: its name, or who played it. */
    private static String who(net.tfminecraft.trialrooms.dungeon.run.Records.Clear c) {
        return c.party().isBlank() ? String.join(", ", c.names()) : c.party();
    }

    private void claim(CommandSender sender) {
        if (sender instanceof Player p) {
            module.runs().claim(p);
        } else {
            sender.sendMessage("§cOnly players have things waiting for them.");
        }
    }

    private void locker(CommandSender sender, String[] args) {
        LockerService lockers = module.runs().lockers();
        if (lockers == null) {
            sender.sendMessage("§cDungeon lockers are off.");
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("give")) {
            give(sender, lockers, args);
            return;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly a player has a locker.");
            return;
        }
        new LockerMenu(lockers, p, module.runs()::inLobby, module.rewards()).open();
    }

    private void supplies(CommandSender sender, String[] args) {
        LockerService lockers = module.runs().lockers();
        if (lockers == null) {
            sender.sendMessage("§cDungeon lockers are off.");
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("give")) {
            giveSupplies(sender, lockers, args);
            return;
        }
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly a player has supplies.");
            return;
        }
        new net.tfminecraft.trialrooms.dungeon.supply.SupplyMenu(lockers, p, module::supplies).open();
    }

    /** Staff: puts supplies in a player's locker (for tests and to make up for a loss). */
    private void giveSupplies(CommandSender sender, LockerService lockers, String[] args) {
        if (!sender.hasPermission(RunManager.STAFF_PERMISSION)) {
            sender.sendMessage("§cYou don't have permission to use this command.");
            return;
        }
        if (args.length < 4) {
            sender.sendMessage("§cUsage: /tr dungeon supplies give <player> <supply> [amount]");
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        var supply = module.supplies().supply(args[3]);
        int amount = args.length >= 5 && args[4].matches("\\d{1,4}") ? Integer.parseInt(args[4]) : 1;
        var locker = target == null ? null : lockers.locker(target);
        if (locker == null || supply == null || amount < 1) {
            sender.sendMessage("§cNo such online player with a locker, or no such supply ("
                    + String.join(", ", module.supplies().items().keySet()) + ").");
            return;
        }
        locker.supplies(supply.id(), locker.supplies(supply.id()) + amount);
        sender.sendMessage(lockers.saveLocker(target, locker)
                ? "§aGave " + target.getName() + " " + amount + " " + supply.name() + " (in their locker, not packed)."
                : "§cThe locker could not be saved; nothing changed.");
    }

    /** Staff: files a copy of the item in hand in a player's locker as a dungeon item (until loot drops them). */
    private void give(CommandSender sender, LockerService lockers, String[] args) {
        if (!sender.hasPermission(RunManager.STAFF_PERMISSION)) {
            sender.sendMessage("§cYou don't have permission to use this command.");
            return;
        }
        if (!(sender instanceof Player staff) || staff.getInventory().getItemInMainHand().getType() == Material.AIR) {
            sender.sendMessage("§cHold the item to give.");
            return;
        }
        Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : staff;
        if (target == null) {
            sender.sendMessage("§cNo player " + args[2] + " is online.");
            return;
        }
        String id = lockers.add(target, staff.getInventory().getItemInMainHand());
        sender.sendMessage(id == null ? "§c" + target.getName() + " has no usable locker (no character played?)."
                : "§aA copy is in " + target.getName() + "'s dungeon locker.");
    }

    /** Staff: rolls a dungeon item for a player's class and files it in their locker (until drops come). */
    private void loot(CommandSender sender, String[] args) {
        DungeonLoot loot = module.loot();
        LockerService lockers = module.runs().lockers();
        if (loot == null || lockers == null) {
            sender.sendMessage("§cDungeon loot is off (it needs MMOItems and AdvancedCrafting).");
            return;
        }
        Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1]) : null;
        if (target == null) {
            sender.sendMessage("§cUsage: /tr dungeon loot <player> [tier] [rarity|any] [item|gem|any] [set]");
            return;
        }
        int tier;
        try {
            tier = args.length >= 3 ? Integer.parseInt(args[2]) : 1;
        } catch (NumberFormatException e) {
            sender.sendMessage("§cThe tier must be a whole number.");
            return;
        }
        String rarity = args.length >= 4 && !args[3].equalsIgnoreCase("any") ? args[3] : null;
        boolean gem = args.length >= 5 && args[4].equalsIgnoreCase("gem");
        String base = args.length >= 5 && !args[4].equalsIgnoreCase("any") ? args[4] : null;
        String set = args.length >= 6 ? args[5] : null;
        if (gem && set != null) {
            sender.sendMessage("§cGems belong to no gear set: leave the set out.");
            return;
        }
        var rules = module.rewardRules();
        DungeonLoot.Rolled r = gem && rules != null ? loot.gem(tier, rarity, rules.gemPool(), rules.gemTemplate())
                : set != null ? loot.rollSet(target, tier, rarity, base, set)
                : loot.roll(target, tier, rarity, base);
        if (r.item() == null) {
            sender.sendMessage("§c" + r.problem());
            return;
        }
        String name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(r.item().effectiveName());
        org.bukkit.inventory.ItemStack item = net.tfminecraft.trialrooms.dungeon.loot.DungeonRewards.valued(r.item(), rules, loot.power(tier),
                r.rarity(), gem);
        sender.sendMessage(lockers.add(target, item) == null
                ? "§c" + target.getName() + " has no usable locker (no character played?)."
                : "§a" + name + " is in " + target.getName() + "'s dungeon locker.");
    }

    /** Staff: gives (or with a negative amount takes) dungeon marks, for testing the shop. */
    private void marks(CommandSender sender, String[] args) {
        LockerService lockers = module.runs().lockers();
        Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[1]) : null;
        var locker = target == null || lockers == null ? null : lockers.locker(target);
        if (locker == null) {
            sender.sendMessage("§cUsage: /tr dungeon marks <player> <amount> (the player needs a usable locker)");
            return;
        }
        try {
            locker.marks(locker.marks() + Integer.parseInt(args[2]));
        } catch (NumberFormatException e) {
            sender.sendMessage("§cThe amount must be a whole number.");
            return;
        }
        lockers.saveLocker(target, locker);
        sender.sendMessage("§a" + target.getName() + " has " + locker.marks() + " dungeon marks.");
    }

    /** A player by name, online or known to the server; null when unknown. */
    private static org.bukkit.OfflinePlayer known(String name) {
        Player online = Bukkit.getPlayerExact(name);
        return online != null ? online : Bukkit.getOfflinePlayerIfCached(name);
    }

    /** The set bonuses and traits a player's dungeon gear gives them now. */
    /** Staff: one enemy in front of them to watch its attacks: /tr dungeon mobtest <mob> [tier] [leader]. */
    private void mobTest(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 2) {
            sender.sendMessage("§eUsage (in game): /tr dungeon mobtest <mob> [tier 1-4] [leader]");
            return;
        }
        int tier;
        try {
            tier = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        } catch (NumberFormatException e) {
            sender.sendMessage("§cThe tier must be a whole number.");
            return;
        }
        boolean leader = args.length > 3 && args[3].equalsIgnoreCase("leader");
        org.bukkit.Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(5));
        sender.sendMessage(module.mobTest(args[1], at, tier, leader) == null ? "§cThere is no mob " + args[1] + "."
                : "§a" + args[1] + " at level " + Math.max(1, tier) + (leader ? " as a leader" : "")
                        + ". §7Its attacks show with /tr dungeon attacks.");
    }

    private void sets(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("§cOnly players wear dungeon gear.");
            return;
        }
        List<String> lines = module.gear() == null ? List.of() : module.gear().result(p).lines();
        if (lines.isEmpty()) {
            p.sendMessage("§7No set bonuses: wear dungeon gear in a dungeon.");
            return;
        }
        p.sendMessage("§6Your dungeon gear:");
        lines.forEach(line -> p.sendMessage("§7" + line));
    }

    /** Staff: what a player lost in runs (the latest ten), each with a button to give it back. */
    private void losses(CommandSender sender, String[] args) {
        org.bukkit.OfflinePlayer target = args.length >= 2 ? known(args[1]) : null;
        if (target == null) {
            sender.sendMessage("§cUsage: /tr dungeon losses <player>");
            return;
        }
        List<net.tfminecraft.trialrooms.dungeon.run.FindStore.Loss> all = module.runs().losses(target.getUniqueId());
        if (all.isEmpty()) {
            sender.sendMessage("§7" + args[1] + " has lost nothing in dungeons (that is still logged).");
            return;
        }
        sender.sendMessage("§6Dungeon losses of " + args[1] + " §7(latest last):");
        java.time.format.DateTimeFormatter when = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
                .withZone(java.time.ZoneId.systemDefault());
        for (var l : all.subList(Math.max(0, all.size() - 10), all.size())) {
            net.kyori.adventure.text.Component line = net.kyori.adventure.text.Component.text(
                    "#" + l.id() + " " + when.format(java.time.Instant.ofEpochMilli(l.at())) + " · " + l.recipe()
                            + (l.difficulty().isBlank() ? "" : " " + l.difficulty()) + " · " + l.why() + " · "
                            + l.finds().size() + " finds (value " + l.value() + ")"
                            + (l.gear().isEmpty() ? "" : ", " + l.gear().size() + " worn pieces") + " ",
                    net.kyori.adventure.text.format.NamedTextColor.GRAY)
                    .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(net.kyori.adventure.text.Component.text(
                            String.join("\n", l.finds().stream().map(f -> f.label()).toList())
                                    + (l.detail().isBlank() ? "" : "\n" + l.detail()))));
            sender.sendMessage(l.restored() ? line.append(net.kyori.adventure.text.Component.text("(given back)",
                    net.kyori.adventure.text.format.NamedTextColor.DARK_GREEN))
                    : line.append(net.kyori.adventure.text.Component.text("[Give back]",
                            net.kyori.adventure.text.format.NamedTextColor.GREEN)
                            .clickEvent(net.kyori.adventure.text.event.ClickEvent.suggestCommand(
                                    "/tr dungeon restore " + args[1] + " " + l.id()))));
        }
    }

    /** Staff: gives a logged loss back to the character that lost it. */
    private void restore(CommandSender sender, String[] args) {
        org.bukkit.OfflinePlayer target = args.length >= 3 ? known(args[1]) : null;
        int id;
        try {
            id = args.length >= 3 ? Integer.parseInt(args[2]) : -1;
        } catch (NumberFormatException e) {
            id = -1;
        }
        if (target == null || id < 0) {
            sender.sendMessage("§cUsage: /tr dungeon restore <player> <id> (ids from /tr dungeon losses)");
            return;
        }
        var l = module.runs().restoreLoss(target.getUniqueId(), id);
        sender.sendMessage(l == null ? "§cNo loss #" + id + " to give back (wrong id, or given back already)."
                : "§aLoss #" + id + " given back: it waits for " + args[1]
                        + "'s character that lost it, outside the dungeon.");
    }

    /** Tab completion for the arguments after {@code dungeon}. */
    public List<String> complete(String[] args) {
        if (args.length == 1) {
            return SUBCOMMANDS.stream().filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("locker") || args[0].equalsIgnoreCase("supplies"))) {
            return "give".startsWith(args[1]) ? List.of("give") : List.of();
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("supplies")) {
            return module.supplies().items().keySet().stream().filter(s -> s.startsWith(args[3])).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("gate")) {
            return List.of("add", "remove", "list").stream().filter(s -> s.startsWith(args[1])).toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("gate") && args[1].equalsIgnoreCase("add")) {
            return module.recipes().keySet().stream().filter(s -> s.startsWith(args[2])).toList();
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("map") || args[0].equalsIgnoreCase("preview")
                || args[0].equalsIgnoreCase("start"))) {
            return module.recipes().keySet().stream().filter(s -> s.startsWith(args[1])).toList();
        }
        return List.of();
    }
}
