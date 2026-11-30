package application;

import config.ApplicationConfig;
import config.TestConfigFactory;
import model.Customer;
import model.Event;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repository.EventRepository;
import repository.InMemoryEventRepository;
import repository.InMemoryTicketRepository;
import repository.TicketRepository;
import service.TicketService;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Проверка того, что конфигурация действительно влияет на поведение
 * приложения, а не просто выводится в консоль.
 */
public class ConfigurationBehaviourTest {

    private EventRepository eventRepo;
    private TicketRepository ticketRepo;
    private Event concert;
    private Customer customer;

    @BeforeEach
    void setUp() {
        eventRepo = new InMemoryEventRepository();
        ticketRepo = new InMemoryTicketRepository();
        concert = new Event(1, "Rock Concert", "2026-12-01", 100);
        customer = new Customer(1, "Ivan", "ivan@mail.ru");
        eventRepo.save(concert);
    }

    @Test
    void testOrderLimitFromConfigurationIsEnforced() {
        ApplicationConfig config = configWith("max.tickets.per.order", "1");
        TicketService service = new TicketService(ticketRepo, eventRepo, config);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTickets(concert, customer, 2),
                "Заказ из 2 билетов должен быть отклонён при лимите 1");

        assertTrue(error.getMessage().contains("лимит"),
                "Сообщение должно сообщать о нарушении лимита: "
                        + error.getMessage());
    }

    @Test
    void testEventLimitFromConfigurationIsEnforced() {
        ApplicationConfig config = configWith("tickets.per.event", "2");
        TicketService service = new TicketService(ticketRepo, eventRepo, config);

        service.buyTickets(concert, customer, 1);
        service.buyTickets(concert, customer, 1);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTickets(concert, customer, 1),
                "Третий билет должен быть отклонён при лимите 2 на мероприятие");

        assertTrue(error.getMessage().contains("лимит"),
                "Сообщение должно сообщать о нарушении лимита: "
                        + error.getMessage());
    }

    @Test
    void testDifferentEnvironmentsProduceDifferentResult() {
        ApplicationConfig dev = ApplicationConfig.load("config/dev.properties", TestConfigFactory.TEST_TOKEN);
        ApplicationConfig test = ApplicationConfig.load("config/test.properties", TestConfigFactory.TEST_TOKEN);

        TicketService devService = new TicketService(
                new InMemoryTicketRepository(), eventRepo, dev);
        TicketService testService = new TicketService(
                new InMemoryTicketRepository(), eventRepo, test);

        devService.buyTickets(concert, customer, 2);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> testService.buyTickets(concert, customer, 2),
                "В окружении test заказ из 2 билетов должен быть отклонён");

        assertTrue(error.getMessage().contains("test"),
                "Сообщение должно называть выбранное окружение: "
                        + error.getMessage());
    }

    @Test
    void testSaleCanBeDisabledByConfiguration() {
        Properties properties = TestConfigFactory.base();
        properties.setProperty("ticket.sale.enabled", "false");
        ApplicationConfig config = ApplicationConfig.fromProperties(properties);
        TicketService service = new TicketService(ticketRepo, eventRepo, config);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.buyTicket(concert, customer));

        assertTrue(error.getMessage().contains("отключена"),
                "Сообщение должно сообщать об отключённых продажах: "
                        + error.getMessage());
    }

    @Test
    void testCancelRequiresValidAccessKey() {
        ApplicationConfig config = configWith("max.tickets.per.order", "5");
        TicketService service = new TicketService(ticketRepo, eventRepo, config);
        model.Ticket ticket = service.buyTicket(concert, customer);

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.cancelTicket(ticket.getId(), "wrong-key"),
                "Отмена с неверным ключом должна быть отклонена");

        assertTrue(error.getMessage().contains("ключ"),
                "Сообщение должно сообщать о неверном ключе: " + error.getMessage());

        service.cancelTicket(ticket.getId(), TestConfigFactory.TEST_TOKEN);
        assertEquals(100, concert.getAvailableSeats(),
                "После успешной отмены место должно вернуться");
    }

    private ApplicationConfig configWith(String key, String value) {
        Properties properties = TestConfigFactory.base();
        properties.setProperty(key, value);
        return ApplicationConfig.fromProperties(properties);
    }
}
