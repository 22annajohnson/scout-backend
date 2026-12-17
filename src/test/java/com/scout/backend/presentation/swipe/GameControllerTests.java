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
}
