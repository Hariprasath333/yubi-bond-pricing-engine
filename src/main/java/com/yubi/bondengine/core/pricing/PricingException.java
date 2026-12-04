package com.yubi.bondengine.core.pricing;

/** Raised when a valid request cannot be priced (e.g. no yield reproduces the quoted price). */
public class PricingException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public PricingException(String message) {
        super(message);
    }
}
