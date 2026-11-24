package com.cmp.ngw.domain.enums;

/**
 * Supported notification types. Each type maps to a database-managed
 * email template identified by template_code = enum name.
 */
public enum NotificationType {
    PARTNER_ONBOARDING,
    USER_CREATED,
    SIM_ACTIVATION,
    ORDER_COMPLETED,
    PASSWORD_RESET
}
