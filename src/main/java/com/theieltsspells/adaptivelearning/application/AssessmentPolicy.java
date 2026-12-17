package com.theieltsspells.adaptivelearning.application;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
@Service
public class AssessmentPolicy {
    private final int confirmation;
    public AssessmentPolicy(@Value("${app.adaptive-learning.confirmation-evidence:5}") int confirmation) {
        if(confirmation<2) throw new IllegalArgumentException("Confirmation requires at least 2 answers");
        this.confirmation=confirmation;
    }
    public int confirmation() {return confirmation;}
    public String version() {return "evidence-sufficiency-v1:n="+confirmation;}
}
