package com.scout.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scout.backend.infrastructure.swipe.JdbcConversationRepository.*;
import com.scout.backend.presentation.swipe.MessageContract;
import java.time.Instant;
import com.networknt.schema.*;
import com.scout.backend.domain.swipe.SwipeFailure;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MessageContractTests {
    private static final JsonSchema schema = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012)
        .getSchema(MessageContractTests.class.getResourceAsStream("/contracts/messages-v1/response.schema.json"));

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
            assertThat(schema.validate(tree)).isEmpty();
            if (count > 0) assertThat(tree.at("/result/messages/0/text").asText()).isEqualTo("🏓".repeat(2000));
            assertThat(tree.at("/result/header/parameters/name").asText()).isEqualTo("Demo");
            assertThat(tree.at("/result/emptyState/components").size()).isEqualTo(3);
            assertThat(tree.at("/result/copy/backLabel")).isEqualTo(tree.at("/result/header/parameters/backLabel"));
            var copy = (com.fasterxml.jackson.databind.node.ObjectNode) tree.at("/result/copy");
            assertThat(copy.size()).isEqualTo(10);
            for (String key : List.of("earlierMessages","today","sendFailedRetry","placeholder","sendLabel",
                    "tooLong","photosDisabled","loadFailedRetry","unavailable","backLabel")) {
                var original = copy.remove(key);
                assertThat(schema.validate(tree)).isNotEmpty();
                copy.put(key,"x".repeat(241));
                assertThat(schema.validate(tree)).isNotEmpty();
                copy.set(key,original);
            }
            copy.put("unknown","unexpected");
            assertThat(schema.validate(tree)).isNotEmpty();
            result.remove("header");
            assertThat(schema.validate(mapper.readTree(api.response(envelope)))).isNotEmpty();
        }
    }
    @Test void receiptsAndFailureStayCompatible() throws Exception {
        var api = new MessageContract();
        var mapper = new ObjectMapper();
        var message = api.message(new Message(UUID.randomUUID(),1,true,"Hello",Instant.EPOCH));
        for (var field : List.of(Map.of("message",message),Map.of("readThrough",1))) {
            var result = new HashMap<String,Object>(field);
            result.put("userId",UUID.randomUUID());
            result.put("matchId",UUID.randomUUID());
            var body = Map.of("version",1,"requestId","test","result",result);
            assertThat(schema.validate(mapper.readTree(api.response(body)))).isEmpty();
        }
        var error = Map.of("code","match_not_found","message","Unavailable","retryable",false);
        assertThat(schema.validate(mapper.readTree(api.response(Map.of("version",1,"requestId","test","error",error))))).isEmpty();
    }

    @Test void rejectOversizedOutputAndInvalidStorageBeforeDelivery() throws Exception {
        var api = new MessageContract();
        var message = new Message(UUID.randomUUID(),1,true,"Hello",Instant.EPOCH);
        assertThatThrownBy(() -> api.history(new History(Collections.nCopies(31,message),null,0,"Demo")))
            .isInstanceOf(SwipeFailure.class);
        assertThatThrownBy(() -> api.response("🏓".repeat(140000))).isInstanceOf(SwipeFailure.class);
    }

    @Test void fullHistoryPageStaysWithinSerializationBudget() throws Exception {
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        var memory = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported()
            && memory.isThreadAllocatedMemoryEnabled());
        var api = new MessageContract();
        var items = new ArrayList<Message>();
        for (int i=1;i<=30;i++) items.add(new Message(UUID.randomUUID(),i,true,"🏓".repeat(2000),Instant.EPOCH));
        var page = new History(items,null,0,"Demo");
        UUID user = UUID.randomUUID(), match = UUID.randomUUID();
        Runnable encode = () -> {
            var result = api.history(page);
            result.put("userId",user);
            result.put("matchId",match);
            api.response(Map.of("version",1,"requestId","test","result",result));
        };
        for (int i=0;i<10;i++) encode.run();
        long thread = Thread.currentThread().threadId();
        long start = memory.getThreadAllocatedBytes(thread);
        for (int i=0;i<20;i++) encode.run();
        // Includes the output buffer and temporary allocations, not retained heap.
        assertThat((memory.getThreadAllocatedBytes(thread)-start)/20).isLessThan(1024L*1024);
    }

    @Test void rejectMessagesThatAreBlankOnIOSWithoutChangingRealText() throws Exception {
        var api = new MessageContract();
        var mapper = new ObjectMapper();
        for (String blank : List.of("\u00a0", "\u202f", "\u2007", "\u0085", "\u200b", " \u200b\n\u00a0")) {
            var body = mapper.createObjectNode().put("clientMessageId", UUID.randomUUID().toString());
            body.put("text", blank);
            assertThatThrownBy(() -> api.request(body.toString(), false)).hasMessage("invalid_input");
            body.put("text", blank + "Hi");
            assertThat(api.request(body.toString(), false).get("text").asText()).isEqualTo(blank + "Hi");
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
