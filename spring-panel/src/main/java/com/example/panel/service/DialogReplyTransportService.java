package com.example.panel.service;

import com.example.panel.entity.Channel;
import com.example.panel.repository.ChannelRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;

@Service
public class DialogReplyTransportService {

    private static final Logger log = LoggerFactory.getLogger(DialogReplyTransportService.class);

    private static final String DEFAULT_TELEGRAM_API_ROOT_URL = "https://api.telegram.org";
    private static final List<String> DEFAULT_MAX_API_ROOT_URLS = List.of(
        "https://platform-api2.max.ru",
        "https://platform-api.max.ru"
    );
    private static final int MAX_ATTACHMENT_READY_RETRY_ATTEMPTS = 5;
    private static final long MAX_ATTACHMENT_READY_RETRY_DELAY_MILLIS = 500L;
    private static final Duration TELEGRAM_REQUEST_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration TELEGRAM_MEDIA_REQUEST_TIMEOUT = Duration.ofSeconds(120);
    private static final Duration GENERIC_PROVIDER_REQUEST_TIMEOUT = Duration.ofSeconds(20);
    private static final String MULTIPART_BOUNDARY = "----BENDER-DIALOGS-BOUNDARY";
    private static final String TELEGRAM_MEDIA_METHOD = "sendDocument";

    private final ChannelRepository channelRepository;
    private final IntegrationNetworkService integrationNetworkService;
    private final ObjectMapper objectMapper;

    public DialogReplyTransportService(ChannelRepository channelRepository,
                                       IntegrationNetworkService integrationNetworkService,
                                       ObjectMapper objectMapper) {
        this.channelRepository = channelRepository;
        this.integrationNetworkService = integrationNetworkService;
        this.objectMapper = objectMapper;
    }

    public Optional<Channel> loadChannel(Long channelId) {
        if (channelId == null) {
            return Optional.empty();
        }
        return channelRepository.findById(channelId);
    }

    public DialogReplyTransportResult sendText(Channel channel,
                                               Long userId,
                                               String message,
                                               Long replyToTelegramId) {
        return sendTextInternal(channel,userId,message,replyToTelegramId,()->true);
    }

    public DialogReplyTransportResult sendTextGuarded(Channel channel,Long userId,String message,
                                                     Long replyToTelegramId,BooleanSupplier sendGuard) {
        if (channel==null || sendGuard==null || !java.util.Set.of("telegram","vk","max").contains(channel.getPlatform()==null?"":channel.getPlatform()))
            return scopeDenied();
        return sendTextInternal(channel,userId,message,replyToTelegramId,sendGuard);
    }

    private DialogReplyTransportResult sendTextInternal(Channel channel,Long userId,String message,
                                                       Long replyToTelegramId,BooleanSupplier sendGuard) {
        String platform = normalizePlatform(channel != null ? channel.getPlatform() : null);
        return switch (platform) {
            case "vk" -> sendVkText(channel, userId, message, sendGuard);
            case "max" -> sendMaxText(channel, userId, message, replyToTelegramId, sendGuard);
            default -> sendTelegramText(channel, userId, message, replyToTelegramId, sendGuard);
        };
    }

    /** Receipt retries must stay on the configured proxy, including explicit API rejections. */
    public DialogReplyTransportResult sendReceiptText(Channel channel,Long userId,String text,BooleanSupplier guard) {
        if(channel==null||guard==null) return scopeDenied();
        return switch(normalizePlatform(channel.getPlatform())) {
            case "telegram" -> sendTelegramText(channel,userId,text,null,guard,true);
            case "vk" -> sendVkText(channel,userId,text,guard);
            case "max" -> sendMaxText(channel,userId,text,null,guard);
            default -> scopeDenied();
        };
    }

    /** System support notice: pin the configured proxy and use a MAX chat recipient. */
    public DialogReplyTransportResult sendRegistrationSupportText(Channel channel,Long recipient,String text,BooleanSupplier guard){
        if(channel==null||guard==null)return scopeDenied();
        return switch(normalizePlatform(channel.getPlatform())){
            case "telegram" -> sendTelegramText(channel,recipient,text,null,guard,true,false);
            case "vk" -> sendVkText(channel,recipient,text,guard);
            case "max" -> sendMaxText(channel,recipient,text,null,guard,true);
            default -> scopeDenied();
        };
    }

    private DialogReplyTransportResult scopeDenied() {
        return DialogReplyTransportResult.failure("Отправка отменена: данные или права изменились.",
            "scope_denied","warning","terminal",null,null,null,null,null);
    }

    private Channel textNetworkCopy(Channel source) {
        Channel copy=new Channel();
        if (source!=null) {
            copy.setId(source.getId());copy.setToken(source.getToken());copy.setPlatform(source.getPlatform());
            copy.setPlatformConfig(source.getPlatformConfig());copy.setDeliverySettings(source.getDeliverySettings());
            copy.setCredentialId(source.getCredentialId());copy.setActive(source.getActive());
        }
        return copy;
    }

    public DialogReplyTransportResult editTelegramMessage(Channel channel,Long userId,Long telegramMessageId,String message) {
        return editTelegramMessageInternal(channel,userId,telegramMessageId,message,()->true);
    }
    public DialogReplyTransportResult editTelegramMessageGuarded(Channel channel,Long userId,Long telegramMessageId,String message,BooleanSupplier sendGuard) {
        if (channel==null || !"telegram".equals(channel.getPlatform()) || sendGuard==null) return scopeDenied();
        return editTelegramMessageInternal(channel,userId,telegramMessageId,message,sendGuard);
    }

    private DialogReplyTransportResult editTelegramMessageInternal(Channel channel,
                                                          Long userId,
                                                          Long telegramMessageId,
                                                          String message, BooleanSupplier sendGuard) {
        String platform = normalizePlatform(channel != null ? channel.getPlatform() : null);
        if (!"telegram".equals(platform)) {
            return DialogReplyTransportResult.failure(
                "Редактирование provider-side сообщений сейчас поддерживается только для Telegram.",
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                platform,
                null,
                null
            );
        }
        long startedAtNs = System.nanoTime();
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", userId);
            payload.put("message_id", telegramMessageId);
            payload.put("text", message);
            HttpClient client = integrationNetworkService.createChannelHttpClient(textNetworkCopy(channel), TELEGRAM_REQUEST_TIMEOUT);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(buildTelegramMethodUrl(channel, "editMessageText")))
                .timeout(TELEGRAM_REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build();
            if (sendGuard==null || !sendGuard.getAsBoolean()) return scopeDenied();
            RuntimeLeaseGuard.check();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            DialogReplyTransportResult result = resolveTelegramTransportResult(
                response,
                "Ошибка редактирования сообщения в Telegram.",
                elapsedMillis(startedAtNs)
            );
            return result.success()
                ? DialogReplyTransportResult.success(telegramMessageId, result.durationMs())
                : result;
        } catch (HttpTimeoutException ex) {
            return failureForException(
                "Не удалось отредактировать сообщение в Telegram: превышено время ожидания.",
                "timeout",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return failureForException(
                "Не удалось отредактировать сообщение в Telegram.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            return failureForException(
                "Не удалось отредактировать сообщение в Telegram.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    public DialogReplyTransportResult deleteTelegramMessage(Channel channel,Long userId,Long telegramMessageId) {
        return deleteTelegramMessageInternal(channel,userId,telegramMessageId,()->true);
    }
    public DialogReplyTransportResult deleteTelegramMessageGuarded(Channel channel,Long userId,Long telegramMessageId,BooleanSupplier sendGuard) {
        if (channel==null || !"telegram".equals(channel.getPlatform()) || sendGuard==null) return scopeDenied();
        return deleteTelegramMessageInternal(channel,userId,telegramMessageId,sendGuard);
    }

    private DialogReplyTransportResult deleteTelegramMessageInternal(Channel channel,
                                                            Long userId,
                                                            Long telegramMessageId, BooleanSupplier sendGuard) {
        String platform = normalizePlatform(channel != null ? channel.getPlatform() : null);
        if (!"telegram".equals(platform)) {
            return DialogReplyTransportResult.failure(
                "Удаление provider-side сообщений сейчас поддерживается только для Telegram.",
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                platform,
                null,
                null
            );
        }
        long startedAtNs = System.nanoTime();
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", userId);
            payload.put("message_id", telegramMessageId);
            HttpClient client = integrationNetworkService.createChannelHttpClient(textNetworkCopy(channel), TELEGRAM_REQUEST_TIMEOUT);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(buildTelegramMethodUrl(channel, "deleteMessage")))
                .timeout(TELEGRAM_REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build();
            if (sendGuard==null || !sendGuard.getAsBoolean()) return scopeDenied();
            RuntimeLeaseGuard.check();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            DialogReplyTransportResult result = resolveTelegramTransportResult(
                response,
                "Ошибка удаления сообщения в Telegram.",
                elapsedMillis(startedAtNs)
            );
            return result.success()
                ? DialogReplyTransportResult.success(telegramMessageId, result.durationMs())
                : result;
        } catch (HttpTimeoutException ex) {
            return failureForException(
                "Не удалось удалить сообщение в Telegram: превышено время ожидания.",
                "timeout",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return failureForException(
                "Не удалось удалить сообщение в Telegram.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            return failureForException(
                "Не удалось удалить сообщение в Telegram.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    public DialogReplyTransportResult sendMedia(Channel channel,
                                                Long userId,
                                                MultipartFile file,
                                                String caption,
                                                String originalName,
                                                Long replyToTelegramId) {
        String platform = normalizePlatform(channel != null ? channel.getPlatform() : null);
        if ("max".equals(platform)) {
            try {
                return sendMaxMedia(channel, userId, file, caption, originalName, replyToTelegramId);
            } catch (UploadFailure failure) {
                return failure.result;
            }
        }
        if ("telegram".equals(platform)) {
            return sendTelegramMediaSafely(channel, userId, file, caption, originalName, replyToTelegramId,()->true);
        }
        return DialogReplyTransportResult.failure(
            "Отправка медиа пока поддерживается только для Telegram и MAX.",
            "validation_error",
            "warning",
            "terminal",
            null,
            null,
            null,
            null,
            null
        );
    }

    private DialogReplyTransportResult sendTelegramText(Channel channel,
                                                        Long userId,
                                                        String message,
                                                        Long replyToTelegramId,BooleanSupplier sendGuard) {
        return sendTelegramText(channel,userId,message,replyToTelegramId,sendGuard,false);
    }

    private DialogReplyTransportResult sendTelegramText(Channel channel,Long userId,String message,
                                                        Long replyToTelegramId,BooleanSupplier sendGuard,boolean receipt) {
        return sendTelegramText(channel,userId,message,replyToTelegramId,sendGuard,receipt,receipt);
    }
    private DialogReplyTransportResult sendTelegramText(Channel channel,Long userId,String message,
        Long replyToTelegramId,BooleanSupplier sendGuard,boolean receipt,boolean removeKeyboard){
        long startedAtNs = System.nanoTime();
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", userId);
            payload.put("text", message);
            if(removeKeyboard) payload.put("reply_markup",Map.of("remove_keyboard",true));
            if (replyToTelegramId != null) {
                payload.put("reply_to_message_id", replyToTelegramId);
            }
            HttpClient client = integrationNetworkService.createChannelHttpClient(textNetworkCopy(channel), TELEGRAM_REQUEST_TIMEOUT);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(buildTelegramMethodUrl(channel, "sendMessage")))
                .timeout(TELEGRAM_REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                .build();
            if (sendGuard==null || !sendGuard.getAsBoolean()) return scopeDenied();
            RuntimeLeaseGuard.check();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (!receipt && shouldRetryTelegramTextDirectly(channel, response)) {
                log.warn(
                    "Telegram Bot API mirror returned HTTP {} for channel {} sendMessage; retrying through the direct Telegram API",
                    response.statusCode(),
                    channel != null ? channel.getId() : null
                );
                HttpRequest directRequest = HttpRequest.newBuilder()
                    .uri(URI.create(DEFAULT_TELEGRAM_API_ROOT_URL + "/bot" + channel.getToken() + "/sendMessage"))
                    .timeout(TELEGRAM_REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(payload)))
                    .build();
                if (sendGuard==null || !sendGuard.getAsBoolean()) return scopeDenied();
                response = integrationNetworkService
                    .createDirectHttpClient(TELEGRAM_REQUEST_TIMEOUT)
                    .send(directRequest, HttpResponse.BodyHandlers.ofString());
            }
            return resolveTelegramTransportResult(
                response,
                "Ошибка отправки сообщения в Telegram.",
                elapsedMillis(startedAtNs)
            );
        } catch (HttpTimeoutException ex) {
            return failureForException(
                "Не удалось отправить сообщение в Telegram: превышено время ожидания.",
                "timeout",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return failureForException(
                "Не удалось отправить сообщение в Telegram.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            return failureForException(
                "Не удалось отправить сообщение в Telegram.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    private boolean shouldRetryTelegramTextDirectly(Channel channel, HttpResponse<String> response) {
        if (response == null || !isGatewayFailure(response.statusCode())) {
            return false;
        }
        // A gateway HTML/empty response does not prove the first POST was rejected.
        // Only an explicit Bot API rejection can safely use the legacy direct fallback.
        return isTelegramApiFailure(response.body())
            && StringUtils.hasText(integrationNetworkService.resolveTelegramLegacyBotApiBaseUrl(channel));
    }

    private boolean isGatewayFailure(int statusCode) {
        return statusCode == 502 || statusCode == 503 || statusCode == 504;
    }

    private DialogReplyTransportResult sendVkText(Channel channel, Long userId, String text,BooleanSupplier sendGuard) {
        if (userId == null || userId <= 0 || userId > Integer.MAX_VALUE || !StringUtils.hasText(text)) {
            return DialogReplyTransportResult.failure(
                "Некорректные параметры отправки в VK.",
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                null,
                null,
                null
            );
        }
        long startedAtNs = System.nanoTime();
        try {
            String query = "peer_id=" + userId.intValue()
                + "&random_id=" + Math.abs((int) System.nanoTime())
                + "&message=" + URLEncoder.encode(text, StandardCharsets.UTF_8)
                + "&access_token=" + URLEncoder.encode(channel.getToken(), StandardCharsets.UTF_8)
                + "&v=5.199";
            HttpClient client = integrationNetworkService.createChannelHttpClient(textNetworkCopy(channel), GENERIC_PROVIDER_REQUEST_TIMEOUT);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("https://api.vk.com/method/messages.send"))
                .timeout(GENERIC_PROVIDER_REQUEST_TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(query, StandardCharsets.UTF_8))
                .build();
            if (sendGuard==null || !sendGuard.getAsBoolean()) return scopeDenied();
            RuntimeLeaseGuard.check();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return resolveVkTransportResult(response, elapsedMillis(startedAtNs));
        } catch (HttpTimeoutException ex) {
            return failureForException(
                "Не удалось отправить сообщение в VK: превышено время ожидания.",
                "timeout",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return failureForException(
                "Не удалось отправить сообщение в VK.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            return failureForException(
                "Не удалось отправить сообщение в VK.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    private DialogReplyTransportResult sendMaxText(Channel channel,
                                                    Long userId,
                                                    String text,
                                                    Long replyToTelegramId,BooleanSupplier sendGuard) {
        return sendMaxText(channel,userId,text,replyToTelegramId,sendGuard,false);
    }
    private DialogReplyTransportResult sendMaxText(Channel channel,Long userId,String text,Long replyToTelegramId,BooleanSupplier sendGuard,boolean supportChat){
        if (userId == null || !StringUtils.hasText(text)) {
            return DialogReplyTransportResult.failure(
                "Некорректные параметры отправки в MAX.",
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                null,
                null,
                null
            );
        }
        long startedAtNs = System.nanoTime();
        try {
            Map<String, Object> requestBody = new LinkedHashMap<>();
            requestBody.put("text", text);
            appendMaxReplyLink(requestBody, replyToTelegramId);
            HttpClient client = integrationNetworkService.createChannelHttpClient(textNetworkCopy(channel), GENERIC_PROVIDER_REQUEST_TIMEOUT);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(DEFAULT_MAX_API_ROOT_URLS.get(0) + "/messages?"+(supportChat?"chat_id=":"user_id=") + userId))
                .timeout(GENERIC_PROVIDER_REQUEST_TIMEOUT)
                .header("Authorization", channel.getToken())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody), StandardCharsets.UTF_8))
                .build();
            if (sendGuard==null || !sendGuard.getAsBoolean()) return scopeDenied();
            RuntimeLeaseGuard.check();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return resolveMaxTransportResult(
                response,
                "Не удалось отправить сообщение в MAX.",
                elapsedMillis(startedAtNs)
            );
        } catch (HttpTimeoutException ex) {
            return failureForException(
                "Не удалось отправить сообщение в MAX: превышено время ожидания.",
                "timeout",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return failureForException(
                "Не удалось отправить сообщение в MAX.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            return failureForException(
                "Не удалось отправить сообщение в MAX.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    public DialogReplyTransportResult sendTelegramDocumentGuarded(Channel channel,Long userId,MultipartFile file,
            String caption,BooleanSupplier sendGuard) {
        if(channel==null||!"telegram".equals(channel.getPlatform())||sendGuard==null)return scopeDenied();
        return sendTelegramMediaSafely(channel,userId,file,caption,file==null?null:file.getOriginalFilename(),null,sendGuard);
    }

    private DialogReplyTransportResult sendTelegramMediaSafely(Channel channel,
                                                               Long userId,
                                                               MultipartFile file,
                                                               String caption,
                                                               String originalName,
                                                               Long replyToTelegramId, BooleanSupplier sendGuard) {
        long startedAtNs = System.nanoTime();
        if (userId == null) {
            return DialogReplyTransportResult.failure(
                "Не удалось определить получателя в Telegram.",
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                null,
                null,
                null
            );
        }
        String normalizedCaption = normalizeCaption(caption);
        String validationError = validateTelegramMedia(file);
        if (validationError != null) {
            return DialogReplyTransportResult.failure(
                validationError,
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                null,
                null,
                null
            );
        }

        String resolvedOriginalName = resolveOriginalFilename(file, originalName);
        String sanitizedFilename = sanitizeMultipartFilename(resolvedOriginalName, file.getContentType());
        String contentType = normalizeContentType(file.getContentType());
        long fileSize = safeSize(file);

        try {
            return sendTelegramMediaDirect(
                channel,
                userId,
                file,
                normalizedCaption,
                replyToTelegramId,
                TELEGRAM_MEDIA_METHOD,
                resolvedOriginalName,
                sanitizedFilename,
                contentType,
                fileSize,
                elapsedMillis(startedAtNs),sendGuard
            );
        } catch (HttpTimeoutException ex) {
            logTelegramMediaException(TELEGRAM_MEDIA_METHOD, userId, resolvedOriginalName, sanitizedFilename, contentType, fileSize, ex);
            return failureForException(
                "Не удалось отправить файл в Telegram: превышено время ожидания загрузки.",
                "timeout",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            logTelegramMediaException(TELEGRAM_MEDIA_METHOD, userId, resolvedOriginalName, sanitizedFilename, contentType, fileSize, ex);
            return failureForException(
                "Не удалось отправить файл в Telegram. Проверьте сеть и повторите попытку.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            logTelegramMediaException(TELEGRAM_MEDIA_METHOD, userId, resolvedOriginalName, sanitizedFilename, contentType, fileSize, ex);
            return failureForException(
                "Не удалось отправить файл в Telegram. Проверьте сеть и повторите попытку.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (RuntimeException ex) {
            logTelegramMediaException(TELEGRAM_MEDIA_METHOD, userId, resolvedOriginalName, sanitizedFilename, contentType, fileSize, ex);
            return failureForException(
                "Не удалось отправить файл в Telegram. Проверьте сеть и повторите попытку.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    private DialogReplyTransportResult sendTelegramMediaDirect(Channel channel,
                                                               Long userId,
                                                               MultipartFile file,
                                                               String caption,
                                                               Long replyToTelegramId,
                                                               String method,
                                                               String originalName,
                                                               String sanitizedFilename,
                                                               String contentType,
                                                               long fileSize,
                                                               Long durationMs,BooleanSupplier sendGuard) throws IOException, InterruptedException {
        HttpClient client = integrationNetworkService.createChannelHttpClient(textNetworkCopy(channel), TELEGRAM_MEDIA_REQUEST_TIMEOUT);
        String fieldName = resolveTelegramField(method);
        Path multipartFile = createMultipartTempFile(
            List.of(
                new MultipartField("chat_id", String.valueOf(userId)),
                new MultipartField("caption", caption),
                new MultipartField("reply_to_message_id", replyToTelegramId != null ? String.valueOf(replyToTelegramId) : null)
            ),
            fieldName,
            file,
            sanitizedFilename,
            contentType
        );
        try {
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(buildTelegramMethodUrl(channel, method)))
                .timeout(TELEGRAM_MEDIA_REQUEST_TIMEOUT)
                .header("Content-Type", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofFile(multipartFile))
                .build();
            if(sendGuard==null||!sendGuard.getAsBoolean())return scopeDenied();
            RuntimeLeaseGuard.check();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2 || isTelegramApiFailure(response.body())) {
                logTelegramMediaApiError(method, response.statusCode(), userId, originalName, sanitizedFilename, contentType, fileSize, response.body());
            }
            return resolveTelegramTransportResult(
                response,
                "Не удалось отправить файл в Telegram.",
                durationMs
            );
        } finally {
            deleteTempFileQuietly(multipartFile);
        }
    }

    private DialogReplyTransportResult sendMaxMedia(Channel channel,
                                                    Long userId,
                                                    MultipartFile file,
                                                    String caption,
                                                    String originalName,
                                                    Long replyToTelegramId) {
        long startedAtNs = System.nanoTime();
        if (userId == null) {
            return DialogReplyTransportResult.failure(
                "Не удалось определить получателя в MAX.",
                "validation_error",
                "warning",
                "terminal",
                null,
                null,
                null,
                null,
                null
            );
        }
        String uploadType = resolveMaxUploadType(file != null ? file.getContentType() : null, originalName);
        String attachmentType = resolveMaxAttachmentType(uploadType);
        Map<String, Object> uploadInit = createMaxUpload(channel, channel.getToken(), uploadType);
        if (uploadInit == null) {
            return DialogReplyTransportResult.failure(
                "Не удалось создать upload-сессию в MAX.",
                "provider_error",
                "critical",
                "transient",
                null,
                null,
                null,
                null,
                elapsedMillis(startedAtNs)
            );
        }
        String uploadUrl = firstNonBlank(
            stringValue(uploadInit.get("url")),
            stringValue(uploadInit.get("upload_url"))
        );
        if (!StringUtils.hasText(uploadUrl)) {
            return DialogReplyTransportResult.failure(
                "MAX не вернул URL загрузки файла.",
                "provider_error",
                "critical",
                "transient",
                null,
                null,
                null,
                null,
                elapsedMillis(startedAtNs)
            );
        }
        if (!isAllowedMaxUploadUrl(uploadUrl)) {
            return DialogReplyTransportResult.failure(
                "MAX вернул URL загрузки вне разрешённого CDN-контура.",
                "security_error",
                "critical",
                "terminal",
                null,
                null,
                null,
                null,
                elapsedMillis(startedAtNs)
            );
        }
        Map<String, Object> uploadedPayload = uploadMaxBinary(channel, channel.getToken(), uploadUrl, file, originalName);
        if (uploadedPayload == null || uploadedPayload.isEmpty()) {
            return DialogReplyTransportResult.failure(
                "Не удалось загрузить файл в MAX.",
                "provider_error",
                "critical",
                "transient",
                null,
                null,
                null,
                null,
                elapsedMillis(startedAtNs)
            );
        }
        if (!uploadedPayload.containsKey("token") && uploadInit.containsKey("token")) {
            uploadedPayload.put("token", uploadInit.get("token"));
        }

        Map<String, Object> requestBody = new LinkedHashMap<>();
        if (StringUtils.hasText(caption)) {
            requestBody.put("text", caption.trim());
        }
        requestBody.put("attachments", List.of(Map.of(
            "type", attachmentType,
            "payload", uploadedPayload
        )));
        appendMaxReplyLink(requestBody, replyToTelegramId);
        try {
            return sendMaxMediaMessage(channel, channel.getToken(), userId, requestBody, elapsedMillis(startedAtNs));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return failureForException(
                "Не удалось отправить файл в MAX.",
                "unknown_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        } catch (IOException ex) {
            return failureForException(
                "Не удалось отправить файл в MAX.",
                "network_error",
                "critical",
                "transient",
                ex,
                elapsedMillis(startedAtNs)
            );
        }
    }

    private static final class UploadFailure extends RuntimeException {
        final DialogReplyTransportResult result;
        UploadFailure(DialogReplyTransportResult result) { super(result.error()); this.result = result; }
    }

    private Map<String, Object> requireMaxUploadResponse(HttpResponse<String> response) {
        Map<String,Object> payload = readJsonObject(response.body());
        if (response.statusCode() / 100 != 2 || payload == null || payload.isEmpty()
                || payload.containsKey("code") || payload.containsKey("error")
                || Boolean.FALSE.equals(payload.get("success"))) {
            throw new UploadFailure(resolveMaxTransportResult(response, "MAX не подтвердил загрузку файла.", null));
        }
        return payload;
    }

    private Map<String, Object> createMaxUpload(Channel channel, String token, String uploadType) {
        try {
            HttpClient client = integrationNetworkService.createChannelHttpClient(channel, GENERIC_PROVIDER_REQUEST_TIMEOUT);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(DEFAULT_MAX_API_ROOT_URLS.get(0) + "/uploads?type=" + URLEncoder.encode(uploadType, StandardCharsets.UTF_8)))
                .timeout(GENERIC_PROVIDER_REQUEST_TIMEOUT)
                .header("Authorization", token)
                .POST(HttpRequest.BodyPublishers.noBody()).build();
            com.example.panel.service.RuntimeLeaseGuard.check();
            return requireMaxUploadResponse(client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UploadFailure(failureForException("Не удалось дождаться ответа MAX при создании загрузки.",
                "unknown_error", "critical", "transient", ex, null));
        } catch (IOException ex) {
            throw new UploadFailure(failureForException("Не удалось дождаться ответа MAX при создании загрузки.",
                "network_error", "critical", "transient", ex, null));
        }
    }

    private Map<String, Object> uploadMaxBinary(Channel channel,
                                                String token,
                                                String uploadUrl,
                                                MultipartFile file,
                                                String originalName) {
        String sanitizedFilename = sanitizeMultipartFilename(resolveOriginalFilename(file, originalName), file != null ? file.getContentType() : null);
        String contentType = normalizeContentType(file != null ? file.getContentType() : null);
        Path multipartFile = null;
        try {
            HttpClient client = integrationNetworkService.createChannelHttpClient(channel, GENERIC_PROVIDER_REQUEST_TIMEOUT);
            multipartFile = createMultipartTempFile(List.of(), "data", file, sanitizedFilename, contentType);
            HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(uploadUrl))
                .timeout(GENERIC_PROVIDER_REQUEST_TIMEOUT)
                .header("Authorization", token)
                .header("Content-Type", "multipart/form-data; boundary=" + MULTIPART_BOUNDARY)
                .POST(HttpRequest.BodyPublishers.ofFile(multipartFile)).build();
            com.example.panel.service.RuntimeLeaseGuard.check();
            return requireMaxUploadResponse(client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8)));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new UploadFailure(failureForException("Не удалось дождаться ответа MAX при загрузке файла.",
                "unknown_error", "critical", "transient", ex, null));
        } catch (IOException ex) {
            throw new UploadFailure(failureForException("Не удалось дождаться ответа MAX при загрузке файла.",
                "network_error", "critical", "transient", ex, null));
        } finally {
            deleteTempFileQuietly(multipartFile);
        }
    }

    private void appendMaxReplyLink(Map<String, Object> requestBody, Long replyToTelegramId) {
        if (replyToTelegramId == null || replyToTelegramId <= 0L) {
            return;
        }
        requestBody.put("link", Map.of(
            "type", "reply",
            "mid", String.valueOf(replyToTelegramId)
        ));
    }

    private boolean isAllowedMaxUploadUrl(String rawUrl) {
        try {
            URI uri = URI.create(rawUrl);
            String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
            boolean allowedHost = host.equals("oneme.ru") || host.endsWith(".oneme.ru")
                || host.equals("okcdn.ru") || host.endsWith(".okcdn.ru")
                || host.equals("mycdn.me") || host.endsWith(".mycdn.me");
            return "https".equalsIgnoreCase(uri.getScheme()) && allowedHost && uri.getUserInfo() == null;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private String buildTelegramMethodUrl(Channel channel, String methodName) {
        return resolveTelegramBotApiPrefix(channel) + channel.getToken() + "/" + methodName;
    }

    private String resolveTelegramBotApiPrefix(Channel channel) {
        return normalizeTelegramApiRootUrl(readTelegramApiRootUrl(channel)) + "/bot";
    }

    private String readTelegramApiRootUrl(Channel channel) {
        Map<String, Object> config = parseJsonMap(channel != null ? channel.getPlatformConfig() : null);
        String configured = firstText(
            config.get("base_url"),
            config.get("baseUrl"),
            config.get("api_base_url"),
            config.get("apiBaseUrl"),
            config.get("telegram_api_base_url"),
            config.get("telegramApiBaseUrl")
        );
        if (StringUtils.hasText(configured)) {
            return configured;
        }
        String legacy = integrationNetworkService.resolveTelegramLegacyBotApiBaseUrl(channel);
        return StringUtils.hasText(legacy) ? legacy : DEFAULT_TELEGRAM_API_ROOT_URL;
    }

    private Map<String, Object> parseJsonMap(String rawJson) {
        if (!StringUtils.hasText(rawJson)) {
            return Map.of();
        }
        try {
            JsonNode node = objectMapper.readTree(rawJson);
            if (!node.isObject()) {
                return Map.of();
            }
            return objectMapper.convertValue(node, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private String firstText(Object... candidates) {
        if (candidates == null) {
            return "";
        }
        for (Object candidate : candidates) {
            if (candidate instanceof String text && StringUtils.hasText(text)) {
                return text.trim();
            }
        }
        return "";
    }

    private String normalizeTelegramApiRootUrl(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            return DEFAULT_TELEGRAM_API_ROOT_URL;
        }
        String normalized = rawUrl.trim().replaceAll("/+$", "");
        if ((DEFAULT_TELEGRAM_API_ROOT_URL + "/bot").equals(normalized)) {
            return DEFAULT_TELEGRAM_API_ROOT_URL;
        }
        if (normalized.endsWith("/bot")) {
            return normalized.substring(0, normalized.length() - 4);
        }
        return normalized;
    }

    private Long extractTelegramMessageId(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode messageId = root.path("result").path("message_id");
            return messageId.isNumber() ? messageId.longValue() : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private Long extractVkMessageId(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode response = root.path("response");
            return response.isNumber() ? response.longValue() : null;
        } catch (IOException ex) {
            return null;
        }
    }

    private Map<String, Object> readJsonObject(String body) {
        if (!StringUtils.hasText(body)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(body);
            if (root == null || !root.isObject()) {
                return null;
            }
            return objectMapper.convertValue(root, Map.class);
        } catch (IOException ex) {
            return null;
        }
    }

    private String normalizePlatform(String platform) {
        return platform != null ? platform.trim().toLowerCase(Locale.ROOT) : "telegram";
    }

    private String resolveMaxUploadType(String contentType, String originalName) {
        String messageType = resolveMessageType(contentType, originalName);
        return switch (messageType) {
            case "audio" -> "audio";
            case "video" -> "video";
            case "image", "animation" -> "image";
            default -> "file";
        };
    }

    private String resolveMaxAttachmentType(String uploadType) {
        return switch (uploadType) {
            case "audio" -> "audio";
            case "video" -> "video";
            case "image" -> "image";
            default -> "file";
        };
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        String normalized = String.valueOf(value).trim();
        return normalized.isEmpty() ? null : normalized;
    }

    private DialogReplyTransportResult sendMaxMediaMessage(Channel channel,
                                                           String token,
                                                           Long userId,
                                                           Map<String, Object> requestBody,
                                                           Long durationMs) throws IOException, InterruptedException {
        DialogReplyTransportResult lastFailure = DialogReplyTransportResult.failure(
            "Не удалось отправить файл в MAX.",
            "provider_error",
            "critical",
            "transient",
            null,
            null,
            null,
            null,
            durationMs
        );
        for (String apiRoot : DEFAULT_MAX_API_ROOT_URLS) {
            for (int attempt = 0; attempt < MAX_ATTACHMENT_READY_RETRY_ATTEMPTS; attempt++) {
                HttpResponse<String> response;
                try {
                    HttpClient client = integrationNetworkService.createChannelHttpClient(channel, GENERIC_PROVIDER_REQUEST_TIMEOUT);
                    HttpRequest request = HttpRequest.newBuilder()
                        .uri(URI.create(apiRoot + "/messages?user_id=" + userId))
                        .timeout(GENERIC_PROVIDER_REQUEST_TIMEOUT)
                        .header("Authorization", token)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(requestBody), StandardCharsets.UTF_8))
                        .build();
                    com.example.panel.service.RuntimeLeaseGuard.check();
                    response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                } catch (IOException ex) {
                    lastFailure = failureForException(
                        "Не удалось отправить файл в MAX.",
                        "network_error",
                        "critical",
                        "transient",
                        ex,
                        durationMs
                    );
                    log.warn("MAX media message request failed via host {}: {}", URI.create(apiRoot).getHost(), ex.getClass().getSimpleName());
                    return lastFailure;
                }
                DialogReplyTransportResult result = resolveMaxTransportResult(
                    response,
                    "Не удалось отправить файл в MAX.",
                    durationMs
                );
                if (result.success()) {
                    return result;
                }
                lastFailure = result;
                if ("unknown_error".equals(result.classification()) || result.httpStatus() != null && result.httpStatus() >= 500) return result;
                String responseBody = response.body();
                if (!"attachment.not.ready".equalsIgnoreCase(resolveMaxApiErrorCode(responseBody))) {
                    break;
                }
                if (attempt + 1 >= MAX_ATTACHMENT_READY_RETRY_ATTEMPTS) {
                    break;
                }
                Thread.sleep(MAX_ATTACHMENT_READY_RETRY_DELAY_MILLIS * (attempt + 1L));
            }
        }
        return lastFailure;
    }

    private String resolveMaxApiErrorCode(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return null;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return firstNonBlank(
                root.path("code").asText(""),
                root.path("error_code").asText(""),
                root.path("errorCode").asText("")
            );
        } catch (IOException ex) {
            return null;
        }
    }

    private String resolveMaxApiError(String responseBody, String fallbackError) {
        if (!StringUtils.hasText(responseBody)) {
            return fallbackError;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            String errorCode = resolveMaxApiErrorCode(responseBody);
            String message = firstNonBlank(
                root.path("message").asText(""),
                root.path("error").asText(""),
                root.path("description").asText("")
            );
            if (StringUtils.hasText(message) && StringUtils.hasText(errorCode)) {
                return "MAX: " + errorCode + " - " + message;
            }
            if (StringUtils.hasText(message)) {
                return "MAX: " + message;
            }
            if (StringUtils.hasText(errorCode)) {
                return "MAX: " + errorCode;
            }
        } catch (IOException ignored) {
            // fallback below
        }
        return fallbackError;
    }

    static String resolveMessageType(String contentType, String filename) {
        String lower = contentType != null ? contentType.toLowerCase(Locale.ROOT) : "";
        if (lower.startsWith("audio/")) return "audio";
        if (lower.startsWith("video/")) return "video";
        if (lower.startsWith("image/")) {
            if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".gif")) {
                return "animation";
            }
            return "image";
        }
        if (filename != null && filename.toLowerCase(Locale.ROOT).endsWith(".gif")) {
            return "animation";
        }
        return "document";
    }

    private static String resolveTelegramField(String method) {
        return switch (method) {
            case "sendAudio" -> "audio";
            case "sendVideo" -> "video";
            case "sendAnimation" -> "animation";
            case "sendPhoto" -> "photo";
            default -> "document";
        };
    }

    private static String sanitizeMultipartFilename(String originalFilename, String contentType) {
        String cleaned = StringUtils.cleanPath(StringUtils.hasText(originalFilename) ? originalFilename : "file");
        String sanitized = cleaned
            .replace("\\", "_")
            .replace("/", "_")
            .replace("\"", "_")
            .replace("\r", "_")
            .replace("\n", "_")
            .replaceAll("[^A-Za-z0-9._-]", "_")
            .replaceAll("_+", "_");
        if (StringUtils.hasText(sanitized) && !sanitized.startsWith(".")) {
            return sanitized;
        }
        return "file" + defaultMultipartExtension(contentType, originalFilename);
    }

    private static String defaultMultipartExtension(String contentType, String originalFilename) {
        String filename = StringUtils.hasText(originalFilename) ? originalFilename.trim() : "";
        int dotIndex = filename.lastIndexOf('.');
        if (dotIndex >= 0 && dotIndex < filename.length() - 1) {
            String extension = filename.substring(dotIndex).replaceAll("[^A-Za-z0-9.]", "");
            if (StringUtils.hasText(extension) && extension.startsWith(".")) {
                return extension;
            }
        }
        return switch (resolveMessageType(contentType, originalFilename)) {
            case "audio" -> ".mp3";
            case "video" -> ".mp4";
            case "animation" -> ".gif";
            case "image" -> ".png";
            default -> ".bin";
        };
    }

    private DialogReplyTransportResult resolveTelegramTransportResult(HttpResponse<String> response, String fallbackError, Long durationMs) {
        return resolveProviderTransportResult("telegram", response, fallbackError, durationMs);
    }

    private DialogReplyTransportResult resolveVkTransportResult(HttpResponse<String> response, Long durationMs) {
        return resolveProviderTransportResult("vk", response, "Не удалось отправить сообщение в VK.", durationMs);
    }

    private DialogReplyTransportResult resolveMaxTransportResult(HttpResponse<String> response, String fallbackError, Long durationMs) {
        return resolveProviderTransportResult("max", response, fallbackError, durationMs);
    }

    private DialogReplyTransportResult resolveProviderTransportResult(String platform, HttpResponse<String> response, String fallbackError, Long durationMs) {
        String body = response != null ? response.body() : null;
        Integer status = response != null ? response.statusCode() : null;
        if (status != null && status / 100 == 2 && MessagingErrorParser.confirmedSuccess(platform, body)) {
            Long id = "telegram".equals(platform) ? extractTelegramMessageId(body) : "vk".equals(platform) ? extractVkMessageId(body) : null;
            return DialogReplyTransportResult.success(id, durationMs);
        }
        var failure = MessagingErrorParser.parse(platform, status, null, fallbackError, body);
        long retrySeconds=MessagingErrorParser.retryAfterSeconds(body);
        if(retrySeconds<=0 && response!=null && response.headers()!=null) {
            String header=response.headers().firstValue("Retry-After").orElse("");
            if(header.matches("[1-9][0-9]{0,8}")) retrySeconds=Long.parseLong(header);
        }
        String message = failure.message();
        if ("rate_limited".equals(failure.classification()) && !message.contains(" сек.")
                && response != null && response.headers() != null) {
            String retry = response.headers().firstValue("Retry-After").orElse("");
            if (retry.matches("[1-9][0-9]{0,8}")) message += " Повтор возможен через " + retry + " сек.";
        }
        return new DialogReplyTransportResult(message,null,failure.classification(),failure.severity(),failure.retryState(),
            status,failure.code(),failure.description(),failure.description(),durationMs,retrySeconds>0?retrySeconds:null);
    }


    private boolean isTelegramApiFailure(String responseBody) {
        if (!StringUtils.hasText(responseBody)) {
            return false;
        }
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            return root.has("ok") && !root.path("ok").asBoolean(true);
        } catch (IOException ignored) {
            return false;
        }
    }


    private String validateTelegramMedia(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            return "Файл не выбран.";
        }
        return null;
    }

    private String normalizeCaption(String caption) {
        if (!StringUtils.hasText(caption)) {
            return null;
        }
        return caption.trim();
    }

    private String resolveOriginalFilename(MultipartFile file, String originalName) {
        String preferred = StringUtils.hasText(originalName) ? originalName : (file != null ? file.getOriginalFilename() : null);
        return StringUtils.hasText(preferred) ? preferred.trim() : "file.bin";
    }

    private long safeSize(MultipartFile file) {
        return file != null ? Math.max(file.getSize(), 0L) : 0L;
    }

    private String normalizeContentType(String contentType) {
        return StringUtils.hasText(contentType) ? contentType.trim() : "application/octet-stream";
    }

    private Path createMultipartTempFile(List<MultipartField> fields,
                                         String fileFieldName,
                                         MultipartFile file,
                                         String filename,
                                         String contentType) throws IOException {
        Path tempFile = Files.createTempFile("panel-multipart-", ".tmp");
        boolean success = false;
        try (OutputStream output = Files.newOutputStream(tempFile)) {
            for (MultipartField field : fields) {
                if (field != null && StringUtils.hasText(field.value())) {
                    writeMultipartField(output, field.name(), field.value());
                }
            }
            writeMultipartFilePart(output, fileFieldName, filename, contentType, file);
            writeMultipartFinish(output);
            success = true;
            return tempFile;
        } finally {
            if (!success) {
                deleteTempFileQuietly(tempFile);
            }
        }
    }

    private void writeMultipartField(OutputStream output, String name, String value) throws IOException {
        String part = "--" + MULTIPART_BOUNDARY + "\r\n"
            + "Content-Disposition: form-data; name=\"" + name + "\"\r\n\r\n"
            + value + "\r\n";
        output.write(part.getBytes(StandardCharsets.UTF_8));
    }

    private void writeMultipartFilePart(OutputStream output,
                                        String fieldName,
                                        String filename,
                                        String contentType,
                                        MultipartFile file) throws IOException {
        String header = "--" + MULTIPART_BOUNDARY + "\r\n"
            + "Content-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + filename + "\"\r\n"
            + "Content-Type: " + contentType + "\r\n\r\n";
        output.write(header.getBytes(StandardCharsets.UTF_8));
        try (InputStream input = file.getInputStream()) {
            input.transferTo(output);
        }
        output.write("\r\n".getBytes(StandardCharsets.UTF_8));
    }

    private void writeMultipartFinish(OutputStream output) throws IOException {
        String end = "--" + MULTIPART_BOUNDARY + "--\r\n";
        output.write(end.getBytes(StandardCharsets.UTF_8));
    }

    private void deleteTempFileQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.debug("Unable to delete temp multipart file {}: {}", path, ex.getMessage());
        }
    }

    private void logTelegramMediaException(String method,
                                           Long userId,
                                           String originalName,
                                           String sanitizedFilename,
                                           String contentType,
                                           long fileSize,
                                           Exception ex) {
        log.warn(
            "Telegram media send failed: method={}, userId={}, originalName={}, sanitizedFilename={}, contentType={}, size={}, errorClass={}, error={}",
            method,
            userId,
            originalName,
            sanitizedFilename,
            contentType,
            fileSize,
            ex.getClass().getSimpleName(),
            MessagingErrorParser.safe(ex.getMessage())
        );
    }

    private void logTelegramMediaApiError(String method,
                                          int statusCode,
                                          Long userId,
                                          String originalName,
                                          String sanitizedFilename,
                                          String contentType,
                                          long fileSize,
                                          String responseBody) {
        log.warn(
            "Telegram media API returned error: method={}, status={}, userId={}, originalName={}, sanitizedFilename={}, contentType={}, size={}, body={}",
            method,
            statusCode,
            userId,
            originalName,
            sanitizedFilename,
            contentType,
            fileSize,
            MessagingErrorParser.safe(responseBody)
        );
    }

    private DialogReplyTransportResult failureForException(String error,
                                                           String classification,
                                                           String severityLevel,
                                                           String retryState,
                                                           Exception ex,
                                                           Long durationMs) {
        String providerMessage = ex != null ? MessagingErrorParser.safe(ex.getMessage()) : null;
        error = error.replace("Проверьте сеть и повторите попытку.", "Проверьте соединение.")
            + " Результат операции не подтвержден. Проверьте историю диалога перед повтором.";
        return DialogReplyTransportResult.failure(
            error,
            classification,
            severityLevel,
            retryState,
            null,
            null,
            providerMessage,
            providerMessage,
            durationMs
        );
    }



    private Long elapsedMillis(long startedAtNs) {
        return Math.max(0L, (System.nanoTime() - startedAtNs) / 1_000_000L);
    }

    public record DialogReplyTransportResult(String error,
                                             Long telegramMessageId,
                                             String classification,
                                             String severityLevel,
                                             String retryState,
                                             Integer httpStatus,
                                             String providerErrorCode,
                                             String providerMessage,
                                             String responseExcerpt,
                                             Long durationMs,
                                             Long retryAfterSeconds) {

        public DialogReplyTransportResult(String error,Long telegramMessageId,String classification,String severityLevel,
                String retryState,Integer httpStatus,String providerErrorCode,String providerMessage,String responseExcerpt,Long durationMs) {
            this(error,telegramMessageId,classification,severityLevel,retryState,httpStatus,providerErrorCode,providerMessage,responseExcerpt,durationMs,null);
        }

        public DialogReplyTransportResult(String error, Long telegramMessageId) {
            this(
                error,
                telegramMessageId,
                error == null ? "success" : "unknown_error",
                error == null ? "ok" : "critical",
                error == null ? "none" : "transient",
                null,
                null,
                null,
                null,
                null
            );
        }

        public boolean success() {
            return error == null;
        }

        public static DialogReplyTransportResult success(Long telegramMessageId, Long durationMs) {
            return new DialogReplyTransportResult(
                null,
                telegramMessageId,
                "success",
                "ok",
                "none",
                null,
                null,
                null,
                null,
                durationMs
            );
        }

        public static DialogReplyTransportResult failure(String error,
                                                         String classification,
                                                         String severityLevel,
                                                         String retryState,
                                                         Integer httpStatus,
                                                         String providerErrorCode,
                                                         String providerMessage,
                                                         String responseExcerpt,
                                                         Long durationMs) {
            return new DialogReplyTransportResult(
                error,
                null,
                classification,
                severityLevel,
                retryState,
                httpStatus,
                providerErrorCode,
                providerMessage,
                responseExcerpt,
                durationMs
            );
        }
    }

    private record MultipartField(String name, String value) {
    }
}
