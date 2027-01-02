package org.postfly.destinations.guard;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Optional;
import org.postfly.common.Cidr;
import org.postfly.destinations.guard.AddressRules.Kind;

/**
 * Decides whether Postfly may send a request to a host. It stands between the URLs that people
 * enter as destinations and the network that Postfly runs in, so that a destination cannot be used
 * to reach what only Postfly can reach (server-side request forgery).
 *
 * <ul>
 *   <li>Link-local addresses and the other addresses of cloud instance services are never sent to.
 *       They serve credentials to whoever asks from inside.
 *   <li>Private, loopback and other addresses that are not on the public internet are sent to only
 *       if the settings allow private destinations.
 *   <li>If the settings have an allowlist, only what is on it is sent to.
 * </ul>
 *
 * <p>A host name is judged by the addresses it has right now, all of them. To keep that judgment
 * true, a request must go to one of the addresses that {@link Verdict.Allowed} carries, and not
 * look the name up again.
 */
public final class DestinationGuard {

    static final String ALLOW_PRIVATE_VARIABLE = "POSTFLY_DESTINATIONS_ALLOW_PRIVATE";

    // The words of the verdicts, which an attempt stores as what went wrong. Nothing else says
    // what the guard decided, so a diagnosis of the attempt asks for them (isBlocked).

    static final String NO_HOST = "The destination has no host.";

    static final String NOT_AN_ADDRESS = " is not a valid IP address.";

    static final String NOT_ALLOWED = " is not in " + Allowlist.VARIABLE + ".";

    static final String NEVER = ". Postfly never sends to such addresses.";

    static final String NOT_PRIVATE = ", and " + ALLOW_PRIVATE_VARIABLE + " is false.";

    private static final String UNRESOLVED_START = "The host name ";

    private static final String UNRESOLVED_END = " could not be resolved.";

    /** What the guard says about a host. */
    public sealed interface Verdict {

        /**
         * Requests may be sent, to these addresses.
         *
         * @param addresses the addresses of the host, each of them checked
         */
        record Allowed(List<InetAddress> addresses) implements Verdict {

            public Allowed {
                addresses = List.copyOf(addresses);
            }
        }

        /**
         * Nothing may be sent. Trying again does not help, as long as the host and the settings
         * stay as they are.
         *
         * @param reason why, as a sentence for the people who run Postfly
         */
        record Blocked(String reason) implements Verdict {}

        /**
         * The host name has no address right now. That can pass.
         *
         * @param reason what happened, as a sentence for the people who run Postfly
         */
        record Unresolved(String reason) implements Verdict {}
    }

    private final boolean allowPrivate;
    private final Allowlist allowlist;
    private final HostResolver resolver;

    DestinationGuard(boolean allowPrivate, Allowlist allowlist, HostResolver resolver) {
        this.allowPrivate = allowPrivate;
        this.allowlist = allowlist;
        this.resolver = resolver;
    }

    /**
     * @param host the host of a destination's URL: a name or an IP address. An IPv6 address can be
     *     in brackets, as it is in a URL.
     */
    public Verdict check(String host) {
        String name = host == null ? "" : withoutBrackets(Allowlist.normalized(host));
        if (name.isEmpty()) {
            return new Verdict.Blocked(NO_HOST);
        }
        Optional<InetAddress> literal = Cidr.address(name);
        List<InetAddress> addresses;
        if (literal.isPresent()) {
            addresses = List.of(literal.get());
        } else if (name.contains(":")) {
            return new Verdict.Blocked(name + NOT_AN_ADDRESS);
        } else {
            try {
                addresses = resolver.resolve(name);
            } catch (UnknownHostException e) {
                addresses = List.of();
            }
            if (addresses.isEmpty()) {
                return new Verdict.Unresolved(UNRESOLVED_START + name + UNRESOLVED_END);
            }
        }
        if (!allowlist.isEmpty() && !allowlist.has(name, addresses)) {
            return new Verdict.Blocked(name + NOT_ALLOWED);
        }
        for (InetAddress address : addresses) {
            AddressRules.Verdict verdict = AddressRules.classify(address);
            String subject =
                    literal.isPresent()
                            ? name + " is "
                            : name + " resolves to " + address.getHostAddress() + ", ";
            if (verdict.kind() == Kind.NEVER) {
                return new Verdict.Blocked(subject + verdict.what() + NEVER);
            }
            if (verdict.kind() == Kind.PRIVATE && !allowPrivate) {
                return new Verdict.Blocked(subject + verdict.what() + NOT_PRIVATE);
            }
        }
        return new Verdict.Allowed(addresses);
    }

    /**
     * Whether a text is the reason of a verdict that blocked a host ({@link Verdict.Blocked}), as
     * an attempt that the guard stopped stores it.
     */
    public static boolean isBlocked(String text) {
        return text.equals(NO_HOST)
                || text.endsWith(NOT_AN_ADDRESS)
                || text.endsWith(NOT_ALLOWED)
                || text.endsWith(NEVER)
                || text.endsWith(NOT_PRIVATE);
    }

    /**
     * Whether a text is the reason of a verdict that found no address for a host name ({@link
     * Verdict.Unresolved}), as an attempt that the guard stopped stores it.
     */
    public static boolean isUnresolved(String text) {
        return text.startsWith(UNRESOLVED_START) && text.endsWith(UNRESOLVED_END);
    }

    private static String withoutBrackets(String host) {
        return host.startsWith("[") && host.endsWith("]")
                ? host.substring(1, host.length() - 1)
                : host;
    }
}
