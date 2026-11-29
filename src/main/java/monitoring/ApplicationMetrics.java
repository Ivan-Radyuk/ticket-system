package monitoring;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Фасад над Micrometer: здесь собраны все метрики приложения.
 *
 * <p>Micrometer хранит имена метрик в своём формате (application.operations).
 * Prometheus Registry преобразует их в формат Prometheus: точки заменяются
 * на подчёркивания, а к счётчикам добавляется суффикс _total. Поэтому
 * application.operations превращается в application_operations_total,
 * application.operations.success - в application_operations_success_total,
 * application.operations.error - в application_operations_error_total.
 *
 * <p>Индивидуальная метрика предметной области (вариант 9 - система продажи
 * билетов): application.tickets.sold - проданные билеты,
 * application.tickets.rejected - отклонённые попытки купить занятое место,
 * application.tickets.cancelled - отменённые билеты.
 */
public class ApplicationMetrics {

    private static final String OPERATIONS = "application.operations";
    private static final String OPERATIONS_SUCCESS = "application.operations.success";
    private static final String OPERATIONS_ERROR = "application.operations.error";
    private static final String OPERATIONS_DURATION = "application.operations.duration";
    private static final String TICKETS_SOLD = "application.tickets.sold";
    private static final String TICKETS_REJECTED = "application.tickets.rejected";
    private static final String TICKETS_CANCELLED = "application.tickets.cancelled";

    private final MeterRegistry registry;
    private final Counter operationsTotal;
    private final Counter operationsSuccess;
    private final Counter operationsError;
    private final Timer operationsDuration;
    private final Counter ticketsSold;
    private final Counter ticketsRejected;
    private final Counter ticketsCancelled;

    public ApplicationMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.operationsTotal = Counter.builder(OPERATIONS)
                .description("Total number of application operations")
                .register(registry);
        this.operationsSuccess = Counter.builder(OPERATIONS_SUCCESS)
                .description("Number of successfully completed operations")
                .register(registry);
        this.operationsError = Counter.builder(OPERATIONS_ERROR)
                .description("Number of failed operations")
                .register(registry);
        this.operationsDuration = Timer.builder(OPERATIONS_DURATION)
                .description("Duration of application operations in seconds")
                .publishPercentileHistogram()
                .register(registry);
        this.ticketsSold = Counter.builder(TICKETS_SOLD)
                .description("Number of tickets sold")
                .register(registry);
        this.ticketsRejected = Counter.builder(TICKETS_REJECTED)
                .description("Number of rejected ticket purchase attempts")
                .register(registry);
        this.ticketsCancelled = Counter.builder(TICKETS_CANCELLED)
                .description("Number of cancelled tickets")
                .register(registry);
    }

    /** Начинает замер длительности операции. */
    public Timer.Sample startOperation() {
        return Timer.start(registry);
    }

    /** Успешная операция: всего операций, успешных операций и длительность. */
    public void recordSuccess(Timer.Sample sample) {
        operationsTotal.increment();
        operationsSuccess.increment();
        sample.stop(operationsDuration);
    }

    /** Ошибочная операция: всего операций, ошибок и длительность. */
    public void recordError(Timer.Sample sample) {
        operationsTotal.increment();
        operationsError.increment();
        sample.stop(operationsDuration);
    }

    /** Зафиксирован факт продажи билета. */
    public void recordTicketSold() {
        ticketsSold.increment();
    }

    /** Зафиксирована отклонённая попытка купить уже занятое место. */
    public void recordTicketRejected() {
        ticketsRejected.increment();
    }

    /** Зафиксирован факт отмены билета. */
    public void recordTicketCancelled() {
        ticketsCancelled.increment();
    }

    public MeterRegistry getRegistry() {
        return registry;
    }
}
