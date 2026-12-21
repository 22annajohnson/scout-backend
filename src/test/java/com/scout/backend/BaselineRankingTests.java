package com.scout.backend;

import com.scout.backend.domain.availability.WeeklyAvailability;
import com.scout.backend.domain.availability.WeeklyAvailability.*;
import com.scout.backend.domain.profile.ProfileDraft;
import com.scout.backend.domain.swipe.BaselineRanking.*;
import static com.scout.backend.domain.swipe.BaselineRanking.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class BaselineRankingTests {
    private ProfileDraft profile(boolean filled) {
        return new ProfileDraft("Player",27,"pickleball",List.of(),"",filled?"confident":null,
            filled?"challenge":null,filled?Set.of("pickupGames"):Set.of(),null,
            filled?new WeeklyAvailability(ZoneId.of("UTC"),List.of(new Window(1,0,60,false))):null);
    }
    @Test void missingEvidenceIsNeutralAndDoesNotInventAHeadline() {
        var result = evaluate(profile(false),profile(true),List.of());
        assertThat(result.score()).isEqualTo(.5);
        assertThat(result.headline()).isEqualTo("A new player to discover");
        assertThat(page(List.of(),5)).isEmpty();
    }
    @Test void strongestScheduleWinsBeforePagingAndDecidedPlayersFallOut() {
        var player = profile(true);
        var similar = evaluate(player,player,List.of());
        assertThat(similar.headline()).isEqualTo("Similar play style");
        var shared = evaluate(player,player,List.of(new Interval(Instant.EPOCH,Instant.EPOCH.plusSeconds(3600))));
        assertThat(shared.headline()).isEqualTo("Schedules line up");
        assertThat(shared.skill()).isLessThan(1);
        var pool = new ArrayList<Entry>();
        for (int i=1;i<=12;i++) pool.add(new Entry(new UUID(0,i),i,similar));
        var far = new Entry(new UUID(0,13),14,shared);
        pool.add(far);
        pool.add(far);
        var first = page(pool,10);
        assertThat(first).hasSize(10).doesNotHaveDuplicates().startsWith(far.id());
        pool.removeIf(e -> first.contains(e.id()));
        assertThat(page(pool,10)).hasSize(3).doesNotContainAnyElementsOf(first);
    }
    @Test void boundedPagesKeepLateWinnersAndMatchFullRanking() {
        var player = profile(true);
        var ordinary = evaluate(player,player,List.of());
        var aligned = evaluate(player,player,List.of(new Interval(Instant.EPOCH,Instant.EPOCH.plusSeconds(3600))));
        var pool = new ArrayList<Entry>();
        for(int i=1;i<=2000;i++) pool.add(new Entry(new UUID(0,i),i/4,i==2000?aligned:ordinary));
        for(int limit:List.of(5,10)) {
            var best = new TopPage<UUID>(limit);
            for(var item:pool) {
                best.offer(item,item.id());
                assertThat(best.values()).hasSizeLessThanOrEqualTo(limit);
            }
            assertThat(best.values()).isEqualTo(page(pool,limit)).startsWith(pool.getLast().id());
        }
    }

    @Test void coldStartUsesDistanceThenStableIdentity() {
        var neutral = evaluate(profile(false),profile(true),List.of());
        var a = new Entry(new UUID(0,1),3,neutral);
        var b = new Entry(new UUID(0,2),3,neutral);
        var c = new Entry(new UUID(0,3),1,neutral);
        for(var pool:List.of(List.of(b,c,a),List.of(a,b,c)))
            assertThat(page(pool,5)).containsExactly(c.id(),a.id(),b.id());
    }
}
