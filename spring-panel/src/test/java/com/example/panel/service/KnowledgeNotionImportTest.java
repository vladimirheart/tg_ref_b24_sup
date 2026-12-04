package com.example.panel.service;

import com.example.panel.entity.KnowledgeArticle;
import com.example.panel.repository.KnowledgeArticleRepository;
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
    final ObjectMapper json=new ObjectMapper();
    final SharedConfigService shared=mock(SharedConfigService.class);
    final KnowledgeArticleRepository articles=mock(KnowledgeArticleRepository.class);
    final NotionTokenService tokens=mock(NotionTokenService.class);
    final NotionCatalogService catalog=mock(NotionCatalogService.class);
    final NotionApiClient api=mock(NotionApiClient.class);
    final JdbcTemplate jdbc=mock(JdbcTemplate.class);
    final KnowledgeBaseNotionService service=new KnowledgeBaseNotionService(shared,articles,null,null,json,tokens,catalog,api,jdbc,null);

    @BeforeEach void setup() throws Exception {
        when(shared.loadSettings()).thenReturn(Map.of("knowledge_base_config",Map.of("enabled",true,"authors",List.of("Egor"))));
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
        when(catalog.discover("test-token",null)).thenReturn(List.of(a,b,excluded));
        var result=service.importArticles();
        assertThat(result.totalPages()).isEqualTo(3);
        assertThat(result.created()).isEqualTo(2);
        verify(articles,times(2)).save(any());
        verify(api,never()).get("test-token","/pages/other/markdown");
    }

    @Test void doesNotOverwriteStoredArticleWithTruncatedContent() throws Exception {
        when(catalog.discover("test-token",null)).thenReturn(List.of(json.readTree("{\"id\":\"a\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}")));
        when(api.get("test-token","/pages/a/markdown")).thenReturn(json.readTree("{\"markdown\":\"partial\",\"truncated\":true}"));
        assertThatThrownBy(service::importArticles).hasMessageContaining("неполный текст");
        verify(articles,never()).save(any());
    }

    @Test void restoresTruncatedSubtreeAtItsOriginalPosition() throws Exception {
        when(catalog.discover("test-token",null)).thenReturn(List.of(json.readTree("{\"id\":\"a\",\"properties\":{\"Автор\":{\"type\":\"rich_text\",\"rich_text\":[{\"plain_text\":\"Egor\"}]}}}")));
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
        when(catalog.discover("test-token",null)).thenReturn(List.of(page));
        when(api.list("test-token","/pages/a/properties/people-property",null))
                .thenReturn(json.readTree("{\"results\":[{\"type\":\"people\",\"people\":{\"id\":\"target\",\"name\":\"Egor\"}}]}"));
        assertThat(service.importArticles().created()).isEqualTo(1);
        verify(api).list("test-token","/pages/a/properties/people-property",null);
    }
}
