package ru.yandex.practicum.analyzer.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.yandex.practicum.analyzer.model.Scenario;
import ru.yandex.practicum.analyzer.repository.ActionRepository;
import ru.yandex.practicum.analyzer.repository.ConditionRepository;
import ru.yandex.practicum.analyzer.repository.ScenarioRepository;
import ru.yandex.practicum.kafka.telemetry.event.SensorsSnapshotAvro;

import java.util.List;

@Service
@RequiredArgsConstructor
public class SnapshotService {

    private final ScenarioRepository scenarios;
    private final ConditionRepository conditions;
    private final ActionRepository actions;
    private final ScenarioEvaluator evaluator;
    private final HubCommandClient commands;

    @Transactional(readOnly = true)
    public void analyze(SensorsSnapshotAvro snapshot) {
        for (Scenario scenario : scenarios.findByHubId(snapshot.getHubId())) {
            List<ConditionRepository.Entry> predicates = conditions.findEntries(scenario.getId());
            if (predicates.isEmpty() || predicates.stream().anyMatch(condition -> !evaluator.matches(snapshot, condition))) {
                continue;
            }
            for (ActionRepository.Entry action : actions.findEntries(scenario.getId())) {
                commands.send(snapshot.getHubId(), scenario.getName(), snapshot.getTimestamp(), action);
            }
        }
    }
}
