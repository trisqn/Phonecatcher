package com.example.javaproject.support;

import com.example.javaproject.entity.User;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

/**
 * MockMvc request authentication shaped like the application's real JWTs: the subject is the
 * e-mail and the authority is the role.
 */
public final class TestAuthentication {

    private TestAuthentication() {
    }

    public static RequestPostProcessor as(User user) {
        return jwt().jwt(token -> token.subject(user.getEmail()))
                .authorities(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()));
    }

    /** A valid token whose account no longer exists, e.g. deleted after the token was issued. */
    public static RequestPostProcessor asDeletedAccount(String role) {
        return jwt().jwt(token -> token.subject("deleted-" + UUID.randomUUID() + "@example.test"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }
}
