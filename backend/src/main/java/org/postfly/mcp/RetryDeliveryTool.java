package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.id;
import static org.postfly.mcp.ToolSchemas.object;

import java.util.UUID;
import org.postfly.auth.ApiKeyScope;
import org.postfly.delivery.RedeliveryService;
import org.postfly.mcp.DeliveryRows.DeliveryRow;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code retry_delivery}: retries one failed delivery, as {@code POST /api/deliveries/{id}/retry}
 * does.
 */
@Component
class RetryDeliveryTool implements McpTool {

    static final String NAME = "retry_delivery";

    static final String DELIVERY_ID = "deliveryId";

    private static final Spec SPEC =
            new Spec(
                    NAME,
                    "Retry a delivery",
                    """
                    Sends a failed delivery again: stores a new delivery of the same webhook \
                    through the same connection, which the destination gets with its next \
                    attempt. A delivery is retried once: a delivery that did not fail, or that \
                    another delivery repeats already, is refused. For every failed delivery to a \
                    destination at once, call bulk_retry.\
                    """,
                    ApiKeyScope.WRITE,
                    new Hints(false, true, true),
                    object(fields(DELIVERY_ID, id("The id of the failed delivery.")), DELIVERY_ID));

    private final RedeliveryService redeliveries;

    RetryDeliveryTool(RedeliveryService redeliveries) {
        this.redeliveries = redeliveries;
    }

    /**
     * @param retriedId the delivery that was retried
     * @param retry the new delivery, which repeats it
     */
    record Retried(UUID retriedId, DeliveryRow retry) {}

    @Override
    public Spec spec() {
        return SPEC;
    }

    @Override
    public Answer call(JsonNode given) {
        UUID id = Arguments.of(given, SPEC.inputSchema()).requiredId(DELIVERY_ID);
        DeliveryRow retry =
                redeliveries
                        .retry(id)
                        .map(DeliveryRows::rowOf)
                        .orElseThrow(DeliveryLookup::noSuchDelivery);
        return new Answer(
                "The delivery was retried as delivery %s, which waits for its first attempt."
                        .formatted(retry.id()),
                new Retried(id, retry));
    }
}
