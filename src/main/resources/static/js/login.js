
// ==========================================
// NEXA BANK - MOBILE SMS OTP AUTHENTICATION
// ==========================================

"use strict";

// ==========================================
// HTML ELEMENTS
// ==========================================

const loginForm = document.getElementById("loginForm");

const fullName = document.getElementById("fullName");
const email = document.getElementById("email");
const mobile = document.getElementById("mobile");
const terms = document.getElementById("terms");

const sendOtpBtn = document.getElementById("sendOtpBtn");
const verifyOtpBtn = document.getElementById("verifyOtpBtn");
const resendOtpBtn = document.getElementById("resendOtpBtn");

const otpSection = document.getElementById("otpSection");
const otpInputs = document.querySelectorAll(".otp-input");

const timer = document.getElementById("timer");
const message = document.getElementById("message");

// ==========================================
// API ENDPOINTS
// ==========================================

const API = {
    SEND_OTP: "/api/auth/send-otp",
    VERIFY_OTP: "/api/auth/verify-otp",
    RESEND_OTP: "/api/auth/resend-otp"
};

// ==========================================
// APPLICATION STATE
// ==========================================

let countdown = null;
let remainingSeconds = 60;
let registeredMobile = "";
let challengeId = "";
let otpSent = false;
let busy = false;

// ==========================================
// MESSAGE HANDLING
// ==========================================

function showMessage(text, type = "info") {

    message.textContent = text;
    message.className = type;

}

function clearMessage() {

    message.textContent = "";
    message.className = "";

}

// ==========================================
// FORM VALIDATION
// ==========================================

function validateName() {

    return fullName.value.trim().length >= 2
        && fullName.value.trim().length <= 100;

}

function validateEmail() {

    return email.value.trim() !== ""
        && email.validity.valid;

}

function validateMobile() {

    const mobileRegex = /^[6-9][0-9]{9}$/;

    return mobileRegex.test(mobile.value.trim());

}

function validateForm() {

    return validateName()
        && validateEmail()
        && validateMobile()
        && terms.checked
        && loginForm.checkValidity();

}

// ==========================================
// BUTTON STATE
// ==========================================

function updateButtons() {

    sendOtpBtn.disabled =
        !validateForm() || otpSent || busy;

    verifyOtpBtn.disabled =
        !otpSent || getOtp().length !== 6 || busy;

    resendOtpBtn.disabled =
        !otpSent || remainingSeconds > 0 || busy;

}

function setBusy(value) {

    busy = value;
    updateButtons();

}

// ==========================================
// INPUT EVENT LISTENERS
// ==========================================

fullName.addEventListener("input", updateButtons);

email.addEventListener("input", updateButtons);

mobile.addEventListener("input", function () {

    mobile.value = mobile.value
        .replace(/\D/g, "")
        .slice(0, 10);

    updateButtons();

});

terms.addEventListener("change", updateButtons);

// Prevent Default Form Submission

loginForm.addEventListener("submit", function (event) {

    event.preventDefault();

});

// ==========================================
// API REQUEST FUNCTION
// ==========================================

async function apiRequest(url, data) {

    const response = await fetch(url, {

        method: "POST",

        headers: {
            "Content-Type": "application/json"
        },

        credentials: "same-origin",

        body: JSON.stringify(data)

    });

    const result = await response.json()
        .catch(() => ({}));

    if (!response.ok || result.success !== true) {

        throw new Error(
            result.message || "Something went wrong."
        );

    }

    return result;

}

// ==========================================
// SEND SMS OTP
// ==========================================

async function sendOtp() {

    if (busy || otpSent) {
        return;
    }

    if (!validateForm()) {

        loginForm.reportValidity();

        showMessage(
            "Please enter valid information.",
            "error"
        );

        return;

    }

    clearMessage();
    setBusy(true);

    sendOtpBtn.textContent = "Sending SMS OTP...";

    const userData = {

        fullName: fullName.value.trim(),
        email: email.value.trim(),
        mobile: "+91" + mobile.value.trim(),
        termsAccepted: terms.checked

    };

    lockUserDetails(true);

    try {

        const result = await apiRequest(
            API.SEND_OTP,
            userData
        );

        if (!result.challengeId) {
            throw new Error("Invalid server response.");
        }

        registeredMobile = userData.mobile;
        challengeId = result.challengeId;

        otpSent = true;

        otpSection.hidden = false;

        clearOtp();

        startCountdown();

        showMessage(
            "SMS OTP sent successfully to "
            + maskMobile(registeredMobile),
            "success"
        );

        otpInputs[0].focus();

    } catch (error) {

        lockUserDetails(false);

        showMessage(
            error.message || "Unable to send SMS OTP.",
            "error"
        );

    } finally {

        sendOtpBtn.textContent = otpSent
            ? "OTP Sent Successfully"
            : "Send SMS OTP";

        setBusy(false);

    }

}

// ==========================================
// MASK MOBILE NUMBER
// ==========================================

function maskMobile(number) {

    return "+91 ******" + number.slice(-4);

}

// ==========================================
// LOCK USER DETAILS AFTER SENDING OTP
// ==========================================

function lockUserDetails(locked) {

    fullName.readOnly = locked;
    email.readOnly = locked;
    mobile.readOnly = locked;
    terms.disabled = locked;

}

// ==========================================
// GET COMPLETE OTP
// ==========================================

function getOtp() {

    return Array.from(otpInputs)
        .map(input => input.value)
        .join("");

}

// ==========================================
// CLEAR OTP INPUTS
// ==========================================

function clearOtp() {

    otpInputs.forEach(input => {

        input.value = "";

    });

    updateButtons();

}

// ==========================================
// AUTOMATIC OTP INPUT FOCUS
// ==========================================

otpInputs.forEach((input, index) => {

    input.addEventListener("input", function () {

        input.value = input.value
            .replace(/\D/g, "")
            .slice(0, 1);

        if (
            input.value !== ""
            && index < otpInputs.length - 1
        ) {

            otpInputs[index + 1].focus();

        }

        updateButtons();

    });

    // Backspace and Arrow Navigation

    input.addEventListener("keydown", function (event) {

        if (
            event.key === "Backspace"
            && input.value === ""
            && index > 0
        ) {

            otpInputs[index - 1].focus();

        }

        if (event.key === "ArrowLeft" && index > 0) {

            otpInputs[index - 1].focus();

        }

        if (
            event.key === "ArrowRight"
            && index < otpInputs.length - 1
        ) {

            otpInputs[index + 1].focus();

        }

        if (
            event.key === "Enter"
            && getOtp().length === 6
        ) {

            event.preventDefault();
            verifyOtp();

        }

    });

    // OTP Copy-Paste Support

    input.addEventListener("paste", function (event) {

        event.preventDefault();

        const pastedOtp = event.clipboardData
            .getData("text")
            .replace(/\D/g, "")
            .slice(0, 6);

        if (pastedOtp.length === 0) {
            return;
        }

        clearOtp();

        pastedOtp.split("").forEach((digit, i) => {

            otpInputs[i].value = digit;

        });

        otpInputs[
            Math.min(pastedOtp.length, 5)
        ].focus();

        updateButtons();

    });

});

// ==========================================
// RESEND OTP COUNTDOWN
// ==========================================

function startCountdown() {

    clearInterval(countdown);

    remainingSeconds = 60;

    const deadline = Date.now() + 60000;

    function updateTimer() {

        remainingSeconds = Math.max(
            0,
            Math.ceil((deadline - Date.now()) / 1000)
        );

        if (remainingSeconds === 0) {

            clearInterval(countdown);

            timer.textContent = "Didn't receive OTP?";

        } else {

            const seconds = String(
                remainingSeconds % 60
            ).padStart(2, "0");

            const minutes = String(
                Math.floor(remainingSeconds / 60)
            ).padStart(2, "0");

            timer.textContent =
                "Resend OTP in "
                + minutes + ":" + seconds;

        }

        updateButtons();

    }

    updateTimer();

    countdown = setInterval(updateTimer, 1000);

}

// ==========================================
// RESEND SMS OTP
// ==========================================

async function resendOtp() {

    if (!otpSent || busy || remainingSeconds > 0) {
        return;
    }

    setBusy(true);
    clearMessage();

    resendOtpBtn.textContent = "Sending...";

    try {

        const result = await apiRequest(
            API.RESEND_OTP,
            {
                mobile: registeredMobile,
                challengeId: challengeId
            }
        );

        if (result.challengeId) {

            challengeId = result.challengeId;

        }

        clearOtp();

        startCountdown();

        showMessage(
            "A new SMS OTP has been requested.",
            "success"
        );

        otpInputs[0].focus();

    } catch (error) {

        showMessage(
            error.message || "Unable to resend OTP.",
            "error"
        );

    } finally {

        resendOtpBtn.textContent = "Resend OTP";

        setBusy(false);

    }

}

// ==========================================
// VERIFY MOBILE OTP
// ==========================================

async function verifyOtp() {

    if (!otpSent || busy) {
        return;
    }

    const otp = getOtp();

    if (!/^[0-9]{6}$/.test(otp)) {

        showMessage(
            "Please enter a valid 6-digit OTP.",
            "error"
        );

        return;

    }

    clearMessage();
    setBusy(true);

    verifyOtpBtn.textContent = "Verifying OTP...";

    otpInputs.forEach(input => {

        input.disabled = true;

    });

    let authenticated = false;

    try {

        await apiRequest(
            API.VERIFY_OTP,
            {
                mobile: registeredMobile,
                challengeId: challengeId,
                otp: otp
            }
        );

        authenticated = true;

        clearInterval(countdown);

        showMessage(
            "Login successful! Redirecting to Dashboard...",
            "success"
        );

        verifyOtpBtn.textContent = "Login Successful";

        // Redirect After Successful Authentication

        setTimeout(function () {

            window.location.replace("/dashboard.html");

        }, 1500);

    } catch (error) {

        showMessage(
            error.message || "OTP verification failed.",
            "error"
        );

        clearOtp();

    } finally {

        if (!authenticated) {

            otpInputs.forEach(input => {

                input.disabled = false;

            });

            verifyOtpBtn.textContent = "Verify & Login";

            setBusy(false);

            otpInputs[0].focus();

        }

    }

}

// ==========================================
// BUTTON CLICK EVENTS
// ==========================================

sendOtpBtn.addEventListener("click", sendOtp);

resendOtpBtn.addEventListener("click", resendOtp);

verifyOtpBtn.addEventListener("click", verifyOtp);

// ==========================================
// INITIALIZE LOGIN PAGE
// ==========================================

otpSection.hidden = true;

updateButtons();

// ==========================================
// END OF NEXA BANK LOGIN JAVASCRIPT
// ==========================================
