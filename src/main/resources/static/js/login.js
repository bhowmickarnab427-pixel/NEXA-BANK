
"use strict";

// ==========================================
// NEXA BANK - SECURE LOGIN SYSTEM
// ==========================================

document.addEventListener("DOMContentLoaded", () => {

    // ======================================
    // 1. APPLICATION CONFIGURATION
    // ======================================

    const CONFIG = Object.freeze({

        API_BASE: "/api/auth",

        OTP_LENGTH: 6,

        OTP_EXPIRY: 300,

        RESEND_COOLDOWN: 60,

        EMAIL_SESSION_EXPIRY: 900,

        REQUEST_TIMEOUT: 45000,

        DASHBOARD_URL: "/dashboard.html"

    });

    // ======================================
    // 2. AUTHENTICATION STATES
    // ======================================

    const STATES = Object.freeze({

        DETAILS: "DETAILS",

        OTP: "OTP",

        EMAIL: "EMAIL",

        AUTHENTICATED: "AUTHENTICATED"

    });

    // ======================================
    // 3. DOM ELEMENTS
    // ======================================

    const loginForm =
        document.getElementById("loginForm");

    const fullName =
        document.getElementById("fullName");

    const email =
        document.getElementById("email");

    const mobile =
        document.getElementById("mobile");

    const terms = loginForm?.querySelector(
        'input[type="checkbox"]'
    );

    const sendOtpBtn =
        document.getElementById("sendOtpBtn");

    const otpSection =
        document.getElementById("otpSection");

    const otpInputs = Array.from(

        document.querySelectorAll(".otp-input")

    );

    const verifyOtpBtn =
        document.getElementById("verifyOtpBtn");

    const resendOtpBtn =
        document.getElementById("resendOtpBtn");

    const timer =
        document.getElementById("timer");

    const message =
        document.getElementById("message");

    // ======================================
    // 4. CHECK REQUIRED HTML ELEMENTS
    // ======================================

    if (

        !loginForm ||
        !fullName ||
        !email ||
        !mobile ||
        !terms ||
        !sendOtpBtn ||
        !otpSection ||
        !verifyOtpBtn ||
        !resendOtpBtn ||
        !timer ||
        !message ||
        otpInputs.length !== CONFIG.OTP_LENGTH

    ) {

        console.error(
            "NEXA BANK login interface is incomplete."
        );

        return;

    }

    // ======================================
    // 5. APPLICATION STATE
    // ======================================

    let currentState = STATES.DETAILS;

    let busy = false;

    let challengeId = null;

    let registeredMobile = null;

    let otpDeadline = 0;

    let resendDeadline = 0;

    let emailDeadline = 0;

    let emailResendDeadline = 0;

    let countdownInterval = null;

    // ======================================
    // 6. CUSTOM API ERROR
    // ======================================

    class ApiError extends Error {

        constructor(
            message,
            status = 0,
            data = {}
        ) {

            super(message);

            this.name = "ApiError";

            this.status = status;

            this.data = data;

        }

    }

    // ======================================
    // 7. CREATE EMAIL VERIFICATION INTERFACE
    // ======================================

    const emailSection =
        document.createElement("section");

    emailSection.id =
        "emailVerificationSection";

    emailSection.className =
        "email-verification-section";

    emailSection.hidden = true;

    emailSection.innerHTML = `

        <div class="email-verification-icon">
            <i class="fa-solid fa-envelope-circle-check"
               aria-hidden="true"></i>
        </div>

        <h2>Verify Your Email</h2>

        <p id="emailVerificationDescription">
            Please check your registered email address.
        </p>

        <div class="email-security-info">

            <i class="fa-solid fa-shield-halved"
               aria-hidden="true"></i>

            <span>
                Your mobile number has been verified.
                Complete email verification to continue.
            </span>

        </div>

        <button
            type="button"
            id="completeLoginBtn"
            class="primary-button">

            <i class="fa-solid fa-circle-check"
               aria-hidden="true"></i>

            I Have Verified My Email

        </button>

        <button
            type="button"
            id="resendEmailBtn"
            class="secondary-button">

            <i class="fa-solid fa-paper-plane"
               aria-hidden="true"></i>

            Resend Verification Email

        </button>

        <p id="emailTimer"
           role="status"
           aria-live="polite"></p>

        <button
            type="button"
            id="restartLoginBtn"
            class="restart-login-button">

            Start a New Login

        </button>

    `;

    otpSection.insertAdjacentElement(

        "afterend",

        emailSection

    );

    const emailDescription =
        document.getElementById(
            "emailVerificationDescription"
        );

    const completeLoginBtn =
        document.getElementById(
            "completeLoginBtn"
        );

    const resendEmailBtn =
        document.getElementById(
            "resendEmailBtn"
        );

    const emailTimer =
        document.getElementById("emailTimer");

    const restartLoginBtn =
        document.getElementById(
            "restartLoginBtn"
        );

    // ======================================
    // 8. CREATE OTP RESTART BUTTON
    // ======================================

    const restartOtpBtn =
        document.createElement("button");

    restartOtpBtn.type = "button";

    restartOtpBtn.id = "restartOtpBtn";

    restartOtpBtn.className =
        "restart-login-button";

    restartOtpBtn.textContent =
        "Change Details / Start Again";

    otpSection.appendChild(restartOtpBtn);

    // ======================================
    // 9. MESSAGE MANAGEMENT
    // ======================================

    function showMessage(
        text,
        type = "info"
    ) {

        message.textContent = text;

        message.classList.remove(

            "success",

            "error",

            "info"

        );

        message.classList.add(type);

    }

    function clearMessage() {

        message.textContent = "";

        message.classList.remove(

            "success",

            "error",

            "info"

        );

    }

    // ======================================
    // 10. VALIDATE LOGIN DETAILS
    // ======================================

    function validateDetails() {

        const nameValue =
            fullName.value.trim();

        const emailValue =
            email.value.trim();

        const mobileValue =
            mobile.value.trim();

        if (

            nameValue.length < 2 ||

            nameValue.length > 100

        ) {

            return false;

        }

        if (

            emailValue.length > 254 ||

            !email.validity.valid ||

            !/^[^\s@]+@[^\s@]+\.[^\s@]+$/
                .test(emailValue)

        ) {

            return false;

        }

        if (

            !/^[6-9][0-9]{9}$/
                .test(mobileValue)

        ) {

            return false;

        }

        return terms.checked;

    }

    // ======================================
    // 11. GET OTP VALUE
    // ======================================

    function getOtp() {

        return otpInputs

            .map(input => input.value)

            .join("");

    }

    function isOtpValid() {

        return /^[0-9]{6}$/.test(getOtp());

    }

    function clearOtp() {

        otpInputs.forEach(input => {

            input.value = "";

        });

    }

    // ======================================
    // 12. TIME UTILITIES
    // ======================================

    function remainingSeconds(deadline) {

        return Math.max(

            0,

            Math.ceil(

                (deadline - Date.now()) / 1000

            )

        );

    }

    function formatTime(seconds) {

        const minutes =
            Math.floor(seconds / 60);

        const remaining =
            seconds % 60;

        return (

            String(minutes).padStart(2, "0")

            + ":"

            + String(remaining).padStart(2, "0")

        );

    }

    function safeSeconds(
        value,
        fallback
    ) {

        const number = Number(value);

        return (

            Number.isFinite(number) &&

            number > 0 &&

            number <= 3600

        ) ? number : fallback;

    }

    // ======================================
    // 13. LOCK LOGIN DETAILS
    // ======================================

    function lockDetails(locked) {

        fullName.readOnly = locked;

        email.readOnly = locked;

        mobile.readOnly = locked;

        terms.disabled = locked;

    }

    // ======================================
    // 14. UPDATE BUTTON STATES
    // ======================================

    function updateButtons() {

        sendOtpBtn.disabled =

            busy ||

            currentState !== STATES.DETAILS ||

            !validateDetails();

        verifyOtpBtn.disabled =

            busy ||

            currentState !== STATES.OTP ||

            remainingSeconds(otpDeadline) === 0 ||

            !isOtpValid();

        resendOtpBtn.disabled =

            busy ||

            currentState !== STATES.OTP ||

            remainingSeconds(otpDeadline) === 0 ||

            remainingSeconds(resendDeadline) > 0;

        completeLoginBtn.disabled =

            busy ||

            currentState !== STATES.EMAIL ||

            remainingSeconds(emailDeadline) === 0;

        resendEmailBtn.disabled =

            busy ||

            currentState !== STATES.EMAIL ||

            remainingSeconds(emailDeadline) === 0 ||

            remainingSeconds(emailResendDeadline) > 0;

        restartLoginBtn.disabled = busy;

        restartOtpBtn.disabled = busy;

        otpInputs.forEach(input => {

            input.disabled =

                busy ||

                currentState !== STATES.OTP ||

                remainingSeconds(otpDeadline) === 0;

        });

        loginForm.setAttribute(

            "aria-busy",

            String(busy)

        );

    }

    // ======================================
    // 15. CHANGE AUTHENTICATION STATE
    // ======================================

    function setState(state) {

        currentState = state;

        otpSection.hidden =
            state !== STATES.OTP;

        emailSection.hidden =
            state !== STATES.EMAIL;

        sendOtpBtn.hidden =
            state !== STATES.DETAILS;

        lockDetails(

            state !== STATES.DETAILS || busy

        );

        updateButtons();

    }

    // ======================================
    // 16. LOADING STATE
    // ======================================

    function setBusy(value) {

        busy = value;

        lockDetails(

            busy ||

            currentState !== STATES.DETAILS

        );

        updateButtons();

    }

    // ======================================
    // 17. FETCH WITH REQUEST TIMEOUT
    // ======================================

    async function requestJson(
        url,
        options = {}
    ) {

        const controller =
            new AbortController();

        const timeout = setTimeout(

            () => controller.abort(),

            CONFIG.REQUEST_TIMEOUT

        );

        try {

            const response = await fetch(url, {

                ...options,

                credentials: "same-origin",

                cache: "no-store",

                redirect: "error",

                referrerPolicy: "no-referrer",

                signal: controller.signal

            });

            const contentType =

                response.headers.get(
                    "Content-Type"
                ) || "";

            if (

                !contentType.includes(
                    "application/json"
                )

            ) {

                throw new ApiError(

                    "Unexpected server response.",

                    response.status

                );

            }

            const data = await response.json();

            if (

                !data ||

                typeof data !== "object" ||

                Array.isArray(data)

            ) {

                throw new ApiError(

                    "Invalid server response.",

                    response.status

                );

            }

            if (

                !response.ok ||

                data.success !== true

            ) {

                throw new ApiError(

                    typeof data.message === "string"

                        ? data.message

                        : "Request could not be completed.",

                    response.status,

                    data

                );

            }

            return data;

        } catch (error) {

            if (error instanceof ApiError) {

                throw error;

            }

            if (error.name === "AbortError") {

                throw new ApiError(

                    "Request timed out. The server may still have processed it. Check before retrying.",

                    408

                );

            }

            throw new ApiError(

                "Unable to communicate with NEXA BANK. Check your connection.",

                0

            );

        } finally {

            clearTimeout(timeout);

        }

    }

    // ======================================
    // 18. FETCH FRESH CSRF TOKEN
    // ======================================

    async function loadCsrfToken() {

        const data = await requestJson(

            `${CONFIG.API_BASE}/csrf`,

            {

                method: "GET",

                headers: {

                    "Accept": "application/json"

                }

            }

        );

        if (

            typeof data.token !== "string" ||

            data.token.length === 0 ||

            data.headerName !== "X-CSRF-TOKEN"

        ) {

            throw new ApiError(

                "Unable to initialize secure authentication."

            );

        }

        return {

            token: data.token,

            headerName: data.headerName

        };

    }

    // ======================================
    // 19. SECURE REST API REQUEST
    // ======================================

    async function apiRequest(
        endpoint,
        body = null
    ) {

        // Always fetch a fresh CSRF token.
        // AuthService rotates it after verification.

        const csrf = await loadCsrfToken();

        const headers = {

            "Accept": "application/json",

            [csrf.headerName]: csrf.token

        };

        const options = {

            method: "POST",

            headers

        };

        if (body !== null) {

            headers["Content-Type"] =
                "application/json";

            options.body =
                JSON.stringify(body);

        }

        // Do not automatically retry POST requests.
        // OTP or email requests may already be processed.

        return requestJson(

            `${CONFIG.API_BASE}${endpoint}`,

            options

        );

    }

    // ======================================
    // 20. RESET AUTHENTICATION FLOW
    // ======================================

    function resetLogin(
        notification = ""
    ) {

        stopCountdown();

        challengeId = null;

        registeredMobile = null;

        otpDeadline = 0;

        resendDeadline = 0;

        emailDeadline = 0;

        emailResendDeadline = 0;

        clearOtp();

        setState(STATES.DETAILS);

        timer.textContent = "";

        emailTimer.textContent = "";

        clearMessage();

        if (notification) {

            showMessage(
                notification,
                "info"
            );

        }

    }

    // ======================================
    // 21. CENTRALIZED ERROR HANDLING
    // ======================================

    function handleApiError(error) {

        const code =
            error.data?.errorCode;

        if (

            code === "OTP_SESSION_EXPIRED" ||

            code === "LOGIN_SESSION_EXPIRED" ||

            error.status === 401

        ) {

            resetLogin(

                "Your login session expired. Please request a new OTP."

            );

            return;

        }

        if (code === "ALREADY_AUTHENTICATED") {

            // The protected dashboard will verify
            // the session on the server.

            redirectToDashboard();

            return;

        }

        if (code === "ACCOUNT_UNAVAILABLE") {

            resetLogin();

            showMessage(

                "Your account is currently unavailable.",

                "error"

            );

            return;

        }

        if (

            code === "EMAIL_ALREADY_VERIFIED" &&

            currentState === STATES.EMAIL

        ) {

            showMessage(

                "Your email is already verified. Select I Have Verified My Email.",

                "success"

            );

            return;

        }

        if (

            code === "RESEND_COOLDOWN"

        ) {

            const deadline =

                Date.now() +

                CONFIG.RESEND_COOLDOWN * 1000;

            if (currentState === STATES.OTP) {

                resendDeadline = deadline;

            }

            if (currentState === STATES.EMAIL) {

                emailResendDeadline = deadline;

            }

            startCountdown();

        }

        if (

            code === "RATE_LIMIT_EXCEEDED" ||

            error.status === 429

        ) {

            showMessage(

                error.message ||

                "Too many requests. Please try again later.",

                "error"

            );

            return;

        }

        if (

            error.status === 403 &&

            currentState === STATES.EMAIL &&

            error.data?.emailVerificationRequired

        ) {

            showMessage(

                "Please verify your email before completing login.",

                "info"

            );

            return;

        }

        if (error.status === 403) {

            showMessage(

                "Security validation failed or access was denied. Please try again or restart login.",

                "error"

            );

            return;

        }

        if (

            error.status === 0 ||

            error.status === 408 ||

            error.status >= 500

        ) {

            showMessage(

                error.message +

                " If verification already completed, you may need to start a new login.",

                "error"

            );

            return;

        }

        showMessage(

            error.message ||

            "Something went wrong. Please try again.",

            "error"

        );

    }

    // ======================================
    // 22. COUNTDOWN MANAGEMENT
    // ======================================

    function stopCountdown() {

        if (countdownInterval !== null) {

            clearInterval(countdownInterval);

            countdownInterval = null;

        }

    }

    function updateCountdown() {

        if (currentState === STATES.OTP) {

            const otpRemaining =
                remainingSeconds(otpDeadline);

            const resendRemaining =
                remainingSeconds(resendDeadline);

            if (otpRemaining === 0) {

                timer.textContent =
                    "OTP expired.";

                resendOtpBtn.textContent =
                    "Resend OTP";

                if (!busy) {

                    clearOtp();

                    showMessage(

                        "OTP expired. Select Start Again to request a new OTP.",

                        "error"

                    );

                    stopCountdown();

                }

            } else {

                timer.textContent =

                    "OTP expires in " +

                    formatTime(otpRemaining);

                resendOtpBtn.textContent =

                    resendRemaining > 0

                        ? `Resend OTP (${resendRemaining}s)`

                        : "Resend OTP";

            }

        } else if (

            currentState === STATES.EMAIL

        ) {

            const sessionRemaining =
                remainingSeconds(emailDeadline);

            const resendRemaining =
                remainingSeconds(
                    emailResendDeadline
                );

            emailTimer.textContent =

                "Login session: " +

                formatTime(sessionRemaining);

            resendEmailBtn.textContent =

                resendRemaining > 0

                    ? `Resend Email (${resendRemaining}s)`

                    : "Resend Verification Email";

            if (

                sessionRemaining === 0 &&

                !busy

            ) {

                showMessage(

                    "Login session expired. Please start a new login.",

                    "error"

                );

                stopCountdown();

            }

        } else {

            stopCountdown();

        }

        updateButtons();

    }

    function startCountdown() {

        stopCountdown();

        countdownInterval = setInterval(

            updateCountdown,

            1000

        );

        updateCountdown();

    }

    // ======================================
    // 23. SEND REAL MOBILE OTP
    // ======================================

    async function sendOtp() {

        if (

            busy ||

            currentState !== STATES.DETAILS

        ) {

            return;

        }

        if (!validateDetails()) {

            showMessage(

                "Please enter valid details and accept the terms.",

                "error"

            );

            return;

        }

        clearMessage();

        setBusy(true);

        try {

            const body = {

                fullName: fullName.value.trim(),

                email: email.value.trim(),

                mobile: mobile.value.trim(),

                termsAccepted: terms.checked

            };

            showMessage(

                "Sending secure OTP to your mobile number...",

                "info"

            );

            const data = await apiRequest(

                "/send-otp",

                body

            );

            if (

                typeof data.challengeId !== "string" ||

                !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
                    .test(data.challengeId)

            ) {

                throw new ApiError(

                    "Invalid OTP challenge received."

                );

            }

            challengeId =
                data.challengeId;

            registeredMobile =
                body.mobile;

            otpDeadline = Date.now() +

                safeSeconds(

                    data.expiresIn,

                    CONFIG.OTP_EXPIRY

                ) * 1000;

            resendDeadline = Date.now() +

                safeSeconds(

                    data.resendAfter,

                    CONFIG.RESEND_COOLDOWN

                ) * 1000;

            clearOtp();

            setState(STATES.OTP);

            startCountdown();

            showMessage(

                "OTP sent successfully. Check your mobile SMS.",

                "success"

            );

        } catch (error) {

            handleApiError(error);

        } finally {

            setBusy(false);

            if (currentState === STATES.OTP) {

                otpInputs[0].focus();

            }

        }

    }

    // ======================================
    // 24. RESEND MOBILE OTP
    // ======================================

    async function resendOtp() {

        if (

            busy ||

            currentState !== STATES.OTP ||

            !challengeId ||

            remainingSeconds(otpDeadline) === 0 ||

            remainingSeconds(resendDeadline) > 0

        ) {

            return;

        }

        setBusy(true);

        try {

            showMessage(

                "Requesting another mobile OTP...",

                "info"

            );

            const data = await apiRequest(

                "/resend-otp",

                {

                    mobile: registeredMobile,

                    challengeId

                }

            );

            if (

                data.challengeId !== challengeId

            ) {

                resetLogin(

                    "OTP challenge changed. Please start again."

                );

                return;

            }

            resendDeadline = Date.now() +

                safeSeconds(

                    data.resendAfter,

                    CONFIG.RESEND_COOLDOWN

                ) * 1000;

            // Resend does not extend the original
            // OTP challenge expiration time.

            clearOtp();

            showMessage(

                "OTP resent successfully.",

                "success"

            );

            startCountdown();

        } catch (error) {

            handleApiError(error);

        } finally {

            setBusy(false);

            if (currentState === STATES.OTP) {

                otpInputs[0].focus();

            }

        }

    }

    // ======================================
    // 25. SHOW EMAIL VERIFICATION STATE
    // ======================================

    function showEmailVerification(data) {

        stopCountdown();

        clearOtp();

        challengeId = null;

        registeredMobile = null;

        otpDeadline = 0;

        resendDeadline = 0;

        emailDeadline = Date.now() +

            CONFIG.EMAIL_SESSION_EXPIRY * 1000;

        emailResendDeadline = Date.now() +

            CONFIG.RESEND_COOLDOWN * 1000;

        emailDescription.textContent =

            data.emailSent === true

                ? "A verification link has been sent to your registered email address. Open it and verify your email."

                : "Your mobile number is verified. Request another verification email if you have not received one.";

        setState(STATES.EMAIL);

        startCountdown();

        showMessage(

            data.emailSent === true

                ? "Mobile verified. Email verification is required."

                : "Mobile verified. Email delivery could not be confirmed.",

            data.emailSent === true

                ? "success"

                : "info"

        );

    }

    // ======================================
    // 26. DASHBOARD REDIRECTION
    // ======================================

    function redirectToDashboard() {

        stopCountdown();

        clearOtp();

        challengeId = null;

        registeredMobile = null;

        setState(STATES.AUTHENTICATED);

        showMessage(

            "Login successful. Opening dashboard...",

            "success"

        );

        // Never redirect to an arbitrary
        // URL supplied by an API response.

        window.location.replace(

            CONFIG.DASHBOARD_URL

        );

    }

    // ======================================
    // 27. VERIFY REAL MOBILE OTP
    // ======================================

    async function verifyOtp() {

        if (

            busy ||

            currentState !== STATES.OTP ||

            !challengeId ||

            remainingSeconds(otpDeadline) === 0

        ) {

            return;

        }

        if (!isOtpValid()) {

            showMessage(

                "Enter the complete 6-digit OTP.",

                "error"

            );

            return;

        }

        setBusy(true);

        try {

            showMessage(

                "Verifying your mobile number...",

                "info"

            );

            const data = await apiRequest(

                "/verify-otp",

                {

                    mobile: registeredMobile,

                    challengeId,

                    otp: getOtp()

                }

            );

            clearOtp();

            if (data.authenticated === true) {

                redirectToDashboard();

                return;

            }

            if (

                data.authenticated === false &&

                data.emailVerificationRequired === true

            ) {

                showEmailVerification(data);

                return;

            }

            throw new ApiError(

                "Unexpected authentication response."

            );

        } catch (error) {

            clearOtp();

            const attempts =
                error.data?.attemptsRemaining;

            if (

                typeof attempts === "number"

            ) {

                if (attempts <= 0) {

                    resetLogin();

                    showMessage(

                        "Maximum OTP attempts reached. Please wait before requesting another OTP.",

                        "error"

                    );

                } else {

                    showMessage(

                        `Invalid OTP. ${attempts} attempt(s) remaining for this challenge.`,

                        "error"

                    );

                }

            } else {

                handleApiError(error);

            }

        } finally {

            setBusy(false);

            if (currentState === STATES.OTP) {

                otpInputs[0].focus();

            }

        }

    }

    // ======================================
    // 28. RESEND VERIFICATION EMAIL
    // ======================================

    async function resendVerificationEmail() {

        if (

            busy ||

            currentState !== STATES.EMAIL ||

            remainingSeconds(emailDeadline) === 0 ||

            remainingSeconds(emailResendDeadline) > 0

        ) {

            return;

        }

        setBusy(true);

        try {

            showMessage(

                "Requesting verification email...",

                "info"

            );

            // User identity comes from the
            // backend pending login session.

            const data = await apiRequest(

                "/resend-email"

            );

            if (data.emailVerified === true) {

                showMessage(

                    "Email already verified. You can complete your login.",

                    "success"

                );

                return;

            }

            emailResendDeadline = Date.now() +

                safeSeconds(

                    data.resendAfter,

                    CONFIG.RESEND_COOLDOWN

                ) * 1000;

            showMessage(

                "Verification email sent. Check your inbox and spam folder.",

                "success"

            );

            emailDescription.textContent =

                "Open the latest verification email. Previously issued links may no longer work.";

            startCountdown();

        } catch (error) {

            handleApiError(error);

        } finally {

            setBusy(false);

        }

    }

    // ======================================
    // 29. COMPLETE LOGIN
    // ======================================

    async function completeLogin() {

        if (

            busy ||

            currentState !== STATES.EMAIL ||

            remainingSeconds(emailDeadline) === 0

        ) {

            return;

        }

        setBusy(true);

        try {

            showMessage(

                "Checking email verification status...",

                "info"

            );

            const data = await apiRequest(

                "/complete-login"

            );

            if (

                data.success === true &&

                data.authenticated === true

            ) {

                redirectToDashboard();

                return;

            }

            showMessage(

                "Please complete your email verification.",

                "info"

            );

        } catch (error) {

            handleApiError(error);

        } finally {

            setBusy(false);

        }

    }

    // ======================================
    // 30. OTP INPUT DISTRIBUTION
    // ======================================

    function distributeOtp(
        value,
        startIndex = 0
    ) {

        const digits = value

            .replace(/[^0-9]/g, "")

            .slice(0, CONFIG.OTP_LENGTH);

        if (!digits) {

            return;

        }

        const offset =

            digits.length === CONFIG.OTP_LENGTH

                ? 0

                : startIndex;

        digits.split("").forEach(

            (digit, index) => {

                const position =
                    offset + index;

                if (

                    position < otpInputs.length

                ) {

                    otpInputs[position].value =
                        digit;

                }

            }

        );

        const nextIndex = Math.min(

            offset + digits.length,

            otpInputs.length - 1

        );

        otpInputs[nextIndex].focus();

        updateButtons();

    }

    // ======================================
    // 31. OTP INPUT EVENT LISTENERS
    // ======================================

    otpInputs.forEach((input, index) => {

        input.setAttribute(
            "inputmode",
            "numeric"
        );

        input.setAttribute(

            "aria-label",

            `OTP digit ${index + 1}`

        );

        input.addEventListener(

            "input",

            () => {

                if (

                    busy ||

                    currentState !== STATES.OTP

                ) {

                    return;

                }

                const digits =

                    input.value.replace(

                        /[^0-9]/g,

                        ""

                    );

                if (digits.length > 1) {

                    input.value = "";

                    distributeOtp(digits, index);

                    return;

                }

                input.value = digits;

                if (

                    digits &&

                    index < otpInputs.length - 1

                ) {

                    otpInputs[index + 1].focus();

                }

                updateButtons();

            }

        );

        input.addEventListener(

            "keydown",

            event => {

                if (busy) {

                    return;

                }

                if (

                    event.key === "Backspace" &&

                    !input.value &&

                    index > 0

                ) {

                    otpInputs[index - 1].focus();

                }

                if (

                    event.key === "ArrowLeft" &&

                    index > 0

                ) {

                    event.preventDefault();

                    otpInputs[index - 1].focus();

                }

                if (

                    event.key === "ArrowRight" &&

                    index < otpInputs.length - 1

                ) {

                    event.preventDefault();

                    otpInputs[index + 1].focus();

                }

            }

        );

        input.addEventListener(

            "paste",

            event => {

                event.preventDefault();

                if (

                    busy ||

                    currentState !== STATES.OTP

                ) {

                    return;

                }

                const pastedText =

                    event.clipboardData

                        ?.getData("text") || "";

                distributeOtp(

                    pastedText,

                    index

                );

            }

        );

        input.addEventListener(

            "focus",

            () => input.select()

        );

    });

    // ======================================
    // 32. LOGIN INPUT EVENT LISTENERS
    // ======================================

    fullName.addEventListener(

        "input",

        updateButtons

    );

    email.addEventListener(

        "input",

        updateButtons

    );

    mobile.addEventListener(

        "input",

        () => {

            mobile.value = mobile.value

                .replace(/[^0-9]/g, "")

                .slice(0, 10);

            updateButtons();

        }

    );

    terms.addEventListener(

        "change",

        updateButtons

    );

    // ======================================
    // 33. BUTTON EVENT LISTENERS
    // ======================================

    sendOtpBtn.addEventListener(

        "click",

        sendOtp

    );

    resendOtpBtn.addEventListener(

        "click",

        resendOtp

    );

    verifyOtpBtn.addEventListener(

        "click",

        verifyOtp

    );

    resendEmailBtn.addEventListener(

        "click",

        resendVerificationEmail

    );

    completeLoginBtn.addEventListener(

        "click",

        completeLogin

    );

    restartLoginBtn.addEventListener(

        "click",

        () => {

            if (!busy) {

                resetLogin(

                    "Enter your details to start a new login."

                );

            }

        }

    );

    restartOtpBtn.addEventListener(

        "click",

        () => {

            if (!busy) {

                resetLogin(

                    "Enter your details and request a new OTP."

                );

            }

        }

    );

    // ======================================
    // 34. FORM SUBMISSION HANDLER
    // ======================================

    loginForm.addEventListener(

        "submit",

        event => {

            event.preventDefault();

            if (busy) {

                return;

            }

            switch (currentState) {

                case STATES.DETAILS:

                    sendOtp();

                    break;

                case STATES.OTP:

                    verifyOtp();

                    break;

                case STATES.EMAIL:

                    completeLogin();

                    break;

                default:

                    break;

            }

        }

    );

    // ======================================
    // 35. TAB VISIBILITY MANAGEMENT
    // ======================================

    document.addEventListener(

        "visibilitychange",

        () => {

            if (!document.hidden) {

                updateCountdown();

            }

        }

    );

    // ======================================
    // 36. BROWSER PAGE RESTORATION
    // ======================================

    window.addEventListener(

        "pageshow",

        event => {

            if (event.persisted) {

                // Recheck authentication state
                // rather than trusting cached UI.

                window.location.reload();

            }

        }

    );

    window.addEventListener(

        "pagehide",

        () => {

            stopCountdown();

            clearOtp();

        }

    );

    // ======================================
    // 37. INITIALIZE SECURE LOGIN
    // ======================================

    async function initialize() {

        resetLogin();

        setBusy(true);

        try {

            await loadCsrfToken();

            clearMessage();

        } catch (error) {

            showMessage(

                "Unable to initialize secure login. Check your connection and try again.",

                "error"

            );

        } finally {

            setBusy(false);

        }

    }

    initialize();

});

// ==========================================
// END OF NEXA BANK SECURE LOGIN SYSTEM
// ==========================================
