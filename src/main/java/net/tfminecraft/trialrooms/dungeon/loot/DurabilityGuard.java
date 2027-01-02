package net.tfminecraft.trialrooms.dungeon.loot;

import java.util.function.Predicate;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

import net.Indyuce.mmoitems.api.event.item.CustomDurabilityDamage;

/** MMOItems custom durability never wears down inside the dungeon world. */
public final class DurabilityGuard implements Listener {

    private final Predicate<Player> inDungeon;

    public DurabilityGuard(Predicate<Player> inDungeon) {
        this.inDungeon = inDungeon;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDurabilityDamage(CustomDurabilityDamage event) {
        var item = event.getItem();
        if (item != null && item.getPlayer() != null && inDungeon.test(item.getPlayer())) {
            event.setCancelled(true);
        }
    }
}
