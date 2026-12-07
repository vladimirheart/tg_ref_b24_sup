package com.example.panel.controller;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.example.panel.service.*;
import com.example.panel.passports.ObjectPassportService;
import java.util.List;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(KnowledgeNoteController.class)
@Import(KnowledgeNoteEmbeddedWebMvcTest.MethodSecurity.class)
class KnowledgeNoteEmbeddedWebMvcTest {
 @TestConfiguration @EnableMethodSecurity static class MethodSecurity {
  @org.springframework.context.annotation.Bean
  org.springframework.security.web.SecurityFilterChain testSecurity(org.springframework.security.config.annotation.web.builders.HttpSecurity http)throws Exception{
   return http.authorizeHttpRequests(r->r.anyRequest().authenticated())
     .headers(h->h.frameOptions(f->f.disable())).build();
  }
 }
 @Autowired MockMvc mvc;
 @MockitoBean KnowledgeNoteService notes;
 @MockitoBean KnowledgeNoteLocationService locations;
 @MockitoBean KnowledgeBaseService articles;
 @MockitoBean ObjectPassportService passports;
 @MockitoBean NavigationService navigation;
 @MockitoBean PermissionService permissions;
 @MockitoBean NotificationRoutingService notifications;
 static final String CONTEXT="12345678-1234-1234-1234-123456789012";
 private org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor actor() {
  return user("operator").authorities(new SimpleGrantedAuthority("PAGE_DIALOGS"),new SimpleGrantedAuthority("PAGE_KNOWLEDGE_BASE"));
 }
 @Test void actualEditorReusesAllFieldsInSameOriginFrameAndCanBeCaptured()throws Exception{
  var result=mvc.perform(get("/knowledge-base/notes/embedded/new").param("context",CONTEXT).with(actor()))
   .andExpect(status().isOk()).andExpect(view().name("knowledge/note-editor"))
   .andExpect(header().string("X-Frame-Options","SAMEORIGIN")).andReturn();
  String html=result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  assertThat(html).contains("dialog-note-embedded","name=\"title\"","name=\"body\"","name=\"customFieldKey\"","name=\"customFieldValue\"",
    "name=\"knowledgeArticleIds\"","name=\"objectPassportIds\"","name=\"locationNames\"","data-note-photo-input","data-note-editor-close","/knowledge-base/notes/embedded","knowledge-note-embedded.js")
    .doesNotContain("sidebar-pinned","data-knowledge-tabs");
  String capture=System.getProperty("iguana.notes.capture");
  if(capture!=null){Path path=Path.of(capture);Files.createDirectories(path.getParent());Files.writeString(path,html);}
 }
 @Test void createPreservesAllFieldsAndPassportPermissionAndIgnoresForgedEditId()throws Exception{
  when(locations.saveNote(isNull(),anyString(),anyString(),anyList(),anyList(),anyList(),isNull(),anyList(),anyString())).thenReturn(42L);
  mvc.perform(post("/knowledge-base/notes/embedded").with(actor()).with(csrf())
    .param("context",CONTEXT).param("id","99").param("title","Заметка").param("body","Текст")
    .param("customFieldKey","Ключ").param("customFieldValue","Значение").param("knowledgeArticleIds","7","8").param("objectPassportIds","9").param("locationNames","Адлер"))
   .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true)).andExpect(jsonPath("$.noteId").value("42"));
  verify(locations).saveNote(null,"Заметка","Текст",List.of("Ключ"),List.of("Значение"),List.of(7L,8L),null,List.of("Адлер"),"operator");
 }
 @ParameterizedTest @ValueSource(strings={"PAGE_DIALOGS","PAGE_KNOWLEDGE_BASE"})
 void embeddedGetAndPostRequireBothAuthorities(String authority)throws Exception{
  var actor=user("operator").authorities(new SimpleGrantedAuthority(authority));
  mvc.perform(get("/knowledge-base/notes/embedded/new").param("context",CONTEXT).with(actor)).andExpect(status().isForbidden());
  mvc.perform(post("/knowledge-base/notes/embedded").param("context",CONTEXT).param("title","x").with(actor).with(csrf())).andExpect(status().isForbidden());
  verifyNoInteractions(locations);
 }
 @Test void embeddedWriteRequiresCsrf()throws Exception{
  mvc.perform(post("/knowledge-base/notes/embedded").param("context",CONTEXT).param("title","x").with(actor())).andExpect(status().isForbidden());
  verifyNoInteractions(locations);
 }
 @ParameterizedTest @ValueSource(strings={"","short","https://evil.test"})
 void invalidEditorContextCannotCreateOrRender(String context)throws Exception{
  mvc.perform(get("/knowledge-base/notes/embedded/new").param("context",context).with(actor())).andExpect(status().isBadRequest());
  mvc.perform(post("/knowledge-base/notes/embedded").param("context",context).param("title","x").with(actor()).with(csrf())).andExpect(status().isBadRequest());
  verifyNoInteractions(locations);
 }
 @Test void normalEditorStillUsesStandaloneFormAndFramingIsDenied()throws Exception{
  String html=mvc.perform(get("/knowledge-base/notes/new").with(user("operator").authorities(new SimpleGrantedAuthority("PAGE_KNOWLEDGE_BASE"))))
   .andExpect(status().isOk()).andExpect(header().string("X-Frame-Options","DENY")).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
  assertThat(html).contains("action=\"/knowledge-base/notes\"","sidebar-pinned").doesNotContain("data-note-editor-close","knowledge-note-embedded.js");
 }
}
