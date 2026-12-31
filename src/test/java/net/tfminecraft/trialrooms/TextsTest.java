package net.tfminecraft.trialrooms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.tfminecraft.tlibs.feedback.PluginMessages;
import net.tfminecraft.trialrooms.dungeon.fight.Affix;
import net.tfminecraft.trialrooms.dungeon.run.RunGeometry;
import net.tfminecraft.trialrooms.dungeon.run.WeeklyAffix;

class TextsTest {
  private static final Pattern QUOTED = Pattern.compile("\"([a-z][a-z-]*(?:\\.[a-z][a-z-]*)+)\"");
  /** Keys put together in code from an id, and the hover texts of buttons. */
  private static final Pattern BUILT = Pattern.compile("(elite|weekly|direction|slot)\\..*|.*-hover");

  static YamlConfiguration file() {
    return YamlConfiguration.loadConfiguration(new InputStreamReader(
        TextsTest.class.getResourceAsStream("/messages.yml"), StandardCharsets.UTF_8));
  }

  static Set<String> keys() {
    YamlConfiguration yaml = file();
    Set<String> keys = new TreeSet<>(yaml.getKeys(true));
    keys.removeIf(yaml::isConfigurationSection);
    return keys;
  }

  @Test
  void everyKeyInTheCodeIsInTheFileAndEveryTextIsUsed() throws Exception {
    Set<String> keys = keys();
    Set<String> sections = file().getKeys(false);
    Set<String> used = new TreeSet<>();
    try (Stream<Path> sources = Files.walk(Path.of("src/main/java"))) {
      for (Path source : sources.filter(p -> p.toString().endsWith(".java")).toList()) {
        String code = Files.readString(source);
        Matcher quoted = QUOTED.matcher(code.contains("Texts.") ? code : "");
        while (quoted.find()) {
          String key = quoted.group(1);
          if (sections.contains(key.substring(0, key.indexOf('.'))) && !key.endsWith(".yml")) {
            used.add(key);
          }
        }
      }
    }
    Set<String> missing = new TreeSet<>(used);
    missing.removeAll(keys);
    assertEquals(Set.of(), missing, "not in messages.yml");
    keys.removeAll(used);
    keys.removeIf(k -> BUILT.matcher(k).matches());
    assertEquals(Set.of(), keys, "never shown");
    assertEquals(List.of(), PluginMessages.bundled(Texts.class).problems());
  }

  @Test
  void everyWordPutTogetherFromAnIdExists() {
    for (Affix a : Affix.values()) {
      assertFalse(a.title().isEmpty() || a.hint().isEmpty(), a.name());
    }
    for (WeeklyAffix a : WeeklyAffix.values()) {
      assertFalse(a.title().isEmpty() || a.hint().isEmpty(), a.name());
    }
    assertEquals("1 block behind you, above", RunGeometry.direction(0, 0, 0, 0, 0, 5, -1));
    assertEquals("9 blocks to your left, below", RunGeometry.direction(0, 5, 0, 0, 9, 0, 0));
    assertEquals("9 blocks to your right", RunGeometry.direction(0, 0, 0, 0, -9, 0, 0));
    assertEquals("9 blocks ahead", RunGeometry.direction(0, 0, 0, 0, 0, 0, 9));
  }

  @Test
  void aServerCanChangeOrEmptyAText(@TempDir Path folder) throws Exception {
    Files.writeString(folder.resolve("messages.yml"), "run:\n  leave: \"You climb out.\"\nmenu:\n  next-page: \"\"\n");
    Plugin plugin = mock(Plugin.class);
    when(plugin.getName()).thenReturn("TrialRooms");
    when(plugin.getDataFolder()).thenReturn(folder.toFile());
    when(plugin.getLogger()).thenReturn(Logger.getLogger("texts"));
    when(plugin.getResource(anyString())).thenAnswer(i -> TextsTest.class.getResourceAsStream("/" + i.getArgument(0)));
    try {
      Texts.load(plugin);
      assertEquals("You climb out.", Texts.word("run.leave"));
      assertEquals(List.of(), Texts.lines("menu.next-page"));
      assertEquals("The doors are open.", Texts.word("run.doors-open"));
    } finally {
      Files.delete(folder.resolve("messages.yml"));
      Texts.load(plugin);
    }
    assertEquals("You leave the dungeon.", Texts.word("run.leave"));
  }

  @Test
  void anIconWithoutTextIsBlank() {
    org.mockbukkit.mockbukkit.MockBukkit.mock();
    try {
      var icon = Texts.icon(new org.bukkit.inventory.ItemStack(org.bukkit.Material.ARROW), List.of());
      assertTrue(Said.plain(icon.getItemMeta().displayName()).isEmpty());
      assertFalse(icon.getItemMeta().hasLore());
    } finally {
      org.mockbukkit.mockbukkit.MockBukkit.unmock();
    }
  }

  @Test
  void aPlaceholderNeedsAValue() {
    assertThrows(IllegalArgumentException.class, () -> Texts.info("queue.moved", "place"));
  }
}
