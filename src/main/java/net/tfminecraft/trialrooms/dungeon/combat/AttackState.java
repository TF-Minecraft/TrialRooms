package net.tfminecraft.trialrooms.dungeon.combat;

/**
 * Where one attack is: winding up, standing open after the strike, or over. Plain Java; it counts
 * ticks as it is told to.
 */
public final class AttackState {

    /** Where it is. */
    public enum Phase {
        WINDUP, OPEN, OVER
    }

    /** What a tick brought. */
    public enum Step {
        NOTHING, STRIKE, OVER
    }

    private final AttackSpec spec;
    private final int recover;
    private final int staggerTicks;
    private int grace;
    private Phase phase = Phase.WINDUP;
    private double wound;
    private int openLeft;
    private double poiseTaken;
    private boolean broken;

    /** @param staggerTicks how much longer a broken-off attack leaves the enemy open */
    public AttackState(AttackSpec spec, int staggerTicks) {
        this(spec, spec.recover(), staggerTicks);
    }

    /** @param recover open ticks after a landed strike (may be scaled by difficulty tier) */
    public AttackState(AttackSpec spec, int recover, int staggerTicks) {
        this(spec, recover, staggerTicks, 0);
    }

    /** @param grace ticks the finished windup is held before it strikes (its target's slow connection) */
    public AttackState(AttackSpec spec, int recover, int staggerTicks, int grace) {
        this.spec = spec;
        this.grace = grace;
        this.recover = recover;
        this.staggerTicks = staggerTicks;
    }

    public AttackSpec spec() {
        return spec;
    }

    public Phase phase() {
        return phase;
    }

    /** Whether it was broken off (staggered or interrupted) rather than landed. */
    public boolean broken() {
        return broken;
    }

    /**
     * One tick. {@code slow} is how many times longer the windup takes now (1: as written); the
     * recovery always runs at its own pace.
     */
    public Step tick(double slow) {
        switch (phase) {
            case WINDUP -> {
                wound += 1 / Math.max(1, slow);
                if (wound >= spec.windup() - 1e-9 && grace-- <= 0) {
                    phase = recover > 0 ? Phase.OPEN : Phase.OVER;
                    openLeft = recover;
                    return Step.STRIKE;
                }
                return Step.NOTHING;
            }
            case OPEN -> {
                if (--openLeft <= 0) {
                    phase = Phase.OVER;
                    return Step.OVER;
                }
                return Step.NOTHING;
            }
            default -> {
                return Step.NOTHING;
            }
        }
    }

    /** Damage while winding up; true when it breaks the attack off (a stagger). */
    public boolean hurt(double damage, double maxHealth) {
        if (phase != Phase.WINDUP || !spec.staggers() || !(maxHealth > 0)) {
            return false;
        }
        poiseTaken += damage;
        if (poiseTaken < spec.poise() * maxHealth) {
            return false;
        }
        breakOff();
        return true;
    }

    /** A status that breaks it off (a silence on a spell, a freeze or stun on anything); true when it was winding up. */
    public boolean stagger() {
        if (phase != Phase.WINDUP) {
            return false;
        }
        breakOff();
        return true;
    }

    private void breakOff() {
        broken = true;
        phase = Phase.OPEN;
        openLeft = recover + staggerTicks;
    }

    /** What share of a hit the enemy takes now: its guard while winding up, more while open. */
    public double taken(double openBonus) {
        return switch (phase) {
            case WINDUP -> spec.guard();
            case OPEN -> 1 + openBonus;
            default -> 1;
        };
    }
}
