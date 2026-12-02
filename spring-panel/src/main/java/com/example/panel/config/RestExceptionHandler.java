package com.example.panel.config;

import com.example.panel.model.ApiErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;

import java.io.IOException;
import java.time.OffsetDateTime;

@RestControllerAdvice
public class RestExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(RestExceptionHandler.class);

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiErrorResponse> handleAccessDenied(AccessDeniedException ex,
                                                              HttpServletRequest request) {
        return build(HttpStatus.FORBIDDEN, "Недостаточно прав", "FORBIDDEN", request);
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<ApiErrorResponse> handleSecurity(SecurityException ex, HttpServletRequest request) {
        log.warn("Security exception: {}", ex.getMessage());
        return build(HttpStatus.FORBIDDEN, ex.getMessage(), "FORBIDDEN", request);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiErrorResponse> handleIllegalArgument(IllegalArgumentException ex,
                                                                  HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(), "INVALID_ARGUMENT", request);
    }

    @ExceptionHandler(IOException.class)
    public ResponseEntity<?> handleIo(IOException ex, HttpServletRequest request) {
        String message = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
        if (isClientAbort(ex) || isBinaryRequest(request)) {
            log.info("Client connection aborted on {}: {}", request != null ? request.getRequestURI() : "unknown", message);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        log.warn("I/O exception: {}", message);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Не удалось обработать файл", "FILE_IO_ERROR", request);
    }

    @ExceptionHandler(software.amazon.awssdk.services.s3.model.S3Exception.class)
    public ResponseEntity<?> handleStorage(software.amazon.awssdk.services.s3.model.S3Exception ex,HttpServletRequest request) {
        int status=ex.statusCode();
        if(status<400 || status>599)status=502;
        if(isBinaryRequest(request)||isEventStreamRequest(request))return ResponseEntity.status(status).build();
        String reason=com.example.panel.service.MessagingErrorParser.safe(ex.awsErrorDetails()==null?null:ex.awsErrorDetails().errorMessage());
        String message=status==413?"Сторонний сервер хранения отклонил загрузку из-за размера."
            :"Сторонний сервер хранения отклонил запрос (HTTP "+status+").";
        if(!reason.isBlank())message+=" Причина: "+reason;
        else if(status==413)message+=" Допустимый размер не указан в ответе.";
        return build(org.springframework.http.HttpStatusCode.valueOf(status),message,"STORAGE_HTTP_"+status,request);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ApiErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException ex,
                                                                HttpServletRequest request) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE,
                ex.getMaxUploadSize() > 0
                    ? "Размер загрузки превышает ограничение " + formatBytes(ex.getMaxUploadSize()) + ". Уменьшите файл или число вложений."
                    : "Сервер отклонил загрузку из-за размера. Допустимый размер не указан в ответе.",
                "FILE_TOO_LARGE",
                request);
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<ApiErrorResponse> handleMultipart(MultipartException ex, HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "Не удалось прочитать вложения. Выберите файлы заново и проверьте формат запроса.",
            "MALFORMED_MULTIPART", request);
    }

    private String formatBytes(long bytes) {
        return bytes % (1024 * 1024) == 0 ? bytes / (1024 * 1024) + " МБ" : bytes + " байт";
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorResponse> handleValidation(MethodArgumentNotValidException ex,
                                                             HttpServletRequest request) {
        FieldError fieldError = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .findFirst()
                .orElse(null);
        String error = fieldError != null && fieldError.getDefaultMessage() != null && !fieldError.getDefaultMessage().isBlank()
                ? fieldError.getDefaultMessage()
                : "Некорректные параметры запроса";
        return build(HttpStatus.BAD_REQUEST, error, resolveValidationCode(fieldError), request);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingParameter(MissingServletRequestParameterException ex,
                                                                   HttpServletRequest request) {
        String message = "Отсутствует обязательный параметр: " + ex.getParameterName();
        return build(HttpStatus.BAD_REQUEST, message, "MISSING_PARAMETER", request);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<ApiErrorResponse> handleMissingPart(MissingServletRequestPartException ex,
                                                              HttpServletRequest request) {
        String message = "Отсутствует обязательная часть запроса: " + ex.getRequestPartName();
        return build(HttpStatus.BAD_REQUEST, message, "MISSING_PART", request);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex,
                                                                 HttpServletRequest request) {
        return build(HttpStatus.BAD_REQUEST, "Некорректное тело запроса", "MALFORMED_BODY", request);
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ApiErrorResponse> handleResponseStatus(ResponseStatusException ex,
                                                                 HttpServletRequest request) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        if (status == null) {
            status = HttpStatus.INTERNAL_SERVER_ERROR;
        }
        String message = ex.getReason() != null && !ex.getReason().isBlank()
                ? ex.getReason()
                : status.getReasonPhrase();
        return build(status, message, status.name(), request);
    }

    @ExceptionHandler(AsyncRequestTimeoutException.class)
    public ResponseEntity<?> handleAsyncTimeout(AsyncRequestTimeoutException ex,
                                                   HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : "unknown";
        log.info("Async request timeout on {}", path);
        if (isEventStreamRequest(request)) return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        return build(HttpStatus.SERVICE_UNAVAILABLE, "Превышено время ожидания ответа панели. Проверьте результат действия перед повтором.",
            "REQUEST_TIMEOUT", request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleUnexpected(Exception ex, HttpServletRequest request) {
        String path = request != null ? request.getRequestURI() : "unknown";
        log.error("Unhandled exception on {}: {}", path, ex.getMessage(), ex);
        if (isEventStreamRequest(request)) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).build();
        }
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Внутренняя ошибка сервера", "INTERNAL_ERROR", request);
    }

    private ResponseEntity<ApiErrorResponse> build(org.springframework.http.HttpStatusCode status,
                                                   String message,
                                                   String code,
                                                   HttpServletRequest request) {
        String safeMessage = com.example.panel.service.MessagingErrorParser.safe(message);
        if (safeMessage.isBlank()) safeMessage = "Не удалось обработать запрос.";
        ApiErrorResponse body = new ApiErrorResponse(
                false,
                safeMessage,
                code,
                request != null ? request.getRequestURI() : null,
                OffsetDateTime.now()
        );
        return ResponseEntity.status(status).header("X-Error-Source", "panel").body(body);
    }

    private String resolveValidationCode(FieldError fieldError) {
        if (fieldError == null || fieldError.getCode() == null) {
            return "VALIDATION_ERROR";
        }
        return switch (fieldError.getCode()) {
            case "NotBlank", "NotEmpty", "NotNull" -> "VALIDATION_REQUIRED";
            default -> "VALIDATION_ERROR";
        };
    }

    private boolean isEventStreamRequest(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        String accept = request.getHeader("Accept");
        if (accept != null && accept.contains(MediaType.TEXT_EVENT_STREAM_VALUE)) {
            return true;
        }
        String uri = request.getRequestURI();
        return uri != null && uri.contains("/api/events/stream");
    }

    private boolean isBinaryRequest(HttpServletRequest request) {
        if (request == null) {
            return false;
        }
        if (!"GET".equals(request.getMethod()) && !"HEAD".equals(request.getMethod())) return false;
        String accept = request.getHeader("Accept");
        if (accept != null) {
            String normalized = accept.toLowerCase();
            if (normalized.startsWith("image/")
                    || normalized.startsWith("video/")
                    || normalized.startsWith("audio/")
                    || normalized.contains("application/octet-stream")) {
                return true;
            }
        }
        String uri = request.getRequestURI();
        return uri != null && (uri.contains("/photos/file/") || uri.contains("/attachments/"));
    }

    private boolean isClientAbort(IOException ex) {
        String message = ex.getMessage();
        if (message == null) {
            return false;
        }
        String normalized = message.toLowerCase();
        return normalized.contains("broken pipe")
                || normalized.contains("connection reset")
                || normalized.contains("forcibly closed")
                || normalized.contains("разорвала установленное подключение");
    }
}
