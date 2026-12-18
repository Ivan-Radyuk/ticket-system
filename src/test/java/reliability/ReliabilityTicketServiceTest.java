package reliability;

import config.ApplicationConfig;
import config.TestConfigFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import model.Customer;
import model.Event;
import model.Ticket;
import monitoring.ApplicationMetrics;
import notification.FailingNotificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
 * Тесты надёжности сервиса продажи билетов (ЛР №9, вариант 9).
 *
 * <p>Проверяются отрицательные значения, граничные значения лимита заказа,
 * отсутствие доступных билетов, превышение лимитов, некорректные параметры,
 * сохранение состояния после отказа и отказ дополнительной зависимости
 * уведомления.
 */
public class ReliabilityTicketServiceTest {

    private static final String TOKEN = TestConfigFactory.TEST_TOKEN;

    private SimpleMeterRegistry registry;
    private ApplicationMetrics metrics;
    private EventRepository eventRepo;
    private TicketRepository ticketRepo;
    private Event event;
    private Customer customer;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new ApplicationMetrics(registry);
        eventRepo = new InMemoryEventRepository();
        ticketRepo = new InMemoryTicketRepository();
        event = new Event(1, "Rock Concert", "2026-12-01", 10);
        customer = new Customer(1, "Ivan", "ivan@mail.ru");
        eventRepo.save(event);
    }

    private TicketService service(int ticketsPerEvent, int maxPerOrder) {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("tickets.per.event", String.valueOf(ticketsPerEvent));
        properties.setProperty("max.tickets.per.order", String.valueOf(maxPerOrder));
        ApplicationConfig config = ApplicationConfig.fromProperties(properties);
        return new TicketService(ticketRepo, eventRepo, metrics, config);
    }

    private double counter(String name) {
        Counter counter = registry.find(name).counter();
        assertNotNull(counter, "Counter should be registered: " + name);
        return counter.count();
    }

    @Test
    void testNegativeTicketCountRejectedAndStateUnchanged() {
        TicketService service = service(10, 5);
        int seatsBefore = event.getAvailableSeats();

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, customer, -1));

        assertTrue(error.getMessage().contains("больше нуля"),
                "Сообщение должно объяснять причину отказа: " + error.getMessage());
        assertEquals(seatsBefore - 1, event.getAvailableSeats(),
                "Количество доступных билетов не должно измениться");
        assertTrue(service.getAllTickets().isEmpty(),
                "Неудачная покупка не должна создавать билеты");
        assertEquals(1.0, counter("application.operations"), 0.0001);
        assertEquals(0.0, counter("application.operations.success"), 0.0001);
        assertEquals(1.0, counter("application.operations.error"), 0.0001);
        assertEquals(1.0, counter("application.errors"), 0.0001);
        assertEquals(1.0, counter("application.tickets.rejected"), 0.0001);
    }

    @Test
    void testZeroTicketCountRejectedAndStateUnchanged() {
        TicketService service = service(10, 5);
        int seatsBefore = event.getAvailableSeats();

        assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, customer, 0));

        assertEquals(seatsBefore, event.getAvailableSeats(),
                "Нулевой заказ не должен менять состояние мероприятия");
        assertTrue(service.getAllTickets().isEmpty(),
                "Нулевой заказ не должен создавать билеты");
        assertEquals(1.0, counter("application.operations.error"), 0.0001);
    }

    @Test
    void testBoundaryValuesForMaxTicketsPerOrder() {
        TicketService service = service(20, 5);
        Customer second = new Customer(2, "Anna", "anna@mail.ru");

        assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, customer, -1),
                "Значение -1 должно быть отклонено");
        assertEquals(10, event.getAvailableSeats());

        assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, customer, 0),
                "Значение 0 должно быть отклонено");
        assertEquals(10, event.getAvailableSeats());

        Ticket single = service.buyTickets(event, customer, 1);
        assertNotNull(single, "Заказ из 1 билета должен быть успешным");
        assertEquals(9, event.getAvailableSeats());

        Ticket five = service.buyTickets(event, second, 5);
        assertNotNull(five, "Заказ из 5 билетов при лимите 5 должен быть успешным");
        assertEquals(4, event.getAvailableSeats());

        int ticketsBefore = service.getAllTickets().size();
        assertThrows(IllegalStateException.class,
                () -> service.buyTickets(event, customer, 6),
                "Значение 6 при лимите 5 должно быть отклонено");
        assertEquals(4, event.getAvailableSeats(),
                "Отклонённый заказ не должен менять количество мест");
        assertEquals(ticketsBefore, service.getAllTickets().size(),
                "Отклонённый заказ не должен создавать билеты");

        assertEquals(5.0, counter("application.operations"), 0.0001);
        assertEquals(2.0, counter("application.operations.success"), 0.0001);
        assertEquals(3.0, counter("application.operations.error"), 0.0001);
        assertEquals(3.0, counter("application.errors"), 0.0001);
        assertEquals(6.0, counter("application.tickets.sold"), 0.0001);
    }

    @Test
    void testPurchaseWithoutAvailableTicketsRejectedAndStateUnchanged() {
        TicketService service = service(10, 5);
        Event smallEvent = new Event(2, "Sold Out Show", "2026-12-20", 1);
        eventRepo.save(smallEvent);
        service.buyTicket(smallEvent, customer);
        assertEquals(0, smallEvent.getAvailableSeats());

        Customer second = new Customer(2, "Anna", "anna@mail.ru");
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTicket(smallEvent, second));

        assertTrue(error.getMessage().contains("No available seats"));
        assertEquals(0, smallEvent.getAvailableSeats(),
                "Количество мест не должно стать отрицательным");
        assertEquals(1, service.getAllTickets().size(),
                "Отказ не должен создавать новый билет");
        assertEquals(2.0, counter("application.operations"), 0.0001);
        assertEquals(1.0, counter("application.operations.success"), 0.0001);
        assertEquals(1.0, counter("application.operations.error"), 0.0001);
    }

    @Test
    void testOrderExceedingAvailableSeatsRejectedWithoutStateChange() {
        TicketService service = service(10, 5);
        Event smallEvent = new Event(3, "Small Hall", "2026-12-21", 2);
        eventRepo.save(smallEvent);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTickets(smallEvent, customer, 3));

        assertTrue(error.getMessage().contains("Недостаточно доступных билетов"),
                "Сообщение должно объяснять нехватку билетов: " + error.getMessage());
        assertEquals(2, smallEvent.getAvailableSeats(),
                "Состояние мероприятия не должно измениться");
        assertTrue(service.getAllTickets().isEmpty(),
                "При отказе билеты не должны сохраняться");
        assertEquals(1.0, counter("application.tickets.rejected"), 0.0001);
    }

    @Test
    void testExceedingMaxTicketsPerOrderRejectedAndStateUnchanged() {
        TicketService service = service(10, 2);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTickets(event, customer, 3));

        assertTrue(error.getMessage().contains("лимит заказа")
                        || error.getMessage().contains("лимит количества"),
                "Сообщение должно указывать нарушенный лимит: " + error.getMessage());
        assertEquals(10, event.getAvailableSeats());
        assertTrue(service.getAllTickets().isEmpty());
        assertEquals(1.0, counter("application.operations.error"), 0.0001);
        assertEquals(1.0, counter("application.errors"), 0.0001);
    }

    @Test
    void testExceedingTicketsPerEventLimitRejected() {
        TicketService service = service(2, 5);

        service.buyTickets(event, customer, 2);
        assertEquals(8, event.getAvailableSeats());

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTickets(event, customer, 1));

        assertTrue(error.getMessage().contains("лимит"));
        assertEquals(8, event.getAvailableSeats(),
                "Количество мест не должно измениться после отказа");
        assertEquals(2, service.getAllTickets().size(),
                "Количество билетов не должно увеличиться после отказа");
        assertEquals(2.0, counter("application.operations"), 0.0001);
        assertEquals(1.0, counter("application.operations.success"), 0.0001);
        assertEquals(1.0, counter("application.operations.error"), 0.0001);
    }

    @Test
    void testNullAndInvalidParametersRejected() {
        TicketService service = service(10, 5);

        IllegalArgumentException eventError = assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(null, customer, 1));
        assertTrue(eventError.getMessage().contains("Мероприятие"));

        IllegalArgumentException customerError = assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, null, 1));
        assertTrue(customerError.getMessage().contains("Покупатель"));

        assertEquals(10, event.getAvailableSeats());
        assertTrue(service.getAllTickets().isEmpty());
        assertEquals(2.0, counter("application.operations.error"), 0.0001);
        assertEquals(2.0, counter("application.tickets.rejected"), 0.0001);
    }

    @Test
    void testFailedCancelDoesNotChangeTicketOrEventState() {
        TicketService service = service(10, 5);
        Ticket ticket = service.buyTicket(event, customer);
        int seatsAfterPurchase = event.getAvailableSeats();

        assertThrows(IllegalStateException.class,
                () -> service.cancelTicket(ticket.getId(), "wrong-key"));
        assertTrue(ticket.isActive(), "Билет должен остаться активным");
        assertEquals(seatsAfterPurchase, event.getAvailableSeats(),
                "Количество мест не должно измениться при неверном ключе");

        assertThrows(IllegalStateException.class,
                () -> service.cancelTicket(999, TOKEN));
        assertEquals(seatsAfterPurchase, event.getAvailableSeats(),
                "Отмена несуществующего билета не должна менять состояние");

        assertEquals(3.0, counter("application.operations"), 0.0001);
        assertEquals(1.0, counter("application.operations.success"), 0.0001);
        assertEquals(2.0, counter("application.operations.error"), 0.0001);
        assertEquals(0.0, counter("application.tickets.cancelled"), 0.0001);
    }

    @Test
    void testNotificationFailureDoesNotRollbackSuccessfulPurchase() {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("tickets.per.event", "10");
        properties.setProperty("max.tickets.per.order", "5");
        ApplicationConfig config = ApplicationConfig.fromProperties(properties);
        TicketService service = new TicketService(ticketRepo, eventRepo, metrics,
                config, new FailingNotificationService());

        Ticket ticket = service.buyTicket(event, customer);

        assertNotNull(ticket);
        assertTrue(ticket.isActive(), "Основная операция должна остаться успешной");
        assertEquals(9, event.getAvailableSeats());
        assertEquals(1, service.getAllTickets().size());
        assertEquals(1.0, counter("application.operations"), 0.0001);
        assertEquals(1.0, counter("application.operations.success"), 0.0001);
        assertEquals(0.0, counter("application.operations.error"), 0.0001);
        assertEquals(1.0, counter("application.errors"), 0.0001);
        assertEquals(1.0, counter("application.notifications.failed"), 0.0001);
    }

    @Test
    void testApplicationContinuesWorkingAfterFailedOperation() {
        TicketService service = service(10, 5);

        service.buyTicket(event, customer);
        assertThrows(IllegalArgumentException.class,
                () -> service.buyTickets(event, customer, -5));

        Customer second = new Customer(2, "Anna", "anna@mail.ru");
        Ticket secondTicket = service.buyTicket(event, second);

        assertNotNull(secondTicket);
        assertEquals(8, event.getAvailableSeats());
        assertEquals(2, service.getAllTickets().size());
        assertEquals(3.0, counter("application.operations"), 0.0001);
        assertEquals(2.0, counter("application.operations.success"), 0.0001);
        assertEquals(1.0, counter("application.operations.error"), 0.0001);
    }
}
