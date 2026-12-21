package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;

@Service
public class SessionIdentityService {

    private final UserRepository userRepository;

    private final EmailReservationService
            emailReservationService;

    private final EntityManager entityManager;

    public SessionIdentityService(
            UserRepository userRepository,
            EmailReservationService emailReservationService,
            EntityManager entityManager
    ) {

        this.userRepository = userRepository;

        this.emailReservationService =
                emailReservationService;

        this.entityManager = entityManager;
    }

    // ==========================================
    // 1. AUTHENTICATED SESSION IDENTITY
    // ==========================================

    public record SessionIdentity(
            Long customerId,
            String email,
            long sessionVersion,
            String sessionId
    ) {

        @Override
        public String toString() {

            return "SessionIdentity[REDACTED]";
        }
    }

    // ==========================================
    // 2. CURRENT HTTP REQUEST
    // ==========================================

    private HttpServletRequest getCurrentRequest() {

        if (!(RequestContextHolder.getRequestAttributes()
                instanceof ServletRequestAttributes attributes)) {

            throw denied();
        }

        return attributes.getRequest();
    }

    // ==========================================
    // 3. CURRENT AUTHENTICATION
    // ==========================================

    private Authentication getAuthentication() {

        Authentication authentication =
                SecurityContextHolder.getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof
                   AnonymousAuthenticationToken) {

            throw denied();
        }

        return authentication;
    }

    // ==========================================
    // 4. EMAIL NORMALIZATION
    // ==========================================

    private String normalizeEmail(String email) {

        if (email == null
                || email.isBlank()
                || email.length() > 254
                || !email.contains("@")) {

            throw denied();
        }

        return email.trim()
                .toLowerCase(Locale.ROOT);
    }

    // ==========================================
    // 5. READ TRUSTED SESSION IDENTITY
    // ==========================================

    public SessionIdentity getCurrentIdentity() {

        Authentication authentication =
                getAuthentication();

        HttpServletRequest request =
                getCurrentRequest();

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            throw denied();
        }

        try {

            Object customerIdValue =
                    session.getAttribute(
                            AuthService.SESSION_CUSTOMER_ID
                    );

            Object sessionVersionValue =
                    session.getAttribute(
                            AuthService.SESSION_SECURITY_VERSION
                    );

            if (!(customerIdValue instanceof Long customerId)
                    || customerId <= 0
                    || !(sessionVersionValue instanceof Long version)
                    || version < 0) {

                throw denied();
            }

            return new SessionIdentity(
                    customerId,
                    normalizeEmail(authentication.getName()),
                    version,
                    session.getId()
            );

        } catch (IllegalStateException exception) {

            throw denied();
        }
    }

    // ==========================================
    // 6. VALIDATE CURRENT CUSTOMER
    // ==========================================

    private void validateCustomer(
            User user,
            SessionIdentity identity
    ) {

        if (user == null

                || !identity.customerId().equals(
                        user.getId()
                )

                || !user.canLogin()

                || !user.isEmailVerified()

                || user.getRole() == null

                || !identity.email().equals(
                        normalizeEmail(user.getEmail())
                )

                || !user.matchesSessionVersion(
                        identity.sessionVersion()
                )) {

            throw denied();
        }

        Authentication authentication =
                getAuthentication();

        if (!identity.email().equals(
                normalizeEmail(authentication.getName())
        )) {

            throw denied();
        }

        String expectedRole =
                "ROLE_" + user.getRole().name();

        if (!"ROLE_USER".equals(expectedRole)
                && !"ROLE_ADMIN".equals(expectedRole)) {

            throw denied();
        }

        long roleCount =
                authentication.getAuthorities()
                        .stream()
                        .filter(authority ->
                                authority.getAuthority() != null
                                && authority.getAuthority()
                                        .startsWith("ROLE_")
                        )
                        .count();

        boolean validRole =
                authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                expectedRole.equals(
                                        authority.getAuthority()
                                )
                        );

        if (roleCount != 1 || !validRole) {

            throw denied();
        }
    }

    // ==========================================
    // 7. VERIFY SESSION HAS NOT CHANGED
    // ==========================================

    public void requireSameSession(
            SessionIdentity expectedIdentity
    ) {

        if (expectedIdentity == null) {

            throw denied();
        }

        SessionIdentity currentIdentity =
                getCurrentIdentity();

        if (!expectedIdentity.equals(currentIdentity)) {

            throw denied();
        }
    }

    // ==========================================
    // 8. READ-ONLY CUSTOMER VALIDATION
    // ==========================================

    @Transactional(readOnly = true)
    public User requireAuthenticatedUser() {

        SessionIdentity identity =
                getCurrentIdentity();

        User user = userRepository
                .findById(identity.customerId())
                .orElseThrow(this::denied);

        validateCustomer(user, identity);

        if (!emailReservationService.isActiveEmailOwner(
                identity.customerId(),
                identity.email()
        )) {

            throw denied();
        }

        requireSameSession(identity);

        return user;
    }

    // ==========================================
    // 9. LOCKED CUSTOMER VALIDATION
    // ==========================================

    @Transactional(
            propagation = Propagation.MANDATORY
    )
    public User requireLockedAuthenticatedUser() {

        SessionIdentity identity =
                getCurrentIdentity();

        User user = userRepository
                .findByIdForUpdate(
                        identity.customerId()
                )
                .orElseThrow(this::denied);

        entityManager.refresh(
                user,
                LockModeType.PESSIMISTIC_WRITE
        );

        validateCustomer(user, identity);

        emailReservationService
                .requireActiveEmailOwnership(
                        identity.customerId(),
                        identity.email()
                );

        requireSameSession(identity);

        return user;
    }

    // ==========================================
    // 10. STANDARD SECURITY ERROR
    // ==========================================

    private AccessDeniedException denied() {

        return new AccessDeniedException(
                "Authentication expired or account unavailable. Please login again."
        );
    }
}
