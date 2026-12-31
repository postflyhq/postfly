package org.postfly.audit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What a test reads of the audit log: the entries that a request added, as they are stored. */
public final class AuditEntries {

    /** An entry, as the database has it. */
    public record Noted(
            String actorType,
            @Nullable String actorId,
            String action,
            @Nullable String targetId,
            String result,
            JsonNode details,
            String row) {}

    private final JdbcClient jdbc;
    private final Set<String> seen = new HashSet<>();

    public AuditEntries(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The entries that were added since the last time this was asked, the oldest first. */
    public List<Noted> added() {
        List<Noted> added = new ArrayList<>();
        jdbc.sql(
                        """
                        SELECT id::text, actor_type, actor_id::text, action, target_id::text,
                               result, details::text, row_to_json(a)::text AS row
                        FROM audit_log a ORDER BY at, id
                        """)
                .query((rows, number) -> {
                    if (seen.add(rows.getString("id"))) {
                        added.add(
                                new Noted(
                                        rows.getString("actor_type"),
                                        rows.getString("actor_id"),
                                        rows.getString("action"),
                                        rows.getString("target_id"),
                                        rows.getString("result"),
                                        JsonMapper.shared().readTree(rows.getString("details")),
                                        rows.getString("row")));
                    }
                    return null;
                })
                .list();
        return added;
    }

    /** The action that the handler of an operation names, as the audit log stores it. */
    public static String actionOf(RequestMappingHandlerMapping handlers, String operation) {
        List<HandlerMethod> found =
                handlers.getHandlerMethods().values().stream()
                        .filter(handler -> handler.getMethod().getName().equals(operation))
                        .toList();
        assertThat(found).as("the handler of %s", operation).hasSize(1);
        Audited audited = found.getFirst().getMethodAnnotation(Audited.class);
        return (audited == null ? AuditAction.READ : audited.value()).value();
    }
}
