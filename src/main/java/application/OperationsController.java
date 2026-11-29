package application;

import model.Customer;
import model.Event;
import model.Ticket;
import repository.EventRepository;
import service.TicketService;
import java.util.HashMap;
import java.util.Map;

/**
 * Демонстрационный контроллер операций.
 *
 * <p>Позволяет выполнять операции приложения по HTTP во время работы,
 * чтобы в реальном времени наблюдать, как меняются метрики в Prometheus
 * и Grafana. Ошибки не приводят к аварийному завершению: ошибочная операция
 * увеличивает счётчик ошибок и возвращается в виде текста ERROR.
 */
public class OperationsController {

    private final TicketService ticketService;
    private final EventRepository eventRepository;
    private final Map<Integer, Customer> customers = new HashMap<>();

    public OperationsController(TicketService ticketService,
                                EventRepository eventRepository) {
        this.ticketService = ticketService;
        this.eventRepository = eventRepository;
    }

    /**
     * Выполняет операцию приложения.
     *
     * @param type   тип операции: buy или cancel
     * @param params параметры операции (eventId, customerId, ticketId)
     * @return текстовый результат выполнения операции
     */
    public String handle(String type, Map<String, String> params) {
        String operation = type == null ? "" : type.trim().toLowerCase();
        if ("buy".equals(operation)) {
            return buy(params);
        }
        if ("cancel".equals(operation)) {
            return cancel(params);
        }
        return "ERROR unknown operation type: " + type + " (expected buy or cancel)";
    }

    private String buy(Map<String, String> params) {
        int eventId = intParam(params, "eventId", 1);
        int customerId = intParam(params, "customerId", 100);
        Event event = eventRepository.findById(eventId).orElse(null);
        if (event == null) {
            return "ERROR event not found: " + eventId;
        }
        try {
            Ticket ticket = ticketService.buyTicket(event, customer(customerId));
            return "OK type=buy eventId=" + eventId
                    + " customerId=" + customerId
                    + " ticketId=" + ticket.getId()
                    + " availableSeats=" + event.getAvailableSeats();
        } catch (IllegalStateException e) {
            return "ERROR type=buy eventId=" + eventId
                    + " customerId=" + customerId
                    + " reason=" + e.getMessage();
        }
    }

    private String cancel(Map<String, String> params) {
        int ticketId = intParam(params, "ticketId", 1);
        try {
            ticketService.cancelTicket(ticketId);
            return "OK type=cancel ticketId=" + ticketId;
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
