package com.theieltsspells.progress;

import com.theieltsspells.progress.application.StudentVocabularyApplicationService;
import com.theieltsspells.shared.application.TutorLearningContext.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.*;
import static com.theieltsspells.shared.application.TutorLearningContext.*;

@Service
@RequiredArgsConstructor
public class TutorVocabularySource {
    private final StudentVocabularyApplicationService vocabulary;
    public List<Option> options(UUID owner) {return vocabulary.notebook(owner).cards().stream().limit(100).map(c->new Option(new Ref(Type.VOCABULARY_ITEM,c.id(),null,null),c.term())).toList();}
    public Context resolve(UUID owner,Ref ref) {
        var card=vocabulary.notebook(owner).cards().stream().filter(c->c.id().equals(ref.resourceId())).findFirst().orElseThrow(com.theieltsspells.shared.application.TutorLearningContext::unavailable);
        var data=Map.<String,Object>of("term",card.term(),"meaning",Objects.toString(card.meaning(),""),"example",Objects.toString(card.exampleSentence(),""),"partOfSpeech",Objects.toString(card.partOfSpeech(),""));
        return new Context(1,new Ref(Type.VOCABULARY_ITEM,card.id(),null,null),card.term(),"AUTHORIZED","AVAILABLE",data.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length,"/student/flashcards",data,List.of(),List.of("Nội dung trong sổ từ của bạn; ví dụ mới của AI cần được phân biệt với dữ liệu đã lưu. Không tự lưu từ."));
    }
}
