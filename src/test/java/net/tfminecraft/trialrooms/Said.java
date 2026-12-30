package net.tfminecraft.trialrooms;

import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.mockbukkit.mockbukkit.command.MessageTarget;
import org.mockito.ArgumentMatchers;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.tlibs.feedback.PlainDelivery;
import net.tfminecraft.tlibs.feedback.PluginMessages;

/** What players were told, by its words only. Runs before every test class (see {@code META-INF/services}). */
public final class Said implements BeforeAllCallback {
  @Override
  public void beforeAll(ExtensionContext context) {
    PlainDelivery.install();
  }

  /** The next chat message, or null when there is none. */
  public static String next(MessageTarget to) {
    String message = to.nextMessage();
    return message == null ? null : message.replaceAll("§.", "");
  }

  public static String plain(Component text) {
    return PlainTextComponentSerializer.plainText().serialize(text);
  }

  public static String plain(Message message) {
    return message.plain();
  }

  /** A message of any words, for what a mock answers. */
  public static Message message(String words) {
    return PluginMessages.bundled(Said.class).text(words, MessageType.INFO);
  }

  public static List<String> plain(List<Message> messages) {
    return messages.stream().map(Message::plain).toList();
  }

  /** For {@code verify(player).sendMessage(...)}. */
  public static Component text(String exact) {
    return matching(exact::equals, exact);
  }

  public static Component starts(String start) {
    return matching(said -> said.startsWith(start), start + "...");
  }

  public static Component ends(String end) {
    return matching(said -> said.endsWith(end), "..." + end);
  }

  public static Component has(String part) {
    return matching(said -> said.contains(part), "..." + part + "...");
  }

  private static Component matching(Predicate<String> words, String shown) {
    return ArgumentMatchers.argThat(new org.mockito.ArgumentMatcher<Component>() {
      @Override
      public boolean matches(Component said) {
        return said != null && words.test(plain(said));
      }

      @Override
      public String toString() {
        return shown;
      }
    });
  }
}
