package org.postfly.mcp;

import org.postfly.audit.Acting;
import org.postfly.audit.Actor;
import org.postfly.auth.ApiKeyHolder;

/**
 * An AI agent that calls a tool of the MCP server, known by the API key that it sent. A tool runs
 * as it, so that what the tool changes is noted in the audit log as done by an agent through the
 * MCP server, and not as a request of the API with the same key.
 */
record McpAgent(ApiKeyHolder key) implements Acting {

    @Override
    public Actor actor() {
        return Actor.mcp(key.keyId(), key.prefix());
    }
}
