
package com.nexabank.config;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;
import com.nexabank.service.AuthService;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;

import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;

import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.security.web.csrf.XorCsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.savedrequest.NullRequestCache;

import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    // ======================================
    // SECURITY CONFIGURATION
    // ======================================

    private static final String LOGIN_PAGE =
            "/login.html";

    private static final String DASHBOARD_PAGE =
            "/dashboard.html";

    private static final String LOGOUT_URL =
            "/api/auth/logout";

    // ======================================
    // PUBLIC PAGES
    // ======================================

    private static final String[] PUBLIC_PAGES = {
            "/",
            "/index.html",
            "/login.html",
            "/favicon.ico"
    };

    // ======================================
    // PUBLIC STATIC RESOURCES
    // ======================================

    private static final String[] PUBLIC_RESOURCES = {
            "/css/**",
            "/js/**",
            "/images/**",
            "/assets/**",
            "/fonts/**"
    };

    // ======================================
    // EMAIL OTP AUTHENTICATION APIs
    // ======================================

    private static final String[] PUBLIC_AUTH_APIS = {
            "/api/auth/send-otp",
            "/api/auth/resend-otp",
            "/api/auth/verify-otp"
    };

    // ======================================
    // PROTECTED USER PAGES
    // ======================================

    private static final String[] USER_PAGES = {
            "/dashboard.html",
            "/accounts.html",
            "/transactions.html",
            "/transfer.html",
            "/deposit.html",
            "/withdraw.html",
            "/cards.html",
            "/profile.html",
            "/settings.html",
            "/analytics.html",
            "/support.html"
    };

    // ======================================
    // PROTECTED USER APIs
    // ======================================

    private static final String[] USER_APIS = {
            "/api/user/**",
            "/api/accounts/**",
            "/api/transactions/**",
            "/api/transfers/**",
            "/api/deposits/**",
            "/api/withdrawals/**",
            "/api/cards/**",
            "/api/profile/**",
            "/api/settings/**",
            "/api/analytics/**",
            "/api/support/**"
    };

    // ======================================
    // ADMIN RESOURCES
    // ======================================

    private static final String[] ADMIN_RESOURCES = {
            "/admin.html",
            "/admin/**",
            "/api/admin/**"
    };

    // ======================================
    // CONTENT SECURITY POLICY
    // ======================================

    private static final String CONTENT_SECURITY_POLICY =

            "default-src 'self'; " +

            "script-src 'self' https://cdn.jsdelivr.net; " +

            "style-src 'self' " +
            "https://cdnjs.cloudflare.com " +
            "https://fonts.googleapis.com; " +

            "font-src 'self' " +
            "https://cdnjs.cloudflare.com " +
            "https://fonts.gstatic.com; " +

            "img-src 'self' data:; " +

            "connect-src 'self'; " +

            "object-src 'none'; " +

            "frame-src 'none'; " +

            "frame-ancestors 'none'; " +

            "base-uri 'self'; " +

            "form-action 'self'; " +

            "worker-src 'self'; " +

            "manifest-src 'self';";

    // ======================================
    // SECURITY CONTEXT REPOSITORY
    // ======================================

    @Bean
    public HttpSessionSecurityContextRepository
            securityContextRepository() {

        HttpSessionSecurityContextRepository repository =
                new HttpSessionSecurityContextRepository();

        repository.setAllowSessionCreation(true);

        repository.setDisableUrlRewriting(true);

        return repository;
    }

    // ======================================
    // CSRF TOKEN REPOSITORY
    // ======================================

    @Bean
    public HttpSessionCsrfTokenRepository
            csrfTokenRepository() {

        HttpSessionCsrfTokenRepository repository =
                new HttpSessionCsrfTokenRepository();

        repository.setHeaderName("X-CSRF-TOKEN");

        repository.setParameterName("_csrf");

        return repository;
    }

    // ======================================
    // MAIN SECURITY FILTER CHAIN
    // ======================================

    @Bean
    public SecurityFilterChain securityFilterChain(

            HttpSecurity http,

            UserRepository userRepository,

            HttpSessionSecurityContextRepository
                    securityContextRepository,

            HttpSessionCsrfTokenRepository
                    csrfTokenRepository

    ) throws Exception {

        // ==================================
        // 1. DISABLE PASSWORD BASED LOGIN
        // ==================================

        http.formLogin(
                AbstractHttpConfigurer::disable
        );

        http.httpBasic(
                AbstractHttpConfigurer::disable
        );

        http.rememberMe(
                AbstractHttpConfigurer::disable
        );

        // ==================================
        // 2. SECURITY CONTEXT
        // ==================================

        http.securityContext(context -> context

                .securityContextRepository(
                        securityContextRepository
                )

                .requireExplicitSave(true)
        );

        // ==================================
        // 3. CSRF PROTECTION
        // ==================================

        XorCsrfTokenRequestAttributeHandler
                csrfRequestHandler =
                new XorCsrfTokenRequestAttributeHandler();

        http.csrf(csrf -> csrf

                .csrfTokenRepository(
                        csrfTokenRepository
                )

                .csrfTokenRequestHandler(
                        csrfRequestHandler
                )
        );

        // ==================================
        // 4. REQUEST CACHE
        // ==================================

        http.requestCache(cache -> cache

                .requestCache(
                        new NullRequestCache()
                )
        );

        // ==================================
        // 5. SESSION MANAGEMENT
        // ==================================

        http.sessionManagement(session -> session

                .sessionCreationPolicy(
                        SessionCreationPolicy.IF_REQUIRED
                )

                .sessionFixation(fixation ->
                        fixation.changeSessionId()
                )
        );

        // ==================================
        // 6. AUTHORIZATION RULES
        // ==================================

        http.authorizeHttpRequests(auth -> auth

                // Public HTML pages

                .requestMatchers(
                        HttpMethod.GET,
                        PUBLIC_PAGES
                )
                .permitAll()

                // Public CSS, JS, images and fonts

                .requestMatchers(
                        HttpMethod.GET,
                        PUBLIC_RESOURCES
                )
                .permitAll()

                .requestMatchers(
                        HttpMethod.HEAD,
                        PUBLIC_RESOURCES
                )
                .permitAll()

                // CSRF and health endpoints

                .requestMatchers(
                        HttpMethod.GET,
                        "/api/auth/csrf",
                        "/api/status"
                )
                .permitAll()

                // Email OTP endpoints

                .requestMatchers(
                        HttpMethod.POST,
                        PUBLIC_AUTH_APIS
                )
                .permitAll()

                // Disable legacy verification endpoints

                .requestMatchers(
                        "/verify-email.html",
                        "/api/auth/verify-email",
                        "/api/auth/resend-email",
                        "/api/auth/complete-login"
                )
                .denyAll()

                // Logout

                .requestMatchers(
                        HttpMethod.POST,
                        LOGOUT_URL
                )
                .authenticated()

                // Admin access

                .requestMatchers(
                        ADMIN_RESOURCES
                )
                .hasRole("ADMIN")

                // Protected banking pages

                .requestMatchers(
                        HttpMethod.GET,
                        USER_PAGES
                )
                .hasAnyRole(
                        "USER",
                        "ADMIN"
                )

                // Protected banking APIs

                .requestMatchers(
                        USER_APIS
                )
                .hasAnyRole(
                        "USER",
                        "ADMIN"
                )

                // Block unknown endpoints

                .anyRequest()
                .denyAll()
        );

        // ==================================
        // 7. ACCOUNT STATUS FILTER
        // ==================================

        http.addFilterBefore(

                new AccountStatusFilter(
                        userRepository
                ),

                AuthorizationFilter.class
        );

        // ==================================
        // 8. SECURE LOGOUT
        // ==================================

        http.logout(logout -> logout

                .logoutUrl(LOGOUT_URL)

                .invalidateHttpSession(true)

                .clearAuthentication(true)

                .deleteCookies("JSESSIONID")

                .logoutSuccessHandler(
                        (request, response, authentication) -> {

                            writeJson(

                                    response,

                                    HttpServletResponse.SC_OK,

                                    """
                                    {
                                        "success": true,
                                        "message": "Logged out successfully.",
                                        "redirect": "/login.html"
                                    }
                                    """
                            );
                        }
                )
        );

        // ==================================
        // 9. AUTHENTICATION ERROR HANDLING
        // ==================================

        http.exceptionHandling(exception -> exception

                .authenticationEntryPoint(

                        (request, response, authException) -> {

                            handleUnauthenticated(
                                    request,
                                    response
                            );
                        }
                )

                .accessDeniedHandler(

                        (request, response, deniedException) -> {

                            if (isApiRequest(request)) {

                                writeJson(

                                        response,

                                        HttpServletResponse.SC_FORBIDDEN,

                                        """
                                        {
                                            "success": false,
                                            "message": "Access denied or invalid security token."
                                        }
                                        """
                                );

                            } else {

                                response.setStatus(
                                        HttpServletResponse.SC_FORBIDDEN
                                );

                                response.setContentType(
                                        "text/plain;charset=UTF-8"
                                );

                                response.getWriter().write(
                                        "Access denied."
                                );
                            }
                        }
                )
        );

        // ==================================
        // 10. SECURITY HEADERS
        // ==================================

        http.headers(headers -> headers

                .contentTypeOptions(options -> {})

                .frameOptions(frame ->
                        frame.deny()
                )

                .cacheControl(cache -> {})

                .httpStrictTransportSecurity(hsts -> hsts

                        .includeSubDomains(true)

                        .maxAgeInSeconds(31536000)
                )

                .referrerPolicy(referrer -> referrer

                        .policy(
                                ReferrerPolicyHeaderWriter
                                        .ReferrerPolicy.NO_REFERRER
                        )
                )

                .permissionsPolicyHeader(policy -> policy

                        .policy(

                                "camera=(), " +

                                "microphone=(), " +

                                "geolocation=(), " +

                                "payment=(), " +

                                "usb=()"
                        )
                )

                .contentSecurityPolicy(csp -> csp

                        .policyDirectives(
                                CONTENT_SECURITY_POLICY
                        )
                )
        );

        // ==================================
        // 11. BUILD SECURITY FILTER CHAIN
        // ==================================

        return http.build();
    }

    // ======================================
    // CHECK API REQUEST
    // ======================================

    private static boolean isApiRequest(
            HttpServletRequest request) {

        String path = request.getRequestURI()
                .substring(
                        request.getContextPath().length()
                );

        return path.startsWith("/api/");
    }

    // ======================================
    // SECURE JSON RESPONSE
    // ======================================

    private static void writeJson(

            HttpServletResponse response,

            int status,

            String json

    ) throws IOException {

        response.setStatus(status);

        response.setContentType(
                MediaType.APPLICATION_JSON_VALUE
        );

        response.setCharacterEncoding(
                StandardCharsets.UTF_8.name()
        );

        response.setHeader(
                "Cache-Control",
                "no-store, no-cache, must-revalidate"
        );

        response.setHeader(
                "Pragma",
                "no-cache"
        );

        response.getWriter().write(json);
    }

    // ======================================
    // HANDLE UNAUTHENTICATED REQUEST
    // ======================================

    private static void handleUnauthenticated(

            HttpServletRequest request,

            HttpServletResponse response

    ) throws IOException {

        if (isApiRequest(request)) {

            writeJson(

                    response,

                    HttpServletResponse.SC_UNAUTHORIZED,

                    """
                    {
                        "success": false,
                        "authenticated": false,
                        "message": "Authentication required. Please login again."
                    }
                    """
            );

        } else {

            response.sendRedirect(
                    request.getContextPath()
                            + LOGIN_PAGE
            );
        }
    }

    // ======================================
    // ACCOUNT STATUS SECURITY FILTER
    // ======================================

    private static final class AccountStatusFilter
            extends OncePerRequestFilter {

        private final UserRepository userRepository;

        private AccountStatusFilter(
                UserRepository userRepository) {

            this.userRepository = userRepository;
        }

        // ==================================
        // SKIP STATIC RESOURCE REQUESTS
        // ==================================

        @Override
        protected boolean shouldNotFilter(
                HttpServletRequest request) {

            String path = request.getRequestURI()
                    .substring(
                            request.getContextPath().length()
                    );

            return path.startsWith("/css/")

                    || path.startsWith("/js/")

                    || path.startsWith("/images/")

                    || path.startsWith("/assets/")

                    || path.startsWith("/fonts/")

                    || path.equals("/favicon.ico");
        }

        // ==================================
        // VALIDATE EMAIL BASED SESSION
        // ==================================

        @Override
        protected void doFilterInternal(

                HttpServletRequest request,

                HttpServletResponse response,

                FilterChain filterChain

        ) throws ServletException, IOException {

            Authentication authentication =
                    SecurityContextHolder
                            .getContext()
                            .getAuthentication();

            // Allow unauthenticated requests
            // to reach authorization rules.

            if (authentication == null

                    || !authentication.isAuthenticated()

                    || authentication instanceof
                            AnonymousAuthenticationToken) {

                filterChain.doFilter(
                        request,
                        response
                );

                return;
            }

            // ==================================
            // EMAIL BASED AUTHENTICATION
            // ==================================

            String email = User.normalizeEmail(
                    authentication.getName()
            );

            HttpSession session =
                    request.getSession(false);

            if (session == null) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            Object customerIdValue;
            Object sessionVersionValue;

            try {

                customerIdValue = session.getAttribute(
                        AuthService.SESSION_CUSTOMER_ID
                );

                sessionVersionValue = session.getAttribute(
                        AuthService.SESSION_SECURITY_VERSION
                );

            } catch (IllegalStateException exception) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            if (!(customerIdValue instanceof Long customerId)

                    || customerId <= 0

                    || !(sessionVersionValue instanceof Long sessionVersion)

                    || sessionVersion < 0) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            // Reject old mobile based sessions.

            if (email == null || !email.contains("@")) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            List<User> currentUser;

            try {

                currentUser =
                        userRepository.findByEmailIgnoreCase(
                                email
                        );

            } catch (RuntimeException exception) {

                writeJson(

                        response,

                        HttpServletResponse.SC_SERVICE_UNAVAILABLE,

                        """
                        {
                            "success": false,
                            "message": "Account verification is temporarily unavailable."
                        }
                        """
                );

                return;
            }

            // Reject missing, duplicate, unverified
            // or inactive accounts.

            if (currentUser.size() != 1

                    || !currentUser.get(0).canLogin()) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            User user = currentUser.get(0);

            // Validate immutable customer identity,
            // verified email and session security version.

            if (!customerId.equals(user.getId())

                    || !email.equals(
                            User.normalizeEmail(
                                    user.getEmail()
                            )
                    )

                    || !user.matchesSessionVersion(
                            sessionVersion
                    )

                    || user.getRole() == null) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            // ==================================
            // VALIDATE CURRENT USER ROLE
            // ==================================

            String expectedRole =
                    "ROLE_" + user.getRole().name();

            boolean validRole =

                    authentication.getAuthorities().size() == 1

                    && authentication.getAuthorities()

                            .stream()

                            .anyMatch(authority ->
                                    expectedRole.equals(
                                            authority.getAuthority()
                                    )
                            );

            if (!validRole) {

                invalidateCurrentSession(request);

                handleUnauthenticated(
                        request,
                        response
                );

                return;
            }

            // ==================================
            // REDIRECT AUTHENTICATED USERS
            // ==================================

            String path = request.getRequestURI()
                    .substring(
                            request.getContextPath().length()
                    );

            if ("GET".equals(request.getMethod())

                    && LOGIN_PAGE.equals(path)) {

                response.sendRedirect(
                        request.getContextPath()
                                + DASHBOARD_PAGE
                );

                return;
            }

            filterChain.doFilter(
                    request,
                    response
            );
        }

        // ==================================
        // INVALIDATE INELIGIBLE SESSION
        // ==================================

        private void invalidateCurrentSession(
                HttpServletRequest request) {

            SecurityContextHolder.clearContext();

            HttpSession session =
                    request.getSession(false);

            if (session != null) {

                try {

                    session.invalidate();

                } catch (IllegalStateException ignored) {

                    // Session already invalidated.
                }
            }
        }
    }
}

// ==========================================
// END OF NEXA BANK SECURITY CONFIGURATION
// ==========================================
