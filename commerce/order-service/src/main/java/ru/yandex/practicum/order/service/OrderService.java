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
import ru.yandex.practicum.order.exception.NotFoundException;
import ru.yandex.practicum.order.exception.OrderProcessingException;
import ru.yandex.practicum.order.repository.CustomerOrderRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final CustomerOrderRepository repository;
    private final ProductClient products;
    private final InventoryClient inventory;
    private final TransactionTemplate transaction;

    public OrderService(CustomerOrderRepository repository,
                        ProductClient products,
                        InventoryClient inventory,
                        PlatformTransactionManager manager) {
        this.repository = repository;
        this.products = products;
        this.inventory = inventory;
        this.transaction = new TransactionTemplate(manager);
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
        for (Long productId : quantities.keySet()) {
            catalog.put(productId, findActiveProduct(productId));
        }

        List<OrderItem> items = request.items().stream()
                .map(item -> {
                    Product product = catalog.get(item.productId());
                    return new OrderItem(item.productId(), product.name(), item.quantity(), product.price());
                })
                .toList();

        List<StockRequest> reserved = new ArrayList<>();
        try {
            for (Map.Entry<Long, Integer> entry : quantities.entrySet()) {
                StockRequest stock = new StockRequest(entry.getKey(), entry.getValue());
                reserve(stock);
                reserved.add(stock);
            }
            return transaction.execute(status -> toDto(repository.save(
                    new CustomerOrder(request.customerName(), request.customerEmail(), items))));
        } catch (RuntimeException failure) {
            compensate(reserved, failure);
            throw failure;
        }
    }

    private Product findActiveProduct(Long productId) {
        Product product;
        try {
            product = products.get(productId);
        } catch (FeignException failure) {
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
            InventoryClient.Result result = inventory.reserve(stock);
            if (result == null || !result.success()) {
                throw new OrderProcessingException("Не удалось зарезервировать товар: " + stock.productId());
            }
        } catch (FeignException failure) {
            String message = switch (failure.status()) {
                case 404 -> "Складская запись не найдена: ";
                case 409 -> "Недостаточно товара: ";
                default -> "Не удалось зарезервировать товар: ";
            };
            throw new OrderProcessingException(message + stock.productId(), failure);
        }
    }

    private void compensate(List<StockRequest> reserved, RuntimeException original) {
        for (StockRequest stock : reserved.reversed()) {
            try {
                InventoryClient.Result result = inventory.release(stock);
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
        return repository.findAll().stream().map(OrderService::toDto).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderDto> byEmail(String email) {
        return repository.findByCustomerEmailOrderById(email).stream().map(OrderService::toDto).toList();
    }

    private CustomerOrder require(Long id) {
        return repository.findById(id)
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
                null,
                order.getCreatedAt(),
                items
        );
    }
}
