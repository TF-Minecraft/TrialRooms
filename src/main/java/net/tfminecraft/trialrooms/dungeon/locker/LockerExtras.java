package net.tfminecraft.trialrooms.dungeon.locker;

import java.util.List;
import java.util.Map;

import org.bukkit.entity.Player;
import net.tfminecraft.tlibs.feedback.Message;

/** What the locker screen offers beyond loadouts: the mark shop and socketing dungeon gems. */
public interface LockerExtras {

    /** An item a player can buy: its id, a name to show, marks by rarity (in order), and its icon. */
    record Offer(String id, String name, Map<String, Integer> prices, org.bukkit.Material icon) {
        public Offer(String id, String name, Map<String, Integer> prices) {
            this(id, name, prices, org.bukkit.Material.PAPER);
        }
    }

    /** A character's weekly marks progress (used and weekly cap). */
    record WeeklyMarks(int used, int limit) {
    }

    /** This character's weekly marks progress, or null when unavailable. */
    default WeeklyMarks weeklyMarks(Player player) {
        return null;
    }

    /** What dungeon marks look like (an item with the mark's art), or null for an emerald. */
    default org.bukkit.inventory.ItemStack markLook() {
        return null;
    }

    /** The items the player's class can buy. */
    List<Offer> offers(Player player);

    /** Buys an item of the player's choice at a rarity. Returns what to tell them. */
    Message buy(Player player, String item, String rarity);

    /** A part two guns can trade: its slot, and the part of each gun. */
    record Part(String slot, String own, String other) {
    }

    /** The parts two of the locker's items can trade (none unless they are guns of a type). */
    List<Part> parts(Player player, String item, String other);

    /** Trades a part between two guns in the locker. Returns what to tell them. */
    Message trade(Player player, String item, String other, String slot);

    /** Puts a dungeon gem from the locker into a dungeon item in the locker. Returns what to tell them. */
    Message socket(Player player, String gem, String item);

    /** N-to-1 reforge settings: how many inputs and the chance (0..1) of upgrading rarity. */
    record ReforgeInfo(int count, double upgradeChance) {
    }

    /** Classification of a locker item for reforging. */
    record ReforgeTag(boolean gem, String rarityId, String rarityName, int tier) {
    }

    /** Outcome of a reforge attempt. */
    record ReforgeResult(boolean ok, Message message) {
    }

    /** Reforge settings, or null when reforge is unavailable or disabled. */
    default ReforgeInfo reforgeInfo() {
        return null;
    }

    /** Classifies a locker item for reforging, or null if not eligible. */
    default ReforgeTag reforgeTag(org.bukkit.inventory.ItemStack item) {
        return null;
    }

    /** Usable target bases for gear reforging (independent of shop prices). */
    default List<Offer> reforgeTargets(Player player) {
        return offers(player);
    }

    /** Reforges N locker items of the same kind and rarity into a target gear item (or gem when targetBaseId is null). */
    default ReforgeResult reforge(Player player, List<String> ids, String targetBaseId) {
        return new ReforgeResult(false, net.tfminecraft.trialrooms.Texts.error("reforge.unavailable"));
    }
}
