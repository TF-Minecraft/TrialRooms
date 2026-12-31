package net.tfminecraft.trialrooms.dungeon.run;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.tfminecraft.trialrooms.Texts;
import net.tfminecraft.tlibs.feedback.Message;
import net.kyori.adventure.text.Component;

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
    List<Message> summary(long millis, Component outcome, Map<UUID, String> names, Map<UUID, Double> dealt) {
        List<Message> lines = new ArrayList<>();
        lines.add(Texts.list("summary.header", "time", Records.time(millis), "outcome", outcome));
        names.forEach((id, name) -> {
            Tally t = get(id);
            lines.add(Texts.list("summary.member", "player", name, "kills", t.kills,
                    "dealt", Math.round(dealt.getOrDefault(id, 0.0)), "taken", Math.round(t.taken),
                    "falls", some("summary.falls", t.downs), "revives", some("summary.revives", t.revives)));
        });
        return lines;
    }

    /** A part of a member's line that is left out at nought. */
    private static Component some(String key, int count) {
        return count > 0 ? Texts.part(key, "count", count) : Component.empty();
    }

    /** A member's run as lifetime totals: one run, a win or not, and their numbers. */
    Records.Lifetime lifetime(UUID id, boolean won, double dealt) {
        Tally t = get(id);
        return new Records.Lifetime(1, won ? 1 : 0, t.kills, Math.round(dealt), Math.round(t.taken), t.downs,
                t.revives);
    }
}
