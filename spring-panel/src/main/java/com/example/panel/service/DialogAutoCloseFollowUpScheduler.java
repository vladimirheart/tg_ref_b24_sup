package com.example.panel.service;

import com.example.panel.runtime.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RuntimeWorkload(id="dialog-auto-close-follow-up-dispatch",roles={RuntimeRole.WORKER},replicaPolicy = RuntimeReplicaPolicy.LEASED)
public class DialogAutoCloseFollowUpScheduler {
    private final DialogAutoCloseFollowUpTaskService tasks;
    public DialogAutoCloseFollowUpScheduler(DialogAutoCloseFollowUpTaskService tasks) { this.tasks=tasks; }
    @Scheduled(fixedDelayString="${panel.auto-close-follow-up.dispatch-interval-ms:3000}")
    public void dispatch() { tasks.dispatchPendingTasks(); }
}
