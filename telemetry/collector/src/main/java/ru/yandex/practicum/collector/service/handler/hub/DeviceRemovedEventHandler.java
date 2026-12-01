package ru.yandex.practicum.collector.service.handler.hub;

import org.springframework.stereotype.Component;
import ru.yandex.practicum.collector.model.hub.DeviceRemovedEvent;
import ru.yandex.practicum.collector.model.hub.HubEvent;
import ru.yandex.practicum.collector.model.hub.HubEventType;
import ru.yandex.practicum.collector.service.handler.EventMapping;
import ru.yandex.practicum.kafka.telemetry.event.DeviceRemovedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.HubEventAvro;

@Component
public class DeviceRemovedEventHandler implements HubEventHandler {

    @Override
    public HubEventType getMessageType() {
        return HubEventType.DEVICE_REMOVED;
    }

    @Override
    public HubEventAvro toAvro(HubEvent event) {
        DeviceRemovedEvent removed = (DeviceRemovedEvent) event;
        return EventMapping.hubEvent(event)
                .setPayload(DeviceRemovedEventAvro.newBuilder()
                        .setId(removed.getId())
                        .build())
                .build();
    }
}
