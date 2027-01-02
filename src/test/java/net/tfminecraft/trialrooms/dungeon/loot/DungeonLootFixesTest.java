package net.tfminecraft.trialrooms.dungeon.loot;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;

import net.kyori.adventure.text.Component;
import net.tfminecraft.trialrooms.Said;
import net.tfminecraft.trialrooms.dungeon.gear.GearSet;
import net.tfminecraft.trialrooms.dungeon.gear.GearTags;
import net.tfminecraft.trialrooms.dungeon.locker.Locker;
import net.tfminecraft.trialrooms.dungeon.locker.LockerExtras;
import net.tfminecraft.trialrooms.dungeon.locker.LockerMenu;
import net.tfminecraft.trialrooms.dungeon.locker.LockerService;

class DungeonLootFixesTest {

  @AfterEach
  void tearDown() {
    DungeonRewards.isGem = LockerMenu::gem;
    if (MockBukkit.isMocked()) {
      MockBukkit.unmock();
    }
  }

  @Test
  void colouredMmocoreClassNamesMatchArmourWeaponsAndShop() {
    assertNull(MmoLootForge.cleanClass(null));
    assertNull(MmoLootForge.cleanClass("§x§a§a§a§3§f§4§l   "));
    assertEquals("Battlemage", MmoLootForge.cleanClass("§x§a§a§a§3§f§4§lBattlemage"));
    assertEquals("Arcane Archer", MmoLootForge.cleanClass("  &x&1&2&3&4&5&6&lArcane Archer  "));
    assertEquals("Ranger", MmoLootForge.cleanClass("§a§lRanger"));

    LootKit kit = LootCoreTest.shipped();
    DungeonLootTest.FakeForge forge = new DungeonLootTest.FakeForge();
    forge.playerClass = "§x§a§a§a§3§f§4§lBattlemage";
    forge.recipes.put("mage_helmet", new LootForge.Recipe("helmets.mage_helmet", Map.of("armor", 2.0), Set.of("armor")));
    forge.classes.put("helmets.mage_helmet", List.of("§l", "§dBattlemage", "Invoker"));
    forge.classes.put("ring.fine_jeweled_ring", List.of());

    WeaponMaker mageMaker = new WeaponMaker() {
      @Override public boolean makes(LootKit k, LootKit.Base base) {
        return "magic.sword".equals(base.weapon());
      }
      @Override public ItemStack make(LootKit k, LootKit.Base base, int tier, LootKit.Rarity rarity, String dungeon, Random rng) {
        return mock(ItemStack.class);
      }
    };
    DungeonLoot loot = new DungeonLoot(forge, () -> kit, new Random(7)).maker(mageMaker);
    assertSame(kit, loot.kit());
    Player ann = mock(Player.class);
    List<String> usableIds = loot.usable(ann).stream().map(LootKit.Base::id).toList();
    assertTrue(usableIds.contains("mage_helmet"), "armour matches coloured class");
    assertTrue(usableIds.contains("mage_blade"), "mage weapon matches coloured class");
    assertTrue(usableIds.contains("ring"), "classless ring matches");
    assertFalse(usableIds.contains("staff"), "Invoker staff excluded for Battlemage");

    // Mark Shop offers return armour + weapon + jewellery
    RewardRules rules = RewardsTest.shippedRules();
    DungeonRewards rewards = new DungeonRewards(loot, mock(LockerService.class), () -> rules, new Random(1),
        () -> 0L, ZoneId.of("UTC"));
    List<String> offerIds = rewards.offers(ann).stream().map(LockerExtras.Offer::id).toList();
    assertEquals(usableIds, offerIds);
  }

  @Test
  void classAwareJewelleryAndGemPoolsFilterDamageStats() {
    LootKit kit = LootCoreTest.shipped();
    LootKit.Rarity epic = kit.rarity("epic");
    LootKit.Base ring = kit.base("ring");
    LootKit.Base helmet = kit.base("heavy_helmet");

    // Magic-only (including coloured name): never physical_damage or projectile_damage
    for (int seed = 0; seed < 80; seed++) {
      LootRoller.Plan p = LootRoller.plan(kit, ring, Map.of(), 1, epic, null, "§x§a§a§a§3§f§4§lBattlemage", new Random(seed));
      assertFalse(p.stats().containsKey("physical_damage"));
      assertFalse(p.stats().containsKey("projectile_damage"));
      LootRoller.GemPlan g = LootRoller.gem(kit, "jewellery", 1, epic, "Invoker", new Random(seed));
      assertNotEquals("physical_damage", g.stat());
      assertNotEquals("projectile_damage", g.stat());
    }

    // Physical-only
    for (int seed = 0; seed < 60; seed++) {
      LootRoller.GemPlan g = LootRoller.gem(kit, "jewellery", 1, epic, "Crusader", new Random(seed));
      assertNotEquals("magic_damage", g.stat());
      assertNotEquals("projectile_damage", g.stat());
    }

    // Projectile-only
    for (int seed = 0; seed < 60; seed++) {
      LootRoller.GemPlan g = LootRoller.gem(kit, "jewellery", 1, epic, "Musketeer", new Random(seed));
      assertNotEquals("physical_damage", g.stat());
      assertNotEquals("magic_damage", g.stat());
    }

    // Hybrid (Physical + Magic)
    Set<String> spellbladeSeen = new java.util.HashSet<>();
    for (int seed = 0; seed < 120; seed++) {
      LootRoller.GemPlan g = LootRoller.gem(kit, "jewellery", 1, epic, "Spellblade", new Random(seed));
      assertNotEquals("projectile_damage", g.stat());
      spellbladeSeen.add(g.stat());
    }
    assertTrue(spellbladeSeen.contains("physical_damage"));
    assertTrue(spellbladeSeen.contains("magic_damage"));
    assertTrue(spellbladeSeen.contains("max_health"), "defensive stats stay");

    // Unmapped class and null class keep full pool
    Set<String> unmappedSeen = new java.util.HashSet<>();
    for (int seed = 0; seed < 120; seed++) {
      unmappedSeen.add(LootRoller.gem(kit, "jewellery", 1, epic, "Peasant", new Random(seed)).stat());
    }
    assertTrue(unmappedSeen.containsAll(GearSet.DAMAGE));
    assertNull(kit.allowedDamage(null));

    // Single-damage or defensive-only pool (armour) is untouched
    LootRoller.Plan helmPlan = LootRoller.plan(kit, helmet, Map.of("armor", 3.0), 1, epic, null, "Battlemage", new Random(1));
    assertFalse(helmPlan.stats().isEmpty());

    // Empty-filter fallback: pool with only physical+magic and a projectile-only class falls back to unfiltered
    Map<String, Map<String, LootKit.Range>> customPools = new HashMap<>(kit.pools());
    customPools.put("only_pm", Map.of("physical_damage", new LootKit.Range(1, 2), "magic_damage", new LootKit.Range(1, 2)));
    LootKit fallbackKit = new LootKit(kit.standard(), kit.rarities(), kit.tiers(), kit.socket(), customPools, kit.bases(),
        kit.prefixes(), kit.suffixes(), kit.looks(), kit.sets(), kit.worth(), kit.unscaled(),
        Map.of("musketeer", Set.of("projectile_damage")), kit.slotWeights());
    assertEquals(2, LootRoller.filterPool(fallbackKit, "only_pm", "Musketeer").size());

    // DungeonLoot.gem(Player, ...) uses player's class
    DungeonLootTest.FakeForge forge = new DungeonLootTest.FakeForge();
    forge.playerClass = "§bInvoker";
    DungeonLoot dl = new DungeonLoot(forge, () -> kit, new Random(11));
    Player p = mock(Player.class);
    for (int i = 0; i < 40; i++) {
      assertNotNull(dl.gem(p, 1, 0, "rare", "jewellery", "gemstones.larimar").item());
    }
    assertTrue(forge.gems.stream().noneMatch(g -> g.stat().equals("physical_damage") || g.stat().equals("projectile_damage")));
  }

  @Test
  void slotWeightedBaseSelectionBalancesSlotsAndValidatesConfig() throws Exception {
    LootKit kit = LootCoreTest.shipped();
    // Single-weapon class (4 armour + 1 weapon + 1 ring + 1 amulet + 4 artifacts)
    Set<String> mageBases = Set.of("mage_helmet", "mage_chestplate", "mage_leggings", "mage_boots",
        "staff", "ring", "amulet", "artifact", "medal", "chalice", "mirror");
    Map<LootKit.Slot, Integer> counts = new EnumMap<>(LootKit.Slot.class);
    Random rng = new Random(42);
    int rolls = 4000;
    for (int i = 0; i < rolls; i++) {
      LootKit.Base b = LootRoller.base(kit, x -> mageBases.contains(x.id()), rng);
      counts.merge(b.slot(), 1, Integer::sum);
    }
    double weaponShare = counts.getOrDefault(LootKit.Slot.WEAPON, 0) / (double) rolls;
    double artifactShare = counts.getOrDefault(LootKit.Slot.ARTIFACT, 0) / (double) rolls;
    // Expected: weapon = 22/95 = 23.16%, artifact = 17/95 = 17.89%
    assertTrue(weaponShare > 0.19 && weaponShare < 0.27, "weapon share " + weaponShare);
    assertTrue(artifactShare > 0.14 && artifactShare < 0.22, "artifact share " + artifactShare);

    // Zero-weight slot fallback (only usable item is in a 0-weight slot)
    Map<LootKit.Slot, Integer> onlyWeapon = new EnumMap<>(LootKit.Slot.class);
    onlyWeapon.put(LootKit.Slot.WEAPON, 10);
    LootKit zeroFallback = new LootKit(kit.standard(), kit.rarities(), kit.tiers(), kit.socket(), kit.pools(), kit.bases(),
        kit.prefixes(), kit.suffixes(), kit.looks(), kit.sets(), kit.worth(), kit.unscaled(), Map.of(), onlyWeapon);
    assertEquals("ring", LootRoller.base(zeroFallback, b -> b.id().equals("ring"), new Random(1)).id());

    // Negative or all-zero slot-weights rejected
    YamlConfiguration neg = RewardsTest.shippedYaml();
    neg.set("slot-weights.helmet", -1);
    List<String> problems = new ArrayList<>();
    assertNull(LootKit.load(neg, problems));
    assertTrue(problems.getFirst().contains("slot-weights"));

    YamlConfiguration zeros = RewardsTest.shippedYaml();
    zeros.set("slot-weights", null);
    for (LootKit.Slot s : LootKit.Slot.values()) {
      zeros.set("slot-weights." + s.name().toLowerCase(), 0);
    }
    problems.clear();
    assertNull(LootKit.load(zeros, problems));

    // Partial slot-weights keeps defaults for omitted slots; invalid class-damage stat rejected
    YamlConfiguration partial = RewardsTest.shippedYaml();
    partial.set("slot-weights", null);
    partial.set("slot-weights.weapon", 30);
    problems.clear();
    LootKit partialKit = LootKit.load(partial, problems);
    assertNotNull(partialKit);
    assertEquals(30, partialKit.slotWeight(LootKit.Slot.WEAPON));
    assertEquals(10, partialKit.slotWeight(LootKit.Slot.HELMET));

    YamlConfiguration badCd = RewardsTest.shippedYaml();
    badCd.set("class-damage.Mage", List.of("max_health"));
    problems.clear();
    assertNull(LootKit.load(badCd, problems));
    assertTrue(problems.getFirst().contains("unknown damage stat"));

    // Omitted slot-weights and class-damage fall back cleanly
    YamlConfiguration legacy = RewardsTest.shippedYaml();
    legacy.set("slot-weights", null);
    legacy.set("class-damage", null);
    problems.clear();
    LootKit loaded = LootKit.load(legacy, problems);
    assertNotNull(loaded);
    assertEquals(LootKit.DEFAULT_SLOT_WEIGHTS, loaded.slotWeights());
    assertTrue(loaded.classDamage().isEmpty());
  }

  @Test
  void lootTagsWriteCopyAndReadWithLegacyFallbacks() {
    MockBukkit.mock();
    LootKit kit = LootCoreTest.shipped();

    // Null / no-meta guards
    LootTags.write(null, "rare", 1);
    LootTags.write(new ItemStack(Material.IRON_SWORD), null, 1);
    LootTags.write(new ItemStack(Material.IRON_SWORD), "rare", 0);
    ItemStack air = new ItemStack(Material.AIR);
    LootTags.write(air, "rare", 1); // null meta on AIR
    assertNull(LootTags.read(null, kit));
    assertNull(LootTags.read(new ItemStack(Material.IRON_SWORD), null));
    assertNull(LootTags.read(new ItemStack(Material.IRON_SWORD), kit));
    assertNull(LootTags.read(new ItemStack(Material.AIR), kit));

    // PDC round-trip
    ItemStack tagged = new ItemStack(Material.IRON_SWORD);
    LootTags.write(tagged, "epic", 3);
    assertEquals(new LootTags.Info("epic", 3), LootTags.read(tagged, kit));

    // Partial PDC (only rarity, no tier) falls through
    ItemStack half = new ItemStack(Material.IRON_SWORD);
    half.editMeta(m -> m.getPersistentDataContainer().set(LootTags.RARITY, org.bukkit.persistence.PersistentDataType.STRING, "rare"));
    assertNull(LootTags.read(half, kit));

    // Match rarity by display name when id != name
    LootKit customNameKit = new LootKit(kit.standard(),
        List.of(new LootKit.Rarity("t1", "Unusual", 10, 1.0, 0, 0, "#5fd35f")),
        kit.tiers(), kit.socket(), kit.pools(), kit.bases(), kit.prefixes(), kit.suffixes(),
        kit.looks(), Map.of(), kit.worth(), kit.unscaled());
    ItemStack byName = new ItemStack(Material.IRON_HELMET);
    byName.editMeta(m -> m.lore(List.of(Component.text("Unusual dungeon item, tier 2"))));
    assertEquals(new LootTags.Info("t1", 2), LootTags.read(byName, customNameKit));

    // Unknown PDC rarity or tier < 1 falls through to lore
    ItemStack badPdc = new ItemStack(Material.IRON_SWORD);
    badPdc.editMeta(m -> {
      m.getPersistentDataContainer().set(LootTags.RARITY, org.bukkit.persistence.PersistentDataType.STRING, "mythic");
      m.getPersistentDataContainer().set(LootTags.TIER, org.bukkit.persistence.PersistentDataType.INTEGER, 2);
    });
    assertNull(LootTags.read(badPdc, kit));

    ItemStack zeroTierPdc = new ItemStack(Material.IRON_SWORD);
    zeroTierPdc.editMeta(m -> {
      m.getPersistentDataContainer().set(LootTags.RARITY, org.bukkit.persistence.PersistentDataType.STRING, "rare");
      m.getPersistentDataContainer().set(LootTags.TIER, org.bukkit.persistence.PersistentDataType.INTEGER, 0);
    });
    assertNull(LootTags.read(zeroTierPdc, kit));

    // Legacy lore fallback (gear & gem)
    ItemStack legacyGear = new ItemStack(Material.IRON_HELMET);
    legacyGear.editMeta(m -> m.lore(List.of(Component.text("Not matching"), Component.text("Rare dungeon item, tier 2"))));
    assertEquals(new LootTags.Info("rare", 2), LootTags.read(legacyGear, kit));

    ItemStack legacyGem = new ItemStack(Material.DIAMOND);
    legacyGem.editMeta(m -> m.lore(List.of(Component.text("Legendary dungeon gem, tier 4"))));
    assertEquals(new LootTags.Info("legendary", 4), LootTags.read(legacyGem, kit));

    ItemStack badLore = new ItemStack(Material.IRON_HELMET);
    badLore.editMeta(m -> m.lore(List.of(Component.text("Unknown dungeon item, tier 2"),
        Component.text("Rare dungeon item, tier 0"))));
    assertNull(LootTags.read(badLore, kit));

    // Items with only GearTags (no PDC, no lore) are not guessed to avoid gun mismatch
    ItemStack onlyGearTag = new ItemStack(Material.IRON_CHESTPLATE);
    GearTags.write(onlyGearTag, new GearTags.Piece("warden", GearSet.Kind.ARMOUR, 1.5));
    assertNull(LootTags.read(onlyGearTag, kit));
  }

  @Test
  void reforgeConfigValidationAndDungeonRewardsReforgeFlow() throws Exception {
    MockBukkit.mock();
    LootKit kit = LootCoreTest.shipped();

    // Reforge config validation & 14-arg compatibility constructor
    assertEquals(RewardRules.Reforge.DEFAULT, new RewardRules(Map.of(), 0, 0, 4, 120, Map.of(), Map.of(), 1, "t", "jewellery",
        0, 0, RewardRules.Values.NONE).reforge());
    assertThrows(IllegalArgumentException.class, () -> new RewardRules.Reforge(-1, 0.25));
    assertThrows(IllegalArgumentException.class, () -> new RewardRules.Reforge(1, 0.25));
    assertThrows(IllegalArgumentException.class, () -> new RewardRules.Reforge(5, 0.25));
    assertThrows(IllegalArgumentException.class, () -> new RewardRules.Reforge(4, -0.1));
    assertThrows(IllegalArgumentException.class, () -> new RewardRules.Reforge(4, 1.5));
    assertFalse(new RewardRules.Reforge(0, 0).enabled());

    YamlConfiguration noReforge = RewardsTest.shippedYaml();
    noReforge.set("rewards.reforge", null);
    List<String> problems = new ArrayList<>();
    assertEquals(RewardRules.Reforge.DEFAULT, RewardRules.load(noReforge, kit, problems).reforge());

    // LockerExtras default methods
    LockerExtras bare = new LockerExtras() {
      @Override public List<Offer> offers(Player p) { return List.of(); }
      @Override public net.tfminecraft.tlibs.feedback.Message buy(Player p, String i, String r) { return null; }
      @Override public List<Part> parts(Player p, String i, String o) { return List.of(); }
      @Override public net.tfminecraft.tlibs.feedback.Message trade(Player p, String i, String o, String s) { return null; }
      @Override public net.tfminecraft.tlibs.feedback.Message socket(Player p, String g, String i) { return null; }
    };
    assertNull(bare.reforgeInfo());
    assertNull(bare.reforgeTag(new ItemStack(Material.IRON_SWORD)));
    assertEquals(List.of(), bare.reforgeTargets(mock(Player.class)));
    assertFalse(bare.reforge(mock(Player.class), List.of(), null).ok());

    // Setup DungeonRewards with real ItemStacks in locker
    RewardRules[] rulesRef = {RewardsTest.shippedRules()};
    DungeonLoot loot = mock(DungeonLoot.class);
    when(loot.kit()).thenReturn(kit);
    when(loot.power(anyInt())).thenAnswer(inv -> kit.tier(inv.getArgument(0)).power());
    LockerService lockers = mock(LockerService.class);
    Locker locker = new Locker();
    Player ann = mock(Player.class);
    when(lockers.locker(ann)).thenReturn(locker);
    when(lockers.saveLocker(ann, locker)).thenReturn(true);

    Map<String, ItemStack> items = new HashMap<>();
    when(lockers.show(eq(locker), anyString())).thenAnswer(inv -> items.get(inv.getArgument(1)));
    when(lockers.file(eq(locker), any())).thenAnswer(inv -> {
      String id = "new-" + items.size();
      locker.put(id, new byte[] {99});
      items.put(id, inv.getArgument(1));
      return id;
    });

    DungeonRewards.isGem = it -> it.getType() == Material.DIAMOND;

    DungeonRewards rewards = new DungeonRewards(loot, lockers, () -> rulesRef[0], RewardsTest.doubles(0.1),
        new AtomicLong(0)::get, ZoneId.of("UTC"));
    assertEquals(new LockerExtras.ReforgeInfo(4, 0.25), rewards.reforgeInfo());

    // Helper to add a tagged gear item or gem
    ItemStack g1 = taggedItem(Material.IRON_HELMET, "rare", 3, "court"); // Seithr dungeon set
    ItemStack g2 = taggedItem(Material.IRON_HELMET, "rare", 1, "warden");
    ItemStack g3 = taggedItem(Material.IRON_HELMET, "rare", 4, null);
    ItemStack g4 = taggedItem(Material.IRON_HELMET, "rare", 2, null);
    ItemStack epicGear = taggedItem(Material.IRON_HELMET, "epic", 2, null);
    ItemStack plain = new ItemStack(Material.STONE);
    ItemStack gem1 = taggedItem(Material.DIAMOND, "rare", 2, null);
    ItemStack gem2 = taggedItem(Material.DIAMOND, "rare", 3, null);
    ItemStack gem3 = taggedItem(Material.DIAMOND, "rare", 2, null);
    ItemStack gem4 = taggedItem(Material.DIAMOND, "rare", 4, null);

    Map.of("g1", g1, "g2", g2, "g3", g3, "g4", g4, "ep", epicGear, "pl", plain,
        "m1", gem1, "m2", gem2, "m3", gem3, "m4", gem4).forEach((id, it) -> {
      locker.put(id, new byte[] {(byte) id.hashCode()});
      items.put(id, it);
    });
    locker.assign(0, 39, "g1");
    locker.assign(0, 0, "ep");

    assertEquals(new LockerExtras.ReforgeTag(false, "rare", "Rare", 3), rewards.reforgeTag(g1));
    assertEquals(new LockerExtras.ReforgeTag(true, "rare", "Rare", 2), rewards.reforgeTag(gem1));
    assertNull(rewards.reforgeTag(plain));

    // Validation errors
    assertFalse(rewards.reforge(ann, null, "sword").ok());
    assertFalse(rewards.reforge(ann, List.of("g1"), "sword").ok());
    assertFalse(rewards.reforge(ann, List.of("g1", "g1", "g2", "g3"), "sword").ok());
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "missing"), "sword").message()).contains("no longer"));
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "pl"), "sword").message()).contains("cannot be reforged"));
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "ep"), "sword").message()).contains("same kind"));
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "m1"), "sword").message()).contains("same kind"));

    // Worn item rejected
    locker.wear(0, Map.of(), 1);
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "g4"), "sword").message()).contains("worn loadout"));
    locker.takeOff();

    // Unusable target rejected + reforgeTargets independent of shop prices
    when(loot.usable(ann)).thenReturn(List.of(kit.base("sword")));
    assertEquals(1, rewards.reforgeTargets(ann).size());
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "g4"), null).message()).contains("cannot use"));
    assertTrue(Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "g4"), "staff").message()).contains("cannot use"));

    // Socket migrates legacy lore-only item to PDC rarity/tier
    ItemStack legacyHost = new ItemStack(Material.IRON_SWORD);
    legacyHost.editMeta(m -> m.lore(List.of(Component.text("Epic dungeon item, tier 3"))));
    ItemStack socketed = new ItemStack(Material.IRON_SWORD);
    locker.put("legHost", new byte[] {55});
    items.put("legHost", legacyHost);
    when(loot.socket(ann, legacyHost, gem1)).thenReturn(new LootForge.Socketed(LootForge.Socketing.DONE, socketed));
    assertEquals("The gem is socketed.", Said.plain(rewards.socket(ann, "m1", "legHost")));
    assertEquals(new LootTags.Info("epic", 3), LootTags.read(socketed, kit));
    locker.remove("legHost");
    locker.put("m1", new byte[] {(byte) "m1".hashCode()});

    // Roll failure
    when(loot.roll(eq(ann), eq(1), eq(0.0), eq("epic"), eq("sword"), any())).thenReturn(new DungeonLoot.Rolled(null, "no template"));
    assertEquals("no template", Said.plain(rewards.reforge(ann, List.of("g1", "g2", "g3", "g4"), "sword").message()));

    // Rollback on save failure restores all 4 items in original order AND saved loadout slots!
    List<String> orderBefore = new ArrayList<>(locker.items().keySet());
    ItemStack forged = namedItem(Material.IRON_SWORD, "epic", 1, null, "Forged Sword");
    when(loot.roll(eq(ann), eq(1), eq(0.0), eq("epic"), eq("sword"), any())).thenReturn(new DungeonLoot.Rolled(forged, null, "epic"));
    when(lockers.saveLocker(ann, locker)).thenReturn(false);
    LockerExtras.ReforgeResult failSave = rewards.reforge(ann, List.of("g1", "g2", "g3", "g4"), "sword");
    assertFalse(failSave.ok());
    assertEquals(orderBefore, new ArrayList<>(locker.items().keySet()), "stash order preserved on rollback");
    assertEquals("g1", locker.loadout(0).get(39), "saved loadout slot restored on rollback");
    assertEquals("ep", locker.loadout(0).get(0), "unrelated loadout slot preserved on rollback");

    // Successful gear reforge with upgrade (0.1 < 0.25 -> rare -> epic), minTier = 1, dungeon set inherited
    when(lockers.saveLocker(ann, locker)).thenReturn(true);
    LockerExtras.ReforgeResult okGear = rewards.reforge(ann, List.of("g1", "g2", "g3", "g4"), "sword");
    assertTrue(okGear.ok());
    assertTrue(Said.plain(okGear.message()).contains("upgraded to Epic"));
    assertNull(locker.item("g1"));
    assertNull(locker.loadout(0).get(39));
    verify(loot, atLeastOnce()).roll(eq(ann), eq(1), eq(0.0), eq("epic"), eq("sword"),
        argThat(d -> d != null && kit.sets().get("court").dungeons().contains(d)));

    // Gear reforge with NO dungeon sets passes null dungeon
    for (int i = 1; i <= 4; i++) {
      ItemStack gen = taggedItem(Material.IRON_HELMET, "uncommon", 2, null);
      locker.put("u" + i, new byte[] {(byte) (20 + i)});
      items.put("u" + i, gen);
    }
    ItemStack plainSword = namedItem(Material.IRON_SWORD, "uncommon", 2, null, "Plain Sword");
    when(loot.roll(ann, 2, 0.0, "uncommon", "sword", null))
        .thenReturn(new DungeonLoot.Rolled(plainSword, null, "uncommon"));
    DungeonRewards noUp = new DungeonRewards(loot, lockers, () -> rulesRef[0], RewardsTest.doubles(0.9),
        new AtomicLong(0)::get, ZoneId.of("UTC"));
    assertTrue(noUp.reforge(ann, List.of("u1", "u2", "u3", "u4"), "sword").ok());

    // Gem reforge without upgrade (0.9 >= 0.25 -> stays rare), minTier = 2
    ItemStack forgedGem = namedItem(Material.DIAMOND, "rare", 2, null, "Forged Delvestone");
    when(loot.gem(ann, 2, 0.0, "rare", "jewellery", "gemstones.larimar"))
        .thenReturn(new DungeonLoot.Rolled(forgedGem, null, "rare"));
    LockerExtras.ReforgeResult okGem = noUp.reforge(ann, List.of("m1", "m2", "m3", "m4"), null);
    assertTrue(okGem.ok());
    assertFalse(Said.plain(okGem.message()).contains("upgraded"));
    assertNull(locker.item("m1"));

    // Top rarity (legendary) never upgrades even when rng < upgradeChance
    for (int i = 1; i <= 4; i++) {
      ItemStack leg = taggedItem(Material.DIAMOND, "legendary", 4, null);
      locker.put("l" + i, new byte[] {(byte) i});
      items.put("l" + i, leg);
    }
    ItemStack legGem = namedItem(Material.DIAMOND, "legendary", 4, null, "Leg Gem");
    when(loot.gem(ann, 4, 0.0, "legendary", "jewellery", "gemstones.larimar"))
        .thenReturn(new DungeonLoot.Rolled(legGem, null, "legendary"));
    LockerExtras.ReforgeResult okLeg = rewards.reforge(ann, List.of("l1", "l2", "l3", "l4"), null);
    assertTrue(okLeg.ok());
    assertFalse(Said.plain(okLeg.message()).contains("upgraded"));

    // Disabled reforge / null kit / null rules / null locker
    rulesRef[0] = new RewardRules(Map.of(), 0, 0, 4, 120, Map.of(), Map.of(), 1, "t", "jewellery", 0, 0,
        RewardRules.Values.NONE, new RewardRules.Reforge(0, 0));
    assertNull(rewards.reforgeInfo());
    assertFalse(rewards.reforge(ann, List.of(), null).ok());
    rulesRef[0] = null;
    assertNull(rewards.reforgeInfo());
    assertFalse(rewards.reforge(ann, List.of(), null).ok());
    rulesRef[0] = RewardsTest.shippedRules();
    when(loot.kit()).thenReturn(null);
    assertNull(rewards.reforgeInfo());
    assertFalse(rewards.reforge(ann, List.of(), null).ok());
    when(loot.kit()).thenReturn(kit);
    when(lockers.locker(ann)).thenReturn(null);
    assertFalse(rewards.reforge(ann, List.of(), null).ok());
  }

  private static ItemStack taggedItem(Material mat, String rarity, int tier, String setId) {
    ItemStack it = new ItemStack(mat);
    LootTags.write(it, rarity, tier);
    if (setId != null) {
      GearTags.write(it, new GearTags.Piece(setId, GearSet.Kind.ARMOUR, 1.5));
    }
    return it;
  }

  private static ItemStack namedItem(Material mat, String rarity, int tier, String setId, String name) {
    ItemStack it = spy(taggedItem(mat, rarity, tier, setId));
    doReturn(Component.text(name)).when(it).effectiveName();
    return it;
  }
}
