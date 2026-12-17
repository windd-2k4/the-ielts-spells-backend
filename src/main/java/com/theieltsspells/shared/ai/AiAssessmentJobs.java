package com.theieltsspells.shared.ai;

import java.util.UUID;

/** Testing owns persisted attempt classification, independently of credential resolution. */
public interface AiAssessmentJobs {
    enum Kind { WRITING, SPEAKING }
    record Execution(UUID evaluationId,UUID attemptId,UUID owner,AiBusinessAccess.BusinessFeature feature,
            UUID businessRequestId,Kind kind,boolean forceSystem) { }
    void register(UUID evaluationId,UUID attemptId,UUID owner,Kind kind,boolean forceSystem);
    Execution load(UUID evaluationId,UUID sourceId,Kind kind);
    void requireCurrent(Execution execution,boolean lock);
    AiBusinessAccess.Call call(Execution execution);
    AiBusinessAccess.BusinessFeature describe(UUID attemptId,UUID owner,Kind kind);
}
