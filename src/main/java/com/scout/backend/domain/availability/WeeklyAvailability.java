package com.scout.backend.domain.availability;

import java.time.*;
import java.util.*;

/** Recurring wall-clock availability; missing schedules are represented outside this value. */
public record WeeklyAvailability(ZoneId zone, List<Window> windows) {
    public record Window(int day, int startMinute, int endMinute, boolean endsNextDay) {}
    public record Interval(Instant start, Instant end) {}
    private record Span(int start, int end) {}

    public WeeklyAvailability {
        Objects.requireNonNull(zone);
        if (!ZoneId.getAvailableZoneIds().contains(zone.getId())) throw new IllegalArgumentException("IANA time zone required");
        windows = normalize(windows);
    }

    private static List<Window> normalize(List<Window> input) {
        if (input == null || input.size() > 56) throw new IllegalArgumentException("Too many ranges");
        var counts = new int[7];
        var spans = new ArrayList<Span>();
        for (var range : input) {
            if (range == null || range.day < 1 || range.day > 7 || ++counts[range.day - 1] > 8
                || range.startMinute < 0 || range.startMinute >= 1440 || range.endMinute < 0 || range.endMinute > 1440
                || range.startMinute % 15 != 0 || range.endMinute % 15 != 0)
                throw new IllegalArgumentException("Invalid range");
            int duration = range.endMinute - range.startMinute + (range.endsNextDay ? 1440 : 0);
            if (duration <= 0 || duration > 1440 || (range.endsNextDay && (duration == 1440 || range.endMinute > range.startMinute)))
                throw new IllegalArgumentException("Invalid overnight range");
            int start = (range.day - 1) * 1440 + range.startMinute;
            int end = start + duration;
            if (end > 10080) { spans.add(new Span(start, 10080)); spans.add(new Span(0, end - 10080)); }
            else spans.add(new Span(start, end));
        }
        spans.sort(Comparator.comparingInt(Span::start));
        var merged = new ArrayList<Span>();
        for (var span : spans) {
            if (!merged.isEmpty() && merged.getLast().end >= span.start) {
                var previous = merged.removeLast(); merged.add(new Span(previous.start, Math.max(previous.end, span.end)));
            } else merged.add(span);
        }
        // Canonical days split at midnight, avoiding implicit overnight or week-wrap interpretation.
        var result = new ArrayList<Window>();
        for (var span : merged) for (int start = span.start; start < span.end;) {
            int end = Math.min(span.end, (start / 1440 + 1) * 1440);
            result.add(new Window(start / 1440 + 1, start % 1440, end - (start / 1440) * 1440, false));
            start = end;
        }
        Arrays.fill(counts, 0);
        for (var range : result) if (++counts[range.day - 1] > 8)
            throw new IllegalArgumentException("Too many normalized ranges in a day");
        return List.copyOf(result);
    }

    public List<Interval> overlap(WeeklyAvailability peer, Instant now) {
        Objects.requireNonNull(peer); Objects.requireNonNull(now);
        LocalDate first = now.atZone(zone).toLocalDate();
        Instant until = first.plusDays(7).atStartOfDay(zone).toInstant();
        return intersections(expand(now, until), peer.expand(now, until));
    }

    public static List<Interval> intersections(List<Interval> mine, List<Interval> theirs) {
        var intersections = new ArrayList<Interval>();
        for (var left : mine) for (var right : theirs) {
            Instant start = left.start.isAfter(right.start) ? left.start : right.start;
            Instant end = left.end.isBefore(right.end) ? left.end : right.end;
            if (Duration.between(start, end).compareTo(Duration.ofMinutes(15)) >= 0)
                intersections.add(new Interval(start, end));
        }
        return merge(intersections);
    }

    public List<Interval> calendarWeek(Instant now, ZoneId displayZone) {
        var midnight = now.atZone(displayZone).toLocalDate().atStartOfDay(displayZone).toInstant();
        return upcoming(midnight, displayZone);
    }

    public List<Interval> upcoming(Instant now) {
        return upcoming(now, zone);
    }

    public List<Interval> upcoming(Instant now, ZoneId displayZone) {
        return expand(now, now.atZone(displayZone).toLocalDate().plusDays(7).atStartOfDay(displayZone).toInstant());
    }

    private List<Interval> expand(Instant from, Instant until) {
        var result = new ArrayList<Interval>();
        LocalDate first = from.atZone(zone).toLocalDate().minusDays(1);
        LocalDate last = until.atZone(zone).toLocalDate().plusDays(1);
        for (LocalDate date = first; !date.isAfter(last); date = date.plusDays(1)) {
            for (var window : windows) {
                if (date.getDayOfWeek().getValue() != window.day) continue;
                Instant start = boundary(date.atStartOfDay().plusMinutes(window.startMinute), true);
                Instant end = boundary(date.atStartOfDay().plusMinutes(window.endMinute), false);
                // Never silently shift an unavailable clock time into a different promised time.
                if (start == null || end == null) continue;
                if (start.isBefore(from)) start = from;
                if (end.isAfter(until)) end = until;
                if (start.isBefore(end)) result.add(new Interval(start, end));
            }
        }
        return merge(result);
    }

    private Instant boundary(LocalDateTime local, boolean start) {
        var offsets = zone.getRules().getValidOffsets(local);
        if (offsets.isEmpty()) return null;
        return local.toInstant(offsets.get(start ? 0 : offsets.size() - 1));
    }
    private static List<Interval> merge(List<Interval> input) {
        input.sort(Comparator.comparing(Interval::start));
        var result = new ArrayList<Interval>();
        for (var interval : input) {
            if (!result.isEmpty() && !result.getLast().end.isBefore(interval.start)) {
                var previous = result.removeLast();
                result.add(new Interval(previous.start, previous.end.isAfter(interval.end) ? previous.end : interval.end));
            } else result.add(interval);
        }
        return List.copyOf(result);
    }
}
