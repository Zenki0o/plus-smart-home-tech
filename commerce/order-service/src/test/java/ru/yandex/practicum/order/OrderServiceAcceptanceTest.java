package ru.yandex.practicum.order;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import feign.FeignException;
import feign.Request;
import feign.RequestTemplate;
import feign.Response;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import ru.yandex.practicum.order.client.InventoryClient;
import ru.yandex.practicum.order.client.InventoryClient.StockRequest;
import ru.yandex.practicum.order.client.ProductClient;
import ru.yandex.practicum.order.dto.CreateOrderRequest;
import ru.yandex.practicum.order.dto.OrderItemRequest;
import ru.yandex.practicum.order.exception.InventoryServiceUnavailableException;
import ru.yandex.practicum.order.exception.ProductServiceUnavailableException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest
@AutoConfigureMockMvc
@SuppressWarnings("unchecked")
class OrderServiceAcceptanceTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper json;

    @MockBean
    private ProductClient catalog;

    @MockBean
    private InventoryClient inventory;

    @Test
    void shouldCreateOrderStoreProductSnapshotAndFindOrderByIdAndEmail() throws Exception {
        when(catalog.get(1L)).thenReturn(new ProductClient.Product("Acceptance Smart Lamp", new BigDecimal("3490.00"), true));
        when(catalog.get(2L)).thenReturn(new ProductClient.Product("Acceptance Smart Plug", new BigDecimal("1290.00"), true));
        when(inventory.reserve(new StockRequest(1L, 2))).thenReturn(new InventoryClient.Result(true));
        when(inventory.reserve(new StockRequest(2L, 1))).thenReturn(new InventoryClient.Result(true));

        CreateOrderRequest request = new CreateOrderRequest(
                "Acceptance Buyer",
                "acceptance-buyer@example.com",
                List.of(
                        new OrderItemRequest(1L, 1),
                        new OrderItemRequest(1L, 1),
                        new OrderItemRequest(2L, 1)
                )
        );

        MvcResult createResponse = postJson("/api/orders", request);

        assertThat(status(createResponse))
                .as("POST /api/orders должен создавать заказ и возвращать HTTP 201 Created")
                .isEqualTo(201);
        verify(catalog, times(1)).get(1L);
        verify(catalog, times(1)).get(2L);
        verify(inventory).reserve(new StockRequest(1L, 2));
        verify(inventory).reserve(new StockRequest(2L, 1));
        Map<String, Object> created = readMap(createResponse);
        Long orderId = asLong(created.get("id"));
        assertThat(orderId)
                .as("Созданный заказ должен содержать поле id")
                .isNotNull();
        assertThat(created.get("status"))
                .as("Новый заказ должен сохраняться в статусе CONFIRMED")
                .isEqualTo("CONFIRMED");
        assertThat(asDecimal(created.get("totalPrice")))
                .as("order-service должен сам рассчитывать totalPrice по данным каталога")
                .isEqualByComparingTo("8270.00");
        assertThat((List<?>) created.get("items"))
                .as("Заказ должен хранить позиции заказа")
                .hasSize(3)
                .anySatisfy(item -> assertThat((Map<String, Object>) item)
                        .as("Позиция заказа должна хранить снимок названия и цены товара из каталога")
                        .containsEntry("productName", "Acceptance Smart Lamp")
                        .containsEntry("productId", 1)
                        .containsEntry("quantity", 1));

        MvcResult byIdResponse = mvc.perform(get("/api/orders/{id}", orderId)).andReturn();

        assertThat(status(byIdResponse))
                .as("GET /api/orders/{id} должен возвращать созданный заказ")
                .isEqualTo(200);
        assertThat(readMap(byIdResponse).get("customerEmail"))
                .as("GET /api/orders/{id} должен вернуть заказ с ожидаемым email клиента")
                .isEqualTo("acceptance-buyer@example.com");

        MvcResult byEmailResponse = mvc.perform(get("/api/orders/by-email")
                        .param("email", "acceptance-buyer@example.com"))
                .andReturn();

        assertThat(status(byEmailResponse))
                .as("GET /api/orders/by-email?email=... должен возвращать заказы клиента")
                .isEqualTo(200);
        assertThat(readList(byEmailResponse))
                .as("Поиск заказов по email должен вернуть созданный заказ")
                .anySatisfy(item -> assertThat(item)
                        .containsEntry("customerEmail", "acceptance-buyer@example.com"));
    }

    @Test
    void shouldReturnBadRequestForInvalidOrderPayload() throws Exception {
        CreateOrderRequest invalidRequest = new CreateOrderRequest(
                "",
                "not-an-email",
                List.of()
        );

        MvcResult response = postJson("/api/orders", invalidRequest);

        assertThat(status(response))
                .as("POST /api/orders с невалидным телом запроса должен возвращать HTTP 400 Bad Request")
                .isEqualTo(400);
        assertThat(readMap(response))
                .as("Ответ ошибки должен содержать сообщение и детали валидации")
                .containsKeys("message", "validationErrors");
    }

    @Test
    void shouldRejectUnknownInactiveAndOutOfStockProducts() throws Exception {
        when(catalog.get(9L)).thenThrow(feignStatus(404));
        CreateOrderRequest missing = new CreateOrderRequest(
                "Buyer", "missing-product@example.com", List.of(new OrderItemRequest(9L, 1)));

        MvcResult missingResponse = postJson("/api/orders", missing);

        assertThat(status(missingResponse)).isEqualTo(422);
        assertThat(readMap(missingResponse).get("message").toString())
                .contains("не найден")
                .doesNotContain("Feign");
        verify(inventory, never()).reserve(any());

        when(catalog.get(8L)).thenReturn(new ProductClient.Product("Archived Lamp", BigDecimal.TEN, false));
        CreateOrderRequest inactive = new CreateOrderRequest(
                "Buyer", "inactive-product@example.com", List.of(new OrderItemRequest(8L, 1)));

        MvcResult inactiveResponse = postJson("/api/orders", inactive);

        assertThat(status(inactiveResponse)).isEqualTo(422);
        assertThat(readMap(inactiveResponse).get("message").toString()).contains("снят с продажи");

        when(catalog.get(7L)).thenReturn(new ProductClient.Product("Lamp", BigDecimal.TEN, true));
        when(inventory.reserve(new StockRequest(7L, 5))).thenThrow(feignStatus(409));
        CreateOrderRequest shortage = new CreateOrderRequest(
                "Buyer", "shortage@example.com", List.of(new OrderItemRequest(7L, 5)));

        MvcResult shortageResponse = postJson("/api/orders", shortage);

        assertThat(status(shortageResponse)).isEqualTo(422);
        assertThat(readMap(shortageResponse).get("message").toString()).contains("Недостаточно товара");
    }

    @Test
    void shouldReleaseEarlierStockWhenLaterReservationFails() throws Exception {
        ProductClient.Product product = new ProductClient.Product("Lamp", BigDecimal.TEN, true);
        when(catalog.get(1L)).thenReturn(product);
        when(catalog.get(2L)).thenReturn(product);
        when(inventory.reserve(new StockRequest(1L, 2))).thenReturn(new InventoryClient.Result(true));
        when(inventory.reserve(new StockRequest(2L, 1))).thenReturn(new InventoryClient.Result(false));
        when(inventory.release(new StockRequest(1L, 2))).thenReturn(new InventoryClient.Result(true));

        CreateOrderRequest request = new CreateOrderRequest(
                "Buyer",
                "rollback@example.com",
                List.of(new OrderItemRequest(1L, 2), new OrderItemRequest(2L, 1))
        );

        assertThat(status(postJson("/api/orders", request))).isEqualTo(422);
        verify(inventory).release(new StockRequest(1L, 2));
        assertThat(readList(mvc.perform(get("/api/orders/by-email")
                        .param("email", "rollback@example.com"))
                .andReturn())).isEmpty();
    }

    @Test
    void shouldSavePendingOrderWhenCatalogIsTechnicallyUnavailable() throws Exception {
        when(catalog.get(5L)).thenThrow(feignStatus(503));
        CreateOrderRequest request = new CreateOrderRequest(
                "Buyer",
                "catalog-down@example.com",
                List.of(new OrderItemRequest(5L, 2))
        );

        MvcResult response = postJson("/api/orders", request);

        assertThat(status(response)).isEqualTo(201);
        Map<String, Object> created = readMap(response);
        assertThat(created.get("status")).isEqualTo("PENDING_CONFIRMATION");
        assertThat(created.get("statusDetails").toString()).contains("ручной проверки");
        assertThat(asDecimal(created.get("totalPrice"))).isEqualByComparingTo("0");
        assertThat((List<?>) created.get("items"))
                .singleElement()
                .satisfies(item -> assertThat((Map<String, Object>) item)
                        .containsEntry("productName", "Товар #5 (ожидает проверки)")
                        .containsEntry("productId", 5)
                        .containsEntry("quantity", 2));
        verify(inventory, never()).reserve(any());
    }

    @Test
    void shouldSavePendingOrderWhenOpenCircuitBlocksCatalog() throws Exception {
        when(catalog.get(6L)).thenThrow(new ProductServiceUnavailableException(6L, new IllegalStateException("circuit open")));
        CreateOrderRequest request = new CreateOrderRequest(
                "Buyer",
                "catalog-open@example.com",
                List.of(new OrderItemRequest(6L, 1))
        );

        MvcResult response = postJson("/api/orders", request);

        assertThat(status(response)).isEqualTo(201);
        assertThat(readMap(response).get("status")).isEqualTo("PENDING_CONFIRMATION");
        verify(inventory, never()).reserve(any());
    }

    @Test
    void shouldSavePendingOrderWhenWarehouseIsTechnicallyUnavailable() throws Exception {
        when(catalog.get(4L)).thenReturn(new ProductClient.Product("Sensor", new BigDecimal("990.00"), true));
        when(inventory.reserve(new StockRequest(4L, 1))).thenThrow(feignStatus(503));
        CreateOrderRequest request = new CreateOrderRequest(
                "Buyer",
                "warehouse-down@example.com",
                List.of(new OrderItemRequest(4L, 1))
        );

        MvcResult response = postJson("/api/orders", request);

        assertThat(status(response)).isEqualTo(201);
        Map<String, Object> created = readMap(response);
        assertThat(created.get("status")).isEqualTo("PENDING_CONFIRMATION");
        assertThat(created.get("statusDetails").toString()).contains("склад");
        assertThat((List<?>) created.get("items"))
                .singleElement()
                .satisfies(item -> assertThat((Map<String, Object>) item)
                        .containsEntry("productName", "Sensor"));
    }

    @Test
    void shouldReleaseConfirmedStockAndSavePendingOrderWhenLaterReservationDegrades() throws Exception {
        ProductClient.Product product = new ProductClient.Product("Lamp", BigDecimal.TEN, true);
        when(catalog.get(1L)).thenReturn(product);
        when(catalog.get(3L)).thenReturn(product);
        when(inventory.reserve(new StockRequest(1L, 2))).thenReturn(new InventoryClient.Result(true));
        when(inventory.reserve(new StockRequest(3L, 1)))
                .thenThrow(new InventoryServiceUnavailableException(3L, new IllegalStateException("timeout")));
        when(inventory.release(new StockRequest(1L, 2))).thenReturn(new InventoryClient.Result(true));

        CreateOrderRequest request = new CreateOrderRequest(
                "Buyer",
                "partial-warehouse@example.com",
                List.of(new OrderItemRequest(1L, 2), new OrderItemRequest(3L, 1))
        );

        MvcResult response = postJson("/api/orders", request);

        assertThat(status(response)).isEqualTo(201);
        assertThat(readMap(response).get("status")).isEqualTo("PENDING_CONFIRMATION");
        verify(inventory).release(new StockRequest(1L, 2));
    }

    private MvcResult postJson(String url, Object body) throws Exception {
        return mvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(body)))
                .andReturn();
    }

    private static int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    private Map<String, Object> readMap(MvcResult result) throws Exception {
        return json.readValue(result.getResponse().getContentAsString(StandardCharsets.UTF_8), new TypeReference<>() {
        });
    }

    private List<Map<String, Object>> readList(MvcResult result) throws Exception {
        return json.readValue(result.getResponse().getContentAsString(StandardCharsets.UTF_8), new TypeReference<>() {
        });
    }

    private static Long asLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }

    private static BigDecimal asDecimal(Object value) {
        return new BigDecimal(value.toString());
    }

    private static FeignException feignStatus(int status) {
        Request request = Request.create(
                Request.HttpMethod.GET,
                "/test",
                Map.of(),
                null,
                StandardCharsets.UTF_8,
                new RequestTemplate());
        return FeignException.errorStatus(
                "test",
                Response.builder()
                        .status(status)
                        .reason("error")
                        .request(request)
                        .headers(Map.of())
                        .body(new byte[0])
                        .build());
    }
}
