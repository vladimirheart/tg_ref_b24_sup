package com.example.panel.config;

import com.example.panel.model.ApiErrorResponse;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

class RestExceptionHandlerTest {
    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints={413,403,503,599})
    void storageProxyRejectionPreservesStatusAndActualReasonWithoutInventedLimit(int status) {
        var builder=software.amazon.awssdk.services.s3.model.S3Exception.builder();builder.statusCode(status);
        builder.awsErrorDetails(software.amazon.awssdk.awscore.exception.AwsErrorDetails.builder()
                .errorMessage("Proxy actual limit 73 MiB; secret=private https://private.test/path").build());
        var failure=(software.amazon.awssdk.services.s3.model.S3Exception)builder.build();
        var result=new RestExceptionHandler().handleStorage(failure,new MockHttpServletRequest("POST","/api/operator-dialogs/a/attachments/upload"));
        assertThat(result.getStatusCode().value()).isEqualTo(status);
        assertThat(((ApiErrorResponse)result.getBody()).error()).contains("73 MiB").doesNotContain("private","50 МБ","10 МиБ");
    }
    @Test void uploadFailureUsesOnlyActualRejectionAndNeverInventsAnUnknownLimit() {
        var handler = new RestExceptionHandler();
        var request = new MockHttpServletRequest("POST", "/api/dialog-ticket/media");
        assertThat(handler.handleMaxUploadSize(new MaxUploadSizeExceededException(5 * 1024 * 1024), request).getBody().error()).contains("5 МБ").doesNotContain("50");
        assertThat(handler.handleMaxUploadSize(new MaxUploadSizeExceededException(-1), request).getBody().error())
            .contains("не указан").doesNotContain("50", "60", "-1", "МБ");
    }
    @Test void uploadIoAndMalformedMultipartReturnReadableJsonWithoutRawDetails() {
        var handler = new RestExceptionHandler();
        var request = new MockHttpServletRequest("POST", "/api/operator-dialogs/1/attachments/upload");
        var io = handler.handleIo(new java.io.IOException("internal path and token"), request);
        assertThat(io.getBody()).isInstanceOf(ApiErrorResponse.class);
        assertThat(((ApiErrorResponse)io.getBody()).error()).doesNotContain("internal", "token");
        var malformed = handler.handleMultipart(new org.springframework.web.multipart.MultipartException("secret body"), request);
        assertThat(malformed.getStatusCode().value()).isEqualTo(400);
        assertThat(malformed.getBody().error()).contains("вложения").doesNotContain("secret");
    }
    @Test void ordinaryTimeoutHasJsonButBinaryDownloadStillHasNoJsonBody() {
        var handler = new RestExceptionHandler();
        var timeout = handler.handleAsyncTimeout(new AsyncRequestTimeoutException(), new MockHttpServletRequest("POST", "/api/dialog-ticket/reply"));
        assertThat(timeout.getBody()).isInstanceOf(ApiErrorResponse.class);
        var binary = handler.handleIo(new java.io.IOException("storage unavailable"), new MockHttpServletRequest("GET", "/api/operator-dialogs/1/attachments/file"));
        assertThat(binary.getBody()).isNull();
    }

    @Test
    void missingMultipartPartReturnsBadRequestEnvelope() {
        RestExceptionHandler handler = new RestExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/dialog-ticket/media");

        var response = handler.handleMissingPart(new MissingServletRequestPartException("file"), request);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("MISSING_PART");
        assertThat(response.getBody().error()).isEqualTo("Отсутствует обязательная часть запроса: file");
        assertThat(response.getBody().path()).isEqualTo("/api/dialog-ticket/media");
    }

    @Test
    void methodSecurityDenialReturnsForbiddenWithoutInternalDetails() {
        RestExceptionHandler handler = new RestExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/dialog-ticket/notes");

        var response = handler.handleAccessDenied(new AccessDeniedException("internal authority details"), request);

        assertThat(response.getStatusCode().value()).isEqualTo(403);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().errorCode()).isEqualTo("FORBIDDEN");
        assertThat(response.getBody().error()).isEqualTo("Недостаточно прав");
        assertThat(response.getBody().path()).isEqualTo("/api/dialog-ticket/notes");
    }

    @Test
    void handleMaxUploadSizeReturnsPayloadTooLarge() {
        RestExceptionHandler handler = new RestExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/dialogs/test/media");

        var response = handler.handleMaxUploadSize(new MaxUploadSizeExceededException(50L * 1024L * 1024L), request);

        assertThat(response.getStatusCode().value()).isEqualTo(413);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.success()).isFalse();
        assertThat(body.errorCode()).isEqualTo("FILE_TOO_LARGE");
        assertThat(body.error()).contains("50");
        assertThat(body.path()).isEqualTo("/api/dialogs/test/media");
    }

    @Test
    void handleAsyncTimeoutReturnsBodylessServiceUnavailableForEventStream() {
        RestExceptionHandler handler = new RestExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/events/stream");
        request.addHeader("Accept", "text/event-stream");

        var response = handler.handleAsyncTimeout(new AsyncRequestTimeoutException(), request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        assertThat(response.getBody()).isNull();
    }

    @Test
    void handleUnexpectedReturnsBodylessResponseForEventStreamRequests() {
        RestExceptionHandler handler = new RestExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/events/stream");
        request.addHeader("Accept", "text/event-stream");

        var response = handler.handleUnexpected(new IllegalStateException("boom"), request);

        assertThat(response.getStatusCode().value()).isEqualTo(500);
        assertThat(response.getBody()).isNull();
    }
}
