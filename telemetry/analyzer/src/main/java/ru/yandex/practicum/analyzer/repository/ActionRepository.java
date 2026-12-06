package ru.yandex.practicum.analyzer.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.yandex.practicum.analyzer.model.Action;

import java.util.List;

public interface ActionRepository extends JpaRepository<Action, Long> {

    interface Entry {
        String getSensorId();

        String getType();

        Integer getValue();
    }

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            INSERT INTO scenario_actions(scenario_id, sensor_id, action_id)
            VALUES (:scenarioId, :sensorId, :actionId)
            """, nativeQuery = true)
    void link(@Param("scenarioId") long scenarioId,
              @Param("sensorId") String sensorId,
              @Param("actionId") long actionId);

    @Query(value = """
            SELECT link.sensor_id AS "sensorId", entry.type, entry.value
            FROM scenario_actions link
            JOIN actions entry ON entry.id = link.action_id
            WHERE link.scenario_id = :scenarioId
            ORDER BY entry.id
            """, nativeQuery = true)
    List<Entry> findEntries(@Param("scenarioId") long scenarioId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            WITH removed AS (
                DELETE FROM scenario_actions
                WHERE scenario_id = :scenarioId
                RETURNING action_id
            )
            DELETE FROM actions
            WHERE id IN (SELECT action_id FROM removed)
            """, nativeQuery = true)
    void deleteForScenario(@Param("scenarioId") long scenarioId);
}
