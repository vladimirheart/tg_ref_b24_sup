package com.example.panel.model.clients;

import java.util.Locale;

/** A successful resolution and an administrative/automatic closure are different outcomes. */
public enum ClientTicketState {
    ACTIVE, RESOLVED, CLOSED;
    public static ClientTicketState of(String raw) {
        return switch(raw==null?"":raw.strip().toLowerCase(Locale.ROOT)) {
            case "resolved" -> RESOLVED;
            case "closed" -> CLOSED;
            default -> ACTIVE;
        };
    }
    public boolean isCompleted() { return this!=ACTIVE; }
}
