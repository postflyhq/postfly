package org.postfly.mcp;

import static org.postfly.mcp.ToolSchemas.anyObject;
import static org.postfly.mcp.ToolSchemas.fields;
import static org.postfly.mcp.ToolSchemas.object;
import static org.postfly.mcp.ToolSchemas.oneOf;
import static org.postfly.mcp.ToolSchemas.text;
import static org.postfly.mcp.ToolSchemas.truth;

import java.util.Arrays;
import java.util.Set;
import org.postfly.auth.ApiKeyScope;
import org.postfly.common.JsonFields;
import org.postfly.common.Names;
import org.postfly.instance.PublicUrl;
import org.postfly.sources.DedupeMode;
import org.postfly.sources.Source;
import org.postfly.sources.SourceService;
import org.postfly.sources.SourceSlug;
import org.postfly.sources.verify.VerifierRegistry;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * {@code create_source}: creates a source, as {@code POST /api/sources} does, with every field of
 * the API but its secret. A tool takes no secret: the secret of a source is set in the web UI.
 */
@Component
class CreateSourceTool implements McpTool {

    static final String NAME = "create_source";

    /** The name of the verifier that checks no signature. */
    static final String NO_VERIFIER = "none";

    private final SourceService sources;
    private final PublicUrl publicUrl;
    private final Spec spec;

    CreateSourceTool(SourceService sources, PublicUrl publicUrl, VerifierRegistry verifiers) {
        this.sources = sources;
        this.publicUrl = publicUrl;
        this.spec =
                new Spec(
                        NAME,
                        "Create a source",
                        """
                        Creates a source: a URL that takes webhooks from one sender, such as \
                        Stripe or GitHub. It answers the URL to give the sender. A verifier \
                        checks the signature of each webhook with the secret of the source, which \
                        is set in the web UI of Postfly: no tool takes or gives a secret, and \
                        until the secret is set, a source with a verifier refuses every webhook. \
                        Connect it to a destination with create_connection.\
                        """,
                        ApiKeyScope.WRITE,
                        new Hints(false, false, false),
                        object(
                                fields(
                                        "name",
                                        text("What the source is called.", Names.MAX),
                                        "slug",
                                        text(
                                                "The last part of its URL, of lowercase letters,"
                                                        + " digits and hyphens. Left out, Postfly"
                                                        + " makes a random one.",
                                                SourceSlug.MAX_LENGTH),
                                        "verifier",
                                        oneOf(
                                                "What checks the signature of its webhooks: the"
                                                        + " one of the sender, hmac for another"
                                                        + " one, or none.",
                                                verifiers.names().stream().sorted().toList()),
                                        "verifierConfig",
                                        anyObject(
                                                "The options of the verifier, for hmac: the"
                                                        + " header, the algorithm and the encoding"
                                                        + " of the signature."),
                                        "dedupeMode",
                                        oneOf(
                                                "How a webhook that was sent twice is known.",
                                                Arrays.stream(DedupeMode.values())
                                                        .map(DedupeMode::dbValue)
                                                        .toList()),
                                        "dedupeHeader",
                                        text(
                                                "The header that a webhook is known by, with the"
                                                        + " dedupeMode header.",
                                                100),
                                        "enabled",
                                        truth("Whether it takes webhooks. true if left out.")),
                                "name",
                                "verifier"));
    }

    @Override
    public Spec spec() {
        return spec;
    }

    @Override
    public Answer call(JsonNode given) {
        Set<String> taken = ToolSchemas.propertiesOf(spec.inputSchema());
        Source source = sources.create(JsonFields.of(given, taken));
        OverviewTool.SourceRow row = OverviewTool.rowOf(publicUrl, source);
        String secret =
                source.getVerifier().equals(NO_VERIFIER)
                        ? ""
                        : " It refuses every webhook until its secret is set in the web UI.";
        return new Answer(
                "The source %s was created. Its webhooks go to %s.%s"
                        .formatted(row.name(), row.ingestUrl(), secret),
                row);
    }
}
