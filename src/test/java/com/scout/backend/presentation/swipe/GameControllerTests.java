package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scout.backend.infrastructure.swipe.JdbcGameRepository.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class GameControllerTests {
    @Test void proposalsAreClosedAndBounded(){
        String body="""
            {"gameId":"10000000-0000-4000-8000-000000000001","startsAt":"2030-01-01T14:00:00Z","court":"A","durationMinutes":60}
            """;
        assertThat(GameController.parse(body).court()).isEqualTo("A");
        for(var bad:List.of(body.replace("60","29"),body.replace("60","181"),body.replace("60","60.5"),
                body.replace("00Z","01Z"),body.replace("A"," "),body.replace("A","a".repeat(121)),
                body.replace("{","{\"userId\":1,"),body.replace("{","{\"court\":\"B\","),body+"{}"))
            assertThatThrownBy(()->GameController.parse(bad)).hasMessage("invalid_input");
    }

    @Test void sharedStateControlsActionsAndReminderWithoutLeakingIdentities()throws Exception{
        var now=Instant.parse("2030-01-01T00:00:00Z");
        var start=now.plusSeconds(7200);
        for(boolean mine:List.of(true,false))for(String status:List.of("pending","confirmed","declined")){
            var game=new Game(UUID.randomUUID(),start,60,"Court A",mine,status);
            var view=GameController.view(game,now);
            assertThat(view.actions()).isEqualTo(!mine && status.equals("pending")?List.of("accept","decline"):List.of());
            assertThat(view.remindAt()).isEqualTo(status.equals("confirmed")?"2030-01-01T01:00:00Z":null);
            assertThat(GameController.view(game,start).actions()).isEmpty();
            assertThat(GameController.view(game,start).remindAt()).isNull();
            var response=GameController.page(UUID.randomUUID(),UUID.randomUUID(),new Schedule(List.of(game),null));
            assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
            var result=new ObjectMapper().readTree(response.getBody()).path("result");
            assertThat(result.path("copy").size()).isEqualTo(22);
            result.path("copy").forEach(value->assertThat(value.asText()).isNotBlank().hasSizeLessThanOrEqualTo(240));
            assertThat(result.path("free").isNull()).isTrue();
            var fields=new HashSet<String>();
            result.at("/games/0").fieldNames().forEachRemaining(fields::add);
            assertThat(fields).containsExactlyInAnyOrder("gameId","startsAt","durationMinutes","court","fromMe","status","actions","remindAt");
        }
    }
    @Test void changesKeepOnlyOriginalReminderUntilAccepted()throws Exception{
        var original=UUID.randomUUID();
        var start=Instant.now().plusSeconds(86400);
        var confirmed=new Game(original,start,60,"A",true,"confirmed");
        var change=new Game(UUID.randomUUID(),start.plusSeconds(900),60,"B",false,"pending",Instant.now(),null,original);
        var schedule=new Schedule(List.of(change,confirmed),null);
        var mapper=new ObjectMapper();
        for(String version:List.of("games-v1","games-v2","games-v3")){
            var result=mapper.readTree(GameController.page(UUID.randomUUID(),UUID.randomUUID(),schedule,version).getBody()).path("result");
            var rows=result.path("games");
            if(!version.equals("games-v3")){
                assertThat(rows.size()).isOne();
                assertThat(rows.get(0).has("replacesGameId")).isFalse();
                continue;
            }
            assertThat(result.path("copy").size()).isEqualTo(27);
            assertThat(rows.at("/0/replacesGameId").asText()).isEqualTo(original.toString());
            assertThat(rows.at("/0/remindAt").isNull()).isTrue();
            assertThat(rows.at("/0/actions/0").asText()).isEqualTo("accept");
            assertThat(rows.at("/1/actions").size()).isOne();
            assertThat(rows.at("/1/actions/0").asText()).isEqualTo("cancel");
            assertThat(rows.at("/1/replacesGameId").isNull()).isTrue();
            assertThat(rows.at("/1/remindAt").asText()).isEqualTo(start.minusSeconds(3600).toString());
        }
    }
}
