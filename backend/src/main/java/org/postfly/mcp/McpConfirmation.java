package org.postfly.mcp;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;
import org.jspecify.annotations.Nullable;
import org.postfly.auth.ApiKey;
import org.postfly.destinations.Destination;

/**
 * The dry run of a bulk retry that an agent made ({@code bulk_retry}), which a call with its token
 * confirms: the failed deliveries that it found, for the key that made it and for its arguments.
 *
 * <p>Hibernate inserts a dry run and never updates it. A confirmation deletes it, by a statement of
 * {@link McpConfirmationRepository}, so that it confirms once.
 */
@Entity
@Immutable
@Table(name = "mcp_confirmations")
public class McpConfirmation {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    private String tokenHash;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "api_key_id")
    private ApiKey apiKey;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "destination_id")
    private Destination destination;

    private Instant failedFrom;

    private Instant failedTo;

    private UUID[] deliveryIds;

    private Instant createdAt;

    private Instant expiresAt;

    protected McpConfirmation() {}

    /**
     * @param tokenHash the SHA-256 of the token, in hexadecimal
     * @param failedFrom the first limit of the dry run, or {@code null}
     * @param failedTo the second one, or {@code null}
     * @param deliveryIds the failed deliveries that the dry run found
     */
    public McpConfirmation(
            String tokenHash,
            ApiKey apiKey,
            Destination destination,
            @Nullable Instant failedFrom,
            @Nullable Instant failedTo,
            List<UUID> deliveryIds,
            Instant createdAt,
            Instant expiresAt) {
        this.tokenHash = tokenHash;
        this.apiKey = apiKey;
        this.destination = destination;
        this.failedFrom = failedFrom;
        this.failedTo = failedTo;
        this.deliveryIds = deliveryIds.toArray(UUID[]::new);
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public UUID getId() {
        return id;
    }

    public String getTokenHash() {
        return tokenHash;
    }

    public ApiKey getApiKey() {
        return apiKey;
    }

    public Destination getDestination() {
        return destination;
    }

    public @Nullable Instant getFailedFrom() {
        return failedFrom;
    }

    public @Nullable Instant getFailedTo() {
        return failedTo;
    }

    public List<UUID> getDeliveryIds() {
        return List.of(deliveryIds);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
