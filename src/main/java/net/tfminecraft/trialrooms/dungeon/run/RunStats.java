package net.tfminecraft.trialrooms.dungeon.run;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What each member did in one run: for the summary at its end, the run log and lifetime totals. */
final class RunStats {

    /** One member's numbers. */
    static final class Tally {
        int kills;
        double taken;
        int downs;
        int revives;
    }

    private static final Tally NONE = new Tally();
    private final Map<UUID, Tally> by = new HashMap<>();

    /** A member's tally, to add to. */
    Tally of(UUID id) {
        return by.computeIfAbsent(id, k -> new Tally());
    }

    /** A member's tally, to read (zeros when they did nothing). */
    Tally get(UUID id) {
        return by.getOrDefault(id, NONE);
    }

    /**
     * The summary told at a run's end: its time and outcome, then a line per member.
     *
     * @param names  members by uuid, in the order they entered
     * @param dealt  damage each dealt to the run's enemies
     */
    List<String> summary(long millis, String outcome, Map<UUID, String> names, Map<UUID, Double> dealt) {
        List<String> lines = new ArrayList<>();
        lines.add("§6Run summary §7· §f" + Records.time(millis) + " §7· " + outcome);
        names.forEach((id, name) -> {
            Tally t = get(id);
            StringBuilder b = new StringBuilder("§f").append(name).append("§7: §f").append(t.kills)
                    .append(t.kills == 1 ? "§7 kill, §f" : "§7 kills, §f").append(Math.round(dealt.getOrDefault(id, 0.0)))
                    .append("§7 dealt, §f").append(Math.round(t.taken)).append("§7 taken");
            if (t.downs > 0) {
                b.append(", §f").append(t.downs).append(t.downs == 1 ? "§7 fall" : "§7 falls");
            }
            if (t.revives > 0) {
                b.append(", §f").append(t.revives).append(t.revives == 1 ? "§7 revive" : "§7 revives");
            }
            lines.add(b.toString());
        });
        return lines;
    }

    /** A member's run as lifetime totals: one run, a win or not, and their numbers. */
    Records.Lifetime lifetime(UUID id, boolean won, double dealt) {
        Tally t = get(id);
        return new Records.Lifetime(1, won ? 1 : 0, t.kills, Math.round(dealt), Math.round(t.taken), t.downs,
                t.revives);
    }
}
