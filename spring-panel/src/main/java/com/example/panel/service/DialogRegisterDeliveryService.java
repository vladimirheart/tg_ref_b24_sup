package com.example.panel.service;

import com.example.panel.repository.ChannelRepository;
import com.example.panel.security.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.*;
import java.nio.file.Files;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/** Durable claims commit before report generation and HTTP. No outer transaction spans either. */
@Service
public class DialogRegisterDeliveryService {
    private final JdbcTemplate jdbc;
    private final SharedConfigService shared;
    private final ObjectMapper json;
    private final DialogRegisterReportService reports;
    private final ChannelRepository channels;
    private final DialogReplyTransportService transport;
    private final UserDetailsService users;
    private final BusinessAccessService access;

    public DialogRegisterDeliveryService(JdbcTemplate jdbc, SharedConfigService shared, ObjectMapper json,
            DialogRegisterReportService reports, ChannelRepository channels, DialogReplyTransportService transport,
            UserDetailsService users, BusinessAccessService access) {
        this.jdbc=jdbc;this.shared=shared;this.json=json;this.reports=reports;this.channels=channels;
        this.transport=transport;this.users=users;this.access=access;
    }
    @org.springframework.beans.factory.annotation.Autowired
    public DialogRegisterDeliveryService(JdbcTemplate jdbc, SharedConfigService shared, ObjectMapper json,
            DialogRegisterReportService reports, ChannelRepository channels, DialogReplyTransportService transport,
            org.springframework.beans.factory.ObjectProvider<UserDetailsService> users, BusinessAccessService access) {
        this(jdbc,shared,json,reports,channels,transport,users.getIfAvailable(),access);
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> current() {
        Object raw=shared.loadSettings().get("reporting_config");
        return raw instanceof Map<?,?> ? (Map<String,Object>)raw : Map.of();
    }
    public void tick() {
        var config=current();
        if (ReportScheduleConfig.FORMAT.equals(config.get("format")) && Boolean.TRUE.equals(config.get("enabled"))) {
            var due=ReportScheduleConfig.due(config,Instant.now());
            if (!due.isBefore(Instant.parse(text(config,"activated_at")))) enqueue(config,due);
        }
        // A crash during generation is safe to retry; an interrupted send has an unknown provider result.
        jdbc.update("UPDATE scheduled_dialog_register_delivery SET status='pending',claimed_at=NULL WHERE status='preparing' AND claimed_at<CURRENT_TIMESTAMP-interval '15 minutes'");
        jdbc.update("UPDATE scheduled_dialog_register_delivery SET status='unknown',finished_at=CURRENT_TIMESTAMP,error='Процесс прерван во время отправки. Проверьте получателя перед повтором.' WHERE status='sending' AND claimed_at<CURRENT_TIMESTAMP-interval '15 minutes'");
        for (int i=0;i<3;i++) if(!dispatchOne())break;
    }
    public void enqueue(Map<String,Object> config,Instant due) {
        try {
            jdbc.update("INSERT INTO scheduled_dialog_register_delivery(revision,scheduled_for,config_json) VALUES(?,?,CAST(? AS jsonb)) ON CONFLICT(revision,scheduled_for) DO NOTHING",
                    UUID.fromString(text(config,"revision")),Timestamp.from(due),json.writeValueAsString(config));
        } catch(com.fasterxml.jackson.core.JsonProcessingException ex) { throw new IllegalArgumentException("Не удалось прочитать шаблон реестра.",ex); }
    }
    private record Job(long id,Map<String,Object> config,Instant due,int attempts) {}
    public boolean dispatchOne() {
        List<Job> jobs=jdbc.query("""
                UPDATE scheduled_dialog_register_delivery SET status='preparing',claimed_at=CURRENT_TIMESTAMP,attempts=attempts+1
                 WHERE id=(SELECT id FROM scheduled_dialog_register_delivery WHERE status='pending' AND next_attempt_at<=CURRENT_TIMESTAMP
                     ORDER BY next_attempt_at,id FOR UPDATE SKIP LOCKED LIMIT 1)
                 RETURNING id,config_json::text,scheduled_for,attempts
                """,(rs,n)-> {
                    try { return new Job(rs.getLong(1),json.readValue(rs.getString(2),new TypeReference<Map<String,Object>>(){}),rs.getTimestamp(3).toInstant(),rs.getInt(4)); }
                    catch(IOException ex) { throw new IllegalArgumentException("Повреждён шаблон реестра.",ex); }
                });
        if(jobs.isEmpty())return false;
        Job job=jobs.getFirst();boolean sending=false;
        try {
            if(!sameRevision(job.config())) { finish(job.id(),"cancelled","Шаблон отключён или изменён.",null);return true; }
            Authentication actor=actor(job.config());
            Set<Long> captured=scope(actor,job.config());
            var request=new DialogRegisterReportService.Request(Integer.parseInt(text(job.config(),"period_days")),
                    ReportScheduleConfig.nullableLong(job.config().get("business_id")),text(job.config(),"status"));
            var report=reports.load(actor,request,false,job.due().atZone(DialogRegisterReportService.ZONE).toLocalDate().minusDays(1));
            var channel=channels.findById(Long.parseLong(text(job.config(),"channel_id"))).orElseThrow(()->new IllegalArgumentException("Бот доставки удалён."));
            if(!"telegram".equalsIgnoreCase(channel.getPlatform()) || !Boolean.TRUE.equals(channel.getActive()))
                throw new IllegalArgumentException("Автоотправка поддерживает активных Telegram-ботов.");
            byte[] bytes=DialogRegisterReportService.csv(report);
            String filename="appeals-"+report.from()+"-"+report.through()+".csv";
            jdbc.update("UPDATE scheduled_dialog_register_delivery SET status='sending' WHERE id=? AND status='preparing'",job.id());
            sending=true;
            var result=transport.sendTelegramDocumentGuarded(channel,Long.valueOf(text(job.config(),"recipient_user")),
                    new CsvFile(filename,bytes),"Реестр обращений · "+report.from()+" — "+report.through()+" · "+report.total()+" строк",()->{
                        try { return sameRevision(job.config()) && captured.equals(scope(actor(job.config()),job.config()))
                                && channels.findById(channel.getId()).filter(c->Boolean.TRUE.equals(c.getActive()) && "telegram".equalsIgnoreCase(c.getPlatform())).isPresent(); }
                        catch(RuntimeException denied) { return false; }
                    });
            if(result.success())finish(job.id(),"sent",null,result.telegramMessageId());
            else if(Integer.valueOf(429).equals(result.httpStatus()) && job.attempts()<5) {
                long delay=Math.max(30,Math.min(86400,Objects.requireNonNullElse(result.retryAfterSeconds(),60L)));
                jdbc.update("UPDATE scheduled_dialog_register_delivery SET status='pending',error=?,next_attempt_at=?,claimed_at=NULL WHERE id=?",
                        result.error(),Timestamp.from(Instant.now().plusSeconds(delay)),job.id());
            } else {
                boolean unknown=result.httpStatus()==null || result.httpStatus()>=500;
                finish(job.id(),unknown?"unknown":"failed",MessagingErrorParser.safe(result.error()),null);
            }
        } catch(RuntimeException ex) {
            String message=ex instanceof org.springframework.dao.DataAccessException
                    ? "Не удалось сформировать реестр: ошибка обращения к БД." : MessagingErrorParser.safe(ex.getMessage());
            if(!sending && ex instanceof org.springframework.dao.TransientDataAccessException && job.attempts()<5)
                jdbc.update("UPDATE scheduled_dialog_register_delivery SET status='pending',error=?,next_attempt_at=CURRENT_TIMESTAMP+interval '2 minutes',claimed_at=NULL WHERE id=?",message,job.id());
            else finish(job.id(),sending?"unknown":"failed",message,null);
        }
        return true;
    }
    private Authentication actor(Map<String,Object> config) {
        if(users==null)throw new AccessDeniedException("Проверка прав автора шаблона недоступна.");
        var details=users.loadUserByUsername(text(config,"owner_username"));
        if(!(details instanceof PanelUserPrincipal p) || !p.isEnabled() || !p.isAccountNonLocked()
                || p.getUserId()!=Long.parseLong(text(config,"owner_id")) || !p.getUsername().equals(text(config,"owner_username")))
            throw new AccessDeniedException("Автор шаблона недоступен.");
        Authentication result=new UsernamePasswordAuthenticationToken(p,"",p.getAuthorities());
        if(!PanelAccessPolicy.has(result,"PAGE_SETTINGS") || !PanelAccessPolicy.has(result,"PAGE_DIALOGS") || !PanelAccessPolicy.canEdit(result,"reporting"))
            throw new AccessDeniedException("У автора шаблона больше нет прав на автоотчёты или диалоги.");
        return result;
    }
    private Set<Long> scope(Authentication actor,Map<String,Object> config) {
        Long selected=ReportScheduleConfig.nullableLong(config.get("business_id"));
        return access.requireSelectedBusiness(((PanelUserPrincipal)actor.getPrincipal()).getUserId(), selected==null?
                BusinessAccessService.AllAccessibleBusinesses.INSTANCE:new BusinessAccessService.OneBusiness(selected)).businessIds();
    }
    private boolean sameRevision(Map<String,Object> snapshot) {
        var current=current();return Boolean.TRUE.equals(current.get("enabled"))
                && ReportScheduleConfig.FORMAT.equals(current.get("format")) && Objects.equals(current.get("revision"),snapshot.get("revision"));
    }
    private void finish(long id,String status,String error,Long providerId) {
        jdbc.update("UPDATE scheduled_dialog_register_delivery SET status=?,error=?,provider_message_id=?,finished_at=CURRENT_TIMESTAMP WHERE id=?",status,error,providerId,id);
    }
    public Map<String,Object> status() {
        var config=current();
        List<Map<String,Object>> rows=jdbc.query("SELECT status,error,scheduled_for,finished_at,attempts FROM scheduled_dialog_register_delivery ORDER BY id DESC LIMIT 1",(rs,n)->{
            Map<String,Object> row=new LinkedHashMap<>();row.put("status",rs.getString(1));row.put("error",rs.getString(2));
            row.put("scheduled_for",rs.getString(3));row.put("finished_at",rs.getString(4));row.put("attempts",rs.getInt(5));return row;
        });
        return Map.of("configured",ReportScheduleConfig.FORMAT.equals(config.get("format")),"enabled",Boolean.TRUE.equals(config.get("enabled")),"last",rows);
    }
    private static String text(Map<String,Object> map,String key) { return ReportScheduleConfig.text(map.get(key)); }
    private record CsvFile(String filename,byte[] content) implements MultipartFile {
        public String getName(){return "document";} public String getOriginalFilename(){return filename;}
        public String getContentType(){return "text/csv";} public boolean isEmpty(){return content.length==0;}
        public long getSize(){return content.length;} public byte[] getBytes(){return content.clone();}
        public InputStream getInputStream(){return new ByteArrayInputStream(content);}
        public void transferTo(File dest) throws IOException {Files.write(dest.toPath(),content);}
    }
}
