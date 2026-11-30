package application;

import config.ApplicationConfig;
import config.TestConfigFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import model.Customer;
import model.Event;
import monitoring.ApplicationMetrics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import repository.EventRepository;
import repository.InMemoryEventRepository;
import repository.InMemoryTicketRepository;
import repository.TicketRepository;
import service.TicketService;

import static org.junit.jupiter.api.Assertions.*;

public class ApplicationMetricsTest {

    private MeterRegistry registry;
    private ApplicationMetrics metrics;
    private TicketService ticketService;
    private EventRepository eventRepo;
    private Event concert;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new ApplicationMetrics(registry);
        eventRepo = new InMemoryEventRepository();
        TicketRepository ticketRepo = new InMemoryTicketRepository();
        ticketService = new TicketService(ticketRepo, eventRepo, metrics, TestConfigFactory.permissive());
        concert = new Event(1, "Rock Concert", "2026-12-01", 2);
        eventRepo.save(concert);
    }

    @Test
    void testMetricsAfterSuccessfulPurchase() {
        Customer customer = new Customer(1, "Ivan", "ivan@mail.ru");

        ticketService.buyTicket(concert, customer);

        assertEquals(1.0, counter("application.operations"), 0.0001,
            "Total operations should increase after one purchase");
        assertEquals(1.0, counter("application.operations.success"), 0.0001,
            "Successful operations should increase after one purchase");
        assertEquals(0.0, counter("application.operations.error"), 0.0001,
            "Error counter should stay zero after a successful purchase");
        assertEquals(1.0, counter("application.tickets.sold"), 0.0001,
            "Domain metric of sold tickets should increase after a purchase");
    }

    @Test
    void testMetricsAfterFailedPurchase() {
        Customer first = new Customer(1, "Ivan", "ivan@mail.ru");
        Customer second = new Customer(2, "Anna", "anna@mail.ru");
        ticketService.buyTicket(concert, first);
        ticketService.buyTicket(concert, second);

        assertThrows(IllegalStateException.class,
            () -> ticketService.buyTicket(concert, first),
            "Buying a ticket should fail when the seat is already taken");

        assertEquals(3.0, counter("application.operations"), 0.0001,
            "Total operations should count the failed purchase as well");
        assertEquals(2.0, counter("application.operations.success"), 0.0001,
            "Successful operations should not change on a failed purchase");
        assertEquals(1.0, counter("application.operations.error"), 0.0001,
            "Error counter should increase on a failed purchase");
        assertEquals(1.0, counter("application.tickets.rejected"), 0.0001,
            "Domain metric of rejected purchases should increase");
    }

    @Test
    void testMetricsAfterCancel() {
        Customer customer = new Customer(1, "Ivan", "ivan@mail.ru");
        model.Ticket ticket = ticketService.buyTicket(concert, customer);

        ticketService.cancelTicket(ticket.getId(), TestConfigFactory.TEST_TOKEN);

        assertEquals(2.0, counter("application.operations"), 0.0001,
            "Total operations should increase after a cancellation");
        assertEquals(2.0, counter("application.operations.success"), 0.0001,
            "Successful operations should increase after a cancellation");
        assertEquals(1.0, counter("application.tickets.cancelled"), 0.0001,
            "Domain metric of cancelled tickets should increase");
    }

    @Test
    void testOperationDurationIsMeasured() {
        assertEquals(0.0, timerCount("application.operations.duration"), 0.0001,
            "Duration timer should be empty before any operation");

        ticketService.buyTicket(concert, new Customer(1, "Ivan", "ivan@mail.ru"));

        assertEquals(1.0, timerCount("application.operations.duration"), 0.0001,
            "Duration timer should count one performed operation");
    }

    @Test
    void testMetricsAreExportedInPrometheusFormat() {
        PrometheusMeterRegistry prometheus =
                new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
        ApplicationMetrics prometheusMetrics = new ApplicationMetrics(prometheus);
        TicketRepository ticketRepo = new InMemoryTicketRepository();
        ApplicationConfig config = TestConfigFactory.permissive();
        TicketService service = new TicketService(ticketRepo, eventRepo,
                prometheusMetrics, config);

        service.buyTicket(concert, new Customer(1, "Ivan", "ivan@mail.ru"));

        String scrape = prometheus.scrape();
        assertTrue(scrape.contains("application_operations_total"),
            "Prometheus exposition should contain application_operations_total");
        assertTrue(scrape.contains("application_operations_success_total"),
            "Prometheus exposition should contain application_operations_success_total");
        assertTrue(scrape.contains("application_operations_error_total"),
            "Prometheus exposition should contain application_operations_error_total");
        assertTrue(scrape.contains("application_tickets_sold_total"),
            "Prometheus exposition should contain the domain metric");
        assertTrue(scrape.contains("application_operations_duration_seconds_count"),
            "Prometheus exposition should contain the duration metric");
    }

    private double counter(String name) {
        Counter counter = registry.find(name).counter();
        assertNotNull(counter, "Counter should be registered: " + name);
        return counter.count();
    }

    private double timerCount(String name) {
        Timer timer = registry.find(name).timer();
        assertNotNull(timer, "Timer should be registered: " + name);
        return timer.count();
    }
}
