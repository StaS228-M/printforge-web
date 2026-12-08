package ua.edu.ldubgd.printforge.workshop;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static ua.edu.ldubgd.printforge.workshop.OrderStatus.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@ExtendWith(MockitoExtension.class)
class OrderServiceTest {
    private static final Actor OPERATOR = new Actor("operator@printforge.test", true);
    private static final Actor CUSTOMER = new Actor("client@printforge.test", false);
    private static final Instant TIME = Instant.parse("2026-12-08T08:00:00Z");

    @Mock private OrderRepository orders;
    @Mock private MaterialRepository materials;
    @Mock private AccountRepository accounts;
    @Mock private PrinterRepository printers;
    @Mock private JobRepository jobs;
    @Mock private OrderEventRepository events;

    private OrderService service;
    private Material material;
    private PrintOrder order;
    private Printer printer;
    private Account owner;

    @BeforeEach
    void setUp() {
        service = new OrderService(orders, accounts, materials, printers, jobs, events, Clock.fixed(TIME, ZoneOffset.UTC));
        owner = new Account(CUSTOMER.email(), "Клієнт", "{disabled}", Role.CUSTOMER);
        material = new Material("PLA", 300, new BigDecimal("912.25"));
        material.id = 8L;
        printer = new Printer("Prusa");
        printer.id = 9L;
        order = new PrintOrder(owner, TIME.minusSeconds(60));
        order.id = 7L;
        order.material = material;
        order.grams = 175;
    }

    @Test
    void quoteRoundsTheCostToTwoDecimalPlaces() {
        when(accounts.findByEmailIgnoreCase(CUSTOMER.email())).thenReturn(Optional.of(owner));
        when(materials.findById(8L)).thenReturn(Optional.of(material));
        when(orders.save(any(PrintOrder.class))).thenAnswer(call -> call.getArgument(0));

        OrderView result = service.create(CUSTOMER, new OrderInput("  Корпус  ", null, 8L, 175));
        assertThat(result.title()).isEqualTo("Корпус");
        assertThat(result.price()).isEqualByComparingTo("159.64");
        assertThat(result.status()).isEqualTo(PENDING);
        verify(events).save(argThat(event -> event.kind == OrderEvent.Kind.CREATED
                && event.actorName.equals("Клієнт") && event.occurredAt.equals(TIME)));
    }

    @Test
    void incompatiblePrinterLeavesStockAndOrderUntouched() {
        pendingJobFixtures();
        assertConflict(() -> service.start(OPERATOR, 7L, 9L), "не підтримує");
        assertThat(material.stockGrams).isEqualTo(300);
        assertThat(order.status).isEqualTo(PENDING);
        verifyNoInteractions(jobs, events);
    }

    @Test
    void occupiedPrinterRejectsAnotherOrder() {
        pendingJobFixtures();
        when(materials.supports(8L, 9L)).thenReturn(true);
        when(jobs.existsByPrinterIdAndFinishedAtIsNull(9L)).thenReturn(true);
        assertConflict(() -> service.start(OPERATOR, 7L, 9L), "зайнятий");
        verify(jobs, never()).save(any());
        verifyNoInteractions(events);
        assertThat(material.stockGrams).isEqualTo(300);
    }

    @Test
    void insufficientStockCannotStartJob() {
        pendingJobFixtures();
        when(materials.supports(8L, 9L)).thenReturn(true);
        material.stockGrams = 100;
        assertConflict(() -> service.start(OPERATOR, 7L, 9L), "недостатньо");
        verify(jobs, never()).save(any());
        verifyNoInteractions(events);
        assertThat(material.stockGrams).isEqualTo(100);
    }

    @Test
    void oneStartConsumesStockAndRetryDoesNotConsumeAgain() {
        pendingJobFixtures();
        withOperatorAccount();
        when(materials.supports(8L, 9L)).thenReturn(true);
        when(jobs.save(any(PrintJob.class))).thenAnswer(call -> call.getArgument(0));
        JobView job = service.start(OPERATOR, 7L, 9L);

        assertThat(job.printerId()).isEqualTo(9L);
        assertThat(order.status).isEqualTo(IN_PROGRESS);
        assertConflict(() -> service.start(OPERATOR, 7L, 9L), "вибуло");
        assertThat(material.stockGrams).isEqualTo(125);
        verify(jobs, times(1)).save(any());
        verify(events, times(1)).save(argThat(event -> event.kind == OrderEvent.Kind.STARTED
                && event.actorName.equals("Оператор") && event.occurredAt.equals(TIME)));
    }

    @Test
    void completionClosesJobAndMarksOrderComplete() {
        order.status = IN_PROGRESS;
        PrintJob job = activeJob();
        withOperatorAccount();
        assertThat(service.complete(OPERATOR, 7L).finishedAt()).isEqualTo(TIME);
        assertThat(job.finishedAt).isEqualTo(TIME);
        assertThat(order.status).isEqualTo(COMPLETED);
    }

    @Test
    void cancellationAfterStartClosesJobWithoutRestoringStock() {
        order.status = IN_PROGRESS;
        PrintJob job = activeJob();
        withOperatorAccount();

        assertThat(service.cancel(OPERATOR, 7L).status()).isEqualTo(CANCELLED);
        assertThat(job.finishedAt).isEqualTo(TIME);
        assertThat(material.stockGrams).isEqualTo(300);
    }

    @Test
    void customerCannotStartAJob() {
        assertThatThrownBy(() -> service.start(CUSTOMER, 7L, 9L))
                .isInstanceOfSatisfying(WorkshopException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(orders, jobs);
    }

    @Test
    void rejectsOffsetBeyondJpaIntegerLimit() {
        assertThatThrownBy(() -> service.list(CUSTOMER, "", null, PageRequest.of(Integer.MAX_VALUE, 12)))
                .isInstanceOfSatisfying(WorkshopException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(orders);
    }

    @Test
    void anotherCustomersOrderIsNotDisclosed() {
        when(orders.findDetailedById(7L)).thenReturn(Optional.of(order));
        assertThatThrownBy(() -> service.get(new Actor("other@printforge.test", false), 7L))
                .isInstanceOfSatisfying(WorkshopException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void anotherCustomerCannotLoadAnOrdersHistory() {
        when(orders.findDetailedById(7L)).thenReturn(Optional.of(order));
        assertThatThrownBy(() -> service.history(new Actor("other@printforge.test", false), 7L))
                .isInstanceOfSatisfying(WorkshopException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
        verifyNoInteractions(events, jobs);
    }

    private void withOperatorAccount() {
        when(accounts.findByEmailIgnoreCase(OPERATOR.email()))
                .thenReturn(Optional.of(new Account(OPERATOR.email(), "Оператор", "{disabled}", Role.OPERATOR)));
    }

    private void pendingJobFixtures() {
        when(orders.lockById(7L)).thenReturn(Optional.of(order));
        when(materials.lockById(8L)).thenReturn(Optional.of(material));
        when(printers.lockById(9L)).thenReturn(Optional.of(printer));
    }

    private PrintJob activeJob() {
        when(orders.lockById(7L)).thenReturn(Optional.of(order));
        PrintJob job = new PrintJob(order, printer, TIME.minusSeconds(60));
        when(jobs.findByOrderId(7L)).thenReturn(Optional.of(job));
        return job;
    }

    private static void assertConflict(ThrowingCallable action, String detail) {
        assertThatThrownBy(action).isInstanceOfSatisfying(WorkshopException.class, error -> {
            assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT);
            assertThat(error).hasMessageContaining(detail);
        });
    }
}
