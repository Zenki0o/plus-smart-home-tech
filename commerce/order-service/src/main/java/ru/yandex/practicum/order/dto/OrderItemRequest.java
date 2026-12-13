package ru.yandex.practicum.order.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record OrderItemRequest(

        @NotNull(message = "ID товара обязателен")
        @Positive(message = "ID товара должен быть положительным")
        Long productId,

        @NotNull(message = "Количество обязательно")
        @Positive(message = "Количество должно быть не менее 1")
        Integer quantity
) {
}
