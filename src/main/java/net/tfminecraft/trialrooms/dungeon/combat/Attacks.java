package net.tfminecraft.trialrooms.dungeon.combat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import net.tfminecraft.trialrooms.dungeon.combat.AttackState.Phase;
import net.tfminecraft.trialrooms.dungeon.combat.AttackState.Step;
import net.tfminecraft.trialrooms.dungeon.combat.CombatSettings.Cue;

/**
 * Enemy attacks at work, in any dungeon and for any MythicMobs enemy whose skills use
 * {@code dungeonattack}: the windup with its colour cue (and, for bosses and leaders, its area marked
 * on the ground), the strike on the animation's hit frame, then the enemy standing open. Damage in the
 * windup counts against its poise; a silence or freeze breaks a spell off, and the enemy turns to its
 * alternative. Run every tick.
 */
public final class Attacks implements Listener {

    /** How often areas are drawn again, in ticks. */
    static final int MARK_EVERY = 4;

    private static final class Active {
        final LivingEntity mob;
        final Entity target;
        final AttackState state;
        final MobControl.Area area;
        boolean rooted;
        int age;
        /**
         * Ticks it stays aware with no speed, so its own movement ticks once at speed 0 and drops its last
         * stride (an attack started by a MythicMobs timer comes before the mob's AI in the same tick).
         */
        int settling = 2;

        Active(LivingEntity mob, Entity target, AttackState state, MobControl.Area area) {
            this.mob = mob;
            this.target = target;
            this.state = state;
            this.area = area;
        }
    }

    private final MobControl control;
    private final Supplier<CombatSettings> settings;
    private final Predicate<Entity> marked;
    private final ToIntFunction<Entity> tier;
    private final Map<UUID, Active> active = new HashMap<>();
    /** Enemies whose latest attack was broken off, until their next one starts. */
    private final Map<UUID, LivingEntity> brokenOff = new HashMap<>();

    /** @param marked enemies whose attack areas are marked on the ground (bosses and leaders) */
    public Attacks(MobControl control, Supplier<CombatSettings> settings, Predicate<Entity> marked) {
        this(control, settings, marked, e -> 1);
    }

    /**
     * @param marked enemies whose attack areas are marked on the ground (bosses and leaders)
     * @param tier   difficulty tier of an enemy's run (1 = Normal; higher tiers shorten recovery and stagger openings)
     */
    public Attacks(MobControl control, Supplier<CombatSettings> settings, Predicate<Entity> marked,
            ToIntFunction<Entity> tier) {
        this.control = control;
        this.settings = settings;
        this.marked = marked;
        this.tier = tier;
    }

    /** Recovery ticks scaled by difficulty tier (-10% per tier above 1, floored at 6 when > 0). */
    static int scaledRecover(int recover, int tier) {
        if (recover <= 0 || tier <= 1) {
            return recover;
        }
        double factor = Math.max(0.5, 1.0 - (tier - 1) * 0.10);
        return Math.max(6, (int) Math.round(recover * factor));
    }

    /** Stagger opening ticks scaled by difficulty tier (-2 ticks per tier above 1, floored at 10). */
    static int scaledStagger(int base, int tier) {
        if (tier <= 1) {
            return base;
        }
        return Math.max(10, base - (tier - 1) * 2);
    }

    /** Whether an enemy is in the middle of an attack. */
    public boolean busy(Entity mob) {
        return active.containsKey(mob.getUniqueId());
    }

    /** Where an enemy's attack is, or null. */
    public Phase phase(Entity mob) {
        Active a = active.get(mob.getUniqueId());
        return a == null ? null : a.state.phase();
    }

    /**
     * Whether an enemy's latest attack was broken off (a stagger, a silence on a spell, a freeze or stun):
     * the parts of its start skill still to come must not play (MythicMobs condition {@code dungeonbroken}).
     */
    public boolean brokenOff(Entity mob) {
        return brokenOff.containsKey(mob.getUniqueId());
    }

    /** Starts an attack; false when the enemy is already attacking (or dead). */
    public boolean start(LivingEntity mob, Entity target, AttackSpec spec) {
        if (mob.isDead() || busy(mob)) {
            return false;
        }
        MobControl.Area area = spec.ground() == AttackSpec.Shape.NONE || !(spec.forceGround() || marked.test(mob)) ? null
                : area(mob, target, spec);
        int t = tier.applyAsInt(mob);
        int grace = spec.grace() && target instanceof Player p ? settings.get().graceTicks(p.getPing()) : 0;
        Active a = new Active(mob, target,
                new AttackState(spec, scaledRecover(spec.recover(), t), scaledStagger(settings.get().staggerTicks(), t),
                        grace),
                area);
        active.put(mob.getUniqueId(), a);
        brokenOff.remove(mob.getUniqueId());
        if (spec.root() && mob instanceof Mob m && m.isAware()) {
            root(m);
            a.rooted = true;
        }
        cue(mob, spec.leave() ? Cue.LEAVE : Cue.DODGE);
        if (spec.magic()) {
            cue(mob, Cue.INTERRUPT);
        }
        if (spec.start() != null) {
            control.cast(mob, spec.start(), target);
        }
        if (area != null) {
            control.mark(area, spec.leave());
        }
        return true;
    }

    /** No more walking: its speed goes to nothing at once; it stops thinking a tick later (see {@link #tick}). */
    private static void root(Mob m) {
        var speed = m.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(ROOT) == null) {
            speed.addTransientModifier(new org.bukkit.attribute.AttributeModifier(ROOT, -1,
                    org.bukkit.attribute.AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
        stopPath.accept(m);
    }

    /** Drops the path a mob was following (the test server has no pathfinders). */
    static final java.util.function.Consumer<Mob> STOP_PATH = m -> m.getPathfinder().stopPathfinding();
    static java.util.function.Consumer<Mob> stopPath = STOP_PATH;

    private static void unroot(Mob m) {
        var speed = m.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        if (speed != null) {
            speed.removeModifier(ROOT);
        }
        m.setAware(true);
    }

    static final org.bukkit.NamespacedKey ROOT = java.util.Objects.requireNonNull(
            org.bukkit.NamespacedKey.fromString("trialrooms:attack_root"));

    private static MobControl.Area area(LivingEntity mob, Entity target, AttackSpec spec) {
        Location at = spec.ground() == AttackSpec.Shape.TARGET && target != null ? target.getLocation() : mob.getLocation();
        return new MobControl.Area(spec.ground(), at.getWorld(), at.getX(), at.getY(), at.getZ(), mob.getLocation().getYaw(),
                spec.radius(), spec.angle());
    }

    private void cue(LivingEntity mob, Cue cue) {
        String skill = settings.get().cues().get(cue);
        if (skill != null) {
            control.cast(mob, skill, null);
        }
    }

    /** One tick for every attack under way. */
    public void tick() {
        brokenOff.values().removeIf(m -> !m.isValid()); // (dead or gone)
        for (Active a : new ArrayList<>(active.values())) {
            if (a.mob.isDead() || !a.mob.isValid()) {
                end(a);
                continue;
            }
            AttackSpec spec = a.state.spec();
            if (a.rooted && a.settling > 0 && --a.settling == 0) {
                ((Mob) a.mob).setAware(false);
            }
            if (a.state.phase() == Phase.WINDUP && breaks(a.mob, spec)) {
                a.state.stagger();
                brokeOff(a);
                if (spec.interrupted() != null) {
                    control.cast(a.mob, spec.interrupted(), a.target);
                }
                continue;
            }
            Step step = a.state.tick(slow(a.mob));
            if (step == Step.STRIKE) {
                control.cast(a.mob, spec.strike(), a.target);
                if (a.state.phase() == Phase.OPEN) {
                    cue(a.mob, Cue.OPEN);
                }
            } else if (step == Step.OVER) {
                end(a);
                continue;
            }
            if (step == Step.STRIKE && a.state.phase() == Phase.OVER) {
                end(a);
                continue;
            }
            if (a.area != null && a.state.phase() == Phase.WINDUP && ++a.age % MARK_EVERY == 0) {
                control.mark(a.area, spec.leave());
            }
        }
    }

    /** Whether a status breaks this windup off: a silence a spell, a freeze or stun anything. */
    private boolean breaks(LivingEntity mob, AttackSpec spec) {
        CombatSettings s = settings.get();
        return s.staggerAuras().stream().anyMatch(aura -> control.hasAura(mob, aura))
                || spec.magic() && s.interruptAuras().stream().anyMatch(aura -> control.hasAura(mob, aura));
    }

    /** How many times longer a windup takes on this enemy now. */
    double slow(LivingEntity mob) {
        CombatSettings s = settings.get();
        double factor = 1;
        PotionEffect slowness = mob.getPotionEffect(PotionEffectType.SLOWNESS);
        if (slowness != null) {
            factor *= 1 + s.slownessStep() * (slowness.getAmplifier() + 1);
        }
        for (Map.Entry<String, Double> e : s.slowAuras().entrySet()) {
            if (control.hasAura(mob, e.getKey())) {
                factor *= e.getValue();
            }
        }
        return Math.min(factor, s.maxSlow());
    }

    private void brokeOff(Active a) {
        brokenOff.put(a.mob.getUniqueId(), a.mob);
        cue(a.mob, Cue.CLEAR);
        cue(a.mob, Cue.BREAK);
        cue(a.mob, Cue.OPEN);
    }

    private void end(Active a) {
        active.remove(a.mob.getUniqueId());
        if (a.rooted && !a.mob.isDead()) {
            unroot((Mob) a.mob); // (only a Mob is rooted)
        }
        if (!a.mob.isDead()) {
            cue(a.mob, Cue.CLEAR);
            String chain = a.state.spec().chain();
            if (chain != null && !a.state.broken() && a.state.phase() == Phase.OVER) {
                control.cast(a.mob, chain, a.target); // in the same tick: nothing else starts in between
            }
        }
    }

    /** Ends every attack (the plugin stops): enemies move again. */
    public void stop() {
        new ArrayList<>(active.values()).forEach(this::end);
        brokenOff.clear();
    }

    /** What share of a hit an enemy takes now (1 outside its attacks). */
    public double taken(Entity mob) {
        Active a = active.get(mob.getUniqueId());
        return a == null ? 1 : a.state.taken(settings.get().openBonus(control.level(a.mob)));
    }

    /** A hit on an enemy that can't be hurt in this windup lands nothing (before anything sets off on-hit effects). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStruck(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.KILL && taken(event.getEntity()) <= 0) {
            event.setCancelled(true);
        }
    }

    /** Its guard or its opening, after MythicLib has set the hit's damage (HIGHEST, its listener is older). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        double f = taken(event.getEntity());
        if (f != 1 && event.getCause() != EntityDamageEvent.DamageCause.KILL) {
            event.setDamage(event.getDamage() * f);
        }
    }

    /** What landed in a windup counts against the enemy's poise. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurtDone(EntityDamageEvent event) {
        Active a = active.get(event.getEntity().getUniqueId());
        if (a != null && a.state.hurt(event.getFinalDamage(), maxHealth(a.mob))) {
            brokeOff(a);
            boolean dies = a.mob.getHealth() - event.getFinalDamage() <= 0;
            if (a.state.spec().interrupted() != null && !dies) { // (what it does when broken off, by a stagger too)
                control.cast(a.mob, a.state.spec().interrupted(), a.target);
            }
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        Active a = active.get(event.getEntity().getUniqueId());
        if (a != null) {
            end(a);
        }
    }

    private static double maxHealth(LivingEntity mob) {
        var max = mob.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        return max == null ? 0 : max.getValue();
    }

    /** Attacks under way, for staff tools. */
    public List<String> describe() {
        List<String> out = new ArrayList<>();
        active.values().forEach(a -> out.add(a.mob.getName() + ": " + a.state.spec().id() + " " + a.state.phase()));
        return out;
    }
}
