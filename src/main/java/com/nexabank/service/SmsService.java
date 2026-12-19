
package com.nexabank.service;

import com.twilio.Twilio;
import com.twilio.exception.ApiException;

import com.twilio.rest.verify.v2.service.Verification;
import com.twilio.rest.verify.v2.service.VerificationCheck;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.annotation.PostConstruct;

// ==========================================
// NEXA BANK - MOBILE SMS OTP SERVICE
// ==========================================

@Service
public class SmsService {

    private static final Logger logger =
            LoggerFactory.getLogger(SmsService.class);

    // ======================================
    // TWILIO CONFIGURATION
    // ======================================

    @Value("${twilio.account-sid}")
    private String accountSid;

    @Value("${twilio.auth-token}")
    private String authToken;

    @Value("${twilio.verify-service-sid}")
    private String verifyServiceSid;

    // ======================================
    // INITIALIZE TWILIO
    // ======================================

    @PostConstruct
    public void initializeTwilio() {

        if (accountSid == null || accountSid.isBlank()
                || authToken == null || authToken.isBlank()
                || verifyServiceSid == null
                || verifyServiceSid.isBlank()) {

            throw new IllegalStateException(
                    "Twilio configuration is missing."
            );

        }

        Twilio.init(accountSid, authToken);

        logger.info("NEXA BANK SMS service initialized.");

    }

    // ======================================
    // NORMALIZE MOBILE NUMBER
    // ======================================

    public String normalizeMobile(String mobile) {

        if (mobile == null || mobile.isBlank()) {

            throw new IllegalArgumentException(
                    "Mobile number is required."
            );

        }

        mobile = mobile.trim();

        // Convert Indian number to E.164 format

        if (mobile.matches("^[6-9][0-9]{9}$")) {

            mobile = "+91" + mobile;

        }

        if (!mobile.matches("^\\+91[6-9][0-9]{9}$")) {

            throw new IllegalArgumentException(
                    "Enter a valid Indian mobile number."
            );

        }

        return mobile;

    }

    // ======================================
    // VALIDATE MOBILE NUMBER FORMAT
    // ======================================

    public boolean isValidMobile(String mobile) {

        try {

            normalizeMobile(mobile);

            return true;

        } catch (IllegalArgumentException exception) {

            return false;

        }

    }

    // ======================================
    // SEND REAL SMS OTP
    // ======================================

    public boolean sendOtp(String mobile) {

        String validMobile = normalizeMobile(mobile);

        try {

            Verification verification =
                    Verification.creator(
                            verifyServiceSid,
                            validMobile,
                            "sms"
                    ).create();

            boolean accepted = "pending".equalsIgnoreCase(
                    verification.getStatus()
            );

            if (accepted) {

                logger.info(
                        "SMS verification requested for {}",
                        maskMobile(validMobile)
                );

            }

            return accepted;

        } catch (ApiException exception) {

            logger.warn(
                    "SMS request failed. Provider status: {}",
                    exception.getStatusCode()
            );

            throw new IllegalStateException(
                    "Unable to send SMS OTP. Please try again later."
            );

        }

    }

    // ======================================
    // RESEND SMS OTP
    // ======================================

    public boolean resendOtp(String mobile) {

        return sendOtp(mobile);

    }

    // ======================================
    // VALIDATE OTP FORMAT
    // ======================================

    public boolean isValidOtp(String otp) {

        return otp != null
                && otp.matches("^[0-9]{6}$");

    }

    // ======================================
    // VERIFY REAL SMS OTP
    // ======================================

    public boolean verifyOtp(String mobile, String otp) {

        String validMobile = normalizeMobile(mobile);

        if (!isValidOtp(otp)) {

            throw new IllegalArgumentException(
                    "Enter a valid 6-digit OTP."
            );

        }

        try {

            VerificationCheck verificationCheck =
                    VerificationCheck.creator(
                            verifyServiceSid
                    )
                    .setTo(validMobile)
                    .setCode(otp)
                    .create();

            boolean verified = "approved".equalsIgnoreCase(
                    verificationCheck.getStatus()
            );

            if (verified) {

                logger.info(
                        "Mobile verification approved for {}",
                        maskMobile(validMobile)
                );

            } else {

                logger.warn(
                        "Mobile verification unsuccessful."
                );

            }

            return verified;

        } catch (ApiException exception) {

            // Expired or unavailable verification

            if (Integer.valueOf(404)
                    .equals(exception.getStatusCode())) {

                return false;

            }

            logger.warn(
                    "OTP verification failed. Provider status: {}",
                    exception.getStatusCode()
            );

            throw new IllegalStateException(
                    "Unable to verify OTP. Please try again later."
            );

        }

    }

    // ======================================
    // MASK MOBILE NUMBER FOR PRIVACY
    // ======================================

    public String maskMobile(String mobile) {

        String validMobile = normalizeMobile(mobile);

        return "+91******"
                + validMobile.substring(
                        validMobile.length() - 4
                );

    }

}

// ==========================================
// END OF NEXA BANK SMS SERVICE
// ==========================================
