package com.cmp.ngw.infrastructure.persistence.repository;

import com.cmp.ngw.infrastructure.persistence.entity.NotificationAttemptEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface NotificationAttemptRepository
        extends JpaRepository<NotificationAttemptEntity, UUID> {
}
