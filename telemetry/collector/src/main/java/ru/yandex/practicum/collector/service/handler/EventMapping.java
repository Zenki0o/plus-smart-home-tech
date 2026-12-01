package ru.yandex.practicum.collector.service.handler;

import ru.yandex.practicum.collector.model.hub.HubEvent;
import ru.yandex.practicum.collector.model.sensor.SensorEvent;
import ru.yandex.practicum.kafka.telemetry.event.HubEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorEventAvro;

import java.time.Instant;

public final class EventMapping {

    private EventMapping() {
    }

    public static Instant timestamp(Instant timestamp) {
        return timestamp != null ? timestamp : Instant.now();
    }

    public static int orZero(Integer value) {
        return value == null ? 0 : value;
    }

    public static SensorEventAvro.Builder sensorEvent(SensorEvent event) {
        return SensorEventAvro.newBuilder()
                .setId(event.getId())
                .setHubId(event.getHubId())
                .setTimestamp(timestamp(event.getTimestamp()));
    }

    public static HubEventAvro.Builder hubEvent(HubEvent event) {
        return HubEventAvro.newBuilder()
                .setHubId(event.getHubId())
                .setTimestamp(timestamp(event.getTimestamp()));
    }
}
