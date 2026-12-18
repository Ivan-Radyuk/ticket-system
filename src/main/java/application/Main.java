package application;

import com.sun.net.httpserver.HttpExchange;
import config.ApplicationConfig;
import config.ConfigurationException;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import model.*;
import monitoring.ApplicationMetrics;
import monitoring.MetricsHttpServer;
import notification.FailingNotificationService;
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

    private static final String ARG_CHECK_CONFIG = "--check-config";
    private static final String ARG_VERIFY = "--verify";

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        ApplicationConfig config;
        try {
            config = ApplicationConfig.load();
        } catch (ConfigurationException e) {
            LOG.error("Ошибка конфигурации: {}", e.getMessage());
            System.exit(2);
            return;
        }
        LOG.info("Конфигурация загружена: {}", config.describe(config.getSourcePath()));

        EventRepository eventRepo = new InMemoryEventRepository();
        TicketRepository ticketRepo = new InMemoryTicketRepository();

        if (hasArg(args, ARG_CHECK_CONFIG)) {
            LOG.info("CHECK-RESULT: OK {}", config.describe(config.getSourcePath()));
            System.exit(0);
            return;
        }

        TicketService ticketService =
                new TicketService(ticketRepo, eventRepo, config);

        if (hasArg(args, ARG_VERIFY)) {
            int code = runVerification(config, ticketService, eventRepo);
            System.exit(code);
            return;
        }

        PrometheusMeterRegistry registry =
                new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        ApplicationMetrics metrics = new ApplicationMetrics(registry);

        TicketService service = new TicketService(ticketRepo, eventRepo, metrics, config);
        OperationsController operations = new OperationsController(service, eventRepo, config);

        Event concert = new Event(1, "Rock Concert", "2026-12-01", 100);
        Event jazz = new Event(2, "Jazz Night", "2026-12-15", 50);
        Event soldOut = new Event(3, "Sold Out Gig", "2026-12-20", 1);
        Customer aleksandr = new Customer(1, "Aleksandr", "aleksandr@mail.ru");
        Customer anna = new Customer(2, "Anna", "anna@mail.ru");
        eventRepo.save(concert);
        eventRepo.save(jazz);
        eventRepo.save(soldOut);

        int metricsPort = Integer.getInteger("app.metrics.port", DEFAULT_METRICS_PORT);
        int runSeconds = Integer.getInteger("app.run.seconds", 0);
        String portFile = System.getProperty("app.metrics.port.file");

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

        Ticket ticket = service.buyTicket(concert, aleksandr);
        LOG.info("Сценарий 1 завершён: билет id={}, покупатель={}, свободных мест после покупки={}",
                ticket.getId(), aleksandr.getName(), concert.getAvailableSeats());

        service.buyTicket(jazz, anna);
        LOG.info("Всего продано билетов={}, билетов у покупателя={}",
                service.getAllTickets().size(),
                service.getTicketsByCustomer(aleksandr.getId()).size());

        // Сценарий 2 (успех): отмена билета по тестовому ключу доступа → INFO.
        LOG.info("Сценарий 2: отмена билета id={}", ticket.getId());
        service.cancelTicket(ticket.getId(), config.getApiToken());
        LOG.info("Сценарий 2 завершён: свободных мест после отмены={}",
                concert.getAvailableSeats());

        // Сценарий 3 (предупреждение): покупка невозможна → WARN.
        service.buyTicket(soldOut, anna);
        try {
            service.buyTicket(soldOut, aleksandr);
        } catch (IllegalStateException e) {
            LOG.warn("Сценарий 3: покупка отклонена - {}", e.getMessage());
        }

        // Сценарий 4 (ошибка): отмена несуществующего билета → ERROR.
        try {
            service.cancelTicket(999, config.getApiToken());
        } catch (IllegalStateException e) {
            LOG.error("Сценарий 4: отмена билета не выполнена - {}", e.getMessage());
        }

        // Сценарий 5 (ошибка): превышение лимита заказа из конфигурации → ERROR.
        try {
            service.buyTickets(concert, anna, config.getMaxTicketsPerOrder() + 1);
        } catch (IllegalStateException e) {
            LOG.error("Сценарий 5: заказ отклонён по лимиту конфигурации - {}",
                    e.getMessage());
        }

        // Сценарий 6 (ошибка входных данных): отрицательное количество
        // билетов отклоняется, состояние мероприятия не изменяется → WARN.
        int seatsBeforeInvalid = concert.getAvailableSeats();
        try {
            service.buyTickets(concert, anna, -2);
        } catch (IllegalArgumentException e) {
            LOG.error("Сценарий 6: некорректное количество билетов отклонено - {}",
                    e.getMessage());
        }
        LOG.info("Сценарий 6: свободных мест до={}, после неудачной операции={}",
                seatsBeforeInvalid, concert.getAvailableSeats());

        // Сценарий 7 (моделирование отказа зависимости): служба уведомлений
        // недоступна, но основная операция покупки остаётся успешной.
        Event notificationEvent =
                new Event(4, "Notification Failure Demo", "2026-12-25", 5);
        eventRepo.save(notificationEvent);
        TicketService serviceWithFailingNotification = new TicketService(
                ticketRepo, eventRepo, metrics, config,
                new FailingNotificationService());
        Ticket notifiedTicket = serviceWithFailingNotification.buyTicket(
                notificationEvent, aleksandr);
        LOG.info("Сценарий 7: покупка завершена несмотря на отказ уведомления: "
                        + "ticketId={}, статус={}, свободных мест={}",
                notifiedTicket.getId(), notifiedTicket.getStatus(),
                notificationEvent.getAvailableSeats());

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

    /**
     * Проверочный сценарий: убеждается, что ограничения из конфигурации
     * действительно применяются. Используется этапом Run and Verify в ЛР №8.
     *
     * @param config        загруженная конфигурация
     * @param ticketService сервис продажи билетов
     * @param eventRepo     репозиторий мероприятий
     * @return код завершения: 0 - проверка пройдена, 1 - проверка не пройдена
     */
    private static int runVerification(ApplicationConfig config,
                                       TicketService ticketService,
                                       EventRepository eventRepo) {
        Event event = new Event(100, "Verify Event", "2026-12-31", 100);
        eventRepo.save(event);
        Customer customer = new Customer(100, "Verifier", "verifier@mail.ru");
        int orderLimit = config.getMaxTicketsPerOrder();
        int eventLimit = config.getTicketsPerEvent();

        int seatsBefore = event.getAvailableSeats();
        try {
            ticketService.buyTickets(event, customer, 0);
            LOG.error("VERIFY-RESULT: FAILED - нулевой заказ не отклонён");
            return 1;
        } catch (IllegalArgumentException e) {
            LOG.info("Проверка нулевого заказа: ожидаемая ошибка - {}",
                    e.getMessage());
        }
        if (event.getAvailableSeats() != seatsBefore) {
            LOG.error("VERIFY-RESULT: FAILED - состояние изменилось после "
                    + "неудачной операции: было {}, стало {}",
                    seatsBefore, event.getAvailableSeats());
            return 1;
        }

        try {
            ticketService.buyTickets(event, customer, orderLimit + 1);
            LOG.error("VERIFY-RESULT: FAILED - лимит заказа ({} шт.) не сработал",
                    orderLimit);
            return 1;
        } catch (IllegalStateException e) {
            LOG.info("Проверка лимита заказа: ожидаемая ошибка - {}", e.getMessage());
        }

        int sold = 0;
        try {
            while (true) {
                ticketService.buyTickets(event, customer, 1);
                sold++;
                if (sold > eventLimit) {
                    LOG.error("VERIFY-RESULT: FAILED - лимит мероприятия ({} шт.) не сработал",
                            eventLimit);
                    return 1;
                }
            }
        } catch (IllegalStateException e) {
            LOG.info("Проверка лимита мероприятия: ожидаемая ошибка после {} билетов - {}",
                    sold, e.getMessage());
            if (sold != eventLimit) {
                LOG.error("VERIFY-RESULT: FAILED - ожидалось {} билетов, продано {}",
                        eventLimit, sold);
                return 1;
            }
        }

        LOG.info("VERIFY-RESULT: OK environment={} tickets.per.event={} "
                        + "max.tickets.per.order={} sold={}",
                config.getEnvironment(), eventLimit, orderLimit, sold);
        return 0;
    }

    private static boolean hasArg(String[] args, String name) {
        for (String arg : args) {
            if (name.equals(arg)) {
                return true;
            }
        }
        return false;
    }

    private static void handleOperation(HttpExchange exchange,
                                        OperationsController operations) throws IOException {
        String result;
        try {
            Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
            result = operations.handle(params.get("type"), params,
                    exchange.getRequestHeaders().getFirst("X-Api-Key"));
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
