package org.postfly.delivery;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Why a delivery fails, as Postfly finds it from the attempts of the delivery and from the other
 * deliveries to its destination. No model writes any of it: the same attempts give the same
 * diagnosis, and the suggestions are a fixed list for each category.
 *
 * <p>Nothing in it comes from the destination: no words of its answers, and no value of their
 * headers. The words of the answers are at the attempts.
 *
 * @param attemptCount how many attempts the diagnosis goes by, the latest of which failed
 * @param category why the latest attempt failed, one of {@link FailureCategory}
 * @param summary what happened, in a sentence
 * @param scope {@code event} if the failure is about this delivery, such as its payload, and {@code
 *     destination} if everything to the destination fails
 * @param since when the failure began: the first attempt of this delivery that failed, or of the
 *     destination since its last success
 * @param lastSucceededAt when the latest delivery to the destination succeeded, or {@code null} if
 *     Postfly keeps none
 * @param evidence what the diagnosis goes by, in sentences
 * @param suggestions what to look at, for the category
 */
public record Diagnosis(
        UUID deliveryId,
        UUID destinationId,
        int attemptCount,
        @Schema(ref = Diagnosis.CATEGORY_SCHEMA) String category,
        String summary,
        @Schema(ref = Diagnosis.SCOPE_SCHEMA) String scope,
        Instant since,
        @Nullable Instant lastSucceededAt,
        List<String> evidence,
        List<String> suggestions) {

    /** The names that the OpenAPI document has the categories and the scopes under. */
    public static final String CATEGORY_SCHEMA = "FailureCategory";

    public static final String SCOPE_SCHEMA = "FailureScope";

    /** The failure is about this delivery: the destination takes others. */
    public static final String OF_THE_EVENT = "event";

    /** Everything to the destination fails. */
    public static final String OF_THE_DESTINATION = "destination";

    public Diagnosis {
        evidence = List.copyOf(evidence);
        suggestions = List.copyOf(suggestions);
    }
}
