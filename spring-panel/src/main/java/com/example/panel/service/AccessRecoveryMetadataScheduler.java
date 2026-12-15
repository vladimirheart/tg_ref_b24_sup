package com.example.panel.service;
import com.example.panel.runtime.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
/** The public recovery service remains available to web; only its periodic cleanup is worker-owned. */
@Component
@RuntimeWorkload(id="access-recovery-metadata-cleanup",roles={RuntimeRole.WORKER},replicaPolicy = RuntimeReplicaPolicy.LEASED)
public class AccessRecoveryMetadataScheduler {
 private final AccessRecoveryService recovery;
 private final RuntimeCoordinationService coordination;
 public AccessRecoveryMetadataScheduler(AccessRecoveryService recovery,RuntimeCoordinationService coordination){this.recovery=recovery;this.coordination=coordination;}
 @Scheduled(fixedDelayString="${app.access-recovery.cleanup-interval:3600000}")
 public void scrub(){coordination.runWithLease("access-recovery-metadata-cleanup",java.time.Duration.ofMinutes(10),recovery::scrubExpiredMetadata);}
}
