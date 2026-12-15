package com.example.panel.service.integration;

/** Frozen non-secret post-registration messages; the parent binds owner, destination and credential. */
public record RegistrationNotice(String summaryBody, String legacyVkPrompt, String supportChatId, String tokenSha256, java.time.OffsetDateTime queuedAt, Long legacyVkRecipient) {
 public RegistrationNotice(String summaryBody,String legacyVkPrompt,String supportChatId,String tokenSha256,java.time.OffsetDateTime queuedAt){
  this(summaryBody,legacyVkPrompt,supportChatId,tokenSha256,queuedAt,null);
 }
}
