package ua.edu.ldubgd.printforge.workshop;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ua.edu.ldubgd.printforge.workshop.OrderEvent.Kind;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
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
    private final OrderEventRepository events;
    private final Clock clock;

    OrderService(OrderRepository orders, AccountRepository accounts, MaterialRepository materials,
                 PrinterRepository printers, JobRepository jobs, OrderEventRepository events, Clock clock) {
        this.orders = orders;
        this.accounts = accounts;
        this.materials = materials;
        this.printers = printers;
        this.jobs = jobs;
        this.events = events;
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
        return new Overview(count(actor, PENDING), count(actor, IN_PROGRESS), count(actor, COMPLETED), count(actor, CANCELLED),
                list(actor, "", null, PageRequest.of(0, 5)).getContent());
    }

    /** Finds an order the current actor is allowed to see. */
    public OrderView get(Actor actor, long id) {
        return view(visible(actor, orders.findDetailedById(id).orElseThrow(OrderService::missing)));
    }

    /** Returns the visible order's timeline, including known milestones for orders that predate event recording. */
    public List<OrderEventView> history(Actor actor, long id) {
        OrderView order = get(actor, id);
        List<OrderEvent> recorded = events.findByOrderIdOrderByOccurredAtAscIdAsc(id);
        EnumSet<Kind> recordedKinds = EnumSet.noneOf(Kind.class);
        recorded.forEach(event -> recordedKinds.add(event.kind));
        if (recordedKinds.contains(Kind.CREATED)) {
            return recorded.stream().map(OrderService::view).toList();
        }

        List<OrderEventView> history = legacyMilestones(order, recordedKinds);
        recorded.stream().map(OrderService::view).forEach(history::add);
        history.sort(Comparator.comparing(OrderEventView::occurredAt,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return List.copyOf(history);
    }

    /** Submits a pending order and snapshots the calculated cost. */
    @Transactional
    public OrderView create(Actor actor, OrderInput input) {
        Account owner = accountFor(actor);
        PrintOrder order = new PrintOrder(owner, clock.instant());
        applyInput(order, input);
        orders.save(order);
        record(actor, order, Kind.CREATED, materialSnapshot(order), order.createdAt);
        return view(order);
    }

    /** Edits a pending order and recalculates its cost with the selected material price. */
    @Transactional
    public OrderView update(Actor actor, long id, OrderInput input) {
        PrintOrder order = lock(actor, id);
        require(order, PENDING, "Редагувати можна лише замовлення в черзі");
        applyInput(order, input);
        record(actor, order, Kind.UPDATED, materialSnapshot(order), clock.instant());
        return view(order);
    }

    /** Removes an order that has no print job. Operators can also remove cancelled orders. */
    @Transactional
    public void delete(Actor actor, long id) {
        PrintOrder order = lock(actor, id);
        if (!order.status.canDelete(actor.operator(), jobs.existsByOrderId(id))) {
            throw conflict("Видалення доступне до запуску друку. Скасовані заявки без друку видаляє оператор.");
        }
        orders.delete(order);
    }

    /** Cancels a pending order or stops an active job without restoring used material. */
    @Transactional
    public OrderView cancel(Actor actor, long id) {
        PrintOrder order = lock(actor, id);
        Instant timestamp = clock.instant();
        String detail = "Скасовано до запуску друку.";
        if (order.status == IN_PROGRESS) {
            requireOperator(actor);
            PrintJob job = findJob(id);
            job.finishedAt = timestamp;
            detail = "Друк на принтері %s зупинено. Списання матеріалу збережено."
                    .formatted(job.printer.getName());
        } else {
            require(order, PENDING, "Скасувати можна лише замовлення в черзі або в друці");
        }
        order.status = CANCELLED;
        record(actor, order, Kind.CANCELLED, detail, timestamp);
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
        Integer grams = order.grams;
        if (grams == null) {
            throw conflict("Уточніть масу моделі в замовленні перед запуском друку");
        }

        long materialId = order.material.getId();
        Material material = materials.lockById(materialId).orElseThrow(OrderService::missing);
        Printer printer = printers.lockById(printerId).orElseThrow(() -> notFound("Принтер не знайдено"));
        if (!materials.supports(materialId, printerId)) {
            throw conflict("Принтер не підтримує матеріал цього замовлення");
        }
        if (jobs.existsByPrinterIdAndFinishedAtIsNull(printerId)) {
            throw conflict("Принтер зараз зайнятий");
        }
        if (material.getStockGrams() < grams) {
            throw conflict("Матеріалу недостатньо для запуску друку");
        }

        material.consume(grams);
        order.status = IN_PROGRESS;
        PrintJob job = jobs.save(new PrintJob(order, printer, clock.instant()));
        record(actor, order, Kind.STARTED, "На принтері %s списано %d г матеріалу."
                .formatted(printer.getName(), grams), job.startedAt);
        log.info("Order {} started on printer {}, {} g consumed", id, printerId, grams);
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
        record(actor, order, Kind.COMPLETED, "Принтер %s звільнено.".formatted(job.printer.getName()),
                job.finishedAt);
        log.info("Order {} completed", id);
        return view(job);
    }

    private long count(Actor actor, OrderStatus status) {
        return actor.operator() ? orders.countByStatus(status) : orders.countByOwnerEmailAndStatus(actor.email(), status);
    }

    private void applyInput(PrintOrder order, OrderInput input) {
        if (!input.isMassSpecified()) {
            throw badRequest("Вкажіть масу або виберіть уточнення оператором");
        }
        Material material = materials.findById(input.materialId()).orElseThrow(() -> badRequest("Оберіть наявний матеріал"));
        order.material = material;
        order.title = input.title().strip();
        order.description = input.description() == null ? "" : input.description().strip();
        order.modelUrl = input.modelUrl();
        order.grams = input.grams();
        order.price = order.grams == null ? null : materialCost(material.getPricePerKg(), order.grams);
    }

    public static BigDecimal materialCost(BigDecimal pricePerKg, int grams) {
        return pricePerKg.multiply(BigDecimal.valueOf(grams))
                .movePointLeft(3).setScale(2, RoundingMode.HALF_UP);
    }

    private List<OrderEventView> legacyMilestones(OrderView order, EnumSet<Kind> recordedKinds) {
        List<OrderEventView> milestones = new ArrayList<>();
        milestones.add(milestone(Kind.CREATED, "Дата створення з картки замовлення.", order.createdAt()));
        if (order.status() == PENDING) {
            return milestones;
        }

        PrintJob job = jobs.findByOrderId(order.id()).orElse(null);
        if (job != null && !recordedKinds.contains(Kind.STARTED)) {
            milestones.add(milestone(Kind.STARTED, "Призначений принтер %s.".formatted(job.printer.getName()),
                    job.startedAt));
        }
        if (order.status() == COMPLETED && !recordedKinds.contains(Kind.COMPLETED)) {
            milestones.add(milestone(Kind.COMPLETED, "Стан з картки замовлення.",
                    job == null ? null : job.finishedAt));
        }
        if (order.status() == CANCELLED && !recordedKinds.contains(Kind.CANCELLED)) {
            milestones.add(milestone(Kind.CANCELLED, "Стан з картки замовлення.",
                    job == null ? null : job.finishedAt));
        }
        return milestones;
    }

    private void record(Actor actor, PrintOrder order, Kind kind, String detail, Instant timestamp) {
        Account author = order.owner.getEmail().equals(actor.email()) ? order.owner : accountFor(actor);
        events.save(new OrderEvent(order, kind, detail, author, timestamp));
    }

    private Account accountFor(Actor actor) {
        return accounts.findByEmailIgnoreCase(actor.email())
                .orElseThrow(() -> forbidden("Обліковий запис недоступний"));
    }

    private static String materialSnapshot(PrintOrder order) {
        String mass = order.grams == null ? "масу уточнить оператор" : "маса %d г".formatted(order.grams);
        return "Матеріал %s, %s.".formatted(order.material.getName(), mass);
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
                order.owner.getDisplayName(), order.createdAt, order.modelUrl);
    }

    private static JobView view(PrintJob job) {
        return new JobView(job.id, job.printer.getId(), job.printer.getName(), job.startedAt, job.finishedAt);
    }

    private static OrderEventView view(OrderEvent event) {
        return new OrderEventView(event.kind.title, event.detail, event.actorName, event.occurredAt);
    }

    private static OrderEventView milestone(Kind kind, String detail, Instant timestamp) {
        return new OrderEventView(kind.title, detail, null, timestamp);
    }
}
