package com.scout.backend.presentation.swipe;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.scout.backend.domain.account.*;
import com.scout.backend.domain.swipe.MatchInboxRepository;
import com.scout.backend.domain.swipe.MatchInboxRepository.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InboxOverviewTests {
    @Test void onlyNegotiatedMessagingPagesAddLabelsWithoutChangingEventState() throws Exception {
        UUID user=UUID.randomUUID(),match=UUID.randomUUID();
        var jwt=Jwt.withTokenValue("test").header("alg","RS256").subject(user.toString()).build();
        var accounts=new VerifiedAccountService(token->new AccountGateway.Identity(user,true,false));
        var repository=mock(MatchInboxRepository.class);
        var event=new Event(UUID.randomUUID(),match,UUID.randomUUID(),"2026-12-15T15:00:00Z",
            false,true,false,null,"Test",true);
        var page=new Page(List.of(event),List.of(event),null);
        when(repository.messages(user,null,null)).thenReturn(page);
        when(repository.page(user,null,null,false)).thenReturn(page);
        var controller=new MatchInboxController(accounts,repository,false);
        for(String capability:List.of("messages-v1","match-inbox-v1")){
            for(String header:Arrays.asList(null,"overview-v1","overview-v2","unknown")){
                var response=controller.page(jwt,header,capability,"presentation-tree-v1",null,null);
                var result=new ObjectMapper().readTree(response.getBody()).path("result");
                boolean messaging=capability.equals("messages-v1");
                assertThat(result.at("/events/0")).isEqualTo(result.at("/notifications/0"));
                assertThat(result.at("/events/0/latestMessage").isNull()).isEqualTo(messaging);
                assertThat(result.at("/events/0/unread").asBoolean()).isFalse();
                assertThat(result.path("nextCursor").isNull()).isTrue();
                boolean styled=messaging && "overview-v2".equals(header);
                boolean enabled=styled || messaging && "overview-v1".equals(header);
                assertThat(result.has("overview")).isEqualTo(enabled);
                if(enabled){
                    var copy=result.path("overview");
                    assertThat(copy.size()).isEqualTo(styled?8:6);
                    assertThat(copy.has("styles")).isEqualTo(styled);
                    assertThat(copy.has("dismissLabel")).isEqualTo(styled);
                    if(styled){
                        assertThat(copy.path("dismissLabel").textValue()).isEqualTo("Dismiss");
                        var styles=copy.path("styles");
                        assertThat(styles.size()).isEqualTo(8);
                        var definitions=new ObjectMapper().readTree(java.nio.file.Path.of(
                            "contracts/source/shared/definitions.schema.json").toFile()).path("$defs");
                        var notice=definitions.path("noticePresentation").path("properties");
                        for(String slot:List.of("updatesHeading","sectionHeading","filter","selectedFilter",
                                "updateCard","starter","row","messageBanner")){
                            var style=styles.path(slot);
                            assertThat(style.has("foreground")).isTrue();
                            assertThat(style.has("fontSize")).isTrue();
                            style.fields().forEachRemaining(entry->{
                                var value=entry.getValue();
                                switch(entry.getKey()){
                                    case "foreground","secondaryForeground","accent","background" ->
                                        assertThat((Iterable<com.fasterxml.jackson.databind.JsonNode>) notice.path(entry.getKey()).path("enum"))
                                            .contains(value);
                                    case "padding" -> {
                                        assertThat(value.size()).isEqualTo(4);
                                        for(String edge:List.of("top","leading","bottom","trailing"))
                                            assertThat(value.path(edge).asInt(-1)).isBetween(0,48);
                                    }
                                    case "spacing","cornerRadius","fontSize","secondarySize" -> {
                                        assertThat(value.isInt()).isTrue();
                                        boolean size=entry.getKey().endsWith("Size");
                                        assertThat(value.intValue()).isBetween(size?10:0,size?30:32);
                                    }
                                    default -> fail("Unknown style field "+entry.getKey());
                                }
                            });
                        }
                    }
                    for(String key:List.of("all","newMatches","startChat","conversations","updates","emptyNew"))
                        assertThat(copy.path(key).textValue()).isNotBlank().hasSizeLessThanOrEqualTo(120);
                }
            }
        }
    }
}
