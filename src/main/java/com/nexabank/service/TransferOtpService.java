package com.nexabank.service;

import com.nexabank.model.User;
import com.nexabank.repository.UserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import org.springframework.stereotype.Service;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import java.security.SecureRandom;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;

import java.math.BigDecimal;
import java.math.RoundingMode;

import java.time.Instant;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

@Service
public class TransferOtpService {

    // ==========================================
    // 1. SECURITY CONFIGURATION
    // ==========================================

    private static final long OTP_VALIDITY_SECONDS = 300;

    private static final long RESEND_COOLDOWN_SECONDS = 60;

    private static final long RATE_LIMIT_WINDOW_SECONDS = 900;

    private static final int MAX_SENDS = 3;

    private static final int MAX_FAILED_ATTEMPTS = 5;

    private static final int MAX_TRACKED_CUSTOMERS = 10000;

    private static final BigDecimal MAX_AMOUNT =
            new BigDecimal("1000000.00");

    private static final String BANK_IFSC =
            "NEXA0000001";

    private static final String HMAC_ALGORITHM =
            "HmacSHA256";

    // ==========================================
    // 2. SERVICE DEPENDENCIES
    // ==========================================

    private final UserRepository userRepository;

    private final ReceiverVerificationService
            receiverVerificationService;

    private final TransferOtpEmailService
            transferOtpEmailService;

    private final MoneyTransferService
            moneyTransferService;

    // ==========================================
    // 3. SECURE IN-MEMORY STORAGE
    // ==========================================

    private final Object securityLock = new Object();

    private final Map<Long, OtpChallenge> challenges =
            new HashMap<>();

    private final Map<Long, RateLimitState> rateLimits =
            new HashMap<>();

    private final byte[] hmacSecret = new byte[32];

    // ==========================================
    // 4. CONSTRUCTOR
    // ==========================================

    public TransferOtpService(
            UserRepository userRepository,
            ReceiverVerificationService
                    receiverVerificationService,
            TransferOtpEmailService
                    transferOtpEmailService,
            MoneyTransferService moneyTransferService
    ) {

        this.userRepository = userRepository;

        this.receiverVerificationService =
                receiverVerificationService;

        this.transferOtpEmailService =
                transferOtpEmailService;

        this.moneyTransferService =
                moneyTransferService;

        new SecureRandom().nextBytes(hmacSecret);
    }

    // ==========================================
    // 5. REQUEST OWN ACCOUNT TRANSFER OTP
    // ==========================================

    public OtpResponse requestOwnAccountOtp(
            HttpServletRequest request,
            Long senderAccountId,
            Long receiverAccountId,
            BigDecimal amount,
            String idempotencyKey,
            String description
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        validateAccountId(senderAccountId);

        validateAccountId(receiverAccountId);

        if (senderAccountId.equals(receiverAccountId)) {

            throw new IllegalArgumentException(
                    "Sender and receiver must be different."
            );
        }

        TransferIntent intent =
                new TransferIntent(
                        senderAccountId,
                        receiverAccountId,
                        null,
                        null,
                        validateAmount(amount),
                        normalizeIdempotencyKey(
                                idempotencyKey
                        ),
                        normalizeDescription(description),
                        "OWN_ACCOUNT"
                );

        return createChallenge(
                customer,
                intent,
                null
        );
    }

    // ==========================================
    // 6. REQUEST OTHER CUSTOMER TRANSFER OTP
    // ==========================================

    public OtpResponse requestCustomerTransferOtp(
            HttpServletRequest request,
            Long senderAccountId,
            String receiverAccountNumber,
            String ifscCode,
            BigDecimal amount,
            String idempotencyKey,
            String description
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        validateAccountId(senderAccountId);

        TransferIntent intent =
                new TransferIntent(
                        senderAccountId,
                        null,
                        normalizeAccountNumber(
                                receiverAccountNumber
                        ),
                        normalizeIfsc(ifscCode),
                        validateAmount(amount),
                        normalizeIdempotencyKey(
                                idempotencyKey
                        ),
                        normalizeDescription(description),
                        "OTHER_CUSTOMER"
                );

        return createChallenge(
                customer,
                intent,
                null
        );
    }

    // ==========================================
    // 7. CREATE SECURE OTP CHALLENGE
    // ==========================================

    private OtpResponse createChallenge(
            CustomerContext customer,
            TransferIntent intent,
            String previousChallengeId
    ) {

        TransferPreview preview =
                verifyTransferIntent(intent);

        String otp =
                transferOtpEmailService.generateOtp();

        String challengeId =
                UUID.randomUUID().toString();

        OtpChallenge challenge;

        synchronized (securityLock) {

            long now = currentTime();

            cleanupExpiredEntries(now);

            RateLimitState rate =
                    getRateLimit(customer.customerId());

            validateRateLimit(rate, now);

            OtpChallenge previous =
                    challenges.get(customer.customerId());

            if (previousChallengeId != null) {

                previous = requireChallenge(
                        customer,
                        previousChallengeId
                );

                if (!previous.intent.equals(intent)) {

                    throw new SecurityException(
                            "Transfer details have changed."
                    );
                }
            }

            if (previous != null && previous.delivering) {

                throw new OtpException(
                        "OTP_DELIVERY_PENDING",
                        "OTP delivery is already in progress."
                );
            }

            if (!rate.sendTimes.isEmpty()
                    && now - rate.sendTimes.peekLast()
                    < RESEND_COOLDOWN_SECONDS) {

                throw new OtpException(
                        "OTP_COOLDOWN",
                        "Please wait before requesting another OTP."
                );
            }

            rate.sendTimes.addLast(now);

            challenge = new OtpChallenge(
                    challengeId,
                    customer.customerId(),
                    customer.email(),
                    customer.sessionId(),
                    intent,
                    now,
                    now + OTP_VALIDITY_SECONDS
            );

            challenge.otpHash =
                    calculateOtpHash(challenge, otp);

            challenge.delivering = true;

            // A new challenge invalidates the old OTP.

            challenges.put(
                    customer.customerId(),
                    challenge
            );
        }

        // ======================================
        // SEND EMAIL OUTSIDE THE SECURITY LOCK
        // ======================================

        try {

            transferOtpEmailService.sendTransferOtp(
                    customer.email(),
                    customer.customerName(),
                    preview.senderMaskedAccount(),
                    preview.receiverMaskedAccount(),
                    intent.amount(),
                    intent.transferType(),
                    otp
            );

        } catch (RuntimeException exception) {

            synchronized (securityLock) {

                challenges.remove(
                        customer.customerId(),
                        challenge
                );
            }

            throw new OtpException(
                    "OTP_DELIVERY_FAILED",
                    "Unable to send transfer OTP."
            );
        }

        // ======================================
        // ACTIVATE DELIVERED CHALLENGE
        // ======================================

        synchronized (securityLock) {

            long now = currentTime();

            if (challenges.get(customer.customerId())
                    != challenge
                    || now >= challenge.expiresAt) {

                challenges.remove(
                        customer.customerId(),
                        challenge
                );

                throw new OtpException(
                        "OTP_EXPIRED",
                        "OTP challenge is no longer available."
                );
            }

            challenge.delivering = false;

            return buildOtpResponse(
                    customer,
                    challenge,
                    now
            );
        }
    }

    // ==========================================
    // 8. RESEND TRANSFER OTP
    // ==========================================

    public OtpResponse resendOtp(
            HttpServletRequest request,
            String challengeId
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        TransferIntent intent;

        synchronized (securityLock) {

            OtpChallenge challenge =
                    requireChallenge(
                            customer,
                            challengeId
                    );

            if (challenge.delivering) {

                throw new OtpException(
                        "OTP_DELIVERY_PENDING",
                        "OTP delivery is already in progress."
                );
            }

            intent = challenge.intent;
        }

        return createChallenge(
                customer,
                intent,
                challengeId
        );
    }

    // ==========================================
    // 9. VERIFY OTP AND EXECUTE TRANSFER
    // ==========================================

    public MoneyTransferService.TransferResponse
            verifyOtpAndTransfer(
                    HttpServletRequest request,
                    String challengeId,
                    String otp
            ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        TransferIntent authorizedIntent;

        synchronized (securityLock) {

            long now = currentTime();

            cleanupExpiredEntries(now);

            OtpChallenge challenge =
                    requireChallenge(
                            customer,
                            challengeId
                    );

            if (challenge.delivering) {

                throw new OtpException(
                        "OTP_DELIVERY_PENDING",
                        "OTP delivery is not yet complete."
                );
            }

            RateLimitState rate =
                    getRateLimit(customer.customerId());

            removeOldEntries(
                    rate.failedAttempts,
                    now
            );

            if (rate.failedAttempts.size()
                    >= MAX_FAILED_ATTEMPTS) {

                challenges.remove(
                        customer.customerId()
                );

                throw new OtpException(
                        "OTP_ATTEMPTS_EXCEEDED",
                        "Too many failed OTP attempts."
                );
            }

            boolean validOtp =
                    otp != null
                    && otp.matches("[0-9]{6}")
                    && MessageDigest.isEqual(
                            challenge.otpHash,
                            calculateOtpHash(
                                    challenge,
                                    otp
                            )
                    );

            if (!validOtp) {

                rate.failedAttempts.addLast(now);

                int remaining =
                        MAX_FAILED_ATTEMPTS
                        - rate.failedAttempts.size();

                if (remaining <= 0) {

                    challenges.remove(
                            customer.customerId()
                    );

                    throw new OtpException(
                            "OTP_ATTEMPTS_EXCEEDED",
                            "Too many failed OTP attempts."
                    );
                }

                throw new OtpException(
                        "INVALID_OTP",
                        "Incorrect OTP. Attempts remaining: "
                                + remaining
                );
            }

            // ==================================
            // CONSUME OTP BEFORE EXECUTION
            // ==================================

            authorizedIntent = challenge.intent;

            challenges.remove(
                    customer.customerId()
            );
        }

        // ======================================
        // REVALIDATE AUTHENTICATED SESSION
        // ======================================

        CustomerContext currentCustomer =
                getAuthenticatedCustomer(request);

        if (!Objects.equals(
                    customer.customerId(),
                    currentCustomer.customerId()
                )
                || !Objects.equals(
                    customer.sessionId(),
                    currentCustomer.sessionId()
                )
                || !Objects.equals(
                    customer.email(),
                    currentCustomer.email()
                )) {

            throw new SecurityException(
                    "Authentication session has changed."
            );
        }

        // ======================================
        // EXECUTE ATOMIC TRANSFER
        //
        // Only server-stored, OTP-authorized
        // transfer details are used here.
        // ======================================

        if ("OWN_ACCOUNT".equals(
                authorizedIntent.transferType()
        )) {

            return moneyTransferService
                    .transferToOwnAccount(
                            authorizedIntent.senderAccountId(),
                            authorizedIntent.receiverAccountId(),
                            authorizedIntent.amount(),
                            authorizedIntent.idempotencyKey(),
                            authorizedIntent.description()
                    );
        }

        return moneyTransferService
                .transferToCustomer(
                        authorizedIntent.senderAccountId(),
                        authorizedIntent.receiverAccountNumber(),
                        authorizedIntent.ifscCode(),
                        authorizedIntent.amount(),
                        authorizedIntent.idempotencyKey(),
                        authorizedIntent.description()
                );
    }

    // ==========================================
    // 10. CANCEL OTP CHALLENGE
    // ==========================================

    public CancelResponse cancelOtp(
            HttpServletRequest request,
            String challengeId
    ) {

        CustomerContext customer =
                getAuthenticatedCustomer(request);

        synchronized (securityLock) {

            requireChallenge(
                    customer,
                    challengeId
            );

            challenges.remove(
                    customer.customerId()
            );
        }

        return new CancelResponse(
                true,
                "Transfer OTP challenge cancelled."
        );
    }

    // ==========================================
    // 11. VERIFY TRANSFER DETAILS
    // ==========================================

    private TransferPreview verifyTransferIntent(
            TransferIntent intent
    ) {

        ReceiverVerificationService.TransferAccountResponse
                sender =
                receiverVerificationService
                        .getAvailableSenderAccounts()
                        .stream()
                        .filter(account ->
                                Objects.equals(
                                        account.accountId(),
                                        intent.senderAccountId()
                                )
                        )
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Sender account unavailable."
                                )
                        );

        if (!sender.transactionsAllowed()
                || sender.balance() == null
                || sender.balance().compareTo(
                        intent.amount()
                ) < 0) {

            throw new IllegalStateException(
                    "Insufficient balance or account unavailable."
            );
        }

        ReceiverVerificationService.ReceiverVerificationResponse
                receiver;

        if ("OWN_ACCOUNT".equals(
                intent.transferType()
        )) {

            receiver =
                    receiverVerificationService
                            .verifyOwnAccount(
                                    intent.senderAccountId(),
                                    intent.receiverAccountId()
                            );

        } else {

            receiver =
                    receiverVerificationService
                            .verifyReceiver(
                                    intent.senderAccountId(),
                                    intent.receiverAccountNumber(),
                                    intent.ifscCode()
                            );
        }

        if (!receiver.verified()
                || !Objects.equals(
                        receiver.transferType(),
                        intent.transferType()
                )
                || !"INR".equals(receiver.currency())) {

            throw new IllegalArgumentException(
                    "Receiver account unavailable."
            );
        }

        return new TransferPreview(
                sender.maskedAccountNumber(),
                receiver.maskedAccountNumber()
        );
    }

    // ==========================================
    // 12. AUTHENTICATED CUSTOMER CONTEXT
    // ==========================================

    private CustomerContext getAuthenticatedCustomer(
            HttpServletRequest request
    ) {

        Authentication authentication =
                SecurityContextHolder
                        .getContext()
                        .getAuthentication();

        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof
                        AnonymousAuthenticationToken
                || authentication.getName() == null
                || authentication.getName().isBlank()) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        HttpSession session =
                request.getSession(false);

        if (session == null) {

            throw new SecurityException(
                    "Authentication session expired."
            );
        }

        String email =
                authentication.getName()
                        .trim()
                        .toLowerCase(Locale.ROOT);

        List<User> users =
                userRepository.findByEmailIgnoreCase(
                        email
                );

        if (users.size() != 1) {

            throw new SecurityException(
                    "Authentication required."
            );
        }

        User customer = users.get(0);

        if (customer.getId() == null
                || customer.getId() <= 0
                || !customer.canLogin()
                || customer.getRole() == null
                || customer.getEmail() == null) {

            throw new SecurityException(
                    "Customer account unavailable."
            );
        }

        String role =
                customer.getRole().name();

        if (!"USER".equals(role)
                && !"ADMIN".equals(role)) {

            throw new SecurityException(
                    "Access denied."
            );
        }

        String expectedRole =
                "ROLE_" + role;

        boolean authorized =
                authentication.getAuthorities().size() == 1

                && authentication.getAuthorities()
                        .stream()
                        .anyMatch(authority ->
                                expectedRole.equals(
                                        authority.getAuthority()
                                )
                        );

        if (!authorized) {

            throw new SecurityException(
                    "Access denied."
            );
        }

        return new CustomerContext(
                customer.getId(),
                customer.getFullName(),
                customer.getEmail()
                        .trim()
                        .toLowerCase(Locale.ROOT),
                session.getId()
        );
    }

    // ==========================================
    // 13. VALIDATE OTP CHALLENGE
    // ==========================================

    private OtpChallenge requireChallenge(
            CustomerContext customer,
            String challengeId
    ) {

        if (challengeId == null
                || !challengeId.matches(
                        "[0-9a-f]{8}-"
                        + "[0-9a-f]{4}-"
                        + "[0-9a-f]{4}-"
                        + "[0-9a-f]{4}-"
                        + "[0-9a-f]{12}"
                )) {

            throw new OtpException(
                    "INVALID_CHALLENGE",
                    "Invalid OTP challenge."
            );
        }

        OtpChallenge challenge =
                challenges.get(customer.customerId());

        if (challenge == null
                || !challenge.challengeId.equals(
                        challengeId
                )
                || !Objects.equals(
                        challenge.customerId,
                        customer.customerId()
                )
                || !challenge.email.equals(
                        customer.email()
                )
                || !challenge.sessionId.equals(
                        customer.sessionId()
                )) {

            throw new OtpException(
                    "INVALID_CHALLENGE",
                    "OTP challenge unavailable."
            );
        }

        if (currentTime() >= challenge.expiresAt) {

            challenges.remove(
                    customer.customerId()
            );

            throw new OtpException(
                    "OTP_EXPIRED",
                    "OTP expired. Request a new OTP."
            );
        }

        return challenge;
    }

    // ==========================================
    // 14. HMAC-SHA256 OTP PROTECTION
    // ==========================================

    private byte[] calculateOtpHash(
            OtpChallenge challenge,
            String otp
    ) {

        try {

            Mac mac =
                    Mac.getInstance(HMAC_ALGORITHM);

            mac.init(
                    new SecretKeySpec(
                            hmacSecret,
                            HMAC_ALGORITHM
                    )
            );

            TransferIntent intent =
                    challenge.intent;

            updateMac(mac, "NEXA_TRANSFER_OTP_V1");

            updateMac(mac, challenge.challengeId);

            updateMac(
                    mac,
                    challenge.customerId.toString()
            );

            updateMac(mac, challenge.email);

            updateMac(mac, challenge.sessionId);

            updateMac(
                    mac,
                    intent.senderAccountId().toString()
            );

            updateMac(
                    mac,
                    Objects.toString(
                            intent.receiverAccountId(),
                            ""
                    )
            );

            updateMac(
                    mac,
                    Objects.toString(
                            intent.receiverAccountNumber(),
                            ""
                    )
            );

            updateMac(
                    mac,
                    Objects.toString(
                            intent.ifscCode(),
                            ""
                    )
            );

            updateMac(
                    mac,
                    intent.amount().toPlainString()
            );

            updateMac(mac, intent.idempotencyKey());

            updateMac(
                    mac,
                    Objects.toString(
                            intent.description(),
                            ""
                    )
            );

            updateMac(mac, intent.transferType());

            updateMac(
                    mac,
                    Long.toString(challenge.expiresAt)
            );

            updateMac(mac, otp);

            return mac.doFinal();

        } catch (Exception exception) {

            throw new IllegalStateException(
                    "OTP security service unavailable."
            );
        }
    }

    // ==========================================
    // 15. UNAMBIGUOUS HMAC FIELD ENCODING
    // ==========================================

    private void updateMac(
            Mac mac,
            String value
    ) {

        byte[] bytes =
                value.getBytes(
                        StandardCharsets.UTF_8
                );

        int length = bytes.length;

        mac.update((byte) (length >>> 24));

        mac.update((byte) (length >>> 16));

        mac.update((byte) (length >>> 8));

        mac.update((byte) length);

        mac.update(bytes);
    }

    // ==========================================
    // 16. RATE LIMIT MANAGEMENT
    // ==========================================

    private RateLimitState getRateLimit(
            Long customerId
    ) {

        RateLimitState existing =
                rateLimits.get(customerId);

        if (existing != null) {
            return existing;
        }

        if (rateLimits.size()
                >= MAX_TRACKED_CUSTOMERS) {

            throw new OtpException(
                    "OTP_SERVICE_BUSY",
                    "OTP service is temporarily busy."
            );
        }

        RateLimitState rate =
                new RateLimitState();

        rateLimits.put(customerId, rate);

        return rate;
    }

    private void validateRateLimit(
            RateLimitState rate,
            long now
    ) {

        removeOldEntries(rate.sendTimes, now);

        removeOldEntries(
                rate.failedAttempts,
                now
        );

        if (rate.sendTimes.size() >= MAX_SENDS) {

            throw new OtpException(
                    "OTP_SEND_LIMIT",
                    "OTP request limit exceeded. Try again later."
            );
        }

        if (rate.failedAttempts.size()
                >= MAX_FAILED_ATTEMPTS) {

            throw new OtpException(
                    "OTP_ATTEMPTS_EXCEEDED",
                    "Too many failed attempts. Try again later."
            );
        }
    }

    private void removeOldEntries(
            Deque<Long> timestamps,
            long now
    ) {

        while (!timestamps.isEmpty()
                && now - timestamps.peekFirst()
                >= RATE_LIMIT_WINDOW_SECONDS) {

            timestamps.removeFirst();
        }
    }

    // ==========================================
    // 17. EXPIRED CHALLENGE CLEANUP
    // ==========================================

    private void cleanupExpiredEntries(
            long now
    ) {

        challenges.entrySet().removeIf(
                entry ->
                        now >= entry.getValue().expiresAt
        );

        rateLimits.entrySet().removeIf(entry -> {

            RateLimitState rate =
                    entry.getValue();

            removeOldEntries(
                    rate.sendTimes,
                    now
            );

            removeOldEntries(
                    rate.failedAttempts,
                    now
            );

            return rate.sendTimes.isEmpty()
                    && rate.failedAttempts.isEmpty()
                    && !challenges.containsKey(
                            entry.getKey()
                    );
        });
    }

    // ==========================================
    // 18. ACCOUNT ID VALIDATION
    // ==========================================

    private void validateAccountId(
            Long accountId
    ) {

        if (accountId == null || accountId <= 0) {

            throw new IllegalArgumentException(
                    "Invalid account ID."
            );
        }
    }

    // ==========================================
    // 19. TRANSFER AMOUNT VALIDATION
    // ==========================================

    private BigDecimal validateAmount(
            BigDecimal amount
    ) {

        if (amount == null
                || amount.signum() <= 0
                || amount.scale() > 2
                || amount.compareTo(MAX_AMOUNT) > 0) {

            throw new IllegalArgumentException(
                    "Invalid transfer amount."
            );
        }

        return amount.setScale(
                2,
                RoundingMode.UNNECESSARY
        );
    }

    // ==========================================
    // 20. ACCOUNT NUMBER VALIDATION
    // ==========================================

    private String normalizeAccountNumber(
            String accountNumber
    ) {

        if (accountNumber == null
                || !accountNumber.trim()
                        .matches("[0-9]{12}")) {

            throw new IllegalArgumentException(
                    "Account number must contain 12 digits."
            );
        }

        return accountNumber.trim();
    }

    // ==========================================
    // 21. IFSC VALIDATION
    // ==========================================

    private String normalizeIfsc(
            String ifscCode
    ) {

        if (ifscCode == null) {

            throw new IllegalArgumentException(
                    "IFSC code is required."
            );
        }

        String normalized =
                ifscCode.trim()
                        .toUpperCase(Locale.ROOT);

        if (!BANK_IFSC.equals(normalized)) {

            throw new IllegalArgumentException(
                    "Only NEXA BANK transfers are supported."
            );
        }

        return normalized;
    }

    // ==========================================
    // 22. IDEMPOTENCY KEY VALIDATION
    // ==========================================

    private String normalizeIdempotencyKey(
            String key
    ) {

        if (key == null) {

            throw new IllegalArgumentException(
                    "Idempotency key is required."
            );
        }

        String normalized =
                key.trim()
                        .toLowerCase(Locale.ROOT);

        if (!normalized.matches(
                "[0-9a-f]{8}-"
                + "[0-9a-f]{4}-"
                + "[0-9a-f]{4}-"
                + "[0-9a-f]{4}-"
                + "[0-9a-f]{12}"
        )) {

            throw new IllegalArgumentException(
                    "Invalid idempotency key."
            );
        }

        return normalized;
    }

    // ==========================================
    // 23. DESCRIPTION VALIDATION
    // ==========================================

    private String normalizeDescription(
            String description
    ) {

        if (description == null) {
            return null;
        }

        String normalized =
                description.trim();

        if (normalized.length() > 255
                || normalized.codePoints()
                        .anyMatch(
                                Character::isISOControl
                        )) {

            throw new IllegalArgumentException(
                    "Invalid transfer description."
            );
        }

        return normalized.isEmpty()
                ? null
                : normalized;
    }

    // ==========================================
    // 24. EMAIL MASKING
    // ==========================================

    private String maskEmail(String email) {

        int at = email.indexOf('@');

        if (at <= 0) {
            return "Registered email";
        }

        return email.substring(0, 1)
                + "***"
                + email.substring(at);
    }

    // ==========================================
    // 25. CURRENT SERVER TIME
    // ==========================================

    private long currentTime() {

        return Instant.now().getEpochSecond();
    }

    // ==========================================
    // 26. OTP RESPONSE BUILDER
    // ==========================================

    private OtpResponse buildOtpResponse(
            CustomerContext customer,
            OtpChallenge challenge,
            long now
    ) {

        long expiresIn =
                Math.max(
                        0,
                        challenge.expiresAt - now
                );

        long resendAfter =
                Math.max(
                        0,
                        challenge.createdAt
                        + RESEND_COOLDOWN_SECONDS
                        - now
                );

        return new OtpResponse(
                true,
                "Transfer verification OTP sent.",
                challenge.challengeId,
                maskEmail(customer.email()),
                expiresIn,
                resendAfter
        );
    }

    // ==========================================
    // 27. INTERNAL CUSTOMER CONTEXT
    // ==========================================

    private record CustomerContext(
            Long customerId,
            String customerName,
            String email,
            String sessionId
    ) {

        @Override
        public String toString() {
            return "CustomerContext[REDACTED]";
        }
    }

    // ==========================================
    // 28. IMMUTABLE TRANSFER INTENT
    // ==========================================

    private record TransferIntent(
            Long senderAccountId,
            Long receiverAccountId,
            String receiverAccountNumber,
            String ifscCode,
            BigDecimal amount,
            String idempotencyKey,
            String description,
            String transferType
    ) {

        @Override
        public String toString() {
            return "TransferIntent[REDACTED]";
        }
    }

    // ==========================================
    // 29. VERIFIED TRANSFER PREVIEW
    // ==========================================

    private record TransferPreview(
            String senderMaskedAccount,
            String receiverMaskedAccount
    ) {
    }

    // ==========================================
    // 30. OTP CHALLENGE STORAGE
    // ==========================================

    private static final class OtpChallenge {

        private final String challengeId;

        private final Long customerId;

        private final String email;

        private final String sessionId;

        private final TransferIntent intent;

        private final long createdAt;

        private final long expiresAt;

        private byte[] otpHash;

        private boolean delivering;

        private OtpChallenge(
                String challengeId,
                Long customerId,
                String email,
                String sessionId,
                TransferIntent intent,
                long createdAt,
                long expiresAt
        ) {

            this.challengeId = challengeId;

            this.customerId = customerId;

            this.email = email;

            this.sessionId = sessionId;

            this.intent = intent;

            this.createdAt = createdAt;

            this.expiresAt = expiresAt;
        }
    }

    // ==========================================
    // 31. CUSTOMER RATE LIMIT STATE
    // ==========================================

    private static final class RateLimitState {

        private final Deque<Long> sendTimes =
                new ArrayDeque<>();

        private final Deque<Long> failedAttempts =
                new ArrayDeque<>();
    }

    // ==========================================
    // 32. PUBLIC OTP RESPONSE
    // ==========================================

    public record OtpResponse(
            boolean success,
            String message,
            String challengeId,
            String maskedEmail,
            long expiresInSeconds,
            long resendAfterSeconds
    ) {
    }

    // ==========================================
    // 33. CANCEL RESPONSE
    // ==========================================

    public record CancelResponse(
            boolean success,
            String message
    ) {
    }

    // ==========================================
    // 34. CUSTOM OTP EXCEPTION
    // ==========================================

    public static class OtpException
            extends RuntimeException {

        private final String errorCode;

        public OtpException(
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

    // ==========================================
    // END OF TRANSFER OTP SECURITY SERVICE
    // NEXA BANK
    // ==========================================

}
