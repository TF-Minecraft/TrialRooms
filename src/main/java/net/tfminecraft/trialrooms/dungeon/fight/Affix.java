package net.tfminecraft.trialrooms.dungeon.fight;

import net.tfminecraft.trialrooms.Texts;

/** What makes an elite different, each with something players can do about it. */
public enum Affix {
    /** Takes far less damage while any other enemy of its wave stands: kill the pack first. */
    SHIELDED,
    /** Bursts a few seconds after it dies: step away from its remains. */
    VOLATILE,
    /** Every few seconds, nearby allies hit harder for a while: kill it first or spread the pack. */
    RALLYING;

    /** The word in front of the elite's name. */
    public String title() {
        return Texts.word("elite." + name().toLowerCase(java.util.Locale.ROOT) + ".title");
    }

    /** What players are told about it when the elite appears. */
    public String hint() {
        return Texts.word("elite." + name().toLowerCase(java.util.Locale.ROOT) + ".hint");
    }
}
