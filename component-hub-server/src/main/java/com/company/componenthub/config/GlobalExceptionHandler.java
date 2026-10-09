package com.company.componenthub.config;

import com.company.componenthub.common.dto.ApiResponse;
import com.company.componenthub.common.error.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * description : 将业务、参数校验和未知异常转换为统一 API 响应
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * description : 处理业务异常
     *
     * @param exception 业务异常
     * @return HTTP 响应
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> handleBusiness(BusinessException exception, HttpServletRequest request) {
        HttpStatus status = switch (exception.code()) {
            case "AUTH_401" -> HttpStatus.UNAUTHORIZED;
            case "AUTH_403" -> HttpStatus.FORBIDDEN;
            case "FILE_EMPTY", "FILE_SIZE", "FILE_TYPE", "FILE_READ",
                 "IMAGE_LIMIT", "COMPONENT_REQUIRED", "COMPONENT_CODE",
                 "DEPARTMENT_REQUIRED", "PUBLISH_REQUIRED", "AI_SOURCE",
                 "AI_COMPONENT_TYPE", "AI_MODEL_400", "REGISTER_PASSWORD", "REPOSITORY_URL",
                 "REPOSITORY_DISABLED", "REPOSITORY_PATH", "AI_CANCELLED" -> HttpStatus.BAD_REQUEST;
            default -> exception.code().endsWith("_404") ? HttpStatus.NOT_FOUND
                    : exception.code().endsWith("_409") ? HttpStatus.CONFLICT
                    : HttpStatus.UNPROCESSABLE_ENTITY;
        };
        log.warn("Business request failed: method={}, uri={}, code={}, message={}",
                request.getMethod(), request.getRequestURI(), exception.code(), exception.getMessage());
        return ResponseEntity.status(status).body(ApiResponse.failure(exception.code(), exception.getMessage()));
    }

    /**
     * description : 处理参数校验异常
     *
     * @param exception 校验异常
     * @return HTTP 响应
     */
    @ExceptionHandler({MethodArgumentNotValidException.class, ConstraintViolationException.class, IllegalArgumentException.class,
            MissingServletRequestParameterException.class, MissingServletRequestPartException.class})
    public ResponseEntity<ApiResponse<Void>> handleValidation(Exception exception, HttpServletRequest request) {
        log.warn("Request validation failed: method={}, uri={}, exception={}",
                request.getMethod(), request.getRequestURI(), exception.getClass().getSimpleName());
        return ResponseEntity.badRequest().body(ApiResponse.failure("REQUEST_400", "请求参数不正确"));
    }

    /**
     * description : 处理未预期异常
     *
     * @param exception 未知异常
     * @return HTTP 响应
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiResponse<Void>> handleUnknown(Exception exception, HttpServletRequest request) {
        log.error("Unhandled request exception: method={}, uri={}",
                request.getMethod(), request.getRequestURI(), exception);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ApiResponse.failure("SYSTEM_500", "系统暂时不可用，请稍后重试"));
    }
}
