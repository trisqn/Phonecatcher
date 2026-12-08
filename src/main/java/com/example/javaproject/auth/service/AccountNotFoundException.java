package com.example.javaproject.auth.service;

/**
 * Indicates that the account named by a valid access token no longer exists in storage. JWTs are
 * stateless, so a token can outlive its account; services raise this when they resolve the caller.
 */
public class AccountNotFoundException extends RuntimeException {

    /**
     * Creates the missing-account exception.
     */
    public AccountNotFoundException() {
        super("Authenticated account no longer exists");
    }
}
