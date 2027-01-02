package net.tfminecraft.trialrooms.dungeon.locker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One character's dungeon locker: the dungeon items it owns, its saved loadouts, and, while a
 * loadout is worn, the character's own items that loadout stood in for.
 *
 * <p>The locker is the only owner of dungeon items. A worn loadout puts copies in the player's
 * inventory; when it comes off, those copies are taken back (their changes kept) and anything
 * else carrying a dungeon item's id is thrown away. So a copy that strays (dropped, lost, carried
 * off) can never outlive the wear, and an item that goes missing while worn is still in the locker.
 *
 * <p>Item data is opaque bytes (the server's own item format), so the locker is plain Java.
 */
public final class Locker {

    /** Saved loadouts per character. */
    public static final int LOADOUTS = 3;

    /**
     * Inventory slots a loadout can fill, by the server's player inventory numbering: hotbar 0-8,
     * boots 36, leggings 37, chestplate 38, helmet 39, off hand 40, and the accessory slots that
     * MMOInventory keeps in the grid: ring 9, amulet 10, artifacts 11 and 12.
     */
    public static final List<Integer> SLOTS = List.of(39, 38, 37, 36, 40, 9, 10, 11, 12, 0, 1, 2, 3, 4, 5, 6, 7, 8);

    private final Map<String, byte[]> items = new LinkedHashMap<>();
    private final List<Map<Integer, String>> loadouts = new ArrayList<>();
    private int worn = -1;
    private long wornAt = -1;
    private final Map<Integer, String> wornSlots = new LinkedHashMap<>();
    private final Map<Integer, byte[]> displaced = new LinkedHashMap<>();
    /** Own items that found no room when a loadout came off: handed over later. */
    private final List<byte[]> owed = new ArrayList<>();
    private long revision;
    /** Set by the store when this locker came from its backup file (one save behind). */
    boolean fromBackup;
    /** Dungeon marks: earned by runs, spent on items of the player's choice. */
    private int marks;
    /** Bad-luck protection: added to the next chance roll; back to 0 on a win. */
    private double pity;
    /** The week the counters below belong to (an ISO week, 2026-W47). */
    private String week = "";
    /** Runs this week that rolled items, by dungeon recipe. */
    private final Map<String, Integer> weekRuns = new LinkedHashMap<>();
    private int weekMarks;
    /** The run last rewarded from, and whether it counts this week (it rolls items). */
    private String lastRun = "";
    private boolean lastRunRewarded;
    /** The difficulties this character has won, by dungeon recipe. */
    private final Map<String, java.util.Set<String>> cleared = new LinkedHashMap<>();
    /** The first-win trophies this character has had, by trophy item (each comes once). */
    private final java.util.Set<String> firstTrophies = new java.util.LinkedHashSet<>();
    /** Boss kills since a trophy with a guarantee last dropped, by trophy item (its bad-luck count). */
    private final Map<String, Integer> trophyMisses = new LinkedHashMap<>();
    /** Dungeon supplies owned, by supply id (none in a run: what a run took comes back after it). */
    private final Map<String, Integer> supplies = new LinkedHashMap<>();
    /** How many of each owned supply go into the pouch for the next run. */
    private final Map<String, Integer> packed = new LinkedHashMap<>();
    /** Supplies handed out for a run that is not over yet (still counted as owned until they come back). */
    private final Map<String, Integer> out = new LinkedHashMap<>();
    /** Where a dead character's own items are on their way to: "death transfer owner character", or empty. */
    private String bequest = "";
    /** The transfers of own items this character has inherited (each hands over once). */
    private final java.util.Set<String> inherited = new java.util.LinkedHashSet<>();

    public Locker() {
        for (int i = 0; i < LOADOUTS; i++) {
            loadouts.add(new LinkedHashMap<>());
        }
    }

    // ---- items

    /** The dungeon items, by id, oldest first. */
    public Map<String, byte[]> items() {
        return Collections.unmodifiableMap(items);
    }

    public byte[] item(String id) {
        return items.get(id);
    }

    public void put(String id, byte[] data) {
        items.put(Objects.requireNonNull(id), Objects.requireNonNull(data));
    }

    /** Takes an item out of the locker and every loadout. Refused while it is worn. */
    public boolean remove(String id) {
        if (!items.containsKey(id) || wornSlots.containsValue(id)) {
            return false;
        }
        items.remove(id);
        for (Map<Integer, String> l : loadouts) {
            l.values().removeIf(id::equals);
        }
        return true;
    }

    /**
     * Removes the given item ids from the locker and all saved loadouts, returning a rollback
     * action that restores both {@link #items} (in original stash order) and {@link #loadouts}.
     */
    public Runnable removeAll(java.util.Collection<String> ids) {
        Map<String, byte[]> savedItems = new LinkedHashMap<>(items);
        List<Map<Integer, String>> savedLoadouts = new ArrayList<>(LOADOUTS);
        for (Map<Integer, String> l : loadouts) {
            savedLoadouts.add(new LinkedHashMap<>(l));
        }
        ids.forEach(this::remove);
        return () -> {
            items.clear();
            items.putAll(savedItems);
            for (int i = 0; i < LOADOUTS; i++) {
                loadouts.get(i).clear();
                loadouts.get(i).putAll(savedLoadouts.get(i));
            }
        };
    }

    // ---- loadouts

    /** A loadout's slots: inventory slot to item id. */
    public Map<Integer, String> loadout(int index) {
        return Collections.unmodifiableMap(loadouts.get(index));
    }

    /**
     * Puts an item in a loadout slot (one item may sit in several loadouts). Refused for an unknown
     * slot or item, or while a loadout is worn.
     */
    public boolean assign(int loadout, int slot, String id) {
        if (worn >= 0 || !SLOTS.contains(slot) || !items.containsKey(id)) {
            return false;
        }
        Map<Integer, String> l = loadouts.get(loadout);
        l.values().removeIf(id::equals); // one item fills one slot of a loadout
        l.put(slot, id);
        return true;
    }

    /** Empties a loadout slot. Refused while a loadout is worn. */
    public boolean unassign(int loadout, int slot) {
        return worn < 0 && loadouts.get(loadout).remove(slot) != null;
    }

    // ---- wearing

    /** The worn loadout, or -1. */
    public int worn() {
        return worn;
    }

    /** What the worn loadout put where: inventory slot to item id. */
    public Map<Integer, String> wornSlots() {
        return Collections.unmodifiableMap(wornSlots);
    }

    /** The character's own items the worn loadout stood in for, by inventory slot. */
    public Map<Integer, byte[]> displaced() {
        return Collections.unmodifiableMap(displaced);
    }

    /** The revision the worn loadout went on at (its copies carry it), or -1. */
    public long wornAt() {
        return wornAt;
    }

    /**
     * Marks a loadout worn at a revision, keeping the own items it replaces. Later saves (an item
     * added mid-run) move the locker's revision on; the wear keeps its own.
     */
    public void wear(int loadout, Map<Integer, byte[]> ownItems, long at) {
        if (worn >= 0) {
            throw new IllegalStateException("a loadout is already worn");
        }
        if (loadouts.get(loadout).isEmpty()) {
            throw new IllegalArgumentException("loadout " + loadout + " is empty");
        }
        worn = loadout;
        wornAt = at;
        wornSlots.putAll(loadouts.get(loadout));
        displaced.putAll(ownItems);
    }

    /** Marks the worn loadout off; the own items it replaced are the caller's to hand back. */
    public void takeOff() {
        worn = -1;
        wornAt = -1;
        wornSlots.clear();
        displaced.clear();
    }

    // ---- owed items

    public List<byte[]> owed() {
        return Collections.unmodifiableList(owed);
    }

    public void owe(byte[] data) {
        owed.add(Objects.requireNonNull(data));
    }

    public void clearOwed() {
        owed.clear();
    }

    // ---- estates (a dead character's own items go to the heir's owed ones)

    /** The character's own items in here: what a worn loadout stood in for, and what is owed. */
    List<byte[]> own() {
        List<byte[]> own = new ArrayList<>(displaced.values());
        own.addAll(owed);
        return own;
    }

    /** Empties {@link #own()} and the note where it went; running the answer puts everything back. */
    Runnable clearOwn() {
        int loadout = worn;
        long at = wornAt;
        Map<Integer, String> slots = new LinkedHashMap<>(wornSlots);
        Map<Integer, byte[]> stoodIn = new LinkedHashMap<>(displaced);
        List<byte[]> waiting = List.copyOf(owed);
        String to = bequest;
        takeOff();
        clearOwed();
        bequest = "";
        return () -> {
            restoreWorn(loadout, at, slots, stoodIn);
            owed.addAll(waiting);
            bequest = to;
        };
    }

    String bequest() {
        return bequest;
    }

    void bequest(String to) {
        bequest = Objects.requireNonNull(to);
    }

    java.util.Set<String> inherited() {
        return inherited;
    }

    // ---- rewards

    public int marks() {
        return marks;
    }

    public void marks(int m) {
        marks = Math.max(0, m);
    }

    public double pity() {
        return pity;
    }

    public void pity(double p) {
        pity = Math.max(0, p);
    }

    public String week() {
        return week;
    }

    /** Starts a new week's counters. */
    public void newWeek(String w) {
        week = w;
        weekRuns.clear();
        weekMarks = 0;
        lastRun = ""; // a run going on over the turn of the week is judged again for the new week
        lastRunRewarded = false;
    }

    public int weekRuns(String recipe) {
        return weekRuns.getOrDefault(recipe, 0);
    }

    public Map<String, Integer> weekRuns() {
        return Collections.unmodifiableMap(weekRuns);
    }

    public void weekRun(String recipe, int runs) {
        weekRuns.put(recipe, runs);
    }

    public int weekMarks() {
        return weekMarks;
    }

    public void weekMarks(int m) {
        weekMarks = m;
    }

    public String lastRun() {
        return lastRun;
    }

    public boolean lastRunRewarded() {
        return lastRunRewarded;
    }

    public void lastRun(String run, boolean rewarded) {
        lastRun = run;
        lastRunRewarded = rewarded;
    }

    /** The difficulties won of a dungeon. */
    public java.util.Set<String> cleared(String recipe) {
        return Collections.unmodifiableSet(cleared.getOrDefault(recipe, java.util.Set.of()));
    }

    public Map<String, java.util.Set<String>> cleared() {
        return Collections.unmodifiableMap(cleared);
    }

    /** Records a win; true when it is the first at that difficulty. */
    public boolean clear(String recipe, String difficulty) {
        return cleared.computeIfAbsent(recipe, r -> new java.util.LinkedHashSet<>()).add(difficulty);
    }

    /** Takes back a win that could not be saved, so a later win records (and announces) it. */
    public void unclear(String recipe, String difficulty) {
        var set = cleared.get(recipe);
        if (set != null && set.remove(difficulty) && set.isEmpty()) {
            cleared.remove(recipe);
        }
    }

    // ---- trophies

    /** The first-win trophies already had, by trophy item. */
    public java.util.Set<String> firstTrophies() {
        return Collections.unmodifiableSet(firstTrophies);
    }

    /** Records a first-win trophy; true when this character had not had it yet. */
    public boolean firstTrophy(String item) {
        return firstTrophies.add(item);
    }

    /** Kills since the trophy last dropped (its bad-luck count), by trophy item. */
    public Map<String, Integer> trophyMisses() {
        return Collections.unmodifiableMap(trophyMisses);
    }

    public int trophyMisses(String item) {
        return trophyMisses.getOrDefault(item, 0);
    }

    /** Sets a trophy's bad-luck count (0 forgets it). */
    public void trophyMisses(String item, int misses) {
        if (misses <= 0) {
            trophyMisses.remove(item);
        } else {
            trophyMisses.put(item, misses);
        }
    }

    // ---- supplies

    /** Supplies owned, by id. */
    public Map<String, Integer> supplies() {
        return Collections.unmodifiableMap(supplies);
    }

    public int supplies(String id) {
        return supplies.getOrDefault(id, 0);
    }

    /** Sets how many of a supply are owned (no fewer packed than that). */
    public void supplies(String id, int count) {
        if (count <= 0) {
            supplies.remove(id);
        } else {
            supplies.put(id, count);
        }
        packed(id, Math.min(packed(id), Math.max(0, count)));
    }

    /** Supplies packed for the next run, by id. */
    public Map<String, Integer> packed() {
        return Collections.unmodifiableMap(packed);
    }

    public int packed(String id) {
        return packed.getOrDefault(id, 0);
    }

    /** Sets how many of a supply are packed (at most as many as are owned). */
    public void packed(String id, int count) {
        int n = Math.min(count, supplies(id));
        if (n <= 0) {
            packed.remove(id);
        } else {
            packed.put(id, n);
        }
    }

    /** Supplies out in a run, by id. */
    public Map<String, Integer> out() {
        return Collections.unmodifiableMap(out);
    }

    public int out(String id) {
        return out.getOrDefault(id, 0);
    }

    public void out(String id, int count) {
        if (count <= 0) {
            out.remove(id);
        } else {
            out.put(id, count);
        }
    }

    public void clearOut() {
        out.clear();
    }

    // ---- revision

    /** Bumped by every save. */
    public long revision() {
        return revision;
    }

    void revision(long r) {
        revision = r;
    }

    /** Restores the worn state as saved (for the store). */
    void restoreWorn(int loadout, long at, Map<Integer, String> slots, Map<Integer, byte[]> own) {
        worn = loadout;
        wornAt = at;
        wornSlots.putAll(slots);
        displaced.putAll(own);
    }

    /** Restores one saved loadout slot as it was, without the checks (for the store). */
    void restoreSlot(int loadout, int slot, String id) {
        loadouts.get(loadout).put(slot, id);
    }
}
