package com.scout.backend;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.scout.backend.domain.swipe.MatchInboxRepository.*;
import com.scout.backend.presentation.swipe.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class MatchInboxContractTests {
    private final ObjectMapper mapper=new ObjectMapper();
    private final MatchInboxComposer composer=new MatchInboxComposer();
    private UUID id(int n){return UUID.fromString("10000000-0000-4000-8000-%012d".formatted(n));}
    private Event event(int n,boolean available,boolean earlier){return new Event(id(n),id(100+n),id(200+n),"2026-12-12T12:00:00Z",true,earlier,!earlier,available?id(300+n):null,available?"Demo match "+n:null,available);}
    private Object page(List<Event> events){return Map.of("version",1,"requestId","inbox-example","result",
        new MatchInboxController.PageView(id(999),events.stream().map(composer::event).toList(),events.stream().filter(Event::bannerPending).map(composer::event).limit(5).toList(),null,composer.compose(events,"inbox-example"),composer.messages()));}
    @Test void representativeGoldenAndStateCombinations()throws Exception{
        var contract=new MatchInboxContract();String json=contract.response(page(List.of(event(1,true,true),event(2,true,false))));
        Path fixture=Path.of("contracts/match-inbox-v1/examples/inbox.json");
        if(Boolean.getBoolean("updateInboxGolden")){Files.createDirectories(fixture.getParent());Files.writeString(fixture,mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(json))+"\n");}
        assertThat(mapper.readTree(json)).isEqualTo(mapper.readTree(Files.readString(fixture)));
        for(boolean available:List.of(false,true))for(boolean earlier:List.of(false,true)){
            var tree=mapper.readTree(contract.response(page(List.of(event(1,available,earlier)))));
            assertThat(tree.at("/result/events/0/celebrationPending").asBoolean()).isEqualTo(available&&!earlier);
            assertThat(tree.at("/result/events/0/bannerPending").asBoolean()).isEqualTo(earlier);
            assertThat(tree.at("/result/events/0/photoId").isNull()).isEqualTo(!available);
            assertThat(tree.at("/result/screen/components/0/components/1/components/0/parameters/name").asText()).isEqualTo(available?"Demo match 1":"Player unavailable");
        }
        var empty=mapper.readTree(contract.response(page(List.of())));
        assertThat(empty.at("/result/screen/components/0/components/1/item").asText()).isEqualTo("Text");
        var many=new ArrayList<Event>();for(int i=1;i<=20;i++)many.add(event(i,true,false));contract.response(page(many));
        var original=event(1,true,true);
        var read=new Event(original.eventId(),original.matchId(),original.peerCandidateId(),original.createdAt(),false,false,false,original.photoId(),original.name(),true);
        var readTree=mapper.readTree(contract.response(page(List.of(read))));
        assertThat(readTree.at("/result/events/0/unread").asBoolean()).isFalse();
        assertThat(readTree.at("/result/screen/components/0/components/1/components/0/parameters/context").asText()).isEqualTo("New match");
        assertThat(readTree.at("/result/screen/components/0/components/0/parameters/unreadLabel").asText()).isEqualTo("No unread matches on this page");
    }
    @Test void parameterizedMalformedResponsesFailForTheirIntendedBoundary()throws Exception{
        var contract=new MatchInboxContract();var baseline=mapper.readTree(contract.response(page(List.of(event(1,true,true),event(2,true,false)))));
        for(String kind:List.of("action","event","state","unavailable","duplicate","cursor","gate","extra","unknown")){
            var tree=baseline.deepCopy();var row=(ObjectNode)tree.at("/result/screen/components/0/components/1/components/0/parameters");
            String expected="Invalid match inbox response";
            switch(kind){
                case "action"->{((ObjectNode)row.path("action")).put("eventId",id(77).toString());expected="Invalid inbox row binding";}
                case "event"->{row.put("eventId",id(77).toString());expected="Invalid inbox row binding";}
                case "state"->{((ObjectNode)tree.at("/result/events/0")).put("celebrationPending",true);expected="Invalid event state";}
                case "unavailable"->{((ObjectNode)tree.at("/result/events/0")).put("available",false);expected="Invalid event state";}
                case "duplicate"->{((ArrayNode)tree.at("/result/events")).add(tree.at("/result/events/0").deepCopy());expected="Inconsistent match events";}
                case "cursor"->{((ObjectNode)tree.path("result")).put("nextCursor",id(77).toString());expected="Invalid inbox cursor";}
                case "gate"->((ObjectNode)tree.at("/result/screen/components/0/parameters")).put("requiredNativeState","public");
                case "extra"->row.put("url","https://example.com");
                case "unknown"->((ObjectNode)tree.at("/result/screen/components/0/components/1/components/0")).put("item","RemoteWebView");
            }
            String error=expected;assertThatThrownBy(()->contract.validate(tree)).hasMessage(error);
        }
        // Supported ordering and extra nesting are data, not fixed screen identity.
        var tree=baseline.deepCopy();var root=(ObjectNode)tree.at("/result/screen/components/0");
        var children=(ArrayNode)root.path("components");var header=children.remove(0);children.add(header);
        contract.validate(tree);
        var deep=baseline.deepCopy();var stack=(ObjectNode)deep.at("/result/screen/components/0/components/1");
        for(int depth=0;depth<5;depth++){
            var wrapper=stack.deepCopy();wrapper.put("id","nested."+depth);wrapper.putArray("components");
            ((ArrayNode)wrapper.path("components")).add(stack.deepCopy());stack.setAll(wrapper);
        }
        assertThatThrownBy(()->contract.validate(deep)).hasMessage("Invalid inbox tree");
        var crowded=baseline.deepCopy();var group=(ObjectNode)crowded.at("/result/screen/components/0/components/1");group.putArray("components");
        for(int i=0;i<10;i++){
            var nested=mapper.createObjectNode();nested.put("item","Stack").put("id","group."+i).put("version",1);nested.putObject("parameters").put("spacing","regular");var children2=nested.putArray("components");
            for(int j=0;j<10;j++){
                var text=children2.addObject();text.put("item","Text").put("id","copy."+i+"."+j).put("version",1);text.putObject("parameters").put("text","Bounded copy").put("role","body");
            }
            ((ArrayNode)group.path("components")).add(nested);
        }
        assertThatThrownBy(()->contract.validate(crowded)).hasMessage("Invalid inbox tree");
    }
    @Test void acknowledgmentsAreClosedTypedAndDoNotTakeAnActor()throws Exception{
        var contract=new MatchInboxContract();
        for(Ack kind:Ack.values())assertThat(contract.ack("{\"kind\":\""+kind+"\"}")).isEqualTo(kind);
        for(String body:List.of("{}","{\"kind\":\"banner\",\"userId\":\"other\"}","{\"kind\":\"delete\"}","{\"kind\":\"banner\",\"kind\":\"inbox\"}","{\"kind\":\"banner\"}{}"))
            assertThatThrownBy(()->contract.ack(body)).hasMessage("invalid_input");
    }
}
