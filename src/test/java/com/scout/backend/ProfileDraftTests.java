package com.scout.backend;

import com.scout.backend.domain.profile.ProfileDraft;
import com.scout.backend.domain.profile.ProfileDraft.Location;
import com.scout.backend.domain.availability.WeeklyAvailability;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class ProfileDraftTests {
    private ProfileDraft complete() {
        return new ProfileDraft("Alex",28,"pickleball",List.of(UUID.randomUUID()),"Friendly games", "confident",
            "goodCompany",Set.of("regularPartner"),new Location(40.78,-73.97,16),
            new WeeklyAvailability(ZoneId.of("America/New_York"),List.of(new WeeklyAvailability.Window(6,540,660,false))));
    }
    @Test void privateIncompleteStateCanSaveButCannotPublish() {
        var draft=new ProfileDraft("Alex",28,"pickleball",List.of(),"",null,null,Set.of(),null,null);
        assertThat(draft.complete()).isFalse();
        assertThat(draft.nextSection()).isEqualTo("photosBio");
        assertThat(draft.completedEssentials()).isZero();
        assertThat(draft.missingRequirements()).containsKeys("photoIds","bio","skill","intensity","intents","location","availability");
        assertThat(complete().complete()).isTrue();
        assertThat(complete().completedEssentials()).isEqualTo(3);
    }
    @Test void emptyWeekAndMissingLocationRemainIncompleteDespiteOtherEssentials() {
        var good=complete();
        var draft=new ProfileDraft(good.firstName(),good.age(),good.sportId(),good.photoIds(),good.bio(),good.skill(),
            good.intensity(),good.intents(),null,new WeeklyAvailability(ZoneId.of("UTC"),List.of()));
        assertThat(draft.missingRequirements()).containsOnlyKeys("location","availability");
        assertThat(draft.nextSection()).isEqualTo("location");
    }
    @Test void invalidValuesCannotEnterPrivateState() {
        for(int age:List.of(17,151)) assertThatThrownBy(()->new ProfileDraft("Alex",age,"pickleball",List.of(),"",null,null,Set.of(),null,null)).isInstanceOf(IllegalArgumentException.class);
        UUID id=UUID.randomUUID();
        assertThatThrownBy(()->new ProfileDraft("Alex",28,"pickleball",List.of(id,id),"",null,null,Set.of(),null,null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->new ProfileDraft("Alex",28,"pickleball",List.of(),"",null,null,Set.of("invented"),null,null)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void locationIsCoarsenedAndDistanceHandlesBoundaryCases() {
        var ny=new Location(40.78123,-73.97456,25);
        assertThat(ny.latitude()).isEqualTo(40.78);assertThat(ny.longitude()).isEqualTo(-73.97);
        assertThat(ny.distanceMiles(ny)).isZero();
        assertThat(ny.distanceMiles(new Location(40.79,-73.97,16))).isBetween(0.68,0.70);
        assertThat(ny.distanceMiles(new Location(34.05,-118.24,25))).isGreaterThan(2400);
        assertThat(new Location(0,179.99,25).distanceMiles(new Location(0,-179.99,25))).isLessThan(3);
        assertThatThrownBy(()->new Location(Double.NaN,0,25)).isInstanceOf(IllegalArgumentException.class);
    }
}
