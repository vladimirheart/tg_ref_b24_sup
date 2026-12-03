package com.example.panel.controller;

import com.example.panel.passports.ObjectPassportService;
import com.example.panel.service.KnowledgeBaseService;
import com.example.panel.service.KnowledgeNoteLocationService;
import com.example.panel.service.KnowledgeNoteService;
import com.example.panel.service.NavigationService;
import com.example.panel.service.NotificationRoutingService;
import com.example.panel.service.PermissionService;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Controller
@RequestMapping("/knowledge-base/notes")
public class KnowledgeNoteController {

    private final KnowledgeNoteService knowledgeNoteService;
    private final KnowledgeNoteLocationService knowledgeNoteLocationService;
    private final KnowledgeBaseService knowledgeBaseService;
    private final ObjectPassportService objectPassportService;
    private final NavigationService navigationService;
    private final PermissionService permissionService;
    private final NotificationRoutingService notificationRoutingService;

    public KnowledgeNoteController(KnowledgeNoteService knowledgeNoteService,
                                   KnowledgeNoteLocationService knowledgeNoteLocationService,
                                   KnowledgeBaseService knowledgeBaseService,
                                   ObjectPassportService objectPassportService,
                                   NavigationService navigationService,
                                   PermissionService permissionService,
                                   NotificationRoutingService notificationRoutingService) {
        this.knowledgeNoteService = knowledgeNoteService;
        this.knowledgeNoteLocationService = knowledgeNoteLocationService;
        this.knowledgeBaseService = knowledgeBaseService;
        this.objectPassportService = objectPassportService;
        this.navigationService = navigationService;
        this.permissionService = permissionService;
        this.notificationRoutingService = notificationRoutingService;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE')")
    public String list(Authentication authentication, Model model) {
        navigationService.enrich(model, authentication);
        model.addAttribute("notes", knowledgeNoteService.listNotes());
        return "knowledge/notes";
    }

    @GetMapping("/new")
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE')")
    public String create(Authentication authentication, Model model) {
        populateEditor(authentication, model, emptyNote());
        return "knowledge/note-editor";
    }

    @GetMapping("/embedded/new")
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE') and hasAuthority('PAGE_DIALOGS')")
    public String createEmbedded(@RequestParam String context, Authentication authentication, Model model) {
        requireEditorContext(context);
        populateEditor(authentication, model, emptyNote());
        model.addAttribute("embeddedNoteEditor", true);
        model.addAttribute("noteEditorContext", context);
        return "knowledge/note-editor";
    }

    @PostMapping("/embedded")
    @org.springframework.web.bind.annotation.ResponseBody
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE') and hasAuthority('PAGE_DIALOGS')")
    public Map<String,Object> saveEmbedded(@RequestParam String context, @RequestParam String title,
            @RequestParam(name="body",required=false) String body,
            @RequestParam(name="customFieldKey",required=false) List<String> customFieldKeys,
            @RequestParam(name="customFieldValue",required=false) List<String> customFieldValues,
            @RequestParam(name="knowledgeArticleIds",required=false) List<Long> knowledgeArticleIds,
            @RequestParam(name="objectPassportIds",required=false) List<Long> objectPassportIds,
            @RequestParam(name="locationNames",required=false) List<String> locationNames,
            Authentication authentication) {
        requireEditorContext(context);
        long id = saveNote(null,title,body,customFieldKeys,customFieldValues,knowledgeArticleIds,objectPassportIds,locationNames,authentication);
        return Map.of("success",true,"noteId",Long.toString(id));
    }

    private static void requireEditorContext(String context) {
        if (context == null || !context.matches("[a-zA-Z0-9-]{16,80}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Некорректный контекст редактора");
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE')")
    public String edit(@PathVariable Long id, Authentication authentication, Model model) {
        KnowledgeNoteService.NoteDetails note = knowledgeNoteService.findNote(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Заметка не найдена"));
        populateEditor(authentication, model, note);
        return "knowledge/note-editor";
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE')")
    public String save(@RequestParam(name = "id", required = false) Long id,
                       @RequestParam String title,
                       @RequestParam(name = "body", required = false) String body,
                       @RequestParam(name = "customFieldKey", required = false) List<String> customFieldKeys,
                       @RequestParam(name = "customFieldValue", required = false) List<String> customFieldValues,
                       @RequestParam(name = "knowledgeArticleIds", required = false) List<Long> knowledgeArticleIds,
                       @RequestParam(name = "objectPassportIds", required = false) List<Long> objectPassportIds,
                       @RequestParam(name = "locationNames", required = false) List<String> locationNames,
                       Authentication authentication) {
        long noteId = saveNote(id,title,body,customFieldKeys,customFieldValues,knowledgeArticleIds,objectPassportIds,locationNames,authentication);
        return "redirect:/knowledge-base/notes/" + noteId;
    }

    private long saveNote(Long id,String title,String body,List<String> customFieldKeys,List<String> customFieldValues,
            List<Long> knowledgeArticleIds,List<Long> objectPassportIds,List<String> locationNames,Authentication authentication) {
        String actor = authentication != null ? authentication.getName() : null;
        boolean canLinkPassports = permissionService.hasAuthority(authentication, "PAGE_OBJECT_PASSPORTS");
        List<Long> passportLinkIds = canLinkPassports
            ? (objectPassportIds == null ? List.of() : objectPassportIds)
            : null;
        long noteId = knowledgeNoteLocationService.saveNote(
            id, title, body, customFieldKeys, customFieldValues,
            knowledgeArticleIds,
            passportLinkIds,
            locationNames,
            actor
        );
        String label = title != null && !title.isBlank() ? title.trim() : "без названия";
        notificationRoutingService.notify(
            "knowledge_base", "note_saved", Set.of(),
            (id == null ? "Создана заметка: " : "Обновлена заметка: ") + label,
            "/knowledge-base/notes/" + noteId,
            actor
        );
        return noteId;
    }

    @PostMapping("/{id}/delete")
    @PreAuthorize("hasAuthority('PAGE_KNOWLEDGE_BASE')")
    public String delete(@PathVariable long id, Authentication authentication) {
        knowledgeNoteService.delete(id);
        String actor = authentication != null ? authentication.getName() : null;
        notificationRoutingService.notify("knowledge_base", "note_deleted", Set.of(), "Удалена заметка #" + id, "/knowledge-base/notes", actor);
        return "redirect:/knowledge-base/notes";
    }

    private void populateEditor(Authentication authentication, Model model, KnowledgeNoteService.NoteDetails note) {
        navigationService.enrich(model, authentication);
        model.addAttribute("embeddedNoteEditor", false);
        model.addAttribute("noteEditorContext", "");
        model.addAttribute("note", note);
        model.addAttribute("articles", knowledgeBaseService.listArticles(authentication));
        boolean canLinkPassports = permissionService.hasAuthority(authentication, "PAGE_OBJECT_PASSPORTS");
        model.addAttribute("canLinkPassports", canLinkPassports);
        model.addAttribute("passports", canLinkPassports ? objectPassportService.listPassports() : List.of());
        model.addAttribute("selectedLocationNames", knowledgeNoteLocationService.loadLocationNames(note.id()));
        model.addAttribute("locationOptions", knowledgeNoteLocationService.listLocationOptions(note.id()));
    }

    private KnowledgeNoteService.NoteDetails emptyNote() {
        return new KnowledgeNoteService.NoteDetails(
            null, "", "", Map.of(), Set.of(), Set.of(), "", "", null, null
        );
    }
}
