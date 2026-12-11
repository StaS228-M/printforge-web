package ua.edu.ldubgd.printforge.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ua.edu.ldubgd.printforge.security.SecurityConfiguration;
import ua.edu.ldubgd.printforge.workshop.AccountRepository;
import ua.edu.ldubgd.printforge.workshop.CatalogService;
import ua.edu.ldubgd.printforge.workshop.OrderService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ua.edu.ldubgd.printforge.workshop.OrderStatus.PENDING;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@WebMvcTest(WorkshopController.class)
@Import({SecurityConfiguration.class, WebFormat.class})
class OrderPageTest {
    @Autowired private MockMvc mvc;
    @MockitoBean private AccountRepository accounts;
    @MockitoBean private OrderService orders;
    @MockitoBean private CatalogService catalog;

    @Test
    void rendersMaterialPriceAndStockInTheCreationForm() throws Exception {
        when(catalog.materials()).thenReturn(List.of(milkPla()));

        mvc.perform(get("/orders/new").with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("data-price-per-kg=\"860.00\"")))
                .andExpect(content().string(containsString("data-stock-grams=\"545\"")))
                .andExpect(content().string(containsString("Вартість матеріалу")));
    }

    @Test
    void acceptsTheWebFormWithAnExplicitlyDeferredMass() throws Exception {
        String link = "https://models.example.test/case.3mf";
        var input = new OrderInput("Корпус", "", 3L, null, true, link);
        var order = new OrderView(42L, "Корпус", "", 3L, milkPla().name(), null, null,
                PENDING, "Клієнт", Instant.EPOCH, link);
        when(orders.create(any(), eq(input))).thenReturn(order);

        mvc.perform(post("/orders").with(customer()).with(csrf())
                        .param("title", "Корпус").param("description", "").param("materialId", "3")
                        .param("massUnknown", "true").param("modelUrl", link))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/42"));
    }

    @Test
    void theWebFormDisplaysAMissingMassBesideItsInput() throws Exception {
        when(catalog.materials()).thenReturn(List.of(milkPla()));
        mvc.perform(post("/orders").with(customer()).with(csrf())
                        .param("title", "Корпус").param("materialId", "3"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Вкажіть масу або виберіть уточнення оператором")));
    }

    @Test
    void aWebDeletionWithoutConfirmationOnlyOpensThePrompt() throws Exception {
        mvc.perform(post("/orders/42/delete").with(customer()).with(csrf()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/orders/42?confirmDelete=true#delete-confirmation"));
        verify(orders, never()).delete(any(), eq(42L));
    }

    @Test
    void thePrinterAssignmentIsVisibleOnlyToTheOperator() throws Exception {
        var order = new OrderView(42L, "Корпус", "", 3L, milkPla().name(), 150, new BigDecimal("129.00"),
                PENDING, "Клієнт", Instant.EPOCH, null);
        when(orders.get(any(), eq(42L))).thenReturn(order);
        when(catalog.dispatchOptions(3L)).thenReturn(new DispatchOptions(milkPla(),
                List.of(new PrinterSlot(1L, "Prusa MK4", 7L))));

        mvc.perform(get("/orders/42").with(customer()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Чекаємо на вільний принтер.")))
                .andExpect(content().string(not(containsString("/orders/7#print-job"))));

        mvc.perform(get("/orders/42").with(user("operator@example.test").roles("OPERATOR")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Prusa MK4 · зайнятий")))
                .andExpect(content().string(containsString("/orders/7#print-job")));
    }

    private static MaterialView milkPla() {
        return new MaterialView(3L, "PLA · молочний", 545, new BigDecimal("860.00"), List.of(1L), 0);
    }

    private static RequestPostProcessor customer() {
        return user("client@example.test").roles("CUSTOMER");
    }
}
