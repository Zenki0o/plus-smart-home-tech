package ru.yandex.practicum.collector.kafka;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.avro.specific.SpecificRecordBase;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import ru.yandex.practicum.collector.config.KafkaTopicProperties;
import ru.yandex.practicum.kafka.telemetry.event.HubEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorEventAvro;

import java.util.concurrent.CompletableFuture;

@Slf4j
@Component
@RequiredArgsConstructor
public class KafkaEventProducer {

    private final KafkaTemplate<String, SpecificRecordBase> kafkaTemplate;
    private final KafkaTopicProperties topics;

    public CompletableFuture<Void> send(SensorEventAvro event) {
        return send(topics.sensors(), event.getHubId(), event);
    }

    public CompletableFuture<Void> send(HubEventAvro event) {
        return send(topics.hubs(), event.getHubId(), event);
    }

    private CompletableFuture<Void> send(String topic, String key, SpecificRecordBase event) {
        log.info("Отправка события в топик {} с ключом {}", topic, key);
        CompletableFuture<SendResult<String, SpecificRecordBase>> future = kafkaTemplate.send(topic, key, event);
        if (future == null) {
            return CompletableFuture.completedFuture(null);
        }
        return future.whenComplete((result, exception) -> {
            if (exception != null) {
                log.error("Не удалось отправить событие в топик {}", topic, exception);
            } else if (result != null && result.getRecordMetadata() != null) {
                log.info("Событие отправлено в топик {}, partition {}, offset {}",
                        topic,
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset());
            }
        }).thenApply(result -> null);
    }
}
