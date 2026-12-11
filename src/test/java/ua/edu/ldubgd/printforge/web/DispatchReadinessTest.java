package ua.edu.ldubgd.printforge.web;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static ua.edu.ldubgd.printforge.workshop.OrderStatus.PENDING;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

class DispatchReadinessTest {
    @Test
    void distinguishesStockShortageIncompatibilityAndBusyPrintersFromReadyOrders() {
        List<PrinterView> printers = List.of(
                new PrinterView(1L, "Busy", true, List.of()),
                new PrinterView(2L, "Free", false, List.of()));
        List<MaterialView> materials = List.of(
                material(1, 30, List.of(2L)),
                material(2, 80, List.of()),
                material(3, 80, List.of(1L)),
                material(4, 80, List.of(1L, 2L)));

        Map<Long, DispatchReadiness.Signal> signals = DispatchReadiness.forOrders(
                List.of(order(1), order(2), order(3), order(4)), materials, printers, new WebFormat());

        assertThat(signals.get(1L)).isEqualTo(new DispatchReadiness.Signal(
                "Бракує матеріалу", "Є 30 г із потрібних 80 г.", "blocked", "Чекаємо на поповнення матеріалу."));
        assertThat(signals.get(2L).label()).isEqualTo("Немає сумісного принтера");
        assertThat(signals.get(3L).tone()).isEqualTo("waiting");
        assertThat(signals.get(3L).customerMessage()).isEqualTo("Чекаємо на вільний принтер.");
        assertThat(signals.get(4L).tone()).isEqualTo("ready");
    }

    @Test
    void unknownMassNeedsClarificationEvenWhenTheMaterialAndPrinterAreReady() {
        OrderView order = new OrderView(1L, "Кріплення", "", 1L, "PLA", null, null,
                PENDING, "Клієнт", Instant.EPOCH, null);
        var signal = DispatchReadiness.inspect(order, material(1, 80, List.of(2L)), Set.of(2L), new WebFormat());
        assertThat(signal.tone()).isEqualTo("blocked");
        assertThat(signal.label()).isEqualTo("Потрібно уточнити масу");
        assertThat(signal.customerMessage()).isEqualTo("Оператор уточнить масу моделі перед друком.");
    }

    private static MaterialView material(long id, int stock, List<Long> printers) {
        return new MaterialView(id, "PLA", stock, BigDecimal.TEN, printers, 0);
    }

    private static OrderView order(long id) {
        return new OrderView(id, "Кріплення", "", id, "PLA", 80,
                BigDecimal.ONE, PENDING, "Клієнт", Instant.EPOCH, null);
    }
}
