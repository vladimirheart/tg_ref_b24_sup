package com.example.supportbot.telegram;

import java.time.Clock;
import java.time.Duration;
import org.telegram.telegrambots.bots.DefaultBotOptions;

/** Transport routing only: canonical channel identity and configured proxy remain unchanged. */
final class TelegramEndpointOptions extends DefaultBotOptions {
    private final String primary;
    private final String fallback;
    private final Clock clock;
    private final TelegramResponseStatus responseStatus=new TelegramResponseStatus(super.getHttpContext());
    private boolean usingFallback;
    private boolean pollingConfirmed;
    private long probeAfter;

    TelegramEndpointOptions(String primary) {
        this(primary, "https://api.telegram.org/bot", Clock.systemUTC());
    }
    TelegramEndpointOptions(String primary, String fallback, Clock clock) {
        this.primary = primary;
        this.fallback = fallback;
        this.clock = clock;
        setHttpContext(responseStatus);
        super.setBaseUrl(primary);
    }
    @Override public synchronized String getBaseUrl() {
        return usingFallback ? fallback : primary;
    }
    synchronized String pollingBase() {
        return usingFallback && clock.millis() < probeAfter ? fallback : primary;
    }
    synchronized boolean pollingProbe(String base) {
        return !primary.equals(fallback) && primary.equals(base) && (!pollingConfirmed || usingFallback);
    }
    synchronized boolean failed(String base) {
        if (!primary.equals(base) || primary.equals(fallback)) return false;
        usingFallback = true;
        pollingConfirmed = false;
        probeAfter = clock.millis() + Duration.ofMinutes(1).toMillis();
        return true;
    }
    synchronized void succeeded(String base) {
        if (primary.equals(base)) { usingFallback = false; pollingConfirmed = true; }
    }
    String fallback() { return fallback; }
    @FunctionalInterface interface ApiCall<T> { T run() throws org.telegram.telegrambots.meta.exceptions.TelegramApiException; }
    <T> T execute(boolean readOnly, ApiCall<T> call) throws org.telegram.telegrambots.meta.exceptions.TelegramApiException {
        String base = getBaseUrl();
        try { return responseStatus.invoke(call); }
        catch (org.telegram.telegrambots.meta.exceptions.TelegramApiException failure) {
            if (transientFailure(failure) && failed(base) && readOnly) return responseStatus.invoke(call);
            throw failure;
        }
    }
    static boolean transientFailure(org.telegram.telegrambots.meta.exceptions.TelegramApiException ex) {
        if (ex instanceof org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException request
                && request.getErrorCode() != null && request.getErrorCode() > 0) return request.getErrorCode() >= 500;
        for (Throwable cause = ex; cause != null; cause = cause.getCause())
            if (cause instanceof java.io.IOException) return true;
        return false;
    }
    static String describe(org.telegram.telegrambots.meta.exceptions.TelegramApiException ex) {
        if (ex instanceof org.telegram.telegrambots.meta.exceptions.TelegramApiRequestException request
                && request.getErrorCode() != null && request.getErrorCode() > 0) return "Telegram API HTTP " + request.getErrorCode();
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.fasterxml.jackson.core.JsonProcessingException) return "Telegram API/прокси вернул некорректный ответ вместо JSON";
            if (cause instanceof javax.net.ssl.SSLException) return "ошибка TLS соединения с Telegram API/прокси";
            if (cause instanceof java.net.SocketTimeoutException) return "истекло время ожидания Telegram API/прокси";
            if (cause instanceof java.net.ConnectException) return "Telegram API/прокси отклонил соединение";
            if (cause instanceof java.io.IOException) return "сетевая ошибка Telegram API/прокси";
        }
        return "Telegram API не подтвердил результат";
    }
}
