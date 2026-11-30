package application;

import config.ApplicationConfig;
import model.Customer;
import model.Event;
import model.Ticket;
import repository.EventRepository;
import service.TicketService;
import java.util.HashMap;
import java.util.Map;

/**
 * Демонстрационный HTTP-контроллер операций.
 *
 * <p>Позволяет выполнять операции приложения по HTTP во время работы, чтобы
 * наблюдать, как меняются метрики в Prometheus и Grafana. Ошибки не приводят к
 * аварийному завершению: ошибочная операция увеличивает счётчик ошибок и
 * возвращается в виде текста ERROR.
 *
 * <p>Операция отмены требует тестовый ключ доступа, который передаётся в
 * заголовке X-Api-Key. Значение ключа не попадает в URL и не выводится в журнал.
 */
public class OperationsController {

    private final TicketService ticketService;
    private final EventRepository eventRepository;
    private final ApplicationConfig config;
    private final Map<Integer, Customer> customers = new HashMap<>();

    public OperationsController(TicketService ticketService,
                                EventRepository eventRepository,
                                ApplicationConfig config) {
        this.ticketService = ticketService;
        this.eventRepository = eventRepository;
        this.config = config;
    }

    /**
     * Выполняет операцию приложения.
     *
     * @param type      тип операции: buy, order или cancel
     * @param params    параметры операции (eventId, customerId, ticketId, count)
     * @param accessKey тестовый ключ доступа (для операции отмены)
     * @return текстовый результат выполнения операции
     */
    public String handle(String type, Map<String, String> params, String accessKey) {
        String operation = type == null ? "" : type.trim().toLowerCase();
        if ("buy".equals(operation)) {
            return buy(params, 1);
        }
        if ("order".equals(operation)) {
            return buy(params, intParam(params, "count", 1));
        }
        if ("cancel".equals(operation)) {
            return cancel(params, accessKey);
        }
        return "ERROR unknown operation type: " + type
                + " (expected buy, order or cancel)";
    }

    private String buy(Map<String, String> params, int count) {
        int eventId = intParam(params, "eventId", 1);
        int customerId = intParam(params, "customerId", 100);
        Event event = eventRepository.findById(eventId).orElse(null);
        if (event == null) {
            return "ERROR event not found: " + eventId;
        }
        try {
            Ticket ticket = ticketService.buyTickets(event, customer(customerId), count);
            return "OK type=buy eventId=" + eventId
                    + " customerId=" + customerId
                    + " count=" + count
                    + " ticketId=" + ticket.getId()
                    + " availableSeats=" + event.getAvailableSeats()
                    + " environment=" + config.getEnvironment();
        } catch (IllegalStateException e) {
            return "ERROR type=buy eventId=" + eventId
                    + " customerId=" + customerId
                    + " count=" + count
                    + " reason=" + e.getMessage();
        }
    }

    private String cancel(Map<String, String> params, String accessKey) {
        int ticketId = intParam(params, "ticketId", 1);
        try {
            ticketService.cancelTicket(ticketId, accessKey);
            return "OK type=cancel ticketId=" + ticketId
                    + " environment=" + config.getEnvironment();
        } catch (IllegalStateException e) {
            return "ERROR type=cancel ticketId=" + ticketId
                    + " reason=" + e.getMessage();
        }
    }

    private Customer customer(int customerId) {
        Customer customer = customers.get(customerId);
        if (customer == null) {
            customer = new Customer(customerId, "Customer" + customerId,
                    "customer" + customerId + "@mail.ru");
            customers.put(customerId, customer);
        }
        return customer;
    }

    private int intParam(Map<String, String> params, String name, int defaultValue) {
        String value = params.get(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
