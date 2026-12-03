package ru.yandex.practicum.collector.service;

import org.springframework.stereotype.Service;
import ru.yandex.practicum.collector.kafka.KafkaEventProducer;
import ru.yandex.practicum.collector.model.hub.HubEvent;
import ru.yandex.practicum.collector.model.hub.HubEventType;
import ru.yandex.practicum.collector.service.handler.hub.HubEventHandler;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class HubEventService {

    private final Map<HubEventType, HubEventHandler> handlers;
    private final KafkaEventProducer producer;

    public HubEventService(List<HubEventHandler> handlers, KafkaEventProducer producer) {
        this.handlers = handlers.stream()
                .collect(Collectors.toUnmodifiableMap(HubEventHandler::getMessageType, Function.identity()));
        this.producer = producer;
    }

    public void collect(HubEvent event) {
        HubEventHandler handler = handlers.get(event.getType());
        if (handler == null) {
            throw new IllegalArgumentException("Нет обработчика для события хаба: " + event.getType());
        }
        producer.send(handler.toAvro(event));
    }
}
