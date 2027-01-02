package net.tfminecraft.trialrooms.dungeon.run;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.plugin.PluginMock;

import net.tfminecraft.trialrooms.Said;
import net.tfminecraft.trialrooms.dungeon.DungeonModule;
import net.tfminecraft.trialrooms.dungeon.load.RecipeLoader;

class GateEligibilityTest {

  @TempDir Path temp;
  ServerMock server;
  PluginMock plugin;
  World world;
  DungeonModule module;
  RunManager runs;
  PlayerMock leader;
  PlayerMock member;
  Map<UUID, Integer> levels = new HashMap<>();
  Map<UUID, String> classes = new HashMap<>();
  List<UUID> party = List.of();
  RunSettings currentSettings = RunSettings.defaults();
  RecipeLoader.Entry entry;

  @BeforeEach
  void setUp() {
    server = MockBukkit.mock();
    plugin = MockBukkit.createMockPlugin();
    world = server.addSimpleWorld("world");
    leader = server.addPlayer("Alice");
    member = server.addPlayer("Bob");
    leader.teleport(new Location(world, 0, 64, 0));
    member.teleport(new Location(world, 2, 64, 0));

    module = mock(DungeonModule.class);
    entry = mock(RecipeLoader.Entry.class);
    when(entry.rules()).thenReturn(new RunRules(1, 4, "v.key", 2, 1, 0, 1, "", 0, 0, 0, 0));
    when(entry.difficulties()).thenReturn(List.of());
    when(module.recipes()).thenReturn(Map.of("delve", entry));
    when(module.settings()).thenAnswer(inv -> currentSettings);
    when(module.world()).thenReturn(null);
    when(module.generate(any(), anyLong())).thenThrow(new IllegalStateException("test stop"));

    Ports.Characters chars = new Ports.Characters() {
      @Override public String activeCharacterId(Player p) { return p.getName(); }
      @Override public UUID partyLeader(Player p) { return party.isEmpty() ? null : leader.getUniqueId(); }
      @Override public List<UUID> partyMembers(Player p) { return party; }
    };
    Ports.Keys keys = mock(Ports.Keys.class);
    Ports.Mobs mobs = mock(Ports.Mobs.class);
    runs = new RunManager(plugin, module, chars, keys, mobs,
        new RunFiles(temp, Logger.getLogger("t")),
        new GateStore(temp.resolve("gates.yml").toFile(), Logger.getLogger("t")),
        () -> 0L);
    runs.eligibility(new RunManager.Eligibility(
        p -> levels.getOrDefault(p.getUniqueId(), 1),
        p -> classes.get(p.getUniqueId())));
  }

  @AfterEach
  void tearDown() {
    MockBukkit.unmock();
  }

  private String last(PlayerMock p) {
    String m;
    String out = null;
    while ((m = Said.next(p)) != null) {
      out = m;
    }
    return out;
  }

  @Test
  void settingsLoadsMinLevelAndBlockedClassesWithDefaults() throws Exception {
    RunSettings def = RunSettings.from(new YamlConfiguration());
    assertEquals(2, def.minLevel());
    assertTrue(def.classBlocked(null));
    assertTrue(def.classBlocked("§l  "));
    assertTrue(def.classBlocked("§x§a§a§a§3§f§4§lMage"));
    assertTrue(def.classBlocked("Default"));
    assertTrue(def.classBlocked("Human"));
    assertTrue(def.classBlocked("Paladin"));
    assertFalse(def.classBlocked("§x§a§a§a§3§f§4§lBattlemage"));
    assertFalse(def.classBlocked("Bloodsworn"));
    assertFalse(def.classBlocked("Sanguinar"));

    YamlConfiguration custom = new YamlConfiguration();
    custom.loadFromString("min-level: 5\nblocked-classes: [Default, Warrior]");
    RunSettings loaded = RunSettings.from(custom);
    assertEquals(5, loaded.minLevel());
    assertTrue(loaded.classBlocked("Warrior"));
    assertFalse(loaded.classBlocked("Mage"));
  }

  @Test
  void gateBlocksLowLevelAndUnclassedLeaderAndPartyMembersButAllowsSubclassesAndStaffStart() {
    GateStore.Gate gate = new GateStore.Gate("world", 0, 64, 0, "delve");

    // Leader level 1 blocked
    levels.put(leader.getUniqueId(), 1);
    classes.put(leader.getUniqueId(), "Battlemage");
    runs.useGate(leader, gate);
    assertTrue(last(leader).contains("at least level 2"));

    // Leader level 2 with base class blocked
    levels.put(leader.getUniqueId(), 2);
    classes.put(leader.getUniqueId(), "§bMage");
    runs.useGate(leader, gate);
    assertTrue(last(leader).contains("choose a subclass"));

    // Party member level 1 blocked
    classes.put(leader.getUniqueId(), "§dBloodsworn");
    party = List.of(leader.getUniqueId(), member.getUniqueId());
    levels.put(member.getUniqueId(), 1);
    classes.put(member.getUniqueId(), "Sanguinar");
    runs.useGate(leader, gate);
    assertTrue(last(leader).contains("Bob must be at least level 2"));

    // Party member with base class blocked
    levels.put(member.getUniqueId(), 2);
    classes.put(member.getUniqueId(), "Paladin");
    runs.useGate(leader, gate);
    assertTrue(last(leader).contains("Bob must choose a subclass"));

    // Both level 2+ with allowed classes (Bloodsworn + Sanguinar) pass eligibility (hit missing key next)
    classes.put(member.getUniqueId(), "Sanguinar");
    runs.useGate(leader, gate);
    assertTrue(last(leader).contains("needs a key"));

    // Staff /tr dungeon start bypasses eligibility even for level 1 unclassed player
    party = List.of();
    levels.put(leader.getUniqueId(), 1);
    classes.put(leader.getUniqueId(), "Human");
    runs.startRun(leader, "delve", 1L);
    assertTrue(last(leader).contains("test stop"));

    // Disabling min-level (0) and blocked-classes ([]) skips both checks
    currentSettings = new RunSettings(4, 4, 5, 30, 3, 2.5, 8, 300, 60, List.of(), 60, Set.of(), Set.of(),
        5, 10, 60, 0, 2048, true, 0, Set.of());
    runs.useGate(leader, gate);
    assertTrue(last(leader).contains("needs a key"));
  }
}
