package com.example.panel.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.example.panel.config.BotProcessProperties;
import com.example.panel.entity.Channel;
import com.example.panel.model.channel.BotCredential;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class BotProcessRecoveryAdmissionTest {
    @TempDir Path temp;
    final AtomicInteger launches = new AtomicInteger();
    final SharedConfigService shared = mock(SharedConfigService.class);
    final Channel channel = new Channel();
    BotProcessService manager;

    @BeforeEach
    void setup() throws Exception {
        channel.setId(1L); channel.setActive(true); channel.setPlatform("telegram");
        channel.setToken("fixture-only");
        BotProcessProperties properties = new BotProcessProperties();
        properties.setRecoveryInitialBackoff(Duration.ofNanos(1));
        properties.setRecoveryMaxBackoff(Duration.ofNanos(1));
        BotRuntimeContractService contract = mock(BotRuntimeContractService.class);
        when(contract.resolveBotModule(channel)).thenReturn("bot-telegram");
        when(contract.resolveLaunchPlan(any(), anyString())).thenReturn(
            new BotRuntimeContractService.BotLaunchPlan(List.of("fixture"), "fixture", "jar", "fixture", null));
        when(contract.buildEnvironment(any(), any(), any())).thenReturn(Map.of());
        when(shared.loadRuntimeStatus(anyString())).thenReturn(Map.of());
        Path working = temp.resolve("java-bot"); Files.createDirectories(working);
        manager = new BotProcessService(shared, properties, contract, mock(ChildInfrastructureService.class)) {
            @Override Path resolveBotWorkingDir() { return working; }
            @Override Process launchProcess(ProcessBuilder ignored) {
                launches.incrementAndGet();
                Process exited = mock(Process.class);
                when(exited.isAlive()).thenReturn(false);
                return exited;
            }
            @Override BotProcessStatus awaitProcessReadiness(Process ignored, Path log, long offset,
                                                            Long id, OffsetDateTime start) {
                return BotProcessStatus.error("fixture proxy failure");
            }
        };
        assertThat(manager.start(channel).running()).isFalse();
        assertThat(launches).hasValue(1);
    }

    @Test
    void disabledChannelIsRecheckedBeforeRetryAndCanResumeOnlyWhenEnabled() {
        channel.setActive(false);
        manager.recover(channel, pending());
        assertThat(launches).hasValue(1);
        channel.setActive(true);
        manager.recover(channel, pending());
        assertThat(launches).hasValue(2);
    }

    @Test
    void disabledCredentialNeverFallsBackToChannelToken() {
        channel.setCredentialId(7L);
        when(shared.loadBotCredentials()).thenReturn(List.of(
            new BotCredential(7L, "fixture", "telegram", "another-fixture-token", false)));
        manager.recover(channel, pending());
        assertThat(launches).hasValue(1);
        when(shared.loadBotCredentials()).thenReturn(List.of(
            new BotCredential(7L, "fixture", "telegram", "another-fixture-token", true)));
        manager.recover(channel, pending());
        assertThat(launches).hasValue(2);
    }

    @Test
    void manualStopCancelsAlreadyCollectedRequest() {
        var old = pending();
        manager.stop(1L);
        manager.recover(channel, old);
        assertThat(launches).hasValue(1);
        assertThat(manager.recoverableStarts(1)).isEmpty();
    }

    @Test
    void unknownLivePidIsNeitherSignalledNorReplaced() throws Exception {
        String classpath = System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
        Path args = temp.resolve("other-classpath.args");
        Files.writeString(args, "-cp\n\"" + classpath.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n");
        Path javaExecutable = Path.of(System.getProperty("java.home"), "bin",
            java.io.File.separatorChar == '\\' ? "java.exe" : "java");
        Process unrelated = new ProcessBuilder(javaExecutable.toString(), "-Xmx64m", "@" + args,
            BotProcessServiceTest.ProcessProbe.class.getName(), "hang")
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectErrorStream(true).start();
        try {
            Path pid = temp.resolve("run/bot-1.pid"); Files.createDirectories(pid.getParent());
            Files.writeString(pid, Long.toString(unrelated.pid()));
            var status = manager.recover(channel, pending());
            assertThat(status.running()).isFalse();
            assertThat(unrelated.isAlive()).isTrue();
            assertThat(Files.readString(pid)).isEqualTo(Long.toString(unrelated.pid()));
            assertThat(launches).hasValue(1);
        } finally {
            // Only the Process object created by this fixture is terminated here.
            unrelated.destroyForcibly(); assertThat(unrelated.waitFor(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private BotProcessLifecycle.Recovery pending() {
        return manager.recoverableStarts(1).getFirst();
    }
}
