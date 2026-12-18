package service;

import config.ApplicationConfig;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import model.*;
import monitoring.ApplicationMetrics;
import notification.ConsoleNotificationService;
import notification.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import repository.TicketRepository;
import repository.EventRepository;
import java.util.List;



public class TicketService {

    private static final Logger LOG = LoggerFactory.getLogger(TicketService.class);

    private final TicketRepository ticketRepository;
    private final EventRepository eventRepository;
    private final ApplicationMetrics metrics;
    private final ApplicationConfig config;
    private final NotificationService notificationService;
    private int ticketIdCounter;

    public TicketService(TicketRepository ticketRepository,
                         EventRepository eventRepository,
                         ApplicationConfig config) {
        this(ticketRepository, eventRepository,
                new ApplicationMetrics(new SimpleMeterRegistry()), config,
                new ConsoleNotificationService());
    }

    public TicketService(TicketRepository ticketRepository,
                         EventRepository eventRepository,
                         ApplicationMetrics metrics,
                         ApplicationConfig config) {
        this(ticketRepository, eventRepository, metrics, config,
                new ConsoleNotificationService());
    }

    public TicketService(TicketRepository ticketRepository,
                         EventRepository eventRepository,
                         ApplicationMetrics metrics,
                         ApplicationConfig config,
                         NotificationService notificationService) {
        this.ticketRepository = ticketRepository;
        this.eventRepository = eventRepository;
        this.metrics = metrics;
        this.config = config;
        this.notificationService = notificationService;
        this.ticketIdCounter = ticketRepository.findAll().stream()
                .mapToInt(Ticket::getId)
                .max()
                .orElse(0) + 1;
    }


    public Ticket buyTicket(Event event, Customer customer) {
        return buyTickets(event, customer, 1);
    }

    /**
     * Покупка заказа из нескольких билетов. Количество ограничено
     * параметрами конфигурации max.tickets.per.order и tickets.per.event.
     * Некорректные входные данные и нарушение лимитов отклоняются до изменения
     * состояния мероприятия и хранилища билетов.
     *
     * @param event    мероприятие
     * @param customer покупатель
     * @param count    количество билетов в заказе
     * @return первый билет заказа
     */
    public Ticket buyTickets(Event event, Customer customer, int count) {
        Timer.Sample sample = metrics.startOperation();
        if (event == null) {
            LOG.warn("Отказ: некорректные параметры покупки - мероприятие не задано");
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalArgumentException("Мероприятие не задано");
        }
        if (customer == null) {
            LOG.warn("Отказ: некорректные параметры покупки для мероприятия {} - "
                    + "покупатель не задан", event.getName());
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalArgumentException("Покупатель не задан");
        }
        LOG.info("Начало покупки билетов: мероприятие={}, покупатель={}, "
                        + "количество={}, окружение={}",
                event.getName(), customer.getName(), count, config.getEnvironment());
        if (!config.isTicketSaleEnabled()) {
            LOG.warn("Продажа билетов отключена в окружении {}",
                    config.getEnvironment());
            metrics.recordError(sample);
            throw new IllegalStateException(
                "Продажа билетов отключена в окружении " + config.getEnvironment());
        }
        if (count < 1) {
            LOG.warn("Некорректное количество билетов в заказе: {}", count);
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalArgumentException(
                "Количество билетов в заказе должно быть больше нуля: " + count);
        }
        int orderLimit = config.getMaxTicketsPerOrder();
        if (count > orderLimit) {
            LOG.warn("Превышен лимит заказа: {} > {} (окружение {})",
                    count, orderLimit, config.getEnvironment());
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalStateException(
                "Превышен лимит количества билетов в заказе: " + count
                    + " > " + orderLimit + " (окружение " + config.getEnvironment() + ")");
        }
        int eventLimit = config.getTicketsPerEvent();
        int activeTickets = countActiveTickets(event.getId());
        if (activeTickets + count > eventLimit) {
            LOG.warn("Превышен лимит билетов на мероприятие {}: {}+{} > {}",
                    event.getName(), activeTickets, count, eventLimit);
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalStateException(
                "Превышен лимит количества билетов на мероприятие " + event.getName()
                    + ": " + activeTickets + " + " + count + " > " + eventLimit
                    + " (окружение " + config.getEnvironment() + ")");
        }
        if (!event.hasAvailableSeats()) {
            LOG.warn("Покупка билета невозможна: свободных мест нет. "
                    + "Мероприятие={}, доступно мест={}",
                    event.getName(), event.getAvailableSeats());
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalStateException(
                "No available seats for event: " + event.getName()
            );
        }
        if (count > event.getAvailableSeats()) {
            LOG.warn("Недостаточно доступных билетов: запрошено {}, свободно {} "
                            + "(мероприятие={})",
                    count, event.getAvailableSeats(), event.getName());
            metrics.recordError(sample);
            metrics.recordTicketRejected();
            throw new IllegalStateException(
                "Недостаточно доступных билетов на мероприятие " + event.getName()
                    + ": запрошено " + count + ", свободно "
                    + event.getAvailableSeats());
        }
        event.decrementSeats(count);
        try {
            eventRepository.save(event);
        } catch (RuntimeException e) {
            event.incrementSeats(count);
            LOG.error("Не удалось сохранить мероприятие в хранилище: {}",
                    event.getName(), e);
            metrics.recordError(sample);
            throw e;
        }

        Ticket ticket = null;
        for (int i = 0; i < count; i++) {
            ticket = new Ticket(ticketIdCounter++, event, customer);
            try {
                ticketRepository.save(ticket);
            } catch (RuntimeException e) {
                event.incrementSeats(count - i);
                LOG.error("Не удалось сохранить билет в хранилище: id={}",
                        ticket.getId(), e);
                metrics.recordError(sample);
                throw e;
            }
            metrics.recordTicketSold();
        }

        LOG.info("Билет куплен: id={}, мероприятие={}, дата={}, покупатель={}, "
                + "осталось мест={}, заказ={} шт., окружение={}",
                ticket.getId(), event.getName(), event.getDate(),
                customer.getName(), event.getAvailableSeats(), count,
                config.getEnvironment());
        metrics.recordSuccess(sample);
        sendPurchaseNotification(ticket, customer, count);
        return ticket;
    }

    /**
     * Отправка уведомления - дополнительная операция. Её отказ не отменяет
     * уже успешно оформленный заказ, но фиксируется в журнале и метриках.
     */
    private void sendPurchaseNotification(Ticket ticket, Customer customer,
                                          int count) {
        try {
            notificationService.sendNotification(
                    "tickets purchased: ticketId=" + ticket.getId()
                            + ", event=" + ticket.getEvent().getName()
                            + ", customer=" + customer.getName()
                            + ", count=" + count);
            LOG.info("Уведомление покупателю отправлено: ticketId={}, покупатель={}",
                    ticket.getId(), customer.getName());
        } catch (RuntimeException e) {
            LOG.error("Ошибка дополнительной операции уведомления покупателя: "
                            + "ticketId={}, покупатель={}, причина={}",
                    ticket.getId(), customer.getName(), e.getMessage(), e);
            metrics.recordNotificationFailure();
        }
    }


    public void cancelTicket(int ticketId, String accessKey) {
        Timer.Sample sample = metrics.startOperation();
        LOG.info("Начало отмены билета: id={}, окружение={}",
                ticketId, config.getEnvironment());
        try {
            verifyAccessKey(accessKey);
            Ticket ticket = ticketRepository.findById(ticketId).orElse(null);
            if (ticket == null) {
                IllegalStateException error =
                        new IllegalStateException("Ticket not found: " + ticketId);
                LOG.error("Отмена билета невозможна: билет с id={} не найден в хранилище",
                        ticketId, error);
                throw error;
            }

            if (!ticket.isActive()) {
                IllegalStateException error =
                        new IllegalStateException(
                                "Ticket is already cancelled: " + ticketId);
                LOG.warn("Отмена билета невозможна: билет с id={} уже отменён",
                        ticketId, error);
                throw error;
            }

            ticket.cancel();
            ticket.getEvent().incrementSeats();
            try {
                eventRepository.save(ticket.getEvent());
                ticketRepository.save(ticket);
            } catch (RuntimeException e) {
                LOG.error("Не удалось сохранить отмену билета в хранилище: id={}",
                        ticketId, e);
                throw e;
            }

            LOG.info("Билет отменён: id={}, мероприятие={}, покупатель={}, осталось мест={}",
                    ticket.getId(), ticket.getEvent().getName(),
                    ticket.getCustomer().getName(),
                    ticket.getEvent().getAvailableSeats());
            metrics.recordSuccess(sample);
            metrics.recordTicketCancelled();
        } catch (RuntimeException e) {
            metrics.recordError(sample);
            throw e;
        }
    }

    public List<Ticket> getAllTickets() {
        return ticketRepository.findAll();
    }

    public List<Ticket> getTicketsByCustomer(int customerId) {
        return ticketRepository.findByCustomerId(customerId);
    }

    public List<Ticket> getTicketsByEvent(int eventId) {
        return ticketRepository.findByEventId(eventId);
    }

    private int countActiveTickets(int eventId) {
        int active = 0;
        for (Ticket ticket : ticketRepository.findByEventId(eventId)) {
            if (ticket.isActive()) {
                active++;
            }
        }
        return active;
    }

    private void verifyAccessKey(String accessKey) {
        String expected = config.getApiToken();
        if (expected == null) {
            LOG.error("Тестовый ключ доступа не настроен: операция отмены недоступна");
            throw new IllegalStateException(
                "Тестовый ключ доступа не настроен (app.api.token)");
        }
        if (accessKey == null || !expected.equals(accessKey)) {
            LOG.warn("Операция отмены отклонена: неверный ключ доступа");
            throw new IllegalStateException("Неверный ключ доступа");
        }
    }
}
