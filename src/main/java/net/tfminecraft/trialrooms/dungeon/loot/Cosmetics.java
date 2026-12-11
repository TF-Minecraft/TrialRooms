package net.tfminecraft.trialrooms.dungeon.loot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.bukkit.configuration.ConfigurationSection;

/**
 * Cosmetic rewards that leave dungeons: trophies (placeable furniture, from the boss: a first-win one,
 * then rare ones by chance) and wardrobe skins (ArmourShop looks for normal gear, unlocked at the
 * vault). Both roll only on runs that still roll items this week, and are set per dungeon and
 * difficulty (trophies also per boss).
 *
 * @param unlockCommand the console command that unlocks a skin, with {player} and {permission}
 * @param trophies      the trophies bosses may drop
 * @param skins         the skins vaults may unlock
 */
public record Cosmetics(String unlockCommand, List<Trophy> trophies, List<Skin> skins) {

    /**
     * A trophy: an item (a TLibs path, ItemsAdder furniture) named for the feat.
     *
     * @param recipe     the dungeon it drops in, or blank for every dungeon
     * @param difficulty the difficulty it drops on, or blank for a dungeon without difficulties
     * @param boss       the kit boss it drops from, or blank for whichever boss the run fought
     * @param first      given once, on the character's first win over that boss there (chance unused)
     * @param guarantee  bad-luck protection: certain on this many kills without it (0 for none)
     */
    public record Trophy(String recipe, String difficulty, String boss, double chance, String item, String name,
            boolean first, int guarantee) {
        public Trophy {
            check(chance, recipe.isEmpty() ? boss : recipe);
            if (guarantee < 0 || (first && guarantee > 0)) {
                throw new IllegalArgumentException(item + ": a guarantee of 0 or more, and none on a first-win trophy");
            }
        }

        /** A trophy that drops by chance alone. */
        public Trophy(String recipe, String difficulty, String boss, double chance, String item, String name) {
            this(recipe, difficulty, boss, chance, item, name, false, 0);
        }
    }

    /**
     * A wardrobe skin: the ArmourShop permission that opens its set.
     *
     * @param difficulty the difficulty it unlocks on, or blank for a dungeon without difficulties
     */
    public record Skin(String recipe, String difficulty, double chance, String permission, String name) {
        public Skin {
            check(chance, recipe);
        }
    }

    private static void check(double chance, String recipe) {
        if (!(chance >= 0 && chance <= 1)) {
            throw new IllegalArgumentException(recipe + ": a chance between 0 and 1");
        }
    }

    public Cosmetics {
        trophies = List.copyOf(trophies);
        skins = List.copyOf(skins);
        if (!skins.isEmpty() && (!unlockCommand.contains("{player}") || !unlockCommand.contains("{permission}"))) {
            throw new IllegalArgumentException("unlock-command needs {player} and {permission}");
        }
    }

    /** Runs a command on the server console (how a skin unlock grants its permission); false when it failed. */
    public static boolean runOnConsole(String command) {
        return org.bukkit.Bukkit.dispatchCommand(org.bukkit.Bukkit.getConsoleSender(), command);
    }

    /**
     * The trophies a boss may drop in a dungeon at a difficulty: those set for that dungeon (or every
     * dungeon) and for that boss (or any boss). A null boss matches every entry.
     */
    public List<Trophy> trophies(String recipe, String difficulty, String boss) {
        return trophies.stream().filter(t -> (t.recipe().isEmpty() || t.recipe().equals(recipe))
                && t.difficulty().equals(difficulty)
                && (boss == null || t.boss().isEmpty() || t.boss().equals(boss))).toList();
    }

    /** The skins of a dungeon at a difficulty (blank for none). */
    public List<Skin> skins(String recipe, String difficulty) {
        return skins.stream().filter(s -> s.recipe().equals(recipe) && s.difficulty().equals(difficulty)).toList();
    }

    /** Reads loot.yml's cosmetics section; null (with a problem) when it is wrong, null alone when there is none. */
    public static Cosmetics load(ConfigurationSection y, List<String> problems) {
        ConfigurationSection s = y.getConfigurationSection("cosmetics");
        if (s == null) {
            return null;
        }
        try {
            List<Trophy> trophies = new ArrayList<>();
            for (Map<?, ?> m : s.getMapList("trophies")) {
                String recipe = optional(m, "recipe");
                String boss = optional(m, "boss");
                if (recipe.isEmpty() && boss.isEmpty()) {
                    throw new IllegalArgumentException("a trophy without recipe or boss");
                }
                boolean first = Boolean.TRUE.equals(m.get("first"));
                Object g = m.get("guarantee");
                if (g != null && !(g instanceof Number)) {
                    throw new IllegalArgumentException(text(m, "item") + ": a guarantee that is a number");
                }
                int guarantee = g == null ? 0 : ((Number) g).intValue();
                trophies.add(new Trophy(recipe, optional(m, "difficulty"), boss, first ? 1 : number(m, "chance"),
                        text(m, "item"), text(m, "name"), first, guarantee));
            }
            List<Skin> skins = new ArrayList<>();
            for (Map<?, ?> m : s.getMapList("skins")) {
                skins.add(new Skin(text(m, "recipe"), optional(m, "difficulty"), number(m, "chance"),
                        text(m, "permission"), text(m, "name")));
            }
            return new Cosmetics(s.getString("unlock-command", ""), trophies, skins);
        } catch (RuntimeException e) {
            problems.add("loot.yml cosmetics: " + e.getMessage() + ", so runs give no trophies or skins");
            return null;
        }
    }

    private static String text(Map<?, ?> m, String key) {
        if (!(m.get(key) instanceof String v) || v.isBlank()) {
            throw new IllegalArgumentException("an entry without " + key);
        }
        return v.trim();
    }

    private static String optional(Map<?, ?> m, String key) {
        return m.get(key) instanceof String v ? v.trim() : "";
    }

    private static double number(Map<?, ?> m, String key) {
        if (!(m.get(key) instanceof Number v)) {
            throw new IllegalArgumentException((m.get("recipe") != null ? m.get("recipe") : m.get("boss")) + ": no " + key);
        }
        return v.doubleValue();
    }
}
