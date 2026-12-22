"use strict";

// ============================================
// NEXA BANK - MY PROFILE
// EDUCATIONAL BANKING SIMULATION
// ============================================

document.addEventListener("DOMContentLoaded", () => {

    const API = Object.freeze({

        profile: "/api/profile/me",

        csrf: "/api/auth/csrf",

        logout: "/api/auth/logout",

        otp: "/api/profile/otp",

        email: "/api/profile/email-change",

        photo: "/api/profile/photo"

    });

    const MAX_PHOTO_SIZE = 2 * 1024 * 1024;

    const UUID_PATTERN =
        /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

    const state = {

        profile: null,

        busy: false,

        expired: false,

        challenge: null,

        otpDeadline: 0,

        resendDeadline: 0,

        flowDeadline: 0,

        timer: null,

        photoGeneration: 0,

        previewGeneration: 0

    };

    const $ = id => document.getElementById(id);

    // ========================================
    // 1. API ERROR
    // ========================================

    class ApiError extends Error {

        constructor(message, status = 0, code = "", retryAfter = 0) {

            super(message);

            this.name = "ApiError";

            this.status = status;

            this.code = code;

            this.retryAfter = retryAfter;

        }

    }

    // ========================================
    // 2. BASIC DOM UTILITIES
    // ========================================

    function setText(id, value) {

        const element = $(id);

        if (!element) return;

        element.textContent =
            value === null ||
            value === undefined ||
            value === ""
                ? "--"
                : String(value);

    }

    function show(id) {

        const element = $(id);

        if (element) element.hidden = false;

    }

    function hide(id) {

        const element = $(id);

        if (element) element.hidden = true;

    }

    function setDisabled(id, disabled) {

        const element = $(id);

        if (element) element.disabled = disabled;

    }

    function clean(value) {

        const text = String(value ?? "").trim();

        return text === "" ? null : text;

    }

    function showDialog(id) {

        const dialog = $(id);

        if (!dialog.open) dialog.showModal();

    }

    function closeDialog(id) {

        const dialog = $(id);

        if (dialog.open) dialog.close();

    }

    function closeAllDialogs() {

        document.querySelectorAll("dialog[open]")
            .forEach(dialog => dialog.close());

    }

    function notify(message, type = "success") {

        const toast = document.createElement("div");

        toast.className = "toast " + type;

        toast.textContent = message;

        $("toastContainer").appendChild(toast);

        setTimeout(() => toast.remove(), 5000);

    }

    function pageMessage(message, type = "error") {

        const element = $("pageMessage");

        element.className = "page-message " + type;

        element.textContent = message;

        element.hidden = false;

    }

    function otpMessage(message) {

        setText("otpMessage", message);

        show("otpMessage");

    }

    // ========================================
    // 3. SESSION MANAGEMENT
    // ========================================

    function expireSession(message) {

        if (state.expired) return;

        state.expired = true;

        state.profile = null;

        clearChallenge();

        closeAllDialogs();

        clearPhotoPreview();

        clearProfilePhoto();

        hide("profileContent");

        hide("loadingPanel");

        hide("errorPanel");

        setText("headerFullName", "Session ended");

        setText("headerInitials", "--");

        pageMessage(message, "warning");

        updateControls();

        window.location.replace("/login.html");

    }

    // ========================================
    // 4. SECURE FETCH
    // ========================================

    async function fetchWithTimeout(url, options = {}) {

        const controller = new AbortController();

        const timeout = setTimeout(
            () => controller.abort(),
            90000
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
                response.headers.get("Content-Type") || "";

            let data = null;

            if (contentType.includes("application/json")) {

                try {

                    data = await response.json();

                } catch {

                    throw new ApiError(
                        "Invalid server response.",
                        response.status
                    );

                }

            }

            return { response, data };

        } catch (error) {

            if (error instanceof ApiError) throw error;

            throw new ApiError(

                "Connection interrupted. The operation outcome may be unknown. Refresh before retrying."

            );

        } finally {

            clearTimeout(timeout);

        }

    }

    // ========================================
    // 5. CSRF TOKEN
    // ========================================

    async function getCsrfToken() {

        const { response, data } =
            await fetchWithTimeout(API.csrf, {

                method: "GET",

                headers: {

                    "Accept": "application/json"

                }

            });

        if (response.status === 401) {

            expireSession("Please login again.");

            throw new ApiError("Session expired.", 401);

        }

        if (
            !response.ok ||
            !data ||
            typeof data.token !== "string" ||
            typeof data.headerName !== "string" ||
            data.headerName.toLowerCase() !== "x-csrf-token"
        ) {

            throw new ApiError(
                "Unable to initialize secure request.",
                response.status
            );

        }

        return data;

    }

    // ========================================
    // 6. JSON API CLIENT
    // ========================================

    async function request(
        url,
        method = "GET",
        body = null
    ) {

        if (state.expired) {

            throw new ApiError("Session expired.", 401);

        }

        const headers = {

            "Accept": "application/json"

        };

        const options = {

            method,

            headers

        };

        if (method !== "GET") {

            const csrf = await getCsrfToken();

            headers[csrf.headerName] = csrf.token;

        }

        if (body instanceof FormData) {

            options.body = body;

        } else if (body !== null) {

            headers["Content-Type"] = "application/json";

            options.body = JSON.stringify(body);

        }

        const { response, data } =
            await fetchWithTimeout(url, options);

        if (response.status === 401) {

            expireSession("Your session has expired.");

            throw new ApiError("Session expired.", 401);

        }

        if (!response.ok || data?.success === false) {

            const retryAfter = Number(
                response.headers.get("Retry-After")
            ) || 0;

            throw new ApiError(

                typeof data?.message === "string"
                    ? data.message
                    : "Request failed. Please refresh and try again.",

                response.status,

                data?.errorCode || "",

                retryAfter

            );

        }

        if (!data) {

            throw new ApiError(
                "Unexpected server response.",
                response.status
            );

        }

        return data;

    }

    // ========================================
    // 7. OPERATION LOCK
    // ========================================

    async function runTask(task, onError = null) {

        if (state.busy || state.expired) return;

        state.busy = true;

        updateControls();

        try {

            await task();

        } catch (error) {

            if (!state.expired) {

                if (onError) {

                    await onError(error);

                } else {

                    const message =
                        error.message || "Operation failed.";

                    pageMessage(message);

                    notify(message, "error");

                }

            }

        } finally {

            state.busy = false;

            updateControls();

        }

    }

    function updateControls() {

        const ready =
            Boolean(state.profile) &&
            !state.busy &&
            !state.expired &&
            !state.challenge;

        const editable =
            ready &&
            state.profile?.accountStatus === "ACTIVE" &&
            state.profile?.emailVerified === true;

        const customerEditable =
            editable &&
            state.profile?.role === "USER";

        [

            "editPersonalButton",

            "editNameButton",

            "editAddressButton",

            "changeMobileButton",

            "avatarUploadButton",

            "changePhotoButton"

        ].forEach(id => setDisabled(id, !editable));

        setDisabled(
            "changeEmailButton",
            !customerEditable
        );

        setDisabled(

            "removePhotoButton",

            !editable ||
            !state.profile?.profilePhotoAvailable

        );

        setDisabled(

            "refreshButton",

            !ready

        );

        setDisabled(

            "logoutButton",

            state.busy || state.expired

        );

        document.querySelectorAll(
            ".profile-dialog button"
        ).forEach(button => {

            button.disabled = state.busy || state.expired;

        });

        updateOtpTimer();

    }

    // ========================================
    // 8. FORMATTING
    // ========================================

    function initials(name) {

        return String(name || "")

            .trim()

            .split(/\s+/)

            .filter(Boolean)

            .slice(0, 2)

            .map(part => Array.from(part)[0] || "")

            .join("")

            .toUpperCase() || "--";

    }

    function formatDate(value) {

        if (!value) return "Not provided";

        const text = String(value);

        const datePart = text.slice(0, 10);

        if (!/^\d{4}-\d{2}-\d{2}$/.test(datePart)) {

            return "--";

        }

        const date = new Date(
            datePart + "T00:00:00Z"
        );

        if (Number.isNaN(date.getTime())) return "--";

        return new Intl.DateTimeFormat("en-IN", {

            day: "2-digit",

            month: "short",

            year: "numeric",

            timeZone: "UTC"

        }).format(date);

    }

    function formatDateTime(value) {

        if (!value) return "Not available";

        const text = String(value);

        const date = formatDate(text);

        const time = text.match(/T(\d{2}:\d{2})/);

        return time ? date + ", " + time[1] : date;

    }

    function formatGender(value) {

        const labels = {

            MALE: "Male",

            FEMALE: "Female",

            OTHER: "Other",

            PREFER_NOT_TO_SAY: "Prefer not to say"

        };

        return labels[value] || "Not provided";

    }

    function verification(id, verified) {

        const element = $(id);

        element.textContent =
            verified ? "Verified" : "Not verified";

        element.classList.toggle(
            "verified-text",
            verified
        );

        element.classList.toggle(
            "unverified-text",
            !verified
        );

    }

    // ========================================
    // 9. PROFILE RESPONSE VALIDATION
    // ========================================

    function validateProfile(profile) {

        if (

            profile?.success !== true ||

            typeof profile.fullName !== "string" ||

            typeof profile.customerId !== "string" ||

            !Number.isSafeInteger(profile.profileVersion) ||

            profile.profileVersion < -1

        ) {

            throw new ApiError(
                "Invalid profile information received."
            );

        }

        return profile;

    }

    // ========================================
    // 10. PROFILE RENDERING
    // ========================================

    function renderProfile(data) {

        const profile = validateProfile(data);

        state.profile = profile;

        const nameInitials = initials(profile.fullName);

        setText("headerFullName", profile.fullName);

        setText("headerInitials", nameInitials);

        setText("profileInitials", nameInitials);

        setText("profileFullName", profile.fullName);

        setText("profileCustomerId", profile.customerId);

        setText("displayFullName", profile.fullName);

        setText(
            "displayDateOfBirth",
            formatDate(profile.dateOfBirth)
        );

        setText(
            "displayGender",
            formatGender(profile.gender)
        );

        setText(
            "displayOccupation",
            profile.occupation || "Not provided"
        );

        setText("displayEmail", profile.maskedEmail);

        setText("displayMobile", profile.maskedMobile);

        setText(
            "displayAddress",
            profile.address || "Not provided"
        );

        setText(
            "displayCity",
            profile.city || "Not provided"
        );

        setText(
            "displayState",
            profile.state || "Not provided"
        );

        setText(
            "displayPinCode",
            profile.pinCode || "Not provided"
        );

        setText("displayCountry", profile.country);

        setText("displayCustomerId", profile.customerId);

        setText(
            "displayMemberSince",
            formatDate(profile.memberSince)
        );

        setText(
            "displayAccountStatus",
            profile.accountStatus
        );

        setText("displayRole", profile.role);

        setText(

            "displayTermsAccepted",

            profile.termsAccepted ? "Accepted" : "Not accepted"

        );

        setText(
            "displayLastLogin",
            formatDateTime(profile.lastLogin)
        );

        setText(
            "displayProfileUpdatedAt",
            formatDateTime(profile.profileUpdatedAt)
        );

        verification(
            "emailVerificationStatus",
            profile.emailVerified === true
        );

        verification(
            "mobileVerificationStatus",
            profile.mobileVerified === true
        );

        verification(
            "securityEmailStatus",
            profile.emailVerified === true
        );

        verification(
            "securityMobileStatus",
            profile.mobileVerified === true
        );

        const status = $("profileStatusBadge");

        status.textContent = profile.accountStatus || "--";

        status.className =

            "status-badge " +

            (profile.accountStatus === "ACTIVE"
                ? "active"
                : "inactive");

        const verified = $("profileVerifiedBadge");

        verified.textContent =

            profile.emailVerified

                ? "Email Verified"

                : "Email Not Verified";

        verified.className =

            "verification-badge " +

            (profile.emailVerified
                ? "verified"
                : "unverified");

        const completion = Math.min(

            100,

            Math.max(
                0,
                Number(profile.profileCompletion) || 0
            )

        );

        $("completionProgress").value = completion;

        setText(
            "completionPercentage",
            completion + "%"
        );

        setText(

            "completionMessage",

            completion === 100

                ? "Your profile is complete."

                : "Add your missing information to complete your profile."

        );

        renderProfilePhoto();

        hide("loadingPanel");

        hide("errorPanel");

        show("profileContent");

        updateControls();

    }

    // ========================================
    // 11. LOAD PROFILE
    // ========================================

    async function loadProfile() {

        const data = await request(API.profile);

        renderProfile(data);

    }

    async function initializeProfile() {

        show("loadingPanel");

        hide("errorPanel");

        hide("profileContent");

        hide("pageMessage");

        state.profile = null;

        await runTask(

            loadProfile,

            error => {

                hide("loadingPanel");

                hide("profileContent");

                show("errorPanel");

                setText("errorMessage", error.message);

            }

        );

    }

    // ========================================
    // 12. PROFILE UPDATE PAYLOAD
    // ========================================

    function profilePayload(overrides = {}) {

        const profile = state.profile;

        if (!profile) {

            throw new ApiError("Profile is not loaded.");

        }

        return {

            dateOfBirth: profile.dateOfBirth || null,

            gender: profile.gender || null,

            occupation: profile.occupation || null,

            address: profile.address || null,

            city: profile.city || null,

            state: profile.state || null,

            pinCode: profile.pinCode || null,

            country: profile.country || "India",

            profileVersion: profile.profileVersion,

            ...overrides

        };

    }

    // ========================================
    // 13. PERSONAL INFORMATION
    // ========================================

    function openPersonalDialog() {

        const profile = state.profile;

        if (!profile || state.challenge) return;

        $("dateOfBirth").value =
            profile.dateOfBirth || "";

        $("gender").value = profile.gender || "";

        $("occupation").value =
            profile.occupation || "";

        const today = new Date();

        const localDate = [

            today.getFullYear(),

            String(today.getMonth() + 1).padStart(2, "0"),

            String(today.getDate()).padStart(2, "0")

        ].join("-");

        $("dateOfBirth").max = localDate;

        showDialog("personalDialog");

    }

    $("personalForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            runTask(async () => {

                const payload = profilePayload({

                    dateOfBirth: clean(
                        $("dateOfBirth").value
                    ),

                    gender: clean($("gender").value),

                    occupation: clean(
                        $("occupation").value
                    )

                });

                await requestProfileOtp(

                    "/request-profile",

                    payload,

                    "personalDialog"

                );

            });

        }
    );

    // ========================================
    // 14. ADDRESS INFORMATION
    // ========================================

    function openAddressDialog() {

        if (!state.profile || state.challenge) return;

        [

            "address",

            "city",

            "state",

            "pinCode",

            "country"

        ].forEach(field => {

            $(field).value = state.profile[field] || "";

        });

        showDialog("addressDialog");

    }

    $("addressForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            runTask(async () => {

                const payload = profilePayload({

                    address: clean($("address").value),

                    city: clean($("city").value),

                    state: clean($("state").value),

                    pinCode: clean($("pinCode").value),

                    country:
                        clean($("country").value) || "India"

                });

                await requestProfileOtp(

                    "/request-profile",

                    payload,

                    "addressDialog"

                );

            });

        }
    );

    // ========================================
    // 15. FULL NAME UPDATE
    // ========================================

    function openNameDialog() {

        if (!state.profile || state.challenge) return;

        $("newFullName").value = state.profile.fullName;

        showDialog("nameDialog");

    }

    $("nameForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            runTask(async () => {

                const fullName =
                    $("newFullName").value.trim();

                if (
                    fullName.length < 2 ||
                    fullName.length > 100
                ) {

                    throw new ApiError(
                        "Enter a valid full name."
                    );

                }

                if (fullName === state.profile.fullName) {

                    throw new ApiError(
                        "Please enter a different name."
                    );

                }

                await requestProfileOtp(

                    "/request-name",

                    { fullName },

                    "nameDialog"

                );

            });

        }
    );

    // ========================================
    // 16. MOBILE NUMBER UPDATE
    // ========================================

    function openMobileDialog() {

        if (!state.profile || state.challenge) return;

        $("mobileForm").reset();

        showDialog("mobileDialog");

    }

    $("mobileForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            runTask(async () => {

                const mobile =
                    $("newMobile").value.trim();

                if (!/^(?:\+91)?[6-9][0-9]{9}$/.test(mobile)) {

                    throw new ApiError(
                        "Enter a valid Indian mobile number."
                    );

                }

                await requestProfileOtp(

                    "/request-mobile",

                    { mobile },

                    "mobileDialog"

                );

            });

        }
    );

    // ========================================
    // 17. OTP CHALLENGE MANAGEMENT
    // ========================================

    function validateChallenge(data, expectedId = null) {

        if (

            data?.success !== true ||

            typeof data.challengeId !== "string" ||

            !UUID_PATTERN.test(data.challengeId) ||

            (expectedId && data.challengeId !== expectedId)

        ) {

            throw new ApiError(
                "Invalid verification response."
            );

        }

    }

    function seconds(value) {

        const number = Number(value);

        return Number.isFinite(number)

            ? Math.max(0, Math.min(number, 900))

            : 0;

    }

    function clearChallenge() {

        state.challenge = null;

        state.otpDeadline = 0;

        state.resendDeadline = 0;

        state.flowDeadline = 0;

        if (state.timer !== null) {

            clearInterval(state.timer);

            state.timer = null;

        }

        $("otpForm").reset();

        $("emailForm").reset();

        setText("otpMaskedEmail", "");

        setText("confirmedNewEmail", "");

        hide("otpMessage");

    }

    function startOtpTimer(data) {

        const now = Date.now();

        state.otpDeadline =

            now + seconds(data.expiresInSeconds) * 1000;

        state.resendDeadline =

            now + seconds(data.resendAfterSeconds) * 1000;

        if (state.challenge?.type === "email") {

            state.flowDeadline =

                now +

                seconds(data.challengeExpiresInSeconds) * 1000;

        }

        if (state.timer !== null) {

            clearInterval(state.timer);

        }

        state.timer = setInterval(updateOtpTimer, 1000);

        updateOtpTimer();

    }

    function remaining(deadline) {

        return Math.max(

            0,

            Math.ceil((deadline - Date.now()) / 1000)

        );

    }

    function clockText(value) {

        const minutes = Math.floor(value / 60);

        const seconds = value % 60;

        return (

            String(minutes).padStart(2, "0") +

            ":" +

            String(seconds).padStart(2, "0")

        );

    }

    function updateOtpTimer() {

        const active = Boolean(state.challenge);

        const expiry = remaining(state.otpDeadline);

        const cooldown = remaining(state.resendDeadline);

        const flowExpired =

            state.challenge?.type === "email" &&

            remaining(state.flowDeadline) === 0;

        const waitingForNewEmail =

            state.challenge?.stage === "CURRENT_EMAIL_VERIFIED";

        setText(

            "otpExpiry",

            flowExpired

                ? "Verification request expired."

                : waitingForNewEmail

                    ? "Current email verified."

                    : expiry > 0

                        ? "OTP expires in " + clockText(expiry)

                        : "OTP expired."

        );

        setText(

            "resendOtpButton",

            cooldown > 0

                ? "Resend OTP in " + cooldown + "s"

                : "Resend OTP"

        );

        setDisabled(

            "verifyOtpButton",

            !active ||

            state.busy ||

            state.expired ||

            flowExpired ||

            (!waitingForNewEmail && expiry === 0)

        );

        setDisabled(

            "resendOtpButton",

            !active ||

            state.busy ||

            state.expired ||

            flowExpired ||

            waitingForNewEmail ||

            cooldown > 0

        );

        setDisabled(

            "completeEmailChangeButton",

            state.busy ||

            state.expired ||

            flowExpired ||

            state.challenge?.stage !== "BOTH_EMAILS_VERIFIED"

        );

    }

    function showOtp(data, description, maskedEmail) {

        $("otpForm").reset();

        hide("otpMessage");

        setText("otpDescription", description);

        setText("otpMaskedEmail", maskedEmail);

        setText("verifyOtpButton", "Verify OTP");

        $("otpInput").required = true;

        show("otpInput");

        showDialog("otpDialog");

        startOtpTimer(data);

        $("otpInput").focus();

    }

    async function requestProfileOtp(
        endpoint,
        payload,
        dialogId
    ) {

        if (state.challenge) {

            throw new ApiError(
                "Complete the existing verification first."
            );

        }

        const data = await request(

            API.otp + endpoint,

            "POST",

            payload

        );

        validateChallenge(data);

        state.challenge = {

            type: "profile",

            id: data.challengeId

        };

        closeDialog(dialogId);

        showOtp(

            data,

            "Enter the OTP sent to your registered email.",

            data.maskedEmail

        );

        notify("Verification OTP sent.");

    }

    // ========================================
    // 18. DUAL EMAIL CHANGE
    // ========================================

    function openEmailDialog() {

        if (!state.profile || state.challenge) return;

        $("emailForm").reset();

        $("emailStepOne").className = "email-step active";

        $("emailStepTwo").className = "email-step";

        $("emailStepThree").className = "email-step";

        showDialog("emailDialog");

    }

    $("emailForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            runTask(async () => {

                if (state.challenge) {

                    throw new ApiError(
                        "An existing verification is active."
                    );

                }

                const newEmail =

                    $("newEmail").value.trim().toLowerCase();

                if (

                    newEmail.length > 254 ||

                    !/^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/.test(newEmail)

                ) {

                    throw new ApiError(
                        "Enter a valid email address."
                    );

                }

                const data = await request(

                    API.email + "/request",

                    "POST",

                    { newEmail }

                );

                validateChallenge(data);

                if (
                    data.stage !== "CURRENT_EMAIL_OTP_PENDING"
                ) {

                    throw new ApiError(
                        "Unexpected email verification stage."
                    );

                }

                state.challenge = {

                    type: "email",

                    id: data.challengeId,

                    stage: data.stage,

                    maskedNewEmail: data.maskedNewEmail

                };

                closeDialog("emailDialog");

                $("emailForm").reset();

                showOtp(

                    data,

                    "Step 1 of 2: Verify your current email.",

                    data.maskedCurrentEmail

                );

                notify("OTP sent to your current email.");

            });

        }
    );

    async function requestNewEmailOtp() {

        const challenge = state.challenge;

        if (

            challenge?.type !== "email" ||

            challenge.stage !== "CURRENT_EMAIL_VERIFIED"

        ) {

            throw new ApiError(
                "Current email verification is required."
            );

        }

        const data = await request(

            API.email + "/request-new",

            "POST",

            { challengeId: challenge.id }

        );

        validateChallenge(data, challenge.id);

        if (data.stage !== "NEW_EMAIL_OTP_PENDING") {

            throw new ApiError(
                "Unexpected email verification stage."
            );

        }

        challenge.stage = data.stage;

        challenge.maskedNewEmail = data.maskedNewEmail;

        showOtp(

            data,

            "Step 2 of 2: Verify your new email.",

            data.maskedNewEmail

        );

        notify("OTP sent to your new email.");

    }

    // ========================================
    // 19. OTP VERIFICATION
    // ========================================

    async function verifyOtp() {

        const challenge = state.challenge;

        if (!challenge) {

            throw new ApiError(
                "No active verification request."
            );

        }

        if (

            challenge.type === "email" &&

            challenge.stage === "CURRENT_EMAIL_VERIFIED"

        ) {

            await requestNewEmailOtp();

            return;

        }

        const otp = $("otpInput").value.trim();

        if (!/^[0-9]{6}$/.test(otp)) {

            throw new ApiError(
                "Enter a valid six-digit OTP."
            );

        }

        $("otpInput").value = "";

        const payload = {

            challengeId: challenge.id,

            otp

        };

        if (challenge.type === "profile") {

            const data = await request(

                API.otp + "/verify",

                "POST",

                payload

            );

            validateProfile(data);

            closeDialog("otpDialog");

            clearChallenge();

            renderProfile(data);

            pageMessage(
                "Profile updated successfully.",
                "success"
            );

            notify("Profile updated successfully.");

            return;

        }

        if (challenge.stage === "CURRENT_EMAIL_OTP_PENDING") {

            const data = await request(

                API.email + "/verify-current",

                "POST",

                payload

            );

            validateChallenge(data, challenge.id);

            if (data.stage !== "CURRENT_EMAIL_VERIFIED") {

                throw new ApiError(
                    "Unexpected verification stage."
                );

            }

            challenge.stage = data.stage;

            startOtpTimer(data);

            $("otpInput").required = false;

            hide("otpInput");

            setText(

                "otpDescription",

                "Current email verified. Continue to verify your new email."

            );

            setText(
                "verifyOtpButton",
                "Send OTP to New Email"
            );

            await requestNewEmailOtp();

            return;

        }

        if (challenge.stage === "NEW_EMAIL_OTP_PENDING") {

            const data = await request(

                API.email + "/verify-new",

                "POST",

                payload

            );

            validateChallenge(data, challenge.id);

            if (data.stage !== "BOTH_EMAILS_VERIFIED") {

                throw new ApiError(
                    "Unexpected verification stage."
                );

            }

            challenge.stage = data.stage;

            challenge.maskedNewEmail = data.maskedNewEmail;

            startOtpTimer(data);

            closeDialog("otpDialog");

            setText(

                "confirmedNewEmail",

                data.maskedNewEmail

            );

            showDialog("emailConfirmDialog");

            return;

        }

        throw new ApiError(
            "Verification stage is unavailable."
        );

    }

    $("otpForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            hide("otpMessage");

            runTask(verifyOtp, handleOtpError);

        }
    );

    // ========================================
    // 20. RESEND OTP
    // ========================================

    async function resendOtp() {

        const challenge = state.challenge;

        if (!challenge) return;

        if (remaining(state.resendDeadline) > 0) {

            throw new ApiError(
                "Please wait before resending OTP."
            );

        }

        const base =

            challenge.type === "email"

                ? API.email

                : API.otp;

        const data = await request(

            base + "/resend",

            "POST",

            { challengeId: challenge.id }

        );

        validateChallenge(data, challenge.id);

        if (

            challenge.type === "email" &&

            data.stage !== challenge.stage

        ) {

            throw new ApiError(
                "Unexpected verification stage."
            );

        }

        $("otpInput").value = "";

        hide("otpMessage");

        startOtpTimer(data);

        notify("A new verification OTP has been sent.");

    }

    $("resendOtpButton").addEventListener(
        "click",
        () => runTask(resendOtp, handleOtpError)
    );

    // ========================================
    // 21. OTP ERROR HANDLING
    // ========================================

    async function handleOtpError(error) {

        if (state.expired) return;

        if (error.retryAfter > 0) {

            state.resendDeadline = Math.max(

                state.resendDeadline,

                Date.now() + error.retryAfter * 1000

            );

        }

        const retryable = [

            "INVALID_OTP",

            "OTP_COOLDOWN",

            "OTP_DELIVERY_PENDING",

            "OTP_SEND_LIMIT"

        ];

        if (

            error.code === "OTP_EXPIRED" &&

            state.challenge?.type === "email"

        ) {

            state.otpDeadline = 0;

            otpMessage(error.message);

            return;

        }

        if (retryable.includes(error.code)) {

            otpMessage(error.message);

            return;

        }

        const challenge = state.challenge;

        if (challenge) {

            try {

                const base =

                    challenge.type === "email"

                        ? API.email

                        : API.otp;

                await request(

                    base + "/cancel",

                    "POST",

                    { challengeId: challenge.id }

                );

            } catch {

                // Cancellation may fail if the challenge
                // was consumed, expired or connection was lost.

            }

        }

        clearChallenge();

        closeDialog("otpDialog");

        closeDialog("emailConfirmDialog");

        pageMessage(error.message);

        notify(error.message, "error");

        if (!state.expired) {

            try {

                await loadProfile();

            } catch {

                state.profile = null;

                hide("profileContent");

                show("errorPanel");

                setText(

                    "errorMessage",

                    "Refresh your profile before starting another operation."

                );

            }

        }

    }

    // ========================================
    // 22. CANCEL VERIFICATION
    // ========================================

    async function cancelVerification() {

        const challenge = state.challenge;

        if (!challenge) return;

        const base =

            challenge.type === "email"

                ? API.email

                : API.otp;

        await request(

            base + "/cancel",

            "POST",

            { challengeId: challenge.id }

        );

        clearChallenge();

        closeDialog("otpDialog");

        closeDialog("emailConfirmDialog");

        notify("Verification cancelled.");

    }

    function cancelVerificationAction() {

        runTask(

            cancelVerification,

            error => {

                if (error.code === "INVALID_CHALLENGE") {

                    clearChallenge();

                    closeDialog("otpDialog");

                    closeDialog("emailConfirmDialog");

                    pageMessage(
                        "Verification is no longer active."
                    );

                    return;

                }

                pageMessage(error.message);

                notify(error.message, "error");

                if ($("otpDialog").open) {

                    otpMessage(error.message);

                }

            }

        );

    }

    $("cancelOtpButton").addEventListener(
        "click",
        cancelVerificationAction
    );

    $("otpCloseButton").addEventListener(
        "click",
        cancelVerificationAction
    );

    $("cancelEmailChangeButton").addEventListener(
        "click",
        cancelVerificationAction
    );

    // ========================================
    // 23. COMPLETE EMAIL CHANGE
    // ========================================

    $("completeEmailChangeButton").addEventListener(
        "click",
        () => {

            runTask(

                async () => {

                    const challenge = state.challenge;

                    if (

                        challenge?.type !== "email" ||

                        challenge.stage !== "BOTH_EMAILS_VERIFIED" ||

                        remaining(state.flowDeadline) === 0

                    ) {

                        throw new ApiError(
                            "Email verification is incomplete or expired."
                        );

                    }

                    const data = await request(

                        API.email + "/complete",

                        "POST",

                        { challengeId: challenge.id }

                    );

                    if (

                        data.success !== true ||

                        data.loginRequired !== true

                    ) {

                        throw new ApiError(
                            "Unable to confirm email change outcome."
                        );

                    }

                    expireSession(

                        "Email changed successfully. Login using your new email."

                    );

                },

                error => {

                    // Never automatically repeat a final
                    // email replacement request.

                    clearChallenge();

                    closeAllDialogs();

                    expireSession(

                        "Email change outcome could not be confirmed. Check your email notifications and login again."

                    );

                }

            );

        }
    );

    // ========================================
    // 24. PROFILE PHOTO DISPLAY
    // ========================================

    function clearProfilePhoto() {

        state.photoGeneration++;

        const photo = $("profilePhoto");

        photo.onload = null;

        photo.onerror = null;

        photo.removeAttribute("src");

        photo.hidden = true;

        show("profileInitials");

        $("headerAvatar")
            .querySelectorAll("img")
            .forEach(image => image.remove());

        show("headerInitials");

    }

    function renderProfilePhoto() {

        clearProfilePhoto();

        if (!state.profile?.profilePhotoAvailable) {

            return;

        }

        const generation = state.photoGeneration;

        const photo = $("profilePhoto");

        const url =

            API.photo +

            "?v=" +

            encodeURIComponent(
                state.profile.profileVersion
            ) +

            "&t=" +

            Date.now();

        photo.onload = () => {

            if (

                generation !== state.photoGeneration ||

                state.expired

            ) return;

            photo.hidden = false;

            hide("profileInitials");

            const headerImage = document.createElement("img");

            headerImage.alt = "Profile photo";

            headerImage.referrerPolicy = "no-referrer";

            headerImage.onload = () => {

                if (

                    generation !== state.photoGeneration ||

                    state.expired

                ) {

                    headerImage.remove();

                    return;

                }

                hide("headerInitials");

                headerImage.hidden = false;

            };

            headerImage.onerror = () => {

                headerImage.remove();

                show("headerInitials");

            };

            headerImage.hidden = true;

            $("headerAvatar").appendChild(headerImage);

            headerImage.src = url;

        };

        photo.onerror = () => {

            if (generation !== state.photoGeneration) return;

            clearProfilePhoto();

        };

        photo.referrerPolicy = "no-referrer";

        photo.src = url;

    }

    // ========================================
    // 25. PHOTO PREVIEW
    // ========================================

    function clearPhotoPreview() {

        state.previewGeneration++;

        $("photoForm").reset();

        $("photoPreview").removeAttribute("src");

        hide("photoPreview");

        show("photoPreviewPlaceholder");

    }

    function validatePhoto(file) {

        if (!file) {

            throw new ApiError("Select a profile photo.");

        }

        if (!["image/jpeg", "image/png"].includes(file.type)) {

            throw new ApiError(
                "Only JPG and PNG images are allowed."
            );

        }

        if (file.size <= 0 || file.size > MAX_PHOTO_SIZE) {

            throw new ApiError(
                "Photo must be between 1 byte and 2 MB."
            );

        }

    }

    function openPhotoDialog() {

        if (!state.profile || state.challenge) return;

        clearPhotoPreview();

        showDialog("photoDialog");

    }

    $("photoFile").addEventListener("change", () => {

        const generation = ++state.previewGeneration;

        const file = $("photoFile").files[0];

        $("photoPreview").removeAttribute("src");

        hide("photoPreview");

        show("photoPreviewPlaceholder");

        if (!file) return;

        try {

            validatePhoto(file);

            const reader = new FileReader();

            reader.onload = () => {

                if (

                    generation !== state.previewGeneration ||

                    !$("photoDialog").open

                ) return;

                const preview = $("photoPreview");

                preview.onload = () => {

                    if (

                        generation !== state.previewGeneration ||

                        !$("photoDialog").open

                    ) return;

                    show("photoPreview");

                    hide("photoPreviewPlaceholder");

                };

                preview.onerror = () => {

                    if (
                        generation !== state.previewGeneration
                    ) return;

                    clearPhotoPreview();

                    notify("Invalid image file.", "error");

                };

                preview.src = reader.result;

            };

            reader.onerror = () => {

                if (
                    generation !== state.previewGeneration
                ) return;

                clearPhotoPreview();

                notify("Unable to read image.", "error");

            };

            reader.readAsDataURL(file);

        } catch (error) {

            clearPhotoPreview();

            notify(error.message, "error");

        }

    });

    // ========================================
    // 26. UPLOAD OR REPLACE PHOTO
    // ========================================

    $("photoForm").addEventListener(
        "submit",
        event => {

            event.preventDefault();

            runTask(

                async () => {

                    if (!state.profile) {

                        throw new ApiError(
                            "Refresh your profile first."
                        );

                    }

                    const file = $("photoFile").files[0];

                    validatePhoto(file);

                    const formData = new FormData();

                    formData.append("file", file);

                    formData.append(

                        "profileVersion",

                        String(state.profile.profileVersion)

                    );

                    const data = await request(

                        API.photo,

                        "POST",

                        formData

                    );

                    validateProfile(data);

                    clearPhotoPreview();

                    closeDialog("photoDialog");

                    renderProfile(data);

                    pageMessage(

                        "Profile photo updated successfully.",

                        "success"

                    );

                    notify("Profile photo updated.");

                },

                handlePhotoError

            );

        }
    );

    // ========================================
    // 27. REMOVE PROFILE PHOTO
    // ========================================

    $("removePhotoButton").addEventListener(
        "click",
        () => {

            if (!state.profile?.profilePhotoAvailable) return;

            showDialog("removePhotoDialog");

        }
    );

    $("confirmRemovePhotoButton").addEventListener(
        "click",
        () => {

            runTask(

                async () => {

                    if (!state.profile) return;

                    const version = encodeURIComponent(

                        state.profile.profileVersion

                    );

                    const data = await request(

                        API.photo + "?profileVersion=" + version,

                        "DELETE"

                    );

                    validateProfile(data);

                    closeDialog("removePhotoDialog");

                    renderProfile(data);

                    pageMessage(

                        "Profile photo removed successfully.",

                        "success"

                    );

                    notify("Profile photo removed.");

                },

                handlePhotoError

            );

        }
    );

    async function handlePhotoError(error) {

        if (state.expired) return;

        clearPhotoPreview();

        closeDialog("photoDialog");

        closeDialog("removePhotoDialog");

        pageMessage(error.message);

        notify(error.message, "error");

        try {

            await loadProfile();

        } catch {

            state.profile = null;

            hide("profileContent");

            show("errorPanel");

            setText(

                "errorMessage",

                "Unable to refresh profile. Please try again."

            );

        }

    }

    // ========================================
    // 28. SIDEBAR NAVIGATION
    // ========================================

    function openSidebar() {

        $("sidebar").classList.add("open");

        show("sidebarOverlay");

        $("menuButton").setAttribute(
            "aria-expanded",
            "true"
        );

    }

    function closeSidebar() {

        $("sidebar").classList.remove("open");

        hide("sidebarOverlay");

        $("menuButton").setAttribute(
            "aria-expanded",
            "false"
        );

    }

    $("menuButton").addEventListener("click", () => {

        if ($("sidebar").classList.contains("open")) {

            closeSidebar();

        } else {

            openSidebar();

        }

    });

    $("sidebarOverlay").addEventListener(
        "click",
        closeSidebar
    );

    window.addEventListener("resize", () => {

        if (window.innerWidth > 1000) {

            closeSidebar();

        }

    });

    // ========================================
    // 29. DIALOG MANAGEMENT
    // ========================================

    document.querySelectorAll("[data-close-dialog]")
        .forEach(button => {

            button.addEventListener("click", () => {

                if (state.busy) return;

                const id = button.dataset.closeDialog;

                if (id === "photoDialog") {

                    clearPhotoPreview();

                }

                closeDialog(id);

            });

        });

    document.querySelectorAll(".profile-dialog")
        .forEach(dialog => {

            dialog.addEventListener("cancel", event => {

                event.preventDefault();

                if (state.busy) return;

                if (

                    dialog.id === "otpDialog" ||

                    dialog.id === "emailConfirmDialog"

                ) {

                    cancelVerificationAction();

                    return;

                }

                if (dialog.id === "photoDialog") {

                    clearPhotoPreview();

                }

                dialog.close();

            });

        });

    // ========================================
    // 30. LOGOUT
    // ========================================

    $("logoutButton").addEventListener("click", () => {

        runTask(async () => {

            await request(

                API.logout,

                "POST"

            );

            expireSession("Logged out successfully.");

        });

    });

    // ========================================
    // 31. REFRESH AND EVENT BINDINGS
    // ========================================

    $("refreshButton").addEventListener("click", () => {

        if (state.challenge) return;

        runTask(async () => {

            hide("pageMessage");

            await loadProfile();

            notify("Profile refreshed.");

        });

    });

    $("retryButton").addEventListener(
        "click",
        initializeProfile
    );

    $("editPersonalButton").addEventListener(
        "click",
        openPersonalDialog
    );

    $("editAddressButton").addEventListener(
        "click",
        openAddressDialog
    );

    $("editNameButton").addEventListener(
        "click",
        openNameDialog
    );

    $("changeMobileButton").addEventListener(
        "click",
        openMobileDialog
    );

    $("changeEmailButton").addEventListener(
        "click",
        openEmailDialog
    );

    $("avatarUploadButton").addEventListener(
        "click",
        openPhotoDialog
    );

    $("changePhotoButton").addEventListener(
        "click",
        openPhotoDialog
    );

    $("otpInput").addEventListener("input", event => {

        event.target.value =

            event.target.value

                .replace(/[^0-9]/g, "")

                .slice(0, 6);

    });

    // ========================================
    // 32. BROWSER SESSION SAFETY
    // ========================================

    window.addEventListener("pageshow", event => {

        if (event.persisted) {

            window.location.reload();

        }

    });

    window.addEventListener("pagehide", () => {

        clearChallenge();

        clearPhotoPreview();

        clearProfilePhoto();

        closeAllDialogs();

        hide("profileContent");

        state.profile = null;

    });

    // ========================================
    // 33. INITIALIZATION
    // ========================================

    initializeProfile();

});

// ============================================
// END OF NEXA BANK PROFILE JAVASCRIPT
// ============================================
