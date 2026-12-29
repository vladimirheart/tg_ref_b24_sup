package com.example.panel.model.dialog;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class DialogProblemTextTest {
    @Test
    void legacyDescriptionsGetShortLabelAndParagraphsIncludingFlattenedRecords() {
        for (String separator : List.of(" ", "\n\n", "\r\n\r\n")) {
            var old = "Касса не работает" + separator + "Уточнение после ответов на вопросы:" + separator + "После перезапуска";
            assertThat(DialogProblemText.forDisplay(old))
                    .isEqualTo("Касса не работает\n\nУточнение:\nПосле перезапуска");
        }
    }

    @Test
    void normalAndQuestionnaireFreeDescriptionsAreUnchanged() {
        for (String plain : List.of("Касса не работает", "Первая строка\nВторая строка", "", "  ", "Описание\n\nУточнение:\nДетали")) {
            assertThat(DialogProblemText.forDisplay(plain)).isEqualTo(plain);
        }
        assertThat(DialogProblemText.forDisplay(null)).isNull();
    }

    @Test
    void listAndArchiveSerializeTheSameDescriptionWithoutChangingTechnicalIdentity() throws Exception {
        var mapper = new ObjectMapper();
        String old = "Описание\n\nУточнение после ответов на вопросы:\nДетали <script>";
        var item = mapper.readValue("{\"ticketId\":\" raw/id \",\"problem\":" + mapper.writeValueAsString(old) + "}", DialogListItem.class);
        var batch = new DialogPreviousHistoryBatch(" raw/id ", "20261215-003", "resolved", null, old, "tst", "telegram", "Telegram", List.of());
        for (Object value : List.of(item, batch)) {
            var json = mapper.readTree(mapper.writeValueAsString(value));
            assertThat(json.get("ticketId").asText()).isEqualTo(" raw/id ");
            assertThat(json.get("problem").asText()).isEqualTo("Описание\n\nУточнение:\nДетали <script>");
        }
        assertThat(item.problemSafe()).isEqualTo(batch.problem());
        assertThat(mapper.readTree(mapper.writeValueAsString(batch)).get("requestNumber").asText()).isEqualTo("20261215-003");
    }
}
