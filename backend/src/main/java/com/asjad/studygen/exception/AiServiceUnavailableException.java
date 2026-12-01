package com.asjad.studygen.exception;

/**
 * Thrown when no Gemini API key is configured or all configured Gemini models
 * fail to return a valid response within bounded retry/timeout limits.
 */
public class AiServiceUnavailableException extends RuntimeException {

    private final String code;

    public AiServiceUnavailableException(String message) {
        super(message);
        this.code = "AI_UNAVAILABLE";
    }

    public AiServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
        this.code = "AI_UNAVAILABLE";
    }

    public String getCode() {
        return code;
    }
}

