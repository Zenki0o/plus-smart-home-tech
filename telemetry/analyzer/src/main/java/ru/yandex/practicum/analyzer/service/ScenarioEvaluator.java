package ru.yandex.practicum.analyzer.service;

import org.springframework.stereotype.Component;
import ru.yandex.practicum.analyzer.repository.ConditionRepository;
import ru.yandex.practicum.kafka.telemetry.event.ClimateSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.ConditionOperationAvro;
import ru.yandex.practicum.kafka.telemetry.event.ConditionTypeAvro;
import ru.yandex.practicum.kafka.telemetry.event.LightSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.MotionSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorsSnapshotAvro;
import ru.yandex.practicum.kafka.telemetry.event.SwitchSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.TemperatureSensorAvro;

@Component
public class ScenarioEvaluator {

    public boolean matches(SensorsSnapshotAvro snapshot, ConditionRepository.Entry condition) {
        var state = snapshot.getSensorsState().get(condition.getSensorId());
        Integer expected = condition.getValue();
        if (state == null || expected == null || state.getData() == null) {
            return false;
        }
        Integer actual = reading(state.getData(), ConditionTypeAvro.valueOf(condition.getType()));
        if (actual == null) {
            return false;
        }
        return switch (ConditionOperationAvro.valueOf(condition.getOperation())) {
            case EQUALS -> actual.equals(expected);
            case GREATER_THAN -> actual > expected;
            case LOWER_THAN -> actual < expected;
        };
    }

    private Integer reading(Object data, ConditionTypeAvro type) {
        return switch (type) {
            case MOTION -> data instanceof MotionSensorAvro motion ? (motion.getMotion() ? 1 : 0) : null;
            case SWITCH -> data instanceof SwitchSensorAvro toggle ? (toggle.getState() ? 1 : 0) : null;
            case LUMINOSITY -> data instanceof LightSensorAvro light ? light.getLuminosity() : null;
            case TEMPERATURE -> switch (data) {
                case ClimateSensorAvro climate -> climate.getTemperatureC();
                case TemperatureSensorAvro temperature -> temperature.getTemperatureC();
                default -> null;
            };
            case CO2LEVEL -> data instanceof ClimateSensorAvro climate ? climate.getCo2Level() : null;
            case HUMIDITY -> data instanceof ClimateSensorAvro climate ? climate.getHumidity() : null;
        };
    }
}
