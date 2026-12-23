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

/** Only explicitly selected knowledge catalogs and their child pages belong to the import scope. */
@Service
public class NotionCatalogService {
    private static final Pattern ID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}|[0-9a-fA-F]{32}");
    private final NotionApiClient api;
    public NotionCatalogService(NotionApiClient api) { this.api = api; }

    public List<JsonNode> discover(String token, String roots) {
        Map<String, JsonNode> pages = new LinkedHashMap<>();
        ArrayDeque<JsonNode> queue = new ArrayDeque<>();
        List<String> rootIds = rootIds(roots);
        if (rootIds.isEmpty()) throw new IllegalStateException("Укажите хотя бы один каталог статей Notion, а не адрес рабочего пространства.");
        // Validate every root before enumeration. A workspace ID must fail without a workspace-wide crawl.
        for (String id : rootIds) {
            JsonNode root = resolveRoot(token, id);
            queue.add(root);
            // A selected source identifies its catalog, including sibling sources absent from the index.
            if ("data_source".equals(root.path("object").asText())) {
                String databaseId = root.path("parent").path("database_id").asText("");
                if (!databaseId.isBlank()) queue.add(reference("database", databaseId, root));
            }
        }
        Set<String> visited = new LinkedHashSet<>();
        while (!queue.isEmpty()) {
            JsonNode item = queue.removeFirst();
            String id = item.path("id").asText();
            String type = item.path("object").asText();
            if (id.isBlank() || item.path("in_trash").asBoolean() || item.path("archived").asBoolean()
                    || !visited.add(type + ":" + id)) continue;
            if ("database".equals(type)) {
                JsonNode database = item.has("data_sources") ? item : api.get(token, "/databases/" + id);
                for (JsonNode source : database.path("data_sources"))
                    queue.add(api.get(token, "/data_sources/" + source.path("id").asText()));
            } else if ("data_source".equals(type)) {
                api.list(token, "/data_sources/" + id + "/query", Map.of()).path("results").forEach(queue::add);
            } else if ("page".equals(type)) {
                pages.putIfAbsent(id, item);
                traverseBlocks(token, id, queue);
            }
        }
        return new ArrayList<>(pages.values());
    }

    private void traverseBlocks(String token, String pageId, ArrayDeque<JsonNode> queue) {
        ArrayDeque<BlockWalk> blocks = new ArrayDeque<>();
        Set<BlockWalk> visited = new LinkedHashSet<>();
        blocks.add(new BlockWalk(pageId, true));
        String currentId = pageId;
        try {
        while (!blocks.isEmpty()) {
            BlockWalk walk = blocks.removeFirst();
            if (!visited.add(walk)) continue;
            currentId = walk.id();
            for (JsonNode block : api.list(token, "/blocks/" + walk.id() + "/children", null).path("results")) {
                String blockId = block.path("id").asText();
                switch (block.path("type").asText()) {
                    case "child_page" -> {
                        if (walk.discoverPages()) {
                            currentId = blockId;
                            queue.add(api.get(token, "/pages/" + blockId));
                        }
                    }
                    // Embedded databases can be tasks or service records; article catalogs must be selected explicitly.
                    // Unsupported blocks cannot be enumerated through the block API, even with has_children=true.
                    case "child_database", "unsupported" -> { }
                    default -> {
                        boolean copy = isSyncedCopy(block);
                        if (copy || block.path("has_children").asBoolean()) {
                            // Synchronized content belongs to this article, but its source page is not a selected catalog.
                            blocks.add(new BlockWalk(childContentId(block), walk.discoverPages() && !copy));
                        }
                    }
                }
            }
        }
        } catch (NotionApiClient.ApiException ex) {
            throw new IllegalStateException("Не удалось прочитать объект Notion " + currentId
                    + " в статье " + pageId + ": " + ex.getMessage(), ex);
        }
    }

    private record BlockWalk(String id, boolean discoverPages) { }

    static boolean isSyncedCopy(JsonNode block) {
        return "synced_block".equals(block.path("type").asText())
                && block.path("synced_block").hasNonNull("synced_from");
    }

    static String childContentId(JsonNode block) {
        if (!isSyncedCopy(block)) return block.path("id").asText();
        String original = block.path("synced_block").path("synced_from").path("block_id").asText("");
        if (original.isBlank()) throw new IllegalStateException("Notion не указал оригинал синхронизированного блока " + block.path("id").asText() + ".");
        return original;
    }

    private JsonNode resolveRoot(String token, String id) {
        for (String kind : List.of("pages", "databases", "data_sources")) {
            try { return api.get(token, "/" + kind + "/" + id); }
            catch (NotionApiClient.ApiException ex) { if (ex.status() != 404 && ex.status() != 400) throw ex; }
        }
        throw new IllegalStateException("Корневой каталог Notion " + id + " недоступен. Укажите страницу или базу статей, а не ID рабочего пространства, и добавьте к ней интеграцию.");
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
            } else if (!path.isBlank()) {
                throw new IllegalStateException("Укажите URL или UUID корневой страницы/базы, по одному на строку.");
            }
        }
        return List.copyOf(ids);
    }
}
