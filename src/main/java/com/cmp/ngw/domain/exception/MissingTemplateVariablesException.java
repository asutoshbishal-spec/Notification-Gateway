package com.cmp.ngw.domain.exception;

import java.util.List;

public class MissingTemplateVariablesException extends RuntimeException {
    private final List<String> missingVariables;

    public MissingTemplateVariablesException(String message, List<String> missingVariables) {
        super(message);
        this.missingVariables = List.copyOf(missingVariables);
    }

    public List<String> getMissingVariables() {
        return missingVariables;
    }
}
