package com.scout.backend.infrastructure.profile;
import com.scout.backend.domain.profile.*;
import com.fasterxml.jackson.databind.JsonNode;
import javax.sql.DataSource;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.*;
@Configuration
public class ProfileConfiguration {
    @Bean ProfileRepository profileRepository(ObjectProvider<DataSource> source,org.springframework.core.env.Environment environment) {
        var data=source.getIfAvailable();if(data!=null)return new JdbcProfileRepository(data,environment.getProperty("scout.development.players",Boolean.class,false));
        return new ProfileRepository() {
            public State read(UUID actor){throw new ProfileFailure("storage_unavailable");}
            public State submit(UUID actor,JsonNode command,boolean publishWeek){throw new ProfileFailure("storage_unavailable");}
            public State upload(UUID actor,UUID key,long expected,UUID replacement,byte[] jpeg){throw new ProfileFailure("storage_unavailable");}
            public byte[] photo(UUID actor,UUID id){throw new ProfileFailure("storage_unavailable");}
        };
    }
}
