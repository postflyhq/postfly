package org.postfly.connections;

import java.util.List;
import java.util.UUID;

/**
 * What filter rules make of the most recent events of a source.
 *
 * @param evaluated how many events the rules were held against
 * @param matched how many of them match every rule, and would be delivered
 * @param sampleMatchedIds the ids of the most recent events that match, up to {@value
 *     FilterPreview#SAMPLE_IDS}, the most recent first
 * @param sampleUnmatchedIds the ids of the most recent events that do not match, and would be
 *     filtered, in the same way
 */
public record FilterPreviewView(
        int evaluated, int matched, List<UUID> sampleMatchedIds, List<UUID> sampleUnmatchedIds) {}
