package net.tfminecraft.trialrooms.dungeon.run;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;

import org.bukkit.Material;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import net.tfminecraft.trialrooms.Said;
import net.tfminecraft.trialrooms.dungeon.generator.DungeonRecipe;
import net.tfminecraft.trialrooms.dungeon.load.RecipeLoader;
import net.tfminecraft.trialrooms.dungeon.template.RoomType;

class DifficultyMenuTest {

  ServerMock server;
  Plugin plugin;
  RunManager runs;
  PlayerMock ann;
  GateStore.Gate gate = new GateStore.Gate("w", 1, 2, 3, "delve");
  Difficulty normal = new Difficulty("normal", "Normal", 1, 1, 1, null, "Made for own gear.");
  Difficulty hard = new Difficulty("hard", "Hard", 2, 1.5, 1.25, "normal", "");
  Difficulty lost = new Difficulty("lost", "Lost", 3, 2, 2, "ghost", "");

  GateStore gates;

  @BeforeEach
  void setUp() {
    server = MockBukkit.mock();
    plugin = MockBukkit.createMockPlugin();
    runs = mock(RunManager.class);
    gates = mock(GateStore.class);
    when(runs.gates()).thenReturn(gates);
    var w = server.addSimpleWorld("w");
    when(gates.at(any())).thenReturn(gate);
    ann = server.addPlayer("Ann");
    ann.teleport(new org.bukkit.Location(w, 2, 2, 5));
    when(runs.unlocked(ann, "delve", normal)).thenReturn(true);
  }

  /** An item's lore as plain text, its lines joined by spaces. */
  static String text(org.bukkit.inventory.ItemStack it) {
    return String.join(" ", it.getItemMeta().lore().stream()
        .map(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()::serialize).toList());
  }

  @Test
  void aChoiceCountsOnlyByTheSameGate() {
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(normal)));
    assertTrue(m.stillAtGate());
    ann.teleport(new org.bukkit.Location(ann.getWorld(), 40, 2, 40));
    assertFalse(m.stillAtGate(), "carried off");
    ann.teleport(new org.bukkit.Location(ann.getWorld(), 2, 2, 5));
    when(gates.at(any())).thenReturn(null);
    assertFalse(m.stillAtGate(), "the gate was removed");
    m.click(m.slot(0), false);
    server.getScheduler().performOneTick();
    verify(runs, never()).useGate(any(), any(), any());
    assertEquals("You are no longer at the gate.", Said.next(ann));
    when(gates.at(any())).thenReturn(gate);
    ann.teleport(new org.bukkit.Location(server.addSimpleWorld("other"), 2, 2, 5));
    assertFalse(m.stillAtGate(), "another world");
    DifficultyMenu nowhere = new DifficultyMenu(runs, plugin, ann, new GateStore.Gate("gone", 1, 2, 3, "delve"),
        entry(List.of(normal)));
    assertFalse(nowhere.stillAtGate(), "the gate's world is gone");
    ann.disconnect();
    assertFalse(m.stillAtGate(), "offline");
    m.click(m.slot(0), false);
    server.getScheduler().performOneTick();
    verify(runs, never()).useGate(any(), any(), any());
  }

  @AfterEach
  void tearDown() {
    MockBukkit.unmock();
  }

  RecipeLoader.Entry entry(List<Difficulty> ds) {
    DungeonRecipe recipe = new DungeonRecipe("delve", 1, 1, Map.of(RoomType.COMBAT, 1), true, true, 0, 0, 1, 1, null, 20, 20000);
    return new RecipeLoader.Entry(recipe, "greybox", new RunRules(1, 3, "", 3, 1, 0.5), ds);
  }

  @Test
  void eachDifficultyIsAButtonAndLockedOnesSayWhatOpensThem() {
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(normal, hard, lost)));
    m.open();
    assertSame(m, ann.getOpenInventory().getTopInventory().getHolder());
    assertEquals(List.of(11, 13, 15), List.of(m.slot(0), m.slot(1), m.slot(2)), "centred, a gap between");
    assertEquals(Material.IRON_SWORD, m.getInventory().getItem(11).getType());
    assertEquals(Material.BARRIER, m.getInventory().getItem(13).getType());
    String lore = text(m.getInventory().getItem(13));
    assertTrue(lore.contains("Locked: win Normal here first."), lore);
    assertTrue(lore.contains("×1.5 health, ×1.25 damage"), lore);
    assertTrue(text(m.getInventory().getItem(15)).contains("win ghost"), "an unknown need by its id");
    assertFalse(text(m.getInventory().getItem(11)).contains("health"), "plain enemies: no line");

    m.click(13, false);
    assertEquals("Hard is not open for you yet.", Said.next(ann));
    m.click(4, false); // nothing there
    m.click(11, false);
    verify(runs, never()).useGate(any(), any(), any());
    server.getScheduler().performOneTick();
    verify(runs).useGate(ann, gate, "normal");
  }

  @Test
  void theScreenShowsEachDifficultysLootRules() {
    Difficulty mythic = new Difficulty("mythic", "Mythic", 4, 3, 2, null, "", 0, 0, new Difficulty.Banking(0, false, 0),
        true, 2);
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(mythic)));
    when(runs.unlocked(ann, "delve", mythic)).thenReturn(true);
    m.open();
    String lore = text(m.getInventory().getItem(m.slot(0)));
    assertTrue(lore.contains("comes home only if the boss falls") && lore.contains("Your worn dungeon gear is at stake"), lore);
  }

  @Test
  void theScreenShowsThisWeeksAffixes() {
    when(runs.weeklyAffixes("delve", 2)).thenReturn(List.of(WeeklyAffix.FORTIFIED, WeeklyAffix.VOLATILE));
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(normal, hard)));
    m.open();
    assertFalse(text(m.getInventory().getItem(m.slot(0))).contains("This week"));
    assertTrue(text(m.getInventory().getItem(m.slot(1))).contains("This week: Fortified, Volatile"));
  }

  @Test
  void theScreenShowsTheParTime() {
    DungeonRecipe recipe = new DungeonRecipe("delve", 1, 1, Map.of(RoomType.COMBAT, 1), true, true, 0, 0, 1, 1, null, 20, 20000);
    var timed = new RecipeLoader.Entry(recipe, "greybox",
        new RunRules(1, 3, "", 3, 1, 0.5, 1, "", 0, 0, 0, 20, 15), List.of(normal, new Difficulty("hard", "Hard", 2,
            1.5, 1.25, "normal", "", 0, 12.5)));
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, timed);
    m.open();
    assertTrue(text(m.getInventory().getItem(m.slot(0))).contains("Par: 15:00 (beat it: better vault)"));
    assertTrue(text(m.getInventory().getItem(m.slot(1))).contains("Par: 12:30"));
  }

  @Test
  void theScreenShowsEachDifficultysRecords() {
    Records records = mock(Records.class);
    when(runs.records()).thenReturn(records);
    when(records.best("delve", "normal")).thenReturn(new Records.Clear(200_000, List.of("A", "B", "C"), 1, "Frost Wolves"));
    when(records.best("delve", "hard")).thenReturn(new Records.Clear(250_000, List.of("Ann"), 1));
    when(records.lastName(ann.getUniqueId())).thenReturn("Frost Wolves");
    when(records.partyBest("delve", "normal", "Frost Wolves")).thenReturn(200_000L);
    when(records.partyBest("delve", "hard", "Frost Wolves")).thenReturn(-1L);
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(normal, hard)));
    m.open();
    String lore = text(m.getInventory().getItem(m.slot(0)));
    assertTrue(lore.contains("Record: 3:20 by Frost Wolves"), lore);
    assertTrue(lore.contains("Frost Wolves's best: 3:20"), lore);
    String other = text(m.getInventory().getItem(m.slot(1)));
    assertTrue(other.contains("Record: 4:10 by Ann"), other);
    assertFalse(other.contains("best:"), "no time of their own here");
  }

  @Test
  void manyDifficultiesShowTheFirstFive() {
    Difficulty[] six = new Difficulty[6];
    for (int i = 0; i < 6; i++) {
      six[i] = new Difficulty("d" + i, "D" + i, i + 1, 1, i == 0 ? 1.2 : 1, null, "");
      when(runs.unlocked(ann, "delve", six[i])).thenReturn(true);
    }
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(six)));
    m.open();
    assertEquals(9, m.slot(0));
    assertEquals(17, m.slot(4));
    assertEquals(Material.NETHERITE_SWORD, m.getInventory().getItem(17).getType(), "the third icon and on");
    assertTrue(text(m.getInventory().getItem(9)).contains("×1.2 damage"));
    m.click(26, false); // past the five buttons
    m.click(17, false);
    server.getScheduler().performOneTick();
    verify(runs).useGate(ann, gate, "d4");
  }

  @Test
  void theScreenShowsWeeklyRunsAndMarksProgressAndCappedState() {
    when(runs.weeklyStatus(ann)).thenReturn(new RunRewards.WeeklyStatus(20, 60, 3, Map.of("delve", 1)));
    DifficultyMenu m = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(normal)));
    m.open();
    String uncapped = text(m.getInventory().getItem(m.slot(0)));
    assertTrue(uncapped.contains("Weekly loot runs: 1/3 (resets Monday)"), uncapped);
    assertTrue(uncapped.contains("Weekly marks: 20/60"), uncapped);

    when(runs.weeklyStatus(ann)).thenReturn(new RunRewards.WeeklyStatus(60, 60, 3, Map.of("delve", 3)));
    DifficultyMenu capped = new DifficultyMenu(runs, plugin, ann, gate, entry(List.of(normal)));
    capped.open();
    String cappedText = text(capped.getInventory().getItem(capped.slot(0)));
    assertTrue(cappedText.contains("Weekly loot runs: 3/3 (spoils still drop, resets Monday)"), cappedText);
    assertTrue(cappedText.contains("Weekly marks: 60/60 (capped until Monday)"), cappedText);
  }
}
