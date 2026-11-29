package com.cmp.ngw.api.controller;

import com.cmp.ngw.api.dto.Dtos.ApiError;
import com.cmp.ngw.api.dto.Dtos.EmailNotificationRequestDto;
import com.cmp.ngw.api.dto.Dtos.Headers;
import com.cmp.ngw.api.dto.Dtos.NotificationAcceptedResponse;
import com.cmp.ngw.api.dto.Dtos.NotificationStatusResponse;
import com.cmp.ngw.api.dto.Dtos.RecipientView;
import com.cmp.ngw.application.dispatcher.NotificationDispatcher;
import com.cmp.ngw.application.service.NotificationService;
import com.cmp.ngw.domain.enums.NotificationType;
import com.cmp.ngw.domain.enums.RecipientType;
import com.cmp.ngw.domain.exception.NotificationValidationException;
import com.cmp.ngw.domain.model.EmailNotificationRequest;
import com.cmp.ngw.domain.model.NotificationResult;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationEntity;
import com.cmp.ngw.infrastructure.persistence.entity.NotificationRecipientEntity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@Tag(name = "Notifications", description = "CMP Notification Gateway email APIs")
public class NotificationController {

    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);

    private final NotificationDispatcher dispatcher;
    private final NotificationService notificationService;

    public NotificationController(@Qualifier("restNotificationDispatcher") NotificationDispatcher dispatcher,
                                  NotificationService notificationService) {
        this.dispatcher = dispatcher;
        this.notificationService = notificationService;
    }

    @PostMapping("/email")
    @Operation(summary = "Submit an email notification",
            description = "Accepts an email notification request, validates it, resolves the "
                    + "database-managed template and persists it as PENDING for asynchronous delivery. "
                    + "Supports the Idempotency-Key header for safe retries.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Notification accepted for processing",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = NotificationAcceptedResponse.class),
                            examples = @ExampleObject(value = """
                                    {
                                      "notificationId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                                      "notificationType": "PARTNER_ONBOARDING",
                                      "referenceId": "PARTNER001",
                                      "status": "PENDING",
                                      "message": "Notification accepted for processing"
                                    }
                                    """))),
            @ApiResponse(responseCode = "400", description = "Validation failure",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "404", description = "No active template for notification type",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class))),
            @ApiResponse(responseCode = "422", description = "Missing mandatory template variables",
                    content = @Content(mediaType = "application/json",
                            schema = @Schema(implementation = ApiError.class)))
    })
    public ResponseEntity<NotificationAcceptedResponse> submitEmail(
            @Valid @RequestBody EmailNotificationRequestDto request,
            @Parameter(description = "Client-scoped idempotency key; duplicates return the original notification")
            @RequestHeader(value = Headers.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @RequestHeader(value = Headers.CLIENT_ID, required = false) String clientId) {

        log.info("Incoming notification request received via REST. Type: {}", request.notificationType());

        EmailNotificationRequest domainRequest = toDomain(request, idempotencyKey, clientId);
        NotificationResult result = dispatcher.dispatch(domainRequest);

        String message = result.duplicate()
                ? "Duplicate request - returning existing notification"
                : "Notification accepted for processing";

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(new NotificationAcceptedResponse(
                result.notificationId(),
                result.notificationType(),
                result.referenceId(),
                result.status(),
                message));
    }

    @GetMapping("/{notificationId}")
    @Operation(summary = "Get notification status by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Notification found"),
            @ApiResponse(responseCode = "404", description = "Notification not found")
    })
    public ResponseEntity<NotificationStatusResponse> getById(
            @PathVariable UUID notificationId) {
        NotificationEntity entity = notificationService.getNotification(notificationId);
        return ResponseEntity.ok(toStatusResponse(entity));
    }

    @GetMapping
    @Operation(summary = "List notifications by reference ID")
    public ResponseEntity<List<NotificationStatusResponse>> listByReferenceId(
            @RequestParam String referenceId) {
        List<NotificationStatusResponse> results = notificationService
                .listByReferenceId(referenceId)
                .stream()
                .map(this::toStatusResponse)
                .toList();
        return ResponseEntity.ok(results);
    }

    private EmailNotificationRequest toDomain(EmailNotificationRequestDto dto,
                                              String idempotencyKey, String clientId) {
        List<EmailNotificationRequest.Recipient> recipients = new ArrayList<>();
        addRecipients(recipients, RecipientType.TO, dto.recipients().to());
        addRecipients(recipients, RecipientType.CC, dto.recipients().cc());
        addRecipients(recipients, RecipientType.BCC, dto.recipients().bcc());

        if (recipients.isEmpty()) {
            throw new NotificationValidationException("At least one recipient is required");
        }

        NotificationType type;
        try {
            type = NotificationType.valueOf(dto.notificationType());
        } catch (IllegalArgumentException e) {
            throw new NotificationValidationException("Unsupported notificationType: " + dto.notificationType());
        }

        Map<String, String> templateData = dto.templateData() == null ? Map.of() : dto.templateData();
        return new EmailNotificationRequest(type, recipients, templateData,
                dto.referenceId(), clientId, idempotencyKey);
    }

    private void addRecipients(List<EmailNotificationRequest.Recipient> out,
                               RecipientType type, List<String> emails) {
        if (emails == null) {
            return;
        }
        for (String email : emails) {
            out.add(new EmailNotificationRequest.Recipient(type, email));
        }
    }

    private NotificationStatusResponse toStatusResponse(NotificationEntity entity) {
        List<RecipientView> views = new ArrayList<>();
        // BCC addresses are intentionally masked in API responses.
        for (NotificationRecipientEntity r : notificationService.getRecipients(entity.getNotificationId())) {
            views.add(new RecipientView(r.getRecipientType().name(),
                    r.getRecipientType() == RecipientType.BCC ? "***" : r.getEmailAddress()));
        }
        return new NotificationStatusResponse(
                entity.getNotificationId(),
                entity.getNotificationType().name(),
                entity.getReferenceId(),
                entity.getStatus(),
                entity.getAttemptCount(),
                entity.getRequestTimestamp(),
                entity.getSentTimestamp(),
                entity.getNextAttemptAt(),
                getSafeFailureReason(entity.getStatus(), entity.getFailureReason()),
                views);
    }

    private String getSafeFailureReason(com.cmp.ngw.domain.enums.NotificationStatus status, String internalFailureReason) {
        if (internalFailureReason == null) {
            return null;
        }
        return switch (status) {
            case PENDING -> "A delivery attempt failed. Another attempt is scheduled.";
            case PROCESSING -> "A previous delivery attempt failed. Another attempt is in progress.";
            case FAILED -> "Notification delivery failed. Please contact support and provide the notification ID.";
            case SENT -> null;
        };
    }
}
