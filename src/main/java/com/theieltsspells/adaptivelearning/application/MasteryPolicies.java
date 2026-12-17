package com.theieltsspells.adaptivelearning.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.adaptivelearning.domain.MasteryKernel;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service @RequiredArgsConstructor
public class MasteryPolicies {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    @Value("${app.adaptive-learning.mastery-version:weighted-average-v2}")
    private String activeVersion;
    public String activeVersion() {return activeVersion;}
    public MasteryKernel.Policy active() {return get(activeVersion);}
    public MasteryKernel.Policy get(String version) {
        var values=jdbc.queryForList("select parameters::text from public.adaptive_mastery_policies where version=?",String.class,version);
        if(values.isEmpty()) throw new com.theieltsspells.shared.application.ConflictException("Không tìm thấy phiên bản mastery policy");
        String json=values.getFirst();
        try {return mapper.readValue(json,MasteryKernel.Policy.class);}
        catch(Exception e) {throw new IllegalStateException("Cannot load mastery policy "+version,e);}
    }
}
