package com.nexabank.service;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.authentication.logout.CookieClearingLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;

import org.springframework.stereotype.Service;

// ============================================
// NEXA BANK - SECURE SESSION INVALIDATION
// EDUCATIONAL BANKING SIMULATION
// ============================================

@Service
public class SecureSessionInvalidationService {

    // ========================================
    // 1. LOGGER
    // ========================================

    private static final Logger logger =
            LoggerFactory.getLogger(
                SecureSessionInvalidationService.class
            );

    // ========================================
    // 2. SECURITY HANDLERS
    // ========================================

    private final SecurityContextLogoutHandler
            securityContextLogoutHandler;

    private final CookieClearingLogoutHandler
            cookieClearingLogoutHandler;

    // ========================================
    // 3. CONSTRUCTOR
    // ========================================

    public SecureSessionInvalidationService(

        HttpSessionSecurityContextRepository
                securityContextRepository

    ) {

        this.securityContextLogoutHandler =
                new SecurityContextLogoutHandler();

        this.securityContextLogoutHandler
                .setInvalidateHttpSession(true);

        this.securityContextLogoutHandler
                .setClearAuthentication(true);

        this.securityContextLogoutHandler
                .setSecurityContextRepository(
                    securityContextRepository
                );

        this.cookieClearingLogoutHandler =
                new CookieClearingLogoutHandler(
                    "JSESSIONID"
                );
    }

    // ========================================
    // 4. INVALIDATE CURRENT SESSION
    // ========================================

    public void invalidateCurrentSession(

        HttpServletRequest request,

        HttpServletResponse response

    ) {

        if (request == null || response == null) {

            throw new IllegalArgumentException(
                "HTTP request and response are required."
            );
        }

        try {

            securityContextLogoutHandler.logout(

                request,

                response,

                SecurityContextHolder
                    .getContext()
                    .getAuthentication()
            );

        } catch (RuntimeException exception) {

            logger.warn(

                "Standard session invalidation failed: {}",

                exception.getClass().getSimpleName()
            );

            invalidateSessionFallback(request);

        } finally {

            SecurityContextHolder.clearContext();
        }

        // ====================================
        // REMOVE SESSION COOKIE
        // ====================================

        try {

            cookieClearingLogoutHandler.logout(

                request,

                response,

                null
            );

        } catch (RuntimeException exception) {

            logger.warn(

                "Session cookie cleanup failed: {}",

                exception.getClass().getSimpleName()
            );
        }
    }

    // ========================================
    // 5. FALLBACK SESSION INVALIDATION
    // ========================================

    private void invalidateSessionFallback(

        HttpServletRequest request

    ) {

        try {

            HttpSession session =
                    request.getSession(false);

            if (session != null) {

                session.invalidate();
            }

        } catch (IllegalStateException exception) {

            // Session may already be invalidated.

            logger.debug(
                "HTTP session is no longer available."
            );

        } catch (RuntimeException exception) {

            logger.warn(

                "Fallback session invalidation failed: {}",

                exception.getClass().getSimpleName()
            );
        }
    }
}

// ============================================
// END OF NEXA BANK SECURE SESSION INVALIDATION
// ============================================
