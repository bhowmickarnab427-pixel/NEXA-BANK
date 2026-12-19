
package com.nexabank.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import org.springframework.security.config.annotation.web
        .builders.HttpSecurity;

import org.springframework.security.config.annotation.web
        .configuration.EnableWebSecurity;

import org.springframework.security.config.annotation.web
        .configurers.AbstractHttpConfigurer;

import org.springframework.security.config.http
        .SessionCreationPolicy;

import org.springframework.security.web.SecurityFilterChain;

import org.springframework.security.web.context
        .HttpSessionSecurityContextRepository;

import org.springframework.security.web.csrf
        .HttpSessionCsrfTokenRepository;

import org.springframework.security.web.savedrequest
        .NullRequestCache;

import org.springframework.http.HttpMethod;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

// ==========================================
// NEXA BANK - SECURITY CONFIGURATION
// ==========================================

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    // ======================================
    // SECURITY CONTEXT REPOSITORY
    // ======================================

    @Bean
    public HttpSessionSecurityContextRepository
    securityContextRepository() {

        return new HttpSessionSecurityContextRepository();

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
            HttpSecurity http
    ) throws Exception {

        http

            // ==================================
            // DISABLE DEFAULT PASSWORD LOGIN
            // ==================================

            .formLogin(
                    AbstractHttpConfigurer::disable
            )

            .httpBasic(
                    AbstractHttpConfigurer::disable
            )

            .rememberMe(
                    AbstractHttpConfigurer::disable
            )

            // ==================================
            // SECURITY CONTEXT CONFIGURATION
            // ==================================

            .securityContext(context -> context

                    .securityContextRepository(
                            securityContextRepository()
                    )

                    .requireExplicitSave(true)

            )

            // ==================================
            // ENABLE CSRF PROTECTION
            // ==================================

            .csrf(csrf -> csrf

                    .csrfTokenRepository(
                            csrfTokenRepository()
                    )

            )

            // ==================================
            // REQUEST CACHE CONFIGURATION
            // ==================================

            .requestCache(cache -> cache

                    .requestCache(
                            new NullRequestCache()
                    )

            )

            // ==================================
            // PAGE AND API AUTHORIZATION
            // ==================================

            .authorizeHttpRequests(auth -> auth

                    // Public frontend pages

                    .requestMatchers(
                            HttpMethod.GET,
                            "/",
                            "/index.html",
                            "/login.html",
                            "/verify-email.html",
                            "/favicon.ico"
                    ).permitAll()

                    // Public CSS and JavaScript

                    .requestMatchers(
                            HttpMethod.GET,
                            "/css/**",
                            "/js/**",
                            "/images/**",
                            "/assets/**",
                            "/fonts/**"
                    ).permitAll()

                    // Public CSRF endpoint

                    .requestMatchers(
                            HttpMethod.GET,
                            "/api/auth/csrf"
                    ).permitAll()

                    // OTP and verification endpoints

                    .requestMatchers(
                            HttpMethod.POST,
                            "/api/auth/send-otp",
                            "/api/auth/resend-otp",
                            "/api/auth/verify-otp",
                            "/api/auth/verify-email",
                            "/api/auth/resend-email",
                            "/api/auth/complete-login"
                    ).permitAll()

                    // Educational system health API

                    .requestMatchers(
                            HttpMethod.GET,
                            "/api/status"
                    ).permitAll()

                    // Admin-only pages and APIs

                    .requestMatchers(
                            "/admin.html",
                            "/admin/**",
                            "/api/admin/**"
                    ).hasRole("ADMIN")

                    // Protected banking pages

                    .requestMatchers(
                            "/dashboard.html",
                            "/accounts.html",
                            "/transactions.html",
                            "/transfer.html",
                            "/cards.html",
                            "/profile.html",
                            "/settings.html",
                            "/analytics.html",
                            "/support.html"
                    ).hasAnyRole("USER", "ADMIN")

                    // Protected banking APIs

                    .requestMatchers(
                            "/api/user/**",
                            "/api/accounts/**",
                            "/api/transactions/**",
                            "/api/transfers/**",
                            "/api/cards/**",
                            "/api/profile/**",
                            "/api/analytics/**",
                            "/api/support/**"
                    ).hasAnyRole("USER", "ADMIN")

                    // Logout requires authentication

                    .requestMatchers(
                            HttpMethod.POST,
                            "/api/auth/logout"
                    ).authenticated()

                    // Deny unknown routes by default

                    .anyRequest().denyAll()

            )

            // ==================================
            // SESSION MANAGEMENT
            // ==================================

            .sessionManagement(session -> session

                    .sessionCreationPolicy(
                            SessionCreationPolicy.IF_REQUIRED
                    )

                    .sessionFixation(fixation ->
                            fixation.changeSessionId()
                    )

            )

            // ==================================
            // SECURE LOGOUT
            // ==================================

            .logout(logout -> logout

                    .logoutUrl("/api/auth/logout")

                    .invalidateHttpSession(true)

                    .clearAuthentication(true)

                    .deleteCookies("JSESSIONID")

                    .logoutSuccessHandler(
                            (request, response, authentication) -> {

                                writeJsonResponse(
                                        response,
                                        HttpServletResponse.SC_OK,
                                        """
                                        {
                                            "success": true,
                                            "message": "Logout successful.",
                                            "redirect": "/login.html"
                                        }
                                        """
                                );

                            }
                    )

            )

            // ==================================
            // UNAUTHORIZED ACCESS HANDLING
            // ==================================

            .exceptionHandling(exception -> exception

                    .authenticationEntryPoint(
                            (request, response, error) -> {

                                if (isApiRequest(request)) {

                                    writeJsonResponse(
                                            response,
                                            HttpServletResponse
                                                    .SC_UNAUTHORIZED,
                                            """
                                            {
                                                "success": false,
                                                "message": "Authentication required."
                                            }
                                            """
                                    );

                                } else {

                                    response.sendRedirect(
                                            request.getContextPath()
                                            + "/login.html"
                                    );

                                }

                            }
                    )

                    // Access denied and CSRF errors

                    .accessDeniedHandler(
                            (request, response, error) -> {

                                if (isApiRequest(request)) {

                                    writeJsonResponse(
                                            response,
                                            HttpServletResponse
                                                    .SC_FORBIDDEN,
                                            """
                                            {
                                                "success": false,
                                                "message": "Access denied or invalid security token."
                                            }
                                            """
                                    );

                                } else {

                                    response.sendError(
                                            HttpServletResponse
                                                    .SC_FORBIDDEN
                                    );

                                }

                            }
                    )

            )

            // ==================================
            // HTTP SECURITY HEADERS
            // ==================================

            .headers(headers -> headers

                    // Prevent MIME type sniffing

                    .contentTypeOptions(options -> {})

                    // Prevent clickjacking

                    .frameOptions(frame ->
                            frame.deny()
                    )

                    // Prevent sensitive response caching

                    .cacheControl(cache -> {})

                    // HTTPS transport security

                    .httpStrictTransportSecurity(hsts -> hsts

                            .includeSubDomains(true)

                            .maxAgeInSeconds(31536000)

                    )

                    // Referrer privacy

                    .referrerPolicy(referrer -> referrer

                            .policy(
                                org.springframework.security.web
                                .header.writers
                                .ReferrerPolicyHeaderWriter
                                .ReferrerPolicy.NO_REFERRER
                            )

                    )

                    // Browser permissions

                    .permissionsPolicy(permissions ->

                            permissions.policy(
                                    "camera=(), "
                                    + "microphone=(), "
                                    + "geolocation=(), "
                                    + "payment=()"
                            )

                    )

                    // Content Security Policy

                    .contentSecurityPolicy(csp ->

                            csp.policyDirectives(

                                    "default-src 'self'; "

                                    + "script-src 'self' "
                                    + "https://cdn.jsdelivr.net; "

                                    + "style-src 'self' "
                                    + "https://cdnjs.cloudflare.com "
                                    + "https://fonts.googleapis.com; "

                                    + "font-src 'self' "
                                    + "https://cdnjs.cloudflare.com "
                                    + "https://fonts.gstatic.com; "

                                    + "img-src 'self' data:; "

                                    + "connect-src 'self'; "

                                    + "object-src 'none'; "

                                    + "frame-ancestors 'none'; "

                                    + "base-uri 'self'; "

                                    + "form-action 'self';"

                            )

                    )

            );

        return http.build();

    }

    // ======================================
    // CHECK WHETHER REQUEST IS AN API REQUEST
    // ======================================

    private boolean isApiRequest(
            HttpServletRequest request
    ) {

        String path = request.getRequestURI();

        String contextPath = request.getContextPath();

        return path.startsWith(
                contextPath + "/api/"
        );

    }

    // ======================================
    // JSON SECURITY RESPONSE
    // ======================================

    private void writeJsonResponse(
            HttpServletResponse response,
            int status,
            String body
    ) throws IOException {

        response.setStatus(status);

        response.setContentType(
                "application/json"
        );

        response.setCharacterEncoding(
                "UTF-8"
        );

        response.setHeader(
                "Cache-Control",
                "no-store"
        );

        response.getWriter().write(body);

    }

}

// ==========================================
// END OF NEXA BANK SECURITY CONFIGURATION
// ==========================================
