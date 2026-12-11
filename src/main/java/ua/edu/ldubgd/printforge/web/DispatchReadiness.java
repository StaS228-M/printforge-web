package ua.edu.ldubgd.printforge.web;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

final class DispatchReadiness {
    record Signal(String label, String detail, String tone, String customerMessage) {}

    private DispatchReadiness() {}

    static Map<Long, Signal> forOrders(List<OrderView> orders, List<MaterialView> materials,
                                    List<PrinterView> printers, WebFormat format) {
        Map<Long, MaterialView> byId = materials.stream().collect(toMap(MaterialView::id, Function.identity()));
        Set<Long> free = freeIds(printers);
        return orders.stream().collect(toMap(OrderView::id,
                order -> inspect(order, byId.get(order.materialId()), free, format)));
    }

    static Set<Long> freeIds(List<PrinterView> printers) {
        return printers.stream().filter(printer -> !printer.busy()).map(PrinterView::id).collect(toSet());
    }

    static Signal inspect(OrderView order, MaterialView material, Set<Long> free, WebFormat format) {
        if (order.grams() == null) {
            return new Signal("Потрібно уточнити масу", "Вкажіть масу в картці замовлення.", "blocked",
                    "Оператор уточнить масу моделі перед друком.");
        }
        if (material == null) {
            return new Signal("Матеріал недоступний", "Оновіть сторінку, щоб перевірити замовлення.", "blocked",
                    "Оператор перевіряє наявність матеріалу.");
        }
        if (material.stockGrams() < order.grams()) {
            String detail = "Є %s із потрібних %s.".formatted(
                    format.grams(material.stockGrams()), format.grams(order.grams()));
            return new Signal("Бракує матеріалу", detail, "blocked", "Чекаємо на поповнення матеріалу.");
        }
        if (material.printerIds().isEmpty()) {
            return new Signal("Немає сумісного принтера", "Додайте сумісний принтер у картці матеріалу.", "blocked",
                    "Майстерня підбирає сумісний принтер.");
        }
        if (material.printerIds().stream().noneMatch(free::contains)) {
            return new Signal("Принтери зайняті", "Усі сумісні принтери зараз друкують.", "waiting",
                    "Чекаємо на вільний принтер.");
        }
        return new Signal("Готове до запуску", "Є вільний сумісний принтер.", "ready",
                "Замовлення готове до друку. Оператор призначить принтер.");
    }
}
