
"use strict";

// ==========================================
// NEXA BANK - SECURE EMAIL VERIFICATION
// ==========================================

document.addEventListener("DOMContentLoaded", () => {

    // ======================================
    // 1. APPLICATION CONFIGURATION
    // ======================================

    const CONFIG = Object.freeze({
        API_BASE: "/api/auth",
        TOKEN_LENGTH: 43,
        REQUEST_TIMEOUT: 30000,
        MAX_RETRIES: 3,
        RETRY_COOLDOWN: 5
    });

    // ======================================
    // 2. VERIFICATION STATES
    // ======================================

    const STATES = Object.freeze({
        CONFIRMATION: "CONFIRMATION",
        LOADING: "LOADING",
        SUCCESS: "SUCCESS",
        ERROR: "ERROR"
    });

    // ======================================
    // 3. DOM ELEMENTS
    // ======================================

    const verificationCard =
        document.getElementById("verificationCard");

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

    const errorTitle =
        document.getElementById("errorTitle");

    const errorMessage =
        document.getElementById("errorMessage");

    const verificationMessage =
        document.getElementById("verificationMessage");

    // ======================================
    // 4. APPLICATION STATE
    // ======================================

    let userId = null;

    let verificationToken = null;

    let busy = false;

    let verified = false;

    let retryCount = 0;

    let retryAllowed = false;

    let retryDeadline = 0;

    let retryInterval = null;

    let activeController = null;

    let pageLeaving = false;

    let currentState = STATES.CONFIRMATION;

    // ======================================
    // 5. CUSTOM API ERROR
    // ======================================

    class ApiError extends Error {

        constructor(
            message,
            status = 0,
            data = {},
            stage = "UNKNOWN"
        ) {

            super(message);

            this.name = "ApiError";

            this.status = status;

            this.data = data;

            this.stage = stage;

        }

    }

    // ======================================
    // 6. SECURE URL FRAGMENT EXTRACTION
    // ======================================

    function extractVerificationData() {

        const fragment =
            window.location.hash.substring(1);

        if (!fragment || fragment.length > 512) {

            return null;

        }

        const params =
            new URLSearchParams(fragment);

        const userIds =
            params.getAll("userId");

        const tokens =
            params.getAll("token");

        // Reject missing or duplicate parameters.

        if (
            userIds.length !== 1 ||
            tokens.length !== 1
        ) {

            return null;

        }

        const rawUserId = userIds[0];

        const rawToken = tokens[0];

        if (!/^[1-9][0-9]{0,15}$/.test(rawUserId)) {

            return null;

        }

        const parsedUserId =
            Number(rawUserId);

        if (
            !Number.isSafeInteger(parsedUserId) ||
            parsedUserId <= 0
        ) {

            return null;

        }

        if (
            rawToken.length !== CONFIG.TOKEN_LENGTH ||
            !/^[A-Za-z0-9_-]{43}$/.test(rawToken)
        ) {

            return null;

        }

        return {
            userId: parsedUserId,
            token: rawToken
        };

    }

    // ======================================
    // 7. REMOVE SENSITIVE URL INFORMATION
    // ======================================

    function removeSensitiveUrlData() {

        try {

            // Remove both fragment and query string
            // without reloading the current page.

            window.history.replaceState(
                null,
                document.title,
                window.location.pathname
            );

            return (
                window.location.hash === "" &&
                window.location.search === ""
            );

        } catch {

            return false;

        }

    }

    // ======================================
    // 8. CLEAR SENSITIVE APPLICATION DATA
    // ======================================

    function clearSensitiveData() {

        userId = null;

        verificationToken = null;

    }

    function hasValidVerificationData() {

        return (
            Number.isSafeInteger(userId) &&
            userId > 0 &&
            typeof verificationToken === "string" &&
            /^[A-Za-z0-9_-]{43}$/
                .test(verificationToken)
        );

    }

    // ======================================
    // 9. EXTRACT AND CLEAN URL IMMEDIATELY
    // ======================================

    let initialData =
        extractVerificationData();

    const urlCleaned =
        removeSensitiveUrlData();

    // ======================================
    // 10. VALIDATE REQUIRED HTML ELEMENTS
    // ======================================

    if (
        !verificationCard ||
        !confirmationState ||
        !loadingState ||
        !successState ||
        !errorState ||
        !verifyEmailBtn ||
        !retryVerificationBtn ||
        !errorTitle ||
        !errorMessage ||
        !verificationMessage
    ) {

        initialData = null;

        clearSensitiveData();

        console.error(
            "NEXA BANK verification interface is incomplete."
        );

        return;

    }

    // ======================================
    // 11. MESSAGE MANAGEMENT
    // ======================================

    function showMessage(
        text,
        type = "info"
    ) {

        verificationMessage.textContent = text;

        verificationMessage.classList.remove(
            "success",
            "error",
            "info"
        );

        verificationMessage.classList.add(type);

    }

    function clearMessage() {

        verificationMessage.textContent = "";

        verificationMessage.classList.remove(
            "success",
            "error",
            "info"
        );

    }

    // ======================================
    // 12. RETRY COUNTDOWN
    // ======================================

    function remainingRetrySeconds() {

        return Math.max(
            0,
            Math.ceil(
                (retryDeadline - Date.now()) / 1000
            )
        );

    }

    function stopRetryCountdown() {

        if (retryInterval !== null) {

            clearInterval(retryInterval);

            retryInterval = null;

        }

    }

    function updateRetryCountdown() {

        const remaining =
            remainingRetrySeconds();

        retryVerificationBtn.textContent =
            remaining > 0
                ? `Try Again (${remaining}s)`
                : "Try Again";

        updateButtons();

        if (remaining === 0) {

            stopRetryCountdown();

        }

    }

    function startRetryCountdown() {

        stopRetryCountdown();

        retryDeadline =
            Date.now() +
            CONFIG.RETRY_COOLDOWN * 1000;

        retryInterval = setInterval(
            updateRetryCountdown,
            1000
        );

        updateRetryCountdown();

    }

    // ======================================
    // 13. UPDATE BUTTON STATES
    // ======================================

    function updateButtons() {

        verifyEmailBtn.disabled =
            busy ||
            verified ||
            pageLeaving ||
            currentState !== STATES.CONFIRMATION ||
            !hasValidVerificationData();

        const canRetry =
            retryAllowed &&
            retryCount < CONFIG.MAX_RETRIES &&
            hasValidVerificationData() &&
            !verified &&
            !pageLeaving;

        retryVerificationBtn.hidden =
            currentState !== STATES.ERROR ||
            !canRetry;

        retryVerificationBtn.disabled =
            busy ||
            !canRetry ||
            remainingRetrySeconds() > 0;

        verificationCard.setAttribute(
            "aria-busy",
            String(busy)
        );

    }

    // ======================================
    // 14. CHANGE VERIFICATION STATE
    // ======================================

    function showState(state) {

        currentState = state;

        confirmationState.hidden =
            state !== STATES.CONFIRMATION;

        loadingState.hidden =
            state !== STATES.LOADING;

        successState.hidden =
            state !== STATES.SUCCESS;

        errorState.hidden =
            state !== STATES.ERROR;

        updateButtons();

    }

    // ======================================
    // 15. LOADING STATE MANAGEMENT
    // ======================================

    function setBusy(value) {

        busy = value;

        updateButtons();

    }

    // ======================================
    // 16. SECURE FETCH WITH TIMEOUT
    // ======================================

    async function requestJson(
        url,
        options = {},
        stage = "UNKNOWN"
    ) {

        const controller =
            new AbortController();

        activeController = controller;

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
                !contentType.toLowerCase()
                    .includes("application/json")
            ) {

                throw new ApiError(
                    "Unexpected server response.",
                    response.status,
                    {},
                    stage
                );

            }

            // Timeout remains active while reading
            // the complete response body.

            const data = await response.json();

            if (
                !data ||
                typeof data !== "object" ||
                Array.isArray(data)
            ) {

                throw new ApiError(
                    "Invalid server response.",
                    response.status,
                    {},
                    stage
                );

            }

            if (
                !response.ok ||
                data.success !== true
            ) {

                throw new ApiError(
                    typeof data.message === "string"
                        ? data.message
                        : "Verification request failed.",
                    response.status,
                    data,
                    stage
                );

            }

            return data;

        } catch (error) {

            if (error instanceof ApiError) {

                throw error;

            }

            if (error.name === "AbortError") {

                throw new ApiError(
                    "The request timed out.",
                    408,
                    {},
                    stage
                );

            }

            throw new ApiError(
                "Unable to communicate with NEXA BANK.",
                0,
                {},
                stage
            );

        } finally {

            clearTimeout(timeout);

            if (activeController === controller) {

                activeController = null;

            }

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
            },

            "CSRF"

        );

        if (
            typeof data.token !== "string" ||
            data.token.length === 0 ||
            data.headerName !== "X-CSRF-TOKEN"
        ) {

            throw new ApiError(
                "Unable to initialize security token.",
                0,
                {},
                "CSRF"
            );

        }

        return {
            token: data.token,
            headerName: data.headerName
        };

    }

    // ======================================
    // 18. EMAIL VERIFICATION REST API
    // ======================================

    async function verifyEmailRequest() {

        if (!hasValidVerificationData()) {

            throw new ApiError(
                "Invalid verification information.",
                400,
                {},
                "LOCAL"
            );

        }

        const csrf =
            await loadCsrfToken();

        if (
            pageLeaving ||
            !hasValidVerificationData()
        ) {

            throw new ApiError(
                "Verification request cancelled.",
                400,
                {},
                "LOCAL"
            );

        }

        // Send the original token only to the
        // same-origin verification API.

        return requestJson(

            `${CONFIG.API_BASE}/verify-email`,

            {
                method: "POST",

                headers: {
                    "Accept": "application/json",
                    "Content-Type": "application/json",
                    [csrf.headerName]: csrf.token
                },

                body: JSON.stringify({
                    userId,
                    token: verificationToken
                })
            },

            "VERIFY"

        );

    }

    // ======================================
    // 19. SUCCESSFUL EMAIL VERIFICATION
    // ======================================

    function handleSuccess() {

        verified = true;

        retryAllowed = false;

        stopRetryCountdown();

        clearSensitiveData();

        clearMessage();

        showState(STATES.SUCCESS);

        showMessage(
            "Email verified successfully. Return to your original login tab and complete your login.",
            "success"
        );

        // IMPORTANT:
        // Email verification alone must never
        // create an authenticated session.
        //
        // Do not automatically redirect
        // to the protected dashboard.

    }

    // ======================================
    // 20. DISPLAY VERIFICATION ERROR
    // ======================================

    function displayError(
        title,
        description,
        allowRetry = false
    ) {

        stopRetryCountdown();

        retryAllowed =
            allowRetry &&
            retryCount < CONFIG.MAX_RETRIES &&
            hasValidVerificationData();

        errorTitle.textContent = title;

        errorMessage.textContent = description;

        clearMessage();

        if (!retryAllowed) {

            clearSensitiveData();

        }

        showState(STATES.ERROR);

        if (retryAllowed) {

            startRetryCountdown();

        }

    }

    // ======================================
    // 21. CENTRALIZED ERROR HANDLING
    // ======================================

    function handleApiError(error) {

        if (pageLeaving) {

            return;

        }

        const status =
            error.status || 0;

        const stage =
            error.stage || "UNKNOWN";

        // ----------------------------------
        // Rate limit protection
        // ----------------------------------

        if (status === 429) {

            displayError(
                "Too Many Requests",
                "Please wait before trying again. Return to your original login tab if you need another verification email.",
                false
            );

            return;

        }

        // ----------------------------------
        // CSRF initialization failure
        // ----------------------------------

        if (stage === "CSRF") {

            displayError(
                "Security Initialization Failed",
                "The verification request has not been submitted. Check your connection and try again.",
                true
            );

            return;

        }

        // ----------------------------------
        // Invalid or consumed token
        // ----------------------------------

        if (
            status === 400 ||
            status === 404 ||
            status === 409 ||
            status === 410 ||
            status === 422
        ) {

            displayError(
                "Verification Link Unavailable",
                "This link may be invalid, expired, revoked or already used. If you previously verified your email, try completing login in your original login tab.",
                false
            );

            return;

        }

        // ----------------------------------
        // Authentication or CSRF failure
        // ----------------------------------

        if (
            status === 401 ||
            status === 403
        ) {

            displayError(
                "Security Validation Failed",
                "The request was rejected. Try again to obtain a fresh security token.",
                true
            );

            return;

        }

        // ----------------------------------
        // Uncertain verification result
        // ----------------------------------

        if (
            status === 0 ||
            status === 408 ||
            status >= 500 ||
            (status >= 200 && status < 300)
        ) {

            displayError(
                "Verification Status Uncertain",
                "The server may have completed your verification. First return to your original login tab and select I Have Verified My Email. If verification is still required, you may retry here.",
                true
            );

            return;

        }

        // ----------------------------------
        // Unexpected failure
        // ----------------------------------

        displayError(
            "Verification Failed",
            "Unable to complete email verification. Return to your original login tab and request a new verification email.",
            false
        );

    }

    // ======================================
    // 22. VERIFY EMAIL ADDRESS
    // ======================================

    async function verifyEmail() {

        if (
            busy ||
            verified ||
            pageLeaving ||
            !hasValidVerificationData()
        ) {

            return;

        }

        setBusy(true);

        stopRetryCountdown();

        clearMessage();

        showState(STATES.LOADING);

        try {

            const data =
                await verifyEmailRequest();

            if (pageLeaving) {

                return;

            }

            if (data.success === true) {

                handleSuccess();

                return;

            }

            throw new ApiError(
                "Unexpected verification result.",
                200,
                {},
                "VERIFY"
            );

        } catch (error) {

            handleApiError(error);

        } finally {

            setBusy(false);

        }

    }

    // ======================================
    // 23. MANUAL RETRY PROTECTION
    // ======================================

    async function retryVerification() {

        if (
            busy ||
            verified ||
            pageLeaving ||
            !retryAllowed ||
            currentState !== STATES.ERROR ||
            retryCount >= CONFIG.MAX_RETRIES ||
            remainingRetrySeconds() > 0 ||
            !hasValidVerificationData()
        ) {

            return;

        }

        retryCount++;

        retryAllowed = false;

        updateButtons();

        // Never retry automatically.
        // User confirmation is required.

        await verifyEmail();

    }

    // ======================================
    // 24. BUTTON EVENT LISTENERS
    // ======================================

    verifyEmailBtn.addEventListener(
        "click",
        () => {

            if (
                currentState === STATES.CONFIRMATION
            ) {

                verifyEmail();

            }

        }
    );

    retryVerificationBtn.addEventListener(
        "click",
        retryVerification
    );

    // ======================================
    // 25. PAGE VISIBILITY MANAGEMENT
    // ======================================

    document.addEventListener(
        "visibilitychange",
        () => {

            if (
                !document.hidden &&
                currentState === STATES.ERROR &&
                retryAllowed
            ) {

                updateRetryCountdown();

            }

        }
    );

    // ======================================
    // 26. PAGE EXIT SECURITY
    // ======================================

    window.addEventListener(
        "pagehide",
        () => {

            pageLeaving = true;

            stopRetryCountdown();

            if (activeController !== null) {

                activeController.abort();

                activeController = null;

            }

            clearSensitiveData();

        }
    );

    // ======================================
    // 27. BROWSER CACHE RESTORATION
    // ======================================

    window.addEventListener(
        "pageshow",
        event => {

            if (event.persisted) {

                pageLeaving = false;

                clearSensitiveData();

                setBusy(false);

                if (verified) {

                    showState(STATES.SUCCESS);

                    return;

                }

                displayError(
                    "Verification Session Ended",
                    "Please reopen the latest verification email or return to your original login tab.",
                    false
                );

            }

        }
    );

    // ======================================
    // 28. INITIALIZE VERIFICATION PAGE
    // ======================================

    function initialize() {

        clearMessage();

        if (!urlCleaned) {

            initialData = null;

            clearSensitiveData();

            displayError(
                "Security Initialization Failed",
                "The verification link could not be secured. Close this page and reopen your verification email.",
                false
            );

            return;

        }

        if (initialData === null) {

            displayError(
                "Invalid Verification Link",
                "Please open the latest verification link sent to your registered email address.",
                false
            );

            return;

        }

        userId =
            initialData.userId;

        verificationToken =
            initialData.token;

        initialData = null;

        if (!hasValidVerificationData()) {

            displayError(
                "Invalid Verification Information",
                "Please request a new verification email.",
                false
            );

            return;

        }

        showState(STATES.CONFIRMATION);

        // Do not verify automatically when
        // the email link is opened.
        //
        // Explicit confirmation prevents ordinary
        // email link scanners from consuming tokens.

        updateButtons();

    }

    initialize();

});

// ==========================================
// END OF NEXA BANK EMAIL VERIFICATION SYSTEM
// ==========================================
