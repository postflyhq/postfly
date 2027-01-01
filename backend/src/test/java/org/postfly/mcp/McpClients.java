package org.postfly.mcp;

import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.modern.client.transport.HttpClientMcpTransport;
import java.time.Duration;
import reactor.core.publisher.Mono;

/**
 * Clients of the MCP server of a Postfly of the tests, one for each era of the protocol, as the MCP
 * SDK makes them. Each one sends an API key with every request.
 */
final class McpClients {

    private McpClients() {}

    /** A client of the revisions that start with the handshake. It has made the handshake. */
    static io.modelcontextprotocol.client.McpSyncClient handshake(int port, String key) {
        HttpClientStreamableHttpTransport transport =
                HttpClientStreamableHttpTransport.builder("http://127.0.0.1:" + port)
                        .endpoint(McpServers.ENDPOINT)
                        .addHttpRequestCustomizer((request, method, endpoint, body, context) ->
                                request.header("Authorization", "Bearer " + key))
                        .build();
        io.modelcontextprotocol.client.McpSyncClient client =
                io.modelcontextprotocol.client.McpClient.sync(transport)
                        .requestTimeout(Duration.ofSeconds(20))
                        .build();
        client.initialize();
        return client;
    }

    /** A client of the latest revision, which has no handshake. */
    static io.modelcontextprotocol.modern.client.McpSyncClient latest(int port, String key) {
        HttpClientMcpTransport transport =
                HttpClientMcpTransport.builder("http://127.0.0.1:" + port + McpServers.ENDPOINT)
                        .requestCustomizer((request, headers, context) -> {
                            headers.set("Authorization", "Bearer " + key);
                            return Mono.empty();
                        })
                        .build();
        return io.modelcontextprotocol.modern.client.McpClient.sync(transport).build();
    }
}
