package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.databind.JsonNode;
import com.scout.backend.domain.availability.WeeklyAvailability;
import com.scout.backend.domain.availability.WeeklyAvailability.Interval;
import com.scout.backend.domain.swipe.SwipeRepository.ProfileDetails;
import java.time.*;
import java.time.format.*;
import java.util.*;

/** A viewer-local display projection. Never serialize the peer's weekly schedule. */
public record AvailabilityOverlap(String id, Parameters parameters) implements SwipeComponents.Node {
    public String item() { return "AvailabilityOverlap"; }
    public record Segment(int start, int end) {}
    public record Day(int day, String label, String summary, List<String> scaleLabels,
                      List<Segment> viewer, List<Segment> player, List<Segment> both) {}
    public record Parameters(String eyebrow, String title, String bestFit, String hint,
                             String viewerLabel, String playerLabel, String bothLabel,
                             int selectedDay, List<Day> days) {}
    private record Window(int start, int end) {
        Segment scaled() { return new Segment((int)Math.round(start / 86.4), (int)Math.round(end / 86.4)); }
        String compact() {
            return "%02d:%02d–%02d:%02d".formatted(start/3600,start/60%60,end/3600,end/60%60);
        }
        String label() {
            return time(start, start/43200 != end/43200) + "–" + time(end,true);
        }
    }

    public enum Mode {
        NONE, SHARED, PUBLISHED;

        public static Mode from(List<String> headers) {
            if (headers.equals(List.of("week-v2"))) return PUBLISHED;
            return headers.equals(List.of("week-v1")) ? SHARED : NONE;
        }
    }

    static AvailabilityOverlap compose(ProfileDetails details, Mode mode) {
        boolean published = mode == Mode.PUBLISHED && (details == null || details.weekVisible());
        ZoneId zone = details != null && details.viewerZone() != null ? details.viewerZone() : ZoneId.of("UTC");
        // Chart days start at viewer midnight. Only the next-fit suggestion clips at now.
        var player = details != null && details.profile().availability() != null
            ? details.profile().availability().calendarWeek(details.asOf(), zone)
            : List.<Interval>of();
        var chartOverlap = details == null ? List.<Interval>of()
            : WeeklyAvailability.intersections(details.viewerWindows(), player);
        boolean available = details != null && details.viewerZone() != null;
        var days = new ArrayList<Day>();
        int selected = 1;
        String best = available ? "No shared time in the next seven days" : "Add availability to compare times";
        if (available && !details.overlap().isEmpty()) {
            var first = details.overlap().getFirst().start().atZone(details.viewerZone());
            selected = first.getDayOfWeek().getValue();
            var next = segments(List.of(details.overlap().getFirst()), zone, first.getDayOfWeek());
            if (!next.isEmpty()) best = "Next fit · " + first.getDayOfWeek().getDisplayName(TextStyle.SHORT, Locale.US)
                + ", " + next.getFirst().label();
        }
        if (published && (details == null || details.overlap().isEmpty())) {
            best = player.isEmpty() ? "No published hours this week" :
                available ? "No shared time in the next seven days" : "Add availability to compare times";
            if (!player.isEmpty()) selected = player.getFirst().start().atZone(zone).getDayOfWeek().getValue();
        }
        for (var weekday : DayOfWeek.values()) {
            var viewer = available ? segments(details.viewerWindows(),details.viewerZone(),weekday) : List.<Window>of();
            var shared = available ? segments(chartOverlap,zone,weekday) : List.<Window>of();
            String label = weekday.getDisplayName(TextStyle.SHORT,Locale.US);
            String summary = !available ? "Availability unavailable" : shared.isEmpty() ? "No shared time" :
                label + " · " + shared.stream().limit(3).map(Window::label)
                    .collect(java.util.stream.Collectors.joining(" · "));
            var displayed = published ? segments(player,zone,weekday) : shared;
            if (published) {
                summary = displayed.isEmpty() ? "No published hours" :
                    label + " · " + displayed.stream().map(Window::label)
                        .collect(java.util.stream.Collectors.joining(", "));
                if (summary.length() > 240)
                    summary = label + " · " + displayed.stream().map(Window::compact)
                        .collect(java.util.stream.Collectors.joining(", "));
            }
            var both = shared.stream().map(Window::scaled).toList();
            days.add(new Day(weekday.getValue(),label,summary,
                List.of("12 AM","12 PM","12 AM"),viewer.stream().map(Window::scaled).toList(),displayed.stream().map(Window::scaled).toList(),both));
        }
        int count = days.stream().mapToInt(d -> d.both().size()).sum();
        if (count > 0 && details.overlap().isEmpty()) {
            best = "No upcoming shared time this week";
            selected = chartOverlap.getFirst().start().atZone(zone).getDayOfWeek().getValue();
        }
        return new AvailabilityOverlap("profile.availability", new Parameters("AVAILABILITY OVERLAP",
            published && player.isEmpty() ? "No published hours" : available ? count + (count == 1 ? " shared window" : " shared windows") : "Availability unavailable",best,
            published || available ? "Swipe through days · " + zone.getId() : "Set your weekly hours in Profile.",
            "You","Player","Both",selected,days));
    }

    private static String time(int seconds, boolean suffix) {
        String pattern = (seconds % 3600 == 0 ? "h" : "h:mm") + (suffix ? " a" : "");
        return LocalTime.MIDNIGHT.plusSeconds(seconds).format(DateTimeFormatter.ofPattern(pattern, Locale.US));
    }

    private static List<Window> segments(List<Interval> intervals, ZoneId zone, DayOfWeek day) {
        var result = new ArrayList<Window>();
        for (var interval : intervals) {
            var cursor = interval.start();
            while (cursor.isBefore(interval.end())) {
                var local = cursor.atZone(zone);
                var midnight = local.toLocalDate().plusDays(1).atStartOfDay(zone).toInstant();
                var end = midnight.isBefore(interval.end()) ? midnight : interval.end();
                var transition = zone.getRules().nextTransition(cursor);
                if (transition != null && transition.getInstant().isBefore(end)) end = transition.getInstant();
                if (local.getDayOfWeek() == day) {
                    int start = local.toLocalTime().toSecondOfDay();
                    long stop = start + Duration.between(cursor,end).getSeconds();
                    int a = (int)Math.round(start / 86.4), b = (int)Math.round(stop / 86.4);
                    if (a < b) result.add(new Window(start,(int)stop));
                }
                cursor = end;
            }
        }
        result.sort(Comparator.comparingInt(Window::start));
        var merged = new ArrayList<Window>();
        for (var s : result) {
            if (!merged.isEmpty() && merged.getLast().scaled().end() >= s.scaled().start()) {
                var previous = merged.removeLast();
                merged.add(new Window(previous.start(),Math.max(previous.end(),s.end())));
            } else if (merged.size() < 16) merged.add(s);
        }
        return List.copyOf(merged);
    }

    static void validate(JsonNode parameters, Mode mode) {
        if (mode == Mode.NONE) throw new IllegalArgumentException("Unexpected availability");
        if (parameters.path("days").size()!=7 || parameters.path("selectedDay").asInt()<1
                || parameters.path("selectedDay").asInt()>7) throw new IllegalArgumentException("Invalid availability week");
        int weekday = 1;
        for (var day : parameters.path("days")) {
            if (day.path("day").asInt()!=weekday++ || (mode == Mode.SHARED && !day.path("player").equals(day.path("both"))))
                throw new IllegalArgumentException("Invalid shared day");
            for (String key : List.of("viewer","player","both")) {
                if (day.path(key).size()>16) throw new IllegalArgumentException("Too many windows");
                int previous = -1;
                for (var segment : day.path(key)) {
                    int start = segment.path("start").asInt(), end = segment.path("end").asInt();
                    if (start <= previous || start >= end || end > 1000) throw new IllegalArgumentException("Invalid availability interval");
                    if ("both".equals(key)) for (String owner : List.of("viewer","player")) {
                        boolean contained = false;
                        for (var own : day.path(owner))
                            if (own.path("start").asInt() <= start && own.path("end").asInt() >= end) contained = true;
                        if (!contained) throw new IllegalArgumentException("Shared time outside published hours");
                    }
                    previous = end;
                }
            }
        }
    }
}
