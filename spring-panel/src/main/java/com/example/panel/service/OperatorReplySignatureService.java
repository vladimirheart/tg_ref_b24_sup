package com.example.panel.service;

import com.example.panel.entity.Channel;
import com.example.panel.repository.PanelUserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/** Provider-only presentation; never changes the stored message or authenticates an actor. */
@Service
public class OperatorReplySignatureService {
    private final PanelUserRepository users;
    private final ObjectMapper mapper;
    private final JdbcTemplate jdbc;

    public OperatorReplySignatureService(PanelUserRepository users, ObjectMapper mapper, JdbcTemplate jdbc) {
        this.users = users; this.mapper = mapper; this.jdbc = jdbc;
    }

    public boolean enabled(Channel channel) {
        if (channel == null || !StringUtils.hasText(channel.getDeliverySettings())) return false;
        try {
            var settings = mapper.readTree(channel.getDeliverySettings());
            if (settings == null) return false;
            var setting = settings.path("operator_signature_enabled");
            return setting.isBoolean() && setting.booleanValue();
        } catch (JsonProcessingException ex) { return false; }
    }

    public String sign(Channel channel, String operator, String message) {
        if (!enabled(channel) || !StringUtils.hasText(operator)) return message;
        var profile = users.findEmployeeProfile(operator);
        String name = profile.filter(p -> p.username() != null && p.username().equalsIgnoreCase(operator))
            .map(PanelUserRepository.EmployeeProfile::fullName).filter(StringUtils::hasText).orElse(operator);
        return format(name, message);
    }

    /** A frozen GENERAL actor must not borrow a replacement account's public name by login. */
    public String sign(Channel channel, long actorId, String operator, String message) {
        if (!enabled(channel) || !StringUtils.hasText(operator)) return message;
        var profile = users.findEmployeeProfile(actorId);
        String name = profile.filter(p -> Objects.equals(p.id(), actorId) && Objects.equals(p.username(), operator))
            .map(PanelUserRepository.EmployeeProfile::fullName).filter(StringUtils::hasText).orElse(operator);
        return format(name, message);
    }

    /** Editing changes the content, not the original staff author. */
    public String signExisting(Channel channel, Long recipient, String ticketId, Long providerMessageId, String message) {
        if (!enabled(channel)) return message;
        if (channel.getId() == null || recipient == null || providerMessageId == null || !StringUtils.hasText(ticketId)) {
            return format("Оператор", message);
        }
        var authors = jdbc.query("""
            SELECT original.actor_user_id AS author_id,
                   COALESCE(original.actor, history.sender_identity) AS author_login
              FROM chat_history history
              JOIN tickets owner ON owner.user_id=history.ticket_owner_user_id
               AND owner.ticket_id=history.ticket_id AND owner.channel_id=history.channel_id
              LEFT JOIN general_ticket_text_replies original ON original.chat_history_id=history.id
               AND original.ticket_user_id=owner.user_id AND original.ticket_id=owner.ticket_id
               AND original.ticket_public_id=owner.ticket_public_id AND original.channel_id=owner.channel_id
             WHERE history.ticket_id=? AND history.ticket_owner_user_id=? AND history.user_id=?
               AND history.channel_id=? AND history.tg_message_id=? AND history.deleted_at IS NULL
               AND history.sender IN ('operator','support','admin')
               AND (history.ticket_public_id IS NULL OR history.ticket_public_id=owner.ticket_public_id)
               AND NOT EXISTS (SELECT 1 FROM tickets collision
                                WHERE collision.ticket_id=owner.ticket_id AND collision.user_id<>owner.user_id)
             ORDER BY history.id DESC LIMIT 2
            """, (rs, row) -> new Author(rs.getObject("author_id", Long.class), rs.getString("author_login")),
            ticketId, recipient, recipient, channel.getId(), providerMessageId);
        if (authors.size() != 1 || !StringUtils.hasText(authors.get(0).login())) return format("Оператор", message);
        var author = authors.get(0);
        return author.id() == null ? sign(channel, author.login(), message) : sign(channel, author.id(), author.login(), message);
    }

    private static String format(String name, String message) {
        String label = name.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]+", " ").strip();
        if (!StringUtils.hasText(label)) label = "Оператор";
        return label + ":\n" + (message == null ? "" : message);
    }

    private record Author(Long id, String login) {}
}
