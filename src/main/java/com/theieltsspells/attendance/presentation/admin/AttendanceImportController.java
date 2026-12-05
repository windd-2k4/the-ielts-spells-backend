package com.theieltsspells.attendance.presentation.admin;

import com.theieltsspells.attendance.application.AttendanceFileImportService;
import com.theieltsspells.attendance.application.dto.AttendanceImportContracts.*;
import com.theieltsspells.attendance.application.dto.AttendanceSheetResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/courses/{courseId}/attendance")
public class AttendanceImportController {
    private final AttendanceFileImportService service;
    @GetMapping("/rules")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication, #courseId, 'attendance.read')")
    public Rules rules(@PathVariable UUID courseId) { return service.rules(courseId); }
    @PutMapping("/rules")
    @PreAuthorize("@permissionPolicy.has(authentication, 'attendance.reopen')")
    @Operation(summary="Lưu quy tắc chuyên cần của khóa; ngưỡng trống không tự đề xuất có mặt/vắng")
    public Rules rules(@PathVariable UUID courseId, @Valid @RequestBody Rules rules, @AuthenticationPrincipal Jwt jwt) {
        return service.updateRules(courseId, rules, UUID.fromString(jwt.getSubject()));
    }
    @PostMapping(value="/sessions/{sessionId}/imports/preview", consumes="multipart/form-data")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication, #courseId, 'attendance.mark')")
    @Operation(summary="Xem trước chat TXT và báo cáo Zoom CSV; không cập nhật kết quả điểm danh")
    public Preview preview(@PathVariable UUID courseId, @PathVariable UUID sessionId,
                           @RequestPart(required=false) MultipartFile chat, @RequestPart(required=false) MultipartFile participants,
                           @AuthenticationPrincipal Jwt jwt) {
        return service.preview(courseId, sessionId, chat, participants, UUID.fromString(jwt.getSubject()));
    }
    @PostMapping(value="/sessions/{sessionId}/imports/auto-draft", consumes="multipart/form-data")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication, #courseId, 'attendance.mark')")
    @Operation(summary="Tự động đối chiếu hai file Zoom và điền các học viên khớp duy nhất vào bản nháp")
    public AttendanceSheetResponse autoDraft(@PathVariable UUID courseId, @PathVariable UUID sessionId,
                           @RequestPart MultipartFile chat, @RequestPart MultipartFile participants,
                           @AuthenticationPrincipal Jwt jwt) {
        return service.autoDraft(courseId, sessionId, chat, participants, UUID.fromString(jwt.getSubject()));
    }
    @PostMapping(value="/sessions/{sessionId}/imports/confirm", consumes="multipart/form-data")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication, #courseId, 'attendance.mark')")
    @Operation(summary="Nhập file vào bản nháp sau đối chiếu; chống nhập trùng và bảo vệ dữ liệu đã sửa")
    public AttendanceSheetResponse confirm(@PathVariable UUID courseId, @PathVariable UUID sessionId,
                           @RequestPart(required=false) MultipartFile chat, @RequestPart(required=false) MultipartFile participants,
                           @Valid @RequestPart Confirm request, @AuthenticationPrincipal Jwt jwt) {
        return service.confirm(courseId, sessionId, chat, participants, request, UUID.fromString(jwt.getSubject()));
    }
    @GetMapping("/sessions/{sessionId}/imports")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication, #courseId, 'attendance.read')")
    public List<Receipt> history(@PathVariable UUID courseId, @PathVariable UUID sessionId) { return service.history(courseId, sessionId); }
}
