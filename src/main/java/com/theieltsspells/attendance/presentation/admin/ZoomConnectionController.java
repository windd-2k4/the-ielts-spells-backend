package com.theieltsspells.attendance.presentation.admin;

import com.theieltsspells.attendance.application.ZoomConnectionService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import io.swagger.v3.oas.annotations.Operation;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin/settings/zoom")
@PreAuthorize("hasAuthority('admin')")
public class ZoomConnectionController {
    private final ZoomConnectionService service;
    @GetMapping @Operation(summary="Cấu hình Zoom tập trung; không trả bí mật")
    public ZoomConnectionService.View view() { return service.view(); }
    @PutMapping @Operation(summary="Lưu cấu hình Zoom mã hóa; secret trống giữ giá trị hiện tại")
    public ZoomConnectionService.View save(@Valid @RequestBody ZoomConnectionService.Update request) { return service.save(request); }
    @PostMapping("/check") @ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    @Operation(summary="Kiểm tra OAuth và quyền đọc tài khoản chủ trì; không tạo phòng")
    public void check() { service.check(); }
}
