package ru.yandex.practicum.analyzer.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.yandex.practicum.analyzer.model.Condition;

import java.util.List;

public interface ConditionRepository extends JpaRepository<Condition, Long> {

    interface Entry {
        String getSensorId();

        String getType();

        String getOperation();

        Integer getValue();
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO scenario_conditions(scenario_id, sensor_id, condition_id)
            VALUES (:scenarioId, :sensorId, :conditionId)
            """, nativeQuery = true)
    void link(@Param("scenarioId") long scenarioId,
              @Param("sensorId") String sensorId,
              @Param("conditionId") long conditionId);

    @Query(value = """
            SELECT link.sensor_id AS "sensorId", entry.type, entry.operation, entry.value
            FROM scenario_conditions link
            JOIN conditions entry ON entry.id = link.condition_id
            WHERE link.scenario_id = :scenarioId
            ORDER BY entry.id
            """, nativeQuery = true)
    List<Entry> findEntries(@Param("scenarioId") long scenarioId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            WITH removed AS (
                DELETE FROM scenario_conditions
                WHERE scenario_id = :scenarioId
                RETURNING condition_id
            )
            DELETE FROM conditions
            WHERE id IN (SELECT condition_id FROM removed)
            """, nativeQuery = true)
    void deleteForScenario(@Param("scenarioId") long scenarioId);
}
