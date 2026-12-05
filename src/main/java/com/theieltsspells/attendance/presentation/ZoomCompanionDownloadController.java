package com.theieltsspells.attendance.presentation;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class ZoomCompanionDownloadController {
    @GetMapping("/api/v1/public/zoom-basic/sync.py")
    public ResponseEntity<ClassPathResource> download() {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=zoom_basic_sync.py")
                .body(new ClassPathResource("zoom-basic/zoom_basic_sync.py"));
    }
}
