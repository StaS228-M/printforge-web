package ua.edu.ldubgd.printforge.workshop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.Locale;

import static ua.edu.ldubgd.printforge.workshop.OrderStatus.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopException.*;

@Service
@Transactional(readOnly = true)
public class OrderService {
    private static final Logger log = LoggerFactory.getLogger(OrderService.class);
    private static final Sort RECENT_FIRST = Sort.by(Sort.Direction.DESC, "createdAt", "id");

    private final OrderRepository orders;
    private final AccountRepository accounts;
    private final MaterialRepository materials;
    private final PrinterRepository printers;
    private final JobRepository jobs;
    private final Clock clock;

    OrderService(OrderRepository orders, AccountRepository accounts, MaterialRepository materials,
                 PrinterRepository printers, JobRepository jobs, Clock clock) {
        this.orders = orders;
        this.accounts = accounts;
        this.materials = materials;
        this.printers = printers;
        this.jobs = jobs;
        this.clock = clock;
    }

    /** Returns a stable, role-scoped page with optional free-text and status filters. */
    public Page<OrderView> list(Actor actor, String query, OrderStatus status, Pageable page) {
        if (page.getOffset() > Integer.MAX_VALUE) {
            throw badRequest("Номер сторінки перевищує допустиме значення.");
        }
        Pageable recent = PageRequest.of(page.getPageNumber(), page.getPageSize(), RECENT_FIRST);
        String term = query == null ? "" : query.strip().toLowerCase(Locale.ROOT);
        return orders.search(actor.email(), actor.operator(), term, status == null,
                status == null ? PENDING : status, recent).map(OrderService::view);
    }

    /** Summarizes the order states and returns the newest orders visible to the actor. */
    public Overview overview(Actor actor) {
        return new Overview(count(actor, PENDING), count(actor, IN_PROGRESS), count(actor, COMPLETED),
                list(actor, "", null, PageRequest.of(0, 5)).getContent());
    }

    /** Finds an order the current actor is allowed to see. */
    public OrderView get(Actor actor, long id) {
        return view(visible(actor, orders.findDetailedById(id).orElseThrow(OrderService::missing)));
    }

    /** Submits a pending order and snapshots the calculated cost. */
    @Transactional
    public OrderView create(Actor actor, OrderInput input) {
        Account owner = accounts.findByEmailIgnoreCase(actor.email())
                .orElseThrow(() -> forbidden("Обліковий запис недоступний"));
        PrintOrder order = new PrintOrder(owner, clock.instant());
        applyInput(order, input);
        return view(orders.save(order));
    }

    /** Edits a pending order and recalculates its cost with the selected material price. */
    @Transactional
    public OrderView update(Actor actor, long id, OrderInput input) {
        PrintOrder order = lock(actor, id);
        require(order, PENDING, "Редагувати можна лише замовлення в черзі");
        applyInput(order, input);
        return view(order);
    }

    /** Deletes a pending order that has never consumed material. */
    @Transactional
    public void delete(Actor actor, long id) {
        PrintOrder order = lock(actor, id);
        require(order, PENDING, "Видалити можна лише замовлення в черзі");
        orders.delete(order);
    }

    /** Cancels a pending order or stops an active job without restoring used material. */
    @Transactional
    public OrderView cancel(Actor actor, long id) {
        PrintOrder order = lock(actor, id);
        if (order.status == IN_PROGRESS) {
            requireOperator(actor);
            findJob(id).finishedAt = clock.instant();
        } else {
            require(order, PENDING, "Скасувати можна лише замовлення в черзі або в друці");
        }
        order.status = CANCELLED;
        log.info("Order {} cancelled", id);
        return view(order);
    }

    /** Returns the print job attached to a visible order. */
    public JobView job(Actor actor, long id) {
        get(actor, id);
        return view(findJob(id));
    }

    /** Claims a compatible, idle printer and consumes stock once in one transaction. */
    @Transactional
    public JobView start(Actor actor, long id, long printerId) {
        requireOperator(actor);
        PrintOrder order = lock(actor, id);
        require(order, PENDING, "Замовлення вже вибуло з черги");

        long materialId = order.material.getId();
        Material material = materials.lockById(materialId).orElseThrow(OrderService::missing);
        Printer printer = printers.lockById(printerId).orElseThrow(() -> notFound("Принтер не знайдено"));
        if (!materials.supports(materialId, printerId)) {
            throw conflict("Принтер не підтримує матеріал цього замовлення");
        }
        if (jobs.existsByPrinterIdAndFinishedAtIsNull(printerId)) {
            throw conflict("Принтер зараз зайнятий");
        }
        if (material.getStockGrams() < order.grams) {
            throw conflict("Матеріалу недостатньо для запуску друку");
        }

        material.consume(order.grams);
        order.status = IN_PROGRESS;
        PrintJob job = jobs.save(new PrintJob(order, printer, clock.instant()));
        log.info("Order {} started on printer {}, {} g consumed", id, printerId, order.grams);
        return view(job);
    }

    /** Closes an active job and makes the printer available again. */
    @Transactional
    public JobView complete(Actor actor, long id) {
        requireOperator(actor);
        PrintOrder order = lock(actor, id);
        require(order, IN_PROGRESS, "Завершити можна лише активний друк");
        PrintJob job = findJob(id);
        job.finishedAt = clock.instant();
        order.status = COMPLETED;
        log.info("Order {} completed", id);
        return view(job);
    }

    private long count(Actor actor, OrderStatus status) {
        return actor.operator() ? orders.countByStatus(status) : orders.countByOwnerEmailAndStatus(actor.email(), status);
    }

    private void applyInput(PrintOrder order, OrderInput input) {
        Material material = materials.findById(input.materialId()).orElseThrow(() -> badRequest("Оберіть наявний матеріал"));
        order.material = material;
        order.title = input.title().strip();
        order.description = input.description() == null ? "" : input.description().strip();
        order.grams = input.grams();
        order.price = material.getPricePerKg().multiply(BigDecimal.valueOf(input.grams()))
                .movePointLeft(3).setScale(2, RoundingMode.HALF_UP);
    }

    private PrintOrder lock(Actor actor, long id) {
        return visible(actor, orders.lockById(id).orElseThrow(OrderService::missing));
    }

    private static PrintOrder visible(Actor actor, PrintOrder order) {
        if (!actor.operator() && !order.owner.getEmail().equals(actor.email())) {
            throw missing();
        }
        return order;
    }

    private PrintJob findJob(long orderId) {
        return jobs.findByOrderId(orderId).orElseThrow(() -> notFound("Завдання друку ще не створено"));
    }

    private static WorkshopException missing() {
        return notFound("Замовлення не знайдено");
    }

    private static void require(PrintOrder order, OrderStatus expected, String message) {
        if (order.status != expected) {
            throw conflict(message);
        }
    }

    private static void requireOperator(Actor actor) {
        if (!actor.operator()) {
            throw forbidden("Дія доступна оператору майстерні");
        }
    }

    private static OrderView view(PrintOrder order) {
        return new OrderView(order.id, order.title, order.description, order.material.getId(),
                order.material.getName(), order.grams, order.price, order.status,
                order.owner.getDisplayName(), order.createdAt);
    }

    private static JobView view(PrintJob job) {
        return new JobView(job.id, job.printer.getId(), job.printer.getName(), job.startedAt, job.finishedAt);
    }
}
