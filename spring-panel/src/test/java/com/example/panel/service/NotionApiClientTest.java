package com.example.panel.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpHeaders;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotionApiClientTest {
    @SuppressWarnings("unchecked")
    private HttpResponse<String> response(int status, String body, String retryAfter) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        when(response.headers()).thenReturn(HttpHeaders.of(retryAfter == null ? Map.of() : Map.of("Retry-After", List.of(retryAfter)), (a,b)->true));
        return response;
    }

    @Test
    void retriesRateLimitAndOverloadThenFollowsOpaqueCursor() throws Exception {
        HttpClient http = mock(HttpClient.class);
        doReturn(
                response(429,"{\"code\":\"rate_limited\"}","2"),
                response(529,"{\"code\":\"service_overload\"}","3"),
                response(200,"{\"results\":[{\"id\":\"one\"}],\"has_more\":true,\"next_cursor\":\"opaque/+session=42\"}",null),
                response(200,"{\"results\":[{\"id\":\"two\"}],\"has_more\":false}",null))
                .when(http).send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class));
        List<Long> pauses = new ArrayList<>();
        var client = new NotionApiClient(new ObjectMapper(), http) { @Override void pause(long ms) { pauses.add(ms); } };
        var result = client.list("private-token", "/search", Map.of());
        assertThat(result.path("results")).hasSize(2);
        assertThat(pauses).hasSize(2);
        assertThat(pauses.get(0)).isBetween(2000L,2249L);
        assertThat(pauses.get(1)).isBetween(3000L,3249L);
        var requests = org.mockito.ArgumentCaptor.forClass(HttpRequest.class);
        verify(http,times(4)).send(requests.capture(),any(HttpResponse.BodyHandler.class));
        assertThat(requests.getValue().uri().toString()).isEqualTo("https://api.notion.com/v1/search");
        assertThat(requests.getValue().headers().firstValue("Authorization")).contains("Bearer private-token");
    }

    @Test
    void rejectsRepeatedCursorInsteadOfReturningPartialInventory() throws Exception {
        HttpClient http = mock(HttpClient.class);
        doReturn(response(200,"{\"results\":[],\"has_more\":true,\"next_cursor\":\"same\"}",null))
                .when(http).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
        assertThatThrownBy(()->new NotionApiClient(new ObjectMapper(),http).list("token","/search",Map.of()))
                .hasMessageContaining("пагинацию");
        verify(http,times(2)).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
    }

    @Test
    void doesNotRetryAuthenticationOrDiscloseResponseSecrets() throws Exception {
        HttpClient http = mock(HttpClient.class);
        doReturn(response(401,"{\"code\":\"unauthorized\",\"message\":\"private-token\"}",null))
                .when(http).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
        assertThatThrownBy(()->new NotionApiClient(new ObjectMapper(),http).get("private-token","/users/me"))
                .hasMessageContaining("HTTP 401").hasMessageNotContaining("private-token");
        verify(http).send(any(HttpRequest.class),any(HttpResponse.BodyHandler.class));
    }
}
