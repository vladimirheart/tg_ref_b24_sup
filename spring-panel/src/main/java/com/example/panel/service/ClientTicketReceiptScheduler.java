package com.example.panel.service;

import com.example.panel.runtime.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RuntimeWorkload(id="client-ticket-receipt-dispatch",roles={RuntimeRole.WORKER},replicaPolicy = RuntimeReplicaPolicy.LEASED)
public class ClientTicketReceiptScheduler {
 private final ClientTicketReceiptService receipts;
 public ClientTicketReceiptScheduler(ClientTicketReceiptService receipts){this.receipts=receipts;}
 @Scheduled(fixedDelayString="${panel.client-receipts.dispatch-interval-ms:3000}")
 public void dispatch(){receipts.dispatch();}
}
