package com.theieltsspells.shared.ai;

import java.util.UUID;

/** Portal-owned placement bindings. Testing never reads another module's repositories. */
public interface OfficialAiAssessmentBoundary {
    boolean placement(UUID attemptId,UUID owner);
}
