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
    private JsonNode node(String text) throws Exception { return json.readTree(text); }

    @Test
    void traversesAllSourcesAndChildrenUnderUnmatchedParentsWithoutDuplicates() throws Exception {
        var api = mock(NotionApiClient.class);
        when(api.list(anyString(),anyString(),any())).thenReturn(node("{\"results\":[]}"));
        when(api.list("token","/search",Map.of())).thenReturn(node("""
                {"results":[{"object":"page","id":"parent"},
                  {"object":"data_source","id":"source-a","parent":{"database_id":"database"}}]}
                """));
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
        assertThat(new NotionCatalogService(api).discover("token",""))
                .extracting(p->p.path("id").asText()).containsExactlyInAnyOrder("parent","child","article-a","article-b");
        verify(api).list("token","/data_sources/source-b/query",Map.of());
        verify(api,times(1)).list("token","/blocks/child/children",null);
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
}
