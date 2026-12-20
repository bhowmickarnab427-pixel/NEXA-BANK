/* ==========================================
   NEXA BANK - SECURE MONEY TRANSFER
   Version: 1.0

   HTML: transfer.html
   CSS: dashboard.css, transfer.css
   Backend: Spring Boot REST API
   ========================================== */

"use strict";

document.addEventListener("DOMContentLoaded", () => {

    /* ==========================================
       1. API CONFIGURATION
       ========================================== */

    const API = Object.freeze({

        PROFILE: "/api/user/me",

        CSRF: "/api/auth/csrf",

        LOGOUT: "/api/auth/logout",

        ACCOUNTS: "/api/transfers/accounts",

        VERIFY_OWN:
            "/api/transfers/verify-own-account",

        VERIFY_RECEIVER:
            "/api/transfers/verify-receiver",

        REQUEST_OWN_OTP:
            "/api/transfers/otp/request-own",

        REQUEST_CUSTOMER_OTP:
            "/api/transfers/otp/request-customer",

        RESEND_OTP:
            "/api/transfers/otp/resend",

        VERIFY_OTP:
            "/api/transfers/otp/verify",

        CANCEL_OTP:
            "/api/transfers/otp/cancel",

        RECOVER:
            "/api/transfers/recover"

    });

    const CONFIG = Object.freeze({

        IFSC: "NEXA0000001",

        CURRENCY: "INR",

        MIN_AMOUNT: 1n,

        MAX_AMOUNT: 100000000n,

        REQUEST_TIMEOUT: 90000,

        MAX_DESCRIPTION: 255

    });


    /* ==========================================
       2. DOM ELEMENTS
       ========================================== */

    const $ = id => document.getElementById(id);

    const elements = {

        loader: $("appLoader"),

        app: $("transferApp"),

        fields: $("transferFields"),

        form: $("transferForm"),

        sender: $("senderAccount"),

        receiver: $("receiverOwnAccount"),

        receiverNumber:
            $("receiverAccountNumber"),

        confirmReceiverNumber:
            $("confirmReceiverAccountNumber"),

        ifsc: $("receiverIfscCode"),

        amount: $("transferAmount"),

        description: $("transferDescription"),

        consent: $("transferConsent"),

        verifyReceiver: $("verifyReceiverBtn"),

        reviewButton: $("reviewTransferBtn"),

        reviewDialog: $("transferReviewDialog"),

        otpDialog: $("transferOtpDialog"),

        successDialog: $("transferSuccessDialog"),

        otpForm: $("transferOtpForm"),

        otpFields: $("otpFields"),

        otp: $("transferOtp"),

        recovery: $("transferRecoveryPanel"),

        refresh: $("refreshTransferBtn")

    };


    /* ==========================================
       3. APPLICATION STATE
       ========================================== */

    const state = {

        user: null,

        accounts: [],

        ownAccounts: [],

        transferType: "OWN_ACCOUNT",

        verifiedReceiver: null,

        verifiedSignature: null,

        intent: null,

        challengeId: null,

        otpExpiresAt: 0,

        resendAvailableAt: 0,

        otpTimer: null,

        csrfToken: null,

        csrfHeader: null,

        receipt: null,

        pendingKey: null,

        busy: false,

        initialized: false,

        sessionExpired: false,

        recoveryRequired: false,

        storageUnavailable: false,

        generation: 0

    };


    /* ==========================================
       4. CUSTOM API ERROR
       ========================================== */

    class ApiError extends Error {

        constructor(message, status = 0, code = "") {

            super(message);

            this.name = "ApiError";

            this.status = status;

            this.code = code;

        }

    }


    /* ==========================================
       5. BASIC UI UTILITIES
       ========================================== */

    function setText(id, value) {

        const element = $(id);

        if (element) {

            element.textContent =
                value === null || value === undefined
                    ? "--"
                    : String(value);

        }

    }

    function setHidden(id, hidden) {

        const element = $(id);

        if (element) {

            element.hidden = hidden;

        }

    }

    function setDisabled(id, disabled) {

        const element = $(id);

        if (element) {

            element.disabled = disabled;

        }

    }

    function message(id, text = "", type = "info") {

        const element = $(id);

        if (!element) return;

        element.classList.remove(
            "success",
            "error",
            "warning",
            "info"
        );

        element.classList.add(type);

        element.textContent = text;

        element.hidden = !text;

    }

    function openDialog(dialog) {

        if (dialog && !dialog.open) {

            dialog.showModal();

        }

    }

    function closeDialog(dialog) {

        if (dialog && dialog.open) {

            dialog.close();

        }

    }

    function toast(text, type = "info") {

        const container = $("toastContainer");

        const item = document.createElement("div");

        item.className = `toast ${type}`;

        const content = document.createElement("span");

        content.className = "toast-message";

        content.textContent = text;

        const close = document.createElement("button");

        close.type = "button";

        close.className = "toast-close";

        close.textContent = "×";

        close.setAttribute("aria-label", "Dismiss");

        close.addEventListener("click", () => {

            item.remove();

        });

        item.append(content, close);

        container.appendChild(item);

        window.setTimeout(() => {

            item.remove();

        }, 5000);

    }


    /* ==========================================
       6. MONEY UTILITIES
       ========================================== */

    function toPaise(value) {

        const text = String(value).trim();

        if (!/^[0-9]+(\.[0-9]{1,2})?$/.test(text)) {

            throw new Error("Invalid monetary amount.");

        }

        const parts = text.split(".");

        const whole = BigInt(parts[0]);

        const fraction = BigInt(
            (parts[1] || "").padEnd(2, "0")
        );

        return whole * 100n + fraction;

    }

    function decimalAmount(paise) {

        return (
            (paise / 100n).toString() +
            "." +
            (paise % 100n).toString().padStart(2, "0")
        );

    }

    function formatMoney(paise) {

        const whole = paise / 100n;

        const fraction =
            (paise % 100n).toString().padStart(2, "0");

        return (
            "₹" +
            whole.toLocaleString("en-IN") +
            "." +
            fraction
        );

    }

    function getAmount() {

        try {

            return toPaise(elements.amount.value);

        } catch {

            return 0n;

        }

    }

    function accountTypeLabel(type) {

        if (type === "SAVINGS") {

            return "Savings Account";

        }

        if (type === "CURRENT") {

            return "Current Account";

        }

        return "Bank Account";

    }

    function transferTypeLabel(type) {

        return type === "OWN_ACCOUNT"
            ? "Own Account"
            : "Other Customer";

    }

    function validId(value) {

        const number = Number(value);

        return (
            Number.isSafeInteger(number) &&
            number > 0
        );

    }

    function validUuid(value) {

        return (
            typeof value === "string" &&
            /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
                .test(value)
        );

    }

    function validMaskedAccount(value) {

        return (
            typeof value === "string" &&
            /^XXXX XXXX [0-9]{4}$/.test(value)
        );

    }


    /* ==========================================
       7. IDEMPOTENCY KEY
       ========================================== */

    function createIdempotencyKey() {

        if (typeof crypto.randomUUID === "function") {

            return crypto.randomUUID();

        }

        const bytes = crypto.getRandomValues(
            new Uint8Array(16)
        );

        bytes[6] = (bytes[6] & 15) | 64;

        bytes[8] = (bytes[8] & 63) | 128;

        const hex = Array.from(
            bytes,
            value => value.toString(16).padStart(2, "0")
        ).join("");

        return (
            hex.slice(0, 8) + "-" +
            hex.slice(8, 12) + "-" +
            hex.slice(12, 16) + "-" +
            hex.slice(16, 20) + "-" +
            hex.slice(20)
        );

    }


    /* ==========================================
       8. SECURE API REQUEST
       ========================================== */

    async function request(
        url,
        method = "GET",
        body = null,
        useCsrf = true
    ) {

        if (state.sessionExpired) {

            throw new ApiError(
                "Session expired.",
                401
            );

        }

        const headers = {

            "Accept": "application/json"

        };

        if (method !== "GET") {

            headers["Content-Type"] =
                "application/json";

            if (useCsrf) {

                if (!state.csrfToken) {

                    await loadCsrf();

                }

                headers[state.csrfHeader] =
                    state.csrfToken;

            }

        }

        const controller = new AbortController();

        const timeout = window.setTimeout(() => {

            controller.abort();

        }, CONFIG.REQUEST_TIMEOUT);

        try {

            const response = await fetch(url, {

                method,

                headers,

                credentials: "same-origin",

                cache: "no-store",

                redirect: "error",

                referrerPolicy: "no-referrer",

                signal: controller.signal,

                body: body === null
                    ? undefined
                    : JSON.stringify(body)

            });

            if (response.status === 401) {

                expireSession();

                throw new ApiError(
                    "Your session has expired.",
                    401
                );

            }

            const contentType =
                response.headers.get("content-type") || "";

            if (!contentType.includes("application/json")) {

                throw new ApiError(
                    "Unexpected server response.",
                    response.status
                );

            }

            const data = await response.json();

            if (data.authenticated === false) {

                expireSession();

                throw new ApiError(
                    "Please log in again.",
                    401
                );

            }

            if (!response.ok || data.success === false) {

                throw new ApiError(

                    typeof data.message === "string"
                        ? data.message
                        : "Request could not be completed.",

                    response.status,

                    data.errorCode || ""

                );

            }

            return data;

        } catch (error) {

            if (error instanceof ApiError) {

                throw error;

            }

            if (error.name === "AbortError") {

                throw new ApiError(
                    "The server response timed out."
                );

            }

            throw new ApiError(
                "Unable to confirm the server response."
            );

        } finally {

            window.clearTimeout(timeout);

        }

    }

    async function loadCsrf() {

        const data = await request(
            API.CSRF,
            "GET",
            null,
            false
        );

        if (
            typeof data.token !== "string" ||
            !data.token ||
            typeof data.headerName !== "string" ||
            data.headerName.toUpperCase() !== "X-CSRF-TOKEN"
        ) {

            throw new Error(
                "Unable to initialize security token."
            );

        }

        state.csrfToken = data.token;

        state.csrfHeader = data.headerName;

    }

    function post(url, body) {

        return request(url, "POST", body);

    }


    /* ==========================================
       9. USER PROFILE
       ========================================== */

    async function loadProfile() {

        const data = await request(API.PROFILE);

        if (
            data.authenticated !== true ||
            !data.user ||
            !validId(data.user.id)
        ) {

            expireSession();

            throw new Error("Invalid user session.");

        }

        const user = data.user;

        if (
            user.emailVerified !== true ||
            user.accountStatus !== "ACTIVE" ||
            user.termsAccepted !== true ||
            !["USER", "ADMIN"].includes(user.role)
        ) {

            throw new Error(
                "Your account is not eligible for transfers."
            );

        }

        state.user = user;

        const name = user.fullName || "Customer";

        const initials = name
            .trim()
            .split(/\s+/)
            .slice(0, 2)
            .map(word => word.charAt(0))
            .join("")
            .toUpperCase();

        setText("profileAvatar", initials);

        setText("profilePanelAvatar", initials);

        setText("profileName", name);

        setText("profilePanelName", name);

        setText(
            "profileRole",
            user.role === "ADMIN"
                ? "Administrator"
                : "Customer"
        );

        setText("profileEmail", user.maskedEmail);

        setText("profileMobile", user.maskedMobile);

        setText(
            "emailVerificationStatus",
            "Email verified"
        );

        setText(
            "mobileVerificationStatus",
            user.mobileVerified
                ? "Mobile verified"
                : "Mobile not verified"
        );

        setText(
            "sidebarSecurityStatus",
            "Authenticated session"
        );

    }


    /* ==========================================
       10. ACCOUNT VALIDATION
       ========================================== */

    function validateAccount(account) {

        if (
            !account ||
            !validId(account.accountId) ||
            !validMaskedAccount(
                account.maskedAccountNumber
            ) ||
            !["SAVINGS", "CURRENT"].includes(
                account.accountType
            ) ||
            account.currency !== "INR" ||
            account.ifscCode !== CONFIG.IFSC ||
            account.accountStatus !== "ACTIVE" ||
            account.transactionsAllowed !== true
        ) {

            throw new Error(
                "Invalid transfer account information."
            );

        }

        /*
         * Reject large JSON numeric balances where
         * exact paise precision cannot be trusted.
         */

        if (
            typeof account.balance === "number" &&
            Math.abs(account.balance) >= 10000000000000
        ) {

            throw new Error(
                "Account balance requires exact decimal data."
            );

        }

        return {

            ...account,

            balancePaise: toPaise(account.balance)

        };

    }

    function getSender() {

        return state.accounts.find(account =>

            String(account.accountId) ===
            elements.sender.value

        ) || null;

    }

    function fillAccountSelect(
        select,
        accounts,
        placeholder
    ) {

        select.replaceChildren();

        const initial = document.createElement("option");

        initial.value = "";

        initial.textContent = placeholder;

        select.appendChild(initial);

        accounts.forEach(account => {

            const option =
                document.createElement("option");

            option.value = String(account.accountId);

            option.textContent =

                accountTypeLabel(account.accountType) +
                " | " +
                account.maskedAccountNumber;

            select.appendChild(option);

        });

    }


    /* ==========================================
       11. LOAD TRANSFER ACCOUNTS
       ========================================== */

    async function loadAccounts() {

        const data = await request(API.ACCOUNTS);

        if (
            data.success !== true ||
            !Array.isArray(data.accounts)
        ) {

            throw new Error(
                "Unable to load transfer accounts."
            );

        }

        const accounts = data.accounts.map(
            validateAccount
        );

        const uniqueIds = new Set(
            accounts.map(account =>
                String(account.accountId)
            )
        );

        if (uniqueIds.size !== accounts.length) {

            throw new Error(
                "Duplicate account information received."
            );

        }

        state.accounts = accounts;

        let total = 0n;

        accounts.forEach(account => {

            total += account.balancePaise;

        });

        setText(
            "totalAvailableBalance",
            formatMoney(total)
        );

        setText(
            "activeAccountCount",
            accounts.length
        );

        fillAccountSelect(

            elements.sender,

            accounts,

            "Select sender account"

        );

        state.ownAccounts = [];

        fillAccountSelect(

            elements.receiver,

            [],

            "Select receiver account"

        );

        setHidden("senderAccountDetails", true);

        invalidateReceiver();

        if (!accounts.length) {

            message(

                "transferPageMessage",

                "No eligible accounts are available.",

                "warning"

            );

        }

        updateControls();

    }


    /* ==========================================
       12. LOAD OWN RECEIVER ACCOUNTS
       ========================================== */

    async function loadOwnAccounts() {

        const sender = getSender();

        const generation = state.generation;

        state.ownAccounts = [];

        fillAccountSelect(

            elements.receiver,

            [],

            "Select receiver account"

        );

        if (!sender) return;

        const data = await request(

            API.ACCOUNTS +
            "/" +
            sender.accountId +
            "/own"

        );

        if (
            generation !== state.generation ||
            getSender()?.accountId !== sender.accountId
        ) {

            return;

        }

        if (!Array.isArray(data.accounts)) {

            throw new Error(
                "Unable to load receiver accounts."
            );

        }

        state.ownAccounts = data.accounts
            .map(validateAccount)
            .filter(account =>

                account.accountId !== sender.accountId

            );

        fillAccountSelect(

            elements.receiver,

            state.ownAccounts,

            "Select receiver account"

        );

        if (!state.ownAccounts.length) {

            message(

                "receiverVerificationMessage",

                "No other eligible own account is available.",

                "warning"

            );

        }

    }


    /* ==========================================
       13. SENDER ACCOUNT DISPLAY
       ========================================== */

    function renderSender() {

        const sender = getSender();

        if (!sender) {

            setHidden("senderAccountDetails", true);

            return;

        }

        setHidden("senderAccountDetails", false);

        setText(

            "senderAccountType",

            accountTypeLabel(sender.accountType)

        );

        setText(

            "senderMaskedAccount",

            sender.maskedAccountNumber

        );

        setText(

            "senderAvailableBalance",

            formatMoney(sender.balancePaise)

        );

    }


    /* ==========================================
       14. TRANSFER TYPE
       ========================================== */

    async function changeTransferType(type) {

        if (
            state.busy ||
            state.recoveryRequired ||
            !["OWN_ACCOUNT", "OTHER_CUSTOMER"].includes(type)
        ) {

            return;

        }

        state.transferType = type;

        const own = type === "OWN_ACCOUNT";

        $("ownAccountTypeBtn").classList.toggle(
            "active",
            own
        );

        $("customerTypeBtn").classList.toggle(
            "active",
            !own
        );

        $("ownAccountTypeBtn").setAttribute(
            "aria-pressed",
            String(own)
        );

        $("customerTypeBtn").setAttribute(
            "aria-pressed",
            String(!own)
        );

        setHidden("ownAccountSection", !own);

        setHidden("customerAccountSection", own);

        elements.receiver.disabled = !own;

        elements.receiver.required = own;

        elements.receiverNumber.disabled = own;

        elements.receiverNumber.required = !own;

        elements.confirmReceiverNumber.disabled = own;

        elements.confirmReceiverNumber.required = !own;

        elements.ifsc.disabled = own;

        elements.receiver.value = "";

        elements.receiverNumber.value = "";

        elements.confirmReceiverNumber.value = "";

        invalidateReceiver();

        if (own && getSender()) {

            await runBusy(

                loadOwnAccounts,

                "receiverVerificationMessage"

            );

        }

        updateSummary();

        updateControls();

    }


    /* ==========================================
       15. RECEIVER SIGNATURE
       ========================================== */

    function receiverSignature() {

        return JSON.stringify({

            type: state.transferType,

            sender: elements.sender.value,

            ownReceiver:
                state.transferType === "OWN_ACCOUNT"
                    ? elements.receiver.value
                    : "",

            customerReceiver:
                state.transferType === "OTHER_CUSTOMER"
                    ? elements.receiverNumber.value
                    : "",

            confirmation:
                state.transferType === "OTHER_CUSTOMER"
                    ? elements.confirmReceiverNumber.value
                    : "",

            ifsc: CONFIG.IFSC

        });

    }

    function invalidateReceiver() {

        state.generation++;

        state.verifiedReceiver = null;

        state.verifiedSignature = null;

        elements.consent.checked = false;

        setHidden("verifiedReceiverCard", true);

        message("receiverVerificationMessage");

        updateSummary();

        updateControls();

    }

    function receiverIsVerified() {

        return (

            state.verifiedReceiver !== null &&

            state.verifiedSignature === receiverSignature()

        );

    }


    /* ==========================================
       16. RECEIVER INPUT VALIDATION
       ========================================== */

    function receiverInputValid() {

        const sender = getSender();

        if (!sender) return false;

        if (state.transferType === "OWN_ACCOUNT") {

            return state.ownAccounts.some(account =>

                String(account.accountId) ===
                    elements.receiver.value &&

                account.accountId !== sender.accountId

            );

        }

        const number =
            elements.receiverNumber.value;

        const confirmation =
            elements.confirmReceiverNumber.value;

        return (

            /^[0-9]{12}$/.test(number) &&

            number === confirmation &&

            elements.ifsc.value === CONFIG.IFSC

        );

    }


    /* ==========================================
       17. VERIFY RECEIVER
       ========================================== */

    async function verifyReceiver() {

        if (!receiverInputValid()) {

            message(

                "receiverVerificationMessage",

                "Select valid accounts and confirm receiver details.",

                "error"

            );

            return;

        }

        const signature = receiverSignature();

        const sender = getSender();

        const own = state.transferType === "OWN_ACCOUNT";

        const payload = own

            ? {

                senderAccountId: sender.accountId,

                receiverAccountId:
                    Number(elements.receiver.value)

            }

            : {

                senderAccountId: sender.accountId,

                receiverAccountNumber:
                    elements.receiverNumber.value,

                ifscCode: CONFIG.IFSC

            };

        const data = await post(

            own
                ? API.VERIFY_OWN
                : API.VERIFY_RECEIVER,

            payload

        );

        if (signature !== receiverSignature()) {

            return;

        }

        const receiver = data.receiver;

        if (
            !receiver ||
            receiver.verified !== true ||
            receiver.currency !== "INR" ||
            receiver.ifscCode !== CONFIG.IFSC ||
            receiver.accountStatus !== "ACTIVE" ||
            receiver.transferType !== state.transferType ||
            receiver.ownAccount !== own ||
            !validMaskedAccount(
                receiver.maskedAccountNumber
            ) ||
            typeof receiver.accountHolderName !== "string" ||
            !["SAVINGS", "CURRENT"].includes(
                receiver.accountType
            )
        ) {

            throw new Error(
                "Receiver verification could not be confirmed."
            );

        }

        const expectedMasked = own

            ? state.ownAccounts.find(account =>

                String(account.accountId) ===
                    elements.receiver.value

            )?.maskedAccountNumber

            : "XXXX XXXX " +
                elements.receiverNumber.value.slice(-4);

        if (
            receiver.maskedAccountNumber !== expectedMasked
        ) {

            throw new Error(
                "Receiver account information does not match."
            );

        }

        state.verifiedReceiver = receiver;

        state.verifiedSignature = signature;

        setText(

            "verifiedReceiverName",

            receiver.accountHolderName

        );

        setText(

            "verifiedReceiverAccount",

            receiver.maskedAccountNumber

        );

        setText(

            "verifiedReceiverType",

            accountTypeLabel(receiver.accountType)

        );

        setText(

            "verifiedReceiverIfsc",

            receiver.ifscCode

        );

        setText(

            "verifiedReceiverStatus",

            receiver.accountStatus

        );

        setHidden("verifiedReceiverCard", false);

        message(

            "receiverVerificationMessage",

            "Receiver verified successfully.",

            "success"

        );

        updateSummary();

    }


    /* ==========================================
       18. TRANSFER AMOUNT VALIDATION
       ========================================== */

    function amountIsValid() {

        const sender = getSender();

        if (!sender) return false;

        const amount = getAmount();

        return (

            amount >= CONFIG.MIN_AMOUNT &&

            amount <= CONFIG.MAX_AMOUNT &&

            amount <= sender.balancePaise

        );

    }

    function descriptionIsValid() {

        const description =
            elements.description.value.trim();

        return (

            description.length <=
                CONFIG.MAX_DESCRIPTION &&

            !/[\u0000-\u001f\u007f-\u009f]/
                .test(description)

        );

    }


    /* ==========================================
       19. LIVE TRANSFER SUMMARY
       ========================================== */

    function updateSummary() {

        const sender = getSender();

        const amount = getAmount();

        setText(

            "summaryTransferAmount",

            formatMoney(amount)

        );

        setText(

            "summaryTotalDebit",

            formatMoney(amount)

        );

        setText(

            "summaryTransferType",

            transferTypeLabel(state.transferType)

        );

        setText(

            "summarySender",

            sender
                ? sender.maskedAccountNumber
                : "--"

        );

        setText(

            "summaryReceiver",

            receiverIsVerified()
                ? state.verifiedReceiver.maskedAccountNumber
                : "--"

        );

        setText(

            "summaryVerificationStatus",

            receiverIsVerified()

                ? "Receiver verified"

                : "Receiver verification pending"

        );

        const status = document.querySelector(
            ".transfer-verification-status"
        );

        status?.classList.toggle(

            "verified",

            receiverIsVerified()

        );

        setText(

            "descriptionCounter",

            elements.description.value.length +
            " / 255 characters"

        );

        document.querySelectorAll(
            ".quick-amount-btn"
        ).forEach(button => {

            button.classList.toggle(

                "active",

                amount === toPaise(button.dataset.amount)

            );

        });

    }


    /* ==========================================
       20. ENABLE AND DISABLE CONTROLS
       ========================================== */

    function updateControls() {

        const locked =

            !state.initialized ||

            state.busy ||

            state.sessionExpired ||

            state.recoveryRequired ||

            state.storageUnavailable ||

            elements.reviewDialog.open ||

            elements.otpDialog.open ||

            elements.successDialog.open;

        elements.fields.disabled =

            locked || !state.accounts.length;

        elements.refresh.disabled = locked;

        elements.verifyReceiver.disabled =

            locked || !receiverInputValid();

        elements.reviewButton.disabled =

            locked ||

            !receiverIsVerified() ||

            !amountIsValid() ||

            !descriptionIsValid() ||

            !elements.consent.checked;

        setDisabled(

            "requestTransferOtpBtn",

            state.busy || !state.intent

        );

        setDisabled("editTransferBtn", state.busy);

        setDisabled(

            "checkTransferStatusBtn",

            state.busy || !state.recoveryRequired

        );

        setDisabled(

            "logoutBtn",

            !state.initialized || state.busy

        );

        setDisabled(

            "profileLogoutBtn",

            !state.initialized || state.busy

        );

        setDisabled(

            "confirmLogoutBtn",

            state.busy || state.sessionExpired

        );

        updateOtpControls();

    }

    async function runBusy(
        action,
        messageId = "transferPageMessage"
    ) {

        if (state.busy || state.sessionExpired) {

            return;

        }

        state.busy = true;

        updateControls();

        try {

            await action();

        } catch (error) {

            if (!state.sessionExpired) {

                message(

                    messageId,

                    error.message ||
                        "Unable to complete the request.",

                    "error"

                );

            }

        } finally {

            state.busy = false;

            updateControls();

        }

    }


    /* ==========================================
       21. PROGRESS STEPPER
       ========================================== */

    function setStep(current) {

        const steps = [

            "stepDetails",

            "stepReview",

            "stepOtp",

            "stepCompleted"

        ];

        steps.forEach((id, index) => {

            const element = $(id);

            element.classList.toggle(

                "active",

                index === current

            );

            element.classList.toggle(

                "completed",

                index < current

            );

            if (index === current) {

                element.setAttribute(
                    "aria-current",
                    "step"
                );

            } else {

                element.removeAttribute(
                    "aria-current"
                );

            }

        });

    }


    /* ==========================================
       22. CREATE IMMUTABLE TRANSFER INTENT
       ========================================== */

    function createTransferIntent() {

        if (
            !receiverIsVerified() ||
            !amountIsValid() ||
            !descriptionIsValid() ||
            !elements.consent.checked
        ) {

            throw new Error(
                "Please verify all transfer details."
            );

        }

        const sender = getSender();

        const receiver = state.verifiedReceiver;

        return Object.freeze({

            senderAccountId: sender.accountId,

            senderMaskedAccount:
                sender.maskedAccountNumber,

            receiverAccountId:

                state.transferType === "OWN_ACCOUNT"

                    ? Number(elements.receiver.value)

                    : null,

            receiverAccountNumber:

                state.transferType === "OTHER_CUSTOMER"

                    ? elements.receiverNumber.value

                    : null,

            receiverName:
                receiver.accountHolderName,

            receiverMaskedAccount:
                receiver.maskedAccountNumber,

            ifscCode: CONFIG.IFSC,

            amount: decimalAmount(getAmount()),

            description:
                elements.description.value.trim(),

            transferType: state.transferType,

            idempotencyKey: createIdempotencyKey()

        });

    }


    /* ==========================================
       23. REVIEW TRANSFER
       ========================================== */

    function reviewTransfer(event) {

        event.preventDefault();

        if (
            state.busy ||
            state.recoveryRequired ||
            state.storageUnavailable
        ) {

            return;

        }

        try {

            state.intent = createTransferIntent();

            const intent = state.intent;

            const amount = formatMoney(
                toPaise(intent.amount)
            );

            setText("reviewAmount", amount);

            setText(

                "reviewTransferType",

                transferTypeLabel(intent.transferType)

            );

            setText(

                "reviewSenderAccount",

                intent.senderMaskedAccount

            );

            setText(

                "reviewReceiverName",

                intent.receiverName

            );

            setText(

                "reviewReceiverAccount",

                intent.receiverMaskedAccount

            );

            setText(

                "reviewIfscCode",

                intent.ifscCode

            );

            setText(

                "reviewDescription",

                intent.description || "Not provided"

            );

            setText("reviewTotalDebit", amount);

            message("reviewMessage");

            setStep(1);

            openDialog(elements.reviewDialog);

            updateControls();

        } catch (error) {

            message(

                "transferFormMessage",

                error.message,

                "error"

            );

        }

    }


    /* ==========================================
       24. REQUEST EMAIL OTP
       ========================================== */

    async function requestTransferOtp() {

        const intent = state.intent;

        if (!intent) {

            throw new Error(
                "Transfer details are unavailable."
            );

        }

        const own =
            intent.transferType === "OWN_ACCOUNT";

        const payload = {

            senderAccountId: intent.senderAccountId,

            amount: intent.amount,

            idempotencyKey: intent.idempotencyKey,

            description: intent.description || null

        };

        if (own) {

            payload.receiverAccountId =
                intent.receiverAccountId;

        } else {

            payload.receiverAccountNumber =
                intent.receiverAccountNumber;

            payload.ifscCode =
                intent.ifscCode;

        }

        message(

            "reviewMessage",

            "Requesting verification OTP...",

            "info"

        );

        const data = await post(

            own
                ? API.REQUEST_OWN_OTP
                : API.REQUEST_CUSTOMER_OTP,

            payload

        );

        acceptOtpChallenge(data);

        setText(

            "otpTransferAmount",

            formatMoney(toPaise(intent.amount))

        );

        setText(

            "otpReceiverAccount",

            intent.receiverMaskedAccount

        );

        closeDialog(elements.reviewDialog);

        setStep(2);

        openDialog(elements.otpDialog);

        message(

            "otpMessage",

            "Verification OTP sent to your registered email.",

            "success"

        );

        startOtpTimer();

    }


    /* ==========================================
       25. OTP CHALLENGE VALIDATION
       ========================================== */

    function acceptOtpChallenge(data) {

        const expires =
            Number(data.expiresInSeconds);

        const resend =
            Number(data.resendAfterSeconds);

        if (
            data.success !== true ||
            !validUuid(data.challengeId) ||
            typeof data.maskedEmail !== "string" ||
            !Number.isFinite(expires) ||
            expires <= 0 ||
            expires > 300 ||
            !Number.isFinite(resend) ||
            resend < 0 ||
            resend > 300
        ) {

            throw new Error(
                "Invalid OTP challenge response."
            );

        }

        state.challengeId = data.challengeId;

        state.otpExpiresAt =
            Date.now() + expires * 1000;

        state.resendAvailableAt =
            Date.now() + resend * 1000;

        elements.otp.value = "";

        setText(

            "otpMaskedEmail",

            data.maskedEmail

        );

    }


    /* ==========================================
       26. OTP COUNTDOWN TIMER
       ========================================== */

    function remainingSeconds(timestamp) {

        return Math.max(

            0,

            Math.ceil(
                (timestamp - Date.now()) / 1000
            )

        );

    }

    function startOtpTimer() {

        stopOtpTimer();

        renderOtpTimer();

        state.otpTimer = window.setInterval(

            renderOtpTimer,

            250

        );

    }

    function stopOtpTimer() {

        if (state.otpTimer !== null) {

            window.clearInterval(state.otpTimer);

            state.otpTimer = null;

        }

    }

    function renderOtpTimer() {

        const remaining = remainingSeconds(
            state.otpExpiresAt
        );

        const minutes = Math.floor(
            remaining / 60
        );

        const seconds = remaining % 60;

        setText(

            "otpExpiryTimer",

            String(minutes).padStart(2, "0") +
            ":" +
            String(seconds).padStart(2, "0")

        );

        $("otpExpiryTimer").classList.toggle(

            "warning",

            remaining > 0 && remaining <= 30

        );

        $("otpExpiryTimer").classList.toggle(

            "expired",

            remaining === 0

        );

        const resend = remainingSeconds(
            state.resendAvailableAt
        );

        setText(

            "otpResendTimer",

            resend > 0
                ? `Available in ${resend}s`
                : ""

        );

        if (remaining === 0 && !state.busy) {

            message(

                "otpMessage",

                "OTP expired. Cancel and review your transfer again.",

                "warning"

            );

        }

        updateOtpControls();

    }

    function updateOtpControls() {

        const expired =

            remainingSeconds(state.otpExpiresAt) === 0;

        const unavailable =

            state.busy ||

            state.sessionExpired ||

            state.recoveryRequired ||

            !state.challengeId;

        elements.otpFields.disabled = unavailable;

        elements.otp.disabled =
            unavailable || expired;

        setDisabled(

            "verifyTransferOtpBtn",

            unavailable ||

            expired ||

            !/^[0-9]{6}$/.test(elements.otp.value)

        );

        setDisabled(

            "resendTransferOtpBtn",

            unavailable ||

            expired ||

            remainingSeconds(
                state.resendAvailableAt
            ) > 0

        );

        setDisabled(

            "cancelTransferOtpBtn",

            state.busy || state.sessionExpired

        );

    }


    /* ==========================================
       27. RESEND OTP
       ========================================== */

    async function resendOtp() {

        if (
            !state.challengeId ||
            remainingSeconds(state.otpExpiresAt) === 0 ||
            remainingSeconds(state.resendAvailableAt) > 0
        ) {

            return;

        }

        try {

            const data = await post(

                API.RESEND_OTP,

                {

                    challengeId: state.challengeId

                }

            );

            acceptOtpChallenge(data);

            message(

                "otpMessage",

                "A new OTP has been sent. Use the latest code.",

                "success"

            );

            startOtpTimer();

        } catch (error) {

            if (error.code === "OTP_COOLDOWN") {

                state.resendAvailableAt =
                    Date.now() + 60000;

            } else {

                /*
                 * A failed resend may have replaced
                 * the previous server-side challenge.
                 */

                state.otpExpiresAt = 0;

                stopOtpTimer();

            }

            throw error;

        }

    }


    /* ==========================================
       28. PERSIST PENDING TRANSFER KEY
       ========================================== */

    function recoveryStorageKey() {

        return (

            "nexa.transfer.pending.v1." +

            String(state.user.id)

        );

    }

    function savePendingTransfer(key) {

        if (!validUuid(key)) {

            throw new Error(
                "Invalid payment identifier."
            );

        }

        const storageKey = recoveryStorageKey();

        const existing =
            localStorage.getItem(storageKey);

        if (existing && existing !== key) {

            state.pendingKey = existing;

            showRecovery();

            throw new Error(
                "Resolve the previous transfer first."
            );

        }

        localStorage.setItem(storageKey, key);

        if (
            localStorage.getItem(storageKey) !== key
        ) {

            throw new Error(
                "Unable to preserve transfer recovery information."
            );

        }

        state.pendingKey = key;

    }

    function clearPendingTransfer() {

        const storageKey = recoveryStorageKey();

        if (
            localStorage.getItem(storageKey) ===
                state.pendingKey
        ) {

            localStorage.removeItem(storageKey);

        }

        state.pendingKey = null;

        state.recoveryRequired = false;

        elements.recovery.hidden = true;

    }

    function restorePendingTransfer() {

        try {

            const testKey = "nexa.storage.test";

            localStorage.setItem(testKey, "1");

            localStorage.removeItem(testKey);

            const key = localStorage.getItem(
                recoveryStorageKey()
            );

            if (key !== null) {

                if (!validUuid(key)) {

                    throw new Error(
                        "Invalid saved recovery information."
                    );

                }

                state.pendingKey = key;

                showRecovery();

            }

        } catch {

            state.storageUnavailable = true;

            message(

                "transferPageMessage",

                "Recovery storage is unavailable. Transfers are disabled.",

                "error"

            );

        }

    }


    /* ==========================================
       29. CROSS-TAB TRANSFER LOCK
       ========================================== */

    async function withTransferLock(action) {

        if (!navigator.locks?.request) {

            throw new Error(

                "This browser does not support the required " +
                "transfer coordination. Use a current Chrome " +
                "or Edge browser."

            );

        }

        return navigator.locks.request(

            recoveryStorageKey(),

            { ifAvailable: true },

            async lock => {

                if (!lock) {

                    throw new Error(
                        "A transfer is being processed in another tab."
                    );

                }

                return action();

            }

        );

    }


    /* ==========================================
       30. VERIFY OTP AND EXECUTE TRANSFER
       ========================================== */

    async function executeTransfer(event) {

        event.preventDefault();

        await runBusy(async () => {

            if (
                !state.intent ||
                !state.challengeId ||
                remainingSeconds(state.otpExpiresAt) === 0 ||
                !/^[0-9]{6}$/.test(elements.otp.value)
            ) {

                throw new Error(
                    "Enter a valid six-digit OTP."
                );

            }

            await withTransferLock(async () => {

                const intent = state.intent;

                const otp = elements.otp.value;

                elements.otp.value = "";

                /*
                 * Store the recovery identifier before
                 * the request that can move funds.
                 */

                savePendingTransfer(
                    intent.idempotencyKey
                );

                message(

                    "otpMessage",

                    "Verifying OTP and processing transfer...",

                    "info"

                );

                try {

                    const data = await post(

                        API.VERIFY_OTP,

                        {

                            challengeId:
                                state.challengeId,

                            otp

                        }

                    );

                    const receipt = validateReceipt(

                        data.transfer,

                        intent

                    );

                    clearPendingTransfer();

                    clearOtpState();

                    showReceipt(receipt);

                    await refreshAfterTransfer();

                } catch (error) {

                    /*
                     * INVALID_OTP is a known rejection
                     * before the money transfer executes.
                     */

                    if (
                        error instanceof ApiError &&
                        error.status === 400 &&
                        error.code === "INVALID_OTP"
                    ) {

                        clearPendingTransfer();

                        throw error;

                    }

                    /*
                     * For all other unconfirmed outcomes,
                     * do not automatically retry payment.
                     */

                    clearOtpState();

                    showRecovery();

                    if (!state.sessionExpired) {

                        message(

                            "recoveryMessage",

                            "Transfer outcome is unconfirmed. " +
                            "Check its status before making another payment.",

                            "warning"

                        );

                    }

                }

            });

        }, "otpMessage");

    }


    /* ==========================================
       31. CANCEL TRANSFER OTP
       ========================================== */

    async function cancelOtp() {

        if (state.recoveryRequired) return;

        if (state.challengeId) {

            try {

                await post(

                    API.CANCEL_OTP,

                    {

                        challengeId: state.challengeId

                    }

                );

            } catch (error) {

                if (
                    error.code !== "INVALID_CHALLENGE" &&
                    error.code !== "OTP_EXPIRED"
                ) {

                    throw error;

                }

            }

        }

        clearOtpState();

        state.intent = null;

        closeDialog(elements.otpDialog);

        setStep(0);

        elements.consent.checked = false;

        toast(

            "Transfer authorization cancelled.",

            "info"

        );

    }

    function clearOtpState() {

        stopOtpTimer();

        state.challengeId = null;

        state.otpExpiresAt = 0;

        state.resendAvailableAt = 0;

        elements.otp.value = "";

    }


    /* ==========================================
       32. TRANSFER RECOVERY PANEL
       ========================================== */

    function showRecovery() {

        state.recoveryRequired = true;

        clearOtpState();

        closeDialog(elements.reviewDialog);

        closeDialog(elements.otpDialog);

        elements.recovery.hidden = false;

        message(

            "recoveryMessage",

            "Check the previous payment status before continuing.",

            "warning"

        );

        updateControls();

    }

    async function recoverTransfer() {

        if (!validUuid(state.pendingKey)) {

            throw new Error(
                "Recovery identifier is unavailable."
            );

        }

        await withTransferLock(async () => {

            const data = await post(

                API.RECOVER,

                {

                    idempotencyKey: state.pendingKey

                }

            );

            if (
                data.success === true &&
                data.found === true &&
                data.recoveryStatus === "COMPLETED"
            ) {

                const receipt = validateReceipt(

                    data.transfer,

                    state.intent

                );

                clearPendingTransfer();

                showReceipt(receipt);

                await refreshAfterTransfer();

                return;

            }

            if (
                data.success === true &&
                data.found === false &&
                data.recoveryStatus === "NOT_FOUND"
            ) {

                message(

                    "recoveryMessage",

                    "No completed transfer has been found yet. " +
                    "The payment may still be processing. " +
                    "Check again and review transaction history.",

                    "warning"

                );

                return;

            }

            throw new Error(
                "Unable to confirm transfer status."
            );

        });

    }


    /* ==========================================
       33. VALIDATE TRANSFER RECEIPT
       ========================================== */

    function validateReceipt(receipt, intent = null) {

        if (
            !receipt ||
            receipt.transferStatus !== "COMPLETED" ||
            receipt.currency !== "INR" ||
            !validId(receipt.transferId) ||
            !validId(receipt.senderTransactionId) ||
            !validId(receipt.senderAccountId) ||
            !/^NEXA-TRF-[A-F0-9]{32}$/
                .test(receipt.transferReference || "") ||
            !validMaskedAccount(
                receipt.senderMaskedAccountNumber
            ) ||
            !validMaskedAccount(
                receipt.receiverMaskedAccountNumber
            ) ||
            !["OWN_ACCOUNT", "OTHER_CUSTOMER"]
                .includes(receipt.transferType) ||
            typeof receipt.createdAt !== "string"
        ) {

            throw new Error(
                "The transfer receipt could not be verified."
            );

        }

        const amount = toPaise(receipt.amount);

        if (
            amount < CONFIG.MIN_AMOUNT ||
            amount > CONFIG.MAX_AMOUNT
        ) {

            throw new Error(
                "Invalid transfer receipt amount."
            );

        }

        if (intent) {

            if (
                receipt.senderAccountId !==
                    intent.senderAccountId ||

                receipt.senderMaskedAccountNumber !==
                    intent.senderMaskedAccount ||

                receipt.receiverMaskedAccountNumber !==
                    intent.receiverMaskedAccount ||

                receipt.transferType !==
                    intent.transferType ||

                amount !== toPaise(intent.amount) ||

                (receipt.description || "") !==
                    intent.description
            ) {

                throw new Error(
                    "Receipt does not match the authorized transfer."
                );

            }

        }

        return Object.freeze({

            ...receipt,

            amountPaise: amount

        });

    }


    /* ==========================================
       34. RECEIPT DATE FORMAT
       ========================================== */

    function formatReceiptDate(value) {

        /*
         * MoneyTransfer createdAt is stored in UTC.
         */

        const timestamp =
            /Z$|[+-][0-9]{2}:[0-9]{2}$/.test(value)

                ? value

                : value + "Z";

        const date = new Date(timestamp);

        if (Number.isNaN(date.getTime())) {

            return value + " UTC";

        }

        return new Intl.DateTimeFormat("en-IN", {

            dateStyle: "medium",

            timeStyle: "medium",

            timeZone: "Asia/Kolkata"

        }).format(date) + " IST";

    }


    /* ==========================================
       35. DISPLAY SUCCESS RECEIPT
       ========================================== */

    function showReceipt(receipt) {

        state.receipt = receipt;

        closeDialog(elements.reviewDialog);

        closeDialog(elements.otpDialog);

        setText(

            "receiptAmount",

            formatMoney(receipt.amountPaise)

        );

        setText(

            "receiptStatus",

            receipt.transferStatus

        );

        setText(

            "receiptReference",

            receipt.transferReference

        );

        setText(

            "receiptTransactionId",

            receipt.senderTransactionId

        );

        setText(

            "receiptTransferType",

            transferTypeLabel(receipt.transferType)

        );

        setText(

            "receiptSenderAccount",

            receipt.senderMaskedAccountNumber

        );

        setText(

            "receiptReceiverAccount",

            receipt.receiverMaskedAccountNumber

        );

        setText(

            "receiptDate",

            formatReceiptDate(receipt.createdAt)

        );

        setText(

            "receiptDescription",

            receipt.description || "Not provided"

        );

        setText(

            "receiptCurrency",

            receipt.currency

        );

        message(

            "receiptMessage",

            receipt.duplicateRequest

                ? "Original completed transfer recovered."

                : "Transfer completed successfully.",

            "success"

        );

        setDisabled(

            "copyTransferReferenceBtn",

            false

        );

        setDisabled("downloadReceiptBtn", false);

        setDisabled("newTransferBtn", false);

        setStep(3);

        openDialog(elements.successDialog);

        toast(

            "Transfer completed successfully.",

            "success"

        );

    }


    /* ==========================================
       36. REFRESH AFTER SUCCESS
       ========================================== */

    async function refreshAfterTransfer() {

        try {

            await loadAccounts();

        } catch {

            message(

                "transferPageMessage",

                "Transfer completed. Account balances could not " +
                "be refreshed. Please refresh the page.",

                "warning"

            );

        }

    }


    /* ==========================================
       37. COPY TRANSFER REFERENCE
       ========================================== */

    async function copyReference() {

        if (!state.receipt) return;

        try {

            await navigator.clipboard.writeText(

                state.receipt.transferReference

            );

            toast(

                "Transfer reference copied.",

                "success"

            );

        } catch {

            message(

                "receiptMessage",

                "Unable to copy automatically. Select the reference manually.",

                "warning"

            );

        }

    }


    /* ==========================================
       38. PRINT OR SAVE RECEIPT AS PDF
       ========================================== */

    function downloadReceipt() {

        if (
            !state.receipt ||
            !elements.successDialog.open
        ) {

            return;

        }

        /*
         * Browser print dialog.
         * Select Save as PDF to save the receipt.
         */

        const reference = state.receipt.transferReference;

if (!/^NEXA-TRF-[A-F0-9]{32}$/.test(reference)) {
    message("receiptMessage", "Invalid transfer reference.", "error");
    return;
}

const link = document.createElement("a");

link.href = "/api/transfers/receipt/" +
    encodeURIComponent(reference) + "/download";

link.download = "NEXA-BANK-Receipt-" + reference + ".pdf";

document.body.appendChild(link);

try {
    link.click();
} finally {
    link.remove();
}

    }


    /* ==========================================
       39. RESET TRANSFER FORM
       ========================================== */

    async function resetTransfer() {

        if (
            state.busy ||
            state.recoveryRequired ||
            state.challengeId
        ) {

            return;

        }

        state.intent = null;

        state.receipt = null;

        elements.form.reset();

        elements.sender.value = "";

        elements.receiver.value = "";

        elements.receiverNumber.value = "";

        elements.confirmReceiverNumber.value = "";

        elements.amount.value = "";

        elements.description.value = "";

        elements.consent.checked = false;

        state.ownAccounts = [];

        fillAccountSelect(

            elements.receiver,

            [],

            "Select receiver account"

        );

        setHidden("senderAccountDetails", true);

        message("transferFormMessage");

        invalidateReceiver();

        await changeTransferType("OWN_ACCOUNT");

        setStep(0);

        updateSummary();

        updateControls();

    }


    /* ==========================================
       40. NEW TRANSFER
       ========================================== */

    async function newTransfer() {

        if (state.busy || state.recoveryRequired) {

            return;

        }

        closeDialog(elements.successDialog);

        await resetTransfer();

        await runBusy(loadAccounts);

        window.scrollTo({

            top: 0,

            behavior: "smooth"

        });

    }


    /* ==========================================
       41. SIDEBAR NAVIGATION
       ========================================== */

    function openSidebar() {

        $("sidebar").classList.add("open");

        $("sidebarOverlay").hidden = false;

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            "true"

        );

    }

    function closeSidebar() {

        $("sidebar").classList.remove("open");

        $("sidebarOverlay").hidden = true;

        $("menuToggleBtn").setAttribute(

            "aria-expanded",

            "false"

        );

    }


    /* ==========================================
       42. PROFILE PANEL
       ========================================== */

    function toggleProfile() {

        const panel = $("profilePanel");

        panel.hidden = !panel.hidden;

        $("profileBtn").setAttribute(

            "aria-expanded",

            String(!panel.hidden)

        );

    }

    function closeProfile() {

        $("profilePanel").hidden = true;

        $("profileBtn").setAttribute(

            "aria-expanded",

            "false"

        );

    }


    /* ==========================================
       43. SECURE LOGOUT
       ========================================== */

    function openLogoutDialog() {

        if (state.busy) return;

        closeProfile();

        closeSidebar();

        message("logoutMessage");

        openDialog($("logoutDialog"));

        updateControls();

    }

    async function logout() {

        /*
         * Pending transfer recovery information is
         * intentionally retained after logout.
         */

        await post(API.LOGOUT, {});

        clearOtpState();

        state.csrfToken = null;

        state.csrfHeader = null;

        state.user = null;

        state.accounts = [];

        state.ownAccounts = [];

        state.intent = null;

        state.receipt = null;

        window.location.replace("/login.html");

    }


    /* ==========================================
       44. SESSION EXPIRATION
       ========================================== */

    function expireSession() {

        state.sessionExpired = true;

        state.csrfToken = null;

        state.csrfHeader = null;

        clearOtpState();

        state.intent = null;

        state.receipt = null;

        state.verifiedReceiver = null;

        closeDialog(elements.reviewDialog);

        closeDialog(elements.otpDialog);

        closeDialog(elements.successDialog);

        closeDialog($("logoutDialog"));

        elements.fields.disabled = true;

        elements.loader.hidden = true;

        elements.app.hidden = true;

        openDialog($("sessionExpiredDialog"));

    }


    /* ==========================================
       45. CURRENT DATE
       ========================================== */

    function renderCurrentDate() {

        setText(

            "currentDate",

            new Intl.DateTimeFormat("en-IN", {

                weekday: "short",

                day: "numeric",

                month: "short",

                year: "numeric",

                timeZone: "Asia/Kolkata"

            }).format(new Date())

        );

    }


    /* ==========================================
       46. EVENT LISTENERS
       ========================================== */

    function bindEvents() {

        $("ownAccountTypeBtn").addEventListener(

            "click",

            () => changeTransferType("OWN_ACCOUNT")

        );

        $("customerTypeBtn").addEventListener(

            "click",

            () => changeTransferType("OTHER_CUSTOMER")

        );

        elements.sender.addEventListener(

            "change",

            async () => {

                invalidateReceiver();

                renderSender();

                if (
                    state.transferType === "OWN_ACCOUNT"
                ) {

                    await runBusy(

                        loadOwnAccounts,

                        "receiverVerificationMessage"

                    );

                }

                updateSummary();

                updateControls();

            }

        );

        elements.receiver.addEventListener(

            "change",

            invalidateReceiver

        );

        [

            elements.receiverNumber,

            elements.confirmReceiverNumber

        ].forEach(input => {

            input.addEventListener("input", () => {

                input.value = input.value
                    .replace(/[^0-9]/g, "")
                    .slice(0, 12);

                invalidateReceiver();

            });

        });

        elements.verifyReceiver.addEventListener(

            "click",

            () => runBusy(

                verifyReceiver,

                "receiverVerificationMessage"

            )

        );

        elements.amount.addEventListener(

            "input",

            () => {

                elements.consent.checked = false;

                message("transferFormMessage");

                updateSummary();

                updateControls();

            }

        );

        elements.description.addEventListener(

            "input",

            () => {

                elements.consent.checked = false;

                updateSummary();

                updateControls();

            }

        );

        elements.consent.addEventListener(

            "change",

            updateControls

        );

        document.querySelectorAll(
            ".quick-amount-btn"
        ).forEach(button => {

            button.addEventListener("click", () => {

                elements.amount.value =
                    button.dataset.amount;

                elements.consent.checked = false;

                updateSummary();

                updateControls();

            });

        });

        elements.form.addEventListener(

            "submit",

            reviewTransfer

        );

        $("resetTransferBtn").addEventListener(

            "click",

            resetTransfer

        );

        $("editTransferBtn").addEventListener(

            "click",

            () => {

                if (state.busy) return;

                state.intent = null;

                closeDialog(elements.reviewDialog);

                setStep(0);

                updateControls();

            }

        );

        $("requestTransferOtpBtn").addEventListener(

            "click",

            () => runBusy(

                requestTransferOtp,

                "reviewMessage"

            )

        );

        elements.otp.addEventListener(

            "input",

            () => {

                elements.otp.value = elements.otp.value
                    .replace(/[^0-9]/g, "")
                    .slice(0, 6);

                updateOtpControls();

            }

        );

        elements.otpForm.addEventListener(

            "submit",

            executeTransfer

        );

        $("resendTransferOtpBtn").addEventListener(

            "click",

            () => runBusy(

                resendOtp,

                "otpMessage"

            )

        );

        $("cancelTransferOtpBtn").addEventListener(

            "click",

            () => runBusy(

                cancelOtp,

                "otpMessage"

            )

        );

        $("checkTransferStatusBtn").addEventListener(

            "click",

            () => runBusy(

                recoverTransfer,

                "recoveryMessage"

            )

        );

        $("copyTransferReferenceBtn").addEventListener(

            "click",

            copyReference

        );

        $("downloadReceiptBtn").addEventListener(

            "click",

            downloadReceipt

        );

        $("newTransferBtn").addEventListener(

            "click",

            newTransfer

        );

        elements.refresh.addEventListener(

            "click",

            () => runBusy(async () => {

                elements.refresh.classList.add("loading");

                try {

                    await loadAccounts();

                    toast(

                        "Transfer accounts refreshed.",

                        "success"

                    );

                } finally {

                    elements.refresh.classList.remove(
                        "loading"
                    );

                }

            })

        );

        $("menuToggleBtn").addEventListener(

            "click",

            openSidebar

        );

        $("closeSidebarBtn").addEventListener(

            "click",

            closeSidebar

        );

        $("sidebarOverlay").addEventListener(

            "click",

            closeSidebar

        );

        $("profileBtn").addEventListener(

            "click",

            toggleProfile

        );

        document.addEventListener("click", event => {

            if (
                !event.target.closest(".profile-wrapper")
            ) {

                closeProfile();

            }

        });

        $("logoutBtn").addEventListener(

            "click",

            openLogoutDialog

        );

        $("profileLogoutBtn").addEventListener(

            "click",

            openLogoutDialog

        );

        $("cancelLogoutBtn").addEventListener(

            "click",

            () => {

                if (!state.busy) {

                    closeDialog($("logoutDialog"));

                }

            }

        );

        $("confirmLogoutBtn").addEventListener(

            "click",

            () => runBusy(logout, "logoutMessage")

        );

        /*
         * Prevent Escape from silently dismissing
         * active authorization or recovery dialogs.
         */

        [

            elements.reviewDialog,

            elements.otpDialog,

            elements.successDialog,

            $("sessionExpiredDialog")

        ].forEach(dialog => {

            dialog.addEventListener(

                "cancel",

                event => event.preventDefault()

            );

        });

        $("logoutDialog").addEventListener(

            "cancel",

            event => {

                if (state.busy) {

                    event.preventDefault();

                }

            }

        );

        /*
         * Warn when another tab has started a transfer.
         */

        window.addEventListener("storage", event => {

            if (
                !state.user ||
                event.key !== recoveryStorageKey() ||
                state.busy
            ) {

                return;

            }

            if (validUuid(event.newValue)) {

                state.pendingKey = event.newValue;

                state.intent = null;

                showRecovery();

            } else if (
                event.newValue === null &&
                state.recoveryRequired
            ) {

                message(

                    "recoveryMessage",

                    "Transfer state changed in another tab. " +
                    "Review transaction history and reload this page.",

                    "warning"

                );

            }

        });

        window.addEventListener("beforeunload", event => {

            if (state.busy && state.pendingKey) {

                event.preventDefault();

                event.returnValue = "";

            }

        });

        window.addEventListener("pageshow", event => {

            if (event.persisted) {

                window.location.reload();

            }

        });

    }


    /* ==========================================
       47. APPLICATION INITIALIZATION
       ========================================== */

    async function initializeTransfer() {

        try {

            bindEvents();

            renderCurrentDate();

            await loadProfile();

            await loadCsrf();

            await loadAccounts();

            state.initialized = true;

            elements.loader.hidden = true;

            elements.app.hidden = false;

            restorePendingTransfer();

            setStep(0);

            updateSummary();

            updateControls();

        } catch (error) {

            if (state.sessionExpired) return;

            elements.loader.hidden = true;

            elements.app.hidden = true;

            setHidden(

                "initializationError",

                false

            );

            setText(

                "initializationErrorMessage",

                error.message ||
                    "Unable to initialize transfer service."

            );

        }

    }


    /* ==========================================
       48. START APPLICATION
       ========================================== */

    initializeTransfer();

});


/* ==========================================
   END OF NEXA BANK TRANSFER JAVASCRIPT
   ========================================== */
