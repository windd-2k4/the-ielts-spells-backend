package com.theieltsspells.attendance.presentation.admin;

import com.theieltsspells.attendance.application.ZoomAttendanceSyncService;
import com.theieltsspells.attendance.application.ZoomAttendanceSyncService.*;
import com.theieltsspells.attendance.application.dto.AttendanceImportContracts.*;
import com.theieltsspells.attendance.application.dto.AttendanceSheetResponse;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import lombok.RequiredArgsConstructor;
import jakarta.validation.Valid;
import io.swagger.v3.oas.annotations.Operation;
import java.util.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin")
public class ZoomAttendanceController {
    private final ZoomAttendanceSyncService service;
    private final com.theieltsspells.attendance.application.ZoomSessionRoomService rooms;
    @PostMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/room")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @Operation(summary="Tạo phòng Zoom cho buổi học; trả phòng đã gắn nếu có")
    public com.theieltsspells.attendance.application.ZoomSessionRoomService.Room createRoom(@PathVariable UUID courseId,@PathVariable UUID sessionId) { return rooms.create(courseId,sessionId); }
    @PostMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/start")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @Operation(summary="Lấy liên kết chủ trì mới; không lưu hoặc trả cho học viên")
    public org.springframework.http.ResponseEntity<Map<String,String>> start(@PathVariable UUID courseId,@PathVariable UUID sessionId) {
        return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-store").body(Map.of("startUrl",rooms.start(courseId,sessionId)));
    }
    @GetMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.read')")
    public Status status(@PathVariable UUID courseId,@PathVariable UUID sessionId) { return service.status(courseId,sessionId); }
    @PutMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/link")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @Operation(summary="Gắn mã cuộc họp và tùy chọn UUID chính xác của lần họp với buổi học")
    public Status link(@PathVariable UUID courseId,@PathVariable UUID sessionId,@Valid @RequestBody Link request) { return service.link(courseId,sessionId,request); }
    @GetMapping("/zoom/unmatched")
    @PreAuthorize("@permissionPolicy.has(authentication,'attendance.reopen')")
    public List<Job> unmatched() { return service.unmatched(); }
    @PostMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/retry")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void retry(@PathVariable UUID courseId,@PathVariable UUID sessionId,@PathVariable UUID id) { service.retry(courseId,sessionId,id); }
    @PostMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/preview")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    public Preview preview(@PathVariable UUID courseId,@PathVariable UUID sessionId,@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt) { return service.preview(courseId,sessionId,id,UUID.fromString(jwt.getSubject())); }
    @PostMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/auto-draft")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @Operation(summary="Tự động điền các học viên khớp duy nhất từ dữ liệu Zoom API vào bản nháp")
    public Map<String,Integer> autoDraft(@PathVariable UUID courseId,@PathVariable UUID sessionId,@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt) {
        return Map.of("draftedStudents",service.autoDraft(courseId,sessionId,id,UUID.fromString(jwt.getSubject())));
    }
    @PostMapping("/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/confirm")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @Operation(summary="Duyệt dữ liệu Zoom đã tải qua API vào bản nháp; không tự khóa")
    public AttendanceSheetResponse confirm(@PathVariable UUID courseId,@PathVariable UUID sessionId,@PathVariable UUID id,@Valid @RequestBody Confirm request,@AuthenticationPrincipal Jwt jwt) { return service.confirm(courseId,sessionId,id,request,UUID.fromString(jwt.getSubject())); }
}
