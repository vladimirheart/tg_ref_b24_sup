package com.example.supportbot.telegram;

import static org.assertj.core.api.Assertions.*;
import com.example.supportbot.service.PanelRuntimeConfigClient.*;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TelegramQuestionnaireMenuTest {
    private final String nonce="123456abcdef";
    private ChoiceCatalog catalog(int count) {
        return new ChoiceCatalog(1,55,"c".repeat(64),IntStream.rangeClosed(1,count).mapToObj(id->
                new Choice("BUSINESS",id,"b-"+id,"Бизнес "+id+"😀".repeat(100),"q-"+id,"a".repeat(64))).toList());
    }
    @ParameterizedTest @ValueSource(ints={1,8,9,100})
    void everyNativeReplyButtonResolvesToTheSameSavedBusiness(int count) {
        var catalog=catalog(count);var seen=new HashSet<Long>();
        for(int page=0;page<TelegramQuestionnaireMenu.pages(catalog);page++) {
            var keyboard=TelegramQuestionnaireMenu.keyboard(catalog,nonce,page);
            var serialized=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(keyboard);
            assertThat(serialized.path("keyboard").size()).isEqualTo(keyboard.getKeyboard().size());
            assertThat(serialized.path("one_time_keyboard").asBoolean()).isTrue();
            for(var row:serialized.path("keyboard")) for(var button:row)
                assertThat(TelegramQuestionnaireMenu.resolve(catalog,nonce,page,button.path("text").asText())).isPresent();
            assertThat(keyboard.getKeyboard()).hasSizeLessThanOrEqualTo(5);
            assertThat(TelegramQuestionnaireMenu.text(catalog,nonce,page).length()).isLessThan(2200);
            for(var row:keyboard.getKeyboard()) for(var button:row) {
                String text=button.getText();assertThat(text.length()).isLessThanOrEqualTo(96);
                var resolved=TelegramQuestionnaireMenu.resolve(catalog,nonce,page,text).orElseThrow();
                if(!resolved.page()) {seen.add(resolved.value());assertThat(text).startsWith(resolved.value()+". ");
                    assertThat(TelegramQuestionnaireMenu.resolve(catalog,nonce,TelegramQuestionnaireMenu.button(catalog,nonce,(int)resolved.value()-1))).contains(resolved);}
            }
        }
        assertThat(seen).hasSize(count);
    }
    @ParameterizedTest @ValueSource(strings={"Business 1","1","/business ffffffffffff 1","/business 123456abcdef 999",
            "/business 123456abcdef 9223372036854775808","Далее [ffffffffffff:page:1]","Далее [123456abcdef:page:99]"})
    void arbitraryOrOldTextCannotSelect(String text) {assertThat(TelegramQuestionnaireMenu.resolve(catalog(2),nonce,text)).isEmpty();}
    @Test void validManualCodeDoesNotTrustDisplayLabel() {
        assertThat(TelegramQuestionnaireMenu.resolve(catalog(2),nonce,"/business "+nonce+" 1")).contains(new TelegramQuestionnaireMenu.Action(false,1));
        assertThat(TelegramQuestionnaireMenu.resolve(catalog(2),nonce,"Forged label ["+nonce+":2]")).contains(new TelegramQuestionnaireMenu.Action(false,2));
    }
    @ParameterizedTest @ValueSource(strings={"empty","too-many","version","hash","duplicate","general"})
    void corruptCatalogsFailClosed(String kind) {
        var choices=new ArrayList<>(catalog(2).choices());
        switch(kind) {
            case "empty"->choices.clear();case "too-many"->choices=new ArrayList<>(catalog(101).choices());
            case "duplicate"->choices.set(1,choices.get(0));
            case "general"->choices.set(0,new Choice("GENERAL",1,"a","A","q-a","a".repeat(64)));
        }
        var menu=new ChoiceCatalog(kind.equals("version")?5:1,55,kind.equals("hash")?"bad":"c".repeat(64),choices);
        assertThatThrownBy(()->TelegramQuestionnaireMenu.validate(menu,nonce)).isInstanceOf(IllegalStateException.class);
    }
    @ParameterizedTest @ValueSource(ints={101,1000})
    void expandedPagesReachEveryChoiceAndTheFinalGeneralWithoutOversizedKeyboards(int count) throws Exception {
        var choices=new ArrayList<com.example.supportbot.service.PanelRuntimeConfigClient.Choice>();
        for(long id=1;id<count;id++)choices.add(new com.example.supportbot.service.PanelRuntimeConfigClient.Choice("BUSINESS",id,"b-"+id,"Business "+id,"q-"+id,"a".repeat(64),"b".repeat(64)));
        choices.add(new com.example.supportbot.service.PanelRuntimeConfigClient.Choice("GENERAL",(Long)null,"GENERAL","Без бизнеса","q-general","c".repeat(64),"d".repeat(64)));
        var menu=new ChoiceCatalog(4,55,"c".repeat(64),choices);String nonce="123456abcdef";var seen=new java.util.HashSet<Long>();int pages=(count+7)/8;
        for(int page=0;page<pages;page++) {
            var tree=new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(TelegramQuestionnaireMenu.keyboard(menu,nonce,page)).path("keyboard");assertThat(tree.size()).isLessThanOrEqualTo(5);assertThat(TelegramQuestionnaireMenu.text(menu,nonce,page).length()).isLessThan(2200);
            for(var row:tree)for(var button:row) {
                var action=TelegramQuestionnaireMenu.resolve(menu,nonce,page,button.path("text").asText()).orElseThrow();if(action.page()){assertThat(action.value()).isBetween(0L,(long)pages-1);continue;}
                if(action.general())seen.add(0L);else seen.add(action.value());
            }
        }
        assertThat(seen).hasSize(count).contains(0L,(long)count-1);
    }

}
