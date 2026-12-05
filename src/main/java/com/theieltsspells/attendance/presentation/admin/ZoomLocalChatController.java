package com.theieltsspells.attendance.presentation.admin;

import com.theieltsspells.attendance.application.ZoomBasicSyncService;
import com.theieltsspells.attendance.application.ZoomBasicSyncService.*;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @RequiredArgsConstructor
public class ZoomLocalChatController {
    private final ZoomBasicSyncService service;

    @PostMapping("/api/v1/admin/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/local-chat-ticket")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @Operation(summary="Tạo mã gửi chat có hạn 12 giờ, chỉ cho đúng lần họp; trả một lần, thu hồi mã trước")
    public Ticket issue(@PathVariable UUID courseId,@PathVariable UUID sessionId,@PathVariable UUID id,@AuthenticationPrincipal Jwt jwt) {
        return service.issue(courseId,sessionId,id,UUID.fromString(jwt.getSubject()));
    }
    @DeleteMapping("/api/v1/admin/courses/{courseId}/attendance/sessions/{sessionId}/zoom/jobs/{id}/local-chat-ticket")
    @PreAuthorize("@permissionPolicy.hasForCourse(authentication,#courseId,'attendance.mark')")
    @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable UUID courseId,@PathVariable UUID sessionId,@PathVariable UUID id) { service.revoke(courseId,sessionId,id); }

    @GetMapping("/api/v1/webhooks/zoom/local-chat/status")
    @PreAuthorize("permitAll()")
    @Operation(summary="Máy giáo viên kiểm tra lần họp bằng mã kết nối riêng, không dùng khóa Zoom")
    public DeviceStatus status(@RequestHeader(value="X-Zoom-Sync-Token",required=false) String token) { return service.deviceStatus(token); }

    @PostMapping("/api/v1/webhooks/zoom/local-chat")
    @PreAuthorize("permitAll()")
    @Operation(summary="Nhận số tin công khai từ máy giáo viên; xác thực mã theo lần họp; không nhận nội dung chat")
    public UploadResult upload(@RequestHeader(value="X-Zoom-Sync-Token",required=false) String token,@Valid @RequestBody ChatUpload upload) { return service.upload(token,upload); }
}
