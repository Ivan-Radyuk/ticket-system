package service;

import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import model.*;
import monitoring.ApplicationMetrics;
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
    private int ticketIdCounter = 1;

    public TicketService(TicketRepository ticketRepository,
                         EventRepository eventRepository) {
        this(ticketRepository, eventRepository,
                new ApplicationMetrics(new SimpleMeterRegistry()));
    }

    public TicketService(TicketRepository ticketRepository,
                         EventRepository eventRepository,
                         ApplicationMetrics metrics) {
        this.ticketRepository = ticketRepository;
        this.eventRepository = eventRepository;
        this.metrics = metrics;
    }


    public Ticket buyTicket(Event event, Customer customer) {
        Timer.Sample sample = metrics.startOperation();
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
        event.decrementSeats();
        try {
            eventRepository.save(event);
        } catch (RuntimeException e) {
            LOG.error("Не удалось сохранить мероприятие в хранилище: {}",
                    event.getName(), e);
            metrics.recordError(sample);
            throw e;
        }

        Ticket ticket = new Ticket(ticketIdCounter++, event, customer);
        try {
            ticketRepository.save(ticket);
        } catch (RuntimeException e) {
            LOG.error("Не удалось сохранить билет в хранилище: id={}",
                    ticket.getId(), e);
            metrics.recordError(sample);
            throw e;
        }

        LOG.info("Билет куплен: id={}, мероприятие={}, дата={}, покупатель={}, "
                + "осталось мест={}",
                ticket.getId(), event.getName(), event.getDate(),
                customer.getName(), event.getAvailableSeats());
        metrics.recordSuccess(sample);
        metrics.recordTicketSold();
        return ticket;
    }


    public void cancelTicket(int ticketId) {
        Timer.Sample sample = metrics.startOperation();
        Ticket ticket = ticketRepository.findById(ticketId).orElse(null);
        if (ticket == null) {
            IllegalStateException error =
                    new IllegalStateException("Ticket not found: " + ticketId);
            LOG.error("Отмена билета невозможна: билет с id={} не найден в хранилище",
                    ticketId, error);
            metrics.recordError(sample);
            throw error;
        }

        if (!ticket.isActive()) {
            IllegalStateException error =
                    new IllegalStateException(
                            "Ticket is already cancelled: " + ticketId);
            LOG.warn("Отмена билета невозможна: билет с id={} уже отменён",
                    ticketId, error);
            metrics.recordError(sample);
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
            metrics.recordError(sample);
            throw e;
        }

        LOG.info("Билет отменён: id={}, мероприятие={}, покупатель={}, осталось мест={}",
                ticket.getId(), ticket.getEvent().getName(),
                ticket.getCustomer().getName(),
                ticket.getEvent().getAvailableSeats());
        metrics.recordSuccess(sample);
        metrics.recordTicketCancelled();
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
}
