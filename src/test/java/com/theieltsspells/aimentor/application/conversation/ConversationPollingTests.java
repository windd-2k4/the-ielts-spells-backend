package com.theieltsspells.aimentor.application.conversation;

import com.theieltsspells.aimentor.application.tools.LearningToolActionService;
import com.theieltsspells.aimentor.infrastructure.conversation.ConversationRepository;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.*;
import static com.theieltsspells.aimentor.application.conversation.ConversationTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConversationPollingTests {
    final UUID owner=UUID.randomUUID(), id=UUID.randomUUID();
    final ConversationRepository repository=mock(ConversationRepository.class);
    final LearningContextService contexts=mock(LearningContextService.class);
    final LearningToolActionService tools=mock(LearningToolActionService.class);
    final ConversationService service=new ConversationService(repository,contexts,tools);
    Generation generation(Long input,Long output) {
        return new Generation(id,UUID.randomUUID(),UUID.randomUUID(),Status.STREAMING,"SYSTEM","OPENAI","qa-model",null,input,output,false,null,3,Instant.now(),null,null,false);
    }
    @Test void pollingUsesOwnedGenerationWithoutRebuildingLearningData() {
        var current=generation(null,null);
        when(repository.generation(owner,id,false)).thenReturn(current);
        assertThat(service.progress(owner,id)).isSameAs(current);
        verify(repository).generation(owner,id,false);
        verify(repository).rows(contains("created_at<now()-interval '90 seconds'"),eq(owner));
        verifyNoInteractions(contexts,tools);
    }
    @Test void fullGenerationReadStillBuildsAuthorizedLearningView() {
        when(repository.generation(owner,id,false)).thenReturn(generation(null,null));
        var view=new LearningContextService.Pinned(null,List.of(),true);
        when(contexts.view(owner,id)).thenReturn(view);
        assertThat(service.get(owner,id).learningContext()).isSameAs(view);
    }
    @Test void duplicateKnownUsageDoesNotWriteAnotherEventOrChangeCounts() {
        when(repository.generation(owner,id,true)).thenReturn(generation(12L,28L));
        service.measured(owner,id,12L,28L);
        verify(repository).generation(owner,id,true);
        verifyNoMoreInteractions(repository);
    }
    @Test void changedUsageStillWritesTheExactProviderCounts() {
        when(repository.generation(owner,id,true)).thenReturn(generation(12L,28L));
        service.measured(owner,id,12L,29L);
        verify(repository).event(id,"usage",Map.of("inputTokens",12L,"outputTokens",29L));
    }
    @Test void unknownUsageRemainsUnknownAndIsNotReplacedWithZero() {
        when(repository.generation(owner,id,true)).thenReturn(generation(null,null));
        service.measured(owner,id,null,null);
        var expected=new HashMap<String,Object>();expected.put("inputTokens",null);expected.put("outputTokens",null);
        verify(repository).event(id,"usage",expected);
    }
}
