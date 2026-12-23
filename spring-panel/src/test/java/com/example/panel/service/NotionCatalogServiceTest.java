package com.example.panel.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NotionCatalogServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private static final String ROOT = "4c3bfdf0-7d81-47d5-b9ce-695e154a33f6";
    private JsonNode node(String text) throws Exception { return json.readTree(text); }

    @Test
    void traversesAllSourcesAndChildrenUnderUnmatchedParentsWithoutDuplicates() throws Exception {
        var api = mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get("token","/pages/"+ROOT)).thenReturn(node("{\"object\":\"page\",\"id\":\""+ROOT+"\"}"));
        when(api.list("token","/blocks/"+ROOT+"/children",null)).thenReturn(node("""
                {"results":[{"id":"parent","type":"child_page"}]}
                """));
        when(api.get("token","/pages/parent")).thenReturn(node("{\"object\":\"page\",\"id\":\"parent\"}"));
        String catalog = "e788ddac-a721-49c7-8fa9-2cf265b19a06";
        when(api.get("token","/pages/"+catalog)).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        when(api.get("token","/databases/"+catalog)).thenReturn(node("{\"object\":\"database\",\"id\":\"database\"}"));
        when(api.list("token","/blocks/parent/children",null)).thenReturn(node("""
                {"results":[{"id":"nested","type":"toggle","has_children":true}]}
                """));
        when(api.list("token","/blocks/nested/children",null)).thenReturn(node("""
                {"results":[{"id":"child","type":"child_page"}]}
                """));
        when(api.get("token","/pages/child")).thenReturn(node("{\"object\":\"page\",\"id\":\"child\"}"));
        when(api.get("token","/databases/database")).thenReturn(node("""
                {"object":"database","id":"database","data_sources":[{"id":"source-a"},{"id":"source-b"}]}
                """));
        for (String id : new String[]{"source-a","source-b"})
            when(api.get("token","/data_sources/"+id)).thenReturn(node("{\"object\":\"data_source\",\"id\":\""+id+"\",\"parent\":{\"database_id\":\"database\"}}"));
        when(api.list("token","/data_sources/source-a/query",Map.of())).thenReturn(node("{\"results\":[{\"object\":\"page\",\"id\":\"article-a\"}]}"));
        when(api.list("token","/data_sources/source-b/query",Map.of())).thenReturn(node("{\"results\":[{\"object\":\"page\",\"id\":\"article-b\"},{\"object\":\"page\",\"id\":\"child\"}]}"));
        assertThat(new NotionCatalogService(api).discover("token",ROOT+"\n"+catalog))
                .extracting(p->p.path("id").asText()).containsExactlyInAnyOrder(ROOT,"parent","child","article-a","article-b");
        verify(api).list("token","/data_sources/source-b/query",Map.of());
        verify(api,times(1)).list("token","/blocks/child/children",null);
        verify(api,never()).list(eq("token"),eq("/search"),any());
    }

    @Test
    void readsExplicitRootAbsentFromSearchAndIgnoresViewQueryId() throws Exception {
        var api = mock(NotionApiClient.class);
        String id = "4c3bfdf0-7d81-47d5-b9ce-695e154a33f6";
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get("token","/pages/"+id)).thenReturn(node("{\"object\":\"page\",\"id\":\""+id+"\"}"));
        var service = new NotionCatalogService(api);
        assertThat(service.discover("token","https://app.notion.com/p/"+id+"?v=11111111111111111111111111111111")).hasSize(1);
        assertThat(NotionCatalogService.rootIds(id+"\n"+id)).containsExactly(id);
    }

    @Test
    void doesNotReadTasksFromSearchParentsOrEmbeddedDatabases() throws Exception {
        var api = mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.list("token","/search",Map.of())).thenReturn(node("{\"results\":[{\"object\":\"page\",\"id\":\"task\"}]}"));
        when(api.get("token","/pages/"+ROOT)).thenReturn(node("{\"object\":\"page\",\"id\":\""+ROOT+"\",\"parent\":{\"type\":\"data_source_id\",\"data_source_id\":\"tasks-source\",\"database_id\":\"tasks-db\"}}"));
        when(api.list("token","/blocks/"+ROOT+"/children",null)).thenReturn(node("""
                {"results":[{"id":"embedded-tasks","type":"child_database"}]}
                """));
        for (String id : new String[]{"tasks-db","embedded-tasks"})
            when(api.get("token","/databases/"+id)).thenReturn(node("{\"object\":\"database\",\"id\":\""+id+"\",\"data_sources\":[]}"));
        assertThat(new NotionCatalogService(api).discover("token",ROOT))
                .extracting(p->p.path("id").asText()).containsExactly(ROOT);
        verify(api,never()).list(eq("token"),eq("/search"),any());
        verify(api,never()).get("token","/databases/tasks-db");
        verify(api,never()).get("token","/databases/embedded-tasks");
        verify(api,never()).list(eq("token"),eq("/data_sources/tasks-source/query"),any());
    }

    @Test
    void refusesEmptyScopeWithoutCallingNotion() throws Exception {
        var api = mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        assertThatThrownBy(()->new NotionCatalogService(api).discover("token",""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("каталог");
        verifyNoInteractions(api);
    }

    @Test
    void inaccessibleRootFailsBeforeAnyWorkspaceSearch() throws Exception {
        var api = mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get(anyString(),anyString())).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        assertThatThrownBy(()->new NotionCatalogService(api).discover("token",ROOT))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("каталог").hasMessageContaining(ROOT);
        verify(api,never()).list(anyString(),anyString(),any());
    }

    @Test
    void selectedDataSourceIncludesSiblingSourcesInItsCatalogOnly() throws Exception {
        var api = mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get("token","/pages/"+ROOT)).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        when(api.get("token","/databases/"+ROOT)).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        var source=node("{\"object\":\"data_source\",\"id\":\""+ROOT+"\",\"parent\":{\"database_id\":\"knowledge-db\"}}");
        when(api.get("token","/data_sources/"+ROOT)).thenReturn(source);
        when(api.get("token","/databases/knowledge-db")).thenReturn(node("{\"object\":\"database\",\"id\":\"knowledge-db\",\"data_sources\":[{\"id\":\""+ROOT+"\"},{\"id\":\"sibling\"}]}"));
        when(api.get("token","/data_sources/sibling")).thenReturn(node("{\"object\":\"data_source\",\"id\":\"sibling\"}"));
        when(api.list("token","/data_sources/sibling/query",Map.of())).thenReturn(node("{\"results\":[{\"object\":\"page\",\"id\":\"article\"}]}"));
        assertThat(new NotionCatalogService(api).discover("token",ROOT))
                .extracting(p->p.path("id").asText()).containsExactly("article");
        verify(api,times(1)).list("token","/data_sources/"+ROOT+"/query",Map.of());
        verify(api,never()).list(eq("token"),eq("/search"),any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void syncedCopyReadsOriginalAndDoesNotDiscoverForeignPages(boolean hasChildren) throws Exception {
        var api=mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get("token","/pages/"+ROOT)).thenReturn(node("{\"object\":\"page\",\"id\":\""+ROOT+"\"}"));
        when(api.list("token","/blocks/"+ROOT+"/children",null)).thenReturn(node("{\"results\":[{\"id\":\"copy\",\"type\":\"synced_block\",\"has_children\":"+hasChildren+",\"synced_block\":{\"synced_from\":{\"block_id\":\"original\"}}},{\"id\":\"own-page\",\"type\":\"child_page\"}]}"));
        when(api.list("token","/blocks/copy/children",null)).thenThrow(new NotionApiClient.ApiException(404,"object_not_found"));
        when(api.list("token","/blocks/original/children",null)).thenReturn(node("""
                {"results":[{"id":"foreign-page","type":"child_page"},
                  {"id":"nested","type":"toggle","has_children":true},
                  {"id":"cycle","type":"synced_block","has_children":true,"synced_block":{"synced_from":{"block_id":"original"}}}]}
                """));
        when(api.list("token","/blocks/nested/children",null)).thenReturn(node("{\"results\":[{\"id\":\"another-foreign-page\",\"type\":\"child_page\"}]}"));
        when(api.get("token","/pages/own-page")).thenReturn(node("{\"object\":\"page\",\"id\":\"own-page\"}"));
        assertThat(new NotionCatalogService(api).discover("token",ROOT))
                .extracting(p->p.path("id").asText()).containsExactly(ROOT,"own-page");
        verify(api,never()).list("token","/blocks/copy/children",null);
        verify(api,times(1)).list("token","/blocks/original/children",null);
        verify(api,never()).get("token","/pages/foreign-page");
        verify(api,never()).get("token","/pages/another-foreign-page");
    }

    @Test
    void syncedOriginalInSelectedPageStillDiscoversItsChildrenAfterCopy() throws Exception {
        var api=mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get("token","/pages/"+ROOT)).thenReturn(node("{\"object\":\"page\",\"id\":\""+ROOT+"\"}"));
        when(api.list("token","/blocks/"+ROOT+"/children",null)).thenReturn(node("""
                {"results":[{"id":"copy","type":"synced_block","has_children":true,"synced_block":{"synced_from":{"block_id":"original"}}},
                  {"id":"original","type":"synced_block","has_children":true,"synced_block":{"synced_from":null}}]}
                """));
        when(api.list("token","/blocks/original/children",null)).thenReturn(node("{\"results\":[{\"id\":\"own-page\",\"type\":\"child_page\"}]}"));
        when(api.get("token","/pages/own-page")).thenReturn(node("{\"object\":\"page\",\"id\":\"own-page\"}"));
        assertThat(new NotionCatalogService(api).discover("token",ROOT))
                .extracting(p->p.path("id").asText()).containsExactly(ROOT,"own-page");
        verify(api,times(1)).get("token","/pages/own-page");
    }

    @Test
    void unsupportedBlockDoesNotHideSupportedSiblingPages() throws Exception {
        var api=mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.get("token","/pages/"+ROOT)).thenReturn(node("{\"object\":\"page\",\"id\":\""+ROOT+"\"}"));
        when(api.list("token","/blocks/"+ROOT+"/children",null)).thenReturn(node("""
                {"results":[{"id":"ai","type":"unsupported","unsupported":{"block_type":"ai_block"},"has_children":true},
                  {"id":"own-page","type":"child_page"}]}
                """));
        when(api.list("token","/blocks/ai/children",null)).thenThrow(new NotionApiClient.ApiException(400,"validation_error"));
        when(api.get("token","/pages/own-page")).thenReturn(node("{\"object\":\"page\",\"id\":\"own-page\"}"));
        assertThat(new NotionCatalogService(api).discover("token",ROOT))
                .extracting(p->p.path("id").asText()).containsExactly(ROOT,"own-page");
        verify(api,never()).list("token","/blocks/ai/children",null);
    }
}
