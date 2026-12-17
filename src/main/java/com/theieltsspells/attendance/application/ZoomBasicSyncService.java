package com.theieltsspells.attendance.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.academic.domain.ClassSession;
import com.theieltsspells.attendance.domain.ZoomSyncJob;
import com.theieltsspells.attendance.infrastructure.persistence.ZoomSyncJobRepository;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomProperties;
import com.theieltsspells.shared.application.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional
public class ZoomBasicSyncService {
    public static final Set<String> EVENTS = Set.of("meeting.started", "meeting.ended", "meeting.participant_joined", "meeting.participant_left");
    private final ZoomSyncJobRepository jobs;
    private final ZoomSyncStore store;
    private final AcademicMembershipService academic;
    private final AttendanceFileImportService files;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final ZoomProperties props;

    public record ChatPerson(@NotBlank @Size(max=200) String name, @Min(1) @Max(100000) int messages) {}
    public record ChatUpload(@NotNull @Size(max=1000) List<@Valid ChatPerson> people,
                             @Min(0) @Max(100000) int privateMessages) {}
    public record Ticket(String token, UUID jobId, String meetingUuid, String meetingId,
                         OffsetDateTime startedAt, OffsetDateTime expiresAt) {}
    public record DeviceStatus(String meetingUuid, String status, boolean canUpload,
                               boolean received, OffsetDateTime endedAt) {}
    public record UploadResult(boolean accepted, boolean duplicate, int draftedStudents, boolean reviewRequired) {}
    private record Presence(String key, String name, String email, String type, OffsetDateTime at) {}
    private record Device(UUID jobId, UUID actor) {}

    public void receive(String event, JsonNode meeting) {
        if (!props.basic() || !EVENTS.contains(event)) return;
        String meetingId = meeting.path("id").asText(), uuid = meeting.path("uuid").asText();
        if (!meetingId.matches("[0-9]{9,12}") || !uuid.matches("[A-Za-z0-9+/=_-]{8,200}")) bad("Định danh cuộc họp không hợp lệ");
        var start = time(meeting.path("start_time").asText());
        jdbc.update("insert into zoom_attendance_sync_jobs(id,meeting_uuid,meeting_id,meeting_started_at,status,source) values(?,?,?,?,'LIVE','BASIC') on conflict(meeting_uuid) do nothing", UUID.randomUUID(),uuid,meetingId,start);
        var job = jobs.lockByMeetingUuid(uuid).orElseThrow();
        if (!"BASIC".equals(job.getSource()) || !meetingId.equals(job.getMeetingId()) || !start.toInstant().equals(job.getMeetingStartedAt().toInstant()))
            throw new ConflictException("Định danh lần họp xung đột với dữ liệu đã nhận.");
        boolean changed = false;
        if (event.equals("meeting.ended")) {
            var end = time(meeting.path("end_time").asText());
            if (!end.isAfter(start) || end.isAfter(start.plusDays(1))) bad("Thời gian kết thúc không hợp lệ");
            if (job.getEndedAt() != null && !job.getEndedAt().toInstant().equals(end.toInstant()))
                throw new ConflictException("Thời gian kết thúc lần họp đã được ghi nhận khác.");
            changed = job.getEndedAt() == null;
            job.setEndedAt(end);
        } else if (event.startsWith("meeting.participant_")) {
            var person = meeting.path("participant");
            String key = person.path("participant_uuid").asText();
            if (key.isBlank()) key = person.path("user_id").asText();
            String name = person.path("user_name").asText().strip();
            String email = person.path("email").asText().strip();
            if (key.isBlank() || key.length() > 200 || name.isBlank() || name.length() > 200 || email.length() > 254) bad("Thông tin người tham gia không hợp lệ");
            String type = event.endsWith("_joined") ? "JOIN" : "LEAVE";
            var at = time(person.path(type.equals("JOIN") ? "join_time" : "leave_time").asText());
            if (at.isBefore(start.minusMinutes(5)) || at.isAfter(start.plusDays(1))) bad("Thời điểm vào/ra không hợp lệ");
            String hash = hash(uuid + "\0" + key + "\0" + type + "\0" + at.toInstant());
            Integer size = jdbc.queryForObject("select count(*) from zoom_presence_events where job_id=?",Integer.class,job.getId());
            if (size != null && size >= 20000) bad("Số sự kiện vượt giới hạn; cần kiểm tra thủ công");
            changed = jdbc.update("insert into zoom_presence_events(event_hash,job_id,participant_key,display_name,email,event_type,occurred_at) values(?,?,?,?,?,?,?) on conflict(event_hash) do nothing",hash,job.getId(),key,name,email.isBlank()?null:email,type,at) > 0;
        }
        if (changed && job.getAutoDraftedAt() != null) job.setErrorCode("BASIC_LATE_EVENT");
        if (changed && job.getAutoDraftedAt() == null) {
            jdbc.update("update zoom_attendance_sync_jobs set auto_draft_attempted_at=null where id=?",job.getId());
            if ("BASIC_NEEDS_REVIEW".equals(job.getErrorCode())) job.setErrorCode(null);
        }
        refresh(job);
    }

    /** Called after explicit teacher/manager binding; BASIC jobs never enter the cloud download worker. */
    public void refreshMapping(String meetingId) {
        for (var value : jobs.findTop50ByMeetingIdAndSourceAndStatus(meetingId,"BASIC","NEEDS_MAPPING"))
            refresh(jobs.lockById(value.getId()).orElseThrow());
    }
    public void refreshJob(UUID id) { refresh(jobs.lockById(id).orElseThrow()); }

    private void refresh(ZoomSyncJob job) {
        if (!"BASIC".equals(job.getSource())) return;
        if (job.getSessionId() == null) job.setSessionId(store.match(new ZoomSyncStore.Claim(job.getId(),null,job.getMeetingId(),job.getMeetingUuid(),job.getMeetingStartedAt(),0)));
        if (job.getSessionId() == null) { job.setStatus("NEEDS_MAPPING"); job.setErrorCode("NO_MATCH"); }
        else {
            if ("NO_MATCH".equals(job.getErrorCode())) job.setErrorCode(null);
            var evidence = combined(job);
            JsonNode node = json.valueToTree(evidence);
            job.setEvidence(node); job.setEvidenceHash(hash(job.getMeetingUuid()+node));
            job.setStatus(job.getEndedAt()==null ? "LIVE" : "READY");
        }
        job.setUpdatedAt(OffsetDateTime.now()); jobs.saveAndFlush(job);
    }

    private ZoomSyncStore.Evidence combined(ZoomSyncJob job) {
        var events = jdbc.query("select participant_key,display_name,email,event_type,occurred_at from zoom_presence_events where job_id=? order by occurred_at,event_type",(r,n) -> new Presence(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getObject(5,OffsetDateTime.class)),job.getId());
        if (Set.of("BASIC_INCOMPLETE","BASIC_AMBIGUOUS_CHAT").contains(Objects.toString(job.getErrorCode(),""))) job.setErrorCode(null);
        var people = new LinkedHashMap<String,ZoomFileParser.Person>();
        var pending = new HashMap<String,OffsetDateTime>();
        boolean incomplete = false;
        for (var e : events) {
            var p = people.computeIfAbsent(e.key(),ignored -> new ZoomFileParser.Person(e.name(),e.email()));
            if (e.type().equals("JOIN")) pending.putIfAbsent(e.key(),e.at());
            else {
                var begin = pending.remove(e.key());
                if (begin != null && e.at().isAfter(begin)) p.intervals.add(new ZoomFileParser.Interval(begin,e.at()));
                else incomplete = true;
            }
        }
        if (!pending.isEmpty()) incomplete = true; // Missing leave events never manufacture attendance duration.
        if (job.getEndedAt()!=null && incomplete && job.getErrorCode()==null) job.setErrorCode("BASIC_INCOMPLETE");
        var names = new HashMap<String,Long>();
        people.values().forEach(p -> names.merge(ZoomFileParser.normalize(p.name),1L,Long::sum));
        people.values().stream().filter(p -> p.email==null && names.get(ZoomFileParser.normalize(p.name))>1)
                .forEach(p -> p.name += " [trùng tên Zoom]");
        int privateCount = 0;
        if (job.getChatEvidence()!=null) {
            var chat = json.convertValue(job.getChatEvidence(),ChatUpload.class); privateCount=chat.privateMessages();
            for (var row : chat.people()) {
                if (names.getOrDefault(ZoomFileParser.normalize(row.name()),0L)>1) {
                    var ambiguous = new ZoomFileParser.Person(row.name()+" [chat cần đối chiếu]",null);
                    ambiguous.messages=row.messages(); people.put("ambiguous-chat:"+ZoomFileParser.normalize(row.name()),ambiguous);
                    if (!"BASIC_LATE_EVENT".equals(job.getErrorCode())) job.setErrorCode("BASIC_AMBIGUOUS_CHAT");
                    continue;
                }
                var matches = people.values().stream().filter(p -> ZoomFileParser.normalize(p.name).equals(ZoomFileParser.normalize(row.name()))).toList();
                if (matches.size()>1) throw new ConflictException("Có nhiều người Zoom cùng tên. Hãy nhập và đối chiếu file thủ công.");
                var p = matches.isEmpty() ? people.computeIfAbsent("chat:"+ZoomFileParser.normalize(row.name()),ignored -> new ZoomFileParser.Person(row.name(),null)) : matches.getFirst();
                p.messages = row.messages();
            }
        }
        return new ZoomSyncStore.Evidence(people.values().stream().map(p -> new ZoomSyncStore.PersonEvidence(p.name,p.email,p.messages,ZoomFileParser.union(p.intervals))).toList(),privateCount);
    }

    public Ticket issue(UUID courseId, UUID sessionId, UUID id, UUID actor) {
        var job = requireJob(courseId,sessionId,id);
        if (!props.basic() || !"BASIC".equals(job.getSource())) throw new ConflictException("Chỉ kết nối máy giáo viên cho lần họp Zoom Basic.");
        byte[] bytes = new byte[32]; new SecureRandom().nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        revoke(courseId,sessionId,id);
        var expiry = OffsetDateTime.now().plusHours(12);
        jdbc.update("insert into zoom_local_chat_tickets(token_hash,job_id,issued_by,expires_at) values(?,?,?,?)",hash(token),id,actor,expiry);
        return new Ticket(token,id,job.getMeetingUuid(),job.getMeetingId(),job.getMeetingStartedAt(),expiry);
    }
    public void revoke(UUID courseId,UUID sessionId,UUID id) {
        requireJob(courseId,sessionId,id);
        jdbc.update("update zoom_local_chat_tickets set revoked=true where job_id=?",id);
    }
    @Transactional(readOnly=true)
    public DeviceStatus deviceStatus(String token) {
        var device = device(token); var job=jobs.findById(device.jobId()).orElseThrow();
        session(job); // A removed or changed session binding invalidates the capability.
        return new DeviceStatus(job.getMeetingUuid(),job.getStatus(),settled(job),job.getChatEvidence()!=null,job.getEndedAt());
    }
    public UploadResult upload(String token,ChatUpload upload) {
        if (!props.isEnabled() || !props.basic()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Đồng bộ Zoom Basic chưa bật");
        var device = device(token); var job=jobs.lockById(device.jobId()).orElseThrow();
        device(token); // Recheck after taking the job lock: concurrent revocation must win.
        var session = session(job);
        if (!settled(job)) throw new ConflictException("Cuộc họp chưa kết thúc hoặc đang chờ sự kiện đến muộn. Chương trình sẽ tự thử lại.");
        int total=upload.people().stream().mapToInt(ChatPerson::messages).sum();
        if(total>100000) bad("Số tin nhắn vượt giới hạn");
        var seen=new HashSet<String>();
        for(var p:upload.people()) if(!seen.add(ZoomFileParser.normalize(p.name()))) bad("Tên người gửi bị lặp trong bản tổng hợp");
        var canonical=new ChatUpload(upload.people().stream().map(p -> new ChatPerson(p.name().strip(),p.messages())).sorted(Comparator.comparing(p -> ZoomFileParser.normalize(p.name()))).toList(),upload.privateMessages());
        JsonNode node=json.valueToTree(canonical);
        if(job.getChatEvidence()!=null && job.getChatEvidence().equals(node)) return new UploadResult(true,true,0,job.getAutoDraftedAt()==null);
        if(job.getAutoDraftedAt()!=null && job.getChatEvidence()!=null) throw new ConflictException("Đã điền nháp từ bản chat trước. Kiểm tra thay đổi trong bảng điểm danh trước khi nhập lại.");
        job.setChatEvidence(node); refresh(job);
        int count=files.autoDraftParsed(session.getCourseId(),session.getId(),store.evidence(job).parsed(),job.getEvidenceHash(),device.actor());
        if(count>0) job.setAutoDraftedAt(OffsetDateTime.now());
        jobs.saveAndFlush(job);
        return new UploadResult(true,false,count,true);
    }

    private boolean settled(ZoomSyncJob job) { return job.getEndedAt()!=null && !job.getEndedAt().plusSeconds(60).isAfter(OffsetDateTime.now()); }
    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="${app.zoom.poll-millis:20000}")
    public void draftSettled() {
        if (!props.isEnabled() || !props.basic()) return;
        var ready = jdbc.queryForList("select id from zoom_attendance_sync_jobs where source='BASIC' and status='READY' and auto_drafted_at is null and auto_draft_attempted_at is null and ended_at < now()-interval '60 seconds' order by ended_at limit 50", UUID.class);
        // Each job has an independent transaction; review-only jobs cannot starve later sessions.
        for (var id : ready) {
            try { draftTransaction.executeWithoutResult(status -> draftPresence(id)); }
            catch (ConflictException ignored) { jdbc.update("update zoom_attendance_sync_jobs set auto_draft_attempted_at=now() where id=?", id); }
        }
    }
    @org.springframework.beans.factory.annotation.Autowired
    public void useTransactions(org.springframework.transaction.PlatformTransactionManager manager) {
        draftTransaction = new org.springframework.transaction.support.TransactionTemplate(manager);
        draftTransaction.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }
    private org.springframework.transaction.support.TransactionTemplate draftTransaction;
    private void draftPresence(UUID id) {
        var job = jobs.lockById(id).orElseThrow();
        if (!settled(job) || job.getAutoDraftedAt()!=null || !"READY".equals(job.getStatus())) return;
        jdbc.update("update zoom_attendance_sync_jobs set auto_draft_attempted_at=now() where id=?", id);
        if ("BASIC_INCOMPLETE".equals(job.getErrorCode())) return;
        var s = session(job);
        int count = files.autoDraftParsed(s.getCourseId(),s.getId(),store.evidence(job).parsed(),job.getEvidenceHash(),null);
        if (count > 0) job.setAutoDraftedAt(OffsetDateTime.now());
        else if (job.getErrorCode()==null) job.setErrorCode("BASIC_NEEDS_REVIEW");
        jobs.saveAndFlush(job);
    }
    private ZoomSyncJob requireJob(UUID courseId,UUID sessionId,UUID id) {
        academic.session(courseId,sessionId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        return jobs.lockById(id).filter(j -> sessionId.equals(j.getSessionId())).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy lần họp của buổi học"));
    }
    private ClassSession session(ZoomSyncJob job) {
        return academic.zoomSessions(job.getMeetingId()).stream().filter(s -> s.getId().equals(job.getSessionId())).findFirst()
                .orElseThrow(() -> new ConflictException("Liên kết buổi học đã thay đổi. Cần tạo lại kết nối máy giáo viên."));
    }
    private Device device(String token) {
        if (token==null || !token.matches("[A-Za-z0-9_-]{43}")) throw unauthorized();
        var result=jdbc.query("select job_id,issued_by from zoom_local_chat_tickets where token_hash=? and not revoked and expires_at>now()",(r,n) -> new Device(r.getObject(1,UUID.class),r.getObject(2,UUID.class)),hash(token));
        if(result.size()!=1) throw unauthorized();
        return result.getFirst();
    }
    private static OffsetDateTime time(String value) { try { return OffsetDateTime.parse(value); } catch(Exception e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Thiếu thời điểm sự kiện Zoom hợp lệ"); } }
    private static void bad(String message) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,message); }
    private static ResponseStatusException unauthorized() { return new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Mã kết nối hết hạn hoặc đã thu hồi"); }
    static String hash(String s) { try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8))); } catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); } }
}
