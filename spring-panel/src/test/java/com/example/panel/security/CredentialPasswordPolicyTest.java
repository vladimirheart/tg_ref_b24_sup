package com.example.panel.security;

import static org.assertj.core.api.Assertions.assertThat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CredentialPasswordPolicyTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"x", "12345678901", "            ", "\uD800longpassword"})
    void rejectsUnusableNewPasswords(String password) {
        assertThat(CredentialPasswordPolicy.error(password)).isNotEmpty();
    }

    @Test void countsUnicodeCodePointsWithoutTrimming() {
        assertThat(CredentialPasswordPolicy.error("🔑".repeat(11))).contains("12");
        assertThat(CredentialPasswordPolicy.error("🔑".repeat(12))).isEmpty();
        assertThat(CredentialPasswordPolicy.error(" pass phrase ")).isEmpty();
    }

    @Test void retainsTheBcryptByteBoundary() {
        assertThat(CredentialPasswordPolicy.error("a".repeat(72))).isEmpty();
        assertThat(CredentialPasswordPolicy.error("a".repeat(73))).contains("72");
        assertThat(CredentialPasswordPolicy.error("я".repeat(37))).contains("72");
    }
}
