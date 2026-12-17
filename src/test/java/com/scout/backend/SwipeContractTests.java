package com.scout.backend;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.scout.backend.domain.swipe.*;
import com.scout.backend.domain.swipe.SwipeRepository.*;
import com.scout.backend.presentation.swipe.*;
import java.util.*;
import com.scout.backend.domain.availability.WeeklyAvailability;
import com.scout.backend.domain.availability.WeeklyAvailability.Window;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class SwipeContractTests {
    private final ObjectMapper mapper = new ObjectMapper();
    private final UUID actor = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private Candidate candidate(boolean development, String introduction) {
        return new Candidate(UUID.fromString("20000000-0000-4000-8000-000000000001"), "Alex", 28, introduction,
            "Pickleball", development, List.of(new Photo(UUID.fromString("30000000-0000-4000-8000-000000000001"), "Alex’s first profile photo")));
    }
    @Test void runtimeGuardsDoNotDependOnOutputSchemas() throws Exception {
        var api = new SwipeContract();
        var card = candidate(false,null);
        var mode = AvailabilityOverlap.Mode.NONE;
        var valid = mapper.readTree(api.encode(api.deck(actor,List.of(card),"test"),true,mode));
        String root = "/result/candidates/0/screen/components/0";
        for (String path : List.of(root+"/parameters/passAction",
                "/result/candidates/0/matchPresentation/components/0/components/0/parameters/close/action")) {
            var bad = valid.deepCopy();
            ((ObjectNode) bad.at(path)).put("operation","unsafe");
            assertThatThrownBy(() -> api.validateResponse(bad,true,mode)).hasMessage("Invalid swipe action");
        }
        assertThatThrownBy(() -> api.deck(actor,Collections.nCopies(11,card),"test")).hasMessage("Too many candidates");
        assertThatThrownBy(() -> api.deck(actor,List.of(candidate(false,"x".repeat(241))),"test"))
            .hasMessage("Invalid swipe text");
        assertThatThrownBy(() -> api.encode(api.deck(actor,List.of(card,card),"test"),true,mode))
            .hasMessage("Invalid candidate identity");
        assertThatThrownBy(() -> api.encode(Map.of("text","🏓".repeat(140000)),true,mode))
            .hasMessage("Swipe response too large");
    }

    @Test void tenCardAllocationBudget() throws Exception {
        var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        var memory = (com.sun.management.ThreadMXBean)bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(memory.isThreadAllocatedMemorySupported()
            && memory.isThreadAllocatedMemoryEnabled());
        var api = new SwipeContract();
        var cards = new ArrayList<Candidate>();
        for (int i=0;i<10;i++) cards.add(new Candidate(UUID.randomUUID(),"Alex",28,"Test",
            "Pickleball",false,candidate(false,null).photos()));
        var mode = AvailabilityOverlap.Mode.PUBLISHED;
        Runnable encode = () -> api.encode(api.deck(actor,cards,"test",mode),true,mode);
        for (int i=0;i<10;i++) encode.run();
        long thread = Thread.currentThread().threadId();
        long start = memory.getThreadAllocatedBytes(thread);
        for (int i=0;i<10;i++) encode.run();
        assertThat((memory.getThreadAllocatedBytes(thread)-start)/10).isLessThan(4L*1024*1024);
    }

    @Test void wednesdayAfternoonShowsMorningHoursButSuggestsOnlyRemainingTime() throws Exception {
        var zone = java.time.ZoneId.of("America/New_York");
        var peer = new WeeklyAvailability(java.time.ZoneId.of("UTC"), List.of(
            new Window(3,780,960,false), new Window(3,1320,1380,false)));
        var mine = new WeeklyAvailability(zone,List.of(
            new Window(3,540,600,false), new Window(3,1020,1080,false)));
        var base = candidate(false,"Test");
        var profile = new com.scout.backend.domain.profile.ProfileDraft("Alex",28,"pickleball",
            List.of(base.photos().getFirst().id()),"Test","confident","challenge",Set.of("pickupGames"),null,peer);
        var contract = new CheckedSwipeContract();
        for (int hour : List.of(15,19)) {
            var now = java.time.ZonedDateTime.of(2026,12,16,hour,0,0,0,zone).toInstant();
            var upcoming = mine.overlap(peer,now);
            assertThat(upcoming).hasSize(hour == 15 ? 1 : 0);
            for (boolean visible : List.of(false,true)) {
                var card = new Candidate(base.id(),base.name(),28,"Test","Pickleball",false,base.photos(),false,
                    new ProfileDetails(profile,2,upcoming,zone,mine.calendarWeek(now,zone),now,visible,"A new player to discover"));
                var mode = AvailabilityOverlap.Mode.PUBLISHED;
                var tree = mapper.readTree(contract.response(contract.deck(actor,List.of(card),"wed",mode),true,mode));
                var params = tree.at("/result/candidates/0/screen/components/0/components/1/components/1/parameters");
                var wed = params.at("/days/2");
                assertThat(wed.path("viewer").size()).isEqualTo(2);
                assertThat(wed.path("both").size()).isEqualTo(2);
                assertThat(wed.at("/both/0/start").asInt()).isEqualTo(375);
                assertThat(wed.at("/player/0/start").asInt()).isEqualTo(visible ? 333 : 375);
                assertThat(params.path("selectedDay").asInt()).isEqualTo(3);
                assertThat(params.path("bestFit").asText()).isEqualTo(
                    hour == 15 ? "Next fit · Wed, 5–6 PM" : "No upcoming shared time this week");
            }
        }
    }

    @Test void weeklyOfferIsOptInAndOnlyRevealsSharedPeerMinutes() throws Exception {
        var contract = new CheckedSwipeContract();
        var base = candidate(false,"Test");
        var zone = java.time.ZoneId.of("America/New_York");
        var now = java.time.Instant.parse("2026-12-14T12:00:00Z");
        var mine = new com.scout.backend.domain.availability.WeeklyAvailability(zone,List.of(
            new com.scout.backend.domain.availability.WeeklyAvailability.Window(2,1110,1200,false)));
        var peer = new com.scout.backend.domain.availability.WeeklyAvailability(java.time.ZoneId.of("UTC"),List.of(
            new com.scout.backend.domain.availability.WeeklyAvailability.Window(2,1320,120,true)));
        var profile = new com.scout.backend.domain.profile.ProfileDraft("Alex",28,"pickleball",List.of(base.photos().getFirst().id()),
            "Test","confident","challenge",Set.of("pickupGames"),null,peer);
        var card = new Candidate(base.id(),base.name(),28,"Test","Pickleball",false,base.photos(),false,
            new ProfileDetails(profile,2,mine.overlap(peer,now),zone,mine.upcoming(now),now,true,"A new player to discover"));
        var mode = AvailabilityOverlap.Mode.from(List.of("week-v2"));
        assertThat(mode).isEqualTo(AvailabilityOverlap.Mode.PUBLISHED);
        assertThat(AvailabilityOverlap.Mode.from(List.of("week-v2","week-v1"))).isEqualTo(AvailabilityOverlap.Mode.NONE);
        var separate = new Candidate(base.id(),base.name(),28,"Test","Pickleball",false,base.photos(),false,
            new ProfileDetails(profile,2,List.of(),zone,List.of(),now,true,"A new player to discover"));
        var path = "/result/candidates/0/screen/components/0/components/1/components/1/parameters";
        for(boolean shared:List.of(false,true)) {
            var legacy = new Candidate(base.id(),base.name(),28,"Test","Pickleball",false,base.photos(),false,
                new ProfileDetails(profile,2,mine.overlap(peer,now),zone,mine.upcoming(now),now,false,"A new player to discover"));
            var limited = mapper.readTree(contract.response(contract.deck(actor,List.of(legacy),"old-publish",mode),shared,mode)).at(path);
            assertThat(limited.at("/days/1/player")).isEqualTo(limited.at("/days/1/both"));
            assertThat(limited.toString()).doesNotContain("5–9 PM");
            var full = mapper.readTree(contract.response(contract.deck(actor,List.of(card),"full",mode),shared,mode));
            var hours = full.at(path);
            assertThat(hours.at("/days/1/summary").asText()).isEqualTo("Tue · 5–9 PM");
            assertThat(hours.at("/days/1/both/0/start").asInt()).isEqualTo(771);
            assertThatThrownBy(() -> contract.validateResponse(full,shared)).isInstanceOf(IllegalArgumentException.class);
            ((ObjectNode)hours.at("/days/1/player/0")).put("start",800);
            assertThatThrownBy(() -> contract.validateResponse(full,shared,mode)).hasMessage("Shared time outside published hours");
            var alone = mapper.readTree(contract.response(contract.deck(actor,List.of(separate),"apart",mode),shared,mode)).at(path);
            assertThat(alone.path("selectedDay").asInt()).isEqualTo(2);
            assertThat(alone.at("/days/1/summary").asText()).isEqualTo("Tue · 5–9 PM");
            assertThat(alone.at("/days/1/both").size()).isZero();
            assertThat(alone.path("bestFit").asText()).startsWith("No shared time");
            assertThat(contract.response(contract.deck(actor,List.of(base),"missing",mode),shared,mode)).contains("No published hours");
            assertThat(contract.response(contract.deck(actor,List.of(card),"old"),shared)).doesNotContain("AvailabilityOverlap");
            var result=mapper.readTree(contract.response(contract.deck(actor,List.of(card),"week",true),shared));
            var params=result.at("/result/candidates/0/screen/components/0/components/1/components/1/parameters");
            assertThat(params.path("bestFit").asText()).isEqualTo("Next fit · Tue, 6:30–8 PM");
            assertThat(params.at("/days/1/player")).isEqualTo(params.at("/days/1/both"));
            assertThat(params.at("/days/1/both/0/start").asInt()).isEqualTo(771);
            ((ObjectNode)params.at("/days/1/player/0")).put("start",0);
            assertThatThrownBy(()->contract.validateResponse(result,shared)).isInstanceOf(IllegalArgumentException.class);
            ((ObjectNode)params.at("/days/1/both/0")).put("start",0);
            assertThatThrownBy(()->contract.validateResponse(result,shared)).isInstanceOf(IllegalArgumentException.class);
            assertThat(contract.response(contract.deck(actor,List.of(base),"missing",true),shared)).contains("Availability unavailable");
        }
    }
    @Test void sampleDetailsRequireBothExplicitOptInAndFictionalProfile() throws Exception {
        for (boolean enabled : List.of(false, true)) for (boolean fictional : List.of(false, true)) {
            var contract = new CheckedSwipeContract(enabled);
            var result = mapper.readTree(contract.response(contract.deck(actor,
                List.of(candidate(fictional, "Persisted introduction")), "demo")));
            assertThat(mapper.readTree(contract.response(contract.deck(actor,
                List.of(candidate(fictional, "Persisted introduction")), "demo"), true))).isEqualTo(result);
            var body = result.at("/result/candidates/0/screen/components/0/components/1/components");
            assertThat(body.get(0).at("/parameters/traits").size()).isEqualTo(enabled && fictional ? 3 : 0);
            assertThat(body.get(3).at("/parameters/items/1/value").asText())
                .isEqualTo(enabled && fictional ? "24" : "Unavailable");
            assertThat(body.get(6).at("/components/1/parameters/text").asText()).isEqualTo("Persisted introduction");
            assertThat(body.get(7).at("/parameters/text").asText()).isEqualTo("Scout score unavailable");
            if (enabled && fictional) {
                assertThat(body.get(0).at("/parameters/basis").asText()).contains("not player reviews");
                assertThat(body.get(1).at("/components/2/parameters/text").asText()).contains("not a calculated overlap");
            }
        }
        var ordinary = candidate(false, null);
        assertThat(mapper.<JsonNode>valueToTree(new CheckedSwipeContract(true).deck(actor, List.of(ordinary), "same")))
            .isEqualTo(mapper.valueToTree(new CheckedSwipeContract().deck(actor, List.of(ordinary), "same")));
    }
    @Test void representativeGoldenAndRealStateComposition() throws Exception {
        var contract = new CheckedSwipeContract();
        String json = contract.response(contract.deck(actor, List.of(candidate(true, "Looking for friendly games.")), "swipe-example"));
        var fixture = Path.of("contracts/swipe-v1/examples/deck.json");
        if (Boolean.getBoolean("updateSwipeGolden")) { Files.createDirectories(fixture.getParent()); Files.writeString(fixture, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mapper.readTree(json)) + "\n"); }
        assertThat(mapper.readTree(json)).isEqualTo(mapper.readTree(Files.readString(fixture)));
        for (boolean dev : List.of(false, true)) for (String intro : Arrays.asList(null, "Ready to play")) {
            var result = mapper.readTree(contract.response(contract.deck(actor, List.of(candidate(dev, intro)), "state")));
            var nodes = result.at("/result/candidates/0/screen/components/0/components");
            assertThat(nodes.size()).isEqualTo(2);
            assertThat(nodes.get(1).path("components").size()).isEqualTo(dev ? 9 : 8);
            assertThat(nodes.get(0).at("/components/0/parameters").has("introduction")).isFalse();
            assertThat(nodes.get(1).at("/components/6/components/1/parameters/text").asText())
                .isEqualTo(intro==null?"No introduction shared yet.":intro);
            assertThat(nodes.get(1).at("/components/0/parameters/traits")).isEmpty();
            assertThat(nodes.get(1).at("/components/0/parameters").has("basis")).isFalse();
        }
        contract.response(contract.deck(actor, List.of(), "empty"));
    }
    @Test void detailLeavesAreClosedReusableAndHaveUniqueEntryIds() throws Exception {
        var contract=new CheckedSwipeContract();
        var baseline=mapper.readTree(contract.response(contract.deck(actor,List.of(candidate(false,null)),"details")));
        String body="/result/candidates/0/screen/components/0/components/1/components";
        contract.validateResponse(baseline);
        for(String invalid:List.of("duplicateStat","duplicateRow","icon","columns","extraDetail","accent","children")) {
            var changed=baseline.deepCopy();
            var stats=(ObjectNode)changed.at(body+"/3");var rows=(ObjectNode)changed.at(body+"/5");
            String expected="Invalid swipe response";
            switch(invalid) {
                case "duplicateStat" -> {((ObjectNode)stats.at("/parameters/items/1")).put("id","format");expected="Duplicate swipe entry";}
                case "duplicateRow" -> {((ObjectNode)rows.at("/parameters/rows/1")).put("id","reliability");expected="Duplicate swipe entry";}
                case "icon" -> ((ObjectNode)rows.at("/parameters/rows/0")).put("icon","remote");
                case "columns" -> ((ObjectNode)stats.path("parameters")).put("columns",4);
                case "extraDetail" -> ((ObjectNode)stats.at("/parameters/items/0")).put("detail","not supported");
                case "accent" -> stats.putObject("presentation").put("accent","accent.mint");
                case "children" -> stats.putArray("components");
            }
            String error=expected;
            assertThatThrownBy(()->contract.validateResponse(changed)).hasMessage(error);
        }
        var nested=baseline.deepCopy();
        ((ObjectNode)nested.at(body+"/3")).putObject("presentation").put("secondaryForeground","text.secondary");
        contract.validateResponse(nested);
    }
    @Test void closedActionsAndRetryReceipt() throws Exception {
        var contract = new CheckedSwipeContract();
        var command = new Command(UUID.randomUUID(), candidate(false,null).id(), Decision.like);
        String valid = mapper.writeValueAsString(command);
        assertThat(contract.command(valid)).isEqualTo(command);
        contract.response(contract.envelope("receipt", Receipt.saved(actor, command)));
        var matched = mapper.valueToTree(contract.envelope("receipt", new Receipt(actor,command.idempotencyKey(),command.candidateId(),Decision.like,"saved","matched",UUID.randomUUID())));
        contract.validateResponse(matched);
        for (String invalid : List.of("pass", "missingId", "unexpectedId")) {
            var changed = matched.deepCopy();
            var result = (ObjectNode) changed.path("result");
            if (invalid.equals("pass")) result.put("decision", "pass");
            if (invalid.equals("missingId")) result.putNull("matchId");
            if (invalid.equals("unexpectedId")) result.put("matchStatus", "none");
            assertThatThrownBy(() -> contract.validateResponse(changed)).hasMessage("Invalid swipe response");
        }
        for (boolean incoming : List.of(false,true)) {
            var base = candidate(false,null);
            var profile = new Candidate(base.id(),base.name(),base.age(),base.introduction(),base.sportLabel(),false,base.photos(),incoming);
            var deck = mapper.readTree(contract.response(contract.deck(actor,List.of(profile),"incoming")));
            assertThat(deck.at("/result/candidates/0/incomingLike").booleanValue()).isEqualTo(incoming);
        }
        for (String field : List.of("password", "userId", "accessToken", "values")) {
            var mutated = (ObjectNode) mapper.readTree(valid); mutated.put(field,"forbidden");
            assertThatThrownBy(() -> contract.command(mutated.toString())).hasMessage("invalid_input");
        }
        assertThatThrownBy(() -> contract.command(valid.replace("like","boost"))).hasMessage("invalid_input");
        assertThatThrownBy(() -> contract.command("null")).hasMessage("invalid_input");
    }
    @Test void semanticBoundariesRejectInvalidIndependentMutations() throws Exception {
        var contract = new CheckedSwipeContract();
        var baseline = mapper.readTree(contract.response(contract.deck(actor,List.of(candidate(false,null)),"test")));
        contract.validateResponse(baseline);
        var wrongId=baseline.deepCopy();((ObjectNode)wrongId.at("/result/candidates/0")).put("candidateId",UUID.randomUUID().toString());
        assertThatThrownBy(()->contract.validateResponse(wrongId)).hasMessage("Invalid candidate identity");
        var duplicate=baseline.deepCopy();var children=(ArrayNode)duplicate.at("/result/candidates/0/screen/components/0/components");children.add(children.get(1).deepCopy());
        assertThatThrownBy(()->contract.validateResponse(duplicate)).hasMessage("Invalid swipe tree");
        var unknown=baseline.deepCopy();((ObjectNode)unknown.at("/result/candidates/0/screen/components/0")).put("item","Unknown");
        assertThatThrownBy(()->contract.validateResponse(unknown)).hasMessage("Invalid swipe response");
    }
    @Test void matchPresentationIsComposableButCannotAuthorizeOrReferenceAnotherCandidate() throws Exception {
        var contract = new CheckedSwipeContract();
        var baseline = mapper.readTree(contract.response(contract.deck(actor,List.of(candidate(false,null)),"match")));
        contract.validateResponse(baseline);
        String path="/result/candidates/0/matchPresentation/components/0";
        var reordered=baseline.deepCopy();
        var nodes=(ArrayNode)reordered.at(path+"/components");
        var header=nodes.remove(0);nodes.add(header);
        contract.validateResponse(reordered); // order is data, not a fixed native template
        for (String retained : List.of("MatchHeader", "MatchActions", "neither")) {
            var changed=baseline.deepCopy();
            var children=(ArrayNode)changed.at(path+"/components");
            for(int i=children.size()-1;i>=0;i--) {
                String item=children.get(i).path("item").asText();
                if((item.equals("MatchHeader")||item.equals("MatchActions"))&&!item.equals(retained)) children.remove(i);
            }
            if(retained.equals("neither"))
                assertThatThrownBy(()->contract.validateResponse(changed)).hasMessage("Match dismissal required");
            else contract.validateResponse(changed);
        }
        for(String invalid:List.of("identity","photo","gate","action","duplicate","nestedHeader","icon","cardIcon")) {
            var changed=baseline.deepCopy();
            var root=(ObjectNode)changed.at(path);
            var children=(ArrayNode)root.path("components");
            String expected="Invalid swipe response";
            switch(invalid) {
                case "identity" -> {((ObjectNode)root.path("parameters")).put("candidateId",UUID.randomUUID().toString());expected="Invalid match identity";}
                case "photo" -> {((ObjectNode)children.get(2).path("parameters")).put("candidatePhotoId",UUID.randomUUID().toString());expected="Invalid match photo";}
                case "gate" -> ((ObjectNode)root.path("parameters")).put("requiredNativeState","sessionVerified");
                case "action" -> ((ObjectNode)children.get(0).at("/parameters/close/action")).put("operation","chat.open");
                case "duplicate" -> {var copy=children.get(2).deepCopy();((ObjectNode)copy).put("id","match.otherPortraits");children.add(copy);expected="Duplicate match singleton";}
                case "nestedHeader" -> ((ArrayNode)children.get(1).path("components")).add(children.remove(0));
                case "icon" -> ((ObjectNode)children.get(3).path("parameters")).put("leadingIcon","remote-image");
                case "cardIcon" -> ((ObjectNode)changed.at("/result/candidates/0/screen/components/0/components/1/parameters")).put("leadingIcon","play");
            }
            String message=expected;
            assertThatThrownBy(()->contract.validateResponse(changed)).hasMessage(message);
        }
    }
}
