package org.postfly.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import org.postfly.common.ApiError;
import org.postfly.common.ApiErrorWriter;
import org.postfly.instance.PublicUrl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request to the MCP server from a page of a browser at another address than Postfly's
 * own ({@code POSTFLY_PUBLIC_URL}), with {@code 403}, as the transport of MCP asks, against DNS
 * rebinding. A browser says where a page is in the header {@code Origin}. A request without it,
 * such as one of an agent on the command line, goes on.
 *
 * <p>Like the other filters of the security, this is not a bean on purpose.
 */
final class McpOriginFilter extends OncePerRequestFilter {

    static final String ORIGIN_NOT_ALLOWED = "origin_not_allowed";

    static final String ORIGIN_NOT_ALLOWED_MESSAGE =
            "The MCP server does not answer a page at another address than Postfly's own.";

    private final String allowed;
    private final ApiErrorWriter errors;

    McpOriginFilter(PublicUrl publicUrl, ApiErrorWriter errors) {
        this.allowed = originOf(publicUrl.value());
        this.errors = errors;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null || isAllowed(origin)) {
            chain.doFilter(request, response);
            return;
        }
        errors.write(
                response,
                HttpStatus.FORBIDDEN,
                ApiError.of(ORIGIN_NOT_ALLOWED, ORIGIN_NOT_ALLOWED_MESSAGE));
    }

    private boolean isAllowed(String origin) {
        String sent = originOf(origin);
        return !sent.isEmpty() && sent.equals(allowed);
    }

    /**
     * An address as a browser writes it in {@code Origin}: the scheme, the host and the port, in
     * small letters and without the port that the scheme has anyway. Anything that is not such an
     * address, such as {@code null}, which a browser sends for a page that has no address, is
     * nothing that is allowed.
     */
    static String originOf(String address) {
        try {
            URI uri = new URI(address.strip());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return "";
            }
            String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            boolean usual =
                    port == -1
                            || (scheme.equals("http") && port == 80)
                            || (scheme.equals("https") && port == 443);
            return scheme
                    + "://"
                    + uri.getHost().toLowerCase(Locale.ROOT)
                    + (usual ? "" : ":" + port);
        } catch (URISyntaxException e) {
            return "";
        }
    }
}
