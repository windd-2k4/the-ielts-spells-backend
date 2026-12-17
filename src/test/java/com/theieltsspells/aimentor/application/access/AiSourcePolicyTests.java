package com.theieltsspells.aimentor.application.access;

import org.junit.jupiter.api.Test;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static org.assertj.core.api.Assertions.*;

class AiSourcePolicyTests {
    @Test void allOfficialFeaturesAlwaysResolveSystemOnly() {
        for(var feature:Feature.values()) if(feature.official()) for(var policy:Policy.values())
            assertThat(AiSourcePolicy.candidates(feature,policy,Source.PERSONAL,true)).containsExactly(Source.SYSTEM);
    }
    @Test void preferredPoliciesRequireExplicitPersonalSelectionAndConsent() {
        for(var policy:new Policy[]{Policy.SYSTEM_PREFERRED,Policy.PERSONAL_PREFERRED}) {
            assertThat(AiSourcePolicy.candidates(Feature.TUTOR,policy,Source.PERSONAL,false)).containsExactly(Source.SYSTEM);
            assertThat(AiSourcePolicy.candidates(Feature.TUTOR,policy,Source.SYSTEM,true)).containsExactly(Source.SYSTEM);
        }
        assertThat(AiSourcePolicy.candidates(Feature.TUTOR,Policy.SYSTEM_PREFERRED,Source.PERSONAL,true)).containsExactly(Source.SYSTEM,Source.PERSONAL);
        assertThat(AiSourcePolicy.candidates(Feature.TUTOR,Policy.PERSONAL_PREFERRED,Source.PERSONAL,true)).containsExactly(Source.PERSONAL,Source.SYSTEM);
    }
    @Test void exclusivePoliciesNeverFallBackToAnotherSource() {
        assertThat(AiSourcePolicy.candidates(Feature.TUTOR,Policy.SYSTEM_ONLY,Source.PERSONAL,true)).containsExactly(Source.SYSTEM);
        assertThat(AiSourcePolicy.candidates(Feature.TUTOR,Policy.PERSONAL_ONLY,Source.PERSONAL,true)).containsExactly(Source.PERSONAL);
        assertThatThrownBy(()->AiSourcePolicy.candidates(Feature.TUTOR,Policy.PERSONAL_ONLY,Source.PERSONAL,false)).isInstanceOf(AiAccessException.class);
    }
}
