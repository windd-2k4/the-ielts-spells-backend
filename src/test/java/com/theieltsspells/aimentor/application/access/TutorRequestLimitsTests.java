package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.aimentor.infrastructure.access.AiAccessRepository;
import org.junit.jupiter.api.Test;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TutorRequestLimitsTests {
    final AiAccessRepository repository=mock(AiAccessRepository.class);
    // Sizing cannot use credentials, reserve quota, enumerate providers or contact a model.
    final AiCredentialResolver resolver=new AiCredentialResolver(repository,null,null,null,null,null,null,null);
    FeaturePolicy policy(Feature feature,int input,int output) {
        return new FeaturePolicy(feature,Policy.SYSTEM_PREFERRED,true,false,50,input,output,0,true);
    }
    @Test void sizingPreservesExistingCapsWithoutLoadingProviderOptions() {
        when(repository.policy(Feature.TUTOR)).thenReturn(policy(Feature.TUTOR,50000,5000));
        assertThat(resolver.tutorRequestLimits(Feature.TUTOR)).isEqualTo(new AiCredentialResolver.TutorRequestLimits(4000,2048,18000));
        verify(repository).policy(Feature.TUTOR);verifyNoMoreInteractions(repository);
    }
    @Test void sizingReReadsPolicyAndRespectsSmallerLimitsForEachFeature() {
        when(repository.policy(Feature.MISTAKE_EXPLANATION)).thenReturn(policy(Feature.MISTAKE_EXPLANATION,1200,300),policy(Feature.MISTAKE_EXPLANATION,800,200));
        assertThat(resolver.tutorRequestLimits(Feature.MISTAKE_EXPLANATION)).isEqualTo(new AiCredentialResolver.TutorRequestLimits(1200,300,1200));
        assertThat(resolver.tutorRequestLimits(Feature.MISTAKE_EXPLANATION)).isEqualTo(new AiCredentialResolver.TutorRequestLimits(800,200,800));
    }
    @Test void sizingRejectsNonTutorFeatures() {
        for(var feature:Feature.values())if(feature!=Feature.TUTOR&&feature!=Feature.MISTAKE_EXPLANATION)
            assertThatThrownBy(()->resolver.tutorRequestLimits(feature)).isInstanceOf(AiAccessException.class);
        verifyNoInteractions(repository);
    }
}
