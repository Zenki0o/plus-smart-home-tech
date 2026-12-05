package ru.yandex.practicum.collector.grpc;

import com.google.protobuf.Timestamp;
import org.apache.kafka.common.KafkaException;
import org.springframework.stereotype.Service;
import ru.yandex.practicum.collector.kafka.KafkaEventProducer;
import ru.yandex.practicum.grpc.telemetry.event.DeviceActionProto;
import ru.yandex.practicum.grpc.telemetry.event.HubEventProto;
import ru.yandex.practicum.grpc.telemetry.event.ScenarioConditionProto;
import ru.yandex.practicum.grpc.telemetry.event.SensorEventProto;
import ru.yandex.practicum.kafka.telemetry.event.ActionTypeAvro;
import ru.yandex.practicum.kafka.telemetry.event.ClimateSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.ConditionOperationAvro;
import ru.yandex.practicum.kafka.telemetry.event.ConditionTypeAvro;
import ru.yandex.practicum.kafka.telemetry.event.DeviceActionAvro;
import ru.yandex.practicum.kafka.telemetry.event.DeviceAddedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.DeviceRemovedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.DeviceTypeAvro;
import ru.yandex.practicum.kafka.telemetry.event.HubEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.LightSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.MotionSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioAddedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioConditionAvro;
import ru.yandex.practicum.kafka.telemetry.event.ScenarioRemovedEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.SwitchSensorAvro;
import ru.yandex.practicum.kafka.telemetry.event.TemperatureSensorAvro;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

@Service
public class GrpcEventPublisher {

    private final KafkaEventProducer producer;

    public GrpcEventPublisher(KafkaEventProducer producer) {
        this.producer = producer;
    }

    public CompletableFuture<Void> publish(SensorEventProto event) {
        String id = requireText(event.getId(), "id");
        String hubId = requireText(event.getHubId(), "hubId");
        Instant timestamp = event.hasTimestamp() ? toInstant(event.getTimestamp()) : Instant.now();

        Object payload = switch (event.getPayloadCase()) {
            case MOTION_SENSOR -> MotionSensorAvro.newBuilder()
                    .setLinkQuality(event.getMotionSensor().getLinkQuality())
                    .setMotion(event.getMotionSensor().getMotion())
                    .setVoltage(event.getMotionSensor().getVoltage())
                    .build();
            case TEMPERATURE_SENSOR -> TemperatureSensorAvro.newBuilder()
                    .setTemperatureC(event.getTemperatureSensor().getTemperatureC())
                    .setTemperatureF(event.getTemperatureSensor().getTemperatureF())
                    .build();
            case LIGHT_SENSOR -> LightSensorAvro.newBuilder()
                    .setLinkQuality(event.getLightSensor().getLinkQuality())
                    .setLuminosity(event.getLightSensor().getLuminosity())
                    .build();
            case CLIMATE_SENSOR -> ClimateSensorAvro.newBuilder()
                    .setTemperatureC(event.getClimateSensor().getTemperatureC())
                    .setHumidity(event.getClimateSensor().getHumidity())
                    .setCo2Level(event.getClimateSensor().getCo2Level())
                    .build();
            case SWITCH_SENSOR -> SwitchSensorAvro.newBuilder()
                    .setState(event.getSwitchSensor().getState())
                    .build();
            case PAYLOAD_NOT_SET -> throw new IllegalArgumentException("Sensor payload is required");
        };

        SensorEventAvro avro = SensorEventAvro.newBuilder()
                .setId(id)
                .setHubId(hubId)
                .setTimestamp(timestamp)
                .setPayload(payload)
                .build();
        return send(() -> producer.send(avro));
    }

    public CompletableFuture<Void> publish(HubEventProto event) {
        String hubId = requireText(event.getHubId(), "hubId");
        Instant timestamp = event.hasTimestamp() ? toInstant(event.getTimestamp()) : Instant.now();

        Object payload = switch (event.getPayloadCase()) {
            case DEVICE_ADDED -> {
                var added = event.getDeviceAdded();
                yield DeviceAddedEventAvro.newBuilder()
                        .setId(requireText(added.getId(), "device id"))
                        .setType(DeviceTypeAvro.valueOf(added.getType().name()))
                        .build();
            }
            case DEVICE_REMOVED -> DeviceRemovedEventAvro.newBuilder()
                    .setId(requireText(event.getDeviceRemoved().getId(), "device id"))
                    .build();
            case SCENARIO_ADDED -> {
                var added = event.getScenarioAdded();
                yield ScenarioAddedEventAvro.newBuilder()
                        .setName(requireText(added.getName(), "scenario name"))
                        .setConditions(added.getConditionList().stream().map(this::toAvro).toList())
                        .setActions(added.getActionList().stream().map(this::toAvro).toList())
                        .build();
            }
            case SCENARIO_REMOVED -> ScenarioRemovedEventAvro.newBuilder()
                    .setName(requireText(event.getScenarioRemoved().getName(), "scenario name"))
                    .build();
            case PAYLOAD_NOT_SET -> throw new IllegalArgumentException("Hub payload is required");
        };

        HubEventAvro avro = HubEventAvro.newBuilder()
                .setHubId(hubId)
                .setTimestamp(timestamp)
                .setPayload(payload)
                .build();
        return send(() -> producer.send(avro));
    }

    private ScenarioConditionAvro toAvro(ScenarioConditionProto condition) {
        Object value = switch (condition.getValueCase()) {
            case BOOL_VALUE -> condition.getBoolValue();
            case INT_VALUE -> condition.getIntValue();
            case VALUE_NOT_SET -> null;
        };
        return ScenarioConditionAvro.newBuilder()
                .setSensorId(requireText(condition.getSensorId(), "condition sensor id"))
                .setType(ConditionTypeAvro.valueOf(condition.getType().name()))
                .setOperation(ConditionOperationAvro.valueOf(condition.getOperation().name()))
                .setValue(value)
                .build();
    }

    private DeviceActionAvro toAvro(DeviceActionProto action) {
        return DeviceActionAvro.newBuilder()
                .setSensorId(requireText(action.getSensorId(), "action sensor id"))
                .setType(ActionTypeAvro.valueOf(action.getType().name()))
                .setValue(action.hasValue() ? action.getValue() : null)
                .build();
    }

    private CompletableFuture<Void> send(Supplier<CompletableFuture<Void>> operation) {
        try {
            return operation.get();
        } catch (org.springframework.kafka.KafkaException | KafkaException failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static String requireText(String value, String field) {
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private static Instant toInstant(Timestamp timestamp) {
        try {
            return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
        } catch (DateTimeException failure) {
            throw new IllegalArgumentException("Timestamp is outside the Protobuf range", failure);
        }
    }
}
