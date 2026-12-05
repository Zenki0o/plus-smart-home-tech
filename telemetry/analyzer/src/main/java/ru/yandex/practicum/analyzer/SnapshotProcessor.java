package ru.yandex.practicum.analyzer;

import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.consumer.OffsetAndMetadata;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.yandex.practicum.analyzer.kafka.SensorsSnapshotDeserializer;
import ru.yandex.practicum.analyzer.service.SnapshotService;
import ru.yandex.practicum.kafka.telemetry.event.SensorsSnapshotAvro;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Properties;

@Slf4j
@Component
public class SnapshotProcessor {

    private final SnapshotService snapshots;
    private final String bootstrapServers;
    private final String topic;
    private final String groupId;
    private final Duration pollTimeout;

    private volatile boolean running = true;
    private volatile KafkaConsumer<String, SensorsSnapshotAvro> consumer;

    public SnapshotProcessor(SnapshotService snapshots,
                             @Value("${spring.kafka.bootstrap-servers}") String bootstrapServers,
                             @Value("${analyzer.kafka.snapshots-topic}") String topic,
                             @Value("${analyzer.kafka.snapshots-group}") String groupId,
                             @Value("${analyzer.kafka.poll-timeout}") Duration pollTimeout) {
        this.snapshots = snapshots;
        this.bootstrapServers = bootstrapServers;
        this.topic = topic;
        this.groupId = groupId;
        this.pollTimeout = pollTimeout;
    }

    public void start() {
        KafkaConsumer<String, SensorsSnapshotAvro> kafkaConsumer = new KafkaConsumer<>(properties());
        consumer = kafkaConsumer;
        try {
            kafkaConsumer.subscribe(List.of(topic));
            while (running) {
                ConsumerRecords<String, SensorsSnapshotAvro> records = kafkaConsumer.poll(pollTimeout);
                for (ConsumerRecord<String, SensorsSnapshotAvro> record : records) {
                    if (!process(kafkaConsumer, record)) {
                        break;
                    }
                }
            }
        } catch (WakeupException ignored) {
            // остановка по wakeup
        } catch (Exception e) {
            log.error("Ошибка обработки снапшотов", e);
        } finally {
            log.info("Закрываем консьюмер снапшотов");
            kafkaConsumer.close();
        }
    }

    public void wakeup() {
        running = false;
        KafkaConsumer<String, SensorsSnapshotAvro> current = consumer;
        if (current != null) {
            current.wakeup();
        }
    }

    private boolean process(KafkaConsumer<String, SensorsSnapshotAvro> kafkaConsumer,
                            ConsumerRecord<String, SensorsSnapshotAvro> record) {
        TopicPartition partition = new TopicPartition(record.topic(), record.partition());
        try {
            if (record.value() != null) {
                snapshots.analyze(record.value());
            }
            kafkaConsumer.commitSync(Map.of(partition, new OffsetAndMetadata(record.offset() + 1)));
            return true;
        } catch (RuntimeException failure) {
            log.error("Не удалось обработать снапшот, смещение {} будет прочитано снова", record.offset(), failure);
            kafkaConsumer.seek(partition, record.offset());
            pause();
            return false;
        }
    }

    private void pause() {
        try {
            Thread.sleep(pollTimeout);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            running = false;
        }
    }

    private Properties properties() {
        Properties properties = new Properties();
        properties.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        properties.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        properties.put(ConsumerConfig.CLIENT_ID_CONFIG, "analyzer-snapshots");
        properties.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        properties.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, SensorsSnapshotDeserializer.class);
        properties.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        properties.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        properties.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 1);
        return properties;
    }
}
