package com.hrms.task.infrastructure;

import com.hrms.task.domain.TaskSavedView;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface TaskSavedViewRepository extends JpaRepository<TaskSavedView, Long> {
    @Query("SELECT v FROM TaskSavedView v WHERE v.ownerId = :ownerId OR v.isShared = true ORDER BY v.isDefault DESC, v.createdAt DESC")
    List<TaskSavedView> findAccessibleViews(@Param("ownerId") Long ownerId);
}
