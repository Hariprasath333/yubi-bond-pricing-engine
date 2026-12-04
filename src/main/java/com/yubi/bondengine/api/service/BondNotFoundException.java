package com.yubi.bondengine.api.service;

public class BondNotFoundException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public BondNotFoundException(String id) {
        super("bond not found: " + id);
    }
}
