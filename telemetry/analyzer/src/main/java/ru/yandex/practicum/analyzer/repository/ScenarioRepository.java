package ru.yandex.practicum.analyzer.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import ru.yandex.practicum.analyzer.model.Scenario;

import java.util.List;
import java.util.Optional;

public interface ScenarioRepository extends JpaRepository<Scenario, Long> {

    List<Scenario> findByHubId(String hubId);

    Optional<Scenario> findByHubIdAndName(String hubId, String name);

    @Query(value = """
            SELECT scenario_id FROM scenario_conditions WHERE sensor_id = :sensorId
            UNION
            SELECT scenario_id FROM scenario_actions WHERE sensor_id = :sensorId
            """, nativeQuery = true)
    List<Long> findIdsUsingSensor(@Param("sensorId") String sensorId);
}
