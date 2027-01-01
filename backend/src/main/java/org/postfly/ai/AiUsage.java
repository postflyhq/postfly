package org.postfly.ai;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.annotations.Immutable;

/**
 * How many requests Postfly sent to the model of its AI features on one day, in UTC, at all its
 * instances. A day without a request has no row.
 *
 * <p>SQL counts a request, and nothing else changes a row.
 */
@Entity
@Immutable
@Table(name = "ai_usage")
public class AiUsage {

    @Id private LocalDate day;

    private int requests;

    protected AiUsage() {}

    public AiUsage(LocalDate day, int requests) {
        this.day = day;
        this.requests = requests;
    }

    public LocalDate getDay() {
        return day;
    }

    public int getRequests() {
        return requests;
    }
}
