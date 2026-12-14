package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration
public class SwipeConfiguration {
    @Bean MatchInboxRepository matchInboxRepository(ObjectProvider<DataSource> source,SwipeRepository photos){
        var dataSource=source.getIfAvailable();
        if(dataSource!=null)return new JdbcMatchInboxRepository(dataSource,photos);
        return new MatchInboxRepository(){
            public Page page(UUID actor,UUID cursor,UUID focus,boolean onlyNew){throw new SwipeFailure("storage_unavailable");}
            public Event detail(UUID actor,UUID match){throw new SwipeFailure("storage_unavailable");}
            public void acknowledge(UUID actor,UUID event,Ack kind){throw new SwipeFailure("storage_unavailable");}
            public byte[] photo(UUID actor,UUID match,UUID photo){throw new SwipeFailure("storage_unavailable");}
        };
    }
    @Bean SwipeRepository swipeRepository(ObjectProvider<DataSource> source, Environment environment) {
        var dataSource = source.getIfAvailable();
        if (dataSource != null) {
            String secret = environment.getProperty("SUPABASE_STORAGE_SECRET_KEY", "");
            SwipePhotoObjects objects = secret.isBlank() ? SwipePhotoObjects.unavailable()
                : new CachedSwipePhotoObjects(new SupabaseSwipePhotoObjects(environment.getRequiredProperty("SUPABASE_URL"),
                    environment.getProperty("SWIPE_PHOTO_BUCKET", "scout-development-photos"), secret));
            return new JdbcSwipeRepository(dataSource, objects, new com.scout.backend.infrastructure.profile.ProfileDiscovery(java.time.Clock.systemUTC(),environment.getProperty("scout.development.players",Boolean.class,false)));
        }
        return new SwipeRepository() {
            public List<Candidate> candidates(UUID actor) { throw new SwipeFailure("storage_unavailable"); }
            public Receipt submit(UUID actor, Command command) { throw new SwipeFailure("storage_unavailable"); }
            public byte[] photo(UUID actor, UUID candidate, UUID photo) { throw new SwipeFailure("storage_unavailable"); }
        };
    }
}
