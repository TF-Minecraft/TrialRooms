package net.tfminecraft.trialrooms.dungeon.locker;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.logging.Logger;

import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;

import net.tfminecraft.tlibs.character.CharacterRef;
import net.tfminecraft.tlibs.character.estate.EstateDecision;
import net.tfminecraft.tlibs.character.estate.EstateParticipant;
import net.tfminecraft.tlibs.character.estate.Estates;
import net.tfminecraft.tlibs.character.estate.Outcome;

/**
 * The {@code trialrooms} estate participant. While a loadout is worn, a character's own items are only
 * in their locker; if that character ends (they logged out in a run and never play again), those items
 * and any still owed to them go to the heir, who gets them like owed items of their own. Dungeon items,
 * marks and supplies stay with the dead character.
 *
 * <p>Two files change, so each step can be repeated after a stop: the dead character's locker first
 * notes who inherits, the heir's locker takes the items together with that transfer's id, and only then
 * are they (and the note) cleared from the dead character's. Items that reach a dead character later,
 * from an estate that took longer, are a transfer of their own.
 */
public final class LockerEstate implements EstateParticipant {

    static final String ID = "trialrooms";
    private static final long HOUR_TICKS = 20L * 60 * 60;

    interface Reporter {
        boolean report(UUID deathId, String participantId, long revision, Outcome outcome);
    }

    private final LockerService lockers;
    private final Logger log;
    Predicate<EstateDecision> guard = Estates::guardHolds;
    Supplier<List<EstateDecision>> decided = Estates::decided;
    Reporter reporter = Estates::report;
    /** The last outcome reported per death, so the hourly pass reports only changes. */
    private final Map<UUID, Map.Entry<Long, Outcome>> reported = new HashMap<>();

    LockerEstate(LockerService lockers, Logger log) {
        this.lockers = lockers;
        this.log = log;
    }

    /** Registers the participant; it settles what a stop left open on the first tick, then hourly. */
    public static LockerEstate start(Plugin plugin, LockerService lockers) {
        LockerEstate estate = new LockerEstate(lockers, plugin.getLogger());
        plugin.getServer().getServicesManager().register(EstateParticipant.class, estate, plugin, ServicePriority.Normal);
        plugin.getServer().getScheduler().runTaskTimer(plugin, estate::reconcile, 1L, HOUR_TICKS);
        return estate;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Outcome settle(EstateDecision decision) {
        if (!guard.test(decision)) {
            return Outcome.retry("The estate guard does not hold");
        }
        Optional<CharacterRef> recipient = decision.property().character();
        if (recipient.isEmpty()) {
            return Outcome.done(); // (waiting or frozen: the items stay where they are)
        }
        try {
            return move(decision, recipient.get());
        } catch (LockerStore.BrokenLocker e) {
            return Outcome.blocked(e.getMessage());
        }
    }

    private Outcome move(EstateDecision decision, CharacterRef recipient) throws LockerStore.BrokenLocker {
        UUID owner = decision.testator().ownerId();
        String character = decision.testator().characterId().toString();
        String death = decision.deathId().toString();
        Locker dead = lockers.lockerOf(owner, character);
        List<byte[]> own = dead.own();
        if (own.isEmpty()) {
            return Outcome.done();
        }
        if (dead.fromBackup) { // (one save behind: these may have been handed over already)
            return Outcome.blocked("The dungeon locker of the dead character was read from its backup");
        }
        if (!dead.bequest().startsWith(death + " ")) {
            String before = dead.bequest();
            dead.bequest(death + " " + UUID.randomUUID() + " " + recipient.ownerId() + " " + recipient.characterId());
            if (!lockers.saveOf(owner, character, dead)) {
                dead.bequest(before);
                return Outcome.retry("Could not save the dead character's dungeon locker");
            }
        }
        // (whoever was noted first inherits, even if the decision changed after a stop halfway)
        String[] to = dead.bequest().split(" ");
        String transfer = to[1];
        UUID heirOwner = UUID.fromString(to[2]);
        Locker heir = lockers.lockerOf(heirOwner, to[3]);
        if (heir.fromBackup) {
            return Outcome.blocked("The dungeon locker of the heir was read from its backup");
        }
        if (heir.inherited().add(transfer)) {
            List<byte[]> before = List.copyOf(heir.owed());
            own.forEach(heir::owe);
            if (!lockers.saveOf(heirOwner, to[3], heir)) {
                heir.clearOwed();
                before.forEach(heir::owe);
                heir.inherited().remove(transfer);
                return Outcome.retry("Could not save the heir's dungeon locker");
            }
        }
        Runnable undo = dead.clearOwn();
        if (!lockers.saveOf(owner, character, dead)) {
            undo.run(); // (it may be the one in memory: empty there, it would look handed over)
            return Outcome.retry("Could not clear the dead character's dungeon locker");
        }
        log.info("[dungeons] " + own.size() + " own item(s) from the locker of " + owner + "/" + character
                + " went to " + heirOwner + "/" + to[3] + " (estate " + death + ")");
        return Outcome.done(Map.of("items", own.size()), List.of("locker:" + owner + "/" + character));
    }

    /** Settles every decided estate whose guard holds and reports outcomes that changed. */
    void reconcile() {
        for (EstateDecision decision : decided.get()) {
            try { // (one estate that fails never stops the others)
                if (!guard.test(decision)) {
                    continue;
                }
                Outcome outcome = settle(decision);
                Map.Entry<Long, Outcome> last = Map.entry(decision.revision(), outcome);
                if (!last.equals(reported.get(decision.deathId()))
                        && reporter.report(decision.deathId(), ID, decision.revision(), outcome)) {
                    reported.put(decision.deathId(), last);
                }
            } catch (RuntimeException e) {
                log.warning("[dungeons] could not settle the locker of estate " + decision.deathId() + ": " + e);
            }
        }
    }
}
