package com.theieltsspells.attendance.application;

import com.fasterxml.jackson.databind.*;
import com.theieltsspells.attendance.domain.ZoomSyncJob;
import com.theieltsspells.attendance.infrastructure.persistence.ZoomSyncJobRepository;
import com.theieltsspells.academic.application.AcademicMembershipService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.*;
import java.util.*;
import java.security.*;
import java.nio.charset.StandardCharsets;

@Service @RequiredArgsConstructor
public class ZoomSyncStore {
    private final ZoomSyncJobRepository jobs;
    private final JdbcTemplate jdbc;
    private final AcademicMembershipService academic;
    private final ObjectMapper json;
    public record Claim(UUID id,UUID token,String meetingId,String meetingUuid,OffsetDateTime startedAt,int attempt) {}
    public record PersonEvidence(String name,String email,int messages,List<ZoomFileParser.Interval> intervals) {}
    public record Evidence(List<PersonEvidence> people,int privateMessages) {
        public ZoomFileParser.Parsed parsed() {
            return new ZoomFileParser.Parsed(people.stream().map(p -> { var person=new ZoomFileParser.Person(p.name(),p.email()); person.messages=p.messages(); person.intervals.addAll(p.intervals()); return person; }).toList(), privateMessages);
        }
    }
    @Transactional
    public void enqueue(String meetingId,String uuid,OffsetDateTime start) {
        jdbc.update("insert into zoom_attendance_sync_jobs(id,meeting_uuid,meeting_id,meeting_started_at,status) values(?,?,?,?,'QUEUED') on conflict(meeting_uuid) do nothing", UUID.randomUUID(),uuid,meetingId,start);
    }
    @Transactional
    public void requestChat(String uuid) {
        // A later recording can enrich evidence without overwriting any existing attendance rows.
        jdbc.update("update zoom_attendance_sync_jobs set chat_requested=true, status=case when status='READY' then 'QUEUED' else status end, attempts=case when status='READY' then 0 else attempts end, next_attempt_at=case when status='READY' then now() else next_attempt_at end where meeting_uuid=? and source='CLOUD' and not chat_requested", uuid);
    }
    @Transactional
    public Optional<Claim> claim() {
        var now=OffsetDateTime.now();
        // Exhausted leases must become visible failures rather than remain PROCESSING forever.
        jdbc.update("update zoom_attendance_sync_jobs set status='FAILED', error_code='ZOOM_UNAVAILABLE', lease_token=null where status='PROCESSING' and attempts>=5 and next_attempt_at<=?",now);
        return jobs.claimable(now).map(j -> {
            j.setStatus("PROCESSING"); j.setAttempts(j.getAttempts()+1); j.setLeaseToken(UUID.randomUUID());
            j.setNextAttemptAt(now.plusMinutes(10)); j.setUpdatedAt(now); jobs.saveAndFlush(j);
            return new Claim(j.getId(),j.getLeaseToken(),j.getMeetingId(),j.getMeetingUuid(),j.getMeetingStartedAt(),j.getAttempts());
        });
    }
    @Transactional
    public UUID match(Claim claim) {
        var exact=academic.zoomSession(claim.meetingUuid());
        if(exact.isPresent()) {
            if(!claim.meetingId().equals(exact.get().getZoomMeetingId())) return null;
            return exact.get().getId();
        }
        var created = jdbc.queryForList("select session_id from zoom_session_rooms where meeting_id=? and state='READY'", UUID.class, claim.meetingId());
        if (created.size()==1 && academic.zoomSessions(claim.meetingId()).stream().anyMatch(s -> s.getId().equals(created.getFirst()))) return created.getFirst();
        var matches=academic.zoomSessions(claim.meetingId()).stream()
                .filter(s -> s.getZoomMeetingUuid()==null && Math.abs(Duration.between(s.getStartsAt(),claim.startedAt()).toMinutes())<=30 && s.getEndsAt().isAfter(claim.startedAt())).toList();
        return matches.size()==1?matches.getFirst().getId():null;
    }
    @Transactional
    public void complete(Claim claim,UUID sessionId,ZoomFileParser.Parsed parsed) {
        var job=owned(claim); if(job==null) return;
        var evidence=new Evidence(parsed.people().stream().map(p -> new PersonEvidence(p.name,p.email,p.messages,List.copyOf(p.intervals))).toList(),parsed.privateMessages());
        var node=json.valueToTree(evidence);
        job.setSessionId(sessionId); job.setEvidence(node); job.setEvidenceHash(hash(claim.meetingUuid()+node.toString()));
        job.setStatus("READY"); job.setErrorCode(null); job.setLeaseToken(null); job.setUpdatedAt(OffsetDateTime.now()); jobs.save(job);
    }
    @Transactional
    public void failure(Claim claim,UUID sessionId,String code,boolean retry) {
        var job=owned(claim); if(job==null) return;
        job.setSessionId(sessionId); job.setErrorCode(code); job.setLeaseToken(null);
        job.setStatus(code.equals("NO_MATCH")?"NEEDS_MAPPING":retry && claim.attempt()<5?"RETRY":"FAILED");
        job.setNextAttemptAt(OffsetDateTime.now().plusSeconds(Math.min(3600,60L << claim.attempt())));
        job.setUpdatedAt(OffsetDateTime.now()); jobs.save(job);
    }
    public Evidence evidence(ZoomSyncJob job) {
        try { return json.treeToValue(job.getEvidence(),Evidence.class); }
        catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Không đọc được dữ liệu đồng bộ Zoom"); }
    }
    private ZoomSyncJob owned(Claim c) { return jobs.lockById(c.id()).filter(j -> c.token().equals(j.getLeaseToken())).orElse(null); }
    private static String hash(String s) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
