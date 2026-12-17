package com.theieltsspells.attendance.application;

import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.attendance.infrastructure.persistence.ZoomSyncJobRepository;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomProperties;
import com.theieltsspells.attendance.domain.ZoomSyncJob;
import com.theieltsspells.attendance.application.dto.AttendanceImportContracts.*;
import com.theieltsspells.attendance.application.dto.AttendanceSheetResponse;
import com.theieltsspells.shared.application.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import jakarta.validation.constraints.*;
import java.time.OffsetDateTime;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional(readOnly=true)
public class ZoomAttendanceSyncService {
    private final AcademicMembershipService academic;
    private final ZoomSyncJobRepository jobs;
    private final ZoomSyncStore store;
    private final ZoomProperties props;
    private final AttendanceFileImportService files;
    private final ZoomBasicSyncService basic;
    public record Link(@NotBlank @Pattern(regexp="[0-9]{9,12}") String meetingId,
                       @Pattern(regexp="[A-Za-z0-9+/=_-]{8,200}") String meetingUuid) {}
    public record Job(UUID id,String meetingId,String meetingUuid,OffsetDateTime startedAt,String status,int attempts,String message,OffsetDateTime updatedAt,String source,OffsetDateTime endedAt,OffsetDateTime autoDraftedAt) {}
    public record Status(boolean enabled,boolean configured,String meetingId,String meetingUuid,List<Job> jobs,String mode,String joinUrl,boolean canCreateRoom) {}
    public Status status(UUID courseId,UUID sessionId) {
        var session=academic.session(courseId,sessionId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        return new Status(props.isEnabled(),props.configured(),session.getZoomMeetingId(),session.getZoomMeetingUuid(),jobs.findBySessionIdOrderByMeetingStartedAtDesc(sessionId).stream().map(this::view).toList(),props.basic()?"BASIC":"CLOUD",session.getZoomUrl(),props.configured() && props.apiConfigured() && !props.getHostId().isBlank());
    }
    @Transactional
    public Status link(UUID courseId,UUID sessionId,Link link) {
        var job=link.meetingUuid()==null?Optional.<ZoomSyncJob>empty():jobs.lockByMeetingUuid(link.meetingUuid());
        job.ifPresent(j -> {
            if(!j.getMeetingId().equals(link.meetingId())) throw new ConflictException("UUID lần họp không thuộc mã cuộc họp đã nhập.");
            if(j.getSessionId()!=null && !j.getSessionId().equals(sessionId)) throw new ConflictException("Lần họp này đã thuộc buổi học khác.");
        });
        academic.linkZoom(courseId,sessionId,link.meetingId(),link.meetingUuid());
        job.ifPresent(j -> {
            j.setSessionId(sessionId);
            if(!"BASIC".equals(j.getSource()) && !j.getStatus().equals("READY")) {
                // Cancel an old lease: data fetched using a previous binding must never win a race.
                j.setStatus("QUEUED"); j.setAttempts(0); j.setLeaseToken(null); j.setErrorCode(null); j.setNextAttemptAt(OffsetDateTime.now());
            }
            j.setUpdatedAt(OffsetDateTime.now()); jobs.saveAndFlush(j);
        });
        jobs.requeueMapping(link.meetingId(),OffsetDateTime.now());
        job.filter(j -> "BASIC".equals(j.getSource())).ifPresent(j -> basic.refreshJob(j.getId()));
        basic.refreshMapping(link.meetingId());
        return status(courseId,sessionId);
    }
    public List<Job> unmatched() { return jobs.findTop50ByStatusOrderByMeetingStartedAtDesc("NEEDS_MAPPING").stream().map(this::view).toList(); }
    @Transactional
    public void retry(UUID courseId,UUID sessionId,UUID id) {
        requireJob(courseId,sessionId,id);
        var j=jobs.lockById(id).orElseThrow();
        if(!Set.of("FAILED","RETRY").contains(j.getStatus())) throw new ConflictException("Chỉ thử lại lần đồng bộ lỗi hoặc đang chờ thử lại.");
        if("BASIC".equals(j.getSource())) throw new ConflictException("Dữ liệu Basic được gửi từ máy giáo viên; không tải qua Cloud Recording.");
        j.setStatus("QUEUED"); j.setAttempts(0); j.setErrorCode(null); j.setNextAttemptAt(OffsetDateTime.now()); j.setUpdatedAt(OffsetDateTime.now()); jobs.save(j);
    }
    @Transactional
    public Preview preview(UUID courseId,UUID sessionId,UUID id,UUID actor) {
        var job=ready(courseId,sessionId,id);
        return files.previewParsed(courseId,sessionId,store.evidence(job).parsed(),job.getEvidenceHash(),actor);
    }
    @Transactional
    public AttendanceSheetResponse confirm(UUID courseId,UUID sessionId,UUID id,Confirm request,UUID actor) {
        var job=ready(courseId,sessionId,id);
        return files.confirmParsed(courseId,sessionId,store.evidence(job).parsed(),job.getEvidenceHash(),request,actor,"zoom_api");
    }
    @Transactional
    public int autoDraft(UUID courseId,UUID sessionId,UUID id,UUID actor) {
        var job=ready(courseId,sessionId,id);
        int count=files.autoDraftParsed(courseId,sessionId,store.evidence(job).parsed(),job.getEvidenceHash(),actor);
        if(count==0) throw new BusinessRuleException("Không có học viên nào khớp duy nhất để tự động điền. Hãy dùng đối chiếu thủ công.");
        job.setAutoDraftedAt(OffsetDateTime.now()); jobs.save(job);
        return count;
    }
    @Transactional
    public int autoDraftFromWorker(UUID sessionId,UUID id) {
        var job=jobs.lockById(id).orElseThrow();
        if(!sessionId.equals(job.getSessionId()) || !"READY".equals(job.getStatus()) || job.getEvidence()==null || job.getAutoDraftedAt()!=null) return 0;
        var session=academic.zoomSessions(job.getMeetingId()).stream().filter(s -> sessionId.equals(s.getId())).findFirst().orElseThrow();
        int count=files.autoDraftParsed(session.getCourseId(),sessionId,store.evidence(job).parsed(),job.getEvidenceHash(),null);
        if(count>0) { job.setAutoDraftedAt(OffsetDateTime.now()); jobs.save(job); }
        return count;
    }
    private ZoomSyncJob ready(UUID courseId,UUID sessionId,UUID id) {
        var job=requireJob(courseId,sessionId,id);
        if(!job.getStatus().equals("READY") || job.getEvidence()==null) throw new ConflictException("Dữ liệu Zoom chưa sẵn sàng để xem trước.");
        return job;
    }
    private ZoomSyncJob requireJob(UUID courseId,UUID sessionId,UUID id) {
        academic.session(courseId,sessionId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        return jobs.findById(id).filter(j -> sessionId.equals(j.getSessionId())).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy dữ liệu Zoom của buổi học này"));
    }
    private Job view(ZoomSyncJob j) {
        String message=switch(Objects.toString(j.getErrorCode(),"")) {
            case "NO_MATCH" -> "Chưa xác định duy nhất buổi học. Quản lý cần gắn UUID lần họp vào đúng buổi.";
            case "NOT_CONFIGURED","ZOOM_AUTH" -> "Cần kiểm tra cấu hình tài khoản Zoom trên máy chủ.";
            case "ZOOM_PERMISSION" -> "Ứng dụng Zoom thiếu quyền đọc bản ghi hoặc người tham gia.";
            case "NO_CHAT" -> "Chưa tìm thấy file chat. Kiểm tra đã ghi cloud và bật lưu chat.";
            case "MULTIPLE_CHAT_FILES" -> "Có nhiều file chat; cần kiểm tra và dùng luồng nhập file thủ công.";
            case "PARTICIPANTS_NOT_READY","ZOOM_NOT_READY" -> "Zoom chưa xử lý xong dữ liệu người tham gia hoặc bản ghi.";
            case "ZOOM_RATE_LIMIT" -> "Zoom giới hạn lượt truy cập; hệ thống sẽ thử lại.";
            case "DOWNLOAD_BLOCKED" -> "Máy chủ tải bản ghi chưa được cho phép; cần kiểm tra cấu hình miền tải.";
            case "DATA_FORMAT" -> "Định dạng hoặc tên người tham gia chưa xử lý được. Dùng nhập file để đối chiếu.";
            case "FILE_TOO_LARGE","TOO_MANY_PARTICIPANTS" -> "Dữ liệu vượt giới hạn nhập; cần xử lý thủ công.";
            case "ZOOM_UNAVAILABLE" -> "Chưa kết nối được Zoom; có thể thử lại.";
            case "BASIC_INCOMPLETE" -> "Thiếu một số sự kiện vào/ra. Không tự suy đoán thời lượng; giáo viên cần kiểm tra.";
            case "BASIC_NEEDS_REVIEW" -> "Chưa có tên khớp duy nhất để tự điền. Mở đối chiếu để chọn học viên; dữ liệu hiện có được giữ nguyên.";
            case "BASIC_LATE_EVENT" -> "Có sự kiện đến sau khi điền nháp. Bằng chứng đã cập nhật; dữ liệu điểm danh cũ được giữ để giáo viên kiểm tra.";
            case "BASIC_AMBIGUOUS_CHAT" -> "Nhiều người Zoom cùng tên. Các dòng trùng tên và số tin chưa xác định được giữ để giáo viên đối chiếu; không tự gán.";
            default -> null;
        };
        return new Job(j.getId(),j.getMeetingId(),j.getMeetingUuid(),j.getMeetingStartedAt(),j.getStatus(),j.getAttempts(),message,j.getUpdatedAt(),j.getSource(),j.getEndedAt(),j.getAutoDraftedAt());
    }
}
