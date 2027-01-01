package org.postfly.mcp;

import java.util.Optional;
import java.util.UUID;
import org.postfly.common.ApiError;
import org.postfly.common.ApiException;
import org.postfly.delivery.DeliveryRepository;
import org.postfly.events.EventDeliveries;
import org.postfly.events.EventDeliveries.DeliveryView;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Finds one delivery, as the API shows the deliveries of an event: with its attempts, and the
 * headers of their answers as {@code RedactedHeaders} shows them. Two questions, one after the
 * other and with no transaction around them, so that a call holds one database connection at a
 * time.
 */
@Component
class DeliveryLookup {

    static final String NO_SUCH_DELIVERY_MESSAGE = "There is no delivery with this id.";

    private final DeliveryRepository deliveries;
    private final EventDeliveries ofEvents;

    DeliveryLookup(DeliveryRepository deliveries, EventDeliveries ofEvents) {
        this.deliveries = deliveries;
        this.ofEvents = ofEvents;
    }

    /** A delivery and the event that it delivers. */
    record Found(UUID eventId, DeliveryView delivery) {}

    /**
     * @throws ApiException if there is no delivery with this id, also when it was deleted between
     *     the two questions
     */
    Found find(UUID id) {
        // The id of the event is there without loading the event.
        UUID eventId =
                deliveries
                        .findById(id)
                        .map(delivery -> delivery.getEvent().getId())
                        .orElseThrow(DeliveryLookup::noSuchDelivery);
        Optional<DeliveryView> found =
                ofEvents.of(eventId).stream()
                        .filter(delivery -> delivery.id().equals(id))
                        .findFirst();
        return new Found(eventId, found.orElseThrow(DeliveryLookup::noSuchDelivery));
    }

    static ApiException noSuchDelivery() {
        return new ApiException(HttpStatus.NOT_FOUND, ApiError.NOT_FOUND, NO_SUCH_DELIVERY_MESSAGE);
    }
}
