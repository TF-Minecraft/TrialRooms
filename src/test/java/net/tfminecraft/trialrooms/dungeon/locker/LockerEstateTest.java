package net.tfminecraft.trialrooms.dungeon.locker;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.logging.Logger;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

import net.tfminecraft.tlibs.character.CharacterRef;
import net.tfminecraft.tlibs.character.estate.EstateDecision;
import net.tfminecraft.tlibs.character.estate.EstateParticipant;
import net.tfminecraft.tlibs.character.estate.Outcome;
import net.tfminecraft.tlibs.character.estate.Recipient;

class LockerEstateTest {

  @TempDir Path temp;
  ServerMock server;
  Plugin plugin;
  LockerServiceTest.FakeCodec codec = new LockerServiceTest.FakeCodec();
  LockerStore store;
  LockerService lockers;
  LockerEstate estate;
  PlayerMock ann, bob;
  String playing;
  CharacterRef dead, heir;
  final UUID death = UUID.randomUUID();
  boolean guard = true;

  @BeforeEach
  void setUp() {
    server = MockBukkit.mock();
    plugin = MockBukkit.createMockPlugin();
    store = new LockerStore(temp, Logger.getLogger("estate-test"));
    ann = server.addPlayer("Ann");
    bob = server.addPlayer("Bob");
    dead = new CharacterRef(ann.getUniqueId(), UUID.randomUUID());
    heir = new CharacterRef(bob.getUniqueId(), UUID.randomUUID());
    playing = dead.characterId().toString();
    lockers = service();
    estate = estate();
  }

  @AfterEach
  void tearDown() {
    MockBukkit.unmock();
  }

  LockerService service() {
    return new LockerService(plugin, store, codec,
        p -> p.getName().equals("Ann") ? playing : heir.characterId().toString(), p -> {});
  }

  LockerEstate estate() {
    LockerEstate e = new LockerEstate(lockers, Logger.getLogger("estate-test"));
    e.guard = d -> guard;
    return e;
  }

  EstateDecision decision(Recipient property, long revision) {
    return new EstateDecision(death, dead, Optional.of(Instant.EPOCH), Instant.EPOCH, Optional.empty(), Optional.empty(),
        Optional.empty(), Recipient.FROZEN, property, Recipient.FROZEN, Recipient.SENDER, revision);
  }

  EstateDecision toHeir() {
    return decision(Recipient.character(heir), 0);
  }

  /** Ann wears a loadout over her own sword, is owed bread, logs out and never plays that character again. */
  void leavesInALoadout() {
    String sword = lockers.add(ann, LockerServiceTest.named(Material.DIAMOND_SWORD, "Rime Edge"));
    Locker l = lockers.locker(ann);
    l.assign(0, 0, sword);
    lockers.owe(l, new ItemStack(Material.BREAD, 3));
    ann.getInventory().setItem(0, LockerServiceTest.named(Material.IRON_SWORD, "own sword"));
    assertEquals(LockerService.Result.DONE, lockers.wear(ann, 0));
    lockers.forget(ann);
    playing = null;
  }

  Locker of(CharacterRef who) throws Exception {
    return store.read(who.ownerId(), who.characterId().toString());
  }

  long owns(PlayerMock p, Material m) {
    return p.getInventory().all(m).values().stream().mapToInt(ItemStack::getAmount).sum();
  }

  @Test
  void ownItemsOfADeadCharacterGoToTheHeirOnce() throws Exception {
    leavesInALoadout();
    Outcome.Done done = assertInstanceOf(Outcome.Done.class, estate.settle(toHeir()));
    assertEquals(Map.of("items", 2), done.counts());
    assertTrue(of(dead).own().isEmpty());
    assertEquals(-1, of(dead).worn());
    assertEquals(1, of(dead).items().size(), "dungeon items stay with the dead");
    assertEquals(Outcome.done(), estate.settle(toHeir()), "nothing left to move");
    lockers.settle(bob, false);
    assertEquals(1, owns(bob, Material.IRON_SWORD));
    assertEquals(3, owns(bob, Material.BREAD));
    lockers.settle(bob, false);
    assertEquals(1, owns(bob, Material.IRON_SWORD));
  }

  @Test
  void anHeirPlayingRightNowGetsThemToo() throws Exception {
    leavesInALoadout();
    Locker open = lockers.locker(bob); // (in memory: the file alone would be overwritten by the next save)
    estate.settle(toHeir());
    assertEquals(2, open.owed().size());
    assertSame(open, lockers.locker(bob));
  }

  @Test
  void aStopHalfwayNeitherLosesNorDoublesAnything() throws Exception {
    leavesInALoadout();
    Path deadFile = store.file(dead.ownerId(), dead.characterId().toString());
    Path heirFile = store.file(heir.ownerId(), heir.characterId().toString());
    // the note can't be written
    Path tmp = deadFile.resolveSibling(deadFile.getFileName() + ".tmp");
    Files.createDirectories(tmp);
    assertInstanceOf(Outcome.Retry.class, estate.settle(toHeir()));
    assertFalse(Files.exists(heirFile));
    Files.delete(tmp);
    // the heir's locker can't be written (theirs is in memory: it must be as before)
    Locker open = lockers.locker(bob);
    lockers.owe(open, new ItemStack(Material.APPLE));
    Path heirTmp = heirFile.resolveSibling(heirFile.getFileName() + ".tmp");
    Files.createDirectories(heirTmp);
    assertInstanceOf(Outcome.Retry.class, estate.settle(toHeir()));
    assertEquals(1, open.owed().size());
    assertTrue(open.inherited().isEmpty());
    Files.delete(heirTmp);
    // the heir has them, but the dead character's locker was not cleared before the stop
    byte[] noted = Files.readAllBytes(deadFile);
    assertInstanceOf(Outcome.Done.class, estate.settle(toHeir()));
    Files.write(deadFile, noted);
    lockers = service();
    estate = estate();
    // meanwhile the decision names somebody else: whoever got them keeps them
    CharacterRef other = new CharacterRef(UUID.randomUUID(), UUID.randomUUID());
    assertInstanceOf(Outcome.Done.class, estate.settle(decision(Recipient.character(other), 1)));
    assertEquals(3, of(heir).owed().size());
    assertTrue(of(other).own().isEmpty());
    assertTrue(of(dead).own().isEmpty());
  }

  @Test
  void clearingThatFailsIsTriedAgain() throws Exception {
    leavesInALoadout();
    playing = dead.characterId().toString(); // (still online: the locker in memory must not look handed over)
    LockerStore failing = new LockerStore(temp, Logger.getLogger("estate-test")) {
      int writes;

      @Override
      public boolean write(UUID player, String character, Locker locker) {
        return ++writes != 3 && super.write(player, character, locker);
      }
    };
    store = failing;
    lockers = service();
    estate = estate();
    Locker open = lockers.locker(ann);
    assertInstanceOf(Outcome.Retry.class, estate.settle(toHeir()));
    assertEquals(2, open.own().size());
    assertEquals(0, open.worn());
    assertEquals(Map.of("items", 2), assertInstanceOf(Outcome.Done.class, estate.settle(toHeir())).counts());
    assertEquals(2, of(heir).owed().size());
    assertTrue(of(dead).own().isEmpty());
  }

  @Test
  void whatCouldNotBeSavedYetIsHandedOverFromMemory() throws Exception {
    leavesInALoadout();
    playing = dead.characterId().toString();
    Locker l = lockers.locker(ann);
    lockers.owe(l, new ItemStack(Material.APPLE));
    Path deadFile = store.file(dead.ownerId(), playing);
    Path tmp = deadFile.resolveSibling(deadFile.getFileName() + ".tmp");
    Files.createDirectories(tmp);
    assertFalse(lockers.saveLocker(ann, l));
    playing = UUID.randomUUID().toString(); // (the player goes on as another character)
    assertNotNull(lockers.locker(ann));
    Files.delete(tmp);
    assertEquals(Map.of("items", 3), assertInstanceOf(Outcome.Done.class, estate.settle(toHeir())).counts());
    assertEquals(3, of(heir).owed().size());
    assertTrue(of(dead).own().isEmpty());
  }

  @Test
  void itemsThatReachADeadHeirLateGoOnToTheirHeir() throws Exception {
    leavesInALoadout();
    assertInstanceOf(Outcome.Done.class, estate.settle(toHeir()));
    Locker late = of(dead); // (an older estate credits the dead character only now)
    late.owe(codec.encode(new ItemStack(Material.APPLE)));
    store.write(dead.ownerId(), dead.characterId().toString(), late);
    assertEquals(Map.of("items", 1), assertInstanceOf(Outcome.Done.class, estate.settle(toHeir())).counts());
    assertEquals(3, of(heir).owed().size());
    assertTrue(of(dead).own().isEmpty());
  }

  @Test
  void whatCantBeMovedStaysForNow() throws Exception {
    assertEquals(Outcome.done(), estate.settle(toHeir()), "never in a dungeon");
    leavesInALoadout();
    assertEquals(Outcome.done(), estate.settle(decision(Recipient.FROZEN, 0)));
    guard = false;
    assertInstanceOf(Outcome.Retry.class, estate.settle(toHeir()));
    guard = true;
    assertEquals(2, of(dead).own().size());
    // a damaged file is staff's: the backup may be behind
    Path deadFile = store.file(dead.ownerId(), dead.characterId().toString());
    byte[] good = Files.readAllBytes(deadFile);
    store.write(dead.ownerId(), dead.characterId().toString(), of(dead));
    Files.writeString(deadFile, "x");
    assertInstanceOf(Outcome.Blocked.class, estate.settle(toHeir()));
    Files.writeString(deadFile.resolveSibling(deadFile.getFileName() + ".prev"), "x");
    assertInstanceOf(Outcome.Blocked.class, estate.settle(toHeir()));
    Files.write(deadFile, good);
    String to = heir.characterId().toString();
    store.write(heir.ownerId(), to, new Locker());
    store.write(heir.ownerId(), to, of(heir));
    Files.writeString(store.file(heir.ownerId(), to), "x");
    assertInstanceOf(Outcome.Blocked.class, estate.settle(toHeir()));
    assertEquals(2, of(dead).own().size());
  }

  @Test
  void settlesDecidedEstatesAndReportsOnlyChanges() {
    LockerEstate started = LockerEstate.start(plugin, lockers);
    assertSame(started, server.getServicesManager().load(EstateParticipant.class));
    assertEquals("trialrooms", started.id());
    EstateDecision broken = decision(Recipient.FROZEN, 5), skipped = decision(Recipient.FROZEN, 6);
    List<Outcome> reports = new ArrayList<>();
    estate.guard = d -> {
      if (d == broken) {
        throw new IllegalStateException("service failed");
      }
      return d != skipped;
    };
    estate.decided = () -> List.of(broken, skipped, toHeir());
    boolean[] received = {false};
    estate.reporter = (id, participant, revision, outcome) -> {
      reports.add(outcome);
      return received[0];
    };
    estate.reconcile();
    received[0] = true;
    estate.reconcile();
    estate.reconcile();
    assertEquals(List.of(Outcome.done(), Outcome.done()), reports, "again until it was received, then only changes");
  }
}
