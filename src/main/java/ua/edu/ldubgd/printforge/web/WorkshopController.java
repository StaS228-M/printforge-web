package ua.edu.ldubgd.printforge.web;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import ua.edu.ldubgd.printforge.workshop.CatalogService;
import ua.edu.ldubgd.printforge.workshop.OrderService;
import ua.edu.ldubgd.printforge.workshop.OrderStatus;
import ua.edu.ldubgd.printforge.workshop.WorkshopException;

import java.util.List;
import java.util.Set;

import static java.util.stream.Collectors.toSet;
import static ua.edu.ldubgd.printforge.security.SecurityConfiguration.actor;
import static ua.edu.ldubgd.printforge.workshop.OrderStatus.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@Controller
class WorkshopController {
    private static final int PAGE_SIZE = 8;
    private final OrderService orders;
    private final CatalogService catalog;
    private final WebFormat format;

    WorkshopController(OrderService orders, CatalogService catalog, WebFormat format) {
        this.orders = orders;
        this.catalog = catalog;
        this.format = format;
    }

    @ModelAttribute
    void navigation(Model model, Authentication auth, HttpServletRequest request) {
        if (auth != null) {
            model.addAttribute("viewer", actor(auth));
        }
        model.addAttribute("path", request.getRequestURI());
    }

    @GetMapping("/login")
    String login(Authentication auth) {
        return auth == null ? "login" : "redirect:/";
    }

    @GetMapping("/")
    String dashboard(Authentication auth, Model model) {
        Actor visitor = actor(auth);
        model.addAttribute("overview", orders.overview(visitor));
        if (visitor.operator()) {
            List<PrinterView> printers = catalog.printers();
            List<OrderView> waiting = orders.list(visitor, "", PENDING, PageRequest.of(0, 4)).getContent();
            model.addAttribute("printers", printers);
            model.addAttribute("freePrinters", printers.stream().filter(printer -> !printer.busy()).count());
            model.addAttribute("waiting", waiting);
            model.addAttribute("queueSignals", DispatchReadiness.forOrders(waiting, catalog.materials(), printers, format));
        }
        return "dashboard";
    }

    @GetMapping("/orders")
    String orders(Authentication auth, @RequestParam(defaultValue = "") String q,
                  @RequestParam(required = false) OrderStatus status, @RequestParam(defaultValue = "0") int page,
                  Model model) {
        orderList(auth, q, status, page, model);
        return "orders/list";
    }

    @GetMapping("/queue")
    String queue(Authentication auth, @RequestParam(defaultValue = "") String q,
                 @RequestParam(defaultValue = "PENDING") OrderStatus status,
                 @RequestParam(defaultValue = "0") int page, Model model) {
        Page<OrderView> results = orderList(auth, q, status, page, model);
        if (status == PENDING && results.hasContent()) {
            model.addAttribute("queueSignals", DispatchReadiness.forOrders(
                    results.getContent(), catalog.materials(), catalog.printers(), format));
        }
        return "queue";
    }

    @GetMapping("/orders/{id}")
    String order(Authentication auth, @PathVariable long id,
                 @RequestParam(defaultValue = "false") boolean confirmDelete, Model model) {
        Actor visitor = actor(auth);
        OrderView order = orders.get(visitor, id);
        model.addAttribute("order", order);
        model.addAttribute("events", orders.history(visitor, id).reversed());
        if (order.status() == PENDING) {
            DispatchOptions options = catalog.dispatchOptions(order.materialId());
            List<PrinterSlot> available = options.printers().stream().filter(printer -> !printer.busy()).toList();
            Set<Long> free = available.stream().map(PrinterSlot::id).collect(toSet());
            model.addAttribute("readiness", DispatchReadiness.inspect(order, options.material(), free, format));
            if (visitor.operator()) {
                model.addAttribute("availablePrinters", available);
                model.addAttribute("busyPrinters", options.printers().stream().filter(PrinterSlot::busy).toList());
            }
        }
        JobView job = null;
        if (order.status() != PENDING) {
            try {
                job = orders.job(visitor, id);
            } catch (WorkshopException absent) {
                if (order.status() != CANCELLED || absent.getStatus() != HttpStatus.NOT_FOUND) {
                    throw absent;
                }
            }
        }
        model.addAttribute("job", job);
        model.addAttribute("canDelete", order.status().canDelete(visitor.operator(), job != null));
        model.addAttribute("confirmDelete", confirmDelete);
        return "orders/detail";
    }

    @GetMapping("/orders/new")
    String newOrder(Model model) {
        model.addAttribute("orderInput", new OrderInput(null, null, null, null));
        return orderForm(model, null);
    }

    @PostMapping("/orders")
    String create(Authentication auth, @Valid @ModelAttribute OrderInput orderInput, BindingResult binding,
                  Model model, RedirectAttributes redirect) {
        if (binding.hasErrors()) {
            return orderForm(model, null);
        }
        try {
            OrderView order = orders.create(actor(auth), orderInput);
            return savedOrder(order.id(), redirect, "Замовлення додано до черги.");
        } catch (WorkshopException error) {
            binding.reject("order.rejected", error.getMessage());
            return orderForm(model, null);
        }
    }

    @GetMapping("/orders/{id}/edit")
    String edit(Authentication auth, @PathVariable long id,
                @RequestParam(defaultValue = "false") boolean clarifyMass, Model model) {
        Actor visitor = actor(auth);
        OrderView order = orders.get(visitor, id);
        if (order.status() != PENDING) {
            throw WorkshopException.conflict("Редагувати можна лише замовлення в черзі.");
        }
        boolean focusMass = clarifyMass && visitor.operator() && order.grams() == null;
        model.addAttribute("focusMass", focusMass);
        model.addAttribute("orderInput", new OrderInput(order.title(), order.description(), order.materialId(), order.grams(),
                order.grams() == null && !focusMass, order.modelUrl()));
        return orderForm(model, id);
    }

    @PostMapping("/orders/{id}/edit")
    String update(Authentication auth, @PathVariable long id, @Valid @ModelAttribute OrderInput orderInput,
                  BindingResult binding, Model model, RedirectAttributes redirect) {
        Actor visitor = actor(auth);
        orders.get(visitor, id);
        if (binding.hasErrors()) {
            return orderForm(model, id);
        }
        try {
            orders.update(visitor, id, orderInput);
            return savedOrder(id, redirect, "Замовлення оновлено.");
        } catch (WorkshopException error) {
            binding.reject("order.rejected", error.getMessage());
            return orderForm(model, id);
        }
    }

    @PostMapping("/orders/{id}/start")
    String start(Authentication auth, @PathVariable long id, @RequestParam long printerId, RedirectAttributes redirect) {
        try {
            orders.start(actor(auth), id, printerId);
            return savedOrder(id, redirect, "Друк розпочато. Матеріал списано із залишку.");
        } catch (WorkshopException error) {
            return failedOrder(id, redirect, error);
        }
    }

    @PostMapping("/orders/{id}/complete")
    String complete(Authentication auth, @PathVariable long id, RedirectAttributes redirect) {
        try {
            orders.complete(actor(auth), id);
            return savedOrder(id, redirect, "Друк завершено. Принтер вільний.");
        } catch (WorkshopException error) {
            return failedOrder(id, redirect, error);
        }
    }

    @PostMapping("/orders/{id}/cancel")
    String cancel(Authentication auth, @PathVariable long id, RedirectAttributes redirect) {
        try {
            orders.cancel(actor(auth), id);
            return savedOrder(id, redirect, "Замовлення скасовано.");
        } catch (WorkshopException error) {
            return failedOrder(id, redirect, error);
        }
    }

    @PostMapping("/orders/{id}/delete")
    String delete(Authentication auth, @PathVariable long id,
                  @RequestParam(defaultValue = "false") boolean confirmed, RedirectAttributes redirect) {
        if (!confirmed) {
            return "redirect:/orders/" + id + "?confirmDelete=true#delete-confirmation";
        }
        try {
            orders.delete(actor(auth), id);
        } catch (WorkshopException error) {
            return failedOrder(id, redirect, error);
        }
        redirect.addFlashAttribute("notice", "Замовлення видалено.");
        return "redirect:/orders";
    }

    @GetMapping("/materials")
    String materials(Model model) {
        model.addAttribute("materials", catalog.materials());
        return "materials/list";
    }

    @GetMapping("/materials/new")
    String newMaterial(Model model) {
        model.addAttribute("materialInput", new MaterialInput(null, null, null, List.of(), null));
        return materialForm(model, null);
    }

    @GetMapping("/materials/{id}/edit")
    String editMaterial(@PathVariable long id, Model model) {
        MaterialView material = catalog.material(id);
        model.addAttribute("materialInput",
                new MaterialInput(material.name(), material.stockGrams(), material.pricePerKg(),
                        material.printerIds(), material.version()));
        return materialForm(model, id);
    }

    @PostMapping("/materials")
    String createMaterial(@Valid @ModelAttribute MaterialInput materialInput, BindingResult binding, Model model,
                          RedirectAttributes redirect) {
        return saveMaterial(null, materialInput, binding, model, redirect);
    }

    @PostMapping("/materials/{id}/edit")
    String updateMaterial(@PathVariable long id, @Valid @ModelAttribute MaterialInput materialInput,
                          BindingResult binding, Model model, RedirectAttributes redirect) {
        catalog.material(id);
        return saveMaterial(id, materialInput, binding, model, redirect);
    }

    @PostMapping("/materials/{id}/delete")
    String deleteMaterial(@PathVariable long id, RedirectAttributes redirect) {
        try {
            catalog.deleteMaterial(id);
            redirect.addFlashAttribute("notice", "Матеріал видалено.");
        } catch (WorkshopException error) {
            if (error.getStatus() != HttpStatus.CONFLICT) {
                throw error;
            }
            redirect.addFlashAttribute("warning", error.getMessage());
        }
        return "redirect:/materials";
    }

    @GetMapping("/printers")
    String printers(Model model) {
        model.addAttribute("printers", catalog.printers());
        return "printers";
    }

    @GetMapping("/printers/new")
    String newPrinter(Model model) {
        model.addAttribute("printerInput", new PrinterInput(null));
        return "printer-form";
    }

    @PostMapping("/printers")
    String createPrinter(@Valid @ModelAttribute PrinterInput printerInput, BindingResult binding,
                         RedirectAttributes redirect) {
        if (binding.hasErrors()) {
            return "printer-form";
        }
        try {
            catalog.createPrinter(printerInput);
        } catch (WorkshopException error) {
            binding.reject("printer.rejected", error.getMessage());
            return "printer-form";
        }
        redirect.addFlashAttribute("notice", "Принтер додано. Сумісність задається в картці матеріалу.");
        return "redirect:/printers";
    }

    private Page<OrderView> orderList(Authentication auth, String query, OrderStatus status, int page, Model model) {
        if (page < 0 || query.length() > 100) {
            throw WorkshopException.badRequest("Уточніть параметри пошуку.");
        }
        Page<OrderView> results = orders.list(actor(auth), query, status, PageRequest.of(page, PAGE_SIZE));
        model.addAttribute("results", results);
        model.addAttribute("query", query);
        model.addAttribute("selectedStatus", status);
        model.addAttribute("statuses", OrderStatus.values());
        return results;
    }

    private String orderForm(Model model, Long id) {
        List<MaterialView> materials = catalog.materials();
        model.addAttribute("orderId", id);
        model.addAttribute("materials", materials);
        OrderInput input = (OrderInput) model.getAttribute("orderInput");
        Integer grams = input == null ? null : input.grams();
        if (grams != null && grams >= 1 && grams <= MAX_ORDER_GRAMS) {
            materials.stream().filter(material -> material.id().equals(input.materialId())).findFirst()
                    .ifPresent(material -> {
                        model.addAttribute("estimatedCost", OrderService.materialCost(material.pricePerKg(), grams));
                        if (material.stockGrams() < grams) {
                            model.addAttribute("shortageStock", material.stockGrams());
                        }
                    });
        }
        return id == null ? "orders/new" : "orders/edit";
    }

    private String saveMaterial(Long id, MaterialInput input, BindingResult binding, Model model,
                                RedirectAttributes redirect) {
        if (id != null && input.version() == null) {
            binding.reject("material.version", "Відкрийте картку матеріалу знову, щоб отримати поточний залишок.");
        }
        if (binding.hasErrors()) {
            return materialForm(model, id);
        }
        List<Long> printerIds = input.printerIds() == null ? List.of() : input.printerIds();
        MaterialInput form = new MaterialInput(input.name(), input.stockGrams(), input.pricePerKg(),
                printerIds, input.version());
        try {
            if (id == null) {
                catalog.createMaterial(form);
            } else {
                catalog.updateMaterial(id, form);
            }
        } catch (WorkshopException error) {
            binding.reject("material.rejected", error.getMessage());
            return materialForm(model, id);
        }
        redirect.addFlashAttribute("notice", id == null ? "Матеріал додано." : "Матеріал оновлено.");
        return "redirect:/materials";
    }

    private String materialForm(Model model, Long id) {
        model.addAttribute("materialId", id);
        model.addAttribute("printers", catalog.printers());
        return "materials/form";
    }

    private static String savedOrder(long id, RedirectAttributes redirect, String message) {
        redirect.addFlashAttribute("notice", message);
        return "redirect:/orders/" + id;
    }

    private static String failedOrder(long id, RedirectAttributes redirect, WorkshopException error) {
        if (error.getStatus() != HttpStatus.CONFLICT) {
            throw error;
        }
        redirect.addFlashAttribute("warning", error.getMessage());
        return "redirect:/orders/" + id;
    }
}
