package net.tfminecraft.trialrooms.dungeon.run;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Dungeon leaderboards: the fastest won runs, one board for each dungeon and difficulty (any party
 * size), all-time and for this week, and each named party's best time. A party may hold several
 * places. Only ranked gate runs count (staff starts choose their layout). Kept in records.yml.
 * Boards from before (one per party size) are merged into their dungeon's board as they load.
 */
public final class Records {

    /** How many clears each board keeps. */
    public static final int KEEP = 10;

    /**
     * A won run.
     *
     * @param millis how long it took, from the doors opening to the vault
     * @param names  who played it
     * @param at     when it was won
     * @param party  the party's name ("" for none)
     */
    public record Clear(long millis, List<String> names, long at, String party) {
        public Clear {
            names = List.copyOf(names);
            party = party == null ? "" : party;
        }

        public Clear(long millis, List<String> names, long at) {
            this(millis, names, at, "");
        }
    }

    /** Where a won run landed: its all-time and weekly places (0 = off the board), and the party's best before it (-1 = none). */
    public record Placed(int place, int weekPlace, long partyBest) {
    }

    private final File file;
    private final Logger log;
    private final boolean saveBlocked;
    /** Board key (recipe/difficulty) to its clears, fastest first. */
    private final Map<String, List<Clear>> boards = new TreeMap<>();
    private final Map<String, List<Clear>> weekly = new TreeMap<>();
    private String week = "";
    /** Board key to each party's best time, by the party's name in lower case. */
    private final Map<String, Map<String, Long>> bests = new TreeMap<>();
    /** Each leader's last party name, by their uuid. */
    private final Map<String, String> lastNames = new TreeMap<>();
    /** Each character's dungeon totals, by character id. */
    private final Map<String, Lifetime> lifetimes = new TreeMap<>();

    /** A character's dungeon totals over every run they played. */
    public record Lifetime(long runs, long wins, long kills, long dealt, long taken, long downs, long revives) {

        public static final Lifetime NONE = new Lifetime(0, 0, 0, 0, 0, 0, 0);

        Lifetime plus(Lifetime o) {
            return new Lifetime(runs + o.runs, wins + o.wins, kills + o.kills, dealt + o.dealt, taken + o.taken,
                    downs + o.downs, revives + o.revives);
        }

        String line() {
            return runs + "," + wins + "," + kills + "," + dealt + "," + taken + "," + downs + "," + revives;
        }

        static Lifetime parse(String line) {
            String[] v = line.split(",");
            if (v.length != 7) {
                throw new NumberFormatException(line);
            }
            return new Lifetime(Long.parseLong(v[0]), Long.parseLong(v[1]), Long.parseLong(v[2]), Long.parseLong(v[3]),
                    Long.parseLong(v[4]), Long.parseLong(v[5]), Long.parseLong(v[6]));
        }
    }

    public Records(File file, Logger log) {
        this.file = file;
        this.log = log;
        YamlConfiguration all = new YamlConfiguration();
        if (file.isFile()) {
            try {
                all.load(file);
            } catch (IOException | org.bukkit.configuration.InvalidConfigurationException e) {
                // kept aside, so the next save can't wipe the boards
                try {
                    Files.copy(file.toPath(), file.toPath().resolveSibling(file.getName() + ".broken"),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException copy) {
                    log.severe("[dungeons] could not keep the broken records.yml aside: " + copy.getMessage());
                }
                log.severe("[dungeons] records.yml could not be read (kept as records.yml.broken): " + e.getMessage());
            }
        }
        boolean merged = load(all.getConfigurationSection("boards"), boards);
        week = all.getString("weekly.week", "");
        merged |= load(all.getConfigurationSection("weekly.boards"), weekly);
        boolean blocked = false;
        if (merged) {
            // boards kept per party size are merged and trimmed to ten: the old file is kept as it was
            Path before = file.toPath().resolveSibling(file.getName() + ".before-merge");
            if (!Files.isRegularFile(before)) {
                Path tmp = file.toPath().resolveSibling(file.getName() + ".before-merge.tmp");
                try {
                    Files.copy(file.toPath(), tmp, StandardCopyOption.REPLACE_EXISTING);
                    Files.move(tmp, before, StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    blocked = true;
                    log.severe("[dungeons] records.yml was not copied before merging its boards (saving paused): " + e);
                }
            }
        }
        this.saveBlocked = blocked;
        ConfigurationSection names = all.getConfigurationSection("last-names");
        for (String id : names == null ? java.util.Set.<String>of() : names.getKeys(false)) {
            lastNames.put(id, names.getString(id));
        }
        ConfigurationSection b = all.getConfigurationSection("bests");
        for (String key : b == null ? java.util.Set.<String>of() : b.getKeys(false)) {
            Map<String, Long> times = new TreeMap<>();
            for (String line : b.getStringList(key)) {
                int at = line.lastIndexOf('=');
                try {
                    times.put(line.substring(0, Math.max(0, at)), Long.parseLong(line.substring(at + 1)));
                } catch (NumberFormatException e) {
                    log.warning("[dungeons] skipped a broken party best in records.yml: " + line);
                }
            }
            bests.put(key, times);
        }
        for (String line : all.getStringList("lifetime")) {
            int at = line.lastIndexOf('=');
            try {
                lifetimes.put(line.substring(0, Math.max(0, at)), Lifetime.parse(line.substring(at + 1)));
            } catch (NumberFormatException e) {
                log.warning("[dungeons] skipped broken dungeon totals in records.yml: " + line);
            }
        }
    }

    /** A character's dungeon totals (zeros before their first run). */
    public Lifetime lifetime(String character) {
        return lifetimes.getOrDefault(character, Lifetime.NONE);
    }

    /** Adds a finished run to each of its characters' totals, and saves once. */
    public void addLifetimes(Map<String, Lifetime> runs) {
        runs.forEach((character, run) -> lifetimes.merge(character, run, Lifetime::plus));
        save();
    }

    /** Reads boards into {@code into}; true when some were kept per party size (the old way). */
    private boolean load(ConfigurationSection y, Map<String, List<Clear>> into) {
        boolean old = false;
        if (y == null) {
            return false;
        }
        for (String key : y.getKeys(false)) {
            boolean sized = key.matches("[^/]+/[^/]+/\\d{1,3}");
            old |= sized;
            String board = sized ? key.substring(0, key.lastIndexOf('/')) : key;
            if (!board.matches("[^/]+/[^/]+")) {
                log.warning("[dungeons] skipped a board with a broken name in records.yml: " + key);
                continue;
            }
            List<Clear> list = into.computeIfAbsent(board, k -> new ArrayList<>());
            for (Map<?, ?> m : y.getMapList(key)) {
                if (m.get("millis") instanceof Number ms && m.get("names") instanceof List<?> names
                        && m.get("at") instanceof Number at) {
                    list.add(new Clear(ms.longValue(), names.stream().map(String::valueOf).toList(), at.longValue(),
                            m.get("party") instanceof String party ? party : ""));
                } else {
                    log.warning("[dungeons] skipped a broken record in records.yml: " + m);
                }
            }
            list.sort(Comparator.comparingLong(Clear::millis));
            while (list.size() > KEEP) {
                list.removeLast();
            }
        }
        return old;
    }

    static String key(String recipe, String difficulty) {
        return recipe + "/" + (difficulty == null ? "-" : difficulty);
    }

    /**
     * Adds a won run to its boards (all-time and the given week's: a new week starts its boards
     * afresh) and to its party's best.
     */
    public Placed add(String recipe, String difficulty, Clear clear, String thisWeek) {
        String key = key(recipe, difficulty);
        if (!thisWeek.equals(week)) {
            week = thisWeek;
            weekly.clear();
        }
        int place = place(boards.computeIfAbsent(key, k -> new ArrayList<>()), clear);
        int weekPlace = place(weekly.computeIfAbsent(key, k -> new ArrayList<>()), clear);
        long before = partyBest(recipe, difficulty, clear.party());
        if (!clear.party().isBlank() && (before < 0 || clear.millis() < before)) {
            bests.computeIfAbsent(key, k -> new TreeMap<>()).put(clear.party().toLowerCase(java.util.Locale.ROOT),
                    clear.millis());
        }
        save();
        return new Placed(place, weekPlace, before);
    }

    /** Puts a clear on a board; its place (1 = fastest), or 0 when it is not fast enough to stay. */
    private static int place(List<Clear> board, Clear clear) {
        int place = 0;
        while (place < board.size() && board.get(place).millis() <= clear.millis()) {
            place++;
        }
        if (place >= KEEP) {
            return 0;
        }
        board.add(place, clear);
        if (board.size() > KEEP) {
            board.removeLast();
        }
        return place + 1;
    }

    /** A board's clears, fastest first. */
    public List<Clear> top(String recipe, String difficulty) {
        return List.copyOf(boards.getOrDefault(key(recipe, difficulty), List.of()));
    }

    /** This week's board, fastest first (empty once another week has begun). */
    public List<Clear> week(String recipe, String difficulty, String thisWeek) {
        return thisWeek.equals(week) ? List.copyOf(weekly.getOrDefault(key(recipe, difficulty), List.of())) : List.of();
    }

    /** The record: the fastest clear at a dungeon's difficulty, or null. */
    public Clear best(String recipe, String difficulty) {
        List<Clear> board = boards.getOrDefault(key(recipe, difficulty), List.of());
        return board.isEmpty() ? null : board.getFirst();
    }

    /** A named party's best time at a dungeon's difficulty, or -1. */
    public long partyBest(String recipe, String difficulty, String party) {
        if (party == null || party.isBlank()) {
            return -1;
        }
        return bests.getOrDefault(key(recipe, difficulty), Map.of()).getOrDefault(party.toLowerCase(java.util.Locale.ROOT), -1L);
    }

    /** A leader's last party name, or null. */
    public String lastName(java.util.UUID leader) {
        return lastNames.get(leader.toString());
    }

    /** Keeps a leader's party name for next time. */
    public void lastName(java.util.UUID leader, String name) {
        lastNames.put(leader.toString(), name);
        save();
    }

    /** A time as m:ss. */
    public static String time(long millis) {
        long s = millis / 1000;
        return s / 60 + ":" + String.format("%02d", s % 60);
    }

    private void save() {
        if (saveBlocked) {
            return;
        }
        YamlConfiguration y = new YamlConfiguration();
        put(y, "boards.", boards);
        y.set("weekly.week", week);
        put(y, "weekly.boards.", weekly);
        lastNames.forEach((id, name) -> y.set("last-names." + id, name));
        bests.forEach((key, times) -> y.set("bests." + key,
                times.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).toList()));
        y.set("lifetime", lifetimes.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue().line()).toList());
        try {
            Files.createDirectories(file.getParentFile().toPath());
            Path tmp = file.toPath().resolveSibling(file.getName() + ".tmp");
            Files.writeString(tmp, y.saveToString(), StandardCharsets.UTF_8);
            Files.move(tmp, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.severe("[dungeons] could not save records.yml: " + e.getMessage());
        }
    }

    private static void put(YamlConfiguration y, String prefix, Map<String, List<Clear>> boards) {
        for (Map.Entry<String, List<Clear>> e : boards.entrySet()) {
            List<Map<String, Object>> list = new ArrayList<>();
            for (Clear c : e.getValue()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("millis", c.millis());
                m.put("names", c.names());
                m.put("at", c.at());
                if (!c.party().isBlank()) {
                    m.put("party", c.party());
                }
                list.add(m);
            }
            y.set(prefix + e.getKey(), list);
        }
    }
}
