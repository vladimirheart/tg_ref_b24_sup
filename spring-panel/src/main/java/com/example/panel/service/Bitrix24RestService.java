package com.example.panel.service;

import org.springframework.security.core.Authentication;

import com.example.panel.service.EmployeeDiscountAutomationCredentialService.Bitrix24Credentials;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class Bitrix24RestService {

    private final EmployeeDiscountAutomationCredentialService credentialService;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public Bitrix24RestService(EmployeeDiscountAutomationCredentialService credentialService,
                               ObjectMapper objectMapper) {
        this.credentialService = credentialService;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    public List<Map<String, Object>> listWorkgroups(Authentication authentication, String query, int limit) {
        int effectiveLimit = Math.max(1, Math.min(limit, 200));
        String normalizedQuery = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        List<Map<String, Object>> items = new ArrayList<>();
        int start = 0;
        int pageCount = 0;

        while (items.size() < effectiveLimit) {
            if (++pageCount > 1000) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Bitrix24 group pagination exceeded the safety limit.");
            }
            Map<String, String> params = new LinkedHashMap<>();
            if (StringUtils.hasText(normalizedQuery)) {
                params.put("FILTER[%NAME]", query.trim());
            }
            params.put("start", String.valueOf(start));

            JsonNode root = call(authentication, "sonet_group.get", params);
            List<JsonNode> groups = collectRows(root);
            for (JsonNode group : groups) {
                String id = pickText(group, "ID", "id");
                String name = pickText(group, "NAME", "name", "TITLE", "title");
                if (!StringUtils.hasText(id) || !StringUtils.hasText(name)) {
                    continue;
                }
                if (StringUtils.hasText(normalizedQuery) && !name.toLowerCase(Locale.ROOT).contains(normalizedQuery)) {
                    continue;
                }
                items.add(Map.of("id", id, "name", name));
                if (items.size() >= effectiveLimit) {
                    break;
                }
            }

            Integer next = readNextOffset(root);
            if (next == null || next <= start) {
                break;
            }
            start = next;
        }
        return items;
    }

    public List<Map<String, Object>> listTasksForGroup(Authentication authentication, Long groupId) {
        if (groupId == null || groupId <= 0) {
            return List.of();
        }
        List<Map<String, Object>> items = new ArrayList<>();
        int start = 0;
        int pageCount = 0;

        while (true) {
            if (++pageCount > 1000) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Bitrix24 task pagination exceeded the safety limit.");
            }
            Map<String, String> params = new LinkedHashMap<>();
            params.put("filter[GROUP_ID]", String.valueOf(groupId));
            params.put("start", String.valueOf(start));

            JsonNode root = call(authentication, "tasks.task.list", params);
            List<JsonNode> tasks = collectRows(root);
            for (JsonNode task : tasks) {
                String id = pickText(task, "id", "ID");
                if (!StringUtils.hasText(id)) {
                    continue;
                }
                Map<String, Object> details = getTaskDetails(authentication, id);
                if (!details.isEmpty()) {
                    items.add(details);
                }
            }

            Integer next = readNextOffset(root);
            if (next == null || next <= start) {
                break;
            }
            start = next;
        }
        return items;
    }

    public Map<String, Object> getTaskDetails(Authentication authentication, String taskId) {
        if (!StringUtils.hasText(taskId)) {
            return Map.of();
        }
        JsonNode root = call(authentication, "tasks.task.get", Map.of("taskId", taskId));
        JsonNode result = root.path("result");
        JsonNode task = result.has("task") ? result.path("task") : result;
        if (task == null || task.isMissingNode() || task.isNull()) {
            return Map.of();
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", pickText(task, "id", "ID"));
        payload.put("title", pickText(task, "title", "TITLE"));
        payload.put("description", firstNonBlank(
            pickText(task, "description", "DESCRIPTION"),
            pickText(task, "descriptionInBbcode", "DESCRIPTION_IN_BBCODE")
        ));
        payload.put("status", firstNonBlank(
            pickText(task, "realStatus", "REAL_STATUS"),
            pickText(task, "status", "STATUS")
        ));
        payload.put("closed_date", firstNonBlank(
            pickText(task, "closedDate", "CLOSED_DATE"),
            pickText(task, "closed_date")
        ));
        return payload;
    }

    public List<Map<String, Object>> listChecklistItems(Authentication authentication, String taskId) {
        if (!StringUtils.hasText(taskId)) {
            return List.of();
        }
        JsonNode root = call(authentication, "task.checklistitem.getlist", Map.of("TASKID", taskId));
        List<JsonNode> rows = collectRows(root);
        List<Map<String, Object>> items = new ArrayList<>();
        for (JsonNode row : rows) {
            String id = pickText(row, "ID", "id");
            String title = pickText(row, "TITLE", "title", "TEXT", "text");
            boolean complete = parseBoolean(pickText(row, "IS_COMPLETE", "isComplete", "COMPLETE"));
            if (!StringUtils.hasText(id)) {
                continue;
            }
            items.add(Map.of(
                "id", id,
                "title", title,
                "is_complete", complete
            ));
        }
        return items;
    }

    public void completeChecklistItem(Authentication authentication, String taskId, String itemId) {
        if (!StringUtils.hasText(taskId) || !StringUtils.hasText(itemId)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "taskId and itemId are required");
        }
        Map<String, String> positionalParams = new LinkedHashMap<>();
        positionalParams.put("0", taskId);
        positionalParams.put("1", itemId);
        JsonNode root = call(authentication, "task.checklistitem.complete", positionalParams);
        if (!root.path("result").asBoolean(false)) {
            throw new ResponseStatusException(
                HttpStatus.BAD_GATEWAY,
                "Bitrix24 did not confirm checklist completion for task " + taskId + ", item " + itemId + "."
            );
        }
    }

    public Map<String, Object> loadConnectionStatus(Authentication authentication) {
        Bitrix24Credentials config = credentialService.loadForUser(authentication).bitrix24();
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("configured", StringUtils.hasText(config.webhookUrl()));
        status.put("portal_url", config.portalUrl());
        status.put("webhook_saved", StringUtils.hasText(config.webhookUrl()));
        if (!StringUtils.hasText(config.webhookUrl())) {
            status.put("reachable", false);
            status.put("message", "Webhook URL не задан в личном конфиге пользователя панели.");
            return status;
        }
        try {
            call(authentication, "server.time", Map.of());
            status.put("reachable", true);
            status.put("message", "Bitrix24 webhook отвечает.");
        } catch (Exception ex) {
            status.put("reachable", false);
            status.put("message", ex.getMessage());
        }
        return status;
    }

    private JsonNode call(Authentication authentication, String method, Map<String, String> params) {
        Bitrix24Credentials config = credentialService.loadForUser(authentication).bitrix24();
        if (!StringUtils.hasText(config.webhookUrl())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Не задан Bitrix24 webhook URL в личном конфиге пользователя панели.");
        }
        String url = normalizeWebhookUrl(config.webhookUrl(), method);
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(encodeForm(params)))
            .build();
        try {
            com.example.panel.service.RuntimeLeaseGuard.check();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            JsonNode root = readJson(response.body());
            if (response.statusCode() >= 400) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, extractBitrixError(root, "Bitrix24 returned HTTP " + response.statusCode()));
            }
            if (root.has("error_description") || root.has("error")) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, extractBitrixError(root, "Bitrix24 API error"));
            }
            return root;
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Не удалось прочитать ответ Bitrix24: " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Запрос в Bitrix24 был прерван.", ex);
        }
    }

    private JsonNode readJson(String body) throws IOException {
        if (!StringUtils.hasText(body)) {
            return objectMapper.createObjectNode();
        }
        return objectMapper.readTree(body);
    }

    private String normalizeWebhookUrl(String rawUrl, String method) {
        String base = rawUrl.trim();
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        return base + method + ".json";
    }

    private String encodeForm(Map<String, String> params) {
        if (params == null || params.isEmpty()) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String value = entry.getValue() != null ? entry.getValue() : "";
            parts.add(encode(entry.getKey()) + "=" + encode(value));
        }
        return String.join("&", parts);
    }

    private String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private List<JsonNode> collectRows(JsonNode root) {
        List<JsonNode> rows = new ArrayList<>();
        JsonNode result = root.path("result");
        if (result.isArray()) {
            result.forEach(rows::add);
            return rows;
        }
        if (result.has("tasks") && result.path("tasks").isArray()) {
            result.path("tasks").forEach(rows::add);
            return rows;
        }
        if (result.has("items") && result.path("items").isArray()) {
            result.path("items").forEach(rows::add);
            return rows;
        }
        if (result.has("groups") && result.path("groups").isArray()) {
            result.path("groups").forEach(rows::add);
            return rows;
        }
        if (result.isObject()) {
            result.elements().forEachRemaining(node -> {
                if (node.isArray()) {
                    node.forEach(rows::add);
                }
            });
        }
        return rows;
    }

    private Integer readNextOffset(JsonNode root) {
        if (root == null || root.isMissingNode() || root.isNull()) {
            return null;
        }
        JsonNode next = root.path("next");
        if (next.isIntegralNumber()) {
            return next.intValue();
        }
        String raw = next.asText("");
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private String extractBitrixError(JsonNode root, String fallback) {
        String description = pickText(root, "error_description", "errorDescription");
        if (StringUtils.hasText(description)) {
            return description;
        }
        String error = pickText(root, "error");
        if (StringUtils.hasText(error)) {
            return error;
        }
        return fallback;
    }

    private boolean parseBoolean(String raw) {
        if (!StringUtils.hasText(raw)) {
            return false;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        return "1".equals(normalized) || "true".equals(normalized) || "y".equals(normalized) || "yes".equals(normalized);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return "";
    }

    private String pickText(JsonNode node, String... fields) {
        if (node == null || fields == null) {
            return "";
        }
        for (String field : fields) {
            if (node.has(field) && !node.path(field).isNull()) {
                String value = node.path(field).asText("");
                if (StringUtils.hasText(value)) {
                    return value.trim();
                }
            }
        }
        return "";
    }
}
