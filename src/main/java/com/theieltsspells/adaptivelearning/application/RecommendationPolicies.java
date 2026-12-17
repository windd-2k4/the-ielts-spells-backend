package com.theieltsspells.adaptivelearning.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.domain.RecommendationPriority;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service @RequiredArgsConstructor
public class RecommendationPolicies {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    @Value("${app.adaptive-learning.recommendation-version:priority-frequency-v2}") private String version;
    public String version() { return version; }
    public RecommendationPriority.Policy active() {
        String value=jdbc.queryForObject("select parameters::text from adaptive_recommendation_policies where version=?",String.class,version);
        try { return mapper.readValue(value,RecommendationPriority.Policy.class); }
        catch(Exception e) { throw new IllegalStateException("Invalid recommendation policy "+version,e); }
    }
}
