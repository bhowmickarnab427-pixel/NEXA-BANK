
package com.nexabank.config;

// ==========================================
// NEXA BANK - SPRING SECURITY CONFIGURATION
// ==========================================

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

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
import java.util.Optional;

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
    // PUBLIC PAGE ACCESS
    // ======================================

    private static final String[] PUBLIC_PAGES = {

        "/",

        "/index.html",

        "/login.html",

        "/verify-email.html",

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
    // PUBLIC AUTHENTICATION ENDPOINTS
    // ======================================

    private static final String[] PUBLIC_AUTH_APIS = {

        "/api/auth/send-otp",

        "/api/auth/resend-otp",

        "/api/auth/verify-otp",

        "/api/auth/verify-email",

        "/api/auth/resend-email",

        "/api/auth/complete-login"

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
    // PROTECTED USER API ENDPOINTS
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
    // ADMIN ACCESS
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

        repository.setHeaderName(
            "X-CSRF-TOKEN"
        );

        repository.setParameterName(
            "_csrf"
        );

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
        // 1. DISABLE PASSWORD-BASED LOGIN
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
        // 2. SECURITY CONTEXT MANAGEMENT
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

            // Public HTML pages.

            .requestMatchers(
                HttpMethod.GET,
                PUBLIC_PAGES
            )
            .permitAll()

            // Public CSS, JS, images and fonts.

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

            // Public CSRF token endpoint.

            .requestMatchers(

                HttpMethod.GET,

                "/api/auth/csrf",

                "/api/status"

            )
            .permitAll()

            // OTP and email verification APIs.
            // CSRF protection remains enabled.

            .requestMatchers(

                HttpMethod.POST,

                PUBLIC_AUTH_APIS

            )
            .permitAll()

            // Logout endpoint.

            .requestMatchers(

                HttpMethod.POST,

                LOGOUT_URL

            )
            .authenticated()

            // Admin-only pages and APIs.

            .requestMatchers(
                ADMIN_RESOURCES
            )
            .hasRole("ADMIN")

            // Authenticated banking pages.

            .requestMatchers(
                HttpMethod.GET,
                USER_PAGES
            )
            .hasAnyRole(
                "USER",
                "ADMIN"
            )

            // Authenticated banking APIs.

            .requestMatchers(
                USER_APIS
            )
            .hasAnyRole(
                "USER",
                "ADMIN"
            )

            // Block every unknown endpoint.

            .anyRequest()
            .denyAll()

        );

        // ==================================
        // 7. ACCOUNT STATUS VALIDATION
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

            .logoutUrl(
                LOGOUT_URL
            )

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

            // Prevent MIME type sniffing.

            .contentTypeOptions(options -> {})

            // Prevent clickjacking.

            .frameOptions(frame ->

                frame.deny()

            )

            // Prevent sensitive page caching.

            .cacheControl(cache -> {})

            // HTTPS security.

            .httpStrictTransportSecurity(hsts -> hsts

                .includeSubDomains(true)

                .maxAgeInSeconds(31536000)

            )

            // Prevent referrer information leakage.

            .referrerPolicy(referrer -> referrer

                .policy(

                    ReferrerPolicyHeaderWriter
                        .ReferrerPolicy.NO_REFERRER

                )

            )

            // Restrict browser permissions.

            .permissionsPolicyHeader(policy -> policy

                .policy(

                    "camera=(), " +

                    "microphone=(), " +

                    "geolocation=(), " +

                    "payment=(), " +

                    "usb=()"

                )

            )

            // Content Security Policy.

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

        HttpServletRequest request

    ) {

        String path = request.getRequestURI()

            .substring(
                request.getContextPath().length()
            );

        return path.startsWith("/api/");

    }

    // ======================================
    // WRITE SECURE JSON RESPONSE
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

            UserRepository userRepository

        ) {

            this.userRepository =
                userRepository;

        }

        // ==================================
        // SKIP STATIC RESOURCE REQUESTS
        // ==================================

        @Override
        protected boolean shouldNotFilter(

            HttpServletRequest request

        ) {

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
        // VALIDATE CURRENT USER SESSION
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
            // to continue to authorization rules.

            if (

                authentication == null

                || !authentication.isAuthenticated()

                || authentication instanceof
                    AnonymousAuthenticationToken

            ) {

                filterChain.doFilter(

                    request,

                    response

                );

                return;

            }

            // Authentication principal is
            // the verified mobile number.

            String mobile =
                authentication.getName();

            Optional<User> currentUser;

            try {

                currentUser =

                    userRepository.findByMobile(
                        mobile
                    );

            } catch (RuntimeException exception) {

                // Fail closed if account status
                // cannot be checked.

                writeJson(

                    response,

                    HttpServletResponse
                        .SC_SERVICE_UNAVAILABLE,

                    """
                    {
                        "success": false,
                        "message": "Account verification is temporarily unavailable."
                    }
                    """

                );

                return;

            }

            // Reject deleted or blocked accounts.

            if (

                currentUser.isEmpty()

                || !currentUser.get().canLogin()

            ) {

                invalidateCurrentSession(request);

                handleUnauthenticated(

                    request,

                    response

                );

                return;

            }

            User user = currentUser.get();

            // Verify that the session role still
            // matches the current database role.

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

            // Redirect logged-in users away
            // from the login page.

            String path = request.getRequestURI()

                .substring(
                    request.getContextPath().length()
                );

            if (

                "GET".equals(request.getMethod())

                && LOGIN_PAGE.equals(path)

            ) {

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

            HttpServletRequest request

        ) {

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
