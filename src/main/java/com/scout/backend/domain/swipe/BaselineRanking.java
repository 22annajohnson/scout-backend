package com.scout.backend.domain.swipe;

import com.scout.backend.domain.profile.ProfileDraft;
import com.scout.backend.domain.availability.WeeklyAvailability.Interval;
import java.time.Duration;
import java.util.*;

/** Internal only. Never publish the weights, evidence or numerical pair score. */
public final class BaselineRanking {
    private BaselineRanking() {}
    public static final String VERSION = "singles-v1";

    public record Preferences(String intensity, Set<String> intents) {
        public static Preferences from(ProfileDraft profile) {
            return new Preferences(profile.intensity(), profile.intents());
        }
        double fit(ProfileDraft peer) {
            double intensityFit = intensity == null || peer.intensity() == null ? .5 :
                intensity.equals(peer.intensity()) ? 1 : 0;
            double goals = intents.isEmpty() || peer.intents().isEmpty() ? .5 :
                Collections.disjoint(intents,peer.intents()) ? 0 : 1;
            return (intensityFit + goals) / 2;
        }
    }

    private static double pickleballSkillFit(String viewer, String peer) {
        // Self-reports alone have low confidence. Shrink their contribution toward neutral.
        var levels = List.of("justStarting","gettingComfortable","confident");
        if (viewer == null || peer == null || !levels.contains(viewer) || !levels.contains(peer)) return .5;
        int difference = Math.abs(levels.indexOf(viewer) - levels.indexOf(peer));
        return .5 + .2 * (1 - difference);
    }

    public record Evidence(double schedule, double preferences, double skill, String headline) {
        public double score() { return .60 * schedule + .25 * preferences + .15 * skill; }
    }

    public static Evidence evaluate(ProfileDraft viewer, ProfileDraft peer, List<Interval> overlap) {
        boolean known = viewer.availability() != null && !viewer.availability().windows().isEmpty()
            && peer.availability() != null && !peer.availability().windows().isEmpty();
        long longest = overlap.stream().mapToLong(i -> Duration.between(i.start(),i.end()).toMinutes()).max().orElse(0);
        double schedule = known ? Math.min(1, longest / 60.0) : .5;
        double preferences = Preferences.from(viewer).fit(peer);
        String title = known && longest >= 30 ? "Schedules line up" :
            preferences == 1 ? "Similar play style" : "A new player to discover";
        return new Evidence(schedule,preferences,pickleballSkillFit(viewer.skill(),peer.skill()),title);
    }

    public record Entry(UUID id, double miles, Evidence evidence) {}
    private static final Comparator<Entry> ORDER =
        Comparator.comparingDouble((Entry e) -> e.evidence().score()).reversed()
            .thenComparingDouble(Entry::miles).thenComparing(Entry::id);

    /** The discovery query yields one row per candidate. Keep only the best page. */
    public static final class TopPage<T> {
        private final int limit;
        private final NavigableMap<Entry,T> best = new TreeMap<>(ORDER);

        public TopPage(int limit) {
            if (limit < 1) throw new IllegalArgumentException("Invalid page size");
            this.limit = limit;
        }

        public void offer(Entry entry, T value) {
            if (best.size() == limit && ORDER.compare(entry, best.lastKey()) >= 0) return;
            best.put(entry, value);
            if (best.size() > limit) best.pollLastEntry();
        }

        public List<T> values() { return List.copyOf(best.values()); }
    }

    public static List<UUID> page(Collection<Entry> pool, int limit) {
        return pool.stream().sorted(ORDER).map(Entry::id).distinct().limit(limit).toList();
    }
}
