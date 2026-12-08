package ua.edu.ldubgd.printforge.workshop;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class WorkshopDtos {
    private WorkshopDtos() {}

    public record Actor(String email, boolean operator) {}

    public record OrderInput(
            @NotBlank(message = "Введіть назву замовлення") @Size(max = 100, message = "Максимум 100 символів") String title,
            @Size(max = 1200, message = "Максимум 1200 символів") String description,
            @NotNull(message = "Оберіть матеріал") @Positive Long materialId,
            @NotNull(message = "Введіть масу") @Min(value = 1, message = "Мінімум 1 г")
            @Max(value = 20000, message = "Максимум 20 000 г") Integer grams) {}

    public record OrderView(Long id, String title, String description, Long materialId,
                            String materialName, int grams, BigDecimal price, OrderStatus status,
                            String ownerName, Instant createdAt) {}

    /** Previous milestones can omit the author or date when those details were never stored. */
    public record OrderEventView(String title, String detail, String actorName, Instant occurredAt) {}

    public record MaterialInput(
            @NotBlank(message = "Введіть назву матеріалу") @Size(max = 80, message = "Максимум 80 символів") String name,
            @NotNull(message = "Введіть залишок") @Min(value = 0, message = "Залишок не може бути від’ємним")
            @Max(value = 10000000, message = "Максимум 10 000 000 г") Integer stockGrams,
            @NotNull(message = "Введіть ціну") @DecimalMin(value = "1", message = "Мінімум 1 грн/кг")
            @DecimalMax(value = "1000000", message = "Максимум 1 000 000 грн/кг")
            @Digits(integer = 7, fraction = 2, message = "До двох знаків після коми") BigDecimal pricePerKg,
            List<@NotNull @Positive Long> printerIds,
            @PositiveOrZero Long version) {}

    public record MaterialView(Long id, String name, int stockGrams, BigDecimal pricePerKg,
                               List<Long> printerIds, long version) {}
    public record PrinterView(Long id, String name, boolean busy, List<String> materials) {}
    public record JobView(Long id, Long printerId, String printerName, Instant startedAt, Instant finishedAt) {}
    public record StartInput(@NotNull(message = "Оберіть принтер") @Positive Long printerId) {}
    public record PrinterInput(@NotBlank(message = "Введіть назву принтера")
                               @Size(max = 80, message = "Максимум 80 символів") String name) {}
    public record Overview(long queued, long printing, long completed, List<OrderView> recent) {}
}
