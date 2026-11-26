package com.cmp.ngw.domain.exception;

/**
 * Indicates invalid configuration in a database-managed email template.
 */
public class TemplateConfigurationException extends RuntimeException {

    public TemplateConfigurationException(String message) {
        super(message);
    }

    public TemplateConfigurationException(String message, Throwable cause) {
        super(message, cause);
    }
}