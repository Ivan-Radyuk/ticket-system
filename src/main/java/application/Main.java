package application;

import com.sun.net.httpserver.HttpExchange;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import model.*;
import monitoring.ApplicationMetrics;
import monitoring.MetricsHttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import repository.*;
import service.TicketService;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;



public final class Main {

    private static final Logger LOG = LoggerFactory.getLogger(Main.class);

    private static final int DEFAULT_METRICS_PORT = 8081;

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        int metricsPort = Integer.getInteger("app.metrics.port", DEFAULT_METRICS_PORT);
        int runSeconds = Integer.getInteger("app.run.seconds", 0);
        String portFile = System.getProperty("app.metrics.port.file");

        PrometheusMeterRegistry registry =
                new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        ApplicationMetrics metrics = new ApplicationMetrics(registry);

        EventRepository eventRepo = new InMemoryEventRepository();
        TicketRepository ticketRepo = new InMemoryTicketRepository();
        TicketService ticketService = new TicketService(ticketRepo, eventRepo, metrics);
        OperationsController operations = new OperationsController(ticketService, eventRepo);

        Event concert = new Event(1, "Rock Concert", "2026-12-01", 100);
        Event jazz = new Event(2, "Jazz Night", "2026-12-15", 50);
        Event soldOut = new Event(3, "Sold Out Gig", "2026-12-20", 1);
        Customer aleksandr = new Customer(1, "Aleksandr", "aleksandr@mail.ru");
        Customer anna = new Customer(2, "Anna", "anna@mail.ru");
        eventRepo.save(concert);
        eventRepo.save(jazz);
        eventRepo.save(soldOut);

        MetricsHttpServer server = new MetricsHttpServer(registry, metricsPort);
        server.addContext("/operations", exchange -> handleOperation(exchange, operations));
        server.start();
        LOG.info("Endpoint метрик (Prometheus Scrape): http://localhost:{}/metrics",
                server.getPort());
        LOG.info("Выполнение операций: http://localhost:{}/operations?type=buy&eventId=1",
                server.getPort());
        if (portFile != null && !portFile.isBlank()) {
            writeMetricsUrl(portFile, server.getPort());
        }

        // Сценарий 1 (успех): покупка билета на мероприятие → INFO.
        LOG.info("Сценарий 1: покупка билета. Мероприятие={}, свободных мест={}",
                concert.getName(), concert.getAvailableSeats());

        Ticket ticket = ticketService.buyTicket(concert, aleksandr);
        LOG.info("Сценарий 1 завершён: билет id={}, покупатель={}, свободных мест после покупки={}",
                ticket.getId(), aleksandr.getName(), concert.getAvailableSeats());

        ticketService.buyTicket(jazz, anna);
        LOG.info("Всего продано билетов={}, билетов у покупателя={}",
                ticketService.getAllTickets().size(),
                ticketService.getTicketsByCustomer(aleksandr.getId()).size());

        // Сценарий 2 (успех): отмена билета → INFO.
        LOG.info("Сценарий 2: отмена билета id={}", ticket.getId());
        ticketService.cancelTicket(ticket.getId());
        LOG.info("Сценарий 2 завершён: свободных мест после отмены={}",
                concert.getAvailableSeats());

        // Сценарий 3 (предупреждение): покупка невозможна → WARN.
        ticketService.buyTicket(soldOut, anna);
        try {
            ticketService.buyTicket(soldOut, aleksandr);
        } catch (IllegalStateException e) {
            LOG.warn("Сценарий 3: покупка отклонена - {}", e.getMessage());
        }

        // Сценарий 4 (ошибка): отмена несуществующего билета → ERROR.
        try {
            ticketService.cancelTicket(999);
        } catch (IllegalStateException e) {
            LOG.error("Сценарий 4: отмена билета не выполнена - {}", e.getMessage());
        }

        LOG.info("Приложение запущено. Метрики обновляются при каждой операции.");
        if (runSeconds > 0) {
            LOG.info("Работа в течение {} с, затем остановка", runSeconds);
            Thread.sleep(runSeconds * 1000L);
            server.stop();
            System.exit(0);
        } else {
            new CountDownLatch(1).await();
        }
    }

    private static void handleOperation(HttpExchange exchange,
                                        OperationsController operations) throws IOException {
        String result;
        try {
            Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
            result = operations.handle(params.get("type"), params);
        } catch (RuntimeException e) {
            result = "ERROR " + e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        LOG.info("Операция через API: {}", result);
        byte[] body = result.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    /**
     * Записывает фактический адрес endpoint метрик в файл.
     * Нужен для CI: приложение стартует на свободном порту (порт 0),
     * и Pipeline узнаёт адрес /metrics из этого файла.
     */
    private static void writeMetricsUrl(String path, int port) {
        try {
            File file = new File(path);
            File parent = file.getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            String url = "http://localhost:" + port + "/metrics" + System.lineSeparator();
            Files.write(file.toPath(), url.getBytes(StandardCharsets.UTF_8));
            LOG.info("Адрес endpoint метрик записан в файл {}: {}", path, url.trim());
        } catch (IOException e) {
            LOG.error("Не удалось записать файл с адресом метрик: {}", path, e);
        }
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> params = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return params;
        }
        for (String pair : rawQuery.split("&")) {
            String[] keyValue = pair.split("=", 2);
            String key = URLDecoder.decode(keyValue[0], StandardCharsets.UTF_8);
            String value = keyValue.length > 1
                    ? URLDecoder.decode(keyValue[1], StandardCharsets.UTF_8) : "";
            params.put(key, value);
        }
        return params;
    }
}
