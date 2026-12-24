package com.example.panel.service;

import com.example.panel.entity.KnowledgeArticle;
import com.example.panel.repository.KnowledgeArticleRepository;
import com.example.panel.repository.KnowledgeArticleFileRepository;
import com.example.panel.storage.AttachmentService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class KnowledgeNotionImportTest {
    static final String SOURCE="4c3bfdf0-7d81-47d5-b9ce-695e154a33f6";
    final ObjectMapper json=new ObjectMapper();
    final SharedConfigService shared=mock(SharedConfigService.class);
    final KnowledgeArticleRepository articles=mock(KnowledgeArticleRepository.class);
    final NotionTokenService tokens=mock(NotionTokenService.class);
    final NotionCatalogService catalog=mock(NotionCatalogService.class);
    final NotionApiClient api=mock(NotionApiClient.class);
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final KnowledgeBaseNotionService service=new KnowledgeBaseNotionService(shared,articles,null,null,json,tokens,catalog,api,jdbc,null);

    @BeforeEach void setup() throws Exception {
        when(shared.loadSettings()).thenReturn(Map.of("knowledge_base_config",Map.of("enabled",true,"source_url",SOURCE,"authors",List.of("Egor"))));
        when(tokens.load()).thenReturn("test-token");
        when(jdbc.queryForList("SELECT id FROM knowledge_sections WHERE code = 'general'",Long.class)).thenReturn(List.of(7L));
        when(articles.findFirstByExternalSourceAndExternalId(anyString(),anyString())).thenReturn(Optional.empty());
        when(articles.save(any())).thenAnswer(invocation->{KnowledgeArticle article=invocation.getArgument(0);assertThat(article.getSectionId()).isEqualTo(7L);article.setId(42L);return article;});
        when(api.get(anyString(),anyString())).thenReturn(json.readTree("{\"markdown\":\"Article content\",\"truncated\":false,\"unknown_block_ids\":[]}"));
    }

    @Test void importsMatchingAuthorsAcrossCatalogsIncludingStandalonePagesAndAssignsSection() throws Exception {
        var a=json.readTree("""
                {"id":"a","properties":{"Name":{"type":"title","title":[{"plain_text":"A"}]},"Автор":{"type":"rich_text","rich_text":[{"plain_text":"Egor"}]}}}
                """);
        var b=json.readTree("""
                {"id":"b","created_by":{"id":"user","name":"Egor"},"properties":{"Name":{"type":"title","title":[{"plain_text":"B"}]}}}
                """);
        var excluded=json.readTree("""
                {"id":"other","properties":{"Автор":{"type":"rich_text","rich_text":[{"plain_text":"Another author"}]}}}
                """);
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(a,b,excluded));
        var result=service.importArticles();
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.created()).isEqualTo(2);
        verify(articles,times(2)).save(any());
        verify(api,never()).get("test-token","/pages/other/markdown");
    }

    @Test void doesNotOverwriteStoredArticleWithTruncatedContent() throws Exception {
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(json.readTree("{\"id\":\"a\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}")));
        when(api.get("test-token","/pages/a/markdown")).thenReturn(json.readTree("{\"markdown\":\"partial\",\"truncated\":true}"));
        assertThatThrownBy(service::importArticles).hasMessageContaining("неполный текст");
        verify(articles,never()).save(any());
    }

    @Test void restoresTruncatedSubtreeAtItsOriginalPosition() throws Exception {
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(json.readTree("{\"id\":\"a\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}")));
        when(api.get("test-token","/pages/a/markdown")).thenReturn(json.readTree("{\"markdown\":\"Before <unknown url=\\\"https://www.notion.so/block-id\\\"/> After\",\"truncated\":true,\"unknown_block_ids\":[\"block-id\"]}"));
        when(api.get("test-token","/pages/block-id/markdown")).thenReturn(json.readTree("{\"markdown\":\"Complete\",\"truncated\":false}"));
        service.importArticles();
        var saved=org.mockito.ArgumentCaptor.forClass(KnowledgeArticle.class);
        verify(articles).save(saved.capture());
        assertThat(saved.getValue().getContent()).isEqualTo("Before Complete After");
    }

    @Test void findsAuthorBeyondFirstPropertyPage() throws Exception {
        var page=json.createObjectNode().put("id","a");
        var author=page.putObject("properties").putObject("Автор").put("id","people-property").put("type","people");
        var people=author.putArray("people");
        for(int i=0;i<25;i++)people.addObject().put("id","user-"+i).put("name","Other "+i);
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.list("test-token","/pages/a/properties/people-property",null))
                .thenReturn(json.readTree("{\"results\":[{\"type\":\"people\",\"people\":{\"id\":\"target\",\"name\":\"Egor\"}}]}"));
        assertThat(service.importArticles().created()).isEqualTo(1);
        verify(api).list("test-token","/pages/a/properties/people-property",null);
    }

    @Test void doesNotTreatDatabaseRecordCreatorAsArticleAuthor() throws Exception {
        when(shared.loadSettings()).thenReturn(Map.of("knowledge_base_config",Map.of(
                "enabled",true,"source_url",SOURCE,"authors",List.of("Egor"),"author_property","Кто делал")));
        var databaseRow=json.readTree("""
                {"id":"task","parent":{"type":"data_source_id","data_source_id":"tasks"},
                 "created_by":{"id":"user","name":"Egor"},"properties":{}}
                """);
        var legacyRow=json.readTree("""
                {"id":"service-record","parent":{"type":"database_id","database_id":"legacy"},
                 "created_by":{"id":"user","name":"Egor"},"properties":{}}
                """);
        var standalone=json.readTree("""
                {"id":"article","parent":{"type":"page_id","page_id":"catalog"},
                 "created_by":{"id":"user","name":"Egor"},"properties":{}}
                """);
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(databaseRow,legacyRow,standalone));
        var result=service.importArticles();
        assertThat(result.created()).isEqualTo(1);
        verify(api,never()).get("test-token","/pages/task/markdown");
        verify(api,never()).get("test-token","/pages/service-record/markdown");
        verify(api).get("test-token","/pages/article/markdown");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"book","link","screencast"})
    void importsAllKnowledgeMaterialTypesBySelectedAuthors(String type) {
        var page=json.createObjectNode().put("id","material");
        var properties=page.putObject("properties");
        properties.putObject("Автор").put("type","rich_text").putArray("rich_text").addObject().put("plain_text","Egor");
        properties.putObject("Type").put("type","multi_select").putArray("multi_select").addObject().put("name",type);
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        assertThat(service.importArticles().created()).isEqualTo(1);
    }

    @Test void repeatedImportUpdatesSameArticleAndKeepsItsSection() throws Exception {
        var page=json.readTree("{\"id\":\"existing\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        var existing=new KnowledgeArticle();existing.setId(42L);existing.setSectionId(99L);
        when(articles.findFirstByExternalSourceAndExternalId("notion","existing")).thenReturn(Optional.of(existing));
        doAnswer(invocation->invocation.getArgument(0)).when(articles).save(any());
        for(int i=0;i<2;i++){
            var result=service.importArticles();
            assertThat(result.created()).isZero();assertThat(result.updated()).isEqualTo(1);
        }
        assertThat(existing.getSectionId()).isEqualTo(99L);
        verify(articles,times(2)).save(same(existing));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"people","relation"})
    void usesActualAuthorPropertyForDatabaseRecords(String type) throws Exception {
        when(shared.loadSettings()).thenReturn(Map.of("knowledge_base_config",Map.of(
                "enabled",true,"source_url",SOURCE,"authors",List.of("Egor"),"author_property","Кто делал")));
        var page=json.createObjectNode().put("id","article");
        page.putObject("parent").put("type","data_source_id").put("data_source_id","knowledge");
        page.putObject("created_by").put("id","someone-else").put("name","Different creator");
        var author=page.putObject("properties").putObject("Кто делал").put("type",type).putArray(type).addObject().put("id","person");
        if(type.equals("people"))author.put("name","Egor");
        else when(api.get("test-token","/pages/person")).thenReturn(json.readTree("{\"properties\":{\"Name\":{\"type\":\"title\",\"title\":[{\"plain_text\":\"Egor\"}]}}}"));
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        assertThat(service.importArticles().created()).isEqualTo(1);
        var saved=org.mockito.ArgumentCaptor.forClass(KnowledgeArticle.class);
        verify(articles).save(saved.capture());
        assertThat(saved.getValue().getAuthor()).isEqualTo("Egor");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings={"child_database","child_page"})
    void attachmentCollectionDoesNotCrossArticleOrDatabaseBoundaries(String type) throws Exception {
        var files=mock(KnowledgeArticleFileRepository.class);
        var importer=new KnowledgeBaseNotionService(shared,articles,files,mock(AttachmentService.class),json,tokens,catalog,api,jdbc,null);
        var page=json.readTree("{\"id\":\"article\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.list("test-token","/blocks/article/children",null)).thenReturn(json.readTree("{\"results\":[{\"id\":\"excluded\",\"type\":\""+type+"\",\"has_children\":true}]}"));
        when(api.list("test-token","/blocks/excluded/children",null)).thenReturn(json.readTree("{\"results\":[]}"));
        assertThat(importer.importArticles().created()).isEqualTo(1);
        verify(api,never()).list("test-token","/blocks/excluded/children",null);
    }

    @Test void attachmentCollectionStillReadsNestedBlocksOfTheSelectedArticle() throws Exception {
        var files=mock(KnowledgeArticleFileRepository.class);
        var importer=new KnowledgeBaseNotionService(shared,articles,files,mock(AttachmentService.class),json,tokens,catalog,api,jdbc,null);
        var page=json.readTree("{\"id\":\"article\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.list("test-token","/blocks/article/children",null)).thenReturn(json.readTree("{\"results\":[{\"id\":\"nested\",\"type\":\"toggle\",\"has_children\":true}]}"));
        when(api.list("test-token","/blocks/nested/children",null)).thenReturn(json.readTree("{\"results\":[]}"));
        assertThat(importer.importArticles().created()).isEqualTo(1);
        verify(api).list("test-token","/blocks/nested/children",null);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void attachmentCollectionReadsSyncedOriginalWithoutCrossingChildPages(boolean hasChildren) throws Exception {
        var files=mock(KnowledgeArticleFileRepository.class);
        var importer=new KnowledgeBaseNotionService(shared,articles,files,mock(AttachmentService.class),json,tokens,catalog,api,jdbc,null);
        var page=json.readTree("{\"id\":\"article\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.list("test-token","/blocks/article/children",null)).thenReturn(json.readTree("{\"results\":[{\"id\":\"copy\",\"type\":\"synced_block\",\"has_children\":"+hasChildren+",\"synced_block\":{\"synced_from\":{\"block_id\":\"original\"}}}]}"));
        when(api.list("test-token","/blocks/copy/children",null)).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        when(api.list("test-token","/blocks/original/children",null)).thenReturn(json.readTree("""
                {"results":[{"id":"foreign-page","type":"child_page","has_children":true},
                  {"id":"tasks","type":"child_database","has_children":true},
                  {"id":"nested","type":"toggle","has_children":true},
                  {"id":"cycle","type":"synced_block","has_children":true,"synced_block":{"synced_from":{"block_id":"original"}}}]}
                """));
        when(api.list("test-token","/blocks/nested/children",null)).thenReturn(json.readTree("{\"results\":[]}"));
        assertThat(importer.importArticles().created()).isEqualTo(1);
        verify(api,never()).list("test-token","/blocks/copy/children",null);
        verify(api,times(1)).list("test-token","/blocks/original/children",null);
        verify(api).list("test-token","/blocks/nested/children",null);
        verify(api,never()).list("test-token","/blocks/foreign-page/children",null);
        verify(api,never()).list("test-token","/blocks/tasks/children",null);
    }

    @Test void importsFullMarkdownWithoutEnumeratingUnsupportedBlockChildren() throws Exception {
        var files=mock(KnowledgeArticleFileRepository.class);
        var importer=new KnowledgeBaseNotionService(shared,articles,files,mock(AttachmentService.class),json,tokens,catalog,api,jdbc,null);
        var page=json.readTree("{\"id\":\"article\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.list("test-token","/blocks/article/children",null)).thenReturn(json.readTree("""
                {"results":[{"id":"ai","type":"unsupported","unsupported":{"block_type":"ai_block"},"has_children":true},
                  {"id":"nested","type":"toggle","has_children":true}]}
                """));
        when(api.list("test-token","/blocks/ai/children",null)).thenThrow(new NotionApiClient.ApiException(400,"validation_error"));
        when(api.list("test-token","/blocks/nested/children",null)).thenReturn(json.readTree("{\"results\":[]}"));
        assertThat(importer.importArticles().created()).isEqualTo(1);
        var saved=org.mockito.ArgumentCaptor.forClass(KnowledgeArticle.class);
        verify(articles).save(saved.capture());
        assertThat(saved.getValue().getContent()).isEqualTo("Article content");
        verify(api,never()).list("test-token","/blocks/ai/children",null);
        verify(api).list("test-token","/blocks/nested/children",null);
    }

    @Test void unknownUnsupportedMarkdownStillFailsBeforeSaving() throws Exception {
        var page=json.readTree("{\"id\":\"article\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.get("test-token","/pages/article/markdown")).thenReturn(json.readTree("{\"markdown\":\"Partial <unknown url=\\\"https://www.notion.so/ai\\\"/>\",\"truncated\":false,\"unknown_block_ids\":[\"ai\"]}"));
        when(api.get("test-token","/pages/ai/markdown")).thenThrow(new NotionApiClient.ApiException(400,"validation_error"));
        assertThatThrownBy(service::importArticles).isInstanceOf(IllegalStateException.class).hasMessageContaining("HTTP 400");
        verify(articles,never()).save(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void unavailableAuthorIsExcludedWithoutAbortingKnownAuthors(boolean peopleProperty) throws Exception {
        var missing=json.createObjectNode().put("id","unknown-a");
        if(peopleProperty) missing.putObject("properties").putObject("Автор").put("type","people")
                .putArray("people").addObject().put("id","unavailable-user");
        else missing.putObject("created_by").put("id","unavailable-user");
        var second=missing.deepCopy().put("id","unknown-b");
        var known=json.readTree("{\"id\":\"known\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(missing,second,known));
        when(api.get("test-token","/users/unavailable-user")).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        var result=service.importArticles();
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.created()).isEqualTo(1);
        verify(api,times(1)).get("test-token","/users/unavailable-user");
        verify(api,never()).get("test-token","/pages/unknown-a/markdown");
        verify(api,never()).get("test-token","/pages/unknown-b/markdown");
        verify(api).get("test-token","/pages/known/markdown");
    }

    @Test void missingUserReadCapabilityStillAbortsImport() throws Exception {
        var page=json.readTree("{\"id\":\"article\",\"created_by\":{\"id\":\"user\"}}");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.get("test-token","/users/user")).thenThrow(new NotionApiClient.ApiException(403,"restricted_resource"));
        assertThatThrownBy(service::importArticles).hasMessageContaining("HTTP 403");
        verify(articles,never()).save(any());
    }

    @Test void deduplicatesRotatingSignedAttachmentUrls(@org.junit.jupiter.api.io.TempDir java.nio.file.Path temp) throws Exception {
        String base="https://files.notion.so/book.pdf?X-Amz-Signature=";
        var page=json.readTree("{\"id\":\"article\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}");
        page.withObject("/properties").putObject("Files").put("type","files").putArray("files").addObject()
                .put("name","Book.pdf").put("type","file").putObject("file").put("url",base+"property");
        when(catalog.discover("test-token",SOURCE)).thenReturn(List.of(page));
        when(api.get("test-token","/pages/article/markdown")).thenReturn(json.createObjectNode()
                .put("markdown","[book]("+base+"markdown)").put("truncated",false));
        when(api.list("test-token","/blocks/article/children",null)).thenReturn(json.readTree(
                "{\"results\":[{\"id\":\"file\",\"type\":\"pdf\",\"pdf\":{\"type\":\"file\",\"file\":{\"url\":\""+base+"block\"}}}]}"));
        var downloader=mock(NotionAttachmentDownloader.class);
        when(downloader.download(anyString())).thenAnswer(inv->{
            var file=java.nio.file.Files.createTempFile(temp,"download-",".pdf");java.nio.file.Files.writeString(file,"pdf");
            return new NotionAttachmentDownloader.Download(java.net.http.HttpHeaders.of(Map.of(),(k,v)->true),java.nio.file.Files.newInputStream(file),file);
        });
        var files=mock(KnowledgeArticleFileRepository.class);var media=mock(AttachmentService.class);
        when(media.storeImportedKnowledgeBaseFileFromPath(anyString(),anyString(),anyString(),any(java.nio.file.Path.class)))
                .thenAnswer(inv->new AttachmentService.AttachmentUploadMetadata(inv.getArgument(1),inv.getArgument(0),inv.getArgument(2),3L,java.time.OffsetDateTime.now()));
        var importer=new KnowledgeBaseNotionService(shared,articles,files,media,json,tokens,catalog,api,jdbc,downloader);
        assertThat(importer.importArticles().created()).isEqualTo(1);
        verify(downloader,times(1)).download(base+"markdown");
        verify(files,times(1)).save(any());
        var saved=org.mockito.ArgumentCaptor.forClass(com.example.panel.entity.KnowledgeArticleFile.class);
        verify(files).save(saved.capture());assertThat(saved.getValue().getOriginalName()).isEqualTo("Book.pdf");
    }
}
