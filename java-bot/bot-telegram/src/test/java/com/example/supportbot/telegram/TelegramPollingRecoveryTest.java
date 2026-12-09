package com.example.supportbot.telegram;

import static org.assertj.core.api.Assertions.*;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.telegram.telegrambots.meta.api.objects.ApiResponse;
import org.telegram.telegrambots.meta.exceptions.TelegramApiException;
import org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException;

class TelegramPollingRecoveryTest {
    private static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-09T00:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;} public Clock withZone(ZoneId z){return this;}
        public Instant instant(){return now;}
    }
    private static class Endpoint implements AutoCloseable {
        final HttpServer server;
        final List<Integer> offsets = new CopyOnWriteArrayList<>();
        volatile int code = 200;
        volatile String body = "{\"ok\":true,\"result\":[]}";
        volatile CountDownLatch gate;
        final List<Integer> timeouts = new CopyOnWriteArrayList<>();
        Endpoint() throws Exception {
            server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            server.createContext("/", exchange -> {
                var data = new com.fasterxml.jackson.databind.ObjectMapper().readTree(exchange.getRequestBody());
                offsets.add(data.path("offset").asInt());
                timeouts.add(data.path("timeout").asInt());
                if (gate != null) try { gate.await(5, TimeUnit.SECONDS); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(code,bytes.length);exchange.getResponseBody().write(bytes);exchange.close();
            });server.start();
        }
        String base(){return "http://127.0.0.1:"+server.getAddress().getPort()+"/bot";}
        public void close(){server.stop(0);}
    }
    @Test void stalledRecoveryProbeDoesNotPauseFallbackDeliveryForThirtySeconds() throws Exception {
        try(var primary=new Endpoint();var fallback=new Endpoint()) {
            var clock=new MutableClock();var options=new TelegramEndpointOptions(primary.base(),fallback.base(),clock);
            primary.code=502;
            try(var client=new TelegramPollingClient(options,"123:fixture");var executor=Executors.newSingleThreadExecutor()) {
                client.getUpdates();clock.now=clock.now.plusSeconds(61);
                primary.code=200;primary.gate=new CountDownLatch(1);
                fallback.body="{\"ok\":true,\"result\":[{\"update_id\":42}]}";
                var pending=executor.submit(client::getUpdates);
                try { assertThat(pending.get(2500,TimeUnit.MILLISECONDS)).extracting(u->u.getUpdateId()).containsExactly(42); }
                finally { primary.gate.countDown(); client.close(); }
                assertThat(primary.timeouts).containsExactly(0,0);
                assertThat(fallback.offsets).containsExactly(0,0);
            }
        }
    }
    @Test void successfulShortProbeIsFollowedByNormalLongPolling() throws Exception {
        try(var primary=new Endpoint();var fallback=new Endpoint()) {
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var client=new TelegramPollingClient(options,"123:fixture")) { client.getUpdates();client.getUpdates(); }
            assertThat(primary.timeouts).hasSize(2);assertThat(primary.timeouts.get(0)).isZero();assertThat(primary.timeouts.get(1)).isPositive();assertThat(fallback.offsets).isEmpty();
        }
    }
    @Test void failedProxyUsesSameCursorAndRecoversPrimaryOnlyAfterSuccessfulProbe() throws Exception {
        try(var primary=new Endpoint();var fallback=new Endpoint()) {
            var clock=new MutableClock();var options=new TelegramEndpointOptions(primary.base(),fallback.base(),clock);
            primary.code=502;primary.body="<html>Bad gateway</html>";
            fallback.body="{\"ok\":true,\"result\":[{\"update_id\":42}]}";
            try(var client=new TelegramPollingClient(options,"123:fixture")) {
                assertThat(client.getUpdates()).extracting(u->u.getUpdateId()).containsExactly(42);
                assertThat(primary.offsets).containsExactly(0);assertThat(fallback.offsets).containsExactly(0);
                assertThat(options.getBaseUrl()).isEqualTo(fallback.base());
                fallback.body="{\"ok\":true,\"result\":[{\"update_id\":42},{\"update_id\":43}]}";
                assertThat(client.getUpdates()).extracting(u->u.getUpdateId()).containsExactly(43);
                assertThat(fallback.offsets).containsExactly(0,43);assertThat(primary.offsets).hasSize(1);
                clock.now=clock.now.plusSeconds(61);primary.code=200;primary.body="{\"ok\":true,\"result\":[]}";
                assertThat(client.getUpdates()).isEmpty();assertThat(primary.offsets).containsExactly(0,44);
                assertThat(options.getBaseUrl()).isEqualTo(primary.base());
            }
        }
    }
    @ParameterizedTest @ValueSource(ints={400,401,403,409,429})
    void apiRejectionsDoNotBypassLimitsOrAuthorization(int status) throws Exception {
        try(var primary=new Endpoint();var fallback=new Endpoint()) {
            primary.code=status;primary.body="{\"ok\":false,\"error_code\":"+status+",\"description\":\"rejected\",\"parameters\":{\"retry_after\":90}}";
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            try(var client=new TelegramPollingClient(options,"123:fixture")) {
                assertThat(client.getUpdates()).isEmpty();assertThat(client.getUpdates()).isEmpty();
                assertThat(primary.offsets).hasSize(1);assertThat(fallback.offsets).isEmpty();
                assertThat(options.getBaseUrl()).isEqualTo(primary.base());
            }
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
        }
    }
    @Test void exhaustedEndpointsRetainCursorAndCloseStopsFurtherRequests() throws Exception {
        try(var primary=new Endpoint();var fallback=new Endpoint()) {
            primary.code=503;fallback.code=502;
            var options=new TelegramEndpointOptions(primary.base(),fallback.base(),Clock.systemUTC());
            var client=new TelegramPollingClient(options,"123:fixture");
            assertThat(client.getUpdates()).isEmpty();client.close();assertThat(client.getUpdates()).isEmpty();
            assertThat(primary.offsets).containsExactly(0);assertThat(fallback.offsets).containsExactly(0);
        }
    }
    @Test void uncertainWriteIsNeverReplayedButSubsequentRequestsUseFallback() throws Exception {
        var options=new TelegramEndpointOptions("https://primary/bot","https://fallback/bot",Clock.systemUTC());
        var calls=new AtomicInteger();
        assertThatThrownBy(()->options.execute(false,()->{calls.incrementAndGet();throw new TelegramApiException("secret URL",new java.net.SocketTimeoutException());}))
                .isInstanceOf(TelegramApiException.class);
        assertThat(calls).hasValue(1);assertThat(options.getBaseUrl()).isEqualTo("https://fallback/bot");
    }
    @Test void readRetriesOnceWhileClientErrorsDoNotSwitchRoute() throws Exception {
        var options=new TelegramEndpointOptions("https://primary/bot","https://fallback/bot",Clock.systemUTC());
        var calls=new AtomicInteger();
        assertThat(options.execute(true,()->{if(calls.incrementAndGet()==1)throw new TelegramApiException("network",new java.net.ConnectException());return "ok";})).isEqualTo("ok");
        assertThat(calls).hasValue(2);
        var fresh=new TelegramEndpointOptions("https://primary/bot","https://fallback/bot",Clock.systemUTC());
        ApiResponse<?> denied=new com.fasterxml.jackson.databind.ObjectMapper().readValue(
                "{\"ok\":false,\"error_code\":403,\"description\":\"denied\"}",ApiResponse.class);
        assertThatThrownBy(()->fresh.execute(true,()->{throw new TelegramApiRequestException("request",denied);})).isInstanceOf(TelegramApiRequestException.class);
        assertThat(fresh.getBaseUrl()).isEqualTo("https://primary/bot");
    }
    @Test void closingInterruptsAnInflightPollWithoutWaitingForTheNetworkTimeout() throws Exception {
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var arrived=new CountDownLatch(1);var release=new CountDownLatch(1);
        server.createContext("/",exchange->{arrived.countDown();try{release.await(5,TimeUnit.SECONDS);}catch(InterruptedException ignored){}finally{exchange.close();}});
        server.start();
        String base="http://127.0.0.1:"+server.getAddress().getPort()+"/bot";
        var options=new TelegramEndpointOptions(base,base,Clock.systemUTC());
        try(var executor=Executors.newSingleThreadExecutor();var client=new TelegramPollingClient(options,"123:fixture")) {
            Future<?> pending=executor.submit(client::getUpdates);
            assertThat(arrived.await(2,TimeUnit.SECONDS)).isTrue();
            client.close();pending.get(2,TimeUnit.SECONDS);
        } finally {release.countDown();server.stop(0);}
    }
}
