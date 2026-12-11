package ru.yandex.practicum.order.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "inventory-service", fallbackFactory = InventoryClientFallbackFactory.class)
public interface InventoryClient {

    @PostMapping("/api/inventory/reserve")
    Result reserve(@RequestBody StockRequest request);

    @PostMapping("/api/inventory/release")
    Result release(@RequestBody StockRequest request);

    record StockRequest(Long productId, int quantity) {
    }

    record Result(boolean success) {
    }
}
