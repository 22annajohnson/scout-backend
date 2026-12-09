package com.scout.backend.infrastructure.onboarding;

import com.scout.backend.domain.onboarding.*;
import javax.sql.DataSource;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OnboardingConfiguration {
    @Bean OnboardingRepository onboardingRepository(ObjectProvider<DataSource> source) {
        var dataSource=source.getIfAvailable();
        if(dataSource!=null) return new JdbcOnboardingRepository(dataSource);
        return new OnboardingRepository() {
            public Photo upload(UUID actor,UUID key,long expectedRevision,byte[] jpeg) { throw new OnboardingFailure("storage_unavailable"); }
            public Photo photo(UUID actor,UUID photoId) { throw new OnboardingFailure("storage_unavailable"); }
            public OnboardingState read(UUID actor) { throw new OnboardingFailure("storage_unavailable"); }
            public OnboardingState submit(UUID actor,OnboardingCommand command) { throw new OnboardingFailure("storage_unavailable"); }
        };
    }
}
