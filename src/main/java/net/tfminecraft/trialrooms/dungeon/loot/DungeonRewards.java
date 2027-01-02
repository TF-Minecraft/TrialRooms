package net.tfminecraft.trialrooms.dungeon.loot;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.tfminecraft.trialrooms.Texts;
import net.tfminecraft.trialrooms.dungeon.gear.GearSet;
import net.tfminecraft.trialrooms.dungeon.gear.GearTags;
import net.tfminecraft.trialrooms.dungeon.locker.Locker;
import net.tfminecraft.trialrooms.dungeon.locker.LockerExtras;
import net.tfminecraft.trialrooms.dungeon.locker.LockerMenu;
import net.tfminecraft.trialrooms.dungeon.locker.LockerService;
import net.tfminecraft.trialrooms.dungeon.run.RunRewards;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.Channel;

/**
 * What runs hand out. Personal loot: each player rolls their own, for their own class, straight
 * into their locker; nobody can take another's drop.
 *
 * <ul>
 * <li>the vault, the boss, elite rooms and room events each give a chance of an item (or a dungeon
 * gem); each roll that gives nothing makes the next one likelier, and a win starts that over;</li>
 * <li>each also pays dungeon marks, to buy an item of the player's choice in the locker;</li>
 * <li>a character rolls items from only so many runs of each dungeon a week; later runs pay marks
 * only, and marks have a weekly cap too, so nobody gains by running dungeons all day.</li>
 * </ul>
 */
public final class DungeonRewards implements RunRewards, LockerExtras {

    /** Where a dungeon item keeps its value (how strong it is: what insuring it costs). */
    public static final org.bukkit.NamespacedKey VALUE = java.util.Objects.requireNonNull(
            org.bukkit.NamespacedKey.fromString("trialrooms:dungeon_value"));

    private final DungeonLoot loot;
    private final LockerService lockers;
    private final Supplier<RewardRules> rules;
    private final Random rng;
    private final LongSupplier clock;
    private final ZoneId zone;
    private final Supplier<Spoils> spoils;
    private final java.util.logging.Logger log;
    private Supplier<Cosmetics> cosmetics = () -> null;
    private java.util.function.Predicate<String> console; // (only used once cosmetics are set)

    private AccountLimits accounts;
    /** Last run id for which each player was told they hit the weekly marks cap (at most one notice per run). */
    private final Map<UUID, UUID> marksCapNotified = new java.util.HashMap<>();

    /** Limits cosmetics per player account too (all their characters together), not only per character. */
    public DungeonRewards accounts(AccountLimits accounts) {
        this.accounts = accounts;
        return this;
    }

    /** Turns on cosmetics: what they are, and how a console command runs (skin unlocks). */
    public DungeonRewards cosmetics(Supplier<Cosmetics> cosmetics, java.util.function.Predicate<String> console) {
        this.cosmetics = cosmetics;
        this.console = console;
        return this;
    }

    /**
     * Cosmetics: the boss drops trophies (they wait in the locker, like spoils, and are the
     * player's outside), and the vault may unlock a wardrobe skin the player doesn't have. Both roll
     * only on runs that still roll items this week, so they follow the weekly limit like gear.
     */
    @Override
    public void feat(Player p, String recipe, String difficulty, String boss, Moment moment, UUID run,
            List<String> party) {
        Cosmetics c = cosmetics.get();
        Locker l = c == null ? null : lockers.locker(p);
        if (l == null || !l.lastRun().equals(run.toString()) || !l.lastRunRewarded()) {
            return;
        }
        RewardRules r = rules.get();
        if (accounts != null && r != null && !accounts.cosmetics(p.getUniqueId(), recipe, run.toString(),
                week(clock.getAsLong(), zone), r.weeklyRuns())) {
            return; // (this player's characters together have had this week's cosmetic runs here)
        }
        if (moment == Moment.BOSS) {
            trophies(p, l, c.trophies(recipe, difficulty, boss), party);
            return;
        }
        for (Cosmetics.Skin s : c.skins(recipe, difficulty)) {
            if (!p.hasPermission(s.permission()) && rng.nextDouble() < s.chance()) {
                String command = c.unlockCommand().replace("{player}", p.getName()).replace("{permission}", s.permission());
                if (!console.test(command)) {
                    log.warning("[dungeons] the skin unlock failed: " + command);
                    Texts.error("loot.skin-failed", "skin", s.name()).send(p);
                    return;
                }
                Texts.reward("loot.skin", "skin", s.name()).send(p);
                p.playSound(p.getLocation(), "minecraft:ui.toast.challenge_complete", 1f, 1f);
                return;
            }
        }
    }

    /**
     * A boss's trophies for one player: each first-win trophy this character has not had yet, then at
     * most one by chance, rolled in order (one with a guarantee is certain on its guarantee-th kill
     * without it, and counts the kills it missed). Records and trophies are saved together. A trophy
     * whose item is missing is not given, leaves its records as they were, and lets the next one roll.
     */
    private void trophies(Player p, Locker l, List<Cosmetics.Trophy> ts, List<String> party) {
        List<Cosmetics.Trophy> won = new java.util.ArrayList<>();
        List<ItemStack> items = new java.util.ArrayList<>();
        boolean counted = false;
        for (Cosmetics.Trophy t : ts) {
            if (t.first() && !l.firstTrophies().contains(t.item())) {
                ItemStack it = trophyItem(t);
                if (it != null) {
                    l.firstTrophy(t.item());
                    won.add(t);
                    items.add(it);
                }
            }
        }
        for (Cosmetics.Trophy t : ts) {
            if (t.first()) {
                continue;
            }
            int misses = l.trophyMisses(t.item()) + 1;
            if ((t.guarantee() > 0 && misses >= t.guarantee()) || rng.nextDouble() < t.chance()) {
                ItemStack it = trophyItem(t);
                if (it != null) {
                    l.trophyMisses(t.item(), 0);
                    won.add(t);
                    items.add(it);
                    break;
                }
                continue; // (a missing item keeps its count, and the next trophy still rolls)
            }
            if (t.guarantee() > 0) {
                l.trophyMisses(t.item(), misses);
                counted = true;
            }
        }
        if (won.isEmpty()) {
            if (counted && !lockers.saveLocker(p, l)) {
                log.warning("[dungeons] a trophy's bad-luck count could not be saved for " + p.getName());
            }
            return;
        }
        String day = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.ENGLISH)
                .format(Instant.ofEpochMilli(clock.getAsLong()).atZone(zone));
        for (int i = 0; i < won.size(); i++) {
            lockers.owe(l, dress(items.get(i), won.get(i).name(), List.of("Won on " + day, "By " + String.join(", ", party))));
        }
        if (!lockers.saveLocker(p, l)) {
            Texts.error("loot.trophy-not-saved").send(p);
            return;
        }
        for (Cosmetics.Trophy t : won) {
            (t.first() ? Texts.reward("loot.first-trophy", "trophy", t.name())
                    : Texts.reward("loot.trophy", "trophy", t.name())).send(p);
        }
        p.playSound(p.getLocation(), "minecraft:ui.toast.challenge_complete", 1f, 1.2f);
    }

    /** A trophy's item, or null (logged) when it doesn't exist. */
    private ItemStack trophyItem(Cosmetics.Trophy t) {
        ItemStack it;
        try {
            it = loot.item(t.item());
        } catch (RuntimeException | LinkageError ex) {
            it = null;
        }
        if (it == null) {
            log.warning("[dungeons] trophy: no item " + t.item());
        }
        return it;
    }

    /** One of an item, named and with lore lines (a trophy). */
    static ItemStack dress(ItemStack item, String name, List<String> lore) {
        ItemStack it = item.clone();
        it.setAmount(1);
        it.editMeta(meta -> {
            meta.displayName(net.kyori.adventure.text.Component.text(name, net.kyori.adventure.text.format.NamedTextColor.GOLD)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
            meta.lore(lore.stream().map(line -> (net.kyori.adventure.text.Component) net.kyori.adventure.text.Component
                    .text(line, net.kyori.adventure.text.format.NamedTextColor.GRAY)
                    .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false)).toList());
        });
        return it;
    }

    public DungeonRewards(DungeonLoot loot, LockerService lockers, Supplier<RewardRules> rules, Random rng,
            LongSupplier clock, ZoneId zone) {
        this(loot, lockers, rules, rng, clock, zone, () -> null, java.util.logging.Logger.getLogger("TrialRooms"));
    }

    public DungeonRewards(DungeonLoot loot, LockerService lockers, Supplier<RewardRules> rules, Random rng,
            LongSupplier clock, ZoneId zone, Supplier<Spoils> spoils, java.util.logging.Logger log) {
        this.loot = loot;
        this.lockers = lockers;
        this.rules = rules;
        this.rng = rng;
        this.clock = clock;
        this.zone = zone;
        this.spoils = spoils;
        this.log = log;
    }

    /**
     * Spoils: act materials and rare items for {@code hours} of proper play. They wait in the
     * locker (saved with it) and are the player's once they are back outside the dungeon.
     */
    @Override
    public void spoils(Player p, String recipe, double hours, UUID run) {
        Spoils s = spoils.get();
        Locker l = s == null ? null : lockers.locker(p);
        if (l == null) {
            return;
        }
        List<String> got = new java.util.ArrayList<>();
        rollSpoils(s, hours, got).forEach(stack -> lockers.owe(l, stack));
        if (got.isEmpty()) {
            return;
        }
        if (!lockers.saveLocker(p, l)) {
            // they stay in the locker in memory, for the next save that works
            Texts.error("loot.spoils-not-saved").send(p);
            return;
        }
        Texts.reward("loot.spoils", "spoils", String.join(", ", got)).send(p);
    }

    /** Spoils for some hours of play, in stacks; what they are is added to {@code got} as players read it. */
    private List<ItemStack> rollSpoils(Spoils s, double hours, List<String> got) {
        List<ItemStack> out = new java.util.ArrayList<>();
        for (Map.Entry<String, Integer> e : s.roll(hours, rng).entrySet()) {
            ItemStack it;
            try {
                it = loot.item(e.getKey());
            } catch (RuntimeException | LinkageError ex) {
                it = null; // one broken item never stops the rest
            }
            if (it == null) {
                log.warning("[dungeons] spoils: no item " + e.getKey());
                continue;
            }
            for (int left = e.getValue(); left > 0; ) {
                ItemStack stack = it.clone();
                stack.setAmount(Math.min(left, it.getMaxStackSize()));
                left -= stack.getAmount();
                out.add(stack);
            }
            got.add(e.getValue() + " " + name(it));
        }
        return out;
    }

    // ---- finds of banking runs: rolled when found, handed over once they come home

    /**
     * A find rolled now: its item chance (with pity) and marks, held until it comes home. As with
     * finds paid at once, the run's first find decides whether it counts towards this week's item
     * runs (and it counts even if what it finds is lost later: no fishing for a drop for free).
     */
    @Override
    public Find find(Player p, String recipe, int tier, Moment moment, UUID run, double boost) {
        return find(p, recipe, tier, moment, run, boost, 0);
    }

    @Override
    public Find find(Player p, String recipe, int tier, Moment moment, UUID run, double boost, int heldMarks) {
        RewardRules r = rules.get();
        Locker l = lockers.locker(p);
        if (r == null || l == null) {
            return null;
        }
        week(l);
        int remaining = Math.max(0, r.weeklyMarks() - l.weekMarks() - heldMarks);
        if (!l.lastRun().equals(run.toString())) {
            boolean rolls = l.weekRuns(recipe) < r.weeklyRuns();
            if (rolls) {
                l.weekRun(recipe, l.weekRuns(recipe) + 1);
            } else if (remaining <= 0) {
                Texts.info("loot.week-all-done").send(p);
                marksCapNotified.put(p.getUniqueId(), run);
            } else {
                Texts.info("loot.week-done").send(p);
            }
            l.lastRun(run.toString(), rolls);
        }
        boolean rolls = l.lastRunRewarded();
        int rawMarks = (int) Math.round(r.marks(moment) * boost);
        int marks = Math.min(rawMarks, remaining);
        if (rawMarks > 0 && remaining <= rawMarks) {
            notifyMarksCapped(p, run, r.weeklyMarks(), l.weekMarks() < r.weeklyMarks());
        }
        ItemStack found = null;
        if (rolls) {
            double chance = Math.min(1, r.chance(moment) * boost);
            boolean win = chance >= 1 || chance > 0 && rng.nextDouble() < chance + l.pity();
            if (chance > 0 && chance < 1) {
                l.pity(win ? 0 : l.pity() + r.pity());
            }
            if (win) {
                found = drop(p, r, tier, 0, recipe);
            }
        }
        // the week's count and the pity, in one write (one that isn't saved only costs a little luck)
        lockers.saveLocker(p, l);
        if (found == null && marks <= 0) {
            return null;
        }
        int value = value(found) + (int) Math.round(marks * r.values().mark());
        String label = found == null ? Texts.word("finds.label-marks", "marks", marks)
                : marks > 0 ? Texts.word("finds.label-item", "item", name(found), "marks", marks) : name(found);
        return new Find(moment, 0, label, value, marks, rolls, found == null ? List.of() : List.of(lockers.encode(found)),
                List.of(), true);
    }

    private void notifyMarksCapped(Player p, UUID run, int limit, boolean provisional) {
        if (!run.equals(marksCapNotified.put(p.getUniqueId(), run))) {
            Texts.info(provisional ? "loot.marks-capped-run" : "loot.marks-capped", "limit", limit).send(p);
        }
    }

    @Override
    public WeeklyStatus weeklyStatus(Player p) {
        RewardRules r = rules.get();
        Locker l = r == null ? null : lockers.locker(p);
        if (l == null) {
            return null;
        }
        boolean sameWeek = week(clock.getAsLong(), zone).equals(l.week());
        return new WeeklyStatus(sameWeek ? l.weekMarks() : 0, r.weeklyMarks(), r.weeklyRuns(),
                sameWeek ? l.weekRuns() : Map.of());
    }

    @Override
    public WeeklyMarks weeklyMarks(Player p) {
        WeeklyStatus s = weeklyStatus(p);
        return s == null ? null : new WeeklyMarks(s.marksUsed(), s.marksLimit());
    }

    /** A cleared room's spoils, rolled now and held until they come home. */
    @Override
    public Find spoilsFind(Player p, String recipe, double hours, UUID run) {
        Spoils s = spoils.get();
        if (s == null) {
            return null;
        }
        List<String> got = new java.util.ArrayList<>();
        List<byte[]> items = rollSpoils(s, hours, got).stream().map(lockers::encode).toList();
        if (items.isEmpty()) {
            return null;
        }
        RewardRules r = rules.get();
        // (a room's spoils are worth at least 1: a short room's handful is still something)
        int value = r == null ? 0 : Math.max(1, (int) Math.round(hours * r.values().spoils()));
        return new Find(null, hours, Texts.word("finds.label-spoils", "spoils", String.join(", ", got)), value, 0, false, List.of(), items, true);
    }

    /**
     * Hands a find over: its items to the locker, its spoils to wait outside, its marks inside the
     * weekly cap (a find given back by staff skips the cap).
     */
    @Override
    public void deliver(Player p, Find f, String recipe, int tier, UUID run, double boost, boolean restore) {
        if (!f.rolled()) {
            RunRewards.super.deliver(p, f, recipe, tier, run, boost, restore);
            return;
        }
        Locker l = lockers.locker(p);
        if (l == null) {
            throw new IllegalStateException("no locker to hand finds to");
        }
        // every item read first: one that can't be read changes nothing (and the find waits to be tried again)
        List<ItemStack> gear = f.gear().stream().map(lockers::decode).toList();
        List<ItemStack> spoilt = f.spoils().stream().map(lockers::decode).toList();
        week(l);
        int pay = f.marks();
        if (!restore) {
            RewardRules r = rules.get();
            if (r == null && pay > 0) { // (a broken loot.yml: the find waits instead of losing its marks)
                throw new IllegalStateException("no reward rules to pay marks by");
            }
            pay = r == null ? 0 : Math.min(pay, Math.max(0, r.weeklyMarks() - l.weekMarks()));
            l.weekMarks(l.weekMarks() + pay);
        }
        l.marks(l.marks() + pay);
        gear.forEach(g -> lockers.file(l, g));
        spoilt.forEach(s -> lockers.owe(l, s));
        if (!lockers.saveLocker(p, l)) {
            // all of it stays in the locker in memory, for the next save that works
            Texts.error("loot.finds-not-saved").send(p);
            return;
        }
        if (pay > 0) {
            Texts.reward("loot.marks", "marks", pay, "total", l.marks()).on(Channel.ACTION_BAR).send(p);
        }
    }

    @Override
    public List<ItemStack> items(Find f) {
        List<ItemStack> out = new java.util.ArrayList<>();
        f.gear().forEach(g -> out.add(lockers.decode(g)));
        f.spoils().forEach(s -> out.add(lockers.decode(s)));
        return out;
    }

    @Override
    public ItemStack icon(Find f) {
        if (!f.gear().isEmpty()) {
            return lockers.decode(f.gear().get(0));
        }
        if (!f.spoils().isEmpty()) {
            return lockers.decode(f.spoils().get(0));
        }
        return f.rolled() ? new ItemStack(org.bukkit.Material.EMERALD, Math.max(1, Math.min(64, f.marks())))
                : RunRewards.super.icon(f);
    }

    /** The value an item carries (0 for none). */
    @Override
    public int value(ItemStack item) {
        if (item == null || !item.hasItemMeta()) {
            return 0;
        }
        Integer v = item.getItemMeta().getPersistentDataContainer().get(VALUE, org.bukkit.persistence.PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    @Override
    public int marks(Player p) {
        Locker l = lockers.locker(p);
        return l == null ? -1 : l.marks();
    }

    @Override
    public boolean spend(Player p, int marks) {
        Locker l = lockers.locker(p);
        if (l == null || l.marks() < marks) {
            return false;
        }
        l.marks(l.marks() - marks);
        if (!lockers.saveLocker(p, l)) {
            l.marks(l.marks() + marks);
            return false;
        }
        return true;
    }

    /** What insuring costs; a piece without a value (from before values) costs as the best item does. */
    @Override
    public int insurance(int value) {
        RewardRules r = rules.get();
        if (r == null) {
            return 0;
        }
        double v = value > 0 ? value
                : r.values().rarities().values().stream().mapToInt(Integer::intValue).max().orElse(0) * loot.power(Integer.MAX_VALUE);
        return (int) Math.ceil(v * r.values().insure());
    }

    /** An item tagged with its value by the rules (left as it is without rules or a rarity). */
    public static ItemStack valued(ItemStack item, RewardRules rules, double power, String rarity, boolean gem) {
        return rules == null || rarity == null ? item : valued(item, rules.values().item(rarity, power, gem));
    }

    /** Tags an item with its value (none for no value). */
    static ItemStack valued(ItemStack item, int value) {
        if (item != null && value > 0) {
            item.editMeta(m -> m.getPersistentDataContainer().set(VALUE, org.bukkit.persistence.PersistentDataType.INTEGER, value));
        }
        return item;
    }

    private void week(Locker l) {
        String week = week(clock.getAsLong(), zone);
        if (!week.equals(l.week())) {
            l.newWeek(week);
        }
    }

    /** The ISO week a moment falls in, as 2026-W47. */
    static String week(long millis, ZoneId zone) {
        LocalDate d = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate();
        return d.get(IsoFields.WEEK_BASED_YEAR) + "-W" + d.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }

    @Override
    public void reward(Player p, String recipe, int tier, Moment moment, UUID run) {
        reward(p, recipe, tier, moment, run, false);
    }

    /** Under par, the vault pays extra marks (inside the weekly cap) and rolls with extra luck. */
    @Override
    public void reward(Player p, String recipe, int tier, Moment moment, UUID run, boolean underPar) {
        reward(p, recipe, tier, moment, run, underPar, 1);
    }

    /** A riskier difficulty's rewards have their item chance and marks multiplied by {@code boost}. */
    @Override
    public void reward(Player p, String recipe, int tier, Moment moment, UUID run, boolean underPar, double boost) {
        boolean par = underPar && moment == Moment.VAULT; // (par only ever betters the vault)
        RewardRules r = rules.get();
        Locker l = lockers.locker(p);
        if (r == null || l == null) {
            return;
        }
        week(l);
        int remaining = Math.max(0, r.weeklyMarks() - l.weekMarks());
        if (!l.lastRun().equals(run.toString())) {
            // The first reward of a run decides whether it counts towards this week's item runs.
            boolean rolls = l.weekRuns(recipe) < r.weeklyRuns();
            if (rolls) {
                l.weekRun(recipe, l.weekRuns(recipe) + 1);
            } else if (remaining <= 0) {
                Texts.info("loot.week-all-done").send(p);
                marksCapNotified.put(p.getUniqueId(), run);
            } else {
                Texts.info("loot.week-done").send(p);
            }
            l.lastRun(run.toString(), rolls);
        }
        int rawMarks = (int) Math.round(r.marks(moment) * boost) + (par ? r.parMarks() : 0);
        int pay = Math.min(rawMarks, remaining);
        if (pay > 0) {
            l.marks(l.marks() + pay);
            l.weekMarks(l.weekMarks() + pay);
            Texts.reward("loot.marks", "marks", pay, "total", l.marks()).on(Channel.ACTION_BAR).send(p);
        }
        if (rawMarks > 0 && remaining <= rawMarks) {
            notifyMarksCapped(p, run, r.weeklyMarks(), false);
        }
        ItemStack found = null;
        if (l.lastRunRewarded()) {
            double chance = Math.min(1, r.chance(moment) * boost);
            boolean win = chance >= 1 || chance > 0 && rng.nextDouble() < chance + l.pity();
            if (chance > 0 && chance < 1) {
                l.pity(win ? 0 : l.pity() + r.pity());
            }
            if (win) {
                found = drop(p, r, tier, par ? r.parLuck() : 0, recipe);
            }
        }
        // The find, the marks and the counters go to disk in one write: none can be kept without the rest.
        String id = found == null ? null : lockers.file(l, found);
        if (!lockers.saveLocker(p, l)) {
            // Everything stays in the locker as it is in memory (the find with its marks and counters):
            // the next save that works writes it all together.
            if (id != null) {
                Texts.error("loot.found-not-saved", "item", found.effectiveName()).send(p);
            }
            return;
        }
        if (found != null) {
            Texts.reward("loot.found", "item", found.effectiveName()).send(p);
            p.playSound(p.getLocation(), "minecraft:entity.player.levelup", 1f, 1.4f);
        }
    }

    /** An item for the player's class, or a dungeon gem (always a gem when no item fits them), with its value. */
    private ItemStack drop(Player p, RewardRules r, int tier, double luck, String dungeon) {
        boolean gem = rng.nextDouble() < r.gemChance();
        DungeonLoot.Rolled item = gem ? null : loot.roll(p, tier, luck, null, null, dungeon);
        if (item == null || item.item() == null) {
            item = loot.gem(p, tier, luck, null, r.gemPool(), r.gemTemplate());
            gem = true;
        }
        return valued(item.item(), r, loot.power(tier), item.rarity(), gem);
    }

    private static String name(ItemStack item) {
        return PlainTextComponentSerializer.plainText().serialize(item.effectiveName());
    }

    // ---- the locker's shop and socketing

    @Override
    public List<Offer> offers(Player p) {
        RewardRules r = rules.get();
        if (r == null || r.prices().isEmpty()) {
            return List.of();
        }
        Map<String, Integer> prices = new LinkedHashMap<>(r.prices());
        return loot.usable(p).stream()
                .map(b -> new Offer(b.id(), b.name().replace("%material%", "").trim().replaceAll("\\s+", " "), prices,
                        icon(b)))
                .toList();
    }

    /** What a shop item shows as: a plain item of its kind. */
    static org.bukkit.Material icon(LootKit.Base b) {
        return switch (b.slot()) {
            case HELMET -> org.bukkit.Material.IRON_HELMET;
            case CHESTPLATE -> org.bukkit.Material.IRON_CHESTPLATE;
            case LEGGINGS -> org.bukkit.Material.IRON_LEGGINGS;
            case BOOTS -> org.bukkit.Material.IRON_BOOTS;
            case OFF_HAND -> org.bukkit.Material.SHIELD;
            case RING -> org.bukkit.Material.GOLD_NUGGET;
            case AMULET -> org.bukkit.Material.HEART_OF_THE_SEA;
            case ARTIFACT -> org.bukkit.Material.ECHO_SHARD;
            case WEAPON -> b.weapon() == null ? org.bukkit.Material.IRON_SWORD
                    : b.weapon().startsWith(GunLoot.PREFIX) ? org.bukkit.Material.CROSSBOW : org.bukkit.Material.BLAZE_ROD;
        };
    }

    private java.util.function.Supplier<ItemStack> markLook = () -> null;

    /** What dungeon marks look like on the locker's screens. */
    public DungeonRewards markLook(java.util.function.Supplier<ItemStack> look) {
        markLook = look;
        return this;
    }

    @Override
    public ItemStack markLook() {
        return markLook.get();
    }

    @Override
    public Message buy(Player p, String item, String rarity) {
        RewardRules r = rules.get();
        Locker l = lockers.locker(p);
        Integer price = r == null ? null : r.prices().get(rarity);
        if (price == null || l == null) {
            return Texts.error("shop.unavailable");
        }
        if (l.marks() < price) {
            return Texts.error("shop.too-dear", "price", price, "marks", l.marks());
        }
        DungeonLoot.Rolled rolled = loot.roll(p, r.shopTier(), rarity, item);
        if (rolled.item() == null) {
            return Texts.error("shop.problem", "problem", rolled.problem());
        }
        // The item and the price go to disk in one write.
        l.marks(l.marks() - price);
        String id = lockers.file(l, valued(rolled.item(), r, loot.power(r.shopTier()), rolled.rarity(), false));
        if (!lockers.saveLocker(p, l)) {
            l.remove(id);
            l.marks(l.marks() + price);
            return Texts.error("shop.not-saved");
        }
        return Texts.success("shop.bought", "item", rolled.item().effectiveName(), "price", price);
    }

    @Override
    public List<Part> parts(Player p, String item, String other) {
        Locker l = lockers.locker(p);
        if (loot.guns() == null || l == null || l.item(item) == null || l.item(other) == null) {
            return List.of();
        }
        return loot.guns().trades(lockers.show(l, item), lockers.show(l, other)).stream()
                .map(t -> new Part(t.slot(), t.own(), t.other())).toList();
    }

    @Override
    public Message trade(Player p, String item, String other, String slot) {
        if (parts(p, item, other).isEmpty()) {
            return Texts.error("trade.gone");
        }
        Locker l = lockers.locker(p);
        if (l.wornSlots().containsValue(item) || l.wornSlots().containsValue(other)) {
            return Texts.error("trade.worn");
        }
        ItemStack own = lockers.show(l, item);
        ItemStack from = lockers.show(l, other);
        ItemStack[] both = loot.guns().trade(own, from, slot);
        if (both == null) {
            return Texts.error("trade.no-fit");
        }
        // Both guns go to disk in one write (a rebuilt gun keeps its value).
        lockers.replace(l, item, valued(both[0], value(own)));
        lockers.replace(l, other, valued(both[1], value(from)));
        if (!lockers.saveLocker(p, l)) {
            lockers.replace(l, item, own);
            lockers.replace(l, other, from);
            return Texts.error("loadout.not-saved");
        }
        return Texts.success("trade.done", "part", slot);
    }

    @Override
    public Message socket(Player p, String gem, String item) {
        Locker l = lockers.locker(p);
        if (l == null || l.item(gem) == null || l.item(item) == null) {
            return Texts.error("socket.gone");
        }
        if (l.wornSlots().containsValue(item)) {
            return Texts.error("trade.worn");
        }
        ItemStack host = lockers.show(l, item);
        LootForge.Socketed s = loot.socket(p, host, lockers.show(l, gem));
        switch (s.result()) {
            case DONE -> {
                // (MMOItems rebuilds the item: its value and rarity/tier tags come along)
                LootTags.copy(host, s.item());
                lockers.replace(l, item, valued(s.item(), value(host)));
                l.remove(gem);
                lockers.saveLocker(p, l);
                return Texts.success("socket.done");
            }
            case BROKE -> {
                l.remove(gem);
                lockers.saveLocker(p, l);
                return Texts.warning("socket.broke");
            }
            default -> {
                return Texts.error("socket.no-fit");
            }
        }
    }

    // ---- 4-to-1 gear & gem reforge

    private record SlotRef(int loadout, int slot, String id) {
    }

    @Override
    public ReforgeInfo reforgeInfo() {
        RewardRules r = rules.get();
        return r != null && r.reforge().enabled() && loot.kit() != null
                ? new ReforgeInfo(r.reforge().count(), r.reforge().upgradeChance())
                : null;
    }

    /** Whether an item is a dungeon gem (test hook; delegates to {@link LockerMenu#gem}). */
    static java.util.function.Predicate<ItemStack> isGem = LockerMenu::gem;

    @Override
    public ReforgeTag reforgeTag(ItemStack item) {
        LootKit k = loot.kit();
        LootTags.Info info = LootTags.read(item, k);
        if (info == null) {
            return null;
        }
        LootKit.Rarity rarity = k.rarity(info.rarity());
        return new ReforgeTag(isGem.test(item), rarity.id(), rarity.name(), info.tier());
    }

    @Override
    public ReforgeResult reforge(Player p, List<String> ids, String targetBaseId) {
        RewardRules r = rules.get();
        LootKit k = loot.kit();
        Locker l = lockers.locker(p);
        if (r == null || !r.reforge().enabled() || k == null || l == null) {
            return new ReforgeResult(false, Texts.error("reforge.unavailable"));
        }
        int need = r.reforge().count();
        if (ids == null || ids.size() != need || new LinkedHashSet<>(ids).size() != need) {
            return new ReforgeResult(false, Texts.error("reforge.wrong-count", "count", need));
        }
        ReforgeTag first = null;
        int minTier = Integer.MAX_VALUE;
        List<String> dungeons = new ArrayList<>();
        for (String id : ids) {
            if (l.item(id) == null) {
                return new ReforgeResult(false, Texts.error("reforge.gone"));
            }
            if (l.wornSlots().containsValue(id)) {
                return new ReforgeResult(false, Texts.error("trade.worn"));
            }
            ItemStack item = lockers.show(l, id);
            ReforgeTag tag = reforgeTag(item);
            if (tag == null) {
                return new ReforgeResult(false, Texts.error("reforge.not-eligible"));
            }
            if (first == null) {
                first = tag;
            } else if (tag.gem() != first.gem() || !tag.rarityId().equals(first.rarityId())) {
                return new ReforgeResult(false, Texts.error("reforge.mismatch"));
            }
            minTier = Math.min(minTier, tag.tier());
            if (!tag.gem()) {
                GearTags.Piece piece = GearTags.read(item);
                GearSet set = piece == null ? null : k.sets().get(piece.set());
                if (set != null) {
                    dungeons.addAll(set.dungeons());
                }
            }
        }
        boolean isGem = first.gem();
        if (!isGem && (targetBaseId == null
                || loot.usable(p).stream().noneMatch(b -> b.id().equalsIgnoreCase(targetBaseId)))) {
            return new ReforgeResult(false, Texts.error("reforge.bad-target"));
        }
        LootKit.Rarity inRarity = k.rarity(first.rarityId());
        int idx = k.rarities().indexOf(inRarity);
        boolean upgraded = idx + 1 < k.rarities().size() && rng.nextDouble() < r.reforge().upgradeChance();
        LootKit.Rarity outRarity = upgraded ? k.rarities().get(idx + 1) : inRarity;
        DungeonLoot.Rolled rolled;
        if (isGem) {
            rolled = loot.gem(p, minTier, 0, outRarity.id(), r.gemPool(), r.gemTemplate());
        } else {
            String dungeon = dungeons.isEmpty() ? null : dungeons.get(rng.nextInt(dungeons.size()));
            rolled = loot.roll(p, minTier, 0, outRarity.id(), targetBaseId, dungeon);
        }
        if (rolled.item() == null) {
            return new ReforgeResult(false, Texts.error("shop.problem", "problem", rolled.problem()));
        }
        ItemStack result = valued(rolled.item(), r, loot.power(minTier), rolled.rarity(), isGem);
        Map<String, byte[]> savedItems = new LinkedHashMap<>();
        ids.forEach(id -> savedItems.put(id, l.item(id)));
        List<SlotRef> savedSlots = new ArrayList<>();
        for (int i = 0; i < Locker.LOADOUTS; i++) {
            for (Map.Entry<Integer, String> e : l.loadout(i).entrySet()) {
                if (savedItems.containsKey(e.getValue())) {
                    savedSlots.add(new SlotRef(i, e.getKey(), e.getValue()));
                }
            }
        }
        ids.forEach(l::remove);
        String newId = lockers.file(l, result);
        if (!lockers.saveLocker(p, l)) {
            l.remove(newId);
            savedItems.forEach(l::put);
            savedSlots.forEach(ref -> l.restoreSlot(ref.loadout(), ref.slot(), ref.id()));
            return new ReforgeResult(false, Texts.error("loadout.not-saved"));
        }
        Message msg = upgraded
                ? Texts.success("reforge.done-upgraded", "item", result.effectiveName(), "rarity", outRarity.name())
                : Texts.success("reforge.done", "item", result.effectiveName());
        return new ReforgeResult(true, msg);
    }
}
