package com.example.panel.controller;

import com.example.panel.security.PanelAccessPolicy;
import com.example.panel.service.DialogRegisterReportService;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/settings/report-register")
@PreAuthorize("hasAuthority('PAGE_SETTINGS') and hasAuthority('PAGE_DIALOGS')")
public class DialogRegisterReportController {
    private final DialogRegisterReportService service;
    private final com.example.panel.service.DialogRegisterDeliveryService delivery;
    public DialogRegisterReportController(DialogRegisterReportService service, com.example.panel.service.DialogRegisterDeliveryService delivery) {
        this.service = service;this.delivery=delivery;
    }
    @GetMapping("/status")
    public ResponseEntity<java.util.Map<String,Object>> status() {
        PanelAccessPolicy.requireBlock("reporting");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(delivery.status());
    }
    @PostMapping("/preview")
    public ResponseEntity<DialogRegisterReportService.Register> preview(@RequestBody DialogRegisterReportService.Request request, Authentication actor) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(load(actor,request,true));
    }
    @PostMapping("/export")
    public ResponseEntity<byte[]> export(@RequestBody DialogRegisterReportService.Request request, Authentication actor) {
        var report = load(actor,request,false);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=appeals-"+report.from()+"-"+report.through()+".csv")
                .header("X-Content-Type-Options","nosniff")
                .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .body(DialogRegisterReportService.csv(report));
    }
    private DialogRegisterReportService.Register load(Authentication actor, DialogRegisterReportService.Request request, boolean preview) {
        PanelAccessPolicy.requireBlock("reporting");
        try { return service.load(actor,request,preview); }
        catch (IllegalArgumentException ex) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST,ex.getMessage(),ex); }
    }
}
