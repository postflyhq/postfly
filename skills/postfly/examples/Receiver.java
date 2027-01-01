import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * A receiver of Postfly's deliveries, in Java 22 or later, with nothing but the JDK:
 *
 * <pre>
 * POSTFLY_SIGNING_SECRET=&lt;the signing secret of the destination&gt; java Receiver.java
 * </pre>
 *
 * <p>It checks that each request comes from Postfly ({@code Postfly-Signature}), and does the work
 * of a delivery once, however often Postfly sends it ({@code Idempotency-Key}). What it rests on:
 * https://postfly.org/docs/deliveries#checking-that-a-request-comes-from-postfly and
 * https://postfly.org/docs/deliveries#handling-a-delivery-once
 */
public class Receiver {

    /** How old a signature may be, in seconds. A request that was recorded cannot be sent later. */
    static final long MAX_AGE_SECONDS = 300;

    private static final Pattern SECONDS = Pattern.compile("[0-9]{1,15}");

    /**
     * The keys of the deliveries that were handled. They are in memory in this example. Keep them
     * in your database, in the transaction that does the work: they then outlive a restart, and
     * work that fails leaves no key behind, so that the next attempt does it.
     */
    private static final Set<String> handled = new HashSet<>();

    public static void main(String[] args) throws IOException {
        String secret = System.getenv().getOrDefault("POSTFLY_SIGNING_SECRET", "");
        if (secret.isEmpty()) {
            System.err.println(
                    "Set POSTFLY_SIGNING_SECRET to the signing secret of the destination.");
            System.exit(1);
        }
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "3000"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", exchange -> handle(exchange, secret));
        server.start();
    }

    /**
     * Whether Postfly signed this body. The header is {@code t=<seconds>,v1=<hex>}: {@code v1} is
     * the HMAC-SHA256, in lower-case hex, of {@code t} as it stands in the header, a dot, and the
     * bytes of the body as they arrived, with the signing secret of the destination as the key.
     */
    static boolean isFromPostfly(String secret, String header, byte[] body, long nowSeconds) {
        String t = "";
        String v1 = "";
        for (String part : header == null ? new String[0] : header.split(",")) {
            int at = part.indexOf('=');
            if (at > 0 && part.substring(0, at).equals("t")) {
                t = part.substring(at + 1);
            } else if (at > 0 && part.substring(0, at).equals("v1")) {
                v1 = part.substring(at + 1);
            }
        }
        if (!SECONDS.matcher(t).matches()) {
            return false;
        }
        String expected;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            mac.update((t + ".").getBytes(StandardCharsets.US_ASCII));
            expected = HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
        boolean inTime = Math.abs(nowSeconds - Long.parseLong(t)) <= MAX_AGE_SECONDS;
        // MessageDigest.isEqual takes as long whatever the values are.
        return MessageDigest.isEqual(
                        expected.getBytes(StandardCharsets.US_ASCII),
                        v1.getBytes(StandardCharsets.UTF_8))
                && inTime;
    }

    /** The work of a delivery. Read the body and act on the event here, after the check. */
    static void work(String key, byte[] body) {
        System.out.println("handled " + key + " (" + body.length + " bytes)");
    }

    static void handle(HttpExchange exchange, String secret) throws IOException {
        // The body as it arrived, before anything parses it: the signature is of these bytes.
        byte[] body = exchange.getRequestBody().readAllBytes();
        Headers headers = exchange.getRequestHeaders();
        long now = System.currentTimeMillis() / 1000;

        if (!isFromPostfly(secret, headers.getFirst("Postfly-Signature"), body, now)) {
            answer(exchange, 401, "The signature does not match.");
            return;
        }
        // A test request from the page of the destination carries no event.
        if ("true".equals(headers.getFirst("Postfly-Test"))) {
            answer(exchange, 200, "The test request arrived.");
            return;
        }
        String key = headers.getFirst("Idempotency-Key");
        if (key == null || key.isEmpty()) {
            answer(exchange, 400, "The request has no Idempotency-Key.");
            return;
        }
        // One delivery at a time, so that two attempts of a delivery cannot both do its work.
        synchronized (handled) {
            if (handled.contains(key)) {
                answer(exchange, 200, "This delivery was handled before.");
                return;
            }
            try {
                work(key, body);
            } catch (RuntimeException e) {
                // An answer of 5xx, and Postfly tries the delivery again later.
                answer(exchange, 500, "The work failed.");
                return;
            }
            handled.add(key);
        }
        answer(exchange, 200, "Handled.");
    }

    private static void answer(HttpExchange exchange, int status, String text) throws IOException {
        byte[] data = (text + "\n").getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, data.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(data);
        }
    }
}
