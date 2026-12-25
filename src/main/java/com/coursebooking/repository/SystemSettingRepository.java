package com.coursebooking.repository;

import com.coursebooking.entity.SystemSetting;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Repository thao tác với bảng [system_settings].
 */
public interface SystemSettingRepository extends JpaRepository<SystemSetting, String> {

    @EntityGraph(attributePaths = {"updatedBy"})
    Optional<SystemSetting> findWithActorBySettingKey(String settingKey);
}
