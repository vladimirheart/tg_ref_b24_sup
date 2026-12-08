package com.example.panel.service;
import com.example.panel.runtime.*;
import java.time.Duration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RuntimeWorkload(
    id = "dialog-register-delivery",
    roles = {RuntimeRole.WORKER},
    replicaPolicy = RuntimeReplicaPolicy.LEASED
)
public class DialogRegisterDeliveryScheduler {
    private final DialogRegisterDeliveryService service;
    private final RuntimeCoordinationService coordination;
    public DialogRegisterDeliveryScheduler(DialogRegisterDeliveryService service,RuntimeCoordinationService coordination) {
        this.service=service;this.coordination=coordination;
    }
    @Scheduled(fixedDelayString="${panel.reports.dispatch-interval-ms:60000}")
    public void dispatch() { coordination.runWithLease("dialog-register-delivery",Duration.ofMinutes(5),service::tick); }
}
