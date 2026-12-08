package com.example.supportbot.telegram;

import org.telegram.telegrambots.meta.generics.LongPollingBot;
import org.telegram.telegrambots.updatesreceivers.DefaultBotSession;

/** SDK session keeps its original ordered executor and delivery guards. */
public class ResilientTelegramBotSession extends DefaultBotSession {
    private TelegramPollingClient polling;
    @Override public void setCallback(LongPollingBot callback) {
        super.setCallback(callback);
        if (!(callback.getOptions() instanceof TelegramEndpointOptions options))
            throw new IllegalArgumentException("Resilient Telegram polling requires endpoint options");
        polling = new TelegramPollingClient(options, callback.getBotToken());
        setUpdatesSupplier(polling::getUpdates);
    }
    @Override public void stop() {
        // Close the dedicated HTTP client before acquiring the SDK reader lock.
        if (polling != null) polling.close();
        super.stop();
    }
}
