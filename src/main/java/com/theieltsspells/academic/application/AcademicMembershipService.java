package com.theieltsspells.academic.application;

import com.theieltsspells.academic.domain.ClassSession;
import com.theieltsspells.shared.persistence.enums.EnrollmentStatus;
import com.theieltsspells.shared.application.ResourceNotFoundException;
import com.theieltsspells.shared.security.CourseMembershipLookup;
import com.theieltsspells.academic.infrastructure.persistence.ClassSessionRepository;
import com.theieltsspells.academic.infrastructure.persistence.ClassTeacherRepository;
import com.theieltsspells.academic.infrastructure.persistence.CourseStudentSupportRepository;
import com.theieltsspells.academic.infrastructure.persistence.CourseRepository;
import com.theieltsspells.academic.infrastructure.persistence.EnrollmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Comparator;

@Service
@RequiredArgsConstructor
public class AcademicMembershipService implements CourseMembershipLookup {
    private final ClassSessionRepository sessions;
    private final EnrollmentRepository enrollments;
    private final ClassTeacherRepository teachers;
    private final CourseStudentSupportRepository studentSupports;
    private final CourseRepository courses;

    public boolean courseExists(UUID courseId) {
        return courses.existsById(courseId);
    }

    public List<ClassSession> zoomSessions(String meetingId) { return sessions.findByZoomMeetingId(meetingId); }
    public Optional<ClassSession> zoomSession(String uuid) { return sessions.findByZoomMeetingUuid(uuid); }

    @org.springframework.transaction.annotation.Transactional
    public void linkZoomRoom(UUID courseId, UUID sessionId, String meetingId, String joinUrl) {
        linkZoom(courseId, sessionId, meetingId, null);
        var session = lockAttendanceSession(courseId, sessionId).orElseThrow();
        session.setZoomUrl(joinUrl);
        sessions.saveAndFlush(session);
    }

    @org.springframework.transaction.annotation.Transactional
    public void linkZoom(UUID courseId, UUID sessionId, String meetingId, String meetingUuid) {
        var session = lockAttendanceSession(courseId, sessionId).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy buổi học"));
        if (meetingUuid != null && zoomSession(meetingUuid).filter(s -> !s.getId().equals(sessionId)).isPresent())
            throw new com.theieltsspells.shared.application.ConflictException("Lần họp này đã gắn với buổi học khác.");
        session.setZoomMeetingId(meetingId); session.setZoomMeetingUuid(meetingUuid);
        sessions.saveAndFlush(session);
    }

    /** Serialize attendance commands, including first-time sheet creation. Requires a caller transaction. */
    public Optional<ClassSession> lockAttendanceSession(UUID courseId, UUID sessionId) {
        return sessions.lockForAttendance(sessionId, courseId);
    }

    public List<UUID> sessionIds(UUID courseId) {
        return sessions.findByCourseIdOrderBySessionNo(courseId).stream().map(ClassSession::getId).toList();
    }

    public List<ClassSession> sessions(UUID courseId) {
        return sessions.findByCourseIdWithTeacherOrderBySessionNo(courseId);
    }

    public Optional<ClassSession> session(UUID courseId, UUID sessionId) {
        return sessions.findByIdAndCourseId(sessionId, courseId);
    }

    public boolean isEnrolled(UUID courseId, UUID studentId) {
        return enrollments.existsByCourseIdAndStudentId(courseId, studentId);
    }

    /** Delivery access requires a currently active enrollment, not only a historical record. */
    @Override
    public boolean hasActiveEnrollment(UUID courseId, UUID studentId) {
        return enrollments.existsByCourseIdAndStudentIdAndStatus(courseId, studentId, EnrollmentStatus.ACTIVE);
    }

    @Override
    public boolean isTeacherAssigned(UUID courseId, UUID teacherId) {
        return teachers.existsByCourseIdAndTeacherId(courseId, teacherId);
    }

    @Override
    public boolean isStudentSupportAssigned(UUID courseId, UUID studentSupportId) {
        return studentSupports.existsByCourseIdAndStudentSupportId(courseId, studentSupportId);
    }

    public List<AttendanceRosterMember> attendanceRoster(UUID courseId, UUID sessionId) {
        session(courseId, sessionId)
                .orElseThrow(() -> new ResourceNotFoundException("Buổi học không thuộc khóa học đã chọn"));
        return enrollments.findByCourseId(courseId).stream()
                // Attendance mirrors the current course roster. Pending learners and
                // learners enrolled after this session must still be shown as unmarked.
                // Only a withdrawn enrollment is no longer part of the course roster.
                .filter(value -> value.getStatus() != EnrollmentStatus.WITHDRAWN)
                .map(value -> new AttendanceRosterMember(
                        value.getStudentId(),
                        value.getStudentRef().getStudentCode(),
                        value.getStudentRef().getUserRef().getFullName(),
                        value.getStudentRef().getUserRef().getEmail(),
                        value.getStudentRef().getUserRef().getAvatarPath()))
                .sorted(Comparator.comparing(AttendanceRosterMember::fullName, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

}
