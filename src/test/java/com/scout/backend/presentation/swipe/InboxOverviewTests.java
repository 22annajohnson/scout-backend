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
            for(String header:Arrays.asList(null,"overview-v1","unknown")){
                var response=controller.page(jwt,header,capability,"presentation-tree-v1",null,null);
                var result=new ObjectMapper().readTree(response.getBody()).path("result");
                boolean messaging=capability.equals("messages-v1");
                assertThat(result.at("/events/0")).isEqualTo(result.at("/notifications/0"));
                assertThat(result.at("/events/0/latestMessage").isNull()).isEqualTo(messaging);
                assertThat(result.at("/events/0/unread").asBoolean()).isFalse();
                assertThat(result.path("nextCursor").isNull()).isTrue();
                boolean enabled=messaging && "overview-v1".equals(header);
                assertThat(result.has("overview")).isEqualTo(enabled);
                if(enabled){
                    var copy=result.path("overview");
                    assertThat(copy.size()).isEqualTo(6);
                    for(String key:List.of("all","newMatches","startChat","conversations","updates","emptyNew"))
                        assertThat(copy.path(key).textValue()).isNotBlank().hasSizeLessThanOrEqualTo(120);
                }
            }
        }
    }
}
