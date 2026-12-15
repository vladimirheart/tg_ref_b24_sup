package com.example.panel.service;
import com.example.panel.runtime.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component
@RuntimeWorkload(id="registration-notices",roles={RuntimeRole.WORKER},replicaPolicy = RuntimeReplicaPolicy.LEASED)
public class RegistrationNoticeScheduler {
 private final RegistrationNoticeService notices;
 private final RuntimeCoordinationService coordination;
 public RegistrationNoticeScheduler(RegistrationNoticeService notices,RuntimeCoordinationService coordination){this.notices=notices;this.coordination=coordination;}
 @Scheduled(fixedDelayString="${panel.registration-notices.interval-ms:1000}")
 public void dispatch(){coordination.runWithLease("registration-notices",java.time.Duration.ofMinutes(3),notices::dispatch);}
}
