package Lab1_Cinema;

import Lab1_Cinema.repository.InMemoryTicketRepository;
import Lab1_Cinema.service.TicketService;
import io.micrometer.prometheus.PrometheusConfig;
import io.micrometer.prometheus.PrometheusMeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

public class Main {
    private static final Logger log = LoggerFactory.getLogger(Main.class);

    public static void main(String[] args) throws Exception {
        try {
            String path = System.getProperty("app.config", System.getenv("APP_CONFIG"));
            ApplicationConfig config = ApplicationConfig.load(Path.of(
                    path == null || path.isBlank() ? "config/dev.properties" : path));
            log.info("Configuration loaded: environment={}, capacity={}, holdMinutes={}",
                    config.environment(), config.capacity(), config.holdMinutes());
            String key = System.getenv("CINEMA_CANCEL_KEY");
            PrometheusMeterRegistry registry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT);
            try {
                if (args.length == 0) {
                    verify(config, registry, key);
                } else if (args.length == 1 && "--metrics".equals(args[0])) {
                    monitor(config, registry, key);
                } else {
                    throw new IllegalArgumentException("Supported argument: --metrics");
                }
            } finally {
                registry.close();
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            log.error("Startup or verification failed: {}", e.getMessage());
            System.exit(1);
        }
    }

    private static void verify(ApplicationConfig config, PrometheusMeterRegistry registry, String key) {
        Instant start = Instant.now();
        AtomicReference<Instant> time = new AtomicReference<>(start);
        TicketService service = new TicketService(new InMemoryTicketRepository(), registry, config, time::get, key);
        Instant expires = service.reserveSeat(1, config.capacity());
        if (!expires.equals(start.plus(Duration.ofMinutes(config.holdMinutes())))) {
            throw new IllegalStateException("Reservation expiry differs from configured hold time");
        }
        try {
            service.reserveSeat(1, config.capacity() + 1);
            throw new IllegalStateException("Reservation beyond capacity was accepted");
        } catch (IllegalArgumentException e) {
            log.info("Capacity check passed: {}", e.getMessage());
        }

        time.set(expires.minusMillis(1));
        try {
            service.reserveSeat(1, config.capacity());
            throw new IllegalStateException("Seat was available before expiry");
        } catch (IllegalArgumentException e) {
            log.info("Seat remained held until the configured expiry");
        }
        time.set(expires);
        service.reserveSeat(1, config.capacity());
        if (key != null && !key.isBlank()) {
            if (service.cancelReservation(1, config.capacity(), "") ||
                    !service.cancelReservation(1, config.capacity(), key)) {
                throw new IllegalStateException("Cancellation authorization failed");
            }
            service.reserveSeat(1, config.capacity());
            log.info("Cancellation credential verified");
        }
        log.info("SMOKE_OK environment={} capacity={} holdMinutes={}",
                config.environment(), config.capacity(), config.holdMinutes());
    }

    private static void monitor(ApplicationConfig config, PrometheusMeterRegistry registry, String key)
            throws Exception {
        TicketService service = new TicketService(new InMemoryTicketRepository(), registry, config, Instant::now, key);
        MetricsServer.start(registry);
        int seat = 1;
        while (!Thread.currentThread().isInterrupted()) {
            try {
                service.buyTicket(1, seat);
            } catch (IllegalArgumentException e) {
                log.debug("Purchase rejected: {}", e.getMessage());
            }
            seat = seat % config.capacity() + 1;
            Thread.sleep(3_000);
        }
    }
}
