package net.tfminecraft.tlibs.feedback;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

/**
 * Hands messages straight to whoever they are for: no sounds, no staff prefix and, unlike a server, no
 * dropping of a refusal shown twice in half a second, which would make tests depend on the clock.
 */
public final class PlainDelivery implements MessageDelivery {
  public static void install() {
    Message.delivery = new PlainDelivery();
  }

  @Override
  public void deliver(CommandSender to, Message message) {
    if (message.isEmpty()) {
      return;
    }
    if (to instanceof Player p && message.channels().contains(Channel.ACTION_BAR)) {
      p.sendActionBar(message.component());
    } else {
      to.sendMessage(message.component());
    }
  }

  @Override
  public void hideBossBar(Player player, String id) {
    throw new UnsupportedOperationException(id);
  }
}
