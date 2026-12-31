package net.tfminecraft.trialrooms.dungeon.run;

import net.tfminecraft.trialrooms.Texts;

/** The weekly affixes: one modifier on Hard, two on Nightmare, the same for everyone each week. */
public enum WeeklyAffix {
    /** Ordinary enemies have more health. */
    FORTIFIED,
    /** Bosses have more health and hit harder. */
    TYRANNICAL,
    /** Every enemy bursts soon after it dies. */
    VOLATILE,
    /** Wounded enemies hit harder. */
    RAGING,
    /** Each death makes the enemies nearby stronger. */
    BOLSTERING;

    public String title() {
        return Texts.word("weekly." + name().toLowerCase(java.util.Locale.ROOT) + ".title");
    }

    public String hint() {
        return Texts.word("weekly." + name().toLowerCase(java.util.Locale.ROOT) + ".hint");
    }
}
