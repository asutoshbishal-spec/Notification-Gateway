package com.cmp.ngw.infrastructure.persistence.repository;

import com.cmp.ngw.infrastructure.persistence.entity.NotificationRecipientEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface NotificationRecipientRepository
        extends JpaRepository<NotificationRecipientEntity, UUID> {

    @Query("SELECT r FROM NotificationRecipientEntity r WHERE r.notification.notificationId = :notificationId")
    List<NotificationRecipientEntity> findByNotificationId(@Param("notificationId") UUID notificationId);
}
