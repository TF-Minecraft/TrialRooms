package net.tfminecraft.trialrooms.dungeon.run;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.LongSupplier;

import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.tfminecraft.trialrooms.Texts;
import net.tfminecraft.trialrooms.dungeon.fight.Affix;
import net.tfminecraft.trialrooms.dungeon.fight.BossDef;
import net.tfminecraft.trialrooms.dungeon.fight.BossFight;
import net.tfminecraft.trialrooms.dungeon.fight.Director;
import net.tfminecraft.trialrooms.dungeon.fight.FightKit;
import net.tfminecraft.trialrooms.dungeon.fight.FightTuning;
import net.tfminecraft.trialrooms.dungeon.fight.Mechanic;
import net.tfminecraft.trialrooms.dungeon.fight.Telegraph;
import net.tfminecraft.trialrooms.dungeon.run.DungeonRun.Member;
import net.tfminecraft.trialrooms.dungeon.run.RunManager.ActiveRun;
import net.tfminecraft.trialrooms.dungeon.template.RoomType;

/**
 * Runs the fights of kits that have a roster: waves from the director, elites and their affixes,
 * bosses with phases and telegraphed mechanics. Players follow along by sound, particles and glow;
 * chat carries only the few things worth reading (a wave coming, a shield falling, a boss phase).
 */
final class Fights {

    /** One room's fight. */
    static final class Encounter {
        final int room;
        final Director.Plan plan;
        final long startedMs;
        final int downsAtStart;
        final Random rng;
        int wave = -1;
        int waveSize;
        long waveStartMs;
        long nextWaveAtMs = -1;
        long lastHitMs;
        boolean lastFew;
        final Set<Entity> alive = new LinkedHashSet<>();
        final Map<UUID, Affix> elites = new HashMap<>();
        final Map<UUID, Integer> waveOf = new HashMap<>();
        final Set<UUID> shieldDown = new HashSet<>();
        final Map<UUID, Long> nextRally = new HashMap<>();
        final Map<UUID, Long> ralliedUntil = new HashMap<>();
        final Set<Entity> extras = new HashSet<>();
        final List<Active> telegraphs = new ArrayList<>();
        BossFight boss;
        LivingEntity bossMob;
        /** Lower bosses leading this room's pack. */
        final Set<Entity> leaders = new HashSet<>();
        BossBar bar;
        final Set<Entity> adds = new HashSet<>();
        /** Mobs just spawned, by spawn time: MythicMobs sets their health and name once more after a moment. */
        final Map<Entity, Long> settling = new HashMap<>();
        /** Damage each settling mob has taken since it spawned, from anything. */
        final Map<Entity, Double> taken = new HashMap<>();
        /** Names this fight gave its elites and boss, kept against MythicMobs' own display names. */
        final Map<Entity, Component> names = new HashMap<>();
        UUID lastSlam;
        /** Enemies still to appear, a few each tick (see {@link Fights#arrive}): they count as standing already. */
        final java.util.ArrayDeque<Coming> coming = new java.util.ArrayDeque<>();
        /** A room event still running keeps the fight from ending (see Events). */
        java.util.function.BooleanSupplier hold = () -> false;

        Encounter(int room, Director.Plan plan, long now, int downs, long seed) {
            this.room = room;
            this.plan = plan;
            this.startedMs = now;
            this.downsAtStart = downs;
            this.rng = new Random(seed);
            this.lastHitMs = now;
        }

        /** A wave fight is over: no enemy left, no wave to come (none called either), no burst still to land. */
        boolean done() {
            return alive.isEmpty() && coming.isEmpty() && wave >= plan.waves().size() - 1 && telegraphs.isEmpty() && !hold.getAsBoolean();
        }

        /** Enemies of the room's pack, those still to appear among them. */
        int standing() {
            return alive.size() + coming.size();
        }

        /** Whether enemies of a wave are still to appear. */
        boolean coming(int wave) {
            return coming.stream().anyMatch(c -> c.wave() == wave);
        }
    }

    /** Enemies that appear per fight and tick: a whole wave in one tick is up to 24 models for every client at once. */
    static final int PER_TICK = 3;

    /** One enemy still to appear: its wave ({@link #OWN_WAVE} outside them) and what brings it. */
    record Coming(int wave, Runnable bring) {
    }

    /** The wave of enemies outside the plan's waves: no elite's shield or rally counts them. */
    static final int OWN_WAVE = -1;

    /** A telegraph being shown, with who stood inside it at the last look. */
    static final class Active {
        final Telegraph t;
        final Map<UUID, Boolean> inside = new HashMap<>();
        final Map<UUID, Long> warned = new HashMap<>();

        Active(Telegraph t) {
            this.t = t;
        }
    }

    private final RunManager runs;
    private final JavaPlugin plugin;
    private final Ports.Mobs mobs;
    private final Ports.Fx fx;
    private final LongSupplier clock;
    private final NamespacedKey scaleKey;
    private final NamespacedKey rootKey;
    private final NamespacedKey paceKey;
    /** How far a dungeon enemy notices players: the largest rooms, no further (pathfinding costs grow with it). */
    static final double FOLLOW = 48;
    /** How much faster enemies move for each tier above the first. */
    static final double PACE_PER_TIER = 0.07;
    private BukkitTask telegraphTask;
    private BukkitTask arrivalTask;

    Fights(RunManager runs, JavaPlugin plugin, Ports.Mobs mobs, Ports.Fx fx, LongSupplier clock) {
        this.runs = runs;
        this.plugin = plugin;
        this.mobs = mobs;
        this.fx = fx;
        this.clock = clock;
        this.scaleKey = new NamespacedKey(plugin, "dungeon_scale");
        this.rootKey = new NamespacedKey(plugin, "dungeon_root");
        this.paceKey = new NamespacedKey(plugin, "dungeon_pace");
    }

    // ------------------------------------------------------------------ health

    /** How long after spawning a mob's health and name are set again (MythicMobs sets its own once more). */
    static final long SETTLE_MS = 2500;

    private void name(Encounter enc, Entity mob, Component name) {
        enc.names.put(mob, name);
        mob.customName(name);
        mob.setCustomNameVisible(true);
    }

    /**
     * Shortly after spawning, MythicMobs applies its own health, base max health and display name
     * once more. Until a mob settles, keep its health at its scaled max less the damage it has
     * taken, a boss's base health its own, and every named mob's name the fight's.
     */
    private void settle(Encounter enc, long now) {
        Iterator<Map.Entry<Entity, Long>> it = enc.settling.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Entity, Long> e = it.next();
            Entity mob = e.getKey();
            if (now - e.getValue() > SETTLE_MS || !mob.isValid()) {
                it.remove();
                enc.taken.remove(mob);
                continue;
            }
            if (mob instanceof LivingEntity living) {
                AttributeInstance max = living.getAttribute(Attribute.MAX_HEALTH);
                if (max != null && living.equals(enc.bossMob) && max.getBaseValue() != enc.boss.def().health()) {
                    max.setBaseValue(enc.boss.def().health());
                }
                double left = maxHealth(living) - enc.taken.getOrDefault(mob, 0.0);
                if (left > 0) {
                    living.setHealth(left);
                }
            }
        }
        enc.names.keySet().removeIf(mob -> !mob.isValid());
        for (Map.Entry<Entity, Component> n : enc.names.entrySet()) {
            // compared as text: a name read back from the entity need not be the same component
            if (!plain(n.getValue()).equals(plain(n.getKey().customName()))) {
                n.getKey().customName(n.getValue());
            }
        }
    }

    private static String plain(Component c) {
        return c == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(c);
    }

    /** A run mob took damage (from anything): a settling mob keeps it when its health is set again. */
    void hurt(ActiveRun ar, Entity mob, double amount) {
        for (Encounter enc : ar.encounters.values()) {
            if (enc.settling.containsKey(mob)) {
                enc.taken.merge(mob, amount, Double::sum);
            }
        }
    }

    /** The most an enemy's health is multiplied by: the recipe's cap, or the kit's. */
    private static double cap(ActiveRun ar) {
        return ar.rules.healthCap() > 0 ? ar.rules.healthCap() : ar.kit.fights().tuning().healthCap();
    }

    /** Whether a mechanic is marked on the ground (a burst from a dead enemy doesn't count: it is not the boss's). */
    static boolean busy(Encounter enc) {
        return enc.telegraphs.stream().anyMatch(a -> a.t.kind() != Telegraph.Kind.BURST);
    }

    /** Multiplies a mob's max health by {@code factor} (one keyed modifier, so it is never doubled) and fills it. */
    /** A health factor: the party's (and an elite's) up to the kit's cap, then the difficulty's on top. */
    double health(ActiveRun ar, double factor) {
        return Math.min(factor, cap(ar)) * ar.difficultyHealth
                * (ar.has(WeeklyAffix.FORTIFIED) ? ar.affixConfig.fortified() : 1);
    }

    /** A boss's health factor: as {@link #health} without Fortified, with Tyrannical. */
    double bossHealth(ActiveRun ar, double factor) {
        return Math.min(factor, cap(ar)) * ar.difficultyHealth * ar.rules.bossHealth()
                * (ar.has(WeeklyAffix.TYRANNICAL) ? ar.affixConfig.tyrantHealth() : 1);
    }

    /** True while a boss mechanic lands its damage. */
    private boolean mechanic;

    /** Whether a boss mechanic's hit is landing now; true once per hit. */
    boolean takeMechanic() {
        boolean was = mechanic;
        mechanic = false;
        return was;
    }

    void mechanic(boolean on) {
        mechanic = on;
    }

    void scale(Entity mob, double factor) {
        if (!(mob instanceof LivingEntity living)) {
            return;
        }
        AttributeInstance max = living.getAttribute(Attribute.MAX_HEALTH);
        if (max == null) {
            return;
        }
        max.removeModifier(scaleKey);
        if (factor != 1) {
            max.addTransientModifier(new AttributeModifier(scaleKey, factor - 1,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
        // the server caps max health: what it can't hold, the mob takes as less damage instead
        double intended = max.getBaseValue() * factor;
        double limit = runs.settings().maxHealth();
        if (intended > limit) {
            tough.put(mob.getUniqueId(), limit / intended);
        } else {
            tough.remove(mob.getUniqueId());
        }
        living.setHealth(max.getValue());
    }

    /** Mobs scaled past the server's max health, and the share of each hit they take for it. */
    private final Map<UUID, Double> tough = new HashMap<>();

    // ------------------------------------------------------------------ starting

    /** The doors of a fight room just shut: plan the fight and bring the first wave (or the boss). */
    void start(ActiveRun ar, int room) {
        long now = clock.getAsLong();
        FightKit kit = ar.kit.fights().atTier(ar.rules.tier());
        RoomType type = ar.run.layout().rooms().get(room).node().type();
        // Mixed, so neighbouring rooms and seeds don't get look-alike fights.
        long seed = new java.util.SplittableRandom(ar.run.layout().seed() * 31 + room).nextLong();
        Random rng = new Random(seed);
        List<String> tags = ar.geo.markerTags(room, "spawn");
        int depth = ar.rules.depth(ar.run.roomsCleared());
        BossDef def = type == RoomType.BOSS ? kit.bossFor(ar.rules.boss(), ar.rules.tier(), ar.run.layout().seed()) : null;
        // the party's size and the room's own size both scale the fight
        double factor = ar.enemyFactor * ar.run.layout().rooms().get(room).template().threat();
        Director.Plan plan = def != null ? new Director.Plan(0, "boss", List.of())
                : Director.plan(kit, type == RoomType.BOSS ? RoomType.ELITE : type, depth, ar.rules.tier(),
                        factor, tags, rng);
        Encounter enc = new Encounter(room, plan, now, ar.run.downs(), seed);
        ar.encounters.put(room, enc);
        if (def != null && startBoss(ar, enc, def, now)) {
            runs.event(ar, "room " + room + " boss " + def.id() + " awakens");
            return;
        }
        if (def != null) {
            // The boss's mob is missing: fight a strong pack instead of an empty room.
            enc = new Encounter(room, Director.plan(kit, RoomType.ELITE, depth, ar.rules.tier(), factor, tags,
                    rng), now,
                    ar.run.downs(), seed);
            ar.encounters.put(room, enc);
        }
        runs.event(ar, "room " + room + " " + type + ": budget " + String.format("%.1f", enc.plan.budget()) + ", pack "
                + enc.plan.pack() + ", " + enc.plan.waves().size() + " wave(s), " + enc.plan.enemies() + " enemies");
        int waves = enc.plan.waves().size();
        startWave(ar, enc, 0, now);
        int first = enc.waveSize;
        for (Player p : inRoom(ar, room)) {
            Texts.warning(waves > 1 ? "fight.seal-waves" : "fight.seal", "waves", waves, "count", first).send(p);
        }
    }

    /**
     * A room's spawn points for its fight: a point under a room event's brazier or stone is swapped
     * for a free one, so no enemy spawns, returns or is moved into a prop. Same order and count.
     */
    List<double[]> points(ActiveRun ar, int room) {
        List<double[]> all = ar.geo.markers(room, "spawn");
        Events.RoomEvent ev = ar.events.get(room);
        if (ev == null) {
            return all;
        }
        List<double[]> out = new ArrayList<>();
        int k = 0;
        for (double[] m : all) {
            boolean prop = ev.prop((int) Math.floor(m[0]), (int) Math.floor(m[1]), (int) Math.floor(m[2])) >= 0;
            out.add(prop ? ev.spawnAt.get(k++ % ev.spawnAt.size()) : m);
        }
        return out;
    }

    /** A fight with no planned enemies, for a room event that brings its own; the doors stay shut while it holds. */
    Encounter startHeld(ActiveRun ar, int room, String what) {
        long now = clock.getAsLong();
        long seed = new java.util.SplittableRandom(ar.run.layout().seed() * 31 + room).nextLong();
        Encounter enc = new Encounter(room, new Director.Plan(0, what, List.of(List.of())), now, ar.run.downs(), seed);
        enc.wave = 0;
        ar.encounters.put(room, enc);
        runs.event(ar, "room " + room + " " + what);
        return enc;
    }

    /**
     * A group of normal enemies within a budget (scaled for the party), at the given points in
     * turn, joining a room's fight.
     */
    void reinforce(ActiveRun ar, int room, double budget, List<double[]> points) {
        Encounter enc = ar.encounters.get(room);
        List<String> tags = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) {
            tags.add("melee");
        }
        for (Director.Spawn s : Director.adds(ar.kit.fights().atTier(ar.rules.tier()), budget * ar.enemyFactor, tags, enc.rng)) {
            double[] from = points.get(enc.rng.nextInt(points.size()));
            enc.coming.add(new Coming(OWN_WAVE, () -> {
                Entity mob = spawn(ar, enc, s.entry().mob(), near(ar, room, from, enc.rng));
                if (mob != null) {
                    enc.alive.add(mob);
                    enc.waveOf.put(mob.getUniqueId(), OWN_WAVE);
                    scale(mob, health(ar, ar.healthFactor));
                }
            }));
        }
        bring(enc);
        for (Player p : inRoom(ar, room)) {
            p.playSound(p.getLocation(), "minecraft:item.goat_horn.sound.1", 1f, 1.2f);
        }
    }

    /** Starts a wave: its first enemies appear now, the rest over the next ticks. */
    private void startWave(ActiveRun ar, Encounter enc, int w, long now) {
        enc.wave = w;
        enc.waveStartMs = now;
        enc.lastHitMs = now;
        enc.nextWaveAtMs = -1;
        enc.waveSize = 0;
        if (w >= enc.plan.waves().size()) {
            return;
        }
        List<double[]> points = points(ar, enc.room);
        for (Director.Spawn s : enc.plan.waves().get(w)) {
            double[] from = s.marker() >= 0 ? points.get(s.marker()) : ar.geo.centre(enc.room);
            enc.waveSize++;
            enc.coming.add(new Coming(w, () -> join(ar, enc, s, w, from)));
        }
        bring(enc);
        if (w > 0) {
            runs.tellRoom(ar, enc.room, Texts.warning("fight.wave", "wave", (w + 1), "waves", enc.plan.waves().size(), "count", enc.waveSize));
        }
    }

    /** One enemy of a wave appears; one that can't is not counted in its wave. */
    private void join(ActiveRun ar, Encounter enc, Director.Spawn s, int w, double[] from) {
        Entity mob = spawn(ar, enc, s.entry().mob(), near(ar, enc.room, from, enc.rng));
        if (mob == null) {
            enc.waveSize--;
            return;
        }
        enc.alive.add(mob);
        enc.waveOf.put(mob.getUniqueId(), w);
        if (s.entry().leader()) {
            enc.leaders.add(mob);
        }
        double factor = ar.healthFactor;
        if (s.elite()) {
            factor *= ar.kit.fights().tuning().eliteHealth();
            enc.elites.put(mob.getUniqueId(), s.affix());
            String name = s.affix().title() + " " + baseName(mob);
            name(enc, mob, Component.text(name, NamedTextColor.GOLD));
            runs.tellRoom(ar, enc.room, Texts.info("fight.leader", "name", name, "hint", s.affix().hint()));
        }
        scale(mob, health(ar, factor));
    }

    /** Brings a fight's next few enemies now, and the rest from the next tick on. */
    private void bring(Encounter enc) {
        for (int i = 0; i < PER_TICK && !enc.coming.isEmpty(); i++) {
            Coming next = enc.coming.poll();
            int before = enc.alive.size();
            try {
                next.bring().run();
            } catch (RuntimeException | LinkageError e) {
                // (one that breaks must not keep the others away: the room could never be cleared)
                plugin.getLogger().log(java.util.logging.Level.WARNING, "[dungeons] an enemy could not appear", e);
                if (next.wave() != OWN_WAVE && enc.alive.size() == before) {
                    enc.waveSize--;
                }
            }
        }
        if (!enc.coming.isEmpty() && arrivalTask == null) {
            arrivalTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::arrive, 1L, 1L);
        }
    }

    /** Every tick while enemies are still to appear: a few more in each fight (none for a boss that fell). */
    void arrive() {
        boolean any = false;
        for (ActiveRun ar : runs.runs()) {
            for (Encounter enc : ar.encounters.values()) {
                if (enc.bossMob != null && gone(enc.bossMob)) {
                    enc.coming.clear();
                }
                bring(enc);
                any |= !enc.coming.isEmpty();
            }
        }
        if (!any && arrivalTask != null) {
            arrivalTask.cancel();
            arrivalTask = null;
        }
    }

    static String baseName(Entity mob) {
        String text = plain(mob.customName());
        return text.isBlank() ? mob.getName() : text;
    }

    /** Spawns one mob of the fight and registers it with the run. */
    private Entity spawn(ActiveRun ar, Encounter enc, String type, Location at) {
        // its level is the difficulty's tier (on top of the recipe's), so its skills can grow with it
        Entity mob = mobs.spawn(type, at, ar.rules.mobLevel() + ar.rules.tier() - 1);
        if (mob == null) {
            plugin.getLogger().warning("[dungeons] unknown mob " + type + " in kit " + ar.kit.id());
            return null;
        }
        // Its spawn event may have filed it as a stray; it is one of ours.
        enc.extras.remove(mob);
        ar.extras.remove(mob);
        enc.settling.put(mob, clock.getAsLong());
        runs.register(ar, mob, new double[] { at.getX(), at.getY(), at.getZ() });
        if (mob instanceof org.bukkit.entity.Mob m) {
            hunt(ar, enc, m);
        }
        return mob;
    }

    /**
     * Where an enemy appears: a random free spot around its point (floor below, room to stand, still
     * inside the room, not on top of a player), so groups don't stand in the same places each time;
     * else the point itself.
     */
    Location near(ActiveRun ar, int room, double[] base, Random rng) {
        World w = runs.world();
        List<Player> here = inRoom(ar, room);
        for (int k = 0; k < 8; k++) {
            double angle = rng.nextDouble() * 2 * Math.PI;
            double r = 1.5 + rng.nextDouble() * 3;
            double x = base[0] + Math.cos(angle) * r;
            double z = base[2] + Math.sin(angle) * r;
            if (ar.geo.roomAt(x, z) == room && standable(w, x, base[1], z) && clearOf(here, x, z)) {
                return new Location(w, x, base[1], z);
            }
        }
        return new Location(w, base[0], base[1], base[2]);
    }

    /** Whether a spot is at least 4 blocks from every player. */
    static boolean clearOf(List<Player> players, double x, double z) {
        return players.stream().noneMatch(p -> Math.hypot(p.getLocation().getX() - x, p.getLocation().getZ() - z) < 4);
    }

    private static boolean standable(World w, double x, double y, double z) {
        int bx = (int) Math.floor(x);
        int by = (int) Math.floor(y);
        int bz = (int) Math.floor(z);
        Block feet = w.getBlockAt(bx, by, bz);
        return feet.isPassable() && w.getBlockAt(bx, by + 1, bz).isPassable() && !w.getBlockAt(bx, by - 1, bz).isPassable();
    }

    /**
     * An enemy notices the whole room (big rooms were past its own range), moves faster on harder
     * tiers, and starts on the nearest player.
     */
    private void hunt(ActiveRun ar, Encounter enc, org.bukkit.entity.Mob m) {
        AttributeInstance range = m.getAttribute(Attribute.FOLLOW_RANGE);
        if (range != null && range.getBaseValue() < FOLLOW) {
            range.setBaseValue(FOLLOW);
        }
        AttributeInstance speed = m.getAttribute(Attribute.MOVEMENT_SPEED);
        if (speed != null && ar.rules.tier() > 1) {
            speed.removeModifier(paceKey);
            speed.addTransientModifier(new AttributeModifier(paceKey, PACE_PER_TIER * (ar.rules.tier() - 1),
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
        Location at = m.getLocation();
        inRoom(ar, enc.room).stream()
                .min(java.util.Comparator.comparingDouble(p -> p.getLocation().distanceSquared(at)))
                .ifPresent(m::setTarget);
    }

    /** Spawns a boss at its room's boss marker (or the room's centre); false when its mob can't be had. */
    boolean startBoss(ActiveRun ar, Encounter enc, BossDef def, long now) {
        List<String> tags = ar.geo.markerTags(enc.room, "spawn");
        int marker = tags.indexOf("boss");
        double[] at = marker < 0 ? ar.geo.centre(enc.room) : ar.geo.markers(enc.room, "spawn").get(marker);
        Entity mob = spawn(ar, enc, def.mob(), new Location(runs.world(), at[0], at[1], at[2]));
        if (!(mob instanceof LivingEntity living)) {
            if (mob != null) {
                runs.forget(mob);
                mobs.remove(mob);
            }
            return false;
        }
        AttributeInstance max = living.getAttribute(Attribute.MAX_HEALTH);
        if (max != null) {
            max.setBaseValue(def.health());
        }
        scale(living, bossHealth(ar, ar.healthFactor));
        name(enc, living, Component.text(def.name(), NamedTextColor.DARK_RED));
        enc.boss = new BossFight(def, ar.kit.fights().tuning(), now);
        enc.bossMob = living;
        enc.bar = BossBar.bossBar(Texts.part("bar.boss", "boss", def.name()), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
        for (Player p : runs.online(ar)) {
            p.showBossBar(enc.bar);
            p.playSound(living.getLocation(), "minecraft:entity.wither.spawn", 0.6f, 1f);
        }
        runs.tell(ar, Texts.warning("boss.awakens", "boss", def.name()));
        if (def.phases().getFirst().adds() > 0) {
            spawnAdds(ar, enc, def.phases().getFirst().adds());
        }
        return true;
    }

    private void spawnAdds(ActiveRun ar, Encounter enc, double budget) {
        List<double[]> points = ar.geo.markers(enc.room, "spawn");
        List<String> tags = ar.geo.markerTags(enc.room, "spawn");
        for (Director.Spawn s : Director.adds(ar.kit.fights().atTier(ar.rules.tier()), budget * ar.enemyFactor, tags, enc.rng)) {
            double[] from = s.marker() >= 0 ? points.get(s.marker()) : ar.geo.centre(enc.room);
            enc.coming.add(new Coming(OWN_WAVE, () -> {
                Entity mob = spawn(ar, enc, s.entry().mob(), near(ar, enc.room, from, enc.rng));
                if (mob != null) {
                    enc.adds.add(mob);
                    scale(mob, health(ar, ar.healthFactor));
                }
            }));
        }
        bring(enc);
        for (Player p : inRoom(ar, enc.room)) {
            p.playSound(p.getLocation(), "minecraft:item.goat_horn.sound.1", 1f, 1f);
        }
    }

    // ------------------------------------------------------------------ the half-second step

    /** One step of a room's fight. True when it is over and the room can open. */
    boolean step(ActiveRun ar, int room) {
        Encounter enc = ar.encounters.get(room);
        if (enc == null) {
            return true;
        }
        long now = clock.getAsLong();
        prune(enc.alive);
        prune(enc.adds);
        prune(enc.extras);
        settle(enc, now);
        if (enc.boss != null) {
            List<Entity> fighting = new ArrayList<>(enc.adds);
            fighting.add(enc.bossMob);
            stall(ar, enc, now, fighting);
            return stepBoss(ar, enc, now);
        }
        affixes(ar, enc, now);
        waves(ar, enc, now);
        stall(ar, enc, now, enc.alive);
        lastFew(ar, enc);
        return enc.done();
    }

    private void prune(Set<Entity> set) {
        Iterator<Entity> it = set.iterator();
        while (it.hasNext()) {
            Entity e = it.next();
            if (!e.isValid() || e.isDead()) {
                it.remove();
                runs.forget(e);
            }
        }
    }

    private void waves(ActiveRun ar, Encounter enc, long now) {
        FightTuning t = ar.kit.fights().tuning();
        if (enc.nextWaveAtMs >= 0) {
            if (now >= enc.nextWaveAtMs) {
                startWave(ar, enc, enc.wave + 1, now);
            }
            return;
        }
        if (enc.wave + 1 >= enc.plan.waves().size()) {
            return;
        }
        int left = enc.standing();
        boolean low = left <= Math.ceil(t.waveRemain() * enc.waveSize);
        boolean slow = now - enc.waveStartMs >= t.waveTimeoutSeconds() * 1000L && left <= t.waveTimeoutAlive() * enc.waveSize;
        if (!low && !slow) {
            return;
        }
        enc.nextWaveAtMs = now + t.waveWarningSeconds() * 1000L;
        List<double[]> points = points(ar, enc.room);
        Director.Spawn first = enc.plan.waves().get(enc.wave + 1).getFirst();
        double[] from = first.marker() >= 0 ? points.get(first.marker()) : ar.geo.centre(enc.room);
        Location at = new Location(runs.world(), from[0], from[1], from[2]);
        for (Player p : inRoom(ar, enc.room)) {
            Location l = p.getLocation();
            RunManager.notice(p, Texts.info("fight.more-coming", "seconds", t.waveWarningSeconds(), "where", RunGeometry.direction(l.getX(), l.getY(), l.getZ(), l.getYaw(), from[0], from[1], from[2])));
            p.playSound(at, "minecraft:item.goat_horn.sound.0", 1f, 1f);
        }
    }

    private void affixes(ActiveRun ar, Encounter enc, long now) {
        FightTuning t = ar.kit.fights().tuning();
        for (Entity e : enc.alive) {
            Affix a = enc.elites.get(e.getUniqueId());
            if (a == Affix.SHIELDED) {
                if (shieldUp(enc, e)) {
                    fx.burst(e.getLocation());
                } else if (enc.shieldDown.add(e.getUniqueId())) {
                    runs.tellRoom(ar, enc.room, Texts.success("fight.shield-falls", "name", baseName(e)));
                }
            } else if (a == Affix.RALLYING && now >= enc.nextRally.getOrDefault(e.getUniqueId(), 0L)
                    && !enc.coming(enc.waveOf.get(e.getUniqueId()))) { // (a rally waits for its whole pack)
                enc.nextRally.put(e.getUniqueId(), now + t.rallyEverySeconds() * 1000L);
                Integer wave = enc.waveOf.get(e.getUniqueId());
                for (Entity mate : enc.alive) {
                    if (Integer.valueOf(enc.waveOf.getOrDefault(mate.getUniqueId(), -1)).equals(wave)
                            && mate.getLocation().distance(e.getLocation()) <= t.rallyRadius()) {
                        enc.ralliedUntil.put(mate.getUniqueId(), now + t.rallySeconds() * 1000L);
                    }
                }
                fx.burst(e.getLocation());
                for (Player p : inRoom(ar, enc.room)) {
                    p.playSound(e.getLocation(), "minecraft:entity.evoker.prepare_summon", 1f, 1.2f);
                }
            }
        }
    }

    /** A shielded elite's shield holds while any other enemy of its wave stands. */
    private static boolean shieldUp(Encounter enc, Entity elite) {
        Integer wave = enc.waveOf.get(elite.getUniqueId());
        if (enc.coming(wave)) {
            return true;
        }
        for (Entity e : enc.alive) {
            if (!e.equals(elite) && wave.equals(enc.waveOf.get(e.getUniqueId()))) {
                return true;
            }
        }
        return false;
    }

    /** Enemies nobody has hit for a while (stuck or hiding) are moved to the marker nearest a player. */
    private void stall(ActiveRun ar, Encounter enc, long now, java.util.Collection<Entity> fighting) {
        FightTuning t = ar.kit.fights().tuning();
        if (fighting.isEmpty() || now - enc.lastHitMs < t.stallSeconds() * 1000L || busy(enc)) {
            return;
        }
        List<Player> here = inRoom(ar, enc.room);
        List<double[]> points = points(ar, enc.room);
        enc.lastHitMs = now;
        if (here.isEmpty() || points.isEmpty()) {
            return;
        }
        double[] best = null;
        double bestD = Double.MAX_VALUE;
        for (double[] m : points) {
            for (Player p : here) {
                Location l = p.getLocation();
                // Height counts: in a room with a balcony, the nearest marker must be on the player's level.
                double d = Math.sqrt(Math.pow(m[0] - l.getX(), 2) + Math.pow(m[1] - l.getY(), 2)
                        + Math.pow(m[2] - l.getZ(), 2));
                if (d < bestD) {
                    bestD = d;
                    best = m;
                }
            }
        }
        for (Entity e : fighting) {
            e.teleport(new Location(runs.world(), best[0], best[1], best[2]));
        }
        runs.event(ar, "room " + enc.room + ": " + fighting.size() + " idle enemies moved to the players");
    }

    /** With two or fewer enemies left in the last wave: they glow, so players can find them. */
    private void lastFew(ActiveRun ar, Encounter enc) {
        if (enc.alive.isEmpty() || enc.standing() > 2 || enc.wave < enc.plan.waves().size() - 1
                || enc.hold.getAsBoolean()) { // a room event still brings more
            return;
        }
        if (!enc.lastFew) {
            enc.lastFew = true;
            for (Entity e : enc.alive) {
                if (e instanceof LivingEntity l) {
                    l.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, PotionEffect.INFINITE_DURATION, 0,
                            false, false));
                }
            }
            runs.tellRoom(ar, enc.room, Texts.info(enc.alive.size() == 1 ? "fight.one-left" : "fight.two-left"));
        }
    }

    // ------------------------------------------------------------------ bosses

    private boolean stepBoss(ActiveRun ar, Encounter enc, long now) {
        BossFight boss = enc.boss;
        LivingEntity mob = enc.bossMob;
        String name = boss.def().name();
        if (!mob.isValid() || mob.isDead()) {
            runs.event(ar, "boss " + boss.def().id() + " defeated after " + (now - boss.startMs()) / 1000 + "s, phase "
                    + (boss.phase() + 1) + ", mechanic hits " + boss.mechanicHits() + (boss.enraged() ? ", enraged" : ""));
            enc.coming.clear();
            removeAll(enc.adds);
            enc.telegraphs.clear();
            hideBar(ar, enc);
            enc.boss = null;
            enc.bossMob = null;
            runs.forget(mob);
            return true;
        }
        double full = maxHealth(mob);
        phase(ar, enc, now);
        if (boss.immune(now)) { // (its guard is up: a shimmer shows hits won't land)
            runs.world().spawnParticle(org.bukkit.Particle.END_ROD, mob.getLocation().add(0, 1.5, 0), 12, 0.8, 1, 0.8,
                    0.01);
        }
        enc.bar.progress((float) Math.max(0, Math.min(1, mob.getHealth() / full)));
        for (Player p : runs.online(ar)) {
            p.showBossBar(enc.bar);
        }
        FightTuning t = ar.kit.fights().tuning();
        if (boss.enrage(now)) {
            runs.tell(ar, Texts.warning("boss.enraged", "boss", name));
            runs.event(ar, "boss " + boss.def().id() + " enraged");
        }
        if (boss.enrageAdds(now, enc.adds.size() + enc.coming.size())) {
            spawnAdds(ar, enc, t.rallyCallAdds());
        }
        Mechanic m = boss.next(now, busy(enc), enc.adds.size() + enc.coming.size());
        if (m != null) {
            mechanic(ar, enc, m, now);
        }
        return false;
    }

    private void mechanic(ActiveRun ar, Encounter enc, Mechanic m, long now) {
        FightTuning t = ar.kit.fights().tuning();
        String name = enc.boss.def().name();
        LivingEntity mob = enc.bossMob;
        switch (m) {
            case SLAM -> {
                Player target = slamTarget(ar, enc);
                if (target == null) {
                    enc.boss.resolved(now);
                    return;
                }
                enc.lastSlam = target.getUniqueId();
                Location l = target.getLocation();
                telegraph(enc, new Telegraph(Telegraph.Kind.SLAM, l.getX(), l.getY(), l.getZ(), t.slamRadius(), now,
                        now + (long) (t.slamSeconds() * 1000)));
                runs.tellRoom(ar, enc.room, Texts.warning("boss.slam", "boss", name, "player", target.getName()));
                Texts.warning("boss.slam-you", "seconds", (int) Math.ceil(t.slamSeconds())).send(target);
            }
            case SHOCKWAVE -> {
                Location l = mob.getLocation();
                AttributeInstance speed = mob.getAttribute(Attribute.MOVEMENT_SPEED);
                if (speed != null) {
                    speed.removeModifier(rootKey);
                    speed.addTransientModifier(new AttributeModifier(rootKey, -1,
                            AttributeModifier.Operation.MULTIPLY_SCALAR_1));
                }
                telegraph(enc, new Telegraph(Telegraph.Kind.SHOCKWAVE, l.getX(), l.getY(), l.getZ(),
                        t.shockwaveRadius(), now, now + (long) (t.shockwaveSeconds() * 1000)));
                runs.tellRoom(ar, enc.room, Texts.warning("boss.shockwave", "boss", name));
                for (Player p : inRoom(ar, enc.room)) {
                    p.playSound(l, "minecraft:block.beacon.power_select", 1f, 0.6f);
                }
            }
            default -> {
                spawnAdds(ar, enc, t.rallyCallAdds());
                runs.tellRoom(ar, enc.room, Texts.warning("boss.calls", "boss", name));
                enc.boss.resolved(now);
            }
        }
    }

    /**
     * Who a slam marks: the boss's own target when it can be, else another player; never someone
     * downed, out, reviving a friend, or (with anyone else to pick) the last player slammed.
     */
    private Player slamTarget(ActiveRun ar, Encounter enc) {
        List<Player> candidates = new ArrayList<>();
        double radius = runs.settings().reviveRadius();
        for (Player p : inRoom(ar, enc.room)) {
            Member m = ar.run.member(p.getUniqueId());
            if (!m.playing() || reviving(ar, p, radius)) {
                continue;
            }
            candidates.add(p);
        }
        if (candidates.size() > 1) {
            candidates.removeIf(p -> p.getUniqueId().equals(enc.lastSlam));
        }
        if (candidates.isEmpty()) {
            return null;
        }
        if (enc.bossMob instanceof Mob mob && mob.getTarget() instanceof Player p && candidates.contains(p)) {
            return p;
        }
        return candidates.get(enc.rng.nextInt(candidates.size()));
    }

    private boolean reviving(ActiveRun ar, Player p, double radius) {
        if (!p.isSneaking()) {
            return false;
        }
        for (Member m : ar.run.present()) {
            Location at = ar.downedAt.get(m.id());
            if (m.status() == DungeonRun.Status.DOWNED && at.distance(p.getLocation()) <= radius) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ telegraphs

    private void telegraph(Encounter enc, Telegraph t) {
        enc.telegraphs.add(new Active(t));
        if (telegraphTask == null) {
            telegraphTask = plugin.getServer().getScheduler().runTaskTimer(plugin, this::telegraphTick, 2L, 2L);
        }
    }

    /** Every two ticks while any warning shows: draw it, cue the players in it, and land it when due. */
    void telegraphTick() {
        long now = clock.getAsLong();
        boolean any = false;
        for (ActiveRun ar : runs.runs()) {
            for (Encounter enc : ar.encounters.values()) {
                Iterator<Active> it = enc.telegraphs.iterator();
                while (it.hasNext()) {
                    Active a = it.next();
                    if (a.t.kind() != Telegraph.Kind.BURST && gone(enc.bossMob)) {
                        it.remove(); // the boss fell: its warning lands on nobody
                        continue;
                    }
                    cue(ar, enc, a, now);
                    if (a.t.due(now)) {
                        it.remove();
                        land(ar, enc, a.t, now);
                    }
                }
                any |= !enc.telegraphs.isEmpty();
            }
        }
        if (!any && telegraphTask != null) {
            telegraphTask.cancel();
            telegraphTask = null;
        }
    }

    private void cue(ActiveRun ar, Encounter enc, Active a, long now) {
        Telegraph t = a.t;
        fx.ring(runs.world(), t.x(), t.y(), t.z(), t.radius());
        for (Player p : inRoom(ar, enc.room)) {
            if (!ar.run.member(p.getUniqueId()).playing()) {
                continue;
            }
            Location l = p.getLocation();
            boolean in = t.inside(l.getX(), l.getY(), l.getZ());
            Boolean before = a.inside.put(p.getUniqueId(), in);
            if (in) {
                // a low note each second while standing in it, higher as it comes due
                if (now - a.warned.getOrDefault(p.getUniqueId(), Long.MIN_VALUE / 2) >= 1000) {
                    a.warned.put(p.getUniqueId(), now);
                    float pitch = (float) Math.min(1.2, 0.5 + 0.25 * Math.max(0, 3 - t.secondsLeft(now)));
                    p.playSound(l, "minecraft:block.note_block.bass", 1f, pitch);
                }
            } else if (Boolean.TRUE.equals(before)) {
                p.playSound(l, "minecraft:block.note_block.chime", 1f, 1.5f);
            }
        }
    }

    private void land(ActiveRun ar, Encounter enc, Telegraph t, long now) {
        FightTuning tuning = ar.kit.fights().tuning();
        double share = switch (t.kind()) {
            case SLAM -> tuning.slamDamage();
            case SHOCKWAVE -> tuning.shockwaveDamage();
            default -> tuning.burstDamage();
        };
        share = tuning.damage(share, ar.rules.tier());
        Entity source = t.kind() == Telegraph.Kind.BURST ? null : enc.bossMob;
        for (Player p : inRoom(ar, enc.room)) {
            Location l = p.getLocation();
            if (!ar.run.member(p.getUniqueId()).playing() || !t.inside(l.getX(), l.getY(), l.getZ())) {
                continue;
            }
            p.setNoDamageTicks(0); // a recent hit must not soak the mechanic
            mechanic = true;
            try {
                fx.hurt(p, share * maxHealth(p), source);
            } finally {
                mechanic = false;
            }
            if (t.kind() != Telegraph.Kind.BURST) {
                enc.boss.hit();
            }
        }
        for (Player p : inRoom(ar, enc.room)) {
            p.playSound(new Location(runs.world(), t.x(), t.y(), t.z()), "minecraft:entity.generic.explode", 0.8f, 1f);
        }
        if (t.kind() == Telegraph.Kind.SHOCKWAVE) {
            AttributeInstance speed = enc.bossMob.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) {
                speed.removeModifier(rootKey);
            }
        }
        if (t.kind() != Telegraph.Kind.BURST) {
            enc.boss.resolved(now);
        }
    }

    // ------------------------------------------------------------------ damage hooks

    /** How hard a run mob hits now: rallied, enraged, or not at all while charging a shockwave. */
    double outgoing(ActiveRun ar, Entity source) {
        return base(ar, source) * affixed(ar, source);
    }

    /** What this week's affixes add to a hit: a boss's Tyrannical, a wounded enemy's Raging, Bolstering. */
    private double affixed(ActiveRun ar, Entity source) {
        if (ar.affixes.isEmpty()) {
            return 1;
        }
        Affixes c = ar.affixConfig;
        double f = 1;
        if (ar.has(WeeklyAffix.TYRANNICAL) && ar.encounters.values().stream().anyMatch(e -> source.equals(e.bossMob))) {
            f *= c.tyrantDamage();
        }
        if (mechanic) { // a mechanic's damage is a share of health, tuned per tier: only Tyrannical touches it
            return f;
        }
        f *= 1 + c.bolster() * ar.bolstered.getOrDefault(source.getUniqueId(), 0);
        if (ar.has(WeeklyAffix.RAGING) && source instanceof LivingEntity le && le.getAttribute(Attribute.MAX_HEALTH) != null
                && le.getHealth() <= le.getAttribute(Attribute.MAX_HEALTH).getValue() * c.rageBelow()
                && ar.encounters.values().stream().noneMatch(e -> e.settling.containsKey(source))) {
            f *= c.rageDamage(); // (not while its health is still being set after it spawned)
        }
        return f;
    }

    private double base(ActiveRun ar, Entity source) {
        long now = clock.getAsLong();
        for (Encounter enc : ar.encounters.values()) {
            if (source.equals(enc.bossMob)) {
                for (Active a : enc.telegraphs) {
                    if (a.t.kind() == Telegraph.Kind.SHOCKWAVE) {
                        return 0;
                    }
                }
                return enc.boss.damageFactor();
            }
            Long until = enc.ralliedUntil.get(source.getUniqueId());
            if (until != null && until > now) {
                return ar.kit.fights().tuning().rallyFactor();
            }
        }
        return 1;
    }

    /** Whether a run enemy's attack areas are marked on the ground: a boss, or a lower boss leading a room. */
    boolean marked(ActiveRun ar, Entity mob) {
        return ar.encounters.values().stream().anyMatch(enc -> mob.equals(enc.bossMob) || enc.leaders.contains(mob));
    }

    /** Starts a boss's next phase once its health has come down to it. */
    private void phase(ActiveRun ar, Encounter enc, long now) {
        BossFight boss = enc.boss;
        LivingEntity mob = enc.bossMob;
        String name = boss.def().name();
        double full = maxHealth(mob);
        BossDef.Phase phase = boss.crossed(mob.getHealth(), full, now);
        if (phase != null) {
            mob.setHealth(Math.min(full, Math.max(1, full * phase.at() / 100.0)));
            int n = boss.phase() + 1;
            enc.bar.name(Texts.part("bar.boss-phase", "boss", name, "phase", n));
            runs.event(ar, "boss " + boss.def().id() + " phase " + n + " at " + (now - boss.startMs()) / 1000 + "s");
            for (Player p : inRoom(ar, enc.room)) {
                RunManager.notice(p, Texts.info("boss.phase", "boss", name, "phase", n, "phases", boss.def().phases().size()));
                p.playSound(mob.getLocation(), "minecraft:entity.ravager.roar", 1f, 0.8f);
            }
            if (phase.adds() > 0) {
                spawnAdds(ar, enc, phase.adds());
            }
        }
    }

    /** A boss struck down to its next phase starts it now, not at the next step. */
    void phaseNow(ActiveRun ar, Entity mob) {
        for (Encounter enc : ar.encounters.values()) {
            if (mob.equals(enc.bossMob) && enc.bossMob.isValid() && !enc.bossMob.isDead()) {
                phase(ar, enc, clock.getAsLong());
            }
        }
    }

    /** How much of a hit a run mob takes: none from a boss between phases, less from a shielded elite. */
    double incoming(ActiveRun ar, Entity mob) {
        long now = clock.getAsLong();
        double share = tough.getOrDefault(mob.getUniqueId(), 1.0);
        for (Encounter enc : ar.encounters.values()) {
            if (mob.equals(enc.bossMob) && enc.boss.immune(now)) {
                return 0;
            }
            if (enc.elites.get(mob.getUniqueId()) == Affix.SHIELDED && shieldUp(enc, mob)) {
                return (1 - ar.kit.fights().tuning().shieldReduction()) * share;
            }
        }
        return share;
    }

    /** Most damage a hit may deal to a boss: no lower than its next phase's start. Infinite for other mobs. */
    double cap(ActiveRun ar, Entity mob) {
        for (Encounter enc : ar.encounters.values()) {
            if (mob.equals(enc.bossMob)) {
                return Math.max(0, enc.bossMob.getHealth() - enc.boss.floorShare() * maxHealth(enc.bossMob));
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    /** A player hit a run mob: the fight is not stalled. */
    void hit(ActiveRun ar, Entity mob) {
        for (Encounter enc : ar.encounters.values()) {
            if (enc.alive.contains(mob) || mob.equals(enc.bossMob) || enc.adds.contains(mob)) {
                enc.lastHitMs = clock.getAsLong();
            }
        }
    }

    /** A run mob died: a volatile elite's remains start to burst. */
    void died(ActiveRun ar, Entity mob) {
        tough.remove(mob.getUniqueId());
        for (Encounter enc : ar.encounters.values()) {
            boolean ours = enc.alive.contains(mob) || enc.adds.contains(mob);
            if (ours && ar.has(WeeklyAffix.BOLSTERING)) {
                bolster(ar, enc, mob);
            }
            boolean elite = enc.elites.get(mob.getUniqueId()) == Affix.VOLATILE;
            if (!elite && ours && ar.has(WeeklyAffix.VOLATILE) && burstNear(ar, enc, mob.getLocation())) {
                continue; // one burst already waits here: enemies dying together burst once
            }
            if (elite || ours && ar.has(WeeklyAffix.VOLATILE)) {
                FightTuning t = ar.kit.fights().tuning();
                long now = clock.getAsLong();
                Location l = mob.getLocation();
                telegraph(enc, new Telegraph(Telegraph.Kind.BURST, l.getX(), l.getY(), l.getZ(), t.burstRadius(), now,
                        now + (long) (t.burstSeconds() * 1000)));
                runs.tellRoom(ar, enc.room, Texts.warning("fight.remains", "name", baseName(mob)));
            }
        }
    }

    /** Whether a waiting burst overlaps one at a spot (within two radii, on the same level). */
    private static boolean burstNear(ActiveRun ar, Encounter enc, Location l) {
        double r = ar.kit.fights().tuning().burstRadius();
        return enc.telegraphs.stream().anyMatch(a -> a.t.kind() == Telegraph.Kind.BURST
                && Math.abs(a.t.y() - l.getY()) <= Telegraph.BAND
                && Math.hypot(a.t.x() - l.getX(), a.t.z() - l.getZ()) <= 2 * r);
    }

    /** Bolstering: the enemies near a death (adds too, never the boss) hit harder from now on. */
    private void bolster(ActiveRun ar, Encounter enc, Entity dead) {
        double r = ar.affixConfig.bolsterRadius();
        boolean any = false;
        List<Entity> others = new ArrayList<>(enc.alive);
        others.addAll(enc.adds);
        for (Entity e : others) {
            if (!e.equals(dead) && e.isValid() && dead.getLocation().getWorld().equals(e.getLocation().getWorld())
                    && e.getLocation().distance(dead.getLocation()) <= r) {
                ar.bolstered.merge(e.getUniqueId(), 1, Integer::sum);
                any = true;
            }
        }
        if (any) {
            runs.tellRoom(ar, enc.room, Texts.warning("fight.stronger"));
        }
    }

    /** Something spawned inside a run (a mob's summons): it belongs to the room and goes with it. */
    void adopt(ActiveRun ar, Entity e) {
        runs.mark(ar, e);
        int room = ar.geo.roomAt(e.getLocation().getX(), e.getLocation().getZ());
        Encounter enc = ar.encounters.get(room);
        if (enc != null) {
            enc.extras.add(e);
        } else {
            ar.extras.add(e);
        }
    }

    // ------------------------------------------------------------------ ending

    /** A room's fight is over: what is left of it goes, and the run log gets a line. */
    void cleared(ActiveRun ar, int room) {
        Encounter enc = ar.encounters.remove(room);
        if (enc == null) {
            return;
        }
        long now = clock.getAsLong();
        runs.event(ar, "room " + room + " cleared in " + (now - enc.startedMs) / 1000 + "s, downs "
                + (ar.run.downs() - enc.downsAtStart) + ", elites " + enc.elites.values());
        enc.coming.clear();
        removeAll(enc.alive);
        removeAll(enc.adds);
        removeAll(enc.extras);
        hideBar(ar, enc);
    }

    /** The run ends: every fight's mobs and strays go. */
    void ended(ActiveRun ar) {
        for (Encounter enc : ar.encounters.values()) {
            enc.coming.clear();
            removeAll(enc.alive);
            removeAll(enc.adds);
            removeAll(enc.extras);
            if (enc.bossMob != null) {
                runs.forget(enc.bossMob);
                mobs.remove(enc.bossMob);
            }
            hideBar(ar, enc);
        }
        ar.encounters.clear();
        removeAll(ar.extras);
    }

    /** A player left the run: their boss bars go. */
    void left(ActiveRun ar, Player p) {
        for (Encounter enc : ar.encounters.values()) {
            if (enc.bar != null) {
                p.hideBossBar(enc.bar);
            }
        }
    }

    private void hideBar(ActiveRun ar, Encounter enc) {
        if (enc.bar == null) {
            return;
        }
        for (Member m : ar.run.members()) {
            Player p = org.bukkit.Bukkit.getPlayer(m.id());
            if (p != null) {
                p.hideBossBar(enc.bar);
            }
        }
    }

    void removeAll(Set<Entity> set) {
        for (Entity e : set) {
            runs.forget(e);
            mobs.remove(e);
        }
        set.clear();
    }

    private static boolean gone(Entity e) {
        return !e.isValid() || e.isDead();
    }

    /** Max health, or current health for the odd entity without the attribute. */
    static double maxHealth(LivingEntity e) {
        AttributeInstance max = e.getAttribute(Attribute.MAX_HEALTH);
        return max == null ? Math.max(1, e.getHealth()) : max.getValue();
    }

    private List<Player> inRoom(ActiveRun ar, int room) {
        List<Player> out = new ArrayList<>();
        for (Player p : runs.online(ar)) {
            if (ar.run.member(p.getUniqueId()).room() == room) {
                out.add(p);
            }
        }
        return out;
    }
}
