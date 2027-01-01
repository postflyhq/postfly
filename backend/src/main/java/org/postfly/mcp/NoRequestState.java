package org.postfly.mcp;

import io.modelcontextprotocol.modern.server.McpRequestContext;
import io.modelcontextprotocol.modern.server.RequestStateCodec;
import org.jspecify.annotations.Nullable;

/**
 * The state of a request, which the server of the latest revision hands a client to send back when
 * a tool asks the client for more before it answers. No tool of Postfly asks for more, so there is
 * none, and a state that a client sends is refused, as one that expired.
 *
 * <p>The codec of the SDK would sign a state with a key that each process makes for itself, which
 * the instances that share a database do not share, and it warns about that at every start.
 */
final class NoRequestState implements RequestStateCodec {

    @Override
    public String seal(McpRequestContext context, String state) {
        throw new IllegalStateException("No tool of Postfly keeps a state between requests");
    }

    /** Refuses the state: the server answers that it is invalid or expired. */
    @Override
    public @Nullable String open(McpRequestContext context, String sealed) {
        return null;
    }
}
