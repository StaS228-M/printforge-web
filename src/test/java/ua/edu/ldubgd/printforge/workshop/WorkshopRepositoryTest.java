package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.transaction.TestTransaction;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ua.edu.ldubgd.printforge.workshop.OrderStatus.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@DataJpaTest(showSql = false, properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"})
@Import({OrderService.class, CatalogService.class})
class WorkshopRepositoryTest {
    @Autowired private AccountRepository accounts;
    @Autowired private OrderRepository orders;
    @Autowired private MaterialRepository materials;
    @Autowired private PrinterRepository printers;
    @Autowired private JobRepository jobs;
    @Autowired private OrderEventRepository events;
    @Autowired private EntityManager em;
    @Autowired private OrderService service;
    @Autowired private CatalogService catalog;

    private Account client;
    private Account otherClient;
    private Actor operator;
    private Material pla;
    private Printer prusa;

    @BeforeEach
    void fixtures() {
        client = accounts.save(new Account("client@example.test", "Марко", "{disabled}", Role.CUSTOMER));
        otherClient = accounts.save(new Account("other@example.test", "Дарина", "{disabled}", Role.CUSTOMER));
        Account staff = accounts.save(new Account("operator@example.test", "Олена", "{disabled}", Role.OPERATOR));
        operator = new Actor(staff.getEmail(), true);
        pla = new Material("PLA", 500, new BigDecimal("900.00"));
        prusa = printers.save(new Printer("Prusa"));
        pla.printers.add(prusa);
        materials.save(pla);
    }

    @Test
    void customerSearchCombinesOwnershipTextStatusAndPagination() {
        addOrder(client, "Настільний тримач", PENDING);
        addOrder(client, "Тримач для лампи", PENDING);
        addOrder(client, "Тримач завершений", COMPLETED);
        addOrder(otherClient, "Тримач для кабелю", PENDING);
        em.flush();
        em.clear();

        Page<PrintOrder> result = orders.search(client.getEmail(), false, "тримач", false, PENDING,
                PageRequest.of(0, 1, Sort.by(Sort.Direction.DESC, "id")));
        assertThat(result.getTotalElements()).isEqualTo(2);
        assertThat(result.getContent()).singleElement().satisfies(order -> {
            assertThat(order.title).isEqualTo("Тримач для лампи");
            assertThat(order.material.getName()).isEqualTo("PLA");
            assertThat(order.owner.getDisplayName()).isEqualTo("Марко");
        });
    }

    @Test
    void operatorSearchIncludesAllCustomersAndMatchesMaterial() {
        addOrder(client, "Підставка", PENDING);
        addOrder(otherClient, "Органайзер", COMPLETED);
        Page<PrintOrder> result = orders.search("operator@example.test", true, "pla", true, PENDING,
                PageRequest.of(0, 10));
        assertThat(result.getTotalPages()).isEqualTo(1);
        assertThat(result.getContent()).extracting(order -> order.title)
                .containsExactlyInAnyOrder("Підставка", "Органайзер");
    }

    @Test
    void activeJobMarksPrinterBusyAndAClosedJobReleasesIt() {
        PrintOrder order = addOrder(client, "Деталь", IN_PROGRESS);
        PrintJob job = jobs.save(new PrintJob(order, prusa, Instant.parse("2026-12-08T10:00:00Z")));
        assertThat(jobs.findBusyPrinterIds()).containsExactly(prusa.id);
        assertThat(catalog.dispatchOptions(pla.id).printers())
                .containsExactly(new PrinterSlot(prusa.id, prusa.getName(), order.id));
        assertThat(materials.supports(pla.id, prusa.id)).isTrue();
        job.finishedAt = Instant.parse("2026-12-08T11:00:00Z");
        jobs.flush();
        assertThat(jobs.findBusyPrinterIds()).isEmpty();
    }

    @Test
    void editingAndStartingExistingOrderUsesManagedMaterial() {
        long orderId = addOrder(client, "Деталь", PENDING).id;
        long materialId = pla.getId();
        long printerId = prusa.getId();
        em.flush();
        em.clear();

        OrderView changed = service.update(new Actor(client.getEmail(), false), orderId,
                new OrderInput("Деталь 2", "Опис", materialId, 60));
        assertThat(changed.price()).isEqualByComparingTo("54.00");
        em.flush();
        em.clear();

        JobView job = service.start(operator, orderId, printerId);
        assertThat(job.printerId()).isEqualTo(printerId);
        em.flush();
        em.clear();
        assertThat(materials.findById(materialId).orElseThrow().getStockGrams()).isEqualTo(440);
    }

    @Test
    void rejectsAnInventoryFormOpenedBeforeStockWasConsumed() {
        PrintOrder order = addOrder(client, "Накладка", PENDING);
        long printerId = prusa.getId();
        MaterialView before = catalog.material(pla.getId());
        service.start(operator, order.id, printerId);
        em.flush();
        em.clear();

        MaterialView afterStart = catalog.material(before.id());
        assertThat(afterStart.stockGrams()).isEqualTo(before.stockGrams() - order.grams);
        assertThat(afterStart.version()).isGreaterThan(before.version());
        MaterialInput staleForm = new MaterialInput(before.name(), before.stockGrams(), before.pricePerKg(),
                before.printerIds(), before.version());
        assertThatThrownBy(() -> catalog.updateMaterial(before.id(), staleForm))
                .isInstanceOfSatisfying(WorkshopException.class,
                        error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
    }

    @Test
    void recordsCreatedEditedStartedAndCompletedEventsWithTheActualActors() {
        Actor customer = new Actor(client.getEmail(), false);
        long orderId = service.create(customer, new OrderInput("Тримач", null, pla.id, 50)).id();
        service.update(operator, orderId, new OrderInput("Новий тримач", "Опис", pla.id, 70));
        service.start(operator, orderId, prusa.id);
        service.complete(operator, orderId);
        em.flush();
        em.clear();

        var timeline = service.history(customer, orderId);
        assertThat(timeline).extracting(OrderEventView::title)
                .containsExactly("Замовлення створено", "Замовлення оновлено", "Друк розпочато", "Друк завершено");
        assertThat(timeline).extracting(OrderEventView::actorName).containsExactly("Марко", "Олена", "Олена", "Олена");
        assertThat(timeline).extracting(OrderEventView::occurredAt).doesNotContainNull().isSorted();
        assertThat(timeline.get(2).detail()).contains("Prusa", "70 г");
        assertThat(service.history(operator, orderId)).isEqualTo(timeline);
    }

    @Test
    void capturesCancellationAndPreservesLegacyMilestonesAfterTheNextAction() {
        PrintOrder order = addOrder(client, "Підставка", IN_PROGRESS);
        order.createdAt = Instant.parse("2020-12-08T08:00:00Z");
        Instant started = order.createdAt.plusSeconds(60);
        jobs.save(new PrintJob(order, prusa, started));
        service.cancel(operator, order.id);
        em.flush();
        em.clear();

        var timeline = service.history(operator, order.id);
        assertThat(timeline).extracting(OrderEventView::title)
                .containsExactly("Замовлення створено", "Друк розпочато", "Замовлення скасовано");
        assertThat(timeline).extracting(OrderEventView::actorName).containsExactly(null, null, "Олена");
        assertThat(timeline.get(1).occurredAt()).isEqualTo(started);
        assertThat(timeline.get(2).detail()).contains("Prusa");
        assertThat(events.findByOrderIdOrderByOccurredAtAscIdAsc(order.id)).hasSize(1);
    }

    @Test
    void legacyCancellationBeforePrintingKeepsItsUnknownTimestamp() {
        PrintOrder order = addOrder(client, "Тримач для кабелів", CANCELLED);
        var timeline = service.history(operator, order.id);
        assertThat(timeline).extracting(OrderEventView::title)
                .containsExactly("Замовлення створено", "Замовлення скасовано");
        assertThat(timeline).extracting(OrderEventView::occurredAt).containsExactly(order.createdAt, null);
        assertThat(timeline).extracting(OrderEventView::actorName).containsOnlyNulls();
    }

    @Test
    void deletesPendingOrdersAndTheirEventsTogether() {
        Actor customer = new Actor(client.getEmail(), false);
        long orderId = service.create(customer, new OrderInput("Корпус", null, pla.id, 50)).id();
        assertThat(events.findByOrderIdOrderByOccurredAtAscIdAsc(orderId)).hasSize(1);

        service.delete(customer, orderId);
        em.flush();
        em.clear();
        assertThat(orders.findById(orderId)).isEmpty();
        assertThat(events.findByOrderIdOrderByOccurredAtAscIdAsc(orderId)).isEmpty();
    }

    @Test
    void deferredMassHasNoPriceUntilTheOperatorEntersIt() {
        Actor customer = new Actor(client.getEmail(), false);
        String link = "https://models.example.test/part.stl";
        long orderId = service.create(customer, new OrderInput("Кріплення", "", pla.id, null, true, link)).id();
        long materialId = pla.id;
        long printerId = prusa.id;
        em.flush();
        em.clear();

        OrderView waiting = service.get(customer, orderId);
        assertThat(waiting.grams()).isNull();
        assertThat(waiting.price()).isNull();
        assertThat(waiting.modelUrl()).isEqualTo(link);
        assertThatThrownBy(() -> service.start(operator, orderId, printerId))
                .isInstanceOf(WorkshopException.class).hasMessageContaining("Уточніть масу");
        assertThat(catalog.material(materialId).stockGrams()).isEqualTo(500);

        OrderView updated = service.update(operator, orderId, new OrderInput("Кріплення", "", materialId, 150, false, link));
        assertThat(updated.price()).isEqualByComparingTo("135.00");
        service.start(operator, orderId, printerId);
        assertThat(catalog.material(materialId).stockGrams()).isEqualTo(350);
    }

    @Test
    void theOperatorCanDeleteAnUnprintedCancellationButKeepsPrintHistory() {
        Actor customer = new Actor(client.getEmail(), false);
        Actor anotherCustomer = new Actor(otherClient.getEmail(), false);
        long cancelled = service.create(customer, new OrderInput("Корпус", "", pla.id, 50)).id();
        service.cancel(customer, cancelled);
        assertThat(service.overview(customer).cancelled()).isEqualTo(1);
        assertThat(service.overview(anotherCustomer).cancelled()).isZero();
        assertThat(service.history(customer, cancelled)).extracting(OrderEventView::title)
                .containsExactly("Замовлення створено", "Замовлення скасовано");
        assertThatThrownBy(() -> service.delete(customer, cancelled)).isInstanceOf(WorkshopException.class);
        service.delete(operator, cancelled);
        em.flush();
        assertThat(orders.existsById(cancelled)).isFalse();
        assertThat(events.findByOrderIdOrderByOccurredAtAscIdAsc(cancelled)).isEmpty();

        long started = service.create(customer, new OrderInput("Підставка", "", pla.id, 50)).id();
        service.start(operator, started, prusa.id);
        service.cancel(operator, started);
        assertThatThrownBy(() -> service.delete(operator, started)).isInstanceOf(WorkshopException.class);
        assertThat(service.get(customer, started).status()).isEqualTo(CANCELLED);
        assertThat(service.job(customer, started).finishedAt()).isNotNull();
    }

    @Test
    void rollingBackTheOrderTransactionRollsBackItsHistory() {
        Actor customer = new Actor(client.getEmail(), false);
        long orderId = service.create(customer, new OrderInput("Корпус", null, pla.id, 50)).id();
        assertThat(events.findByOrderIdOrderByOccurredAtAscIdAsc(orderId)).hasSize(1);

        TestTransaction.flagForRollback();
        TestTransaction.end();
        TestTransaction.start();
        assertThat(orders.findById(orderId)).isEmpty();
        assertThat(events.findByOrderIdOrderByOccurredAtAscIdAsc(orderId)).isEmpty();
    }

    private PrintOrder addOrder(Account account, String title, OrderStatus status) {
        PrintOrder order = new PrintOrder(account, Instant.parse("2026-12-08T08:00:00Z"));
        order.title = title;
        order.description = "";
        order.material = pla;
        order.grams = 50;
        order.price = new BigDecimal("45.00");
        order.status = status;
        return orders.save(order);
    }
}
