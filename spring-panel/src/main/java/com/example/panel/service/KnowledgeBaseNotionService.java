package com.example.panel.service;

import com.example.panel.entity.KnowledgeArticle;
import com.example.panel.entity.KnowledgeArticleFile;
import com.example.panel.model.knowledge.KnowledgeBaseNotionConfigForm;
import com.example.panel.model.knowledge.KnowledgeNotionImportPreview;
import com.example.panel.model.knowledge.KnowledgeNotionImportPreviewItem;
import com.example.panel.model.knowledge.KnowledgeNotionSyncStatus;
import com.example.panel.repository.KnowledgeArticleFileRepository;
import com.example.panel.repository.KnowledgeArticleRepository;
import com.example.panel.storage.AttachmentService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
@Transactional
public class KnowledgeBaseNotionService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeBaseNotionService.class);

    private static final String SETTINGS_KEY = "knowledge_base_config";
    private static final String NOTION_VERSION = "2026-03-11";
    private static final String NOTION_SOURCE = "notion";
    private static final Pattern DOWNLOAD_URL_PATTERN = Pattern.compile("https?://[^\\s)\\]>\"']+");
    private static final Pattern UUID_PATTERN = Pattern.compile(
        "([0-9a-fA-F]{32}|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12})");
    private static final Set<String> DOWNLOADABLE_EXTENSIONS = Set.of(
        "7z", "avif", "bmp", "bz2", "csv", "doc", "docm", "docx", "epub", "gif", "gz", "jpeg", "jpg",
        "json", "log", "md", "odp", "ods", "odt", "pdf", "png", "ppt", "pptm", "pptx", "rar", "rtf",
        "svg", "tar", "tgz", "txt", "webp", "xls", "xlsb", "xlsm", "xlsx", "xml", "yaml", "yml", "zip"
    );
    private static final List<String> DEFAULT_AUTHORS = List.of(
        "Синицын Владимир",
        "Лемешкин Андрей",
        "Egor",
        "Канделаки Данил",
        "Шумкова Дарья"
    );

    private final SharedConfigService sharedConfigService;
    private final KnowledgeArticleRepository knowledgeArticleRepository;
    private final KnowledgeArticleFileRepository knowledgeArticleFileRepository;
    private final AttachmentService attachmentService;
    private final ObjectMapper objectMapper;
    private final NotionAttachmentDownloader attachmentDownloader;
    private final NotionTokenService tokenService;
    private final NotionCatalogService catalogService;
    private final NotionApiClient notionApi;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;
    private final AtomicReference<KnowledgeNotionSyncStatus> syncStatus = new AtomicReference<>(KnowledgeNotionSyncStatus.idle());

    public KnowledgeBaseNotionService(SharedConfigService sharedConfigService,
                                      KnowledgeArticleRepository knowledgeArticleRepository,
                                      KnowledgeArticleFileRepository knowledgeArticleFileRepository,
                                      AttachmentService attachmentService,
                                      ObjectMapper objectMapper,
                                      NotionTokenService tokenService,
                                      NotionCatalogService catalogService,
                                      NotionApiClient notionApi,
                                      org.springframework.jdbc.core.JdbcTemplate jdbc,
                                      NotionAttachmentDownloader attachmentDownloader) {
        this.sharedConfigService = sharedConfigService;
        this.knowledgeArticleRepository = knowledgeArticleRepository;
        this.knowledgeArticleFileRepository = knowledgeArticleFileRepository;
        this.attachmentService = attachmentService;
        this.objectMapper = objectMapper;
        this.tokenService = tokenService;
        this.catalogService = catalogService;
        this.notionApi = notionApi;
        this.jdbc = jdbc;
        this.attachmentDownloader = attachmentDownloader;
    }

    @Transactional(readOnly = true)
    public KnowledgeBaseNotionConfigForm buildForm() {
        NotionConfig config = loadConfig(false);
        KnowledgeBaseNotionConfigForm form = new KnowledgeBaseNotionConfigForm();
        form.setEnabled(config.enabled());
        form.setClearSavedToken(false);
        form.setSourceUrl(config.sourceUrl());
        form.setAuthors(String.join("\n", config.authors()));
        form.setTitleProperty(config.titleProperty());
        form.setAuthorProperty(config.authorProperty());
        form.setSummaryProperty(config.summaryProperty());
        form.setDepartmentProperty(config.departmentProperty());
        form.setArticleTypeProperty(config.articleTypeProperty());
        form.setDirectionProperty(config.directionProperty());
        form.setDirectionSubtypeProperty(config.directionSubtypeProperty());
        form.setStatusProperty(config.statusProperty());
        form.setSectionId(config.sectionId());
        return form;
    }

    @Transactional(readOnly = true)
    public boolean hasSavedToken() {
        return tokenService.hasStoredToken();
    }

    public boolean isTokenExternallyManaged() { return tokenService.externallyManaged(); }

    public void saveConfig(KnowledgeBaseNotionConfigForm form) {
        NotionConfig current = loadConfig(false);
        NotionConfig merged = mergeConfig(current, form);
        if (merged.enabled() || StringUtils.hasText(merged.sourceUrl())) validateSourceReferenceFormat(merged.sourceUrl());
        if (normalizeAuthors(form.getAuthors()).isEmpty()) throw new IllegalStateException("Укажите хотя бы одного автора для импорта.");
        requireImportSection(merged.sectionId());
        Map<String, Object> settings = new LinkedHashMap<>(sharedConfigService.loadSettings());
        settings.put(SETTINGS_KEY, toSettingsMap(merged));
        tokenService.update(form.getToken(), form.isClearSavedToken());
        sharedConfigService.saveSettings(settings);
    }

    @Transactional(readOnly = true)
    public ConnectionCheckResult testConnection() {
        NotionConfig config = loadConfig(true);
        QueryResult result = queryPages(config);
        if (!result.matchedPages().isEmpty()) fetchPageMarkdown(config.token(), result.matchedPages().get(0).path("id").asText());
        return new ConnectionCheckResult(result.mode(), result.matchedPages().size(), result.totalPages(), config.sourceUrl());
    }

    @Transactional(readOnly = true)
    public KnowledgeNotionImportPreview previewImportArticles() {
        NotionConfig config = loadConfig(true);
        QueryResult queryResult = queryPages(config);
        Map<String, String> relationDisplayCache = new HashMap<>();
        return new KnowledgeNotionImportPreview(
            queryResult.mode(),
            queryResult.totalPages(),
            queryResult.matchedPages().size(),
            buildPreviewItems(config, queryResult.matchedPages(), relationDisplayCache)
        );
    }

    @Transactional(readOnly = true)
    public KnowledgeNotionSyncStatus getSyncStatus() {
        return syncStatus.get();
    }

    public ImportResult importArticles() {
        return importArticlesInternal(null, true);
    }

    public ImportResult importArticles(List<String> selectedExternalIds) {
        return importArticlesInternal(selectedExternalIds, false);
    }

    public ImportResult importChangedArticles() {
        return runTrackedSync("manual", this::importChangedArticlesInternal);
    }

    public ImportResult syncLinkedArticlesFromNotion() {
        return runTrackedSync("scheduler", this::syncLinkedArticlesInternal);
    }

    public ImportResult syncAllArticlesFromNotion() {
        return runTrackedSync("scheduler", this::importChangedArticlesInternal);
    }

    public ImportResult syncArticleById(Long articleId) {
        return runTrackedSync("article", () -> syncArticleByIdInternal(articleId));
    }

    private ImportResult syncArticleByIdInternal(Long articleId) {
        if (articleId == null) {
            throw new IllegalStateException("Не передан ID статьи для синхронизации с Notion.");
        }
        KnowledgeArticle article = knowledgeArticleRepository.findById(articleId)
            .orElseThrow(() -> new IllegalStateException("Статья базы знаний не найдена."));
        if (!NOTION_SOURCE.equalsIgnoreCase(trim(article.getExternalSource()))) {
            throw new IllegalStateException("Эта статья не связана с Notion.");
        }
        if (!StringUtils.hasText(article.getExternalId())) {
            throw new IllegalStateException("У статьи нет externalId для повторной загрузки из Notion.");
        }
        NotionConfig config = loadConfig(true);
        Map<String, String> relationDisplayCache = new HashMap<>();
        JsonNode page = retrievePage(config.token(), article.getExternalId());
        ImportedArticle imported = toImportedArticle(config, page, relationDisplayCache);
        if (!StringUtils.hasText(imported.title()) || !StringUtils.hasText(imported.content())) {
            return new ImportResult("page", 1, 1, 1, 0, 0, 1);
        }
        applyImportedArticle(article, imported, config.token(), page);
        return new ImportResult("page", 1, 1, 1, 0, 1, 0);
    }

    private ImportResult importChangedArticlesInternal() {
        NotionConfig config = loadConfig(true);
        QueryResult queryResult = queryPages(config);
        Map<String, KnowledgeArticle> existingByExternalId = loadExistingArticlesByExternalId(queryResult.matchedPages());
        List<JsonNode> changedPages = filterChangedPages(queryResult.matchedPages(), existingByExternalId, true);
        return importPreparedPages(config, queryResult.mode(), queryResult.totalPages(), queryResult.matchedPages().size(), changedPages);
    }

    private ImportResult syncLinkedArticlesInternal() {
        NotionConfig config = loadConfig(true);
        List<KnowledgeArticle> linkedArticles = knowledgeArticleRepository.findAllByExternalSource(NOTION_SOURCE);
        Map<String, String> relationDisplayCache = new HashMap<>();
        int updated = 0;
        int skipped = 0;
        int changed = 0;

        for (KnowledgeArticle linkedArticle : linkedArticles) {
            if (!StringUtils.hasText(linkedArticle.getExternalId())) {
                skipped++;
                continue;
            }
            JsonNode page = retrievePage(config.token(), linkedArticle.getExternalId());
            OffsetDateTime remoteUpdatedAt = parseOffsetDateTime(page.path("last_edited_time").asText(null));
            if (!isRemoteNewer(linkedArticle, remoteUpdatedAt)) {
                skipped++;
                continue;
            }
            changed++;
            ImportedArticle imported = toImportedArticle(config, page, relationDisplayCache);
            if (!StringUtils.hasText(imported.title()) || !StringUtils.hasText(imported.content())) {
                skipped++;
                continue;
            }
            applyImportedArticle(linkedArticle, imported, config.token(), page);
            updated++;
        }

        return new ImportResult("linked_articles", linkedArticles.size(), changed, linkedArticles.size(), 0, updated, skipped);
    }

    private ImportResult importArticlesInternal(List<String> selectedExternalIds, boolean importAllWhenSelectionEmpty) {
        NotionConfig config = loadConfig(true);
        QueryResult queryResult = queryPages(config);
        List<JsonNode> selectedPages = filterSelectedPages(queryResult.matchedPages(), selectedExternalIds, importAllWhenSelectionEmpty);
        return importPreparedPages(config, queryResult.mode(), queryResult.totalPages(), queryResult.matchedPages().size(), selectedPages);
    }

    private ImportResult importPreparedPages(NotionConfig config,
                                             String mode,
                                             int totalPages,
                                             int matchedPages,
                                             List<JsonNode> selectedPages) {
        Map<String, String> relationDisplayCache = new HashMap<>();
        int created = 0;
        int updated = 0;
        int skipped = 0;

        for (JsonNode page : selectedPages) {
            ImportedArticle article = toImportedArticle(config, page, relationDisplayCache);
            if (!StringUtils.hasText(article.title()) || !StringUtils.hasText(article.content())) {
                skipped++;
                continue;
            }
            KnowledgeArticle entity = knowledgeArticleRepository
                .findFirstByExternalSourceAndExternalId(NOTION_SOURCE, article.externalId())
                .orElseGet(KnowledgeArticle::new);
            boolean isNew = entity.getId() == null;
            if (isNew) entity.setSectionId(requireImportSection(config.sectionId()));
            entity = applyImportedArticle(entity, article, config.token(), page);
            if (isNew) {
                created++;
            } else {
                updated++;
            }
        }

        return new ImportResult(
            mode,
            matchedPages,
            selectedPages.size(),
            totalPages,
            created,
            updated,
            skipped
        );
    }

    private KnowledgeArticle applyImportedArticle(KnowledgeArticle entity,
                                                  ImportedArticle article,
                                                  String token,
                                                  JsonNode page) {
        OffsetDateTime now = OffsetDateTime.now();
        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        entity.setUpdatedAt(now);
        entity.setTitle(trim(article.title()));
        entity.setDepartment(trim(article.department()));
        entity.setArticleType(trim(article.articleType()));
        entity.setStatus(resolveLocalStatus(article.status()));
        entity.setAuthor(trim(article.author()));
        entity.setDirection(trim(article.direction()));
        entity.setDirectionSubtype(trim(article.directionSubtype()));
        entity.setSummary(trim(article.summary()));
        entity.setContent(article.content());
        entity.setExternalSource(NOTION_SOURCE);
        entity.setExternalId(article.externalId());
        entity.setExternalUrl(trim(article.externalUrl()));
        entity.setExternalUpdatedAt(article.externalUpdatedAt());
        entity = knowledgeArticleRepository.save(entity);
        syncImportedAttachments(token, entity, page, article.content());
        return entity;
    }

    private NotionConfig loadConfig(boolean requireReady) {
        Map<String, Object> settings = sharedConfigService.loadSettings();
        Object raw = settings.get(SETTINGS_KEY);
        Map<?, ?> configMap = raw instanceof Map<?, ?> map ? map : Map.of();
        List<String> authors = normalizeAuthors(configMap.get("authors"));
        NotionConfig config = new NotionConfig(
            asBoolean(configMap.get("enabled")),
            stringValue(configMap.get("source_url")),
            requireReady ? tokenService.load() : "",
            authors.isEmpty() ? DEFAULT_AUTHORS : authors,
            defaultIfBlank(stringValue(configMap.get("title_property")), "Name"),
            defaultIfBlank(stringValue(configMap.get("author_property")), "Автор"),
            defaultIfBlank(stringValue(configMap.get("summary_property")), "Краткое описание"),
            defaultIfBlank(stringValue(configMap.get("department_property")), "Подразделение"),
            defaultIfBlank(stringValue(configMap.get("article_type_property")), "Тип статьи"),
            defaultIfBlank(stringValue(configMap.get("direction_property")), "Направление"),
            defaultIfBlank(stringValue(configMap.get("direction_subtype_property")), "Поднаправление"),
            defaultIfBlank(stringValue(configMap.get("status_property")), "Статус"),
            parseSectionId(configMap.get("section_id"))
        );
        if (requireReady) {
            validateConfig(config);
        }
        return config;
    }

    private NotionConfig mergeConfig(NotionConfig current, KnowledgeBaseNotionConfigForm form) {
        List<String> authors = normalizeAuthors(form.getAuthors());
        return new NotionConfig(
            form.isEnabled(),
            trim(form.getSourceUrl()),
            resolveMergedToken(current, form),
            authors.isEmpty() ? DEFAULT_AUTHORS : authors,
            defaultIfBlank(trim(form.getTitleProperty()), "Name"),
            defaultIfBlank(trim(form.getAuthorProperty()), "Автор"),
            defaultIfBlank(trim(form.getSummaryProperty()), "Краткое описание"),
            defaultIfBlank(trim(form.getDepartmentProperty()), "Подразделение"),
            defaultIfBlank(trim(form.getArticleTypeProperty()), "Тип статьи"),
            defaultIfBlank(trim(form.getDirectionProperty()), "Направление"),
            defaultIfBlank(trim(form.getDirectionSubtypeProperty()), "Поднаправление"),
            defaultIfBlank(trim(form.getStatusProperty()), "Статус"),
            form.getSectionId()
        );
    }

    private String resolveMergedToken(NotionConfig current, KnowledgeBaseNotionConfigForm form) {
        if (StringUtils.hasText(form.getToken())) {
            return form.getToken().trim();
        }
        if (form.isClearSavedToken()) {
            return "";
        }
        return current.token();
    }

    private Map<String, Object> toSettingsMap(NotionConfig config) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("enabled", config.enabled());
        result.put("source_url", config.sourceUrl());
        result.put("section_id", config.sectionId());
        result.put("authors", config.authors());
        result.put("title_property", config.titleProperty());
        result.put("author_property", config.authorProperty());
        result.put("summary_property", config.summaryProperty());
        result.put("department_property", config.departmentProperty());
        result.put("article_type_property", config.articleTypeProperty());
        result.put("direction_property", config.directionProperty());
        result.put("direction_subtype_property", config.directionSubtypeProperty());
        result.put("status_property", config.statusProperty());
        return result;
    }

    private void validateConfig(NotionConfig config) {
        if (!config.enabled()) {
            throw new IllegalStateException("Интеграция Notion выключена. Сначала включите её и сохраните настройки.");
        }
        if (!StringUtils.hasText(config.token())) {
            throw new IllegalStateException("Не задан integration token Notion.");
        }
        validateSourceReferenceFormat(config.sourceUrl());
        requireImportSection(config.sectionId());
    }

    private Long parseSectionId(Object raw) {
        try { return raw == null ? null : Long.valueOf(raw.toString()); }
        catch (NumberFormatException ex) { throw new IllegalStateException("Некорректный раздел импорта Notion."); }
    }

    private Long requireImportSection(Long configured) {
        List<Long> ids = configured == null
                ? jdbc.queryForList("SELECT id FROM knowledge_sections WHERE code = 'general'", Long.class)
                : jdbc.queryForList("SELECT id FROM knowledge_sections WHERE id = ?", Long.class, configured);
        if (ids.size() != 1) throw new IllegalStateException("Выберите существующий раздел для новых статей Notion.");
        return ids.get(0);
    }

    @Transactional(readOnly = true)
    public Long resolveImportSectionId(Long configured) { return requireImportSection(configured); }

    private QueryResult queryPages(NotionConfig config) {
        List<JsonNode> totalPages = catalogService.discover(config.token(), config.sourceUrl());
        Set<String> authorFilter = normalizeAuthorSet(config.authors());
        Map<String, String> relationDisplayCache = new HashMap<>();
        Map<String, JsonNode> users = new HashMap<>();
        List<JsonNode> matchedPages = new ArrayList<>();
        for (JsonNode page : totalPages) {
            JsonNode author = findProperty(page.path("properties"), config.authorProperty(), null);
            if (author != null) {
                String type = author.path("type").asText();
                if (("people".equals(type) || "relation".equals(type)) && author.hasNonNull("id")
                        && (author.path("has_more").asBoolean() || author.path(type).size() >= 25)) {
                    String propertyId = org.springframework.web.util.UriUtils.encodePathSegment(
                            URLDecoder.decode(author.path("id").asText(), StandardCharsets.UTF_8), StandardCharsets.UTF_8);
                    JsonNode propertyItems = notionApi.list(config.token(), "/pages/" + page.path("id").asText()
                            + "/properties/" + propertyId, null);
                    var expanded = ((com.fasterxml.jackson.databind.node.ObjectNode)author).deepCopy();
                    var values = expanded.putArray(type);
                    propertyItems.path("results").forEach(item -> {
                        JsonNode value = item.path(type);
                        if (value.isArray()) value.forEach(values::add); else if (!value.isMissingNode()) values.add(value);
                    });
                    ((com.fasterxml.jackson.databind.node.ObjectNode)page.path("properties")).set(config.authorProperty(),expanded);
                    author = expanded;
                }
                if ("people".equals(type)) for (JsonNode person : author.path("people")) {
                    String id = person.path("id").asText("");
                    if (!id.isBlank() && !person.hasNonNull("name")) {
                        JsonNode user = users.computeIfAbsent(id, key -> resolveAuthorUser(config.token(), key));
                        ((com.fasterxml.jackson.databind.node.ObjectNode)person).setAll((com.fasterxml.jackson.databind.node.ObjectNode)user);
                    }
                }
            }
            JsonNode parent = page.path("parent");
            boolean databaseRecord = parent.hasNonNull("data_source_id") || parent.hasNonNull("database_id")
                    || Set.of("data_source_id", "database_id").contains(parent.path("type").asText(""));
            if ((author == null || author.isMissingNode() || author.isNull()) && !databaseRecord) {
                JsonNode creator = page.path("created_by");
                String userId = creator.path("id").asText("");
                if (!userId.isBlank() && !creator.hasNonNull("name"))
                    creator = users.computeIfAbsent(userId, id -> resolveAuthorUser(config.token(), id));
                var synthetic = objectMapper.createObjectNode().put("type", "created_by");
                synthetic.set("created_by", creator);
                ((com.fasterxml.jackson.databind.node.ObjectNode) page).withObject("/properties").set(config.authorProperty(), synthetic);
                author = synthetic;
            }
            if (matchesAuthors(author, authorFilter, config.token(), relationDisplayCache)) matchedPages.add(page);
        }
        return new QueryResult("selected_catalogs", totalPages.size(), matchedPages);
    }

    private JsonNode resolveAuthorUser(String token, String userId) {
        try {
            return notionApi.get(token, "/users/" + userId);
        } catch (NotionApiClient.ApiException ex) {
            if (ex.status() != 404) throw ex;
            // An unresolvable identity cannot match the configured author filter.
            log.warn("Пользователь Notion {} недоступен (404); страницы без другого определённого автора исключаются из импорта.", userId);
            return objectMapper.createObjectNode().put("id", userId);
        }
    }



    private JsonNode retrievePage(String token, String pageId) {
        ApiResult result = executeGet(token, NOTION_VERSION, "https://api.notion.com/v1/pages/" + pageId, "page");
        if (!result.success()) {
            throw new IllegalStateException(decorateNotionApiMessage(pageId, result.message()));
        }
        return result.body();
    }

    private ApiResult executeGet(String token, String notionVersion, String url, String mode) {
        try {
            return new ApiResult(true, mode, notionApi.get(token, url.substring("https://api.notion.com/v1".length())), null);
        } catch (NotionApiClient.ApiException ex) {
            return new ApiResult(false, mode, objectMapper.createObjectNode(), ex.getMessage());
        }
    }

    private ImportedArticle toImportedArticle(NotionConfig config, JsonNode page, Map<String, String> relationDisplayCache) {
        JsonNode properties = page.path("properties");
        String title = firstNonBlank(
            extractPropertyText(properties, config.titleProperty(), "title", config.token(), relationDisplayCache),
            extractPropertyText(properties, null, "title", config.token(), relationDisplayCache),
            "Статья без названия"
        );
        String markdown = fetchPageMarkdown(config.token(), page.path("id").asText());
        String summary = firstNonBlank(
            extractPropertyText(properties, config.summaryProperty(), null, config.token(), relationDisplayCache),
            buildSummaryFromMarkdown(markdown)
        );
        return new ImportedArticle(
            title,
            extractPropertyText(properties, config.authorProperty(), null, config.token(), relationDisplayCache),
            summary,
            extractPropertyText(properties, config.departmentProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.articleTypeProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.directionProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.directionSubtypeProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.statusProperty(), null, config.token(), relationDisplayCache),
            trim(markdown),
            page.path("id").asText(),
            page.path("url").asText(null),
            parseOffsetDateTime(page.path("last_edited_time").asText(null))
        );
    }

    private List<KnowledgeNotionImportPreviewItem> buildPreviewItems(NotionConfig config,
                                                                     List<JsonNode> pages,
                                                                     Map<String, String> relationDisplayCache) {
        Map<String, KnowledgeArticle> existingByExternalId = loadExistingArticlesByExternalId(pages);
        List<KnowledgeNotionImportPreviewItem> items = new ArrayList<>();
        for (JsonNode page : pages) {
            PreviewArticle article = toPreviewArticle(config, page, relationDisplayCache);
            KnowledgeArticle existing = existingByExternalId.get(article.externalId());
            boolean alreadyImported = existing != null;
            boolean changedInNotion = alreadyImported && isRemoteNewer(existing, article.externalUpdatedAt());
            items.add(new KnowledgeNotionImportPreviewItem(
                article.externalId(),
                article.title(),
                article.author(),
                article.summary(),
                article.department(),
                article.articleType(),
                article.notionStatus(),
                article.localStatus(),
                article.externalUrl(),
                article.externalUpdatedAt(),
                alreadyImported,
                changedInNotion,
                resolveSyncStateLabel(alreadyImported, changedInNotion)
            ));
        }
        return items;
    }

    private PreviewArticle toPreviewArticle(NotionConfig config, JsonNode page, Map<String, String> relationDisplayCache) {
        JsonNode properties = page.path("properties");
        String notionStatus = extractPropertyText(properties, config.statusProperty(), null, config.token(), relationDisplayCache);
        return new PreviewArticle(
            firstNonBlank(
                extractPropertyText(properties, config.titleProperty(), "title", config.token(), relationDisplayCache),
                extractPropertyText(properties, null, "title", config.token(), relationDisplayCache),
                "Статья без названия"
            ),
            extractPropertyText(properties, config.authorProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.summaryProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.departmentProperty(), null, config.token(), relationDisplayCache),
            extractPropertyText(properties, config.articleTypeProperty(), null, config.token(), relationDisplayCache),
            notionStatus,
            resolveLocalStatus(notionStatus),
            page.path("id").asText(),
            page.path("url").asText(null),
            parseOffsetDateTime(page.path("last_edited_time").asText(null))
        );
    }

    private Map<String, KnowledgeArticle> loadExistingArticlesByExternalId(List<JsonNode> pages) {
        Set<String> externalIds = new LinkedHashSet<>();
        for (JsonNode page : pages) {
            String externalId = page.path("id").asText(null);
            if (StringUtils.hasText(externalId)) {
                externalIds.add(externalId);
            }
        }
        if (externalIds.isEmpty()) {
            return Map.of();
        }
        Map<String, KnowledgeArticle> existing = new LinkedHashMap<>();
        for (KnowledgeArticle article : knowledgeArticleRepository.findAllByExternalSourceAndExternalIdIn(NOTION_SOURCE, externalIds)) {
            if (StringUtils.hasText(article.getExternalId())) {
                existing.put(article.getExternalId(), article);
            }
        }
        return existing;
    }

    List<JsonNode> filterChangedPages(List<JsonNode> matchedPages,
                                      Map<String, KnowledgeArticle> existingByExternalId,
                                      boolean includeNotImported) {
        if (matchedPages == null || matchedPages.isEmpty()) {
            return List.of();
        }
        List<JsonNode> changedPages = new ArrayList<>();
        for (JsonNode page : matchedPages) {
            String externalId = page.path("id").asText(null);
            if (!StringUtils.hasText(externalId)) {
                continue;
            }
            KnowledgeArticle existing = existingByExternalId != null ? existingByExternalId.get(externalId) : null;
            OffsetDateTime remoteUpdatedAt = parseOffsetDateTime(page.path("last_edited_time").asText(null));
            if (existing == null) {
                if (includeNotImported) {
                    changedPages.add(page);
                }
                continue;
            }
            if (isRemoteNewer(existing, remoteUpdatedAt)) {
                changedPages.add(page);
            }
        }
        return changedPages;
    }

    private boolean isRemoteNewer(KnowledgeArticle existing, OffsetDateTime remoteUpdatedAt) {
        if (existing == null) {
            return true;
        }
        OffsetDateTime localUpdatedAt = existing.getExternalUpdatedAt();
        if (remoteUpdatedAt == null) {
            return localUpdatedAt == null;
        }
        return localUpdatedAt == null || remoteUpdatedAt.isAfter(localUpdatedAt);
    }

    private String resolveSyncStateLabel(boolean alreadyImported, boolean changedInNotion) {
        if (!alreadyImported) {
            return "Новая";
        }
        return changedInNotion ? "Изменена в Notion" : "Актуальна";
    }

    List<JsonNode> filterSelectedPages(List<JsonNode> matchedPages,
                                       List<String> selectedExternalIds,
                                       boolean importAllWhenSelectionEmpty) {
        if (matchedPages == null || matchedPages.isEmpty()) {
            return List.of();
        }
        Set<String> selectedIds = normalizeSelectedIds(selectedExternalIds);
        if (selectedIds.isEmpty()) {
            return importAllWhenSelectionEmpty ? List.copyOf(matchedPages) : List.of();
        }
        List<JsonNode> selectedPages = new ArrayList<>();
        for (JsonNode page : matchedPages) {
            String externalId = page.path("id").asText(null);
            if (StringUtils.hasText(externalId) && selectedIds.contains(externalId)) {
                selectedPages.add(page);
            }
        }
        return selectedPages;
    }

    private String fetchPageMarkdown(String token, String pageId) {
        return fetchPageMarkdown(token, pageId, new HashSet<>());
    }

    private String fetchPageMarkdown(String token, String pageId, Set<String> ancestors) {
        if (ancestors.size() >= 128 || !ancestors.add(pageId))
            throw new IllegalStateException("Notion вернул циклическую структуру текста; неполная версия не сохранена.");
        try {
        String url = "https://api.notion.com/v1/pages/" + pageId + "/markdown";
        ApiResult result = executeGet(token, NOTION_VERSION, url, "page_markdown");
        if (!result.success()) {
            throw new IllegalStateException(result.message());
        }
        String markdown = result.body().path("markdown").asText("");
        JsonNode missing = result.body().path("unknown_block_ids");
        if (result.body().path("truncated").asBoolean() && missing.size() == 0) {
            throw new IllegalStateException("Notion вернул неполный текст статьи " + pageId
                + ". Проверьте доступ к вложенным блокам; неполная версия не сохранена.");
        }
        for (JsonNode block : missing) {
            String id = block.asText();
            String content = fetchPageMarkdown(token, id, ancestors);
            Matcher unknown = Pattern.compile("<unknown\\b[^>]*>").matcher(markdown);
            StringBuilder completed = new StringBuilder();
            boolean replaced = false;
            while (unknown.find()) {
                if (unknown.group().replace("-", "").toLowerCase(Locale.ROOT).contains(id.replace("-", "").toLowerCase(Locale.ROOT))) {
                    unknown.appendReplacement(completed, Matcher.quoteReplacement(content)); replaced = true;
                }
            }
            unknown.appendTail(completed);
            if (!replaced) throw new IllegalStateException("Не удалось восстановить порядок блоков Notion; неполная версия не сохранена.");
            markdown = completed.toString();
        }
        if (!StringUtils.hasText(markdown)) {
            log.warn("Notion page {} returned empty markdown payload", pageId);
        }
        return markdown;
        } finally { ancestors.remove(pageId); }
    }

    private void syncImportedAttachments(String token, KnowledgeArticle article, JsonNode page, String markdown) {
        if (article == null || article.getId() == null || !StringUtils.hasText(article.getExternalId())
            || knowledgeArticleFileRepository == null || attachmentService == null) {
            return;
        }
        List<NotionAttachmentRef> remoteAttachments = collectPageAttachments(token, page, markdown);
        String prefix = buildNotionAttachmentPrefix(article.getExternalId());
        Map<String, KnowledgeArticleFile> existingImportedFiles = new LinkedHashMap<>();
        for (KnowledgeArticleFile file : knowledgeArticleFileRepository.findByArticleId(article.getId())) {
            if (StringUtils.hasText(file.getStoredPath()) && file.getStoredPath().startsWith(prefix)) {
                existingImportedFiles.put(file.getStoredPath(), file);
            }
        }
        boolean complete = true;
        for (NotionAttachmentRef attachment : remoteAttachments) {
            try {
                StoredAttachment storedAttachment = downloadAndStoreAttachment(article, attachment);
                if (storedAttachment == null) {
                    continue;
                }
                KnowledgeArticleFile file = existingImportedFiles.remove(storedAttachment.storedName());
                if (file == null) {
                    file = new KnowledgeArticleFile();
                }
                file.setArticle(article);
                file.setDraftToken(null);
                file.setStoredPath(storedAttachment.storedName());
                file.setOriginalName(storedAttachment.originalName());
                file.setMimeType(storedAttachment.mimeType());
                file.setFileSize(storedAttachment.size());
                file.setUploadedAt(storedAttachment.uploadedAt());
                knowledgeArticleFileRepository.save(file);
            } catch (Exception ex) {
                complete = false;
                log.warn("Failed to import Notion attachment for article {}: {}", article.getExternalId(), ex.getMessage());
            }
        }
        if (!complete) return;
        for (KnowledgeArticleFile staleFile : existingImportedFiles.values()) {
            try {
                attachmentService.deleteKnowledgeBaseFile(staleFile.getStoredPath());
            } catch (IOException ex) {
                log.warn("Failed to delete stale Notion attachment {}: {}", staleFile.getStoredPath(), ex.getMessage());
            }
            knowledgeArticleFileRepository.delete(staleFile);
        }
    }

    private List<NotionAttachmentRef> collectPageAttachments(String token, JsonNode page, String markdown) {
        Map<String, NotionAttachmentRef> attachments = new LinkedHashMap<>();
        collectPropertyAttachments(page.path("properties"), attachments);
        String pageId = page.path("id").asText(null);
        if (StringUtils.hasText(pageId)) {
            collectBlockAttachments(token, pageId, new LinkedHashSet<>(), attachments);
        }
        for (String url : extractMarkdownAttachmentUrls(markdown)) {
            attachments.putIfAbsent(url, new NotionAttachmentRef(url, extractFileNameFromUrl(url), null));
        }
        // Signed URLs for one asset differ between properties, blocks and Markdown.
        // Keep a fresh URL and the original metadata, importing the canonical asset once.
        Map<String, NotionAttachmentRef> canonical = new LinkedHashMap<>();
        for (NotionAttachmentRef ref : attachments.values()) {
            canonical.merge(normalizeAttachmentKey(ref.url()), ref, (previous, current) ->
                    new NotionAttachmentRef(current.url(), firstNonBlank(previous.originalName(), current.originalName()),
                            firstNonBlank(previous.mimeType(), current.mimeType())));
        }
        return new ArrayList<>(canonical.values());
    }

    List<String> extractMarkdownAttachmentUrls(String markdown) {
        if (!StringUtils.hasText(markdown)) {
            return List.of();
        }
        List<String> urls = new ArrayList<>();
        Matcher matcher = DOWNLOAD_URL_PATTERN.matcher(markdown);
        while (matcher.find()) {
            String url = trimTrailingPunctuation(matcher.group());
            if (isLikelyDownloadableUrl(url)) {
                urls.add(url);
            }
        }
        return urls.stream().distinct().toList();
    }

    private void collectPropertyAttachments(JsonNode properties, Map<String, NotionAttachmentRef> attachments) {
        if (properties == null || properties.isMissingNode()) {
            return;
        }
        properties.forEach(property -> {
            if ("files".equals(property.path("type").asText())) {
                property.path("files").forEach(file -> collectAttachmentFromFileObject(file, attachments, file.path("name").asText(null), null));
            }
        });
    }

    private void collectBlockAttachments(String token,
                                         String blockId,
                                         Set<String> visitedBlockIds,
                                         Map<String, NotionAttachmentRef> attachments) {
        if (!StringUtils.hasText(blockId) || !visitedBlockIds.add(blockId)) {
            return;
        }
        ApiResult result = listBlockChildren(token, blockId);
        if (!result.success()) {
            throw new IllegalStateException("Не удалось получить вложения Notion: " + result.message());
        }
        for (JsonNode block : collectResults(result.body())) {
            // Child articles own their files; excluded databases must not be read through attachment traversal.
            // Text completeness, including unsupported blocks, is checked by fetchPageMarkdown before saving.
            if (Set.of("child_database", "child_page", "unsupported").contains(block.path("type").asText(""))) continue;
            collectAttachmentFromBlock(block, attachments);
            if (NotionCatalogService.isSyncedCopy(block) || block.path("has_children").asBoolean(false)) {
                collectBlockAttachments(token, NotionCatalogService.childContentId(block), visitedBlockIds, attachments);
            }
        }
    }

    private ApiResult listBlockChildren(String token, String blockId) {
        return executePagedGet(
            token,
            NOTION_VERSION,
            "https://api.notion.com/v1/blocks/" + blockId + "/children?page_size=100",
            "block_children"
        );
    }

    private ApiResult executePagedGet(String token, String notionVersion, String baseUrl, String mode) {
        try {
            String path = baseUrl.substring("https://api.notion.com/v1".length()).replace("?page_size=100", "");
            return new ApiResult(true, mode, notionApi.list(token, path, null), null);
        } catch (NotionApiClient.ApiException ex) {
            return new ApiResult(false, mode, objectMapper.createObjectNode(), ex.getMessage());
        }
    }

    private void collectAttachmentFromBlock(JsonNode block, Map<String, NotionAttachmentRef> attachments) {
        if (block == null || block.isMissingNode()) {
            return;
        }
        String type = block.path("type").asText("");
        JsonNode payload = block.path(type);
        switch (type) {
            case "file", "pdf", "audio", "video", "image" -> collectAttachmentFromFileObject(payload, attachments, readRichText(payload.path("caption")), null);
            default -> {
            }
        }
        collectRichTextAttachmentUrls(payload.path("rich_text"), attachments);
        collectRichTextAttachmentUrls(payload.path("caption"), attachments);
        if ("table_row".equals(type)) {
            payload.path("cells").forEach(cell -> collectRichTextAttachmentUrls(cell, attachments));
        }
    }

    private void collectRichTextAttachmentUrls(JsonNode richText, Map<String, NotionAttachmentRef> attachments) {
        if (richText == null || !richText.isArray()) {
            return;
        }
        for (JsonNode item : richText) {
            String url = firstNonBlank(item.path("href").asText(null), item.path("text").path("link").path("url").asText(null));
            if (isLikelyDownloadableUrl(url)) {
                attachments.putIfAbsent(url, new NotionAttachmentRef(url, extractFileNameFromUrl(url), null));
            }
        }
    }

    private void collectAttachmentFromFileObject(JsonNode fileObject,
                                                 Map<String, NotionAttachmentRef> attachments,
                                                 String fallbackName,
                                                 String fallbackMimeType) {
        if (fileObject == null || fileObject.isMissingNode()) {
            return;
        }
        String type = fileObject.path("type").asText("");
        String url = switch (type) {
            case "file" -> fileObject.path("file").path("url").asText(null);
            case "external" -> fileObject.path("external").path("url").asText(null);
            default -> firstNonBlank(fileObject.path("url").asText(null), fileObject.path("href").asText(null));
        };
        if (!StringUtils.hasText(url)) {
            return;
        }
        String originalName = firstNonBlank(fileObject.path("name").asText(null), fallbackName, extractFileNameFromUrl(url));
        String mimeType = firstNonBlank(fileObject.path("mime_type").asText(null), fallbackMimeType);
        attachments.putIfAbsent(url, new NotionAttachmentRef(url, originalName, mimeType));
    }

    private StoredAttachment downloadAndStoreAttachment(KnowledgeArticle article, NotionAttachmentRef attachment)
        throws IOException, InterruptedException {
        if (!StringUtils.hasText(attachment.url())) {
            return null;
        }
        try (var response = attachmentDownloader.download(attachment.url())) {
            String originalName = firstNonBlank(attachment.originalName(),
                extractFileNameFromContentDisposition(response.headers().firstValue("Content-Disposition").orElse(null)),
                extractFileNameFromUrl(attachment.url()), "attachment.bin");
            String storedName = buildStoredAttachmentName(article.getExternalId(), attachment.url(), originalName);
            String mimeType = firstNonBlank(response.headers().firstValue("Content-Type").orElse(null), attachment.mimeType(), "application/octet-stream");
            var metadata = attachmentService.storeImportedKnowledgeBaseFileFromPath(storedName, originalName, mimeType, response.file());
            return new StoredAttachment(metadata.originalName(), metadata.storedName(), metadata.mimeType(), metadata.size(), metadata.uploadedAt());
        }
    }

    private String buildStoredAttachmentName(String externalId, String url, String originalName) {
        return buildNotionAttachmentPrefix(externalId) + shortHash(normalizeAttachmentKey(url)) + "_" + sanitizeStoredFileName(originalName);
    }

    private String buildNotionAttachmentPrefix(String externalId) {
        return "notion_" + (externalId != null ? externalId.replaceAll("[^A-Za-z0-9]", "") : "page") + "_";
    }

    private String sanitizeStoredFileName(String originalName) {
        String cleaned = StringUtils.cleanPath(StringUtils.hasText(originalName) ? originalName : "attachment.bin");
        cleaned = cleaned.replace('\\', '_').replace('/', '_').replaceAll("[^A-Za-z0-9._-]", "_");
        return StringUtils.hasText(cleaned) ? cleaned : "attachment.bin";
    }

    private String shortHash(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((raw != null ? raw : "").getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < Math.min(bytes.length, 6); i++) {
                builder.append(String.format("%02x", bytes[i]));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            return Integer.toHexString((raw != null ? raw : "").hashCode());
        }
    }

    private String normalizeAttachmentKey(String rawUrl) {
        if (!StringUtils.hasText(rawUrl)) {
            return "";
        }
        try {
            URI uri = URI.create(rawUrl);
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "https";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            String path = uri.getPath() != null ? uri.getPath() : rawUrl;
            return scheme + "://" + host + path;
        } catch (IllegalArgumentException ex) {
            return rawUrl;
        }
    }

    private String extractFileNameFromUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return null;
        }
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (!StringUtils.hasText(path)) {
                return null;
            }
            String candidate = path.substring(path.lastIndexOf('/') + 1);
            if (!StringUtils.hasText(candidate)) {
                return null;
            }
            return URLDecoder.decode(candidate, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private String extractFileNameFromContentDisposition(String header) {
        if (!StringUtils.hasText(header)) {
            return null;
        }
        for (String part : header.split(";")) {
            String trimmed = trim(part);
            if (!StringUtils.hasText(trimmed)) {
                continue;
            }
            if (trimmed.startsWith("filename*=")) {
                String encoded = trimmed.substring("filename*=".length()).replaceFirst("^[^']*''", "");
                return URLDecoder.decode(encoded.replace("\"", ""), StandardCharsets.UTF_8);
            }
            if (trimmed.startsWith("filename=")) {
                return trimmed.substring("filename=".length()).replace("\"", "");
            }
        }
        return null;
    }

    private String trimTrailingPunctuation(String url) {
        String trimmed = trim(url);
        while (StringUtils.hasText(trimmed) && ".,;)]".contains(trimmed.substring(trimmed.length() - 1))) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    private boolean isLikelyDownloadableUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            String path = uri.getPath();
            if (!StringUtils.hasText(path) || !path.contains(".")) {
                return false;
            }
            String extension = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            return DOWNLOADABLE_EXTENSIONS.contains(extension);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private JsonNode findProperty(JsonNode properties, String propertyName, String fallbackType) {
        if (properties == null || properties.isMissingNode()) {
            return null;
        }
        if (StringUtils.hasText(propertyName) && properties.has(propertyName)) {
            return properties.path(propertyName);
        }
        if (!StringUtils.hasText(fallbackType)) {
            return null;
        }
        for (JsonNode property : properties) {
            if (fallbackType.equals(property.path("type").asText())) {
                return property;
            }
        }
        return null;
    }

    private String extractPropertyText(JsonNode properties, String propertyName, String fallbackType) {
        return extractPropertyText(properties, propertyName, fallbackType, null, Map.of());
    }

    private String extractPropertyText(JsonNode properties,
                                       String propertyName,
                                       String fallbackType,
                                       String token,
                                       Map<String, String> relationDisplayCache) {
        List<String> values = extractPropertyValues(findProperty(properties, propertyName, fallbackType), token, relationDisplayCache);
        return values.isEmpty() ? null : String.join(", ", values);
    }

    private List<String> extractPropertyValues(JsonNode property) {
        return extractPropertyValues(property, null, Map.of());
    }

    private List<String> extractPropertyValues(JsonNode property, String token, Map<String, String> relationDisplayCache) {
        List<String> values = new ArrayList<>();
        if (property == null || property.isMissingNode()) {
            return values;
        }
        String type = property.path("type").asText("");
        switch (type) {
            case "title", "rich_text" -> addIfHasText(values, readRichText(property.path(type)));
            case "select", "status" -> addIfHasText(values, property.path(type).path("name").asText(null));
            case "multi_select" -> property.path(type).forEach(item -> addIfHasText(values, item.path("name").asText(null)));
            case "people" -> property.path(type).forEach(item -> addIfHasText(values, readUserName(item)));
            case "created_by", "last_edited_by" -> addIfHasText(values, readUserName(property.path(type)));
            case "email", "url", "phone_number" -> addIfHasText(values, property.path(type).asText(null));
            case "number" -> addIfHasText(values, property.path(type).asText(null));
            case "checkbox" -> values.add(Boolean.toString(property.path(type).asBoolean(false)));
            case "date" -> {
                String start = property.path(type).path("start").asText(null);
                String end = property.path(type).path("end").asText(null);
                addIfHasText(values, StringUtils.hasText(end) ? start + " - " + end : start);
            }
            case "formula" -> addIfHasText(values, readFormulaValue(property.path(type)));
            case "rollup" -> values.addAll(readRollupValues(property.path(type), token, relationDisplayCache));
            case "relation" -> property.path(type).forEach(item -> addIfHasText(
                values,
                resolveRelationDisplayValue(item.path("id").asText(null), token, relationDisplayCache)
            ));
            case "unique_id" -> {
                JsonNode unique = property.path(type);
                addIfHasText(values, (unique.path("prefix").asText("") + unique.path("number").asText("")).trim());
            }
            default -> {
                if (property.isTextual()) {
                    addIfHasText(values, property.asText());
                }
            }
        }
        return values.stream().distinct().toList();
    }

    private String readRichText(JsonNode richText) {
        if (richText == null || !richText.isArray()) {
            return null;
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode item : richText) {
            String plain = item.path("plain_text").asText("");
            if (!plain.isBlank()) {
                text.append(plain);
            }
        }
        return text.toString().trim();
    }

    private String readFormulaValue(JsonNode formula) {
        String type = formula.path("type").asText("");
        return switch (type) {
            case "string" -> formula.path("string").asText(null);
            case "number" -> formula.path("number").asText(null);
            case "boolean" -> Boolean.toString(formula.path("boolean").asBoolean(false));
            case "date" -> formula.path("date").path("start").asText(null);
            default -> null;
        };
    }

    private List<String> readRollupValues(JsonNode rollup, String token, Map<String, String> relationDisplayCache) {
        List<String> values = new ArrayList<>();
        String type = rollup.path("type").asText("");
        switch (type) {
            case "array" -> rollup.path("array").forEach(item -> values.addAll(extractPropertyValues(item, token, relationDisplayCache)));
            case "number" -> addIfHasText(values, rollup.path("number").asText(null));
            case "date" -> addIfHasText(values, rollup.path("date").path("start").asText(null));
            default -> addIfHasText(values, rollup.asText(null));
        }
        return values;
    }

    private String readUserName(JsonNode user) {
        if (user == null || user.isMissingNode()) {
            return null;
        }
        String name = user.path("name").asText(null);
        if (StringUtils.hasText(name)) {
            return name;
        }
        return user.path("person").path("email").asText(null);
    }

    private String resolveRelationDisplayValue(String relationId, String token, Map<String, String> relationDisplayCache) {
        if (!StringUtils.hasText(relationId)) {
            return null;
        }
        if (!StringUtils.hasText(token)) {
            return relationId;
        }
        if (relationDisplayCache.containsKey(relationId)) {
            return relationDisplayCache.get(relationId);
        }
        ApiResult result = executeGet(token, NOTION_VERSION, "https://api.notion.com/v1/pages/" + relationId, "relation_page");
        String resolved = relationId;
        if (result.success()) {
            resolved = firstNonBlank(readPageTitle(result.body()), relationId);
        }
        relationDisplayCache.put(relationId, resolved);
        return resolved;
    }

    private String readPageTitle(JsonNode page) {
        if (page == null || page.isMissingNode()) {
            return null;
        }
        JsonNode properties = page.path("properties");
        if (properties == null || properties.isMissingNode()) {
            return null;
        }
        for (JsonNode property : properties) {
            if ("title".equals(property.path("type").asText())) {
                return readRichText(property.path("title"));
            }
        }
        return null;
    }

    private List<String> normalizeAuthors(Object raw) {
        List<String> authors = new ArrayList<>();
        if (raw instanceof List<?> list) {
            for (Object item : list) {
                addIfHasText(authors, item != null ? item.toString() : null);
            }
        } else if (raw instanceof String text) {
            for (String item : text.split("[\\r\\n,;]+")) {
                addIfHasText(authors, item);
            }
        }
        return authors.stream().distinct().toList();
    }

    private String resolveLocalStatus(String rawStatus) {
        String normalized = normalizeValue(rawStatus);
        if (!StringUtils.hasText(normalized)) {
            return "published";
        }
        if (normalized.contains("архив") || normalized.contains("archive")) {
            return "archived";
        }
        if (normalized.contains("черновик") || normalized.contains("draft")) {
            return "draft";
        }
        return "published";
    }

    private Set<String> normalizeAuthorSet(List<String> authors) {
        Set<String> values = new LinkedHashSet<>();
        for (String author : authors) {
            String normalized = normalizeValue(author);
            if (StringUtils.hasText(normalized)) {
                values.add(normalized);
            }
        }
        return values;
    }

    private Set<String> normalizeSelectedIds(List<String> selectedExternalIds) {
        Set<String> values = new HashSet<>();
        if (selectedExternalIds == null) {
            return values;
        }
        for (String selectedExternalId : selectedExternalIds) {
            String trimmed = trim(selectedExternalId);
            if (StringUtils.hasText(trimmed)) {
                values.add(trimmed);
            }
        }
        return values;
    }

    private boolean matchesAuthors(JsonNode property,
                                   Set<String> authorFilter,
                                   String token,
                                   Map<String, String> relationDisplayCache) {
        if (authorFilter.isEmpty()) {
            return true;
        }
        for (String value : extractPropertyValues(property, token, relationDisplayCache)) {
            for (String part : splitCompositeValue(value)) {
                String normalized = normalizeValue(part);
                if (authorFilter.contains(normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    void validateSourceReferenceFormat(String rawSource) {
        if (NotionCatalogService.rootIds(rawSource).isEmpty())
            throw new IllegalStateException("Укажите хотя бы один каталог статей Notion: URL или UUID страницы/базы, по одному на строку.");
    }

    String decorateNotionApiMessage(String sourceIdOrUrl, String message) {
        if (!StringUtils.hasText(message)) {
            return message;
        }
        if (containsMissingDataSourceAccessMessage(message)) {
            return buildMissingDataSourceMessage(extractUuid(sourceIdOrUrl), message);
        }
        return message;
    }

    boolean containsMissingDataSourceAccessMessage(String message) {
        return StringUtils.hasText(message)
            && message.toLowerCase(Locale.ROOT).contains("does not contain any data sources accessible by this api bot");
    }

    String buildMissingDataSourceMessage(String sourceId, String originalMessage) {
        StringBuilder builder = new StringBuilder();
        builder.append("Notion не нашёл доступный data source");
        if (StringUtils.hasText(sourceId)) {
            builder.append(" для базы ").append(sourceId);
        }
        builder.append(". Обычно это значит, что вы указали database, linked database/view, wiki database или integration не подключён к исходной базе.");
        builder.append(" Откройте original database в Notion, добавьте integration через Add connections и вставьте в поле прямой data_source_id.");
        if (StringUtils.hasText(originalMessage)) {
            builder.append(" Ответ Notion: ").append(originalMessage);
        }
        return builder.toString();
    }

    private String extractUuid(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        Matcher matcher = UUID_PATTERN.matcher(raw);
        if (!matcher.find()) {
            return null;
        }
        String value = matcher.group(1).replace("-", "").toLowerCase(Locale.ROOT);
        return value.replaceFirst(
            "([0-9a-f]{8})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{12})",
            "$1-$2-$3-$4-$5"
        );
    }

    private List<JsonNode> collectResults(JsonNode root) {
        List<JsonNode> results = new ArrayList<>();
        if (root == null || root.isMissingNode()) {
            return results;
        }
        root.path("results").forEach(results::add);
        return results;
    }

    private List<String> splitCompositeValue(String value) {
        if (!StringUtils.hasText(value)) {
            return List.of();
        }
        List<String> parts = new ArrayList<>();
        for (String item : value.split("[\\r\\n,;/]+")) {
            addIfHasText(parts, item);
        }
        return parts.isEmpty() ? List.of(value.trim()) : parts;
    }

    private String buildSummaryFromMarkdown(String markdown) {
        if (!StringUtils.hasText(markdown)) {
            return null;
        }
        String plain = markdown
            .replaceAll("```[\\s\\S]*?```", " ")
            .replaceAll("[#>*_\\-\\[\\]()|`]", " ")
            .replaceAll("\\s+", " ")
            .trim();
        if (!StringUtils.hasText(plain)) {
            return null;
        }
        return plain.length() > 220 ? plain.substring(0, 217) + "..." : plain;
    }

    private OffsetDateTime parseOffsetDateTime(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        return OffsetDateTime.parse(raw);
    }

    private ImportResult runTrackedSync(String trigger, SyncOperation operation) {
        OffsetDateTime startedAt = OffsetDateTime.now();
        syncStatus.set(new KnowledgeNotionSyncStatus(true, trigger, startedAt, null, 0, 0, 0, 0, 0, null, null));
        try {
            ImportResult result = operation.run();
            OffsetDateTime finishedAt = OffsetDateTime.now();
            String message = "Синхронизация завершена: создано " + result.created()
                + ", обновлено " + result.updated()
                + ", пропущено " + result.skipped() + ".";
            syncStatus.set(new KnowledgeNotionSyncStatus(
                false,
                trigger,
                startedAt,
                finishedAt,
                result.totalPages(),
                result.selectedPages(),
                result.created(),
                result.updated(),
                result.skipped(),
                message,
                null
            ));
            return result;
        } catch (Exception ex) {
            syncStatus.set(new KnowledgeNotionSyncStatus(
                false,
                trigger,
                startedAt,
                OffsetDateTime.now(),
                0,
                0,
                0,
                0,
                0,
                null,
                ex.getMessage()
            ));
            throw ex;
        }
    }

    private String normalizeValue(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        return raw.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static boolean asBoolean(Object raw) {
        if (raw instanceof Boolean value) {
            return value;
        }
        if (raw instanceof Number number) {
            return number.intValue() != 0;
        }
        return raw != null && Boolean.parseBoolean(raw.toString());
    }

    private static String stringValue(Object raw) {
        return raw != null ? raw.toString().trim() : null;
    }

    private static String trim(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private static String defaultIfBlank(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (StringUtils.hasText(value)) {
                return value.trim();
            }
        }
        return null;
    }

    private static void addIfHasText(List<String> values, String raw) {
        if (StringUtils.hasText(raw)) {
            values.add(raw.trim());
        }
    }

    private record NotionConfig(boolean enabled,
                                String sourceUrl,
                                String token,
                                List<String> authors,
                                String titleProperty,
                                String authorProperty,
                                String summaryProperty,
                                String departmentProperty,
                                String articleTypeProperty,
                                String directionProperty,
                                String directionSubtypeProperty,
                                String statusProperty,
                                Long sectionId) {
    }

    private record QueryResult(String mode, int totalPages, List<JsonNode> matchedPages) {
    }

    private record ImportedArticle(String title,
                                   String author,
                                   String summary,
                                   String department,
                                   String articleType,
                                   String direction,
                                   String directionSubtype,
                                   String status,
                                   String content,
                                   String externalId,
                                   String externalUrl,
                                   OffsetDateTime externalUpdatedAt) {
    }

    private record PreviewArticle(String title,
                                  String author,
                                  String summary,
                                  String department,
                                  String articleType,
                                  String notionStatus,
                                  String localStatus,
                                  String externalId,
                                  String externalUrl,
                                  OffsetDateTime externalUpdatedAt) {
    }

    private record NotionAttachmentRef(String url, String originalName, String mimeType) {
    }

    private record StoredAttachment(String originalName,
                                    String storedName,
                                    String mimeType,
                                    long size,
                                    OffsetDateTime uploadedAt) {
    }

    private record ApiResult(boolean success, String mode, JsonNode body, String message) {
    }

    public record ConnectionCheckResult(String mode, int matchedPages, int totalPages, String sourceUrl) {
    }

    public record ImportResult(String mode,
                               int matchedPages,
                               int selectedPages,
                               int totalPages,
                               int created,
                               int updated,
                               int skipped) {
    }

    @FunctionalInterface
    private interface SyncOperation {
        ImportResult run();
    }
}
