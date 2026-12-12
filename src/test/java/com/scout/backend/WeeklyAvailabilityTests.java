package com.scout.backend;

import com.scout.backend.domain.availability.WeeklyAvailability;
import com.scout.backend.domain.availability.WeeklyAvailability.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class WeeklyAvailabilityTests {
    private WeeklyAvailability schedule(String zone, Window... windows) {
        return new WeeklyAvailability(ZoneId.of(zone), List.of(windows));
    }
    @Test void mergesOverlapAdjacencyAndSplitsExplicitWeekWrap() {
        var value = schedule("America/New_York", new Window(1,540,600,false),new Window(1,570,660,false),
            new Window(1,660,720,false),new Window(7,1380,60,true));
        assertThat(value.windows()).containsExactly(new Window(1,0,60,false),new Window(1,540,720,false),new Window(7,1380,1440,false));
        assertThat(new WeeklyAvailability(value.zone(),value.windows())).isEqualTo(value);
    }
    @Test void rejectsBadRangesInsteadOfInferringOvernight() {
        for(var window:List.of(new Window(1,540,540,false),new Window(1,600,540,false),new Window(1,541,600,false),
            new Window(0,540,600,false),new Window(1,600,660,true),new Window(1,600,600,true)))
            assertThatThrownBy(()->schedule("America/New_York",window)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->schedule("+02:00")).isInstanceOf(IllegalArgumentException.class);
        assertThat(schedule("America/New_York").windows()).isEmpty();
    }
    @Test void intersectsActualInstantsAcrossZonesAndNeverInventsEmptyAvailability() {
        var viewer=schedule("America/New_York",new Window(1,540,660,false));
        var peer=schedule("America/Los_Angeles",new Window(1,420,540,false));
        var now=Instant.parse("2026-12-14T00:00:00Z");
        assertThat(viewer.overlap(peer,now)).containsExactly(new Interval(Instant.parse("2026-12-14T15:00:00Z"),Instant.parse("2026-12-14T16:00:00Z")));
        assertThat(viewer.overlap(schedule("America/Los_Angeles"),now)).isEmpty();
    }
    @Test void skipsSpringGapAndCoversRepeatedFallClockInterval() {
        var gap=schedule("America/New_York",new Window(7,150,210,false));
        assertThat(gap.overlap(gap,Instant.parse("2026-03-08T05:00:00Z"))).isEmpty();
        var repeated=schedule("America/New_York",new Window(7,75,105,false));
        assertThat(repeated.overlap(repeated,Instant.parse("2026-11-01T04:00:00Z")))
            .containsExactly(new Interval(Instant.parse("2026-11-01T05:15:00Z"),Instant.parse("2026-11-01T06:45:00Z")));
    }
    @Test void clipsToNowAndSevenViewerCalendarDays() {
        var daily=new WeeklyAvailability(ZoneId.of("Asia/Tokyo"),java.util.stream.IntStream.rangeClosed(1,7)
            .mapToObj(day->new Window(day,0,1440,false)).toList());
        var now=Instant.parse("2026-12-12T01:00:00Z");
        assertThat(daily.overlap(daily,now)).containsExactly(new Interval(now,Instant.parse("2026-12-18T15:00:00Z")));
    }
}
