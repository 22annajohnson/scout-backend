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
    @Test void messagingPreviewIncludesExplicitEmptyState() throws Exception {
        var event=event(1,true,true);
        var preview=new Preview(id(500),1,false,"Thursday?","2026-12-12T12:01:00Z",true);
        var summaries=Map.of(event.matchId(),preview);
        var value=mapper.readTree(mapper.writeValueAsBytes(composer.event(event,summaries)));
        assertThat(value.at("/latestMessage/text").asText()).isEqualTo("Thursday?");
        assertThat(value.path("unreadMessages").asBoolean()).isTrue();
        assertThat(value.has("extras")).isFalse();
        for(var empty:List.of(composer.event(event,Map.of()),composer.event(event(1,false,true),summaries))){
            var tree=mapper.readTree(mapper.writeValueAsBytes(empty));
            assertThat(tree.path("latestMessage").isNull()).isTrue();
            assertThat(tree.path("unreadMessages").asBoolean(true)).isFalse();
        }
    }
    @Test void representativeGoldenAndStateCombinations()throws Exception{
        var contract=new CheckedInboxContract();String json=contract.response(page(List.of(event(1,true,true),event(2,true,false))));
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
        var contract=new CheckedInboxContract();var baseline=mapper.readTree(contract.response(page(List.of(event(1,true,true),event(2,true,false)))));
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
    @Test void runtimeRejectsUnsafeDataWithoutSchemaValidation(){
        var runtime=new MatchInboxContract();
        var first=event(1,true,true);
        assertThatThrownBy(()->runtime.encode(page(List.of(first,first)),false)).isInstanceOf(IllegalArgumentException.class);
        var unavailable=new Event(id(1),id(2),id(3),first.createdAt(),true,false,false,id(4),null,false);
        assertThatThrownBy(()->runtime.encode(page(List.of(unavailable)),false)).isInstanceOf(IllegalArgumentException.class);
        var longName=new Event(id(1),id(2),id(3),first.createdAt(),true,false,false,id(4),"a".repeat(81),true);
        assertThatThrownBy(()->runtime.encode(page(List.of(longName)),false)).isInstanceOf(IllegalArgumentException.class);
        for(String operation:List.of("remote.open","matches.open")){
            var action=new MatchInboxComposer.Action("native",operation,operation.equals("matches.open")?id(9):id(1));
            var row=new MatchInboxComposer.Row("row",new MatchInboxComposer.RowParameters(id(1),"Name","Hi","Match","Today","Open",action),null);
            var root=new MatchInboxComposer.Root("root",new MatchInboxComposer.Gate("sessionVerified"),List.of(row),null);
            var doc=new MatchInboxComposer.Document(1,"test",composer.compose(List.of(),"test").template(),List.of(root));
            var page=new MatchInboxController.PageView(id(999),List.of(composer.event(first)),List.of(),null,doc,composer.messages());
            assertThatThrownBy(()->runtime.encode(Map.of("version",1,"requestId","test","result",page),true))
                .isInstanceOf(IllegalArgumentException.class);
        }
    }
    @Test void detailAcknowledgmentsAndErrorsMeetBothWireGrammars()throws Exception{
        var checked=new CheckedInboxContract();
        for(boolean shared:List.of(false,true)){
            checked.response(Map.of("version",1,"requestId","test","result",
                Map.of("userId",id(999),"event",composer.event(event(1,true,true)))),shared);
            for(Ack kind:Ack.values())checked.response(Map.of("version",1,"requestId","test","result",
                Map.of("userId",id(999),"eventId",id(1),"kind",kind)),shared);
            checked.response(Map.of("version",1,"requestId","test","error",
                Map.of("code","match_not_found","message","Unavailable","retryable",false)),shared);
        }
    }
}
