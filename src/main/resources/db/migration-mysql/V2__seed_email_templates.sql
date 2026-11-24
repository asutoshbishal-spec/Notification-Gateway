
-- Seed email templates for all supported notification types.
-- required_variables is a JSON array of mandatory {{placeholder}} names.

INSERT INTO email_templates
    (template_id, template_code, template_name, template_version,
     subject_template, body_html, required_variables, active_status)
VALUES
    (UUID_TO_BIN('11111111-1111-1111-1111-111111111101'), 'PARTNER_ONBOARDING',
     'Partner Onboarding', 1,
     'Welcome to CMP - {{partnerName}}',
     '<html><body><p>Hello {{contactName}},</p><p>Your partner {{partnerName}} has been successfully onboarded to CMP.</p><p>Partner ID: {{partnerId}}</p><p>Regards,<br>CMP Team</p></body></html>',
     '["partnerName","contactName","partnerId"]', TRUE),

    (UUID_TO_BIN('11111111-1111-1111-1111-111111111102'), 'USER_CREATED',
     'User Created', 1,
     'Your CMP account is ready - {{userName}}',
     '<html><body><p>Hello {{userName}},</p><p>Your CMP user account has been created successfully.</p><p>User ID: {{userId}}</p><p>If you did not request this, please contact support.</p><p>Regards,<br>CMP Team</p></body></html>',
     '["userName","userId"]', TRUE),

    (UUID_TO_BIN('11111111-1111-1111-1111-111111111103'), 'SIM_ACTIVATION',
     'SIM Activation', 1,
     'Your SIM is now active - {{msisdn}}',
     '<html><body><p>Hello {{customerName}},</p><p>Your SIM card ending in {{msisdn}} has been activated on the CMP platform.</p><p>Activation date: {{activationDate}}</p><p>Regards,<br>CMP Team</p></body></html>',
     '["customerName","msisdn","activationDate"]', TRUE),

    (UUID_TO_BIN('11111111-1111-1111-1111-111111111104'), 'ORDER_COMPLETED',
     'Order Completed', 1,
     'Order {{orderId}} completed',
     '<html><body><p>Hello {{customerName}},</p><p>Your order <strong>{{orderId}}</strong> has been completed.</p><p>Total amount: {{orderTotal}}</p><p>Thank you for shopping with CMP.</p><p>Regards,<br>CMP Team</p></body></html>',
     '["customerName","orderId","orderTotal"]', TRUE),

    (UUID_TO_BIN('11111111-1111-1111-1111-111111111105'), 'PASSWORD_RESET',
     'Password Reset', 1,
     'CMP password reset request',
     '<html><body><p>Hello {{userName}},</p><p>A password reset was requested for your CMP account.</p><p>Reset token: {{resetToken}}</p><p>This link expires at {{expiryTime}}.</p><p>If you did not request this, please ignore this email.</p><p>Regards,<br>CMP Team</p></body></html>',
     '["userName","resetToken","expiryTime"]', TRUE);
