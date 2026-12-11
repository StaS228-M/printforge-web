package ua.edu.ldubgd.printforge.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import ua.edu.ldubgd.printforge.security.SecurityConfiguration;
import ua.edu.ldubgd.printforge.workshop.Account;
import ua.edu.ldubgd.printforge.workshop.AccountRepository;
import ua.edu.ldubgd.printforge.workshop.CatalogService;
import ua.edu.ldubgd.printforge.workshop.OrderService;
import ua.edu.ldubgd.printforge.workshop.OrderStatus;
import ua.edu.ldubgd.printforge.workshop.Role;
import ua.edu.ldubgd.printforge.workshop.WorkshopException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@WebMvcTest({OrderApiController.class, MaterialApiController.class})
@Import(SecurityConfiguration.class)
class WorkshopApiTest {
    private static final String CUSTOMER_EMAIL = "client@example.test";
    private static final String OPERATOR_EMAIL = "operator@example.test";
    private static final String PASSWORD = "machine-test-only";
    private static final String HASH = new BCryptPasswordEncoder(4).encode(PASSWORD);

    @Autowired private MockMvc mvc;
    @MockitoBean private AccountRepository accounts;
    @MockitoBean private OrderService orders;
    @MockitoBean private CatalogService catalog;

    @BeforeEach
    void accounts() {
        when(accounts.findByEmailIgnoreCase(CUSTOMER_EMAIL)).thenReturn(Optional.of(
                new Account(CUSTOMER_EMAIL, "Client", HASH, Role.CUSTOMER)));
        when(accounts.findByEmailIgnoreCase(OPERATOR_EMAIL)).thenReturn(Optional.of(
                new Account(OPERATOR_EMAIL, "Operator", HASH, Role.OPERATOR)));
    }

    @Test
    void anonymousApiRequestGetsProblemAndChallenge() throws Exception {
        mvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists("WWW-Authenticate"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void customerCannotCreateMaterial() throws Exception {
        mvc.perform(post("/api/materials").with(customer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"PLA\",\"stockGrams\":10,\"pricePerKg\":100}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    void invalidOrderReportsFieldErrors() throws Exception {
        mvc.perform(post("/api/orders").with(customer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"\",\"materialId\":4,\"grams\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.title").exists())
                .andExpect(jsonPath("$.errors.grams").exists());
    }

    @Test
    void newOrderReturnsCreatedWithLocation() throws Exception {
        when(orders.create(any(), any())).thenReturn(new OrderView(32L, "Корпус", "", 4L, "PLA", 100,
                new BigDecimal("100.00"), OrderStatus.PENDING, "Client", Instant.EPOCH, null));

        mvc.perform(post("/api/orders").with(customer()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Корпус\",\"materialId\":4,\"grams\":100}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/orders/32")))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void modelOrderCanExplicitlyDeferTheMass() throws Exception {
        String modelUrl = "https://models.example.test/case.3mf";
        OrderInput input = new OrderInput("Корпус", "", 4L, null, true, modelUrl);
        when(orders.create(any(), eq(input))).thenReturn(new OrderView(32L, "Корпус", "", 4L, "PLA", null,
                null, OrderStatus.PENDING, "Client", Instant.EPOCH, modelUrl));

        mvc.perform(post("/api/orders").with(customer()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Корпус","description":"","materialId":4,"massUnknown":true,
                                 "modelUrl":"https://models.example.test/case.3mf"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.grams").doesNotExist())
                .andExpect(jsonPath("$.price").doesNotExist())
                .andExpect(jsonPath("$.modelUrl").value(modelUrl));
    }

    @Test
    void missingMassAndAnUnsupportedModelLinkHaveFieldErrors() throws Exception {
        mvc.perform(post("/api/orders").with(customer()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"title":"Корпус","materialId":4,"modelUrl":"ftp://models.example.test/case.stl"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.grams").exists())
                .andExpect(jsonPath("$.errors.modelUrl").exists());
    }

    @Test
    void nonexistentOrderReturns404() throws Exception {
        when(orders.get(any(), eq(98L))).thenThrow(WorkshopException.notFound("Замовлення не знайдено"));
        mvc.perform(get("/api/orders/98").with(customer()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void demoLoginUsesTheExistingAccountIdentity() throws Exception {
        String email = "client2@printforge.test";
        when(accounts.findByEmailIgnoreCase(email)).thenReturn(Optional.of(
                new Account(email, "Client", HASH, Role.CUSTOMER)));
        when(orders.get(new Actor(email, false), 98L)).thenThrow(WorkshopException.notFound("Замовлення не знайдено"));

        mvc.perform(get("/api/orders/98").with(httpBasic("client2", PASSWORD)))
                .andExpect(status().isNotFound());

        verify(orders).get(new Actor(email, false), 98L);
    }

    @Test
    void unknownApiRouteUsesProblemDetails() throws Exception {
        mvc.perform(get("/api/unknown").with(customer()).accept(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void unknownWebRouteShowsTheHtmlErrorPage() throws Exception {
        mvc.perform(get("/unknown-page").with(user("customer").roles("CUSTOMER"))
                        .accept(MediaType.TEXT_HTML))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(view().name("error/404"));
    }

    @Test
    void busyPrinterReturnsConflict() throws Exception {
        when(orders.start(any(), eq(32L), eq(4L))).thenThrow(WorkshopException.conflict("Принтер зараз зайнятий"));
        mvc.perform(post("/api/orders/32/job/start").with(operator()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"printerId\":4}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("Принтер зараз зайнятий"));
    }

    @Test
    void deletionReturnsNoContent() throws Exception {
        mvc.perform(delete("/api/orders/32").with(customer()))
                .andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    @Test
    void catalogCanBeReadByCustomer() throws Exception {
        when(catalog.materials()).thenReturn(List.of(new MaterialView(4L, "PLA", 120, BigDecimal.TEN, List.of(), 0L)));
        mvc.perform(get("/api/materials").with(customer()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].stockGrams").value(120));
    }

    @Test
    void browserFormCannotInvokeApiCancellation() throws Exception {
        mvc.perform(post("/api/orders/32/cancel").with(customer()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("confirm=yes"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void webMutationRequiresCsrfToken() throws Exception {
        mvc.perform(post("/logout")).andExpect(status().isForbidden());
    }

    private static RequestPostProcessor customer() { return httpBasic(CUSTOMER_EMAIL, PASSWORD); }
    private static RequestPostProcessor operator() { return httpBasic(OPERATOR_EMAIL, PASSWORD); }
}
