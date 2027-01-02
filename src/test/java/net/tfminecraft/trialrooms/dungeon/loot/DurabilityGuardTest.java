package net.tfminecraft.trialrooms.dungeon.loot;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import net.Indyuce.mmoitems.api.event.item.CustomDurabilityDamage;
import net.Indyuce.mmoitems.api.interaction.util.CustomDurabilityItem;

class DurabilityGuardTest {

  @Test
  void cancelsCustomDurabilityDamageOnlyInDungeonWorld() {
    Player inside = mock(Player.class);
    Player outside = mock(Player.class);
    DurabilityGuard guard = new DurabilityGuard(p -> p == inside);

    CustomDurabilityItem inItem = mock(CustomDurabilityItem.class);
    when(inItem.getPlayer()).thenReturn(inside);
    CustomDurabilityDamage inEvent = mock(CustomDurabilityDamage.class);
    when(inEvent.getItem()).thenReturn(inItem);
    guard.onDurabilityDamage(inEvent);
    verify(inEvent).setCancelled(true);

    CustomDurabilityItem outItem = mock(CustomDurabilityItem.class);
    when(outItem.getPlayer()).thenReturn(outside);
    CustomDurabilityDamage outEvent = mock(CustomDurabilityDamage.class);
    when(outEvent.getItem()).thenReturn(outItem);
    guard.onDurabilityDamage(outEvent);
    verify(outEvent, never()).setCancelled(true);

    CustomDurabilityItem noPlayer = mock(CustomDurabilityItem.class);
    CustomDurabilityDamage noPlayerEvent = mock(CustomDurabilityDamage.class);
    when(noPlayerEvent.getItem()).thenReturn(noPlayer);
    guard.onDurabilityDamage(noPlayerEvent);
    verify(noPlayerEvent, never()).setCancelled(true);

    CustomDurabilityDamage noItemEvent = mock(CustomDurabilityDamage.class);
    guard.onDurabilityDamage(noItemEvent);
    verify(noItemEvent, never()).setCancelled(true);
  }
}
