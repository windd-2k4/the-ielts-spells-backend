package com.theieltsspells.aimentor.application.access;

import java.util.List;
import static com.theieltsspells.aimentor.application.access.AiAccessTypes.*;

/** Candidate order only; each candidate still needs eligibility, credential and quota checks. */
public final class AiSourcePolicy {
    private AiSourcePolicy() { }
    public static List<Source> candidates(Feature feature, Policy policy, Source preference, boolean consent) {
        if(feature.official() || policy==Policy.SYSTEM_ONLY) return List.of(Source.SYSTEM);
        if(policy==Policy.PERSONAL_ONLY) {
            if(!consent) throw AiAccessException.denied();
            return List.of(Source.PERSONAL);
        }
        if(!consent || preference!=Source.PERSONAL) return List.of(Source.SYSTEM);
        return policy==Policy.PERSONAL_PREFERRED ? List.of(Source.PERSONAL,Source.SYSTEM) : List.of(Source.SYSTEM,Source.PERSONAL);
    }
}
