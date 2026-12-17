package com.scout.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scout.backend.infrastructure.swipe.JdbcConversationRepository.*;
import com.scout.backend.presentation.swipe.MessageContract;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MessageContractTests {
    @Test void headerAndEmptyStateAreAlwaysPresent() throws Exception {
        var api = new MessageContract();
        var mapper = new ObjectMapper();
        for (int count : List.of(0,1,30)) {
            var items = new ArrayList<Message>();
            for (int n=1;n<=count;n++) items.add(new Message(UUID.randomUUID(),n,n%2==0,"🏓".repeat(2000),Instant.EPOCH));
            var result = api.history(new History(items,null,0,"Demo"));
            result.put("userId",UUID.randomUUID());
            result.put("matchId",UUID.randomUUID());
            var envelope = Map.of("version",1,"requestId","test","result",result);
            var tree = mapper.readTree(api.response(envelope));
            assertThat(tree.at("/result/header/parameters/name").asText()).isEqualTo("Demo");
            assertThat(tree.at("/result/emptyState/components").size()).isEqualTo(3);
            result.remove("header");
            assertThatThrownBy(() -> api.response(envelope)).hasMessage("storage_unavailable");
        }
    }
    @Test void inputIsClosedAndCannotChooseSender() throws Exception {
        var api = new MessageContract();
        String good = "{\"clientMessageId\":\""+UUID.randomUUID()+"\",\"text\":\"Hi\"}";
        assertThat(api.request(good,false).get("text").asText()).isEqualTo("Hi");
        for(String bad : List.of(good+"{}",good.replace("Hi","  "),good.replace("Hi","a".repeat(2001)),
                good.replace("{","{\"text\":\"duplicate\","),good.replace("{","{\"sender\":\"other\",")))
            assertThatThrownBy(() -> api.request(bad,false)).hasMessage("invalid_input");
        for(String seq : List.of("0","-1","1.2","9007199254740992","\"1\""))
            assertThatThrownBy(() -> api.request("{\"throughSequence\":"+seq+"}",true)).hasMessage("invalid_input");
    }
}
