package net.tfminecraft.trialrooms.dungeon.run;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.bukkit.configuration.ConfigurationSection;

import net.tfminecraft.trialrooms.dungeon.loot.MmoLootForge;

/**
 * Server-wide dungeon run settings from {@code dungeons/settings.yml}.
 *
 * @param maxRuns            most runs at once; gates refuse more
 * @param countdownSeconds   seconds between entering a fight room and its doors sealing (parties)
 * @param bossCountdownSeconds seconds before a boss fight once everyone is inside
 * @param bleedOutSeconds    seconds a downed player waits for a revive
 * @param reviveSeconds      seconds an ally crouches beside a downed player to revive them
 * @param reviveRadius       blocks within which crouching revives
 * @param gateRadius         blocks around a gate within which party members join the run
 * @param graceSeconds       seconds a disconnected member keeps their place
 * @param finishSeconds      seconds after a run ends before everyone still inside is sent back
 * @param blockedCommands    command names players can't use inside the dungeon world
 * @param holdSeconds        seconds a freed dungeon is held for the next party in line
 * @param harmfulAuras       MythicMobs auras that harm (statuses): players never put them on allies here
 * @param helpfulAuras       MythicMobs auras that help (buffs): players never put them on mobs here
 * @param selfReviveSeconds  seconds a downed player with nobody to revive them crouches to get up (once per fight)
 * @param aloneBleedOutSeconds seconds such a player waits once their own revive is spent
 * @param hintSeconds        seconds a party gets nowhere (no new room, no fight) before a hint names the way on;
 *                           the next hint waits twice as long
 * @param lobbySeconds       seconds the entrance room stays shut while the party gets ready (opens sooner once
 *                           everyone is ready); 0 = no lobby
 * @param maxHealth          the most max health the server allows a mob (spigot.yml attribute maxHealth.max):
 *                           health scaled past it is made up as damage reduction
 * @param open               whether players can enter through the gates; closed, runs under way go on and lockers,
 *                           refunds and staff runs keep working
 * @param minLevel           minimum RPG level required to enter through a dungeon gate (0 = no level check)
 * @param blockedClasses     unclassed/base class names blocked from entering through a dungeon gate
 */
public record RunSettings(int maxRuns, int countdownSeconds, int bossCountdownSeconds, int bleedOutSeconds,
        int reviveSeconds, double reviveRadius, double gateRadius, int graceSeconds, int finishSeconds,
        List<String> blockedCommands, int holdSeconds, Set<String> harmfulAuras, Set<String> helpfulAuras,
        int selfReviveSeconds, int aloneBleedOutSeconds, int hintSeconds, int lobbySeconds, double maxHealth,
        boolean open, int minLevel, Set<String> blockedClasses) {

    /** The server's usual limit (spigot.yml on Main and Dev). */
    static final double DEFAULT_MAX_HEALTH = 2048;
    static final int DEFAULT_MIN_LEVEL = 2;
    static final List<String> DEFAULT_BLOCKED_CLASSES = List.of("Default", "Human", "Test", "Warrior", "Archer",
            "Mage", "Bard", "Guardian", "Paladin");

    public RunSettings(int maxRuns, int countdownSeconds, int bossCountdownSeconds, int bleedOutSeconds,
            int reviveSeconds, double reviveRadius, double gateRadius, int graceSeconds, int finishSeconds,
            List<String> blockedCommands, int holdSeconds, Set<String> harmfulAuras, Set<String> helpfulAuras,
            int selfReviveSeconds, int aloneBleedOutSeconds, int hintSeconds, int lobbySeconds, double maxHealth,
            boolean open) {
        this(maxRuns, countdownSeconds, bossCountdownSeconds, bleedOutSeconds, reviveSeconds, reviveRadius, gateRadius,
                graceSeconds, finishSeconds, blockedCommands, holdSeconds, harmfulAuras, helpfulAuras, selfReviveSeconds,
                aloneBleedOutSeconds, hintSeconds, lobbySeconds, maxHealth, open, DEFAULT_MIN_LEVEL,
                Set.copyOf(DEFAULT_BLOCKED_CLASSES));
    }

    public RunSettings(int maxRuns, int countdownSeconds, int bossCountdownSeconds, int bleedOutSeconds,
            int reviveSeconds, double reviveRadius, double gateRadius, int graceSeconds, int finishSeconds,
            List<String> blockedCommands, int holdSeconds, Set<String> harmfulAuras, Set<String> helpfulAuras,
            int selfReviveSeconds, int aloneBleedOutSeconds, int hintSeconds, int lobbySeconds) {
        this(maxRuns, countdownSeconds, bossCountdownSeconds, bleedOutSeconds, reviveSeconds, reviveRadius, gateRadius,
                graceSeconds, finishSeconds, blockedCommands, holdSeconds, harmfulAuras, helpfulAuras, selfReviveSeconds,
                aloneBleedOutSeconds, hintSeconds, lobbySeconds, DEFAULT_MAX_HEALTH, true);
    }

    static final List<String> DEFAULT_BLOCKED = List.of("home", "homes", "sethome", "spawn", "warp", "tpa",
            "tpahere", "tpaccept", "back", "rtp");
    static final List<String> DEFAULT_HARMFUL = List.of("Slowed", "Weakened", "Wounded", "Silenced", "Silence_Struck",
            "Burnt", "Frozen", "Stun_Aura", "Vine_Wave_Stun", "TFMC_Guard_Vibrative_Strike_STUN", "Sanguine_Chain_Lock",
            "Glacial_Quills_Stack");
    static final List<String> DEFAULT_HELPFUL = List.of("guardian_angel", "Rhapsody_aura", "Angelic_Serenade_aura",
            "TFMC_Guard_Restoration", "Guardian_Angel_Ward",
            "TFMC_Guard_Shield_Wall_Ward");

    /** The lobby when settings.yml does not say: two minutes at most. */
    static final int DEFAULT_LOBBY = 120;

    /** Settings without a lobby. */
    public RunSettings(int maxRuns, int countdownSeconds, int bossCountdownSeconds, int bleedOutSeconds,
            int reviveSeconds, double reviveRadius, double gateRadius, int graceSeconds, int finishSeconds,
            List<String> blockedCommands, int holdSeconds, Set<String> harmfulAuras, Set<String> helpfulAuras,
            int selfReviveSeconds, int aloneBleedOutSeconds, int hintSeconds) {
        this(maxRuns, countdownSeconds, bossCountdownSeconds, bleedOutSeconds, reviveSeconds, reviveRadius, gateRadius,
                graceSeconds, finishSeconds, blockedCommands, holdSeconds, harmfulAuras, helpfulAuras, selfReviveSeconds,
                aloneBleedOutSeconds, hintSeconds, 0);
    }

    public RunSettings {
        blockedCommands = blockedCommands.stream().map(s -> s.toLowerCase(Locale.ROOT)).toList();
        harmfulAuras = lower(harmfulAuras);
        helpfulAuras = lower(helpfulAuras);
        blockedClasses = lower(blockedClasses);
    }

    private static Set<String> lower(Set<String> names) {
        return names.stream().map(s -> s.toLowerCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    /** Built-in settings (no lobby and open: a settings.yml turns the lobby on, and is closed until it says open). */
    public static RunSettings defaults() {
        return new RunSettings(4, 4, 5, 30, 3, 2.5, 8, 300, 60, DEFAULT_BLOCKED, 60, Set.copyOf(DEFAULT_HARMFUL),
                Set.copyOf(DEFAULT_HELPFUL), 5, 10, 60);
    }

    public static RunSettings from(ConfigurationSection s) {
        RunSettings d = defaults();
        List<String> blocked = s.isList("blocked-commands") ? s.getStringList("blocked-commands") : d.blockedCommands();
        List<String> harmful = s.isList("harmful-auras") ? s.getStringList("harmful-auras") : DEFAULT_HARMFUL;
        List<String> helpful = s.isList("helpful-auras") ? s.getStringList("helpful-auras") : DEFAULT_HELPFUL;
        List<String> blockedCls = s.isList("blocked-classes") ? s.getStringList("blocked-classes") : DEFAULT_BLOCKED_CLASSES;
        return new RunSettings(Math.max(1, s.getInt("max-runs", d.maxRuns())),
                Math.max(0, s.getInt("countdown-seconds", d.countdownSeconds())),
                Math.max(0, s.getInt("boss-countdown-seconds", d.bossCountdownSeconds())),
                Math.max(1, s.getInt("bleed-out-seconds", d.bleedOutSeconds())),
                Math.max(1, s.getInt("revive-seconds", d.reviveSeconds())),
                Math.max(1, s.getDouble("revive-radius", d.reviveRadius())),
                Math.max(1, s.getDouble("gate-radius", d.gateRadius())),
                Math.max(0, s.getInt("disconnect-grace-seconds", d.graceSeconds())),
                Math.max(5, s.getInt("finish-seconds", d.finishSeconds())), blocked,
                Math.max(10, s.getInt("queue-hold-seconds", d.holdSeconds())), Set.copyOf(harmful), Set.copyOf(helpful),
                Math.max(1, s.getInt("self-revive-seconds", d.selfReviveSeconds())),
                Math.max(1, s.getInt("alone-bleed-out-seconds", d.aloneBleedOutSeconds())),
                Math.max(10, s.getInt("hint-seconds", d.hintSeconds())), lobby(s.getInt("lobby-seconds", DEFAULT_LOBBY)),
                Math.max(1, s.getDouble("max-health", DEFAULT_MAX_HEALTH)), s.getBoolean("open", false),
                Math.max(0, s.getInt("min-level", DEFAULT_MIN_LEVEL)), Set.copyOf(blockedCls));
    }

    /** Whether a raw class name (possibly coloured, null, or blank) is blocked from entering gates. */
    public boolean classBlocked(String rawClass) {
        String clean = MmoLootForge.cleanClass(rawClass);
        return clean == null || blockedClasses.contains(clean.toLowerCase(Locale.ROOT));
    }

    /** 0 or less: no lobby; otherwise at least 10 seconds. */
    static int lobby(int seconds) {
        return seconds <= 0 ? 0 : Math.max(10, seconds);
    }

    /** Whether a typed command line ("/home x") starts with a blocked command, with or without a namespace. */
    public boolean blocks(String commandLine) {
        String first = commandLine.startsWith("/") ? commandLine.substring(1) : commandLine;
        int space = first.indexOf(' ');
        String name = (space < 0 ? first : first.substring(0, space)).toLowerCase(Locale.ROOT);
        int colon = name.indexOf(':');
        return blockedCommands.contains(colon < 0 ? name : name.substring(colon + 1));
    }
}
