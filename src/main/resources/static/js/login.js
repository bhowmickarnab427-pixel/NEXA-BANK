
// ==========================================
// NEXA BANK - AUTHENTICATION SYSTEM
// ==========================================

"use strict";

document.addEventListener("DOMContentLoaded", () => {

    // ======================================
    // DOM ELEMENTS
    // ======================================

    const loginForm =
        document.getElementById("loginForm");

    const fullName =
        document.getElementById("fullName");

    const email =
        document.getElementById("email");

    const mobile =
        document.getElementById("mobile");

    const terms =
        loginForm.querySelector('input[type="checkbox"]');

    const sendOtpBtn =
        document.getElementById("sendOtpBtn");

    const resendOtpBtn =
        document.getElementById("resendOtpBtn");

    const verifyOtpBtn =
        document.getElementById("verifyOtpBtn");

    const otpSection =
        document.getElementById("otpSection");

    const otpInputs =
        document.querySelectorAll(".otp-input");

    const timer =
        document.getElementById("timer");

    const message =
        document.getElementById("message");

    // ======================================
    // APPLICATION STATE
    // ======================================

    const API_BASE = "/api/auth";

    let challengeId = null;

    let registeredMobile = null;

    let csrfToken = null;

    let csrfHeader = "X-CSRF-TOKEN";

    let countdownInterval = null;

    let otpDeadline = 0;

    let resendDeadline = 0;

    let emailResendDeadline = 0;

    let emailTimer = null;

    let busy = false;

    let currentStage = "DETAILS";

    // ======================================
    // DISPLAY STATUS MESSAGE
    // ======================================

    function showMessage(text, type = "info") {

        message.textContent = text;

        message.className = type;

    }

    // ======================================
    // GET CSRF TOKEN FROM BACKEND
    // ======================================

    async function loadCsrfToken() {

        const response = await fetch(
            `${API_BASE}/csrf`,
            {
                method: "GET",
                credentials: "same-origin",
                cache: "no-store",
                headers: {
                    "Accept": "application/json"
                }
            }
        );

        if (!response.ok) {

            throw new Error(
                "Unable to initialize security token."
            );

        }

        const data = await response.json();

        if (!data.token || !data.headerName) {

            throw new Error(
                "Invalid security token response."
            );

        }

        csrfToken = data.token;

        csrfHeader = data.headerName;

    }

    // ======================================
    // SECURE REST API REQUEST
    // ======================================

    async function apiRequest(endpoint, body = null) {

        // Fetch a fresh CSRF token before each POST.

        await loadCsrfToken();

        const headers = {

            "Accept": "application/json",

            [csrfHeader]: csrfToken

        };

        const options = {

            method: "POST",

            credentials: "same-origin",

            cache: "no-store",

            headers: headers

        };

        if (body !== null) {

            headers["Content-Type"] =
                "application/json";

            options.body = JSON.stringify(body);

        }

        let response;

        try {

            response = await fetch(
                `${API_BASE}${endpoint}`,
                options
            );

        } catch (error) {

            throw new Error(
                "Network connection failed. Please try again."
            );

        }

        let data;

        try {

            data = await response.json();

        } catch (error) {

            throw new Error(
                "Invalid server response."
            );

        }

        if (!response.ok || data.success !== true) {

            const error = new Error(

                data.message ||
                "Request could not be completed."

            );

            error.status = response.status;

            error.data = data;

            throw error;

        }

        return data;

    }

    // ======================================
    // VALIDATE USER DETAILS
    // ======================================

    function validateDetails() {

        const nameValue = fullName.value.trim();

        const emailValue = email.value.trim();

        const mobileValue = mobile.value.trim();

        return (

            nameValue.length >= 2 &&

            nameValue.length <= 100 &&

            emailValue.length <= 254 &&

            email.validity.valid &&

            /^[^\s@]+@[^\s@]+\.[^\s@]+$/
                .test(emailValue) &&

            /^[6-9][0-9]{9}$/
                .test(mobileValue) &&

            terms.checked

        );

    }

    // ======================================
    // GET ENTERED OTP
    // ======================================

    function getOtp() {

        return Array.from(otpInputs)

            .map(input => input.value)

            .join("");

    }

    // ======================================
    // UPDATE BUTTON STATES
    // ======================================

    function updateButtons() {

        sendOtpBtn.disabled =

            busy ||

            currentStage !== "DETAILS" ||

            !validateDetails();

        verifyOtpBtn.disabled =

            busy ||

            currentStage !== "OTP" ||

            Date.now() >= otpDeadline ||

            !/^[0-9]{6}$/.test(getOtp());

        resendOtpBtn.disabled =

            busy ||

            currentStage !== "OTP" ||

            Date.now() < resendDeadline ||

            Date.now() >= otpDeadline;

        otpInputs.forEach(input => {

            input.disabled =

                busy ||

                currentStage !== "OTP";

        });

    }

    // ======================================
    // SET LOADING STATE
    // ======================================

    function setBusy(value) {

        busy = value;

        updateButtons();

        updateEmailButtons();

    }

    // ======================================
    // LOCK USER DETAILS
    // ======================================

    function lockDetails(locked) {

        fullName.readOnly = locked;

        email.readOnly = locked;

        mobile.readOnly = locked;

        terms.disabled = locked;

    }

    // ======================================
    // CLEAR OTP INPUTS
    // ======================================

    function clearOtp() {

        otpInputs.forEach(input => {

            input.value = "";

        });

        updateButtons();

    }

    // ======================================
    // STOP OTP COUNTDOWN
    // ======================================

    function stopCountdown() {

        if (countdownInterval !== null) {

            clearInterval(countdownInterval);

            countdownInterval = null;

        }

    }

    // ======================================
    // FORMAT COUNTDOWN TIME
    // ======================================

    function formatTime(seconds) {

        const minutes = Math.floor(seconds / 60);

        const remaining = seconds % 60;

        return (

            String(minutes).padStart(2, "0") +

            ":" +

            String(remaining).padStart(2, "0")

        );

    }

    // ======================================
    // RESET LOGIN PROCESS
    // ======================================

    function resetLogin() {

        stopCountdown();

        stopEmailTimer();

        challengeId = null;

        registeredMobile = null;

        otpDeadline = 0;

        resendDeadline = 0;

        currentStage = "DETAILS";

        otpSection.hidden = true;

        emailVerificationSection.hidden = true;

        sendOtpBtn.hidden = false;

        sendOtpBtn.textContent = "Send OTP";

        lockDetails(false);

        clearOtp();

        updateButtons();

    }

    // ======================================
    // OTP COUNTDOWN TIMER
    // ======================================

    function startCountdown(seconds = 60) {

        stopCountdown();

        resendDeadline = Date.now() + seconds * 1000;

        function tick() {

            if (currentStage !== "OTP") {

                stopCountdown();

                return;

            }

            const otpRemaining = Math.max(

                0,

                Math.ceil(
                    (otpDeadline - Date.now()) / 1000
                )

            );

            const resendRemaining = Math.max(

                0,

                Math.ceil(
                    (resendDeadline - Date.now()) / 1000
                )

            );

            if (otpRemaining <= 0 && !busy) {

                resetLogin();

                showMessage(
                    "OTP expired. Please request a new OTP.",
                    "error"
                );

                return;

            }

            timer.textContent =

                `OTP expires in ${formatTime(otpRemaining)}` +

                (
                    resendRemaining > 0

                        ? ` | Resend in ${formatTime(resendRemaining)}`

                        : " | Resend available"
                );

            updateButtons();

        }

        tick();

        countdownInterval = setInterval(tick, 1000);

    }

    // ======================================
    // SEND MOBILE OTP
    // ======================================

    async function sendOtp() {

        if (busy || currentStage !== "DETAILS") {

            return;

        }

        if (!validateDetails()) {

            showMessage(
                "Enter valid details and accept the terms.",
                "error"
            );

            return;

        }

        setBusy(true);

        lockDetails(true);

        sendOtpBtn.textContent = "Sending OTP...";

        showMessage(
            "Requesting mobile verification...",
            "info"
        );

        try {

            const data = await apiRequest(

                "/send-otp",

                {

                    fullName: fullName.value.trim(),

                    email: email.value.trim(),

                    mobile: "+91" + mobile.value.trim(),

                    termsAccepted: terms.checked

                }

            );

            if (
                typeof data.challengeId !== "string" ||
                !data.challengeId
            ) {

                throw new Error(
                    "Invalid verification challenge."
                );

            }

            challengeId = data.challengeId;

            registeredMobile =
                "+91" + mobile.value.trim();

            otpDeadline = Date.now() +

                (Number(data.expiresIn) || 300) * 1000;

            currentStage = "OTP";

            otpSection.hidden = false;

            sendOtpBtn.hidden = true;

            clearOtp();

            startCountdown(
                Number(data.resendAfter) || 60
            );

            showMessage(
                "OTP requested. Check your mobile messages.",
                "success"
            );

        } catch (error) {

            lockDetails(false);

            showMessage(error.message, "error");

        } finally {

            sendOtpBtn.textContent = "Send OTP";

            setBusy(false);

            if (currentStage === "OTP") {

                otpInputs[0]?.focus();

            }

        }

    }

    // ======================================
    // RESEND MOBILE OTP
    // ======================================

    async function resendOtp() {

        if (

            busy ||

            currentStage !== "OTP" ||

            !challengeId ||

            Date.now() < resendDeadline ||

            Date.now() >= otpDeadline

        ) {

            return;

        }

        setBusy(true);

        showMessage(
            "Requesting another OTP...",
            "info"
        );

        try {

            const data = await apiRequest(

                "/resend-otp",

                {

                    mobile: registeredMobile,

                    challengeId: challengeId

                }

            );

            challengeId =
                data.challengeId || challengeId;

            clearOtp();

            // Resending does not extend the original
            // backend challenge expiration time.

            startCountdown(
                Number(data.resendAfter) || 60
            );

            showMessage(
                "OTP requested again. Check your mobile.",
                "success"
            );

        } catch (error) {

            showMessage(error.message, "error");

        } finally {

            setBusy(false);

            otpInputs[0]?.focus();

        }

    }

    // ======================================
    // VERIFY MOBILE OTP
    // ======================================

    async function verifyOtp() {

        if (

            busy ||

            currentStage !== "OTP" ||

            !challengeId

        ) {

            return;

        }

        const otp = getOtp();

        if (!/^[0-9]{6}$/.test(otp)) {

            showMessage(
                "Enter the complete 6-digit OTP.",
                "error"
            );

            return;

        }

        if (Date.now() >= otpDeadline) {

            resetLogin();

            showMessage(
                "OTP expired. Request a new OTP.",
                "error"
            );

            return;

        }

        setBusy(true);

        verifyOtpBtn.textContent = "Verifying...";

        try {

            const data = await apiRequest(

                "/verify-otp",

                {

                    mobile: registeredMobile,

                    challengeId: challengeId,

                    otp: otp

                }

            );

            stopCountdown();

            clearOtp();

            challengeId = null;

            // Existing verified user

            if (data.authenticated === true) {

                redirectToDashboard();

                return;

            }

            // New or unverified user

            if (data.emailVerificationRequired === true) {

                showEmailVerification(
                    data.emailSent === true
                );

                return;

            }

            resetLogin();

            showMessage(
                "Unexpected authentication response.",
                "error"
            );

        } catch (error) {

            clearOtp();

            const attempts =
                error.data?.attemptsRemaining;

            if (attempts === 0) {

                resetLogin();

                showMessage(
                    "OTP attempt limit reached. Try again later.",
                    "error"
                );

            } else {

                showMessage(

                    error.message +

                    (
                        Number.isInteger(attempts)

                            ? ` Attempts remaining: ${attempts}.`

                            : ""
                    ),

                    "error"

                );

            }

        } finally {

            verifyOtpBtn.textContent = "Verify OTP";

            if (currentStage !== "AUTHENTICATED") {

                setBusy(false);

            }

            if (currentStage === "OTP") {

                otpInputs[0]?.focus();

            }

        }

    }

    // ======================================
    // CREATE EMAIL VERIFICATION UI
    // ======================================

    const emailVerificationSection =
        document.createElement("section");

    emailVerificationSection.id =
        "emailVerificationSection";

    emailVerificationSection.className =
        "email-verification-section";

    emailVerificationSection.hidden = true;

    emailVerificationSection.innerHTML = `

        <h2>Email Verification Required</h2>

        <p id="emailVerificationDescription">

            Please check your registered email address
            and open the verification link.

        </p>

        <button
            type="button"
            id="completeLoginBtn">

            I Have Verified My Email

        </button>

        <button
            type="button"
            id="resendEmailBtn">

            Resend Verification Email

        </button>

        <p id="emailTimer"
           role="status"></p>

        <button
            type="button"
            id="restartLoginBtn">

            Back to Login

        </button>

    `;

    otpSection.insertAdjacentElement(

        "afterend",

        emailVerificationSection

    );

    const completeLoginBtn =
        document.getElementById("completeLoginBtn");

    const resendEmailBtn =
        document.getElementById("resendEmailBtn");

    const restartLoginBtn =
        document.getElementById("restartLoginBtn");

    const emailTimerText =
        document.getElementById("emailTimer");

    const emailDescription =
        document.getElementById(
            "emailVerificationDescription"
        );

    // ======================================
    // DISPLAY EMAIL VERIFICATION
    // ======================================

    function showEmailVerification(emailSent) {

        currentStage = "EMAIL";

        otpSection.hidden = true;

        sendOtpBtn.hidden = true;

        emailVerificationSection.hidden = false;

        emailDescription.textContent = emailSent

            ? "Open the verification link sent to your registered email address. Then return here."

            : "The email could not be sent or a recent request already exists. Check your inbox or request another link.";

        showMessage(

            emailSent

                ? "Mobile verified. Complete email verification."

                : "Mobile verified. Email verification is pending.",

            emailSent ? "success" : "info"

        );

        startEmailTimer(60);

    }

    // ======================================
    // UPDATE EMAIL BUTTON STATES
    // ======================================

    function updateEmailButtons() {

        const inactive =

            busy || currentStage !== "EMAIL";

        completeLoginBtn.disabled = inactive;

        restartLoginBtn.disabled = inactive;

        resendEmailBtn.disabled =

            inactive ||

            Date.now() < emailResendDeadline;

    }

    // ======================================
    // STOP EMAIL RESEND TIMER
    // ======================================

    function stopEmailTimer() {

        if (emailTimer !== null) {

            clearInterval(emailTimer);

            emailTimer = null;

        }

    }

    // ======================================
    // EMAIL RESEND COUNTDOWN
    // ======================================

    function startEmailTimer(seconds = 60) {

        stopEmailTimer();

        emailResendDeadline =

            Date.now() + seconds * 1000;

        function tick() {

            const remaining = Math.max(

                0,

                Math.ceil(

                    (emailResendDeadline - Date.now())

                    / 1000

                )

            );

            if (remaining <= 0) {

                stopEmailTimer();

                emailTimerText.textContent =

                    "You can request another email.";

            } else {

                emailTimerText.textContent =

                    `Resend available in ${formatTime(remaining)}`;

            }

            updateEmailButtons();

        }

        tick();

        emailTimer = setInterval(tick, 1000);

    }

    // ======================================
    // RESEND EMAIL VERIFICATION LINK
    // ======================================

    async function resendEmail() {

        if (

            busy ||

            currentStage !== "EMAIL" ||

            Date.now() < emailResendDeadline

        ) {

            return;

        }

        setBusy(true);

        resendEmailBtn.textContent = "Sending Email...";

        try {

            const data = await apiRequest(
                "/resend-email"
            );

            showMessage(

                data.message ||
                "Verification email requested.",

                "success"

            );

            startEmailTimer(60);

        } catch (error) {

            showMessage(error.message, "error");

            if (error.status === 429) {

                startEmailTimer(60);

            }

        } finally {

            resendEmailBtn.textContent =
                "Resend Verification Email";

            setBusy(false);

        }

    }

    // ======================================
    // COMPLETE LOGIN AFTER EMAIL VERIFICATION
    // ======================================

    async function completeLogin() {

        if (busy || currentStage !== "EMAIL") {

            return;

        }

        setBusy(true);

        completeLoginBtn.textContent = "Checking...";

        try {

            const data = await apiRequest(
                "/complete-login"
            );

            if (data.authenticated === true) {

                redirectToDashboard();

            } else {

                showMessage(
                    "Email verification is incomplete.",
                    "error"
                );

            }

        } catch (error) {

            showMessage(error.message, "error");

        } finally {

            completeLoginBtn.textContent =
                "I Have Verified My Email";

            if (currentStage !== "AUTHENTICATED") {

                setBusy(false);

            }

        }

    }

    // ======================================
    // SECURE DASHBOARD REDIRECTION
    // ======================================

    function redirectToDashboard() {

        currentStage = "AUTHENTICATED";

        stopCountdown();

        stopEmailTimer();

        clearOtp();

        setBusy(true);

        showMessage(
            "Login successful. Opening your dashboard...",
            "success"
        );

        setTimeout(() => {

            window.location.replace(
                "/dashboard.html"
            );

        }, 1000);

    }

    // ======================================
    // AUTOMATIC OTP INPUT NAVIGATION
    // ======================================

    otpInputs.forEach((input, index) => {

        input.addEventListener("input", () => {

            input.value = input.value

                .replace(/[^0-9]/g, "")

                .slice(0, 1);

            if (

                input.value &&

                index < otpInputs.length - 1

            ) {

                otpInputs[index + 1].focus();

            }

            updateButtons();

        });

        input.addEventListener("keydown", event => {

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

                otpInputs[index - 1].focus();

            }

            if (

                event.key === "ArrowRight" &&

                index < otpInputs.length - 1

            ) {

                otpInputs[index + 1].focus();

            }

        });

        // Paste complete six-digit OTP

        input.addEventListener("paste", event => {

            event.preventDefault();

            const pastedOtp =

                event.clipboardData

                    .getData("text")

                    .replace(/[^0-9]/g, "")

                    .slice(0, 6);

            if (pastedOtp.length === 6) {

                otpInputs.forEach((field, position) => {

                    field.value = pastedOtp[position];

                });

                otpInputs[5]?.focus();

                updateButtons();

            }

        });

    });

    // ======================================
    // USER INPUT EVENT LISTENERS
    // ======================================

    fullName.addEventListener(
        "input",
        updateButtons
    );

    email.addEventListener(
        "input",
        updateButtons
    );

    mobile.addEventListener("input", () => {

        mobile.value = mobile.value

            .replace(/[^0-9]/g, "")

            .slice(0, 10);

        updateButtons();

    });

    terms.addEventListener(
        "change",
        updateButtons
    );

    // ======================================
    // BUTTON EVENT LISTENERS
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
        resendEmail
    );

    completeLoginBtn.addEventListener(
        "click",
        completeLogin
    );

    restartLoginBtn.addEventListener("click", () => {

        resetLogin();

        showMessage(
            "Enter your details to login again.",
            "info"
        );

    });

    // ======================================
    // FORM SUBMISSION HANDLING
    // ======================================

    loginForm.addEventListener("submit", event => {

        event.preventDefault();

        if (busy) {

            return;

        }

        if (currentStage === "DETAILS") {

            sendOtp();

        } else if (currentStage === "OTP") {

            verifyOtp();

        } else if (currentStage === "EMAIL") {

            completeLogin();

        }

    });

    // ======================================
    // INITIALIZE AUTHENTICATION SYSTEM
    // ======================================

    otpSection.hidden = true;

    emailVerificationSection.hidden = true;

    updateButtons();

    updateEmailButtons();

    loadCsrfToken().catch(() => {

        showMessage(
            "Unable to connect to authentication server.",
            "error"
        );

    });

});

// ==========================================
// END OF NEXA BANK AUTHENTICATION SYSTEM
// ==========================================
