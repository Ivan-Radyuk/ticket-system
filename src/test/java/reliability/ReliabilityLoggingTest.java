package reliability;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import config.ApplicationConfig;
import config.TestConfigFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import model.Customer;
import model.Event;
import model.Ticket;
import monitoring.ApplicationMetrics;
import notification.FailingNotificationService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import repository.EventRepository;
import repository.InMemoryEventRepository;
import repository.InMemoryTicketRepository;
import repository.TicketRepository;
import service.TicketService;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка расширенного журналирования событий надёжности (ЛР №9):
 * начало и успешное завершение операции, отказ из-за некорректных данных,
 * отказ из-за бизнес-ограничения и ошибка дополнительной зависимости.
 */
public class ReliabilityLoggingTest {

    private LoggerContext loggerContext;
    private ListAppender<ILoggingEvent> appender;
    private ch.qos.logback.classic.Logger serviceLogger;
    private SimpleMeterRegistry registry;
    private ApplicationMetrics metrics;
    private EventRepository eventRepo;
    private TicketRepository ticketRepo;
    private Event event;
    private Customer customer;

    @BeforeEach
    void setUp() {
        loggerContext = (LoggerContext) LoggerFactory.getILoggerFactory();
        serviceLogger = loggerContext.getLogger(TicketService.class);
        appender = new ListAppender<>();
        appender.start();
        serviceLogger.addAppender(appender);
        registry = new SimpleMeterRegistry();
        metrics = new ApplicationMetrics(registry);
        eventRepo = new InMemoryEventRepository();
        ticketRepo = new InMemoryTicketRepository();
        event = new Event(1, "Rock Concert", "2026-12-01", 10);
        customer = new Customer(1, "Ivan", "ivan@mail.ru");
        eventRepo.save(event);
    }

    @AfterEach
    void tearDown() {
        serviceLogger.detachAppender(appender);
        appender.stop();
    }

    private boolean hasEvent(Level level, String textPart) {
        return appender.list.stream()
                .anyMatch(e -> e.getLevel() == level
                        && e.getFormattedMessage().contains(textPart));
    }

    private TicketService service(int perEvent, int perOrder) {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("tickets.per.event", String.valueOf(perEvent));
        properties.setProperty("max.tickets.per.order", String.valueOf(perOrder));
        return new TicketService(ticketRepo, eventRepo, metrics,
                ApplicationConfig.fromProperties(properties));
    }

    private double counter(String name) {
        Counter counter = registry.find(name).counter();
        assertNotNull(counter, "Counter should be registered: " + name);
        return counter.count();
    }

    @Test
    void testSuccessfulPurchaseLogsStartAndCompletion() {
        TicketService service = service(10, 5);

        service.buyTicket(event, customer);

        assertTrue(hasEvent(Level.INFO, "Начало покупки билетов"),
                "Должно регистрироваться начало основной операции");
        assertTrue(hasEvent(Level.INFO, "Билет куплен"),
                "Должно регистрироваться успешное завершение операции");
        assertTrue(hasEvent(Level.INFO, "Уведомление покупателю отправлено"),
                "Штатное уведомление должно регистрироваться");
    }

    @Test
    void testInvalidTicketCountLoggedAsWarnAndStateUnchanged() {
        TicketService service = service(10, 5);
        int seatsBefore = event.getAvailableSeats();

        assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, customer, -2));

        assertTrue(hasEvent(Level.WARN, "Некорректное количество билетов"),
                "Отказ из-за некорректных данных должен быть на уровне WARN");
        assertEquals(seatsBefore, event.getAvailableSeats(),
                "Состояние мероприятия не должно измениться");
    }

    @Test
    void testBusinessLimitLoggedAsWarn() {
        TicketService service = service(10, 1);

        assertThrows(IllegalStateException.class,
                () -> service.buyTickets(event, customer, 2));

        assertTrue(hasEvent(Level.WARN, "Превышен лимит заказа"),
                "Отказ из-за бизнес-ограничения должен быть на уровне WARN");
        assertEquals(1.0, counter("application.errors"), 0.0001);
    }

    @Test
    void testNotificationFailureLoggedAsErrorAndOperationSucceeds() {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("tickets.per.event", "10");
        properties.setProperty("max.tickets.per.order", "5");
        ApplicationConfig config = ApplicationConfig.fromProperties(properties);
        TicketService service = new TicketService(ticketRepo, eventRepo, metrics,
                config, new FailingNotificationService());

        Ticket ticket = service.buyTicket(event, customer);

        assertNotNull(ticket);
        assertTrue(ticket.isActive());
        assertTrue(hasEvent(Level.ERROR, "Ошибка дополнительной операции уведомления"),
                "Отказ зависимости должен регистрироваться на уровне ERROR");
        assertTrue(hasEvent(Level.INFO, "Билет куплен"),
                "Основная операция должна остаться успешной");
        assertEquals(1.0, counter("application.notifications.failed"), 0.0001);
        assertEquals(1.0, counter("application.operations.success"), 0.0001);
    }
}
