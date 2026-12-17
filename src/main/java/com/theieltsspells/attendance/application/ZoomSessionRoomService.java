package com.theieltsspells.attendance.application;

import com.theieltsspells.academic.application.AcademicMembershipService;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomApiClient;
import com.theieltsspells.attendance.infrastructure.zoom.ZoomProperties;
import com.theieltsspells.shared.application.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import java.time.Duration;
import java.util.UUID;

@Service @RequiredArgsConstructor
public class ZoomSessionRoomService {
    private final AcademicMembershipService academic;
    private final ZoomApiClient zoom;
    private final ZoomProperties props;
    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager transactions;
    public record Room(String meetingId, String joinUrl) {}
    private record Reservation(String topic, java.time.OffsetDateTime start, long minutes, Room existing) {}
    public Room create(UUID course, UUID session) {
        if (!props.configured() || !props.apiConfigured() || props.getHostId().isBlank()) throw new BusinessRuleException("Cần hoàn tất kết nối Zoom trong Cấu hình → Zoom.");
        // Commit the reservation BEFORE the external POST. An ambiguous timeout must not create a second room.
        var reservation = new TransactionTemplate(transactions).execute(status -> {
            var s = academic.lockAttendanceSession(course, session).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
            if (s.getStatus() == com.theieltsspells.shared.persistence.enums.SessionStatus.CANCELLED) throw new ConflictException("Không tạo phòng cho buổi học đã hủy.");
            if (s.getZoomMeetingId() != null && !s.getZoomMeetingId().isBlank()) return new Reservation(null,null,0,new Room(s.getZoomMeetingId(),s.getZoomUrl()));
            int added = jdbc.update("insert into zoom_session_rooms(session_id,state) values(?,'CREATING') on conflict(session_id) do nothing", session);
            if (added == 0) throw new ConflictException("Đã có yêu cầu tạo phòng cho buổi này. Nếu yêu cầu trước bị gián đoạn, kiểm tra phòng trên Zoom rồi dùng Gắn phòng có sẵn để tránh tạo trùng.");
            long minutes = Math.max(1, (Duration.between(s.getStartsAt(), s.getEndsAt()).getSeconds()+59)/60);
            return new Reservation("Buổi " + s.getSessionNo() + (s.getTitle()==null ? "" : " · " + s.getTitle()),s.getStartsAt(),minutes,null);
        });
        if (reservation.existing()!=null) return reservation.existing();
        ZoomApiClient.Meeting meeting;
        try { meeting = zoom.createMeeting(reservation.topic(), reservation.start(), reservation.minutes()); }
        catch (RuntimeException e) {
            jdbc.update("update zoom_session_rooms set state='NEEDS_REVIEW',updated_at=now() where session_id=?",session);
            if (e instanceof ZoomApiClient.Failure failure) throw ZoomConnectionService.failure(failure);
            throw e;
        }
        return new TransactionTemplate(transactions).execute(status -> {
            var s = academic.lockAttendanceSession(course,session).orElseThrow();
            if (s.getZoomMeetingId()!=null && !s.getZoomMeetingId().equals(meeting.meetingId())) throw new ConflictException("Buổi học vừa được gắn phòng khác. Cần kiểm tra phòng vừa tạo trên Zoom.");
            academic.linkZoomRoom(course,session,meeting.meetingId(),meeting.joinUrl());
            jdbc.update("update zoom_session_rooms set state='READY',meeting_id=?,updated_at=now() where session_id=?",meeting.meetingId(),session);
            return new Room(meeting.meetingId(),meeting.joinUrl());
        });
    }
    public String start(UUID course, UUID session) {
        var s = academic.session(course,session).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        if (s.getZoomMeetingId()==null) throw new BusinessRuleException("Buổi học chưa có phòng Zoom.");
        try { return zoom.startMeeting(s.getZoomMeetingId()); }
        catch (ZoomApiClient.Failure e) { throw ZoomConnectionService.failure(e); }
    }
}
