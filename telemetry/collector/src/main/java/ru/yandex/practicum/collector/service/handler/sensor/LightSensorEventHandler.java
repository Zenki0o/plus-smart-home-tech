package ru.yandex.practicum.collector.service.handler.sensor;

import org.springframework.stereotype.Component;
import ru.yandex.practicum.collector.model.sensor.LightSensorEvent;
import ru.yandex.practicum.collector.model.sensor.SensorEvent;
import ru.yandex.practicum.collector.model.sensor.SensorEventType;
import ru.yandex.practicum.collector.service.handler.EventMapping;
import ru.yandex.practicum.kafka.telemetry.event.LightSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorEventAvro;

@Component
public class LightSensorEventHandler implements SensorEventHandler {

    @Override
    public SensorEventType getMessageType() {
        return SensorEventType.LIGHT_SENSOR_EVENT;
    }

    @Override
    public SensorEventAvro toAvro(SensorEvent event) {
        LightSensorEvent light = (LightSensorEvent) event;
        return EventMapping.sensorEvent(event)
                .setPayload(LightSensorAvro.newBuilder()
                        .setLinkQuality(EventMapping.orZero(light.getLinkQuality()))
                        .setLuminosity(EventMapping.orZero(light.getLuminosity()))
                        .build())
                .build();
    }
}
