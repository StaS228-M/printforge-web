package ua.edu.ldubgd.printforge.workshop;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Instant;
import java.util.List;

public final class WorkshopDtos {
    public static final int MAX_ORDER_GRAMS = 20_000;

    private WorkshopDtos() {}

    public record Actor(String email, boolean operator) {}

    public record OrderInput(
            @NotBlank(message = "Введіть назву замовлення") @Size(max = 100, message = "Максимум 100 символів") String title,
            @Size(max = 1200, message = "Максимум 1200 символів") String description,
            @NotNull(message = "Оберіть матеріал") @Positive Long materialId,
            @Min(value = 1, message = "Мінімум 1 г")
            @Max(value = MAX_ORDER_GRAMS, message = "Максимум 20 000 г") Integer grams,
            @Schema(description = "Оператор уточнить масу перед запуском друку", defaultValue = "false") Boolean massUnknown,
            @Size(max = 2048, message = "Максимум 2048 символів") String modelUrl) {
        public OrderInput {
            massUnknown = Boolean.TRUE.equals(massUnknown);
            grams = massUnknown ? null : grams;
            modelUrl = modelUrl == null || modelUrl.isBlank() ? null : modelUrl.strip();
        }

        public OrderInput(String title, String description, Long materialId, Integer grams) {
            this(title, description, materialId, grams, false, null);
        }

        @AssertTrue(message = "Вкажіть масу або виберіть уточнення оператором")
        @Schema(hidden = true)
        public boolean isMassSpecified() {
            return massUnknown || grams != null;
        }

        @AssertTrue(message = "Введіть повне посилання на модель, яке починається з https:// або http://")
        @Schema(hidden = true)
        public boolean isModelUrlValid() {
            if (modelUrl == null) {
                return true;
            }
            try {
                URI url = URI.create(modelUrl);
                return url.getHost() != null && url.getRawUserInfo() == null
                        && ("https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme()));
            } catch (IllegalArgumentException invalidUrl) {
                return false;
            }
        }
    }

    public record OrderView(Long id, String title, String description, Long materialId,
                            String materialName, Integer grams, BigDecimal price, OrderStatus status,
                            String ownerName, Instant createdAt, String modelUrl) {}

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
    public record PrinterSlot(Long id, String name, Long activeOrderId) {
        public boolean busy() {
            return activeOrderId != null;
        }
    }
    public record DispatchOptions(MaterialView material, List<PrinterSlot> printers) {}
    public record JobView(Long id, Long printerId, String printerName, Instant startedAt, Instant finishedAt) {}
    public record StartInput(@NotNull(message = "Оберіть принтер") @Positive Long printerId) {}
    public record PrinterInput(@NotBlank(message = "Введіть назву принтера")
                               @Size(max = 80, message = "Максимум 80 символів") String name) {}
    public record Overview(long queued, long printing, long completed, long cancelled, List<OrderView> recent) {}
}
