package ua.edu.ldubgd.printforge.workshop;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

import static java.util.stream.Collectors.toMap;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopException.*;

@Service
@Transactional(readOnly = true)
public class CatalogService {
    private final MaterialRepository materials;
    private final PrinterRepository printers;
    private final OrderRepository orders;
    private final JobRepository jobs;

    CatalogService(MaterialRepository materials, PrinterRepository printers, OrderRepository orders,
                   JobRepository jobs) {
        this.materials = materials;
        this.printers = printers;
        this.orders = orders;
        this.jobs = jobs;
    }

    /** Lists inventory and printer compatibility using a single fetch query. */
    public List<MaterialView> materials() {
        return materials.findCatalog().stream().map(CatalogService::view).toList();
    }

    /** Returns a material and the printers that can use it. */
    public MaterialView material(long id) {
        return materials.findById(id).map(CatalogService::view)
                .orElseThrow(() -> notFound("Матеріал не знайдено"));
    }

    /** Adds a unique material and its selected printers. */
    @Transactional
    public MaterialView createMaterial(MaterialInput input) {
        String name = input.name().strip();
        if (materials.existsByNameIgnoreCase(name)) {
            throw conflict("Матеріал із такою назвою вже є");
        }
        Material material = new Material(name, input.stockGrams(), input.pricePerKg());
        setCompatibility(material, input.printerIds());
        return view(materials.save(material));
    }

    /** Changes inventory and pricing, rejecting a stale snapshot when a version is supplied. */
    @Transactional
    public MaterialView updateMaterial(long id, MaterialInput input) {
        Material material = lockMaterial(id);
        if (input.version() != null && input.version() != material.getVersion()) {
            throw conflict("Матеріал змінився після відкриття форми. Відкрийте картку знову й перевірте залишок.");
        }
        String name = input.name().strip();
        if (materials.existsByNameIgnoreCaseAndIdNot(name, id)) {
            throw conflict("Матеріал із такою назвою вже є");
        }
        material.updateInventory(name, input.stockGrams(), input.pricePerKg());
        setCompatibility(material, input.printerIds());
        materials.flush();
        return view(material);
    }

    /** Removes unused inventory entries while preserving past orders. */
    @Transactional
    public void deleteMaterial(long id) {
        Material material = lockMaterial(id);
        if (orders.existsByMaterialId(id)) {
            throw conflict("Цей матеріал уже є в замовленнях");
        }
        materials.delete(material);
    }

    /** Lists printers, occupancy and compatible materials without per-printer queries. */
    public List<PrinterView> printers() {
        return printerViews(Set.copyOf(jobs.findBusyPrinterIds()), materials.findCatalog());
    }

    /** Registers a printer. Material compatibility is configured from the inventory. */
    @Transactional
    public PrinterView createPrinter(PrinterInput input) {
        String name = input.name().strip();
        if (printers.existsByNameIgnoreCase(name)) {
            throw conflict("Принтер із такою назвою вже є");
        }
        Printer printer = printers.save(new Printer(name));
        return new PrinterView(printer.getId(), printer.getName(), false, List.of());
    }

    /** Returns current inventory and the active assignments of compatible printers. */
    public DispatchOptions dispatchOptions(long materialId) {
        Material material = materials.findById(materialId)
                .orElseThrow(() -> notFound("Матеріал не знайдено"));
        MaterialView inventory = view(material);
        if (inventory.printerIds().isEmpty()) {
            return new DispatchOptions(inventory, List.of());
        }
        Map<Long, Long> activeOrders = jobs.findActiveForPrinters(inventory.printerIds()).stream()
                .collect(toMap(job -> job.printer.getId(), job -> job.order.id));
        List<PrinterSlot> slots = material.getPrinters().stream()
                .sorted(Comparator.comparing(Printer::getName))
                .map(printer -> new PrinterSlot(printer.getId(), printer.getName(), activeOrders.get(printer.getId())))
                .toList();
        return new DispatchOptions(inventory, slots);
    }

    private List<PrinterView> printerViews(Set<Long> busy, List<Material> catalog) {
        Map<Long, List<String>> compatibility = new HashMap<>();
        for (Material material : catalog) {
            for (Printer printer : material.getPrinters()) {
                compatibility.computeIfAbsent(printer.getId(), unused -> new ArrayList<>()).add(material.getName());
            }
        }
        return printers.findAllByOrderByNameAsc().stream().map(printer -> new PrinterView(
                printer.getId(), printer.getName(), busy.contains(printer.getId()),
                compatibility.getOrDefault(printer.getId(), List.of()))).toList();
    }

    private Material lockMaterial(long id) {
        return materials.lockById(id).orElseThrow(() -> notFound("Матеріал не знайдено"));
    }

    private void setCompatibility(Material material, List<Long> ids) {
        if (ids == null) {
            return;
        }
        Set<Long> requested = Set.copyOf(ids);
        List<Printer> selected = printers.findAllById(requested);
        if (selected.size() != requested.size()) {
            throw badRequest("Один із вибраних принтерів не знайдено");
        }
        material.getPrinters().clear();
        material.getPrinters().addAll(selected);
    }

    private static MaterialView view(Material material) {
        List<Long> ids = material.getPrinters().stream().map(Printer::getId).sorted().toList();
        return new MaterialView(material.getId(), material.getName(), material.getStockGrams(),
                material.getPricePerKg(), ids, material.getVersion());
    }
}
