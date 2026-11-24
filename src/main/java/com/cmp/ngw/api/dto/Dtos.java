package com.cmp.ngw.api.dto;

import com.cmp.ngw.domain.enums.NotificationStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Dtos {

    private Dtos() {
    }

    public record EmailNotificationRequestDto(
            @NotNull(message = "notificationType is required")
            @Pattern(regexp = "PARTNER_ONBOARDING|USER_CREATED|SIM_ACTIVATION|ORDER_COMPLETED|PASSWORD_RESET",
                    message = "Unsupported notificationType")
            String notificationType,

            @NotNull(message = "recipients is required")
            @Valid
            RecipientsDto recipients,

            Map<String, String> templateData,

            @Size(max = 128)
            String referenceId) {
    }

    public record RecipientsDto(
            @Size(max = 50) List<@Email(message = "Invalid TO email address") String> to,
            @Size(max = 50) List<@Email(message = "Invalid CC email address") String> cc,
            @Size(max = 50) List<@Email(message = "Invalid BCC email address") String> bcc) {
    }

    public record NotificationAcceptedResponse(
            UUID notificationId,
            String notificationType,
            String referenceId,
            NotificationStatus status,
            String message) {
    }

    public record NotificationStatusResponse(
            UUID notificationId,
            String notificationType,
            String referenceId,
            NotificationStatus status,
            int attemptCount,
            Instant requestTimestamp,
            Instant sentTimestamp,
            Instant nextAttemptAt,
            String failureReason,
            List<RecipientView> recipients) {
    }

    public record RecipientView(String type, String emailAddress) {
    }

    public record ApiError(
            Instant timestamp,
            int status,
            String error,
            String message,
            String path,
            List<String> details) {

        public static ApiError of(int status, String error, String message, String path) {
            return new ApiError(Instant.now(), status, error, message, path, List.of());
        }

        public static ApiError of(int status, String error, String message, String path, List<String> details) {
            return new ApiError(Instant.now(), status, error, message, path, details);
        }
    }

    public static final class Headers {
        public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
        public static final String CLIENT_ID = "X-Client-Id";
        private Headers() {
        }
    }
}
