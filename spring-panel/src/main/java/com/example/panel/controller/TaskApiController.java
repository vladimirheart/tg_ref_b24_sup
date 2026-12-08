package com.example.panel.controller;

import com.example.panel.entity.Task;
import com.example.panel.entity.TaskComment;
import com.example.panel.entity.TaskHistory;
import com.example.panel.entity.TaskPerson;
import com.example.panel.entity.TaskSequence;
import com.example.panel.repository.TaskCommentRepository;
import com.example.panel.repository.TaskHistoryRepository;
import com.example.panel.repository.TaskPersonRepository;
import com.example.panel.repository.TaskRepository;
import com.example.panel.repository.TaskSequenceRepository;
import com.example.panel.service.DialogTaskDisplayService;
import com.example.panel.service.IncidentService;
import com.example.panel.service.NotificationRoutingService;
import com.example.panel.service.TaskDomainFoundationService;
import com.example.panel.service.TaskQueryService;
import jakarta.transaction.Transactional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.util.StringUtils;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping({"/api/tasks", "/api/v1/tasks"})
@PreAuthorize("hasAnyAuthority('PAGE_TASKS','ROLE_ADMIN')")
public class TaskApiController {

    private static final Logger log = LoggerFactory.getLogger(TaskApiController.class);
    private static final DateTimeFormatter LOCAL_DT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final int TASK_SEQUENCE_ROW_ID = 1;

    private final TaskRepository taskRepository;
    private final TaskSequenceRepository taskSequenceRepository;
    private final TaskCommentRepository commentRepository;
    private final TaskHistoryRepository historyRepository;
    private final TaskPersonRepository taskPersonRepository;
    private final NotificationRoutingService notificationRoutingService;
    private final IncidentService incidentService;
    private final TaskDomainFoundationService taskDomainFoundationService;
    private final TaskQueryService taskQueryService;
    private final DialogTaskDisplayService dialogTaskDisplayService;
    private final com.example.panel.service.SharedWorkAccessService sharedAccess;
    private final com.example.panel.service.TaskAttachmentService taskAttachments;
    private final com.example.panel.service.TaskCommentReadService commentReads;

    public TaskApiController(TaskRepository taskRepository,
                             TaskSequenceRepository taskSequenceRepository,
                             TaskCommentRepository commentRepository,
                             TaskHistoryRepository historyRepository,
                             TaskPersonRepository taskPersonRepository,
                             NotificationRoutingService notificationRoutingService,
                             IncidentService incidentService,
                             TaskDomainFoundationService taskDomainFoundationService,
                             TaskQueryService taskQueryService,
                             DialogTaskDisplayService dialogTaskDisplayService, com.example.panel.service.SharedWorkAccessService sharedAccess,
                             com.example.panel.service.TaskAttachmentService taskAttachments,
                             com.example.panel.service.TaskCommentReadService commentReads) {
        this.taskRepository = taskRepository;
        this.taskSequenceRepository = taskSequenceRepository;
        this.commentRepository = commentRepository;
        this.historyRepository = historyRepository;
        this.taskPersonRepository = taskPersonRepository;
        this.notificationRoutingService = notificationRoutingService;
        this.incidentService = incidentService;
        this.taskDomainFoundationService = taskDomainFoundationService;
        this.taskQueryService = taskQueryService;
        this.dialogTaskDisplayService = dialogTaskDisplayService;
        this.sharedAccess = sharedAccess;
        this.taskAttachments = taskAttachments;
        this.commentReads = commentReads;
    }

    @GetMapping
    @Transactional
    public Map<String, Object> list(@RequestParam(name = "page", defaultValue = "1") int page,
                                    @RequestParam(name = "page_size", defaultValue = "20") int pageSize,
                                    @RequestParam(name = "sort_by", defaultValue = "last_activity_at") String sortBy,
                                    @RequestParam(name = "sort_dir", defaultValue = "desc") String sortDir,
                                    @RequestParam(name = "num", required = false) String number,
                                    @RequestParam(name = "title", required = false) String title,
                                    @RequestParam(name = "assignee", required = false) String assignee,
                                    @RequestParam(name = "tag", required = false) String tag,
                                    @RequestParam(name = "status", required = false) String status,
                                    @RequestParam(name = "created_from", required = false) String createdFrom,
                                    @RequestParam(name = "created_to", required = false) String createdTo,
                                    @RequestParam(name = "due_from", required = false) String dueFrom,
                                    @RequestParam(name = "due_to", required = false) String dueTo,
                                    @RequestParam(name = "project_id", required = false) Long projectId,
                                    @RequestParam(name = "mine", defaultValue = "false") boolean mine,
                                    Authentication authentication) {
        String currentUser = authentication != null ? authentication.getName() : null;
        Map<String, Object> response = taskQueryService.list(
            page, pageSize, sortBy, sortDir, number, title, assignee, tag, status,
            createdFrom, createdTo, dueFrom, dueTo, projectId, mine, currentUser
        );
        log.info(
            "Tasks list requested: page={}, size={}, project={}, mine={}, user={}",
            page, pageSize, projectId, mine, currentUser
        );
        return response;
    }

    @GetMapping("/{id}")
    @Transactional
    public ResponseEntity<Map<String, Object>> get(@PathVariable Long id) {
        sharedAccess.require(com.example.panel.service.SharedWorkAccessService.Kind.TASK,id,com.example.panel.service.SharedWorkAccessService.Access.READ,com.example.panel.service.SharedWorkAccessService.current());
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        Map<String, Object> dto = toDetailedDto(task);
        int commentsCount = dto.getOrDefault("comments", List.of()) instanceof List<?> comments
                ? comments.size() : 0;
        int historyCount = dto.getOrDefault("history", List.of()) instanceof List<?> history
                ? history.size() : 0;
        log.info("Task {} details loaded with {} comments and {} history records", id, commentsCount, historyCount);
        return ResponseEntity.ok(dto);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public Map<String, Object> save(@RequestParam(name = "id", required = false) Long id,
                                    @RequestParam String title,
                                    @RequestParam(name = "body_html", required = false) String bodyHtml,
                                    @RequestParam(required = false) String creator,
                                    @RequestParam(required = false) String assignee,
                                    @RequestParam(required = false) String co,
                                    @RequestParam(required = false) String watchers,
                                    @RequestParam(required = false) String tag,
                                    @RequestParam(name = "tags", required = false) String tags,
                                    @RequestParam(name = "project_ids", required = false) String projectIds,
                                    @RequestParam(name = "due_at", required = false) String dueAt,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(name = "files", required = false) List<org.springframework.web.multipart.MultipartFile> files,
                                    Authentication authentication) {
        validateTaskRequiredFields(title, bodyHtml, assignee);
        boolean isNew = id == null;
        Long ownerId = isNew ? sharedAccess.requireCreation(com.example.panel.service.SharedWorkAccessService.Kind.TASK,authentication) : null;
        if(!isNew)sharedAccess.require(com.example.panel.service.SharedWorkAccessService.Kind.TASK,id,com.example.panel.service.SharedWorkAccessService.Access.WRITE,authentication);
        Task task = isNew ? new Task() : taskRepository.findById(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(isNew){task.setSharedOwnerUserId(ownerId);task.setCreator(authentication.getName());}
        TaskDomainFoundationService.TaskMutationSnapshot before = isNew
                ? null
                : taskDomainFoundationService.snapshot(task);
        task.setTitle(title);
        task.setBodyHtml(bodyHtml);
        task.setAssignee(assignee);
        task.setTag(tag);
        task.setStatus(StringUtils.hasText(status) ? status : task.getStatus());
        task.setDueAt(parseClientDateTime(dueAt));
        if (task.getCreatedAt() == null) {
            task.setCreatedAt(OffsetDateTime.now());
        }
        task.setLastActivityAt(OffsetDateTime.now());
        if (isNew && task.getSeq() == null) {
            task.setSeq(nextSequenceValue());
        }

        Task saved = taskRepository.saveAndFlush(task);
        if(isNew)sharedAccess.registerCreated(com.example.panel.service.SharedWorkAccessService.Kind.TASK,saved.getId(),authentication);
        if (files != null && !files.isEmpty()) {
            saved.setBodyHtml(taskAttachments.appendFiles(saved.getId(), saved.getBodyHtml(), files));
            taskRepository.saveAndFlush(saved);
        }
        syncTaskPeople(saved, co, watchers);
        String actor = resolveActor(authentication, saved.getCreator());
        String normalizedTagsInput = tags != null ? tags : tag;
        taskDomainFoundationService.recordSaved(saved, before, isNew, actor, normalizedTagsInput, projectIds);
        Set<String> recipients = sharedAccess.readableRecipients(com.example.panel.service.SharedWorkAccessService.Kind.TASK,saved.getId(),resolveTaskRecipients(saved, co, watchers));
        String displayNo = saved.getSeq() != null ? "DL_" + saved.getSeq() : "DL_" + saved.getId();
        String safeTitle = StringUtils.hasText(saved.getTitle()) ? saved.getTitle().trim() : "без названия";
        String text = isNew
                ? "Новая задача " + displayNo + ": " + safeTitle
                : "Обновлена задача " + displayNo + ": " + safeTitle;
        notificationRoutingService.notifyTask("task_saved", saved.getId(), recipients, text, "/tasks#task=" + saved.getId(), actor);
        log.info("Task {} saved (id={}, creator={}, assignee={}, status={})",
                saved.getSeq(), saved.getId(), saved.getCreator(), saved.getAssignee(), saved.getStatus());
        return Map.of("ok", true, "id", saved.getId(), "body_html", saved.getBodyHtml());
    }

    private void validateTaskRequiredFields(String title, String bodyHtml, String assignee) {
        if (!StringUtils.hasText(title)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Название задачи обязательно");
        }
        if (!hasMeaningfulTaskDescription(bodyHtml)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Описание задачи обязательно");
        }
        if (!StringUtils.hasText(assignee)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Ответственный обязателен");
        }
    }

    private boolean hasMeaningfulTaskDescription(String html) {
        if (!StringUtils.hasText(html)) {
            return false;
        }
        String plain = html
            .replaceAll("(?is)<br\\s*/?>", " ")
            .replaceAll("(?is)<[^>]+>", " ")
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace('\u00A0', ' ')
            .trim();
        return StringUtils.hasText(plain);
    }

    private long nextSequenceValue() {
        return sharedAccess.nextTaskSequence();
    }

    @DeleteMapping("/{id}")
    @Transactional
    public Map<String, Object> delete(@PathVariable Long id) {
        sharedAccess.require(com.example.panel.service.SharedWorkAccessService.Kind.TASK,id,com.example.panel.service.SharedWorkAccessService.Access.WRITE,com.example.panel.service.SharedWorkAccessService.current());
        if (!taskRepository.existsById(id)) {
            log.warn("Attempt to delete missing task {}", id);
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        commentRepository.deleteAll(commentRepository.findByTaskIdOrderByCreatedAtAsc(id));
        historyRepository.deleteAll(historyRepository.findByTaskIdOrderByAtDesc(id));
        taskRepository.deleteById(id);
        log.info("Task {} deleted along with related comments and history", id);
        return Map.of("ok", true);
    }

    @GetMapping("/{id}/comments")
    @Transactional
    public com.example.panel.service.TaskCommentReadService.Window comments(@PathVariable Long id,
            @RequestParam(name = "before_id", required = false) Long beforeId, Authentication authentication) {
        return commentReads.read(id, beforeId, authentication);
    }

    @PostMapping(value = "/{id}/comments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public Map<String, Object> addComment(@PathVariable Long id,
                                          @RequestParam String html,
                                          @RequestParam(name = "author", required = false) String author,
                                          @RequestParam(name = "files", required = false) List<org.springframework.web.multipart.MultipartFile> files,
                                          Authentication authentication) {
        sharedAccess.require(com.example.panel.service.SharedWorkAccessService.Kind.TASK,id,com.example.panel.service.SharedWorkAccessService.Access.WRITE,com.example.panel.service.SharedWorkAccessService.current());
        Task task = taskRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found"));
        TaskComment comment = new TaskComment();
        comment.setTask(task);
        comment.setAuthor(authentication.getName());
        comment.setHtml(files == null || files.isEmpty() ? html : taskAttachments.appendFiles(id, html, files));
        comment.setCreatedAt(OffsetDateTime.now());
        TaskComment saved = commentRepository.save(comment);
        Map<String, Object> dto = Map.of(
                "id", saved.getId(),
                "author", saved.getAuthor(),
                "html", saved.getHtml(),
                "created_at", formatDate(saved.getCreatedAt()),
                "can_edit", true
        );
        String actor = resolveActor(authentication, saved.getAuthor());
        taskDomainFoundationService.recordCommentAdded(task, actor, saved.getId());
        Set<String> recipients = sharedAccess.readableRecipients(com.example.panel.service.SharedWorkAccessService.Kind.TASK,task.getId(),resolveTaskRecipients(task, null, null));
        String displayNo = task.getSeq() != null ? "DL_" + task.getSeq() : "DL_" + task.getId();
        String safeAuthor = StringUtils.hasText(saved.getAuthor()) ? saved.getAuthor().trim() : "оператор";
        notificationRoutingService.notifyTask(
                "task_comment_added",
                task.getId(),
                recipients,
                "Новый комментарий в задаче " + displayNo + " от " + safeAuthor,
                "/tasks#task=" + task.getId(),
                actor
        );
        log.info("Comment {} added to task {} by {}", saved.getId(), id, saved.getAuthor());
        return Map.of("ok", true, "item", dto);
    }

    private Map<String, Object> toSummaryDto(Task task) {
        Map<String, Object> dto = new HashMap<>();
        dto.put("id", task.getId());
        dto.put("display_no", task.getSeq() != null ? "DL_" + task.getSeq() : "DL_" + task.getId());
        dto.put("title", dialogTaskDisplayService.normalizeTitle(task.getTitle()));
        dto.put("assignee", task.getAssignee());
        dto.put("tag", task.getTag());
        dto.put("status", task.getStatus());
        dto.put("due_at", formatDate(task.getDueAt()));
        dto.put("created_at", formatDate(task.getCreatedAt()));
        dto.put("closed_at", formatDate(task.getClosedAt()));
        dto.put("last_activity_at", formatDate(task.getLastActivityAt()));
        return dto;
    }

    private Map<String, Object> toDetailedDto(Task task) {
        Map<String, Object> dto = toSummaryDto(task);
        dto.put("body_html", dialogTaskDisplayService.normalizeBodyHtml(task.getBodyHtml()));
        dto.put("creator", task.getCreator());

        var window = commentReads.read(task.getId(), null, com.example.panel.service.SharedWorkAccessService.current());
        dto.put("comments", window.items());
        dto.put("comments_has_more", window.hasMore());
        dto.put("comments_before_id", window.beforeId());
        List<TaskPerson> people = taskPersonRepository.findByTaskId(task.getId());
        dto.put("co", people.stream()
                .filter(person -> "co".equalsIgnoreCase(person.getRole()))
                .map(TaskPerson::getIdentity)
                .filter(StringUtils::hasText)
                .distinct()
                .toList());
        dto.put("watchers", people.stream()
                .filter(person -> "watcher".equalsIgnoreCase(person.getRole()))
                .map(TaskPerson::getIdentity)
                .filter(StringUtils::hasText)
                .distinct()
                .toList());

        List<Map<String, Object>> history = historyRepository.findByTaskIdOrderByAtDesc(task.getId()).stream()
                .map(h -> {
                    Map<String, Object> historyDto = new HashMap<>();
                    historyDto.put("id", h.getId());
                    historyDto.put("text", h.getText());
                    historyDto.put("at", formatDate(h.getAt()));
                    return historyDto;
                })
                .toList();
        dto.put("history", history);
        dto.put("tags", taskDomainFoundationService.listTags(task.getId()));
        dto.put("projects", taskDomainFoundationService.listProjects(task.getId()));
        dto.put("events", taskDomainFoundationService.listEvents(task.getId()));
        dto.put("incidents", incidentService.listIncidentSummariesForTask(task.getId()));
        return dto;
    }

    private String resolveSortField(String sortBy) {
        return switch (sortBy) {
            case "created_at" -> "createdAt";
            case "due_at" -> "dueAt";
            case "status" -> "status";
            case "assignee" -> "assignee";
            case "last_activity_at" -> "lastActivityAt";
            default -> "lastActivityAt";
        };
    }

    private OffsetDateTime parseClientDateTime(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        try {
            if (value.length() == 16) {
                return LocalDateTime.parse(value, LOCAL_DT).atOffset(ZoneOffset.UTC);
            }
            return OffsetDateTime.parse(value);
        } catch (Exception ex) {
            log.warn("Failed to parse client datetime '{}': {}", value, ex.getMessage());
            return null;
        }
    }

    private String formatDate(OffsetDateTime value) {
        return value != null ? value.toString() : null;
    }

    private void syncTaskPeople(Task task, String co, String watchers) {
        if (task == null || task.getId() == null) {
            return;
        }
        List<TaskPerson> existing = taskPersonRepository.findByTaskId(task.getId());
        if (!existing.isEmpty()) {
            taskPersonRepository.deleteAll(existing);
        }
        List<TaskPerson> fresh = new java.util.ArrayList<>();
        addTaskPeopleRole(fresh, task, "assignee", task.getAssignee());
        addTaskPeopleRole(fresh, task, "creator", task.getCreator());
        for (String identity : parseIdentityList(co)) {
            addTaskPeopleRole(fresh, task, "co", identity);
        }
        for (String identity : parseIdentityList(watchers)) {
            addTaskPeopleRole(fresh, task, "watcher", identity);
        }
        for (TaskPerson person : fresh) {
            // Preserve a previous binding, including NULL after deletion. A reused
            // username cannot inherit an unchanged participant's historical access.
            TaskPerson previous = existing.stream()
                    .filter(item -> item.getRole() != null && List.of("assignee", "co", "watcher").contains(item.getRole()))
                    .filter(item -> person.getIdentity().equals(item.getIdentity()))
                    .findFirst().orElse(null);
            person.setUserId(previous != null ? previous.getUserId()
                    : sharedAccess.taskParticipantAccount(person.getIdentity()));
        }
        if (!fresh.isEmpty()) {
            taskPersonRepository.saveAllAndFlush(fresh);
        }
    }

    private void addTaskPeopleRole(List<TaskPerson> target, Task task, String role, String identity) {
        if (target == null || task == null || !StringUtils.hasText(identity) || !StringUtils.hasText(role)) {
            return;
        }
        String trimmedIdentity = identity;
        if (trimmedIdentity.isEmpty()) {
            return;
        }
        boolean exists = target.stream().anyMatch(person ->
                role.equalsIgnoreCase(person.getRole())
                        && trimmedIdentity.equals(person.getIdentity()));
        if (exists) {
            return;
        }
        TaskPerson person = new TaskPerson();
        person.setTask(task);
        person.setRole(role);
        person.setIdentity(trimmedIdentity);
        target.add(person);
    }

    private Set<String> resolveTaskRecipients(Task task, String co, String watchers) {
        Set<String> recipients = new LinkedHashSet<>();
        if (task != null) {
            if (StringUtils.hasText(task.getAssignee())) {
                recipients.add(task.getAssignee());
            }
            if (StringUtils.hasText(task.getCreator())) {
                recipients.add(task.getCreator());
            }
            if (task.getId() != null) {
                taskPersonRepository.findByTaskId(task.getId()).stream()
                        .map(TaskPerson::getIdentity)
                        .filter(StringUtils::hasText)
                        .forEach(recipients::add);
            }
        }
        parseIdentityList(co).forEach(recipients::add);
        parseIdentityList(watchers).forEach(recipients::add);
        return recipients;
    }

    private List<String> parseIdentityList(String raw) {
        if (!StringUtils.hasText(raw)) {
            return List.of();
        }
        Set<String> values = new LinkedHashSet<>();
        String[] chunks = raw.split("[,;\\n]+");
        for (String chunk : chunks) {
            if (!StringUtils.hasText(chunk)) {
                continue;
            }
            String value = chunk.trim();
            if (!value.isEmpty()) {
                values.add(value);
            }
        }
        return values.stream().toList();
    }

    private String resolveActor(Authentication authentication, String fallback) {
        if (authentication != null && StringUtils.hasText(authentication.getName())) {
            return authentication.getName();
        }
        if (StringUtils.hasText(fallback)) {
            return fallback;
        }
        return null;
    }
}
