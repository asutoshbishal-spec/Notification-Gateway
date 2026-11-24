package com.cmp.ngw.infrastructure.persistence.repository;

import com.cmp.ngw.infrastructure.persistence.entity.EmailTemplateEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface EmailTemplateRepository extends JpaRepository<EmailTemplateEntity, UUID> {

    /**
     * Returns the highest active template version for a template code
     * (which equals the notification type name).
     */
    @Query("""
            SELECT t FROM EmailTemplateEntity t
            WHERE t.templateCode = :code
              AND t.activeStatus = true
            ORDER BY t.templateVersion DESC
            """)
    Optional<EmailTemplateEntity> findLatestActiveByCode(@Param("code") String code);
}
