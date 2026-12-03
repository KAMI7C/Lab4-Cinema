package Lab1_Cinema.service;

import Lab1_Cinema.ApplicationConfig;
import Lab1_Cinema.model.Ticket;
import Lab1_Cinema.repository.TicketRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

public class TicketService {
    private record Seat(int sessionId, int number) { }

    private final Map<Seat, Instant> holds = new HashMap<>();
    private final int capacity;
    private final Duration holdTime;
    private final Supplier<Instant> now;
    private final byte[] cancellationKey;

    private static final Logger log = LoggerFactory.getLogger(TicketService.class);

    private final TicketRepository repository;
    private final MeterRegistry registry;

    // Метрики
    private final Counter operationsTotal;
    private final Counter successTotal;
    private final Counter errorTotal;
    private final Counter ticketsSoldTotal; // Индивидуальная метрика (Кинотеатр)

    public TicketService(TicketRepository repository, MeterRegistry registry) {
        this(repository, registry, new ApplicationConfig("dev", 20, 2), Instant::now, null);
    }

    public TicketService(TicketRepository repository, MeterRegistry registry, ApplicationConfig config,
                         Supplier<Instant> now, String cancellationKey) {
        this.capacity = config.capacity();
        this.holdTime = Duration.ofMinutes(config.holdMinutes());
        this.now = now;
        this.cancellationKey = cancellationKey == null || cancellationKey.isBlank()
                ? null : cancellationKey.getBytes(StandardCharsets.UTF_8);
        this.repository = repository;
        this.registry = registry;

        // Инициализация метрик
        this.operationsTotal = Counter.builder("application_operations_total")
                .description("Общее количество операций")
                .register(registry);
        this.successTotal = Counter.builder("application_operations_success_total")
                .description("Успешные операции")
                .register(registry);
        this.errorTotal = Counter.builder("application_operations_error_total")
                .description("Ошибочные операции")
                .register(registry);
        this.ticketsSoldTotal = Counter.builder("cinema_tickets_sold_total")
                .description("Количество проданных билетов")
                .register(registry);
    }

    public synchronized Instant reserveSeat(int sessionId, int seat) {
        if (seat < 1 || seat > capacity) {
            throw new IllegalArgumentException("Seat exceeds hall capacity: " + seat);
        }
        Instant current = now.get();
        holds.values().removeIf(expiry -> !expiry.isAfter(current));
        Seat place = new Seat(sessionId, seat);
        if (repository.isSeatTaken(sessionId, seat) || holds.containsKey(place)) {
            throw new IllegalArgumentException("Seat is already occupied");
        }
        Instant expires = current.plus(holdTime);
        holds.put(place, expires);
        return expires;
    }

    public synchronized boolean cancelReservation(int sessionId, int seat, String suppliedKey) {
        if (cancellationKey == null || suppliedKey == null ||
                !MessageDigest.isEqual(cancellationKey, suppliedKey.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        Instant expires = holds.remove(new Seat(sessionId, seat));
        return expires != null && expires.isAfter(now.get());
    }

    public synchronized void buyTicket(int sessionId, int seat) {
        operationsTotal.increment(); // Считаем общую операцию
        log.info("Запрос на покупку билета: сеанс={}, место={}", sessionId, seat);

        if (seat < 1 || seat > capacity) {
            errorTotal.increment();
            log.error("Ошибка покупки: место {} не существует", seat);
            throw new IllegalArgumentException("Такого места не существует");
        }

        Instant current = now.get();
        holds.values().removeIf(expiry -> !expiry.isAfter(current));
        if (repository.isSeatTaken(sessionId, seat) || holds.containsKey(new Seat(sessionId, seat))) {
            errorTotal.increment();
            log.warn("Попытка купить уже занятое место: сеанс={}, место={}", sessionId, seat);
            throw new IllegalArgumentException("Место уже занято");
        }

        try {
            Ticket ticket = new Ticket(sessionId, seat);
            repository.save(ticket);

            successTotal.increment();
            ticketsSoldTotal.increment(); // Индивидуальная метрика
            log.info("Билет успешно оформлен: сеанс={}, место={}", sessionId, seat);
        } catch (RuntimeException e) {
            errorTotal.increment();
            log.error("Ошибка при сохранении билета: сеанс={}, место={}", sessionId, seat, e);
            throw e;
        }
    }

    // Геттер для реестра
    public MeterRegistry getRegistry() {
        return registry;
    }
}
