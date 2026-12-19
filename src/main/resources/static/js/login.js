
"use strict";

// ==========================================
// NEXA BANK - SECURE EMAIL OTP LOGIN
// Version: 2.0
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

        REQUEST_TIMEOUT: 45000,

        DASHBOARD_URL: "/dashboard.html"

    });

    // ======================================
    // 2. AUTHENTICATION STATES
    // ======================================

    const STATES = Object.freeze({

        DETAILS: "DETAILS",

        OTP: "OTP",

        AUTHENTICATED: "AUTHENTICATED"

    });

    // ======================================
    // 3. DOM ELEMENTS
    // ======================================

    const loginForm =
        document.getElementById("loginForm");

    const detailsSection =
        document.getElementById("detailsSection");

    const fullName =
        document.getElementById("fullName");

    const email =
        document.getElementById("email");

    const mobile =
        document.getElementById("mobile");

    const terms =
        document.getElementById("terms");

    const sendOtpBtn =
        document.getElementById("sendOtpBtn");

    const otpSection =
        document.getElementById("otpSection");

    const otpEmail =
        document.getElementById("otpEmail");

    const otpInputs = Array.from(
        document.querySelectorAll(".otp-input")
    );

    const verifyOtpBtn =
        document.getElementById("verifyOtpBtn");

    const resendOtpBtn =
        document.getElementById("resendOtpBtn");

    const changeEmailBtn =
        document.getElementById("changeEmailBtn");

    const timer =
        document.getElementById("timer");

    const expiryTimer =
        document.getElementById("expiryTimer");

    const message =
        document.getElementById("message");

    // ======================================
    // 4. VALIDATE HTML ELEMENTS
    // ======================================

    if (

        !loginForm ||
        !detailsSection ||
        !fullName ||
        !email ||
        !mobile ||
        !terms ||
        !sendOtpBtn ||
        !otpSection ||
        !otpEmail ||
        !verifyOtpBtn ||
        !resendOtpBtn ||
        !changeEmailBtn ||
        !timer ||
        !expiryTimer ||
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

    let registeredEmail = null;

    let registeredMobile = null;

    let otpDeadline = 0;

    let resendDeadline = 0;

    let countdownInterval = null;

    let verificationBlocked = false;

    let sendBlockedUntil = 0;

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
    // 7. MESSAGE MANAGEMENT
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
    // 8. VALIDATE ACCOUNT DETAILS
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
    // 9. EMAIL MASKING
    // ======================================

    function maskEmail(value) {

        if (
            typeof value !== "string" ||
            !value.includes("@")
        ) {

            return "Your registered email";
        }

        const separator =
            value.lastIndexOf("@");

        const localPart =
            value.substring(0, separator);

        const domain =
            value.substring(separator + 1);

        if (!localPart || !domain) {

            return "Your registered email";
        }

        return Array.from(localPart)[0]
            + "***@"
            + domain;
    }

    // ======================================
    // 10. OTP UTILITIES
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

    function isValidChallengeId(value) {

        return typeof value === "string"

            && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
                .test(value);
    }

    // ======================================
    // 11. TIME UTILITIES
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

        return String(minutes)
            .padStart(2, "0")

            + ":"

            + String(remaining)
                .padStart(2, "0");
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
    // 12. LOCK ACCOUNT DETAILS
    // ======================================

    function lockDetails(locked) {

        fullName.readOnly = locked;

        email.readOnly = locked;

        mobile.readOnly = locked;

        terms.disabled = locked;
    }

    // ======================================
    // 13. UPDATE BUTTON STATES
    // ======================================

    function updateButtons() {

        const otpExpired =
            remainingSeconds(otpDeadline) === 0;

        sendOtpBtn.disabled =

            busy ||

            currentState !== STATES.DETAILS ||

            remainingSeconds(sendBlockedUntil) > 0 ||

            !validateDetails();

        verifyOtpBtn.disabled =

            busy ||

            currentState !== STATES.OTP ||

            verificationBlocked ||

            otpExpired ||

            !challengeId ||

            !isOtpValid();

        resendOtpBtn.disabled =

            busy ||

            currentState !== STATES.OTP ||

            !challengeId ||

            verificationBlocked ||

            remainingSeconds(resendDeadline) > 0;

        changeEmailBtn.disabled = busy;

        otpInputs.forEach(input => {

            input.disabled =

                busy ||

                currentState !== STATES.OTP ||

                verificationBlocked ||

                otpExpired;

        });

        loginForm.setAttribute(
            "aria-busy",
            String(busy)
        );
    }

    // ======================================
    // 14. CHANGE AUTHENTICATION STATE
    // ======================================

    function setState(state) {

        currentState = state;

        detailsSection.hidden =
            state !== STATES.DETAILS;

        otpSection.hidden =
            state !== STATES.OTP;

        lockDetails(

            busy ||

            state !== STATES.DETAILS

        );

        updateButtons();
    }

    // ======================================
    // 15. LOADING STATE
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
    // 16. SECURE FETCH WITH TIMEOUT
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
    // 17. FETCH FRESH CSRF TOKEN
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
    // 18. SECURE REST API REQUEST
    // ======================================

    async function apiRequest(
        endpoint,
        body
    ) {

        // Always fetch a fresh CSRF token.

        const csrf = await loadCsrfToken();

        const headers = {

            "Accept": "application/json",

            "Content-Type": "application/json",

            [csrf.headerName]: csrf.token

        };

        // Never automatically retry OTP requests.

        return requestJson(

            `${CONFIG.API_BASE}${endpoint}`,

            {

                method: "POST",

                headers,

                body: JSON.stringify(body)

            }
        );
    }

    // ======================================
    // 19. RESET LOGIN FLOW
    // ======================================

    function resetLogin(
        notification = ""
    ) {

        stopCountdown();

        challengeId = null;

        registeredEmail = null;

        registeredMobile = null;

        otpDeadline = 0;

        resendDeadline = 0;

        verificationBlocked = false;

        clearOtp();

        otpEmail.textContent = "";

        timer.textContent = "";

        expiryTimer.textContent = "05:00";

        resendOtpBtn.textContent = "Resend OTP";

        setState(STATES.DETAILS);

        clearMessage();

        if (notification) {

            showMessage(
                notification,
                "info"
            );
        }

        if (
            remainingSeconds(sendBlockedUntil) > 0
        ) {

            startCountdown();
        }
    }

    // ======================================
    // 20. CENTRALIZED ERROR HANDLING
    // ======================================

    function handleApiError(error) {

        const code =
            error.data?.errorCode;

        const serverMessage =

            error.message ||

            "Something went wrong. Please try again.";

        if (

            error.status === 401 ||

            code === "OTP_SESSION_EXPIRED" ||

            code === "LOGIN_SESSION_EXPIRED" ||

            /OTP session expired|Invalid OTP challenge/i
                .test(serverMessage)

        ) {

            resetLogin(

                "Your login session expired. Please request a new email OTP."
            );

            return;
        }

        if (code === "ALREADY_AUTHENTICATED") {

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

            error.status === 429 ||

            code === "RATE_LIMIT_EXCEEDED" ||

            code === "RESEND_COOLDOWN"

        ) {

            const cooldown =

                Date.now() +

                CONFIG.RESEND_COOLDOWN * 1000;

            sendBlockedUntil = Math.max(

                sendBlockedUntil,

                cooldown
            );

            if (currentState === STATES.OTP) {

                resendDeadline = Math.max(

                    resendDeadline,

                    cooldown
                );

                if (

                    error.data?.attemptsRemaining === 0 ||

                    /maximum.*attempt|attempt.*limit/i
                        .test(serverMessage)

                ) {

                    verificationBlocked = true;
                }
            }

            startCountdown();

            showMessage(
                serverMessage,
                "error"
            );

            return;
        }

        if (error.status === 403) {

            showMessage(

                "Access denied or security validation failed. Please check your account or restart login.",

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

                serverMessage +

                " Check your email before requesting another OTP.",

                "error"
            );

            return;
        }

        showMessage(

            serverMessage,

            "error"
        );
    }

    // ======================================
    // 21. COUNTDOWN MANAGEMENT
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

            expiryTimer.textContent =
                formatTime(otpRemaining);

            if (otpRemaining === 0) {

                expiryTimer.textContent =
                    "Expired";

                if (!busy) {

                    clearOtp();
                }
            }

            if (verificationBlocked) {

                timer.textContent =
                    "Verification limit reached.";

                resendOtpBtn.textContent =
                    "Resend OTP";

            } else if (resendRemaining > 0) {

                timer.textContent =

                    `Resend OTP in ${resendRemaining}s`;

                resendOtpBtn.textContent =

                    `Resend OTP (${resendRemaining}s)`;

            } else {

                timer.textContent =

                    otpRemaining === 0

                        ? "OTP expired. Request a new code."

                        : "Didn't receive the OTP?";

                resendOtpBtn.textContent =
                    "Resend OTP";
            }

        } else if (

            currentState === STATES.DETAILS

        ) {

            if (

                remainingSeconds(sendBlockedUntil) === 0

            ) {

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
    // 22. APPLY OTP CHALLENGE
    // ======================================

    function applyChallenge(data) {

        if (

            !isValidChallengeId(
                data.challengeId
            )

        ) {

            throw new ApiError(

                "Invalid OTP challenge received. Please restart login."
            );
        }

        // A resend may return a new challenge ID.
        // Always use the latest server-issued ID.

        challengeId = data.challengeId;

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

        sendBlockedUntil = Math.max(

            sendBlockedUntil,

            resendDeadline
        );

        verificationBlocked = false;

        clearOtp();

        otpEmail.textContent =
            maskEmail(registeredEmail);

        setState(STATES.OTP);

        startCountdown();
    }

    // ======================================
    // 23. SEND REAL EMAIL OTP
    // ======================================

    async function sendOtp() {

        if (

            busy ||

            currentState !== STATES.DETAILS ||

            remainingSeconds(sendBlockedUntil) > 0

        ) {

            return;
        }

        if (!validateDetails()) {

            showMessage(

                "Please enter valid account details and accept the terms.",

                "error"
            );

            return;
        }

        clearMessage();

        setBusy(true);

        try {

            const body = {

                fullName:
                    fullName.value.trim(),

                email:
                    email.value.trim().toLowerCase(),

                mobile:
                    mobile.value.trim(),

                termsAccepted:
                    terms.checked

            };

            showMessage(

                "Sending secure OTP to your email address...",

                "info"
            );

            const data = await apiRequest(

                "/send-otp",

                body
            );

            registeredEmail = body.email;

            registeredMobile = body.mobile;

            applyChallenge(data);

            showMessage(

                "Email OTP sent successfully. Check your inbox and spam folder.",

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
    // 24. RESEND REAL EMAIL OTP
    // ======================================

    async function resendOtp() {

        if (

            busy ||

            currentState !== STATES.OTP ||

            !challengeId ||

            verificationBlocked ||

            remainingSeconds(resendDeadline) > 0

        ) {

            return;
        }

        setBusy(true);

        try {

            showMessage(

                "Requesting another email OTP...",

                "info"
            );

            /*
             * Mobile is retained only for compatibility
             * with the current AuthController request DTO.
             *
             * The actual OTP is delivered to the email
             * bound to the server-side challenge.
             */

            const data = await apiRequest(

                "/resend-otp",

                {

                    mobile: registeredMobile,

                    challengeId

                }
            );

            // Replace the old challenge ID and timers.

            applyChallenge(data);

            showMessage(

                "A new email OTP has been sent. Use the latest code.",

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
    // 25. DASHBOARD REDIRECTION
    // ======================================

    function redirectToDashboard() {

        stopCountdown();

        clearOtp();

        challengeId = null;

        registeredEmail = null;

        registeredMobile = null;

        otpDeadline = 0;

        resendDeadline = 0;

        otpEmail.textContent = "";

        setState(STATES.AUTHENTICATED);

        showMessage(

            "Login successful. Opening dashboard...",

            "success"
        );

        // Never trust an arbitrary redirect URL.

        window.location.replace(

            CONFIG.DASHBOARD_URL
        );
    }

    // ======================================
    // 26. VERIFY REAL EMAIL OTP
    // ======================================

    async function verifyOtp() {

        if (

            busy ||

            currentState !== STATES.OTP ||

            !challengeId ||

            verificationBlocked ||

            remainingSeconds(otpDeadline) === 0

        ) {

            return;
        }

        if (!isOtpValid()) {

            showMessage(

                "Enter the complete 6-digit email OTP.",

                "error"
            );

            return;
        }

        setBusy(true);

        try {

            showMessage(

                "Verifying your email OTP...",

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

            if (

                data.success === true &&

                data.authenticated === true

            ) {

                redirectToDashboard();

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

                typeof attempts === "number" &&

                attempts <= 0

            ) {

                verificationBlocked = true;

                handleApiError(error);

                showMessage(

                    "Maximum OTP attempts reached. Please wait before starting a new login.",

                    "error"
                );

            } else if (

                typeof attempts === "number" &&

                attempts > 0 &&

                error.status === 400

            ) {

                showMessage(

                    `Invalid OTP. ${attempts} attempt(s) remaining.`,

                    "error"
                );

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
    // 27. OTP INPUT DISTRIBUTION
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
    // 28. OTP INPUT EVENT LISTENERS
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

                    currentState !== STATES.OTP ||

                    verificationBlocked ||

                    remainingSeconds(otpDeadline) === 0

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

                    distributeOtp(
                        digits,
                        index
                    );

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

                if (event.key === "Enter") {

                    event.preventDefault();

                    if (!verifyOtpBtn.disabled) {

                        verifyOtp();
                    }
                }
            }
        );

        input.addEventListener(

            "paste",

            event => {

                event.preventDefault();

                if (

                    busy ||

                    currentState !== STATES.OTP ||

                    verificationBlocked ||

                    remainingSeconds(otpDeadline) === 0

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
    // 29. ACCOUNT INPUT EVENT LISTENERS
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
    // 30. BUTTON EVENT LISTENERS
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

    changeEmailBtn.addEventListener(

        "click",

        () => {

            if (!busy) {

                resetLogin(

                    "Update your details and request a new email OTP."
                );

                email.focus();
            }
        }
    );

    // ======================================
    // 31. FORM SUBMISSION HANDLER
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

                    if (!sendOtpBtn.disabled) {

                        sendOtp();
                    }

                    break;

                case STATES.OTP:

                    if (!verifyOtpBtn.disabled) {

                        verifyOtp();
                    }

                    break;

                default:

                    break;
            }
        }
    );

    // ======================================
    // 32. TAB VISIBILITY MANAGEMENT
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
    // 33. BROWSER PAGE RESTORATION
    // ======================================

    window.addEventListener(

        "pageshow",

        event => {

            if (event.persisted) {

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
    // 34. INITIALIZE SECURE LOGIN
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
// END OF NEXA BANK EMAIL OTP LOGIN SYSTEM
// ==========================================
