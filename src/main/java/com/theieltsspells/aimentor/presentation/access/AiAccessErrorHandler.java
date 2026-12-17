package com.theieltsspells.aimentor.presentation.access;

import com.theieltsspells.shared.application.*;
import com.theieltsspells.shared.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;

/** Request parsing and unexpected errors must never echo credential-bearing request bodies. */
@Order(0)
@RestControllerAdvice(assignableTypes={AiConnectionsController.class,AiAccessAdminController.class,
        com.theieltsspells.aimentor.presentation.conversation.ConversationController.class})
public class AiAccessErrorHandler {
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> error(Exception error,HttpServletRequest request) {
        int status=400;String code="VALIDATION_ERROR",message="Dữ liệu kết nối AI không hợp lệ.";
        if(error instanceof CodedApiException e) {status=e.status().value();code=e.code();message=e.getMessage();}
        else if(error instanceof ResourceNotFoundException) {status=404;code="RESOURCE_NOT_FOUND";message="Không tìm thấy kết nối AI.";}
        else if(error instanceof ConflictException e) {status=409;code="RESOURCE_CONFLICT";message=e.getMessage();}
        else if(error instanceof org.springframework.dao.DataIntegrityViolationException) {status=409;code="RESOURCE_CONFLICT";message="Yêu cầu đã thay đổi hoặc trùng lặp. Hãy tải lại trạng thái.";}
        else if(error instanceof AccessDeniedException) {status=403;code="ACCESS_DENIED";message="Bạn không có quyền thực hiện thao tác này.";}
        else if(!(error instanceof org.springframework.http.converter.HttpMessageNotReadableException)
                && !(error instanceof org.springframework.web.bind.MethodArgumentNotValidException)
                && !(error instanceof jakarta.validation.ConstraintViolationException)
                && !(error instanceof org.springframework.web.method.annotation.MethodArgumentTypeMismatchException)
                && !(error instanceof org.springframework.web.method.annotation.HandlerMethodValidationException)) {
            status=503;code="PROVIDER_UNAVAILABLE";message="Chưa thể xử lý kết nối AI. Vui lòng thử lại sau.";
        }
        var response=ResponseEntity.status(status).header("Cache-Control","no-store");
        if(status==429) response.header("Retry-After",error instanceof com.theieltsspells.aimentor.application.access.AiAccessException access
                && access.retryAfterSeconds()!=null?access.retryAfterSeconds().toString():"60");
        return response.body(new ApiError(code,message,request.getRequestURI(),Instant.now()));
    }
}
