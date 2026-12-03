package ru.yandex.practicum.collector.exception;

import java.util.Map;

public record ErrorResponse(int status, String error, Map<String, String> details) {

    public ErrorResponse(int status, String error) {
        this(status, error, Map.of());
    }
}
