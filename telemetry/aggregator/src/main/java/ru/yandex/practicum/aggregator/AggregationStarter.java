package ru.yandex.practicum.aggregator;

import lombok.extern.slf4j.Slf4j;
import org.apache.avro.specific.SpecificRecordBase;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import ru.yandex.practicum.kafka.telemetry.event.SensorEventAvro;
import ru.yandex.practicum.kafka.telemetry.event.SensorsSnapshotAvro;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

@Slf4j
@Component
public class AggregationStarter {

    private static final Duration POLL_TIMEOUT = Duration.ofMillis(1000);

    private final KafkaTemplate<String, SpecificRecordBase> producer;
    private final SnapshotAggregator aggregator;
    private final String bootstrapServers;
    private final String sensorsTopic;
    private final String snapshotsTopic;
    private final String groupId;
    private final String clientId;

    public AggregationStarter(KafkaTemplate<String, SpecificRecordBase> producer,
                              SnapshotAggregator aggregator,
                              @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                              @Value("${aggregator.kafka.sensors-topic}") String sensorsTopic,
                              @Value("${aggregator.kafka.snapshots-topic}") String snapshotsTopic,
                              @Value("${aggregator.kafka.group-id}") String groupId,
                              @Value("${aggregator.kafka.client-id}") String clientId) {
        this.producer = producer;
        this.aggregator = aggregator;
        this.bootstrapServers = bootstrapServers;
        this.sensorsTopic = sensorsTopic;
        this.snapshotsTopic = snapshotsTopic;
        this.groupId = groupId;
        this.clientId = clientId;
    }

    public void start() {
        Map<TopicPartition, OffsetAndMetadata> offsets = new HashMap<>();
        KafkaConsumer<String, SensorEventAvro> consumer = new KafkaConsumer<>(consumerProperties());
        Runtime.getRuntime().addShutdownHook(new Thread(consumer::wakeup));
        try {
            consumer.subscribe(List.of(sensorsTopic));
            while (true) {
                ConsumerRecords<String, SensorEventAvro> records = consumer.poll(POLL_TIMEOUT);
                for (ConsumerRecord<String, SensorEventAvro> record : records) {
                    handle(record);
                    offsets.put(
                            new TopicPartition(record.topic(), record.partition()),
                            new OffsetAndMetadata(record.offset() + 1)
                    );
                }
                if (!records.isEmpty()) {
                    consumer.commitAsync(offsets, (committed, exception) -> {
                        if (exception != null) {
                            log.warn("Ошибка во время фиксации оффсетов: {}", committed, exception);
                        }
                    });
                }
            }
        } catch (WakeupException ignored) {
            // закрываем консьюмер и сбрасываем продюсер в блоке finally
        } catch (Exception e) {
            log.error("Ошибка во время обработки событий от датчиков", e);
        } finally {
            try {
                producer.flush();
                if (!offsets.isEmpty()) {
                    consumer.commitSync(offsets);
                }
            } catch (Exception e) {
                log.error("Не удалось зафиксировать смещения перед остановкой", e);
            } finally {
                log.info("Закрываем консьюмер");
                consumer.close();
                log.info("Закрываем продюсер");
            }
        }
    }

    private void handle(ConsumerRecord<String, SensorEventAvro> record) {
        SensorEventAvro event = record.value();
        if (event == null) {
            return;
        }
        SensorsSnapshotAvro previous = aggregator.current(event.getHubId());
        Optional<SensorsSnapshotAvro> updated = aggregator.updateState(event);
        if (updated.isEmpty()) {
            return;
        }
        try {
            producer.send(snapshotsTopic, updated.get().getHubId(), updated.get()).join();
        } catch (RuntimeException failure) {
            aggregator.restore(event.getHubId(), previous);
            throw failure;
        }
    }

    private Properties consumerProperties() {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        properties.put(ConsumerConfig.CLIENT_ID_CONFIG, clientId);
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, SensorEventDeserializer.class);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 100);
        return properties;
    }
}
