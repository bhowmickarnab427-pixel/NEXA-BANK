package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import com.nexabank.service.TransactionService.StatementData;
import com.nexabank.service.StatementEmailService.StatementEmailResult;

import jakarta.servlet.http.HttpSession;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.GeneralSecurityException;

import java.time.Instant;
import java.time.LocalDateTime;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
public class StatementSecurityService {

    /* ==========================================
       1. SECURITY CONFIGURATION
    ========================================== */

    private static final long OTP_EXPIRY_SECONDS = 300;

    private static final long RESEND_COOLDOWN_SECONDS = 60;

    private static final long RATE_LIMIT_WINDOW_SECONDS = 900;

    private static final int MAX_OTP_SENDS = 3;

    private static final int MAX_VERIFICATION_ATTEMPTS = 5;

    private static final int MAX_CUSTOMER_STATES = 10000;

    private static final String HMAC_ALGORITHM =
            "HmacSHA256";

    private final byte[] hmacSecret = new byte[32];

    private final Object securityLock = new Object();

    private final Map<Long, CustomerSecurityState>
            customerStates = new HashMap<>();

    private final UserRepository userRepository;

    private final StatementService statementService;

    private final StatementOtpService statementOtpService;

    private final StatementEmailService statementEmailService;

    /* ==========================================
       2. CONSTRUCTOR
    ========================================== */

    public StatementSecurityService(

            UserRepository userRepository,

            StatementService statementService,

            StatementOtpService statementOtpService,

            StatementEmailService statementEmailService

    ) {

        this.userRepository = userRepository;

        this.statementService = statementService;

        this.statementOtpService = statementOtpService;

        this.statementEmailService = statementEmailService;

        new SecureRandom().nextBytes(hmacSecret);

    }

    /* ==========================================
       3. REQUEST STATEMENT OTP
    ========================================== */

    public OtpChallengeResponse requestOtp(

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate,

            HttpSession session

    ) {

        validateSession(session);

        User customer = getAuthenticatedCustomer();

        validateStatementRequest(
                accountId,
                startDate,
                endDate
        );

        String sessionId = session.getId();

        synchronized (securityLock) {

            CustomerSecurityState existing =
                    getCustomerState(customer.getId());

            checkSendAllowed(existing, Instant.now());

        }

        // Verify account ownership and statement data
        // before sending any OTP.

        StatementData statement =
                statementService.getStatementPreview(

                        accountId,

                        startDate,

                        endDate

                );

        if (!accountId.equals(statement.accountId())) {

            throw new AccessDeniedException(
                    "Invalid statement account."
            );

        }

        User currentCustomer =
                getAuthenticatedCustomer();

        verifySameCustomer(customer, currentCustomer);

        validateSession(session);

        if (!sessionId.equals(session.getId())) {

            throw new AccessDeniedException(
                    "Customer session changed."
            );

        }

        String otp = statementOtpService.generateOtp();

        String challengeId =
                UUID.randomUUID().toString();

        CustomerSecurityState state;

        OtpChallenge challenge;

        synchronized (securityLock) {

            Instant now = Instant.now();

            state = getCustomerState(customer.getId());

            checkSendAllowed(state, now);

            byte[] otpHash = hashOtp(

                    challengeId,

                    customer.getId(),

                    sessionId,

                    customer.getEmail(),

                    accountId,

                    startDate,

                    endDate,

                    otp

            );

            challenge = new OtpChallenge(

                    challengeId,

                    customer.getId(),

                    sessionId,

                    customer.getEmail(),

                    accountId,

                    startDate,

                    endDate,

                    otpHash,

                    now.plusSeconds(OTP_EXPIRY_SECONDS)

            );

            state.challenge = challenge;

            state.sendCount++;

            state.lastSendAt = now;

            state.busy = true;

        }

        boolean submitted = false;

        try {

            statementOtpService.sendStatementOtp(

                    customer.getEmail(),

                    customer.getFullName(),

                    statement.maskedAccountNumber(),

                    otp

            );

            submitted = true;

        } finally {

            synchronized (securityLock) {

                state.busy = false;

                if (!submitted) {

                    state.challenge = null;

                }

            }

        }

        return new OtpChallengeResponse(

                true,

                "Statement verification OTP submitted.",

                challengeId,

                maskEmail(customer.getEmail()),

                remainingSeconds(challenge.expiresAt()),

                RESEND_COOLDOWN_SECONDS

        );

    }

    /* ==========================================
       4. RESEND STATEMENT OTP
    ========================================== */

    public OtpChallengeResponse resendOtp(

            String challengeId,

            HttpSession session

    ) {

        validateSession(session);

        validateChallengeId(challengeId);

        User customer = getAuthenticatedCustomer();

        OtpChallenge challenge;

        synchronized (securityLock) {

            CustomerSecurityState state =
                    getCustomerState(customer.getId());

            challenge = requireChallenge(

                    state,

                    challengeId,

                    customer,

                    session

            );

            checkSendAllowed(state, Instant.now());

        }

        // Generate a new OTP and invalidate
        // the previous challenge.

        return requestOtp(

                challenge.accountId(),

                challenge.startDate(),

                challenge.endDate(),

                session

        );

    }

    /* ==========================================
       5. VERIFY OTP AND SEND STATEMENT
    ========================================== */

    public StatementEmailResult verifyOtpAndSend(

            String challengeId,

            String otp,

            String pdfPassword,

            HttpSession session

    ) {

        validateSession(session);

        validateChallengeId(challengeId);

        validateOtp(otp);

        validatePdfPassword(pdfPassword);

        User customer = getAuthenticatedCustomer();

        CustomerSecurityState state;

        OtpChallenge challenge;

        synchronized (securityLock) {

            state = getCustomerState(customer.getId());

            challenge = requireChallenge(

                    state,

                    challengeId,

                    customer,

                    session

            );

            if (!Instant.now().isBefore(
                    challenge.expiresAt()
            )) {

                throw new StatementSecurityException(

                        "OTP_EXPIRED",

                        "Your OTP has expired. Request a new OTP."

                );

            }

            if (state.failedAttempts >=
                    MAX_VERIFICATION_ATTEMPTS) {

                state.challenge = null;

                throw new StatementSecurityException(

                        "ATTEMPT_LIMIT_REACHED",

                        "Too many incorrect attempts. Try again later."

                );

            }

            byte[] submittedHash = hashOtp(

                    challenge.challengeId(),

                    challenge.customerId(),

                    challenge.sessionId(),

                    challenge.customerEmail(),

                    challenge.accountId(),

                    challenge.startDate(),

                    challenge.endDate(),

                    otp

            );

            boolean validOtp =
                    MessageDigest.isEqual(

                            challenge.otpHash(),

                            submittedHash

                    );

            if (!validOtp) {

                state.failedAttempts++;

                int remaining =
                        MAX_VERIFICATION_ATTEMPTS -
                                state.failedAttempts;

                if (remaining <= 0) {

                    state.challenge = null;

                    throw new StatementSecurityException(

                            "ATTEMPT_LIMIT_REACHED",

                            "Maximum OTP attempts exceeded."

                    );

                }

                throw new StatementSecurityException(

                        "INVALID_OTP",

                        "Incorrect OTP. Remaining attempts: "
                                + remaining

                );

            }

            // Consume OTP before sending the PDF.
            // Prevent concurrent or repeated delivery.

            state.challenge = null;

            state.busy = true;

        }

        try {

            User currentCustomer =
                    getAuthenticatedCustomer();

            verifySameCustomer(
                    customer,
                    currentCustomer
            );

            validateSession(session);

            if (!challenge.sessionId().equals(
                    session.getId()
            )) {

                throw new AccessDeniedException(
                        "Customer session changed."
                );

            }

            // StatementEmailService will recheck
            // account ownership and verified email.

            return statementEmailService.sendStatementEmail(

                    challenge.accountId(),

                    challenge.startDate(),

                    challenge.endDate(),

                    pdfPassword

            );

        } finally {

            synchronized (securityLock) {

                state.busy = false;

            }

        }

    }

    /* ==========================================
       6. CANCEL OTP CHALLENGE
    ========================================== */

    public void cancelChallenge(

            String challengeId,

            HttpSession session

    ) {

        validateSession(session);

        validateChallengeId(challengeId);

        User customer = getAuthenticatedCustomer();

        synchronized (securityLock) {

            CustomerSecurityState state =
                    getCustomerState(customer.getId());

            requireChallenge(

                    state,

                    challengeId,

                    customer,

                    session

            );

            state.challenge = null;

            // Keep rate limits and failed attempts.
            // Cancellation must not reset security limits.

        }

    }

    /* ==========================================
       7. AUTHENTICATED CUSTOMER
    ========================================== */

    private User getAuthenticatedCustomer() {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null ||
                !authentication.isAuthenticated()) {

            throw new AccessDeniedException(
                    "Authentication required."
            );

        }

        String principal = authentication.getName();

        if (principal == null ||
                principal.isBlank() ||
                principal.length() > 254 ||
                !principal.contains("@")) {

            throw new AccessDeniedException(
                    "Invalid customer session."
            );

        }

        String email =
                principal.trim()
                        .toLowerCase(Locale.ROOT);

        List<User> customers =
                userRepository.findByEmailIgnoreCase(email);

        if (customers.size() != 1) {

            throw new AccessDeniedException(
                    "Customer account unavailable."
            );

        }

        User customer = customers.get(0);

        if (!customer.canLogin() ||
                !customer.isEmailVerified() ||
                customer.getRole() == null) {

            throw new AccessDeniedException(
                    "Verified customer account required."
            );

        }

        String role = customer.getRole().name();

        if (!"USER".equals(role) &&
                !"ADMIN".equals(role)) {

            throw new AccessDeniedException(
                    "Invalid customer role."
            );

        }

        boolean validAuthority =
                authentication.getAuthorities().size() == 1 &&

                authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->

                                ("ROLE_" + role).equals(
                                        authority.getAuthority()
                                )

                        );

        if (!validAuthority) {

            throw new AccessDeniedException(
                    "Customer authorization failed."
            );

        }

        return customer;

    }

    /* ==========================================
       8. CUSTOMER IDENTITY RECHECK
    ========================================== */

    private void verifySameCustomer(

            User original,

            User current

    ) {

        if (!original.getId().equals(current.getId()) ||

                !original.getEmail().equalsIgnoreCase(
                        current.getEmail()
                ) ||

                original.getRole() != current.getRole()) {

            throw new AccessDeniedException(
                    "Customer identity changed."
            );

        }

    }

    /* ==========================================
       9. SESSION VALIDATION
    ========================================== */

    private void validateSession(HttpSession session) {

        if (session == null) {

            throw new AccessDeniedException(
                    "Authenticated session required."
            );

        }

        try {

            if (session.getId() == null ||
                    session.getId().isBlank()) {

                throw new AccessDeniedException(
                        "Invalid customer session."
                );

            }

            // Throws IllegalStateException if
            // the servlet session was invalidated.

            session.getCreationTime();

        } catch (IllegalStateException exception) {

            throw new AccessDeniedException(
                    "Customer session expired."
            );

        }

    }

    /* ==========================================
       10. STATEMENT REQUEST VALIDATION
    ========================================== */

    private void validateStatementRequest(

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate

    ) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid bank account."
            );

        }

        if (startDate == null ||
                endDate == null ||
                !startDate.isBefore(endDate)) {

            throw new IllegalArgumentException(
                    "Invalid statement period."
            );

        }

        if (startDate.getYear() < 1000 ||
                startDate.getYear() > 9999 ||
                endDate.getYear() < 1000 ||
                endDate.getYear() > 9999) {

            throw new IllegalArgumentException(
                    "Invalid statement date."
            );

        }

        LocalDateTime now = LocalDateTime.now();

        LocalDateTime tomorrow =
                now.toLocalDate()
                        .plusDays(1)
                        .atStartOfDay();

        if (startDate.isAfter(now) ||
                endDate.isAfter(tomorrow)) {

            throw new IllegalArgumentException(
                    "Invalid future statement date."
            );

        }

        if (endDate.isAfter(startDate.plusDays(366))) {

            throw new IllegalArgumentException(
                    "Statement period cannot exceed 366 days."
            );

        }

    }

    /* ==========================================
       11. CHALLENGE ID VALIDATION
    ========================================== */

    private void validateChallengeId(String challengeId) {

        if (challengeId == null ||

                !challengeId.matches(

                        "^[a-fA-F0-9]{8}-" +
                        "[a-fA-F0-9]{4}-" +
                        "[a-fA-F0-9]{4}-" +
                        "[a-fA-F0-9]{4}-" +
                        "[a-fA-F0-9]{12}$"

                )) {

            throw new IllegalArgumentException(
                    "Invalid OTP challenge."
            );

        }

    }

    /* ==========================================
       12. OTP FORMAT VALIDATION
    ========================================== */

    private void validateOtp(String otp) {

        if (otp == null ||
                !otp.matches("[0-9]{6}")) {

            throw new IllegalArgumentException(
                    "Enter a valid 6-digit OTP."
            );

        }

    }

    /* ==========================================
       13. PDF PASSWORD VALIDATION
    ========================================== */

    private void validatePdfPassword(String password) {

        if (password == null ||
                password.length() < 12 ||
                password.length() > 64) {

            throw new IllegalArgumentException(
                    "PDF password must contain 12 to 64 characters."
            );

        }

        if (!password.matches("[\\x21-\\x7E]+")) {

            throw new IllegalArgumentException(
                    "PDF password contains unsupported characters."
            );

        }

        if (!password.matches(".*[A-Z].*") ||

                !password.matches(".*[a-z].*") ||

                !password.matches(".*[0-9].*") ||

                !password.matches(".*[^A-Za-z0-9].*")) {

            throw new IllegalArgumentException(
                    "PDF password must contain uppercase, " +
                    "lowercase, number and special characters."
            );

        }

    }

    /* ==========================================
       14. CUSTOMER SECURITY STATE
    ========================================== */

    private CustomerSecurityState getCustomerState(
            Long customerId
    ) {

        Instant now = Instant.now();

        cleanupExpiredStates(now);

        CustomerSecurityState state =
                customerStates.get(customerId);

        if (state == null) {

            if (customerStates.size() >=
                    MAX_CUSTOMER_STATES) {

                throw new StatementSecurityException(

                        "SECURITY_SERVICE_BUSY",

                        "Security service is temporarily busy."

                );

            }

            state = new CustomerSecurityState(now);

            customerStates.put(customerId, state);

        }

        if (!state.busy &&

                !now.isBefore(

                        state.windowStartedAt.plusSeconds(
                                RATE_LIMIT_WINDOW_SECONDS
                        )

                )) {

            state.windowStartedAt = now;

            state.sendCount = 0;

            state.failedAttempts = 0;

        }

        return state;

    }

    /* ==========================================
       15. RATE LIMIT VERIFICATION
    ========================================== */

    private void checkSendAllowed(

            CustomerSecurityState state,

            Instant now

    ) {

        if (state.busy) {

            throw new StatementSecurityException(

                    "REQUEST_IN_PROGRESS",

                    "A statement request is already in progress."

            );

        }

        if (state.failedAttempts >=
                MAX_VERIFICATION_ATTEMPTS) {

            throw new StatementSecurityException(

                    "ATTEMPT_LIMIT_REACHED",

                    "Too many verification attempts. Try again later."

            );

        }

        if (state.sendCount >= MAX_OTP_SENDS) {

            throw new StatementSecurityException(

                    "OTP_SEND_LIMIT_REACHED",

                    "Maximum OTP requests reached. Try again later."

            );

        }

        if (state.lastSendAt != null) {

            Instant nextAllowed =
                    state.lastSendAt.plusSeconds(
                            RESEND_COOLDOWN_SECONDS
                    );

            if (now.isBefore(nextAllowed)) {

                throw new StatementSecurityException(

                        "OTP_COOLDOWN",

                        "Please wait " +

                                remainingSeconds(nextAllowed) +

                                " seconds before requesting another OTP."

                );

            }

        }

    }

    /* ==========================================
       16. VERIFY CHALLENGE OWNERSHIP
    ========================================== */

    private OtpChallenge requireChallenge(

            CustomerSecurityState state,

            String challengeId,

            User customer,

            HttpSession session

    ) {

        if (state.busy) {

            throw new StatementSecurityException(

                    "REQUEST_IN_PROGRESS",

                    "A statement request is already in progress."

            );

        }

        OtpChallenge challenge = state.challenge;

        if (challenge == null ||

                !challenge.challengeId().equals(challengeId) ||

                !challenge.customerId().equals(
                        customer.getId()
                ) ||

                !challenge.sessionId().equals(
                        session.getId()
                ) ||

                !challenge.customerEmail().equalsIgnoreCase(
                        customer.getEmail()
                )) {

            throw new StatementSecurityException(

                    "INVALID_CHALLENGE",

                    "Statement verification request is unavailable."

            );

        }

        return challenge;

    }

    /* ==========================================
       17. HMAC-SHA256 OTP HASHING
    ========================================== */

    private byte[] hashOtp(

            String challengeId,

            Long customerId,

            String sessionId,

            String customerEmail,

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate,

            String otp

    ) {

        try {

            Mac mac = Mac.getInstance(HMAC_ALGORITHM);

            SecretKeySpec key = new SecretKeySpec(

                    hmacSecret,

                    HMAC_ALGORITHM

            );

            mac.init(key);

            updateMac(mac, "NEXA_STATEMENT_EMAIL_V1");

            updateMac(mac, challengeId);

            updateMac(mac, customerId.toString());

            updateMac(mac, sessionId);

            updateMac(
                    mac,
                    customerEmail.toLowerCase(Locale.ROOT)
            );

            updateMac(mac, accountId.toString());

            updateMac(mac, startDate.toString());

            updateMac(mac, endDate.toString());

            updateMac(mac, otp);

            return mac.doFinal();

        } catch (GeneralSecurityException exception) {

            throw new IllegalStateException(
                    "Statement security verification unavailable."
            );

        }

    }

    private void updateMac(Mac mac, String value) {

        byte[] bytes =
                value.getBytes(StandardCharsets.UTF_8);

        int length = bytes.length;

        mac.update((byte) (length >>> 24));

        mac.update((byte) (length >>> 16));

        mac.update((byte) (length >>> 8));

        mac.update((byte) length);

        mac.update(bytes);

    }

    /* ==========================================
       18. EXPIRED STATE CLEANUP
    ========================================== */

    private void cleanupExpiredStates(Instant now) {

        Iterator<Map.Entry<Long, CustomerSecurityState>>
                iterator = customerStates.entrySet().iterator();

        while (iterator.hasNext()) {

            CustomerSecurityState state =
                    iterator.next().getValue();

            if (state.busy) {

                continue;

            }

            boolean windowExpired =

                    !now.isBefore(

                            state.windowStartedAt.plusSeconds(
                                    RATE_LIMIT_WINDOW_SECONDS
                            )

                    );

            boolean challengeExpired =

                    state.challenge == null ||

                    !now.isBefore(
                            state.challenge.expiresAt()
                    );

            boolean cooldownExpired =

                    state.lastSendAt == null ||

                    !now.isBefore(

                            state.lastSendAt.plusSeconds(
                                    RESEND_COOLDOWN_SECONDS
                            )

                    );

            if (windowExpired &&
                    challengeExpired &&
                    cooldownExpired) {

                iterator.remove();

            }

        }

    }

    /* ==========================================
       19. REMAINING TIME CALCULATION
    ========================================== */

    private long remainingSeconds(Instant expiry) {

        long milliseconds =
                expiry.toEpochMilli() -
                        Instant.now().toEpochMilli();

        return Math.max(
                0,
                (milliseconds + 999) / 1000
        );

    }

    /* ==========================================
       20. EMAIL MASKING
    ========================================== */

    private String maskEmail(String email) {

        int separator = email.indexOf('@');

        if (separator <= 0) {

            return "****";

        }

        return email.substring(0, 1) +

                "****" +

                email.substring(separator);

    }

    /* ==========================================
       21. INTERNAL CUSTOMER SECURITY STATE
    ========================================== */

    private static final class CustomerSecurityState {

        private Instant windowStartedAt;

        private Instant lastSendAt;

        private int sendCount;

        private int failedAttempts;

        private boolean busy;

        private OtpChallenge challenge;

        private CustomerSecurityState(Instant now) {

            this.windowStartedAt = now;

        }

    }

    /* ==========================================
       22. INTERNAL OTP CHALLENGE
    ========================================== */

    private record OtpChallenge(

            String challengeId,

            Long customerId,

            String sessionId,

            String customerEmail,

            Long accountId,

            LocalDateTime startDate,

            LocalDateTime endDate,

            byte[] otpHash,

            Instant expiresAt

    ) {}

    /* ==========================================
       23. OTP CHALLENGE RESPONSE
    ========================================== */

    public record OtpChallengeResponse(

            boolean success,

            String message,

            String challengeId,

            String maskedEmail,

            long expiresInSeconds,

            long resendAfterSeconds

    ) {}

    /* ==========================================
       24. CUSTOM SECURITY EXCEPTION
    ========================================== */

    public static final class StatementSecurityException
            extends RuntimeException {

        private final String errorCode;

        public StatementSecurityException(

                String errorCode,

                String message

        ) {

            super(message);

            this.errorCode = errorCode;

        }

        public String getErrorCode() {

            return errorCode;

        }

    }

}
