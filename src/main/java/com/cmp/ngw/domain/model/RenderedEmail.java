package com.cmp.ngw.domain.model;

import java.util.List;

/**
 * Fully rendered email ready to be handed to an {@code EmailProvider}.
 */
public record RenderedEmail(
        String subject,
        String htmlBody,
        List<String> to,
        List<String> cc,
        List<String> bcc) {
}
