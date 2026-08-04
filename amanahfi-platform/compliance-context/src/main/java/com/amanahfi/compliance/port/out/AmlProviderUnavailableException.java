package com.amanahfi.compliance.port.out;

public class AmlProviderUnavailableException extends RuntimeException {
    public AmlProviderUnavailableException(String message) {
        super(message);
    }

    public AmlProviderUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
