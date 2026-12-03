package ru.yandex.practicum.collector.service;

import org.springframework.stereotype.Service;
import ru.yandex.practicum.collector.kafka.KafkaEventProducer;
import ru.yandex.practicum.collector.model.sensor.SensorEvent;
import ru.yandex.practicum.collector.model.sensor.SensorEventType;
import ru.yandex.practicum.collector.service.handler.sensor.SensorEventHandler;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SensorEventService {

    private final Map<SensorEventType, SensorEventHandler> handlers;
    private final KafkaEventProducer producer;

    public SensorEventService(List<SensorEventHandler> handlers, KafkaEventProducer producer) {
        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(SensorEventHandler::getMessageType, Function.identity()));
        this.producer = producer;
    }

    public void collect(SensorEvent event) {
        SensorEventHandler handler = handlers.get(event.getType());
        if (handler == null) {
            throw new IllegalArgumentException("Нет обработчика для события датчика: " + event.getType());
        }
        producer.send(handler.toAvro(event));
    }
}
