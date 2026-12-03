package ru.yandex.practicum.collector.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties(prefix = "collector.kafka.topics")
public record KafkaTopicProperties(
        @DefaultValue("telemetry.sensors.v1") String sensors,
        @DefaultValue("telemetry.hubs.v1") String hubs
) {
}
