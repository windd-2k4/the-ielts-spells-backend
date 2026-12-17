package com.theieltsspells.attendance.application;

import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.attendance.application.dto.AttendanceImportContracts.*;
import com.theieltsspells.attendance.application.dto.*;
import com.theieltsspells.attendance.domain.*;
import com.theieltsspells.attendance.infrastructure.persistence.*;
import com.theieltsspells.shared.application.*;
import com.theieltsspells.shared.persistence.enums.AttendanceStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.security.*;
import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AttendanceFileImportService {
    private final AcademicMembershipService academic;
    private final AttendanceApplicationService attendance;
    private final AttendanceRulesRepository rules;
    private final AttendanceImportRepository imports;
    private final ZoomParticipantRepository participants;
    private final AttendanceRecordRepository records;

    public Rules rules(UUID courseId) {
        requireCourse(courseId);
        return view(rules.findById(courseId).orElseGet(() -> new AttendanceRules()));
    }
    @Transactional
    public Rules updateRules(UUID courseId, Rules request, UUID actor) {
        requireCourse(courseId);
        try { ZoneId.of(request.timeZone()); } catch (DateTimeException e) { throw new BusinessRuleException("Múi giờ không hợp lệ"); }
        if (request.confirmed() && (request.minimumAttendancePercent() == null || request.lateMinutes() == null || request.earlyLeaveMinutes() == null))
            throw new BusinessRuleException("Cần đủ ba ngưỡng trước khi xác nhận quy tắc.");
        var value = rules.findById(courseId).orElseGet(AttendanceRules::new);
        value.setCourseId(courseId); value.setMinimumAttendancePercent(request.minimumAttendancePercent());
        value.setLateMinutes(request.lateMinutes()); value.setEarlyLeaveMinutes(request.earlyLeaveMinutes());
        value.setTimeZone(request.timeZone()); value.setConfirmed(request.confirmed());
        value.setUpdatedBy(actor); value.setUpdatedAt(OffsetDateTime.now());
        return view(rules.saveAndFlush(value));
    }
    @Transactional
    public Preview preview(UUID courseId, UUID sessionId, MultipartFile chat, MultipartFile csv, UUID actor) {
        attendance.initialize(courseId, sessionId, actor);
        return prepare(courseId, sessionId, chat, csv);
    }
    private Preview prepare(UUID courseId, UUID sessionId, MultipartFile chat, MultipartFile csv) {
        var policy = rules(courseId);
        String chatText = read(chat, ".txt"), csvText = read(csv, ".csv");
        if (chatText == null && csvText == null) throw new BusinessRuleException("Chọn ít nhất một file chat TXT hoặc báo cáo CSV.");
        String fileHash = digest("chat:" + Objects.toString(chatText, "") + "\u0000csv:" + Objects.toString(csvText, ""));
        return prepareParsed(courseId, sessionId, ZoomFileParser.parse(chatText, csvText, ZoneId.of(policy.timeZone())), fileHash);
    }
    @Transactional
    public Preview previewParsed(UUID courseId, UUID sessionId, ZoomFileParser.Parsed parsed, String fileHash, UUID actor) {
        attendance.initialize(courseId, sessionId, actor);
        return prepareParsed(courseId, sessionId, parsed, fileHash);
    }
    private Preview prepareParsed(UUID courseId, UUID sessionId, ZoomFileParser.Parsed parsed, String fileHash) {
        var session = academic.lockAttendanceSession(courseId, sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        var sheet = attendance.getSheet(courseId, sessionId);
        if (sheet.session().sheetStatus() == AttendanceSheetStatus.LOCKED) throw new ConflictException("Bảng đã khóa. Quản lý cần mở lại trước khi nhập file.");
        var policy = rules(courseId);
        var warnings = new ArrayList<String>();
        warnings.add("Mỗi tin nhắn công khai có nội dung = 1 lượt; không đánh giá đáp án đúng/sai. Không có chat không đồng nghĩa vắng.");
        if (!policy.confirmed()) warnings.add("Chưa xác nhận ngưỡng chuyên cần. Trạng thái đề xuất là Chưa đánh dấu; giáo viên quyết định.");
        if (parsed.privateMessages() > 0) warnings.add("Đã loại " + parsed.privateMessages() + " tin nhắn riêng.");
        warnings.add("Hãy kiểm tra đúng file của buổi học. File chat không cung cấp bằng chứng chắc chắn về ngày hoặc mã cuộc họp.");
        var output = new ArrayList<Row>(); int index = 0;
        var roster = sheet.students();
        for (var person : parsed.people()) {
            var candidates = roster.stream().filter(s -> person.email != null && ZoomFileParser.normalize(person.email).equals(ZoomFileParser.normalize(s.email()))).toList();
            if (candidates.isEmpty()) candidates = roster.stream().filter(s -> ZoomFileParser.normalize(person.name).equals(ZoomFileParser.normalize(s.fullName())) || ZoomFileParser.normalize(person.name).equals(ZoomFileParser.normalize(s.studentCode()))).toList();
            UUID match = candidates.size() == 1 ? candidates.getFirst().studentId() : null;
            String warning = match == null ? "Tên chưa khớp hoặc trùng; chọn học viên hoặc Bỏ qua." : null;
            var intervals = ZoomFileParser.union(person.intervals);
            OffsetDateTime joined = intervals.isEmpty() ? null : intervals.getFirst().start();
            OffsetDateTime left = intervals.isEmpty() ? null : intervals.getLast().end();
            Integer seconds = intervals.isEmpty() ? null : Math.toIntExact(intervals.stream().mapToLong(i -> {
                var start = i.start().isAfter(session.getStartsAt()) ? i.start() : session.getStartsAt();
                var end = i.end().isBefore(session.getEndsAt()) ? i.end() : session.getEndsAt();
                return Math.max(0, Duration.between(start, end).getSeconds());
            }).sum());
            AttendanceStatus status = AttendanceStatus.PENDING;
            if (seconds != null && seconds == 0) warning = "Thời gian không giao với buổi học đã chọn. Kiểm tra ngày và múi giờ; chưa đề xuất điểm danh.";
            if (policy.confirmed() && seconds != null && seconds > 0) {
                long scheduled = Duration.between(session.getStartsAt(), session.getEndsAt()).getSeconds();
                if (scheduled <= 0) throw new BusinessRuleException("Lịch buổi học có thời lượng không hợp lệ");
                status = seconds * 100L < scheduled * policy.minimumAttendancePercent() ? AttendanceStatus.ABSENT
                        : joined.isAfter(session.getStartsAt().plusMinutes(policy.lateMinutes())) ? AttendanceStatus.LATE
                        : left.isBefore(session.getEndsAt().minusMinutes(policy.earlyLeaveMinutes())) ? AttendanceStatus.LEFT_EARLY : AttendanceStatus.PRESENT;
            }
            output.add(new Row(Integer.toString(index++), person.name, person.email, person.messages, joined, left, seconds, match, status, warning));
        }
        // Include current sheet and policy in the confirmation fingerprint: stale previews cannot overwrite edits.
        String fingerprint = fileHash + ":" + digest(sheet.toString() + policy.toString());
        return new Preview(fingerprint, imports.existsBySessionIdAndFileHash(sessionId, fileHash), policy, output, warnings);
    }
    @Transactional
    public AttendanceSheetResponse confirm(UUID courseId, UUID sessionId, MultipartFile chat, MultipartFile csv, Confirm request, UUID actor) {
        var preview = prepare(courseId, sessionId, chat, csv);
        var parsed = ZoomFileParser.parse(read(chat, ".txt"), read(csv, ".csv"), ZoneId.of(preview.rules().timeZone()));
        return confirmParsed(courseId, sessionId, parsed, preview.fingerprint().split(":", 2)[0], request, actor, "zoom_file");
    }
    @Transactional
    public AttendanceSheetResponse autoDraft(UUID courseId, UUID sessionId, MultipartFile chat, MultipartFile csv, UUID actor) {
        if (csv == null || csv.isEmpty())
            throw new BusinessRuleException("Chọn báo cáo người tham gia CSV. File chat là tùy chọn.");
        attendance.initialize(courseId, sessionId, actor);
        var preview = prepare(courseId, sessionId, chat, csv);
        var parsed = ZoomFileParser.parse(read(chat, ".txt"), read(csv, ".csv"), ZoneId.of(preview.rules().timeZone()));
        int count = autoDraftParsed(courseId, sessionId, parsed, preview.fingerprint().split(":", 2)[0], actor, "zoom_file");
        if (count == 0) throw new BusinessRuleException("Không có học viên nào khớp duy nhất để tự động điền. Hãy dùng đối chiếu thủ công.");
        return attendance.getSheet(courseId, sessionId);
    }
    @Transactional
    public AttendanceSheetResponse confirmParsed(UUID courseId, UUID sessionId, ZoomFileParser.Parsed parsed, String fileHash, Confirm request, UUID actor, String source) {
        var preview = prepareParsed(courseId, sessionId, parsed, fileHash);
        if (!MessageDigest.isEqual(preview.fingerprint().getBytes(StandardCharsets.UTF_8), request.fingerprint().getBytes(StandardCharsets.UTF_8)))
            throw new ConflictException("Dữ liệu hoặc quy tắc đã thay đổi. Hãy tạo lại bản xem trước.");
        if (preview.alreadyImported()) throw new ConflictException("Bộ file này đã được nhập vào buổi học; không cộng thêm lần nữa.");
        var byStudent = new HashMap<UUID, AttendanceRecord>();
        records.findRosterBySessionId(sessionId).forEach(r -> byStudent.put(r.getStudentId(), r));
        var rowByKey = new HashMap<String, Row>(); preview.rows().forEach(r -> rowByKey.put(r.key(), r));
        var seenKeys = new HashSet<String>();
        var entries = new ArrayList<AttendanceEntryRequest>();
        var selected = new ArrayList<Row>();
        var chosenByStudent = new LinkedHashMap<UUID, List<Row>>();
        var statusByStudent = new HashMap<UUID, AttendanceStatus>();
        for (var choice : request.choices()) {
            if (!seenKeys.add(choice.key()) || !rowByKey.containsKey(choice.key())) throw new BusinessRuleException("Dòng nhập không hợp lệ hoặc bị lặp.");
            if (choice.studentId() == null) continue;
            var record = byStudent.get(choice.studentId());
            if (record == null) throw new BusinessRuleException("Học viên không thuộc danh sách buổi học.");
            if (record.getUpdatedBy() != null || record.getParticipantId() != null || record.getStatus() != AttendanceStatus.PENDING || Boolean.TRUE.equals(record.getIsConfirmed()))
                throw new ConflictException("Học viên đã có dữ liệu điểm danh. Giữ nguyên dữ liệu cũ và bỏ chọn dòng này.");
            if (statusByStudent.containsKey(choice.studentId()) && statusByStudent.get(choice.studentId()) != choice.status())
                throw new BusinessRuleException("Các tên Zoom của cùng học viên cần có cùng trạng thái duyệt.");
            statusByStudent.put(choice.studentId(), choice.status());
            chosenByStudent.computeIfAbsent(choice.studentId(), ignored -> new ArrayList<>()).add(rowByKey.get(choice.key()));
        }
        var session = academic.session(courseId, sessionId).orElseThrow();
        for (var group : chosenByStudent.entrySet()) {
            var aliases = group.getValue();
            var intervals = ZoomFileParser.union(aliases.stream().flatMap(r -> parsed.people().get(Integer.parseInt(r.key())).intervals.stream()).toList());
            var joined = intervals.isEmpty() ? null : intervals.getFirst().start();
            var left = intervals.isEmpty() ? null : intervals.getLast().end();
            Integer seconds = intervals.isEmpty() ? null : Math.toIntExact(intervals.stream().mapToLong(i -> {
                var start = i.start().isAfter(session.getStartsAt()) ? i.start() : session.getStartsAt();
                var end = i.end().isBefore(session.getEndsAt()) ? i.end() : session.getEndsAt();
                return Math.max(0, Duration.between(start, end).getSeconds());
            }).sum());
            int messages = aliases.stream().mapToInt(Row::interactionCount).sum();
            String name = aliases.stream().map(Row::displayName).distinct().collect(java.util.stream.Collectors.joining(" / "));
            selected.add(new Row("", name, aliases.getFirst().email(), messages, joined, left, seconds, group.getKey(), statusByStudent.get(group.getKey()), null));
            entries.add(new AttendanceEntryRequest(group.getKey(), statusByStudent.get(group.getKey()), joined, left, seconds, messages, byStudent.get(group.getKey()).getAdjustmentReason()));
        }
        if (entries.isEmpty()) throw new BusinessRuleException("Chọn ít nhất một học viên chưa có dữ liệu để nhập.");
        var value = new AttendanceImport(); value.setSessionId(sessionId); value.setSource(source);
        value.setFileHash(preview.fingerprint().split(":", 2)[0]); value.setImportedBy(actor); value.setImportedAt(OffsetDateTime.now());
        value.setMetadata(Map.of("kind", source.equals("zoom_api") ? "ZOOM" : "ZOOM_FILE", "countingRule", "PUBLIC_NONEMPTY_MESSAGE", "rules", preview.rules(), "rows", entries.size(), "skipped", request.choices().stream().filter(c -> c.studentId() == null).count(), "fingerprint", preview.fingerprint()));
        imports.saveAndFlush(value);
        attendance.saveDraft(courseId, sessionId, new BulkUpdateAttendanceRequest(entries), actor);
        for (int i = 0; i < entries.size(); i++) {
            var row = selected.get(i); var record = byStudent.get(entries.get(i).studentId());
            var participant = new ZoomParticipant(); participant.setImportId(value.getId()); participant.setDisplayName(row.displayName());
            participant.setEmail(row.email()); participant.setJoinedAt(row.joinedAt()); participant.setLeftAt(row.leftAt());
            participant.setDurationSeconds(row.durationSeconds()); participant.setRawPayload(Map.of("interactionCount", row.interactionCount()));
            participant = participants.saveAndFlush(participant);
            record.setParticipantId(participant.getId()); record.setMatchMethod(source.equals("zoom_api") ? "zoom" : "zoom_file"); records.save(record);
        }
        return attendance.getSheet(courseId, sessionId);
    }
    public List<Receipt> history(UUID courseId, UUID sessionId) {
        academic.session(courseId, sessionId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        return imports.findBySessionIdOrderByImportedAtDesc(sessionId).stream().map(i -> new Receipt(i.getId(), i.getImportedAt(), i.getSource(), i.getMetadata())).toList();
    }
    /** A scoped device may fill only untouched, uniquely matched rows; final locking remains manual. */
    @Transactional
    public int autoDraftParsed(UUID courseId, UUID sessionId, ZoomFileParser.Parsed parsed, String hash, UUID actor) {
        return autoDraftParsed(courseId, sessionId, parsed, hash, actor, "zoom_api");
    }
    private int autoDraftParsed(UUID courseId, UUID sessionId, ZoomFileParser.Parsed parsed, String hash, UUID actor, String source) {
        // Keep the original evidence available for manually matching the remaining people.
        hash = hash + "-auto";
        var preview = previewParsed(courseId, sessionId, parsed, hash, actor);
        if (preview.alreadyImported()) return 0;
        var eligible = attendance.getSheet(courseId, sessionId).students().stream()
                .filter(AttendanceStudentRowResponse::importEligible).map(AttendanceStudentRowResponse::studentId)
                .collect(java.util.stream.Collectors.toSet());
        var choices = preview.rows().stream().map(row -> new Choice(row.key(),
                eligible.contains(row.suggestedStudentId()) && preview.rows().stream().filter(other -> Objects.equals(other.suggestedStudentId(), row.suggestedStudentId())).count() == 1 ? row.suggestedStudentId() : null,
                // Multiple aliases can require a teacher to reconcile durations/status. Do not guess.
                preview.rows().stream().filter(other -> Objects.equals(other.suggestedStudentId(), row.suggestedStudentId())).count() > 1
                        ? AttendanceStatus.PENDING : row.suggestedStatus())).toList();
        int count = (int) choices.stream().map(Choice::studentId).filter(Objects::nonNull).distinct().count();
        if (count > 0) confirmParsed(courseId, sessionId, parsed, hash,
                new Confirm(preview.fingerprint(), choices), actor, source);
        return count;
    }
    private void requireCourse(UUID courseId) { if (!academic.courseExists(courseId)) throw new ResourceNotFoundException("Không tìm thấy khóa học"); }
    private Rules view(AttendanceRules r) { return new Rules(r.getMinimumAttendancePercent(), r.getLateMinutes(), r.getEarlyLeaveMinutes(), r.getTimeZone(), r.isConfirmed(), r.getUpdatedAt()); }
    private String read(MultipartFile file, String suffix) {
        if (file == null || file.isEmpty()) return null;
        if (file.getSize() > 2 * 1024 * 1024 || file.getOriginalFilename() == null || !file.getOriginalFilename().toLowerCase(Locale.ROOT).endsWith(suffix))
            throw new BusinessRuleException("Chỉ nhận file " + suffix + " tối đa 2 MB.");
        try {
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(file.getBytes())).toString();
            if (text.indexOf('\0') >= 0) throw new BusinessRuleException("File phải là văn bản UTF-8, không chứa dữ liệu nhị phân.");
            return text;
        } catch (java.io.IOException e) { throw new BusinessRuleException("Không đọc được file UTF-8. Hãy xuất lại file văn bản."); }
    }
    private static String digest(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
