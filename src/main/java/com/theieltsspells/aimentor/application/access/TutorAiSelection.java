package com.theieltsspells.aimentor.application.access;

import com.theieltsspells.shared.ai.AiProvider;
import com.theieltsspells.aimentor.application.access.AiAccessTypes.Source;
import jakarta.validation.constraints.Pattern;

/** UI preference only; no owner, feature, role or credential identifier accepted from the client. */
public record TutorAiSelection(Source source,AiProvider provider,
        @Pattern(regexp="[A-Za-z0-9][A-Za-z0-9._/:-]{0,159}") String model) { }
