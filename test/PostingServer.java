import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** A local website whose paths choose the kind of posting: closed, gone, broken, or ok. Others use the status. */
final class PostingServer {
    private static final String POSTING = """
            <html><head><script type="application/ld+json">{"@type": "JobPosting", "title": "Platform engineer",
            "datePosted": "2026-01-05", "jobLocationType": "TELECOMMUTE", "hiringOrganization": {"name": "Acme"},
            "jobLocation": {"address": {"addressLocality": "Athens", "addressRegion": "Attica"}},
            "baseSalary": {"currency": "EUR", "value": {"minValue": 30000, "maxValue": 40000, "unitText": "YEAR"}}
            }</script></head><body>Apply now</body></html>""";
    private static final String CLOSED = "<html><body>This position has been filled.</body></html>";

    final AtomicInteger visits = new AtomicInteger();
    volatile int status = 200;
    volatile int delay;
    private final int port;

    PostingServer() throws IOException {
        var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::answer);
        server.start();
        port = server.getAddress().getPort();
    }

    String link(String path) {
        return "http://localhost:" + port + "/" + path;
    }

    /** The same server under another name, which the app treats as another website. */
    String otherSite(String path) {
        return "http://127.0.0.1:" + port + "/" + path;
    }

    private void answer(HttpExchange exchange) throws IOException {
        visits.incrementAndGet();
        WindowTest.pause(delay);
        String path = exchange.getRequestURI().getPath();
        byte[] body = (path.startsWith("/closed") ? CLOSED : POSTING).getBytes(StandardCharsets.UTF_8);
        int code = switch (path) {
            case "/gone" -> 404;
            case "/broken" -> 500;
            case "/ok" -> 200;
            default -> status;
        };
        try (exchange) {
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(code, body.length);
            exchange.getResponseBody().write(body);
        }
    }
}
