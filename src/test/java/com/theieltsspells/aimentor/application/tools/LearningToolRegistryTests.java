package com.theieltsspells.aimentor.application.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.aimentor.application.access.AiAccessException;
import com.theieltsspells.shared.ai.AiProvider;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class LearningToolRegistryTests {
    final ObjectMapper json=new ObjectMapper();
    final LearningToolRegistry registry=new LearningToolRegistry(json,true,"","OPENAI:qa-model");
    @Test void fixedRegistryContainsFourConfirmedWritesAndNoArbitraryExecutionOrConfirmationTool() {
        assertThat(registry.inventory()).hasSize(16);
        assertThat(registry.inventory().stream().filter(d->d.classification().equals("WRITE"))).hasSize(4).allMatch(d->d.confirmation().equals("EXPLICIT_BACKEND_CONFIRMATION")&&d.schemaVersion()==1);
        for(String name:new String[]{"run_sql","fetch_url","confirm_action","rate_flashcard","update_mastery","save_study_plan"})assertThatThrownBy(()->registry.require(name)).isInstanceOf(AiAccessException.class);
    }
    @Test void strictSchemaRejectsUnknownOwnerPriorityNullAndOversizedArguments() throws Exception {
        for(String input:new String[]{"{\"word\":\"x\",\"meaning\":\"y\",\"ownerId\":\"other\"}","{\"word\":\"x\",\"meaning\":null}","{\"word\":\"x\"}","{\"word\":\"x\",\"meaning\":\"y\",\"confirmed\":true}"}) {
            var node=json.readTree(input);assertThatThrownBy(()->registry.validate("save_vocabulary",node)).isInstanceOf(AiAccessException.class);
        }
        assertThatThrownBy(()->registry.validate("create_practice_session",json.readTree("{\"count\":41}"))).isInstanceOf(AiAccessException.class);
        assertThatThrownBy(()->registry.validate("create_practice_session",json.readTree("{\"count\":2.5}"))).isInstanceOf(AiAccessException.class);
        assertThatThrownBy(()->registry.validate("save_vocabulary",json.readTree("{\"word\":\""+"x".repeat(201)+"\",\"meaning\":\"y\"}"))).isInstanceOf(AiAccessException.class);
    }
    @Test void disabledToolsAndUnknownModelStayUnavailableWithoutChangingOrdinaryChatCapabilities() {
        var limited=new LearningToolRegistry(json,true,"save_vocabulary","");
        assertThatThrownBy(()->limited.require("save_vocabulary")).isInstanceOf(AiAccessException.class);
        assertThat(limited.nativeSupported(AiProvider.OPENAI,"qa-model")).isFalse();
        assertThat(registry.nativeSupported(AiProvider.OPENAI,"qa-model")).isTrue();
        assertThat(registry.nativeSupported(AiProvider.valueOf("CUSTOM_00000000-0000-0000-0000-000000000000"),"qa-model")).isFalse();
        assertThat(new LearningToolRegistry(json,false,"","OPENAI:qa-model").nativeSupported(AiProvider.OPENAI,"qa-model")).isFalse();
    }
}
