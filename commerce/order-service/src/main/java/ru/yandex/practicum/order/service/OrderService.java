package ru.yandex.practicum.order.service;

import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import ru.yandex.practicum.order.client.InventoryClient;
import ru.yandex.practicum.order.client.InventoryClient.StockRequest;
import ru.yandex.practicum.order.client.ProductClient;
import ru.yandex.practicum.order.client.ProductClient.Product;
import ru.yandex.practicum.order.dto.CreateOrderRequest;
import ru.yandex.practicum.order.dto.OrderDto;
import ru.yandex.practicum.order.dto.OrderItemDto;
import ru.yandex.practicum.order.entity.CustomerOrder;
import ru.yandex.practicum.order.entity.OrderItem;
import ru.yandex.practicum.order.exception.InventoryServiceUnavailableException;
import ru.yandex.practicum.order.exception.NotFoundException;
import ru.yandex.practicum.order.exception.OrderProcessingException;
import ru.yandex.practicum.order.exception.ProductServiceUnavailableException;
import ru.yandex.practicum.order.repository.CustomerOrderRepository;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final CustomerOrderRepository customerOrderRepository;
    private final ProductClient productClient;
    private final InventoryClient inventoryClient;
    private final TransactionTemplate transactionTemplate;

    public OrderService(CustomerOrderRepository customerOrderRepository,
                        ProductClient productClient,
                        InventoryClient inventoryClient,
                        PlatformTransactionManager transactionManager) {
        this.customerOrderRepository = customerOrderRepository;
        this.productClient = productClient;
        this.inventoryClient = inventoryClient;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public OrderDto create(CreateOrderRequest request) {
        Map<Long, Integer> quantities = new LinkedHashMap<>();
        try {
            request.items().forEach(item ->
                    quantities.merge(item.productId(), item.quantity(), Math::addExact));
        } catch (ArithmeticException overflow) {
            throw new OrderProcessingException("Слишком большое количество товара", overflow);
        }

        Map<Long, Product> catalog = new HashMap<>();
        String statusDetails = null;
        List<CompletableFuture<CatalogProduct>> loads = quantities.keySet().stream()
                .map(productId -> CompletableFuture.supplyAsync(() -> loadProduct(productId)))
                .toList();
        for (CompletableFuture<CatalogProduct> load : loads) {
            CatalogProduct result = join(load);
            if (result.failure() != null) {
                log.warn("Каталог недоступен для товара {}", result.productId(), result.failure());
                statusDetails = "Заказ требует ручной проверки: каталог временно недоступен";
            } else {
                catalog.put(result.productId(), result.product());
            }
        }

        List<OrderItem> items = request.items().stream()
                .map(item -> toItem(item.productId(), item.quantity(), catalog.get(item.productId())))
                .toList();

        List<StockRequest> reserved = new ArrayList<>();
        try {
            if (statusDetails == null) {
                try {
                    for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
                        StockRequest stock = new StockRequest(entry.getKey(), entry.getValue());
                        reserve(stock);
                        reserved.add(stock);
                    }
                } catch (InventoryServiceUnavailableException failure) {
                    log.warn("Склад недоступен, заказ будет сохранён для ручной проверки", failure);
                    compensate(reserved, failure);
                    reserved.clear();
                    statusDetails = "Заказ требует ручной проверки: склад временно недоступен";
                }
            }
            String orderStatus = statusDetails == null ? "CONFIRMED" : "PENDING_CONFIRMATION";
            CustomerOrder order = new CustomerOrder(
                    request.customerName(),
                    request.customerEmail(),
                    items,
                    orderStatus,
                    statusDetails);
            return transactionTemplate.execute(status -> toDto(customerOrderRepository.save(order)));
        } catch (RuntimeException failure) {
            compensate(reserved, failure);
            throw failure;
        }
    }

    private static OrderItem toItem(Long productId, int quantity, Product product) {
        if (product == null) {
            return new OrderItem(
                    productId,
                    "Товар #" + productId + " (ожидает проверки)",
                    quantity,
                    BigDecimal.ZERO);
        }
        return new OrderItem(productId, product.name(), quantity, product.price());
    }

    private CatalogProduct loadProduct(Long productId) {
        try {
            return new CatalogProduct(productId, findActiveProduct(productId), null);
        } catch (ProductServiceUnavailableException failure) {
            return new CatalogProduct(productId, null, failure);
        }
    }

    private static CatalogProduct join(CompletableFuture<CatalogProduct> load) {
        try {
            return load.join();
        } catch (CompletionException failure) {
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw failure;
        }
    }

    private Product findActiveProduct(Long productId) {
        Product product;
        try {
            product = productClient.get(productId);
        } catch (ProductServiceUnavailableException unavailable) {
            throw unavailable;
        } catch (FeignException failure) {
            if (isTechnical(failure)) {
                throw new ProductServiceUnavailableException(productId, failure);
            }
            String message = failure.status() == 404
                    ? "Товар не найден: " + productId
                    : "Не удалось получить данные о товаре: " + productId;
            throw new OrderProcessingException(message, failure);
        }
        if (product == null || !Boolean.TRUE.equals(product.active())) {
            throw new OrderProcessingException("Товар снят с продажи: " + productId);
        }
        return product;
    }

    private void reserve(StockRequest stock) {
        try {
            InventoryClient.Result result = inventoryClient.reserve(stock);
            if (result == null || !result.success()) {
                throw new OrderProcessingException("Не удалось зарезервировать товар: " + stock.productId());
            }
        } catch (InventoryServiceUnavailableException unavailable) {
            throw unavailable;
        } catch (FeignException failure) {
            if (isTechnical(failure)) {
                throw new InventoryServiceUnavailableException(stock.productId(), failure);
            }
            String message = switch (failure.status()) {
                case 404 -> "Складская запись не найдена: ";
                case 409 -> "Недостаточно товара: ";
                default -> "Не удалось зарезервировать товар: ";
            };
            throw new OrderProcessingException(message + stock.productId(), failure);
        }
    }

    private static boolean isTechnical(FeignException failure) {
        int status = failure.status();
        return status < 0 || status >= 500;
    }

    private void compensate(List<StockRequest> reserved, RuntimeException original) {
        for (StockRequest stock : reserved.reversed()) {
            try {
                InventoryClient.Result result = inventoryClient.release(stock);
                if (result == null || !result.success()) {
                    throw new IllegalStateException("Склад не подтвердил снятие резерва");
                }
            } catch (RuntimeException failure) {
                original.addSuppressed(failure);
                log.error("Не удалось снять резерв товара {} в количестве {}",
                        stock.productId(), stock.quantity(), failure);
            }
        }
    }

    @Transactional(readOnly = true)
    public OrderDto get(Long id) {
        return toDto(require(id));
    }

    @Transactional(readOnly = true)
    public List<OrderDto> list() {
        return customerOrderRepository.findAll().stream().map(OrderService::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderDto> byEmail(String email) {
        return customerOrderRepository.findByCustomerEmailOrderById(email).stream().map(OrderService::toDto).toList();
    }

    private CustomerOrder require(Long id) {
        return customerOrderRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Заказ не найден: " + id));
    }

    private static OrderDto toDto(CustomerOrder order) {
        List<OrderItemDto> items = order.getItems().stream()
                .map(item -> new OrderItemDto(
                        item.getId(),
                        item.getProductId(),
                        item.getProductName(),
                        item.getQuantity(),
                        item.getPrice()
                ))
                .toList();
        return new OrderDto(
                order.getId(),
                order.getCustomerName(),
                order.getCustomerEmail(),
                order.getStatus(),
                order.getTotalPrice(),
                order.getStatusDetails(),
                order.getCreatedAt(),
                items
        );
    }

    private record CatalogProduct(Long productId, Product product, ProductServiceUnavailableException failure) {
    }
}
