package net.tfminecraft.trialrooms.dungeon;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import net.tfminecraft.trialrooms.Texts;
import net.tfminecraft.trialrooms.dungeon.generator.DungeonLayout;
import net.tfminecraft.trialrooms.dungeon.generator.LayoutMap;
import net.tfminecraft.trialrooms.dungeon.locker.LockerMenu;
import net.tfminecraft.trialrooms.dungeon.locker.LockerService;
import net.tfminecraft.trialrooms.dungeon.loot.DungeonLoot;
import net.tfminecraft.trialrooms.dungeon.run.DungeonRun;
import net.tfminecraft.trialrooms.dungeon.run.GateStore;
import net.tfminecraft.trialrooms.dungeon.run.RunManager;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;

/**
 * Commands under {@code /tr dungeon}. Staff: {@code map}, {@code preview}, {@code clear},
 * {@code reload} and the run tools; they work from the console too, except that only a player is
 * teleported to a preview. Players: {@code leave}, {@code ready} and {@code locker}.
 */
public final class DungeonCommand {


    static final List<String> SUBCOMMANDS = List.of("map", "preview", "start", "clear", "reload", "runs", "end",
            "rooms", "allies", "gate", "leave", "ready", "name", "locker", "supplies", "loot", "marks", "claim", "top", "stats", "finds", "insure", "sets",
            "mobtest", "attacks",
            "losses", "restore", "owe");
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
            case "allies" -> (module.allyFilter() == null ? Texts.staff("staff.allies-off")
                    : Texts.staff("staff.allies", "report", module.allyFilter().report())).send(sender);
            case "gate" -> gate(sender, args);
            case "leave" -> leave(sender);
            case "ready" -> ready(sender);
            case "name" -> {
                if (!(sender instanceof Player p) || args.length < 2
                        || !module.runs().nameParty(p, String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length)))) {
                    Texts.error("party.not-asked").send(sender);
                }
            }
            case "claim" -> claim(sender);
            case "top" -> top(sender, args);
            case "stats" -> {
                if (sender instanceof Player p) {
                    module.runs().totals(p).forEach(line -> line.send(p));
                } else {
                    Texts.error("command.players-only").send(sender);
                }
            }
            case "locker" -> locker(sender, args);
            case "supplies" -> supplies(sender, args);
            case "loot" -> loot(sender, args);
            case "marks" -> marks(sender, args);
            case "finds", "insure" -> {
                if (!(sender instanceof Player p)) {
                    Texts.error("command.players-only").send(sender);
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
                Texts.staff("staff.attacks", "count", lines.size()).send(sender);
                lines.forEach(l -> Texts.list("staff.line", "text", l).send(sender));
            }
            case "losses" -> losses(sender, args);
            case "restore" -> restore(sender, args);
            case "owe" -> owe(sender, args);
            case "clear" -> Texts.staff("staff.cleared", "count", module.clearPreviews()).send(sender);
            case "reload" -> {
                List<String> problems = module.reload();
                Texts.staff("staff.reloaded", "kits", module.kits().size(), "recipes", module.recipes().size(), "problems", problems.size()).send(sender);
                problems.forEach(p -> Texts.list("staff.problem", "problem", p).send(sender));
            }
            default -> Texts.usage("usage.all").send(sender);
        }
    }

    private void generate(CommandSender sender, boolean preview, String[] args) {
        if (args.length < 2) {
            Texts.usage("usage.map", "recipes", String.join(", ", module.recipes().keySet())).send(sender);
            return;
        }
        long seed;
        try {
            seed = args.length > 2 ? Long.parseLong(args[2]) : ThreadLocalRandom.current().nextLong();
        } catch (NumberFormatException e) {
            Texts.error("staff.bad-seed").send(sender);
            return;
        }
        DungeonLayout layout;
        try {
            layout = module.generate(args[1], seed);
        } catch (RuntimeException e) {
            Texts.error("staff.failed", "problem", e.getMessage()).send(sender);
            return;
        }
        Texts.staff("staff.layout", "recipe", layout.recipeId(), "seed", seed, "rooms", layout.rooms().size(), "attempt", (layout.attempt() + 1)).send(sender);
        for (String line : LayoutMap.render(layout)) {
            Texts.list("staff.map-line", "line", line).send(sender);
        }
        if (!preview) {
            return;
        }
        Texts.staff("staff.preview-building").send(sender);
        module.preview(layout).whenComplete((arrival, error) -> {
            if (error != null) {
                Texts.staff("staff.preview-failed", "problem", error).send(sender);
                return;
            }
            Texts.staff("staff.preview-built", "x", arrival.getBlockX(), "y", arrival.getBlockY(), "z", arrival.getBlockZ(), "world", arrival.getWorld().getName()).send(sender);
            if (sender instanceof Player player) {
                player.teleport(arrival);
            }
        });
    }

    private void start(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p) || args.length < 2) {
            Texts.usage("usage.start").send(sender);
            return;
        }
        try {
            long seed = args.length > 2 ? Long.parseLong(args[2]) : ThreadLocalRandom.current().nextLong();
            module.runs().startRun(p, args[1], seed, args.length > 3 ? args[3] : null);
        } catch (NumberFormatException e) {
            Texts.error("staff.bad-seed").send(sender);
        }
    }

    private void runs(CommandSender sender) {
        List<RunManager.ActiveRun> all = module.runs().runs();
        Texts.staff("staff.runs", "count", all.size()).send(sender);
        for (RunManager.ActiveRun ar : all) {
            DungeonRun r = ar.run();
            Texts.list("staff.run", "id", r.id().toString().substring(0, 8), "recipe", r.recipeId(), "state", r.state(), "players", r.present().size(), "lives", r.lives(), "rooms", r.roomsCleared()).send(sender);
            for (DungeonRun.Member m : r.members()) {
                Texts.list(m.online() ? "staff.member" : "staff.member-away", "player", playerName(m.id()), "state", m.status(),
                        "room", m.room()).send(sender);
            }
        }
    }

    /** A player's name, or their id when the server never saw them. */
    private static String playerName(java.util.UUID id) {
        return java.util.Objects.requireNonNullElse(Bukkit.getOfflinePlayer(id).getName(), id.toString());
    }

    private void end(CommandSender sender, String[] args) {
        if (args.length < 2) {
            Texts.usage("usage.end").send(sender);
            return;
        }
        for (RunManager.ActiveRun ar : module.runs().runs()) {
            if (ar.run().id().toString().startsWith(args[1])) {
                module.runs().end(ar, true, Texts.warning("run.ended-by-staff"));
                Texts.staff("staff.ended", "id", args[1]).send(sender);
                return;
            }
        }
        Texts.error("staff.no-run", "id", args[1]).send(sender);
    }

    /** Each room of a run: type, state, entry and template, for staff and tests. */
    private void rooms(CommandSender sender, String[] args) {
        for (RunManager.ActiveRun ar : module.runs().runs()) {
            if (args.length > 1 && ar.run().id().toString().startsWith(args[1])) {
                DungeonRun r = ar.run();
                for (int i = 0; i < r.layout().rooms().size(); i++) {
                    double[] c = ar.geometry().centre(i);
                    Texts.list("staff.room", "room", i, "type", r.layout().rooms().get(i).node().type(), "state", r.room(i),
                            "x", (int) c[0], "y", (int) c[1], "z", (int) c[2], "template", r.layout().rooms().get(i).template().id(),
                            "event", ar.event(i) == null ? "" : " [" + ar.event(i).id() + "]").send(sender);
                }
                return;
            }
        }
        Texts.usage("usage.rooms").send(sender);
    }

    private void gate(CommandSender sender, String[] args) {
        String what = args.length < 2 ? "" : args[1].toLowerCase(Locale.ROOT);
        if (what.equals("list")) {
            List<GateStore.Gate> gates = module.runs().gates().all();
            Texts.staff("staff.gates", "count", gates.size()).send(sender);
            gates.forEach(g -> Texts.list("staff.gate", "world", g.world(), "x", g.x(), "y", g.y(), "z", g.z(), "recipe", g.recipe()).send(sender));
            return;
        }
        if (!(sender instanceof Player p) || !(what.equals("add") && args.length > 2 || what.equals("remove"))) {
            Texts.usage("usage.gate").send(sender);
            return;
        }
        Block block = p.getTargetBlockExact(6);
        if (block == null) {
            Texts.error("staff.gate-look").send(sender);
        } else if (what.equals("remove")) {
            (module.runs().gates().remove(block) ? Texts.staff("staff.gate-removed") : Texts.error("staff.gate-none")).send(sender);
        } else if (!module.recipes().containsKey(args[2])) {
            Texts.error("staff.unknown-recipe", "recipe", args[2]).send(sender);
        } else {
            module.runs().gates().add(block, args[2]);
            Texts.staff("staff.gate-added", "recipe", args[2]).send(sender);
        }
    }

    private void leave(CommandSender sender) {
        if (sender instanceof Player p && module.runs().leave(p)) {
            Texts.info("run.leave").send(p);
        } else if (sender instanceof Player p && module.runs().unqueue(p)) {
            Texts.info("queue.left").send(p);
        } else {
            Texts.error("run.not-in").send(sender);
        }
    }

    private void ready(CommandSender sender) {
        if (sender instanceof Player p && module.runs().ready(p)) {
            Texts.success("run.you-ready").send(p);
        } else {
            Texts.error("run.not-ready").send(sender);
        }
    }

    /**
     * The leaderboards: /tr dungeon top lists the dungeons; with a dungeon, each difficulty's record;
     * with a difficulty, its top ten (add "week" for this week's), each with its party on hover.
     */
    private void top(CommandSender sender, String[] args) {
        var records = module.runs().records();
        if (records == null) {
            Texts.error("command.top-off").send(sender);
            return;
        }
        if (args.length < 2) {
            Texts.usage("usage.top", "dungeons", String.join(", ", module.recipes().keySet())).send(sender);
            return;
        }
        var entry = module.recipes().get(args[1]);
        if (entry == null) {
            Texts.error("records.no-dungeon", "dungeon", args[1]).send(sender);
            return;
        }
        List<String> difficulties = entry.difficulties().isEmpty() ? java.util.Collections.singletonList(null)
                : entry.difficulties().stream().map(net.tfminecraft.trialrooms.dungeon.run.Difficulty::id).toList();
        if (args.length < 3) {
            Texts.list("records.header", "dungeon", args[1]).send(sender);
            for (String d : difficulties) {
                var best = records.best(args[1], d);
                String label = d == null ? Texts.word("records.best") : entry.difficulty(d).name();
                (best == null ? Texts.list("records.none-yet", "difficulty", label)
                        : Texts.list("records.of", "difficulty", label,
                                "time", net.tfminecraft.trialrooms.dungeon.run.Records.time(best.millis()), "party", who(best))).send(sender);
            }
            return;
        }
        var difficulty = entry.difficulty(args[2]);
        if (difficulty == null && !entry.difficulties().isEmpty()) {
            Texts.error("records.no-difficulty", "dungeon", args[1], "difficulty", args[2]).send(sender);
            return;
        }
        String d = difficulty == null ? null : difficulty.id();
        boolean week = args.length > 3 && args[3].equalsIgnoreCase("week");
        var board = week ? records.week(args[1], d, module.runs().week()) : records.top(args[1], d);
        Texts.list("records.board", "dungeon", args[1],
                "difficulty", difficulty == null ? "" : ", " + difficulty.name(),
                "week", week ? Texts.word("records.this-week") : "",
                "empty", board.isEmpty() ? Texts.part("records.board-empty") : Component.empty()).send(sender);
        java.time.format.DateTimeFormatter day = java.time.format.DateTimeFormatter.ofPattern("d MMM")
                .withZone(java.time.ZoneId.systemDefault());
        for (int i = 0; i < board.size(); i++) {
            var c = board.get(i);
            Texts.list("records.entry", "place", i + 1, "time", net.tfminecraft.trialrooms.dungeon.run.Records.time(c.millis()),
                    "party", Component.text(who(c)).hoverEvent(HoverEvent.showText(
                            Texts.part("records.party", "names", String.join(", ", c.names())))),
                    "day", day.format(java.time.Instant.ofEpochMilli(c.at()))).send(sender);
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
            Texts.error("command.players-only").send(sender);
        }
    }

    private void locker(CommandSender sender, String[] args) {
        LockerService lockers = module.runs().lockers();
        if (lockers == null) {
            Texts.error("command.locker-off").send(sender);
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("give")) {
            give(sender, lockers, args);
            return;
        }
        if (!(sender instanceof Player p)) {
            Texts.error("command.players-only").send(sender);
            return;
        }
        new LockerMenu(lockers, p, module.runs()::inLobby, module.rewards()).open();
    }

    private void supplies(CommandSender sender, String[] args) {
        LockerService lockers = module.runs().lockers();
        if (lockers == null) {
            Texts.error("command.locker-off").send(sender);
            return;
        }
        if (args.length >= 2 && args[1].equalsIgnoreCase("give")) {
            giveSupplies(sender, lockers, args);
            return;
        }
        if (!(sender instanceof Player p)) {
            Texts.error("command.players-only").send(sender);
            return;
        }
        new net.tfminecraft.trialrooms.dungeon.supply.SupplyMenu(lockers, p, module::supplies).open();
    }

    /** Staff: puts supplies in a player's locker (for tests and to make up for a loss). */
    private void giveSupplies(CommandSender sender, LockerService lockers, String[] args) {
        if (!sender.hasPermission(RunManager.STAFF_PERMISSION)) {
            Texts.error("command.no-permission").send(sender);
            return;
        }
        if (args.length < 4) {
            Texts.usage("usage.supplies").send(sender);
            return;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        var supply = module.supplies().supply(args[3]);
        int amount = args.length >= 5 && args[4].matches("\\d{1,4}") ? Integer.parseInt(args[4]) : 1;
        var locker = target == null ? null : lockers.locker(target);
        if (locker == null || supply == null || amount < 1) {
            Texts.error("staff.no-supply", "supplies", String.join(", ", module.supplies().items().keySet())).send(sender);
            return;
        }
        locker.supplies(supply.id(), locker.supplies(supply.id()) + amount);
        (lockers.saveLocker(target, locker)
                ? Texts.staff("staff.supplies-given", "player", target.getName(), "amount", amount, "supply", supply.name())
                : Texts.error("staff.not-saved")).send(sender);
    }

    /** Staff: files a copy of the item in hand in a player's locker as a dungeon item (until loot drops them). */
    private void give(CommandSender sender, LockerService lockers, String[] args) {
        if (!sender.hasPermission(RunManager.STAFF_PERMISSION)) {
            Texts.error("command.no-permission").send(sender);
            return;
        }
        if (!(sender instanceof Player staff) || staff.getInventory().getItemInMainHand().getType() == Material.AIR) {
            Texts.error("staff.hold-item").send(sender);
            return;
        }
        Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[2]) : staff;
        if (target == null) {
            Texts.error("staff.offline", "player", args[2]).send(sender);
            return;
        }
        String id = lockers.add(target, staff.getInventory().getItemInMainHand());
        (id == null ? Texts.error("staff.no-locker", "player", target.getName())
                : Texts.staff("staff.item-given", "player", target.getName())).send(sender);
    }

    /** Staff: rolls a dungeon item for a player's class and files it in their locker (until drops come). */
    private void loot(CommandSender sender, String[] args) {
        DungeonLoot loot = module.loot();
        LockerService lockers = module.runs().lockers();
        if (loot == null || lockers == null) {
            Texts.error("staff.loot-off").send(sender);
            return;
        }
        Player target = args.length >= 2 ? Bukkit.getPlayerExact(args[1]) : null;
        if (target == null) {
            Texts.usage("usage.loot").send(sender);
            return;
        }
        int tier;
        try {
            tier = args.length >= 3 ? Integer.parseInt(args[2]) : 1;
        } catch (NumberFormatException e) {
            Texts.error("staff.bad-tier").send(sender);
            return;
        }
        String rarity = args.length >= 4 && !args[3].equalsIgnoreCase("any") ? args[3] : null;
        boolean gem = args.length >= 5 && args[4].equalsIgnoreCase("gem");
        String base = args.length >= 5 && !args[4].equalsIgnoreCase("any") ? args[4] : null;
        String set = args.length >= 6 ? args[5] : null;
        if (gem && set != null) {
            Texts.error("staff.gem-set").send(sender);
            return;
        }
        var rules = module.rewardRules();
        DungeonLoot.Rolled r = gem && rules != null ? loot.gem(target, tier, 0, rarity, rules.gemPool(), rules.gemTemplate())
                : set != null ? loot.rollSet(target, tier, rarity, base, set)
                : loot.roll(target, tier, rarity, base);
        if (r.item() == null) {
            Texts.error("staff.failed", "problem", r.problem()).send(sender);
            return;
        }
        String name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(r.item().effectiveName());
        org.bukkit.inventory.ItemStack item = net.tfminecraft.trialrooms.dungeon.loot.DungeonRewards.valued(r.item(), rules, loot.power(tier),
                r.rarity(), gem);
        (lockers.add(target, item) == null
                ? Texts.error("staff.no-locker", "player", target.getName())
                : Texts.staff("staff.loot-given", "item", name, "player", target.getName())).send(sender);
    }

    /** Staff: gives (or with a negative amount takes) dungeon marks, for testing the shop. */
    private void marks(CommandSender sender, String[] args) {
        LockerService lockers = module.runs().lockers();
        Player target = args.length >= 3 ? Bukkit.getPlayerExact(args[1]) : null;
        var locker = target == null || lockers == null ? null : lockers.locker(target);
        if (locker == null) {
            Texts.usage("usage.marks").send(sender);
            return;
        }
        try {
            locker.marks(locker.marks() + Integer.parseInt(args[2]));
        } catch (NumberFormatException e) {
            Texts.error("staff.bad-amount").send(sender);
            return;
        }
        lockers.saveLocker(target, locker);
        Texts.staff("staff.marks", "player", target.getName(), "marks", locker.marks()).send(sender);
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
            Texts.usage("usage.mobtest").send(sender);
            return;
        }
        int tier;
        try {
            tier = args.length > 2 ? Integer.parseInt(args[2]) : 1;
        } catch (NumberFormatException e) {
            Texts.error("staff.bad-tier").send(sender);
            return;
        }
        boolean leader = args.length > 3 && args[3].equalsIgnoreCase("leader");
        org.bukkit.Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(5));
        (module.mobTest(args[1], at, tier, leader) == null ? Texts.error("staff.no-mob", "mob", args[1])
                : Texts.staff(leader ? "staff.mob-leader" : "staff.mob", "mob", args[1], "level", Math.max(1, tier))).send(sender);
    }

    private void sets(CommandSender sender) {
        if (!(sender instanceof Player p)) {
            Texts.error("command.players-only").send(sender);
            return;
        }
        List<String> lines = module.gear() == null ? List.of() : module.gear().result(p).lines();
        if (lines.isEmpty()) {
            Texts.info("gear.none").send(p);
            return;
        }
        Texts.list("gear.header").send(p);
        lines.forEach(line -> Texts.list("gear.line", "bonus", line).send(p));
    }

    /** Staff: what a player lost in runs (the latest ten), each with a button to give it back. */
    private void losses(CommandSender sender, String[] args) {
        org.bukkit.OfflinePlayer target = args.length >= 2 ? known(args[1]) : null;
        if (target == null) {
            Texts.usage("usage.losses").send(sender);
            return;
        }
        List<net.tfminecraft.trialrooms.dungeon.run.FindStore.Loss> all = module.runs().losses(target.getUniqueId());
        if (all.isEmpty()) {
            Texts.staff("staff.no-losses", "player", args[1]).send(sender);
            return;
        }
        Texts.staff("staff.losses", "player", args[1]).send(sender);
        java.time.format.DateTimeFormatter when = java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.ENGLISH)
                .withZone(java.time.ZoneId.systemDefault());
        for (var l : all.subList(Math.max(0, all.size() - 10), all.size())) {
            Component back = l.restored() ? Texts.part("staff.loss-returned")
                    : Texts.part("staff.loss-button").clickEvent(ClickEvent.suggestCommand(
                            "/tr dungeon restore " + args[1] + " " + l.id()));
            Component finds = Texts.part("staff.loss-finds", "count", l.finds().size(), "value", l.value())
                    .hoverEvent(HoverEvent.showText(Component.text(String.join("\n", l.finds().stream().map(f -> f.label()).toList())
                            + (l.detail().isBlank() ? "" : "\n" + l.detail()))));
            Texts.list("staff.loss", "id", l.id(), "time", when.format(java.time.Instant.ofEpochMilli(l.at())),
                    "recipe", l.recipe(), "difficulty", l.difficulty().isBlank() ? "" : " " + l.difficulty(), "why", l.why(),
                    "finds", finds, "gear", l.gear().isEmpty() ? Component.empty()
                            : Texts.part("staff.loss-gear", "count", l.gear().size()), "back", back).send(sender);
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
            Texts.usage("usage.restore").send(sender);
            return;
        }
        var l = module.runs().restoreLoss(target.getUniqueId(), id);
        (l == null ? Texts.error("staff.no-loss", "id", id)
                : Texts.staff("staff.loss-restored", "id", id, "player", args[1])).send(sender);
    }

    /** Maximum items queued by a single {@code /tr dungeon owe} call. */
    static final int MAX_OWE_AMOUNT = 64;

    /** Staff: queues a TLibs item into a specific character's locker (delivered now if online on it outside a dungeon). */
    private void owe(CommandSender sender, String[] args) {
        DungeonLoot loot = module.loot();
        LockerService lockers = module.runs().lockers();
        if (loot == null || lockers == null) {
            Texts.error("staff.loot-off").send(sender);
            return;
        }
        if (args.length < 4) {
            Texts.usage("usage.owe").send(sender);
            return;
        }
        org.bukkit.OfflinePlayer target = known(args[1]);
        if (target == null) {
            Texts.error("staff.unknown-player", "player", args[1]).send(sender);
            return;
        }
        String character;
        try {
            character = java.util.UUID.fromString(args[2]).toString();
        } catch (IllegalArgumentException e) {
            Texts.error("staff.bad-character", "character", args[2]).send(sender);
            return;
        }
        int amount = 1;
        if (args.length >= 5) {
            try {
                amount = Integer.parseInt(args[4]);
            } catch (NumberFormatException e) {
                amount = 0;
            }
            if (amount < 1 || amount > MAX_OWE_AMOUNT) {
                Texts.error("staff.bad-owe-amount", "max", MAX_OWE_AMOUNT).send(sender);
                return;
            }
        }
        String path = args[3];
        org.bukkit.inventory.ItemStack item;
        try {
            item = loot.item(path);
        } catch (RuntimeException | LinkageError e) {
            item = null;
        }
        if (item == null || item.getType().isAir() || (item.getType() == Material.DIRT && !path.equalsIgnoreCase("v.dirt"))) {
            Texts.error("staff.no-item", "item", path).send(sender);
            return;
        }
        if (!lockers.oweTo(target.getUniqueId(), character, item, amount)) {
            Texts.error("staff.not-saved").send(sender);
            return;
        }
        Player online = target.getPlayer();
        if (online != null && !module.runs().inDungeonWorld(online)) {
            module.runs().sweep(online);
        }
        String name = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(item.effectiveName());
        Texts.staff("staff.owed", "amount", amount, "item", name, "player", args[1], "character", character).send(sender);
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
