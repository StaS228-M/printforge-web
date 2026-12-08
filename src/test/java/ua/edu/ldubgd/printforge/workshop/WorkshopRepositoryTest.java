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
    @Autowired private EntityManager em;
    @Autowired private OrderService service;
    @Autowired private CatalogService catalog;

    private Account client;
    private Account otherClient;
    private Material pla;
    private Printer prusa;

    @BeforeEach
    void fixtures() {
        client = accounts.save(new Account("client@example.test", "Марко", "{disabled}", Role.CUSTOMER));
        otherClient = accounts.save(new Account("other@example.test", "Дарина", "{disabled}", Role.CUSTOMER));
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

        JobView job = service.start(new Actor("operator@example.test", true), orderId, printerId);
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
        service.start(new Actor("operator@example.test", true), order.id, printerId);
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
