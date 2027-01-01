package org.postfly.audit;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.postfly.common.Cursor;
import org.postfly.common.InvalidInputException;
import org.postfly.common.QueryParams;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** The audit log: who did what through the API, the newest first. */
@RestController
@RequestMapping("/api/audit-log")
class AuditController {

    static final String ACTOR_TYPE = "actorType";
    static final String ACTION = "action";
    static final String TARGET_TYPE = "targetType";
    static final String TARGET_ID = "targetId";
    static final String RESULT = "result";
    static final String OF_EVENT = "event";
    static final String FROM = "from";
    static final String TO = "to";
    static final String CURSOR = "cursor";
    static final String LIMIT = "limit";

    static final Set<String> PARAMETERS =
            Set.of(
                    ACTOR_TYPE,
                    ACTION,
                    TARGET_TYPE,
                    TARGET_ID,
                    RESULT,
                    OF_EVENT,
                    FROM,
                    TO,
                    CURSOR,
                    LIMIT);

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;

    private final AuditLog audit;

    AuditController(AuditLog audit) {
        this.audit = audit;
    }

    /**
     * An entry of the audit log.
     *
     * @param actorId the user or the key, or {@code null} for Postfly itself, and for a sign-in
     *     that failed for an address that no account has
     * @param actorLabel the email address of the user or the prefix of the key, or {@code null}
     *     where there is no id
     * @param targetType what kind of thing the entry is about, or {@code null} for a read
     * @param targetId the thing, or {@code null} if there is none: a thing that was not created, a
     *     URL that has no id, a read
     * @param details ids, counts and the names of fields
     */
    record AuditEntryView(
            UUID id,
            Instant at,
            @Schema(ref = AuditSchemas.ACTOR_TYPE) String actorType,
            @Nullable UUID actorId,
            @Nullable String actorLabel,
            @Schema(ref = AuditSchemas.ACTION) String action,
            @Schema(ref = AuditSchemas.TARGET_TYPE) @Nullable String targetType,
            @Nullable UUID targetId,
            @Schema(ref = AuditSchemas.RESULT) String result,
            @Schema(ref = AuditSchemas.DETAILS) JsonNode details) {}

    /**
     * @param nextCursor what to send as {@code cursor} for the entries that come next, or {@code
     *     null} if there are no more
     */
    record AuditEntryList(List<AuditEntryView> items, @Nullable String nextCursor) {}

    /**
     * The entries, the newest first, a page at a time.
     *
     * <ul>
     *   <li>{@code actorType}, {@code action}, {@code targetType}, {@code targetId}, {@code
     *       result}: for the entries with these values
     *   <li>{@code event}: for the entries about an event and about its deliveries
     *   <li>{@code from}, {@code to}: for the entries from the first moment on and before the
     *       second
     *   <li>{@code cursor}: the {@code nextCursor} of the page before, with the other parameters as
     *       they were
     *   <li>{@code limit}: how many entries a page has at most
     * </ul>
     */
    @GetMapping
    @Parameter(
            name = ACTOR_TYPE,
            in = ParameterIn.QUERY,
            schema = @Schema(ref = AuditSchemas.ACTOR_TYPE))
    @Parameter(name = ACTION, in = ParameterIn.QUERY, schema = @Schema(ref = AuditSchemas.ACTION))
    @Parameter(
            name = TARGET_TYPE,
            in = ParameterIn.QUERY,
            schema = @Schema(ref = AuditSchemas.TARGET_TYPE))
    @Parameter(
            name = TARGET_ID,
            in = ParameterIn.QUERY,
            schema = @Schema(type = "string", format = "uuid"))
    @Parameter(name = RESULT, in = ParameterIn.QUERY, schema = @Schema(ref = AuditSchemas.RESULT))
    @Parameter(
            name = OF_EVENT,
            in = ParameterIn.QUERY,
            schema = @Schema(type = "string", format = "uuid"))
    @Parameter(
            name = FROM,
            in = ParameterIn.QUERY,
            schema = @Schema(type = "string", format = "date-time"))
    @Parameter(
            name = TO,
            in = ParameterIn.QUERY,
            schema = @Schema(type = "string", format = "date-time"))
    @Parameter(name = CURSOR, in = ParameterIn.QUERY, schema = @Schema(type = "string"))
    @Parameter(
            name = LIMIT,
            in = ParameterIn.QUERY,
            schema =
                    @Schema(
                            type = "integer",
                            minimum = "1",
                            maximum = "" + MAX_LIMIT,
                            defaultValue = "" + DEFAULT_LIMIT))
    AuditEntryList listAuditLog(HttpServletRequest request) {
        QueryParams params = QueryParams.of(request, PARAMETERS);
        Integer limit = params.wholeNumber(LIMIT, 1, MAX_LIMIT);
        AuditLog.Page page =
                audit.page(
                        new AuditLog.Query(
                                oneOf(params, ACTOR_TYPE, ActorType.values(), ActorType::value),
                                oneOf(params, ACTION, AuditAction.values(), AuditAction::value),
                                oneOf(params, TARGET_TYPE, TargetType.values(), TargetType::value),
                                params.id(TARGET_ID),
                                oneOf(params, RESULT, AuditResult.values(), AuditResult::value),
                                params.id(OF_EVENT),
                                params.time(FROM),
                                params.time(TO),
                                cursor(params),
                                limit == null ? DEFAULT_LIMIT : limit));
        return new AuditEntryList(
                page.entries().stream().map(AuditController::viewOf).toList(),
                page.next() == null ? null : page.next().encode());
    }

    /**
     * @return the value, or {@code null} if the request does not have the parameter
     * @throws InvalidInputException if the value is none of these
     */
    private static <T> @Nullable String oneOf(
            QueryParams params, String name, T[] values, Function<T, String> valueOf) {
        String value = params.raw(name);
        List<String> taken = Arrays.stream(values).map(valueOf).toList();
        if (value != null && !taken.contains(value)) {
            throw new InvalidInputException(
                    name,
                    "The value of %s must be one of %s.".formatted(name, String.join(", ", taken)));
        }
        return value;
    }

    private static @Nullable Cursor cursor(QueryParams params) {
        String cursor = params.raw(CURSOR);
        if (cursor == null) {
            return null;
        }
        return Cursor.decode(cursor)
                .orElseThrow(() ->
                        new InvalidInputException(
                                CURSOR,
                                "The value of %s must be the nextCursor of the page before."
                                        .formatted(CURSOR)));
    }

    private static AuditEntryView viewOf(AuditEntry entry) {
        return new AuditEntryView(
                entry.getId(),
                entry.getAt(),
                entry.getActorType(),
                entry.getActorId(),
                entry.getActorLabel(),
                entry.getAction(),
                entry.getTargetType(),
                entry.getTargetId(),
                entry.getResult(),
                entry.getDetails());
    }
}
