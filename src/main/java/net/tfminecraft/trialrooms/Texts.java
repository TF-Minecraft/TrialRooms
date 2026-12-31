package net.tfminecraft.trialrooms;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.Plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.tfminecraft.tlibs.feedback.Arg;
import net.tfminecraft.tlibs.feedback.Message;
import net.tfminecraft.tlibs.feedback.MessageType;
import net.tfminecraft.tlibs.feedback.PluginMessages;

/**
 * The dungeons' wording, from {@code messages.yml}. Until {@link #load} it is the copy in the jar.
 *
 * <p>Placeholders are passed as name and value in turn: {@code Texts.info("queue.moved", "place", 2).send(player)}.
 * A {@link Component} value keeps its colours, anything else is inserted as plain text.
 */
public final class Texts {

    private static volatile PluginMessages messages = PluginMessages.bundled(Texts.class);

    private Texts() {
    }

    /** Reads the server's {@code messages.yml} ({@code /tlibs messages reload} reads it again). */
    public static void load(Plugin plugin) {
        messages = PluginMessages.load(plugin);
    }

    public static Message info(String key, Object... values) {
        return get(key, MessageType.INFO, values);
    }

    public static Message success(String key, Object... values) {
        return get(key, MessageType.SUCCESS, values);
    }

    public static Message reward(String key, Object... values) {
        return get(key, MessageType.REWARD, values);
    }

    public static Message warning(String key, Object... values) {
        return get(key, MessageType.WARNING, values);
    }

    /** Refused or failed, with something to read: chat. */
    public static Message error(String key, Object... values) {
        return get(key, MessageType.ERROR, values);
    }

    /** Refused with nothing lost and an obvious reason: action bar, so not while a menu is open. */
    public static Message denied(String key, Object... values) {
        return get(key, MessageType.DENIED, values);
    }

    /** Asks for an answer in chat. */
    public static Message prompt(String key, Object... values) {
        return get(key, MessageType.PROMPT, values);
    }

    public static Message usage(String key, Object... values) {
        return get(key, MessageType.USAGE, values);
    }

    public static Message list(String key, Object... values) {
        return get(key, MessageType.LIST, values);
    }

    /** Staff only; the message names the plugin. */
    public static Message staff(String key, Object... values) {
        return get(key, MessageType.STAFF, values);
    }

    /** A part of another text, a bar or a title. */
    public static Component part(String key, Object... values) {
        return info(key, values).component();
    }

    /** Only the characters, for a word that goes into another text. */
    public static String word(String key, Object... values) {
        return info(key, values).plain();
    }

    /** A menu title, in the colours for a light background. */
    public static Component menuTitle(String key, Object... values) {
        return info(key, values).onLightBackground().component();
    }

    /** Lines for an item in a menu; none when the text is blank. */
    public static List<Component> lines(String key, Object... values) {
        Message message = info(key, values);
        return message.isEmpty() ? new ArrayList<>() : new ArrayList<>(message.itemLines());
    }

    /** A word in chat that runs a command; the text under {@code <key>-hover} shows on hover. */
    public static Component button(String key, String command, Object... values) {
        return part(key, values).clickEvent(ClickEvent.runCommand(command)).hoverEvent(HoverEvent.showText(part(key + "-hover")));
    }

    /**
     * A menu icon.
     *
     * @param stack icon to name; changed and returned
     * @param lines its name, then its lore
     */
    public static ItemStack icon(ItemStack stack, List<Component> lines) {
        ItemMeta meta = stack.getItemMeta();
        meta.displayName(lines.isEmpty() ? Component.empty() : lines.getFirst());
        meta.lore(lines.size() > 1 ? lines.subList(1, lines.size()) : null);
        stack.setItemMeta(meta);
        return stack;
    }

    private static Message get(String key, MessageType type, Object... values) {
        if (values.length % 2 != 0) {
            throw new IllegalArgumentException("A placeholder has no value: " + Arrays.toString(values));
        }
        Arg[] args = new Arg[values.length / 2];
        for (int i = 0; i < args.length; i++) {
            String name = (String) values[2 * i];
            Object value = values[2 * i + 1];
            args[i] = value instanceof Component part ? Arg.component(name, part) : Arg.text(name, value);
        }
        return messages.get(key, type, args);
    }
}
