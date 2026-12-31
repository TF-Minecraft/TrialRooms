package net.tfminecraft.trialrooms.dungeon.run;

import static org.junit.jupiter.api.Assertions.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.tfminecraft.trialrooms.dungeon.run.Records.Clear;

public class RecordsTest {

  @TempDir
  Path temp;

  static Clear clear(long seconds, String... names) {
    return new Clear(seconds * 1000, List.of(names), 7);
  }

  static Clear named(long seconds, String party, String... names) {
    return new Clear(seconds * 1000, List.of(names), 7, party);
  }

  @Test
  void eachDungeonAndDifficultyHasOneBoardForAnyPartySize() {
    File f = temp.resolve("records.yml").toFile();
    Records r = new Records(f, Logger.getLogger("t"));
    assertNull(r.best("delve", "hard"));
    assertEquals(new Records.Placed(1, 1, -1), r.add("delve", "hard", named(300, "Frost Wolves", "Ann"), "2026-W50"));
    assertEquals(1, r.add("delve", "hard", clear(250, "Bo"), "2026-W50").place(), "faster: first");
    assertEquals(3, r.add("delve", "hard", clear(300, "Cy"), "2026-W50").place(), "a tie goes after the earlier clear");
    assertEquals(1, r.add("delve", "hard", clear(200, "Ann", "Bo"), "2026-W50").place(), "a party races everyone");
    assertEquals(1, r.add("delve", null, clear(100, "Di"), "2026-W50").place(), "no difficulty");
    assertEquals(List.of("Ann", "Bo", "Ann", "Cy"), r.top("delve", "hard").stream().map(c -> c.names().getFirst()).toList());
    assertEquals(List.of(), r.top("delve", "normal"));
    assertEquals(200_000, r.best("delve", "hard").millis());
    assertEquals(100_000, r.best("delve", null).millis());
    // a party may hold several places; its best is kept apart
    assertEquals(new Records.Placed(3, 3, 300_000), r.add("delve", "hard", named(280, "Frost Wolves", "Ann"), "2026-W50"));
    assertEquals(280_000, r.partyBest("delve", "hard", "frost wolves"), "any case");
    assertEquals(new Records.Placed(6, 6, 280_000), r.add("delve", "hard", named(310, "Frost Wolves", "Ann"), "2026-W50"));
    assertEquals(280_000, r.partyBest("delve", "hard", "Frost Wolves"), "a slower run keeps the best");
    assertEquals(-1, r.partyBest("delve", "hard", ""));
    assertEquals(-1, r.partyBest("delve", "hard", null));
    assertEquals(-1, r.partyBest("delve", "normal", "Frost Wolves"));
    // a board keeps ten; the week's board starts afresh each week
    for (int i = 0; i < 8; i++) {
      r.add("delve", "hard", clear(500 + i, "X" + i), "2026-W50");
    }
    assertEquals(10, r.top("delve", "hard").size());
    assertEquals(new Records.Placed(0, 0, -1), r.add("delve", "hard", clear(900, "Slow"), "2026-W50"), "too slow to stay");
    assertEquals(new Records.Placed(0, 1, -1), r.add("delve", "hard", clear(800, "Next"), "2026-W51"),
        "too slow for all time, first this week");
    assertEquals(List.of(), r.week("delve", "hard", "2026-W50"), "last week's board is gone");
    assertEquals(1, r.week("delve", "hard", "2026-W51").size());
    // kept on disk, with the leaders' last names
    assertNull(r.lastName(java.util.UUID.nameUUIDFromBytes(new byte[] {1})));
    r.lastName(java.util.UUID.nameUUIDFromBytes(new byte[] {1}), "Frost Wolves");
    Records again = new Records(f, Logger.getLogger("t"));
    assertEquals(r.top("delve", "hard"), again.top("delve", "hard"));
    assertEquals(r.week("delve", "hard", "2026-W51"), again.week("delve", "hard", "2026-W51"));
    assertEquals(280_000, again.partyBest("delve", "hard", "Frost Wolves"));
    assertEquals("Frost Wolves", again.lastName(java.util.UUID.nameUUIDFromBytes(new byte[] {1})));
    assertEquals("Frost Wolves", again.top("delve", "hard").get(2).party());
    assertEquals("4:10", Records.time(250_000));
    assertEquals("0:05", Records.time(5_999));
  }

  @Test
  void eachCharacterKeepsTheirDungeonTotals() throws Exception {
    File f = temp.resolve("records.yml").toFile();
    Files.writeString(f.toPath(), """
        lifetime: ["char-a=1,1,10,500,40,1,0", "char-b=1,2", "char-c=x,0,0,0,0,0,0"]
        """);
    Records r = new Records(f, Logger.getLogger("t"));
    assertEquals(new Records.Lifetime(1, 1, 10, 500, 40, 1, 0), r.lifetime("char-a"));
    assertEquals(Records.Lifetime.NONE, r.lifetime("char-b"), "broken lines are skipped");
    assertEquals(Records.Lifetime.NONE, r.lifetime("char-c"));
    r.addLifetimes(java.util.Map.of("char-a", new Records.Lifetime(1, 0, 5, 100, 60, 2, 3),
        "char-d", new Records.Lifetime(1, 0, 1, 2, 3, 4, 5)));
    Records again = new Records(f, Logger.getLogger("t"));
    assertEquals(new Records.Lifetime(2, 1, 15, 600, 100, 3, 3), again.lifetime("char-a"), "added and saved");
    assertEquals(new Records.Lifetime(1, 0, 1, 2, 3, 4, 5), again.lifetime("char-d"));
  }

  @Test
  void oldBoardsMergeAndBrokenRecordsAreSkipped() throws Exception {
    File f = temp.resolve("records.yml").toFile();
    StringBuilder solo = new StringBuilder();
    for (int i = 0; i < 9; i++) {
      solo.append("    - {millis: ").append(6000 + i).append(", names: [S").append(i).append("], at: 1}\n");
    }
    Files.writeString(f.toPath(), """
        boards:
          delve/-/1:
            - {millis: 5000, names: [Ann], at: 1}
            - {millis: x, names: [Bo], at: 2}
            - {millis: 4000, names: Cy, at: 3}
            - {millis: 3000, names: [Di]}
        """ + solo + """
          delve/-/2:
            - {millis: 4500, names: [Ann, Bo], at: 1}
            - {millis: x}
          delve/hard:
            - {millis: 1, names: [A], at: 1, party: The Few}
        bests:
          delve/hard: [the few=1, broken=x]
        """);
    String before = Files.readString(f.toPath());
    Records r = new Records(f, Logger.getLogger("t"));
    assertEquals(before, Files.readString(temp.resolve("records.yml.before-merge")), "the old boards kept as they were");
    r.lastName(java.util.UUID.randomUUID(), "Saves");
    Files.writeString(f.toPath(), before);
    new Records(f, Logger.getLogger("t"));
    assertEquals(before, Files.readString(temp.resolve("records.yml.before-merge")), "an earlier copy stays");
    // if the pre-merge backup fails, saving is paused so legacy entries on disk are never overwritten
    Path sub = Files.createDirectory(temp.resolve("backup-blocked"));
    File bf = sub.resolve("records.yml").toFile();
    Files.writeString(bf.toPath(), before);
    Path blocker = Files.createDirectory(sub.resolve("records.yml.before-merge"));
    Files.writeString(blocker.resolve("keep"), "x");
    Records paused = new Records(bf, Logger.getLogger("t"));
    paused.lastName(java.util.UUID.randomUUID(), "Ignored");
    assertEquals(before, Files.readString(bf.toPath()), "save blocked when backup failed");
    List<Clear> merged = r.top("delve", null);
    assertEquals(10, merged.size(), "one board for every size, ten kept");
    assertEquals(new Clear(4500, List.of("Ann", "Bo"), 1), merged.get(0));
    assertEquals("", new Clear(1000, List.of("Ann"), 1, null).party());
    assertEquals(new Clear(5000, List.of("Ann"), 1), merged.get(1));
    assertEquals("The Few", r.best("delve", "hard").party());
    assertEquals(1, r.partyBest("delve", "hard", "The Few"));
    // a board with a broken name is skipped; a file that can't be read is kept aside, never overwritten
    File named = temp.resolve("named.yml").toFile();
    Files.writeString(named.toPath(), "boards:\n  delve/hard/solo:\n    - {millis: 1, names: [A], at: 1}\n");
    assertNull(new Records(named, Logger.getLogger("t")).best("delve", "hard"));
    File broken = temp.resolve("broken.yml").toFile();
    Files.writeString(broken.toPath(), "boards: [unclosed");
    Records fresh = new Records(broken, Logger.getLogger("t"));
    assertTrue(Files.exists(temp.resolve("broken.yml.broken")), "kept aside");
    assertTrue(fresh.top("delve", null).isEmpty());
    File stuck = temp.resolve("stuck.yml").toFile();
    Files.writeString(stuck.toPath(), "boards: [unclosed");
    Files.createDirectories(temp.resolve("stuck.yml.broken"));
    Files.writeString(temp.resolve("stuck.yml.broken").resolve("in-the-way"), "x");
    assertTrue(new Records(stuck, Logger.getLogger("t")).top("delve", null).isEmpty(),
        "the copy can't be kept aside either: still nothing read, and it says so");
    assertTrue(new Records(temp.resolve("none.yml").toFile(), Logger.getLogger("t")).top("delve", null).isEmpty());
    // the file can't be written: the board still holds the clear
    Path blocked = temp.resolve("blocked");
    Files.createDirectories(blocked.resolve("records.yml.tmp"));
    Records b = new Records(blocked.resolve("records.yml").toFile(), Logger.getLogger("t"));
    assertEquals(1, b.add("delve", null, clear(10, "Ann"), "w").place());
    assertEquals(1, b.top("delve", null).size());
  }
}
