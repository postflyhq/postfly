package org.postfly.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postfly.IntegrationTest;
import org.postfly.TestAdmin;
import org.postfly.TestData;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.node.JsonNodeFactory;

/** What the audit log keeps, and of whom. */
@IntegrationTest
class AuditLogTests {

    private static final UUID SOME_ID = UUID.fromString("0193a6b2-7c1e-7000-8000-000000000001");

    @Autowired private AuditLog audit;

    @Autowired private TransactionTemplate transaction;

    @Autowired private MockMvcTester mvc;

    @Autowired private JdbcClient jdbc;

    @Autowired private TestData data;

    private AuditEntries entries;

    @BeforeEach
    @AfterEach
    void startOver() {
        data.deleteEverything();
        entries = new AuditEntries(jdbc);
    }

    /** No change without its entry, and no entry without its change. */
    @Test
    void entryGoesWithTheTransactionOfItsChange() {
        transaction.executeWithoutResult(tx -> {
            audit.ok(AuditAction.SOURCE_DELETE, SOME_ID);
            tx.setRollbackOnly();
        });

        assertThat(entries.added()).isEmpty();

        transaction.executeWithoutResult(tx -> audit.ok(AuditAction.SOURCE_DELETE, SOME_ID));

        assertThat(entries.added()).hasSize(1);
    }

    @Test
    void whatNoRequestAsksForIsDoneByPostflyItself() {
        audit.ok(AuditAction.SOURCE_DELETE, SOME_ID, Map.of("count", 2));

        List<AuditEntries.Noted> added = entries.added();
        assertThat(added).hasSize(1);
        AuditEntries.Noted entry = added.getFirst();
        assertThat(entry.actorType()).isEqualTo("system");
        assertThat(entry.actorId()).isNull();
        assertThat(entry.action()).isEqualTo("source.delete");
        assertThat(entry.targetId()).isEqualTo(SOME_ID.toString());
        assertThat(entry.result()).isEqualTo("ok");
        assertThat(entry.details()).hasToString("{\"count\":2}");
        assertThat(entry.row()).contains("\"target_type\":\"source\"", "\"actor_label\":null");
    }

    @Test
    void actionWithoutATargetIsAboutNothing() {
        assertThatThrownBy(() ->
                        new AuditEntry(
                                Actor.SYSTEM,
                                AuditAction.READ,
                                SOME_ID,
                                AuditResult.DENIED,
                                JsonNodeFactory.instance.objectNode(),
                                Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void signInThatFailsIsNotedWithTheAccountOfItsAddress() {
        TestAdmin.setUp(mvc);
        String admin = jdbc.sql("SELECT id::text FROM users").query(String.class).single();
        entries.added();

        assertThat(signIn(TestAdmin.EMAIL, "not the password of the admin"))
                .isEqualTo(HttpStatus.UNAUTHORIZED.value());

        List<AuditEntries.Noted> added = entries.added();
        assertThat(added).hasSize(1);
        AuditEntries.Noted entry = added.getFirst();
        assertThat(entry.action()).isEqualTo("user.sign_in");
        assertThat(entry.result()).isEqualTo("denied");
        assertThat(entry.actorType()).isEqualTo("user");
        assertThat(entry.actorId()).isEqualTo(admin);
        assertThat(entry.targetId()).isEqualTo(admin);
        assertThat(entry.row()).contains(TestAdmin.EMAIL);
    }

    /**
     * Noted too, so that it takes as long as a wrong password of an account. The address is not
     * kept: it is anything that somebody typed.
     */
    @Test
    void signInThatFailsForAnAddressWithoutAnAccountIsNotedWithoutTheAddress() {
        TestAdmin.setUp(mvc);
        entries.added();

        assertThat(signIn("eve@example.test", TestAdmin.PASSWORD))
                .isEqualTo(HttpStatus.UNAUTHORIZED.value());

        List<AuditEntries.Noted> added = entries.added();
        assertThat(added).hasSize(1);
        AuditEntries.Noted entry = added.getFirst();
        assertThat(entry.action()).isEqualTo("user.sign_in");
        assertThat(entry.result()).isEqualTo("denied");
        assertThat(entry.actorType()).isEqualTo("user");
        assertThat(entry.actorId()).isNull();
        assertThat(entry.targetId()).isNull();
        assertThat(entry.row()).doesNotContain("eve");
    }

    @Test
    void signOutWithoutASessionIsNotNoted() {
        TestAdmin.setUp(mvc);
        entries.added();

        assertThat(TestAdmin.withCsrfToken(mvc.post().uri("/api/auth/logout")))
                .hasStatus(HttpStatus.NO_CONTENT);

        assertThat(entries.added()).isEmpty();
    }

    /** What the URL has in the place of an id is anything that the caller wrote. */
    @Test
    void refusalNamesNoTargetWhereTheUrlHasNoId() {
        Cookie session = TestAdmin.setUp(mvc);
        String key = TestAdmin.createKey(mvc, session, "read");
        entries.added();

        assertThat(
                        mvc.patch()
                                .uri("/api/sources/not-an-id")
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .hasStatus(HttpStatus.FORBIDDEN);

        List<AuditEntries.Noted> added = entries.added();
        assertThat(added).hasSize(1);
        assertThat(added.getFirst().action()).isEqualTo("source.update");
        assertThat(added.getFirst().targetId()).isNull();
        assertThat(added.getFirst().details().get(AuditedRequests.OPERATION).stringValue())
                .isEqualTo("changeSource");
    }

    private int signIn(String email, String password) {
        return TestAdmin.withCsrfToken(mvc.post().uri("/api/auth/login"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, password))
                .exchange()
                .getResponse()
                .getStatus();
    }
}
