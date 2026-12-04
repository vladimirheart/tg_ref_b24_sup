package com.example.panel.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Search discovers seeds; source queries and block traversal enumerate their full catalog trees. */
@Service
public class NotionCatalogService {
    private static final Pattern ID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}|[0-9a-fA-F]{32}");
    private final NotionApiClient api;
    public NotionCatalogService(NotionApiClient api) { this.api = api; }

    public List<JsonNode> discover(String token, String roots) {
        Map<String, JsonNode> pages = new LinkedHashMap<>();
        ArrayDeque<JsonNode> queue = new ArrayDeque<>();
        // No title query: every indexed page and data source is a seed, including other authors' catalogs.
        api.list(token, "/search", Map.of()).path("results").forEach(queue::add);
        for (String id : rootIds(roots)) queue.add(resolveRoot(token, id));
        Set<String> visited = new LinkedHashSet<>();
        while (!queue.isEmpty()) {
            JsonNode item = queue.removeFirst();
            String id = item.path("id").asText();
            String type = item.path("object").asText();
            if (id.isBlank() || item.path("in_trash").asBoolean() || item.path("archived").asBoolean()
                    || !visited.add(type + ":" + id)) continue;
            if ("database".equals(type)) {
                JsonNode database = api.get(token, "/databases/" + id);
                for (JsonNode source : database.path("data_sources"))
                    queue.add(api.get(token, "/data_sources/" + source.path("id").asText()));
            } else if ("data_source".equals(type)) {
                JsonNode source = item.has("parent") ? item : api.get(token, "/data_sources/" + id);
                String databaseId = source.path("parent").path("database_id").asText("");
                if (!databaseId.isBlank()) queue.add(reference("database", databaseId, source));
                api.list(token, "/data_sources/" + id + "/query", Map.of()).path("results").forEach(queue::add);
            } else if ("page".equals(type)) {
                pages.putIfAbsent(id, item);
                // Parent databases can expose sibling sources absent from the search index.
                JsonNode parent = item.path("parent");
                String databaseId = parent.path("database_id").asText("");
                if (!databaseId.isBlank()) queue.add(reference("database", databaseId, item));
                else if (parent.hasNonNull("data_source_id")) queue.add(reference("data_source", parent.path("data_source_id").asText(), item));
                traverseBlocks(token, id, queue);
            }
        }
        return new ArrayList<>(pages.values());
    }

    private void traverseBlocks(String token, String pageId, ArrayDeque<JsonNode> queue) {
        ArrayDeque<String> blocks = new ArrayDeque<>();
        Set<String> visited = new LinkedHashSet<>();
        blocks.add(pageId);
        while (!blocks.isEmpty()) {
            String id = blocks.removeFirst();
            if (!visited.add(id)) continue;
            for (JsonNode block : api.list(token, "/blocks/" + id + "/children", null).path("results")) {
                String blockId = block.path("id").asText();
                switch (block.path("type").asText()) {
                    case "child_page" -> queue.add(api.get(token, "/pages/" + blockId));
                    case "child_database" -> queue.add(reference("database", blockId, block));
                    default -> { if (block.path("has_children").asBoolean()) blocks.add(blockId); }
                }
            }
        }
    }

    private JsonNode resolveRoot(String token, String id) {
        for (String kind : List.of("pages", "databases", "data_sources")) {
            try { return api.get(token, "/" + kind + "/" + id); }
            catch (NotionApiClient.ApiException ex) { if (ex.status() != 404 && ex.status() != 400) throw ex; }
        }
        throw new IllegalStateException("Корневой каталог Notion недоступен. Добавьте интеграцию к исходной странице или базе.");
    }

    private JsonNode reference(String type, String id, JsonNode template) {
        var ref = ((com.fasterxml.jackson.databind.node.ObjectNode) template).objectNode();
        return ref.put("object", type).put("id", id);
    }

    static List<String> rootIds(String roots) {
        Set<String> ids = new LinkedHashSet<>();
        if (roots != null) for (String line : roots.split("[\\r\\n,;]+")) {
            String path = line.trim();
            if (path.contains("://")) {
                try { path = java.net.URI.create(path).getPath(); }
                catch (IllegalArgumentException ex) { throw new IllegalStateException("Некорректная ссылка каталога Notion."); }
            }
            var matcher = ID.matcher(path);
            if (matcher.find()) {
                String raw = matcher.group().replace("-", "").toLowerCase(java.util.Locale.ROOT);
                ids.add(raw.substring(0,8)+"-"+raw.substring(8,12)+"-"+raw.substring(12,16)+"-"+raw.substring(16,20)+"-"+raw.substring(20));
            } else if (!path.isBlank() && !line.trim().matches("https://(?:www\\.)?notion\\.so/[^/?#]*")) {
                throw new IllegalStateException("Укажите URL или UUID корневой страницы/базы, по одному на строку.");
            }
        }
        return List.copyOf(ids);
    }
}
