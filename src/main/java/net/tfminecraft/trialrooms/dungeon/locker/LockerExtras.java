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
}
