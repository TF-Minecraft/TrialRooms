package net.tfminecraft.trialrooms.dungeon.locker;

import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import net.tfminecraft.trialrooms.Texts;
import org.bukkit.inventory.meta.BundleMeta;

/**
 * The locker screen's clicks, and the rules that keep worn dungeon items on their wearer: they can't
 * be dropped, put in any other inventory, the crafting grid or a bundle, hung in a frame or on a
 * stand, or picked up off the ground.
 */
public final class LockerListener implements Listener {

    private final LockerService lockers;

    public LockerListener(LockerService lockers) {
        this.lockers = lockers;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof ClickMenu menu) {
            event.setCancelled(true);
            if (event.getClickedInventory() == top) {
                menu.click(event.getRawSlot(), event.isShiftClick());
            }
            return;
        }
        if (!(event.getWhoClicked() instanceof Player p)) {
            return;
        }
        ItemStack hotbar = event.getHotbarButton() >= 0 ? p.getInventory().getItem(event.getHotbarButton()) : null;
        ItemStack offhand = event.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND
                ? p.getInventory().getItemInOffHand() : null;
        ItemStack current = event.getCurrentItem();
        ItemStack cursor = event.getCursor();
        if (!lockers.guarded(current) && !lockers.guarded(cursor) && !lockers.guarded(hotbar)
                && !lockers.guarded(offhand)) {
            return;
        }
        // On the player's own screen dungeon items move about freely, but never into the crafting
        // grid (a recipe could turn them into plain items), into or out of a bundle, and a dungeon gem
        // is never dropped onto an item from the cursor (that is how MMOItems sockets gems).
        boolean own = top.getType() == InventoryType.CRAFTING;
        if (!own || event.getClickedInventory() == top || bundle(current) || bundle(cursor)
                || event.getAction() == org.bukkit.event.inventory.InventoryAction.SWAP_WITH_CURSOR
                        && lockers.isDungeonItem(cursor) && LockerMenu.gem(cursor)) {
            event.setCancelled(true);
            Texts.error("locker.stays").send(p);
        }
    }

    private static boolean bundle(ItemStack it) {
        return it != null && it.getItemMeta() instanceof BundleMeta;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top.getHolder() instanceof ClickMenu) {
            event.setCancelled(true);
            return;
        }
        // the top's raw slots: another inventory, or the crafting grid of the player's own screen
        if (lockers.guarded(event.getOldCursor()) && event.getRawSlots().stream().anyMatch(s -> s < top.getSize())) {
            event.setCancelled(true);
        }
    }

    /**
     * No recipe takes a dungeon item, however it got into the grid (the recipe book fills the grid
     * without a click).
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack it : event.getInventory().getMatrix()) {
            if (lockers.guarded(it)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrop(PlayerDropItemEvent event) {
        if (lockers.guarded(event.getItemDrop().getItemStack())) {
            event.setCancelled(true);
            Texts.error("locker.no-drop").send(event.getPlayer());
        }
    }

    /** A dungeon item that got onto the ground anyway is nobody's to pick up: it goes. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPickup(EntityPickupItemEvent event) {
        Item item = event.getItem();
        if (lockers.guarded(item.getItemStack())) {
            event.setCancelled(true);
            item.remove();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onFrame(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof ItemFrame
                && lockers.guarded(event.getPlayer().getInventory().getItem(event.getHand()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onStand(PlayerArmorStandManipulateEvent event) {
        if (lockers.guarded(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lockers.forget(event.getPlayer());
    }
}
