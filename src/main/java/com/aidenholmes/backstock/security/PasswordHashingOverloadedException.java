package com.aidenholmes.backstock.security;

import com.aidenholmes.backstock.common.error.DomainException;

/**
 * Thrown when a password hashing operation cannot acquire a permit within the configured timeout.
 */
public class PasswordHashingOverloadedException extends DomainException {

    public PasswordHashingOverloadedException() {
        super("Password hashing is temporarily unavailable.");
    }
}
