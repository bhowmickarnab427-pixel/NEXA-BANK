
// ==========================================
// NEXA BANK - EMAIL VERIFICATION SYSTEM
// ==========================================

"use strict";

document.addEventListener("DOMContentLoaded", () => {

    // ======================================
    // API CONFIGURATION
    // ======================================

    const API_BASE = "/api/auth";

    const REQUEST_TIMEOUT = 15000;

    const MAX_RETRIES = 3;

    // ======================================
    // DOM ELEMENTS
    // ======================================

    const confirmationState =
        document.getElementById("confirmationState");

    const loadingState =
        document.getElementById("loadingState");

    const successState =
        document.getElementById("successState");

    const errorState =
        document.getElementById("errorState");

    const verifyEmailBtn =
        document.getElementById("verifyEmailBtn");

    const retryVerificationBtn =
        document.getElementById("retryVerificationBtn");

    const verificationMessage =
        document.getElementById("verificationMessage");

    const errorTitle =
        document.getElementById("errorTitle");

    const errorMessage =
        document.getElementById("errorMessage");

    // ======================================
    // APPLICATION STATE
    // ======================================

    let userId = null;

    let verificationToken = null;

    let busy = false;

    let verified = false;

    let retryCount = 0;

    let currentState = "confirmation";

    // ======================================
    // CUSTOM API ERROR
    // ======================================

    class ApiError extends Error {

        constructor(message, status = 0) {

            super(message);

            this.name = "ApiError";

            this.status = status;

        }

    }

    // ======================================
    // DISPLAY VERIFICATION STATE
    // ======================================

    function showState(state) {

        currentState = state;

        confirmationState.hidden =
            state !== "confirmation";

        loadingState.hidden =
            state !== "loading";

        successState.hidden =
            state !== "success";

        errorState.hidden =
            state !== "error";

        updateButtons();

    }

    // ======================================
    // DISPLAY STATUS MESSAGE
    // ======================================

    function showMessage(text = "", type = "") {

        verificationMessage.textContent = text;

        verificationMessage.className =
            "verification-message";

        if (type) {

            verificationMessage.classList.add(type);

        }

    }

    // ======================================
    // UPDATE BUTTON STATES
    // ======================================

    function updateButtons() {

        verifyEmailBtn.disabled =

            busy ||

            verified ||

            !userId ||

            !verificationToken ||

            currentState !== "confirmation";

        retryVerificationBtn.disabled =

            busy ||

            verified ||

            !verificationToken ||

            retryCount >= MAX_RETRIES;

    }

    // ======================================
    // SECURE TOKEN EXTRACTION
    // ======================================

    function extractVerificationData() {

        // Expected email link:
        // verify-email.html#userId=1&token=TOKEN

        const fragment =
            window.location.hash.substring(1);

        const parameters =
            new URLSearchParams(fragment);

        const userIds =
            parameters.getAll("userId");

        const tokens =
            parameters.getAll("token");

        // Reject missing or duplicate parameters.

        if (
            userIds.length !== 1 ||
            tokens.length !== 1
        ) {

            return false;

        }

        const rawUserId = userIds[0];

        const rawToken = tokens[0];

        // Validate positive numeric user ID.

        if (!/^[1-9][0-9]*$/.test(rawUserId)) {

            return false;

        }

        const parsedUserId = Number(rawUserId);

        if (
            !Number.isSafeInteger(parsedUserId) ||
            parsedUserId <= 0
        ) {

            return false;

        }

        // Validate 32-byte Base64 URL-safe token.
        // Expected length: 43 characters.

        if (!/^[A-Za-z0-9_-]{43}$/.test(rawToken)) {

            return false;

        }

        userId = parsedUserId;

        verificationToken = rawToken;

        return true;

    }

    // ======================================
    // REMOVE TOKEN FROM BROWSER URL
    // ======================================

    function removeSensitiveUrlData() {

        try {

            window.history.replaceState(

                null,

                document.title,

                window.location.pathname

            );

        } catch (error) {

            // Do not log verification tokens.

            return false;

        }

        return true;

    }

    // ======================================
    // CLEAR SENSITIVE DATA FROM MEMORY
    // ======================================

    function clearSensitiveData() {

        userId = null;

        verificationToken = null;

        updateButtons();

    }

    // ======================================
    // FETCH WITH REQUEST TIMEOUT
    // ======================================

    async function fetchWithTimeout(url, options = {}) {

        const controller = new AbortController();

        const timeout = setTimeout(() => {

            controller.abort();

        }, REQUEST_TIMEOUT);

        try {

            const response = await fetch(url, {

                ...options,

                signal: controller.signal,

                credentials: "same-origin",

                cache: "no-store",

                redirect: "error",

                referrerPolicy: "no-referrer"

            });

            return response;

        } catch (error) {

            if (error.name === "AbortError") {

                throw new ApiError(

                    "The server took too long to respond.",

                    408

                );

            }

            throw new ApiError(

                "Unable to connect to the server. Check your internet connection.",

                0

            );

        } finally {

            clearTimeout(timeout);

        }

    }

    // ======================================
    // PARSE SERVER RESPONSE
    // ======================================

    async function parseResponse(response) {

        const contentType =
            response.headers.get("Content-Type") || "";

        if (!contentType.includes("application/json")) {

            throw new ApiError(

                "Unexpected server response.",

                response.ok ? 502 : response.status

            );

        }

        try {

            return await response.json();

        } catch (error) {

            throw new ApiError(

                "Invalid server response.",

                response.ok ? 502 : response.status

            );

        }

    }

    // ======================================
    // FETCH CSRF TOKEN
    // ======================================

    async function loadCsrfToken() {

        const response = await fetchWithTimeout(

            `${API_BASE}/csrf`,

            {

                method: "GET",

                headers: {

                    "Accept": "application/json"

                }

            }

        );

        if (!response.ok) {

            throw new ApiError(

                "Unable to initialize the security token.",

                response.status

            );

        }

        const data = await parseResponse(response);

        if (

            typeof data.token !== "string" ||

            !data.token ||

            typeof data.headerName !== "string" ||

            !data.headerName

        ) {

            throw new ApiError(

                "Invalid security configuration.",

                502

            );

        }

        return {

            token: data.token,

            headerName: data.headerName

        };

    }

    // ======================================
    // EMAIL VERIFICATION API
    // ======================================

    async function verifyEmailRequest() {

        // Fetch a fresh CSRF token before POST.

        const csrf = await loadCsrfToken();

        const response = await fetchWithTimeout(

            `${API_BASE}/verify-email`,

            {

                method: "POST",

                headers: {

                    "Accept": "application/json",

                    "Content-Type": "application/json",

                    [csrf.headerName]: csrf.token

                },

                body: JSON.stringify({

                    userId: userId,

                    token: verificationToken

                })

            }

        );

        if (!response.ok) {

            throw new ApiError(

                "Email verification request failed.",

                response.status

            );

        }

        const data = await parseResponse(response);

        if (data.success !== true) {

            throw new ApiError(

                "The verification link is invalid, expired or already used.",

                400

            );

        }

        return data;

    }

    // ======================================
    // DISPLAY SUCCESS STATE
    // ======================================

    function handleSuccess() {

        verified = true;

        busy = false;

        clearSensitiveData();

        retryVerificationBtn.hidden = true;

        showState("success");

        showMessage(

            "Email verification completed successfully.",

            "success"

        );

        document.title =
            "Email Verified | NEXA BANK";

        // Do not automatically authenticate.
        // The original login session must complete login.

    }

    // ======================================
    // DISPLAY ERROR STATE
    // ======================================

    function displayError(title, message, retryAllowed) {

        errorTitle.textContent = title;

        errorMessage.textContent = message;

        busy = false;

        const canRetry =

            retryAllowed &&

            retryCount < MAX_RETRIES &&

            verificationToken !== null;

        retryVerificationBtn.hidden = !canRetry;

        if (!canRetry) {

            clearSensitiveData();

        }

        showState("error");

        showMessage("", "");

        document.title =
            "Verification Failed | NEXA BANK";

    }

    // ======================================
    // ADVANCED ERROR HANDLING
    // ======================================

    function handleVerificationError(error) {

        const status = error.status || 0;

        // Invalid, expired or already used token.

        if (
            status === 400 ||
            status === 404 ||
            status === 409 ||
            status === 410 ||
            status === 422
        ) {

            displayError(

                "Invalid Verification Link",

                "This link may be invalid, expired or already used. Return to your original login tab to check verification or request a new email.",

                false

            );

            return;

        }

        // Authentication or security error.

        if (status === 401 || status === 403) {

            displayError(

                "Security Verification Failed",

                "Your security session could not be validated. Please try again.",

                true

            );

            return;

        }

        // Backend rate limit.

        if (status === 429) {

            displayError(

                "Too Many Requests",

                "Too many verification requests. Wait before requesting a new verification link.",

                false

            );

            return;

        }

        // Network error or timeout.

        if (status === 0 || status === 408) {

            displayError(

                "Connection Interrupted",

                "The verification result could not be confirmed. Try again or check your original login session.",

                true

            );

            return;

        }

        // Server error.

        if (status >= 500) {

            displayError(

                "Server Temporarily Unavailable",

                "We could not confirm your verification result. Please try again later.",

                true

            );

            return;

        }

        // Unknown error.

        displayError(

            "Verification Failed",

            "Email verification could not be completed. Please request a new verification link.",

            false

        );

    }

    // ======================================
    // MAIN EMAIL VERIFICATION PROCESS
    // ======================================

    async function verifyEmail() {

        // Prevent duplicate verification requests.

        if (busy || verified) {

            return;

        }

        if (!userId || !verificationToken) {

            displayError(

                "Missing Verification Data",

                "The verification link is incomplete. Please request a new email.",

                false

            );

            return;

        }

        busy = true;

        retryVerificationBtn.hidden = true;

        showMessage("", "");

        showState("loading");

        try {

            await verifyEmailRequest();

            handleSuccess();

        } catch (error) {

            handleVerificationError(error);

        } finally {

            busy = false;

            updateButtons();

        }

    }

    // ======================================
    // RETRY VERIFICATION
    // ======================================

    async function retryVerification() {

        if (busy || verified) {

            return;

        }

        if (retryCount >= MAX_RETRIES) {

            displayError(

                "Retry Limit Reached",

                "Please return to your login page and request a new verification email.",

                false

            );

            return;

        }

        if (!verificationToken || !userId) {

            displayError(

                "Verification Link Unavailable",

                "Please reopen the original email link or request a new one.",

                false

            );

            return;

        }

        retryCount++;

        await verifyEmail();

    }

    // ======================================
    // BUTTON EVENT LISTENERS
    // ======================================

    verifyEmailBtn.addEventListener(

        "click",

        verifyEmail

    );

    retryVerificationBtn.addEventListener(

        "click",

        retryVerification

    );

    // ======================================
    // CLEAR DATA WHEN LEAVING PAGE
    // ======================================

    window.addEventListener("pagehide", () => {

        clearSensitiveData();

    });

    // ======================================
    // HANDLE RESTORED BROWSER PAGE
    // ======================================

    window.addEventListener("pageshow", event => {

        if (event.persisted && !verified) {

            displayError(

                "Verification Session Ended",

                "Please reopen your original email verification link.",

                false

            );

        }

    });

    // ======================================
    // INITIALIZE EMAIL VERIFICATION
    // ======================================

    function initializeVerification() {

        showMessage("", "");

        retryVerificationBtn.hidden = true;

        verifyEmailBtn.disabled = true;

        // Extract token before removing URL fragment.

        const validData = extractVerificationData();

        const urlCleaned = removeSensitiveUrlData();

        if (!urlCleaned) {

            displayError(

                "Security Initialization Failed",

                "Please reopen the verification link in a supported browser.",

                false

            );

            return;

        }

        if (!validData) {

            displayError(

                "Invalid Verification Link",

                "The verification link is missing or malformed. Please request a new verification email.",

                false

            );

            return;

        }

        showState("confirmation");

        showMessage(

            "Verification link loaded. Confirm your email address to continue.",

            "info"

        );

        updateButtons();

        // Verification only begins after user confirmation.

    }

    // ======================================
    // START APPLICATION
    // ======================================

    initializeVerification();

});

// ==========================================
// END OF NEXA BANK EMAIL VERIFICATION SYSTEM
// ==========================================
