package monitoring;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP-сервер приложения, отдающий метрики в формате Prometheus.
 *
 * <p>Стандартный endpoint /metrics - именно его опрашивает Prometheus
 * (операция Scrape). Дополнительно доступен /health для проверки доступности.
 */
public class MetricsHttpServer {

    private static final String METRICS_CONTENT_TYPE =
            "text/plain; version=0.0.4; charset=utf-8";
    private static final String TEXT_CONTENT_TYPE = "text/plain; charset=utf-8";

    private final HttpServer server;
    private final PrometheusMeterRegistry registry;
    private final ExecutorService executor;

    public MetricsHttpServer(PrometheusMeterRegistry registry, int port)
            throws IOException {
        this.registry = registry;
        this.executor = Executors.newSingleThreadExecutor();
        this.server = HttpServer.create(new InetSocketAddress(port), 0);
        this.server.setExecutor(executor);
        this.server.createContext("/metrics", this::handleMetrics);
        this.server.createContext("/health", this::handleHealth);
    }

    /** Регистрирует дополнительный контекст. Вызывается до start(). */
    public void addContext(String path, HttpHandler handler) {
        server.createContext(path, handler);
    }

    public void start() {
        server.start();
    }

    public int getPort() {
        return server.getAddress().getPort();
    }

    public void stop() {
        server.stop(0);
        executor.shutdownNow();
    }

    private void handleMetrics(HttpExchange exchange) throws IOException {
        byte[] body = registry.scrape().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", METRICS_CONTENT_TYPE);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private void handleHealth(HttpExchange exchange) throws IOException {
        byte[] body = "UP\n".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", TEXT_CONTENT_TYPE);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
