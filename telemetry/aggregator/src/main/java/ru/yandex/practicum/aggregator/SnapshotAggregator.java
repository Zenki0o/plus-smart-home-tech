package ru.yandex.practicum.aggregator;

import org.springframework.stereotype.Component;
import ru.yandex.practicum.kafka.telemetry.event.SensorEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorStateAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorsSnapshotAvro;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Component
public class SnapshotAggregator {

    private final Map<String, SensorsSnapshotAvro> snapshots = new HashMap<>();

    public SensorsSnapshotAvro current(String hubId) {
        return snapshots.get(hubId);
    }

    public Optional<SensorsSnapshotAvro> updateState(SensorEventAvro event) {
        SensorsSnapshotAvro current = snapshots.get(event.getHubId());
        Map<String, SensorStateAvro> states = current == null
                ? new HashMap<>()
                : new HashMap<>(current.getSensorsState());
        SensorStateAvro oldState = states.get(event.getId());
        if (oldState != null && (oldState.getTimestamp().isAfter(event.getTimestamp())
                || Objects.equals(oldState.getData(), event.getPayload()))) {
            return Optional.empty();
        }

        SensorStateAvro newState = SensorStateAvro.newBuilder()
                .setTimestamp(event.getTimestamp())
                .setData(event.getPayload())
                .build();
        states.put(event.getId(), newState);

        SensorsSnapshotAvro updated = SensorsSnapshotAvro.newBuilder()
                .setHubId(event.getHubId())
                .setTimestamp(event.getTimestamp())
                .setSensorsState(states)
                .build();
        snapshots.put(event.getHubId(), updated);
        return Optional.of(updated);
    }

    public void restore(String hubId, SensorsSnapshotAvro previous) {
        if (previous == null) {
            snapshots.remove(hubId);
        } else {
            snapshots.put(hubId, previous);
        }
    }
}
