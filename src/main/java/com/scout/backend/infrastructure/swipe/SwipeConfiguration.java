package com.scout.backend.infrastructure.swipe;

import com.scout.backend.domain.swipe.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SwipeConfiguration {
    @Bean SwipeRepository swipeRepository(ObjectProvider<DataSource> source) {
        var dataSource = source.getIfAvailable();
        if (dataSource != null) return new JdbcSwipeRepository(dataSource);
        return new SwipeRepository() {
            public List<Candidate> candidates(UUID actor) { throw new SwipeFailure("storage_unavailable"); }
            public Receipt submit(UUID actor, Command command) { throw new SwipeFailure("storage_unavailable"); }
            public byte[] photo(UUID actor, UUID candidate, UUID photo) { throw new SwipeFailure("storage_unavailable"); }
        };
    }
}
