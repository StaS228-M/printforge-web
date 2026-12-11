package ua.edu.ldubgd.printforge.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ua.edu.ldubgd.printforge.workshop.OrderService;
import ua.edu.ldubgd.printforge.workshop.OrderStatus;

import java.net.URI;
import java.util.List;

import static ua.edu.ldubgd.printforge.security.SecurityConfiguration.actor;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@RestController
@RequestMapping(path = "/api/orders", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Замовлення й друк")
class OrderApiController {
    private final OrderService orders;

    OrderApiController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    @Operation(summary = "Знайти доступні замовлення")
    OrdersPage list(Authentication auth, @RequestParam(defaultValue = "") @Size(max = 100) String q,
                    @RequestParam(required = false) OrderStatus status,
                    @RequestParam(defaultValue = "0") @Min(0) int page,
                    @RequestParam(defaultValue = "12") @Min(1) @Max(50) int size) {
        Page<OrderView> result = orders.list(actor(auth), q, status, PageRequest.of(page, size));
        return new OrdersPage(result.getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Переглянути замовлення")
    @ApiResponse(responseCode = "200", description = "Дані замовлення", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Замовлення немає або воно належить іншому клієнту")
    OrderView find(Authentication auth, @PathVariable long id) {
        return orders.get(actor(auth), id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Подати нове замовлення")
    @ApiResponse(responseCode = "201", description = "Створено. Посилання в заголовку Location")
    ResponseEntity<OrderView> create(Authentication auth, @Valid @RequestBody OrderInput input) {
        OrderView order = orders.create(actor(auth), input);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}").buildAndExpand(order.id()).toUri();
        return ResponseEntity.created(location).body(order);
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Оновити замовлення в черзі")
    @ApiResponse(responseCode = "200", description = "Замовлення оновлено", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "Поточний стан не дозволяє редагування")
    OrderView update(Authentication auth, @PathVariable long id, @Valid @RequestBody OrderInput input) {
        return orders.update(actor(auth), id, input);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Видалити замовлення до запуску друку",
            description = "Оператор також може видалити скасоване замовлення без завдання друку.")
    @ApiResponse(responseCode = "204", description = "Видалено")
    ResponseEntity<Void> delete(Authentication auth, @PathVariable long id) {
        orders.delete(actor(auth), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping(path = "/{id}/cancel", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Скасувати замовлення")
    OrderView cancel(Authentication auth, @PathVariable long id, @RequestBody EmptyAction input) {
        return orders.cancel(actor(auth), id);
    }

    @GetMapping("/{id}/job")
    @Operation(summary = "Переглянути завдання друку")
    @ApiResponse(responseCode = "200", description = "Дані завдання друку", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Завдання ще не створено або воно недоступне")
    JobView job(Authentication auth, @PathVariable long id) {
        return orders.job(actor(auth), id);
    }

    @PostMapping(path = "/{id}/job/start", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Запустити друк і списати матеріал. Доступно оператору")
    @ApiResponse(responseCode = "201", description = "Завдання створено. Посилання в заголовку Location")
    @ApiResponse(responseCode = "409", description = "Невідповідний стан, невідома маса, недоступний принтер чи нестача матеріалу")
    ResponseEntity<JobView> start(Authentication auth, @PathVariable long id, @Valid @RequestBody StartInput input) {
        JobView job = orders.start(actor(auth), id, input.printerId());
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/orders/{id}/job").buildAndExpand(id).toUri();
        return ResponseEntity.created(location).body(job);
    }

    @PostMapping(path = "/{id}/job/complete", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Позначити друк завершеним. Доступно оператору")
    JobView complete(Authentication auth, @PathVariable long id, @RequestBody EmptyAction input) {
        return orders.complete(actor(auth), id);
    }

    record OrdersPage(List<OrderView> items, int page, int size, long totalItems, int totalPages) {}
    record EmptyAction() {}
}
