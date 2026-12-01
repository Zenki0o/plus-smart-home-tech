package ru.yandex.practicum.collector.service.handler.hub;

import org.springframework.stereotype.Component;
import ru.yandex.practicum.collector.model.hub.HubEvent;
import ru.yandex.practicum.collector.model.hub.HubEventType;
import ru.yandex.practicum.collector.model.hub.ScenarioRemovedEvent;
import ru.yandex.practicum.collector.service.handler.EventMapping;
import ru.yandex.practicum.kafka.telemetry.event.HubEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioRemovedEventAvro;

@Component
public class ScenarioRemovedEventHandler implements HubEventHandler {

    @Override
    public HubEventType getMessageType() {
        return HubEventType.SCENARIO_REMOVED;
    }

    @Override
    public HubEventAvro toAvro(HubEvent event) {
        ScenarioRemovedEvent removed = (ScenarioRemovedEvent) event;
        return EventMapping.hubEvent(event)
                .setPayload(ScenarioRemovedEventAvro.newBuilder()
                        .setName(removed.getName())
                        .build())
                .build();
    }
}
