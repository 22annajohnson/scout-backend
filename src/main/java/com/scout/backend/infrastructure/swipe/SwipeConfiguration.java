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
    @Bean SwipeRepository swipeRepository(ObjectProvider<DataSource> source, Environment environment) {
        var dataSource = source.getIfAvailable();
        if (dataSource != null) {
            String secret = environment.getProperty("SUPABASE_STORAGE_SECRET_KEY", "");
            SwipePhotoObjects objects = secret.isBlank() ? SwipePhotoObjects.unavailable()
                : new CachedSwipePhotoObjects(new SupabaseSwipePhotoObjects(environment.getRequiredProperty("SUPABASE_URL"),
                    environment.getProperty("SWIPE_PHOTO_BUCKET", "scout-development-photos"), secret));
            return new JdbcSwipeRepository(dataSource, objects);
        }
        return new SwipeRepository() {
            public List<Candidate> candidates(UUID actor) { throw new SwipeFailure("storage_unavailable"); }
            public Receipt submit(UUID actor, Command command) { throw new SwipeFailure("storage_unavailable"); }
            public byte[] photo(UUID actor, UUID candidate, UUID photo) { throw new SwipeFailure("storage_unavailable"); }
        };
    }
}
