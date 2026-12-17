package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.panel.config.BotProcessProperties;
import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.BeanWrapperImpl;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.MapPropertySource;
import org.springframework.scheduling.annotation.EnableScheduling;

class BotProcessRecoveryIntegrationTest {
    @TempDir Path temp;

    @Test
    void survivesLongProxyFailureWithoutDuplicateAndHonorsManualStop() throws Exception {
        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger maximumLive = new AtomicInteger();
        Set<Long> children = ConcurrentHashMap.newKeySet();
        HttpServer provider = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        provider.createContext("/getMe", exchange -> {
            long pid = Long.parseLong(exchange.getRequestHeaders().getFirst("X-Fixture-Pid"));
            children.add(pid);
            maximumLive.accumulateAndGet((int) children.stream()
                .filter(id -> ProcessHandle.of(id).map(ProcessHandle::isAlive).orElse(false)).count(), Math::max);
            boolean available = attempts.incrementAndGet() > 3;
            byte[] body = (available ? "{\"ok\":true,\"result\":{\"id\":1}}" : "<html>fixture unavailable</html>")
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", available ? "application/json" : "text/html");
            exchange.sendResponseHeaders(available ? 200 : 503, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        BotProcessProperties properties = new BotProcessProperties();
        properties.setStartupReadinessTimeout(Duration.ofSeconds(5));
        properties.setStartupPollInterval(Duration.ofMillis(25));
        // Keep this test executable against the old artifact for a behavioral RED.
        BeanWrapperImpl configuration = new BeanWrapperImpl(properties);
        if (configuration.isWritableProperty("recoveryInitialBackoff")) {
            configuration.setPropertyValue("recoveryInitialBackoff", Duration.ofMillis(50));
            configuration.setPropertyValue("recoveryMaxBackoff", Duration.ofMillis(200));
        }
        Channel channel = new Channel();
        channel.setId(42L); channel.setActive(true); channel.setPlatform("telegram");
        channel.setChannelName("isolated recovery"); channel.setToken("fixture-only");
        ChannelRepository repository = mock(ChannelRepository.class);
        when(repository.findAll()).thenReturn(List.of(channel));
        when(repository.findById(42L)).thenReturn(Optional.of(channel));
        SharedConfigService shared = mock(SharedConfigService.class);
        Map<String, Map<String, Object>> statuses = new ConcurrentHashMap<>();
        when(shared.loadRuntimeStatus(anyString())).thenAnswer(call ->
            new LinkedHashMap<>(statuses.getOrDefault(call.getArgument(0), Map.of())));
        doAnswer(call -> {
            Map<String, Object> value = call.getArgument(1);
            statuses.put(call.getArgument(0), new LinkedHashMap<>(value));
            return null;
        }).when(shared).saveRuntimeStatus(anyString(), anyMap());
        BotRuntimeContractService contract = mock(BotRuntimeContractService.class);
        when(contract.resolveBotModule(channel)).thenReturn("bot-telegram");
        Path args = temp.resolve("classpath.args");
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Files.writeString(args, "-cp\n\"" + classpath.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n");
        String javaExecutable = Path.of(System.getProperty("java.home"), "bin",
            java.io.File.separatorChar == '\\' ? "java.exe" : "java").toString();
        String url = "http://127.0.0.1:" + provider.getAddress().getPort() + "/getMe";
        when(contract.resolveLaunchPlan(any(), anyString())).thenReturn(
            new BotRuntimeContractService.BotLaunchPlan(List.of(
                javaExecutable, "-Xmx64m", "@" + args, Probe.class.getName(), url),
                "fixture", "jar", "fixture", null));
        when(contract.buildEnvironment(any(), any(), any())).thenReturn(Map.of(
            "APP_PANEL_INTERNAL_API_TOKEN", "iguana-child-v1:telegram:42:fixture",
            "APP_BOT_CHANNEL_ID", "42", "APP_BOT_PLATFORM", "telegram"));
        Path working = temp.resolve("java-bot"); Files.createDirectories(working);
        BotProcessService manager = new BotProcessService(shared, properties, contract,
            mock(ChildInfrastructureService.class)) {
            @Override Path resolveBotWorkingDir() { return working; }
        };
        AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture", Map.of(
            "app.runtime.role", "bot-runner", "app.bots.recovery-interval-ms", "50")));
        context.registerBean(BotProcessProperties.class, () -> properties);
        context.registerBean(ChannelRepository.class, () -> repository);
        context.registerBean(SharedConfigService.class, () -> shared);
        context.registerBean(BotProcessService.class, () -> manager);
        context.register(BotAutoStartService.class, Scheduling.class);
        try {
            context.register(Class.forName("com.example.panel.service.BotProcessRecoveryService"));
        } catch (ClassNotFoundException baselineWithoutRecovery) { /* Baseline must fail on behavior. */ }
        try {
            provider.start();
            context.refresh();
            context.getBean(BotAutoStartService.class).autoStartActiveBots();
            await(() -> attempts.get() >= 4 && manager.status(42L).running()
                && Files.isRegularFile(temp.resolve("run/bot-42.pid")), Duration.ofSeconds(20));
            assertThat(attempts).hasValue(4);
            assertThat(maximumLive).hasValue(1);
            long pid = Long.parseLong(Files.readString(temp.resolve("run/bot-42.pid")));
            assertThat(ProcessHandle.of(pid).orElseThrow().isAlive()).isTrue();
            assertThat(manager.stop(42L).message()).isEqualTo("stopped");
            Thread.sleep(500); // Longer than the configured maximum backoff; the scheduler remains active.
            assertThat(attempts).hasValue(4);
            assertThat(Files.exists(temp.resolve("run/bot-42.pid"))).isFalse();
            assertThat(manager.status(42L).running()).isFalse();
        } finally {
            context.close(); provider.stop(0);
            assertThat(children.stream().anyMatch(id -> ProcessHandle.of(id).map(ProcessHandle::isAlive).orElse(false)))
                .as("no owned fixture child remains alive after shutdown").isFalse();
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class Scheduling { }

    private static void await(BooleanSupplier condition, Duration timeout) throws Exception {
        long until = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < until) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(25);
        }
        assertThat(condition.getAsBoolean()).as("automatic recovery after more than two provider failures").isTrue();
    }

    public static class Probe {
        public static void main(String[] args) throws Exception {
            var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(args[0]))
                .header("X-Fixture-Pid", Long.toString(ProcessHandle.current().pid())).GET().build(),
                HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || !response.body().startsWith("{\"ok\":true")) {
                System.out.println("***************************\nAPPLICATION FAILED TO START\n***************************");
                System.out.println("Description:\nFixture proxy returned HTML instead of JSON");
                System.out.flush(); Runtime.getRuntime().halt(1);
            }
            System.out.println("Started RecoveryApplication in 0.1 seconds"); System.out.flush();
            Thread.sleep(300_000);
        }
    }
}
