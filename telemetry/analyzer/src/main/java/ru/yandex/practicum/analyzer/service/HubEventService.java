package ru.yandex.practicum.analyzer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.yandex.practicum.analyzer.model.Action;
import ru.yandex.practicum.analyzer.model.Condition;
import ru.yandex.practicum.analyzer.model.Scenario;
import ru.yandex.practicum.analyzer.model.Sensor;
import ru.yandex.practicum.analyzer.repository.ActionRepository;
import ru.yandex.practicum.analyzer.repository.ConditionRepository;
import ru.yandex.practicum.analyzer.repository.ScenarioRepository;
import ru.yandex.practicum.analyzer.repository.SensorRepository;
import ru.yandex.practicum.kafka.telemetry.event.DeviceActionAvro;
import ru.yandex.practicum.kafka.telemetry.event.DeviceAddedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.DeviceRemovedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.HubEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioAddedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioConditionAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioRemovedEventAvro;

import java.util.HashSet;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class HubEventService {

    private final SensorRepository sensors;
    private final ScenarioRepository scenarios;
    private final ConditionRepository conditions;
    private final ActionRepository actions;

    @Transactional
    public void handle(HubEventAvro event) {
        switch (event.getPayload()) {
            case DeviceAddedEventAvro added -> registerSensor(event.getHubId(), added);
            case DeviceRemovedEventAvro removed -> removeSensor(event.getHubId(), removed.getId());
            case ScenarioAddedEventAvro added -> saveScenario(event.getHubId(), added);
            case ScenarioRemovedEventAvro removed -> removeScenario(event.getHubId(), removed.getName());
            default -> throw new IllegalArgumentException("Неизвестный тип события хаба");
        }
    }

    private void registerSensor(String hubId, DeviceAddedEventAvro event) {
        sensors.findById(event.getId()).ifPresentOrElse(existing -> {
            if (!hubId.equals(existing.getHubId())) {
                log.warn("Датчик {} уже зарегистрирован в другом хабе", event.getId());
            }
        }, () -> sensors.save(new Sensor(event.getId(), hubId)));
    }

    private void removeSensor(String hubId, String sensorId) {
        sensors.findByIdAndHubId(sensorId, hubId).ifPresent(sensor -> {
            scenarios.findIdsUsingSensor(sensorId).forEach(this::deleteScenario);
            sensors.delete(sensor);
        });
    }

    private void saveScenario(String hubId, ScenarioAddedEventAvro event) {
        Set<String> sensorIds = new HashSet<>();
        event.getConditions().forEach(condition -> sensorIds.add(condition.getSensorId()));
        event.getActions().forEach(action -> sensorIds.add(action.getSensorId()));
        if (event.getConditions().isEmpty() || event.getActions().isEmpty()
                || sensors.countByHubIdAndIdIn(hubId, sensorIds) != sensorIds.size()) {
            log.warn("Сценарий {} хаба {} пропущен: нет условий, действий или части датчиков", event.getName(), hubId);
            return;
        }

        Scenario scenario = scenarios.findByHubIdAndName(hubId, event.getName())
                .orElseGet(() -> scenarios.save(new Scenario(hubId, event.getName())));
        long scenarioId = scenario.getId();
        conditions.deleteForScenario(scenarioId);
        actions.deleteForScenario(scenarioId);
        for (ScenarioConditionAvro condition : event.getConditions()) {
            Condition stored = conditions.save(new Condition(
                    condition.getType(),
                    condition.getOperation(),
                    asInt(condition.getValue())
            ));
            conditions.link(scenarioId, condition.getSensorId(), stored.getId());
        }
        for (DeviceActionAvro action : event.getActions()) {
            Action stored = actions.save(new Action(action.getType(), action.getValue()));
            actions.link(scenarioId, action.getSensorId(), stored.getId());
        }
    }

    private void removeScenario(String hubId, String name) {
        scenarios.findByHubIdAndName(hubId, name).ifPresent(scenario -> deleteScenario(scenario.getId()));
    }

    private void deleteScenario(long scenarioId) {
        conditions.deleteForScenario(scenarioId);
        actions.deleteForScenario(scenarioId);
        scenarios.deleteById(scenarioId);
    }

    private Integer asInt(Object value) {
        return switch (value) {
            case Boolean flag -> flag ? 1 : 0;
            case Integer number -> number;
            case null -> null;
            default -> throw new IllegalArgumentException("Неподдерживаемое значение условия");
        };
    }
}
